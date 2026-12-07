# 04: views/ and css/: prebuilt-helper audit

Read at master a42821f7. Area: `src/laser_show/views/` (root, tabs, dialogs, components, preview.clj, visual_editors) and `src/laser_show/css/`. Read-only. The only thing I ran was one `clj -M:mac-arm -e` probe (below) and two core-semantics one-liners. Speed claims are *unverified* (no scorecard).

Hotness scale: **per point** (preview draw loops), **per refresh** (clock-view painters, about 60 Hz), **per drag event** (canvas redraws on mouse move), **per render** (cljfx component fns), **cold** (once).

## A. Bugs found while looking for `finite` misses (should-fix)

### A1. A saved zone-pattern `:rate` or `:offset` of `##Inf` (or any |x| ≥ 2^63, such as `1e19`) makes the zone pattern editor and the step grid throw while rendering. *Ran*
- `views/components/step_grid.clj:92-97` `beat-lines`: `(when (number? rate) (double rate))`, then `(pos? rate)` and `(== rate (Math/rint rate))`, all true for `##Inf`, then `(long rate)` throws `IllegalArgumentException: Value out of range for long`. Callers: `step_grid.clj:211`, `:369` (render).
- `views/components/zone_pattern_editor.clj:52-56` `number-text`: `(== x (Math/rint x))` is true for Inf, then `(str (long x))` throws. It is reached from `rate-words` (`:104`, which guards only with `number?`) through `steps-text` (`:98`), and from `every-text` (`:491-494`).
- Probe: `rate-words {:rate ##Inf}` and `{:rate 1e19}` throw; `beat-lines {:rate ##Inf}` and `{:rate 1.0 :offset 1e19}` throw. NaN doesn't throw: it gives "NaN steps a beat" and `{}`.
- Nothing in `state/` sanitizes `:rate` on Open (grep), and `open-sweep-test` checks ticks, not views.
- Fix: read with `cue-timing/finite` and bound the value before any `long` cast. For example `(when-let [r (cue-timing/finite rate)] (when (< (abs r) 1e6) ...))`, or keep `number-text` from casting when `(>= (abs x) 1e15)`. The spec range is -8..8 (`routing/zone_patterns.clj:86,104`), so a bound of 8 or 1e6 is the owner's call. Add a view-level test with `##Inf` and `1e19`.

### A2. `modulator_param_control.clj:610` `choice-value` throws for a static modulator value of `##Inf` or `1e19`. *Read* (same `long` cast semantics as A1, Ran)
- Current: `(max 0 (min (dec n) (long (Math/floor (+ (double s) 1e-9)))))`, with `s` from `reg/get-static-value` (a saved value) guarded by `number?`.
- Fix: clamp in double space first, then cast: `(long (Math/clamp (Math/floor (+ (double s) 1e-9)) 0.0 (double (dec n))))`. NaN goes to `(long NaN)` = 0, as today. Inf and huge values clamp instead of throwing.

### A3. `show_sync.clj:68` `beat-ms`: `(and (number? bpm) (pos? bpm))` lets a locked bpm of `##Inf` through. That gives a 0.0 ms beat, and the "±1 beat" nudge buttons are enabled with a step of 0. should-fix (small). *Read*
- Fix: `(when-let [b (cue-timing/tempo bpm)] (/ 60000.0 b))`. `cue-timing/tempo`'s docstring names exactly this source ("a show's lock"). Not equivalent for Inf, which becomes nil (the buttons are disabled): that is the intent.

## B. Hand-written equivalents of existing helpers

### B1. Hand-made finite checks: use `cue-timing/finite` or `cue-timing/tempo`. nit (should-fix where the value comes from a file). *Read*
| site | current | proposed |
|---|---|---|
| `views/toolbar.clj:113` `parse-bpm` | `(and (pos? bpm) (Double/isFinite bpm))` | `(cue-timing/tempo (parse-double (str/trim text)))`, equivalent |
| `parameter_controls.clj:261` `color-channel` | `(and (number? x) (Double/isFinite (double x)))` | `(if-let [x (cue-timing/finite x)] (Math/clamp x 0.0 1.0) 1.0)`, equivalent |
| `keyframe_modulator_panel.clj:119-121` | `(and kind (number? value) (Double/isFinite ...))`; `(if (number? min) min -9999)` | `finite` for value; also read `min` and `max` with `(or (cue-timing/finite min) -9999.0)`, because a NaN `:min` passes `number?` today and gives a NaN spinner bound |
| `zone_pattern_editor.clj:106,510`, `step_grid.clj:92-93` | `number?` on a saved `:rate`/`:offset` | see A1 |
| `modulator_param_control.clj:150` | `(if (number? current-value) ...)` | `(or (cue-timing/finite current-value) ...)` (NaN would reach the field) |

