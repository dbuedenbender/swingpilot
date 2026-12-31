#!/usr/bin/env bash
# Runs the contract tests on Linux (CI: under xvfb-run, because the demos open windows): builds the jars,
# starts the demo twice on a Java 7 runtime with the agent (one instance with token=auto and a deny list, one
# read-only with token=none), runs the contract tests from JDK 11 against them, replays examples/plans and stops the demos.
#
#   JAVA_HOME=/path/to/jdk-11 JAVA7_HOME=/path/to/jdk7 xvfb-run -a bash contract-tests/run.sh
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
port="${PORT:-18766}"
readonly_port="${READONLY_PORT:-18767}"
: "${JAVA7_HOME:?set JAVA7_HOME to a Java 7 runtime (the target JVM of the agent)}"
: "${JAVA_HOME:?set JAVA_HOME to JDK 11 (it builds the project and runs the tests)}"
java7="$JAVA7_HOME/bin/java"
java11="$JAVA_HOME/bin/java"
agent="$root/swingpilot-agent/target/swingpilot-agent.jar"
demo="$root/examples/swing-demo/target/swing-demo.jar"
mcp="$root/swingpilot-mcp/target/swingpilot.jar"

"$java7" -version
if [ "${SKIP_BUILD:-}" != "1" ]; then
  "$root/mvnw" -B -q -DskipTests package
fi

token_dir="$(mktemp -d)"
pids=()
cleanup() {
  for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done
  rm -rf "$token_dir"
}
trap cleanup EXIT

"$java7" -Dswingpilot.tokenDir="$token_dir" -Dswingpilot.deny=text=Exit,postButton \
  -javaagent:"$agent"=port="$port",token=auto -jar "$demo" &
pids+=($!)
"$java7" -Dswingpilot.readonly=true -javaagent:"$agent"=port="$readonly_port",token=none -jar "$demo" &
pids+=($!)

# up means: the endpoint answers at all (the main one with 401 until a token is sent)
for p in "$port" "$readonly_port"; do
  for _ in $(seq 1 100); do
    if curl -s -o /dev/null "http://127.0.0.1:$p/health"; then break; fi
    sleep 0.3
  done
  curl -s -o /dev/null "http://127.0.0.1:$p/health" || { echo "the demo on port $p did not start" >&2; exit 1; }
done

failed=0
"$root/mvnw" -B -pl contract-tests -am verify -Dtest='*ContractTest' -Dsurefire.failIfNoSpecifiedTests=false \
  -Dcontract.skip=false \
  -Dcontract.url="http://127.0.0.1:$port" -Dcontract.readonlyUrl="http://127.0.0.1:$readonly_port" \
  -Dcontract.tokenDir="$token_dir" || failed=1

for plan in demo-save.json demo-orders.json; do
  SWINGPILOT_TOKEN_DIR="$token_dir" "$java11" -jar "$mcp" --replay "$root/examples/plans/$plan" \
    --port "$port" --delay 0 --var password=contract || failed=1
done

if [ "$failed" != 0 ]; then
  echo "contract tests or plan replays failed" >&2
  exit 1
fi
echo "contract tests and plan replays passed"
