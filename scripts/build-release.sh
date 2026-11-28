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
