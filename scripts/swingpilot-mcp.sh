#!/usr/bin/env sh
set -eu

# SHA-256 of the published default version, so the jar is checked against a value from this repository and not
# only against a file from the same server. Another SWINGPILOT_VERSION is checked against SWINGPILOT_SHA256 or, without
# it, against the .sha256 file attached to the GitHub release next to the jar.
# 0.1.0 is not published yet; the zero hash makes the launcher refuse it until pin-release sets the real one.
DEFAULT_VERSION="0.1.0"
DEFAULT_SHA256="0000000000000000000000000000000000000000000000000000000000000000"

VERSION="${SWINGPILOT_VERSION:-$DEFAULT_VERSION}"
CACHE_DIR="${XDG_CACHE_HOME:-$HOME/.cache}/swingpilot"
JAR="$CACHE_DIR/swingpilot-$VERSION.jar"
URL="https://github.com/dbuedenbender/swingpilot/releases/download/v$VERSION/swingpilot.jar"

fetch() {
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL "$1" -o "$2"
    elif command -v wget >/dev/null 2>&1; then
        wget -q -O "$2" "$1"
    else
        echo "[swingpilot] curl or wget is required" >&2
        return 1
    fi
}

sha256() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | cut -c1-64
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$1" | cut -c1-64
    else
        echo "[swingpilot] sha256sum or shasum is required to verify the download" >&2
        return 1
    fi
}

mkdir -p "$CACHE_DIR"
if [ ! -f "$JAR" ]; then
    echo "[swingpilot] downloading $URL" >&2
    # download next to the cache entry and move it into place only when complete and verified,
    # so an interrupted or tampered download is never started
    PART="$JAR.part.$$"
    trap 'rm -f "$PART" "$PART.sha256"' EXIT
    fetch "$URL" "$PART"
    EXPECTED="${SWINGPILOT_SHA256:-}"
    if [ -z "$EXPECTED" ] && [ "$VERSION" = "$DEFAULT_VERSION" ]; then
        EXPECTED="$DEFAULT_SHA256"
    fi
    if [ -z "$EXPECTED" ]; then
        if ! fetch "$URL.sha256" "$PART.sha256"; then
            echo "[swingpilot] no checksum for $URL; set SWINGPILOT_SHA256" >&2
            exit 1
        fi
        EXPECTED="$(cut -c1-64 "$PART.sha256")"
    fi
    ACTUAL="$(sha256 "$PART")"
    if [ "$(echo "$ACTUAL" | tr 'A-F' 'a-f')" != "$(echo "$EXPECTED" | tr 'A-F' 'a-f')" ]; then
        echo "[swingpilot] checksum mismatch for $URL" >&2
        exit 1
    fi
    mv "$PART" "$JAR"
    # exec below replaces the shell, so the EXIT trap would not run
    rm -f "$PART.sha256"
    trap - EXIT
fi

exec java -jar "$JAR"
