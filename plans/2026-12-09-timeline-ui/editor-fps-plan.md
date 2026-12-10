# Visual editors at the pulse rate

**Status:** In progress (Phase A done on `timeline-ui/editor-fps`: 7467495f, 3d3554b7, e0e0421a; Phase B waits for the compact lane's merge)   **Last verified against:** 2cbe02a1, plus `timeline-ui/compact-editors` at 2a6b6b26 and `timeline-ui/toolbar` at 3fa55f84
**Depends on:** timeline-ui/compact-editors (Phase B only), timeline-ui/toolbar (Phase B only)   **Supersedes:** none   **Related findings:** [editor-fps-findings.md](editor-fps-findings.md) causes 1–5

## Start here

The owner approved every fix in the findings (2026-12-09). In the findings' probe, an editor drag ran at a median 75 ms per frame (about 13 fps) in dev mode and 18–31 ms without it. Every app-state write re-advances the whole UI on the FX thread (cause 2), cljfx.dev's checks make each pass 4.5× dearer (cause 1), and four editors have no local preview (cause 3).

- **Phase A** (this branch; touches no file of the compact lane): dev validation opt-in, the beat and frame stats out of app state, a cheaper subscription cache. Its as-built notes are in §11.
- **Phase B** (starts after the compact lane is merged into `timeline-ui/integration`, on a branch from there): the canvas's pulse pump (one dispatch per pulse), local previews, no second draw, live values for drags, and the playhead drawn at the pulse.
- Phase A is built (§11). Next is Phase B, step B3, on a branch from `timeline-ui/integration` once the compact and toolbar lanes are in it; before that, the clean measurements M1–M5 (§8) on master and on Phase A, alone on the machine. Read the findings first, then §1.

Tier: Phase A is tier 1 per step (no saved file, wire format, driver or safety path). Phase B's B4 (live values) is tier 2 under rule 5, because a drag's value reaches the laser before the event pipeline sees it, and the show lock must still refuse what it refuses. Its contract is §7.4. It changes no saved file, add-on or bridge, so the tier-2 opening question doesn't apply.

## 1. Current behaviour (file:line at 2cbe02a1 unless a branch is named)

**Renderer middleware.** `app/get-renderer-middleware` (`src/laser_show/app.clj:62-83`) puts `laser-show.dev-renderer/middleware` (`dev/laser_show/dev_renderer.clj:22-43`) under the renderer whenever `dev-config/dev-mode?` (`src/laser_show/dev_config.clj:25-32`) is true, which the `:dev` alias's `-Dlaser-show.dev=true` (`deps.edn:78`) makes it. That wraps every lifecycle in cljfx.dev's `wrap-lifecycle`. On each create and advance, it runs `ensure-valid-desc` (an `s/explain-data`) and a `swap!`/`update-in` on the F12 inspector's own atom, which has its own renderer mounted (cljfx.dev 1.10.6.42, `cljfx/dev/validation.clj:391-433`). CI's dev-mode steps run `-M:dev:linux:…` (`.github/workflows/build-and-test.yml:214-224`). `laser-show.renderer-wiring-test` and `laser-show.ui-test.menu-bar-test/renderer-inspector-is-dev-only-test` (test/laser_show/ui_test/menu_bar_test.clj:165-193) branch on `dev-config/dev-mode?`.

**The show clock's status.** `tick!` (`src/laser_show/services/show_clock.clj:229-284`) publishes the snapshot (:263-278) and then runs `status-step` (:162-185). That builds `{:beat-index (int (mod global-beats 4)) :frame-stats … :mtc … :cue-warnings … :automation …}` and sends `:show-clock/status` while app state differs, at most every `report-interval-ms` (`animation/show_time.clj:118-121`). The handler (`events/handlers/timing.clj:215-219`) writes each key at its `show-time/status-paths` path (`animation/show_time.clj:103-111`): `[:timing :beat-index]` (default `state/domains.clj:37-38`) and `[:backend :streaming :frame-stats]` (default `state/domains.clj:531`). Readers:
- `subs/beat-index` (`subs.clj:66-71`, from `ex/beat-index`, `state/extractors.clj:89-93`) is read by `toolbar/beat-indicator` (`views/toolbar.clj:151-166`) and `perform/tempo` (`views/tabs/perform.clj:60-82`).
- `subs/frame-stats` (`subs.clj:856-862`) is read by `status-bar/frame-stats-status` (`views/status_bar.clj:108-160`, dev mode only, `:238`) and `preview/preview-grid-header` (`views/components/preview.clj:486-510`, dev mode only).
- Ran (findings §2): idle playback writes app state 29 times in 5 s, 28 of them for these two keys, each a whole-UI pass of about 12.7 ms.

**Subscription cache.** `state/cache-factory` (`state/core.clj:54-67`) is core.cache's LRU at 4096 entries, which `init-state!` (:187-200) gives `fx/create-context`. cljfx's `sub-ctx` calls `hit` or `miss` on it for every subscription and fn component in a pass (cljfx 1.10.6 `context.clj:91-127`). A write leaves nearly every entry dirty, so a pass is about one `miss` per entry. The LRU's `miss` keeps a priority map besides the base map. Ran (findings §2): 22.3 % of a dev-off pass is in the LRU's `miss`, 6.8 % in `hit`, and priority-map `assoc` is 26 % inclusive. `laser-show.ui-test.cache-working-set-test` (test/laser_show/ui_test/cache_working_set_test.clj) keeps the working set under half the capacity.

**Canvas drags** (Phase B). `interactive-canvas` (`views/components/visual_editors/canvas_interaction.clj:213-467`, unchanged on both lanes):
- **Each mouse drag** calls `on-drag`, then `dispatch-result!` (:352, which calls `events/dispatch!`), then `render!` from `(or (:preview-value new-drag) value)` (:353).
- **`:draw`** is a fresh fn on every advance (:312-314), so cljfx redraws after each pass.
- **Press** begins an undo transaction (`gesture/capture!`, `views/components/gesture.clj:59`, plus `:history/begin-transaction`). Release commits it (:357-367). Esc aborts it (:394-411). Blur, window blur, detach and dispose commit what was sent (`press-ended!` :155-166, `gesture.clj:52-56,95-103`).
- **No preview.** Rotate, scale, curve and keyframe timeline return no `:preview-value` (`rotate_canvas.clj:185-191`, `scale_canvas.clj:221-230`, `curve_canvas.clj:180-193`, `keyframe_timeline.clj:251-266`).
- **The events a drag sends:**
  - `:chain/update-param` (rotate, hue, hue-shift: `chain/core.clj:52`)
  - `:chain/update-scale-params` (:46)
  - `:chain/update-spatial-params` (:43)
  - `:chain/update-curve-point` (:34)
  - `:keyframe/move` (`events/handlers/keyframe.clj:465`), `:keyframe/update-param` (:472) and `:keyframe/update-spatial-params` (:482)
- **Other lanes.** The compact lane passes `:size` down to the hue canvases, `custom_param_renderers.clj`, `effect_param_ui.clj`, `effect_parameter_editor.clj` and `keyframe_modulator_panel.clj`, but not to `canvas_interaction.clj` or the rotate, scale, curve and keyframe-timeline canvases (`git diff --stat master...timeline-ui/compact-editors`). The toolbar lane rewrites `timeline_editor.clj`, where the playhead overlay lives (`redraw-overlay!`, master :552-559).

**Time-driven widgets** (Phase B). `clock-view/ext-clock-redraw` (`views/components/clock_view.clj:117-137`) calls `(redraw! node snapshot user-data)` on a pulse where the tick, its staleness or the user data changed (:72-99). It draws the tick's data, not the position at the pulse. The show clock ticks on its own deadline (`show_clock.clj:290-302`). Ran (findings §5): ticks per pulse while idle were `{0 43, 1 220, 2 35, 3 1}`. The users that draw a moving position:
- `redraw-overlay!` and `redraw-readout!` in `timeline_editor.clj` (master :552-559, :603-611);
- `redraw-pass!` (`timeline/recording.clj:243`);
- `step-grid/redraw-playhead!` (`views/components/step_grid.clj:209`).

## 2. Root cause

- **Every app-state write re-advances the whole UI on the FX thread.** cljfx doesn't skip an unchanged subtree. Writes come from data that changes every beat or every 250 ms (the status) and from every mouse event of a drag.
- **Each pass costs more than it needs.** cljfx.dev validates it in dev mode, and the LRU keeps a priority map for every miss.
- **The editors' pixels and the laser both wait for that pass.** Four editors draw only what the last pass gave them, and the laser only changes once the event has run.
- **Time-driven widgets draw the newest tick.** They don't draw the position at the pulse, and the two clocks drift against each other.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `dev-config/dev-mode?` (`dev_config.clj:25-32`) | the new switch is checked only in dev mode |
| `clock-view/ext-clock-redraw`, `set-text!` (`clock_view.clj:35-40,117-137`) | the beat squares and frame-stats labels become painters on the snapshot |
| `show-time/publish!`, `latest` (`show_time.clj:682-696`) | the snapshot carries `:beat-index` and `:frame-stats` |
| `status-step` (`show_clock.clj:162-185`) | keeps `:mtc`, `:cue-warnings`, `:automation`; the frame stats' 250 ms cadence stays in it |
| `show-time/status-paths` (`show_time.clj:103-111`), `handle-show-clock-status` (`timing.clj:215-219`) | the status shrinks to three paths; the handler is unchanged |
| clojure.core.cache's `CacheProtocol` (core.cache 1.1.234) | the new cache implements it, so cljfx's wrapper (cljfx `context.clj:35-60`) and the tests that build caches with `cache/miss` keep working |
| `interactive-canvas` (`canvas_interaction.clj:213`), `gesture/capture!`, `finish!` (`gesture.clj:59,80`) | Phase B's pump and live values hang off the press's gesture |
| the event pipeline's pure wrappers (`events/core.clj:758-772`): `show-lock/wrap-show-lock` (`events/show_lock.clj:166`), `chain-helpers/wrap-effect-instance-target` (`events/handlers/chain/helpers.clj:87`), `timeline-handlers/wrap-normalize-timelines` | B4 applies a live edit through these, so the laser sees what the commit will write, and the lock refuses it the same way |
| `input.store` (`input/store.clj:12-40`), the faders' runtime store | the model for B4 (a runtime atom the render reads every tick), not reused: it holds doubles by input key |

## 4. Changes per namespace

### Phase A

**A1. Opt-in validation**
- `laser-show.dev-config` (existing, `dev_config.clj`): **NEW** `validate-renders?`. True when `dev-mode?` and the system property `laser-show.dev.validate` is `"true"`.
- `laser-show.app` (existing, `app.clj:62-83`): `get-renderer-middleware` checks `dev-config/validate-renders?` instead of `dev-mode?`. A dev-mode JVM without the property logs one INFO line naming the property (so an owner who wants F12 knows how), and doesn't load `laser-show.dev-renderer` or cljfx.dev.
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
- `laser-show.views.toolbar` (existing, :141-166): `beat-indicator` reads no subscription; its squares are drawn from the clock.
- `laser-show.views.tabs.perform` (existing, :60-82): `tempo`'s squares likewise. The BPM label stays a subscription.
- `laser-show.views.status-bar` (existing, :104-160): **NEW** `frame-stats-texts [stats]` (pure: `{:base :effects :total :p95 :max :send}`, `:send` nil without a driver's times, the whole map nil without stats). `frame-stats-status` becomes a fixed box of status items, painted from the snapshot every 250 ms (`:every-ms 250`); the box and the Send item hide while there's nothing to show.
- `laser-show.views.components.preview` (existing, :478-510): `preview-grid-header`'s dev-mode label is painted from the snapshot every 250 ms; `frame-stats-label` stays.

**A3. The cache**
- `laser-show.state.subscription-cache` (**NEW**): **NEW** `two-generation-cache [base generation-size]` and `factory` (`#(two-generation-cache % 4096)`).
  - Why a namespace: a data structure with its own invariants and tests; `state.core` stays about the context.
  - Behaviour: two maps, young and old. `lookup` tries young, then old. A `hit` on young returns the cache itself; a `hit` on old copies the entry into young. `miss` puts the entry in young; when young holds `generation-size` entries it becomes old, and the old old is dropped. `evict` removes the key from both. `seq` gives young's entries and old's not in young.
- `laser-show.state.core` (existing, :54-67): `cache-factory` is `subscription-cache/factory`, and its docstring states the bound.

### Phase B (after the compact lane is merged)

**B1. The pulse pump.** `canvas-interaction` (existing, :213-467):
- A press that starts a drag keeps an `AnimationTimer` on the canvas (`::pump` in its properties). It stops on release, abort, blur and dispose.
- `:on-mouse-dragged` keeps the drag's events in the interaction atom (`:pending`, the newest replacing the last) instead of dispatching them. Each pulse sends what is pending.
- Release sends the pending events, then the release's own `:stop` events, then the commit, in that order.
- Esc (`:cancel-drag?`) drops what is pending, then aborts.
- Blur, window blur, detach and dispose send what is pending (the value the canvas was showing), then commit.
- The keyboard's arrow edits still dispatch at once: one key press, one event.

**B2. Local previews.**
- `rotate-canvas`'s `on-drag` returns `:preview-value` (the new angle);
- `scale-canvas`'s, `{:x :y}` with `uniform?` applied;
- `curve-canvas`'s, the points with the dragged one moved (a corner keeps its x);
- `keyframe-timeline`'s, the keyframes with the dragged one's `:position` changed.

  The values match what each handler stores (§7.2).

**B3. No second draw.** `canvas-interaction`'s `draw-interactive-canvas!` skips the draw when `[render-value drag-state width height]` equals the canvas's `::drawn` property, which every draw sets.

**B4. Live values.**
- `laser-show.events.live-edits` (**NEW**): the drag-time edits the render applies before they're in app state. Why a namespace: it is a runtime store with its own lifecycle, plus the pure fn that applies it, and it needs the handlers, which views may not require.
  - `!edits` (a defonce atom)
  - `put! [source-id event document-id]`
  - `release! [source-id]`
  - `live-event? [event]` (pure)
  - `render-state [state entries]` (pure)
- `laser-show.services.show-clock` (existing, `tick!` :229): the render reads `(live-edits/render-state state (live-edits/entries))`. `step`, the status and the vibe step read the raw state.
- `canvas-interaction`: the pump's pulse puts a live-capable pending event into the store instead of dispatching it. Release dispatches the last one, tagged with the press's gesture id, and the store entry goes when the release event has been queued.
- Readouts (B4-Q, §12): a readout next to a canvas reads the canvas's preview through a painter, so it moves during a drag. **NEW** `canvas-interaction/live-readout`.

**B5. The playhead at the pulse.**
- `clock-view` (existing):
  - **NEW** option `:every-pulse? true`: the painter is called on every pulse as `(redraw! node snapshot user-data pulse-ns)`.
  - **NEW** `position-at [prev cur k pulse-ns]` (pure): the beats at `pulse-ns` from the two newest snapshots' positions at `k`.
- `show-clock`: the snapshot carries **NEW** `:now-ns`, the time its positions were stepped to.
- Users: `timeline_editor.clj`'s `redraw-overlay!` and `redraw-readout!` (after the toolbar lane), `timeline/recording.clj` `redraw-pass!` and `step-grid/redraw-playhead!`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:timing :beat-index]` | removed | — | was neither |
| `[:backend :streaming :frame-stats]` | removed | — | was neither |
| snapshot `:beat-index`, `:frame-stats` (NEW) | runtime: `show-time/!snapshot` | show-clock thread, `tick!` | no |
| runtime `[:status :frame-stats]` (NEW) | runtime: `show-time/!runtime` | show-clock thread, `status-step` every 250 ms | no |
| `laser-show.dev.validate` property (NEW) | JVM property | `:dev-validate` alias, CI | no |
| subscription cache | the context's `*cache` atom | cljfx on the FX thread | no |
| canvas `::pump`, `::drawn`, interaction `:pending` (NEW, B) | the canvas node (properties, user data) | FX thread | no |
| `live-edits/!edits` (NEW, B4) | runtime atom | FX thread (`put!`, `release!`); read by the show-clock thread each tick | no: the release's event is the edit undo and dirty see |
| snapshot `:now-ns` (NEW, B5) | runtime: `show-time/!snapshot` | show-clock thread | no |

The views' consuming reads: the toolbar and Perform squares paint `(:beat-index snapshot)`; the status bar and the preview header paint `(:frame-stats snapshot)`. No subscription reads either key after A2.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:show-clock/status` | yes (`timing.clj:301`) | `show_clock.clj:183`, now only for `:mtc`, `:cue-warnings`, `:automation` | yes |
| `:history/begin-transaction`, `:history/commit-transaction`, `:history/abort-transaction` | yes (`history.clj:487-489`) | `canvas_interaction.clj:330-334,155-166` (unchanged order; B1 moves the pending flush before the commit) | yes |
| the drag's edit events (listed in §1) | yes | B1: from the pump at most once per pulse, and at release; B4: live-capable ones only at release | yes |

No new effect key. B4's store is written by the FX thread's mouse handlers and read by the show clock. Neither path is an event, as with the faders' input store.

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
| keyframe timeline, 3 keyframes, #1 dragged | position 0.8 | keyframes with #1 at 0.8 | `:keyframe/move` gives the same positions |

### 7.3 B1: the pump

| mouse events in one pulse | events dispatched at that pulse |
|---|---|
| none | none |
| 3 drags (angles 10, 11, 12) | one `:chain/update-param :value 12.0` |
| 2 drags then release (13, 14) | release: `:value 14.0`, then `:stop`'s events, then `:history/commit-transaction` |
| 2 drags then Esc | nothing more; `:history/abort-transaction` |
| 1 drag then window blur | `:value` of that drag, then `:history/commit-transaction` |

Invariants:
- At most one dispatch of a drag's events per canvas per pulse.
- Every event a press sends carries its `:history/gesture-id`.
- The last value the canvas showed is the value committed, except after Esc.
- The pump stops when the press ends, whatever ends it (`clock-view/running-timers`-style counter `canvas-interaction/running-pumps`, **NEW**, for tests).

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

`live-event?`: the event's type is one of the drag edits in §1, and its `:domain` isn't `:projector-effects`. Calibration keeps B1's dispatch: the engines apply it next to the safety stage, and this plan doesn't move that.

`render-state [state entries]`: for each entry in `:seq` order whose `:document-id` equals the state's, it takes the `:state` of the event run through `wrap-show-lock`, `wrap-effect-instance-target`, `wrap-normalize-timelines` and `handlers/handle-event`, with no history, dirty, output sync, autosave or effect. The tick renders that state and never writes it back.

| case | what the laser shows | app state, undo, dirty |
|---|---|---|
| drag in progress (angle 10 → 42) | angle 42 at the next tick | unchanged; one open transaction from the press |
| release at 42 | 42 | one `:chain/update-param 42.0` tagged with the gesture, then the commit: one undo step "Canvas Edit", dirty set |
| Esc at 42 | the app-state angle at the next tick | abort: no step, not dirty |
| window loses focus at 42 (lost release) | 42 | as release: the value shown is committed |
| two canvases pressed (two sources) | both edits, in `:seq` order; the same param: the later put wins | each release commits its own step |
| New or Open mid-drag | the new document's value (the entry's `:document-id` differs, so it's skipped; the dialog closing disposes the canvas, which releases the entry) | the drag's release, if it comes, finds no effect instance (`missing-owner?`, `helpers.clj:16`) and writes nothing |
| show lock on, a pattern edit (`show-lock/pattern-edit?`, `show_lock.clj:78`) | the app-state value (the lock refuses the live edit as it refuses the event) | the release is refused; the notice shows |
| the press's transaction sealed by its deadline (`history/stale-transaction-ms`, `state/history.clj:56`) | the live value until release | the release joins no sealed step (the history handler's existing rule) |

Invariants:
- The laser never shows a live value that its release event wouldn't write.
- A live edit never changes a projector's calibration or safety zone.
- The store is empty when no press is open (dispose, release, Esc and blur each `release!`).
- Its pin, committed before B4's code: `laser-show.events.live-edits-test/render-state-equals-the-commit-test` and `…/show-lock-refuses-a-live-edit-test` (§8).

### 7.5 B5: the position at the pulse

`position-at`, with prev at now-ns 1000 ms and 2.000 beats, cur at 1016.7 ms and 2.0334 beats (120 BPM):

| pulse-ns | beats |
|---|---|
| 1016.7 ms | 2.0334 (the tick) |
| 1025.0 ms | 2.0500 |
| 1060.0 ms | 2.0668 (capped at two ticks past cur) |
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
  - `laser-show.ui-test.cache-working-set-test/the-grid-and-both-editors-fit-in-half-the-cache-test`: unchanged; its capacity (65,536 distinct misses, counted) reads 8192, two full generations. The working set's real bound is the unit test's.
  - `laser-show.views.child-context-retention-test`, `laser-show.state.core-test/snapshot-reads-leave-the-subscription-cache-alone-test`, `laser-show.ui-test.cue-chain-list-test`: green unchanged.

### Phase B

- **B1:**
  - `laser-show.ui-test.canvas-interaction-test/drag-sends-at-most-once-per-pulse-test` (**NEW**): 10 drags fired inside one pulse send one event; release then sends the last, the stop, the commit.
  - `…/escape-drops-the-pending-drag-test`, `…/window-blur-commits-the-last-drag-test`, `…/the-pump-stops-with-the-press-test`.
  - The existing `laser-show.ui-test.canvas-interaction-test` and `keys-test` stay green.
- **B2:**
  - `laser-show.views.components.visual-editors.drag-preview-test/preview-equals-the-handler-test` (**NEW**, pure): the §7.2 table, each canvas's `on-drag` from its desc against the handler's `:state`.
  - `laser-show.ui-test.compact-editors-test` stays green.
- **B3:** `laser-show.ui-test.canvas-interaction-test/one-draw-per-change-test` (**NEW**): a drag through the pump draws once per pulse, counted with a `render!` that counts.
- **B4:**
  - `laser-show.events.live-edits-test/render-state-equals-the-commit-test` (**NEW**, pin, written first): for each live event type, `render-state` equals the pipeline's `:state` minus `:history`, `[:project :dirty?]` and `[:ui]`.
  - `…/show-lock-refuses-a-live-edit-test` (**NEW**, pin).
  - `…/other-document-is-skipped-test`, `…/projector-effects-are-not-live-test`, `…/seq-order-test`.
  - `laser-show.services.show-clock-test/the-render-sees-a-live-edit-test` (**NEW**): a put changes the next tick's `:cues` and leaves app state alone.
  - `laser-show.ui-test.canvas-interaction-test/live-drag-writes-app-state-once-test` (**NEW**): a 30-event dial drag writes app state only at press (the transaction) and release, gives one undo step, and the store is empty after.
  - `…/esc-reverts-the-laser-test`, `…/new-mid-drag-leaves-no-live-edit-test`.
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
- **Probe:** the findings' Method section; its scripts are rebuilt from that description, as `/tmp` may be gone.

## 9. Out of scope / alternatives considered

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
| B | `timeline-ui/editor-fps-b`, from `timeline-ui/integration` once compact and toolbar are in | `canvas_interaction.clj`, `rotate_canvas.clj`, `scale_canvas.clj`, `curve_canvas.clj`, `keyframe_timeline.clj`, **NEW** `events/live_edits.clj`, `show_clock.clj` render and `:now-ns`, `clock_view.clj` `:every-pulse?`, `timeline_editor.clj` overlay and readout, `timeline/recording.clj` `redraw-pass!`, `step_grid.clj` `redraw-playhead!`, `custom_param_renderers.clj` readouts, their tests | §8 Phase B | A, compact, toolbar |

Order inside B: B3, B1, B2, B4 (pin first), then B5.

## 11. As built

### Phase A

Branch `timeline-ui/editor-fps` from master 2cbe02a1. Not merged, not pushed.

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
