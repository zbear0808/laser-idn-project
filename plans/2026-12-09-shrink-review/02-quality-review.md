# Shrink review, lens 02: quality-review (checks 1–8) over all of `src/`

**Status:** Review (2026-12-09)   **Read at:** `e842569c` (worktree `laser-idn-worktrees/shrink-review`, branch `shrink-review/review`)
**Lens:** `.agents/skills/quality-review/SKILL.md` checks 1–8, applied to the whole of `src/` rather than a diff. Check 9 (slop) is the deslop lens's.
Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `.clj-kondo/`.

## 1. Summary

Checks 2 to 8 over all of `src/` turn up little **new** saving. The consolidation review two days ago (`plans/2026-12-07-consolidation-review/`) and the tech-debt plans already list most of the copies, pass-throughs and `or` defaults, and § 6 gives the status of each one I hit again. The new findings verified by reading add up to about **~105 src / ~45 test lines** (counted by eye from the cited ranges). The largest: the Edit menu's three copy, paste and clear handlers (~30), the interactive canvas's `:on-scroll` and `:on-exit` options, which no src code passes (~18 src / ~45 test), and the chain editors' name header and single-selection reader (~25). Four findings matter more than their line counts. A projector's name is read four ways, and two of them disagree. `subs.clj` and `views/components/driver_fields.clj` load the IDN and LSPS device namespaces through `output.driver`, which kondo can't see because it checks only direct requires. The show clock and the frame service carry feature logic for the cue editors, audition, recording and replay. More than 100 private vars are reached from tests through `#'`. Check 1 (§ 2, F0) names a seam for each of the four files over 1,000 lines and the six between 700 and 1,000. Splitting them saves nothing by itself, but two of them (`recording.clj`'s spans, `model.clj`'s take ops) are the step that 04 #2's double-fold merge needs first.

## 2. Findings

Severity is the brief's High / Med / Low. **Saves** is net of any helper added.

### F0 · Check 1: the files over 1,000 and 700–1,000 lines, and their seams · 0 lines by itself · Med · *Ran* (`wc -l`, grep of top-level defs and their callers)

| File | Lines | Seam (a sub-domain with its own callers) | Cycle? | Status elsewhere |
|---|---|---|---|---|
| `subs.clj` | 2,763 | **Vibes** `:1959-2547` (~590: `vibe-*`, `lint-*`, pick/picker, faders, audience); **Shows library and DJ** `:2549-2763` (~215: `show-*`, `djlink-*`, `now-playing`); **Routing and zones** `:1138-1666` (~530: target groups, maps, pads, patterns, refs); **Projectors, drivers, add-ons** `:886-1131` (~245); **Rekordbox import** `:733-850` (~120) | Yes, for vibes ↔ routing: `map-warnings` (`:2218`, routing) reads `vibe-audience-groups`, and the vibe subs read `zones-in-use` and `cue-cell-chain`. Put the shared base (cells, chains, names) in `subs.clj` and have each domain file require it. Views change `subs/x` to `vibe-subs/x` | tech-debt 11.1 says Future; its "3,245 lines" is stale (now 2,763) |
| `timeline/recording.clj` | 1,769 | **Overlay spans** `sp-*` … `pass-spans` `:1288-1620` (~333), whose only callers are `views/…/timeline/recording.clj` and `recording_spans_test.clj`, a test file that already exists; **Capture** (the always-on retroactive buffer: `capture-entries`…`capture` `:199-365`, `open-pass-quiet`…`capture-clock` `:942-1011`, `capture-refusal`…`capture-plan` `:1621-1769`, ~390), with its own callers (`show_time` `capture-step`, `events/core` `capture-clock`, `handlers/recording` `capture-plan`) | No. The spans share `carry-of` and `cause-beat` with `pass-takes` (`:1039`, `:1054`), so those two become public in `recording` | The spans split comes before 04 #2 (the double fold), so the merge is a diff between two files |
| `timeline/model.clj` | 1,437 | **Normalisation** (`auto-initialize-tracks`…`normalize-timeline-cues` `:303-613`, ~310, run on Open and after every edit); **Take ops** (`lane-copy`…`take-op` `:910-1117`, ~210) next to `timeline/takes.clj` (248). `apply-op*` `:1197` stays as the dispatcher | No, if normalisation gets its own ns: take ops → normalize; model → takes → normalize | tech-debt § 6 parks `model.clj` because "it belongs to performance-recording". That plan is now **Future**, so the reason is stale (§ 6) |
| `events/core.clj` | 1,128 | The effect fns `:211-704` | n/a | tech-debt/04, open |
| `views/…/timeline_editor.clj` | 878 | **Canvas drawing** `draw-*` `:64-363` (~300) → `timeline/draw.clj`; **Toolbar** `:376-650` (~275, `toolbar` alone is 126 lines) → `timeline/toolbar.clj`, beside the `header.clj`, `inspector.clj` and `recording.clj` already in that folder | No | Decision 12.4 (split only where it changes re-rendering). The toolbar is its own component already, so moving it is a pure move |
| `routing/rig.clj` | 822 | — | — | 03 F19, open |
| `views/components/list.clj` | 773 | — | — | 01 F1 and F9, open |
| `animation/show_time.clj` | 771 | The clock runtime `:594-715` | — | tech-debt/05, open |
| `events/handlers/timeline.clj` | 764 | **The normalising middleware and chase reconcile** (`restores-history?`…`wrap-normalize-timelines` `:516-695`, ~180), a pipeline stage with one caller (`events/core.clj:782`) | No | new |
| `views/tabs/projectors.clj` | 732 | **Calibration and the projector-effects sidebar** `:359-553` (~195) | No | new |

### F1 · Check 5: Edit > Copy / Paste / Clear Cell decide and act three times · ~30 src (tests unchanged; 06-tests-a's table of them, −25 test, pairs with it) · Med · *Read*

- `events/handlers/menu.clj:358-412`: each of the three handlers (1) reads `[:ui :active-tab]`, (2) picks that tab's selected cell with a `case`, (3) `case`s again on the tab to build `{:event/type :grid/…-cell | :effects/…-cell :col :row :state [:time]}` and calls `grid/handle` or `effects-handlers/handle`, and (4) logs "No cell selected". So there are 6 `case`s, 3 log pairs and 3 `{:state state}` fallbacks.
- The copies differ on purpose in one place: Copy's grid cell falls back to the first playing grid cue (`:362-363`, pinned by `menu_handlers_test`'s "fallback"). Paste and Clear don't fall back. A table should keep that as a column rather than hide it.
- **Fix:** one table, `{:copy {:grid :grid/copy-cell :effects :effects/copy-cell} …}`; one classifier `(edit-target state op)` → `[tab col row]` or nil (it holds the fallback rule); one apply step. The classifier's input → output table becomes the test. About 55 lines become about 25.

### F2 · Check 7: `interactive-canvas`'s `:on-scroll` and `:on-exit` have no src consumer · ~18 src / ~45 test · Med · *Read*, *Ran* (`git grep`)

- `views/components/visual_editors/canvas_interaction.clj:269-270` (doc), `:283` (destructure), `:412-424` (handler, including the `ArityException` second call); `:233`, `:392` for `:on-exit`.
- None of the 9 `ci/interactive-canvas` call sites passes either key. The timeline's `:on-scroll` (`timeline_editor.clj:757`, `:771`) sits on the header and the lanes pane, not on the canvas. Commit `f8000c1a` says so ("Latent, since no canvas passes :on-scroll today"), and `test/…/ui_test/canvas_interaction_test.clj` (80 lines) exists only to pin the option.
- **Fix:** delete both options and the scroll handler. Keep one small test that a wheel over the canvas reaches its parent, because the timeline's lanes pane relies on that. This **supersedes** tech-debt/12's item that fixes the `ArityException` second call (`12-view-components.md:83`, `:133`, `:245`): there's nothing left to fix once the option is gone.

### F3 · Check 2: readers that bypass their owner, two of which disagree · ~10 src · Med (the disagreements show wrong text) · *Read*

| Read | Owner | Bypasses | Disagree? |
|---|---|---|---|
| A projector's name | `rig/projector-name` (`routing/rig.clj:112`): a blank or missing name gives the id | `subs.clj:676` `(or (get-in names [id :name]) (name id))`; `views/tabs/projectors.clj:474-476` (an inline copy); `:581` `(str "CONFIGURE: " (:name projector))`; `events/safety_guard.clj:33` (a copy; **safety-stage file, report only**) | **Yes.** `:676` shows a blank name as `": <error>"`, and `:581` shows a missing one as `"CONFIGURE: "`; the rig shows the id in both cases |
| A chain item is on | `chains/item-enabled?` (`animation/chains.clj:25`) | `views/components/list.clj:373`, `:445`, `:523`; `views/…/timeline/device_chain.clj:43`; `services/frame_service.clj:228`; `routing/targets.clj:488` `(not (false? …))` | No. All of them treat a missing value as on |
| The recording session | `recording/session` (`timeline/recording.clj:100`) | `events/handlers/menu.clj:107`, `events/handlers/timing.clj:89`, `vibes/engine.clj:261` | No |
| The tempo, or the default | `(or (cue-timing/tempo x) cue-timing/default-bpm)` | `state/extractors.clj:87`, `state/persistent.clj:318`, `timeline/shows.clj:314` | No (3 copies; one `cue-timing/tempo-or-default` covers them) |
| Gamepad on | `state/domains.clj:548` makes it `true` | `app.clj:250` re-defaults it to `true` with `get-in … true` (check 3); `subs.clj:1800` reads it bare | No, while the domain default holds |

**Fix:** call the owner at each site. `frame_service.clj:228` is on the 60 Hz path: `item-enabled?` is the same keyword lookup, but by the brief's rule that still **needs evidence**.

### F4 · Check 2: the dialogs' name header and "the one selected item" are copied · ~25 src · Low · *Read*

- The inline name editor in the header, whose start and cancel events write `:editing-name?` into the dialog's data, is written three times: `views/dialogs/cue_chain_editor.clj:233-245`, `effect_chain_editor.clj:83-95`, `timeline_cue_editor.clj:82-93`. Each also reads `(:editing-name? dialog-data false)`. A `common/dialog-name-edit {:dialog-id :value :placeholder :on-commit}` keeps the event maps (no closures).
- "The selected item's path when exactly one is selected" is written at `cue_chain_editor.clj:205-208`, `effect_chain_editor.clj:67-70` and `views/tabs/projectors.clj:565`. One helper beside `chains/find-path-by-id` covers all three.
- This doesn't overlap 01 F15, which covers the rename fields in `header.clj` and `list.clj`.

### F5 · Check 8: subs and views load device code through `output.driver` · 0 lines · Med · *Read*

- `subs.clj:46` and `views/components/driver_fields.clj` require `laser-show.output.driver`, which requires `idn.driver` and `output.lsps` (`output/driver.clj:20`, `:24`; it registers them at `:449`, `:451`). Both are in kondo's `device-io` group (`.clj-kondo/config.edn:156`). Kondo checks only direct requires, so the `ui-layer` rule passes. The input side has the guard this side lacks: `ui-input-reads` (`config.edn:150`) for `input.learn_attempt` and `input.status`.
- **Fix (plan item, `output/` plus app wiring):** move the two built-in `register!` calls to the code that starts outputs (`app.clj` or `backend/output_runtime.clj`), and `DEFAULT_TARGET_MTU` (`driver.clj:195`) to `idn.output-config`. Then add `output/driver.clj` to the `ui-input-reads` pattern. Risk: a test that reads descriptors without starting the app needs the built-ins registered.

### F6 · Check 6: feature logic in the show clock and the frame service · 0 lines · Low · **needs evidence** (60 Hz) · *Read*

- `services/show_clock.clj:109-115` `edited-cells` reads two editor dialogs' `[:ui :dialogs …]` on every tick. `render` (`:126-133`) then adds a `cond->` arm for each feature: the open editor's `:item-points?`, `shows/audition-at`, and the open recording pass.
- `services/frame_service.clj:347-404` `cue-render` holds about 50 lines of replay logic (dark windows, own pulses, look and automation curves, `dimmer`, `show-input-values` `:331-345`, `wrap-into-loop` `:182`) that belong to `timeline/replay.clj`. The frame service could get one `replay/cue-overrides` map back from it.
- **Fix:** each feature hands the shared path one value per run (`{cell extra-ctx}`), built in its own namespace. Do it only with the scorecard: the per-run `assoc`s are allocations.

### F7 · Check 5 (small): the menu's document gate, and three "after-state" middlewares · ~14 src · Low · *Read*

- `menu.clj:127-128`, `:137-138`, `:164-165` repeat `(recording-waits? state) (wait-for-recording state) (guard-needed? state event) (ask-first state event)`; `:214` and `:305` are variants. Fix: `(or (document-gate state event) …)`, ~6 lines.
- `events/handlers/output_sync.clj:25-34` and `rig_autosave.clj:47-61` share the shape "run the handler; if it returned `:state`, compare it with the old state, then add to the effects". So do `wrap-dirty` and the safety guard's `wrap-safety-versions`; the safety one stays as it is. One `h/after-state` combinator saves ~8 lines. Low, because each wrapper is small already.

### F8 · Check 3: `:or` defaults on the IDN per-frame calls · ~10 src · Low · **needs evidence** · *Read*

- `idn/fragmentation.clj:52`, `:80`, `:98`, `:152`, `:208`, `:246`; `idn/stream.clj:326`, `:369`. `output-config/default-config` is given at five sites, and `frame->fragmented-packets` (`:225`, kwargs at `:244`) and `needs-fragmentation?` (`:70`) take `& {:keys …}` kwargs, which build a map on every frame. The only src caller, `idn/driver.clj:107-108`, always passes the config. Fold this into what is left of tech-debt/07 P1. No byte may change: `reference_test` and the oracles pin the output.

### F9 · Check 8: tests reach about 105 private vars through `#'` · 0 lines · Low (and owner for the first row) · *Ran* (grep of `#'alias/name` in `test/` against `defn-`/`^:private` in `src/`)

