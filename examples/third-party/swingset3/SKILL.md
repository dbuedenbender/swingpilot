---
name: swingset3-swingpilot
description: Build, start and drive SwingSet3 (the Swing showcase from Sun) through SwingPilot on Java 7, with selectors that work for each demo, replay plans and the pitfalls found while writing them. Use when an agent should operate SwingSet3, extend its plans, or use it as a third-party test target for SwingPilot.
---

# SwingSet3 with SwingPilot

SwingSet3 is a second test target besides the SwingPilot demo. It uses Nimbus, SwingX, internal frames, modal
dialogs, animated transitions and tables that load asynchronously, and none of its components were named for
automation. Everything below was tested on Java 7u80 (32-bit, Windows) with SwingPilot 0.3.0.

## Build and start

- Build once with a JDK 11 to 19: `buildSwingset.bat <jdk-11>` or `JAVA_HOME=<jdk-11> ./buildSwingset.sh`.
  Result: `build/swingset3.jar` plus `build/lib/`.
- Start with `startSwingset.bat -Java <java 7 java.exe>`; without `-Java` (or `JAVA`) the `java` on the PATH runs
  (often Java 8). Pass `-ReadOnly false` for the plans; the default is read-only. Port 8767, token in the per-user token
  file, so the MCP tools need `port=8767`.
- Check with `swing_health port=8767`: `java` should be `1.7.0-u80…`, `readonly` false, title `SwingSet3`.
- To restart, stop the process listening on 8767. `swing_window action=close` is refused without
  `swingpilot.dangerous=true`, and **File > Exit ends the application**; do not use it in plans.

## Opening a demo

The navigation on the left has one `DemoButton` per demo. Their texts end with a space (`"JTable "`), so
`text=JTable` does not match; select them by tooltip:

```json
{"tool": "swing_click", "args": {"selector": "tooltip*=Demonstrates JOptionPane"}}
{"tool": "swing_wait_for", "args": {"selector": "text=Show Input Dialog", "visible": true, "timeoutMs": 60000}}
```

Switching demos keeps the event dispatch thread busy for up to about 20 seconds (class loading and the slide
animation). The click often answers `pending` with `pendingReason=listener`; that is not an error. Follow every
demo switch with a `swing_wait_for` on a component of the new demo and a timeout of 60 seconds. With 20 seconds
a replay failed once with `EDT_TIMEOUT`. Reads during the switch can fail too (`/view` without nodes); retry
after a few seconds.

Loaded demos stay in the component tree after you switch away, so narrow type selectors with the demo class:
`within=TableDemo`, `within=TreeDemo`, `within=ListDemo`, `within=GridBagLayoutDemo`, `within=TextFieldDemo`,
`within=TabbedPaneDemo`. A bare `JSplitPane` matches SwingSet3's own `AnimatingSplitPane` (type selectors match
subclasses), not the one in the split pane demo.

## Selectors per demo

| Demo (tooltip starts with) | What works |
|---|---|
| `Demonstrates use of Swing's data grid` (JTable) | Table `JTable within=TableDemo`; search field `JTextField within=TableDemo`; `text=Show Only Winners`; status label `text=Showing 8540` when fully loaded |
| `Demonstrates JTree` | `swing_tree` with paths `Music > Jazz > Miles Davis`; `collapseAll`, `expand`, `select`, `collapse` |
| `Demonstrates JList` | `JList within=ListDemo`; prefix/suffix check boxes by text, e.g. `text=Micro within=ListDemo` |
| `Demonstrates GridBagLayout` (calculator) | Keys `text=7`, `text=*`, `text==`, `text=sqrt`, `text=C` within `GridBagLayoutDemo`; display `JTextField within=GridBagLayoutDemo` |
| `Demonstrates JComboBox` | `label=Presets:`, `label=Hair:`, `label=Eyes & Nose:`, `label=Mouth:` (linked labels); `swing_select` by item text |
| `Demonstrates the JTextField` | `JFormattedTextField` (date like `Jan 1, 2000`, `commit=enter`), `text=Go within=TextFieldDemo`, result label e.g. `text=Saturday`; two `JPasswordField` (`nth=1` for the second); `JHistoryTextField` |
| `Demonstrates the JSlider` | `JSlider within=title=Plain` (titled borders work as `within=title=…`); label `text*=Slider Value` |
| `Demonstrates JSpinner` | `JSpinner within=title=Steps 1..1000`; `label=Iterations` recomputes the fractal on the event thread and answers `pending` |
| `Demonstrates JSplitPane` | Radio buttons `text=Vertical Split` / `text=Horizontal Split`; spinners `label=Divider Size` etc. |
| `Demonstrates JTabbedPane` | Placement radios `text=Top/Left/Bottom/Right`; `swing_tab selector=JTabbedPane within=TabbedPaneDemo tab=Miranda` |
| `Demonstrates JCheckBox` (toggle buttons) | Radios within `title=Text Radio Buttons` or `title=Image Radio Buttons`; option check boxes by text |
| `Demonstrates JInternalFrame` | Generator frame `accessible=Internal Frame Generator`; title field `JTextField` within it; the four create buttons are icon-only without tooltip, so `JButton nth=0..3` within it; close a frame with `tooltip=Close within=accessible*=<title>` |
| `Demonstrates JOptionPane` | `text=Show Input Dialog`, `…Warning…`, `…Message…`, `…Component…`, `…Confirmation Dialog` |
| `Demonstrates JColorChooser` | `text=Background`, `Gradient 1`, `Gradient 2`, `Perimeter` open a modal color chooser (buttons OK, Cancel, Reset) |
| `Demonstrates JFrame` / `JDialog` / `JWindow` | `text=Show JFrame...` etc. open a non-modal window; `swing_wait_for_window title=Demo JFrame` |
| `Demonstrates the JProgressBar` | `text=Start Loading Text`, `text=Stop Loading Text`; `JProgressBar` value |
| `Demonstrates how tooltips` | Labels with tooltips; `swing_hover` works, the tooltip itself is not listed as a window |

