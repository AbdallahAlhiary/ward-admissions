# 8. Access model: roles plus care relationships

Status: accepted (Stage 2)

## Context

The brief separates operational administration from clinical work. Doctors and
nurses may see patients "only within their authorized responsibilities". Hiding
buttons in the UI is not a control.

## Decision

Access is decided on the server for every call, from three facts loaded inside
the transaction: the staff member's role and active flag, their ward
assignments, and the patient's care context (the current ward, the current
attending doctor, and every doctor who has attended them).

| | View record | Direct care (plan, discharge, order, cancel) | Transfer | Record procedures |
| --- | --- | --- | --- | --- |
| Administrator | never | never | never | never |
| Attending doctor | yes, also after discharge | while admitted | while admitted | while admitted |
| Doctor assigned to the patient's current ward | yes | yes | yes | yes |
| Doctor who attended an earlier admission | yes (history) | no | no | no |
| Nurse assigned to the patient's current ward | yes | no | yes | yes |
| Any other staff | no | no | no | no |

A patient who has been registered but never admitted has no clinical record
and no care team yet. Any doctor or nurse may open that registration and
correct it (the same demographics they can already find by search); the table
applies from the first admission on. Administrators see neither.

Role-only permissions: doctors admit; doctors and nurses register and search
patients (demographics only); administrators manage staff, wards, beds and the
catalogue; administrators and the ward's nurses take beds out of service.

The rules are one class, `ClinicalAccessPolicy`, tested as a table
(`ClinicalAccessPolicyTest`). Services call it through `CareAccess`.

## Consequences

- Moving a patient to another ward moves the nursing access with them.
  Unassigning a nurse from a ward ends their access at once, because
  assignments are read on every request.
- Reads that return patient data are filtered by the same policy. On the bed
  board, an administrator or another ward's nurse sees which beds are occupied,
  but not by whom.
- A refused request is audited with the action and the patient id, but the
  error message returned to the client names only the action.
- A discharged admission returns `ADMISSION_NOT_ACTIVE` to someone who can
  still read it, and a plain refusal to anyone else, so the error does not
  reveal that the patient was ever there.
- There is no "break glass" emergency access. If it is ever needed, it should be
  a separate, time-limited, heavily audited grant rather than a widening of
  these rules.
