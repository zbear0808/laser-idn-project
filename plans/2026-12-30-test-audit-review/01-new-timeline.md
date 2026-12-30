# Test audit 01: new timeline tests

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

## 1. Summary

**Read in full:** the 65 new tests in scope, every assertion added to old tests in those files (`git diff -M 1bee69153 HEAD`), and the src they protect: `poses`, `marker`, `waves`, `hits`, `canvas_input`, `add_automation`, the timeline automation and pose handlers, `value-edit` in `chain/core.clj`. **Read in part:** `timeline/automation.clj`, `layout`, `model`, `gesture`, `header`, `device_chain`, `timeline_editor`. **By name only:** the older tests of `model_test`, `region_test` and `timeline_editor_test`.

**The new tests are mostly good.** 56 of 65 are useful as they are. The pure files (`poses`, `waves`, `marker`, `layout`) are small tables at the right layer, and the two new walks compare with an independent path.

| | Tests | Lines |
|---|---|---|
| Go | 3 | 41 |
| Shrink | 4 | about 32, net |
| Added back (F3, M1, M2: rows in tests that stay) | 0 | about 13 |
| **Net** | **-3** | **about -60** |

CI seconds from the three that go: 5.0 on macOS, 1.8 on Linux, 1.9 on Windows. F7 is worth more than all the cuts: about 32 s of macOS time from marks alone.

**How I checked:** a clean baseline in `/tmp/test-audit/01` (13 namespaces, 370 tests, 0 failures), then 27 breaks of `src/` in 3 rounds.

## 2. Findings, largest first

Paths are under `test/laser_show/`.

### F1. `timeline-drag-under-the-tracks-makes-a-track-test`: drop. Med, *Ran*
- `ui_test/timeline_editor_test.clj:672-698`, 26 lines, `^:os-specific`: 3.8 s macOS, 1.3 Linux, 1.5 Windows. Kind: one rule at five layers.
- **What stays, and the break each caught:**
  - `layout_test/scroll-clamp-test` and `gesture_test/drag-under-the-last-row-makes-a-track-test`: `below-rows?` always false.
  - `drop_test/drop-under-the-last-row-makes-a-track-test`: the drop's event without `:new-track?`.
  - `model_test/move-clips-to-a-new-track-test`: a move that makes no track.
  - `timeline_handlers_test/content-dropped-under-the-tracks-lands-on-a-new-track-test`: a copy that makes no track.
- The canvas wiring (a robot drag gives one op, a drop gives its event and ghost) is in `timeline-drag-clip-commits-once` and `timeline-drag-preset-into-lane` (*Read*). The undo label is in `model_test`'s label table.
- **Lost:** that `draw-drop-preview!` draws the ghost of a new track. The UI test doesn't check that either.

### F2. `edit-envelope-opens-its-clips-effects-test`: shrink. Med, *Ran*
- `events/timeline_handlers_test.clj:1168-1195`, 28 of its 85 lines. Kind: a pure fn's table tested through its handler.
- "A curve starts at what plays there" is `marker/value-now`. No test calls it directly; with it ignoring waves and keyframes, only this handler test went red (lines 1183, 1184, 1194).
- Move it to `marker_test` as a table of `value-now` calls, about 11 lines. The poses case (1189-1195) is the keyframes case again with beats for seconds: one row.
- The handler keeps line 1162, which checks that the point is written with that value. Net: **about 17 lines**.

### F3. `shape-from-the-lane-menu-test`: fold into `on-context-menu-test`. High, *Ran*
- `ui_test/timeline_automation_test.clj:568-576`, 8 lines: 1.2 s macOS, 0.5 Linux, 0.5 Windows. Kind: a pure fn's output checked in a real menu.
- `canvas_input/on-context-menu` returns the lane menu as data, and **no unit test reads it**. I broke the Shape and Clear Automation events: all 370 tests stayed green.
- Add about 7 lines to `canvas_input_test/on-context-menu-test`: the ids and events of an envelope lane's menu, Shape's submenu included. `a-shape-is-of-the-selection-or-of-the-segment-test` has the handler.
- A real lane menu opening and firing stays in `simplify-automation-menu-test` and `master-lane-simplifies-from-its-menu-test`. Those two are near-copies, so **keep at least one**.

