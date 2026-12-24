import { useState } from "react";
import { Link, useParams } from "react-router";
import type { AdmissionDetailsResponse, ProcedureView } from "../../api/generated";
import { useAdmission } from "../../api/queries";
import { can } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { ageOn, daysBetween, formatDate, formatDateTime, formatWhen, hospitalDateOf } from "../../lib/format";
import { Badge, Button, EmptyState, PageHeader, Panel } from "../../ui/components";
import { IconCalendar, IconCheck, IconFlask, IconLogout, IconPlus, IconTransfer, IconUser } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { CompleteDialog } from "../worklist/CompleteDialog";
import { OrderStatusBadge, PriorityBadge, dischargeOutlook, dispositionLabel } from "../shared";
import {
  CancelOrderDialog,
  DischargeDialog,
  ExpectedDischargeDialog,
  HandoverDialog,
  OrderProcedureDialog,
  TransferDialog,
} from "./dialogs";
import { Journey } from "./Journey";

type Open =
  | { kind: "transfer" | "date" | "handover" | "order" | "discharge" }
  | { kind: "complete" | "cancel"; order: ProcedureView }
  | null;

export function AdmissionPage() {
  const { id = "" } = useParams();
  const query = useAdmission(id);
  return (
    <div className="page">
      <QueryState query={query} loadingLabel="Loading the admission" rows={8}>
        {(details) => <AdmissionView details={details} reload={() => void query.refetch()} />}
      </QueryState>
    </div>
  );
}

