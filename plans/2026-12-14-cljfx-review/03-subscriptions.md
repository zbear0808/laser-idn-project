# Lens B: subscriptions

**Status:** Review (2026-12-14)   **Verified against:** 4e9fd7bd   **Branch:** cljfx-review/review
**Scope:** `subs.clj`, `subs/**` (2,431 lines) and how every view in both halves reads them (`views/**`, 23.6k lines).
**Authority:** cljfx 1.10.6 `cljfx/context.clj` and `cljfx/lifecycle.clj` (read from the jar), and `docs/CLJFX_STATE_MANAGEMENT.md` § Reactive state in this app.

## 1. Summary

The subscription layer is in good shape. Every one of the 378 reads in views goes through the component's own `:fx/context` (342 `sub-ctx`, 36 narrow `sub-val`). No view passes a context down. No sub reads an atom or the clock. No lazy sequence reads the context after the render returns. Parameterised subs take small literal args. The existing render-count tests (`whole_map_reads_test`, `chain_editor_subscriptions_test`, `child_context_retention_test`) already pin most of the hot paths.

What's left is a handful of places where a sub, or a value passed down as a prop, carries more than the view shows. The result is that a component re-renders on every parameter-drag tick (B-1, B-2, B-3; all three confirmed with a probe). A few subs also do O(n) or O(n²) work on edits that don't affect their answer (B-5, B-6, B-7). None of these puts wrong data on screen. Y-7, Y-8 and Y-13 in `ui-consolidation-review/06-css-subs.md` already cover rig-world duplication, the copied binding subs and the whole-map `get-in`s, so they are not repeated here.

**How cljfx invalidates, in brief.** This is the basis for every severity below (`cljfx/context.clj`):
- A `sub-val` entry has `::context` deps, so its fn re-runs against the new map on every `swap-context` for each live entry.
- A `sub-ctx` entry re-runs only when one of the deps it recorded is no longer `=`.
- A component body is itself `(sub-ctx context call-context-fn desc)` (`lifecycle.clj:525-538`). It re-runs when its desc (its props) changes or when a dep it read changes.

So a prop or a dep that holds more than the view uses makes the view re-run whenever the extra part changes.

## 2. Findings

### B-1. A cue grid cell re-renders on every parameter edit of its own cue. Med · *Ran*
- **Where:** `subs.clj:173-185` (`cell-display-data`) merges `:cue-chain cue-chain-data`, the whole chain with every item's params, into the map that `grid_cell.clj:216-284` hands to `generic-grid-cell` as `:display-data`.
- **Nobody reads it:** no view reads `:cue-chain` from it (grep of `views/`). The label comes from `grid-content`'s keys (`cue_chains.clj:60-72`). `cell_trigger_editor.clj:26` reads only `:name`. Only `subs_test.clj:29,40` asserts the key.
- **Probe:** a `harness/each-render` run of `grid-cell` [0 0] with one param change in that cue's item ran `grid-cell` 1 and `generic-grid-cell` 1. That is the whole cell: its context menu, learn items and drag handlers rebuilt.
- **Why it matters:** while the Cue Chain Editor is open and a slider or drawn editor drags, the main window's cell re-renders on every tick. The docs' rule is that a sub returns what its view shows (§ Reactive state, Cache size).
- **Fix:** drop `:cue-chain` from `cell-display-data` and from `subs_test.clj`'s expected maps. The rest of the map is equal across param edits, so the cell will stop re-running. Effort S.

### B-2. An effects cell re-renders on every parameter edit, because its tooltip is derived in the view. Low · *Ran*
- **Where:** `grid_cell.clj:334-344` `effect-lines` is a helper the component calls. It subscribes to `stored-effect-cell`, whose `:leaves` are the full effect maps with params (`chains.clj:125-136`), and builds the tooltip lines in the view.
- **Probe:** one `:x-scale` change on a `:scale` effect in [0 0] ran `effects-cell` 1. `generic-grid-cell` didn't run, since the adapted data was equal.
- **Fix:** a sub `effect-cell-lines [context col row]` in `subs.clj` returning the vector of strings. The cell reads that, so it re-runs only when a zone-pattern or reroute param or a group name changes. Effort S.

