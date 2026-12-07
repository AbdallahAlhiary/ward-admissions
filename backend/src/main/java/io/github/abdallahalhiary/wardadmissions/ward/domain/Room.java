package io.github.abdallahalhiary.wardadmissions.ward.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.util.Objects;

/**
 * A room on a ward. Smart Care stored a free-form capacity number per room and accepted 0 or negative values; here a
 * room's capacity is simply the beds that exist in it.
 */
public record Room(RoomId id, WardId wardId, String name) {

    public Room {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(wardId, "wardId");
        Objects.requireNonNull(name, "name");
    }

    public static Room create(WardId wardId, String name) {
        Checks checks = Checks.start();
        checks.notNull(wardId, "wardId");
        String cleanName = checks.text("name", name, 40);
        checks.throwIfInvalid();
        return new Room(RoomId.random(), wardId, cleanName);
    }
}
