-- Stage 4: staff credentials, login throttling, server-side sessions, and indexes for the reports.

-- Credentials --------------------------------------------------------------------------------------------------------
-- Kept apart from staff_member so that the ordinary staff queries cannot select a hash by accident; only the
-- credential adapter reads this table. The old column was never filled.
alter table staff_member drop column password_hash;

create table staff_credential (
    staff_id       uuid         primary key references staff_member (id),
    password_hash  varchar(200) not null check (password_hash ~ '^\{[a-z0-9]+\}'),  -- delegating encoder format
    changed_at     timestamptz  not null,
    -- Set when an administrator chooses the password: the owner must replace it before doing anything else.
    must_change    boolean      not null default false,
    -- Demonstration accounts: the environment owns their password and active state, so the application refuses to
    -- change either. A scheduled demo reset restores everything else.
    system_managed boolean      not null default false
);

-- Login throttling ---------------------------------------------------------------------------------------------------
-- One row per key (username, client address, or both), stored as a SHA-256 so that whatever someone typed into the
-- username box is never kept. Fixed windows: the count restarts when the window is older than the limit's period.
create table login_throttle (
    throttle_key      char(64)    primary key check (throttle_key ~ '^[0-9a-f]{64}$'),
    attempts          integer     not null check (attempts >= 0),
    window_started_at timestamptz not null
);
create index login_throttle_age on login_throttle (window_started_at);

-- Spring Session JDBC (schema-postgresql.sql from spring-session-jdbc 4.2.0, lower case) ----------------------------
create table spring_session (
    primary_id            char(36)     not null,
    session_id            char(36)     not null,
    creation_time         bigint       not null,
    last_access_time      bigint       not null,
    max_inactive_interval int          not null,
    expiry_time           bigint       not null,
    principal_name        varchar(100),
    constraint spring_session_pk primary key (primary_id)
);
create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id)
        references spring_session (primary_id) on delete cascade
);

-- Reports ------------------------------------------------------------------------------------------------------------
create index admission_by_admitted_at on admission (admitted_at);
create index admission_by_discharged_at on admission (discharged_at) where discharged_at is not null;
create index bed_stay_by_period on bed_stay (started_at, ended_at);
create index procedure_order_by_ordered_at on procedure_order (ordered_at);
create index audit_by_action on audit_event (action, seq);

-- Grants -------------------------------------------------------------------------------------------------------------
grant select, insert, update                 on staff_credential to ward_app;
grant select, insert, update, delete         on login_throttle to ward_app;     -- delete: purge of old windows
grant select, insert, update, delete         on spring_session, spring_session_attributes to ward_app;
