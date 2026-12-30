# Review, wave 1 fixes: what the second round got wrong

Read: `git diff b7220be6b timeline-walk-fixes/keys -- src test`, at `1482a22f4` (merged as `e64b55f1c`). *Ran* means headless probes of the real app on Linux, in `/tmp/review-w1-fixes/` (`probe*.clj`, `out*.txt`). macOS and Windows were not run.

**Verdict: LAND AFTER FIXES: 1 and 2.** 3 is a small one that can go with them. 4 is a test gap.

## Findings

### 1. blocker: Escape is dead while a closed drop-down or colour picker has the focus
- **Where:** the `:hold` rule, `input/keyboard.clj:55` with `views/key_triggers.clj:56`.
- **What:** a closed `ComboBox` or `ColorPicker` doesn't let Escape bubble. It sends a second copy of the key press to its parent, from inside the first one's dispatch. The copy passes the scene's filter again, finds Escape already in `held`, and is taken as a key repeat. BLACKOUT's handler or menu item never gets it.
- **Ran**, one Escape with the focus on:

| Focus | hold rule off | as committed |
|---|---|---|
| main window's layout, a text field, either kind of spinner | BLACKOUT | BLACKOUT |
| main window, closed combo | BLACKOUT | **nothing** |
| main window, closed colour picker | BLACKOUT | **nothing** |
| timeline editor, `#timeline-tc-fps` | BLACKOUT | **nothing** |
| cue editor, its first combo | BLACKOUT | **nothing** |

- **Why it matters:** a combo keeps the focus after you pick from it, and every later Escape is dead too, until you click elsewhere. This is the panic key; X1, X7 and X8 fail. The round before this one didn't have it.
- **Fix:** count the press as held only once its own dispatch is over: put `:passing` in `held`, treat `:passing` as not held for a press, and turn it into `:passed` from `Platform/runLater` if it is still there. *Ran* as a patch in the probe: every row above goes dark on the first press, and a second key-down without a release still does nothing.
- **Test:** `ui-test.dark-controls-test/escape-blacks-out-in-every-window-test`: after the open list's Escape closes it, press Escape again with the combo still focused and expect BLACKOUT. In `escape-turns-blackout-on-test`, the same for a combo in the main window.

### 2. should-fix, before landing: the colour palette's fix does nothing, and its test passes without it
- **Where:** `views/popups.clj:15` and `:26`, which both ask for `.getOwnerNode`.
- **What:** JavaFX shows the palette with `show(Window, x, y)`, so its owner node is nil. The handler is never added. *Ran:* the popup's owner node printed nil each time.
- **What you see:** with the focus elsewhere, Escape closes the palette and goes dark (*ran*). With the picker focused it doesn't go dark, but only because finding 1 swallows the key. Fixing 1 alone brings the fault back for both (*ran*).
- **The test:** I ran `escape-blacks-out-in-every-window-test` with the palette half of `set-escape!` removed: 24 passes, no failure. It focuses the picker first, so it sees finding 1, not this fix.
- **Fix:** no need to recognise a palette. For every `PopupWindow` that is not a `Tooltip` or a `ContextMenu`, set `consumeAutoHidingEvents` false as it shows, and add a key handler that sets it true on Escape. JavaFX then hides the popup itself and keeps the key, and a click that closes the palette still goes through. *Ran* with 1's fix: the palette closes, no BLACKOUT, picker focused or not. The click is *read*.
- **Test:** in the same step, also open the palette with the focus on the window's root. Once 1 is fixed, the existing step fails without this too.

### 3. should-fix, small: a wrong BLACKOUT after an undo, with a point picked
- **Where:** `views/dialogs/timeline_cue_editor.clj:130`, which stores the view at every Escape; `canvas_input.clj:499` compares it.
- **What:** the memory is meant for a clear that hasn't run, but it is also kept when the answer was BLACKOUT. *Ran:* pick an automation point, Delete, Escape (BLACKOUT, right: nothing is selected), Play, undo. The point is back and drawn picked, and is the same object the memory holds. Escape goes dark and leaves it picked. X6 says it only clears.
- **Fix:** keep the view only when the event sent is a clear; otherwise store nil.
- **Test:** the two-Escapes step of the timeline editor's drag test in `ui_test/timeline_editor_test.clj` already has the window and the memory; add this sequence there.

### 4. nit: nothing tests that the window passes the show to `escape-event`
- **Where:** `views/dialogs/timeline_cue_editor.clj:129`, `:cue show`.
- **What:** without it, a picked point's first Escape is BLACKOUT again (last round's dark-escape 4). `canvas-input-test/escape-event-test` passes its own `:cue`, and no UI test presses Escape with a point picked. *Read.* The step for 3 covers it if it first checks that a picked point's Escape only clears.

## Tried, and it holds

| Tried | Result | |
|---|---|---|
| A key held down: main window, text field, spinners | one press | Ran |
| A list, menu or palette opened between Escape's press and its release | the release still arrives; the next Escape works | Ran |
| A release that goes to another window, a modal question, a closed window | losing the focus clears `held`; a dialog's scene is new each time it opens | Read |
| Escape held past closing a list or menu | the repeat is BLACKOUT. Already written down as a known limit in the plan | Ran |
| Space on the timeline canvas; its release is taken | nothing there uses the release | Read |
| The memory after reselecting, switching the show, or reopening the window | a new selection is a new object; two empty ones both mean BLACKOUT; a reopened window starts with none | Read |
| The memory after undo | wrong in finding 3's case only; undo doesn't bring back a clip or time selection | Read |
| Windows open before `watch!` | popups are listed each time they show, so an earlier one is caught at its next | Read |
| `watch!` again after a restart in the REPL | the same listener and handler, added once | Read |
| A palette's Custom Color window | Escape closes that window only; the palette stays | Ran |
| A tooltip | hides, and the key goes on. No platform code is involved, so the same is expected on macOS and Windows | Read; the branch's test on Linux |
| Play for a chased show during BLACKOUT | `:dispatch` runs inside the same event, so Space then Escape ends dark; with E-STOP on it stays dark | Read |
| `live-timing`'s callers | same answers as before while playing; held now counts as not playing in `marker-edit` | Read |
| The editor's E-STOP hold on focus loss | cleared, by the main window's own event | Read |

**Tests that fail without their fix:** by reading, all of them do except the palette's (2) and the wiring in 4.

LAND AFTER FIXES: 1 (Escape dead on a focused combo or colour picker), 2 (the palette's fix and its test). 3 and 4 with them if convenient.
