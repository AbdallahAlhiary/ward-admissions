// The next week in beds: one column a day, one cell a bed. Planned discharges come from the bed board; the slider
// asks "what if this many new patients arrive every day?" and shows the day the beds run out.
import { useId, useMemo, useState } from "react";
import type { BedResponse } from "../api/generated";
import { formatDate, formatDateShort } from "../lib/format";
import { forecastBeds, type ForecastDay } from "../lib/planning";
import { useWidth } from "./useWidth";

const DAYS = 8;
const HEIGHT = 190;

export function BedForecast({ beds, today, typical }: { beds: BedResponse[]; today: string; /** Average admissions a day lately. */ typical: number }) {
  const [arrivals, setArrivals] = useState(() => Math.round(typical));
  const [hover, setHover] = useState<number | null>(null);
  const [ref, width] = useWidth<HTMLDivElement>();
  const sliderId = useId();
  const days = useMemo(() => forecastBeds(beds, today, DAYS, arrivals), [beds, today, arrivals]);
  const usable = beds.filter((b) => b.status !== "OUT_OF_SERVICE").length;
  const full = days.findIndex((d) => d.free === 0);
  const max = Math.max(4, Math.ceil(typical * 2.5));
  const slot = width / DAYS;
  const cellW = Math.min(46, slot - 8);
  const cellH = HEIGHT / Math.max(usable, 1);
  const shown = hover ?? null;

  const verdict =
    full === -1
      ? `Beds last the week, with ${Math.min(...days.map((d) => d.free))} free on the tightest day.`
      : full === 0
        ? "No bed is free today."
        : `Beds run out on ${formatDate(days[full]!.day)}.`;

  return (
    <div className="forecast">
      <div className="forecast-control">
        <label htmlFor={sliderId}>
          If <output htmlFor={sliderId}>{arrivals}</output> new {arrivals === 1 ? "patient arrives" : "patients arrive"} each day
        </label>
        <input id={sliderId} type="range" min={0} max={max} value={arrivals} onChange={(e) => setArrivals(Number(e.target.value))} />
        <p className="forecast-verdict" data-tone={full === -1 ? "ok" : "danger"} aria-live="polite">
          {verdict}
        </p>
      </div>
      <div ref={ref} className="chart-plot">
        <svg className="chart forecast-chart" width={width} height={HEIGHT + 40} role="img" aria-label={`Beds in use over the next ${DAYS} days. ${verdict} ${days.map((d) => `${formatDateShort(d.day)}: ${d.free} free`).join(", ")}.`}>
          {days.map((d, i) => (
            <g key={d.day} transform={`translate(${slot * i + (slot - cellW) / 2} 0)`} onPointerEnter={() => setHover(i)} onPointerLeave={() => setHover(null)}>
              <rect x={-(slot - cellW) / 2} y={0} width={slot} height={HEIGHT + 40} fill="transparent" />
              {Array.from({ length: usable }, (_, n) => (
                <rect
                  key={n}
                  className="forecast-cell"
                  data-kind={kind(d, n)}
                  x={0}
                  y={HEIGHT - cellH * (n + 1) + 1}
                  width={cellW}
                  height={Math.max(1.5, cellH - 2)}
                  rx={Math.min(3, cellH / 4)}
                  style={{ transitionDelay: `${i * 18}ms` }}
                />
              ))}
              <text className="strong" x={cellW / 2} y={HEIGHT + 17} textAnchor="middle" data-short={d.short > 0 || undefined}>
                {d.short > 0 ? `${d.short} short` : `${d.free} free`}
              </text>
              <text x={cellW / 2} y={HEIGHT + 34} textAnchor="middle">
                {i === 0 ? "Today" : formatDateShort(d.day)}
              </text>
            </g>
          ))}
        </svg>
        {shown !== null && <ForecastTip day={days[shown]!} left={Math.min(width - 92, Math.max(92, slot * (shown + 0.5)))} />}
      </div>
      <ul className="legend">
        <li>
          <i data-kind="staying" /> Here now, still staying
        </li>
        <li>
          <i data-kind="arriving" /> New arrivals
        </li>
        <li>
          <i data-kind="free" /> Free
        </li>
      </ul>
    </div>
  );
}

function kind(d: ForecastDay, n: number): "staying" | "arriving" | "free" {
  return n < d.staying ? "staying" : n < d.staying + d.arriving ? "arriving" : "free";
}

function ForecastTip({ day, left }: { day: ForecastDay; left: number }) {
  return (
    <div className="chart-tip" style={{ left }}>
      <strong>{formatDate(day.day)}</strong>
      <span>
        Planned to leave <b>{day.leaving}</b>
      </span>
      <span>
        Still staying <b>{day.staying}</b>
      </span>
      <span>
        New patients <b>{day.arriving}</b>
      </span>
      <span>
        Free <b>{day.free}</b>
      </span>
    </div>
  );
}
