package io.github.abdallahalhiary.wardadmissions.shared.domain;

/** A well-formed request that the current state of the hospital does not allow. */
@SuppressWarnings("serial")
public final class BusinessRuleException extends DomainException {

    private final BusinessRule rule;

    public BusinessRuleException(BusinessRule rule, String message) {
        super(rule.name(), message);
        this.rule = rule;
    }

    public BusinessRule rule() {
        return rule;
    }
}
