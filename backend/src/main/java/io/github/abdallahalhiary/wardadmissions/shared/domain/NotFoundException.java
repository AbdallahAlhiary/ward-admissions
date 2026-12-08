package io.github.abdallahalhiary.wardadmissions.shared.domain;

@SuppressWarnings("serial")
public final class NotFoundException extends DomainException {

    private final String entity;

    public NotFoundException(String entity, Object id) {
        super(
                entity.toUpperCase(java.util.Locale.ROOT).replace(' ', '_') + "_NOT_FOUND",
                entity + " " + id + " does not exist");
        this.entity = entity;
    }

    public String entity() {
        return entity;
    }
}
