package io.github.abdallahalhiary.wardadmissions.patient.domain;

import java.text.Normalizer;
import java.util.Locale;

/**
 * The form of a name used to look for duplicates: case, accents, punctuation and spacing removed, so "Lina Haddad",
 * "LINA  HADDAD" and "Líña Hàddad" all match. Stored alongside the patient so the database can index it.
 */
public record NameKey(String value) {

    public static NameKey of(String givenName, String familyName) {
        String joined = (givenName + " " + familyName);
        String stripped = Normalizer.normalize(joined, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
        return new NameKey(stripped);
    }
}
