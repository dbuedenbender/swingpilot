# Error codes

Every error of the endpoint is JSON with a message, a stable `code` and often `details`:

```json
{"error":"...","code":"NODE_AMBIGUOUS","details":{
  "selector":"JButton","matches":2,
  "candidates":[{"type":"JButton","name":"saveButton","text":"Save","ref":"...","uid":"c12"}]
}}
```

The MCP tools return the same as text: `CODE: message`, followed by `details: {...}` when there are details. Decide by
the code; messages may change between versions.

This page describes the current source. `TABLE_TOO_SLOW`, `NOT_SCROLLABLE` and the `similar` list are *unreleased*:
0.3.0 and older do not send them.

## Selectors and lookups

| Code | HTTP | Meaning | What to do |
|---|---|---|---|
| `INVALID_SELECTOR` | 400 | The selector is empty or malformed | See [Selectors](../README.md#selectors) |
| `NODE_NOT_FOUND` | 404 | No component matches | Look at `details.similar`, or call `swing_get_view` |
| `NODE_AMBIGUOUS` | 409 | Several components match in strict mode, or several rows match a row condition | Use the `uid` of a candidate, `nth=` or `within=`; for rows add a condition |
| `STALE_UID` | 404 | The component behind a `uid` is gone or its window is closed | Find the component again |
| `WINDOW_NOT_FOUND` | 404 | No window has this index or title | `swing_list_windows` |
| `ITEM_NOT_FOUND` | 404 | The combo box or list has no such item | `swing_get_node` lists the items |
| `ROW_NOT_FOUND` | 404 | The row index does not exist, or no loaded row matches | `swing_table action=rows where=...` searches the whole table |
| `TAB_NOT_FOUND` | 404 | No tab has this title or index | The message lists the tabs |
| `MENU_NOT_FOUND` | 404 | No menu bar, menu, context menu or entry | Check the path with `swing_get_node` on the menu bar |
| `TREE_ITEM_NOT_FOUND` | 404 | The tree has no such item | Use the path `Root > Child` |

## Values and actions

| Code | HTTP | Meaning | What to do |
|---|---|---|---|
| `BAD_REQUEST` | 400 | A required parameter is missing, or parameters contradict each other | Read the message |
| `INVALID_NUMBER` | 400 | A parameter is not a number | The message names it |
| `INVALID_VALUE` | 400 | A value is not allowed: wrong word, out of range, or a boolean that is neither `true` nor `false` | Read the message; the MCP server sends this code too |
| `INVALID_KEY` | 400 | Unknown key or modifier | Names as in `KeyEvent` without `VK_`, for example `ENTER` |
| `INVALID_OPERATION` | 400 | `/exec` got no or an unknown `op` | `GET /operations` |
| `UNSUPPORTED_NODE` | 400 | The operation does not work on this type of component | Choose another tool or a child component |
| `UNSUPPORTED_ACTION` | 400, 409 | The component does not support the action, for example text in a field that is not editable | |
| `NODE_DISABLED` | 409 | The component, menu entry or tab is disabled | Fill in what enables it, then repeat |
| `NODE_HIDDEN` | 409 | The component is not on screen | Open its tab or window first |
| `NOT_SCROLLABLE` | 409 | There is no scroll pane, or nothing to scroll in this direction | |
| `TABLE_TOO_SLOW` | 422 | Finding the row by its text took more than 20 seconds, or checking a large selection for passwords before a copy took more than 1.5 seconds; nothing was changed | Use the row index, or filter the table in the application; for a copy select fewer rows |
| `WINDOW_ACTION_FAILED` | 409 | `accept` found no clear button, or the window cannot be iconified or maximized | Click one of the buttons in `details.buttons` |
| `ACTION_FAILED` | 409, 500 | 409: the application refused the change, there is no screen for the robot, ending an open cell edit moved, changed or removed the row, or the open cell editor does not accept its value, so nothing was selected. 500: a listener threw an exception | The action may have had an effect; read the UI before repeating |

## Security

| Code | HTTP | Meaning |
|---|---|---|
| `UNAUTHORIZED` | 401 | The token is missing or wrong |
| `FORBIDDEN` | 403 | With `token=none`: a POST without `X-SwingPilot-Client`. Also: the recording of user input is switched off |
| `HOST_REJECTED` | 403 | The `Host` header does not name this endpoint |
| `ORIGIN_REJECTED` | 403 | The request has an `Origin` header, so it comes from a web page |
| `READ_ONLY` | 403 | The endpoint runs with `swingpilot.readonly` |
| `DANGEROUS_DISABLED` | 403 | The operation needs `swingpilot.dangerous=true` |
| `NODE_DENIED` | 403 | The component is on the deny list, or a copy key would put a password into the clipboard (password field, or a selection with a password cell or entry) |

These are decisions of the operator. An agent should report them and not look for another way.

## Transport and runtime

| Code | HTTP | Meaning |
|---|---|---|
| `UNKNOWN_ENDPOINT` | 404 | Unknown path |
| `METHOD_NOT_ALLOWED` | 405 | A write operation called with GET, or another wrong method |
| `BODY_TOO_LARGE` | 413 | The body is larger than 1 MiB |
| `CONFLICT` | 409 | The recording is in another state; `details` has `status` and `name` |
| `EDT_TIMEOUT` | 504 | The event dispatch thread was busy for more than 10 seconds |
| `TOOLKIT_NOT_RUNNING` | 503 | The endpoint is stopping |
| `INTERRUPTED` | 500 | The request was interrupted while it waited |
| `INTERNAL_ERROR` | 500 | Unexpected error |

`EDT_TIMEOUT` is common right after an application has started. `swing_wait_for_window` keeps waiting during that time,
so call it first.

## Answers that are not errors

- `status: pending` means the action has started and its listener has not returned, usually because a modal dialog is
  open. See [Actions and modal dialogs](../README.md#actions-and-modal-dialogs).
- `warning` in a `done` answer names something to check, for example several matches or a dialog in front of the
  target (`blockedBy`). A warning that starts with `NO_CHILDREN` means that the tree item has nothing to expand.

`UNSUPPORTED_OPERATION` and `NODE_OFFSCREEN` are reserved; nothing sends them at present.

## Errors of the MCP server

- `Cannot reach the app at ...`: the application does not run with the endpoint, or the port is another one.
- JSON-RPC error `-32602`: an argument is missing, or the tool name is unknown.
- `<tool> is not enabled`: the tool is outside the [profile](tools.md#profiles).

## Repeating after an error

`swing_retry` and the `retries` of `swing_replay` repeat a call that changes the UI only after errors that prove it did
not start: `NODE_NOT_FOUND`, `NODE_AMBIGUOUS`, `STALE_UID`, `WINDOW_NOT_FOUND`, `ITEM_NOT_FOUND`, `ROW_NOT_FOUND`,
`TAB_NOT_FOUND`, `MENU_NOT_FOUND`, `TREE_ITEM_NOT_FOUND`, `NODE_DISABLED`, `NODE_HIDDEN`, and an application that is not
reachable. A few combinations are excluded because the first part of the action has already run, for example
`NODE_DISABLED` from `swing_context_menu` with `item`. Reads are repeated after every error.
