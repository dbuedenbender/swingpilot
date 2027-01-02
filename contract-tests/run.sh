#!/usr/bin/env bash
# Runs the contract tests on Linux (CI: under xvfb-run, because the demos open windows): builds the jars,
# starts the demo three times on a Java 7 runtime with the agent (one instance with token=auto and a deny list, one
# read-only with token=none, one with an invalid switch), runs the contract tests from JDK 11 against them, replays examples/plans and stops the demos.
# With JAVA8_HOME/JAVA21_HOME set, additional demos run on Java 8 and Java 21, test hot reload there too, and
# Java 21 replays examples/plans/demo-drag.json.
#
#   JAVA_HOME=/path/to/jdk-11 JAVA7_HOME=/path/to/jdk7 xvfb-run -a bash contract-tests/run.sh
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
port="${PORT:-18766}"
readonly_port="${READONLY_PORT:-18767}"
invalid_port="${INVALID_PORT:-18768}"
java8_port="${JAVA8_PORT:-18770}"
java21_port="${JAVA21_PORT:-18769}"
: "${JAVA7_HOME:?set JAVA7_HOME to a Java 7 runtime (the target JVM of the agent)}"
: "${JAVA_HOME:?set JAVA_HOME to JDK 11 (it builds the project and runs the tests)}"
java7="$JAVA7_HOME/bin/java"
java11="$JAVA_HOME/bin/java"
java8=""
if [ -n "${JAVA8_HOME:-}" ]; then
  java8="$JAVA8_HOME/bin/java"
fi
java21=""
if [ -n "${JAVA21_HOME:-}" ]; then
  java21="$JAVA21_HOME/bin/java"
fi
cd "$root"
agent="$root/swingpilot-agent/target/swingpilot-agent.jar"
demo="$root/examples/swing-demo/target/swing-demo.jar"
mcp="$root/swingpilot-mcp/target/swingpilot.jar"

"$java7" -version
if [ "${SKIP_BUILD:-}" != "1" ]; then
  "$root/mvnw" -B -q -DskipTests package
fi

token_dir="$(mktemp -d)"
hotreload7="$token_dir/classes7"
hotreload8="$token_dir/classes8"
hotreload21="$token_dir/classes21"
mkdir -p "$hotreload7" "$hotreload8" "$hotreload21"
pids=()
cleanup() {
  for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done
  rm -rf "$token_dir"
}
trap cleanup EXIT

"$java7" -Dswingpilot.tokenDir="$token_dir" -Dswingpilot.deny=text=Exit,postButton,shieldButton,glassButton,layerButton,deniedDragSource,deniedDragTarget \
  -javaagent:"$agent"=port="$port",token=auto,hotreload=true,hotreloadFolders="$hotreload7" -jar "$demo" &
pids+=($!)
"$java7" -javaagent:"$agent"=port="$readonly_port",token=none,readonly=true -jar "$demo" &
pids+=($!)
# a mistyped switch must keep the endpoint off, while the application itself runs on
invalid_log="$token_dir/invalid.log"
"$java7" -javaagent:"$agent"=port="$invalid_port",token=none,readonly=yes -jar "$demo" 2>"$invalid_log" &
invalid_pid=$!
pids+=("$invalid_pid")
if [ -n "$java8" ]; then
  "$java8" -javaagent:"$agent"=port="$java8_port",token=none,hotreload=true,hotreloadFolders="$hotreload8" -jar "$demo" &
  pids+=($!)
fi
if [ -n "$java21" ]; then
  "$java21" -javaagent:"$agent"=port="$java21_port",token=none,hotreload=true,hotreloadFolders="$hotreload21" -jar "$demo" &
  pids+=($!)
fi

# up means: the endpoint answers at all (the main one with 401 until a token is sent)
health_ports=("$port" "$readonly_port")
if [ -n "$java8" ]; then health_ports+=("$java8_port"); fi
if [ -n "$java21" ]; then health_ports+=("$java21_port"); fi
for p in "${health_ports[@]}"; do
  for _ in $(seq 1 100); do
    if curl -s -o /dev/null "http://127.0.0.1:$p/health"; then break; fi
    sleep 0.3
  done
  curl -s -o /dev/null "http://127.0.0.1:$p/health" || { echo "the demo on port $p did not start" >&2; exit 1; }
done

for _ in $(seq 1 100); do
  if grep -q "readonly must be true or false" "$invalid_log"; then break; fi
  sleep 0.3
done
grep -q "readonly must be true or false" "$invalid_log" || { echo "readonly=yes was not reported" >&2; exit 1; }
if curl -s -o /dev/null "http://127.0.0.1:$invalid_port/health"; then
  echo "readonly=yes must not start the endpoint" >&2
  exit 1
fi
kill -0 "$invalid_pid" || { echo "an invalid switch must not end the application" >&2; exit 1; }

failed=0
hotreload_args=(
  "-Dcontract.hotReloadUrl7=http://127.0.0.1:$port" "-Dcontract.hotReloadFolder7=$hotreload7"
)
if [ -n "$java8" ]; then
  hotreload_args+=("-Dcontract.hotReloadUrl8=http://127.0.0.1:$java8_port" "-Dcontract.hotReloadFolder8=$hotreload8")
  hotreload_args+=("-Dcontract.java8Url=http://127.0.0.1:$java8_port")
fi
if [ -n "$java21" ]; then
  hotreload_args+=("-Dcontract.hotReloadUrl21=http://127.0.0.1:$java21_port" "-Dcontract.hotReloadFolder21=$hotreload21")
  hotreload_args+=("-Dcontract.java21Url=http://127.0.0.1:$java21_port")
fi
"$root/mvnw" -B -pl contract-tests -am verify -Dtest='*ContractTest' -Dsurefire.failIfNoSpecifiedTests=false \
  -Dcontract.skip=false \
  -Dcontract.url="http://127.0.0.1:$port" -Dcontract.readonlyUrl="http://127.0.0.1:$readonly_port" \
  -Dcontract.tokenDir="$token_dir" "${hotreload_args[@]}" || failed=1

for plan in demo-save.json demo-orders.json; do
  SWINGPILOT_TOKEN_DIR="$token_dir" "$java11" -jar "$mcp" --replay "$root/examples/plans/$plan" \
    --port "$port" --delay 0 --var password=contract || failed=1
done

report_dir="$root/contract-tests/target/plans"
mkdir -p "$report_dir"
replay_drag() {
  local plan_port="$1" report="$2"
  SWINGPILOT_TOKEN_DIR="$token_dir" "$java11" -jar "$mcp" \
    --replay "$root/examples/plans/demo-drag.json" --port "$plan_port" --delay 0 \
    --var source=dropTargetSource --var target=dropTableTarget --var file=examples/plans/README.md \
    --report "$report" || failed=1
  if ! grep -q 'name="step 3 swing_drag"' "$report"; then
    echo "JUnit report does not list the drag as its own step: $report" >&2
    failed=1
  fi
}
replay_drag "$port" "$report_dir/demo-drag-java7.xml"
if [ -n "$java21" ]; then
  replay_drag "$java21_port" "$report_dir/demo-drag-java21.xml"
fi

if [ "$failed" != 0 ]; then
  echo "contract tests or plan replays failed" >&2
  exit 1
fi
echo "contract tests and plan replays passed"
