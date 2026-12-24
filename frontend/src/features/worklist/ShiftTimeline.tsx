// The worklist on a clock: what is late, what is next, and where the next day bunches up. Every mark opens the same
// "record as done" dialog as the list below it.
import type { WorklistResponse } from "../../api/generated";
import { useWidth } from "../../charts/useWidth";
import { formatTime, formatWhen, relativeTime } from "../../lib/format";
import { assignLanes } from "../../lib/planning";
import { useNow } from "../../ui/motion";
import { PriorityBadge } from "../shared";

const HOUR = 3_600_000;
const LATE_W = 0.2;
const PIN_W = 66;

export function ShiftTimeline({ items, onComplete, hours = 24 }: { items: WorklistResponse[]; onComplete: (item: WorklistResponse) => void; hours?: number }) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const now = useNow();
  const start = now.getTime();
  const late = Math.max(PIN_W + 12, width * LATE_W);
  const ahead = width - late;
  const oldest = Math.max(HOUR, ...items.map((i) => start - new Date(i.dueAt).getTime()));

  // Late work shares one zone whatever its age (the list has the exact times); the rest is to scale.
  const placed = items
    .map((item) => {
      const delta = new Date(item.dueAt).getTime() - start;
      const x = delta < 0 ? late - 8 - (Math.min(-delta, oldest) / oldest) * (late - PIN_W - 8) - PIN_W : late + 6 + (delta / (hours * HOUR)) * ahead;
      return { item, x: Math.max(0, x), late: delta < 0 };
    })
    .filter((p) => p.x <= width - 24)
    .map((p) => ({ ...p, x: Math.min(p.x, width - PIN_W) }))
    .sort((a, b) => a.x - b.x);
  const lanes = assignLanes(placed.map((p) => p.x), PIN_W + 4);
  const rows = Math.max(1, ...lanes.map((l) => l + 1));

  const step = width < 560 ? 6 : 3;
  const firstTick = Math.ceil(start / HOUR) * HOUR;
  const ticks: number[] = [];
  for (let t = firstTick; t < start + hours * HOUR; t += HOUR) if (Number(formatTime(new Date(t).toISOString()).slice(0, 2)) % step === 0) ticks.push(t);
  const beyond = items.length - placed.length;

  return (
    <section className="shift" aria-label={`Due over the next ${hours} hours`}>
      <div ref={ref} className="shift-plot" style={{ height: rows * 38 + 44 }}>
        <div className="shift-late" style={{ width: late }} aria-hidden="true">
          <span>Late</span>
        </div>
        {ticks.map((t) => {
          const x = late + ((t - start) / (hours * HOUR)) * ahead;
          return x > width - 20 || x < late + 34 ? null : (
            <span key={t} className="shift-tick" style={{ left: x }} aria-hidden="true">
              {formatTime(new Date(t).toISOString())}
            </span>
          );
        })}
        <span className="shift-now" style={{ left: late }} aria-hidden="true">
          <b>Now</b>
        </span>
        {placed.map((p, i) => (
          <button
            key={p.item.orderId}
            type="button"
            className="shift-pin"
            data-priority={p.item.priority}
            data-late={p.late || undefined}
            style={{ left: p.x, top: 30 + lanes[i]! * 38, width: PIN_W }}
            onClick={() => onComplete(p.item)}
            aria-label={`Bed ${p.item.bed}: ${p.item.procedure} for ${p.item.patientName}, due ${formatWhen(p.item.dueAt)}`}
          >
            <i aria-hidden="true" />
            {p.item.bed}
            <span className="shift-tip" aria-hidden="true" data-edge={p.x > width - 240 ? "right" : undefined}>
              <strong>{p.item.procedure}</strong>
              <span>{p.item.patientName}</span>
              <span>
                {formatWhen(p.item.dueAt)}, {relativeTime(p.item.dueAt, now)}
              </span>
              <PriorityBadge priority={p.item.priority} />
            </span>
          </button>
        ))}
      </div>
      {beyond > 0 && <p className="subtle">{beyond} more due after that, in the list below.</p>}
    </section>
  );
}
