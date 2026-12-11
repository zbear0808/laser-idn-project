# Why the visual editors look like they run under 30 fps

Status: findings (read-only research, lane `timeline-ui/editor-fps`, base master 2cbe02a1). No code changed. File:line references re-pinned to origin/master ff6ac6d7 (2026-12-09).

## Summary

The editors' drawing code is cheap. The frame rate is set by the FX thread, and it is saturated: **every app-state write, whatever it changes, makes cljfx walk the whole mounted UI on the FX thread**. A drag writes app state once per mouse event, and playback writes it about 6 times a second from the status. In **dev mode** (`:dev`, which the owner's Calva jack-in uses) cljfx.dev also spec-validates every description and updates its inspector's atom on every node, so each pass costs about 4.5× as much. In my probe a dial drag ran its pulses at a median of **75 ms (about 13 fps) in dev mode** and **18–31 ms (32–55 fps) without it**. Four of the editors (rotate, scale, curve, keyframe timeline) also draw nothing new until that render pass has run, because they have no local preview. Nothing caps or throttles the rate, and JavaFX's pulse is the default 60 Hz. A "target frame rate" setting wouldn't help: the pulse is there, and the thread is too busy to take it.

All timings below are **contaminated**. They come from a headless JVM (`-Dglass.platform=headless -Dprism.order=sw`, software painting) on an 8-core M-series Mac, sharing the machine with another busy JVM (one core at about 84 %). Use them as ratios between runs made one after another, not as absolute numbers. Counts (renders, redraws, state writes per drag event) don't depend on load.

## How a visual editor gets new pixels

**During a drag** (`views/components/visual_editors/canvas_interaction.clj`):
1. The JavaFX mouse event arrives on the FX thread: `:on-mouse-dragged` (canvas_interaction.clj:341). It calls the editor's `on-drag`, keeps the interaction state in the canvas's own atom, calls `dispatch-result!` (:352), which does `events/dispatch!` and so queues to the cljfx agent with no coalescing, then **draws at once** with `render!` (:353), from `(or (:preview-value new-drag) value)`.
2. The event thread (`laser-show-events`) runs the pipeline, writes the new context, and the atom watch asks for a render. Ran: 0.01–0.18 ms per `:chain/update-param`, so the agent is not what limits the rate.
3. `cljfx.renderer/request-render` (cljfx-1.10.6 `renderer.clj:41-46`) coalesces requests: at most one `Platform/runLater` is pending. `perform-render` (:14-31) then advances the **whole root description**. The editor's fn component returns a new `:draw` closure, and cljfx's `:draw` prop calls it whenever it isn't `=` to the last one. A fresh closure never is, so the canvas draws a second time (canvas_interaction.clj:312).
4. There is no `dispatch-later`, debounce or throttle anywhere on this path.

**During playback:** no parameter editor animates from the clock. `keyframe_timeline`'s `:current-phase` playhead is never passed a value; `effect_parameter_editor.clj:150` passes nil through. The preview cells, the timeline playhead overlay and the readouts redraw from `show-time/latest` in an `AnimationTimer`, once per pulse, through `clock_view.clj` `ext-clock-redraw`. The show clock (`services/show_clock.clj:291-303`, 60 Hz) writes app state only through events: `:show-clock/status` from `status-step` (show_clock.clj:162-186) carries `:frame-stats` (every 250 ms) and `:beat-index` (every beat).

## Ranked root causes

### 1. Dev mode's cljfx.dev middleware costs about 4.5× per render pass (High, for the owner's setup)

- **Where:** `app.clj:61-82` (`get-renderer-middleware`) installs `dev/laser_show/dev_renderer.clj:22-43` whenever `-Dlaser-show.dev=true`, which the `:dev` alias sets (deps.edn:78). `.vscode/settings.json:10` jacks in with `["win", "dev", "laser-show", "repl"]`, so the owner's usual app runs in dev mode. On every component advance, cljfx.dev (`io.github.cljfx/dev 1.10.6.42`, `cljfx/dev/validation.clj:415-433`) runs `ensure-valid-desc`, which is `s/explain-data` on the description, and a `swap!`/`update-in` on its inspector atom. That atom has a second renderer mounted on it (validation.clj:391-395).
- **Evidence (Ran):** the same dial drag (120 mouse drags, one per pulse, Rotation dial in the effect chain editor), dev mode then not:

  | run | render pass median / p90 / max (ms) | renders per state write | pulse gap median (ms) | pulses over 20 ms |
  |---|---|---|---|---|
  | dev on (warm) | 36.0 / 51.9 / 90.0 | 242 / 123 (≈2) | 75.3 | 122 / 122 |
  | dev off | 7.6 / 12.9 / 26.9 | 123 / 123 | 19.6 | 56 / 122 |
  | dev off, again | 6.9 / 11.6 / 16.0 | 123 / 123 | 17.9 | 38 / 122 |

  Unrelated writes (`[:probe :x]`, which nothing reads) cost the same: dev on 35.7 ms median, dev off 7.7–9.7 ms. A CPU profile (clj-async-profiler, 200 µs interval) of the dev-on render passes puts 38.6 % in `cljfx.dev/ensure-valid-desc` (almost all of it `spec/explain-data*`) and 20.7 % in `update-in`, the inspector's bookkeeping.
