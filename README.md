# SwingPilot

<img src="docs/media/swingpilot-icon.png" width="72" align="right" alt="SwingPilot icon">

[![build](https://github.com/dbuedenbender/swingpilot/actions/workflows/build.yml/badge.svg)](https://github.com/dbuedenbender/swingpilot/actions/workflows/build.yml)
[![Maven Central: agent](https://img.shields.io/maven-central/v/io.github.dbuedenbender/swingpilot-agent?label=maven-central%20(agent))](https://central.sonatype.com/artifact/io.github.dbuedenbender/swingpilot-agent)
[![Maven Central: MCP server](https://img.shields.io/maven-central/v/io.github.dbuedenbender/swingpilot?label=maven-central%20(MCP%20server))](https://central.sonatype.com/artifact/io.github.dbuedenbender/swingpilot)
[![Maven Central: Maven plugin](https://img.shields.io/maven-central/v/io.github.dbuedenbender/swingpilot-maven-plugin?label=maven-central%20(Maven%20plugin))](https://central.sonatype.com/artifact/io.github.dbuedenbender/swingpilot-maven-plugin)

<a href="https://cdn.jsdelivr.net/gh/dbuedenbender/swingpilot@main/docs/media/swingpilot-demo.mp4"><img src="docs/media/swingpilot-demo-preview.webp" alt="SwingPilot demo: an AI agent fills and saves a customer form and marks an order as shipped in a running Swing app on Java 7" width="880"></a>

*Demo: the agent turns plain-language requests into `swing_*` calls against the demo app on Java 7. It fills and
saves a customer, marks an order as shipped and shows the table diff. Looping 30-second preview;
[full demo with setup, dialogs, deny list and replay (1:09)](https://cdn.jsdelivr.net/gh/dbuedenbender/swingpilot@main/docs/media/swingpilot-demo.mp4).*

**Let an AI agent use your Java desktop application the way your users do.**

SwingPilot connects Claude Code, Claude Desktop or any other MCP client to a running Swing application. The agent
sees the windows, reads fields, tables and dialogs, clicks, types, picks values from lookups and checks the
result. Everything it does can be recorded as a plan and replayed later, by you, by a colleague or by CI.

Your application stays as it is. You add one JVM option, `-javaagent:swingpilot-agent.jar=port=8766`, and
start it as usual. There is no source change, no rebuild and no new framework, and the agent runs on Java 7.

**Start here:** [Latest release](https://github.com/dbuedenbender/swingpilot/releases/latest) ·
[Quick start](#quick-start) ·
[Try the demo](docs/getting-started.md#try-it-with-the-demo) ·
[Maven Central](https://central.sonatype.com/artifact/io.github.dbuedenbender/swingpilot-agent) ·
[Use with Claude](docs/use-with-claude.md) ·
[Security model](SECURITY.md)

The version numbers on this page name 0.3.0, the latest release. What needs the unreleased 0.4.0 is marked
*from 0.4.0*; builds from `main` report `0.4.0-SNAPSHOT`.

## What you can do with it

- **Build a GUI feature and let the agent test it.** It starts the app, enters data, reads the error dialog and
  checks the table.
- **Turn a manual test into an automated one.** Record a workflow once and replay the plan in CI, with a JUnit
  report.
- **Explore, document and debug screens you did not write.** Controls are found by label, text or tooltip, even
  when no component has a name.

More examples, and why it works on old applications: [What SwingPilot is good for](docs/use-cases.md).

## Quick start

You need the [latest release](https://github.com/dbuedenbender/swingpilot/releases/latest), unpacked, and a test
system. The application needs Java 7 or newer, the MCP server Java 11 or newer.

**1. Start your application with the agent, read-only.**

Windows:

```bat
java -javaagent:C:\SwingPilot\swingpilot-agent.jar=port=8766 -Dswingpilot.readonly=true ... your.Main
```

Linux and macOS:

```sh
java -javaagent:/opt/swingpilot/swingpilot-agent.jar=port=8766 -Dswingpilot.readonly=true ... your.Main
```

**2. Register the MCP server.** Point it at a Java 11+ executable if the `java` on the `PATH` is older.

Windows:

```bat
scripts\install-claude-code.cmd -Java C:\path\to\jdk-11\bin\java.exe
```

Linux and macOS:

```sh
scripts/install-claude-code.sh --java /path/to/jdk-11/bin/java
```

For Claude Desktop use `install-claude-desktop` with the same options. There is also a
[Claude Code plugin and a Claude Desktop extension](docs/use-with-claude.md), a
[JBang entry and setups for other MCP clients](docs/use-with-other-clients.md).

**3. Check the lock, then ask.** Ask the agent: *"Call swing_health. Is readonly true? Then describe the main window
and its menus."* Go on only when `swing_health` reports `readonly: true`.

The agent and the MCP server find each other through a token file in your user profile. To try all of this without
your own application, use the [demo](docs/getting-started.md#try-it-with-the-demo). To start the endpoint from your
own code instead, see [Connect your own application](docs/getting-started.md#connect-your-own-application).

## Safety in short

> SwingPilot is a development and test tool, not an unattended remote-control service for production systems.

- The endpoint listens on `127.0.0.1` only and needs a token.
- Before you allow actions, turn on `swingpilot.strictSelectors`, a deny list (`swingpilot.deny`) for buttons with
  real-world effects such as printing or posting (and screens that must not be opened), and the audit log
  (`swingpilot.auditFile`).
- Closing windows and file access outside the working directory are off by default.
- *From 0.4.0:* Hot reload has its own permission (`swingpilot.hotreload`, off by default and rejected in read-only mode) and
  only loads classes from the configured class folders (`swingpilot.hotreloadFolders`), or from the output
  folders of all Maven reactor modules when started with `swingpilot:run`/`swingpilot:replay` (including sibling
  modules found through the parent POM, with the used folders printed and duplicate classes reported). It snapshots loaded
  classes in the background, detects real changes by method (ignoring line numbers and constant pool order) and
  `swing_hot_reload` applies changed method bodies in one step. On a standard JVM it rejects new methods, fields
  or lambdas as structural changes before anything is applied; on JetBrains Runtime with
  `-XX:+AllowEnhancedClassRedefinition` it applies them (`structuralChanges: true` in `swing_health`), except that
  static initialisers do not run again. It rebuilds affected open screens automatically (`mode=automatic`,
  `never` or `all`), leaving other screens and their input alone; listeners registered outside a rebuilt screen
  may be registered twice. A structural rejection offers a confirmed restart of an application started with
  `swing_launch_app` that waits until ready and replays an explicitly marked return plan (`"returnPlan": true`),
  stopping at the first failure and reporting the current screen; restarting loses unsaved input.
- *From 0.4.0:* Attaching to a running JVM, launching and stopping applications, Spring context and bean discovery,
  opening screens, drag and drop, `mode=user` mouse input, the wait-before-action check and the updated screen in
  each action answer (`view=changes`, `full` or `none`) are also available;
  see [Configuration](docs/configuration.md), [Tools](docs/tools.md) and [Actions](docs/actions.md).
- An invalid switch or deny pattern keeps the endpoint from starting. Your application starts anyway.
- When an action answers `pending`, `EDT_TIMEOUT` or an unknown result, do not repeat it blindly; see
  [When an action does not simply answer done](docs/actions.md#when-an-action-does-not-simply-answer-done).

The step-by-step path is in [Getting started](docs/getting-started.md#adopt-it-step-by-step), the threat model in
[SECURITY.md](SECURITY.md).

## How it fits together

```
Agent (Claude Code, Claude Desktop ...)
   |  MCP (stdio, JSON-RPC)
   v
swingpilot.jar            MCP server, separate process, Java 11+
   |  HTTP on 127.0.0.1, token
   v
swingpilot-agent.jar      inside the Swing app, Java 7+, no dependencies
   |  event dispatch thread
   v
Swing components
```

The MCP server runs outside your application. If it or the AI client stops, the application keeps running, and
the application itself gains no dependency on any AI vendor.

*From 0.4.0:* Projects built with Maven can add one `swingpilot-maven-plugin` entry and run `mvn swingpilot:run` to compile
and start the application with the agent, or `mvn swingpilot:help` to list the goals and parameters. The plugin
starts read-only by default (`readonly=true` in `swing_health`); `readonly=false`, `deny`, `strictSelectors`,
`hotreload`, `hotreloadFolders` and `auditFile` can be put in the POM so the rules apply to the whole team, and
invalid values stop the build before the application starts. With `hotreload=true` it passes the Maven reactor
class folders to the agent automatically, including sibling modules when only the main module is started;
`hotreloadFolders` overrides that for other build tools and special layouts. The application can run on its own JDK through `javaHome` / `-Dswingpilot.javaHome` or
a Maven toolchain, so Maven on a newer Java can start a Java 7 app. `mvn swingpilot:replay` (default phase
`integration-test`, requires an explicit `<readonly>false</readonly>`) starts the application, waits for the
endpoint, replays the configured plans from environment or file variables without printing their values, writes
a JUnit report and failure screenshots for each plan, always stops the application and fails `verify` on a failed
plan. `mvn swingpilot:setup` copies the bundled MCP server to a fixed per-user
folder and configures Claude Code, Claude Desktop, Cursor, Codex and OpenCode after showing the changes for
confirmation; `mvn swingpilot:uninstall` removes exactly what setup added while keeping other MCP servers and
settings. The plugin is compiled for Java 8 and bundles the matching agent and MCP server versions; a single app
started this way is found by the MCP server without a port or token setting. See
[Maven plugin](docs/maven-plugin.md).

## Status

0.3.0 (2026-12-29) addresses table rows by content, clicks into cells, opens lookup editors, diffs table rows,
reports late dialogs and their default button, and requires a token by default. 0.2.0 added SSH stdio remote
access, an optional audit log and safer defaults. Contract tests run over HTTP against the demo on a real Java 7
JVM. The next release, 0.4.0, is on `main` as `0.4.0-SNAPSHOT` and is not published yet; it adds attaching to
running JVMs, launching and stopping apps, hot reload, Spring context/bean discovery and screen opening, drag and
drop, user-mode mouse input and the Maven plugin. Known limitations are listed in [CHANGELOG.md](CHANGELOG.md).

[FxPilot](https://github.com/dbuedenbender/fxpilot) does the same for JavaFX. Both are plain Java under the
Apache License 2.0, with no runtime dependencies in the agent.

## Documentation

| Use it | Reference | Project |
|---|---|---|
| [Getting started](docs/getting-started.md) | [Tools](docs/tools.md) | [Architecture](docs/architecture.md) |
| [What it is good for](docs/use-cases.md) | [Selectors](docs/selectors.md) | [Build from source](docs/building.md) |
| [Use with Claude](docs/use-with-claude.md) | [Actions, dialogs and tables](docs/actions.md) | [JDK 11 toolchain](docs/build-toolchain.md) |
| [Other MCP clients](docs/use-with-other-clients.md) | [Configuration](docs/configuration.md) | [Compatibility](docs/compatibility.md) |
| [Remote access over SSH](docs/remote-access.md) | [HTTP API](docs/http-api.md) | [Versioning](docs/versioning.md) |
| [Troubleshooting](docs/troubleshooting.md) | [Security](SECURITY.md) | [Maven plugin](docs/maven-plugin.md), [Release](docs/release.md), [Maven Central](docs/maven-central.md) |

Help: [Support](SUPPORT.md), [Code of Conduct](CODE_OF_CONDUCT.md), [Contributing](CONTRIBUTING.md).

## License

Apache License 2.0. Parts are derived from FxPilot 1.1.1; see [NOTICE](NOTICE).
