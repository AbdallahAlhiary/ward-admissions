package io.github.abdallahalhiary.wardadmissions.demo.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** When a demo service that has just started decides its data is too old to show. */
class DemoServiceStalenessTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final Duration SIX_HOURS = Duration.ofHours(6);

    @Test
    void dataFromTheLastSixHoursIsKept() {
        assertThat(DemoService.isStale(NOW.minus(Duration.ofHours(5)), NOW, SIX_HOURS))
                .isFalse();
        assertThat(DemoService.isStale(NOW.minus(SIX_HOURS), NOW, SIX_HOURS)).isFalse();
    }

    @Test
    void dataOlderThanThatOrWithNoResetOnRecordIsReplaced() {
        assertThat(DemoService.isStale(NOW.minus(SIX_HOURS.plusSeconds(1)), NOW, SIX_HOURS))
                .isTrue();
        assertThat(DemoService.isStale(NOW.minus(Duration.ofDays(9)), NOW, SIX_HOURS))
                .isTrue();
        assertThat(DemoService.isStale(null, NOW, SIX_HOURS)).isTrue();
    }
}
