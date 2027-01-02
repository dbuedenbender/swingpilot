# Maven plugin

`swingpilot-maven-plugin` connects Maven projects to SwingPilot. It is compiled for Java 8 and runs inside Maven
on Java 8, 11 and 21. It provides the `help`, `run`, `replay`, `setup` and `uninstall` goals.

The plugin is new in 0.4.0 and 0.4.0 is not yet published to Maven Central. The examples below name version
`0.4.0`; until 0.4.0 is released, build the plugin from source on `main` (`0.4.0-SNAPSHOT`) with
`./mvnw -B -pl swingpilot-maven-plugin -am install`, or use a version from a local build.

## Add the plugin

Add one plugin entry to the project POM (the goal prefix is `swingpilot`):

```xml
<build>
  <plugins>
    <plugin>
      <groupId>io.github.dbuedenbender</groupId>
      <artifactId>swingpilot-maven-plugin</artifactId>
      <version>0.4.0</version>
    </plugin>
  </plugins>
</build>
```

No extra download or JVM option is needed to use the plugin. The plugin jar bundles the matching
`swingpilot-agent` (Java 7+) and `swingpilot` MCP server jars under `META-INF/swingpilot/`, built from the same
version as the plugin, so the agent and server can never drift apart.

## Run goal

```bash
mvn swingpilot:run
mvn swingpilot:run -Dswingpilot.mainClass=com.example.Main
```

`swingpilot:run` compiles the current project (the compile lifecycle runs before the goal) and resolves its
runtime class path. The project's own output folder comes first, then the output folders of other reactor modules
before their jars, so source changes in a shared module are picked up without installing it. In a multi-module
project the parent POM and modules that another selected module depends on are skipped, so `mvn swingpilot:run`
at the parent and `mvn -pl app -am swingpilot:run` both start the application module.

The main class is found from the first configured source:

1. the `mainClass` parameter (property `swingpilot.mainClass`),
2. the `maven-jar-plugin` configuration (`archive/manifest/mainClass` or
   `archive/manifestEntries/Main-Class`),
3. the `maven-assembly-plugin` configuration (`archive/manifest/mainClass`,
   `archive/manifestEntries/Main-Class` or `mainClass`),
4. the `exec-maven-plugin` configuration (`mainClass`),
5. the `Main-Class` of an existing jar in `target/`.

If none is found in an application module, the goal stops with a message naming the parameter and plugins.

## Application JDK

`swingpilot:run` can start the application on a different JDK than the one running Maven. It chooses the
application JDK in this order:

1. the `javaHome` parameter (property `swingpilot.javaHome`),
2. the JDK toolchain selected in the Maven build context by `maven-toolchains-plugin`,
3. the JVM that runs Maven (`java.home`).

The chosen Java executable and source, and the Java version reported by `java -version`, are logged before the
application starts. An invalid Java home (a path that is not a directory or has no `bin/java` / `bin/java.exe`)
stops the goal with an error before the application starts.

Select the application JDK with the parameter:

```bash
mvn swingpilot:run -Dswingpilot.javaHome=C:\jdk7
```

```xml
<plugin>
  <groupId>io.github.dbuedenbender</groupId>
  <artifactId>swingpilot-maven-plugin</artifactId>
  <version>0.4.0</version>
  <configuration>
    <javaHome>C:\jdk7</javaHome>
  </configuration>
</plugin>
```

Or declare a JDK toolchain in `~/.m2/toolchains.xml` and select it with `maven-toolchains-plugin`:

```xml
<toolchains>
  <toolchain>
    <type>jdk</type>
    <provides>
      <version>1.7</version>
    </provides>
    <configuration>
      <jdkHome>C:\jdk7</jdkHome>
    </configuration>
  </toolchain>
</toolchains>
```

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-toolchains-plugin</artifactId>
  <version>3.3.0</version>
  <executions>
    <execution>
      <phase>validate</phase>
      <goals>
        <goal>toolchain</goal>
      </goals>
    </execution>
  </executions>
  <configuration>
    <toolchains>
      <jdk>
        <version>1.7</version>
      </jdk>
    </toolchains>
  </configuration>