`events.helpers/finite-number?` is a third copy of the same predicate (already known). Views should standardize on `cue-timing/finite`, which two view files already require (`timeline_editor.clj`, `timeline/inspector.clj`).

### B2. `clock-view/fresh-tick` exists, but 3 painters hand-write it. nit, cleaner, **per refresh**. *Read*
- `step_grid.clj:227`, `zone_pattern_editor.clj:256`, `pattern_pads.clj:184`: `(when (and snapshot (not (show-time/stale? snapshot (System/nanoTime)))) (get-in snapshot ...))` becomes `(get-in (clock-view/fresh-tick snapshot) [...])`. Equivalent, because `get-in` of nil is nil.
- **Don't** swap `preview.clj:170`. It needs `stale?` as a boolean that is false for a nil snapshot ("No Preview", not "Show clock stalled"), so `(nil? (fresh-tick s))` is not equivalent.

### B3. Per-draw `Color/web` with hex literals while `css.canvas/color` (a cached, theme-sourced Color) exists. should-fix (it also breaks the AGENTS colour rule), faster by an unverified amount, **per drag event**. *Read*
- 70 calls inside draw fns: `rotate_canvas.clj` 12, `keyframe_timeline.clj` 14, `spatial_canvas.clj` 11, `scale_canvas.clj` 10, `curve_canvas.clj` 9, `safety_editor.clj` 9 (`:159-192`), `hue_shift_canvas.clj` 4, `hue_canvas.clj` 1. Each one parses a string on every redraw.
- Fix: `cc/color` (`css/canvas.clj:19`), or named `def`s in `css/canvas.clj` taken from `theme/semantic-colors`, as the timeline already does (`tl-*`). `step_grid.clj:239-240` already hoists its two colours to defs.

### B4. Element-returning `some #(when (= …) %)` and `(first (filter …))`: use `u/seek`. nit, cleaner, per render or drag. *Read*
- `zone_chips.clj:51`, `show_table.clj:82` (a JavaFX ObservableList, which `seek` takes through `seq`), `timeline_editor.clj:249`, `timeline_editor.clj:261`. Views already use `u/seek` in 13 places.
- Leave the value-returning `some` sites alone (`rig_strip.clj:564`, `group_matrix.clj:161`, `keyframe_timeline.clj:182`, `driver_fields.clj:47,49`, `vibes.clj:282`, `timeline_editor.clj:685,929`, `rekordbox_import.clj:128`). They return a projection, which `some` is for.

### B5. `(vec (map-indexed …))` and `(for [[i x] (map-indexed vector xs)] …)`: use `u/mapv-indexed` and `u/keepv-indexed`. nit, cleaner, per render. *Read*
- mapv-indexed: `tabs/vibes.clj:135`, `parameter_controls.clj:403`, `:475` (`(conj (vec (map-indexed …)) x)`), `djlink_settings.clj:72`, `addon_settings.clj:119`, `timeline/device_chain.clj:185`, `safety_editor.clj:347` (`(vec (for [[i rect] (map-indexed vector …)]))`).
- keepv-indexed: `show_table.clj:114`.
- So these two "unused" helpers have 8 natural callers here: keep them. No view site wants `filter-indexed`, `remove-indexed`, `filterv-indexed` or `removev-indexed`.

### B6. Index-of-first-match: `(first (keep-indexed #(when (pred %2) %1) xs))`. nit, cleaner. *Read*
- `tabs/vibes.clj:66`, `timeline/drop.clj:93`, `keyframe_timeline.clj:327`. These add to the known `index-of` copies (`vibes/library.clj:295`, `timeline/takes.clj:189`). The views need a predicate form: add `u/index-of-pred [pred coll]` (an eager loop, nil when not found) and have the two private `index-of`s call it.

### B7. `(into {} (map (juxt k v)) xs)`: use `u/map-into`, which is literally that code. nit. *Read*
- `dialogs/confirm.clj:31`, `group_matrix.clj:159`, `dialogs/add_projector_manual.clj:29`, `parameter_controls.clj:458` (`(juxt :id identity)` becomes `(u/map-into :id maps)`). `projectors.clj:566` and `spatial_canvas.clj:242…` already use it.
- `show_table.clj:56` `(into {} (map (fn [[c s]] [s c])) sort-keys)` becomes `(set/map-invert sort-keys)`. Equivalent, because the values are distinct.
- **Don't** swap `parameter_controls.clj:59` `(apply array-map (mapcat (juxt :key identity) …))`. It keeps key order; `map-into` gives a hash-map past 8 entries.

