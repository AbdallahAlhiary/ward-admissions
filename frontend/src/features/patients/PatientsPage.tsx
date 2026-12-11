import { useCallback, useState } from "react";
import { Link } from "react-router";
import { useAdmissions } from "../../api/queries";
import { can } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { daysBetween, hospitalToday } from "../../lib/format";
import { ButtonLink, EmptyState, PageHeader, Panel } from "../../ui/components";
import { IconBed, IconSearch, IconUserPlus } from "../../ui/icons";
import { QueryState } from "../../ui/QueryState";
import { describePatient, PatientSearch } from "./PatientSearch";

export function PatientsPage() {
  const me = useMe();
  const [query, setQuery] = useState("");
  const onQuery = useCallback((q: string) => setQuery(q), []);
  return (
    <div className="page">
      <PageHeader
        title="Patients"
        description="Search the register by name or hospital number. Opening a record is logged in the audit trail."
        actions={
          can.registerPatients(me) && (
            <ButtonLink to="/patients/new" variant="primary" icon={<IconUserPlus size={16} />}>
              Register a patient
            </ButtonLink>
          )
        }
      />
      <Panel>
        <PatientSearch autoFocus onQuery={onQuery}>
          {(results, q) =>
            results.length === 0 ? (
              <EmptyState compact icon={<IconSearch />} title={`No patient matches "${q}"`}>
                Every word must match part of the name, or give the full hospital number.
              </EmptyState>
            ) : (
              <div className="table-wrap">
                <table className="table stacked">
                  <caption className="visually-hidden">Search results</caption>
                  <thead>
                    <tr>
                      <th scope="col">Name</th>
                      <th scope="col">Hospital number</th>
                      <th scope="col">Born</th>
                    </tr>
                  </thead>
                  <tbody>
                    {results.map((p) => (
                      <tr key={p.id}>
                        <td data-label="Name">
                          <Link className="primary-cell" to={`/patients/${p.id}`}>
                            {p.givenName} {p.familyName}
                          </Link>
                        </td>
                        <td data-label="Hospital number" className="mono">
                          {p.hospitalNumber}
                        </td>
                        <td data-label="Born">{describePatient(p)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                {results.length === 20 && <p className="subtle" style={{ padding: "var(--space-3) var(--space-4)" }}>Showing the first 20 matches. Add more of the name to narrow the search.</p>}
              </div>
            )
          }
        </PatientSearch>
      </Panel>
      {query.length < 2 && <OnTheWards />}
    </div>
  );
}

/** Before a search: the patients currently admitted on the wards this person works on, by bed. */
function OnTheWards() {
  const admissions = useAdmissions();
  const today = hospitalToday();
  return (
    <Panel title="In a bed now" flush>
      <QueryState query={admissions} loadingLabel="Loading admitted patients" rows={4}>
        {(items) =>
          items.length === 0 ? (
            <EmptyState compact icon={<IconBed />} title="Nobody is admitted on your wards">
              Search above to find anyone else on the register.
            </EmptyState>
          ) : (
            <ul className="inpatients">
              {[...items]
                .sort((a, b) => a.ward.localeCompare(b.ward) || a.bed.localeCompare(b.bed, undefined, { numeric: true }))
                .map((a) => (
                  <li key={a.id}>
                    <span className="bed-chip">
                      Bed {a.bed}
                      <small>{a.ward}</small>
                    </span>
                    <span className="inpatient-name">
                      <Link to={`/admissions/${a.id}`}>{a.patientName}</Link>
                      <span className="mono subtle">{a.hospitalNumber}</span>
                    </span>
                    <span className="subtle tabular">day {daysBetween(a.admittedAt.slice(0, 10), today) + 1}</span>
                  </li>
                ))}
            </ul>
          )
        }
      </QueryState>
    </Panel>
  );
}
