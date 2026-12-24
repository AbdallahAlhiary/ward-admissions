// The changes a care team makes to an admission. Each dialog sends one request with the version the user last saw;
// if someone else changed the admission in the meantime the server answers STALE_VERSION and the dialog offers to
// reload instead of overwriting their change.
import { useQuery } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { useNavigate } from "react-router";
import { api, type AdmissionDetailsResponse, type ProcedureView } from "../../api/generated";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected, keys, useCatalogue, useDoctors, useWards } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { addDays, formatDate, fromLocalInput, hospitalToday, toLocalInput } from "../../lib/format";
import { ActionError } from "../../ui/ActionError";
import { Alert, Button, Field, Input, Select, Textarea } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { useToast } from "../../ui/Toasts";
import { DISPOSITIONS, PriorityBadge } from "../shared";

type Details = AdmissionDetailsResponse;
interface Props {
  details: Details;
  open: boolean;
  onClose: () => void;
  onReload: () => void;
}

/** The usual reasons for a move, one press each; anything else is typed. */
const TRANSFER_REASONS = ["Closer observation", "Isolation", "Step-down from closer care", "Specialty review", "Bed needed"];

export function TransferDialog({
  details,
  open,
  onClose,
  onReload,
  target,
}: Props & {
  /** The bed already chosen, when the transfer starts from the bed board. */
  target?: { wardId: string; bedId: string } | undefined;
}) {
  const toast = useToast();
  const a = details.admission;
  const wards = useWards();
  const [wardId, setWardId] = useState(target?.wardId ?? a.currentWardId ?? "");
  const [bedId, setBedId] = useState(target?.bedId ?? "");
  const [reason, setReason] = useState("");
  const [missing, setMissing] = useState(false);
  const reasonField = useRef<HTMLTextAreaElement>(null);
  const beds = useQuery({
    queryKey: keys.beds(wardId),
    queryFn: ({ signal }) => api.bedBoard(wardId, { signal }),
    enabled: !!wardId,
  });
  const free = (beds.data ?? []).filter((b) => b.status === "IN_SERVICE" && !b.occupied);
  const sameWard = wardId === a.currentWardId;

  const action = useAction({
    run: (body: { wardId: string; bedId?: string; reason?: string; expectedVersion: number }, key) =>
      api.transfer(a.id, body, key),
    invalidates: affected.clinical,
    onSuccess: () => {
      toast(`${details.patientName} transferred. ${a.currentBed ? `Bed ${a.currentBed} is now free.` : ""}`);
      onClose();
    },
  });
  const submit = () => {
    if (!reason.trim()) {
      setMissing(true);
      reasonField.current?.focus();
      return;
    }
    action.submit({ wardId, ...(bedId ? { bedId } : {}), reason: reason.trim(), expectedVersion: a.version });
  };
  const noTarget = sameWard && !bedId;

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      wide
      title={`Transfer ${details.patientName}`}
      description={`Now in ${a.currentWard} · bed ${a.currentBed}`}
      onSubmit={() => !noTarget && submit()}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy} disabled={noTarget || !wardId}>
            Transfer
          </Button>
        </>
      }
    >
      <ActionError
        error={action.error}
        onRetry={submit}
        onReload={() => {
          onReload();
          onClose();
        }}
      >
        {isProblem(action.error, "BED_OCCUPIED", "NO_FREE_BED") && " Choose another bed below; the list has been refreshed."}
      </ActionError>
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
            {(wards.data ?? []).map((w) => (
              <option key={w.id} value={w.id}>
                {w.name} ({w.available} available)
              </option>
            ))}
          </Select>
        )}
      </Field>
      <fieldset>
        <legend>Bed</legend>
        {beds.isPending ? (
          <p className="muted">Loading beds…</p>
        ) : free.length === 0 ? (
          <Alert tone="warn" title="No free bed on this ward">
            Every in-service bed is occupied. Choose another ward.
          </Alert>
        ) : (
          <div className="bed-picker">
            {!sameWard && (
              <label className="bed-option">
                <input type="radio" name="bed" value="" checked={bedId === ""} onChange={() => setBedId("")} />
                <strong>Any free bed</strong>
                <span>The server picks one</span>
              </label>
            )}
            {free.map((b) => (
              <label key={b.id} className="bed-option">
                <input type="radio" name="bed" value={b.id} checked={bedId === b.id} onChange={() => setBedId(b.id)} />
                <strong>{b.label}</strong>
                <span>{b.room}</span>
              </label>
            ))}
          </div>
        )}
        {noTarget && free.length > 0 && <p className="subtle">Choose a different bed on the same ward.</p>}
      </fieldset>
      <div className="stack-sm">
        <Field label="Reason" error={missing && !reason.trim() ? "Say why the patient is moving." : fieldErrors(action.error).reason}>
          {(p) => <Textarea {...p} ref={reasonField} rows={2} maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />}
        </Field>
        <div className="quick-picks" role="group" aria-label="Suggestions">
          {TRANSFER_REASONS.map((r) => (
            <button key={r} type="button" aria-pressed={reason === r} onClick={() => setReason(r)}>
              {r}
            </button>
          ))}
        </div>
      </div>
    </Dialog>
  );
}

