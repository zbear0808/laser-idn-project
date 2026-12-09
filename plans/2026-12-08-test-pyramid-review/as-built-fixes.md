# As built: test-pyramid review fix round

**Branch:** `test-pyramid/fixes`, from `test-pyramid/integration` @ `a83180b6`. **Brief:** the integrator's fix round over `review-ui-b.md` and `review-quality.md` (both "ship after fixes"), plus nits from `review-ui-a`, `review-tl` and `review-evt`. Items are numbered as in the brief.

## Commits

| Item | Commit | What |
|---|---|---|
| 1 | `97292fc8` | the pattern window's Visual mode in the lockable-controls table: `#zone-pattern-follow-pads`, the Moves radios, Style |
| 2 | `39cd3e2c` | each row runs its edit with the lock off (`desc/run`), re-renders, and finds its control showing the edit |
| 5 | `44311705` | `desc`: an ext-get-env stays unrendered (as its docstring said); an ext-state's `:desc` renders with `:state` = `:initial-state` |
| 3 | `2f8adb3e` | the table renders the timeline window (show, track and clip Target, the inspector's Follow), the Shows table's Sync cell (through its cell factory's `:describe`) and the step grid window; **fix:** the step grid's `#step-grid-follow-pads` wrapped in applied-control |
| 4 | `96a2d508` | applied-value-test's three "stays" checks wait for a witness control to go back, no fixed sleep |
| 6 | `2952026f` | show-lock-test's structure-edits: four new rows, one virtual projector in the fixture |
| 7 | `f4300ab1` | `desc/main-window [state tab]`, used by the desc tests and the table (`:tab`) |
| 8 | `65928e06` | `desc/context` uses `state.core/cache-factory` |
| 9 | `cad964b4` | `desc/run`'s docstring points at tech-debt/09 P1's `run-event`; 09's "Built early" line lists it |
| 10 | `ece6ef22` | link-test: `:493`'s sleep and the dropped-connect sleep are `wait/holds-for`; `eventually?` → `wait/until` |
| 11 | `e50b6b07` | `se/busy-message` public, with a docstring; its test calls it directly |
| 12 | `6c1702c0` | **fix:** `link/read-phase-answer` reads `:when` with `cue-timing/finite` |
| 13 | `b337141c` | `now-playing/clock-texts`: no default for `length`; the nil `tc-start` default named |
| 14 | `1c446a59` | `drag-drop-cell/read-payload`: only `payload-of` decides when the origin's drag is read |
| 15 | `4b8c1f1b` | `toolbar-desc-test` → `views.toolbar-test`, `perform-desc-test` → `views.tabs.perform-test` |
| 16 | `ad5bdafa` | midi-settings-test uses `desc/by-id` |
| 17 | `8e03b4eb` | `deps.edn` `:test-pyramid` usage names `check` |
| 18 | `33cb7459` | clipboard-test: one ⌘V into B's projector chain |
| 19 | `21b1f92a` | as-built notes (evt, ui-a, ui-b, tl) and 10-build §4 |
| — | `52c34805` | reflection baseline: `midi_settings.clj` has 0 now (the check failed at the base, `a83180b6`) |

## Red runs

- **1:** with `#zone-pattern-follow-pads` unwrapped in src, the new Visual view failed twice: "no native control sends a refused event unwrapped" and "wrapped in applied-control". Green once it was wrapped again.
- **2:** with follow-pads sending `:param-key :follow?`, the old table passed and the new row fails "unlocked, the edit applies". The reviewer's example, `param-check`'s `:value` in place of `:fx/event`, is no regression: `params/handle-update-param` reads either one, so the mutation passes, as it should.
- **5:** desc-test failed 3 times: the fn component under ext-get-env was called, and the one under ext-state got no `:state`.
- **3:** once rendered, the step grid window failed the guard: `[:check-box "step-grid-follow-pads" :on-selected-changed :chain/update-param]`, a real unwrapped control. Under the show lock it kept showing a tick the lock refused. It is wrapped now and the test is green. `ui-test.step-grid-test` passes (17 tests).
- **4:** with the held press ignored in `applied_value.clj`, the gesture test fails at once (it shows 2.0, and a second level is sent) rather than racing a sleep.
- **6:** with the four events taken out of `blocked-events`, each new row fails invariant 1 and the notice checks.
- **12:** rows for `##Inf`, `##-Inf` and `1e300` threw IllegalArgumentException (the long cast). They return `:skip` now. The `##NaN` and `"5000"` rows already passed.

## Tests run (all green at the end)

- **Unit:** `applied-controls-test` (10 tests, 295 assertions), `desc-test`, `grid-desc-test`, `vibes-desc-test`, `zone-patterns-desc-test`, `views.toolbar-test`, `views.tabs.perform-test`, `show-lock-test` (24/796), `input.link-test` (34/186), `streaming-engine-test busy-message`, `now-playing-test`, `drag-drop-cell-test`, `midi-settings-test`, `comments-test` and `docs-test` (14/100).
- **UI (headless):** `applied-value-test` (3/75), `step-grid-test` (17/86), `grid-test` (16/218), and `clipboard-test` `copy-lights-the-same-chains-paste`.
- **Checks:** kondo `src test scripts --parallel --fail-level warning` finds 0 errors and 0 warnings. The reflection check passes after `52c34805`.

## Deviations

- **Order:** 5 came before 3, because the timeline window is an `fx/ext-state`, and before 5 desc rendered its body without `:state` (an NPE in `editor-body`).
- **2:** a row can name `:shows`, a predicate for a value that isn't the edit (the modulator type's `{:id :sine}`). It can also name `:moves-to`, for an edit that moves its control (a zone map override from A to B renders as `zone-map-override-zone-b`).
- **3:**
  - The step grid's `:chain/*` controls send a target, not a place. The pipeline places them, so their rows pass through `wrap-step-grid-control-target` before `desc/run` (`:place`).
  - The step grid's row menu (`:287`) and its 8/16/32 buttons are plain menu items and buttons. They show no value, so they get no row. The guard still sees them now that the window renders.
  - The timeline's clip fields (`:timeline/apply-op`, `update-clip-param`, `update-clip-color`) are not lock-refused, so they get no rows either.
- **4:** the spinner test (`:74`) had the same sleep, so it got a witness too.
- **7:** applied-controls-test's `on-tab` and `main` are gone: `check-view!` takes `:tab` or `:desc`.
- **10:** `wait/until`'s 3 s replaces `eventually?`'s 5 s. The dropped-connect `Thread/sleep 50` (`:195`) is the same sleep-then-check, so it became `holds-for 50`.
- **13:** a nil `tc-start` means something. `tc/tc-start` returns nil for a start that is set but isn't a finite number, and subs-test pins nil in `now-playing`: no timecode range, never chases. So the default stays in `clock-texts`, named in its docstring and pinned by a row. It counts from 0, as it did before.
- **14:** the origin is read eagerly, the reviewer's second option. It is one scene lookup on a drag event.

## Left

- **Guard blind spot:** the guard can't see fn handlers. `custom_param_renderers.clj:417`'s Target Zone combo box dispatches `:chain/update-param` from a fn, with no applied-control, so under the lock it keeps showing a refused zone. This is a likely real bug of the same kind as 3, not fixed here. The ns docstring names the blind spot.
- **Not done:** review-ui-b F3's optional allowlist of native controls with fn handlers.
- **Still open:** ui-b's F10 and its skipped F9 vars, now marked open in 10-build §4.
