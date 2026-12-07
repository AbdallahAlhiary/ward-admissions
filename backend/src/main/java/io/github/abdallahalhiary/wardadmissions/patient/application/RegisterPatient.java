package io.github.abdallahalhiary.wardadmissions.patient.application;

import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import java.time.LocalDate;

/**
 * @param confirmedNotDuplicate set after staff have looked at the possible duplicates the first attempt reported and
 *     confirmed this is a different person (e.g. two people with the same name and birthday)
 */
public record RegisterPatient(
        String givenName,
        String familyName,
        LocalDate dateOfBirth,
        Sex sex,
        String phone,
        boolean confirmedNotDuplicate) {}
