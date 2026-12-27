# Automation Editor & Keyframe-to-Automation Conversion

**Status:** Proposed (2026-12-26)   **Last verified against:** `b2f52c0ac`
**Depends on:** none   **Supersedes:** none   **Related findings:** none (reviewed `plans/2026-12-22-improvement-review/01-views-ui.md`, `02-events-state.md`, `03-animation-effects.md`; no duplicate open items on cue-import conversion or envelope curve playback)

## Start here
This plan makes importing a grid cue with keyframe effects convert those time-based keyframe modulators into native timeline `:automation` envelopes, and closes the two automation-editor gaps that would otherwise make converted envelopes play differently or stay uneditable:
- **P0:** Make `param-curves/apply-curve` evaluate `:exp-decay`, `:exp-grow`, and `:ease-in-out` shapes (today kept on disk by `normal-point` but played/drawn as straight lines).
- **P1:** Add a pure keyframe-to-automation converter and run it on both cue-import paths (`:shows/new-from-cue` and `:timeline/add-grid-cue-to-track`).
- **P2:** Make `envelope-of`, `update-fx-curve`, `with-envelope-row`, and `device-chain` reach effects inside `:group` clips and effect groups so envelopes created by `:timeline/add-grid-cue-to-track` (or nested in converted cues) can be viewed and edited like any other automation lane.
- **P3 (optional follow-up):** Add a manual "Convert Keyframes to Automation" action in the timeline device chain for effects that already live in a show or had keyframes re-enabled later.

Next is the owner answering decisions **D1–D5** at the bottom of this plan. Once answered, commit the approved plan and begin P0.

## Decisions for the owner

- **D1. Looping keyframes on import:** A grid cue's keyframe animation can loop forever over its period (e.g. 4 beats), while a timeline clip has a fixed length (16 beats for New Show from Cue, 4 beats for Add Grid Cue to Track).
  - ★ Repeat the keyframes to fill the clip's duration (plus the closing point at the clip edge), so it plays and looks the same across the whole clip with normal editable points.
  - Convert only the first cycle `[0, period]` (holds the last value after). *Cost:* a 4-beat loop on a 16-beat clip stops moving after beat 4.
  - Leave `:loop` keyframes unconverted. *Cost:* most real grid cues wouldn't convert.
  - *Blocks:* P1 conversion algorithm.

- **D2. Partial or non-convertible modulators:** One `:keyframe-modulator` can animate several parameters at once, or use a spatial driver (`:point-index`, `:pos-x`, `:pos-y`, `:radial`) or a pulse restart (`:restart-on` other than `nil`/`:own`) that has no single timeline curve.
  - ★ Convert every automatable time-based parameter into an `:automation` envelope and drop only those converted keys from `:keyframe-modulator` (deleting `:keyframe-modulator` when no animated keys remain); leave spatial and pulse-restarted modulators untouched, and show a brief notice naming what couldn't be converted. *Why:* nothing silently changes look on stage, and everything that fits on a timeline becomes editable immediately.
  - Convert an effect only when *all* its keyframe parameters convert (all-or-nothing per effect). *Cost:* one non-automatable parameter blocks editing the others.
  - Drop unconverted keyframe parameters during conversion. *Cost:* changes how the imported cue looks on stage.
  - *Blocks:* P1 conversion algorithm.

- **D3. Keyframes timed in `:seconds`:** Keyframes can use `:time-unit :seconds`, while timeline automation envelopes are always in beats.
  - ★ Convert using the cue/show BPM at import time (`period-beats = period-sec * bpm / 60`), and note it in the import notice. *Why:* matches how the cue plays right now at the current tempo.
  - Leave `:seconds` keyframes unconverted. *Cost:* users importing a seconds-timed cue stay in keyframe mode.
  - *Blocks:* P1 conversion algorithm.

- **D4. Editing converted envelopes inside group clips & effect groups:** Dragging a grid cue onto a track wraps it in a `:group` clip, and converted cues can contain effect groups; today the timeline automation editor only opens top-level effects of non-group clips.
  - ★ Yes — extend `envelope-of`, `update-fx-curve`, `param-recording`, and `device-chain` so the Automate menu and envelope lanes work for effects inside `:group` clips and effect groups. *Why:* without this, converted envelopes from "Add Grid Cue to Track" would play on stage with no way to edit them on the timeline.
  - No — keep `envelope-of` flat and only convert keyframes on "New Show from Cue" (top-level items) for now. *Cost:* "Add Grid Cue to Track" stays in keyframe mode instead of automation lanes.
  - *Blocks:* P2 editor support and whether P1 hooks `:timeline/add-grid-cue-to-track`.

