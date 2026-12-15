# Target steps: P2, as built

**Branch:** `target-steps/p2` (worktree `../laser-idn-worktrees/target-steps-p2`), base `8fefa763`. Not merged, not pushed.

## Commits

| Commit | What |
|---|---|
| `eb516966` | The steps window edits a cue's `:target-steps`. It covers the model on `:rows`, the handlers on `{:cue-key}`, the three new events, the subs, the Target menu rows and chip, the window, the playhead colours and the grid cell's ⇄, with their unit tests. |
| `ce0383eb` | Zone patterns lose their Steps style (styles, presets, params, lit-styles, the pattern window's grid, Numeric's `:step-list`). |
| `c87bdf65` | The reflection baseline: `parameter_controls.clj` has none left. |
| `186ab209` | The UI tests, ported onto a cue's steps, plus the gallery scene. |
| `390b3ac1` | The row menus' audience mark, as a desc test. |
| `257c2e7c` | Deletes what only the Pattern chip read (callgraph dead). |
| `99dc6449` | deslop. |

## What was built (plan § 4, § 6, § 10 row P2)

### Model
- `routing.step-grid` works on `:rows`; the `:step-grid` clip is `{:rows :steps}`. `grid?`, `locate-pattern`, `as-grid`, `grid-rows` and `became-rows` are gone.
- NEW `step-grid/from-target t`: the rows are t's refs when t names 2 or more, else `target-steps/defaults`' rows. It makes `new-length` (8) steps of Alternate at rate 2.0.
- NEW in `routing.target-steps`:
  - `settings`: the toolbar's param specs (Rate −8..8, Step on, Offset −64..64, Count from, Restart on).
  - `read-setting k v`: a number finite and clamped, a choice one of its choices, else nil.

### Events (`events.handlers.step-grid`)
- Every event carries `:cue-key`. The steps are at `(conj (shows/cue-path k) :target-steps)`.
- `:step-grid/open` opens the window only on a cue that has steps, and edits nothing, so it lost its undo label.
- NEW `:target-steps/add`: seeds the steps (`from-target`), removes `:target`, opens the window. On a cue that has steps already, it only opens them.
- NEW `:target-steps/remove`: back to inherit. A window showing that cue closes, and a held paint is sealed.
- NEW `:step-grid/set-setting`: needs the window on that cue.
- Each new event has an undo label ("Edit Step Grid", "Add Steps", "Remove Steps") and is in `show-lock/blocked-events`.
- Gone: `wrap-step-grid-control-target` (and its line in `events/core.clj`), the keyframe guards, `with-first-pattern` and the convert. The `"target-steps"` namespace is routed to the same handler.

### Subs (`subs.routing`)
- NEW `cue-steps`, `cue-steps-text` (describe) and `steps-fold`.
- `step-grid k` returns `{:cue-key :params :rows :next-row :lit :length :cursor :locked? :warnings}`.
- `draw-refs`, `cell-target-badge` and `target-explain` already read steps through `targets` (P1). Their inputs are the cue map, so they follow.

### Views
- **Target menu** (`target-control`): the `:cue` scope ends in `Steps…` when the menu has a `:cue-key`. With steps, it ends in `Edit steps…` (ticked) and `Remove steps` instead. These are `:action` rows with ids `target-steps-add`, `target-steps-edit` and `target-steps-remove`. The column, item, show and preview scopes get none.
  - With steps, no other row is ticked, the chip says `target-steps/describe` and has no "from" label.
  - A new `:steps` scope serves the window's row menus: All and the groups, ticked by row, no Every laser, with the audience mark.
- **Window toolbar**: `param-controls/param-control` with a `:step-grid/set-setting` template, so no ∿.
- **Window**: title "Steps — Cue A1 \"Beams\"" or "Steps — Show \"Intro\"". The guard is the show lock only. It shows `target-steps/warnings` and the fold line, and "This cue has no steps." when the cue has none.
- **Playhead**: reads `[:target-steps cue-key]`. Its colours are `canvas/step-playhead-fill` and `step-playhead-edge`, from the new theme colour `:step-playhead`. The colour-literal baseline loses `step_grid.clj`'s 2.
- **Grid cell**: the ⇄ (`#grid-cell-steps-c-r`) shows for a cue with steps. A click on it opens the window and consumes the click, so the cue doesn't play. The tooltip has the describe line.
- **Cue footers**: the Pattern chip is gone from both. The Target field gets `:cue-key`.

