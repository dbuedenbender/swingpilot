# Troubleshooting

The version numbers here name 0.3.0, the latest release. Attaching, launching and stopping apps, hot reload,
Spring support, drag and drop, the wait-before-action check and `mode=user` are *from 0.4.0*, the unreleased next
release.

## The endpoint does not start

- `swingpilot.port` / `SWINGPILOT_PORT` must be set; without it the endpoint stays off.
- Check the stderr line `[swingpilot] listening on ...` or `could not start on port ...`.
- `readonly`, `dangerous`, `strictSelectors` and `hotreload` accept only `true` or `false`. Any other value, an
  unknown agent argument, an invalid deny pattern or an invalid hotreload class folder entry keeps the endpoint
  off; the stderr line `[swingpilot] ...` names the reason.
- A token that contains a comma cannot be an agent argument; use `-Dswingpilot.token` or `SWINGPILOT_TOKEN`.
- A port can only be used once. Use `port=0` to let the JVM pick one in tests, or a free port.

## `swing_connect_app` fails (from 0.4.0)

Attach errors carry a stable code in the message and structured result:

| Code | Meaning | Next step |
|---|---|---|
| `ATTACH_API_UNAVAILABLE` | The MCP server runs on a JRE without the Attach API and no JDK was found | Install a JDK 11+ or point `JAVA_HOME` at one; the server automatically uses an installed JDK (`JAVA_HOME`, `JAVA_HOME_<version>_X64`, common JDK folders) to run the attach helper if the current runtime lacks `jdk.attach`. Or start the app with `-javaagent:swingpilot-agent.jar=port=8766` |
| `ATTACH_PERMISSION_DENIED` | The JVM belongs to another user or attaching is blocked | Run the MCP server as the same OS user as the application, or start it with `-javaagent:swingpilot-agent.jar=port=8766` |
| `ATTACH_PROCESS_NOT_FOUND` | The process has ended | Call `swing_list_apps` and choose a running PID |
| `ATTACH_DYNAMIC_AGENT_DISABLED` | The target refuses dynamic agent loading (JEP 451) | Start the target with `-XX:+EnableDynamicAgentLoading`, or with `-javaagent:swingpilot-agent.jar=port=8766` |
| `ATTACH_UNSUPPORTED_JVM` | The JVM cannot be attached to or blocks the agent (for example OpenWebStart JNLP) | Start the application with `-javaagent:swingpilot-agent.jar=port=8766` |
| `ATTACH_OWN_PROCESS` | The PID is the MCP server itself | Choose the application PID from `swing_list_apps` |
| `ATTACH_AGENT_JAR_MISSING` | `swingpilot-agent.jar` was not found | Use the release jar next to the MCP jar or set `-Dswingpilot.agentJar=/path/to/swingpilot-agent.jar` |

Manual checks for cases that are hard to produce in CI: run the MCP server on a JRE image without `jdk.attach` (or with `--limit-modules java.se`) and attach to a demo with an installed JDK present; run the target with `-XX:-EnableDynamicAgentLoading` on a JDK that supports the option; start a JVM as another OS user (from an administrator shell) and try to attach. The classification of all cases is covered by `AttachErrorsTest`.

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

## `NODE_DENIED`

The component, its parent or the component that would receive the mouse or key event at that point is locked by
`swingpilot.deny` / `SWINGPILOT_DENY`; the message names the matching pattern. This also applies when the named
selector is allowed but the click coordinates or a layer/glass pane/popup would reach a denied component. For
`swing_open_screen`, a `bean=` pattern matches the Spring bean name and a `class=` pattern matches the screen class;
the check runs before the bean or class is created or initialised, so no code of a denied screen runs. Choose
another target or coordinate, remove the matching `bean=`/`class=` pattern, or change the deny list at application
start.

## `FOCUS_REJECTED`

A `mode=user` click validates the field that currently has the focus before it runs. The click was not executed
because that field's `InputVerifier` refused to yield the focus; the message and `details.focusOwner` name the field
that kept the focus, including its text. Fix the value (for example with `swing_set_text`, or undo the invalid edit)
and click again. This also happens while the window is in the background.

## `NODE_NOT_FOUND` / `NODE_AMBIGUOUS`

- Call `swing_get_view` or `swing_find` and use a `ref` or `uid` from the current state.
- Refs are positional and can change when a popup/dialog opens; `uid` is stable for the component's lifetime.
- The error details contain candidate components; use `nth=` or a more specific selector.
- Older applications often do not call `setName()`; use `label=`, `text=`, `tooltip=` or `accessibility`.

## The action answers `pending`

If `dialogs` is present, the listener opened a modal dialog and the answer comes as soon as it is showing; answer
the dialog first. Without `dialogs`, the listener did not return within the configured timeout (default 2 s); ask
`swing_action_status` with the `actionId` until the action is finished. Do not repeat it. Increase
`swingpilot.actionTimeoutMs` for slow legacy listeners.

## `NODE_HIDDEN`, `NODE_DISABLED` or `NODE_COVERED` after waiting

An action waits up to `waitMs` (default 2 s) for its target to exist, be visible and enabled and not be blocked by a
modal dialog or visible glass pane. With `details.executed=false` the action did not run; the message and
`details.reason` give the last reason. The message names a blocking modal dialog (its title, or its name) or busy
glass pane. Answer the dialog, hide the glass pane, wait for loading, or pass a larger `waitMs` (up to 10000).
`swing_wait_for` is only needed for conditions beyond a ready target.

`NODE_COVERED` can also mean that another component is on top of the target at the click point (a label over a
button, for example). Clicks and hover use `mode=user` by default, so the answer names the covering component and
says that a user could not do this. Close or move the covering component, or use `swing_click mode=fire` to trigger
the button directly when the coverage is intended; `SWINGPILOT_CLICK_MODE=fire` restores the old default for calls
without a mode.

## `EDT_TIMEOUT` or `RESULT_UNKNOWN`

`EDT_TIMEOUT` with `details.executed=false` means that the application was busy and the action was cancelled before
it started; repeat it later. After `RESULT_UNKNOWN` the action may have run. See
[When an action does not simply answer done](actions.md#when-an-action-does-not-simply-answer-done).

## A text field does not commit

Legacy bindings often write on ENTER or focus loss. Use `swing_set_text` or `swing_type` with `commit=true`, or
send `swing_press_key key=ENTER` afterwards. A `mode=user` click on a button also moves the focus and thereby
commits a formatted field before the button's action runs.

## A window action reports done but the window is still open

Check `stillOpen` in the response of `swing_window action=close`, `accept` or `dismiss`. A close listener with
`DO_NOTHING_ON_CLOSE` or a validation failure keeps the window open.

## `swing_exec` is not available

`swing_exec` is opt-in: set `SWINGPILOT_EXEC=true` in the MCP server environment. The direct HTTP `/exec`
endpoint still reaches every operation when the endpoint itself is reachable.

## Audit log

- No file is created unless `swingpilot.auditFile` / `SWINGPILOT_AUDIT_FILE` is set.
- The endpoint writes JSONL lines for write requests and errors; a failure is reported once on stderr. Screen
  opens add a `screen` line with outcome `opened` or `rejected` and the bean or class name.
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
