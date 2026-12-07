#!/bin/zsh
# One timing round under the shared lock (fc-timing.lock), the protocol of
# 2026-12-03 23:28: first wait (checking every 30 s, at most 15 minutes)
# for the 1-minute load average under 6, then take the lock; if the load is
# 8 or more once the lock is ours and the 15 minutes aren't up, give the
# lock back and wait again. Then the app's JVM flags (ZGC, NewRatio=1; :dev's
# CompileThresholdScaling=0.1), each probe before then after, each in a
# fresh JVM. The load (uptime, CPU, the java processes) is recorded before
# and after; the lock is released on any exit; no JVM starts after 7
# minutes and each gets at most 150 s, so the lock is held under 10 minutes.
#   zsh scratch/round_quiet.sh <n>
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
root=/Users/zubair/.paseo/worktrees/10kfsslo
lock=$root/fc-timing.lock
out=$root/fcb2-after/scratch/results
n=${1:-1}
log=$out/round-$n-load.txt
mkdir -p $out

load1() { sysctl -n vm.loadavg | awk '{print $2}' }

t0=$SECONDS
deadline=$(( SECONDS + 900 ))
mine=no
while [[ $mine == no ]]; do
  while (( $(load1) >= 6.0 && SECONDS < deadline )); do sleep 30; done
  until mkdir $lock 2>/dev/null; do sleep 15; done
  if (( $(load1) < 8.0 || SECONDS >= deadline )); then
    mine=yes
  else
    rmdir $lock
    sleep 30
  fi
done
trap 'rmdir $lock 2>/dev/null' EXIT
trap 'rmdir $lock 2>/dev/null; exit 1' INT TERM HUP
start=$SECONDS
quiet=$(( $(load1) < 6.0 ? 1 : 0 ))

{
  echo "== round $n, lock taken $(date '+%H:%M:%S') after waiting $(( start - t0 )) s; 1-min load $(load1) ($( (( quiet )) && echo 'under 6' || echo 'NOT under 6: the 15-minute wait ran out or the load rose'))"
  uptime
  top -l 1 -n 0 | grep "CPU usage"
  ps -Ao pid,pcpu,etime,args | grep [j]ava | cut -c1-120
} > $log

for probe in fx busy; do
  for side in before after; do
    if (( SECONDS - start > 420 )); then
      echo "$probe $side SKIPPED: the round is at $(( SECONDS - start )) s" >> $log
      continue
    fi
    cd $root/fcb2-$side
    script=scratch/fx_probe.clj
    [[ $probe == busy ]] && script=scratch/copy_map.clj
    echo "$probe $side start $(date '+%H:%M:%S') load $(load1)" >> $log
    timeout 150 clj -J-XX:+UseZGC -J-XX:NewRatio=1 -J-Dprobe.out=$out/$probe-app-$side-$n.edn \
        -M:mac-arm:dev -i $script > $out/$probe-app-$side-$n.txt 2>&1
    rc=$?
    echo "$probe $side end   $(date '+%H:%M:%S') load $(load1) exit $rc" >> $log
  done
done

{
  echo "== round $n, lock released $(date '+%H:%M:%S'), held $(( SECONDS - start )) s"
  uptime
  top -l 1 -n 0 | grep "CPU usage"
  ps -Ao pid,pcpu,etime,args | grep [j]ava | cut -c1-120
} >> $log
