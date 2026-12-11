// The administrator's first screen: hospital capacity now, what is outstanding on each ward, and the last two
// weeks of admissions. Built only from the reports and the ward counts, which hold no patient details.
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { describeError } from "../../api/errors";
import { request } from "../../api/http";
import { keys, useWards } from "../../api/queries";
import { useSession } from "../../auth/session";
import { addDays, formatDateTime, hospitalToday } from "../../lib/format";
import { Alert, Button, ButtonLink, Figure, PageHeader, Panel } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconBed, IconRefresh } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { DailyChart, formatCell, useReport } from "../reports/report";
import { CapacityBar, occupancyPercent, PriorityBadge } from "../shared";

export function AdminOverview() {
  const wards = useWards();
  const today = hospitalToday();
  const outstanding = useReport("outstanding-procedures");
  const admissions = useReport("admissions", addDays(today, -13), today);

  return (
    <div className="page">
      <PageHeader
        title="Hospital overview"
        description="Capacity and workload across wards. Administrators see figures, not patients."
        actions={
          <ButtonLink to="/beds" icon={<IconBed size={16} />}>
            Bed board
          </ButtonLink>
        }
      />
      <QueryState query={wards} loadingLabel="Loading wards" rows={4}>
        {(all) => {
          const total = all.reduce(
            (t, w) => ({ beds: t.beds + w.beds, occupied: t.occupied + w.occupied, outOfService: t.outOfService + w.outOfService, available: t.available + w.available }),
            { beds: 0, occupied: 0, outOfService: 0, available: 0 },
          );
          const pct = occupancyPercent(total);
          return (
            <>
              <dl className="figures">
                <Figure label="Beds" value={total.beds} note={`${all.length} wards`} />
                <Figure label="Occupied" value={total.occupied} note={pct === null ? undefined : `${pct}% of beds in service`} />
                <Figure label="Available now" value={total.available} tone={total.available === 0 ? "danger" : undefined} />
                <Figure label="Out of service" value={total.outOfService} />
              </dl>
              <Panel title="Wards" flush>
                <div className="table-wrap">
                  <table className="table stacked">
                    <thead>
                      <tr>
                        <th scope="col">Ward</th>
                        <th scope="col" style={{ width: "45%" }}>
                          Capacity
                        </th>
                        <th scope="col" className="num">
                          Occupancy
                        </th>
                      </tr>
                    </thead>
                    <tbody>
                      {all.map((w) => (
                        <tr key={w.id}>
                          <td data-label="Ward">
                            <Link className="primary-cell" to={`/beds?ward=${w.id}`}>
                              {w.name}
                            </Link>{" "}
                            <span className="subtle mono">{w.code}</span>
                          </td>
                          <td data-label="Capacity">
                            <CapacityBar ward={w} label={w.name} />
                          </td>
                          <td data-label="Occupancy" className="num tabular">
                            {occupancyPercent(w) === null ? "—" : `${occupancyPercent(w)}%`}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </Panel>
            </>
          );
        }}
      </QueryState>

      <div className="grid grid-2">
        <Panel title="Outstanding procedures" description="Pending orders by ward and priority, now" flush footer={<Link to="/reports?report=outstanding-procedures">Open report</Link>}>
          <QueryState query={outstanding} compact>
            {(report) =>
              report.rows.length === 0 ? (
                <p className="muted" style={{ padding: "var(--space-5)" }}>
                  Nothing pending on any ward.
                </p>
              ) : (
                <div className="table-wrap" tabIndex={0} role="group" aria-label="Outstanding procedures">
                  <table className="table">
                    <thead>
                      <tr>
                        <th scope="col">Ward</th>
                        <th scope="col">Priority</th>
                        <th scope="col" className="num">
                          Pending
                        </th>
                        <th scope="col" className="num">
                          Overdue
                        </th>
                        <th scope="col">Earliest due</th>
                      </tr>
                    </thead>
                    <tbody>
                      {report.rows.map((r, i) => (
                        <tr key={i}>
                          <td>{String(r.ward)}</td>
                          <td>
                            <PriorityBadge priority={String(r.priority)} />
                          </td>
                          <td className="num tabular">{String(r.pending)}</td>
                          <td className="num tabular" style={Number(r.overdue) > 0 ? { color: "var(--danger)", fontWeight: 600 } : undefined}>
                            {String(r.overdue)}
                          </td>
                          <td className="tabular">{formatCell(r.oldestDue, { key: "oldestDue", label: "", type: "TIMESTAMP" })}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )
            }
          </QueryState>
        </Panel>
        <Panel title="Admissions and discharges" description="Last 14 days" footer={<Link to="/reports?report=admissions">Open report</Link>}>
          <QueryState query={admissions} compact>
            {(report) => <DailyChart report={report} />}
          </QueryState>
        </Panel>
      </div>
      <DemoPanel />
    </div>
  );
}

interface DemoInfo {
  demo: boolean;
  lastReset: string | null;
}

/** Only in a demo deployment: put the shared data back to its starting state. */
function DemoPanel() {
  const client = useQueryClient();
  const { signOut } = useSession();
  const [confirming, setConfirming] = useState(false);
  const demo = useQuery({
    queryKey: keys.demo,
    queryFn: ({ signal }) => request<DemoInfo>({ method: "GET", path: "/api/v1/demo" }, { signal }).catch(() => null),
  });
  const reset = useMutation({
    mutationFn: () => request<void>({ method: "POST", path: "/api/v1/demo/reset" }),
    onSuccess: async () => {
      setConfirming(false);
      client.clear();
      await signOut(); // the reset ends every session, this one included
    },
  });
  if (!demo.data?.demo) return null;
  return (
    <Panel title="Demo data" description={demo.data.lastReset ? `Last reset ${formatDateTime(demo.data.lastReset)}` : undefined}>
      <div className="row between">
        <p className="muted" style={{ maxWidth: "40rem" }}>
          Everyone shares this demo. Resetting restores the original fictional patients and admissions and signs
          everybody out. It also happens automatically every few hours.
        </p>
        <Button icon={<IconRefresh size={16} />} onClick={() => setConfirming(true)}>
          Reset demo data
        </Button>
      </div>
      {confirming && (
        <Dialog
          open
          onClose={() => setConfirming(false)}
          busy={reset.isPending}
          title="Reset the demo data?"
          description="All changes made by anyone since the last reset are discarded, and everyone is signed out."
          footer={
            <>
              <Button onClick={() => setConfirming(false)} disabled={reset.isPending}>
                Keep the data
              </Button>
              <Button variant="danger" busy={reset.isPending} onClick={() => reset.mutate()}>
                Reset and sign out
              </Button>
            </>
          }
        >
          {reset.error && (
            <Alert tone="danger" title={describeError(reset.error).title}>
              {describeError(reset.error).detail}
            </Alert>
          )}
          <p className="muted">You will be returned to the sign-in page.</p>
        </Dialog>
      )}
    </Panel>
  );
}
