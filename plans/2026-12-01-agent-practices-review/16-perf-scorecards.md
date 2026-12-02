# 16. Performance scorecards

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** Keep the probes; add one CI test that counts bytes allocated per call on the hot path against a stored baseline. Skip Criterium, JFR gates and wall-clock thresholds.

Nothing was run: only grep, git and reads. Numbers come from commits and plans.

## 1. The idea, for this repo

Agents say code is fast or allocation-free without measuring it. A number CI checks on every push stops that. The hot path is the show clock's 60 Hz render (effect chains) and each projector's sanitize, encode and send.

## 2. What already exists (file:line)

- Rule 9, "performance claims need evidence" (`.agents/rules/planning-guide.md:28`), covers plans only. `.github/copilot-instructions.md:143` just links to `docs/PROFILING.md`.
- Five allocation tests run in CI's Linux unit job. They count bytes with `getCurrentThreadAllocatedBytes` ("a count, not a timing") against a ceiling set by hand: `test/laser_show/idn/hello_test.clj:99-114`, `profiling/frame_profiler_test.clj:7-16`, `vibes/rotation_test.clj:100-118`, `vibes/watchdog_test.clj:129-143`, `output/sample_format_test.clj:217-240`.
- Plans have before/after probes: `plans/2026-11-16-output-runtime/00-overview.md` §1 (p10–p13), and `plans/2026-11-19-zones/probes/` (v11, v17, v23 print µs and KB of garbage).
- 11 wall-clock tests are tagged `^:timing` or `^:performance` (e.g. `backend/engine_wire_test.clj:292-299`). `:test` leaves them out (`deps.edn:124-147`); they run by hand through `:test-timing` (`deps.edn:178-191`), never in CI.
- UI cost is counted: subscription body calls per change (`780f41a`), re-renders during playback (`afd2306`).
- The profilers and `:jfr` (`deps.edn:82-83`) are interactive. `docs/PROFILING.md:24,35` lists two commands that don't work (review 04 finding 24).

## 3. Evidence of need

- **Claims were wrong.** A plan ticked "allocation-free" as verified; "Nothing was measured" (`plans/2026-11-07-improvement-review/07-old-plans-audit.md:70`). One effect on 1,000 points makes about 180 KB of garbage (`f3ef771`). `frame_profiler.clj:13` calls the profiler's overhead negligible, but the show clock audit measured `record-idn-streaming!` at 10 KB and 12.5 µs per frame (show clock plan §9, at `936f49c`). `dd106de` made that a ring buffer; `record-frame-timing!` still copies 1,000 samples every tick (`:53`, by reading).
- **Waste went unnoticed.** The reflective `alength` came in with the first IDN code (`2ef31a2`, 2025-12-21) and cost 90 KB per packet until `fc9d310` (2026-11-17). An audit found it by comparing garbage with packet size. A ratchet would only have recorded it: review row 17's "would have caught" means "would have shown".
- **Today's numbers have no guard:** 99 KB per engine frame (`fc9d310`), about 930 KB per four-effect chain call, and an estimated 3.8 MB per tick for four cues (`f3ef771`).
- **Times are noisy here; counts aren't.** In `f3ef771`'s table the four-effect chain's p99 ranged 184–547 µs across runs (188–767 µs at rest), and its garbage 861–940 KB (945 KB at rest). The macOS runner is about 5× slower than Linux (`build-and-test.yml:71-76`).

## 4. Cost and risks here

- **The thresholds as written don't fit.** One four-effect chain at 60 Hz is about 56 MB/s. A 1 MB/s gate would fail at once and pass only after LE1, a large rewrite to do "only after a benchmark shows it matters" (`03-animation-effects.md:133`). The app runs ZGC (`deps.edn:38`), and no plan reports GC pauses hurting output. A 1.5 ms jitter check over 10,000 frames is 3 minutes of wall clock on a noisy runner; such tests already left CI (review 06 F9, Q5). JavaFX has no public dropped-frame counter, and CI renders headless in software (`deps.edn:226-230`). Criterium measures time, not counts.
- **Counts need care.** The JIT removes some allocations once code compiles, so warm up first. Counts depend on the JVM: for the reflective call the unit test saw 57 KB and the running app (ZGC) about 90 KB. Compare scorecard numbers only with each other. Equal counts on macOS and Linux: *unverified*.

## 5. Recommendation

Add one untagged namespace, `test/laser_show/perf/scorecard_test.clj`, which CI's existing Linux unit step then runs in seconds (`build-and-test.yml:227-228`). Each metric is the bytes this thread allocated per call, after 3,000 warm-up calls, averaged over 500, with fixed inputs and time.

| Metric | Call | Today |
|---|---|---|
| `chain-1fx` | `apply-effect-chain`, 1,000 points, Intensity | ~180 KB |
| `chain-4fx` | v17's Intensity, Scale, Rotation, Hue Shift | ~930 KB |
| `encode` | `sanitize-frame`, `frame->packet`, `wrap-channel-message`, 1,000 points | to measure |
| `tick` | one show clock tick on the fake clock, four cues, a four-effect FX set (`init!`, `ticks!`: `show_clock_test.clj:65-90`) | ~3.8 MB, estimated |

- **Baseline:** `scorecard.edn` next to the test, with the JDK feature version (skip if it differs). Fail above baseline × 1.15, and below × 0.85 with "lower the baseline to N", so a gain lands in the same diff as its claim. Garbage varied by up to 9% between runs in `f3ef771`, so 15% leaves room; check it on early CI runs.
- **Floors:** print each metric next to the bytes its output needs (`encode` next to the packet), as `hello_test.clj:113` does. That shows old waste, which a ratchet can't.
- **Agents:** one line in `.github/copilot-instructions.md`: a claim of faster code, less garbage or no allocation quotes the scorecard before and after (`clj -M:<platform>:test scorecard`), or a probe naming machine and load, or says *unverified*. Raising a baseline needs a reason in the commit. Times stay in probes, compared inside one JVM.
- **Keep** the five budget tests, the probes, timing tests out of CI, and the counted UI checks. Fix `PROFILING.md`.
- **Don't build** Criterium, JFR or flame graphs in CI, jitter or frame-drop gates, hourly runners or Slack.

This closes review row 17 in a smaller form and gives LE1 and LE3 their baseline (`03-animation-effects.md:152,157`).

## 6. Overlaps

- 04: a reflection-warning gate would have flagged the `alength` directly.
