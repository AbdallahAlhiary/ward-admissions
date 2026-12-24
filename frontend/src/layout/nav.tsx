// The pages each role works in. Only navigation: the server decides what a role may actually do.
import type { ReactNode } from "react";
import type { Me } from "../auth/session";
import { IconBed, IconBuilding, IconChart, IconClipboard, IconFlask, IconGrid, IconHome, IconShield, IconUserPlus, IconUsers } from "../ui/icons";

export interface NavItem {
  to: string;
  label: string;
  icon: ReactNode;
  end?: boolean;
  count?: number;
}
export interface NavGroup {
  title: string;
  items: NavItem[];
}

export function navFor(me: Me, overdue: number): NavGroup[] {
  const beds: NavItem = { to: "/beds", label: "Bed board", icon: <IconBed /> };
  if (me.role === "ADMIN") {
    return [
      {
        title: "Operations",
        items: [
          { to: "/", label: "Overview", icon: <IconGrid />, end: true },
          beds,
          { to: "/reports", label: "Reports", icon: <IconChart /> },
        ],
      },
      {
        title: "Administration",
        items: [
          { to: "/admin/wards", label: "Wards and beds", icon: <IconBuilding /> },
          { to: "/admin/staff", label: "Staff", icon: <IconUsers /> },
          { to: "/admin/procedures", label: "Procedures", icon: <IconFlask /> },
          { to: "/admin/audit", label: "Audit trail", icon: <IconShield /> },
        ],
      },
    ];
  }
  const worklist: NavItem = { to: "/worklist", label: "Worklist", icon: <IconClipboard />, ...(overdue > 0 ? { count: overdue } : {}) };
  const patients: NavItem = { to: "/patients", label: "Patients", icon: <IconUsers /> };
  if (me.role === "DOCTOR") {
    return [
      {
        title: "Clinical",
        items: [
          { to: "/", label: "My patients", icon: <IconHome />, end: true },
          beds,
          worklist,
          patients,
          { to: "/admit", label: "Admit", icon: <IconUserPlus /> },
        ],
      },
      { title: "Management", items: [{ to: "/reports", label: "Reports", icon: <IconChart /> }] },
    ];
  }
  return [{ title: "Ward", items: [{ to: "/", label: "Ward", icon: <IconHome />, end: true }, worklist, beds, patients] }];
}
