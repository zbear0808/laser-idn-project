# Lane E · views: a colour-literal gate, finite timeline numbers, list drags, the rig strip

**Status:** In progress (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 01 #2, #3, #6, #9, #11 (items 0.7, 1.13, 1.14, 1.24 of `00-overview.md` § 3; 01 MR1 step 1, QW2, QW3, QW4)

Lane E of the six lanes in `00-overview.md` § 4, on branch `improvement-review/e-views`. Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. Probes ran in one-shot headless JVMs at `47434a57` (master `426648c2` plus the review's docs), with the scratch rig file and add-ons folder, no devices.

## Start here

- Items, in order: **0.7** the colour-literal gate (§ 1), **1.13** finite timeline numbers (§ 2), **1.14** list drags in the app's private format (§ 3), **1.24** the rig strip's rows with no laser selected (§ 4).
- Next is § 4, the rig strip: its layout test first. §§ 1–3 are built (`a7083e6c`; `e5e6ba4d`, `9a4f7b17`; `924cb31d`).

## 1. Item 0.7 · A colour-literal gate (01 #9, MR1 step 1) · tier 1

- **Repro at HEAD:** nothing counts colour literals: `test/laser_show/css/theme_test.clj:6-13` checks only the computed colours. A scan as below (probe) counts **171 in 32 view files and 121 in 11 `css/` files** outside `css/theme.clj`. 01 #9's 171 and 119 were hex-only greps, docstrings and palettes in.
- **Files:** NEW `test/laser_show/css/colour_literals_test.clj`; NEW `test-resources/colour-literal-baseline.edn` (`{"laser_show/views/x.clj" n}`, paths under `src/` as `test-resources/reflection-baseline.edn` names them); `docs/CSS_COLOR_SYSTEM.md` (Best practices: the gate and how to lower a count).
- **What counts,** per file under `views/` and `css/` but `css/theme.clj`, in code the reader keeps:
  - a hex colour in a string, `#RGB`, `#RGBA`, `#RRGGBB` or `#RRGGBBAA`, so `(Color/web "#…")` too;
  - a colour JavaFX names (`javafx.scene.paint.Color`'s constants): a string that is one (`"white"`), one as a value in a style (`"-fx-text-fill: white;"`), `Color/WHITE`, or a keyword one after a colour key (`{:color :white}`);
  - `rgb(…)`, `rgba(…)`, `hsb(…)` or `hsl(…)` of numbers in a string, and `(Color/rgb 40 40 40)` or another `Color` factory of numbers: the same literal in other words.
- **Not counted:** comments, `#_` forms, `(comment …)`, docstrings (`ns`, and `def`, `defn`, `defn-`, `defmacro`, `defmulti`, `defprotocol` with more forms after the string), metadata; `transparent` (no theme could own it); a colour read from data (`(:color group)`); a word that isn't a value (`"Red"` as a tab's label).
- **Palettes that are data,** an allow-list in the test by file, top-level form and literal, so a line moving above them changes nothing: `views/dialogs/zone_group_editor.clj:17-28` (`color-presets`, all 10); `views/components/visual_editors/custom_param_renderers.clj:197-205` (in `corner-pin-visual-editor`, `:126`: 9) and `:409-416` (`curve-channel-color`, all 4); `views/components/visual_editors/scale_canvas.clj:169-172` (in `draw-handle`, `:162`: 3, not its `#FFFFFF` at `:182`).
- **Verdicts,** as `laser-show.reflection-check/report` gives them (`test/laser_show/reflection_check.clj:58-87`): a file over its count fails with each of its literals (the form it is in, and that form's line); a file under it fails with "Lower the baseline: <file> now has n"; a file with none and an entry (or an entry of 0) fails with "delete its entry".
- **How to lower a count:** replace the literal with a theme colour (`docs/CSS_COLOR_SYSTEM.md`), then set the file's entry to the number the test prints, in the same commit; delete the entry at 0. Never raise one: a new colour goes in `css/theme.clj`.
- **Rule to keep:** counts only go down; the test reads files and loads no app namespace, so it runs in the unit suite and CI needs no change.
- **Tests:** `laser-show.css.colour-literals-test/no-file-over-its-colour-literal-count-test` (the gate); `…/what-counts-as-a-colour-literal-test` (a table of source → literals: each rule above, each exclusion); `…/report-test` (over, under, none, an entry of 0); `…/palettes-name-what-is-there-test` (each allow-listed form exists and holds its literals, so the list can't go stale).
- Another session changes the zone views (`zones-revisions/zv0`): when it merges master after this, the gate tells it which counts moved. That's intended.

### As built

- `a7083e6c`: NEW `test/laser_show/css/colour_literals_test.clj` (the gate, the rules table, the verdicts, the palettes check), NEW `test-resources/colour-literal-baseline.edn` (43 files, 292 literals: 171 in 32 view files, 121 in 11 css files), `docs/CSS_COLOR_SYSTEM.md` Best practices 1.
- It reads each file with `clojure.core/read` and a `*reader-resolver*`, so `::kw` reads without loading the namespace. A failure lists each literal of the file over its count with the lines that have its text (a text search: the reader gives strings no line).
- Watched it fail: with no baseline, every file over 0; with a `#FF0000` added to `views/tabs/zones.clj` and a `#888888` taken out of `views/components/zone_chips.clj` (both reverted), "zones.clj has 5 colour literals, its baseline 4" with `#FF0000, text on line 51`, and "Lower the baseline: …/zone_chips.clj now has 1".
- Ran: `clj -M:mac-arm:test -n laser-show.css.colour-literals-test` (4 tests, 39 assertions) and, with it, `-n laser-show.docs-test -n laser-show.css.theme-test` (10 tests, 61 assertions): green. Kondo clean.

## 2. Item 1.13 · Finite timeline numbers (01 #3, QW3) · tier 1

- **Repro at HEAD (probe 6, `model/apply-op`):** `views/components/visual_editors/timeline/inspector.clj:26-36` `beats-field` sends `(parse-double text)`, which reads "NaN" and "Infinity", and commits on Enter only; a refused entry stays on screen. It feeds clip Start and Length (`:83-96`), the show's Length and locked Tempo (`:292-304`) and the loop (`:341-345`); `text-commit-field` (`:154-161`, Starts at, `:312-317`) also commits on Enter only. In `timeline/model.clj:658-716` `apply-op*` keeps what it is given:

  | Op | Result at HEAD |
  |---|---|
  | `{:op :set-length :beats ##NaN}` / `##Inf` | `:timeline/length ##NaN` / `##Inf` |
  | `{:op :set-tempo :bpm ##NaN}` | `:timeline/tempo-bpm ##NaN` (`##Inf` clamps to 999.0) |
  | `{:op :move-clips :clip-ids #{:a} :delta ##Inf}` | `:timeline/start ##Inf` |
  | `{:op :trim-end :clip-id :a :to ##Inf}` | `:timeline/duration ##Inf` |
  | `{:op :set-loop :start ##NaN}`, `{:op :move-loop :delta ##NaN}` | `:loop {:start ##NaN …}` |
  | `{:op :add-clip :start ##Inf}`, `{:op :set-tc-start :seconds ##NaN}`, `{:op :nudge-alignment :ms ##Inf}` | `##Inf` start, `##NaN` tc-start, `##Inf` anchor |

- **Files:** `timeline/model.clj` (`apply-op`, `:802-814`, refuses before `apply-op*`; the ns docstring's invariants); `views/components/visual_editors/timeline/inspector.clj`; lower `test-resources/reflection-baseline.edn:29` (the inspector's 2 warnings are the two fields' `.getSource`).
- **Model:** an op whose `:beats :bpm :delta :to :start :duration :length :seconds` or `:ms` holds anything but nil or a finite number returns the cue itself (identical?), so `apply-op-to-state` (`events/handlers/timeline.clj:141-152`) commits nothing and no undo step is made. nil keeps its meaning (`:beats nil` is Auto, `:bpm nil` follows). The model may not require `events.helpers` (its ns docstring), so it gets its own finite test. A show saved with `##NaN` before this keeps it until it's edited: repairing saved files is a migration (tier 2), not this item.
  - `{:op :set-tempo :bpm ##NaN}` → the cue unchanged; `{:op :set-length :beats ##Inf}` → unchanged; `{:op :set-tempo :bpm 128.0}` → `:timeline/tempo-bpm 128.0`; `{:op :set-length :beats nil}` → `:timeline/length` gone, as now.
- **View:** `beats-field` becomes a `commit-field` (`views/components/commit_field.clj:57-97`: Enter or focus loss; nil from `:on-commit` puts the text back; an event the model refuses is put back after `settle-ms`). Its `:on-commit` reads the text with `events.helpers/parse-number-text` (`events/helpers.clj:40-58`: finite, clamped to the field's floor: 0 for starts, `model/min-clip-length` for lengths); a value equal to the one shown sends nothing. Starts at goes through `commit-field` too, with `tc/parse-tc`. Both keep JavaFX's own `text-input text-field` classes, so they look as before. The events stay `{:event/type :timeline/apply-op :show-id … :op …}`, dispatched by `commit-field`.
- **Rule to keep:** every timing number in a show is finite; each field shows what applies.
- **Tests:** `laser-show.timeline.model-test/timing-ops-refuse-non-finite-numbers-test` (the table above, and that finite numbers still apply); `laser-show.ui-test.timeline-editor-test/inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` (`ui/fill!` "NaN" or "Infinity", Tab away: the old text and the old value; a number then applies on Tab alone).
- Performance recording (branch `performance-recording/plan`) adds ops to `apply-op*` (its Q1, T1) and fields to this inspector (its T2): this lands first.

### As built

- `e5e6ba4d` (model): `timing-keys` and `finite-timing?` in `timeline/model.clj`; `apply-op` returns the cue itself for an op whose `:beats :bpm :delta :to :start :duration :length :seconds` or `:ms` is anything but nil or a finite number; the ns docstring says every timing number is finite. An op performance recording adds with a new timing key adds it to `timing-keys`.
- `9a4f7b17` (view): `beats-field` is a `commit-field` (`:floor`, `:event-for`, the events from NEW `op-event`), and so is Starts at; both keep `["text-input" "text-field"]`; the `TextField` import and `text-commit-field` are gone, and with them the inspector's 2 reflection warnings (its baseline entry deleted: 94 → 92).
- Watched fail first: the model test (each refused op wrote its value; with snapping on `##Inf` became `2.3E18`; `:bpm "128"` threw a ClassCastException); the UI test at the old view ("NaN" stayed in Length).
- Tests: `laser-show.timeline.model-test/timing-ops-refuse-non-finite-numbers-test` (18 refused ops, 8 that still apply); `laser-show.ui-test.timeline-editor-test/inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` (Length NaN then 24, Loop start −Infinity, Starts at "soon" then 00:00:10:00, Tempo Infinity then 128, a clip's Start NaN then 2, each with Tab; 13 assertions).
- Screenshots `debug-output/e-p2-inspector-{timeline,clip}-{before,after}.png` (gitignored): byte-identical before and after.
- Ran: `-n laser-show.timeline.model-test` (29 tests, 6956 assertions); the unit namespaces that go through `apply-op` (timeline, shows and history handlers, the history and transport walks, show-sync, gesture, show-time: 186 tests, 1828 assertions); `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.timeline-editor-test` (35 tests, 215 assertions); `clj -M:mac-arm:reflection` passed; the colour gate green; kondo clean.

## 3. Item 1.14 · List drags carry the app's private format (01 #2, #11, QW2) · tier 0

- **Repro at HEAD (probe 3, synthetic DragEvents: plain text, no gesture source, MOVE offered):** over a Cue Chain Editor row `{:accepted? true :mode MOVE :completed? true}`, over its list's background the same, the items unchanged; over grid cell `#grid-cell-0-0` `{:accepted? false}`, as the grid uses the private format (`views/components/drag_drop_cell.clj:78-99`). A completed MOVE tells the other app its text moved, so it may delete it.
- **Why:** `views/components/list_dnd.clj` accepts any dragboard that `hasString` (`:177-178`, `:201`, `:224`, `:251-252`, `:263`), and its drops complete even when `handle-drop!` (`:57-67`) dispatches nothing (`:239`, `:270`); its own drags put `(pr-str item-id)` as plain text (`:136-139`). The timeline's track headers use the same handlers (`views/components/visual_editors/timeline/header.clj:181-185`, `:268-273`).
- **Files:** `views/components/list_dnd.clj`; `views/components/list.clj` (type hints only); `test-resources/reflection-baseline.edn:19-20` (30 and 10). Tests that fake a list drag with `putString` carry the app's format instead: `test/laser_show/views/components/list_dnd_test.clj:28-48`, `test/laser_show/ui_test/cue_chain_list_test.clj:529`, `test/laser_show/ui_test/timeline_editor_test.clj:839`, `:863`, `test/laser_show/ui_test/item_effects_test.clj:76`.
- **Change:** `setup-drag-source!` puts NEW `list-dnd/drag-content` on its dragboard: `drag-drop-cell/drag-content` (`:96-99`) with drag type `:list-item` and `{:item-id id}`. The targets accept, mark and drop only drags that `drag-drop-cell/has-payload?` (`:195-198`) of `:list-item`; other drags pass to the node's other handlers, as a bank drop on a header does (`header.clj:148-172`). A drop completes only when `handle-drop!` dispatched `:list/perform-drop`; otherwise `.setDropCompleted false`. The drop still takes the items from `[:list-ui id :dragging-ids]`, not from the payload. The handlers' `DragEvent`, `MouseEvent` and `KeyEvent` get type hints (01 #11).
- **Rule to keep:** a list takes only its own app's list drags; a drop that moves nothing says so; a bank drag on a track header is the header's alone.
- **Tests:** `laser-show.views.components.list-dnd-test/a-text-drag-from-another-app-is-refused-test` (row and background: not accepted, a drop not completed, nothing dispatched); `laser-show.ui-test.timeline-editor-test/a-text-drag-from-another-app-is-refused-by-a-track-header-test` (`^:os-specific`, `ui/fire-drop!` with `:gesture-source nil`). Green as before: `list-dnd-test`, `cue-chain-list-test`, `item-effects-test` and the timeline's track drag tests.
- A real drag from TextEdit stays a desktop check (01 § 5, `00-overview.md` § 7).

### As built

- `924cb31d`: `list_dnd.clj` gets NEW `drag-content` (drag type `:list-item` through `drag-drop-cell/drag-content`) and a private `list-drag?` (`drag-drop-cell/has-payload?`); its five handlers take list drags only; `handle-drop!` returns whether it dispatched, and a drop completes only then. Hints: `DragEvent`, `MouseEvent`, `^java.util.Collection` on the indicator classes; in `list.clj`, `MouseEvent` and `KeyEvent`. Their reflection entries are deleted (30 and 10): 92 → 52 warnings.
- Worse at HEAD than 01 #2 says: foreign text dropped while a list's state still had `:dragging-ids` dispatched `:list/perform-drop` for them, so it moved those items.
- Tests: `laser-show.views.components.list-dnd-test/a-text-drag-from-another-app-is-refused-test` (a row and the background: not accepted; dropped anyway, nothing moves and it doesn't complete, a drag's ids in state or not; a list drag that moves nothing doesn't complete); `laser-show.ui-test.timeline-editor-test/a-text-drag-from-another-app-is-refused-by-a-track-header-test` (`^:os-specific`; a header and the column: `{:accepted? false :completed? false}`, the tracks as they were). Watched both fail at the old handlers (with only `drag-content` added, so the tests compile): `{:accepted? true :completed? true}` on all four, and the stale ids moved.
- The tests that faked a list drag with plain text use `list-dnd/drag-content` now: `list-dnd-test`'s two, `cue-chain-list-test`'s `drag-content`, `item-effects-test`'s `drop-after!`, and `timeline-editor-test`'s two track drags.
- Ran: `-n laser-show.views.components.list-dnd-test -n laser-show.events.list-handlers-test -n laser-show.views.components.drag-drop-cell-test -n laser-show.css.colour-literals-test` (56 tests, 230 assertions); UI `-n laser-show.ui-test.timeline-editor-test -n laser-show.ui-test.cue-chain-list-test -n laser-show.ui-test.item-effects-test` (57 tests, 319 assertions); `clj -M:mac-arm:reflection` passed (52); kondo clean.

## 4. Item 1.24 · The rig strip shows its rows while no laser is selected (01 #6, QW4) · tier 0

- **Repro at HEAD (probe 1, three lasers, 1000 × 860, nothing selected):** the strip is 174 px (min 136, max 318) and shows rows All and Left only; Right, Center, Odd, Even, Each laser, Crowd, Graphics and + Group are cut, and the inspector below is the one line "Click a card to set it up" (`views/tabs/projectors.clj:766-773`) in 430 px. With laser A selected the split is the same: `default-divider` (`:786-800`) always leaves `inspector-room` (`:779-784`, the safety canvas + 170 px), which was chosen for a selected laser (`plans/2026-11-19-zones/13-projectors-layout.md` § "Where the divider starts").
- **Files:** `views/tabs/projectors.clj`.
- **Change:** `projectors-tab` (`:853-888`) puts `{:card-selected? …}` in the split pane's `:user-data`, from a NEW boolean subscription over `subs/active-projector` (`subs.clj:945-954`), the test of the branch at `:699`, so the tab renders again only when it flips. `default-divider` reads it: no card, the strip gets up to its max height and the inspector its min height; a card, `inspector-room` as now. `follow-default-divider!` (`:807-824`) also follows the user-data, so a click on a card gives the inspector its room back, until the divider is moved.
- **Rule to keep:** a moved divider stays for the session (`[:rig-ui :divider]`); the strip stays between its min and max height; nothing is saved.
- **Test:** `laser-show.ui-test.projectors-layout-test/strip-shows-its-rows-while-no-laser-is-selected-test` (`^:os-specific`, 1000 × 860, three lasers, that namespace's `shown?`): every row and + Group shown; then a card clicked: its settings and safety zone get their room. Lane F's fixture change doesn't touch a test that sets its own size.

### As built

(to fill in)
