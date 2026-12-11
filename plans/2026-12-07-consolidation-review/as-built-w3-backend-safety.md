# As built: wave 3, lane `backend-safety`

**Branch:** `consolidation2/backend-safety` (base `086de549`). **Builds:** F-5 ★ (improvement-review item 1.3, 04 MR1) and D-2 ★ (tech-debt/06 P3's deletions).

## Commits

| Commit | What |
|---|---|
| `11d68932` | D-2: `streaming-engine/create-engine` and `stop!` move to NEW `test/laser_show/test_support/engines.clj`, and their test call sites are renamed (`test-engines/…`). `multi-engine/create-engines` is deleted with its `state.core` and `state.extractors` requires. Its two tests build engines through `output-runtime/wanted` and `create-engine-for-projector`, with every assertion kept. 06's plan text says what's done |
| `81507901` | Pin (tier 2), green on the old code: `idn-stream-test/over-limit-frame-is-cut-test`. P1c's frame (7,057 points that the safety zone ends dark) goes through an engine to the fake DAC, and each message that carries the config has 6,524 samples, the frame's first 6,523 as they were |
| `63d229e6` | F-5: NEW `frame-rules/cut-frame`, `sanitize-frame`'s limit arity, NEW `driver/frame-limit`, the engine's `:max-points`, the walk's invariant 8. `Safety-reviewed:` |
| `fb6365c3` | F-5: NEW `api/cut-frame`, LSPS cuts with it, C-12 in `docs/OUTPUT_DRIVERS.md` and AGENTS.md's two `C-1…C-12` mentions. `Safety-reviewed:` |
| `1eb7bb86` | deslop: a docstring |

## Design

- `cut-frame [frame n]`: a frame of n points or fewer comes back `identical?`. A longer one keeps its first n points if the last of them is dark. Otherwise it keeps the first n − `edge-dwell` points and adds `edge-dwell` dark copies of the last kept one. An n below `edge-dwell` + 1 counts as `edge-dwell` + 1, so C-1's two points always hold.
- `sanitize-frame [frame max-points]` cuts after its own rules, so the dark point it adds in front counts toward the limit. The one-argument form is unchanged, so no safety test was edited.
- `driver/frame-limit [driver config]` is read once, in `create-driver-engine`:
  - **IDN:** `stream/max-points-per-message` with the config included (6,524 at 16/16, 8,156 at 8-bit colour). Nil while it fragments.
  - **Any other driver:** `:max-points-per-frame` when it is a positive finite number, floored, at least 2 and at most `Integer/MAX_VALUE`. Anything else (nil, 0, −3, NaN, "4096") is no limit. So add-ons made before this still load and stream (decision 4).
- **Deviation from 04 MR1 step 3:** `idn/stream.clj`'s `limit-points` is not changed. It is the `idn` lane's file, and `wire-property-test` (also theirs, and staying unedited) checks that a cut message is the frame's first points. The engine now cuts IDN frames to the with-config limit before the driver, so `limit-points` never fires on an engine's frame. It stays for direct callers of `stream/`.
- **A visible change:** in the app, an IDN frame between the two limits is now cut to the with-config limit in every message. Before, it went out whole in messages without the config and was cut in the ones that carried it.

## Tests (focused only)

- **Red first:**
  - `frame-rules-test`: no `cut-frame`.
  - `idn-stream-test/over-limit-frame-ends-dark-test`: 459, 461 and 462 failed (more than 6,524 samples without the config, a lit last sample).
  - `streaming-engine-test/driver-max-points-is-honoured-test`: 836 failed.
  - `lsps-test/frame-is-cut-at-65535-points-test`: 211 failed after I changed what it expects.
  - Walk invariant 8, run with the engine change stashed: ":b was sent 51 points, ending lit".
- **Written after the fix (not red first):** `driver-test/frame-limit-test` and `api-test/api-cut-frame-is-the-engines-cut-test`.
- **Green:**
  - frame-rules, frame-rules-as-before, idn-stream, streaming-engine, engine-wire, multi-engine, output-lifecycle, output-runtime-walk (default seeds), lsps, driver, api, addons, encoder-wire, wire-property, reference, safety, docs and comments.
  - kondo (0 warnings) and the reflection check.
- **Not run:** the 200-seed walk sweep (the integrator runs it).

## What's left / for the integrator

- Run `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test`: the engine and the contract changed, and the walk has invariant 8.
- `lsps-test/frame-is-cut-at-65535-points-test`'s expected last point changed, as 04 MR1 planned ("its last point becomes the hold"). It is an LSPS wire test, not a safety test.
- Requests for other lanes, both docstrings that name the moved `streaming-engine/create-engine`:
  - `misc`: `src/laser_show/animation/show_time.clj:765`, `(streaming-engine/create-engine :frame-signal)` → `(streaming-engine/create-driver-engine :frame-signal)`.
  - `idn`: `src/laser_show/idn/fragmentation.clj:17`, `(streaming-engine/create-engine's option)` → `(test-support/engines' create-engine option)`.
- `test/laser_show/idn/encoder_wire_test.clj` (the `idn` lane's) got only D-2's mechanical rename: one require and three call sites. No assertion changed.
- Item 1.3 in `plans/2026-12-03-improvement-review/00-overview.md` isn't marked built: that file isn't this lane's.
