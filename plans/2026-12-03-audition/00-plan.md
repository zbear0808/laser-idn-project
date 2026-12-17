# Audition: see what you edit before it goes out

**Status:** Proposed (2026-12-03)   **Last verified against:** 426648c2
**Stale citations (checked at 5ad5a88d):** `views/components/zone_pattern_editor.clj` is deleted, and E-STOP replaced the BLACKOUT hold (`cfb93621`); refresh before building.
**Depends on:** none   **Supersedes:** none   **Related findings:** 02 BL-2, BL-3, BL-4, BL-11 (§5 F2, F3); 01 FR-7 (§5 feature 3); 03 TS-6, TS-7 (§5 feature 3); 04 LV-4, LV-8 (the cells only)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. Review IDs are `plans/2026-12-03-ux-review/0n-*.md`.

## Start here

Opening a cell never plays it again, and every editor shows what it edits without sending it. A plain press on a cell acts at once, on the press; ⇧-click (Shift-click) or the menu opens its editor; ⇧-drag moves it. The cue editor gets an off-air preview and ▶/■ for its cue; the timeline editor gets a preview pane and an **Audition** switch that plays any show, one that follows timecode or the CDJs too, in that pane only; the effect-cell editor previews the cell on one cue. A last phase draws each modulator's wave and live value. Nothing on the wire, in a saved file or in the safety stage changes.

**Nothing is built. Next is P1.** Read §1 and §2, then your phase in §4.

**Where this meets the other four plans** (named interfaces; nothing assumed about their internals):
- **dark-means-dark:** the cue editor's ▶ dispatches `:grid/activate-cell`, a cue start like a cell press, so that plan's rule for a start while dark applies to it unchanged. Off-air panes are not light: they keep drawing during BLACKOUT and say NOT SENT.
- **honest-status:** a pane's tag reads `(:running? (subs/connection-status))` (`subs.clj:663-728`) today; if that plan publishes a per-laser "lit" fact, the tag reads it instead. P4 publishes `subs/timeline-audition` (**NEW**) for its band if it wants an AUDITION state.
- **safe-by-default:** the pane's laser menu lists lasers as the Preview Grid's picker does (`views/components/preview.clj:385-423`); a mark that plan adds to audience lasers there shows here too.
- **controls-map:** one gesture is shared. P1 makes ⇧-click open a cell's editor; while controls-map's Map mode is on, ⇧-click on a cell adds a second control instead (its §10), and P1's ⇧-click comes back when Map mode ends. P1 changes no binding; a learned key still plays its cell through the input router, not through these gestures.

### Decisions for the owner

The body assumes the ★ answers. Nothing here touches the safety stage (AGENTS.md "Safety Stage: Ask First"); P2 only adds tests that pin that off-air frames never reach a driver.

1. **When does a cell act, and what opens it?** (Overview Q9 asks for a double-click that only opens. A press and the first click of a double-click are the same event until a second one comes, up to the OS double-click time later, so that needs every single click to wait that long.) ★ A plain primary press acts on the press: a cue cell starts or stops by its trigger mode, an effect cell switches; nothing waits. A filled cell opens by ⇧-click (Shift-click) or right-click → Edit…; a double-click opens only an empty cell, and on a filled one it is two presses, as in the vibe picker today. ⇧-drag moves a cell; a plain drag does nothing after its press. *Otherwise:* (b) Q9 as asked: every single click waits out the double-click time (about 500 ms on each live press; §9 A1); (c) a name strip along each cell's bottom that selects, opens and drags while the rest fires (Resolume): no modifier, but a quarter of each cell stops firing, and P1's table and the cell layout change (§9 A2); (d) ⌥ (Alt) instead of ⇧, as review 04 sketched: only P1's modifier check changes, but each is a risk nobody has checked: releasing Alt may hand the keys to the app's JavaFX menu bar on Windows and Linux (`views/components/title_bar.clj:329-330`), Option asks a macOS drag for a copy while the cells offer only a move, and some Linux desktops move the window on Alt-drag (§9 A8).
2. **May an editor's preview render a cue the lasers aren't drawing, sometimes a second time in a tick?** Zones invariant 8 reads "One render per cue per tick" (`plans/2026-11-19-zones/01-model-and-routing-spec.md@e842569c:273`). ★ Yes, with the invariant amended to: *"One render per cue per tick for output. Each open editor may render one more, off air: on the FX thread, only while its window shows, never in the snapshot's `:cues`, never sent."* The cue editor reuses the live render while its cue plays, so for it the old rule still holds. A cue is rendered more than once in a tick only when more than one thing draws it: the lasers and an editor (the effect-cell editor previewing a playing cue with the cell off, P5; Audition of a show that also plays live, P4), or two editors at once. Design B's NEXT preview bends the same rule with the same limits: shared frames, preview only, output never waits (`plans/2026-11-21-live-performance-ux/designs/B-now-next.md:105-111`). Cost *unverified*: probe P-1 (§8). *If no:* panes only mirror live renders ("Not playing: ▶ plays it on the lasers"), P4 and P5 go, and BL-3's private look stays impossible.
3. **Does the timeline editor's ▶ stay on the lasers?** ★ Yes: ▶ and Space play the show live, as today (`laser-show.ui-test.timeline-editor-test/timeline-play-button-starts-from-cursor` pins it), and **Audition**, a toolbar switch that starts off for each editor session, sends the transport to the pane instead. *Otherwise:* Audition on by default: safer at a venue, but ▶ stops doing what it does today.
4. **Should a show that follows timecode or the CDJs also play by hand on the lasers without touching its Sync** (review 03's switch, like a DAW's external sync)? ★ Not in this plan. Audition plays it in the pane without taking it from its source; Sync Off plays it on the lasers, as today. §9 A4 gives the override's state (`[:playback :by-hand]`), its playback key and how it is given back, ready if you say yes; it changes the chase protocol in about twelve places.
5. **The effect-cell preview: with the other cells that are on, or this cell alone?** ★ With the cells that are on now plus this one: what switching it on would do now (a Master at half shows dimmed). *Otherwise:* this cell alone on the cue; one line in `show-clock/off-air-entries` changes.
6. **Is the modulator readout (P6) in?** ★ Yes, last. *Otherwise:* BL-4 stays open; nothing else depends on P6.

### Phases

Each phase is shippable alone, on its own branch, in this order. P1 is first because it is small and removes unasked light: today every double-click to edit plays or stops the cell on the lasers.

| Phase | Branch | After it, you can… | Size | Tier |
|---|---|---|---|---|
| P1 | `audition/p1` | press a cell and it acts at once; open or move one without playing it | S | 1 |
| P2 | `audition/p2` | see the cue you edit, off air, and play or stop it from its editor | M | 1 |
| P3 | `audition/p3` | see a show alone in its editor: what plays, or the moment at the cursor | M | 1 |
| P4 | `audition/p4` | audition any show, one on timecode or the CDJs too, in the pane, never on the lasers | M | 1 |
| P5 | `audition/p5` | judge an effect cell on one cue before switching it on | S | 1 |
| P6 | `audition/p6` | see what each ∿ does: its wave and its value now | M | 1 |

