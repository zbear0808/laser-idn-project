# Repo deslop: lane output, as built

**Branch:** `repo-deslop/output`, forked from `repo-deslop/integration` at `fdf46b50`. Report: `05-output.md` § 5 batches 2–5, plus D1 for the lane's files.

## Commits

| Commit | What |
|---|---|
| `f73e2c69` fix(output) | A driver field spec's `##NaN` or `##Inf` `:min`/`:max` is refused by `validate` (`cue-timing/finite`). Before, it passed, and `coerce-int`'s `(long ##NaN)` made the range silently 0. Red first: `laser-show.output.driver-test/validate-checks-field-specs-test` had 2 failures (the two new rows), then went green. |
| `32cad72a` batch 2 | `idn.driver` `:open`/`:describe` read port, channel-id, output-config, target-mtu and fragmentation-enabled? with no `or`. `driver/idn-config` now sets `:target-mtu` and `:fragmentation-enabled? false`, so the exact-map rows of `projector-config-test` gain those two keys. `lsps/open` reads ctx's `:scan-rate`/`:fps` with no default. `driver` checks `:api` against `api/api-version`. `default-scan-rate` calls `scan-rate/clamp-to-range`. `discovery/plain?` uses `finite`, and `write-point!` uses `BIT_DEPTH_16`. The "as before" and "as on master" docstring notes are gone. |
| `d928dde3` batch 3 | Adds `stream/frame-scan-duration-us`, used by the engine's default duration, the IDN driver and LSPS. `duration?` now uses `finite`. `wanted` uses `rig/enabled?`. Removed: `create-engine`'s unreachable "No host" branch, multi-engine's `(or items [])`, and its second "not installed" throw. multi-engine's docstring loses "(v3)". |
| `2e2b73cd` batch 4 | `frame_service`: one private `guarded-chain`, used by the item and global effect chains. `:effective-beats` is read with no default (render-context and render-frames, ×4). `concatenate-frames` now comes straight from `animation.frames`, and the re-export is gone; multi-engine's test pattern names the var in `guard-safety`'s fn, and what it computes is unchanged. The speed-claim docstrings are gone. |
| `83c85550` batch 5 | `addons/load-all!`'s `:dir` is required. |
| `2f77799a` D1 | Unused bindings in `hello.clj` (`e`, `port` ×2), `output_config/bytes-per-sample`, and 3 tests. |
| `3afc6791` deslop | `frame-scan-duration-us` takes the frame interval, and LSPS and the engine precompute it as IDN does. This avoids computing it per frame. |

## Tests (focused, `clj -M:mac-arm:test -n …`), all green
- `idn.driver-test`, `idn.encoder-wire-test`, `idn.wire-property-test`, `idn.fragmentation-test`, `idn.output-config-test`, `idn.hello-test`, `idn.encode-as-before-test`
- `output.driver-test`, `output.lsps-test`, `output.discovery-test`, `output.addons-test`
- `backend.streaming-engine-test`, `backend.output-lifecycle-test`, `backend.multi-engine-test`, `backend.engine-wire-test`, `backend.idn-stream-test` (new `frame-scan-duration-us-test`), `backend.output-thumbnail-test`, `backend.output-errors-test`
- `backend.output-runtime-walk-test` at its default seeds only. No step was added: no lifecycle step can do anything new.
- `services.frame-service-test`, `services.show-clock-test`, `services.open-sweep-test`, `services.frame-concatenation-test`, `services.reproduction-test`, `timeline.playback-test`, and the frame-rendering tests of other areas (`vibes.reactions-test`, `test-support.starter-test`, `routing.zone-routing-integration-test`, `routing.legacy-shows-test`, `routing.zone-shows-test`, `timeline.recording-property-test`, `timeline.takes-walk-test`)
- `events.projector-handlers-test`, `comments-test`
- Headless UI: `ui-test.projector-drivers-test` (19), `ui-test.addons-settings-test` (6)
- kondo `src test` 0/0; `clj -M:mac-arm:reflection` passed; `:unused-binding` over the lane's dirs leaves the 2 below.

**Contact sheets** (`debug-output/output-lane-<show>-<cell>-{before,after}.png`, cells `[0 0]` and `[1 0]` of the `item-zones`, `timeline` and `starter` fixtures, `starter` with a global Scale on): before and after are byte-identical (`cmp`).

