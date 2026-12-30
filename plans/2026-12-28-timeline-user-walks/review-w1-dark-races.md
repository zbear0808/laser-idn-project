# Review, wave 1: threads and ordering around Escape and BLACKOUT

Read at b3c956c0d, scope escape-blackout and editor-keyboard-focus. *Ran* means one headless probe (Linux, `start-test!`, a JavaFX `Robot`, no show clock), kept in `/tmp/review-w1-dark-races/` (`probe.clj`, `out.txt`). No test namespace was run.

**Verdict: LAND AFTER FIXES: finding 1.** Findings 2 to 4 are small and could go in with it. None of them is light coming back by itself.

## Findings

### 1. should-fix, before landing: a tooltip on screen eats Escape, so the room stays lit
- **Where:** every `:fx/type :tooltip` in `src/`; nothing sets `hideOnEscape`. It breaks rows X1, X7 and X8 of `01-contract.md`.
- **What:** a JavaFX tooltip hides on Escape and consumes the key before the window's scene sees it. The menu accelerator (`title_bar.clj:168`), `dialog-stage`'s handler (`dialogs/common.clj:119`) and the canvas never get it.
- **Ran:** main window, a tooltip showing. First Escape: tooltip gone, latch not engaged, no BLACKOUT. Second Escape: latched. The control, with no tooltip, latched on the first. The probe showed a plain `Tooltip` with `.show` on the window; it did not hover a real button.
- **Why it matters:** resting the mouse on a button is common, and this is the panic key. Escape for E-STOP goes through the same accelerator on master, so the fault is older than the branch, but the branch now promises the key in every window and in the tooltips themselves.
- **Fix:** in one place, a listener on `Window/getWindows` that calls `(.setHideOnEscape tooltip false)` on each `Tooltip` as it shows. Menus and lists keep taking their Escape.
- **Test:** no test turns red for this. Add a case to `ui-test.dark-controls-test/escape-turns-blackout-on-test`: show a real control's tooltip, press Escape once, expect the latch.

### 2. should-fix: an Escape held a little long cancels, then blacks out
- **Where:** `views/key_triggers.clj:53` (a learn's Escape is consumed but not put in `held`), `canvas_input.clj:490` (`escape-event`), `dialogs/common.clj:119`, `components/list.clj:576`. Nothing tells a key repeat from a press.
- **What:** the first press cancels the learn or clears the selection. The keyboard's own repeat then finds nothing to cancel, and is BLACKOUT. That breaks invariant 3 ("does only that") and the owner's ruling that the first Escape only deselects.
- **Ran:** two key-downs with no key-up between them. Learn: the first cancels, the second latches and blacks out. Timeline canvas with time selected: the same. By reading, a rename, a number box and a list go the same way.
- **Why it matters:** one key press of about half a second darkens a running show. On master the editor did this with E-STOP; the learn case did too in the main window. The cue and effects windows are new.
- **Fix:** put Escape in `held` on its first press, let that press through, and consume repeats until the release. `release-all!` already clears it on focus loss, so a lost release can't kill the next Escape after a window change. A Cancel that closes its window still leaves repeats for the window under it.
- **Test:** a row in `input.keyboard-test/decide-table-test`, and a second key-down in `ui-test.dark-controls-test/escape-during-a-learn-only-cancels-it-test`.

### 3. should-fix, minor: with a selection and a busy event thread, no Escape goes dark
- **Where:** `dialogs/timeline_cue_editor.clj:122` and `:143` (raw state), `canvas_input.clj:519` (the last rendered value, older still).
- **What:** the first Escape queues the clear. Until the event thread runs it, every later Escape sees the old selection and queues another clear.
- **Ran:** event thread blocked for 1.5 s, three Escapes 200 ms apart, from the canvas and off it: the latch was never engaged, and there was no BLACKOUT once the thread was free. How often that thread is busy this long in a show: not measured.
- **Why it matters:** the latch exists so that dark doesn't wait for that thread. The second Escape should be BLACKOUT, and here it depends on the thread. The BLACKOUT button does not.
- **Fix:** remember, on the FX thread, the selection the last Escape asked to clear. If the next Escape finds the identical one, send BLACKOUT. Do it with finding 2, or a repeat would trigger it.
- **The other direction is harmless:** a selection still queued when Escape is pressed gives BLACKOUT instead of a deselect, within milliseconds of a click.

### 4. should-fix, minor: the editor's E-STOP hold survives the editor losing focus
- **Where:** `dialogs/common.clj:180` (the stage has no `:on-focused-changed`); only `views/root.clj:181` sends `:trigger/window-focus`.
- **What:** in the main window, losing focus drops an E-STOP hold, so its release clears nothing (`ui-test.dark-controls-test/focus-loss-during-the-hold-never-clears-test`). The new button in the timeline editor has no such rule: hold it, Alt-Tab, let go after 1 s, and E-STOP clears.
- **Read.** The probe tried it, but the headless editor kept its focus, so it proves nothing here.
- **Why it matters:** the same button follows two rules. Nothing lights by itself, but the lock is off without a deliberate release.
- **Fix:** send `{:event/type :trigger/window-focus}` from the timeline editor's stage too. **Test:** a case for `#timeline-estop-btn` in that same test.

### 5. nit: after a show is deleted and undone with its editor open, a rename's end no longer returns the focus
- **Where:** `dialogs/timeline_cue_editor.clj:169`, `views/keys.clj:71`.
- **What:** `take-focus-from-removed-owners!` keeps the layout node it was created with. The "no longer in the library" placeholder replaces that node, and `:on-created` doesn't run again, so `leave-to!` asks a detached node for focus. *Read.* Space and Escape still work; Delete and the letter keys need a click on the canvas.
- **Fix:** look the home up from the listener's scene, not from the old layout.

## What holds (read, unless marked)
- **Every new BLACKOUT source reaches the latch on the FX thread, at the press:** the menu item and the editor's two buttons are event maps through the wrapped dispatch; the canvas, `handle-transport-key` and `handle-escape-key` call `events/dispatch!` from the key handler, never through an effect. The main window's was latched before the state changed (*ran*).
- **Order:** Escape then Space, or Space then Escape, keep their order in the one queue, and a later Escape's generation isn't released by an earlier one's.
- **Play decides in the handler,** from current state, so a queued Space can't act on an old transport.
- **`held` map:** a window key runs once per press; its repeats and release are consumed, even if the focus moves meanwhile. Focus loss and window close clear it, and `:window` keys send nothing to the router. A window key held through a focus loss and back would fire again: rare, not worth code.
- **`:window-keys` before the focused control:** a learn, a text box (Space only) and a canvas that claims the key come first, as K1 and the plan say.
- **`Platform/runLater` focus moves:** a key pressed before one runs goes to the old focus. Space, F9 and Escape work from any control, so only a letter typed in the instant after F9 can still land in the box. `go-home!` on a closed window does nothing.

## Verify skills
None of the changed code is modelled. `verify-safety-stage` names the dark latch as outside its model, and `verify-output-lifecycle` doesn't mention it. No safety-stage file changes in this scope, so no model check is due.
