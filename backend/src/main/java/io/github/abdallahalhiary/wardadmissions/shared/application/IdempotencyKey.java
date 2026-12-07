package io.github.abdallahalhiary.wardadmissions.shared.application;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.util.UUID;

/**
 * Client-generated id for one intended action. The browser creates it when a form opens and sends it with every
 * attempt, so a double click, a retry after a timeout or a resubmitted page produces the action once.
 */
public record IdempotencyKey(UUID value) {
    public IdempotencyKey {
        if (value == null) {
            throw ValidationException.of("idempotencyKey", "is required");
        }
    }

    public static IdempotencyKey random() {
        return new IdempotencyKey(UUID.randomUUID());
    }
}