- **D5. Keyframe curve shapes (`:exp-decay`, `:exp-grow`, `:ease-in-out`):** Automation points already keep those three shape names when saved, but today they play and draw as straight lines.
  - ★ Evaluate them directly in `param-curves/apply-curve` (zero-allocation, matching `interpolation/interpolation-fns`) so curves stay compact (one point per keyframe) and both playback and drawing match the original keyframe exactly. *Why:* cleanest data, exact match, fewest points to edit.
  - Bake curved segments into many straight points via `param-curves/thin`. *Cost:* clutters the lane with dozens of points that are hard to drag.
  - *Blocks:* P0 curve playback and drawing.

Reply **all ★**, or name the ids you'd change.

---

## 1. Current behaviour (`file:line`)

### Cue-to-timeline import paths
There are two paths where a grid cue enters a timeline show:
1. **"New Show from Cue"**: `src/laser_show/views/dialogs/cue_chain_editor.clj:350` dispatches `:shows/new-from-cue`, handled at `src/laser_show/events/handlers/shows.clj:553` → `handle-new-from-cue` (`shows.clj:81`) → `cue->show` (`shows.clj:66`) → `model/convert-to-timeline` (`src/laser_show/timeline/model.clj:496`). It copies items with `chains/fresh-ids`, assigns `:timeline/start 0.0` and `:timeline/duration conversion-length` (`16.0`, `model.clj:135`) to untimed items, sets `:loop {:enabled? true :start 0.0 :duration 16.0}`, and leaves every effect's `:keyframe-modulator` intact.
2. **"Add Grid Cue to Track"**: `src/laser_show/views/components/visual_editors/timeline/browser.clj:47` (click/double-click) and `src/laser_show/views/components/visual_editors/timeline/drop.clj:75` (drag-drop) dispatch `:timeline/add-grid-cue-to-track`, handled at `src/laser_show/events/handlers/timeline.clj:744` → `handle-add-grid-cue-to-track` (`timeline.clj:363`). It wraps `(chains/deep-copy-items (vec (:items grid-cue [])))` in a `:type :group` clip with `:timeline/duration model/default-clip-length` (`4.0`, `model.clj:133`), and leaves every child item's and effect's `:keyframe-modulator` intact.

### Keyframe evaluation
- `src/laser_show/animation/keyframes.clj:19` defines `default-config` (`:driver :time`, `:period 4.0`, `:time-unit :beats`, `:loop-mode :loop`, `:edge-behavior :clamp`, `:normalize? true`, `:repeats 1.0`, `:scroll 0.0`).
- `keyframes/eval-keyframe` (`keyframes.clj:250`) reads `get-keyframe-position` (time in `0..1` via `calculate-time-position` at `keyframes.clj:99` for `:driver :time`), sorts keyframes stably by `:position`, picks surrounding keyframes with `find-surrounding-keyframes-clamped` (`keyframes.clj:222`) for `:edge-behavior :clamp` or `find-surrounding-keyframes` (`keyframes.clj:194`) for `:wrap`, and interpolates with `interp/interpolate-params` (`src/laser_show/animation/interpolation.clj:44`).
- `interpolation/interpolation-fns` (`interpolation.clj:15`) defines 5 modes: `:linear`, `:exp-decay` (`1 - (1 - t)^2.5`), `:exp-grow` (`t^2.5`), `:ease-in-out` (piecewise power `2.5`), and `:step` (`(if (>= t 1.0) 1.0 0.0)`).

