-- soc2.4 (fleet SOC2.md CC7.2 / CC4.1): audit_log is append-only in the database, whoever connects. A row can be
-- inserted and read; UPDATE, DELETE and TRUNCATE are rejected by triggers, so a bug or a stolen credential cannot
-- rewrite history. Retention: rows are kept at least 12 months; nothing purges them (see docs/RESOURCES.md).
-- The in-memory H2 the tests run on has its own copy of the migrations (src/test/resources/db/migration-h2); its V5 rejects the same statements.
create function audit_log_append_only() returns trigger language plpgsql as $$
begin
    raise exception 'audit_log is append-only: % is not allowed', tg_op using errcode = 'insufficient_privilege';
end;
$$;

create trigger audit_log_no_update_delete before update or delete on audit_log
    for each row execute function audit_log_append_only();

create trigger audit_log_no_truncate before truncate on audit_log
    for each statement execute function audit_log_append_only();
