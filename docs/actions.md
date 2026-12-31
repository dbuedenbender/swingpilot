# Actions, dialogs and tables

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

## When an action does not simply answer done

| Answer | Was it executed? | What to do |
|---|---|---|
| `EDT_TIMEOUT` with `details.executed=false` | No. The action was still waiting for the event dispatch thread and has been cancelled. | Repeat it when the application responds again. |
| `status: pending` with `dialogs` | It is running and waits for a modal dialog. | Read the dialog and answer it. Do not repeat the action. |
| `status: pending` without `dialogs` | It is running in a slow listener. | Ask `swing_action_status` with the `actionId` until it is finished. Do not repeat the action. |
| Result unknown (the client gave up or the connection broke) | Possibly. | Read the affected fields, tables and windows first. Repeat only what did not happen. |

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
