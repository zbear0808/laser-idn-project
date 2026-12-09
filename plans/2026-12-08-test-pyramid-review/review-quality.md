# Quality review: test-pyramid/integration (whole branch)

Read at `97dd88ac`; the branch moved to `2a15d91a` (merge of origin/master) and then `b38b62b9` (the integrator's review fixes) while I read, so `git diff origin/master...HEAD` (excluding `plans/`) is the diff reviewed, re-checked at `b38b62b9` where it touched a finding. Skill: `quality-review`. Severity: blocker / should-fix / nit.

**Ran:** `clj -M:callgraph dead` and `ns-single` on HEAD and on an `git archive` of origin/master in `/tmp/qr-master`. kondo on the diff's 100+ added or modified `.clj` files (0 errors, 0 warnings; 3 infos about redundant double coercion, from before this branch). `clj -M:mac-arm:test -n laser-show.comments-test` (9 tests, 0 failures). Nothing else.

## Summary

The lanes' extractions are clean, and none of them leaves a copy that disagrees with another:
- `projector-status` and `observe`
- `config-due?`
- `loaded-rig`
- `fader-step`
- `read-phase-answer`, `phase-query` and `beat-offset`
- `canvas-input`
- `commit` and `settled-text`
- `payload-of`
- `link-button`
- the painter texts

`callgraph dead` gives the same 145 rows on both trees: the lanes left no new dead or test-only var, only line shifts. `ns-single` adds two single-caller namespaces, `state.rig-load` (needed to break a require cycle) and `timeline.canvas-input` (extracted so it could be tested). Both are the plan's choice, so I don't flag them.

No file crosses 1,000 lines. `timeline_editor.clj` goes from 1,076 to 877.

The findings are copies of test helpers made in parallel and a few `or`/`#'` leftovers. Nothing blocks.

## Findings

### 1. should-fix: the "render the main window on a tab" helper is written five times (check 2)
- **Where:** `test/laser_show/views/vibes_desc_test.clj:9` `main`, `zone_patterns_desc_test.clj:14` `main`, `perform_desc_test.clj:12` `perform`, `grid_desc_test.clj:10` (inside `hint`), `toolbar_desc_test.clj:33` (inline), and `applied_controls_test.clj:100` `on-tab`. Each is `(desc/render (desc/context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout})`.
- **Why it matters:** these are the desc tier's entry point. The next desc test copies it a sixth time, and a change to how the window mounts (say, a dialog layer or the root's props) has to be made in six places.
- **Fix:** add `desc/main-window [state tab]` to `test_support/desc.clj` (it can require `views.root`), with a row in `desc_test`. *Read.*

### 2. should-fix: `desc/context` builds its own copy of the app's cache factory (check 2)
- **Where:** `test/laser_show/test_support/desc.clj:37-40`, `#(cache/lru-cache-factory % :threshold 4096)`, whose docstring says "the app's 4096-entry LRU cache". The app's is `state/cache-factory` (`src/laser_show/state/core.clj:54-67`, reactivity plan 36). `subs_test.clj:277` and `grid_tab_test.clj:111` have the same copy, from before this branch.
- **Why it matters:** if the app's threshold or factory changes, the desc tier still renders with the old one and stops matching the app, while its docstring still says it is the app's.
- **Fix:** `(fx/create-context state state/cache-factory)`. *Read.*

### 3. should-fix (or a plan item): `desc/run` is another private-style copy of "run events without the pipeline"
- **Where:** `test/laser_show/test_support/desc.clj:43-53`.
- **What:** it follows `:dispatch` and `:dispatch-n`. It ignores `:time`, `:dispatch-later`, the show lock and history.
- **Context:** tech-debt/09 P1's planned `test-support.pipeline/run-event` (`plans/2026-12-04-tech-debt/09-test-suite.md:8`, `:117`) is meant to replace the 26 private copies it counts. This one is public, so it will spread before that lands.
- **Fix:** add `desc/run` to 09 P1's list of copies that `run-event` replaces, or name it `run-handlers` and have its docstring point at 09 P1. *Read.*

