#!/usr/bin/env bash
# usage: run.sh <platform-alias> [machine-name]
#   platform-alias: mac-arm | mac | linux | win (the deps.edn JavaFX alias)
#   machine-name:   the output folder under .local/jvm-flags/ (default: the alias)
# Env: BENCH_REPS (5), BENCH_WARM_S (15), BENCH_MEASURE_S (60), BENCH_WORKLOADS ("12 200"),
#      BENCH_ARMS ("base fixed4g pretouch tuned pause10"), BENCH_SEED (42),
#      BENCH_POLL_S (120), BENCH_GATE_WINDOW_S (10), BENCH_GATE_QUIET_WINDOWS (3), BENCH_MAX_WAIT_S (14400),
#      BENCH_OUT_ROOT (.local/jvm-flags), BENCH_PLAN_ONLY (1: print the schedule and exit),
#      BENCH_NO_GATE (1: no busy-JVM gate or discard, for a smoke test only)
# One fresh JVM per run. Before each run, the gate waits until no other java process
# used more than 25% of a core in any of BENCH_GATE_QUIET_WINDOWS consecutive
# BENCH_GATE_WINDOW_S windows (polling every BENCH_POLL_S while one does); a run
# during which one did is discarded and redone. More than BENCH_MAX_WAIT_S without a
# kept run, counting discarded runs as waiting, stops the script (exit 2). A
# finished run's raw EDN is kept, so rerunning resumes.
set -euo pipefail

platform=${1:?usage: run.sh <platform-alias> [machine-name]}
machine=${2:-$platform}
root=$(git rev-parse --show-toplevel)
cd "$root"
dir=plans/2026-12-21-gc-rerun/bench
out=${BENCH_OUT_ROOT:-$root/.local/jvm-flags}/$machine
reps=${BENCH_REPS:-5}
warm=${BENCH_WARM_S:-15}
measure=${BENCH_MEASURE_S:-60}
workloads=${BENCH_WORKLOADS:-"12 200"}
arms=${BENCH_ARMS:-"base fixed4g pretouch tuned pause10"}
seed=${BENCH_SEED:-42}
poll_s=${BENCH_POLL_S:-120}
window_s=${BENCH_GATE_WINDOW_S:-10}
max_wait_s=${BENCH_MAX_WAIT_S:-14400}
quiet_windows=${BENCH_GATE_QUIET_WINDOWS:-3}
busy_pct=25

shipped="-XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:CompileThresholdScaling=0.1"

arm_flags() {
  case $1 in
    base) echo "" ;;
    fixed4g) echo "-Xms4g -Xmx4g" ;;
    pretouch) echo "-Xms4g -Xmx4g -XX:+AlwaysPreTouch" ;;
    tuned) echo "-Xms4g -Xmx4g -XX:+AlwaysPreTouch -XX:InitiatingHeapOccupancyPercent=35 -XX:G1ReservePercent=15 -XX:+DisableExplicitGC" ;;
    pause10) echo "-XX:MaxGCPauseMillis=10" ;;
    zgc) echo "-XX:-UseG1GC -XX:+UseZGC" ;;
    zgc1) echo "-XX:-UseG1GC -XX:+UseZGC -XX:ConcGCThreads=1" ;;
    zgcsoft) echo "-XX:-UseG1GC -XX:+UseZGC -XX:SoftMaxHeapSize=1g" ;;
    *) echo "unknown arm $1" >&2; exit 1 ;;
  esac
}

schedule() {
  local cells=()
  for n in $workloads; do for a in $arms; do cells+=("$a:$n"); done; done
  printf '%s\n' "${cells[@]}" | awk -v reps="$reps" -v seed="$seed" '
    { cell[NR] = $0 }
    END {
      x = seed
      for (r = 1; r <= reps; r++) {
        for (i = 1; i <= NR; i++) order[i] = cell[i]
        for (i = NR; i > 1; i--) {
          x = (x * 16807) % 2147483647
          j = 1 + (x % i)
          t = order[i]; order[i] = order[j]; order[j] = t
        }
        for (i = 1; i <= NR; i++) { split(order[i], p, ":"); print r, p[1], p[2] }
      }
    }'
}

java_cpu_secs() {
  ps -axo pid=,time=,comm= | awk '$NF ~ /(^|\/)java$/ {
    t = $2; d = 0
    if (index(t, "-")) { split(t, a, "-"); d = a[1]; t = a[2] }
    n = split(t, f, ":"); s = 0
    for (i = 1; i <= n; i++) s = s * 60 + f[i]
    print $1, s + d * 86400 }'
}

descendants() {
  local p=$1
  echo "$p"
  for c in $(pgrep -P "$p" 2>/dev/null || true); do descendants "$c"; done
}

busy_others() {
  local exclude=" ${1:-} " a b
  a=$(java_cpu_secs)
  sleep "$window_s"
  b=$(java_cpu_secs)
  awk -v w="$window_s" -v lim="$busy_pct" -v ex="$exclude" '
    FNR == NR { a[$1] = $2; next }
    { pct = 100 * ($2 - ($1 in a ? a[$1] : 0)) / w
      if (pct > lim && index(ex, " " $1 " ") == 0) printf "%s(%.0f%%) ", $1, pct }' \
    <(echo "$a") <(echo "$b")
}

