package io.github.abdallahalhiary.wardadmissions.patient.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.date;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.domain.HospitalNumber;
import io.github.abdallahalhiary.wardadmissions.patient.domain.NameKey;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientDetails;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcPatientRepository implements PatientRepository {

    private static final String COLUMNS = """
            id, hospital_number, given_name, family_name, date_of_birth, sex, phone, registered_at, version""";

    private final JdbcClient jdbc;

    public JdbcPatientRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Patient> findById(PatientId id) {
        return jdbc.sql("select " + COLUMNS + " from patient where id = ?")
                .param(id.value())
                .query(JdbcPatientRepository::map)
                .optional();
    }

    @Override
    public Optional<Patient> findByHospitalNumber(HospitalNumber number) {
        return jdbc.sql("select " + COLUMNS + " from patient where hospital_number = ?")
                .param(number.value())
                .query(JdbcPatientRepository::map)
                .optional();
    }

    @Override
    public List<Patient> findByNameKeyAndBirthDate(NameKey nameKey, LocalDate dateOfBirth) {
        return jdbc.sql("select " + COLUMNS
                        + " from patient where name_key = ? and date_of_birth = ? order by hospital_number")
                .param(nameKey.value())
                .param(dateOfBirth)
                .query(JdbcPatientRepository::map)
                .list();
    }

    /**
     * Every query word must start a word of the stored name key. The words travel as one array parameter and are
     * escaped for LIKE, so user input never becomes SQL or a wildcard. The longest word also filters through the
     * trigram index.
     */
    @Override
    public List<Patient> searchByName(NameKey query, int limit) {
        String[] words = Arrays.stream(query.value().split(" "))
                .filter(w -> !w.isEmpty())
                .map(JdbcPatientRepository::escapeLike)
                .toArray(String[]::new);
        String longest = Arrays.stream(words)
                .max(java.util.Comparator.comparingInt(String::length))
                .orElse("");
        return jdbc.sql("select " + COLUMNS + """
                         from patient p
                        where p.name_key like ? escape '\\'
                          and not exists (
                                select 1 from unnest(?::text[]) as w(word)
                                 where (' ' || p.name_key) not like ('% ' || w.word || '%') escape '\\')
                        order by p.family_name, p.given_name, p.hospital_number
                        limit ?""")
                .param("%" + longest + "%")
                .param(words)
                .param(limit)
                .query(JdbcPatientRepository::map)
                .list();
    }

    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @Override
    public HospitalNumber nextHospitalNumber() {
        long next = jdbc.sql("select nextval('hospital_number_seq')")
                .query(Long.class)
                .single();
        return HospitalNumber.fromSequence(next);
    }

    @Override
    public void insert(Patient p) {
        PatientDetails d = p.details();
        jdbc.sql("""
                        insert into patient (id, hospital_number, given_name, family_name, name_key, date_of_birth,
                                             sex, phone, registered_at, version)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        p.id().value(),
                        p.hospitalNumber().value(),
                        d.givenName(),
                        d.familyName(),
                        d.nameKey().value(),
                        d.dateOfBirth(),
                        d.sex().name(),
                        d.phone(),
                        utc(p.registeredAt()),
                        p.version())
                .update();
    }

    @Override
    public Patient update(Patient p) {
        PatientDetails d = p.details();
        int updated = jdbc.sql("""
                        update patient set given_name = ?, family_name = ?, name_key = ?, date_of_birth = ?, sex = ?,
                                           phone = ?, version = version + 1
                         where id = ? and version = ?""")
                .params(
                        d.givenName(),
                        d.familyName(),
                        d.nameKey().value(),
                        d.dateOfBirth(),
                        d.sex().name(),
                        d.phone(),
                        p.id().value(),
                        p.version())
                .update();
        if (updated != 1) {
            Patient current = findById(p.id()).orElseThrow(() -> new NotFoundException("patient", p.id()));
            throw ConflictException.staleVersion("patient", p.id(), p.version(), current.version());
        }
        return p.withVersion(p.version() + 1);
    }

    @Override
    public Patient lock(PatientId id) {
        return jdbc.sql("select " + COLUMNS + " from patient where id = ? for update")
                .param(id.value())
                .query(JdbcPatientRepository::map)
                .optional()
                .orElseThrow(() -> new NotFoundException("patient", id));
    }

    @Override
    public void lockRegistration(NameKey nameKey, LocalDate dateOfBirth) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param("patient-registration:" + nameKey.value() + ":" + dateOfBirth)
                .query((rs, n) -> null)
                .list();
    }

    static Patient map(ResultSet rs, int row) throws SQLException {
        return new Patient(
                new PatientId(uuid(rs, "id")),
                new HospitalNumber(rs.getString("hospital_number")),
                new PatientDetails(
                        rs.getString("given_name"),
                        rs.getString("family_name"),
                        date(rs, "date_of_birth"),
                        Sex.valueOf(rs.getString("sex")),
                        rs.getString("phone")),
                instant(rs, "registered_at"),
                rs.getLong("version"));
    }
}
