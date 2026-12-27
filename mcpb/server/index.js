#!/usr/bin/env node
/*
 * SwingPilot MCPB launcher: starts the SwingPilot MCP server from the jar bundled next to this script.
 * Claude Desktop provides Node; the Java 11+ runtime comes from the user's machine (SWINGPILOT_JAVA or java on PATH).
 */
"use strict";

const { spawn } = require("node:child_process");
const fs = require("node:fs");
const path = require("node:path");

const env = { ...process.env };
for (const name of Object.keys(env)) {
  // an empty setting means "use the default of the server"
  if (name.startsWith("SWINGPILOT_") && (!env[name].trim() || env[name].startsWith("${user_config."))) {
    delete env[name];
  }
}
const jar = env.SWINGPILOT_JAR || path.join(__dirname, "..", "swingpilot.jar");
const java = env.SWINGPILOT_JAVA || "java";

if (!fs.existsSync(jar)) {
  console.error("[swingpilot] missing " + jar + (env.SWINGPILOT_JAR ? " (SWINGPILOT_JAR)" : "; the bundle is incomplete"));
  process.exit(1);
}

// Windows looks for "java" in the working directory before PATH; a java.exe in a checkout must not be started
process.env.NoDefaultCurrentDirectoryInExePath = "1";
const child = spawn(java, ["-jar", jar], { stdio: "inherit", windowsHide: true, env });

child.on("error", (error) => {
  if (error.code === "ENOENT") {
    console.error("[swingpilot] cannot start '" + java + "'. Install Java 11 or newer, put java on PATH, " +
      "or set the Java executable in the SwingPilot extension settings.");
  } else {
    console.error("[swingpilot] cannot start Java: " + error.message);
  }
  process.exit(1);
});

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.on(signal, () => child.kill(signal));
}

child.on("exit", (code) => process.exit(code === null ? 1 : code));
