// Staff accounts: create (with a temporary password the person must replace at first sign-in), assign doctors and
// nurses to wards, reset a forgotten password, deactivate. Roles are chosen here by an administrator only; nobody
// can choose or change their own.
import { useState } from "react";
import { api, type StaffResponse, type WardResponse } from "../../api/generated";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected, useStaff, useWards } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { ROLE_LABEL } from "../../auth/permissions";
import { useMe, type Role } from "../../auth/session";
import { ActionError } from "../../ui/ActionError";
import { Alert, Badge, Button, Field, Input, PageHeader, Panel, Segmented, Select } from "../../ui/components";
import { Dialog } from "../../ui/Dialog";
import { IconKey, IconPlus, IconX } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { useToast } from "../../ui/Toasts";

type Open =
  | { kind: "create" }
  | { kind: "assign" | "reset" | "deactivate"; staff: StaffResponse }
  | { kind: "unassign"; staff: StaffResponse; ward: WardResponse }
  | null;

export function StaffPage() {
  const me = useMe();
  const [role, setRole] = useState<"all" | Role>("all");
  const [showInactive, setShowInactive] = useState(false);
  const staff = useStaff(role === "all" ? undefined : role, showInactive ? undefined : true);
  const wards = useWards();
  const [open, setOpen] = useState<Open>(null);
  const close = () => setOpen(null);
  const wardName = (id: string) => wards.data?.find((w) => w.id === id);

  return (
    <div className="page">
      <PageHeader
        title="Staff"
        description="Accounts, roles and ward assignments. Doctors and nurses see patients on the wards they are assigned to."
        actions={
          <Button variant="primary" icon={<IconPlus size={16} />} onClick={() => setOpen({ kind: "create" })}>
            New account
          </Button>
        }
      />
      <div className="toolbar">
        <Segmented
          label="Role"
          value={role}
          onChange={setRole}
          options={[
            { value: "all", label: "Everyone" },
            { value: "DOCTOR", label: "Doctors" },
            { value: "NURSE", label: "Nurses" },
            { value: "ADMIN", label: "Administrators" },
          ]}
        />
        <label className="check">
          <input type="checkbox" checked={showInactive} onChange={(e) => setShowInactive(e.target.checked)} />
          <span>Show deactivated accounts</span>
        </label>
      </div>
      <Panel flush>
        <QueryState query={staff} loadingLabel="Loading staff">
          {(list) => (
            <div className="table-wrap">
              <table className="table stacked">
                <thead>
                  <tr>
                    <th scope="col">Name</th>
                    <th scope="col">Role</th>
                    <th scope="col">Wards</th>
                    <th scope="col">Status</th>
                    <th scope="col">
                      <span className="visually-hidden">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {[...list]
                    .sort((a, b) => Number(b.active) - Number(a.active) || a.displayName.localeCompare(b.displayName))
                    .map((s) => (
                      <tr key={s.id}>
                        <td data-label="Name">
                          <span className="primary-cell">{s.displayName}</span>
                          <div className="subtle mono">{s.username}</div>
                        </td>
                        <td data-label="Role">{ROLE_LABEL[s.role as Role] ?? s.role}</td>
                        <td data-label="Wards">
                          {s.role === "ADMIN" ? (
                            <span className="empty-cell">Not ward-based</span>
                          ) : (
                            <ul className="inline-list">
                              {s.wards.map((id) => {
                                const w = wardName(id);
                                return (
                                  <li key={id}>
                                    <span className="badge" data-tone="accent">
                                      {w?.code ?? "?"}
                                      {s.active && w && (
                                        <button
                                          type="button"
                                          className="btn btn-ghost"
                                          style={{ minHeight: 0, padding: 0, width: 16, height: 16 }}
                                          aria-label={`Remove ${s.displayName} from ${w.name}`}
                                          onClick={() => setOpen({ kind: "unassign", staff: s, ward: w })}
                                        >
                                          <IconX size={12} />
                                        </button>
                                      )}
                                    </span>
                                  </li>
                                );
                              })}
                              {s.wards.length === 0 && <li className="empty-cell">None</li>}
                            </ul>
                          )}
                        </td>
                        <td data-label="Status">{s.active ? <Badge tone="ok">Active</Badge> : <Badge>Deactivated</Badge>}</td>
                        <td className="actions">
                          {s.active && (
                            <div className="row" style={{ justifyContent: "flex-end" }}>
                              {s.role !== "ADMIN" && (
                                <Button size="sm" onClick={() => setOpen({ kind: "assign", staff: s })} aria-label={`Assign ${s.displayName} to a ward`}>
                                  Assign ward
                                </Button>
                              )}
                              {s.id !== me.id && (
                                <>
                                  <Button size="sm" variant="ghost" icon={<IconKey size={14} />} onClick={() => setOpen({ kind: "reset", staff: s })} aria-label={`Reset the password of ${s.displayName}`}>
                                    Reset password
                                  </Button>
                                  <Button size="sm" variant="ghost" onClick={() => setOpen({ kind: "deactivate", staff: s })} aria-label={`Deactivate ${s.displayName}`}>
                                    Deactivate
                                  </Button>
                                </>
                              )}
                            </div>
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

      {open?.kind === "create" && <CreateStaffDialog onClose={close} />}
      {open?.kind === "assign" && <AssignDialog staff={open.staff} wards={wards.data ?? []} onClose={close} />}
      {open?.kind === "unassign" && <UnassignDialog staff={open.staff} ward={open.ward} onClose={close} />}
      {open?.kind === "reset" && <ResetPasswordDialog staff={open.staff} onClose={close} />}
      {open?.kind === "deactivate" && <DeactivateDialog staff={open.staff} onClose={close} />}
    </div>
  );
}

/** A random temporary password: four words' worth of letters and digits, 20 characters, from the browser's CSPRNG. */
export function generateTemporaryPassword(): string {
  const alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
  const bytes = crypto.getRandomValues(new Uint8Array(20));
  const chars = [...bytes].map((b) => alphabet[b % alphabet.length]);
  return [0, 5, 10, 15].map((i) => chars.slice(i, i + 5).join("")).join("-");
}

function TemporaryPasswordField({ value, onChange, error }: { value: string; onChange: (v: string) => void; error?: string | undefined }) {
  return (
    <Field label="Temporary password" hint="Give it to the person privately. They must replace it when they first sign in." error={error}>
      {(p) => (
        <div className="row" style={{ flexWrap: "nowrap" }}>
          <Input {...p} className="input mono" autoComplete="off" spellCheck={false} value={value} onChange={(e) => onChange(e.target.value)} />
          <Button onClick={() => onChange(generateTemporaryPassword())}>Generate</Button>
        </div>
      )}
    </Field>
  );
}

function CreateStaffDialog({ onClose }: { onClose: () => void }) {
  const toast = useToast();
  const [form, setForm] = useState({ username: "", displayName: "", role: "", initialPassword: generateTemporaryPassword() });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const action = useAction({
    run: (body: typeof form) => api.create({ ...body, role: body.role as Role }),
    invalidates: affected.staff,
    onSuccess: (_r, body) => {
      toast(`Account ${body.username} created. ${body.role === "ADMIN" ? "" : "Assign a ward so they can see patients."}`);
      onClose();
    },
  });
  const server = fieldErrors(action.error);
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title="New staff account"
      onSubmit={() => {
        const e: Record<string, string> = {};
        if (!/^[a-z][a-z0-9._-]{2,63}$/.test(form.username)) e.username = "3 to 64 lowercase letters, digits, dots, hyphens or underscores, starting with a letter";
        if (!form.displayName.trim()) e.displayName = "Enter the name shown to colleagues";
        if (!form.role) e.role = "Choose a role";
        if ([...form.initialPassword].length < 12) e.initialPassword = "At least 12 characters";
        setErrors(e);
        if (!Object.keys(e).length) action.submit({ ...form, displayName: form.displayName.trim() });
      }}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Create account
          </Button>
        </>
      }
    >
      <ActionError error={isProblem(action.error, "VALIDATION_FAILED") ? null : action.error} />
      <Field label="Display name" hint="As colleagues will see it, for example Dr Lina Haddad" error={errors.displayName ?? server.displayName}>
        {(p) => <Input {...p} maxLength={200} value={form.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} />}
      </Field>
      <Field label="Username" error={errors.username ?? server.username}>
        {(p) => <Input {...p} maxLength={64} autoCapitalize="none" spellCheck={false} value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value.toLowerCase() })} />}
      </Field>
      <Field label="Role" error={errors.role ?? server.role}>
        {(p) => (
          <Select {...p} value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
            <option value="">Choose</option>
            <option value="DOCTOR">Doctor</option>
            <option value="NURSE">Nurse</option>
            <option value="ADMIN">Administrator</option>
          </Select>
        )}
      </Field>
      <TemporaryPasswordField value={form.initialPassword} onChange={(v) => setForm({ ...form, initialPassword: v })} error={errors.initialPassword ?? server.initialPassword} />
    </Dialog>
  );
}

function AssignDialog({ staff, wards, onClose }: { staff: StaffResponse; wards: WardResponse[]; onClose: () => void }) {
  const toast = useToast();
  const available = wards.filter((w) => !staff.wards.includes(w.id));
  const [wardId, setWardId] = useState(available[0]?.id ?? "");
  const action = useAction({
    run: (body: { wardId: string; expectedVersion: number }) => api.assign(staff.id, body),
    invalidates: affected.staff,
    onSuccess: () => {
      toast(`${staff.displayName} assigned to ${wards.find((w) => w.id === wardId)?.name}.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Assign ${staff.displayName} to a ward`}
      onSubmit={() => wardId && action.submit({ wardId, expectedVersion: staff.version })}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy} disabled={!wardId}>
            Assign
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onReload={onClose} />
      {available.length === 0 ? (
        <Alert tone="info">Already assigned to every ward.</Alert>
      ) : (
        <Field label="Ward" hint="They will see the patients and worklist of this ward from their next request.">
          {(p) => (
            <Select {...p} value={wardId} onChange={(e) => setWardId(e.target.value)}>
              {available.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name}
                </option>
              ))}
            </Select>
          )}
        </Field>
      )}
    </Dialog>
  );
}

