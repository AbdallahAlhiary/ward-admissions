import { useState } from "react";
import { api, type ProcedureTypeResponse } from "../../api/generated";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected, useCatalogue } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { ActionError } from "../../ui/ActionError";
import { Badge, Button, Field, Input, PageHeader, Panel } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconPlus } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { useToast } from "../../ui/Toasts";

export function CataloguePage() {
  const catalogue = useCatalogue();
  const [creating, setCreating] = useState(false);
  const [retiring, setRetiring] = useState<ProcedureTypeResponse | null>(null);
  return (
    <div className="page">
      <PageHeader
        title="Procedure catalogue"
        description="What doctors can order. Retiring a procedure stops new orders; existing orders and history are kept."
        actions={
          <Button variant="primary" icon={<IconPlus size={16} />} onClick={() => setCreating(true)}>
            New procedure
          </Button>
        }
      />
      <Panel flush>
        <QueryState query={catalogue} loadingLabel="Loading the catalogue">
          {(types) => (
            <div className="table-wrap">
              <table className="table stacked">
                <thead>
                  <tr>
                    <th scope="col">Procedure</th>
                    <th scope="col">Code</th>
                    <th scope="col">Status</th>
                    <th scope="col">
                      <span className="visually-hidden">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {[...types]
                    .sort((a, b) => Number(b.active) - Number(a.active) || a.name.localeCompare(b.name))
                    .map((t) => (
                      <tr key={t.code}>
                        <td data-label="Procedure" className="primary-cell">
                          {t.name}
                        </td>
                        <td data-label="Code" className="mono">
                          {t.code}
                        </td>
                        <td data-label="Status">{t.active ? <Badge tone="ok">Orderable</Badge> : <Badge>Retired</Badge>}</td>
                        <td className="actions">
                          {t.active && (
                            <Button size="sm" variant="ghost" onClick={() => setRetiring(t)} aria-label={`Retire ${t.name}`}>
                              Retire
                            </Button>
                          )}
                        </td>
                      </tr>
                    ))}
                </tbody>
              </table>
            </div>
          )}
        </QueryState>
      </Panel>
      {creating && <DefineDialog onClose={() => setCreating(false)} />}
      {retiring && <RetireDialog type={retiring} onClose={() => setRetiring(null)} />}
    </div>
  );
}

function DefineDialog({ onClose }: { onClose: () => void }) {
  const toast = useToast();
  const [code, setCode] = useState("");
  const [name, setName] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const action = useAction({
    run: (body: { code: string; name: string }) => api.define(body),
    invalidates: affected.catalogue,
    onSuccess: (_r, body) => {
      toast(`${body.name} added to the catalogue.`);
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title="New procedure"
      onSubmit={() => {
        const e: Record<string, string> = {};
        if (!/^[A-Z0-9-]{2,24}$/.test(code)) e.code = "2 to 24 capital letters, digits or hyphens";
        if (!name.trim()) e.name = "Enter the procedure's name";
        setErrors(e);
        if (!Object.keys(e).length) action.submit({ code, name: name.trim() });
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Add to catalogue
          </Button>
        </>
      }
    >
      <ActionError error={isProblem(action.error, "VALIDATION_FAILED") ? null : action.error} />
      <Field label="Code" hint="Permanent. For example XRAY-ABDO" error={errors.code ?? server.code}>
        {(p) => <Input {...p} maxLength={24} value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} />}
      </Field>
      <Field label="Name" error={errors.name ?? server.name}>
        {(p) => <Input {...p} maxLength={200} value={name} onChange={(e) => setName(e.target.value)} placeholder="Abdominal X-ray" />}
      </Field>
    </Dialog>
  );
}

function RetireDialog({ type, onClose }: { type: ProcedureTypeResponse; onClose: () => void }) {
  const toast = useToast();
  const action = useAction({
    run: () => api.retire(type.code),
    invalidates: affected.catalogue,
    onSuccess: () => {
      toast(`${type.name} retired. It can no longer be ordered.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Retire ${type.name}?`}
      description="Doctors can no longer order it. Pending orders stay on the worklist; past orders stay in the records."
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Keep
          </Button>
          <Button variant="danger" busy={action.busy} onClick={() => action.submit(undefined)}>
            Retire
          </Button>
        </>
      }
    >
      <ActionError error={action.error} />
    </Dialog>
  );
}
