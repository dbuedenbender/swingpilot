#!/usr/bin/env sh
# Registers the SwingPilot MCP server for Claude Code (user scope) on Linux and macOS.
#   sh scripts/install-claude-code.sh [--java /path/to/jdk-11/bin/java] [--token <token>] ...
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
. "$SCRIPT_DIR/install-common.sh"

usage() {
    echo "Usage: install-claude-code.sh [options]"
    common_options
}

parse_options "$@"
command -v claude >/dev/null 2>&1 || die "Claude Code CLI ('claude') is not installed or not on PATH."
require_java11
resolve_jar

set -- mcp add --scope user swingpilot -e "SWINGPILOT_URL=$ENDPOINT"
if [ -n "$TOKEN" ]; then
    set -- "$@" -e "SWINGPILOT_TOKEN=$TOKEN"
fi
set -- "$@" -- "$JAVA_CMD" -jar "$JAR"

# 'claude mcp add' refuses an existing name, so a second run has to remove the entry first.
claude mcp remove --scope user swingpilot >/dev/null 2>&1 || true
claude "$@" || die "claude mcp add failed; an earlier 'swingpilot' entry was removed, so run this script again"

echo "[swingpilot] jar: $JAR"
echo "[swingpilot] registered for Claude Code; run 'claude mcp list' to verify"
