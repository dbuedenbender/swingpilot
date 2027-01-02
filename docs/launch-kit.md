# Launch kit

Copy-paste drafts for announcing SwingPilot 0.3.0. Adjust the personal story and numbers before posting; keep the
technical claims aligned with the repository.

## One-line pitch

> SwingPilot makes any Java Swing app — including legacy Java 7 applications — controllable by AI agents through
> MCP. No source changes, no rebuild: one JVM flag exposes the UI securely on localhost.

## Show HN

**Title:** Show HN: SwingPilot – let AI agents inspect, test and develop Java Swing apps

**Body:**

Most browser and Electron apps already have an agent-friendly automation story. The Java Swing apps that still run
a lot of back-office work usually do not — especially the ones that are ten or fifteen years old and still compile
for Java 7.

SwingPilot is a small Java agent plus a local MCP server. You start your existing app with
`-javaagent:swingpilot-agent.jar=port=8766,token=auto`, and an agent such as Claude Code can then read the windows,
find fields by label/text/tooltip even when nobody called `setName()`, click, type, answer dialogs, inspect tables
and take screenshots. It talks to the app over loopback HTTP with a random token by default; read-only mode, a deny
list, operator notes and an optional audit log are built in.

The part I use most is turning a session into a repeatable test: record the steps as a plan, replay them in CI with
`java -jar swingpilot.jar --replay plan.json`. It also exposes fixtures for Java 7 tables, LOV/lookup editors and
modal dialogs, because those were the places our own legacy app kept breaking.

It is Apache-2.0, the agent has no dependencies and runs on Java 7+ while the MCP server needs Java 11+. Demo video
and Maven Central links are in the README. I would love feedback from people who maintain long-lived Swing apps:
what would you need before letting an agent near your UI?

## Reddit r/java

**Title:** SwingPilot: making legacy Java Swing apps usable by AI agents through MCP

**Body:**

I have been working on a way to let coding agents operate and verify real Swing applications without rewriting
them as web apps or introducing a heavy UI-test framework.

SwingPilot is a Java agent (`-javaagent:...`) plus a local MCP server. The agent works on Java 7+ and attaches to
the existing Swing UI; the MCP server runs on Java 11+ and exposes tools like `swing_get_view`, `swing_find`,
`swing_click`, `swing_set_text`, `swing_table` and `swing_record_start`/`swing_replay` to Claude Code, Claude
Desktop or any MCP client.

A few details that matter for older apps:

- controls can be found by label, text, tooltip, accessible data or component name, not only `setName()`
- table rows are addressed by content (`row=Code=SP01`) so sorting does not break an edit
- pending modal dialogs and dialogs opened later via `invokeLater` (`settleMs`) are reported back to the agent
- localhost-only endpoint with token by default, read-only mode, deny list, notes and optional audit log

It is Apache-2.0 and published on Maven Central (`io.github.dbuedenbender:swingpilot-agent` and
`io.github.dbuedenbender:swingpilot`). The README has a 5-minute demo and a 1-minute video. Feedback from anyone
working with long-lived Swing applications is very welcome.

## LinkedIn (English)

Every company has a Java Swing application that still runs the business — and very few people who know every
screen by heart.

SwingPilot makes those applications operable and testable by AI agents without changing the source code or rebuilding:

- start the app with `-javaagent:swingpilot-agent.jar=port=8766,token=auto`
- connect Claude Code, Claude Desktop or any MCP client to the local MCP server
- let the agent read fields, tables and dialogs, perform a workflow, and record it as a replayable test plan
- start read-only with a deny list, operator notes and an optional audit log

The agent runs on Java 7+, so legacy applications are first-class citizens. The first 5-minute demo and Maven
Central coordinates are in the repository: https://github.com/dbuedenbender/swingpilot

If you maintain or modernise a Swing application, I would be very interested in your feedback: which workflows
would you automate first?

## LinkedIn (Deutsch)

Viele Unternehmen haben eine Java-Swing-Anwendung, die seit Jahren die Kernprozesse trägt – und kaum jemand kennt
noch jeden Dialog auswendig.

SwingPilot macht solche Anwendungen für KI-Agenten bedien- und testbar, ohne Quellcodeänderung oder Rebuild:

- App starten mit `-javaagent:swingpilot-agent.jar=port=8766,token=auto`
- Claude Code, Claude Desktop oder einen beliebigen MCP-Client mit dem lokalen MCP-Server verbinden
- Agent liest Felder, Tabellen und Dialoge, führt Abläufe aus und zeichnet sie als wiederholbaren Testplan auf
- sicher starten: Read-only-Modus, Deny-List, Operator-Hinweise und optionales Audit-Log

Der Agent läuft auf Java 7+ und ist damit auch für Legacy-Anwendungen geeignet. Demo, Quickstart und Maven-Central-
Koordinaten stehen im Repository: https://github.com/dbuedenbender/swingpilot

Wenn Sie eine Swing-Anwendung betreuen oder modernisieren: Welchen Ablauf würden Sie zuerst automatisieren?

## dev.to / Blog outline

1. **The problem:** legacy Swing apps have no agent-visible UI and brittle test automation.
2. **The approach:** Java agent inside the app, local MCP server outside, loopback HTTP + token.
3. **Demo:** embed the preview GIF; walk through `swing_health` → `swing_get_view` → `swing_table` → record/replay.
4. **Legacy details:** label/text/tooltip selectors, content-addressed table rows, pending dialogs.
5. **Safety:** read-only, deny list, notes, audit log, dangerous and hot reload off by default.
6. **Try it:** Maven Central coordinates, Claude Code plugin, 5-minute demo link.
7. **Call to action:** ask for feedback and real-world workflows.

## Posting checklist

- [ ] Include the demo preview or a fresh 30-second GIF.
- [ ] Link directly to https://github.com/dbuedenbender/swingpilot and the Maven Central badges.
- [ ] Reply to questions about security with the concrete defaults (loopback, token, read-only, deny, audit).
- [ ] Ask for specific feedback rather than only stars: "Which legacy workflow would you automate first?"
- [ ] Track results (views, clicks, stars, issues) in a simple sheet for the next iteration.
