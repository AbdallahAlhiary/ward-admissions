package io.github.abdallahalhiary.wardadmissions.procedure.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.util.Objects;

/**
 * An entry in the procedure catalogue that administrators maintain. A type is retired rather than deleted, so
 * historic orders keep pointing at it.
 */
public record ProcedureType(ProcedureCode code, String name, boolean active) {

    public ProcedureType {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
    }

    public static ProcedureType define(String code, String name) {
        ProcedureCode parsed = ProcedureCode.parse(code);
        Checks checks = Checks.start();
        String cleanName = checks.text("name", name, 120);
        checks.throwIfInvalid();
        return new ProcedureType(parsed, cleanName, true);
    }

    public ProcedureType retire() {
        return new ProcedureType(code, name, false);
    }

    public void requireActive() {
        if (!active) {
            throw new BusinessRuleException(
                    BusinessRule.PROCEDURE_TYPE_INACTIVE, "procedure " + code + " has been retired from the catalogue");
        }
    }
}
