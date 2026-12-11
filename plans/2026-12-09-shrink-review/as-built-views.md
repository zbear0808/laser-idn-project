# Shrink review, as built: L3 views

**Branch:** `shrink-review/views` (worktree `../laser-idn-worktrees/shrink-review-views`), base `shrink-review/review` at `64895ef6`.
**Lines:** `git diff --stat $(git merge-base shrink-review/review HEAD)..HEAD -- src test`: 44 files, +697 −1063 (net **−366**); of it `src/laser_show/css` −154 net.

## Commits, by § 4 item

| # | Commit | Subject |
|---|---|---|
| 1 | `7546ce77` | one switch-pad shell for the zone map and pattern pads (03 A1, 06 F2) |
| 2 | `bb75a276` | the dialogs' name edit, sole selection and footer buttons once (06 F3, 02 F4) |
| 3 | `de7b4d94` | one param-row for the parameter controls' labelled rows (06 F1) |
| 4 | `6334a91f` | keys/lineage for the parent walks, one on-divider? (05 F1) |
| 5 | `bcf63686` | the main tabs, the status bar's timing items and two dialog copies as data (03 A4, 06 F5, 06 F7) |
| 6 | `cd502673` | the cue and show subscription pairs keyed by playback key (06 F6) |
| 7 | `4746bf81` | drop interactive-canvas's unused :on-scroll and :on-exit (02 F2) |
| 8 | `7fb8caec` | fix: the MIDI Enabled box sends the state it was toggled to (06 F9) |
| 8 | `883aa590` | the timeline header's and inspector's op closures as event maps (06 F9) |
| 9 | `8c953f98` | fix: a blank projector name reads as its id in the toolbar's errors and the inspector (02 F3) |
| 9 | `25d750c5` | drop the MTC chips' dead default; preset_bank's reduce as group-by (01 F5, 05 F5) |
| 10 | `35900f91` | delete the rules no view names (06 F4) |
| 11 | `1c41160d` | trim Parameters/Returns/Example blocks that restate the arg list (01 F2) |
| — | `671bd14c` | fit-window-to-content! private, no docstring (follows item 5; `comments-test`) |
| — | `86cd4ec5` | lower canvas_interaction's reflection baseline 5 → 4 (follows item 7) |

## What changed

