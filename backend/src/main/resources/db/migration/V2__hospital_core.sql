-- Ward Admissions core schema.
--
-- The application checks every rule before writing; this schema makes the important ones impossible to break even if
-- the application is wrong or two transactions race:
--   * a patient has at most one active admission            (partial unique index)
--   * no two stays on one bed overlap in time                (exclusion constraint)
--   * an active admission has exactly one open stay,
--     a discharged one has none and no pending procedures    (deferred constraint trigger)
--   * procedure orders do not change after discharge         (trigger)
--   * the audit trail is append-only                         (trigger)
--   * rows are internally consistent (status vs. fields)     (check constraints)
-- Rule violations raised by triggers use SQLSTATE 23514 (check_violation) so the adapter maps them like checks.

create extension if not exists btree_gist;
create extension if not exists pg_trgm;

-- Staff ---------------------------------------------------------------------------------------------------------------

create table staff_member (
    id            uuid         primary key,
    username      varchar(32)  not null unique check (username ~ '^[a-z][a-z0-9._-]{2,31}$'),
    display_name  varchar(100) not null check (length(btrim(display_name)) > 0),
    role          varchar(10)  not null check (role in ('ADMIN', 'DOCTOR', 'NURSE')),
    active        boolean      not null default true,
    password_hash varchar(200),                                -- set when authentication arrives (Stage 3)
    version       bigint       not null default 0 check (version >= 0),
    created_at    timestamptz  not null default now()
);

-- Wards, rooms, beds --------------------------------------------------------------------------------------------------

create table ward (
    id     uuid         primary key,
    code   varchar(12)  not null unique check (code ~ '^[A-Z][A-Z0-9-]{1,11}$'),
    name   varchar(100) not null check (length(btrim(name)) > 0),
    active boolean      not null default true
);

create table staff_ward (
    staff_id uuid not null references staff_member (id),
    ward_id  uuid not null references ward (id),
    primary key (staff_id, ward_id)
);
create index staff_ward_by_ward on staff_ward (ward_id);

create table room (
    id      uuid        primary key,
    ward_id uuid        not null references ward (id),
    name    varchar(40) not null check (length(btrim(name)) > 0),
    unique (id, ward_id)                                       -- target of bed's (room_id, ward_id) reference
);
create unique index room_name_per_ward on room (ward_id, lower(name));

create table bed (
    id                    uuid         primary key,
    ward_id               uuid         not null,
    room_id               uuid         not null,
    label                 varchar(20)  not null check (length(btrim(label)) > 0),
    status                varchar(16)  not null default 'IN_SERVICE' check (status in ('IN_SERVICE', 'OUT_OF_SERVICE')),
    out_of_service_reason varchar(200),
    version               bigint       not null default 0 check (version >= 0),
    foreign key (room_id, ward_id) references room (id, ward_id),  -- a bed is on its room's ward
    unique (id, ward_id),                                          -- target of bed_stay's (bed_id, ward_id) reference
    check ((status = 'OUT_OF_SERVICE') = (out_of_service_reason is not null))
);
create unique index bed_label_per_ward on bed (ward_id, lower(label));

-- Patients ------------------------------------------------------------------------------------------------------------

create sequence hospital_number_seq minvalue 1 maxvalue 9999999 no cycle;

create table patient (
    id              uuid         primary key,
    hospital_number char(12)     not null unique check (hospital_number ~ '^WA-[0-9]{7}-[0-9]$'),
    given_name      varchar(100) not null check (length(btrim(given_name)) > 0),
    family_name     varchar(100) not null check (length(btrim(family_name)) > 0),
    name_key        varchar(201) not null,                     -- normalised "given family" for duplicate checks
    date_of_birth   date         not null check (date_of_birth >= date '1890-01-01'),
    sex             varchar(8)   not null check (sex in ('FEMALE', 'MALE', 'OTHER', 'UNKNOWN')),
    phone           varchar(24),
    registered_at   timestamptz  not null,
    version         bigint       not null default 0 check (version >= 0),
    check (date_of_birth <= (registered_at at time zone 'UTC')::date + 1)
);
create index patient_duplicate_check on patient (name_key, date_of_birth);
create index patient_name_search on patient using gin (name_key gin_trgm_ops);