### B8. `(vec (concat …))`: use `u/concatv`. nit. *Read*
- `tabs/zones.clj:107`, `safety_editor.clj:265`, `zone_pattern_editor.clj:192`, `effect_parameter_editor.clj:49`. Equivalent: nil args are fine, since `cat` of nil adds nothing.
- `zone_pattern_editor.clj:289` `(vec (remove nil? children))` becomes `(filterv some? children)`, the idiom the area uses 41 times.

### B9. `u/assoc-some` for one real chain. nit. *Read*
- `dialogs/common.clj:147-151` (5 `cond->` assocs). The `some?` and truthy tests agree there: `resizable` false is kept by both, and the sizes are never false.
- The single-key `id (assoc :id id)` sites (about 12) are clearer as they are. `assoc-some` also allocates a varargs seq and partitions it, so don't spread it.

### B10. Clamps in views: `(max lo (min hi x))` at 14 sites. nit; per render or drag. *Read*
- Sites: `projectors.clj:373`, `vibe_rotation.clj:29`, `parameter_controls.clj:262`, `keyframe_timeline.clj:52,309,319`, `hue_canvas.clj:86`, `curve_canvas.clj:25,33,35`, `keyframe_modulator_panel.clj:122`, `modulator_param_control.clj:610`, `css/colors.clj:47-50` (4×), `safety_editor.clj:49` (`clamp1`).
- `u/clamp` is fine off the frame path, but it is **not** a drop-in when bounds can invert. For `hi < lo` and `x ≥ lo`, `u/clamp` returns `hi` and max/min returns `lo`. `hue_canvas.clj:86` and `keyframe_timeline.clj:52` compute `hi` from the canvas width, so a narrow canvas inverts them.
- `Math/clamp` **throws** when `min > max`, so don't use it at those two sites either.
- Safe swaps:
  - the 0..1 double clamps (`parameter_controls:262`, `curve_canvas:25,35`, `keyframe_timeline:309,319`): `effects.common/clamp-normalized` or `(Math/clamp x 0.0 1.0)`;
  - `safety_editor.clj:49` `clamp1`: `types/clamp-coord` (dragged coords are finite);
  - `css/colors.clj:47-50`: a local `(byte255 x)`.

## C. Preview (per point)

### C1. `preview.clj:70` private `clamp01` (`Math/max 0.0 (Math/min 1.0 v)`) is a copy (already known). Proposed: `(Math/clamp v 0.0 1.0)` inline, or `effects.common/clamp-normalized`. **Per point** (three calls per colour change in `draw-lines!` and `draw-dots!`). *Ran* (semantics)
- Equivalence: `Math/clamp` matches for NaN (NaN) and -0.0 (0.0), which I checked. `clamp-normalized` keeps -0.0 as -0.0, which `Color/color` accepts. In both cases `lit?` has already excluded non-finite values.
- Speed difference negligible, *unverified*.
- The type hints and primitive loops stay (deslop Keep).

### C2. `preview.clj:143` and `:208` both repeat `(if (vector? points) points (vec points))`. A one-line private `as-vector` would do; nit. **Per frame, per cell.** Otherwise the preview's loops are already eager and indexed, with nothing to change. *Read*

## D. Duplicate private view helpers (should become one)

