# As built: lane B (timeline, vibes, services, backend, output, idn, profiling)

Branch `helper-reuse/timeline`, forked from `helper-reuse/integration` at 83cb49c2. Builds `review-02-timeline-vibes-backend.md` (not its section A, which phase 0 did, except A7's call sites).

## Commits

| Commit | Finding | What |
|---|---|---|
| bc9706dc | E1, E2 | fix(vibes): watchdog `limit-ms` and rotation `setting` give the default for `##Inf`/`##NaN` |
| da4fae96 | E3, E4 | fix(timeline): `normalize-item` normalizes a `##Inf` start or length; `spans-end` skips a span end that isn't finite |
| 63f3d9f7 | E7 | fix(timeline): layout's `clamp-detail-height` and `automation-points` read through `cue-timing/finite` |
| 63a81d2d | B5 | fix(services,backend): show_clock and output_runtime use `fit-guard/whole`/`tens` (nil for nil, NaN, Inf); private copies deleted |
| 262da3c4 | B7 | refactor(idn,output): `stream/clamp-scan-rate`, scan-rate's `bound`, driver's `plain-edn` use `cue-timing/finite` |
| 8ce16b04 | B6, A7 | refactor: `worker/daemon-thread` at the three sites; `timing/ms->nanos`, `nanos->ms`, `nanos->micros` at the hand-written sites |
| bd54a15d | B8 | refactor(idn): the encoder writes points with `run!` |
| a5b52435 | B1 | refactor(idn,output): the encoders use `t/clamp-coord`/`t/clamp-unit`; private clamps deleted |
| 68661d40 | B2, B3, B4, B9 | refactor(services): frame_service reuses `merge-zone-maps`; `u/mod-double`, `Math/clamp`, `u/removev`, transducers |
| 3daa7e92 | C1, C2, C3, E6, E6b | refactor(timeline): `replay/finite-point?`, new `replay/moved?` and `replay/curve-points` shared with recording; `quantize/clamp-amount` (public) used by model; `cue-timing/tempo` in `count-in-beat` |
| 7257ac12 | C4, C5, D1-D3, and-list, cell-label | refactor: `u/index-where`, `insert-at`, `remove-at`, `removev`, `seek`, `and-list`, `cell-label` in model, vibes/library, output/addons |
| c819cf02 | D1-D5, D7, D8 | refactor: `update-vals`, `u/map-into`, `set/map-invert`, `u/removev`, `u/seek`, `u/concatv` in recording, replay, layout, vibes engine/reactions/faders, output/driver |
| 424e0f26 | F1 | fix(profiling): frame samples are a PersistentQueue, not a 1,000-element vector copied every tick |
| 71e71d61 | B10 | refactor(timeline): `track-effects?` is a recursive `some`, not a `tree-seq` |
| d2050525 | B12 | refactor(output): discovery's two first-of-filter reads are `u/seek` |
| 4d5d7b28 | lane C's note | refactor(timeline): recording reads a show with `shows/show-at` (5 sites) |
| d4db84cd | | two coercions kondo called redundant |

## Bad-value fixes: red, then green

- E1/E2 `vibes.watchdog-test`, `vibes.rotation-test`: red, 1 failure (watchdog `##Inf`) and 4 failures (rotation `:seconds` and `:pause-beats`, `##Inf` and `##NaN`); green after. With `cue-timing/finite`, rotation's `due-allocates-nothing-when-idle-test` failed (240,904 bytes per 10,000 calls: it boxes a saved Long each tick), so rotation's `setting` checks `Double/isFinite` itself. The docstring says why.
- E3/E4 `timeline.model-test`: 3 failures red (`##Inf` start and length kept; `content-end` `##NaN` and `##Inf`); green.
- E7 `timeline.layout-test`: 3 failures and 1 error red (`##Inf`/`##-Inf` height clamped to an edge; a NaN value drawn; an NPE for a NaN beat); green.
- B5 `services.show-clock-test/cue-warnings-round-only-finite-numbers-test` (red: an NPE) and `backend.output-lifecycle-test/load-rounds-only-finite-numbers-test` (red: 0, Long/MAX_VALUE, Long/MIN_VALUE); green. Consumers checked: the load-warning texts `str` a nil, `load-percent` checks `number?`, the LOW FPS sort puts nil first. `cue-line-text`'s `(grouped (:points item))` would throw on a nil `:item :points`, but compose counts that as a long, never NaN (see requests).
- F1 `profiling.frame-profiler-test/recording-a-frame-sample-copies-none-of-the-kept-test`: red at 6,122 bytes allocated per call (a count, not a timing), green under 1,024; `frame-samples-keep-the-last-1000-test` pins what is kept.

## Equivalence checks

- **IDN bytes (B8, B1, A7's timestamp):** a SHA-256 over every packet of 7 frames (0 to 5,000 points) × 3 bit depths × config on/off × single-scan on/off, through `frame->fragmented-packets`, `frame->packet-with-config` and `frame->packet`, was `0d1ab897…00b1` before and after both commits (script outside the repo, `../hr-timeline-scratch/idn_bytes.clj`). `idn.reference-test`, `fragmentation-test`, `encoder-wire-test`, `encode-as-before-test`, `wire-property-test` and `backend.idn-stream-test` passed before and after. No oracle was touched.
- **Contact sheets:** 42 sheets, every cell of the six legacy fixture shows (`routing.legacy-shows-test/open-show`), beats 0 to 7.25. They are in `test-results/hr-timeline-sheets/before/` (made at 83cb49c2 before any edit) and `test-results/hr-timeline-sheets/after/` (made at d4db84cd). `diff -r` finds them byte-identical. Two runs at the base were identical too, so the sheets are deterministic. I looked at `timeline-0-0.png`.
- `sample-format-as-before-test` pinned the deleted 3-argument clamp. It now pins what the encoder calls at its two bounds against the 309ba9f1 cond, bit for bit. The reversed and odd bounds, which no caller uses, went with the fn, and so did their `:bounds-reversed` floor.
- `track-effects-looks-at-every-level-test` (new) passed on both the old `tree-seq` version and the new one.

## Tests run (focused, all green at d4db84cd)

timeline: model, layout, quantize, replay, recording, recording-count-in, recording-property, recording-spans, recording-walk, takes, takes-walk, takes-pin, shows. vibes: watchdog, rotation, engine, engine-fuzz, faders, reactions, library. services: frame-service, frame-concatenation, show-clock, show-clock-replay, reproduction, open-sweep. backend: streaming-engine, output-lifecycle, multi-engine, engine-wire, idn-stream. idn: reference, driver, fragmentation, encoder-wire, encode-as-before, wire-property, output-config. output: driver, addons, discovery, sample-format, sample-format-as-before, lsps. Also profiling frame-profiler, routing legacy-shows, test-support contact-sheet and common worker. kondo `--fail-level warning` on `src test`: 0 errors and 0 warnings. `clj -M:mac-arm:reflection`: passed, with the baseline unchanged. I didn't run the output walk sweep, a 200-seed sweep, the scorecard or the full suites (the integrator runs them). Every speed claim here is *unverified*.

## Skipped, and why

- **Safety stage:** the B7 items in `multi_engine` (`engine-inputs`' brightness), `frame_rules`/`safety` `finite?`.
- **`streaming_engine/duration?` (B7):** it runs per frame, and `cue-timing/finite` would box a driver's Long. Its hand check stays.
- **E5 (`timeline/shows.clj` `tc-start`/`len`):** my prompt allows only phase-0 call-site swaps in that file. See the requests.
- **D6 (recording's two remove-of-key sites):** `u/remove-keys` gives nil for a nil map and throws on a sorted one.
- **D9 (`replay/source-view`):** dropping the `(+ x 0.0)` turns `-0.0` ages into `-0.0` where they were `0.0`, which changes bits.
- **D7 `vibes/engine.clj:221`:** no clearer.
- **B11 `driver/clamp-scan-rate`:** an API name the owner may keep.
- **B13 (`idn/hello.clj`):** `send-ping`, `send-rt-channel-message`, `send-rt-channel-message-with-ack` and `send-rt-close` have no caller in `src`, `test` or `dev`. They are a deletion candidate for the owner, not a rewrite.
- **B14, frame_service `:105`/`:726`, `show_clock.clj:229`:** cosmetic, or not equivalent (the review says so).
- **recording 1323/1984:** a fresh take per track reads better as `(fn [t] [t …])`.
- **`timeline/takes.clj` and `vibes/refs.clj`:** they keep their own index-of and `without`. Both namespaces require nothing by design.
- **`vibes/library` `move-vibe`:** keeps its own clamp, so a BigInt index can't reach `u/insert-at`'s `(long i)`.
- **frame_profiler reload:** `!samples` is a `defonce`, so a REPL that `require :reload`s it keeps its old vector. Restart that REPL.

## Notes from the integrator

- Lane C's item: recording's `(get-in state (shows/show-path id))` reads became `shows/show-at` (4d5d7b28). A nil id gave nil before too, since no show is keyed nil. The write at 1397 keeps the path.
- On `helper-reuse/integration`, `u/insert-at` and `u/remove-at` now return a plain PersistentVector. The values are the same, so my call sites in model and library need no change.

## Requests for other lanes

- **Owner of `timeline/shows.clj` (phase 0 / integrator):** E5. `tc-start` (about :152 and :352) and `len` (about :238 and :322) let `##Inf` through `number?`. Read them as `(or (cue-timing/finite start) 0.0)`, with a test first.
- **Lane D (views):** `load_warning/grouped` throws on nil (`(double nil)`). Today `cue-line-text` passes it `(:item :points)` and `meter-tooltip` passes it `budget`/`scan-rate`. No caller sends nil now, but `fit-guard/whole`/`tens` can return nil.
- **Lane A (animation):** `effects.common/clamp-normalized` could point at `t/clamp-unit` (02 B1's last part).
