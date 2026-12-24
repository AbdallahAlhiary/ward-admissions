// The board on a calendar: one row a bed, one bar a stay, from admission to planned discharge. A doctor on the
// ward can pull the end of a bar to another day, which opens the usual dialog with that date filled in.
import { useMemo, useRef, useState, type PointerEvent } from "react";
import { Link } from "react-router";
import type { AdmissionListItem, BedResponse, WardResponse } from "../../api/generated";
import { can } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { useWidth } from "../../charts/useWidth";
import { HOSPITAL_TIME_ZONE, addDays, daysBetween, formatDate, formatDateShort, hospitalDateOf } from "../../lib/format";
import { useNow } from "../../ui/motion";
import { bedState } from "../shared";

const BEFORE = 5;
const AFTER = 9;
const LABEL_W = 64;

/** Days from the left edge, with the hour of the day as a fraction, in hospital time. */
function position(instant: Date, start: string): number {
  const day = hospitalDateOf(instant);
  const [h, m] = new Intl.DateTimeFormat("en-GB", { timeZone: HOSPITAL_TIME_ZONE, hour: "2-digit", minute: "2-digit", hourCycle: "h23" })
    .format(instant)
    .split(":")
    .map(Number) as [number, number];
  return daysBetween(start, day) + (h + m / 60) / 24;
}

export function StayTimeline({
  ward,
  beds,
  admissions,
  today,
  onReschedule,
}: {
  ward: WardResponse;
  beds: BedResponse[];
  admissions: AdmissionListItem[];
  today: string;
  onReschedule: (admissionId: string, date: string) => void;
}) {
  const [ref, width] = useWidth<HTMLDivElement>(900);
  const narrow = width < 640;
  const before = narrow ? 2 : BEFORE;
  const total = before + (narrow ? 5 : AFTER);
  const start = addDays(today, -before);
  const dayW = (width - LABEL_W) / total;
  const now = useNow();
  const nowX = position(now, start) * dayW;
  const byId = useMemo(() => new Map(admissions.map((a) => [a.id, a])), [admissions]);
  const days = Array.from({ length: total }, (_, i) => addDays(start, i));

  return (
    <div className="gantt" ref={ref} role="group" aria-label={`Stays on ${ward.name}, ${formatDate(start)} to ${formatDate(days[total - 1])}`}>
      <div className="gantt-head" aria-hidden="true">
        {days.map((d, i) => (
          <span key={d} data-today={d === today || undefined} style={{ left: LABEL_W + i * dayW, width: dayW }}>
            {d === today ? "Today" : dayW > 52 ? formatDateShort(d) : d.slice(8)}
          </span>
        ))}
      </div>
      <ul>
        {beds.map((bed) => (
          <Row key={bed.id} bed={bed} admission={bed.admissionId ? byId.get(bed.admissionId) : undefined} {...{ today, start, dayW, nowX, total, now, onReschedule }} />
        ))}
      </ul>
      <div className="gantt-now" style={{ left: LABEL_W + nowX }} aria-hidden="true" />
    </div>
  );
}

function Row({
  bed,
  admission,
  today,
  start,
  dayW,
  nowX,
  total,
  now,
  onReschedule,
}: {
  bed: BedResponse;
  admission: AdmissionListItem | undefined;
  today: string;
  start: string;
  dayW: number;
  nowX: number;
  total: number;
  now: Date;
  onReschedule: (admissionId: string, date: string) => void;
}) {
  const me = useMe();
  const state = bedState(bed, today);
  const [pull, setPull] = useState<string | null>(null);
  const grab = useRef<{ x: number; end: string } | null>(null);
  const taken = state === "occupied" || state === "leaving";
  const planned = pull ?? bed.expectedDischargeDate ?? today;
  const unknown = taken && !admission && !bed.expectedDischargeDate;
  // A stay whose planned day has passed still fills the bed: it runs to now.
  const end = unknown ? total : Math.max(nowX / dayW, daysBetween(start, planned) + 1);
  const from = admission ? position(new Date(admission.admittedAt), start) : null;
  const left = Math.max(0, from ?? nowX / dayW - 0.5) * dayW;
  const width = Math.max(28, Math.min(end, total) * dayW - left - 3);
  const cut = end > total;
  const movable = !!admission && !cut && can.directCare(me, { attendingDoctorId: admission.attendingDoctorId, currentWardId: admission.wardId });
  const late = !!bed.expectedDischargeDate && bed.expectedDischargeDate < today;

  const move = (e: PointerEvent) => {
    if (!grab.current) return;
    const shift = Math.round((e.clientX - grab.current.x) / dayW);
    const next = addDays(grab.current.end, shift);
    setPull(next < today ? today : next);
  };
  const drop = () => {
    const g = grab.current;
    grab.current = null;
    setPull(null);
    if (g && admission) onReschedule(admission.id, pull ?? admission.expectedDischargeDate);
  };

  return (
    <li className="gantt-row" data-state={state}>
      <span className="gantt-bed">{bed.label}</span>
      <div className="gantt-lane" style={{ backgroundSize: `${dayW}px 100%` }}>
        {state === "free" && (
          <span className="gantt-free" style={{ left: nowX + 2 }}>
            Free
          </span>
        )}
        {state === "oos" && <span className="gantt-oos">Out of service: {bed.outOfServiceReason ?? "no reason recorded"}</span>}
        {taken && (
          <div
            className="gantt-bar"
            data-state={state}
            data-unknown={unknown || undefined}
            data-late={late || undefined}
            data-open={!admission || (from !== null && from < 0) || undefined}
            data-pulling={pull !== null || undefined}
            style={{ left, width }}
            title={
              admission
                ? `${admission.patientName}, admitted ${formatDate(hospitalDateOf(admission.admittedAt))}, planned discharge ${formatDate(planned)}`
                : unknown
                  ? "Occupied, patient details restricted"
                  : `Occupied, planned discharge ${formatDate(planned)}`
            }
          >
            {admission ? <Link to={`/admissions/${admission.id}`}>{admission.patientName}</Link> : <span>{unknown ? "Occupied, details restricted" : "Occupied"}</span>}
            {!unknown && <small>{pull ? formatDateShort(pull) : late ? `due ${formatDateShort(planned)}` : `until ${formatDateShort(planned)}`}</small>}
            {movable && (
              <button
                type="button"
                className="gantt-handle"
                aria-label={`Change the planned discharge of ${admission.patientName}`}
                onPointerDown={(e) => {
                  e.preventDefault();
                  e.currentTarget.setPointerCapture(e.pointerId);
                  grab.current = { x: e.clientX, end: late ? hospitalDateOf(now) : admission.expectedDischargeDate };
                }}
                onPointerMove={move}
                onPointerUp={drop}
                onPointerCancel={() => {
                  grab.current = null;
                  setPull(null);
                }}
                onKeyDown={(e) => {
                  if (e.key !== "Enter" && e.key !== " ") return;
                  e.preventDefault();
                  onReschedule(admission.id, admission.expectedDischargeDate);
                }}
              />
            )}
          </div>
        )}
      </div>
    </li>
  );
}
