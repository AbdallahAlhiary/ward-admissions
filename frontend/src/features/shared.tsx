// Small pieces of the hospital vocabulary used on several screens.
import type { BedResponse, WardResponse } from "../api/generated";
import { daysBetween, formatDateShort, hospitalToday } from "../lib/format";
import { Badge, type Tone } from "../ui/components";
import { IconAlert, IconClock } from "../ui/icons";

export function CapacityBar({ ward, label }: { ward: Pick<WardResponse, "beds" | "occupied" | "outOfService" | "available">; label: string }) {
  const total = Math.max(ward.beds, 1);
  const pct = (n: number) => `${(n / total) * 100}%`;
  return (
    <div className="capacity">
      <div
        className="capacity-bar"
        role="img"
        aria-label={`${label}: ${ward.occupied} occupied, ${ward.available} available, ${ward.outOfService} out of service, of ${ward.beds} beds`}
      >
        {ward.occupied > 0 && <span className="occupied" style={{ width: pct(ward.occupied) }} />}
        {ward.available > 0 && <span className="free" style={{ width: pct(ward.available) }} />}
        {ward.outOfService > 0 && <span className="oos" style={{ width: pct(ward.outOfService) }} />}
      </div>
      <ul className="legend" aria-hidden="true">
        <li>
          <i className="occupied" /> {ward.occupied} occupied
        </li>
        <li>
          <i className="free" /> {ward.available} available
        </li>
        <li>
          <i className="oos" /> {ward.outOfService} out of service
        </li>
      </ul>
    </div>
  );
}

export function occupancyPercent(ward: Pick<WardResponse, "beds" | "occupied" | "outOfService">): number | null {
  const usable = ward.beds - ward.outOfService;
  return usable > 0 ? Math.round((ward.occupied / usable) * 100) : null;
}

const PRIORITY: Record<string, { tone: Tone; label: string }> = {
  STAT: { tone: "danger", label: "STAT" },
  URGENT: { tone: "warn", label: "Urgent" },
  ROUTINE: { tone: "neutral", label: "Routine" },
};

export function PriorityBadge({ priority }: { priority: string }) {
  const p = PRIORITY[priority] ?? { tone: "neutral" as Tone, label: priority };
  return (
    <Badge tone={p.tone}>
      <span className="visually-hidden">Priority </span>
      {p.label}
    </Badge>
  );
}

export function OrderStatusBadge({ status, overdue }: { status: string; overdue?: boolean }) {
  if (status === "PENDING" && overdue) return <Badge tone="danger" icon={<IconAlert />}>Overdue</Badge>;
  if (status === "PENDING") return <Badge tone="info" icon={<IconClock />}>Pending</Badge>;
  if (status === "COMPLETED") return <Badge tone="ok">Completed</Badge>;
  return <Badge>Cancelled</Badge>;
}

/** How soon an expected discharge is, in words, for the hospital's today. */
export function dischargeOutlook(date: string | null, today = hospitalToday()): { text: string; tone: Tone; soon: boolean } | null {
  if (!date) return null;
  const days = daysBetween(today, date);
  if (days < 0) return { text: `Planned ${formatDateShort(date)} (passed)`, tone: "danger", soon: true };
  if (days === 0) return { text: "Planned discharge today", tone: "warn", soon: true };
  if (days === 1) return { text: "Planned discharge tomorrow", tone: "warn", soon: true };
  return { text: `Planned discharge ${formatDateShort(date)}`, tone: "neutral", soon: false };
}

export type BedState = "free" | "occupied" | "leaving" | "oos";

export function bedState(bed: BedResponse, today = hospitalToday()): BedState {
  if (bed.status === "OUT_OF_SERVICE") return "oos";
  if (!bed.occupied) return "free";
  return dischargeOutlook(bed.expectedDischargeDate, today)?.soon ? "leaving" : "occupied";
}

export const DISPOSITIONS: { value: string; label: string }[] = [
  { value: "HOME", label: "Home" },
  { value: "OTHER_FACILITY", label: "Another facility" },
  { value: "LEFT_AGAINST_ADVICE", label: "Left against medical advice" },
  { value: "DECEASED", label: "Deceased" },
];

export const dispositionLabel = (value: string | null) => DISPOSITIONS.find((d) => d.value === value)?.label ?? value ?? "—";

export const SEX_LABEL: Record<string, string> = { FEMALE: "Female", MALE: "Male", OTHER: "Other", UNKNOWN: "Not recorded" };