- **Fix:** make cljfx.dev's validation opt-in in dev mode: a separate property, such as `-Dlaser-show.dev.validate=true`, or a REPL toggle. Keep dev mode's other features. Still validate in the `:dev`-mode UI suite, so a bad description is still caught in CI.
- **Expected effect:** each render pass about 4–5× cheaper in the owner's dev runs, the same as production. A drag goes from about 13 fps to the dev-off figures in this probe.
- **Risk:** low. A bad description in an interactive dev session would only fail when cljfx applies it, unless validation is turned on. This is a dev-ergonomics decision (owner question 1).

### 2. Every state write walks the whole UI tree on the FX thread, and drags write once per mouse event (High)

- **Where:** cljfx has no shortcut for an unchanged subtree. `lifecycle/dynamic` and `composite/advance-composite-component` (cljfx `composite.clj:40-80`) advance every prop of every mounted node, and each context fn component is a `sub-ctx` keyed by its description (`lifecycle.clj:525-538`). After a write, every one of those entries is dirty and goes through `sub-from-dirty`, which calls `swap! *cache miss` (`context.clj:91-99`). Our cache is core.cache's LRU (`state/core.clj:54-67`, 4096 entries), backed by a priority map, so every hit and miss reorders it. A drag writes one event per mouse event (canvas_interaction.clj:352). Playback writes `:frame-stats` about 4 times a second and `:beat-index` 2 times a second (show_clock.clj:169-170, read by `status_bar.clj:238` only in dev mode, `preview.clj:509`, `toolbar.clj:181` and `perform.clj:63`).
- **Evidence (Ran):**
  - An unrelated write costs as much as a drag write (7.7 ms against 7.6 ms median, dev off), so the editor itself isn't the cost. The mounted UI had 470 nodes in the main window and 189 in the effect chain dialog.
  - Profile of the dev-off render passes: about 99.5 % inside cljfx's lifecycle walk, 45.7 % in `context/sub-ctx`. Of that, 22.3 % is the LRU's `miss` and 6.8 % its `hit`, priority-map `assoc` included. Laser-show code (subs, extractors) is 0.2 %.
  - Idle playback (clock running, the A1 circle playing, dialog open): 29 writes in 5 s. Paths: `[:backend :streaming :frame-stats]` ×19, `[:timing :beat-index]` ×9, both ×1. Each write cost a 12.7 ms median render pass, and 64 of 299 pulses were over 20 ms.
  - Playback plus a dial drag: pulse gap median 30.9 ms (about 32 fps, "slightly less than 30" on a slower box or a busier UI), 188 of 239 pulses over 20 ms, max 183 ms.
