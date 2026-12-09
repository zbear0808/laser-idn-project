# 03 Architecture lens: UI read side and events/state

**Status:** Review (2026-12-09)   **Read at:** `8bc1b89c` (branch `shrink-review/review`; = `e842569c` + the brief)
**Lens:** `architecture-review` skill, perspectives 01 (`subs.clj`, `views/**`, `css/**`) and 02 (`events/**`, `state/**`, `app.clj`, `common/**`). Shrink focus: shallow modules, pass-through namespaces, one concept spread over several namespaces, handler families a deeper module would collapse.
**Method:** *Ran* the churn ranking (`git log --since="2 months ago" --name-only`), `clj -M:callgraph graph` once (to `/tmp/shrink-arch/cg`, outside the repo), then `ns-single` and `dead` against that graph; *Ran* rg over every require in `events/handlers/`, `state/`, `common/` against the kondo `device-io` pattern; per-var caller counts for `state/extractors.clj`; `wc -l`. *Read* the modules named below. No test run: no claim here depends on a test's outcome.

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## 1. Summary

At module level this area is already tight. The callgraph finds 16 test-only or dead vars in it, and most are deliberate seams. The 38 single-user namespaces are one component per file, not pass-throughs. `canvas_interaction`, `drag_drop_cell`, `events/helpers`' clipboard functions and the pipeline middlewares are deep modules. The biggest structural shrinks in scope are still the ones the 2026-12-07 consolidation review found. Most of them are still open at `e842569c` (§ 6), so that plan is still the main lever: about **1,100 src lines** in this area still unlanded. They include two pass-through layers that pass the deletion test (`effect_params.clj`, `effect_param_ui.clj`), which `ns-single` confirms: each has exactly one requirer. This lens adds **five new findings, about 130 src / 15 test lines**, counted by eye from `wc` and line ranges:
- the switch-pad family's view shell, written out again in `zone_map_pads.clj`;
- the document's shape, written in three namespaces;
- a one-event handler namespace;
- the tab table written twice;
- two handler → device-namespace edges that kondo doesn't stop.

## 2. Findings

### A1. The switch pads: `zone_map_pads.clj` repeats the shell `pattern_pads.clj` already factors. **Strong** (four users, a copy in the same file) · saves ~70 src (views) + ~6 src (subs) · Severity **Med** · *Read*

- **One concept, two files.** A "switch pad" is the same control four times: map pad, CYCLE, pattern pad, STEP. Each is a label that takes the press and has a context menu (Switch on the bar, then the learn items), in two sizes:
  - `:large`: a v-box of name, state line and keys;
  - `:small`: one text with `●` / `◌`.

  Each sits in a Grid-tab strip and in a Perform-tab row. `pattern_pads.clj` factors the shell (`shell` `:94-104`, `large` `:106-119`). `zone_map_pads.clj` writes it out by hand twice, in `map-pad` `:116-171` and `cycle-pad` `:198-249`, and both copies carry the same 22-line large layout (`:141-166` and `:221-246`).
- **Exact copies across the two files:**
  - `state-text` (`zone_map_pads.clj:62-68` = `pattern_pads.clj:61-67`);
  - the "Switch on the bar" check item (`zone_map_pads.clj:83-92` `bar-item`; the same thing inline in `pattern_pads.clj:72-81`);
  - the small text `(cond active? (str "● " name) pending (str name " ◌") :else name)` (`zone_map_pads.clj:122`, `pattern_pads.clj:145`);
  - the strip (`map-strip :251-268` / `pattern-strip :191-209`: a label, then pads, hidden when not shown);
  - the row (`map-pad-row :270-289` / `pattern-pad-row :211-230`: a title, then an h-box of `:large` pads with `:h-box/hgrow :always`).
