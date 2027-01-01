# Maven plugin

`swingpilot-maven-plugin` connects Maven projects to SwingPilot. It is compiled for Java 8 and runs inside Maven
on Java 8, 11 and 21. The module is the base for the application, replay and setup goals; at this stage it
provides the `help` goal.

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

## Help goal

```bash
mvn swingpilot:help
mvn swingpilot:help -Ddetail=true
mvn swingpilot:help -Dgoal=help -Ddetail=true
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

Unit tests check the plugin descriptor, the help output and the bundled jars. Integration tests in
`swingpilot-maven-plugin/src/it` run `swingpilot:help` against small sample projects with the plugin entry from
above. CI also runs `swingpilot:help` with Maven on Java 8, 11 and 21.

The plugin is published to Maven Central together with the parent POM, the agent and the MCP server; see
[Maven Central publishing](maven-central.md) and [Release](release.md).
