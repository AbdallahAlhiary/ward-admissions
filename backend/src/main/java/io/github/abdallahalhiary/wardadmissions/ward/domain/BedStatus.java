package io.github.abdallahalhiary.wardadmissions.ward.domain;

/**
 * Whether a bed can be used at all. Occupancy is not a status: a bed is occupied when an active admission's current
 * stay is on it, so the two facts can never disagree.
 */
public enum BedStatus {
    IN_SERVICE,
    OUT_OF_SERVICE
}
