// Small pieces of the hospital vocabulary used on several screens.
import type { BedResponse, WardResponse } from "../api/generated";
import { daysBetween, formatDateShort, hospitalToday } from "../lib/format";
import { Badge, type Tone } from "../ui/components";
import { IconAlert, IconClock } from "../ui/icons";

/**
 * Ward capacity as a strip of cells, one per bed: taken, free, out of service. Counting beds you can see is
 * quicker than reading a percentage, and it is the same picture the bed board draws in full. Large wards fall back
 * to a proportional bar.
 */
export function CapacityBar({
  ward,
  label,
  beds,
  compact,
}: {
  ward: Pick<WardResponse, "beds" | "occupied" | "outOfService" | "available">;
  label: string;
  /** The beds themselves, when known, so each cell shows its own bed (including "due to go home"). */
  beds?: BedState[] | undefined;
  compact?: boolean | undefined;
}) {
  const cells: BedState[] =
    beds ??
    [
      ...Array<BedState>(ward.occupied).fill("occupied"),
      ...Array<BedState>(ward.available).fill("free"),
      ...Array<BedState>(ward.outOfService).fill("oos"),
    ];
  const leaving = cells.filter((c) => c === "leaving").length;
  const proportional = cells.length > 48;
  const total = Math.max(ward.beds, 1);
  return (
    <div className={compact ? "capacity compact" : "capacity"}>
      <div
        className={proportional ? "bed-strip proportional" : "bed-strip"}
        role="img"
        aria-label={`${label}: ${ward.occupied} occupied${leaving ? ` (${leaving} due to go home)` : ""}, ${ward.available} available, ${ward.outOfService} out of service, of ${ward.beds} beds`}
      >
        {proportional ? (
          <>
            {ward.occupied > 0 && <span data-state="occupied" style={{ flexGrow: ward.occupied / total }} />}
            {ward.available > 0 && <span data-state="free" style={{ flexGrow: ward.available / total }} />}
            {ward.outOfService > 0 && <span data-state="oos" style={{ flexGrow: ward.outOfService / total }} />}
          </>
        ) : (
          cells.map((state, i) => <span key={i} data-state={state} />)
        )}
      </div>
      <ul className="legend" aria-hidden="true">
        <li>
          <i data-state="occupied" /> <b>{ward.occupied}</b> occupied
        </li>
        {leaving > 0 && (
          <li>
            <i data-state="leaving" /> <b>{leaving}</b> due to go home
          </li>
        )}
        <li>
          <i data-state="free" /> <b>{ward.available}</b> available
        </li>
        <li>
          <i data-state="oos" /> <b>{ward.outOfService}</b> out of service
        </li>
      </ul>
    </div>
  );
}

export function occupancyPercent(ward: Pick<WardResponse, "beds" | "occupied" | "outOfService">): number | null {
  const usable = ward.beds - ward.outOfService;
  return usable > 0 ? Math.round((ward.occupied / usable) * 100) : null;
}

const PRIORITY_LABEL: Record<string, string> = { STAT: "STAT", URGENT: "Urgent", ROUTINE: "Routine" };

export function PriorityBadge({ priority }: { priority: string }) {
  return (
    <span className="priority" data-priority={priority}>
      <span className="visually-hidden">Priority </span>
      {PRIORITY_LABEL[priority] ?? priority}
    </span>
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
