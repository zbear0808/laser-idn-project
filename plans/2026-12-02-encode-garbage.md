# The encoder's garbage

**Status:** Done (built on `frame-copying/p4-encode`, 2026-12-04: `3ae3895f`–`fd7e00ba`; reviewed and integrated on `frame-copying/integration` with frame-copying phases 2 and 3, review fixes `181584df`; merged into master as `6cc63379`, 2026-12-04)   **Last verified against:** `6cc63379` (master)
**Depends on:** none   **Supersedes:** none   **Related findings:** agent practices review 16 §5 (`plans/2026-12-01-agent-practices-review/16-perf-scorecards.md@40257272`) and follow-up #7; `plans/2026-12-01-agent-practices-review/as-built/d4.md@40257272`'s findings; frame-copying phase 4 and its follow-up 1 (`plans/2026-12-04-frame-copying/00-overview.md` §4.3)

Tier 1: no state, events, effects or wire bytes change. Written against `af7e3825`; re-checked on `309ba9f1` (2026-12-04), after the IDN conformance work (`plans/2026-12-02-idn-conformance/00-overview.md@40257272`) changed `idn/fragmentation.clj`, `idn/hello.clj`, `idn/stream.clj`'s parser and the IDN driver: the sources and their bytes are as written (the probe counts the same to the byte), and the lines cited are `309ba9f1`'s. This brief changes none of those files. The encode runs on each projector's streaming thread, at the engine's frame rate (sanitize at `backend/streaming_engine.clj:586`, encode in `idn/driver.clj:150` and send at `:201`).

## Repro
`clj -M:mac-arm:test scorecard`: `encode` (`test/laser_show/perf/scorecard_test.clj:152`: `sanitize-frame`, `frame->packet` and `wrap-channel-message` on 1,000 points) counts **488,930 bytes per call** for an 8,024-byte packet (60.9×). Counted 2026-12-02 on an Apple M1 (16 GB), Homebrew OpenJDK 25.0.5, the counting JVM's `-XX:-DoEscapeAnalysis -XX:+UseSerialGC -Xmx1g`, load 2.1–2.3. A probe (`plans/2026-12-01-agent-practices-review/as-built/g5.md@40257272`, with its source: ThreadMXBean, 3,000 calls to warm up, 500 counted, a fresh JVM per number, same machine, load 2–10) splits it by step:

| JVM | encode | sanitize | packet | wrap |
|---|---|---|---|---|
| escape analysis off, the scorecard's flags | 488,922 | 45,946 | 434,850 | 8,162 |
| escape analysis on, defaults (G1), 5 JVMs | 96,586 in each | 45,946 | 42,514 | 8,162 |
| escape analysis on, `:laser-show`'s flags (ZGC, `NewRatio=1`, `CompileThresholdScaling=0.1`), 3 JVMs | 118,018 · 85,994 · 101,938 | | | |

With escape analysis on that is 5–7 MB/s per projector at 60 fps (`fc9d310` measured 99 KB per engine frame).

## Where it comes from (bytes per call, 1,001 samples)
1. **Boxing in the five conversions per sample.** `write-point!` (`idn/stream.clj:300-304`) calls `normalized->output-xy` and `normalized->output-color` (`idn/output_config.clj:99`, `:113`) with Object arguments. Each boxes its double for `u/clamp` (`common/util.clj:13`, an Object fn), multiplies an Object by a long constant (boxing the constant too) and returns a boxed Short or Integer: 88 bytes per xy call, 83 per colour call. Escape analysis off: 424 KB of the packet step's 435 KB. On: 34–50 KB in `write-point!`'s loop (two JVMs), but 0 for the conversions called alone, so what C2 removes depends on what it inlines. **Smallest change:** primitive signatures (`^double` value, `^long` depth, `^long` return), clamping with `Math/max` and `Math/min` in place of `u/clamp`, and `write-point!` passing `(double (point t/X))`.
2. **`every?` in `sanitize-frame`** (`idn/frame_rules.clj:24`) walks the frame with `first` and `next`: one ChunkedSeq per point, 40,114 bytes, with escape analysis on or off. In the app it is the largest source. **Smallest change:** check the points with `reduce` and `reduced`, which walks the vector's arrays without a seq.
3. **Two copies of the packet:** `frame->packet` copies its buffer into a new array (`idn/stream.clj:427`), and `wrap-channel-message` copies that again behind the Hello header (`idn/hello.clj:333-335`): 16 KB against the 8 KB floor. Out of scope (below).

The rest: `into` putting the dark point in front (`idn/frame_rules.clj:27`, 5.7 KB) and `doseq`'s chunks (`idn/stream.clj:424`, 2 KB).

## The change, the rule to keep, the tests
- Change 1 in `idn/output_config.clj:99-122` and `idn/stream.clj:289-325`; change 2 in `idn/frame_rules.clj:24`. Nothing else.
- **The wire bytes don't change:** the same clamping, the same truncation (`(short …)` and `(int …)` truncate as a `long` cast does), NaN still encodes as 0. `laser-show.idn.reference-test`, `laser-show.idn.wire-property-test` and `laser-show.backend.idn-stream-test` stay green with no change to them, as do `laser-show.idn.output-config-test`, `laser-show.idn.frame-rules-test/sanitize-examples-test`, `…/sanitize-invariants-test` and `laser-show.output.sample-format-test`.
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: `encode`'s baseline in `test/laser_show/perf/scorecard.edn` goes down in the same commit (the test fails below × 0.85 until it does). About 27 KB is expected, *unverified* until counted. The commit quotes the probe's escape-analysis-on row before and after.
- Lint at `--fail-level warning`, and `clj -M:mac-arm:reflection` adds no reflection in `idn/`.
- `idn/frame_rules.clj` is on AGENTS.md's safety ask-first list. Change 2 is a refactor that leaves its assertions alone, which the list leaves free; its commit carries `Safety-reviewed:` all the same, or CI warns.

