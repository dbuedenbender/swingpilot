# Use SwingPilot with other MCP clients

SwingPilot is a plain stdio MCP server. Any client that can start a local MCP server can use it: VS Code with
GitHub Copilot, IntelliJ IDEA with Junie or AI Assistant, Cursor, Codex, OpenCode and Gemini CLI. Claude has its
own guide with a plugin and a one-click bundle: [`use-with-claude.md`](use-with-claude.md).

*From 0.4.0*, if your project uses Maven, `mvn swingpilot:setup` copies the bundled server jar to a fixed folder and configures
Claude Code, Claude Desktop, Cursor, Codex and OpenCode for you, keeping existing settings and showing every
change before asking for confirmation. `mvn swingpilot:uninstall` removes those entries again. See
[Maven plugin](maven-plugin.md#setup-and-uninstall-goals). The manual steps below work without Maven and show
the individual configuration formats.

Every client needs the same three things:

| | Value |
|---|---|
| Command | `java` (Java 11 or newer) |
| Arguments | `-jar <path to swingpilot.jar>` |
| Environment | `SWINGPILOT_URL=http://127.0.0.1:8766` |

Each client stores these three values in its own config format.

## 1. Get the jars

Download the MCP server from Maven Central and keep it in one place. These are the same folders the SwingPilot
installers use.

Windows (PowerShell):

```powershell
New-Item -ItemType Directory -Force "$env:LOCALAPPDATA\SwingPilot" | Out-Null
curl.exe -fLo "$env:LOCALAPPDATA\SwingPilot\swingpilot.jar" https://repo1.maven.org/maven2/io/github/dbuedenbender/swingpilot/0.3.0/swingpilot-0.3.0.jar
```

Linux and macOS:

```sh
mkdir -p ~/.cache/swingpilot
curl -fLo ~/.cache/swingpilot/swingpilot.jar https://repo1.maven.org/maven2/io/github/dbuedenbender/swingpilot/0.3.0/swingpilot-0.3.0.jar
```

The agent that goes inside your app is the separate Java 7 artifact
`https://repo1.maven.org/maven2/io/github/dbuedenbender/swingpilot-agent/0.3.0/swingpilot-agent-0.3.0.jar`.

Maven Central publishes the SHA-256 next to each jar. The examples below use
`C:\Users\you\AppData\Local\SwingPilot\swingpilot.jar`; replace it with your path. JSON needs the backslashes
doubled.

With [JBang](https://www.jbang.dev) you can skip the download: use `jbang` as the command and
`io.github.dbuedenbender:swingpilot:0.3.0` as the argument.

## 2. Start your app with the endpoint

The MCP server only talks to an app that runs the SwingPilot endpoint:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -jar YourApp.jar
```

The Maven dependency `io.github.dbuedenbender:swingpilot-agent:0.3.0` and
`SwingPilotServer.startIfEnabled()` work as well; see
[Add the endpoint to your Swing app](use-with-claude.md#add-the-endpoint-to-your-swing-app). The token is generated
and picked up automatically, so no client config below needs one.

## 3. Register the MCP server

### VS Code (GitHub Copilot agent mode)

Run **MCP: Add Server** from the command palette, or add the server to `.vscode/mcp.json` in your project:

```json
{
  "servers": {
    "swingpilot": {
      "type": "stdio",
      "command": "java",
      "args": ["-jar", "C:\\Users\\you\\AppData\\Local\\SwingPilot\\swingpilot.jar"],
      "env": { "SWINGPILOT_URL": "http://127.0.0.1:8766" }
    }
  }
}
```

The top-level key in this file is `servers`. Newer VS Code versions also read a `.mcp.json` in the workspace root,
which uses the `mcpServers` format shown for Cursor below. Switch Copilot Chat to **Agent** mode; the SwingPilot
tools then appear under the tools button.

### IntelliJ IDEA: Junie

Open **Settings | Tools | Junie | MCP Settings** and click **Add**. Junie opens `~/.junie/mcp/mcp.json`, which
applies to all projects (`.junie/mcp/mcp.json` in a project root applies to that project only):

```json
{
  "mcpServers": {
    "swingpilot": {
      "command": "java",
      "args": ["-jar", "C:\\Users\\you\\AppData\\Local\\SwingPilot\\swingpilot.jar"],
      "env": { "SWINGPILOT_URL": "http://127.0.0.1:8766" }
    }
  }
}
```

### IntelliJ IDEA: AI Assistant

AI Assistant has its own MCP list, separate from Junie: **Settings | Tools | AI Assistant | Model Context Protocol
(MCP)**. Add a server, choose the JSON form and paste the same `mcpServers` block as for Junie.

### Cursor

`~/.cursor/mcp.json` applies to all projects; `.cursor/mcp.json` in a project root applies to that project only.
Use the same `mcpServers` block as for Junie. Cursor lists the server under **Settings | MCP**; enable it there if
it is off.

### Codex (CLI and IDE extension)

```bat
codex mcp add swingpilot --env SWINGPILOT_URL=http://127.0.0.1:8766 -- java -jar C:\Users\you\AppData\Local\SwingPilot\swingpilot.jar
```

The command writes the server to `~/.codex/config.toml`, which the CLI and the IDE extension share. This is the
TOML `codex mcp add` generates:

```toml
[mcp_servers.swingpilot]
command = "java"
args = ["-jar", 'C:\Users\you\AppData\Local\SwingPilot\swingpilot.jar']

[mcp_servers.swingpilot.env]
SWINGPILOT_URL = "http://127.0.0.1:8766"
```

`codex mcp list` shows the registration and `codex mcp get swingpilot` prints the effective command, arguments and
environment.

### OpenCode

Add a local server under `mcp.servers` in `~/.config/opencode/opencode.json` (all projects):

```json
{
  "$schema": "https://opencode.ai/config.json",
  "mcp": {
    "servers": {
      "swingpilot": {
        "type": "local",
        "command": ["java", "-jar", "C:\\Users\\you\\AppData\\Local\\SwingPilot\\swingpilot.jar"],
        "environment": { "SWINGPILOT_URL": "http://127.0.0.1:8766" }
      }
    }
  }
}
```

### Gemini CLI

Add the `mcpServers` block from the Junie section to `~/.gemini/settings.json` (all projects) or
`.gemini/settings.json` in a project root. Inside a session, `/mcp` shows whether the server is connected.

### Any other client

Most clients accept the `mcpServers` JSON from the Junie section. If a client asks for the fields one by one, use
the command, arguments and environment from the table at the top. Another ready-to-copy file is
[`examples/mcp/generic-mcp.json`](../examples/mcp/generic-mcp.json).

## First prompt

Start the app with the endpoint, then ask the agent:

> Call `swing_health` and `swing_get_view`. Tell me what window is open and list the main controls.

`swing_health` returns notes from the app's operator, for example buttons that print or write to production systems.
Clients without the Claude plugin do not get SwingPilot's workflow skill, so it helps to say in the first prompt
that the agent should respect those notes.

## Tool profiles

By default the MCP server exposes the `standard` profile (`SWINGPILOT_TOOLS` unset). Set
`SWINGPILOT_TOOLS=core` for a small set of read/act tools, `standard` for record/replay, tables, menus and windows,
or `all` for robot and extended tools. `swing_exec` is opt-in with `SWINGPILOT_EXEC=true`.

## Troubleshooting

| Symptom | Fix |
|---|---|
| The server does not start | Run the command from the table at the top in a terminal. `java -version` must report 11 or newer; machines that run an old app often have an old `java` on `PATH`, so use the full path to a newer `java.exe` as the command. |
| `Cannot reach the app` | The app is not running with the endpoint, or on another port than `SWINGPILOT_URL`. |
| The tools do not appear | The client is not in agent mode, or the server is registered but disabled in the client's MCP settings. |

Safety settings (read-only mode, deny list, dangerous operations) are the same for every client:
[`use-with-claude.md#safety`](use-with-claude.md#safety).
