# 03. Excuse comments

**Status:** Review, no decisions yet   **Last verified against:** `d37a9449` (`0bb4814d` + 4 commits; `src/` differs only in 4 lines of `inline_edit.clj`)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** Excuse comments are almost absent and back-pressure is already handled in code, so don't ban comments. What rots here is docstrings, comments and links to deleted plans: add a comment rule to the instructions and a small TODO/HACK tripwire, and fix the stale items below.

## 1. The idea, for this repo
Agents excuse hacks in comments, the comments go stale, and later agents copy them. The write-up's fix is a lint ban on almost all comments. Its nouns don't fit this app (no USB, no core.async); here the hack would be a sleep or a `runLater` delay with a comment explaining it away. Most of this repo's reasoning lives in docstrings and plan links, not `;` comments, so a comment ban would miss most of what goes stale.

## 2. What already exists (file:line)
- No rule on comments in `.github/copilot-instructions.md`. `prompts/refactor-clojure-file.md:53` says "Minimize comments". The OpenCode harness tells agents to match the surrounding comment density.
- `.clj-kondo/config.edn:13-31` already uses lint messages aimed at agents, but kondo can't see comments: its parser drops them (`clj_kondo/impl/rewrite_clj/parser/core.clj:133-136`, 2026.10.26 jar, read).
- Back-pressure is handled in code:
  - device-paced `:ready?` skips the ticks it misses and counts them (`backend/streaming_engine.clj:468-470`, `:523-525`);
  - a half-interval gap stops bursts (`:506-508`);
  - late ticks are skipped (`common/timing.clj:106-115`);
  - engines wait for the newest tick, with no queue (`animation/show_time.clj:541-568`);
  - races are handled in code (`backend/output_runtime.clj:173-174`) and replayed in tests (`test/laser_show/backend/output_lifecycle_test.clj:181`).
- Stale docs are already findings: `plans/2026-11-07-improvement-review/02-events-state.md` #27/Q11 and `04-output-pipeline.md` #26.

## 3. Evidence of need
**Counts** (my own tokenizer run, which skips strings):

| | `src/` | `test/` |
|---|---|---|
| Whole-line / trailing `;` | 2,636 / 274 | 2,399 / 116 |
| Comment share of code lines | 4.5% | 3.7% |
| Docstring lines | 17,354 (26.6%) | 3,011 (4.4%) |

`css/` (11.4%) and `idn/` (8.9%) have the most comments; of the big areas, `vibes/` (1.2%) has the fewest. By a rough count, about 750 of the 2,039 comment blocks are section headers such as `;; Constants`. Comments are a falling share of the lines added to `src/` (git log, run): 10.7% in 2025-12, 2.7% in 2026-11.

**Excuse phrases** (grep, run): workaround, hack, kludge, "for now", FIXME, XXX and "for some reason" occur 0 times in `src/`. There is one TODO, on a handler that nothing dispatches (`events/handlers/files.clj:30`). Both "race" hits are good comments ("a race only recomputes", `routing/rig.clj:497`), which a phrase ban would flag.

**Sample of 25 comments** from backend, idn, events/core, services and three big views: 15 explain why, 7 are noise (they restate the code, give history, or are dead code), 2 are stale, and 1 is an excuse that is also stale:
- `views/tabs/projectors.clj:738`: `:fx/key projector-id ;; Force recreation … to avoid stale closures`. It dates from `cdb948db`. The list editor now reads its target from `:user-data` (`views/components/list.clj:47-62`, `:942`), so the reason no longer holds, and an agent that copies it would remount the component instead of using the documented fix.
- `idn/stream.clj:121`: "Padding for alignment" describes a tag that `2cc2abfe` removed.
- `backend/multi_engine.clj:56`: "~5 seconds at 60fps", but all projectors share the counter.

Still wrong since the 2026-11-07 review:
- `common/timing.clj:36` says 15 ms; the value is 5 ms.
- `common/util.clj:17` names `clamp-double`, which doesn't exist.
- `events/handlers/chain.clj:7` names `chain/structure.clj`, which doesn't exist.
- `animation/effects.clj:26` names `t/update-point-all`, which doesn't exist.
- `backend/streaming_engine.clj:166` and `idn/stream.clj:361` say the default colour is 8-bit; it is 16-bit (`idn/output_config.clj:35-38`).

**Dead links:** 57 `plans/…` paths in `src/` point to deleted plans (53 resolve). Another 59 links say "reactivity plan NN" (deleted in `2c92ae60`), and 49 say "follow-up N…" or "B…" (deleted in `69dd4edf`).

## 4. Cost and risks here
- A ban would delete the 15 WHY comments, which hold the JavaFX quirks, spec rules and thread-safety arguments. That text would move into docstrings, which the ban can't reach.
- A list of banned phrases flags good text ("race", "until").
- One developer would maintain the script and its allowlist.
- Doing nothing costs little: the noise is in old files.

## 5. Recommendation
1. **Prompt:** add a "Comments" bullet to `.github/copilot-instructions.md`:
   - comments say why, not what;
   - no section-header or history comments in new code;
   - when behaviour changes, fix or delete the comments and docstrings about it in the same commit;
   - a workaround names its cause and a plan or finding id, or the cause gets fixed.

   This overrides the harness's "match the density" in old, comment-heavy files.
2. **Prompt:** add to planning-guide rule 11 how to read a deleted plan that code links to: `git log --diff-filter=D --format=%h -1 -- <path>`, then `git show <hash>^:<path>`.
3. **Mechanical:** add a grep step next to kondo in `build-and-test.yml`. It fails on a `;` comment in `src/` with TODO, FIXME, XXX, HACK, workaround or "for now" and no plan or finding id. Its message: "Fix the cause, or cite the plan that tracks it." Today it flags only `files.clj:30`; delete that dead handler first.
4. **One-off:** fix the stale items in §3, as part of 02 Q11.

Reconsider a stricter rule if excuse phrases come back or a stale comment causes a bug.

## 6. Overlaps
- Lint messages that teach the agent: the kondo `:discouraged-var` pattern.
- Plans as the record of reasoning: the dead plan links.
- Dead code: `:project/set-folder`, and `precise-sleep-*`, which nothing in `src/` uses.
