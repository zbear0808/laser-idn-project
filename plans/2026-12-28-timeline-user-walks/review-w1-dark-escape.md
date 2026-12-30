# Review, wave 1: does Escape go dark when it should, and only then?

Read at `b3c956c0d`, `timeline-walk-fixes/integration`, against `2026-12-29-escape-blackout/01-contract.md` X1 to X11. Paths are under `src/laser_show/`.

**Ran:** two probes of plain JavaFX 28-ea+11 (headless, Linux; no app, no test namespace) that send Escape to each focused control and count what reaches the scene's handler and an Escape accelerator, the two ways this app hears it. They cover JavaFX's part of 1, 2 and 3. That the app's controls behave the same is read, not run.

## Findings

### 1. should-fix: with a tooltip showing, Escape only hides the tooltip
- **Where:** `views/dialogs/common.clj:119`, `views/dialogs/timeline_cue_editor.clj:141`, `views/components/visual_editors/timeline/canvas_input.clj:516`, `views/components/title_bar.clj:168`. All four are reached too late.
- **What:** a JavaFX tooltip hides on Escape and consumes the key (`hideOnEscape` and `consumeAutoHidingEvents` are both true by default), before the window's scene sees it. No `:tooltip` in the app changes that. *Ran:* with a tooltip up, the first Escape reached neither the handler nor the accelerator, for every focused control tried; the second did.
- **Why:** nearly every button has a tooltip, the editor's whole top bar and the E-STOP and BLACKOUT buttons included. A mouse resting on one for a second makes the panic key need two presses. E-STOP's Escape had the same hole, but X1, X7 and X8 promise the dark at the key press.
- **Fix:** `consumeAutoHidingEvents` false on every tooltip. *Ran:* the tooltip still hides and Escape goes on. One place does it: a listener on `Window/getWindows` that sets it on each `Tooltip`, installed where the app starts, not 150 call sites.
- **Test:** a step in `ui-test.dark-controls-test/escape-blacks-out-in-every-window-test`: show a tooltip owned by the window, press Escape once.

### 2. should-fix: Escape on an open colour palette closes it and goes dark
- **Where:** `views/components/parameter_controls.clj:217`, used by the Color parameter (`:223`) and Set Color's editor (`visual_editors/custom_param_renderers.clj:640`).
- **What:** unlike a combo's list, a ColorPicker's popup doesn't consume Escape. *Ran:* one Escape closed the palette and reached both the scene's handler and the accelerator. A combo, a menu button's menu, a context menu and the menu bar each kept it.
- **Why:** breaks the plan's invariant 3. In the cue and effects windows this is new: Escape there did nothing before this branch. In the timeline editor it also drops the clip selection, or goes dark.
- **Fix:** make the palette's popup consume it. *Ran:* with `consumeAutoHidingEvents` true on that popup, Escape closes it and goes no further. The listener in 1 can do both.
- **Test:** the "an open list's Escape closes it and does no more" step of the same test covers only a combo; add the colour picker.

### 3. should-fix: Escape is dead while "+ Add Effect" or a safety Copy menu has the focus
- **Where:** `views/tabs/projectors.clj:478` (`#projector-add-effect-menu`), `views/components/safety_editor.clj:219` (the Copy menus).
- **What:** a focused, closed MenuButton consumes Escape. *Ran:* three presses in a row, none got through; the focus stays on the button after an item is picked. Every other menu button in a non-modal window is `:focus-traversable false`, which *ran* clean.
- **Why:** add an effect to a laser during a show, then hit Escape: nothing, however often, until you click something else. X1 fails in the main window. Older than this branch, but it is the panic key.
- **Fix:** `:focus-traversable false` on both, as on the others. `views/dialogs/rig_report.clj:144` has the same button in a modal question, where Escape then doesn't Cancel (X11); same line.
- **Test:** `ui-test.dark-controls-test/escape-turns-blackout-on-test`: Escape with `#projector-add-effect-menu` focused.

