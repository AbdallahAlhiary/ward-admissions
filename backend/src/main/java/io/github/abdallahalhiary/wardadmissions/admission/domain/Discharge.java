package io.github.abdallahalhiary.wardadmissions.admission.domain;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Objects;

public record Discharge(Instant at, DischargeDisposition disposition, String note, StaffId by) {
    public Discharge {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(by, "by");
    }
}