### B-3. The chain editors pass the whole dialog session down to every parameter editor. Med · *Ran*
- **Cue Chain Editor:** `cue_chain_editor.clj:182,200,250-257` builds `effect-dialog-data (merge dialog-data item-effects-ui {...})` and passes it as `:dialog-data` through `item-effect-parameter-editor`, then `effect_parameter_editor.clj:25,40,103`, then `effect_param_ui.clj:23,59`, then `custom_param_renderers.clj:380-383`.
- **The others:** `effect_chain_editor.clj:36,108` and `timeline/device_chain.clj:84,128` do the same.
- **What the leaves use:** only `[:ui-modes <effect-id or path>]`.
- **Probe:** switching the preset bank tab (`:active-preset-tab`) re-ran `item-effect-parameter-editor` and `effect-parameter-editor`, 8 bodies in all. Toggling rename (`:editing-name?`) re-ran 5, including the parameter editor.
- **Why it matters:** the docs' Child components rule says a child subscribes or gets just what it uses. The incoming description is the cache key, so a prop that carries unrelated session keys re-renders the subtree, including the drawn editors, on every unrelated dialog edit.
- **Fix:** pass `:ui-modes (:ui-modes effect-dialog-data)` (or the one `ui-mode`) instead of `:dialog-data`. Change the four readers to `(get ui-modes k)`. Effort S–M (5 files; `chain_editor_subscriptions_test` gets a case for a tab switch).

### B-4. `dialog-data` returns the whole dialog map, so one-key readers re-run on any key's change. Low · *Read*
- **The sub:** `subs.clj:442-449` returns `(dissoc dialog :open?)`.
- **Readers that use one or two keys:**
  - `quantize_settings.clj:24` and `timeline_cue_editor.clj:124`: `:show-id`;
  - `cue_chain_editor.clj:344` and `effect_chain_editor.clj:126`: `:col :row`;
  - `rig_report.clj:19,38,200,239`;
  - `step_grid_editor.clj:46,112`.
- **Why it costs:** the timeline dialog's map also holds `:effect-ui` (the device chain's list state, `animation/chain_paths.clj:23-24`). So every selection in the device chain re-runs `timeline-cue-editor-content` (which only uses `:show-id` and `:editing-name?`) and the dialog stage component.
- **Fix:** a `dialog-value [context dialog-id k]` sub (`fx/sub-val context get-in [:ui :dialogs dialog-id k]`) for those readers. Keep `dialog-data` for forms that really show the whole map. Effort S.

### B-5. The Shows table's TC ⚠ costs O(rows × shows) on every show edit. Med · *Read* (cost unverified)
- **Where:** `subs/shows.clj:85-90` `show-timecode-problem [context show-id]` reads all of `[:chains :shows]` and calls `shows/timecode-problem`. That runs `enabled-ranges` over every show (`timeline/shows.clj:160-183`, a `tc-range` per MTC show) for each show-id asked.
- **Callers:** each visible table row's `tc-problem` cell (`show_table.clj:317`) and the timeline inspector (`inspector.clj:317`).
- **Why it costs:** any show edit dirties all of them, including each clip drag in the Timeline Editor while the Shows tab is mounted behind it. With N shows and R visible rows, that is R × N range computations per tick.
- **Fix:** one `timecode-problems` sub, `{id problem}`, from a single `enabled-ranges` pass per shows change. `show-timecode-problem` becomes `(get (fx/sub-ctx context timecode-problems) id)`. Effort S–M; `shows/timecode-problem` keeps its tests, and a new `subs/shows` test checks the map.

### B-6. `recorded-audience-clips` builds its world from the whole `:config` and `:grid`. Low · *Read*
- **Where:** `subs/timeline.clj:72-77` `audience-slice` reads `(fx/sub-val context k)` for `:projectors :virtual-projectors :zone-groups :rig :grid :config`, and `recorded-audience-clips` (`:138-146`) feeds it to `audience-clip-ids`.
- **When it re-runs:** while a show has an unguarded recorded clip, any `:grid` write re-runs `library/audience-groups` plus `audience-cue?` per clip for the open Timeline Editor (`timeline_editor.clj:524`). That includes every cue press, since `handlers/grid.clj:57` sets `[:grid :selected-cell]`. Any `:config` write does the same (window size, grid split, a learn).
- **The narrower slice already exists:** `subs/vibes.clj:124-133` `vibe-audience-routing` is that rule's slice (`[:grid :column-targets]`, `[:config :default-target]`), and it says so in its docstring.
- **Fix:** `(audience-clip-ids (fx/sub-ctx context vibe-subs/vibe-audience-routing) items)`, and delete `audience-keys` and `audience-slice`. Effort S. This is the same shape as Y-7: one rig or audience world sub.

