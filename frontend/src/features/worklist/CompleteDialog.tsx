import { useState } from "react";
import { api } from "../../api/generated";
import { affected } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { formatDateTime } from "../../lib/format";
import { ActionError } from "../../ui/ActionError";
import { Button, Field, Textarea } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { useToast } from "../../ui/Toasts";
import { PriorityBadge } from "../shared";

export interface CompletableOrder {
  orderId: string;
  version: number;
  procedure: string;
  priority: string;
  dueAt: string;
  patientName: string;
  instructions: string | null;
}

/** Record a procedure as done, with an optional outcome note. */
export function CompleteDialog({ item, open, onClose }: { item: CompletableOrder; open: boolean; onClose: () => void }) {
  const toast = useToast();
  const [note, setNote] = useState("");
  const action = useAction({
    run: (body: { expectedVersion: number; outcomeNote?: string }, key) => api.complete(item.orderId, body, key),
    invalidates: affected.procedures,
    onSuccess: () => {
      toast(`${item.procedure} for ${item.patientName} recorded as done.`);
      onClose();
    },
  });
  const submit = () =>
    action.submit({ expectedVersion: item.version, ...(note.trim() ? { outcomeNote: note.trim() } : {}) });

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title={`Record ${item.procedure} as done`}
      description={`${item.patientName} · due ${formatDateTime(item.dueAt)}`}
      onSubmit={submit}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Record as done
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onRetry={submit} onReload={onClose} />
      <div className="row">
        <PriorityBadge priority={item.priority} />
        {item.instructions && <span className="muted">Instructions: {item.instructions}</span>}
      </div>
      <Field label="Outcome note" optional hint="For example: Sample sent to lab at 14:10">
        {(p) => <Textarea {...p} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />}
      </Field>
    </Dialog>
  );
}
