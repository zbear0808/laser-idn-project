#!/usr/bin/env bash
# One walk: walk.sh <out-dir> [--rig-only]. walks.py calls it, with the job's text in <out-dir>/card.md.
# --rig-only: the app alone, on the display named in <out-dir>/display, until <out-dir>/ctl/quit exists.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; repo="$(cd "$here/../../.." && pwd)"
out="$(mkdir -p "$1" && cd "$1" && pwd)"; mode="${2:-}"
tools="$("$here/setup.sh")"; root="$tools/root"
model="${UI_WALK_MODEL:-us.anthropic.claude-opus-5-6}"; provider="${UI_WALK_PROVIDER:-amazon-bedrock}"
mkdir -p "$out/ctl" "$out/shots" "$out/empty"; rm -f "$out"/ctl/* "$out/display"
git -C "$repo" rev-parse HEAD > "$out/commit"
start="${UI_WALK_START:-first-light}"
[ -f "$start" ] && { cp "$start" "$out/start-project"; start="$out/start-project"; }
xenv=(env -u WAYLAND_DISPLAY "LD_LIBRARY_PATH=$root/usr/lib/x86_64-linux-gnu" "PATH=$root/usr/bin:$PATH")
pids=()
cleanup() { touch "$out/ctl/quit"; for i in $(seq 40); do kill -0 "${app:-0}" 2>/dev/null || break; sleep 0.25; done
            for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done; }
trap cleanup EXIT
# The X server picks a free display itself and writes its number once it is up.
"${xenv[@]}" Xvfb -displayfd 3 -screen 0 1536x960x24 -nolisten tcp 3> "$out/display" > "$out/xvfb.log" 2>&1 & pids+=($!)
for i in $(seq 100); do [ -s "$out/display" ] && break; sleep 0.1; done
[ -s "$out/display" ] || { echo "no virtual display:" >&2; tail -5 "$out/xvfb.log" >&2; exit 1; }
export DISPLAY=":$(cat "$out/display")"
"${xenv[@]}" "XDG_CONFIG_DIRS=$root/etc/xdg" "XDG_DATA_DIRS=$root/usr/share:/usr/share" openbox --config-file "$here/openbox.xml" > "$out/openbox.log" 2>&1 & pids+=($!)
export CLJ_CACHE="$out/cpcache"
(cd "$repo" && clojure -P -M:linux:dev:probe >&2)
# The app: no network, a home folder of its own, the repo read-only.
ro=(); for d in "$HOME/.m2" "$HOME/.gitlibs" "$HOME/.clojure" "$JAVA_HOME" "$(dirname "$(dirname "$(readlink -f "$(command -v clojure)")")")"; do
  [ -e "$d" ] && ro+=(--ro-bind "$d" "$d"); done
bwrap --die-with-parent --unshare-net --ro-bind / / --dev /dev --proc /proc --tmpfs /tmp --tmpfs "$HOME" "${ro[@]}" \
  --ro-bind "$repo" "$repo" --ro-bind /tmp/.X11-unix /tmp/.X11-unix --bind "$out" "$out" --chdir "$repo" \
  env -u WAYLAND_DISPLAY GDK_BACKEND=x11 GTK_USE_PORTAL=0 \
  clojure -J-Dprism.order=sw -J-Dlaser-show.dev=false -J-Xmx1200m "-J-Dui-walk.ctl=$out/ctl" \
  "-J-Dui-walk.start=$start" "-J-Dui-walk.lasers=${UI_WALK_LASERS-Stage Left, Stage Right}" \
  -M:linux:dev:probe "$here/app.clj" > "$out/app.log" 2>&1 & app=$!; pids+=($app)
for i in $(seq 600); do [ -e "$out/ctl/ready" ] && break; kill -0 $app 2>/dev/null || { tail -20 "$out/app.log" >&2; exit 1; }; sleep 0.5; done
[ -e "$out/ctl/ready" ] || { echo "the app never became ready" >&2; exit 1; }
if [ "$mode" = --rig-only ]; then echo "ready on $DISPLAY"; wait $app; exit 0; fi
export UI_WALK_OUT="$out" UI_WALK_ROOT="$root"
cd "$out/empty"
agent() { timeout "${UI_WALK_TIMEOUT:-5400}" pi -p --mode json --provider "$provider" --model "$model" --thinking medium \
  --no-builtin-tools --no-mcp --no-extensions --no-skills --no-prompt-templates --no-context-files --no-approve \
  --session-dir "$out/session" --system-prompt "$(cat "${UI_WALK_RULES:-$here/persona-rules.md}")" -e "$here/hands.ts" \
  "$@" >> "$out/agent.jsonl" 2>> "$out/agent.err" || echo "pi exited $?" >&2; }
agent "$(cat "$out/card.md")"
# A request that fails (credentials, a dropped connection) ends pi: the app is still up, so go on from there.
for try in $(seq 8); do
  [ -e "$out/result.txt" ] && break
  echo "resuming, try $try" >&2; sleep 15
  agent --continue "You were interrupted for a moment. The program is as you left it. Look, and go on."
done
[ -e "$out/result.txt" ] || { echo "no report" >&2; exit 1; }
echo "$(cat "$out/result.txt")"
