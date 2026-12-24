// The frame around every signed-in page: a dark rail with the navigation, and a bar with quick search, the hospital
// clock and the account menu. On narrow screens the rail folds into a menu sheet under the bar.
import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { NavLink, Outlet, useLocation } from "react-router";
import { useWorklist } from "../api/queries";
import { ROLE_LABEL } from "../auth/permissions";
import { useDemo } from "../auth/demo";
import { useMe, useSession } from "../auth/session";
import { CommandPalette } from "../command/CommandPalette";
import { ConnectionBanner } from "../connection/ConnectionBanner";
import { DemoGuide } from "../demo/DemoGuide";
import { HOSPITAL_TIME_ZONE, initials } from "../lib/format";
import { Wordmark } from "../ui/Brand";
import { IconButton } from "../ui/components";
import { IconCompass, IconKey, IconLogout, IconMenu, IconMoon, IconSearch, IconSun, IconX } from "../ui/icons";
import { navFor } from "./nav";
import { useTheme } from "./theme";

export function AppShell() {
  const me = useMe();
  const location = useLocation();
  const [navOpen, setNavOpen] = useState(false);
  const worklist = useWorklist({ enabled: me.role !== "ADMIN" });
  const overdue = worklist.data?.filter((w) => w.overdue).length ?? 0;
  const nav = useMemo(() => navFor(me, overdue), [me, overdue]);
  const demo = useDemo();
  const [palette, setPalette] = useState(false);
  const [guide, setGuide] = useState(false);
  const closePalette = useCallback(() => setPalette(false), []);
  const mainRef = useRef<HTMLElement>(null);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() !== "k" || !(e.ctrlKey || e.metaKey) || e.shiftKey || e.altKey) return;
      if (document.querySelector("dialog[open]:not(.palette)")) return; // finish what is open first
      e.preventDefault();
      setPalette((o) => !o);
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, []);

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
      <aside className="rail" data-open={navOpen}>
        <NavLink to="/" className="brand">
          <Wordmark />
        </NavLink>
        <nav id="main-nav" className="nav" aria-label="Main">
          {nav.map((group) => (
            <div className="nav-group" key={group.title}>
              <h2>{group.title}</h2>
              <ul>
                {group.items.map((item) => (
                  <li key={item.to}>
                    <NavLink to={item.to} end={item.end ?? false} className="nav-link">
                      {item.icon}
                      <span>{item.label}</span>
                      {item.count !== undefined && (
                        <span className="count" role="img" aria-label={`${item.count} overdue`}>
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
        <div className="rail-foot">
          {demo.data?.demo && (
            <button
              type="button"
              className="guide-button"
              onClick={() => {
                setNavOpen(false);
                setGuide(true);
              }}
            >
              <IconCompass />
              <span>Things to try</span>
            </button>
          )}
          <p>Demonstration system. All patients, staff and records are fictional.</p>
        </div>
      </aside>
      {navOpen && <div className="nav-scrim" aria-hidden="true" onClick={() => setNavOpen(false)} />}

      <div className="column">
        <header className="topbar">
          <IconButton
            label={navOpen ? "Close menu" : "Open menu"}
            className="menu-button"
            aria-expanded={navOpen}
            aria-controls="main-nav"
            onClick={() => setNavOpen((o) => !o)}
          >
            {navOpen ? <IconX /> : <IconMenu />}
          </IconButton>
          <button type="button" className="search-button" onClick={() => setPalette(true)}>
            <IconSearch size={17} />
            <span>{me.role === "ADMIN" ? "Go to a page or action" : "Find a patient, bed or page"}</span>
            <kbd>{IS_MAC ? "⌘K" : "Ctrl K"}</kbd>
          </button>
          <div className="topbar-end">
            <span className="context" title={context}>
              {context}
            </span>
            <HospitalClock />
            <ThemeButton />
            <UserMenu />
          </div>
        </header>
        <ConnectionBanner />
        <main id="main" className="main" ref={mainRef} tabIndex={-1}>
          <div className="page-enter" key={location.pathname}>
            <Suspense
              fallback={
                <div className="page" role="status">
                  <span className="visually-hidden">Loading the page</span>
                </div>
              }
            >
              <Outlet />
            </Suspense>
          </div>
        </main>
      </div>
      {palette && <CommandPalette nav={nav} onClose={closePalette} />}
      {guide && <DemoGuide onClose={() => setGuide(false)} />}
    </div>
  );
}

const IS_MAC = typeof navigator !== "undefined" && /Mac|iPhone|iPad/.test(navigator.userAgent);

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
