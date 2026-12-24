// For visitors to the public demo: a few things worth trying in the current role, and one click to see the same
// hospital as somebody else. Shown only in a demo deployment.
import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { describeError } from "../api/errors";
import { DEMO_PASSWORD, useDemo } from "../auth/demo";
import { ROLE_LABEL } from "../auth/permissions";
import { useMe, useSession, type Role } from "../auth/session";
import { Alert } from "../ui/components";
import { Dialog } from "../ui/Dialog";
import { IconChevronRight } from "../ui/icons";

const TRY: Record<Role, { to: string; title: string; text: string }[]> = {
  ADMIN: [
    { to: "/", title: "Run out of beds", text: "Move the slider on the week ahead until the hospital is full." },
    { to: "/", title: "Read any day", text: "Point at the patients chart, or focus it and use the arrow keys." },
    { to: "/beds", title: "Look for a patient's name", text: "You won't find one. Administrators see beds and figures only." },
    { to: "/admin/audit", title: "Check who did what", text: "Every sign-in, change and refused attempt is on record." },
  ],
  DOCTOR: [
    { to: "/beds", title: "Move a patient", text: "Drag an occupied bed onto a free one, or use its Move button." },
    { to: "/beds?view=timeline", title: "Change a discharge date", text: "On the timeline, drag the end of a stay to another day." },
    { to: "/admit", title: "Admit somebody", text: "Three registered patients are always waiting for a bed." },
    { to: "/", title: "Order a procedure", text: "Open a patient and place an order. It lands on the nurse's worklist." },
  ],
  NURSE: [
    { to: "/worklist", title: "Clear something overdue", text: "Pick it on the time line or in the list, then record it as done." },
    { to: "/beds", title: "Take a bed out of service", text: "Give a reason. Doctors stop being offered it at once." },
    { to: "/beds?view=timeline", title: "See the week by bed", text: "Who is where, until when, and which beds open up." },
    { to: "/patients", title: "Open somebody else's patient", text: "Search for a surgical patient and see what you are allowed to read." },
  ],
};

export function DemoGuide({ onClose }: { onClose: () => void }) {
  const me = useMe();
  const demo = useDemo();
  const { signIn } = useSession();
  const navigate = useNavigate();
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const others = (demo.data?.accounts ?? []).filter((a) => a.role !== me.role);

  const become = async (username: string) => {
    if (!DEMO_PASSWORD) return;
    setBusy(username);
    setError(null);
    try {
      await signIn({ username, password: DEMO_PASSWORD });
      void navigate("/", { replace: true });
      onClose();
    } catch (e) {
      setError(e);
      setBusy(null);
    }
  };

  return (
    <Dialog
      open
      onClose={onClose}
      busy={busy !== null}
      variant="drawer"
      title={`Things to try as ${me.role === "ADMIN" ? "an administrator" : `a ${ROLE_LABEL[me.role].toLowerCase()}`}`}
      description="Change whatever you like. The data is invented and resets every few hours."
    >
      <ul className="guide-list">
        {TRY[me.role].map((t) => (
          <li key={t.title}>
            <Link to={t.to} onClick={onClose}>
              <span>
                <strong>{t.title}</strong>
                <span>{t.text}</span>
              </span>
              <IconChevronRight />
            </Link>
          </li>
        ))}
      </ul>
      {DEMO_PASSWORD && others.length > 0 && (
        <section className="stack-sm" aria-labelledby="see-as">
          <h3 id="see-as">See the same hospital as</h3>
          {error !== null && (
            <Alert tone="danger" title={describeError(error).title}>
              {describeError(error).detail}
            </Alert>
          )}
          <div className="role-switch">
            {others.map((a) => (
              <button key={a.username} type="button" data-role={a.role} disabled={busy !== null} onClick={() => void become(a.username)}>
                <strong>{ROLE_LABEL[a.role]}</strong>
                <span>{a.description}</span>
                {busy === a.username && <span className="spinner" aria-hidden="true" />}
              </button>
            ))}
          </div>
        </section>
      )}
    </Dialog>
  );
}
