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
- `swingpilot-maven-plugin` (from 0.4.0) – Maven plugin with goal prefix `swingpilot`, compiled for Java 8 and bundling
  the matching agent and MCP server jars; provides `help` and `run`. Further Maven goals build on this module.
- `examples/swing-demo` – Java 7 demo and contract-test target.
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
| EDT | `Edt` (timeouts, pending answers), `EdtTask` (runs or is cancelled, never both), `PendingActions`, `Settle`, `UncaughtExceptions` |
| Selectors | `Selectors`, `VisibleText` (HTML captions), `InferredLabel`, `ComponentRegistry` (`uid`) |
| Read model | `NodeInfo`, `TreeInfo`, `CellText`, `WindowInfo`, `Screenshots` |
| Actions | `Actions`, `InputOps`, `MenuOps`, `TableOps`, `WindowOps` |
| Spring | `SpringContexts` (reflection only, weak references, bounded search), `SpringBeans` (bean definitions only, no creation, no property values), `OpenScreen` (opens window/panel beans or classes on the EDT, reuses open screens) |
| Security | `DenyList`, `Policy`, `HotReload`, `ClassFile`, `ClassChanges`, `ClassSnapshots`, `TokenFile`, `AuditLog` |
| Shared | `internal/Json`, `internal/TokenFiles` (token and PID registry files) |

The agent package is intentionally flat: most classes are package-private, which keeps the API surface small.
Subpackages would force public classes and widen the API.

## MCP layers

- `SwingPilotMcpServer` – stdio JSON-RPC, lifecycle, read/write scheduling, cancellation.
- `ToolCatalog` - 47 tool definitions, profiles and annotations.
- `ToolHandlers` – composite tools (wait, screenshot, batch, retry, menus); read operations go through `/exec`.
- `ToolSchemas` / `ToolPolicy` – schema helpers and dangerous/path policy.
- `Recorder` / `NodeAssert` / `Replayer` / `ReplayCli` / `Plan` – recording, assertions, replay and CLI.
- `JUnitReport` / `ValueMask` – replay report, and masking of variable values in replay output.
- `EndpointClient` – HTTP client, timeouts and token lookup.

## Design decisions

- **Java 7 agent** so old applications can load it unchanged; Java 11 for the MCP process.
- **No dependencies in the agent** – custom `Json` and `com.sun.net.httpserver` keep the injected jar small.
- **Loopback + token + Host/Origin checks** – the endpoint is local, but not reachable from web pages.
- **Remote access over SSH stdio** – the MCP server runs on the application host and SSH carries its stdio;
  the endpoint stays on loopback and the agent gets no TLS or remote-bind mode. See
  [Remote access](remote-access.md).
- **One operation registry** – direct endpoints and `/exec` cannot drift apart. The MCP `swing_exec` tool is
  disabled by default (`SWINGPILOT_EXEC=true`) so the normal profiles do not expose the raw registry.
- **Package-private agent** – only the agent and server entry points are public.
