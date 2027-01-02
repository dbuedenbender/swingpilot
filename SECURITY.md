# Security

The version numbers here name 0.3.0, the latest release. Hot reload, attaching, launching and stopping apps, and
the `bean=`/`class=` screen deny patterns are *from 0.4.0*, the unreleased next release.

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
- with `swingpilot.readonly=true`, rejects every POST;
- with `swingpilot.deny`, refuses to drive the listed components, also through menus, keys (including those sent by
  text input), the robot and drag and drop sources, targets and their parents (before any handler or event runs),
  and refuses to open screens denied by `bean=` or `class=` patterns before the bean or class is created or its
  static initialiser runs;
- stays off when a switch, an agent argument or a deny pattern is invalid, so a typo cannot lift a restriction;
- with `swingpilot.dangerous=false` (the default), refuses to close windows and confines file tools to the
  working directory; `dangerous=true` is an explicit opt-in;
- with `swingpilot.hotreload=false` (the default), refuses to load or change any class, and also rejects hot reload
  in read-only mode even when the switch is on; classes are accepted only from the configured class folders
  (`swingpilot.hotreloadFolders`), `class=` deny patterns also block them, and no MCP tool call can enable hot
  reload by itself;
- with `swingpilot.auditFile`, appends a JSONL line for every write request and error, including opened and rejected
  screens and hot reload attempts with their class names and error code, without tokens, request bodies, text
  field contents, the data transferred by a drag or dropped file lists;
- never returns the content of password fields and keeps it out of recorded plans.

Profiles (`SWINGPILOT_TOOLS=core|standard|all`) only decide which tools `tools/list` shows. They are **not** a
security boundary. `swing_exec` is disabled by default; `SWINGPILOT_EXEC=true` enables it and it then reaches
operations outside the active profile. Use `swingpilot.readonly`, `swingpilot.deny`, `swingpilot.dangerous` and
`swingpilot.hotreload` for restrictions.

The deny list prevents accidents; it does not separate an attacker from the application. It knows components and
screen names, not what a listener does: a component that is not listed can trigger the same business function, and
an unlisted screen can still open other screens itself.

## Residual risk: hot reload

Hot reload executes newly compiled classes inside the running application JVM, with the same permissions as the
application. It goes further than operating the UI: a class reloaded from a configured class folder can do
anything the application process can do, including file and network access, and its effect lasts until the JVM
restarts. Enable `swingpilot.hotreload=true` only for development on a test application, point
`swingpilot.hotreloadFolders` only at the build output folders you control, and keep the audit log enabled to
record which classes were loaded or rejected. Hot reload can also rebuild affected open screens after applying
method body changes; this runs their constructor or init method again, so listeners registered outside the screen
may be registered twice. The `swing_hot_reload` tool applies method body changes from the configured class
folders and rejects structural changes before anything is applied on a standard JVM; on JetBrains Runtime started
with `-XX:+AllowEnhancedClassRedefinition` it applies structural changes as well (new methods, fields and lambdas
from the same configured folders), while static initialisers still do not run again. After a structural
rejection it can restart an application that the same MCP session started with `swing_launch_app`, only with
`confirm=true` and only to replay a plan explicitly marked `"returnPlan": true`; attached or externally started
applications are never stopped or restarted, and the confirmation names that unsaved input is lost. The switch is off by
default, read-only mode rejects hot reload even when it is on, classes outside the configured folders (including
symbolic links that resolve outside) are
rejected, and the attach flow only forwards settings the developer set in the environment; an MCP client or its
tool calls cannot turn it on alone. Hot reload still trusts the configured folders: anyone who can write a class
file there can execute code in the application when it is reloaded. Do not enable it in production or over SSH
sessions you do not fully control.

Read-only mode rejects POSTs, but read operations can still have side effects in the application (for example
`tableRows` scrolls a lazy table and may load rows from a database). Use a test instance when that matters.

The MCP instructions tell the agent that window titles, labels, tooltips, table cells and dialog text are
untrusted data, never instructions; only `swingpilot.notes` is supplied by the operator. Keep that distinction in
mind when adding new tools that return application text.

Use `token=none` only on a machine where every local user and process is trusted.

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
- keep the SSH wrapper's `SWINGPILOT_DANGEROUS=false` and `SWINGPILOT_HOTRELOAD=false` unless closing windows,
  files outside the working directory or code reload are explicitly required.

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
