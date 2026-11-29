#!/usr/bin/env bash
# Builds dist/swingpilot-<version>.zip after `./mvnw clean package` (and optional -Psbom).
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
version="${1:-}"
if [ -z "$version" ]; then
  version="$("$root/mvnw" -q -DforceStdout help:evaluate -Dexpression=project.version)"
fi
out="$root/dist/$version"
rm -rf "$out"
mkdir -p "$out"

for jar in swingpilot-agent/target/swingpilot-agent.jar swingpilot-mcp/target/swingpilot.jar examples/swing-demo/target/swing-demo.jar; do
  [ -f "$root/$jar" ] || { echo "Missing $root/$jar; run ./mvnw clean package first." >&2; exit 1; }
  cp "$root/$jar" "$out/"
done
cp "$root"/LICENSE "$root"/NOTICE "$root"/README.md "$root"/CHANGELOG.md "$out/"
cp -R "$root"/docs "$root"/examples/plans "$root"/scripts "$out/"
chmod +x "$out"/scripts/*.sh

# Pin the copied launchers to this package's version and jar hash, so the zip is usable as-is.
jar_hash="$(sha256sum "$out/swingpilot.jar" | cut -c1-64)"
sed -i 's|^\$SwingPilotDefaultVersion = "[^"]*"|$SwingPilotDefaultVersion = "'"$version"'"|' "$out/scripts/swingpilot-jar.ps1"
sed -i 's|^\$SwingPilotDefaultSha256 = "[^"]*"|$SwingPilotDefaultSha256 = "'"$jar_hash"'"|' "$out/scripts/swingpilot-jar.ps1"
sed -i 's|^set "DEFAULT_VERSION=.*"|set "DEFAULT_VERSION='"$version"'"|' "$out/scripts/swingpilot-mcp.cmd"
sed -i 's|^set "DEFAULT_SHA256=.*"|set "DEFAULT_SHA256='"$jar_hash"'"|' "$out/scripts/swingpilot-mcp.cmd"
sed -i 's|^DEFAULT_VERSION=.*|DEFAULT_VERSION="'"$version"'"|' "$out/scripts/swingpilot-mcp.sh"
sed -i 's|^DEFAULT_SHA256=.*|DEFAULT_SHA256="'"$jar_hash"'"|' "$out/scripts/swingpilot-mcp.sh"
if [ -f "$root/target/bom.json" ]; then
  cp "$root/target/bom.json" "$out/swingpilot-sbom.json"
fi

(
  cd "$out"
  find . -maxdepth 1 -type f ! -name SHA256SUMS -printf '%f\n' | sort | while read -r file; do
    sha256sum "$file"
  done > SHA256SUMS
  for jar in *.jar; do
    sha256sum "$jar" | cut -c1-64 > "$jar.sha256"
  done
)

rm -f "$root/dist/swingpilot-$version.zip"
(cd "$root/dist" && zip -qr "swingpilot-$version.zip" "$version")
echo "Release package: $root/dist/swingpilot-$version.zip"
echo "Directory:       $out"
