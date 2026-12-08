package io.github.abdallahalhiary.wardadmissions.platform.web;

import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;

/** Small helpers every controller uses, so headers and created responses look the same everywhere. */
public final class ApiRequests {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private ApiRequests() {}

    /**
     * The client's key for one intended action (a UUID made when the form opened). Required on every request that
     * creates something or moves a patient, so a retried request never acts twice.
     */
    public static IdempotencyKey idempotencyKey(String header) {
        if (header == null || header.isBlank()) {
            throw ValidationException.of(IDEMPOTENCY_KEY, "header is required: a UUID that stays the same on retries");
        }
        try {
            return new IdempotencyKey(UUID.fromString(header.strip()));
        } catch (IllegalArgumentException e) {
            throw ValidationException.of(IDEMPOTENCY_KEY, "must be a UUID");
        }
    }

    public static ResponseEntity<Created> created(String path, UUID id) {
        return ResponseEntity.created(URI.create(path + "/" + id)).body(new Created(id));
    }

    public record Created(UUID id) {}
}
