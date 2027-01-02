# Build from source

`main` carries the next development version as `-SNAPSHOT` (currently `0.4.0-SNAPSHOT`), so a local build can be
told apart from a release.

Build with JDK 11 (the reference). JDK 12-19 work as well. The build enforces `11 <= JDK < 20` at `validate`,
because the agent and the demo are compiled for Java 7 (`--release 7`) and JDK 20 removed that. If `JAVA_HOME`
points at another JDK, Maven stops early with a hint instead of a compiler error:

```bat
set JAVA_HOME=C:\path\to\jdk-11
mvnw.cmd clean verify
```

Without a JDK 11-19 on the machine, the pinned build container (JDK 11, Maven 3.10.2 and Xvfb for the window
tests) runs the same build:

```bat
docker build -f build.Dockerfile -t swingpilot-build .
docker run --rm -v "%CD%:/workspace" -v swingpilot-m2:/root/.m2 swingpilot-build
```

On Linux or macOS use `-v "$PWD:/workspace"` instead of `%CD%`.

If Maven itself runs on JDK 20 or newer, keep `JAVA_HOME` there and select a JDK 11 toolchain with
`-Pjdk11-toolchain`; see [Building with a JDK 11 toolchain](build-toolchain.md). The release workflow still
uses JDK 11 directly.

The normal build skips the contract tests; `contract-tests/run.ps1` and `run.sh` start the demo and pass
`-Dcontract.skip=false`.

The Spring compatibility matrix (from 0.4.0) is not part of the Maven reactor. `spring-tests/run.ps1` and `run.sh` download
the selected Spring version (3.2, 4.3, 5.3 or 6.2) into a temporary directory, compile the small XML/annotation
demo with the target JDK and start it with the agent on Java 7, 8 or 17. They check context discovery, bean
listing and opening screens, and keep Spring out of the published artifacts. See
[spring-tests/README.md](../spring-tests/README.md) and [Compatibility](compatibility.md#spring). CI runs each
combination in its own `spring` matrix job.

Without a display, `mvnw -Pheadless verify` runs the unit tests only; `-Dtest.laf=...` selects another look and
feel for the window tests and `-Dsurefire.jvmArgs=-Dsun.java2d.uiScale=1.5` runs the window tests with 150 %
display scaling (CI does this on Windows with the Windows look and feel). Failed window tests write screenshots
of the showing windows and the screen to `swingpilot-agent/target/ui-failure-screenshots`.

This produces:

| File | Java | Purpose |
|---|---|---|
| `swingpilot-agent/target/swingpilot-agent.jar` | 7 | Java agent and library for the target app |
| `swingpilot-mcp/target/swingpilot.jar` | 11 | MCP server and replay CLI |
| `swingpilot-maven-plugin/target/swingpilot-maven-plugin-<version>.jar` | 8 | Maven plugin (from 0.4.0; bundles the matching agent and MCP server jars) |
| `examples/swing-demo/target/swing-demo.jar` | 7 | Demo app |

The Maven plugin's integration tests run `swingpilot:help` and `swingpilot:run` against the sample projects in
`swingpilot-maven-plugin/src/it` during `verify`, including a multi-module project and explicit `javaHome`
selection. CI runs `swingpilot:run` with Maven on Java 17 against a Java 7 sample, selecting the application JDK
with `javaHome` and with a Maven toolchain.
