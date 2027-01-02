# Configuration

The version numbers here name 0.3.0, the latest release. What needs the unreleased 0.4.0 is marked *from 0.4.0*;
builds from `main` report `0.4.0-SNAPSHOT`.

Endpoint (system property or environment variable):

| Property | Environment | Meaning |
|---|---|---|
| `swingpilot.port` | `SWINGPILOT_PORT` | Port on 127.0.0.1; `0` lets the system pick a free port; the endpoint stays off without it |
| `swingpilot.token` | `SWINGPILOT_TOKEN` | Static token, `auto` (default) for a token file, or `none` to turn the check off |
| `swingpilot.tokenDir` | `SWINGPILOT_TOKEN_DIR` | Directory of the token and process registry files |
| `swingpilot.readonly` | `SWINGPILOT_READONLY` | `true` rejects every POST |
| `swingpilot.dangerous` | `SWINGPILOT_DANGEROUS` | `true` enables dangerous operations (closing windows, file tools, `swing_drag` file drops and dialog file-chooser paths outside the working directory); default `false` |
| `swingpilot.hotreload` | `SWINGPILOT_HOTRELOAD` | *From 0.4.0:* separate permission for hot reload of compiled classes; default `false`, and always rejected in read-only mode |
| `swingpilot.hotreloadFolders` | `SWINGPILOT_HOTRELOAD_FOLDERS` | *From 0.4.0:* comma or path-separator separated class folders from which hot reload may load classes; empty rejects every class |
| `swingpilot.auditFile` | `SWINGPILOT_AUDIT_FILE` | Optional JSONL audit log for write requests; blank disables it |
| `swingpilot.notes` | | Notes for the agent, returned by `/health` |
| `swingpilot.deny` | `SWINGPILOT_DENY` | Comma-separated selectors of components that must not be driven, or `bean=`/`class=` screen patterns |
| `swingpilot.strictSelectors` | `SWINGPILOT_STRICT` | `true` rejects actions whose selector matches several components |
| `swingpilot.clickMode` | `SWINGPILOT_CLICK_MODE` | Default click mode when a call gives no `mode`: `user` (default, window point like a real mouse), or `fire`/`mouse` for the old defaults |
| `swingpilot.hoverMode` | `SWINGPILOT_HOVER_MODE` | Default hover mode when a call gives no `mode`: `user` (default, window point) or `mouse` (synthetic, old default) |
| `swingpilot.actionTimeoutMs` | `SWINGPILOT_ACTION_TIMEOUT_MS` | How long a listener may take before an action answers `pending` (a new modal dialog is reported as soon as it opens), or before `EDT_TIMEOUT` when it has not started (default 2000, 100–60000) |

`readonly`, `dangerous`, `strictSelectors` and `hotreload` accept only `true` and `false` (in any case). Any other
value, for example `yes`, keeps the endpoint off and is reported on stderr; the application itself runs on.
`clickMode` accepts `user`, `fire` or `mouse`, and `hoverMode` accepts `user` or `mouse`; any other value keeps the
endpoint off the same way.

The Java agent takes the same switches as arguments, separated by commas:
`-javaagent:swingpilot-agent.jar=port=8766,readonly=true`. Valid arguments are `port`, `token`, `readonly`,
`dangerous`, `strictSelectors`, `clickMode`, `hoverMode`, `hotreload`, `hotreloadFolders` and `config`. An unknown or repeated argument also
keeps the endpoint off. `deny`, `notes` and multiple `hotreloadFolders` may contain commas and are therefore set
with `-Dswingpilot.deny=...`, `-Dswingpilot.notes=...`, `-Dswingpilot.hotreloadFolders=...` or a `config` file.

`config=<path>` names a small owner-only JSON object with the attach settings `readonly`, `dangerous`,
`strictSelectors`, `clickMode`, `hoverMode`, `hotreload`, `hotreloadFolders`, `deny`, `notes` and `auditFile` (strings or booleans). The
agent reads it during start and deletes it immediately, also when a setting is invalid; an invalid file or setting
keeps the endpoint off. `swing_connect_app` writes this file for attaching, so values with commas (deny lists,
notes, class folders) arrive intact.

