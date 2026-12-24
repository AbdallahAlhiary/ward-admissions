// Patients in hospital day by day, with the admissions and discharges that moved the number underneath. Two plots
// on one time axis rather than two scales on one plot; pointing at (or arrowing to) a day reads both at once.
import { useId, useState, type KeyboardEvent, type PointerEvent } from "react";
import { formatDate, formatDateShort } from "../lib/format";
import type { FlowDay } from "../lib/planning";
import { niceTicks, useWidth } from "./useWidth";

const LEFT = 30;
const RIGHT = 8;
const CENSUS_H = 150;
const FLOW_H = 96;
const GAP = 26;

export function FlowChart({ days, capacity }: { days: (FlowDay & { census?: number })[]; capacity?: number | undefined }) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [active, setActive] = useState<number | null>(null);
  const clip = useId();
  if (days.length === 0) return <p className="muted">No days in this period.</p>;

  const hasCensus = days.every((d) => d.census !== undefined);
  const top = 10;
  const flowTop = hasCensus ? top + CENSUS_H + GAP : top;
  const height = flowTop + FLOW_H + 24;
  const slot = (width - LEFT - RIGHT) / days.length;
  const x = (i: number) => LEFT + slot * (i + 0.5);

  const censusTicks = niceTicks(Math.max(capacity ?? 0, ...days.map((d) => d.census ?? 0)));
  const censusMax = censusTicks[censusTicks.length - 1]!;
  const cy = (v: number) => top + CENSUS_H - (v / censusMax) * CENSUS_H;

  const flowMax = Math.max(1, ...days.flatMap((d) => [d.admissions, d.discharges]));
  const mid = flowTop + FLOW_H / 2;
  const unit = (FLOW_H / 2 - 6) / flowMax;
  const bar = Math.max(3, Math.min(22, slot * 0.56));
  const every = Math.max(1, Math.ceil(days.length / Math.max(2, Math.floor((width - LEFT) / 64))));

  const line = days.map((d, i) => `${i ? "L" : "M"}${x(i).toFixed(1)},${cy(d.census ?? 0).toFixed(1)}`).join("");
  const area = `${line}L${x(days.length - 1)},${cy(0)}L${x(0)},${cy(0)}Z`;
  const totalA = days.reduce((s, d) => s + d.admissions, 0);
  const totalD = days.reduce((s, d) => s + d.discharges, 0);

  const onPointer = (e: PointerEvent<SVGSVGElement>) => {
    const box = e.currentTarget.getBoundingClientRect();
    const i = Math.floor((e.clientX - box.left - LEFT) / slot);
    setActive(Math.min(days.length - 1, Math.max(0, i)));
  };
  const onKey = (e: KeyboardEvent) => {
    const step = e.key === "ArrowLeft" ? -1 : e.key === "ArrowRight" ? 1 : 0;
    if (e.key === "Escape") return setActive(null);
    if (!step) return;
    e.preventDefault();
    setActive((i) => Math.min(days.length - 1, Math.max(0, (i ?? (step > 0 ? -1 : days.length)) + step)));
  };
  const day = active === null ? null : days[active];

  return (
    <figure className="chart-figure">
      <div
        ref={ref}
        className="chart-plot"
        tabIndex={0}
        role="group"
        aria-label="Daily figures. Use the left and right arrow keys to read each day."
        onKeyDown={onKey}
        onBlur={() => setActive(null)}
      >
        <svg
          className="chart"
          width={width}
          height={height}
          role="img"
          aria-label={`Admissions and discharges per day: ${totalA} admissions and ${totalD} discharges in ${days.length} days.`}
          onPointerMove={onPointer}
          onPointerDown={onPointer}
          onPointerLeave={() => setActive(null)}
        >
          <defs>
            <clipPath id={clip}>
              <rect className="chart-reveal" x={0} y={0} width={width} height={height} />
            </clipPath>
          </defs>
          {hasCensus && (
            <>
              {censusTicks.map((t) => (
                <g key={t}>
                  <line className="grid-line" x1={LEFT} x2={width - RIGHT} y1={cy(t)} y2={cy(t)} />
                  <text x={LEFT - 8} y={cy(t) + 4} textAnchor="end">
                    {t}
                  </text>
                </g>
              ))}
              {capacity !== undefined && (
                <g>
                  <line className="capacity-line" x1={LEFT} x2={width - RIGHT} y1={cy(capacity)} y2={cy(capacity)} />
                  <text className="strong" x={width - RIGHT} y={cy(capacity) - 6} textAnchor="end">
                    {capacity} beds in service
                  </text>
                </g>
              )}
              <g clipPath={`url(#${clip})`}>
                <path className="census-area" d={area} />
                <path className="census-line" d={line} />
              </g>
            </>
          )}
          <line className="axis-line" x1={LEFT} x2={width - RIGHT} y1={mid} y2={mid} />
          <text x={LEFT - 8} y={mid - flowMax * unit + 8} textAnchor="end">
            {flowMax}
          </text>
          <text x={LEFT - 8} y={mid + flowMax * unit} textAnchor="end">
            {flowMax}
          </text>
          {days.map((d, i) => (
            <g key={d.day} className="flow-day" data-dim={(active !== null && active !== i) || undefined}>
              {d.admissions > 0 && (
                <rect className="series-a grow-up" x={x(i) - bar / 2} y={mid - 1 - d.admissions * unit} width={bar} height={d.admissions * unit} rx={3} />
              )}
              {d.discharges > 0 && (
                <rect className="series-b grow-down" x={x(i) - bar / 2} y={mid + 1} width={bar} height={d.discharges * unit} rx={3} />
              )}
              {(days.length - 1 - i) % every === 0 && (
                <text x={x(i)} y={height - 5} textAnchor="middle">
                  {formatDateShort(d.day)}
                </text>
              )}
            </g>
          ))}
          {active !== null && day && (
            <g pointerEvents="none">
              <line className="crosshair" x1={x(active)} x2={x(active)} y1={top} y2={height - 20} />
              {hasCensus && <circle className="census-dot" cx={x(active)} cy={cy(day.census ?? 0)} r={5} />}
            </g>
          )}
        </svg>
        {active !== null && day && (
          <div className="chart-tip" role="status" style={{ left: Math.min(width - 92, Math.max(92, x(active))) }}>
            <strong>{formatDate(day.day)}</strong>
            {day.census !== undefined && (
              <span>
                <i data-series="line" /> In hospital <b>{day.census}</b>
              </span>
            )}
            <span>
              <i data-series="a" /> Admitted <b>{day.admissions}</b>
            </span>
            <span>
              <i data-series="b" /> Discharged <b>{day.discharges}</b>
            </span>
          </div>
        )}
      </div>
      <figcaption>
        <ul className="legend">
          {hasCensus && (
            <li>
              <i data-series="line" /> In hospital at the end of the day
            </li>
          )}
          <li>
            <i data-series="a" /> Admitted <b>{totalA}</b>
          </li>
          <li>
            <i data-series="b" /> Discharged <b>{totalD}</b>
          </li>
        </ul>
      </figcaption>
    </figure>
  );
}
