# Business rules

Every rule the core enforces, the error a client gets when it is broken, and
where it is tested. Error codes are the `code()` of the typed exception.

## Patients

| Rule | Error | Test |
| --- | --- | --- |
| Given name, family name, date of birth and sex are required. Names are at most 100 characters, with whitespace collapsed and control characters refused | `VALIDATION_FAILED` (all fields at once) | `PatientDomainTest` |
| Date of birth is not in the future and is within 130 years | `VALIDATION_FAILED` | `PatientDomainTest` |
| A phone number, if given, looks like one | `VALIDATION_FAILED` | `PatientDomainTest` |
| A patient with the same name (ignoring case, accents, punctuation, spacing) and birth date is a probable duplicate. Registering one needs explicit confirmation | `POSSIBLE_DUPLICATE_PATIENT` | `PatientServiceTest` |
| Hospital numbers are issued in sequence and carry a Luhn check digit, so single-digit typos and most swaps are rejected | `VALIDATION_FAILED` | `PatientDomainTest` |
| Search needs two letters or a hospital number and returns at most 20 results, demographics only | `VALIDATION_FAILED` | `PatientServiceTest` |

## Wards, rooms and beds

| Rule | Error | Test |
| --- | --- | --- |
| Ward codes are unique; room names and bed labels are unique within a ward | `DUPLICATE_CODE` | `WardAdministrationServiceTest` |
| A bed goes out of service only with a reason, and only when empty | `VALIDATION_FAILED`, `BED_OCCUPIED` | `WardDomainTest`, `WardAdministrationServiceTest` |
| Taking out of service twice, or returning an in-service bed | `BED_ALREADY_OUT_OF_SERVICE`, `BED_ALREADY_IN_SERVICE` | `WardDomainTest` |
| Closed wards accept no new rooms, beds, assignments or admissions | `WARD_INACTIVE` | service code |

## Admissions

| Rule | Error | Test |
| --- | --- | --- |
| A patient has at most one active admission | `PATIENT_ALREADY_ADMITTED` | `AdmissionServiceTest`, `ConcurrentOperationsTest`, `SchemaConstraintsTest` |
| A bed holds one patient; the chosen bed must be free, in service and on the chosen ward | `BED_OCCUPIED`, `BED_OUT_OF_SERVICE`, `BED_NOT_IN_WARD` | same |
| Without a chosen bed, any free in-service bed on the ward is taken | `NO_FREE_BED` | `AdmissionServiceTest`, `ConcurrentOperationsTest` |
| The attending doctor is an active doctor | `ATTENDING_MUST_BE_ACTIVE_DOCTOR` | `AdmissionServiceTest` |
| A reason is given (500 characters max) | `VALIDATION_FAILED` | `AdmissionTest` |
| The planned discharge date is today or later (hospital local date) and within 365 days of admission | `VALIDATION_FAILED` | `AdmissionTest` |
| Admission, transfer and discharge times are the server's clock, never user input; a clock that went backwards is refused | (internal error) | `AdmissionTest` |
| A transfer moves to a different, free, in-service bed. The old stay ends and the new one starts at the same instant | `TRANSFER_TO_SAME_BED`, `BED_OCCUPIED`, `BED_OUT_OF_SERVICE` | `AdmissionTest`, `AdmissionServiceTest` |
| Changing the plan must change something | `EXPECTED_DISCHARGE_UNCHANGED`, `ATTENDING_UNCHANGED` | `AdmissionTest` |
| Discharge is refused while procedures are pending, unless the doctor asks to cancel them in the same step | `PENDING_PROCEDURES` | `AdmissionServiceTest` |
| A discharged admission never changes again | `ADMISSION_NOT_ACTIVE` | `AdmissionTest`, `AdmissionServiceTest` |

## Procedures

| Rule | Error | Test |
| --- | --- | --- |
| Orders are placed only for active admissions and from active catalogue entries | `ADMISSION_NOT_ACTIVE`, `PROCEDURE_TYPE_INACTIVE` | `ProcedureOrderTest`, `ProcedureServiceTest` |
| Due time is no more than 15 minutes in the past and at most 30 days ahead | `VALIDATION_FAILED` | `ProcedureOrderTest` |
| An order is completed or cancelled once; cancelling needs a reason | `PROCEDURE_NOT_PENDING`, `VALIDATION_FAILED` | `ProcedureOrderTest`, `ProcedureServiceTest` |
| Nothing is recorded on an order after discharge, even if the requests race | `ADMISSION_NOT_ACTIVE` / `STALE_VERSION` | `ProcedureServiceTest`, `ConcurrentOperationsTest` |
| The worklist shows pending orders on the nurse's wards: STAT, then URGENT, then ROUTINE, earliest due first, overdue flagged | | `ProcedureServiceTest` |

## Staff

| Rule | Error | Test |
| --- | --- | --- |
| Usernames are unique, 3-32 characters, lower case | `USERNAME_TAKEN`, `VALIDATION_FAILED` | `StaffMemberTest`, `StaffAdministrationServiceTest` |
| Administrators have no ward assignments | `WARD_ASSIGNMENT_ROLE` | `StaffMemberTest` |
| A doctor attending admitted patients cannot be deactivated until they are handed over | `STAFF_HAS_ACTIVE_PATIENTS` | `StaffAdministrationServiceTest` |
| An administrator cannot deactivate their own account | `SELF_DEACTIVATION` | `StaffAdministrationServiceTest` |
| A deactivated account can do nothing | `ACCESS_DENIED` | `StaffAdministrationServiceTest` |
| Passwords: 12-64 characters, at most 72 bytes, no control characters, at least 4 different characters, not containing the username | `VALIDATION_FAILED` | `AuthenticationApiTest` |
| A password set by an administrator must be changed before anything else | `PASSWORD_CHANGE_REQUIRED` | `AuthenticationApiTest` |
| Administrators change their own password with the current one, not by reset | `SELF_PASSWORD_RESET` | `StaffAdministrationServiceTest` |
| Demo accounts cannot have their password changed or reset, or be deactivated | `ACCOUNT_MANAGED_BY_ENVIRONMENT` | `DemoApiTest` |
| The demo can be reset on request at most every 5 minutes | `DEMO_RESET_TOO_SOON` | `DemoApiTest` |
| The first administrator is created once, from startup settings, with a temporary password | | `StaffAdministrationServiceTest` |

## Across everything

| Rule | Error | Test |
| --- | --- | --- |
| An edit based on an old version is refused | `STALE_VERSION` | `ConcurrentOperationsTest` and service tests |
| A repeated request with the same key acts once and returns the first result | | `AdmissionServiceTest`, `ConcurrentOperationsTest` |
| A key reused for a different request is refused | `IDEMPOTENCY_KEY_REUSED` | `AdmissionServiceTest`, `PatientServiceTest` |
| If any step fails, nothing is stored: not the change, its audit event or the idempotency claim | | `AdmissionServiceTest$Failures` |
| Every change and every patient-record view is audited. Refusals are audited even though the change rolled back | | service tests |
| Audit details are short structured values. Free-text notes and changed values are not copied | | `AuditEventTest`, `PatientServiceTest` |
| Who may do what to which patient | `ACCESS_DENIED` | `ClinicalAccessPolicyTest`, service tests, `AuthorizationMatrixApiTest` |
| Ids and fields edited in a request cannot reach another user's records | `ACCESS_DENIED`, rule codes | `RecordBoundariesApiTest` |
| Sign-in failures are throttled per username, per address and per both | `LOGIN_THROTTLED` | `LoginThrottlingApiTest` |
