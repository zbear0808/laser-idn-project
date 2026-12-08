# Repo deslop: as built, lane timeline

**Branch:** `repo-deslop/timeline`, forked from `repo-deslop/integration` at `fdf46b50`. Report: `04-timeline-vibes.md` § 5 batches 1, 3, 4 and 5, plus `01-views.md` § 5 batch 1's call sites in the `visual_editors/timeline*` files.

## Commits

| Commit | What |
|---|---|
| `8fe812c2` | Batch 1 (T1): clip start and length read bare in model, takes, replay, layout, gesture and the editor. `takes/start-of` and `end-of` are public, and replay uses them. |
| `cdcd9f7e` | D4 (N1): an unnamed cell in a recorded clip or FX item is named by `u/cell-label` ("A3"). `replay/fx-name` is public, and recording's span info calls it. |
| `d17e1ed8` | Batch 3: dead `(or coll {})`, view defaults, nudge/tc-start/quantize-amount defaults, recording's `cause-beat`, `cursor-beat` and `tick-beats`, `"Take"` as a def, `cue-timing/positive` for quantize's grid, `layout/item-rect` deleted, two docstrings. |
| `d9ff56b1` | Batch 4: reactions' `envelope` merge and grid size, library's `make-from-rows`, `matcher/matches?` without its pass-through, D6 deletions in triggers, `test-support.vibe-starter`. |
| `16b891cd` | Batch 5: rekordbox `assign` without `:or`, `sequence-no`, `positive` through `cue-timing/positive`, `shows/untitled`, `test-support.timeline-close/close?`. |
| `deaaff68` | D1: the 3 unused bindings kondo's `:unused-binding` found in my files (all in tests). |
| `3387a24f` | Views batch 1's sites in my files: cursor, selection, browser tabs, detail height and the ruler's fps. |
| `c733b3d3` | Round 2 (the integrator's note): `playback/clip-timing-ctx` loses `(dissoc :trigger-time)` and its docstring sentence. At `1090ed7b` every timing context comes from `cue-timing/get-cue-timing-context` or `get-global-timing-context`, and neither puts `:trigger-time` in. `time/elapsed`'s fallback to it only runs without accumulators, and this fn always sets them. **Deleted with it (D6):** `playback-test/clip-timing-ctx-test`'s fixture key `:trigger-time 12345`, its `(is (not (contains? ctx :trigger-time)))`, and the `(dissoc ctx :trigger-time)` around its first assertion. Those only checked the deleted dissoc; the local-time assertion stays. |
| `75faf83d` | Round 2: `draw.clj:66` reads the offset with `takes/clip-offset`. No other `(or (:timeline/offset …) 0.0)` is left in my files: `replay.clj`'s `saved-offset` is a `finite` reader. |

## Tests

**Round 2** (on `58cc6675`): the integrator's merge resolutions in `layout.clj`, `model.clj`, `rotation_test` and `watchdog_test` read as meant. Bare reads with `takes/clip-offset`, and `vibe-starter` beside `test-support.alloc`. Green: 36 focused unit namespaces (462 tests; the takes, recording and transport walks and the engine fuzz at default seeds), UI `timeline-visual-test` and `timeline-editor-test`, and kondo on `src test` with 0 errors and 0 warnings.

**Round 1:**

- T1 turned out to be unreachable. `normalize-timeline-cue` runs on open, after every `apply-op`, and in `wrap-normalize-timelines` after every event. Recording's pass items always carry both keys. So instead of a red test, `model-test/apply-op-output-is-normalized-test` now pins the invariant: every top-level item has a finite start ≥ 0 and a duration ≥ `min-clip-length`. It was green before the change.
- D4 red run first: 4 failures (`recording-test/pass-takes-two-tracks-test`, `recording-spans-test/spans-are-the-items-the-pass-writes-test` and the NEW `replay-test/an-unnamed-cell-s-fx-item-is-named-as-the-grid-names-it-test` ×2). Green after the fix. The expected values "Cue 3.1" became "A3" (owner's D4).
- Green, each at its default seed: the timeline tests (model, takes, takes-pin, replay, layout, playback, shows, timecode, quantize, recording, recording-spans, recording-count-in, recording-property, the takes, recording and transport walks), the vibes tests (engine, engine-fuzz, library, reactions, rotation, watchdog, faders, refs), the triggers tests (matcher, shuffle-bag, tap-tempo), djlink decks, all 8 rekordbox tests, `events.handlers.vibes-test`, `events.trigger-walk-test`, `events.timeline-handlers-test`, `events.rekordbox-import-handlers-test`, `rekordbox-import-subs-test`, `services.frame-service-test`, the visual-editors timeline tests (gesture, drop, inspector) and `comments-test`.
- UI tests, headless: `timeline-editor-test`, `zone-patterns-test`, `timeline-visual-test`, `timeline-record-test`.
- kondo on the whole tree: 0 errors, 0 warnings.

**Deleted test vars (D6):** `laser-show.triggers.janitor-test/removes-expired-entries`, together with the namespace. It only tested `janitor/remove-expired`, which is deleted along with `janitor/touch`, `janitor/prune-history`, `matcher/matching` and `matcher/normalize`. Nothing in `src` or `dev` called any of them.

## Left, and why

- `playback/clip-timing-ctx`'s `(or (model/clip-start clip) 0.0)`: the render is handed raw timeline cues (`frame_service_test`'s fixtures have `:tracks` but no timing), and it runs per frame. Reading it bare threw in 13 frame-service tests.
- `playback/djlink-beat`'s `(or latency-ms 0.0)`: `playback-test/latency-test` asserts "none set: 0".
- `rotation/auto?` and `setting`: `rotation-test/due-allocates-nothing-when-idle-test` failed both ways. `settings`' merge allocates on every tick, and `cue-timing/finite` boxes a long. The hand-made finite check is the allocation-free one.
- `library/take-id`'s `(or (:next-id vibes) 1)`. Round 2 rechecked it: phase 1's open merge (`persistent/replace-at-path`, `:merge-defaults?`) now brings the domain's `:next-id 1` into a saved `[:config :vibes]` that lacks it. But `library-test/add-vibe-makes-a-unique-id-test` asserts "a library without :next-id starts at 1" (`add-vibe` on `(dissoc library/empty-library :next-id)`). Read bare, it threw an NPE there, so the `or` stays under the never-loosen rule.
- `decks/position-at`'s `(or pitch 1.0)`: the playback and show-time tests build deck entries without `:pitch`, and it runs per tick.
- `library/cell-name`: it is not a pass-through. It takes `[col row]` for `map`, where `u/cell-label` takes `col row`.
- The `:src` default to `:input`: each site's chain differs, and the one place to give the default is where input events are made, which is outside my files (`events/handlers/triggers.clj`).
- `tc-start` stays in `timeline.shows`. Its call sites span three other lanes' files, so the integrator moves it after the last lane lands (round 2). `show-seconds`' docstring no longer explains the require cycle. The sites are listed below.
- `shows/invariant-violations` ("For tests"): several handler tests use it as an oracle, so it isn't code that only its own tests call.
- `takes_walk_test`'s `close?` treats nil as 0 (an absent offset), and `replay_test`'s compares structures at 1e-6. Neither is a copy.
- `recording.clj`'s nesting: survey-followups item 1.
- D7: no fn was made private.
- Behaviour beyond D4: in `onelibrary`, a non-number from the database in a length, size, bitrate or content id now reads as absent where it used to throw (`cue-timing/positive`).

## Requests for other lanes

- **Integrator, after the last lane lands:** move `tc-start` into `laser-show.timeline.timecode` in one commit. Delete `shows/tc-start` (shows.clj:139-148, keeping its docstring), add it to timecode.clj before `show-seconds`, and change `show-seconds`' `(or (cue-timing/finite (:timeline/tc-start cue)) 0.0)` to `(or (tc-start cue) 0.0)`. Replace `shows/tc-start` with `tc/tc-start` at `subs.clj:2885`, `events/handlers/shows.clj:214`, `timeline/playback.clj:139` and `:142`, `timeline/shows.clj` (3 calls, plus `timecode.clj:96`'s docstring), `timeline_editor.clj:901` and `timeline/inspector.clj:332`, and in `shows_test.clj:548-552`. Both other files already require `timecode :as tc`.
- **Lane anim (round 2, replaces round 1's request):** `animation/show_time.clj:601` `:latency-ms (get-in state [:config :djlink :latency-ms] 0)` becomes `:latency-ms (get-in state [:config :djlink :latency-ms])`. On open, `[:config :djlink]` is now merged over its domain map (`{:enabled? false :latency-ms 0}`, `domains.clj:312`), and `build-initial-state` has the key too, so `show_time_test.clj:1431`'s expected `:latency-ms 0` comes from the domain. `playback/djlink-beat`'s own `(or latency-ms 0.0)` stays, because `playback-test/latency-test` pins it.
