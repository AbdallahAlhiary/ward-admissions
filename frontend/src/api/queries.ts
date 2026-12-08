// Server state. Every screen reads through these hooks, so there is one cache key per resource and one place that
// decides what a change makes stale. The rules:
// - Reads are retried automatically, but only when the failure says the server is asleep, starting or busy.
// - Writes are never retried automatically. A write that may or may not have arrived (timeout, proxy error) is
//   offered to the user to retry with the same Idempotency-Key, or, for version-checked writes, it is safe because
//   a repeat would fail with STALE_VERSION instead of applying twice.
// - After a write, every query it can affect is invalidated; the bed board and worklist also refresh every minute
//   while the tab is visible, because other staff change them.
import { QueryClient, useQuery, type UseQueryOptions } from "@tanstack/react-query";
import { api } from "./generated";
import { ApiError } from "./http";

export const keys = {
  me: ["me"] as const,
  demo: ["demo"] as const,
  wards: ["wards"] as const,
  beds: (wardId: string) => ["wards", wardId, "beds"] as const,
  rooms: (wardId: string) => ["wards", wardId, "rooms"] as const,
  admissions: (wardId?: string) => ["admissions", "list", wardId ?? "all"] as const,
  admission: (id: string) => ["admissions", "detail", id] as const,
  patientSearch: (q: string) => ["patients", "search", q] as const,
  patient: (id: string) => ["patients", "record", id] as const,
  patientSummary: (id: string) => ["patients", "summary", id] as const,
  worklist: ["worklist"] as const,
  catalogue: ["procedure-types"] as const,
  doctors: ["doctors"] as const,
  staff: (role?: string, active?: boolean) => ["staff", role ?? "any", active ?? "any"] as const,
  report: (name: string, from?: string, to?: string) => ["reports", name, from ?? "", to ?? ""] as const,
  audit: (filters: object) => ["audit", filters] as const,
};

/** Groups to invalidate after each kind of change. */
export const affected = {
  clinical: [["wards"], ["admissions"], ["patients"], ["worklist"], ["reports"]],
  procedures: [["admissions"], ["patients"], ["worklist"], ["reports"]],
  beds: [["wards"], ["reports"]],
  staff: [["staff"], ["doctors"]],
  catalogue: [["procedure-types"]],
} as const;

export async function invalidate(client: QueryClient, groups: readonly (readonly string[])[]): Promise<void> {
  await Promise.all(groups.map((queryKey) => client.invalidateQueries({ queryKey: [...queryKey] })));
}

export function shouldRetryRead(failureCount: number, error: unknown): boolean {
  if (!(error instanceof ApiError)) return false;
  if (error.kind === "problem" && error.code !== "BUSY") return false;
  return failureCount < 3;
}

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 15_000,
        gcTime: 5 * 60_000,
        retry: shouldRetryRead,
        retryDelay: (attempt, error) =>
          error instanceof ApiError && error.retryAfterSeconds
            ? error.retryAfterSeconds * 1000
            : Math.min(2000 * 2 ** attempt, 15_000),
        refetchOnWindowFocus: true,
      },
      mutations: { retry: false },
    },
  });
}

type Options<T> = Omit<UseQueryOptions<T, Error>, "queryKey" | "queryFn">;
const LIVE = { refetchInterval: 60_000, refetchIntervalInBackground: false } as const;

export const useWards = (o?: Options<Awaited<ReturnType<typeof api.occupancy>>>) =>
  useQuery({ queryKey: keys.wards, queryFn: ({ signal }) => api.occupancy({ signal }), ...LIVE, ...o });

export const useBeds = (wardId: string, o?: Options<Awaited<ReturnType<typeof api.bedBoard>>>) =>
  useQuery({ queryKey: keys.beds(wardId), queryFn: ({ signal }) => api.bedBoard(wardId, { signal }), ...LIVE, ...o });

export const useRooms = (wardId: string) =>
  useQuery({ queryKey: keys.rooms(wardId), queryFn: ({ signal }) => api.rooms(wardId, { signal }) });

export const useAdmissions = (wardId?: string, o?: Options<Awaited<ReturnType<typeof api.mine>>>) =>
  useQuery({
    queryKey: keys.admissions(wardId),
    queryFn: ({ signal }) => api.mine(wardId ? { wardId } : {}, { signal }),
    ...LIVE,
    ...o,
  });

export const useAdmission = (id: string) =>
  useQuery({ queryKey: keys.admission(id), queryFn: ({ signal }) => api.details(id, { signal }) });

export const usePatient = (id: string, enabled = true) =>
  useQuery({ queryKey: keys.patient(id), queryFn: ({ signal }) => api.record(id, { signal }), enabled });

/** Demographics only, which any clinician may read: for patients who are not (or not yet) in the user's care. */
export const usePatientSummary = (id: string, enabled = true) =>
  useQuery({ queryKey: keys.patientSummary(id), queryFn: ({ signal }) => api.summary(id, { signal }), enabled });

export const usePatientSearch = (q: string) =>
  useQuery({
    queryKey: keys.patientSearch(q),
    queryFn: ({ signal }) => api.search({ q }, { signal }),
    enabled: q.trim().length >= 2,
    staleTime: 5_000,
  });

export const useWorklist = (o?: Options<Awaited<ReturnType<typeof api.worklist>>>) =>
  useQuery({ queryKey: keys.worklist, queryFn: ({ signal }) => api.worklist({ signal }), ...LIVE, ...o });

export const useCatalogue = () =>
  useQuery({ queryKey: keys.catalogue, queryFn: ({ signal }) => api.catalogue({ signal }), staleTime: 5 * 60_000 });

export const useDoctors = () =>
  useQuery({ queryKey: keys.doctors, queryFn: ({ signal }) => api.doctors({ signal }), staleTime: 5 * 60_000 });

export const useStaff = (role?: "ADMIN" | "DOCTOR" | "NURSE", active?: boolean) =>
  useQuery({
    queryKey: keys.staff(role, active),
    queryFn: ({ signal }) =>
      api.list({ ...(role ? { role } : {}), ...(active !== undefined ? { active } : {}) }, { signal }),
  });
