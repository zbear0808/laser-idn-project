# Status d: tech-debt plans 04 and 13 at `e842569c`

Reviewer d, 2026-12-09. Worktree `tech-debt-status` at `e842569c` (HEAD `d81142f0`, which adds only the brief). Paths are under `src/laser_show/` unless they start with `test/`, `dev/`, `plans/` or a dot. *Read* means grep/read; *Ran* means I ran kondo or the call graph myself.

---

## Plan 04: Effects out of `events/core.clj`

**Verdict:** open. None of the six phases is built, and every problem it names is still there. The problem has grown: there are 41 effect keys, not 37, and 10 bare `future`s, not 7. `events/core.clj` is 1,128 lines, down from 1,420 only because the comment cleanup stripped its comments.

### Phases
| Phase | Verdict | Evidence (file:line at e842569c) | What's left |
|---|---|---|---|
| 1 `04-scheduler` (02 M7, G5) | Open | `effect-dispatch-later` still runs one `future` per timer, and each timer calls `Thread/sleep`: `events/core.clj:238-243`. `effect-failed!` calls it at `:272`. The gesture alarm is still in core (`:274-315`), and its executor now uses `worker/daemon-factory "laser-show-gesture-alarm"` (`:278-281`). `schedule-gesture-wake!` is at `:283-289`, and `core_test.clj:75` redefs it. The kondo exemption for `Thread/sleep` and `runLater` is still there: `.clj-kondo/config.edn:197-202`. `app.clj:332` calls `events/dispose-gesture-alarm!` | Everything. Use `common.worker/daemon-factory` (built in `e6e14d64`) for the `laser-show-timers` thread instead of writing a new factory |
| 2 `04-async` (E3) | Open | Bare `future`s in core: `:241` (dispatch-later), `:341` (`:debug/save-state`, NEW), `:351` (`:recent/read`, NEW, no catch), `:380` (`:rig/flush`), `:429` (`:projectors/scan`), `:476` (`:addons/install`), `:502` (`:system/open-url`), `:550` (`:system/open-folder`), `:669` (`:rekordbox/read`) and `:681` (`:ilda/read`, NEW). **The scan bug is still live:** the scan catches only `Exception` (`:431`). The FX effects still wrap `Platform/runLater` by hand: `:405`, `:422`, `:601`, `:644`. There are 19 `catch`es, 17 in effects and 2 in the pipeline (`:814`, `:853`). No `future` ban exists for core | Everything, and 3 more effects to move onto the helper: `:debug/save-state`, `:recent/read` and `:ilda/read`. That makes 9 pool tasks plus 4 FX tasks. `:recent/read`'s missing catch is consolidation `review-w3-ui.md` N-2, and the helper fixes it |
| 3 `04-desktop` | Open | The chooser, fullscreen, clipboard and open-url/open-folder code is in core (`:388-425`, `:500-560`, `:588-659`). `set-folder-opener!` is at `:533`. Consolidation `10-dead-state-subs.md:48` keeps it public *because* this phase moves it | Everything. `xdg-open!`'s `ProcessBuilder` now has a `^java.util.List` hint (`:520`), but `reflection-baseline.edn` still says core has 1 warning. I didn't find where that warning is now (*unverified*) |
| 4 `04-files` | Open | Save and Open are at `:317-333` and still run inline. Save now has a `:reason` from `persistent/save-problem` (`:325`, first seen in `2ae13de5`), so phase 4 moves that version, as § 10 foresaw. New file-side effects: `:recent/remember` (`:335`, inline), `:recent/read` (`:349`), `:debug/save-state` (`:339`) and `:ilda/read` (`:679`) | Everything. The four new keys belong in `files` |
| 5 `04-runtime` (E2, E14) | Open, one part already done | The section-header comments are gone: core has no `;` lines (comment cleanup `7ac93ff7`). The ns docstring (`:2-~80`) and the registry docstring (`:858-938`, now 81 lines) are not rewritten. The registry map is `:939-980`. `*dispatch-fn` is still named that way (`:1050`). There are still 9 module `defonce`s: `:135`, `:139`, `:274`, `:278`, `:490`, `:529`, `:1028`, `:1032`, `:1050`. AGENTS.md:17 still lists only `core.clj` under `events/` | The move, the docstring rewrite and the rename. Drop "the section-header comments go" from the plan, because that's done |
| 6 `04-follow-ups-last` (02 M2) | Open | `state-first`/`leading-effects` haven't changed (`:794-804`). There are 53 `:dispatch`/`:dispatch-n` sites in handlers and vibes (grep), against about 50 in the plan. The middleware order is at `:776-790`, and `recording-handlers/wrap-capture` is now in it (`:781`) | Everything. R1 has already landed (see below), so phase 6 must also re-run the recording tests |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| § 9 "one shared daemon-thread factory for the five copies" (left to others) | Done | `common/worker.clj` `daemon-thread`/`daemon-factory` (`e6e14d64`), used at 12 src sites, including core `:280` | Nothing. Phases 1 and 2 should reuse it |
| § 8 phase-1 pin: the exact 37-key set | Changed | `core_test.clj:49-64` still uses `every?` over 32 keys | The pin must now list 41 keys (+`:recent/remember`, `:recent/read`, `:debug/save-state`, `:ilda/read`) |
| § 4.2 `Platform/runLater` message lines | Open | The kondo messages naming `events/core.clj` are at `config.edn:126`, `:129`, `:137`, `:175`. AGENTS.md:61 is unchanged | Phase 2 and phase 5 edits, at the new line numbers |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| (none declared) | – | – |
| Seam: item 1.12 / honest-status p2 (Save's failure reason) | Partly: Save has `:reason` | `events/core.clj:325` (`2ae13de5`). honest-status is still `Proposed` (`plans/2026-12-03-honest-status/00-plan.md:3`) |
| Seam: honest-status p3 (scan `:networks`) | No | No `:networks` in core |
| Seam: performance-recording R1 (`wrap-capture`) | Yes, merged before phase 6 | `31ba1f0d`, `ebd7d643`. `wrap-capture` is at `events/core.clj:781`. The plan wanted phase 6 to land first, so phase 6 now re-runs R1's tests (the recording handler tests and the capture walk) |
| Seam: cdj-follow-gaps G1 (`:dispatch-later` retry) | No | `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5:3` is `Proposed`. `events/handlers/djlink.clj` has no `:dispatch-later` |
| Seam: tech-debt/02, 03, 05, 06, 08, 10, 13 | 13's comment part done (comment cleanup). The rest are unbuilt, apart from deletion-only slices (03 P3 router cut `510af989`, 05 P3 `725ab8e8`, 07 P1, 08 § 1.5) | `git log --grep tech-debt` |
| Consolidation overlap | Defers to this plan, no contradiction | `02-events-state.md:174`, `:180` leave `def effects`, its docstring and the `:multi-engine/start`/`refresh` pair to 04. `10-dead-state-subs.md:48` keeps `set-folder-opener!` for phase 3. `05-output-tooling.md:217` offers F9's `output-errors/guarded` for `events/core.clj:674` (rekordbox-read's catch), which phase 2's helper replaces anyway |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 04.1 timers by id | Open | None in `plans/`, `git log --grep`, or AGENTS.md |
| 04.2 a stopped app's timers | Open | None |
| 04.3 FX effects on the helper | Open | None |
| 04.4 module atoms | Open | None |
| 04.5 follow-ups last as phase 6 | Open | None |

