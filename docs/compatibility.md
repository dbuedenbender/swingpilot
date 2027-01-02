# Compatibility

The version numbers here name 0.3.0, the latest release. Hot reload, Spring support, attaching and the Maven
plugin are *from 0.4.0*, the unreleased next release; builds from `main` report `0.4.0-SNAPSHOT`.

Tested and expected environments. “Tested” means covered by CI or the contract runner; other combinations are
supported but not continuously verified.

## Java

| Component | Java | Notes |
|---|---|---|
| Agent / demo | 7+ | Compiled with `--release 7`; CI uses a Java 7 runtime for the contract job |
| MCP server | 11+ | Uses `java.net.http` and `java.nio.file` |
| Maven plugin (from 0.4.0) | 8+ | Compiled with `--release 8`; `mvn swingpilot:help` is tested with Maven on Java 8, 11 and 21; `mvn swingpilot:run` compiles and starts the demo and a multi-module sample project and can run the application on a separate JDK chosen by `javaHome` or a Maven toolchain (tested with Maven on Java 17 starting a Java 7 sample) |
| Build | 11–19 | Enforced by `maven-enforcer-plugin`; JDK 20+ cannot compile for 7. With `-Pjdk11-toolchain` Maven may run on 20+ while the compiler uses a JDK 11 toolchain; see [Build with a JDK 11 toolchain](build-toolchain.md) |

## Hot reload on JetBrains Runtime (from 0.4.0)