1. NEW `views/components/switch_pad.clj`: `pending-text`, `state-text`, `small-text`, `bar-item`, `shell`, `large` (widths as an argument: 110/160 maps, 90/130 patterns), `small`, `strip` (h-box or flow pane), `row`. `zone_map_pads` and `pattern_pads` call it; `redraw-blink!` stays in `zone_map_pads` (it looks up `.zone-map-pad-name`), so `pattern_pads` still requires it. `subs.clj`: private `pad-switch` gives `{:pending :bar?}` to `map-pad`, `pattern-pad`, `map-cycle-state`. Ids, classes, sizes and events unchanged.
2. `inline-edit-text` takes `:dialog-id` and builds its start/cancel events (the three callers lose `:on-start-edit`/`:on-cancel`). `chains/sole-selected` (appended to `animation/chains.clj`) replaces the one-selected derivation in the cue chain editor, effect chain editor and projector effects sidebar. `common/close-button` (4 dialogs) and `common/controls-button` (2).
3. Private `param-row` in `parameter_controls.clj` for all eight labelled rows, the colour row too; every label now `:min-width :use-pref-size`.
4. `keys/lineage` and public `keys/on-divider?`; the 11 walks are seeks over it (`show_table` ×4, `root` ×2, `projectors`, `list` ×2, `rig_strip`, `keys/claims?`).
5. `root/main-tabs` holds `:view` and `:preview?`; `tab-content` is a lookup, `show-preview?` reads `:preview?`. (The status bar timing table was superseded by master's rewrite in the merge `fff2803a`.) `driver-fields/label-cell` (also used by `grid-cells`) replaces `projectors/field-label` and `add_projector_manual/label-cell`; `dialog-stage :fit-to-content?` replaces the two `-sized` wrappers.
6. `cue-zone-refs`, `draw-refs` (was `cue-`/`show-draw-refs`) and public `target-explain` (was `cue-target-explain` / `show-target-explain`) take a playback key, read via `shows/cue-path`; one entry per cue or show as before. Callers: `cue_chain_editor` ×3, `timeline_editor`, `subs_test` (assertions unchanged).
7. `interactive-canvas` loses `:on-scroll`, `:on-exit`, the scroll handler and `extract-event-info`'s ScrollEvent branch. `canvas_interaction_test` keeps the key and wheel-bubbles-to-parent checks, as one test.
8. MIDI Enabled: `applied-control` `#midi-enabled`, `(fn [on?] …)`. Seven timeline `(fn [_] (apply-op! …))` → `op-event` maps.
9. `subs/connection-status-of`'s errors and the CONFIGURE title / calibration notes in `projectors.clj` call `rig/projector-name`. `(or state :stopped)` gone from both MTC chips. `preset_bank` `group-by` (checked equal to the reduce on `presets/all-presets`).
10. Deleted, each grepped whole-word against `src test dev resources` outside `css/` (0 hits; none `str`-built): `.status-dot`, `-online`, `-offline`, `-connecting`, `-warning`, `.inline-edit-container`, `-label`, `-field`, `.dialog-name-edit`, `.panel-content`, `.list-item-disabled`, `.panel-bordered`, `.interactive-item`, `.container-surface`, `.container-elevated`, `.btn`, `.button-add`, `.text-tiny`, `.rotation-dial-value`, `.scale-value-label`, `.zone-picker`, `.zone-picker-header`. The generated CSS of all 16 modules, dumped before and after (`/tmp/l3css`), differs only by removed lines (125), and only for these selectors.
11. `css/colors` lighten/darken/with-alpha/desaturate, `gradient_cache/draw-shifted-gradient-strip!`, `list_dnd/setup-drag-target!`, `grid_cell`'s and `css/core`'s examples. Units, ranges and return shapes kept (`to-hex`, `global-trigger-mode`, `css.reload`).

## Red runs (behaviour changes)

- `midi-settings-test/enabled-box-sends-the-state-it-was-toggled-to-test`: FAIL, `(some? change)`: no on-change (the box sent a fixed map). Green after.
- `subs-test/a-blank-projector-name-labels-its-error-by-id-test`: FAIL, got `[": open failed"]`. `views.tabs.projectors-test/a-blank-name-titles-the-inspector-with-the-id-test`: FAIL, got `"CONFIGURE: "`. Green after.

## Tests run (all green at the end)

- Unit: every namespace under `test/laser_show/views/` (331 tests with `subs-test` and `animation.chains-test`), `laser-show.comments-test`, `laser-show.css.colour-literals-test`, `laser-show.css.theme-test`.
- UI headless (`-M:test-ui:mac-arm:test-ui-headless`), by item: zones, zone-patterns, perform, keyboard-trigger; dialogs, cue-chain-list, item-effects, trigger-editor, projectors-layout, timeline-editor, takes; modulator-editor, preset-param-editor; shows-tab, keys, rig-strip, grid (the split drag), main-window, toolbar, status-bar, projector-drivers, setup-dialogs, settings; canvas-interaction; `mtc`.
- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection`: passes (after the baseline commit).
- Not run (integrator's): the full unit, UI and dev-mode suites, sweeps, timing tests.

## Deviations and skips

- **Item 2:** the item effects parameter editor (`cue_chain_editor.clj:45`) takes the *first* of several selected effects, not the sole one; `sole-selected` there would show the placeholder for a multi-selection. Left as is.
- **Item 2, Close button:** `common/close-button` serves the three name-edit dialogs and the trigger editor. The other five Close buttons differ in ids, `:cancel-button`/`:default-button` (Escape and Enter) or style, so they're unchanged. The shared button adds `:min-width :use-pref-size` to the effect chain, timeline and trigger editors' Close (it only stops the button shrinking).
- **Item 5, 06 F7 status circles:** not folded. djlink's palette differs from `status-dot`'s (`:offline` muted vs red, `:starting` orange vs blue); the add-on row's colour also colours its state text (`accent-warning`, `text-secondary`), so a fold saves nothing. `identify_input`'s `"#2196F3"` would need `test-resources/colour-literal-baseline.edn`'s entry deleted, outside this lane's files. `dialog-stage`'s `(or modality :none)` / `(or on-close-request …)` stay: removing them would make ~15 callers pass the defaults.
- **Item 5, `main-tabs`:** an unknown tab id now shows no preview (it showed one before); the tab bar only sends known ids.
- **06 F5's Base and Effects:** kept; nothing in the owner's answers deletes them.
- **Reflection baseline:** `test-resources/reflection-baseline.edn` is outside the owned list, but AGENTS.md has the lowering go with the fix and the check fails otherwise; one line, this lane's file's count.
- **Line count:** item 1 came out about even (−3 in the four files), not ~−70: the new namespace's docstrings and the generic `strip`/`row` take what the copies gave back.

## Left

- The status-circle fold and the `identify_input` literal (above), for whoever owns `test-resources/colour-literal-baseline.edn`.
- L4: `switch-pad/small`, `pending-text` and the other new public fns are each used outside their namespace; `keys/on-divider?` has two callers.
