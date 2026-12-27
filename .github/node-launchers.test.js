/*
 * Tests for the Node launchers of the Claude Code plugin and the MCPB bundle:
 *   node --test .github/node-launchers.test.js
 * Downloads run against a local HTTP server. With SWINGPILOT_TEST_JAR=<swingpilot.jar> the launchers also start
 * that jar with the java on PATH (or SWINGPILOT_TEST_JAVA), otherwise those two tests are skipped.
 */
"use strict";

const assert = require("node:assert/strict");
const { fork, spawnSync } = require("node:child_process");
const crypto = require("node:crypto");
const fs = require("node:fs");
const http = require("node:http");
const os = require("node:os");
const path = require("node:path");
const { after, before, beforeEach, test } = require("node:test");

const PLUGIN = path.join(__dirname, "..", "plugins", "swingpilot", "server", "index.js");
const MCPB = path.join(__dirname, "..", "mcpb", "server", "index.js");
const { cleanEnv, dataDir, ensureJar, redirectTarget } = require(PLUGIN);

if (process.argv[2] === "download") {
  // child process of the test that kills a download
  ensureJar({ dir: process.argv[3], url: process.argv[4] }).catch(() => process.exit(1));
  return;
}

const BODY = crypto.randomBytes(200000);
const HASH = crypto.createHash("sha256").update(BODY).digest("hex");
const TEST_JAR = process.env.SWINGPILOT_TEST_JAR;

let server;
let base;
let dir;
let requests;
const work = fs.mkdtempSync(path.join(os.tmpdir(), "swingpilot-launcher-test-"));

