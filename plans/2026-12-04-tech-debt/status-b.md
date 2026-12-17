# Status check b: tech-debt/02 and tech-debt/10 (2026-12-09)

Reviewer b, read-only, at `e842569c` (worktree `tech-debt-status`). Verdicts are *Read* unless marked *Ran*. The one run was `clj -M:mac-arm:test -n laser-show.events.routing-contract-test`: 3 tests, 12 assertions, 0 failures (*Ran*).

## Plan 02: Pure handlers: time, ids and the machine come in, and the ban says so
**Verdict:** partly done. Two side items landed by other work: Save State Debug is an effect, and the dead `user.home` `or` branches in `menu.clj` are gone. P1, P2, P4, P5, P6 and P7 are not started, and the site lists have grown since the plan was written.

### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P1 · one clock | Open | `h/current-time-ms` still falls back to the wall clock, `events/helpers.clj:13-20`. History reads the clock itself at `history.clj:89` (`handle-gesture-timeout`) and `:414` (`wrap-history`). There is no `with-co-effects` in the pipeline (`events/core.clj:779-793`), and the co-effects are still `:state` and `:time` (`core.clj:830-835`, `co-effect-time` `:131`). | All of it. There are 21 callers: 20 in 11 handler files, plus `vibes/engine.clj:416`, which also has its own `(or (:input-time event) …)` fallback. The 18 hits in `cue_timing.clj` are a parameter with the same name, not callers. |
| P2 · ids from a seed | Open | There is no `common/ids.clj` (`common/` holds only `timing`, `util` and `worker`). `random-uuid` appears on 27 lines under `events/`: `helpers.clj:68`, `:99`; `core.clj:738` (`new-learn-id`); shows 6; projector 5; timeline 5; rekordbox_import 2; recording 2; input, timing, step_grid and djlink 1 each. | All of it. The P2 handler sites (no P7 file) are now 18, not 17: shows `:40`, `:61`, `:70`, `:112`, `:352`, `:562`; projector `:51`, `:57`, `:95`, `:184`, `:233`; rekordbox_import `:55`, `:223`; input `:55`; timing `:47`; step_grid `:202`; and the NEW `handlers/recording.clj:109-110`. The `grid.clj:50` site is gone. `h/parked` is at `helpers.clj:113-119`, and `not-dialog-fields` at `ui.clj:58-59`. |
| P3 · the machine and globals become effects | Partly done | **Done:** Save State Debug returns `:debug/save-state` (`92ce773f`, consolidation F-4; `menu.clj:470-474`, effect `core.clj:339-347`), so there is no `require` or `resolve` in any handler. Note the key is `:debug/save-state`, not the plan's `:dev/save-state`. **Done:** the dead `or` branches of Open and Save As are gone (`f324343d`, deslop; `menu.clj:144`, `:264-266`). | `user.home` is still read in handlers: `addons.clj:28`, `rekordbox_import.clj:88`, and the NEW `ilda.clj:20` (from `de487189`, ILDA import). The two debug toggles still flip globals, and the IDN one reads its global back (`menu.clj:442-458`). Play still calls `ze/reset-zone-debug!` (`timing.clj:67-70`, require `:24`). Save As still makes the dated name in the handler (`menu.clj:271-273`). There is no `project-filters`: the filter is copied at `menu.clj:145-146` and `:274-275`. `make-chooser` is at `core.clj:617-640` and has no home default. |
| P4 · the pure code's ids | Open (grown) | `animation/chains.clj:173`, `:188`, `:206`, `:216`; `animation/cue_chains.clj:47`; `routing/zone_maps.clj:212`; `state/persistent.clj:276` (`begin-document`). The `prepare-open` docstring still says "Pure, but for…" (`menu.clj:194-195`). | All of it, plus the sites the 12-08 recount added: `timeline/playback.clj:108`, `timeline/replay.clj:425`, `:477`, and `timeline/recording.clj`, 10 lines (`:490`, `:491`, `:1024`, `:1034`, `:1128`, `:1148`, `:1180`, `:1183`, `:1737`, `:1751`). `state/recent_file.clj:87` and `persistent.clj:527` name temp files (I/O), not document ids; I'd leave them out. |
| P5 · logs | Open | There are still 77 `log/` calls in `events/handlers/`: 26 INFO, 28 DEBUG, 8 TRACE, 11 WARN, 4 ERROR (*Ran*, grep). `menu.clj` still has 33. | All of it. § 4's line table has drifted throughout, e.g. "File > Open" is now `menu.clj:141` and "Help > Save State Debug" `:472`. `timing.clj`'s one log line is now `:280` ("Setting global trigger mode"). |
| P6 · the ban | Open | The `handlers` group is still `^laser-show\.events\.handlers\.(?!input-mapper$)` (`.clj-kondo/config.edn:159`). Its ban is I/O, `future`, `swap!`/`reset!` and the io vars only (`:182-195`). | All of it. In-scope files that read the clock at HEAD (grep): `helpers.clj:20`, `history.clj:89`, `:414`. None calls `rand*`, `shuffle`, `getenv`, `nanoTime`, `resolve` or `require`. |
| P7a · timeline ids | Open, unblocked | performance-recording merged as `31ba1f0d` (Q1–Q4, T1–T2, R1–R2, P1–P2). Sites: `handlers/timeline.clj:348`, `:382`, `:479`, `:485`, `:510`; `timeline/model.clj` 8 lines (`:66`, `:534`, `:935`, `:978`, `:1072`, `:1104`, `:1217`, `:1224`). | All of it. The ex-`build` model sites now take ids from ops (`:new-take-id`, `:clip-id`, `:effect-instance-id`) with a `random-uuid` fallback. |
| P7b · djlink id | Open, blocked | `handlers/djlink.clj:112` (`sync-connection`, `:104-122`) | It waits for cdj-follow-gaps G1. |
| P7c · history logs | Open | `history.clj:113` (INFO "performed:", which was `:143`), `:154`, `:168`, `:316` | All of it. |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| 02 Q7 (Help's debug actions as effects) | Partly done | Save State Debug is done (`92ce773f`). The two toggles are not (`menu.clj:442-458`). | The toggles' `:debug/*` effects (P3) |
| 06 Q6 step 1 (no `resolve`/`require` in handlers) | Partly done | The only dynamic load is gone (`92ce773f`). The kondo ban is not built. | P6's `resolve`/`require` rows |
| E5 (`user.home` in handlers) | Changed | Three live reads now (addons, rekordbox_import, the NEW ilda). The two dead `menu.clj` branches are gone. | P3 |
| Walks' `random-uuid` redefs | Changed | 9 `with-redefs` sites in 7 test namespaces: history_walk `:360`, `:371`; trigger_walk `:228`; transport_walk `:387`, `:398`; recording_walk `:542`; takes_walk `:380`, `:393`; recording_property `:75`. | Unchanged by P2 (counting-uuids stubs the seed). Five of them are in timeline walks that P4 and P7a now affect. |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| performance-recording Q1, T1, Q2 (and build) | Yes | `31ba1f0d`, merged 2026-12-04. The performance-recording overview says Q1–Q4, T1–T2, R1–R2 and P1–P2 are done. Follow-ups: `ebd7d643`. |
| cdj-follow-gaps G1 | No | `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` is still Proposed, and `sync-connection` (`djlink.clj:104-122`) has no retry or `:dispatch-later`. |
| tech-debt/10 (P7 only) | No | See plan 10 below. |
| Wave ordering (overview § 4.4): 09 P1 first, and 05 `05-routing-debug` before P3 | 09 P1 partly (`test_support/wait.clj`, `517d4ba1`; no `run-event`). 05 routing-debug: no | The debug atoms are still in `routing/zone_effects.clj:8-20`, not in `dev-config`. |
| tech-debt/04 (where P3's effects go) | No | Every effect is still in `events/core.clj` (`effect-*` `:211-698`, `effects` map `~:940`). |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 02.1 ids from `:id-seed` | Open | No answer in `plans/`, `git log --grep`, or AGENTS.md |
| 02.2 `:time` mandatory | Open | None. Consolidation `09-common-util.md` F8 raises the same question ("Speculative"; "area 02's call") and doesn't answer it. |
| 02.3 chooser resolves home and dated name | Open | None |
| 02.4 delete narration logs | Open | None |
| 02.5 ban lands after P1–P3 with exemptions | Open | None |

### Stale in the plan
- Start here: the recount at `8045f8f9` (21 callers, 28 `random-uuid` lines) is now 21 and 27. The walk `counting-uuids` sites are 9 in 7 namespaces, not "five walks and one property test".
- § 1's lines have all drifted:
  - `helpers.clj:12-19` → `:13-20`; the id sites `:31`/`:84`/`:115` → `:68`/`:99` (2, not 3); `parked` → `:113-119`.
  - `history.clj:114`/`:489` → `:89`/`:414`.
  - `co-effect-time` `:132-135` → `:131`; `co-effects` `:1101-1106` → `:830-835`; the pipeline `:1003-1045` → `:779-793`; `new-learn-id` `:991` → `:735-738`; `make-chooser` `:818-837` → `:617-640`; `effect-dev-reload` `:756-768` → `:569`.
  - `menu.clj:578-597` → `:442-458`; `:612-619` → `:470-474` (done).
  - `timing.clj:82` → `:69`; `ui.clj:83-90` → `:58-59`; `vibes/engine.clj:526` → `:416`; `persistent.clj:297` → `:276`; `persistent.clj:28-30` (`default-projects-dir`) → `:35`.
- § 1's site table:
  - Add `handlers/recording.clj` (4 time, 2 ids), `handlers/ilda.clj:20` (user.home), and the pure sites in `timeline/recording.clj`, `replay.clj` and `playback.clj`.
  - Drop `grid.clj:50`.
  - `menu.clj`'s `:612-619` (dynamic load) and `:195`/`:327` (dead branches) are done.
- § 4 P3 and § 6/§ 7: `:dev/save-state` exists as `:debug/save-state` with `{:dir … :on-result …}` and a `:help/state-debug-saved` notice. P3 should keep that name and drop its own `:dev/save-state` row.
- § 4 P5's 35-line delete list needs redoing at HEAD. `menu.clj:603`/`:609`/`:615` are now the reload and save lines at `:462`/`:467`/`:472`, and `:618`'s move into the effect is done.
- § 10's lane P7a "after performance-recording Q1, T1 and Q2 merge": they have merged.

### Recommended next step
Get 02.1–02.5 answered. Then P1 (one clock: `helpers.clj:13-20`, `history.clj:89`, `:414`, plus a `with-co-effects` step). It is small, it is unblocked, and it matches consolidation F8. After that, P3's remainder (three chooser `user.home` reads and the two toggles) is the next cheap one, once 05's routing-debug has moved.

## Plan 10: Every event classified: the show lock and the undo labels can't drift
**Verdict:** partly done. P0 (the dead handlers) is fully done, by the consolidation review's D1/D-9 with the owner's yes. P1–P4 are not started. The plan's counts and its P3 label list have drifted.

### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P0 · delete the dead handlers | Done | `6de2fa1d` (`:projectors/toggle-device-expand`, `toggle-enabled`, `set-service-enabled`), `5d97acb0` (`:timing/link-enabled`, `set-phase-offset-target`), `40131293` (`:input/osc-enable`/`-disable`), `1e1f7699` (`:grid/select-cell`, `open-cell-editor`, `cell-clicked`), `1b60e9d1` (`:timeline/pause`, `set-track-muted`). `d9bea624` takes the 7 blocked-list entries out, with `Safety-reviewed: owner D-9 ★ 2026-12-08`. The gamepad pair is kept and finished (`as-built-gamepad-switch.md`; `views/components/gamepad_settings.clj:26`). grep finds none of the deleted types in `src`/`dev`. | Nothing. Also gone: `:history/undo`/`redo` and `:shows/set-timecode`/`set-bpm`/`set-tc-start` (consolidation Q2). |
| P1 · the pin | Open | There is no `test-resources/event-contract-pins.edn`. `routing_contract_test.clj` has 3 tests (*Ran* green), and none is a pin test. | All of it. The routed set is now smaller (P0 is done), so the golden would record no dead types. |
| P2 · one lock class per type | Open | There is no `allowed-events` or `lock-class` (grep `src test`). `wrap-show-lock` is still a `cond` over sets (`show_lock.clj:166-184`). | All of it, including `every-reviewed-safety-edit-has-a-proposal-test` |
| P3 · labels by one rule (02 Q4) | Open | The precedence is still split: `record` takes coalesce-key event-first (`history.clj:366`) and description effects-first (`:367`), and the ns doc still says "(event or effects)" (`:7-14`). There is no `generated-label` (`format-event-description` `:304-310`). | All of it. 28 of the 104 blocked types have no table label (*Ran*, a script over the two files): the plan's list minus the deleted types, plus 2 new ones, `:file/open-recent` (blocked by `757b289f`) and `:recording/clear-control` (`903055e6`). |
| P4 · the lock reads its table | Open | It waits for P2 and P3 and the owner's yes (decision 4). | All of it |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| E8 (`blocked-events` by hand) | Changed | Now 104 types in `show_lock.clj:34-69` (it was 109 in `:34-108`) | P2 |
| E7 (labels by hand) | Changed | `event-descriptions` is `history.clj:190-302`, 109 labels. Handler `:history/description` is set in 8 files (list 10, shows 7, recording 5, timeline 3, input 2, chain/core, rig, rekordbox_import 1 each). | P3 |
| 06 #10 (`dev/event_audit.clj`) | Done | `eee1d283`, as the plan says | – |
| 10-dead-events Q4, the "routed ⇒ sent" companion test | Done (by the consolidation review) | `5c6ae608`, `every-branch-is-sent-test` (`routing_contract_test.clj:167`) | – |
| Question 10.7 (`:keyframe/select`, `:chain/set-ui-mode`, `:modulator/retrigger` refused on zone patterns) | Open | Still true: `chain-edit-namespaces` `show_lock.clj:71-72`, `pattern-edit?` `:78-99` | The owner's answer, after P2 |
| The lock's non-blocked refusals | Changed | Pattern, show-timing and larger-zone refusals now use fixed texts ("Zone pattern edit refused" `:101`, "Show tempo or TC start edit refused" `:109`, "Larger safety zone refused" `:123`), not `refused-text` | § 7.1's probe should expect those texts for payload classes |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| improvement-review/0.3 (the routing contract test) | Yes | `test/laser_show/events/routing_contract_test.clj`; *Ran* green |
| Sibling seams: performance-recording's new types | Landed | `31ba1f0d`. Its new routed types (e.g. `:recording/*`) now exist unclassified, which is what P2's totality test will list. |
| tech-debt/02 (history.clj clock sites) | Not built | – |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 10.1 tier-2 question | Open | None found |
| 10.2 central table | Open | None. The consolidation review (`02-events-state.md:175`, `:189`) defers to this plan. |
| 10.3 the 34 labels | Open | None, and the list is stale (below) |
| 10.4 P4 | Open | None |
| 10.5 golden edits on class moves | Open | None |
| 10.6 delete the dead handlers, shrinking `blocked-events` | **Answered, yes** | Consolidation D-9 ★ and 10-dead-events Q3 ★; the `d9bea624` trailer "owner D-9 ★ 2026-12-08" |
| 10.7 select/UI mode under the lock | Open | None |

### Stale in the plan
- § 1: `blocked-events` is now `:34-69`, 104 types (not `:34-108`, 109). `chain-edit-namespaces` `:71-72`; `instance-addressed` `:74-76`; `pattern-edit?` `:78-99`; `commit-edit-refused?` `:103-107`; `safety-edits` `:111-117`; `reviewed-edits` `:119-121`; `refused-text` `:125-129`; `locked?` `:138-141`; `widens-a-zone?` `:143-148`; `reviewed-widening` `:150-155`; `answered` `:157-159`; `wrap-show-lock` `:166-184`. The pipeline's innermost step is at `events/core.clj:779-780`. The failure notice is `core.clj:248`.
- § 1: `event-descriptions` is now `history.clj:190-302` (109 labels, not 111). `format-event-description` `:304-310`; `push-step` `:326-334`; `record` `:355-393`; `history-excluded-events` `:171-182`; `gesture-begin-events` `:184-188`. The blocked types without a label are 28, not 31. The coalesce-key effects are at `timeline.clj:321` and `rig.clj:60`.
- § 1 and § 3: in the routing contract test, `a-branches` is now `a-branch-types` (`:37-43`), `a-routes` is `:70-76`, and `a-event-type-literals` is `:55-62`. It has three tests, not two.
- § 7.3's 34 labels: `:history/undo`, `:history/redo`, `:projectors/set-service-enabled`, `:projectors/toggle-enabled` and `:shows/set-timecode` are deleted. Add `:file/open-recent` and `:recording/clear-control`. That makes 31, if the owner keeps ★.
- § 7.2: the `:projectors/toggle-enabled` example in invariant 3 is done. `:grid/move-cell` is now at `show_lock.clj:37`, not `:38`.
- § 8: `blocked-events-name-real-events-test` is `show_lock_test.clj:303`, `history-labels-name-real-events-test` is `history_handlers_test.clj:328`, the `coordinate-and-reset…` test is `show_lock_test.clj:397`, `edit-events` is `history_walk_test.clj:113`, `edit-problem` is `:275`, and "Update param" is `modulator_editor_test.clj:533`, `:540` (not `:626`, `:633`).
- "Handed over" section: it is all done. Its count "11" was 9 types after the gamepad pair was dropped, and P0 deleted 12 types in all. Mark it built.
- The overview's row for 10 still lists "P0 dead handlers" as to do.

### Recommended next step
Mark P0 built in an As built note. Then, once 10.1 is answered, do P1, the golden plus the probe (tests only). It is unblocked, and it should be recorded now, before more feature branches add routed types.
