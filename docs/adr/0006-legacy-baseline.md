# 6. Keep the original submission as a checked baseline

Status: accepted, 2026-12-07

## Decision

The 18 submitted `.java` files live in `legacy/smart-care` byte-for-byte,
including CRLF line endings (`.gitattributes` disables normalisation there). A
Gradle task compares them with SHA-256 sums taken from the submitted files and
fails the build on any difference. The original 9 JUnit tests run in CI.

## Consequences

The repository shows where the project started, and the comparison can't drift.
Defects in the original are documented, not fixed, in the legacy module.