- 337 `#'` uses in `test/`. The most reached private vars: `backend/multi_engine.clj` `projector-frame` ×83 and `create-projector-frame-provider` ×6 (**safety stage**: whether `projector-frame` becomes public is the owner's call); `views/…/modulator_param_control.clj` `choice-value` ×8; `views/…/timeline/inspector.clj` `timeline-section` ×5; `idn/driver.clj` `target-address!` ×5; `backend/output_runtime.clj` `publish-status!` ×5; `state/persistent.clj` `publish-project!` ×4; `events/core.clj` `state-first` ×4 and `make-chooser` ×3.
- A var reached from five or more tests is an interface in practice: make it public, or test through its caller. This doesn't shrink anything. tech-debt/09 P2 (T7) covers only the 11 vars used with `with-redefs` in UI tests.

## 3. Proposed work

### Quick wins (S, one commit each, focused tests only)

1. **F2:** delete `:on-scroll` and `:on-exit` from `interactive-canvas`; reduce `canvas_interaction_test.clj` to the bubbling check. Files: `canvas_interaction.clj`, its test. Close tech-debt/12's `ArityException` item as superseded. Risk: low. Run `-n laser-show.ui-test.canvas-interaction-test` and the timeline-editor UI namespace.
2. **F3:** route the four name reads through `rig/projector-name`, each `:enabled?` read through `chains/item-enabled?` (except `frame_service.clj:228`, which waits for evidence), each session read through `recording/session`, and the tempo default through one `cue-timing` fn. Add a test each for the blank-name text in the connection status and the CONFIGURE header. Risk: low.
3. **F1:** the Edit menu table plus classifier, with the classifier's table as its test (merge with 06-tests-a's `menu_handlers_test` table). Risk: low.
4. **F4:** `common/dialog-name-edit` and the single-selection helper. Risk: low. Run the chain-editor UI namespaces.

