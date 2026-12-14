# Alpha safety gaps P6–P7: as built

Branch `alpha-safety-gaps/p6-p7`, base master `a59fc769`, worktree `../laser-idn-worktrees/alpha-safety-gaps-p6p7`. Built on dark-means-dark P3's `:vibe/blackout-on` and `engine/restore-hold-ms`.

## Commits

| Commit | Phase | What |
|---|---|---|
| `01eb363f` | P6 | `show-time/WAKE_GAP_MS` (5000), `woke? [prev now]` |
| `65a2b445` | P6 | `show-clock/iteration` (now `plan-iteration`), `run-clock` dispatches `{:vibe/blackout-on :reason :wake :gap-ms n}` once and skips `tick!` until BLACKOUT is on or streaming is off |
| `c03b8d7e` | P6 | `engine/blackout-on [state event]`: with `:reason :wake`, the warning notice naming the gap |
| `3579023a` | P7 | `backend/dark-latch`: `engaged?`, `generation`, `engage!`, `release! [gen]` on one AtomicLong (CAS) |
| `194f51de` | P7 | `events/latching`: `engages?`, `stamps?`, `latching`; `:output/release-dark-latch`; the hold's `:vibe/release` and Stream return it; the pointer and trigger handlers carry the stamp |
| `5639b2c2` | P7 | the frame provider sends `(with-meta [] {:latched? true})` while engaged, before it reads the snapshot |
| `b37c7711`, `14374c20` | P7 | `app/create-app` builds what `fx/create-app` builds with `latching` outermost; `start!` and `stop!` release the latch |
| `1860740e` | P7 | TestFX: BLACKOUT darkens the engines while the event thread is busy |
| `c698b9a4` | — | `iteration` → `plan-iteration` (kondo: it shadows `clojure.core/iteration`) |
| `4132b216` | — | deslop: `dark-latch/carry-stamp`; the clock's plan in its own `try` |

Every commit on the output path carries `Safety-reviewed: owner all-★ on alpha-safety-gaps Q7/Q8, 2026-12-13`.

## Tests run (focused, mac-arm, a busy machine)

- Red first, then green: `show-time-test/woke-test` (no var); `show-clock-test/a-gap-while-streaming-turns-blackout-on-test` (no var); `engine-test/blackout-on-for-a-wake-says-why-test` (arity); `dark-latch-test` (no ns); `latching-test` (no ns, then three release tests red before the handlers changed); `multi-engine-test/latched-provider-sends-dark-test` (lit line and pattern came out); `renderer-wiring-test` (red on the old `create-app`); `toolbar-test/blackout-darkens-the-engines-while-the-event-thread-is-busy-test` (red with `latching` taken out of `create-app`).
- Green at the end, unit: show-time, multi-engine, output-lifecycle, output-runtime-walk (default seeds), dark-latch, events core, dark-contract, grid-trigger, input-mapper, input, triggers, vibes handlers, latching, recording-handlers, show-lock, trigger-walk, gamepad, osc, cdj-follow, frame-service, open-sweep, show-clock-replay, show-clock, settings-file, subs, recording-spans, recording, recording-walk, transport-walk, bindings, engine-fuzz, vibes engine, reactions, watchdog, renderer-wiring (also under `:dev:dev-validate`), docs, comments, engine-wire, streaming-engine (950 tests). Headless UI: addons-settings, dark-controls, now-playing, perform, reentry, rekordbox-import, streaming-status, timeline-editor, timeline-record, toolbar (143 tests). kondo `src test scripts` and `dev` clean; reflection check passed.
- No contact sheet: no frame of the show changes; a latched or woken engine sends `[]`.

## Deviations

- **`plan-iteration`, not `iteration`:** the contract's name shadows `clojure.core/iteration`, a kondo error. Its input is the last iteration's `{:nano-ns :wall-ms :waiting?}` (plus the clock's own `:logged-ms`), as §4.3's table needs.
- **The rules live in `events.latching`, not `backend.dark-latch`:** `engages?` reads a pad's MouseEvent with `events.handlers.vibes/pointer-action`, and a backend namespace shouldn't require a handler. `backend.dark-latch` keeps only the AtomicLong and the pure `carry-stamp`. Their tests are `events.latching-test/engages-test` and `stamps-test`; `dark-latch-test/a-late-release-never-undoes-a-press-test` keeps its name.
- **The stamp is `:dark-latch/gen`**, a plain keyword, so the handlers read it without an alias. A trigger input's release is stamped whatever it's bound to (`stamps?` has no state, as §5.1 says).
- **The stamp is carried, not re-made:** a `:dispatch` runs inline, not through the app's handler, so the pad's `:vibe/pointer` and `:trigger/input` pass their stamp to the `:vibe/release` they dispatch (`carry-stamp`).
- **Released in `start!` and `stop!`:** `start-test!` calls `stop!` first, so it is covered; `stop!` releases after the engines are drained.
- **`renderer-wiring-test`'s handler pin changed:** the app's handler is still the renderer's map event handler and goes to one agent on the event thread, but it is now `latching` around wrap-async's handler, not that handler itself. The test checks a BLACKOUT release reaches the agent stamped. Its renderer assertions are unchanged.
- **Effects' own dispatch isn't latched:** wrap-async gives effects its unwrapped dispatch; nothing they dispatch later (`:dispatch-later`, async replies) presses BLACKOUT or starts a stream today.
- **The wake notice clears after 6 s** (`h/show-notice`); the BLACKOUT banner stays.
- **A headless robot click is synthesized**, which a pad ignores, so the UI test presses BLACKOUT with `ui/mouse-click!`.

## Left

- Integrator: the whole unit, headless UI and dev suites; `OUTPUT_WALK_SEEDS=200` (the provider changed); the `^:timing` tests in `show-clock-test`, `streaming-engine-test` and `engine-wire-test`; `clj -M:mac-arm:test scorecard` (the provider gains one volatile read, *unverified* as free).
- Hardware (`plans/2026-11-25-manual-checks.md`, not this lane's file): H1 step 5's sleep row already names P6; a row for BLACKOUT on a pad while the app is hung (P7) could join it.
