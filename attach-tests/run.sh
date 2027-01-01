#!/usr/bin/env bash
# Attach compatibility runner for Linux/macOS. Builds the jars, starts the demo without an agent on each target
# Java, loads swingpilot-agent.jar through the Attach API from each attach JDK and checks the endpoint (/health
# and the main window). Needs a display (CI uses xvfb-run); the demo opens a window.
#
#   bash attach-tests/run.sh \
#       --attach 11=/opt/jdk-11 --attach 17=/opt/jdk-17 --attach 21=/opt/jdk-21 \
#       --target 7=/opt/zulu7 --target 8=/opt/zulu8 --target 21=/opt/zulu21
#
# Without --attach / --target the runner takes JDK11_HOME, JDK17_HOME, JDK21_HOME and JAVA7_HOME, JAVA8_HOME,
# JAVA21_HOME from the environment. --target-jvm-args passes extra options to the target JVM (for example
# "-XX:+EnableDynamicAgentLoading" for the Java 21 dynamic-agent warning).
set -uo pipefail

usage() {
  echo "usage: $0 [--attach label=home]... [--target label=home]... [--skip-build]" \
       "[--agent-jar path] [--demo-jar path] [--target-jvm-args args] [--base-port n] [--timeout seconds]" >&2
}

root="$(cd "$(dirname "$0")/.." && pwd)"
agent="$root/swingpilot-agent/target/swingpilot-agent.jar"
demo="$root/examples/swing-demo/target/swing-demo.jar"
attach=()
target=()
target_jvm_args=""
base_port=18800
timeout_seconds=30
skip_build=0

while [ $# -gt 0 ]; do
  case "$1" in
    --attach) attach+=("$2"); shift 2 ;;
    --target) target+=("$2"); shift 2 ;;
    --target-jvm-args) target_jvm_args="$2"; shift 2 ;;
    --agent-jar) agent="$2"; shift 2 ;;
    --demo-jar) demo="$2"; shift 2 ;;
    --base-port) base_port="$2"; shift 2 ;;
    --timeout) timeout_seconds="$2"; shift 2 ;;
    --skip-build) skip_build=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; usage; exit 2 ;;
  esac
done

if [ "${#attach[@]}" -eq 0 ]; then
  for v in 11 17 21; do
    var="JDK${v}_HOME"
    home="${!var:-}"
    if [ -n "$home" ]; then attach+=("$v=$home"); fi
  done
fi
if [ "${#target[@]}" -eq 0 ]; then
  for v in 7 8 21; do
    var="JAVA${v}_HOME"
    home="${!var:-}"
    if [ -n "$home" ]; then target+=("$v=$home"); fi
  done
fi
if [ "${#attach[@]}" -eq 0 ] || [ "${#target[@]}" -eq 0 ]; then
  echo "pass --attach <label>=<jdk-home> and --target <label>=<java-home>, or set JDK11_HOME/JDK17_HOME/JDK21_HOME and JAVA7_HOME/JAVA8_HOME/JAVA21_HOME" >&2
  exit 2
fi
if [ ! -f "$agent" ]; then echo "agent jar not found: $agent (build first or drop --skip-build)" >&2; exit 2; fi
if [ ! -f "$demo" ]; then echo "demo jar not found: $demo (build first or drop --skip-build)" >&2; exit 2; fi

if [ "$skip_build" != 1 ]; then
  "$root/mvnw" -B -q -DskipTests package || { echo "build failed" >&2; exit 1; }
fi

attach_labels=()
attach_javas=()
for entry in "${attach[@]}"; do
  label="${entry%%=*}"
  home="${entry#*=}"
  java="$home/bin/java"
  if [ ! -x "$java" ]; then echo "attach JDK $label '$home' has no executable bin/java" >&2; exit 2; fi
  attach_labels+=("$label")
  attach_javas+=("$java")
done
target_labels=()
target_javas=()
for entry in "${target[@]}"; do
  label="${entry%%=*}"
  home="${entry#*=}"
  java="$home/bin/java"
  if [ ! -x "$java" ]; then echo "target Java $label '$home' has no executable bin/java" >&2; exit 2; fi
  target_labels+=("$label")
  target_javas+=("$java")
done

attach_source="$root/attach-tests/AttachAgent.java"
log_dir="$(mktemp -d)"
token="probe"
rows=()
failed=0
combo=0
target_pid=""
cleanup() {
  if [ -n "$target_pid" ] && kill -0 "$target_pid" 2>/dev/null; then
    kill -9 "$target_pid" 2>/dev/null || true
  fi
  rm -rf "$log_dir"
}
trap cleanup EXIT

