# Performance recording, PR-Q: Quantize

**Status:** Ready (2026-12-03: the owner answered §13)   **Last verified against:** `426648c2`
**Depends on:** none (it reads C-2's keys, which PR-R and PR-T write later)   **Supersedes:** none   **Related findings:** improvement review 02 #21 and M6 (`plans/2026-11-07-improvement-review/02-events-state.md:160`, `:294`: `:cue-queue` is dead)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md` in this folder. Ids in the examples are short names, as in 00.

## Start here

- **One contract item couldn't work as first written** (`d22c700a`; 00 §4 C-4 now says what this plan does). C-4 puts `quantize-items` in a NEW `laser-show.timeline.quantize`, which `apply-op*` (`timeline/model.clj:658`) must call. But quantizing an item needs `move-clip` (`:248`, which also moves a group clip's children) and `trim-end` (`:267`, the shortest clip), and both are in `model.clj`. The two namespaces would require each other. So this plan keeps the beat math, the grids and the settings in the new namespace, which requires nothing, and puts `quantize-items` and the op in `model.clj` (§11 A). C-3's `takes/add-take` has the same cycle if `apply-op*` calls it (PR-T).
- **What you get:** select clips (and presses) in a show and press ⌘U. Each start moves to the nearest grid line, by the Amount. ⌘⇧U opens Quantize Settings: the grid (the toolbar's snap value, or 1 bar … 1/32, with 1/8T and 1/16T), Start and/or End, and Amount 0–100 %. Record Quantization runs the same op on each pass right after the pass is written, as an undo step of its own (PR-R dispatches it).
- **Decided here, and answered by the owner (2026-12-03, §13):**
  - Triplets are in; swing and mixed grids come later (Q-5).
  - Record Quantization is its own undo step after the take (Q-1).
  - The settings last for the session, like snap (Q-2).
  - Q3 builds the clip menu (Q-3).
  - Quantize goes through the show lock, as any clip edit (Q-4).
  - A press item moves with the clip it started (00 D-1: "Quantize moves them with their clips").
  - The two dead quantization keys are deleted (§1).
- **Next is Q1** (§14). Read 00 §4 (C-2, C-4) and §7 here first.

## 1. Current behaviour (file:line)

- **Snap** rounds a beat to the nearest multiple of `:value` when `:enabled?` (`model/snap`, `timeline/model.clj:228-233`; a half goes up, probe 2). Its prefs are session state at `[:ui :timeline-prefs :snap]` (`state/domains.clj:223-228`, default 0.25 beats, labelled "1/16"). They are read by `snap-opts` (`events/handlers/timeline.clj:90`) and set by `:timeline/set-snap` (`:99`) from the toolbar's magnet and combo (`views/components/visual_editors/timeline_editor.clj:755-767`). The combo's choices are `bar-snap-options` (`:574`): 1 bar … 1/64, with no triplets. The prefs are never saved and survive New and Open (`reset-session`, `state/persistent.clj:313-332`, leaves `[:ui :timeline-prefs]` alone).
- **Snap only shapes a drag.** `move-clips` snaps the anchor and moves the other clips by the same delta (`timeline/model.clj:539-560`, `:545-551`). `trim-start` and `trim-end` (`:259`, `:267`) snap one edge. Nothing gives each item its own delta to the grid.
- **Edits are ops:** `apply-op*` (`:658`), `op-types` (`:718`), `apply-op` (`:802`), `op-label` (`:819`). `apply-op-to-state` and `op-effects` (`events/handlers/timeline.clj:141`, `:155`) make one undo step, labelled by `op-label`. That label always wins over an event's own `:history/description`: `record` (`events/handlers/history.clj:434`) prefers the effects' label, and probe 1 got "Move Clip" for an event labelled "Custom Label". `handle-apply-op`'s docstring (`events/handlers/timeline.clj:163-165`) says the opposite.
- **Selection** is per show: `[:ui :timeline-editor id :selection]`, a set of top-level item ids (`:59`, `:176`, `prune-selection` `:132`). `:timeline/delete-selection` (`:200`) reads it from state.
- **Keys:** the lane canvas's `on-key` (`timeline_editor.clj:418-458`) runs while the canvas has focus. It handles Space, Escape, Delete, Left and Right, ⌘A, and ⌘D, which builds its op from the props' selection (`:434-438`). Chords aren't claimed (`:969`; `test/laser_show/ui_test/timeline_editor_test.clj:113`), and the trigger filter passes any key held with Ctrl or ⌘ (`input/keyboard.clj:51-52`). The editor's window adds Space and undo/redo (`views/dialogs/timeline_cue_editor.clj:139-169`, `views/dialogs/common.clj:77-110`). Nothing in the app uses U, and the main window's menus (`views/components/title_bar.clj:101-144`) aren't in this window.
- **No clip context menu.** `on-press` takes the primary button only (`timeline_editor.clj:369-370`). The editor's only menu is the track header's, hosted on a Label because only Controls take `:context-menu` (`views/components/visual_editors/timeline/header.clj:51-83`, `:186`).
- **Group clips:** their children keep absolute windows (`timeline/playback.clj:46-47`, decision D5). `move-clip` shifts them (`shift-nested-starts`, `timeline/model.clj:235`); `trim-end` leaves them alone.
- **Show lock:** `:timeline/apply-op` isn't refused, but undo is (`events/show_lock.clj:34-108`).
- **Dead keys:** `[:timing :quantization]` (`state/domains.clj:50-51`, `:beat`) and `[:playback :cue-queue]` (`:71-72`, `[]`) are read nowhere (grep of `src/`, `test/` and `docs/`). Neither is saved (`state/persistent.clj:73` saves only `[:timing :bpm]`) or undone (`state/history.clj:82` keeps only `:bpm`). The vibe plan left them alone and rejected quantizing a press live (`plans/2026-11-18-vibe-mode/00-overview.md@f4139d43`, lines 410 and 415).

**Probe** `plans/2026-12-02-performance-recording/probes/pr-q_facts.clj` (run with `clj -M:mac-arm -i <file>` at `426648c2`):
1. the undo label (above);
2. `snap` gives 12.125 @ 0.25 → 12.25, and 0.7 @ ⅓ → 0.6666666666666666, which snaps to itself again;
3. `a + (q − a) = q` held for all 100 000 random (beat, grid) pairs tried;
4. the dead keys' defaults are `:beat` and `[]`.

**What Live does, checked in its manual** (00 §2's Quantize and Record Quantization rows):
- ⌘U quantizes the selected notes with the Quantize tool's settings, and ⌘⇧U opens those settings (10.5.11, https://www.ableton.com/en/manual/editing-midi/).
- The settings: the current grid or a value, "including triplets"; start, end or both, where "quantizing the note end will stretch the note"; and an Amount. There is no swing (11.2.7, https://www.ableton.com/en/live-manual/12/midi-tools/).
- Record Quantization picks a subdivision, can't change mid-recording, and is its own undo step (19.5, https://www.ableton.com/en/live-manual/12/recording-new-clips/).
- Live 11 used a dialog instead (10.4.7, https://www.ableton.com/en/live-manual/11/editing-midi-notes-and-velocities/).

## 2. Root cause

No command gives each item its own delta to its nearest grid line: snap only shapes the drag in progress. There is also nowhere to keep quantize settings, so Record Quantization has nothing to read.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `model/snap` (`timeline/model.clj:228`) | its rounding moves into `quantize/grid-line`, so "current grid" rounds exactly as a drag does |
| `model/move-clip` (`:248`) | moves a start: nested starts follow, and nothing goes below 0 |
| `model/trim-end` (`:267`), `min-clip-length` (`:195`) | moves an end, leaving at least 1/16 beat |
| `top-level-clips`, `apply-op*`, `op-types`, `n-clips`, `op-label` (`:522`, `:658`, `:718`, `:816`, `:819`) | the `:quantize` op |
| `apply-op-to-state`, `op-effects`, `view-get`, `prefs-get`, `snap-opts` (`events/handlers/timeline.clj:141`, `:155`, `:66`, `:72`, `:90`) | the handlers: one undo step, with prefs and selection read from state |
| `handle-delete-selection` (`:200`) | the pattern: the event names the show, and the handler reads the selection (no stale props) |
| `on-key` (`timeline_editor.clj:418`) | ⌘U and ⌘⇧U, next to ⌘D |
| `common/dialog-stage` (`views/dialogs/common.clj:116`), application-modal as in `views/dialogs/confirm.clj:106`; `:ui/open-dialog`, `:ui/close-dialog` (`events/handlers/ui.clj:30`, `:44`); `:fx/event` placeholders (`events/core.clj:867-890`) | Quantize Settings |
| `shortcuts/shortcut-text` (`views/components/shortcuts.clj:12`) | "⌘U" or "Ctrl+U" in the menus |
| `gesture/start`'s `:press-select` (`views/components/visual_editors/timeline/gesture.clj:55-59`), `layout/hit-test` (`timeline/layout.clj:366`), the list's select-before-the-menu fix (`views/components/list.clj:327-364`, follow-up B1) | the clip menu (Q3) |
| `walk/seeds`, `walk/shrink` (`test/laser_show/test_support/walk.clj:14`, `:34`) | the property test |
| `wrap-normalize-timelines` → `loop-inside` (`events/handlers/timeline.clj:612`, `timeline/model.clj:739`) | a show that Quantize shortens keeps its loop inside, as after any edit |

**Why the NEW `laser-show.timeline.quantize`:** C-6 names it. It holds everything that doesn't touch an item (the rounding, the span rule, the grids and the settings) and requires nothing, so `model.clj`, the handlers and the views can all use it without a cycle.

## 4. Changes per namespace

- `laser-show.timeline.quantize` (**NEW**, pure, no requires):
  - `grid-choices`: `[{:label "1 bar" :beats 4.0} {:label "1/2" :beats 2.0} {:label "1/4" :beats 1.0} {:label "1/8" :beats 0.5} {:label "1/8T" :beats (/ 1.0 3)} {:label "1/16" :beats 0.25} {:label "1/16T" :beats (/ 1.0 6)} {:label "1/32" :beats 0.125}]`.
  - `default-settings`: `{:grid :current :amount 1.0 :starts? true :ends? false :record nil}`.
  - `normalize-settings [m]` fills in defaults and clamps values (§7). `resolve-grid [grid snap-value]` turns `:current` into the snap value. `grid-label [beats]` gives a choice's label, else `"%.3g"`, as `snap-name` does (`timeline_editor.clj:586`).
  - `grid-line [beat grid]` is the nearest multiple of grid, halves up (`Math/round`). `quantize-beat [beat {:keys [grid amount]}]` is `beat + amount × (grid-line − beat)`, and at amount 1.0 it returns the grid line itself. Probe 3 found the formula exact anyway, but returning the line makes invariant 5 hold by construction.
  - `quantize-span [[start end] {:keys [grid amount starts? ends? pass]}]` gives `[start' end']` by §7's rules, including the `:pass` rule.
- `laser-show.timeline.model` (existing):
  - `snap` (`:228`) rounds through `quantize/grid-line`, so there is one copy of the rule. Its results don't change (`grid-line-is-snap-test`).
  - **NEW** `with-partners [items ids]` returns `ids` plus every item in their groups (§7).
  - **NEW** `quantize-items [items opts]`: for each item, `quantize-span`, then `move-clip` by the start's change and `trim-end` to the new end. Items without timing pass through unchanged.
  - `apply-op*` (`:658`) gains a `:quantize` case. It changes the top-level items in `(with-partners items clip-ids)`. A missing `:starts?` or `:ends?` counts as false; the handlers always send both. A grid that isn't a positive number, or Start and End both off, leaves the cue as it is. `op-types` (`:718`) gains `:quantize`. `op-label` (`:819`) gives "Quantize Clip" or "Quantize n Clips", counting `:clip-ids`, and "Record Quantization" when the op has `:pass`.
- `laser-show.events.handlers.timeline` (existing):
  - `default-prefs` (`:51`) gains `:quantize quantize/default-settings`.
  - **NEW** show handlers in `show-handlers` (`:670`): `handle-quantize-selection` (Q1), `handle-open-quantize-settings` and `handle-apply-quantize-settings` (Q2). **NEW** `handle-set-quantize` in `handle`'s no-show `case` (`:729`).
  - `handle-apply-op`'s docstring (`:163-165`) is corrected: the op's label wins (probe 1).
- `laser-show.state.domains` (existing): the `[:ui :timeline-prefs]` default (`:223`) gains `:quantize`, and its doc, like `subs/timeline-prefs`'s (`subs.clj:281-282`), names it. `[:ui :dialogs]` (`:176`) gains `:quantize-settings {:open? false}`. `[:timing :quantization]` (`:50-51`) and `[:playback :cue-queue]` (`:71-72`) are deleted.
- `views/components/visual_editors/timeline_editor.clj` (Q2):
  - `on-key` (`:418`): ⌘U dispatches `:timeline/quantize-selection`, and ⌘⇧U dispatches `:timeline/open-quantize-settings`. Both are always consumed.
  - **NEW** `timeline-quantize-menu` in `toolbar` (`:674`), a menu button after the snap combo (`:767`) with tooltip "Quantize". Its items are "Quantize (⌘U)" (`timeline-quantize`, disabled with nothing selected) and "Quantize Settings… (⌘⇧U)" (`timeline-quantize-settings`). They show the shortcut as text and register no accelerator, so `on-key` stays the chord's one handler.
  - `editor-body` (`:912-917`) passes the selection count to the toolbar.
- **NEW** `views/dialogs/quantize_settings.clj` (Q2): an application-modal `dialog-stage` that edits the prefs live, as Live 12's Quantize tool does. Controls:
  - `#quantize-grid`, a combo: "Current grid (1/16)" first, then `grid-choices`.
  - `#quantize-start` and `#quantize-end`, check boxes.
  - `#quantize-amount`, a slider from 0 to 100 % with a label.
  - `#quantize-apply` ("Quantize"), disabled when Start and End are both off or the show has nothing selected (`subs/timeline-ui`, `subs.clj:273`), and `#quantize-close`.
  - Each control dispatches `:timeline/set-quantize {k :fx/event}`.
- `views/root.clj` `dialog-registry` (`:236`): add `[:quantize-settings …]` after `:timeline-cue-editor`, so it opens above the editor.
- `views/components/shortcuts.clj` (`:12`): **NEW** Shift option, giving "⌘⇧U" or "Ctrl+Shift+U".
- Q3, `views/components/visual_editors/canvas_interaction.clj` (`:154`): **NEW** opt `:on-context-menu (fn [mx my value drag-info])` returning `{:dispatch … :menu [{:id :text :event :disable?} | :separator]}`. The canvas dispatches `:dispatch` first, then shows a ContextMenu at the request's screen point. Each item dispatches its event map. The interop is type-hinted, so the reflection baseline doesn't rise.
- Q3, in `timeline_editor.clj`: on a clip, **NEW** `on-context-menu` dispatches the selection a primary press makes (`:press-select`: the clip alone, unless it is already selected). Its menu has Quantize, Quantize Settings…, a separator and Delete (`:timeline/delete-selection`). Off a clip there is no menu.
- Q4: the menu gains "Record Quantization ▸", with check items for Off and 1/4 … 1/32 (`grid-choices` minus "1 bar" and "1/2"). Each item dispatches `:timeline/set-quantize {:record v}`.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:ui :timeline-prefs :quantize]` `{:grid :amount :starts? :ends? :record}` | UI state, for the session (survives New and Open, like snap) | `:timeline/set-quantize` | no / no |
| `[:ui :dialogs :quantize-settings]` `{:open? :show-id}` | UI state (New and Open close it, `state/persistent.clj:324`) | `:timeline/open-quantize-settings`, `:timeline/apply-quantize-settings`, `:ui/close-dialog` | no / no |
| item `:timeline/start` and `:timeline/duration`, and nested `:timeline/start`, in `[:chains :shows id :items]` | document | the `:quantize` op, through `apply-op-to-state` | yes / yes |
| `[:timing :quantization]`, `[:playback :cue-queue]` | deleted | — | in no snapshot or file today, so nothing changes for saved shows |

The toolbar reads the prefs through `subs/timeline-prefs` (`subs.clj:280`), which is already passed in (`views/dialogs/timeline_cue_editor.clj:78`). The dialog reads them the same way, plus `subs/dialog-data :quantize-settings`. **Why the dead keys are deleted rather than reused:** `[:timing :quantization]` lives in the clock's domain, its values `:beat :bar :none` aren't grids, and both docs promise quantized triggering of the live light, which the vibe plan rejected because it delays a press by up to a beat. Quantizing what is written doesn't conflict with that rejection: the light still answers the press at once, and only the recorded copy moves.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:timeline/apply-op` with `{:op :quantize …}` | the event exists (`events/handlers/timeline.clj:162`); the op is **NEW** | `:recording/pass-ended`'s `:dispatch`, right after the take's step, when Record Quantization is on (§11 C, PR-R §7.2); tests | yes |
| `:timeline/quantize-selection` `{:show-id}` | **NEW** | `on-key` ⌘U (`timeline_editor.clj:418`); the toolbar menu (after `:767`); the clip menu (Q3) | yes |
| `:timeline/set-quantize` `{:grid :amount :starts? :ends? :record}` | **NEW** (C-6) | the dialog's controls; Q4's items | yes |
| `:timeline/open-quantize-settings` `{:show-id}` | **NEW** | `on-key` ⌘⇧U; the toolbar menu; the clip menu | yes |
| `:timeline/apply-quantize-settings` `{:show-id}` | **NEW**: quantizes that show's selection and closes the dialog | `#quantize-apply` (the dialog's `:show-id`) | yes |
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
| [12.10 13.04] | ✓ | | [12.00 12.94] | the length is kept |
| [12.10 13.04] | | ✓ | [12.10 13.00] | the start is kept |
| [12.10 13.04] | ✓ | ✓ | [12.00 13.00] | each edge goes to its own line |
| [12.00 12.10] | | ✓ | [12.00 12.25] | an end that would round onto or before start′ goes to the next line |
| [12.05 12.10], grid 1.0 | ✓ | ✓ | [12.00 13.00] | the same rule on a coarse grid |
| [12.00 12.10], amount 0.5 | | ✓ | [12.00 12.175] | halfway to the next line |
| [3.90 7.90], grid 1.0, amount 0.5 | ✓ | ✓ | [3.95 7.95] | |
| [0.05 0.30], grid 1.0 | ✓ | | [0.00 0.25] | never before 0 |

**"Quantize End" on a clip** means where its light stops. The document keeps a length, and an end is start + `:timeline/duration` (`clip-end`, `timeline/model.clj:207`). So Quantize End sets the duration to end′ − start′, and the content isn't stretched (as with `trim-end`). A clip that ended by decaying lasts to the grid line, which is why End is off by default.

**"Quantize Start" moves the clip; it doesn't trim it.** Its `:timeline/offset` (C-2) and length are kept and its children move with it, so the light plays from its own beginning at the new start. A trim would cut the attack when the start moves later, and would need a negative offset when it moves earlier.

**The `:pass` rule (Record Quantization).** Start only, amount 1, grid 0.25. `:loop? true` only for a pass that covers the whole loop: it began at the loop's start and ended at its end (`:ended :wrap`, PR-R §0, §12 g). A first pass that began inside the loop, and a pass that ended any other way (`:stop`, `:jump`, `:punch-out`, `:paused`), is `:loop? false`. A BLACKOUT ends no pass (owner, 2026-12-03); its `:blackout` item quantizes like a clip, wherever it falls:

| `:pass` | played start | result | why |
|---|---|---|---|
| `{:span [0 16] :loop? true}` | 12.10 | 12.00 | |
| same | 15.85 | 15.75 | |
| same | 15.90 | 0.00 | it rounds to the end, the next cycle's downbeat, so it moves back one loop length |
| `{:span [8 16] :loop? true}` | 15.95 | 8.00 | |
| `{:span [0 17.9] :loop? false}`, grid 1.0 | 17.60 | 17.60 | it would leave the pass, so it stays as played |
| `{:span [0.1 8] :loop? false}` | 0.11 | 0.11 | it would start before the pass, so it stays as played |
| `{:span [18 24] :loop? false}`: the first pass of a loop `[16 24)`, begun inside it, ended by its wrap | 23.90 | 23.90 | it would round onto the end, and the pass didn't cover the loop, so it stays as played rather than jump to 18 |

The pass's items, and what the Record Quantization step does to them. The take's step has already put them on their lane, with copies on the main lane, and the op gets both:

```clojure
[{:id p1 :type :press :role :hit :track-id t-hit :timeline/start 3.92 :timeline/duration 0.30}
 {:id v1 :type :group :recorded {:role :hit} :track-id t-hit :timeline/start 3.92 :timeline/duration 0.94 :items [...]}
 {:id p2 :type :press :role :hit :track-id t-hit :timeline/start 15.90 :timeline/duration 0.20}
 {:id v2 :type :group :recorded {:role :hit} :track-id t-hit :timeline/start 15.90 :timeline/duration 0.94 :items [...]}]
;; The step after the take's (Q-1), dispatched by :recording/pass-ended, for a pass that wrapped:
;; {:op :quantize :clip-ids #{p1 v1 p2 v2, and their main-lane copies} :grid 0.25 :amount 1.0
;;  :starts? true :ends? false :pass {:span [0.0 16.0] :loop? true}}
;; It runs model/quantize-items on them, labelled "Record Quantization":
;; → p1 and v1 start at 4.0, p2 and v2 at 0.0. Lengths are kept, and the pairs stay together.
```

**Groups (a press and the clip it started).** An item's role is a press's `:role`, or a clip's `[:recorded :role]`; an item with neither has no group. So a recorded BLACKOUT (`{:type :blackout :timeline/start on :timeline/duration (off − on) :recorded {:session :pass}}`, PR-R §0), which has neither, is in no group. A clip's `[:recorded :voice]` (`:hit :accent :flash :bed`) doesn't count, so a bed clip's role is `:vibe`, the role of the VIBE press that started it. Items share a group when they have the same `:track-id`, the same `:take-id` (or neither has one), the same `:timeline/start` (`==`), the same role, and the same `[:recorded :session]` and `[:recorded :pass]`. Press items carry `:recorded {:session :pass}` too (PR-R §0). The pass matters in overdub: a main lane holds copies from several passes, so without it a press from pass 2 and a clip from pass 3 that quantize to the same start would join. The fixture below is on grid 0.25:

```clojure
{:editor-type :timeline
 :tracks [{:id :t-hit :type :track :takes [{:id :k1 :name "Take 1" :spans [[8.0 16.0]]}]}
          {:id :t2 :type :track}]
 :items [{:id :v7 :type :group :track-id :t-hit :take-id :k1 :target :zone/a
          :recorded {:role :hit :voice :hit :cell [2 0] :session :s1 :pass 1 :allow-audience? false}
          :timeline/start 12.1 :timeline/duration 0.94 :timeline/offset 0.0
          :items [{:id :n1 :type :preset :preset-id :circle :timeline/start 12.1 :timeline/duration 0.5}]}
         {:id :p7 :type :press :role :hit :track-id :t-hit :take-id :k1 :recorded {:session :s1 :pass 1}
          :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
         ;; :v7c and :p7c: copies of :v7 and :p7 on the main lane (no :take-id), as add-take makes them
         {:id :m1 :type :preset :preset-id :circle :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0}]}
```

| given ids | also moved | why |
|---|---|---|
| `#{:v7c}` | `:p7c` | same track, main lane, start 12.1, role `:hit`, session `:s1`, pass 1 |
| `#{:p7}` | `:v7` | both on lane `:k1`; the main-lane copies don't move |
| `#{:m1}` | none | it has no role |
| `#{:v7c}`, after `:p7c` was moved by hand to 12.2 | none | their starts differ |
| `#{:v7c}`, with an ACCENT press at 12.1 on `:t-hit` | none | the press's role is `:accent` |
| `#{:v7c}`, with a HIT press `:p9c` at 12.1 on `:t-hit`'s main lane, `:recorded {:session :s1 :pass 2}` | `:p7c` only | `:p9c` is from pass 2 and `:v7c` from pass 1: same start, track, lane and role, but another pass |
| `#{:b2}`, a bed clip (`:recorded {:role :vibe :voice :bed …}`), with `:c1`, the VIBE change press that started it, on the same track, lane, start, session and pass | `:c1` | a bed clip's role is its press's, `:vibe`: both move to 10.25 together (PR-R §7.2) |

**The op on that fixture** (`:op :quantize`, amount 1.0 unless given):

| op | what changes |
|---|---|
| `:clip-ids #{:v7c} :grid 0.25 :starts? true` | `:v7c` becomes [12.0 12.94), and `:n1` inside it starts at 12.0; its offset 0.0 and target `:zone/a` (a target is a keyword in normal form, `routing/targets.clj:10`, `:25`) are kept. `:p7c` becomes [12.0 12.39). `:v7`, `:p7` and `:m1` don't change |
| `:clip-ids #{:p7} :grid 0.25 :starts? true` | `:p7` and `:v7` (lane `:k1`) start at 12.0; `:v7c` and `:p7c` don't change |
| `:clip-ids #{:m1} :grid 4.0 :starts? true` | `:m1` becomes [4.0 8.0) |
| `:clip-ids #{:m1} :grid 1.0 :amount 0.5 :starts? true :ends? true` | `:m1` becomes [3.95 7.95) |
| `:clip-ids #{:p7c} :grid 0.25 :ends? true` | `:p7c` becomes [12.1 12.5) and `:v7c` [12.1 13.0): each gets its own end |
| `:clip-ids #{:bk} :grid 0.25 :starts? true :ends? true`, with a recorded BLACKOUT `{:id :bk :type :blackout :track-id :t-hit :timeline/start 12.1 :timeline/duration 2.0 :recorded {:session :s1 :pass 1}}` on the main lane | `:bk` becomes [12.0 14.0), as a clip would. It is in no group: `:v7c` and `:p7c` share its start, track, lane, session and pass but don't move, and `#{:v7c}` doesn't move `:bk` |
| `#{:zz}`; `#{:n1}` (a child); grid 0 or −1; Start and End both off | the cue comes back identical, so there is no undo step |

**Settings and the handler:**

| input | result |
|---|---|
| no `:quantize` prefs yet | `{:grid :current :amount 1.0 :starts? true :ends? false :record nil}` |
| `:timeline/set-quantize {:amount 1.7}`, or `{:amount -0.2}` | `:amount 1.0`, or `0.0` |
| `{:grid 0.5}`, or `{:grid 0}` | `:grid 0.5`, or `:current` |
| `{:record 0.25}`, or `{:record 0}` | `:record 0.25`, or `nil` (Off) |
| selection `#{:v7c}`, default prefs, snap `{:enabled? false :value 0.5}` → `:timeline/quantize-selection` | op `{:op :quantize :clip-ids #{:v7c} :grid 0.5 :amount 1.0 :starts? true :ends? false}`. The op always carries the grid in beats; the handler turns `:current` into the snap value, even with the magnet off. `:v7c` and `:p7c` move to 12.0, as one undo step labelled "Quantize Clip" |
| an empty selection → `:timeline/quantize-selection` | the state comes back identical, with no step (§9) |

**Invariants** (they become the tests):
1. Only timing changes (S-1). A moved item keeps every key but `:timeline/start` and `:timeline/duration`, and its children keep every key but `:timeline/start`. `:target`, `:track-id`, `:take-id`, `:timeline/offset` and `:recorded` never change.
2. Nothing in `:items` is added, removed or reordered (R-4). Items may end up overlapping, and both stay: they both play, and the editor hatches the overlap (`timeline_editor.clj:169-183`).
3. Starts stay ≥ 0, every duration stays ≥ `min-clip-length`, and every end stays after its start.
4. A start moves by at most amount × grid ÷ 2 (+1e-9). The one exception is a pass's wrap, which moves it back one loop length first.
5. At amount 1.0 each start lands on a grid line (the same double `model/snap` gives), and a second Quantize changes nothing. At amount 0 nothing changes.
6. Starts keep their order: s1 ≤ s2 gives s1′ ≤ s2′, though the two may meet. A pass's wrap is again the exception.
7. A group that starts together before Quantize starts together after it, as the same double.
8. Only the given items and their groups change. A copy on another lane doesn't, and a `:blackout` item, which is in no group, moves only when it is given.
9. The loop brace and `:timeline/length` never move. A show that now ends earlier fits its switched-on loop inside, as after any edit (`loop-inside`, `timeline/model.clj:739`), and Undo restores both.
10. With `:pass`, each start lands inside [s, e) or stays as played. Only a pass that covers the whole loop (`:loop? true`) moves a start back one loop length.

## 8. Tests (named test vars and their fixtures)

**Q1:**
- `test/laser_show/timeline/quantize_test.clj` (**NEW**):
  - `quantize-beat-examples-test`, `quantize-span-examples-test` and `pass-rule-examples-test`: §7's tables, compared to 1e-9, except at amount 1.0, which is compared exactly.
  - `grid-line-is-snap-test`: on 10 000 seeded (beat, grid) pairs, `model/snap` with `{:enabled? true :value g}` equals `grid-line`. The grids are `grid-choices`, the toolbar's and the probe's values.
  - `quantize-span-properties-test`: invariants 3–6 and 10 on 1 000 random spans per seed, with seeds from `(walk/seeds "QUANTIZE_FUZZ" [1 2 3])`. A failure prints `QUANTIZE_FUZZ_SEED=<n>` and the smallest failing input (`walk/shrink`). Before merging, a hand sweep runs `QUANTIZE_FUZZ_SEEDS=200`.
  - `settings-test`: `normalize-settings` and `resolve-grid`.
- `test/laser_show/timeline/model_test.clj` (existing; its `op-cue`- and `clip`-style fixtures, `:310`, `:316`). The §7 fixture puts `:takes` on `:t-hit`, so T1's normalizing keeps `:take-id`.
  - `quantize-op-examples-test`, `quantize-moves-groups-test` and `quantize-items-pass-test`: §7's tables and the pass EDN.
  - `quantize-changes-only-timing-test`: invariants 1, 2, 7 and 8 on seeded cues with press and clip pairs from two passes on two lanes.
  - `op-label-test` (`:413`) gains "Quantize Clip", "Quantize 3 Clips" and "Record Quantization".
  - `random-op` (`:379`) gains a `:quantize` case, so `apply-op-output-is-normalized-test` (`:401`) covers the op.
- `test/laser_show/events/timeline_handlers_test.clj` (existing; `show-state` `:21`, `run` `:29`):
  - `quantize-selection-test`: §7's handler rows.
  - `quantize-is-one-undo-step-test`: through `events/handle-event-pipeline`, as `drop-is-one-undo-step-test` (`:761`) does. One entry, "Quantize Clip"; `:edit/undo` gives the items back.
  - `set-quantize-is-session-state-test`: §7's settings rows. `history/document-roots-identical?` holds, so there is no undo step and nothing is unsaved. `(build-initial-state)`'s `[:ui :timeline-prefs :quantize]` equals `(quantize/normalize-settings nil)`.
  - `quantize-goes-through-the-show-lock-test`: with `[:ui :show-lock? true]`, through `show-lock/wrap-show-lock`, the op applies and `:edit/undo` is refused, as for a move (S-5).
  - `addressed-events` (`:381`) gains `:timeline/quantize-selection`, `:timeline/open-quantize-settings` and `:timeline/apply-quantize-settings`, so `edits-never-create-a-show-test` (`:413`) and `no-handler-touches-cue-chains-test` (`:427`) cover them.
- `persistent_test`, `history_test` and `migration_test` stay green with the dead keys gone.

**Q2**, in `test/laser_show/ui_test/timeline_editor_test.clj`. Fixtures: `with-toolkit` and `with-app` (`:24-25`) and `open-timeline!` (`:62`). Each test makes a clip at 1.1 with snap off: `:timeline/set-snap {:enabled? false}`, then `:timeline/add-preset-to-track {:item-id :square :start 1.1}`, which also selects it. Chords are pushed with `KeyCode/SHORTCUT`, never CONTROL (AGENTS.md).
- `^:os-specific shortcut-u-quantizes-the-selection-test`: focus `#timeline-canvas`, push SHORTCUT+U, and `ui/wait-for!` a start of 1.0. The current grid is the snap value 0.25, even with the magnet off. The undo label is "Quantize Clip".
- `^:os-specific shortcut-shift-u-opens-quantize-settings-test`: SHORTCUT+SHIFT+U shows the dialog.
- `quantize-settings-dialog-test`: open it from `#timeline-quantize-menu`. Pick "1/4" in `#quantize-grid`, tick `#quantize-end` and set the amount to 50 %; the prefs follow each change. `#quantize-apply` gives [1.05 5.05), and the dialog closes.
- `quantize-menu-needs-a-selection-test`: `timeline-quantize` is disabled with nothing selected, and enabled after a click on a clip.
- `test/laser_show/views/components/shortcuts_test.clj`: `mac-and-other-text-test` (`:7`) gains "⌘⇧U" and "Ctrl+Shift+U".

**Q3:** `^:os-specific clip-menu-selects-then-quantizes-test`, `^:os-specific clip-menu-keeps-the-selection-it-is-in-test` and `no-menu-off-a-clip-test`. They ask for the menu as `test/laser_show/ui_test/cue_chain_list_test.clj:274-299` does (press, menu, release), and the clip is selected before the menu shows (B1).

**Q4:** `record-quantization-menu-sets-the-pref-test`, plus PR-R's pass test with Record Quantization on.

No frame contact sheet is needed: nothing in `animation/`, `routing/` or `services/` changes. The command runs once per keypress on the event thread and adds no per-tick work (R-7).

## 9. Out of scope / alternatives considered

- **Swing:** out. Live's Quantize has none (manual 11.2.7); its swing comes from grooves, a separate feature. **Mixed grids** ("1/8 + 1/8T"): later (Q-5). **Triplets:** in, because Live offers them ("including triplets", 11.2.7) and they are just numbers to `grid-line`. The toolbar's snap combo stays without them.
- **Quantize trims the start**, so the content stays put and the offset changes: rejected (§7).
- **An explicit link from a clip to its press:** rejected for now. Every copy (`add-take`, comps, duplicates) would have to remap it, whereas the group rule needs only the keys PR-R writes (C-2, PR-R §0) and R-2.
- **⌘U as a window-wide menu accelerator:** rejected. The chord would then have two handlers. `on-key` is how ⌘D and ⌘A work.
- **A settings dialog whose changes count only when you press Quantize** (Live 11's dialog, manual 10.4.7): rejected in favour of live settings, as Live 12's Quantize tool keeps them (11.1: its parameter changes aren't undo steps). That way the settings can be changed without quantizing anything.
- **⌘U with nothing selected quantizes everything,** as a Live Transformation acts on the whole clip loop when nothing is selected (11.1): rejected. Here "everything" is the whole show, and moving all of it by accident is costly.
- **Record Quantization inside the pass's own step** (C-4 as first written: PR-R runs `model/quantize-items` on a pass before `add-take`): rejected by Q-1 (2026-12-03). One Undo would then take away the whole take, and the timing as you played it would never be kept.
- **Replace or refactor:** refactor in place. `model.clj` gains one op case and two functions, and `snap`'s rounding moves into `quantize/grid-line` with its results unchanged.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| Q1 | `performance-recording/q1` | `timeline/quantize.clj`; the `:quantize` case, `with-partners`, `quantize-items` and `snap` in `timeline/model.clj`; the four handlers; `state/domains.clj` | §8 Q1 | none: it can run beside T1, and both only add op cases (keep both in `apply-op*`, `op-types` and `op-label`) |
| Q2 | `performance-recording/q2` | `on-key` and the toolbar menu; `views/dialogs/quantize_settings.clj`; `views/root.clj`; `shortcuts.clj` | §8 Q2 | Q1; before R1 and T2's toolbar edits |
| Q3 | `performance-recording/q3` | `:on-context-menu` in `canvas_interaction.clj`; the timeline's menu | §8 Q3 | Q2 |
| Q4 | `performance-recording/q4` | the Record Quantization submenu | §8 Q4 | R1 |

## 11. Contract changes proposed

- **A. C-4: where `quantize-items` lives** (it couldn't work as first written; see Start here). It becomes `model/quantize-items`, and `laser-show.timeline.quantize` keeps the math with no requires. PR-R's Record Quantization step is the `:quantize` op, which runs `model/quantize-items`. PR-T should check C-3's `takes/add-take` for the same cycle.
- **B. C-4: the op.** It is `{:op :quantize :clip-ids #{…} :grid <beats> :amount a :starts? b :ends? b}`, plus an optional `:pass {:span [s e] :loop? b}`. The grid is always resolved to beats, never `:current`. The op moves each item's group (00 D-1). Its labels are "Quantize n Clips", or "Record Quantization" with `:pass`.
- **C. R-3 and C-4: Record Quantization gets its own undo step, as in Live (Q-1, answered 2026-12-03).** The manual: "When recording into the Arrangement, record quantization is an independent step in Live's Undo history … using the Edit menu's Undo command would undo only the quantization and leave your recording otherwise intact" (§19.5, https://www.ableton.com/en/live-manual/12/recording-new-clips/). PR-R writes the take as played. Then, in the same turn, it dispatches the `:quantize` op with `:pass` on the pass's new items (the lane items and their main-lane copies); `:dispatch` runs inline, as its own pipeline turn (`events/core.clj:186-192`, `:262-265`). R-3 reads "one undo step per pass, plus one for Record Quantization when it is on", and 00 §2's row says it is an undo step of its own.
- **D. C-4: the pass rule.** A quantized start that reaches the pass's end wraps back one loop length in a loop pass, and otherwise stays as played (§7). PR-R provides `:span` and `:loop?`, and `:loop?` is true only for a pass that ended at the loop's end (`:ended :wrap`).
- **E. C-6: names.** PR-Q also owns `:timeline/quantize-selection`, `:timeline/open-quantize-settings`, `:timeline/apply-quantize-settings` and `[:ui :dialogs :quantize-settings]`. Its session state is `[:ui :timeline-prefs :quantize]`, including `:record`, and is not saved.
- **F. R-2 must be exact.** A voice clip's `:timeline/start` is the same double as its press item's (not within a tick), and its `[:recorded :role]` is the press's `:role` (`:vibe` for a bed clip). Both also carry the same `[:recorded :session]` and `[:recorded :pass]`; press items carry `:recorded {:session :pass}` (PR-R §0). Groups depend on all three.
- **G. A fact correction for 00 §1 and PR-R.** `:timeline/apply-op` ignores an event's own `:history/description` (probe 1). A "Record Take 3" label must come from `op-label` or from the pass handler's own effects. Q1 fixes the docstring.

## 12. Requirements on other plans

- **PR-R (02):**
  - Keep F, including the session and pass on press items.
  - Read `[:ui :timeline-prefs :quantize :record]` once, when Record starts, and use it for all of that recording's passes. Live: "the Record Quantization setting cannot be changed mid-recording".
  - Right after each take's step, dispatch the `:quantize` op `{:grid g :amount 1.0 :starts? true :ends? false :pass {:span [s e] :loop? b}}` on the pass's new items (§11 C). Use `:loop? true` only for a pass that covers the whole loop (it began at the loop's start and ended with `:ended :wrap`). Any other pass is `:loop? false`, so its last items never wrap.
  - Whether the live preview (C-5.4) shows quantized starts is your call; `quantize/quantize-span` is pure.
- **PR-T (03):**
  - Copies keep `:timeline/start`, `:role` and `:recorded` exactly (its session and pass included), as C-3 says, so a press and its clip stay one group on the main lane. A split's second half starts elsewhere and leaves its group, which is right.
  - Lane items are top-level items, so they can be selected (`prune-selection`, `events/handlers/timeline.clj:132`, keeps them).
  - Check A for `add-take`.
  - Put T2's clip commands (Split, comps) in Q3's clip menu. Whichever plan lands first builds `:on-context-menu`.
  - Move, nudge, duplicate and delete don't carry a press along with its clip. If they should, reuse `model/with-partners`.
- **PR-P (04):** replay reads a press item's start, quantized or not, so nothing is needed for that. P1 extends the group rule to FX items. They sit on another track, so for them the track condition goes, but the session and pass conditions stay.

## 13. Questions for the owner (answered 2026-12-03)

All five took the recommended answer (2026-12-03), under the zones plan's rule that an unanswered question takes its recommendation (★) (`plans/2026-11-19-zones/10-questions.md:5`). The plan is written to those answers.

1. **Q-1. Record Quantization and Undo** (§11 C). **Answered: its own step.**
   - **Its own undo step after the take, as in Live (Recommended) ★ answered.** One Undo gives you the take as you played it. PR-R dispatches the op after the take.
   - **Part of the pass's single step** (C-4 as first written; §9). Undo removes the whole take, and the as-played timing is never kept.
2. **Q-2. Where Quantize's settings live.** **Answered: for the session.**
   - **For the session, like snap (Recommended) ★ answered.** No saved key, so this plan stays out of tier 2.
   - **Saved with each project**, as a pref at `[:config :timeline :quantize]` (saved, marks the project unsaved, not undone). That adds a saved key, a `persistent_test` round trip and an entry in `state/history.clj:59-61`.
3. **Q-3. A right-click menu on clips.** **Answered: Q3 builds it.**
   - **Build it in Q3, with Quantize, Quantize Settings… and Delete; PR-T adds Split there (Recommended) ★ answered.**
   - **Not now.** ⌘U, ⌘⇧U and the toolbar's Quantize menu only.
4. **Q-4. Quantize while the show lock is on.** **Answered: allowed.**
   - **Allowed, like every clip edit; its Undo waits for the unlock (Recommended, S-5 unchanged) ★ answered.**
   - **Refused while locked.** That needs a reason under S-5, and it would be the only clip edit the lock refuses.
5. **Q-5. Mixed grids (1/8 + 1/8T) and swing.** **Answered: later.**
   - **Later (Recommended) ★ answered.**
   - **Mixed grids now:** each start goes to the nearest line of either grid.

## 14. Phases

- **Q1 · Quantize in the document** (~1 d). Contents: the NEW namespace, the op, `with-partners`, `quantize-items`, `snap`'s rounding, the four handlers, the prefs default and the dead keys. Done when §8's Q1 tests pass (`clj -M:mac-arm:test -n laser-show.timeline.quantize-test`, then `-n laser-show.timeline.model-test` and `-n laser-show.events.timeline-handlers-test`), kondo is clean, and `persistent_test` and `history_test` are green.
- **Q2 · The command in the editor** (~1 d): ⌘U, ⌘⇧U, the toolbar's Quantize menu and the Quantize Settings dialog. Done when §8's Q2 UI tests pass headless, along with `shortcuts-test`.
- **Q3 · The clip menu** (~1 d; Q-3 answered yes). Done when §8's Q3 tests pass headless. They are `^:os-specific`, so CI runs them on every OS.
- **Q4 · Record Quantization's control** (~¼ d, after R1). Done when `record-quantization-menu-sets-the-pref-test` and PR-R's pass test with Record Quantization on both pass.