An agent argument wins over the system property, which wins over the environment variable. `readonly` is the
exception: `true` from any of them wins. At the start the endpoint prints the effective switches to stderr, and
`swing_health` reports them.

*From 0.4.0*, when the Maven plugin starts the application, `swingpilot:run` uses `readonly=true` unless `<readonly>false</readonly>`
or `-Dswingpilot.readonly=false` is set. The plugin parameters `readonly`, `deny`, `strictSelectors`, `hotreload`,
`hotreloadFolders` and `auditFile` map to the same properties and environment names above; deny, audit and class
folder settings are passed to the application JVM before the application starts, so they are active before the
first action. The plugin rejects invalid values before starting the application, prints the active mode, and
`swingpilot:replay` requires an explicit `readonly=false` to allow actions.
See [Maven plugin](maven-plugin.md#safe-defaults-and-project-rules).

## Hot reload permission (from 0.4.0)

Hot reload loads compiled classes into the running application. It has its own switch, separate from
`dangerous`: `swingpilot.hotreload` (environment `SWINGPILOT_HOTRELOAD`, agent argument `hotreload`, config or
plugin parameter `hotreload`) is `false` by default. Without it no class can be loaded or changed. It is also
always rejected in read-only mode, even when the switch is on (`READ_ONLY`), and an explicit `hotreload=true`
with `readonly=true` reports `hotreload=false` in `swing_health`.

Classes are only accepted from the configured class folders in `swingpilot.hotreloadFolders` (environment
`SWINGPILOT_HOTRELOAD_FOLDERS`, agent argument or config key `hotreloadFolders`, plugin parameter
`hotreloadFolders`). The value is a comma or path-separator separated list; the Maven plugin resolves relative
folders against the project folder and passes them as `-Dswingpilot.hotreloadFolders=...`. Without the plugin
parameter, `swingpilot:run` and `swingpilot:replay` automatically use the output folders of all Maven reactor
modules, including sibling modules found through the parent POM when only one module is started, and print the
folders they use; the parameter overrides the list for other build tools and special layouts. If a class exists in
more than one configured folder, the agent reports a warning with the class name and folders and uses the first
folder. A class outside every
configured folder is rejected with `HOTRELOAD_REJECTED`, as is a class file whose symbolic link resolves outside
its configured folder; no folder configured rejects every reload. A `class=<name>` deny pattern also blocks hot
reload of that class (`NODE_DENIED`). The permission is reported by `swing_health` as `hotreload` (effective
state), `hotreloadFolders` (the configured folders) and `structuralChanges` (whether the running JVM can apply
structural changes; see below), and at startup on stderr, including a warning when hot reload is enabled; with
`hotreload=false` the answer is `HOTRELOAD_DISABLED`. An MCP client cannot turn the switch on by itself:
attaching only forwards explicit operator settings, and the default read-only attach rejects hot reload anyway.

Every reload attempt writes a `reload` entry to the audit log with outcome `applied`, `unchanged` or `rejected`,
the class names and, when rejected, the error code. Enabling hot reload allows code from the configured folders
to run inside the application JVM; see [SECURITY.md](../SECURITY.md) for the risk and keep it off outside
development.

### Changed class detection (from 0.4.0)

When hot reload is enabled, the agent records the class files loaded by the application in a background daemon
thread at startup. The JDK bootstrap classes and SwingPilot's own classes are skipped. For classes loaded after
startup, or when no recorded state exists, the original class file is read from the jar or class folder the
class was loaded from.

Rebuilt class files are compared with the recorded state by method, using a dependency-free class file reader
that works on Java 7. Line numbers, local variable tables and other debug attributes are ignored, constant pool
references are resolved to their symbolic names, and `ldc`/`ldc_w` widths are normalised, so a rebuild without
code changes reports no changed class even when the constant pool order or line numbers differ. Each checked
class is reported as:

- `unchanged` – no method body or structure difference was found.
- `methodBodyChanged` – one or more existing method bodies differ; the answer lists the changed method names
  and descriptors.
- `structureChanged` – fields or methods were added or removed, method or field modifiers or constants changed,
  the class header changed, or a new lambda added its synthetic method; the answer lists the structural
  differences and any method bodies that also changed.

Each result also carries a readable `message` for the agent. Applied classes update the recorded state, so the
same class is not reported as changed again until it is rebuilt.

### Applying changed classes (from 0.4.0)

`swing_hot_reload` (`hotReload` write operation, `POST /exec?op=hotReload&classes=com.example.First,com.example.Second`)
applies compiled classes from the configured class folders to the running application without a restart. The
agent manifest declares class redefinition (`Can-Redefine-Classes: true`) and keeps the `Instrumentation`
instance. The operation compares every requested class with its recorded state first:

- All changed method bodies are applied in one `redefineClasses` call, so either every changed class is updated
  or none is. Classes without changes are not passed to `redefineClasses`; when no class changed the answer is
  `outcome: "unchanged"` and nothing is applied.
- If any requested class has a structural change (added or removed methods or fields, changed modifiers,
  constants, class header or interfaces, or a new lambda), then on a standard JVM the whole batch is rejected
  before anything is applied with `409 HOTRELOAD_REJECTED`. The message names the class and the structural
  differences, and `details` carries `applied: false`, `executed: false`, `reason: "structuralChange"`,
  `changedMethods`, `structuralChanges`, `restartRequired: true` and a `restartWarning`. A standard JVM class
  redefinition cannot apply structural changes; restart the application for those, or use the return plan restart
  below. On JetBrains Runtime with `-XX:+AllowEnhancedClassRedefinition` the structural changes are applied
  instead; see [Structural changes on JetBrains Runtime](#structural-changes-on-jetbrains-runtime).
- A missing original class file or a malformed class file is also rejected before anything is applied, with
  `applied: false` and `executed: false`.
- On success the answer carries `outcome: "applied"`, `applied: true`, the requested `classes`, the `changed` and
  `unchanged` class names, `changedMethods` (each with `className`, `name`, `descriptor` and `display`), the
  per-class `changes` and a readable `message`; when structural changes were applied, `structuralChanges` lists
  their explanations as well. The recorded state is updated to the applied bytes.
- The permission (`HOTRELOAD_DISABLED`, `READ_ONLY`), deny list (`NODE_DENIED`) and configured class folders
  (`HOTRELOAD_REJECTED`) are enforced as described above, and the attempt is written to the audit log. The MCP
  tool `swing_hot_reload` accepts `classes` as an array or a comma-separated string; SwingPilot itself does not
  compile, so compile the changed source first (for example with `mvn compile`).

The contract tests exercise the full path on Java 7, 8 and 21: a changed button action works without a restart,
entered field values and the open window are kept, a structural change is rejected without changing the class,
and a mixed batch with a valid method change and a structural change applies neither.

### Structural changes on JetBrains Runtime (from 0.4.0)

JetBrains Runtime (JBR) can apply structural changes when it is started with
`-XX:+AllowEnhancedClassRedefinition`. SwingPilot detects this from the running JVM (`java.vendor` contains
`JetBrains` and the flag is enabled) and reports it as `structuralChanges: true` in `swing_health` and at startup;
on every other JVM the field is `false` and nothing changes. With support enabled, a `swing_hot_reload` batch with
added or removed methods or fields, changed modifiers, or a new lambda is passed to `redefineClasses` instead of
being rejected before anything is applied. The response still lists the per-class `structuralChanges`, and the
snapshot is updated to the applied bytes. The pinned JBR CI job uses JBR 21.0.13.1 and verifies a new method, a new
field and a new lambda.

Start the application on JBR with the flag:

```bash
/path/to/jbr/bin/java -XX:+AllowEnhancedClassRedefinition \
    -javaagent:swingpilot-agent.jar=port=8766,hotreload=true,hotreloadFolders=target/classes \
    -jar app.jar
```

Remaining limits:

- Already initialised classes are not initialised again: static initialisers (`<clinit>`) do not run again, so
  the initialiser of a new static field does not give it a value. New fields start with their default value
  (`0`, `false`, `null`) until your code sets them, including new fields on existing instances.
- When a class cannot be redefined even by JBR (for example an unsupported class-file change), the whole batch
  fails with `409 HOTRELOAD_REJECTED`, `applied: false`, `executed: false` and `reason: "redefinitionFailed"`;
  the recorded snapshot stays as it was, so nothing was changed.
- The flag only exists in JetBrains Runtime. On other JVMs keep restarting for structural changes or use the
  return plan restart below; the MCP tool still offers that restart after a structural rejection.
- Hot reload permission, read-only mode, deny patterns, configured class folders and audit logging apply
  unchanged. See [Compatibility](compatibility.md#hot-reload-on-jetbrains-runtime) for the tested runtime and how
  to repeat the CI check.

### Rebuilding affected screens (from 0.4.0)

Redefining a class changes its code, but a screen that was already built keeps its old layout until it is
created again. `swing_hot_reload` therefore rebuilds affected open screens after applying the changed classes.
Choose the mode with `mode=automatic` (default), `mode=never` or `mode=all` (`rebuild=...` is accepted as an
alias). An unknown mode is rejected with `400 INVALID_VALUE` before any class is changed.

- `automatic` inspects the class files of open screens. A screen is affected when one of its constructors, one of
  its init methods (`init`, `initComponents`, `initialize`, ...) or a method they call directly or indirectly
  changed. Listener callbacks such as `actionPerformed`, painting (`paintComponent`) and other business logic are
  not called from a constructor and leave the screen alone. Typed text and selections in unaffected screens stay
  as they are. In a Spring application the screens opened through `swing_open_screen` and showing windows with a
  custom window class are considered.
- `all` rebuilds every open screen after the classes were applied, even when the change detection cannot see a
  layout dependency (for example reflection or a method called only through an interface).
- `never` only redefines classes and leaves all screens alone.

An affected screen is rebuilt through a constructor without parameters: a new window keeps the old bounds and
replaces the old window, and a new panel replaces the old panel in its parent container. When a screen has no
constructor without parameters but has an init method, that init method is called on the existing screen instead.
If neither is available, nothing is destroyed: the answer names the screen in `unrebuildable` (with details in
`unrebuildableScreens`) and in `message`, and says that it has to be opened again (for example with
`swing_open_screen`). The answer also carries `mode`, `rebuilt`, `unaffected`, `screens`, `rebuiltCount`,
`unaffectedCount` and `unrebuildableCount`.

Rebuilding a screen runs its initialisation code again. The rebuilt screen itself starts with fresh components
(its old field values are gone), and listeners or resources registered elsewhere (on a shared model, a timer, a
static registry, a parent container or a Spring bean) may be registered twice. Use `mode=never` or `mode=all`
deliberately for such screens; if only a listener, painting or business logic changed, the default
`automatic` mode does not rebuild them and the duplication cannot happen.

### Restart and return with a return plan (from 0.4.0)

When `swing_hot_reload` rejects a structural change (on a standard JVM, or when the JVM refuses the structural
redefinition), the answer offers a restart. SwingPilot only restarts an
application that it started itself with `swing_launch_app` in the same MCP session; attached applications and
applications started outside SwingPilot are refused and must be restarted manually. A restart stops the old
application process and starts the same command, working directory and Java home again, then waits until the new
endpoint is ready before doing anything else.

A restart only runs a plan that is explicitly marked as a return plan:

```json
{
  "planVersion": 1,
  "name": "return-to-customer-dialog",
  "returnPlan": true,
  "steps": [
    {"tool": "swing_tab", "args": {"selector": "tabs", "tab": "Nested"}},
    {"tool": "swing_click", "args": {"selector": "openDialogButton"}},
    {"tool": "swing_wait_for_window", "args": {"title": "Demo", "timeoutMs": 5000}}
  ]
}
```

The mark is required because a replay repeats real actions, including saving, printing or deleting. A plan
without `"returnPlan": true` (also `false` or a string value) is rejected before the application is stopped. A
return plan should only navigate and wait, not perform destructive work; `swing_record_start`/`swing_record_stop`
accept `returnPlan=true` to mark a recorded plan. `examples/plans/demo-return.json` reopens the demo dialog.

After the structural rejection, call `swing_hot_reload` again with the same `classes` plus the return plan and
explicit confirmation:

```text
swing_hot_reload classes=com.example.CustomerPanel returnPlan=plans/return.json confirm=true
```

Without `confirm=true` the call only asks for confirmation and mentions that the restart loses unsaved input;
nothing is stopped or replayed. With `confirm=true` the application is restarted, the return plan is replayed with
`stopOnError=true` (it stops at the first failed step) and, when a step fails, the answer reports the current
screen (showing windows and visible components) together with the failed step. Plan variables can be passed with
`variables={...}` like for `swing_replay`; plan version, steps, secrets and placeholders are checked before the
application is stopped. The answer carries `restarted`, `oldPid`, the new `pid` and `port`, `returnPlan`, the
replay result and, on failure, `currentScreen`.

## Spring context discovery (from 0.4.0)

Tested against Spring 3.2, 4.3, 5.3 and 6.2; see [Compatibility](compatibility.md#spring).

The agent can find the Spring `ApplicationContext` of an application without a Spring dependency and without
any change to the application. It recognises `org.springframework.context.ApplicationContext` by class name and
uses reflection only. The search looks in static fields of application classes (main class, classes on thread
stacks, shutdown hook classes and visible window classes), in registered shutdown hooks, and in objects
reachable from visible windows (fields, arrays, collections, maps, Swing component trees, models and listeners).
It is bounded by `maxDepth` (default 8, maximum 32) and `maxObjects` (default 5000, maximum 100000), which can
be passed to the `springContext` read operation or the `/spring` endpoint.

The result reports `found`, `springPresent`, `count`, `message`, `scannedObjects`, `truncated`, `maxDepth`,
`maxObjects`, and a list of all discovered contexts with `type`, `source` (`static-field`, `shutdown-hook` or
`window`), `where`, `active` (when the context exposes `isActive()`) and `chosen`. When several contexts are
found, the first active one is chosen, preferring static fields over shutdown hooks over visible windows;
`chosenReason` says why. Contexts are held only through `WeakReference`s, so a closed context can be collected.
Without Spring on the classpath the answer is `springPresent=false`, `found=false` with a clear message and no
error; the same is true when Spring is present but no context was found.

When the agent runs without `-javaagent` on Java 9+, inspecting registered shutdown hooks needs
`--add-opens java.base/java.lang=ALL-UNNAMED` (the agent opens it itself when loaded as an agent or attached).
The other sources work without it.

### Spring beans (from 0.4.0)

The read operation `springBeans` (`GET /exec?op=springBeans`) and the endpoint `GET /spring/beans` list the bean
definitions of the chosen Spring context, or the MCP tool `swing_spring_beans` does the same. Parameters are
`filter` (case-insensitive text matched against bean name or type), `limit` (default 200, maximum 2000),
`includeSpring` (default `false`, which hides Spring's own infrastructure beans whose name, type or factory starts
with `org.springframework.`), and `maxDepth`/`maxObjects` for finding the context as in `springContext`.

The answer reports `found`, `springPresent`, `readable`, `message`, `context`, `total`, `matched`, `returned`,
`truncated`, `springBeansHidden`, and three lists: `windows` (beans whose type extends `java.awt.Window`),
`panels` (Swing `JComponent` beans) and `beans` (all other beans). Each entry has `name`, `type` and `scope`
(`singleton`, `prototype` or a custom scope such as `request`), plus `lazy`/`abstract` when true; entries in
`windows` and `panels` also have `open`, which is true when an already-created singleton instance is showing at the
moment. A lazy or uncreated screen reports `open=false`; a bean is never created to check it.

The listing reads only bean definition metadata (`getBeanDefinitionNames`, `getBeanDefinition` and the
definition's class, scope and flags) and the existing singleton registry. It never calls `getBean` or reads
property values or bean attributes, so listing the beans creates no new bean instance and passwords or other
property values cannot appear in the answer. Without Spring or a context the answer is clear and has no error,
as for `springContext`.

### Opening screens (from 0.4.0)

The write operation `openScreen` (`POST /exec?op=openScreen`), the direct endpoint `POST /screen/open` and the MCP
tool `swing_open_screen` open a window (`java.awt.Window`) or a Swing panel (`javax.swing.JComponent`) directly.
With Spring, pass `bean=<bean name>`; the chosen context is found with the same reflective discovery and
`maxDepth`/`maxObjects` limits as `springContext`. An existing singleton instance or an already open screen is
reused and brought to the front instead of being created twice; only when no screen instance exists is `getBean`
called (with reflection, still without a Spring dependency). Without Spring, or for a screen class the
application constructs itself, pass `className=<fully qualified class name>`; the class is loaded by the
application class loader, checked before it is initialised, and instantiated through a constructor without
parameters.

Panels are shown in a new frame (titled with the bean name or simple class name, disposed on close). Construction
and showing run on the event dispatch thread. Unsuitable classes and beans fail before anything is shown with
`UNSUPPORTED_NODE` and no empty window; a class without a constructor without parameters names the parameter
types of its constructors in the error. The answer reports `created`/`reused`, `source`, `bean`/`className`, the
window description with its `uid`, and the top-level window `uid`. Opening a screen is a write operation, so
read-only mode rejects it with `READ_ONLY`; a screen denied by a `bean=` or `class=` deny pattern is rejected with
`NODE_DENIED` before the bean or class is created or initialised, so no code of a denied class runs. Opened and
rejected screens are written to the audit log. See [Opening screens](actions.md#opening-screens).

## Process registry (from 0.4.0)

Every running endpoint writes one registry file per process ID, `<pid>.json`, next to the token files
(`%LOCALAPPDATA%\SwingPilot\ports` on Windows, `~/.swingpilot/ports` elsewhere). It contains the process ID,
the bound port, the main class (or the `Main-Class` of the `-jar` archive), the Java version, the agent
version, the start time and, when the endpoint requires a token, the token. Token and registry files are
readable by the current user only (`rw-------` / a single-entry ACL on Windows). The historical
`<port>.token` file for `token=auto` is still written, so existing clients and setups keep working.

`port=0` works: the endpoint binds a free port and the registry names the actual port. The endpoint deletes its
token and registry files on `stop()` and on JVM shutdown. At startup and whenever the MCP server reads the
registry, corrupt files and files of processes that no longer exist are removed, so a leftover file after a
crash does not lead to a wrong connection.

When `SWINGPILOT_URL` is not set and a tool call has no `port` argument, the MCP server uses the only live
registered application, so a single app started with `port=0` needs no port setting. With several running
applications, pass the `port` of the application to address; the registry files list the ports.

## Deny list

The deny list takes names, types and the selectors `text=`, `tooltip=`, `title=`, `label=`, `field=` and `accessible=`, for
example `-Dswingpilot.deny=printButton,text=Delete all`. A denied component cannot be driven directly or through a
child, its menu, the component that opens its context menu, its tab, its accelerator or mnemonic, ENTER on a
denied default button, a mouse event in `mode=user` that reaches it through coordinates, a parent panel, a
neighbouring component, a popup, a glass pane or a layered pane, a `swing_drag` source, target or drag point
(and their parents, the resolved `TransferHandler` source and drop target, and the target of a file drop), or a
robot click or drag point at its position (including points a drag passes over). A denied drag source or target
rejects the whole drag with `NODE_DENIED` before any handler or event runs. This also covers keys that `swing_type` and the `commit`
and `typed` options of `swing_set_text` send. `ref=` and `uid=` name a position or a component of the current run
and are rejected, as are patterns without a value; an invalid pattern keeps the endpoint from starting.

From 0.4.0, the list also restricts `swing_open_screen`. `bean=<bean name>` denies a Spring bean by its bean name, and
`class=<class name>` denies a screen class (by fully qualified name, simple name or nested class simple name, for
example `class=com.example.CustomerFrame`). Both are checked on the name alone before the screen is created or its
class is initialised, so a denied class does not run its static initialiser and a denied screen cannot be opened by
any route. A denied bean or class answers `NODE_DENIED`; a pattern without a value is rejected at startup like the
other patterns.

Use component names for locks that matter. `text=` and `label=` depend on captions, which can change with the
language or the state of the application. The list locks components, not functions: an allowed component that runs the
same listener still works. `label=` also locks fields whose label only stands next to them, but not
when a visible field has two possible labels.

## Audit log

`swingpilot.auditFile` is optional: it appends one JSONL line per write request with time, path, operation,
selector, window, drag source and target, action, and the bean or class name for screen opens, plus an error line
with the stable code. Screen opens also write a `screen` line with outcome `opened` (source, bean or class name,
`created`, window `uid`) or `rejected` (source, bean or class name, error code). Hot reload writes a `reload` line
with outcome `applied`, `unchanged` or `rejected`, the class names and the error code when rejected. Tokens, request bodies,
text field contents, the data transferred by a drag, dropped file lists and drop contents are never written.

## Attaching (from 0.4.0)

`swing_connect_app` passes the MCP server's settings to the attached agent in an owner-only temporary config
file. If the MCP server runs on a JRE without the Attach API, it starts the attach helper on an installed JDK
found through `JAVA_HOME`, `JAVA_HOME_<version>_X64`, `JDK<version>_HOME` or common JDK folders. Attaching is
read-only by default (`readonly=true`); a developer can allow actions with
`SWINGPILOT_READONLY=false` or `SWINGPILOT_DANGEROUS=true`. The same settings `swingpilot.readonly`,
`swingpilot.dangerous`, `swingpilot.strictSelectors` (`SWINGPILOT_STRICT`), `swingpilot.clickMode`
(`SWINGPILOT_CLICK_MODE`), `swingpilot.hoverMode` (`SWINGPILOT_HOVER_MODE`), `swingpilot.hotreload`
(`SWINGPILOT_HOTRELOAD`), `swingpilot.hotreloadFolders` (`SWINGPILOT_HOTRELOAD_FOLDERS`), `swingpilot.deny`
(`SWINGPILOT_DENY`), `swingpilot.notes` (`SWINGPILOT_NOTES`) and `swingpilot.auditFile`
(`SWINGPILOT_AUDIT_FILE`) are forwarded; hot reload is omitted unless the operator sets it and a tool call cannot
change or lift any of them. An existing agent is connected directly without reloading or changing its settings.

## Launch and stop (from 0.4.0)

`swing_launch_app` runs `command` in `workingDir` (default: current directory), optionally selecting a JDK with
`javaVersion` (a Java home, a java executable or a version number such as `17`, resolved through
`JAVA_HOME_<version>_X64`, `JDK<version>_HOME`, `JAVA<version>_HOME` or the current JDK). It starts the process,
finds the application JVM in its process tree (skipping Maven, Gradle and launcher JVMs), attaches SwingPilot
through the Attach API, waits for the endpoint and uses that application for following calls. On failure it
returns the last output lines, never the environment. `.bat`/`.cmd` and shell scripts run through the platform
shell.

`swing_stop_app` stops a process only when a live SwingPilot registry entry confirms its agent; it tries a normal
exit first and forces it after a grace period. Both tools have `destructiveHint=true` (MCP clients ask before
running them) and can be disabled with `SWINGPILOT_PROCESS_TOOLS=false` or hidden by
`SWINGPILOT_TOOLS=core`.

## MCP server

`SWINGPILOT_URL` (default `http://127.0.0.1:8766`, unless exactly one live application is registered and no
URL was set), `SWINGPILOT_TOKEN`,
`SWINGPILOT_TOOLS` (`core`, `standard` or `all`, default `standard`), `SWINGPILOT_DANGEROUS` (default
`false`), `SWINGPILOT_EXEC` (default `false`, enables `swing_exec`), `SWINGPILOT_CLICK_MODE` (default `user`;
`fire` or `mouse` restores the old defaults) and `SWINGPILOT_HOVER_MODE` (default `user`; `mouse` restores the old
default). The launchers read `SWINGPILOT_JAVA`
(Java 11+ executable, default `java`); the SSH wrappers also read `SWINGPILOT_JAR` and `SWINGPILOT_WORKDIR`.

SwingPilot uses its own names and port 8766, so FxPilot (8765) and SwingPilot can run side by side in one agent.
