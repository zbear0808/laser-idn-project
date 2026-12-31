# Tech debt sweep · 02 · Views (without the visual editors) and CSS

**Status:** Review (2026-12-30)   **Read at:** `120e3daba` (no `src/` change up to `4a4b7fde4`)

Paths are under `src/laser_show/views/` unless they start with `css/`, `events/`, `test/` or `plans/`. *Ran* means a headless probe that mounted single views on a made-up state with `events/dispatch!` recording only; the app was not started. Probe: `/tmp/tds02/probe.clj`, run on macOS.

## 1. Summary

The area is in good health. Subscriptions are narrow, the native-node work that is hard to get right (`applied_value`, `gesture`, `clock_view`, `side_panel`, `tuck_bar`, `text/combo`) has one home each, and the CSS is one coherent set of controls and variants. The debt left is in small things built several times, and in four of them the copies disagree in a way a user can meet. The worst is the rename field: it exists four times, and in the calibration list the Escape that cancels a rename also turns on E-STOP. The others are text fields that can scramble fast typing, a recovery question that Enter answers "Don't restore" on Windows and Linux, and Reroute menus that don't mark audience groups. The rest is moderate cost, not risk.

## 2. Findings

### 1. The rename field is built four times, and Escape in one of them is also E-STOP
**Parallel concept · High · *Ran***

| Copy | Where | Escape consumed? | Enter with the text unchanged |
|---|---|---|---|
| List row | `components/list.clj:177-228` | **no** | cancels |
| Dialog header name | `components/inline_edit.clj:11-50` | **no** | **commits** |
| Timeline track | `components/visual_editors/timeline/header.clj:150-193` | yes | commits (the op ignores blank) |
| Shows table cell | `components/show_table.clj:146-262` | yes | commits (its handler decides) |

- **Common to all:** focus after `runLater`, select all, commit on blur, a `::done` flag in the node's properties so the blur after Enter or Escape does nothing.
- **Bug 1.** The calibration list is in the main window, whose Transport menu has Escape as E-STOP's accelerator (`components/title_bar.clj`, `transport-menu-items`). *Ran*: Escape in the list's rename sent `:list/cancel-rename`, and the window's Escape accelerator ran as well. So cancelling the rename of a calibration effect during a show darkens every laser and lets every cue go. `shows_tab_test`'s `escape-cancels-edit-test` asserts the opposite for the Shows table ("Escape didn't stop the transport"). `cue_chain_list_test`'s `escape-keeps-a-rows-old-name-test` checks only the name, in a window with no such accelerator.
- **Bug 2.** `inline_edit`'s docstring says unchanged text "only ends the edit". *Ran*: Enter with nothing typed sent `:effect-chain/set-name` with a blank name. On an empty cell that handler calls `grid/ensure-at`, so it makes a cell and, by reading, an undo step.
- **Root cause:** there is no rename component, so each fix reached one copy.
- **Fix:** NEW `components/rename_field.clj`: `{:id :text :style-class :on-commit :on-cancel}`, reading both from `:user-data` when the input comes. Escape is consumed; Enter and blur with unchanged text cancel. Use it for the list, the dialog header and the timeline track. Leave the Shows cell apart: a TableView moves its cell nodes between scenes while editing, and most of its code (`detaches`, `refocus-on-refusal!`, Tab to the next cell) exists for that.
- **Files / size / risk:** 4 files, about 125 lines become about 45. S–M, low risk.
- **Tests:** the three rename tests named above, `escape-keeps-a-chains-old-name-test` and `escape-cancels-a-track-rename-test`. Add one row: Escape in a calibration rename leaves E-STOP off.
- **Tried to refute:** the BPM field lets Escape through on purpose (`toolbar_test`, `escape-in-the-bpm-field-turns-estop-on-test`), but there Escape has nothing of its own to cancel. `plans/2026-12-29-escape-blackout` changes the accelerator to BLACKOUT; the double meaning would stay. That plan's list of places Escape means E-STOP doesn't have this one.
- **Prior:** cljfx review A1-9 noted the copies as Low, without the bugs.

### 2. A text field bound to state has four answers to one problem, and seven fields have none
**Parallel concept, jank · Med · *Ran***

- **The problem:** a field that sends each keystroke gets its own text back in a later render. If the user has typed on, that render puts the older text back and moves the caret to the start.
- ***Ran*** on the zone group's Name: typed `ab`; the render for `a` arrived; the field showed `a` with the caret at 0; typing `c` then gave `ca`. The probe chose the render's timing; how often it happens in use is *unverified*, but it needs only a render slower than the next key.
- **Workarounds that exist:**
  - `tabs/shows.clj:23-32`: don't set the text while focused, unless it is being cleared;
  - `components/show_table.clj:146-154`: don't set it while focused;
  - `components/driver_fields.clj:41-55`: set it once, on creation, and never again;
  - `components/commit_field.clj`: don't send until Enter or blur. This is the right answer where it fits.
