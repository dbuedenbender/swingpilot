# Record and replay

A recording is a JSON plan of steps that SwingPilot can run again: after a code change, on another machine or in CI.
There are two ways to make one. The agent records its own tool calls, or the application records what a person does
in it.

Recording user input, pausing and discarding are *unreleased*: they need the MCP server and the agent from the current
source. Version 0.3.0 and older record tool calls only.

## Record the agent's calls

```text
swing_record_start name=save-customer
swing_set_text     selector=nameField text=Ada
swing_click        selector=saveButton
swing_assert       selector=status text="Saved Ada"
swing_record_stop  file=plans/save-customer.json
```

Recorded are the tools that change the UI, `swing_wait_for`, passing `swing_assert` calls and passing
`swing_screenshot_diff` calls. Reads and plain screenshots are not. Calls inside `swing_batch` are recorded one by one.

A plan without an assertion only proves that the steps could be carried out. Add `swing_assert` where the result
matters.

| Tool | Parameters |
|---|---|
| `swing_record_start` | `name` (default `recording`), `source` (`agent`, the default, or `user`) |
| `swing_record_stop` | `file`, `name`. Without `file` the plan is returned as text |
| `swing_record_pause`, `swing_record_resume` | |
| `swing_record_discard` | Ends the recording without a plan |

If the file cannot be written, the recording is kept; call `swing_record_stop` again with another path. Files must be
below the working directory of the MCP server unless `SWINGPILOT_DANGEROUS=true` is set.

## Record what a person does

```text
swing_record_start source=user name=save-customer
   ... the person works in the application ...
swing_record_stop  file=plans/save-customer.json
```

The application shows no sign that it is recording, so tell the person before you start. The plan contains ordinary text
as typed and table values, which can be personal data.

The endpoint refuses user recordings in read-only mode (`READ_ONLY`) and with `swingpilot.recorder=false`
(`FORBIDDEN`). An older agent answers that it is too old for `source=user`.

### What is recorded