- **Edge:** `pattern_pads` requires `zone_map_pads` only for `#'redraw-blink!` (`pattern_pads.clj:138`).
- **The subs repeat the pad status** three times (`subs.clj:1340-1341`, `:1553-1554`, `:1582-1583`): `:pending (when (= id …) (if (:bar? pending) :bar :beat))` and `:bar? (true? (fx/sub-val context get-in [:config <pads> id :bar?]))`.
- **Interface before:**
  - `zone_map_pads`: `map-pad`, `cycle-pad`, `map-strip`, `map-pad-row`, `redraw-blink!`, `chip-tooltip`, `cycle-tooltip`;
  - `pattern_pads`: `pattern-pad`, `step-pad`, `pattern-strip`, `pattern-pad-row`, `redraw-count!`, `tooltip`;
  - the private shells, three times over.
- **Interface after:** the same public vars, plus one NEW `views/components/switch_pad.clj` (~45 lines with its header):
  - `shell [{:keys [id classes pointer menu user-data]}]`, `large [desc {:keys [min-width pref-width]} children]`, `state-text`, `bar-item [node-id address on-change]`, `small-text`;
  - `strip [{:keys [id label shown? children flow?]}]` and `row [{:keys [id title shown? spacing children]}]`;
  - `redraw-blink!`, moved here so `pattern_pads` stops requiring `zone_map_pads`.

  The class prefix (`zone-map-pad` / `pattern-pad`) and the widths (110/160 vs 90/130) are arguments, so every id, class and size stays as it is. In subs, one private `(pad-switch context config-key id pending match?)` gives `{:pending :bar?}`.
- **Counted:** ~197 lines in the eight copied blocks become ~55 call lines, plus the new ~45-line ns. Net about −70 in views and −6 in subs. These are by-eye line ranges, not a prototype.
- **Tests that become its surface:**
  - `laser-show.views.components.zone-map-pads-test`, `pattern-pads-test` (the tooltip tables from `2ec27ac5`), `views.zone-patterns-desc-test`, `views.tabs.perform-test`, `views.applied-controls-test` (the `[:zone-map-pad id :bar?]` / `[:pattern-pad pad :bar?]` addresses);
  - UI: `zones-test`, `zone-patterns-test`, `keyboard-trigger-test`.
- **Goes with:** consolidation 01 F2's CSS row (`css/zones.clj` `pad-rules prefix large-padding`) and 02 F7's handler table. Together they give the pad one shape at each layer: view, CSS, sub, handler.

### A2. The document's shape is written in three namespaces. **Worth exploring** (pays if the saved or undoable state keeps growing: `domains.clj` has 100 commits in two months, `persistent.clj` 53) · ~25 src / ~10 test · Severity **Low–Med** · *Read*

- **What a show is, path by path** (saved? which file? undoable? show or rig?) is written:
  1. as `persistent-state-mapping` (`state/persistent.clj:54-92`), with `:owner`, `:keys` and `:merge-defaults?`;
  2. as `history/document-roots` plus the hand-picked `extract-document-state` (`state/history.clj:72-92`, which picks `:timing {:bpm}`, `:grid {:size :column-targets}` and `:zones {:labels}` again), the path lists inside `show-content-changed?` / `rig-content-changed?` (`:171-188`), and the policy table in the ns docstring (`:21-37`);
  3. as `rig-file/rig-paths` (`state/rig_file.clj:24-28`), whose docstring says it must agree with (1). A test checks that it does (`test/laser_show/state/rig_file_test.clj:34-36`, `:53-58`), and `test/laser_show/state/persistent_test.clj:633` keeps a fourth copy.

  `differs?` is the same 3-line fn at `history.clj:99-101` and `rig_file.clj:78-79`.
- **Why it matters:** a new saved field means editing three namespaces and a test that checks two of them agree. That is the "one concept spread" and "agreement test" shape the skill names.
- **Proposal:** one data table in `state/domains.clj`, where the defaults already live (it is required by both `rig_file` and `persistent`):
  - each entry is `{:path :file :owner :keys :merge-defaults? :undo #{:show :rig :prefs :live}}`;
  - `persistent-state-mapping`, `rig-paths` and history's `document-roots` / extract keys become reads of it;
  - the docstring's policy table becomes the data;
  - the agreement test and `persistent_test`'s copy read the table.

  Keep history's live-ignoring equivalence (`equiv-ignoring-live?`, `:effect-chains :active?`) and the prefs split as code: those differ on purpose.