### Medium refactors (M)

5. **F0, the `recording.clj` spans split** → `timeline/recording_spans.clj` (a pure move; `carry-of` and `cause-beat` go public), then 04 #2's double fold on top of it.
6. **F0, the `model.clj` split** → `timeline/normalize.clj` and the take ops into `takes.clj`. First, edit tech-debt § 6 to say the parking reason is gone.
7. **F5:** the built-in drivers registered at output start, and the kondo pattern widened. Needs a check that `subs_test` and the driver tests still see the descriptors.
8. **F7:** the document gate, and `h/after-state` for the two non-safety middlewares.

### Larger efforts (L, needs evidence)

9. **F6:** features hand the show clock and the frame service one value per run. Needs the scorecard and a contact sheet before and after.
10. **F8:** the IDN `:or` and kwargs, inside tech-debt/07 P1's rest.
11. **F0, the `subs.clj` split** by domain (tech-debt 11.1 Future): vibes first, since it is the largest and has the fewest in-edges.

## 4. Order and dependencies

- F2 goes before tech-debt/12 P4, which would otherwise fix code that is about to be deleted.
- F3's `frame_service.clj:228` and all of F6 wait for whichever lens collects 60 Hz evidence. B4 parks `frame_service.clj` behind frame-copying phase 5 and performance-recording: check that both are done before touching it.
- F0's `recording.clj` split comes before 04 #2. The `model.clj` split is free of performance-recording now that the plan is Future, but it overlaps the consolidation phase 2 lane for timeline (04 #11 and #12 edit `takes`/`model` readers): whichever lands second rebases.
- F1 pairs with 06-tests-a's `menu_handlers_test` table. F4 lands after tech-debt/12 P3 (rename on blur), since both edit `inline_edit` callers.
- F5 touches `output/driver.clj`, which the consolidation's 05 F13 also edits (literal copies in the driver maps). Do them in one lane.
- Nothing here touches the safety stage. F3's `safety_guard.clj:33` and F9's `projector-frame` are reported to the owner, with no move proposed.