</plugin>
```

Pass `-t path/to/toolchains.xml` to use a toolchains file outside `~/.m2`. When no `javaHome` is set and no JDK
toolchain is selected, the application runs on Maven's JVM. The `javaHome` parameter avoids affecting other
plugins when only the application should run on the older JDK; a selected toolchain is also visible to plugins
such as the compiler.

The application runs in its own JVM with the bundled agent:
`-javaagent:...swingpilot-agent.jar=port=0,token=auto`. The agent picks a free port and writes its token and
per-process registry file (`<pid>.json`), so an MCP server without `SWINGPILOT_URL` finds the single running
application without any port or token setting. The child process inherits the console and runs in the module
directory. The goal blocks until the application exits and fails the build when it exits with a non-zero code.
When Maven stops (Ctrl+C on Windows and Linux, or any Maven shutdown), a shutdown hook stops the application.

On Windows, class paths longer than 8,000 characters are written to a pathing jar at
`target/swingpilot/classpath.jar` and passed as `-cp target/swingpilot/classpath.jar`, so the command line stays
below the Windows limit. The class folder and jar order is kept in the jar manifest.

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `mainClass` | `swingpilot.mainClass` | automatic | Overrides the main class found in the jar, assembly or exec plugin settings |
| `javaHome` | `swingpilot.javaHome` | automatic | Java home for the application JVM; overrides the Maven toolchain and Maven's JVM |
| `readonly` | `swingpilot.readonly` | `true` | Reject actions; set `false` explicitly to allow them |
| `deny` | `swingpilot.deny` | none | Comma-separated selectors of components that must not be driven, or `bean=`/`class=` screen patterns |
| `strictSelectors` | `swingpilot.strictSelectors` | `false` | Reject actions whose selector matches several components |
| `hotreload` | `swingpilot.hotreload` | `false` | Separate permission for hot reload; always rejected in read-only mode |
| `hotreloadFolders` | `swingpilot.hotreloadFolders` | Maven reactor output folders | Overrides the automatic class folders for other build tools and special layouts; comma-separated, relative paths use the project folder, explicitly empty rejects every class |
| `auditFile` | `swingpilot.auditFile` | none | Optional JSONL audit log for write requests and opened/rejected screens; relative paths use the project folder |

### Hot reload class folders in a reactor

Without the `hotreloadFolders` parameter, the goal passes the compiled output folders of all reactor modules to the
agent. The current module's output folder comes first, then the other reactor projects, then the sibling modules
declared in the parent POM. When only one module is built (`mvn -pl app -am swingpilot:run` or
`mvn -f app/pom.xml swingpilot:run`), the sibling modules are found through the parent project, so a change in a
shared module reaches the running application without extra parameters. POM-packaging modules have no class folder.

The folders that are used are printed before the application starts:

```text
Hot reload class folders (Maven reactor): C:\work\app\target\classes,C:\work\lib\target\classes
```

A wrong choice is visible in that line. Setting `<hotreloadFolders>` (or `-Dswingpilot.hotreloadFolders=...`)
overrides the automatic list for other build tools and special layouts; an explicitly empty value keeps rejecting
every class. If the same class exists in more than one configured class folder, the agent writes a warning naming
the class and all matching folders and uses the first folder. The agent startup log still reports the number of
folders.

### Safe defaults and project rules

Without any setting `swingpilot:run` starts the application read-only: the agent keeps accepting reads, and
`swing_health` reports `readonly: true`. Before the application starts the goal prints the active mode (readonly,
strict selectors, deny pattern count, audit file, hot reload state and class folder count) and, while actions are
rejected, how to allow them with `<readonly>false</readonly>` or `-Dswingpilot.readonly=false`. Hot reload is off
unless `<hotreload>true</hotreload>` (or `-Dswingpilot.hotreload=true`) is set; it is still rejected in read-only
mode and classes are accepted only from `<hotreloadFolders>` or, when it is not set, from the output folders of
the Maven reactor modules.

Put the rules in the POM so they apply to the whole team and every start:

```xml
<plugin>
  <groupId>io.github.dbuedenbender</groupId>
  <artifactId>swingpilot-maven-plugin</artifactId>
  <version>0.4.0</version>
  <configuration>
    <readonly>false</readonly>
    <strictSelectors>true</strictSelectors>
    <deny>printButton,text=Delete all</deny>
    <hotreload>true</hotreload>
    <hotreloadFolders>target/classes</hotreloadFolders>
    <auditFile>target/swingpilot-audit.jsonl</auditFile>
  </configuration>
