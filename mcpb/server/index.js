#!/usr/bin/env node
/*
 * SwingPilot MCPB launcher: starts the SwingPilot MCP server from the jar bundled next to this script.
 * Node is shipped with Claude; the Java 11+ runtime comes from the user's machine (SWINGPILOT_JAVA or java on PATH).
 */
"use strict";

const { spawn } = require("node:child_process");
const fs = require("node:fs");
const path = require("node:path");

const jar = process.env.SWINGPILOT_JAR || path.join(__dirname, "..", "swingpilot.jar");
const java = process.env.SWINGPILOT_JAVA || "java";

if (!fs.existsSync(jar)) {
  console.error("[swingpilot] missing " + jar + "; the MCPB bundle is incomplete");
  process.exit(1);
}

const child = spawn(java, ["-jar", jar], { stdio: "inherit", windowsHide: true });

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
  process.on(signal, () => {
    try {
      child.kill(signal);
    } catch (ignored) {
      // the child is already gone
    }
  });
}

child.on("exit", (code, signal) => {
  process.exit(code === null ? (signal ? 1 : 0) : code);
});
