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

# Looser than the script's own search, so it finds a walk the script can't.
unlisted() { # repo: the files that mention a walk's seeds and are in no part
  comm -23 <(cd "$1" && grep -rlE '_SEEDS|/seeds([^a-z-]|$)|refer \[[^]]*seeds' test/laser_show --include='*.clj' \
               | grep -vx test/laser_show/test_support/walk.clj | sed -E 's|^test/||; s|\.clj$||; s|/|.|g; s|_|-|g' | sort) \
           <(for p in $(bash "$1/scripts/sweep-walks" --parts); do bash "$1/scripts/sweep-walks" "$p" --list 2>/dev/null; done | cut -d' ' -f1 | sort)
}

parts=$(bash scripts/sweep-walks --parts)
listed=$(for p in $parts; do bash scripts/sweep-walks "$p" --list; done)
check "every file that mentions a walk's seeds is in a part" "" "$(unlisted .)"
check "and in only one" "" "$(cut -d' ' -f1 <<< "$listed" | sort | uniq -d)"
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

# A repo of its own, with the walks this test writes.
mkdir -p "$SB/repo/scripts" "$SB/repo/test/laser_show/idn" && cp scripts/sweep-walks "$SB/repo/scripts/"
sweep() { bash "$SB/repo/scripts/sweep-walks" "$@" 2>&1; }
walk() { printf '%s\n' "$2" > "$SB/repo/test/laser_show/$1_test.clj"; }
out=$(sweep rest); check "a part with no walks is an error" 2 $?
check "which runs nothing and says so" "sweep-walks: no walk in rest" "$out"
sweep rest --list >/dev/null; check "listed too" 2 $?
walk split $'(doseq [seed (walk/seeds\n              "SPLIT_FUZZ"\n [1 2])])'
walk getenv $'(System/getenv\n  "GETENV_FUZZ_SEEDS")'
walk alias '(w/seeds "ALIAS_FUZZ" [1])'
check "a call split over lines is found, and one by another alias" \
  "laser-show.alias-test ALIAS_FUZZ laser-show.getenv-test GETENV_FUZZ laser-show.split-test SPLIT_FUZZ" "$(sweep rest --list | xargs)"
check "and all are swept" "ALIAS_FUZZ_SEEDS=200 GETENV_FUZZ_SEEDS=200 SPLIT_FUZZ_SEEDS=200" "$(sweep rest | grep _SEED | xargs)"
check "none is unlisted" "" "$(unlisted "$SB/repo")"
walk idn/odd '(walk/seeds area [1])'
out=$(sweep frames); check "a walk whose area can't be read is an error" 2 $?
check "which names it" "sweep-walks: can't read the area of a walk in test/laser_show/idn/odd_test.clj" "$out"
walk missed '(def seeds-of w/seeds)'
check "this test's search finds what the script misses" "laser-show.idn.odd-test laser-show.missed-test" "$(unlisted "$SB/repo" | xargs)"

echo
if [ $FAILS = 0 ]; then echo "sweep_walks_test: all passed"; else echo "sweep_walks_test: $FAILS failed"; exit 1; fi
