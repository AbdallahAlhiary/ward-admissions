-- Demo deployments only. This file is in classpath:db/demo, which Flyway reads only when the deployment lists it in
-- spring.flyway.locations (WARD_DEMO=true does that). A real deployment never has this function, so no setting or
-- bug in the application can wipe a real database through it.
--
-- demo_reset() empties every table so the demo can be seeded again from scratch. It runs as the schema owner
-- (security definer) because ward_app may not delete clinical records or the audit trail. It refuses to run unless
-- the demo marker below is present, and takes a transaction-level advisory lock so two resets cannot interleave.

insert into system_setting (setting_key, setting_value, updated_by)
values ('demo.enabled', 'true', 'migration')
on conflict (setting_key) do update set setting_value = 'true', updated_at = now(), updated_by = 'migration';

create or replace function demo_reset() returns void
    language plpgsql
    security definer
    set search_path = public, pg_temp
as $$
begin
    if coalesce((select setting_value from system_setting where setting_key = 'demo.enabled'), 'false') <> 'true' then
        raise exception 'demo reset is not enabled on this database' using errcode = '42501';
    end if;
    perform pg_advisory_xact_lock(hashtext('ward-admissions.demo-reset'));

    alter table audit_event disable trigger audit_event_no_truncate;
    truncate audit_event, procedure_order, bed_stay, admission, patient, staff_ward, staff_credential,
             spring_session_attributes, spring_session, login_throttle, idempotency_record,
             bed, room, ward, procedure_type, staff_member
        restart identity;
    alter table audit_event enable trigger audit_event_no_truncate;
    alter sequence hospital_number_seq restart;
end
$$;

revoke all on function demo_reset() from public;
grant execute on function demo_reset() to ward_app;
