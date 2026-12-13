# Review: halve review P0, views lane and the whole phase (quality)

**Reviewer:** read-only, `halve-review/integration` at 63fd5667.
**Diffs:** Part A `git diff daee4a3f 63fd5667^2` (views lane). Part B `git diff daee4a3f 63fd5667` (all lanes). Findings already in review-p0-devices-tooling.md, review-p0-domain.md and review-p0-events.md aren't repeated here.

## How it was checked

- **Ran: a CSS probe.** I generated every stylesheet's text (`all-stylesheet-urls`, slurped) from `git archive` copies of the CSS at daee4a3f, 0a8fc954 (after dead CSS) and 63fd5667^2.
  - 0a8fc954 and 63fd5667^2 are **byte for byte equal** (50,896 B), so every CSS commit after the dead-CSS one changes nothing.
  - daee4a3f → 0a8fc954 removes 58 class selectors. `git grep` finds none of them named in src/test outside `css/`.
- **Ran: a form diff of 99646f69 (the docstring commit).** tools.reader, docstrings stripped, gensyms and regexes normalised. Every changed src file is code-equal. The one test diff is `set_color_picker_test`'s `shapes` table, which holds `##NaN`, and NaN ≠ NaN. I also dumped all 245 old and new src docstrings and read them.
- **Read:** each code commit (50baa735, e4777b9c, 80f5ac33, 20551182, 194ad3fa, f47d34ad, e42f4d94, 8d7c11fe, 3a3dd567, d56c1547, dc31f304, f876040d) side by side with its old desc. Ids, texts, style strings, event maps and child order are equal. That includes the list events' key sets, `tool-button`'s missing `:disable` for New, `labelled-choice`'s child order, and the unsaved-confirm ids.
- **Stale closures:** `list-actions` is top-level and reads `event-address` when the event comes. `learn-row` sends event maps. `rename-field` and `labelled-choice` build their fns per render, as before. Nothing new captures render values in a once-installed listener.
- **Ran:** `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:strip-comments --check src test dev scripts build.clj`: see finding 1.
- **Ran: the 1,000-line check over all of src and test.** No file grows, or goes past 1,000 lines. The only new files are `settings_card.clj` and `devices_kit.clj`.

## Findings

### should-fix

1. **test/laser_show/test_support/source_comments.clj:2, :297, :319: `long-docstring` ×3.**
   - These are the only cap breaks left in the tree.
   - The integrator's NEW `comments-test/short-docstrings` (p0-plan § 8) will fail on them.
   - No lane owned this file.
   - **Fix:** cap the three docstrings in the integration commit that adds the test. (Ran)
2. **test/laser_show/events/{history_handlers_test:37, ilda_handlers_test:93, recording_handlers_test:48, rekordbox_import_handlers_test:56, shows_handlers_test:48, step_grid_handlers_test:87, handlers/vibes_test:19}: local `undo-count`/`undo-depth`/`undo-labels` (check 2).**
   - Each copies the public `pipeline/undo-depth` and `pipeline/undo-labels` (`test_support/pipeline.clj:47,52`). Today only `pipeline_test` calls those two.
   - Five of these files were reworked by the events lane's K2-1 move onto `test-support.pipeline`, but the copies were left.
   - The views lane then added a third pair, `ui_test/fixtures.clj:229,234`, a no-argument reader of the live state.
   - **Fix:** point the handler tests at `pipeline/…`, and make fixtures' pair `(pipeline/undo-depth (state/get-raw-state))`. (Ran grep)
3. **src/laser_show/views/components/midi_clock_settings.clj:58-80: a missed settings-card copy (check 2).**
   - The section still hand-builds `settings-card/card`'s frame and title row: the same style strings, the same h-box, and a spacer before the readout.
   - `(settings-card/card {:id "midi-clock-settings" :spacing 10} "MIDI Clock" [readout] [...])` gives an equal desc, because props merge over the defaults.
   - The lane touched this file (f47d34ad). `timecode_settings.clj:145` differs (its title isn't in an h-box), so it rightly stays. (Read)
4. **src/laser_show/views/components/clock_view.clj:160 (`ext-clock-redraw`): the cap dropped a caller contract.**
   - With `:every-pulse?`, redraw! is called with 5 args, `(redraw! node snapshot user-data pulse-ns prev)`.
   - With `:sample-every-interval?`, it gets `snapshot` nil and the node's current user data.
   - `snapshot` is nil before the first tick and may be stale.
   - What the drawing needs goes in `:user-data`, and the timer stops when the node goes.
   - None of this is in `docs/`. A new caller can't learn the 5-arg call without reading the code.
   - **Fix:** add a "clock widgets" § to `docs/VISUAL_EDITORS.md` and point the docstring at it (rule 1). (Read)

### nit

5. **Deleted UI checks (7c517e5c), at `setup_dialogs_test.clj` and `timeline_editor_test.clj:94`.**
   - The handler tests the commit names pin the handlers.
   - Nothing pins the wiring any more: `#timeline-add-track` sending `:timeline/add-track`, `#timeline-loop-toggle` sending `{:event/type :timeline/toggle-loop :show-id …}`, and the Axis Transform "Mirror X" box sending `:mirror-x?` in `:projector-effects`.
   - This matches verify-c's "yes" sample.
   - **Fix (optional):** a desc assertion (`desc/by-id … :on-action`) for the two toolbar buttons. (Ran grep)
6. **Other capped docstrings that lost a fact a caller uses.**
   - `dialogs/common.clj:123` `dialog-stage`: `:fit-to-content?` needs no `:width`/`:height`; `:on-key-extra` must consume what it uses; `:claimed-keys`.
   - `list.clj:543` `list-editor`: `:items-path` may be `{:domain :entity-key :owner-id}`; `:items` and `:component-id` are required.
   - `gesture.clj` `slider`: takes no `:on-value-changed`, `:on-mouse-pressed` or `:on-mouse-released`, and `:gesture` has `:on-value-changed`. (Read)
7. **src/laser_show/views/components/list.clj:64 `send-selection!` and :402 `tool-button` branch on the event type.** Copy's key set and Delete's danger class are decided inside the shared builder. A row in the `list-actions` table (`{:keys … :style …}`) would hold that data. (Read)
8. **src/laser_show/views/components/text.clj:1:** the ns docstring ("Text the views share for ids and numbers") no longer covers `cells` (line 46), a combo-box desc helper. **Fix:** widen the docstring. (Read)
9. **AGENTS.md Key Documentation doesn't list the NEW `docs/VISUAL_EDITORS.md`.** The as-built note leaves this to the integrator. (Read)

## Clean

- **settings_card, text/cells, ci/draw-axes!:** each has 2 to 26 callers, is pure data or a GC call, and follows the shape of its neighbours (`draw-background!`, `draw-handle!`). They are no pass-throughs. I found no leftover combo-box cell copy except rekordbox's, whose button text differs on purpose.
- **Or-defaults across the phase:** the new `or`s are `helpers/event-show` (a named chain in its docstring), `effect_param_ui` `(or ui-mode …)` (moved, not new), and the domain one review-p0-domain #2 already lists.
- **Copies across lanes:** besides 2 and 3, the only same-named new privates are `rt` and `cue` in ui tests, the old `app-state` wrappers inlined.

VERDICT: land. Fix 1 in the integration commit that adds `short-docstrings` (it blocks that test). Fixes 2-4 are small follow-ups that change no behaviour.
