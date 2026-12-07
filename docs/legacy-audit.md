# Smart Care: what the original does and doesn't do

Findings from running the original submission (`legacy/smart-care`) on
Java 21, December 2026. Each item was reproduced by calling the original
`HospitalProxy` directly or by driving the console menu with scripted input.

**What works:** the 9 original JUnit tests pass (also in random order and one
at a time). Admin, nurse and doctor menus complete the main flow: set up a
section, room and procedure, register a patient, admit, order a procedure,
mark it done, write a report and save the data files. The proxy refuses
operations outside a role (a nurse can't add a doctor, an admin can't admit).

**Defects** (left in place in the legacy module, fixed in the new system):

| Area | Observed |
| --- | --- |
| Admissions | The same patient was admitted three times across two rooms. An end date before the start date, and the date 40/13/2026, were accepted. An admission was "extended" to a date before it started |
| Rooms | Capacities of 0 and -3 were accepted. "Private" with capacity 4 was accepted |
| Procedures | The same procedure could be added twice. It could be marked done after discharge, and twice |
| Identity | No login. The role is a menu choice, a doctor types any doctor ID, and the report author is free text |
| Reports | XML is concatenated without escaping, so a name containing `&` produced a file an XML parser rejects. "Rooms" and "sections" reports are identical |
| Persistence | Data is written to text files but never read back, so a restart loses everything |
| Input | A letter typed at a number prompt, or end of input, ends the program with an exception |
| Workflow | Admission IDs are never shown to doctors or nurses, so they can't find the admission they need |
