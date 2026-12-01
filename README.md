# SwingPilot

**Give your Swing application an AI copilot – without rewriting it.**

SwingPilot connects an MCP-capable AI agent (Claude Code, Claude Desktop, IDE agents) to a running Swing
application. The agent can inspect the UI, click, type, select, navigate menus, tables, trees, tabs and modal
dialogs, take screenshots and assert state. It can also record what it did and replay the result as a regression
plan.

The application keeps running exactly as before: add one `-javaagent` flag. No source changes, no rebuild, no
migration. SwingPilot works with existing Java 7/8 desktop software **and** with current Swing applications.

**Start here:** [Download v0.2.0](https://github.com/dbuedenbender/swingpilot/releases/tag/v0.2.0) ·
[Try the five-minute demo](#try-it-with-the-demo) ·
[Connect your own Swing application](#connecting-your-own-application) ·
[Security model](SECURITY.md)

## Why teams try it

| You have | SwingPilot helps you |
|---|---|
| An older Java 7/8 desktop application | Add an AI-readable UI and repeatable checks without touching the source or upgrading the runtime |
| A legacy application that nobody wants to change | Explore screens, reproduce bugs, document workflows and build regression plans around it |
| A Swing application under maintenance | Let the agent navigate unknown screens, verify changes across tabs/dialogs/tables and replay plans after refactoring |
| A current Swing application | Add fast exploratory and smoke tests in development, record/replay for QA, and MCP access for your IDE agent |

### Existing older desktop software

Legacy Swing applications are often hard to test because the knowledge sits in the heads of a few people. SwingPilot
starts with the application you already ship:

- point the agent at the existing JAR or start script – no recompilation and no migration;
- find fields and buttons by name, label, visible text, tooltip or accessibility information, even when older
  screens never called `setName()`;
- record a business workflow once and replay it after a change;
- run it on Java 7 with an agent that has **no runtime dependencies**.

Start with `swingpilot.readonly=true`, let the agent map the screens, then allow actions step by step.

### Maintenance and further development

SwingPilot is built for the daily work on software that must keep running:

- verify a fix across every affected tab, dialog, table and tree – not just the one screen you changed;
- reproduce a bug exactly, record the steps and hand the plan to a colleague or to CI;
- compare screenshots before and after a change;
- let the agent explore screens you did not write yourself;
- keep regression knowledge in replayable plans instead of manual checklists.

The deny list, read-only mode and `swingpilot.dangerous=false` (the default) keep the agent away from printing,
posting, deleting or other real-world side effects while you build confidence.

### Current Swing applications

For new and actively developed Swing applications, SwingPilot is a fast feedback loop:

- ask the agent to walk through a screen, find a control and assert its state;
- record a smoke test for a release and replay it with `java -jar swingpilot.jar --replay plan.json`;
  `--list-steps` and `--dry-run` validate variables before any action runs;
- connect Claude Code, Claude Desktop or another MCP client without vendor lock-in;
- keep the agent outside the application process – the MCP server is a separate Java 11 process.

> SwingPilot is a development and test tool, not an unattended remote-control service for production systems.
> Use read-only mode and the deny list first; see [SECURITY.md](SECURITY.md) for the threat model.

## What makes it different

- **No rewrite.** The agent loads into the existing JVM with `-javaagent`; the application itself stays unchanged.
- **Java 7 as a first-class target.** The agent runs inside old applications; the MCP server runs on Java 11+.
- **One local endpoint.** Loopback-only HTTP, token, Host/Origin checks, read-only mode and a deny list.
- **Built for agents.** 38 MCP tools (raw `swing_exec` opt-in), compact view, stable `uid` handles, structured
  errors and replayable plans.
- **No vendor lock-in.** Plain Java, Apache-2.0, no runtime dependencies in the agent.
- **A sibling for JavaFX.** [FxPilot](https://github.com/dbuedenbender/fxpilot) does the same for JavaFX.

If you can start your application with `java`, you can try SwingPilot. The [demo quickstart](#try-it-with-the-demo)
takes about five minutes.

## Status

0.3.0 (2026-12-01) addresses table rows by content, clicks into cells, opens lookup editors, diffs table rows, reports late dialogs and their default button, and requires a token by default. 0.2.0 added SSH stdio remote access, an optional audit log and safer defaults. The agent
reads and drives the UI: clicks, text, keys, selections, menus, context menus, tables, trees, tabs, windows and
modal dialogs, with recording and replay. Contract tests run over HTTP against the demo on a Java 7 JVM, and
SwingPilot has been used against a large legacy Swing application (Java 7, Oracle BC4J/JClient bindings). Known
limitations are listed in [CHANGELOG.md](CHANGELOG.md).

## How it fits together

```
Agent (Claude Code, Claude Desktop ...)
   |  MCP (stdio, JSON-RPC)
   v
swingpilot.jar            MCP server, separate process, Java 11+
   |  HTTP on 127.0.0.1, token
   v
swingpilot-agent.jar      inside the Swing app, Java 7+, no dependencies
   |  event dispatch thread
   v
Swing components
```

## Build

Build with JDK 11 (the reference). JDK 12-19 work as well. The build enforces `11 <= JDK < 20` at `validate`,
because the agent and the demo are compiled for Java 7 (`--release 7`) and JDK 20 removed that. If `JAVA_HOME`
points at another JDK, Maven stops early with a hint instead of a compiler error:

```bat
set JAVA_HOME=C:\path\to\jdk-11
mvnw.cmd clean verify
```

Without a JDK 11-19 on the machine, the pinned build container (JDK 11, Maven 3.10.2 and Xvfb for the window
tests) runs the same build:

```bat
docker build -f build.Dockerfile -t swingpilot-build .
docker run --rm -v "%CD%:/workspace" -v swingpilot-m2:/root/.m2 swingpilot-build
```

On Linux or macOS use `-v "$PWD:/workspace"` instead of `%CD%`.

If Maven itself runs on JDK 20 or newer, keep `JAVA_HOME` there and select a JDK 11 toolchain with
`-Pjdk11-toolchain`; see [Building with a JDK 11 toolchain](docs/build-toolchain.md). The release workflow still
uses JDK 11 directly.

The normal build skips the contract tests; `contract-tests/run.ps1` and `run.sh` start the demo and pass
`-Dcontract.skip=false`.

Without a display, `mvnw -Pheadless verify` runs the unit tests only; `-Dtest.laf=...` selects another look and
feel for the window tests.

This produces:

| File | Java | Purpose |
|---|---|---|
| `swingpilot-agent/target/swingpilot-agent.jar` | 7 | Java agent and library for the target app |
| `swingpilot-mcp/target/swingpilot.jar` | 11 | MCP server and replay CLI |
| `examples/swing-demo/target/swing-demo.jar` | 7 | Demo app |

## Try it with the demo

Start the demo with the agent. Any Java 7 or newer runtime will do:

```bat
java -javaagent:swingpilot-agent/target/swingpilot-agent.jar=port=8766,token=auto -jar examples/swing-demo/target/swing-demo.jar
```

With `token=auto` (also the default without `token=`) the endpoint writes a random token to `%LOCALAPPDATA%\SwingPilot\ports\8766.token`
(`~/.swingpilot/ports` elsewhere), and the MCP server reads it from there. The file is deleted when the app exits.

Register the MCP server in Claude Code or Claude Desktop with the installers. `-Java` must point to Java 11 or
newer, because the `java` on the PATH is often older on machines that run Java 7 applications; the installers
check it:

```bat
scripts\install-claude-code.cmd -Jar swingpilot-mcp\target\swingpilot.jar -Java C:\path\to\jdk-11\bin\java.exe
scripts\install-claude-desktop.cmd -Jar swingpilot-mcp\target\swingpilot.jar -Java C:\path\to\jdk-11\bin\java.exe
```

Without `-Jar` the installers download the published version from its GitHub release and check its SHA-256. Pass
`-Jar` instead when you want to run a local build. Then ask the agent to call `swing_health`.

The demo is only the warm-up. The same `-javaagent` flag works with your existing Java 7/8 desktop application or
your current Swing application – see [Connecting your own application](#connecting-your-own-application).

## Connecting your own application

Add the agent to the JVM options of the application; nothing else changes:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true ... your.Main
```

Start with `swingpilot.readonly=true` against a test system: the agent can then only read. Before allowing
actions, put buttons with real-world effects (printing, posting, deleting) on the deny list and describe them in
`swingpilot.notes`, which `swing_health` shows to the agent.

## Remote access over SSH

The endpoint stays on `127.0.0.1`. To drive an application on another machine, run the MCP server on that
machine and carry its stdio protocol over SSH; no endpoint port is exposed and the Java 7 agent needs no HTTPS:

```text
Claude/IDE  -- ssh stdio -->  swingpilot.jar on the app host  -- HTTP 127.0.0.1 -->  agent
```

The application host needs OpenSSH, Java 11+ for the MCP server and the release jar. Its `java` may still be
Java 7 for the application; point the wrapper at the JDK 11 executable with `SWINGPILOT_JAVA`. Start the MCP
server through the wrapper, not by opening the endpoint port:

```sh
ssh -T appuser@apphost /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
```

On a Windows application host use `C:\SwingPilot\scripts\swingpilot-mcp-ssh.cmd`. The wrappers set
`SWINGPILOT_WORKDIR` (`~/.swingpilot`), use the `standard` profile, `SWINGPILOT_EXEC=false` and
`SWINGPILOT_DANGEROUS=false`, and accept `SWINGPILOT_JAR`, `SWINGPILOT_JAVA`, `SWINGPILOT_TOKEN` and
`SWINGPILOT_TOKEN_DIR`.

Register the remote server with the installers:

```bat
scripts\install-claude-code-ssh.ps1 -SshHost appuser@apphost
scripts\install-claude-desktop-ssh.ps1 -SshHost appuser@apphost
```

Use `-T` (no PTY) and key authentication, verify the host key, and keep stdout clean: a shell profile or MOTD
that prints to stdout corrupts the JSON-RPC stream. If the application and the MCP server run as the same user,
`token=auto` works unchanged; otherwise use the same static token on both sides. Plans, baselines and reports
are written on the application host; use the port-forwarding variant in
[Remote access](docs/remote-access.md) when they must stay local.

Do not bind the endpoint to a network interface or publish its port. See
[Remote access over SSH](docs/remote-access.md) for the SSH configuration, a restricted `authorized_keys`
entry, token handling, file paths and troubleshooting.

## Tools

| Tool | Profile | What it does |
|---|---|---|
| `swing_health` | core | Java version, look and feel, window titles, app notes |
| `swing_list_windows` | core | Showing windows with index, type, title, owner, bounds |
| `swing_get_view` | core | Flat list of the showing, interesting components with ref, label and state |
| `swing_get_tree` | standard | Component tree of a window or below a component |
| `swing_get_node` | core | Full state of one component, including table, list and tree rows |
| `swing_find` | core | All matches of a selector |
| `swing_screenshot` | core | PNG of a window or component |
| `swing_screenshot_diff` | standard | Pixel comparison with a baseline PNG |
| `swing_assert` | core | Checks text, value, count, visibility, selection and more |
| `swing_wait_for` | core | Waits until a component matches the same checks |
| `swing_wait_for_window` | standard | Waits for a window whose title contains a text |
| `swing_click` | core | Click; buttons and menu items via `doClick`, otherwise synthetic mouse events |
| `swing_set_text`, `swing_type` | core | Replace text, or type it as key events (`typed=true` on `swing_set_text` clears and types); `commit=enter` (or `true`), `tab` or `focus` hands the value to bindings that write on Enter, on a real focus change or on focus loss; `sensitive=true` keeps custom password values out of recordings |
| `swing_press_key` | core | Key with modifiers to a component or the focus owner |
| `swing_hotkey` | standard | Key combination such as `CTRL+S` |
| `swing_select` | core | Item of a combo box, list, table, tree or tab, by visible text or index |
| `swing_set_value` | core | Slider, spinner, scroll bar, combo box |
| `swing_set_checked` | core | Check box, radio and toggle button |
| `swing_set_expanded`, `swing_tree` | standard | Expand, collapse and select tree items |
| `swing_click_menu` | standard | Menu entry by path, e.g. `File > Export > PDF` |
| `swing_context_menu` | standard | Open a context menu and fire an entry |
| `swing_table` | standard | Read cells or all rows (also of tables that load rows on scrolling), edit, click into a cell, open the lookup dialog of a cell editor, sort, select, scroll; rows by content (`row=Code=SP01`); snapshot and diff of the rows |
| `swing_tab` | standard | Select a tab |
| `swing_window` | standard | Focus, close, iconify, maximize, move, resize; accept or dismiss a dialog; reports `stillOpen` after close/dismiss |
| `swing_focus`, `swing_selection`, `swing_hover`, `swing_idle` | standard | Focus, multi-selection, hover, wait for the event thread |
| `swing_robot_click`, `swing_robot_drag` | all | Real mouse at window coordinates |
| `swing_exec` | core, opt-in | Any endpoint operation, also those whose tool the profile hides; requires `SWINGPILOT_EXEC=true` |
| `swing_batch` | core | Several tool calls in one request |
| `swing_retry` | standard | Repeats a tool call until it succeeds |
| `swing_record_start`, `swing_record_stop`, `swing_replay` | standard | Record and replay plans |

## Selectors

| Selector | Finds |
|---|---|
| `saveButton` or `name=saveButton` | Component whose `getName()` is `saveButton` |
| `JButton`, `javax.swing.JButton` | Components of that class or a subclass |
| `text=Save`, `text*=Sav` | Buttons, menu items, labels and text fields by text (exact, blanks around the text ignored, or part) |
| `tooltip=Print`, `tooltip*=Prin` | Components by tooltip, often the only text of an icon button |
| `title=Recipe`, `title*=Rec` | Panels by the caption of their titled border, e.g. `within=title=Recipe` |
| `label=Name` | The component a `JLabel` "Name" or "Name:" points at (`setLabelFor`) |
| `accessible=Save`, `accessible=push button` | Accessible name, description or role |
| `ref=JFrame[0]/JRootPane[0]/...` | The path that `swing_find` and `swing_get_view` return |
| `uid=c12` | The stable id that `swing_get_node`, `swing_get_view` and `swing_find` return; survives popups and dialogs |

`within=<selector>` limits the search to the first match of another selector, and `nth=<index>` or `nth=last`
picks one of several matches. There are no CSS selectors.

Many older Swing apps never call `setName()`. For those, `label=`, `text=`, `tooltip=` and `ref=` are the way
in. Paths break when the layout changes, so prefer labels, texts and tooltips. Panels with a titled border report
their caption as `title`, which tells the agent which group a field or button belongs to.

Tables, lists, combo boxes and trees report the text their cell renderers show, not the `toString()` of the
model values. Password fields show `***`, are marked `redacted` and cannot be found with `text=`.

## Actions and modal dialogs

Actions go through the components' own API (`doClick`, `setSelectedIndex`, the table's cell editor), so the
application's listeners and validation run as for a user. Key and mouse events are sent to the component
directly and work while the window is in the background. Only the robot tools move the real mouse.

A listener that opens a modal dialog does not return until the dialog closes. The action then answers
`status: pending` after the configured timeout (default two seconds). Reading still works while the dialog is open, so the agent can list the
windows, read the dialog and answer it with `swing_window action=accept` (default button) or `action=dismiss`
(ESCAPE), or click one of its buttons. Each dialog in the answer names its `defaultButton`, the button that
`accept` and ENTER press; some applications make Cancel the default, so check it before accepting.

Some applications open their dialogs later through `invokeLater`, after the listener has returned; the action
then answers `done`. Pass `settleMs` (up to 10000) to any write action: the endpoint waits that long afterwards
and adds dialogs that opened in the meantime as `dialogs` to the answer.

### Tables

- `row` takes an index or the row's content: `row=Materialcode=SP01`, several conditions joined by `;`. Exactly
  one row must match the rendered text; otherwise the answer is `ROW_NOT_FOUND` or `NODE_AMBIGUOUS`. Rows
  addressed by content stay correct when the application re-sorts the table after a change. Only loaded rows
  can match; `action=rows` with `where=` scrolls through lazy tables and lists the matching indices.
- `action=click` clicks into a cell (`clicks=2` for a double click) through the table's mouse handling. When an
  editor is active afterwards, the answer names it with its `uid`, so its parts can be reached with
  `within=uid=...`.
- `action=lookup` opens the lookup dialog of a cell editor that is a field plus a button (LOV panels): it starts
  the editor and clicks the button (`buttonIndex`, default 0). The answer is `pending` with the dialog; pick the
  entry there and confirm.
- `action=rows` with `snapshot=<name>` keeps the rows in the MCP server; `action=diff snapshot=<name>` reads
  them again and reports `added`, `removed` and `changed` cells. With `key=<column header>` rows are matched by
  that column, so rows the application moved do not count as changed.

When a plan is recorded, text that goes into a `JPasswordField` is replaced by `${password}` (or the field's
name). Replaying the plan requires the value as a variable and stops before the first step without it.

## Configuration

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

## Documentation

- [HTTP API](docs/http-api.md) – endpoints, operations, selectors, errors and limits
- [Architecture](docs/architecture.md) – modules, layers and design decisions
- [Build with a JDK 11 toolchain](docs/build-toolchain.md) – build on JDK 20+ with an older compiler toolchain
- [Remote access](docs/remote-access.md) – SSH stdio, token handling, file paths and troubleshooting
- [Compatibility](docs/compatibility.md) – tested JDKs, operating systems and look-and-feels
- [Release](docs/release.md) – release checklist and artifact layout
- [Versioning](docs/versioning.md) – SemVer, public API, HTTP/MCP/plan compatibility
- [Troubleshooting](docs/troubleshooting.md) – token, host, selectors, pending actions and Java 7
- [Security](SECURITY.md) – threat model and residual risks
- [Support](SUPPORT.md) and [Code of Conduct](CODE_OF_CONDUCT.md)

## License

Apache License 2.0. Parts are derived from FxPilot 1.1.1; see [NOTICE](NOTICE).
