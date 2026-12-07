package io.github.abdallahalhiary.wardadmissions.procedure.application;

import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import java.util.List;
import java.util.Optional;

public interface ProcedureCatalog {

    Optional<ProcedureType> find(ProcedureCode code);

    List<ProcedureType> all();

    void insert(ProcedureType type);

    void update(ProcedureType type);
}
