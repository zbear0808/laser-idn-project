#!/bin/bash
# Test of which runs scripts/ci-failures reads and how it exits, against a fake gh
# with canned runs. Calls nothing on GitHub; writes only in a mktemp folder.
# Usage: bash scripts/ci_failures_test.sh
set -u
CI="$(cd "$(dirname "$0")" && pwd -P)/ci-failures"
SB=$(mktemp -d "${TMPDIR:-/tmp}/ci-failures-test.XXXXXX") || exit 2
trap 'rm -rf "$SB"' EXIT
export HOME="$SB" GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL="$SB/gitconfig" CI_FAILURES_FIND_SECS=0 RUNS="$SB/runs"
printf '[user]\n  name = t\n  email = t@test.invalid\n[init]\n  defaultBranch = master\n' > "$GIT_CONFIG_GLOBAL"
mkdir -p "$SB/bin" "$RUNS"

cat > "$SB/bin/gh" <<'GH'
#!/bin/bash
# runs/<id>.json is a run, with its workflow's file name in .workflow.
cmd="$1 $2"; shift 2
case $cmd in
  'run list')
    wf='' sha='' q=.
    while [ $# -gt 0 ]; do
      case $1 in --workflow) wf=$2; shift ;; --commit) sha=$2; shift ;; -q) q=$2; shift ;; esac; shift
    done
    cat "$RUNS"/*.json 2>/dev/null | jq -s --arg wf "$wf" --arg sha "$sha" \
      '[.[] | select(.workflow == $wf and ($sha == "" or .headSha == $sha))] | sort_by(-.databaseId) | .[:1]' | jq -r "$q" ;;
  'run view')
    [ "$1" != --job ] || { cat "$RUNS/job-$2.log"; exit; }
    id=$1 q=.; shift
    while [ $# -gt 0 ]; do
      case $1 in --log-failed) cat "$RUNS/$id.log"; exit ;; -q) q=$2; shift ;; esac; shift
    done
    jq -r "$q" "$RUNS/$id.json" ;;
  'run watch') ;;
esac
GH
chmod +x "$SB/bin/gh"
export PATH="$SB/bin:$PATH"

git init -q "$SB/repo" && cd "$SB/repo" || exit 2
mkdir -p .github/workflows src docs plans
echo test-results/ > .gitignore
cat > .github/workflows/build-and-test.yml <<'YML'
on:
  push:
    paths-ignore: &docs-only
      - 'plans/**'
      - 'docs/**'
      - '**.md'
  pull_request:
    paths-ignore: *docs-only
YML
commit() { echo "$RANDOM$RANDOM" >> "$1"; git add -A; git commit -qm "$1"; }
commit README.md
run() { # id, workflow, event, conclusion ("" is still running)
  jq -n --argjson id "$1" --arg w "$2" --arg e "$3" --arg c "$4" --arg sha "$(git rev-parse HEAD)" '
    (if $c == "" then "in_progress" else "completed" end) as $s |
    {databaseId: $id, workflow: $w, event: $e, status: $s, conclusion: $c, headSha: $sha, headBranch: "master",
     displayTitle: "a push", createdAt: "2026-01-01T00:00:00Z", updatedAt: "2026-01-01T00:05:00Z", url: "https://x.invalid",
     jobs: [{databaseId: ($id * 10), name: "job-\($id)", status: $s, conclusion: $c, steps: [{name: "the step", conclusion: $c}]}]}' > "$RUNS/$1.json"
  printf 'job-%s\tthe step\t2026-01-01T00:00:00.0Z %s\n' "$1" '##[error]first missing' "$1" '##[error]second missing' > "$RUNS/$1.log"
  cp "$RUNS/$1.log" "$RUNS/job-${1}0.log"
}
BUILD=build-and-test.yml TRAILERS=commit-trailers.yml

FAILS=0
expect() { # what, exit code, text the output must hold, ci-failures' arguments
  local what=$1 code=$2 text=$3 out got; shift 3
  out=$(bash "$CI" "$@" 2>&1); got=$?
  if [ "$got" = "$code" ] && grep -qF -- "$text" <<< "$out"; then echo "ok   $what"
  else echo "FAIL $what: exit $got (want $code), or no \"$text\""; printf '%s\n' "$out"; FAILS=$((FAILS+1)); fi
}

commit src/a.clj
run 10 $BUILD push success; run 11 $TRAILERS push success
expect "both green" 0 "run 11" HEAD
expect "both green, without macOS" 0 "run 11" HEAD --watch --no-macos

commit src/a.clj
run 20 $BUILD push success; run 21 $TRAILERS push failure
expect "green build, red trailers is red" 1 "second missing" HEAD
expect "and on --no-macos" 1 "second missing" HEAD --no-macos
expect "and on latest" 1 "run 21"
expect "a run id reads that run alone" 0 "green" 20

commit src/a.clj
run 30 $BUILD push failure; run 31 $TRAILERS push success
expect "red build, green trailers is red" 1 "run 31" HEAD
run 30 $BUILD push failure; run 31 $TRAILERS push ""
expect "red build, trailers still running is red" 1 "still running" HEAD
run 30 $BUILD push success
expect "green build, trailers still running isn't green" 2 "still running" HEAD

commit src/a.clj
run 35 $BUILD push success; run 36 $TRAILERS push success; run 37 nightly.yml schedule failure
expect "a red nightly isn't the push's run" 0 "run 35" HEAD
expect "nor latest's" 0 "run 35"
expect "its own id reads it" 1 "second missing" 37

commit src/a.clj
run 40 $BUILD workflow_dispatch success
expect "a branch's gate run has no trailers run" 0 "green" HEAD

commit src/a.clj
run 50 $BUILD push success
expect "a push without its trailers run isn't green" 2 "no commit-trailers.yml run" HEAD

rm "$RUNS"/*.json; run 50 $BUILD push success
expect "nor is latest without one" 2 "no commit-trailers.yml run"

commit docs/a.txt
run 61 $TRAILERS push success
expect "a docs-only push has only the trailers run" 0 "docs-only" HEAD
run 61 $TRAILERS push failure
expect "and it can be red" 1 "second missing" HEAD

commit src/a.clj
run 71 $TRAILERS push success
expect "a code push without its build run isn't green" 2 "no build-and-test.yml run" HEAD

commit src/a.clj
expect "a commit with no run" 2 "no build-and-test.yml run" HEAD

echo
if [ $FAILS = 0 ]; then echo "ci_failures_test: all passed"; else echo "ci_failures_test: $FAILS failed"; exit 1; fi
