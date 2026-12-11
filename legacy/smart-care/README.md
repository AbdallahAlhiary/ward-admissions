# Smart Care (original submission)

This is the console application I submitted for the Advanced Programming module
(HTU, 2025/26 semester 2). It is kept here unchanged so the rest of the
repository can be compared against where the project started.

- `src/main/java/AbCode`: the 17 application classes, as submitted.
- `src/test/java/AbCode/SmartCareTest.java`: the 9 JUnit 5 test cases from the
  submission's test plan.
- `docs/class-diagram.png`: the UML class diagram from the design activity.
- `ORIGINAL-SHA256SUMS`: SHA-256 of every submitted `.java` file. The
  `verifyOriginalSources` task fails the build if any file changes.

This directory is excluded from the repository's MIT licence; see
[`NOTICE`](NOTICE).

The only new file is `build.gradle.kts`, because the original was built and
tested inside Eclipse with no build tool.

```
./gradlew :legacy:smart-care:check      # original tests + checksum check
./gradlew :legacy:smart-care:run --console=plain   # starts the interactive console menu
```

Known defects in this version (double admissions, unchecked dates, unescaped
XML, no persistence, no authentication) are recorded in
[`docs/legacy-audit.md`](../../docs/legacy-audit.md). They are fixed in the new
application, not here.
