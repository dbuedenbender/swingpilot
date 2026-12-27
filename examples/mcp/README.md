# MCP configurations

The full guides are [Use with Claude](../../docs/use-with-claude.md) and
[Use with other clients](../../docs/use-with-other-clients.md) (VS Code, IntelliJ IDEA, Cursor, Codex, Gemini CLI).
[`generic-mcp.json`](generic-mcp.json) works for most of them. If `java` on the `PATH` is older than 11, write the full
path of a newer one.

## Claude Code

```bat
claude mcp add --scope user swingpilot ^
  -e SWINGPILOT_URL=http://127.0.0.1:8766 ^
  -- java -jar C:\path\to\swingpilot.jar
```

Check the registration:

```bat
claude mcp list
```

Inside Claude Code, `/mcp` shows the connection and available tools.

## Claude Desktop

Copy [`claude-desktop.json`](claude-desktop.json) into your MCP configuration and replace the jar path.

Windows configuration file:

```text
%APPDATA%\Claude\claude_desktop_config.json
```

After changing the file, quit Claude Desktop completely and start it again.

## Token

By default the endpoint uses `token=auto`, and the MCP server reads the token file of the same OS user; no
configuration is needed. For a static token, add it to the MCP environment:

```json
"env": {
  "SWINGPILOT_URL": "http://127.0.0.1:8766",
  "SWINGPILOT_TOKEN": "your-token"
}
```

The app must be started with the same token:

```bat
-javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=your-token
```

## Multiple applications

Every app runs on its own port. The MCP server keeps `SWINGPILOT_URL` as the default and every SwingPilot tool accepts an optional `port` argument.
