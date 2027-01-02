# Changelog

## Unreleased (0.4.0)

### Build

- `main` now carries the next development version, `0.4.0-SNAPSHOT`, instead of the last release version. The
  documentation names the latest released artifacts (0.3.0) and marks features that need the unreleased 0.4.0 with
  *from 0.4.0*; a CI check fails when a doc names an artifact version that does not exist on Maven Central unless
  the doc says it is not yet published.

### Security

- Hot reload now has its own permission, separate from `dangerous`, and is off by default. The new switch
  `swingpilot.hotreload` (`SWINGPILOT_HOTRELOAD`, agent argument/config `hotreload`, Maven plugin `hotreload`)
  must be set explicitly; read-only mode rejects hot reload with `READ_ONLY` even when the switch is on, and the
  effective state is shown as `hotreload`/`hotreloadFolders` in `swing_health` and at startup. Classes are loaded
  only from the configured class folders in `swingpilot.hotreloadFolders` (`SWINGPILOT_HOTRELOAD_FOLDERS`, plugin
  parameter `hotreloadFolders`); a class outside them (including through a symbolic link) is rejected with
  `HOTRELOAD_REJECTED`, `class=` deny patterns also block a class with `NODE_DENIED`, and without the switch the
  answer is `HOTRELOAD_DISABLED`. Every reload attempt writes a `reload` audit entry with outcome, class names and
  error code, the Maven plugin validates and forwards the settings before startup (also in `replay`), and the MCP
  attach config only forwards explicit operator settings; the risk is described in `SECURITY.md`. See
  [Hot reload permission](docs/configuration.md#hot-reload-permission).
- The deny list now restricts which screens `swing_open_screen` may open. New `bean=<bean name>` and
  `class=<class name>` patterns are checked on names before a bean or class is created or its class initialised, so
  a denied class does not run its static initialiser and a denied screen cannot be opened by any route. A denied
  screen answers `NODE_DENIED`, read-only mode keeps answering `READ_ONLY`, invalid `bean=`/`class=` patterns stop
  the endpoint at startup, and the audit log writes `screen` entries for opened and rejected screens with the bean
  or class name (and the window `uid` when opened).
- The deny list now applies to drag and drop. `swing_drag` checks the named source and target, all their parents,
  the components actually hit at the start, end and every step point, and the resolved `TransferHandler` source
  and drop target before the first event, also for file drops. A denied source or target rejects the whole drag
  with `NODE_DENIED`; `createTransferable`, `exportDone`, `canImport` and `importData` do not run and the
  application stays unchanged. The audit log records the drag source, target and action without the transferred
  data, file list or drop contents.
- The deny list now checks the actual mouse receiver at the point of a `mode=user` click or hover and of a robot
  click or drag, together with the named component and all their parents, in the same event-thread step as the
  action. A denied button can no longer be triggered by coordinates on a parent panel or neighbouring component,
  through a visible glass pane, a popup or a layered pane; the answer is `NODE_DENIED` and names the pattern.
- The deny list is now checked for every key that text input sends. `swing_set_text` with `commit` or `typed=true` and
  `swing_type` sent their keys without the check, so ENTER in an allowed field could press a denied default button. The
  check runs before the first change, so a rejected call leaves the field as it was. It also covers shortcuts, keys
  after a TAB, selected entries of an open menu and text fields that would receive the ENTER instead of the target.

### Changed behaviour

- `swing_click` and `swing_hover` now default to `mode=user` (the window-point mouse mode), so a click without a mode
  is rejected with `NODE_COVERED` when another component covers the target, and the error names `mode=fire` and says
  that a user could not do this. New recorded plans store the effective mode; replaying a plan without a mode uses
  the old defaults (`fire` for click, `mouse` for hover), so existing plans do not change. The old defaults can be
  restored with the new settings `swingpilot.clickMode=fire` (`SWINGPILOT_CLICK_MODE`) and
  `swingpilot.hoverMode=mouse` (`SWINGPILOT_HOVER_MODE`), also accepted as agent arguments/config keys and forwarded
  when attaching. The contract tests run the new default on Java 7, 8 and 21. See
  [Actions](docs/actions.md) and [Configuration](docs/configuration.md).
- The Maven plugin now starts `swingpilot:run` read-only (`readonly=true`) when no setting is given and prints the
  active mode and how to allow actions (`<readonly>false</readonly>` or `-Dswingpilot.readonly=false`). New plugin
  parameters `readonly`, `deny`, `strictSelectors` and `auditFile` put the project's rules in the POM; deny
  patterns and the audit file are forwarded to the application JVM before the first action, invalid values stop
  the goal with a clear message, and `swingpilot:replay` requires an explicit `readonly=false` before it starts
  the application. Samples cover the default `readonly: true` in `swing_health`, POM deny/strict/audit rules,
  invalid settings and replay without the explicit action setting. See
  [docs/maven-plugin.md](docs/maven-plugin.md#safe-defaults-and-project-rules).
- The configuration check is stricter. `readonly`, `dangerous` and `strictSelectors` accept only `true` or `false`. Any other
  value, an unknown or repeated agent argument, and a deny pattern with `uid=` or without a value now keep the endpoint
  off, with the reason on stderr. Before, `readonly=yes` started an endpoint that accepted actions. Check your start
  scripts before you update.
- Actions behave differently while the event dispatch thread is blocked. An action that has not started within `actionTimeoutMs`, because the application is
  busy, is cancelled and answers `EDT_TIMEOUT` with `details.executed=false`. Before, it answered `pending` and ran
  later. `pending` now always means that the action is running.
- `strictSelectors` also applies to `swing_press_key`, `swing_hotkey` and menu actions with a selector. Without it, these
  actions report `matches` and `warning` like all others.
- `swing_replay` no longer retries a step that may already have been executed, even with `retries`.
- Selectors can match more components, because they also compare the visible text of HTML captions and `label=` finds
  fields without `setLabelFor`. Deny patterns with these selectors lock more, and a selector that used to be unique can
  become ambiguous. HTML table headers read as their visible text, which can affect saved plans.
- Date spinners reject dates that do not exist and trailing characters instead of rolling the date over.
- `typed=true` on an editable combo box types into its editor; without `commit` the value is not selected yet.
- `settleMs` is now an upper limit: the answer comes as soon as a modal dialog is open.
- An action that opens a modal dialog now answers `pending` with its `dialogs` as soon as the new dialog is showing
  (buttons, menu items, keys and table lookups), instead of waiting for `actionTimeoutMs`. Dialogs that were already
  open before the action do not count. A listener that is busy without opening a dialog still waits the full
  `actionTimeoutMs`.
- Actions now require their target to be showing and enabled even without `requireVisible`/`requireEnabled`. A component
  in an inactive tab or hidden panel waits up to `waitMs` and then answers `NODE_HIDDEN` with `details.executed=false`;
  select the tab or show the component first. Explicit `requireVisible=false` no longer skips this check.

### New

- Components can now be found by the Java field that holds them, which helps with older applications that never call
  `setName()`. SwingPilot looks through the fields of the component's parent containers, windows and enclosing
  application instances with reflection; results are cached weakly per component and the search is time-bounded.
  `swing_get_node`, `/node`, the JSON view/tree and the compact text view show `field` and `fieldClass` (in text as
  `field=Class.field`). New selector `field=<field>` and `field=<Class>.<field>` finds the component, is accepted in
  deny patterns, and recorded actions use it when the target has no component name. When the Java module system
  blocks reflection, the answer carries `fieldError` with the matching `--add-opens` option. The demo stores its input
  fields as Java fields and the contract tests check them on Java 7, 8 and 21; `examples/plans/demo-save.json` uses
  `field=CustomerPanel.password`. See [Selectors](docs/selectors.md).
- Dialogs can be answered in one step and in any interface language. The new `swing_dialog` tool (write operation
  `dialog`, direct `POST /dialog`) presses a button by role (`ok`, `yes`, `no`, `cancel`, `open`, `save`, `close`)
  using the texts of the look and feel, or by button text; `text` fills input dialogs (or picks a combo value) and
  `path` selects a file or directory in a file chooser, pressing Open/Save unless another button is named. Action
  tools accept `dialog=<role or text>` to answer a modal dialog they open in the same call, with optional
  `dialogText`/`dialogPath`. Answers always include the dialog's title and message; an action that opens no dialog
  fails with `DIALOG_NOT_FOUND`. Dialog buttons are checked against the deny list before the action starts where
  possible and again before they are pressed, so a denied button is never pressed and its action does not run.
  File chooser paths outside the working directory need `swingpilot.dangerous=true` (`DANGEROUS_DISABLED`).
  Confirm, input and file dialogs are covered with German and English interfaces. See
  [Actions](docs/actions.md#answering-dialogs-in-one-step-from-040) and [Tools](docs/tools.md).
- Write actions now return the updated screen in the same answer. `view=changes` (the default) compares the
  compact text view before and after the action and returns `new`, `removed` and `changed` entries in `view`
  (`added` is an alias for `new`); components and windows are paired by `uid`, so new windows, dialogs and a
  changed focus are included. `view=full` returns the complete compact text view and `view=none` leaves the view
  out. The comparison runs after `settleMs`, so late updates are included, the snapshot is capped at 500
  components, and a single changed field stays under 1 KB even on a screen with 400 components. `swing_batch`
  returns only the last action's view. Every action tool schema documents `view`; the HTTP write operations and
  direct action endpoints accept it too. See [Actions](docs/actions.md) and [HTTP API](docs/http-api.md).
- `swing_get_view` and `GET /view` accept `format=text` for a compact indented screen description; JSON stays the
  default for scripts. The text outline shows each control's role, name, label, value, non-default state and
  `uid`, includes the first table rows with row count and columns, tab names, combo box entries and closed menus
  with their item count and entries, puts an open modal dialog first and says that it blocks the other windows,
  and leaves out layout-only panels and default values such as `disabled: false`. Table rows, columns, cells and
  long texts are cut to fixed limits with a hint how to read the rest; a test guards the demo screen size against
  the 1414-byte swing2mcp budget. See [HTTP API](docs/http-api.md) and [Tools](docs/tools.md).
- Hot reload now applies structural class changes (new or removed methods and fields, changed modifiers and a new
  lambda) on JetBrains Runtime started with `-XX:+AllowEnhancedClassRedefinition` instead of rejecting them. The
  running JVM is detected from its vendor and VM arguments, and `swing_health` reports `structuralChanges: true`
  only when the JVM supports them; on all other JVMs nothing changes and structural batches are still rejected
  before anything is applied. Response details list the applied `structuralChanges`, static initialisers still do
  not run again for already loaded classes (new static fields start with their default values), and a new CI job
  (`jbr-hotreload`) runs a checksum-pinned JetBrains Runtime 21.0.13.1 and verifies a new method, a new field and a
  new lambda. See [Structural changes on JetBrains Runtime](docs/configuration.md#structural-changes-on-jetbrains-runtime)
  and [Compatibility](docs/compatibility.md#hot-reload-on-jetbrains-runtime).
- Hot reload now offers a restart when a structural change is rejected and can return to the screen being worked on
  with a return plan. `swing_hot_reload` on an application started with `swing_launch_app` accepts
  `returnPlan=<plan with "returnPlan": true>` and `confirm=true`: after confirmation it stops and restarts only
  that SwingPilot-started application, waits until the new endpoint is ready, replays the plan, stops at the first
  failed step and reports the current screen. Plans without the explicit mark are rejected because a replay repeats
  real actions such as saving, attached or externally started applications are refused, and the answer names that
  unsaved input is lost. Structural rejection answers carry `restartRequired` and a restart warning;
  `swing_record_start`/`swing_record_stop` accept `returnPlan=true` to mark a recorded plan, and
  `examples/plans/demo-return.json` reopens the demo dialog. See
  [Restart and return with a return plan](docs/configuration.md#restart-and-return-with-a-return-plan).
- `swingpilot:run` and `swingpilot:replay` now pass the compiled output folders of all Maven reactor modules to the
  agent automatically, so a change in a shared module reaches a running application without configuring
  `hotreloadFolders`. When only one module is started, sibling modules are found through the parent project; the
  folders that are used are printed before startup, `hotreloadFolders` remains as an override for other build tools
  and special layouts, and the agent reports a warning when a class exists in more than one class folder. A new
  integration sample (`run-reactor-folders`) starts the main module and hot reloads a changed class from a sibling
  module. See [Hot reload class folders in a reactor](docs/maven-plugin.md#hot-reload-class-folders-in-a-reactor).
- Hot reload now rebuilds affected open screens so a layout change appears at once while other screens keep
  their typed text and selection. `swing_hot_reload` and the `hotReload` operation accept `mode=automatic`
  (default), `never` or `all` (also `rebuild=...`). Automatic mode checks whether a constructor, an init method
  (`init`, `initComponents`, `initialize`, ...) or a method they call changed; listener callbacks, painting and
  business logic leave screens alone. Affected screens are rebuilt through a constructor without parameters (a
  window keeps its bounds, a panel is replaced in its parent) or through their init method; a screen without
  either is reported as `unrebuildable` with a message saying it has to be opened again. Listeners registered
  elsewhere may be registered twice when a screen is rebuilt. See
  [Rebuilding affected screens](docs/configuration.md#rebuilding-affected-screens).
- New `swing_hot_reload` tool (`hotReload` write operation, `POST /exec?op=hotReload&classes=...`) applies compiled
  classes from `swingpilot.hotreloadFolders` to the running application through `Instrumentation.redefineClasses`
  in one step. It compares each class with its recorded state, returns the changed classes and their changed
  methods, applies all changed method bodies together, and rejects the whole batch before anything is applied when
  any class has a structural change on a standard JVM (its class redefinition cannot add or remove methods or
  fields; JetBrains Runtime with `-XX:+AllowEnhancedClassRedefinition` applies them),
  with a clear reason, `details.applied=false` and `details.executed=false`. No changed class reports `unchanged`;
  permission, read-only, deny-list and class-folder checks apply, and every attempt is written to the audit log.
  The hot reload contract tests run on Java 7, 8 and 21 against the demo and verify that a changed button action
  works without a restart, keeps entered state and that a rejected batch changes no class.
- Hot reload now records the loaded application class files in the background when the agent starts and detects
  rebuilt classes by method with a dependency-free Java 7 class file reader. Rebuilds without code changes
  report no changed class even with different line numbers, constant pool order or `ldc`/`ldc_w` widths;
  changed method bodies list the method signatures, while new or removed methods and fields, changed class
  details, modifiers or constants, and new lambdas are reported as structural changes. Classes loaded after
  startup fall back to their original class file from the jar or class folder. See
  [Changed class detection](docs/configuration.md#changed-class-detection).
- New `swing_open_screen` tool (`openScreen` write operation, `POST /exec?op=openScreen` or `POST /screen/open`)
  opens a window or Swing panel on the event dispatch thread. With Spring it opens a window or panel bean by
  `bean` through the reflection-only context discovery (only calling `getBean` when no screen instance exists);
  without Spring it opens a class by `className` through a constructor without parameters, naming required
  constructor parameters in the error when there is none. Panels are shown in a new frame, an already open screen
  is brought to the front instead of being created twice, unsuitable classes and beans fail with
  `UNSUPPORTED_NODE` and no empty window, and the answer returns the window with its `uid`. Read-only mode rejects
  the write operation with `READ_ONLY`. See [Opening screens](docs/actions.md#opening-screens).
- New `swing_spring_beans` tool (`springBeans` operation, `GET /exec?op=springBeans` or `GET /spring/beans`) lists
  the chosen Spring context's bean definitions with name, type and scope, separating Swing windows and panels from
  other beans and marking currently showing screens `open`. It supports a case-insensitive `filter` on name or
  type, a `limit` (default 200, max 2000) and `includeSpring` (Spring's own beans are hidden by default). It reads
  bean definitions and existing singletons only, never calls `getBean` and never reads property values, so listing
  creates no lazy bean instance and passwords or other property values never appear. See
  [Spring beans](docs/configuration.md#spring-beans).
- Spring compatibility is now tested in CI against real contexts in Spring 3.2 (Java 7), Spring 4.3 and 5.3
  (Java 8) and Spring 6.2 (Java 17), each with XML and annotation configuration. The `spring-tests` demo checks
  finding the context, listing beans and opening window and panel beans; every combination is a separate CI job
  named after its Spring version, and Spring stays out of all published SwingPilot artifacts. See
  [Spring compatibility](docs/compatibility.md#spring).
- The agent finds the Spring `ApplicationContext` of an application without a Spring dependency and without any
  change to the application, using reflection only. The bounded search (`maxDepth` default 8, maximum 32;
  `maxObjects` default 5000, maximum 100000) looks in static fields of application classes, registered shutdown
  hooks and objects reachable from visible windows. Contexts are held weakly, several contexts are all reported
  with the chosen one and the reason, and an application without Spring answers clearly with `found=false` and
  no error. Read it with the `springContext` operation (`GET /exec?op=springContext`) or `GET /spring`. On Java
  9+ in library mode, shutdown hooks need `--add-opens java.base/java.lang=ALL-UNNAMED`; the agent opens it
  itself. See [Spring context discovery](docs/configuration.md#spring-context-discovery).
- New `swingpilot:replay` Maven goal turns recorded plans into regression tests. It defaults to the
  `integration-test` phase (and runs in `verify`), starts the application with the bundled agent on a free
  loopback port, waits for the endpoint, replays configured plan files or directories with the bundled MCP
  replay CLI and stops the application again after success, failure or timeout. Variables come only from
  environment variables (`varEnv`) or UTF-8 files (`varFile`) and their values are never printed or written to
  the JUnit reports. Each plan writes `target/swingpilot-reports/<plan>.xml`, each failed step a PNG under
  `target/swingpilot-failures/<plan>/`; a failed plan fails `mvn verify`. The replay CLI needs Java 11+
  (`mcpJavaHome` or automatic discovery), and docs show running Maven with `xvfb-run` in Linux CI. Unit tests
  cover success, failure reports and screenshots, secret masking, plan timeout, startup timeout and process
  cleanup; invoker samples cover lifecycle binding, plan directories, file variables and a failing plan that
  breaks `verify` without leaving the application running. See
  [docs/maven-plugin.md](docs/maven-plugin.md#replay-goal).
- The replay CLI accepts `--screenshot-dir <dir>` to choose where failure screenshots are written (default
  `swingpilot/failure-step-N.png`), and uses the chosen report path even outside the working directory when run
  from the command line.
- New `swingpilot:setup` and `swingpilot:uninstall` Maven goals configure Claude Code, Claude Desktop, Cursor,
  Codex and OpenCode for the bundled MCP server. Setup copies the server jar to the fixed per-user SwingPilot
  folder, finds a Java 11+ executable (or asks for its path), previews every change and waits for confirmation
  (`-Dswingpilot.yes=true` for scripts), keeps other MCP servers and settings, writes `<file>.bak` backups and
  writes files atomically. A repeated setup is a no-op. Uninstall removes the `swingpilot` entries, deletes
  configuration files and folders created by setup when they are otherwise empty, and removes the copied jar
  when no client uses it, leaving other MCP servers unchanged. Unit tests cover setup, repeated setup and
  uninstall for every client; invoker samples run the same flow through Maven. See
  [docs/maven-plugin.md](docs/maven-plugin.md#setup-and-uninstall-goals).
- `swingpilot:run` can start the application with its own JDK instead of the one running Maven. It chooses the
  JDK in this order: the new `javaHome` parameter (property `swingpilot.javaHome`), the JDK toolchain selected
  by `maven-toolchains-plugin`, then Maven's JVM. The goal validates the chosen Java home and reports a missing
  directory or `bin/java` before the application starts, and logs the chosen executable, source and Java
  version at startup. Unit tests cover the order and validation, an invoker sample covers `javaHome`, and CI
  starts a Java 7 sample from Maven on Java 17 through both `javaHome` and a Maven toolchain. See
  [docs/maven-plugin.md](docs/maven-plugin.md#application-jdk).
- The new `swingpilot:run` Maven goal compiles the project, resolves its runtime class path with reactor class
  folders before their jars, finds the main class from the jar, assembly or exec plugin settings (with
  `mainClass` / `-Dswingpilot.mainClass` to override), and starts the application in its own JVM with the bundled
  agent at `port=0,token=auto`. The agent registers the process so an MCP server finds the single running app
  without a port or token setting. Long class paths use a pathing jar on Windows, and Maven shutdown or Ctrl+C
  stops the application. The demo POM includes the plugin and the integration tests start a single-module and a
  multi-module sample project without plugin parameters. See [docs/maven-plugin.md](docs/maven-plugin.md).
- New `swingpilot-maven-plugin` module, compiled for Java 8 and published to Maven Central with the parent,
  agent and MCP server. It uses the goal prefix `swingpilot` and bundles the matching `swingpilot-agent` and
  `swingpilot` jars under `META-INF/swingpilot/`. The `help` goal lists every goal and every parameter with its
  description (`-Ddetail=true` adds type, default, required flag and property; `-Dgoal=<name>` selects one goal).
  Integration tests run `swingpilot:help` against sample projects, CI runs it with Maven on Java 8, 11 and 21,
  and the release package, cosign signatures, attestations and Central deployment include the plugin jar. See
  [docs/maven-plugin.md](docs/maven-plugin.md).
- Recorded drag and drop plans keep the `swing_drag` selectors, row or tree node addressing, action and mode, so a
  drag runs on another machine and window size. Plan variables work in `source`, `target` and file paths in
  `files`; a drag is replayed as a writing step and is not repeated after an unknown result or with `retries` after
  it may have run, and the JUnit report lists each drag as its own step. `examples/plans/demo-drag.json` shows a
  table row drag and a file drop with variables; the contract tests replay it on Java 7 and Java 21.
- The endpoint wraps the JVM's default uncaught exception handler while it runs and passes every exception on to the
  original handler, which is restored on `stop()`. Exceptions from listeners, `invokeLater` or worker threads are
  reported in the next action answer as `uncaughtExceptions`, with type, message and a short stack trace (at most 20
  exceptions, 8 stack frames each). Each exception appears once. Values passed with `sensitive=true` and text typed
  into a `JPasswordField` are masked as `***` in the report.
- Actions wait before they run until the target exists, is visible and enabled and no modal dialog or visible glass
  pane blocks it. `waitMs` per call (0 to 10000, default 2000) limits the wait, which runs on the HTTP worker thread
  and never blocks the event dispatch thread. On timeout the action has not run and the answer reports the reason
  with `details.executed=false`, naming a blocking modal dialog by its title or name. The MCP client includes
  `waitMs` in its write timeout so the answer is not lost. `swing_wait_for` is still available for other conditions.
- `swing_drag` (operation `drag`, direct endpoint `/drag`) drags inside the JVM while the window is in the
  background. Source and target are selectors (with row, tree node, column header or pixel offsets), and press,
  several drag steps and release go through the window so AWT picks the receivers like a real mouse. It works on
  sliders, split pane dividers and table column headers, checks coverage and the deny list on every drag point
  before the first event, reports the state before and after (`value`, `dividerLocation`, column widths and order)
  and records the selectors and offsets in plans.
- Drag-enabled sources with a `TransferHandler` now run through the application's own transfer code instead of
  the native platform drag. The source's `createTransferable` creates the data; the target's drop target receives
  `dragEnter`, `dragOver` and `drop` events at the real component position, so `canImport` and `importData` see the
  correct drop point; and `exportDone` runs with `COPY`, `MOVE` or `NONE`. `action=copy` (default) and
  `action=move` are supported. The answer reports `transfer`, `accepted`/`rejected`, `requestedAction`, `action`,
  `exportDone`, `dropPoint`, `target` and `events`, and a rejected drop leaves source and target unchanged with a
  `reason`. The demo has a `Drag` tab with a copy/move list source, an accepting target that shows the drop point
  and action, and a rejecting target. Works on Java 7, 8 and 21 without internal JDK APIs; on Java 16+ library
  mode without `-javaagent`, `--add-opens` for `javax.swing` and `java.awt.dnd` is required (the agent opens them
  itself).
- `swing_drag` accepts `files`, a list of local file paths, and drops them on the target as `javaFileListFlavor`
  (single files and several files). Missing files and directories are rejected before the first drop event; only
  regular files inside the application working directory are allowed unless `swingpilot.dangerous=true`, and
  symbolic links are resolved before that check. The answer reports the resolved `files` and the usual transfer
  result; file drops use `action=copy`. The demo has a `File drop` tab with an accepting target.
- Lists, tables and trees now work as content-addressed drop targets for `swing_drag`. `targetPosition=on`
  (default), `before`, `after` or `between` places the drop on an item, cell, row or node or between two of them,
  using the component's `DropMode`; source and target elements are named by content (`sourceValue`/`targetValue`,
  `targetRow=Column=Value`, `targetNode=Root > Folder`) without pixel coordinates. The target position is scrolled
  into view before the drop, the answer reports `targetLocation`, and a position the drop mode cannot represent
  answers `UNSUPPORTED_ACTION`. The demo has a `Drop targets` tab with a list, table and tree target.
- `swing_click` and `swing_hover` accept `mode=user`: the events are dispatched to the window at the component's
  point, in the order a real mouse produces them (enter, move, press, release, click), so AWT picks the receiver.
  A click on a label reaches a clickable parent panel, table cells and spinner arrows get their events, and the
  previous component receives its exit event. It works while the window is in the background, and recorded plans
  keep the mode. The default is now `mode=user`; `mode=fire` triggers directly (see Changed behaviour).
- In `mode=user`, `swing_click` moves the focus to the clicked component before the mouse events and the button's
  action run, also while the window is in the background. The previous field's `InputVerifier` and focus listeners
  run first, so a formatted field commits its value before the action reads it. If an `InputVerifier` refuses the
  focus change, the click is not executed and answers `FOCUS_REJECTED` with `details.focusOwner` naming the field
  that kept the focus. The demo has a `Focus` tab with a verified field and a formatted field for the tests.
- In `mode=user`, `swing_click` and `swing_hover` check the topmost component at the point: if another component
  covers the target, the action is rejected with `NODE_COVERED` and names the covering component with its type,
  name and text. A target outside the visible area of a scroll pane is scrolled into view first, checked again and
  clicked at its new position; a target that cannot be brought into the window answers `NODE_OFFSCREEN`.
- `swing_launch_app` starts a command (`java -jar`, `.bat`/shell script, Maven or Gradle) with `workingDir` and
  optional `javaVersion`, finds the application JVM in the process tree (skipping Maven/Gradle/launcher JVMs),
  attaches the agent, waits for the endpoint and returns the last output lines on failure without environment
  values. `swing_stop_app` stops only processes with a live SwingPilot agent and tries a normal exit first. Both
  have destructive hints and can be turned off with `SWINGPILOT_PROCESS_TOOLS=false`.
- `swing_connect_app pid=<pid>` attaches the SwingPilot agent (carried in the MCP jar) to an already running Java
  process through the Attach API, connects directly when the application already has an agent, waits for the
  endpoint and checks its token, and selects that application for following calls without a port. It never
  attaches implicitly. Attach settings (`readonly`, `dangerous`, `strictSelectors`, `deny`, `notes`, `auditFile`)
  are passed in an owner-only temporary JSON config file that the agent deletes after reading; attaching defaults
  to read-only unless `SWINGPILOT_READONLY=false` or `SWINGPILOT_DANGEROUS=true` allows actions.
- `swing_list_apps` lists running Java applications by combining the Attach API with the process registry: process
  ID, main class or jar, Java version, agent status, port and attachability. Command-line arguments are never
  returned and the MCP server's own process is hidden.
- `swing_action_status` (operation `actionStatus`) reports whether an action that answered `pending` is still running,
  done or failed. `pending` answers carry the `actionId` for it.
- `label=` finds a field by a label that only stands before or above it. The result then has `labelInferred: true`; when
  two readings are possible there is no match.
- The Java agent accepts `readonly`, `dangerous` and `strictSelectors` as arguments. The effective switches are printed
  at the start; `/health` also reports `strictSelectors` and `actionTimeoutMs`.
- `--var-env name=VARIABLE` and `--var-file name=path` pass plan variables to the replay CLI without showing them in the
  process list. Values that the endpoint repeats appear as `${name}` in the replay output and the JUnit report.
- `commit` and `typed` work on editable combo boxes.
- Installers for Linux and macOS: `scripts/install-claude-code.sh` and `scripts/install-claude-desktop.sh`.
- Per-process registry: every endpoint writes `<pid>.json` next to the token files with the bound port, main
  class, Java version, agent version, start time and owner-only token. `port=0` picks a free port, stale files of
  dead processes are removed, and a single running app is found by the MCP server without a port setting; the
  existing `<port>.token` files keep working.
- CI runs the window tests on `windows-latest` with the Windows look and feel at 100 % and 150 % display scaling
  (`sun.java2d.uiScale=1.5`), and uploads Surefire reports and screenshots of showing windows and the screen when a
  test fails. New `InputCharactersUiTest` and `DisplayScalingUiTest` cover umlauts, AltGr characters and 150 %
  scaling for typing, `mode=user` clicks and paint/robot screenshots.

### Fixes

- Attach failures now name a stable code and the next step (`ATTACH_API_UNAVAILABLE`,
  `ATTACH_PERMISSION_DENIED`, `ATTACH_PROCESS_NOT_FOUND`, `ATTACH_DYNAMIC_AGENT_DISABLED`,
  `ATTACH_UNSUPPORTED_JVM`, `ATTACH_OWN_PROCESS`, `ATTACH_AGENT_JAR_MISSING`). When the MCP server runs on a
  JRE without `jdk.attach`, it finds an installed JDK and runs the attach helper there, so attaching works without
  changing the MCP startup. See `docs/troubleshooting.md`.
- Lost answers to actions are reported as `RESULT_UNKNOWN` instead of a plain connection error, and the client waits
  longer than the endpoint can take. Error details of the endpoint reach the MCP client.
- Captions written as HTML can be found by the text the user sees, in selectors, menus, tabs and deny patterns.
- With two labels for one field, a `label=` deny pattern for the first one did not lock the field.
- The JUnit report of a replay lists steps that did not run as skipped, contains times, and stays valid XML when a
  message contains control characters.
- `pin-release.sh` keeps the launcher executable, and `build-release.sh` no longer relies on GNU tools.

### Tool list

- The descriptions in `tools/list` are about a quarter shorter; names, parameters and safety hints are unchanged. A test
  limits the size per profile.

### Documentation

- The README covers the first safe start. The references moved to `docs/`.
- Added an Attach API compatibility matrix and repeatable runners for JDK 11/17/21 attaching to the demo on Java
  7/8/21 (`attach-tests/`, `docs/compatibility.md#attaching-to-a-running-jvm`), plus a Linux/Windows CI job. Java
  7/8 targets report `AgentLoadException: 0` after a successful load, Java 21 warns unless started with
  `-XX:+EnableDynamicAgentLoading`, and OpenWebStart's JNLP security manager blocks attached agents.

## 0.3.0 (2026-12-29)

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
- Published to Maven Central as `io.github.dbuedenbender:swingpilot-agent` and
  `io.github.dbuedenbender:swingpilot`; the release workflow deploys through the Sonatype Central Portal.
- Added the Claude Code plugin, Claude Desktop MCPB extension, MCP Registry metadata, JBang catalog and MCP client
  installation guides.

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
