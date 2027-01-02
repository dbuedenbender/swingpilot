# Actions, dialogs and tables

The version numbers here name 0.3.0, the latest release. What needs the unreleased 0.4.0 is marked *from 0.4.0*:
the wait before an action runs, `mode=user` mouse input, drag and drop, opening screens and uncaught exceptions.

Actions go through the components' own API (`doClick`, `setSelectedIndex`, the table's cell editor), so the
application's listeners and validation run as for a user. Key and mouse events are sent to the component
directly and work while the window is in the background. Only the robot tools move the real mouse.

Before an action runs, the endpoint waits until its target exists, is visible and enabled, and no modal dialog or
visible glass pane covers it. The wait limit is per call: `waitMs` (default 2000, maximum 10000; `0` checks once and
fails at once). The wait polls on the HTTP worker thread, never on the event dispatch thread. One call is enough
while a screen is still loading; `swing_wait_for` is only needed for conditions beyond a ready target. If the limit
is reached, nothing is executed: the answer is `NODE_NOT_FOUND`, `NODE_HIDDEN`, `NODE_DISABLED` or `NODE_COVERED`
with the reason in the message and `details.executed=false`. A target behind a modal dialog names the dialog
(title, or its name when it has no title) in the message and `details.blockedBy`; a busy glass pane is named the same
way. While a dialog is open, actions on components of the dialog itself are not blocked.

`swing_click` and `swing_hover` default to `mode=user`: a call without a mode uses the window-point mode, so a test
only passes when a user could do the same. The point is converted to window coordinates and the events (enter, move,
press, release and click, in the order a real mouse produces them) are dispatched to the window, so AWT picks the
receiver: a click on a label reaches a clickable panel behind it, a table cell reaches the table and a spinner arrow
reaches its button. The last mouse position is remembered, so the previous component gets its exit event; this also
works while the window is in the background. New recorded plans store the effective mode. Existing plans without a
mode keep the old defaults when replayed: `fire` for `swing_click` and `mouse` for `swing_hover`. The old defaults
remain available as settings: `swingpilot.clickMode=fire` (`SWINGPILOT_CLICK_MODE`, agent argument/config
`clickMode`) and `swingpilot.hoverMode=mouse` (`SWINGPILOT_HOVER_MODE`, agent argument/config `hoverMode`); explicit
`mode=fire` or `mode=mouse` on a call always wins.

Before a `mode=user` click, the focus moves to the clicked component, as it does for a real mouse press: the previous
field's `InputVerifier` and the focus listeners run before the mouse events and the button's action. A formatted field
therefore commits and formats its value before the action reads it. If the `InputVerifier` refuses the focus change, the
click is not executed and the answer is `FOCUS_REJECTED`; `details.focusOwner` and the message name the field that kept
the focus. This also works while the window is in the background. A click on a non-focusable component (such as a label
in a clickable panel) leaves the focus where it is, as for a user.

Before a `mode=user` click or hover, the deny list is checked for the named component, the topmost component
at the point and the actual mouse receiver, including their parents, in the same event-thread step as the
event. A hit on a denied component (also through coordinates, a parent panel, a neighbouring component, a
popup, a glass pane or a layered pane) fails with `NODE_DENIED` and names the deny pattern. Robot clicks and
drag points are checked the same way, including the points a drag passes over.

Also before a `mode=user` click or hover, the topmost component at the point is checked. If it is not the target or a
component in the same hierarchy (a label inside a clickable panel or a spinner arrow button, for example), the
action fails with `NODE_COVERED` without firing anything; the error names the covering component with its type,
name and text, says that a user could not do this, and names `mode=fire` as the way to trigger a button or menu item
directly. A target outside the visible area of a scroll pane is scrolled into view first, and the point is
checked and used at its new position. A target that cannot be brought into the window fails with `NODE_OFFSCREEN`.

## Dragging (from 0.4.0)

`swing_drag` (operation `drag`) drags inside the JVM without moving the user's mouse. It dispatches enter, move,
press, several drag steps (`steps`, default 10) and release to the window at the source and target points, so AWT
finds the receivers like a real mouse and the drag works while the window is in the background. `source` names the
component under the press; `target` names the component at the release, or leave it out and give a pixel offset.
Source and target accept the usual selectors, plus:

- `row` / `targetRow`: a table row index or `Column=Value` content condition; the point is in the cell (with
  `column`/`sourceColumn` and `targetColumn`, default first column).
- `treeNode` / `targetNode` (also `sourceNode`): a visible tree node text or path `Root > Child`; the node is scrolled
  into view and the point is its center. `index`/`targetIndex` accepts a visible row index.