## 5. Rejected candidates (checked, not shrinkable)

- **Subscriptions that wrap a private one** (`vibe-cell-blocked` → `cell-blocked`, `cell-vibes` → `indexed-cell-vibes`, `vibe-pick-fx-label`, `held-cue-count`, `cue-cell-active?`, `djlink-driving`; `subs.clj:323-378`, `:2208-2305`, `:2630-2640`). They are cache firewalls (a `sub-val` of a fn, or a second `sub-ctx` that keeps the same value while the input changes), and their docstrings say so. Inlining them makes invalidation coarser.
- **The input router's global-handler registry** has one registrant in src (`events/handlers/input_mapper.clj:92`). It is a dependency inversion: `input/` can't require `events.handlers.*`. Keep it.
- **The confirm-dialog literals** at `zone_maps.clj:186`, `zone_groups.clj:216`, `shows.clj:363` and `rig.clj:216`: each has its own title, message, label and event, so a constructor saves about 1 line per site. The projector-remove and rig-forget pair is 02 F8.
- **The four `find-closest-*` canvas helpers** already share `ci/nearest-within`.
- **`[:vibe-runtime :current]` read raw in `recording.clj:159`, `:192`, `:505`** rather than through `library/current-id`: the raw value is the vibe that played, and `vibes/engine.clj:230-235` `ensure-current` writes it on every press.
- **`[:vibe-runtime :blackout?]` at 11 sites:** they agree (runtime state, always boolean), and a helper saves nothing.
- **The `:min`/`:max` defaults** at `events/handlers/modulator.clj:55` (0..1) and `views/…/modulator_param_control.clj:238` (−10..10) are different things: a config's range and the slider's bounds.
- **`output/api.clj`'s seven pass-throughs:** that file is the add-on API (tier 2), a façade on purpose.
- **The one-handler handler namespaces** (`registries.clj`, `dev.clj`, `files.clj`, `connection.clj`): each is a routed domain in `events/handlers.clj`, and merging them saves about 5 lines each.
- **`defstate`'s `register-domain!`:** a macro's registry (see the don't-flag list).
- **Check 4 (hand-made finite checks):** what is left is 08 F9's list plus safety-stage copies. `timeline/model.clj`'s `finite-point?`, `finite-span` and `finite-numbers?` already read through `cue-timing/finite`.

## 6. Prior findings I hit again (status at `e842569c`)

| Id | Status | Evidence |
|---|---|---|
| consolidation 02 F8 (the laser remove and forget confirm) | still open | `events/handlers/projector.clj:422-443` and `rig.clj:237-258` are still identical but for the text |
| 02 F2 (`effect_params.clj` under `chain/params`) | still open | `events/handlers/effect_params.clj` is 152 lines |
| 02 F5 / 08 F2 (one-line extractor subs) | still open | `subs.clj:60-128` (`bpm`, `playing?`, `grid-size` …) |
| 03 F12 (`modulator_defs.clj`) | still open | the file is 35 lines |
| 03 F19 (`rig.clj`'s two concepts) | still open | 822 lines |
| 04 #1 (the router's API) | partly fixed | `input/router.clj` is 79 lines; the log, enable and `list-handlers` went (`as-built-del-input.md:10`). It keeps `unregister-handler!`, which has a src caller (`input_mapper.clj:98`) |
| 04 #2 (recording's double fold) | still open | `pass-takes` `recording.clj:1063` and `sp-*` `:1288-1490`; F0's split goes first |
| 04 #14 (`triggers/janitor.clj`) | still open | 6 lines, one caller |
| 05 F3 (`:effects-time-us 0`) | still open | `services/show_clock.clj:105-106` |
| 05 F9 (try / `ok!` / `report!` ×11) | still open | `ok!` calls: `show_clock.clj` 6, `multi_engine.clj` 4, `frame_service.clj` 3, `animation/effects.clj` 3 |
| 08 F9 (the finite and clamp copies) | still open | `animation/fit_guard.clj:29`, `vibes/rotation.clj:28-30`; safety-stage copies at `animation/safety.clj:41` and `idn/frame_rules.clj:13`, report only |
| 06-tests-a (`menu_handlers_test` copy table, −25) | still open | pairs with F1 |
| tech-debt/02 P3 (debug effects out of handlers) | still open | `menu.clj:442-457` calls `dev-config/set-idn-stream-logging!` and `ze/enable-routing-debug!` in a handler |
| tech-debt/04 (effects out of `events/core.clj`) | still open | 1,128 lines; effect fns `:211-704` |
| tech-debt/05 (show-time runtime) | still open | `!runtime` at `animation/show_time.clj:81-100` |
| tech-debt/11.1 (the `subs.clj` split) | Future, **stale number** | the overview says 3,245 lines; it is 2,763 |
| tech-debt/12, the `ArityException` second call | still open, **superseded by F2** | `canvas_interaction.clj:419` |
| tech-debt § 6 ("`model.clj` belongs to performance-recording") | **stale** | `plans/2026-12-02-performance-recording/00-overview.md:3` says Future |

## Verification

- **F2: confirmed** (verify-a), saving is ~27 src (the scroll branch of `extract-event-info` dies too). Keep the key and wheel-bubbling checks of `canvas_interaction_test`.
- **F3: confirmed, reachable** (verify-b): clearing a projector's Name sends `{:name ""}` and the handler keeps it.