### Stale in the plan
- "37 keys / 31 fns" is now 41 keys. The four new ones are `:recent/remember` and `:recent/read` (`d5d273e3`, `f1f4bbcf`), `:debug/save-state` (`92ce773f`) and `:ilda/read` (`de487189`). Rewrite § 6's table and § 7 invariant 1.
- "Seven bare `future`s" is now 10 (above). § 7's effect/`:done`/`:failed` table needs rows for `:debug/save-state`, `:recent/read` and `:ilda/read`.
- Every `events/core.clj` line number has moved. Roughly: the turn and timers `:211-315`, save/load `:317-333`, scan `:427-436`, `state-first` `:794-804`, `guard-all` `:840-855`, the registry `:857-980`, the event thread `:1024-1128`. The registry docstring is now 81 lines, not 70.
- `app.clj` lines: `set-dispatch-fn!` `:226`, `:334`, `:393`; `set-exit-fn!` `:228`, `:333`; `dispose-gesture-alarm!` `:332`; the `stop!` docstring `:297`. Not `:258`, `:260`, `:385-392`, `:453`.
- `.clj-kondo/config.edn`: the core exemption is `:197-202`, not `:102-104`.
- The gesture alarm's executor already uses `worker/daemon-factory`; § 3's "daemon thread factories (`input/devices.clj:221-225` and four more)" is now one shared helper.
- Phase 5's "the section-header comments go" is done by the comment cleanup.
- `core_test.clj` line numbers: the folder-opener tests are at `:183-189`, the gesture-alarm test at `:66`, and the key pin at `:49`.
- AGENTS.md:62 is now `:61`.