- `sourceValue` / `targetValue` (also `sourceItem`/`targetItem` for lists, and `targetValue` for tree nodes): a list
  item by its rendered text; the item is scrolled into view first. `sourceIndex`/`index` and `targetIndex` address
  list items and tree rows by index.
- `targetPosition`: `on` (default), `before`, `after` or `between` (same as `before`). For a `JList`, `JTable` or
  `JTree` drop target this puts the drop on an item, cell or node or between two of them, exactly where the
  component's `DropMode` expects it: list items, table cells or rows (`ON_OR_INSERT`, `INSERT_ROWS` ...) and tree
  nodes or child nodes at a path (`Root > Folder > Child`). The target is scrolled into view first, and a position
  the component's drop mode cannot represent is rejected with `UNSUPPORTED_ACTION`. The answer includes
  `targetLocation` with the resolved kind, index/row/column/path and `insert`.
- `columnHeader` / `targetColumnHeader` (also `sourceColumnHeader`/`targetColumnHeader`): a table column header; the
  press is at the right edge, the resize grip of the header. A `JTableHeader` selector accepts `column` as well.
- `x`/`y`, `targetX`/`targetY`: a point in the source or target component; otherwise a `JSlider` starts at its thumb
  and a `JSplitPane` at its divider. `dx`/`dy` (also `offsetX`/`offsetY`) move the target point by pixels; without
  `target` they offset the source point. `toX`/`toY` and `x1`/`y1`/`x2`/`y2` are also accepted.

Before the first event the deny list is checked for the named source and target, all their parents, the
`TransferHandler` source and resolved drop target (also for file drops), the topmost components and actual mouse
receivers at the start, end and every step point. If any of them is locked the whole drag is rejected with
`NODE_DENIED` and names the pattern: `createTransferable`, `exportDone`, `canImport` and `importData` do not run,
so the source and target stay untouched and no event is sent. Covered and off-screen points answer `NODE_COVERED`
and `NODE_OFFSCREEN`, and for slider, divider and column drags the focus moves to the dragged component as for a
`mode=user` click. The audit log records the source, target and action of a drag without the transferred data,
file list or drop contents.

A source that is drag-enabled and has a `TransferHandler` (JTable, JList, JTree, JTextComponent or a custom
component) uses the application's transfer code automatically, without the platform drag and drop and in the
background. The source's `TransferHandler.createTransferable` creates the data. The target's drop target receives
`dragEnter`, several `dragOver` events along the path and `drop` at the real component position, so its
`canImport` and `importData` see the correct drop point. `action=copy` (default) or `action=move` chooses the drop
action; the source must allow it, otherwise the call answers `UNSUPPORTED_ACTION` before any handler runs. The
answer reports `transfer: true`, `accepted`/`rejected`, `requestedAction`, `action`, `exportDone`, `dropPoint`
(component coordinates), `target`, `events` and a `reason` after a rejected drop. A rejected drop (canImport or
importData returns false, or no drop target is reached) leaves source and target unchanged, and the source's
`exportDone` still runs with `NONE`; after an accepted drop it runs with `COPY` or `MOVE`. Lists, tables and trees
are addressed by content (`sourceValue`, `targetValue`, `targetRow=Column=Value`, `targetNode=Root > Folder`) and
drop on or between elements with `targetPosition`, so no pixel coordinates are needed. The demo has a `Drop targets`
tab with one list, table and tree drop target.

Local files can be dropped without a source component with `files`, a list of file paths (a JSON array in the HTTP
API, an array argument in the MCP tool, or newline separated). They are offered to the target as
`javaFileListFlavor` and the target is addressed like any other drop target (`target`, `targetX`/`targetY`,
`targetValue`, `targetRow`, `targetNode`, `targetPosition`). Only regular files inside the application's working
directory are allowed; symbolic links are resolved before the check, so a link inside the working directory that
points elsewhere is rejected too. Paths outside the working directory answer `DANGEROUS_DISABLED` unless the
endpoint runs with `dangerous=true`. Missing files answer `FILE_NOT_FOUND` and directories `INVALID_VALUE` before
the first drop event runs. File drops use `action=copy`; the answer reports `files` with the resolved paths and the
usual transfer fields. The demo has a `File drop` tab with a target that accepts `javaFileListFlavor`.

