---
name: verify
description: Verify changes to the SwingPilot agent or MCP server against the running demo application. Use after changing swingpilot-agent, swingpilot-mcp or examples/swing-demo, when unit tests are not enough.
---

# Build

Needs a JDK 11 to 19 (`JAVA_HOME`); newer JDKs cannot compile the Java 7 agent.

    ./mvnw -q -DskipTests package

Results: `swingpilot-agent/target/swingpilot-agent.jar`, `swingpilot-mcp/target/swingpilot.jar` and
`examples/swing-demo/target/swing-demo.jar`. A running MCP server locks its jar on Windows; stop it first.

# Start the demo

The demo opens a window, so it needs a desktop or Xvfb (`xvfb-run -a`). Do not start it while window tests run: both
compete for the focus. Pick a free port, not 8766 (a real application may listen there) and not 8767 (SwingSet3
example).

    java -javaagent:swingpilot-agent/target/swingpilot-agent.jar=port=18790,token=verify \
         -jar examples/swing-demo/target/swing-demo.jar

Run it in the background and keep its process id. Always pass a token; without one the agent writes a token file into
the user profile. The agent must also work on Java 7: use a Java 7 or 8 runtime for this command if there is one.

# Check

    curl -s -H "X-SwingPilot-Token: verify" http://127.0.0.1:18790/health

`/health` must answer with the window title of the demo. Without the header it must answer 401. Then replay the plans:

    export SWINGPILOT_TOKEN=verify SWINGPILOT_URL=http://127.0.0.1:18790
    java -jar swingpilot-mcp/target/swingpilot.jar --replay examples/plans/demo-save.json --port 18790 --delay 0 --var password=verify
    java -jar swingpilot-mcp/target/swingpilot.jar --replay examples/plans/demo-orders.json --port 18790 --delay 0

Both must exit with 0. Then drive the change itself: call the changed operation with `curl` or through the MCP server,
and look at a `/screenshot` when something visible changed.

# Stop

Kill the demo by the process id you kept. Do not kill all `java` processes; IDEs, builds and other applications use them.