## Out of scope
- The copies (source 3): removing one changes what `frame->packet` returns, which `fragmentation.clj` and the driver use. A later brief.
- Fragmented frames and `frame->packet-with-config` (they share the conversions, so change 1 helps them for nothing); the `chain-*` and `tick` metrics; times (no µs claim here).

## As built

**Status:** built on `frame-copying/p4-encode` from `309ba9f1`, 2026-12-04, as phase 4 of `plans/2026-12-04-frame-copying/00-overview.md`, with that plan's follow-up 1 for `output/sample_format.clj`'s `clamp`. Integrated with phases 2 and 3, the full suites run once on that tree (the frame-copying plan's As built, "Phases 2–4"), and merged into master as `6cc63379` (2026-12-04).

| Commit | What |
|---|---|
| `3ae3895f` | red first: `laser-show.idn.encode-as-before-test` (the conversions, `write-point!` and whole packets against copies of `309ba9f1`'s) and `laser-show.output.sample-format-as-before-test`; `plans/2026-12-04-frame-copying/probes/encode_probe.clj` (g5's probe, plus LSPS's encoder) |
| `c529eef8` | red first: `laser-show.idn.frame-rules-as-before-test` (`sanitize-frame` and the `t/blanked?` it read, against today's; `Safety-reviewed:`) |
| `e47c480d` | change 1: the conversions take a `^double` and give a `^long`; `write-point!` hands them doubles; `:encode` lowered |
| `803adb4a` | change 2: `sanitize-frame` checks by `reduce` (NEW private `all-good?`); `:encode` lowered (`Safety-reviewed:`) |
| `7deccd85` | `sample_format.clj`'s `clamp` is nested `if`s |
| `fd7e00ba` | the pins' floors at most half the least each path reaches over seeds 1–200 (seed 76 cut 24 packets against a floor of 30) |

**Bytes a call** (Apple M1, Java 25.0.5; with escape analysis off they are exact, with it on a fresh JVM each):

| | before | after |
|---|---|---|
| the scorecard's `encode` (off) | 488,930 | 24,554 (−95 %) |
| the probe's sanitize · packet · wrap (off) | 45,946 · 434,850 · 8,162 | 5,882 · 10,538 · 8,162 |
| encode, on (G1) | 96,586 (4 JVMs), 96,610 | 24,522 (3) |
| encode, the app's flags (ZGC, `NewRatio=1`, `CompileThresholdScaling=0.1`) | 117,914 (2), 85,914 | 29,810–29,826 (3) |
| LSPS's `encode-points!`, 1,000 points (off; on, 42 before and after) | 120,042 | 42 |

The plan expected about 27 KB: the 24,554 left are the packet's two copies (16 KB, source 3), the dark point's `into` (5.7 KB) and `doseq`'s chunks (2 KB). At 60 fps a projector now makes 1.5–1.8 MB/s of encoder garbage with escape analysis on, from 5.8–7.1. Times unverified.

**Tests.** Every test this brief names passes unchanged, with `fragmentation-test`, `fake-dac-test`, `driver-test`, `hello-test`, `engine-wire-test`, `lsps-test`, `api-test`, `addons-test`, `streaming-engine-test` (C-1), `output-lifecycle-test`, `effects-test`, `safety-test`, `multi-engine-test` and the scorecard. Red first: 14 mutants (rounding for truncation and back, colour clamped to −1..1, NaN sent as the top, x and y swapped, the padding dropped; every frame all good, the check stopping at 32 points or before the last, the all-good frame copied; three wrong clamps). Each failed its pin, and 8 failed nothing else that was run with it. By hand on the final tree: `ENCODE_FUZZ_SEEDS`, `SANITIZE_FUZZ_SEEDS` and `SAMPLE_FORMAT_FUZZ_SEEDS=200` found no difference between old and new (the first sweep failed one floor, fixed in `fd7e00ba`), and `IDN_FUZZ_SEEDS=200` passed. Kondo clean on `src` and `test`; the reflection check passes.

**Deviations.**
1. The clamp is `u/clamp`'s two comparisons on primitives (a private `clamp`), not `Math/max` and `Math/min`. The output is the same either way, and this keeps the clamped double too: at a colour's 0 bound, `Math/max` turns -0.0 into 0.0.
2. The pins are new namespaces, so the tests named above, `frame-rules-test` (on the safety list) too, are as they were.
3. The bit depth stays an Object, compared by `=` with 16 as before, not a `^long`: a `^long` depth threw on nil and took 16.0 as 16, where the old encoded both as 8-bit. No config the app makes has such a depth (`output-config/make-config`'s `:pre` and `output.driver/idn-bit-depth` let only 8 or 16 through), but the pin's odd depths caught it in a first draft, so the pin now holds them. The conversions give a long, not a Short or an Integer (`point->output-values`, which only tests use, gives Longs).
4. Added: `output/sample_format.clj`'s `clamp` ended in `cond`'s `:else` and boxed every field it encodes; nested `if`s.

**Left.** Source 3, the packet's two copies, and the `into` (a later brief). Only a count with escape analysis off sees a boxed return like `clamp`'s (`*unchecked-math* :warn-on-boxed` doesn't), and the scorecard has no metric for LSPS's encoder.
