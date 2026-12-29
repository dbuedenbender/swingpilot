# SwingPilot for Claude Code

SwingPilot gives Claude MCP tools for a running Java Swing desktop application: read the component tree, click,
type, select, answer dialogs, compare table rows and take screenshots. The plugin contains the MCP server launcher
and a skill that explains the setup and the workflow.

## Install

```bat
claude plugin marketplace add dbuedenbender/swingpilot
claude plugin install swingpilot@swingpilot
```

## Add the endpoint to the Swing app

No code change; the agent runs on Java 7+:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -jar YourApp.jar
```

Or as the Maven dependency `io.github.dbuedenbender:swingpilot-agent:0.3.0`, calling
`SwingPilotServer.startIfEnabled()` after the main window is visible and starting with `-Dswingpilot.port=8766`.
The MCP server needs Java 11+.

## What the plugin runs and downloads

On first start the launcher downloads `swingpilot-0.3.0.jar` from Maven Central
(`https://repo1.maven.org/maven2/io/github/dbuedenbender/swingpilot/0.3.0/`) into the plugin data directory and
verifies its SHA-256 (`2fa3bd9fb80acb8784bbd2381de39665b0fc0aa7d27389ce2049336f3bd4d840`) before running it. It starts
the Maven Central jar with Java 11+ (`java` on `PATH`, or the configured executable) and connects only to the
loopback endpoint in the app. It sends nothing to Maven Central or any other service after the download, has no
telemetry, and does not read credentials from the environment; the optional static token comes from the plugin
settings.

The MCP server exposes the `swing_*` tools. Write tools can change the application; start with read-only
(`-Dswingpilot.readonly=true`) for unfamiliar or production-like apps. See
[`docs/use-with-claude.md`](https://github.com/dbuedenbender/swingpilot/blob/main/docs/use-with-claude.md) and
[`SECURITY.md`](https://github.com/dbuedenbender/swingpilot/blob/main/SECURITY.md).

License: Apache-2.0. SwingPilot is not affiliated with Anthropic.
