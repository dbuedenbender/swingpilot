# What SwingPilot is good for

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
change, with variables, retries, failure screenshots and a JUnit report for your CI.

**Explore and document screens you did not write.** Ask the agent which fields a screen has, which of them are
required and what happens on save. It finds controls by label, text or tooltip, even in old screens where no
component ever got a name.

**Reproduce a bug exactly.** Describe the bug, let the agent click through the steps until it shows up, and keep
the steps as a plan that proves the fix later.

**Check a change everywhere it matters.** A fix in one table model can break three other dialogs. The agent can
visit them all, compare table contents before and after with `swing_table action=diff`, and compare screenshots
with a baseline.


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
