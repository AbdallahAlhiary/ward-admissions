package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Conversions between JDBC values and the types the domain uses. Instants travel as UTC offsets. */
public final class Rows {

    private Rows() {}

    public static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    public static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public static LocalDate date(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDate.class);
    }

    public static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    /** Throws the core's not-found error if an UPDATE ... WHERE id = ? AND version = ? matched nothing. */
    public static void requireOneRow(int updated, Runnable whenNone) {
        if (updated == 0) {
            whenNone.run();
        }
        if (updated > 1) {
            throw new IllegalStateException("expected one row, updated " + updated);
        }
    }
}
