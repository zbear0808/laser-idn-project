#!/bin/bash
# Sandbox test of scripts/check-trailers: a throwaway repo with one commit for each
# case. Touches nothing outside a mktemp folder.
# Usage: bash scripts/check_trailers_test.sh   (CHECK_TRAILERS=<script> tests another)
set -u
CHECK=${CHECK_TRAILERS:-"$(cd "$(dirname "$0")" && pwd -P)/check-trailers"}
SB=$(mktemp -d "${TMPDIR:-/tmp}/check-trailers-test.XXXXXX") || exit 2
trap 'rm -rf "$SB"' EXIT
export HOME="$SB" GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL="$SB/gitconfig"
printf '[user]\n  name = t\n  email = t@test.invalid\n[init]\n  defaultBranch = master\n' > "$GIT_CONFIG_GLOBAL"
unset GITHUB_ACTIONS
git init -q "$SB/repo" && cd "$SB/repo" || exit 2

FAILS=0
ORACLE=test-resources/idn-reference/frame.bin
STAGE=src/laser_show/animation/safety.clj

change() { # file, message
  mkdir -p "$(dirname "$1")" && echo "$RANDOM$RANDOM" >> "$1" && git add -A && git commit -qm "$2"
}
expect() { # what, exit code, warnings, check-trailers' arguments
  local what=$1 code=$2 warnings=$3 out got n; shift 3
  out=$(bash "$CHECK" "$@" 2>&1); got=$?
  n=$(grep -c 'Safety-reviewed trailer missing' <<< "$out")
  if [ "$got" = "$code" ] && [ "$n" = "$warnings" ]; then echo "ok   $what"
  else echo "FAIL $what: exit $got (want $code), $n warnings (want $warnings)"; sed 's/^/     /' <<< "$out"; FAILS=$((FAILS+1)); fi
}
last() { expect "$1" "$2" "$3" HEAD^ HEAD; }

change README base
change src/other.clj "Nothing guarded"
last "a commit that touches neither" 0 0

change $ORACLE "An oracle"
last "an oracle change without a trailer is an error" 1 0
change $ORACLE $'An oracle\n\nOracle-change: a newer capture'
last "an oracle change with its trailer" 0 0
change $ORACLE $'An oracle\n\nOracle-change:'
last "a trailer with no reason doesn't count" 1 0
change $ORACLE $'An oracle\n\nThis needs an\nOracle-change: trailer, which it lacks.'
last "prose that names the trailer doesn't count" 1 0
change $ORACLE "Oracle-change: a subject"
last "a subject isn't a trailer" 1 0
change $ORACLE $'An oracle\n\nOracle-change: not in the last paragraph\n\nMore prose.'
last "a trailer before the last paragraph doesn't count" 1 0
change $ORACLE $'An oracle\n\nOracle-change: a newer capture, whose reason\nwraps over lines that\naren\'t indented (reference-test).'
last "a wrapped trailer counts" 0 0
change $ORACLE $'An oracle\n\nOracle-change: a newer capture, whose reason\n  wraps, indented\nCo-authored-by: A <a@test.invalid>'
last "an indented wrapped trailer counts" 0 0

echo '{:deps {x/idn-mock-receiver {:git/sha "1"}}}' > deps.edn; git add -A; git commit -qm "Pin the decoder"
last "moving the decoder's pin needs the trailer" 1 0

change $STAGE "The stage"
last "a safety change without a trailer is a warning" 0 1
change $STAGE $'The stage\n\nSafety-reviewed: bit for bit the same, for every\nzone and frame (safety-test).'
last "a wrapped Safety-reviewed trailer counts" 0 0