### 4. should-fix: with an automation point picked, the first Escape goes dark
- **Where:** `views/components/visual_editors/timeline/canvas_input.clj:490-498` (`escape-event`).
- **What:** a click on a track's automation point sets only `:auto-point` (`events/handlers/timeline/automation.clj:264`). The point is drawn picked and Delete removes it, but `escape-event` looks only at `:auto-selection`, `:selection`, `:time-selection` and `:range`. With no clip selected, Escape is BLACKOUT and the point stays picked. *Read.* A picked pose is safe: picking it also selects its clip.
- **Why:** it is a selection in the timeline editor, so the owner's ruling (E3) and X6's "automation selected" say it only deselects. The old E-STOP Escape had the same gap.
- **Fix:** clear it with `:timeline/clear-selection`, which already drops `:auto-point` (`tc/set-selection`). Count only a point that is drawn (`automation/point-index`) or a pose lane with `:picked?`, so a stale or merely focused one doesn't eat the panic press. The dialog's `escape-event` must pass the show as `:cue` for that.
- **Test:** a row in `canvas-input-test/on-key-table-test`.

### 5. should-fix, or a line in the README: a browser row's Escape stops an audition and leaves the show lit
- **Where:** `views/components/visual_editors/timeline/browser.clj:76`, `views/components/file_browser.clj:106`.
- **What:** with the focus on a browser row while an item plays, even only on screen, Escape sends `:browser/stop` and is consumed. A running show stays lit; the next Escape goes dark. *Read.*
- **Why:** X1 and X7 say BLACKOUT here, and the plan's list of Escapes (§1.1) missed these two. README line 168 lists what Escape cancels first, and an audition isn't there. The Shows tab's search is missing too: Escape clears its text first (`views/tabs/shows.clj:34`).
- **Fix:** ★ let Escape stop only an on-screen audition while nothing is lit; with anything lit, send BLACKOUT. Otherwise add the audition and the search to the contract and the README. That is the owner's choice, not this review's.
- **Test:** `ui-test.file-browser-test/play-and-thumbnails-test` pins "Esc stops"; it gets the row with a cue lit.

### 6. nit: after an undone Paste, a list's first Escape clears nothing you can see
- **Where:** `views/components/list.clj:576`.
- **What:** Paste selects the new ids (`events/handlers/list.clj:203`). Undo removes the items but doesn't touch `:list-ui`, so `:selected-ids` keeps ids that are gone and Escape is spent on them. *Read.*
- **Fix:** count only ids still in the list (`chains/collect-all-ids` of the items at `items-path`).

### 7. nit: holding Escape turns a cancel into BLACKOUT
- **Where:** `input/keyboard.clj:54` and the cancels in `list.clj:227`, `inline_edit.clj:47`, `commit_field.clj:109`, `canvas_input.clj:516`.
- **What:** the key's repeats count as presses. Held past the repeat delay, Escape cancels a learn, a rename or a drag, then goes dark. X4, X5 and X10 say "only". Space got a held-until-release rule in this branch; Escape didn't. *Read.*
- **Fix:** after an Escape that cancelled something, ignore its repeats until release. Fine to leave as a known limit.

## Walked, nothing wrong

| Place | Result |
|---|---|
| Canvas, slider, check box, toggle, button, tab pane, scroll pane, table, closed combo and colour picker, both kinds of spinner, text field | Escape gets through (*ran*) |
| No focus owner | the scene is the target; `typing-target?` is false for it, so the dialog handler and the timeline's both run |
| Open combo, menu-button menu, context menu, menu bar | closes only (*ran*) |
| Timeline boxes: `commit-field`, `number-spinner`, browser search | puts the text back (search keeps it), goes to the canvas, no BLACKOUT |
| The same boxes in the cue and effects windows | no home, so BLACKOUT, as X8 says |
| Renames: list row, dialog title, track, Shows table | consumed, cancel only |
| Drags on the timeline canvas and every `:pump?` canvas, the safety zone's included | cancel only |
| A learn that binds | the capture filter takes Escape first, in every non-modal window, text boxes too |
| The six windows with a Cancel button | all pass `:own-escape?`; the modal ones never get the handler |
| Fullscreen | exit key is `NO_MATCH`, so Escape isn't taken |
| Timeline, focus off the canvas | same `escape-event`, from state at the press, dispatched from the view, so latched |

MIDI and OSC **Identify** in Settings isn't treated as a learn (`views/key_triggers.clj:46`, older than this branch): Escape goes dark and Identify keeps waiting. X4's "a learn waits" could be read either way.

## Verdict

LAND AFTER FIXES: 1, 2, 3, 4. For 5, the fix or the README line. 6 and 7 can wait.
