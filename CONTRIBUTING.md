# Contributing

## Build

- JDK 11 is the reference for the build and the tests; JDK 12-19 work too. `--release 7` only works up to JDK 19,
  so newer JDKs cannot build the agent. The parent POM enforces `11 <= JDK < 20` in `validate` and fails with a
  message that points at the build container, rather than letting `javac` fail later.
- `mvnw.cmd clean verify` (Windows) or `./mvnw clean verify` builds all modules and runs the tests and the
  coverage gates. If Maven runs on JDK 20+, use a JDK 11 toolchain: `./mvnw -Pjdk11-toolchain clean verify`
  (see [Build with a JDK 11 toolchain](docs/build-toolchain.md)).
- Without a display: `./mvnw -Pheadless verify` runs the unit tests only (the window tests are tagged `UiTest`)
  and uses a lower coverage gate for the agent. In the MCP module the profile skips `UserRecordingDemoTest`, which
  starts the demo with its windows. `-Dtest.laf=javax.swing.plaf.nimbus.NimbusLookAndFeel` runs the window tests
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
- The agent tests open real windows (`*UiTest`), so the build needs a display: the desktop on Windows,
  `xvfb-run ./mvnw verify` on Linux. Test windows appear for a few seconds. `-Pheadless` excludes the window
  tests and uses the unit-test coverage gate instead.
- Two builds of the same commit with the same JDK must produce identical jars. The timestamp in the jars is
  `project.build.outputTimestamp` in `pom.xml`; the `build` job builds twice and compares the bytes.
- `node --test .github/node-launchers.test.js` tests the launchers of the Claude Code plugin (`plugins/`) and the
  MCPB bundle (`mcpb/`) against a local HTTP server. Set `SWINGPILOT_TEST_JAR` to a built `swingpilot.jar` to start
  the real server as well.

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

## Code

- Every Java file starts with the Apache header. Files taken over from FxPilot say so in the line after the
  copyright. `LicenseHeadersTest` checks both.
- Error responses carry a stable code from `Codes`. Do not change existing codes; add new ones.

## Security fixes and FxPilot

SwingPilot started from FxPilot 1.1.1 and is developed separately from it. Auth, loopback checks, read-only
mode and the deny list exist in both projects. When you fix a security problem here, check whether FxPilot
has the same problem, and the other way round. Changes are not ported automatically. See [SECURITY.md](SECURITY.md).
