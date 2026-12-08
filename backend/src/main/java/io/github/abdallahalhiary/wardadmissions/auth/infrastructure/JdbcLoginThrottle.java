package io.github.abdallahalhiary.wardadmissions.auth.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;

import io.github.abdallahalhiary.wardadmissions.auth.application.LoginThrottle;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Attempt counters in PostgreSQL, so they hold across restarts and instances. One upsert per attempt: the row lock it
 * takes makes concurrent attempts on the same key count one after another, so a burst cannot slip past the limit.
 */
public final class JdbcLoginThrottle implements LoginThrottle {

    private final JdbcClient jdbc;

    public JdbcLoginThrottle(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Window recordAttempt(String key, Instant now, Duration window) {
        return jdbc.sql("""
                        insert into login_throttle as t (throttle_key, attempts, window_started_at)
                        values (:key, 1, :now)
                        on conflict (throttle_key) do update
                           set attempts = case when t.window_started_at <= :windowStart then 1 else t.attempts + 1 end,
                               window_started_at = case when t.window_started_at <= :windowStart then :now
                                                        else t.window_started_at end
                        returning attempts, window_started_at""")
                .param("key", key)
                .param("now", utc(now))
                .param("windowStart", utc(now.minus(window)))
                .query((rs, row) -> new Window(rs.getInt("attempts"), instant(rs, "window_started_at")))
                .single();
    }

    @Override
    public void clear(String key) {
        jdbc.sql("delete from login_throttle where throttle_key = ?").param(key).update();
    }

    @Override
    public void forgive(String key) {
        jdbc.sql("update login_throttle set attempts = greatest(attempts - 1, 0) where throttle_key = ?")
                .param(key)
                .update();
    }

    @Override
    public int purgeOlderThan(Instant cutoff) {
        return jdbc.sql("delete from login_throttle where window_started_at < ?")
                .param(utc(cutoff))
                .update();
    }
}
