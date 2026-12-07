package io.github.abdallahalhiary.wardadmissions.procedure.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** The procedure catalogue. Administrators maintain it; any signed-in staff member can read it. */
public final class ProcedureCatalogService {

    private final UseCaseSupport support;
    private final ProcedureCatalog catalog;

    public ProcedureCatalogService(UseCaseSupport support, ProcedureCatalog catalog) {
        this.support = support;
        this.catalog = catalog;
    }

    public ProcedureCode define(StaffId actorId, String code, String name) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "maintain the procedure catalogue");
            ProcedureType type = ProcedureType.define(code, name);
            if (catalog.find(type.code()).isPresent()) {
                throw new BusinessRuleException(
                        BusinessRule.DUPLICATE_CODE, "procedure code " + type.code() + " is in use");
            }
            catalog.insert(type);
            support.audit(actor, AuditAction.PROCEDURE_TYPE_DEFINED, "procedureType", type.code(), null, Map.of());
            return type.code();
        });
    }

    public void retire(StaffId actorId, ProcedureCode code) {
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "maintain the procedure catalogue");
            ProcedureType type = catalog.find(code).orElseThrow(() -> new NotFoundException("procedure type", code));
            type.requireActive();
            catalog.update(type.retire());
            support.audit(actor, AuditAction.PROCEDURE_TYPE_RETIRED, "procedureType", code, null, Map.of());
            return null;
        });
    }

    public List<ProcedureType> list(StaffId actorId) {
        return support.execute(
                actorId,
                actor -> catalog.all().stream()
                        .sorted(Comparator.comparing(t -> t.code().value()))
                        .toList());
    }
}
