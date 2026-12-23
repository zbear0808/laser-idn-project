#!/bin/bash
# Test of which seeded walks scripts/sweep-walks runs, and how, against a fake clojure:
# runs no test.
# Usage: bash scripts/sweep_walks_test.sh
set -u
cd "$(dirname "$0")/.." || exit 2
SB=$(mktemp -d "${TMPDIR:-/tmp}/sweep-walks-test.XXXXXX") || exit 2
trap 'rm -rf "$SB"' EXIT
printf '#!/bin/bash\nenv | grep _SEED | sort\necho "args: $*"\nexit "${FAKE_EXIT:-0}"\n' > "$SB/clojure"
chmod +x "$SB/clojure"
export PATH="$SB:$PATH"

FAILS=0
check() { # what, wanted, got
  if [ "$2" = "$3" ]; then echo "ok   $1"
  else echo "FAIL $1"; diff <(printf '%s\n' "$2") <(printf '%s\n' "$3") | sed 's/^/     /'; FAILS=$((FAILS+1)); fi
}

parts=$(bash scripts/sweep-walks --parts)
listed=$(for p in $parts; do bash scripts/sweep-walks "$p" --list; done)
walks=$(grep -rlE '\(walk/seeds |getenv "[A-Z0-9_]+_SEEDS"' test/laser_show --include='*_test.clj' \
  | sed -E 's|^test/||; s|\.clj$||; s|/|.|g; s|_|-|g' | sort)
check "every seeded walk is in one part, and in only one" "$walks" "$(cut -d' ' -f1 <<< "$listed" | sort)"
check "each with an area to sweep" "" "$(awk 'NF < 2' <<< "$listed")"
check "no part is empty" "$(wc -w <<< "$parts" | tr -d ' ')" \
  "$(for p in $parts; do bash scripts/sweep-walks "$p" --list | head -n 1; done | wc -l | tr -d ' ')"
check "the nightly runs every part" "$parts" \
  "$(sed -nE 's/^ *part: \[(.*)\]$/\1/p' .github/workflows/nightly.yml | tr -d ' ' | tr , '\n')"

out=$(OUTPUT_WALK_SEED=7 bash scripts/sweep-walks output)
check "200 seeds, whatever one seed the shell has set" "OUTPUT_WALK_SEEDS=200" "$(grep _SEED <<< "$out")"
check "in the walk's namespace alone" "-n laser-show.backend.output-runtime-walk-test" "$(sed -nE 's/^args: -M:[a-z-]+:test (.*)$/\1/p' <<< "$out")"
check "--seeds changes how many" "OUTPUT_WALK_SEEDS=3" "$(bash scripts/sweep-walks output --seeds 3 | grep _SEED)"
FAKE_EXIT=1 bash scripts/sweep-walks output >/dev/null; check "a red sweep is red" 1 $?
bash scripts/sweep-walks nothing >/dev/null 2>&1; check "an unknown part is an error" 2 $?
bash scripts/sweep-walks output --seeds many >/dev/null 2>&1; check "and so is a count that isn't one" 2 $?

echo
if [ $FAILS = 0 ]; then echo "sweep_walks_test: all passed"; else echo "sweep_walks_test: $FAILS failed"; exit 1; fi
