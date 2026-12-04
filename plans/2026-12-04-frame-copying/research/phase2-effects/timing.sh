#!/bin/zsh
# Timing for phase 2: wait for the 1-minute load to fall under 6 (every 30 s,
# at most 15 minutes), then for the shared lock; before/after interleaved in
# fresh JVMs; the load recorded before each run.
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
LOCK=/Users/zubair/.paseo/worktrees/10kfsslo/fc-timing.lock
cd /Users/zubair/.paseo/worktrees/10kfsslo/fcr3
OUT=scratch/timing.txt
load1() { sysctl -n vm.loadavg | awk '{print $2}' }
{
  echo "waiting for load < 6 from $(date '+%H:%M:%S'), load $(load1)"
  waited=0
  while (( $(load1) >= 6.0 )) && (( waited < 900 )); do sleep 30; waited=$((waited + 30)); done
  if (( $(load1) >= 6.0 )); then echo "load still $(load1) after 15 minutes: timing anyway"; else echo "load $(load1) after ${waited} s"; fi
} > $OUT 2>&1
until mkdir $LOCK 2>/dev/null; do sleep 15; done
trap 'rmdir $LOCK 2>/dev/null' EXIT INT TERM
start=$(date +%s)
{
  echo "lock taken $(date '+%H:%M:%S'), load $(load1)"
  JOPTS=(-J-XX:+UseZGC -J-XX:NewRatio=1)
  for round in 1 2; do
    (( $(date +%s) - start > 480 )) && { echo "stopping: 8 minutes under the lock"; break; }
    git checkout -- src
    echo "== before (b3a22dc8), round $round, load $(load1)"
    timeout 200 clj $JOPTS -M:mac-arm:dev -i scratch/p2_time.clj 2>/dev/null | grep "µs"
    git apply scratch/proto-v3.patch
    echo "== after (v3), round $round, load $(load1)"
    timeout 200 clj $JOPTS -M:mac-arm:dev -i scratch/p2_time.clj 2>/dev/null | grep "µs"
  done
  git apply --check scratch/proto-v3.patch 2>/dev/null && git apply scratch/proto-v3.patch
  git diff --stat | tail -1
  echo "lock released $(date '+%H:%M:%S'), load $(load1), $(( $(date +%s) - start )) s under the lock"
} >> $OUT 2>&1
