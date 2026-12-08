package io.github.abdallahalhiary.wardadmissions.ward.web;

import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.Created;
import io.github.abdallahalhiary.wardadmissions.ward.application.BedBoardEntry;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardOccupancy;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Wards, rooms and beds: occupancy for everyone, the bed board (names only where the viewer may see the record),
 * structure changes for administrators, beds out of service for administrators and the ward's nurses.
 */
@RestController
class WardController {

    private final WardAdministrationService wards;

    WardController(WardAdministrationService wards) {
        this.wards = wards;
    }

    @GetMapping("/api/v1/wards")
    List<WardResponse> occupancy(@AuthenticationPrincipal StaffPrincipal me) {
        return wards.occupancy(me.id()).stream().map(WardResponse::of).toList();
    }

    @PostMapping("/api/v1/wards")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> createWard(
            @AuthenticationPrincipal StaffPrincipal me, @Valid @RequestBody CreateWardRequest body) {
        return ApiRequests.created(
                "/api/v1/wards",
                wards.createWard(me.id(), body.code(), body.name()).value());
    }

    @GetMapping("/api/v1/wards/{id}/rooms")
    List<RoomResponse> rooms(@AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id) {
        return wards.rooms(me.id(), new WardId(id)).stream()
                .map(r -> new RoomResponse(r.id().value(), r.name()))
                .toList();
    }

    @PostMapping("/api/v1/wards/{id}/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> addRoom(
            @AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id, @Valid @RequestBody NameRequest body) {
        return ApiRequests.created(
                "/api/v1/rooms",
                wards.addRoom(me.id(), new WardId(id), body.name()).value());
    }

    @PostMapping("/api/v1/rooms/{id}/beds")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> addBed(
            @AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id, @Valid @RequestBody LabelRequest body) {
        return ApiRequests.created(
                "/api/v1/beds",
                wards.addBed(me.id(), new RoomId(id), body.label()).value());
    }

    /** Every bed of the ward, free, occupied or out of service. */
    @GetMapping("/api/v1/wards/{id}/beds")
    List<BedResponse> bedBoard(@AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id) {
        return wards.bedBoard(me.id(), new WardId(id)).stream()
                .map(BedResponse::of)
                .toList();
    }

    @PostMapping("/api/v1/beds/{id}/out-of-service")
    ResponseEntity<Void> outOfService(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody OutOfServiceRequest body) {
        wards.takeBedOutOfService(me.id(), new BedId(id), body.expectedVersion(), body.reason());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/beds/{id}/return-to-service")
    ResponseEntity<Void> returnToService(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest body) {
        wards.returnBedToService(me.id(), new BedId(id), body.expectedVersion());
        return ResponseEntity.noContent().build();
    }

    record CreateWardRequest(
            @NotNull @Size(max = 64) String code,
            @NotNull @Size(max = 200) String name) {}

    record NameRequest(@NotNull @Size(max = 100) String name) {}

    record LabelRequest(@NotNull @Size(max = 60) String label) {}

    record OutOfServiceRequest(
            @NotNull Long expectedVersion, @Size(max = 400) String reason) {}

    record VersionRequest(@NotNull Long expectedVersion) {}

    record RoomResponse(UUID id, String name) {}

    record WardResponse(UUID id, String code, String name, int beds, int occupied, int outOfService, int available) {
        static WardResponse of(WardOccupancy w) {
            return new WardResponse(
                    w.wardId().value(), w.code(), w.name(), w.beds(), w.occupied(), w.outOfService(), w.available());
        }
    }

    record BedResponse(
            UUID id,
            long version,
            String room,
            String label,
            String status,
            @Nullable String outOfServiceReason,
            boolean occupied,
            @Nullable UUID admissionId,
            @Nullable String patientName,
            @Nullable String hospitalNumber,
            @Nullable LocalDate expectedDischargeDate) {
        static BedResponse of(BedBoardEntry b) {
            return new BedResponse(
                    b.bedId().value(),
                    b.bedVersion(),
                    b.room(),
                    b.label(),
                    b.status().name(),
                    b.outOfServiceReason(),
                    b.occupied(),
                    b.admissionId() == null ? null : b.admissionId().value(),
                    b.patientName(),
                    b.hospitalNumber(),
                    b.expectedDischargeDate());
        }
    }
}