### Recommended next step
Answer decisions 1 and 3, then build phase 1 (scheduler, size S) and phase 2 (async helper) together on one branch, since both are small. Phase 2 fixes the live scan-stuck bug (`:431`) and `:recent/read`'s missing catch. Refresh § 1, § 6 and § 7 for the 41 keys and 10 futures first.

---

## Plan 13: Lint and comment gates

**Verdict:** partly done. Phase 1 is superseded and phase 3 is done by other work. Phase 2 (kondo infos to warning, `dev/` linted) is open. Phase 4 is partly done, and phase 5 is now unblocked and half done.

### Phases
| Phase | Verdict | Evidence | What's left |
|---|---|---|---|
| 1 `13-headers` | Obsolete | Superseded by the comment cleanup (`7ac93ff7`, plan `cec3c2b8`). `test/laser_show/comments_test.clj` fails on any `;` comment but a spec citation. `events/core.clj` has 0 `;` lines. The plan's Start here already says so | Nothing. Delete phase 1 and decisions 13.1 and 13.2 |
| 2 `13-kondo` | Open | *Ran* `clj -M:kondo --lint src test scripts`: 0 errors, 0 warnings, **11 infos**, all `:redundant-primitive-coercion`. They are at `animation/effects/points.clj:47`, `:82`; `animation/fit_guard.clj:226`; `events/handlers/timeline.clj:378`; `routing/rig.clj:135`; `routing/targets.clj:240`; `routing/zone_maps.clj:148`; `test/…/events/timeline_handlers_test.clj:1133`; `test/…/state/history_walk_test.clj:265`; `test/…/test_support/source_comments.clj:330`; `test/…/timeline/replay_test.clj:465`. `config.edn:1-16` raises no info linter. `budget` still has no `^long` (`fit_guard.clj:63-68`). *Ran* `--lint dev`: 8 errors, 2 warnings, 3 infos, the same as the plan says (help.clj, plus `dev_renderer.clj:35`). CI lints `src test scripts` (`build-and-test.yml:77-78`, `c41c399e`), and its comment `:74-76` still says dev/ isn't linted | The nine levels, the `budget` hint, the six live coercion sites (5 of them new), `:exclude-files` for help.clj, the dev-renderer exclude, and the "Lint dev/" step. Also fix `deps.edn:257`'s "Use: … src test dev" (consolidation `review-integration-quality.md:58`) |
| 3 `13-common` | Done | `3e04bcbf` (QH4) deleted the 16 timing vars with their tests, and the `common.timing` sleep exemption. AGENTS.md:61 names `park-until`. `a10883f1` deleted the dead util vars, fixed `remove-keys`/`remove-vals` (`util.clj:88-98`), and moved `->map`'s docstring in front of its argument vector (`:108-112`). `test/…/common/util_test.clj` exists, with `->map-test` `:89`. *Ran* `clj -M:callgraph dead`: no `common.util` or `common.timing` var | Consolidation 09 F4's two-line residue: inline `keepv-indexed` (one caller, `views/components/show_table.clj:100`), and make `max-park-nanos` private (`timing.clj:18`). Either 09 F4 or this plan takes it |
| 4 `13-small` | Partly done | Done: the narration in comment lines (comment cleanup); the `:preview/set-cell-target` text in `ui.clj` (gone); `handle-list-event`'s docstring (the fn is now private with none, `list.clj:324`); the `modulator_registry`/`list.clj` headers. Still there: narration "have moved to chain.clj" at `events/handlers/cue_chain.clj:17`, `events/handlers/effects.clj:11` and `:134`; the dead event name `:chain/add-item` at `cue_chain.clj:178` (no such event in `src/`); `vibes/faders.clj:170-173`, which still restates the cue slots through its own `concat` (also `reactions.clj:268-270`); the two NEW pins (`slot-wired-by-every-cue-slot-test`, `reactions-read-every-cue-slot-test`) are absent | The three docstring lines, the `:chain/add-item` line, `faders.clj`'s `slot-cells`, its two pins, and the handed-over `app.clj` logs (below) |
| 5 `13-last-infos` | Partly done, unblocked | Its blockers have landed. `model.clj`'s `boolean` is gone (`d17e1ed8`; `track-group?` `model.clj:85-89`). `points.clj:47`, `:82` still coerce, and need the `budget` hint from phase 2 | Fold it into phase 2: hint `budget` and drop the three `(long …)`. No exemptions are needed now |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| `rig_strip.clj:512` nested `+` | Done | `rig_strip.clj:411` is flat (`e2627d0a`) | – |
| `vibes/library.clj:539` `boolean` | Done | Gone (`d9ff56b1`) | – |
| `rig.clj:143`, `targets.clj:262`, `history_walk_test.clj:316` | Open, moved | Now `rig.clj:135`, `targets.clj:240`, `history_walk_test.clj:265` | Phase 2 |
| Handed over from 08: `app.clj`'s message-only logs | Open, moved | `app.clj:260`, `:267`, `:271`, `:275`, `:282` call `(.getMessage e)`, and `:169` calls `(ex-message e)` (a sixth) | Log the throwable in each |
| Handed over from 10: `handle-list-event`'s docstring | Done | It's a private fn with no docstring now (`list.clj:324`) | – |
| § 1.2 `dev/user.clj` quirk (`djlink-sim` require) | Still true, moved | `dev/user.clj:263`, inside `(comment` `:242` | It's why dev needs its own run |
| A8, I4 | Unchanged (no action) | – | – |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| frame-copying/2 (phase 5) | Yes | `6cc63379` (phases 2–4 merged) |
| performance-recording/Q1, T1 (phase 5) | Yes | `31ba1f0d`. `plans/2026-12-02-performance-recording/00-overview.md:3` says Q1–Q4, T1–T2, R1–R2 and P1–P2 are done |
| Seam: tech-debt/02, 03, 04 (`app.clj`, handler files) | Not built | Phase 4's `app.clj` logs no longer need to wait: 03's mapper line is still `app.clj:229`, and 04 hasn't touched `app.clj` |
| Consolidation overlap | 09 F4 marks phase 3 stale, and it is right | `plans/2026-12-07-consolidation-review/09-common-util.md@5257d6b5:47-59` asks for phase 3 to be marked Done, with `keepv-indexed` and `max-park-nanos` left. No item contradicts phases 2 or 4 |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 13.1 what the gate counts | Obsolete | The comment cleanup bans all comments |
| 13.2 where it counts | Obsolete | The comments test covers the code dirs listed in AGENTS.md § Comments |
| 13.3 raise all nine info linters | Open | None found. Seven of the nine still fire 0 times (*Ran*) |
| 13.4 narration reviewed, not gated | Open, but smaller | The comment cleanup's Q4 gates excuse docstrings only (`2c332573`), not history narration |
| 13.5 delete the 30 dead helpers | Obsolete (done without the decision) | `3e04bcbf`, `a10883f1` |

