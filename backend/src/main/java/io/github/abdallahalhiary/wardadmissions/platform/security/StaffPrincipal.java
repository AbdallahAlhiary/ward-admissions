package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.io.Serial;
import java.io.Serializable;
import java.util.UUID;
import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * Who a session belongs to. Stored in the session (in PostgreSQL), so it holds plain values only. The name is the
 * staff id: Spring Session indexes sessions by it, which is how all sessions of one person can be ended.
 *
 * <p>Use cases never trust the role here; they reload the staff member from the database on every call. The role is
 * kept only to answer "who am I" without a query, and the flag to send someone with a temporary password to the
 * change-password step.
 */
public record StaffPrincipal(UUID staffId, String username, String role, boolean passwordChangeRequired)
        implements AuthenticatedPrincipal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public StaffId id() {
        return new StaffId(staffId);
    }

    @Override
    public String getName() {
        return staffId.toString();
    }

    StaffPrincipal withPasswordChanged() {
        return new StaffPrincipal(staffId, username, role, false);
    }
}