### Zone patterns
- `:steps` is gone from `styles`, `style-names`, `presets`, `pattern-parameters`, `pattern-defaults` and `lit-styles`, along with its arms in `describe`, `lane-text`, `warnings` and `key-fn`.
- Also gone: the pattern window's Step grid… and Edit grid… with its small grid, Numeric's `:step-list` control, and `pattern-field`.
- Dead after this, and deleted: `chip-text`, `chip-tooltip`, `style-lanes`, `zone-patterns/describe`, the `cue-zone-pattern` sub, `chain-paths/zone-pattern-items-path` and `zone-remap/lit-set`.

## Tests (focused only, `mac-arm`)

- **Red first**, on the old src (`git stash` of `src`, or `git checkout 8fefa763 -- src dev`, then the new tests):
  - `step-grid-handlers-test` and `step-grid-test`: 197 failures and 1 error in 39 tests.
  - The three new UI tests: 3 errors.
  - `step-grid-desc-test`: doesn't load.
- **Green, unit** (each namespace at least once after its last change):
  - the step-grid handlers, routing.step-grid, target-steps, subs.routing, target-control, the components' step-grid, step-grid-desc, the dialogs' zone-pattern-editor and applied-controls tests;
  - show-lock, history-handlers, clipboard, subs, recording-walk and show-clock;
  - zone-remap, zone-patterns, rig-shows, compose and zone-pattern-editor;
  - zones-desc, zone-patterns-desc, frame-service, refs, zone-groups-handlers, persistent, rig-file, open-sweep, chain-paths, renderer-wiring, history-walk, cue-chain-handlers, timeline-handlers and timeline.model;
  - library, subs.vibes and reactions;
  - or-defaults, comments, docs and colour-literals.

  All 0 failures.
- **Green, UI headless**, one namespace at a time:
  - `step-grid-test`: 15 tests, 3 of them new (`target-menu-adds-and-removes-steps-test`, `grid-cell-badge-opens-the-steps-test`, `toolbar-settings-edit-the-steps-test`);
  - `zone-patterns-test`: 15;
  - `dialogs-test`: 12;
  - `keyboard-trigger-test`: 22;
  - `zones-test`: 8;
  - `grid-test`: 18;
  - one test each: `timeline-editor-test/footer-target-and-steps-on-a-show-test`, `clipboard-test/step-grid-paste-follows-the-one-clipboard-test`, `main-window-test/cue-chain-editor-footer-says-what-it-does-test` and `perform-test/audience-indicators-follow-the-checkbox-test`.
- **Dev**: `clj -M:mac-arm:dev:test -n laser-show.ui-gallery-test`: 2 tests, 40 of 40 scenes.
- kondo: 0 warnings on `src test scripts`, and on `dev`. The reflection check passes, with the `parameter_controls.clj` entry deleted.
- No contact sheets: no frame changes in P2. The P0 golden still passes for the cue written with `:target-steps`.

## Deviations

- **`:step-grid/set-setting` takes `:param-key`, not `:key`.** The toolbar reuses `param-controls/param-control` (slider, number field, choice), which sends `:param-key` and its value as `:fx/event`, `:value` or `:text`. The handler reads `(h/first-some fx/event value (parse-double text))`, as `:chain/update-param` does. Reusing the controls keeps the slider's one-undo-step drag and the refused-value revert.
- **`:target-steps/add` opens the window in the same event**, not through a `:dispatch`. One state change, and the undo step is "Add Steps" alone.
- **`:step-grid/open` lost its "Edit Step Grid" label**: it no longer edits.
- **A cue with steps has no ticked Inherit or group row.** "Edit steps…" is ticked instead. Picking any target row removes the steps (P1's invariant 1).
- **The P0 golden's pattern twin is deleted** (`steps-pattern-golden-test`). `steps-golden-test` plays the same golden from the `:target-steps` cue. The golden's header line says "a cue stepping", not "a cue on All stepping".
- **Deleted with the Steps style** (they tested only its zone-stage arm): zone-remap's Steps tests and compose's `step-grid-on-one-laser-test`. Target steps' frame tests (P1) cover the same table.
- **Rewritten onto steps**: show-clock's `zone-steps-follow-a-grid-test` is now `target-steps-follow-the-clock-test`.

## Left for P3 (not deleted here)

- `refs_test`, `zone_groups_handlers_test`, `persistent_test` and `rig_file_test` still rewrite refs in a pattern's `:steps` param (`refs/rewrite-rows-and-steps`, the pattern walk). They pass, but no pattern has steps any more.
- `perform_test/audience-indicators-follow-the-checkbox-test` still makes its audience cue with an Alternate pattern (plan § 8 wants it on steps once patterns go).
- The pattern window's `:zone-pattern` kind has no way in from a cue now (the footer chip is gone); the Reroute chip still opens its `:reroute` kind.
- README and `docs/` text about the Pattern chip and the step grid.
- `show-clock`'s `:zone-steps` and the pattern half of the zone stage.

## Questions for the owner

None.