</plugin>
```

The deny list, class folders and audit file are passed to the application JVM as `-Dswingpilot.deny=...`,
`-Dswingpilot.hotreloadFolders=...` and `-Dswingpilot.auditFile=...`, so they are active in the agent before the
first action. `readonly`, `strictSelectors` and `hotreload` accept only `true` or `false`; an invalid value, an
invalid deny pattern (for example `ref=` or `uid=`, an unknown prefix, or one without a value including
`bean=`/`class=`), a `hotreloadFolders` entry that is a file, and an unusable `auditFile` (for example a directory)
stop the goal with a clear message before the application starts. The properties `swingpilot.readonly`,
`swingpilot.deny`, `swingpilot.strictSelectors`, `swingpilot.hotreload`, `swingpilot.hotreloadFolders` and
`swingpilot.auditFile` override the POM values from the command line.

The demo in this repository declares the plugin and starts with:

```bash
./mvnw -B -pl swingpilot-maven-plugin -am install
./mvnw -pl examples/swing-demo swingpilot:run
```

## Replay goal

`swingpilot:replay` turns recorded plans into regression tests in a Maven build. It starts the application
with the bundled agent on a free loopback port, waits until the endpoint answers, runs the chosen plans through
the bundled MCP replay CLI and always stops the application again, also after a failed plan or a timeout. A
failed plan fails the build. Plans perform actions, so replay does not lift the read-only default on its own:
the goal stops with a clear message unless `<readonly>false</readonly>` or `-Dswingpilot.readonly=false` is set
explicitly. The active mode is printed before the application starts, and `deny`, `strictSelectors`, `hotreload`,
`hotreloadFolders` and `auditFile` apply exactly as for `swingpilot:run`.

The goal's default phase is `integration-test`; binding an execution without a `<phase>` to `verify` or running
`mvn verify` therefore runs it as part of the lifecycle. You can also bind it explicitly to `integration-test`
or `verify`:

```xml
<plugin>
  <groupId>io.github.dbuedenbender</groupId>
  <artifactId>swingpilot-maven-plugin</artifactId>
  <version>0.4.0</version>
  <executions>
    <execution>
      <id>swingpilot-replay</id>
      <!-- Optional; the default phase is integration-test. Use verify to run after failsafe. -->
      <phase>integration-test</phase>
      <goals>
        <goal>replay</goal>
      </goals>
      <configuration>
        <readonly>false</readonly>
        <plans>
          <plan>src/test/swingpilot/login.json</plan>
          <plan>src/test/swingpilot/orders.json</plan>
        </plans>
        <varEnv>
          <password>APP_TEST_PASSWORD</password>
        </varEnv>
        <varFile>
          <token>${project.basedir}/ci/token.txt</token>
        </varFile>
      </configuration>
    </execution>
  </executions>
