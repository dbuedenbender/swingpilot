# Configuration

Endpoint (system property or environment variable):

| Property | Environment | Meaning |
|---|---|---|
| `swingpilot.port` | `SWINGPILOT_PORT` | Port on 127.0.0.1; the endpoint stays off without it |
| `swingpilot.token` | `SWINGPILOT_TOKEN` | Static token, `auto` (default) for a token file, or `none` to turn the check off |
| `swingpilot.tokenDir` | `SWINGPILOT_TOKEN_DIR` | Directory of the token files |
| `swingpilot.readonly` | `SWINGPILOT_READONLY` | `true` rejects every POST |
| `swingpilot.dangerous` | `SWINGPILOT_DANGEROUS` | `true` enables dangerous operations (closing windows, file tools outside the working directory); default `false` |
| `swingpilot.auditFile` | `SWINGPILOT_AUDIT_FILE` | Optional JSONL audit log for write requests; blank disables it |
| `swingpilot.notes` | | Notes for the agent, returned by `/health` |
| `swingpilot.deny` | `SWINGPILOT_DENY` | Comma-separated selectors of components that must not be driven |
| `swingpilot.strictSelectors` | `SWINGPILOT_STRICT` | `true` rejects actions whose selector matches several components |
| `swingpilot.actionTimeoutMs` | `SWINGPILOT_ACTION_TIMEOUT_MS` | Wait before an action answers `pending` (default 2000, 100–60000) |

The deny list takes names, types, `text=`, `label=` and `accessible=` selectors, for example
`-Dswingpilot.deny=printButton,text=Delete all`. A denied component cannot be driven directly or through a
child, its menu, the component that opens its context menu, its tab, its accelerator or mnemonic, ENTER on a
denied default button, or a robot click at its position. An invalid pattern keeps the endpoint from starting.

`swingpilot.auditFile` is optional: it appends one JSONL line per write request with time, path, operation,
selector, window and action, plus an error line with the stable code. Tokens, request bodies and text field
contents are never written.

MCP server: `SWINGPILOT_URL` (default `http://127.0.0.1:8766`), `SWINGPILOT_TOKEN`,
`SWINGPILOT_TOOLS` (`core`, `standard` or `all`, default `standard`), `SWINGPILOT_DANGEROUS` (default
`false`) and `SWINGPILOT_EXEC` (default `false`, enables `swing_exec`). The launchers read `SWINGPILOT_JAVA`
(Java 11+ executable, default `java`); the SSH wrappers also read `SWINGPILOT_JAR` and `SWINGPILOT_WORKDIR`.

SwingPilot uses its own names and port 8766, so FxPilot (8765) and SwingPilot can run side by side in one agent.
