# Changelog

## Unreleased

Most of the new features come from [FxPilot](https://github.com/dbuedenbender/fxpilot), the JavaFX sibling, and were
adapted to Swing: recording user input, the scroll, drag, popup and text tools, similar components in errors, the
Claude Code plugin and the Claude Desktop bundle. Entries under [Security](#security) name the released versions that
are affected, where this is known.

### New

Record and replay:

- `swing_record_start source=user` records what a person does in the application (clicks, text, selections, tables,
  menus, keys) as a plan for `swing_replay`. `swingpilot.recorder=false` turns it off, and
  `swingpilot.sensitive=<selectors>` marks components whose content must not be recorded. Text typed into password fields
  and password cells is replaced by variables before it leaves the application. The application does not show
  that it is being recorded, so tell the person. See [Record and replay](docs/record-replay.md).
- `swing_record_pause`, `swing_record_resume` and `swing_record_discard` work for both kinds of recording.
- `swing_replay` lists `dryRun` and `listSteps` in its schema.

Tools (48 instead of 38):

- `swing_scroll` and `swing_scroll_to` scroll by wheel notches or to a row, item, component or position.
  `swing_wheel` sends real wheel events, for example for CTRL+wheel zoom.
- `swing_drag` drags with synthetic mouse events to a component or by a distance.
- `swing_popup` opens or closes the drop-down of a combo box or menu and lists its items.
- `swing_text` clears, appends, replaces or selects a part of a text, and copies, cuts and pastes.
- `swing_step` steps a spinner, slider or scroll bar.
- `swing_set_value` sets the color of a `JColorChooser` (`#rrggbb`).
- `swing_selection action=all` selects everything; `action=rows` also works on trees.
- `swing_context_menu` with `item` and without `selector` fires an entry of the menu that is already open.
- `swing_window action=close force=true` closes a window that refuses to close. Unsaved changes are lost.
- `swing_press_key` types the characters of the number pad keys.

Dialogs and errors:

- While a modal dialog is open, selectors find the components a user can reach first. An action on a component behind
  the dialog still runs, but its answer has `blockedBy` and a `warning`.
- `accept` and `dismiss` also work in dialogs without a default button or ESCAPE binding, if exactly one button has a
  usual text such as OK or Cancel.
- `NODE_NOT_FOUND` lists components whose name or text contains the one given or is part of it, ignoring case. The
  details of an error, such as the candidates of an ambiguous selector, now reach the agent through the MCP server.
- `/health` reports `actionTimeoutMs`, `recording` and open `dialogs`. `/windows` reports `defaultButton`, `modality` and
  `blockedBy`.
- `swing_get_view` shows accessible names and lists custom components that have nothing else.

Tables:

- `raw=true` reads and compares model values instead of the shown text.
- `modifiers` for `action=click`, for example `CTRL` to add a row to the selection.
- `action=rows` reports `wholeTable`, `emptyRows` and a `warning` if rows stayed empty or the table changed while it was
  read.

Installation and documentation:

- Claude Code plugin in `plugins/swingpilot`, for use from a checkout, and scripts that build a Claude Desktop bundle
  (`.mcpb`).
- If its port is busy, the Java agent tries again for 10 seconds, so an application that restarts itself keeps its
  endpoint.
- New guides for [Claude](docs/use-with-claude.md), [other MCP clients](docs/use-with-other-clients.md) and
  [Gradle](docs/gradle.md), new references for [tools](docs/tools.md), [configuration](docs/configuration.md) and
  [error codes](docs/error-codes.md), a `SKILL.md` and an `llms.txt`.

### Breaking and behaviour changes

- `clicks` outside 1 to 3 and `settleMs` above 10000 are rejected with `INVALID_VALUE`; before, they were limited
  silently. Plans that contain such values have to be corrected.
- Spinner values outside the range of the spinner are rejected. `swing_type` and `typed=true` accept at most 10000
  characters.
- With `readonly` set to something other than `true` or `false`, for example `yes`, the endpoint starts read-only and
  prints a warning. Before, it was writable.
- While a modal dialog is open, `nth` and the first match can mean another component than before, because components of
  the dialog come first. Without `window`, calls use the open modal dialog if it blocks the focused window.
- A `uid` whose window is closed answers `STALE_UID` instead of `NODE_NOT_FOUND`.
- Several rows on a control that allows only one block of rows fail unless they are adjacent. Before, only the last one
  was selected.
- `swing_set_expanded` and `swing_tree` fail with `ACTION_FAILED` if the application refuses to expand or collapse.
- `where` searches the whole table for up to 20 seconds and reports with `matchesComplete` whether it got to the end.
  `where` and `action=cell` fall back to the model value if no row shows the text (`matchedBy=value`).
- Finding the row for an action by its text may take up to 20 seconds, whatever `swingpilot.actionTimeoutMs` says. The
  application stays usable during that time. After that the action fails with the new code `TABLE_TOO_SLOW` and has
  changed nothing.
- `swing_table action=sort` keeps the columns sorted before as secondary keys, like clicks on the headers. Before, it
  sorted by the new column only. `UNSORTED` still clears all.
- Selecting in a table (`swing_select`, `swing_selection`, `swing_table action=select`) ends an open cell edit first, as
  a click does. If the editor does not accept its value, the call fails with `ACTION_FAILED`. Before, the edit stayed
  open.
- Table snapshots hold up to 5000 rows instead of 1000. `diff` reads the same range as its snapshot.
- `swing_context_menu` waits up to 2 seconds for a menu that opens late, so a component without a context menu fails
  later than before.
- The MCP server runs requests in the order it received them; before, two actions sent back to back could swap places.
  Only reads that follow each other overlap.
- `swing_retry` repeats a tool that changes the UI if the error proves that the action did not start; before, it needed
  `force=true`. The `retries` of `swing_replay` now follow the same rule. Before, a click whose listener failed could run
  several times.
- Boolean parameters accept `true` and `false` as text and reject any other text. Before, the MCP server ignored text in
  some of them, so `dryRun="true"` replayed the plan.
- `swing_replay` checks all steps before it runs the first one. The JUnit report counts only the steps that ran.
- With a deny list, some actions are refused as a precaution when SwingPilot cannot tell what they would reach, for
  example arrow keys in a group of radio buttons with one denied button.

### Fixes

Text and keys:

- ENTER on a text field (`commit=enter`, `swing_press_key`) could run the action of the field that had the focus before.
  It now runs the action of the field it was sent to.
- `swing_set_text` ignored `commit` and `typed` on an editable combo box, and `swing_type` did not work there.
- ENTER in an editable combo box selects the typed text before the default button of the window runs. As with a real
  key, the action listeners of the box can fire twice.

Tables, trees and selectors:

- If a cell edit was still open, `swing_table action=edit` could write into the wrong row, and `action=click` could hit the
  wrong one: ending the open edit re-sorted the table, and the action used the old position. The answer was `done`. This
  was reproduced with 0.3.0. `edit`, `click` and `lookup` now end the open edit first and follow the named row, or fail
  if it is gone. `swing_click` with `x` and `y` and `swing_drag` fail if another row has moved under the point.
- A failed table edit or lookup could leave the cell editor open, and the next edit then committed its content.
- An exception in a renderer or `toString()` of the application no longer breaks a read or the answer to an action that
  has already run.
- An invalid index for `selectRows` no longer clears the selection.
- `uid=` finds items of closed menus. `ref` paths of components in owned dialogs can be resolved.
- Selecting by index no longer renders all rows.

Endpoint:

- The token file exists before the endpoint answers its first request; before, an early request got a 401.
- An old JVM that is ending can no longer delete the token of its successor.
- A failed start leaves no token file and no open port behind, and its exception does not reach the application.

MCP server, record and replay:

- A cancelled action that was still waiting could be sent anyway.
- The MCP server gave up after 30 seconds although the endpoint can need longer, for example for large tables. It now
  waits 75 seconds for an action, 95 if the action has to find a table row by its text, and longer with `settleMs`.
- A request rejected with 401 is repeated once if the token file has changed. `swing_wait_for_window` keeps waiting while
  the endpoint is not reachable or the event thread is busy.
- `swing_record_stop` keeps the recording if the file cannot be written.
- A click on a password field no longer adds a variable that the replay then asks for.
- `swing_assert progress=...` passed on components that have no progress.
- `pin-release.sh` keeps the executable bit of `swingpilot-mcp.sh`.

### Security

If you use 0.1.0, 0.2.0 or 0.3.0, check these points in particular: a deny list that protects something important, plans
that were recorded with password input, and `SWINGPILOT_READONLY` set in `cmd.exe`.

Deny list (`swingpilot.deny`). In 0.1.0, 0.2.0 and 0.3.0 a denied component could still be driven. The three most serious
ways fired a denied button:

- a click on its window or container at the position of the button;
- a button in a table cell editor, by editing the cell or, in 0.3.0, clicking into it;
- ENTER as the default button of an internal frame.

The others, also in released versions:

- `commit=true` or `commit=enter` (0.2.0 and later) and a typed line break pressed a denied default button of the window;
- a click on the header or the arrow keys selected a denied tab;
- key bindings on a typed character or on the release of a key were not checked;
- neither were ENTER, SPACE and mnemonics in an open menu;
- SPACE in a selected table cell opened the cell editor and pressed a denied button in it (found in the code of the
  released versions, not tried there);
- ENTER sent to one text field could run the action of a denied one.

All of these are now refused with `NODE_DENIED`. [SECURITY.md](SECURITY.md#deny-list) describes what the list covers and
what it cannot stop.

Read-only mode and token:

- `set SWINGPILOT_READONLY=true && java ...` in `cmd.exe` sets the value with a trailing blank. All released versions then
  start a writable endpoint. Blanks are now ignored.
- In all released versions the MCP server sent the token from the token file to the host in `SWINGPILOT_URL` even if that
  was not this machine. It now sends it to loopback addresses only; another host needs `SWINGPILOT_TOKEN`.

Passwords in answers:

- In all released versions, reading a table cell that is drawn or edited with a password field returned the password.
  Such cells, list items and tree nodes now read as `***`, and conditions on such a column are refused.
- Copying from a password field with a key is refused even if the application allows it.
- CTRL+C, CTRL+X and other copy keys on a table, list or tree are refused if the selection contains a password cell or
  entry. Before, the password went to the clipboard in clear text. According to its code, 0.3.0 does this too; it was not
  tried there.
- Errors of actions on a password field or password cell no longer quote the text, also if a listener of the application
  put it into its exception.

Passwords in recorded plans. Plans recorded with a released version can contain a password in clear text in the cases
below. Check such plans, and change the passwords if the plans were shared.

- The login opened a dialog, so the action answered `pending`.
- The password was entered key by key with `swing_press_key` or `swing_hotkey`.
- It was entered into a password cell of a table, also through the open cell editor.
- A value marked `sensitive=true` (0.2.0 and later) also appeared in an assertion or a selector.

Secrets are now replaced by variables in all of these cases. [Record and replay](docs/record-replay.md#secrets) lists
what is still not recognised. `swing_replay` also replaces them in its messages, its console output and the JUnit report,
which could quote them before.

Launchers and logs:

- `swingpilot-mcp.cmd` and `swingpilot-mcp-ssh.cmd` could start a `java.exe` from the working directory instead of the
  one on the `PATH`. This affects all released versions that contain these files.
- An action that failed after it had answered `pending` printed its message to stderr, which could quote typed text. Now
  only the error code or exception class and the place are printed.
- The audit log and `lastError` include requests that were rejected for their token, `Host` or `Origin`.
- `ref=` and `uid=` patterns in the deny list stop the start with a clear message.

### Build

- CI checks that two builds produce identical jars, tests the plugin and bundle launchers on Linux and Windows, and runs
  CodeQL and a dependency review.
- The release workflow signs and attests the bundle, attests the SBOM, warns if the launchers still pin an older version,
  and stops if the release is already published.
- `pin-release` also updates the Claude Code plugin and the version in the documentation.
- The release package also contains `SECURITY.md`, `CONTRIBUTING.md`, `SUPPORT.md`, `CODE_OF_CONDUCT.md`, `SKILL.md` and
  `llms.txt`.
- A new test in the MCP module records input in the demo, replays the plan in a second demo and compares the result. It
  needs a display; `-Pheadless` skips it.

## 0.3.0 (2026-12-01)

### New

- Table rows by content: every table operation accepts `row=Column=Value[;Column=Value]` besides an index, so a
  row stays the same when the application re-sorts the table. `tableRows` gains `where` (matching indices) and
  `cells=true` (cell texts per row).
- `swing_table action=click` clicks into a cell by row and column (also double clicks) and names an active
  editor with its uid, so clients need no pixel coordinates computed from column widths.
- `swing_table action=lookup` opens the lookup dialog of a cell editor made of a field and a button (LOV panels),
  which `action=edit` could not handle.
- `swing_table action=rows snapshot=<name>` and `action=diff` compare the rows before and after a change
  (`key=<column>` matches rows the application moved).
- `commit` on `swing_set_text`/`swing_type` takes `enter` (same as `true`), `tab` (real focus change) or `focus`
  (focus listeners, also in the background); `swing_set_text typed=true` clears the field and types the text.
- Dialog entries in action answers name their `defaultButton`, the button that ENTER and `accept` press.
- `settleMs` on every write action reports modal dialogs that the application opens later through `invokeLater`.

### Breaking changes

- The endpoint requires a token by default. Without `token=` (or `swingpilot.token` / `SWINGPILOT_TOKEN`) it
  behaves like `token=auto` and writes a random token to the per-user token file, which the MCP server of the
  same OS user reads automatically. The open mode without a token now needs an explicit `token=none`.
  The contract runners start their read-only demo with `token=none` accordingly.

### Fixes

- MCP server: cancelling a request while an earlier one was still running blocked the worker of the cancelled
  request for good. After four such cancellations the server answered nothing more, and at the end of stdin the
  process did not exit.
- Endpoint: `/health` and the request counter used the static instance, so a concurrent `stop()` could turn a
  request into a 500 with a `NullPointerException`.
- `install-claude-code.ps1` and `install-claude-code-ssh.ps1` no longer abort under Windows PowerShell 5.1 when
  `claude mcp remove` finds no existing `swingpilot` entry.

### Security

- On Windows the token file gets an ACL with a single entry for the current user instead of the ACL inherited
  from the directory, which matters with a shared `swingpilot.tokenDir`.
- All GitHub Actions are pinned by commit SHA, including `gitleaks-action`, `cosign-installer` and
  `attest-build-provenance`.

### Build

- The coverage gate of the MCP server rises from 68 % to 75 % (measured: 79 %).

### Known limitations

- Refs are positional: when a popup or a second dialog opens, refs fetched before can stop resolving. Use the
  `uid` of a component, or fetch a ref right before using it.
- Clicks report `done` without checking what the click caused. `swing_window` reports `stillOpen` after
  `close`, `accept` and `dismiss`; after a click that should close a dialog, check with `swing_list_windows`
  or `swing_assert`.
- Dialogs that the application opens later through `invokeLater` are reported only when the action sets
  `settleMs`; the default is 0.
- The internal state of custom painted components is not readable unless they expose it through component or
  accessible names; it is visible in screenshots only.
- Robot actions (`swing_robot_click`, `swing_robot_drag`) use screen coordinates, which can be off on
  high-DPI setups; verify them per environment.
- macOS is not tested; CI covers Linux (window tests with Xvfb, contract tests on Java 7) and Windows (unit
  tests without a display).

## 0.2.0 (2026-11-30)

### Agent ergonomics and correctness

- `swing_exec` is opt-in with `SWINGPILOT_EXEC=true`; the normal profiles no longer expose raw endpoint access
  by default.
- `swing_set_text` and `swing_type` accept `commit=true`, which sends ENTER for bindings that write on Enter
  or focus loss.
- Boolean request parameters are parsed strictly; `yes`, `1` or other typos return `INVALID_VALUE` instead of
  silently becoming `false`.
- `swing_window` reports `stillOpen` after `close`, `accept` and `dismiss`, so an ignored close is visible.
- `selectRows` rejects several rows on a `SINGLE_SELECTION` table or list instead of silently keeping the last.
- `swing_click_menu` finds a `JMenuBar` placed inside a panel, not only one on the root pane.
- `swing_get_node` and `swing_get_view` report icon class and `ImageIcon` description for icon-only controls.
- `swing_get_view` marks `truncated` only when another interesting node exists.
- Replay fails before the first step when a `${variable}` has no value, instead of typing the placeholder.
- Replay CLI gains `--dry-run` and `--list-steps`, and `swing_set_text`/`swing_type` accept
  `sensitive=true` for custom password widgets.
- MCP instructions mark every UI text as untrusted data and keep `swingpilot.notes` as operator-provided.

### Security hardening

- `swingpilot.dangerous` is now disabled by default. Closing windows and file tools outside the working
  directory require an explicit `-Dswingpilot.dangerous=true` (or `SWINGPILOT_DANGEROUS=true`); the MCP server
  follows the same default.
- `token=auto` deletes its token file only when it still contains the server's own token, so a late shutdown
  hook of an older JVM cannot remove the token of a newer instance on the same port.
- New `swingpilot.auditFile` / `SWINGPILOT_AUDIT_FILE`: optional JSONL audit trail for write requests and errors
  (time, path, operation, selector, window, action and stable error code; no tokens, bodies or text values).
- `/health` reports `readonly`, `dangerous`, `token` and `audit` so clients can see the active security posture.
- The endpoint warns on stderr when it starts without a token or with dangerous operations enabled.
- `swing_screenshot_diff` now uses the path returned by `ToolPolicy` after symlink resolution, so the checked
  path is also the path used for reads and writes.
- New opt-in `-Pjdk11-toolchain` profile: Maven may run on JDK 20+ and compile the Java 7 agent and demo with a
  configured JDK 11 toolchain. See `docs/build-toolchain.md`.
- New `scripts/ssh-smoke.sh` for a quick MCP stdio ping over SSH.

### Remote access over SSH

- New [remote access guide](docs/remote-access.md): run the MCP server on the application host and carry its
  stdio protocol over SSH, so the endpoint stays on `127.0.0.1` and needs no HTTPS.
- New wrappers `scripts/swingpilot-mcp-ssh.sh`/`.cmd` set a working directory, the `standard` profile and
  `SWINGPILOT_DANGEROUS=false`, and accept `SWINGPILOT_JAVA`, `SWINGPILOT_JAR` and `SWINGPILOT_WORKDIR`.
- New `scripts/install-claude-code-ssh.ps1`/`.cmd` and `scripts/install-claude-desktop-ssh.ps1`/`.cmd` register
  the MCP server as an SSH stdio command.
- The launchers `swingpilot-mcp.sh`/`.cmd` honor `SWINGPILOT_JAVA`, so the MCP server can use JDK 11+ while the
  target application keeps its Java 7 runtime.
- No endpoint or protocol change: the agent still binds to loopback and all remote file operations are relative
  to the MCP server's working directory.

## 0.1.0 (2026-11-28)

First version. Derived from FxPilot 1.1.1 (security release, commit `b3f204f`); see NOTICE.

### Endpoint (`swingpilot-agent.jar`, Java 7)

- Java agent (`-javaagent:swingpilot-agent.jar=port=8766,token=auto`) and library (`SwingPilotServer.start`).
- Reading: windows, component tree, compact view, single components, matches, screenshots (painted or robot).
  Tables, lists, combo boxes and trees report the texts their renderers show.
- Selectors: name, type (also subclasses), `text=` (also with the text's blanks trimmed), `text*=`, `tooltip=`
  for icon-only buttons, `label=`, `accessible=`, `ref=`, plus `within` and `nth`.
- Panels with a titled border show their caption as `title`, also in the compact view, and `title=` finds them,
  e.g. as a scope: `within=title=Recipe`.
- Actions: click, hover, set text, type, keys and key combinations, select, values, check boxes, trees, menus,
  context menus, tables (read, edit through the cell editor, sort, select), tabs, windows, robot click and drag.
- One operation registry backs both the direct action endpoints and `/exec`; `GET /operations` lists the read and
  write operations, so clients do not have to hardcode which requests need POST.
- Tables: columns report the header text the user sees (and the model name); combo boxes used as cell renderers
  report their text instead of the value. `tableRows` reads all rows of tables that load rows only when shown
  (database paging) by scrolling through them chunk by chunk, and restores the scroll position.
- Table edits click into the cell first, so the table selects the row before the editor starts (data-bound
  editors such as Oracle BC4J list bindings write into the selected row). Combo box editors pick the item by
  the text they show, also when a panel of labels renders it; check box editors are not clicked.
- Modal dialogs: an action that opens one answers `pending` with the open dialogs (title, message, buttons);
  reads keep working, and `accept` / `dismiss` answer the dialog.
- Security as in FxPilot 1.1.1: loopback only, Host and Origin checks against DNS rebinding, token with
  `token=auto` (deleted on JVM exit), POST with client header, 1 MiB body limit, at most 8 request threads,
  read-only mode, `Error` answered with 500 `INTERNAL_ERROR`.
- Deny list (`swingpilot.deny`) that also covers menus, context menus, tabs, accelerators, mnemonics,
  window-wide key bindings, the default button and robot clicks.
- Stable `uid` handles that survive popups/dialogs; positional `ref` paths remain for compatibility.
- Structured error details with candidate components for `NODE_NOT_FOUND`/`NODE_AMBIGUOUS`, and a configurable
  action timeout (`swingpilot.actionTimeoutMs`).
- Tree output is capped (`limit`, default 2000) and marked `truncated`; `/health` reports version, uptime and
  request count.
- Password fields are never returned and cannot be matched by text.

### MCP server (`swingpilot.jar`, Java 11)

- 38 `swing_*` tools in the profiles core, standard (default) and all; `swing_exec` reaches every operation.
- Reads and writes run concurrently (read/write lock), while replies keep request order; `swing_retry` refuses
  UI-changing tools unless `force=true`.
- Record and replay with `${variables}`; plans carry `planVersion`, malformed plans fail before the first step,
  and replay results include structured content. Text typed into password fields is stored as `${password}` and
  must be passed on replay. Replay CLI: `java -jar swingpilot.jar --replay plan.json`.
- `SWINGPILOT_URL`, `SWINGPILOT_TOKEN`, `SWINGPILOT_TOOLS`, `SWINGPILOT_DANGEROUS`.

### Known limitations

- Refs are positional: when a popup or a second dialog opens, refs fetched before can stop resolving. Fetch a
  ref right before using it.
- Window actions (`close`, `dismiss`) and clicks report `done` without checking that a dialog really closed.
- Cell editors made of a panel with a button that opens a lookup dialog are not supported by table edit; click
  the cell and the button instead.
- `swing_click_menu` needs the menu bar set on the root pane; menu bars placed inside a panel are not found.
- Text fields whose binding commits on Enter or focus loss need an explicit Enter after typing.
- Dialogs an application opens later through `invokeLater` are not reported with the action's answer.
- Icons are not reported, so icon-only state (e.g. arrow buttons) is visible only in screenshots.

### Build and tests

- Built with JDK 11 (reference); JDK 12-19 work too. The build fails fast at `validate` on other JDKs
  (`maven-enforcer-plugin`), because JDK 20+ cannot compile for Java 7 any more.
- `build.Dockerfile` pins JDK 11, Maven 3.9.16 and Xvfb for a reproducible build without a local JDK 11-19.
- Release bundle (`scripts/build-release.ps1`/`.sh`) contains agent, MCP server, demo, docs, plans, scripts,
  SBOM and per-file checksums; the release workflow signs jars/SBOM and attests provenance.
- `-Pheadless` runs unit tests without a display; the default build runs the window tests.
- SpotBugs, randomized parser/selector tests, a CycloneDX SBOM (`-Psbom`), cosign signatures and
  build-provenance attestations support release hardening.
- Agent and demo compiled with `--release 7`.
- Contract tests over HTTP against the demo on a Java 7 JVM, plus replay of `examples/plans`; the normal build
  skips them (`-Dcontract.skip=true`), the runners set `-Dcontract.skip=false`.
