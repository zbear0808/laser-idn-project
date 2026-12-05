#!/bin/bash
# Sandbox test of scripts/lanes: builds a throwaway repo with a bare origin and one
# lane for each case, runs `lanes --prune --yes`, and checks that only merged, clean,
# quiet work went. Touches nothing outside a mktemp folder.
# Usage: bash scripts/lanes_test.sh   (LANES_TEST_KEEP=1 keeps the sandbox to look at)
set -u
LANES="$(cd "$(dirname "$0")" && pwd -P)/lanes"
REAL_GIT=$(command -v git)
SB=$(mktemp -d "${TMPDIR:-/tmp}/lanes-test.XXXXXX") && SB=$(cd "$SB" && pwd -P) || exit 2
BUSY_PID=
cleanup() { [ -n "$BUSY_PID" ] && kill "$BUSY_PID" 2>/dev/null; [ "${LANES_TEST_KEEP:-0}" = 1 ] || rm -rf "$SB"; }
trap cleanup EXIT
[ "${LANES_TEST_KEEP:-0}" = 1 ] && echo "sandbox: $SB"

# The sandbox must not see the machine's git config, opencode DB or paseo folders.
export HOME="$SB/home" GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL="$SB/gitconfig"
mkdir -p "$HOME"
cat > "$GIT_CONFIG_GLOBAL" <<'EOF'
[user]
  name = lanes test
  email = lanes@test.invalid
[init]
  defaultBranch = master
[advice]
  detachedHead = false
EOF

FAILS=0
ok()   { echo "ok   $1"; }
fail() { echo "FAIL $1"; FAILS=$((FAILS+1)); }
check() { local what=$1; shift; if "$@"; then ok "$what"; else fail "$what"; fi; }

g() { git -C "$SB/main" "$@"; }
has_branch() { g rev-parse -q --verify "refs/heads/$1" >/dev/null; }
has_remote() { git --git-dir="$SB/origin.git" rev-parse -q --verify "refs/heads/$1" >/dev/null; }
has_wt() { g worktree list --porcelain | grep -qx "worktree $SB/wt-$1"; }
no() { ! "$@"; }

commit_in() { (cd "$1" && echo "$2" >> "$2.txt" && git add "$2.txt" && git commit -qm "$2"); }
land() { g merge -q --no-ff "$1" -m "merge $1" && g push -q origin master; }
# A lane in its own worktree with one commit.
lane() { g worktree add -q -b "$1" "$SB/wt-$1" master && commit_in "$SB/wt-$1" "$1"; }
# A branch with one commit and no worktree.
branch_only() { g switch -q -c "$1" master && commit_in "$SB/main" "$1" && g switch -q master; }

git init -q --bare "$SB/origin.git"
git clone -q "$SB/origin.git" "$SB/main" 2>/dev/null
printf 'test-results/\n.cpcache/\n*.log\ndebug-output/\n' > "$SB/main/.gitignore"
echo base > "$SB/main/README"
g add -A && g commit -qm base && g push -q -u origin master

for b in merged-clean merged-results merged-late-edit merged-dirty merged-untracked \
         merged-log merged-debug merged-locked merged-cwd merged-gone merged-hidden merged-busy; do lane "$b" && land "$b"; done
for b in nowt-merged late-local late-upstream; do branch_only "$b" && land "$b"; done
g push -q origin merged-clean merged-dirty late-upstream
g branch -q --set-upstream-to=origin/late-upstream late-upstream

lane unmerged
mkdir -p "$SB/wt-unmerged/plans/2026-12-04-unmerged"
printf '# A plan\n\n**Status:** Building (2026-12-04)\n' > "$SB/wt-unmerged/plans/2026-12-04-unmerged/00-overview.md"
(cd "$SB/wt-unmerged" && git add plans && git commit -qm plan)
g worktree add -q -b empty "$SB/wt-empty" master
g worktree add -q --detach "$SB/wt-detached" master
# A detached worktree with a commit no branch has, whose folder then moved: its
# worktree entry is the only thing that still reaches that commit.
g worktree add -q --detach "$SB/wt-detached-moved" master && commit_in "$SB/wt-detached-moved" detached-work
# shellcheck disable=SC2034 # read by the checks' eval
DETACHED_WORK=$(git -C "$SB/wt-detached-moved" rev-parse HEAD)
branch_only nowt-unmerged

for b in remote-merged late-remote; do g push -q origin "nowt-merged:refs/heads/$b"; done
# A lane pushed as soon as it was made: no commits of its own yet.
g push -q origin master:refs/heads/fresh-lane
c=$(echo unmerged | g commit-tree "$(g rev-parse 'master^{tree}')" -p master) && g push -q origin "$c:refs/heads/remote-unmerged"
g fetch -q origin

