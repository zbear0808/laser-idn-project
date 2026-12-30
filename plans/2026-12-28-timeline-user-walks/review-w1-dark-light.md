# Review, wave 1: light that comes back or stays (escape-blackout, editor-keyboard-focus)

Reviewed at b3c956c0d against d6a9b1f42. *Ran*: `laser-show.events.dark-contract-test` (24 tests, 523 assertions, green) and, in the same JVM, a probe that sends event sequences through the real handler pipeline (`/tmp/w1light/probe.clj`). No scene, key repeat or live show clock was run. The rest is *Read*. Paths are under `src/laser_show/`.

No blocker. No path was found where light returns after E-STOP, or where BLACKOUT ends without a start.

## Findings

### 1. should-fix: holding Space on the timeline canvas still flashes the show
- **Where:** `input/keyboard.clj:58` (`claimed? pass` comes before the window key), `views/components/visual_editors/timeline_editor.clj:563` (the canvas claims `:space`), `timeline/canvas_input.clj:508`.
- **What:** each key repeat is a new `:timeline/play-from-cursor`, which starts, then drops, the show. After BLACKOUT with the show and cue `[2 0]` held, 1, 2, 3 and 4 presses gave: both lit, only `[2 0]`, both, only `[2 0]`. (*Ran* for the events; that the canvas gets the repeats is *Read*.)
- **Why:** P1 holds Space until release so that "key repeat can't start and stop the show", but only off the canvas. P2 makes the canvas the keyboard's home, so this is where the focus usually is. A Space held a little long after a BLACKOUT flashes the show at the key-repeat rate and leaves it on or off by chance. The fault is older than the branch, and the plan lists it under Left.
- **Fix:** in the scene filter, when a focused editor claims a key that is also a window key, let the first press through but remember it as held. Repeats are then consumed as for `:window`. The canvas keeps its own first press, and so its Follow. Rows: `input.keyboard-test/decide-table-test`, and the canvas case in `ui-test.keyboard-trigger-test/timeline-window-keeps-its-own-space-test`.

### 2. should-fix: after BLACKOUT, Play in the editor does nothing for a show that follows timecode or a CDJ
- **Where:** `events/handlers/timeline.clj:466` and `:722-725` (`unless-chasing`); the tooltip at `views/components/dark_controls.clj:69`.
- **What:** with a chased show and `[2 0]` held, Space, Shift+Space and ▶ in the editor all leave everything dark, with no notice. The main window's Space (`:transport/play`) lights both. (*Ran*)
- **Why:** invariant 4 says one press of Play lights the show "wherever Play is", and the editor's new BLACKOUT button says "Space brings back what was playing". Escape used to be E-STOP here; now it is a BLACKOUT that this window's Space can't undo. The contract's Y rows only cover a show played by hand.
- **Fix:** while BLACKOUT is on, let Space and Shift+Space on a chased show dispatch `:transport/play`, which is R20's Play: the held cues and no more. If that is more than the owner approved, show a notice that says where to press instead. Row: `dark-contract-test/r20-start-after-blackout-test`.

### 3. nit: two quick Escapes can both only deselect
- **Where:** `timeline/canvas_input.clj:490` (`escape-event`), read from the canvas's last drawn `:value` at `:516`, and from raw state at `views/dialogs/timeline_cue_editor.clj:122`.
- **What:** the choice is made at the key press. If the second Escape comes before the first one's event is handled (and, on the canvas, drawn), it sends `clear-selection` again and the lasers stay lit. Two events decided from one state left everything lit; decided in turn, the second was BLACKOUT. (*Ran* for the events; how often it can happen is not measured.)
- **Why:** it needs a busy event or FX thread, but a double Escape is the panic gesture E3 relies on. The canvas had this before. Off the canvas it is new: the old handler decided in queue order.
- **Fix:** mark Escape's clear event, and have its handler dispatch BLACKOUT's press when it finds nothing left to clear. That one is dark a little late, not latched at the press. Row: `timeline-handlers-test`.

### 4. Plan item, not this diff: Record after Stop lights the other held cues
- **Where:** `timeline/recording.clj:287-297` (`start-plan`, `:stopped`).
- **What:** Stop with the show and `[2 0]` held, then Record: `:playing?` goes true and `[2 0]` stays in the active cues, so it lights at once, during the count-in. (*Ran*) R3 says a start after Stop lights the started one alone, and `start-plan`'s docstring says "Record never lights the output". After BLACKOUT or E-STOP Record stays dark, as it should.
- **Why now:** the file is unchanged, but F9 now works from a text box too.
- **Fix:** let go of the other held intents there, as `activate-cue` does. Needs its own row in `recording-handlers-test/record-start-plan-test`, beside "held by the transport's Stop".

## Checked, and fine

| Path | Result | |
|---|---|---|
| Space, Shift+Space, ▶, the player's ▶ after BLACKOUT | the held show from the cursor (the player: from its start), the other held cues with it, BLACKOUT over | Ran (R20) |
| Space after Stop | that show alone | Ran (R3); the other three share the same start, Read |
| BLACKOUT, then Space, both before one clock tick | the show starts at the cursor (6.0), not reset to 0 by the Stop's restart | Ran |
| Space, then Escape | queued in that order, and the latch engages at the Escape: dark | Read |
| E-STOP, then Space twice, clear, Space | dark, dark, nothing held, then that show alone | Ran |
| Escape during E-STOP; the E-STOP hold; E-STOP's menu item | unchanged | Ran (R4, R6, R12, R23) |
| A take running, BLACKOUT, Play | Space or ▶ in the editor lights and ends the take; the main window's Play lights and the take goes on, as the plan says | Ran |
| Record during BLACKOUT or E-STOP | dark | Ran |
| A learned key held across BLACKOUT | its release starts nothing: holds and ducks are cleared | Read |
| Space held as a window key, its release, a focus loss | no router edge, no second start | Read |
| Timecode or a CDJ once nothing is held | lights, as the owner ruled (E4) | Read |

Verdict: LAND AFTER FIXES (1, 2)