for f in animation/safety_frame_test.clj animation/safety_as_before_test.clj animation/safety_as_before.clj \
         animation/safety_frame_golden.edn idn/frame_rules_frame_test.clj idn/frame_rules_as_before_test.clj \
         idn/frame_rules_frame_golden.edn backend/calibration_dark_test.clj backend/not_a_frame_dark_test.clj \
         events/safety_guard_test.clj animation/test_pattern_test.clj animation/test_pattern_pin_test.clj \
         animation/test_pattern_pin.edn animation/safety_test.clj idn/frame_rules_test.clj \
         ui_test/safety_editor_test.clj; do
  change "test/laser_show/$f" "Edit $f"
  last "$f is a safety test" 0 1
done
change test/laser_show/backend/dark_latch_test.clj "The kill latch"
last "dark_latch_test.clj isn't one" 0 0

ENGINE=src/laser_show/backend/multi_engine.clj
PATTERN=src/laser_show/animation/test_pattern.clj
EFFECTS=src/laser_show/animation/effects.clj
RUNTIME=src/laser_show/backend/output_runtime.clj
ENGINE_TEST=test/laser_show/backend/multi_engine_test.clj
mkdir -p "$(dirname "$ENGINE")" "$(dirname "$PATTERN")" "$(dirname "$ENGINE_TEST")"
cat > $ENGINE <<'CLJ'
(ns laser-show.backend.multi-engine)

(def ^:private routing-log-counter
  (atom 0))

(defn- chain-of-maps?
  [items]
  (reduce (fn [_ item]
            (if (map? item)
              true
              (reduced false)))
          true items))

(defn- calibration-error
  [saved]
  (try
    (unknown-message saved)
    (catch Throwable e
      (message e))))

(defn config-errors
  [zone saved id]
  (cond-> {}
    (zone-error zone) (assoc [:zone id] 1)
    (wrong saved) (assoc [:saved id] 1)))

(defn- calibration-of
  [inputs id]
  (get-in inputs [:saved id]))

(defn- undrawn
  [id frame]
  (forget id)
  frame)

(defn- run-chain
  [frame items]
  (try
    (apply-chain frame items)
    (catch Throwable e
      (report! e)
      chain-failed)))

(defn- calibrate
  [frame items]
  (let [out (run-chain frame items)]
    out))

(defn- apply-projector-effects
  [frame items]
  (let [out (calibrate frame items)]
    (if (identical? chain-failed out)
      []
      out)))

(defn- test-pattern-frame
  [content zone]
  (join
   [(test-pattern/hold-to-ceiling content)
    (outline zone)]))

(defn- create-projector-frame-provider
  [id]
  (constantly id))
CLJ
cat > $PATTERN <<'CLJ'
(ns laser-show.animation.test-pattern)

(defn- above-ceiling-at?
  [a i]
  (let [v (aget a i)]
    (> v 0.5)))

(defn hold-to-ceiling
  [f]
  (let [held (copy f)]
    (lower! held)
    held))

(defn- outline!
  [b]
  (add b))
CLJ
cat > $EFFECTS <<'CLJ'
(ns laser-show.animation.effects)

(defn make-effect-stage
  [effect]
  (if-let [stage (build effect)]
    stage
    (complain effect)))

(defn- run-pairs
  [frame pairs facts]
  (reduce (fn [frame pair]
            (try
              (step frame pair)
              (catch Throwable _
                (note-failed! facts pair)
                frame)))
          frame pairs))

(defn chain-run
  [frame chain]
  (let [facts (object-array 2)
        out (run-pairs frame chain facts)]
    {:out out
     :clean? (aget facts 0)}))

(defn on-points
  [op]
  (fn [frame] (op frame)))
CLJ
cat > $RUNTIME <<'CLJ'
(ns laser-show.backend.output-runtime)

(defn- load-of
  [fit]
  (select-keys fit [:points]))

(defn status-errors
  [state errors id]
  (merge
   (settings-errors state id)
   errors))
CLJ
cat > $ENGINE_TEST <<'CLJ'
(ns laser-show.backend.multi-engine-test)

(deftest a-failing-calibration-effect-darkens-the-laser-test
  (let [out (draw)]
    (is (= [] out))))

(deftest unknown-calibration-effect-darkens-the-laser-test
  (let [out (draw-unknown)]
    (is (= [] out))))