- **Fields with none:** Name, Description and Hex in `dialogs/zone_group_editor.clj:60-115`; Name, Host and Port in `dialogs/add_projector_manual.clj:36-118`; the timeline browser's search (`visual_editors/timeline/browser.clj:149-153`). The projector's name (`tabs/projectors.clj`, `#projector-name-field`) has the same shape through `applied-control :property :text` (*Read*).
- **Root cause:** cljfx's `:text` is a plain setter, and nothing in the app says "this is a live text field".
- **Fix:** NEW `live-field` beside `commit-field`, with the search field's rule as an `ext-with-props`. Use it for the seven fields and the two workarounds. `driver-fields`' `:live` mode then needs no creation-time text. Make the projector's name a `commit-field`, like the Host under it.
- **Files / size / risk:** 7 files, S–M, low risk. `setup_dialogs_test`, `zones_test`, `shows_tab_test` hold it. Add one harness test: a late render doesn't change a focused field.
- **Tried to refute:** cljfx skips a prop whose value is unchanged, but here the value does change (`""` to `a`). `ui/fill!` sets the text in one go, so the UI tests can't see it.

### 3. Question dialogs are copied, and on Windows and Linux Enter answers "Don't restore"
**Parallel concept · Med · *Ran* for the focus, *Read* for Enter**

- **The copies:** title, message, detail and a right-aligned button row with a cancel and a default button: `dialogs/confirm.clj`, `unsaved_confirm.clj:27-66`, `recovery_offer.clj:32-66`, `hazard.clj:43-62`, and `set-up-content` in `rig_report.clj`. `about.clj` has the same frame and buttons.
- **They disagree on `:focus-default-button?`.** Off macOS, JavaFX fires the *focused* button on Enter (`docs/VISUAL_EDITORS.md:315`; `plans/2026-12-13-tech-debt-review/as-built-dialogs.md`). `05733eaaa` fixed that for three dialogs. `180bab0e8`, the same day, added the recovery question without it.
- ***Ran*:** the recovery question opens with the focus on `#recovery-offer-decline`; About opens on `#about-documentation`.
- **What the user gets:** after a crash, Enter on "Recover unsaved work?" declines, though the docstring calls Restore the default. The copy is kept in the recovery folder, so the work isn't lost, but the app gives no way back to it from that window. In About, Enter opens the web page.
- **Root cause:** the rule is an opt-in flag that each new dialog must know about.
- **Fix, in two steps:**
  1. `dialogs/common.clj` `dialog-stage`: focus the default button whenever the modality is `:application-modal`, and delete the flag. All six modal dialogs are questions or notices, and hazard has no default button, so nothing changes there. S.
  2. `common/question`: `{:id :title :message :details :body :buttons}` for the five. It removes the repeated frame, not the per-dialog words. S–M.
- **Risk:** low. `question-dialogs-keep-enter-and-escape-test` holds step 1; add the recovery question and About to it.
- **Tried to refute:** I didn't run Windows or Linux. The mechanism is the one that commit documented and fixed.

### 4. The Target menu's rows are drawn by four renderers, and two leave out "audience"
**Parallel concept · Med · *Read***

`target-control/menu-model` gives the menu as data, with `:audience?` on each group. Its rows become items in:

| Renderer | Where | Audience mark | Disabled rows |
|---|---|---|---|
| `menu-items` | `components/target_control.clj:81-112` | yes | – |
| `ref-items` (steps window) | `components/step_grid.clj:233-246` | yes | rows already used |
| `ref-menu-items` (Reroute table) | `components/parameter_controls.clj:229-241` | **no** | `:taken?` |
| `zone-selector-popup` (preview cell) | `components/preview.clj:266-323` | **no** | – |

- **Why it matters:** a Reroute can send a picture to a group that scans the audience, and its menu is the one place that decision is made by hand without the mark every other target menu has.
- **How it got there:** each renderer was written with its window. When `" · audience"` changed (`bd3ce947c`), only the ones that already had it were in view.
- **Fix:** `menu-items` takes `on-pick`, a fn from target to event, and honours `:disabled?` on a row. The steps window and the Reroute table set that key on their rows and drop their renderers. The preview label becomes a `:menu-button` over the same fn: that is cljfx review **A2-4, still open** (`preview.clj:296-343`, `events/handlers/ui.clj:166-176`, `state/domains.clj:195`), and takes two events, a sub and a state key with it.
- **Files / size / risk:** 4 view files, plus 3 for the preview. S for the first two, S–M for the preview (it loses its colour dots unless items get a graphic). `reroute_desc_test`, `step_grid_desc_test` and the preview UI tests hold it.
- **Tried to refute:** `param-ref-table` reads `menu-context`, which has the audience set, so the data is there and only the text drops it.

