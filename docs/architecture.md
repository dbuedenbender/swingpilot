# Architecture

```
MCP client (Claude, IDE, ...)
   |  JSON-RPC over stdio
   v
swingpilot-mcp  (Java 11, own process)
   |  HTTP on 127.0.0.1 + token
   v
swingpilot-agent (Java 7, inside the Swing app)
   |  EDT
   v
Swing components
```

## Modules

- `swingpilot-agent` – endpoint, agent and reusable library. Compiled for Java 7, no runtime dependencies.
- `swingpilot-mcp` – MCP server, tool catalog, record/replay and replay CLI. Compiled for Java 11.
- `examples/swing-demo` – Java 7 demo and contract-test target.
- `plugins/swingpilot`, `mcpb` – Claude Code plugin and Claude Desktop bundle: Node launchers for `swingpilot.jar`.
- `contract-tests` – black-box HTTP tests against a running demo.

`swingpilot-mcp` depends on `swingpilot-agent` only for the shared `internal.Json`/`TokenFiles` classes; the shade
filter copies only `internal/**` and leaves the endpoint out. If this contract grows, extract a small
`swingpilot-common` module instead of widening the filter.

## Agent layers

| Layer | Classes |
|---|---|
| Lifecycle / HTTP | `SwingPilotAgent`, `SwingPilotServer` |
| Configuration | `Config`, `Params` |
| Dispatch | `Operations` (single registry for `/exec` and direct endpoints) |
| EDT | `Edt` (timeouts, pending answers), `Settle` (`settleMs`) |
| Selectors | `Selectors`, `ComponentRegistry` (`uid`), `Modality` (components in front of a modal dialog first) |
| Read model | `NodeInfo`, `TreeInfo`, `CellText`, `WindowInfo`, `Screenshots` |
| Actions | `Actions`, `InputOps`, `TextOps`, `WidgetOps`, `ScrollOps`, `DragOps`, `MenuOps`, `TableOps`, `RowSearch` (finds a row by its text in short passes), `WindowOps` |
| User recording | `UserRecorder` (state, routes, listeners), `RecorderText`, `RecorderChoices`, `RecorderTables`, `RecorderMenus`, `RecorderKeys` (input to steps), `RecorderSelector`, `RecorderSecrets`, `RecorderLog`, `InputOrigin` (tells SwingPilot's own events from a person's) |
| Security | `DenyList`, `EventGuard` (what a mouse event or key would reach), `Sensitive`, `Policy`, `TokenFile`, `AuditLog` |
| Shared | `internal/Json`, `internal/TokenFiles` |

The agent package is intentionally flat: most classes are package-private, which keeps the API surface small.
Subpackages would force public classes and widen the API.

## MCP layers

- `SwingPilotMcpServer` – stdio JSON-RPC, lifecycle, scheduling in the order of the requests, cancellation.
- `McpInstructions` – the instructions a client gets at the start, depending on the profile.
- `ToolCatalog` – 48 tool definitions, profiles and annotations.
- `ToolHandlers` – entry point of the handlers; `WaitTools`, `ImageTools`, `BatchTools`, `MenuTools` and `TableTools` (rows,
  snapshots, diff) hold the composite tools. Read operations go through `/exec`.
- `ToolSchemas` / `ToolPolicy` – schema helpers and dangerous/path policy.
- `RecordingSession` – the active recording, either `Recorder` (tool calls) or `UserRecording` (steps from the application).
- `NodeAssert` / `Replayer` / `ReplayCli` / `Plan` – assertions, replay and CLI.
- `SecretText` – replaces known secrets in plans and in the output of a replay.
- `EndpointClient` – HTTP client and token lookup.

## Design decisions

- **Java 7 agent** so old applications can load it unchanged; Java 11 for the MCP process.
- **No dependencies in the agent** – custom `Json` and `com.sun.net.httpserver` keep the injected jar small.
- **Loopback + token + Host/Origin checks** – the endpoint is local, but not reachable from web pages.
- **Remote access over SSH stdio** – the MCP server runs on the application host and SSH carries its stdio;
  the endpoint stays on loopback and the agent gets no TLS or remote-bind mode. See
  [Remote access](remote-access.md).
- **One operation registry** – direct endpoints and `/exec` cannot drift apart. The MCP `swing_exec` tool is
  disabled by default (`SWINGPILOT_EXEC=true`) so the normal profiles do not expose the raw registry.
- **User recording in the agent** – only the agent sees the events and can resolve a selector at the moment of the click.
  It sends finished steps; secrets are replaced before they leave the application.
- **Package-private agent** – only the agent and server entry points are public.
