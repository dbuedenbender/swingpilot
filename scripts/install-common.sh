# Shared by install-claude-code.sh and install-claude-desktop.sh; sourced, not started. The caller sets SCRIPT_DIR.
# The download itself lives in swingpilot-mcp.sh, which also holds the pinned version and SHA-256.

VERSION=""
SHA256=""
ENDPOINT="http://127.0.0.1:8766"
JAR=""
JAVA_CMD="java"
TOKEN=""
CONFIG_PATH=""

die() {
    printf '[swingpilot] %s\n' "$*" >&2
    exit 1
}

usage_error() {
    printf '[swingpilot] %s\n' "$*" >&2
    usage >&2
    exit 2
}

common_options() {
    cat <<'OPTIONS'
  --version <version>    published version to install (default: the pinned version)
  --sha256 <hash>        expected SHA-256 of the jar of that version
  --url <url>            endpoint of the application (default: http://127.0.0.1:8766)
  --jar <file>           use this local jar instead of downloading one
  --java <file>          Java 11+ executable (default: java)
  --token <token>        endpoint token; not needed when the MCP server can read the per-user token file
OPTIONS
}

parse_options() {
    while [ "$#" -gt 0 ]; do
        case "$1" in
            -h|--help) usage; exit 0 ;;
            --version|--sha256|--url|--jar|--java|--token) ;;
            --config-path) [ -n "${HAS_CONFIG_PATH:-}" ] || usage_error "unknown option: $1" ;;
            # Do not repeat the argument: it may be a misplaced token.
            *) usage_error "unknown option or argument" ;;
        esac
        [ "$#" -ge 2 ] || usage_error "$1 needs a value"
        case "$1" in
            --version) VERSION="$2" ;;
            --sha256) SHA256="$2" ;;
            --url) ENDPOINT="$2" ;;
            --jar) JAR="$2" ;;
            --java) JAVA_CMD="$2" ;;
            --token) TOKEN="$2" ;;
            --config-path) CONFIG_PATH="$2" ;;
        esac
        shift 2
    done
    if [ -n "$JAR" ] && [ -n "$VERSION$SHA256" ]; then
        usage_error "--jar uses the local file as it is; --version and --sha256 only apply to a download"
    fi
}

# The parent directory must exist.
absolute_path() {
    case "$1" in
        /*) printf '%s\n' "$1" ;;
        *)
            parent="$(CDPATH= cd -- "$(dirname -- "$1")" && pwd)" || return 1
            printf '%s/%s\n' "${parent%/}" "$(basename -- "$1")"
            ;;
    esac
}

# Sets JAVA_CMD to an absolute path, so the client starts the Java checked here: a desktop application often has
# another PATH than the terminal.
require_java11() {
    hint="pass --java /path/to/jdk-11/bin/java"
    found="$(command -v "$JAVA_CMD" 2>/dev/null)" || die "cannot run '$JAVA_CMD'; $hint"
    JAVA_CMD="$(absolute_path "$found")" || die "cannot resolve '$found'; $hint"
    output="$("$JAVA_CMD" -version 2>&1)" || die "cannot run '$JAVA_CMD'; $hint"
    # JAVA_TOOL_OPTIONS adds a line before the version.
    version="$(printf '%s\n' "$output" | sed -n 's/.*version "\([^"]*\)".*/\1/p' | head -n 1)"
    major="${version#1.}"
    major="${major%%[!0-9]*}"
    [ -n "$major" ] || die "cannot read the Java version of '$JAVA_CMD'; $hint"
    if [ "$major" -lt 11 ]; then
        die "'$JAVA_CMD' is Java $major; the SwingPilot MCP server needs Java 11 or newer. Please $hint"
    fi
}

# Sets JAR to the absolute path of the local or the downloaded and verified jar.
resolve_jar() {
    if [ -z "$JAR" ]; then
        # Only the options count here, not variables left over in the terminal.
        JAR="$(SWINGPILOT_VERSION="$VERSION" SWINGPILOT_SHA256="$SHA256" sh "$SCRIPT_DIR/swingpilot-mcp.sh" --print-jar)" \
            || die "no verified jar available; nothing was registered"
    fi
    [ -f "$JAR" ] || die "jar not found: $JAR"
    JAR="$(absolute_path "$JAR")" || die "cannot resolve the jar path"
}
