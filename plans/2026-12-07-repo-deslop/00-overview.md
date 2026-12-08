# Repo deslop: the deslop skill's pass over the whole tree

**Status:** In progress (all phases built and merged into `repo-deslop/integration`; the gate is running)   **Last verified against:** c3a1394f (origin/master 39169412)
**Depends on:** none (alias-drift/sweep, D1, landed on master at `70bfeb4e`)   **Supersedes:** survey-followups Q2 (if D1 ★)   **Related findings:** this folder's 01–06 (the survey); tech-debt/01 D3, 02 P1, 03 P3, 05 P1, 06 P3, 07, 09 (items they own stay there, § 9)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `.clj-kondo/`.

## Start here

- **What this is.** The `deslop` skill (`.agents/skills/deslop/SKILL.md`) cleans one branch's diff. This plan runs its Remove list over the whole tree, keeping its Keep list. Comments are already done: `laser-show.comments-test` enforces them on master.
- **How it was surveyed.** On 2026-12-07, six read-only reviewers each took one area (brief: `brief-survey.md`; reports: `01-views.md` … `06-tests.md`). They classified every `or` default as slop or keep, and every other category by sampling. I re-read the five bugs a user can reach (§ 1.1) and the safety items against the code.
- **Size.** About **700 slop sites** in 175k lines: views 225, animation and routing 181, events/state/input 115, timeline/vibes 103, output 48, tests 34. Most are `or` defaults whose value already has a home: a domain default, a constructor, or the registry's merge. **13 bugs**, 5 of which a user can reach. **9 safety-stage items**, 7 of which the plan puts to you.
- **The shape.** Phase 1 has one owner. It fixes the bugs, each with a failing test first, and gives every default and shared helper the tree needs its one home. Phase 2 has six lanes, one per area. Each deletes its area's copies of those defaults and the rest of its area's slop, and touches only its own files. Phase 3 is the safety commit, if D8 says yes.
- **Timing.** `scripts/lanes` shows no unmerged branch but this one (2026-12-07). That is the window `alias-drift` and survey-followups Q2 were waiting for (D1).
- **Answered 2026-12-07: all ★** (§ 11). Reassessed the same day after pulling master: origin/master hadn't moved from `39169412`, the commit the survey read, so every citation holds.
- **Order, as reassessed.** alias-drift's sweep script is idempotent: a branch that merges master after the sweep runs it again. So phase 1 runs **alongside** the alias sweep instead of after it: `alias-drift/sweep` lands first, then `repo-deslop/homes` merges master, reruns `scripts/alias_sweep.clj`, lints, and lands. The six phase-2 lanes fork from master only after both have landed, so they start on swept, homed code.
- **alias-drift landed** on master at `70bfeb4e` (82 rows; CI green on the branch, run 47989883174). Its plan is deleted.
- **Phases 2 and 3 started alongside phase 1** (the owner, 2026-12-07). `repo-deslop/integration` is phase 1 up to `3519e9bf`, merged with master after the alias sweep and the flaky-test tag (`ba5cd4a0`), with the alias script rerun. The seven lanes (six areas, plus safety) fork from it. Phase 1's last three homes (service-id, `u/error-text`, `takes/clip-offset`) merge in later. The lanes leave those sites alone.
- **Phase 1 done** (§ 12), merged into `repo-deslop/integration` at `c232379a`. Its service-id row wasn't built: a nil `:service-id` marks a hand-added projector for the scan (`routing/rig.clj:793`), so storing 0 would change which projector a scan adopts. Instead, the integrator decided that the five `(or service-id 0)` readers call `rig/output-number` (`routing/rig.clj:146`), with nothing stored differently. That goes to lanes output and events in round 2, with the leftovers § 12 lists.
- **All lanes are merged** into `repo-deslop/integration` (round 2 included), and the integrator's review and fixes are in (§ 13). **Next is** the gate: CI on the branch, the local sweeps, then the land.

## 1. Current behaviour (file:line)

### 1.1 Bugs a user can reach (Read, each re-checked)

| # | What the user sees | Where |
|---|---|---|
| K1 | A new keyframe animation shows Normalize unticked, but it normalizes, so the first click changes nothing | constructor `events/handlers/keyframe.clj:121-129` sets no `:normalize?`; panel `views/components/visual_editors/keyframe_modulator_panel.clj:446` reads false; engine `animation/keyframes.clj:78`, `animation/modulator_evaluators.clj:277`, `:446` read true |
| K2 | A keyframe config without `:period` or `:edge-behavior` (from a file) shows "4 beats, Clamp" but plays at 1 beat and wraps | panel `keyframe_modulator_panel.clj:441`, `:445`; engine `keyframes.clj:48` (`:or {period 1.0}`), `:117-119` |
| G1 | A saved `:preview` without `:grid-layout` opens 1×1, though the default is 2×2 | `state/domains.clj:300` `[2 2]`; `subs.clj:868` `[1 1]`; `:config` opens with a shallow merge, `state/persistent.clj:238` |
| A1 | A show with `:show/anchor-ms ##NaN` in its file: the Sync panel shows 0 ms, but the show never lights when following CDJs, and Nudge can't repair it | `subs.clj:2854` reads it with `cue-timing/finite`; `timeline/playback.clj:194`, `timeline/model.clj:1217`, `rekordbox/timecode.clj:73` with `(double (or … 0.0))` |
| F1 | A show with `:timeline/tc-fps` 0, NaN or text throws when the Shows table, the inspector or the timecode notices render | `timeline/timecode.clj:92` `(or (:timeline/tc-fps cue) 30)`; nothing on open checks it; `rekordbox/apply.clj:193` checks it against `tc/frame-rates` |