**Kept, from the reviews' "What works well":** one non-modal editor that follows the grid, and a click in the bank that adds and selects (02 §4); one click plays and stops a cue (04 §4), now on the press like Perform's pads; the timeline's gestures that preview locally and commit once, and the MTC chase that sets position (03 §4), which Audition never touches; the zone pattern editor's Now row, the model for P6.

## 1. Current behaviour (file:line)

### 1.1 The cells

`generic-grid-cell` (`views/components/grid_cell.clj:105-242`) handles every mouse button in one `:on-mouse-clicked` (`:157-179`), so a cell acts on release. Cue cells pass `:grid/trigger-cell` and `:cue-chain/open-editor` (`:378-379`); effect cells `:effects/toggle-cell` and `:effect-chain/open-editor` (`:538-539`). Both always have a context menu (`:234-242`), so the secondary-button branch (`:166-175`) never runs for them.

| Gesture today | Filled cue cell | Empty cue cell | Filled effect cell | Empty effect cell |
|---|---|---|---|---|
| press | nothing | nothing | nothing | nothing |
| release (click, count 1) | `:grid/trigger-cell`: starts or stops it by its trigger mode, selects it (`events/handlers/grid.clj:91-120`) | the same event: selects | `:effects/toggle-cell`: on or off for every playing cue, selects (`events/handlers/effects.clj:30-51`) | selects (`:45-47`) |
| double-click (count 2) | the first click already acted, then the editor opens (`grid_cell.clj:161-164`) | the editor opens (Create) | already switched (on Master: the dimmer stops applying), then the editor | the editor opens |
| right-click | the menu: Copy, Paste, Edit Cue…, Clear, Learn… (`:323-370`) | Create Cue, Paste (`:338-344`) | the menu with Edit Effect Chain… (`:488-530`) | the same menu |
| drag past the threshold | a MOVE drag (`views/components/drag_drop_cell.clj:238-251`); no click follows; the drop sends `:grid/move-cell` | no drag (`:249`) | `:effects/move-cell` | no drag |
| a modifier + click | as a plain click: no modifier is read | | | |

The hints say "Click: play or stop · Double-click or right-click: edit · Drag: move" (`views/tabs/grid.clj:34`) and "Click: on or off · …" (`views/tabs/effects.clj:25`). Perform's pads act on press, through a pure classifier of the raw event (`events/handlers/vibes.clj:40-60`; `views/components/vibe_pads.clj:87-90`). The vibe picker reuses `generic-grid-cell` with the same event on click and double-click, "a double click is two clicks" (`views/components/vibe_picker.clj:73-82`).

### 1.2 The editors

- **Cue editor** (`views/dialogs/cue_chain_editor.clj:252-468`): lists, banks and parameters; a footer with Target, Pattern, Trigger, ⚡ Triggers…, New Show from Cue and Close (`:416-468`). No preview, no ▶. It opens at 1120 × 760 (`:305-306`; minimum 960 × 640, `:482-483`), over most of a 1280 × 800 screen's Preview Grid.
- **Effect-cell editor** (`views/dialogs/effect_chain_editor.clj:80-186`, 800 × 550 at `:106-107`): its only way to see a cell is **Active** (`:168-172`), `:effects/toggle-cell` with the box's value, which changes every playing cue on every laser. A new cell starts off (`events/handlers/effects.clj:160-163`).
- **Timeline editor** (`views/dialogs/timeline_cue_editor.clj:64-133`; `views/components/visual_editors/timeline_editor.clj:872-1027`): lanes, a detail panel, a browser; no picture. ⏮ ▶ ■ (`timeline_editor.clj:690-702`) and Space (`timeline_cue_editor.clj:139-147`; `timeline_editor.clj:426-427`) write the show's playback key `[:show id]` (`events/handlers/timeline.clj:403-450`): live output while streaming. For a show whose Sync is TC or CDJ the buttons are disabled with the reason in their tooltips (`timeline_editor.clj:691-701`), which a disabled button never shows, and every transport event is dropped (`unless-chasing`, `timeline.clj:383-386`, `:689-695`); the Shows table refuses Play with "Untick TC to play it by hand" (`events/handlers/shows.clj:190-195`), a tick that no longer exists.

### 1.3 What is rendered, and where it shows

- The show clock renders the playing cues, the intents in `[:playback :active-cues]` and the shows a source drives, only while `[:playback :playing?]` (`services/show_clock.clj:310-312`; `animation/show_time.clj:476-500`), each once per tick (`laser-show.services.show-clock-test/renders-once-per-tick-test`).
- It already reads which editors are open (`edited-cells`, `show_clock.clj:111-120`), only to count an edited cue's item points for its warning.
- The snapshot carries the preview as a delay the FX thread forces (`show_clock.clj:324`; `services/frame_service.clj:559-587`), drawn by `clock-view/ext-clock-redraw` (`views/components/clock_view.clj:86-104`), whose timer skips pulses while its window isn't showing (`:65-69`).
- A preview pane shows the master view, a group or a laser of that output, never one cue (`views/components/preview.clj:148-161`).
- The engines compose from the snapshot's `:cues`, `:routing`, `:engine-inputs`, `:projector-ctx` and `:playing?` only (`backend/multi_engine.clj:186-249`).

### 1.4 Modulators

A ∿ parameter shows a type menu and its rows, no value (`views/components/modulator_param_control.clj:556-559`, `:590-595`). The zone pattern editor's Now row redraws from the tick without app state (`views/components/zone_pattern_editor.clj:245-253`, `:450-459`): the model for P6.

## 2. Root cause

