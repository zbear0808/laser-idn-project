# Parameter automation: draw a curve for an effect's parameter in a show (PA)

**Status:** Landed via `ableton-timeline` (`146bd13be` + Q-A1/Q-A3 follow-up; P1 landed `fe57ab99`, P2 landed `c6216c48`, P3 landed `21aa1690`, P4 landed `29ccda4c`; plan `plans/2026-12-24-ableton-timeline/` deleted once done).   **Last verified against:** `146bd13be`
**Depends on:** none (performance-recording P2's `:automation` item is on master)   **Supersedes:** none   **Related findings:** `00-audit.md` (audit-01 R1–R10, M1–M7; audit-02 R1–R17; audit-03 R1–R8, M1–M10; all mapped in §9.3); consolidation-review 13 #10 (this plan no longer names `quantize-items`)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. **NEW** marks what doesn't exist. Short names (`c1`, `e1`, `t1`, `a3`) stand for uuids. "Own beat" is a clip's `beat − :timeline/start + :timeline/offset` (`playback/clip-timing-ctx`, `timeline/playback.clj:52-74`).

**Deleted once finished (2026-12-24):** `00-audit.md`, `audit-01-engine.md`, `audit-02-editing.md`, `audit-03-scope-ux.md`, `brief-audit.md`, `review-p1-01-engine.md`, `review-p1-02-model.md`, `review-p1-03-views.md`, `review-p1-04-quality.md`, `review-p2-01-engine-model.md`, `review-p2-02-views.md`, `review-p2-03-quality.md`, `review-p3-01-gestures.md`, `review-p3-02-look.md`, `review-p3-03-quality.md`, `review-p4-01-engine.md`, `review-p4-02-ui.md`, `review-p4-03-quality.md`, `review-p4-04-undo.md`. Read one with `git show 3feab830:plans/2026-12-04-param-automation/@a59b609a<file>`.

## Start here

**Tier 2:** it changes a saved show's shape (NEW C-4 of `docs/RECORDED_SHOWS.md`). No show made before it must keep working (AGENTS.md § No Users Yet): no migration, no version. What it keeps: **a show with no automation renders as today (R-1)**, pinned in step P1.1 before any code changes (§8). No wire, driver or add-on change. It never touches the safety stage: zone-stage effects are not automatable and the hook is in `make-effect-transducer` only (§7.10).

**What the owner asked for:** Ableton-style automation in timeline shows. Pick an effect's number parameter, draw a curve, and the parameter follows it as the show plays.

**The design (owner, 2026-12-10, D1 = hybrid):**
1. **A clip effect's automation is an envelope on the effect instance**, `:automation {:x-scale [[own-beat v] …]}`, read at the clip's own beat. It rides with every clip op that copies or cuts the clip (split, Kept take, comp, Copy to Main Lane, duplicate, trim, move, delete), because `chains/fresh-ids` copies an effect whole. No partner rule.
2. **A track or folder effect's automation is an `:automation` item with `:param {:effect :key}`** on a tall curve track placed just under the owner, one curve track per (effect, parameter). A NEW param index, separate from the replay index, evaluates it once a tick in `cue-render`. No partner rule.
3. **Editing happens in a tall automation lane.** A track curve's lane is lit across the whole timeline. A clip envelope is edited in a derived, unsaved lane row just under the clip's row, with only the clip's span lit and the rest greyed out. The lane header names the kind: "Clip · Scale · X scale" or "Track · Set Hue · Hue".
4. **You pick the parameter** from an "Automate ▾" menu in each device card's header, with a dot on automated parameters.
5. **Touching an automated parameter overrides it, as in Ableton** (owner, Q1). Editing the parameter by hand (its slider, its text field, or ∿) switches its automation off and plays the edited value as a constant. The envelope or curve isn't deleted: it is kept, drawn greyed out, and a Re-Enable button turns it back on. The "off" state is saved with the show, so a parameter stays overridden after Save and Open until it is re-enabled.

**Phases (vertical slices):** after P1 the owner draws breakpoint curves on a clip effect and a track effect. P2 adds the follow-through rules, lane reuse, draw mode, the driven indicator, override and Re-Enable, and drawn fader curves. The rest is re-planned for parity with Ableton Live 12 (the owner, 2026-12-12: "if you aren't sure about what to include or what UI to add, lean towards what Ableton already does for this feature; don't add much extra stuff unless we already talked about it; and don't leave out any core Ableton automation features"). §11 lists every core Ableton feature and where it is.
- **P3, Ableton's breakpoint editing.** Click on the line adds a point, double-click anywhere adds one, a drag on the lane's background selects time (on several lanes at once), a drag from a point moves every selected point, a drag near a line moves that segment, Delete removes what's selected, Shift is fine and locks an axis, Cmd/Ctrl skips the snap, and a point shows its value under the pointer.
- **P4, recording parameter moves.** Turn on Automation Arm (in the track list's corner beside Re-Enable Automation, as Ableton's Control Bar keeps the two side by side; owner, 2026-12-12), press ●, and move any effect's slider in the show: the move becomes its curve or envelope (Ableton's Automation Arm, as touch: it writes while you hold the control and lets go when you do). No track needs arming; nothing is quieted and no take is laid.
- **P5, the envelope commands.** Right-click a point for Edit Value…, the lane for Add Value…, a selection for Simplify Envelope, Cut, Copy, Paste and Duplicate (onto another parameter too), and the lane header for Delete Automation and Clear All Automation.
- **P6, curves, shapes and transforms.** Alt-drag a segment to curve it, Insert Shape (sine, triangle, saw, inverse saw, square, the ramps, ADSR) over a selection, and the stretch and skew handles round a selection.
- **P7, the lanes and the drawing grid.** Automation Mode (A) shows and hides every lane, a track folds its lanes, − hides one lane, the lane header's device and parameter choosers (with Show Automated Parameters Only) switch what a lane shows, draw mode draws steps as wide as the grid (freehand with Cmd/Ctrl or the snap off), and holding B draws for one stroke.
- **P8, Modulation envelopes on clips.** Switch a clip's envelope row to Modulation and draw: the parameter moves relative to its value (a level scales, a centred parameter swings like Pan, the rest add like Transposition), on the clip's own effects or its track's, over whatever the static value, a track curve or ∿ gives.

