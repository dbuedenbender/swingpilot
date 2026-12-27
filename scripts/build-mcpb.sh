#!/usr/bin/env bash
# Builds the MCPB bundle for Claude Desktop from mcpb/ and swingpilot.jar. Run ./mvnw package first.
#   scripts/build-mcpb.sh [version] [jar] [output]
# The version defaults to the one in pom.xml, the output to dist/swingpilot-<version>.mcpb.
# Prints the SHA-256 of the bundle on the last line. A bundle is a zip file; the jar tool of the JDK writes it.
set -euo pipefail
cd "$(dirname "$0")/.."

version="${1:-}"
if [ -z "$version" ]; then
  version="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' pom.xml | head -n 1)"
fi
jar_file="${2:-swingpilot-mcp/target/swingpilot.jar}"
out="${3:-dist/swingpilot-$version.mcpb}"
jar_tool="${JAVA_HOME:+$JAVA_HOME/bin/}jar"

[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] || { echo "'$version' is not a version like 1.1.1" >&2; exit 1; }
[ -f "$jar_file" ] || { echo "Missing $jar_file; run ./mvnw -DskipTests package first." >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/server"
sed 's/^  "version": "0\.0\.0"/  "version": "'"$version"'"/' mcpb/manifest.json > "$work/manifest.json"
grep -q "^  \"version\": \"$version\"" "$work/manifest.json" || { echo "No version placeholder in mcpb/manifest.json." >&2; exit 1; }
cp mcpb/server/index.js "$work/server/index.js"
cp "$jar_file" "$work/swingpilot.jar"
cp LICENSE NOTICE "$work/"

mkdir -p "$(dirname "$out")"
rm -f "$out"
"$jar_tool" --create --no-manifest --file "$out" -C "$work" manifest.json -C "$work" server/index.js \
  -C "$work" swingpilot.jar -C "$work" LICENSE -C "$work" NOTICE
echo "MCPB bundle: $out"
sha256sum "$out" | cut -c1-64
