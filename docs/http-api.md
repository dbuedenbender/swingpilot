# HTTP API

The agent endpoint listens on `127.0.0.1` only. Every request needs the `Host` header of this endpoint and no
`Origin`, and every request needs `X-SwingPilot-Token`. Only with `token=none` the token check is off; POSTs
then need `X-SwingPilot-Client: swingpilot-mcp`.

## Reads (GET)

| Path | Query | Result |
|---|---|---|
| `/health` | – | Status, version, Java, look and feel, windows, notes, uptime, request count and the `readonly`, `dangerous`, `strictSelectors`, `token` and `audit` switches, and the effective `actionTimeoutMs` |
| `/windows` | – | Showing windows with index, uid, type, title, owner, bounds |
| `/tree` | `window`, `selector`, `within`, `nth`, `full`, `maxDepth`, `limit` | Component tree; `truncated` when the node budget is reached |
| `/view` | `window`, `maxDepth`, `limit` | Compact flat component list |
| `/node` | `selector`, `within`, `nth` | Full state of one component |
| `/matches` | `selector`, `within`, `limit` | All selector matches |
| `/operations` | – | `{"read":[...],"write":[...]}` from the operation registry |
| `/screenshot` | `window`, `selector`, `within`, `nth`, `x`, `y`, `width`, `height`, `mode` | PNG |

`/exec` with a READ operation also accepts GET; this is what read-only mode uses.

## Actions

Direct endpoints are aliases of `/exec`. They exist for clients that do not want to build an operation `op`:

`/click`, `/hover`, `/setText`, `/type`, `/key`, `/select`, `/value`, `/expand`, `/check`, `/menu`,
`/robotClick`, `/robotDrag`, plus the extended operations:

```
/exec?op=click&selector=...
/exec?op=tableRows&selector=ordersTable&where=Code%3DSP01&cells=true
/exec?op=tableClick&selector=ordersTable&row=Code%3DSP01&column=Recipe&clicks=2
/exec?op=tableLookup&selector=ordersTable&row=3&column=Recipe
/exec?op=window&action=accept
```

Table operations take `row` as an index or as `Column=Value[;Column=Value]`, matched against the rendered text
of the loaded rows. `tableRows` accepts `where` (answer: `matches`, the matching row indices) and `cells=true`
(answer: `cells`, each row as a list of cell texts). `setText` and `type` take `commit=true|false|enter|tab|focus`;
`setText` also takes `typed=true`.

Every write operation accepts `settleMs` (0 to 10000, default 0): after a `done`, the endpoint waits up to that long
for a modal dialog, adds it as `dialogs` and answers as soon as one is open. Dialog entries carry `defaultButton`, the button
that ENTER and `window action=accept` press.

An action that is still running after `swingpilot.actionTimeoutMs` answers `status: pending` with an `actionId`.
`GET /exec?op=actionStatus&id=<actionId>` returns its `state` (`RUNNING`, `DONE` or `FAILED`) and, when finished, a
short `result` or `error`. It works while the event dispatch thread is blocked. The last 100 pending actions are
kept; an unknown id answers `ACTION_NOT_FOUND`.

`GET /operations` lists every operation and its kind. A write operation requires POST; a read operation works
with GET and in read-only mode.

## Selectors

See [Selectors](selectors.md). `ref=` is positional; `uid=` is stable for the lifetime of the
component and survives popups/dialogs. A stale `uid` returns `STALE_UID` with details.

## Errors

Errors are JSON:

```json
{"error":"...","code":"NODE_AMBIGUOUS","details":{
  "selector":"JButton","matches":2,
  "candidates":[{"type":"JButton","name":"saveButton","text":"Save","ref":"...","uid":"c12"}]
}}
```

When the event dispatch thread is busy with something else, an action or query that has not started within its
timeout is cancelled and answers 504 `EDT_TIMEOUT` with `"details":{"executed":false}`. It does not run later, so
repeating it is safe. Without `executed: false`, assume that an action may have run.

Codes are stable; see `Codes.java`. Common ones: `BAD_REQUEST`, `INVALID_SELECTOR`, `NODE_NOT_FOUND`,
`NODE_AMBIGUOUS`, `STALE_UID`, `NODE_DENIED`, `NODE_COVERED`, `NODE_OFFSCREEN`, `READ_ONLY`,
`DANGEROUS_DISABLED`, `UNAUTHORIZED`, `EDT_TIMEOUT`, `ACTION_NOT_FOUND`, `HOST_REJECTED`, `ORIGIN_REJECTED`,
`BODY_TOO_LARGE`, `UNKNOWN_ENDPOINT`, `INTERNAL_ERROR`.

## Limits

- Request body: 1 MiB.
- HTTP threads: 8, queue 64.
- Selector matches: at most 200 per request.
- Tree: `maxDepth` 200, `limit` 20000, default 2000.
- `/view`: `limit` 500.
