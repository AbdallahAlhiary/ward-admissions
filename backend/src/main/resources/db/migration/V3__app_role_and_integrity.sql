-- Stage 3: least-privilege application role, ordered audit trail, and a database backstop for procedure orders
-- racing a discharge.

-- Audit events read back in the order they were written. Several events of one transaction share a timestamp, so
-- occurred_at alone cannot order them. Identity values are not reused, so gaps only mean rolled-back inserts.
alter table audit_event add column seq bigint generated always as identity;
create unique index audit_event_seq on audit_event (seq);

-- A procedure order may only be written while its admission is active. Taking FOR SHARE on the admission row makes
-- this check wait for a discharge that is in progress (the discharge holds the row for update) and then re-read the
-- committed status, instead of trusting a snapshot taken before the discharge committed. The application already
-- serialises both on the admission lock; this closes the gap for any writer that does not.
create or replace function procedure_order_requires_active_admission() returns trigger language plpgsql as $$
declare
    current_status varchar(10);
begin
    select status into current_status from admission where id = new.admission_id for share;
    if current_status is distinct from 'ACTIVE' then
        raise exception 'procedure orders of a discharged admission cannot change' using errcode = '23514';
    end if;
    return new;
end
$$;

-- The application connects as a member of ward_app; migrations run as the schema owner. ward_app can read and write
-- rows but cannot change the schema, cannot rewrite or delete audit events, and cannot delete clinical records.
-- The role is created here without a login; each environment creates its own login role inside it, for example
--   create role ward_api login password '...' in role ward_app;
do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'ward_app') then
        create role ward_app nologin;
    end if;
end
$$;

grant usage on schema public to ward_app;

grant select                 on system_setting, flyway_schema_history to ward_app;
grant select, insert, update on staff_member, ward, room, bed, patient, admission, bed_stay, procedure_type,
                                procedure_order to ward_app;
grant select, insert, delete on staff_ward to ward_app;                -- ward assignments are replaced as a set
grant select, insert         on audit_event to ward_app;               -- append-only, also enforced by triggers
grant select, insert, update, delete on idempotency_record to ward_app; -- delete: purge of expired keys
grant usage                  on sequence hospital_number_seq to ward_app;

-- Note: ward_app can technically read staff_member.password_hash. Keeping it out of every query except the login
-- query (Stage 4) is a code rule, checked by review, not a database guarantee.
