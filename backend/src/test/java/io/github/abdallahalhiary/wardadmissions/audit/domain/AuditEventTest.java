package io.github.abdallahalhiary.wardadmissions.audit.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditEventTest {

    static AuditEvent event(Map<String, String> details) {
        return AuditEvent.of(Instant.EPOCH, StaffId.random(), AuditAction.BED_CREATED, "bed", "b1", null, details);
    }

    @Test
    void detailsAreShortStructuredValues() {
        assertThat(event(Map.of("ward", "MED", "bed", "M-1")).details()).containsOnlyKeys("bed", "ward");
        assertThatThrownBy(() -> event(Map.of("note", "x".repeat(121)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> event(Map.of("note", "line\nbreak"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> event(Map.of("Bad Key", "x"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detailsCannotBeChangedAfterwards() {
        AuditEvent e = event(new java.util.HashMap<>(Map.of("ward", "MED")));
        assertThatThrownBy(() -> e.details().put("ward", "ICU")).isInstanceOf(UnsupportedOperationException.class);
    }
}
