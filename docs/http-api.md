# HTTP API

The agent endpoint listens on `127.0.0.1` only. Every request needs the `Host` header of this endpoint and no
`Origin`, and every request needs `X-SwingPilot-Token`. Only with `token=none` the token check is off; POSTs
then need `X-SwingPilot-Client: swingpilot-mcp`.

## Reads (GET)

| Path | Query | Result |
|---|---|---|
| `/health` | – | Status, version, Java, look and feel, windows, notes, uptime, request count and the `readonly`, `dangerous`, `token` and `audit` switches |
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
/exec?op=tableRows&selector=ordersTable
/exec?op=window&action=accept
```

`GET /operations` lists every operation and its kind. A write operation requires POST; a read operation works
with GET and in read-only mode.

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

Codes are stable; see `Codes.java`. Common ones: `BAD_REQUEST`, `INVALID_SELECTOR`, `NODE_NOT_FOUND`,
`NODE_AMBIGUOUS`, `STALE_UID`, `NODE_DENIED`, `READ_ONLY`, `DANGEROUS_DISABLED`, `UNAUTHORIZED`,
`HOST_REJECTED`, `ORIGIN_REJECTED`, `BODY_TOO_LARGE`, `UNKNOWN_ENDPOINT`, `INTERNAL_ERROR`.

## Limits

- Request body: 1 MiB.
- HTTP threads: 8, queue 64.
- Selector matches: at most 200 per request.
- Tree: `maxDepth` 200, `limit` 20000, default 2000.
- `/view`: `limit` 500.
