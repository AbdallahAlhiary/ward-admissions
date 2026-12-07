package io.github.abdallahalhiary.wardadmissions.procedure.infrastructure;

import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcProcedureCatalog implements ProcedureCatalog {

    private final JdbcClient jdbc;

    public JdbcProcedureCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ProcedureType> find(ProcedureCode code) {
        return jdbc.sql("select code, name, active from procedure_type where code = ?")
                .param(code.value())
                .query(JdbcProcedureCatalog::map)
                .optional();
    }

    @Override
    public List<ProcedureType> all() {
        return jdbc.sql("select code, name, active from procedure_type order by code")
                .query(JdbcProcedureCatalog::map)
                .list();
    }

    @Override
    public void insert(ProcedureType type) {
        jdbc.sql("insert into procedure_type (code, name, active) values (?, ?, ?)")
                .params(type.code().value(), type.name(), type.active())
                .update();
    }

    @Override
    public void update(ProcedureType type) {
        int updated = jdbc.sql("update procedure_type set name = ?, active = ? where code = ?")
                .params(type.name(), type.active(), type.code().value())
                .update();
        if (updated != 1) {
            throw new NotFoundException("procedure type", type.code());
        }
    }

    private static ProcedureType map(ResultSet rs, int row) throws SQLException {
        return new ProcedureType(
                new ProcedureCode(rs.getString("code")), rs.getString("name"), rs.getBoolean("active"));
    }
}
