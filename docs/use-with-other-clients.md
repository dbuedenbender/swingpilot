# Use SwingPilot with other MCP clients

The SwingPilot MCP server speaks MCP over stdio, so any client that can start a local MCP server can use it. For
Claude see [Use with Claude](use-with-claude.md).

Every client needs the same three values:

| | Value |
|---|---|
| Command | Java 11 or newer, best as a full path |
| Arguments | `-jar` and the path of `swingpilot.jar` |
| Environment | `SWINGPILOT_URL=http://127.0.0.1:8766` |

The formats below are those of the clients at the time of writing. They have not been tested with SwingPilot in each
client, and names of menus and files can change; the documentation of the client decides.

## 1. Get the jar

Download `swingpilot.jar` from the [releases](https://github.com/dbuedenbender/swingpilot/releases), or build it with
`mvnw.cmd clean verify` (`swingpilot-mcp/target/swingpilot.jar`). To download version 0.2.0:

```powershell
New-Item -ItemType Directory -Force "$env:LOCALAPPDATA\SwingPilot" | Out-Null
Invoke-WebRequest -UseBasicParsing https://github.com/dbuedenbender/swingpilot/releases/download/v0.2.0/swingpilot.jar -OutFile "$env:LOCALAPPDATA\SwingPilot\swingpilot-0.2.0.jar"
Get-FileHash "$env:LOCALAPPDATA\SwingPilot\swingpilot-0.2.0.jar"
```

```sh
mkdir -p ~/.cache/swingpilot
curl -fLo ~/.cache/swingpilot/swingpilot-0.2.0.jar https://github.com/dbuedenbender/swingpilot/releases/download/v0.2.0/swingpilot.jar
sha256sum ~/.cache/swingpilot/swingpilot-0.2.0.jar
```

The SHA-256 of this file is `1100352fcc4ae1b24e68bac2836071b599ba4f490d3ea90b264a8e92cee6b2ad`.

The launchers `scripts/swingpilot-mcp.cmd` and `.sh` do both steps and can be the command instead; see
[`scripts/README.md`](../scripts/README.md#launcher-without-an-installer).

## 2. Start your application with the agent

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true -jar YourApp.jar
```

The MCP server finds the generated token itself. A static token goes into the environment as `SWINGPILOT_TOKEN`.

## 3. Register the MCP server

### Common format

Many clients read this JSON. In JSON, write every backslash twice:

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

| Client | Where it goes |
|---|---|
| Cursor | `~/.cursor/mcp.json`, or `.cursor/mcp.json` in the project |
| Junie (IntelliJ IDEA) | `~/.junie/mcp/mcp.json`, or `.junie/mcp/mcp.json` in the project |
| AI Assistant (IntelliJ IDEA) | The MCP page of the AI Assistant settings, as JSON |
| Gemini CLI | `~/.gemini/settings.json`, or `.gemini/settings.json` in the project |

[`examples/mcp/generic-mcp.json`](https://github.com/dbuedenbender/swingpilot/blob/main/examples/mcp/generic-mcp.json) is a file to copy.

### VS Code

VS Code uses the key `servers` in `.vscode/mcp.json`:

```json
{
  "servers": {
    "swingpilot": {
      "type": "stdio",
      "command": "C:\\path\\to\\jdk-11\\bin\\java.exe",
      "args": ["-jar", "C:\\path\\to\\swingpilot.jar"],
      "env": { "SWINGPILOT_URL": "http://127.0.0.1:8766" }
    }
  }
}
```

The tools are available to Copilot Chat in agent mode.

### Codex

```bat
codex mcp add swingpilot --env SWINGPILOT_URL=http://127.0.0.1:8766 -- C:\path\to\jdk-11\bin\java.exe -jar C:\path\to\swingpilot.jar
```

or in `~/.codex/config.toml`:

```toml
[mcp_servers.swingpilot]
command = 'C:\path\to\jdk-11\bin\java.exe'
args = ["-jar", 'C:\path\to\swingpilot.jar']

[mcp_servers.swingpilot.env]
SWINGPILOT_URL = "http://127.0.0.1:8766"
```

## 4. First prompt

> Call `swing_health` and `swing_get_view`. Tell me which window is open and list the main controls. Follow the notes
> that `swing_health` returns.

[`SKILL.md`](../SKILL.md) holds the workflow and the rules in short form. You can add it to the instructions of your
client, for example to `AGENTS.md`.

## Number of tools

The default profile lists 42 tools (35 up to version 0.3.0). If a client limits the number, set
`SWINGPILOT_TOOLS=core` for 16 tools. See [Profiles](tools.md#profiles).

## If it does not work

| Symptom | Check |
|---|---|
| The server does not start | Run the command in a terminal. `java -version` must report 11 or newer |
| `Cannot reach the app` | The application runs with the agent and on the port in `SWINGPILOT_URL` |
| No tools in the client | The server is enabled in the client, and the client is in its agent mode |

Read-only mode, the deny list and the other safety settings belong to the application and work the same with every
client: [Safety](use-with-claude.md#safety).
