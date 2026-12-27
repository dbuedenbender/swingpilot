# Use SwingPilot with Claude

Two things have to run:

1. **Your application with the agent.** `swingpilot-agent.jar` opens the endpoint inside the Swing application. It runs
   on Java 7 or newer.
2. **The MCP server.** `swingpilot.jar` gives Claude the `swing_*` tools. Claude Code or Claude Desktop starts it, and
   it needs Java 11 or newer.

Both files are in the [GitHub release](https://github.com/dbuedenbender/swingpilot/releases). The installers and the
plugin fetch the MCP server themselves; they download version 0.2.0. Tools and options marked as new in
[Tools](tools.md) need a build from source: run `mvnw.cmd clean verify` and pass the jar as shown below. Use the agent
and the MCP server from the same build.

## 1. Start the application with the agent

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true -jar YourApp.jar
```

`readonly=true` allows reading only; remove it when Claude may act. A token is generated and the MCP server of the same
user finds it, so there is nothing to copy. For Gradle see [Gradle](gradle.md), for a call in your own `main` method see
[Connecting your own application](../README.md#connecting-your-own-application).

## 2. Connect Claude

Choose one of these ways.

### Installer (Windows)

```bat
scripts\install-claude-code.cmd -Java C:\path\to\jdk-11\bin\java.exe
scripts\install-claude-desktop.cmd -Java C:\path\to\jdk-11\bin\java.exe
```

They download the released MCP server and check its SHA-256. `-Jar C:\path\to\swingpilot.jar` registers your own build
instead. All options are in [`scripts/README.md`](../scripts/README.md).

### Claude Code plugin, from a checkout

```bat
claude plugin marketplace add C:\path\to\swingpilot
claude plugin install swingpilot@swingpilot
```

`C:\path\to\swingpilot` is your checkout of this repository; the plugin is not listed in a public directory. It contains
the launcher of the MCP server and a skill that explains the workflow to Claude. It needs Node.js on the `PATH`. Its
setting "Local swingpilot.jar" starts your own build. See the
[plugin README](https://github.com/dbuedenbender/swingpilot/blob/main/plugins/swingpilot/README.md).

### Claude Desktop bundle, built locally

`scripts/build-mcpb.ps1` or `scripts/build-mcpb.sh` packs the MCP server into `swingpilot-<version>.mcpb`, which Claude
Desktop can open. No published release contains this file yet. Building it needs the `jar` tool of a JDK 11 or newer.

### By hand

Claude Code:

```bat
claude mcp add --scope user swingpilot -e SWINGPILOT_URL=http://127.0.0.1:8766 -- C:\path\to\jdk-11\bin\java.exe -jar C:\path\to\swingpilot.jar
```

Claude Desktop, in `%APPDATA%\Claude\claude_desktop_config.json`:

```json
{
  "mcpServers": {
    "swingpilot": {
      "command": "C:\\path\\to\\jdk-11\\bin\\java.exe",
      "args": ["-jar", "C:\\path\\to\\swingpilot.jar"],
      "env": { "SWINGPILOT_URL": "http://127.0.0.1:8766" }
    }
  }
}
```

Quit Claude Desktop completely and start it again afterwards.

For an application on another machine see [Remote access](remote-access.md).

## 3. First prompt

> Call `swing_health` and `swing_get_view`. Tell me which window is open and list the main controls.

Then, once actions are allowed:

> Open the Orders tab, find the orders with the status "open" and tell me which fields I can edit.

> Create a customer, save, and check that the status bar confirms it. Record the steps as `plans/new-customer.json`.

`/mcp` in Claude Code shows whether the server is connected.

## Safety

- Start with `-Dswingpilot.readonly=true` and a test system.
- Put buttons that print, post or delete on the deny list, for example
  `"-Dswingpilot.deny=printButton,text=Delete all"`.
- Describe risks in `swingpilot.notes`. Claude reads these notes with `swing_health` and is told to follow them.
- The MCP server tells Claude to treat all other text from the application as data. A model can still be misled by text
  on the screen; the deny list and read-only mode work independently of the model.
- What Claude reads, including screenshots and table contents, goes to the AI provider. Use test data where that
  matters.

[SECURITY.md](../SECURITY.md) has the threat model, [Configuration](configuration.md) all settings.

## If it does not work

| Symptom | Cause |
|---|---|
| `Cannot reach the app` | The application runs without the agent, on another port, or has ended |
| `UNAUTHORIZED` | The MCP server runs as another user, or only one side has a static token |
| `UnsupportedClassVersionError` when the server starts | `java` is older than 11; give the full path of a newer one |
| A tool is missing | It is in the profile `all`, or the MCP server is an older version |
| `EDT_TIMEOUT` right after the start | The application is still loading; use `swing_wait_for_window` |

More in [Troubleshooting](troubleshooting.md).