</plugin>
```

`plans` lists plan files or directories containing `*.json` plans. Directories are expanded in name order and
the plans run in the configured order. When running the goal directly from the command line, compile or
package the project first, for example `mvn compile swingpilot:replay`; normal builds bind it to the lifecycle.

Each plan writes a JUnit XML report to `target/swingpilot-reports/<plan>.xml` and, for every failed step, a PNG
screenshot to `target/swingpilot-failures/<plan>/failure-step-<n>.png` (the Replayer takes the screenshot at
the failed step before the next step runs). All configured plans are attempted; the build fails with the names
of the failed plans and timeouts after the last one. The application runs with the chosen `javaHome` (or the
Maven toolchain, then Maven's JVM), like `swingpilot:run`. The replay CLI needs Java 11 or newer: it uses
`mcpJavaHome` when set, otherwise it searches `JAVA_HOME`, `JDK_HOME`, Maven's JVM, versioned JDK variables,
`PATH` and the common install folders like `swingpilot:setup`. If no Java 11+ is found, pass
`-Dswingpilot.mcpJavaHome=<java home or java executable>`.

Variables for `${name}` placeholders in plans come only from environment variables or files, never from the
command line, and their values are never printed: the log lists variable names and sources only, and the replay
CLI masks values in its output and JUnit failure messages. `<varEnv>` maps a plan variable to the name of an
environment variable; `<varFile>` maps a plan variable to a UTF-8 file (relative paths are resolved against the
project folder, one trailing line end is ignored, and the BOM that Windows editors add is stripped). A missing
environment variable or unreadable file fails the build before the application starts.

Always stop the application reliably: the goal stops the application process in a `finally` block and in a
Maven shutdown hook. When `planTimeout` seconds pass, the replay process is stopped and the application is
stopped as well; `startupTimeout` limits how long the goal waits for the endpoint to answer after start. A
failed plan leaves no application process behind.

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `plans` | `swingpilot.plans` | none | Plan files or directories with `*.json` plans to replay, in order |
| `varEnv` | - | none | Map of plan variable name to environment variable name; values are never logged |
| `varFile` | - | none | Map of plan variable name to UTF-8 file path; values are never logged |
| `mainClass` | `swingpilot.mainClass` | automatic | Overrides the main class found in the jar, assembly or exec plugin settings |
| `javaHome` | `swingpilot.javaHome` | automatic | Java home for the application JVM; overrides the Maven toolchain and Maven's JVM |
| `mcpJavaHome` | `swingpilot.mcpJavaHome` | automatic | Java 11+ home or java executable for the bundled replay CLI |
| `readonly` | `swingpilot.readonly` | none | Must be `false` explicitly; replay stops when it is unset, `true` or invalid |
| `deny` | `swingpilot.deny` | none | Comma-separated selectors of components that must not be driven, or `bean=`/`class=` screen patterns |
| `strictSelectors` | `swingpilot.strictSelectors` | `false` | Reject actions whose selector matches several components |
| `hotreload` | `swingpilot.hotreload` | `false` | Separate permission for hot reload; always rejected in read-only mode |
| `hotreloadFolders` | `swingpilot.hotreloadFolders` | Maven reactor output folders | Overrides the automatic class folders for other build tools and special layouts; comma-separated, relative paths use the project folder, explicitly empty rejects every class |
| `auditFile` | `swingpilot.auditFile` | none | Optional JSONL audit log for write requests and opened/rejected screens; relative paths use the project folder |
| `port` | `swingpilot.replayPort` | `0` | Fixed loopback port for the application endpoint; `0` picks a free port |
| `startupTimeout` | `swingpilot.startupTimeout` | `60` | Seconds to wait for the endpoint to answer before failing |
| `planTimeout` | `swingpilot.planTimeout` | `300` | Seconds a single plan may run; `0` waits without limit |
| `reportsDirectory` | `swingpilot.reportsDirectory` | `target/swingpilot-reports` | Folder for the JUnit XML reports, one per plan |
| `screenshotsDirectory` | `swingpilot.screenshotsDirectory` | `target/swingpilot-failures` | Folder for failure screenshots, one subfolder per plan |
| `delayMs` | `swingpilot.delayMs` | `300` | Pause between steps in milliseconds |
| `retries` | `swingpilot.retries` | `0` | Retries per step; steps that may have changed the application are never repeated |
| `continueOnError` | `swingpilot.continueOnError` | `false` | Run the remaining steps of a plan after a failed step; the plan still fails the build |

### Replay in CI with Xvfb

Swing applications need a display. On a Linux CI runner without a desktop session, run Maven under `xvfb-run`;
the agent and the replay CLI need no extra setting, and the virtual display stays alive for the whole build:

```yaml
- name: Swing regression tests
  env:
    APP_TEST_PASSWORD: ${{ secrets.APP_TEST_PASSWORD }}
  run: |
    sudo apt-get update
    sudo apt-get install -y xvfb
    xvfb-run -a ./mvnw -B verify
