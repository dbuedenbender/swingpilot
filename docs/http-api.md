# HTTP API

The version numbers here name 0.3.0, the latest release. Spring context and bean discovery, `openScreen`,
`hotReload`, `drag`, `springBeans` and the wait/`mode=user` behaviour are *from 0.4.0*, the unreleased next release.

The agent endpoint listens on `127.0.0.1` only. Every request needs the `Host` header of this endpoint and no
`Origin`, and every request needs `X-SwingPilot-Token`. Only with `token=none` the token check is off; POSTs
then need `X-SwingPilot-Client: swingpilot-mcp`.

## Reads (GET)

| Path | Query | Result |
|---|---|---|
| `/health` | - | Status, version, Java, look and feel, windows, notes, uptime, request count and the `readonly`, `dangerous`, `hotreload`, `hotreloadFolders`, `structuralChanges`, `strictSelectors`, `clickMode`, `hoverMode`, `token` and `audit` switches, and the effective `actionTimeoutMs` |
| `/windows` | – | Showing windows with index, uid, type, title, owner, bounds |
| `/tree` | `window`, `selector`, `within`, `nth`, `full`, `maxDepth`, `limit` | Component tree; `truncated` when the node budget is reached |
| `/view` | `window`, `maxDepth`, `limit`, `format` | Compact flat component list; *from 0.4.0* `format=text` gives an indented text outline (`text/plain`) |
| `/node` | `selector`, `within`, `nth` | Full state of one component, including `field` and `fieldClass` for a Java field of the application |
| `/matches` | `selector`, `within`, `limit` | All selector matches |
| `/operations` | – | `{"read":[...],"write":[...]}` from the operation registry |
| `/screenshot` | `window`, `selector`, `within`, `nth`, `x`, `y`, `width`, `height`, `mode` | PNG |
| `/spring` | `maxDepth`, `maxObjects` | *From 0.4.0:* Spring context discovery result (`found`, `springPresent`, `count`, `chosen`, `contexts`, `message`, `scannedObjects`, `truncated`); also available as read operation `/exec?op=springContext` |
| `/spring/beans` | `filter`, `limit`, `includeSpring`, `maxDepth`, `maxObjects` | *From 0.4.0:* Spring bean definitions (`found`, `springPresent`, `readable`, `message`, `context`, `total`, `matched`, `returned`, `truncated`, `springBeansHidden`, `windows`, `panels`, `beans`); also available as read operation `/exec?op=springBeans` |

From 0.4.0, `format=text` on `/view` returns a compact indented outline as `text/plain`; JSON stays the default
and continues to work for scripts. Every outline line carries a short role, the component name and label, its
value, non-default state (for example `disabled`, `focused`, `checked`, `readonly`, `redacted`) and its `uid`.
Layout-only panels and default values such as `disabled: false` are left out. Tables show their row count, columns
and first rows, tab panes their tab names and selected tab, combo boxes their entries, and closed menus their item
count and entries. An open modal dialog is shown first and marked as blocking the other windows until closed.
Output is limited to 5 table rows, 8 columns, 40-character cells, 120-character texts, 10 list or combo items and
20 tab or menu items; cut data carries a hint pointing to `swing_get_node selector=uid=...` (and
`swing_table action=rows` for table rows). The `/view` `limit` and `maxDepth` still apply and report a final hint
when reached. Errors stay JSON.

`/exec` with a READ operation also accepts GET; this is what read-only mode uses.