### B-7. The Vibes tab badge keeps a full lint live on every tab, and a cue param drag re-lints. Low · *Read* (cost unverified)
- **Where:** `root.clj:77` reads `vibes-tab-label`, which reads `vibe-lint`, then `lint-world` (`subs/vibes.clj:353-371`).
- **What it pulls in:** `vibe-owned-chains` puts every slot cell's full cue chain in (`slot-chains` → `cue-cell-chain`). So a param drag on any cue a vibe uses re-runs `library/lint`: `audience-groups` plus `vibe-problems` per vibe (`vibes/library.clj:541-566`) on each tick, whichever tab is open.
- **Fix:** give `lint-world` a per-cell projection that drops params, if `vibe-problems` reads only targets, zone patterns and content. Or leave it and measure first; the lone timing agent should profile before anyone changes it. Effort M.

### B-8. Two dialogs derive rig data in the view, and run it with `sub-val` against the whole state. Low · *Read*
- **rig report:** `rig_report.clj:76-92` `report-inputs` and `:100-103` `lasers-in-order` are fns of the whole state, read with `(fx/sub-val context …)` (`:91`, `:199`). They re-run on every swap while the dialog is mounted, and `lasers-in-order` maps every projector and builds a fresh vector each time.
- **Zone Groups tab:** `zones.clj:284-288` `audience-names` computes the same "lasers in rig order, with names and audience flags" by hand.
- **The docs say:** `sub-val` is for cheap, narrow lookups, and `sub-ctx` is for derived values (§ Reactive state).
- **Fix:** a `lasers-in-order` sub in `subs/projectors.clj`, `sub-ctx` over narrow `sub-val`s; fold it into Y-7's `rig-world`. `report-inputs` becomes a `sub-ctx` of six narrow reads. Effort S.

### B-9. The Timeline Editor passes the whole show down into children that could subscribe. Low · *Read*
- **The drilling:** `timeline_cue_editor.clj:65-71` passes `:cue show :timeline-ui :timeline-prefs` to `timeline-editor`. `editor-body` (`timeline_editor.clj:422-584`) then passes `:cue` to the toolbar (which needs `:loop :enabled?` and a few transport fields), to `inspector-props` and to the canvas `:value`.
- **Lens A:** the same props also carry closures made fresh on each render (`zoom-view!`, `scroll-view!`, `fit!`, `wheel`), so every body render re-runs the toolbar, header and detail panel whatever their data.
- **Fix (B part):** let the toolbar and inspector subscribe to `subs/show-cue show-id` or to narrow subs (`timeline-transport` already exists), so their props are ids. Effort M; it belongs with lens A's closure fix.

### B-10. The cell trigger editor reads the whole display data for a name. Low · *Read*
- **Where:** `cell_trigger_editor.clj:24-27` reads `cell-display-data` or `effect-cell-display-data` only for `:name`, so the dialog re-runs when that cell plays, stops or is selected.
- **Fix:** `(:name (fx/sub-ctx context subs/cue-cell-chain col row))` or `effect-cell-chain`. Effort S.

### B-11. The rig file line reads the clock during render. Low · *Read*
- **Where:** `rig_file_status.clj:62` calls `(System/currentTimeMillis)` and `ZoneId/systemDefault` inside the body to decide "HH:mm" versus "d MMM HH:mm".
- **Why it matters:** the body is memoised on its deps (§ Child components: "Keep render functions pure; a cache hit can skip their bodies completely"). A line written before midnight keeps its "today" form until something else changes.
- **Fix:** always show the date, or tick through `clock-view`'s redraw like the other live text. Effort S.

