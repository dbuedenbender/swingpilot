# Troubleshooting

## The endpoint does not start

- `swingpilot.port` / `SWINGPILOT_PORT` must be set; without it the endpoint stays off.
- Check the stderr line `[swingpilot] listening on ...` or `could not start on port ...`.
- A port can only be used once. Use `port=0` to let the JVM pick one in tests, or a free port.
- *Unreleased:* if the port is busy, the Java agent tries again for 10 seconds, so that an application that restarts
  itself gets its port back. `could not start` appears only after that. `SwingPilotServer.start` in library mode tries
  once.
- An invalid pattern in `swingpilot.deny` or `swingpilot.sensitive`, or a `ref=` or `uid=` pattern, stops the start on
  purpose. The message names the pattern.

## `Cannot reach the app` right after the start

The application has not opened the endpoint yet. Call `swing_wait_for_window` first; it keeps waiting while the
endpoint is not reachable or the event thread is busy (`EDT_TIMEOUT`). Other tools fail at once.

## `swing_health` says `UNAUTHORIZED`

- Since 0.3.0 the endpoint requires a token by default; without `token=` it uses `token=auto`. Let the MCP server
  read the token file (same OS user), or pass the same static `SWINGPILOT_TOKEN` to both sides.
- The token file lives in `%LOCALAPPDATA%\SwingPilot\ports` (Windows) or `~/.swingpilot/ports`; it is deleted
  when the JVM exits.

## `HOST_REJECTED` or `ORIGIN_REJECTED`

The endpoint accepts only loopback requests with `Host: 127.0.0.1:<port>` (or `localhost`/`[::1]`) and no
`Origin`. Use `http://127.0.0.1:<port>`, not a machine name. For remote operation keep the endpoint on loopback
and use [SSH stdio](remote-access.md); a reverse proxy must rewrite `Host` to `127.0.0.1:<port>`.

## `NODE_NOT_FOUND` / `NODE_AMBIGUOUS`

- Call `swing_get_view` or `swing_find` and use a `ref` or `uid` from the current state.
- Refs are positional and can change when a popup/dialog opens; `uid` is stable for the component's lifetime.
- The error details contain candidate components; use `nth=` or a more specific selector.
- Older applications often do not call `setName()`; use `label=`, `text=`, `tooltip=` or `accessible=`.
- While a modal dialog is open, its components match first. `blockedBy` in an answer means that the target is behind
  the dialog.

## A table row is not found, or `TABLE_TOO_SLOW`

- `row=Code=SP01` compares the text that the table shows and finds only rows that are loaded.
  `swing_table action=rows where=Code=SP01` scrolls through the whole table.
- If `matchesComplete` is `false`, the search ran out of time. Continue with `from=<first unsearched row>`.
- `TABLE_TOO_SLOW` means that the search for the row took more than 20 seconds. Use the row index, or filter the table
  in the application first.

## The action answers `pending`

The listener did not return within the configured timeout (default 2 s). If `dialogs` is present, answer the modal
dialog first; otherwise wait and read the UI (`swing_idle`, `swing_get_view`, screenshot). Increase
`swingpilot.actionTimeoutMs` for slow legacy listeners.

## A text field does not commit

Legacy bindings often write on ENTER or focus loss. Use `swing_set_text` or `swing_type` with `commit=enter`,
`commit=focus` or `commit=tab`; `tab` needs a focused window.

## A window action reports done but the window is still open

Check `stillOpen` in the response of `swing_window action=close`, `accept` or `dismiss`. A close listener with
`DO_NOTHING_ON_CLOSE` or a validation failure keeps the window open.

## `swing_exec` is not available

`swing_exec` is opt-in: set `SWINGPILOT_EXEC=true` in the MCP server environment. The direct HTTP `/exec`
endpoint still reaches every operation when the endpoint itself is reachable.

## Recording user input does not start

- `too old for source=user`: the application runs with an older `swingpilot-agent.jar`. This needs a build from the
  current source.
- `READ_ONLY`: the endpoint is read-only. `FORBIDDEN`: `swingpilot.recorder` is switched off.
- `CONFLICT`: the application already has a recording. Stop or discard it; this also works after a restart of the MCP
  server.

## A replay stops before the first step

The plan needs a variable that was not given, or it contains `clicks` or `settleMs` outside the allowed range. The
message names it. See [Record and replay](record-replay.md#replay).

## Audit log

- No file is created unless `swingpilot.auditFile` / `SWINGPILOT_AUDIT_FILE` is set.
- The endpoint writes JSONL lines for write requests and errors; a failure is reported once on stderr.
- Tokens, request bodies, `text` and `value` parameters are intentionally not logged. Selectors are.
- The file rotates to `<name>.1` when it exceeds 8 MiB.

## Remote SSH

- The MCP client reports a JSON parse error or the connection closes immediately: something wrote to stdout.
  Use `ssh -T`, keep shell profiles/MOTD silent, and never merge stderr into stdout with `2>&1`.
- `UnsupportedClassVersionError`: `SWINGPILOT_JAVA` points at Java 7. Use the absolute path to a Java 11+
  executable in the remote wrapper.
- `UNAUTHORIZED`: the MCP server cannot read the remote token file. Run it as the same user as the application,
  set `SWINGPILOT_TOKEN_DIR`, or use the same static token on both sides.
- Plans, baselines and reports are written on the application host. Use the SSH port-forwarding variant in
  [Remote access](remote-access.md) when they must stay on the client.
- See [Remote access](remote-access.md) for the SSH configuration, forced command and long-running waits.

## Java 7 / old JVM

- The agent is compiled for Java 7, but the MCP server needs Java 11+.
- JDK 20+ cannot build the project (`--release 7` was removed); use JDK 11–19 or the build container.
- Java 7 is end-of-life; use the endpoint only where the agent is meant to drive the application.

## Build and CI

- `./mvnw -Pheadless verify` if no display is available.
- `-Dtest.laf=javax.swing.plaf.nimbus.NimbusLookAndFeel` changes the look and feel.
- Contract tests are skipped by default; set `-Dcontract.skip=false` and start the demo via
  `contract-tests/run.ps1`/`run.sh`.
- `./mvnw` in Git Bash fails with `CRYPT_E_REVOCATION_OFFLINE` when the machine cannot reach the certificate
  revocation list. That comes from the schannel-based curl of Git Bash, not from the project. Run Maven from an
  existing installation (for example the copy the wrapper already unpacked under `~/.m2/wrapper/dists`), or use
  `mvnw.cmd` from `cmd`/PowerShell on a machine that reaches the revocation list.
