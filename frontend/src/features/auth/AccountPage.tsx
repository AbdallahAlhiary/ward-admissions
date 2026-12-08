import { useState, type FormEvent } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { fieldErrors } from "../../api/errors";
import { api } from "../../api/generated";
import { useAction } from "../../api/useAction";
import { ROLE_LABEL } from "../../auth/permissions";
import { useMe, useSession } from "../../auth/session";
import { ActionError } from "../../ui/ActionError";
import { Alert, Button, Field, Input, PageHeader, Panel } from "../../ui/components";
import { useToast } from "../../ui/Toasts";

export function AccountPage() {
  const me = useMe();
  const { refresh } = useSession();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const toast = useToast();
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [confirm, setConfirm] = useState("");
  const [local, setLocal] = useState<Record<string, string>>({});

  const change = useAction({
    run: (body: { currentPassword: string; newPassword: string }) => api.changePassword(body),
    onSuccess: () => {
      toast("Password changed. Your other sessions have been signed out.");
      setCurrent("");
      setNext("");
      setConfirm("");
      void refresh().then(() => {
        if (params.get("required")) void navigate("/", { replace: true });
      });
    },
  });

  const server = fieldErrors(change.error);
  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const errors: Record<string, string> = {};
    if (!current) errors.currentPassword = "Enter your current password";
    if ([...next].length < 12) errors.newPassword = "Use at least 12 characters";
    if (next && next === current) errors.newPassword = "Choose a password different from the current one";
    if (confirm !== next) errors.confirm = "The two new passwords do not match";
    setLocal(errors);
    if (Object.keys(errors).length === 0) change.submit({ currentPassword: current, newPassword: next });
  };

  return (
    <div className="page" style={{ maxWidth: "40rem" }}>
      <PageHeader title="Your account" description={`${me.displayName} · ${me.username} · ${ROLE_LABEL[me.role]}`} />
      {me.mustChangePassword && (
        <Alert tone="warn" title="Choose a new password to continue">
          You signed in with a temporary password set by an administrator. Nothing else is available until you
          replace it.
        </Alert>
      )}
      {me.demoAccount && (
        <Alert tone="info" title="Shared demo account">
          This account belongs to the demo, so its password is managed by the deployment and cannot be changed
          here.
        </Alert>
      )}
      <Panel title="Change password" description="At least 12 characters. A short sentence is easier to remember than a jumble.">
        <form className="form" onSubmit={onSubmit} noValidate>
          <ActionError error={change.error} />
          <Field label="Current password" error={local.currentPassword ?? server.currentPassword}>
            {(p) => (
              <Input
                {...p}
                type="password"
                autoComplete="current-password"
                value={current}
                onChange={(e) => setCurrent(e.target.value)}
                disabled={me.demoAccount}
              />
            )}
          </Field>
          <Field
            label="New password"
            hint="12 to 64 characters. Spaces are allowed."
            error={local.newPassword ?? server.newPassword}
          >
            {(p) => (
              <Input
                {...p}
                type="password"
                autoComplete="new-password"
                value={next}
                onChange={(e) => setNext(e.target.value)}
                disabled={me.demoAccount}
              />
            )}
          </Field>
          <Field label="Repeat the new password" error={local.confirm}>
            {(p) => (
              <Input
                {...p}
                type="password"
                autoComplete="new-password"
                value={confirm}
                onChange={(e) => setConfirm(e.target.value)}
                disabled={me.demoAccount}
              />
            )}
          </Field>
          <div className="form-actions">
            <Button type="submit" variant="primary" busy={change.busy} disabled={me.demoAccount}>
              Change password
            </Button>
          </div>
        </form>
      </Panel>
    </div>
  );
}