### 1.2 Bugs no user reaches today, and copies that disagree

| # | What | Where | Goes to |
|---|---|---|---|
| B1 | An IDN projector with no `:output-config` sends 16-bit colour; one whose `:output-config` lacks `:color-bit-depth` sends 8. New projectors are written 8/16 | `output/driver.clj:197-200`; `idn/output_config.clj:22-25` (`default-config` 16/16); `events/handlers/projector.clj:89-90` | phase 1, D2 |
| K3 | Two keyframe driver defaults: `:time` and `:point-index` | `modulator_evaluators.clj:277`, `:446` vs `keyframes.clj:102`, `modulation.clj:161` | phase 1 with K1 |
| M1 | MIDI CC: the registry says 1, the evaluator 0, for a saved `:cc nil` | `animation/modulators.clj:117`; `modulator_evaluators.clj:156` | lane anim |
| T1 | A clip with no `:timeline/duration` is read four ways (zero length, 4 beats, forever, an NPE in `cut-out`) | `04-timeline-vibes.md` § 2 B3; `model/normalize-timeline-cue` (`timeline/model.clj:540`) makes it unreachable today | lane timeline |
| N1 | An unnamed cell in a recorded clip is "Cue 1.1" or "Cell 1.1"; the grid calls it A1 | `timeline/recording.clj:152`, `timeline/replay.clj:450`; `common/util.clj:232` `cell-label` | lane timeline, D4 |
| V1 | A vibe role without `:beats` gets 1.0, but `new-vibe` gives ACCENT 2.0 | `vibes/engine.clj:250`; `vibes/library.clj:250-251` | phase 1, D5 |
| E1 | A thrown error's text: 5 copies use `.getName`, `events/core.clj:644` uses `.getSimpleName` | `03-events-state-input.md` § 2 B2 | phase 1 |
| P1 | The param slider lets a stored NaN through; the modulator param reads it with `finite` | `views/components/parameter_controls.clj:119-122`, `custom_param_renderers.clj:56-57`; `modulator_param_control.clj:391-393` | lane views |
| C1 | `comments-test` checks only top-level forms, so a `(comment …)` nested in a fn passes | `test/laser_show/test_support/source_comments.clj:287-288`; two such blocks at `idn/hello.clj:750-756` | phase 1 |

## 2. Root cause

A default written where a value is read rather than where it is made. Each reader picks its own fallback, and the fallbacks drift (K1–K3, G1, B1, V1, M1). The same goes for reading a number from a file: one reader uses `cue-timing/finite` and its copies use `or` (A1, F1, P1). AGENTS.md's "Defaults, not `or`" rule and the deslop skill now forbid both, but only for new diffs. The code written before them was never swept.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `cue-timing/finite`, `finite-in` (`animation/cue_timing.clj:40`, `:50`) | every hand-written finite check and file-number reader |
| `modulation/evaluate-modulator`'s registry merge (`animation/modulation.clj:204-205`), `compile-per-point-modulator` (`:263-264`) | the one home of a modulator's param defaults; made nil-skipping like `zone-remap/with-defaults` (`routing/zone_remap.clj:291-294`) |
| `state/domains.clj` defstates | the home of app-state defaults; the readers in subs and handlers drop their copies |
| `ex/active-cues` (`state/extractors.clj:104`), `ex/bpm` (`:83-90`) | replace four `(or (get-in state [:playback :active-cues]) {})` and the walks' bpm reads |
| `shows/title` (`timeline/shows.clj:305`) | the "Untitled" copies |
| `u/cell-label` (`common/util.clj:232`) | N1 |
| `rig/enabled?` (`routing/rig.clj:40-43`), `rig/output-number` (`:146`) | the copies in `backend/output_runtime.clj:66` and `events/handlers/projector.clj:230`, `:465` |
| `timeline` handlers' `default-view`, `default-prefs` (`events/handlers/timeline.clj:41-52`) | moved down to a pure `timeline/` ns so domains, the handler and the editor share one copy |
| `output/jar_builder.clj:28-33` `temp-dir!`, `delete-tree!` (test) | moved into NEW `test-support.files` |
| `clj -M:kondo … :unused-binding` (deslop skill, Remove 5) | each lane's dead bindings (D1) |

## 4. Changes per namespace

### Phase 1, `repo-deslop/homes` (one owner, sequential commits)

