#!/usr/bin/env bash
# Builds dist/swingpilot-<version>.zip after `./mvnw clean package` (and optional -Psbom).
set -euo pipefail

# Older macOS versions have no sha256sum, and the macOS sed -i and find differ from the GNU tools.
if command -v sha256sum >/dev/null 2>&1; then
  sha256() { sha256sum "$@"; }
else
  sha256() { shasum -a 256 "$@"; }
fi

replace() { # file sed-script
  sed "$2" "$1" > "$1.tmp"
  cat "$1.tmp" > "$1"
  rm -f "$1.tmp"
}

root="$(cd "$(dirname "$0")/.." && pwd)"
version="${1:-}"
if [ -z "$version" ]; then
  version="$("$root/mvnw" -q -DforceStdout help:evaluate -Dexpression=project.version)"
fi
out="$root/dist/$version"
rm -rf "$out"
mkdir -p "$out"

for jar in swingpilot-agent/target/swingpilot-agent.jar swingpilot-mcp/target/swingpilot.jar \
    "swingpilot-maven-plugin/target/swingpilot-maven-plugin-$version.jar" examples/swing-demo/target/swing-demo.jar; do
  [ -f "$root/$jar" ] || { echo "Missing $root/$jar; run ./mvnw clean package first." >&2; exit 1; }
  cp "$root/$jar" "$out/"
done
cp "$root"/LICENSE "$root"/NOTICE "$root"/README.md "$root"/CHANGELOG.md "$out/"
cp -R "$root"/docs "$root"/examples/plans "$root"/scripts "$out/"
chmod +x "$out"/scripts/*.sh

# Pin the copied launchers to this package's version and jar hash, so the zip is usable as-is.
jar_hash="$(sha256 "$out/swingpilot.jar" | cut -c1-64)"
replace "$out/scripts/swingpilot-jar.ps1" 's|^\$SwingPilotDefaultVersion = "[^"]*"|$SwingPilotDefaultVersion = "'"$version"'"|'
replace "$out/scripts/swingpilot-jar.ps1" 's|^\$SwingPilotDefaultSha256 = "[^"]*"|$SwingPilotDefaultSha256 = "'"$jar_hash"'"|'
replace "$out/scripts/swingpilot-mcp.cmd" 's|^set "DEFAULT_VERSION=.*"|set "DEFAULT_VERSION='"$version"'"|'
replace "$out/scripts/swingpilot-mcp.cmd" 's|^set "DEFAULT_SHA256=.*"|set "DEFAULT_SHA256='"$jar_hash"'"|'
replace "$out/scripts/swingpilot-mcp.sh" 's|^DEFAULT_VERSION=.*|DEFAULT_VERSION="'"$version"'"|'
replace "$out/scripts/swingpilot-mcp.sh" 's|^DEFAULT_SHA256=.*|DEFAULT_SHA256="'"$jar_hash"'"|'
if [ -f "$root/target/bom.json" ]; then
  cp "$root/target/bom.json" "$out/swingpilot-sbom.json"
fi

(
  cd "$out"
  for file in *; do
    if [ -f "$file" ] && [ "$file" != SHA256SUMS ]; then
      sha256 "$file"
    fi
  done > SHA256SUMS
  for jar in *.jar; do
    sha256 "$jar" | cut -c1-64 > "$jar.sha256"
  done
)

rm -f "$root/dist/swingpilot-$version.zip"
(cd "$root/dist" && zip -qr "swingpilot-$version.zip" "$version")
echo "Release package: $root/dist/swingpilot-$version.zip"
echo "Directory:       $out"
