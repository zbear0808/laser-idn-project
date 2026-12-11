# Visual editors at the pulse rate

**Status:** Review (Phase A landed in master 2ac2f5d8; Phase B built on `timeline-ui/editor-fps` after it, 081102bc..509926e1, with three reviews' fixes after; waiting for the integrator)   **Last verified against:** origin/master 2ac2f5d8, the branch at its last commit
**Depends on:** timeline-ui/compact-editors (Phase B only), timeline-ui/toolbar (Phase B only)   **Supersedes:** none   **Related findings:** [editor-fps-findings.md](editor-fps-findings.md) causes 1–5

## Start here

The owner approved every fix in the findings (2026-12-09). In the findings' probe, an editor drag ran at a median 75 ms per frame (about 13 fps) in dev mode and 18–31 ms without it. Every app-state write re-advances the whole UI on the FX thread (cause 2), cljfx.dev's checks make each pass 4.5× dearer (cause 1), and four editors have no local preview (cause 3).

- **Phase A** (this branch; touches no file of the compact lane): dev validation opt-in, the beat and frame stats out of app state, a cheaper subscription cache. Its as-built notes are in §11.
- **Phase B** (starts after the compact lane is merged into `timeline-ui/integration`, on a branch from there): the canvas's pulse pump (one dispatch per pulse), local previews, no second draw, live values for drags, and the playhead drawn at the pulse.
- Phases A and B are built (§11). Phase A is in master (2ac2f5d8). Phase B is on `timeline-ui/editor-fps`, from 2ac2f5d8, with the three Phase B reviews' fixes; next is the integrator's gate, then the clean measurement on the owner's GPU box (§8). Read the findings first, then §1.

Tier: Phase A is tier 1 per step (no saved file, wire format, driver or safety path). Phase B's B4 (live values) is tier 2 under rule 5, because a drag's value reaches the laser before the event pipeline sees it, and the show lock must still refuse what it refuses. Its contract is §7.4. It changes no saved file, add-on or bridge, so the tier-2 opening question doesn't apply.

## 1. Current behaviour (file:line at origin/master ff6ac6d7, without this branch, unless a branch is named)

**Renderer middleware.** `app/get-renderer-middleware` (`src/laser_show/app.clj:61-82`) puts `laser-show.dev-renderer/middleware` (`dev/laser_show/dev_renderer.clj:22-43`) under the renderer whenever `dev-config/dev-mode?` (`src/laser_show/dev_config.clj:25-32`) is true, which the `:dev` alias's `-Dlaser-show.dev=true` (`deps.edn:78`) makes it. That wraps every lifecycle in cljfx.dev's `wrap-lifecycle`. On each create and advance, it runs `ensure-valid-desc` (an `s/explain-data`) and a `swap!`/`update-in` on the F12 inspector's own atom, which has its own renderer mounted (cljfx.dev 1.10.6.42, `cljfx/dev/validation.clj:391-433`). CI's dev-mode steps run `-M:dev:linux:…` (`.github/workflows/build-and-test.yml:214-224`). `laser-show.renderer-wiring-test` and `laser-show.ui-test.menu-bar-test/renderer-inspector-is-dev-only-test` (test/laser_show/ui_test/menu_bar_test.clj:208-236) branch on `dev-config/dev-mode?`.

**The show clock's status.** `tick!` (`src/laser_show/services/show_clock.clj:228-284`) publishes the snapshot (:264-280) and then runs `status-step` (:162-185). That builds `{:beat-index (int (mod global-beats 4)) :frame-stats … :mtc … :cue-warnings … :automation …}` and sends `:show-clock/status` while app state differs, at most every `report-interval-ms` (`animation/show_time.clj:118-121`). The handler (`events/handlers/timing.clj:214-218`) writes each key at its `show-time/status-paths` path (`animation/show_time.clj:103-111`): `[:timing :beat-index]` (default `state/domains.clj:37-38`) and `[:backend :streaming :frame-stats]` (default `state/domains.clj:525`). Readers:
- `subs/beat-index` (`subs.clj:66-71`, from `ex/beat-index`, `state/extractors.clj:89-93`) is read by `toolbar/beat-indicator` (`views/toolbar.clj:166-191`) and `perform/tempo` (`views/tabs/perform.clj:60-81`).
- `subs/frame-stats` (`subs.clj:852-858`) is read by `status-bar/frame-stats-status` (`views/status_bar.clj:108-158`, dev mode only, `:238`) and `preview/preview-grid-header` (`views/components/preview.clj:478-510`, dev mode only).
- Ran (findings §2): idle playback writes app state 29 times in 5 s, 28 of them for these two keys, each a whole-UI pass of about 12.7 ms.

**Subscription cache.** `state/cache-factory` (`state/core.clj:54-67`) is core.cache's LRU at 4096 entries, which `init-state!` (:187-200) gives `fx/create-context`. cljfx's `sub-ctx` calls `hit` or `miss` on it for every subscription and fn component in a pass (cljfx 1.10.6 `context.clj:91-127`). A write leaves nearly every entry dirty, so a pass is about one `miss` per entry. The LRU's `miss` keeps a priority map besides the base map. Ran (findings §2): 22.3 % of a dev-off pass is in the LRU's `miss`, 6.8 % in `hit`, and priority-map `assoc` is 26 % inclusive. `laser-show.ui-test.cache-working-set-test` (test/laser_show/ui_test/cache_working_set_test.clj) keeps the working set under half the capacity.

**Canvas drags** (Phase B). `interactive-canvas` (`views/components/visual_editors/canvas_interaction.clj:200-468`, unchanged on both lanes):
- **Each mouse drag** calls `on-drag`, then `dispatch-result!` (:352, which calls `events/dispatch!`), then `render!` from `(or (:preview-value new-drag) value)` (:353).
- **`:draw`** is a fresh fn on every advance (:312-314), so cljfx redraws after each pass.
- **Press** begins an undo transaction (`gesture/capture!`, `views/components/gesture.clj:59`, plus `:history/begin-transaction` at :333). Release commits it (:357-367). Esc aborts it (:394-411). Blur, window blur, detach and dispose commit what was sent (`press-ended!` :156-166, `gesture.clj:52-56,95-103`).
- **No preview.** Rotate, scale, curve and keyframe timeline return no `:preview-value` (`rotate_canvas.clj:185-191`, `scale_canvas.clj:221-230`, `curve_canvas.clj:180-193`, `keyframe_timeline.clj:201-216`).
- **The events a drag sends:**
  - `:chain/update-param` (rotate, hue, hue-shift: `chain/core.clj:52`)
  - `:chain/update-scale-params` (:46)
  - `:chain/update-spatial-params` (:43)
  - `:chain/update-curve-point` (:34)
  - `:keyframe/move` (`events/handlers/keyframe.clj:458`), `:keyframe/update-param` (:465) and `:keyframe/update-spatial-params` (:475)
- **Other users of `interactive-canvas`:** the safety zone editor (`views/components/safety_editor.clj:266`, `:projectors/drag-safety`, which `events/safety_guard.clj` and the show lock's reviewed edits judge), spatial (including `:projector-effects` calibration), hue and hue-shift, and the timeline editor (`timeline_editor.clj:773` at master, with its drag handlers in `timeline/canvas_input.clj`, `on-drag` :82, which previews its drag and dispatches on release only).
- **Addressing by index:** `:keyframe/move` (`events/handlers/keyframe.clj:206-231`) and `:chain/update-curve-point` (`events/handlers/effect_params.clj:35-60`) name the item by its index and re-sort after the move. `keyframe-timeline`'s `on-drag` predicts the new index from its `value` prop; `curve-canvas` keeps the press's index.
- **History's gate:** `wrap-history` (`events/handlers/history.clj:398-426`) skips an event tagged with a press that isn't the open one. Any other undoable edit seals the open press, and so does its deadline, `stale-transaction-ms` after its last undoable change (`state/history.clj:56`, `stale-transaction?` :552, `touch-transaction` :558).
- **Other lanes.** The compact lane passes `:size` down to the hue canvases, `custom_param_renderers.clj`, `effect_param_ui.clj`, `effect_parameter_editor.clj` and `keyframe_modulator_panel.clj`, but not to `canvas_interaction.clj` or the rotate, scale, curve and keyframe-timeline canvases (`git diff --stat master...timeline-ui/compact-editors`). The toolbar lane rewrites `timeline_editor.clj`, where the playhead overlay lives (`redraw-overlay!`, master :353).

**Time-driven widgets** (Phase B). `clock-view/ext-clock-redraw` (`views/components/clock_view.clj:111-131` at master) calls `(redraw! node snapshot user-data)` on a pulse where the tick, its staleness or the user data changed (`start-timer!`, :71-104). It draws the tick's data, not the position at the pulse. The show clock ticks on its own deadline (`show_clock.clj:291-303`). Ran (findings §5): ticks per pulse while idle were `{0 43, 1 220, 2 35, 3 1}`. The users that draw a moving position:
- `redraw-overlay!` and `redraw-readout!` in `timeline_editor.clj` (master :353, :415);
- `redraw-pass!` (`src/laser_show/views/components/visual_editors/timeline/recording.clj:234`, not the pure `src/laser_show/timeline/recording.clj`);
- `step-grid/redraw-playhead!` (`views/components/step_grid.clj:216`).

## 2. Root cause

- **Every app-state write re-advances the whole UI on the FX thread.** cljfx doesn't skip an unchanged subtree. Writes come from data that changes every beat or every 250 ms (the status) and from every mouse event of a drag.
- **Each pass costs more than it needs.** cljfx.dev validates it in dev mode, and the LRU keeps a priority map for every miss.
- **The editors' pixels and the laser both wait for that pass.** Four editors draw only what the last pass gave them, and the laser only changes once the event has run.
- **Time-driven widgets draw the newest tick.** They don't draw the position at the pulse, and the two clocks drift against each other.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `dev-config/dev-mode?` (`dev_config.clj:25-32`) | the new switch is checked only in dev mode |
| `clock-view/ext-clock-redraw`, `set-text!` (`clock_view.clj:36-40,111-131` at master) | the beat squares and frame-stats labels become painters on the snapshot |
| `show-time/publish!`, `latest` (`show_time.clj:682-695`) | the snapshot carries `:beat-index` and `:frame-stats` |
| `status-step` (`show_clock.clj:162-186`) | keeps `:mtc`, `:cue-warnings`, `:automation`; the frame stats' 250 ms cadence stays in it |
| `show-time/status-paths` (`show_time.clj:103-111`), `handle-show-clock-status` (`timing.clj:214-218`) | the status shrinks to three paths; the handler is unchanged |
| clojure.core.cache's `CacheProtocol` (core.cache 1.1.234) | the new cache implements it, so cljfx's wrapper (cljfx `context.clj:35-60`) and the tests that build caches with `cache/miss` keep working |
| `interactive-canvas` (`canvas_interaction.clj:213`), `gesture/capture!`, `finish!` (`gesture.clj:59,80`) | Phase B's pump and live values hang off the press's gesture |
| the event pipeline's pure wrappers (`events/core.clj:778-790`): `show-lock/wrap-show-lock` (`events/show_lock.clj:166`), `chain-helpers/wrap-effect-instance-target` (`events/handlers/chain/helpers.clj:87`), `timeline-handlers/wrap-normalize-timelines` | B4 applies a live edit through these, so the laser sees what the commit will write, and the lock refuses it the same way |
| `input.store` (`input/store.clj:12-40`), the faders' runtime store | the model for B4 (a runtime atom the render reads every tick), not reused: it holds doubles by input key |

## 4. Changes per namespace

### Phase A

**A1. Opt-in validation**
- `laser-show.dev-config` (existing, `dev_config.clj`): **NEW** `validate-renders?`. True when `dev-mode?` and the system property `laser-show.dev.validate` is `"true"`.
- `laser-show.app` (existing, `app.clj:61-82`): `get-renderer-middleware` checks `dev-config/validate-renders?` instead of `dev-mode?`. A dev-mode JVM without the property logs one INFO line naming the property (so an owner who wants F12 knows how), and doesn't load `laser-show.dev-renderer` or cljfx.dev.
- `deps.edn` (existing, `:dev` at :76-106): **NEW** alias `:dev-validate {:jvm-opts ["-Dlaser-show.dev.validate=true"]}`.
- `.github/workflows/build-and-test.yml` (existing, :203-224): the three dev-mode steps run `-M:dev:dev-validate:linux:…`, so CI keeps checking every render against the specs.
- `dev/laser_show/dev_renderer.clj`: docstring only (when it's installed).
- docs: `docs/CLJFX_DEV_TOOLS.md` (:44-46, :150) and `docs/CLJFX_STATE_MANAGEMENT.md:10` say `:dev-validate`.

**A2. The beat and the frame stats out of app state**
- `laser-show.services.show-clock` (existing):
  - `tick!` publishes `:beat-index` (an int, `(mod beats 4)` of the tick's global beats) and `:frame-stats` (the last stats the status step computed, kept in the runtime's `:status`).
  - `status-step` no longer puts `:beat-index` or `:frame-stats` in the status it sends.
  - The ns docstring is updated.
- `laser-show.animation.show-time` (existing, :103-111, :40-46): `status-paths` drops `:beat-index` and `:frame-stats`. The docstrings are updated.
- `laser-show.state.domains` (existing, :37-38, :531): the `:beat-index` field and the `:frame-stats` default go.
- `laser-show.state.extractors` (existing, :89-93): `beat-index` goes.
- `laser-show.subs` (existing, :66-71, :856-862): `beat-index` and `frame-stats` go.
- `laser-show.views.components.clock-view` (existing):
  - **NEW** `beat-in-bar [snapshot]`: the beat in the bar, 0 without a snapshot.
  - **NEW** `redraw-beat-squares! [box snapshot _]`: puts `beat-active` on the child at that index and takes it off the others. Each view wraps its own squares in `ext-clock-redraw` with it.
- `laser-show.views.toolbar` (existing, :166-191): `beat-indicator` reads no subscription; its squares are drawn from the clock.
- `laser-show.views.tabs.perform` (existing, :60-81): `tempo`'s squares likewise. The BPM label stays a subscription.
- `laser-show.views.status-bar` (existing, :104-158): **NEW** `frame-stats-texts [stats]` (pure: `{:base :effects :total :p95 :max :send}`, `:send` nil without a driver's times, the whole map nil without stats). `frame-stats-status` becomes a fixed box of status items, painted from the snapshot every `show-time/frame-stats-interval-ms` (**NEW**, 250 ms, the one constant the clock and both views use); the box and the Send item hide while there's nothing to show.
- `laser-show.views.components.preview` (existing, :478-510): `preview-grid-header`'s dev-mode label is painted from the snapshot every 250 ms; `frame-stats-label` stays.

**A3. The cache**
- `laser-show.state.subscription-cache` (**NEW**): **NEW** `two-generation-cache [base generation-size]` and `factory` (`#(two-generation-cache % 4096)`).
  - Why a namespace: a data structure with its own invariants and tests; `state.core` stays about the context.
  - Behaviour: two maps, young and old. `lookup` tries young, then old. A `hit` on young returns the cache itself; a `hit` on old copies the entry into young. `miss` puts the entry in young; when young holds `generation-size` entries it becomes old, and the old old is dropped. `evict` removes the key from both. `seq` gives young's entries and old's not in young.
- `laser-show.state.core` (existing, :54-67): `cache-factory` is `subscription-cache/factory`, and its docstring states the bound.

### Phase B (after the compact lane is merged)

**B1. The pulse pump.** `canvas-interaction` (existing, :200-468):
- Opt-in: **NEW** `interactive-canvas` option `:pump? true`. The visual editors pass it: spatial, rotate, scale, curve, hue, hue-shift and the keyframe timeline. Without it a canvas dispatches on every mouse event as today. The safety zone editor (`safety_editor.clj:266`) passes nothing and its file isn't edited, so `:projectors/drag-safety` reaches `events/safety_guard.clj` exactly as now. Neither the pump nor the live values touch any safety-stage file or event. The timeline editor passes nothing either; it doesn't dispatch while dragging.
- A press that starts a drag on a pumped canvas keeps an `AnimationTimer` (`::pump` in the canvas properties). It stops on release, abort, blur, detach and dispose.
- `:on-mouse-dragged` keeps the drag result's events in the interaction atom as `:pending`. The newest result's `:dispatch` replaces the last one. A result without `:dispatch` keeps the previous pending, so the last value sent is the last one the drag produced.
- Each pulse sends what is pending:
  - live events (B4) go to the live store;
  - the others are dispatched, in the result's order.
- Release sends the pending events (live ones dispatched now), then the release's own `:stop` events, then the commit, in that order.
- Esc (`:cancel-drag?`) drops the pending events and the live entry, then aborts.
- Blur, window blur, detach and dispose send the pending events (the value the canvas was showing), then commit.
- An arrow key during a drag first sends the pending events, then its own. Arrow edits still dispatch at once: one key press, one event.
- Every ~5 s while the mouse moves, the pump dispatches **NEW** `:history/keep-gesture-open {:history/gesture-id id}`. Its handler is `history/touch-transaction` (`state/history.clj:558`), so a drag held past `stale-transaction-ms` isn't sealed while it moves. It's one small non-document write every 5 s.
- **Items addressed by index:**
  - `:keyframe/move` and `:chain/update-curve-point` carry the item's value as app state holds it, as **NEW** `:keyframe` (the keyframe map) and `:point` (`[x y]`). That is the press-time value until this press has sent a move to the pipeline, and the last dispatched value after.
  - The handlers move the first item equal to it; if none is equal, nothing changes. A coalesced crossing or a repeated event never moves another item.
  - `:keyframe-idx`/`:point-idx` stay for the other callers (keyboard, add, delete).
  - The canvas keeps that value in the interaction atom as **NEW** `:held`.

**B2. Local previews.**
- `rotate-canvas`'s `on-drag` returns `:preview-value` (the new angle);
- `scale-canvas`'s, `{:x :y}` with `uniform?` applied;
- `curve-canvas`'s, the points with the dragged one moved and re-sorted (a corner keeps its x);
- `keyframe-timeline`'s, the keyframes with the dragged one's `:position` changed and re-sorted.

  The values match what each handler stores (§7.2). A preview of a degenerate drag (the mouse at the dial's or the scale's centre) only draws; what is sent is what the handler's finite checks accept (`chain/params.clj:143`, `param-value`, `keyframe.clj:295`).

**B3. No second draw.** `canvas-interaction`'s `draw-interactive-canvas!` skips the draw when its key equals the canvas's `::drawn` property, which every draw sets.
- The key is `[render-value drag-state props]`, where `props` is the `interactive-canvas` props without their fns.
- Every canvas puts what its `render!` closure reads into those props (as data, e.g. scale's `uniform?` and `base-size`, the keyframe timeline's `param-type`, `current-phase`, `selected-idx` and `zone-groups`, the compact lane's `:size`, `width`, `height`). So a change to any of them redraws.
- Canvas colours are `laser-show.css.canvas` vars read at draw time, not props. A dev code reload of them shows at the next prop change, as it does now, so they aren't in the key.

**B4. Live values.**
- `laser-show.events.core` (existing, :778-790): **NEW** public `inner-pipeline`, the composition from `handlers/handle-event` up to `wrap-normalize-timelines`:
  - `wrap-show-lock`
  - `wrap-effect-instance-target`
  - `wrap-step-grid-control-target`
  - `wrap-normalize-timelines`

  `handle-event-pipeline` is `inner-pipeline` wrapped in the rest (capture, history, dirty, safety versions, output sync, autosave, learn, lost-update check, learn id, `with-fx-event`), so the two can't drift.
- `laser-show.events.live-edits` (**NEW**): the drag-time edits the render applies before they're in app state. Why a namespace: it is a runtime store with its own lifecycle, plus the pure fn that applies it; it needs `events.core`'s `inner-pipeline`, which views may not compose themselves.
  - `!edits` (a defonce atom)
  - `put! [source-id events document-id]`
  - `release! [source-id]`
  - `clear!` (called by `app/stop!` and `start-test!`)
  - `live-event? [event]` (pure)
  - `live? [state entry]` (pure)
  - `render-state [state entries now-ms]` (pure)
- `laser-show.services.show-clock` (existing, `tick!` :228):
  - computes `live-state` once per tick as `(live-edits/render-state state entries now-wall-ms)`, memoized in one slot on `[(identical? state) (identical? entries)]`: no recomputation between puts, or while app state doesn't change;
  - with no entry it is `state` itself (no copy).
  - Reads that get `live-state`: `show-time/active-runs` (through `shows/cue-at`, the cue chains each run plays) and `render` (`frame-service/render-context-with-inputs`, the global effect chains, and `edited-cells`).
  - Reads that stay raw, by name: `show-time/step`, `cycle-step`, `zone-maps/effective-map-id`, `routing-step`, `frame-service/zone-ctx`/`zone-patterns/live-style`, `me/engine-inputs` (calibration, safety zones, BLACKOUT), `status-step`, `vibe-step`. `me/engine-inputs` staying raw is what keeps every laser's calibration and safety zone the committed one, beyond `live-event?`'s domain filter.
  - **Replays:** `:replay` indexes are built in `step` from the raw cue (`show_time.clj:405-425`) and keyed by item ids and times. No live event changes an id, a start or a duration (they edit effect params, keyframes and curve points), so a replaying show renders a live edit against the same indexes.
- `canvas-interaction`: see B1 for what the pump puts and when. The store entry goes at `release!`, and B-1's gate means it stops applying the moment the commit lands, whenever `release!` runs.
- Readouts (Q-B4 ★, §12): a readout next to a canvas reads the canvas's preview through a painter, so it moves during a drag. **NEW** `canvas-interaction/live-readout`.

**B5. The playhead at the pulse.**
- `clock-view` (existing):
  - **NEW** option `:every-pulse? true`: the painter is called on every pulse as `(redraw! node snapshot user-data pulse-ns)`.
  - **NEW** `position-at [prev cur k pulse-ns]` (pure): the beats at `pulse-ns` from the two newest snapshots' positions at `k`. `show-time` keeps only the latest snapshot, so the timer keeps the one before it (a volatile in `start-timer!`, replaced when `:tick` changes).
- `show-clock`: the snapshot carries **NEW** `:now-ns`, the time its positions were stepped to.
- Users:
  - `timeline_editor.clj`'s `redraw-overlay!` and `redraw-readout!` (after the toolbar lane);
  - `views/components/visual_editors/timeline/recording.clj` `redraw-pass!`;
  - `step-grid/redraw-playhead!` (`views/components/step_grid.clj:216`).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:timing :beat-index]` | removed | — | was neither |
| `[:backend :streaming :frame-stats]` | removed | — | was neither |
| snapshot `:beat-index`, `:frame-stats` (NEW) | runtime: `show-time/!snapshot` | show-clock thread, `tick!` | no |
| runtime `[:status :frame-stats]` (NEW) | runtime: `show-time/!runtime` | show-clock thread, `stats-step` every `show-time/frame-stats-interval-ms` | no |
| `laser-show.dev.validate` property (NEW) | JVM property | `:dev-validate` alias, CI | no |
| subscription cache | the context's `*cache` atom | cljfx on the FX thread | no |
| canvas `::pump`, `::drawn`, interaction `:pending`, `:held` (NEW, B) | the canvas node (properties, user data) | FX thread | no |
| `live-edits/!edits` (NEW, B4) | runtime atom | FX thread (`put!`, `release!`); read by the show-clock thread each tick | no: the release's event is the edit undo and dirty see |
| snapshot `:now-ns` (NEW, B5) | runtime: `show-time/!snapshot` | show-clock thread | no |
| `[:history :transaction :last-activity]` | app state (history) | `:history/keep-gesture-open` (NEW handler, B1) | no undo step; no dirty |

The views' consuming reads: the toolbar and Perform squares paint `(:beat-index snapshot)`; the status bar and the preview header paint `(:frame-stats snapshot)`. No subscription reads either key after A2.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:show-clock/status` | yes (`timing.clj:300`) | `show_clock.clj:183`, now only for `:mtc`, `:cue-warnings`, `:automation` | yes |
| `:history/begin-transaction`, `:history/commit-transaction`, `:history/abort-transaction` | yes (`history.clj:490-492`) | `canvas_interaction.clj:333-337,156-166` (unchanged order; B1 moves the pending flush before the commit) | yes |
| the drag's edit events (listed in §1) | yes | B1: from the pump at most once per pulse, and at release; B4: live-capable ones only at release | yes |
| `:history/keep-gesture-open` | **NEW** (history handlers, next to `:history/begin-transaction`, `history.clj:490`) | the pump, every ~5 s while the mouse moves | yes: `touch-transaction` only |
| `:keyframe/move`, `:chain/update-curve-point` | yes; **NEW** optional `:keyframe`/`:point` address | `keyframe_timeline.clj` and `curve_canvas.clj` `on-drag` | yes |

No new effect key. B4's store is written by the FX thread's mouse handlers and read by the show clock. Neither path is an event, as with the faders' input store. `render-state` supplies the co-effects the pipeline would: `:state` and `:time` (`now-ms`, the tick's wall clock: handlers read `h/current-time-ms`, and history reads `(:time event)`). A result without `:state` (a target wrapper's `{}`) means no change, `(:state result state)`.

## 7. Data examples and invariants

### 7.1 A2: the snapshot and the painters

| global beats at the tick | snapshot `:beat-index` | squares lit |
|---|---|---|
| 0.0 (first tick) | 0 | `#beat-square-0` |
| 1.2 | 1 | `#beat-square-1` |
| 3.99 | 3 | `#beat-square-3` |
| 4.0 | 0 | `#beat-square-0` |
| no snapshot yet (clock never ran) | — | `#beat-square-0` (as the old default 0) |
| stale snapshot (clock stopped at 2.5) | 2 | `#beat-square-2` (as app state kept the last beat) |

`frame-stats-texts`:
- `{:avg-base-us 10 :avg-effects-us 5 :avg-latency-us 15 :p95-latency-us 20 :max-latency-us 30}` gives `{:base "   10µs" :effects "    5µs" :total "   15µs" :p95 "   20µs" :max "   30µs" :send nil}`.
- The same with `:avg-idn-us 1479 :p95-idn-us 2897 :max-idn-us 6959` gives `:send " 1479µs (p95:  2897µs, max:  6959µs)"`.
- `nil` and `{}` give nil.

Invariants:
- With the MTC stopped and no cue too heavy, idle playback writes app state 0 times a second (it was about 6).
- The beat squares change once per beat (within one pulse of the tick that crosses it).
- No subscription or handler reads `[:timing :beat-index]` or `[:backend :streaming :frame-stats]` (kondo-clean grep in the commit).

### 7.2 B2: previews equal what the handler stores

| canvas | drag at | `:preview-value` | handler result at the same input |
|---|---|---|---|
| rotate, centre 140,140 | (240, 140) | `0.0` | `:angle 0.0` |
| rotate | (140, 40) | `90.0` | `:angle 90.0` |
| scale, uniform? true | handle `:right` to x-scale 1.5 | `{:x 1.5 :y 1.5}` | `:x-scale 1.5 :y-scale 1.5` |
| curve, 3 points, corner 0 dragged | to (0.3, 0.4) | `[[0.0 0.4] p1 p2]` (a corner keeps its x) | the same points |
| keyframe timeline, 3 keyframes at 0.0 0.5 1.0, #1 dragged | position 0.8 | `[0.0 0.8 1.0]` | `:keyframe/move {:keyframe {:position 0.5 …} :new-position 0.8}` gives the same |
| keyframe timeline, keyframes 0.0 0.4 0.6 1.0, #1 dragged past #2 inside one pulse (0.4 → 0.5 → 0.7) | 0.7 | `[0.0 0.6 0.7 1.0]`, #1 is now index 2 | one event `{:keyframe {:position 0.4 …} :new-position 0.7}` gives the same; the keyframe at 0.6 doesn't move |
| the same, then the release's event applied twice (the live gap) | — | — | the second finds no keyframe at 0.4 and changes nothing |
| curve, points (0 0) (0.3 0.3) (0.6 0.6) (1 1), point 1 dragged to x 0.7 in one pulse | (0.7, 0.4) | `[(0 0) (0.6 0.6) (0.7 0.4) (1 1)]` | `{:point [0.3 0.3] :x 0.7 :y 0.4}` gives the same |
| rotate, mouse at the dial's centre | (140, 140) | the last angle (no new value) | nothing sent: `on-drag` returns no `:dispatch`, so pending keeps the last |
| scale, a handle dragged past the centre | x-scale beyond `:min` | clamped as the handler clamps | the same clamp (`chain/params.clj:143`, `param-value`) |

### 7.3 B1: the pump

| mouse events in one pulse | events dispatched at that pulse |
|---|---|
| none | none |
| 3 drags (angles 10, 11, 12) | one `:chain/update-param :value 12.0` (a non-live domain; a live one goes to the store) |
| 2 drags then release (13, 14) | release: `:value 14.0`, then `:stop`'s events, then `:history/commit-transaction` |
| 2 drags then Esc | nothing more; `:history/abort-transaction` |
| 1 drag then window blur | `:value` of that drag, then `:history/commit-transaction` |
| a drag returning no `:dispatch` after one returning `:value 20` | `:value 20` (pending kept) |
| a drag (`:value 30`), then the Right arrow | `:value 30`, then the arrow's event, in that order |
| a keyframe #1 crossing #2 twice in one pulse (0.4 → 0.7 → 0.5) | one `:keyframe/move {:keyframe {:position 0.4 …} :new-position 0.5}`; `:held` becomes the keyframe at 0.5 |
| a spatial polygon drag (4 point events in one result) | the 4 events, in the result's order |
| the mouse moving for 6 s | its value events, plus one `:history/keep-gesture-open` at about 5 s |

Invariants:
- At most one dispatch of a drag's events per canvas per pulse.
- Every event a press sends carries its `:history/gesture-id`.
- The last value the canvas showed is the value committed, except after Esc.
- The pump stops when the press ends, whatever ends it (**NEW** counter `canvas-interaction/running-pumps`, for tests, like `clock-view/running-timers`).
- A canvas without `:pump?` dispatches exactly as before.

### 7.4 B4: live values (the contract)

The store:

```clojure
;; live-edits/!edits, keyed by the press's source id
{[:canvas :canvas-1234]
 {:event {:event/type :chain/update-param :domain :effect-chains :entity-key [0 0]
          :effect-path [0] :effect-instance-id #uuid "…a1" :param-key :angle :value 42.0
          :interaction/type :drag :history/gesture-id #uuid "…g7"}
  :seq 17                                   ; puts in order, across sources
  :document-id #uuid "…d0"}}                ; [:project :document-id] at the put
```

`put!` stores a press's pending events as a vector, since a spatial polygon drag sends four: `{:events [...] :seq 17 :document-id …}`. The example above shows one.

`live-event?`: the event's type is one of the drag edits in §1, and its `:domain` isn't `:projector-effects`. Calibration keeps B1's dispatch: the engines apply it next to the safety stage, and this plan doesn't move that. `:projectors/drag-safety` isn't a live event, and its canvas has no pump (B1).

`live? [state entry]`, the gate:
- the entry's `:document-id` is the state's `[:project :document-id]`;
- its events' `:history/gesture-id` is `(history/gesture-id (:history state))` (`state/history.clj:485`), the open press;
- that transaction isn't `history/stale-transaction?` at the tick's time.

An entry that fails it renders nothing. The canvas's pump sees the same on its next pulse (`live?` on `state/get-raw-state`, a read when its input comes) and ends the press as Esc does, without the abort (the press is already sealed): the preview drops, `release!`, nothing more is sent.

`render-state [state entries now-ms]`: for each entry that is `live?`, in `:seq` order, and each of its events, it takes `(:state (events-core/inner-pipeline (assoc event :state s :time now-ms)) s)`. There's no history, dirty, output sync, autosave or effect. Each event runs in a `try`: a throw logs once per source (WARN, through `output-errors/report! [:live-edit source-id]`), drops that entry from the render, and `release!`s it, so the tick and every other entry go on. The tick renders the result and never writes it back.

| case | what the laser shows | app state, undo, dirty |
|---|---|---|
| drag in progress (angle 10 → 42) | angle 42 at the next tick | unchanged but `:last-activity` every ~5 s; one open transaction from the press |
| release at 42 | 42, also in the ticks between the release's dispatch and its application (the entry is still live, and applying an absolute value twice changes nothing) | one `:chain/update-param 42.0` tagged with the gesture, then the commit: one undo step "Canvas Edit", dirty set; once the commit lands the entry is no longer `live?`, whenever `release!` runs |
| Esc at 42 | the app-state angle at the next tick | abort: no step, not dirty |
| window loses focus at 42 (lost release) | 42 | as release: the value shown is committed |
| two canvases pressed (two sources; one mouse means one at a time, so this is a keyboard or a second window) | the open press's only: the other's gesture isn't the open one | each release commits its own step |
| New or Open mid-drag | the new document's value (the `:document-id` differs; the dialog closing disposes the canvas, which releases the entry) | the drag's release, if it comes, finds no effect instance (`missing-owner?`, `helpers.clj:16`) and writes nothing |
| show lock on, a pattern edit (`show-lock/pattern-edit?`, `show_lock.clj:78`), or the lock switched on mid-drag | the app-state value from the next tick (the lock refuses the live edit as it refuses the event) | the release is refused; the notice shows |
| another undoable edit mid-drag (a mapped MIDI/OSC control, another window, a key) | the app-state value from the next tick: the press is sealed, so the entry isn't `live?`; the pump ends the press | the drag's own events are skipped by `wrap-history` (not the open press); the edit is its own step |
| a drag held still for more than `stale-transaction-ms` | the app-state value once the deadline passes (the pump renews only while the mouse moves) | sealed at its deadline; the release is skipped |
| an edit from the step grid window (`:dialog-id :step-grid-editor`) | rewritten to the pattern's current `:effect-path` by `wrap-step-grid-control-target`, part of `inner-pipeline`, as the commit is | as release |
| the handler throws on a live event | the app-state value from the next tick; other entries and the tick go on | the store drops the entry and `output-errors/report! [:live-edit source-id]` says so (rate-limited there, cleared when the source applies again); the canvas, its entry gone while its press is still open, aborts the press: no step, not dirty |

Invariants:
- The laser never shows a live value that its release event wouldn't write, and never one from a press history has sealed.
- A live edit never changes a projector's calibration or safety zone: `me/engine-inputs` reads raw state, and `:projector-effects` and `:projectors/drag-safety` are never live.
- The store is empty when no press is open (dispose, release, Esc, blur, a sealed press, `app/stop!` and `start-test!` each `release!` or `clear!`).
- `render-state` with no entries returns `state` itself.
- Recording loses nothing: `wrap-capture` logs playback and vibe changes only (`events/handlers/recording.clj:23`, entries from `src/laser_show/timeline/recording.clj:210`), never effect edits.
- Its pin, committed before B4's code: `laser-show.events.live-edits-test/render-state-equals-the-commit-test`, `…/show-lock-refuses-a-live-edit-test`, `…/sealed-press-is-not-live-test` and `…/interrupted-press-is-not-live-test` (§8).

### 7.5 B5: the position at the pulse

`prev` is the snapshot before `cur` that the painter's timer remembers (B5). `position-at`, with prev at now-ns 1000 ms and 2.000 beats, cur at 1016.7 ms and 2.0334 beats (120 BPM):

| pulse-ns | beats |
|---|---|
| 1016.7 ms | 2.0334 (the tick) |
| 1025.0 ms | 2.0500 |
| 1060.0 ms | 2.0668 (capped at one tick, 16.7 ms, past cur: 1033.4 ms) |
| cur ≤ prev (a seek back or a loop) | cur's beats |
| key missing in prev (just started) | cur's beats |
| stale cur | cur's beats |

## 8. Tests (named test vars + fixtures)

### Phase A

- **A1** (`clj -M:mac-arm:dev:test …` and with `:dev-validate`):
  - `laser-show.renderer-wiring-test/validation-is-opt-in-in-dev-test` (**NEW**): dev mode without the property gives no lookup of `laser-show.dev-renderer`, cljfx's own type->lifecycle and one INFO line naming `laser-show.dev.validate`; with it, the dev middleware. Built on the test's own context atom (`built-app`).
  - `laser-show.renderer-wiring-test/create-app-delivers-effective-options-test`, `…/optional-tools-load-only-in-dev-test`, `…/child-context-and-logger-survive-advance-test`: branch on `validate-renders?` instead of `dev-mode?`.
  - `laser-show.ui-test.menu-bar-test/renderer-inspector-is-dev-only-test`: likewise.
- **A2:**
  - `laser-show.services.show-clock-test/snapshot-carries-the-beat-and-the-stats-test` (**NEW**): ticks at 0, 600 and 2100 ms give `:beat-index` 0, 1 and 0; the stats appear in the snapshot after the first status step.
  - `laser-show.services.show-clock-test/app-state-is-quiet-while-a-cue-plays-test`: 2 s of ticks with one cue write app state 0 times.
  - `laser-show.services.show-clock-test/status-is-sent-only-when-it-changes-test`: driven by the MTC text instead of the beat.
  - `laser-show.views.components.clock-view-test/beat-in-bar-test` (**NEW**, pure): the §7.1 table.
  - `laser-show.views.status-bar-test/frame-stats-texts-test` (**NEW**): the §7.1 examples, replacing `send-time-is-every-drivers-test`; `status-text-is-13-px-test` checks the fixed box's sizes.
  - `laser-show.views.components.preview-test/frame-stats-only-in-dev-mode-test`: finds the label inside the painter.
  - `laser-show.ui-test.toolbar-test/beat-indicator-moves-on-each-beat-test`: unchanged, green before and after.
  - The subs tests that used the status as an unrelated write (`laser-show.subs-test`: `status-write`, the vibe-pads and playing-cues cases at :1293, :1528, :1588) use `[:backend :input :mtc]`. `beat-index-sub-test` goes with the sub.
  - `laser-show.events.core-test/lost-update-check-has-no-exemptions-test` drops the two removed paths.
  - `laser-show.events.history-handlers-test/only-owned-undoable-changes-renew-the-deadline-test` and `laser-show.events.step-grid-handlers-test/editor-target-and-gesture-undo-integration-test`: their status fixtures carry `:mtc` only.
  - `laser-show.ui-test.app-lifecycle-test/link-connection-survives-an-event-in-flight-test`: the status it slows carries `:mtc`.
- **A3:**
  - `laser-show.state.subscription-cache-test` (**NEW**, pure):
    - `lookup-finds-both-generations-test`
    - `hit-on-young-is-identity-test`
    - `hit-on-old-promotes-test`
    - `bounded-by-two-generations-test`: 65,536 distinct misses keep at most 8192 entries and at least 4096.
    - `untouched-for-two-generations-is-dropped-test`
    - `evict-removes-from-both-test`
    - `seq-has-each-key-once-test`
    - `a-working-set-under-half-a-generation-survives-rotation-test`: 1500 keys re-missed each "render" with 548 new keys a render, 60 renders, are never recomputed; 5000 keys are (so the test can fail).
  - `laser-show.ui-test.cache-working-set-test/the-grid-and-both-editors-fit-in-half-the-cache-test`: checks `(<= (* 2 n) subscription-cache/generation-size)`, the bound the cache keeps (review A-1). It was red at a 1024 generation (1044 entries, and the view-body checks failed too), and is green at 4096.
  - `laser-show.views.child-context-retention-test`, `laser-show.state.core-test/snapshot-reads-leave-the-subscription-cache-alone-test`, `laser-show.ui-test.cue-chain-list-test`: green unchanged.

### Phase B

- **B1:**
  - `laser-show.ui-test.canvas-interaction-test/drag-sends-at-most-once-per-pulse-test` (**NEW**): 10 drags fired inside one pulse send one event; release then sends the last, the stop, the commit.
  - `…/escape-drops-the-pending-drag-test`, `…/window-blur-commits-the-last-drag-test`, `…/the-pump-stops-with-the-press-test`.
  - `…/a-drag-without-dispatch-keeps-the-pending-test`, `…/an-arrow-key-sends-the-pending-first-test`, `…/a-long-drag-keeps-its-gesture-open-test` (6 s of moves on a stubbed clock: one `:history/keep-gesture-open`, and the press is still open).
  - `…/without-pump-every-drag-dispatches-test` (the default, the safety editor's case).
  - `laser-show.ui-test.safety-editor-test` stays green unchanged.
  - `laser-show.events.keyframe-handlers-test/move-by-value-test` and `laser-show.events.chain-params-handlers-test/curve-point-by-value-test` (**NEW**, pure): the §7.2 crossing and the applied-twice rows.
  - The existing `laser-show.ui-test.canvas-interaction-test` and `keys-test` stay green.
- **B2:**
  - `laser-show.views.components.visual-editors.drag-preview-test/preview-equals-the-handler-test` (**NEW**, pure): the §7.2 table, each canvas's `on-drag` from its desc against the handler's `:state`, degenerate rows included.
  - `laser-show.ui-test.compact-editors-test` stays green.
- **B3:**
  - `laser-show.ui-test.canvas-interaction-test/one-draw-per-change-test` (**NEW**): a drag through the pump draws once per pulse, counted with a `render!` that counts.
  - `…/a-prop-change-redraws-test` (**NEW**, the converse): scale's `uniform?` and the keyframe timeline's `selected-idx` changing with an equal value redraw.
- **B4:**
  - `laser-show.events.live-edits-test`, the pins, written first:
    - `render-state-equals-the-commit-test`: for each live event type, `render-state` equals the pipeline's `:state` minus `:history`, `[:project :dirty?]` and `[:ui]`, including a step grid window event;
    - `show-lock-refuses-a-live-edit-test`;
    - `sealed-press-is-not-live-test`;
    - `interrupted-press-is-not-live-test`.
  - `…/other-document-is-skipped-test`, `…/projector-effects-are-not-live-test`, `…/seq-order-test`, `…/a-throw-drops-only-that-entry-test`, `…/no-entries-is-identity-test`.
  - `laser-show.events.core-test/inner-pipeline-is-the-pipelines-core-test` (**NEW**): `handle-event-pipeline` on an event equals `inner-pipeline` plus the outer wrappers (no second list).
  - `laser-show.services.show-clock-test/the-render-sees-a-live-edit-test` (**NEW**): a put changes the next tick's `:cues` and leaves app state alone, with `me/engine-inputs` from raw state. A replaying show gives the same replay indexes.
  - `laser-show.services.show-clock-test/live-state-is-computed-once-per-change-test` (**NEW**): two ticks with the same state and entries call `render-state` once.
  - `laser-show.ui-test.canvas-interaction-test/live-drag-writes-app-state-once-test` (**NEW**): a 30-event dial drag writes app state only at press (the transaction) and release, gives one undo step, and the store is empty after.
  - `…/release-never-shows-the-old-value-test` (**NEW**): a tick between the release's dispatch and its application renders 42, not the pre-drag value.
  - `…/esc-reverts-the-laser-test`, `…/new-mid-drag-leaves-no-live-edit-test`, `laser-show.ui-test.app-lifecycle-test/stop-clears-live-edits-test`.
- **B5:**
  - `laser-show.views.components.clock-view-test/position-at-test` (**NEW**, pure): the §7.5 table.
  - `laser-show.ui-test.timeline-editor-test` and `laser-show.ui-test.step-grid-test` stay green.

### Clean measurements (alone on the machine; before Phase A, after A, after B)

Run on the owner's box with a real window and the GPU pipeline. A headless rerun of the findings' probe is the fallback, and each figure says which.

- **M1, render pass time:** wrap `cljfx.renderer/perform-render` (count and ns). Measure 60 writes to an unread path, 20 ms apart, on the Grid tab with the effect chain editor open, for dev off, dev on, and dev on with `:dev-validate`. Report median, p90 and max.
- **M2, pulse gaps:** an `AnimationTimer` during a 2 s Rotation-dial drag. Scripted: one `MOUSE_DRAGGED` per pulse, 120 of them. Real: a mouse at its own rate. Measure with the clock playing A1. Report median and the count over 20 ms.
- **M3, app-state writes per second:** idle playback, 5 s, with a watch on the context atom and depth-2 changed paths (a count, so it can run any time).
- **M4, ticks per pulse:** idle playback, 300 pulses (B5 before and after).
- **M5, the cache's share:** clj-async-profiler at a 200 µs interval over 200 unread writes, the share under `perform_render` in `LRUCache`/`priority_map` versus the new cache. Don't use `:threads true`, which crashed JDK 25 in the findings.
- **M6, retained size (review A-3):** after a scripted editing session, the heap used after three GCs, minus the same with the cache cleared (`cljfx.context/clear-cache!`), against the LRU on master. The session as run: both chain editors open, every grid cell renamed three times, four tab switches a round, 200 param edits; about a minute, not the ten minutes first planned. Result above: 4 MB either way. A longer session is still unmeasured.
- **M7, live-state cost (B4):** `render-us` and a timer around `render-state` during a live dial drag with one entry, then four (a corner pin polygon). Report per tick. *Unverified* until then.
- **Probe:** the findings' Method section; its scripts are rebuilt from that description, as `/tmp` may be gone.

#### Results, 2026-12-11: before Phase A (ff6ac6d7), after Phase A (2ac2f5d8), after Phase B (509926e1)

- **Setup:** one headless JVM per tree, run one after another within five minutes (`clj -J-XX:+UseZGC -J-XX:NewRatio=1 -M:mac-arm:dev:test-ui-headless:probe measure.clj`: glass headless, `prism.order=sw`, JDK 25.0.5), on the 8-core Apple-silicon Mac. Dev mode was toggled with the two properties and a fresh `start-test!`. The script is described in the findings' Method plus M4b and M7 here; it isn't in the repo.
- **Light contamination:** another session's test JVMs (the `shrink-review-views` worktree) ran on and off during the runs (load average 2–6; ffmpeg and Dolphin had stopped). An earlier run under ffmpeg and Dolphin load (load average 7–12) gave the same ratios, with larger absolutes. The run on the owner's GPU box is still owed.
- **Dial size:** the Rotation dial is 280 px before Phase A and 116 px after, because the merged compact editors use `:compact` in the effect chain editor. M2's canvas isn't the same size across the columns.

| | before A | after A | after B |
|---|---|---|---|
| M1 render pass, unread write, dev off (median ms, two runs) | 9.0, 7.4 | 6.8, 6.6 | 7.3, 6.2 |
| M1, plain `:dev` | (validates) 39.4, 37.7 | 5.5, 7.1 | 6.4, 6.9 |
| M1, `:dev :dev-validate` | — | 38.3, 38.3 | 37.5, 40.8 |
| M2 dial drag (120 drags, one per pulse, clock playing A1), dev off: pulses over 20 ms of 123 (two runs) | 13, 3 | 15, 1 | 1, 0 |
| M2, its app-state writes and render passes | 137 / 130 | 123 / 120 | 4 / 4 |
| M2, plain `:dev`: pulse gap median, pulses over 20 ms | (validates) 65.5 ms, 123 | 16.0 ms, 0 | 16.0 ms, 2 |
| M3 app-state writes, idle playback | 6.0 a second | 0 | 0 |
| M4 ticks per pulse, idle playback (300 pulses) | {0 27, 1 258, 2 14, 3 1} | {0 22, 1 268, 2 10} | {0 23, 1 266, 2 11} |
| M4b playhead step per pulse, A1 playing: raw tick vs `position-at` | — | — | raw: 18 zero steps, CV 0.29; at the pulse: 1 zero step, CV 0.14 |
| M5 cache share of a render pass (200 unread writes, dev off) | 36.7 % (26.9 % priority map) | 8.1 % | 11.5 % |
| M6 retained by the cache after the scripted session (entries) | 6 MB (4015) | 8 MB (4525) | 10 MB (4801) |
| M7 `render-state` per change, live dial drag (1 event) | — | — | median 109 µs, 112 calls, max 2.3 ms (the first, cold) |
| M7, 4 events a put (a corner pin's polygon) | — | — | median 216 µs, 110 calls, max 0.85 ms |
| M7, a show clip's effect (the show's normalize runs too), 1 event / 4 events | — | — | median 108 µs (p90 253) / 380 µs (p90 1.06 ms), a one-clip show; contaminated (Blender rendering, load average 10–28), and a large show is unmeasured |

What the numbers back:
- **Plain `:dev` (A1):** about 6× cheaper per pass than dev mode was (≈ 6–7 ms against 38–39 ms). A dev-mode drag's frames go from 65 ms apart to 16 ms. Backed.
- **Idle playback (A2):** writes app state 0 times a second, down from 6. Backed.
- **The cache (A3):** its share of a pass drops from 36.7 % to 8–12 %. Dev-off passes are about 20–25 % cheaper, inside run-to-run noise at these sizes. Backed for the share, not for a precise total.
- **Memory (A3):** the cache retains a few MB more than the LRU in this session, 8–10 MB against 6 MB, as it holds more entries (up to 8192). Small, but more than run 1 suggested; `state/core.clj` and `subscription_cache.clj` now say so. A longer session is unmeasured.
- **Drags (B1 + B4):** a 120-event drag writes app state 4 times instead of 123–137 (press, release, commit), and 1 or 0 of its pulses run over 20 ms. The laser follows at the pulse rate through the live store. Backed.
- **Live-state cost (B4, M7):** 0.1–0.2 ms on the show-clock thread per change, at most once a tick (1–1.3 % of a 16.7 ms tick). Backed.
- **The playhead (B5, M4b):** the steps between pulses vary half as much (CV 0.29 → 0.14), and repeats fall from 18 to 1 in 300. Backed.
- **Not changed:** ticks per pulse (M4), which is the clock-to-screen phase; B5 hides it for the playhead only.
- **Headless only:** the pulse-gap figures are headless software rendering. On a GPU pipeline with vsync the gaps are set by the display, so the clean measurement on the owner's box still decides "smooth".

## 9. Out of scope / alternatives considered

- **Plain `:dev` in CI (review A-6):** no dev-mode step without `:dev-validate` is added. The code it would cover (`renderer-wiring-test`'s dev-without-validation branch) is already run in every JVM by `validation-is-opt-in-in-dev-test`, which sets both properties itself, and dev mode's other features don't depend on the middleware. If a plain-`:dev` step is wanted later, it's one line: the dev-mode unit step again without `:dev-validate`, for `laser-show.renderer-wiring-test` only.
- **Stable keyframe and curve-point ids:** saving an `:id` on each keyframe and point would change saved shows (tier 2, a migration). Addressing by the held value (B1) needs no saved change. Rejected for now.
- **A pump for the safety editor:** the narrowing drags it sends could be coalesced without letting light anywhere new, but it would change the event stream into `events/safety_guard.clj`'s checks. Out of scope without the owner's yes; `:pump?` is opt-in so its file isn't touched.
- **The MTC text stays in app state** (`:mtc`, several writes a second while timecode runs). Moving it is the same move as A2, but its readers are the Settings and timeline views. A follow-up item if M3 shows it.
- **Split cljfx.dev's validation from its inspector:** that needs a copy of `cljfx.dev`'s private `wrap-lifecycle`. Rejected; see Q-A1.
- **Keep the LRU, smaller or bigger:** either size keeps the priority map on every miss, the measured cost. Replace, per rule 12: the cache's one seam is `cache-factory` (`state/core.clj:54`), whose callers are `state/core.clj:199` and the tests listed in `grep cache-factory test`. Its tests pass on the old cache first (the working-set test, retention, cue-chain-list).
- **Throttle in the event agent** (drop superseded `:drag` events there): the render pass would still follow the agent's rate, and dropping events in the pipeline hides them from undo grouping. Rejected.
- **The live value in `input.store`:** the store holds doubles by input key, and the render derives faders from it through `faders/tick-inputs`. A live edit is an event applied to the document, not a control value. Rejected.
- **The live value applied in the views only:** the laser wouldn't follow the drag. Rejected; the owner asked for the laser at the pulse rate.
- Refactor, not replace, for everything else: `canvas-interaction`, `clock-view` and `show-clock` keep their seams and tests.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| A | `timeline-ui/editor-fps` | `app.clj` middleware, `dev_config.clj`, `dev/laser_show/dev_renderer.clj`, `deps.edn` `:dev-validate`, the CI dev-mode steps, `show_clock.clj` status and snapshot, `show_time.clj` `status-paths`, `state/domains.clj` and `state/extractors.clj` (the two keys), `subs.clj` (two subs), `clock_view.clj`, `toolbar.clj`, `perform.clj`, `status_bar.clj`, `preview.clj`, `state/core.clj` cache, **NEW** `state/subscription_cache.clj`, their tests, the two docs | §8 Phase A | — |
| B | `timeline-ui/editor-fps` again, from master 2ac2f5d8 (compact, toolbar and Phase A in it) | `canvas_interaction.clj`, the seven pumped canvases (`spatial_canvas.clj`, `rotate_canvas.clj`, `scale_canvas.clj`, `curve_canvas.clj`, `hue_canvas.clj`, `hue_shift_canvas.clj`, `keyframe_timeline.clj`: `:pump? true`, previews, held values), `events/core.clj` (`inner-pipeline`), **NEW** `events/live_edits.clj`, `events/handlers/history.clj` (`:history/keep-gesture-open`), `events/handlers/keyframe.clj` and `events/handlers/effect_params.clj` (address by value), `app.clj` (`live-edits/clear!` in `stop!` and `start-test!`), `show_clock.clj` live state and `:now-ns`, `clock_view.clj` `:every-pulse?`, `timeline_editor.clj` overlay and readout, `views/components/visual_editors/timeline/recording.clj` `redraw-pass!`, `step_grid.clj` `redraw-playhead!`, `custom_param_renderers.clj` readouts, their tests. Not `safety_editor.clj` or any safety-stage file | §8 Phase B | A, compact, toolbar |

Order inside B: B3, B1 (with the value addressing), B2, B4 (pin first), then B5.

## 11. As built

### Phase A

Branch `timeline-ui/editor-fps` from master 2cbe02a1, with origin/master ff6ac6d7 merged in at 21172a0e. Not merged, not pushed.

**Commits**
- `645aa174` this plan.
- `7467495f` A1: render validation opt-in.
  - What it does: `dev-config/validate-renders?` (NEW) gates `laser-show.dev-renderer/middleware` in `app/get-renderer-middleware`. Plain `:dev` logs one INFO line naming `:dev-validate` and `laser-show.dev.validate`, and renders with cljfx's own lifecycles.
  - Wired: the `:dev-validate` alias is in `deps.edn`, and all three CI dev-mode steps use it.
  - Docs: `docs/CLJFX_DEV_TOOLS.md`, `docs/CLJFX_STATE_MANAGEMENT.md` and the `dev_renderer.clj` docstring.
- `3d3554b7` A2: the beat in the bar and the frame stats are in the snapshot.
  - `tick!` runs NEW `stats-step` before `publish!`. It recomputes the frame stats at most every 250 ms and keeps them in the runtime's `:status`, so the snapshot carries them on the tick they were computed. It's caught per tick like `status-step`, reporting `[:show-clock-status]`.
  - `status-step` takes the step's `stats-due?` and sends only `:mtc`, `:cue-warnings` and `:automation`.
  - The state keys, `ex/beat-index`, `subs/beat-index` and `subs/frame-stats` are gone.
  - The toolbar's and Perform's beat squares paint with `clock-view/redraw-beat-squares!`. The status bar's frame times are a fixed box of six items (`#status-frame-<k>`, hidden until stats come), painted every 250 ms from `status-bar/frame-stats-texts` (NEW). The preview header's label is painted every 250 ms.
- `024df674` review round 3 (A-1, A-2, A-4, A-5, A-7):
  - `cache-working-set-test` checks half a generation (red at a 1024 generation, green at 4096);
  - `docs/CLJFX_STATE_MANAGEMENT.md:9` describes the two generations;
  - one `show-time/frame-stats-interval-ms`;
  - the cache is `Counted`;
  - `history-test` uses `:tap`;
  - `state/core.clj` and `subscription_cache.clj` call the memory figure unverified (M6).

  Focused tests green: `subscription-cache-test`, `state.history-test`, `show-clock-test`, `status-bar-test`, `preview-test`, `cache-working-set-test`, `streaming-status-test/status-bar-labels-are-never-cut-off-test`. kondo 0, comments, docs and reflection pass.
- `e0e0421a` A3: `laser-show.state.subscription-cache` (NEW, two generations of 4096) is `state/cache-factory`. It implements core.cache's `CacheProtocol`, so cljfx and the tests that build caches with `cache/miss` are unchanged.

**Tests, all run focused (red first where new)**
- **A1:** `laser-show.renderer-wiring-test`, 4 tests, green in all three JVMs (`:mac-arm:test`, `:mac-arm:dev:test`, `:mac-arm:dev:dev-validate:test`). `validation-is-opt-in-in-dev-test` was red first (no such var). `laser-show.ui-test.menu-bar-test/renderer-inspector-is-dev-only-test` is green with and without `:dev:dev-validate`.
- **A2, red first:**
  - `show-clock-test`'s new and changed tests: 10 failures before the change. 57 tests are green after.
  - `laser-show.ui-test.perform-test/perform-beat-squares-follow-the-clock-test` (NEW, beyond §8). It checks the Perform squares follow ticks and that `[:timing :beat-index]` stays nil; that last check fails on the old code.
- **A2, green after:**
  - `show-clock-replay-test`, `subs-test`, `events.core-test`, `history-handlers-test`, `step-grid-handlers-test`, `status-bar-test`, `preview-test`, `clock-view-test` (NEW), `state.history-test`: 352 tests.
  - UI: `toolbar-test/beat-indicator-moves-on-each-beat-test`, `streaming-status-test/status-bar-labels-are-never-cut-off-test` (now feeds the stats through a `show-clock/tick!` with the profiler stubbed), `app-lifecycle-test/link-connection-survives-an-event-in-flight-test`, `perform-test`, `ui-test.preview-test`.
- **A3:**
  - `laser-show.state.subscription-cache-test` (NEW, 11 tests) was red first (no namespace).
  - Green with it: `state.core-test`, `child-context-retention-test`, `subs-test`, `whole-map-reads-test`, `show-table-test`, `rekordbox-import-subs-test`, `grid-handlers-test`, `ui-handlers-test`, `step-grid-handlers-test`, `dialogs.registry-test`, `grid-tab-test`.
  - UI: `cache-working-set-test`, `cue-chain-list-test`, `modulator-editor-test`.
- **Every commit:** kondo on `src test scripts` at warning: 0. `comments-test` and `docs-test` green. The reflection check passes at the baseline.
- **Not run (lane rules):** the full suites, the timing tests and M1–M5.

**Deviations**
- A2 also touched `state/domains.clj`, `state/extractors.clj`, `subs.clj`, `animation/show_time.clj` (`status-paths` and its docstring) and the `defstate` example in `state/core.clj`: removing the two keys needs them.
- The unrelated-write fixtures in tests (subs, core, history, step grid, app lifecycle) now use the MTC status.
- §4's `clock-view/beat-squares` wasn't made: each view wraps its own squares with the shared painter, which kept their ids and sizes.
- The cache's working set survives rotation up to about one generation in a probe (`clj -M -e`, 60 renders: 3000 + 548 a render, none recomputed; 4000 + 548, recomputed). The docstrings claim only the half-generation bound the unit test pins.

### Phase B

On `timeline-ui/editor-fps`, after master 2ac2f5d8 (the integrated lanes). Not merged, not pushed. Owner answers used: Q-A1 ★ (one `:dev-validate` switch), Q-B4 ★ (readouts follow the drag).

**Commits**
- **`081102bc` B3, no second draw.**
  - `interactive-canvas` takes **NEW** `:draw-key`. A canvas with one draws only when `[shown value, interaction state, draw-key]` changed since its last draw.
  - The seven visual-editor canvases pass what their `render!` reads. A canvas without a key draws as before.
  - No canvas draws before its interaction state exists, which was a second draw at creation.
  - I used an explicit key rather than "the props without their fns" (review B-7's second option): a closure's inputs aren't visible in the props.
- **`9fbbfd82` B1, the pulse pump.**
  - `:pump?`, `:held` and `:held-after`, and `:history/keep-gesture-open`, as §4 says.
  - Value addressing: `:keyframe` (`keyframe.clj`, `moved-keyframe-idx`) and `:point` (`chain/params.clj`, `effect_params/curve-point-idx`).
- **`12020361` B2, local previews.**
  - Rotate, scale, curve and keyframe timeline now preview their drag.
  - Scale, curve, keyframe and hue shift work from the preview, not the last props. That fixes hue shift's accumulation, and the curve's and keyframes' index after a re-sort.
- **`d354a164` B4 pins (red), then `f8f2b32b` B4, live values.**
  - The new code: `events.core/inner-pipeline`, **NEW** `laser-show.events.live-edits`, `show-clock`'s `live-state` (one-slot memo), and the pump's live split.
  - Release order: send the final value, then the commit, then drain, which keeps the entry until the commit lands, at most 2 s.
  - A sealed press ends the drag (reason `:sealed`). `app/stop!` calls `live-edits/clear!`. `ci/live-readout` serves the readouts.
  - Escape now cancels a pumped drag that `on-key` doesn't consume (new: before this, the visual editors had no Escape).
- **`cd5a3b32` B5, the playhead at the pulse.** `clock-view/position-at`, `:every-pulse?` (the painter gets `pulse-ns` and the previous snapshot), and the snapshot's `:now-ns`. The timeline playhead overlay uses them.
- **`509926e1` deslop.**

**Round 4: the three Phase B reviews' fixes** (`timeline-ui-fps-b-{live,ui,quality}-review.md`)
- **Shown value:** `on-press`, `on-drag`, `on-hover`, `on-key` and `on-release` get the shown value (the preview, else `:value`). The canvases' copies of that fallback are gone. An arrow key mid-drag steps from the dragged value. The key path no longer releases the live entry early: the key's edit seals the press, and the pump ends it then.
- **One end of a press:** `press-end`'s table (send the last value, commit, settle / abort / nothing) and `finish-press!` are the only end. Release, blur, menu, dispose, Esc, `:sealed` and a dropped entry all go through it (`end-press!`).
- **Settling:** after a committing end, the canvas and its readout keep the last value until new props bring it (or differ from what they were at release), or `settle-ns` (2 s). Esc and `:sealed` clear at once. The pump keeps running while it settles. Settling also releases the entry: that replaces the old drain, and `stop-pump!` can no longer cancel a drain without releasing its entry.
- **Pump bookkeeping:** nested under one `:pump` key in the interaction state.
- **Readouts:** keyed by `[domain entity-key fx-key]`. They format only when what they show changed.
- **Keyframe timeline:** it highlights `:drag-id` while dragging.
- **The live store's failures and memo:**
  - `live-edits/render-state` applies only `live-event?` events and returns `:failed` `{source throwable}` and `:applied`.
  - **NEW** `live-edits/tick-state` holds the memo (dropped once the store is empty) and releases the failures.
  - The show clock reports them as `[:live-edit source]` and clears them.
  - A canvas whose entry is gone while its press is still open aborts. **NEW** `live-edits/live-entry?` is the pump's check.
- **`send-final!`** puts newer pending live events in the store before dispatching them.
- **A press before the last commit:** a pumped press with no live edit of its own releases a dead entry left in the store.
- **The pump's catch:** a pulse that throws stops the pump and releases its entry.
- **Nits:** `clock-view`'s `draw!` has two fixed arities; `effect_params/curve-points-path`; the source id is built once.
- **Tests** (new; all ten UI ones were red on the pre-fix tree, run with the new test file there):
  - UI: `a-live-arrow-key-steps-from-the-dragged-value-test`, `release-keeps-showing-the-dragged-value-test`, `settling-ends-when-props-bring-the-value-test`, `a-readout-formats-only-when-it-changes-test`, `a-dropped-entry-aborts-its-press-test`, `a-press-before-the-commit-leaves-no-entry-test`, `release-puts-the-newest-live-value-in-the-store-test`, `the-keyframe-dragged-past-another-stays-highlighted-test`.
  - Changed: `an-arrow-key-sends-the-pending-first-test` (checks the key's value), `readouts-follow-a-live-drag-test` (flush, then `wait-for!`), `closing-mid-drag-leaves-no-live-edit-test` (the drained pump stops), `the-pump-stops-with-the-press-test` (waits for the settle).
  - Unit: `live-edits-test/render-state-applies-only-live-events-test`, `…/tick-state-test`, `…/tick-state-releases-and-returns-a-failure-test`; `show-clock-test/the-engines-read-app-state-not-the-live-state-test` (the engines get the very raw state, with a calibration event in the store), `…/a-failing-live-edit-is-reported-once-and-dropped-test`; `custom-param-renderers-test/readouts-are-keyed-by-the-effect-s-address-test`.

**Deviations from §4**
- **`:now-ns`** is the tick's `now-ns` argument.
- **B5 covers the playhead overlay only.** The rest stay on ticks:
  - the timeline readout: its text changes at most once per timecode frame, and formatting it every pulse would allocate each pulse;
  - the record pass overlay: its pass bars redraw whole, which per pulse is a cost for a one-frame gain;
  - the step grid's playhead: a whole cell, so one frame of lag doesn't show.
- **`sizing-test`'s `texts`** also reads `live-readout`s.
- **A dialog closed mid-drag:** the canvas commits what it showed (as the lost-release row says), and the drain keeps the entry until the commit lands.

**Tests (focused, red first where new)**
- **B3:** `canvas-interaction-test/one-draw-per-change-test`, `…/a-prop-change-redraws-test`, `…/a-canvas-without-a-draw-key-draws-on-every-render-test`.
- **B1:**
  - UI: `drag-sends-at-most-once-per-pulse-test`, `escape-drops-the-pending-drag-test`, `window-blur-commits-the-last-drag-test`, `the-pump-stops-with-the-press-test`, `a-drag-without-dispatch-keeps-the-pending-test`, `an-arrow-key-sends-the-pending-first-test`, `a-long-drag-keeps-its-gesture-open-test`, `without-pump-every-drag-dispatches-test`.
  - Handlers: `keyframe-handlers-test/move-by-value-test`, `chain-params-handlers-test/curve-point-by-value-test`, `history-handlers-test/keep-gesture-open-renews-the-deadline-test`.
- **B2:** `drag-preview-test/preview-equals-the-handler-test`.
- **B4:**
  - `live-edits-test` (12 tests, the four pins first);
  - `events.core-test/inner-pipeline-is-the-pipelines-core-test`;
  - `show-clock-test/the-render-sees-a-live-edit-test` and `…/live-state-is-computed-once-per-change-test`;
  - `canvas-interaction-test/live-drag-writes-app-state-once-test`, `…/esc-reverts-the-laser-test`, `…/closing-mid-drag-leaves-no-live-edit-test` (§8's `new-mid-drag-…`), `…/readouts-follow-a-live-drag-test`;
  - `app-lifecycle-test/stop-clears-live-edits-test`.
- **B5:** `clock-view-test/position-at-test`.
- **Green with them:**
  - UI: `compact-editors-test`, `keys-test`, `modulator-editor-test`, `calibration-editor-test`, `item-effects-test`, `safety-editor-test` (unchanged: its canvas has no pump), `timeline-editor-test`, `step-grid-test`, `toolbar-test`, `perform-test`, `preview-test`, `app-lifecycle-test`.
  - Unit: `custom-param-renderers-test`, `keyframe-modulator-panel-test`, `sizing-test`, `canvas-interaction-desc-test`, `show-clock-replay-test`.
  - kondo 0; comments, docs and reflection pass.
- **Not run (lane rules):** the full unit and UI suites, and the 200-seed sweeps.

## 12. Questions for the owner

- **Q-A1. F12 inspector and component stacks.** cljfx.dev's validation, its component stacks in render errors and its F12 inspector are one wrapper, so making validation opt-in makes all three opt-in: plain `:dev` loses F12 until you add `:dev-validate`.
  - ★ (a) One switch for all three: `clj -M:win:dev:dev-validate:laser-show:repl` when you want them, or add `"dev-validate"` to Calva's aliases. Costs nothing.
  - (b) Keep F12 without validation, by copying cljfx.dev's private wrapper into `dev/`. A copy to keep in step with each cljfx.dev upgrade, and the inspector's bookkeeping (21 % of a dev pass) stays.

  Blocks: nothing. Phase A builds (a) unless you say (b).
- **Q-B4. Readouts during a live drag.** With live values, app state doesn't change until you let go, so the text next to a canvas ("Angle: 42.0°", the X/Y numbers) would freeze during a drag while the dial and the laser move.
  - ★ (a) The readouts follow the canvas's preview through a painter (B4's `live-readout`). About one small component per editor.
  - (b) Readouts update on release only. Costs nothing.

  Blocks: B4's views.

Reply all ★, or name the ids you'd change.