1. **One gesture carries both meanings.** A double-click is a whole click and then another, and the cell acts on the click (`grid_cell.clj:157-179`): opening needs a click that has already acted, and acting waits for the release.
2. **Rendering exists only for output.** Show time makes runs only from `[:playback :active-cues]` (`show_time.clj:183-194`), the transport gates the render (`show_clock.clj:310-312`), and the snapshot has one preview, the output's. Nothing can draw a cue for one screen alone.
3. **A show has one transport target.** The editor's transport writes `[:show id]`, the key a show's source also drives (`timeline.clj:409-450`), so a following show can be played only by taking the key from its source, which `unless-chasing` forbids.
4. **A modulator's value lives inside one render** (`effects/resolve-effect-params`, `animation/effects.clj:558`) and is never published.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `pointer-action`, a pure classifier of a pad's raw event (`events/handlers/vibes.clj:40-60`) | the model for P1's `grid-cell/pointer-gesture`, tested as data |
| `:grid/trigger-cell`, `:grid/select-cell`, `:effects/toggle-cell`, `:cue-chain/open-editor`, `:effect-chain/open-editor` (`events/handlers/grid.clj:238-243`; `effects.clj:191-198`; `cue_chain.clj:58-77`) | P1 sends the same events from other gestures; no handler changes |
| `make-drag-detected-handler` (`drag_drop_cell.clj:238-251`) | gains a modifier option; the drop side is unchanged |
| `ui/modifier-click!`, `ui/press-node!`, `ui/release-node!`, `ui/fire-drag-detected!` (`test/laser_show/ui_test/testfx.clj:359-427`, `:523-536`) | P1's tests; `fire-drag-detected!` gains `:shift?`, and `double-click-node!` (**NEW**) sits beside them |
| `run-for`, `reconcile-runs`, `advance`, `apply-requests` (`animation/show_time.clj:161-212`, `:122-150`) | an off-air run is a run: started, advanced, restarted and aligned the same way, in its own map |
| `render-cue`, `edited-cells` (`services/show_clock.clj:82-120`) | the off-air render is the same per-cue render; the entry builder reads the dialogs as `edited-cells` does |
| `render-context-with-inputs`, `generate-frames-by-zone`, `preview-data` (`services/frame_service.clj:134-165`, `:426-527`, `:559-587`) | the tick's own context and chain; a pane's data is `preview-data` of one cue |
| the snapshot's `:preview` delay (`show_clock.clj:324`) and `laser-show.services.show-clock-test/preview-is-built-after-the-engines-wake-test` | the pattern for `:off-air`: a delay the FX thread forces |
| `draw-preview`, `cell-points` (`preview.clj:133-161`); `output-thumbnail`'s canvas-and-labels row (`:261-331`) | the pane draws, and picks a laser, as a Preview Grid cell does; its tag is set by its painter |
| `ext-clock-redraw` (`clock_view.clj:86-104`) | the pane's and the readout's timers: off-app-state, paused while the window is hidden |
| `menu-model` with `:scope :preview`, `menu-items` (`views/components/target_control.clj:51-120`, `:138-174`) | the pane's ▾: the Preview Grid's rows, audience marks included |
| `:grid/activate-cell`, `:grid/release-cell` (`grid.clj:122-136`), `subs/cue-cell-active?` (`subs.clj:311-316`) | the cue pane's ▶ and ■, and which one shows |
| the timeline transport handlers and `unless-chasing` (`events/handlers/timeline.clj:383-450`) | P4 routes them to the audition while it is on |
| `get-cue-timing-context` (`animation/cue_timing.clj:201-226`), `cue-bpm` (`timeline/playback.clj:22-26`) | the timeline still's timing at the cursor |
| `redraw-overlay!`, `redraw-readout!`, `follow!` (`timeline_editor.clj:522-551`, `:598-611`) | draw the audition's position while it is on |
| `redraw-now!` (`zone_pattern_editor.clj:245-253`); `resolve-params-global` (`animation/effects.clj:453-473`) | P6: redrawn from the tick; one ∿ evaluated at the pane's timing |
| `dac/start!`, `dac/frames` (`test/laser_show/idn/fake_dac.clj:39`, `:267`), `with-engines` (`test/laser_show/services/show_clock_test.clj:213-236`) | the end-to-end pin that nothing off air reaches a driver |

## 4. Changes per phase and namespace

### P1 · Cells act on press (S, Tier 1, `audition/p1`)

- `laser-show.views.components.grid-cell` (`grid_cell.clj:105-544`):
  - **NEW** `pointer-gesture` [{:keys [kind button click-count shift? ctrl? alt? meta?]} has-content?] → `:press`, `:open` or nil (§7.1). Pure; the handlers build its map from the MouseEvent.
  - `generic-grid-cell`: **NEW** props `:press-event`, `:open-event`, `:select-event`. With `:press-event`, `:on-mouse-pressed` dispatches it on `:press`, and `:on-mouse-clicked` dispatches `:select-event` then `:open-event` on `:open`; the drag-detected handler gets `:modifier :shift`. Without it (the vibe picker) the click path at `:157-179` stays as it is.
  - `grid-cell` (`:371-385`) passes `:grid/trigger-cell`, `:cue-chain/open-editor` and `:grid/select-cell`; `effects-cell` (`:531-544`) `:effects/toggle-cell` and `:effect-chain/open-editor`. The menus say "Edit Cue... (⇧Click)" (`:332`) and "Edit Effect Chain... (⇧Click)" (`:497`).
- `laser-show.views.components.drag-drop-cell` (`:238-251`): `make-drag-detected-handler` takes `:modifier :shift`; without Shift held at DRAG_DETECTED it starts no drag. On Windows Shift is already a drag's "move", so the MOVE-only drag (`:250`, `:280`) is unchanged.
- `laser-show.views.components.shortcuts` (`:12-23`): **NEW** `shift-text` [platform word]: "⇧Click" on macOS, "Shift+Click" elsewhere, as `shortcut-text` writes ⌘.
- `laser-show.views.tabs.grid` (`:34`) and `.effects` (`:25`): the hints (§4.7). `README.md:50` and `:54` ("double-click or right-click it to edit", "or a double-click") and `QUICKSTART.md:44` ("Double-click a pad… Drag a pad onto another to move it") get the same words.
- Test helpers (`test/laser_show/ui_test/testfx.clj`): `fire-drag-detected!` takes `:shift?`; **NEW** `double-click-node!`, two clicks fired at a node as `fire-modified-click!` fires one (`:332-357`).

### P2 · The cue editor's pane, ▶ and ■ (M, Tier 1, `audition/p2`)

- `laser-show.animation.show-time`:
  - **NEW** `off-air-intents` [state] → {editor intent} (§7.3), from `[:ui :dialogs :cue-chain-editor]` here; P4 and P5 add their editors.
  - `step` (`:385-425`): a private `reconcile-off-air` after `reconcile-runs` keeps `:off-air {run-id timing}` to the intents, with `run-for`; `advance` (`:198-212`) and `apply-requests` (`:122-150`) treat `:off-air` like `:runs`, so Stop and Retrigger restart a pane as they restart a cue. `initial-runtime` (`:54-69`) and `!runtime`'s doc (`:71-80`) gain the key. `positions`, `active-runs` and the chase never read it.
  - **NEW** `off-air-timing` [runtime editor]: that editor's run.
- `laser-show.services.show-clock`:
  - **What it renders.** The edited cue alone, at its off-air run: what a press now would draw, from the cue's start and gliding onto the beat as a live run does (`start-timing`, `cue_timing.clj:321-334`). It goes through the same chain as output, `render-cue` with the tick's render context: the effect cells that are on, its column's default target, the zone stage. The pane's ▾ can show it "as Stage Left draws it", that laser's composition before its calibration, as a Preview Grid laser cell shows (`preview.clj:148-161`).
  - **Thread and rate.** The off-air run's timing moves on the clock thread, in `step` (arithmetic only). The render runs on the FX thread, when the pane's timer forces the newest tick's entry: at most once per tick (60 Hz), only while the editor is open and its window shows. A busy FX thread skips ticks; it never queues them, and the engines never wait for it.
  - `render` (`:122-151`) takes the tick's render context as a delay, forced only when a cue plays; the off-air entries share it.
  - **NEW** private `off-air-entries` [state runtime cues routing render-ctx] → the snapshot's `:off-air` (§7.4): a key the tick renders reuses its live entry; any other is `(delay (frame-service/preview-data [{:cell k :zone-frames …}] routing))`, its render failures under `[:off-air editor]` (added to `backend/output_errors.clj:9-13`'s key list).
  - `tick!` (`:269-330`) assocs `:off-air` only when there is one; the ns docstring and the snapshot's doc (`show_time.clj:534-547`) say what it is and that no engine reads it.
