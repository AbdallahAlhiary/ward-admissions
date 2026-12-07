package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import io.github.abdallahalhiary.wardadmissions.shared.application.StorageUnavailableException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import java.sql.SQLException;
import java.util.Map;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * Turns PostgreSQL errors into the core's typed errors.
 *
 * <p>The services check every rule before writing, so a constraint violation here means two transactions raced past a
 * check or the code has a bug. The constraints that back a business rule are mapped to that rule, so the client gets
 * the same answer either way. Lock waits that time out and deadlocks become a retryable conflict. Lost connections
 * become {@link StorageUnavailableException}. Anything else is rethrown as is and reported as an internal error; its
 * SQL text and parameters are never put into a client-facing message.
 */
public final class PostgresErrors {

    private static final Map<String, BusinessRule> CONSTRAINT_RULES = Map.of(
            "one_active_admission_per_patient", BusinessRule.PATIENT_ALREADY_ADMITTED,
            "bed_stays_do_not_overlap", BusinessRule.BED_OCCUPIED,
            "staff_member_username_key", BusinessRule.USERNAME_TAKEN,
            "ward_code_key", BusinessRule.DUPLICATE_CODE,
            "room_name_per_ward", BusinessRule.DUPLICATE_CODE,
            "bed_label_per_ward", BusinessRule.DUPLICATE_CODE,
            "procedure_type_pkey", BusinessRule.DUPLICATE_CODE);

    private PostgresErrors() {}

    public static RuntimeException translate(RuntimeException e) {
        if (e instanceof CannotGetJdbcConnectionException
                || e instanceof CannotCreateTransactionException
                || e instanceof DataAccessResourceFailureException) {
            return new StorageUnavailableException("the database is not reachable right now", e);
        }
        SQLException sql = findSqlException(e);
        String state = sql == null ? null : sql.getSQLState();
        if (state == null) {
            return e instanceof QueryTimeoutException
                    ? new ConflictException(ConflictException.Reason.BUSY, "the record is busy; try again")
                    : e;
        }
        String constraint = constraintName(sql);
        BusinessRule rule = constraint == null ? null : CONSTRAINT_RULES.get(constraint);
        if (rule != null) {
            return new BusinessRuleException(
                    rule, "refused by the database: " + rule.name().toLowerCase(java.util.Locale.ROOT));
        }
        return switch (state) {
            // deadlock, serialization failure, lock_timeout, statement timeout
            case "40P01", "40001", "55P03", "57014" ->
                new ConflictException(ConflictException.Reason.BUSY, "the record is busy; try again");
            case "08000", "08001", "08003", "08004", "08006", "57P01", "57P02", "57P03", "53300" ->
                new StorageUnavailableException("the database is not reachable right now", e);
            default -> e;
        };
    }

    private static SQLException findSqlException(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException s) {
                return s;
            }
        }
        return null;
    }

    private static String constraintName(SQLException e) {
        if (e instanceof PSQLException p) {
            ServerErrorMessage m = p.getServerErrorMessage();
            return m == null ? null : m.getConstraint();
        }
        return null;
    }
}
