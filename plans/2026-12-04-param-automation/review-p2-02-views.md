# Review P2, area 02: views (draw mode, indicator, off lanes, Re-Enable, fader curves, UI tests)

Branch `param-automation/p2-integration` (origin/master ec8dbb11 + lane P2). Read-only.

Ran: kondo on the touched view/css/test paths (0/0); `laser-show.ui-test.timeline-automation-test` headless, mac-arm (6 tests, 36 assertions, 0 failures); `canvas-input-test` (15 tests, 0 failures).

## Findings, most severe first

1. **blocker: a stray contact sheet is committed at the repo root.** The file is `on` (a 421×748 PNG, 37 KB, added in 6b1e7011). It's the P2 override sheet, saved by a bad redirect. Fix: `git rm on`. (Read)

2. **should-fix: the toolbar's Re-Enable appears only while something is overridden, so a hand edit reflows the toolbar.** `toolbar.clj:404-420`. As-built admits that showing the button tucks a unit at the default 1280 px width. So the first slider drag on an automated parameter pushes the ruler or tempo unit into » mid-show, and Re-Enable puts it back. Ableton's button is always there and lit only while something is overridden; plan §4 P2 says "lit while any parameter is off". The fit test passes only because nothing is overridden in it. Fix: always render `#timeline-re-enable-automation`, selected or styled lit when `overridden?` and disabled otherwise, and make room for it (say, a smaller zoom-slider minimum). Add a fit-test case with an override in place. Judged: deviation not accepted as is. (Read)

3. **should-fix: no TestFX test covers draw mode.** Draw mode is new and only has pure tests (`canvas_input_test` `b-toggles-draw-mode-test` and the drag test). Neither goes through `timeline_editor.clj:533` `:claimed-keys … :b`, the pencil `#timeline-draw-mode`, or a real drag on the canvas. If the `:b` claim is dropped, key triggers eat B and no test fails. Fix: one TestFX test that focuses the canvas, presses B, then waits for `:draw-mode?` and `#timeline-draw-mode` selected, and drags a stroke on an envelope, expecting one undo step. (Read)

4. **should-fix: the header and toolbar Re-Enable are `:toggle-button`s with `:selected true`.** `header.clj:271-280`, `toolbar.clj:409-417`. A click unselects the button locally. If the op is refused (a locked show, a guard), the desc is unchanged, so cljfx never re-selects it. The button then reads unlit while the lane is still off. Fix: a `:button` with a lit style class. (Read)

5. **should-fix: leftover code in the canvas value.** `timeline_editor.clj:525` passes `:overridden?` in the canvas `:value`, mis-indented, a copy of line 469. Nothing on the canvas reads it, and it is a second subscription call. Fix: delete the line. (Read)

6. **nit: the view picks the fader curve's starting value.** `header.clj:125` hard-codes `(if (= :slider-1 slot) 1.0 0.0)`. That is a default belonging where the data is made (AGENTS "Defaults"). Fix: let `:add-fader-curve` (model) or `automation/fader-slots` own the start value per slot. (Read)

7. **nit: the readout repeats work per driven parameter.** `modulator_param_control.clj:340`: each driven parameter's readout computes `model/playing-items` again on every re-render. Each tick, `param-value-at` also filters every playing item. It's cheap, and the card doesn't re-render per frame: `ext-clock-redraw` does a `setText` only when the tick changes, so the redraw cost is OK. Fix (optional): pass only that parameter's curves and clips in `:user-data`, or use one subscription. (Read)

8. **nit: the parameter card shows nothing once a parameter is overridden.** The readout and the dimmed ∿ vanish, and nothing marks the parameter as off. Ableton's control shows a hollow LED. Plan §4 says the canvas also offers per-parameter Re-Enable. It isn't built, unless the point-edit re-enable counts. Fix: an "○ off" marker on the row that re-enables when clicked, or record this as a deviation. (Read)

9. **nit:** `canvas_input.clj:211`. Shift+B and Alt+B also toggle draw mode; consider plain B only. Draw mode doesn't change the canvas cursor either. (Read)

## Checked OK

- **Stale closures:** only event maps and the gesture's view comes from the value.
- **Colours:** theme accessors only, with the new `cc/tl-auto-off` and `tl-auto-off-curve`. The hex literals in `modulator_param_control` were there before.
- **Line dashes:** draw.clj resets them after every stroke.
- **Stable `:id`s:** pencil, overflow items, lane Re-Enable, `param-<k>-automation`, `timeline-track-add-curve-<slot>`.
- **Tests:** a `wait-for!` follows each interaction, and the namespace is `^:os-specific`.
- **B key:** claimed only on the focused canvas. Text fields are unaffected, the plain key doesn't clash with any shortcut, and key triggers on B are suppressed only while the canvas is focused.

## Deviations judged

- **Accepted:**
  - 2.3: in draw mode a drag on an item's body draws.
  - 2.4: the indicator subscribes instead of threading a prop, which also covers the visual-editor headers.
  - `tl-auto-off-curve` instead of `tl-auto-grey`: it stays visible.
  - The Automate item re-enables.
  - A fader lane draws no held line.
- **Not accepted:** the toolbar Re-Enable shown only while something is overridden (finding 2).

VERDICT: land after fixes. Report: plans/2026-12-04-param-automation/review-p2-02-views.md