Structural class changes (new or removed methods and fields, new lambdas) are applied only when the application
runs on JetBrains Runtime started with `-XX:+AllowEnhancedClassRedefinition`. `swing_health` reports
`structuralChanges: true` only then; on every other JVM it is `false` and structural batches are rejected before
anything is changed, as described in [Applying changed classes](configuration.md#applying-changed-classes).

| Runtime | Flag | Structural changes | CI job |
|---|---|---|---|
| Java 7, 8, 21 (standard JVMs) | – | rejected before applying | `contract` |
| JetBrains Runtime 21.0.13.1 | `-XX:+AllowEnhancedClassRedefinition` | applied | `jbr-hotreload` |

The `jbr-hotreload` job downloads the pinned JetBrains Runtime 21.0.13.1 build 1163.136 for Linux x64
(`jbr-21.0.13.1-linux-x64-b1163.136.tar.gz`, SHA-256
`83386265609fe0d2d3cac26e06c99df83aadafa4ec78f7f4549e184a35882b64`), starts the demo with
`-XX:+AllowEnhancedClassRedefinition` and the agent, and verifies a new method, a new field and a new lambda
through `swing_hot_reload`.

Remaining limits: static initialisers do not run again for already loaded classes, so new static fields start
with their default value until application code sets them (existing instances likewise get the default for new
instance fields); and a structural batch that the JVM still refuses fails with `HOTRELOAD_REJECTED` and
`reason: "redefinitionFailed"` without changing the snapshot. See
[Structural changes on JetBrains Runtime](configuration.md#structural-changes-on-jetbrains-runtime).

To repeat the check locally, set `JAVA_HOME` to JDK 11 and `JBR_HOME` to a JetBrains Runtime 21 installation:

```sh
JAVA_HOME=/path/to/jdk-11 JBR_HOME=/path/to/jbr-21 bash contract-tests/run-jbr-hotreload.sh
```

On Windows PowerShell:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-11'
powershell -File contract-tests\run-jbr-hotreload.ps1 -JbrHome 'C:\path\to\jbr-21'
```

## Spring (from 0.4.0)

Spring support uses reflection only and keeps no Spring dependency or Spring classes in the published
artifacts; it recognises `org.springframework.context.ApplicationContext` by name. The following versions are
tested in CI with the `spring-tests` demo, each with XML and annotation configuration, by finding the context,
listing beans and opening a window bean and a panel bean:

| Spring | Java | XML + annotations | CI job |
|---|---|---|---|
| 3.2.18.RELEASE | 7 | tested | `Spring 3.2.18.RELEASE on Java 7` |
| 4.3.30.RELEASE | 8 | tested | `Spring 4.3.30.RELEASE on Java 8` |
| 5.3.39 | 8 | tested | `Spring 5.3.39 on Java 8` |
| 6.2.19 | 17 | tested | `Spring 6.2.19 on Java 17` |

Other Spring releases are not continuously verified; see [spring-tests/README.md](../spring-tests/README.md) to
run the same checks locally. On Java 9+ in library mode (without `-javaagent`) reading registered shutdown
hooks needs `--add-opens java.base/java.lang=ALL-UNNAMED`; the agent opens it itself when loaded as an agent or
attached.

`swing_drag` on drag-enabled `TransferHandler` sources works on Java 7 and 8 through reflection. On Java 9+ the
agent opens the needed `java.desktop` packages with `Instrumentation.redefineModule`. When the endpoint is started
as a library without `-javaagent` on Java 16+, pass
`--add-opens java.desktop/javax.swing=ALL-UNNAMED --add-opens java.desktop/java.awt.dnd=ALL-UNNAMED`.

## Attaching to a running JVM (from 0.4.0)

The agent can be loaded into an application that was started without `-javaagent` through the JDK Attach API
(`SwingPilotAgent.agentmain`). The matrix below was tested with `attach-tests/AttachAgent.java` (Java 11+
single-file source) and the runners `attach-tests/run.ps1` / `attach-tests/run.sh`. Every cell started the demo
without an agent, loaded `swingpilot-agent.jar` with `port=<free>,token=probe` and checked that `/health`
answered `status: ok` and listed the `SwingPilot Demo` window.

Tested on 2027-01-01:

- Windows 11: attach clients Zulu JDK 11/21, Temurin JDK 17; target JVMs Zulu Java 7/8/21, Temurin Java 17
  (sanity check).
- Linux (CI): attach clients Temurin JDK 11/17/21; target JVMs Zulu Java 7/8 and Temurin Java 21.

| Attach client | Target Java 7 | Target Java 8 | Target Java 21 |
|---|---|---|---|
| JDK 11 | works ¹ | works ¹ | works ² |
| JDK 17 | works ¹ | works ¹ | works ² |
| JDK 21 | works ¹ | works ¹ | works ² |

All nine combinations are supported, with two caveats:

1. **Java 7/8 targets:** the agent loads and the endpoint answers, but the Attach API call still throws. Java 7/8
   answer a successful load with `0`, while JDK 9+ clients expect `return code: 0`, so `loadAgent` throws
   `AgentLoadException: 0` (JDK 11/17) or `AgentLoadException: Failed to load agent library: 0` (JDK 21). Treat
   only that exact message as success, and only after `/health` and `/windows` respond; every other exception is a
   real failure. `attach-tests/AttachAgent.java` does this and prints a `NOTE`. Use `-javaagent` when a caller
   cannot verify the endpoint.
2. **Java 21 targets:** dynamic agent loading prints four `WARNING` lines on the target's stderr ("A Java agent has
   been loaded dynamically ...", "Dynamic loading of agents will be disallowed by default in a future release").
   It works; start the target with `-XX:+EnableDynamicAgentLoading` to suppress the warning and allow dynamic
   loading explicitly. Without that option a future JDK may refuse dynamic agents by default (JEP 451). Use
   `-javaagent` as the fallback. Tested with the option: no warnings.

No JVM option is required for Java 7/8 targets, and none removes the Attach API exception described in ¹. In
tests, pass the probe agent arguments as `port=8766,token=probe`; platform-specific `AttachProvider` warnings were
not observed.

### OpenWebStart

Not supported. Tested on 2027-01-01 with OpenWebStart 1.15.0 on Windows 11 (JNLP, demo jar signed, acceptable
JVM found through `ows.jvm.manager.customSearchLocation`, JNLP with `<security><all-permissions/></security>`),
with target Java 8 and Java 21: OpenWebStart installs `JNLPSecurityManager`, which denies the attached agent's own
code access to `swingpilot.readonly` (`AccessControlException: access denied ("java.util.PropertyPermission"
"swingpilot.readonly" "read")`). The attach call therefore fails with `AgentLoadException: 102` on Java 8 and
`AgentInitializationException: Agent JAR loaded but agent failed to initialize` on Java 21. Sandboxed JNLPs (no
`<security>`) and signed all-permissions JNLPs behave the same; granting all permissions to the application does
not grant them to the agent JAR. Passing `-javaagent` through `ows.jvmargs.for.<jnlp>` starts the endpoint before
the security manager, but `/health` connections are reset once `JNLPSecurityManager` is active.

To repeat the test: install OpenWebStart 1.15.0, point `ows.jvm.manager.customSearchLocation` at JDKs for the
wanted target version, sign the demo jar, trust its certificate in OpenWebStart (or set
`deployment.manifest.attributes.check=NONE`), start it with `javaws -jnlp swing-demo.jnlp -console` and attach with
`java attach-tests/AttachAgent.java <pid> swingpilot-agent.jar port=8766,token=probe`.

Alternative for applications normally started through OpenWebStart: start the application JVM directly with
`-javaagent:swingpilot-agent.jar=port=8766` (outside OpenWebStart), or use library mode in the application. See
[Connect your own application](getting-started.md#connect-your-own-application).

### Repeating the tests

Needs a desktop session (or `xvfb-run` on Linux), JDK 11, 17 and 21 as attach clients, and Java 7, 8 and 21 as
target JVMs. The runners build the jars unless skipped, start the demo without an agent, attach from each client,
verify `/health` and clean up. They print a Markdown result table and exit non-zero if a combination fails.

Windows:

```powershell
powershell -File attach-tests\run.ps1 `
    -Attach "11=C:\jdk-11;17=C:\jdk-17;21=C:\jdk-21" `
    -Target "7=C:\zulu7;8=C:\zulu8;21=C:\zulu21"
```

Linux (or Git Bash/macOS with a display):

```sh
bash attach-tests/run.sh \
    --attach 11=/opt/jdk-11 --attach 17=/opt/jdk-17 --attach 21=/opt/jdk-21 \
    --target 7=/opt/zulu7 --target 8=/opt/zulu8 --target 21=/opt/zulu21
```

Without explicit entries the runners read `JDK11_HOME`, `JDK17_HOME`, `JDK21_HOME` and `JAVA7_HOME`,
`JAVA8_HOME`, `JAVA21_HOME` from the environment. Add `-TargetJvmArgs "-XX:+EnableDynamicAgentLoading"` (or
`--target-jvm-args` on Linux) to check the Java 21 warning suppression; in Windows PowerShell call the script with
`& attach-tests\run.ps1 -TargetJvmArgs "-XX:+EnableDynamicAgentLoading"` so the leading `-` stays a value. CI runs
the same matrices in the `attach` job of `.github/workflows/build.yml` on Linux and Windows.

## Operating systems

- Windows: tested. CI runs the unit tests with `-Pheadless` and the window tests (`*UiTest`) on `windows-latest`
  with the Windows look and feel, at the default scale and with 150 % display scaling (`sun.java2d.uiScale=1.5`).
  The Windows job covers mouse and keyboard input, umlauts and AltGr characters, paint and robot screenshots and
  uploads the Surefire reports and per-test screenshots when a test fails
  (`swingpilot-agent/target/ui-failure-screenshots`). Locally the window tests need the desktop session:
  `mvnw.cmd clean verify`; `mvnw.cmd -Pheadless verify` runs without a display.
- Linux: tested. CI runs the window tests with `xvfb-run`, the contract tests on Java 7 and the drag plan replay
  against demos on Java 7 and Java 21.
- macOS: not tested; no CI job or contract run covers it. Reports are welcome.

## Look and feel / DPI

- The test fixtures use the system look and feel; the CI matrix runs the window tests with Metal and Nimbus on
  Linux (`-Dtest.laf=...`) and with `com.sun.java.swing.plaf.windows.WindowsLookAndFeel` on Windows.
- High-DPI is supported for painting and screenshots; robot coordinates are screen coordinates and should be
  verified per environment. The Windows CI job runs the window tests with `-Dsurefire.jvmArgs=-Dsun.java2d.uiScale=1.5`
  as well as at 100 %, and `DisplayScalingUiTest` starts a child JVM with `-Dsun.java2d.uiScale=1.5` to check
  screenshots, `mode=user` clicks, robot coordinate checks and typed text at 150 %. On Linux X11 fractional UI
  scale may be ignored; that sub-test is skipped there. To check 150 % manually on Windows, start the application
  with `-Dsun.java2d.uiScale=1.5` (or set Windows display scaling to 150 %), then verify `swing_screenshot`
  (`mode=paint` and `mode=robot`), a `mode=user` click and `swing_type` with umlauts and AltGr characters such as
  `äöüß @€{[]}\|~µ`.
- Custom painted components are visible through screenshots; their internal state is not readable unless they
  expose it through accessible names or component names.

## Known limits

Current as of 0.3.0 (0.4.0 changes are listed in the unreleased section of [CHANGELOG.md](../CHANGELOG.md#unreleased)).

- `ref` paths are positional. Use `uid` when popups or dialogs can change the path.
- Clicks report `done` without checking what they caused. After a click that should close a dialog, check with
  `swing_list_windows` or `swing_assert`; `swing_window` reports `stillOpen` itself.
- Dialogs opened later through `invokeLater` are reported only with `settleMs` on the action.
- Custom painted components are readable only through component or accessible names, otherwise in screenshots.
- Robot coordinates can be off on high-DPI setups.
- macOS is not tested.
