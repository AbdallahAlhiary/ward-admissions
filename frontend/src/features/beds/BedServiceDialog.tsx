import { useState } from "react";
import { api, type BedResponse, type WardResponse } from "../../api/generated";
import { affected } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { ActionError } from "../../ui/ActionError";
import { Button, Field, Textarea } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { useToast } from "../../ui/Toasts";

/** Take a free bed out of service (with a reason), or bring it back. */
export function BedServiceDialog({
  bed,
  ward,
  open,
  onClose,
}: {
  bed: BedResponse;
  ward: Pick<WardResponse, "name">;
  open: boolean;
  onClose: () => void;
}) {
  const toast = useToast();
  const [reason, setReason] = useState("");
  const [missing, setMissing] = useState(false);
  const takingOut = bed.status === "IN_SERVICE";

  const action = useAction({
    run: () =>
      takingOut
        ? api.outOfService(bed.id, { expectedVersion: bed.version, reason: reason.trim() })
        : api.returnToService(bed.id, { expectedVersion: bed.version }),
    invalidates: affected.beds,
    onSuccess: () => {
      toast(takingOut ? `Bed ${bed.label} is now out of service.` : `Bed ${bed.label} is back in service.`);
      onClose();
    },
  });

  return (
    <Dialog
      open={open}
      onClose={onClose}
      busy={action.busy}
      title={takingOut ? `Take bed ${bed.label} out of service` : `Return bed ${bed.label} to service`}
      description={`${ward.name}, ${bed.room}`}
      onSubmit={() => {
        if (takingOut && !reason.trim()) {
          setMissing(true);
          return;
        }
        action.submit(undefined);
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            {takingOut ? "Take out of service" : "Return to service"}
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onRetry={() => action.submit(undefined)} onReload={onClose} />
      {takingOut ? (
        <>
          <p className="muted">The bed will not be offered for admissions or transfers until it is returned.</p>
          <Field label="Reason" hint="Shown on the bed board, for example: Mattress replacement" error={missing ? "Give a reason" : undefined}>
            {(p) => (
              <Textarea
                {...p}
                maxLength={200}
                value={reason}
                onChange={(e) => {
                  setReason(e.target.value);
                  setMissing(false);
                }}
              />
            )}
          </Field>
        </>
      ) : (
        <p className="muted">
          Currently out of service{bed.outOfServiceReason ? `: ${bed.outOfServiceReason}` : ""}. Once returned it can
          be used for admissions straight away.
        </p>
      )}
    </Dialog>
  );
}