export function ExpectedDischargeDialog({ details, open, onClose, onReload, proposed }: Props & { /** The date to start from. */ proposed?: string | undefined }) {
  const toast = useToast();
  const a = details.admission;
  const today = hospitalToday();
  const [date, setDate] = useState(proposed ?? a.expectedDischargeDate);
  const [invalid, setInvalid] = useState<string | null>(null);
  const action = useAction({
    run: (body: { date: string; expectedVersion: number }) => api.expectedDischarge(a.id, body),
    invalidates: affected.clinical,
    onSuccess: (_r, body) => {
      toast(`Planned discharge set to ${formatDate(body.date)}.`);
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title="Change the planned discharge"
      description={`${details.patientName} · currently ${formatDate(a.expectedDischargeDate)}`}
      onSubmit={() => {
        if (!date) return setInvalid("Choose a date");
        if (date < today) return setInvalid("The date cannot be in the past");
        setInvalid(null);
        action.submit({ date, expectedVersion: a.version });
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Save date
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
      <Field label="Planned discharge date" hint="Used for bed planning; it does not discharge the patient." error={invalid ?? server.date}>
        {(p) => <Input {...p} type="date" min={today} max={addDays(today, 365)} value={date} onChange={(e) => setDate(e.target.value)} />}
      </Field>
    </Dialog>
  );
}

export function HandoverDialog({ details, open, onClose, onReload }: Props) {
  const toast = useToast();
  const a = details.admission;
  const doctors = useDoctors();
  const [doctorId, setDoctorId] = useState("");
  const action = useAction({
    run: (body: { doctorId: string; expectedVersion: number }) => api.attendingDoctor(a.id, body),
    invalidates: affected.clinical,
    onSuccess: () => {
      const name = doctors.data?.find((d) => d.id === doctorId)?.displayName ?? "the new doctor";
      toast(`${details.patientName} handed over to ${name}.`);
      onClose();
    },
  });
  const others = (doctors.data ?? []).filter((d) => d.id !== a.attendingDoctorId);
  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title="Hand over to another doctor"
      description={`${details.patientName} · attending: ${a.attendingDoctor}`}
      onSubmit={() => doctorId && action.submit({ doctorId, expectedVersion: a.version })}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy} disabled={!doctorId}>
            Hand over
          </Button>
        </>
      }
    >
      <ActionError
        error={action.error}
        onReload={() => {
          onReload();
          onClose();
        }}
      />
      <Field label="New attending doctor">
        {(p) => (
          <Select {...p} value={doctorId} onChange={(e) => setDoctorId(e.target.value)}>
            <option value="">Choose a doctor</option>
            {others.map((d) => (
              <option key={d.id} value={d.id}>
                {d.displayName}
              </option>
            ))}
          </Select>
        )}
      </Field>
    </Dialog>
  );
}

const PRIORITIES = [
  { value: "STAT", text: "Immediately. Due now." },
  { value: "URGENT", text: "Within hours." },
  { value: "ROUTINE", text: "In the normal course of the day." },
];

export function OrderProcedureDialog({ details, open, onClose }: Omit<Props, "onReload">) {
  const toast = useToast();
  const a = details.admission;
  const catalogue = useCatalogue();
  const [code, setCode] = useState("");
  const [priority, setPriority] = useState("ROUTINE");
  const [due, setDue] = useState(() => toLocalInput(new Date(Date.now() + 60 * 60 * 1000)));
  const [instructions, setInstructions] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const active = (catalogue.data ?? []).filter((t) => t.active);

  const action = useAction({
    run: (body: Parameters<typeof api.orderProcedure>[1], key) =>
      api.orderProcedure(a.id, body, key),
    invalidates: affected.procedures,
    onSuccess: (_r, body) => {
      const name = active.find((t) => t.code === body.code)?.name ?? body.code;
      toast(`${name} ordered for ${details.patientName}. It is on the ward's worklist.`);
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  const submit = () => {
    const e: Record<string, string> = {};
    if (!code) e.code = "Choose a procedure";
    if (priority !== "STAT" && !due) e.dueAt = "Choose when it is due";
    if (priority !== "STAT" && due && new Date(fromLocalInput(due)).getTime() < Date.now() - 5 * 60_000)
      e.dueAt = "The due time cannot be in the past";
    setErrors(e);
    if (Object.keys(e).length) return;
    action.submit({
      code,
      priority: priority as "STAT" | "URGENT" | "ROUTINE",
      ...(priority !== "STAT" && due ? { dueAt: fromLocalInput(due) } : {}),
      ...(instructions.trim() ? { instructions: instructions.trim() } : {}),
    });
  };

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title="Order a procedure"
      description={`${details.patientName} · ${a.currentWard}, bed ${a.currentBed}`}
      onSubmit={submit}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Place order
          </Button>
        </>
      }
    >
      <ActionError error={isProblem(action.error, "VALIDATION_FAILED") ? null : action.error} onRetry={submit} />
      <Field label="Procedure" error={errors.code ?? server.code}>
        {(p) => (
          <Select {...p} value={code} onChange={(e) => setCode(e.target.value)}>
            <option value="">Choose from the catalogue</option>
            {active.map((t) => (
              <option key={t.code} value={t.code}>
                {t.name} ({t.code})
              </option>
            ))}
          </Select>
        )}
      </Field>
      <fieldset>
        <legend>Priority</legend>
        <div className="choice-list">
          {PRIORITIES.map((p) => (
            <label key={p.value} className="choice">
              <input type="radio" name="priority" value={p.value} checked={priority === p.value} onChange={() => setPriority(p.value)} />
              <span className="choice-text">
                <span>
                  <PriorityBadge priority={p.value} />
                </span>
                <span className="muted">{p.text}</span>
              </span>
            </label>
          ))}
        </div>
      </fieldset>
      {priority !== "STAT" && (
        <Field label="Due" hint="Hospital time. Within the next 30 days." error={errors.dueAt ?? server.dueAt}>
          {(p) => <Input {...p} type="datetime-local" value={due} onChange={(e) => setDue(e.target.value)} />}
        </Field>
      )}
      <Field label="Instructions for the ward" optional error={server.instructions}>
        {(p) => <Textarea {...p} maxLength={2000} value={instructions} onChange={(e) => setInstructions(e.target.value)} />}
      </Field>
    </Dialog>
  );
}

export function CancelOrderDialog({
  order,
  patientName,
  open,
  onClose,
}: {
  order: ProcedureView;
  patientName: string;
  open: boolean;
  onClose: () => void;
}) {
  const toast = useToast();
  const [reason, setReason] = useState("");
  const action = useAction({
    run: (body: { expectedVersion: number; reason?: string }, key) => api.cancel(order.id, body, key),
    invalidates: affected.procedures,
    onSuccess: () => {
      toast(`${order.name} cancelled.`);
      onClose();
    },
  });
  const submit = () => action.submit({ expectedVersion: order.version, ...(reason.trim() ? { reason: reason.trim() } : {}) });
  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title={`Cancel ${order.name}`}
      description={`${patientName} · ordered by ${order.orderedBy}`}
      onSubmit={submit}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Keep the order
          </Button>
          <Button type="submit" variant="danger" busy={action.busy}>
            Cancel the order
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onRetry={submit} onReload={onClose} />
      <p className="muted">It leaves the worklist. The order stays in the patient's history as cancelled.</p>
      <Field label="Reason" optional>
        {(p) => <Textarea {...p} maxLength={4000} value={reason} onChange={(e) => setReason(e.target.value)} />}
      </Field>
    </Dialog>
  );
}

export function DischargeDialog({ details, open, onClose, onReload }: Props) {
  const toast = useToast();
  const navigate = useNavigate();
  const a = details.admission;
  const pending = details.procedures.filter((p) => p.status === "PENDING");
  const [disposition, setDisposition] = useState("");
  const [note, setNote] = useState("");
  const [cancelPending, setCancelPending] = useState(false);
  const [missing, setMissing] = useState(false);

  const action = useAction({
    run: (body: Parameters<typeof api.discharge>[1], key) =>
      api.discharge(a.id, body, key),
    invalidates: affected.clinical,
    onSuccess: () => {
      toast(`${details.patientName} discharged. Bed ${a.currentBed} on ${a.currentWard} is available again.`);
      onClose();
      void navigate(`/patients/${details.patientId}`, { replace: true });
    },
  });
  const blocked = pending.length > 0 && !cancelPending;
  const submit = () => {
    if (!disposition) return setMissing(true);
    if (blocked) return;
    action.submit({
      disposition: disposition as Parameters<typeof api.discharge>[1]["disposition"],
      ...(note.trim() ? { note: note.trim() } : {}),
      cancelPendingProcedures: cancelPending,
      expectedVersion: a.version,
    });
  };

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      wide
      title={`Discharge ${details.patientName}`}
      description={`${a.currentWard} · bed ${a.currentBed} · attending ${a.attendingDoctor}`}
      onSubmit={submit}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy} disabled={blocked}>
            Discharge
          </Button>
        </>
      }
    >
      <ActionError
        error={action.error}
        onRetry={submit}
        onReload={() => {
          onReload();
          onClose();
        }}
      />
      {pending.length > 0 && (
        <Alert tone="warn" title={`${pending.length} procedure${pending.length === 1 ? " is" : "s are"} still pending`}>
          <ul style={{ margin: "var(--space-1) 0", paddingLeft: "1.1rem" }}>
            {pending.map((p) => (
              <li key={p.id}>
                {p.name} <PriorityBadge priority={p.priority} />
              </li>
            ))}
          </ul>
          A patient cannot leave with open orders. Record them as done first, or cancel them with the discharge.
          <label className="check" style={{ marginTop: "var(--space-2)" }}>
            <input type="checkbox" checked={cancelPending} onChange={(e) => setCancelPending(e.target.checked)} />
            <span>Cancel the pending procedures as part of this discharge</span>
          </label>
        </Alert>
      )}
      <fieldset>
        <legend>Discharged to</legend>
        <div className="choice-list">
          {DISPOSITIONS.map((d) => (
            <label key={d.value} className="choice">
              <input
                type="radio"
                name="disposition"
                value={d.value}
                checked={disposition === d.value}
                onChange={() => {
                  setDisposition(d.value);
                  setMissing(false);
                }}
              />
              <span>{d.label}</span>
            </label>
          ))}
        </div>
        {missing && (
          <p className="form-error" role="alert">
            Choose where the patient is discharged to
          </p>
        )}
      </fieldset>
      <Field label="Discharge note" optional>
        {(p) => <Textarea {...p} maxLength={4000} value={note} onChange={(e) => setNote(e.target.value)} />}
      </Field>
      <p className="subtle">The bed becomes available as soon as the discharge is saved. This cannot be undone.</p>
    </Dialog>
  );
}