The bugs first, each a failing test and then the fix:
- `laser-show.animation.keyframes` (existing): **NEW** `default-config`, a def holding `:driver :period :time-unit :loop-mode :edge-behavior :normalize? :interpolation` (values: D3). The handler (`events/handlers/keyframe.clj:121`) builds from it. `state/migration.clj` fills it on open, next to `retired-keys` (`:250`). Every reader's `:or`, `get` and `or` default goes: `keyframes.clj:48`, `:58`, `:78`, `:102`, `:117`, `:232`, `modulation.clj:161`, `modulator_evaluators.clj:277`, `:290`, `:446`, `:485`, and the panel's (`keyframe_modulator_panel.clj:124`, `:147`, `:220`, `:236`, `:256`, `:276`, `:435-446`).
- `laser-show.subs` (`:868`): `preview-grid-layout` reads without a default (G1). `events/handlers/ui.clj:112`'s `"2x2"` goes with it.
- `laser-show.timeline.shows` (existing): **NEW** `anchor-ms [show]` = `(or (cue-timing/finite (:show/anchor-ms show)) 0.0)`, used at all four A1 sites and `subs.clj:2854`.
- `laser-show.timeline.timecode` (existing): **NEW** `default-fps` (30). `cue-fps` (`:92`) returns a member of `frame-rates` or `default-fps`, used by `rekordbox/apply.clj:193`, `timeline/layout.clj:279`, `rekordbox/timecode.clj:123`, `state/domains.clj:220` and `events/handlers/rekordbox_import.clj:171` (F1).
- `laser-show.output.driver` (`:197-200`): one bit-depth default per field (D2). `idn/output_config.clj`'s unused 0-arity of `make-config` (`:43-44`) goes, and its docstring (`:41-42`) states no defaults it doesn't have.
- `laser-show.vibes.library` `new-vibe` is the role defaults' home. `state/migration.clj` fills a missing `:mode`/`:beats` on open (D5). `vibes/engine.clj:250`, `:275`, `:321` read bare.
- `test/laser_show/test_support/source_comments.clj` (`:287-288`): walks nested forms (C1). The two blocks in `idn/hello.clj:750-756` go in the same commit.

Then the homes, one commit per row. Each adds a default or shared helper and changes its cross-area callers, so the lanes after it only delete:

| NEW or moved | Home | Replaces |
|---|---|---|
| `IDN_PORT` (7255), with its spec citation | `laser-show.idn.stream` (views and routing may require it; `idn.driver` and `idn.hello` are device-io) | 12 literals (`05-output.md` § 3.4); `idn.driver/DEFAULT_PORT` and `hello/IDN_HELLO_PORT` refer to it (tech-debt/07 § 4 is told) |
| service-id default 0 | `make-projector-config`'s `:or` (`events/handlers/projector.clj:64`) | `output/driver.clj:192`, `idn/driver.clj:48`, `:67`, `routing/rig.clj:145-146` |
| `default-view`, `default-prefs` | NEW `laser-show.timeline.editor-defaults` (pure: `domains.clj` can't require a handler) | `domains.clj:233-238`, `events/handlers/timeline.clj:41-52`, `timeline_editor.clj:891-899` |
| `:active-effect-tab :shape` | `domains.clj:188-191`, beside `:active-preset-tab` | gives the cue-chain editor's tab a default for the bank-tab copies to fall back on |
| `resync-rate` default (4.0) | `animation/cue_timing.clj`, next to `default-bpm` (`:35`) | `cue_timing.clj:122`, `:127`, `:200`, `state/extractors.clj:113`, `domains.clj:85` |
| `identity-points` | `animation/effects/curves.clj` | `calibration.clj:48-50`, `:72`, `:76`, `:80`, `curves.clj:144`, `events/handlers/effect_params.clj:27`, `:50`, `:77` |
| `map-or-default` | `routing/zone_maps.clj` | `routing/rig.clj:452-453`, `zone_maps.clj:108`, `:229`, `vibes/library.clj:494-495`, `subs.clj:1298-1299` |
| `store-key` | `input/store.clj` | `events/handlers/input_mapper.clj:42-44`, `modulator_evaluators.clj:157`, `:166` |
| `window-beats` public | `timeline/playback.clj:56` | `services/frame_service.clj:188-190` |
| `effect-error-key` public | `animation/effects.clj:225-226` | `backend/multi_engine.clj:81` |
| `idn-host?` | `routing/rig.clj` | `backend/output_runtime.clj:67-68`, `multi_engine.clj:233`, `events/handlers/projector.clj:65-66` |
| `error-text` | `common/util.clj` | the six sites of E1 (one name: the simple class name) |
| `clip-offset` | `timeline/takes.clj` (the one ns model, replay and layout can all require) | the six `(double (or (:timeline/offset x) 0.0))` copies |

### Phase 2, six lanes (parallel, each in its own worktree)

Each lane works through its report's § 5 batches, minus what phase 1 did. One commit per batch, at most ~25 files, `refactor(<area>): deslop <batch>`, with its focused tests. Every lane also turns on `:unused-binding` for its own files (D1) and fixes what it reports.

| Lane | Report | What it does |
|---|---|---|
| views | `01-views.md` § 5, batches 2, 4, 5, 7, 8, 9 (1 and 3 are phase 1 and lane timeline; 6 is tech-debt/01 D3) | bank tabs, visual editors' dead options, param controls (P1), show titles and fps, subs' `get-in` copies of domain defaults and its 10 dead subs, the optional-label helper, docstrings |
| anim | `02-animation-routing.md` § 5, batches 2–5 (1 is phase 1) | the registry-merge `or`s (3A) and M1, the clock and context `or`s (3B: about 28 tests move to `mod/make-context`), routing no-ops, dead code, docstrings and `Parameters:` blocks that only list names |
| events | `03-events-state-input.md` § 5, batches 1–5, 7 (6 is phase 1) | history defaults, projector defaults, handler copies of domain defaults, finite reads (each with a NaN case), dead code (D6), docstrings |
| timeline | `04-timeline-vibes.md` § 5, batches 1, 3, 4, 5 (2 is phase 1; 6 is survey-followups item 1), and the `views/components/visual_editors/timeline*` files' slop | clip timing read bare (T1), dead `(or coll {})`, recording's small copies, N1, vibes, triggers, djlink, rekordbox |
| output | `05-output.md` § 5, batches 2–5 (1 is phase 1), and its docstrings | driver and config `or`s, the frame-duration helper, `duration?`, the guarded effect chain, the add-ons dir, the pass-throughs. LIFECYCLE: open and send |
| tests | `06-tests.md` § 5, B1–B3 | NEW `ui_test/show_lock.clj`, `test_support/files.clj`, `test_support/alloc.clj`; `fixtures/with-input-mapper`, `ui/fire-mouse-at!`, `ui/click-slider-track!`; the three sleeps; the dead helpers |

### Phase 3, `repo-deslop/safety` (the integrator, only if D8 says yes)

One commit, `Safety-reviewed:` trailer: `animation/safety.clj:118`, `:200` (the `normalize` default, twice) and `:86` (`identity?` against `(:limit default-safety)`); `events/safety_guard.clj:163` `coordinate-value?` through `cue-timing/finite`; `backend/multi_engine.clj:71` through `cue-timing/finite`, `:142` without its unreachable 0.1, `:67` reading the domain default; `test/laser_show/ui_test/safety_editor_test.clj:39-48` onto `ui/fire-mouse-at!`.

## 5. State placement

No key moves between document, UI state and runtime atoms. What changes is where a key's default is written:

| Key / path | Lives in | Default written by (after) | Undo/dirty? |
|---|---|---|---|
| a keyframe modulator's config | document (in an effect's params) | `keyframes/default-config`, via the handler and the open fill | as today |
| `[:config :preview :grid-layout]` | settings (saved) | `domains.clj:300` only | no |
| `:show/anchor-ms`, `:timeline/tc-fps` | document | readers `shows/anchor-ms`, `tc/cue-fps` (file values: read, never rewritten) | as today |
| `[:ui :timeline-editor …]`, the timeline prefs | UI state | `timeline.editor-defaults` | no |
| `[:ui :dialogs :cue-chain-editor :active-effect-tab]` (beside `:active-preset-tab`, `domains.clj:188-191`) | UI state | `domains.clj` | no |
| a vibe role's `:mode`, `:beats` | document | `library/new-vibe`, and the open fill | as today |
| a projector's `:service-id`, `:port` | rig file | `make-projector-config` | as today |

