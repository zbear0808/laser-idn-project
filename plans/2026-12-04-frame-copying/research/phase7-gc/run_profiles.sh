#!/bin/bash
# CPU profiles (async-profiler itimer, through clj-async-profiler) of the
# stress part of scratch/gc/gc_probe.clj: the stages on frames built once
# ("built") and the engine path on fresh ticks ("fresh"), one JVM per
# configuration, in one lock hold (not timing: no load gate).
#   scratch/gc/run_profiles.sh zgc g1 zgc-pretouch
# Collapsed stacks and flamegraphs go to debug-output/profiling/; summarise
# them with scratch/gc/stacks.py.
set -u
cd "$(dirname "$0")/../.."
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
LOCK=/Users/zubair/.paseo/worktrees/10kfsslo/fc-timing.lock
OUT=debug-output/gc
mkdir -p "$OUT" debug-output/profiling
flags() {
  case $1 in
    zgc)          echo "-J-XX:+UseZGC -J-XX:NewRatio=1" ;;
    zgc-pretouch) echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-XX:+AlwaysPreTouch -J-Xms2g -J-Xmx2g" ;;
    zgc-xms)      echo "-J-XX:+UseZGC -J-XX:NewRatio=1 -J-Xms2g -J-Xmx2g" ;;
    g1)           echo "-J-XX:+UseG1GC" ;;
    *) echo "unknown config $1" >&2; exit 2 ;;
  esac
}
until mkdir "$LOCK" 2>/dev/null; do sleep 15; done
trap 'rmdir "$LOCK" 2>/dev/null' EXIT
{ echo "-- profiles lock taken $(date '+%H:%M:%S') [$*]: $(uptime)"; ps -Ao pid,pcpu,etime,args | grep '[j]ava' | cut -c1-120; } >> "$OUT/holds.txt"
for c in "$@"; do
  f=$(flags "$c")
  # shellcheck disable=SC2086
  clj $f -J-Dprobe.only=stress -J-Dprobe.profile=built,fresh -J-Dclj-async-profiler.output-dir=./debug-output/profiling \
    -M:mac-arm:dev -i scratch/gc/gc_probe.clj 2>&1 | grep -v -e '^WARNING' -e 'CVDisplayLink' -e 'Reflection warning' -e 'INFO' \
    > "$OUT/profile-$c.txt"
done
{ echo "-- profiles lock released $(date '+%H:%M:%S') [$*]: $(uptime)"; } >> "$OUT/holds.txt"
rmdir "$LOCK"
trap - EXIT
