// Admitting a patient, in four short steps: who, where, the plan, and a review before anything is saved. The bed
// list comes from the server at the moment the step is shown, and the server checks again when the admission is
// confirmed, so a bed taken by someone else in between is reported rather than double-booked.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { api, type PatientSummaryResponse } from "../../api/generated";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected, keys, useDoctors, usePatientSummary, useWards } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { useMe } from "../../auth/session";
import { addDays, formatDate, hospitalToday } from "../../lib/format";
import { ActionError } from "../../ui/ActionError";
import { Alert, Button, ButtonLink, Field, Input, PageHeader, Panel, Select, Textarea } from "../../ui/components";
import { IconArrowRight, IconChevronLeft, IconUserPlus } from "../../ui/icons";
import { useToast } from "../../ui/Toasts";
import { describePatient, PatientSearch } from "../patients/PatientSearch";
import { bedState, CapacityBar } from "../shared";

const STEPS = ["Patient", "Ward and bed", "Plan", "Review"] as const;

export function AdmitPage() {
  const me = useMe();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const toast = useToast();
  const client = useQueryClient();
  const today = hospitalToday();

  const [step, setStep] = useState(0);
  const [patient, setPatient] = useState<PatientSummaryResponse | null>(null);
  const [wardId, setWardId] = useState(params.get("ward") ?? me.wards[0]?.id ?? "");
  const [bedId, setBedId] = useState(params.get("bed") ?? "");
  const [doctorId, setDoctorId] = useState(me.id);
  const [date, setDate] = useState(addDays(today, 3));
  const [reason, setReason] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});

  // A patient chosen elsewhere (patient record, registration) arrives as ?patient=<id>.
  const preselected = params.get("patient");
  // Demographics only: a patient being admitted is not yet anyone's to open in full.
  const preselectedQuery = usePatientSummary(preselected ?? "", !!preselected && !patient);
  useEffect(() => {
    const p = preselectedQuery.data;
    if (p && !patient) {
      setPatient(p);
      setStep(1);
    }
  }, [preselectedQuery.data, patient]);

  const wards = useWards();
  const doctors = useDoctors();
  const beds = useQuery({
    queryKey: keys.beds(wardId),
    queryFn: ({ signal }) => api.bedBoard(wardId, { signal }),
    enabled: !!wardId && step >= 1,
  });
  const free = (beds.data ?? []).filter((b) => b.status === "IN_SERVICE" && !b.occupied);
  const ward = wards.data?.find((w) => w.id === wardId);
  const bed = free.find((b) => b.id === bedId) ?? null;
  // A preselected bed that is no longer free is dropped, with a note.
  const bedGone = !!bedId && beds.isSuccess && !bed;

  const admit = useAction({
    run: (body: Parameters<typeof api.admit>[0], key) => api.admit(body, key),
    invalidates: affected.clinical,
    onSuccess: (created) => {
      toast(`${patient!.givenName} ${patient!.familyName} admitted to ${ward?.name}.`);
      void navigate(`/admissions/${created.id}`, { replace: true });
    },
  });

  const confirm = () =>
    admit.submit({
      patientId: patient!.id,
      wardId,
      ...(bedId ? { bedId } : {}),
      attendingDoctorId: doctorId,
      expectedDischargeDate: date,
      reason: reason.trim(),
    });

  useEffect(() => {
    if (isProblem(admit.error, "BED_OCCUPIED", "NO_FREE_BED", "BED_OUT_OF_SERVICE")) {
      void client.invalidateQueries({ queryKey: ["wards"] });
    }
  }, [admit.error, client]);

  const nextFromPlan = () => {
    const e: Record<string, string> = {};
    if (!doctorId) e.doctor = "Choose the attending doctor";
    if (!date) e.date = "Choose a planned discharge date";
    else if (date < today) e.date = "The planned discharge cannot be in the past";
    if (!reason.trim()) e.reason = "Give the reason for admission";
    setErrors(e);
    if (Object.keys(e).length === 0) setStep(3);
  };

  const server = fieldErrors(admit.error);
  const doctorName = doctors.data?.find((d) => d.id === doctorId)?.displayName ?? (doctorId === me.id ? me.displayName : "");

  return (
    <div className="page">
      <PageHeader title="Admit a patient" description="Nothing is saved until you confirm on the last step." />
      <ol className="steps" aria-label="Progress">
        {STEPS.map((s, i) => (
          <li key={s} aria-current={i === step ? "step" : undefined} data-done={i < step}>
            {s}
          </li>
        ))}
      </ol>

      <div className="grid grid-main-side">
        <div className="stack">
          {step === 0 && (
            <Panel
              title="Who is being admitted?"
              actions={
                <ButtonLink to="/patients/new?then=admit" icon={<IconUserPlus size={16} />}>
                  Register a new patient
                </ButtonLink>
              }
            >
              <PatientSearch autoFocus>
                {(results, q) =>
                  results.length === 0 ? (
                    <Alert tone="info" title={`No patient matches "${q}"`}>
                      Check the spelling or the hospital number, or register the patient first.
                    </Alert>
                  ) : (
                    <div className="choice-list" role="list">
                      {results.map((p) => (
                        <div role="listitem" key={p.id}>
                          <button
                            type="button"
                            className="choice"
                            style={{ width: "100%", textAlign: "left", background: "var(--surface)" }}
                            onClick={() => {
                              setPatient(p);
                              setStep(1);
                            }}
                          >
                            <span className="choice-text">
                              <strong>
                                {p.givenName} {p.familyName}
                              </strong>
                              <span className="muted">
                                <span className="mono">{p.hospitalNumber}</span> · {describePatient(p)}
                              </span>
                            </span>
                            <IconArrowRight style={{ marginLeft: "auto" }} />
                          </button>
                        </div>
                      ))}
                    </div>
                  )
                }
              </PatientSearch>
            </Panel>
          )}

          {step === 1 && patient && (
            <Panel title="Where to?" description={`${patient.givenName} ${patient.familyName} · ${patient.hospitalNumber}`}>
              <div className="stack">
                <Field label="Ward">
                  {(p) => (
                    <Select
                      {...p}
                      value={wardId}
                      onChange={(e) => {
                        setWardId(e.target.value);
                        setBedId("");
                      }}
                    >
                      <option value="">Choose a ward</option>
                      {(wards.data ?? []).map((w) => (
                        <option key={w.id} value={w.id}>
                          {w.name}: {w.available} of {w.beds} beds available
                        </option>
                      ))}
                    </Select>
                  )}
                </Field>
                {bedGone && (
                  <Alert tone="warn" title="The bed you picked is no longer free">
                    Someone else has just used it or taken it out of service. Choose another bed.
                  </Alert>
                )}
                {wardId && (
                  <fieldset>
                    <legend>Bed</legend>
                    {beds.isPending ? (
                      <p className="muted">Loading beds…</p>
                    ) : free.length === 0 ? (
                      <Alert tone="warn" title={`No free bed on ${ward?.name ?? "this ward"}`}>
                        Every in-service bed is occupied. Choose another ward, or wait for a discharge.
                      </Alert>
                    ) : (
                      <div className="bed-picker">
                        <label className="bed-option">
                          <input type="radio" name="bed" checked={!bed} onChange={() => setBedId("")} />
                          <strong>Any free bed</strong>
                          <span>Assigned on confirmation</span>
                        </label>
                        {free.map((b) => (
                          <label key={b.id} className="bed-option">
                            <input type="radio" name="bed" checked={bedId === b.id} onChange={() => setBedId(b.id)} />
                            <strong>{b.label}</strong>
                            <span>{b.room}</span>
                          </label>
                        ))}
                      </div>
                    )}
                  </fieldset>
                )}
                <div className="form-actions">
                  <Button icon={<IconChevronLeft size={16} />} onClick={() => setStep(0)}>
                    Back
                  </Button>
                  <Button variant="primary" disabled={!wardId || free.length === 0} onClick={() => { if (bedGone) setBedId(""); setStep(2); }}>
                    Continue
                  </Button>
                </div>
              </div>
            </Panel>
          )}

          {step === 2 && patient && (
            <Panel title="Plan">
              <form
                className="form"
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  nextFromPlan();
                }}
              >
                <div className="form-grid">
                  <Field label="Attending doctor" error={errors.doctor ?? server.attendingDoctorId}>
                    {(p) => (
                      <Select {...p} value={doctorId} onChange={(e) => setDoctorId(e.target.value)}>
                        {(doctors.data ?? [{ id: me.id, displayName: me.displayName }]).map((d) => (
                          <option key={d.id} value={d.id}>
                            {d.displayName}
                            {d.id === me.id ? " (you)" : ""}
                          </option>
                        ))}
                      </Select>
                    )}
                  </Field>
                  <Field label="Planned discharge" hint="Can be changed at any time during the stay." error={errors.date ?? server.expectedDischargeDate}>
                    {(p) => <Input {...p} type="date" min={today} max={addDays(today, 365)} value={date} onChange={(e) => setDate(e.target.value)} />}
                  </Field>
                  <Field label="Reason for admission" className="span-2" error={errors.reason ?? server.reason}>
                    {(p) => <Textarea {...p} maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="For example: Community-acquired pneumonia, IV antibiotics" />}
                  </Field>
                </div>
                <div className="form-actions">
                  <Button icon={<IconChevronLeft size={16} />} onClick={() => setStep(1)}>
                    Back
                  </Button>
                  <Button type="submit" variant="primary">
                    Review
                  </Button>
                </div>
              </form>
            </Panel>
          )}

          {step === 3 && patient && (
            <Panel title="Review and confirm">
              <div className="stack">
                <ActionError error={isProblem(admit.error, "VALIDATION_FAILED") ? null : admit.error} onRetry={confirm}>
                  {isProblem(admit.error, "BED_OCCUPIED", "NO_FREE_BED", "BED_OUT_OF_SERVICE") && (
                    <>
                      {" "}
                      <button className="btn btn-ghost btn-sm" onClick={() => { admit.reset(); setBedId(""); setStep(1); }}>
                        Choose another bed
                      </button>
                    </>
                  )}
                  {isProblem(admit.error, "PATIENT_ALREADY_ADMITTED") && (
                    <>
                      {" "}
                      <Link to={`/patients/${patient.id}`}>Open the patient's record</Link>
                    </>
                  )}
                </ActionError>
                <dl className="details">
                  <dt>Patient</dt>
                  <dd>
                    {patient.givenName} {patient.familyName} · <span className="mono">{patient.hospitalNumber}</span>
                  </dd>
                  <dt>Ward</dt>
                  <dd>{ward?.name}</dd>
                  <dt>Bed</dt>
                  <dd>{bed ? `${bed.label} (${bed.room})` : "Any free bed, assigned on confirmation"}</dd>
                  <dt>Attending</dt>
                  <dd>{doctorName}</dd>
                  <dt>Planned discharge</dt>
                  <dd>{formatDate(date)}</dd>
                  <dt>Reason</dt>
                  <dd>{reason.trim()}</dd>
                </dl>
                <div className="form-actions">
                  <Button icon={<IconChevronLeft size={16} />} onClick={() => setStep(2)} disabled={admit.busy}>
                    Back
                  </Button>
                  <Button variant="primary" busy={admit.busy} onClick={confirm}>
                    Confirm admission
                  </Button>
                </div>
              </div>
            </Panel>
          )}
        </div>
        <aside className="panel admit-summary" aria-label="This admission">
          <div className="panel-header">
            <h2>This admission</h2>
          </div>
          <div className="panel-body stack">
            <dl className="details">
              <dt>Patient</dt>
              <dd>
                {patient ? (
                  <>
                    {patient.givenName} {patient.familyName}
                    <span className="subtle mono" style={{ display: "block" }}>
                      {patient.hospitalNumber}
                    </span>
                  </>
                ) : (
                  <span className="empty-cell">Not chosen yet</span>
                )}
              </dd>
              <dt>Ward</dt>
              <dd>{step >= 1 && ward ? ward.name : <span className="empty-cell">Not chosen yet</span>}</dd>
              <dt>Bed</dt>
              <dd>{step >= 1 && ward ? (bed ? `${bed.label}, ${bed.room}` : "Any free bed") : <span className="empty-cell">Not chosen yet</span>}</dd>
              {step >= 2 && (
                <>
                  <dt>Attending</dt>
                  <dd>{doctorName}</dd>
                  <dt>Planned discharge</dt>
                  <dd>{formatDate(date)}</dd>
                </>
              )}
            </dl>
            {step >= 1 && ward && beds.data && (
              <CapacityBar ward={ward} label={ward.name} compact beds={beds.data.map((b) => bedState(b, today))} />
            )}
          </div>
        </aside>
      </div>
    </div>
  );
}
