package io.github.abdallahalhiary.wardadmissions.shared.application;

import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.Collection;
import java.util.Map;

/**
 * Display names for ids that results carry (ward codes, bed labels, staff names, procedure names), looked up in one
 * query per kind. None of these names is clinical information.
 */
public interface Directory {

    Labels labels(
            Collection<WardId> wards,
            Collection<BedId> beds,
            Collection<StaffId> staff,
            Collection<ProcedureCode> procedures);

    record Labels(
            Map<WardId, String> wards,
            Map<BedId, String> beds,
            Map<StaffId, String> staff,
            Map<ProcedureCode, String> procedures) {

        public static final Labels NONE = new Labels(Map.of(), Map.of(), Map.of(), Map.of());

        public String ward(WardId id) {
            return id == null ? null : wards.get(id);
        }

        public String bed(BedId id) {
            return id == null ? null : beds.get(id);
        }

        public String staff(StaffId id) {
            return id == null ? null : staff.get(id);
        }

        public String procedure(ProcedureCode code) {
            return code == null ? null : procedures.get(code);
        }
    }
}
