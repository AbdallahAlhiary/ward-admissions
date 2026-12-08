package io.github.abdallahalhiary.wardadmissions.shared.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcDirectory implements Directory {

    private final JdbcClient jdbc;

    public JdbcDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Labels labels(
            Collection<WardId> wards,
            Collection<BedId> beds,
            Collection<StaffId> staff,
            Collection<ProcedureCode> procedures) {
        return new Labels(
                byId(
                        "select id, code as label from ward where id = any (?::uuid[])",
                        wards,
                        WardId::value,
                        WardId::new),
                byId("select id, label from bed where id = any (?::uuid[])", beds, BedId::value, BedId::new),
                byId(
                        "select id, display_name as label from staff_member where id = any (?::uuid[])",
                        staff,
                        StaffId::value,
                        StaffId::new),
                procedureNames(procedures));
    }

    private <K> Map<K, String> byId(
            String sql, Collection<K> keys, Function<K, UUID> toUuid, Function<UUID, K> fromUuid) {
        UUID[] ids =
                keys.stream().filter(Objects::nonNull).map(toUuid).distinct().toArray(UUID[]::new);
        Map<K, String> labels = new HashMap<>();
        if (ids.length == 0) {
            return labels;
        }
        jdbc.sql(sql).param(ids).query(rs -> {
            labels.put(fromUuid.apply(uuid(rs, "id")), rs.getString("label"));
        });
        return labels;
    }

    private Map<ProcedureCode, String> procedureNames(Collection<ProcedureCode> codes) {
        String[] values = codes.stream()
                .filter(Objects::nonNull)
                .map(ProcedureCode::value)
                .distinct()
                .toArray(String[]::new);
        Map<ProcedureCode, String> names = new HashMap<>();
        if (values.length == 0) {
            return names;
        }
        jdbc.sql("select code, name from procedure_type where code = any (?::text[])")
                .param(values)
                .query(rs -> {
                    names.put(ProcedureCode.parse(rs.getString("code")), rs.getString("name"));
                });
        return names;
    }
}
