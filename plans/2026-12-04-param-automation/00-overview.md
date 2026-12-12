# Parameter automation: draw a curve for an effect's parameter in a show (PA)

**Status:** P1 landed on master (`fe57ab99`); P2 landed on master (`c6216c48`; `as-built-p2.md`, with the integrator's move of the show's Re-Enable to the track list's corner); P3 Ready (the owner answered Q1 = c, Ableton's override and Re-Enable, and Q2 = a)   **Last verified against:** `af4e0c4e` (code as at `c41d81cb`)
**Depends on:** none (performance-recording P2's `:automation` item is on master)   **Supersedes:** none   **Related findings:** `00-audit.md` (audit-01 R1–R10, M1–M7; audit-02 R1–R17; audit-03 R1–R8, M1–M10; all mapped in §9.3); consolidation-review 13 #10 (this plan no longer names `quantize-items`)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. **NEW** marks what doesn't exist. Short names (`c1`, `e1`, `t1`, `a3`) stand for uuids. "Own beat" is a clip's `beat − :timeline/start + :timeline/offset` (`playback/clip-timing-ctx`, `timeline/playback.clj:52-74`).

## Start here

**Tier 2:** it changes a saved show's shape (NEW C-4 of `docs/RECORDED_SHOWS.md`). No show made before it must keep working (AGENTS.md § No Users Yet): no migration, no version. What it keeps: **a show with no automation renders as today (R-1)**, pinned in step P1.1 before any code changes (§8). No wire, driver or add-on change. It never touches the safety stage: zone-stage effects are not automatable and the hook is in `make-effect-transducer` only (§7.10).

**What the owner asked for:** Ableton-style automation in timeline shows. Pick an effect's number parameter, draw a curve, and the parameter follows it as the show plays.

**The design (owner, 2026-12-10, D1 = hybrid):**
1. **A clip effect's automation is an envelope on the effect instance**, `:automation {:x-scale [[own-beat v] …]}`, read at the clip's own beat. It rides with every clip op that copies or cuts the clip (split, Kept take, comp, Copy to Main Lane, duplicate, trim, move, delete), because `chains/fresh-ids` copies an effect whole. No partner rule.
2. **A track or folder effect's automation is an `:automation` item with `:param {:effect :key}`** on a tall curve track placed just under the owner, one curve track per (effect, parameter). A NEW param index, separate from the replay index, evaluates it once a tick in `cue-render`. No partner rule.
3. **Editing happens in a tall automation lane.** A track curve's lane is lit across the whole timeline. A clip envelope is edited in a derived, unsaved lane row just under the clip's row, with only the clip's span lit and the rest greyed out. The lane header names the kind: "Clip · Scale · X scale" or "Track · Set Hue · Hue".
4. **You pick the parameter** from an "Automate ▾" menu in each device card's header, with a dot on automated parameters.
5. **Touching an automated parameter overrides it, as in Ableton** (owner, Q1). Editing the parameter by hand (its slider, its text field, or ∿) switches its automation off and plays the edited value as a constant. The envelope or curve isn't deleted: it is kept, drawn greyed out, and a Re-Enable button turns it back on. The "off" state is saved with the show, so a parameter stays overridden after Save and Open until it is re-enabled.

**Phases (vertical slices):** after P1 the owner draws breakpoint curves on a clip effect and a track effect. P2 adds the follow-through rules, lane reuse, draw mode, the driven indicator and drawn fader curves. P3 is polish.

**P2 is done** on `param-automation/p2`, from master `60f1626e`: the split `bb693b93`, orphans `d57bf48e`, lane reuse `0268f92b`, draw mode `da228866`, indicator `b6b01184`, override and Re-Enable `03e0c58e` and `6b1e7011`, fader curves `f36971bc`, the takes walk `cfaf1629`. Its tests, frames, what the zone maps removal changed under it, and its deviations are in `as-built-p2.md`; it merges through the integrator, who also runs `TAKES_FUZZ_SEEDS=200`.

**P1 is done** (landed as `fe57ab99`): pins `71c4d7b2`, C-4 `c0e6e65d`, engine `616cf164` and `5c746112`, ops `1b8c8a39`, rows and drawing `cf1a4e9d`, gestures `2e73e340` and `b47d249b`, menu and handlers `c7fea49f`, TestFX `45b00b2b` and `e977c992`, deslop `67ad94b7`. What it built, its tests, speed, frames and deviations are in `as-built-p1.md`.

**Next is P3**, on branch `param-automation/p3` from master at or after `c6216c48`: read `as-built-p2.md`'s deviations (where `drop-orphan-curves` and `track-effect-owners` live, the override's diff of `:params`, fader curve tracks), then §4 P3 and §8 P3.

## 1. Current behaviour (file:line)

**1.1 How a parameter moves today.** An effect instance is `{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}}`. A param is a number or a modulator config, resolved once a frame or per point (`make-param-resolver`, `animation/effects.clj:487-537`). Keyframes are a looping or once-from-the-cue animation inside the effect (`animation/keyframes.clj:1-20`, `eval-keyframe` `:215`). `make-effect-transducer` (`effects.clj:277-325`) picks `user-params` from a spatial driver, the keyframes or `:params` (`:314-317`), then `in-declared-ranges` (`:135-145`, private: it clamps modulators, and numbers only when they come from keyframes) and `merge-with-defaults` (`:130`, `:318`). Its chain is `effect-transducers` (`:327-333`) over `chains/flatten-chain`, which skips disabled items (`animation/chains.clj:58-66`). `resolve-effect-params` (`effects.clj:571-597`) serves only zone-stage effects: `run-zone-stage` (`services/frame_service.clj:317`) and the Map cycle (`services/show_clock.clj:234`). Nothing sets a parameter from a position on the show's timeline.

**1.2 Real ranges.** `:scale` and `:smart-size` declare `:x-scale` **−5..5** (`animation/effects/shape.clj:29-34`, `:109-114`), and open in Visual mode (`:45-47`, `:126-127`). `:set-hue`'s `:hue` is 0..360 (`animation/effects/color.clj:126-140`). The only `:int` params are `:decimate`'s `:kpps` 1..100 and `:fps` 5..120 (`animation/effects/points.clj:31`, `:34`). There is no `:segments` param. Every number param has a range (audit-01's probe).

**1.3 The recorded fader curve (PR-P P2).** `{:type :automation :slot :slider-1 :points [[own-beat v] …]}` (C-2, `docs/RECORDED_SHOWS.md:30`). `replay/fader-slots` (`timeline/replay.clj:113-115`); `automation-index` (`:135-147`) keeps `:slot` items only (`:139`), as double arrays; `index` (`:149-184`) is nil unless something replays (R-6); `curve-at` (`:327-339`) and `automation-at` (`:341-358`) play a slot inside its item's span only. `index-replays` (`animation/show_time.clj:410-456`) rebuilds the index when the cue isn't `identical?` (`:428`); `active-runs` attaches `:replay` only when the index is non-nil (`:626-628`). `cue-render` (`frame_service.clj:347-404`) takes its replay branch on `(:index replay)` (`:376`): BLACKOUT first (`:379`), fader curves (`:386`). `model/finite-point?` (`timeline/model.clj:607-614`) checks a point. Drawing: `layout/automation-points` (`timeline/layout.clj:367-397`), `draw-clip!` (`views/components/visual_editors/timeline/draw.clj:55-110`, polyline `:86-91`, no handles). `replay/thin` (`replay.clj:392-407`) is Ramer–Douglas–Peucker. Only a recording pass writes points (`automation-items`, `:412-429`).

**1.4 What copies a clip.** `split-clip` (`model.clj:826-837`, right half through `chains/deep-copy-item`), `cut-out` (`:847-858`), `lane-copy` and `main-copy` (`:884-892`) for Kept takes, comp and Copy to Main Lane (`canvas_input.clj:143-148`), `duplicate-clips` (`:794-800`), the overdub's `refresh-ids` (`timeline/recording.clj:1160`, renews only the item's `:id`). `chains/fresh-ids` (`chains.clj:191-212`) renames every uuid `:id` inside what it copies. `trim-start` moves start and offset together (`model.clj:221-236`); `trim-end` changes length only (`:238-244`). `delete-tracks` (`:1085-1096`) and `:remove-effect` (`:1196`) don't look at anything naming the removed effects. `with-partners` (`:706-725`) is symmetric.

