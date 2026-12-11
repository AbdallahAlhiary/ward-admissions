// Registration. The server looks for someone with the same name (ignoring case, accents and spacing) and date of
// birth; if it finds one it refuses with POSSIBLE_DUPLICATE_PATIENT and names their hospital numbers. The form
// then shows those patients and asks the user to open the existing record or confirm this is a different person.
import { useQueries } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { api } from "../../api/generated";
import type { ApiError } from "../../api/http";
import { fieldErrors, isProblem } from "../../api/errors";
import { affected } from "../../api/queries";
import { useAction } from "../../api/useAction";
import { isDoctor } from "../../auth/permissions";
import { useMe } from "../../auth/session";
import { hospitalToday } from "../../lib/format";
import { ActionError } from "../../ui/ActionError";
import { Alert, Button, Field, Input, PageHeader, Panel, Select } from "../../ui/components";
import { useToast } from "../../ui/Toasts";
import { describePatient } from "./PatientSearch";

interface Form {
  givenName: string;
  familyName: string;
  dateOfBirth: string;
  sex: string;
  phone: string;
}

export function validatePatient(f: Form, today = hospitalToday()): Record<string, string> {
  const e: Record<string, string> = {};
  if (!f.givenName.trim()) e.givenName = "Enter the given name";
  if (!f.familyName.trim()) e.familyName = "Enter the family name";
  if (!f.dateOfBirth) e.dateOfBirth = "Enter the date of birth";
  else if (f.dateOfBirth > today) e.dateOfBirth = "The date of birth cannot be in the future";
  else if (f.dateOfBirth < "1900-01-01") e.dateOfBirth = "Check the year";
  if (!f.sex) e.sex = "Choose one";
  // The same rule as the server, so the form never accepts what the API will refuse.
  if (f.phone.trim() && !/^\+?[0-9][0-9 -]{6,18}[0-9]$/.test(f.phone.trim())) e.phone = "8 to 20 digits; spaces, hyphens and a leading + are allowed";
  return e;
}