- **Interface:** before, three vars in three files plus a test of their agreement; after, one table and three derived vars with the same names (callers unchanged).
- **Tests:** `rig-file-test`, `persistent-test`, `history-test`, `history-walk-test` (default seed), `open-sweep-test`, `show-lock-test` (its `extract-document-state` checks).
- **Owner question (planning-guide rule 13):** is the undo/unsaved policy meant to stay prose in `history.clj`, or become data beside the defaults? ★ data.

### A3. `events/handlers/files.clj` is one event, Save's last step, away from Save. **Worth exploring** · ~20 src / ~3 test · Severity **Low** · *Read*

- `files.clj` (30 lines) handles only `:project/mark-clean`, and its one src sender is the save effect (`events/core.clj:320`). Everything else about Save is in `menu.clj` (`save-to :237`, `handle-file-save* :255-293`, the confirms).
- **Deletion test:** the body (8 lines) moves to `menu.clj`; the ns header, docstring, `handle` and its router line go. Locality improves: Save is then in one file.
- **Dead branch:** the no-`:file-path` branch (`files.clj:16-18`, which does `history/mark-clean` and `:last-saved`) has no src sender: `effect-save-project` always passes `:file-path`. Only `test/laser_show/events/menu_file_handlers_test.clj:1017` reaches it, and that assertion goes with it.
- **After:** `:project/mark-clean` stays the event's name. `handlers.clj:70` routes `"project"` to `menu/handle`. `menu_file_handlers_test.clj:1016`, `:1023` and `:1050` call `menu/handle`.
- `registries.clj` (22 lines, one event) is the same shape, but it has no better home (`[:backend :registries]` belongs to no other handler ns), so it is kept: see Rejected.

### A4. The main window's tab table, written twice in `views/root.clj`. **Strong** (two copies plus a third list) · ~10 src · Severity **Low** · *Read*

- `tab-content` (`root.clj:62-75`) is a `case` from tab id to view, and `main-tabs` (`:77-86`) lists the same eight ids with labels. `main-content` hard-codes the tabs without a preview, `#{:vibes :projectors :zones :settings}` (`:117`).
- **Proposal:** one `main-tabs` vector, `[{:id :grid :label "Grid" :view grid-tab/grid-tab :preview? true} …]`. `tab-content` becomes a lookup, `tab-bar` maps `select-keys`, and `show-preview?` reads `:preview?`. The unknown-tab label stays as the fallback.
- `domains.clj:159`'s field doc names `main-tabs` already.
- **Tests:** `main-window-test`, `toolbar-test`, `app-lifecycle-test` (the tab switches), `views.root`'s desc tests if there are any. Tech-debt/12 P4 also edits `root.clj` (`layout-config`): land it after P4, or in the same branch.

### A5. Two handler namespaces require device namespaces, and kondo doesn't stop it. **Strong** (a real dependency leak) · ~0 now, −15 with tech-debt/08 B · Severity **Low** (a gate, not lines) · *Ran* rg against the `device-io` pattern

- **The rule:** AGENTS.md says handlers are pure, and kondo's `handlers` group bans their I/O calls. Yet no rule stops a handler from loading a device namespace.
- **The two edges** (no others in `events/handlers/`, `state/` or `common/`):
  - `events/handlers/timing.clj:23` → `laser-show.input.link`, for `should-follow-bpm?`, `bpm-changed?`, `aligning?` (pure) and `enable-link!`/`disable-link!` (an `assoc` and a log line);
  - `events/handlers/input.clj:41` → `laser-show.input.osc`, for `osc/default-mappings` (data, `:221`).