- **Fixes, best first:**
  1. **Throttle drag dispatch to at most one event per pulse** in `interactive-canvas`. Keep the newest pending `:drag` event per canvas and send it from the next pulse (an `AnimationTimer` while dragging), and on release send whatever is pending before the commit. Expected effect: render passes no longer follow the mouse's rate, so high-rate mice and trackpads can't queue more than one pass per frame. Risk: low to medium. Undo grouping (`:history/gesture-id`) must still tag every sent event, and release must send the last value before `commit-transaction`.
  2. **Take the status out of app state**, as the faders and preview already are: draw beat-index and frame-stats through `clock-view/ext-clock-redraw` from the snapshot, which already carries the tick, instead of writing them with `:show-clock/status`. Expected effect: about 6 fewer whole-tree passes a second during playback, so the periodic hitches go. Risk: medium. The status's other parts (`:mtc`, `:cue-warnings`, `:automation`) and their tests stay as they are.
  3. **A cheaper bounded context cache** than the priority-map LRU: a two-generation map, or LRU with a cheaper hit. Expected effect: up to about 25–30 % off every pass (the profile's share). Risk: medium, because the working-set test (`laser-show.ui-test.cache-working-set-test`) and memory growth must be measured.
  4. Longer term: for a high-rate edit, a "live value" path that skips app state during the gesture, as the faders do through the input store, and commits on release. This is a design decision (owner question 3).
- **Expected combined effect:** a dial drag pays at most one render pass per frame, about 7–10 ms here without dev mode and likely less on a GPU pipeline, so it fits a 16.7 ms pulse. Measure it (see below).

### 3. Rotate, scale, curve and keyframe timeline have no local preview, so their pixels wait for the round trip (Medium)

- **Where:** their `on-drag` returns only `:dispatch`, no `:preview-value`: `rotate_canvas.clj:185-191`, `scale_canvas.clj:221-230`, `curve_canvas.clj:180-193`, `keyframe_timeline.clj:201-216`. The spatial, hue, hue-shift and timeline editors do return one (`spatial_canvas.clj:238,263`, `hue_canvas.clj:113,120`, `hue_shift_canvas.clj:120`, `timeline/canvas_input.clj:88`).
- **Evidence (Read, Ran):** in canvas_interaction.clj:353, `render!` draws `(or (:preview-value new-drag) value)`. `value` is whatever the last render pass put in the closure, so for these four the immediate draw repeats the old picture. The dial moves only when the `:draw` prop runs, one agent turn plus one whole-tree pass after the mouse event (cause 2), and only at the rate those passes finish. Ran: 120 drags gave 240 canvas draws (`draw-background!`) and 118–120 `:draw` redraws, so every event draws twice and half the draws are stale.
- **Fix:** return `:preview-value` from these four `on-drag`s: the new angle, the new `{:x :y}` scale, the points with the dragged one moved, the keyframes with the dragged one moved. The canvas then draws the mouse's position on the same pulse, whatever the render pass costs. Expected effect: these dials feel like the hue slider; their smoothness then depends only on the pulse rate. Risk: low. The preview clears on release (`no-drag`), and after release the canvas shows the committed value. Check that scale's `uniform?` and curve's corner pins preview the value the handler will store. This lands in the compact-editors lane's files (`timeline-ui/compact-editors`): coordinate there (owner question 4).

### 4. Each change draws a canvas twice (Low)

- **Where:** canvas_interaction.clj:312-314. `:draw` is a new fn on every render, so cljfx redraws on every advance of the editor's component, even right after the mouse handler drew the same preview.
- **Evidence (Ran):** 2 draws per drag event (above). On unrelated writes, 0 `:draw` redraws: the dialog's subscriptions are narrow enough that the editor isn't re-run on state it doesn't read. There is no subscription-breadth problem here.
- **Fix:** in `draw-interactive-canvas!`, skip drawing when `[render-value drag-state width height]` equals the last one drawn, kept in the canvas properties as `clock_view`'s painters do with `::drawn`. Expected effect: half the canvas draws during a drag. The CPU gain is small (the draws are cheap), but a software-pipeline machine paints less. Risk: low. A `render!` that reads something outside its value would need it in the key.

### 5. The show clock and the pulse are two unsynchronised 60 Hz clocks: repeated and skipped frames in the preview and the playhead (Medium, playback only)

- **Where:** show_clock.clj:291-303 ticks on its own `nanoTime` deadline. `clock_view.clj` redraws on the next pulse after a new tick and draws that tick's data, not the position at the pulse.
- **Evidence (Ran, contaminated):** idle playback, how many ticks each pulse saw: `{0 43, 1 220, 2 35, 3 1}` over 299 pulses. About 14 % of pulses repeat the last picture and 12 % jump two ticks. This is judder even with nothing else going on. Part of it is the late pulses from cause 2.
- **Fix:** for the time-driven widgets (the timeline playhead overlay, the readouts and a future keyframe playhead), draw the position at the pulse: extrapolate from the snapshot's `:at-ns`, its beats and the BPM to `pulse-ns`, capped at a tick or two. Leave the laser preview drawing real frames. Expected effect: a smooth playhead whatever the phase. Risk: low, view-only. It never feeds the output.

### 6. Not a cause: pulse settings, the agent, the preview's draw cost

- **JavaFX pulse (Read, Ran):** neither deps.edn nor app.clj sets `javafx.animation.pulse`, `javafx.animation.framerate`, `javafx.animation.fullspeed`, `prism.vsync` or `quantum.multithreaded`. The only prism flags are the test aliases' `-Dprism.order=sw` with headless glass. The pulse defaults to 60 Hz (`javafx.animation.pulse`, default 60, `AbstractPrimaryTimer`). Idle pulses measured a 15.8 ms median, so the pulse is there. Pulses arrive late because the FX thread is busy with render passes (`perform-render` is a `runLater`) and painting. Raising the pulse rate, or "setting a target frame rate", can't help a saturated thread, and an app doesn't normally set one. What controls it: the pulse timer (60 Hz), vsync on the GPU pipelines (`prism.vsync`, default true), and whether the FX thread finishes its runnables and the previous frame's paint in time.
- **Agent pipeline (Ran):** 0.01–0.18 ms per `:chain/update-param`, so the event agent never backs up at mouse rates.
- **Preview cells (Ran):** `redraw-cell!` median 0.002 ms and p90 0.11 ms for the 65-point starter circle, and it skips unchanged ticks. The preview's data is a delay that the first preview cell forces on the FX thread (show_clock.clj:279). It was cheap here, but its cost grows with the show's points (see clean measurement 4).
- **cljfx wiring (Read):** `fx/create-app` with the context, cljfx's async agent on a single-thread executor, and `fx/ext-on-instance-lifecycle` for the canvases' set-up and tear-down is wired correctly. The canvases are reused across renders, so no node is re-created per drag. `gradient_cache.clj` caches its strips by width, so no per-draw images are made. The editors' draws allocate a little (`double-array`s, `format` strings, `Font/font` per draw in `spatial_canvas.clj:65,102` and `keyframe_timeline.clj:59,133`), which is negligible beside a render pass.

## Clean measurements to run later (alone on the machine, ideally the owner's Windows box with a real window and GPU pipeline)

1. Render pass time (wrap `cljfx.renderer/perform-render`, as in `/tmp/fpsprobe/fps_probe.clj`), with dev mode on and off: an unrelated write and a dial drag, the main window on the Grid tab plus the effect chain editor.
2. Pulse gaps (an `AnimationTimer`) during a 2 s dial drag driven by a real mouse, dev on and off, then again after fixes 2.1 and 3.
3. Ticks per pulse while idle, playing, on a visible 60 Hz display.
4. `redraw-cell!` cost and the preview delay's force time (frame-service/preview-data) with a heavy show (thousands of points, four cells), clock running.
5. Allocation and CPU profile of one render pass, for fix 2.3 (cache), with clj-async-profiler *without* `:threads true`: that option crashed this JDK 25 JVM (SIGSEGV in `VMThread::nativeThreadId`, libasyncProfiler 1.3.1).

## Owner questions

1. Do you usually run the app from Calva's jack-in (`win dev laser-show repl`), that is in dev mode? If so, may dev mode's cljfx.dev validation become opt-in (for example `-Dlaser-show.dev.validate=true`), still on in CI's dev-mode suite?
2. While you drag, should the laser follow at the pulse rate (throttle to one event per pulse), or is about 30 Hz enough, which halves the passes again?
3. Is it worth a "live value" path for drags, with no app-state writes until release, as the faders work? Or is throttling plus local preview enough for now?
4. Fix 3 (local preview for rotate, scale, curve and keyframe timeline) touches the files the compact-editors lane is reworking. Do it in that lane, or after it lands?

## Method (Ran)

My own headless test-mode REPL (`clj -M:mac-arm:dev:laser-show:repl:test-ui-headless`, `start-test!` only, rig file and add-ons in a temp folder). Rotation effect in effects cell A1, the effect chain editor open. Mouse press, drag and release events fired on the 280×280 dial from an `AnimationTimer`, one per pulse. Counters: `cljfx.renderer/perform-render` (count and time), `ci/draw-background!` (canvas draws), `ci/draw-interactive-canvas!` (`:draw` redraws), a watch on the context atom (writes, with a depth-2 diff for the paths), `preview/redraw-cell!`. Dev mode was switched with `System/setProperty "laser-show.dev"` and a fresh `start-test!`. The CPU profiles were taken with clj-async-profiler at a 200 µs interval over 100–200 writes, filtered to stacks under `perform_render`. Scratch scripts are in `/tmp/fpsprobe/`, outside the repo.
