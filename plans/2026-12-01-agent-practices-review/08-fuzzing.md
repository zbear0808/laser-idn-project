# 08. Fuzzing and property tests

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** KEEP (tighten)   **Confidence:** High   **Effort if done:** M (1–3 days)
**In one line:** Seeded invariant tests are already the house style. Add four where bugs have been, write the pattern into the agent instructions, and drop the nightly agent that fixes and auto-merges.

Checked with grep, read and `git log` only. I ran no tests, so pass/fail results and run times come from plans and commits.

## 1. The idea, for this repo
Random inputs and event orders, checked against invariants after each step. "USB unplug" here is a DAC or network outage during IDN streaming. "Rapid timeline operations" are transport events mixed with late show-clock reports.

## 2. What already exists (file:line)
- 22 seeded `Random.`/`SplittableRandom.` generators in 15 test files, and no test.check (`deps.edn:12-30`):
  - sanitizer: `frame_rules_test.clj:38-57`, 2,000 frames with NaN, ±Inf and nil;
  - safety zones: `safety_test.clj:153-230`;
  - routing: `compose_test.clj:312`, `rig_test.clj:433`, `zone_remap_test.clj:424`;
  - timeline: `model_test.clj:401-411`, 500 random ops;
  - show edits with undo: `shows_handlers_test.clj:813-845`;
  - LSPS packet sizes over loopback: `lsps_test.clj:217`.
- A stateful walk, `vibes/engine_fuzz_test.clj`: 2,000 events through the real handlers and the clock step, late reports included. Seeds come from env vars, and a failure prints the seed and prefix (`:25-28`, `:972-980`). A 200,000-event `^:performance` soak builds on it (`engine_soak_test.clj:1-9`).
- Oracles ready for reuse: `fake_dac.clj:291` `check` (pure IDN stream rules) and `recording_driver.clj:34-51` (makes chosen calls fail, block or report busy).
- The rule behind them is planning-guide rule 7 (`.agents/rules/planning-guide.md:26`). Plans name `frame_rules_test.clj:23-57` as "the pattern" (`zones/03-phase-z1-safety.md:61`). Red-first runs are recorded: 7,592 failures with the sanitizer as identity (`output-runtime/02-phase2-output-safety.md:216`).
- Missing: shrinking (the "shortest failing prefix" is every event before the failure, `engine_fuzz_test.clj:956-970`), and any mention of the pattern in `.github/copilot-instructions.md:82-125`.

## 3. Evidence of need
Seeded runs pay off: 200 seeds found a FLASH-release bug (`4fa9eee8`). These areas had real bugs and have only example tests:
- **IDN encoder:** three encoding fixes (`2ffc38b1`, `c2c19463`, `88cd72e0`). The last one threw "for any message over 32,767 bytes". The tests use fixed sizes (`fragmentation_test.clj:169-284`) and a 4-point frame (`fake_dac_test.clj:10-39`).
- **Undo:** five fix commits in `state/history.clj` since 2026-11-11 (`85b44676`, `b2d41fdb`, `f04c7efa`, `1367ecc1`, `e2ae1da7`). Neither history test file has a seeded test.
- **Transport and late reports:** `b699583d`, `6bfb56e3` and `1a75392a` in three days. The reactivity audit (`44bf2a43`) and its follow-ups found them, not a test.
- **Driver outage:** `78650a43` (a frame went out without its config after an outage) surfaced only through a flaky timing test.
- **Effect registry:** L3 of `2026-11-07-improvement-review/06-testing-build-tooling.md:439-447` is still open. `effects_coverage_test.clj:118-137` tests default params only.

## 4. Cost and risks here
- Pure properties take seconds in the Linux unit job (`build-and-test.yml:227`).
- Threaded failure schedules are slow and flaky: `idn/driver.clj` reads `System/nanoTime` directly (`:86`, `:116`, `:203`).
- **test.check: no.** Inputs are already small, so failures print small. The long walks pick each step from the world (`engine_fuzz_test.clj:942-946`), so shrinking them means a rewrite. The repo wants the same assertions every run (`ecc26a13`). A 30-line shrinker over the recorded prefix gets most of the gain.
- **Nightly agent that opens a PR and auto-merges: DROP.** It's one developer, and the merge gate is a 3-OS UI suite: 72 min on macOS, with `:flaky-mac` skips (`build-and-test.yml:71-82`). Most fixes in §3 first needed a decision on behaviour, e.g. "decided as 'stop until timecode re-enters'" (`1a75392a`). An auto-merged fix would make that choice for him.

## 5. Recommendation
1. **IDN wire round trip** (S). Random frames of 0–7,000 points, every output config, start timestamps near 2^32 → `stream/frame->packet(-with-config)` (`stream.clj:348`, `:395`) → `dac/decode-all` and `dac/check`.
   ```clojure
   {:points 3277 :config oc/default-config :ts 4294967000}
   ;; => (dac/check datagrams) = [], every message <= 0xFF00,
   ;;    decoded count = (min points (stream/max-points-per-message config)),
   ;;    -1.0 -> -32767, 1.0 -> 32767, quantization monotonic
   ```
2. **Undo round trip** (M). Run k random undoable events through the pipeline, then k undos and k redos.
   ```clojure
   ;; after k undos: extract-document-state and [:rig-file :group-copy] = before
   ;; after k redos: = after the edits
   ;; a non-undoable event leaves [:history :undo-stack] alone
   ```
3. **Transport walk** (M). Play, pause, stop, seek, presses and timecode on and off, mixed with late and repeated `:show-clock/cue-ended` and chase reports. Reuse `random-step`/`take-step` (`engine_fuzz_test.clj:942-954`). A stopped transport opens only on Play or a press. A report for an old run changes nothing. The playhead stays in [0, length].
4. **Registry property** (S). Every effect, preset and modulator gets random in-range params on random frames. Output stays finite and blanked points stay dark (probe p9). Exemptions go in a table like `param-exemptions` (`effects_coverage_test.clj:20`). New effects get covered without new tests.

Also:
- Three lines in the copilot instructions' Testing section: fixed seed, print it and the failing input, env var for more seeds, links to both example files. Plans get deleted when done (`2c92ae60`), so the pattern can't live only there.
- One prefix shrinker for the walks.
- **Driver outage schedules: DEFER** until `idn.driver` takes a clock, then add seeded fail/block schedules checked by `dac/check`.
- **Who and when:** the agent on a phase writes these as the plan's §7 invariants and runs a wide seed sweep by hand before merge, as `4fa9eee8` did. A weekly Linux-only sweep that opens an issue is optional. No PR, no merge.

## 6. Overlaps
- TDD: red-first runs and mutant checks.
- CI: cost of the UI gate.
- Simulators: the fake DAC and recording driver.
