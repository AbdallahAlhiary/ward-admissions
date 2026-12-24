// The arithmetic behind the planning views: how full the hospital was, and how full it is about to be. Pure
// functions over figures the server already gives, so they can be tested without a browser.
import type { BedResponse } from "../api/generated";
import { addDays, daysBetween } from "./format";

export interface FlowDay {
  day: string;
  admissions: number;
  discharges: number;
}
export interface CensusDay extends FlowDay {
  /** Patients in a bed at the end of the day (for today: now). */
  census: number;
}

/**
 * Patients in hospital at the end of each day, worked backwards from who is here now: yesterday's closing count is
 * today's, less today's admissions, plus today's discharges. The days must run up to today without gaps.
 */
export function censusFrom(occupiedNow: number, days: FlowDay[]): CensusDay[] {
  let count = occupiedNow;
  const out: CensusDay[] = [];
  for (let i = days.length - 1; i >= 0; i--) {
    const d = days[i]!;
    out.unshift({ ...d, census: Math.max(0, count) });
    count += d.discharges - d.admissions;
  }
  return out;
}

export interface ForecastDay {
  day: string;
  /** Planned discharges on this day. Dates already passed count as today. */
  leaving: number;
  /** People here now who are still planned to be here at the end of the day. */
  staying: number;
  /** New patients who have a bed under the assumed arrivals. */
  arriving: number;
  free: number;
  /** Assumed arrivals with no bed to go to. */
  short: number;
}

/**
 * Beds over the coming days if everybody leaves on their planned date and `arrivals` new patients come each day from
 * tomorrow, each staying beyond the period. It is a planning sum, not a prediction.
 */
export function forecastBeds(beds: BedResponse[], today: string, days: number, arrivals: number): ForecastDay[] {
  const usable = beds.filter((b) => b.status !== "OUT_OF_SERVICE").length;
  const taken = beds.filter((b) => b.occupied);
  const leavesOn = taken.map((b) => (b.expectedDischargeDate ? Math.max(0, daysBetween(today, b.expectedDischargeDate)) : Infinity));
  return Array.from({ length: days }, (_, i) => {
    const staying = leavesOn.filter((d) => d > i).length;
    const wanted = Math.round(arrivals * i);
    const arriving = Math.min(wanted, Math.max(0, usable - staying));
    return {
      day: addDays(today, i),
      leaving: leavesOn.filter((d) => d === i).length,
      staying,
      arriving,
      free: Math.max(0, usable - staying - arriving),
      short: wanted - arriving,
    };
  });
}

/** The share (0 to 1) of a planned stay that has passed; past its planned end it stays at 1. */
export function stayProgress(admittedAt: string, plannedEnd: string, now: Date): number {
  const start = new Date(admittedAt).getTime();
  const end = new Date(`${addDays(plannedEnd, 1)}T00:00:00Z`).getTime();
  if (end <= start) return 1;
  return Math.min(1, Math.max(0, (now.getTime() - start) / (end - start)));
}

/** Puts items on as few rows as possible without two on a row being closer than `gap`. Positions must be sorted. */
export function assignLanes(positions: number[], gap: number): number[] {
  const ends: number[] = [];
  return positions.map((x) => {
    let lane = ends.findIndex((end) => x - end >= gap);
    if (lane === -1) lane = ends.length;
    ends[lane] = x;
    return lane;
  });
}