**1.5 The editor.** Rows: `layout/metrics` (`layout.clj:19-32`: `:track-h 36`, `:clip-inset-y 3`, `:take-h 30`), `rows` (`:74-130`, derived take rows `take-rows` `:49-72`), `hit-test` (`:428-472`), `edge-of` (`:413-418`, 6 px). Canvas input is pure in `canvas_input.clj`: `gesture-view` passes `:view :rows :selection` only (`:13-14`), `preview-value` rebuilds rows (`:16-33`), `on-press` (`:52-86`, which selects the row's track on every press, `:62-63`), `on-release` (`:96-120`), `on-hover` (`:122-131`), `on-key` (`:170`, Escape `:183-186`). Gestures: `gesture/start` (`gesture.clj:45-111`, Alt starts a range, `:62-63`), `update` (`:129`, Shift = no snap `:131-139`, `:to-track` landing `:143-152`), `finish` (`:169`), `preview` (`:209`). The canvas value is built in `editor-body` (`timeline_editor.clj:410-570`, value `:493-507`); lanes are painted in `draw-lanes!` (`:49-74`) and `draw-clips!` (`:120-159`). Canvas colours come from `laser-show.css.canvas` (`css/canvas.clj:42-82`), built from `theme/base-colors` and `theme/semantic-colors`; `draw.clj` requires it as `cc` (`draw.clj:12`). Header rows: `header-row` (`header.clj:233`), `take-header-row` (`:373-413`), `header-column` (`:415`); their CSS is `css/timeline.clj` (take row `:141`).

**1.6 Picking and editing params.** `effect-card` (`device_chain.clj:39-92`, header `:50-77`, ids by index such as `timeline-device-remove-<idx>` `:76`) renders `effect-parameter-editor` (`views/components/effect_parameter_editor.clj:69`; no modulator rows with keyframes on, `:147`). `custom-param-renderer` (`views/components/effect_param_ui.clj:39`) draws Visual editors with no per-param row (`:92-95`). `modulate-toggle` (`modulator_param_control.clj:288`), `visual-editor-modulator-header` (`:297`), `modulator-param-control` (`:359`). `selection-target` (`inspector.clj:51-75`) makes a selected curve `:kind :automation`, so `device-chain` shows a hint instead of the card (`device_chain.clj:159-163`).

**1.7 Events and the lock.** `:timeline/apply-op` → `handle-apply-op` (`events/handlers/timeline.clj:149-154`, routed `:703`) → `op-effects` (`:143-147`, undo label `model/op-label` `:1359`) → `apply-op-to-state` (`:132-141`) → `prune-selection` (`:108-130`). `model/apply-op` (`:1338-1354`) normalizes after every op (`normalize-timeline-cue` `:484-517`, also on load: `state/persistent.clj:315-316`). UI state lives at `view-path` (`timeline.clj:47`); `select-items` `:201`, `clear-selection` `:217`, `set-cursor-beat` `:233`. **The show lock does not refuse `:timeline/apply-op`**: `blocked-events` (`events/show_lock.clj:34-71`) lists timeline target edits only, while it refuses `:edit/undo`.

## 2. Root cause

Every time-varying value lives inside the effect and runs on the cue's loop clock (modulators, keyframes), so nothing can say "this value at this beat of the show". The arrangement curve that exists (the `:automation` item) can only name a fader slot, only a recording writes it, and its span-bounded play rule hands back to a live fader, which a parameter doesn't have.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `playback/clip-timing-ctx` (`playback.clj:52-74`) | gives a clip's chain its own beat; NEW `:clip-own-beats` key is the envelope's read beat and the gate that keeps envelopes to clip chains |
| `chains/fresh-ids`, `deep-copy-item` (`chains.clj:191-225`) | copy an envelope with its effect through every clip op in §1.4, unchanged |
| `make-effect-transducer` (`effects.clj:277-325`), `register-effect!` (`:74-113`, cache `::defaults` `:112`) | the one hook; a NEW `::number-specs` cache sits beside `::defaults` |
| `zone-stage-effect?` (`effects.clj:539-544`) | skips zone-stage defs in the hook and in the menu |
| the `:automation` item, `takes/plays?` (`timeline/takes.clj:114-125`), `model/playing-items` (`model.clj:534-548`) | a track curve is that item with `:param`; mute, takes, audition and a pass's `:tracks` quiet it as any item; `:slots` never does (`takes.clj:105-112`) |
| `index-replays` (`show_time.clj:410-456`) | builds the NEW param index in its rebuild branch (`:428`), from the same `playing` |
| `replay/thin` (`replay.clj:392`) | P2's freehand draw mode |
| `animation.interpolation/interpolation-fns` (`animation/interpolation.clj:15`), `apply-interpolation` (`:31-36`) | the reserved third element's names; P3's segment shapes |
| `layout/take-rows` (`layout.clj:49-72`), `take-header-row` (`header.clj:373-413`) | the pattern for the derived envelope row and its header |
| `draw-hatch!` (`draw.clj:31-42`), `cc/tl-curve`, `cc/tl-hatch` (`css/canvas.clj:62`, `:81`) | the grey part's hatch and the curve's stroke |
| `model/snap` (`model.clj:182`) | snaps an edited point in show beats |
| `prune-selection` (`timeline.clj:108-130`) | also clears a stale envelope edit |
| `subs/effect-descriptor` (`subs.clj:496-502`), `subs/timeline-ui` (`:212-216`) | specs and labels for views; the editor's UI state |
| `slider_meters.clj:33-39` (`ext-clock-redraw`, `views/components/clock_view.clj:185`), the snapshot's `:positions` (`show_clock.clj:297`) | P2's live "driven" value |

**NEW namespace, justified (rule 3):** `laser-show.timeline.automation`. `model.clj` is 1,405 lines, and the shared point code (normal form, reading, edits, labels) is used by the model, `effects.clj`, `replay.clj`, layout, gestures and handlers. It must not require `timeline.model`: `effects` requires it, and `model → cue-chains → presets` would close a cycle back to `effects`. So it requires only `cue-timing`, `chains`, `takes` and `interpolation`, and `model/finite-point?` moves into it (rule 12 refactor; callers `layout.clj:377`, `replay.clj:140`, `:423`, `recording.clj:1535`, `:1541`, `:1581`).

## 4. Changes per namespace

**P1: draw a curve on a clip effect and a track effect**
- `docs/RECORDED_SHOWS.md` (existing): C-2 gains the `:param` item; NEW **C-4** "Parameter automation" holds §7.1–7.5. Written first, and the code cites it.
- `laser-show.timeline.automation` (**NEW**):
  - `finite-point? [p]` (moved).
  - `normal-points [pts]` and `normal-envelope [env]` (§7.5).
  - `value-at ^double [pts ^double beat]` (linear, held before the first point and after the last; no allocation).
  - `scaled [v spec]` maps 0..1 onto `[:min :max]`, with `Math/round` to a long for `:int`.
  - `automatable-params [effect-def]`: `[{:key :label}]` for `:float`/`:int` params with both bounds; `[]` for a zone-stage def.
  - `envelope-window [clip]`: own-beat window `[max(0, offset), offset + duration]`.
  - `with-point`, `move-point`, `without-point [pts i …]` (the edit clamps of §7.6).
  - `track-effect-owners [tracks]`: `{effect-id {:track-id :folder?}}`, walking groups and disabled effects.
  - `lane-label [kind effect-name param-label]`.
- `laser-show.animation.effects` (existing):
  - `register-effect!` (`:112`) also caches `::number-specs {k spec}`.
  - `make-effect-transducer` (`:314-318`) gets NEW private `automated [user-params instance effect-def timing-ctx]` between `user-params` and `in-declared-ranges`. It reads:
    - the instance's envelope at `(:clip-own-beats timing-ctx)` when that key is set;
    - `(get-in timing-ctx [:param-automation (:id instance)])`.
  - It skips every key in the instance's `:automation-off` set (Q1), for envelopes and track curves alike, so the instance's `:params` value plays for it. One check covers both kinds because both name the effect instance.
  - It returns `user-params` itself (`identical?`) when neither applies, or for a zone-stage def.
  - `resolve-effect-params` is **not** touched (audit-01 R1).
- `laser-show.timeline.playback` (existing): `clip-timing-ctx` (`:52-74`) also assocs NEW `:clip-own-beats local`.
- `laser-show.timeline.replay` (existing):
  - NEW `param-index [cue playing]` returns `{[e k] [{:start :order :offset :points}]}`. It keeps only playing `:param` items whose effect is a track or folder effect of the cue (`automation/track-effect-owners`) and has a number spec, sorted by start, then show order. nil when none.
  - NEW `param-values-at [pidx beat]` returns `{e {k v}}` by the hold rule (§7.4).
  - `index` is unchanged, so its nil contract holds.
- `laser-show.animation.show-time` (existing): `index-replays` (`:428`) stores NEW `:params` beside `:index`, from one `playing`. `active-runs`' entry (`:624-628`) carries NEW `:params` when non-nil, with or without `:replay`.
- `laser-show.services.frame-service` (existing):
  - `cue-render` (`:347-404`) reads the entry's `:params` at the window beat (`wrap-into-loop`, `:182-188`) and assocs `:param-automation` onto `:ctx` in both branches when non-empty. Its docstring changes.
  - `apply-show-look` (`:406-419`) runs FX items' chains on the ctx without `:param-automation` (audit-01 R5).
- `laser-show.timeline.model` (existing):
  - `apply-op*` (`:1165`) routes NEW ops `:set-envelope`, `:add-param-curve` and `:set-automation-points` to `automation`. They join `op-types` (`:1244`) and `op-label` (`:1359`).
  - `normalize-item` (`:340`) runs `automation/normal-envelope` on each effect of an item that has one.
  - `insert-track` (`:99`) and `first-leaf-track` (`:89`) skip curve tracks (`:curve-of`).
  - `:set-clip-track` (`:1200`) refuses a curve track, either way.
- `laser-show.timeline.layout` (existing):
  - `metrics` gains `:automation-h 96`.
  - `rows` gives a leaf track with `:curve-of` `:h automation-h` and `:curve {:effect :key}`.
  - NEW `with-envelope-row [rows cue edit label]` inserts the `:envelope` row (§7.7) after the row holding the clip, shifting the y of the rows below.
  - NEW `envelope-points [view row pts]`.
  - `hit-test` (`:428`) gains `{:type :envelope :lit? :beat :value :point}` on an envelope row, and `:point i` on a curve row's item when that item is the sole selection.
  - `automation-points` reuses `automation/value-at`.
- `views/.../timeline/draw.clj` (existing):
  - NEW `draw-envelope-row!` and `draw-curve-lane!` (§7.7).
  - Point handles on an editable curve.
  - The readout text "X scale 1.25" while a point is dragged or added.
- `views/.../timeline/canvas_input.clj` (existing):
  - `gesture-view` adds `:snap` and `:automation-edit`.
  - `on-press` dispatches nothing for a grey press and no `select-track` for any envelope press.
  - `on-release` dispatches the point ops.
  - Escape closes an open envelope first.
  - `preview-value` keeps the envelope row.
- `views/.../timeline/gesture.clj` (existing): NEW kinds `:point` and `:add-point` (§7.8). `update`'s `:to-track` landing refuses curve and envelope rows (`:149-151`).
- `views/.../timeline/drop.clj` (existing): no preset drop on a curve track or an envelope row (`:29-46`).
- `views/.../timeline/header.clj` (existing):
  - NEW `envelope-header-row`: kind label `#timeline-lane-kind-envelope` and close `#timeline-envelope-close`.
  - A curve track's `header-row` shows its lane label (`#timeline-lane-kind-<index>`) and no arm button.
- `views/.../timeline/device_chain.clj` (existing):
  - The header (`:50-77`) gains the `#timeline-device-automate-<idx>` menu button, with items `#timeline-device-automate-<idx>-<key>`: a dot when automated, disabled while the clip's row is hidden.
  - A selected param curve shows its owner's card.
- `views/.../timeline/inspector.clj` (existing): `selection-target` (`:51-75`) adds `:owner {:kind :track :entity :path}` for a `:param` curve.
- `views/.../timeline_editor.clj` (existing): `editor-body` (`:424`) applies `with-envelope-row` and passes `:automation-edit` and NEW `:param-specs` in the canvas value. `draw-lanes!` and `draw-clips!` call the NEW draw fns.
- `laser-show.css.canvas` (existing, `:42-82`): NEW `tl-auto-lit` (orange at 0.08), `tl-auto-grey` (bg-base at 0.6), `tl-auto-edge` (orange) and `tl-auto-point` (text-primary), all from the theme maps already bound there. `css/timeline.clj`: NEW `.tl-header-row-envelope`, `.tl-lane-kind-clip` and `.tl-lane-kind-track`, from `theme/semantic-colors`.
- `laser-show.events.handlers.timeline` (existing):
  - NEW `:timeline/edit-envelope`, `:timeline/close-envelope` and `:timeline/automate-track-param` (§6).
  - `handle-select-items` (`:201`) and `handle-clear-selection` (`:217`) clear `:automation-edit` unless the selection stays `#{its clip}`.
  - `prune-selection` (`:108`) clears it when the clip or effect is gone.
- `laser-show.subs` (existing): NEW `automated-params [context show-id]` returns `#{[e k]}` (envelopes and curves), for the menu's dots.

**P2: follow-through, reuse, draw mode, indicator, fader curves**
- Step 2.0, first (`review-p1-04-quality.md` #5): undo the require cycle P1 worked around. Today `animation.effects` requires `timeline.automation` for the per-frame maths, so `automation` may not require the model. That is why `track-effect-owners` sits in `timeline.model`, and why `param-specs` is split from `effects/number-specs`, `effects/zone-effect?` and `effects/automatable-params`.
  - Move the pure point maths and the spec filter (`finite-point?`, `value-at`, `scaled`, `unscaled`, `param-specs`) into an animation-level namespace that `effects` requires.
  - `timeline.automation` keeps the edits, windows, names, `governing` and `static-value`, and may then require the model. `track-effect-owners` and `envelope-of` can then move into it.
  - A refactor in place (rule 12), with no behaviour change. The P1 goldens (`replay-frames-golden.edn`, `automated-frames-golden.edn`) and the effects pins check it.
- `automation`: NEW `drop-orphan-curves [cue]`. `normalize-timeline-cue` (`model.clj:484`) calls it, so `:remove-effect`, `:delete-tracks` and a paste remove a curve track, and its items, whose effect is gone, in the same undo step.
- `:add-param-curve` reuses an empty curve track whose `:curve-of` matches (lane reuse).
- Draw mode: NEW session flag `:draw-mode?`, a toolbar toggle and the B key. A drag on a lit span samples the pointer, `replay/thin` (`replay.clj:392`, epsilon 0.004 as `:409`), and one op replaces the points in the dragged beats.
- Indicator:
  - `effect-card` passes NEW `:automated-keys` through `effect-parameter-editor` (`:69`) and `custom-param-renderer` (`effect_param_ui.clj:39`).
  - `modulate-toggle` (`:288`) and `visual-editor-modulator-header` (`:297`) dim ∿ with the tooltip "Overridden by automation".
  - Numeric rows show "● 1.25", the live value from NEW `automation/param-value-at [cue e k show-beat]` in an `ext-clock-redraw` node at the snapshot's show position.
- Drawn fader curves: NEW op `:add-fader-curve {:track-id :slot}` from the track header's context menu (`header.clj:88`): "Add Intensity Curve" and "Add Morph Curve". A fader curve plays by today's bounded rule (`automation-at`), so it hands back to the live fader.
- Q1's override and Re-Enable (step P2.5, owner's answer c). This mirrors Ableton Live 12's manual, "Overriding Automation": a manual change while not recording turns the control's automation off; one Control Bar button re-enables every control; a control's context menu re-enables just that one.
  - **Override on edit.** NEW `automation/override-on-edit [cue effect-path param-key]` is pure. It adds `param-key` to the effect's `:automation-off` when that key has an envelope (a clip effect) or a `:param` curve (a track or folder effect) in the show and isn't off already; otherwise it returns the cue unchanged. Four existing writers call it, in the `:timeline-items` and `:timeline-tracks` domains only: `:chain/update-param` (`events/handlers/chain/core.clj:52-53`), `:chain/update-param-from-text` (`:59-60`), and the modulator writes (`events/handlers/modulator.clj:62`, `:91`). The grid and the cue-chain domains never call it. The value write and the override are one undo step, coalesced with the slider drag as the edit already is.
  - **Re-Enable one parameter.** NEW op `:re-enable-automation {:effect-instance-id :param-key}` removes the key. It is offered in three places: the lane header's `#timeline-lane-re-enable` button (shown lit while the lane is off), the Automate menu's item (it reads "Re-enable X scale" while off), and the canvas.
  - **Re-Enable the whole show.** `#timeline-re-enable-automation` sits in the track list's corner beside Add track (`header.clj`; at integration it moved out of the toolbar, which tucked a unit at 1280 px on Linux's fonts). Like Ableton's one button, it is always there, it is lit while any parameter in the show is off, and NEW op `:re-enable-all-automation` clears every `:automation-off` in the show in one undo step. It is separate from the Perform tab's existing "Back to show" (`views/tabs/perform.clj:122-132`, `:automation/re-enable`). That one hands live fader moves back to the recorded curves, per playing show and never saved; this one is saved show content.
  - **A point edit on an overridden curve re-enables it.** Adding, moving, removing or drawing a point re-enables that parameter in the same op and undo step. The edit is meant to be heard, and a lane that silently changes nothing is the dead control Q1 exists to remove. Ableton's behaviour here is *unverified*.
  - **Drawing an overridden lane.** The curve or envelope is drawn dashed in `tl-auto-grey`, and the lit span is dimmed to `tl-auto-off` (NEW, bg-base at 0.35). The header appends "· off" next to the lit Re-Enable button. The ∿ "Overridden by automation" tooltip of step 2.4 isn't shown while the parameter is off.