## 6. Events and effects

No event or effect is added or changed. `:preview/set-grid-layout` (`events/handlers/ui.clj:161`, handled at `:110-112`) stops defaulting its `:fx/event`: an `:on-value-changed` always carries one.

## 7. Data examples and invariants

Keyframe config, as stored by a new animation and read by the engine and the panel (D3 ★):

| Stored | Panel shows | Plays (before) | Plays (after) |
|---|---|---|---|
| handler-made, no `:normalize?` | unticked | normalized | ticked, normalized |
| from a file, no `:period` | 4 beats | 1 beat | 4 beats (filled on open) |
| from a file, `:driver :time`, no `:edge-behavior` | Clamp | wrap | Clamp |

`tc/cue-fps`:

| `:timeline/tc-fps` | before | after |
|---|---|---|
| 25 | 25 | 25 |
| absent | 30 | 30 |
| 0, `##NaN` | ArithmeticException on render | 30 |
| `"25"` | ClassCastException | 30 |
| 29.97 | 29.97 | 29.97 |

`shows/anchor-ms`: 120 → 120.0; absent → 0.0; `##NaN` → 0.0; `"x"` → 0.0.

IDN bit depth (D2 ★ 8):

| Projector | colour before | colour after |
|---|---|---|
| no `:output-config` | 16 | 8 |
| `:output-config {}` | 8 | 8 |
| `{:color-bit-depth 16}` | 16 | 16 |

**Invariants.** No behaviour changes outside § 7's tables and the answered D items. No test assertion is deleted or loosened. A test that only tested deleted dead code goes with it (D6). Type hints, coercions, per-tick catches, `finite` reads and the per-point checks stay (the skill's Keep list). The reflection baseline doesn't rise. `colour-literals-test`'s count doesn't rise.

## 8. Tests (named test vars + fixtures)

