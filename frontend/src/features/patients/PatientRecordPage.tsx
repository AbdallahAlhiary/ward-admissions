// A patient's record: demographics, the current admission if any, and the history of earlier stays with their
// procedures. Only the care team can open it; the server refuses anyone else and logs every successful view.
import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { api, type PatientRecordResponse } from "../../api/generated";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected, usePatient, usePatientSummary } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { isDoctor } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { ageOn, formatDate, formatDateTime, hospitalToday } from "../../lib/format";
import { ActionError } from "../../ui/ActionError";
import { Badge, Button, ButtonLink, EmptyState, Field, Input, PageHeader, Panel, Select } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconArrowRight, IconBed, IconLock, IconUserPlus } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { useToast } from "../../ui/Toasts";
import { OrderStatusBadge, PriorityBadge, SEX_LABEL, dischargeOutlook, dispositionLabel } from "../shared";
import { validatePatient } from "./RegisterPatientPage";

export function PatientRecordPage() {
  const { id = "" } = useParams();
  const [params] = useSearchParams();
  // Just registered: nobody is the patient's care team yet, so the record would be refused. Show the summary.
  const justRegistered = params.get("registered") === "1";
  const query = usePatient(id, !justRegistered);
  const outsideCare = justRegistered || isProblem(query.error, "ACCESS_DENIED");
  if (outsideCare) {
    return (
      <div className="page">
        <SummaryOnly id={id} justRegistered={justRegistered} />
      </div>
    );
  }
  return (
    <div className="page">
      <QueryState query={query} loadingLabel="Loading the record" rows={8}>
        {(record) => <Record record={record} reload={() => void query.refetch()} />}
      </QueryState>
    </div>
  );
}

/**
 * A patient whose clinical record this user may not open: not admitted, or cared for on another ward. The server
 * still lets every clinician see who the patient is, because that is how a patient is found and admitted.
 */
function SummaryOnly({ id, justRegistered }: { id: string; justRegistered: boolean }) {
  const me = useMe();
  const summary = usePatientSummary(id);
  return (
    <QueryState query={summary} loadingLabel="Loading the patient" rows={3}>
      {(p) => (
        <>
          <PageHeader
            breadcrumb={<Link to="/patients">Patients</Link>}
            title={`${p.givenName} ${p.familyName}`}
            actions={
              isDoctor(me) && (
                <ButtonLink to={`/admit?patient=${p.id}`} variant="primary" icon={<IconUserPlus size={16} />}>
                  Admit
                </ButtonLink>
              )
            }
          />
          <section className="patient-banner" aria-label="Patient details">
            <dl>
              <div>
                <dt>Hospital number</dt>
                <dd className="mono">{p.hospitalNumber}</dd>
              </div>
              <div>
                <dt>Born</dt>
                <dd>
                  {formatDate(p.dateOfBirth)} ({ageOn(p.dateOfBirth)} y)
                </dd>
              </div>
              <div>
                <dt>Sex</dt>
                <dd>{SEX_LABEL[p.sex] ?? p.sex}</dd>
              </div>
            </dl>
          </section>
          <Panel>
            <EmptyState compact icon={<IconLock />} title={justRegistered ? "Registered" : "Clinical record not available to you"}>
              {justRegistered
                ? "The patient is on the register. Their clinical record opens to the care team once they are admitted."
                : "Only the patient's care team can open the clinical record: the attending doctor, and doctors and nurses on the ward where the patient is now. Your attempt has been recorded in the audit trail."}
            </EmptyState>
          </Panel>
        </>
      )}
    </QueryState>
  );
}

