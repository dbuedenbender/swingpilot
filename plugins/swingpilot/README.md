# SwingPilot for Claude Code

SwingPilot gives Claude MCP tools for a running Java Swing application: read windows and components, click, type,
select, answer dialogs, work with tables and take screenshots. The plugin contains the launcher of the MCP server and
a skill that explains the setup and the workflow.

The plugin is not listed in a plugin directory. It is used from a checkout of the repository.

## Use it from a checkout

For one session:

```bat
claude --plugin-dir C:\path\to\swingpilot\plugins\swingpilot
```

Permanently, with the marketplace file in the repository root:

```bat
claude plugin marketplace add C:\path\to\swingpilot
claude plugin install swingpilot@swingpilot
```

## Start the application with the agent

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true -jar YourApp.jar
```

`swingpilot-agent.jar` is part of the [GitHub releases](https://github.com/dbuedenbender/swingpilot/releases) and runs
on Java 7 or newer. `readonly=true` allows reading only; remove it when Claude may act.

## Settings

| Setting | Meaning |
|---|---|
| SwingPilot endpoint | default `http://127.0.0.1:8766` |
| Static token | only for an application started with `token=<secret>` |
| Tool profile | `core`, `standard` (default) or `all` |
| Java executable | Java 11 or newer for the MCP server; the application may use another Java |
| Local swingpilot.jar | starts your own jar instead of the pinned release, for example a local build |

## What the plugin downloads and runs

Without a local jar, the first start downloads `swingpilot.jar` of the pinned version from the GitHub release into
the plugin's data directory. If Claude Code does not name one (`CLAUDE_PLUGIN_DATA`), it is the cache directory of
`scripts/swingpilot-mcp`: `%LOCALAPPDATA%\SwingPilot` on Windows, `$XDG_CACHE_HOME/swingpilot` or `~/.cache/swingpilot`
elsewhere. The version and its SHA-256 are at the top of [`server/index.js`](server/index.js). A file
with another checksum is deleted and not started, and the cached jar is checked again at every start.

The launcher then runs the jar with Java. The MCP server talks to the endpoint inside the application over
`127.0.0.1`. After the download it contacts no other service, and it has no telemetry.

The tools can change data in the application. See
[`SECURITY.md`](https://github.com/dbuedenbender/swingpilot/blob/main/SECURITY.md) for the threat model.

License: Apache-2.0. SwingPilot is not affiliated with Anthropic.
