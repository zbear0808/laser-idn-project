# 13 Feature hunt: plans and backlogs

**Status:** Review (2026-12-08)   **Read at:** `950c4b1b` (holds master `ac381033`), branch `consolidation-review/review`
**Lens:** every plan in `plans/` (*Ran* `clj -M .agents/skills/next-plan/plans_check.clj`), the UX backlogs (`2026-12-03-ux-review/`, `2026-11-21-live-performance-ux/`), `2026-11-25-manual-checks.md`, the retired plans that git still holds, and the dead lists (`dead-vars.tsv`, `callgraph/extra.txt`, `10-dead-*.md`). I looked for work a plan calls built whose UI never landed. Sibling hunt: `13-features-files.md` (files lens), which I cross-checked and don't repeat.

## 1. Summary

One more unfinished feature hides in code that no deletion list names: **trigger actions that no view can make.** `events/handlers/triggers.clj:107-120` runs `:stop-all`, `:tap-tempo`, `:start-timeline`, `:stop-timeline`, `:toggle-show` and `:vibe-select`, and tests pin them. But the only learns any view starts are `:trigger-cue`, `:trigger-effect`, `:vibe`, `:zone-map`, `:macro`, `:record` and `:capture` (*Ran* rg `:target-action` in `views/`).

`:toggle-show` and its event `:shows/toggle-run` were built in `098985f1` (TS-11) for a migration of the retired timeline-shows plan. That migration was then dropped (`354f98b1`). The plan also put off "learning a MIDI trigger for a show from its row menu" ("Later"; `git show 24542dec^:plans/2026-11-25-timeline-shows/00-overview.md:294`). UX IN-13 (`06-input-mapping.md:185-190`) asks for all of these. The controls-map plan (Proposed, ★7, `00-plan.md:105`) covers only `:tap-tempo` and `:vibe-select`.

The gamepad switch is confirmed: controls-map's rows read `:switches {… :gamepad}` (`00-plan.md:172`). The owner's zip and save questions are answered in § 4: nothing there needs a new UI. Two corrections to `12-dead-code-plan.md`: `save-state-debug!` is live, and the param-automation plan edits the dead `quantize-items`.

## 2. Table

| # | Candidate | Verdict | Evidence | Effort |
|---|---|---|---|---|
| 1 | `:input/gamepad-enable`/`-disable` | **finish** (lane running) | `10-dead-events.md` row 4; IN-16; controls-map `00-plan.md:172`, `01-contract.md:38` | S |
| 2 | Actions `:toggle-show`, `:start-timeline`, `:stop-timeline` → `:shows/toggle-run`, `:timeline/play`/`stop` | **finish** | `triggers.clj:111-118`; `:shows/toggle-run`'s only sender is `triggers.clj:118`; `098985f1`; TS Q-4 "Later"; IN-13. The learn path is already generic (`learn_attempt.clj:22-27` keeps `:type :target`) | S–M |
| 3 | Actions `:tap-tempo`, `:vibe-select` | **finish, already planned** | controls-map ★7 (`00-plan.md:105`, `:203`) | in that plan |
| 4 | Actions `:stop-all`, `:blackout` | **finish** (with #2) | `triggers.clj:107-108`; IN-13 "Play/Stop"; dark-means-dark retargets `:blackout` (`00-plan.md:136`) | S |
| 5 | Action `:apply-preset` → `:preset/apply` (routed nowhere) | **dead** | improvement-review decision 17 (`00-overview.md:274`): dropped with a notice on open, item 2.3 | owned there |
| 6 | `hello/ping-device`, `CMD_PING_*` | **superseded by a rewrite** | Wanted for UX's Test button (`01-first-run.md:81`). The owner chose D-3 (b): delete it and write a fresh ping when the button is built | — |
| 7 | Non-strict `load-from-zip`; `save-to-file!`/`load-from-file` | **superseded** | Open went strict in `0c28982f`. The per-domain EDN files gave way to the zip and rig file in `d6f09f54`; the file fns were already deleted in `cb0487f9` (on master) | — |
| 8 | File > Export stub, `subs/project-file` | **superseded** | It was a TODO stub, removed in `81543135`; Save As covers it. No plan asks for an export | — |
| 9 | `state.core/save-state-debug!` | **live** | Help ▸ Save State Debug… is in every build (`title_bar.clj:211-213` → `menu.clj:447`, through `resolve`) | — |
| 10 | `model/quantize-items` | **superseded** | `param-automation/00-overview.md:84` plans to edit it. The live path is the private `quantize-item` (`model.clj:857`) | fix plan text |
| 11 | `rotation/settings` | **dead** | Saved `:seconds`/`:pause-beats` have no editor, and no plan or UX item asks for one (Phase 6 as-built: "no settings editor") | — |
| 12 | `recording?`, `replay/sources`, `cycle-rows`, the MIDI/OSC/Link readers, the 14 subs | **dead/superseded** | No plan cites them (*Ran* rg over `plans/`) | — |
| 13 | `[:projector-ui :broadcast-address]` | not dead (read by scan) | No view writes it. UX FR High (`01-first-run.md:70-72`), P-11 | not in D1 |

## 3. Finish: owner question

**F-1. Shows and transport on a controller (#2, #4).** Today a MIDI pad or key can play a cue, a vibe role or a map pad. It can't start or stop a show from the Shows tab, or press Stop or BLACKOUT. On stage, the owner could start the headliner's timeline from an APC40 pad and stop everything from a button.
- (a) ★ Add "Learn Control…" to the Shows row menu, binding `{:type :toggle-show :target [:show id]}` (momentary allowed). Add the same to the toolbar's ■ and BLACKOUT, binding `:stop-all`, and `:blackout` once dark-means-dark lands. Each gets an `action-name` label and a TestFX test. S–M.
- (b) Only the Shows row (S).
- (c) Delete `:toggle-show`, `:start-timeline`, `:stop-timeline`, `:stop-all` and `:shows/toggle-run`, and tell IN-13 no.

## 4. The owner's zip and save question

None of it is an unbuilt feature.
- **The lenient zip reader** was the old Open. `0c28982f` replaced it with the strict reader, which refuses a partial show.
- **`save-to-file!`/`load-from-file`** were the pre-zip per-domain EDN files (`d6f09f54`). They are already gone (`cb0487f9`).
- **File > Export** was a stub that was never built.
- **The real gap** in this area is Open Recent (`13-features-files.md` #6).

## 5. The deletion lanes must NOT delete

- The `triggers.clj:107-118` branches `:stop-all`, `:tap-tempo`, `:start-timeline`, `:stop-timeline`, `:toggle-show` and `:vibe-select`; `:shows/toggle-run` (`shows.clj:617`); and their tests.
- The gamepad events and `[:backend :input :gamepad :enabled?]`.
- `save-state-debug!`: drop § 4 D3's move to `dev/user.clj`, or move the Help item's call with it.
- `:broadcast-address` (only its sibling `:expanded-devices` goes).
- `load-strict`, the private `entry-bytes` and `save-to-zip!`: ILDA I2 (`ilda-import/i1`, unmerged) builds on them.

**Rejected:** `invariant-violations` on open (a UX decision, kept as the oracle); the keyframe playhead `:current-phase` (UX 02:92; in no deletion list); a grid-size editor (BL-1, new work); MTC settings (TS-15, new work).