| Input | Step |
|---|---|
| Buttons, check boxes, radio and toggle buttons | `swing_click`, `swing_set_checked` |
| Text, once per edit instead of key by key | `swing_set_text`, with `commit` if ENTER, TAB or a focus change ended the edit. In an editable combo box only ENTER is kept, as `commit=enter` |
| Combo boxes, lists, trees | `swing_select`, `swing_selection`, `swing_set_expanded` |
| Tables: click, selection, edit, lookup button, sorting | `swing_table` |
| Password cells, and list, combo box or tree items shown as passwords | The same steps, with a variable for typed text and the index for a chosen item |
| Text that an entry of a context menu puts into a field, such as Paste | `swing_set_text` with a warning; the replay does not call the entry |
| Tabs (also with CTRL+PAGE_UP and CTRL+PAGE_DOWN), sliders, spinners | `swing_tab`, `swing_set_value` |
| Menus with their accelerators, context menus | `swing_click_menu`, `swing_context_menu` |
| ENTER, ESCAPE, function keys, shortcuts | `swing_press_key`, unless the effect is recorded in another way (see [Keys](#keys)) |
| Custom components | `swing_click` with coordinates and a warning |
| A new window, or one that is shown again | `swing_wait_for` before the first step in it |

The recorder chooses the selector in this order: name, label, visible text of buttons and labels, tooltip, accessible
name, type. It adds `within` when that is needed to be unique. If it has to fall back to `nth` or a `ref` path, the plan
gets a warning, because such steps break when the layout changes. Rows and entries recorded by index get one too, because
the index can mean another row on replay, and so does a sort that a replay cannot fully restore because the table was
sorted by further columns.

### Keys

A key becomes a step only if its effect is not recorded in another way. The recorder decides this after the application
has handled the key.

| Component | Recorded by its effect | Recorded as a key |
|---|---|---|
| Table | Selection, edits, F2 or DELETE that opens an editor | ENTER; ESCAPE unless it closes an editor; function keys, shortcuts |
| Tree | Selection, expanding, F2 that opens an editor | ENTER, DELETE, function keys, shortcuts |
| List, combo box, slider | Selection, value, opening the drop-down | ENTER; ESCAPE unless it closes the drop-down; function keys, shortcuts |
| Tabbed pane | The selected tab | Keys that the pane does not handle itself |
| Spinner | The value | ENTER if the value stays the same; function keys, shortcuts |
| Text field | The text, with ENTER and TAB as `commit` | ESCAPE, function keys, shortcuts that are no editing keys of Swing |
| Menu bar | The menu entry | – |
| Button, check box | SPACE as a click | ENTER, shortcuts |

A cell editor that was opened and closed without a change is no edit: the double click that opened it is recorded as a
click, or as a row selection if one click opens the editor.

These steps get a warning, because the replay can differ:

- a click or key that opened a cell editor and also reached the application, if the person closed the editor without a
  change. The replay leaves the editor open;
- a key that ended a cell edit through the application, such as F5. The replay can open the editor again;
- a key that made the application change a spinner. A value typed into the spinner before it is not in the plan.

An editor opened by typing a character is not open on replay until the edit is written. A step in between that needs the
open editor behaves differently.

### What is not recorded

- drag and drop, moved columns, split pane dividers;
- scrolling, the mouse wheel and hovering;
- closing a window with its title bar;
- several selected items in a tree (listed under `skipped`);
- text typed into a tree item or into the combo box of a table cell (both listed under `skipped`);
- text that changed without typing, because the application loaded it or someone dropped it there (listed under
  `skipped`). If the person has already typed into the field, such text becomes part of the recorded text;
- an entry of the context menu of a cell, tree or spinner editor (listed under `skipped`). If the entry changed the
  value of a cell, the edit contains the new value instead and gets a warning;
- extending a list selection by dragging, which `skipped` does not mention;
- native file dialogs and AWT components;
- an item chosen in a combo box inside a table cell, if the box shows passwords (listed under `skipped`);
- shortcuts with AltGr or CTRL+ALT, because these keys usually type a character;
- menu entries that the application's own code fires, for example from a toolbar button. The replay of the button fires
  them again;
- assertions: add them to the plan by hand or with the agent.

Steps that the deny list would refuse are left out and listed under `skipped`, as are other actions that the recorder
notices but cannot replay. Read `skipped` and `warnings` before you rely on a plan.

### Pause

What is typed between `swing_record_pause` and `swing_record_resume` stays out of the plan. If it went into a field or a
table cell, a later text edit there is left out too, because the text could contain it, and the field or cell is listed
under `skipped`. A field that was emptied first is recorded again. Row conditions leave out table values that are new
since the pause.

To find new values, the recorder compares each table column at the pause and at the resume:

- A value that is new in a column counts as new in every row that contains it.
- If a table has more than 500 rows, or reading the tables takes longer than 300 ms, all its values count as new. Every
  later text edit of a cell that is not empty is then listed under `skipped`, and row conditions cannot use the values.
- Check boxes and combo boxes in cells are not affected; their edits contain only what was chosen.
- Tree and list entries are not compared. One that changed during the pause can appear in a later step.

### Limits

A recording ends by itself after 60 minutes and keeps its steps. It holds at most 2000 steps, 4,000,000 characters of
arguments and 100,000 characters per text; after that nothing more is recorded, and `droppedSteps` counts the rest.

If the MCP server restarts during a user recording, `swing_record_stop`, `_pause`, `_resume` and `_discard` take over
the recording that the application still has.

## Secrets

A plan stores a variable such as `${password}` where a secret was entered and lists its name under `secrets`. That
applies to:

- text in a `JPasswordField` and, *unreleased*, in password cells of a table, in both kinds of recording. The variable is
  named after the component if its name has only letters, digits, `_`, `.` and `-`; otherwise it is `password`,
  `password2` and so on;
- text that the agent sends with `sensitive=true`;
- in user recordings, also components marked with `swingpilot.sensitive` or with the client property
  `swingpilot.sensitive` set to `true`, everything inside them, and fields whose name, label or column header contains
  password, passwort, kennwort, passwd, passphrase, pwd, secret, token, credential, apikey or the word pin.

```java
apiKeyField.putClientProperty("swingpilot.sensitive", Boolean.TRUE);
```

On a cell renderer or editor, the mark covers the cells of its table column, also where they would appear in a row
condition. The recorder recognises a marked editor of your own class only once it has opened; mark the renderer too if
earlier steps must not show the column.

*Unreleased*, for the agent's calls: characters pressed in a password field with `swing_press_key` become one
`swing_type` step with a variable. When an action answers `pending` and it is unclear which field got the text, the
text becomes a variable too. A character key that still waits for a busy application is left out and listed under
`skipped`, because it may belong to a password.

*Unreleased*, for both kinds of recording: a known secret is also replaced where it appears in other steps, for example
in an assertion or a selector, and in steps from before it was entered. In a user recording this happens inside the
application, so the secret never reaches the MCP server. The step then needs the variable on replay as well.

In a user recording, `skipped` shows `***` in place of a secret, and `secrets` names only variables that a step uses. A
component name that is spelled like a secret stays in the selector, because it comes from the program. If two secrets
overlap in a text, one variable replaces both; the step gets a warning, because the replay cannot restore that text.

| Length of the secret | Replaced in other steps |
|---|---|
| 1 or 2 characters | no |
| 3 characters | as a whole argument, or as the whole value behind `=` |
| 4 or more | where it stands alone, not inside a longer word or number |
| 6 or more, neither only letters nor only digits | everywhere |

What this does not cover:

- a secret in an ordinary field that nobody marked;
- a secret from a call that failed, or that was made while the recording was paused;
- in a user recording, a secret that nobody typed or chose during the recording, for example a password that was already
  in the field, or one that was typed and corrected before the person left the field;
- a secret that the application shows in a changed form, such as in capitals or shortened;
- a short or simple secret inside a longer word;
- text for the open editor of a password cell, if the application runs with an agent of version 0.3.0 or older; send it
  with `sensitive=true`;
- failure screenshots, which show what is on screen.

Read a plan before you commit it to a repository. Plans recorded with 0.3.0 or older can contain passwords in clear
text; the [changelog](../CHANGELOG.md#unreleased) lists the cases.

## Replay

From a shell, without an MCP client:

```bat
java -jar swingpilot.jar --replay plans\save-customer.json --port 8766 --var password=secret
```

| Option | `swing_replay` | Meaning |
|---|---|---|
| `--replay <file>` | `file` | The plan |
| `--port <n>` | `port` | Application to use; default from `SWINGPILOT_URL` |
| `--delay <ms>` | `delayMs` | Pause between steps, default 300, at most 10000 |
| `--continue-on-error` | `stopOnError=false` | Go on after a failed step |
| `--retry <n>` | `retries` | Repeat a failed step, default 0, at most 10 |
| `--screenshot-on-failure` | `screenshotOnFailure` | Write `swingpilot/failure-step-N.png` below the working directory |
| `--report <xml>` | `junitReport` | JUnit XML report, below the working directory |
| `--var key=value` | `variables` | Value for `${key}`; can be repeated |
| `--dry-run` | `dryRun` | Check the plan and its variables only |
| `--list-steps` | `listSteps` | List the steps only |

Values given with `--var` are visible in the process list and the shell history. In CI, pass them from the secret store
and use test accounts.

Exit codes: 0 when all steps passed; 1 when a step failed, the plan file cannot be read, or the plan was rejected, for
example because a variable is missing; 2 for wrong options, invalid JSON, or a report that cannot be written.

Before the first step the replay checks that every `${variable}` has a value and that the plan format is known.
`--dry-run` and `--list-steps` need the variables too.

A step that opens an unexpected modal dialog answers `pending` and counts as passed. The failure then shows up in a
later step, so put an assertion or `swing_wait_for` after steps that can fail this way.

A step that changes the UI is retried only after errors that prove it did not start
([list](error-codes.md#repeating-after-an-error)). Before this rule, which is *unreleased*, a retry could click twice.

The unreleased replay also replaces the values of a plan's secrets by their names in its messages, console output and
JUnit report.

## In CI

Start the application with the agent on a test system, then replay:

```sh
java -javaagent:swingpilot-agent.jar=port=8766,token=auto -jar YourApp.jar &
java -jar swingpilot.jar --replay plans/save-customer.json --port 8766 \
  --var password="$TEST_PASSWORD" --retry 3 --screenshot-on-failure --report build/swingpilot.xml
```

On Linux without a display, run both under `xvfb-run`. The replay does not wait for the application to start. Begin
the plan with a `swing_wait_for` step, which keeps trying until its `timeoutMs` ends, also while the endpoint is not
reachable.

## Plan format

```json
{
  "swingpilot": "0.3.0",
  "planVersion": 1,
  "name": "save-customer",
  "secrets": ["password"],
  "steps": [
    {"tool": "swing_set_text", "args": {"selector": "nameField", "text": "Ada"}},
    {"tool": "swing_set_text", "args": {"selector": "label=Password", "text": "${password}"}},
    {"tool": "swing_click", "args": {"selector": "saveButton"}},
    {"tool": "swing_assert", "args": {"selector": "status", "text": "Saved Ada"}}
  ]
}
```

A plan without `planVersion` counts as version 1; any other version is rejected. The port is not recorded, so a plan
runs against every instance of the application. User recordings add `"source": "user"`; `skipped`, `warnings` and
`droppedSteps` are information for the reader, and the replay ignores them.

Clicks outside 1 to 3 or `settleMs` above 10000 make the unreleased replay reject the plan. Older versions limited such
values silently, so a plan recorded with them may need a correction.

The [demo plans](https://github.com/dbuedenbender/swingpilot/blob/main/examples/plans/README.md) and the [SwingSet3 plans](https://github.com/dbuedenbender/swingpilot/blob/main/examples/third-party/swingset3/README.md) are
complete examples.