- **Fix:**
  - a kondo rule, `handlers {:linters {:discouraged-namespace {device-io …}}}` in `.clj-kondo/config.edn:182`, with a message like the others ("Handlers are pure: the decision goes in input/status or a pure input ns; the device ns stays the effect's");
  - move `default-mappings` and the three link predicates to `input/status.clj` (or a pure `input/link_policy.clj`);
  - tech-debt/08 B already turns `enable-link!`/`disable-link!` into data fns (`08-device-sessions.md:124`). Do the move in that branch, and the rule right after it.
- **Near misses, noted, not proposed:**
  - `events/handlers/output_sync.clj:11` loads `backend.output-runtime` (the module that owns every engine) for its pure `wanted`;
  - `state/domains.clj:18` and `events/handlers/projector.clj:33` load the IDN encoder (`idn.stream`) for `IDN_PORT` and `DEFAULT_SCAN_RATE`.

  Neither is on the kondo list. Moving `wanted` touches the output path, which tech-debt/06 owns.

## 3. Proposed work

**Quick wins (S, one commit each, focused tests only)**
1. A4, the tab table. Tests: `main-window-test`, `toolbar-test`. Effort S, risk low.
2. A3, folding `files.clj` into `menu.clj` and dropping the dead branch. Tests: `menu-file-handlers-test`, `menu-system-handlers-test`. Effort S, risk low.

**Medium refactors**
3. A1, the switch pads:
   1. new `switch_pad.clj`, with `redraw-blink!` moved into it;
   2. `pattern_pads` on it (it already has the shape);
   3. `zone_map_pads` on it;
   4. subs' `pad-switch`.

   Diff each pad's desc before and after with the desc tests (`zone-patterns-desc-test`), then run the two UI namespaces. Land it with consolidation 01 F2's zones CSS and 02 F7 in one "pads" lane. Effort M, risk low: no id, class or event changes.
4. A5, the kondo rule, once tech-debt/08 B has moved the link fns. Effort S.

**Larger efforts**
5. A2, the document table, after the owner's answer. Run the 200-seed history walk on the merged tree, as the integrator. Effort M, risk medium: Open, New and undo all read it.

## 4. Order and dependencies

- **Consolidation review (2026-12-07):** most of this area's saving is still its 01 and 02 items (§ 6). A1 shares a lane with 01 F2 (zones CSS) and 02 F7 (pad handlers and binding subs). Land 02 F2 (`effect_params.clj`) and 01 F4 (`effect_param_ui.clj`) before anyone adds to those layers.
- **Tech-debt:**
  - 08 B before A5;
  - 12 P4 (`root.clj`) before or with A4;
  - 10 P4 ("one table" of event classes) is the same "one table" idea as A2, for events, so the two shouldn't share a table. A2's is state paths, 10's is event types.
  - 11 keeps the `subs.clj` split Future; nothing here needs it.
- **Other lenses in this run:** A1 touches `subs.clj` (two lines per sub). A subs-focused lens owning `subs.clj` should take that hunk, or leave it to the pads lane.
- **Safety stage / oracles:** nothing here touches them. `events/safety_guard.clj` was read only for its pipeline place.

## 5. Rejected (the deletion test kept them, or they don't shrink)