function UnassignDialog({ staff, ward, onClose }: { staff: StaffResponse; ward: WardResponse; onClose: () => void }) {
  const toast = useToast();
  const action = useAction({
    run: () => api.unassign(staff.id, ward.id, { expectedVersion: staff.version }),
    invalidates: affected.staff,
    onSuccess: () => {
      toast(`${staff.displayName} removed from ${ward.name}.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Remove ${staff.displayName} from ${ward.name}?`}
      description="They lose access to this ward's patients at once. Patients they attend stay theirs."
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Keep
          </Button>
          <Button variant="danger" busy={action.busy} onClick={() => action.submit(undefined)}>
            Remove from ward
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onReload={onClose} />
    </Dialog>
  );
}

function ResetPasswordDialog({ staff, onClose }: { staff: StaffResponse; onClose: () => void }) {
  const toast = useToast();
  const [password, setPassword] = useState(generateTemporaryPassword);
  const action = useAction({
    run: (body: { temporaryPassword: string }) => api.resetPassword(staff.id, body),
    onSuccess: () => {
      toast(`Temporary password set for ${staff.displayName}. Their sessions have been ended.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Reset the password of ${staff.displayName}`}
      description="Ends all their sessions. They choose a new password at their next sign-in."
      onSubmit={() => action.submit({ temporaryPassword: password })}
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" busy={action.busy}>
            Set temporary password
          </Button>
        </>
      }
    >
      <ActionError error={isProblem(action.error, "VALIDATION_FAILED") ? null : action.error} />
      <TemporaryPasswordField value={password} onChange={setPassword} error={fieldErrors(action.error).temporaryPassword} />
    </Dialog>
  );
}

function DeactivateDialog({ staff, onClose }: { staff: StaffResponse; onClose: () => void }) {
  const toast = useToast();
  const action = useAction({
    run: () => api.deactivate(staff.id, { expectedVersion: staff.version }),
    invalidates: affected.staff,
    onSuccess: () => {
      toast(`${staff.displayName} deactivated and signed out everywhere.`);
      onClose();
    },
  });
  return (
    <Dialog
      open
      onClose={onClose}
      busy={action.busy}
      title={`Deactivate ${staff.displayName}?`}
      description="They are signed out at once and cannot sign in again. Their past actions stay in the records."
      footer={
        <>
          <Button onClick={onClose} disabled={action.busy}>
            Cancel
          </Button>
          <Button variant="danger" busy={action.busy} onClick={() => action.submit(undefined)}>
            Deactivate
          </Button>
        </>
      }
    >
      <ActionError error={action.error} onReload={onClose}>
        {isProblem(action.error, "STAFF_HAS_ACTIVE_PATIENTS") && " Hand their patients over to another doctor first."}
      </ActionError>
    </Dialog>
  );
}
