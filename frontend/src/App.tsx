// Routes. Each role reaches only the screens that make sense for it; the role guard here is for navigation only,
// since the server refuses anything a role may not do whatever the browser asks.
import { QueryClientProvider, type QueryClient } from "@tanstack/react-query";
import { useMemo, type ReactNode } from "react";
import { createBrowserRouter, Navigate, Outlet, RouterProvider, useLocation, type RouteObject } from "react-router";
import { createQueryClient } from "./api/queries";
import { SessionProvider, useSession, type Role } from "./auth/session";
import { ConnectionGate } from "./connection/ConnectionGate";
import { AdminOverview } from "./features/admin/AdminOverview";
import { AuditPage } from "./features/admin/AuditPage";
import { CataloguePage } from "./features/admin/CataloguePage";
import { StaffPage } from "./features/admin/StaffPage";
import { WardsAdminPage } from "./features/admin/WardsAdminPage";
import { AdmissionPage } from "./features/admissions/AdmissionPage";
import { AdmitPage } from "./features/admissions/AdmitPage";
import { AccountPage } from "./features/auth/AccountPage";
import { SignInPage } from "./features/auth/SignInPage";
import { BedBoardPage } from "./features/beds/BedBoardPage";
import { DoctorHome, NurseHome } from "./features/home/ClinicalHome";
import { PatientRecordPage } from "./features/patients/PatientRecordPage";
import { PatientsPage } from "./features/patients/PatientsPage";
import { RegisterPatientPage } from "./features/patients/RegisterPatientPage";
import { ReportsPage } from "./features/reports/ReportsPage";
import { WorklistPage } from "./features/worklist/WorklistPage";
import { AppShell } from "./layout/AppShell";
import { ButtonLink, EmptyState } from "./ui/components";
import { IconShield } from "./ui/icons";
import { ErrorState } from "./ui/QueryState";
import { ToastProvider } from "./ui/Toasts";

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
  return <AppShell />;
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

const CLINICAL: Role[] = ["DOCTOR", "NURSE"];
const only = (roles: Role[], page: ReactNode) => <OnlyFor roles={roles}>{page}</OnlyFor>;

export const routes: RouteObject[] = [
  {
    element: <Root />,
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
