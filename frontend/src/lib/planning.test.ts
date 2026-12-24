import { describe, expect, it } from "vitest";
import type { BedResponse } from "../api/generated";
import { assignLanes, censusFrom, forecastBeds, stayProgress } from "./planning";

describe("census", () => {
  it("works backwards from the patients here now", () => {
    const days = [
      { day: "2026-12-06", admissions: 3, discharges: 0 },
      { day: "2026-12-07", admissions: 2, discharges: 1 },
      { day: "2026-12-08", admissions: 1, discharges: 2 },
    ];
    expect(censusFrom(5, days).map((d) => d.census)).toEqual([5, 6, 5]);
  });
  it("has nothing to say about an empty period", () => expect(censusFrom(4, [])).toEqual([]));
});

describe("bed forecast", () => {
  const bed = (leaves: string | null, over: Partial<BedResponse> = {}) =>
    ({ status: "IN_SERVICE", occupied: leaves !== null, expectedDischargeDate: leaves, ...over }) as BedResponse;
  const beds = [bed("2026-12-06"), bed("2026-12-08"), bed("2026-12-09"), bed("2026-12-20"), bed(null), bed(null, { status: "OUT_OF_SERVICE" })];

  it("frees beds on their planned dates, counts passed dates as today and leaves broken beds out", () => {
    const f = forecastBeds(beds, "2026-12-08", 3, 0);
    expect(f.map((d) => [d.leaving, d.staying, d.free])).toEqual([
      [2, 2, 3],
      [1, 1, 4],
      [0, 1, 4],
    ]);
  });
  it("fills beds with the assumed arrivals and says when they run out", () => {
    const f = forecastBeds(beds, "2026-12-08", 4, 2);
    expect(f.map((d) => [d.arriving, d.free, d.short])).toEqual([
      [0, 3, 0],
      [2, 2, 0],
      [4, 0, 0],
      [4, 0, 2],
    ]);
  });
});

describe("stay progress", () => {
  it("runs from admission to the end of the planned day and stops there", () => {
    expect(stayProgress("2026-12-01T00:00:00Z", "2026-12-04", new Date("2026-12-03T00:00:00Z"))).toBe(0.5);
    expect(stayProgress("2026-12-01T00:00:00Z", "2026-12-04", new Date("2026-12-30T00:00:00Z"))).toBe(1);
  });
});

describe("lanes", () => {
  it("only opens a new row when the previous ones are too close", () => {
    expect(assignLanes([0, 5, 30, 32, 80], 20)).toEqual([0, 1, 0, 1, 0]);
  });
});
