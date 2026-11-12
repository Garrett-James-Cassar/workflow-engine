-- soc2.4: the same rule as db/migration/V5 (Postgres triggers) for the in-memory H2 the tests run on: audit_log accepts
-- inserts and reads; UPDATE and DELETE are rejected. The trigger is Java source compiled by H2, so no class has to ship.
create trigger audit_log_no_update before update on audit_log for each row as $$
org.h2.api.Trigger create() {
    return new org.h2.tools.TriggerAdapter() {
        public void fire(java.sql.Connection conn, java.sql.ResultSet oldRow, java.sql.ResultSet newRow) throws java.sql.SQLException {
            throw new java.sql.SQLException("audit_log is append-only: UPDATE is not allowed", "42501");
        }
    };
}
$$;

create trigger audit_log_no_delete before delete on audit_log for each row as $$
org.h2.api.Trigger create() {
    return new org.h2.tools.TriggerAdapter() {
        public void fire(java.sql.Connection conn, java.sql.ResultSet oldRow, java.sql.ResultSet newRow) throws java.sql.SQLException {
            throw new java.sql.SQLException("audit_log is append-only: DELETE is not allowed", "42501");
        }
    };
}
$$;