### Belongs to another lens (one line each)
- **A:** `timeline_editor.clj:442-450` fresh closures passed as props (see B-9).
- **A:** `cue_chain_editor.clj:334` and `root.clj:213` inline `:on-action` / `:on-close-request` fns.
- **A:** `ilda_export.clj:36` `laser-name` closure into `text/cells`.
- **C:** `[:ui :dialogs :timeline-cue-editor :effect-ui]` is device-chain list state stored inside the dialog map (the cause of B-4's churn). Is that where it should live?

## 3. Checked and fine
- **Context use:**
  - all 342 `sub-ctx` calls in views go through `subs`/`*-subs`/`trigger-bank`/`rig-report` aliases with the supplied context;
  - no view calls a sub fn directly;
  - none forwards `:fx/context` in props (grep);
  - helpers that take the parent context (`target-control/menu-context`, `trigger-bank/learn-menu-items`, `effect-lines`) run synchronously during render, as the docs allow.
- **No lazy context reads:** a script over every `map`/`for`/`keep`/`filter` within six lines of a sub call found only eager forms (`into`, `mapv`, `vec`, `some`). *Ran*.
- **Purity:** no sub derefs an atom or reads the clock.
  - `stylesheet-urls` reads `css/all-stylesheet-urls` behind `[:styles :reload-trigger]`, as documented.
  - `dev-mode?` and `app-version` are JVM constants.
  - Clock reads in views are all in redraw callbacks (`clock_view.clj`, `vibe_rotation.clj:35`, `preview.clj:130`, `toolbar.clj:90`), except B-11.
- **`sub-val` with a fn of the state** (about 40 in `subs/`: `library/current-id`, `vibe-held?`, `ex/active-cues`, `show-play-state` and others) are all O(1) or O(order) lookups, so running them on each swap is fine.
- **`get-raw-state` in views** happens only at input time, where the answer is needed synchronously:
  - `key_triggers.clj:36`: consume a key or not;
  - `list_dnd.clj:42`: accept a drag;
  - `canvas_interaction.clj:327`: is the gesture still open.
- **Parameterised subs** take keywords, `[col row]`, play keys or small literal maps (`{:type :vibe :role role}`, the step-grid target), which are stable by value.
- **Per-cell subs** (`cue-cell-chain`, `effect-cell-chain`, `cell-has-trigger?`, `cell-learning?`, `cell-vibes`, `vibe-pick-*`) depend only on their own cell. `subs_test` and `subs/vibes_test` pin that with `identical?`.
- **List rows** (`list.clj:380-417`) take their item and their own slice of the list UI (`ui-within`), so a drag re-runs one row. Already pinned by `chain_editor_subscriptions_test`.
- **Status-derived text subs** (`connection-status`, `dark-status`, `low-fps-projectors`, `timecode-chip`) recompute only when the status changes.
- **Painters** sample the show-time snapshot, not the context: preview, clocks, countdown.

## 4. Proposed work
**Quick wins (S):**
- B-1: `subs.clj` and `test/laser_show/subs_test.clj`;
- B-2: `subs.clj` and `grid_cell.clj`;
- B-4: `subs.clj` and the six one-key readers;
- B-6: `subs/timeline.clj`;
- B-10: `cell_trigger_editor.clj`;
- B-11: `rig_file_status.clj`.

Add a `harness/each-render` case each for B-1 and B-2 (a param edit runs no grid body) to `grid_desc_test.clj` or `whole_map_reads_test.clj`.

**Medium (M):**
- B-3: the `:ui-modes` prop instead of `:dialog-data`, across 5 files, with a tab-switch case in `chain_editor_subscriptions_test`;
- B-5: the `timecode-problems` sub, in `subs/shows.clj` and a test;
- B-8: with Y-7's `rig-world`.

**Larger (M–L):**
- B-9: with lens A's timeline closures;
- B-7: only after a profile by the lone timing agent.

## 5. Owner questions
- **B-7:** should the Vibes tab's error badge stay live on every tab? Yes keeps today's behaviour, and B-7 then becomes a narrower lint input. The other choice is that the count refreshes only when the Vibes or Perform tab is shown. That is a visible change.
