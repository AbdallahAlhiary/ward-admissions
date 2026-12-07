package io.github.abdallahalhiary.wardadmissions.ward.application;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.conflict;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.List;
import org.junit.jupiter.api.Test;

class WardAdministrationServiceTest {

    final Hospital h = new Hospital();

    @Test
    void onlyAdministratorsShapeTheHospital() {
        denied(() -> h.wards.createWard(h.drHaddad, "ICU", "Intensive Care"));
        denied(() -> h.wards.createWard(h.nurseMed, "ICU", "Intensive Care"));
        WardId icu = h.wards.createWard(h.admin, "icu", "Intensive Care");
        RoomId room = h.wards.addRoom(h.admin, icu, "Bay A");
        h.wards.addBed(h.admin, room, "ICU-1");
        assertThat(h.audit(AuditAction.BED_CREATED)).hasSize(7); // 6 from the fixture + this one
    }

    @Test
    void codesAndLabelsAreUnique() {
        rule(BusinessRule.DUPLICATE_CODE, () -> h.wards.createWard(h.admin, "med", "Another medicine ward"));
        RoomId room =
                h.store.read(() -> h.wardRepo.roomsInWard(h.med)).getFirst().id();
        rule(BusinessRule.DUPLICATE_CODE, () -> h.wards.addRoom(h.admin, h.med, "room 1"));
        rule(BusinessRule.DUPLICATE_CODE, () -> h.wards.addBed(h.admin, room, "m-1"));
    }

    @Test
    void anOccupiedBedCannotBeTakenOutOfService() {
        h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        rule(BusinessRule.BED_OCCUPIED, () -> h.wards.takeBedOutOfService(h.admin, h.medBeds.get(0), 0, "Repairs"));
    }

    @Test
    void wardNursesManageTheirOwnBeds() {
        h.wards.takeBedOutOfService(h.nurseMed, h.medBeds.get(1), 0, "Deep clean");
        conflict(
                ConflictException.Reason.STALE_VERSION,
                () -> h.wards.returnBedToService(h.nurseMed, h.medBeds.get(1), 0));
        h.wards.returnBedToService(h.nurseMed, h.medBeds.get(1), 1);
        denied(() -> h.wards.takeBedOutOfService(h.nurseSurg, h.medBeds.get(1), 2, "x"));
        denied(() -> h.wards.takeBedOutOfService(h.drHaddad, h.medBeds.get(1), 2, "x"));
    }

    @Test
    void occupancyCountsBedsWithoutNamingAnyone() {
        h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        h.admitToMed(h.registerPatient("Sami", "Khoury"), 1);
        h.wards.takeBedOutOfService(h.admin, h.medBeds.get(3), 0, "Repairs");
        List<WardOccupancy> occupancy = h.wards.occupancy(h.admin);
        assertThat(occupancy).extracting(WardOccupancy::code).containsExactly("MED", "SURG");
        WardOccupancy med = occupancy.getFirst();
        assertThat(med.beds()).isEqualTo(4);
        assertThat(med.occupied()).isEqualTo(2);
        assertThat(med.outOfService()).isEqualTo(1);
        assertThat(med.available()).isEqualTo(1);
    }

    @Test
    void theBedBoardShowsNamesOnlyToThoseCaringForThePatient() {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        h.admitToMed(lina, 0);
        assertThat(h.wards.bedBoard(h.nurseMed, h.med).getFirst().patientName()).isEqualTo("Lina Haddad");
        for (var viewer : List.of(h.admin, h.nurseSurg, h.drNasser)) {
            BedBoardEntry bed = h.wards.bedBoard(viewer, h.med).getFirst();
            assertThat(bed.occupied()).isTrue();
            assertThat(bed.patientName()).isNull();
            assertThat(bed.hospitalNumber()).isNull();
            assertThat(bed.admissionId()).isNull();
        }
    }
}