log() { echo "$(date '+%F %T') $*" | tee -a "$out/gate.log"; }

wait_start=""

give_up_check() {
  if [ -n "$wait_start" ] && [ $(( $(date +%s) - wait_start )) -ge "$max_wait_s" ]; then
    log "gate: gave up, $max_wait_s s without a quiet machine and a kept run"
    exit 2
  fi
}

gate() {
  local busy quiet
  if [ "${BENCH_NO_GATE:-}" = 1 ]; then return 0; fi
  while true; do
    give_up_check
    quiet=0
    busy=""
    while [ "$quiet" -lt "$quiet_windows" ]; do
      busy=$(busy_others "")
      if [ -n "$busy" ]; then break; fi
      quiet=$((quiet + 1))
    done
    if [ -z "$busy" ]; then
      if [ -n "$wait_start" ]; then log "gate: quiet, $(( $(date +%s) - wait_start )) s since the last kept run or quiet machine"; fi
      return 0
    fi
    if [ -z "$wait_start" ]; then wait_start=$(date +%s); fi
    log "gate: waiting, busy JVMs: $busy"
    give_up_check
    sleep "$poll_s"
  done
}

mkdir -p "$out/raw" "$out/gc" "$out/log" "$out/discarded"

if [ "${BENCH_PLAN_ONLY:-}" = 1 ]; then schedule; exit 0; fi

{
  echo "date: $(date '+%F %T')"
  echo "revision: $(git rev-parse HEAD) ($(git branch --show-current))"
  echo "platform: $platform  machine: $machine"
  echo "uname: $(uname -a)"
  echo "warm: $warm s  measure: $measure s  reps: $reps  workloads: $workloads  arms: $arms  seed: $seed"
  java -version 2>&1
} >"$out/meta-$(date +%Y%m%d-%H%M%S).txt"

deps="{:aliases {:jvm-flags-bench {:main-opts [\"-i\" \"$dir/probe.clj\" \"-e\" \"(jvm-flags-bench.probe/-main)\"]}}}"

run_one() {
  local rep=$1 arm=$2 n=$3 tag=$4 attempt=$5 flags pid mon busyfile status
  flags="$shipped $(arm_flags "$arm")"
  busyfile="$out/log/$tag.busy"
  : >"$busyfile"
  run_start=$(date +%s)
  local jflags=()
  for f in $flags; do jflags+=("-J$f"); done
  BENCH_N="$n" BENCH_WARM_S="$warm" BENCH_MEASURE_S="$measure" BENCH_TAG="$tag" \
  BENCH_OUT="$out" BENCH_ARM="$arm" BENCH_REP="$rep" \
    clojure -Srepro "${jflags[@]}" \
      "-J-Xlog:gc*,safepoint:file=$out/gc/$tag.log:uptime,level,tags" \
      -Sdeps "$deps" -M:"$platform":test-timing:jvm-flags-bench \
      >"$out/log/$tag.log" 2>&1 &
  pid=$!
  (
    if [ "${BENCH_NO_GATE:-}" = 1 ]; then exit 0; fi
    while kill -0 "$pid" 2>/dev/null; do
      b=$(busy_others "$(descendants "$pid" | tr '\n' ' ')")
      if [ -n "$b" ]; then echo "$(date '+%T') $b" >>"$busyfile"; fi
    done
  ) &
  mon=$!
  status=0
  wait "$pid" || status=$?
  wait "$mon" 2>/dev/null || true
  grep -E '^bench ' "$out/log/$tag.log" || tail -20 "$out/log/$tag.log"
  if [ -s "$busyfile" ]; then
    log "discard $tag attempt $attempt: another JVM was busy: $(tr '\n' ' ' <"$busyfile")"
    for f in raw/$tag.edn gc/$tag.log log/$tag.log log/$tag.busy; do
      if [ -e "$out/$f" ]; then mv "$out/$f" "$out/discarded/${f//\//-}.a$attempt"; fi
    done
    if [ -z "$wait_start" ]; then wait_start=$run_start; fi
    return 1
  fi
  rm -f "$busyfile"
  if [ "$status" -ne 0 ] || [ ! -s "$out/raw/$tag.edn" ]; then
    log "run $tag failed with exit $status, see $out/log/$tag.log"
    exit 1
  fi
  log "done $tag"
  wait_start=""
  return 0
}

while read -r rep arm n; do
  tag="$arm-n$n-r$rep"
  if [ -s "$out/raw/$tag.edn" ]; then echo "skip $tag (done)"; continue; fi
  attempt=1
  while true; do
    gate
    log "start $tag attempt $attempt: $shipped $(arm_flags "$arm")"
    if run_one "$rep" "$arm" "$n" "$tag" "$attempt"; then break; fi
    attempt=$((attempt + 1))
  done
done < <(schedule)
log "all runs done"
