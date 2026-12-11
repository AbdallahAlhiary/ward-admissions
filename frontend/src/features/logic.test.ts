import { describe, expect, it } from "vitest";
import type { BedResponse, ProcedureView, WorklistResponse } from "../api/generated";
import { sortOrders } from "./admissions/AdmissionPage";
import { validatePatient } from "./patients/RegisterPatientPage";
import { bedState, dischargeOutlook, occupancyPercent } from "./shared";
import { groupWorklist } from "./worklist/WorklistPage";

describe("worklist grouping", () => {
  const now = new Date("2026-12-08T12:00:00Z");
  const item = (id: string, dueAt: string, overdue: boolean) => ({ orderId: id, dueAt, overdue }) as WorklistResponse;

  it("keeps the server's order inside groups and uses the server's overdue flag", () => {
    const groups = groupWorklist(
      [
        item("a", "2026-12-08T11:00:00Z", true),
        item("b", "2026-12-08T13:30:00Z", false),
        item("c", "2026-12-08T18:00:00Z", false),
        item("d", "2026-12-08T13:00:00Z", false),
      ],
      now,
    );
    expect(groups.map((g) => [g.key, g.items.map((i) => i.orderId)])).toEqual([
      ["overdue", ["a"]],
      ["soon", ["b", "d"]],
      ["later", ["c"]],
    ]);
  });

  it("leaves out empty groups", () => {
    expect(groupWorklist([item("c", "2026-12-09T18:00:00Z", false)], now).map((g) => g.key)).toEqual(["later"]);
  });
});

describe("patient registration checks", () => {
  const ok = { givenName: "Lina", familyName: "Haddad", dateOfBirth: "1990-02-03", sex: "FEMALE", phone: "" };

  it("accepts a complete form", () => {
    expect(validatePatient(ok, "2026-12-08")).toEqual({});
  });

  it("names every problem at once", () => {
    expect(
      validatePatient({ givenName: " ", familyName: "", dateOfBirth: "2027-01-01", sex: "", phone: "call me" }, "2026-12-08"),
    ).toEqual({
      givenName: "Enter the given name",
      familyName: "Enter the family name",
      dateOfBirth: "The date of birth cannot be in the future",
      sex: "Choose one",
      phone: "8 to 20 digits; spaces, hyphens and a leading + are allowed",
    });
  });
});

describe("bed board status", () => {
  const bed = (over: Partial<BedResponse>) =>
    ({ status: "IN_SERVICE", occupied: false, expectedDischargeDate: null, ...over }) as BedResponse;

  it("marks occupied beds whose planned discharge is today, tomorrow or passed as leaving", () => {
    const today = "2026-12-08";
    expect(bedState(bed({}), today)).toBe("free");
    expect(bedState(bed({ status: "OUT_OF_SERVICE" }), today)).toBe("oos");
    expect(bedState(bed({ occupied: true, expectedDischargeDate: "2026-12-12" }), today)).toBe("occupied");
    expect(bedState(bed({ occupied: true, expectedDischargeDate: "2026-12-09" }), today)).toBe("leaving");
    expect(bedState(bed({ occupied: true, expectedDischargeDate: "2026-12-06" }), today)).toBe("leaving");
    expect(dischargeOutlook("2026-12-06", today)?.text).toBe("Discharge was due 6 Dec");
  });

  it("computes occupancy over beds in service, and none for a ward with none", () => {
    expect(occupancyPercent({ beds: 8, occupied: 3, outOfService: 1 })).toBe(43);
    expect(occupancyPercent({ beds: 2, occupied: 0, outOfService: 2 })).toBeNull();
  });
});

describe("procedure order list", () => {
  const order = (id: string, over: Partial<ProcedureView>) =>
    ({ id, status: "PENDING", priority: "ROUTINE", dueAt: "2026-12-08T10:00:00Z", orderedAt: "2026-12-08T08:00:00Z", closedAt: null, ...over }) as ProcedureView;

  it("puts pending orders first by priority then due time, and closed ones newest first", () => {
    const sorted = sortOrders([
      order("done-old", { status: "COMPLETED", closedAt: "2026-12-07T10:00:00Z" }),
      order("routine-early", { dueAt: "2026-12-08T09:00:00Z" }),
      order("stat", { priority: "STAT", dueAt: "2026-12-08T11:00:00Z" }),
      order("done-new", { status: "CANCELLED", closedAt: "2026-12-08T07:00:00Z" }),
      order("urgent", { priority: "URGENT" }),
      order("routine-late", { dueAt: "2026-12-08T12:00:00Z" }),
    ]);
    expect(sorted.map((o) => o.id)).toEqual(["stat", "urgent", "routine-early", "routine-late", "done-new", "done-old"]);
  });
});
