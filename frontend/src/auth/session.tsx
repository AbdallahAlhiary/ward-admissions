// Who is signed in. The session itself is an HttpOnly cookie the page cannot read; what the app knows comes from
// GET /auth/session, cached under keys.me. Signing out, a session that expires on the server, and a demo reset all end
// in the same place: the cache is cleared (no patient data is left in memory) and the sign-in page is shown.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { createContext, useCallback, useContext, useEffect, useMemo, type ReactNode } from "react";
import { useLocation, useNavigate } from "react-router";
import { api, type CurrentUserResponse, type LoginRequest } from "../api/generated";
import { ApiError, onSessionEnded, refreshCsrfToken } from "../api/http";
import { keys } from "../api/queries";

export type Role = "ADMIN" | "DOCTOR" | "NURSE";
export type Me = CurrentUserResponse & { role: Role };

interface Session {
  me: Me | null;
  loading: boolean;
  error: unknown;
  signIn: (credentials: LoginRequest) => Promise<Me>;
  signOut: () => Promise<void>;
  refresh: () => Promise<unknown>;
}

const SessionContext = createContext<Session | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const location = useLocation();

  const query = useQuery({
    queryKey: keys.me,
    queryFn: async ({ signal }) => {
      try {
        const session = await api.session({ signal });
        return session.user as Me | null;
      } catch (error) {
        // A session past its maximum lifetime is answered with 401 SESSION_EXPIRED: also "not signed in".
        if (error instanceof ApiError && error.status === 401) return null;
        throw error;
      }
    },
    staleTime: 60_000,
    refetchOnWindowFocus: true,
  });

  const endSession = useCallback(
    (reason: string, next?: string) => {
      client.clear();
      client.setQueryData(keys.me, null);
      const params = new URLSearchParams({ reason });
      if (next && next !== "/sign-in") params.set("next", next);
      void navigate(`/sign-in?${params.toString()}`, { replace: true });
    },
    [client, navigate],
  );

  useEffect(
    () =>
      onSessionEnded(() => {
        // Any 401 here means the session ended without this user signing out: it expired, an administrator
        // deactivated the account or reset its password, or the demo was reset. The code alone cannot tell them
        // apart reliably: when several requests are in flight, the first one back may only say
        // AUTHENTICATION_REQUIRED because another request already found the session expired and removed it.
        // Several requests can also end here one after another; the sign-in page then keeps its "next".
        const next =
          location.pathname === "/sign-in"
            ? (new URLSearchParams(location.search).get("next") ?? undefined)
            : location.pathname + location.search;
        endSession("expired", next);
      }),
    [endSession, location.pathname, location.search],
  );

  const signIn = useCallback(
    async (credentials: LoginRequest) => {
      await refreshCsrfToken();
      const me = (await api.login(credentials)) as Me;
      client.clear();
      client.setQueryData(keys.me, me);
      return me;
    },
    [client],
  );

  const signOut = useCallback(async () => {
    try {
      await api.logout();
    } catch {
      // The server session may already be gone; the local state is cleared either way.
    }
    endSession("signed-out");
  }, [endSession]);

  const value = useMemo<Session>(
    () => ({
      me: query.data ?? null,
      loading: query.isPending,
      error: query.error,
      signIn,
      signOut,
      refresh: () => query.refetch(),
    }),
    [query, signIn, signOut],
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (!session) throw new Error("useSession outside SessionProvider");
  return session;
}

/** The signed-in user, for screens that are only reachable when signed in. */
export function useMe(): Me {
  const { me } = useSession();
  if (!me) throw new Error("useMe used while signed out");
  return me;
}
