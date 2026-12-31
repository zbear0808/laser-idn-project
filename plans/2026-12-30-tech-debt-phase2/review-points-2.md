# Review: point counts, the fix round

**Read:** `ab06b0d3f` and the "Fix round" note of `9331ce287`, in `tech-debt-phase2/integration` at `22b33edd4`, where `animation/`, `backend/` and `idn/` are as in `ab06b0d3f`. The branch moved to `32c2649fd` while I worked: `animation/` and `idn/` are still the same, and `backend/multi_engine.clj` differs only in how `create-engine-for-projector` looks its driver up, which no probe here reaches.
**Ran:** five headless probes, each ending in `System/exit` under a timeout, all exit 0. Mine are in `/tmp/points-fail-review/` (`probe2.clj`, `fuzz.clj`, `forms.clj`); the other two are the earlier reviews' own, rerun unedited. I ran no test namespace, TLC, sweep or timing.

**No findings.** Both of mine from `review-points-fail.md` are fixed.

## 1. The probe again

**By hand** (*Ran*), each chain as a show for 60 ticks, a calibration and the test pattern, reports on and off. Input 13 points; `f7` can't be made for 7, `f13` for 13.

| Chain | Result |
|---|---|
| 13 → 7 → 20, `f7`; 13 → 7 → 13, `f7` | clean, lit, no log line (before the fix: dark, and 60 WARN + 60 INFO) |
| 7 → 20 → 13, `f7`; 7 → 20 → 7 → 20, `f7` | clean, lit, no log line |
| 7 → 20 → 7, `f7` | dark, "failed at f7"; the show draws the rest; 1 log line |
| 7 → 20, then an op that throws, `f7`; 7, the op that throws, 20, `f7` | only the op is named; `f7` works at 20 |
| 7 → 20, `f13` (fails at the first count only) | skipped, 1 log line; the calibration is dark and named. § 5's third row, as ruled |
| 7, nil, 20, `f7` | clean, lit |
| 7 → 20, a vector instead of a frame, `f7` | dark; the effect after the bad one is named, as before |
| 7 → 20, then an op that unregisters the next effect and gives 7 | dark, "uses an effect this version doesn't have"; no hang |
| Heals, then fails again | the errors clear, then come back |

**At random** (*Ran*): 6,000 chains of 2 to 9 stub effects, with a group in each, against a model that applies the effects one at a time. The stubs fail when made or when run, at chosen counts, or have nothing to do at some counts. Each kernel writes the count it was made for into the colour, so a stale stage shows.

| Check | This version | The version before the fix |
|---|---|---|
| Drawing, `:clean?`, `:failed`, reported keys, over 4 ticks | 0 wrong | `:clean?` wrong in 980 of 24,000 ticks |
| An error that flips, or more log lines than failures | 0 chains | 303 chains |
| Calibration or pattern dark when nothing failed for a count it met | 0 of 17,366 frames | 1,310 |
| Calibration or pattern lit when something failed | 0 of 6,634 frames | 0 |
| Card message not naming exactly what failed | 0 | right there, but 688 frames with nothing wrong had an error too |
| Reports off gives another result | 0 chains | 245 chains |
| An op given a frame of another count than it was made for | 0 | 0 |

"Failed" includes § 5's third row: an effect that can't be made for the first count.

**Why it holds** (*Read*): after a change, `remade-to-next-op` stops at the next op, so nothing beyond it is made for a count it may not meet. The pairs beyond it (`later`) keep the stages made for the first count, and those run only when `recounted?` says the frame is back at that count. The one-by-one run compares with the first count in the same way, so both make an effect for the same counts, and an error reported by the first isn't cleared by the second.

**Not from this change:** one effect instance drawing two zones' frames in a tick, failing on one and working on the other, still reports and clears each tick (60 WARN, 59 INFO in 60 ticks; the same before the fix). Both frames share the key `[:effect id]`. This needs only one effect, first in its chain, so it isn't about recounting. It affects a show's log, not a calibration's card.

## 2. `effect-name`, and the safety list

- **`effect-name`** (*Read*): the body is the same, and `chain-failed` calls it on the same items. "Its calibration failed at …" is unchanged, and no key changed. The one message that differs is the intended one: "… couldn't be made for n points" now has the user's name for the effect.
- **The safety list** (*Ran*, comparing every top-level form before and after `ab06b0d3f`):
  - `effects.clj`: `effect-name`, `pairs-after`, `remade-or-throw`, `remade-to-next-op`, `run-stages`. `make-effect-stage` and `chain-run` are untouched; what moves is when `:clean?` is false.
  - `multi_engine.clj`: `effect-name` leaves, and `chain-failed` calls the moved one. **`chain-failed` is on the list**, so its text did change, but not what it does.
  - `safety.clj`, `frame_rules.clj`, `test_pattern.clj`, `streaming_engine.clj`, `output_runtime.clj`: nothing.
- **`:clean?`** is looser than in the first build: a chain that was dark for a count it never meets is now lit. No effect fails for a count it meets there, and the commit's `Safety-reviewed:` trailer says this.

## 3. What the other two reviews rest on

**`review-points-correct.md`**

| Conclusion | Rests on changed lines? | Now |
|---|---|---|
| Chains equal their effects one by one; the fallback equals the normal run; the final clamp | yes | *Ran* its probe: 0, 0 and 0 differ in 6,000 chains, 2,175 with two or more changes |
| "Several changes: each remake starts from the current pairs and the updated context" | yes, **no longer true as written** | A remake starts from `later` when there is one, and the count is always compared with the first. The result holds (above) |
| Dropped pairs; nothing left to run; no hang | yes | Hold. `later` is never empty, and a segment with a `later` always ends in an op, so the loop moves on |
| A failed remake always throws, so `:clean?` can't be true | yes | Holds: `remade-or-throw` still throws; 0 wrong in § 1 |
| Stages stay on their own thread | yes | *Read*: `pairs` and `later` are locals of one run. *Ran*: its 8-thread check, 0 differ; and in mine, stages that check their thread, 8 threads, 0 on another |
| Setup cache, registry, shared tables; factories at 0 and 1 points | no | Rerun anyway: none fails |
| Its nit (a failure counted twice a tick) | yes | Still so for one that meets the count; now in the as-built note |

**`review-points-light.md`**

| Conclusion | Rests on changed lines? | Now |
|---|---|---|
| The zone, the ceiling and the sanitizer come after the calibration, on every path | no; `multi_engine` changed only in `chain-failed` | *Ran* its probe: no light outside a zone, no pattern channel above 0.5, none that isn't finite, none lit on a failure |
| "Each remake passes through `chain-stages` with the same `clamp-final?`" | yes, **no longer true as written** | The clamp is left out while a `later` waits, and is put back with the last part. It runs once, at the end: 0 chains out of range, and equal to the fallback |
| Point Index stays inside its range; a failed remake is dark | yes | Hold |
| Equal to each effect alone, then the bounds | yes | 771 of 777 equal; it was 769. The other 6 are dark: its "odd count" stub failing at the first count of 201 |
| With no zone, its unclamped stub lights points past ±1 | no | 138 frames, was 136, all with that stub |
| Its nit: the `Sync:` line is behind the merged tree | the line moved | `ab06b0d3f` covers the changes it listed. Later merges touch `multi_engine.clj` (the driver lookup) and `show_clock.clj` (`edited-cells`) again; *read*, neither changes a step of the model. The integrator still moves the line once, after the last merge |

VERDICT: land