| helper | copies | proposed owner | severity |
|---|---|---|---|
| `id-text` `(if (keyword? id) (name id) (str id))` | `tabs/zones.clj:31`, `rig_strip.clj:43`, `group_matrix.clj:25`, `rig_report.clj:118`, inline at `transform_advanced.clj:11`, `projectors.clj:118` (and `backend/streaming_engine.clj:645` outside the area). `zone_maps_panel.clj:23` is only `name` | one public fn in a views util ns, e.g. `views/components/ids.clj` | nit |
| ref as node-id text | `group_matrix.clj:17` `ref-text`, `preview.clj:339` `zone-id-text` (the same body, plus nil gives "master"); `zones.clj:43` already calls `group-matrix/ref-text` | the same ns. `zone-id-text` becomes `(if zone-id (ref-text zone-id) "master")` | nit |
| `parse-port` | identical in `projectors.clj:49` and `osc_settings.clj:39` | `commit_field.clj` or `events.helpers` | nit |
| `status-indicator` (dot) | `link_settings.clj:27`, `osc_settings.clj:23`, `midi_settings.clj:20` (hex literals, `:or {size 8}`), `rig_strip.clj:52` (css accessors, the right one) | `rig_strip/status-indicator` with one status→accessor map. This also clears 3 hex-literal colour-rule breaks and 3 `:or` defaults | should-fix |
| `set-text!` (set a label only when it changed) | `now_playing.clj:34` has it; written inline at `perform.clj:105`, `zone_map_pads.clj:47`, `vibe_rotation.clj:43`, `zone_pattern_editor.clj:259`, `step_grid.clj:277`, `pattern_pads.clj:187`, `timeline_editor.clj:720,722`, `preview.clj:292` (+ accessible text at `preview.clj:180,290`) | `clock-view/set-text!` (all of these are per-refresh painters) | nit |
| "A, B and C" list join | `rig_report.clj:127` (+ a possessive variant at `:35`); outside the area: `subs.clj:1894` `and-words`, `output/addons.clj:123`, `routing/zone_patterns.clj:359`, `events/handlers/zone_groups.clj:129`, `vibes/library.clj:564`, `events/safety_guard.clj:38` (safety stage: owner's call) | `u/and-list`. The copies differ: an empty list gives "", "nothing" or nil, and a single item comes back as itself (not `str`) in zone_groups and zone_patterns. Unify, with the empty case as an argument | nit |
| count + plural noun | `rig_report.clj:120` `count-text` and about 9 inline `(str n (if (= 1 n) " x" " xs"))`: `toolbar.clj:40`, `status_bar.clj:207`, `shows.clj:63`, `zone_pattern_editor.clj:343`, `load_warning.clj:54`, `djlink_settings.clj:21`, `step_grid.clj:399`, `rig_strip.clj:114`, `timeline/inspector.clj:366` (+ `routing/zone_patterns.clj:356` `laser-count`) | promote `count-text` to a shared text ns | nit |
| whole-number text `(if (== x (Math/rint x)) (str (long x)) …)` | `zone_pattern_editor.clj:52`, `load_warning.clj:98`, `modulator_param_control.clj:233` | one shared fn that is also safe for huge and Inf values (see A1) | should-fix (with A1) |
| `keys-text` | `zone_map_pads.clj:80`, `pattern_pads.clj:49` (they differ only in the empty hint) | `trigger-bank/bindings-text [bindings empty-hint]` | nit |
| canvas `draw-background` (black fill) | `curve_canvas.clj:59`, `rotate_canvas.clj:66`, `scale_canvas.clj:93` (identical); `keyframe_timeline.clj:59` differs only in the theme colour | `canvas_interaction.clj` (the editors' shared ns) | nit |
| handle/point ring (glow, fill, white stroke) | `rotate_canvas.clj:163`, `scale_canvas.clj:162`, `spatial_canvas.clj:112` `draw-point` | `ci/draw-handle! gc x y radius color hover? active?` | nit |
| nearest point within a threshold: `map` → `filter` → `sort-by :dist` → `first` | `keyframe_timeline.clj:218-226`, `curve_canvas.clj:172-186`, `spatial_canvas.clj:141-154`, `scale_canvas.clj:197-211` (`find-closest-handle`) | `ci/nearest-within [threshold dist-fn xs]` as one `reduce` (no sort). **Keep first-wins on ties**: `min-key` returns the *last* of equal minima (Ran), unlike `sort-by` then `first` | nit, per drag event |
| distance | `Math/sqrt (+ (Math/pow dx 2) (Math/pow dy 2))` at `curve_canvas.clj:179`, `spatial_canvas.clj:148`; the `(* dx dx)` form at `rotate_canvas.clj:193`, `scale_canvas.clj:205` | `Math/hypot`, or fold into `nearest-within` | nit |
| `cell-label` pass-through | `dialogs/common.clj:15` only calls `u/cell-label` (the deletion test). Callers: `status_bar.clj:101`, `vibes.clj:239`, `cell_trigger_editor.clj:41,90`, `zone_pattern_editor(dialog).clj:26`, `step_grid_editor.clj:34`. Outside the area, hand copies of `(str (char (+ 65 row)) (inc col))`: `subs.clj:2768`, `vibes/library.clj:475`, `events/handlers/input.clj:404` | delete `common/cell-label` and call `u/cell-label` | nit |

Component near-copies (not utils; I only list them): `rename-text-field` (`inline_edit.clj:22`, `list.clj:401`), `mtc-chip` (`tabs/shows.clj:67`, `timeline_editor.clj:772`, which differ in ids and tooltips), `idn-cells` (`projectors.clj:82`, `add_projector_manual.clj:44`; they commit differently, so leave them).

## E. Not worth changing / not equivalent
- `parameter_controls.clj:416,487`: `(into (subvec v 0 i) (subvec v (inc i)))` is already the fastest remove-at. `u/removev-indexed` would be slower and no clearer. (Separately, these `(fn [_] (send! …))` handlers capture `refs`/`ids`: a stale-closure candidate under docs/STALE_CLOSURES.md, outside this audit.)
- `midi_settings.clj:62-75` `parse-channel-filter`: `(filter (complement str/blank?))` could be `(remove str/blank?)` (nit). Swapping `Integer/parseInt` + try for `(keep parse-long)` is **not** equivalent: today one bad token makes the whole result nil.
- `group_matrix.clj:162` `(vec (mapcat (fn [r row] …) (range) rows))` has two colls, so `u/mapcatv` (one coll) doesn't fit.
- `gradient_cache.clj:35-37`, `hue_shift_canvas.clj:40-42`: `u/clamp` channel clamps become `clamp-normalized`. Cold (built once) and per drag; nit, only for the boxing and reflection of `Color/color` with Object args.
- `css/canvas.clj:27` and `css/colors.clj:155` `with-alpha` are not duplicates: one takes a Color, the other a hex string.
- Safety stage: none of my files are in it. `safety_editor.clj` (the view) is not listed there; its `clamp1` is covered in B10. `events/safety_guard.clj:38` `names-text` (an and-list copy): owner's call.

## Helpers to add, move or delete
- **Add** `u/index-of-pred [pred coll]` (B6). The `index-of` copies in vibes/library and timeline/takes would call it.
- **Add** `u/and-list` (D) and a shared `count-text` (D): `common/util` or a new `common/text` ns.
- **Add** to `views/components/visual_editors/canvas_interaction.clj`: `draw-background!`, `draw-handle!`, `nearest-within` (D).
- **Add** a views id ns with `id-text` and `ref-text`. Move `group-matrix/ref-text` there (D).
- **Add or move** `clock-view/set-text!` (move it from `now_playing.clj:34`), and use `clock-view/fresh-tick` where it applies (B2).
- **Move** `parse-port` to one place. **Fold** the three dot `status-indicator`s into `rig_strip`'s.
- **Delete** `dialogs/common/cell-label` (a pass-through) and preview's `clamp01` (C1).
- **Keep** `u/mapv-indexed` and `u/keepv-indexed` (8 callers wanted here) and `u/concatv` (4 sites). Views offer no callers for `filter-indexed`, `remove-indexed`, `filterv-indexed`, `removev-indexed`, `removev`, `mapcatv`, `consv`, `filter-keys`, `filter-vals`, `merge-in` or `exception->map`.

## Count of sites per pattern
| pattern | sites |
|---|---|
| bad saved number reaches `long` and throws in render (A1, A2) | 4 fns (step_grid beat-lines, zone_pattern_editor number-text via rate-words and every-text, modulator choice-value) |
| `number?`/`pos?` guard on a tempo or file value (A3, B1) | 8 |
| hand-written `fresh-tick` (B2) | 3 |
| `Color/web` per draw (B3) | 70 in 8 files |
| element `some #(when …)` / `first filter` → `u/seek` (B4) | 4 |
| `vec map-indexed` / `for map-indexed` / `vec keep-indexed` (B5) | 8 |
| first-index `keep-indexed` (B6) | 3 |
| `into {} (map (juxt …))` → `u/map-into` / `map-invert` (B7) | 5 |
| `vec concat` → `u/concatv`; `vec remove nil?` (B8) | 4 + 1 |
| `cond->` assoc chain → `assoc-some` (B9) | 1 |
| `(max lo (min hi x))` clamps (B10) | 14 (2 must stay max/min or keep a guard: inverted bounds) |
| preview `clamp01` / repeated `vec` coercion (C) | 1 + 2 |
| `id-text` copies (D) | 6 (+1 outside) |
| `set-text!` inline (D) | 11 |
| and-list copies (D) | 2 in area + 6 outside |
| plural count inline (D) | 10 (+1 outside) |
| canvas background / handle / nearest / distance copies (D) | 3 / 3 / 4 / 4 |
| status-indicator copies (D) | 4 |
| `parse-port` copies (D) | 2 |
| `cell-label` pass-through callers (D) | 6 (+3 hand copies outside) |
