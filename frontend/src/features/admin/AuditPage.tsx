// The audit trail as administrators see it: who did what and when. Clinical details are redacted by the server
// for this role (the entry says so); sign-ins, staff and layout changes are shown in full.
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { api } from "../../api/generated";
import { keys } from "../../api/queries";
import { addDays, formatDateTime, fromLocalInput, hospitalToday, titleCase } from "../../lib/format";
import { Badge, Button, Field, Input, PageHeader, Panel, Select } from "../../ui/components";
import { IconChevronLeft, IconChevronRight } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";

// The AuditAction values of the backend, grouped as the filter shows them.
const ACTIONS = [
  "PATIENT_REGISTERED",
  "PATIENT_DETAILS_CHANGED",
  "PATIENT_RECORD_VIEWED",
  "PATIENT_ADMITTED",
  "PATIENT_TRANSFERRED",
  "EXPECTED_DISCHARGE_CHANGED",
  "ATTENDING_DOCTOR_CHANGED",
  "PATIENT_DISCHARGED",
  "PROCEDURE_ORDERED",
  "PROCEDURE_COMPLETED",
  "PROCEDURE_CANCELLED",
  "WARD_CREATED",
  "ROOM_CREATED",
  "BED_CREATED",
  "BED_TAKEN_OUT_OF_SERVICE",
  "BED_RETURNED_TO_SERVICE",
  "STAFF_CREATED",
  "STAFF_DEACTIVATED",
  "STAFF_ASSIGNED_TO_WARD",
  "STAFF_UNASSIGNED_FROM_WARD",
  "PROCEDURE_TYPE_DEFINED",
  "PROCEDURE_TYPE_RETIRED",
  "ACCESS_DENIED",
  "LOGIN_SUCCEEDED",
  "LOGIN_FAILED",
  "LOGIN_THROTTLED",
  "LOGOUT",
  "SESSION_EXPIRED",
  "PASSWORD_CHANGED",
  "PASSWORD_RESET",
  "DEMO_RESET",
] as const;

const SUBJECTS: Record<string, string> = {
  patient: "Patient",
  admission: "Admission",
  procedureOrder: "Procedure order",
  procedureType: "Procedure type",
  ward: "Ward",
  room: "Room",
  bed: "Bed",
  staff: "Staff account",
  demo: "Demo data",
};

const SIZE = 25;

export function AuditPage() {
  const today = hospitalToday();
  const [action, setAction] = useState<(typeof ACTIONS)[number] | "">("");
  const [from, setFrom] = useState(addDays(today, -6));
  const [to, setTo] = useState(today);
  const [page, setPage] = useState(0);
  const filters = { action, from, to, page };

  const audit = useQuery({
    queryKey: keys.audit(filters),
    queryFn: ({ signal }) =>
      api.auditTrail(
        {
          ...(action ? { action } : {}),
          // Whole days in hospital time, converted to instants for the server.
          ...(from ? { from: fromLocalInput(`${from}T00:00`) } : {}),
          ...(to ? { to: fromLocalInput(`${addDays(to, 1)}T00:00`) } : {}),
          page,
          size: SIZE,
          sort: "desc",
        },
        { signal },
      ),
    placeholderData: keepPreviousData,
  });

  return (
    <div className="page">
      <PageHeader title="Audit trail" description="Every sign-in, change and record view, newest first. Entries cannot be edited or deleted." />
      <div className="toolbar">
        <Field label="Action">
          {(p) => (
            <Select
              {...p}
              value={action}
              onChange={(e) => {
                setAction(e.target.value as (typeof ACTIONS)[number] | "");
                setPage(0);
              }}
            >
              <option value="">All actions</option>
              {ACTIONS.map((a) => (
                <option key={a} value={a}>
                  {titleCase(a)}
                </option>
              ))}
            </Select>
          )}
        </Field>
        <Field label="From">
          {(p) => <Input {...p} type="date" max={today} value={from} onChange={(e) => { setFrom(e.target.value); setPage(0); }} />}
        </Field>
        <Field label="To">
          {(p) => <Input {...p} type="date" max={today} value={to} onChange={(e) => { setTo(e.target.value); setPage(0); }} />}
        </Field>
      </div>
      <Panel flush>
        <QueryState query={audit} loadingLabel="Loading the audit trail">
          {(result) => (
            <>
              {result.items.length === 0 ? (
                <p className="muted" style={{ padding: "var(--space-5)" }}>
                  No entries match these filters.
                </p>
              ) : (
                <div className="table-wrap" tabIndex={0} role="group" aria-label="Audit trail">
                  <table className="table stacked">
                    <thead>
                      <tr>
                        <th scope="col">When</th>
                        <th scope="col">Who</th>
                        <th scope="col">Action</th>
                        <th scope="col">Subject</th>
                        <th scope="col">Details</th>
                      </tr>
                    </thead>
                    <tbody>
                      {result.items.map((e) => (
                        <tr key={e.sequence}>
                          <td data-label="When" className="tabular">
                            {formatDateTime(e.occurredAt)}
                          </td>
                          <td data-label="Who" className="mono">
                            {e.actor}
                          </td>
                          <td data-label="Action">
                            {e.action === "ACCESS_DENIED" || e.action === "LOGIN_FAILED" || e.action === "LOGIN_THROTTLED" ? (
                              <Badge tone="danger">{titleCase(e.action)}</Badge>
                            ) : (
                              titleCase(e.action)
                            )}
                          </td>
                          <td data-label="Subject">{SUBJECTS[e.subjectType] ?? titleCase(e.subjectType)}</td>
                          <td data-label="Details">
                            {e.redacted ? (
                              <span className="subtle">Clinical details hidden</span>
                            ) : (
                              <span className="subtle">
                                {Object.entries(e.details)
                                  .map(([k, v]) => `${k}: ${v}`)
                                  .join(" · ") || "—"}
                              </span>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
              <div className="pagination">
                <span className="tabular">
                  {result.total === 0 ? "0 entries" : `${result.page * result.size + 1}–${Math.min(result.total, (result.page + 1) * result.size)} of ${result.total}`}
                </span>
                <div className="row">
                  <Button size="sm" icon={<IconChevronLeft size={14} />} disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
                    Newer
                  </Button>
                  <Button size="sm" disabled={(page + 1) * SIZE >= result.total} onClick={() => setPage((p) => p + 1)}>
                    Older <IconChevronRight size={14} />
                  </Button>
                </div>
              </div>
            </>
          )}
        </QueryState>
      </Panel>
    </div>
  );
}
