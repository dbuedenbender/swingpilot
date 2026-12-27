# SwingPilot

[![build](https://github.com/dbuedenbender/swingpilot/actions/workflows/build.yml/badge.svg)](https://github.com/dbuedenbender/swingpilot/actions/workflows/build.yml)

<a href="https://cdn.jsdelivr.net/gh/dbuedenbender/swingpilot@main/docs/media/swingpilot-demo.mp4"><img src="docs/media/swingpilot-demo-preview.webp" alt="SwingPilot demo: an AI agent fills and saves a customer form and marks an order as shipped in a running Swing app on Java 7" width="880"></a>

*Demo: the agent turns plain-language requests into `swing_*` calls against the demo app on Java 7. It fills and
saves a customer, marks an order as shipped and shows the table diff. Looping 30-second preview;
[full demo with setup, dialogs, deny list and replay (1:09)](https://cdn.jsdelivr.net/gh/dbuedenbender/swingpilot@main/docs/media/swingpilot-demo.mp4).*

**Let an AI agent use your Java desktop application the way your users do.**

SwingPilot connects Claude Code, Claude Desktop or any other MCP client to a running Swing application. The agent
sees the windows, reads fields, tables and dialogs, clicks, types, picks values from lookups and checks the
result. Everything it does can be recorded as a plan and replayed later, by you, by a colleague or by CI.

Your application stays as it is. You add one JVM option, `-javaagent:swingpilot-agent.jar=port=8766`, and
start it as usual. There is no source change, no rebuild and no new framework, and the agent runs on Java 7.

**Start here:** [Latest release](https://github.com/dbuedenbender/swingpilot/releases/latest) ·
[Get started in three steps](#get-started-in-three-steps) ·
[Try the demo](#try-it-with-the-demo) ·
[Security model](SECURITY.md)

## What you can do with it

Swing applications often run the business for ten or twenty years. They work, but nobody likes to test them by
hand, the people who know every screen are rare, and GUI test frameworks were too much effort to introduce.
SwingPilot gives that software an interface an agent can work with, and the agent then takes over work that
used to need a person at the keyboard.

**Build a GUI feature and let the agent test it.** You change a dialog, the agent starts the application, opens
the dialog, enters data, checks the table and reports what went wrong. You fix the code and ask again. The loop
that web developers know from browser automation now works for Swing:

```text
"Build the project and start the app with the SwingPilot agent. Open the customer dialog,
 enter a customer with an invalid postal code and check that the validation message appears.
 If anything fails, read the error dialog, fix the code and try again."
```

**Turn a manual test into an automated one.** Walk through a workflow once with the agent, record it with
`swing_record_start` and save the plan. `java -jar swingpilot.jar --replay plan.json` runs it again after every
change, with variables, retries, failure screenshots and a JUnit report for your CI. The next version can also record
what a person does in the application. See [Record and replay](docs/record-replay.md).

**Explore and document screens you did not write.** Ask the agent which fields a screen has, which of them are
required and what happens on save. It finds controls by label, text or tooltip, even in old screens where no
component ever got a name.

**Reproduce a bug exactly.** Describe the bug, let the agent click through the steps until it shows up, and keep
the steps as a plan that proves the fix later.

**Check a change everywhere it matters.** A fix in one table model can break three other dialogs. The agent can
visit them all, compare table contents before and after with `swing_table action=diff`, and compare screenshots
with a baseline.

## Get started in three steps

1. **Start your application with the agent.** Download the [latest release](https://github.com/dbuedenbender/swingpilot/releases/latest),
   unpack it and add one option to the JVM call you already use. Any Java 7 or newer runtime works:

   ```bat
   java -javaagent:C:\SwingPilot\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true ... your.Main
   ```

   `readonly=true` lets the agent look but not touch. Remove it when you are ready for actions.

2. **Register the MCP server.** It needs Java 11 or newer, which may differ from the `java` your application uses:

   ```bat
   scripts\install-claude-code.cmd -Java C:\path\to\jdk-11\bin\java.exe
   ```

   For Claude Desktop use `scripts\install-claude-desktop.cmd` with the same options. The Claude Code plugin and
   manual entries are described in [Use with Claude](docs/use-with-claude.md); for VS Code, IntelliJ IDEA, Cursor, Codex
   and Gemini CLI see [Use with other clients](docs/use-with-other-clients.md).

3. **Ask the agent.** For example: *"Call swing_health, then describe the main window and the menus of the app."*

The agent and the MCP server find each other through a token file in your user profile, so nothing else needs
configuring. To see it first without your own application, the [demo](#try-it-with-the-demo) takes about five
minutes.

## Why it works on real applications

SwingPilot was developed against a large legacy application (Java 7, Oracle BC4J/JClient bindings), and many of
its features solve problems found there:

- **No names needed.** Controls are found by label, visible text, tooltip, titled-border group or accessibility
  data. Icon-only buttons are found by their tooltip, and their icon is reported.
- **Tables as they are.** The agent reads what the renderers show, also in tables that load rows only while
  scrolling. It addresses rows by content (`row=Code=SP01`), so a table that re-sorts itself after saving does
  not send an edit to the wrong row. It edits cells through the table's own editors, opens lookup dialogs of
  "field plus button" editors and compares the rows before and after a change.
- **Dialogs under control.** When an action opens a modal dialog, the answer contains its title, text, buttons
  and default button, and the agent answers it before it goes on. Dialogs that the application opens a moment
  later are reported too (`settleMs`).
- **Data bindings respected.** Text can be committed with ENTER, TAB or a focus change, depending on when the
  binding writes. Actions run through the components' own API, so the application's listeners and validation
  run as for a user.
- **Stable references.** Every component has a `uid` that survives popups and dialogs, and errors carry stable
  codes such as `NODE_AMBIGUOUS` that tell the agent what to do next.

## Safe to try on software that matters

The endpoint listens on `127.0.0.1` only and needs a token. Read-only mode, a deny list for buttons with
real-world effects (printing, posting, deleting) and notes for the agent (`swingpilot.notes`, shown by
`swing_health`) let you decide how far the agent may go. Closing windows and file access outside the working
directory are off by default, and an optional audit log records every write request.

> SwingPilot is a development and test tool, not an unattended remote-control service for production systems.
> Start against a test system; see [SECURITY.md](SECURITY.md) for the threat model.

## Status

0.3.0 (2026-12-01) addresses table rows by content, clicks into cells, opens lookup editors, diffs table rows,
reports late dialogs and their default button, and requires a token by default. 0.2.0 added SSH stdio remote
access, an optional audit log and safer defaults. Contract tests run over HTTP against the demo on a real Java 7
JVM. Known limits are listed in [Compatibility](docs/compatibility.md#known-limits).

The source contains changes that are not released yet: ten more tools, the recording of user input, and fixes for the
deny list and for secrets in plans that also concern the released versions. The [changelog](CHANGELOG.md#unreleased)
lists them. This README and the guides describe the source. The installers, launchers and the plugin
download version 0.2.0; to use the newer features, [build from source](#build-from-source) and register the MCP server
with `-Jar`.

[FxPilot](https://github.com/dbuedenbender/fxpilot) does the same for JavaFX. Both are plain Java under the
Apache License 2.0, with no runtime dependencies in the agent.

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

The MCP server runs outside your application. If it or the AI client stops, the application keeps running, and
the application itself gains no dependency on any AI vendor.

## Try it with the demo

The release package contains a small demo application. Start it with the agent; any Java 7 or newer runtime
will do:

```bat
java -javaagent:swingpilot-agent.jar=port=8766,token=auto -jar swing-demo.jar
```

From a source build the jars are `swingpilot-agent/target/swingpilot-agent.jar` and
`examples/swing-demo/target/swing-demo.jar`.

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

Then try a few requests: "Open the Orders tab and read the table", "Sort the orders by number, save with
File > Save and check the status bar", "Record this as a plan and replay it". The same `-javaagent` option works with your own
application; see [Connecting your own application](#connecting-your-own-application).

## Connecting your own application

Both ways use the same `swingpilot-agent.jar` from the release package. For Gradle builds see
[Gradle](docs/gradle.md).

**No code changes: Java agent.** Add the agent to the JVM options of the application; nothing else changes:

```bat
java -javaagent:C:\path\to\swingpilot-agent.jar=port=8766,token=auto -Dswingpilot.readonly=true ... your.Main
```

**One line in your application: library mode.** If you build the application yourself, put
`swingpilot-agent.jar` on the classpath and start the endpoint from your `main` method:

```java
import io.github.dbuedenbender.swingpilot.SwingPilotServer;
import javax.swing.SwingUtilities;

public final class MyApp {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                MainWindow window = new MainWindow();   // your main window
                window.setVisible(true);
                // No-op unless -Dswingpilot.port=8766 (or SWINGPILOT_PORT) is set.
                SwingPilotServer.startIfEnabled();
                // Optional: hints for the agent, shown by swing_health.
                SwingPilotServer.setNotes("Test data only. The Post button sends real invoices.");
            }
        });
    }
}
```

Then the port is the only switch; the same build runs with and without the agent:

```bat
java -Dswingpilot.port=8766 -Dswingpilot.readonly=true -cp "myapp.jar;C:\path\to\swingpilot-agent.jar" com.example.MyApp
```

On Linux and macOS use `:` as the classpath separator. `SwingPilotServer.start(8766, "auto")` binds a fixed port
from code instead of reading the parameter.

For Maven, install the released jar once and declare it like any other dependency:

```bat
mvn install:install-file -Dfile=swingpilot-agent.jar -DgroupId=io.github.dbuedenbender ^
  -DartifactId=swingpilot-agent -Dversion=0.3.0 -Dpackaging=jar
```

```xml
<dependency>
  <groupId>io.github.dbuedenbender</groupId>
  <artifactId>swingpilot-agent</artifactId>
  <version>0.3.0</version>
</dependency>
```

**What the agent can reach.** The endpoint runs inside the application and listens on `127.0.0.1` only. An agent
gets the Swing UI of this one process, not the desktop: it sees no windows of other applications, and with the
default settings it cannot close windows, open files outside the working directory or control other programs.
The token, read-only mode and deny list still apply. That makes in-app assistance possible for end users without
giving an agent control of the whole computer.

Start with `swingpilot.readonly=true` against a test system: the agent can then only read. Before allowing
actions, put buttons with real-world effects (printing, posting, deleting) on the deny list and describe them in
`swingpilot.notes`, which `swing_health` shows to the agent.

## Build from source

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

The MCP server has 48 tools. The default profile `standard` lists 42 of them, `core` 16 and `all` 47; `swing_exec` is
added by `SWINGPILOT_EXEC=true`. Parameters are described in [Tools](docs/tools.md). Tools with \* are not in 0.3.0
or older.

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
| `swing_text`\* | standard | Clears, appends, replaces or selects a part of a text; copy, cut and paste |
| `swing_press_key` | core | Key with modifiers to a component or the focus owner |
| `swing_hotkey` | standard | Key combination such as `CTRL+S` |
| `swing_select` | core | Item of a combo box, list, table, tree or tab, by visible text or index |
| `swing_set_value` | core | Slider, spinner, scroll bar, combo box, color chooser |
| `swing_step`\* | all | Steps a spinner, slider or scroll bar up or down |
| `swing_set_checked` | core | Check box, radio and toggle button |
| `swing_set_expanded`, `swing_tree` | standard | Expand, collapse and select tree items |
| `swing_popup`\* | standard | Opens or closes the drop-down of a combo box or menu and lists its items |
| `swing_click_menu` | standard | Menu entry by path, e.g. `File > Export > PDF` |
| `swing_context_menu` | standard | Open a context menu and fire an entry, also of a menu that is already open |
| `swing_table` | standard | Read cells or all rows (also of tables that load rows on scrolling), edit, click into a cell, open the lookup dialog of a cell editor, sort, select, scroll; rows by content (`row=Code=SP01`); snapshot and diff of the rows |
| `swing_tab` | standard | Select a tab |
| `swing_window` | standard | Focus, close, iconify, maximize, move, resize; accept or dismiss a dialog; reports `stillOpen` after close/dismiss |
| `swing_focus`, `swing_selection`, `swing_hover`, `swing_idle` | standard | Focus, multi-selection, hover, wait for the event thread |
| `swing_scroll`\*, `swing_scroll_to`\* | standard | Scroll by wheel notches, or to a row, component or position |
| `swing_wheel`\*, `swing_drag`\* | all | Mouse wheel events and dragging, both without the real mouse |
| `swing_robot_click`, `swing_robot_drag` | all | Real mouse at window coordinates |
| `swing_exec` | core, opt-in | Any endpoint operation, also those whose tool the profile hides; requires `SWINGPILOT_EXEC=true` |
| `swing_batch` | core | Several tool calls in one request |
| `swing_retry` | standard | Repeats a tool call until it succeeds; one that changes the UI only after errors that prove it did not start |
| `swing_record_start`, `swing_record_stop`, `swing_replay` | standard | Record and replay plans; `source=user`\* records a person's input |
| `swing_record_pause`\*, `swing_record_resume`\*, `swing_record_discard`\* | standard | Pause, continue or drop a recording |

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
model values. Password fields show `***`, are marked `redacted` and cannot be found with `text=`. Table cells, list items
and tree nodes drawn or edited with a password field are masked in the same way.

While a modal dialog is open, components of the dialog match first. When nothing matches, the error lists components
whose name or text contains the one you gave, or is part of it, ignoring case. Misspelled names are not recognised.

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

An action on a component behind an open dialog still runs, but its answer has `blockedBy` and a `warning`, because a
user could not have done it.

### Tables

- `row` takes an index or the row's content: `row=Materialcode=SP01`, several conditions joined by `;`. Exactly
  one row must match the rendered text; otherwise the answer is `ROW_NOT_FOUND` or `NODE_AMBIGUOUS`. Rows
  addressed by content stay correct when the application re-sorts the table after a change. Only loaded rows
  can match; `action=rows` with `where=` scrolls through the whole table and lists the matching indices.
  `matchesComplete=false` means that the time ran out before the end.
- `action=click` clicks into a cell (`clicks=2` for a double click) through the table's mouse handling. When an
  editor is active afterwards, the answer names it with its `uid`, so its parts can be reached with
  `within=uid=...`.
- `action=lookup` opens the lookup dialog of a cell editor that is a field plus a button (LOV panels): it starts
  the editor and clicks the button (`buttonIndex`, default 0). The answer is `pending` with the dialog; pick the
  entry there and confirm.
- `action=rows` with `snapshot=<name>` keeps the rows in the MCP server; `action=diff snapshot=<name>` reads
  them again and reports `added`, `removed` and `changed` cells. With `key=<column header>` rows are matched by
  that column, so rows the application moved do not count as changed. A snapshot holds up to 5000 rows.

### Secrets in recorded plans

When a plan is recorded, text for a `JPasswordField` or a password cell is replaced by a variable: `${password}`,
or the name of the field. Text sent with `sensitive=true` is treated the same way. A replay needs the values and stops
before the first step without them. The rules, and the cases they do not cover, are in
[Record and replay](docs/record-replay.md#secrets).

## Configuration

The most important settings of the endpoint, as system property or environment variable of the application:

| Property | Environment | Meaning |
|---|---|---|
| `swingpilot.port` | `SWINGPILOT_PORT` | Port on 127.0.0.1; the endpoint stays off without it |
| `swingpilot.token` | `SWINGPILOT_TOKEN` | Static token, `auto` (default) for a token file, or `none` to turn the check off |
| `swingpilot.readonly` | `SWINGPILOT_READONLY` | `true` rejects every POST |
| `swingpilot.deny` | `SWINGPILOT_DENY` | Comma-separated selectors of components that must not be driven |
| `swingpilot.dangerous` | `SWINGPILOT_DANGEROUS` | `true` allows closing windows; default `false` |
| `swingpilot.notes` | | Notes for the agent, returned by `swing_health` |
| `swingpilot.auditFile` | `SWINGPILOT_AUDIT_FILE` | Audit log of write requests and errors as JSON lines; off by default |
| `swingpilot.recorder`\* | `SWINGPILOT_RECORDER` | `false` turns the recording of user input off |

The deny list takes names, types and text selectors, for example `"-Dswingpilot.deny=printButton,text=Delete all"`.
It also covers indirect ways: a click on the window at that position, menus, tabs and their keys, accelerators and
other key bindings, the default button of a window or internal frame, cell editors (also SPACE in a selected cell) and
robot clicks. An invalid pattern keeps the endpoint from starting. What it covers and what it cannot stop is described in
[SECURITY.md](SECURITY.md#deny-list).

The MCP server reads `SWINGPILOT_URL` (default `http://127.0.0.1:8766`), `SWINGPILOT_TOKEN`, `SWINGPILOT_TOOLS`
(`core`, `standard` or `all`), `SWINGPILOT_DANGEROUS` and `SWINGPILOT_EXEC`; the launchers read `SWINGPILOT_JAVA`.
[Configuration](docs/configuration.md) has all settings with their defaults.

SwingPilot uses its own names and port 8766, so FxPilot (8765) and SwingPilot can run side by side in one agent.

## Documentation

Using it:

- [Use with Claude](docs/use-with-claude.md) – Claude Code, Claude Desktop, plugin and first prompts
- [Use with other clients](docs/use-with-other-clients.md) – VS Code, IntelliJ IDEA, Cursor, Codex, Gemini CLI
- [Tools](docs/tools.md) – profiles and parameters of all tools
- [Record and replay](docs/record-replay.md) – plans, user input, secrets, CI
- [Configuration](docs/configuration.md) – all properties and environment variables
- [Error codes](docs/error-codes.md) – meaning and next step
- [Gradle](docs/gradle.md) – start a Gradle application with the agent
- [Launchers and installers](scripts/README.md) – options, cache and checksums
- [Remote access](docs/remote-access.md) – SSH stdio, token handling, file paths and troubleshooting
- [Troubleshooting](docs/troubleshooting.md) – token, host, selectors, pending actions and Java 7
- [Security](SECURITY.md) – threat model, deny list and residual risks
- [SKILL.md](SKILL.md) and [llms.txt](llms.txt) – the same in short form for AI agents

Developing it:

- [HTTP API](docs/http-api.md) – endpoints, operations, selectors, errors and limits
- [Architecture](docs/architecture.md) – modules, layers and design decisions
- [Build with a JDK 11 toolchain](docs/build-toolchain.md) – build on JDK 20+ with an older compiler toolchain
- [Compatibility](docs/compatibility.md) – tested JDKs, operating systems and look-and-feels
- [Release](docs/release.md) – release checklist and artifact layout
- [Versioning](docs/versioning.md) – SemVer, public API, HTTP/MCP/plan compatibility
- [Contributing](CONTRIBUTING.md), [Support](SUPPORT.md) and [Code of Conduct](CODE_OF_CONDUCT.md)

## License

Apache License 2.0. Parts are derived from FxPilot 1.1.1; see [NOTICE](NOTICE).
