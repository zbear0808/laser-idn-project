# Halve review: verification A (docstrings; 01's package sizes)

**Status:** Review (2026-12-12)   **Checked at:** f4f66c5e (code as 5ef3d8be)   **Read-only.**

Measure: non-blank lines. Probes (scratch, `/tmp/verify-a/`): `ds.py` tokenizes every tracked `src/**/*.clj` (strings, chars, regexes, `^meta`) and takes the string after the name in `ns/def/defn/defn-/defmacro/defmulti/defonce/defprotocol/defstate` (for `def`/`defonce`, only when a value follows). `feat.py` is 01's Appendix A rules, reapplied. `spill.py` gives the upper bound on top-level forms naming a feature in files outside it.

## Claim 1: docstrings

| Claim | Verdict | My number |
|---|---|---|
| 03: 13,933 docstring lines in src | **overstated** | **12,921** removable non-blank lines (12,949 non-blank in the strings, 2,585 docstrings). 13,892 if you count the blank lines inside strings: 03 counted physical lines. 04's 12,857 is right. |
| 03: 3/5 cap saves 7,258 | **overstated** | **6,312** |
| 03: one-line cap saves 11,344 | **overstated** | **10,364** |
| 04: ~7,700 (ns≤4, var≤2) / ~10,000 (2/1) src-wide | confirmed | 7,768 / 10,058 |
| 02 F2: ~1,940 (ns≤2, fn≤3, plus css) | confirmed | 1,966 |
| 03: 1,926 / 2,990 in its slice | **overstated** (blank lines again) | 1,698 / 2,750 (3,401 lines, not 3,648) |
| 04 K2-1: 2,335 / 3,119 | confirmed | 2,310 / 3,091 |
| 05 K2-1: ~1,225 (ns≤6, fn≤3) | **overstated** ~10 % | 1,103 (2,296 lines, not 2,422) |

- **Do they add up?** Not as written. The four slice numbers (sum 7,426) each use a different cap: 02 2/3, 03 5/3, 04 4/2, 05 6/3. Under one cap (5/3) the slices give 1,630 + 1,698 + 1,803 + 1,149, plus 32 for `dev/reload.clj` (no slice owns it), which is 6,312. The slices don't overlap each other.
- **Double count with K4:** files that the cuts delete carry their own docstring savings.
  - Q01-1 b's files: 1,065 at the 5/3 cap, 1,820 at one line.
  - "Live first"'s files counted directly: 1,413 / 2,501.
  - Vibes: 320 / 564. Zone patterns plus the step grid: 217 / 423.
  - 04 § 4 nets this out (1,619). 03's "Q03-1 b plus K4" doesn't.
- **Tests:**
  - Nothing fails today. No test checks a docstring's length, so the cap is a NEW assertion in `comments_test.clj`. `docs_test.clj:84` strips the `:line` suffixes, so moved lines break no test. Still, every `file:line` in open plans (including this review's) goes stale.
  - `test/laser_show/common/util_test.clj:92` asserts that `u/->map` has a `:doc`. A cap is fine; deleting that docstring is not.
  - `defstate` takes its docstring as a positional argument (`state/core.clj:227`, kondo hook `.clj-kondo/hooks/laser_show/state/core.clj:5`), so it can be shortened but not removed.
- **Rules:**
  - A one-line cap fights AGENTS.md § Defaults: an `or` chain must be "named in the docstring of the public fn". It also fights `deslop` rule 2 (keep units, ranges, the thread, per-tick cost, invariants).
  - The safety stage's docstrings need the owner's yes. At the 5/3 cap that is 128 lines, across `safety.clj`, `frame_rules.clj`, `safety_guard.clj`, `multi_engine.clj` and `test_pattern.clj`.
  - The `:doc` fields in `state/domains.clj` (116) are data: nothing reads them, and nobody counted them.

## Claim 2: 01's packages

01's table §2.1 reproduces **exactly** (71,319 / 103,070).

| Package | Verdict | Evidence and risk |
|---|---|---|
| "Live first" 29.6k / 38.3k | **arithmetic confirmed** (17.7k + 11.86k; 25k + 13.28k) | It is a sum of ±20 % estimates, and the items below lower it. |
| Q01-1 b Shows stack 17.7k / 25k | **confirmed src; test overstated by ~0.3k** | Counted directly: 16,690 / 22,450. Problems on the test side: <ul><li>01's rules put `test/laser_show/output/recording_driver.clj` and its keep test (140) in this stack. That driver belongs to the output tests (8 namespaces use it).</li><li>`routing/rig_shows_test.clj` (171) matched `shows_`, but it is the rig golden test.</li><li>`replay-show.edn` is also a fixture of `open_sweep_test`, `frame_service_test` and `perform_test`.</li></ul>On the src side, `timeline.playback` (`start-cue`) is what a grid press uses (it is required by `events/handlers/grid.clj`, `vibes/engine.clj`, `show_time.clj` and `frame_service.clj`), so part of it stays. |
| Q01-2 recording 4.4k / 10.1k | **src confirmed; test overstated** | Counted directly: 2,931 / 8,410. The spill-over 01 itemizes comes to 1,234 of the 1,400. On the test side, take off the recording driver (140), and note that `replay-golden.edn` (2,236) is the same file as 07 K2-1's −2,170. **That is a double count if both are taken.** 04's set by file is narrower: 3,070 / 5,570. |
| Vibe mode (04 Q04-4) ~3,650 / 5,285 | **confirmed by file** (3,325 + `css/vibes` 322 = 3,647; tests 5,266) | The by-file count is not the net saving, for three reasons: <ul><li>`animation/pulses.clj` (271 / 278) is shared. It also carries cue starts and the zone step, and `modulation`, `keyframes`, `modulator_evaluators`, `zone_patterns`, `zone_remap`, `show_time`, `frame_service` and `offline_render` require it.</li><li>The set leaves out the Perform tab (220), `slider_meters` (67) and about 500 lines of subs (03).</li><li>Recording records the pads, so this cut forces Q01-2.</li></ul>Net is about 3.4–4.5k. 01's vibe row (4,018 / 6,818) also holds the show lock (150 / 901), which 01 says to keep. |
| Q01-10 zone patterns plus step grid ~3.7k / 5.0k | **by file confirmed; spill-over unverified** | Counted directly: 2,924 / 3,473 (04's narrower rules: 2,837 / 3,450). Of the ~780 / ~1,530 spill-over, about 140 is itemized, plus about 140 of subs and labels in 03. The upper bound is 2,351 / 3,686 over 37 / 59 files, so it could land anywhere in that range. `vibes/library.clj` and `vibes/reactions.clj` need rewriting. |

**Other double counts:**
- 02, 03 and 04 each give their own share of the same cuts (vibes: 02 has 1,350, 03 has 740, 04 has 3,650 by file). All of these are subsets of 01. Sum 01 or the slices, never both.
- Q01-1 b contains Q01-2…Q01-5, and Q01-1 c contains Q01-2 (9.3k / 18.5k ≈ vibes 4.9k + recording 4.4k).
- The test docstring caps (06's 611, 07's 713) include files that the K4 cuts delete.