export function RegisterPatientPage() {
  const me = useMe();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const toast = useToast();
  const [form, setForm] = useState<Form>({ givenName: "", familyName: "", dateOfBirth: "", sex: "", phone: "" });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [confirmedDifferent, setConfirmedDifferent] = useState(false);
  const thenAdmit = params.get("then") === "admit" && isDoctor(me);

  const register = useAction({
    run: (body: Form & { confirmedNotDuplicate: boolean }, key) =>
      api.register(
        {
          givenName: body.givenName.trim(),
          familyName: body.familyName.trim(),
          dateOfBirth: body.dateOfBirth,
          sex: body.sex as "FEMALE",
          ...(body.phone.trim() ? { phone: body.phone.trim() } : {}),
          confirmedNotDuplicate: body.confirmedNotDuplicate,
        },
        key,
      ),
    invalidates: affected.clinical,
    onSuccess: (created) => {
      toast(`${created.givenName} ${created.familyName} registered as ${created.hospitalNumber}.`);
      void navigate(thenAdmit ? `/admit?patient=${created.id}` : `/patients/${created.id}`, { replace: true });
    },
  });

  const duplicate = isProblem(register.error, "POSSIBLE_DUPLICATE_PATIENT");
  const numbers: string[] = duplicate && register.error ? ((register.error as ApiError).detail.match(/WA-[0-9]{7}-[0-9]/g) ?? []) : [];
  const matches = useQueries({
    queries: numbers.map((n) => ({
      queryKey: ["patients", "search", n],
      queryFn: ({ signal }: { signal: AbortSignal }) => api.search({ q: n }, { signal }),
    })),
  });

  const set = (key: keyof Form) => (e: { target: { value: string } }) => {
    setForm((f) => ({ ...f, [key]: e.target.value }));
    if (key !== "phone") setConfirmedDifferent(false);
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const found = validatePatient(form);
    setErrors(found);
    if (Object.keys(found).length) {
      document.getElementById(`field-${Object.keys(found)[0]}`)?.focus();
      return;
    }
    register.submit({ ...form, confirmedNotDuplicate: confirmedDifferent });
  };

  const server = fieldErrors(register.error);
  const err = (k: keyof Form) => errors[k] ?? server[k];

  return (
    <div className="page" style={{ maxWidth: "76rem" }}>
      <PageHeader
        breadcrumb={<Link to="/patients">Patients</Link>}
        title="Register a patient"
        description="Use the details from the patient's identity document. A hospital number is assigned when you save."
      />
      <div className="grid grid-main-side">
        <Panel>
          <form className="form" onSubmit={onSubmit} noValidate>
            {duplicate ? (
              <Alert tone="warn" title="This patient may already be registered">
                <p>Someone with the same name and date of birth is already on the register:</p>
                <ul style={{ margin: "var(--space-2) 0", paddingLeft: "1.1rem" }}>
                  {numbers.map((n, i) => {
                    const p = matches[i]?.data?.find((m) => m.hospitalNumber === n);
                    return (
                      <li key={n}>
                        {p ? (
                          <>
                            <Link to={`/patients/${p.id}`}>
                              {p.givenName} {p.familyName}
                            </Link>{" "}
                            · <span className="mono">{n}</span> · {describePatient(p)}
                          </>
                        ) : (
                          <span className="mono">{n}</span>
                        )}
                      </li>
                    );
                  })}
                </ul>
                <p>Open the existing record if it is the same person. Register again only if it is someone else.</p>
                <label className="check" style={{ marginTop: "var(--space-2)" }}>
                  <input type="checkbox" checked={confirmedDifferent} onChange={(e) => setConfirmedDifferent(e.target.checked)} />
                  <span>I have checked: this is a different person</span>
                </label>
              </Alert>
            ) : (
              <ActionError error={isProblem(register.error, "VALIDATION_FAILED") ? null : register.error} onRetry={() => register.submit({ ...form, confirmedNotDuplicate: confirmedDifferent })} />
            )}
            <div className="form-grid">
              <Field label="Given name" id="field-givenName" error={err("givenName")}>
                {(p) => <Input {...p} autoComplete="off" maxLength={200} value={form.givenName} onChange={set("givenName")} />}
              </Field>
              <Field label="Family name" id="field-familyName" error={err("familyName")}>
                {(p) => <Input {...p} autoComplete="off" maxLength={200} value={form.familyName} onChange={set("familyName")} />}
              </Field>
              <Field label="Date of birth" id="field-dateOfBirth" error={err("dateOfBirth")}>
                {(p) => <Input {...p} type="date" max={hospitalToday()} min="1900-01-01" value={form.dateOfBirth} onChange={set("dateOfBirth")} />}
              </Field>
              <Field label="Sex" id="field-sex" error={err("sex")}>
                {(p) => (
                  <Select {...p} value={form.sex} onChange={set("sex")}>
                    <option value="">Choose</option>
                    <option value="FEMALE">Female</option>
                    <option value="MALE">Male</option>
                    <option value="OTHER">Other</option>
                    <option value="UNKNOWN">Not recorded</option>
                  </Select>
                )}
              </Field>
              <Field label="Phone" optional hint="Fictional numbers only in this demo." id="field-phone" error={err("phone")}>
                {(p) => <Input {...p} type="tel" autoComplete="off" maxLength={40} value={form.phone} onChange={set("phone")} />}
              </Field>
            </div>
            <div className="form-actions">
              <Button onClick={() => void navigate(-1)} disabled={register.busy}>
                Cancel
              </Button>
              <Button type="submit" variant="primary" busy={register.busy} disabled={duplicate && !confirmedDifferent}>
                {thenAdmit ? "Register and continue to admission" : "Register patient"}
              </Button>
            </div>
          </form>
        </Panel>
        <aside className="panel side-notes" aria-label="About registration">
          <h2 className="side-notes-title">What happens when you save</h2>
          <ol>
            <li>The register is checked for someone with the same name and date of birth. If there is a match, you choose between the existing record and a new one.</li>
            <li>
              The patient gets a hospital number such as <span className="mono">WA-0000012-3</span>. It stays with them for every admission.
            </li>
            <li>{thenAdmit ? "You continue straight to the admission, with this patient already chosen." : "Their record opens, ready for an admission."}</li>
          </ol>
        </aside>
      </div>
    </div>
  );
}
