# Improvement review 2026-12-03 · 01 · Views, UI and CSS
**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-11-07-improvement-review/01-views-ui.md@e842569c` F1–F26; live-performance UX P1–P8 (`plans/2026-11-21-live-performance-ux/designs/00-pain-points.md@5257d6b5`)

Reviewer 01 of six. Scope: `src/laser_show/views/**`, `src/laser_show/css/**`, and how views read `src/laser_show/subs.clj`. Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. Nothing in the repo was changed but this file.

**How things were checked.** "Ran" means a one-shot headless JVM at `426648c2` (`start-test!`, no devices, no network). The probes are in the scratch folder (`review-01/probe1.clj` … `probe7.clj`); their screenshots are `debug-output/01-p*.png` (gitignored). Six reviewers shared the machine, so no time is quoted. "Read" means from the code only.

## 1. Summary

The view layer is in much better shape than on 2026-11-07: 20 of the old review's 26 findings are fixed or mostly fixed, five partly, and one (F23, the theme) is still open, mostly thanks to the cljfx reactivity repairs and the keyboard, show-clock and UX plans. Subscriptions are narrow, native listeners read their target from the node, and there are 49 headless UI test namespaces. The worst problem left is a gesture: **a double-click on a filled grid cell does the single click first**, so double-clicking the Master to edit it switches the master dimmer off, and double-clicking a cue to edit it starts or stops it (ran). Two smaller data bugs are new findings: **a list accepts any text dragged in from another app as a completed MOVE** (ran), and **the timeline inspector's number fields put `NaN` and `Infinity` into a show** (ran, through the model's ops). The live-performance pain points P1, P2, P4, P6 and P8 look exactly as they did on 2026-11-21 (screenshots), and the theme is bypassed by 290 colour literals with no gate to stop the next one.

## 2. Findings

### Reconciliation with the 2026-11-07 review (`plans/2026-11-07-improvement-review/01-views-ui.md@e842569c`)

| Old | What | Now | Evidence at `426648c2` |
|---|---|---|---|
| F1 | Tap tempo button dead | **fixed** | an event map, `views/toolbar.clj:141-156` |
| F2 | Preview "0 FPS" | **fixed** | latency, dev mode only, `views/components/preview.clj:546-578` |
| F3 | Right-click collapses a multi-selection | **fixed** (defensively) | `select-for-menu!`, `views/components/list.clj:314-364` (follow-up B1 `8e8c2f38`); H5 still owed |
| F4 | List props atom written twice | **fixed** | the address lives in `:user-data`, `views/components/list.clj:47-69` (reactivity 04 `517b96e`) |
| F5 | `read-string` on drag text | **fixed** | `clojure.edn` and a private DataFormat, `views/components/drag_drop_cell.clj:41-99` |
| F6 | CSS hot reload never reached the main window | **fixed** | `subs.clj:2251-2254`; dev-only menu items `views/components/title_bar.clj:217-228`; effect `events/core.clj:682-698` |
| F7 | Clipboard read during render | **fixed** | no clipboard read in `views/`; `subs/can-paste?` (`views/components/grid_cell.clj:322`) |
| F8 | Timeline Delete cleared the selection | **fixed** | `views/components/visual_editors/timeline_editor.clj:446` |
| F9 | Snap/zoom payloads computed at render | **fixed** | `:toggle? true`, `timeline_editor.clj:755-757`; the same pattern is still used elsewhere (#8) |
| F10 | Duplicate `#play-btn`, `ArityException` fallback, silent `scroll-filter` | **partly** | ids fixed (`views/toolbar.clj:21-25`), `scroll-filter` gone; the fallback stays at `visual_editors/canvas_interaction.clj:376-380` (#13) |
| F11 | 30 fps subscriptions fan out | **fixed** | `03314bf`, `afd2306`, show clock Phase 3 `7d67aff` |
| F12 | Chain dialogs subscribe to all `:chains` | **fixed** | per-cell subs, `views/dialogs/cue_chain_editor.clj:136,270`, `effect_chain_editor.clj:89`, `timeline_cue_editor.clj:73` (reactivity 34 `e5e0096d`). The overview's row 15 can now say Done |
| F13 | Preview draw loop allocates | **fixed** | indexed loops, a new `Color` only on change, `preview.clj:39-131` |
| F14 | Canvas drag state through events | **fixed** | view-local interaction atom, `canvas_interaction.clj:1-21`; timeline drags preview, `timeline_editor.clj:394-398`. Left: the cursor is set by hand (`canvas_interaction.clj:334-335`), and 7 editors call `(ci/interactive-canvas {...})` as a function (#13) |
| F15 | Colours and fonts parsed per draw | **partly** | the timeline uses `css/canvas.clj` tokens; about 70 `Color/web` and 11 `Font` calls remain in other editors' draw code (#12) |
| F16 | Grid cells scan the trigger map | **fixed** | `subs/cell-has-trigger?`, `grid_cell.clj:299` (reactivity 35 `780f41a`) |
| F17 | List rows keyed by index | **fixed** | `:fx/key (:id item)`, `list.clj:631` |
| F18 | Chain dialogs copy their scaffolding | **fixed** | `views/dialogs/common.clj:1-171` |
| F19 | Dead or misleading code | **partly** | the preview, list and `css/core` items are gone; left: `title_bar.clj:39-43`, `root.clj:57-62,265`, `grid_cell.clj:123`, `inline_edit.clj:72-85` (#13) |
| F20 | Window close and single-key accelerators | **fixed** | close goes through `:file/exit` (`root.clj:282-288`); keys decided in `views/key_triggers.clj:35-66` (keyboard plan, deleted `61577347`); H11 owed |
| F21 | Parameters in hash order | **fixed** | `array-map`, `views/components/parameter_controls.clj:48-59` |
| F22 | `(str colour "40")` alpha | **partly** | one left, `preview.clj:433` (#13) |
| F23 | Theme bypassed in views | **still open** | 171 literals in views, 119 in `css/` outside the theme (#9) |
| F24 | Dead CSS and doc drift | **partly** | `docs/CSS_COLOR_SYSTEM.md` rewritten (`d9eefb69`); about 75 unused classes remain (#10) |
| F25 | `cljfx/` override dir | **fixed** | `9b5f510` |
| F26 | View tests thin | **mostly fixed** | 49 UI test namespaces (494 `deftest`s) and `test/laser_show/views/**`; gaps in #14 |
| Carried | Preview and fullscreen menu stubs | **fixed** | `subs/preview-visible?` (`root.clj:141`), `report-fullscreen-changes!` (`root.clj:200-209`) |
| Carried | Unsaved-changes guard | **fixed** | keyboard plan Phase 1; H11 owed |
| Carried | Tracks inherit a folder's zone; clip overlap | not re-checked | events and timeline areas, not views |

None regressed. The old overview's row 19 (CSS cleanup) is still **Open**: see #9 and #10.

### New findings

Ordered as `next-plan` ranks: safety and data loss, then bugs with evidence, then UX, then performance, then polish.

**1. A double-click on a filled cell does the click first: it turns the Master off, and starts or stops a cue**
**Severity** High · **Verified** (ran probes 1 and 2) · **Headless** yes · **Prior** new
- `views/components/grid_cell.clj:157-179`: the first click of a double-click has click count 1 and dispatches `on-click` (`:grid/trigger-cell`, `:effects/toggle-cell`); the second, count 2, opens the editor. Nothing undoes the first.
- Both tabs tell the user to do it: "Double-click or right-click: edit" (`views/tabs/grid.clj:34`, `views/tabs/effects.clj:25`), and "Double-click one to start" (`effects.clj:27`).
- Probe 1, the new project's Master at D1 (`[0 3]`, `vibes/faders.clj:68-74`): one click, `:active?` true → false; a double-click, `:active?` false and the editor open. Probe 2: double-clicking the stopped cue A2 left it playing with its editor open.
- Why it matters: the Master is fader 1's dimmer, and the effects grid applies only cells that are on (`services/frame_service.clj:86-105`). With fader 1 down, looking at the Master switches the dimmer off, and the lasers go back to the cues' own brightness, undimmed. Perform then says only "· not wired" beside Intensity (read: `views/components/slider_meters.clj:18-22`, `subs.clj:2866-2882`). On the Grid tab, opening a cue's editor emits light. This isn't the safety stage, so a fix is free, but which gesture edits is the owner's call: the hints were chosen in the UX plan's Phase 3 (`b9b9d557`).

**2. A list accepts text dragged in from another app as a completed MOVE**
**Severity** Med · **Verified** (ran probe 3, synthetic drag events) · **Headless** yes · **Prior** new (F5 fixed the grid, not the lists)
- `views/components/list_dnd.clj:174-197`, `:220-240`, `:248-271`: a row or the list's background accepts any drag whose dragboard `hasString`, with MOVE, and its drop calls `.setDropCompleted true` even when `handle-drop!` does nothing (`:57-67`, no `:dragging-ids`). The timeline's track headers use the same handlers (`views/components/visual_editors/timeline/header.clj:181-187`, `:268-275`).
- Probe 3: plain text with no gesture source (another app), offering MOVE, over the Cue Chain Editor's row: `{:accepted? true :mode MOVE :completed? true}`, items unchanged. The same drag over a grid cell: `{:accepted? false}`, because the grid uses the private format (`drag_drop_cell.clj:78-99`).
- Why it matters: a completed MOVE tells the source app its text was moved, and a text editor then deletes what was dragged (to confirm on a desktop, §5). So a line dragged out of an editor onto a chain list is gone there and adds nothing here. The list's own drags put `(pr-str item-id)` as plain text (`list_dnd.clj:136-139`), so other apps take them as text too.

**3. The timeline inspector's number fields let `NaN` and `Infinity` into a show, commit only on Enter, and keep refused text**
**Severity** Med · **Verified** (ran probe 6 through `timeline.model/apply-op`; the field's display is Read) · **Headless** yes · **Prior** new (the same class as reactivity 01)
- `views/components/visual_editors/timeline/inspector.clj:26-36`: `beats-field` sends `(parse-double text)`, which reads "NaN" and "Infinity". It feeds clip Start and Length (`:83-96`), the show's Length and locked Tempo (`:292-304`) and the loop (`:341-345`).
- `timeline/model.clj:700-705`: `:set-length` and `:set-tempo` keep a non-finite value (`(max ##NaN 20.0)` is `##NaN`). Probe 6: show Length "NaN" → `:timeline/length ##NaN`; Tempo "NaN" → `:timeline/tempo-bpm ##NaN`; clip Start "Infinity" → `:timeline/start ##Inf`; clip Length "Infinity" → `:timeline/duration ##Inf`.
- The field commits on Enter only, so a value typed then clicked away from is dropped, unlike every `commit-field` (`views/components/commit_field.clj`). A refused or unparsed entry stays on screen, because `:text` is the same description (cljfx has no controlled props).
- Why it matters: nothing on the way to the file refuses a non-finite number (read: `state/serialization.clj` has no such check), so the show saves `##NaN`, and playback divides by the tempo. `events/helpers.clj:40-58` (`parse-number-text`) already refuses non-finite text and clamps; this field doesn't use it. The performance-recording plan's T2 adds PRESS and BLACKOUT sections with a start and a length to this inspector (`03-takes-and-comping.md`, its `inspector.clj` entry), which would copy the bug.

**4. The preview's default cells say "No Preview" while every laser draws (P6)**
**Severity** Med · **Verified** (ran probe 2, show clock started, A1 playing) · **Headless** yes · **Prior** P6
- `state/domains.clj:293-298`: the default cells are the master view, then `:auto/left`, `:auto/right`, `:auto/center`. A group's cell shows "what is sent to it" (`views/components/preview.clj:148-161`), and a cue sent to All sends nothing to Left.
- Probe 2 (`debug-output/01-p2-grid-playing.png`, `01-p2-perform-hit-held.png`): Master draws the circle; Left, Right and Center say "No Preview", on Grid and on Perform. The cue goes to All, so with streaming on each of the three lasers would draw it (read).
- A laser's own ref (`:auto.laser/<id>`) already shows what that laser draws, and the cell's picker offers it (`preview.clj:385-423`), but nobody is told. The rig cards' honest thumbnails (`preview.clj:184-331`) are only on the Projectors tab.

**5. The live-performance pain points at HEAD: P1, P2, P4, P6 and P8 unchanged since 2026-11-21**
**Severity** Med · **Verified** (ran probes 1–3: screenshots at 1000 × 860 and 1200 × 800, compared with `plans/2026-11-21-live-performance-ux/mockups/today/@5257d6b5`) · **Headless** yes for every slice below but P1's "next" · **Prior** P1–P8
Perform changed in two commits since `979c6c8`, neither visible (`2af0c18f`, `0fe3f454`).

| | At `426648c2` | Smallest slice that eases it (design doc) | Tier |
|---|---|---|---|
| P1 | Same picture as `today/03-perform.png`: five grey pads, each "Right-click to learn a control"; "BLACKO…" at 1000 px (whole at 1200); HIT says "–", not what it plays next (`views/components/vibe_pads.clj:38-51,139-145`) | A's pad faces without Tune (`designs/A-instrument.md`, "Pad faces", M). The role colours and the fit are CSS (tier 0); "what's next" needs the engine to expose the shuffle's next pick (A's "S" row) | 0, then 1 |
| P2 | Six sub-tabs and two side panels as before; nine labels cut at 1000 px ("Ener…", "Pl…", "Shu…"), none at 1200 (`01-p-vibes.png`, `01-p3-vibes-1200.png`) | No small slice: C's Set view (`designs/C-set-grid.md`, ≈ 5 wk). The cut labels alone are a `:min-width :use-pref-size` fix | 0 |
| P3 | Reactions are a line of text on the pad (`vibe_pads.clj:132-138`) | A's reaction chips, part of the pad faces | 1 |
| P4 | The strip's group rows are cut after "Left" with three lasers and nothing selected (`01-p-projectors.png`; #6) | #6 (tier 0), then E's "Fixed status vocabulary" (S, `designs/E-stage-view.md`). E's x and row need a rig-file migration | 0 / 2 |
| P5 | Map and pattern pads only; nothing says which one moves the picture (read) | A's zone letter on each laser tile, with the laser strip | 1 |
| P6 | #4 | A's laser strip: the rig cards' `output-thumbnail` in rig order on Perform. It reuses the frame already sent ("no extra render", A § Laser strip) | 1 |
| P7 | Unchanged (read) | none small; C | – |
| P8 | SHOW LOCK is still the small button beside AUTO (`views/tabs/perform.clj:52-71`) | A's BLACKOUT guard gap and a LIVE/SHOW LOCK band, visual only. A's "hold 1 s to come back" changes BLACKOUT, so it is tier 2 | 0 / 2 |

The README's "A, C and E for the least work" still holds; A's step 1 is the only one with view-only slices and no open decision.

**6. The rig strip is cut short while no laser is selected**
**Severity** Low · **Verified** (ran probe 1, `01-p-projectors.png`) · **Headless** yes · **Prior** P4
- `views/tabs/projectors.clj:779-824`: until the divider moves, the inspector keeps `inspector-room` (the safety canvas + 170 px). That was decided for a selected laser (`plans/2026-11-19-zones/13-projectors-layout.md@e842569c` §"Where the divider starts").
- With nothing selected, the inspector is one line, "Click a card to set it up", yet the strip keeps its cards only: at 1000 × 860 its rows stop at "Left", and half the window is empty.

**7. A typed name is dropped when its field loses the focus**
**Severity** Low · **Read** · **Headless** yes · **Prior** new
- `views/components/inline_edit.clj:33-38` (the chain and show names in dialog headers) and `views/components/list.clj:407-412` (a list row's rename) cancel on focus loss. Clicking Close, or anywhere else, after typing a name loses it.
- Every `commit-field`, and since the UX plan the BPM field, applies on focus loss. One rule for text would be easier to learn.

**8. Toggles that send the value they rendered**
**Severity** Low · **Read** · **Headless** yes · **Prior** F9's pattern
- SHOW LOCK `{:locked? (not locked?)}` (`views/tabs/perform.clj:71`), AUTO `{:auto? (not auto?)}` (`views/components/vibe_rotation.clj:69`), and Uniform Scale `(assoc … :value (not uniform?))` (`visual_editors/custom_param_renderers.clj:397`).
- Two clicks before a render send the same value: the second click's intent is lost. The screen stays honest, so this is small. Snap shows the fix: `{:toggle? true}`, decided by the handler from its `:state` (`timeline_editor.clj:757`).

**9. 290 colour literals bypass the theme, including a second grey ramp, and nothing stops a new one**
**Severity** Med · **Verified** (ran: grep counts at `426648c2`) · **Headless** yes · **Prior** F23
- **Views, 171 literals in 30 files**, by kind:
  - canvas colours, about 65: `Color/web "#…"` in draw code (`visual_editors/rotate_canvas.clj` 12, `keyframe_timeline.clj` 13, `spatial_canvas.clj` 9, `views/components/safety_editor.clj:159-192` 9, `scale_canvas.clj` 8, `curve_canvas.clj` 7, `hue_shift_canvas.clj` 4, `hue_canvas.clj` 1), and two hoisted in `step_grid.clj:238-239`;
  - inline `:style` strings, about 44 (`modulator_param_control.clj` 12, `views/tabs/projectors.clj` 9, `preview.clj` 8);
  - a fallback for a group's or track's own colour (`(or color "#808080")`) or a one-off icon colour, about 22;
  - status colours declared again per card, 12 (`link_settings.clj:32-36`, `midi_settings.clj:25-27`, `osc_settings.clj:28-30,174`);
  - palettes that are data (the zone-group palette `views/dialogs/zone_group_editor.clj:19-28`, the corner, channel and handle colours of `custom_param_renderers.clj:197-205,413-416` and `scale_canvas.clj:170-172`), about 27; one docstring.
- **CSS outside `theme.clj`, 119 literals**, by kind:
  - a timeline/Shows/import palette the theme doesn't have, about 71, mostly greys (`#101010 #121212 #141414 #151515 #161616 #181818 #1C1C1C #1E1E1E #222222 #262626 #2A2A2A #2E2E2E #3A3A3A #4A4A4A #5A5A5A`), in `css/timeline.clj` (34), `css/canvas.clj:47-75` (17), `css/shows.clj` (13), `css/rekordbox_import.clj` (5), `css/forms.clj:78-83` (2);
  - disabled greys in `css/buttons.clj:200-283` (14); `css/visual_editors.clj` (14, which repeats the corner colours of `custom_param_renderers.clj:197-200`); 11 more in `css/components.clj`, `css/list.clj`, `css/zones.clj` and `css/typography.clj`; 9 in docstrings.
- Some equal a token and should name it: `#808080` = `:text-muted` (`css/typography.clj:35`), `#121212` = `:bg-base`, `#4992db` = `:blue` (`preview.clj:378`). Others aren't the theme's accents at all: the status dots' `#4CAF50` beside the theme's green `#3D8B40`, the safety canvas's `#E53935` beside its red `#fd3636`.
- 177 `:style` props in views (61 literal strings, 116 built with `str`); the same bold white header string in two tab headers, the same `#808080` small hint in eight places.
- No gate: `test/laser_show/css/theme_test.clj` checks only computed colours. `test-resources/reflection-baseline.edn` shows the shape one could take (MR1).

**10. About 75 CSS classes nothing uses**
**Severity** Low · **Verified** (ran probe 7: 487 class selectors in `css/`, 113 named by no source outside `css/`, about 75 once the `str`-built prefixes are taken out) · **Headless** yes · **Prior** F24
- `css/cue_chain_editor.clj`: the `preset-bank*`, `preset-item*`, `preset-effect*`, `preset-param*` and `mini-effect*` families (about 36).
- Also `badge-*` (8), `status-dot-*` (5, while three settings cards draw their own dots, #9), `visual-editor-info-*`, `inline-edit-*`, `container-*`, `panel-surface`, `panel-content`.

**11. Reflection on every drag-over in the lists**
**Severity** Low · **Verified** (ran: the namespaces loaded with `*warn-on-reflection*`) · **Headless** yes · **Prior** new
- 30 reflective calls in `views/components/list_dnd.clj` (`removeAll`, `getDragboard`, `hasString`, `acceptTransferModes`, `getY`, `consume`, `setDropCompleted` at `:98-280`) and 10 in `list.clj` (`:349-360`, `:839-868`). They run on each DRAG_OVER and click.
- Views hold 60 of the baseline's 94 warnings (`test-resources/reflection-baseline.edn`). The cost is not measured.

**12. Canvas editors parse colours and make fonts on each draw**
**Severity** Low · **Read** (performance *unverified*) · **Headless** yes · **Prior** F15
- About 70 `Color/web` calls and 11 `Font` constructions in the draw functions of the visual editors and the safety editor (#9's list), run on every mouse move of a drag. Only `views/components/step_grid.clj:238-239` hoists its two.
- `css/canvas.clj:19-32` has a cache, though its key is a fresh vector with a boxed alpha on each call. These canvases don't redraw on the show clock, so this is polish until the scorecard says otherwise.

**13. Small leftovers**
**Severity** Low · **Read** · **Headless** yes · **Prior** F10, F14, F19, F22
- An alpha appended to a colour string: `(str "-fx-background-color: " zone-color "40; …")`, `preview.clj:433`. It breaks for `#RGB` or `#RRGGBBAA`; `css/colors.clj` has `with-alpha`.
- `on-scroll` retries a callback with another arity when it throws `ArityException` (`canvas_interaction.clj:376-380`), which can run a handler twice and hides arity bugs below it. No production canvas passes `:on-scroll` (the timeline's wheel handlers sit on its panes, `timeline_editor.clj:942`, `timeline/header.clj:278`); only `test/laser_show/ui_test/canvas_interaction_test.clj:61` does, with the map arity.
- The canvas cursor is set with `.setStyle` behind cljfx's back (`canvas_interaction.clj:334-335`).
- The header label's click handler is installed once in `:on-created` and keeps its first `on-start-edit` (`inline_edit.clj:72-85`; the comment says "on every render"). It is harmless today, as every caller's event names only its dialog, but it is the stale-closure shape `docs/STALE_CLOSURES.md` warns about. A plain `:on-mouse-clicked` does it.
- Unused aliases `:leading`/`:trailing` (`title_bar.clj:39-43`); `layout-config` put in the env and never read (`root.clj:57-62,265`); a docstring that says a cell's menu shows only when it's empty (`grid_cell.clj:123`).
- All 28 `:on-created` sites in `views/` were read for lead 4. The others read their target from `:user-data` or the node when the input comes, or are scoped to their node (`:on-advanced` and `:on-deleted` where it matters).

**14. UI tests and ids still missing**
**Severity** Med · **Verified** (ran probe 5: a static scan of the `:id` strings each view sets against the test sources; a heuristic) · **Headless** yes · **Prior** F26
- No test drives #1 (double-click on a filled cell), #2 (a foreign drag), #3 (the inspector's numbers: `timeline-clip-start`, `timeline-clip-length`, `timeline-length`, `timeline-tempo-bpm`, `timeline-loop-start`, `timeline-loop-length` are named by no test), or #6.
- Controls with an id that no test names:
  - Vibes: Duplicate, ↑ and ↓ (`vibe-duplicate`, `vibe-move-up`, `vibe-move-down`, `views/tabs/vibes.clj`);
  - the rekordbox dialog's Choose buttons (`rekordbox-import-choose-usb`, `-choose-xml`, `views/dialogs/rekordbox_import.clj`);
  - the keyframe panel's driver, edge, loop mode, normalize and time unit (`visual_editors/keyframe_modulator_panel.clj`);
  - the timeline's add-folder, follow, inspector toggles (`timeline_editor.clj`);
  - the trigger editor's Clear all (`trigger-clear-all`);
  - `step-grid-follow-pads`; `zone-map-duplicate`.
- Interactive views with no static id at all: the dialog name editor (`inline_edit.clj`, 5 handlers) and the effect chain editor's controls (`views/dialogs/effect_chain_editor.clj`, 4).
- AGENTS.md § Testing asks for a stable `:id` on every new control and a TestFX test for each interaction that could regress.

**Leads that gave nothing new.**
- Lead 3, narrow subscriptions: the chain dialogs now subscribe per cell (F12). The whole-`:config` reads in `subs.clj:901-918` return values that don't change on unrelated edits. The selectors in `plans/2026-11-25-manual-checks.md` § "Decided" are left alone.
- A Follows-the-pattern-pads box in the step grid window looked unwrapped by `applied-control` (`views/components/step_grid.clj:499-504`). Probe 4 showed the window disables it under the show lock ("The show lock is on…"), so a refusal can't leave it ticked.

## 3. Proposed improvements

### Quick wins

**QW1. A double-click edits without playing (#1)**
- Before any code: the owner answers **D-1**, how a filled cell is edited.
  - ★ **A.** A click plays or toggles at once, as now. Editing is the right-click menu's Edit (there today) or ⌥-click, and a double-click on a filled cell does nothing more than its two clicks would. Zero added latency; the hints change.
  - **B.** The second click of a double-click undoes the first, then opens the editor. The light still flashes for the double-click interval.
  - **C.** Delay every click by the double-click time. Not for a live instrument.
- Under ★ A: `generic-grid-cell` (`grid_cell.clj:157-179`) takes ⌥ (or Shift) + click to open the editor, and the count-2 branch goes. The hints move to "⌥-click or right-click: edit" (`views/tabs/grid.clj:34`, `views/tabs/effects.clj:25,27`).
- Separately, ask **D-2**: should a single click be able to switch the Master off while a control is learned for fader 1? ★ No: the Master's click does nothing, and its editor's On box (or the Vibes tab) turns it off.
- Tests: `laser-show.ui-test.grid-test/double-click-on-a-filled-cue-cell-leaves-it-as-it-was-test`, `laser-show.ui-test.grid-test/alt-click-opens-the-editor-and-plays-nothing-test`, `laser-show.ui-test.grid-test/the-master-stays-on-when-its-editor-opens-test`. Update `grid-test/hints-describe-the-clicks-test` (`test/laser_show/ui_test/grid_test.clj:266-286`).
- Files: `views/components/grid_cell.clj`, `views/tabs/grid.clj`, `views/tabs/effects.clj`; D-2 adds a case to `events/handlers/effects.clj:30-51`.
- **Effort** S · **Risk** low (a habit changes; say so in QUICKSTART) · **Tier** 0, after D-1.

**QW2. List drags carry the app's own format (#2)**
- Steps:
  - `setup-drag-source!` puts its payload through `drag-drop-cell/drag-content`, a private DataFormat per drag type (`drag_drop_cell.clj:96-99`), instead of `putString`.
  - The targets accept and drop only `has-payload?` drags (`:195-198`).
  - A drop that moves nothing calls `.setDropCompleted false`.
  - Type-hint the handlers while there (#11).
- Tests: `laser-show.views.components.list-dnd-test/a-text-drag-from-another-app-is-refused-test` (synthetic DragEvents as in probe 3, or `ui/fire-drop!` with `:gesture-source nil`, `test/laser_show/ui_test/testfx.clj:486-521`), and the same over a timeline track header. The existing `list-dnd-test`, `cue-chain-list-test` and timeline track drag tests must stay green.
- Files: `views/components/list_dnd.clj` (the timeline's track headers come with it); lower `test-resources/reflection-baseline.edn` in the same commit.
- **Effort** S · **Risk** low · **Tier** 0.

**QW3. The inspector's numbers through `commit-field`, and finite times in the model (#3)**
- View: `beats-field` (`inspector.clj:26-36`) becomes a `commit-field` whose `:on-commit` reads the text with `events.helpers/parse-number-text` (finite, clamped). A refused entry puts the applied value back.
- Model (a brief, since `timeline/model.clj` writes the show document): `apply-op*` refuses non-finite `:beats`, `:bpm`, `:delta`, `:to`, `:start` and `:duration` (`timeline/model.clj:658-716`). Invariant: every timing number in a show is finite.
- Data: `{:op :set-tempo :bpm ##NaN}` → the cue unchanged; `{:op :set-length :beats ##Inf}` → unchanged; `{:op :set-tempo :bpm 128.0}` → `:timeline/tempo-bpm 128.0`.
- Tests: `laser-show.timeline.model-test/timing-ops-refuse-non-finite-numbers-test` (the probe 6 table); `laser-show.ui-test.timeline-editor-test/inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` (`ui/fill!` "NaN", Tab away, assert the old text and the old value).
- Files: `views/components/visual_editors/timeline/inspector.clj`, `timeline/model.clj`.
- Do it before performance-recording: its model half before Q1 and T1, which add ops to the same `apply-op*`, and its view half before T2, which adds start and length fields to this inspector.
- **Effort** S · **Risk** low · **Tier** 1 (brief), since it touches the show document's ops.

**QW4. The rig strip gets its rows while no laser is selected (#6)**
- Steps: the tab puts whether a card is selected (`subs/active-projector`, `subs.clj:945`, the same test as the "Click a card to set it up" branch at `views/tabs/projectors.clj:764-773`) in the split pane's `:user-data`. `default-divider` (`:786-800`) reads it: no card, the strip gets its max height; a card, `inspector-room` as now.
- Test: `laser-show.ui-test.projectors-layout-test/strip-shows-its-rows-while-no-laser-is-selected-test` at 1000 × 860, using that namespace's `shown?`.
- Files: `views/tabs/projectors.clj`.
- **Effort** S · **Risk** low · **Tier** 0.

**QW5. Polish batch (#7, #8, #13)**
- Name fields apply on focus loss, as `commit-field` does; Escape still cancels (`inline_edit.clj:33-38`, `list.clj:407-412`).
- SHOW LOCK and AUTO send `{:toggle? true}`, and the handlers decide from `:state` (`events/handlers/vibes.clj:107-112`, `vibes/engine.clj:644`). Uniform Scale reads `:fx/event`.
- `preview.clj:433` builds its colour with `colors/with-alpha`.
- `canvas_interaction.clj:376-380` calls `on-scroll` once, with its map: the `ArityException` retry goes.
- `inline_edit.clj` gets a declarative `:on-mouse-clicked`.
- The dead aliases, the unused env and the wrong docstring go.
- Tests:
  - `laser-show.ui-test.dialogs-test/a-cue-name-typed-then-clicked-away-is-kept-test`;
  - `laser-show.events.handlers.vibes-test/show-lock-toggle-reads-the-current-lock-test` (two toggles from one render: unlocked, then locked again);
  - `laser-show.ui-test.canvas-interaction-test/scroll-reaches-the-canvas-consumer-test` (existing) stays green.
- Files: `views/components/inline_edit.clj`, `views/components/list.clj`, `views/tabs/perform.clj`, `views/components/vibe_rotation.clj`, `views/components/visual_editors/custom_param_renderers.clj`, `views/components/preview.clj`, `views/components/visual_editors/canvas_interaction.clj`, `views/components/title_bar.clj`, `views/root.clj`, `views/components/grid_cell.clj`; the two handlers named above.
- **Effort** S · **Risk** low (the SHOW LOCK change touches its handler only, not what the lock refuses) · **Tier** 0.

### Medium refactors

**MR1. A colour-literal gate, then tokens file by file (#9, #10, #12)**
- Step 1, the gate:
  - **NEW** test `laser-show.css.colour-literals-test/no-file-over-its-colour-literal-count-test`. It counts hex literals, `Color/web "#…"` and named colours (`white`, `Color/WHITE`) per file under `views/` and `css/`. `css/theme.clj`, docstrings and comments don't count.
  - It compares with **NEW** `test-resources/colour-literal-baseline.edn` and fails a file over its count, or under it, as `laser-show.reflection-check` does. Palettes that are data go in an allow-list in the test (`zone_group_editor.clj:19-28`, `custom_param_renderers.clj:197-205,413-416`, `scale_canvas.clj:170-172`).
  - It runs in the unit suite, so CI needs no change.
- Step 2, the theme gets what views use:
  - a grey ramp for the timeline, Shows and import surfaces, about six steps replacing the 15 values in #9;
  - status colours (`:status-ok`, `:status-off`, `:status-partial`, `:status-busy`), one dot component the three settings cards share, and the `status-dot-*` classes kept or deleted;
  - canvas tokens in `css/canvas.clj` (grid, axis, handle x/y/both, corners, safe and blocked areas) as cached `Color`s, which also ends #12;
  - classes for the repeated header and hint styles.
- Step 3: one file per commit, each with a before and after headless screenshot named in its message, and its baseline lowered. Then delete the unused classes of #10, checking `str`-built names (probe 7's list).
- Tests: the gate, and `laser-show.css.theme-test/every-token-is-a-colour-test` for the new tokens.
- Files: **NEW** `test/laser_show/css/colour_literals_test.clj` and `test-resources/colour-literal-baseline.edn`; `css/theme.clj`, `css/core.clj`, `css/canvas.clj`, then each file of #9's lists in its own commit; `docs/CSS_COLOR_SYSTEM.md` for the new keys.
- **Effort** gate S; tokens M; the whole migration L in small pieces · **Risk** low in behaviour, visual drift per file; the screenshots catch it · **Tier** 1 (a brief: the gate's rules and the ramp's values).

**MR2. Honest lasers on Perform: a laser strip from the rig cards' thumbnails (#4, #5 P6, part of P5)**
- What: design A's laser strip without the rings. One `preview/output-thumbnail` per projector in `[:rig :order]`, its name and its zone letter, in a row under the meters. It says "Not streaming", "Stale" or "Empty frame" as the rig cards do (`preview.clj:229-259`).
- It reads only what the engines already return (`output-runtime/thumbnail-observation`): no new render, and zones invariant 8 holds.
- Decide with it whether the default preview cells (`state/domains.clj:293-298`) become the master view plus lasers. The cells are saved with each show under `[:config]` (`state/persistent.clj:71-72`), so that half is tier 2. The strip alone is not.
- Tests: `laser-show.ui-test.perform-test/laser-strip-shows-each-laser-in-rig-order-test`, `laser-show.ui-test.perform-test/laser-strip-says-not-streaming-and-stale-test`. Drive them with `laser-show.output.recording-driver`, and take a headless screenshot.
- Files: `views/tabs/perform.clj`, `views/components/preview.clj` (`output-thumbnail` reused as it is), `css/vibes.clj`.
- **Effort** M (about 3 days) · **Risk** low; a second timer per laser at 10 Hz, as the rig cards have · **Tier** 1 · **Needs** the owner to pick A's step 1 (README §5 Q1).

**MR3. Perform pad faces (P1, P3)**
- Tier 0 part:
  - the role colours of the shared language (`designs/01-design-language.md`) on the pads;
  - a learn hint that shrinks to an icon once the pads have been seen;
  - BLACKOUT whole at 1000 px;
  - the guard gap before BLACKOUT, visual only.
- Tier 1 part: "what plays next", once the engine exposes the shuffle's next pick (A's "S" row, vibes engine), and the reactions as chips (`vibe_pads.clj:132-138`).
- Tests: `laser-show.ui-test.perform-test/pads-show-their-role-colours-test`, `laser-show.ui-test.perform-test/hit-shows-its-next-pick-test`, and `laser-show.vibes.engine-test/next-pick-is-the-one-the-press-plays-test` in the engine's area.
- Files: `views/components/vibe_pads.clj`, `css/vibes.clj`, `subs.clj` (`vibe-pad`); the engine part `vibes/engine.clj`.
- **Effort** M · **Risk** low · **Tier** 0, then 1 · **Needs** the owner's direction (README §5 Q1); the engine part needs the vibes engine's owner (area 05).

**MR4. UI test gaps (#14)**
- Steps: add the tests named in QW1–QW4. Then:
  - `laser-show.ui-test.vibes-test/duplicate-and-move-a-vibe-test`;
  - `laser-show.ui-test.rekordbox-import-test/choose-usb-and-xml-open-their-choosers-test` (the chooser effect stubbed);
  - `laser-show.ui-test.modulator-editor-test/keyframe-panel-controls-change-the-keyframes-test`;
  - `laser-show.ui-test.timeline-editor-test/toolbar-toggles-change-the-view-test`.
- Give the dialog name editor an `:id` per dialog (`<dialog>-name-label`, `<dialog>-name-field`).
- Files: the test namespaces named; `views/components/inline_edit.clj` and its three callers for the ids.
- **Effort** M, spread over the items above · **Risk** none · **Tier** 0.

### Larger efforts

**LE1. Live-performance step 1 as one plan (P1, P3, P6, P8)**
- MR2 and MR3 are the view-only half of design A's step 1 (README §4, ≈ 5 wk). The rest of it goes in one tier-2 plan, because it changes BLACKOUT's behaviour and the controller's lights:
  - "Active now" and "N changed · Reset" (M);
  - hold-to-see (M);
  - LED feedback (M);
  - "hold 1 s to come back" for BLACKOUT (S, tier 2: safety).
- Files: `views/tabs/perform.clj`, `views/components/vibe_pads.clj`, `vibes/engine.clj`, the MIDI output path (input/triggers), and BLACKOUT's handling in `vibes/engine.clj:471-490`.
- **Effort** L · **Risk** medium: BLACKOUT is on the safety list · **Tier** 2, as its BLACKOUT part makes the whole plan tier 2 · **Needs** the owner's answers to README §5 Q1, Q2 and Q5.

**LE2. One stage for Projectors and Zone Groups (P4, P5)**
- Design E's setup half (≈ 4–5 wk). Its x and row per laser are a rig-file change: tier 2 (`state/rig_file.clj`).
- No view-only slice past QW4 and E's status vocabulary.
- Files: `views/tabs/projectors.clj`, `views/components/rig_strip.clj`, `views/tabs/zones.clj`, `state/rig_file.clj` and `state/migration.clj`.
- **Effort** L · **Risk** medium (a saved-file change) · **Tier** 2 · **Needs** README §5 Q6 (how many lasers, laid out how).

## 4. Suggested order of work and dependencies

1. **QW1** once D-1 and D-2 are answered: it is the one finding that can change the light on stage. A test first, then the gesture.
2. **QW2** and **QW3**: data bugs with a repro. QW3's model half goes before performance-recording Q1 and T1, which add ops to `timeline/model.clj`'s `apply-op*`; its view half before T2, which adds start and length fields to the inspector.
3. **QW4**, **QW5** and the list half of #11: small, independent.
4. **MR1** step 1 (the gate) on its own, so later work can't add literals. Then its token steps, one file at a time. Do `css/timeline.clj` and `css/canvas.clj` before performance-recording T2, so T2's take-lane colours land as tokens.
5. **MR2**, then **MR3**, once the owner picks A's step 1. **LE1** after them, with its tier-2 BLACKOUT part.
6. **MR4** alongside each of the above.

**Dependencies on the other areas**

| Item | Needs from |
|---|---|
| QW1 (D-2, a Master that refuses a click) | events/state: `events/handlers/effects.clj:30-51` |
| QW3 (finite times) | events/state or whoever owns `timeline/model.clj`; it collides with performance-recording Q1 and T1 (same `apply-op*`) and T2 (the inspector) |
| MR2 (laser strip) | output pipeline: `output-runtime/thumbnail-observation` stays the honest "last driver return" (reactivity 18); `laser-show.output.recording-driver` for tests |
| MR3 (next pick) | input/triggers (the vibes engine, `vibes/engine.clj`) |
| MR1 (gate) | testing/build/tooling: another baseline file beside `reflection-baseline.edn` |
| #11 (reflection) | testing/build/tooling: lower `test-resources/reflection-baseline.edn` in the same commit |
| LE1 BLACKOUT "hold to leave" | safety owner's yes (AGENTS.md § Safety Stage: BLACKOUT is tier 2) |
| none from animation/effects | – |

**Candidate plans**

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| 1 | A double-click on a filled cell edits it without playing or toggling it; the Master can't be clicked off | 01 #1 | 0 | S | yes | owner: D-1, D-2 |
| 2 | List drags use the app's private drag format and refuse foreign text | 01 #2, #11 (list_dnd) | 0 | S | yes (synthetic DragEvents) | – |
| 3 | Timeline inspector numbers through `commit-field`; timing ops refuse non-finite numbers | 01 #3 | 1 | S | yes (unit + TestFX) | before performance-recording Q1, T1 and T2 |
| 4 | The rig strip shows its rows while no laser is selected | 01 #6 | 0 | S | yes | – |
| 5 | Polish: names apply on blur, toggles from state, the leftovers of F10/F19/F22 | 01 #7, #8, #13 | 0 | S | yes | – |
| 6 | Colour-literal baseline test, then theme tokens (grey ramp, status, canvas) file by file; delete dead classes | 01 #9, #10, #12 | 1 | gate S, rest M–L | yes (+ headless screenshots) | – |
| 7 | Laser strip on Perform from the rig cards' thumbnails (A's honest tiles) | 01 #4, #5 (P6, P5) | 1 | M | yes (recording driver) | owner: README §5 Q1 |
| 8 | Perform pad faces: role colours, fit, guard gap; then the next pick and reaction chips | 01 #5 (P1, P3, P8) | 0, then 1 | M | yes | owner: README §5 Q1; vibes engine owner |
| 9 | UI tests for the gaps in #14 and ids for the name editor | 01 #14 | 0 | M | yes | – |

## 5. Needs hardware or a display

The first two aren't among H1–H12; both fit the desktop sitting of H2, H5, H10 and H11. The third joins H1.

- **A real drag from another app** (after plan 2): drag a line of text from TextEdit or Notepad onto a cue chain list. The list refuses it, and the other app keeps its text. Probe 3 proves the handler with synthetic events only; the platform's MOVE bookkeeping needs a real desktop, as H2 does.
- **Perform from two metres, in the dark** (P1, plans 7 and 8): whether the pad faces and the laser strip read at a glance needs a real screen in a dim room. Headless screenshots show only the layout.
- **The laser strip against the lasers** (plan 7): whether a tile matches what its laser draws is part of H1 step 3 (zones on real projectors). Run plan 7 before that sitting, so it can be checked there.