```

On runners that already have Xvfb installed, `xvfb-run -a mvn -B verify` (or
`xvfb-run -a ./mvnw -B integration-test`) is enough. Pass secrets only through environment variables or files
referenced by `varEnv` / `varFile`; do not pass them as command-line values. On Windows and macOS desktops the
application can use the normal desktop session and no Xvfb is needed.

## Setup and uninstall goals

```bash
mvn swingpilot:setup
mvn swingpilot:setup -Dswingpilot.clients=cursor,codex -Dswingpilot.yes=true
mvn swingpilot:uninstall
mvn swingpilot:uninstall -Dswingpilot.clients=opencode -Dswingpilot.yes=true
```

`swingpilot:setup` connects the chosen clients to the MCP server bundled in this plugin:

| Client | Configuration file | Format |
|---|---|---|
| Claude Code | `~/.claude.json`, top-level `mcpServers` | JSON, `type: stdio` |
| Claude Desktop | Windows `%APPDATA%\Claude\claude_desktop_config.json`; macOS `~/Library/Application Support/Claude/claude_desktop_config.json`; Linux `~/.config/Claude/claude_desktop_config.json` | JSON `mcpServers` |
| Cursor | `~/.cursor/mcp.json` | JSON `mcpServers` |
| Codex | `~/.codex/config.toml` (or `CODEX_HOME`) | TOML `[mcp_servers.swingpilot]` and `.env` |
| OpenCode | `~/.config/opencode/opencode.json` (or `OPENCODE_CONFIG_DIR`) | JSON `mcp.servers` |

The goal first shows every planned change, including the Java executable, the server jar path and the
configuration files it will create or update, and waits for confirmation. `<file>.bak` is written before an
existing file is replaced, files are written atomically, and an unreadable or invalid configuration file is
reported and left unchanged. Other MCP servers and settings in the same files stay untouched. Configurations
are updated idempotently: running setup again with the same settings changes nothing.

The bundled `swingpilot.jar` is copied to a fixed per-user folder: `%LOCALAPPDATA%\SwingPilot\swingpilot.jar` on
Windows and `${XDG_CACHE_HOME:-~/.cache}/swingpilot/swingpilot.jar` elsewhere. Setup also writes
`swingpilot-setup.json` next to the jar to remember which configuration files and folders it created, so
uninstall can remove them again without touching files that existed before.

The MCP server needs Java 11 or newer. `swingpilot:setup` uses the `javaHome` parameter (a Java home or a
`java` executable) when set; otherwise it searches `JAVA_HOME`, `JDK_HOME`, Maven's JVM, versioned JDK
variables, `PATH` and the common JDK install folders. If none is at least Java 11, the goal asks for the path
of a suitable Java. The Java executable is written as an absolute path into the client configuration, so a
desktop client with another `PATH` still starts the server.

`swingpilot:uninstall` removes the `swingpilot` entry from the chosen clients, deletes configuration files and
folders that setup created when nothing else remains in them, and deletes the copied `swingpilot.jar` when no
client still uses it. Existing files are backed up before the entry is removed, other MCP servers and settings
stay unchanged, and running uninstall again is a no-op. For both goals, `-Dswingpilot.yes=true` skips the
confirmation prompt for scripts; `-Dswingpilot.userHome` and `-Dswingpilot.installDir` override the profile
folder and the jar folder.

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `clients` | `swingpilot.clients` | all five | Comma-separated clients: `claude-code`, `claude-desktop`, `cursor`, `codex`, `opencode`; `all` selects every client |
| `javaHome` | `swingpilot.javaHome` | automatic | Setup only: Java 11+ home or java executable for the MCP server |
| `url` | `swingpilot.url` | `http://127.0.0.1:8766` | Setup only: endpoint passed as `SWINGPILOT_URL` |
| `token` | `swingpilot.token` | none | Setup only: optional endpoint token passed as `SWINGPILOT_TOKEN` |
| `userHome` | `swingpilot.userHome` | `${user.home}` | Home folder used to locate the client configuration files |
| `installDir` | `swingpilot.installDir` | per-user cache folder | Folder for the copied `swingpilot.jar` and setup state |
| `yes` | `swingpilot.yes` | `false` | Skip the confirmation prompt |

