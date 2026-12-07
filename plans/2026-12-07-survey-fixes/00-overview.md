# Survey fixes: what the 2026-12-07 skill survey found

**Status:** Building (2026-12-07)   **Last verified against:** `961dcba0`
**Depends on:** none   **Supersedes:** none   **Related findings:** the skill survey (deslop, thermo-nuclear review, oxlint-config, improve-codebase-architecture), run 2026-12-07 at `d525081a` and re-checked at `961dcba0`

Paths are under `src/laser_show/` unless they start with `test/`, `.clj-kondo/` or `plans/`. Three tier-1 briefs, one per lane. They share nothing but the merge points named in § 10.

## Start here

- The owner said go on 2026-12-07 ("work on the issues you already found"). Every lane runs to its as-built note; the integrator merges.
- **Not here:**
  - kondo's `:unused-binding` (54 sites) waits on the owner's yes.
  - The section-header gate and kondo's info-level linters are `tech-debt/13` (branch `tech-debt/plan`).
  - Splitting `timeline/model.clj` (1622 lines) and `timeline/recording.clj` (2020), and turning `recording.clj`'s `boundary` into a classifier, need a plan of their own after lane B lands.
  - `menu.clj`'s "stop recording first" check at :187, :205, :284 and :418 is already one helper (`recording-waits?`, :169), so it's dropped.

## A. Arrow keys in the spatial canvas (`survey-fixes/arrow-keys`)

- **Repro:** `views/components/visual_editors/spatial_canvas.clj:370-377` computes `dx` and `dy` with `(case code KeyCode/LEFT … KeyCode/RIGHT …)`. `case` doesn't evaluate its tests: it compares `code` against the *symbol* `KeyCode/LEFT`, never matches, and `dx` and `dy` are always `0.0`. The arrows are claimed and consumed, but the point never moves. `scale_canvas.clj:338` does the same job correctly with `condp =`.
- **Why the tests are green:** `laser-show.ui-test.keys-test/spatial-point-editing-keeps-tab-and-the-four-arrows-test` checks which keys are claimed, not that the point moves.
- **Files:** `spatial_canvas.clj`, `.clj-kondo/config.edn` (`:case-symbol-test {:level :error}`, with a one-line why), and a test.
- **Test first:** a test showing that Right moves the selected point's `:x` by `step`, and Up moves its `:y`. Use a pure test of the key handler if its seam allows, otherwise TestFX in `keys-test` or the canvas's own UI namespace. Run it red, then green.
- **Check:** kondo on `src test` at warning level, with zero `:case-symbol-test` hits; the new test; `keys-test`.

## B. One reader each for BPM and the show's loop (`survey-fixes/show-readers`)

- **BPM:** about 20 sites in `src/` write the default BPM as a literal, `(double (or <bpm> 120.0))`. Among them are `animation/show_time.clj:259,682`, `animation/time.clj:154`, `input/link.clj:332`, `services/show_clock.clj:151,275,295`, `subs.clj:3277`, `timeline/layout.clj:307`, `timeline/playback.clj:188`, `timeline/recording.clj:404,532,1099,1859`, `timeline/replay.clj:301,349`, `vibes/engine.clj:647`, `views/components/visual_editors/timeline/inspector.clj:383` and `views/components/visual_editors/timeline_editor.clj:871`.
  - `domains/default-bpm` exists (`state/domains.clj:23`), and `ex/bpm` (`state/extractors.clj:89`) returns the raw value. `or` catches nil only, so a NaN BPM goes through.
