import { ApiError } from "./http";

// What the app says for each problem code. The API's own `detail` is written for users and is shown where it adds
// something specific (which hospital numbers look like duplicates, which bed is taken); these titles say what the
// situation is and what to do next.
const TITLES: Record<string, string> = {
  VALIDATION_FAILED: "Some details need correcting",
  AUTHENTICATION_FAILED: "Username or password not recognised",
  AUTHENTICATION_REQUIRED: "Please sign in",
  SESSION_EXPIRED: "Your session has ended",
  ACCESS_DENIED: "You do not have access to this",
  PASSWORD_CHANGE_REQUIRED: "Change your temporary password first",
  CSRF_TOKEN_INVALID: "The page was out of date",
  NOT_FOUND: "Not found",
  PATIENT_NOT_FOUND: "Patient not found",
  ADMISSION_NOT_FOUND: "Admission not found",
  STALE_VERSION: "Someone else changed this a moment ago",
  BUSY: "The record is busy",
  BED_OCCUPIED: "That bed has just been taken",
  BED_OUT_OF_SERVICE: "That bed is out of service",
  BED_NOT_IN_WARD: "That bed is not on the chosen ward",
  NO_FREE_BED: "No free bed on this ward",
  PATIENT_ALREADY_ADMITTED: "This patient is already admitted",
  POSSIBLE_DUPLICATE_PATIENT: "This patient may already be registered",
  ADMISSION_NOT_ACTIVE: "This admission has already ended",
  TRANSFER_TO_SAME_BED: "The patient is already in that bed",
  EXPECTED_DISCHARGE_UNCHANGED: "That is already the planned date",
  PENDING_PROCEDURES: "Procedures are still pending",
  PROCEDURE_NOT_PENDING: "This procedure is no longer pending",
  PROCEDURE_TYPE_INACTIVE: "That procedure has been retired",
  ATTENDING_MUST_BE_ACTIVE_DOCTOR: "Choose an active doctor",
  ATTENDING_UNCHANGED: "That doctor is already attending",
  STAFF_INACTIVE: "That account is deactivated",
  STAFF_HAS_ACTIVE_PATIENTS: "This doctor still has patients",
  WARD_ASSIGNMENT_ROLE: "Only doctors and nurses work on wards",
  USERNAME_TAKEN: "That username is taken",
  DUPLICATE_CODE: "That code is already in use",
  BED_ALREADY_IN_SERVICE: "The bed is already in service",
  BED_ALREADY_OUT_OF_SERVICE: "The bed is already out of service",
  WARD_INACTIVE: "That ward is closed",
  SELF_DEACTIVATION: "You cannot deactivate your own account",
  SELF_PASSWORD_RESET: "Use Change password for your own account",
  ACCOUNT_MANAGED_BY_ENVIRONMENT: "This account is managed by the demo",
  DEMO_RESET_TOO_SOON: "The demo was reset a few minutes ago",
  IDEMPOTENCY_KEY_REUSED: "This request clashed with an earlier one",
  LOGIN_THROTTLED: "Too many attempts",
  DEMO_RATE_LIMITED: "Slow down a little",
  CONTENT_TOO_LARGE: "That is too much text",
  STORAGE_UNAVAILABLE: "The database is not reachable",
  UPSTREAM_UNAVAILABLE: "The server is not reachable",
  UPSTREAM_TIMEOUT: "The server is taking too long",
  NETWORK_ERROR: "No connection to the server",
  CLIENT_TIMEOUT: "No answer from the server",
  CROSS_SITE_REQUEST: "Request blocked",
  PROXY_NOT_CONFIGURED: "The site is not configured",
  INTERNAL_ERROR: "Something went wrong on the server",
};

export interface ErrorView {
  title: string;
  detail: string;
  requestId?: string | undefined;
  /** Whether trying again unchanged might work. */
  retryable: boolean;
}

export function describeError(error: unknown): ErrorView {
  if (error instanceof ApiError) {
    const title = TITLES[error.code] ?? (error.status >= 500 ? "Something went wrong on the server" : "Request refused");
    let detail = error.detail;
    if (error.code === "STALE_VERSION") detail = "Reload to see the latest version, then try again.";
    if (error.code === "LOGIN_THROTTLED" || error.code === "DEMO_RATE_LIMITED") {
      detail =
        error.retryAfterSeconds !== undefined
          ? `Try again in ${formatWait(error.retryAfterSeconds)}.`
          : "Wait a little before trying again.";
    }
    if (error.kind === "unavailable" || error.kind === "timeout") {
      detail =
        error.code === "STORAGE_UNAVAILABLE"
          ? "Nothing was changed. Try again in a few seconds."
          : "The service may be starting after a quiet period. Try again in a moment.";
    }
    if (error.code === "INTERNAL_ERROR") detail = "Nothing more is known here. If it keeps happening, quote the reference.";
    return {
      title,
      detail,
      requestId: error.requestId,
      retryable: error.kind !== "problem" || error.code === "BUSY" || error.status >= 500,
    };
  }
  return { title: "Something went wrong", detail: "The page hit an unexpected error.", retryable: true };
}

export function isProblem(error: unknown, ...codes: string[]): error is ApiError {
  return error instanceof ApiError && (codes.length === 0 || codes.includes(error.code));
}

/** Field errors from a VALIDATION_FAILED problem, keyed by field name. */
export function fieldErrors(error: unknown): Record<string, string> {
  if (!(error instanceof ApiError)) return {};
  return Object.fromEntries(error.fieldErrors.map((e) => [e.field, e.message]));
}

function formatWait(seconds: number): string {
  if (seconds < 60) return `${seconds} seconds`;
  const minutes = Math.ceil(seconds / 60);
  return minutes === 1 ? "a minute" : `${minutes} minutes`;
}
