package io.github.abdallahalhiary.wardadmissions.procedure.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcProcedureOrderRepository implements ProcedureOrderRepository {

    private static final String COLUMNS = """
            id, admission_id, patient_id, code, priority, instructions, due_at, ordered_by, ordered_at, status,
            closed_by, closed_at, closing_note, version""";

    private final JdbcClient jdbc;

    public JdbcProcedureOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ProcedureOrder> findById(ProcedureOrderId id) {
        return jdbc.sql("select " + COLUMNS + " from procedure_order where id = ?")
                .param(id.value())
                .query(JdbcProcedureOrderRepository::map)
                .optional();
    }

    @Override
    public List<ProcedureOrder> findByAdmission(AdmissionId admission) {
        return jdbc.sql("select " + COLUMNS + " from procedure_order where admission_id = ? order by ordered_at, id")
                .param(admission.value())
                .query(JdbcProcedureOrderRepository::map)
                .list();
    }

    @Override
    public List<ProcedureOrder> findPendingByAdmissions(Collection<AdmissionId> admissions) {
        if (admissions.isEmpty()) {
            return List.of();
        }
        UUID[] ids = admissions.stream().map(AdmissionId::value).toArray(UUID[]::new);
        return jdbc.sql("select " + COLUMNS + """
                         from procedure_order
                        where admission_id = any (?::uuid[]) and status = 'PENDING'
                        order by due_at, id""")
                .param(ids)
                .query(JdbcProcedureOrderRepository::map)
                .list();
    }

    @Override
    public void insert(ProcedureOrder o) {
        jdbc.sql("insert into procedure_order (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(
                        o.id().value(),
                        o.admissionId().value(),
                        o.patientId().value(),
                        o.code().value(),
                        o.priority().name(),
                        o.instructions(),
                        utc(o.dueAt()),
                        o.orderedBy().value(),
                        utc(o.orderedAt()),
                        o.status().name(),
                        o.closedBy() == null ? null : o.closedBy().value(),
                        utc(o.closedAt()),
                        o.closingNote(),
                        o.version())
                .update();
    }

    /** Only the closing columns ever change; what was ordered is fixed once placed. */
    @Override
    public ProcedureOrder update(ProcedureOrder o) {
        int updated = jdbc.sql("""
                        update procedure_order
                           set status = ?, closed_by = ?, closed_at = ?, closing_note = ?, version = version + 1
                         where id = ? and version = ?""")
                .params(
                        o.status().name(),
                        o.closedBy() == null ? null : o.closedBy().value(),
                        utc(o.closedAt()),
                        o.closingNote(),
                        o.id().value(),
                        o.version())
                .update();
        if (updated != 1) {
            long current = jdbc.sql("select version from procedure_order where id = ?")
                    .param(o.id().value())
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() -> new NotFoundException("procedure order", o.id()));
            throw ConflictException.staleVersion("procedure order", o.id(), o.version(), current);
        }
        return o.withVersion(o.version() + 1);
    }

    private static ProcedureOrder map(ResultSet rs, int row) throws SQLException {
        UUID closedBy = uuid(rs, "closed_by");
        return new ProcedureOrder(
                new ProcedureOrderId(uuid(rs, "id")),
                new AdmissionId(uuid(rs, "admission_id")),
                new PatientId(uuid(rs, "patient_id")),
                new ProcedureCode(rs.getString("code")),
                Priority.valueOf(rs.getString("priority")),
                rs.getString("instructions"),
                instant(rs, "due_at"),
                new StaffId(uuid(rs, "ordered_by")),
                instant(rs, "ordered_at"),
                OrderStatus.valueOf(rs.getString("status")),
                closedBy == null ? null : new StaffId(closedBy),
                instant(rs, "closed_at"),
                rs.getString("closing_note"),
                rs.getLong("version"));
    }
}