- `laser-show.views.components.off-air-pane` (**NEW**): `pane` [{:keys [editor side actions empty-text]}], the tag, a canvas under `ext-clock-redraw`, the ▾ and ↻; `redraw!` [node snapshot user-data], FX thread only, interop type-hinted (the reflection check). New because three editors share it and `preview.clj` is the Preview Grid's, which honest-status owns.
- `laser-show.views.dialogs.cue-chain-editor` (`:252-468`): a third column, 288 px, with the pane, ▶/■ and the hint (§4.7); the minimum grows to 1040 × 640 (`:482-483`) so the effect bank's buttons keep one row (about 430 px in `screens/dialogs/cue-chain-editor-effects.png`).
- `laser-show.events.handlers.ui` (`ui.clj:193-213`): **NEW** `:off-air/restart`, `:off-air/set-target`; `events/handlers.clj:48-92` routes the domain "off-air" to `ui/handle`, as it routes "preview".
- `laser-show.subs`: **NEW** `off-air-target` [context editor], one `get-in` (not `dialog-data`, which reads every dialog, `subs.clj:741-748`).
- `laser-show.css.cue-chain-editor`: the pane's classes, from `theme/semantic-colors` (no hex): the PREVIEW frame dashed in `accent-warning` (design B's amber), ON AIR in `accent-success`, OUTPUT OFF in `text-muted`. If honest-status's state tokens land first, ON AIR and OUTPUT OFF take its live and off tokens.
- `plans/2026-11-19-zones/01-model-and-routing-spec.md@e842569c:273` and `00-overview.md:120`: invariant 8 reworded as D2 says, in P2's first commit.

### P3 · The timeline editor's pane (M, Tier 1, `audition/p3`)