(deftest calibration-edit-waits-for-the-next-tick-test
  (let [out (draw-again)]
    (is (some? out))))
CLJ
git add -A; git commit -qm "The engine and the test pattern"
rewrite() { # file, sed script, what, warnings
  sed "$2" "$1" > "$SB/edited"
  if cmp -s "$1" "$SB/edited"; then echo "FAIL $3: the edit changed nothing"; FAILS=$((FAILS+1)); return; fi
  cp "$SB/edited" "$1" && git commit -qam "$3"
  last "$3" 0 "$4"
  git reset -q --hard HEAD^
}
rewrite $ENGINE 's/(test-pattern\/hold-to-ceiling content)/content/' "the hold taken out of the test pattern" 1
rewrite $ENGINE 's/^      \[\]$/      frame/' "a failed chain sent uncalibrated" 1
rewrite $ENGINE 's/^      chain-failed)))/      frame)))/' "a throw that gives the uncalibrated frame" 1
rewrite $ENGINE 's/(outline zone)/nil/' "another line of the test pattern's frame" 1
rewrite $PATTERN '/(lower! held)/d' "the hold lowering nothing" 1
rewrite $PATTERN 's/(> v 0.5)/(> v 0.9)/' "the hold's ceiling raised" 1
rewrite $ENGINE 's/(atom 0)/(atom 1)/' "a counter in the engine isn't the stage" 0
rewrite $ENGINE 's/(constantly id)/(fn [] id)/' "nor is the frame provider" 0
rewrite $PATTERN 's/(add b)/(add! b)/' "nor the outline's drawing" 0
rewrite $ENGINE 's/(get-in inputs \[:saved id\])/(items inputs id)/' "a saved calibration read as none" 1
rewrite $ENGINE 's/(reduced false)/false/' "only the last item's shape counting" 1
rewrite $ENGINE 's/^      (message e))))/      nil)))/' "a calibration that can't be read without its error" 1
rewrite $ENGINE '/(wrong saved)/s/(wrong saved).*/)/' "the settings' error lost" 1
rewrite $ENGINE '/(forget id)/d' "an undrawn frame keeping its error" 1
rewrite $RUNTIME '/(settings-errors state id)/d' "the status without the settings' errors" 1
rewrite $RUNTIME 's/\[:points\]/[:points :fps]/' "the load on the card isn't the stage" 0
rewrite $EFFECTS 's/:clean? (aget facts 0)/:clean? true/' "a chain that is always clean" 1
rewrite $EFFECTS '/(note-failed! facts pair)/d' "a failing effect not noted" 1
rewrite $EFFECTS 's/^    (complain effect)))/    nil))/' "an unknown effect read as off" 1
rewrite $EFFECTS 's/(op frame)/(op! frame)/' "another fn of the effects isn't the stage" 0
rewrite $ENGINE_TEST '/a-failing/,/^$/s/(= \[\] out)/(some? out)/' "a failing calibration's test weakened" 1
rewrite $ENGINE_TEST '/^(deftest unknown/,/^$/s/(= \[\] out)/(some? out)/' "an unknown calibration's test weakened" 1
rewrite $ENGINE_TEST 's/(draw-again)/(draw-later)/' "another calibration test isn't one" 0

lane() { # name: a branch with an oracle and a safety change, neither with a trailer
  git switch -q -c "$1" && change $ORACLE "Oracle on $1" && change $STAGE "Stage on $1" && git switch -q master
}
TRAILERS=$'Oracle-change: a newer capture\nSafety-reviewed: read by three reviewers'
lane one
git merge -q --no-ff one -m "Merge one"
expect "a merge without trailers excuses nothing" 1 1 HEAD^1 HEAD
lane two
git merge -q --no-ff two -m "Merge two

$TRAILERS"
expect "a merge's trailers count for what it brought in" 0 0 HEAD^1 HEAD
expect "and for nothing before it" 1 1 HEAD^1^1 HEAD
lane three
printf 'Merge three\n\n%s\n' "$TRAILERS" > "$SB/message"
expect "a branch before its land" 1 1 master three
expect "--message counts for the whole range" 0 0 master three --message "$SB/message"