### Stale in the plan
- § 1.1, § 3, § 4 phase 1, § 7's header table, § 8 phase 1, § 10 lane 1, and the header rows in "Left to the plan that owns the file": all superseded. § 1.1's header counts (1,466 lines) are now 0.
- § 1.2: there are 11 infos now, not 9, at the sites listed above. The `:redundant-nested-call` count is 0. CI now lints `scripts`, and its comment is `build-and-test.yml:74-76`, not `:70-74`. The plan's `deps.edn:239`/`:240-242` is now `:257-260`.
- § 1.3 and § 7's `common/` table, and § 8 phase 3: done. Seven of the listed util vars (`mapv-indexed`, `removev`, `mapcatv`, `filter-keys`, `remove-keys`, `remove-vals`, `keepv-indexed`) now have callers and must stay. The timing-test list is gone.
- Phase 4's line list: `cue_chain.clj:17`, `:178`; `effects.clj:11`, `:134`; `faders.clj:170-173`; `app.clj:169`, `:260-282`. The rest are gone.
- Phase 5's "Blocked" status: unblocked, and its `model.clj` half is done.
- `fit_guard.clj:59`/`:236` is now `:63-68`/`:226`; `points.clj:56`/`:97` is now `:47`/`:82`.

### Recommended next step
Cut the plan to one phase: phase 2 with phase 5 folded in. That means the `budget` hint, the 11 coercions, the nine levels at warning if 13.3 gets a yes, and a separate `dev/` lint step. Add phase 4's remaining three docstrings, `faders.clj` and the six `app.clj` logs as a second small commit. Then delete the plan (rule 11).
