// What to show to whom. This only decides which buttons and pages appear: every request is checked again by the
// server against the same role matrix (docs/security.md), and a refusal is shown as such. Hiding a button is a
// convenience, never the protection.
import type { Me } from "./session";

export const isAdmin = (me: Me) => me.role === "ADMIN";
export const isDoctor = (me: Me) => me.role === "DOCTOR";
export const isNurse = (me: Me) => me.role === "NURSE";
export const isClinical = (me: Me) => me.role !== "ADMIN";

export const onWard = (me: Me, wardId: string | null | undefined) =>
  !!wardId && me.wards.some((w) => w.id === wardId);

export const can = {
  searchPatients: isClinical,
  registerPatients: isClinical,
  admit: isDoctor,
  seeReports: (me: Me) => me.role !== "NURSE",
  manageHospital: isAdmin,
  seeWorklist: isClinical,
  /** Out of service / back in service: administrators anywhere, nurses on their own wards. */
  changeBedService: (me: Me, wardId: string) => isAdmin(me) || (isNurse(me) && onWard(me, wardId)),
  /** Planned discharge, hand-over, ordering, cancelling, discharge: the attending doctor or a doctor on the ward. */
  directCare: (me: Me, admission: { attendingDoctorId: string; currentWardId: string | null }) =>
    isDoctor(me) && (admission.attendingDoctorId === me.id || onWard(me, admission.currentWardId)),
  /** Transfer and recording a procedure as done: anyone in the care team. */
  careTeam: (me: Me, admission: { attendingDoctorId: string; currentWardId: string | null }) =>
    isClinical(me) && (admission.attendingDoctorId === me.id || onWard(me, admission.currentWardId)),
};

export const ROLE_LABEL: Record<Me["role"], string> = { ADMIN: "Administrator", DOCTOR: "Doctor", NURSE: "Nurse" };
