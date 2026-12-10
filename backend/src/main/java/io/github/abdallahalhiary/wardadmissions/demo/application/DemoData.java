package io.github.abdallahalhiary.wardadmissions.demo.application;

import java.time.Instant;
import java.util.Optional;

/** The demo's direct access to the database, beyond what the ordinary repositories allow. */
public interface DemoData {

    /** Empties every table. Only works on a database migrated with the demo location (see R__demo_reset.sql). */
    void wipe();

    /** True when there is no staff member at all: a new database, or one wiped but not yet seeded. */
    boolean empty();

    /** When the demo was last put back to its starting state, from the audit trail, so it survives a restart. */
    Optional<Instant> lastReset();
}
