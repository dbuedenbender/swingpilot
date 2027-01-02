#!/usr/bin/env bash
# Runs one Spring compatibility combination (docs/compatibility.md): downloads the Spring version, compiles the
# small demo with the target JDK and starts it with the agent twice (XML and annotation configuration). Each run
# checks context discovery, bean listing and opening a window and a panel through the endpoint. Needs a display
# (CI uses xvfb-run) and a JDK 11-19 in JAVA_HOME for the Maven build and dependency download.
#
#   bash spring-tests/run.sh --spring-version 3.2.18.RELEASE --profile spring3 --java-home /opt/zulu7
set -uo pipefail

usage() {
  echo "usage: $0 --spring-version <version> --profile <spring3|spring4|spring5|spring6> --java-home <jdk>" \
       "[--skip-build] [--agent-jar path] [--base-port n]" >&2
}

root="$(cd "$(dirname "$0")/.." && pwd)"
spring_version=""
profile=""
target_home=""
agent="$root/swingpilot-agent/target/swingpilot-agent.jar"
base_port=18900
skip_build=0

while [ $# -gt 0 ]; do
  case "$1" in
    --spring-version) spring_version="$2"; shift 2 ;;
    --profile) profile="$2"; shift 2 ;;
    --java-home) target_home="$2"; shift 2 ;;
    --agent-jar) agent="$2"; shift 2 ;;
    --base-port) base_port="$2"; shift 2 ;;
    --skip-build) skip_build=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; usage; exit 2 ;;
  esac
done

if [ -z "$spring_version" ] || [ -z "$profile" ] || [ -z "$target_home" ]; then
  usage
  exit 2
fi
case "$profile" in
  spring3|spring4|spring5|spring6) ;;
  *) echo "unknown profile '$profile' (expected spring3, spring4, spring5 or spring6)" >&2; exit 2 ;;
esac

target_java="$target_home/bin/java"
target_javac="$target_home/bin/javac"
if [ ! -x "$target_java" ] || [ ! -x "$target_javac" ]; then
  echo "target JDK '$target_home' has no executable bin/java and bin/javac" >&2
  exit 2
fi
if [ ! -f "$agent" ] && [ "$skip_build" = 1 ]; then
  echo "agent jar not found: $agent (drop --skip-build or build it first)" >&2
  exit 2
fi

version_output="$("$target_java" -version 2>&1 | head -n 1)"
if [[ "$version_output" =~ \"1\.([0-9]+) ]]; then
  java_major="${BASH_REMATCH[1]}"
elif [[ "$version_output" =~ \"([0-9]+) ]]; then
  java_major="${BASH_REMATCH[1]}"
else
  echo "cannot determine Java version from: $version_output" >&2
  exit 2
fi

if [ "$skip_build" != 1 ]; then
  "$root/mvnw" -B -q -DskipTests -pl swingpilot-agent -am package || { echo "build failed" >&2; exit 1; }
fi
if [ ! -f "$agent" ]; then
  echo "agent jar not found: $agent" >&2
  exit 2
fi

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  probe_java="$JAVA_HOME/bin/java"
else
  probe_java="$(command -v java || true)"
fi
if [ -z "$probe_java" ]; then
  echo "set JAVA_HOME to JDK 11-19 (used for Maven and the probe)" >&2
  exit 2
fi

work="$(mktemp -d)"
pid=""
cleanup() {
  if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
    kill -9 "$pid" 2>/dev/null || true
  fi
  rm -rf "$work"
}
trap cleanup EXIT

lib="$work/lib"
mkdir -p "$lib" "$work/tokens" "$work/classes"
"$root/mvnw" -B -q -f "$root/spring-tests/pom.xml" -P"$profile" \
  -DoutputDirectory="$lib" dependency:copy-dependencies || { echo "could not resolve Spring $spring_version" >&2; exit 1; }

classpath=""
for jar in "$lib"/*.jar; do
  [ -e "$jar" ] || continue
  if [ -z "$classpath" ]; then classpath="$jar"; else classpath="$classpath:$jar"; fi
done
if [ -z "$classpath" ]; then
  echo "no Spring jars were downloaded for profile $profile" >&2
  exit 1
fi

find "$root/spring-tests/demo/src/main/java" -name '*.java' | sort > "$work/sources.txt"
"$target_javac" -encoding UTF-8 -cp "$classpath" -d "$work/classes" @"$work/sources.txt" \
  || { echo "compiling the Spring demo with Java $java_major failed" >&2; exit 1; }
cp -R "$root/spring-tests/demo/src/main/resources/." "$work/classes/" || exit 1

token="spring-probe"
failed=0
combo=0
run_mode() {
  local mode="$1"
  combo=$((combo + 1))
  local port=$((base_port + combo))
  while (echo >/dev/tcp/127.0.0.1/"$port") 2>/dev/null; do port=$((port + 1)); done
  local out="$work/$mode.out"
  local err="$work/$mode.err"
  "$target_java" -Dswingpilot.tokenDir="$work/tokens" \
    -javaagent:"$agent"=port="$port",token="$token" \
    -cp "$work/classes:$classpath" io.github.dbuedenbender.swingpilot.springdemo.DemoApp "$mode" \
    >"$out" 2>"$err" &
  pid=$!
  if "$probe_java" -cp "$agent" "$root/spring-tests/SpringProbe.java" \
      "$port" "$token" "$mode" "$spring_version" "$java_major"; then
    echo "Spring $spring_version on Java $java_major ($mode): ok"
  else
    echo "Spring $spring_version on Java $java_major ($mode): FAILED" >&2
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "the demo exited before the probe finished" >&2
    fi
    echo "--- application stderr (tail) ---" >&2
    tail -n 30 "$err" >&2 || true
    echo "--- application stdout (tail) ---" >&2
    tail -n 10 "$out" >&2 || true
    failed=1
  fi
  if kill -0 "$pid" 2>/dev/null; then kill "$pid" 2>/dev/null || true; fi
  wait "$pid" 2>/dev/null || true
  pid=""
}

run_mode xml
run_mode annotation

if [ "$failed" != 0 ]; then
  echo "Spring $spring_version on Java $java_major failed (xml/annotation)" >&2
  exit 1
fi
echo "Spring $spring_version on Java $java_major passed (xml and annotation)"