Menus: `swing_click_menu path="View > Look and Feel > Metal"` (and back to `Nimbus`), `View > Show Source Code`.
`swing_health` reports the active look and feel.

The mirror's source code viewer builds file URLs as `"file://" + user.dir + "/src/..."`. On Windows the drive
letter becomes a host name (`UnknownHostException: C`), the viewer keeps entries without a text pane, and the
next look-and-feel switch throws a `NullPointerException` in `CodeViewer.updateUI`. SwingSet3 shows it in a
modal "SwingSet3 Error" dialog and is broken afterwards: demo clicks fail with `ACTION_FAILED:
NullPointerException` and dialogs pile up. The build scripts patch that line in `Demo.java` to load the sources
from the classpath and put the `.java` files into the jar. A jar built before that patch shows the bug; rebuild
it. Setting `-Duser.dir=/C:/...` instead does not work: Java 7 then fails at startup in `FileSystems.getDefault`.

## Dialogs

- Modal dialogs come back as `status=pending` with `dialogs` (title, message, buttons, `defaultButton`). Answer
  them with `swing_window action=accept` (default button) or `dismiss` (ESC), or click a button.
- The confirmation dialog opens a second message dialog after the answer. Put `settleMs=1000` on the
  `accept`, then the second dialog appears in the same answer.
- `Show Input Dialog` is not always reported by the click itself; use `settleMs=1500` on the click. Its text
  field is `JTextField within=JOptionPane`.
- The component dialog's default button is `Probably`, not `Yes`.
- The non-modal demo windows (JFrame, JDialog, JWindow) cannot be closed without `dangerous`, and
  `dismiss` leaves them open (`stillOpen: true`). They disappear when you switch to another demo.

## Pitfalls

- `label=` only finds fields linked with `setLabelFor`. The JTable search field and the internal frame title
  field are not linked; use the type within the demo.
- Internal frame titles end with two spaces (`"Pilot  "`), so `accessible=Pilot` finds nothing; use
  `accessible*=Pilot`.
- The source code view on the right shows the current demo's Java source as text. `text*=` therefore also
  matches strings from the source, e.g. `text*=Get outside!` while the JOptionPane demo is open. Scope dialog
  checks with `within=JOptionPane`.
- Tree items in `swing_get_node` carry indentation and ` [expanded]`; pass plain paths (`Music > Jazz`) to
  `swing_tree`.
- Tab titles can be HTML (`<html><font color=blue>…Bouncing Babies!…`); select such a tab by `index`.
- The table loads its 8540 rows in the background. A look-and-feel switch makes it reload. Wait for
  `text=Showing 8540` before you filter, or the filter result is overwritten.
- Password fields read as `***`; plans store `${password}` and need `--var password=...`.
- Highlights (identical password fields), colors and the fractal are visible in screenshots only.
- `JHyperlink` buttons in the JButton demo open a web browser; avoid them.
- Plans must set the state they rely on (check boxes, filters) at the start. A run that stops halfway leaves the
  demo changed.
- Replay counts a step as passed when it answers `pending` with a modal dialog the plan did not expect, such as
  the "SwingSet3 Error" dialog. The failure shows up one or more steps later. Up to SwingPilot 0.3.0 the next menu
  step fails with `MENU_NOT_FOUND: the window has no menu bar`, because the dialog has the focus. Newer versions find the
  menu bar of the main window, run the step and report the open dialog as `blockedBy` with a `warning`. After a failed
  run, check `swing_list_windows` for leftover dialogs and restart SwingSet3 before the next run.

## Plans

`plans/` holds twelve plans, all passing twice in a row on Java 7: `table`, `dialogs`, `more-dialogs`,
`calculator`, `combobox`, `tree`, `list`, `textfields` (needs `--var password=...`), `controls` (slider,
spinner, split pane, tabbed pane), `internal-frames`, `menus` (look and feel, source code view), `windows`.

`testSwingset.bat` runs all of them against a fresh instance: it checks that the replay java is 11+ (dry run),
starts SwingSet3 with actions enabled, waits for the main window, replays every plan, prints passed and failed
plans, stops SwingSet3 and exits with 0 only when all passed. `-Java` (or `JAVA`) is the Java 7 for the
application, `-ReplayJava` (or `SWINGPILOT_JAVA`, else `JAVA_HOME`) the Java 11+ for the replay. A plan takes between 3 and 50 seconds, mostly waiting for demo
switches.