### 4. should-fix: link_test keeps one sleep-then-check window and its private copy of `wait/until` (check 2, evt lane)
- **Where:** `test/laser_show/input/link_test.clj:493` (`Thread/sleep 500`, then `count = 1` and the offset). The file's private `eventually?` (`:120`, 250×20 ms) is a copy of `wait/until`.
- **Status at `b38b62b9`:** the 300 ms and 250 ms windows are now `wait/holds-for`.
- **Context:** `test_support/wait.clj` (`until`, `holds-for`) arrives in the same lane. The other private poll helpers (`eventually` in `streaming_engine_test:180` and `output_thumbnail_test:60`, `eventually?` in `djlink_test` and `devices_test`, and others) are tech-debt/09's to move, so I don't flag them. This window and `eventually?`'s callers are in a file this branch rewrote.
- **Fix:** `(is (wait/holds-for 500 #(= 1 (count (corrections sent)))))` before the offset checks, and `eventually?` → `wait/until`. *Read.*

### 5. should-fix (low): new tests reach private vars through `#'` (check 8)
- **Where:**
  - `test/laser_show/backend/output_lifecycle_test.clj:353-362`: `@#'output-runtime/!runtime` and `#'output-runtime/publish-status!`.
  - `streaming_engine_test.clj:833`: `#'se/busy-message`.
  - `views/components/visual_editors/timeline/inspector_test.clj:38`, `:81`, `:85`, `:99`: `#'inspector/timeline-section`.
- **Why it matters:** the plan asked for these as "direct tables", but they pin private names. A rename or inline breaks the tests without breaking any caller, and kondo can't see the use.
- **Fix:** make `busy-message` public with its docstring (it is a pure decision now under a table test). `publish-status!` and `timeline-section` can stay private if their tests are wiring; otherwise expose what they decide. *Read.*

