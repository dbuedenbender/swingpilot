# Maven plugin

`swingpilot-maven-plugin` connects Maven projects to SwingPilot. It is compiled for Java 8 and runs inside Maven
on Java 8, 11 and 21. It provides the `help`, `run`, `setup` and `uninstall` goals. The module is the base for
the application, replay and setup goals.

## Add the plugin

Add one plugin entry to the project POM (the goal prefix is `swingpilot`):

```xml
<build>
  <plugins>
    <plugin>
      <groupId>io.github.dbuedenbender</groupId>
      <artifactId>swingpilot-maven-plugin</artifactId>
      <version>0.3.0</version>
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
  <version>0.3.0</version>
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

The demo in this repository declares the plugin and starts with:

```bash
./mvnw -B -pl swingpilot-maven-plugin -am install
./mvnw -pl examples/swing-demo swingpilot:run
```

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

The module is part of the Maven reactor:

```bash
./mvnw -B -pl swingpilot-maven-plugin -am verify
```

Unit tests check the plugin descriptor, the help output, main class discovery, class path order, the Windows
pathing jar, stopping the application process, JDK selection order and validation, the printed Java version,
setup and uninstall for every supported client (including a repeated setup and uninstall and unchanged other
MCP servers), confirmation prompts and Java discovery; they also check the bundled jars. Integration tests in
`swingpilot-maven-plugin/src/it` run `swingpilot:help`, `swingpilot:run`, `swingpilot:setup` and
`swingpilot:uninstall` against small sample projects with the plugin entry from above, including a multi-module
project, a sample that selects the application JDK with the `javaHome` parameter, a setup sample for every
client and a repeated setup/uninstall sample. CI also runs `swingpilot:help` with Maven on Java 8, 11 and 21,
and starts a Java 7 sample application from Maven on Java 17 with both `javaHome` and a Maven toolchain (sample
in `swingpilot-maven-plugin/src/it-toolchain`).

The plugin is published to Maven Central together with the parent POM, the agent and the MCP server; see
[Maven Central publishing](maven-central.md) and [Release](release.md).
