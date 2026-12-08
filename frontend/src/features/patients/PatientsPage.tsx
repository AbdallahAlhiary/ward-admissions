import { Link } from "react-router";
import { can } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { ButtonLink, EmptyState, PageHeader, Panel } from "../../ui/components";
import { IconSearch, IconUserPlus } from "../../ui/icons";
import { describePatient, PatientSearch } from "./PatientSearch";

export function PatientsPage() {
  const me = useMe();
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
        <PatientSearch autoFocus>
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
    </div>
  );
}
