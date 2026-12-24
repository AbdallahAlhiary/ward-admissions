// Charts for single reports, shared by the overview and the Reports page. Each reads the report's own columns.
import type { ReportResponse, WardResponse } from "../../api/generated";
import { formatWhen } from "../../lib/format";

const PRIORITIES = [
  { key: "STAT", label: "STAT" },
  { key: "URGENT", label: "Urgent" },
  { key: "ROUTINE", label: "Routine" },
];

/** Pending orders per ward and priority. Overdue ones are named, not only tinted. */
export function WorkloadGrid({ report, wards }: { report: ReportResponse; wards: Pick<WardResponse, "code" | "name">[] }) {
  const cell = (ward: string, priority: string) => report.rows.find((r) => r.ward === ward && r.priority === priority);
  const max = Math.max(1, ...report.rows.map((r) => Number(r.pending)));
  return (
    <table className="workload">
      <thead>
        <tr>
          <th scope="col">Ward</th>
          {PRIORITIES.map((p) => (
            <th key={p.key} scope="col">
              {p.label}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {wards.map((w) => (
          <tr key={w.code}>
            <th scope="row">{w.name}</th>
            {PRIORITIES.map((p) => {
              const row = cell(w.code, p.key);
              const pending = Number(row?.pending ?? 0);
              const overdue = Number(row?.overdue ?? 0);
              return (
                <td key={p.key} data-zero={pending === 0 || undefined} data-overdue={overdue > 0 || undefined} style={{ ["--load" as string]: `${Math.round((pending / max) * 100)}%` }}>
                  <b>{pending}</b>
                  {overdue > 0 ? <span>{overdue} overdue</span> : pending > 0 && row?.oldestDue ? <span>next {formatWhen(String(row.oldestDue))}</span> : null}
                </td>
              );
            })}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/** Median stay as a bar, the average as a tick and the longest stay as a line reaching out to it. */
export function LengthOfStay({ report }: { report: ReportResponse }) {
  const rows = report.rows.filter((r) => r.medianDays !== null);
  if (rows.length === 0) return <p className="muted">Nobody was discharged in this period.</p>;
  const max = Math.max(1, ...rows.map((r) => Number(r.longestDays)));
  const at = (v: unknown) => `${(Number(v) / max) * 100}%`;
  return (
    <>
      <ul className="stay-bars">
        {rows.map((r, i) => (
          <li key={i}>
            <span className="stay-ward">
              {String(r.ward)} <small>{String(r.discharges)} discharged</small>
            </span>
            <span className="stay-track" aria-hidden="true">
              <i className="longest" style={{ width: at(r.longestDays) }} />
              <i className="median" style={{ width: at(r.medianDays) }} />
              <i className="average" style={{ left: at(r.averageDays) }} />
            </span>
            <span className="stay-value">
              <b>{Number(r.medianDays).toFixed(1)}</b> days <small>longest {Number(r.longestDays).toFixed(1)}</small>
            </span>
          </li>
        ))}
      </ul>
      <ul className="legend">
        <li>
          <i data-series="a" /> Median
        </li>
        <li>
          <i data-mark="average" /> Average
        </li>
        <li>
          <i data-mark="longest" /> Longest
        </li>
      </ul>
    </>
  );
}

/** What became of the orders for each procedure, most ordered first. */
export function ProcedureOutcomes({ report }: { report: ReportResponse }) {
  const rows = [...report.rows].filter((r) => Number(r.ordered) > 0).sort((a, b) => Number(b.ordered) - Number(a.ordered));
  if (rows.length === 0) return <p className="muted">Nothing was ordered in this period.</p>;
  const max = Math.max(...rows.map((r) => Number(r.ordered)));
  return (
    <>
      <ul className="outcome-bars">
        {rows.map((r) => {
          const parts = [
            { key: "completed", n: Number(r.completed) },
            { key: "pending", n: Number(r.pending) },
            { key: "cancelled", n: Number(r.cancelled) },
          ].filter((p) => p.n > 0);
          return (
            <li key={String(r.code)}>
              <span>{String(r.procedure)}</span>
              <span className="outcome-track" role="img" aria-label={parts.map((p) => `${p.n} ${p.key}`).join(", ")}>
                {parts.map((p) => (
                  <i key={p.key} data-part={p.key} style={{ width: `${(p.n / max) * 100}%` }} title={`${p.n} ${p.key}`} />
                ))}
              </span>
              <b>{String(r.ordered)}</b>
            </li>
          );
        })}
      </ul>
      <ul className="legend">
        <li>
          <i data-part="completed" /> Completed
        </li>
        <li>
          <i data-part="pending" /> Pending
        </li>
        <li>
          <i data-part="cancelled" /> Cancelled
        </li>
      </ul>
    </>
  );
}
