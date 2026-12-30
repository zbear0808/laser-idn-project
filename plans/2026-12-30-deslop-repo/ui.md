# As built: the ui lane

**Scope:** `src/laser_show/views/`, `css/`, `subs/`, `subs.clj` and their tests. No behaviour change intended.

## Changed

1. **Defaults and props** (`1a6c553c8`)
   - The caller always passes it, so the default went: `interactive-canvas` `:cursor`, `generic-grid-cell` `:size`, the spatial canvas's `:line-width`, the keyframe lane's `:click-count`, `load-note-text`'s `:regions` (`output-runtime/load-of` gives it), the seek slider's `:length` (`shows/length-beats` is a `^double`), `duration-cell`'s `:duration-s` (nil only while `:approx?`), the calibration list's `:items` (the sub defaults it), the zone group colour field, a modulator's `:icon-style`, the hue shift drag's `:last-x` (its press sets it), a canvas's drag state (its `:on-created` makes it).
   - No caller in `src/` passes it, so the prop went: `list-editor`'s `:compact?`, `:scrollable?`, `:show-enable-toggle?`, `:get-group-context-menu`; `tabbed-bank`'s `:items`; `styled-tab-bar`'s `:spacing`; `status-item`'s `:alignment`; `param-choice`'s `:id`; `modulatable-param-controls-list`'s `:on-color-event`; `modulator-param-slider`'s `:on-text-event` (always the change event). `:allow-groups?` was only ever true.
   - Tests: `:scrollable? false` was a test-only prop, so `harness/nodes` now goes into a scroll pane that has no skin yet. Four test helpers pass `:cursor`, `:size` or `:click-count` themselves.
   - `f62055b4f`: `tabbed-bank`'s `:active-tab` (the dialogs' state always has the tab: opening merges into it, closing only clears `:open?`; three test fixtures now have it too), and `:enable-modulators?`, which `modulatable-param-controls-list` never read (see below).
2. **Private fns** (`88f1cbfa7`): the 11 of these directories in `callgraph dead`'s internal list. None is left there.
3. **Vars only tests or dev reach:** none deleted. `attached-count`, `running-timers` and `running-pumps` are leak seams, the two `drag-content` fns make the drags tests drop, and `css/bg-primary` is the UI gallery's.
4. **Finite checks:** none changed. `load-percent`, `color-channel` and `driver-info-text` give another result for NaN with `cue-timing/finite`; the rest read descriptors or choose a branch.

`or-default-baseline.edn` has no entry for these directories.

## Left, and why

- Dialog contents (`confirm`, `export`, `add-projector-manual`, `zone-group-editor`'s own reads): also described while closed, when their data is only `{:open? false}` or nil.
- Nil means none yet: `connection-status-of`'s `:wanted` and `:engines`, the step pad's count, `lane-pane`'s width before layout, the browser's focus token, `show_table`'s `:refused`, the rig file's `:requested` and `:written`.
- Really optional props: `commit-field` `:style-class`, `status-item` `:size`, now-playing `icon-button` `:visible`, `interactive-canvas` `:history-transaction?`, `dialog-stage` `:modality`.
- Track and zone colours (`#5BA5F5`, `#808080`, `#555555`): a folder row or a saved group can have none.
- `load-note-text`'s percents: `fit-guard/whole` gives nil for a bad number.
- `beats-field`'s value: a clip without timing gives nil.

## Seen, not fixed

- **Probable bug, from reading, not run:** for an effect without `:ui-hints` while its keyframes are on, `effect_parameter_editor.clj` still shows `modulatable-param-controls-list`, so each number keeps its ∿, but with a nil `:modulator-event-base`. The toggle then sends `:modulator/toggle` with no effect named, and `handle-toggle` (`events/handlers/modulator.clj:38`) finds no path and does nothing. The dropped `:enable-modulators?` suggests the plain `param-controls-list` was meant there, as `effect_param_ui.clj:49` chooses. It was so before this lane too.
- `modulatable-param-controls-list`'s `:color` param branch looks dead: no built-in effect has a param of `:type :color`. An add-on could declare one, so it stays.

## Checks

- kondo `src test` at warning: 0 and 0. The unused-binding pass on the changed `src/` files: 0. Reflection check: passed, baseline unchanged.
- Unit, warm JVM: 288 tests of the touched views and subs, with `or-defaults-test` and `comments-test`. It failed in two tests (the list's scroll pane, a press without `:click-count`); both were test setup, fixed in `1a6c553c8`. Their namespaces and the visual editors then ran 153 tests, 0 failures. `or-defaults-test` and `comments-test` again at the end: 13 tests, 0 failures.
- UI, headless, warm JVM: canvas-interaction, cue-chain-list, item-effects, calibration-editor, modulator-editor, keyframe-visual, zone-groups-tab, now-playing, status-bar, file-browser: 116 tests, 0 failures.
- After the third code commit: the chain editor, child context, published effects, tabbed bank, modulator and effect param unit namespaces, comments-test and docs-test, and the UI's cue-chain-list, item-effects and preset-param-editor: 72 tests, 0 failures.
- Not run: the full suites, and the UI tests of the Shows tab, the timeline editor and the rig strip.