mkdir -p "$SB/wt-merged-results/test-results" "$SB/wt-merged-results/.cpcache"
echo png > "$SB/wt-merged-results/test-results/shot.png"; echo cp > "$SB/wt-merged-results/.cpcache/x"
echo changed >> "$SB/wt-merged-dirty/merged-dirty.txt"
echo new > "$SB/wt-merged-untracked/notes.txt"
echo log > "$SB/wt-merged-log/gate.log"
mkdir -p "$SB/wt-merged-debug/debug-output" && echo frame > "$SB/wt-merged-debug/debug-output/frame.edn"
g worktree lock "$SB/wt-merged-locked"
rm -rf "$SB/wt-merged-gone"
mv "$SB/wt-detached-moved" "$SB/moved-away"
# Untracked files hidden from git status by config are still someone's work.
g config extensions.worktreeConfig true
git -C "$SB/wt-merged-hidden" config --worktree status.showUntrackedFiles no
echo precious > "$SB/wt-merged-hidden/precious.txt"
# An idle shell (or editor, or agent) sitting in a clean, merged, quiet worktree.
(cd "$SB/wt-merged-busy" && exec sleep 600) & BUSY_PID=$!
echo mine > "$SB/main/owner-notes.txt"

# A git on PATH that logs every call. On the first delete it does what another agent
# might do between the listing and the delete: commit on a listed branch and push it,
# move a listed remote branch, and edit a listed worktree. It commits on late-local
# just before its branch -d, after lanes' own re-check, so git's refusal is what holds.
mkdir -p "$SB/shim"
cat > "$SB/shim/git" <<EOF
#!/bin/bash
echo "git \$*" >> "$SB/git-calls.log"
late() { t=\$("$REAL_GIT" --git-dir="\$1" rev-parse "\$2^{tree}") &&
  c=\$(echo late | "$REAL_GIT" --git-dir="\$1" commit-tree "\$t" -p "\$2") &&
  "$REAL_GIT" --git-dir="\$1" update-ref "refs/heads/\$2" "\$c"; }
[ "\$*" = "branch -d late-local" ] && late "$SB/main/.git" late-local && touch "$SB/late-local.done"
case "\$*" in *"worktree remove"*|*"branch -d"*|*"push origin"*)
  if [ ! -e "$SB/late.done" ]; then
    touch "$SB/late.done"
    late "$SB/main/.git" late-upstream && "$REAL_GIT" -C "$SB/main" push -q origin late-upstream
    late "$SB/origin.git" late-remote
    echo late > "$SB/wt-merged-late-edit/late.txt"
  fi ;;
esac
exec "$REAL_GIT" "\$@"
EOF
chmod +x "$SB/shim/git"

state_of() { g for-each-ref --format='%(refname) %(objectname)' | sort; g worktree list --porcelain; \
             git --git-dir="$SB/origin.git" for-each-ref --format='%(refname) %(objectname)'; }

echo "== status"
STATUS=$(cd "$SB/main" && LANES_QUIET_MIN=0 "$LANES")
echo "$STATUS"
row() { printf '%s\n' "$STATUS" | grep -Eq "^$1 +$2 "; }
for b in merged-clean merged-results merged-dirty merged-untracked merged-log merged-debug merged-locked \
         merged-cwd merged-gone nowt-merged late-local late-upstream; do check "status: $b merged" row "$b" merged; done
check "status: unmerged ahead:2" row unmerged ahead:2
check "status: nowt-unmerged ahead:1" row nowt-unmerged ahead:1
check "status: empty is empty" row empty empty
check "status: empty's base is master+0" eval 'printf "%s\n" "$STATUS" | grep -Eq "^empty .* master\+0 +$SB/wt-empty$"'
check "status: merged-dirty has 1 change" eval 'printf "%s\n" "$STATUS" | grep -Eq "^merged-dirty +merged +1 +yes "'
check "status: the moved detached worktree, with its unmerged commit" \
  eval 'printf "%s\n" "$STATUS" | grep -q "^  $SB/wt-detached-moved at ${DETACHED_WORK:0:8}: ahead:1"'
check "status: merged-gone's folder is gone" eval 'printf "%s\n" "$STATUS" | grep -Eq "^merged-gone +merged +gone "'
check "status: the unmerged lane's plan, with its path and Status" \
  eval 'printf "%s\n" "$STATUS" | grep -Fqx "    plan $SB/wt-unmerged/plans/2026-12-04-unmerged [Building]"'
check "status: the detached worktree" eval 'printf "%s\n" "$STATUS" | grep -q "^  $SB/wt-detached at .*: merged"'
check "status: remote-unmerged reported" eval 'printf "%s\n" "$STATUS" | grep -q "origin/remote-unmerged .*ahead:1"'
check "status: the main checkout's change" eval 'printf "%s\n" "$STATUS" | grep -q "^main checkout $SB/main \[master\]: 1 changed"'

echo "== a fresh merge is active for 30 minutes"
# shellcheck disable=SC2034 # read by the check's eval
DRY30=$(cd "$SB/main" && "$LANES" --prune)
check "quiet 30m keeps merged-clean" eval 'printf "%s\n" "$DRY30" | grep -q "kept: merged-clean: active"'