-- Admissions and bed stays --------------------------------------------------------------------------------------------

create table admission (
    id                      uuid          primary key,
    patient_id              uuid          not null references patient (id),
    attending_doctor_id     uuid          not null references staff_member (id),
    admitted_by             uuid          not null references staff_member (id),
    reason                  varchar(500)  not null check (length(btrim(reason)) > 0),
    admitted_at             timestamptz   not null,
    expected_discharge_date date          not null,
    status                  varchar(10)   not null check (status in ('ACTIVE', 'DISCHARGED')),
    discharged_at           timestamptz,
    discharge_disposition   varchar(24)   check (discharge_disposition in
                                ('HOME', 'OTHER_FACILITY', 'LEFT_AGAINST_ADVICE', 'DECEASED')),
    discharge_note          varchar(2000),
    discharged_by           uuid          references staff_member (id),
    version                 bigint        not null default 0 check (version >= 0),
    unique (id, patient_id),                                   -- target of procedure_order's reference
    check ((status = 'DISCHARGED') =
           (discharged_at is not null and discharge_disposition is not null and discharged_by is not null)),
    check (status = 'DISCHARGED' or discharge_note is null),
    check (discharged_at is null or discharged_at >= admitted_at),
    check (expected_discharge_date <= (admitted_at at time zone 'UTC')::date + 366)
);
create unique index one_active_admission_per_patient on admission (patient_id) where status = 'ACTIVE';
create index admission_by_patient on admission (patient_id, admitted_at desc);
create index active_admission_by_attending on admission (attending_doctor_id) where status = 'ACTIVE';

create table bed_stay (
    admission_id    uuid         not null references admission (id),
    seq             smallint     not null check (seq >= 1),
    bed_id          uuid         not null,
    ward_id         uuid         not null,
    started_at      timestamptz  not null,
    ended_at        timestamptz,
    transfer_reason varchar(300),
    primary key (admission_id, seq),
    foreign key (bed_id, ward_id) references bed (id, ward_id),
    check (ended_at is null or ended_at >= started_at),
    check ((seq = 1) = (transfer_reason is null)),
    -- No two stays on the same bed overlap. Ranges are half-open, so a stay ending at 10:00 and the next starting at
    -- 10:00 on the same bed do not conflict; an open stay runs to infinity.
    constraint bed_stays_do_not_overlap exclude using gist (
        bed_id with =,
        tstzrange(started_at, coalesce(ended_at, 'infinity'::timestamptz), '[)') with &&)
);
create unique index one_open_stay_per_admission on bed_stay (admission_id) where ended_at is null;
create index open_stay_by_ward on bed_stay (ward_id) where ended_at is null;

-- Procedures ----------------------------------------------------------------------------------------------------------

create table procedure_type (
    code   varchar(24)  primary key check (code ~ '^[A-Z][A-Z0-9-]{1,23}$'),
    name   varchar(120) not null check (length(btrim(name)) > 0),
    active boolean      not null default true
);

create table procedure_order (
    id           uuid          primary key,
    admission_id uuid          not null,
    patient_id   uuid          not null,
    code         varchar(24)   not null references procedure_type (code),
    priority     varchar(8)    not null check (priority in ('STAT', 'URGENT', 'ROUTINE')),
    instructions varchar(1000),
    due_at       timestamptz   not null,
    ordered_by   uuid          not null references staff_member (id),
    ordered_at   timestamptz   not null,
    status       varchar(10)   not null default 'PENDING' check (status in ('PENDING', 'COMPLETED', 'CANCELLED')),
    closed_by    uuid          references staff_member (id),
    closed_at    timestamptz,
    closing_note varchar(2000),
    version      bigint        not null default 0 check (version >= 0),
    foreign key (admission_id, patient_id) references admission (id, patient_id),
    check ((status <> 'PENDING') = (closed_by is not null and closed_at is not null)),
    check (status <> 'CANCELLED' or closing_note is not null),
    check (closed_at is null or closed_at >= ordered_at)
);
create index procedure_order_by_admission on procedure_order (admission_id, ordered_at);
create index pending_procedure_order on procedure_order (admission_id, priority, due_at) where status = 'PENDING';

