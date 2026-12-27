# HTTP API

The agent endpoint listens on `127.0.0.1` only. Every request needs the `Host` header of this endpoint and no
`Origin`, and every request needs `X-SwingPilot-Token`. Only with `token=none` the token check is off; POSTs
then need the header `X-SwingPilot-Client` with any value.

This page describes the current source. What 0.3.0 does not have yet is marked *unreleased*.

## Reads (GET)

| Path | Query | Result |
|---|---|---|
| `/health` | – | Status, version, Java, look and feel, windows, notes, uptime, request count, the `readonly`, `dangerous`, `token` and `audit` switches and `lastError` after an error. *Unreleased:* `actionTimeoutMs`, `recording` (state of a user recording) and `dialogs` while a modal dialog is open |
| `/windows` | – | Showing windows with index, uid, type, title, owner, bounds. *Unreleased:* `defaultButton`, `modality` and `blockedBy` (index of the dialog in front) |
| `/tree` | `window`, `selector`, `within`, `nth`, `full`, `maxDepth`, `limit` | Component tree; `truncated` when the node budget is reached |
| `/view` | `window`, `maxDepth`, `limit` | Compact flat component list |
| `/node` | `selector`, `within`, `nth` | Full state of one component |
| `/matches` | `selector`, `within`, `limit` | All selector matches |
| `/operations` | – | `{"read":[...],"write":[...]}` from the operation registry |
| `/record/status` | – | *Unreleased.* State of the [user recording](#recording-user-input) |
| `/screenshot` | `window`, `selector`, `within`, `nth`, `x`, `y`, `width`, `height`, `mode` | PNG |

`/exec` with a READ operation also accepts GET; this is what read-only mode uses.

## Actions

Direct endpoints are aliases of `/exec`. They exist for clients that do not want to build an operation `op`:

`/click`, `/hover`, `/setText`, `/type`, `/key`, `/select`, `/value`, `/expand`, `/check`, `/scroll` (*unreleased*),
`/menu`, `/robotClick`, `/robotDrag`. Everything else goes through `/exec`:

```
/exec?op=click&selector=...
/exec?op=tableRows&selector=ordersTable&where=Code%3DSP01&cells=true
/exec?op=tableClick&selector=ordersTable&row=Code%3DSP01&column=Recipe&clicks=2
/exec?op=tableLookup&selector=ordersTable&row=3&column=Recipe
/exec?op=window&action=accept
```

Table operations take `row` as an index or as `Column=Value[;Column=Value]`, matched against the rendered text
of the loaded rows. `tableRows` accepts `where` (answer: `matches`, the matching row indices) and `cells=true`
(answer: `cells`, each row as a list of cell texts); `where` and `complete` are explained under
[Tables](tools.md#tables). `setText` and `type` take `commit=true|false|enter|tab|focus`;
`setText` also takes `typed=true`.

Every write operation accepts `settleMs` (0 to 10000, default 0): after a `done`, the endpoint waits that long and
adds modal dialogs that opened in the meantime as `dialogs`. Dialog entries carry `defaultButton`, the button
that ENTER and `window action=accept` press.

`GET /operations` lists every operation and its kind. A write operation requires POST; a read operation works
with GET and in read-only mode.

| Kind | Operations |
|---|---|
| Read | `idle`, `tableCell`, `tableRows` |
| Write, components | `click`, `hover`, `focus`, `setText`, `type`, `textAction`\*, `pressKey`, `hotkey`, `select`, `value`, `step`\*, `check`, `expand`, `popup`\*, `selectRows`, `selectAll`\*, `clearSelection`, `tree`, `tab` |
| Write, tables | `tableClick`, `tableLookup`, `tableSelect`, `tableEdit`, `tableSort`, `tableScroll` |
| Write, scroll and drag | `scroll`\*, `scrollTo`\*, `wheel`\*, `drag`\*, `robotClick`, `robotDrag` |
| Write, menus and windows | `menu`, `contextMenu`, `contextMenuItem`, `window` |

\* *unreleased*. The parameters are those of the [MCP tools](tools.md): `swing_table action=edit` is `tableEdit`,
`swing_text` is `textAction`, `swing_set_checked` is `check`, `swing_set_value` is `value`.

*Unreleased:* on a table, `select`, `selectRows`, `selectAll`, `clearSelection` and `tableSelect` end an open cell edit
first. If the editor does not accept its value, they answer 409 `ACTION_FAILED`; the edit stays open and the selection is
unchanged. See [Tables](tools.md#tables).

### Answers

An action answers with `status`:

| Status | Meaning |
|---|---|
| `done` | The action ran. It says nothing about the result in the application |
| `pending` | The action started and has not returned within `actionTimeoutMs`. `pendingReason` is `modal-dialog` or `listener`, `dialogs` lists the open dialogs |

*Unreleased* fields: `node` in a `pending` answer names the component (`type`, `ref`, `uid`, `name`), with
`redacted: true` for a password field. `pressKey` and `hotkey` always have `key` and `redacted` in a `pending` answer:
`false` means that the target was checked and is no password field, and `true` without `target` means that the key has not
started, so the target is not known yet. `setText`, `type`, `value` and `textAction` mark and mask text for a password
cell or for a combo box that shows passwords in the same way.

`blockedBy` and `warning` say that the target is behind a modal dialog.

## Recording user input

*Unreleased.* `swing_record_start source=user` uses these routes. The limits and what is recorded are described in
[Record and replay](record-replay.md#record-what-a-person-does).

| Request | Parameters | Result |
|---|---|---|
| `POST /record/start` | `name` (at most 200 characters, default `recording`) | Status with `recordingId` |
| `POST /record/pause`, `/record/resume` | `recordingId` | Status |
| `POST /record/stop` | `recordingId` | Status with `steps`; can be repeated |
| `POST /record/discard` | `recordingId` | `status: discarded` and `discardedSteps` |
| `GET /record/status` | – | `status` (`idle`, `recording`, `paused`, `stopped`), `recordingId`, `name`, `startedAt`, `stepCount`, `droppedSteps`, `secrets`, `skipped`, `warnings`, `captureMaxMs` |

Known secrets are replaced before an answer leaves the application: by variables in `steps`, by `***` in `skipped` and
`warnings`. A status answer from before a secret was typed can still show the text in `skipped` or `warnings`; the
answer to `stop` does not.

There is one recording at a time. A request that does not fit its state answers `CONFLICT`. In read-only mode the POST
routes answer `READ_ONLY`, with `swingpilot.recorder=false` they answer `FORBIDDEN`. They are not available through
`/exec`.

## Selectors

See the [README](../README.md#selectors). `ref=` is positional; `uid=` is stable for the lifetime of the
component and survives popups/dialogs. A stale `uid` returns `STALE_UID` with details.

## Errors

Errors are JSON:

```json
{"error":"...","code":"NODE_AMBIGUOUS","details":{
  "selector":"JButton","matches":2,
  "candidates":[{"type":"JButton","name":"saveButton","text":"Save","ref":"...","uid":"c12"}]
}}
```

Codes are stable. [Error codes](error-codes.md) lists all of them with their HTTP status.

## Limits

- Request body: 1 MiB.
- HTTP threads: 8, queue 64.
- Selector matches: at most 200 per request.
- Tree: `maxDepth` 200, `limit` 20000, default 2000.
- `/view`: `limit` 500, default 200.
- `tableRows`: `limit` 5000, default 1000. A search with `where` stops after 20 seconds.
- `row=Column=Value` in an action: the search for the row stops after 20 seconds with `TABLE_TOO_SLOW`. A client should
  wait longer than that plus `actionTimeoutMs`; the MCP server waits 95 seconds for such calls and 75 for other actions,
  and longer with `settleMs`.
- `settleMs`: 10000. `clicks`: 1 to 3. The unreleased source rejects larger values; 0.3.0 limits them silently.
