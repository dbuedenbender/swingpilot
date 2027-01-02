# Contributing

## Build

- JDK 11 is the reference for the build and the tests; JDK 12-19 work too. `--release 7` only works up to JDK 19,
  so newer JDKs cannot build the agent. The parent POM enforces `11 <= JDK < 20` in `validate` and fails with a
  message that points at the build container, rather than letting `javac` fail later.
- `mvnw.cmd clean verify` (Windows) or `./mvnw clean verify` builds all modules and runs the tests and the
  coverage gates. If Maven runs on JDK 20+, use a JDK 11 toolchain: `./mvnw -Pjdk11-toolchain clean verify`
  (see [Build with a JDK 11 toolchain](docs/build-toolchain.md)).
- Without a display: `./mvnw -Pheadless verify` runs the unit tests only (the window tests are tagged `UiTest`)
  and uses a lower coverage gate. `-Dtest.laf=javax.swing.plaf.nimbus.NimbusLookAndFeel` runs the window tests
  with another look and feel.
- SpotBugs runs in `verify` (`-Dspotbugs.skip=true` to skip it). `./mvnw -Psbom package` writes the CycloneDX
  SBOM to `target/bom.json`; the release workflow attaches it and attests the jars.
- Without a local JDK 11-19, the pinned container runs the same build (JDK 11, Maven 3.10.2, Xvfb for the
  window tests): `docker build -f build.Dockerfile -t swingpilot-build .`, then
  `docker run --rm -v "%CD%:/workspace" -v swingpilot-m2:/root/.m2 swingpilot-build` on Windows or
  `docker run --rm -v "$PWD:/workspace" -v swingpilot-m2:/root/.m2 swingpilot-build` on Linux/macOS.
  Keep the Maven version in `build.Dockerfile` in sync with `.mvn/wrapper/maven-wrapper.properties`.
- The agent and the demo must stay on Java 7: no lambdas, no streams, no `java.util.Base64`, no APIs from
  Java 8 or later. The compiler checks this through `--release 7`. Agent tests use JUnit 4 and are compiled
  for Java 7 as well.
- The MCP server and its tests use Java 11 and JUnit 5.
- The Maven plugin (`swingpilot-maven-plugin`) and its tests use Java 8 and JUnit 5; its integration tests in
  `src/it` run during `verify` and invoke `swingpilot:help`, `swingpilot:run`, `swingpilot:setup` and
  `swingpilot:uninstall` against sample projects with an isolated user home.
- The agent tests open real windows (`*UiTest`), so the build needs a display: the desktop on Windows,
  `xvfb-run ./mvnw verify` on Linux. Test windows appear for a few seconds. `-Pheadless` excludes the window
  tests and uses the unit-test coverage gate instead. CI runs the window tests on Windows with the Windows look
  and feel at 100 % and 150 % display scaling (`sun.java2d.uiScale=1.5`); when a test fails, the Surefire
  listener writes screenshots of the showing windows and the screen to
  `swingpilot-agent/target/ui-failure-screenshots` (uploaded as a CI artifact), locally too.

## Contract tests

`contract-tests` checks the agent from the outside, over HTTP only, against the demo running on a Java 7 JVM:
auth, Host and Origin checks, read-only mode, POST for actions, body limit, deny list, error codes, ambiguous
selectors and basic actions. Afterwards the plans in `examples/plans` are replayed. The normal build skips these
tests (`-Dcontract.skip=true`); the runner starts two demo instances (one with `token=auto` and
`swingpilot.deny=text=Exit`, one read-only), runs the tests with `-Dcontract.skip=false` and stops the demos again:

```bat
set JAVA_HOME=C:\path\to\jdk-11
powershell -File contract-tests\run.ps1 -Java7Home C:\path\to\jdk1.7
```

On Linux: `JAVA7_HOME=/path/to/jdk7 xvfb-run -a bash contract-tests/run.sh`. CI runs the same script
(`.github/workflows/build.yml`).

## Attach compatibility tests

`attach-tests` checks loading the agent into an already running JVM through the Attach API. `AttachAgent.java` is
the small Java 11+ driver (single-file source launch); `run.ps1` and `run.sh` start the demo without an agent on
Java 7/8/21, attach from JDK 11/17/21 and verify `/health` and the main window. They need a display (Windows
desktop or `xvfb-run` on Linux) and print a Markdown table:

```bat
powershell -File attach-tests\run.ps1 -Attach "11=C:\jdk-11;17=C:\jdk-17;21=C:\jdk-21" -Target "7=C:\zulu7;8=C:\zulu8;21=C:\zulu21"
```

On Linux: `bash attach-tests/run.sh --attach 11=/opt/jdk-11 ... --target 7=/opt/zulu7 ...`. CI runs both in
the `attach` job. The results, the Java 7/8 `AgentLoadException: 0` quirk, the Java 21 dynamic-agent warning and
the OpenWebStart result are documented in [Compatibility](docs/compatibility.md#attaching-to-a-running-jvm); update
that table when the matrix or the agent changes.

## Code

- Every Java file starts with the Apache header. Files taken over from FxPilot say so in the line after the
  copyright. `LicenseHeadersTest` checks both.
- Error responses carry a stable code from `Codes`. Do not change existing codes; add new ones.

## Security fixes and FxPilot

SwingPilot started from FxPilot 1.1.1 and is developed separately from it. Auth, loopback checks, read-only
mode and the deny list exist in both projects. When you fix a security problem here, check whether FxPilot
has the same problem, and the other way round. Changes are not ported automatically. See [SECURITY.md](SECURITY.md).
