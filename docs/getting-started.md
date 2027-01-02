# Getting started

The version numbers here name 0.3.0, the latest release. What needs the unreleased 0.4.0 is marked *from 0.4.0*;
builds from `main` report `0.4.0-SNAPSHOT`.

## Try it with the demo

The release package contains a small demo application. Start it with the agent; any Java 7 or newer runtime
will do:

```bat
java -javaagent:swingpilot-agent.jar=port=8766,token=auto -jar swing-demo.jar
```

From a source build the jars are `swingpilot-agent/target/swingpilot-agent.jar` and
`examples/swing-demo/target/swing-demo.jar`.

With `token=auto` (also the default without `token=`) the endpoint writes a random token to `%LOCALAPPDATA%\SwingPilot\ports\8766.token`
(`~/.swingpilot/ports` elsewhere), and the MCP server reads it from there. The file is deleted when the app exits.
*From 0.4.0*, next to it the endpoint writes `<pid>.json` with the port, main class, Java version, agent version, start time
and token; `port=0` lets the system pick a free port. A single running app needs no port setting in the MCP
server, and several apps can run in parallel and be addressed by their `port`. See
[Process registry](configuration.md#process-registry).

Register the MCP server in Claude Code or Claude Desktop with the installers. `-Java` must point to Java 11 or
newer, because the `java` on the PATH is often older on machines that run Java 7 applications; the installers
check it:

```bat
scripts\install-claude-code.cmd -Jar swingpilot-mcp\target\swingpilot.jar -Java C:\path\to\jdk-11\bin\java.exe
scripts\install-claude-desktop.cmd -Jar swingpilot-mcp\target\swingpilot.jar -Java C:\path\to\jdk-11\bin\java.exe
```

On Linux and macOS use `scripts/install-claude-code.sh` and `scripts/install-claude-desktop.sh` with `--jar` and
`--java`; see [Installer scripts](use-with-claude.md#installer-scripts).

Without `-Jar` the installers download the published version from its GitHub release and check its SHA-256. Pass
`-Jar` instead when you want to run a local build. Then ask the agent to call `swing_health`.

Then try a few requests: "Open the Orders tab and read the table", "Sort the orders by number, save with
File > Save and check the status bar", "Record this as a plan and replay it". The same `-javaagent` option works with your own
application; see [Connecting your own application](#connect-your-own-application).

## Connect your own application

Both ways use the same `swingpilot-agent.jar` from the release package. *From 0.4.0*, loading the agent into an
already running JVM through the Attach API is also supported and tested for Java 7, 8 and 21; see
[Attaching to a running JVM](compatibility.md#attaching-to-a-running-jvm) for the caveats and the OpenWebStart
limit.

**No code changes: Java agent.** Add the agent to the JVM options of the application; nothing else changes:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true ... your.Main
```

**One line in your application: library mode.** If you build the application yourself, put
`swingpilot-agent.jar` on the classpath and start the endpoint from your `main` method:

```java
import io.github.dbuedenbender.swingpilot.SwingPilotServer;
import javax.swing.SwingUtilities;

public final class MyApp {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                MainWindow window = new MainWindow();   // your main window
                window.setVisible(true);
                // No-op unless -Dswingpilot.port=8766 (or SWINGPILOT_PORT) is set.
                SwingPilotServer.startIfEnabled();
                // Optional: hints for the agent, shown by swing_health.
                SwingPilotServer.setNotes("Test data only. The Post button sends real invoices.");
            }
        });
    }
}
```

Then the port is the only switch; the same build runs with and without the agent:

```bat
java -Dswingpilot.port=8766 -Dswingpilot.readonly=true -cp "myapp.jar;C:\path\to\swingpilot-agent.jar" com.example.MyApp
```

On Linux and macOS use `:` as the classpath separator. `SwingPilotServer.start(8766, "auto")` binds a fixed port
from code instead of reading the parameter.

For Maven, declare the agent from Maven Central like any other dependency:

```xml
<dependency>
  <groupId>io.github.dbuedenbender</groupId>
  <artifactId>swingpilot-agent</artifactId>
  <version>0.3.0</version>
</dependency>
```

The MCP server and replay CLI are published as `io.github.dbuedenbender:swingpilot:0.3.0`.
*From 0.4.0*, Maven projects can instead add `io.github.dbuedenbender:swingpilot-maven-plugin:0.4.0` and run
`mvn swingpilot:run`; the plugin is new in 0.4.0 and 0.4.0 is not yet published to Maven Central, so build it
from source on `main` (`0.4.0-SNAPSHOT`) until the release. See [Maven plugin](maven-plugin.md#run-goal).
From 0.4.0, hot reload, Spring context and bean discovery and opening screens are available as well; see
[Configuration](configuration.md).

**What the agent can reach.** The endpoint runs inside the application and listens on `127.0.0.1` only. An agent
gets the Swing UI of this one process, not the desktop: it sees no windows of other applications, and with the
default settings it cannot close windows, open files outside the working directory or control other programs.
The token, read-only mode and deny list still apply. That makes in-app assistance possible for end users without
giving an agent control of the whole computer.

Start with `swingpilot.readonly=true` against a test system: the agent can then only read. Before allowing
actions, put buttons with real-world effects (printing, posting, deleting) on the deny list and describe them in
`swingpilot.notes`, which `swing_health` shows to the agent.

## Adopt it step by step

SwingPilot is designed for applications that have been in production for years and should stay that way. A safe
adoption path:

1. **Observe:** use a test system and start with `-Dswingpilot.readonly=true`. Call `swing_health` and go on only
   if it reports `readonly: true`. Add operator notes (`SwingPilotServer.setNotes(...)` or
   `-Dswingpilot.notes=...`) and a deny list. Let the agent explore screens, fields and dialogs without changing
   anything.
2. **Lock, then allow actions:** set `swingpilot.strictSelectors=true`, put buttons with real-world effects on
   `swingpilot.deny` and set `swingpilot.auditFile`. Remove `readonly` only after that, and check the switches in
   `swing_health` again.
3. **Verify:** record a workflow with `swing_record_start` / `swing_record_stop`, save the JSON plan and replay it
   with `java -jar swingpilot.jar --replay plan.json` in CI, with variables, retries, screenshots and a JUnit
   report.
4. **Develop:** let the coding agent inspect, change and verify the application against the running legacy UI,
   with an optional audit log (`-Dswingpilot.auditFile=...`) and dangerous operations off by default.

The agent inside the app runs on Java 7+ and has no runtime dependencies; the MCP server runs separately on Java 11+.

## Install step by step

1. **Start your application with the agent.** Download the [latest release](https://github.com/dbuedenbender/swingpilot/releases/latest),
   unpack it and add one option to the JVM call you already use. Any Java 7 or newer runtime works:

   ```bat
   java -javaagent:C:\SwingPilot\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true ... your.Main
   ```

   `readonly=true` lets the agent look but not touch. Remove it when you are ready for actions.

2. **Register the MCP server.** It needs Java 11 or newer, which may differ from the `java` your application uses:

   ```bat
   scripts\install-claude-code.cmd -Java C:\path\to\jdk-11\bin\java.exe
   ```

   For Claude Desktop use `scripts\install-claude-desktop.cmd` with the same options.

3. **Ask the agent.** For example: *"Call swing_health, then describe the main window and the menus of the app."*

The agent and the MCP server find each other through a token file in your user profile, so nothing else needs
configuring. To see it first without your own application, the [demo](#try-it-with-the-demo) takes about five
minutes.