`frame_service_test/item-points-follow-the-stage-test`'s render-ctx now has a `:global-ctx`, as every real render's does. Its assertion is unchanged.

## Left, and why
- The service-id `or`s (`driver.clj` idn-config, `idn/driver.clj` open and describe): phase 1's.
- `discovery.clj` `:port (or (:port device) stream/IDN_PORT)`: the reader where a device's value enters. `events/core_test.clj:863` also pins a `:port nil` device → 7255.
- multi-engine's `apply-projector-effects` doesn't use `guarded-chain`, because its catch also covers `report-skips!`. Wrapping the helper would move that call out of the catch. `apply-show-look` guards a whole map of frames, not one frame.
- `driver/clamp-scan-rate`: its two callers are in other lanes (below).
- lsps `defaults` (7k), the plain-data gates (7j), the u16 wrap (7g), the encoder `:or`s, and create-engine's test `:or`: not clear calls.
- `hello.clj` `-main`'s `args`: tech-debt/07's. `discover-devices`' `timeout-ms`: a bug (below).
- The safety lines (S1–S3) are phase 3's.

## Round 2 (base `6e5f5a31`)

| Commit | What |
|---|---|
| `78685018` refactor(output) | `rig/output-number` is public now, and it is the one service-id reader: `driver/idn-config`, and `summary-parts`' `#n`, which tested `(and (integer? s) (pos? s))`, the same rule. `idn.driver`'s `:open` and `:describe` read `:service-id` bare, because both config builders set it. A nil or integer service id sends the same bytes as before. A non-integer one from a hand-edited file now sends 0, which is how the rig's stable id already counts it (before, it reached the encoder as it was). `discovered-idn-projector` is in lane events' file. |
| `c6c70eac` docs(plans) | tech-debt/07 § 1 Discovery: the ignored `timeout-ms`, re-read at `hello.clj:526-555` and `:534`. Its log-guard bullet now notes that `open` reads the service id bare. |

- `u/error-text`: `addons.clj:204` already used it (phase 1). `discovery.clj:145` writes the same fallback but with `.getName` (the full class name), and `events/core_test.clj:984` checks that: `"Acme Nova: java.lang.IllegalStateException"`. Moving it to `u/error-text` changes that notice to `IllegalStateException`, as E1 decided, but it needs that test edit, and the test file is lane events'. Left for the integrator (below). `output_errors/message` is a different rule (class and message), so it stays.
- `driver/clamp-scan-rate` stays. At `6e5f5a31`, `events/handlers/projector.clj:321` still calls it, and so does `views/tabs/projectors.clj:215`.
- Tests: `idn.driver-test`, `output.driver-test`, `backend.engine-wire-test`, `idn.encoder-wire-test`, `backend.multi-engine-test`, `backend.streaming-engine-test`, `routing.rig-test`, `output.discovery-test`, `output.lsps-test`, `backend.output-lifecycle-test`, `backend.output-runtime-walk-test` (default seeds), `events.projector-handlers-test`, `subs-test`, `views.tabs.projectors-test`, `output.addons-test`, `docs-test`, `services.frame-service-test`: 499 tests, all green. kondo `src test` 0/0; the reflection check passed (45 outside the output path).

## Requests for other lanes
- **Integrator** (one commit, two files): `output/discovery.clj:145` `{:error (or (not-empty (ex-message t)) (.getName (class t)))}` → `{:error (u/error-text t)}`, and `test/laser_show/events/core_test.clj:984` `"Acme Nova: java.lang.IllegalStateException"` → `"Acme Nova: IllegalStateException"`.
- **events:** `events/handlers/projector.clj` (`clamp-scan-rate` call, ~:322): `driver/clamp-scan-rate` → `scan-rate/clamp-to-range`. **views:** `views/tabs/projectors.clj` (~:215), the same. **Integrator**, after both land: delete `driver/clamp-scan-rate` and the words "; clamp-scan-rate keeps a scan rate in a driver's :capabilities range" from `output/driver.clj`'s ns docstring.
- **events:** `events/core.clj:458` and `:530` `(or … (addons/addons-dir))`. Give it once where the effect's map is made.

## Questions for the owner
- The hello timeout bug is now tech-debt/07's (round 2).
