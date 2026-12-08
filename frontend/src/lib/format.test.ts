import { describe, expect, it } from "vitest";
import { ageOn, fromLocalInput, hospitalToday, relativeTime, toLocalInput } from "./format";

// The hospital zone defaults to Asia/Amman (UTC+3 all year).
describe("hospital time", () => {
  it("takes 'today' from the hospital clock, not the browser's", () => {
    // 22:30 UTC on 8 Dec is already 9 Dec in Amman.
    expect(hospitalToday(new Date("2026-12-08T22:30:00Z"))).toBe("2026-12-09");
  });

  it("round-trips a date and time typed in hospital time", () => {
    expect(fromLocalInput("2026-12-09T08:15")).toBe("2026-12-09T05:15:00.000Z");
    expect(toLocalInput(new Date("2026-12-09T05:15:00Z"))).toBe("2026-12-09T08:15");
  });

  it("describes due times relative to now", () => {
    const now = new Date("2026-12-08T12:00:00Z");
    expect(relativeTime("2026-12-08T12:25:00Z", now)).toBe("in 25 min");
    expect(relativeTime("2026-12-08T09:50:00Z", now)).toBe("2 h 10 min ago");
    expect(relativeTime("2026-12-08T12:00:20Z", now)).toBe("now");
  });

  it("counts age in whole years, birthday included", () => {
    expect(ageOn("1983-12-09", "2026-12-08")).toBe(42);
    expect(ageOn("1983-12-08", "2026-12-08")).toBe(43);
  });
});
