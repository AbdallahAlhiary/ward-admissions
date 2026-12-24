// One admission as a line: the beds the patient has been in, the procedures along the way, now, and the planned
// discharge ahead.
import type { AdmissionDetailsResponse, ProcedureView } from "../../api/generated";
import { useWidth } from "../../charts/useWidth";
import { addDays, daysBetween, formatDate, formatDateShort, formatDateTime, formatWhen, fromLocalInput, hospitalDateOf } from "../../lib/format";
import { assignLanes } from "../../lib/planning";
import { useNow } from "../../ui/motion";

const MARK = 26;

export function Journey({ details }: { details: AdmissionDetailsResponse }) {
  const [ref, width] = useWidth<HTMLDivElement>(900);
  const now = useNow().getTime();
  const a = details.admission;
  const active = a.status === "ACTIVE";
  const firstDay = hospitalDateOf(a.admittedAt);
  const begin = new Date(a.admittedAt).getTime();
  const planned = new Date(fromLocalInput(`${a.expectedDischargeDate}T12:00`)).getTime();
  const finish = active ? Math.max(now, planned) : new Date(a.dischargedAt ?? now).getTime();
  const pad = (finish - begin) * 0.02 + 1;
  const x = (t: number) => ((t - begin + pad) / (finish - begin + 2 * pad)) * width;

  const marks = details.procedures
    .map((p) => {
      const t = new Date(p.closedAt ?? p.dueAt).getTime();
      return { p, at: Math.min(width - MARK, Math.max(0, x(Math.min(t, finish)) - MARK / 2)) };
    })
    .sort((m, n) => m.at - n.at);
  const lanes = assignLanes(marks.map((m) => m.at), MARK + 2);
  const rows = marks.length ? Math.max(...lanes) + 1 : 0;
  const trackTop = rows * (MARK + 6) + 8;

  const span = daysBetween(firstDay, hospitalDateOf(new Date(finish)));
  const every = Math.max(1, Math.ceil(span / Math.max(2, Math.floor(width / 72))));
  const ticks = Array.from({ length: Math.max(0, span) }, (_, i) => addDays(firstDay, i + 1)).filter((_, i) => i % every === 0);

  return (
    <div className="journey" role="group" aria-label={summary(details)}>
      <div ref={ref} className="journey-plot" style={{ height: trackTop + 66 }}>
        {marks.map((m, i) => {
          const status = statusOf(m.p, now);
          return (
            <span
              key={m.p.id}
              className="journey-mark"
              data-status={status}
              tabIndex={0}
              role="img"
              aria-label={`${m.p.name}: ${WORD[status]} ${formatWhen(m.p.closedAt ?? m.p.dueAt)}`}
              style={{ left: m.at, top: (rows - 1 - lanes[i]!) * (MARK + 6) }}
            >
              {SYMBOL[status]}
              <span className="shift-tip" aria-hidden="true" data-edge={m.at > width - 220 ? "right" : undefined}>
                <strong>{m.p.name}</strong>
                <span>
                  {WORD[status]} {formatWhen(m.p.closedAt ?? m.p.dueAt)}
                </span>
                {m.p.closingNote && <span>{m.p.closingNote}</span>}
              </span>
            </span>
          );
        })}
        {a.stays.map((s, i) => {
          const from = x(new Date(s.from).getTime());
          const to = x(s.until ? new Date(s.until).getTime() : active ? now : finish);
          return (
            <span
              key={i}
              className="journey-stay"
              data-current={!s.until || undefined}
              style={{ left: from, width: Math.max(4, to - from - 2), top: trackTop }}
              title={`${s.ward}, bed ${s.bed}, from ${formatDateTime(s.from)}`}
            >
              <span>
                {s.ward} {s.bed}
              </span>
            </span>
          );
        })}
        {active && planned > now && <span className="journey-ahead" style={{ left: x(now), width: Math.max(0, x(planned) - x(now)), top: trackTop }} />}
        {ticks.map((d) => {
          const at = x(new Date(fromLocalInput(`${d}T00:00`)).getTime());
          return at > width - 30 || at < 30 ? null : (
            <span key={d} className="journey-tick" style={{ left: at, top: trackTop + 34 }} aria-hidden="true">
              {formatDateShort(d)}
            </span>
          );
        })}
        {active && (
          <span className="journey-now" style={{ left: x(now), top: trackTop - 6 }} aria-hidden="true">
            <b>Now</b>
          </span>
        )}
      </div>
    </div>
  );
}

type Status = "done" | "cancelled" | "overdue" | "pending";
const WORD: Record<Status, string> = { done: "Done", cancelled: "Cancelled", overdue: "Overdue since", pending: "Due" };
const SYMBOL: Record<Status, string> = { done: "✓", cancelled: "×", overdue: "!", pending: "" };

function statusOf(p: ProcedureView, now: number): Status {
  if (p.status === "COMPLETED") return "done";
  if (p.status !== "PENDING") return "cancelled";
  return new Date(p.dueAt).getTime() < now ? "overdue" : "pending";
}

function summary({ admission: a, procedures }: AdmissionDetailsResponse): string {
  const day = daysBetween(hospitalDateOf(a.admittedAt), hospitalDateOf(a.dischargedAt ?? new Date())) + 1;
  const end = a.dischargedAt ? `discharged ${formatDate(hospitalDateOf(a.dischargedAt))}` : `planned discharge ${formatDate(a.expectedDischargeDate)}`;
  return `Day ${day} of the stay, ${a.stays.length} ${a.stays.length === 1 ? "bed" : "beds"}, ${procedures.length} procedures, ${end}`;
}
