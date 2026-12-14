# 04 · Architecture and structure (tech-debt review, 2026-12-13)

**Read at:** `801b24f4` (origin/master), worktree `tech-debt-review`. Read-only. Lens: architecture-review skill (churn-first), quality-review's 1,000-line check.

## 1. Summary

Three src files are over 1,000 lines: `subs.clj` (2,260), `timeline/recording.clj` (1,674) and `timeline/model.clj` (1,544). They are also the 1st, 13th and 4th most-changed src files in the last two months (176, 59 and 82 commits). The 2026-12-07 survey follow-ups named the timeline splits (items 1–2) and the recording double fold (consolidation 04 #2), and none of them has been built. The dependency rules mostly hold, and kondo enforces them. Two gaps are left: pure code and views require `events.helpers`, and `input/learn.clj` requires a handler namespace through a kondo exemption. Tests are over 1,000 lines in 20 files (`subs_test.clj` has 2,839), and they track their src giants.

## 2. Findings

1. **`subs.clj` is a god namespace.** **High · Strong (churn).** It has 2,260 lines and 191 defs, and 176 commits in two months make it the most-changed src file. It holds 31 `vibe-*` subs, plus show, projector, cell, effect, preview, rekordbox, MIDI and timecode subs. Every UI feature edits it, so merges conflict here. `subs_test.clj` is the matching 2,839-line test file (107 commits). The skill's limit applies: no coarser subs, only a split by file. Seam: one sub-namespace per domain (`subs/vibes.clj` first). *Ran:* `wc`, git churn, and a count of def prefixes.
2. **`timeline/recording.clj` at 1,674 lines folds a pass twice.** **High · Strong.** `pass-takes` (`recording.clj:1004`, about 95 lines) folds for the write. The `sp-*` family (`:1228-1271+`) folds the same pass again for the live overlay. Consolidation 04 #2 and survey-followups item 1 both say this, and both are still **open**. The file requires 17 namespaces, 8 of them `timeline.*`, so it is a hub. *Ran:* grep for defs.
3. **`recording/boundary` decides and acts in one fn.** **Med · Strong.** `recording.clj:596-684` takes 9 positional arguments (`rec state rt sess obs show bpm now-ms wall-ms`) and does its classifying and applying in one `cond`. Survey-followups item 2 is still **open**. It runs on the clock-step path (`clock-step :825`), so the split has to keep the per-tick cost (rule 9: measure it).
4. **`timeline/model.clj` holds take editing because of a require cycle.** **Med · Strong.** It is 1,544 lines. `add-take :961`, `comp-take :1001`, `update-takes`, `take-index` and the normalize-take fns (`:404-448`) live in `model` and not in `takes.clj`, only to dodge a cycle (survey-followups item 1). That is the quality-review "split by accident" case. It has 82 commits in two months. Still **open**.
5. **`subs.clj` reads MIDI and OSC by literal paths.** **Low · Strong.** It reads `[:backend :input :midi …]` at `subs.clj:354`, `:362`, `:1402`, `:1414` and `[:backend :input :osc]` at `:1429`, while `input.status` owns these paths. Survey-followups item 5 is still **open**, though the line numbers have moved.
6. **Pure code and views require `events.helpers`.** **Med · dependency strain.** `vibes/engine.clj:9` and `views/components/visual_editors/timeline/inspector.clj:13` require it. The kondo `handler-free` group (`.clj-kondo/config.edn:157`) bans only `events.handlers.*`, so this edge goes against the AGENTS.md direction but isn't enforced. This is survey item 6, now partly done: one pure user is left where several were before. Fix: move what they use (`current-time-ms`, `parse-number-text`) into `common/`, then add `events.helpers` to the ban.
7. **`input/learn.clj:9` requires `events.handlers.input-mapper`.** **Low · Strong.** kondo allows it through a negative lookahead in the `handlers` pattern (`config.edn:170`, `(?!input-mapper$)`). An exemption written into a regex hides the edge. Survey item 7 is still **open**.
8. **`events/core.clj` has 892 lines and 91 defs.** **Low · Worth exploring.** It holds the pipeline, the effects registry and the co-effects, and has 83 commits. It is under 1,000 lines, but if it keeps growing the effect fns are the split seam.
9. **Test giants mirror the src giants.** **Med.** 20 test files are over 1,000 lines (`subs_test` 2,839, `model_test` 1,952, `projector_handlers_test` 1,837, `show_time_test` 1,766, `show_clock_test` 1,556 …). Each split above should move its tests with it, never delete them (skill limits).
10. **Survey item 4 is fixed.** `extractors/resolve-items-path` is gone (`grep` finds no match), and `animation/chain_paths.clj` (48 lines) is the one table. Its remaining oddity, UI paths kept in `animation/`, is Low.

**Since the last reviews:** survey-followups items 1, 2, 5 and 7 are open, item 6 is partly done, item 4 is fixed. Consolidation 04 #2 (double fold) and 04's `locked-tempo` dedup are open: the private `shows.clj:124 locked-bpm` still exists, and no `model/locked-tempo` was found. No regressions found. **Stale plan:** `plans/2026-12-07-survey-followups.md` is still "Proposed, last verified 8b5b2548". Re-verify it at this commit and mark item 4 done.

## 3. Proposed improvements

**Quick wins**
- QW1 (S, low risk): Finding 5. Route the five literal paths through `input.status` accessors. Test with `subs_test`.
- QW2 (S, low risk): Finding 7. Move the fns `learn.clj` uses out of `input-mapper` into `input/`, then drop the `(?!input-mapper$)` lookahead.
- QW3 (S, low risk): Finding 6. Move the helpers to `common/`, then add an `events.helpers` ban to the `handler-free` group.
- QW4 (S): Mark survey-followups item 4 done, and re-verify the plan.

**Medium refactors**
- MR1 (M, med risk): Split `subs.clj` by file, one domain per namespace: `subs/vibes.clj` (31 subs) first, then shows, projectors and input. Keep each sub's granularity. Move the tests into matching `subs/*_test.clj`. Do it when few lanes are open (`scripts/lanes`), because every view requires `subs`.
- MR2 (M, med risk): Finding 3. Split `boundary` into a classifier that returns `{:kind … }` data and one apply step, then unit-test the classifier directly. Check per-tick allocation with the scorecard before and after.
- MR3 (M): Finding 4. Break the `model`↔`takes` cycle by moving the shared track and clip primitives down, then move the take editing into `takes.clj`. Move `model_test`'s take tests with it.

**Larger efforts**
- LE1 (L, med–high risk): Finding 2. Merge `pass-takes` and the `sp-*` overlay into one fold whose output both the writer and the overlay read. Then split `recording.clj` into capture, session/boundary and takes-writing namespaces. Pin it first with a recorded-pass golden. Needs a live recording check in the UI (TestFX `recording` tests).

## 4. Order and dependencies

QW1–QW4 go first and in any order. MR2 comes before LE1, because the boundary classifier is the split's first seam. MR3 is independent of MR2 but touches the same `timeline/` hub, so serialize them. MR1 is independent, but it conflicts with any UI lane, so coordinate it with the views and events reviewers (01 and 02 of this review). None of this touches the safety stage or the oracles. MR2 and LE1 are on the clock-step path, so they need allocation evidence (rule 9).

**Verified by running:** `wc -l`, git churn (`git log --since="2 months ago"`), grep of defs, requires and kondo ns-groups. I ran no tests or call graph, so line ranges for fn bodies are approximate where noted.

## Rejected
- Coarser subs to make `subs.clj` "deep": forbidden by the skill.
- Splitting `events/core.clj` now: it is under 1,000 lines and there is no clear second seam yet.
- A protocol for recording passes: there is only one adapter.
