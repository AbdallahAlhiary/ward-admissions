// The public demo. Its password is public by design, so a demo build may carry it (VITE_DEMO_PASSWORD) to offer
// one-click sign-in and switching between roles. A normal build leaves it unset and none of this appears.
import { useQuery } from "@tanstack/react-query";
import { ApiError, request } from "../api/http";
import { keys } from "../api/queries";
import type { Role } from "./session";

export interface DemoInfo {
  demo: boolean;
  accounts: { username: string; role: Role; description: string }[];
  lastReset: string | null;
}

export const DEMO_PASSWORD: string | undefined = import.meta.env.VITE_DEMO_PASSWORD || undefined;

/** Null when this is not a demo deployment. */
export const useDemo = () =>
  useQuery({
    queryKey: keys.demo,
    queryFn: async ({ signal }) => {
      try {
        return await request<DemoInfo>({ method: "GET", path: "/api/v1/demo" }, { signal });
      } catch (e) {
        if (e instanceof ApiError && e.status === 404) return null;
        throw e;
      }
    },
    staleTime: 60_000,
    retry: false,
  });
