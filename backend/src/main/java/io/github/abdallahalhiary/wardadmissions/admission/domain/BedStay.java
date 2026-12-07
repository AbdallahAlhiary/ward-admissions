package io.github.abdallahalhiary.wardadmissions.admission.domain;

import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Instant;
import java.util.Objects;

/**
 * One continuous period in one bed. An admission is a sequence of stays with no gaps: a transfer ends the current stay
 * and starts the next at the same instant. The database enforces that stays on the same bed never overlap.
 */
public record BedStay(BedId bedId, WardId wardId, Instant startedAt, Instant endedAt, String transferReason) {

    public BedStay {
        Objects.requireNonNull(bedId, "bedId");
        Objects.requireNonNull(wardId, "wardId");
        Objects.requireNonNull(startedAt, "startedAt");
        if (endedAt != null && endedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("a stay cannot end before it starts");
        }
    }

    public boolean isOpen() {
        return endedAt == null;
    }

    BedStay endAt(Instant at) {
        return new BedStay(bedId, wardId, startedAt, at, transferReason);
    }
}
