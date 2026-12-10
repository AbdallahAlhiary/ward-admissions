// Reports come from the server as a table: columns with a type, rows keyed by column, and notes that define the
// figures. This renders any of them faithfully (an empty cell is shown as such, never as 0) and draws a chart only
// where one helps read the numbers.
import { useQuery } from "@tanstack/react-query";
import type { ColumnView, ReportResponse } from "../../api/generated";
import { api } from "../../api/generated";
import { download } from "../../api/http";
import { keys } from "../../api/queries";
import { formatDate, formatDateShort, formatDateTime } from "../../lib/format";

export type ReportName = "occupancy" | "admissions" | "length-of-stay" | "procedures" | "outstanding-procedures" | "utilization";

export const REPORTS: { name: ReportName; title: string; period: boolean; summary: string }[] = [
  { name: "occupancy", title: "Bed occupancy", period: false, summary: "Beds, occupied, out of service and available per ward, now." },
  { name: "admissions", title: "Admissions and discharges", period: true, summary: "Per hospital day in the period." },
  { name: "length-of-stay", title: "Length of stay", period: true, summary: "Of patients discharged in the period, per ward." },
  { name: "procedures", title: "Procedures", period: true, summary: "Ordered, completed, cancelled and turnaround per procedure." },
  { name: "outstanding-procedures", title: "Outstanding procedures", period: false, summary: "Pending and overdue per ward and priority, now." },
  { name: "utilization", title: "Bed utilisation", period: true, summary: "Bed-days available and occupied per ward." },
];

export function useReport(name: ReportName, from?: string, to?: string) {
  return useQuery({
    queryKey: keys.report(name, from, to),
    queryFn: ({ signal }) => api.report(name, { ...(from ? { from } : {}), ...(to ? { to } : {}) }, { signal }),
  });
}

export async function exportReport(name: ReportName, format: "csv" | "text" | "xml", from?: string, to?: string): Promise<void> {
  const { blob, fileName } = await download(`/api/v1/reports/${name}`, { format, from, to });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function formatCell(value: unknown, column: ColumnView): string {
  if (value === null || value === undefined || value === "") return "—";
  switch (column.type) {
    case "INTEGER":
      return Number(value).toLocaleString("en-GB");
    case "DECIMAL":
      return Number(value).toLocaleString("en-GB", { maximumFractionDigits: 1, minimumFractionDigits: 1 });
    case "DATE":
      return formatDate(String(value));
    case "TIMESTAMP":
      return formatDateTime(String(value));
    default:
      return String(value);
  }
}

export function ReportTable({ report }: { report: ReportResponse }) {
  if (report.rows.length === 0) {
    return <p className="muted" style={{ padding: "var(--space-5)" }}>No rows for this period.</p>;
  }
  return (
    <div className="table-wrap" tabIndex={0} role="region" aria-label={report.title}>
      <table className="table report-table">
        <caption className="visually-hidden">{report.title}</caption>
        <thead>
          <tr>
            {report.columns.map((c) => (
              <th key={c.key} scope="col" className={c.type === "INTEGER" || c.type === "DECIMAL" ? "num" : undefined}>
                {c.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {report.rows.map((row, i) => (
            <tr key={i}>
              {report.columns.map((c) => (
                <td key={c.key} className={c.type === "INTEGER" || c.type === "DECIMAL" ? "num tabular" : undefined}>
                  {formatCell(row[c.key], c)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Admissions and discharges per day as paired columns. Axis labels every few days; values in the tooltip text. */
export function DailyChart({ report }: { report: ReportResponse }) {
  const rows = report.rows as { day: string; admissions: number; discharges: number }[];
  if (rows.length === 0) return null;
  const max = Math.max(1, ...rows.flatMap((r) => [r.admissions, r.discharges]));
  const width = 720;
  const height = 200;
  const left = 28;
  const bottom = 22;
  const plotH = height - bottom - 8;
  const slot = (width - left) / rows.length;
  const barW = Math.max(2, Math.min(10, slot / 2 - 2));
  const step = Math.ceil(rows.length / 10);
  const ticks = niceTicks(max);
  const totalA = rows.reduce((s, r) => s + r.admissions, 0);
  const totalD = rows.reduce((s, r) => s + r.discharges, 0);
  return (
    <figure style={{ margin: 0 }}>
      <svg className="chart" viewBox={`0 0 ${width} ${height}`} role="img" aria-label={`Admissions and discharges per day: ${totalA} admissions and ${totalD} discharges in total. The table below has every value.`}>
        {ticks.map((t) => {
          const y = 8 + plotH - (t / max) * plotH;
          return (
            <g key={t}>
              <line className="grid-line" x1={left} x2={width} y1={y} y2={y} />
              <text x={left - 6} y={y + 4} textAnchor="end">
                {t}
              </text>
            </g>
          );
        })}
        {rows.map((r, i) => {
          const x = left + i * slot + slot / 2;
          const hA = (r.admissions / max) * plotH;
          const hD = (r.discharges / max) * plotH;
          return (
            <g key={r.day}>
              <title>{`${formatDateShort(r.day)}: ${r.admissions} admitted, ${r.discharges} discharged`}</title>
              <rect className="series-a" x={x - barW - 1} y={8 + plotH - hA} width={barW} height={hA} rx={1.5} />
              <rect className="series-b" x={x + 1} y={8 + plotH - hD} width={barW} height={hD} rx={1.5} />
              {i % step === 0 && (
                <text x={x} y={height - 6} textAnchor="middle">
                  {formatDateShort(r.day)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
      <figcaption className="legend" style={{ marginTop: "var(--space-2)" }}>
        <span className="row" style={{ gap: 6 }}>
          <i className="occupied" /> Admissions ({totalA})
        </span>
        <span className="row" style={{ gap: 6 }}>
          <i style={{ background: "var(--accent)" }} /> Discharges ({totalD})
        </span>
      </figcaption>
    </figure>
  );
}

function niceTicks(max: number): number[] {
  const step = max <= 5 ? 1 : max <= 10 ? 2 : Math.ceil(max / 5);
  const out: number[] = [];
  for (let t = 0; t <= max; t += step) out.push(t);
  return out;
}

/** One bar per row for a percentage column (occupancy, utilisation, completion). */
export function PercentBars({ report, labelKey, valueKey }: { report: ReportResponse; labelKey: string; valueKey: string }) {
  return (
    <ul className="bars">
      {report.rows.map((row, i) => {
        const value = row[valueKey] as number | null;
        return (
          <li key={i} className="bar-row">
            <span>{String(row[labelKey])}</span>
            <span className="bar-track" aria-hidden="true">
              {value !== null && <span className="bar-fill" style={{ display: "block", width: `${Math.min(100, value)}%` }} />}
            </span>
            <span className="num tabular" style={{ textAlign: "right" }}>
              {value === null ? "—" : `${value.toFixed(1)}%`}
            </span>
          </li>
        );
      })}
    </ul>
  );
}