-- Audit trail ---------------------------------------------------------------------------------------------------------

create table audit_event (
    id           uuid        primary key,
    occurred_at  timestamptz not null,
    actor_id     uuid        not null,                         -- no foreign key: the trail outlives anything it names
    action       varchar(40) not null,
    subject_type varchar(30) not null,
    subject_id   varchar(64) not null,
    patient_id   uuid,
    details      jsonb       not null default '{}'::jsonb check (jsonb_typeof(details) = 'object')
);
create index audit_by_patient on audit_event (patient_id, occurred_at) where patient_id is not null;
create index audit_by_subject on audit_event (subject_type, subject_id, occurred_at);
create index audit_by_actor on audit_event (actor_id, occurred_at);

-- Idempotency ---------------------------------------------------------------------------------------------------------

create table idempotency_record (
    actor_id        uuid        not null,
    idempotency_key uuid        not null,
    operation       varchar(40) not null,
    fingerprint     char(64)    not null,
    result_id       uuid,
    created_at      timestamptz not null,
    primary key (actor_id, idempotency_key)
);
create index idempotency_record_age on idempotency_record (created_at);   -- for purging records older than a day

-- Triggers ------------------------------------------------------------------------------------------------------------

create function audit_event_is_append_only() returns trigger language plpgsql as $$
begin
    raise exception 'audit_event is append-only' using errcode = '23514';
end
$$;

create trigger audit_event_no_update_or_delete before update or delete on audit_event
    for each row execute function audit_event_is_append_only();
create trigger audit_event_no_truncate before truncate on audit_event
    for each statement execute function audit_event_is_append_only();

-- Procedure orders belong to the stay: once the admission is discharged they are frozen.
create function procedure_order_requires_active_admission() returns trigger language plpgsql as $$
begin
    if (select status from admission where id = new.admission_id) <> 'ACTIVE' then
        raise exception 'procedure orders of a discharged admission cannot change' using errcode = '23514';
    end if;
    return new;
end
$$;

create trigger procedure_order_active_admission before insert or update on procedure_order
    for each row execute function procedure_order_requires_active_admission();

-- Checked at commit, after all statements of the transaction: the admission's stays and orders agree with its status.
create function admission_is_consistent() returns trigger language plpgsql as $$
declare
    adm         admission%rowtype;
    adm_id      uuid;
    open_stays  int;
    last_end    timestamptz;
    first_start timestamptz;
    pending     int;
begin
    -- NEW has different columns per table, so read the admission id in a branch for each.
    if tg_table_name = 'admission' then
        adm_id := new.id;
    else
        adm_id := new.admission_id;
    end if;
    select * into adm from admission where id = adm_id;
    if not found then
        return null;
    end if;
    select count(*) filter (where ended_at is null), max(ended_at), min(started_at)
      into open_stays, last_end, first_start
      from bed_stay where admission_id = adm.id;
    if first_start is null or first_start <> adm.admitted_at then
        raise exception 'admission % must start with a bed stay at its admission time', adm.id using errcode = '23514';
    end if;
    if adm.status = 'ACTIVE' and open_stays <> 1 then
        raise exception 'active admission % must have exactly one open bed stay', adm.id using errcode = '23514';
    end if;
    if adm.status = 'DISCHARGED' then
        if open_stays <> 0 or last_end <> adm.discharged_at then
            raise exception 'discharged admission % must have its last stay end at discharge', adm.id
                using errcode = '23514';
        end if;
        select count(*) into pending from procedure_order where admission_id = adm.id and status = 'PENDING';
        if pending > 0 then
            raise exception 'discharged admission % still has pending procedures', adm.id using errcode = '23514';
        end if;
    end if;
    return null;
end
$$;

create constraint trigger admission_consistent after insert or update on admission
    deferrable initially deferred for each row execute function admission_is_consistent();
create constraint trigger bed_stay_consistent after insert or update on bed_stay
    deferrable initially deferred for each row execute function admission_is_consistent();
