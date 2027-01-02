# Tools

The version numbers here name 0.3.0, the latest release. Tools marked *from 0.4.0* need the unreleased next
release; builds from `main` report `0.4.0-SNAPSHOT`.

| Tool | Profile | What it does |
|---|---|---|
| `swing_health` | core | Java version, look and feel, window titles, app notes, and the effective `readonly`, `dangerous`, `hotreload`, `hotreloadFolders`, `structuralChanges`, `strictSelectors`, `clickMode`, `hoverMode`, `token` and `audit` state |
| `swing_list_apps` | standard | *From 0.4.0:* Running JVMs with pid, main class or jar, Java version, agent status, port and attachability (never command-line arguments) |
| `swing_connect_app` | standard | *From 0.4.0:* Attach the agent to an open Java process by `pid` and use it for later calls without a port; direct if the agent is already running; attached endpoints default to `readonly=true` and receive the MCP server's deny/notes/audit settings |
| `swing_launch_app` | standard | *From 0.4.0:* Start a command (java, script, Maven, Gradle) with `workingDir`/`javaVersion`, attach the agent to the application JVM and wait for the endpoint; failure returns the last output lines |
| `swing_stop_app` | standard | *From 0.4.0:* Stop an application with a SwingPilot agent (`pid` or connected app); tries a normal exit before forcing and refuses processes without an agent |
| `swing_list_windows` | core | Showing windows with index, type, title, owner, bounds |
| `swing_get_view` | core | Flat list of the showing, interesting components with ref, label and state; *from 0.4.0* `format=text` returns a compact indented outline with role, name, label, Java field and application class, value, non-default state and `uid`, first table rows with row count and columns, tab names, combo box entries, closed menus with item count, and an open modal dialog first with a blocking notice; layout-only panels and default values are left out, and cut table rows, columns, cells and long texts say how to read the rest |
| `swing_get_tree` | standard | Component tree of a window or below a component |
| `swing_get_node` | core | Full state of one component, including table, list and tree rows and the Java `field`/`fieldClass` of the application |
| `swing_find` | core | All matches of a selector |
| `swing_screenshot` | core | PNG of a window or component |
| `swing_screenshot_diff` | standard | Pixel comparison with a baseline PNG |
| `swing_assert` | core | Checks text, value, count, visibility, selection and more |
| `swing_wait_for` | core | Waits until a component matches the same checks |
| `swing_wait_for_window` | standard | Waits for a window whose title contains a text |
| `swing_click` | core | Click; default `mode=user` clicks through the window at the point so AWT picks the receiver like a real mouse, moves the focus so `InputVerifier`s and focus listeners run first, rejects covered targets with `NODE_COVERED` (naming `mode=fire`), rejects a refused focus change with `FOCUS_REJECTED`, checks the actual receiver against the deny list and scrolls targets into view; `mode=fire` triggers buttons and menu items via `doClick`, `mode=mouse` sends synthetic events to the component (`SWINGPILOT_CLICK_MODE=fire` restores the old default) |
| `swing_drag` | standard | *From 0.4.0:* In-JVM drag with `source`/`target` selectors, row, tree node, column header, list item, column or pixel offsets; press, drag steps and release are dispatched to the window, so it works in a background window; moves sliders, split pane dividers and table column headers, reports `before`/`after`, checks coverage and the deny list on every drag point plus the source, target, their parents and the resolved `TransferHandler` source and drop target before the first event (`NODE_DENIED` leaves handlers untouched); drag-enabled sources use their `TransferHandler` automatically (`action=copy` or `move`) and report accepted/rejected, action and drop position; lists, tables and trees accept content-addressed drops on an item/cell/node or between elements (`targetPosition`), scrolled into view first; `files` drops local files as `javaFileListFlavor` (working directory only unless dangerous, symlinks resolved, missing files rejected before the drop); audit entries record source, target and action without transferred data; recorded plans keep selectors, row/tree node and mode, support variables in source/target/files, and replay drags as write steps that are not repeated after an unknown result |
| `swing_set_text`, `swing_type` | core | Replace text, or type it as key events (`typed=true` on `swing_set_text` clears and types); `commit=enter` (or `true`), `tab` or `focus` hands the value to bindings that write on Enter, on a real focus change or on focus loss; `sensitive=true` keeps custom password values out of recordings and uncaught-exception reports |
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
| `swing_dialog` | standard | *From 0.4.0:* Answer an open modal dialog by button role (`ok`, `yes`, `no`, `cancel`, `open`, `save`, `close`, using the look and feel's texts) or button text; `text` fills an input dialog and `path` selects a file or directory in a file chooser (outside the working directory only with `dangerous=true`); returns title and message; fails when no dialog is open |
| `swing_focus`, `swing_selection`, `swing_hover`, `swing_idle` | standard | Focus, multi-selection, hover (default `mode=user`, which checks coverage, checks the actual receiver against the deny list and scrolls into view; `mode=mouse` sends synthetic events; `SWINGPILOT_HOVER_MODE=mouse` restores the old default), wait for the event thread |
| `swing_action_status` | core | *From 0.4.0:* Outcome of an action that answered `pending`: running, done or failed |
| `swing_robot_click`, `swing_robot_drag` | all | Real mouse at window coordinates; the deny list is checked against the actual receiver at the click point and every drag point |
| `swing_exec` | core, opt-in | Any endpoint operation, also those whose tool the profile hides (including read-only `springContext`, `springBeans` and write `openScreen`); requires `SWINGPILOT_EXEC=true` |
| `swing_spring_beans` | standard | *From 0.4.0:* List Spring beans with name, type and scope; Swing windows and panels are listed separately and marked `open` when showing; `filter` matches name or type, `limit` caps the list and Spring's own beans are hidden unless `includeSpring=true`; reads bean definitions only, never creating lazy beans and never exposing property values |
| `swing_open_screen` | standard | *From 0.4.0:* Open a window or panel on the event thread: a Spring bean by `bean`, or a class by `className` with a constructor without parameters (without Spring); shows a panel in a new frame, brings an already open screen to the front instead of creating it twice, reports constructors that need parameters, rejects unsuitable classes and beans without an empty window, refuses screens denied by `bean=`/`class=` deny patterns before creating or initialising them (`NODE_DENIED`), audits opened and rejected screens, and returns the window with its `uid` |
| `swing_hot_reload` | standard | *From 0.4.0:* Reload compiled classes from `swingpilot.hotreloadFolders` into the running app through `redefineClasses` (`classes` as array or comma-separated names); compares classes by method, applies all changed method bodies in one step or none, returns `changed` classes and `changedMethods`, reports `unchanged` when nothing changed, applies structural changes on JetBrains Runtime with `-XX:+AllowEnhancedClassRedefinition` (`structuralChanges=true` in `swing_health`; new methods, fields and lambdas included, with static initialisers not running again) and on a standard JVM rejects them for the whole batch before applying anything (`HOTRELOAD_REJECTED` with `applied=false`, `reason`, `restartRequired` and structural differences), rebuilds affected open screens with `mode=automatic` (default), `never` or `all` and reports screens that must be opened again, requires `swingpilot.hotreload=true` and is rejected in read-only mode; audits every attempt. For a structural change of an app started with `swing_launch_app` that was rejected or refused by the JVM, offers a restart: `returnPlan=<plan with returnPlan=true>` and `confirm=true` (unsaved input is lost) restart only that app, wait until ready, replay the plan, stop at the first failure and report the current screen; attached apps and unmarked plans are refused |
| `swing_batch` | core | Several tool calls in one request |
| `swing_retry` | standard | Repeats a tool call until it succeeds |
| `swing_record_start`, `swing_record_stop`, `swing_replay` | standard | Record and replay plans; *from 0.4.0* recorded actions use `field=` when the target has no component name; `returnPlan=true` on record start/stop writes `"returnPlan": true` for a plan that may be replayed after a restart (only marked plans are accepted there) |

From 0.4.0, action tools accept `waitMs` (default 2000, max 10000; `0` fails at once) and wait until the target exists, is
visible and enabled and no modal dialog or visible glass pane blocks it. On timeout the action does not run and the
error gives the reason (`details.executed=false`), naming a blocking dialog by its title or name.

From 0.4.0, action tools also accept `dialog=<role or text>` to answer a modal dialog that the action opens in
the same call (the same roles as `swing_dialog`), with optional `dialogText` and `dialogPath` for input and file
dialogs. The action fails with `DIALOG_NOT_FOUND` when no dialog opens, and its answer always includes the dialog's
title and message. A dialog button that matches a deny pattern is checked before the action starts where possible
and otherwise before it is pressed, so a denied button is never pressed.

From 0.4.0, action tools accept `view`: `changes` (default) compares the compact text view before and after the
action and returns `view` with `new`/`added`, `removed` and `changed` entries (`before`/`after`); new windows,
dialogs and a changed focus are included, and the comparison runs after `settleMs` so late updates are not lost.
`view=full` returns the complete compact text view as `view`, `view=none` omits it. `swing_batch` returns only the
last action's view. One changed field stays under 1 KB even on a screen with 400 components.
