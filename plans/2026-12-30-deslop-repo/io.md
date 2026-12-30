# Lane io: as built

Branch `deslop-repo/io`, base d56bb9196. Files: `events/`, `state/`, `input/`, `idn/`, `output/`, `backend/`, `services/`, `dmx/`, `status/`, `common/`, `profiling/`, `dev/`, `app.clj`.

## Changed

**`or` defaults**
- `state/history.clj`: `begin-transaction` and `push-undo-snapshot` take `:now`; the handlers read it once with `timing/current-time-ms` (`events/handlers/history.clj`, `step_grid.clj`). A coalescing top step always has `:last-touched`, so its two fallbacks go. A snapshot's `:timestamp` was read only by one of those, so it and `recording-step`'s `now` go, with the one assertion on it in `history_test.clj`. `default-description` ("Action") and the handler's `"Edit"` go: every begin-transaction event has a label.
- `extractors/active-cues`, the rekordbox import's shows and its dialog's timecode: `state/domains.clj` gives them. `default-timecode` goes; its test reads `closed`.
- Values every caller passes: the rig writer's `:seq`, `unique-group-id`'s name, the timeline grid's snap value, the browser's category, `:list/perform-drop`'s `:items-path` (two test events now pass it).
- The trigger mode handlers read `:mode` of the combo's item, which never has one: that arm goes.

**Private:** `keyframe/handle-update-keyframe-param`, `keyframe/handle-set-interpolation`, `show-lock/locked?`, `output-config/bytes-per-color`, `bytes-per-xy`, `stream/packet-size-without-config`, `learn/deliver-capture!`, `osc/step` (its fader rule moved to `create-osc-handler`'s docstring), `grid/trigger-type`, `grid/grid-key`, `words/network-names`.

**Dead:** `get-active-global-effects`' `except` arity and `addons/load-all!`'s `:parent-loader`: no caller, in `src/` or tests.

**Baseline:** `or-default-baseline.edn` has no entry for this lane's files.

## Left, and why

- `select-items`' `:replace`: `views/applied_controls_test.clj` (ui lane) sends no `:mode`.
- `(or (:id event) :toggle)` and `:default` in the trigger mode handlers: not sure a combo never sends nil.
- `wrap-channel-message`'s `client-group`, `frame->packet*`'s options: the IDN reference and wire tests call them without.
- `rig-store/read!`'s `:now` and `:zone`, `start-test!`'s nil state, `load-all!`'s `:platform`, `discovery/scan`'s `:timeout-ms`, an exporter's `:max-points`, `cell-label`'s nil: documented options, each read in one place.
- `output-runtime/load-of`'s `:regions` 0: not sure the composed path always counts them.
- `input/action-name`'s `:binding`, IDN port and bit depths, driver messages, MIDI channel: values from a file, driver or device.
- `add-grid-cue`'s start, region and automation spans, history descriptions: real fallback chains.
- Finite checks: the only `Double/isNaN` (`persistent/nan?`) asks for NaN itself. `handle-select-range`'s `number?` lets NaN through, where `finite` would not, so it isn't the same result.
- Test-only vars kept: test seams, IDN command constants, `compact-config`, `frame->packet*`, `cue-ticks` (the contact sheet), `undo-label`, `redo-label`, `get-continuous-value`, `get-active-*-effects` and `show-grid` (the only way tests of other behaviour see those chains), profiler samples, `default-show-files` (dev).
- `extractors/grid-size` is test-only, but `subs.clj` names it in a docstring: see the request.
- Not opened for editing: the safety-stage files and fns, `streaming_engine.clj`, `show_clock.clj`, `process_priority.clj`, `djlink_sim.clj`, `output/api.clj`.

## Requests for other lanes

- ui: in `subs.clj`, `grid-size`'s docstring, `(extractors/grid-size)` → `(extractors/cue-grid-size)`. Then `extractors/grid-size` can go, its tests calling `cue-grid-size`.
- ui: in `views/applied_controls_test.clj:269`, add `:mode :replace` to the `:timeline/select-items` event. Then `handle-select-items`' default can go (`timeline_handlers_test.clj:49` needs it too).

## Tests

- Commits: 941935cbd (defaults), 1a0f9c545 (private), 11d51b702 (dead).
- kondo `src test`: 0 errors, 0 warnings. Reflection check: passed, baseline unchanged.
- Warm JVM, on the first commit: 22 namespaces, 526 tests, 0 failures. On all three: 776 tests over the touched namespaces and their neighbours, `or-defaults-test`, `comments-test` and `docs-test` included, 0 failures; and 57 headless UI tests (rekordbox import, toolbar, timeline toolbar, add-ons settings, step grid), 0 failures.
- Not run: the full suites, seed sweeps, `^:timing` tests.
