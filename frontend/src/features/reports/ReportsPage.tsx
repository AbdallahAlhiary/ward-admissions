import { useState } from "react";
import { useSearchParams } from "react-router";
import { describeError } from "../../api/errors";
import { useWards } from "../../api/queries";
import { FlowChart } from "../../charts/FlowChart";
import { addDays, formatDate, formatDateTime, hospitalToday } from "../../lib/format";
import type { FlowDay } from "../../lib/planning";
import { Alert, Button, Field, Input, PageHeader, Panel } from "../../ui/components";
import { IconDownload } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { LengthOfStay, ProcedureOutcomes, WorkloadGrid } from "./charts";
import { exportReport, PercentBars, REPORTS, ReportTable, useReport, type ReportName } from "./report";

export function ReportsPage() {
  const [params, setParams] = useSearchParams();
  const today = hospitalToday();
  const name = (REPORTS.find((r) => r.name === params.get("report"))?.name ?? "occupancy") as ReportName;
  const meta = REPORTS.find((r) => r.name === name)!;
  const [from, setFrom] = useState(params.get("from") ?? addDays(today, -13));
  const [to, setTo] = useState(params.get("to") ?? today);
  const [applied, setApplied] = useState({ from, to });
  const [periodError, setPeriodError] = useState<string | null>(null);
  const [exporting, setExporting] = useState<string | null>(null);
  const [exportError, setExportError] = useState<unknown>(null);

  const wards = useWards();
  const report = useReport(name, meta.period ? applied.from : undefined, meta.period ? applied.to : undefined);

  const apply = () => {
    if (!from || !to) return setPeriodError("Choose both dates");
    if (from > to) return setPeriodError("The start must be on or before the end");
    if (to > today) return setPeriodError("The period cannot end in the future");
    setPeriodError(null);
    setApplied({ from, to });
    setParams((p) => {
      const n = new URLSearchParams(p);
      n.set("from", from);
      n.set("to", to);
      return n;
    });
  };

  const doExport = async (format: "csv" | "text" | "xml") => {
    setExporting(format);
    setExportError(null);
    try {
      await exportReport(name, format, meta.period ? applied.from : undefined, meta.period ? applied.to : undefined);
    } catch (e) {
      setExportError(e);
    } finally {
      setExporting(null);
    }
  };

  return (
    <div className="page">
      <PageHeader
        title="Reports"
        description="Computed from the stored records at the moment you open them. Counts and rates only: no patient names."
      />
      <nav aria-label="Report" className="tabs">
        <ul>
          {REPORTS.map((r) => (
            <li key={r.name}>
              <button
                type="button"
                className="tab"
                aria-current={r.name === name ? "page" : undefined}
                onClick={() =>
                  setParams((p) => {
                    const n = new URLSearchParams(p);
                    n.set("report", r.name);
                    return n;
                  })
                }
              >
                {r.title}
              </button>
            </li>
          ))}
        </ul>
      </nav>

      {meta.period && (
        <form
          className="toolbar"
          onSubmit={(e) => {
            e.preventDefault();
            apply();
          }}
        >
          <Field label="From" error={periodError ?? undefined}>
            {(p) => <Input {...p} type="date" max={today} value={from} onChange={(e) => setFrom(e.target.value)} />}
          </Field>
          <Field label="To">
            {(p) => <Input {...p} type="date" max={today} value={to} onChange={(e) => setTo(e.target.value)} />}
          </Field>
          <Button type="submit">Show period</Button>
          <span className="subtle">Hospital calendar days, both included. Up to 366 days.</span>
        </form>
      )}

      <Panel
        title={report.data?.title ?? meta.title}
        description={
          report.data
            ? meta.period
              ? `${formatDate(report.data.from)} to ${formatDate(report.data.to)} · generated ${formatDateTime(report.data.generatedAt)}`
              : `As at ${formatDateTime(report.data.generatedAt)}`
            : meta.summary
        }
        flush
        actions={
          <div className="row" role="group" aria-label="Download">
            {(["csv", "text", "xml"] as const).map((f) => (
              <Button key={f} size="sm" icon={<IconDownload size={14} />} busy={exporting === f} disabled={!report.data} onClick={() => void doExport(f)}>
                {f.toUpperCase()}
              </Button>
            ))}
          </div>
        }
        footer={report.data && report.data.notes.length > 0 && (
          <ul style={{ margin: 0, paddingLeft: "1.1rem" }}>
            {report.data.notes.map((n) => (
              <li key={n}>{n}</li>
            ))}
          </ul>
        )}
      >
        {exportError !== null && (
          <div style={{ padding: "var(--space-4) var(--space-5) 0" }}>
            <Alert tone="danger" title="Download failed">
              {describeError(exportError).detail}
            </Alert>
          </div>
        )}
        <QueryState query={report} loadingLabel="Running the report">
          {(data) => (
            <>
              {name === "admissions" && (
                <div className="panel-body">
                  <FlowChart days={data.rows as unknown as FlowDay[]} />
                </div>
              )}
              {name === "length-of-stay" && (
                <div className="panel-body">
                  <LengthOfStay report={data} />
                </div>
              )}
              {name === "procedures" && (
                <div className="panel-body">
                  <ProcedureOutcomes report={data} />
                </div>
              )}
              {name === "outstanding-procedures" && wards.data && (
                <div className="panel-body">
                  <WorkloadGrid report={data} wards={wards.data} />
                </div>
              )}
              {name === "occupancy" && (
                <div className="panel-body">
                  <PercentBars report={data} labelKey="wardName" valueKey="occupancyPercent" />
                </div>
              )}
              {name === "utilization" && (
                <div className="panel-body">
                  <PercentBars report={data} labelKey="ward" valueKey="utilizationPercent" />
                </div>
              )}
              <ReportTable report={data} />
            </>
          )}
        </QueryState>
      </Panel>
    </div>
  );
}
