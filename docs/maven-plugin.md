# Maven plugin

`swingpilot-maven-plugin` connects Maven projects to SwingPilot. It is compiled for Java 8 and runs inside Maven
on Java 8, 11 and 21. The module is the base for the application, replay and setup goals; at this stage it
provides the `help` and `run` goals.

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

The demo in this repository declares the plugin and starts with:

```bash
./mvnw -B -pl swingpilot-maven-plugin -am install
./mvnw -pl examples/swing-demo swingpilot:run
```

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
pathing jar and stopping the application process; they also check the bundled jars. Integration tests in
`swingpilot-maven-plugin/src/it` run `swingpilot:help` and `swingpilot:run` against small sample projects with the
plugin entry from above, including a multi-module project. CI also runs `swingpilot:help` with Maven on Java 8,
11 and 21.

The plugin is published to Maven Central together with the parent POM, the agent and the MCP server; see
[Maven Central publishing](maven-central.md) and [Release](release.md).
