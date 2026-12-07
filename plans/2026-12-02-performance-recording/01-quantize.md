# Performance recording, PR-Q: Quantize

**Status:** Done (Q1 `0e7fea4a`, Q2 2026-12-04, Q3 2026-12-04, Q4 `70ec5906` on `performance-recording/t2`, 2026-12-04; the owner answered §13 2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none (it reads C-2's keys, which PR-R and PR-T write later)   **Supersedes:** none   **Related findings:** improvement review 02 #21 and M6 (`plans/2026-11-07-improvement-review/02-events-state.md:160`, `:294`: `:cue-queue` is dead)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md` in this folder; "02", "02a", "03" and "04" are PR-R's, its capture path's, PR-T's and PR-P's plans. Ids in the examples are short names, as in 00.

## Start here

- **What you get:** select clips (and presses) in a show and press ⌘U. Each start moves to the nearest grid line, by the Amount. ⌘⇧U opens Quantize Settings: the grid (the toolbar's snap value, or 1 bar … 1/32, with 1/8T and 1/16T), Start and/or End, and Amount 0–100 %. Record Quantization runs the same op on each pass right after the pass is written, as an undo step of its own (PR-R dispatches it).
- **Decided (the owner, 2026-12-03, §13):** triplets now, swing and mixed grids later (Q-5); Record Quantization is its own undo step after the take (Q-1); the settings last for the session, like snap (Q-2); Q3 builds a clip menu (Q-3); Quantize goes through the show lock, as any clip edit (Q-4). With them: a press item moves with the clip it started (00 D-1), BLACKOUT stays inside a pass and its `:blackout` item quantizes like a clip with no group (00 §7 #11, 02 §12 n), and the two dead quantization keys are deleted (§1).
- **Where the code goes:** the beat maths, the grids and the settings in NEW `laser-show.timeline.quantize`, which requires nothing; `quantize-items`, `with-partners` and the op in `model.clj`, because they need `move-clip` and `trim-end` and `apply-op*` calls them (§11 A).
- **Reviewed 2026-12-03:** an edge that doesn't move keeps its double (writing Start's duration back changed it in 3 clips of 4, probe 6); `:pass` moves starts only, at amount 1, and counts a line within 1e-9 of the pass's end as the end; `:automation` items never move; Quantize Settings is non-modal, so the keyboard's bindings and the main window, BLACKOUT's included, stay live; ⇧⌘U is how JavaFX writes the chord on macOS; the fixture's copies are written out, with rows for a mix of lanes, a collision, automation, amount 0 and a second run; Quantize during a pass (§7); Q4 goes in the Quantize menu; the tests use real helpers; §11 and §13 are shorter.
- **As built (Q1, `0e7fea4a`):** as §4, plus `quantize/pass-start` made public (`timeline/quantize.clj:79`), which §4's list doesn't name. The `[:ui :dialogs :quantize-settings]` default moved to Q2, which mounts its window (every dialog default must be mounted; Q2's note below). Its message gives the done-when: `QUANTIZE_FUZZ_SEEDS=200` green, and the unit suite's 2,658 tests green but `registry-test` before the default moved. Written 2026-12-05 from the commit, after the completeness audit found no Q1 note (its G2); the same audit's G1 is fixed on `performance-recording/gaps` (`59094111`: `model-test`'s `random-op` renames takes too).
- **As built (Q2, branch `performance-recording/q2` on `0e7fea4a`):** ⌘U and ⌘⇧U in the lane canvas's `on-key`, both always consumed, no new claimed key. The toolbar's `timeline-quantize-menu` (icon `:grip-lines-vertical`, tooltip "Quantize") after the snap combo: `timeline-quantize` (disabled with nothing selected; `editor-body` passes `:selection-count`) and `timeline-quantize-settings`, texts from `shortcut-text`, no accelerators. NEW `views/dialogs/quantize_settings.clj`: non-modal, not resizable; its grid combo, Start and End check boxes and Amount slider go through `applied-value/applied-control` (address `[:quantize-settings k]`), so a value cljfx renders back is never sent again as an edit; `#quantize-amount-value` shows the percentage; `#quantize-apply` is disabled with Start and End off, no editor open, or nothing selected. `[:ui :dialogs :quantize-settings]`'s default and its `dialog-registry` entry (after `:timeline-cue-editor`) landed together. `shortcut-text` takes `{:shift? true}` as a third argument after the platform, and NEW `shortcut-text-with` is the same for this JVM's platform. ⌘U during a clip drag is consumed and does nothing (the release commits the drag). `:timeline/apply-quantize-settings` acts only while the editor is open. Beyond §8: `dialogs_test`'s `dialogs` table gained Quantize Settings, as `each-dialog-opens-with-its-expected-title-test` requires of every registered window.
- **As built (Q3, branch `performance-recording/q3` on `91000451`):** `interactive-canvas` takes `:on-context-menu (fn [mx my value drag-info])`, returning nil (no menu) or `{:dispatch :menu :menu-id}`; `:menu` is data, `{:id :text :event :disable?}` or `:separator`, each item dispatching its `:event`. On the request the canvas first ends its press (`end-press-for-menu!`): a captured press through `gesture/finish!` with reason `:menu` (`press-ended!`: commit, drop the drag, redraw), and one with no undo transaction, as the timeline's is (`:history-transaction? false`), by dropping its drag, so a release that still comes sends nothing (without it, a Control-click in a selection collapsed it on release; the keep-selection test fails). Then `:dispatch`, then a ContextMenu at the request's screen point, replacing the canvas's last one (kept in the canvas's properties); the request is consumed. The timeline's `on-context-menu` runs `gesture/start` with no modifiers for its `:press-select` (the selection only, not the track); its menu `timeline-clip-menu` comes from `clip-menu-items [value hit]`: `timeline-clip-quantize`, `timeline-clip-quantize-settings` (texts from `shortcut-text`, as the toolbar's), a separator and `timeline-clip-delete`. T2 extends `clip-menu-items` (it gets the hit, so the clip and its row). Tests (`timeline_editor_test`): `fire-at-canvas!` fires scene points (the events' constructors take scene, not local, coordinates) at a canvas found with `query-all`, since `query` looks only in the last window, the menu once it shows. Beyond §8: the first test also checks the release after the menu changes nothing; the second deletes the whole selection through the menu's Delete, and asks with a Control-held primary press on macOS only, where it is the right click (elsewhere Control is the shortcut and its press toggles the clip); no menu is asked for below the rows, since the starter cue's Circle clip covers beats 0–16.
- **As built (Q4, branch `performance-recording/t2` on `7e261051`, commit `70ec5906`):** the toolbar's `timeline-quantize-menu` gains, after a separator, the submenu `timeline-record-quantization` ("Record Quantization") with radio items `timeline-record-quantization-off`, `-1-4`, `-1-8`, `-1-8T`, `-1-16`, `-1-16T`, `-1-32` (`quantize/grid-choices` minus 1 bar and 1/2, so the triplets are in), each dispatching `:timeline/set-quantize {:record beats}`, Off with nil; the selected one follows `[:ui :timeline-prefs :quantize :record]` (`editor-body` passes `:record-quantize` to the toolbar). R1 already reads the pref once at Record (`events/handlers/recording.clj`, the session's `:quantize`) and `recording-test/record-quantization-keeps-groups-test` was there: green unchanged. NEW `ui-test.timeline-editor-test/record-quantization-menu-sets-the-pref-test` (fires the items on the FX thread, as the other Quantize menu tests do; checks Off sets nil and Quantize's own grid stays). Clip menu (Q3's `clip-menu-items`): T2 added Split at Cursor and, on a lane clip, Copy to Main Lane (03 §16, As built (T2)). Nothing is left in PR-Q.

## 1. Current behaviour (file:line)

- **Snap** rounds a beat to the nearest multiple of `:value` when `:enabled?` (`model/snap`, `timeline/model.clj:228-233`; a half goes up, probe 2). Its prefs are session state at `[:ui :timeline-prefs :snap]` (`state/domains.clj:223-228`, default 0.25 beats, labelled "1/16"). They are read by `snap-opts` (`events/handlers/timeline.clj:90`) and set by `:timeline/set-snap` (`:99`) from the toolbar's magnet and combo (`views/components/visual_editors/timeline_editor.clj:755-767`). The combo's choices are `bar-snap-options` (`:574`): 1 bar … 1/64, with no triplets; with the ruler in Time, frames and seconds in beats at the show's tempo (`snap-options`, `:577-584`). The prefs are never saved and survive New and Open: `reset-session` (`state/persistent.clj:299`) resets `[:ui :dialogs]` (`:324`) and `[:ui :timeline-editor]` (`:332`), not `[:ui :timeline-prefs]`.
- **Snap only shapes a drag.** `move-clips` snaps the anchor and moves the other clips by the same delta, calling `move-clip` with no snap (`timeline/model.clj:539-560`, `:545-551`, `:557`). `trim-start` and `trim-end` (`:259`, `:267`) snap one edge. Nothing gives each item its own delta to the grid.
- **Edits are ops:** `apply-op*` (`:658`), `op-types` (`:718`), `apply-op` (`:802`, which returns the cue itself when the result is `=`), `op-label` (`:819`). `apply-op-to-state` and `op-effects` (`events/handlers/timeline.clj:141`, `:155`) make one undo step, labelled by `op-label`. That label always wins over an event's own `:history/description`: `record` (`events/handlers/history.clj:434`) prefers the effects' label, and probe 1 got "Move Clip" for an event labelled "Custom Label". `handle-apply-op`'s docstring (`events/handlers/timeline.clj:163-165`) says the opposite.
- **Selection** is per show: `[:ui :timeline-editor id :selection]`, a set of top-level item ids (`:59`, `:176`, `prune-selection` `:132`). `:timeline/delete-selection` (`:200`) reads it from state. An event without `:show-id` acts on the open editor's show (`event-show`, `:83`).
- **Keys:** the lane canvas's `on-key` (`timeline_editor.clj:418-458`) runs while the canvas has focus. It handles Space, Escape, Delete, Left and Right, ⌘A, and ⌘D, which builds its op from the props' selection (`:434-438`). Chords aren't claimed (`:969`; `test/laser_show/ui_test/timeline_editor_test.clj:113`), and the trigger filter passes any key held with Ctrl or ⌘ (`input/keyboard.clj:51-52`). The editor's window adds Space and undo/redo (`views/dialogs/timeline_cue_editor.clj:139-169`, `views/dialogs/common.clj:77-110`). Nothing in the app uses U, and the main window's menus (`views/components/title_bar.clj:101-144`) aren't in this window.
- **Windows:** the editor is non-modal. Only a non-modal window gets the keyboard's bindings (`key-triggers/wrap-scene`, `views/dialogs/common.clj:146`; `views/key_triggers.clj:1-4`), and an application-modal one blocks the main window too. The app's modal windows are all questions or notices (`views/dialogs/confirm.clj:106`, `unsaved_confirm.clj:124`, `rig_report.clj:280`, `about.clj:61`).
- **No clip context menu.** `on-press` takes the primary button only (`timeline_editor.clj:369-370`). The editor's only menu is the track header's, hosted on a Label because only Controls take `:context-menu` (`views/components/visual_editors/timeline/header.clj:51-83`, `:186`).
- **Group clips:** their children keep absolute windows (`timeline/playback.clj:46-47`, decision D5). `move-clip` shifts them (`shift-nested-starts`, `timeline/model.clj:235`); `trim-end` leaves them alone.
- **Show lock:** `:timeline/apply-op` isn't refused, but undo is (`events/show_lock.clj:34-108`).
- **Dead keys:** `[:timing :quantization]` (`state/domains.clj:50-51`, `:beat`) and `[:playback :cue-queue]` (`:71-72`, `[]`) are read nowhere (grep of `src/`, `test/`, `dev/` and `docs/`). Neither is saved (`state/persistent.clj:73` saves only `[:timing :bpm]`) or undone (`state/history.clj:82` keeps only `:bpm`). The vibe plan left them alone and rejected quantizing a press live (`plans/2026-11-18-vibe-mode/00-overview.md@f4139d43`, lines 410 and 415).

**Probes**, run with `clj -M:mac-arm -i <file>` at `426648c2`. `probes/pr-q_facts.clj`:
1. the undo label (above);
2. `snap` gives 12.125 @ 0.25 → 12.25, and 0.7 @ ⅓ → 0.6666666666666666, which snaps to itself again;
3. `a + (q − a) = q` held for all 100 000 random (beat, grid) pairs tried;
4. the dead keys' defaults are `:beat` and `[]`.

`probes/review-pr-q_numbers.clj` and `review-pr-q_shortcut.clj` (2026-12-03):
5. every row of §7's tables, recomputed with the rules written out and the real `move-clip` and `trim-end`;
6. writing a moved clip's duration back as end′ − start′ changed it in 74 589 of 100 000 random clips (0.94 became 0.9399999999999995), and (s + L) − s ≠ L in 74 229: an edge that doesn't move must keep its double;
7. a `:pass` rule judged by the moved start, at amount 0.5, breaks the starts' order (pass [0 17.79], grid 1: 17.55 → 17.775 while 17.6 stays), and with no tolerance a loop's span end 1e-9 past its line puts a start on the end, a beat the loop never reaches;
8. JavaFX writes Shift+Shortcut+U as "⇧⌘U" on macOS, as it writes Redo's "⇧⌘Z".

**What Live does, checked in its manual** (00 §2's Quantize and Record Quantization rows):
- ⌘U quantizes the selected notes with the Quantize tool's settings, and ⌘⇧U opens those settings (10.5.11, https://www.ableton.com/en/manual/editing-midi/).
- The settings: the current grid or a value, "including triplets"; start, end or both, where "quantizing the note end will stretch the note"; and an Amount. There is no swing (11.2.7, https://www.ableton.com/en/live-manual/12/midi-tools/).
- Record Quantization is a chooser in the Edit menu, beside Quantize; it can't change mid-recording, and it is its own undo step (19.5, https://www.ableton.com/en/live-manual/12/recording-new-clips/).
- Live 11 used a dialog instead (10.4.7, https://www.ableton.com/en/live-manual/11/editing-midi-notes-and-velocities/).

## 2. Root cause

No command gives each item its own delta to its nearest grid line: snap only shapes the drag in progress. There is also nowhere to keep quantize settings, so Record Quantization has nothing to read.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `model/snap` (`timeline/model.clj:228`) | its rounding moves into `quantize/grid-line`, so "current grid" rounds exactly as a drag does |
| `model/move-clip` (`:248`) | moves a start with no snap: nested starts follow, and nothing goes below 0 |
| `model/trim-end` (`:267`), `min-clip-length` (`:195`) | moves an end, leaving at least 1/16 beat |
| `top-level-clips`, `apply-op*`, `op-types`, `n-clips`, `op-label` (`:522`, `:658`, `:718`, `:816`, `:819`) | the `:quantize` op |
| `apply-op-to-state`, `op-effects`, `view-get`, `prefs-get`, `snap-opts`, `event-show` (`events/handlers/timeline.clj:141`, `:155`, `:66`, `:72`, `:90`, `:83`) | the handlers: one undo step, with prefs and selection read from state, and the open editor's show for the dialog's Apply |
| `handle-delete-selection` (`:200`) | the pattern: the event names the show, and the handler reads the selection (no stale props) |
| `on-key` (`timeline_editor.clj:418`) | ⌘U and ⌘⇧U, next to ⌘D |
| `common/dialog-stage` (`views/dialogs/common.clj:116`), non-modal like the editor's; `:ui/close-dialog` (`events/handlers/ui.clj:44`); `subs/dialog-data` (`subs.clj:741`); `:fx/event` placeholders (`events/core.clj:867-902`) | Quantize Settings |
| `shortcuts/shortcut-text` (`views/components/shortcuts.clj:12`) | "⌘U" or "Ctrl+U" in the menus |
| `gesture/start`'s `:press-select` (`views/components/visual_editors/timeline/gesture.clj:55-59`), `layout/hit-test` (`timeline/layout.clj:366`), `press-ended!` (`canvas_interaction.clj:137`), the list's select-before-the-menu fix (`views/components/list.clj:327-364`, follow-up B1) | the clip menu (Q3) |
| `walk/seeds`, `walk/shrink` (`test/laser_show/test_support/walk.clj:14`, `:34`) | the property tests |
| `wrap-normalize-timelines` → `fit-loops` → `loop-inside` (`events/handlers/timeline.clj:612`, `:553`; `timeline/model.clj:739`) | a show that Quantize shortens keeps its loop inside, as after any edit |

**Why the NEW `laser-show.timeline.quantize`:** C-6 names it. It holds everything that doesn't touch an item (the rounding, the span rule, the grids and the settings) and requires nothing, so `model.clj`, the handlers and the views can all use it without a cycle.

## 4. Changes per namespace

- `laser-show.timeline.quantize` (**NEW**, pure, no requires):
  - `grid-choices`: `[{:label "1 bar" :beats 4.0} {:label "1/2" :beats 2.0} {:label "1/4" :beats 1.0} {:label "1/8" :beats 0.5} {:label "1/8T" :beats (/ 1.0 3)} {:label "1/16" :beats 0.25} {:label "1/16T" :beats (/ 1.0 6)} {:label "1/32" :beats 0.125}]`.
  - `default-settings`: `{:grid :current :amount 1.0 :starts? true :ends? false :record nil}`.
  - `normalize-settings [m]` fills in defaults and clamps values (§7). `resolve-grid [grid snap-value]` turns `:current` into the snap value. `grid-label [beats]` gives a choice's label within 1e-9, else `"%.3g"`, as `snap-name` does (`timeline_editor.clj:586`).
  - `grid-line [beat grid]` is the nearest multiple of grid, halves up (`Math/round`). `quantize-beat [beat {:keys [grid amount]}]` is `beat + amount × (grid-line − beat)`, and at amount 1.0 it returns the grid line itself. Probe 3 found the formula exact anyway, but returning the line makes invariant 5 hold by construction.
  - `quantize-span [[start end] {:keys [grid amount starts? ends? pass]}]` gives `[start′ end′]` by §7's rules, the `:pass` rule included, with start′ ≥ 0 and end′ > start′. The shortest clip is `quantize-items`'s, through `trim-end`: this namespace doesn't know `min-clip-length`.
- `laser-show.timeline.model` (existing):
  - `snap` (`:228`) rounds through `quantize/grid-line`, so there is one copy of the rule. Its results don't change (`grid-line-is-snap-test`).
  - **NEW** `with-partners [items ids]` returns a set: `ids` and the id of every top-level item in their groups (§7). T1 step 7 calls it for move, nudge, duplicate and delete (Q-T7), and P1 extends it to FX items (04 §7.8).
  - **NEW** `quantize-items [items opts]`: for each item, `quantize-span`; then, when Start is on and start′ ≠ start, `move-clip` by start′ − start with no snap (nil snap-opts, as `move-clips` calls it); then, only when End is on and end′ ≠ end, `trim-end` to end′ with no snap. So an edge that doesn't move keeps its double, and with End off `:timeline/duration` is untouched (probe 6). `:automation` items pass through unchanged, selected or not (C-4; Live quantizes notes, not envelopes).
  - `apply-op*` (`:658`) gains a `:quantize` case. It changes the top-level items in `(with-partners items clip-ids)`, and ignores the editor's snap opts: the grid is the op's. A missing `:starts?` or `:ends?` counts as false; a missing `:amount` is 1.0, and the amount is clamped to [0, 1]. A grid that isn't a positive number, or (without `:pass`) Start and End both off, leaves the cue as it is. With `:pass`, only starts move, at amount 1.0, whatever `:amount`, `:starts?` and `:ends?` say (§7). `op-types` (`:718`) gains `:quantize`. `op-label` (`:819`) gives "Quantize Clip" or "Quantize n Clips", counting `:clip-ids`, and "Record Quantization" when the op has `:pass`.
- `laser-show.events.handlers.timeline` (existing):
  - `default-prefs` (`:51`) gains `:quantize quantize/default-settings`.
  - **NEW** show handlers in `show-handlers` (`:670`): `handle-quantize-selection` and `handle-apply-quantize-settings`. **NEW** `handle-set-quantize` and `handle-open-quantize-settings` in `handle`'s no-show `case` (`:729`): the window acts on whichever show the editor has open. All four are Q1's; Q2 builds the views that dispatch them.
  - `handle-apply-op`'s docstring (`:163-165`) is corrected: the op's label wins (probe 1).
- `laser-show.state.domains` (existing): the `[:ui :timeline-prefs]` default (`:223`) gains `:quantize`, and its doc, like `subs/timeline-prefs`'s (`subs.clj:281-282`), names it. `[:ui :dialogs]` (`:176`) gains `:quantize-settings {:open? false}`. `[:timing :quantization]` (`:50-51`) and `[:playback :cue-queue]` (`:71-72`) are deleted.
- `views/components/visual_editors/timeline_editor.clj` (Q2):
  - `on-key` (`:418`): ⌘U dispatches `:timeline/quantize-selection {:show-id}`, and ⌘⇧U dispatches `:timeline/open-quantize-settings`. Both are always consumed.
  - **NEW** `timeline-quantize-menu` in `toolbar` (`:674`), a menu button after the snap combo (`:767`) with tooltip "Quantize". Its items are "Quantize (⌘U)" (`timeline-quantize`, disabled with nothing selected) and "Quantize Settings… (⇧⌘U)" (`timeline-quantize-settings`), with the shortcut text from `shortcut-text`: "Ctrl+U" and "Ctrl+Shift+U" off macOS. They register no accelerator, so `on-key` stays the chord's one handler.
  - `editor-body` (`:912-917`) passes the selection count to the toolbar.
- **NEW** `views/dialogs/quantize_settings.clj` (Q2): a non-modal `dialog-stage` titled "Quantize Settings" that edits the prefs live, as Live 12's Quantize tool does. Non-modal, so the keyboard's bindings work in it and the main window stays usable while it is open; an application-modal window would block both, BLACKOUT's key and pad among them (§1). Controls:
  - `#quantize-grid`, a combo whose items are `:current` and then each choice's `:beats`, shown by `grid-label` ("Current grid (1/16)" for `:current`). It dispatches `{:event/type :timeline/set-quantize :grid :fx/event}`.
  - `#quantize-start` and `#quantize-end`, check boxes: `{:starts? :fx/event}`, `{:ends? :fx/event}`.
  - `#quantize-amount`, a slider from 0.0 to 1.0 with its value shown as a percentage: `{:amount :fx/event}`.
  - `#quantize-apply` ("Quantize") dispatches `{:event/type :timeline/apply-quantize-settings}` with no `:show-id`, so it acts on the editor's show when it is handled. It is disabled when Start and End are both off, or that show has nothing selected (`subs/dialog-data :timeline-cue-editor`, `subs/timeline-ui`, `subs.clj:741`, `:273`). `#quantize-close` closes the window.
- `views/root.clj` `dialog-registry` (`:237`): add `[:quantize-settings …]` after `:timeline-cue-editor`, so it opens above the editor.
- `views/components/shortcuts.clj` (`:12`): **NEW** Shift option, giving "⇧⌘U" on macOS and "Ctrl+Shift+U" elsewhere, the way JavaFX writes the same chord in a menu (probe 8).
- Q3, `views/components/visual_editors/canvas_interaction.clj` (`:154`): **NEW** opt `:on-context-menu (fn [mx my value drag-info])` returning `{:dispatch … :menu [{:id :text :event :disable?} | :separator]}`. Asking for the menu first ends a press the canvas began, as its release would (`press-ended!`): macOS's Control-click is a primary press, and the menu's window can take its release. Then the canvas dispatches `:dispatch` and shows a ContextMenu at the request's screen point. Each item dispatches its event map. The interop is type-hinted, so the reflection baseline doesn't rise.
- Q3, in `timeline_editor.clj`: on a clip, **NEW** `on-context-menu` dispatches the selection a primary press with no modifiers makes (`:press-select`: the clip alone, unless it is already selected). Its menu has Quantize, Quantize Settings…, a separator and Delete (`:timeline/delete-selection`). Off a clip there is no menu.
- Q4, in the toolbar's Quantize menu: after a separator, "Record Quantization ▸" (`timeline-record-quantization`), with radio items for Off and 1/4 … 1/32 (`grid-choices` minus "1 bar" and "1/2"), as Live's Edit menu has Quantize, its settings and Record Quantization together (19.5). Each item dispatches `:timeline/set-quantize {:record v}`, Off with nil.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:ui :timeline-prefs :quantize]` `{:grid :amount :starts? :ends? :record}` | UI state, for the session (survives New and Open, like snap) | `:timeline/set-quantize` | no / no |
| `[:ui :dialogs :quantize-settings]` `{:open?}` | UI state (New and Open close it, `state/persistent.clj:324`) | `:timeline/open-quantize-settings`, `:timeline/apply-quantize-settings`, `:ui/close-dialog` | no / no |
| item `:timeline/start` and `:timeline/duration`, and nested `:timeline/start`, in `[:chains :shows id :items]` | document | the `:quantize` op, through `apply-op-to-state` | yes / yes |
| `[:timing :quantization]`, `[:playback :cue-queue]` | deleted | — | in no snapshot or file today, so nothing changes for saved shows |

The toolbar reads the prefs through `subs/timeline-prefs` (`subs.clj:280`), which is already passed in (`views/dialogs/timeline_cue_editor.clj:78`). The dialog reads them the same way, plus `subs/dialog-open? :quantize-settings` (`subs.clj:734`) and the editor's show and selection (§4). **Why the dead keys are deleted rather than reused:** `[:timing :quantization]` lives in the clock's domain, its values `:beat :bar :none` aren't grids, and both docs promise quantized triggering of the live light, which the vibe plan rejected because it delays a press by up to a beat. Quantizing what is written doesn't conflict with that rejection: the light still answers the press at once, and only the recorded copy moves.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:timeline/apply-op` with `{:op :quantize …}` | the event exists (`events/handlers/timeline.clj:162`); the op is **NEW** | `:recording/pass-ended`'s `:dispatch`, right after the take's step, when Record Quantization is on (§11 C, 02 §7.2); tests | yes |
| `:timeline/quantize-selection` `{:show-id}` | **NEW** | `on-key` ⌘U (`timeline_editor.clj:418`); the toolbar menu (after `:767`); the clip menu (Q3) | yes |
| `:timeline/set-quantize` `{:grid :amount :starts? :ends? :record}` | **NEW** (C-6) | the dialog's controls; Q4's items | yes |
| `:timeline/open-quantize-settings` | **NEW** | `on-key` ⌘⇧U; the toolbar menu; the clip menu | yes |
| `:timeline/apply-quantize-settings`, no `:show-id` (the editor's show, `event-show`) | **NEW**: quantizes that show's selection with the prefs and closes the window | `#quantize-apply` | yes |
| `:ui/close-dialog` | exists (`events/handlers/ui.clj:44`) | `#quantize-close`; the window's close | yes |
| side effects | none: no effect key is added | | |

The show lock refuses none of these (`events/show_lock.clj:34`). A Quantize while locked applies, and its Undo waits for the unlock, as for any clip edit (S-5, Q-4).

## 7. Data examples and invariants

**`quantize-beat`** (C-4's five rows, then three more):

| beat | grid | amount | result |
|---|---|---|---|
| 12.10 | 0.25 | 1.0 | 12.0 |
| 12.13 | 0.25 | 1.0 | 12.25 |
| 12.10 | 0.25 | 0.5 | 12.05 |
| 0.05 | 1.0 | 1.0 | 0.0 |
| 3.9 | 4.0 | 1.0 | 4.0 |
| 12.125 | 0.25 | 1.0 | 12.25 (a half goes up, as `snap`) |
| 0.4 | ⅓ (1/8T) | 1.0 | 0.3333333333333333 |
| 12.10 | 0.25 | 0.0 | 12.1 |

**`quantize-span`.** Grid 0.25 and amount 1 unless given. "The next line" is the first grid line after start′; a value within 1e-9 of a line counts as on it.

| [start end] | Start | End | result | why |
|---|---|---|---|---|
| [12.10 13.04] | ✓ | | [12.00 12.94] | the length is kept: the item's duration stays the same double |
| [12.10 13.04] | | ✓ | [12.10 13.00] | the start is kept |
| [12.10 13.04] | ✓ | ✓ | [12.00 13.00] | each edge goes to its own line |
| [12.00 12.10] | | ✓ | [12.00 12.25] | an end that would round onto or before start′ goes to the next line |
| [12.05 12.10], grid 1.0 | ✓ | ✓ | [12.00 13.00] | the same rule on a coarse grid |
| [12.00 12.10], amount 0.5 | | ✓ | [12.00 12.175] | halfway to the next line |
| [3.90 7.90], grid 1.0, amount 0.5 | ✓ | ✓ | [3.95 7.95] | |
| [0.05 0.30], grid 1.0 | ✓ | | [0.00 0.25] | the line at 0 |

**"Quantize End" on a clip** means where its light stops. The document keeps a length, and an end is start + `:timeline/duration` (`clip-end`, `timeline/model.clj:207`). So Quantize End sets the duration to end′ − start′, and the content isn't stretched (as with `trim-end`). A clip that ended by decaying lasts to the grid line, which is why End is off by default.

**"Quantize Start" moves the clip; it doesn't trim it.** Its `:timeline/offset` (C-2) and length are kept and its children move with it, so the light plays from its own beginning at the new start. A trim would cut the attack when the start moves later, and would need a negative offset when it moves earlier. **The edge that is quantized is where the light starts:** the clip's start, or, when its offset is negative (a left edge dragged earlier than the content, 03 Q-T3; the clip draws nothing before its content starts), its origin `start − offset`. The whole clip moves by that edge's delta, so its offset is kept. A press grouped with the clip shares its start only while the offset isn't negative, so a group never mixes the two edges.

**The `:pass` rule (Record Quantization).** With `:pass {:span [s e] :loop? b}`, only starts move, at amount 1, whatever the op's `:amount`, `:starts?` and `:ends?` say: Live's Record Quantization has neither an amount nor ends (19.5). Each start's line q (`grid-line` on the op's grid) decides:
- q inside the pass (`s − 1e-9 ≤ q < e − 1e-9`): the start goes to `max(s, q)`;
- q onto the pass's end or past it (`q ≥ e − 1e-9`), in a loop pass: back one loop length, to `max(s, q − (e − s))`, the next cycle's downbeat when q is the end, if that is before e (a loop shorter than half the grid can't place it, so it stays as played);
- anywhere else (before the pass, or past the end of a pass that isn't a loop): the start stays as played.

`:loop? true` only for a pass that covers the whole loop: it began at the loop's start and ended at its end (`:ended :wrap`, 02 §0, §7.3). A first pass that began inside the loop, and a pass that ended any other way (`:stop`, `:jump`, `:punch-out`, `:paused`), is `:loop? false`. A BLACKOUT ends no pass (the owner, 2026-12-03). Its `:blackout` item quantizes like a clip, wherever it falls: the dark's start goes to its line and its length is kept, so at replay the show goes dark up to half a grid step earlier or later than it did live.

| `:pass` (grid 0.25 unless given) | played start | result | why |
|---|---|---|---|
| `{:span [0 16] :loop? true}` | 12.10 | 12.00 | |
| same | 15.85 | 15.75 | |
| same | 15.90 | 0.00 | its line is the end, the next cycle's downbeat, so it moves back one loop length |
| `{:span [8 16] :loop? true}` | 15.95 | 8.00 | |
| `{:span [16 24.0000000001] :loop? true}` | 23.90 | 16.00 | a line within 1e-9 of the end counts as the end, and the wrap never lands before the pass's start |
| `{:span [0 17.9] :loop? false}`, grid 1.0 | 17.60 | 17.60 | its line, 18, is past the end, so it stays as played |
| `{:span [0.1 8] :loop? false}` | 0.11 | 0.11 | its line, 0, is before the pass, so it stays as played |
| `{:span [18 24] :loop? false}`: the first pass of a loop `[16 24)`, begun inside it, ended by its wrap | 23.90 | 23.90 | its line is the end, and the pass didn't cover the loop, so it stays as played: a loop length back, 16, is outside the pass |

The pass's items, and what the Record Quantization step does to them. The take's step has already put them on their lane, with copies on the main lane, and the op gets both:

```clojure
;; on lane k1 of t-hit, pass 1 of session rec-1, which covered loop [0 16) and ended :wrap;
;; add-take (03 C-3) put their copies p1c v1c p2c v2c on the main lane
[{:id p1 :type :press :role :hit :track-id t-hit :take-id k1 :recorded {:session rec-1 :pass 1}
  :timeline/start 3.92 :timeline/duration 0.30 :press {:src :input}}
 {:id v1 :type :group :track-id t-hit :take-id k1 :recorded {:role :hit :voice :hit :session rec-1 :pass 1 …}
  :timeline/start 3.92 :timeline/duration 0.94 :items [...]}
 {:id p2 :type :press :role :hit :track-id t-hit :take-id k1 :recorded {:session rec-1 :pass 1}
  :timeline/start 15.90 :timeline/duration 0.20 :press {:src :input}}        ; a mark: never cut
 {:id v2 :type :group :track-id t-hit :take-id k1 :recorded {:role :hit :voice :hit :session rec-1 :pass 1 …}
  :timeline/start 15.90 :timeline/duration 0.10 :items [...]}]               ; cut at the pass's end; it goes on in pass 2
;; The step after the take's (Q-1), dispatched by :recording/pass-ended:
;; {:op :quantize :clip-ids #{p1 v1 p2 v2 p1c v1c p2c v2c} :grid 0.25 :amount 1.0
;;  :starts? true :ends? false :pass {:span [0.0 16.0] :loop? true}}, labelled "Record Quantization"
;; → p1, v1 and their copies start at 4.0; p2, v2 and their copies at 0.0. Durations stay the same doubles.
```

**Groups (a press and the clip it started).** An item's role is a press's `:role`, or a clip's `[:recorded :role]`; an item with neither has no group. So a recorded BLACKOUT (`{:type :blackout :timeline/start on :timeline/duration (off − on) :recorded {:session :pass}}`, 02 §0), which has neither, is in no group. A clip's `[:recorded :voice]` (`:hit :accent :flash :bed`) doesn't count, so a bed clip's role is `:vibe`, the role of the VIBE change that started it. Items share a group when they have the same `:track-id`, the same `:take-id` (or neither has one), the same `:timeline/start` (`==`), the same role, and the same `[:recorded :session]` and `[:recorded :pass]`. Press items carry `:recorded {:session :pass}` too (02 §0). The pass matters in overdub: a main lane holds copies from several passes, so without it a press from pass 2 and a clip from pass 3 that quantize to the same start would join. Within one pass they can: two HIT presses a flam apart, with their clips, land on one line and are one group from then on. That is accepted, since they now play at one beat (§9 has the pair id that would keep them apart). The fixture below is on grid 0.25:

```clojure
{:editor-type :timeline
 :tracks [{:id :t-hit :type :track :takes [{:id :k1 :name "Take 1" :spans [[8.0 16.0]]}]}
          {:id :t2 :type :track}]
 :items [{:id :v7 :type :group :track-id :t-hit :take-id :k1 :target :zone/a
          :recorded {:role :hit :voice :hit :cell [2 0] :session :s1 :pass 1 :allow-audience? false}
          :timeline/start 12.1 :timeline/duration 0.94
          :items [{:id :n1 :type :preset :preset-id :circle :timeline/start 12.1 :timeline/duration 0.5}]}
         {:id :p7 :type :press :role :hit :track-id :t-hit :take-id :k1 :recorded {:session :s1 :pass 1}
          :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
         ;; their copies on the main lane, as add-take makes them: fresh ids, no :take-id, a :take/source
         {:id :v7c :type :group :track-id :t-hit :target :zone/a :take/source {:take-id :k1 :item-id :v7}
          :recorded {:role :hit :voice :hit :cell [2 0] :session :s1 :pass 1 :allow-audience? false}
          :timeline/start 12.1 :timeline/duration 0.94
          :items [{:id :n1c :type :preset :preset-id :circle :timeline/start 12.1 :timeline/duration 0.5}]}
         {:id :p7c :type :press :role :hit :track-id :t-hit :take/source {:take-id :k1 :item-id :p7}
          :recorded {:session :s1 :pass 1} :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
         ;; hand-made, with the offset a left-edge drag leaves (Q-T3)
         {:id :m1 :type :preset :preset-id :circle :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0
          :timeline/offset 2.0}]}
;; rows that name :m2, :p9c, :b2, :c1, :bk or :a1 add that item to it
```

| given ids | also moved | why |
|---|---|---|
| `#{:v7c}` | `:p7c` | same track, main lane, start 12.1, role `:hit`, session `:s1`, pass 1 |
| `#{:p7}` | `:v7` | both on lane `:k1`; the main-lane copies don't move |
| `#{:m1}` | none | it has no role |
| `#{:v7c}`, after `:p7c` was moved by hand to 12.2 | none | their starts differ |
| `#{:v7c}`, with an ACCENT press at 12.1 on `:t-hit` | none | the press's role is `:accent` |
| `#{:v7c}`, with a HIT press `:p9c` at 12.1 on `:t-hit`'s main lane, `:recorded {:session :s1 :pass 2}` | `:p7c` only | `:p9c` is from pass 2 and `:v7c` from pass 1: same start, track, lane and role, but another pass |
| `#{:b2}`, a bed clip (`:recorded {:role :vibe :voice :bed …}`), with `:c1`, the VIBE change that started it, on the same track, lane, start, session and pass | `:c1` | a bed clip's role is its change's, `:vibe`: at 10.2 both move to 10.25 together (02 §7.2) |

**The op on that fixture** (`:op :quantize`, amount 1.0 unless given):

| op | what changes |
|---|---|
| `:clip-ids #{:v7c} :grid 0.25 :starts? true` | `:v7c` becomes [12.0 12.94), its duration the same 0.94, and its child `:n1c` starts at 12.0; its target `:zone/a` (a keyword in normal form, `routing/targets.clj:10`, `:25`) and `:take/source` are kept. `:p7c` becomes [12.0 12.39). `:v7`, `:p7` and `:m1` don't change |
| `:clip-ids #{:p7} :grid 0.25 :starts? true` | `:p7` and `:v7` (lane `:k1`) start at 12.0, and so does `:n1`; `:v7c` and `:p7c` don't change |
| `:clip-ids #{:v7 :p7c} :grid 0.25 :starts? true`: a lane item and a main-lane one | all four start at 12.0: each brings its own lane's partner, `:p7` and `:v7c` |
| `:clip-ids #{:m1} :grid 4.0 :starts? true` | `:m1` becomes [4.0 8.0), its offset 2.0 kept |
| `:clip-ids #{:m1} :grid 1.0 :starts? true`, with `:m1` dragged earlier: `[2.4 7.9)`, offset −1.6, so its content starts at 4.0 | the edge quantized is its origin 4.0, already on a line: nothing moves, and the cue comes back identical (Q-T3) |
| `:clip-ids #{:m1} :grid 1.0 :amount 0.5 :starts? true :ends? true` | `:m1` becomes [3.95 7.95) |
| `:clip-ids #{:m1 :m2} :grid 1.0 :starts? true`, with `:m2` [4.05 5.05) on `:t2` | both start at 4.0 and overlap; both stay (invariant 2) |
| `:clip-ids #{:p7c} :grid 0.25 :ends? true` | `:p7c` becomes [12.1 12.5) and `:v7c` [12.1 13.0): each gets its own end |
| `:clip-ids #{:bk} :grid 0.25 :starts? true :ends? true`, with a recorded BLACKOUT `{:id :bk :type :blackout :track-id :t-hit :timeline/start 12.1 :timeline/duration 2.0 :recorded {:session :s1 :pass 1}}` on the main lane | `:bk` becomes [12.0 14.0), as a clip would. It is in no group: `:v7c` and `:p7c` share its start, track, lane, session and pass but don't move, and `#{:v7c}` doesn't move `:bk` |
| `#{:a1}`, Start and End on, with `{:id :a1 :type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [4.0 0.5]] :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0}` | nothing: automation never moves (C-4, 04 §7.8) |
| `#{:zz}`; `#{:n1}` (a child); grid 0 or −1; Start and End both off; `#{:v7c}` at amount 0 with Start and End on; `#{:v7c}` again after the first row | the cue comes back identical, so there is no undo step |

**Settings and the handler:**

| input | result |
|---|---|
| no `:quantize` prefs yet | `{:grid :current :amount 1.0 :starts? true :ends? false :record nil}` |
| `:timeline/set-quantize {:amount 1.7}`, or `{:amount -0.2}` | `:amount 1.0`, or `0.0` |
| `{:grid 0.5}`, `{:grid :current}`, or `{:grid 0}` | `:grid 0.5`, `:current`, or `:current` |
| `{:record 0.25}`, or `{:record 0}` | `:record 0.25`, or `nil` (Off) |
| selection `#{:v7c}`, default prefs, snap `{:enabled? false :value 0.5}` → `:timeline/quantize-selection` | op `{:op :quantize :clip-ids #{:v7c} :grid 0.5 :amount 1.0 :starts? true :ends? false}`. The op always carries the grid in beats; the handler turns `:current` into the snap value, even with the magnet off. `:v7c` and `:p7c` move to 12.0, as one undo step labelled "Quantize Clip" |
| the same, through `:timeline/apply-quantize-settings` with no `:show-id`, the editor open on the show | the same op and step, and `[:ui :dialogs :quantize-settings :open?]` false |
| an empty selection → `:timeline/quantize-selection`; Apply with no editor open | the state comes back identical, with no step (§9) |

**Quantize while a pass records** edits the document as at any time: nothing here waits for the pass. The pass writes its take afterwards over whatever the main lane holds then (03 C-3). A moved item that no take backs goes to a Kept take. A moved copy no longer matches its source, so it is unbacked too, and a replace keeps it in a Kept take rather than dropping it (03 C-2 "backed", 00 C-3 step 5). The same goes for a ⌘U on the main lane before a later replace pass. Record Quantization itself never meets a hand edit: it runs inline, right after the pass's write (00 §1).

**Invariants** (they become the tests):
1. Only timing changes (S-1). A moved item keeps every key but `:timeline/start` and `:timeline/duration`, and its children keep every key but `:timeline/start`. `:target`, `:track-id`, `:take-id`, `:take/source`, `:timeline/offset` and `:recorded` never change. With End off, or an end that doesn't move, `:timeline/duration` is the same double.
2. Nothing in `:items` is added, removed or reordered (R-4). Items may end up overlapping, and both stay: they both play, and the editor hatches the overlap (`timeline_editor.clj:169-183`).
3. `quantize-span` gives start′ ≥ 0 and end′ > start′. `quantize-items` keeps every duration ≥ `min-clip-length`.
4. A start moves by at most amount × grid ÷ 2 (+1e-9). The one exception is a pass's wrap, which moves it back one loop length first.
5. Without `:pass`: at amount 1.0 each start lands on a grid line (the same double `model/snap` gives), and a second Quantize changes nothing. At amount 0 nothing changes. Both give the cue back identical, so neither is an undo step.
6. Starts keep their order: s1 ≤ s2 gives s1′ ≤ s2′, though the two may meet. A pass's wrap is the exception.
7. A group that starts together before Quantize starts together after it, as the same double.
8. Only the given items and their groups change. A copy on another lane doesn't, a `:blackout` item, which is in no group, moves only when it is given, and an `:automation` item never moves.
9. The loop brace and `:timeline/length` never move. A show that now ends earlier fits its switched-on loop inside, as after any edit (`loop-inside`, `timeline/model.clj:739`), and Undo restores both.
10. With `:pass`, only starts move, and each lands in [s, e) or stays as played. Only a pass that covers the whole loop (`:loop? true`) moves a start back one loop length. A second run changes nothing when s and e are on the grid.

## 8. Tests (named test vars and their fixtures)

**Q1:**
- `test/laser_show/timeline/quantize_test.clj` (**NEW**):
  - `quantize-beat-examples-test`, `quantize-span-examples-test` and `pass-rule-examples-test`: §7's tables, compared to 1e-9, except at amount 1.0, which is compared exactly.
  - `grid-line-is-snap-test`: on 10 000 seeded (beat, grid) pairs, `grid-line` equals today's formula, `(* (Math/round (/ b g)) g)`, written into the test as its oracle, and `model/snap` with `{:enabled? true :value g}` equals `grid-line`. The grids are `grid-choices`, the toolbar's and the probe's values.
  - `quantize-span-properties-test`: invariants 3 (its `quantize-span` half), 4, 5, 6 and 10 on 1 000 random spans per seed, a quarter of them with a `:pass` of random span on a random grid. Seeds come from `(walk/seeds "QUANTIZE_FUZZ" [1 2 3])`. A failure prints `QUANTIZE_FUZZ_SEED=<n>` and its case, one span and its opts. Before merging, a hand sweep runs `QUANTIZE_FUZZ_SEEDS=200`.
  - `settings-test`: `normalize-settings` and `resolve-grid`.
- `test/laser_show/timeline/model_test.clj` (existing; its `op-cue`- and `clip`-style fixtures, `:310`, `:316`). The §7 fixture puts `:takes` on `:t-hit`, so T1's normalizing keeps `:take-id`.
  - `quantize-op-examples-test`, `quantize-moves-groups-test` and `quantize-items-pass-test`: §7's tables and the pass EDN, durations compared with `=` where §7 says they are kept.
  - `quantize-changes-only-timing-test`: invariants 1, 2, 3 (its `quantize-items` half), 7 and 8 on seeded cues (the `QUANTIZE_FUZZ` seeds) with press and clip pairs from two passes on two lanes, `:blackout` and `:automation` items among them. A failure's items are cut down with `walk/shrink`.
  - `op-label-test` (`:413`) gains "Quantize Clip", "Quantize 3 Clips" and "Record Quantization".
  - `random-op` (`:379`) gains a `:quantize` case, so `apply-op-output-is-normalized-test` (`:401`) covers the op.
- `test/laser_show/events/timeline_handlers_test.clj` (existing; `show-state` `:21`, `run` `:29`):
  - `quantize-selection-test`: §7's handler rows.
  - `quantize-is-one-undo-step-test`: through `events/handle-event-pipeline`, as `drop-is-one-undo-step-test` (`:761`) does. One entry, "Quantize Clip"; `:edit/undo` gives the items back.
  - `set-quantize-is-session-state-test`: §7's settings rows. `history/document-roots-identical?` holds, so there is no undo step and nothing is unsaved. `(build-initial-state)`'s `[:ui :timeline-prefs :quantize]` equals `(quantize/normalize-settings nil)`.
  - `quantize-goes-through-the-show-lock-test`: with `[:ui :show-lock? true]`, through `events/handle-event-pipeline` (its innermost wrapper is `show-lock/wrap-show-lock`, `events/core.clj:953-954`), the op applies and `:edit/undo` is refused, as for a move (S-5).
  - `addressed-events` (`:381`) gains `:timeline/quantize-selection` and `:timeline/apply-quantize-settings`, so `edits-never-create-a-show-test` (`:413`) and `no-handler-touches-cue-chains-test` (`:427`) cover them.
- `persistent_test`, `history_test` and `migration_test` stay green with the dead keys gone.

**Q2**, in `test/laser_show/ui_test/timeline_editor_test.clj`. Fixtures: `with-toolkit` and `with-app` (`:24-25`) and `open-timeline!` (`:62`). Each test makes a clip at 1.1 with snap off: `:timeline/set-snap {:enabled? false}`, then `:timeline/add-preset-to-track {:item-id :square :start 1.1}`, which also selects it (`events/handlers/timeline.clj:329-345`); `clip-start` (`:206`) reads its start. Chords are pushed with `KeyCode/SHORTCUT`, never CONTROL (AGENTS.md). Menu items aren't nodes, so a test finds one by id in the MenuButton's `.getItems` and fires it, as `test/laser_show/ui_test/menu_bar_test.clj:27-32` finds File's items.
- `^:os-specific shortcut-u-quantizes-the-selection-test`: focus `#timeline-canvas`, push SHORTCUT+U, and `ui/wait-for!` a start of 1.0. The current grid is the snap value 0.25, even with the magnet off. The undo label is "Quantize Clip", and the canvas still claims no `:u`.
- `^:os-specific shortcut-shift-u-opens-quantize-settings-test`: SHORTCUT+SHIFT+U shows the window "Quantize Settings", whose modality is NONE.
- `quantize-settings-dialog-test`: open it from `timeline-quantize-settings`. Pick `"1.0"` (1/4) in `#quantize-grid` (`ui/select!` matches an item's `str`, `test/laser_show/ui_test/testfx.clj:636`), `ui/check!` `#quantize-end` and `ui/slide!` `#quantize-amount` to 0.5 (`:655`, `:673`); the prefs follow each change. `#quantize-apply` gives [1.05 5.05), and the window closes.
- `quantize-menu-needs-a-selection-test`: `timeline-quantize` is disabled after `:timeline/clear-selection`, and enabled again after `:timeline/select-items` of the clip.
- `test/laser_show/views/components/shortcuts_test.clj`: `mac-and-other-text-test` (`:7`) gains "⇧⌘U" and "Ctrl+Shift+U".

**Q3:** `^:os-specific clip-menu-selects-then-quantizes-test`, `^:os-specific clip-menu-keeps-the-selection-it-is-in-test` and `no-menu-off-a-clip-test`, in the same namespace. They fire a press, the menu request and a release at the clip, as `fire-at-row!` does on a list row (`test/laser_show/ui_test/cue_chain_list_test.clj:274-299`), at `first-track-y` (`timeline_editor_test.clj:210-213`) and the clip's beat at 50 px a beat; the clip is selected before the menu shows (B1). The first asks once with the secondary button and once with a Control-held primary press, macOS's right click; after each, `[:history :transaction]` is nil, as `timeline-click-leaves-no-open-undo-transaction` (`:194`) checks.

**Q4:** `record-quantization-menu-sets-the-pref-test` (the Quantize menu's radio items set `[:ui :timeline-prefs :quantize :record]`, Off sets nil), plus 02's `laser-show.timeline.recording-test/record-quantization-keeps-groups-test` with Record Quantization on.

No frame contact sheet is needed: nothing in `animation/`, `routing/` or `services/` changes. The command runs once per keypress on the event thread and adds no per-tick work (R-7).

## 9. Out of scope / alternatives considered

- **Swing:** out. Live's Quantize has none (manual 11.2.7); its swing comes from grooves, a separate feature. **Mixed grids** ("1/8 + 1/8T"): later (Q-5). **Triplets:** in, because Live offers them ("including triplets", 11.2.7) and they are just numbers to `grid-line`. The toolbar's snap combo stays without them.
- **Quantize trims the start**, so the content stays put and the offset changes: rejected (§7).
- **A stored link from a clip to its press:** rejected for now. Every copy (`add-take`, comps, duplicates) would have to remap it, whereas the group rule needs only the keys PR-R writes (C-2, 02 §0) and R-2.
- **A pair id in `:recorded`** (02a's `:cause` seq, which copies keep as it is, so nothing remaps it): it would keep two presses on one line apart, and keep a moved press with its clip. Not taken: it is one more C-2 key for PR-R, PR-T and PR-P to carry, for a case that only joins items that play at one beat.
- **⌘U as a window-wide menu accelerator:** rejected. The chord would then have two handlers. `on-key` is how ⌘D and ⌘A work.
- **A settings dialog whose changes count only when you press Quantize** (Live 11's dialog, manual 10.4.7): rejected in favour of live settings, as Live 12's Quantize tool keeps them (11.1: its parameter changes aren't undo steps). That way the settings can be changed without quantizing anything.
- **An application-modal Quantize Settings window** (as first written): rejected. While it is open it would block the main window and the keyboard's bindings, BLACKOUT's among them (§1).
- **⌘U with nothing selected quantizes everything,** as a Live Transformation acts on the whole clip loop when nothing is selected (11.1): rejected. Here "everything" is the whole show, and moving all of it by accident is costly.
- **Record Quantization inside the pass's own step** (C-4 as first written: PR-R runs `model/quantize-items` on a pass before `add-take`): rejected by Q-1 (2026-12-03). One Undo would then take away the whole take, and the timing as you played it would never be kept.
- **Replace or refactor:** refactor in place. `model.clj` gains one op case and two functions, and `snap`'s rounding moves into `quantize/grid-line` with its results unchanged.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| Q1 | `performance-recording/q1` | `timeline/quantize.clj`; the `:quantize` case, `with-partners`, `quantize-items` and `snap` in `timeline/model.clj`; the four handlers; `state/domains.clj` | §8 Q1 | none: it can run beside T1, and both only add op cases (keep both in `apply-op*`, `op-types` and `op-label`) |
| Q2 | `performance-recording/q2` | `on-key` and the toolbar menu; `views/dialogs/quantize_settings.clj`; `views/root.clj`; `shortcuts.clj` | §8 Q2 | Q1; before R1 and T2's toolbar edits |
| Q3 | `performance-recording/q3` | `:on-context-menu` in `canvas_interaction.clj`; the timeline's menu | §8 Q3 | Q2 |
| Q4 | `performance-recording/q4` | the Record Quantization submenu in the Quantize menu | §8 Q4 | R1 |

## 11. Contract changes proposed (in 00 §4 and §5 since `87fa1494`, except D's "starts only, at amount 1" and its 1e-9, which this review adds to C-4)

- **A. C-4: where `quantize-items` lives.** In `model`, since it needs `move-clip` and `trim-end` and `apply-op*` calls it; `laser-show.timeline.quantize` keeps the maths with no requires. PR-T found the same cycle for `add-take` (03 §12 A).
- **B. C-4: the op.** `{:op :quantize :clip-ids #{…} :grid <beats> :amount a :starts? b :ends? b}`, plus an optional `:pass {:span [s e] :loop? b}`. The grid is always resolved to beats, never `:current`. The op moves each item's group (00 D-1) and never an `:automation` item. Its labels are "Quantize n Clips", or "Record Quantization" with `:pass`.
- **C. R-3: Record Quantization is its own undo step** (Q-1): "record quantization is an independent step in Live's Undo history … using the Edit menu's Undo command would undo only the quantization and leave your recording otherwise intact" (19.5). PR-R writes the take as played, then, in the same turn, `:dispatch`es the op with `:pass` on the pass's new items, lane items and their main-lane copies; `:dispatch` runs inline, as its own pipeline turn (`events/core.clj:186-192`, `:262-265`).
- **D. C-4: the pass rule** (§7): starts only, at amount 1; a line onto the end wraps back one loop length in a loop pass and otherwise stays as played, with 1e-9 at the end. PR-R gives `:span` and `:loop?`, true only for a pass that covered the whole loop.
- **E. C-6: names.** `:timeline/quantize-selection`, `:timeline/open-quantize-settings`, `:timeline/apply-quantize-settings`, `[:ui :dialogs :quantize-settings]`, and the session pref `[:ui :timeline-prefs :quantize]` with `:record`, never saved.
- **F. R-2 is exact.** A voice clip's `:timeline/start` is the same double as its press item's, its `[:recorded :role]` is the press's `:role` (`:vibe` for a bed), and both carry the same `[:recorded :session]` and `[:recorded :pass]`. Groups depend on all three.
- **G. A fact for 00 §1 and PR-R.** `:timeline/apply-op` ignores an event's own `:history/description` (probe 1), so "Record Take 3" comes from `op-label` or the pass handler's effects. Q1 fixes the docstring (00 §8 F-2).

## 12. Requirements on other plans

- **PR-R (02):**
  - Keep F, the session and pass on press items included.
  - Read `[:ui :timeline-prefs :quantize :record]` once, when Record starts, and use it for all of that recording's passes. Live: "the Record Quantization setting cannot be changed mid-recording".
  - Right after each take's step, dispatch `{:op :quantize :clip-ids … :grid g :amount 1.0 :starts? true :ends? false :pass {:span [s e] :loop? b}}` on the pass's own lane items and their main-lane copies (§11 C), as 02 §7.2 does. `:loop? true` only for a pass that covers the whole loop; any other pass is `:loop? false`, so its last items never wrap.
  - Whether the recording overlay (02 §4) draws quantized starts is PR-R's call; `quantize/quantize-span` is pure.
  - The Record Quantization chooser is in Q4's Quantize menu, not Record ▸ (02 §9).
- **PR-T (03):**
  - Copies keep `:timeline/start`, `:role` and `:recorded` exactly, its session and pass included, as C-3 says, so a press and its clip stay one group on the main lane. A split's second half starts elsewhere and leaves its group, which is right.
  - Lane items are top-level items, so they can be selected (`prune-selection`, `events/handlers/timeline.clj:132`, keeps them).
  - T1 step 7 widens move, nudge, duplicate and delete with `model/with-partners` (Q-T7); it takes the cue's `:items` and returns a set of ids.
  - C-3 step 5 counts a main-lane copy as backed whenever its source is still on its take, even after a Quantize, a nudge or a trim moved it. So a later replace pass drops that edit, for good while the show lock is on (§7). Either count a copy as backed only while its timing equals its source's, or say in C-3 that a replace keeps no edit made to the main lane's copies.
  - Put T2's clip commands (Split, Copy to Main Lane) in Q3's clip menu. Whichever plan lands first builds `:on-context-menu`.
- **PR-P (04):** replay reads a press item's start, quantized or not, so nothing is needed for that. P1.4 extends `with-partners` to FX items as 04 §7.8 says: an FX item's role is `:flash` for `:by :flash` and `:vibe` for `:by :set`; it joins a press of that role with the same start, session and pass on any track, when both are on main lanes or both on take lanes. `quantize-items` already leaves `:automation` items alone, so P2.1's `quantize-never-moves-automation-test` passes on arrival.

## 13. Questions for the owner (answered 2026-12-03)

All five took the recommended answer, under the zones plan's rule that an unanswered question takes its recommendation (`plans/2026-11-19-zones/10-questions.md:5`). The plan is written to those answers.

1. **Q-1. Record Quantization and Undo** (§11 C): **its own undo step after the take, as in Live.** Not as part of the pass's one step (§9).
2. **Q-2. Where Quantize's settings live:** **for the session, like snap,** so this plan adds no saved key. Not saved with each project at `[:config :timeline :quantize]`, which would need a `persistent_test` round trip and an entry in `state/history.clj:59-61`.
3. **Q-3. A right-click menu on clips:** **Q3 builds it,** with Quantize, Quantize Settings… and Delete; PR-T adds Split there. Not "⌘U, ⌘⇧U and the toolbar menu only".
4. **Q-4. Quantize while the show lock is on:** **allowed, like every clip edit; its Undo waits for the unlock** (S-5 unchanged). Refusing it would need a reason under S-5, and it would be the only clip edit the lock refuses.
5. **Q-5. Mixed grids (1/8 + 1/8T) and swing:** **later.** Mixed grids would send each start to the nearest line of either grid.

## 14. Phases

- **Q1 · Quantize in the document** (~1 d). Contents: the NEW namespace, the op, `with-partners`, `quantize-items`, `snap`'s rounding, the four handlers, the prefs default and the dead keys. Done when §8's Q1 tests pass (`clj -M:<platform>:test -n laser-show.timeline.quantize-test`, then `-n laser-show.timeline.model-test` and `-n laser-show.events.timeline-handlers-test`), the 200-seed `QUANTIZE_FUZZ` sweep passes, kondo is clean, and `persistent_test` and `history_test` are green.
- **Q2 · The command in the editor** (~1 d): ⌘U, ⌘⇧U, the toolbar's Quantize menu and the Quantize Settings window. Done when §8's Q2 UI tests pass headless, along with `shortcuts-test`.
- **Q3 · The clip menu** (~1 d; Q-3 answered yes). Done when §8's Q3 tests pass headless and the reflection check is clean. They are `^:os-specific`, so CI runs them on every OS.
- **Q4 · Record Quantization's chooser** (~¼ d, after R1). Done when `record-quantization-menu-sets-the-pref-test` and 02's `record-quantization-keeps-groups-test` with Record Quantization on both pass.
