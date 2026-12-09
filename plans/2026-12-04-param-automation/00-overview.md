# Parameter automation: draw a curve for an effect's parameter in a show (PA)

**Status:** Proposed (2026-12-04)   **Last verified against:** `6cc63379`
**Depends on:** performance-recording/P2 (the `:automation` item, its index and its drawing)   **Supersedes:** none   **Related findings:** none (`plans/2026-12-03-improvement-review/` has no automation item; its 1.23 and the 00 note at `:379` are about keyframes, which this plan leaves alone)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. **NEW** marks what doesn't exist yet. Short names (`e1`, `c1`, `a2`) stand for uuids. "PR-P" is `plans/2026-12-02-performance-recording/04-replay-and-automation.md@e842569c`.

## Start here

**Tier 2 (a saved file's shape: C-2 of `docs/RECORDED_SHOWS.md`). One question first:** *Must files made before this change still work?* This plan assumes **yes**: a show saved before it opens and plays byte for byte as before (§7 R-1), pinned before any code changes (§8 A1.1). A show saved *with* parameter curves needn't play them in an older build. It still opens there and plays without them, because today's index skips an `:automation` item without a fader `:slot` (`timeline/replay.clj:155`). So there is no file version. No add-on, driver or wire change.

**What the owner asked for:** Ableton-style automation in timeline shows. You pick an effect's parameter, a curve over the show's beats sets it, and you draw and edit that curve by hand. It's a fixed shape in show time, rather than a modulator such as a sine on a period.

**What it does:**
1. **One item type, a second kind of target.** PR-P's `:automation` item already holds `[own-beat value]` points, plays from an index at the show's window beat, draws as a curve, and is cut, comped, trimmed and split like a clip. A **parameter curve** is the same item with `:param {:effect e1 :key :x-scale}` in place of `:slot`.
2. **One render hook.** `cue-render` already works out the show's fader curves once a tick (`services/frame_service.clj:500-502`). It also works out its parameter curves, as `{effect-id {param-key v}}` on the show's timing context. `make-effect-transducer` (`animation/effects.clj:373`) and `resolve-effect-params` (`:734`) put each value over the effect's parameter: 0..1 maps onto the parameter's declared `:min`..`:max`, and an `:int` parameter is rounded. Every clip, track and folder chain of that show gets it, because their contexts come from the show's (`timeline/playback.clj:46-74`, `frame_service.clj:380-397`). The live effects grid never does: its context is the global clock's (`frame_service.clj:645-646`).
3. **Make and edit curves.** In the timeline's device chain, each number parameter gets an **Automate** button. It makes a curve on a new track just below the effect's track, flat at the parameter's current value. On the canvas, a click on a selected curve adds a point, dragging a point moves it, and clicking a point removes it (Ableton 25.2). One gesture is one undo step.
4. **A clip's curve follows its clip.** A curve on an effect of a clip moves, duplicates and deletes with that clip (the partner groups of `model/with-partners`, `timeline/model.clj:833-850`). A curve on a track's or folder's effect stands alone, as a fader curve does. Removing an effect removes its curves in the same undo step.

**Next is** the owner's answers to Q1–Q4 (§9), then A1.

**Read first:** §1, §7 (shapes, tables, invariants), §9's questions.

## 1. Current behaviour (file:line)

**1.1 How a parameter changes over time today.** An effect instance is `{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}}`. A parameter's value is a number, or a modulator config such as `{:type :sine :min 0.5 :max 2.0 :period 4 …}` that the transducer resolves once a frame or at each point (`animation/effects.clj:416-421`). An effect can instead carry a **keyframe modulator**: `{:keyframes [{:position 0.0 :params {…} :interpolation :linear} …] :period 2.0 :loop-mode :loop :driver :time}` (`animation/keyframes.clj:1-19`). Its position is the cue's loop time modulo `:period`, or once over it (`calculate-time-position`, `:43-67`). In `make-effect-transducer` (`effects.clj:373-433`), `user-params` is the keyframes' values, the spatial keyframe configs, or `:params` (`:410-413`). Then `in-declared-ranges` (`:169-186`) clamps what a modulator or keyframes give, and `merge-with-defaults` fills in the rest (`:414`).

So every curve today is periodic, or once from a cue's start, and lives inside the effect. Nothing sets a parameter from a position on the show's own timeline. That's the gap the owner hit with the keyframe editor: a curve whose period is the whole show, which a clip trim or a loop doesn't move, isn't something the keyframe modulator can express.

**1.2 Automation items (PR-P P2, on master).**
- The shape: `{:type :automation :slot :slider-1 :points [[0.0 1.0] [3.5 0.42]] :timeline/start :timeline/duration :timeline/offset?}` (`docs/RECORDED_SHOWS.md` C-2). Its own beat is `beat − start + offset`, never negative (`timeline/model.clj:283`, `:489-506`).
- `replay/fader-slots` (`timeline/replay.clj:134-136`) is the set of slots; `automation-index` (`:148-165`) keeps the items with one of them, as two double arrays per item, values clamped to 0..1, sorted by start then show order; `index` (`:167-202`) holds them under `:automation` and `:slots`.
- `automation-at` (`:373-390`) gives `{slot v}` at a window beat: the item covering it that starts last wins, interpolated in a straight line (`curve-at`, `:357-371`).
- The index is rebuilt only when the cue map or what plays of it changes (`animation/show_time.clj:536-587`, `index-replays`).
- `cue-render` (`services/frame_service.clj:462-521`) puts the curves at `[:macro slot]` of the show's input values (`show-input-values`, `:437-449`), and fader 1's also as a dimmer (`dimmer`, `:451-460`).
- Drawing: `layout/automation-points` (`timeline/layout.clj:413-…`) and `draw-clip!` (`views/components/visual_editors/timeline_editor.clj:181-186`) draw the curve over the item's body, with 0 at its bottom and 1 at its top.
- The inspector shows the item's name and slot (`views/components/visual_editors/timeline/inspector.clj:183-199`).
- Nothing edits points: they come only from a recording pass (`replay/automation-items`, `:450-473`).
- Quantize never moves an automation item (`model.clj:905`).

**1.3 Effects in a show.**
- The effect ops `:add-effect`, `:remove-effect`, `:set-effect-enabled` and `:move-effect` (`timeline/model.clj:1394-1403`) target a clip (`:clip-id`) or a track or folder (`:track-id`), through `update-effects` (`:1319`). They reach `model/apply-op` (`:1555-1574`) through `:timeline/apply-op` (`events/handlers/timeline.clj:193-201`, routed at `:864`), which makes one undo step labelled by `model/op-label` (`op-effects`, `:186-191`).
- The device chain draws each effect as a card (`views/components/visual_editors/timeline/device_chain.clj:39-…`). Its parameters come from the shared `effect-parameter-editor` (`views/components/effect_parameter_editor.clj:107`), whose number rows are `modulator-param-control` (`views/components/modulator_param_control.clj:484-…`) with the ∿ toggle (`modulate-toggle`, `:404-415`).
- Effect ids are uuids. A paste or duplicate renames every uuid `:id` inside what it copies, wherever that uuid appears (`chains/fresh-ids`, `animation/chains.clj:239-260`). So a reference to an effect inside a copied clip follows the copy.
- Every number parameter of the 19 registered point effects declares `:min` and `:max`. Probe at `6cc63379`: `(effects/list-effects)` gives 32 `:float` and 2 `:int`, none without a range. The zone-stage effects (`animation/effects/zone.clj`) weren't loaded by the probe, and this plan leaves them out (§9).

## 2. Root cause

Two things are missing. Each effect carries its own time-varying value (a modulator, keyframes), so there is no place for a value that belongs to the arrangement. The automation item, which does belong to the arrangement, can only name a fader slot, and only a recording pass writes its points. The machinery for playing, cutting and drawing an arrangement curve exists. It just can't point at a parameter, and nothing lets you draw one.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `:automation` item, C-2 (`docs/RECORDED_SHOWS.md`) | the same type with `:param` in place of `:slot`; its timing, cut, comp, trim (`model.clj:283`), split, copy and take behaviour unchanged |
| `replay/automation-index` (`replay.clj:148-165`), `curve-at` (`:357-371`), `automation-at`'s tie rule (`:373-390`) | the per-item arrays and the winner rule, keyed by `[effect key]` instead of `slot` |
| `show-time/index-replays` (`show_time.clj:536-587`) | unchanged: the index already rebuilds when the cue changes, so a param curve costs nothing more per tick |
| `frame-service/cue-render` (`frame_service.clj:462-521`) | works out the param curves next to the fader curves, once a tick, on the clock thread |
| `playback/clip-timing-ctx` (`playback.clj:46-74`), `render-track-tree` (`frame_service.clj:380-397`) | carry the show's timing context, and the new key with it, to every clip, track and folder chain |
| `effects/in-declared-ranges` (`effects.clj:169-186`), `mod/within` | the range a curve's value maps into |
| `layout/automation-points`, `draw-clip!` (`timeline_editor.clj:181-186`) | draw a param curve as they draw a fader curve |
| `gesture/start`, `update`, `finish`, `preview` (`gesture.clj:51`, `:143`, `:186`, `:233`) | gain point gestures; the canvas previews a drag and dispatches one op on release, as for clips |
| `layout/hit-test` (`layout.clj:474-517`) | gains a point hit on an automation item |
| `model/with-partners` (`model.clj:833-850`), used by move (`:858-864`), quantize (`:946`), duplicate (`:952-955`) and delete (`:1377`) | a clip's curve becomes the clip's partner; it moves in time only, as an FX item does with its press (`:858-861`) |
| `chains/fresh-ids` (`chains.clj:239-260`) | a duplicated clip and its curve keep their link |
| `model/add-track` (`model.clj:1290-1304`), `move-tracks` (`:1306`) | the curve's new track, placed just after the effect's track |
| `modulator-param-control` (`modulator_param_control.clj:484`), `modulate-toggle` (`:404-415`) | the Automate button sits beside ∿, styled as it is |

There are no new namespaces. The new functions sit next to the ones they extend.

## 4. Changes per namespace

- **`docs/RECORDED_SHOWS.md`** (existing): C-2 gains the parameter curve and its partner rule (§7.1). A1 writes this first, and the code cites it.
- **`laser-show.timeline.replay`** (existing):
  - `automation-index` (`:148`) takes a key function and keeps either fader items (`:slot` in `fader-slots`) or param items (`:param` with a uuid `:effect` and a keyword `:key`). An item with both is a fader item.
  - `index` (`:167`) gains `:params {[e k] [{:start :end :offset :xs :vs}]}`. `seq` of it counts toward a non-nil index.
  - NEW `param-automation-at [index beat]` returns `{e {k v}}`, by `automation-at`'s rule, with v in 0..1.
- **`laser-show.services.frame-service`** (existing): `cue-render` (`:462`) assocs NEW `:param-automation` (`param-automation-at` at the window beat) onto `:ctx` when it isn't empty. It is never put on the render context or the grid's context. A recorded BLACKOUT still returns first (`:494`).
- **`laser-show.animation.effects`** (existing): NEW private `automated-params [params effect-instance effect-def timing-ctx]` puts each `{k v}` that `(get-in timing-ctx [:param-automation (:id effect-instance)])` holds over params. That only happens for a `k` the def declares `:float` or `:int` with a `:min` and `:max`, as `min + v·(max − min)`, rounded for `:int`. It goes after `user-params` and before `in-declared-ranges`, in both `make-effect-transducer` (`:410-414`) and `resolve-effect-params` (`:748-751`). With no `:param-automation` it returns params itself (`identical?`).
- **`laser-show.timeline.model`** (existing):
  - NEW op `:add-automation` and NEW op `:set-automation-points` (§6, §7.4), both in `op-types` (`:1446`) and `op-label`.
  - `with-partners` (`:833`) gains NEW `curve-key`: a `:param` curve joins the top-level clip whose effects (at any depth, `chains/flatten-chain`) hold its `:effect`.
  - `move-clips` moves such a curve in time only: it keeps its own track on a `:to-track` move.
  - the `:quantize` op (the private `quantize-clips`, which runs `quantize-item` on each clip; `quantize-items` was deleted in consolidation D1) moves it by its clip's delta. It is still never quantized on its own (`:905`).
  - `:remove-effect` (`:1399`) also removes the `:param` curves naming that effect.
- **`laser-show.timeline.layout`** (existing): NEW `automation-point-at [view row item x y]` returns the index of the point within 5 px, or nil. `hit-test` (`:474`) reports `{:type :clip … :point i}` on a selected automation item.
- **`laser-show.views.components.visual-editors.timeline.gesture`** (existing): NEW gesture kinds `:point` (press on a point) and `:add-point` (press on a selected curve's body, away from points), described in §7.5.
- **Views** (A2):
  - `modulator-param-control` (`:484`) takes NEW optional `:automate` `{:event :automated?}` and draws `#automate-<param>` beside ∿. Only the timeline device chain passes it, threaded through `effect-parameter-editor` (`:107`) from `effect-card` (`device_chain.clj:39`).
  - NEW `subs/automated-params [context show-id]` returns `#{[effect-id key]}` for the show's param curves.
  - `inspector/no-light-section` (`:183`) shows `Effect: Scale`, `Parameter: X scale` (`#timeline-automation-param`) for a param curve, where a fader curve shows `Slot:`.
- **`laser-show.events.handlers.timeline`** (existing): NEW `:timeline/automate-param` (§6) applies `:add-automation` through `op-effects` (`:186`) and selects the new item, or selects the existing curve when the parameter has one.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:param {:effect :key}` on an `:automation` item (**NEW** key) | document (`[:chains :shows id :items]`) | `:add-automation`, then `:set-automation-points`, through `:timeline/apply-op` and `:timeline/automate-param` | yes |
| the curve's new track | document (`:tracks`) | `:add-automation` | yes, in the same step |
| `:param-automation {e {k v}}` on a show's timing context (**NEW**) | per tick, on the show clock thread; never stored | `cue-render` | no |
| `:params` in a show's replay index (**NEW**) | runtime atom (`:replay`, `show_time.clj:562`) | the show clock thread (`index-replays`) | no |
| the selection after Automate | UI state (`[:ui :timeline-editor show-id :selection]`, `view-assoc`, `events/handlers/timeline.clj:72`) | `:timeline/automate-param` | no |
| a dragged point | the canvas's gesture state, as for a clip drag (`gesture.clj` docstring) | the canvas | no; its release is one op |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:timeline/apply-op` with `{:op :set-automation-points :clip-id a2 :points […]}` | event yes (`timeline.clj:193`), op **NEW** | the canvas on a point gesture's release, where it dispatches a clip gesture's op today | yes |
| `:timeline/apply-op` with `{:op :add-automation …}` | op **NEW** | `:timeline/automate-param` (internally) | yes |
| `:timeline/automate-param` `{:show-id :effect-instance-id e1 :param-key :x-scale :owner {:clip-id c1} \| {:track-id t1} :track-id t-new :clip-id a-new}` | **NEW** | `#automate-<param>`, `modulator_param_control.clj` (beside `:404-415`); the ids are made in the view's event map, so a re-dispatch is idempotent | yes |
| `:timeline/apply-op` `{:op :remove-effect}` | yes (`model.clj:1399`) | the device card's remove button | yes; now also drops the effect's curves |

There are no new effects (side effects). Each op is gated by the show lock as every `:timeline/apply-op` is (`events/show_lock.clj:232`, `wrap-show-lock`). None widens a zone: a param curve reaches only effects that are already in the show.

## 7. Data examples and invariants

### 7.1 Shapes (C-2 addition)

```edn
;; a parameter curve: X scale of effect e1 (an effect of clip c1), own beats from 0, values 0..1
{:id a2 :type :automation :name "Scale · X scale"
 :param {:effect e1 :key :x-scale}
 :points [[0.0 0.25] [4.0 1.0] [8.0 0.25]]
 :track-id t-auto :timeline/start 8.0 :timeline/duration 8.0}

;; the clip it belongs to (a partner: it moves, duplicates and deletes with c1)
{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
 :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}}]}

;; a track effect's curve: no partner
{:id a3 :type :automation :name "Hue · Hue" :param {:effect e7 :key :hue}
 :points [[0.0 0.0] [32.0 1.0]] :track-id t-auto2 :timeline/start 0.0 :timeline/duration 32.0}
```

- `:param` and `:slot` never share an item made by this app. A hand-edited item with both plays as a fader curve.
- Values are **0..1 of the parameter's declared range** (Q4). x-scale declares 0..4 here, so `0.25` is 1.0 and `1.0` is 4.0.
- Points follow the fader rule: the first value before the first point, the last after the last, straight lines between, `[b v]` pairs. A third element is reserved for A3's curved segments: this build and older ones read only the first two (`finite-point?`, `replay.clj:140-146`).
- A curve whose `:effect` no effect in the show has does nothing.

### 7.2 What a parameter gets (the A1 table, `effects-test`)

| `:params` value of `:x-scale` (declared 0..4) | curve at the beat | gets |
|---|---|---|
| `1.0` | `0.75` | `3.0` |
| `{:type :sine :min 0.5 :max 2.0 :period 4}` | `0.5` | `2.0` (the curve wins; the sine is ignored while the curve covers the beat: Q2) |
| `1.0` | none (outside every curve's span) | `1.0` |
| the keyframe animation's `2.0` | `0.25` | `1.0` |
| `:int` `:segments` 0..10, `3` | `0.47` | `5` (4.7 rounded) |
| a `:choice` or `:bool` parameter | `0.9` | its own value (not automatable) |
| `1.0` | `1.4` from a hand-edited file | `4.0` (the index clamps to 0..1, `replay.clj:161`) |

### 7.3 Which curve plays (`replay-test`)

Show items: `a2` (e1 :x-scale, [8, 16)), `a4` (e1 :x-scale, [12, 20), points `[[0 0.0]]`), `a3` (e7 :hue, [0, 32)).

| window beat | `param-automation-at` |
|---|---|
| 4.0 | `{e7 {:hue 0.125}}` |
| 10.0 | `{e1 {:x-scale 0.625} e7 {:hue 0.3125}}` (a2's own beat 2: halfway from 0.25 to 1.0) |
| 13.0 | `{e1 {:x-scale 0.0} e7 {:hue 0.40625}}` (a4 starts later and wins) |
| 32.0 | `{}` |

A show with a loop over [8, 16) at beat 18 reads window beat 10 (`wrap-into-loop`, `frame_service.clj:227-235`).

### 7.4 Ops (`model-test`)

`{:op :add-automation :effect-instance-id e1 :param-key :x-scale :owner {:clip-id c1} :track-id t-new :clip-id a-new}`, on a show where c1 is on t1 at [8, 16) and `:x-scale` is `1.0` (0..4):

```edn
;; => a new leaf track t-new "Scale · X scale" placed just after t1 at t1's level, and
{:id a-new :type :automation :name "Scale · X scale" :param {:effect e1 :key :x-scale}
 :points [[0.0 0.25] [8.0 0.25]] :track-id t-new :timeline/start 8.0 :timeline/duration 8.0}
```

- With `:owner {:track-id t1}` (a track's or folder's effect), the item spans [0, the show's end) (C-2 "Length").
- A parameter whose value is a modulator starts at its static value (`reg/get-static-value`, as `param-slider` shows it: `parameter_controls.clj:125-131`).
- A parameter that already has a curve: the show comes back unchanged. The event then only selects that curve.
- An unknown effect, a non-number parameter, or a parameter without a range: unchanged.

`{:op :set-automation-points :clip-id a2 :points pts}` stores pts in normal form:

| pts | stored |
|---|---|
| `[[4.0 1.0] [0.0 0.25]]` | `[[0.0 0.25] [4.0 1.0]]` (sorted by beat, stable) |
| `[[0.0 -0.2] [2.0 1.5]]` | `[[0.0 0.0] [2.0 1.0]]` |
| `[[-1.0 0.5] [99.0 0.5]]` on an 8-beat item with offset 0 | `[[0.0 0.5] [8.0 0.5]]` (beats clamped to [0, offset + duration]) |
| `[[0.0 ##NaN] [2.0 0.5]]` | `[[2.0 0.5]]` |
| `[]`, or every point non-finite | unchanged (removing a curve is Delete, `:delete-clips`) |
| `[[2.0 0.3] [2.0 0.9]]` | kept as is: two points on one beat are a jump (Ableton allows it) |

Partners: moving c1 by +4 moves a2 by +4 and leaves `:track-id t-auto`. A `:to-track` move takes c1 to the new track and moves a2 in time only. Duplicating c1 gives c1′ with e1′ and a2′ naming `{:effect e1′}` (`fresh-ids`). Deleting c1 deletes a2. Selecting only a2 and moving it also moves c1: they are one group, as a press and its clips are. Quantizing c1 moves a2 by c1's delta. `:remove-effect e1` removes a2 and leaves t-auto.

### 7.5 Point gestures (`gesture-test`)

Pointer over a **selected** param or fader curve, which is 8 beats wide at zoom 20 px/beat:

| press | then | release gives |
|---|---|---|
| on point 1 (within 5 px) | no move | `:set-automation-points` without point 1 (refused when it's the only point) |
| on point 1 | drag +40 px, −30 px | point 1 at beat +2 (snapped unless Shift) and value −30/h; its beat stays between its neighbours' |
| on the body, no point near | no move | a point at that beat (snapped) and the value under the pointer |
| on the body, no point near | drag | a clip move, as today |
| on an edge | drag | a trim, as today |

An unselected curve takes a first click as a select, as today, so a stray click never adds a point. A recorded fader curve can be edited the same way. Nothing is dispatched mid-drag: `gesture/preview` gives the canvas the edited item.

### 7.6 Invariants

1. **R-1.** A show with no param curve renders byte for byte as before: its index has no `:params`, `cue-render` adds no key, and `automated-params` returns its params `identical?`.
2. A curve never takes a parameter outside its declared range: the index clamps to 0..1 and the value maps onto `[:min, :max]`.
3. A curve reaches only its own show's effects. `:param-automation` is on that show's timing context only, never on the grid's (`frame_service.clj:645-646`) or another show's.
4. A curve never changes where light can go. It sets point-effect parameters within the ranges a user can already set by hand, before the zone stage, the live grid and its Master (S-3 of PR-P holds), and the safety stage. Zone-stage effects aren't automatable (§9).
5. One gesture, one undo step. Ops refused by the show lock leave the curve as it was.
6. Copies keep their links, or have none. A curve and its effect are never linked across two clips.

## 8. Tests (named test vars + fixtures)

**A1: engine and shape.**
1. A1.1, the pin, committed first. `test-resources/recorded-shows/recorded-show.edn` gains §7.1's `a2` and `a3`, with an effect `e1` on a clip, and `laser-show.state.persistent-test/recorded-show-round-trips-test` (`test/laser_show/state/persistent_test.clj:391`) stays green on the old code. `laser-show.timeline.replay-test/replay-golden-test` and the legacy show tests stay green throughout.
2. `laser-show.timeline.replay-test/param-automation-at-a-beat-test` covers §7.3, its loop row included. `.../index-keeps-fader-and-param-curves-apart-test` covers an item with `:slot` and one with `:param` on one show. `.../old-builds-skip-param-curves-test` checks that `automation-at` ignores a `:param` item.
3. `laser-show.animation.effects-test/automated-param-table-test` covers §7.2, through both `make-effect-transducer` and `resolve-effect-params`. `.../no-param-automation-is-identical-test` covers R-1's `identical?`.
4. `laser-show.services.frame-service-test/param-curves-reach-clip-track-and-folder-effects-test` uses one show with an effect on a clip, a track and a folder, each with a curve. `.../param-curves-stay-off-the-grid-test` checks that a grid effect with the same id as a show's effect is not automated. `.../a-blackout-wins-over-param-curves-test`.
5. Frames: a contact sheet of the §7.1 show at beats 8, 10, 12 and 16, before (static) and after (scaled), as the AGENTS.md frames rule asks. The as-built note names both.
6. Speed: `clj -M:mac-arm:test scorecard` before and after for a show without curves (expect no change), named in the as-built note. A show with curves adds one map lookup per effect per frame. That cost is *unverified* until the scorecard row exists.

**A2: making and editing curves.**
1. `laser-show.timeline.model-test/add-automation-test` (§7.4, both owners and the refusals), `set-automation-points-normal-form-test` (§7.4's table), `automation-points-normal-form-property-test` (seeded random points; stored points are finite, sorted, in range, and idempotent under a second op; `AUTOMATION_FUZZ_SEED` / `AUTOMATION_FUZZ_SEEDS`, a fixed default), `param-curve-follows-its-clip-test` (move, `:to-track` move, duplicate, delete, quantize), and `remove-effect-removes-its-curves-test`.
2. `laser-show.views.components.visual-editors.timeline.gesture-test/point-gestures-test` covers §7.5's rows. `laser-show.timeline.layout-test/automation-point-at-test`.
3. `laser-show.events.timeline-handlers-test/automate-param-adds-or-selects-test`: one undo step, labelled "Automate X scale"; a second dispatch only selects.
4. `laser-show.views.components.visual-editors.timeline.inspector-test/param-curve-shows-its-effect-and-parameter-test`.
5. TestFX `laser-show.ui-test.timeline-editor-test/automate-a-parameter-test` (NEW): select a clip, click `#automate-x-scale` in its device card, and `ui/wait-for!` a new track and a selected curve. Then click the curve's body to add a point, drag it, click it to remove it, with `ui/wait-for!` on the item's `:points` after each.

## 9. Out of scope, alternatives considered, and the owner's questions

**Questions (answer before A1):**
- **Q1, where a curve lives.** *Recommended:* on its own track, just under the effect's track. That reuses the track, take, comp and record machinery the fader curves use, unchanged. *Alternative:* automation lanes folded under each track, like Ableton's. That needs a new saved track key and a new row kind, and it meets take lanes, comp and record in ways the fader curves never had to. It could come later by drawing the same items under their partner's track.
- **Q2, a curve and a modulator on one parameter.** *Recommended:* while a curve covers the beat, the curve wins and the modulator is ignored; outside its span the modulator runs as now. *Alternative:* Ableton's Modulation mode, where the curve offsets the modulator's centre. That's a later phase on the same item (a `:mode :offset`), and A1's shape leaves room for it.
- **Q3, touching an automated parameter.** *Recommended for now:* editing the parameter in the device chain edits its value outside the curve. There is no override or Re-Enable, because a show's effect parameters have no live control to grab mid-show (only the faders do, and those keep PR-P's override). The button stays lit to say a curve drives it.
- **Q4, the stored value.** *Recommended:* 0..1 of the declared range, so the index, the clamp and the drawing are the fader curve's unchanged. *Alternative:* the parameter's own units, which read better in the file and survive a changed range, but every reader would need the effect's spec. Ranges are code in this repo, and a changed range is rare.

**Out of scope, as later phases (A3+ or Future):**
- Curved segments (Ableton's Alt-drag bend, the reserved third element) and a Draw mode (pencil, B) that paints steps on the grid: A3.
- The parameter's slider showing the curve's live value while the show plays: A3, from the show clock's snapshot (as the fader meters read theirs: `show_clock.clj:102-110`).
- Recording a parameter's moves into a curve (Automation Arm for effect parameters): it needs a live control per parameter first.
- Automating a modulator's own fields (a sine's `:max`) or `:choice` and `:bool` parameters as steps.
- **Zone-stage effects** (zone patterns, Map cycles): they decide where light goes. Automating them waits for the owner's yes, as PR-P's Q-P3 does. A1 leaves `stage-patterns` (`frame_service.clj:399-412`) without the key.
- FX items' effects: their ids are copies of a grid cell's, so two FX items of one cell share ids. They aren't offered an Automate button.

**Alternatives considered:**
- *A new "Curve" modulator inside the effect* (a drawn shape over a period): it's still periodic or cue-relative, which is the keyframe modulator's limit in 1.1, and it adds a second keyframe editor.
- *Clip envelopes stored inside the clip* (`:envelopes` on a clip, Ableton's clip envelopes): they'd follow the clip without partners, but they need a second drawing, edit and render path, and a track effect still needs arrangement curves. One item type with a partner rule covers both.

**Replace or refactor (rule 12):** refactor in place. Every change extends an existing function or registry, and nothing is replaced.

## 10. Lanes and merge order

The phases run in order on one agent: A2's ops and gestures share `model.clj` and the item shape A1 freezes.

| Phase | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| A1 (size S–M, about 300 lines) | `param-automation/a1` | `docs/RECORDED_SHOWS.md` C-2, the fixture, `replay.clj`, `frame_service.clj` `cue-render`, `effects.clj` | §8 A1 | the owner's answers |
| A2 (size M, about 600 lines) | `param-automation/a2` | `model.clj` ops and partners, `layout.clj`, `gesture.clj`, the canvas, the device chain, `modulator_param_control.clj`, the inspector, `events/handlers/timeline.clj`, `subs.clj` | §8 A2, plus `timeline-editor-test` and `timeline-visual-test` | A1 |