**P3: polish.** Named segment shapes (the third element, `value-at` through `apply-interpolation`, a segment's context-menu item), Edit Value…, Simplify (`thin` with a larger epsilon), bake ∿/keyframes into a curve, shapes over a range.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:automation {k pts}` on a clip's effect instance (**NEW**) | document, `[:chains :shows id :items …]` | `:set-envelope` via `:timeline/apply-op` (`handle-apply-op`, `timeline.clj:149`) | yes |
| `:param {:effect :key}` on an `:automation` item (**NEW**) | document | `:add-param-curve`, `:set-automation-points` | yes |
| `:curve-of {:effect :key}` on a leaf track (**NEW**) | document `:tracks` | `:add-param-curve` (same step as its item) | yes |
| `:automation-off #{k}` on an effect instance (**NEW**, P2.5) | document, on the clip's, track's or folder's effect | `automation/override-on-edit` inside `:chain/update-param`, `:chain/update-param-from-text` and the modulator writes (timeline domains only); cleared by `:re-enable-automation`, `:re-enable-all-automation`, and any point op on that (e,k) | yes: saved, and the override is in the same undo step as the edit |
| `:automation-edit {:clip-id :effect-id :key}` (**NEW**) | UI state, `[:ui :timeline-editor show-id :automation-edit]` (`view-path`, `timeline.clj:47`); read by `editor-body` through `subs/timeline-ui` (`subs.clj:212`) | `:timeline/edit-envelope`; cleared by `:timeline/close-envelope`, `select-items`, `clear-selection`, `prune-selection` | no |
| `:params` (param index) in `[:replay show-key]` (**NEW**) | runtime atom `show-time/!runtime` | the show clock thread (`index-replays`) | no |
| `:param-automation {e {k v}}` on a show's timing ctx (**NEW**) | per tick, show clock thread, never stored | `cue-render` | no |
| `:clip-own-beats` on a clip's timing ctx (**NEW**) | per frame | `clip-timing-ctx` | no |
| `::number-specs` meta (**NEW**) | effect registry (a cache) | `register-effect!` | no |
| point drag, readout | the canvas's gesture state | canvas | no; release is one op |
| `:draw-mode?` (P2, **NEW**) | UI state, `[:ui :timeline-editor show-id :draw-mode?]` | NEW `:timeline/toggle-draw-mode` | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:timeline/edit-envelope {:show-id :clip-id :effect-instance-id :param-key}` | **NEW** | Automate menu item, `effect-card` header (`device_chain.clj:50-77`), on a clip's card | yes |
| `:timeline/close-envelope {:show-id}` | **NEW** | `#timeline-envelope-close` (header); `on-key` Escape (`canvas_input.clj:183`) | yes |
| `:timeline/automate-track-param {:show-id :track-id :effect-instance-id :param-key}` | **NEW** | Automate menu item on a track or folder card | yes: selects the existing curve for (e,k) covering the cursor, else the latest start; else applies `:add-param-curve` (value from `[:backend :registries :effects]`) and selects the item the model made |
| `:timeline/apply-op` `{:op :set-envelope :clip-id :effect-instance-id :param-key :points :edit}` | event yes (`timeline.clj:149`), op **NEW** | `on-release` (`canvas_input.clj:96`) after a point gesture on an envelope row | yes |
| `:timeline/apply-op` `{:op :set-automation-points :clip-id :points :edit}` | op **NEW** | `on-release` after a point gesture on a curve row | yes |
| `:timeline/apply-op` `{:op :add-param-curve :owner-id :effect-instance-id :param-key :value}` | op **NEW** | `:timeline/automate-track-param` | yes |
| `:timeline/select-items`, `:timeline/clear-selection` | yes (`timeline.clj:201`, `:217`) | `on-press` (`canvas_input.clj:61-78`), `on-release` (`:100-118`) | yes; now also clear `:automation-edit` |
| `:timeline/apply-op` `:remove-effect`, `:delete-tracks` | yes (`model.clj:1196`, `:1212`) | card remove (`device_chain.clj:76`), header menu (`header.clj:88`) | yes; P2 normalize drops orphan curves |
| `:timeline/apply-op` `{:op :add-fader-curve}` (P2) | op **NEW** | header track menu (`header.clj:88`) | yes |
| `:timeline/toggle-draw-mode` (P2) | **NEW** | toolbar toggle, B on the canvas | yes |
| `:chain/update-param`, `:chain/update-param-from-text` (P2.5) | yes (`chain/core.clj:52`, `:59`) | the device card's sliders and fields (`effect_parameter_editor.clj`, `domain` from `device_chain.clj:44`) | yes; in the timeline domains it now also calls `override-on-edit` |
| `:modulator/*` writes (P2.5) | yes (`modulator.clj:62`, `:91`) | ∿ and its fields | yes; same call |
| `:timeline/apply-op {:op :re-enable-automation :effect-instance-id :param-key}` (P2.5) | op **NEW** | `#timeline-lane-re-enable` (lane header), the Automate menu's "Re-enable …" item | yes |
| `:timeline/apply-op {:op :re-enable-all-automation}` (P2.5) | op **NEW** | `#timeline-re-enable-automation` (the track list's corner, `header.clj`) | yes |

No new effects (side effects). The model mints ids, as `:add-clip` does (`model.clj:1183-1190`). The show lock refuses none of these, as it refuses no clip edit today (§1.7). That's a decision (§9.2), not a guard.

## 7. Data examples and invariants

### 7.1 Shapes (C-4)

```edn
;; C-4.1 a clip effect's envelope: own beats of its clip, values 0..1 of the declared range
{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
 :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
            :automation {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]}}]}

;; C-4.2 a track effect, its curve track (just under t1) and its curve
{:id t1 :type :track :name "Track 1" :effects [{:id e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}
{:id t2 :type :track :name "Set Hue · Hue" :curve-of {:effect e7 :key :hue}}
{:id a3 :type :automation :name "Set Hue · Hue" :param {:effect e7 :key :hue}
 :points [[0.0 0.0] [32.0 1.0]] :track-id t2 :timeline/start 0.0 :timeline/duration 32.0}
```

- A point is `[beat v]` or `[beat v shape]`. `shape` is a key of `interpolation-fns` for the segment to the next point. v1 reads it as `:linear`, and normal form drops an unknown one (D9).
- `:x-scale` stored 0.6 is 1.0, 0.55 is 0.5, 0.7 is 2.0 and 0.5 is 0.0 (a dot, which a user can already set by hand).
- An envelope on an effect that isn't in a timeline clip's chain (a track's, a grid cell's) is inert. So is a `:param` curve whose effect isn't a track or folder effect of its show.
- Several effects with one id on tracks (only by hand edit) are all driven (audit-01 M1). A child effect of a group clip reads the group clip's own beat, the only clip ctx made (`frame_service.clj:503`).
- C-4.3 (P2.5), an overridden parameter: `{:id e1 :effect-id :scale :params {:x-scale 2.0 :y-scale 1.0} :automation {:x-scale [[0.0 0.55] [8.0 0.55]]} :automation-off #{:x-scale}}`. X scale plays 2.0 and the envelope is kept. Normal form drops a key from `:automation-off` once it has no envelope and no curve in the show, and drops the set when it's empty.

### 7.1a Override and Re-Enable (P2.5, `automation-test/override-on-edit-test`, `timeline-handlers-test/editing-an-automated-param-overrides-it-test`)

Show: c1's e1 has an `:x-scale` envelope; t1's e7 has a `:hue` curve a3; e1's `:y-scale` is not automated.

| action | `:params` after | `:automation-off` after | plays | undo steps |
|---|---|---|---|---|
| drag e1's X scale slider to 2.0 | `:x-scale 2.0` | `#{:x-scale}` | 2.0 everywhere in c1 | 1 (the drag, coalesced) |
| type 1.5 in e1's Y scale field | `:y-scale 1.5` | unchanged (nil) | 1.5 | 1 |
| turn ∿ on for e7's `:hue` | a sine config | `#{:hue}` | the sine; a3 is kept, greyed | 1 |
| `#timeline-lane-re-enable` on e1's lane | unchanged | nil | the envelope again | 1 |
| a point add on a3 while `:hue` is off | unchanged | nil | a3 with its new point | 1 (with the point) |
| `#timeline-re-enable-automation` with e1 and e7 off | unchanged | nil on both | both curves | 1 |
| the same slider drag on a grid cell's effect (`:effect-chains` domain) | changed | never written | the value | as today |

### 7.2 What a parameter gets (`effects-test/automated-param-table-test`)

| param, `:params` value | automation at the beat | gets |
|---|---|---|
| `:x-scale` (−5..5) `1.0` | envelope 0.7 | `2.0` |
| `:x-scale` `{:type :sine :min 0.5 :max 2.0 :period 4}` | envelope 0.55 | `0.5` (the curve wins while it covers the beat; D2) |
| `:x-scale` `1.0` | none | `1.0` |
| `:x-scale`, keyframes give `2.0` | envelope 0.6 | `1.0` |
| `:x-scale`, spatial keyframes | envelope 0.6 | `1.0` for every point |
| `:kpps` (1..100) `25` | envelope 0.47 | `48` (1 + 0.47·99 = 47.53, rounded, a long) |
| `:uniform?` (bool) | an envelope key for it (hand edit) | unchanged (no number spec) |
| a zone-stage def (`:zone-pattern`) | any | unchanged; `resolve-effect-params` ignores both sources |
| `:hue` (0..360) on track effect e7 | `:param-automation {e7 {:hue 0.5}}` | `180.0` |
| `:x-scale` on grid cell or FX item effect with the same id | either | unchanged |

### 7.3 An envelope through clip ops (`automation-test/split-and-trim-keep-an-envelope-in-place-test`)

c1 at [8, 16), offset 0, envelope of §7.1. The value at a show beat must be the same before and after each op wherever the clip still covers the beat. The envelope's points are never rewritten by these ops.

| op | clip(s) after | show beat → x-scale |
|---|---|---|
| none | c1 [8,16) | 8 → 0.5; 10 → 1.25; 12 → 2.0; 15 → 0.875 |
| split at 12 | c1 [8,12) off 0; c1′ [12,16) off 4, e1′ with the same points | 10 → 1.25 (c1); 15 → 0.875 (c1′, own 7) |
| trim start to 10 | [10,16) off 2 | 10 → 1.25 (own 2) |
| trim end to 12, then back to 16 | the hidden point at own 8 stays | 15 → 0.875 |
| trim end to 20 | [8,20) | 19 → 0.5 (held after the last point; never snaps back inside its clip) |
| move +4 | [12,20) | 14 → 1.25 |
| Kept take, comp, Copy to Main Lane, duplicate | copies with fresh e ids | as the source at the same own beat |
| envelope `{:x-scale [[2.0 0.7]]}` | | the whole clip → 2.0 |

### 7.4 Which track curve plays: the hold rule (`replay-test/param-index-holds-between-curves-test`)

Curves for (e7 :hue): a3 [0,32) `[[0 0.0] [32 1.0]]`; a5 on t2 [40,48) `[[0.0 0.5]]`. At a window beat, the curve with the latest start ≤ beat wins (ties: later in show order), read at its own beat with `value-at`'s hold. Before every start, the earliest curve is read.

| window beat | `param-values-at` | hue |
|---|---|---|
| 0 | `{e7 {:hue 0.0}}` | 0 |
| 8 | 0.25 | 90 |
| 36 | 1.0 (a3 held past its end) | 360 |
| 44 | 0.5 (a5) | 180 |
| 100 | 0.5 | 180 |
| beat 18 of a show looping [8,16) | window 10 → 0.3125 | 112.5 |
| t2 muted | `{}` | 0.0 (static) |

**Why hold, not snap back:** the curve lane is lit across the whole timeline, so it must drive the whole timeline. A show that grows past the curve then never jumps back (audit-01 R6, audit-03 M10), and a track param has no live control to hand back to. Fader curves keep their bounded rule, because they hand back to a live fader.

### 7.5 Normal form (`automation-test/normal-envelope-test`, property `envelope-normal-form-property-test`)

| in | stored |
|---|---|
| `[[4.0 0.7] [0.0 0.55]]` | `[[0.0 0.55] [4.0 0.7]]` (by beat, stable) |
| `[[0.0 -0.2] [2.0 1.5]]` | `[[0.0 0.0] [2.0 1.0]]` |
| `[[0.0 ##NaN] [2.0 0.5]]`, `[["x" 0.5]]` | `[[2.0 0.5]]`, key dropped |
| `[[2.0 0.3 :ease-in-out]]` / `[[2.0 0.3 :bogus]]` | kept / `[[2.0 0.3]]` |
| `[[2.0 0.3] [2.0 0.9]]` | kept: a jump |
| `{:x-scale []}` | `:automation` removed when no key is left |

Invariants: points finite, values in 0..1, beats ascending, idempotent. Normal form runs on load and after every op (`normalize-timeline-cue`), so `value-at` trusts its input. Hidden points outside a clip's window are kept.

### 7.6 Ops (`model-test`)

- `:set-envelope` on c1 trimmed to [10,16) off 2 (window own [2, 8]): `:edit :add` at own 1.0 stores beat 2.0, and at own 9.0 stores 8.0. A moved point stays between its neighbours. `:edit :remove` of the only point removes the key. An unknown clip, effect or non-number key leaves the show unchanged.
- `:add-param-curve {:owner-id t1 :effect-instance-id e7 :param-key :hue :value 0.0}`, effective length 24:
  - adds t2 `{:curve-of {:effect e7 :key :hue}}` just after t1 at t1's level (`add-track` then `item-tree/move-items` `:after`, `model.clj:1098`, `:1114`);
  - adds an item [0, 24) with points `[[0.0 0.0]]`.
  - An empty show gives [0, 16). A folder owner: t2 goes after the folder.
  - Unchanged for: an existing curve for (e7 :hue); a clip effect; a zone-stage effect; a key with no number spec.
- `:set-automation-points {:clip-id a3 :points pts :edit :add}`: normal form. The duration grows to cover the last point, and beats are kept ≥ 0. Removing the only point is refused (Delete removes the item).
- Undo labels: "Add Automation Point", "Move Automation Point", "Delete Automation Point", "Draw Automation" (P2), "Automate Parameter".

### 7.7 What's lit and what's grey (`layout-test/envelope-row-under-its-clip-test`, `curve-track-row-is-tall-and-lit-test`)

| State | Row(s) | Lit | Grey (`tl-auto-grey` + hatch), not editable | Header |
|---|---|---|---|---|
| no edit, no curve track | as today | n/a | n/a | as today |
| a curve track t2 (`:curve-of`) | t2, `:h 96` | the whole width (`tl-auto-lit`); the curve, dashed where held outside every item; handles only when its item is the sole selection | nothing | "Track · Set Hue · Hue" (or "Folder · …") |
| `:automation-edit {c1 e1 :x-scale}`, c1 on t1's main lane | NEW `:envelope` row just after t1's row (after its take rows), `:h 96`, full width | [c1 start, c1 end); edges marked with `tl-auto-edge` lines; handles on points there; with no envelope yet, a dashed line at the static value | before and after c1; hidden points drawn dim, no handles | "Clip · Scale · X scale" + close × |
| as above, c1 on take lane k | the envelope row just after k's row | as above | as above | as above |
| as above, while c1 is dragged or trimmed | `preview-value` re-derives the row | follows the preview clip | the rest | same |
| edit set, c1 or e1 gone (undo) | no envelope row | none | none | none; the next selection change clears the key |
| c1's row hidden (collapsed folder) | none | none | none | the menu item is disabled: "Expand the folder to edit its automation" |
| (P2.5) the lane's (e,k) is in `:automation-off` | as for its kind | the lit span dimmed (`tl-auto-off`); curve dashed in `tl-auto-grey`; handles still shown (a point edit re-enables) | as for its kind | "… · off" and a lit `#timeline-lane-re-enable` |

Row `{:id [:envelope c1 e1 :x-scale] :kind :envelope :track-id t1 :clip-id c1 :effect-id e1 :key :x-scale :lit [8.0 16.0] :index (t1's) :y :h 96 :clips [] :summary-clips []}`. Rows below shift down by 97 px. Clip value axis: 96 − 2·3 = 90 px.

### 7.8 Point gestures (`gesture-test/point-gestures-test`, `canvas-input-test`)

Envelope row or sole-selected curve, zoom 20 px/beat, value axis 90 px:

| press | then | release gives |
|---|---|---|
| grey part of an envelope row | anything | nothing: no event, no gesture (`press-in-the-grey-part-is-ignored-test`) |
| lit, on point i (≤ 5 px) | no move | `:edit :remove` of i |
| lit, on point i | drag +40 px, −45 px | i at +2 beats, snapped in show beats unless Shift; value +0.5. Shift: no snap, ¼ vertical (+0.125) |
| lit, no point near | no move | `:edit :add` at the snapped beat and the value under the pointer |
| lit, no point near | drag | P1: nothing. P2 draw mode: one `:edit :draw` op |
| curve item body (sole selection), no point near | drag | move the item, as today |
| curve item edge, no point within 5 px | drag | trim, as today (a point within 5 px wins) |
| curve row outside any item (curve selected) | no move | add to the governing curve (§7.4), extending it |
| an unselected curve item | click | select it, as today |

No `select-track` on an envelope press. Escape closes the envelope first, then clears the selection.

### 7.9 Envelope edit state (`timeline-handlers-test`)

| event | `:automation-edit` after |
|---|---|
| `:timeline/edit-envelope {:clip-id c1 :effect-instance-id e1 :param-key :x-scale}`, selection `#{c1}` | `{:clip-id c1 :effect-id e1 :key :x-scale}` |
| the same with e1 not a top-level effect of c1, or `:uniform?` | unchanged |
| `:timeline/select-items {:ids [c1] :mode :replace}` | kept |
| `:timeline/select-items {:ids [c2]}` or `:clear-selection` or `:close-envelope` | absent |
| `:timeline/apply-op {:op :delete-clips :clip-ids #{c1}}` | absent (`prune-selection`) |
| `:timeline/apply-op {:op :split-clips …}` on c1 | kept (c1 is the left half) |

### 7.10 Invariants

1. **R-1:** with no envelope and no curve, `automated` returns `user-params` `identical?`, `param-index` is nil, and `cue-render` adds no key. Frames, the index and the effect pins are unchanged (§8 P1.1).
2. A value never leaves its declared range: stored 0..1, mapped onto `[:min :max]`.
3. Automation reaches only its own show's point effects. Clip envelopes need `:clip-own-beats`, which only `clip-timing-ctx` sets. Track curves name track or folder effects of that show. The grid's ctx comes from `:global-ctx` (`frame_service.clj:519-520`), and FX looks get no `:param-automation`.
4. It never changes where light can go: no zone-stage effect, no `resolve-effect-params`, no zone stage, no safety stage. `:kpps` and `:fps` change a frame's point count only within ranges a user can set by hand, and the fit guard and the safety stage bound them downstream (audit-01 R9).
5. One gesture is one undo step. Opening and closing an envelope is never one.
6. An envelope's value at a show beat survives every clip op of §7.3 wherever the clip still covers that beat.
7. (P2.5) Overriding never deletes or changes points: only Delete or a point op changes them. A parameter in `:automation-off` plays its `:params` value exactly as if it had no automation. Only the timeline domains ever write `:automation-off`.

## 8. Tests (named test vars + fixtures)

**P1.1, committed first and green on the old code:**
- `test-resources/recorded-shows/recorded-show.edn` gains §7.1's c1/e1 envelope, t1/e7, t2 and a3. `laser-show.state.persistent-test/recorded-show-round-trips-test` (`persistent_test.clj:320`) and `recorded-show-holds-the-replay-shapes-test` (`:360`) stay green.
- `laser-show.services.open-sweep-test` gets a show holding an envelope and a curve (its `timeline` helper, `open_sweep_test.clj:62`).
- NEW `laser-show.services.frame-service-test/replay-show-frames-golden-test` records frames of `replay-show.edn` through `cue-render` and `generate-frames-by-zone` at beats 0, ¼ … 16, hashed with `test-support.rig-shows/digest` (`rig_shows.clj:82`). The golden is NEW `test-resources/recorded-shows/replay-frames-golden.edn`. It covers the replay branch, which the rig-shows golden doesn't (audit-01 R8).
- These existing pins stay green through every phase:
  - `laser-show.animation.effects-pin-test/effects-as-recorded-test` (`effects_pin_test.clj:173`: every point effect, through the transducer);
  - `laser-show.timeline.replay-test/replay-golden-test` (`replay_test.clj:476`: index level);
  - `laser-show.routing.rig-shows-test/rig-shows-route-as-recorded-test` (`rig_shows_test.clj:92`: frames, no-index shows).
- A contact sheet of `recorded-show.edn` (`contact-sheet/cue-sheet!`, `contact_sheet.clj:320`) is recorded before any code change.

**P1 (focused, per commit):**
- `laser-show.timeline.automation-test` (NEW):
  - `value-at-table-test`, `normal-envelope-test` (§7.5);
  - `envelope-normal-form-property-test` (`AUTOMATION_FUZZ_SEED` / `AUTOMATION_FUZZ_SEEDS`, fixed default seed, shrunk with `walk/shrink`);
  - `split-and-trim-keep-an-envelope-in-place-test` (§7.3 through `model/apply-op`);
  - `automatable-params-test` (zone-stage → `[]`, `:uniform?` absent).
- `laser-show.animation.effects-test`:
  - `automated-param-table-test` (§7.2);
  - `no-automation-is-identical-test`;
  - `resolve-effect-params-ignores-automation-test`;
  - `zone-stage-effects-are-never-automated-test`;
  - `envelope-outside-a-clip-chain-is-inert-test`.
- `laser-show.timeline.playback-test/clip-timing-ctx-carries-the-own-beat-test`.
- `laser-show.timeline.replay-test`:
  - `param-index-holds-between-curves-test` (§7.4);
  - `param-index-keeps-track-and-folder-effects-only-test`;
  - `index-stays-nil-for-a-param-only-show-test`.
- `laser-show.services.frame-service-test`:
  - `param-curves-reach-track-and-folder-effects-test`;
  - `clip-envelopes-reach-their-clip-only-test`;
  - `automation-stays-off-the-grid-and-fx-looks-test`;
  - `a-blackout-wins-over-automation-test`.
- `laser-show.timeline.model-test`:
  - `set-envelope-op-test`, `add-param-curve-test`, `set-automation-points-extends-a-curve-test` (§7.6);
  - `curve-tracks-take-no-clips-test` (`insert-track`, `:set-clip-track`).
- `laser-show.timeline.layout-test`:
  - `envelope-row-under-its-clip-test` (placement, `:lit`, the y shift below, take lane, hidden row);
  - `curve-track-row-is-tall-and-lit-test`;
  - `envelope-hit-test-table-test`.
- `…timeline.canvas-input-test`:
  - `press-in-the-grey-part-is-ignored-test`;
  - `press-in-the-lit-span-adds-a-point-test`;
  - `escape-closes-the-envelope-first-test`;
  - `envelope-press-selects-no-track-test`.
- `…timeline.gesture-test/point-gestures-test` (§7.8) and `…/no-move-onto-a-curve-or-envelope-row-test`.
- `laser-show.events.timeline-handlers-test`:
  - `edit-envelope-opens-and-selection-closes-it-test` (§7.9);
  - `automate-track-param-adds-or-selects-test` (one step, a second dispatch only selects);
  - `deleting-the-clip-clears-the-envelope-edit-test`.
- `…timeline.inspector-test/param-curve-keeps-its-owners-card-test`.
- TestFX NEW `laser-show.ui-test.timeline-automation-test` (`timeline_editor_test.clj` is 1,375 lines). All tests are `^:os-specific`: they click and drag on the canvas. Run with `clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.timeline-automation-test`.
  - `clip-envelope-lane-opens-under-its-clip-test`: select c1, pick `#timeline-device-automate-0-x-scale`, then `ui/wait-for!`:
    - `#timeline-lane-kind-envelope` reads "Clip · Scale · X scale";
    - `(layout/with-envelope-row …)` on the app's state has an `:envelope` row right after t1 with `:lit` = c1's span.
    - Then click inside the lit span and wait for e1's `:automation` to hold one point. Click left of c1 and check nothing changed. Press Escape and wait for the row to go.
  - `track-curve-lane-is-lit-across-the-timeline-test`: on t1's card, pick `#timeline-device-automate-0-hue`; wait for a `:curve-of` track right after t1, whose header reads "Track · Set Hue · Hue", and a row `:h` 96. Add, drag and remove a point, with `ui/wait-for!` on `:points` after each.
- Lint, reflection (no new reflection in `animation/`, `services/`).
- Speed: `clj -M:mac-arm:test scorecard`, before and after.
  - `:chain-1fx` and `:tick-show-plain` (`scorecard_test.clj:459`, `:464`) stay inside their bands.
  - NEW row `:tick-show-param-curves`: one show, two envelopes, one track curve. Its baseline is set in P1. The per-frame cost is *unverified* until then.
- Frames: contact sheets before (P1.1) and after, of `recorded-show.edn` at beats 8, 10, 12, 15. The as-built note names both.

**P2:**
- `model-test`:
  - `remove-effect-drops-its-curve-track-test`;
  - `delete-tracks-drops-curves-of-its-effects-test`;
  - `automate-reuses-an-empty-curve-track-test`;
  - `add-fader-curve-test`.
- `laser-show.timeline.takes-walk-test` gains an envelope on a walked clip. NEW `envelopes-ride-with-their-clips-test` checks §7.10.6 after each step. The integrator runs `TAKES_FUZZ_SEEDS=200`.
- `canvas-input-test/draw-mode-drag-writes-one-thinned-op-test`; `automation-test/param-value-at-a-show-beat-test`.
- `replay-test/drawn-fader-curve-plays-as-recorded-test`.
- `timeline-automation-test/driven-indicator-shows-the-curve-value-test` (`^:os-specific`).
- For Q1 (answered c), step P2.5:
  - `automation-test/override-on-edit-test` covers §7.1a's rows on a cue.
  - `effects-test/overridden-key-plays-its-static-value-test` covers an envelope and a track curve: the key in `:automation-off` plays `:params`, and the other keys still follow their curves.
  - `timeline-handlers-test/editing-an-automated-param-overrides-it-test`: a slider drag, a text entry and ∿ each give one undo step, and undo restores both the value and the old `:automation-off`.
  - `timeline-handlers-test/grid-edits-never-override-test`.
  - `model-test/re-enable-automation-test` and `re-enable-all-automation-test`.
  - `model-test/point-op-re-enables-test`.
  - `layout-test/overridden-lane-is-drawn-off-test` (the §7.7 off row).
  - `persistent-test/recorded-show-round-trips-test` with C-4.3 added to `recorded-show.edn`, plus the open-sweep fixture.
  - TestFX `timeline-automation-test/override-and-re-enable-test` (`^:os-specific`): drag the slider and `ui/wait-for!` that the lane header reads "· off"; click `#timeline-lane-re-enable` and wait for it to read lit; then the same through `#timeline-re-enable-automation`.

**P3:** `automation-test/segment-shapes-test` (each `interpolation-fns` name between two points); `canvas-input-test/edit-value-sets-one-point-test`; `automation-test/simplify-keeps-ends-test`.

## 9. Questions, settled decisions, out of scope

### 9.1 The owner's answers (2026-12-10)

- **Q1, dragging the slider of an automated parameter: c, Ableton's override and Re-Enable.** The owner's words: "if you edit it, it then disables the automation and treats that modulated param as a static constant, but it doesn't get rid of the automation track, just disables it, so it can be easily re-enabled later." Built in step P2.5 (§4 P2, §7.1a). The options not taken were (a) the slider edits the static value, which looks broken while automated; (b) the slider writes a point at the editor cursor; and (d) the slider is disabled while automated.
- **Q2, should the show lock refuse timeline edits: a, leave it.** Curve edits behave like clip edits under the lock. Whether the lock should refuse timeline edits at all (today it refuses undo, so an accidental edit can't be undone) is tracked outside this plan.

No questions are open.

### 9.2 Settled here (reason)

- **Clip envelope edges:** it covers its whole clip. Before its first point it plays the first value, after its last point the last, so it never snaps back inside its clip (§7.3).
- **Track curve edges:** hold (§7.4).
- **Several curves on one (e,k):** allowed (duplicate, paste). The hold rule picks one, and Automate selects the one covering the cursor, else the latest start.
- **Gestures:** click on a lit span adds a point, click on a point removes it (Ableton 12, "Editing Breakpoints"). Points win over edges within 5 px. Shift means no snap and ¼ vertical. A press in the grey part is ignored, so a stray click near a clip's edge can't add or close anything. Right-click keeps today's menu.
- **Opening an envelope writes nothing.** The first click makes the key, so there are no empty undo steps. A track Automate makes its curve at once, because the lane is a track and must exist to show.
- **Keyframed or modulated param:**
  - A track curve starts at `reg/get-static-value` of `:params` (`modulator_registry.clj:149`, as `static-value` shows it, `parameter_controls.clj:125`), or at the first keyframe's value while keyframes are on.
  - The curve wins over keyframes for its key only. A Visual-mode card stays in Visual mode.
- **A recording pass:** `:slots` never quiets a param curve. Arming and recording over a curve track quiets it as any track (`takes.clj:105-112`). Envelopes play or go quiet with their clip.
- **Orphans:** P1 ignores them (inert, header "Track · (effect removed)"). P2's normalize drops the curve track with its effect, as Ableton drops a device's lanes.
- **The auto-made track:** kept when its last item is deleted (P2 reuses it). It goes only with its effect.
- **Show lock:** see Q2 ★a. §1.7 states the fact that the old plan got wrong.

### 9.3 Audit risks → where handled

| Risk | Handled |
|---|---|
| 01 R1, R5 (zone patterns, FX looks) | §4 effects / frame-service; §7.10.3–4; `resolve-effect-params-ignores-automation-test`, `automation-stays-off-the-grid-and-fx-looks-test` |
| 01 R2, 03 staleness (x-scale −5..5, no `:segments`) | §1.2, §7.2 |
| 01 R3, M7 (replay index contract) | separate `:params` index; `index-stays-nil-for-a-param-only-show-test` |
| 01 R4, M2, 02 R1–R5, 03 R3, M3 (copies, partners, delete, trim, split) | envelopes ride with clips (§7.3); no partners; P2 orphan rule; `flatten-chain` avoided (`track-effect-owners` walks disabled effects) |
| 01 R6, M3, 02 R17, 03 M2, M10 (snap-back, length) | §7.3, §7.4 hold; curve made over max(16, effective length) |
| 01 R7, R9, R10 | `::number-specs` cache, scorecard row; `Math/round` → long; point edits are one op on release, not live events, and the index rebuilds only on a new cue |
| 01 R8, D7 | §8 P1.1 |
| 01 M1, M4, M5, M6 | §7.1, §9.2, Q1 |
| 02 R6, 03 R1 (Automate unreachable) | the card menu (§4) |
| 02 R7 (card disappears) | `selection-target` `:owner` |
| 02 R8, 03 R2 (resolution) | 96 px rows, readout, Shift ¼ |
| 02 R9 (lock) | §1.7, Q2 |
| 02 R10–R13, R16 | §7.8; `:snap` in `gesture-view`; handles in `draw.clj`; model mints ids; idx-scoped ids |
| 02 R14, R15, 03 R4, M1 | §9.2; NEW namespace (§3); `:curve-of` + P2 reuse |
| 03 R5, R7, R8 | §9.2; modulator fields excluded (§9.4) |
| 02 M9, 03 M8, M9 | out of scope (§9.4) |

### 9.4 Out of scope, alternatives considered

- **Out of scope (Future):**
  - `:bool`/`:choice` params: Blackout's switch is BLACKOUT items' job.
  - Modulator fields: automating `:period` jumps the wave's phase, `modulator_evaluators.clj:26-27`; `:min`/`:max` come later.
  - Preset (generator) params: the frame cache is *unverified*.
  - Zone-stage effects: safety stage, owner's yes.
  - BPM and FX items: FX ids are grid copies.
  - Recording param moves.
  - Copy/paste between curves.
  - Ableton offset mode (`:mode :offset`, D2's later option).
  - A point marquee.
- **Alternatives considered:**
  - One `:automation` item type for clips too, with a partner rule (the old plan): it fails audit-02 R1–R5, and the fixes cost about 150–250 lines.
  - Ableton lanes folded under every track: as above, and it doesn't fix clip copies.
  - Native-unit values: every reader would need the effect registry (D4).
  - An Automate button per row: unreachable in Visual and keyframe modes (D5).
  - Alt-drag bend: Alt starts a range (`gesture.clj:62-63`); D9 uses named shapes instead.
- **Replace or refactor (rule 12):** refactor in place. `finite-point?` moves to the NEW namespace with its six callers updated in the same commit. Every other change extends an existing function.

## 10. Lanes and merge order

One agent, phases in order: they share `model.clj`, `layout.clj`, `canvas_input.clj` and C-4. Each phase merges through the integrator (the `integrate` skill), which runs the full gate, and after P2 also `TAKES_FUZZ_SEEDS=200`.

| Phase | Branch | Owns (files, interfaces) | Focused tests | Size | Merges after |
|---|---|---|---|---|---|
| P1 (steps: 1.1 pins → 1.2 C-4 → 1.3 engine → 1.4 ops → 1.5 rows and draw → 1.6 gestures → 1.7 menu and handlers → 1.8 TestFX) | `param-automation/p1` | C-4; `timeline/automation.clj` (NEW); `effects.clj`, `playback.clj`, `replay.clj`, `show_time.clj`, `frame_service.clj`, `model.clj`, `layout.clj`, `recording.clj` (the move only); `timeline/{draw,canvas_input,gesture,drop,header,device_chain,inspector}.clj`, `timeline_editor.clj`, `css/canvas.clj`, `css/timeline.clj`, `events/handlers/timeline.clj`, `subs.clj`; fixtures and the frames golden | §8 P1.1 and P1 | L (about 700 src lines) | the owner says go |
| P2 (steps: 2.0 the automation maths below effects (review-p1-04 #5) → 2.1 orphans → 2.2 lane reuse → 2.3 draw mode → 2.4 indicator and dimmed ∿ → 2.5 override and Re-Enable → 2.6 drawn fader curves) | `param-automation/p2` | `automation.clj`, `model.clj` normalize and ops, `canvas_input.clj`, `toolbar.clj`, `header.clj`, `device_chain.clj`, `effect_parameter_editor.clj`, `effect_param_ui.clj`, `modulator_param_control.clj`, `events/handlers/chain/core.clj`, `events/handlers/modulator.clj`, `css/canvas.clj`, `takes_walk_test.clj`, C-4.3 | §8 P2 | M (about 480) | P1 |
| P3 | `param-automation/p3` | `automation.clj`, `replay.clj`, `canvas_input.clj`, `draw.clj` | §8 P3 | S–M | P2 |