### 5. A modulator's parameters have their own copy of the parameter controls
**Parallel concept · Med · *Read***

- **Pairs:** `components/modulator_param_control.clj` slider `:113-147`, choice `:149-163`, text `:182-199`, boolean `:201-212`, row `:85-94`, against `components/parameter_controls.clj` `:102-138`, `:145-160`, `:323-341`, `:162-177`, `:67-77`. `modulator-param-control` (`:378-467`) then builds the static slider and field a third time.
- **What really differs:** the event's key (`:mod-param-key` or `:param-key`), the text event's bounds (`:mod-param-min` or `:min`), the ids, the widths and an optional ∿ toggle.
- **Cost:** 30 commits touched both files, of 57 and 63.
- **They already disagree on bad values.** `param-choice` falls back when the saved value isn't a keyword, and `param-checkbox` when it isn't `true`. The modulator pair uses `(or current default)` and any truthy value. A saved choice of `7` would reach `(name 7)` and throw. The render sweep makes modulators' *numbers* bad, not their choices.
- **Root cause:** the event templates name the parameter by different keys, so the shared control couldn't send a modulator's edit.
- **Fix:** give the events one shape first (`:param-key` plus a `:mod-param` path, and one `:min`/`:max`), in `events/handlers/modulator.clj` and the chain handlers. Then `param-control` takes a row's `:before` node (the ∿) and an id prefix, and the five modulator controls go.
- **Files / size / risk:** 2 views, 2–3 handlers, about 90 lines fewer. M, medium risk: these are the most used controls in the app. `modulator_editor_test`, `parameter_controls_test` and `applied_controls_test` hold it.
- **If that is too much:** share only the value readers (choice, boolean), which fixes the disagreement. S.

### 6. The rig strip's height has two owners
**Jank · Low–Med · *Read***

- **Where:** `components/rig_strip.clj:584-590` adds up the strip's height from constants (`72 6 thumbnail-size 2 18`, `17` a row, `38`) and the desc sets it as `:min-height` and `:max-height`. `fit-to-cards!` (`:592-616`) then measures the real cards after each layout and sets the same two properties over it, in a `runLater`.
- **Cost:** the arithmetic changed in 7 commits, whenever a card gained a line, and it no longer decides anything after the first layout. When it changes, cljfx writes the guess and the listener corrects it one pulse later.
- **Root cause:** a ScrollPane can't take its limits from its content, so a guess was used; the measurement was added later and the guess stayed.
- **Fix:** a small pane type whose `computeMinHeight` and `computeMaxHeight` measure the grid, as `side_panel` and `tuck_bar` do (`composite/lifecycle` over a `proxy`). Delete both fns and the listener.
- **Files / size / risk:** 1 file, S–M, medium risk (layout). `projectors_layout_test` measures the strip in several states.
- **Tried to refute:** the constants do give the first frame a size. A pane that measures itself gives it a correct one.

### 7. Settings: three cards, two MIDI input pickers and three status colour tables
**Reuse · Low · *Read***

- `settings_card/card` draws 7 sections. `gamepad_settings.clj`, `keyboard_settings.clj` and `timecode_settings.clj` build the same frame by hand.
- The MTC input row (`timecode_settings.clj:64-76`) and the clock input row (`midi_clock_settings.clj:34-54`) are one picker written twice, down to the `item` fn and "Any input". The LTC picker beside them marks a missing device "(not found)"; the two MIDI ones list a missing input as if it were there.
- `status_dot.clj` holds the state-to-colour table. `djlink_settings.clj:25-30` and `addon_settings.clj:13-19` have their own.
- **Fix:** use `card` in the three; one `midi-input-row` that says "(not found)"; the CDJ and add-on dots through `status-indicator`. 6 files, S, low risk. `settings_test` holds it.

### 8. The wrapper that gives a pane a context menu is written out each time
**Reuse · Low · *Read***

- JavaFX has `contextMenu` and `tooltip` only on controls, so a pane is wrapped in `{:fx/type :label :content-display :graphic-only :padding 0 …}`. That is a real library limit.
- `list.clj` has it as a private fn (`with-menu`). It is inline in `file_browser.clj:245`, `rig_strip.clj:361` and `:485`, `grid_cell.clj:207`, and probably three places in `timeline/header.clj` (`:280`, `:381`, `:545`, not checked). The pads, meters and STEP pad use the same props but are labels in their own right: leave them.
- **Fix:** a public `components/text.clj` or NEW `components/wrapped.clj` fn `with-popups {:context-menu :tooltip}`. S, low risk. Worth doing only when one of these files is open anyway.

