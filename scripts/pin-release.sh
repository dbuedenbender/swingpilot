#!/usr/bin/env sh
set -eu

# Points the launchers at a published version and pins its SHA-256 in swingpilot-mcp.cmd, swingpilot-mcp.sh,
# swingpilot-jar.ps1, the Claude Code plugin and the docs. Run it after the GitHub release is published (not a draft): the
# hash comes from the release, and pinning before the jar is downloadable would make every launcher reject the
# new version.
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
    # not mv: the temporary file does not have the executable bit of the script
    cat "$1.pin-release.tmp" > "$1"
    rm "$1.pin-release.tmp"
}

replace swingpilot-mcp.cmd '^set "DEFAULT_VERSION=[^"]*"' 'set "DEFAULT_VERSION='"$VERSION"'"'
replace swingpilot-mcp.cmd '^set "DEFAULT_SHA256=[^"]*"' 'set "DEFAULT_SHA256='"$SHA"'"'
replace swingpilot-mcp.sh '^DEFAULT_VERSION="[^"]*"' 'DEFAULT_VERSION="'"$VERSION"'"'
replace swingpilot-mcp.sh '^DEFAULT_SHA256="[^"]*"' 'DEFAULT_SHA256="'"$SHA"'"'
replace swingpilot-jar.ps1 '^\$SwingPilotDefaultVersion = "[^"]*"' '$SwingPilotDefaultVersion = "'"$VERSION"'"'
replace swingpilot-jar.ps1 '^\$SwingPilotDefaultSha256 = "[^"]*"' '$SwingPilotDefaultSha256 = "'"$SHA"'"'
replace ../plugins/swingpilot/server/index.js '^const VERSION = "[^"]*"' 'const VERSION = "'"$VERSION"'"'
replace ../plugins/swingpilot/server/index.js '^const SHA256 = "[^"]*"' 'const SHA256 = "'"$SHA"'"'
replace ../plugins/swingpilot/.claude-plugin/plugin.json '^  "version": "[^"]*"' '  "version": "'"$VERSION"'"'
replace ../.claude-plugin/marketplace.json '^      "version": "[^"]*"' '      "version": "'"$VERSION"'"'
# "download version x.y.z" is the wording for the pinned version; other mentions of a version stay as they are
for doc in README.md SKILL.md llms.txt docs/configuration.md docs/tools.md docs/use-with-claude.md docs/use-with-other-clients.md; do
    replace "../$doc" 'download version [0-9][0-9.]*[0-9]' "download version $VERSION"
done
replace ../docs/use-with-other-clients.md 'releases/download/v[0-9][0-9.]*[0-9]/' "releases/download/v$VERSION/"
replace ../docs/use-with-other-clients.md 'swingpilot-[0-9][0-9.]*[0-9]\.jar' "swingpilot-$VERSION.jar"
replace ../docs/use-with-other-clients.md 'SHA-256 of this file is `[0-9a-f]*`' 'SHA-256 of this file is `'"$SHA"'`'

echo "[swingpilot] launchers now pin $VERSION ($SHA)"
echo "[swingpilot] LauncherScriptsTest checks that the scripts, the plugin and the docs agree; commit the change."