**P4 is done** on `param-automation/p4`, from master `21aa1690`: the Automation Arm option `9a5268a7`, `param-recording` `92721b63`, the clock and render plumbing `a965534f`, no override while recorded `2956741d`, the pass's write `5c84b1f2`, the walk's touch step `8bfaa282`, the modulatable slider's press `ce37c0b4`, the overlay and TestFX `a5c90fa0`, the arm in the track list's corner `a432f43b`, C-4.6 `81516f36`, deslop `74f9965c`. Its tests, what Live's manual settled, its deviations (the arm sits beside Re-Enable Automation, not beside ●, to keep the top bar's width: accepted by the owner) and its fix round (one recording one undo step, a pass write keeping an open press, the review's fixes) are in `as-built-p4.md`; it merges through the integrator, who also runs `RECORD_FUZZ_SEEDS=200`.

**P3 is done** (landed as `21aa1690`), from `b123255f`: `:replace`, `:move-span`, the crossing rule and `:edit-automation` `fce96347`, segment hits and the time selection's state `b513f575`, the gestures `c2b4352b`, double-click, hover readout, guide line and band `078996d7`, Delete and Escape `8b66efec`, TestFX `02f7607a`, deslop `d36838c1`; the integrator's fix round `7f8796b6`…`277d6890`. Its tests, what Ableton's manual settled and its deviations are in `as-built-p3.md`.

**P2 is done** on `param-automation/p2`, from master `60f1626e`: the split `bb693b93`, orphans `d57bf48e`, lane reuse `0268f92b`, draw mode `da228866`, indicator `b6b01184`, override and Re-Enable `03e0c58e` and `6b1e7011`, fader curves `f36971bc`, the takes walk `cfaf1629`. Its tests, frames, what the zone maps removal changed under it, and its deviations are in `as-built-p2.md`; it merges through the integrator, who also runs `TAKES_FUZZ_SEEDS=200`.

**P1 is done** (landed as `fe57ab99`): pins `71c4d7b2`, C-4 `c0e6e65d`, engine `616cf164` and `5c746112`, ops `1b8c8a39`, rows and drawing `cf1a4e9d`, gestures `2e73e340` and `b47d249b`, menu and handlers `c7fea49f`, TestFX `45b00b2b` and `e977c992`, deslop `67ad94b7`. What it built, its tests, speed, frames and deviations are in `as-built-p1.md`.

**Next is P5**, on branch `param-automation/p5` from P4's tree (after it merges, or from `param-automation/p4`): read §4 P5, §7.16–7.17 and §8 P5, and `as-built-p4.md` for what P4 added (`param-recording`, C-4.6, `automation/effects-in`). §1.1–§1.7 describe the code before P1 (at `c41d81cb`); their line numbers are history.

## 1. Current behaviour (file:line)

**1.1 How a parameter moves today.** An effect instance is `{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}}`. A param is a number or a modulator config, resolved once a frame or per point (`make-param-resolver`, `animation/effects.clj:487-537`). Keyframes are a looping or once-from-the-cue animation inside the effect (`animation/keyframes.clj:1-20`, `eval-keyframe` `:215`). `make-effect-transducer` (`effects.clj:277-325`) picks `user-params` from a spatial driver, the keyframes or `:params` (`:314-317`), then `in-declared-ranges` (`:135-145`, private: it clamps modulators, and numbers only when they come from keyframes) and `merge-with-defaults` (`:130`, `:318`). Its chain is `effect-transducers` (`:327-333`) over `chains/flatten-chain`, which skips disabled items (`animation/chains.clj:58-66`). `resolve-effect-params` (`effects.clj:571-597`) serves only zone-stage effects: `run-zone-stage` (`services/frame_service.clj:317`) and the Map cycle (`services/show_clock.clj:234`). Nothing sets a parameter from a position on the show's timeline.

**1.2 Real ranges.** `:scale` and `:smart-size` declare `:x-scale` **−5..5** (`animation/effects/shape.clj:29-34`, `:109-114`), and open in Visual mode (`:45-47`, `:126-127`). `:set-hue`'s `:hue` is 0..360 (`animation/effects/color.clj:126-140`). The only `:int` params are `:decimate`'s `:kpps` 1..100 and `:fps` 5..120 (`animation/effects/points.clj:31`, `:34`). There is no `:segments` param. Every number param has a range (audit-01's probe).

**1.3 The recorded fader curve (PR-P P2).** `{:type :automation :slot :slider-1 :points [[own-beat v] …]}` (C-2, `docs/RECORDED_SHOWS.md:30`). `replay/fader-slots` (`timeline/replay.clj:113-115`); `automation-index` (`:135-147`) keeps `:slot` items only (`:139`), as double arrays; `index` (`:149-184`) is nil unless something replays (R-6); `curve-at` (`:327-339`) and `automation-at` (`:341-358`) play a slot inside its item's span only. `index-replays` (`animation/show_time.clj:410-456`) rebuilds the index when the cue isn't `identical?` (`:428`); `active-runs` attaches `:replay` only when the index is non-nil (`:626-628`). `cue-render` (`frame_service.clj:347-404`) takes its replay branch on `(:index replay)` (`:376`): BLACKOUT first (`:379`), fader curves (`:386`). `model/finite-point?` (`timeline/model.clj:607-614`) checks a point. Drawing: `layout/automation-points` (`timeline/layout.clj:367-397`), `draw-clip!` (`views/components/visual_editors/timeline/draw.clj:55-110`, polyline `:86-91`, no handles). `replay/thin` (`replay.clj:392-407`) is Ramer–Douglas–Peucker. Only a recording pass writes points (`automation-items`, `:412-429`).

**1.4 What copies a clip.** `split-clip` (`model.clj:826-837`, right half through `chains/deep-copy-item`), `cut-out` (`:847-858`), `lane-copy` and `main-copy` (`:884-892`) for Kept takes, comp and Copy to Main Lane (`canvas_input.clj:143-148`), `duplicate-clips` (`:794-800`), the overdub's `refresh-ids` (`timeline/recording.clj:1160`, renews only the item's `:id`). `chains/fresh-ids` (`chains.clj:191-212`) renames every uuid `:id` inside what it copies. `trim-start` moves start and offset together (`model.clj:221-236`); `trim-end` changes length only (`:238-244`). `delete-tracks` (`:1085-1096`) and `:remove-effect` (`:1196`) don't look at anything naming the removed effects. `with-partners` (`:706-725`) is symmetric.

**1.5 The editor.** Rows: `layout/metrics` (`layout.clj:19-32`: `:track-h 36`, `:clip-inset-y 3`, `:take-h 30`), `rows` (`:74-130`, derived take rows `take-rows` `:49-72`), `hit-test` (`:428-472`), `edge-of` (`:413-418`, 6 px). Canvas input is pure in `canvas_input.clj`: `gesture-view` passes `:view :rows :selection` only (`:13-14`), `preview-value` rebuilds rows (`:16-33`), `on-press` (`:52-86`, which selects the row's track on every press, `:62-63`), `on-release` (`:96-120`), `on-hover` (`:122-131`), `on-key` (`:170`, Escape `:183-186`). Gestures: `gesture/start` (`gesture.clj:45-111`, Alt starts a range, `:62-63`), `update` (`:129`, Shift = no snap `:131-139`, `:to-track` landing `:143-152`), `finish` (`:169`), `preview` (`:209`). The canvas value is built in `editor-body` (`timeline_editor.clj:410-570`, value `:493-507`); lanes are painted in `draw-lanes!` (`:49-74`) and `draw-clips!` (`:120-159`). Canvas colours come from `laser-show.css.canvas` (`css/canvas.clj:42-82`), built from `theme/base-colors` and `theme/semantic-colors`; `draw.clj` requires it as `cc` (`draw.clj:12`). Header rows: `header-row` (`header.clj:233`), `take-header-row` (`:373-413`), `header-column` (`:415`); their CSS is `css/timeline.clj` (take row `:141`).

**1.6 Picking and editing params.** `effect-card` (`device_chain.clj:39-92`, header `:50-77`, ids by index such as `timeline-device-remove-<idx>` `:76`) renders `effect-parameter-editor` (`views/components/effect_parameter_editor.clj:69`; no modulator rows with keyframes on, `:147`). `custom-param-renderer` (`views/components/effect_param_ui.clj:39`) draws Visual editors with no per-param row (`:92-95`). `modulate-toggle` (`modulator_param_control.clj:288`), `visual-editor-modulator-header` (`:297`), `modulator-param-control` (`:359`). `selection-target` (`inspector.clj:51-75`) makes a selected curve `:kind :automation`, so `device-chain` shows a hint instead of the card (`device_chain.clj:159-163`).

**1.7 Events and the lock.** `:timeline/apply-op` → `handle-apply-op` (`events/handlers/timeline.clj:149-154`, routed `:703`) → `op-effects` (`:143-147`, undo label `model/op-label` `:1359`) → `apply-op-to-state` (`:132-141`) → `prune-selection` (`:108-130`). `model/apply-op` (`:1338-1354`) normalizes after every op (`normalize-timeline-cue` `:484-517`, also on load: `state/persistent.clj:315-316`). UI state lives at `view-path` (`timeline.clj:47`); `select-items` `:201`, `clear-selection` `:217`, `set-cursor-beat` `:233`. **The show lock does not refuse `:timeline/apply-op`**: `blocked-events` (`events/show_lock.clj:34-71`) lists timeline target edits only, while it refuses `:edit/undo`.

**1.8 The editor as P1 and P2 left it (at `80bead59`).**
- **Hits.** `layout/hit-test` (`timeline/layout.clj:605`) gives an envelope row's `{:type :envelope :lit? :beat :value :point}` (`envelope-hit` `:575`) and, on a curve row, `:point` on the sole-selected curve item (`near-point` `:559`, `:point-px 5`, `metrics` `:22`). Nothing hits a segment.
- **Gestures** (`gesture/start`, `views/components/visual_editors/timeline/gesture.clj:95`). `point-start` (`:73`) makes `:point` (a click removes it, a drag moves that one point, `point-step` `:198`) or `:add-point` (a click anywhere in a lit span adds a point at the pointer's value; a drag adds nothing). Shift means no snap (`snapped` `:69`) and ¼ vertical (`:203`). `move-point` (`timeline/automation.clj:242`) keeps a moved point between its neighbours. A press on a sole-selected curve item's body (`:122`) adds on a click and moves the item on a drag. Alt on a track or take row starts a clip range (`:134-135`), and a curve track's row is `:kind :track`, so Alt on a curve row starts a range today. In draw mode a drag samples the pointer freehand and thins it into one `:draw` edit (`draw-step` `:216`, `replay/thin` `timeline/replay.clj:422`).
- **Canvas input** (`canvas_input.clj`). `on-context-menu` (`:182`) shows the clip menu (`clip-menu-items` `:153`) on any clip, a curve item included, and nothing elsewhere. `on-key` (`:197`): Delete and Backspace delete the clip selection with or without the shortcut (`:254`), the shortcut with D duplicates clips (`:219`), with A selects them (`:247`), the arrows nudge (`:257`, `:262`), a bare B toggles draw mode (`:216`). The canvas claims `#{:space :escape :delete :back_space :left :right :enter :b}` (`timeline_editor.clj:531`). `interactive-canvas` passes `{:shift? :shortcut? :alt?}` and no click count (`extract-event-info`, `views/components/visual_editors/canvas_interaction.clj:100`, `:113-115`); its hover takes only `:hover-id` and `:cursor` (`:606`); it has no key-release callback.
- **Edits and ops.** `automation/edit-points` (`automation.clj:274`): `:add`, `:move`, `:remove`, `:draw`. `:set-envelope` (`model.clj:1264`) and `:set-automation-points` (`:1280`) apply one edit each and re-enable their parameter. Labels: `op-label` (`:1550`).
- **Segments are straight.** `param-curves/value-at` (`animation/param_curves.clj:34`) is linear. Normal form keeps a keyword third element (`normal-point`, `automation.clj:49`); nothing writes one.
- **Lanes.** Each curve track is a row, always shown (`layout/rows` `:105`, `curve-row-keys` `:92`); one envelope row opens at a time (`with-envelope-row` `:194`). Its header is a label and a close × (`envelope-header-row`, `header.clj:479`); a curve track's menu is Mute, Colour and Delete Track (`curve-context-menu` `:112`). The show's Re-Enable sits in the track list's corner (`header-column` `:503`, `:534`).
- **No clipboard for points.** `state.clipboard/clipboard-types` (`state/clipboard.clj:31`) has no timeline type; copy writes `[:ui :clipboard]` and the `:clipboard/write` effect (`events/core.clj:401`, `:943`).

**1.9 How a recording records a fader today (the machinery P4 reuses).**
- **Arm.** A leaf track's `[:record :input]` roles (`recording/roles`, `timeline/recording.clj:53`, Records ▸ `records-menu` `header.clj:52`); `routes` (`recording.clj:118`) maps each role to its armed tracks. Record refuses with no route (`refusal` `:364`); `start-plan` (`:419`) makes the session.
- **The clock** (`show-time/step`, `animation/show_time.clj:495`, call `:546`) runs `clock-step` (`recording.clj:866`) with the tick's app state and fader values. `boundary` (`:647`) opens and closes passes (loop wraps, jumps, Punch: `punch-opens` `:630`); `sample-faders` (`:798`) adds `[pos v]` to the open pass's `:samples` each tick; `close-samples` (`:787`) ends a run at its pass's end; `pass-report` (`:822`) sends them.
- **The write.** `:recording/pass-ended` → `handle-pass-ended` (`events/handlers/recording.clj:159`) → `write-pass` (`recording.clj:1204`) → `pass-takes` (`:1037`), whose fader samples become `:automation` items (`replay/automation-items` `replay.clj:444`, thinned at `thin-epsilon` `:439`) → `lay-takes` (`:1159`), a take per routed track (`model/add-take` `model.clj:1035`), all one document change, "Record Take n". In replace mode `pass-quiet` (`:131`) quiets every routed track's items.
- **The render.** `tick!` (`services/show_clock.clj:230`) makes the render state, with a visual editor's drag applied (`live-state` `:221`, `events/live_edits.clj:112`), after `show-time/step` (`:262`); `render` (`:115`) gives the recorded show's run its `:pass` (`:123-130`).
- **A hand edit.** A slider press is one history transaction: `slider-press!` (`views/components/gesture.clj:114`) begins it, the release commits it, and `history/gesture-id` (`state/history.clj:482`) names the open one. A visual editor's drag reaches app state only at its release (`events/live_edits.clj:1-20`), but every tick's render state has it. Every effect-parameter edit comes from the UI (`:chain/update-param`, e.g. `effect_parameter_editor.clj:121`); no MIDI or OSC control drives one.
- **While recording**, a hand edit of an automated parameter overrides it (`with-automation-override`, `events/handlers/chain/core.clj:18`), and nothing records it.

**1.10 An earlier answer on arming.** Performance recording's Q-P5: "Automation Arm: A, as recommended: per track, as you arm any track (PR-R's model). Not taken: B, one global Automation Arm button, as in Ableton (25.1)" (`plans/2026-12-02-performance-recording/04-replay-and-automation.md@e842569c` §13). It armed the faders, and still does; parameters take Ableton's one Automation Arm instead (Q5 = b, §9.1).

## 2. Root cause

Every time-varying value lives inside the effect and runs on the cue's loop clock (modulators, keyframes), so nothing can say "this value at this beat of the show". The arrangement curve that exists (the `:automation` item) can only name a fader slot, only a recording writes it, and its span-bounded play rule hands back to a live fader, which a parameter doesn't have.

**After P2 (for P3 on):** a lane edits one point at a time. There is no selection on a lane (only the clip selection and the take lanes' comp range, `handle-select-range`, `events/handlers/timeline.clj:307`), no hit on a segment, no automation menu, no clipboard type for points, and no way to record a parameter: a hand edit while recording overrides (§1.8–1.9). Every later command (Delete, Cut, Copy, Paste, Simplify, shapes, stretch, a recorded touch) is "replace the points of a lane between two beats", which `edit-points` can't say: its only span edit is `:draw`, which keeps no value at the span's edges (`drawn-over`, `automation.clj:265`).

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
| `automation/edit-points` (`automation.clj:274`), `:set-envelope`, `:set-automation-points` (`model.clj:1264`, `:1280`) | P3+: every new edit is a new `:edit` kind here, so the ops, their re-enable and their undo label stay one place |
| `automation/governing` (`automation.clj:172`), `driving` (`:295`) | P3+: which curve item a span edit on a curve row edits; P4: which clips a recorded clip effect writes into |
| `layout/envelope-points`, `value-y`, `y-value` (`layout.clj:503`, `:488`, `:495`) | P3: the segment hit and the selection band use the same geometry as the handles |
| `handle-select-range` and `:range` (`events/handlers/timeline.clj:307`), `draw-range!` (`timeline_editor.clj:103`) | P3: the pattern (snapped, UI state, drawn as a band) for the automation time selection, which is its own key so comping never sees it |
| `prune-selection` (`events/handlers/timeline.clj:108`) | P3: also drops a lane that is gone from the time selection |
| `state.clipboard` (`state/clipboard.clj:31`, `payload` `:148`, `accepts?` `:176`), `:clipboard/write` (`events/core.clj:401`) | P5: a NEW `:automation` clip type; no new effect |
| `views/dialogs/quantize_settings.clj`, root's dialog table (`views/root.clj:185`) | P5: the pattern for the Edit Value dialog |
| `replay/thin`, `thin-epsilon` (`replay.clj:422`, `:439`) | P5 Simplify (moved below `animation/` first, §4 P5); P4 thins a recorded touch as a fader's samples are |
| `recording/roles` (`recording.clj:53`), `routes` (`:118`), `boundary` (`:647`), `sample-faders` (`:798`), `close-samples` (`:787`), `pass-report` (`:822`), `write-pass` (`:1204`) | P4: Automation Arm is one more Record option beside them and adds no role; touches are sampled where faders are, per pass, and written in the pass's one document change, so Punch, the loop's passes, count-in, Stop and undo work as they do for faders |
| `history/gesture-id` (`state/history.clj:482`), `live-edits/tick-state` (`events/live_edits.clj:112`) | P4: a touch lasts as long as the press's transaction; the values come from the tick's render state, so a visual editor's drag records as it moves |
| `with-automation-override` (`chain/core.clj:18`), `chain-paths/show-of-edit` (`animation/chain_paths.clj:46`) | P4: the one place that decides "override" or "record" |
| `effects/automated` (`effects.clj:184`) | P4: a touched key plays its hand value, as an `:automation-off` key does |
| `cue-render`'s `:param-automation` (`frame_service.clj:341`, `:376`), `render`'s `:pass` (`show_clock.clj:123-130`) | P4: how the touched keys reach a show's render |
| `draw-point-handles!`, `held-line`, `clipped!` (`draw.clj:193`, `:202`, `:183`) | P3: the selection band and guide line; P6: the transform handles |
| `header-column` (`header.clj:503`), `curve-context-menu` (`:112`), `envelope-header-row` (`:479`) | P5: the lane menus; P7: Automation Mode beside Re-Enable, the choosers, fold and hide |

**NEW namespace, justified (rule 3):** `laser-show.timeline.automation`. `model.clj` is 1,405 lines, and the shared point code (normal form, reading, edits, labels) is used by the model, `effects.clj`, `replay.clj`, layout, gestures and handlers. It must not require `timeline.model`: `effects` requires it, and `model → cue-chains → presets` would close a cycle back to `effects`. So it requires only `cue-timing`, `chains`, `takes` and `interpolation`, and `model/finite-point?` moves into it (rule 12 refactor; callers `layout.clj:377`, `replay.clj:140`, `:423`, `recording.clj:1535`, `:1541`, `:1581`).

**NEW namespace for P4, justified (rule 3):** `laser-show.timeline.param-recording`. `recording.clj` is 1,743 lines and the touch rules (which effects a pass records, when a touch starts and ends, what it writes) are their own concept; `recording.clj` calls it from `clock-step`, `pass-report` and `write-pass`, and `with-automation-override` calls its `records?`. It requires `automation`, `model`, `effects` and `state.history` (for `gesture-id`, a pure read), never `recording`.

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

**P3: Ableton's breakpoint editing and the time selection** (§7.11–7.13; gestures and keys in §9.2's table)
- `laser-show.timeline.automation` (existing):
  - `edit-points` (`:274`) gains `:replace {:span [lo hi] :points pts}` (the points strictly inside the span go, `pts` go in, and the old values at `lo` and `hi` stay as edge points, so nothing outside changes; `:points []` is Delete) and `:move-span {:span [lo hi] :by [db dv] :edges? bool}` (every point in the span moves by `db` beats and `dv` value; `:edges?` first adds a jump at each edge so the span moves as a block).
  - `:move` (`move-point` `:242`) no longer stops at a neighbour: a point dragged over one removes it (Ableton, "Editing Breakpoints"). `:move-span` does the same with the points it lands on.
- `laser-show.timeline.model` (existing): NEW op `:edit-automation {:edits [op …]}` applies several `:set-envelope` and `:set-automation-points` ops (one per lane) as one undo step; it joins `op-types` (`:1433`) and `op-label` (`:1550`), labelled by its first edit ("Move Automation", "Delete Automation" …). New `:edit` labels: `:replace` "Edit Automation", `:move-span` "Move Automation".
- `laser-show.timeline.layout` (existing):
  - `metrics` (`:22`) gains `:near-px 12`.
  - `hit-test` (`:605`) adds, on an envelope row's lit span and on a curve row's sole-selected item (or a curve row's held line, `draw-curve-lane!`'s): `:segment i` when the line between points i and i+1 (−1 before the first, n−1 after the last) is within `:point-px`, and `:near-segment i` within `:near-px`. A point still wins.
  - NEW `lane-id [row]`: an envelope row's `:id` (`[:envelope c e k]`), a curve row's track id; NEW `selection-band [view row sel]` gives the band's `[x0 x1]` on a row in the time selection.
- `views/.../timeline/gesture.clj` (existing):
  - `start` (`:95`): NEW kinds `:segment` (move a segment or the selection it is in) and `:time-select`; `:add-point` on a segment becomes a point press that adds on click and drags the new point; a background drag is `:time-select`; a press on a sole-selected curve item's body follows the lane rules (`:122`; a drag selects time, the edges still trim). A curve row no longer starts a clip range on Alt (`:134`).
  - `point-step` (`:198`) and the new segment step: Shift locks the axis the pointer has moved further on and moves the value ¼; the shortcut skips the snap; a point in the time selection moves every selected point.
  - `finish` (`:267`) returns `{:select-automation {:lanes :start :end}}` for a time selection, `{:op {:op :edit-automation …}}` for a multi-lane move.
- `views/.../timeline/canvas_input.clj` (existing):
  - `gesture-view` (`:14`) adds `:auto-selection`.
  - `on-press` (`:62`): a double-click (NEW `:click-count` in the modifiers) on a lane adds a point at the pointer; a click on the background clears the time selection and sets the cursor.
  - `on-release` (`:109`) dispatches `:timeline/select-automation`.
  - `on-hover` (`:134`) returns NEW `:preview-value` with `:readout` over a point (its value) or a segment (the nearest point's, as Ableton shows).
  - `on-key` (`:197`): with a time selection, Delete and Backspace dispatch `:timeline/delete-automation-selection` and Escape clears it first (before it closes the envelope).
  - `preview-value` (`:27`) draws the readout and a vertical guide line at a dragged point's beat.
- `views/components/visual_editors/canvas_interaction.clj` (existing, shared): `extract-event-info` (`:100`) adds `:click-count` (`MouseEvent/getClickCount`) to `:modifiers`; `:on-mouse-moved` (`:606`) paints a hover's `:preview-value`. Other canvases ignore both.
- `views/.../timeline/draw.clj` (existing): NEW `draw-selection-band!` (the selected span on each selected lane, `cc/tl-auto-selection`), the guide line, and the hover readout (`draw-readout!` `:301`).
- `laser-show.css.canvas` (existing): NEW `tl-auto-selection` (selection colour at 0.25, from the theme maps).
- `laser-show.events.handlers.timeline` (existing): NEW `:timeline/select-automation`, `:timeline/clear-automation-selection`, `:timeline/delete-automation-selection` (§6). `handle-select-items` (`:253`) keeps `:auto-selection` only while its lanes are still shown; `prune-selection` (`:108`) drops a gone lane; `handle-close-envelope` (`:228`) drops the envelope row's lane.

**P4: recording parameter moves (Ableton's Automation Arm, as touch)** (§7.14–7.15; Q5 = b, §9.1)
- `laser-show.timeline.param-recording` (**NEW**, §3):
  - `recorded-effects [cue]` returns `#{effect-id}`: every top-level effect of every clip in the show (main lane or take lane) and every track's and folder's effect; never a zone-stage effect (`effects/zone-effect?`, `effects.clj:75`), and only its number parameters (`effects/number-specs` `:160`). No track is armed for it: Ableton's Automation Arm records every control of the Set.
  - `records? [state show-id e]`: Automation Arm is on (`[:recording :settings :automation-arm?]`), a session records `show-id`, it has no `:stop`, and `e` is in `recorded-effects`.
  - `touch-step [prec cue history pos open?]` returns the recording runtime's param part one tick on (§7.14): it compares the number params of `cue`'s recorded effects with the last tick's, opens a touch on a change, keeps it while the history transaction open at its start stays open, and, while a pass is `open?`, adds `[pos v]` (v 0..1, `param-curves/unscaled`) to that pass's run. With the arm off it opens nothing and ends every open touch.
  - `touched [prec]` returns `{e #{k}}` of the open touches.
  - `pass-writes [cue runs]` returns the `:edit-automation` edits of a pass's runs (§7.15), thinned with `thin` at `thin-epsilon`.
- `laser-show.timeline.recording` (existing):
  - `default-settings` (`:70`) gains `:automation-arm? false`.
  - `refusal` (`:364`): "Arm a track to record" only when no track is armed **and** Automation Arm is off. With the arm on and nothing armed, Record records automation only (Ableton records automation with no track armed).
  - `clock-step` (`:866`) runs `param-recording/touch-step` after `sample-faders`, with its inputs' NEW `:live` cue and the tick state's `:automation-arm?`; `close-pass` (`:593`) closes the open runs at the pass's end; `pass-report` (`:822`) sends `:param-runs`.
  - `write-pass` (`:1204`) applies `pass-writes` to the show after `lay-takes`, in the same document change; its label is "Record Take n" with a take, NEW "Record Automation" without one.
  - Unchanged on purpose: `roles` (`:53`), `routes` (`:118`), `pass-quiet` (`:131`) and `lay-takes` (`:1159`). Automation adds no role and no route, so it quiets nothing and lays no take; the faders keep their per-track roles (Q-P5).
- `laser-show.events.handlers.recording` (existing): `handle-set-option` (`:122`) takes `:automation-arm?` (a boolean), as it takes `:overdub?`.
- `laser-show.state.domains` (existing, `:89`): the `:settings` default and doc gain `:automation-arm?`. Session state kept over New and Open with the other Record options (`state/persistent.clj:247-248`), never saved in a project. (Whether Live saves Automation Arm with the Set is *unverified*; the other Record options here aren't saved, and an arm that came back on with a show could write by surprise.)
- `views/.../timeline/recording.clj` (existing): `record-controls` (`:69`): ● is enabled with the arm on and no armed track (`:99`), and its tooltip says what it will record. NEW `#timeline-automation-arm` (tooltip "Automation Arm: record parameter moves", lit red while on) sits in the track list's corner beside Re-Enable Automation (`header/automation-arm-toggle`), Ableton's Control Bar pair (owner, 2026-12-12: beside ● it tucked the top bar at 1280 px). `recording-overlay` (`:254`) draws each open run on its parameter's lane (a curve row, or the open envelope row) as it records, as `pass-samples` (`:227`) draws a fader's.
- `laser-show.animation.show-time` (existing): `step` (`:495`) passes its inputs' NEW `:live` to `clock-step` (`:546`).
- `laser-show.services.show-clock` (existing): `tick!` (`:230`) makes `live` (`live-state`, `:221`) before `show-time/step` (it reads only state and wall time) and passes the recorded show's cue from it as `:live`; `render` (`:115`) gives the recorded show's run NEW `:automation-touch (param-recording/touched rec)`, beside `:pass` (`:123-130`).
- `laser-show.services.frame-service` (existing): `cue-render` (`:341`) puts the run's `:automation-touch` on the ctx beside `:param-automation` (`:376`); `apply-show-look` (`:408`) gets neither.
- `laser-show.animation.effects` (existing): `automated` (`:184`) skips a key in `(get (:automation-touch timing-ctx) (:id instance))` as it skips `:automation-off`. No change when the ctx has none.
- `laser-show.events.handlers.chain.core` (existing): `with-automation-override` (`:18`) overrides nothing for an effect `param-recording/records?` names: the touch plays it, and the pass writes it.
- `docs/RECORDED_SHOWS.md` (existing): C-4 gains C-4.6 "Recorded parameter moves" (§7.14–7.15).

**P5: the envelope commands** (§7.16–7.17)
- Step 5.0, first (review-p4-03 #8): split `timeline/recording.clj`'s overlay support (`sp-*`, `draw-passes`, `fader-spans`, `pass-spans`, about `:1465-1624`) into NEW `laser-show.timeline.recording-draw`. Its only callers are the view and the tests, so no require cycle; a move in place (rule 12), pinned by `recording-spans-test` and `timeline-record-test`'s overlay tests. In the same step (review-p4-03 #5): keep a pass's open parameter runs on the pass (`[:passes n :param-runs]`, as a fader's `:samples` are), with only the touches in the runtime's `:param`, so `close-pass` closes both with one rule and the overlay reads both the same way.
- `laser-show.animation.param-curves` (existing): `thin`, `thin-run` and `thin-epsilon` move here from `timeline.replay` (`replay.clj:390-441`), so `automation` can simplify without requiring `replay` (a cycle). Callers: `gesture.clj:216-220`, `replay.clj:444`, `recording.clj` (`fader-spans`, `:1557`). A pure move (rule 12): `replay-test/thin-test` (`replay_test.clj:364`), `thin-keeps-every-sample-within-epsilon-test` (`:397`) and `replay-golden-test` pin it. NEW `simplify-epsilon` 0.01.
- `laser-show.timeline.automation` (existing): `edit-points` gains `:simplify {:span}` (the points in the span thinned at `simplify-epsilon`, the first and last kept) and `:shift-values {:indices :dv}` (Edit Value on a selection: every listed point moves by `dv`). NEW `span-clip [pts origin [lo hi]]` returns the clipboard's points of a span (beats from `lo`, the edge values added), and NEW `without-envelope [cue c e k]`, `without-curves [cue e k]` for Delete Automation.
- `laser-show.timeline.model` (existing): NEW ops `:delete-automation {:clip-id? :effect-instance-id :param-key}` (an envelope key, or every `:param` curve of (e,k); the curve track stays, as P1 keeps it), `:clear-automation {:track-id | :clip-id | :effect-instance-id}` (every envelope and curve of a track's or folder's effects, a clip's, or one effect's). Labels "Delete Automation", "Clear Automation".
- `laser-show.state.clipboard` (existing): `clipboard-types` (`:31`) gains `:automation` `{:type :automation :lanes [[[b v] …] …] :length L :copied-at ms}`, `b` from the span's start, `v` 0..1; `accepts?` (`:176`) takes it only for a timeline lane.
- `views/.../timeline/canvas_input.clj` (existing): NEW `automation-menu-items [value hit]` (§7.16); `on-context-menu` (`:182`) shows it on an envelope row's lit span and on a curve row, followed on a curve item by the clip menu's Split at Cursor and Delete. `on-key` (`:197`): with a time selection, the shortcut with C, X, V and D copy, cut, paste and duplicate it; with no time selection and a lane open (the envelope row, or a sole-selected curve), the shortcut with Delete or Backspace is Delete Automation.
- `laser-show.views.dialogs.automation-value` (**NEW**, as `quantize_settings.clj`): a field in the parameter's units, OK and Cancel, for Edit Value… and Add Value…; mounted in root's dialog table (`root.clj:185`).
- `views/.../timeline/header.clj` (existing): `envelope-header-row` (`:479`) gains a context menu (Delete Automation, Clear Automation of This Clip, Clear Automation of <effect>); `curve-context-menu` (`:112`) gains Delete Automation, Clear Automation of <track>, Clear Automation of <effect>.
- `laser-show.events.handlers.timeline` (existing): NEW `:timeline/copy-automation`, `:timeline/cut-automation`, `:timeline/paste-automation`, `:timeline/duplicate-automation`, `:timeline/open-automation-value`, `:timeline/apply-automation-value`, `:timeline/close-automation-value` (§6).

**P6: curved segments, shapes, stretch and skew** (§7.18–7.20; Q3 = a)
- `laser-show.animation.param-curves` (existing): `value-at` (`:34`) reads a point's third element `c` (−1..1) as the curvature of the segment after it: `v0 + (v1 − v0)·t^(4^c)`; a straight segment costs what it does now (no `Math/pow`). `docs/RECORDED_SHOWS.md` C-4.1 says so.
- `laser-show.timeline.automation` (existing): `normal-point` (`:49`) keeps a finite third element clamped to −1..1, drops 0 and a keyword. `edit-points` gains `:curve {:index i :c c}` (nil straightens), `:shape {:span :shape}` (§7.19, through `:replace`) and `:transform {:span :from [v-lo v-hi] :to {:handle …}}` (§7.20).
- `laser-show.timeline.layout` (existing): NEW `transform-handles [view row sel]`, the eight handles of the time selection on a row; `hit-test` gives `{:type :handle :handle :top|:bottom|:left|:right|:top-left|…}` over one.
- `views/.../timeline/gesture.clj` (existing): NEW kinds `:bend` (Alt on a segment: drag bends it; Alt and a double-click straightens it) and `:transform` (a handle; Shift fine, Alt mirrors the opposite handle, the shortcut skips the snap).
- `views/.../timeline/canvas_input.clj` (existing): the automation menu gains Insert Shape ▸ (sine, triangle, saw, inverse saw, square; ramp up, ramp down, ramp from min, ramp from max; ADSR); without a time selection a shape fills one grid step from the cursor.
- `views/.../timeline/draw.clj` (existing): curved segments drawn as 16-point polylines; the handles while the pointer is over the selection; the stretch rectangle while dragging.

**P7: the lanes and the drawing grid** (§7.21–7.22)
- `laser-show.timeline.layout` (existing): `rows` (`:105`) skips a curve track while `:automation-shown?` is off, while its owner track or folder is `:automation-folded?`, or while it is `:lane-hidden?`; `with-envelope-row` (`:194`) makes no row while Automation Mode is off.
- `laser-show.timeline.model` (existing): NEW ops `:set-automation-folded {:track-id :folded?}` and `:set-lane-hidden {:track-id :hidden?}` (labels "Fold Automation", "Hide Automation Lane"); `:add-param-curve` and `:add-fader-curve` on an existing hidden lane show it.
- `views/.../timeline/header.clj` (existing):
  - `header-column` (`:503`): NEW `#timeline-automation-mode` toggle beside Re-Enable (Ableton's toggle above the track headers, A).
  - `header-row` (`:292`): NEW `#timeline-track-automation-fold-<index>` on a track or folder that owns curve tracks; on a curve track NEW `#timeline-lane-hide-<index>` (−), and the label becomes a kind tag plus NEW `#timeline-lane-device-<index>` and `#timeline-lane-param-<index>` choosers (the owner's effects, each one's automatable parameters, ● on automated ones, and Show Automated Parameters Only at the bottom).
  - `envelope-header-row` (`:479`): the same choosers, `#timeline-lane-device` and `#timeline-lane-param`, over the clip's top-level effects.
- `views/.../timeline/gesture.clj` (existing): `draw-step` (`:216`) with the snap on draws steps one grid step wide (§7.22); with it off, or the shortcut held, freehand as P2; Shift moves a step's value ¼.
- `views/components/visual_editors/canvas_interaction.clj` (existing, shared): NEW optional `:on-key-released`.
- `views/.../timeline/canvas_input.clj` (existing): a bare A toggles Automation Mode; NEW `on-key-released`: B held through a press toggles draw mode back on release. `timeline_editor.clj:531` claims `:a` too.
- `laser-show.events.handlers.timeline` (existing): NEW `:timeline/toggle-automation-mode` and `:timeline/set-automated-only`; `handle-edit-envelope` (`:220`) and `handle-automate-track-param` (`:232`) turn Automation Mode on and show a hidden or folded lane.
- `laser-show.subs` (existing): `timeline-ui` (`:212`) carries the new UI keys; NEW `lane-choices [context show-id lane]` for the choosers.

**P8: Modulation envelopes on clips** (§7.23–7.24; Q4 = Ableton's Automation / Modulation choice, §9.1)
- `docs/RECORDED_SHOWS.md` (existing): NEW C-4.7 "Modulation" (§7.24's shapes and the rule per kind, §7.23).
- `laser-show.animation.effects.color` and `.intensity` (existing): the parameters that are a level (a gain or a colour amount that dims to nothing at 0) declare NEW `:modulation :scale` in their spec: Intensity's `:amount` (`effects/intensity.clj:23`), Saturation's `:amount` (`effects/color.clj:65`), Color filter's `:r-mult`, `:g-mult`, `:b-mult` (`:90-107`), Set color's `:red`, `:green`, `:blue` (`:161-178`). No other spec changes; the effects pin (`effects-pin-test`) stays green, since nothing reads the key but the hook.
- `laser-show.animation.param-curves` (existing):
  - NEW `modulation-kind [spec]`: `:scale` when the spec says so; `:pan` for a range symmetric about 0 (`:min` = −`:max`); `:add` otherwise (§7.23).
  - NEW `modulated ^double [x m spec]`: base value `x` (in the parameter's units) modulated by `m` (0..1) by its kind, clamped to `[:min :max]`, rounded for `:int`. No allocation.
  - NEW `modulated-config [cfg m spec]`: a modulator config's numeric `:min` and `:max` each through `modulated`, so ∿ rides the envelope; a config without both is left as it is.
  - NEW `neutral [spec]`: the envelope value that changes nothing, 1.0 for `:scale`, 0.5 otherwise.
- `laser-show.animation.effects` (existing): `automated` (`:184`) applies modulation last, after the absolute value (envelope, track curve, touch or `:automation-off`): the instance's own `:modulation {k pts}` at `:clip-own-beats`, and `(get-in timing-ctx [:param-modulation (:id instance)])` (a clip modulating its track's effect). `:automation-off` never stops a modulation. Its early return also checks `:modulation`, so R-1 holds; zone-stage effects stay out (no number specs).
- `laser-show.timeline.automation` (existing):
  - `normal-effect` (`:140`) puts an effect's `:modulation` in normal form as `:automation` is (`normal-envelope` `:72`); `normal-item` (`:146`) does the same for a clip's item-level `:modulation {effect-id {k pts}}`.
  - `automated-keys` (`:322`) is unchanged: a modulation envelope is not automation, so `override-on-edit` (`:369`) never overrides for it (Ableton: "modulation envelopes can only influence this defined value"). NEW `modulated-keys [items]` for the menu's dots.
  - `edit-points` (`:274`) and every P3–P6 edit work on a modulation lane as they do on an automation lane; a modulation edit re-enables nothing.
  - `value-text` (`:217`) gains the modulation text: "80 %" for `:scale`, "+50 %" (of the half range) for `:pan` and `:add`.
  - NEW `modulated-value-at [playing e k beat]`, the readout's value with the modulation applied.
- `laser-show.timeline.model` (existing):
  - `:set-envelope` (`set-envelope` `:1264`) takes a required NEW `:mode` (`:automation` or `:modulation`); every dispatcher passes it (`point-target`, `gesture.clj:61`; P3–P6's edits). `:modulation` on the clip's own effect writes that effect's `:modulation`; on an effect of the clip's track it writes the clip's item-level `:modulation {e {k pts}}`.
  - NEW `modulation-target [cue clip-id e k]` returns `{:clip :effect :spec :on :clip|:track}`: a top-level effect of the clip, or an effect of the clip's own track (`track-effect-owners` `:83`), with a number spec.
  - `normalize-timeline-cue` (`:581`) drops an item-level `:modulation` entry whose effect isn't on the clip's own track any more (moved to another track, or the effect removed), as `drop-orphan-curves` (`:556`) drops a curve.
- `laser-show.timeline.replay` (existing): NEW `modulation-index [cue playing]` returns `{[e k] [clip …]}` of the playing clips whose item-level `:modulation` names an effect of their track, or nil; NEW `modulation-values-at [midx beat]` returns `{e {k m}}` from the clip that covers the window beat (of two, the later start, then the later in show order), read at its own beat. A beat no clip covers gives nothing: the track effect plays unmodulated.
- `laser-show.animation.show-time` (existing): `index-replays` (`:407`) stores NEW `:modulation` beside `:params`; `active-runs` (`:606`) carries it when non-nil.
- `laser-show.services.frame-service` (existing): `cue-render` (`:341`) puts `:param-modulation` on the ctx beside `:param-automation` (`:376`); `apply-show-look` (`:408`) gets neither.
- `laser-show.timeline.layout` (existing): `with-envelope-row` (`:194`) reads the edit's NEW `:mode`; a modulation row has the id `[:envelope c e k :modulation]`, `:mode :modulation`, its `:points` from `modulation-target`, `:static` the kind's neutral value, and a label "Clip · Modulation · Scale · X Scale" ("Clip · Modulation · Track Set Hue · Hue" for a track effect).
- `views/.../timeline/draw.clj` (existing): `draw-envelope-row!` (`:211`) draws a modulation envelope in NEW `cc/tl-mod-curve` (Ableton's blue; automation keeps `cc/tl-curve`), centred: a `cc/tl-mod-centre` line at 0.5 for `:pan` and `:add`, the 100 % line at the top for `:scale`; with no points, the dashed line at the neutral value.
- `views/.../timeline/header.clj` (existing): `envelope-header-row` (`:479`) gains NEW `#timeline-envelope-mode-automation` and `#timeline-envelope-mode-modulation`, a toggle pair under the choosers (Ableton's Automation and Modulation toggles). In Modulation mode the P7 device chooser lists the clip's effects and then its track's ("Track: Set Hue"), as Ableton's lists the track's devices; in Automation mode, the clip's only (a track effect's automation is its curve track).
- `views/.../timeline/device_chain.clj` (existing): the Automate menu (`automate-menu` `:48`) marks a modulated parameter with NEW `.tl-mod-dot` (blue) beside the automation ●, as Ableton's blue and red LEDs.
- `laser-show.css.canvas` and `css/timeline.clj` (existing): NEW `tl-mod-curve`, `tl-mod-centre` and `.tl-mod-dot`, from the theme's blue in `theme/semantic-colors`.
- `laser-show.events.handlers.timeline` (existing): NEW `:timeline/set-envelope-mode {:show-id :mode}` sets `:automation-edit`'s `:mode`; `handle-edit-envelope` (`:220`) takes a `:mode` (the Automate menu gives `:automation`); `keep-envelope-for` (`:113`) and `prune-selection` (`:108`) check the target with `modulation-target` in Modulation mode.
- `laser-show.subs` (existing): NEW `modulated-params [context show-id]`; `param-automation-readout` (`:312`) uses `modulated-value-at`, so the ● readout shows the value that plays.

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
| `:auto-selection {:lanes [lane-id …] :start :end}` (P3, **NEW**) | UI state, `[:ui :timeline-editor show-id :auto-selection]`; read by `editor-body` through `subs/timeline-ui` (`subs.clj:212`) into the canvas value | `:timeline/select-automation`; cleared by `:timeline/clear-automation-selection`, Escape, a background click, `prune-selection` (a gone lane), `:timeline/close-envelope` (the envelope's lane) | no |
| a hover readout, a dragged point's guide line (P3) | the canvas's drag state (`:preview-value`) | canvas | no |
| `:automation-arm?` (P4, **NEW**, default false) | session state `[:recording :settings :automation-arm?]` (`state/domains.clj:89`), kept over New and Open like the other Record options (`state/persistent.clj:247-248`), never saved; read by `record-controls` and `header/automation-arm-toggle` through `subs/recording-settings` (`subs.clj:263`) and by the show clock from the tick's state | `:recording/set-option {:key :automation-arm?}` (`handle-set-option`, `events/handlers/recording.clj:122`) | no |
| `:touches {[e k] {:gesture g}}`, `:last {[e k] v}`, a pass's `:param-runs {[e k] [[[b v] …] …]}` (P4, **NEW**) | runtime atom `show-time/!runtime` `:recording` | the show clock thread (`clock-step` → `param-recording/touch-step`) | no |
| `:param-runs` in `:recording/pass-ended` (P4, **NEW**) | the report event | the show clock (`pass-report`) | no; `write-pass` writes the points in the pass's step |
| `:automation-touch {e #{k}}` on a show's ctx (P4, **NEW**) | per tick, never stored | `render` → `cue-render` | no |
| recorded points (P4) | document, an envelope key or a `:param` curve's `:points` (C-4.6) | `write-pass` (`:recording/pass-ended`) | yes: in the pass's one step |
| `{:type :automation …}` clip (P5, **NEW** type) | UI state `[:ui :clipboard]` (`state/clipboard.clj`), and the OS clipboard through `:clipboard/write` | `:timeline/copy-automation`, `:timeline/cut-automation` | no (cut's delete is a step) |
| `[:ui :dialogs :automation-value] {:open? :show-id :edit :text :spec}` (P5, **NEW**) | UI state; read by the NEW dialog through `fx/sub-val` | `:timeline/open-automation-value`; cleared by `:timeline/close-automation-value` and `:timeline/apply-automation-value` | no; applying is one step |
| a point's curvature, its third element (P6, Q3 = a) | document | the `:curve`, `:shape` and `:transform` edits | yes |
| `:automation-shown?` (P7, **NEW**, default true) | UI state, view path | `:timeline/toggle-automation-mode`; set by `:timeline/edit-envelope` and `:timeline/automate-track-param` | no |
| `:automated-only?` (P7, **NEW**) | UI state, view path | `:timeline/set-automated-only` | no |
| `:automation-folded?` on a track or folder, `:lane-hidden?` on a curve track (P7, **NEW**) | document `:tracks` (saved, as `:collapsed?` is) | `:set-automation-folded`, `:set-lane-hidden`; Automate unhides | yes |
| B held (P7) | the canvas's drag state | canvas | no |
| `:modulation {k pts}` on a clip's effect instance (P8, **NEW**) | document, as `:automation` | `:set-envelope {:mode :modulation}` via `:timeline/apply-op` | yes |
| `:modulation {e {k pts}}` on a clip item, e an effect of the clip's track (P8, **NEW**) | document | the same op, on a track effect | yes |
| `:mode` in `:automation-edit` (P8, **NEW**) | UI state, view path; read by `editor-body` through `subs/timeline-ui` | `:timeline/set-envelope-mode`, `:timeline/edit-envelope` | no |
| `:modulation` (modulation index) in `[:replay show-key]` (P8, **NEW**) | runtime atom `show-time/!runtime` | the show clock thread (`index-replays`) | no |
| `:param-modulation {e {k m}}` on a show's ctx (P8, **NEW**) | per tick, never stored | `cue-render` | no |
| `:modulation :scale` on a parameter spec (P8, **NEW**) | code: the effect registry (`register-effect!`, its `::number-specs` cache) | the effect definitions | no |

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
| `:timeline/select-automation {:show-id :lanes :start :end :extend?}` (P3) | **NEW** | `on-release` (`canvas_input.clj:109`) after `:time-select` or a near-segment click; Shift-click extends | yes; snapped unless the shortcut was held |
| `:timeline/clear-automation-selection {:show-id}` (P3) | **NEW** | `on-press` on a lane's background, `on-key` Escape (`:210`) | yes |
| `:timeline/delete-automation-selection {:show-id}` (P3) | **NEW** | `on-key` Delete/Backspace (`:254`) with a time selection; the P5 menu's Delete | yes: one `:edit-automation` of `:replace` with no points |
| `:timeline/apply-op {:op :edit-automation :edits […]}` (P3) | op **NEW** | `on-release` after a multi-point, segment or multi-lane move; the P3–P6 handlers | yes |
| `:recording/set-option {:key :automation-arm? :toggle? true}` (P4) | event yes (`events/handlers/recording.clj:122`), key **NEW**; `:toggle?` flips the setting as app state has it (Overdub and Punch too) | `#timeline-automation-arm` (`header/automation-arm-toggle`) | yes |
| `:recording/pass-ended` with `:param-runs` (P4) | yes (`:159`), key **NEW** | the show clock (`show-time/step` reports) | yes |
| `:chain/*`, `:modulator/*`, `:keyframe/*` value writes while recording (P4) | yes (`chain/core.clj:18`) | the device card | yes; no override for a recorded effect |
| `:timeline/copy-automation`, `:timeline/cut-automation`, `:timeline/paste-automation`, `:timeline/duplicate-automation {:show-id}` (P5) | **NEW** | `on-key` (shortcut and C, X, V, D with a time selection), the automation menu | yes; copy and cut return `:clipboard/write` (exists, `events/core.clj:401`) |
| `:timeline/open-automation-value {:show-id :edit}`, `:timeline/apply-automation-value {:text}`, `:timeline/close-automation-value` (P5) | **NEW** | the automation menu's Edit Value… and Add Value…, the NEW dialog | yes |
| `:timeline/apply-op {:op :delete-automation …}`, `{:op :clear-automation …}` (P5) | ops **NEW** | the lane header menus (`header.clj:112`, `:479`), the automation menu, shortcut + Delete on the canvas | yes |
| `:timeline/apply-op {:op :edit-automation}` with `:curve`, `:shape`, `:transform` edits (P6) | **NEW** edits | `on-release` after `:bend` or `:transform`; Insert Shape ▸ | yes |
| `:timeline/toggle-automation-mode`, `:timeline/set-automated-only` (P7) | **NEW** | `#timeline-automation-mode`, A on the canvas; the choosers' last item | yes |
| `:timeline/apply-op {:op :set-automation-folded}`, `{:op :set-lane-hidden}` (P7) | ops **NEW** | the fold and − buttons (`header.clj:292`) | yes |
| `:timeline/edit-envelope`, `:timeline/automate-track-param` from a chooser (P7) | yes (`timeline.clj:220`, `:232`) | `#timeline-lane-device`, `#timeline-lane-param` (and `-<index>`) | yes; they also show the lane |
| `:timeline/set-envelope-mode {:show-id :mode}` (P8) | **NEW** | `#timeline-envelope-mode-automation`, `#timeline-envelope-mode-modulation` (`envelope-header-row`, `header.clj:479`) | yes |
| `:timeline/apply-op {:op :set-envelope :mode :modulation …}` (P8) | `:mode` **NEW** (required on every `:set-envelope`) | `on-release` after a point gesture on a modulation row; P3–P6's edits | yes; re-enables nothing |
| `:timeline/edit-envelope {… :mode}` (P8) | yes (`timeline.clj:220`), `:mode` **NEW** | the Automate menu (`:automation`), the P7 choosers in either mode | yes |

No new effects (side effects): P5's copy uses the existing `:clipboard/write`. The model mints ids, as `:add-clip` does (`model.clj:1183-1190`); P4's write mints a new curve's track and item ids in `write-pass`, as `lay-takes` mints take ids. The show lock refuses none of these, as it refuses no clip edit today (§1.7). That's a decision (§9.2), not a guard.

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

### 7.11 What a press on a lane hits (P3, `layout-test/segment-hit-test-table-test`)

Lane L: c1's envelope row for e1's `:x-scale`, c1 at [8, 16) so own beat 0 is show beat 8, points `[[0.0 0.55] [4.0 0.7] [8.0 0.55]]` (show beats 8, 12, 16). Zoom 20 px/beat, value axis 90 px. On the line at beat 10 the value is 0.625.

| pointer | hit |
|---|---|
| beat 12, value 0.7 | `{:type :envelope :lit? true :point 1}` |
| beat 10, on the line | `:segment 0` |
| beat 10, 8 px above the line | `:near-segment 0` |
| beat 10, 30 px above the line | lit background (no `:segment`) |
| beat 14, 3 px below the line | `:segment 1` |
| beat 6 | `:lit? false`: the grey part, as P1 |
| curve row t2, a3 `[[0.0 0.0] [32.0 1.0]]` sole-selected, beat 40 on its held line | `:segment 1` (after the last point): a click adds there, extending a3 (P1's rule) |

### 7.12 Breakpoint gestures (P3, `gesture-test/ableton-breakpoint-gestures-test`, `shift-locks-an-axis-and-shortcut-skips-snap-test`, `canvas-input-test/double-click-adds-a-point-test`)

Lane L as in §7.11, Draw Mode off, snap 0.25. Pixels: +x later, −y up.

| press | then | release gives (L's points after) |
|---|---|---|
| point 1 | click | `:remove` 1 (P1) |
| point 1 | drag +40, −45 px | `:move` 1 to own `[6.0 1.0]` (0.7 + 0.5, clamped) |
| point 1 | drag +100 px | own 9 clamps to the window's 8, crossing point 2, which goes: `[[0 .55] [8 .7]]` |
| point 1, Shift | drag +40, −45 px | the vertical wins (45 > 40): `[4.0 0.825]` (¼ of +0.5) |
| point 1, shortcut | drag +27 px | `[5.35 0.7]`, not snapped to 5.25 |
| segment 0 at beat 10 | click | `:add [2.0 0.625]`: on the line, at the snapped beat |
| segment 0 at beat 10 | drag −18 px | `:add [2.0 0.825]`: the new point, dragged (Ableton's drag here is *unverified*) |
| near segment 0, or Shift on it | click | `:timeline/select-automation {:lanes [L] :start 8.0 :end 12.0}` (the segment) |
| near segment 0 | drag −18 px | `:move-span {:span [0 4] :by [0 0.2]}`: `[[0 .75] [4 .9] [8 .55]]` |
| Shift on segment 0 | drag −18 px | `:by [0 0.05]`: `[[0 .6] [4 .75] [8 .55]]` |
| near segment 0, inside a selection [9, 11] | drag −9 px | `:move-span {:span [1 3] :by [0 0.1] :edges? true}`: `[[0 .55] [1 .5875] [1 .6875] [3 .7625] [3 .6625] [4 .7] [8 .55]]` (the block moves; outside stays) |
| point 1, inside a selection [11, 16] (own 4 and 8) | drag −9 px | `:move-span {:span [3 8] :by [0 0.1]}`: `[[0 .55] [4 .8] [8 .65]]` |
| background at beat 9 | drag to beat 11 | `{:select-automation {:lanes [L] :start 9.0 :end 11.0}}` |
| background at beat 9 | drag to beat 11 and down onto curve row t2 | `{:lanes [L t2] :start 9.0 :end 11.0}` |
| background, Shift, selection [9, 11] | click at beat 14 | `{:lanes [L] :start 9.0 :end 14.0}` |
| background | double-click at beat 10, value 0.9 | `:add [2.0 0.9]` |
| background | click | the selection clears; the cursor goes to 10 |
| the grey part | anything | nothing (P1) |
| an unselected curve item | press, drag | select it, move it (as today) |
| a sole-selected curve item, its body away from the line | drag | a time selection on t2 (P1 moved the item) |
| a sole-selected curve item's edge | drag | trim (as today) |
| Alt, a curve row's background | drag | as without Alt: never a clip range |
| a clip row, any modifier | anything | as today |

A point's readout (`canvas-input-test/hover-shows-the-point-value-test`): hovering point 1 shows "X Scale 2.00"; hovering segment 0 near beat 9 shows point 0's, "X Scale 0.50" (the nearest point's, as Ableton). A dragged point also draws a guide line at its beat.

### 7.13 Delete, and the time selection (P3, `automation-test/replace-edit-keeps-the-outside-test`, `timeline-handlers-test/select-automation-test`)

`:replace {:span [lo hi] :points pts}` keeps `value-at` at `lo` and `hi` as edge points (dropped where a new point already says the same), removes the points strictly inside, and puts `pts` in.

| selection on L | Delete gives | L's points after |
|---|---|---|
| [9, 11] (own 1..3) | `:replace {:span [1 3] :points []}` | `[[0 .55] [1 .5875] [3 .6625] [4 .7] [8 .55]]` |
| [10, 14] (own 2..6) | `:replace {:span [2 6] :points []}` | `[[0 .55] [2 .625] [6 .625] [8 .55]]` |
| [4, 20] (clipped to the window, own 0..8) | `:replace {:span [0 8] :points []}` | `[[0 .55] [8 .55]]` |
| lanes [L t2], [9, 11] | one `:edit-automation`, a `:replace` per lane | both; one step, "Delete Automation" |

| event | `:auto-selection` after |
|---|---|
| `:select-automation {:lanes [L] :start 9.1 :end 10.9}`, snap 0.25 | `{:lanes [L] :start 9.0 :end 11.0}` |
| Escape | absent; the envelope row stays |
| Escape again | the envelope closes (P1) |
| `:close-envelope` with lanes [L t2] | `{:lanes [t2] …}` |
| `:delete-tracks #{t2}` | `{:lanes [L] …}` (`prune-selection`) |
| a lane's last selected lane gone | absent |

Invariants (P3): one gesture is one op and one undo step; a point never leaves 0..1 or its window; a move never reorders points (a crossed point goes); `:replace` changes no value outside its span; a clip row behaves exactly as before (Alt range, Shift no snap, the clip menu).

### 7.14 A touch, tick by tick (P4, `param-recording-test/touch-samples-test`, `touch-ends-on-release-test`)

Show: Automation Arm on, no track armed (Record records automation only); t1's e7 Set Hue (0..360) with a3 `[[0 0] [32 1]]` on t2; c1 on t1 [8, 16) with §7.11's envelope. Pass 1 open from beat 0.

| tick at beat | e7's `:hue` in the render state | press open | `:touches` | run | hue plays |
|---|---|---|---|---|---|
| 4.0 | 0.0 | none | `{}` | | 45 (a3: 4/32) |
| 4.5 | 90 (a slider press g1) | g1 | `{[e7 :hue] {:gesture g1}}` | `[[4.5 .25]]` | 90 |
| 5.0 | 180 | g1 | the same | `+ [5.0 .5]` | 180 |
| 5.5 | 180, held | g1 | the same | `+ [5.5 .5]` | 180 |
| 6.0 | 180 | none (released) | `{}` | `+ [6.0 .5]`, closed | 67.5 (a3 again: Ableton's touch) |

| case | sampled | written at the pass's end |
|---|---|---|
| a visual editor's drag of e1's X scale, beats 10–12 | each tick, from the render state's live edit | e1's envelope, own 2..4 |
| 270 typed in e7's field at beat 20 (no press) | one sample `[20 .75]` | `:add [20 .75]` (*unverified* in Ableton) |
| Automation Arm off (recording or not) | nothing | nothing; the edit overrides (P2.5) |
| the arm switched off mid-touch | the touch ends on that tick | what it held up to then |
| Automation Arm on, t3 armed with `#{:fader-1}` too | the touch, and fader 1 by its role (Q-P5) | the curve, and fader 1's take on t3; one step "Record Take 1" |
| Automation Arm on, nothing armed, Overdub off | the touch | the curve only: nothing is quieted and no take is laid ("Record Automation") |
| folder F's effect | as any effect | F's curve |
| a take lane's clip's effect | as any clip effect | its envelope |
| count-in, or Punch on with brace [8, 16] and a touch at 4–6 | the touch plays its value, no pass is open | nothing |
| loop [0, 8], a touch from 6 held past the wrap to 1 | pass 1 [6, 8], pass 2 [0, 1] | each in its own pass's step |
| Stop at 5.5 while touching | the pass closes at 5.5 | [4.5, 5.5] |
| a Reroute or zone pattern on t1 | never (no number specs) | nothing |
| a grid cell's effect | never (`show-of-edit` nil) | nothing |

### 7.15 What a pass writes (P4, `param-recording-test/pass-writes-table-test`, `recording-test/write-pass-writes-param-curves-test`)

| run | edit | points after |
|---|---|---|
| (e7 :hue) `[[4.5 .25] [5 .5] [5.5 .5] [6 .5]]`, a3 exists | thinned (5.5 is on the line) to `[[4.5 .25] [5 .5] [6 .5]]`; `{:op :set-automation-points :clip-id a3 :edit :replace :span [4.5 6.0] :points …}` | a3: `[[0 0] [4.5 .140625] [4.5 .25] [5 .5] [6 .5] [6 .1875] [32 1]]` |
| the same with no curve for (e7 :hue), `:hue` 0.0 before | `:add-param-curve` (value 0.0, ids minted by `write-pass`), then the `:replace`, its end held at the last value | `[[0 0] [4.5 0] [4.5 .25] [5 .5] [6 .5]]` (a new curve holds the value you left; *unverified* in Ableton) |
| (e1 :x-scale) `[[10 .6] [12 .7]]` on c1 (origin 8) | `{:op :set-envelope :clip-id c1 :effect-instance-id e1 :param-key :x-scale :edit :replace :span [2 4] :points [[2 .6] [4 .7]]}` | `[[0 .55] [2 .625] [2 .6] [4 .7] [8 .55]]` (the edge at 4 says what the new point does, so it goes) |
| (e1 :x-scale) past c1's end, beats 14–18 | only own 6..8 is written | nothing after the clip changes |
| one sample `[20 .75]` for e7 | `:add [20 .75]` on a3 | `[[0 0] [20 .75] [32 1]]` |
| a pass with a take too | the edits join `lay-takes`' document change | one step, "Record Take 2" |
| a pass with only runs | the edits alone | one step, "Record Automation" |

Invariants (P4): nothing outside a run's span changes; only an open pass writes; one pass is one undo step; with Automation Arm on, a recorded effect is never overridden while its session records; Automation Arm adds no route, so it quiets nothing and lays no take; no zone-stage effect and no grid edit is ever sampled; the safety stage is untouched; the fader roles record as before.

### 7.16 The automation menu and Edit Value (P5, `canvas-input-test/automation-menu-items-test`, `timeline-handlers-test/edit-value-moves-selected-points-relatively-test`)

| right-click on | items (ids `timeline-auto-…`) |
|---|---|
| a point | Edit Value…, Delete, —, Delete Automation (and Re-Enable Automation while off) |
| a segment, or a lit span's background | Add Value…, Paste (while the clipboard holds automation), —, Delete Automation |
| inside a time selection | Cut, Copy, Paste, Duplicate, Delete, —, Simplify Envelope, Insert Shape ▸ (P6), —, Delete Automation |
| a curve item on a curve row | the above, then —, Split at Cursor and Delete (the clip menu's) |
| an envelope row's grey part | nothing |
| a clip on a clip row | the clip menu, as today |

| Edit Value… on | typed | edit |
|---|---|---|
| L's point 1 (2.00) | "1.5" | `:move` 1 to `[4 .65]` |
| point 1 inside a selection [11, 16] | "3" (+0.1) | `:shift-values {:indices [1 2] :dv 0.1}`: `[4 .8] [8 .65]` |
| Add Value… at beat 10 | "0" | `:add [2 .5]` |
| any | "9" (past the max of 5) | clamped to 1.0 |
| any | "abc", "NaN", "" | none: the field is marked, the dialog stays |

### 7.17 Clipboard, Simplify and Delete Automation (P5, `timeline-handlers-test/copy-paste-automation-test`, `paste-onto-another-parameter-test`, `automation-test/simplify-keeps-ends-test`, `model-test/delete-automation-test`)

| command | selection | result |
|---|---|---|
| Copy | L [9, 11] | clipboard `{:type :automation :lanes [[[0.0 .5875] [2.0 .6625]]] :length 2.0}`; the show unchanged |
| Cut | the same | the same clip, and §7.13's first Delete, one step "Cut Automation" |
| Paste at cursor 13 on L, no selection | | `:replace {:span [5 7] :points [[5 .5875] [7 .6625]]}`: `[[0 .55] [4 .7] [5 .6625] [5 .5875] [7 .6625] [7 .5875] [8 .55]]` |
| Paste onto t2 (hue) at [9, 11] | | a3 gets the same 0..1 values there (Ableton: "unexpected (but possibly interesting)") |
| Duplicate | L [9, 11] | pasted at 11; the selection moves to [11, 13] |
| a two-lane clip pasted with one lane selected | | its first lane only |
| Paste with nothing copied, or another clip type | | nothing |

| Simplify Envelope over | points after |
|---|---|
| `[[0 0] [1 .25] [2 .5] [3 .75] [4 1]]` | `[[0 0] [4 1]]` |
| `[[0 0] [1 .5] [2 0]]` | unchanged (point 1 is 0.5 off the line) |
| one point | unchanged |

| op | result |
|---|---|
| `:delete-automation {:clip-id c1 :effect-instance-id e1 :param-key :x-scale}` | e1 loses `:automation`; X scale plays its `:params` 1.0 |
| `:delete-automation {:effect-instance-id e7 :param-key :hue}` | a3 (and every other `:hue` curve of e7) gone; t2 kept, empty (P1's rule); hue plays 0 |
| `:clear-automation {:track-id t1}` | every `:param` curve of t1's own effects; its clips' envelopes stay (they are the clips') |
| `:clear-automation {:clip-id c1}` | every envelope of c1's effects |
| `:clear-automation {:effect-instance-id e1}` | every key of e1 |
| any of these | the dropped keys leave `:automation-off` too (normal form, C-4.5) |

### 7.18 Curved segments (P6, Q3 = a; `param-curves-test/curved-segment-value-at-test`, `gesture-test/alt-drag-curves-a-segment-test`)

`[[0 0 c] [4 1]]` at beat 2 (t = 0.5), value `t^(4^c)`:

| c | value |
|---|---|
| absent or 0 | 0.5 |
| 0.5 | 0.25 |
| −0.5 | 0.7071 |
| 1 | 0.0625 |
| −1 | 0.8409 |

- Alt-drag on a segment: `c = clamp(c0 − 2·dv·sign(v1 − v0), −1, 1)`, dv the drag's value change. A rising segment dragged up 22.5 px (+0.25) gets −0.5 and bulges up; a falling one dragged up 0.25 gets +0.5 and bulges up too; a flat one doesn't bend. Alt and a double-click on a segment drops `c`.
- Normal form: `[2 .3 1.7]` → `[2 .3 1.0]`; `[2 .3 0.0]` → `[2 .3]`; `[2 .3 :ease-in-out]` → `[2 .3]`; `[2 .3 ##NaN]` → `[2 .3]`.

### 7.19 Insert Shape (P6, `automation-test/insert-shape-table-test`)

Lane t2 with a3 `[[0 0] [32 1]]`, selection [8, 16]: the value before is 0.25, after 0.5. Each is one `:replace` over the span.

| shape | points written (show beats) |
|---|---|
| sine | `[8 .25] [8 .5 -0.5] [10 1 0.5] [12 .5 -0.5] [14 0 0.5] [16 .5]` |
| triangle | `[8 .25] [8 0] [12 1] [16 0] [16 .5]` |
| saw | `[8 .25] [8 0] [16 1] [16 .5]` |
| inverse saw | `[8 .25] [8 1] [16 0] [16 .5]` |
| square | `[8 .25] [8 1] [12 1] [12 0] [16 0] [16 .5]` |
| ramp up (from the value before to the max) | `[8 .25] [16 1] [16 .5]` |
| ramp down (from the value before to the min) | `[8 .25] [16 0] [16 .5]` |
| ramp from the min (to the value after) | `[8 .25] [8 0] [16 .5]` |
| ramp from the max (to the value after) | `[8 .25] [8 1] [16 .5]` |
| ADSR | `[8 .25] [9 1] [10.4 .6] [14.4 .6] [16 .5]` (attack ⅛, decay to 0.6 by 30 %, sustain to 80 %; Ableton's proportions *unverified*) |
| triangle, no selection, cursor 20, snap 1 beat | `[20 .625] [20 0] [20.5 1] [21 0] [21 .65625]` (one grid step, Ableton's "current grid size") |

### 7.20 Stretch and skew (P6, `automation-test/stretch-and-skew-table-test`, `layout-test/transform-handles-hit-test`)

Selection [8, 16] on a lane with `[[8 .2] [12 .6] [16 .4]]` (show beats); its rectangle is [0.2, 0.6].

| handle | drag to | points after |
|---|---|---|
| top centre | 0.8 | `[8 .2] [12 .8] [16 .5]` |
| bottom centre | 0.0 | `[8 0] [12 .6] [16 .3]` |
| top centre, Alt | 0.7 (the bottom mirrors to 0.1) | `[8 .1] [12 .7] [16 .4]` |
| top centre | 1.4 | clipped: `[8 .2] [12 1] [16 .8]` |
| right centre | beat 20 | `[8 .2] [14 .6] [20 .4]`; points in (16, 20] go |
| right centre, Shift | beat 20 | as above, and the points after 16 move +4 instead (Ableton's "moved in proportion", *unverified*) |
| top-right corner | 0.4 | skewed: `[8 .2] [12 .5] [16 .3]` |

Shift moves a handle ¼; the shortcut skips the snap on the left and right handles. Each drag is one `:transform` edit.

### 7.21 Lanes shown (P7, `layout-test/automation-mode-off-hides-lanes-test`, `folded-owner-hides-its-curve-tracks-test`, `hidden-lane-is-skipped-test`)

| state | rows |
|---|---|
| Automation Mode on (the default) | as today |
| off | no curve track and no envelope row; every curve still plays; Automate ▾ turns it on |
| t1 `:automation-folded?` | the curve tracks of t1's effects hidden; t1's fold button reads ▸ |
| folder F folded | F's own effects' curve tracks hidden, not its children's |
| t2 `:lane-hidden?` | t2 hidden; Automate on (e7 :hue) shows it again |
| a fader's curve track | hidden by − and by Automation Mode; no owner folds it |

| chooser on L (c1 has Scale with X ● and Y ●, and Set Hue) | lists |
|---|---|
| device | Scale ●, Set Hue |
| parameter, Scale | X Scale ●, Y Scale ● |
| pick Set Hue | the lane shows Set Hue's first automated parameter, else its first (`:timeline/edit-envelope`) |
| Show Automated Parameters Only | device: Scale ● |
| t2's parameter chooser on a track whose Scale has X automated: pick Y Scale | `:timeline/automate-track-param` for (Scale, :y-scale): its lane opens, made if new |

### 7.22 Draw mode on the grid (P7, `gesture-test/draw-mode-steps-follow-the-grid-test`, `canvas-input-test/holding-b-draws-for-one-press-test`)

Lane t2, snap on at 1 beat.

| stroke | edit |
|---|---|
| beat 8.2 to 10.7, at 0.3 in [8, 9), 0.6 in [9, 10), 0.9 in [10, 11) | `:replace {:span [8 11] :points [[8 .3] [9 .3] [9 .6] [10 .6] [10 .9] [11 .9]]}` |
| the same with the shortcut held, or the snap off | freehand, as P2 (`:draw`, thinned) |
| Shift, pressed at 0.5 in [8, 9), dragged up 40 px | that step at 0.5 + ¼·(40/90) = 0.611 |
| B held, a stroke, B released | one stroke drawn; draw mode off again |
| B tapped | toggles, as P2 |

### 7.23 How a modulation envelope moves its parameter (P8, `param-curves-test/modulation-kinds-table-test`, `effects-test/modulation-rides-the-automated-value-test`)

Ableton's clip-envelope chapter gives a rule per kind of control and says device controls change "relative to their current setting" (Clip Envelopes, "Modulating Device Controls"). Each parameter here takes the rule of the Ableton control it is most like. `b` is the value the parameter has without the modulation: its envelope's or track curve's (the absolute automation), else its static value, keyframe or ∿ (`:automation-off` included); `m` is the envelope's 0..1; `half` is `(max − min)/2`.

| kind | parameters here | Ableton's rule (Clip Envelopes) | value | neutral `m` |
|---|---|---|---|---|
| `:scale` | declared: Intensity `:amount` 0..3; Saturation `:amount` 0..2; Color filter `:r-mult` `:g-mult` `:b-mult` 0..2; Set color `:red` `:green` `:blue` 0..1 | Clip Gain, Track Volume and Sends: "a relative percentage of the … slider's current value", which "can never exceed" it "but can drag the audible volume down to silence" ("Muting or Attenuating Notes", "Modulating Mixer Volumes and Sends") | `b · m` | 1.0 (100 %, the lane's top) |
| `:pan` | a range symmetric about 0: X and Y scale −5..5, Translate −2..2, Rotation −360..360, Corner pin, Lens distortion's k1 and k2, both Hue shifts ±180 | Pan: "the pan knob's position determines the intensity of the modulation": from the centre it reaches both ends, at an end it does nothing ("Modulating Pan") | `b + (2m − 1)·(half − |b − centre|)` | 0.5 (centred) |
| `:add` | the rest: Set Hue 0..360, Decimate's kpps 1..100 and fps 5..120, Threshold, Trace fade's period, tail and min brightness | Transposition: "the output of the transposition envelope is simply added to the Transpose control's value … clipped to stay in the available range" ("Changing Pitch and Tuning per Note") | `clamp(b + (2m − 1)·half)`, rounded for `:int` | 0.5 (centred) |

| parameter, `b` | `m` | gets |
|---|---|---|
| Intensity `:amount`, 2.0 | 0.5 | 1.0 |
| Intensity `:amount`, 2.0 | 1.0 | 2.0 (never more than its value) |
| X scale, 0.0 | 1.0 | 5.0 |
| X scale, 0.0 | 0.25 | −2.5 |
| X scale, 2.5 | 1.0 | 5.0 |
| X scale, 2.5 | 0.0 | 0.0 |
| X scale, 5.0 | any | 5.0 (at an end, no effect) |
| X scale, its envelope gives 2.0 | 0.25 | 0.5 (2.0 − 0.5·3.0): modulation rides the automation |
| X scale overridden (`:automation-off`), `:params` 1.0 | 0.75 | 3.0 (1.0 + 0.5·4.0): an override never stops modulation |
| X scale, ∿ `{:type :sine :min 0.5 :max 2.0}` | 0.75 | `{:type :sine :min 2.75 :max 3.5}` |
| Set Hue, 300 | 0.75 | 360 (300 + 90, clipped) |
| Set Hue on track effect e7, its curve a3 gives 180, c1 modulating it | 0.25 | 90 |
| kpps, 25 | 0.6 | 35 (25 + 0.2·49.5 = 34.9, rounded, a long) |
| a zone-stage effect (Reroute) | any | unchanged: never modulated |

### 7.24 Modulation's shapes, lane and edits (P8, `automation-test/modulation-normal-form-test`, `model-test/set-envelope-modulation-op-test`, `replay-test/modulation-index-test`, `layout-test/modulation-row-is-centred-test`)

```edn
;; C-4.7 a clip that modulates its own effect and its track's
{:id c1 :type :preset :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
 :effects [{:id e1 :effect-id :scale :params {:x-scale 1.0}
            :automation {:x-scale [[0.0 0.55] [8.0 0.55]]}
            :modulation {:x-scale [[0.0 0.5] [4.0 0.75] [8.0 0.5]]}}]
 :modulation {e7 {:hue [[0.0 0.5] [8.0 0.25]]}}}
```

- One parameter can have both an automation and a modulation envelope (Ableton's red and blue LEDs on one control), so they are two sibling maps rather than a `:mode` on one.
- The effect's `:modulation` rides every clip op with it (`fresh-ids`), as `:automation` does. The item's `:modulation` is keyed by an effect of the clip's own track, which no clip op renames; it plays only while the clip covers the beat, read at the clip's own beat.

| action | result |
|---|---|
| Automate ▾ X Scale on c1's card | the envelope row in Automation mode (P1) |
| `#timeline-envelope-mode-modulation` | the same row shows e1's `:modulation :x-scale`, blue, the 0.5 centre line drawn |
| the device chooser, Modulation mode | Scale ●, then "Track: Set Hue" |
| pick "Track: Set Hue", Hue | the row edits c1's `:modulation {e7 {:hue …}}` |
| click at beat 10 | `{:op :set-envelope :clip-id c1 :effect-instance-id e7 :param-key :hue :mode :modulation :edit :add :point [2.0 0.4]}` |
| a new modulation key, no points yet | a dashed line at the neutral value (1.0 for `:scale`, 0.5 otherwise); opening writes nothing |
| drag e1's X Scale slider, X modulated but not automated | no override: the base moves and the modulation rides it |
| drag it while X is also automated | the automation is overridden (P2.5); the modulation stays |
| record with Automation Arm on (P4) | automation is written, never modulation |
| duplicate c1 | e1′ keeps its `:modulation`; the copy's item `:modulation` still names e7 |
| move c1 to t3 | `{e7 …}` goes (e7 isn't on t3); e1's stays; undo brings both back |
| c1 and c5 on t1 both modulate e7's Hue at beat 12 | the later start plays |
| the readout on e7's Hue at beat 12 | the modulated value, "● 90" |
| hover a point on a modulation lane | "Hue −50 %"; on a `:scale` lane "Amount 80 %" |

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

**P3** (Ableton's breakpoint editing; all focused, per commit):
- `automation-test`: `replace-edit-keeps-the-outside-test`, `move-span-edit-test` (§7.12's span rows), `move-across-a-neighbour-removes-it-test` (and P1's "a moved point stays between its neighbours" case in `model-test/set-envelope-op-test` changes with it, on purpose), `envelope-normal-form-property-test` gains the new edits.
- `model-test/edit-automation-is-one-step-test` (two lanes, one op, one label).
- `layout-test/segment-hit-test-table-test` (§7.11).
- `gesture-test`: `ableton-breakpoint-gestures-test` (§7.12), `shift-locks-an-axis-and-shortcut-skips-snap-test`, `background-drag-selects-time-test`, `a-curve-row-never-starts-a-clip-range-test`; `no-move-onto-a-curve-or-envelope-row-test` stays green.
- `canvas-input-test`: `double-click-adds-a-point-test`, `hover-shows-the-point-value-test`, `delete-clears-the-automation-selection-test`, `escape-clears-the-time-selection-first-test`; `press-in-the-grey-part-is-ignored-test` stays green.
- `canvas-interaction-test/click-count-reaches-the-modifiers-test` (`test/laser_show/views/components/visual_editors/canvas_interaction_test.clj`).
- `timeline-handlers-test`: `select-automation-test` (§7.13's state table), `prune-drops-a-gone-lane-from-the-selection-test`.
- TestFX `timeline-automation-test/time-selection-moves-its-points-test` (`^:os-specific`): open c1's envelope, drag a time selection, drag a point in it, `ui/wait-for!` on e1's points; Delete, and wait for §7.13's points. The six P1/P2 tests stay green (the click-on-the-body-adds test now clicks on the line).
- Lint, reflection; the frames goldens unchanged (no per-frame code changes).

**P4** (recording parameter moves):
- NEW `laser-show.timeline.param-recording-test`: `recorded-effects-test` (every clip's top-level effects, main lane and take lanes, every track's and folder's; never a zone-stage one), `nothing-records-with-the-arm-off-test`, `turning-the-arm-off-ends-a-touch-test`, `touch-samples-test` and `touch-ends-on-release-test` (§7.14's tick table, fed render-state cues and history maps by hand), `a-discrete-edit-writes-one-point-test`, `punch-and-count-in-write-nothing-test`, `pass-writes-table-test` (§7.15).
- `recording-test`: `write-pass-writes-param-curves-test` (the labels, one step, the new curve's ids), `loop-passes-write-their-touches-test`, `automation-arm-quiets-nothing-and-lays-no-take-test` (`pass-quiet`, `lay-takes`), `record-with-only-automation-arm-test` (`refusal`: no armed track, the arm on), `faders-still-record-by-their-roles-test`.
- `recording-handlers-test/automation-arm-option-test` (`handle-set-option`: a boolean, session state, kept over New and Open, never in `content.edn`).
- `recording-walk-test/recording-walk-test` (`recording_walk_test.clj:567`) gains a touch step; the integrator runs its 200-seed sweep.
- `effects-test/touched-key-plays-its-hand-value-test`; `frame-service-test/automation-touch-reaches-the-render-test`; `chain-params-handlers-test/a-recorded-effect-is-not-overridden-test`, and `timeline-handlers-test/grid-edits-never-override-test` stays green.
- `show-clock-test/the-live-edit-is-sampled-test` (a visual editor's live entry reaches `clock-step`).
- `persistent-test`: `[:recording :settings :automation-arm?]` isn't saved (the existing settings checks gain the key).
- TestFX `timeline-record-test/recording-a-slider-move-writes-its-curve-test` (`^:os-specific`): turn on `#timeline-automation-arm` with no track armed, press ●, drag e7's Hue slider, stop, `ui/wait-for!` on a3's points and the undo label "Record Automation". `timeline-toolbar-test/timeline-toolbar-fits-the-default-editor-test` stays green with the new toggle (the P2 integration's lesson: run it on Linux's fonts in CI).
- Scorecard: `:tick-recording` and `:tick-show-param-curves` stay inside their bands (the hook adds one map lookup when a ctx has `:automation-touch`); the frames goldens unchanged.

**P5** (the envelope commands):
- `automation-test`: `simplify-keeps-ends-test`, `shift-values-edit-test`, `span-clip-test`.
- `replay-test/thin-test` and `thin-keeps-every-sample-within-epsilon-test` move with `thin` to `param-curves-test`, unchanged.
- `model-test`: `delete-automation-test`, `clear-automation-test` (§7.17).
- `clipboard-test/automation-clip-round-trips-test` (`test/laser_show/state/clipboard_test.clj`: through `->system-text` and back; only a lane accepts it).
- `timeline-handlers-test`: `copy-paste-automation-test`, `paste-onto-another-parameter-test`, `duplicate-automation-follows-the-selection-test`, `cut-is-copy-then-delete-test`, `edit-value-moves-selected-points-relatively-test`, `add-value-adds-a-point-test`, `bad-value-text-keeps-the-dialog-test`.
- `canvas-input-test`: `automation-menu-items-test` (§7.16), `shortcut-keys-act-on-the-time-selection-test`, `shortcut-delete-deletes-the-lanes-automation-test`.
- TestFX `timeline-automation-test/edit-value-dialog-test` and `copy-paste-between-parameters-test` (`^:os-specific`: the menu and the shortcut keys).

**P6** (curves, shapes, transforms):
- `param-curves-test/curved-segment-value-at-test` (§7.18); `automation-test/curvature-normal-form-test`, `insert-shape-table-test` (§7.19), `stretch-and-skew-table-test` (§7.20).
- `gesture-test/alt-drag-curves-a-segment-test`, `alt-double-click-straightens-test`, `transform-handle-drags-test`; `layout-test/transform-handles-hit-test`.
- `persistent-test/recorded-show-round-trips-test` with a curved point in `recorded-show.edn`; the open sweep makes its curvature bad.
- The frames goldens unchanged (they hold no curved point); a NEW golden row in `automated-frames-golden.edn` for a curved segment, recorded in the commit that adds curves (it means to change output). Contact sheets of `recorded-show.edn` before and after, named in the as-built note.
- Scorecard: `:tick-show-param-curves` inside its band.

**P7** (the lanes and the drawing grid):
- `layout-test`: `automation-mode-off-hides-lanes-test`, `folded-owner-hides-its-curve-tracks-test`, `hidden-lane-is-skipped-test` (§7.21).
- `model-test`: `set-automation-folded-test`, `set-lane-hidden-test`, `automate-shows-a-hidden-lane-test`.
- `timeline-handlers-test/automate-turns-automation-mode-on-test`; `subs-test/lane-choices-test`.
- `gesture-test/draw-mode-steps-follow-the-grid-test`, `shortcut-draws-freehand-test` (§7.22); `canvas-input-test/holding-b-draws-for-one-press-test`, `a-toggles-automation-mode-test`.
- TestFX `timeline-automation-test/lane-choosers-switch-the-parameter-test` and `fold-and-hide-lanes-test` (`^:os-specific`); `timeline-toolbar-test/timeline-toolbar-fits-the-default-editor-test` stays green (nothing joins the toolbar).

**P8** (Modulation envelopes on clips):
- `param-curves-test`: `modulation-kinds-table-test` (§7.23, through `modulated`), `modulation-kind-test` (declared `:scale`, symmetric `:pan`, the rest `:add`, for every registered effect's number params), `modulated-config-test`.
- `effects-test`: `modulation-rides-the-automated-value-test`, `overridden-key-keeps-its-modulation-test`, `zone-stage-effects-are-never-modulated-test`, `no-modulation-leaves-the-params-as-they-are-test` (R-1).
- `automation-test`: `modulation-normal-form-test`, `a-modulated-param-is-never-overridden-test` (`override-on-edit`).
- `model-test`: `set-envelope-modulation-op-test` (own effect, track effect, a foreign effect refused), `moving-a-clip-drops-modulation-of-its-old-tracks-effects-test`.
- `replay-test/modulation-index-test` (nil with none; the later start wins; uncovered beats give nothing); `frame-service-test/a-clip-modulates-its-tracks-effect-test`.
- `layout-test/modulation-row-is-centred-test`; `timeline-handlers-test/set-envelope-mode-test`; `subs-test/modulated-params-test`.
- `takes-walk-test/envelopes-ride-with-their-clips-test` also checks an effect's `:modulation`; the integrator runs `TAKES_FUZZ_SEEDS=200`.
- `persistent-test/recorded-show-round-trips-test` with C-4.7 in `recorded-show.edn`; the open sweep makes its points bad.
- Frames: the goldens unchanged (they hold no modulation), and a NEW row in `automated-frames-golden.edn` for c1's modulation, recorded in the commit that adds it; contact sheets before and after.
- Scorecard: `:chain-1fx`, `:tick-show-plain` and `:tick-show-param-curves` inside their bands (the hook adds one map lookup).
- TestFX `timeline-automation-test/modulation-toggle-draws-a-modulation-envelope-test` (`^:os-specific`): open c1's envelope, click `#timeline-envelope-mode-modulation`, add a point, `ui/wait-for!` on e1's `:modulation`; pick the track's Set Hue in the device chooser and add one there.

## 9. Questions, settled decisions, out of scope

### 9.1 The owner's answers (2026-12-10)

- **Q1, dragging the slider of an automated parameter: c, Ableton's override and Re-Enable.** The owner's words: "if you edit it, it then disables the automation and treats that modulated param as a static constant, but it doesn't get rid of the automation track, just disables it, so it can be easily re-enabled later." Built in step P2.5 (§4 P2, §7.1a). The options not taken were (a) the slider edits the static value, which looks broken while automated; (b) the slider writes a point at the editor cursor; and (d) the slider is disabled while automated.
- **Q2, should the show lock refuse timeline edits: a, leave it.** Curve edits behave like clip edits under the lock. Whether the lock should refuse timeline edits at all (today it refuses undo, so an accidental edit can't be undone) is tracked outside this plan.

**Decided 2026-12-12 under the owner's rule** ("lean towards what Ableton already does; don't leave out any core Ableton automation features; don't add much extra stuff unless we already talked about it"), without asking:
- **Q3, curved segments: a, Ableton's Alt-drag bend,** stored as a curvature number from −1 to 1 in a point's third element (§7.18); it replaces D9's named shapes. Built in P6.
- **Q4, clip Modulation envelopes: Ableton's Automation / Modulation choice** on a clip's envelopes, each kind of parameter following the Ableton control it is like (§7.23). Built in P8.
- **Q5, arming parameter recording: b, Ableton's one Automation Arm button** beside the record controls, for every automatable parameter of the show's clips, tracks and folders; no per-track input. The faders keep their per-track roles (Q-P5). Built in P4.

No questions are open.

### 9.2 Settled here (reason)

- **Clip envelope edges:** it covers its whole clip. Before its first point it plays the first value, after its last point the last, so it never snaps back inside its clip (§7.3).
- **Track curve edges:** hold (§7.4).
- **Several curves on one (e,k):** allowed (duplicate, paste). The hold rule picks one, and Automate selects the one covering the cursor, else the latest start.
- **Gestures (P1–P2; P3 replaces this with the table below):** click on a lit span adds a point, click on a point removes it (Ableton 12, "Editing Breakpoints"). Points win over edges within 5 px. Shift means no snap and ¼ vertical. A press in the grey part is ignored, so a stray click near a clip's edge can't add or close anything. Right-click keeps today's menu.
- **Opening an envelope writes nothing.** The first click makes the key, so there are no empty undo steps. A track Automate makes its curve at once, because the lane is a track and must exist to show.
- **Keyframed or modulated param:**
  - A track curve starts at `reg/get-static-value` of `:params` (`modulator_registry.clj:149`, as `static-value` shows it, `parameter_controls.clj:125`), or at the first keyframe's value while keyframes are on.
  - The curve wins over keyframes for its key only. A Visual-mode card stays in Visual mode.
- **A recording pass:** `:slots` never quiets a param curve. Arming and recording over a curve track quiets it as any track (`takes.clj:105-112`). Envelopes play or go quiet with their clip.
- **Orphans:** P1 ignores them (inert, header "Track · (effect removed)"). P2's normalize drops the curve track with its effect, as Ableton drops a device's lanes.
- **The auto-made track:** kept when its last item is deleted (P2 reuses it). It goes only with its effect.
- **Show lock:** see Q2 ★a. §1.7 states the fact that the old plan got wrong.

**From P3 on (2026-12-12, Ableton parity; the owner's rule in Start here).** Where an Ableton gesture clashes with one the clip rows already use, the automation lanes (an envelope row's lit span, a curve row, a sole-selected curve item) take Ableton's and the clip rows keep theirs; a press is on a lane or on a clip row, never both, so neither changes meaning under the other.

| Input | Clip rows (unchanged) | Automation lanes (P3 on) | Why |
|---|---|---|---|
| Alt (Option) | starts a range on a track or take row (`gesture.clj:134-135`) | on a segment, drag bends it (P6, Q3 = a); Alt and a double-click straightens it; never a range | Ableton's curve gesture; a range means comping, and a curve row has no takes |
| Shift | no snap (`gesture.clj:69`) | ¼ vertical, and the move locks to the axis it went further on; Shift-click selects a segment, or extends a time selection | Ableton's "Editing Breakpoints": Shift is fine and axis-lock, and extends a selection |
| the shortcut (Cmd on macOS, Ctrl elsewhere) | toggles a clip in the selection | skips the snap while dragging; in draw mode, draws freehand (P7) | Ableton's snap bypass is Cmd on macOS; its Windows key, Alt, is taken by the bend here, so Ctrl stands in |
| right-click | the clip menu (`canvas_input.clj:153`) | the automation menu (§7.16), with the clip menu's Split and Delete after it on a curve item | Ableton's envelope commands are in the lane's context menu |
| a drag on the background | a marquee of clips | a time selection, on every lane it crosses | Ableton: "Clicking and dragging in the envelope's background defines a selection" |
| a drag on a sole-selected curve item's body | (P1: moved the item) | a time selection; the item still moves while unselected, trims at its edges, and nudges with the arrows | once you edit a curve its lane is an automation lane, as Ableton's track automation is no item at all |
| a double-click | nothing | adds a point at the pointer | Ableton |
| Delete / Backspace | deletes the selected clips | with a time selection, deletes its automation; the shortcut with it, Delete Automation of the open lane (P5) | Ableton's Delete on a selection, and Cmd+Delete |
| the shortcut with C, X, V, D | D duplicates clips | with a time selection: copy, cut, paste, duplicate it (P5) | Ableton's Edit menu on an envelope selection; with no time selection, D is the clip's as today |
| Escape | clears the selection | clears the time selection, then closes the envelope, then clears the selection | the narrowest thing first |
| Left / Right | nudge | nudge (unchanged) | Ableton folds lanes with the arrows on a track header; here they nudge on the canvas, so P7 folds with a button |
| A (bare) | nothing | Automation Mode (P7), claimed by the canvas as B is | Ableton's shortcut; the shortcut with A still selects clips |

- **Time selection is its own key** (`:auto-selection`), not `:range`: the comp range means a take, and `handle-comp-take-into-range` must never see a curve lane.
- **A span edit on a curve row** edits the curve that governs at the span's start (the hold rule, `automation/governing`); one that runs past that curve's end extends it, as a point add does (`set-curve-points`, `model.clj:1280`).
- **Recording writes no take lane** (P4). Ableton keeps automation on the track, never in a take lane. A pass's clip takes are laid as now, its touches written straight into the curve or envelope, both in the pass's one step; overdub and replace treat automation alike (a touch always overwrites where it was).
- **A touch is the press's transaction** (P4): it starts at the first tick its value differs, and ends on the tick the press that was open then is not, as Ableton's mouse touch ends on release. A text field has no press, so it writes one point.
- **Automation Mode starts on** (P7). Ableton starts with it off, but here curve tracks are the only place a track curve shows, so a show opened from disk would hide its curves with no sign; Automate turns it on, as Ableton's Show Automation does.
- **Clear All Automation of a track** clears its effects' curves only; its clips' envelopes are the clips' own devices' (D1).
- **Automation Arm is session state** (P4), kept over New and Open with the other Record options and never saved: an arm that came back on with a show could write into it by surprise. Whether Live saves it with the Set is *unverified*.
- **Automation Arm adds no route** (P4): it quiets nothing and lays no take, so arming only it records only automation, and overdub and replace treat it alike.
- **Modulation is two sibling maps** (P8), `:automation` and `:modulation`, not a `:mode` on one envelope: Ableton lets one control have both (its red and blue LEDs).
- **A clip modulates its own effects and its own track's** (P8), as Ableton's device chooser lists the clip's track's devices; never a folder's, as a clip in Ableton modulates no group track's devices.
- **Modulation never overrides and is never recorded** (P8): Ableton's modulation "can only influence" the defined value, so moving the control moves the base; Automation Arm writes automation.
- **The rule per kind** (P8) is read from the spec: a declared `:modulation :scale` (the levels), else a symmetric range (`:pan`), else `:add` (§7.23), so a new effect gets a rule without a list to keep.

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
  - D2's offset of a modulator's centre for automation: P8's modulation envelopes give Ableton's relative mode on clips instead, and a track curve stays absolute, as Ableton's track automation is.
  - Bake ∿ or keyframes into a curve (the old P3): Ableton has no such command, and P4 records a curve from a move.
  - The latch recording of a MIDI controller: no MIDI or OSC control drives an effect parameter (§1.9).
- **Now planned (were out of scope):** recording param moves (P4), copy and paste between curves (P5), a point selection (P3's time selection, Ableton's way), clip Modulation envelopes (P8). The owner's rule of 2026-12-12 asks for every core Ableton feature.
- **Alternatives considered:**
  - One `:automation` item type for clips too, with a partner rule (the old plan): it fails audit-02 R1–R5, and the fixes cost about 150–250 lines.
  - Ableton lanes folded under every track: as above, and it doesn't fix clip copies.
  - Native-unit values: every reader would need the effect registry (D4).
  - An Automate button per row: unreachable in Visual and keyframe modes (D5).
  - Alt-drag bend: Alt starts a range on clip rows (`gesture.clj:134-135`); P3 keeps it there and gives Alt to the bend on automation lanes only (Q3 = a).
  - A point selection separate from the time selection: Ableton selects points by selecting time, and one selection serves Delete, the clipboard, Simplify, shapes and the handles.
  - A per-track Records ▸ Parameters input for parameter recording (Q5 a): the Q-P5 model, but Ableton arms automation with one button, and a per-track arm can't reach a folder's effects.
  - Automation Arm in the track list's corner beside Re-Enable: Ableton puts it beside the record button; it moves there only if `timeline-toolbar-fits-the-default-editor-test` can't be kept green.
  - Named segment shapes from a menu (Q3 b): not Ableton's gesture.
  - Sampling touches on the event thread (in `wrap-capture`): a visual editor's drag reaches app state only at its release (§1.9), so its move would be one step; the clock sees it every tick.
  - Writing `:automation-off` during a touch and clearing it at the release: the release has no event of its own that may write the show (the commit is history-excluded), and the curve would stay off until the pass's end.
- **Replace or refactor (rule 12):** refactor in place. `finite-point?` moves to the NEW namespace with its six callers updated in the same commit. P5 moves `thin` below `animation/` with its three callers (pinned by `thin-test`, `thin-keeps-every-sample-within-epsilon-test` and `replay-golden-test`). Every other change extends an existing function.

## 10. Lanes and merge order

One agent, phases in order: they share `model.clj`, `layout.clj`, `canvas_input.clj` and C-4. Each phase merges through the integrator (the `integrate` skill), which runs the full gate, and after P2 also `TAKES_FUZZ_SEEDS=200`; after P4 also `RECORD_FUZZ_SEEDS=200` (the recording walk's sweep). P4 may run as a second lane beside P3 (it shares only `automation/edit-points`, where P3 adds `:replace` and P4 only calls it): if so, it forks from P3's first commit, which adds `:replace`, and merges after P3.

| Phase | Branch | Owns (files, interfaces) | Focused tests | Size | Merges after |
|---|---|---|---|---|---|
| P1 (steps: 1.1 pins → 1.2 C-4 → 1.3 engine → 1.4 ops → 1.5 rows and draw → 1.6 gestures → 1.7 menu and handlers → 1.8 TestFX) | `param-automation/p1` | C-4; `timeline/automation.clj` (NEW); `effects.clj`, `playback.clj`, `replay.clj`, `show_time.clj`, `frame_service.clj`, `model.clj`, `layout.clj`, `recording.clj` (the move only); `timeline/{draw,canvas_input,gesture,drop,header,device_chain,inspector}.clj`, `timeline_editor.clj`, `css/canvas.clj`, `css/timeline.clj`, `events/handlers/timeline.clj`, `subs.clj`; fixtures and the frames golden | §8 P1.1 and P1 | L (about 700 src lines) | the owner says go |
| P2 (steps: 2.0 the automation maths below effects (review-p1-04 #5) → 2.1 orphans → 2.2 lane reuse → 2.3 draw mode → 2.4 indicator and dimmed ∿ → 2.5 override and Re-Enable → 2.6 drawn fader curves) | `param-automation/p2` | `automation.clj`, `model.clj` normalize and ops, `canvas_input.clj`, `toolbar.clj`, `header.clj`, `device_chain.clj`, `effect_parameter_editor.clj`, `effect_param_ui.clj`, `modulator_param_control.clj`, `events/handlers/chain/core.clj`, `events/handlers/modulator.clj`, `css/canvas.clj`, `takes_walk_test.clj`, C-4.3 | §8 P2 | M (about 480) | P1 |
| P3 (steps: 3.1 `:replace`, `:move-span` and the crossing rule in `edit-points`, `:edit-automation` → 3.2 segment hits and the time selection's state → 3.3 gestures and modifiers → 3.4 click count, double-click, hover readout, guide line → 3.5 Delete and Escape → 3.6 TestFX) | `param-automation/p3` | `automation.clj` (`edit-points`), `model.clj` (the new op and labels), `layout.clj`, `gesture.clj`, `canvas_input.clj`, `canvas_interaction.clj` (click count, hover preview), `draw.clj`, `css/canvas.clj`, `events/handlers/timeline.clj`, `timeline_editor.clj` (the canvas value) | §8 P3 | M (about 530) | P2 |
| P4 (steps: 4.1 the Automation Arm setting, its toggle and `refusal` → 4.2 `param-recording` touch-step and runs → 4.3 the clock and render plumbing, the hook's touch set → 4.4 no override while recorded → 4.5 `pass-writes` in `write-pass` → 4.6 the overlay, C-4.6, TestFX) | `param-automation/p4` | `timeline/param_recording.clj` (NEW), `recording.clj` (`default-settings`, `refusal`, `clock-step`, `close-pass`, `pass-report`, `write-pass`), `events/handlers/recording.clj` (`handle-set-option`), `state/domains.clj`, `show_time.clj`, `show_clock.clj`, `frame_service.clj`, `effects.clj` (`automated`), `events/handlers/chain/core.clj`, `views/.../timeline/recording.clj` (`record-controls`, the overlay), `docs/RECORDED_SHOWS.md`, `recording_walk_test.clj` | §8 P4 | M (about 430) | P3 |
| P5 (steps: 5.0 `timeline.recording-draw` split and the open runs on the pass → 5.1 `thin` below `animation/` → 5.2 the edits and ops (Simplify, values, Delete and Clear Automation) → 5.3 the automation menu → 5.4 the Edit Value dialog → 5.5 the clipboard type and its events → 5.6 header menus and keys → 5.7 TestFX) | `param-automation/p5` | `recording.clj`, `recording_draw.clj` (NEW), `param_recording.clj`, `views/.../timeline/recording.clj`, `param_curves.clj`, `replay.clj`, `automation.clj`, `model.clj`, `state/clipboard.clj`, `canvas_input.clj`, `views/dialogs/automation_value.clj` (NEW), `root.clj`, `header.clj`, `events/handlers/timeline.clj` | §8 P5 | M (about 500) | P4 |
| P6 (steps: 6.1 curvature in `value-at` and normal form, the golden row → 6.2 Alt bend → 6.3 Insert Shape → 6.4 the handles and their transforms → 6.5 drawing, contact sheets) | `param-automation/p6` | `param_curves.clj`, `automation.clj`, `layout.clj`, `gesture.clj`, `canvas_input.clj`, `draw.clj`, C-4.1, `recorded-show.edn`, `automated-frames-golden.edn` | §8 P6 | M (about 500) | P5 |
| P7 (steps: 7.1 Automation Mode → 7.2 fold and hide → 7.3 the choosers and Show Automated Parameters Only → 7.4 draw steps on the grid → 7.5 key release and held B → 7.6 TestFX) | `param-automation/p7` | `layout.clj` (`rows`), `model.clj` (two ops), `header.clj`, `gesture.clj` (`draw-step`), `canvas_interaction.clj` (`:on-key-released`), `canvas_input.clj`, `timeline_editor.clj`, `events/handlers/timeline.clj`, `subs.clj`, `css/timeline.clj` | §8 P7 | M (about 420) | P6 |
| P8 (steps: 8.1 C-4.7, the `:scale` specs, `modulation-kind` and `modulated` → 8.2 the hook, the modulation index and `cue-render` → 8.3 normal form, `:set-envelope :mode`, `modulation-target`, the orphan rule → 8.4 the mode toggle, the row, the blue lane and dot, the chooser's track effects → 8.5 the readout → 8.6 the golden row, contact sheets, TestFX) | `param-automation/p8` | `docs/RECORDED_SHOWS.md`, `effects/color.clj`, `effects/intensity.clj`, `param_curves.clj`, `effects.clj` (`automated`), `automation.clj`, `model.clj`, `replay.clj`, `show_time.clj`, `frame_service.clj`, `layout.clj`, `draw.clj`, `header.clj`, `device_chain.clj`, `gesture.clj` (`point-target`'s `:mode`), `css/canvas.clj`, `css/timeline.clj`, `events/handlers/timeline.clj`, `subs.clj`, `recorded-show.edn`, `automated-frames-golden.edn`, `takes_walk_test.clj` | §8 P8 | M (about 450) | P7 |

When P8 lands the plan is done: mark it, pin its links (`plan_links.clj`, planning guide rule 11), and delete it.

## 11. Ableton parity

Every core automation feature of Ableton Live 12's manual, checked 2026-12-12 in [Automation and Editing Envelopes](https://www.ableton.com/en/manual/automation-and-editing-envelopes/) (sections: Recording in Arrangement, Recording in Session, Deleting, Overriding, Drawing and Editing, Drawing Envelopes, Editing Breakpoints, Stretching and Skewing, Simplifying, Inserting Shapes, Locking, Edit Menu Commands, Tempo), [Clip Envelopes](https://www.ableton.com/en/live-manual/12/clip-envelopes/) and the editing grid of [Arrangement View](https://www.ableton.com/en/live-manual/12/arrangement-view/). **Done** names its commit; **P3–P8** is where it is planned; **left out** gives its reason. Counts: 21 done, 30 planned (2 of them partly done), 8 left out.

| # | Ableton (manual section) | Here | Status |
|---|---|---|---|
| 1 | Automation Arm: moves of any control while recording become automation (Recording in Arrangement) | one `#timeline-automation-arm` for every effect parameter (Q5 = b), beside Re-Enable Automation in the track list's corner as built (`as-built-p4.md`); the faders keep their per-track roles (PR-P Q-P5, `recording/roles` `recording.clj:53`) | P4 |
| 2 | A control with no automation gets an envelope when recorded (Recording in Arrangement) | `pass-writes` makes the curve or the envelope key | P4 |
| 3 | Touch: a mouse move writes until you let go (Session Automation Recording Modes) | a touch is the press's transaction (§9.2) | P4 |
| 4 | Latch for a MIDI controller, until the loop's end (Session Automation Recording Modes) | no MIDI or OSC control drives an effect parameter (§1.9) | left out: doesn't exist here |
| 5 | The automation LED on a control (Recording in Arrangement) | the Automate menu's ● (`device_chain.clj:48`, P1 `c7fea49f`), the ● readout (`param_readout.clj:32`, P2 `b6b01184`) | done |
| 6 | Session clip automation, the Session Automation Recording switch, Session-to-Arrangement recording (Recording in Session) | the grid's cells aren't clips on a timeline | left out: no Session view |
| 7 | Delete Automation from a control's menu, or Cmd+Delete (Deleting) | the lane header's Delete Automation, the shortcut with Delete on the canvas | P5 |
| 8 | Delete part of an envelope by editing it (Deleting) | Delete on a time selection (§7.13, P3 `8b66efec`) | done |
| 9 | A hand change while not recording overrides; the LED goes off (Overriding) | `override-on-edit` (`automation.clj:369`, P2 `03e0c58e`), " · off" (`6b1e7011`) | done |
| 10 | Re-Enable Automation, lit while anything is overridden (Overriding) | `#timeline-re-enable-automation` in the track list's corner (`header.clj:534`, `7d4a1fd1`, `138739a1`) | done |
| 11 | Re-Enable one parameter from its menu (Overriding) | the Automate menu's item (`device_chain.clj:48`), the lane's Re-Enable (`header.clj:286`), P2 `6b1e7011` | done |
| 12 | Relaunching a Session clip re-enables (Overriding) | | left out: no Session view |
| 13 | Automation Mode, the A toggle above the track headers (Drawing and Editing 1) | `#timeline-automation-mode`, A | P7 |
| 14 | Clicking a control shows its envelope (Drawing and Editing 2) | the Automate ▾ menu on each device card (D5, P1 `c7fea49f`) | done (Ableton's chooser, reached from the card) |
| 15 | The envelope over the clips in the main lane (Drawing and Editing 3) | a clip's envelope row under its clip, a curve track per track parameter (D1, P1 `cf1a4e9d`) | done (the owner's D1 layout) |
| 16 | The lane header's Device and Control choosers, with LEDs and None (Drawing and Editing 4–5; Clip Envelopes' choosers) | the envelope row's and the curve track's choosers | P7 |
| 17 | Show Automated Parameters Only; Clip Envelopes' "Only show adjusted envelopes" | the choosers' last item | P7 |
| 18 | + moves an envelope to its own lane; Alt/Cmd+ for every automated one (Drawing and Editing 6) | each track parameter is its own curve track (`layout/rows` `:105`); one clip envelope shows at a time, as in Ableton's Clip View | done (by design) |
| 19 | − hides a lane without turning it off (Drawing and Editing 7) | `#timeline-lane-hide-<index>`, `:lane-hidden?` | P7 |
| 20 | A track's fold toggle for its lanes; Left and Right fold and unfold (Drawing and Editing 8) | `#timeline-track-automation-fold-<index>`; the arrows keep nudging (§9.2) | P7 |
| 21 | The lane header's menu: viewing options, clear all automation of the track or a device (Drawing and Editing) | Delete Automation, Clear Automation of the track, clip or effect (P5); show and hide (P7) | P5, P7 |
| 22 | A discrete value axis for switches (Drawing and Editing 3) | `:bool`/`:choice` aren't automatable (§9.4) | left out: owner (D6) |
| 23 | Draw Mode, its switch and B (Drawing Envelopes) | `#timeline-draw-mode`, B (P2 `da228866`) | done |
| 24 | Holding B toggles Draw Mode for one edit (Drawing Envelopes) | `on-key-released` | P7 |
| 25 | Drawing makes steps as wide as the grid (Drawing Envelopes) | §7.22 | P7 |
| 26 | Shift draws a step's value finer (Drawing Envelopes) | §7.22 | P7 |
| 27 | Freehand with the grid off or Alt/Cmd held (Drawing Envelopes) | freehand always (P2 `da228866`); P7 makes it the snap-off or shortcut case | P7 (partly done) |
| 28 | Click on a segment adds a point (Editing Breakpoints) | on the line (P3 `c2b4352b`) | done |
| 29 | Double-click off the line adds a point (Editing Breakpoints) | `:click-count` (P3 `078996d7`) | done |
| 30 | Click on a point deletes it (Editing Breakpoints) | P1 `2e73e340` | done |
| 31 | A value shown on create, hover and drag (Editing Breakpoints) | drag and add (P1 `cf1a4e9d`); hover, the nearest point on a segment (P3 `078996d7`) | done |
| 32 | Drag a point; the selected ones follow; a guide line (Editing Breakpoints) | one point (P1); the selection (P3 `c2b4352b`) and the line (`078996d7`) | done |
| 33 | Edit Value (selected points move relatively) and Add Value (Editing Breakpoints) | the dialog (§7.16) | P5 |
| 34 | Select a segment (near it, or Shift on it), drag it; in a time selection, edges inserted and the block moves (Editing Breakpoints) | `:move-span` (§7.12, P3 `fce96347`, `c2b4352b`) | done |
| 35 | Snap to the grid; Alt (Win) / Cmd (Mac) bypasses it (Editing Breakpoints; Using the Editing Grid) | `model/snap` (P1); the shortcut bypasses it on lanes (§9.2, P3 `c2b4352b`) | done |
| 36 | Snap to a neighbour's time; dragging over a neighbour removes it (Editing Breakpoints) | a point snaps within 5 px (P3 `c2b4352b`), a segment or the selection's points too (`02ddc222`); the crossing rule (`fce96347`) | done |
| 37 | Shift restricts a drag to one axis (Editing Breakpoints) | §7.12 (P3 `c2b4352b`) | done |
| 38 | Shift drags a value finer (Editing Breakpoints) | ¼ (`gesture.clj:203`, P1 `2e73e340`) | done |
| 39 | Alt (Option) drags a segment into a curve; Alt and a double-click straightens it (Editing Breakpoints) | §7.18 (Q3 = a) | P6 |
| 40 | A drag in the background defines a time selection (Editing Breakpoints) | `:auto-selection`, across lanes (P3 `b513f575`, `c2b4352b`) | done |
| 41 | The top and bottom handles stretch values; Shift fine; snaps; clips beyond the bounds (Stretching and Skewing) | §7.20 | P6 |
| 42 | The left and right handles stretch time; points run over go; Shift moves them; Alt/Cmd skips the snap (Stretching and Skewing) | §7.20 | P6 |
| 43 | The corner handles skew (Stretching and Skewing) | §7.20 | P6 |
| 44 | Alt mirrors the opposite handle (Stretching and Skewing) | §7.20 | P6 |
| 45 | Simplify Envelope on a time selection (Simplifying) | `:simplify` with straight segments (Ableton may also fit curves: *unverified*) | P5 |
| 46 | Insert a sine, triangle, saw, inverse saw or square over the selection, or one grid step (Inserting Shapes) | §7.19 | P6 |
| 47 | The ramps and ADSR, joined to the values before and after (Inserting Shapes) | §7.19 | P6 |
| 48 | Lock Envelopes: automation stays put when clips move (Locking) | clip envelopes always ride with their clip, track curves never do (D1) | left out: owner (D1) |
| 49 | Cut, Copy, Duplicate and Delete on a lane's selection touch only that envelope (Edit Menu Commands) | §7.17; Delete in P3 | P5 |
| 50 | Several lanes at once (Edit Menu Commands) | the time selection's `:lanes`, `:edit-automation` (P3); the clipboard (P5) | P5 (partly done) |
| 51 | Edits on the clip track take the clip's envelopes along (Edit Menu Commands) | `chains/fresh-ids` copies an envelope with its clip (P1 `616cf164`, `1b8c8a39`; the takes walk, P2 `cfaf1629`) | done |
| 52 | Paste onto another parameter (Edit Menu Commands) | §7.17 | P5 |
| 53 | Tempo automation and its value range boxes (Editing the Tempo Automation) | BPM isn't automatable (§9.4) | left out: owner (D6) |
| 54 | The Clip View's Envelopes tab: Device and Control choosers with LEDs, the track's devices listed (Clip Envelopes) | the envelope row's header (row 16); in Modulation mode its track's effects too (P8) | P7, P8 |
| 55 | Automation and Modulation envelopes for a clip, red and blue LEDs (Mixer and Device Clip Envelopes) | the envelope row's Automation / Modulation toggle, a blue modulation lane and dot, Ableton's rule per kind (§7.23; Q4) | P8 |
| 56 | Clear Envelope (Clip Envelopes) | Delete Automation on the envelope row | P5 |
| 57 | Unlinking an envelope from its clip: its own loop, region and start marker (Unlinking Clip Envelopes) | a clip here has no loop of its own: its own beat runs straight from its offset (`clip-timing-ctx`, `playback.clj:52`) | left out: doesn't exist here |
| 58 | Audio and MIDI clip envelopes (transposition, gain, sample offset, MIDI controllers), warp-linked envelopes, MIDI Envelope Auto-Reset (Clip Envelopes) | there are no audio or MIDI clips | left out: doesn't exist here |
| 59 | Recording obeys Arrangement punch and loop (Recording in Arrangement) | passes, Punch (`punch-opens` `recording.clj:630`) and the loop's passes, as faders (§7.14) | P4 |