function AdmissionView({ details, reload }: { details: AdmissionDetailsResponse; reload: () => void }) {
  const me = useMe();
  const [open, setOpen] = useState<Open>(null);
  const a = details.admission;
  const active = a.status === "ACTIVE";
  const direct = active && can.directCare(me, a);
  const team = active && can.careTeam(me, a);
  const outlook = active ? dischargeOutlook(a.expectedDischargeDate) : null;
  const pending = details.procedures.filter((p) => p.status === "PENDING");
  const close = () => setOpen(null);

  return (
    <>
      <PageHeader
        breadcrumb={
          <>
            <Link to="/patients">Patients</Link> / <Link to={`/patients/${details.patientId}`}>{details.patientName}</Link> /
            Admission
          </>
        }
        title={
          <span className="row" style={{ gap: "var(--space-3)" }}>
            {details.patientName}
            {active ? <Badge tone="info">In hospital</Badge> : <Badge>Discharged</Badge>}
          </span>
        }
        actions={
          active && (
            <>
              {team && (
                <Button icon={<IconTransfer size={16} />} onClick={() => setOpen({ kind: "transfer" })}>
                  Transfer
                </Button>
              )}
              {direct && (
                <>
                  <Button icon={<IconFlask size={16} />} onClick={() => setOpen({ kind: "order" })}>
                    Order procedure
                  </Button>
                  <Button variant="primary" icon={<IconLogout size={16} />} onClick={() => setOpen({ kind: "discharge" })}>
                    Discharge
                  </Button>
                </>
              )}
            </>
          )
        }
      />

      <section className="patient-banner" aria-label="Patient and admission">
        <dl>
          <div>
            <dt>Hospital number</dt>
            <dd className="mono">{details.hospitalNumber}</dd>
          </div>
          <div>
            <dt>Born</dt>
            <dd>
              {formatDate(details.dateOfBirth)} ({ageOn(details.dateOfBirth)} y)
            </dd>
          </div>
          {active && (
            <div>
              <dt>Location</dt>
              <dd>
                {a.currentWard} · bed {a.currentBed}
              </dd>
            </div>
          )}
          <div>
            <dt>Attending</dt>
            <dd>{a.attendingDoctor}</dd>
          </div>
          <div>
            <dt>Admitted</dt>
            <dd>{formatDateTime(a.admittedAt)}</dd>
          </div>
        </dl>
      </section>

      <Panel
        title="The stay so far"
        description={`Day ${daysBetween(hospitalDateOf(a.admittedAt), hospitalDateOf(a.dischargedAt ?? new Date())) + 1}${active ? `, planned to go home ${formatDate(a.expectedDischargeDate)}` : ""}`}
      >
        <Journey details={details} />
      </Panel>

      {!active && (
        <Panel title="Discharge">
          <dl className="details">
            <dt>Discharged</dt>
            <dd>{formatDateTime(a.dischargedAt)}</dd>
            <dt>To</dt>
            <dd>{dispositionLabel(a.dischargeDisposition)}</dd>
            {a.dischargeNote && (
              <>
                <dt>Note</dt>
                <dd>{a.dischargeNote}</dd>
              </>
            )}
          </dl>
        </Panel>
      )}

      <div className="grid grid-main-side">
        <Panel
          title="Procedures"
          description={pending.length ? `${pending.length} pending` : "None pending"}
          flush
          actions={
            direct && (
              <Button size="sm" icon={<IconPlus size={14} />} onClick={() => setOpen({ kind: "order" })}>
                Order
              </Button>
            )
          }
        >
          {details.procedures.length === 0 ? (
            <EmptyState compact icon={<IconFlask />} title="No procedures ordered">
              {direct ? "Order tests and treatments from the catalogue." : "Orders placed by doctors appear here."}
            </EmptyState>
          ) : (
            <div className="table-wrap" tabIndex={0} role="group" aria-label="Procedures">
              <table className="table stacked">
                <thead>
                  <tr>
                    <th scope="col">Procedure</th>
                    <th scope="col">Priority</th>
                    <th scope="col">Status</th>
                    <th scope="col">Due</th>
                    <th scope="col">Ordered</th>
                    <th scope="col">
                      <span className="visually-hidden">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {sortOrders(details.procedures).map((p) => {
                    const overdue = p.status === "PENDING" && new Date(p.dueAt).getTime() < Date.now();
                    return (
                      <tr key={p.id}>
                        <td data-label="Procedure">
                          <span className="primary-cell">{p.name}</span>
                          {p.instructions && <div className="subtle">{p.instructions}</div>}
                          {p.closingNote && <div className="subtle">Outcome: {p.closingNote}</div>}
                        </td>
                        <td data-label="Priority">
                          <PriorityBadge priority={p.priority} />
                        </td>
                        <td data-label="Status">
                          <OrderStatusBadge status={p.status} overdue={overdue} />
                          {p.closedAt && (
                            <div className="subtle">
                              <span className="nowrap">{formatWhen(p.closedAt)}</span> · {p.closedBy}
                            </div>
                          )}
                        </td>
                        <td data-label="Due" className="tabular nowrap">
                          {formatWhen(p.dueAt)}
                        </td>
                        <td data-label="Ordered">
                          <span className="tabular nowrap">{formatWhen(p.orderedAt)}</span>
                          <div className="subtle nowrap">{p.orderedBy}</div>
                        </td>
                        <td className="actions">
                          {p.status === "PENDING" && (
                            <div className="row" style={{ justifyContent: "flex-end" }}>
                              {team && (
                                <Button
                                  size="sm"
                                  icon={<IconCheck size={14} />}
                                  onClick={() => setOpen({ kind: "complete", order: p })}
                                  aria-label={`Record ${p.name} as done`}
                                >
                                  Done
                                </Button>
                              )}
                              {direct && (
                                <Button
                                  size="sm"
                                  variant="ghost"
                                  onClick={() => setOpen({ kind: "cancel", order: p })}
                                  aria-label={`Cancel ${p.name}`}
                                >
                                  Cancel
                                </Button>
                              )}
                            </div>
                          )}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </Panel>

        <div className="stack">
          {active && (
            <Panel
              title="Plan"
              headingLevel={2}
              actions={
                direct && (
                  <Button size="sm" variant="ghost" icon={<IconCalendar size={14} />} onClick={() => setOpen({ kind: "date" })}>
                    Change date
                  </Button>
                )
              }
            >
              <dl className="details">
                <dt>Planned discharge</dt>
                <dd>
                  {formatDate(a.expectedDischargeDate)}
                  {outlook?.soon && (
                    <div>
                      <Badge tone={outlook.tone}>{outlook.text}</Badge>
                    </div>
                  )}
                </dd>
                <dt>Reason</dt>
                <dd>{a.reason ?? <span className="empty-cell">Not recorded</span>}</dd>
                <dt>Attending</dt>
                <dd>
                  {a.attendingDoctor}
                  {direct && (
                    <div>
                      <button className="btn btn-ghost btn-sm" style={{ paddingLeft: 0 }} onClick={() => setOpen({ kind: "handover" })}>
                        <IconUser size={14} /> Hand over
                      </button>
                    </div>
                  )}
                </dd>
              </dl>
            </Panel>
          )}
          <Panel title="Stays">
            <ol className="timeline">
              {a.stays.map((s, i) => (
                <li key={i}>
                  <div className="when">
                    {formatDateTime(s.from)}
                    {s.until ? ` – ${formatDateTime(s.until)}` : " – now"}
                  </div>
                  <div className="what">
                    {s.ward} · bed {s.bed}
                  </div>
                  {s.transferReason && <div className="extra">Transferred: {s.transferReason}</div>}
                </li>
              ))}
              {!active && (
                <li data-tone="end">
                  <div className="when">{formatDateTime(a.dischargedAt)}</div>
                  <div className="what">Discharged · {dispositionLabel(a.dischargeDisposition)}</div>
                </li>
              )}
            </ol>
          </Panel>
          {active && !team && !direct && (
            <p className="subtle">
              You can read this admission but changes are made by its care team (the attending doctor and staff on
              its ward).
            </p>
          )}
        </div>
      </div>

      {open?.kind === "transfer" && <TransferDialog details={details} open onClose={close} onReload={reload} />}
      {open?.kind === "date" && <ExpectedDischargeDialog details={details} open onClose={close} onReload={reload} />}
      {open?.kind === "handover" && <HandoverDialog details={details} open onClose={close} onReload={reload} />}
      {open?.kind === "order" && <OrderProcedureDialog details={details} open onClose={close} />}
      {open?.kind === "discharge" && <DischargeDialog details={details} open onClose={close} onReload={reload} />}
      {open?.kind === "cancel" && (
        <CancelOrderDialog order={open.order} patientName={details.patientName} open onClose={close} />
      )}
      {open?.kind === "complete" && (
        <CompleteDialog
          item={{
            orderId: open.order.id,
            version: open.order.version,
            procedure: open.order.name,
            priority: open.order.priority,
            dueAt: open.order.dueAt,
            patientName: details.patientName,
            instructions: open.order.instructions,
          }}
          open
          onClose={close}
        />
      )}
    </>
  );
}

const PRIORITY_RANK: Record<string, number> = { STAT: 0, URGENT: 1, ROUTINE: 2 };

/** Pending first (most urgent, then earliest due), then the rest newest first. */
export function sortOrders(orders: ProcedureView[]): ProcedureView[] {
  return [...orders].sort((x, y) => {
    const px = x.status === "PENDING" ? 0 : 1;
    const py = y.status === "PENDING" ? 0 : 1;
    if (px !== py) return px - py;
    if (px === 0) {
      const r = (PRIORITY_RANK[x.priority] ?? 3) - (PRIORITY_RANK[y.priority] ?? 3);
      return r !== 0 ? r : x.dueAt.localeCompare(y.dueAt);
    }
    return (y.closedAt ?? y.orderedAt).localeCompare(x.closedAt ?? x.orderedAt);
  });
}