### F4. `add-automation-from-the-row-test`: shrink. Med, *Ran* in part
- `ui_test/timeline_automation_test.clj:184-212`, 28 lines: 5.9 s macOS, 2.1 and 2.0 elsewhere.
- It clicks three choices. Keep "Wave for Y Scale" and the ▸ that appears. Drop "Curve for X Scale" and "Poses" with their checks, about 7 lines.
- **What stays:** the same `add-automation/add-menu` fires those two choices from the card in `clip-envelope-lane-opens-under-its-clip-test` and `pose-lane-test` (*Read*).
- **Breaks caught below it:** `poses_test/addable-test` (a curve offered twice) and `poses_test/first-and-last-pose-test` (poses that leave a wave on).

### F5. `escape-leaves-a-clips-effects-open-test`: drop. High, *Ran*
- `views/components/visual_editors/timeline/canvas_input_test.clj:387-393`, 7 lines. Kinds: a copy; a test that a removed thing is gone.
- It was "Escape closes the envelope first". That behaviour went, and what is left is two rows of `on-key-table-test` (:78, :79).
- **Breaks caught by both:** Escape sending another event; Escape in a drag not cancelling it.

### F6. Small ones. Low
| Where | What | Lines |
|---|---|---|
| `events/timeline_handlers_test.clj:1570-1574` | can't fail (§ 3, B1). `marker_test/overridden-keeps-the-curves-it-did-not-move-test` has the rule. *Ran* | 4 |
| `events/timeline_handlers_test.clj:1563` | the "◆ off" row repeats `editing-an-automated-param-overrides-it-test`: both red when nothing is overridden. *Ran* | 1 |
| `gesture_test.clj:62-88` | the moved clip's track and start are the model's: `move-clips-to-a-new-track-test` was red on the same break. Keep the op, the preview and the last-in-the-list check. *Ran* | 3 |

### F7. `^:os-specific` on a whole namespace. Med, *Read*
- `ui_test/timeline_automation_test.clj:1` marks all 23 tests, so macOS runs each on every push: **109 s**, against 34 on Linux. `timeline_editor_test` marks test by test, and macOS runs 20 of its 53.
- The mark is from `e977c9924` (2026-12-11). Each new test inherits it with nobody deciding.
- By AGENTS.md's own list, `master-lane-selection-copies-pastes-and-deletes-test` (shortcuts, the clipboard), the menu clicks of `add-automation-from-the-row-test` and the header sizes of `a-track-with-many-destinations-…` need it.
- `pose-lane-test` (12.0 s), `a-visual-editor-sets-both-curves-at-the-marker-test` (11.9 s) and `a-clip-opens-to-its-effects-test` (8.2 s) drag and click on a canvas and fire menu items without opening the menu. Nothing they check is the OS's.
- Mark per test. Those three alone are **32 s of macOS time**; the older ones need the same look.

### F8. Owner question: `clip-modulation-op-test`, 10 lines, `model_test.clj`
- Moved from the handlers' test in `e1ddc1acf`; not a new rule. It tests `:set-clip-modulation`, and **nothing in `src/` sends that op**: no view, handler or menu (grep).
- `effects.clj` still reads an effect's `:modulation`, so the engine half works without a way to reach it. If no UI is planned, the test, the op (about 15 lines of `model.clj`) and the engine half can go. If one is, keep all of it. I count nothing here.

## 3. Broken or missing tests

**B1. An assertion that can't fail.** *Ran*. `timeline_handlers_test.clj:1570-1574`, "an edit of a parameter with no curve leaves the automated one's param as it was".
- X Scale's curve is one point, 0.6 of -5..5, which is 1.0, and its own param is 1.0 too. So "kept its own" and "took the curve's value" look the same.
- With `marker/edited` no longer restoring the params it didn't move, this stayed green, and `marker_test` went red at :70 and :78. Drop it (F6).

