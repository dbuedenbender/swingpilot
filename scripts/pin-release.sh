#!/usr/bin/env sh
set -eu

# Points the launchers at a published version and pins its SHA-256 in swingpilot-mcp.cmd, swingpilot-mcp.sh and
# swingpilot-jar.ps1. Run it after the GitHub release is published (not a draft): the hash comes from the
# release, and pinning before the jar is downloadable would make every launcher reject the new version.
#
# Usage: scripts/pin-release.sh <version> [sha256]
#   <version>  published version, e.g. 1.1.1
#   sha256     optional; without it the hash from the release's swingpilot.jar.sha256 is used
VERSION="${1:-}"
if [ -z "$VERSION" ] || [ "$#" -gt 2 ]; then
    echo "Usage: scripts/pin-release.sh <version> [sha256]" >&2
    exit 2
fi
if ! echo "$VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'; then
    echo "[swingpilot] '$VERSION' is not a version like 1.1.1" >&2
    exit 2
fi

SHA="${2:-}"
if [ -z "$SHA" ]; then
    URL="https://github.com/dbuedenbender/swingpilot/releases/download/v$VERSION/swingpilot.jar.sha256"
    SUM="$(mktemp)"
    trap 'rm -f "$SUM"' EXIT
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL "$URL" -o "$SUM" || fetched=1
    elif command -v wget >/dev/null 2>&1; then
        wget -q -O "$SUM" "$URL" || fetched=1
    else
        echo "[swingpilot] curl or wget is required, or pass the SHA-256 as the second argument" >&2
        exit 1
    fi
    if [ "${fetched:-0}" = 1 ]; then
        echo "[swingpilot] could not download $URL. Is v$VERSION published as a GitHub release (not a draft)? Pass the SHA-256 as" >&2
        echo "[swingpilot] the second argument to skip the download." >&2
        exit 1
    fi
    SHA="$(cut -c1-64 "$SUM")"
fi
SHA="$(echo "$SHA" | tr 'A-F' 'a-f')"
if ! echo "$SHA" | grep -Eq '^[0-9a-f]{64}$'; then
    echo "[swingpilot] '$SHA' is not a SHA-256. Is v$VERSION published as a GitHub release?" >&2
    exit 1
fi

cd "$(dirname "$0")"

replace() { # file sed-pattern replacement
    if ! grep -Eq "$2" "$1"; then
        echo "[swingpilot] no line matching '$2' in $1" >&2
        exit 1
    fi
    sed "s|$2|$3|" "$1" > "$1.pin-release.tmp"
    # Write into the existing file: moving the new one over it would drop the executable bit of swingpilot-mcp.sh.
    cat "$1.pin-release.tmp" > "$1"
    rm -f "$1.pin-release.tmp"
}

replace swingpilot-mcp.cmd '^set "DEFAULT_VERSION=[^"]*"' 'set "DEFAULT_VERSION='"$VERSION"'"'
replace swingpilot-mcp.cmd '^set "DEFAULT_SHA256=[^"]*"' 'set "DEFAULT_SHA256='"$SHA"'"'
replace swingpilot-mcp.sh '^DEFAULT_VERSION="[^"]*"' 'DEFAULT_VERSION="'"$VERSION"'"'
replace swingpilot-mcp.sh '^DEFAULT_SHA256="[^"]*"' 'DEFAULT_SHA256="'"$SHA"'"'
replace swingpilot-jar.ps1 '^\$SwingPilotDefaultVersion = "[^"]*"' '$SwingPilotDefaultVersion = "'"$VERSION"'"'
replace swingpilot-jar.ps1 '^\$SwingPilotDefaultSha256 = "[^"]*"' '$SwingPilotDefaultSha256 = "'"$SHA"'"'

echo "[swingpilot] launchers now pin $VERSION ($SHA)"
echo "[swingpilot] LauncherScriptsTest checks that the three scripts agree; commit the change."
