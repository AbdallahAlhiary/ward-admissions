import { useEffect, useRef, useState, type ReactNode } from "react";
import { NavLink, Outlet, useLocation } from "react-router";
import { useWorklist } from "../api/queries";
import { ROLE_LABEL } from "../auth/permissions";
import { useMe, useSession, type Me } from "../auth/session";
import { ConnectionBanner } from "../connection/ConnectionBanner";
import { initials } from "../lib/format";
import { IconButton } from "../ui/components";
import {
  IconBed,
  IconBuilding,
  IconChart,
  IconClipboard,
  IconFlask,
  IconHome,
  IconKey,
  IconList,
  IconLogout,
  IconMenu,
  IconMoon,
  IconShield,
  IconSun,
  IconUserPlus,
  IconUsers,
} from "../ui/icons";
import { useTheme } from "./theme";

interface NavItem {
  to: string;
  label: string;
  icon: ReactNode;
  end?: boolean;
  count?: number;
}

function navFor(me: Me, overdue: number): { title: string; items: NavItem[] }[] {
  if (me.role === "ADMIN") {
    return [
      {
        title: "Operations",
        items: [
          { to: "/", label: "Overview", icon: <IconHome />, end: true },
          { to: "/beds", label: "Bed board", icon: <IconBed /> },
          { to: "/reports", label: "Reports", icon: <IconChart /> },
        ],
      },
      {
        title: "Administration",
        items: [
          { to: "/admin/wards", label: "Wards and beds", icon: <IconBuilding /> },
          { to: "/admin/staff", label: "Staff", icon: <IconUsers /> },
          { to: "/admin/procedures", label: "Procedure catalogue", icon: <IconFlask /> },
          { to: "/admin/audit", label: "Audit trail", icon: <IconShield /> },
        ],
      },
    ];
  }
  const worklist: NavItem = {
    to: "/worklist",
    label: "Worklist",
    icon: <IconList />,
    ...(overdue > 0 ? { count: overdue } : {}),
  };
  if (me.role === "DOCTOR") {
    return [
      {
        title: "Clinical",
        items: [
          { to: "/", label: "My patients", icon: <IconHome />, end: true },
          { to: "/admit", label: "Admit a patient", icon: <IconUserPlus /> },
          { to: "/beds", label: "Bed board", icon: <IconBed /> },
          worklist,
          { to: "/patients", label: "Patients", icon: <IconClipboard /> },
        ],
      },
      { title: "Management", items: [{ to: "/reports", label: "Reports", icon: <IconChart /> }] },
    ];
  }
  return [
    {
      title: "Ward",
      items: [
        { to: "/", label: "Ward overview", icon: <IconHome />, end: true },
        worklist,
        { to: "/beds", label: "Bed board", icon: <IconBed /> },
        { to: "/patients", label: "Patients", icon: <IconClipboard /> },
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

  // Close the mobile menu on navigation and move focus to the new page's content.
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

  return (
    <div className="app">
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <div className="demo-strip">
        <strong>Portfolio demonstration.</strong>
        <span>All patients, staff and records are fictional. Not a clinical system.</span>
      </div>
      <ConnectionBanner />

      {navOpen && <button className="sidebar-scrim" aria-label="Close menu" onClick={() => setNavOpen(false)} />}
      <aside className="sidebar" data-open={navOpen}>
        <NavLink to="/" className="brand">
          <span className="brand-mark" aria-hidden="true">
            <IconBed size={16} />
          </span>
          Ward Admissions
        </NavLink>
        <nav className="nav" aria-label="Main">
          {navFor(me, overdue).map((group) => (
            <div className="nav-group" key={group.title}>
              <h2>{group.title}</h2>
              <ul>
                {group.items.map((item) => (
                  <li key={item.to}>
                    <NavLink to={item.to} end={item.end ?? false} className="nav-link">
                      {item.icon}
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
        <div className="sidebar-footer">Fictional data for demonstration. Times shown in hospital time.</div>
      </aside>

      <header className="topbar">
        <IconButton label="Open menu" className="menu-button" onClick={() => setNavOpen(true)}>
          <IconMenu />
        </IconButton>
        <div className="context">
          {me.wards.length > 0 ? (
            <span>
              {me.wards.length === 1 ? "Ward" : "Wards"}: <strong>{me.wards.map((w) => w.name).join(", ")}</strong>
            </span>
          ) : (
            <span>{me.role === "ADMIN" ? "Hospital administration" : "No ward assignment"}</span>
          )}
        </div>
        <div className="spacer" />
        <ThemeButton />
        <UserMenu />
      </header>

      <main id="main" className="main" ref={mainRef} tabIndex={-1}>
        <Outlet />
      </main>
    </div>
  );
}

function ThemeButton() {
  const { effective, setChoice } = useTheme();
  const next = effective === "dark" ? "light" : "dark";
  return (
    <IconButton label={`Switch to ${next} theme`} onClick={() => setChoice(next)}>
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
            <div>
              <strong>{me.displayName}</strong>
            </div>
            <div className="subtle">
              {me.username} · {ROLE_LABEL[me.role]}
            </div>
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
