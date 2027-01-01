# Troubleshooting

## The endpoint does not start

- `swingpilot.port` / `SWINGPILOT_PORT` must be set; without it the endpoint stays off.
- Check the stderr line `[swingpilot] listening on ...` or `could not start on port ...`.
- `readonly`, `dangerous` and `strictSelectors` accept only `true` or `false`. Any other value, an unknown agent
  argument or an invalid deny pattern keeps the endpoint off; the stderr line `[swingpilot] ...` names the reason.
- A token that contains a comma cannot be an agent argument; use `-Dswingpilot.token` or `SWINGPILOT_TOKEN`.
- A port can only be used once. Use `port=0` to let the JVM pick one in tests, or a free port.

## `swing_health` says `UNAUTHORIZED`

- Since 0.3.0 the endpoint requires a token by default; without `token=` it uses `token=auto`. Let the MCP server
  read the token file (same OS user), or pass the same static `SWINGPILOT_TOKEN` to both sides.
- The token and process registry files live in `%LOCALAPPDATA%\SwingPilot\ports` (Windows) or
  `~/.swingpilot/ports`; they are deleted when the JVM exits. Leftover registry files of dead processes are
  removed on startup or when the MCP server reads the registry.

## `HOST_REJECTED` or `ORIGIN_REJECTED`

The endpoint accepts only loopback requests with `Host: 127.0.0.1:<port>` (or `localhost`/`[::1]`) and no
`Origin`. Use `http://127.0.0.1:<port>`, not a machine name. For remote operation keep the endpoint on loopback
and use [SSH stdio](remote-access.md); a reverse proxy must rewrite `Host` to `127.0.0.1:<port>`.

## `NODE_NOT_FOUND` / `NODE_AMBIGUOUS`

- Call `swing_get_view` or `swing_find` and use a `ref` or `uid` from the current state.
- Refs are positional and can change when a popup/dialog opens; `uid` is stable for the component's lifetime.
- The error details contain candidate components; use `nth=` or a more specific selector.
- Older applications often do not call `setName()`; use `label=`, `text=`, `tooltip=` or `accessibility`.

## The action answers `pending`

The listener did not return within the configured timeout (default 2 s). If `dialogs` is present, answer the modal
dialog first; otherwise ask `swing_action_status` with the `actionId` until the action is finished. Do not repeat it.
Increase `swingpilot.actionTimeoutMs` for slow legacy listeners.

## `EDT_TIMEOUT` or `RESULT_UNKNOWN`

`EDT_TIMEOUT` with `details.executed=false` means that the application was busy and the action was cancelled before
it started; repeat it later. After `RESULT_UNKNOWN` the action may have run. See
[When an action does not simply answer done](actions.md#when-an-action-does-not-simply-answer-done).

## A text field does not commit

Legacy bindings often write on ENTER or focus loss. Use `swing_set_text` or `swing_type` with `commit=true`, or
send `swing_press_key key=ENTER` afterwards.

## A window action reports done but the window is still open

Check `stillOpen` in the response of `swing_window action=close`, `accept` or `dismiss`. A close listener with
`DO_NOTHING_ON_CLOSE` or a validation failure keeps the window open.

## `swing_exec` is not available

`swing_exec` is opt-in: set `SWINGPILOT_EXEC=true` in the MCP server environment. The direct HTTP `/exec`
endpoint still reaches every operation when the endpoint itself is reachable.

## Audit log

- No file is created unless `swingpilot.auditFile` / `SWINGPILOT_AUDIT_FILE` is set.
- The endpoint writes JSONL lines for write requests and errors; a failure is reported once on stderr.
- Tokens, request bodies, `text` and `value` parameters are intentionally not logged.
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
