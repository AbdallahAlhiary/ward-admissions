// The administrator's first screen: how full the hospital is, how it got there, and whether the coming week fits.
// Built only from the reports, the ward counts and the bed board, none of which give an administrator patient
// details.
import { useMutation, useQueries, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState } from "react";
import { Link } from "react-router";
import { describeError } from "../../api/errors";
import { api, type ReportResponse, type WardResponse } from "../../api/generated";
import { request } from "../../api/http";
import { keys, useWards } from "../../api/queries";
import { useDemo } from "../../auth/demo";
import { useSession } from "../../auth/session";
import { BedForecast } from "../../charts/BedForecast";
import { BedRing } from "../../charts/BedRing";
import { FlowChart } from "../../charts/FlowChart";
import { addDays, formatDateTime, hospitalToday } from "../../lib/format";
import { censusFrom, type FlowDay } from "../../lib/planning";
import { Alert, Button, ButtonLink, PageHeader, Panel, Segmented } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconBed, IconRefresh } from "../../ui/icons";
import { CountUp } from "../../ui/motion";
import { QueryState } from "../../ui/QueryState";
import { LengthOfStay, ProcedureOutcomes, WorkloadGrid } from "../reports/charts";
import { useReport } from "../reports/report";
import { bedState, occupancyPercent, type BedState } from "../shared";

type Range = "7" | "14" | "30";

export function AdminOverview() {
  const wards = useWards();
  const today = hospitalToday();
  const [range, setRange] = useState<Range>("14");
  const outstanding = useReport("outstanding-procedures");
  const month = useReport("admissions", addDays(today, -29), today);
  const stays = useReport("length-of-stay", addDays(today, -29), today);
  const procedures = useReport("procedures", addDays(today, -29), today);
  const boards = useQueries({
    queries: (wards.data ?? []).map((w) => ({
      queryKey: keys.beds(w.id),
      queryFn: ({ signal }: { signal: AbortSignal }) => api.bedBoard(w.id, { signal }),
      refetchInterval: 60_000,
    })),
  });
  const beds = boards.length > 0 && boards.every((b) => b.data) ? boards.flatMap((b) => b.data!) : null;
  const flow = useMemo(() => trimLead((month.data?.rows ?? []) as unknown as FlowDay[]), [month.data]);

  return (
    <div className="page">
      <PageHeader
        title="Hospital overview"
        description="Figures for every ward. Patient details are not shown to administrators."
        actions={
          <ButtonLink to="/beds" icon={<IconBed size={16} />}>
            Bed board
          </ButtonLink>
        }
      />
      <QueryState query={wards} loadingLabel="Loading wards" rows={8}>
        {(all) => {
          const total = sum(all);
          const usable = total.beds - total.outOfService;
          const census = censusFrom(total.occupied, flow);
          const recent = census.slice(-14);
          const typical = recent.length ? recent.reduce((s, d) => s + d.admissions, 0) / recent.length : 0;
          return (
            <>
              <div className="overview-top">
                <Occupancy wards={all} total={total} states={all.map((_, i) => boards[i]?.data?.map((b) => bedState(b, today)))} />
                <TodayFigures total={total} flow={recent} outstanding={outstanding.data} />
              </div>

              <Panel
                title="Patients in hospital"
                description="Closing count for each day, with that day's admissions and discharges"
                actions={
                  <Segmented
                    label="Period"
                    value={range}
                    onChange={setRange}
                    options={[
                      { value: "7", label: "7 days" },
                      { value: "14", label: "14 days" },
                      { value: "30", label: "30 days" },
                    ]}
                  />
                }
              >
                <QueryState query={month} loadingLabel="Loading admissions" rows={6}>
                  {() => <FlowChart key={range} days={census.slice(-Number(range))} capacity={usable} />}
                </QueryState>
              </Panel>

              <div className="grid grid-main-side grid-even">
                <Panel title="The week ahead" description="Beds in service if everybody leaves on their planned day">
                  {beds && month.isSuccess ? (
                    <BedForecast beds={beds} today={today} typical={typical} />
                  ) : (
                    <div className="skeleton" style={{ height: 320 }} role="status" aria-label="Loading beds" />
                  )}
                </Panel>
                <Panel
                  title="Outstanding procedures"
                  description="Pending orders now, by ward and priority"
                  footer={<Link to="/reports?report=outstanding-procedures">Open report</Link>}
                >
                  <QueryState query={outstanding} compact>
                    {(report) => <WorkloadGrid report={report} wards={all} />}
                  </QueryState>
                </Panel>
              </div>
            </>
          );
        }}
      </QueryState>

      <div className="grid grid-2">
        <Panel title="Length of stay" description="Patients discharged in the last 30 days" footer={<Link to="/reports?report=length-of-stay">Open report</Link>}>
          <QueryState query={stays} compact>
            {(report) => <LengthOfStay report={report} />}
          </QueryState>
        </Panel>
        <Panel title="Procedures" description="Ordered in the last 30 days" footer={<Link to="/reports?report=procedures">Open report</Link>}>
          <QueryState query={procedures} compact>
            {(report) => <ProcedureOutcomes report={report} />}
          </QueryState>
        </Panel>
      </div>
      <DemoPanel />
    </div>
  );
}

