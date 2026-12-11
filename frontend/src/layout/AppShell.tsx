// The frame around every signed-in page: a dark masthead that holds the navigation, the hospital clock and the
// account menu, so the page below gets the full width (the bed board needs it). On narrow screens the navigation
// folds into a menu sheet under the masthead.
import { useEffect, useRef, useState } from "react";
import { NavLink, Outlet, useLocation } from "react-router";
import { useWorklist } from "../api/queries";
import { ROLE_LABEL } from "../auth/permissions";
import { useMe, useSession, type Me } from "../auth/session";
import { ConnectionBanner } from "../connection/ConnectionBanner";
import { HOSPITAL_TIME_ZONE, initials } from "../lib/format";
import { Wordmark } from "../ui/Brand";
import { IconButton } from "../ui/components";
import { IconKey, IconLogout, IconMenu, IconMoon, IconSun, IconX } from "../ui/icons";
import { useTheme } from "./theme";

interface NavItem {
  to: string;
  label: string;
  end?: boolean;
  count?: number;
}

function navFor(me: Me, overdue: number): { title: string; items: NavItem[] }[] {
  if (me.role === "ADMIN") {
    return [
      {
        title: "Operations",
        items: [
          { to: "/", label: "Overview", end: true },
          { to: "/beds", label: "Bed board" },
          { to: "/reports", label: "Reports" },
        ],
      },
      {
        title: "Administration",
        items: [
          { to: "/admin/wards", label: "Wards and beds" },
          { to: "/admin/staff", label: "Staff" },
          { to: "/admin/procedures", label: "Procedures" },
          { to: "/admin/audit", label: "Audit trail" },
        ],
      },
    ];
  }
  const worklist: NavItem = { to: "/worklist", label: "Worklist", ...(overdue > 0 ? { count: overdue } : {}) };
  if (me.role === "DOCTOR") {
    return [
      {
        title: "Clinical",
        items: [
          { to: "/", label: "My patients", end: true },
          { to: "/beds", label: "Bed board" },
          worklist,
          { to: "/patients", label: "Patients" },
          { to: "/admit", label: "Admit" },
        ],
      },
      { title: "Management", items: [{ to: "/reports", label: "Reports" }] },
    ];
  }
  return [
    {
      title: "Ward",
      items: [
        { to: "/", label: "Ward", end: true },
        worklist,
        { to: "/beds", label: "Bed board" },
        { to: "/patients", label: "Patients" },
      ],
    },
  ];
}

export function AppShell() {
  const me = useMe();
  const location = useLocation();
  const [navOpen, setNavOpen] = useState(false);
  const worklist = useWorklist({ enabled: me.role !== "ADMIN" });
  const overdue = worklist.data?.filter((w) => w.overdue).length ?? 0;
  const mainRef = useRef<HTMLElement>(null);

  // Close the menu sheet on navigation and move focus to the new page's content.
  const first = useRef(true);
  useEffect(() => {
    setNavOpen(false);
    if (first.current) {
      first.current = false;
      return;
    }
    mainRef.current?.focus({ preventScroll: true });
    window.scrollTo(0, 0);
  }, [location.pathname]);

  useEffect(() => {
    if (!navOpen) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && setNavOpen(false);
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [navOpen]);

  const context =
    me.wards.length > 0 ? me.wards.map((w) => w.name).join(", ") : me.role === "ADMIN" ? "All wards" : "No ward assigned";

  return (
    <div className="app" data-role={me.role.toLowerCase()}>
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <div className="demo-line">Demonstration system. All patients, staff and records are fictional.</div>
      <header className="masthead">
        <div className="masthead-inner">
          <IconButton
            label={navOpen ? "Close menu" : "Open menu"}
            className="menu-button masthead-icon"
            aria-expanded={navOpen}
            aria-controls="main-nav"
            onClick={() => setNavOpen((o) => !o)}
          >
            {navOpen ? <IconX /> : <IconMenu />}
          </IconButton>
          <NavLink to="/" className="brand">
            <Wordmark />
          </NavLink>
          <nav id="main-nav" className="nav" aria-label="Main" data-open={navOpen}>
            {navFor(me, overdue).map((group) => (
              <div className="nav-group" key={group.title}>
                <h2>{group.title}</h2>
                <ul>
                  {group.items.map((item) => (
                    <li key={item.to}>
                      <NavLink to={item.to} end={item.end ?? false} className="nav-link">
                        <span>{item.label}</span>
                        {item.count !== undefined && (
                          <span className="count" aria-label={`${item.count} overdue`}>
                            {item.count}
                          </span>
                        )}
                      </NavLink>
                    </li>
                  ))}
                </ul>
              </div>
            ))}
          </nav>
          <div className="masthead-end">
            <span className="context" title={context}>
              {context}
            </span>
            <HospitalClock />
            <ThemeButton />
            <UserMenu />
          </div>
        </div>
      </header>
      {navOpen && <div className="nav-scrim" aria-hidden="true" onClick={() => setNavOpen(false)} />}
      <ConnectionBanner />

      <main id="main" className="main" ref={mainRef} tabIndex={-1}>
        <Outlet />
      </main>
    </div>
  );
}

const clockFormat = new Intl.DateTimeFormat("en-GB", {
  timeZone: HOSPITAL_TIME_ZONE,
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});
const dayFormat = new Intl.DateTimeFormat("en-GB", {
  timeZone: HOSPITAL_TIME_ZONE,
  weekday: "short",
  day: "numeric",
  month: "short",
});

/** The hospital's own clock: every due time in the app is in this zone. */
function HospitalClock() {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const t = setInterval(() => setNow(new Date()), 15_000);
    return () => clearInterval(t);
  }, []);
  return (
    <span className="clock" title="Hospital time">
      <span className="visually-hidden">Hospital time </span>
      <time dateTime={now.toISOString()}>{clockFormat.format(now)}</time>
      <span className="clock-day">{dayFormat.format(now)}</span>
    </span>
  );
}

function ThemeButton() {
  const { effective, setChoice } = useTheme();
  const next = effective === "dark" ? "light" : "dark";
  return (
    <IconButton label={`Switch to ${next} theme`} className="masthead-icon" onClick={() => setChoice(next)}>
      {effective === "dark" ? <IconSun /> : <IconMoon />}
    </IconButton>
  );
}

function UserMenu() {
  const me = useMe();
  const { signOut } = useSession();
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointer = (e: PointerEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setOpen(false);
        ref.current?.querySelector<HTMLButtonElement>("button")?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onPointer);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  return (
    <div className="menu-anchor" ref={ref}>
      <button
        type="button"
        className="user-button"
        aria-expanded={open}
        aria-haspopup="true"
        onClick={() => setOpen((o) => !o)}
      >
        <span className="avatar" aria-hidden="true">
          {initials(me.displayName)}
        </span>
        <span className="who">
          <span>{me.displayName}</span>
          <small>{ROLE_LABEL[me.role]}</small>
        </span>
        <span className="visually-hidden">Account menu</span>
      </button>
      {open && (
        <div className="menu">
          <div className="menu-heading">
            <strong>{me.displayName}</strong>
            <span>
              {ROLE_LABEL[me.role]}, signed in as <span className="mono">{me.username}</span>
            </span>
          </div>
          <NavLink to="/account" onClick={() => setOpen(false)}>
            <IconKey size={16} /> Change password
          </NavLink>
          <button type="button" onClick={() => void signOut()}>
            <IconLogout size={16} /> Sign out
          </button>
        </div>
      )}
    </div>
  );
}