Phase 1, failing first (all NEW):
- `laser-show.animation.keyframes-test/new-config-normalizes-as-shown-test`, `missing-keys-play-as-the-panel-shows-test`
- `laser-show.subs-test/preview-grid-layout-without-key-is-domain-default-test`
- `laser-show.timeline.shows-test/anchor-ms-bad-value-test` (the § 7 rows); `laser-show.timeline.playback-test/djlink-beat-with-nan-anchor-test`
- `laser-show.timeline.timecode-test/cue-fps-bad-value-test` (the § 7 rows); add `:timeline/tc-fps` to `laser-show.services.open-sweep-test`'s fixture (`test/laser_show/services/open_sweep_test.clj:83`)
- `laser-show.output.driver-test/idn-bit-depth-default-test` (the § 7 rows); `laser-show.backend.engine-wire-test` stays green
- `laser-show.vibes.engine-test/role-without-beats-test`
- `laser-show.comments-test` fails on a nested `(comment …)` (a fixture string in `source-comments`' own test), then passes once hello.clj's go
- Each home row: the focused tests of the namespaces it touches, named in that area's report § 5

Phase 2: each lane's report § 5 names its namespaces, run with `-n`; UI namespaces in the headless runner (`targeted-ui-testing`). Lanes run no full suite, sweep or timing test.

The integrator, once on the merged tree: CI on the branch (unit, UI, dev mode); frame contact sheets before and after for `animation/`, `routing/` and `services/frame_service.clj`; `OUTPUT_WALK_SEEDS=200 … -n laser-show.backend.output-runtime-walk-test` (lane output touches open and send); a 200-seed hand sweep of the takes, recording, transport and trigger walks and the vibes engine fuzz; `clj -M:<platform>:reflection`.

## 9. Out of scope / alternatives considered

**Owned elsewhere** (the reports leave these out; each plan finds its sites by content):
- tech-debt/01 D3: the zone-group and track fallback colours.
- tech-debt/02 P1: the handlers' clock fallbacks.
- tech-debt/03 P3: the input router's test-only API.
- tech-debt/05 P1: `show_time`'s runtime move. Lane anim tells that plan which `or`s it removed.
- tech-debt/06 P3: `create-engines`, the streaming loop's nesting.
- tech-debt/07: hello's registry and `-main`.
- tech-debt/09: 129 test sleeps and its copied helpers.
- survey-followups items 1–4: the file splits, `boundary`, the loop rule, chain paths.
- alias-drift: the aliases.

**Not deslop, so listed for later:**
- O1: the IDN and LSPS encoders round differently (`05-output.md` § 6). The IDN bytes are pinned: an `Oracle-change:` question.
- 7j: two different "plain data" gates on add-on output (`05-output.md` § 3.7).
- The timeline folder row's three fallback colours (`01-views.md` § 2).
- The IDN encoder's `:or` kwargs, which ~100 test calls lean on.
- `animation/safety.clj`'s `finite-number?` and `idn/frame_rules.clj`'s `good-value?` stay: they run once per point.
- `test_pattern/clamp-brightness`'s NaN: `multi_engine.clj:71` guards it.

**Alternatives.** I considered one lane per category (all `or`s, then all dead code) across the tree. It was rejected because every lane would touch every file. Per-area lanes own disjoint files, and phase 1 takes the cross-area seams. **Refactor in place** (rule 12): no module is replaced.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| homes | `repo-deslop/homes` | `state/domains.clj`, `state/migration.clj`, the NEW defs and helpers of § 4, and their cross-area call sites | § 8 phase 1 | runs alongside alias-drift/sweep; merges master after the sweep lands and reruns its script; lands on master before any lane starts |
| views | `repo-deslop/views` | `views/` except `visual_editors/timeline*`, `css/`, `subs.clj` | `01-views.md` § 5 | homes and alias-drift/sweep, both on master |
| anim | `repo-deslop/anim` | `animation/` (not `safety.clj`, not `test_pattern.clj`'s brightness), `routing/` | `02-…` § 5 | homes and alias-drift/sweep, both on master |
| events | `repo-deslop/events` | `events/` (not `safety_guard.clj`), `state/` but domains and migration, `input/`, `common/`, `profiling/`, `app.clj`, `dev/` | `03-…` § 5 | homes and alias-drift/sweep, both on master |
| timeline | `repo-deslop/timeline` | `timeline/`, `vibes/`, `triggers/`, `djlink/`, `rekordbox/`, `views/components/visual_editors/timeline*` | `04-…` § 5 | homes and alias-drift/sweep, both on master |
| output | `repo-deslop/output` | `backend/` (not the safety fns), `output/`, `idn/` (not `frame_rules.clj`), `services/` | `05-…` § 5 | homes and alias-drift/sweep, both on master |
| tests | `repo-deslop/tests` | `test/laser_show/ui_test/{testfx,fixtures,show_lock}.clj`, `test_support/`, and the callers in `06-…` § 5 (not `safety_editor_test.clj`) | `06-…` § 5 | homes and alias-drift/sweep, both on master |
| safety | `repo-deslop/safety` | § 4 phase 3's lines | the safety tests of those files | all lanes (D8) |

Each lane edits the tests of its own namespaces. Lane tests edits only the helper callers it lists. A lane that needs a change in another lane's file writes it in its report, and the integrator makes it. The integrator merges the six lanes in any order, then lands everything once (`integrate` skill).

## 11. Questions for the owner

**Tier 2** (saved files: the open fills; wire: D2): "Must files made before this change still work?" You've answered No for saved shows and settings (2026-11-25, 12-03, 12-04), so the open fills only cover a missing key. No add-on or bridge changes: the LSPS and add-on API stay as they are.

- **D1 · Order with the other sweeps.** alias-drift is Ready and waits for an empty `scripts/lanes`, which it is now. survey-followups Q2 (turn on kondo's unused-binding) also waits for that.
  - ★ alias-drift's sweep lands first (one commit, ns forms only). Q2 is taken here: each lane fixes its own files' unused bindings, and the last merge turns the linter on at warning. *Cost:* phase 1 waits for one sweep.
  - Or deslop first, alias-drift after: the alias sweep then rebases over ~400 changed files.
  - Blocks phase 1.
- **D2 · An IDN projector with no saved bit depths.** One with no `:output-config` sends 16-bit colour today; every projector the app creates sends 8.
  - ★ 8-bit colour, 16-bit XY for all of them, as new projectors already have. *Cost:* a hand-written rig entry's DAC gets 8-bit colour instead of 16.
  - Or 16/16 for a missing key, and new projectors too: more colour precision, but double the colour bytes per point.
  - Blocks phase 1's B1 commit.
- **D3 · A keyframe animation's defaults.** The panel and the engine disagree on Normalize, the period and the edge behaviour.
  - ★ Normalize on, 4 beats, Clamp: Normalize plays as now and now shows ticked, and the rest is what the panel shows and every new animation stores. *Cost:* an animation loaded from a file without a period plays 4× slower than today.
  - Or the engine's values (Normalize on, 1 beat, wrap), and the panel changes to match.
  - Blocks phase 1's K commit.
- **D4 · Recorded clip names.** A recorded clip of an unnamed cell is named "Cue 1.1" or "Cell 1.1".
  - ★ "A1", as the grid names it.
  - Or keep column.row.
  - Blocks one lane-timeline commit.
- **D5 · A vibe role without a beat length in its file.** The engine gives 1 beat; a new vibe's ACCENT has 2.
  - ★ Fill from `new-vibe` on open (HIT 1, ACCENT 2).
  - Or keep 1 for both.
  - Blocks phase 1's V commit.
- **D6 · Code only tests call.** About 25 public fns, such as `state/serialization.clj`'s 7, `colors.clj`'s bit-depth conversions, and the deprecated `state/get-state`. Nothing in the app calls them.
  - ★ Delete each with the tests that only test it. *Cost:* those tests go too; none tests app behaviour.
  - Or keep them as seams.
  - Blocks part of lanes events and anim.
- **D7 · Public fns only their own file uses.** About 180 of them. A private var may not have a docstring.
  - ★ Leave them public. Making them private would delete ~180 docstrings for no change in behaviour.
  - Or make the ones whose docstring only restates the name private.
  - Blocks nothing.
- **D8 · The safety-stage refactors** (§ 4 phase 3). Each one reads the same value the same way, or, for `multi_engine.clj:142`'s unreachable 0.1, only makes the stage tighter. None changes a limit or a test's expected value.
  - ★ Yes, one commit with `Safety-reviewed: deslop; same reads, one unreachable fallback removed`.
  - Or no: they stay, and the lanes don't touch them either way.
  - Blocks phase 3.
- **D9 · Order with the tech-debt plans,** all Proposed and none built.
  - ★ Deslop first, while no branch is open. The items they own stay theirs (§ 9).
  - Or build tech-debt first: deslop then sweeps code those plans may move or delete, which is less work but waits weeks.
  - Blocks phase 1.

Reply all ★, or name the ids you'd change.

**Answered 2026-12-07 by the owner: all ★.**

## 12. As built: phase 1

Branch `repo-deslop/homes`, from `8fdff5ae`. One commit per item, in the plan's order; each bug's red run is in its commit body.

**Bugs (§ 1), a failing test first:**

| Item | Commit | Red, then green |
|---|---|---|
| K1–K3 | `eb92660b` fix(keyframes) | `keyframes-test/new-config-normalizes-as-shown-test` (`:normalize?` nil), `missing-keys-play-as-the-panel-shows-test` (opened `{:driver :time}`, played 60.0 where 4 beats, Clamp gives 80.0); headless `modulator-editor-test/new-keyframes-show-normalize-as-they-play-test` (Normalize unticked on Radial). NEW `migration-test/keyframe-defaults-fill-what-is-missing-test` |
| G1 | `7af7a15f` fix(state) | `subs-test/preview-grid-layout-without-key-is-domain-default-test` ([1 1]) |
| A1 | `812f0b50` fix(timeline), `ab3e7d5e` test(timeline) | `playback-test/djlink-beat-with-nan-anchor-test` (NaN, −Inf, ClassCastException); NEW `model-test/anchor-ms-bad-value-test` |
| F1 | `62875c10` fix(timeline) | `timecode-test/cue-fps-bad-value-test` (0, NaN, "25" kept; formatting threw). `open-sweep-test`'s MTC show saves `:timeline/tc-fps 25` |
| B1 | `bbb5242e` fix(output) | `driver-test/idn-bit-depth-default-test` (no `:output-config` gave 16/16). `engine-wire-test` and `idn.reference-test` green, unchanged |
| V1 | `84916a89` fix(vibes) | `vibes.engine-test/role-without-beats-test` (ACCENT 1.0 beat). NEW `migration-test/vibe-role-defaults-fill-what-is-missing-test` |
| C1 | `1a150faa` test(comments) | `comments-test/nested-comment-blocks-are-found`, then `comment-blocks-only-in-user` named `hello.clj:750`, `:753`, which go |
| E1 | `e0d76215` fix(common) | `util-test/error-text-test` (no such fn) |

**Homes (§ 4 table):** `b3b7fdd4` `IDN_PORT`; `b51031a6` `timeline.editor-defaults`; `27ebad2a` `:active-effect-tab :shape`; `6a150333` `cue-timing/default-resync-rate`; `7c2835ec` `curves/identity-points`; `46397b0e` `zone-maps/map-or-default`; `ff456782` `store/store-key`; `1a5482cd` `playback/window-beats`; `fb6c7ca5` `effects/effect-error-key`; `3519e9bf` `rig/idn-host?`; `e0d76215` `u/error-text` (E1, above); `ce17fd4b` `takes/clip-offset`. The deslop pass over the branch's diff found nothing to change, so it has no commit.

**Deviations, and why:**
- **service-id row: not built.** `routing/rig.clj:793` reads a nil `:service-id` as "added by hand": a scan adopts a hand-added projector at that address only while its service id is nil. Storing 0 from `make-projector-config` would change which projector a scan adopts. That is a behaviour change, so it is a question for the owner (below). Its five readers are untouched.
- **`anchor-ms` is `timeline.model/anchor-ms`, not `shows/anchor-ms`.** `timeline.shows` requires `timeline.model`, and `model/nudge-alignment` reads and writes the anchor, so model can't require shows.
- **F1:** `tc/frame-rate` (a value is one of `frame-rates` or `default-fps`) is the reader, and `cue-fps` calls it, because `rekordbox/apply` and the import handler read a dialog's `:fps`, not a cue's.
- **G1:** the domain value arrives because the settings merge on open (`persistent/replace-at-path`, `:merge-defaults?`) now merges each map inside `[:config]` over its default map. `persistent-test/old-project-without-macro-map-loads-test` pinned the shallow merge (a nil `:macro-map`). It now expects the default's `{}`, and still no Master.
- **K:** a keyframe's missing `:interpolation` already reads as linear (`interp/apply-interpolation`), so `default-config` doesn't hold it, and the three `(or … :linear)` just go. The fill walks the whole of `:chains` on open, so it also reaches the rig's projector effects in state then. A rig file opened by itself isn't filled. Test fixtures that leaned on a missing setting now store it: `effects-pin-test`'s spatial keyframes, as the old spatial defaults (pins unchanged), `persistent-test`'s pinned patterns and `effects-test`'s animated scale. The two tests of `get-edge-behavior`'s driver-based default go with the fn (D3 replaces it).
- **B1:** `default-config` (16/16, the encoder's default, which ~100 encoder test calls and the IDN oracle lean on) is unchanged. `idn-config` takes each missing depth from `standard-config` instead. `projector-config-test`'s `{:host …}` row expects `standard-config` (D2).
- **A1's tests (`ab3e7d5e`):** two tests pinned a text anchor going dark: `show-time-test/a-malformed-follower-stops-only-itself-test` and the transport walk's invariant at its default seed. Now a text anchor chases from the track's start, and the show-time test keeps its coverage of a CDJ follower whose beat throws by making `djlink-beat` throw (`with-bad-anchor-throwing`).
- **`IDN_PORT`:** no spec section is cited. Neither IDN PDF in `docs/` could be searched here (no PDF text tool on this machine).
- **Left to the lanes, by the "nothing more" rule:** `map-or-default` doesn't replace `zone_maps.clj:229`, a nil `:active` id, not a map lookup. `identity-points` copies remain in `custom_param_renderers.clj:369`, `:412-414`, `curve_canvas.clj:141` (lane views) and `DEFAULT_PROJECTOR_EFFECTS` (`projector.clj:50-52`, lane events). The `clip-offset` copy remains in `visual_editors/timeline/draw.clj:66` (lane timeline). The literal swaps (`IDN_PORT`, `default-resync-rate`, `default-fps`) keep their `or`s for the lanes to delete.

**Contact sheets** (`debug-output/`, from `debug-output/sheets.clj`: the starter show with a time-driven translate keyframe at A1 and a radial scale keyframe at B1, both without their settings, as from a file; and A1 with Laser 1's red curve bent):
- K: `kf-time-before.png` against `kf-time-k-after.png`. Before, the circle jumped every beat: a 1-beat period, wrapping from the last keyframe back to the first. After, it travels left to right over 4 beats and holds the ends (Clamp). `kf-radial-*` don't change: normalized before and after.
- `identity-points`: `curves-k-after.png` against `curves-curves-after.png`, byte-identical (Laser 1's calibrated row cyan, red cut to 30 %). `map-or-default` (`*-maps-after.png`) and `window-beats` (`*-window-after.png`): byte-identical to the sheets before them.

**Tests run (focused, all green at the end):** the unit namespaces named in each commit body. Also, after the A1 miss, a sweep of the namespaces that read the changed keys: multi-engine, output-lifecycle, output-runtime-walk (default seed), chain-params, output-sync, shows handlers, encode-as-before, wire-property, cdj-follow, history, rig-file, transport-walk, child-context-retention, published-effects, pulses, triggers, vibes handlers, trigger-walk, zone-patterns, frame-service, show-clock, recording, recording-spans, recording-count-in, recording-walk, history-walk and vibes.refs. Headless UI: modulator-editor, color-picker, preview, projector-drivers, projectors-layout, timeline-editor, cue-chain-list, calibration-editor, shows-cdj-views, shows-tab, perform, streaming-status, app-lifecycle, setup-dialogs, rig-report, step-grid, zone-patterns, timeline-record and zone-groups-tab. kondo (`src test`, warning level): 0 errors, 0 warnings. `clj -M:mac-arm:reflection`: passed, baseline unchanged. Not run (the integrator's): the full unit and UI suites, the 200-seed sweeps, `^:timing` tests.

**Left:** the service-id question; merging master after `alias-drift/sweep` lands, then rerunning `scripts/alias_sweep.clj` (the integrator's, § Start here).

## 13. As built: integration

`repo-deslop/integration` merges phase 1 (`c232379a`), the seven lanes and their round 2 (`as-built-<lane>.md`). The integrator's own commits come after the last lane merge. Seven read-only reviews ran: `01-output-safety` … `06-anim-routing` by area, plus `07-quality` (the quality-review skill) over the whole diff. They are in `test-results/repo-deslop-integration-review/` in the worktree. None found a blocker. Every should-fix is fixed below, and each fix has a test that went red first where the fix changes behaviour.

| Commit | What (review) |
|---|---|
| `ff89b679`, `a148d46d`, `82189720` | `driver/clamp-scan-rate` goes; `:unused-binding` on at warning (D1), `idn.hello` exempt until tech-debt/07; survey-followups Q2 done |
| `d86238ef` | A saved CDJ latency that isn't finite plays as 0 (lane anim's find) |
| `1a4451e0` | An engine for a driver that isn't installed throws "not installed" again (01 N1) |
| `b82200b1` | Test nits (04) |
| `151bcebc` | Fader learn clamps again (02 S1) |
| `854ab5a5`, `ae2dd647`, `5c8c2826` | Keyframe settings are filled on every way in: Open, a rig file, Set up rig's copy, a paste. The fill is `keyframes/filled`, and it also replaces a value no edit makes, as vibe roles do (02 S2, 05 N1, 07 S10) |
| `bdd66b28` | A vibe role's invalid `:mode`/`:beats` opens as `new-vibe`'s (`library/role-option?`); `u/update-same` leaves what isn't a map or vector (02 N2, N3; 03 S1) |
| `53478d07` | Timecode ops with no number are refused; `tc/frame-rate?`; header `:scroll-y` bare (03 N1, N2, N5; 02 N1) |
| `8c81a316`, `02f21e26` | The scale and corner-pin editors read bad values as defaults; one `shape/corner-pin-identity` (05 S1, 07 S1) |
| `6937201f` | `tc-start` lives in `timeline.timecode` (as-built-timeline's request) |
| `a49d7972` | The fast-path test fails if the single pass falls back; `modulator-choices` is tested for hiding internal types (06 S1, N1) |
| `f4165269` … `373abf95` | 07's copies: one fps check (S2), the undo description (S3), one IDN port name and service-id reader (S4, S5), the show title (S6), item offset and end (S7), `u/cell-name` (S8), the editor view (S9), `instance-key` (N2) |

**Not taken, and why:**
- 03 N3 is wrong: `triggers/bindings.clj` calls `matcher/matches?`.
- 07 S4: `idn-config` and the projectors view keep their port `or`, because they read projectors that came from a file, which may have no port. Discovery's default and the extra port names go.
- 07 N1 (`keyframe-defaults` is a one-line wrapper) stays, so every migration step in `apply-loaded-project` is named alike.
- 07 N3 (`int-text` into `text.clj`), N4 (the two context constructors' `:or`, on the per-frame path) and N5 (three nil `tc-start` → 0.0 readers) are small and left.
- 07 N6 is in the safety stage, and the review proposed no change.
- 06 N2: the anim lane's question (did D6 cover the deleted nil-safety tests of `0636ba80`?). Those tests checked defaults that only hand-built test maps reached, and D6 plus the no-users ruling cover them. They stay deleted.
- An open-sweep row for a bad latency was tried and dropped. The chase catches the throw per show, so it stayed green on the old code; `playback-test/latency-test` is the test that goes red.

**Checks on the merged tree:**
- kondo `src test`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, baseline unchanged.
- `OUTPUT_WALK_SEEDS=200` output-runtime walk: 200 seeds, 0 failures, at `6937201f`. Nothing in `backend/` changed after that but the port constant's name.
- **Frames:** the anim lane's `sheets.clj` dumped every frame of seven fixtures at `6937201f` and again at `373abf95`. Each was byte-identical to its `before/`, taken at the lanes' base `fdf46b50`. The safety lane's sheet was byte-identical to its `before.png` both times.
- Focused unit and headless UI namespaces are named in each commit.
