#!/bin/zsh
# One round of the frame-generation probe, under the shared timing lock:
# before (fcb3-before, 6e4c7854), then after (fcb3-after, b3a22dc8), with the
# app's GC flags. Usage: scratch/run-round.sh <round>
round=$1
ROOT=/Users/zubair/.paseo/worktrees/10kfsslo
LOCK=$ROOT/fc-timing.lock
LOG=$ROOT/fcb3-after/debug-output/framegen-rounds.log
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

load() {
  echo "== $1 $(date '+%Y-%m-%d %H:%M:%S')"
  uptime
  ps -Ao pid,pcpu,etime,args | grep '[j]ava' | cut -c1-120
}

loadavg() { sysctl -n vm.loadavg | awk '{print $2}' }

# The protocol (2026-12-03, 23:3x): before taking the lock, wait until the
# 1-min load is under MAXLOAD (6), checking every 30 s, at most MAXWAIT s
# (15 min) in all; then time anyway, and say so. If the load rose while
# waiting for the lock, give it back and wait again (within the same 15 min).
MAXLOAD=${MAXLOAD:-6}
MAXWAIT=${MAXWAIT:-900}
started=$SECONDS
gate="passed"
while true; do
  while (( $(loadavg) >= MAXLOAD )); do
    if (( SECONDS - started >= MAXWAIT )); then gate="TIMED OUT (load $(loadavg) after $MAXWAIT s): timed anyway"; break; fi
    sleep 30
  done
  until mkdir $LOCK 2>/dev/null; do sleep 15; done
  if (( $(loadavg) < MAXLOAD )) || [[ $gate != passed ]]; then break; fi
  if (( SECONDS - started >= MAXWAIT )); then gate="TIMED OUT (load $(loadavg) after $MAXWAIT s): timed anyway"; break; fi
  rmdir $LOCK
  sleep 30
done
trap 'rmdir $LOCK 2>/dev/null' EXIT INT TERM HUP
{
  echo "== round $round: lock acquired $(date '+%H:%M:%S') after $((SECONDS - started)) s; load gate <$MAXLOAD $gate; load now $(loadavg)"
  for side in before after; do
    cd $ROOT/fcb3-$side
    load "round $round $side start ($(git log --oneline -1 | cut -c1-8))"
    clj -J-XX:+UseZGC -J-XX:NewRatio=1 -J-Dframegen.tag=$side-r$round \
        -M:mac-arm:dev:test-ui-headless:probe scratch/probe-framegen.clj \
        > debug-output/framegen-$side-r$round.log 2>&1
    echo "exit $? ($side r$round)"
    load "round $round $side end"
  done
  echo "== round $round: lock released $(date '+%H:%M:%S')"
} >> $LOG 2>&1
