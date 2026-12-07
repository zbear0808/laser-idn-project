#!/bin/bash
# Bytes, not time: gc_probe.clj with escape analysis off (the allocation
# scorecard's way) at a fifth of its calls, for the collectors with and
# without compact object headers. Bytes don't depend on the load, so there
# is no load gate; it holds the lock (~3 min) so it doesn't disturb anyone's
# timing. Output: debug-output/gc/bytes-<config>.txt
set -u
cd "$(dirname "$0")/../.."
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
LOCK=/Users/zubair/.paseo/worktrees/10kfsslo/fc-timing.lock
OUT=debug-output/gc
until mkdir "$LOCK" 2>/dev/null; do sleep 15; done
trap 'rmdir "$LOCK" 2>/dev/null' EXIT
echo "-- bytes lock taken $(date '+%H:%M:%S'): $(uptime)" >> "$OUT/holds.txt"
for c in "g1:-J-XX:+UseG1GC" "g1-coh:-J-XX:+UseG1GC -J-XX:+UseCompactObjectHeaders" \
         "zgc:-J-XX:+UseZGC -J-XX:NewRatio=1" "zgc-coh:-J-XX:+UseZGC -J-XX:NewRatio=1 -J-XX:+UseCompactObjectHeaders" \
         "serial:-J-XX:+UseSerialGC" "serial-coh:-J-XX:+UseSerialGC -J-XX:+UseCompactObjectHeaders"; do
  name=${c%%:*}; f=${c#*:}
  # shellcheck disable=SC2086
  clj $f -J-XX:-DoEscapeAnalysis -J-Dprobe.scale=0.2 -M:mac-arm:dev -i scratch/gc/gc_probe.clj 2>&1 \
    | grep -v -e '^WARNING' -e 'CVDisplayLink' -e 'Reflection warning' -e 'INFO' > "$OUT/bytes-$name.txt"
done
echo "-- bytes lock released $(date '+%H:%M:%S'): $(uptime)" >> "$OUT/holds.txt"
rmdir "$LOCK"
trap - EXIT
