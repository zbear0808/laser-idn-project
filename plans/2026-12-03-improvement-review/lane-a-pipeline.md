# Lane A · pipeline: handler-owned dialogs, visible errors, routing contracts

**Status:** Done (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 02 #1, #7, #8, #10; 06 #10 (proposals 02 Q1, M3, Q3; 06 Q5)

## Start here

- Lane A of the review's six lanes (`00-overview.md` § 4), on `improvement-review/a-pipeline`: items 1.2 (§ 1), 1.17 (§ 2) and 0.3 (§ 3), in that order. Each section is a tier-1 brief with its As built.
- Done: 1.2 (`18c28d9e`), 1.17 (`7d758d12`), 0.3 (`eee1d283`, `e6387942`). Nothing is next in this lane; § 4 is what the integrator owes.

## 1. Item 1.2 · Dialogs that only their handlers fill (02 #1, #10; Q1)

Tier 1. Tightening, which AGENTS.md § Safety leaves free; its commits carry `Safety-reviewed:`.

**Repro, re-checked at `47434a57`.**
- `:ui/open-dialog` merges `:data` into any `[:ui :dialogs <id>]` and opens it (`events/handlers/ui.clj:30-42`). `:ui/update-dialog-data` merges `:updates`, or `{:active-bank-tab tab-id}`, or every event key outside `reserved-keys` (`:64-85`, `:78`), so the co-effect `:time` and the app's `:fx/context nil` land in the dialog too (#10).
- `:ui/confirm` continues the dialog's `:confirm-event` when its `:review-id` is the dialog's `[:safety-review :id]` (`:104-111`). So one forged write makes a safety question's Allow: p2 (`:ui/update-dialog-data`) or p2b (`:ui/open-dialog`), then `:ui/confirm {:review-id 777}`, widens streaming `:p1`'s zone to the full range with the lock off. The lock refuses it only while on (`events/show_lock.clj:243-245`).
- The same holds for a forged `[:ui :dialogs :rig-report :hardware]`, which Import n new lasers takes (`events/handlers/rig.clj:155-161`, `:266-275`), and a forged `[:ui :dialogs :unsaved-confirm :pending]`, which Don't Save sends again with `:force? true` (`events/handlers/menu.clj:412-419`).

**Dispatchers (grep of `src/` and `test/`).**
- `src/`: none opens or fills the three dialogs but the confirm's choice combo, which writes `:choice-value` (`views/dialogs/confirm.clj:44-46`) and keeps doing so. The rest open or fill their own dialogs: `events/handlers/shows.clj:107`; `views/components/grid_cell.clj:366`, `:522`; `rig_strip.clj:135`; `zone_pattern_editor.clj:576`; and `views/dialogs/{cue_chain_editor,effect_chain_editor,timeline_cue_editor,zone_group_editor,add_projector_manual}.clj`.
- `test/`: four UI tests open them through `:ui/open-dialog` only to show the window: `ui-test.dialogs-test` (`:179`, `:331`), `ui-test.main-window-test` (`:329`) and `ui-test.keyboard-trigger-test` (`:339`). They write the dialog with `events/write-state!` instead, as `dialogs-test` already does for the rig report's show.

**Files.** `events/handlers/ui.clj`; `test/laser_show/events/ui_handlers_test.clj`; the four UI tests.

**Rule to keep.**
- Only their handlers open and fill `:confirm`, `:unsaved-confirm` and `:rig-report`. These are `guard/ask` and `guard/ask-review` (`events/safety_guard.clj:51-60`, `:317-337`), the `request-*` handlers, `menu/ask-first` (`events/handlers/menu.clj:74-82`), `menu/prepare-open` (`:222-248`) and the `:rig/*` handlers. The generic events write nothing there but the confirm's `:choice-value`. `:ui/close-dialog` is unchanged.
- A safety question's Allow comes only from its own question (`guard/review-answer`, `events/safety_guard.clj:339-357`).
- Every other dialog opens and updates as before, but the extra-key merge takes no co-effect or meta key: no qualified key (`:fx/*`, `:history/*`), nor `:time`, `:fresh-learn-id`, `:source-trigger`, `:source-input`.

**Tests** (pure pipeline, written failing first):
- `laser-show.events.ui-handlers-test/a-forged-safety-question-widens-no-zone-test`: p2 and p2b, and a forged rig report's Import; the real question's Allow still widens.
- `laser-show.events.ui-handlers-test/generic-dialog-writes-leave-handler-owned-keys-test`
- `laser-show.events.ui-handlers-test/update-dialog-data-writes-no-co-effects-test`
- Kept green: all of `laser-show.events.ui-handlers-test`, `laser-show.events.core-test/fx-event-placeholder-test`, `laser-show.ui-test.setup-dialogs-test/delete-group-asks-and-retargets-test` (the choice combo), and the four UI tests above.

### As built

- `18c28d9e`: `ui.clj`'s NEW `handler-owned` map (`{:confirm #{:choice-value} :unsaved-confirm #{} :rig-report #{}}`) and NEW `dialog-field?`. The four UI tests write their question with `events/write-state!`. `views/dialogs/confirm.clj`'s docstring says who fills the dialog.
- Red first: the three new tests failed at HEAD. p2 and p2b widened `:p1` to `[-1.0 -1.0 1.0 1.0]`, the forged rig report imported `:p9`, a forged `:pending` made Don't Save send `{:event/type :file/exit :force? true}`, and `:time` landed in the dialog. After the fix they pass.
- Runs, all green: `-n laser-show.events.ui-handlers-test` (22 tests); `core-test`, `projector-handlers-test`, `menu-file-handlers-test`, `rig-handlers-test`, `show-lock-test`, `helpers-test`, `shows-handlers-test` and `history-handlers-test` (295 tests in one JVM); headless UI `each-dialog-opens-with-its-expected-title-test`, `question-dialogs-keep-enter-and-escape-test`, `confirm-dialog-uses-theme-classes-test`, `modal-windows-do-not-play-cues-test` and `delete-group-asks-and-retargets-test`. kondo is clean on the changed files.
- A press id (`:history/gesture-id`) on an event whose press isn't open makes the pipeline drop the event (`events/handlers/history.clj:493-495`), so the co-effects test checks that key through the handler.
## 2. Item 1.17 · Errors a performer can see (02 #8; M3)

Tier 1.

**Repro, re-checked at `47434a57`.**
- `agent-error-handler` only logs (`app.clj:96-102`), so a press whose handler throws does nothing on screen (probe a2).
- cljfx runs an event's effects in one `doseq` (`cljfx.event-handler/wrap-effects`, 1.10.6), so an effect that throws also skips the effects after it. `guard-all` wraps each effect only to drop a retired app's (`events/core.clj:1002-1015`).

**Files.** `events/core.clj`; `app.clj` (`agent-error-handler`'s docstring); `test/laser_show/events/core_test.clj`.

**Changes.**
- NEW `with-handler-errors`, the outermost step of `ordered-pipeline` (`events/core.clj:990-993`), which the app's `instance-handler` and `event-handler` run. A throw anywhere in the pipeline (a handler or a middleware) is logged at ERROR with the event type. The event's effects are then only the notice "Something went wrong with <label>; see the log" on its own `:state`, at `:error` (`h/show-notice`, `events/helpers.clj:73-87`). The label is `history/format-event-description`'s, as in the show lock's refusals.
- It wraps `ordered-pipeline`, not `handle-event-pipeline`: the walks call the latter and report a thrown handler as a failure (`test/laser_show/state/history_walk_test.clj:392-396`, `test/laser_show/timeline/transport_walk_test.clj:377-381`, `test/laser_show/vibes/engine_fuzz_test.clj`).
- `guard-all` wraps each effect in the same catch, so the event's other effects still run. The exceptions are `:state` (a write the write guard refuses must stay loud), `:dispatch` and `:dispatch-n` (a follow-up's own handler and effects are caught where they run) and `:dev/deliver`. The notice for a failing effect names its event: a NEW `ThreadLocal` holds the type of the event whose effects run, set by `with-handler-errors` and put back by `run-inline`. The notice is a path write of `[:ui :notice]` on the event thread, as `:output/write-status` does.
- One notice per event type per notice lifetime: while the status bar shows that type's notice, another failure adds none, and no new timer.

**Rule to keep.** The write guard still throws on a refused write (`:state` isn't caught). In dev mode the lost-update check also tags the notice's write-back. The show lock stays innermost and refuses as before. An event that doesn't throw gets exactly the effects it got before. An unregistered effect key still throws in cljfx's `wrap-effects`.

**Tests** (failing first): `laser-show.events.core-test/a-throwing-handler-shows-a-notice-test` and `laser-show.events.core-test/a-throwing-effect-shows-a-notice-and-the-rest-run-test` (probe a2 as tests). Kept green: `laser-show.events.core-test`, `laser-show.renderer-wiring-test`.

### As built

- `7d758d12`: in `events/core.clj`, NEW `turn-type` (the ThreadLocal), `failure-text`, `failure-notice`, `effect-failed!`, `with-handler-errors` and `uncaught`. `ordered-pipeline` is now `(with-handler-errors (state-first handle-event-pipeline))`, and `run-inline` puts `turn-type` back. Docstrings updated: the ns, `effects`, `guard-all`, `ordered-pipeline`, and `app.clj`'s `agent-error-handler`.
- NEW headless UI test `laser-show.ui-test.status-bar-test/a-press-whose-handler-fails-says-so-test`: a real click whose handler throws shows "Something went wrong with Trigger cell; see the log", and the next press plays.
- Red first:
  - At HEAD both core tests errored, the throw reaching the caller (`the probe's handler failed`, `No space left on device`).
  - The UI test timed out against the old `events/core.clj`, with no notice shown.
  - With the restore in `run-inline` taken out, the follow-up case failed, its notice saying "Probe 2" instead of "Probe".
- Runs, all green:
  - `-n laser-show.events.core-test` (41 tests).
  - `renderer-wiring-test`, `history-walk-test`, `transport-walk-test`, `engine-fuzz-test`, `show-clock-test`, `devices-test`, `link-test`, `handlers.input-test`, `show-time-test` and `rig-autosave-test` (187 tests in one JVM).
  - Headless UI `-n laser-show.ui-test.status-bar-test -n laser-show.ui-test.app-lifecycle-test` (18 tests).
  - kondo is clean, and `clj -M:mac-arm:reflection` passes at the baseline.
- Checked against the pipeline order (02 § 2):
  - The write guard: `:state` isn't caught, so a refused write still throws to the caller or the agent's handler.
  - The lost-update check: in dev mode it tags the notice's write-back too.
  - The show lock: still innermost, and `handle-event-pipeline` is unchanged.
## 3. Item 0.3 · Contract tests for routing and effects (02 #7, Q3; 06 #10, Q5)

Tier 0.

**Repro, re-checked at `47434a57`.**
- Nothing checks that an `:event/type` literal names a routed domain (`events/handlers.clj:48-93`), nor that it is a branch of that domain. A reader probe of `src/` finds 318 types in map literals, and 372 with the `assoc`s and the `if`/`cond` branches (`{:event/type (if press? :vibe/press :vibe/release)}`, `events/handlers/triggers.clj:128`).
- All but `:preset/apply` (`events/handlers/triggers.clj:185-186`) are branches: a `case` on the type in the domain's routed fn, or in the fn of its own namespace it hands the event to (`keyframe`, `list`, `modulator`, and `chain` through `(def handle core/handle)`), or a key of `show-handlers` (`events/handlers/timeline.clj:670-711`).
- `dev/event_audit.clj` reports 65 false "missing handlers" and misses `:preset/apply` (06 #10). Nothing in the repo uses it. A parked plan cites its approach (`plans/2026-11-24-plugins/02-phases.md:183`) and gets a pinned link.

**Files.** NEW `test/laser_show/events/routing_contract_test.clj`; the step runners (`run`) of `test/laser_show/state/history_walk_test.clj` and `test/laser_show/timeline/transport_walk_test.clj`; delete `dev/event_audit.clj`.

**Rule to keep.**
- `:preset/apply` is the one known exception in both tests. Its future is the owner's decision 17 (`00-overview.md` § 6; 02 #7). A known exception that stops failing fails the test, so the list can't go stale. Lane C lists it the same way in the trigger table's pin.
- The transport walk's change stays in its step runner and its assertion. Lane D adds a step to its step generator.

**Tests:**
- `laser-show.events.routing-contract-test/every-event-type-literal-names-a-routed-domain-test`
- `laser-show.events.routing-contract-test/every-event-type-literal-is-a-branch-of-its-domain-test`
- `every-effect-key-is-registered-test`, one in each walk namespace: each walk's runner refuses an effect key `events/effects` doesn't register, as cljfx's `wrap-effects` throws in the app, so the walk fails with its seed and shrunk steps. This test is red first: an unregistered key gets through before the runner checks.
- The walks' own tests then check every event of every step and seed: `laser-show.state.history-walk-test/undo-and-redo-round-trip-for-random-edits-test` and `laser-show.timeline.transport-walk-test/transport-invariants-hold-for-random-steps-test`.

### As built

- `eee1d283`:
  - NEW `test/laser_show/events/routing_contract_test.clj`: 372 event types read from `src/`; the routes are read from `handle-event`'s `case`, and each domain's branches from the source of its routed fn and the fns of its namespace it calls.
  - The two walks' `run` throw on an unregistered effect key. The history walk's ns docstring lists the invariant; the transport walk's docstring is left to lane D.
  - `dev/event_audit.clj` deleted, and the plugins plan's citation pinned to `dev/event_audit.clj@47434a57`. The 2026-11-07 review's two mentions stay: it is a frozen report.
- `e6387942`: the section-header comments of lane A's new tests folded into their docstrings and testing strings.
- Red first:
  - With no known exception listed, both contract tests failed on `[:preset/apply "src/laser_show/events/handlers/triggers.clj" 186]` and nothing else.
  - With `:grid/trigger-cell` taken out of grid's branches (a mutation, reverted), the branch test named its two senders.
  - With the check taken out of the runners, both `every-effect-key-is-registered-test` failed.
- Runs, all green: `-n laser-show.events.routing-contract-test -n laser-show.state.history-walk-test -n laser-show.timeline.transport-walk-test` (7 tests; the walks on their default seeds), `-n laser-show.events.ui-handlers-test -n laser-show.events.core-test` after `e6387942` (63 tests), and `-n laser-show.docs-test`. kondo is clean.

## 4. For the integrator

- **Suites:** the full unit and UI suites, once, on the merged tree. 1.17 changes what the running app does when a handler or an effect throws: a UI test that hit a handler error silently before now sees a status-bar notice, and the log has the error.
- **Sweeps owed** (I ran the default seeds only): `UNDO_FUZZ_SEEDS=200 clj -M:<platform>:test -n laser-show.state.history-walk-test` and `TRANSPORT_FUZZ_SEEDS=200 clj -M:<platform>:test -n laser-show.timeline.transport-walk-test`. Both runners now also check every effect key.
- **No speed claim:** 1.17 adds a `ThreadLocal` set and a `try` to each event, *unverified* by the scorecard.
- **Expected conflicts:**
  - `test/laser_show/timeline/transport_walk_test.clj` with lane D: mine are `run`, the NEW pin right after it, and one require (`laser-show.events.handlers.timing`); theirs is the step generator.
  - The routing contract test reads all of `src/`, so after the merge it checks lane D's new show-clock report, and lane C's trigger table. Lane C lists `:preset/apply` as its known exception too.
  - The four UI tests changed in 1.2 and `status_bar_test.clj` (1.17), if another lane edits the same tests.
- **Outside my lane, not fixed:** none found beyond the review's own findings.