type Totals = Pick<WardResponse, "beds" | "occupied" | "outOfService" | "available">;

function sum(all: WardResponse[]): Totals {
  return all.reduce<Totals>(
    (t, w) => ({ beds: t.beds + w.beds, occupied: t.occupied + w.occupied, outOfService: t.outOfService + w.outOfService, available: t.available + w.available }),
    { beds: 0, occupied: 0, outOfService: 0, available: 0 },
  );
}

/** Leaves out the days before the first admission on record: a hospital that had not opened was not empty. */
function trimLead(days: FlowDay[]): FlowDay[] {
  const first = days.findIndex((d) => d.admissions > 0 || d.discharges > 0);
  return first <= 0 ? days : days.slice(first);
}

function Occupancy({ wards, total, states }: { wards: WardResponse[]; total: Totals; states: (BedState[] | undefined)[] }) {
  const [highlight, setHighlight] = useState<string | null>(null);
  const picked = wards.find((w) => w.id === highlight);
  const shown = picked ?? total;
  const pct = occupancyPercent(shown);
  const ring = wards.map((w, i) => ({
    id: w.id,
    name: w.name,
    beds: sortStates(
      states[i] ?? [
        ...Array<BedState>(w.occupied).fill("occupied"),
        ...Array<BedState>(w.available).fill("free"),
        ...Array<BedState>(w.outOfService).fill("oos"),
      ],
    ),
  }));
  return (
    <section className="occupancy" aria-labelledby="occupancy-title">
      <BedRing wards={ring} highlight={highlight} label={`${total.occupied} of ${total.beds} beds occupied, ${total.available} available, ${total.outOfService} out of service`}>
        <strong>{pct === null ? "None" : <CountUp value={pct} suffix="%" />}</strong>
        <span>{picked ? picked.name : "of beds in service"}</span>
      </BedRing>
      <div className="occupancy-side">
        <h2 id="occupancy-title">Occupancy now</h2>
        <ul className="occupancy-wards">
          {wards.map((w) => (
            <li key={w.id}>
              <Link
                to={`/beds?ward=${w.id}`}
                onPointerEnter={() => setHighlight(w.id)}
                onPointerLeave={() => setHighlight(null)}
                onFocus={() => setHighlight(w.id)}
                onBlur={() => setHighlight(null)}
              >
                <strong>{w.name}</strong>
                <span>
                  {w.occupied} of {w.beds - w.outOfService} taken, <b>{w.available} free</b>
                </span>
              </Link>
            </li>
          ))}
        </ul>
        <ul className="legend">
          <li>
            <i data-state="occupied" /> Occupied
          </li>
          <li>
            <i data-state="leaving" /> Going home soon
          </li>
          <li>
            <i data-state="free" /> Free
          </li>
          <li>
            <i data-state="oos" /> Out of service
          </li>
        </ul>
      </div>
    </section>
  );
}

const ORDER: Record<BedState, number> = { occupied: 0, leaving: 1, free: 2, oos: 3 };
const sortStates = (states: BedState[]) => [...states].sort((a, b) => ORDER[a] - ORDER[b]);

function TodayFigures({ total, flow, outstanding }: { total: Totals; flow: FlowDay[]; outstanding: ReportResponse | undefined }) {
  const now = flow[flow.length - 1];
  const overdue = (outstanding?.rows ?? []).reduce((s, r) => s + Number(r.overdue), 0);
  const pending = (outstanding?.rows ?? []).reduce((s, r) => s + Number(r.pending), 0);
  return (
    <dl className="kpis">
      <Kpi label="Available now" value={total.available} note={`${total.outOfService} out of service`} tone={total.available === 0 ? "danger" : "ok"} />
      <Kpi label="Overdue procedures" value={outstanding ? overdue : null} note={outstanding && `of ${pending} pending`} tone={overdue ? "danger" : undefined} />
      <Kpi label="Admitted today" value={now ? now.admissions : null} spark={flow.map((d) => d.admissions)} series="a" />
      <Kpi label="Discharged today" value={now ? now.discharges : null} spark={flow.map((d) => d.discharges)} series="b" />
    </dl>
  );
}

function Kpi({
  label,
  value,
  note,
  tone,
  spark,
  series,
}: {
  label: string;
  value: number | null;
  note?: string | undefined;
  tone?: "ok" | "danger" | undefined;
  spark?: number[] | undefined;
  series?: "a" | "b" | undefined;
}) {
  const max = Math.max(1, ...(spark ?? []));
  return (
    <div className="kpi" data-tone={tone}>
      <dt>{label}</dt>
      <dd>
        <span className="kpi-value">{value === null ? "…" : <CountUp value={value} />}</span>
        {note && <span className="note">{note}</span>}
        {spark && spark.length > 1 && (
          <span className="spark" data-series={series} role="img" aria-label={`Last ${spark.length} days: ${spark.join(", ")}`}>
            {spark.map((v, i) => (
              <i key={i} style={{ height: `${Math.max(6, (v / max) * 100)}%` }} />
            ))}
          </span>
        )}
      </dd>
    </div>
  );
}

/** Only in a demo deployment: put the shared data back to its starting state. */
function DemoPanel() {
  const client = useQueryClient();
  const { signOut } = useSession();
  const [confirming, setConfirming] = useState(false);
  const demo = useDemo();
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
