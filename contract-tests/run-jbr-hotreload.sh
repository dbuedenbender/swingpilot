#!/usr/bin/env bash
# Runs the structural hot reload contract test against the demo on JetBrains Runtime started with
# -XX:+AllowEnhancedClassRedefinition. Builds the jars unless SKIP_BUILD=1 is set.
#
#   JAVA_HOME=/path/to/jdk-11 JBR_HOME=/path/to/jbr-21 xvfb-run -a bash contract-tests/run-jbr-hotreload.sh
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
port="${JBR_PORT:-18771}"
: "${JAVA_HOME:?set JAVA_HOME to JDK 11 (it builds the project and runs the tests)}"
: "${JBR_HOME:?set JBR_HOME to a JetBrains Runtime 21 (the target JVM of the agent)}"
jbr="$JBR_HOME/bin/java"
cd "$root"
agent="$root/swingpilot-agent/target/swingpilot-agent.jar"
demo="$root/examples/swing-demo/target/swing-demo.jar"

"$jbr" -XX:+AllowEnhancedClassRedefinition -version
if [ "${SKIP_BUILD:-}" != "1" ]; then
  "$root/mvnw" -B -q -DskipTests package
fi

token_dir="$(mktemp -d)"
hotreload="$token_dir/classes-jbr"
mkdir -p "$hotreload"
pid=""
cleanup() {
  if [ -n "$pid" ]; then kill "$pid" 2>/dev/null || true; fi
  rm -rf "$token_dir"
}
trap cleanup EXIT

"$jbr" -XX:+AllowEnhancedClassRedefinition \
  -javaagent:"$agent"=port="$port",token=none,hotreload=true,hotreloadFolders="$hotreload" \
  -jar "$demo" &
pid=$!

for _ in $(seq 1 100); do
  if curl -s -o /dev/null "http://127.0.0.1:$port/health"; then break; fi
  sleep 0.3
done
curl -s -o /dev/null "http://127.0.0.1:$port/health" || {
  echo "the demo on JetBrains Runtime (port $port) did not start" >&2
  exit 1
}

"$root/mvnw" -B -pl contract-tests -am verify -Dtest=HotReloadContractTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true -Dcontract.skip=false \
  -Dcontract.hotReloadUrlJbr="http://127.0.0.1:$port" \
  -Dcontract.hotReloadFolderJbr="$hotreload"
echo "JetBrains Runtime structural hot reload tests passed"
