# Review C: merged helper-reuse lanes: events, state, input, triggers, djlink, rekordbox, subs, app

Worktree helper-reuse-integration, branch `helper-reuse/integration`, diff `83cb49c2..HEAD` (HEAD cc871d7e) on the paths above and their tests, plus phase 0 (a10883f1) and the subvec fix 43e34153 for the helpers used.

**Verdict: ship.** No blocker and no should-fix. Three nits, none of them a regression.

## What was checked

- Every hunk in the 38 src files and 5 test files under these paths (*Read*).
- `clj -M:kondo --lint` on the src paths: 0 errors, 0 warnings (*Ran*).
- Focused tests on the merged tree: ui-handlers, rekordbox xml and apply, osc, rekordbox-import-subs, subs and two others. 176 tests, 2415 assertions, 0 failures (*Ran*).
- Clamp semantics on JDK 25 and Clojure 1.12.4: `(max 0.0 (min 1.0 -0.0))` gives 0.0, `Math/clamp -0.0 0.0 1.0` gives 0.0, both return NaN for NaN, and the `(max 0.5 (min 1.0 ##Inf))` split width gives 1.0 either way. So the five `max/min` to `Math/clamp` swaps (params read-color, djlink latency, input_mapper OSC, keyframe clamp-position, learn, rig split-width) are bit-identical. `u/clamp` to `t/clamp-unit` in input/events.clj keeps NaN and -0.0 (*Ran*).
- Safety stage: `events/safety_guard.clj` and `show_lock.clj` have no diff. No test deleted or loosened: the test diffs only add tests.

## Equivalence notes (no finding)

- **nil vs {}, `into {}` to u/filter-vals, remove-vals, filter-keys, remove-keys.**
  - Where a nil map was written back, the lane kept `{}` with `(fnil u/remove-vals {})` or `(or was {})`: input clear-control, zone_maps, zone_patterns, projector `:virtual-projectors`, vibes unbind.
  - Everywhere else nil gives the same result: the value is compared by count (recording, vibes macro-map, prune-projector-ui `identify`), or `assoc-in` follows (learn's trigger-map and macro-map).
  - Transients: every filtered map is a hash map (domains.clj defaults `{}`; persistent.clj:290 resets runtime to `{}`). None is a sorted map or a record, so `transient` can't throw.
- **update-vals** (keyframe, clipboard, subs zone counts, fold inputs). The old code was `into {}`, so a sorted map became a hash map and nil became `{}` before as well. `rig/ref-entries` is a map, not a seq of pairs. The only difference is that metadata is now kept, which nothing reads.
- **u/seek vs `some #(when p %)`.** The two differ only when the collection holds nil and the predicate is true for nil. None of these callers' collections holds nil. `match.clj` `(u/seek hits levels)` returns the level, as `first filter` did.
- **remove-at and insert-at** now return a plain vector (43e34153), as effect_params' and keyframe's `(vec (concat …))` did. rig's move checks `at` with `.indexOf` and the side, so it stays within 0..count.
- **ui preview grid** `mapv` over `(range n)` and `default-zone-ids`: the second is `(cons nil (cycle …))`, an infinite seq, so `mapv` stops at n as `nth … nil` did. A new pin test covers it.
- **Copies moved onto shared helpers.** These are textually the same as the private copies they replace:
  - `rig/projector-name` and `projector-label`;
  - `shows/title` and `show-name`;
  - `shows/show-at` and the local `show-at`, both nil-guarded;
  - `u/and-list` and zone_groups' `and-list` and subs' `and-words`, for the string inputs every caller passes, under a seq or ≥2 guard;
  - `rig/unique-projector-id` and rig_file `free-id`, which only runs when the base id is taken.
  - So the rig file and migration write exactly what they wrote before (tier 2: no change in what is read or written).
- **step-grid/fit-cursor** gives the same result as the handler's and the sub's fits for long r and s. A nil r or s used to throw in the sub and is now 0.
- **Type hints.** The only `^` lines removed are the two `Thread.` ctor hints, which moved into `worker/daemon-thread` (`^Runnable r`, `^String`). keyframe `.indexOf` gained `^java.util.List`, and `clamp-position` stays a `^double` fn ending in `Math/clamp(double…)`. None of this is frame-path code.
- **matches?** with `reduce-kv`: every pattern is a map (`router/register-handler!` stores `(or pattern {})`, and the `on-*` helpers build maps). nil gives true, as `every?` did.

## Bad-value fixes: would each test fail without its fix? (*Read*, reasoning from the old code)

- **xml parse-num** (`numbers-that-are-not-finite-read-as-missing-test`). Yes: `AverageBpm="Infinity"` gave `:bpm ##Inf`, and TotalTime gave Long/MAX_VALUE.
- **apply anchor-ms** (`anchor-skips-numbers-that-are-not-finite-test`). Yes: a NaN anchor was returned as is, and an Inf tc-start threw in `mod`.
- **subs**: show-alignment anchor, now-playing tc-start, and import BPM and length. Yes: NaN or Inf came through, and an Inf BPM was formatted as "Infinity". The NaN length rows passed before; the Inf rows fail.
- **osc parse-osc-value.** Yes for NaN, -Inf and unmapped +Inf. The mapped "/fader1" +Inf assertion passes without the fix, because `t/clamp-unit` already made it 1.0. That matches the lane's "5 failures".

## Findings

### N1. xml.clj:47 and :204: a finite number past the long range still throws (nit, *Ran*; not caused by this diff)
- **What:** `parse-num` now refuses NaN and Inf, but `parse-int` and `:file-size … positive long` still cast with `long`. For example `Size="1e300"` or `Battito="1e300"`: `(long 1e300)` throws `IllegalArgumentException: Value out of range for long` (*Ran*).
- **Why it matters:** `read-xml` only catches ExceptionInfo, XMLStreamException and FileNotFoundException. A hand-edited XML therefore escapes without the user-facing sentence the reader's docstring promises. This was so before the diff, and `Size="Infinity"` threw the same way. A3's fix narrows the problem but doesn't close it.
- **Fix:** in its own follow-up, read these through a range-checked long, or catch IllegalArgumentException in `read-xml` as a `:parse` error, with a test using `Size="1e300"`.

### N2. osc.clj:69-76 `parse-osc-value`: -Inf on a mapped control now reads as 1.0, where it used to clamp to 0.0 (nit, *Read*)
- **What:** this follows overview §4: a bad float reads as an argument of unknown type does, which is 1.0. Before the fix, `t/clamp-unit` in `events/control-change` turned -Inf into 0.0 and +Inf into 1.0. Now NaN, +Inf and -Inf on a mapped fader all send it to full.
- **Why it matters:** this isn't a safety issue, because frames are still sanitized, but the owner may not have pictured -Inf meaning "full". Review 03 A2 offered "drop the value or the message".
- **Fix:** none needed if the owner keeps §4. Otherwise drop the message when `cue-timing/finite` gives nil.
- The test's mapped +Inf assertion is green without the fix too (the other five assertions catch the change). That's fine, but it could say so.

### N3. osc `mapping-summary` and `format-address-mapping` have no caller (nit, *Read*, from lane C's notes)
- Owner's call whether to delete them (the as-built's one question). Nothing in this diff depends on them.
