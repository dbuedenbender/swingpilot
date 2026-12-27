#!/usr/bin/env node
/*
 * SwingPilot Claude Code plugin launcher.
 *
 * The SwingPilot MCP server is a Java jar. This launcher downloads the pinned jar from its GitHub release once,
 * verifies its SHA-256, caches it in the plugin's data directory and starts it with Java 11+.
 * Set SWINGPILOT_JAR to start a local jar instead; nothing is downloaded then.
 */
"use strict";

const { spawn } = require("node:child_process");
const crypto = require("node:crypto");
const fs = require("node:fs");
const http = require("node:http");
const https = require("node:https");
const os = require("node:os");
const path = require("node:path");
const { pipeline } = require("node:stream");

// scripts/pin-release updates both values together with the launcher scripts
const VERSION = "0.2.0";
const SHA256 = "1100352fcc4ae1b24e68bac2836071b599ba4f490d3ea90b264a8e92cee6b2ad";
// not named URL: that would hide the global URL class, which the redirect of a GitHub release needs
const JAR_URL = "https://github.com/dbuedenbender/swingpilot/releases/download/v" + VERSION + "/swingpilot.jar";
const DOWNLOAD_TIMEOUT_MS = 30000;
const MAX_REDIRECTS = 5;
const STALE_DOWNLOAD_MS = 60 * 60 * 1000;

/** Drops SWINGPILOT_* variables whose plugin setting is empty, so the server uses its defaults. */
function cleanEnv(env) {
  const result = { ...env };
  for (const name of Object.keys(result)) {
    if (name.startsWith("SWINGPILOT_") && (!result[name].trim() || result[name].startsWith("${user_config."))) {
      delete result[name];
    }
  }
  return result;
}

/**
 * Without a directory from Claude Code, the one that scripts/swingpilot-mcp uses. Not the temp directory: where users
 * share it, another one could create the directory first and replace the jar.
 */
function dataDir(env, platform = process.platform) {
  let base = env.CLAUDE_PLUGIN_DATA;
  if (!base) {
    base = platform === "win32"
      ? path.join(env.LOCALAPPDATA || path.join(os.homedir(), "AppData", "Local"), "SwingPilot")
      : path.join(env.XDG_CACHE_HOME || path.join(os.homedir(), ".cache"), "swingpilot");
  }
  fs.mkdirSync(base, { recursive: true, mode: 0o700 });
  return base;
}

function sha256(file) {
  return crypto.createHash("sha256").update(fs.readFileSync(file)).digest("hex");
}

/** Target of a redirect; a download that started with HTTPS must not continue without it. */
function redirectTarget(location, from) {
  const next = new URL(location, from);
  if (next.protocol !== "https:" && new URL(from).protocol === "https:") {
    throw new Error("refusing the redirect from " + from + " to " + next.protocol + "//" + next.host);
  }
  return next.toString();
}

/** Resolves with the response of the final URL. */
function open(url, redirects, timeoutMs) {
  return new Promise((resolve, reject) => {
    let body = null;
    const client = new URL(url).protocol === "https:" ? https : http;
    const request = client.get(url, (response) => {
      const location = response.headers.location;
      if (response.statusCode >= 300 && response.statusCode < 400 && location) {
        response.resume();
        if (redirects <= 0) {
          reject(new Error("too many redirects, last one from " + url));
          return;
        }
        try {
          open(redirectTarget(location, url), redirects - 1, timeoutMs).then(resolve, reject);
        } catch (error) {
          reject(error);
        }
        return;
      }
      if (response.statusCode !== 200) {
        response.resume();
        reject(new Error("HTTP " + response.statusCode + " for " + url));
        return;
      }
      body = response;
      resolve(response);
    });
    // the timeout covers silence on the socket, before and during the transfer
    request.setTimeout(timeoutMs, () => (body || request).destroy(new Error("timed out")));
    request.on("error", (error) => reject(new Error("download failed for " + url + ": " + error.message)));
  });
}

async function download(url, file, timeoutMs) {
  const response = await open(url, MAX_REDIRECTS, timeoutMs);
  await new Promise((resolve, reject) => {
    // pipeline also fails when the connection closes before the whole body has arrived
    pipeline(response, fs.createWriteStream(file, { mode: 0o600, flags: "wx" }),
      (error) => (error ? reject(new Error("download failed for " + url + ": " + error.message)) : resolve()));
  });
}

function isVerified(jar, expected) {
  return fs.existsSync(jar) && sha256(jar) === expected;
}

/** A launcher killed during the download leaves its partial file; recent ones may belong to a running download. */
function removeStaleDownloads(dir) {
  for (const name of fs.readdirSync(dir)) {
    if (/^swingpilot-.+\.jar\.download-/.test(name)) {
      const file = path.join(dir, name);
      try {
        if (Date.now() - fs.statSync(file).mtimeMs > STALE_DOWNLOAD_MS) {
          fs.rmSync(file, { force: true });
        }
      } catch (ignored) {
        // another launcher has removed it or still uses it
      }
    }
  }
}

/** Path of the verified jar. A file whose checksum does not match never gets the name of the cached jar. */
async function ensureJar({ dir, url = JAR_URL, expected = SHA256, timeoutMs = DOWNLOAD_TIMEOUT_MS }) {
  removeStaleDownloads(dir);
  const jar = path.join(dir, "swingpilot-" + VERSION + ".jar");
  if (isVerified(jar, expected)) {
    return jar;
  }
  const temp = jar + ".download-" + process.pid + "-" + crypto.randomBytes(6).toString("hex");
  console.error("[swingpilot] downloading " + url);
  try {
    await download(url, temp, timeoutMs);
    const actual = sha256(temp);
    if (actual !== expected) {
      throw new Error("SHA-256 mismatch for " + url + ": expected " + expected + ", got " + actual);
    }
    try {
      fs.renameSync(temp, jar);
    } catch (error) {
      // on Windows a jar that a second session has just installed and started cannot be replaced
      if (!isVerified(jar, expected)) {
        throw error;
      }
    }
  } finally {
    fs.rmSync(temp, { force: true });
  }
  return jar;
}

function start(jar, env) {
  const java = env.SWINGPILOT_JAVA || "java";
  // Windows looks for "java" in the working directory before PATH; a java.exe in a checkout must not be started
  process.env.NoDefaultCurrentDirectoryInExePath = "1";
  const child = spawn(java, ["-jar", jar], { stdio: "inherit", windowsHide: true, env });
  child.on("error", (error) => {
    if (error.code === "ENOENT") {
      console.error("[swingpilot] cannot start '" + java + "'. Install Java 11 or newer, put java on PATH, " +
        "or set the Java executable in the SwingPilot plugin settings.");
    } else {
      console.error("[swingpilot] cannot start Java: " + error.message);
    }
    process.exit(1);
  });
  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.on(signal, () => child.kill(signal));
  }
  child.on("exit", (code) => process.exit(code === null ? 1 : code));
}

async function main() {
  const env = cleanEnv(process.env);
  const local = env.SWINGPILOT_JAR;
  if (local && !fs.existsSync(local)) {
    throw new Error("SWINGPILOT_JAR does not exist: " + local);
  }
  start(local || await ensureJar({ dir: dataDir(env) }), env);
}

if (require.main === module) {
  main().catch((error) => {
    console.error("[swingpilot] " + error.message);
    process.exit(1);
  });
}

module.exports = { cleanEnv, dataDir, ensureJar, redirectTarget };
