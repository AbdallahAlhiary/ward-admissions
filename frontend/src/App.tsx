// Routes. Each role reaches only the screens that make sense for it; the role guard here is for navigation only,
// since the server refuses anything a role may not do whatever the browser asks.
import { QueryClientProvider, type QueryClient } from "@tanstack/react-query";
import { lazy, useEffect, useMemo, type ComponentType, type ReactNode } from "react";
import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation, type RouteObject } from "react-router";
import { createQueryClient } from "./api/queries";
import { SessionProvider, useSession, type Role } from "./auth/session";
import { ConnectionGate } from "./connection/ConnectionGate";
import { SignInPage } from "./features/auth/SignInPage";
import { loadScreen } from "./lib/release";
import { AppShell } from "./layout/AppShell";
import { Button, ButtonLink, EmptyState } from "./ui/components";
import { IconShield } from "./ui/icons";
import { ErrorState } from "./ui/QueryState";
import { ToastProvider } from "./ui/Toasts";

const screens = new Set<() => Promise<unknown>>();

/** A screen in a file of its own, so the sign-in page stays small. */
function page<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  screens.add(load);
  return lazy(async () => ({ default: (await loadScreen(load))[name] }));
}
const AdminOverview = page(() => import("./features/admin/AdminOverview"), "AdminOverview");
const AuditPage = page(() => import("./features/admin/AuditPage"), "AuditPage");
const CataloguePage = page(() => import("./features/admin/CataloguePage"), "CataloguePage");
const StaffPage = page(() => import("./features/admin/StaffPage"), "StaffPage");
const WardsAdminPage = page(() => import("./features/admin/WardsAdminPage"), "WardsAdminPage");
const AdmissionPage = page(() => import("./features/admissions/AdmissionPage"), "AdmissionPage");
const AdmitPage = page(() => import("./features/admissions/AdmitPage"), "AdmitPage");
const AccountPage = page(() => import("./features/auth/AccountPage"), "AccountPage");
const BedBoardPage = page(() => import("./features/beds/BedBoardPage"), "BedBoardPage");
const DoctorHome = page(() => import("./features/home/ClinicalHome"), "DoctorHome");
const NurseHome = page(() => import("./features/home/ClinicalHome"), "NurseHome");
const PatientRecordPage = page(() => import("./features/patients/PatientRecordPage"), "PatientRecordPage");
const PatientsPage = page(() => import("./features/patients/PatientsPage"), "PatientsPage");
const RegisterPatientPage = page(() => import("./features/patients/RegisterPatientPage"), "RegisterPatientPage");
const ReportsPage = page(() => import("./features/reports/ReportsPage"), "ReportsPage");
const WorklistPage = page(() => import("./features/worklist/WorklistPage"), "WorklistPage");

/** Fetches the other screens once the first one has settled, so moving between them does not wait on the network. */
function usePreloadedScreens(signedIn: boolean) {
  useEffect(() => {
    if (!signedIn) return;
    const timer = setTimeout(() => screens.forEach((load) => void load().catch(() => undefined)), 2000);
    return () => clearTimeout(timer);
  }, [signedIn]);
}

function Root() {
  return (
    <ConnectionGate>
      <SessionProvider>
        <ToastProvider>
          <Outlet />
        </ToastProvider>
      </SessionProvider>
    </ConnectionGate>
  );
}

/** Signed in, with a password that is not temporary; otherwise to the sign-in or password page. */
function RequireSession() {
  const { me, loading, error, refresh } = useSession();
  const location = useLocation();
  usePreloadedScreens(!!me);
  if (loading) {
    return (
      <div className="gate" role="status">
        <span className="spinner" />
        <span className="visually-hidden">Loading</span>
      </div>
    );
  }
  if (error && !me) {
    return (
      <div className="gate">
        <ErrorState error={error} onRetry={() => void refresh()} />
      </div>
    );
  }
  if (!me) {
    const next = location.pathname + location.search;
    return <Navigate to={next === "/" ? "/sign-in" : `/sign-in?next=${encodeURIComponent(next)}`} replace />;
  }
  if (me.mustChangePassword && location.pathname !== "/account") return <Navigate to="/account?required=1" replace />;
  // A different person signed in (the demo can switch roles): start the app afresh for them.
  return <AppShell key={me.id} />;
}

function OnlyFor({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { me } = useSession();
  if (!me || !roles.includes(me.role)) return <NotAllowed />;
  return <>{children}</>;
}

function Home() {
  const { me } = useSession();
  if (me?.role === "ADMIN") return <AdminOverview />;
  if (me?.role === "DOCTOR") return <DoctorHome />;
  return <NurseHome />;
}

function NotAllowed() {
  return (
    <div className="page">
      <EmptyState icon={<IconShield />} title="Not available for your role" action={<ButtonLink to="/">Back to your start page</ButtonLink>}>
        This page belongs to another role. The server decides what each role can see; this message only saves a
        refused request.
      </EmptyState>
    </div>
  );
}

function NotFound() {
  return (
    <div className="page">
      <EmptyState title="Page not found" action={<ButtonLink to="/">Go to your start page</ButtonLink>}>
        The address may be mistyped, or the page has moved.
      </EmptyState>
    </div>
  );
}

/** The last resort, when a screen could not be loaded or drawn. */
function Broken() {
  return (
    <main className="gate">
      <EmptyState title="This page could not be shown" action={<Button onClick={() => window.location.reload()}>Reload</Button>}>
        Nothing you had saved is lost. If reloading does not help, the site may be in the middle of an update.
      </EmptyState>
    </main>
  );
}

const CLINICAL: Role[] = ["DOCTOR", "NURSE"];
const only = (roles: Role[], page: ReactNode) => <OnlyFor roles={roles}>{page}</OnlyFor>;

export const routes: RouteObject[] = [
  {
    element: <Root />,
    errorElement: <Broken />,
    children: [
      { path: "/sign-in", element: <SignInPage /> },
      {
        element: <RequireSession />,
        children: [
          { index: true, element: <Home /> },
          { path: "beds", element: <BedBoardPage /> },
          { path: "account", element: <AccountPage /> },
          { path: "worklist", element: only(CLINICAL, <WorklistPage />) },
          { path: "patients", element: only(CLINICAL, <PatientsPage />) },
          { path: "patients/new", element: only(CLINICAL, <RegisterPatientPage />) },
          { path: "patients/:id", element: only(CLINICAL, <PatientRecordPage />) },
          { path: "admissions/:id", element: only(CLINICAL, <AdmissionPage />) },
          { path: "admit", element: only(["DOCTOR"], <AdmitPage />) },
          { path: "reports", element: only(["ADMIN", "DOCTOR"], <ReportsPage />) },
          { path: "admin/wards", element: only(["ADMIN"], <WardsAdminPage />) },
          { path: "admin/staff", element: only(["ADMIN"], <StaffPage />) },
          { path: "admin/procedures", element: only(["ADMIN"], <CataloguePage />) },
          { path: "admin/audit", element: only(["ADMIN"], <AuditPage />) },
          { path: "*", element: <NotFound /> },
        ],
      },
    ],
  },
];

export function App({ client }: { client?: QueryClient }) {
  const queryClient = useMemo(() => client ?? createQueryClient(), [client]);
  const router = useMemo(() => createBrowserRouter(routes), []);
  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}
