// The first screen for doctors ("My patients") and nurses ("Ward overview"). Different questions, so different
// layouts: a doctor wants their own patients and who is due to go home; a nurse wants the ward's beds and what is
// due now.
import { useState } from "react";
import { Link } from "react-router";
import type { AdmissionListItem, WorklistResponse } from "../../api/generated";
import { useAdmissions, useWards, useWorklist } from "../../api/queries";
import { useMe, type Me } from "../../auth/session";
import { HOSPITAL_TIME_ZONE, daysBetween, formatDate, hospitalToday } from "../../lib/format";
import { Badge, ButtonLink, EmptyState, Figure, PageHeader, Panel, Segmented } from "../../ui/components";
import { IconBed, IconUserPlus } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { CompleteDialog } from "../worklist/CompleteDialog";
import { WorklistPanel } from "../worklist/WorklistPage";
import { CapacityBar, dischargeOutlook } from "../shared";

export function DoctorHome() {
  const me = useMe();
  const admissions = useAdmissions();
  const worklist = useWorklist();
  const [scope, setScope] = useState<"mine" | "ward">("mine");
  const [completing, setCompleting] = useState<WorklistResponse | null>(null);
  const today = hospitalToday();

  return (
    <div className="page">
      <PageHeader
        title={`Good ${greeting()}, ${me.displayName}`}
        description={me.wards.length ? `Working on ${me.wards.map((w) => w.name).join(", ")}` : "No ward assignment: you see the patients you attend."}
        actions={
          <ButtonLink to="/admit" variant="primary" icon={<IconUserPlus size={16} />}>
            Admit a patient
          </ButtonLink>
        }
      />
      <QueryState query={admissions} loadingLabel="Loading your patients" rows={6}>
        {(all) => {
          const mine = all.filter((a) => a.attendingDoctorId === me.id);
          const shown = scope === "mine" ? mine : all;
          const dueOut = mine.filter((a) => daysBetween(today, a.expectedDischargeDate) <= 0).length;
          const pendingMine = (worklist.data ?? []).filter((w) => mine.some((a) => a.hospitalNumber === w.hospitalNumber));
          return (
            <>
              <dl className="figures">
                <Figure label="Patients you attend" value={mine.length} />
                <Figure label="Planned discharge today or earlier" value={dueOut} tone={dueOut ? "warn" : undefined} note="Your patients" />
                <Figure
                  label="Pending procedures"
                  value={worklist.isSuccess ? pendingMine.length : "…"}
                  note={worklist.isSuccess ? `${pendingMine.filter((w) => w.overdue).length} overdue` : undefined}
                  tone={pendingMine.some((w) => w.overdue) ? "danger" : undefined}
                />
                <Figure label="On your wards" value={all.length} note="All active admissions" />
              </dl>
              <div className="grid grid-main-side">
                <Panel
                  title="Patients"
                  flush
                  actions={
                    <Segmented
                      label="Which patients"
                      value={scope}
                      onChange={setScope}
                      options={[
                        { value: "mine", label: `Mine (${mine.length})` },
                        { value: "ward", label: `Ward (${all.length})` },
                      ]}
                    />
                  }
                >
                  <AdmissionsTable items={shown} meId={me.id} today={today} empty={scope === "mine" ? "You are not attending any admitted patient." : "No patients are admitted on your wards."} />
                </Panel>
                <WorklistPanel
                  title="Due procedures"
                  items={(worklist.data ?? []).slice()}
                  onComplete={setCompleting}
                  limit={6}
                />
              </div>
            </>
          );
        }}
      </QueryState>
      {completing && <CompleteDialog item={completing} open onClose={() => setCompleting(null)} />}
    </div>
  );
}