git switch -q -c four && change $ORACLE "Oracle on four

Oracle-change: a newer capture" && git switch -q master
change $ORACLE $'Another oracle\n\nOracle-change: a newer capture'
git merge -q --no-ff four -m "Merge four" >/dev/null 2>&1
echo mine > $ORACLE; git add -A; git commit -qm "Merge four"
expect "an oracle settled in a merge needs the trailer on the merge" 1 0 HEAD^1 HEAD
git commit -q --amend -m $'Merge four\n\nOracle-change: both captures, joined'
expect "and with it passes" 0 0 HEAD^1 HEAD
change test-resources/ilda-files/größe.ild "A name git quotes"
last "an oracle with a non-ASCII name" 1 0

expect "an unknown base is an error" 2 0 0000000000000000000000000000000000000000 HEAD
export GITHUB_ACTIONS=true
change $ORACLE "An oracle, 100% new"
expect "on CI an unknown base checks HEAD alone" 1 0 0000000000000000000000000000000000000000 HEAD
if grep -q '^::error title=.*100%25 new' <<< "$(bash "$CHECK" HEAD^ HEAD)"; then echo "ok   on CI an error is an annotation"
else echo "FAIL on CI an error is an annotation"; FAILS=$((FAILS+1)); fi

unset GITHUB_ACTIONS

# The models' warning, against a fake clojure.
mkdir -p "$SB/bin" && export PATH="$SB/bin:$PATH"
clojure_says() { printf '#!/bin/bash\necho "$* in $PWD"\n%s\n' "$1" > "$SB/bin/clojure"; chmod +x "$SB/bin/clojure"; }
models() { # what, whether the output has the text, the text, check-trailers' arguments
  local what=$1 want=$2 text=$3 out got has=no; shift 3
  out=$(bash "$CHECK" "$@" 2>&1); got=$?
  if grep -qF -- "$text" <<< "$out"; then has=yes; fi
  if [ $got = 0 ] && [ $has = "$want" ]; then echo "ok   $what"
  else echo "FAIL $what: exit $got (want 0), \"$text\": $has (want $want)"; sed 's/^/     /' <<< "$out"; FAILS=$((FAILS+1)); fi
}
clojure_says 'echo "warning: Model behind its code: verify-a"'
change src/other.clj "Nothing guarded"
models "a repo without models asks nothing" no "-M:tlc" HEAD^ HEAD
change .agents/skills/verify-a/SKILL.md "A model"
models "a model behind its code is a warning" yes "warning: Model behind its code: verify-a" HEAD^ HEAD
cd src || exit 2
models "asked from the repo's root, wherever this runs" yes "-M:tlc --stale in $(git rev-parse --show-toplevel)" HEAD^ HEAD
cd .. || exit 2
models "not of a head that isn't checked out" no "-M:tlc" HEAD^^ HEAD^
GITHUB_ACTIONS=true models "nor on CI" no "-M:tlc" HEAD^ HEAD
clojure_says 'exit 1'
models "a check that fails says so, and passes" yes "warning: Models not checked" HEAD^ HEAD
clojure_says "sleep 30 & echo \$! > '$SB/child'; wait"
export CHECK_TRAILERS_MODELS_SECS=1
began=$SECONDS
models "a check that hangs is stopped, says so, and passes" yes "clojure -M:tlc --stale took over 1 s" HEAD^ HEAD
if [ $((SECONDS - began)) -lt 15 ] && ! kill -0 "$(cat "$SB/child")" 2>/dev/null; then echo "ok   with what it started"
else echo "FAIL with what it started: $((SECONDS - began)) s, or its child still runs"; FAILS=$((FAILS+1)); fi

echo
if [ $FAILS = 0 ]; then echo "check_trailers_test: all passed"; else echo "check_trailers_test: $FAILS failed"; exit 1; fi
