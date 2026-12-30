# Escape is BLACKOUT, in every window

**Status:** Built on `timeline-walk-fixes/keys`, not merged (2026-12-29)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none (changes decision D3 of `plans/2026-12-15-estop-and-blackout@a6764777`, done)   **Related findings:** 2026-12-28-timeline-user-walks #5

**The owner decided (2026-12-29):** E1, E2, E3 and E5 are A. **E4 is B: keep today's behaviour,** timecode or a CDJ may end a BLACKOUT once nothing is held.

Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or a file at the root. Written from reading; [§10](#10-as-built) says what running it showed.

## Start here

**The owner (2026-12-29):** "Escape turns on BLACKOUT, not E-STOP." On 2026-12-15 Escape was given to E-STOP; this changes that. The red button, Transport → E-STOP and the wake-from-sleep E-STOP stay as they are, except that the menu item loses its key.

Three phases, each lands alone:
- **P1. Play works after BLACKOUT.** Today, in the editor and the Shows player, it doesn't (§1.3). Escape would send people straight into that, so it goes first.
- **P2. Escape is BLACKOUT**, in the main window and every editor window.
- **P3. E-STOP and BLACKOUT buttons in the timeline editor.**

**Next is** the integrator: three `reviewer` agents on the diff (§8), the merge and the gate, then walk L1. All three phases are built (§10). The rows each phase must meet are in [01-contract.md](01-contract.md).

### Questions for the owner

**E1. Does "Escape turns on BLACKOUT" mean every window?** You ruled on a finding about the timeline editor, and I planned it for all of them. Blocks P2.
- ★ A. Every window: the main one, the timeline editor, and the cue, effects, Steps, Reroute and Controls windows, where Escape does nothing today. One key, one meaning. A window with a Cancel button keeps Escape as Cancel.
- B. The timeline editor only. The main window's Escape stays E-STOP. The same key then does two different things, depending on which window is in front.

**E2. Should E-STOP get another key?** With Escape gone, E-STOP is mouse or touch only. Escape is just as dark, just as fast, but doesn't lock the dark in (§1.2). Blocks nothing: B is one more line in P2.
- ★ A. No key. Escape for dark now, then the red button if it must stay dark. P3 puts that button in the editor too.
- B. Shift+Esc is E-STOP. You keep a keyboard way to lock the dark in, and have two stop keys to remember.

**E3. In the timeline editor, does the first Escape still only deselect?** With a clip or a stretch of time selected, Escape clears that and the lasers stay on; the second one goes dark. While you edit, something is nearly always selected, so in a panic that is two presses. Blocks P2.
- ★ A. Yes, as today and as in Ableton. Escape is how people deselect, and darkening the room for that would be worse.
- B. Escape always goes dark, and deselects too. One press in a panic, but every habitual Escape during a show is a blackout.

**E4. After BLACKOUT, may timecode or a CDJ bring the light back by itself?** Today it can: if the show that was playing ends and the DJ loads the next track, its show lights the room, and BLACKOUT is over. E-STOP doesn't allow that. Blocks that part of P1.
- ★ A. No. The new show waits, and comes in with the next thing you start (a cue, a vibe key, Space). The README already says nothing brings the light back by itself. Cost: after a BLACKOUT in a CDJ-driven set, you must press something.
- B. Yes, as today. Hands-free, but an Escape hit in a panic may last only until the next track.

**E5. Where do E-STOP and BLACKOUT go in the timeline editor?** Blocks P3.
- ★ A. Two buttons in its top bar, always there. The bar is already full at the size it opens at, so the zoom slider, and probably the Bars/Time switch, move into its » menu until you widen the window.
- B. A strip under the bar that appears only while it's dark, with the E-STOP button in it. Costs no room, but to *press* E-STOP you go to the main window.

Reply "all ★", or name the ids you'd change.

## 1. Current behaviour

**The report holds**, with one correction: it names one cause, `events/handlers/timeline.clj:132`. That is only the path with the focus off the canvas; on the canvas it is `canvas_input.clj:458`. It also misses §1.3, which the new ruling would have exposed.

### 1.1 Every place Escape means E-STOP

| Place | Where | What happens |
|---|---|---|
| Main window | `views/components/title_bar.clj:159-164` | Transport → E-STOP has the key and sends `:vibe/estop-on`. Greyed out while E-STOP is on |
| Main window, in a text field | the same item | the BPM field lets Escape through, so it is E-STOP there too (`test/laser_show/ui_test/toolbar_test.clj:336`) |
| Timeline canvas | `views/components/visual_editors/timeline/canvas_input.clj:452-458` | cancels a drag, else clears a selection, else E-STOP |
| Timeline editor, focus elsewhere | `views/dialogs/timeline_cue_editor.clj:126` → `events/handlers/timeline.clj:132-145` | `:timeline/escape-or-estop`: clears a selection, else dispatches E-STOP |
| Words | `views/toolbar.clj:56`, `:254`; `views/components/keyboard_settings.clj:59` | E-STOP's and Stop streaming's tooltips; "Escape is reserved for E-STOP." |
| README | lines 58, 74, 179, 270 | E-STOP (Esc) |
| QUICKSTART | line 63 | already says Esc is BLACKOUT, but also that BLACKOUT needs a 1 s hold, which is wrong since 2026-12-15 |
| Tests | §8 | |

Places that look related and aren't:
- **Learning a control:** `input/keyboard.clj:48` makes Escape cancel the learn and go no further. No binding can take Escape. Unchanged.
- **The latch:** `events/latching.clj` knows events, not keys. It already takes `:vibe/press :blackout` (`:28`). Unchanged.
- **Notices:** `common/notice.clj:20` (`estop-hint`), the status band and Perform's banner never name the key. Unchanged.
- **Wake from sleep:** `services/show_clock.clj:342` sends `:vibe/estop-on` itself. Unchanged.

Where Escape does nothing at all today: the cue chain, effects chain, Steps, Reroute and Controls windows. They have no menu bar and no key handler for it (`views/dialogs/common.clj:155-174`).

**One fault found on the way.** In the timeline editor with the focus off the canvas, Escape's E-STOP misses the instant latch. `latching/engages` (`:21-33`) doesn't know `:timeline/escape-or-estop`, and the E-STOP that its handler sends on goes through `effect-dispatch` (`events/core.clj:124`), which is inside the latch. So the lasers go dark only when the event thread gets to it. P2 removes that path.

### 1.2 BLACKOUT against E-STOP

Both engage the same latch on the key press, before anything is queued, and both turn off test patterns and Identify. **The dark is equally fast and equally complete.** They differ in what comes after.

| | E-STOP (Escape today) | BLACKOUT (Escape after P2) |
|---|---|---|
| Cues, shows, the vibe's bed and effects | let go for good (`vibes/engine.clj:378-385`) | held (`:387-398`) |
| HIT, ACCENT, FLASH | stop | stop |
| Starting a cue, a show or a vibe key | a cue or show waits in the dark; vibe keys do nothing | **lights at once, and brings back everything held** |
| Space in the main window | refused, with a notice | **brings everything back**, shows from their first beat |
| A DAW's Start (when MIDI Clock transport is on) | refused (`events/handlers/timing.clj:133`) | lights |
| Timecode or a CDJ moves to another show | waits | waits while something is held; **lights once nothing is** (E4) |
| Test pattern, Identify | refused while on | can be turned on again |
| New, Open | stays on | stays on |
| While recording | ends the take | the take goes on; a track that records BLACKOUT gets the dark drawn in |
| To leave it | hold the red button 1 s; nothing returns | start anything |

**What that means for someone who hits Escape in a panic.** The room goes dark just as fast. But the dark is no longer locked: a hand that lands on Space, a pad or a controller key lights it again, with everything that was playing. Escape again is dark again. If it must stay dark, the red button is the way, and it works after Escape: it lets the held cues go. In exchange, a stray Escape costs one press to undo instead of a trip to the red button and a show with nothing left in it.

### 1.3 Play after BLACKOUT doesn't light the show

BLACKOUT leaves the show's entry in `[:playback :active-cues]` and stops the transport. The editor looks only at the entry, so it takes the show for playing:

- **Space** → `handle-play-from-cursor` (`events/handlers/timeline.clj:521`) → "running", so it *stops* the show. Still dark. A second Space plays it.
- **▶** shows as ⏸ (`subs/timeline.clj:36-46`). It pauses, then unpauses (`handle-toggle-play` `:528`, `handle-play` `:498`), and neither starts the transport. It stays dark however often you press it.
- **The Shows player's ▶** has the same fault (`events/handlers/shows.clj:504`), and shows ⏸ beside its HELD chip (`views/components/now_playing.clj:136`).

E-STOP hid this, because it lets the entry go. The same happens today after Space in the main window. The table's ▶ is fine.

## 2. Root cause

- **The finding:** the editor has no sign of E-STOP, and its Escape reaches the one control that needs a different window to undo.
- **§1.3:** "has an entry and isn't paused" is read as "is playing". It is only true while the transport runs.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `{:event/type :vibe/press :role :blackout}` | Escape's event, everywhere. It is Perform's own press: latched, allowed under the show lock, already in the contract's R7 and R20 to R23. No new event |
| `cue-timing/activate-cue` with `ex/start-opts` (`animation/cue_timing.clj:354`, `state/extractors.clj:51`) | the start P1 sends a held show through. It already brings held cues back after BLACKOUT, starts alone after Stop, and waits under E-STOP |
| `:timeline/clear-selection`, `:timeline/clear-automation-selection` | what Escape sends when something is selected |
| `common/dialog-stage`'s scene handler (`views/dialogs/common.clj:119`) | the one place the editor windows get Escape |
| `estop-button`, `blackout-button` (`views/toolbar.clj:37`, `:76`) | the editor's buttons |
| `test/laser_show/events/dark_contract_test.clj` | the pin: R6 to R23 stay green through every phase, R4 changes in P2 |

## 4. Changes per namespace

**P1. Play works after BLACKOUT**
- `events.handlers.timeline` (`:498`, `:521`, `:528`): a show counts as running only while the transport runs too. A held show is started (`activate-cue`, a new run from the cursor), not stopped, paused or unpaused.
- `events.handlers.shows/handle-toggle-play` (`:496`): the same; held → `handle-play`.
- `subs.timeline/timeline-transport` (`:36`): **NEW** value `:held` (an entry, transport stopped). The bar draws ▶ for it and leaves ■ enabled, so ■ still drops the show.
- `views.components.now-playing` (`:136`): ▶ while held.
- `animation.show-time/free-to-start?` (`:291`): unchanged (E4 is B).

**P2. Escape is BLACKOUT**
- `views.components.title-bar/transport-menu-items` (`:150`): Play/Stop, E-STOP (no key), **NEW** `#transport-blackout-item` "BLACKOUT" with `[:escape]`, Retrigger. BLACKOUT is never greyed: every press does it again.
- `views.components.visual-editors.timeline.canvas-input`: **NEW** `escape-event [show-id selections]`: the clear event for what is selected, else BLACKOUT's press. `on-key` (`:452`) uses it after the drag check.
- `views.dialogs.timeline-cue-editor/handle-transport-key` (`:126`): dispatches `escape-event` of the editor's view, read from state at the key press. BLACKOUT is then dispatched from the view, so it is latched (§1.1). `:timeline/escape-or-estop` and its handler are deleted.
- `views.dialogs.common/dialog-stage`: a non-modal window's unused plain Escape is BLACKOUT's press, after `on-key-extra`. **NEW** prop `:own-escape?` leaves the key alone. The timeline editor passes it, because it handles Escape itself, and so do the six windows with a Cancel button: `zone_group_editor`, `add_projector_manual`, `rekordbox_import`, `ilda_export`, `quantize_settings`, `export`. Without it the scene's handler would probably take the key before the button does (*unverified*; their tests check it). Forgetting the prop on a new window breaks Cancel, not the dark.
- Escapes that must stop leaking or stop swallowing, or BLACKOUT misfires:
  - `views/components/inline_edit.clj:47` and `views/components/list.clj:226`: Escape cancels a rename but isn't consumed, so it would also black out. (In the main window it reaches E-STOP that way today.) Consume it.
  - `views/components/list.clj:574`: a focused list takes every Escape, even with nothing selected, so the cue and effects windows would rarely go dark. Take it only when something is selected.
- `views/dialogs/timeline_cue_editor.clj:119`: a text or number box in the timeline editor keeps today's rule (Escape does nothing there). `2026-12-29-editor-keyboard-focus` decides how it leaves the box; the next Escape is this plan's.
- Words, §7. `docs/VISUAL_EDITORS.md:257` gets "else BLACKOUT".

**P3. The buttons in the timeline editor**
- `views.components.dark-controls` (**NEW**): `estop-button`, `blackout-button` and their row, moved out of `views/toolbar.clj` so a component can use them. One param, `:id-prefix`: `""` in the main window, `"timeline-"` in the editor, so ids stay unique with both windows open.
- `views.components.visual-editors.timeline.toolbar/toolbar-units` (`:263`): **NEW** unit `:dark` after `:transport`, with no `:tuck`, so it never goes into ».
- The bar is contested: `2026-12-29-loop-that-fits` adds a range field and `2026-12-29-editor-preview` a panel button. Whichever lands last measures what tucks at 1280. These two buttons keep their place; the others may tuck.
- While E-STOP is on, its button reads "E-STOP ON · hold 1 s" and is wider; the bar tucks one more thing for that long.

## 5. State placement

No new keys. `[:vibe-runtime :blackout?]` gets its writes from `engine/blackout` and `timing/wrap-dark`, as now. No undo, no saved file.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:vibe/press {:role :blackout}` | yes (`events/handlers/vibes.clj`) | **new places:** the menu item, `escape-event`, `dialog-stage` | yes |
| `:vibe/estop-on` | yes | the menu item (no key), `show_clock.clj:342` | yes |
| `:vibe/pointer` | yes | also the editor's two buttons (P3) | yes |
| `:timeline/escape-or-estop` | deleted in P2 | | |

No new effect.

## 7. Words

| Where | After |
|---|---|
| `#blackout-btn` tooltip | "BLACKOUT · Esc. Every laser dark now, …" (the rest as now) |
| `#estop-btn` tooltip | "E-STOP. Every laser dark now, …" (the rest as now) |
| `#stream-btn` tooltip | "… BLACKOUT (Esc) goes dark at once and keeps the streams open." |
| `#keyboard-reserved` | "Escape is reserved for BLACKOUT." |
| README 58, 74, 179, 269, 270 | Esc moves from E-STOP to BLACKOUT. 179: it blacks out, and only cancels in a learn, a rename, a selection or a window with Cancel. 269: say the exception, that a show timecode or a CDJ starts can light the room once nothing is held. 270: "The menu only turns it on" |
| QUICKSTART 63 | "**BLACKOUT**: dark at once; the next thing you start brings the show back. Esc and the toolbar's BLACKOUT do the same from any tab." |

**Invariants**
1. Escape never clears E-STOP, and never brings light back.
2. Every BLACKOUT from Escape engages the latch on the key press.
3. An Escape that cancels something (a learn, a drag, a rename, a selection, a Cancel button) does only that.
4. After BLACKOUT, one press of Play lights the show, wherever Play is.

## 8. Tests

Existing tests that get a row or change:

| Phase | Test | Change |
|---|---|---|
| P1 | `events.dark-contract-test/r20-start-after-blackout-test` | rows from a world with a show held: the editor's Space, Shift+Space and ▶, and the player's ▶. Each lights in one press |
| P1 | `events.dark-contract-test/r03-start-after-stop-test` | the editor's Space on a held show: that show alone |
| P1 | `subs.timeline-test/timeline-transport-reads-the-show-key-test` | `:held` |
| P1 | `events.shows-handlers-test/toggle-play-test` | "playing" and "paused" keep the same run; its state must have the transport on |
| P1 | `animation.show-time-test/chase-reports-respect-explicit-stop-test` | E4 is B: a row that pins today's rule. BLACKOUT, the show's removal, timecode again: it lights, and BLACKOUT is over |
| P2 | `events.dark-contract-test/r04-escape-test` | Escape's item is BLACKOUT; E-STOP's item is as before, without a key; Escape during E-STOP leaves it on |
| P2 | `…timeline.canvas-input-test/on-key-table-test` | "Escape with nothing selected" row. It covers `escape-event`, so `timeline-handlers-test/escape-or-estop-cascades-test` is deleted |
| P2 | `ui-test.dark-controls-test/escape-turns-estop-on-test` | becomes `escape-turns-blackout-on-test`; the cue is held, not let go |
| P2 | `ui-test.dark-controls-test/escape-during-a-learn-only-cancels-it-test`; `ui-test.keyboard-trigger-test/escape-always-stops-test`, `escape-cancels-learn-test`; `ui-test.toolbar-test/escape-in-the-bpm-field-turns-estop-on-test`; `ui-test.menu-bar-test/transport-menu-has-one-play-stop-item-test`, `fullscreen-follows-the-main-window-test` | BLACKOUT for E-STOP; the menu has four items |
| P2 | `ui-test.settings-test` (`:70`), `views.toolbar-test/stream-button-says-what-it-stops-test` | words |
| P2 | `ui-test.cue-chain-list-test/delete-after-focus-moves-to-a-toolbar-button-test` | a second Escape, nothing selected: BLACKOUT |
| P2 | `ui-test.dialogs-test/escape-keeps-a-chains-old-name-test`; `ui-test.setup-dialogs-test/zone-group-editor-esc-cancels-test` | and no BLACKOUT |
| P3 | `views…timeline-editor-test/toolbar-buttons-send-their-events-test` | the two buttons send their pointer events |
| P3 | `ui-test.timeline-toolbar-test/timeline-toolbar-tucks-what-doesnt-fit-test`, `timeline-toolbar-fits-the-default-editor-test`, `a-little-too-narrow-only-zoom-is-in-the-menu-test` | the dark unit always shows; what tucks at 1280 is measured, then written down |

**NEW**, one: `ui-test.dark-controls-test/escape-blacks-out-in-every-window-test` (TestFX, P2). It opens each of the six editor windows with the focus off any list or canvas, presses Escape, and waits for BLACKOUT and an engaged `dark-latch`. In the cue window it also closes an open Trigger list with Escape and checks that nothing went dark. It fails if `dialog-stage` stops handling the key, or the timeline editor's Escape goes back through a handler.

**Before P1 and P2 land:** no safety-stage file changes, so no model check is due. This is still the panic key, so three `reviewer` agents read the diff: light that returns unasked, Escapes that don't go dark, and races around the latch.

**Walk again:** L1 (`.agents/skills/ui-walk/jobs/timeline/L1.md`) after P3, with the replay's Escape check. L1's first try pressed Escape at inputs 10 and 20 and only found out at input 33 of 38. Inputs spent finding and clearing E-STOP should drop to 0, and Play should light the show with one press. The rest of L1 belongs to `2026-12-29-time-commands-menu` and `2026-12-29-master-in-sight`.

## 9. Out of scope / alternatives considered

- **Out:** leaving a number box (`2026-12-29-editor-keyboard-focus`); why else the picture is black (`2026-12-29-master-in-sight`); the player's loop and ⏮ (`2026-12-29-loop-that-fits`, which also edits `events/handlers/shows.clj`); Escape in modal questions, which stays Cancel, so no key goes dark while one is open, as today; resuming a show where BLACKOUT cut it, instead of its start or the cursor; Escape deselecting a *track*, which walker L1 also tried.
- **A DAW's Start still ends BLACKOUT.** Someone pressed Play for it, and it needs its own switch in Settings.
- **Teach `latching/engages` about the timeline's Escape event:** it would have to repeat the handler's "is anything selected" and could disagree with it. Deciding once, at the key press, is less code.
- **P2 without P1:** the walker's complaint would come back worse. After Escape, Play in the editor would need two presses, or never work.
- **In a take, Space in the editor after a BLACKOUT ends the take**, as Space in the editor does today. Space in the main window carries it on.

Refactor in place; P3 moves two functions.

## 10. As built

On `timeline-walk-fixes/keys`, 2026-12-29, Linux headless. No safety-stage file changed.

| Phase | Commit | Red first |
|---|---|---|
| P1 | `9f48687c6` | `r03`, `r20`, `timeline-transport-reads-the-show-key-test`, `held-chip-while-stopped-test`: 52 failures. The fault was as §1.3 says |
| P2 | "Escape is BLACKOUT, in every window" | `r04`, `on-key-table-test`, `stream-button-says-what-it-stops-test` (37 unit failures); 9 UI tests |
| P3 | "E-STOP and BLACKOUT in the timeline editor's top bar" | `toolbar-buttons-send-their-events-test` |

**Tests, all green at the end:** the unit namespaces in §8 with the transport, recording and show-clock ones (427 tests, after P1); 19 UI namespaces after P2 (300 tests), 7 after P3 (146). kondo and the reflection check are clean. Not run: the full suites, sweeps, macOS and Windows.

**What differed**
- `escape-event` takes the view with its `:rows`, not only the selections, so both of the editor's Escapes ask the same question. An automation selection in a lane that isn't shown no longer eats an Escape off the canvas: it goes dark.
- P1's rows also cover a show that was paused before the BLACKOUT, and Play on a show already held under E-STOP. A learned pad on a held show (`:timeline/play :from 0.0`) starts it too, through the same `handle-play`.
- The bar at 1280 px: zoom and Bars/Time tuck, and the tempo as well while E-STOP is on. Nothing tucks from 1400 px (1480 with E-STOP on), so the "nothing tucks" tests measure at 1600.
- A rename's Escape and an open list's Escape didn't leak in the tests once consumed.
- `README.md` also says the two buttons are in the editor's bar.

**Left**
- Walk L1.
- `docs/images/timeline-editor.png` shows the bar without the two buttons.

### Fixes from the wave 1 reviews

`brief-fixes1.md`, lane A, on top of the merged branch. Contract rows X12 to X15 and Y9 are new.

| Finding | What it does now |
|---|---|
| dark-escape 1, 2; dark-races 1 | `views.popups` watches the open windows: a tooltip hides and lets Escape through, a palette keeps it. The palette gets a key handler, not `consumeAutoHidingEvents`, which would also have swallowed the click that closes it, on E-STOP say |
| dark-escape 3 | the three menu buttons don't take the focus |
| dark-escape 4 | a picked point counts as a selection; one that has gone, or a pose lane with none picked, doesn't |
| dark-races 2, dark-escape 7, dark-light 1 | `keyboard/decide` has `:hold`: Escape, and a window key the focused editor claims, pass once and are taken until the release |
| dark-races 3, dark-light 3 | outside a drag the canvas leaves Escape to the window, so one place decides, from the state; it remembers the view of the last Escape |
| dark-races 4 | the editor's window sends `:trigger/window-focus` too |
| dark-light 2 | Space, Shift+Space and ▶ send `:transport/play` for a chased show while BLACKOUT is on; ▶ is enabled then |
| structure 1 | `shows/live-timing`, used by the editor, the player and `marker-edit`. `timeline-transport` still reads through its context |
| dark-escape 5 | kept, and written down (README, X12) |
| structure 7, dark-races 5 | the docstring; the home is looked up from the scene |

**Tests, all green:** 19 UI namespaces (305 tests), 11 unit ones (245) but for `short-docstrings`, which is lane B's `number-spinner`. Each fix was red first, except the rig report's button (an assertion added with the fix), the two-Escapes wiring row and the replaced layout's.

**Known limits:** a hold is counted per window. If the first Escape closes a list, a palette or a window, its repeats reach the window below as a new press, and that is BLACKOUT.

**After wave 1's review (lane B), `3eb321caa`.** Three tests of `ui-test.timeline-editor-test` were red on CI's Linux only (run 52686333841). Its pictures show why: at 1400 px the two new buttons and CI's wider fonts fill the bar, and zoom is in the » menu. `roomy-editor-width` is 1600 px, where the toolbar tests already hold that nothing tucks, and passed in that run. The other tests at 1400 px or the default size click nothing that tucks first. Green here; CI's Linux has yet to run it.

### After the second review (`review-w1-fixes.md`), lane A

The last round's tests focused a window's root or a canvas, so they passed with Escape dead on every combo. The panic key is now a table over real controls: `ui-test.dark-controls-test/escape-blacks-out-from-every-focus-owner-test`. For each focus owner: one real key down gives BLACKOUT and an engaged latch, a second down with no up between gives nothing more, then the key comes up.

| Finding | What it does now |
|---|---|
| 1, a dead Escape on a closed combo or colour picker | a held press counts as a repeat only once its own dispatch is over. The scene's event dispatcher is wrapped, so that moment is exact; `Platform/runLater` could come after a repeat already queued |
| 1, for Space | only the timeline canvas lets a window key through, and a canvas sends no copy. Ran on the canvas, a closed combo, a button and a check box: one press plays, held down it stays, the next press stops |
| 2, the palette | the reviewer's fix: every popup but a menu or a tooltip lets the click that closes it go on, and keeps an Escape |
| 3, 4 | the view is remembered only when Escape sent a clear. `ui-test.timeline-editor-test/timeline-escape-cancels-drag` has the undo case, and a picked point's Escape through the window |

**Each rule switched off once,** in the table test unless it says otherwise:

| Off | Red |
|---|---|
| a press's own dispatch (as last committed) | 16 rows, all "one press": `#preview-layout-selector`, `#midi-clock-input`, `#set-color-picker`, `#keyframe-param`, `#timeline-tc-fps`; the added combo, typing combo and colour picker in all three windows; the two menu bar rows |
| the hold | 70 rows: "held down, nothing more" for every focus owner |
| a palette keeps Escape | 6: a palette open, its picker or the window focused, in all three windows |
| the click goes on (`consumeAutoHidingEvents` left true) | 2: a click on E-STOP with a palette open, main window and timeline editor |
| the menu bar rule | 2: the menu shut by a click, F10 |
| telling an open menu apart | 1: the menu bar's open menu keeps the key |
| remembering only a clear; passing the show | `timeline-escape-cancels-drag` |

**Found by running what had only been read** (probes, not kept). A sweep focused every kind of focusable control in the eight tabs and the six editor windows, a list and its rows left out, and pressed Escape:
- **"New vibe" ate every Escape**, as + Add Effect had: a split menu button. It doesn't take the focus now.
- **A menu opened and shut by a click left the menu bar chosen,** with nothing to show for it, and it took the next Escape. So did F10 and a tap on Alt. That Escape now goes on to the focused control, so it cancels what there is to cancel, else it is BLACKOUT (X16; the integrator, after the third review). For F10 and Alt this means Escape no longer just leaves the menu bar.
- Fine as it was: the show lock on, keyboard triggers off, a recording session, a mouse button down on a cell, a context menu closed first, a combo just picked from, the focus lost and back with the key held. With the event thread blocked, from the main window, the canvas and a combo, the latch engages at the press and BLACKOUT follows.

**Not in the table:** a `ListView`, which keeps Escape itself; the app has none, and its own lists are rows. Bare text boxes in the timeline editor: every box there leaves on the first Escape, and `#timeline-length` is the row.

**Tests, all green:** 21 UI namespaces (304 tests), 6 unit ones (83). kondo and the reflection check are clean. Linux headless only: menu mode and a popup's keys are JavaFX's own code, but macOS and Windows haven't run it.

**Seen on the way, not touched**
- **Grid Warp in the timeline breaks the window's drawing** (*ran*, by event): with it on a track that is selected, its card throws in `param-slider` (`parameter_controls.clj:115`, a map where a number belongs) at every render, and the window stops updating. The timeline's browser offers the calibration effects.
- Space with the main window's preview layout combo focused neither opens it nor plays (*ran*).