- **The two-level event routing** (`handlers.clj`'s domain `case`, then each ns's `handle` `case`; 31 such fns, ~330 one-line arms): a table is the same length, and the routing contract test reads the `case` forms (tech-debt E6, consolidation 02 Rejected).
- **Splitting `subs.clj` (2,763 lines, 214 public subs):** a split moves lines, it doesn't cut them, and tech-debt/11 keeps it Future. Subs stay fine-grained (brief).
- **`subs/undo-label` etc. calling `history/undo-label`:** `history/undo-label` and `redo-label` are test-only (callgraph `dead`; 99 test refs), which is the "interface is the test surface" sign. But the subs read the stacks by path on purpose, and reading `:history` whole would make them coarser. Saves ~4. Kept.
- **`state/extractors.clj` as a whole ns:** after consolidation 02 F5 and F9 it keeps `bpm`, the finite tempo read with 12 callers (deep: it hides the bad-value rule), and `active-cues`, `resync-rate`, `link-data`, `link-sync-enabled?`, `project`. AGENTS.md names it as the backend's reader.
- **`state/rig_load.clj` (29 lines, one fn, one caller `app.clj`):** it is pure and tested through its own interface. Folding it into `rig_file.clj` saves only its header (~7).
- **`events/handlers/registries.clj`, `dev.clj`, `connection.clj`:** each is its domain's whole handler. No other ns owns `[:backend :registries]` or the dev effects, so folding them would hurt locality.
- **`list_dnd.clj` vs `drag_drop_cell.clj`:** already layered. `list_dnd` builds on `dd/drag-content`, `has-payload?` and `read-payload`.
- **`views/components/gesture.clj` vs `visual_editors/timeline/gesture.clj`:** different jobs (the press-as-undo-step lifecycle vs the timeline's pure drag state machine).
- **The canvas editors** (`rotate`/`scale`/`spatial`/`curve`/`hue_canvas.clj`): `canvas_interaction.clj` is already the deep module (`interactive-canvas`, `nearest-within`, `draw-handle!`). Only the axes copy is left (consolidation 01 F16).
- **`views/tabs/grid.clj`, `effects.clj` (23–30 lines):** configs of `generic-grid-tab`. Deleting them moves the same maps into `root.clj`.
- **Pipeline middlewares filed under `events/handlers/`** (`output_sync.clj`, `rig_autosave.clj`): small, one job each, tested alone. A move renames, it doesn't shrink.
- **`handle-event-pipeline`'s 30-line docstring** (`events/core.clj:746-777`): it repeats each middleware's own docstring, but it is the one place that gives the order. A doc edit, not structure; left to tech-debt/04, which owns `events/core.clj`.
- **Literal `[:chains :effect-chains [col row] :items]` paths** (28 sites): each one is shorter than the `chain-paths/chain-config` call that would replace it. Only the *fallback* encodings are worth removing (consolidation 02 F9, § 6).
- **The window-title builders** (`zone_pattern_editor.clj:19`, `step_grid_editor.clj:26`, `dialogs/common.clj:20`): different words. A shared "cue key as text" saves ~5.
- **`events/handlers/input.clj` (589 lines; MIDI, OSC and learn):** it already shares `request`, `latest?` and `answered`. Splitting it doesn't shrink.
- **A generic `:ui/set` event for the one-path UI setters:** it would lose each event's history label and show-lock class (tech-debt/10).

## 6. Prior findings (consolidation review 2026-12-07), status at `e842569c`

| Id | Status | Evidence |
|---|---|---|
| 02 F1 `Parameters:` blocks | still open | rg counts: `keyframe.clj` 26, `effect_params.clj` 14, `chain/params.clj` 9, `serialization.clj` 4, `state/core.clj` 3 |
| 02 F2 `effect_params.clj` under `chain/params.clj` | still open; **Strong**, confirmed by this lens | `ns-single`: one requirer (`chain.params`, 7 refs); `chain/core.clj:16-66` is still a 13-arm forwarding `case`, which could fold into the merged ns too (~15 more) |
| 02 F3 non-strict zip reader | fixed | no `:strict?`, `ZipInputStream` or `ensure-parent-dirs` in `state/serialization.clj` |
| 02 F4 four keyframe setters | still open | `keyframe.clj:139`, `:362`, `:383`, `:401` |
| 02 F5 one-line extractors | partly open | `link-bpm`, `project-file`, `link-connected?` gone; `window-config`, `beat-index`, `grid-size`, `active-tab`, `clipboard`, `dialogs`, `streaming-data`, `project-dirty?` read only by `subs.clj`; `projectors` and `projectors-items` now have **no** caller (callgraph `dead`); `config`, `timing`, `playback`, `ui`, `grid`, `backend` are internal only |
| 02 F6 dead subs | fixed | none of the eight names is in `subs.clj` |
| 02 F7 pad handler families, binding subs | still open | `map-pad-bindings :1293`, `pattern-pad-bindings :1529`, `vibe-role-bindings :2043`, `vibe-fader-bindings :2451`; A1 adds the view and sub-status layer |
| 02 F8 who-uses-this-ref ×5 | still open | `zone_groups.clj:207-209`, `:246-248`; `projector.clj:427-429`, `:461` |
| 02 F9 `list.clj` item resolution | still open | `handlers/list.clj:21-43`. The `on-change-params` arm hand-codes `[:chains domain entity-key :items]`, which disagrees with `chain-config` for `:timeline-*` and `:cue-zone-patterns`. It is unreachable today, because all five `list-editor` callers send `:items-path` (`effect_chain_editor.clj:103`, `cue_chain_editor.clj:265`, `:282`, `projectors.clj:438`, `timeline/header.clj:179`), so it is a dormant wrong copy: delete it with `ex/resolve-items-path`, `chain-items` and `chain-ordered-ids` |
| 02 F10 dead `defstate` keys | fixed | none of the keys is in `domains.clj` |
| 02 F11 atomic EDN writes ×3 | still open | `persistent.clj:532` still does a bare `ATOMIC_MOVE`; `rig_store.clj:134` `move-into-place!` |
| 02 F12 chase toggles ×2 | still open | `grid.clj:38-48`, `shows.clj:45-55` |
| 02 F13 `pop-undo`/`pop-redo` | still open | `history.clj:579`, `:598` |
| 02 F14 small copies | still open | `chosen-target` at `cue_chain.clj:132` and `zone_maps.clj:23`; `event-show` at `recording.clj:46` and `timeline.clj:71` |
| 02 F15 `app.clj` try blocks | still open (Speculative) | not re-read |
| 01 F1 `list.clj` senders | still open | 10 `dispatch-*!` fns; `build-style-classes :202` |
| 01 F2 CSS variants | still open | `css/list.clj:130` still re-writes `.group-header.group-header-drop-before` |
| 01 F3 learn menus, rows | menus fixed; rows open | `learn-menu-items` used by the pads and `grid_cell.clj:246` (`3facca27` and earlier); `vibe_controls.clj:21` `control-row` and `:98` `fader-row` remain |
| 01 F4 `effect_param_ui` pass-through | still open; **Strong**, confirmed by this lens | `custom-param-renderer-internal` at `effect_parameter_editor.clj:44`; re-export aliases at `effect_param_ui.clj:24-32`; `ns-single`: one requirer |
| 01 F5 settings card shell | still open | no `settings-card` anywhere |
| 01 F6 modulatable editor shell | still open | no `modulatable-editor` |
| 01 F7 labelled rows | still open | no `labelled-choice` or `field-row` |
| 01 F8 combo cell fns | still open | 25 `:button-cell` sites in views |
| 01 F9 `unsaved_confirm` bodies | still open | `unsaved_confirm.clj:28`, `:68` |
| 01 F10 icon buttons | still open | `timeline_editor.clj:447`, `device_chain.clj:29`, `now_playing.clj:114` |
| 01 F11 MTC chip ×2 | still open | `tabs/shows.clj:56`, `timeline_editor.clj:469` |
| 01 F12 `clip-section` copies `timing-grid` | still open | `inspector.clj:98`, `:166` |
| 01 F13 placeholder ×3 | still open | "Select an effect from the chain" at `effect_chain_editor.clj:55`, `cue_chain_editor.clj:71`, `effect_parameter_editor.clj:199` |
| 01 F14 `show_table` defs and guards | defs fixed; guards open | no `describe-*` defs; `(nil? (:id row))` at `show_table.clj:274`, `:288`, `:322`, `:383` |
| 01 F15 rename fields | still open (waits for tech-debt/12 P3) | not re-read |
| 01 F16 canvas axes ×2 | still open | `spatial_canvas.clj:51`, `scale_canvas.clj:76` |
| tech-debt/11 P2 (dead subs list) | stale, now done | consolidation 02 F6 landed; P2's list should be closed |
