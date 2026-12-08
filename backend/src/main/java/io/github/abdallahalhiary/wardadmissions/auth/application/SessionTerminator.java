package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;

/** Ends server-side sessions. Joins the caller's transaction, so the sessions end exactly when the change commits. */
public interface SessionTerminator {

    int endAllSessions(StaffId staffId);

    /** Ends every session of the staff member except the one making the request (an opaque session id). */
    int endOtherSessions(StaffId staffId, String keepSessionId);
}
