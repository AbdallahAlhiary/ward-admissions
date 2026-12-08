package io.github.abdallahalhiary.wardadmissions.staff.web;

import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.Created;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff accounts (administrators) and the list of active doctors (clinicians, to pick an attending doctor). */
@RestController
class StaffController {

    private final StaffAdministrationService staff;

    StaffController(StaffAdministrationService staff) {
        this.staff = staff;
    }

    @GetMapping("/api/v1/staff")
    List<StaffResponse> list(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) Boolean active) {
        return staff.list(me.id()).stream()
                .filter(s -> role == null || s.role() == role)
                .filter(s -> active == null || s.active() == active)
                .map(StaffResponse::of)
                .toList();
    }

    /** The new member of staff must change the initial password at first sign-in. */
    @PostMapping("/api/v1/staff")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> create(
            @AuthenticationPrincipal StaffPrincipal me, @Valid @RequestBody CreateStaffRequest body) {
        StaffId id = staff.create(me.id(), body.username(), body.displayName(), body.role(), body.initialPassword());
        return ApiRequests.created("/api/v1/staff", id.value());
    }

    @PostMapping("/api/v1/staff/{id}/deactivate")
    ResponseEntity<Void> deactivate(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest body) {
        staff.deactivate(me.id(), new StaffId(id), body.expectedVersion());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/staff/{id}/ward-assignments")
    ResponseEntity<Void> assign(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody AssignmentRequest body) {
        staff.assignToWard(me.id(), new StaffId(id), body.expectedVersion(), new WardId(body.wardId()));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api/v1/staff/{id}/ward-assignments/{wardId}")
    ResponseEntity<Void> unassign(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @PathVariable UUID wardId,
            @RequestParam long expectedVersion) {
        staff.unassignFromWard(me.id(), new StaffId(id), expectedVersion, new WardId(wardId));
        return ResponseEntity.noContent().build();
    }

    /** Sets a temporary password; the person's sessions end and they must choose a new password at sign-in. */
    @PostMapping("/api/v1/staff/{id}/password-reset")
    ResponseEntity<Void> resetPassword(
            @AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id, @RequestBody PasswordResetRequest body) {
        staff.resetPassword(me.id(), new StaffId(id), body.temporaryPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/doctors")
    List<DoctorResponse> doctors(@AuthenticationPrincipal StaffPrincipal me) {
        return staff.activeDoctors(me.id()).stream()
                .map(d -> new DoctorResponse(d.id().value(), d.displayName()))
                .toList();
    }

    record CreateStaffRequest(
            @NotNull @Size(max = 64) String username,
            @NotNull @Size(max = 200) String displayName,
            @NotNull Role role,
            String initialPassword) {
        @Override
        public String toString() {
            return "CreateStaffRequest[" + username + "]";
        }
    }

    record PasswordResetRequest(String temporaryPassword) {
        @Override
        public String toString() {
            return "PasswordResetRequest[***]";
        }
    }

    record VersionRequest(@NotNull Long expectedVersion) {}

    record AssignmentRequest(
            @NotNull Long expectedVersion, @NotNull UUID wardId) {}

    record DoctorResponse(UUID id, String displayName) {}

    record StaffResponse(
            UUID id, long version, String username, String displayName, String role, boolean active, List<UUID> wards) {
        static StaffResponse of(StaffMember s) {
            return new StaffResponse(
                    s.id().value(),
                    s.version(),
                    s.username(),
                    s.displayName(),
                    s.role().name(),
                    s.active(),
                    s.wards().stream().map(WardId::value).sorted().toList());
        }
    }
}
