package io.github.abdallahalhiary.wardadmissions.ward.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import java.util.Objects;

/**
 * A bed. It can be taken out of service (cleaning, repair, isolation) with a reason, which stops new admissions and
 * transfers into it; whether that is allowed while a patient occupies it is decided by the application service, which
 * knows about admissions.
 */
public record Bed(
        BedId id, WardId wardId, RoomId roomId, String label, BedStatus status, String outOfServiceReason, long version)
        implements Versioned {

    public Bed {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(wardId, "wardId");
        Objects.requireNonNull(roomId, "roomId");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(status, "status");
        if ((status == BedStatus.OUT_OF_SERVICE) != (outOfServiceReason != null)) {
            throw new IllegalArgumentException("a reason is recorded exactly when the bed is out of service");
        }
    }

    public static Bed create(Room room, String label) {
        Checks checks = Checks.start();
        checks.notNull(room, "roomId");
        String cleanLabel = checks.text("label", label, 20);
        checks.throwIfInvalid();
        return new Bed(BedId.random(), room.wardId(), room.id(), cleanLabel, BedStatus.IN_SERVICE, null, 0);
    }

    public Bed takeOutOfService(String reason) {
        if (status == BedStatus.OUT_OF_SERVICE) {
            throw new BusinessRuleException(
                    BusinessRule.BED_ALREADY_OUT_OF_SERVICE, "bed " + label + " is already out of service");
        }
        Checks checks = Checks.start();
        String cleanReason = checks.text("reason", reason, 200);
        checks.throwIfInvalid();
        return new Bed(id, wardId, roomId, label, BedStatus.OUT_OF_SERVICE, cleanReason, version);
    }

    public Bed returnToService() {
        if (status == BedStatus.IN_SERVICE) {
            throw new BusinessRuleException(BusinessRule.BED_ALREADY_IN_SERVICE, "bed " + label + " is in service");
        }
        return new Bed(id, wardId, roomId, label, BedStatus.IN_SERVICE, null, version);
    }

    public boolean inService() {
        return status == BedStatus.IN_SERVICE;
    }

    public void requireInService() {
        if (!inService()) {
            throw new BusinessRuleException(
                    BusinessRule.BED_OUT_OF_SERVICE, "bed " + label + " is out of service: " + outOfServiceReason);
        }
    }

    public Bed withVersion(long newVersion) {
        return new Bed(id, wardId, roomId, label, status, outOfServiceReason, newVersion);
    }
}
