# Verify A: 04 F1, 04 F2, 02 F2

**Verifier:** fresh reviewer, 2026-12-09. **Read at:** `7993635d` (= `e842569c` + plan files only; `git diff --stat e842569c HEAD` touches only `plans/`). Read-only. I ran nothing but `git grep`/`grep`, `wc`, and the report's own `/tmp/shrink04/self2.py` (plus a copy with the scope widened to the whole repo, `/tmp/verify-a-all.py`). No tests, no kondo.

## 1. 04 F1: IDN fragmentation can't be reached from src. **Confirmed**

- **No writer.** `output/driver.clj:188-200` `idn-config` builds the IDN config from scratch. It hard-codes `:target-mtu idn-driver/DEFAULT_TARGET_MTU` and `:fragmentation-enabled? false` (`:195-196`) and copies no projector or `:driver-config` key. `projector-config` (`:217`) is the only way to it, and `multi_engine.clj:232` is its only caller. `git grep` over src, dev, resources, scripts, docs and `.clj-kondo` finds no other writer: none in a rig file, a migration, a handler, the UI or an add-on. `driver/lookup` isn't consulted for `:idn`. Only `idn/driver.clj` requires `fragmentation`. (*Ran*)
- **Oracles.** Nothing in `test-resources/idn-reference/` is fragmented: README `:28` and `:71` mean IPv4 fragments. `reference_test` doesn't mention fragmentation. `idn-mock-receiver` is only the decoder in `wire_property_test:228-334` and `output_watch_test:49-66`. Deleting those tests leaves the pin and the library as they are. (*Ran*)
- **Line counts.** src: `fragmentation.clj` is 280 lines, and `idn/driver.clj` loses ~20 (`:11-12, :21, :32, :35, :51-52, :63-67, :91, :103-113`). That gives ~305. test: 291 + 107 (`wire_property_test:228-334`) + 18 + ~22 (`reproduction_test:6, :88-107`) + ~12. That gives ~450. Both match the report. (*Ran* `wc`)
- **What it missed (small).**
  - The kondo alias at `.clj-kondo/config.edn:57`.
  - Docstrings that mention it: `docs/OUTPUT_DRIVERS.md:151` ("unless it fragments"), `output/driver.clj:231`, `dev/output_watch.clj:156` and `stream.clj:212`.
  - `stream/CHUNK_TYPE_FRAME_SAMPLES_FIRST` and `SEQUEL` would be left with no reader. They stay anyway under the IDN-constants rule.

## 2. 04 F2: 57 public fns with no outside caller. **Overstated**

- **The counts reproduce.** In scope, 57 fns have docstrings, 194 lines, with jfr, djlink_sim and fragmentation excluded. Repo-wide, 679 docstring lines over 396 vars. (*Ran*)
- **The arithmetic.** The 194 already excludes `fragmentation`, so "less 34 that F1 deletes" counts it twice.
- **Two of the 57 can't be made private.**
  - `types.clj:84` `unit-box` (5 lines): make-point's `:inline` expansion uses it at `:111`, and make-point has 13 callers outside the namespace. Its docstring says "Public because make-point's inline expansion calls it".
  - `zone_effects.clj:25` `log-once*` (1 line): the `log-once` macro expands to it (`:41`), and `frame_service.clj:234` and `:480` use that macro.
- **One is public on purpose.** `hello.clj:278` `service-type-name` (1 line) is excluded in `.clj-kondo/config.edn:107` and `scripts/callgraph.edn:17`.
- **Corrected saving.** 194 − 7 = 187 lines in scope, or about 152 without the hello and generators overlap. The script's graph misses references inside syntax-quote, so every candidate needs a macro and `:inline` check. The repo-wide list also holds `colors/srgb->linear` and `linear->srgb`, which the `let-oklab` macros use (`colors.clj:100`).
- **Spot-checked and fine.** Ten of them: `compile-pos-x`, `compile-radial`, `eval-unified-keyframe-param`, `lsps/send-frame!`, `pass-quiet`, `capture-entries`, `count-in-beat`, `comp-take`, `color-params`, `rekey`, plus `enumerate-device-services`. None has a caller outside its namespace, and none is reached through `requiring-resolve`, `ns-resolve`, docs or edn. The only hits were look-alike names. (*Ran*)

## 3. 02 F2: interactive-canvas's `:on-scroll` and `:on-exit` have no caller. **Confirmed (one nuance)**

- **No caller.** There are 9 `ci/interactive-canvas` call sites, and none passes either key. `timeline_editor.clj:757` and `:771` put `:on-scroll` on the header and the lanes pane. The canvas's own desc starts at `:773`. The live code is `canvas_interaction.clj:233, 269-270, 283, 392, 412-424`. (*Ran*)
- **Extra saving.** The `ScrollEvent` branch of `extract-event-info` (`:105-113`, ~9 lines) dies too. That brings src to ~27 lines.
- **Nuance.** The test (80 lines) also checks that `:on-key` reaches the canvas and that a wheel bubbles up when the canvas has no handler. The report keeps the bubbling check. Once the handler is gone, nothing consumes scroll events, so bubbling still works. (*Read*)
