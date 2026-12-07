#!/bin/bash
# The timed runs: each one JVM under the shared lock, taken for that run
# alone (so never near 10 minutes), interleaved before, after, before, after.
# The lock is taken only once the 1-minute load average is under 6 (checked
# every 30 s); after 15 minutes of higher load the run goes ahead at
# whatever load, and the log says so.
#   scratch/fos_timed.sh "<side>:<gc>:<round>" …
# Logs uptime and the java processes before and after each run into
# debug-output/fos/timing.txt of the after worktree.
root=/Users/zubair/.paseo/worktrees/10kfsslo
lock=$root/fc-timing.lock
log=$root/fcb1-after/debug-output/fos/timing.txt
mkdir -p "$(dirname "$log")"
snap() { { echo "== $1 $(date '+%H:%M:%S')"; uptime; ps -Ao pid,pcpu,etime,args | grep '[j]ava' | cut -c1-120; } >> "$log"; }
load1() { sysctl -n vm.loadavg | awk '{print $2}'; }
low() { awk -v l="$(load1)" 'BEGIN { exit !(l < 6) }'; }
held=0
release() { if [ $held = 1 ]; then rmdir "$lock" 2>/dev/null; held=0; echo "released $(date +%H:%M:%S)" >> "$log"; fi; }
trap 'release' EXIT
trap 'release; exit 1' INT TERM
for spec in "$@"; do
  IFS=: read -r side gc round <<< "$spec"
  tag="$side-$gc-r$round"
  high=0
  while :; do
    if low || [ $high -ge 900 ]; then
      if mkdir "$lock" 2>/dev/null; then break; fi
      sleep 15
    else
      sleep 30; high=$((high + 30))
    fi
  done
  held=1
  if low; then gate="load under 6"; else gate="LOAD $(load1) AFTER 15 MIN OVER 6: timed anyway"; fi
  echo "acquired $(date +%H:%M:%S) for $tag ($gate, ${high}s waited for load)" >> "$log"
  snap "before $tag"
  "$root/fcb1-$side/scratch/fos_run.sh" "$root/fcb1-$side" "$tag" "$gc" >> "$log" 2>&1 &
  run=$!
  start=$(date +%s)
  while kill -0 $run 2>/dev/null; do
    sleep 5
    if [ $(( $(date +%s) - start )) -gt 560 ]; then
      pkill -f "fos.tag=$tag"; echo "KILLED $tag: over 9 min 20 s" >> "$log"
    fi
  done
  wait $run
  snap "after $tag"
  release
  # Others polling the lock every 15 s get their turn between runs
  sleep 20
done
echo "schedule done $(date +%H:%M:%S)" >> "$log"
