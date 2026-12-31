#!/usr/bin/env sh
# Registers the SwingPilot MCP server in the Claude Desktop configuration on Linux and macOS. Other servers and
# settings are kept and the previous file is saved as <config>.bak.
#   sh scripts/install-claude-desktop.sh [--java /path/to/jdk-11/bin/java] [--config-path <file>] ...
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
HAS_CONFIG_PATH=1
. "$SCRIPT_DIR/install-common.sh"

usage() {
    echo "Usage: install-claude-desktop.sh [options]"
    common_options
    echo "  --config-path <file>   claude_desktop_config.json to change (default: the documented path on macOS and Linux)"
}

# Both programs take the config path, Java, jar and endpoint as arguments and the token from the environment, where
# it does not show up in the process list. They write a new file next to the old one and rename it, so an
# interrupted run leaves the old configuration.
MERGE_PYTHON='
import json, os, shutil, sys, tempfile

def fail(message):
    sys.stderr.write("[swingpilot] " + message + "\n")
    sys.exit(1)

def reject(constant):
    raise ValueError(constant + " is not valid JSON")

path, java, jar, url = sys.argv[1:5]
token = os.environ.get("SWINGPILOT_INSTALL_TOKEN", "")
path = os.path.realpath(path)
exists = os.path.exists(path)
config = {}
if exists:
    try:
        with open(path, encoding="utf-8-sig") as source:
            config = json.load(source, parse_constant=reject)
    except (OSError, ValueError) as error:
        fail("cannot read " + path + " as JSON, file left unchanged: " + str(error))
if not isinstance(config, dict) or not isinstance(config.get("mcpServers", {}), dict):
    fail(path + " has no JSON object at the top level or in mcpServers, file left unchanged")
env = {"SWINGPILOT_URL": url}
if token:
    env["SWINGPILOT_TOKEN"] = token
entry = {"command": java, "args": ["-jar", jar], "env": env}
servers = config.setdefault("mcpServers", {})
if servers.get("swingpilot") == entry:
    sys.exit(0)
servers["swingpilot"] = entry
try:
    handle, temporary = tempfile.mkstemp(prefix=".swingpilot-", dir=os.path.dirname(path))
    try:
        with os.fdopen(handle, "w", encoding="utf-8", newline="\n") as target:
            json.dump(config, target, indent=2, ensure_ascii=False)
            target.write("\n")
        if exists:
            shutil.copymode(path, temporary)
            shutil.copy2(path, path + ".bak")
        os.replace(temporary, path)
    except BaseException:
        os.unlink(temporary)
        raise
except (OSError, ValueError) as error:
    fail("cannot write " + path + ": " + str(error))
'
MERGE_NODE='
const fs = require("fs");
const nodePath = require("path");
const fail = message => { console.error("[swingpilot] " + message); process.exit(1); };
const isObject = value => value !== null && typeof value === "object" && !Array.isArray(value);
let [path, java, jar, url] = process.argv.slice(1);
const token = process.env.SWINGPILOT_INSTALL_TOKEN || "";
const exists = fs.existsSync(path);
let config = {};
if (exists) {
  path = fs.realpathSync(path);
  try {
    config = JSON.parse(fs.readFileSync(path, "utf8").replace(/^\uFEFF/, ""));
  } catch (error) {
    // Newer Node versions quote the file in the message, and it may hold secrets of other servers.
    fail("cannot read " + path + " as JSON, file left unchanged");
  }
}
if (!isObject(config) || ("mcpServers" in config && !isObject(config.mcpServers))) {
  fail(path + " has no JSON object at the top level or in mcpServers, file left unchanged");
}
const env = { SWINGPILOT_URL: url };
if (token) env.SWINGPILOT_TOKEN = token;
const entry = { command: java, args: ["-jar", jar], env };
config.mcpServers = config.mcpServers || {};
if (JSON.stringify(config.mcpServers.swingpilot) === JSON.stringify(entry)) process.exit(0);
config.mcpServers.swingpilot = entry;
const temporary = nodePath.join(nodePath.dirname(path), ".swingpilot-" + process.pid + ".tmp");
try {
  fs.writeFileSync(temporary, JSON.stringify(config, null, 2) + "\n", { mode: 0o600, flag: "wx" });
  if (exists) {
    const mode = fs.statSync(path).mode;
    fs.chmodSync(temporary, mode);
    fs.copyFileSync(path, path + ".bak");
    fs.chmodSync(path + ".bak", mode);
  }
  fs.renameSync(temporary, path);
} catch (error) {
  try { fs.unlinkSync(temporary); } catch (ignored) { }
  fail("cannot write " + path + ": " + error.message);
}
'

json_tool() {
    # Without the command line tools, /usr/bin/python3 on macOS only opens an installation dialog.
    if [ "$(uname -s)" != Darwin ] || [ "$(command -v python3)" != /usr/bin/python3 ] || xcode-select -p >/dev/null 2>&1; then
        if python3 -I -c 'import json' >/dev/null 2>&1; then
            echo python3
            return
        fi
    fi
    if node -e 'JSON.parse("{}")' >/dev/null 2>&1; then
        echo node
    fi
}

json_string() {
    printf '"%s"' "$(printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g')"
}

print_snippet() {
    token_line=""
    if [ -n "$TOKEN" ]; then
        token_line=', "SWINGPILOT_TOKEN": "<your token>"'
    fi
    cat <<SNIPPET
{
  "mcpServers": {
    "swingpilot": {
      "command": $(json_string "$JAVA_CMD"),
      "args": ["-jar", $(json_string "$JAR")],
      "env": { "SWINGPILOT_URL": $(json_string "$ENDPOINT")$token_line }
    }
  }
}
SNIPPET
}

parse_options "$@"
if [ -z "$CONFIG_PATH" ]; then
    # https://modelcontextprotocol.io/docs/develop/connect-local-servers
    case "$(uname -s)" in
        Darwin) CONFIG_PATH="$HOME/Library/Application Support/Claude/claude_desktop_config.json" ;;
        Linux) CONFIG_PATH="$HOME/.config/Claude/claude_desktop_config.json" ;;
        *) die "no documented Claude Desktop path for this system; pass --config-path <file>" ;;
    esac
fi
require_java11
resolve_jar

TOOL="$(json_tool)"
if [ -z "$TOOL" ]; then
    echo "[swingpilot] neither python3 nor node is available to change the JSON file safely." >&2
    echo "[swingpilot] $CONFIG_PATH was not changed; add this entry by hand:" >&2
    print_snippet
    exit 1
fi

mkdir -p "$(dirname -- "$CONFIG_PATH")"
CONFIG_PATH="$(absolute_path "$CONFIG_PATH")"
if [ "$TOOL" = python3 ]; then
    SWINGPILOT_INSTALL_TOKEN="$TOKEN" python3 -I -c "$MERGE_PYTHON" "$CONFIG_PATH" "$JAVA_CMD" "$JAR" "$ENDPOINT"
else
    SWINGPILOT_INSTALL_TOKEN="$TOKEN" node -e "$MERGE_NODE" -- "$CONFIG_PATH" "$JAVA_CMD" "$JAR" "$ENDPOINT"
fi

echo "[swingpilot] jar: $JAR"
echo "[swingpilot] config: $CONFIG_PATH"
echo "[swingpilot] restart Claude Desktop completely, then call swing_health"
