# The encoder's garbage

**Status:** Proposed (low priority, 2026-12-02)   **Last verified against:** `af7e3825` (the base of `agent-practices-review/followups`)
**Depends on:** none   **Supersedes:** none   **Related findings:** agent practices review 16 §5 (`plans/2026-12-01-agent-practices-review/16-perf-scorecards.md@40257272`) and follow-up #7; `plans/2026-12-01-agent-practices-review/as-built/d4.md@40257272`'s findings

Tier 1: no state, events, effects or wire bytes change. Checked against `af7e3825`, before the IDN conformance work (`plans/2026-12-02-idn-conformance/00-overview.md@40257272`) changed `idn/fragmentation.clj`, `idn/hello.clj`, `idn/stream.clj`'s parser and the IDN driver: re-check the lines cited here first. This brief changes none of those. The encode runs on each projector's streaming thread, at the engine's frame rate (sanitize at `backend/streaming_engine.clj:536`, encode and send in `idn/driver.clj:189`).

## Repro
`clj -M:mac-arm:test scorecard`: `encode` (`test/laser_show/perf/scorecard_test.clj:138`: `sanitize-frame`, `frame->packet` and `wrap-channel-message` on 1,000 points) counts **488,930 bytes per call** for an 8,024-byte packet (60.9×). Counted 2026-12-02 on an Apple M1 (16 GB), Homebrew OpenJDK 25.0.5, the counting JVM's `-XX:-DoEscapeAnalysis -XX:+UseSerialGC -Xmx1g`, load 2.1–2.3. A probe (`plans/2026-12-01-agent-practices-review/as-built/g5.md@40257272`, with its source: ThreadMXBean, 3,000 calls to warm up, 500 counted, a fresh JVM per number, same machine, load 2–10) splits it by step:

| JVM | encode | sanitize | packet | wrap |
|---|---|---|---|---|
| escape analysis off, the scorecard's flags | 488,922 | 45,946 | 434,850 | 8,162 |
| escape analysis on, defaults (G1), 5 JVMs | 96,586 in each | 45,946 | 42,514 | 8,162 |
| escape analysis on, `:laser-show`'s flags (ZGC, `NewRatio=1`, `CompileThresholdScaling=0.1`), 3 JVMs | 118,018 · 85,994 · 101,938 | | | |

With escape analysis on that is 5–7 MB/s per projector at 60 fps (`fc9d310` measured 99 KB per engine frame).

## Where it comes from (bytes per call, 1,001 samples)
1. **Boxing in the five conversions per sample.** `write-point!` (`idn/stream.clj:298-304`) calls `normalized->output-xy` and `normalized->output-color` (`idn/output_config.clj:99`, `:113`) with Object arguments. Each boxes its double for `u/clamp` (`common/util.clj:13`, an Object fn), multiplies an Object by a long constant (boxing the constant too) and returns a boxed Short or Integer: 88 bytes per xy call, 83 per colour call. Escape analysis off: 424 KB of the packet step's 435 KB. On: 34–50 KB in `write-point!`'s loop (two JVMs), but 0 for the conversions called alone, so what C2 removes depends on what it inlines. **Smallest change:** primitive signatures (`^double` value, `^long` depth, `^long` return), clamping with `Math/max` and `Math/min` in place of `u/clamp`, and `write-point!` passing `(double (point t/X))`.
2. **`every?` in `sanitize-frame`** (`idn/frame_rules.clj:24`) walks the frame with `first` and `next`: one ChunkedSeq per point, 40,114 bytes, with escape analysis on or off. In the app it is the largest source. **Smallest change:** check the points with `reduce` and `reduced`, which walks the vector's arrays without a seq.
3. **Two copies of the packet:** `frame->packet` copies its buffer into a new array (`idn/stream.clj:427`), and `wrap-channel-message` copies that again behind the Hello header (`idn/hello.clj:332`): 16 KB against the 8 KB floor. Out of scope (below).

The rest: `into` putting the dark point in front (`idn/frame_rules.clj:27`, 5.7 KB) and `doseq`'s chunks (`idn/stream.clj:424`, 2 KB).

## The change, the rule to keep, the tests
- Change 1 in `idn/output_config.clj:99-122` and `idn/stream.clj:298-325`; change 2 in `idn/frame_rules.clj:24`. Nothing else.
- **The wire bytes don't change:** the same clamping, the same truncation (`(short …)` and `(int …)` truncate as a `long` cast does), NaN still encodes as 0. `laser-show.idn.reference-test`, `laser-show.idn.wire-property-test` and `laser-show.backend.idn-stream-test` stay green with no change to them, as do `laser-show.idn.output-config-test`, `laser-show.idn.frame-rules-test/sanitize-examples-test`, `…/sanitize-invariants-test` and `laser-show.output.sample-format-test`.
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: `encode`'s baseline in `test/laser_show/perf/scorecard.edn` goes down in the same commit (the test fails below × 0.85 until it does). About 27 KB is expected, *unverified* until counted. The commit quotes the probe's escape-analysis-on row before and after.
- Lint at `--fail-level warning`, and `clj -M:mac-arm:reflection` adds no reflection in `idn/`.
- `idn/frame_rules.clj` is on AGENTS.md's safety ask-first list. Change 2 is a refactor that leaves its assertions alone, which the list leaves free; its commit carries `Safety-reviewed:` all the same, or CI warns.

## Out of scope
- The copies (source 3): removing one changes what `frame->packet` returns, which `fragmentation.clj` and the driver use. A later brief.
- Fragmented frames and `frame->packet-with-config` (they share the conversions, so change 1 helps them for nothing); the `chain-*` and `tick` metrics; times (no µs claim here).

## As built