echo "== dry run"
before=$(state_of)
DRY=$(cd "$SB/wt-merged-cwd" && LANES_QUIET_MIN=0 "$LANES" --prune)
echo "$DRY" | sed -n '/^prune/,$p'
check "the dry run deletes nothing" [ "$before" = "$(state_of)" ]
for k in "merged-dirty: 1 changed" "merged-untracked: 1 changed" "merged-log: ignored files" \
         "merged-debug: ignored files that may be results in $SB/wt-merged-debug: debug-output/" \
         "merged-locked: $SB/wt-merged-locked is locked" "merged-cwd: your cwd is in" "origin/merged-dirty: its local branch is kept" \
         "merged-hidden: 1 changed or untracked" "merged-busy: 1 processes in $SB/wt-merged-busy (sleep)" \
         "origin/fresh-lane: no commits of its own"; do
  check "dry run keeps $k" eval 'printf "%s\n" "$DRY" | grep -Fq "kept: $k"'
done

echo "== prune --yes, run from inside wt-merged-cwd"
PRUNE=$(cd "$SB/wt-merged-cwd" && PATH="$SB/shim:$PATH" LANES_QUIET_MIN=0 "$LANES" --prune --yes 2>&1); rc=$?
echo "$PRUNE" | sed -n '/^prune/,$p'
check "exit 1, because git refused the late changes" [ $rc = 1 ]

for b in merged-clean merged-results; do
  check "gone: worktree $b" no has_wt "$b"; check "gone: branch $b" no has_branch "$b"
  check "gone: folder wt-$b" [ ! -e "$SB/wt-$b" ]
done
check "gone: merged-gone's stale worktree entry" no has_wt merged-gone
check "gone: branch merged-gone" no has_branch merged-gone
check "gone: branch nowt-merged" no has_branch nowt-merged
check "gone: remote merged-clean" no has_remote merged-clean
check "gone: remote remote-merged" no has_remote remote-merged

for b in merged-dirty merged-untracked merged-log merged-debug merged-locked merged-cwd merged-late-edit \
         merged-hidden merged-busy unmerged empty; do
  check "kept: worktree $b" has_wt "$b"; check "kept: branch $b" has_branch "$b"
done
check "kept: merged-dirty's change" grep -q changed "$SB/wt-merged-dirty/merged-dirty.txt"
check "kept: merged-debug's debug-output/" [ -f "$SB/wt-merged-debug/debug-output/frame.edn" ]
check "kept: merged-late-edit's late file" [ -f "$SB/wt-merged-late-edit/late.txt" ]
check "kept: merged-hidden's untracked file" [ -f "$SB/wt-merged-hidden/precious.txt" ]
check "kept: the busy worktree" [ -d "$SB/wt-merged-busy" ]
check "kept: the moved detached worktree's entry" eval 'g worktree list --porcelain | grep -qx "worktree $SB/wt-detached-moved"'
check "kept: the entry's HEAD, the only ref to its commit" eval '[ "$(cat "$SB/main/.git/worktrees/wt-detached-moved/HEAD" 2>/dev/null)" = "$DETACHED_WORK" ]'
check "kept: remote fresh-lane (no commits of its own)" has_remote fresh-lane
check "kept: the detached worktree" eval 'g worktree list --porcelain | grep -qx "worktree $SB/wt-detached"'
check "kept: the main checkout and its file" [ -f "$SB/main/owner-notes.txt" ]
check "kept: master" has_branch master
check "kept: nowt-unmerged" has_branch nowt-unmerged
check "kept: late-local (committed on after the listing; branch -d refused)" has_branch late-local
check "kept: late-upstream (merged into its upstream only; the re-check refused)" has_branch late-upstream
check "kept: remote late-upstream (moved after the listing; the lease refused)" has_remote late-upstream
check "kept: remote late-remote (moved after the listing; the lease refused)" has_remote late-remote
check "kept: remote merged-dirty (its local branch is kept)" has_remote merged-dirty
check "kept: remote remote-unmerged" has_remote remote-unmerged
check "kept: remote master" has_remote master
check "the late changes did happen" [ -e "$SB/late.done" ] && [ -e "$SB/late-local.done" ]
check "git itself refused late-local" eval 'printf "%s\n" "$PRUNE" | grep -q "branch .late-local. is not fully merged"'

check "no call forces or uses -D" eval '! grep -E -e " -D( |$)" -e " -f( |$)" -e "--force( |$)" -e " -ff" "$SB/git-calls.log"'
check "deletes ran only through git's checking commands" eval '! grep -E "update-ref -d|branch -D|worktree remove -f" "$SB/git-calls.log"'

echo
if [ $FAILS = 0 ]; then echo "lanes_test: all passed"; else echo "lanes_test: $FAILS failed"; exit 1; fi