**B2. A check that is too weak.** *Ran*. `automation_test.clj:486-496` asks only that an inserted sine has more than 10 points. With the sine flattened to a constant 0 it stayed green. Its curve and clear rows repeat `nested-effects-are-edited-in-place-test` (both red on both breaks), so its worth is the insert. See M1.

**B3. A check made too early.** *Read*. `timeline_editor_test.clj:437-454` says "the drag writes no state" with a bare `is` on the cursor right after the drag. An event sent by the drag could still be queued. Put `(events/flush!)` before it. The rest of the test is sound, and it is the only one that sees the canvas call `show-time/scrub!`.

**Missing**, each a break that left all 370 tests green (*Ran*), with no UI test naming it either:
- **M1. Insert Shape.** `handle-insert-shape` doing nothing, or drawing a flat sine. Row: in `automation-shape-and-curve-edits-test`, the sine's values at its start, middle and end; in `timeline_handlers_test/a-shape-is-of-the-selection-or-of-the-segment-test`, one `:timeline/insert-shape`.
- **M2. Paste poses from the lane's menu.** `handle-paste-poses` ignoring the menu's `:beat` and pasting at the marker. Row: `picking-and-editing-poses-test`, a paste with `:beat`.
- **M3. The lane menu's Clear Automation.** Its event broken. The row in F3 covers it.

## 4. Verdict table

| Test | Verdict |
|---|---|
| **`events/timeline_handlers_test`** | |
| a-point-is-selected-and-deleted | useful |
| a-reordering-value-drag-overrides-only-its-parameter | useful |
| a-shape-is-of-the-selection-or-of-the-segment | useful; takes M1's row |
| a-stopped-edit-sets-a-point-at-the-marker | useful: one row per event in `value-edits`; red when one was taken out |
| a-wave-from-the-timeline | useful |
| add-pose-at-the-marker | useful |
| an-edit-overrides-without-write-curves-or-while-playing | **shrink** (F6); its last part is **broken** (B1) |
| content-dropped-under-the-tracks-lands-on-a-new-track | useful |
| deleting-the-clip-closes-its-effects | useful |
| edit-envelope-opens-its-clips-effects | **shrink** (F2) |
| picking-and-editing-poses | useful; takes M2's row |
| time-commands-take-the-time-selection | useful: replaced a UI test |
| **`subs/timeline_test`** | |
| browser-items-omits-reroute | useful: replaced a UI test |
| pose-picks-are-the-selected-clips | useful |
| **`timeline/automation_test`** | |
| automation-shape-and-curve-edits | **broken** in its sine check (B2): fix with M1 |
| points-in-normal-form-are-kept-as-they-are | useful: a walk; alone red when the fast path let a tension past 1 through |
| set-edit | useful |
| shape-edit | useful |
| **`timeline/layout_test`** | |
| a-lane-only-for-what-moves-it | useful: its last part covers every effect |
| clip-effect-rows | useful |
| grid-step-is-the-drawn-spacing | useful |
| points-across | useful |
| pose-row-and-its-hits | useful |
| several-destinations-get-lines-of-their-own | useful |
| **`timeline/marker_test`** | |
| overridden-keeps-the-curves-it-did-not-move | useful: catches what B1 misses |
| values-at-reads-the-curve-inside-the-clip | useful |
| written | useful |
| **`timeline/model_test`, `param_recording_test`** | |
| clip-modulation-op | owner question (F8) |
| move-clips-to-a-new-track | useful |
| nested-effects-are-edited-in-place | useful |
| an-effect-playing-keyframes-is-not-recorded | useful |
| **`timeline/poses_test`** | |
| addable, copies-of-poses, editing-keeps-the-other-poses-where-they-are, first-and-last-pose, keyframes-switched-off-come-back, loop-spans, looping-poses, posed | useful, all 8 |
| posable | useful, just: it ties the set of editors to the effects' own keys, so a renamed one shows |
| **`timeline/waves_test`** | |
| bad-values-draw-nothing-that-throws | useful: bad values |
| waves-are-what-plays | useful: a walk against the engine |
| ends-and-cycles, what-cannot-be-known-is-a-band, what-is-listed | useful, all 3 |
| **`…/timeline/canvas_input_test`** | |
| a-clips-disclosure-and-effect-row | useful |
| a-pose-lanes-keys-and-menu | useful |
| a-stepped-segment-highlights-as-drawn | useful |
| a-wave-lanes-press-and-menu | useful |
| delete-removes-the-selected-point | useful |
| escape-leaves-a-clips-effects-open | **drop** (F5) |
| **`…/timeline/` device_chain, draw, drop, gesture** | |
| device-cards | useful |
| clip-bounds-stays-on-the-fast-path | useful |
| drop-under-the-last-row-makes-a-track | useful |
| a-click-in-a-clips-body-selects-it | useful |
| drag-under-the-last-row-makes-a-track | **shrink** (F6) |
| pose-gestures | useful |
| **`ui_test/timeline_automation_test`** | |
| a-clip-opens-to-its-effects | useful: the card scrolled into view needs a scene |
| a-track-with-many-destinations-keeps-its-name-and-buttons | useful: real sizes |
| a-visual-editor-sets-both-curves-at-the-marker | useful: the second drag proves the editor shows the curves' values |
| add-automation-from-the-row | **shrink** (F4) |
| pose-lane | useful: the one test of `:timeline/show-pose-param` |
| shape-from-the-lane-menu | **fold into** `on-context-menu-test` (F3) |
| **`ui_test/timeline_editor_test`** | |
| timeline-drag-under-the-tracks-makes-a-track | **drop** (F1) |
| timeline-ruler-drag-moves-the-show-as-it-goes | useful; fix B3 |