function AdmissionsTable({ items, meId, today, empty }: { items: AdmissionListItem[]; meId: string; today: string; empty: string }) {
  if (items.length === 0) return <EmptyState compact icon={<IconBed />} title="No patients">{empty}</EmptyState>;
  const sorted = [...items].sort((a, b) => a.expectedDischargeDate.localeCompare(b.expectedDischargeDate) || a.bed.localeCompare(b.bed));
  return (
    <div className="table-wrap">
      <table className="table stacked">
        <thead>
          <tr>
            <th scope="col">Patient</th>
            <th scope="col">Bed</th>
            <th scope="col">Admitted</th>
            <th scope="col">Planned discharge</th>
            <th scope="col">Attending</th>
          </tr>
        </thead>
        <tbody>
          {sorted.map((a) => {
            const outlook = dischargeOutlook(a.expectedDischargeDate, today);
            return (
              <tr key={a.id}>
                <td data-label="Patient">
                  <Link className="primary-cell" to={`/admissions/${a.id}`}>
                    {a.patientName}
                  </Link>
                  <div className="subtle mono">{a.hospitalNumber}</div>
                </td>
                <td data-label="Bed">
                  {a.bed} <span className="subtle">({a.ward})</span>
                </td>
                <td data-label="Admitted" className="tabular">
                  {formatDate(a.admittedAt.slice(0, 10))}
                  <div className="subtle">day {daysBetween(a.admittedAt.slice(0, 10), today) + 1}</div>
                </td>
                <td data-label="Planned discharge" className="tabular">
                  {formatDate(a.expectedDischargeDate)}
                  {outlook?.soon && (
                    <div>
                      <Badge tone={outlook.tone}>{outlook.tone === "danger" ? "Passed" : daysBetween(today, a.expectedDischargeDate) === 0 ? "Today" : "Tomorrow"}</Badge>
                    </div>
                  )}
                </td>
                <td data-label="Attending">{a.attendingDoctorId === meId ? "You" : a.attendingDoctor}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

export function NurseHome() {
  const me = useMe();
  const wards = useWards();
  const worklist = useWorklist();
  const admissions = useAdmissions();
  const [completing, setCompleting] = useState<WorklistResponse | null>(null);
  const today = hospitalToday();
  const myWards = (wards.data ?? []).filter((w) => me.wards.some((m) => m.id === w.id));

  return (
    <div className="page">
      <PageHeader
        title={myWards.length === 1 ? myWards[0]!.name : "Ward overview"}
        description={`Good ${greeting()}, ${me.displayName}.`}
        actions={
          <>
            <ButtonLink to="/patients/new">Register a patient</ButtonLink>
            <ButtonLink to="/beds" variant="primary" icon={<IconBed size={16} />}>
              Bed board
            </ButtonLink>
          </>
        }
      />
      {me.wards.length === 0 && <NoWardNotice me={me} />}
      <QueryState query={worklist} loadingLabel="Loading the worklist" rows={5}>
        {(items) => {
          const overdue = items.filter((i) => i.overdue).length;
          const leaving = (admissions.data ?? []).filter((a) => daysBetween(today, a.expectedDischargeDate) <= 0);
          return (
            <>
              <dl className="figures">
                <Figure label="Overdue procedures" value={overdue} tone={overdue ? "danger" : undefined} />
                <Figure label="Pending procedures" value={items.length} />
                {myWards.map((w) => (
                  <Figure key={w.id} label={`Free beds, ${w.code}`} value={w.available} note={`of ${w.beds}; ${w.outOfService} out of service`} />
                ))}
                <Figure label="Planned to go home today" value={admissions.isSuccess ? leaving.length : "…"} />
              </dl>
              <div className="grid grid-main-side">
                <WorklistPanel items={items} onComplete={setCompleting} limit={8} title="Due now and next" />
                <div className="stack" style={{ gap: "var(--space-6)" }}>
                  {myWards.length > 0 && (
                    <Panel title="Beds" actions={<Link to="/beds">Open the bed board</Link>}>
                      {myWards.map((w) => (
                        <div key={w.id} className="ward-capacity">
                          {myWards.length > 1 && <h3>{w.name}</h3>}
                          <CapacityBar ward={w} label={w.name} />
                        </div>
                      ))}
                    </Panel>
                  )}
                  <Panel title="Going home soon" description="Planned discharge today or tomorrow" flush>
                    {admissions.isSuccess && (
                      <SoonList items={admissions.data.filter((a) => daysBetween(today, a.expectedDischargeDate) <= 1)} today={today} />
                    )}
                  </Panel>
                </div>
              </div>
            </>
          );
        }}
      </QueryState>
      {completing && <CompleteDialog item={completing} open onClose={() => setCompleting(null)} />}
    </div>
  );
}

function SoonList({ items, today }: { items: AdmissionListItem[]; today: string }) {
  if (items.length === 0) {
    return (
      <p className="muted" style={{ padding: "var(--space-4) var(--space-5)" }}>
        No planned discharges today or tomorrow.
      </p>
    );
  }
  return (
    <ul className="leaving-list">
      {items
        .sort((a, b) => a.expectedDischargeDate.localeCompare(b.expectedDischargeDate))
        .map((a) => {
          const outlook = dischargeOutlook(a.expectedDischargeDate, today);
          const days = daysBetween(today, a.expectedDischargeDate);
          return (
            <li key={a.id}>
              <span className="bed-no">{a.bed}</span>
              <span>
                <Link to={`/admissions/${a.id}`}>{a.patientName}</Link>
                <span className="who">{a.attendingDoctor}</span>
              </span>
              {outlook && <Badge tone={outlook.tone}>{days < 0 ? "Passed" : days === 0 ? "Today" : "Tomorrow"}</Badge>}
            </li>
          );
        })}
    </ul>
  );
}

function NoWardNotice({ me }: { me: Me }) {
  return (
    <Panel>
      <EmptyState compact icon={<IconBed />} title="You are not assigned to a ward">
        {me.displayName}, an administrator assigns nurses to wards. Until then the worklist and bed details stay
        empty.
      </EmptyState>
    </Panel>
  );
}

function greeting(now = new Date()): string {
  const hour = Number(new Intl.DateTimeFormat("en-GB", { hour: "numeric", hourCycle: "h23", timeZone: HOSPITAL_TIME_ZONE }).format(now));
  return hour < 12 ? "morning" : hour < 18 ? "afternoon" : "evening";
}