### Automation envelopes & curve playback
- `timeline/automation.clj:28` (`normal-point`) already preserves `:step`, any key of `interpolation/interpolation-fns`, and finite numeric tension in `-1..1` as the 3rd element of `[beat v shape]`.
- `src/laser_show/animation/param_curves.clj:30` (`apply-curve`) only handles `:step` and finite numeric tension; `:exp-decay`, `:exp-grow`, and `:ease-in-out` fall through to linear `t`. `docs/RECORDED_SHOWS.md` C-4.1 documents this current behaviour.
- `src/laser_show/views/components/visual_editors/timeline/draw.clj:206` (`curved-xys`) already delegates non-`:step` shapes to `curves/apply-curve` (`draw.clj:225`), so drawing and playback share one function.
- `src/laser_show/views/components/visual_editors/timeline/gesture.clj:133` computes `base-tension` as `0.0` when Alt-dragging a segment whose shape is a keyword; dragging replaces the shape with a numeric tension.
- `param_curves.clj:210` (`onward`) handles tension bends mid-segment by calling `rest-of-bend` (which samples `value-at`) whenever `shape` is non-nil, not `:step`, and not starting at `beat`.

### Envelope reach & device chain
- **Playback already supports group clip children and effect groups:** `src/laser_show/services/frame_service.clj:269` (`render-item-tree-by-zone`, `:group` branch at `:290`) passes the top-level clip's `timing-ctx` (holding `:clip-own-beats` from `playback/clip-timing-ctx` at `src/laser_show/timeline/playback.clj:49`) into every child item. `src/laser_show/animation/effects.clj:169` (`automated`) evaluates `:automation` against `:clip-own-beats` and lets it win over `:keyframe-modulator` unless overridden in `:automation-off`.
- **Editor lookups stop at top-level effects of top-level clips:**
  - `timeline/automation.clj:173` (`envelope-of`) searches only `(:effects clip)` on a top-level item.
  - `timeline/model.clj:860` (`update-fx-curve`) recurses into effect groups (`chains/group?`), and `set-envelope` (`model.clj:875`) only updates `(:effects clip)` of the matching top-level clip — neither walks a `:group` clip's child `:items`.
  - `src/laser_show/timeline/layout.clj:202` (`with-envelope-row`) uses `automation/envelope-of`.
  - `src/laser_show/views/components/visual_editors/timeline/device_chain.clj:130` displays `"An effect group from a converted cue. Edit it in the Cue Chain Editor."` for effect groups, and shows no effects for a `:group` clip whose effects live on its child `:items`.
  - `timeline/automation.clj:598` (`automated-keys`) and `timeline/automation.clj:115` (`effects-in`) already recurse into both effect groups and `:group` clip children.