health_check() {
  local port="$1"
  local attempts=$((timeout_seconds * 4))
  local i=0
  local body=""
  while [ "$i" -lt "$attempts" ]; do
    body="$(curl -fsS --max-time 2 -H "X-SwingPilot-Token: $token" \
      "http://127.0.0.1:$port/health" 2>/dev/null)" || body=""
    if printf '%s' "$body" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"ok"' \
        && printf '%s' "$body" | grep -Eq '"titles"[[:space:]]*:[^]]*"SwingPilot Demo"'; then
      return 0
    fi
    sleep 0.25
    i=$((i + 1))
  done
  return 1
}

tindex=0
while [ "$tindex" -lt "${#target_javas[@]}" ]; do
  aindex=0
  while [ "$aindex" -lt "${#attach_javas[@]}" ]; do
    combo=$((combo + 1))
    port=$((base_port + combo - 1))
    while (echo >/dev/tcp/127.0.0.1/"$port") 2>/dev/null; do port=$((port + 1)); done
    tag="combo-$combo"
    target_out="$log_dir/$tag-target.out"
    target_err="$log_dir/$tag-target.err"
    attach_out="$log_dir/$tag-attach.out"
    attach_err="$log_dir/$tag-attach.err"
    : > "$target_out"
    : > "$target_err"
    : > "$attach_out"
    : > "$attach_err"
    result="ok"
    notes=""
    target_pid=""
    target_args=()
    if [ -n "$target_jvm_args" ]; then
      # shellcheck disable=SC2206
      target_args=($target_jvm_args)
    fi
    "${target_javas[$tindex]}" ${target_args[@]+"${target_args[@]}"} -jar "$demo" >"$target_out" 2>"$target_err" &
    target_pid=$!
    sleep 1.2
    if ! kill -0 "$target_pid" 2>/dev/null; then
      result="FAILED"
      notes="demo exited early"
    else
      "${attach_javas[$aindex]}" "$attach_source" "$target_pid" "$agent" "port=$port,token=$token" \
        >"$attach_out" 2>"$attach_err" &
      attach_pid=$!
      waited=0
      limit=$((timeout_seconds * 5))
      while kill -0 "$attach_pid" 2>/dev/null && [ "$waited" -lt "$limit" ]; do
        sleep 0.2
        waited=$((waited + 1))
      done
      if kill -0 "$attach_pid" 2>/dev/null; then
        kill -9 "$attach_pid" 2>/dev/null || true
        wait "$attach_pid" 2>/dev/null || true
        result="FAILED"
        notes="AttachAgent timed out after $timeout_seconds s"
      else
        wait "$attach_pid"
        attach_status=$?
        if [ "$attach_status" -ne 0 ]; then
          result="FAILED"
          notes="AttachAgent exit $attach_status"
        elif ! health_check "$port"; then
          result="FAILED"
          notes="endpoint did not report status ok and the demo window"
        fi
      fi
    fi

    if [ -n "$target_pid" ]; then
      kill -9 "$target_pid" 2>/dev/null || true
      wait "$target_pid" 2>/dev/null || true
      target_pid=""
    fi

    warnings="$(grep -Eh 'WARNING|Warning|warning:|^NOTE:' "$target_err" "$attach_err" 2>/dev/null \
      | grep -v '^\[swingpilot\]' | tr '\n' ' ' | tr -s ' ')"
    warnings="${warnings# }"
    warnings="${warnings% }"
    if [ -n "$warnings" ]; then
      if [ -n "$notes" ]; then notes="$notes; "; else notes=""; fi
      notes="$notes$warnings"
    fi
    if [ "$result" != "ok" ]; then
      failed=1
      details="$( { tail -n 3 "$attach_err" 2>/dev/null; tail -n 5 "$target_err" 2>/dev/null; } \
        | grep -v '^[[:space:]]*$' | tr '\n' ' ' | tr -s ' ' )"
      details="${details# }"
      details="${details% }"
      if [ -n "$details" ]; then
        if [ -n "$notes" ]; then notes="$notes; "; else notes=""; fi
        notes="$notes$details"
      fi
    fi
    notes="${notes//|//}"
    notes="${notes//$'\r'/}"
    notes="${notes//$'\n'/ }"
    if [ -n "$notes" ]; then
      echo "attach JDK ${attach_labels[$aindex]} -> demo Java ${target_labels[$tindex]}: $result ($notes)"
    else
      echo "attach JDK ${attach_labels[$aindex]} -> demo Java ${target_labels[$tindex]}: $result"
    fi
    rows+=("| ${attach_labels[$aindex]} | ${target_labels[$tindex]} | $result | $notes |")
    aindex=$((aindex + 1))
  done
  tindex=$((tindex + 1))
done

echo
echo "| Attach JDK | Target Java | Result | Notes |"
echo "|---|---|---|---|"
for row in "${rows[@]}"; do echo "$row"; done
if [ "$failed" != 0 ]; then
  echo "at least one attach combination failed" >&2
  exit 1
fi
echo "all attach combinations passed"