### 6. nit: `read-phase-answer` throws on a bad `:when`, which its docstring doesn't say (bad device value)
- **Where:** `src/laser_show/input/link.clj:222-238`.
- **What:** the docstring says a non-matching line is `:skip` and only a `bad-` line throws. But `(number? at)` lets `##Inf` and `1e300` through, and `(long at)` then throws IllegalArgumentException (*Ran*: `(long ##Inf)`). `##NaN` reads as 0.
- **Effect:** `query-phase!`'s catch closes the query connection, so this is not a crash and not on a per-tick path. The catch also predates the branch. But the fn is public now, with a docstring the behaviour contradicts.
- **Fix:** `(when-let [at (cue-timing/finite at)] (== at (double time-us)))`, plus a row in `read-phase-answer-test`. *Ran*/*Read.*

### 7. nit: `or` defaults in code the diff touched (check 3)
- `src/laser_show/subs.clj:680` `connection-status-of`: `:or {streaming 0 starting 0}` on `frequencies` is a count's zero, which is fine. At `b38b62b9` the docstring now names `(or wanted 0)`'s fallback, so that one is resolved.
- `src/laser_show/views/components/now_playing.clj:40`, `:43` `clock-texts`: `(or length 0.0)` and `(or tc-start 0.0)`. `tc/tc-start` already returns 0.0 when the field is missing, and nil only for a bad value. So the `or` turns "no timecode range" into 0. Give the default once in `subs/now-playing-show`, or say so in the docstring.
- *Read.*

### 8. nit: one check written at two sites in the drag-and-drop read (check 2)
- **Where:** `src/laser_show/views/components/drag_drop_cell.clj:200`. `read-payload` computes `origin-entry` only `(when (nil? content))`, and `payload-of` (`:180-191`) applies the same "only hidden content reads the origin" rule again.
- **Why:** it is harmless today, but the rule now lives in two places.
- **Fix:** pass a thunk, `(payload-of content #(origin-drag …) …)`, or accept the cost of computing it eagerly. *Read.*

### 9. nit: one view's unit tests are split across two namespaces, by lane rather than by subject
- **Where:** the `views.toolbar` tests are in `views/toolbar_test.clj` (ui-a: `link-button`, `parse-bpm`) and `views/toolbar_desc_test.clj` (ui-b). The `views.tabs.perform` tests are in `views/tabs/perform_test.clj` (tl: `rec-texts`) and `views/perform_desc_test.clj` (ui-b), and the second is not under `tabs/`.
- **Fix:** move `perform_desc_test` to `views/tabs/`, or say in the desc tests' ns docstrings which src namespace each covers. *Read.*

### 10. nit: `midi_settings_test` has its own desc walker
- **Where:** `test/laser_show/views/components/midi_settings_test.clj:17-20`, a `tree-seq` filter by `:fx/type` and `:id`.
- **Why:** ui-a wrote it in parallel with ui-b's `desc/by-id` and `desc/descs`.
- **Fix:** `(desc/by-id (card …) "midi-channel-filter-field")`, plus an `:fx/type` check if wanted. *Read.*

### 11. nit: `deps.edn` alias
- **Where:** `deps.edn:286-295` `:test-pyramid`.
- **What:** its usage comment lists `tests|impure|leads|why` but leaves out `check` (the ns docstring has it). It also pins clj-kondo a third time (`:274`, `:282`, `:292`), so a bump has to change all three.
- **Fix:** add `check` to the comment. *Read.*

## Checked, no finding
- **Over 1,000 lines:** no src file crosses 1,000. Already over, and grown by this diff:
  - `src/laser_show/subs.clj`, 2,756 → 2,761
  - `test/…/services/show_clock_test.clj`, 1,473 → 1,495
  - `test/…/events/timeline_handlers_test.clj`, 1,053 → 1,080

  Shrunk: `output_lifecycle_test`, 1,180 → 1,086. `timeline_editor.clj` drops under 1,000 (877).
- **Parsers:** one `commit-field/parse-whole` for the copies in `projectors`, `step_grid`, `djlink_settings` and `midi_settings`. `parse-bpm` is a different type, and `output/driver.clj:241`'s `coerce-int` is a different domain.
- **Scripts:** `scripts/test_pyramid.clj` reuses callgraph's `analyse`, `user-of`, `holder`, `var-id` and `load-id`, made public for it, rather than copying them. Its option defaults are given once (`defaults`).
- **Pass-throughs:** `engine-status`, `redraw-rec!`, `link-sync-button`, `subs/connection-status` and `app/load-rig` are the thin shells the plan asked for, each reading I/O or the context. None of them is a pass-through.
- **Docstrings:** no docstring names a removed var (`should-resend-config?`, `new-project-state`, `parse-channel-filter`, the old `timeline-editor/on-*`). `docs/OUTPUT_DRIVERS.md`'s timings still match.
- **Coverage:** ui-a's nit 4 (the wrapper's `names` read untested) is now covered by `toolbar_desc_test`'s "Laser R: open failed" row, which goes through the context.
- **Same-value check:** `:timeline/set-effect-enabled`'s same-value rule is held by the model (state identical), and `set-effect-enabled-to-its-value-changes-nothing-test` pins it.

## Copies, grouped
- **Main-window desc render:** 5 test files plus `applied_controls_test` (F1).
- **LRU context factory:** `desc.clj`, `subs_test:277`, `grid_tab_test:111`, against `state/cache-factory` (F2).
- **Handler runners:** `desc/run`, among tech-debt/09's 26 (F3).
- **Poll helpers:** `wait/until` and `holds-for` against link_test's `eventually?` and its sleeps (F4). The rest are tech-debt/09's.
- **Desc walkers:** `midi_settings_test/field` against `desc/by-id` (F10).

Verdict: ship after fixes