Agent 02 has `add-grid-cue-converts-keyframes`, `edit-converted-grid-cue-envelope` and the note tests. The assertions added to old tests are useful: mostly new rows in tables, and the scrub step in the transport walk.

## 5. Why it was written

AGENTS.md has had "What earns a test" and "One rule, one layer" since `8218f05ed` (2026-12-26). I checked whether each commit's own tree had them.

| Kind | Commit | Rule in its tree? | What would have stopped it |
|---|---|---|---|
| One rule at five layers, TestFX included (F1) | `dcacbc0d3` | yes, not followed | "A new workflow or dialog gets one TestFX test" reads as a licence. Add: "a new case of a gesture that has a TestFX test isn't a new workflow" |
| A menu's data checked in TestFX (F3) | `8ca956ab0` | yes, not followed | "Lowest layer that can see them" covers it. Add the example: "a menu, a key or a press on a canvas is data: test `canvas_input`" |
| Three choices of one menu (F4) | `d3e78d250` | yes, partly followed | "Main path" covers it: one choice is the path |
| A pure fn's table in the handler's test (F2) | `347952136`, review fixes | yes, not followed | "Lowest layer" covers it. A new public pure fn with no direct test is the sign, and `callgraph callers` shows it |
| A test kept after its behaviour went (F5) | `df8265a3e` | yes, not followed | "No test that a removed thing is gone" covers it |
| An assertion that can't fail (B1) | `47b4ade2d` | yes, but no rule covers it | "Give the value that must be kept a different number from the one that would replace it", or: break the line and see it red |
| A mark on a namespace (F7) | `e977c9924` | no, older | "`^:os-specific` goes on a `deftest`, never on an `ns`" |

**Were the rules followed?** Mostly. Two new tests are there because rules were followed: `time-commands-take-the-time-selection-test` (`39a3fd097`) and `browser-items-omits-reroute-test` (`5789150fa`) each replaced a UI test with a few lines at a lower layer. The misses are in TestFX, where the wording leaves room.
