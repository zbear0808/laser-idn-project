#!/bin/bash
# One JVM of scratch/frames_on_shows.clj in a worktree.
#   scratch/fos_run.sh <worktree> <tag> <eaoff|zgc|g1> [more -J flags]
# Writes debug-output/fos/<tag>.edn and .log in the worktree.
set -e
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
wt=$1; tag=$2; gc=$3; shift 3
common=(-J-Djavafx.enablePreview=true -J-Djavafx.suppressPreviewWarning=true -J--enable-native-access=ALL-UNNAMED
        -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true
        -J-Dlaser-show.rig-file=debug-output/fos/isolated/rig.edn -J-Dlaser-show.addons-dir=debug-output/fos/isolated/addons)
case $gc in
  eaoff) gcf=(-J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC);;
  zgc) gcf=(-J-XX:+UseZGC -J-XX:NewRatio=1);;
  g1) gcf=(-J-XX:+UseG1GC);;
  *) echo "gc: eaoff, zgc or g1"; exit 2;;
esac
cd "$wt"
mkdir -p debug-output/fos/isolated
clj "${common[@]}" "${gcf[@]}" -J-Dfos.tag="$tag" -J-Dfos.out="debug-output/fos/$tag.edn" "$@" \
    -M:mac-arm:dev -i scratch/frames_on_shows.clj > "debug-output/fos/$tag.log" 2>&1
grep -E "^fos |prewarmed|^wrote|ERRORS|Exception|Reflection warning, scratch" "debug-output/fos/$tag.log" | cut -c1-400 || true
