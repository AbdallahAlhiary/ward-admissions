package io.github.abdallahalhiary.wardadmissions.shared.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Idempotency records keyed by (actor, key). The claim is an INSERT ... ON CONFLICT DO NOTHING on that primary key:
 * if another transaction inserted the same key and has not committed yet, PostgreSQL makes this INSERT wait for it.
 * When that transaction commits we read its outcome; when it rolls back our INSERT goes ahead and we own the key. Two
 * attempts with the same key therefore never both act.
 */
public final class JdbcIdempotencyStore implements IdempotencyStore {

    private final JdbcClient jdbc;

    public JdbcIdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Outcome> claim(
            StaffId actor, IdempotencyKey key, String operation, String fingerprint, Instant at) {
        int inserted = jdbc.sql("""
                        insert into idempotency_record (actor_id, idempotency_key, operation, fingerprint, created_at)
                        values (?, ?, ?, ?, ?)
                        on conflict (actor_id, idempotency_key) do nothing""")
                .params(actor.value(), key.value(), operation, fingerprint, utc(at))
                .update();
        if (inserted == 1) {
            return Optional.empty();
        }
        // In READ COMMITTED a new statement sees the row the conflicting transaction committed.
        return Optional.of(jdbc.sql("""
                        select operation, fingerprint, result_id from idempotency_record
                         where actor_id = ? and idempotency_key = ?""")
                .params(actor.value(), key.value())
                .query((rs, row) ->
                        new Outcome(rs.getString("operation"), rs.getString("fingerprint"), uuid(rs, "result_id")))
                .single());
    }

    @Override
    public void complete(StaffId actor, IdempotencyKey key, UUID resultId) {
        int updated = jdbc.sql("""
                        update idempotency_record set result_id = ?
                         where actor_id = ? and idempotency_key = ? and result_id is null""").params(resultId, actor.value(), key.value()).update();
        if (updated != 1) {
            throw new IllegalStateException("idempotency key was not claimed in this transaction");
        }
    }

    /** Deletes records created before {@code cutoff}; returns how many. Keys are only meant to cover retries. */
    public int purgeOlderThan(Instant cutoff) {
        return jdbc.sql("delete from idempotency_record where created_at < ?")
                .param(utc(cutoff))
                .update();
    }
}