The `token` value is masked in the change preview. The setup state and the copied jar are only touched by
these goals; your application, builds and MCP server calls are unaffected.

## Help goal

```bash
mvn swingpilot:help
mvn swingpilot:help -Ddetail=true
mvn swingpilot:help -Dgoal=help -Ddetail=true
mvn swingpilot:help -Dgoal=run -Ddetail=true
```

`swingpilot:help` lists every goal and every parameter with its description. `detail=true` adds the type,
default value, property expression, required flag and alias; `goal=<name>` restricts the output to one goal.
The help text is generated from the plugin descriptor, so goals added to the module show up automatically.

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `detail` | `detail` | `false` | Show type, default value, required flag and property of every parameter |
| `goal` | `goal` | all goals | Describe only this goal |
| `indentSize` | `indentSize` | `2` | Spaces per indentation level |
| `lineLength` | `lineLength` | `80` | Maximum line length for wrapped descriptions |

## Build and tests

Hot reload restart: `swing_hot_reload` can restart an application after a structural change only when the same
MCP session started it with `swing_launch_app`; an application started by `swingpilot:run` is not restarted by
that tool. Stop `swingpilot:run` and start it again after a structural change on a standard JVM, or run the
application on JetBrains Runtime with `-XX:+AllowEnhancedClassRedefinition` to apply structural changes without a
restart (see [Structural changes on JetBrains Runtime](configuration.md#structural-changes-on-jetbrains-runtime)).
See also [Restart and return with a return plan](configuration.md#restart-and-return-with-a-return-plan).

The module is part of the Maven reactor:

```bash
./mvnw -B -pl swingpilot-maven-plugin -am verify
```

Unit tests check the plugin descriptor, the help output, main class discovery, class path order, the Windows
pathing jar, stopping the application process, JDK selection order and validation, the printed Java version,
the safe read-only default and forwarding or validation of `readonly`, `deny`, `strictSelectors`, `hotreload`,
`hotreloadFolders` and `auditFile`,
setup and uninstall for every supported client (including a repeated setup and uninstall and unchanged other
MCP servers), confirmation prompts and Java discovery; they also check the bundled jars. Replay unit tests
start a real sample application with the agent and cover the explicit action setting, success, report and
failure screenshot writing, environment and file variables without leaking their values, failed plans, plan
startup timeout, always stopping the application and skipping parent POMs and library modules. Integration tests
in `swingpilot-maven-plugin/src/it` run `swingpilot:help`, `swingpilot:run`, `swingpilot:replay`,
`swingpilot:setup` and `swingpilot:uninstall` against small sample projects with the plugin entry from above,
including a multi-module project, a sample that starts only the main module from a reactor and hot reloads a class
of its sibling module, a sample that selects the application JDK with the `javaHome` parameter, a
sample that checks the default read-only `swing_health` answer, a sample with POM deny/strict/audit rules, an
invalid setting that breaks the build before start, a setup sample for every client and a repeated
setup/uninstall sample; replay samples cover a successful lifecycle-bound run with a plan directory and file
variable, a failed plan that breaks `verify` and stops the application, and a build without the explicit
action setting that stops before starting the application. CI also runs `swingpilot:help` with Maven on Java 8,
11 and 21, and starts a Java 7 sample application from Maven on Java 17 with both `javaHome` and a Maven
toolchain (sample in `swingpilot-maven-plugin/src/it-toolchain`).

The plugin is published to Maven Central together with the parent POM, the agent and the MCP server; see
[Maven Central publishing](maven-central.md) and [Release](release.md).