function Record({ record, reload }: { record: PatientRecordResponse; reload: () => void }) {
  const me = useMe();
  const [editing, setEditing] = useState(false);
  const current = record.admissions.find((a) => a.status === "ACTIVE");
  const past = record.admissions.filter((a) => a.status !== "ACTIVE").sort((a, b) => b.admittedAt.localeCompare(a.admittedAt));
  const ordersFor = (admissionId: string) => record.procedures.filter((p) => p.admissionId === admissionId);
  const outlook = current ? dischargeOutlook(current.expectedDischargeDate) : null;

  return (
    <>
      <PageHeader
        breadcrumb={<Link to="/patients">Patients</Link>}
        title={`${record.givenName} ${record.familyName}`}
        actions={
          <>
            <Button onClick={() => setEditing(true)}>Correct details</Button>
            {!current && isDoctor(me) && (
              <ButtonLink to={`/admit?patient=${record.id}`} variant="primary" icon={<IconUserPlus size={16} />}>
                Admit
              </ButtonLink>
            )}
          </>
        }
      />
      <section className="patient-banner" aria-label="Patient details">
        <dl>
          <div>
            <dt>Hospital number</dt>
            <dd className="mono">{record.hospitalNumber}</dd>
          </div>
          <div>
            <dt>Born</dt>
            <dd>
              {formatDate(record.dateOfBirth)} ({ageOn(record.dateOfBirth)} y)
            </dd>
          </div>
          <div>
            <dt>Sex</dt>
            <dd>{SEX_LABEL[record.sex] ?? record.sex}</dd>
          </div>
          <div>
            <dt>Phone</dt>
            <dd>{record.phone ?? "—"}</dd>
          </div>
          <div>
            <dt>Registered</dt>
            <dd>{formatDate(record.registeredAt.slice(0, 10))}</dd>
          </div>
        </dl>
      </section>

      {current ? (
        <Panel
          title="Current admission"
          actions={
            <ButtonLink to={`/admissions/${current.id}`} variant="primary" icon={<IconArrowRight size={16} />}>
              Open admission
            </ButtonLink>
          }
        >
          <dl className="details">
            <dt>Location</dt>
            <dd>
              {current.currentWard} · bed {current.currentBed}
            </dd>
            <dt>Admitted</dt>
            <dd>{formatDateTime(current.admittedAt)}</dd>
            <dt>Attending</dt>
            <dd>{current.attendingDoctor}</dd>
            <dt>Planned discharge</dt>
            <dd>
              {formatDate(current.expectedDischargeDate)} {outlook?.soon && <Badge tone={outlook.tone}>{outlook.text}</Badge>}
            </dd>
            <dt>Pending procedures</dt>
            <dd>{ordersFor(current.id).filter((p) => p.status === "PENDING").length}</dd>
          </dl>
        </Panel>
      ) : (
        <Panel>
          <EmptyState compact icon={<IconBed />} title="Not in hospital">
            {isDoctor(me) ? "Admit the patient to give them a bed." : "A doctor admits the patient when a bed is needed."}
          </EmptyState>
        </Panel>
      )}

      <Panel title="Earlier stays" description={past.length ? `${past.length} recorded` : undefined}>
        {past.length === 0 ? (
          <p className="muted">No earlier stays in this hospital.</p>
        ) : (
          <ol className="timeline">
            {past.map((a) => (
              <li key={a.id}>
                <div className="when">
                  {formatDate(a.admittedAt.slice(0, 10))} – {a.dischargedAt ? formatDate(a.dischargedAt.slice(0, 10)) : "?"}
                </div>
                <div className="what">
                  <Link to={`/admissions/${a.id}`}>{a.stays.map((s) => s.ward).filter((w, i, all) => all.indexOf(w) === i).join(" → ")}</Link>
                  {" · "}
                  {a.attendingDoctor}
                </div>
                <div className="extra">
                  {a.reason ?? "No reason recorded"} · discharged {dispositionLabel(a.dischargeDisposition).toLowerCase()}
                </div>
                {ordersFor(a.id).length > 0 && (
                  <ul className="inline-list" style={{ marginTop: "var(--space-1)" }}>
                    {ordersFor(a.id).map((p) => (
                      <li key={p.id} className="row" style={{ gap: 4 }}>
                        <span className="subtle">{p.name}</span>
                        <OrderStatusBadge status={p.status} />
                        {p.priority !== "ROUTINE" && <PriorityBadge priority={p.priority} />}
                      </li>
                    ))}
                  </ul>
                )}
              </li>
            ))}
          </ol>
        )}
      </Panel>

      {editing && <EditDetailsDialog record={record} onClose={() => setEditing(false)} onReload={reload} />}
    </>
  );
}

function EditDetailsDialog({ record, onClose, onReload }: { record: PatientRecordResponse; onClose: () => void; onReload: () => void }) {
  const toast = useToast();
  const [form, setForm] = useState({
    givenName: record.givenName,
    familyName: record.familyName,
    dateOfBirth: record.dateOfBirth,
    sex: record.sex,
    phone: record.phone ?? "",
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const action = useAction({
    run: (body: typeof form) =>
      api.update(record.id, {
        expectedVersion: record.version,
        givenName: body.givenName.trim(),
        familyName: body.familyName.trim(),
        dateOfBirth: body.dateOfBirth,
        sex: body.sex,
        ...(body.phone.trim() ? { phone: body.phone.trim() } : {}),
      }),
    invalidates: affected.clinical,
    onSuccess: () => {
      toast("Patient details corrected.");
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) => setForm((f) => ({ ...f, [k]: e.target.value }));
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      wide
      title="Correct patient details"
      description="For mistakes in registration. Changes are recorded in the audit trail."
      onSubmit={() => {
        const e = validatePatient(form, hospitalToday());
        setErrors(e);
        if (Object.keys(e).length === 0) action.submit(form);
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Save
          </Button>
        </>
      }
    >
      <ActionError
        error={isProblem(action.error, "VALIDATION_FAILED") ? null : action.error}
        onReload={() => {
          onReload();
          onClose();
        }}
      />
      <div className="form-grid">
        <Field label="Given name" error={errors.givenName ?? server.givenName}>
          {(p) => <Input {...p} maxLength={200} value={form.givenName} onChange={set("givenName")} />}
        </Field>
        <Field label="Family name" error={errors.familyName ?? server.familyName}>
          {(p) => <Input {...p} maxLength={200} value={form.familyName} onChange={set("familyName")} />}
        </Field>
        <Field label="Date of birth" error={errors.dateOfBirth ?? server.dateOfBirth}>
          {(p) => <Input {...p} type="date" max={hospitalToday()} value={form.dateOfBirth} onChange={set("dateOfBirth")} />}
        </Field>
        <Field label="Sex" error={errors.sex}>
          {(p) => (
            <Select {...p} value={form.sex} onChange={set("sex")}>
              <option value="FEMALE">Female</option>
              <option value="MALE">Male</option>
              <option value="OTHER">Other</option>
              <option value="UNKNOWN">Not recorded</option>
            </Select>
          )}
        </Field>
        <Field label="Phone" optional error={errors.phone ?? server.phone}>
          {(p) => <Input {...p} type="tel" maxLength={40} value={form.phone} onChange={set("phone")} />}
        </Field>
      </div>
    </Dialog>
  );
}