- `show-clock/off-air-entries`: the timeline editor's entry: `:live` while its show's key renders; otherwise `:still` at `[:ui :timeline-editor id :cursor-beat]`, timed by `get-cue-timing-context` at that beat and `cue-bpm`, with a `:still-key`.
- `off-air-pane/redraw!`: draws a `:still` again only when its `:still-key` changes (it keeps the last one in the canvas's properties, as `redraw-cell!` keeps `::drawn`, `preview.clj:174-178`).
- `laser-show.views.components.visual-editors.timeline-editor`: `editor-body` (`:872-1027`) puts the pane as the inner border-pane's `:right`, while `[:ui :timeline-prefs :preview-open?]` (default true); `toolbar` (`:674-798`) gets a Preview toggle beside the browser's (`:793-795`).
- `laser-show.events.handlers.timeline`: **NEW** `:timeline/toggle-preview`, beside `:timeline/toggle-add-panel` (`:729-736`).

### P4 · Audition (M, Tier 1, `audition/p4`)

Millumin's Silent Edition for one show (`plans/2026-11-21-live-performance-ux/research/02-vj-and-dj-software.md:39`): the editor's transport plays the show in the pane, and the lasers keep whatever they had.

- `laser-show.events.handlers.timeline`:
  - **NEW** `:timeline/set-audition` {:show-id :on?} in `show-handlers` (`:670-711`): `[:ui :dialogs :timeline-cue-editor :audition]` becomes `{:on? true}`, or goes.
  - `handle-play`, `-pause`, `-toggle-play`, `-stop`, `-seek` (`:403-450`): while the audition is on for that show they write its `:run :start-beat :paused? :seek` instead of `[:playback :active-cues k]`; the cursor moves as today. `unless-chasing` (`:383-386`) lets them through while auditioning.
- `laser-show.events.handlers.shows`: `open-editor` (`:89-114`) drops `:audition` on every open, so Audition starts off; `by-hand-refusal` (`:190-195`) says "Follows timecode. Set Sync to Off to play it on the lasers, or Audition it in its editor." (the CDJ line likewise). `README.md:140` gains a sentence on Audition.
- `show-time`: `off-air-intents` adds the timeline editor's audition (`:timeline? true`); `pending-reports` (`:337-360`) adds `{:event/type :show-clock/off-air-ended :editor :timeline-cue-editor :run r}` for an ended audition run whose intent still names it.
- `laser-show.events.handlers.timing` (`:446`): **NEW** `:show-clock/off-air-ended` clears the audition's `:run` when it is still r.
- `timeline-editor`: `toolbar` gets the Audition toggle; ⏮ ▶ ■ (`:690-702`) are enabled while auditioning; a **NEW** `timeline-follow-hint` label says why they aren't, for a following show not auditioned. `redraw-overlay!`, `redraw-readout!` and `follow!` read `[:off-air :timeline-cue-editor :beats]` while their user data says `:audition? true`.
- `laser-show.css.canvas` (`:57-58`): **NEW** `tl-audition-playhead`, amber, drawn dashed.
- `laser-show.subs`: **NEW** `timeline-audition` [context show-id] → `{:on? :transport}`.

### P5 · The effect-cell editor's pane (S, Tier 1, `audition/p5`)

- `laser-show.events.handlers.effects/handle-effect-chain-open-editor` (`:119-133`): sets `:preview-on`, the default cue (§7.5).
- `ui.clj`: **NEW** `:off-air/set-cue`.
- `show-time/off-air-intents` and `show-clock/off-air-entries`: the effect editor's entry, its cue rendered with the cell taken as on (D5): the render context of `(assoc-in state [:chains :effect-chains cell :active?] true)`, at the cue's live run when it plays, else the editor's off-air run.
- `laser-show.views.dialogs.effect-chain-editor` (`:80-186`): the pane column with **Preview on ▾**; the footer's box reads "On for every playing cue" (`:168-172`); preferred width 1088 (`:106`).
- `laser-show.subs`: **NEW** `preview-cue-choices` [context]: the cues with content, in reading order, as "B2 · Spin star".

### P6 · What a modulator does (M, Tier 1, `audition/p6`)

- `show-clock/off-air-entries`: each entry also carries `:ctx`, the timing context its frames were made at (input values and presses in it).
- `laser-show.views.components.modulator-readout` (**NEW**): `readout` [{:keys [editor param-key config min max]}], a 160 × 28 canvas (the wave over one period, a dot at the value now) and a line of words; pure `wave-points` [config min max n] and `value-at` [config ctx] (through `resolve-params-global`). New: `modulator_param_control.clj` is 758 lines of controls with no drawing.
- `laser-show.views.components.modulator-param-control` (`:484-599`): the readout under the type selector while modulated (`:556-559`), told its editor through **NEW** `:editor` in `:modulator-event-base`.

### 4.7 Screens: what is where, and the exact words

**Grid and Effects tabs.** Hints: "Click: play or stop · ⇧Click or right-click: edit · ⇧Drag: move" and "Click: on or off · ⇧Click or right-click: edit · ⇧Drag: move" (Shift+Click, Shift+Drag on Windows and Linux). The empty Effects hint stays "Effect cells change every playing cue. Double-click one to start".

**Cue editor** (1120 × 760; a mockup is in `mockups/cue-editor-pane.png`):

```
┌ Comet spiral ──────────────────────────────────────────────────────────────────────────────┐
│ CUE CHAIN          │ Geometric  Wave  Beam                     │ PREVIEW · NOT SENT ┄┄┄┄┄┄ │
│  ✓ Spiral [All]    │ [Circle][Square][Triangle][Spiral][Star]  │ ┌─────────────────────┐   │
│                    │ Target: (All)                             │ │                     │   │
│                    │ PRESET: Spiral  Color ■ · Turns ─●─ 3 …   │ │      264 × 264      │   │
│ ITEM EFFECTS       │ Shape  Color  Intensity                   │ │                     │   │
│  ✓ Trace Fade      │ [Corner Pin][Rotation][Scale]…            │ └─────────────────────┘   │
│  ✓ Rotation        │ PARAMETERS: Rotation  Angle ∿ …           │ [Whole cue ▾]  [↻]        │
│                    │                                           │ [▶ Play on lasers]        │
│                    │                                           │ Never sent. ▶ plays it    │
│                    │                                           │ for real.                 │
├────────────────────┴───────────────────────────────────────────┴───────────────────────────┤
│ Target: (All)  Pattern: None  Trigger: Toggle  ⚡ Triggers…           New Show from Cue  Close │
└────────────────────────────────────────────────────────────────────────────────────────────┘
```

| Element (id) | When | Words |
|---|---|---|
| tag (`off-air-tag-cue-chain-editor`) | the tick doesn't render it for output | **PREVIEW · NOT SENT**, amber, dashed frame |
| | it renders for output, Stream on | **ON AIR**, green, solid frame |
| | it renders for output, Stream off | **PLAYING · OUTPUT OFF**, grey |
| canvas (`off-air-canvas-…`) message | no shape in the cue / the picked laser gets none / no fresh tick | "Add a shape from the bank" / "Stage Left draws none of this cue" / "Show clock stopped" |
| ▾ (`off-air-target-…`) | | "Whole cue", then the Preview Grid's rows ("All", the zones, the groups, each laser; "· audience" where it applies) |
| ↻ (`off-air-restart-…`) | disabled while the cue plays | tooltip "Start the preview again, as a press would start it" |
| ▶ / ■ (`cue-play-button`) | not playing / playing or held | "▶ Play on lasers" (tooltip "Starts this cue as a press of its cell does") / "■ Stop" (tooltip "Stops this cue"); with no shape, ▶ is disabled and the hint reads "Add a shape first" |
| hint | | "Never sent. ▶ plays it for real." |

**Effect-cell editor** (1088 × 550): the same pane at the right, its square 240 px, with "Preview on: [B2 · Spin star ▾]" over the ▾ and ↻; no cue anywhere: "Make a cue on the Grid to preview this on". The hint: "Shows this cell on that cue as if it were on. Nothing changes until you tick On." The footer's box: "On for every playing cue".

**Timeline editor** (1280 × 760): the pane, 280 px, right of the lanes and left of the browser; its tags add **AT THE CURSOR · NOT SENT** (stopped) and **AUDITION · NOT SENT**; its ▾ starts at "Whole show". The toolbar: `⏮ ▶ ■ │ 17.1.1 ≈00:00:32:00 │ MTC — │ Follows timecode · Audition plays it here │ [🎧 Audition] │ 120.0 BPM 🔒 │ …  [👁] [⊞] [≡]`. Audition's tooltip: "Play this show here only. Nothing goes to the lasers, and a show on timecode or the CDJs keeps following them." The follow hint (`timeline-follow-hint`) reads "Follows timecode · Audition plays it here" or "Follows the CDJs · Audition plays it here", only while ▶ is disabled. While auditioning, the playhead is amber and dashed. The Preview toggle (`timeline-preview-toggle`): "Preview pane (on)/(off)".

**A ∿ row** (P6): under the type selector, `[ ∿∿∿∿●∿∿∿ ]  sine −20° → 20° · every 2 beats · now 12°`. Along the shape: "position X 0 → 1 · along the shape" (no dot). A fader: "fader 1 · now 0.50". MIDI or OSC: "follows its control" (no dot).

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:ui :dialogs <editor> :preview-run]` **NEW**, a uuid | UI state, session; New and Open reset the dialogs (`state/persistent.clj:324`) | `:off-air/restart` | no / no: `:ui` is not a document root (`state/history.clj:68-71`) |
| `[:ui :dialogs <editor> :preview-target]` **NEW**, a target ref or nil (the whole cue) | UI state | `:off-air/set-target` | no / no |
| `[:ui :dialogs :effect-chain-editor :preview-on]` **NEW**, `[col row]` or nil | UI state | `:effect-chain/open-editor` (its default), `:off-air/set-cue` | no / no |
| `[:ui :dialogs :timeline-cue-editor :audition]` **NEW**, `{:on? true :run uuid-or-nil :start-beat b :paused? bool :seek {:id :beat}}` | UI state, for one editor session | `:timeline/set-audition`; the transport handlers while it is on; `:show-clock/off-air-ended`; dropped by `shows` `open-editor` | no / no |
| `[:ui :timeline-prefs :preview-open?]` **NEW**, bool | UI state, an editor preference kept across New and Open | `:timeline/toggle-preview` | no / no |
| `show-time/!runtime` `:off-air {run-id timing}` **NEW** | runtime atom (`show_time.clj:71-80`), written by the clock thread only | `show-time/step` | – |
| snapshot `:off-air {editor entry}` **NEW** | runtime, one tick (`show_time.clj:534-547`) | `show-clock/tick!`; its delays are forced by the panes on the FX thread | – |
| the pane's last drawing and still (`::drawn`, `::still`) **NEW** | the canvas node's properties, FX thread only | `off-air-pane/redraw!` | – |

No subscription reads the snapshot. The panes read their props through `subs/off-air-target`, `subs/cue-cell-active?`, `subs/connection-status`, `subs/timeline-audition` and `subs/preview-cue-choices`; everything that moves comes from the snapshot in the painter.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:grid/trigger-cell`, `:effects/toggle-cell` | yes (`grid.clj:238`, `effects.clj:191`) | P1: the cell's press (`grid_cell.clj`, `generic-grid-cell`), no longer its click | yes |
| `:grid/select-cell` then `:cue-chain/open-editor` | yes (`grid.clj:243`, `cue_chain.clj:58-77`) | P1: ⇧-click and a double-click on an empty cell (both events); the menu, as today, the open event only (`grid_cell.clj:331-340`) | yes |
| `:effect-chain/open-editor` | yes (`effects.clj:119-133`) | the same, for effect cells (`grid_cell.clj:496-498`); P5 sets `:preview-on` in it | yes |
| `:grid/move-cell`, `:effects/move-cell` | yes | the drop of a ⇧-drag only (`drag_drop_cell.clj:284-305`) | yes |
| `:grid/activate-cell` / `:grid/release-cell` | yes (`grid.clj:122-136`) | P2: the cue pane's ▶ / ■ | yes |
| `:off-air/restart`, `:off-air/set-target` | **NEW** (`ui.clj`) | P2: the pane's ↻ and ▾ | yes (a `random-uuid`, as `grid.clj:50` makes one) |
| `:off-air/set-cue` | **NEW** (`ui.clj`) | P5: Preview on ▾ | yes |
| `:timeline/toggle-preview` | **NEW** (`timeline.clj`) | P3: the toolbar's Preview toggle | yes |
| `:timeline/set-audition` | **NEW** (`timeline.clj`) | P4: the Audition toggle | yes |
| `:timeline/play`, `:pause`, `:toggle-play`, `:stop`, `:seek` | yes (`timeline.clj:691-695`) | the toolbar (`timeline_editor.clj:690-702`), Space (`timeline_cue_editor.clj:139-147`; `timeline_editor.clj:426-427`), the ruler (`:383`); P4 changes where they write | yes |
| `:show-clock/off-air-ended` | **NEW** (`timing.clj`) | P4: `show-time/pending-reports`, sent by `tick!` (`show_clock.clj:329`) | yes |

