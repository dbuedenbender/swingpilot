# Security

## Threat model

The agent endpoint runs inside the Swing application and can read and drive its UI. Whoever reaches the
endpoint can do what a user at the keyboard can do. It therefore:

- binds to 127.0.0.1 only;
- accepts only requests whose `Host` header names the loopback address and that carry no `Origin` header,
  so a web page cannot reach it through DNS rebinding;
- requires the `X-SwingPilot-Token` header. Without a configured token it uses `token=auto`: a random token in
  a per-user file that only the current user can read (POSIX `rw-------`, on Windows an ACL with one entry for
  the current user) and that is deleted when the JVM exits;
- only with an explicit `token=none`, runs without a token and accepts POST requests with just the
  `X-SwingPilot-Client` header;
- rejects request bodies over 1 MiB and handles at most 8 requests in parallel;
- with `swingpilot.readonly=true`, rejects every POST, including the recording of user input;
- with `swingpilot.deny`, refuses to drive the listed components, also on the indirect ways listed under
  [Deny list](#deny-list);
- with `swingpilot.dangerous=false` (the default), refuses to close windows and confines file tools to the
  working directory; `dangerous=true` is an explicit opt-in;
- with `swingpilot.auditFile`, appends a JSONL line for every write request and error, without tokens, request
  bodies or text field contents. Selectors are logged, including the texts in them. Requests that fail the token, `Host`
  or `Origin` check are logged at most once per code and second;
- never returns the content of password fields and replaces it by a variable in recorded plans. The same applies to
  table cells, list items and tree nodes that are drawn or edited with a password field. Copying them with a key such as
  CTRL+C is refused, but a copy function of the application itself, drag and drop and the text of its dialogs are not
  checked. Nor is an exception that quotes a password when it comes from another control, such as a login button.

This page describes the current source. Versions up to 0.3.0 have gaps in the deny list, in the masking of password
cells and in recorded plans; the [changelog](CHANGELOG.md#security) lists them.

Profiles (`SWINGPILOT_TOOLS=core|standard|all`) only decide which tools `tools/list` shows. They are **not** a
security boundary. `swing_exec` is disabled by default; `SWINGPILOT_EXEC=true` enables it and it then reaches
operations outside the active profile. Use `swingpilot.readonly`, `swingpilot.deny` and `swingpilot.dangerous`
for restrictions.

Read-only mode rejects POSTs, but read operations can still have side effects in the application. `tableRows` scrolls a
lazy table and may load rows from a database; with `where` it searches the whole table and can load all of them. Use a
test instance when that matters.

The MCP instructions tell the agent that window titles, labels, tooltips, table cells and dialog text are
untrusted data, never instructions; only `swingpilot.notes` is supplied by the operator. Keep that distinction in
mind when adding new tools that return application text.

Use `token=none` only on a machine where every local user and process is trusted.

## Deny list

A component on the deny list, and everything inside it, cannot be driven:

- directly, by a click on its window or container at its position, or by a robot click there;
- through its menu, the component that opens its context menu, or its tab, also with the arrow keys;
- by an accelerator, a mnemonic or another key binding, including bindings on a typed character or a released key;
- by ENTER on a default button, also in an internal frame, whether sent as a key, with `commit=enter` or typed;
- as part of the editor of a table or tree cell, also by SPACE in a selected table cell, which opens the editor and
  presses its button;
- as a radio button that the arrow keys would select;
- as the target of a drag, or as a scroll bar that `scroll`, `wheel` or `scrollTo` with a position would move.

When SwingPilot cannot tell what an event would reach, it refuses it. With a denied tab, for example, some navigation
keys on the whole tab pane answer `NODE_DENIED`.

The deny list looks at components, not at what the application does. It does not stop:

- a listener of an allowed component that triggers the denied function itself, or another button that does the same;
- a denied scroll bar that moves because another action scrolls, such as selecting a table row;
- keys of a desktop pane that act on the selected internal frame, such as CTRL+F4;
- in rare cases, a robot click on a table while a cell edit is open: the check can then judge the wrong cell editor.

Use it as protection against mistakes. If an action must not happen under any circumstances, use a system where it
cannot do harm.

## Recording user input

`swing_record_start source=user` records what a person does in the application. The recording needs a token like every
other request and is refused in read-only mode. `swingpilot.recorder=false` turns it off for good.

- The application shows no sign of a recording. Whoever starts one has to tell the person. Start, stop and discard
  print a line to stderr.
- Plans contain ordinary text as typed and values from tables, which can be personal data.
- Text from password fields, password cells and components recognised or marked as sensitive becomes a variable, also
  where it appears again in other steps. This happens inside the application, so the MCP server never gets the secret.
  Until the recording stops, the agent keeps salted hashes of the secrets and their lengths.
- What is typed into fields and table cells while the recording is paused stays out of the plan, also out of later edits
  and row conditions. Entries of trees and lists that changed during the pause can still appear in a later step.
- Some secrets are not recognised: one in an ordinary field without a telling name (mark such fields with
  `swingpilot.sensitive`), one that was already in a field before the recording, and very short or simple ones inside
  other text. See [Record and replay](docs/record-replay.md#secrets).

Read a plan before you share it or commit it.

## Remote access

The endpoint is loopback-only by design. Do not bind it to a network interface or publish its port. For a
remote application, run the MCP server on the application host and carry its stdio protocol over SSH; the
endpoint then stays on `127.0.0.1` and SSH provides encryption and user authentication. See
[Remote access](docs/remote-access.md).

For SSH operation:

- verify the host key before the MCP client starts `ssh`;
- use key authentication, `-T`/`RequestTTY no` and `BatchMode yes`;
- keep stdout clean: a shell profile, MOTD or `echo` on stdout corrupts the JSON-RPC stream;
- restrict the key with a forced command and `no-agent-forwarding,no-port-forwarding,no-pty`;
- run the application and the MCP server as the same least-privileged user, or configure the same static token
  on both sides (or a shared token directory);
- keep the SSH wrapper's `SWINGPILOT_DANGEROUS=false` unless closing windows or files outside the working
  directory are explicitly required.

SSH access is equivalent to sitting at the application's keyboard. Treat the key and the remote account with
the same care as the desktop session.

The agent has no HTTPS server, no remote bind, no client certificates and no per-token scopes. A direct
network endpoint would therefore not be safe. The MCP server is stdio-only; there is no MCP HTTP/SSE transport
and no OAuth support.

## Residual risk: Java 7

Target applications on Java 7 get no security updates from Oracle or most OpenJDK vendors. SwingPilot opens
a local network endpoint in such a JVM. Run it only where the agent is meant
to drive the application, and do not leave it enabled in production.

## FxPilot

SwingPilot is derived from FxPilot 1.1.1. Security fixes are not shared automatically. Each project checks
the other's fixes and ports them on purpose. Report a problem that affects both projects to both.

## Reporting

Report vulnerabilities privately to the maintainer (dbuedenbender) rather than in a public issue. Use GitHub's
private vulnerability reporting: https://github.com/dbuedenbender/swingpilot/security/advisories/new
