package io.github.abdallahalhiary.wardadmissions.ward.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.application.CareAccess;
import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedStatus;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Wards, rooms and beds; occupancy; the bed board. */
public final class WardAdministrationService {

    private final UseCaseSupport support;
    private final WardRepository wards;
    private final AdmissionRepository admissions;
    private final PatientRepository patients;
    private final CareAccess access;

    public WardAdministrationService(
            UseCaseSupport support, WardRepository wards, AdmissionRepository admissions, PatientRepository patients) {
        this.support = support;
        this.wards = wards;
        this.admissions = admissions;
        this.patients = patients;
        this.access = new CareAccess(admissions);
    }

    public WardId createWard(StaffId actorId, String code, String name) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "create wards");
            Ward ward = Ward.create(code, name);
            if (wards.findWardByCode(ward.code()).isPresent()) {
                throw new BusinessRuleException(BusinessRule.DUPLICATE_CODE, "ward code " + ward.code() + " is in use");
            }
            wards.insertWard(ward);
            support.audit(actor, AuditAction.WARD_CREATED, "ward", ward.id(), null, Map.of("code", ward.code()));
            return ward.id();
        });
    }

    public RoomId addRoom(StaffId actorId, WardId wardId, String name) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "create rooms");
            Ward ward = activeWard(wardId);
            Room room = Room.create(wardId, name);
            if (wards.roomsInWard(wardId).stream().anyMatch(r -> r.name().equalsIgnoreCase(room.name()))) {
                throw new BusinessRuleException(
                        BusinessRule.DUPLICATE_CODE, "room " + room.name() + " already exists on " + ward.code());
            }
            wards.insertRoom(room);
            support.audit(
                    actor,
                    AuditAction.ROOM_CREATED,
                    "room",
                    room.id(),
                    null,
                    Map.of("ward", ward.code(), "room", room.name()));
            return room.id();
        });
    }

    public BedId addBed(StaffId actorId, RoomId roomId, String label) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "create beds");
            Room room = wards.findRoom(roomId).orElseThrow(() -> new NotFoundException("room", roomId));
            Ward ward = activeWard(room.wardId());
            Bed bed = Bed.create(room, label);
            if (wards.bedsInWard(room.wardId()).stream().anyMatch(b -> b.label().equalsIgnoreCase(bed.label()))) {
                throw new BusinessRuleException(
                        BusinessRule.DUPLICATE_CODE, "bed " + bed.label() + " already exists on " + ward.code());
            }
            wards.insertBed(bed);
            support.audit(
                    actor,
                    AuditAction.BED_CREATED,
                    "bed",
                    bed.id(),
                    null,
                    Map.of("ward", ward.code(), "bed", bed.label()));
            return bed.id();
        });
    }

    public void takeBedOutOfService(StaffId actorId, BedId bedId, long expectedVersion, String reason) {
        support.execute(actorId, actor -> {
            Bed bed = wards.lockBed(bedId);
            if (!ClinicalAccessPolicy.canManageBed(actor, bed.wardId())) {
                throw new AccessDeniedException("manage beds", "bed", bedId, null);
            }
            Versioned.requireVersion("bed", bedId, expectedVersion, bed.version());
            if (admissions.findActiveByBed(bedId).isPresent()) {
                throw new BusinessRuleException(
                        BusinessRule.BED_OCCUPIED,
                        "bed " + bed.label() + " is occupied; transfer the patient before taking it out of service");
            }
            wards.updateBed(bed.takeOutOfService(reason));
            support.audit(actor, AuditAction.BED_TAKEN_OUT_OF_SERVICE, "bed", bedId, null, Map.of("bed", bed.label()));
            return null;
        });
    }

    public void returnBedToService(StaffId actorId, BedId bedId, long expectedVersion) {
        support.execute(actorId, actor -> {
            Bed bed = wards.lockBed(bedId);
            if (!ClinicalAccessPolicy.canManageBed(actor, bed.wardId())) {
                throw new AccessDeniedException("manage beds", "bed", bedId, null);
            }
            Versioned.requireVersion("bed", bedId, expectedVersion, bed.version());
            wards.updateBed(bed.returnToService());
            support.audit(actor, AuditAction.BED_RETURNED_TO_SERVICE, "bed", bedId, null, Map.of("bed", bed.label()));
            return null;
        });
    }

    /** The rooms of a ward, for choosing where a new bed goes. */
    public List<Room> rooms(StaffId actorId, WardId wardId) {
        return support.execute(actorId, actor -> {
            wards.findWard(wardId).orElseThrow(() -> new NotFoundException("ward", wardId));
            return wards.roomsInWard(wardId).stream()
                    .sorted(Comparator.comparing(Room::name))
                    .toList();
        });
    }

    /** Bed counts per ward, for any signed-in staff member. */
    public List<WardOccupancy> occupancy(StaffId actorId) {
        return support.execute(
                actorId,
                actor -> wards.allWards().stream()
                        .filter(Ward::active)
                        .sorted(Comparator.comparing(Ward::code))
                        .map(ward -> {
                            List<Bed> beds = wards.bedsInWard(ward.id());
                            int occupied =
                                    admissions.findActiveInWard(ward.id()).size();
                            int out = (int) beds.stream()
                                    .filter(b -> b.status() == BedStatus.OUT_OF_SERVICE)
                                    .count();
                            return new WardOccupancy(ward.id(), ward.code(), ward.name(), beds.size(), occupied, out);
                        })
                        .toList());
    }

    /**
     * Every bed on a ward with its occupant. Names appear only for patients whose record the viewer may see, so an
     * administrator gets the same board with occupancy but no names.
     */
    public List<BedBoardEntry> bedBoard(StaffId actorId, WardId wardId) {
        return support.execute(actorId, actor -> {
            wards.findWard(wardId).orElseThrow(() -> new NotFoundException("ward", wardId));
            Map<RoomId, String> rooms =
                    wards.roomsInWard(wardId).stream().collect(Collectors.toMap(Room::id, Room::name));
            Map<BedId, Admission> occupants = admissions.findActiveInWard(wardId).stream()
                    .collect(Collectors.toMap(Admission::currentBed, Function.identity()));
            return wards.bedsInWard(wardId).stream()
                    .sorted(Comparator.comparing((Bed b) -> rooms.get(b.roomId()))
                            .thenComparing(Bed::label))
                    .map(bed -> {
                        Admission occupant = occupants.get(bed.id());
                        boolean visible = occupant != null && access.canViewPatientRecord(actor, occupant.patientId());
                        Patient patient = visible
                                ? patients.findById(occupant.patientId()).orElseThrow()
                                : null;
                        return new BedBoardEntry(
                                bed.id(),
                                bed.version(),
                                rooms.get(bed.roomId()),
                                bed.label(),
                                bed.status(),
                                bed.outOfServiceReason(),
                                occupant != null,
                                visible ? occupant.id() : null,
                                visible ? patient.displayName() : null,
                                visible ? patient.hospitalNumber().value() : null,
                                visible ? occupant.expectedDischargeDate() : null);
                    })
                    .toList();
        });
    }

    private Ward activeWard(WardId wardId) {
        Ward ward = wards.findWard(wardId).orElseThrow(() -> new NotFoundException("ward", wardId));
        if (!ward.active()) {
            throw new BusinessRuleException(BusinessRule.WARD_INACTIVE, "ward " + ward.code() + " is closed");
        }
        return ward;
    }
}
