import { useQuery } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Navigate, useNavigate, useSearchParams } from "react-router";
import { describeError } from "../../api/errors";
import { ApiError, request } from "../../api/http";
import { keys } from "../../api/queries";
import { ROLE_LABEL } from "../../auth/permissions";
import { useSession, type Role } from "../../auth/session";
import { Alert, Button, Field, Input } from "../../ui/components";
import { IconArrowRight, IconBed } from "../../ui/icons";

interface DemoInfo {
  demo: boolean;
  accounts: { username: string; role: Role; description: string }[];
  lastReset: string | null;
}

/**
 * The shared demo password is public by design (it is printed in the README), so a demo build can carry it to
 * offer one-click sign-in. A normal build leaves VITE_DEMO_PASSWORD unset and shows only the form.
 */
const DEMO_PASSWORD: string | undefined = import.meta.env.VITE_DEMO_PASSWORD || undefined;

const REASONS: Record<string, string> = {
  expired: "Your session ended after a period of inactivity. Sign in again to continue.",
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

  const demo = useQuery({
    queryKey: keys.demo,
    queryFn: async ({ signal }) => {
      try {
        return await request<DemoInfo>({ method: "GET", path: "/api/v1/demo" }, { signal });
      } catch (e) {
        if (e instanceof ApiError && e.status === 404) return null; // not a demo deployment
        throw e;
      }
    },
    staleTime: 60_000,
    retry: false,
  });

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
      <section className="signin-intro">
        <div className="stack">
          <div className="row" style={{ fontWeight: 700, fontSize: "var(--text-md)" }}>
            <span className="brand-mark" aria-hidden="true">
              <IconBed size={16} />
            </span>
            Ward Admissions
          </div>
          <p className="lede">
            Admissions, bed management and ward procedures for a small hospital: one shared picture of who is in
            which bed, what they are waiting for, and what each member of staff may see.
          </p>
          <ul>
            <li>Administrators run wards, beds, staff and the procedure catalogue, and see statistics only.</li>
            <li>Doctors admit, transfer, order procedures and discharge their patients.</li>
            <li>Nurses work from a prioritised list of due procedures on their ward.</li>
          </ul>
        </div>
        <p className="subtle">
          A portfolio project. Every patient, member of staff and record here is invented, and the system has not
          been assessed for clinical use.
        </p>
      </section>

      <section className="signin-form" aria-labelledby="signin-title">
        <div>
          <div className="stack-sm">
            <h1 id="signin-title">Sign in</h1>
            <p className="muted">Use your staff account.</p>
          </div>

          {reason && REASONS[reason] && <Alert tone="info">{REASONS[reason]}</Alert>}
          {view && (
            <Alert tone="danger" title={view.title}>
              {error instanceof ApiError && error.code === "AUTHENTICATION_FAILED"
                ? "Check both and try again. Repeated failures lock sign-in for a while."
                : view.detail}
            </Alert>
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

          {demo.data?.demo && (
            <section className="stack-sm" aria-labelledby="demo-title">
              <h2 id="demo-title" style={{ fontSize: "var(--text-base)" }}>
                Explore the demo
              </h2>
              <p className="subtle">
                {DEMO_PASSWORD
                  ? "Sign in as one of the shared demo accounts. The demo is reset to its starting state every few hours."
                  : "Shared demo accounts. The password is in the project README."}
              </p>
              <div className="demo-accounts">
                {demo.data.accounts.map((account) =>
                  DEMO_PASSWORD ? (
                    <button
                      key={account.username}
                      type="button"
                      className="demo-account"
                      disabled={busy !== null}
                      onClick={() => void submit(account.username, DEMO_PASSWORD, account.username)}
                    >
                      <span className="who">
                        <strong>{ROLE_LABEL[account.role]}</strong>
                        <span>{account.description}</span>
                      </span>
                      <span style={{ marginLeft: "auto" }}>
                        {busy === account.username ? <span className="spinner" /> : <IconArrowRight />}
                      </span>
                    </button>
                  ) : (
                    <div key={account.username} className="demo-account">
                      <span className="who">
                        <strong>
                          {ROLE_LABEL[account.role]}: <span className="mono">{account.username}</span>
                        </strong>
                        <span>{account.description}</span>
                      </span>
                    </div>
                  ),
                )}
              </div>
            </section>
          )}
        </div>
      </section>
    </div>
  );
}

/** Only paths inside this app: never an absolute URL from the query string. */
function safeNext(next: string | null): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/sign-in")) return "/";
  return next;
}
