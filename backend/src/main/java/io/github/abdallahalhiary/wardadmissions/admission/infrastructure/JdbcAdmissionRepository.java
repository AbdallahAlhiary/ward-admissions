package io.github.abdallahalhiary.wardadmissions.admission.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.date;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionStatus;
import io.github.abdallahalhiary.wardadmissions.admission.domain.BedStay;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Discharge;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Admissions are stored as one {@code admission} row plus one {@code bed_stay} row per bed, numbered from 1. Loading
 * reads the admission rows first and then all their stays in a single query, so a list of admissions costs two
 * statements however long it is.
 */
public final class JdbcAdmissionRepository implements AdmissionRepository {

    private static final String COLUMNS = """
            a.id, a.patient_id, a.attending_doctor_id, a.admitted_by, a.reason, a.admitted_at,
            a.expected_discharge_date, a.status, a.discharged_at, a.discharge_disposition, a.discharge_note,
            a.discharged_by, a.version""";

    private final JdbcClient jdbc;

    public JdbcAdmissionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Admission> findById(AdmissionId id) {
        return load("select " + COLUMNS + " from admission a where a.id = ?", id.value()).stream()
                .findFirst();
    }

    @Override
    public Optional<Admission> findActiveByPatient(PatientId patient) {
        return load(
                        "select " + COLUMNS + " from admission a where a.patient_id = ? and a.status = 'ACTIVE'",
                        patient.value())
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Admission> findActiveByBed(BedId bed) {
        return load("select " + COLUMNS + """
                         from admission a
                         join bed_stay s on s.admission_id = a.id and s.ended_at is null
                        where s.bed_id = ? and a.status = 'ACTIVE'""", bed.value()).stream().findFirst();
    }

    @Override
    public List<Admission> findByPatient(PatientId patient) {
        return load(
                "select " + COLUMNS + " from admission a where a.patient_id = ? order by a.admitted_at desc, a.id",
                patient.value());
    }

    @Override
    public List<Admission> findActiveInWard(WardId ward) {
        return load("select " + COLUMNS + """
                         from admission a
                         join bed_stay s on s.admission_id = a.id and s.ended_at is null
                        where s.ward_id = ? and a.status = 'ACTIVE'
                        order by a.admitted_at, a.id""", ward.value());
    }

    @Override
    public long countActiveAttendedBy(StaffId doctor) {
        return jdbc.sql("select count(*) from admission where attending_doctor_id = ? and status = 'ACTIVE'")
                .param(doctor.value())
                .query(Long.class)
                .single();
    }

    @Override
    public void insert(Admission a) {
        jdbc.sql("""
                        insert into admission (id, patient_id, attending_doctor_id, admitted_by, reason, admitted_at,
                                               expected_discharge_date, status, discharged_at, discharge_disposition,
                                               discharge_note, discharged_by, version)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        a.id().value(),
                        a.patientId().value(),
                        a.attendingDoctorId().value(),
                        a.admittedBy().value(),
                        a.reason(),
                        utc(a.admittedAt()),
                        a.expectedDischargeDate(),
                        a.status().name(),
                        dischargedAt(a),
                        dischargeDisposition(a),
                        dischargeNote(a),
                        dischargedBy(a),
                        a.version())
                .update();
        for (int i = 0; i < a.stays().size(); i++) {
            insertStay(a.id(), i + 1, a.stays().get(i));
        }
    }

    /**
     * Writes the admission row only if nobody changed it since it was read, then brings the stays up to date: the
     * stays already stored are only ever closed (a stay's bed and start never change), and new stays are appended.
     * The stored stay is closed before the next one is inserted, so the exclusion constraint sees the same order of
     * events as the ward did.
     */
    @Override
    public Admission update(Admission a) {
        int updated = jdbc.sql("""
                        update admission
                           set attending_doctor_id = ?, expected_discharge_date = ?, status = ?, discharged_at = ?,
                               discharge_disposition = ?, discharge_note = ?, discharged_by = ?,
                               version = version + 1
                         where id = ? and version = ?""")
                .params(
                        a.attendingDoctorId().value(),
                        a.expectedDischargeDate(),
                        a.status().name(),
                        dischargedAt(a),
                        dischargeDisposition(a),
                        dischargeNote(a),
                        dischargedBy(a),
                        a.id().value(),
                        a.version())
                .update();
        if (updated != 1) {
            long current = jdbc.sql("select version from admission where id = ?")
                    .param(a.id().value())
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() -> new NotFoundException("admission", a.id()));
            throw ConflictException.staleVersion("admission", a.id(), a.version(), current);
        }
        int stored = jdbc.sql("select count(*) from bed_stay where admission_id = ?")
                .param(a.id().value())
                .query(Integer.class)
                .single();
        if (stored > a.stays().size()) {
            throw new IllegalStateException("admission " + a.id() + " lost bed stays");
        }
        for (int i = 0; i < stored; i++) {
            BedStay stay = a.stays().get(i);
            if (!stay.isOpen()) {
                jdbc.sql("update bed_stay set ended_at = ? where admission_id = ? and seq = ? and ended_at is null")
                        .params(utc(stay.endedAt()), a.id().value(), i + 1)
                        .update();
            }
        }
        for (int i = stored; i < a.stays().size(); i++) {
            insertStay(a.id(), i + 1, a.stays().get(i));
        }
        return a.withVersion(a.version() + 1);
    }

    @Override
    public Admission lock(AdmissionId id) {
        jdbc.sql("select id from admission where id = ? for update")
                .param(id.value())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new NotFoundException("admission", id));
        return findById(id).orElseThrow(() -> new NotFoundException("admission", id));
    }

    private void insertStay(AdmissionId admission, int seq, BedStay s) {
        jdbc.sql("""
                        insert into bed_stay (admission_id, seq, bed_id, ward_id, started_at, ended_at, transfer_reason)
                        values (?, ?, ?, ?, ?, ?, ?)""")
                .params(
                        admission.value(),
                        seq,
                        s.bedId().value(),
                        s.wardId().value(),
                        utc(s.startedAt()),
                        utc(s.endedAt()),
                        s.transferReason())
                .update();
    }

    private List<Admission> load(String sql, Object... params) {
        List<Row> rows = jdbc.sql(sql)
                .params(params)
                .query(JdbcAdmissionRepository::mapRow)
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        UUID[] ids = rows.stream().map(r -> r.id).toArray(UUID[]::new);
        Map<UUID, List<BedStay>> stays = new HashMap<>();
        jdbc.sql("""
                        select admission_id, bed_id, ward_id, started_at, ended_at, transfer_reason
                          from bed_stay where admission_id = any (?::uuid[])
                         order by admission_id, seq""").param(ids).query(rs -> {
            stays.computeIfAbsent(uuid(rs, "admission_id"), k -> new ArrayList<>())
                    .add(new BedStay(
                            new BedId(uuid(rs, "bed_id")),
                            new WardId(uuid(rs, "ward_id")),
                            instant(rs, "started_at"),
                            instant(rs, "ended_at"),
                            rs.getString("transfer_reason")));
        });
        return rows.stream()
                .map(r -> r.toAdmission(stays.getOrDefault(r.id, List.of())))
                .toList();
    }

    private static Object dischargedAt(Admission a) {
        return a.discharge() == null ? null : utc(a.discharge().at());
    }

    private static String dischargeDisposition(Admission a) {
        return a.discharge() == null ? null : a.discharge().disposition().name();
    }

    private static String dischargeNote(Admission a) {
        return a.discharge() == null ? null : a.discharge().note();
    }

    private static UUID dischargedBy(Admission a) {
        return a.discharge() == null ? null : a.discharge().by().value();
    }

    private static Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        String disposition = rs.getString("discharge_disposition");
        Discharge discharge = disposition == null
                ? null
                : new Discharge(
                        instant(rs, "discharged_at"),
                        DischargeDisposition.valueOf(disposition),
                        rs.getString("discharge_note"),
                        new StaffId(uuid(rs, "discharged_by")));
        return new Row(
                uuid(rs, "id"),
                new PatientId(uuid(rs, "patient_id")),
                new StaffId(uuid(rs, "attending_doctor_id")),
                rs.getString("reason"),
                instant(rs, "admitted_at"),
                new StaffId(uuid(rs, "admitted_by")),
                date(rs, "expected_discharge_date"),
                AdmissionStatus.valueOf(rs.getString("status")),
                discharge,
                rs.getLong("version"));
    }

    private record Row(
            UUID id,
            PatientId patientId,
            StaffId attending,
            String reason,
            java.time.Instant admittedAt,
            StaffId admittedBy,
            java.time.LocalDate expectedDischarge,
            AdmissionStatus status,
            Discharge discharge,
            long version) {

        Admission toAdmission(List<BedStay> stays) {
            return new Admission(
                    new AdmissionId(id),
                    patientId,
                    attending,
                    reason,
                    admittedAt,
                    admittedBy,
                    expectedDischarge,
                    status,
                    stays,
                    discharge,
                    version);
        }
    }
}
