---
name: quality-review
description: Read-only structural review of a branch's diff - files it pushes past 1,000 lines, checks and readers copied to several places, `or` defaults, functions that both decide and act, feature logic leaking into shared paths, hand-made finite checks, pass-throughs - with the repo's do-not-flag rules. Use when integrating a branch (one reviewer across all areas), when the user asks for a code quality or structure review, or as the `reviewer` agent's structure checklist.
---

# Code quality review of a branch

Adapted from cursor/plugins `thermo-nuclear-code-quality-review`. The `reviewer` agent's checklist asks whether the code is correct. This one asks whether the diff leaves each file it touches easier or harder to change next time. Run it across the whole diff, not by area: copies span areas.

The bar: would someone who knows this codebase want this shape on master? A structure finding is **should-fix**. It is never a blocker by itself unless it hides a bug, such as copies that disagree. A disagreement or copy that predates the diff is should-fix if the diff touched its lines or set out to remove it, and a plan item otherwise. A restructure that crosses lanes' files, or needs a plan, is a plan item, not a fix in the review. Say which checks don't fit the kind of diff (a pure move has no decide-and-act tangles) and skip them.

## The diff

```sh
base=$(git merge-base origin/master HEAD)
git diff --stat ${base}..HEAD -- src test
# src files the diff takes past 1,000 lines
git diff --name-only ${base}..HEAD -- src | while read -r f; do
  if [ -f "$f" ]; then a=$(wc -l < "$f"); else a=0; fi
  b=$(git show "${base}:$f" 2>/dev/null | wc -l)
  if [ "$b" -le 1000 ] && [ "$a" -gt 1000 ]; then echo "$f: $b -> $a lines"; fi
done
```

## Checks

1. **A file the diff takes past 1,000 lines.** Name the seam it could split on: a sub-domain with its own callers. Say whether the split needs a require cycle broken. A docstring saying "X lives in the other file because of a cycle" means the split is by accident, not by subject.
2. **One check, refusal or reader written at two or more sites,** such as a guard at the head of several handlers, or one map's keys read with different defaults. It belongs in one helper, in the namespace that owns the data. Say whether the copies disagree; if they do, it's a bug. When the diff adds a reader for a field, grep every other read of that field (`git grep -n '<key>' -- src`) and list the ones that bypass it.
3. **`or` defaults** (AGENTS.md Conventions): a parameter's `:or` or a binding's `(or x default)` where the caller always has the value, or where the default should be given once where the data is made. Ask where the value comes from and whether two sites default it differently.
4. **Hand-made finite checks:** `Double/isFinite`, a private `finite?`, or `number?` or `pos?` on a value from a file or device, where `cue-timing/finite` does the job.
5. **One function that both decides and acts** across many cases, or several branches doing the same transition. Split it into a classifier that returns data and one apply step, and make the classifier's input → output table its test.
6. **A feature's logic inside a shared path** (the show clock, the frame service, the menu handlers, the event pipeline's wrappers). Could the feature's namespace hand that path one value instead?
7. **Pass-throughs and one-implementation seams:** a wrapper fn or re-export namespace that fails the deletion test, or a protocol, multimethod or registry with one implementation and no second one planned.
8. **Dependency direction:** a pure dir or `subs.clj`/`subs/**` requiring `events.handlers.*` or a device namespace, or a test reaching past a module's interface (a `defn-` through `#'`, or a state path the module doesn't own).
9. **Slop the diff adds:** the deslop skill's Remove list. Here you report it; deslop fixes it. Alias drift and printing are the `clojure-practice` skill's §4.
10. **A rule tested twice.** List the diff's new `deftest`s by the rule each checks. The same cases at two layers or at two callers is should-fix: name the one that stays. Do the same for a pin whose refactor this branch finishes.

## Don't flag

The deslop skill's **Keep** list: type hints and coercions, finite reads and per-tick catches, catches that send a laser dark, plan citations, event maps and fine-grained subscriptions. Also leave alone:
- the binding macros (such as `let-oklab`) and the effect registries;
- the threads' layout;
- safety-stage tests, oracles, walks and bad-value rows.

Restructuring the safety stage is the owner's call: name the issue, don't propose the move.

## Report

Each finding: file:line at the commit you read, which check it is, what's wrong, why the next change gets harder, the fix, the severity, and *Read* or *Ran*. End with the files over 1,000 lines the diff created or grew, and the copies grouped by what they copy.
