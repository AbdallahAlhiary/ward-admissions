package io.github.abdallahalhiary.wardadmissions.ward.application;

import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;

/** Bed counts for one ward. No patient information: safe for administrators and any signed-in staff. */
public record WardOccupancy(WardId wardId, String code, String name, int beds, int occupied, int outOfService) {
    public int available() {
        return beds - occupied - outOfService;
    }
}
