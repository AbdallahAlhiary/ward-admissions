package io.github.abdallahalhiary.wardadmissions.platform.time;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.support.TestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/**
 * Three kinds of time, kept apart:
 *
 * <ul>
 *   <li>event times are UTC instants, stored and returned unchanged whatever zone anything is configured with;
 *   <li>calendar rules ("not in the past", "not born in the future") use the hospital's date, Asia/Amman by default;
 *   <li>formatting for people happens at the edge (Stage 4) and never rewrites what was stored.
 * </ul>
 *
 * Amman is UTC+3 all year (Jordan stopped changing clocks in 2022), so 21:00 UTC is local midnight.
 */
class HospitalTimeTest {

    static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    static final Instant LAST_SECOND_OF_2_MARCH_IN_AMMAN = Instant.parse("2026-03-02T20:59:59Z");
    static final LocalDate MARCH_2 = LocalDate.of(2026, 3, 2);
    static final LocalDate MARCH_3 = LocalDate.of(2026, 3, 3);

    AdmissionId admitExpectingDischargeOn(Hospital h, PatientId patient, LocalDate expected) {
        return h.admissions.admit(
                h.drHaddad,
                IdempotencyKey.random(),
                new AdmitPatient(patient, h.med, null, h.drHaddad, "Observation", expected));
    }

    @Test
    void localMidnightNotUtcMidnightDecidesWhatTodayIs() {
        Hospital h = new Hospital(4, 2, LAST_SECOND_OF_2_MARCH_IN_AMMAN, AMMAN);
        PatientId lina = h.registerPatient("Lina", "Haddad");

        // 23:59:59 in Amman: a same-day discharge plan is still allowed.
        AdmissionId id = admitExpectingDischargeOn(h, lina, MARCH_2);
        assertThat(h.today()).isEqualTo(MARCH_2);

        // One second later it is 3 March in Amman (still 2 March in UTC): 2 March is now in the past.
        h.clock.advance(Duration.ofSeconds(1));
        assertThat(h.today()).isEqualTo(MARCH_3);
        assertThat(LocalDate.ofInstant(h.clock.instant(), ZoneOffset.UTC)).isEqualTo(MARCH_2);
        invalid("expectedDischargeDate", () -> h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, MARCH_2));
        h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, MARCH_3);
    }

    @Test
    void anExplicitlyConfiguredZoneMovesTheDateBoundary() {
        Hospital utc = new Hospital(4, 2, LAST_SECOND_OF_2_MARCH_IN_AMMAN.plusSeconds(1), ZoneOffset.UTC);
        PatientId lina = utc.registerPatient("Lina", "Haddad");

        // 21:00 UTC: in a hospital configured for UTC it is still 2 March, so a 2 March plan is accepted.
        AdmissionId id = admitExpectingDischargeOn(utc, lina, MARCH_2);
        assertThat(utc.admission(id).expectedDischargeDate()).isEqualTo(MARCH_2);
    }

    @Test
    void aBabyBornAfterLocalMidnightCanBeRegisteredBeforeUtcMidnight() {
        Instant oneThirtyInAmman = Instant.parse("2026-03-02T22:30:00Z");
        Hospital amman = new Hospital(1, 1, oneThirtyInAmman, AMMAN);
        RegisterPatient newborn = new RegisterPatient("Baby", "Haddad", MARCH_3, Sex.FEMALE, null, false);

        PatientId baby = amman.patients.register(amman.nurseMed, IdempotencyKey.random(), newborn);
        assertThat(amman.read(() -> amman.patientRepo.findById(baby))
                        .orElseThrow()
                        .details()
                        .dateOfBirth())
                .isEqualTo(MARCH_3);

        Hospital utc = new Hospital(1, 1, oneThirtyInAmman, ZoneOffset.UTC);
        invalid("dateOfBirth", () -> utc.patients.register(utc.nurseMed, IdempotencyKey.random(), newborn));
    }

    @Test
    void storedInstantsComeBackExactlyWhateverTheSessionTimeZone() throws Exception {
        Instant odd = Instant.parse("2026-03-02T20:59:59.123456Z");
        Hospital h = new Hospital(4, 2, odd, AMMAN);
        AdmissionId id = admitExpectingDischargeOn(h, h.registerPatient("Lina", "Haddad"), MARCH_2);

        Admission reloaded = h.admission(id);
        assertThat(reloaded.admittedAt()).isEqualTo(odd);
        assertThat(reloaded.stays().getFirst().startedAt()).isEqualTo(odd);

        // A client that sets its session to local time sees the same instant, displayed with a +03 offset.
        try (Connection c = TestDatabase.get().owner.getConnection()) {
            c.createStatement().execute("set timezone = 'Asia/Amman'");
            try (PreparedStatement ps = c.prepareStatement("select admitted_at, admitted_at::text from admission");
                    ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertThat(rs.getObject(1, OffsetDateTime.class).toInstant()).isEqualTo(odd);
                assertThat(rs.getString(2)).isEqualTo("2026-03-02 23:59:59.123456+03");
            }
            c.createStatement().execute("reset timezone");
        }
    }

    @Test
    void theProductionClockUsesTheConfiguredZoneAndDatabasePrecision() {
        Clock clock = ClockConfiguration.hospitalClock(AMMAN);
        assertThat(clock.getZone()).isEqualTo(AMMAN);
        // PostgreSQL keeps microseconds. A clock with nanoseconds would store a different instant than it returned,
        // and a reloaded record would not equal the one the service just wrote.
        for (int i = 0; i < 1_000; i++) {
            assertThat(clock.instant().getNano() % 1_000).isZero();
        }
    }
}