Recorded plans keep the `swing_drag` selectors, row or tree node addressing, action and mode, so a drag recorded
once runs with another window size and on another machine. Plan variables work in `source`, `target` and every path
in `files`: write `${source}`, `${target}` or `${file}` in the plan and pass the values with
`swing_replay variables=...`, `--var`, `--var-env` or `--var-file`. A drag is a writing step: during a replay with
`retries` it is not repeated after an unknown result or after an action that may have run, because a second drop
could repeat the application's change. Each drag is its own step in the JUnit report. `examples/plans/demo-drag.json`
shows a table row drag and a file drop using variables; the contract tests replay it on Java 7 and Java 21.
The `swingpilot:replay` Maven goal runs plans in `integration-test`/`verify`, starts and stops the application,
passes variables from environment variables or files and writes JUnit reports and failure screenshots; see
[Maven plugin](maven-plugin.md#replay-goal).

The answer reports `before` and `after` state, `changed`, and `beforeValue`/`afterValue` where there is one value:
`value` with `min`/`max` for a slider or scroll bar, `dividerLocation` and `orientation` for a split pane,
`columns`, `columnOrder` and `columnWidths` for a table, and `items`, `rowCount` and `selectedIndex` for a list.
`from` and `to` are the window points that were used.

A listener that opens a modal dialog does not return until the dialog closes. The action answers `status: pending`
as soon as the new modal dialog is showing (dialogs that were already open before the action do not count), instead
of waiting for the configured timeout (default two seconds); the timeout still applies to a listener that is busy
without opening a dialog. Reading still works while the dialog is open, so the agent can list the windows, read
the dialog and answer it with `swing_window action=accept` (default button) or `action=dismiss` (ESCAPE), or click
one of its buttons. Each dialog in the answer names its `defaultButton`, the button that `accept` and ENTER press;
some applications make Cancel the default, so check it before accepting.

Some applications open their dialogs later through `invokeLater`, after the listener has returned; the action
then answers `done`. Pass `settleMs` (up to 10000) to any write action: the endpoint then waits for a modal dialog
and adds it as `dialogs` to the answer. It answers as soon as a dialog is open; without one it waits the full time.

## Answering dialogs in one step (from 0.4.0)

`swing_dialog` (write operation `dialog`, direct `POST /dialog`) answers an open modal dialog. `button` takes a
role (`ok`, `yes`, `no`, `cancel`, `open`, `save`, `close`) or a button text. Role texts come from the look and
feel and the component locale, so the same call works with a German, English or French interface; `close` presses
a Close button when there is one and otherwise closes the dialog window. `text` fills an input dialog (or picks
the value of its combo box) and `path` selects a file or directory in a file chooser; without an explicit button,
a path presses the chooser's Open/Save button and text presses OK. `window` selects a dialog by index or
`title:<text>`; without it the newest open dialog is used. The answer contains `status: done`, the dialog's
`title`, `message`, `buttons`, `defaultButton`, the `button` that was pressed, `stillOpen` and the nested `dialog`
entry. When no dialog is open it fails with `DIALOG_NOT_FOUND`.

Action tools (`swing_click`, `swing_press_key`, `swing_click_menu`, `swing_table` and the other write actions,
HTTP operations too) accept `dialog=<role or text>` to answer the modal dialog the action opens in the same call,
so deleting a row and confirming it is one request. Optional `dialogText`/`dialogPath` fill input and file
dialogs. The action fails with `DIALOG_NOT_FOUND` when no dialog opens within `actionTimeoutMs`, including
dialogs opened later through `invokeLater`. Answers carry the dialog's title, message and button next to the
action's own result and updated screen. Deny-list patterns for the predicted dialog button are checked before the
action starts where possible; the actual button is checked again before it is pressed, so a denied dialog button
is never pressed and its action does not run. Paths outside the application's working directory are rejected with
`DANGEROUS_DISABLED` unless the endpoint runs with `swingpilot.dangerous=true`, before the action starts or the
dialog button is pressed. Text and paths are only applied after the target button passed the deny check.

## Updated screen in the answer (from 0.4.0)

Write actions return what changed on screen in the same answer, so a second read call is usually not needed.
`view=changes` is the default, `view=full` returns the complete compact text view and `view=none` leaves the view
out. All action tools and all HTTP write operations accept `view`; an invalid value answers `INVALID_VALUE`
before the action runs.

With `view=changes` the endpoint takes the compact text view of all showing windows before the action and again
afterwards (also after `settleMs`, so late updates are included) and compares them by component and window `uid`.
The answer carries `view` with `new` (also `added`), `removed` and `changed` entries; a changed entry has its
`before` and `after` line. Window headers and the `focused` state are part of the compact view, so new windows,
dialogs and a changed focus are reported too. `view=full` returns the compact text view as a string. The
snapshot shows at most 500 components (`maxDepth` 50), and only the changed lines are in `changes`, so a single
changed field stays small even on a large screen. `swing_batch` returns only the view of its last action. An empty
default snapshot (no showing window) adds no `view`. See [Tools](tools.md) and [HTTP API](http-api.md).

## When an action does not simply answer done

| Answer | Was it executed? | What to do |
|---|---|---|
| `NODE_NOT_FOUND`, `NODE_HIDDEN`, `NODE_DISABLED` or `NODE_COVERED` with `details.executed=false` | No. The target was not ready within `waitMs`; the message names the reason, a blocking modal dialog or a busy glass pane. | Answer or close the dialog, wait for loading to finish, or raise `waitMs`. |
| `EDT_TIMEOUT` with `details.executed=false` | No. The action was still waiting for the event dispatch thread and has been cancelled. | Repeat it when the application responds again. |
| `status: pending` with `dialogs` | It is running and waits for a modal dialog. | Read the dialog and answer it. Do not repeat the action. |
| `status: pending` without `dialogs` | It is running in a slow listener. | Ask `swing_action_status` with the `actionId` until it is finished. Do not repeat the action. |
| `RESULT_UNKNOWN` (the connection broke before the answer arrived) | Possibly. | Read the affected fields, tables and windows first. Repeat only what did not happen. |

An action that has finished can still carry a `warning` that the UI could not be read afterwards. It was executed;
do not repeat it.

`swing_action_status` reports `RUNNING`, `DONE` or `FAILED` for the last 100 actions that answered `pending`. It
leaves out entered text and the original error message, because both can contain passwords.

## Opening screens (from 0.4.0)

`swing_open_screen` (operation `openScreen`, direct endpoint `POST /screen/open`) opens a window or a Swing panel
directly, without going through a menu. Give either `bean` (the name of a Spring bean that is a `java.awt.Window`
or `javax.swing.JComponent`, found through the same reflective context discovery as `swing_spring_beans`) or
`className` (the fully qualified name of a class with a constructor without parameters, for applications without
Spring). A panel is placed in a new frame that is disposed when closed. The bean or class is constructed and
shown on the event dispatch thread. If the screen is already open, it is brought to the front instead of being
created twice.

An unsuitable class or bean (not a window or panel, abstract, or a Spring bean that is not a screen) fails with
`UNSUPPORTED_NODE` and creates no empty window. A class whose constructors need parameters fails with
`UNSUPPORTED_NODE` and lists the constructor parameter types (and names from `@ConstructorProperties`, when
present); use `bean` for a Spring-managed screen that has dependencies. A missing class or bean is
`NODE_NOT_FOUND`. The answer carries `status: done`, `created`/`reused`, `source` (`spring` or `class`), `bean` or
`className`, the `window` entry with index, type, `uid`, title and bounds, and the window `uid` at the top level.
Opening a screen is a write operation: read-only mode rejects it with `READ_ONLY`. A screen denied by a `bean=` or
`class=` pattern in `swingpilot.deny` fails with `NODE_DENIED` before the bean or class is created or its static
initialiser runs. Opened and rejected screens are recorded in the audit log.

## Uncaught application exceptions (from 0.4.0)

While the endpoint runs it wraps the JVM's default uncaught exception handler and passes every exception on to the
previous handler, so the application's own error handling works as before. The original handler is restored when the
endpoint stops. Exceptions that reach the handler since the last operation answer (from a listener, `invokeLater` or a
worker thread) are added to the next action answer as `uncaughtExceptions`:

```json
{"uncaughtExceptions": [{"type": "java.lang.IllegalStateException", "message": "boom",
  "stackTrace": "at example.App$1.actionPerformed(App.java:42)\n... 3 more"}]}
```

Each exception appears once. The list keeps at most 20 exceptions, and each stack trace the first 8 frames plus the
number of omitted frames. Values passed with `sensitive=true` and text typed into a `JPasswordField` are replaced by
`***` in the type, message and stack trace of the report.

## Combo boxes and spinners

- `swing_set_text` on an editable combo box selects the text as its value. With `commit` the key or the focus change
  goes to its editor. `typed=true` types into the editor; without `commit` the value then stays unselected, as for a
  user who has not left the field yet.
- A date spinner takes `2026-11-27` or `2026-11-27T14:30:00`. Dates that do not exist, such as `2026-02-30`, and
  trailing characters are rejected with `INVALID_VALUE`.

## Tables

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