- **The rule to keep:** AGENTS.md "Defaults, not `or`".
  - The state's BPM is read through one reader that returns `(or (cue-timing/finite raw) domains/default-bpm)`. Choose its home so the dependency rule holds: pure dirs don't require `state.core`.
  - A fn that takes `bpm` as an argument gets a finite one from its caller and drops its own `or`.
  - The per-cue fallback chain (`timeline/playback.clj:188`, the cue's BPM, then the global one) stays a named chain.
- **Loop:** `timeline/recording.clj` already reads the loop once, finite and with a positive duration, through its private `loop-brace` (:440) and `loop-of` (:730). The other readers don't:
  - `timeline/replay.clj:137` `loop-span` guards with `number?`, so a NaN start or duration goes through;
  - `timeline/layout.clj:155` `content-beats` and `:491` default with `(or start 0.0)` and `:or`;
  - also check `layout.clj:471`, `model.clj:1494` and the editor views that draw the loop.
  - Fix: move `loop-brace` and `loop-of` into `timeline/model.clj` as public fns (**NEW** there), and have recording, replay, layout and any view reader call them. A reader that wants the brace while the loop is off uses `loop-brace`.
- **Finite checks:** replace hand-made `Double/isFinite` and `number?` checks with `cue-timing/finite` in the timeline files this lane touches (`model.clj:415,930,1116,1552`, `quantize.clj:27,39`, `recording.clj:1752`, `replay.clj:154`). Leave a check alone where it tests a primitive double already in hand (such as `recording.clj:1561,1779`). Re-find each line by name: the file moves.
- **Tests first:**
  - a NaN, Inf or text `:loop` start or duration is off for replay, as it already is for recording;
  - `content-beats` ignores such a loop;
  - a NaN BPM in the state makes each reader return `domains/default-bpm` (show clock tick, vibe engine, recording);
  - add a NaN BPM to `laser-show.services.open-sweep-test`'s fixture if it isn't there.
- **Check:** the touched namespaces' tests (`timeline.*`, `show-clock`, `show-time`, `vibes.engine`, `link`, `subs`), `open-sweep-test`, the reflection check (type-hinted dirs), and kondo. This is a frame-path change (`animation/`, `services/`), so take a frame contact sheet before and after (the `targeted-ui-testing` skill), and name both in the as-built note.

## C. Handler namespaces aren't libraries (`survey-fixes/handler-edges`)

- **Now:** pure and UI code requires `events.handlers.*`:
  - `vibes/engine.clj:44` requires `handlers.grid` for `start-cue` (`events/handlers/grid.clj:36`);
  - `timeline/model.clj:38` requires `handlers.list.helpers` for `move-items` (:1309);
  - `subs.clj`, `views/components/keyboard_settings.clj`, `views/dialogs/unsaved_confirm.clj` and `views/key_triggers.clj` require handler namespaces. Find what each uses.
- **Also:** `events/handlers/chain.clj` is a 20-line re-export "for backwards compatibility" that fails the deletion test. The item tree is read by path in `animation/chains.clj` and edited by id in `events/handlers/list/helpers.clj`.
- **Do:** move each pure fn those callers use to the domain namespace that owns its data, under `animation/`, `routing/`, `timeline/`, `vibes/`, `triggers/` or a new pure `events`-free namespace. Keep the handler namespace calling it. Then:
  - point every caller at the moved fn;
  - delete `handlers/chain.clj` after moving its callers;
  - add a kondo rule failing any require of `laser-show.events.handlers.*` from the pure dirs, `subs` and `views/`. Follow how `.clj-kondo/config.edn` already enforces the dependency rule.
- **Not:** no change of behaviour, and no subscription made coarser. Read `plans/2026-12-04-tech-debt/02-pure-handlers.md` and `05-pure-dirs-runtime.md` on `tech-debt/plan` first (`git show tech-debt/plan:<path>`), and don't do their items.
- **Check:** the moved fns' tests, the callers' namespaces' tests, kondo with the new rule red on a scratch require and green on the tree, the reflection check if you touched a type-hinted dir, and the related UI test namespaces for the three views (the `targeted-ui-testing` skill).

## 10. Lanes

| Lane | Branch | Worktree | Owns | Meets |
|---|---|---|---|---|
| A | `survey-fixes/arrow-keys` | `../laser-idn-worktrees/survey-fixes-arrow-keys` | `spatial_canvas.clj`, its test, kondo's `:linters` | C in `.clj-kondo/config.edn` |
| B | `survey-fixes/show-readers` | `../laser-idn-worktrees/survey-fixes-show-readers` | the BPM and loop sites above, `state/extractors.clj` or the reader's home, their tests | C in `vibes/engine.clj`, `subs.clj` and `timeline/model.clj`: B edits bodies, C edits requires |
| C | `survey-fixes/handler-edges` | `../laser-idn-worktrees/survey-fixes-handler-edges` | the moved fns, their callers' requires and calls, `handlers/chain.clj`, kondo's dependency config | as above |

Each lane writes its as-built note to `plans/2026-12-07-survey-fixes/asbuilt-<lane>.md` on its branch.

## As built

(Filled in by the integrator.)
