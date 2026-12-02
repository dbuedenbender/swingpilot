# SwingSet3 with SwingPilot

SwingSet3 is the Swing showcase application that Sun published in 2007 and stopped maintaining. It is a useful
second target besides the SwingPilot demo, because nobody wrote it with SwingPilot in mind: it uses Nimbus,
SwingX components (`JXTable`, `JXTree`, `JXTaskPane`), internal frames, a file chooser and animated transitions.

SwingSet3 is **not part of the SwingPilot distribution**. The build scripts download its sources from the
[sjas/swingset3](https://github.com/sjas/swingset3) mirror of the former java.net repository, at a pinned commit
with a checked SHA-256, and build it locally.

## Licenses

- SwingSet3 sources: BSD-style license, Copyright 2007 Sun Microsystems (header of every source file).
- Bundled libraries in the mirror's `lib/`: SwingX and the Swing Application Framework (LGPL), Timing Framework
  and Animated Transitions (BSD), `swing-worker.jar`, and `jnlp.jar` (the Java Web Start API from Sun).

Check these terms yourself before you pass the built jar on to others. The scripts only build it for local use.

## Build

Needs a JDK 11 to 19 (the same as the SwingPilot build), because the jar is compiled with `--release 7`.

```bat
examples\third-party\swingset3\buildSwingset.bat C:\path\to\jdk-11
```

```sh
JAVA_HOME=/path/to/jdk-11 examples/third-party/swingset3/buildSwingset.sh
```

Without the argument the build uses `JAVA_HOME`. The result is `build/swingset3.jar` with its libraries in
`build/lib/`, and `build/buildSwingset.log` records the last run.

On Windows the PowerShell scripts `buildSwingset.ps1`, `startSwingset.ps1` and `testSwingset.ps1` do the work.
Each has a `.bat` file of the same name that starts it with `-ExecutionPolicy Bypass` and
passes the arguments on, so the scripts also run where the execution policy is `AllSigned` and *Run with
PowerShell* refuses unsigned scripts. Double-click the `.bat` files: the window stays open after the build, after
the test summary, and for `startSwingset.bat` when SwingSet3 fails. Explorer passes on the environment it started
with, so the scripts read missing variables such as `JAVA_HOME` from the registry. They are tested with Windows
PowerShell 5.1.

The scripts patch one line in `Demo.java`: the mirror builds the URLs of the demo sources as
`"file://" + user.dir + "/src/..."`, which fails on Windows and later makes every look-and-feel switch throw a
`NullPointerException`. The patched version loads the sources from the classpath, and the jar contains them.

## Run with the agent

Any Java 7 or newer runtime works. On Windows `startSwingset.bat` starts it read-only on port 8767:

```bat
examples\third-party\swingset3\startSwingset.bat -Java C:\path\to\jdk1.7\bin\java.exe -Agent C:\SwingPilot\swingpilot-agent.jar
```

Without `-Agent` it uses `swingpilot-agent\target\swingpilot-agent.jar` of a source build. `-Port` and
`-ReadOnly false` change port and mode. Each parameter can also come from an environment variable: `JAVA`,
`SWINGPILOT_AGENT`, `SWINGPILOT_PORT`, `SWINGPILOT_READONLY`. Elsewhere, the same call by hand:

```sh
java -javaagent:swingpilot-agent.jar=port=8767,token=auto -Dswingpilot.readonly=true -jar examples/third-party/swingset3/build/swingset3.jar
```

Port 8767 keeps it apart from the demo on 8766; pass `port=8767` to the swingpilot tools. Then ask the agent,
for example: *"Call swing_health on port 8767, list the demos in the SwingSet3 navigation and open the
JTable demo."*

## Plans

The plans need actions, so start with `-ReadOnly false`. They leave the demo as they found it and can
run in any order.

| Plan | What it does |
|---|---|
| `plans/swingset3-table.json` | Opens the JTable demo, filters the Oscar table for "Casablanca" (8 rows), shows only winners (3 rows) and resets both filters |
| `plans/swingset3-dialogs.json` | Opens the JOptionPane demo, answers the confirmation dialog with its default button and closes the message dialog that SwingSet3 opens afterwards |
| `plans/swingset3-more-dialogs.json` | Input dialog with text, component dialog, color chooser |
| `plans/swingset3-calculator.json` | GridBagLayout calculator: 7 * 6 = 42, sqrt 16 = 4 |
| `plans/swingset3-combobox.json` | Preset combo box sets the three part combo boxes |
| `plans/swingset3-tree.json` | Expands, selects and collapses tree paths |
| `plans/swingset3-list.json` | Check boxes change the number of list entries |
| `plans/swingset3-textfields.json` | Date field and day of the week, password fields (`--var password=...`) |
| `plans/swingset3-controls.json` | Slider, spinner, split pane orientation and divider, tab placement and tabs |
| `plans/swingset3-internal-frames.json` | Creates an internal frame with its own title and closes it |
| `plans/swingset3-menus.json` | Turns the source code view off, switches the look and feel to Metal and back to Nimbus, turns the source code view on again |
| `plans/swingset3-windows.json` | Opens the non-modal JDialog and JFrame demo windows |

`SKILL.md` collects the selectors per demo and the pitfalls for agents.

```bat
java -jar swingpilot.jar --replay examples\third-party\swingset3\plans\swingset3-table.json --port 8767
```

`testSwingset.bat` starts a fresh SwingSet3 with actions enabled, replays all plans, stops it again and exits
with 0 only when every plan passed. `-Java` (or `JAVA`) selects the runtime for SwingSet3 (Java 7 or newer),
`-ReplayJava` (or `SWINGPILOT_JAVA`, else `JAVA_HOME`) the Java 11+ runtime for the replay:

```bat
examples\third-party\swingset3\testSwingset.bat -Java C:\path\to\jdk1.7\bin\java.exe -ReplayJava C:\path\to\jdk-11\bin\java.exe
```

## What SwingSet3 shows about SwingPilot

- Switching to another demo keeps the event dispatch thread busy for up to about 20 seconds on Java 7 (class
  loading and the transition animation). The click answers `pending` with `pendingReason=listener`, and the plans
  wait up to 60 seconds for the demo's first component.
- The search field of the JTable demo has a label above it that is not linked with `setLabelFor`, so
  `label=Search Titles and Recipients` finds nothing. The plan uses `JTextField` within `TableDemo` instead.
- The demo buttons in the navigation end with a space (`"JTable "`), so `text=JTable` does not match them. The
  plans select them by tooltip.
- The message dialog that follows the confirmation dialog is reported in the answer to `swing_window
  action=accept` because the step sets `settleMs`.