### Other note
- `events/handlers/keyframe.clj:262` (`handle-set-edge-behavior`) edits `:edge-behavior`, which `keyframes/eval-keyframe` reads, though `keyframe_modulator_panel.clj:370` only renders the edge-behavior selector for spatial drivers (time-based modulators use `:default-config`'s `:clamp` unless edited in data). The converter must still respect both `:clamp` and `:wrap` so imported cues play identically.

## 2. Root cause
1. Neither cue-import path (`cue->show`, `handle-add-grid-cue-to-track`) converts `:keyframe-modulator` maps into `:automation` envelopes.
2. `param-curves/apply-curve` ignores the three curved interpolation keywords (`:exp-decay`, `:exp-grow`, `:ease-in-out`) that `timeline/automation.clj` already allows, so naively copying keyframe interpolation keywords into `:automation` produces straight lines instead of the cue's curves.
3. `automation/envelope-of`, `model/set-envelope`, and `device-chain` only see top-level effects of top-level clips, whereas `frame_service` and `effects/automated` already run envelopes inside `:group` clips and effect groups.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `laser-show.animation.interpolation/apply-interpolation` (`interpolation.clj:32`) | Reused by `param-curves/apply-curve` for `:exp-decay`, `:exp-grow`, `:ease-in-out` (zero-alloc `IFn$DD` primitive call) |
| `laser-show.animation.param-curves/unscaled` (`param_curves.clj:97`) | Converts keyframe raw values into normalized `0..1` envelope values for `:float`, `:int`, `:boolean`, `:choice` |
| `laser-show.animation.effects/automatable-specs` (`effects.clj:116`) | Decides which parameters of an effect can become `:automation` envelopes (excludes zone-stage effects) |
| `laser-show.animation.keyframes/setting` (`keyframes.clj:46`) | Reads `:period`, `:time-unit`, `:loop-mode`, `:edge-behavior` with `default-config` validation |
| `laser-show.timeline.automation/normal-envelope` (`automation.clj:55`) | Guarantees converted envelopes satisfy C-4.5 normal form |
| `laser-show.timeline.automation/map-effects` (`automation.clj:105`) | Recursively walks both effect groups and `:group` clip children during conversion |
| `laser-show.timeline.playback/cue-bpm` (`playback.clj:19`) | Provides the BPM for converting `:time-unit :seconds` modulators |
| `laser-show.views.components.visual_editors.timeline.draw/curved-xys` (`draw.clj:206`) | Already calls `curves/apply-curve`; automatically renders the three curved shapes once P0 lands |
| `laser-show.common.notice/show-notice` | Reports unconverted spatial/pulse-restarted/seconds-timed modulators after import |

No NEW namespace is needed. Conversion helpers fit cleanly in `laser-show.timeline.automation` (which already owns envelope shape, normalization, and effect-tree traversal).

## 4. Changes per namespace
- `laser-show.animation.param-curves` (existing, `src/laser_show/animation/param_curves.clj:30`):
  - Extend `apply-curve` to delegate keyword shapes present in `interpolation/interpolation-fns` to `interpolation/apply-interpolation` (`IFn$DD` primitive call, zero allocation). Keep `:step` returning `0.0` (matching C-4.1: holds segment start until next point; note `interpolation/interpolation-fns :step` returns `1.0` at `t >= 1.0`, so `:step` stays handled first).
  - Verify `onward` (`param_curves.clj:210`) preserves curved keyword segments by taking the `rest-of-bend` branch when cutting mid-segment (already true because `(= :step shape)` is false for those keywords).
- `laser-show.timeline.automation` (existing, `src/laser_show/timeline/automation.clj`):
  - **NEW public fn** `convert-keyframe-effect [fx duration bpm]`: returns `{:effect fx' :converted #{param-key ...} :skipped [{:reason kw :param-key k?}]}` for one effect instance. Leaves non-convertible modulators untouched; merges converted envelopes into `(:automation fx')` without overwriting an existing envelope for the same key; drops converted keys from each keyframe's `:params`; deletes `:keyframe-modulator` and copies keyframe 0's converted static values into `:params` when no animated keys remain (so fallback/override matches the cue's initial look).
  - **NEW public fn** `convert-keyframes-in-item [item duration bpm]`: applies `convert-keyframe-effect` over an item's effect tree and child `:items` via `map-effects` (`automation.clj:105`), returning `{:item item' :converted-count n :skipped [...]}`.
  - Extend `envelope-of` (`automation.clj:173`): search the top-level clip's `:effects` (recursing into effect groups) and, if not found, its descendant `:items` (for `:group` clips), returning `{:clip top-level-clip :effect fx :spec spec}`. The `:clip` returned is always the **top-level** clip, because `frame_service` evaluates child envelopes at the top-level clip's `:clip-own-beats` and `envelope-window` is the top-level clip's window.
- `laser-show.timeline.model` (existing, `src/laser_show/timeline/model.clj`):
  - Extend `set-envelope` (`model.clj:875`) and `update-fx-curve` (`model.clj:860`) so updating an envelope inside a `:group` clip's child `:items` works (add a small helper that walks child `:items` as well as effect groups, mirroring `automation/map-effects`).
  - Keep `convert-to-timeline` (`model.clj:496`) pure and backward-compatible with callers passing no BPM; accept an optional 3rd arity `[cue-chain names {:keys [bpm convert-keyframes?]}]` that calls `automation/convert-keyframes-in-item` on each item using its assigned `:timeline/duration` (`conversion-length` for untimed items).
  - (P3 optional) Add `:convert-keyframes` to `op-types` (`model.clj:1162`) and `op-label` (`model.clj:1261`).
- `laser-show.events.handlers.shows` (existing, `src/laser_show/events/handlers/shows.clj:66`):
  - In `cue->show`, pass `{:bpm (playback/cue-bpm cue (ex/bpm state)) :convert-keyframes? true}` to `model/convert-to-timeline`. If any modulators were skipped or converted from `:seconds`, return a notice via `notice/show-notice`.
- `laser-show.events.handlers.timeline` (existing, `src/laser_show/events/handlers/timeline.clj:363`):
  - In `handle-add-grid-cue-to-track`, run `automation/convert-keyframes-in-item` on the newly created `:group` clip with `dur` (`model/default-clip-length`) and `(playback/cue-bpm cue (ex/bpm state))`. If any modulators were skipped or converted from `:seconds`, attach a notice via `notice/show-notice`.
- `laser-show.views.components.visual_editors.timeline.device-chain` (existing, `src/laser_show/views/components/visual_editors/timeline/device_chain.clj:81`):
  - (P2) For a `:group` clip or an effect containing `chains/group?`, list its nested leaf effects with their Automate menu targeting the top-level clip id and leaf `effect-instance-id`, so converted envelopes inside imported grid-cue clips and effect groups are visible and editable. Keep card remove/move buttons operating safely on the level they belong to (or read-only reorder for nested group-clip effects in P2).
- `laser-show.views.components.visual_editors.timeline.gesture` (existing, `src/laser_show/views/components/visual_editors/timeline/gesture.clj:133`):
  - No behaviour break; Alt-dragging a keyword-shaped segment continues to bend it from `0.0` to a numeric tension. (Optional polish: double-clicking resets to linear by removing the shape, already handled via `:tension 0.0`.)
- `laser-show.timeline.param-recording` (existing, `src/laser_show/timeline/param_recording.clj:16`):
  - No change required for P0–P1; if P2 enables editing nested effects, note `show-effects` stays top-level unless recording into group clips is requested separately.
- `docs/RECORDED_SHOWS.md` (existing, C-4.1):
  - Update the sentence stating `interpolation/interpolation-fns` keys play straight; document that `:exp-decay`, `:exp-grow`, and `:ease-in-out` play and draw using their exact curves (`interpolation/apply-interpolation`), and `:step` holds the segment start.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:chains :shows id :items ... :effects ... :automation param-key]` | Document (saved + undo) | `:shows/new-from-cue` (`shows.clj:553`), `:timeline/add-grid-cue-to-track` (`timeline.clj:744`), `:timeline/apply-op` (`:set-envelope`) | Yes (one undo step per import or edit) |
| `[:chains :shows id :items ... :effects ... :keyframe-modulator]` | Document (saved + undo) | Removed or trimmed of converted keys by the same import handlers | Yes (same undo step) |
| `[:chains :shows id :items ... :effects ... :params param-key]` | Document (saved + undo) | Set to kf 0's converted value when `:keyframe-modulator` is fully converted and removed | Yes (same undo step) |
| `[:ui :timeline-editor show-id :automation-edit]` | UI state (session only) | `:timeline/edit-envelope` (`events/handlers/timeline/automation.clj:142`); consumed by `layout/with-envelope-row` (`layout.clj:202`) | No |
| Notice banner | UI state (session only) | `notice/show-notice` on import when modulators are skipped or converted from `:seconds` | No |

No new runtime atoms, no new saved keys, no new state paths.

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:shows/new-from-cue` | Yes (`shows.clj:553`) | `cue_chain_editor.clj:350` | Pure handler; returns `:state`, `:dispatch` (`:ui/open-dialog`), `:history/description`, optional notice `:dispatch-later` |
| `:timeline/add-grid-cue-to-track` | Yes (`timeline.clj:744`) | `browser.clj:47`, `drop.clj:75` | Pure handler; returns `:state`, `:history/description`, optional notice `:dispatch-later` |
| `:timeline/edit-envelope` | Yes (`events/handlers/timeline/automation.clj:142`) | `device_chain.clj:41` | Pure handler |
| `:timeline/apply-op` (`:set-envelope`) | Yes (`timeline.clj:744`) | `gesture.clj`, `device_chain.clj:22` | Pure handler |
| `:notice` effect (`notice/show-notice`) | Yes | Returned by `shows.clj` / `timeline.clj` | Uses existing `:dispatch-later` in `events/core.clj` |

No new effect keys in `events/core.clj`.

## 7. Data examples and invariants

### Conversion algorithm (`automation/convert-keyframe-effect`)
Given an effect `fx`, clip duration `dur` (double, `> 0`), and `bpm` (finite positive double or nil):
1. Skip (return unchanged, no `:skipped` entry) if `:keyframe-modulator` is absent or `:enabled?` is false or `:keyframes` is empty.
2. Check modulator eligibility:
   - `(keyframes/spatial-driver? (:driver km))` → skip whole modulator, `:skipped [{:reason :spatial-driver}]`.
   - `(and (:restart-on km) (not= :own (:restart-on km)))` → skip whole modulator, `:skipped [{:reason :pulse-restart}]`.
   - `(= :seconds (kf/setting km :time-unit))`: if `bpm` is finite & positive, `period = (* (double (kf/setting km :period)) (/ (double bpm) 60.0))` and record `{:reason :converted-from-seconds}` notice info; else skip whole modulator `{:reason :unknown-bpm}`.
   - Otherwise `period = (double (kf/setting km :period))`.
3. Sort keyframes stably by `(Math/clamp (double (:position kf)) 0.0 1.0)`.
4. Collect candidate param keys from keyframes' `:params`. For each `k`:
   - If `k` is not in `(effects/automatable-specs (:effect-id fx))` → record `{:reason :non-automatable :param-key k}`, leave `k` in `:keyframe-modulator`.
   - If `(seq (get-in fx [:automation k]))` already exists → record `{:reason :already-automated :param-key k}`, leave `k` alone.
   - Otherwise build envelope points for `k` over `[0.0, dur]`:
     - Raw value at kf `i` carries forward the previous value when omitted (matching `interpolation/interpolate-params`, `interpolation.clj:50`), else `(:default spec)`.
     - Normalize via `curves/unscaled`.
     - Shape on point `i` is omitted when `(:interpolation kf)` is `nil` or `:linear`, else kept (`:exp-decay`, `:exp-grow`, `:ease-in-out`, `:step`).
     - **`:loop-mode :once`:**
       - For `:edge-behavior :clamp`: emit `[(p_i * period) v_i shape_i]` for each kf `i` (last point has no shape; `value-at` holds before first and after last).
       - For `:edge-behavior :wrap`: if `p_0 > 0.0` or `p_{n-1} < 1.0`, emit `[0.0 v_wrap0 shape_last]` before and `[period v_wrap0]` after so the wrapped edge matches `eval-keyframe` across `[0, period]`.
     - **`:loop-mode :loop`:**
       - Emit cycles `c = 0, 1, ...` while `(* c period) < dur` (stopping after the cycle whose end reaches or passes `dur` — if `dur` falls strictly inside a cycle, keep the closing point of that segment so curved segments keep their exact `t` when `value-at` evaluates inside `[0, dur]`).
       - For `:edge-behavior :wrap`: the last kf of cycle `c` keeps its shape toward the first kf of cycle `c+1`. If `p_0 == 0.0` and `p_{n-1} == 1.0`, the two points share beat `(c+1) * period`, forming a jump just like `eval-keyframe`.
       - For `:edge-behavior :clamp`: emit the hold across `[p_{n-1}, 1.0]` and `[0.0, p_0]` using `:step` when `p_{n-1} < 1.0` or `p_0 > 0.0` and `v_{n-1} != v_0`, so the curve never interpolates across the clamp boundary.
5. Pass the resulting envelope through `normal-envelope`.
6. Update `fx`:
   - Dissoc converted keys from each keyframe's `:params`.
   - If no keyframe has any remaining `:params` key (or no non-automatable animated keys remain), dissoc `:keyframe-modulator` and merge kf 0's converted static values into `:params`.

### Input → output examples
| # | Input | Output (`:automation` / `:keyframe-modulator`) |
|---|---|---|
| 1 | `:scale`, `dur 8.0`, `:period 4.0`, `:loop-mode :once`, `:edge-behavior :clamp`, kf0 `{:position 0.0 :params {:x-scale 1.0} :interpolation :ease-in-out}`, kf1 `{:position 1.0 :params {:x-scale 3.0} :interpolation :linear}` (`:x-scale` range `-5..5`) | `:automation {:x-scale [[0.0 0.6 :ease-in-out] [4.0 0.8]]}`, `:keyframe-modulator` removed, `:params {:x-scale 1.0}` |
| 2 | Same kf, `:loop-mode :loop`, `dur 8.0`, `:period 4.0`, `:edge-behavior :clamp` | `:automation {:x-scale [[0.0 0.6 :ease-in-out] [4.0 0.8] [4.0 0.6 :ease-in-out] [8.0 0.8]]}`, `:keyframe-modulator` removed |
| 3 | Same kf, `:time-unit :seconds`, `:period 2.0`, `bpm 120.0` (`period = 4.0 beats`), `:loop-mode :once` | `:automation {:x-scale [[0.0 0.6 :ease-in-out] [4.0 0.8]]}`, `:skipped [{:reason :converted-from-seconds}]` |
| 4 | `:driver :pos-x` (spatial) | Unchanged `:keyframe-modulator`, `:automation` nil, `:skipped [{:reason :spatial-driver}]` |
| 5 | `:driver :time`, `:restart-on :hit` (pulse-restarted) | Unchanged `:keyframe-modulator`, `:automation` nil, `:skipped [{:reason :pulse-restart}]` |
| 6 | `:driver :time`, `:period 4.0`, `:loop-mode :once`, kfs with `:x-scale` (automatable) and `:label` (non-automatable text) | `:automation {:x-scale [[0.0 ...]]}`, `:keyframe-modulator` kept with only `:label` in each keyframe's `:params`, `:skipped [{:reason :non-automatable :param-key :label}]` |

### Invariants
1. **Stage equivalence:** For every convertible `(fx, k)` and every beat `b` in `[0, dur)` away from exact wrap jumps, `(curves/scaled (curves/value-at (get-in fx' [:automation k]) b) spec)` equals the `k` value returned by `(kf/eval-keyframe km ctx)` within `1e-9` (or exact for `:boolean`/`:choice`/`:int`/`:step`).
2. **Normal form:** Every converted `:automation` map satisfies `(identical? env (automation/normal-envelope env))`.
3. **Never clobbers existing automation:** If `fx` already has points for `[:automation k]`, conversion leaves `[:automation k]` untouched.
4. **Never drops non-convertible behaviour:** Spatial drivers, pulse-restarted modulators, and non-automatable parameters are preserved intact.
5. **Idempotent:** Running `convert-keyframe-effect` a second time on its own output produces the same effect with zero converted keys.
6. **Zero allocation in `apply-curve`:** `param-curves/apply-curve` performs no heap allocation for `:linear`, `:step`, `:exp-decay`, `:exp-grow`, `:ease-in-out`, or finite numeric tension (per-frame render path, 60 Hz; allocation *unverified* until scorecard check in P0).

## 8. Tests (named test vars + fixtures)

### P0: Curved shapes in `param-curves`
- `laser-show.animation.param-curves-test/apply-curve-interpolation-modes-test`: asserts `curves/apply-curve` matches `interp/apply-interpolation` for `:linear`, `:exp-decay`, `:exp-grow`, `:ease-in-out` at `t` in `[0.0 0.25 0.5 0.75 1.0]`, and returns `0.0` for `:step`.
- `laser-show.animation.param-curves-test/onward-preserves-curved-keyword-segment-test`: asserts `curves/onward` cutting mid-segment of `:ease-in-out`, `:exp-decay`, `:exp-grow` stays within `curves/thin-epsilon` of `curves/value-at`.
- Existing pins must stay green: `laser-show.services.frame-service-test/recorded-show-automated-frames-golden-test`, `laser-show.state.persistent-test/recorded-show-round-trips-test`, `laser-show.timeline.automation-test/normal-envelope-test`.

### P1: Keyframe-to-automation converter & import hooks
- `laser-show.timeline.automation-test/convert-keyframe-once-clamp-test` (example 1, plus `:boolean`, `:choice`, `:int`, `:step`, and omitted param carry-forward).
- `laser-show.timeline.automation-test/convert-keyframe-loop-clamp-and-wrap-test` (example 2, plus non-0/1 positions verifying `:clamp` holds with `:step` and `:wrap` interpolates across boundary).
- `laser-show.timeline.automation-test/convert-keyframe-seconds-with-bpm-test` (example 3, and nil/zero BPM skip).
- `laser-show.timeline.automation-test/convert-keyframe-skips-spatial-and-pulse-test` (examples 4 & 5).
- `laser-show.timeline.automation-test/convert-keyframe-partial-params-test` (example 6) and existing `:automation` preservation.
- `laser-show.timeline.automation-test/convert-keyframe-matches-eval-keyframe-test`: samples 100 beats across `[0, dur)` comparing `curves/scaled` of converted envelope vs `kf/eval-keyframe` (tolerance `1e-9`).
- `laser-show.events.shows-handlers-test/new-from-cue-converts-keyframes-test`: dispatches `:shows/new-from-cue` on a grid cue with a `:scale` keyframe modulator, checks `:automation` exists and `:keyframe-modulator` is removed (and a second case with a spatial modulator kept + notice emitted).
- `laser-show.events.timeline-handlers-test/add-grid-cue-converts-keyframes-test`: dispatches `:timeline/add-grid-cue-to-track` on a grid cue with keyframes, checks child items' effects have `:automation` and no `:keyframe-modulator`.

### P2: Group clip & effect group envelope editing
- `laser-show.timeline.automation-test/envelope-of-reaches-group-clip-and-effect-group-test`: verifies `envelope-of` returns the top-level `:clip` and nested `:effect` for both a `:group` clip child and an effect group.
- `laser-show.timeline.model-test/set-envelope-updates-nested-group-effect-test`: applies `:set-envelope` (`:add`, `:move`, `:curve`) to an effect inside a `:group` clip child and verifies normalization and value update.
- `laser-show.ui-test.timeline-automation-test/edit-converted-grid-cue-envelope-test` (TestFX, headless, no hardware): imports a grid cue with keyframes onto a track, selects the clip, opens its Automate menu from `#timeline-device-chain`, verifies the envelope row opens and accepts a point edit with `ui/wait-for!`.

### Verification checks at integration
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`
- `clj -M:<platform>:reflection` (zero new reflections in `animation/`, `timeline/`, `views/`)
- `clj -M:<platform>:test` (targeted namespaces during lanes; full suite + headless TestFX UI suite once at land)
- Contact sheet check (`laser-show.test-support.contact-sheet`) comparing a keyframe-modulated grid cue frame before conversion vs its converted timeline show frames after conversion at beats `0, 1, 2, 3, 4`.
- Speed check: `clj -M:<platform>:test scorecard` before/after P0 if any allocation concern arises on `apply-curve`.

## 9. Out of scope / alternatives considered
- **Out of scope:**
  - Converting per-param LFO/audio/random modulators (`:sin`, `:tri`, `:random`, etc.) — only `:keyframe-modulator` is in scope.
  - Converting spatial keyframes (`:point-index`, `:pos-x`, `:pos-y`, `:radial`) — they vary per point within a frame, not over time.
  - Converting pulse-restarted keyframes (`:restart-on` other than `nil`/`:own`) — they depend on live trigger instants.
  - Auto-converting keyframes on existing saved shows on open (no silent document mutation).
  - Adding a curve-shape dropdown (to switch between `:ease-in-out`, `:exp-decay`, `:exp-grow`, `:step`, tension) on individual automation points — separate UI enhancement once P0 lands.
- **Alternatives considered:**
  - *Bake curved keyframe segments into straight RDP-thinned points instead of extending `apply-curve`.* Rejected (D5 ★) because `normal-point` already stores the exact keywords, baking explodes point count and hurts editability, and extending `apply-curve` makes `draw.clj` match automatically.
  - *Keep `:keyframe-modulator` enabled alongside `:automation`.* Rejected because it confuses the UI (both editors show active state) and surprises users who clear or override the envelope expecting a static value.
  - *Flatten a grid cue's items directly onto timeline tracks on `:timeline/add-grid-cue-to-track`.* Rejected because the user expects dragging a grid cue to produce one clip that moves, trims, and loops together.
- **Replace or refactor (rule 12):** **Refactor in place.** `param-curves`, `timeline/automation`, `timeline/model`, `shows`, `timeline`, and `device-chain` all have clean existing seams; no module needs replacing.

## 10. Lanes and merge order
After owner approves D1–D5:

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| `p0-curves` | `automation-editor/p0-curves` | `animation/param_curves.clj`, `docs/RECORDED_SHOWS.md` (C-4.1), `test/laser_show/animation/param_curves_test.clj` | `param-curves-test`, `automation-test`, `frame-service-test` (`recorded-show-automated-frames-golden-test`) | — |
| `p1-convert` | `automation-editor/p1-convert` | `timeline/automation.clj` (converter fns), `timeline/model.clj` (`convert-to-timeline` arity), `events/handlers/shows.clj`, `events/handlers/timeline.clj` (`handle-add-grid-cue-to-track`), converter tests | `automation-test`, `shows-handlers-test`, `timeline-handlers-test` | `p0-curves` |
| `p2-nested` | `automation-editor/p2-nested` | `timeline/automation.clj` (`envelope-of`), `timeline/model.clj` (`set-envelope` / `update-fx-curve`), `views/components/visual_editors/timeline/device_chain.clj`, nested UI test | `automation-test`, `model-test`, targeted `timeline-automation-test` | `p1-convert` |
