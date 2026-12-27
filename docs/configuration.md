# Configuration

SwingPilot has two processes with separate settings: the endpoint inside the Swing application
(`swingpilot-agent.jar`) and the MCP server (`swingpilot.jar`), which the AI client starts. A setting for one of them
has no effect on the other, even where the names are the same (`SWINGPILOT_TOKEN`, `SWINGPILOT_DANGEROUS`).

This page describes the current source. Settings marked *unreleased* are not in 0.3.0 or older; the launchers
download version 0.2.0.

## Endpoint

Set them as a system property (`-Dswingpilot.readonly=true`) or as an environment variable of the application. A
system property wins over the environment variable.

| Property | Environment | Default | Meaning |
|---|---|---|---|
| `swingpilot.port` | `SWINGPILOT_PORT` | | Port on `127.0.0.1`, 0 to 65535. Without it the endpoint stays off; `0` picks a free port |
| `swingpilot.token` | `SWINGPILOT_TOKEN` | `auto` | `auto` writes a random token to the token file, `none` turns the check off, any other value is the static token |
| `swingpilot.tokenDir` | `SWINGPILOT_TOKEN_DIR` | see [Token](#token) | Directory of the token files |
| `swingpilot.readonly` | `SWINGPILOT_READONLY` | `false` | `true` rejects every POST with `READ_ONLY` |
| `swingpilot.dangerous` | `SWINGPILOT_DANGEROUS` | `false` | `true` allows `window action=close` |
| `swingpilot.deny` | `SWINGPILOT_DENY` | | Selectors of components that must not be driven, see [Deny list](#deny-list) |
| `swingpilot.sensitive` | `SWINGPILOT_SENSITIVE` | | *Unreleased.* Selectors of components whose content a recording of user input must not contain. A match on a cell renderer or editor covers the cells of its column. Password fields and password cells are recognised without it |
| `swingpilot.recorder` | `SWINGPILOT_RECORDER` | `true` | *Unreleased.* `false` turns the recording of user input off, and so does any other value except `true` |
| `swingpilot.strictSelectors` | `SWINGPILOT_STRICT` | `false` | `true` rejects an action whose selector matches several components with `NODE_AMBIGUOUS` |
| `swingpilot.actionTimeoutMs` | `SWINGPILOT_ACTION_TIMEOUT_MS` | `2000` | Wait before an action answers `pending`; values outside 100 to 60000 are moved to the nearest limit. The search for a table row by its text does not count |
| `swingpilot.auditFile` | `SWINGPILOT_AUDIT_FILE` | | Audit log, see [Audit log](#audit-log) |
| `swingpilot.notes` | | | Notes for the agent, returned by `swing_health`. In library mode also `SwingPilotServer.setNotes(...)` |

The Java agent takes two arguments, `port` and `token`. They win over the properties and variables:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true -jar YourApp.jar
```

With the unreleased source, blanks around `readonly` and the static token are ignored, and a `readonly` value that is
neither `true` nor `false` starts the endpoint read-only with a warning. Up to 0.3.0 only the exact text `true` counts:
`set SWINGPILOT_READONLY=true && java ...` in `cmd.exe` stores `true` with a trailing blank and leaves the endpoint
writable. Quote the assignment there: `set "SWINGPILOT_READONLY=true"`.

`swing_health` shows the active values of `readonly`, `dangerous`, `token` and `audit`, so you can check the result.

### Token

With `token=auto` the endpoint writes a random token to `<port>.token` in `%LOCALAPPDATA%\SwingPilot\ports` on Windows
and `~/.swingpilot/ports` elsewhere. Only the current user can read the file, and it is deleted when the JVM exits.
The MCP server of the same user reads it, so neither side needs a setting.

Use a static token when the two processes run as different users, and pass the same value to both. A shared
`swingpilot.tokenDir` is the alternative. With `token=none` every local process can use the endpoint.

### Deny list

`swingpilot.deny` is a comma-separated list. It accepts component names, types, and `text=`, `tooltip=`, `title=`,
`accessible=` and `label=` selectors, each also as `text*=` and so on for a part of the text:

```bat
java "-Dswingpilot.deny=printButton,text=Delete all" -javaagent:...
```

Quote the whole argument if a text contains a blank. `ref=` and `uid=` are not allowed, because they change with
every start. An invalid pattern keeps the endpoint from starting, so a typing error does not leave a button
unprotected.

An action on a denied component, or on something inside it, answers `NODE_DENIED`. [SECURITY.md](../SECURITY.md) lists
the indirect ways that are checked as well, such as menus, tabs and keys. `swingpilot.sensitive` uses the same
syntax.

### Audit log

`swingpilot.auditFile` appends one JSON line per write request (time, path, operation, selector, window and action)
and one line per error with its code. Tokens, request bodies and the `text` and `value` parameters are not written.
Selectors are, including their texts: `text=Invoice 4711` appears in the log. Above 8 MiB the file is renamed to
`<file>.1` and a new one starts.

The unreleased source also logs requests that were rejected before they reached an operation, such as `UNAUTHORIZED`.
Rejections before authentication write at most one line per code and second.

## MCP server

Environment variables of the process that the AI client starts:

| Variable | Default | Meaning |
|---|---|---|
| `SWINGPILOT_URL` | `http://127.0.0.1:8766` | Endpoint of the application. A `port` argument of a tool replaces the port for that call |
| `SWINGPILOT_TOKEN` | | Static token of the endpoint named in `SWINGPILOT_URL`; without it the token file is read |
| `SWINGPILOT_TOKEN_DIR` | as above | Directory of the token files |
| `SWINGPILOT_TOOLS` | `standard` | Tool profile `core`, `standard` or `all`, see [Tools](tools.md#profiles) |
| `SWINGPILOT_DANGEROUS` | `false` | `true` allows `swing_window action=close` and files outside the working directory |
| `SWINGPILOT_EXEC` | `false` | `true` enables `swing_exec`, which reaches every endpoint operation |

Closing a window needs `dangerous` on both sides. Profiles only decide which tools the agent sees; they are not a
security boundary.

Relative paths of plans, baselines and reports are resolved against the working directory of the MCP server, which
the AI client sets.

## Launchers

The scripts in [`scripts/`](../scripts/README.md) download `swingpilot.jar`, check its SHA-256 and start it:

| Variable | Read by | Meaning |
|---|---|---|
| `SWINGPILOT_JAVA` | all launchers | Java 11 or newer for the MCP server, default `java` |
| `SWINGPILOT_VERSION` | `swingpilot-mcp.cmd`, `.sh` | Another published version instead of the pinned one |
| `SWINGPILOT_SHA256` | `swingpilot-mcp.cmd`, `.sh` | Expected SHA-256 of the download |
| `SWINGPILOT_JAR` | SSH wrappers, plugin launcher | Local `swingpilot.jar`; nothing is downloaded |
| `SWINGPILOT_WORKDIR` | SSH wrappers | Working directory for plans, baselines and reports |

The settings of the Claude Code plugin are listed in its [README](https://github.com/dbuedenbender/swingpilot/blob/main/plugins/swingpilot/README.md#settings).

## Several applications

Give each application its own port. The MCP server uses `SWINGPILOT_URL` as the default, and every tool accepts
`port` for another application on the same machine. FxPilot uses port 8765 and its own names, so both can be
registered in one client.
