import { useState, type FormEvent, type ReactNode } from "react";
import { Navigate, useNavigate, useSearchParams } from "react-router";
import { describeError } from "../../api/errors";
import { ApiError } from "../../api/http";
import { DEMO_PASSWORD, useDemo } from "../../auth/demo";
import { ROLE_LABEL } from "../../auth/permissions";
import { useSession, type Role } from "../../auth/session";
import { Alert, Button, Field, Input } from "../../ui/components";
import { WardScene } from "../../showcase/WardScene";
import { Wordmark } from "../../ui/Brand";
import { IconArrowRight, IconBuilding, IconClipboard, IconUser } from "../../ui/icons";

const ROLE_ICON: Record<Role, ReactNode> = { ADMIN: <IconBuilding />, DOCTOR: <IconUser />, NURSE: <IconClipboard /> };

const REASONS: Record<string, string> = {
  expired: "Your session has ended. Sign in again to continue.",
  "signed-out": "You have been signed out.",
};

export function SignInPage() {
  const { me, signIn } = useSession();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState<string | null>(null);

  const demo = useDemo();

  const next = safeNext(params.get("next"));
  if (me) return <Navigate to={me.mustChangePassword ? "/account?required=1" : next} replace />;

  const submit = async (user: string, pass: string, which: string) => {
    setBusy(which);
    setError(null);
    try {
      const signedIn = await signIn({ username: user.trim(), password: pass });
      void navigate(signedIn.mustChangePassword ? "/account?required=1" : next, { replace: true });
    } catch (e) {
      setError(e);
      setBusy(null);
    }
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!username.trim() || !password) {
      setError(new Error("missing"));
      return;
    }
    void submit(username, password, "form");
  };

  const reason = params.get("reason");
  const missing = error instanceof Error && error.message === "missing";
  const view = error && !missing ? describeError(error) : null;

  return (
    <div className="signin">
      <aside className="signin-intro" aria-label="About Ward Admissions">
        <Wordmark />
        <div className="signin-pitch">
          <h2>Every bed, every patient, every task due.</h2>
          <p className="lede">Admissions, transfers, procedures and discharges for a small hospital.</p>
        </div>
        <WardScene />
        <p className="fine">
          A portfolio project. Every patient, staff member and record is invented, and the system has not been assessed
          for clinical use.
        </p>
      </aside>

      <main className="signin-form">
        <div>
          <div className="stack-sm">
            <h1 id="signin-title">Sign in</h1>
            <p className="muted">{DEMO_PASSWORD ? "Pick a role to look around, or use a staff account." : "Use your staff account."}</p>
          </div>

          {reason && REASONS[reason] && <Alert tone="info">{REASONS[reason]}</Alert>}
          {view && (
            <Alert tone="danger" title={view.title}>
              {error instanceof ApiError && error.code === "AUTHENTICATION_FAILED"
                ? "Check both and try again. Repeated failures lock sign-in for a while."
                : view.detail}
            </Alert>
          )}

          {(DEMO_PASSWORD ? demo.data !== null && !demo.isError : demo.data?.demo) && (
            <div className="demo-section" role="group" aria-labelledby="demo-title">
              <div className="stack-sm">
                <h2 id="demo-title">Open the demo as</h2>
                {!DEMO_PASSWORD && <p className="subtle">Shared demo accounts. The password is in the project README.</p>}
              </div>
              <div className="demo-accounts">
                {/* A demo build knows the accounts are coming, so their places are kept and the page does not jump. */}
                {!demo.data && [0, 1, 2].map((i) => <div key={i} className="demo-account skeleton" aria-hidden="true" />)}
                {demo.data?.accounts.map((account) => {
                  const body = (
                    <>
                      <span className="role-initial" aria-hidden="true">
                        {ROLE_ICON[account.role]}
                      </span>
                      <span className="who">
                        <strong>
                          {ROLE_LABEL[account.role]}
                          {!DEMO_PASSWORD && (
                            <>
                              : <span className="mono">{account.username}</span>
                            </>
                          )}
                        </strong>
                        <span>{account.description}</span>
                      </span>
                    </>
                  );
                  return DEMO_PASSWORD ? (
                    <button
                      key={account.username}
                      type="button"
                      className="demo-account"
                      data-role={account.role}
                      disabled={busy !== null}
                      onClick={() => void submit(account.username, DEMO_PASSWORD ?? "", account.username)}
                    >
                      {body}
                      <span className="go">{busy === account.username ? <span className="spinner" /> : <IconArrowRight />}</span>
                    </button>
                  ) : (
                    <div key={account.username} className="demo-account" data-role={account.role}>
                      {body}
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          <form className="form" onSubmit={onSubmit} noValidate>
            <Field label="Username" error={missing && !username.trim() ? "Enter your username" : undefined}>
              {(p) => (
                <Input
                  {...p}
                  name="username"
                  autoComplete="username"
                  autoCapitalize="none"
                  spellCheck={false}
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                />
              )}
            </Field>
            <Field label="Password" error={missing && !password ? "Enter your password" : undefined}>
              {(p) => (
                <Input
                  {...p}
                  name="password"
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              )}
            </Field>
            <Button type="submit" variant="primary" busy={busy === "form"} disabled={busy !== null}>
              Sign in
            </Button>
          </form>
        </div>
      </main>
    </div>
  );
}

/** Only paths inside this app: never an absolute URL from the query string. */
function safeNext(next: string | null): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/sign-in")) return "/";
  return next;
}