### 9. Subscriptions that live in views
**Architecture · Low · *Read***

- `dialogs/rig_report.clj` `report` and `warning-count` are subscriptions, and `components/rig_file_status.clj` requires the *dialog* to read one: a component depending on a dialog. Its docstring says the Open handler must read the same inputs, which is a rule about state, not about a window.
- `components/trigger_bank.clj` `target-bindings` is a subscription used by the grid cells and the Shows table.
- **Fix:** move the first two to `subs/projectors.clj` and the third to `subs/input.clj`. 5 files, S, low risk.

### Earlier findings still open, and worth doing

| Id | What | Today |
|---|---|---|
| cljfx A1-2 = C1-2, improvement 01 #8 | The list's drag marks have two owners: hand-set classes and a global node, and `[:list-ui]` | `components/list_dnd.clj:78-225`, `components/list.clj:94-125`. The rig strip (`rig_strip.clj`, `rig-card`) shows the state-driven way |
| cljfx A2-5, improvement M3 | Toggles that send the drawn value | SHOW LOCK (`tabs/perform.clj`, kept by the owner), AUTO (`vibe_rotation.clj`), Clamp after (`transform_advanced.clj`) |
| cljfx C1-1 | The ILDA export dialog shows the lasers and title it copied on opening | `dialogs/ilda_export.clj`, `events/handlers/ilda.clj:77-91` |
| cljfx C1-4 | Opening a dialog merges into its last opening's fields | `events/handlers/ui.clj:32-44`; closing Add Projector resets, others don't |

## 3. Looked at and left alone

- **`applied_value` and `commit_field` both wait 300 ms and show what applies.** One listens to a property, the other to a commit. Merging them would make one component with two modes.
- **Native controls outside `applied-control`** (Fit guard, Link, Trigger, Active): `applied_controls_test` fails if one sends an event the show lock refuses. None does.
- **The Shows table's five `ext-with-props` and double `runLater`:** a sorted, filtered TableView with an editor in a cell needs them.
- **`ext-clock-redraw`, `gesture`, `side_panel`, `tuck_bar`:** real JavaFX gaps, one home each, with cleanup on delete.
- **`text/combo`:** a real JavaFX ordering fault, solved once.
- **Hidden rows kept in `grid_tab` and `step_row`:** they keep nodes alive so a held pad gets its release.
- **`:visible` with `:managed`** (about 40 pairs): two lines each; `text/optional-label` covers the common case.
- **The calibration tab's own effect editor** (`tabs/projectors.clj:423-477`): it repeats the curves and corner-pin calls of `effect_param_ui.clj`, but has no keyframes, modulators or numeric mode. A shared one would be mostly switches.
- **Small `row` fns in the Quantize and ILDA export dialogs:** identical, 9 lines each. Move one to `dialogs/common.clj` if either is touched.
- **The rekordbox rows as h-boxes, not a TableView:** no sorting or editing, so simpler as it is.
- **Three colour swatch pickers** (zone group, vibe, timeline track): three palettes, a few lines each.
- **CSS:** variants are compound selectors over JavaFX's own classes, the theme is the one source, and the literal and inline-style baselines only shrink. No finding.

## 4. For other areas

- **Visual editors:** `timeline/header.clj:150-193` is a copy in finding 1; `timeline/browser.clj:149-153` is a field in finding 2; `header.clj`'s three label wrappers belong to finding 8.
- **Events:** `:cue-chain/set-name` and `:effect-chain/set-name` make a cell for a blank name (`events/handlers/cue_chain.clj:195`, `effects.clj:148`). Finding 5 needs one event shape for a parameter and a modulator's parameter.
- **Events:** two buttons send two events where one handler could do both: New Show from Cue (`dialogs/cue_chain_editor.clj`) and Reroute's Remove (`dialogs/reroute_editor.clj`).
- **Input and shortcuts:** "is this a shortcut" is `isShortcutDown` in some places and `isShortcutDown or isControlDown` in others (`list.clj:150`, `:551`, `dialogs/common.clj:109`, `timeline_cue_editor.clj:110` against `step_grid.clj`, `show_table.clj`, `panel_buttons.clj`), so on macOS Ctrl+C copies in a list and not in the steps window.
- **`plans/2026-12-29-escape-blackout`** should add the calibration rename to its table of places.

## 5. Not read

- `css/visual_editors.clj`, and `components/visual_editors/**` except the parts named above.
- Nothing was checked on Windows, Linux or a real display, and no speed was measured.
