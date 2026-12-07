#!/bin/bash
# Runs scratch/gc/gc_probe.clj once per GC configuration under the shared
# timing lock (a hold runs 5 JVMs, ~5 min), with uptime, the java processes
# and swap before and after each hold.
#   HOLD=a scratch/gc/run_matrix.sh <round> <configs...>   e.g. 1 zgc g1 serial
# The timing protocol: before taking the lock, wait until the 1-minute load
# average is under 6, checking every 30 s, for at most 15 minutes, then time
# anyway and say so (holds.txt). Then wait for the lock. Every run records
# the load at its start and the probe's at each part; summarize.py leaves
# out runs above 8 as noisy.
# Output: debug-output/gc/r<round><hold>-<config>.txt and .gc.log; the
# holds' machine state in debug-output/gc/holds.txt.
set -u
cd "$(dirname "$0")/../.."
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
LOCK=/Users/zubair/.paseo/worktrees/10kfsslo/fc-timing.lock
OUT=debug-output/gc
HOLD=${HOLD:-}
mkdir -p "$OUT"
round=$1; shift

flags() {
  case $1 in
    zgc)            echo "-J-XX:+UseZGC -J-XX:NewRatio=1" ;;
    zgc-pretouch)   echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-XX:+AlwaysPreTouch -J-Xms2g -J-Xmx2g" ;;
    zgc-xms)        echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-Xms2g -J-Xmx2g" ;;
    zgc-coh)        echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-XX:+UseCompactObjectHeaders" ;;
    zgc-ct1)        echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-XX:CompileThresholdScaling=1.0" ;;
    g1)             echo "-J-XX:+UseG1GC" ;;
    g1-coh)         echo "-J-XX:+UseG1GC -J-XX:+UseCompactObjectHeaders" ;;
    g1-nocoops)     echo "-J-XX:+UseG1GC -J-XX:-UseCompressedOops" ;;
    parallel)       echo "-J-XX:+UseParallelGC" ;;
    serial)         echo "-J-XX:+UseSerialGC" ;;
    serial-coh)     echo "-J-XX:+UseSerialGC -J-XX:+UseCompactObjectHeaders" ;;
    serial-nocoops) echo "-J-XX:+UseSerialGC -J-XX:-UseCompressedOops" ;;
    shenandoah)     echo "-J-XX:+UseShenandoahGC" ;;
    *) echo "unknown config $1" >&2; exit 2 ;;
  esac
}

state() {
  { echo "-- $1 $(date '+%H:%M:%S') round $round$HOLD: $(uptime)"
    ps -Ao pid,pcpu,etime,args | grep '[j]ava' | cut -c1-120
    echo "   swap: $(sysctl -n vm.swapusage)"; } >> "$OUT/holds.txt"
}

load1() { sysctl -n vm.loadavg | awk '{print $2}'; }
below() { awk -v l="$(load1)" -v m="$1" 'BEGIN { exit !(l < m) }'; }

gate_start=$(date +%s)
until below 6; do
  if [ $(( $(date +%s) - gate_start )) -ge 900 ]; then
    state "load gate timed out after 15 min at load $(load1); timing anyway, [$*]"
    break
  fi
  sleep 30
done
until mkdir "$LOCK" 2>/dev/null; do sleep 15; done
trap 'rmdir "$LOCK" 2>/dev/null' EXIT
state "lock taken (load gate waited $(( $(date +%s) - gate_start )) s incl. the lock) [$*]"
for c in "$@"; do
  f=$(flags "$c")
  suffix=""; i=1
  while [ -e "$OUT/r$round$HOLD$suffix-$c.txt" ]; do i=$((i + 1)); suffix=$i; done
  name="r$round$HOLD$suffix-$c"
  {
    echo "== $c round $round$HOLD: $f"
    echo "   before: $(uptime)"
    # shellcheck disable=SC2086
    clj $f "-J-Xlog:gc:file=$OUT/$name.gc.log:uptime,level,tags" -M:mac-arm:dev -i scratch/gc/gc_probe.clj 2>&1 \
      | grep -v -e '^WARNING' -e 'CVDisplayLink' -e 'Reflection warning' -e 'INFO'
    echo "   after: $(uptime)"
  } > "$OUT/$name.txt"
done
state "lock released [$*]"
rmdir "$LOCK"
trap - EXIT
