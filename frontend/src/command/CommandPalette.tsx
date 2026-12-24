// Quick search (Ctrl+K or ⌘K): go to a page, open a patient, start a task. It offers only what the role can reach,
// and patients come from the same server search, with the same access rules, as the Patients page.
import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { useNavigate } from "react-router";
import { useAdmissions, usePatientSearch } from "../api/queries";
import { can, isClinical } from "../auth/permissions";
import { useMe, useSession } from "../auth/session";
import { useDebounced } from "../features/patients/PatientSearch";
import type { NavGroup } from "../layout/nav";
import { useTheme } from "../layout/theme";
import { IconBed, IconCorner, IconLogout, IconMoon, IconSearch, IconSun, IconUser, IconUserPlus } from "../ui/icons";

interface Command {
  id: string;
  group: string;
  title: string;
  detail?: string | undefined;
  icon: ReactNode;
  run: () => void;
}

export function CommandPalette({ nav, onClose }: { nav: NavGroup[]; onClose: () => void }) {
  const me = useMe();
  const { signOut } = useSession();
  const navigate = useNavigate();
  const { effective, setChoice } = useTheme();
  const [text, setText] = useState("");
  const [cursor, setCursor] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null);
  const list = useRef<HTMLDivElement>(null);
  const listId = useId();
  const needle = text.trim().toLowerCase();
  const query = useDebounced(isClinical(me) ? text.trim() : "", 200);
  const search = usePatientSearch(query);
  const admissions = useAdmissions(undefined, { enabled: isClinical(me) });

  useEffect(() => {
    const el = dialog.current;
    const opener = document.activeElement;
    el?.showModal();
    return () => {
      el?.close();
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
    };
  }, []);

  const commands = useMemo<Command[]>(() => {
    const go = (to: string) => () => void navigate(to);
    const all: Command[] = [];
    for (const group of nav)
      for (const item of group.items) all.push({ id: item.to, group: "Go to", title: item.label, icon: item.icon, run: go(item.to) });
    if (can.registerPatients(me)) all.push({ id: "register", group: "Do", title: "Register a patient", icon: <IconUserPlus />, run: go("/patients/new") });
    all.push(
      { id: "free", group: "Do", title: "Show available beds", icon: <IconBed />, run: go("/beds?ward=all&show=free") },
      {
        id: "theme",
        group: "Do",
        title: effective === "dark" ? "Use the light theme" : "Use the dark theme",
        icon: effective === "dark" ? <IconSun /> : <IconMoon />,
        run: () => setChoice(effective === "dark" ? "light" : "dark"),
      },
      { id: "out", group: "Do", title: "Sign out", icon: <IconLogout />, run: () => void signOut() },
    );
    const matches = needle ? all.filter((c) => c.title.toLowerCase().includes(needle)) : all;
    const inBed = (admissions.data ?? [])
      .filter((a) => needle && [a.patientName, a.bed, a.hospitalNumber].some((v) => v.toLowerCase().includes(needle)))
      .slice(0, 6)
      .map<Command>((a) => ({
        id: a.id,
        group: "In a bed now",
        title: a.patientName,
        detail: `Bed ${a.bed}, ${a.ward}`,
        icon: <IconBed />,
        run: go(`/admissions/${a.id}`),
      }));
    const found =
      needle.length >= 2 && query.toLowerCase() === needle
        ? (search.data ?? [])
            .filter((p) => !(admissions.data ?? []).some((a) => a.patientId === p.id))
            .slice(0, 6)
            .map<Command>((p) => ({
              id: p.id,
              group: "Patients",
              title: `${p.givenName} ${p.familyName}`,
              detail: p.hospitalNumber,
              icon: <IconUser />,
              run: go(`/patients/${p.id}`),
            }))
        : [];
    return [...inBed, ...found, ...matches];
  }, [nav, me, effective, setChoice, signOut, navigate, needle, query, search.data, admissions.data]);

  const at = Math.min(cursor, commands.length - 1);
  useEffect(() => setCursor(0), [needle]);
  useEffect(() => {
    list.current?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: "nearest" });
  }, [at]);

  const run = (c: Command | undefined) => {
    if (!c) return;
    onClose();
    c.run();
  };
  const onKey = (e: KeyboardEvent) => {
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      const n = commands.length;
      if (n) setCursor((at + (e.key === "ArrowDown" ? 1 : n - 1)) % n);
    } else if (e.key === "Enter") {
      e.preventDefault();
      run(commands[at]);
    }
  };

  const groups = [...new Set(commands.map((c) => c.group))];
  return (
    <dialog
      ref={dialog}
      className="palette"
      aria-label="Quick search"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => e.target === dialog.current && onClose()}
    >
      <div className="palette-box">
        <div className="palette-input">
          <IconSearch size={20} />
          <input
            autoFocus
            type="text"
            role="combobox"
            aria-label="Search pages, patients and actions"
            aria-expanded="true"
            aria-controls={listId}
            aria-activedescendant={at >= 0 ? `${listId}-${at}` : undefined}
            placeholder={isClinical(me) ? "Patient, bed, page or action" : "Page or action"}
            autoComplete="off"
            spellCheck={false}
            value={text}
            onChange={(e) => setText(e.target.value)}
            onKeyDown={onKey}
          />
          <kbd>Esc</kbd>
        </div>
        <div className="palette-list" id={listId} role="listbox" aria-label="Results" ref={list}>
          {groups.map((group) => (
            <div key={group} role="group" aria-label={group}>
              <div className="palette-group" aria-hidden="true">
                {group}
              </div>
              {commands.map((c, i) =>
                c.group !== group ? null : (
                  <div
                    key={c.id}
                    id={`${listId}-${i}`}
                    role="option"
                    aria-selected={i === at}
                    className="palette-item"
                    onPointerMove={() => i !== at && setCursor(i)}
                    onClick={() => run(c)}
                  >
                    {c.icon}
                    <span>{c.title}</span>
                    {c.detail && <small>{c.detail}</small>}
                    <IconCorner size={15} className="palette-enter" />
                  </div>
                ),
              )}
            </div>
          ))}
        </div>
        {commands.length === 0 && (
          <p className="palette-none" role="status">
            {search.isFetching ? "Searching…" : `Nothing matches "${text.trim()}".`}
          </p>
        )}
      </div>
    </dialog>
  );
}
