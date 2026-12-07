#!/bin/zsh
# The timing protocol as of 2026-12-03 23:35: before taking the shared lock,
# wait until the 1-minute load average is under 6 (checked every 30 s, at
# most 15 minutes, then time anyway and log it). Then the lock; a watchdog
# kills the JVMs after 9 minutes so it is never held 10; released on exit.
# Redoes scratch/fc_cost.clj's frame-level timings (run_timing.sh ran at load
# 25-60): G1 (the defaults), then ZGC (the app's), a fresh JVM each.
set -u
LOCK=/Users/zubair/.paseo/worktrees/10kfsslo/fc-timing.lock
LOG=debug-output/timing3-log.txt
cd /Users/zubair/.paseo/worktrees/10kfsslo/fcr4
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
DEPS="$(cat scratch/deps.edn)"
ONLY='^(make frame|read nth\+double|read \(p t/X\)|read hinted|scale) (?!.*(alternating|PV, VP5|proxy))'
echo "start $(date)" >> $LOG
START=$(date +%s)
gate=timed-out
while true; do
  load=$(sysctl -n vm.loadavg | awk '{print $2}')
  waited=$(( $(date +%s) - START ))
  if awk -v l="$load" 'BEGIN { exit !(l < 6) }'; then gate=passed; else gate=timed-out; fi
  if [ $gate = passed ] || [ $waited -ge 900 ]; then
    # The lock, then the load again: a long wait for the lock can make the
    # first check stale. Give the lock back and wait again while the load
    # is 6 or more and the 15 minutes aren't up
    until mkdir $LOCK 2>/dev/null; do sleep 15; done
    load=$(sysctl -n vm.loadavg | awk '{print $2}')
    waited=$(( $(date +%s) - START ))
    if awk -v l="$load" 'BEGIN { exit !(l < 6) }' || [ $waited -ge 900 ]; then break; fi
    echo "  took the lock at load $load ($(date +%T)): gave it back" >> $LOG
    rmdir $LOCK
  else
    echo "  1-min load $load at $(date +%T): waiting" >> $LOG
  fi
  sleep 30
done
if awk -v l="$load" 'BEGIN { exit !(l < 6) }'; then gate=passed; else gate="timed out after $waited s"; fi
trap 'rmdir $LOCK; echo "released $(date)" >> $LOG; uptime >> $LOG' EXIT INT TERM
echo "load gate $gate (1-min load $load)" >> $LOG
echo "acquired $(date)" >> $LOG
uptime >> $LOG
( sleep 540; pkill -f "fc.time=true" ) &
WATCHDOG=$!
clj -J-Dfc.time=true "-J-Dfc.only=$ONLY" -J-Dglass.platform=headless -J-Djava.awt.headless=true -Sdeps "$DEPS" -M:mac-arm:dev:fcj -i scratch/fc_cost.clj > debug-output/cost-time-g1-quiet.txt 2>&1
echo "g1 done $(date)" >> $LOG
uptime >> $LOG
clj -J-Dfc.time=true "-J-Dfc.only=$ONLY" -J-XX:+UseZGC -J-XX:NewRatio=1 -J-Dglass.platform=headless -J-Djava.awt.headless=true -Sdeps "$DEPS" -M:mac-arm:dev:fcj -i scratch/fc_cost.clj > debug-output/cost-time-zgc-quiet.txt 2>&1
echo "zgc done $(date)" >> $LOG
uptime >> $LOG
kill $WATCHDOG 2>/dev/null
