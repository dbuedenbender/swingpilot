#!/usr/bin/env sh
# Remote wrapper for the SwingPilot MCP server: start it on the application host and carry its stdio protocol
# over SSH. The endpoint itself stays on 127.0.0.1; this script only sets safe defaults and a working directory.
#
#   ssh -T appuser@apphost /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
#
# See docs/remote-access.md. Keep stdout clean: every diagnostic goes to stderr.
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)

# Resolve the jar before changing the working directory.
if [ -z "${SWINGPILOT_JAR:-}" ]; then
    if [ -f "$script_dir/../swingpilot.jar" ]; then
        SWINGPILOT_JAR="$script_dir/../swingpilot.jar"
    elif [ -f "$script_dir/swingpilot.jar" ]; then
        SWINGPILOT_JAR="$script_dir/swingpilot.jar"
    fi
fi
if [ -n "${SWINGPILOT_JAR:-}" ]; then
    # Git Bash/MSYS also accepts a Windows path such as C:\SwingPilot\swingpilot.jar; test and Java need the
    # POSIX form after cygpath converts it. On Linux and macOS cygpath does not exist and this is skipped.
    if command -v cygpath >/dev/null 2>&1; then
        case "$SWINGPILOT_JAR" in
            [A-Za-z]:[\\/]*) SWINGPILOT_JAR="$(cygpath -u "$SWINGPILOT_JAR")" ;;
        esac
    fi
    case "$SWINGPILOT_JAR" in
        /*) ;;
        *) SWINGPILOT_JAR="$(pwd)/$SWINGPILOT_JAR" ;;
    esac
    if [ ! -f "$SWINGPILOT_JAR" ]; then
        echo "[swingpilot] jar not found: $SWINGPILOT_JAR" >&2
        exit 1
    fi
fi

workdir="${SWINGPILOT_WORKDIR:-$HOME/.swingpilot}"
mkdir -p "$workdir"
cd "$workdir"

export SWINGPILOT_URL="${SWINGPILOT_URL:-http://127.0.0.1:8766}"
export SWINGPILOT_TOOLS="${SWINGPILOT_TOOLS:-standard}"
export SWINGPILOT_EXEC="${SWINGPILOT_EXEC:-false}"
export SWINGPILOT_DANGEROUS="${SWINGPILOT_DANGEROUS:-false}"

if [ -n "${SWINGPILOT_JAR:-}" ] && [ -f "$SWINGPILOT_JAR" ]; then
    exec "${SWINGPILOT_JAVA:-java}" -jar "$SWINGPILOT_JAR"
fi

# The launcher downloads the pinned release into the per-user cache and verifies its checksum.
exec sh "$script_dir/swingpilot-mcp.sh"