From 0.4.0, `springContext` finds `org.springframework.context.ApplicationContext` instances by reflection only, with no
Spring dependency, in static fields of application classes, registered shutdown hooks and objects reachable from
visible windows. `maxDepth` defaults to 8 (maximum 32) and `maxObjects` to 5000 (maximum 100000); `truncated` is
true when the limit stopped the search. The answer has no error when Spring or a context is missing:
`springPresent=false, found=false` with a message for an application without Spring, and `springPresent=true,
found=false` when Spring is present but no context was found. Several contexts are all listed in `contexts`;
`chosen` and `chosenReason` report the chosen one (the first active context, preferring static fields over
shutdown hooks over windows). References to contexts are weak, so a closed context can be collected. See
[Spring context discovery](configuration.md#spring-context-discovery).

`springBeans` lists the chosen context's bean definitions without creating beans: only definitions and the
existing singleton registry are read, never `getBean`, property values or attributes. Each entry has `name`,
`type` and `scope`; Swing windows (`java.awt.Window` beans) are in `windows`, Swing components in `panels` and the
rest in `beans`. Window and panel entries have `open=true` when their already-created instance is showing. `filter`
matches name or type case-insensitively, `limit` defaults to 200 (maximum 2000), and Spring's own
`org.springframework.` beans are hidden unless `includeSpring=true`. `matched` counts matches before the limit and
`truncated` says whether the limit cut the list. See [Spring beans](configuration.md#spring-beans).

`openScreen` (write operation) opens a window or panel from a Spring bean (`bean`) or a class with a constructor
without parameters (`className`, without Spring). A panel is shown in a new frame, an already open screen is
brought to the front, and an unsuitable class or bean fails with `UNSUPPORTED_NODE` without opening an empty
window. A screen denied by a `bean=` or `class=` deny pattern fails with `NODE_DENIED` before the bean or class is
created or initialised. It returns `status`, `created`/`reused`, `source`, `bean`/`className`, `window` (with
`uid`) and the window `uid` at the top level. The direct endpoint is `POST /screen/open`; see
[Opening screens](actions.md#opening-screens).

`hotReload` (write operation) applies compiled classes listed in `classes` (comma separated binary class names)
from `swingpilot.hotreloadFolders` through class redefinition. It returns `applied` or `unchanged`, the changed
classes and their `changedMethods`; on JetBrains Runtime with `-XX:+AllowEnhancedClassRedefinition`
(`structuralChanges: true` in `/health`) structural changes are applied and listed in `structuralChanges`. On a
standard JVM, when any class has a structural change or cannot be compared, the whole batch is rejected with
`409 HOTRELOAD_REJECTED` before anything is applied, with `details.applied=false`, `details.executed=false`,
`details.reason`, the structural differences, `details.restartRequired=true` and a `details.restartWarning` that
restarting loses unsaved input. The MCP `swing_hot_reload` tool can restart an app
started with `swing_launch_app` after confirmation and replay a plan marked `"returnPlan": true`; see
[Restart and return with a return plan](configuration.md#restart-and-return-with-a-return-plan). `details.executed=false` also applies
when redefinition fails or the Java agent is missing, so repeating a rejected request is safe. Requires
`swingpilot.hotreload=true`, is rejected in read-only mode with `READ_ONLY`, honours `class=` deny patterns and
writes a `reload` audit entry. The optional `mode` (or `rebuild`) parameter selects screen rebuilding:
`automatic` (default) rebuilds only screens whose constructor, init method or code they call changed, `never`
leaves all screens alone and `all` rebuilds every open screen. The answer reports `mode`, `rebuilt`,
`unaffected`, `unrebuildable`, their details in `screens`/`rebuiltScreens`/`unrebuildableScreens` and a message
that says when a screen cannot be rebuilt and has to be opened again. See
[Applying changed classes](configuration.md#applying-changed-classes) and
[Rebuilding affected screens](configuration.md#rebuilding-affected-screens).

## Actions

Direct endpoints are aliases of `/exec`. They exist for clients that do not want to build an operation `op`:

`/click`, `/drag`, `/hover`, `/setText`, `/type`, `/key`, `/select`, `/value`, `/expand`, `/check`, `/menu`,
`/dialog`, `/robotClick`, `/robotDrag`, plus the extended operations:

```
/exec?op=click&selector=...
/exec?op=tableRows&selector=ordersTable&where=Code%3DSP01&cells=true
/exec?op=tableClick&selector=ordersTable&row=Code%3DSP01&column=Recipe&clicks=2
/exec?op=tableLookup&selector=ordersTable&row=3&column=Recipe
/exec?op=window&action=accept
/exec?op=dialog&button=yes
/exec?op=dialog&button=ok&text=Ada
/exec?op=dialog&button=open&path=target%2Freport.txt
/exec?op=openScreen&bean=customerFrame
/exec?op=openScreen&className=example.CustomerPanel
POST /exec?op=hotReload&classes=example.CustomerPanel,example.CustomerPanel$1
```

`POST /screen/open` is the direct alias of the `openScreen` write operation; both need POST and are rejected in
read-only mode with `READ_ONLY`.

Table operations take `row` as an index or as `Column=Value[;Column=Value]`, matched against the rendered text
of the loaded rows. `tableRows` accepts `where` (answer: `matches`, the matching row indices) and `cells=true`
(answer: `cells`, each row as a list of cell texts). `setText` and `type` take `commit=true|false|enter|tab|focus`;
`setText` also takes `typed=true`.

`drag` accepts `files` as a JSON array of local paths (or newline separated) to drop them on `target` as
`javaFileListFlavor`. Files must exist, be regular files and resolve inside the application working directory
unless `swingpilot.dangerous=true`; the check runs before any drop event.

Component actions accept `waitMs` (0 to 10000, default 2000) and wait before running until the target exists, is
visible and enabled and no modal dialog or visible glass pane blocks it. The wait runs on the HTTP thread, not on the
event dispatch thread. When the limit is reached the action has not run: the answer carries the usual code
(`NODE_NOT_FOUND`, `NODE_HIDDEN`, `NODE_DISABLED` or `NODE_COVERED`) and `details.executed=false` plus
`details.reason`; a blocking modal dialog or glass pane is named in the message and `details.blockedBy`. The MCP
client adds `waitMs` to its timeout for write calls, so a late answer is not lost.

`click` and `hover` default to `mode=user` when no `mode` is given; `mode=fire` (click) and `mode=mouse` (click or
hover) remain available, and `swingpilot.clickMode=fire` / `swingpilot.hoverMode=mouse` restore the old defaults.
Replayed plans without a mode keep `fire` for click and `mouse` for hover; recorded plans store the mode.

Every write operation accepts `settleMs` (0 to 10000, default 0): after a `done`, the endpoint waits up to that long
for a modal dialog, adds it as `dialogs` and answers as soon as one is open. Dialog entries carry `defaultButton`, the button
that ENTER and `window action=accept` press.

From 0.4.0, write operations and action tools also accept `dialog=<role or text>` for a modal dialog the action
opens in the same call: `ok`, `yes`, `no`, `cancel`, `open`, `save` and `close` are resolved with the look and
feel's texts, any other value is a button text; `dialogText` and `dialogPath` fill input and file dialogs. The
answer carries `title`, `message`, `button` and `dialog`, and the action fails with `DIALOG_NOT_FOUND` when no
dialog opens. A denied dialog button is checked before the action starts where possible and again before it is
pressed, and a path outside the working directory needs `swingpilot.dangerous=true` (`DANGEROUS_DISABLED`). The
`dialog` operation answers an already open modal dialog (`button`, `text`, `path`, `window`); its direct alias is
`POST /dialog`. The response repeats the dialog's title and message.

Write operations also accept `view`: `changes` (default) compares the compact text view before and after the
action (after `settleMs`) and returns `view` with `new`/`added`, `removed` and `changed` entries (changed entries
have `before` and `after`; windows, dialogs and focus are included); `full` returns the complete compact text view
as `view`; `none` omits it. Snapshots include up to 500 components and `maxDepth` 50. An invalid value answers
`INVALID_VALUE` before the action runs. See [Actions](actions.md#updated-screen-in-the-answer-from-040).

An action that opens a modal dialog that was not open before answers `status: pending` with an `actionId` as soon
as the dialog is showing. An action that is still running in a listener without a dialog answers `status: pending`
after `swingpilot.actionTimeoutMs`.
`GET /exec?op=actionStatus&id=<actionId>` returns its `state` (`RUNNING`, `DONE` or `FAILED`) and, when finished, a
short `result` or `error`. It works while the event dispatch thread is blocked. The last 100 pending actions are
kept; an unknown id answers `ACTION_NOT_FOUND`.

`GET /operations` lists every operation and its kind. A write operation requires POST; a read operation works
with GET and in read-only mode.

## Selectors

From 0.4.0, `/node`, `/view`, `/tree` and `/matches` show `field` and `fieldClass` when a component is held by a
Java field of its parent container, window or enclosing application instance; a blocked module read reports
`fieldError` with the needed `--add-opens` option. See [Selectors](selectors.md). `ref=` is positional; `uid=` is stable for the lifetime of the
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
repeating it is safe. Without `executed: false`, assume that an action may have run. An action whose target is not
ready after `waitMs` also answers with `executed: false` and the reason in `details.reason`.

Codes are stable; see `Codes.java`. Common ones: `BAD_REQUEST`, `INVALID_SELECTOR`, `NODE_NOT_FOUND`,
`NODE_AMBIGUOUS`, `STALE_UID`, `NODE_DENIED`, `NODE_COVERED`, `NODE_OFFSCREEN`, `FILE_NOT_FOUND`, `DIALOG_NOT_FOUND`, `NATIVE_DRAG`, `READ_ONLY`,
`DANGEROUS_DISABLED`, `HOTRELOAD_DISABLED`, `HOTRELOAD_REJECTED`, `UNAUTHORIZED`, `EDT_TIMEOUT`, `ACTION_NOT_FOUND`, `HOST_REJECTED`, `ORIGIN_REJECTED`,
`BODY_TOO_LARGE`, `UNKNOWN_ENDPOINT`, `INTERNAL_ERROR`.

## Limits

- Request body: 1 MiB.
- HTTP threads: 8, queue 64.
- Selector matches: at most 200 per request.
- Tree: `maxDepth` 200, `limit` 20000, default 2000.
- `/view`: `limit` 500; text format limits table rows to 5, columns to 8, cells to 40 characters, texts to 120
  characters, list/combo items to 10 and tabs/menu items to 20.