No effect key is added: nothing here does I/O.

**What each editor's ▶ and ■ dispatch.** Cue editor: ▶ `:grid/activate-cell`, ■ `:grid/release-cell`, for its own cell, whatever the toolbar's Trigger mode says, so a Retrigger cue can be stopped there too (LV-5). Timeline editor: ▶ `:timeline/toggle-play`, ■ `:timeline/stop`, ⏮ `:timeline/seek` to 0, as today; with Audition on, the same events play the audition instead. Effect-cell editor: no ▶; its footer box (`:effects/toggle-cell` with the box's value) is the switch for real.

## 7. Data examples and invariants

### 7.1 `pointer-gesture` (P1)

```clojure
(pointer-gesture {:kind :pressed :button :primary :click-count 1} true)              ;=> :press
(pointer-gesture {:kind :pressed :button :primary :click-count 3} true)              ;=> :press  ; drumming: every press acts
(pointer-gesture {:kind :pressed :button :primary :click-count 1 :shift? true} true) ;=> nil
(pointer-gesture {:kind :pressed :button :primary :click-count 1 :ctrl? true} true)  ;=> nil    ; macOS Ctrl-click opens the menu
(pointer-gesture {:kind :clicked :button :primary :click-count 1 :shift? true} true) ;=> :open
(pointer-gesture {:kind :clicked :button :primary :click-count 1 :alt? true} true)   ;=> nil    ; ⌥ stays free (§9 A8)
(pointer-gesture {:kind :clicked :button :primary :click-count 2} false)             ;=> :open   ; an empty cell
(pointer-gesture {:kind :clicked :button :primary :click-count 2} true)              ;=> nil
(pointer-gesture {:kind :pressed :button :secondary :click-count 1} true)            ;=> nil
```

It never reads the popup-trigger flag: the headless robot marks every event one (`testfx.clj:400-406`), and on macOS a Ctrl-click is refused by its Ctrl.

### 7.2 The gesture table after P1 (cue and effect cells)

| Gesture | Filled cue cell | Empty cue cell | Filled effect cell | Empty effect cell |
|---|---|---|---|---|
| plain press | `:grid/trigger-cell` at once: start or stop by mode | selects | `:effects/toggle-cell` at once | selects |
| release / plain click | nothing | nothing | nothing | nothing |
| double-click | two presses (Toggle: on, then off) | the second click opens the editor | two presses | opens |
| ⇧-click | selects, opens the editor; playback untouched | opens (Create Cue) | opens; the cell stays as it is (Master too) | opens |
| right-click, or Ctrl-click on macOS | the menu, never a press | the menu | the menu | the menu |
| ⇧-drag | moves the cue (today's drop) | – | moves the cell | – |
| plain drag | the press acted; no drag starts | – | the same | – |

Invariants: a plain press acts on MOUSE_PRESSED and waits for nothing; a gesture with ⇧, ⌥, Ctrl or ⌘ held never plays, stops or switches anything; ⇧-click and an empty cell's double-click change neither `[:playback]` nor any `:active?`; only ⇧ starts a drag; the vibe picker's cells behave as today.

### 7.3 `off-air-intents` (P2, P4, P5)

```clojure
;; app state
{:ui {:dialogs {:cue-chain-editor    {:open? true :col 1 :row 1}
                :effect-chain-editor {:open? true :col 0 :row 3 :preview-on [1 1] :preview-run #uuid "a…"}
                :timeline-cue-editor {:open? true :show-id #uuid "s…"
                                      :audition {:on? true :run #uuid "r…" :start-beat 64.0 :paused? false}}}}}
;; (show-time/off-air-intents state) =>
{:cue-chain-editor    {:key [1 1] :run [:cue-chain-editor [1 1] nil]}
 :effect-chain-editor {:key [1 1] :fx-cell [0 3] :run [:effect-chain-editor [1 1] #uuid "a…"]}
 :timeline-cue-editor {:key [:show #uuid "s…"] :timeline? true :start-beat 64.0 :paused? false
                       :run [:timeline-cue-editor [:show #uuid "s…"] #uuid "r…"]}}
```

The run id is the editor, its key and its restart id, so another cell, ↻ or a reopen each start a fresh run, as a press would. A closed editor has no intent; nor has an effect editor with no `:preview-on`, nor a timeline editor without a running audition.

### 7.4 What `:off-air` holds

| Case | Entry | Renders this tick |
|---|---|---|
| cue editor on B2, B2 not playing | `{:key [1 1] :source :off-air :beats 3.2 :preview <delay>}` | B2 once, off air, when the pane forces it |
| cue editor on B2, B2 playing | `{:key [1 1] :source :live :beats 3.2 :preview <delay of B2's live entry>}` | B2 once, for output only |
| effect editor on D1 (off), preview on B2 (playing) | `{:key [1 1] :fx-cell [0 3] :source :off-air …}` at B2's live run | B2 twice: the bend (D2) |
| effect editor on D1 (on), preview on B2 (playing) | `:source :live` | B2 once |
| timeline editor, show stopped | `{:key [:show s] :source :still :beats 64.0 :still-key [show 64.0 fx-chains inputs pulses routing bpm]}` | the moment, again only when the key changes |
| timeline editor, show playing (by hand, TC or a CDJ) | `:source :live` | once |
| Audition playing, the show also live | `:source :off-air` at the audition's run | twice: the bend (D2) |
| no editor open | no `:off-air` key | nothing more |

Invariants (each is a test in §8):
1. `(:cues snapshot)` holds the intents' renders only; nothing off air ever enters it.
2. No engine reads `:off-air`: for every projector, `projector-frame` of a snapshot equals that of the same snapshot without `:off-air`.
3. Nothing forces an off-air entry on the clock thread; a hidden window forces none.
4. With no editor open the snapshot has no `:off-air`, and the scorecard's `tick` metric stays within its band.
5. A cue that plays while its editor is open is rendered once in the tick.
6. Off-air state is session UI state: never saved, never undone, never unsaved.

### 7.5 The effect editor's default cue (P5)

| `[:grid :selected-cell]` | Playing grid cues | Cues with content | `:preview-on` |
|---|---|---|---|
| `[1 1]`, Spin star | any | any | `[1 1]` |
| `[5 3]`, empty | `[0 2]` | | `[0 2]`, the first playing one in reading order (row, then column) |
| nil | none | A1, B2 | `[0 0]`, the first in reading order |
| nil | none | none | nil: "Make a cue on the Grid to preview this on" |

### 7.6 Audition (P4): what the transport writes

| Event, show at cursor 64 | Audition off, Sync Off | Audition off, Sync TC | Audition on (either) |
|---|---|---|---|
| `:timeline/toggle-play`, stopped | `[:playback :active-cues [:show s]]` a new run from 64: live | dropped (`unless-chasing`) | `:audition` gets `:run` (new) and `:start-beat 64.0`; `[:playback]` unchanged |
| `:timeline/toggle-play`, playing | pauses the live run | dropped | `:paused? true` |
| `:timeline/seek` `:beat 32` | cursor 32; the live run seeks | dropped | cursor 32; with a run, `:seek {:id … :beat 32.0}` |
| `:timeline/stop` | the live run goes | dropped | `:run nil`: the pane shows the moment at the cursor |
| `:timeline/set-audition` `:on? false` | – | – | `:audition` goes; next tick its run goes |
| the run reaches the end (no loop) | `:show-clock/cue-ended` stops it | timecode drives it | `:show-clock/off-air-ended` sets `:run nil` |

How it answers "play a TC or CDJ show by hand and give it back": the audition plays under **no playback key**. Its run is the editor's, in `show-time/!runtime`'s `:off-air`, and its intent sits in `[:ui :dialogs :timeline-cue-editor :audition]`. The show's own key `[:show s]` stays its source's the whole time: the chase, `[:playback :chase-sources]` and `[:playback :chase-stopped]` see nothing, and `:timeline/chase` is neither read nor written. There is nothing to give back; Audition off, a closed editor, another show opened, New or Open simply drop the run.

Invariants: with Audition on, no transport event changes `[:playback]`; the live key keeps following its source; Audition never survives its editor.

## 8. Tests (named test vars and fixtures)

Unit tests run with `clj -M:<platform>:test <name>`; UI tests with `clj -M:test-ui:<platform>:test-ui-headless -n <ns>`, using `(use-fixtures :once fixtures/with-toolkit)` and `(use-fixtures :each fixtures/with-app)`. UI tests tick the show clock by hand (`show-clock/tick!`, as `timeline_editor_test.clj:390-410` does).

**P1**
- `laser-show.views.components.grid-cell-test/pointer-gesture-test` (**NEW** ns): §7.1's rows.
- `laser-show.views.components.drag-drop-cell-test/drag-needs-shift-test`: a DRAG_DETECTED without Shift starts no drag (`start-drag!` redefined to count); with Shift it does.
- `laser-show.ui-test.grid-test/press-acts-before-the-release-test`: `ui/press-node!` on a filled cue cell, then on an effect cell; each acts before `ui/release-node!`.
- `^:os-specific laser-show.ui-test.grid-test/shift-click-opens-without-playing-test`: `ui/modifier-click!` with `KeyCode/SHIFT` on a playing cue, a stopped cue and Master (D1): the editor opens; `[:playback]` and Master's `:active?` are unchanged; a cue cell is selected (`[:grid :selected-cell]`); Space still reaches the transport afterwards.
- `laser-show.ui-test.grid-test/double-click-opens-only-an-empty-cell-test`: `double-click-node!` on an empty cue cell and an empty effect cell opens; on a filled Toggle cue, it plays then stops it and opens nothing.
- `^:os-specific laser-show.ui-test.grid-test/only-shift-drags-a-cell-test`: `fire-drag-detected!` with and without `:shift?`.
- Updated: `hints-describe-the-clicks-test` (`grid_test.clj:266`, the new words); the drags in `disabled-effect-cell-keeps-menu-and-drag-in-sync-test` (`:512`), `cell-learn-and-trigger-badges-follow-the-target-test` (`:695`) and `native-cell-drag-clears-on-drop-and-escape-test` (`:926`, `:937`) hold Shift. `primary-click-resolves-current-cue-test` (`:201`) passes as it is: the robot's click still records one `:grid/trigger-cell`.

**P2**
- `laser-show.animation.show-time-test/off-air-intents-test`: §7.3.
- `laser-show.animation.show-time-test/off-air-run-starts-advances-and-goes-test`: a run starts at its intent, advances at the cue's tempo, restarts on a new `:preview-run` or another key and on a restart request, and goes when the editor closes; it never shows in `positions` or `active-runs`.
- `laser-show.services.show-clock-test/off-air-reuses-the-live-render-test`: the editor on a playing cue gives `:source :live`, and `generate-frames-by-zone` runs once per tick (counted as `renders-once-per-tick-test` counts, `:238-251`).
- `laser-show.services.show-clock-test/off-air-is-never-built-on-the-clock-thread-test`: beside `preview-is-built-after-the-engines-wake-test` (`:571-585`); forcing it gives the cue's points.
- `laser-show.services.show-clock-test/off-air-sends-no-light-test`: `with-engines 2`, the cue editor open on a stopped circle, 60 ticks, each tick's `:off-air` forced (it has points); every frame `dac/frames` returns has no lit point, and `(:cues s)` is `[]`. **This is the pin that off air never reaches a driver.**
- `laser-show.backend.multi-engine-test/engines-ignore-off-air-test`: a snapshot with cues and an `:off-air` entry gives, for every projector, the frame of the same snapshot without it (`#'me/projector-frame`). A new test in a safety-stage test file: tightening, free.
- `laser-show.services.show-clock-test/no-editor-no-off-air-test`, and the existing `laser-show.perf.scorecard-test/allocation-scorecard-test` (`tick` within its band; its fixture opens no editor).
- `laser-show.events.ui-handlers-test/off-air-restart-and-target-test`: new run ids, the target stored; neither marks the show unsaved.
- `laser-show.ui-test.off-air-test/cue-editor-pane-shows-the-cue-off-air-test` (**NEW** ns): open B2's editor, tick: the tag reads PREVIEW · NOT SENT and the canvas draws (`ui/node-pixels` lit inside it); ▶ plays it (`:active-cues`), the tag turns PLAYING · OUTPUT OFF (no streaming in test mode); ■ stops it; ↻ is disabled while it plays.
- `laser-show.ui-test.off-air-test/pane-shows-what-one-laser-draws-test`: with two lasers and a cue pinned Left, picking each laser in ▾ draws or says "… draws none of this cue".
- Existing, green: `laser-show.ui-test.dialogs-test/each-dialog-opens-with-its-expected-title-test`, `laser-show.services.show-clock-test/renders-once-per-tick-test`, `edited-cue-names-its-heaviest-item-test`.
- Frames (AGENTS.md): a contact sheet of Comet spiral and of C1 Left / Right before and after (`laser-show.test-support.contact-sheet/cue-sheet!`), named in the as-built note; they must match, since nothing on the output path changes.

**P3**
- `laser-show.services.show-clock-test/timeline-still-at-the-cursor-test`: a stopped show, cursor 16: a `:still` entry with the clip's frame at 16; a key that doesn't change renders once over 10 forced ticks (counted).
- `laser-show.ui-test.timeline-editor-test/preview-pane-follows-the-cursor-test`: the tag AT THE CURSOR · NOT SENT; moving the cursor to a second clip changes the drawing; ▶ turns it to the live entry.
- `laser-show.ui-test.timeline-editor-test/preview-toggle-hides-the-pane-test`.
- Existing, green: `timeline-play-button-starts-from-cursor`, `timeline-readout-follows-the-clock-test`, `timeline-headers-align-with-lanes`.

**P4**
- `laser-show.events.timeline-handlers-test/audition-writes-no-playback-test`: §7.6's rows, for a Sync Off show and a TC show: `(:playback before)` = `(:playback after)` while Audition is on.
- `laser-show.events.timeline-handlers-test/audition-ends-with-its-editor-test`: off; opening another show; `:ui/close-dialog` (no intent left).
- `laser-show.animation.show-time-test/ended-audition-reports-test`: an audition run at the show's end reports `:show-clock/off-air-ended` once per `report-interval-ms` while its intent names it.
- `laser-show.events.timing-handlers-test/off-air-ended-clears-only-its-run-test`.
- `laser-show.ui-test.timeline-editor-test/audition-plays-a-timecode-show-here-test`: set up as `timeline-follows-midi-timecode` (`:426-459`); the follow hint shows; Audition on: ▶ is enabled and plays (the readout moves) while `[:playback :active-cues [:show s]]` stays nil; with timecode running, the live key plays at its TC position and the audition elsewhere; Audition off: ▶ disabled again.
- `laser-show.services.show-clock-test/audition-of-a-live-show-renders-twice-test`: documents D2's bend.
- Existing, green: `timeline-follows-midi-timecode` ("the timecode drives the transport" while Audition is off); `laser-show.ui-test.shows-tab-test` with the refusal's new words.

**P5**
- `laser-show.events.effects-handlers-test/open-editor-picks-a-preview-cue-test`: §7.5.
- `laser-show.services.show-clock-test/effect-preview-takes-the-cell-as-on-test`: Master off with fader 1 at 0.5: the preview's points are at half the brightness of the cue alone; the cell's `:active?` stays false and the engines' frames are unchanged.
- `laser-show.ui-test.off-air-test/effect-editor-previews-on-a-cue-test`: D1's editor previews on B2; picking A1 redraws; the On box stays unticked.

**P6**
- `laser-show.views.components.modulator-readout-test/wave-and-value-test` (**NEW**): a sine −20…20 every 2 beats peaks at 20 at beat 0.5; a seconds unit reads `:time-ms`; per-point types give no dot.
- `laser-show.ui-test.modulator-editor-test/readout-follows-the-pane-test`: ∿ on Rotation, ticks move the readout's value and write nothing to app state (a watch as `show_clock_test.clj:593-607`'s).

**Probes, before P2 merges and again in P4.** *P-1:* on the dev machine (named in the note, nothing else running), three fake-DAC engines streaming, the cue editor open on Comet spiral (128 points, Trace Fade and Rotation) and on a heavy cue (4 presets × 500 points, 6 effects): time each force-and-draw of the pane on the FX thread (`System/nanoTime` around it in `redraw!`, 600 samples) and the clock thread's p95 render time from the frame stats with the editor open and closed. Gate: p95 ≤ 2 ms per force, else the pane takes `:every-ms 33` (30 Hz). *P-2:* the same with an audition of a show that also plays live. *Unverified* until then.

## 9. Out of scope, and alternatives considered

**Alternatives.**
- **A1. A double-click that only opens** (overview Q9 as asked): every single click waits out the OS double-click time before it acts. Rejected: 300–500 ms on each live press, the opposite of LV-8 and of Perform's pads.
- **A2. Two targets in a cell** (Resolume's name strip): the strip selects, opens and drags; the rest fires. No modifier for Rae, but a quarter of every cell stops firing for Jo, and the cells need a new layout.
- **A3. A Play | Edit switch on the grid.** A mode that hides in plain sight: a cell that doesn't fire mid-set is a missed cue.
- **A4. By hand on the lasers for a following show** (D4; review 03's switch). State: `[:playback :by-hand]`, one playback key `[:show s]` or nil, session only (New and Open reset `:playback`). Written by **NEW** `:timeline/set-by-hand`, refused while the key's intent is `:chasing?` (its source drives it now). Given back when it is unticked, the editor closes, another show opens, or the source enters the show (a **NEW** report from the clock, so the source always wins); giving back stops the by-hand run, and the chase takes the key at its next tick. A **NEW** `playback/follows?` [state k] would replace `(chases? (cue-at state k))` in `show_time.clj:159`, `:320`, `:493`, `timeline/shows.clj:101-115` (`playable-shows`), `timeline/playback.clj:92-94` (`source-version`), `events/handlers/timing.clj:192`, `timeline.clj:384` and `shows.clj:68`, `:185`, `:210`, `:228`, `:697`, each with the B7 episode tests run again. Deferred: P4 covers auditioning without it, and a show left by hand at a gig would not follow its track (TS-1's kind of failure).
- **A5. Render off air on the clock thread, after `publish!`.** The engines wouldn't wait, but the real-time thread pays for a pane nobody may be looking at; the FX thread already forces `:preview` this way, and skips ticks when it is busy.
- **A6. Panes that only mirror live renders** (D2 answered no): no bend, no private look.
- **A7. The global beat clock instead of an off-air run:** no new runtime state, but once-mode modulators and envelopes would show their end, not what a press draws.
- **A8. ⌥ (Alt) for edit and move** (review 04's sketch). Three unchecked risks against ⇧, which has none known: the app's menu bar is JavaFX's own (`title_bar.clj:329-330`), whose skin takes the keys when Alt is pressed and released; macOS reads Option during a drag as "copy", and the cells offer only MOVE (`drag_drop_cell.clj:250`, `:280`); XFCE, among other Linux desktops, moves the window on Alt-drag by default. ⌥-drag stays free for the cue library's copy (02 §5 F1), the platform's own meaning for it.

**Replace or refactor (rule 12): refactor in place.** `generic-grid-cell` gets a press path beside its click path (the vibe picker keeps the click path); `show-time/step` gets a second run map; `tick!` gets an entry builder; the timeline transport gets a second target. Nothing is replaced. The two **NEW** view namespaces are new components, not rewrites.

**Out of scope, for later:** TAP on press and where Stop and Retrigger put beat 1 (the rest of LV-8); the keyframe playhead and the rotation dial's needle (BL-4's other halves); keyframes switching modulators off (BL-5, an overview §6 bug); hatching audience lasers in the pane (design B; after safe-by-default); a blind edit of a playing cue (design B3); double-click on Shows rows (TS-3); the cue library (BL-1, BL-6).

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| Cells | `audition/p1` | `grid_cell.clj`, `drag_drop_cell.clj`, `shortcuts.clj`, `tabs/grid.clj`, `tabs/effects.clj`, `testfx.clj`'s two helpers | `grid-cell-test`, `drag-drop-cell-test`, `-n laser-show.ui-test.grid-test` | – |
| Off air | `audition/p2` | `show_time.clj`, `show_clock.clj`, `off_air_pane.clj`, `cue_chain_editor.clj`, `ui.clj`'s off-air events, the snapshot's `:off-air` shape | `show-time-test`, `show-clock-test`, `multi-engine-test`, `-n laser-show.ui-test.off-air-test` | – (parallel with P1) |
| Timeline | `audition/p3`, then `p4` | `timeline_editor.clj`, `timeline_cue_editor.clj`, `events/handlers/timeline.clj`, `shows.clj`'s `open-editor` and refusal, `css/canvas.clj` | `timeline-handlers-test`, `-n laser-show.ui-test.timeline-editor-test` | P2 |
| Effect cell | `audition/p5` | `effect_chain_editor.clj`, `effects.clj`'s `open-editor` | `effects-handlers-test`, `off-air-test` | P2 |
| Readout | `audition/p6` | `modulator_readout.clj`, `modulator_param_control.clj` | `modulator-readout-test`, `-n laser-show.ui-test.modulator-editor-test` | P2 |

P3, P5 and P6 all add a case to `show-clock/off-air-entries` and `show-time/off-air-intents`: P2's lane owns those two functions and reviews each case. P1 and P2 can run at once; the rest wait for P2. P2 and P4 run probe P-1/P-2 alone on the machine (AGENTS.md, Parallel Agents); the integrator runs the full unit and UI suites once on the merged tree.