before(async () => {
  server = http.createServer((request, response) => {
    requests.push(request.url);
    switch (request.url) {
      case "/jar":
        response.writeHead(200, { "Content-Length": BODY.length });
        response.end(BODY);
        break;
      case "/absolute":
        response.writeHead(302, { Location: base + "/jar?signature=a%2Fb" });
        response.end("moved");
        break;
      case "/jar?signature=a%2Fb":
        response.writeHead(200, { "Content-Length": BODY.length });
        response.end(BODY);
        break;
      case "/relative":
        response.writeHead(302, { Location: "jar" });
        response.end();
        break;
      case "/loop":
        response.writeHead(302, { Location: "/loop" });
        response.end();
        break;
      case "/interrupted":
        response.writeHead(200, { "Content-Length": BODY.length });
        response.write(BODY.subarray(0, 50000), () => response.destroy());
        break;
      case "/stalled":
        response.writeHead(200, { "Content-Length": BODY.length });
        response.write(BODY.subarray(0, 50000));
        break;
      default:
        response.writeHead(404);
        response.end("not found");
    }
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  base = "http://127.0.0.1:" + server.address().port;
});

after(() => {
  server.closeAllConnections();
  server.close();
  fs.rmSync(work, { recursive: true, force: true });
});

beforeEach(() => {
  requests = [];
  dir = fs.mkdtempSync(path.join(work, "data-"));
});

const fetchJar = (route, options = {}) => ensureJar({ dir, url: base + route, expected: HASH, ...options });

async function assertRejectedWithoutTrace(promise, message) {
  await assert.rejects(promise, message);
  assert.deepEqual(fs.readdirSync(dir), [], "a failed download must leave nothing in the cache");
}

test("without a directory from Claude Code the jar stays out of the shared temp directory", () => {
  const cache = path.join(dir, "cache");
  assert.equal(dataDir({ XDG_CACHE_HOME: cache }, "linux"), path.join(cache, "swingpilot"));
  assert.equal(dataDir({ LOCALAPPDATA: cache }, "win32"), path.join(cache, "SwingPilot"));
  assert.equal(dataDir({ CLAUDE_PLUGIN_DATA: cache }, "linux"), cache);
  assert.ok(fs.statSync(cache).isDirectory());
});

test("downloads once and starts from the cache afterwards", async () => {
  const jar = await fetchJar("/jar");
  assert.deepEqual(fs.readFileSync(jar), BODY);
  assert.deepEqual(fs.readdirSync(dir), [path.basename(jar)]);
  assert.equal(await fetchJar("/jar"), jar);
  assert.deepEqual(requests, ["/jar"]);
});

test("follows an absolute redirect, as GitHub releases answer", async () => {
  assert.deepEqual(fs.readFileSync(await fetchJar("/absolute")), BODY);
  assert.deepEqual(requests, ["/absolute", "/jar?signature=a%2Fb"]);
});

test("follows a relative redirect", async () => {
  assert.deepEqual(fs.readFileSync(await fetchJar("/relative")), BODY);
});

test("gives up on a redirect loop", async () => {
  await assertRejectedWithoutTrace(fetchJar("/loop"), /too many redirects/);
  assert.equal(requests.length, 6);
});

test("a redirect must not leave HTTPS", () => {
  assert.throws(() => redirectTarget("http://example.org/jar", "https://github.com/x"), /refusing the redirect/);
  assert.equal(redirectTarget("https://example.org/jar", "https://github.com/x"), "https://example.org/jar");
  assert.equal(redirectTarget("/y", "https://github.com/x"), "https://github.com/y");
});

test("rejects a jar with another checksum", async () => {
  await assertRejectedWithoutTrace(fetchJar("/jar", { expected: "0".repeat(64) }), /SHA-256 mismatch/);
});

test("rejects an interrupted download", async () => {
  await assertRejectedWithoutTrace(fetchJar("/interrupted"), /download failed/);
});

test("rejects a download that stalls", async () => {
  await assertRejectedWithoutTrace(fetchJar("/stalled", { timeoutMs: 300 }), /timed out/);
});

test("rejects an HTTP error", async () => {
  await assertRejectedWithoutTrace(fetchJar("/missing"), /HTTP 404/);
});

test("replaces a cached jar that was changed", async () => {
  const jar = await fetchJar("/jar");
  fs.writeFileSync(jar, "tampered");
  assert.deepEqual(fs.readFileSync(await fetchJar("/jar")), BODY);
  fs.writeFileSync(jar, "tampered");
  await assert.rejects(fetchJar("/interrupted"));
  assert.equal(fs.readFileSync(jar, "utf8"), "tampered", "a changed jar is never returned, only left behind");
});

test("parallel first starts both get the verified jar", async () => {
  const jars = await Promise.all([fetchJar("/jar"), fetchJar("/absolute"), fetchJar("/relative")]);
  assert.equal(new Set(jars).size, 1);
  assert.deepEqual(fs.readFileSync(jars[0]), BODY);
  assert.equal(fs.readdirSync(dir).length, 1);
});

test("the partial file of a killed download is removed by a later start", async () => {
  const child = fork(__filename, ["download", dir, base + "/stalled"], { silent: true, execArgv: [] });
  const exited = new Promise((resolve) => child.on("exit", resolve));
  while (!fs.readdirSync(dir).length) {
    assert.equal(child.exitCode, null, "the download ended early");
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  child.kill("SIGKILL");
  await exited;
  const [partial] = fs.readdirSync(dir);
  const jar = await fetchJar("/jar");
  assert.deepEqual(fs.readdirSync(dir).sort(), [path.basename(jar), partial].sort(), "a recent file may still be in use");
  fs.utimesSync(path.join(dir, partial), 1, 1);
  await fetchJar("/jar");
  assert.deepEqual(fs.readdirSync(dir), [path.basename(jar)]);
});

test("empty settings are not passed on", () => {
  assert.deepEqual(
    cleanEnv({ SWINGPILOT_TOKEN: "", SWINGPILOT_JAR: "${user_config.swingpilot_jar}", SWINGPILOT_TOOLS: "all", OTHER: "" }),
    { SWINGPILOT_TOOLS: "all", OTHER: "" });
});

function launch(script, env, input) {
  return spawnSync(process.execPath, [script], {
    env: { ...process.env, SWINGPILOT_JAR: "", SWINGPILOT_JAVA: "", CLAUDE_PLUGIN_DATA: dir, ...env },
    input,
    encoding: "utf8",
    timeout: 60000,
  });
}

for (const [name, script] of [["plugin", PLUGIN], ["MCPB", MCPB]]) {
  test(name + " launcher: a missing local jar is an error, not a download", () => {
    const result = launch(script, { SWINGPILOT_JAR: path.join(dir, "none.jar") });
    assert.equal(result.status, 1);
    assert.match(result.stderr, /none\.jar/);
    assert.equal(result.stdout, "");
  });

  test(name + " launcher: a missing Java is explained on stderr", () => {
    const jar = path.join(dir, "local.jar");
    fs.writeFileSync(jar, "");
    const result = launch(script, { SWINGPILOT_JAR: jar, SWINGPILOT_JAVA: path.join(dir, "no-java") });
    assert.equal(result.status, 1);
    assert.match(result.stderr, /Install Java 11 or newer/);
    assert.equal(result.stdout, "");
  });

  test(name + " launcher: java is not taken from the working directory", { skip: process.platform !== "win32" }, () => {
    fs.copyFileSync(process.execPath, path.join(dir, "java.exe")); // Node stands in for a planted java.exe
    const jar = path.join(dir, "local.jar");
    fs.writeFileSync(jar, "");
    const env = { ...process.env, SWINGPILOT_JAR: jar, SWINGPILOT_JAVA: "" };
    for (const key of Object.keys(env)) {
      if (key.toLowerCase() === "nodefaultcurrentdirectoryinexepath") {
        delete env[key];
      }
    }
    const result = spawnSync(process.execPath, [script], { cwd: dir, env, encoding: "utf8", timeout: 60000 });
    assert.equal(result.error, undefined);
    assert.doesNotMatch(result.stderr, /bad option: -jar/, "java.exe of the working directory was started");
  });

  test(name + " launcher: the MCP server answers over stdio", { skip: !TEST_JAR && "SWINGPILOT_TEST_JAR is not set" }, () => {
    const input = [
      { jsonrpc: "2.0", id: 1, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {} } },
      { jsonrpc: "2.0", method: "notifications/initialized" },
      { jsonrpc: "2.0", id: 2, method: "tools/list" },
    ].map((message) => JSON.stringify(message) + "\n").join("");
    const result = launch(script, { SWINGPILOT_JAR: TEST_JAR, SWINGPILOT_JAVA: process.env.SWINGPILOT_TEST_JAVA || "" }, input);
    assert.equal(result.status, 0, result.stderr);
    const replies = result.stdout.trim().split(/\r?\n/).map((line) => JSON.parse(line));
    assert.equal(replies.length, 2);
    assert.equal(replies[0].result.serverInfo.name, "swingpilot");
    assert.ok(replies[1].result.tools.some((tool) => tool.name === "swing_health"));
  });
}
