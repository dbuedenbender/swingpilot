# Tools

The MCP server has 48 tools. They are described here as in the current source; the ones marked *new* are not in
0.3.0 or older, and the launchers download version 0.2.0. `tools/list` of the running server is always right for the
version you use.

## Profiles

`SWINGPILOT_TOOLS` decides which tools the client sees:

| Profile | Tools in the list | Contents |
|---|---|---|
| `core` | 16 | Read, find, click, type, select, check, screenshots, batch |
| `standard` (default) | 42 | Also tables, trees, menus, windows, scrolling, record and replay |
| `all` | 47 | Also wheel, drag, step and the tools that move the real mouse |

`SWINGPILOT_EXEC=true` adds `swing_exec` to each profile. A hidden tool cannot be called by name either. A replayed
plan may use tools outside the profile. Profiles keep the list short; they are not a security boundary.

## Common parameters

| Parameter | Tools | Meaning |
|---|---|---|
| `port` | all | Another application on `127.0.0.1` |
| `selector`, `within`, `nth` | all that work on a component | See [Selectors](../README.md#selectors) |
| `requireVisible`, `requireEnabled` | actions on a component | Fail with `NODE_HIDDEN` or `NODE_DISABLED` instead of acting anyway |
| `settleMs` | actions, except the robot tools | Wait this long afterwards (0 to 10000 ms, default 0) and report modal dialogs that opened late |
| `window` | tools that work on a window | Index from `swing_list_windows` or `title:<text>`; default is the focused window, or the open modal dialog |

Booleans can be sent as text (`"true"`). Any other text is an `INVALID_VALUE` error.

## Read and check

| Tool | Profile | Parameters |
|---|---|---|
| `swing_health` | core | Call it first: version, windows, security settings, operator notes |
| `swing_list_windows` | core | |
| `swing_get_view` | core | `window`, `maxDepth` (50), `limit` (200, at most 500). Compact list of what is on screen |
| `swing_get_tree` | standard | `window` or a selector, `full` (also Swing internals), `maxDepth` (50, at most 200), `limit` (2000, at most 20000) |
| `swing_get_node` | core | Full state of one component, with up to 100 rows or items |
| `swing_find` | core | `limit` (20, at most 200). All matches with `ref` and `uid` |
| `swing_assert` | core | One or more [state checks](#state-checks) |
| `swing_wait_for` | core | The same checks, `timeoutMs` (5000, at most 120000) |
| `swing_wait_for_window` | standard | `title` (part of it, any case), `timeoutMs` as above. Also waits while the application is still starting |
| `swing_idle` | standard | Waits until the event thread has handled the queued events |
| `swing_screenshot` | core | `window` or a selector, `x`, `y`, `width`, `height`, `mode` (`paint` or `robot`) |
| `swing_screenshot_diff` | standard | `baseline` (created if missing), `tolerance` (0.01), `update`, `saveDiff` |

### State checks

`exists`, `count`, `text`, `value`, `visible`, `enabled`, `checked` (or `selected`), `selectedIndex`, `selectedIndices`,
`rowCount`, `focused`, `progress`, `tooltip`, `accessibleName`. `exists=false` passes when nothing matches.

## Act on components

| Tool | Profile | Parameters |
|---|---|---|
| `swing_click` | core | `clicks` (1 to 3), `button` (`PRIMARY`, `SECONDARY`, `MIDDLE`), `mode` (`fire` or `mouse`), `modifiers`, `x`, `y` |
| `swing_set_text` | core | `text`, `commit` (`enter`, `tab`, `focus`), `typed`, `sensitive` |
| `swing_type` | core | `text` (at most 10000 characters), `commit`, `sensitive` |
| `swing_text` *new* | standard | `action`: `clear`, `append`, `replace`, `selectAll`, `selectRange`, `caret`, `copy`, `cut`, `paste`; `value`, `start`, `end`, `sensitive` |
| `swing_press_key` | core | `key`, `modifiers`; the selector is optional, otherwise the focus owner gets the key |
| `swing_hotkey` | standard | `keys`, for example `CTRL+S` |
| `swing_select` | core | `value` (text as shown) or `index` |
| `swing_selection` | standard | `action`: `rows` with `indices`, `all` (*new*), `clear` |
| `swing_set_value` | core | `value`; dates as `2026-11-27`, colors as `#rrggbb` (*new*) |
| `swing_step` *new* | all | `amount` (-1000 to 1000, default 1) |
| `swing_set_checked` | core | `checked` |
| `swing_set_expanded` | standard | `value` or `index`, `expanded` (default `true`) |
| `swing_tree` | standard | `action`: `expand`, `collapse`, `expandAll`, `collapseAll`, `select`; `value` or `index` |
| `swing_tab` | standard | `tab` (exact title) or `index` |
| `swing_popup` *new* | standard | `action`: `open` (default) or `close`, for a combo box or menu; the answer lists the items |
| `swing_focus`, `swing_hover` | standard | |

`swing_set_text` replaces the text and `swing_type` appends key by key. If the application stores a field only on ENTER
or when the focus leaves it, use `commit`. `commit=tab` needs a focused window; `enter` and `focus` do not.

## Menus and windows

| Tool | Profile | Parameters |
|---|---|---|
| `swing_click_menu` | standard | `path` (`File > Export > PDF`) or `menu` and `item`, `window` |
| `swing_context_menu` | standard | A selector, an `item`, or both. Without `item` the menu stays open and its entries are listed. *New:* `item` alone fires an entry of the menu that is already open |
| `swing_window` | standard | `action`: `focus`, `accept`, `dismiss`, `iconify`, `restore`, `maximize`, `unmaximize`, `move`, `resize`, `close`; `window`, `x`, `y`, `width`, `height`, `force` |

`accept` presses the default button and `dismiss` sends ESCAPE. If a dialog has neither, they press the one button with
a usual text such as OK or Cancel (*new*). `close` needs `swingpilot.dangerous=true` in the application and
`SWINGPILOT_DANGEROUS=true` in the MCP server; `force=true` (*new*) then closes without asking the application, and
unsaved changes are lost.

## Scroll and drag

| Tool | Profile | Parameters |
|---|---|---|
| `swing_scroll` *new* | standard | `amount` in wheel notches (-1000 to 1000, default 1), `orientation` |
| `swing_scroll_to` *new* | standard | `index` or `row`, `value`, `target` (with `targetWithin`, `targetNth`), `vvalue` or `hvalue` (0 to 1); with none of them the component itself is brought into view |
| `swing_wheel` *new* | all | `amount` (-100 to 100, positive turns down), `modifiers`. Real wheel events, for example for CTRL+wheel zoom |
| `swing_drag` *new* | all | `target` (with `targetWithin`, `targetNth`) or `dx`/`dy`, `x`, `y`, `steps` (1 to 200, default 10), `modifiers` |
| `swing_robot_click` | all | `window`, `x`, `y` |
| `swing_robot_drag` | all | `window`, `x1`, `y1`, `x2`, `y2` |

`swing_drag` sends synthetic mouse events and leaves the real mouse alone. It cannot drag data between components:
Swing's drag and drop follows the real mouse, so components that use it are refused with `UNSUPPORTED_ACTION`, and
`swing_robot_drag` is the way.

## Tables

`swing_table` (standard) takes the selector of a `JTable` and an `action`:

| Action | Parameters | Result |
|---|---|---|
| `cell` | `row`, `column` | Text and value of a cell |
| `rows` | `from`, `to`, `limit` (1000, at most 5000), `where`, `cells`, `raw`, `snapshot`, `settleMs` | Rows, also of tables that load while scrolling |
| `diff` | `snapshot`, `key` | `added`, `removed` and `changed` rows since the snapshot |
| `edit` | `row`, `column`, `value`, `sensitive` | Edits through the cell editor |
| `click` | `row`, `column`, `clicks`, `button`, `modifiers` | Clicks into a cell and names an open editor |
| `lookup` | `row`, `column`, `buttonIndex` | Opens the dialog behind the button of a cell editor |
| `select` | `row` or `rows`, `column` | Selects rows or a cell |
| `sort` | `column`, `order` (`ASCENDING`, `DESCENDING`, `UNSORTED`) | Sorts by a column. *New:* the columns sorted before stay behind it as secondary keys; `UNSORTED` clears all |
| `scroll` | `row` | Scrolls to a row |

`row` is an index or a condition such as `Code=SP01` or `Code=SP01;State=new`. In `rows`, `settleMs` is the wait after
each scroll step (default 300, at most 5000), so that the application can load the next rows.

*New since 0.3.0:*

- `where` searches the whole table for up to 20 seconds, not only the returned rows. A row is proven to be absent when
  `matches` is empty, `matchesComplete` is `true` and there is no `emptyRows`. After a search that ran out of time,
  `searchedRows` names the part that was searched; continue with `from=<first unsearched row>`.
- `raw=true` returns and compares model values instead of the shown text. Without it, `where` and `cell` fall back to
  the model value when no row shows the text, and say so with `matchedBy=value`. Actions that change something do not
  fall back.
- An action may search up to 20 seconds for the row that `row=Code=SP01` names, then it fails with `TABLE_TOO_SLOW` and
  has changed nothing. In very large or slow tables use the index.
- A snapshot covers up to 5000 rows. `diff` reads the same range as its snapshot and warns when that was not the whole
  table. Snapshots are kept in the MCP server and are gone when it ends.
- `edit`, `click` and `lookup` end a cell edit that is still open. If that moves the rows, they follow the named row. If the
  row of an index was removed, filtered out or changed, they fail with `ACTION_FAILED`; a row given by content that no
  longer matches fails with `ROW_NOT_FOUND`. The open edit has been ended by then, so read the table again before you
  repeat the call.
- Selecting does the same: `action=select`, `swing_select` and `swing_selection` on a table end an open edit and select
  the rows you named, even if they move. If the editor does not accept its value, they fail with `ACTION_FAILED`, the edit
  stays open and the selection is unchanged. Correct the value or press ESCAPE in the editor. `action=scroll` leaves the
  edit open.
- If the application reloads the whole table when the edit ends, the index of the edited row stays valid as long as
  the row is recognisable. If other columns such as a total changed too, that means: the number of rows is the same, none
  were inserted or deleted, the cell holds the value entered, and no other row could look like this now. The index is also
  refused if reading all rows takes more than 200 ms, or if the application reformats the value. Row text such as
  `row=Code=SP01` avoids this.
- Cells drawn or edited with a password field read as `***`, and their columns are listed in `redactedColumns`.

## Several calls

| Tool | Profile | Parameters |
|---|---|---|
| `swing_batch` | core | `calls`: list of `{tool, args}`. Continues after a failed call; the summary has no answers of calls that passed |
| `swing_retry` | standard | `tool`, `args`, `attempts` (3, at most 20), `delayMs` (300, at most 10000), `force` |
| `swing_exec` | core, needs `SWINGPILOT_EXEC=true` | `op`, `args`. Any operation of the [HTTP API](http-api.md) |

`swing_retry` repeats an action only after an error that proves it did not start; `force=true` repeats it after every
error. The codes are listed under [Repeating after an error](error-codes.md#repeating-after-an-error).

## Record and replay

`swing_record_start`, `swing_record_stop`, `swing_record_pause` *new*, `swing_record_resume` *new*,
`swing_record_discard` *new* and `swing_replay` are all in the `standard` profile. Their parameters are in
[Record and replay](record-replay.md).
