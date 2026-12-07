#!/bin/zsh
# Allocation counts the scorecard's way (escape analysis off, SerialGC): no
# timing lock needed. Before and after, each probe in a fresh JVM.
#   zsh scratch/counts.sh <tag>
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
root=/Users/zubair/.paseo/worktrees/10kfsslo
out=$root/fcb2-after/scratch/results
tag=${1:-1}
mkdir -p $out
for side in before after; do
  cd $root/fcb2-$side
  clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx2g -J-Dprobe.out=$out/fx-eaoff-$side-$tag.edn \
      -M:mac-arm:dev -i scratch/fx_probe.clj > $out/fx-eaoff-$side-$tag.txt 2>&1
  clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx2g -J-Dprobe.out=$out/busy-eaoff-$side-$tag.edn \
      -M:mac-arm:dev -i scratch/copy_map.clj > $out/busy-eaoff-$side-$tag.txt 2>&1
done
echo done
