# Buffered pacing: contract

**Status:** Proposed (2026-12-24)   **Last verified against:** `d2946e5c`
**Depends on:** none   **Supersedes:** none   **Related findings:** see [00-plan.md](00-plan.md)

The frozen part of [00-plan.md](00-plan.md), with every ★ taken. It applies to a driver with `:buffer-state` whose queue is **known**. An unknown queue stays as today: one frame an interval, no budget.

## 1. Words and numbers

| Word | Meaning | At 25,000 pts/s, Lead 30 ms, 60 fps |
|---|---|---|
| target | ⌈rate × Lead⌉, as today | 750 |
| dark fill | the larger of the target and ⌈rate × (one interval + 5 ms)⌉: enough to last to the next tick | max(750, 542) = 750; at Lead 5 ms, max(125, 542) = 542 |
| level | the queue is asked about a frame only below this: the dark fill when the last thing sent was `[]`, else the target | 750 |
| room | capacity − queued, as today | |
| tick | the show clock's; with no clock running, one interval after the last send | 16.7 ms |
| not moving | nothing sent for `MAX_GAP_MS` = 200 ms, and the queue never below the least it has shown since the last send | |

"The least it has shown", and not "lower than last time": a stuck bridge's replies put the number back up each time, and the drain between replies would look like progress.

## 2. The rule

**`next-move`**, first match, after `:buffer-state` answered:

| # | When | Move |
|---|---|---|
| 1 | the latch's generation is new and the last thing sent was lit | ask for a frame now, `:why :latch` |
| 2 | queued ≥ level, and the queue isn't moving | `[]` |
| 3 | queued ≥ level | wait until 1 ms of points under the level, at least 1 ms, at most one interval |
| 4 | the last thing sent was `[]`, and no newer tick | wait for the tick |
| 5 | otherwise | ask for a frame, budget as `pull-step` gives it, at least one `:points-multiple` |

**`answer`**, given the frame's length:

| Frame | Why it was asked | Result |
|---|---|---|
| empty | any | send `[]`, with a budget of dark fill − queued (0 or more, at most the room) |
| lit | `:latch` | send nothing; go on as before the ask |
| lit, fits | `:level` | send it whole |
| lit, longer than the room | `:level` | send nothing; wait for the overflow to drain, 1 ms to one interval. If the queue isn't moving, `[]` |

- **A wait never passes one interval,** so a driver hears from the app that often. FB3's idle thread counts on it.
- **Each ask counts as an attempt** (C-5).
- **After a throw** the memory stays as it was, and the loop waits one interval, as today.

## 3. Worked asks

25,000 pts/s, Lead 30 ms, one interval 16.67 ms, capacity 4,096 unless it says otherwise. Memory is `{:dark? :tick :latch-gen :least :since-ns}`; times are ms from now.

```clojure
;; ask                                                    ;; move
{:queued 1900 :dark? false :since -60}                    {:move :wait :until 16.67}            ; today: a whole frame goes out here
{:queued 749  :dark? false}                               {:move :ask :why :level :budget 1 :present-at 29.96}
{:queued 1900 :dark? false :latch-gen 8 :latch-seen 7}    {:move :ask :why :latch :budget nil}
{:queued 3000 :dark? false :least 3000 :since -200}       {:move :dark}                          ; not moving
{:queued 0    :dark? true  :tick 41 :newest-tick 41}      {:move :await-tick}                    ; today: [] again in 1 ms
{:queued 0    :dark? true  :tick 41 :newest-tick 42}      {:move :ask :why :level :budget 750 :present-at 0}
{:queued 125  :dark? true  :tick 41 :newest-tick 42 :lead 5} {:move :ask :why :level :budget 1 :present-at 5}
```

| Move | Queued | Frame | Answer |
|---|---|---|---|
| `:level` | 749 | 1,853 | `{:send :frame}`; the queue is then 2,602 |
| `:level`, capacity 3,713 | 700 | 3,500 | `{:send nil :wait 16.67}` (487 over, 19.5 ms, capped) |
| `:level` | 0 | 0 | `{:send :dark :budget 750}` |
| `:level`, dark | 333 | 0 | `{:send :dark :budget 417}` |
| `:latch` | 1,900 | 0 | `{:send :dark :budget 0}` |
| `:latch` | 1,900 | 1,853 | `{:send nil}` |

## 4. What each driver owes

**All** (`docs/OUTPUT_DRIVERS.md`):
- `[]` with a budget: a driver whose device must not run dry queues about that many blank points. Others may ignore it.
- Points a driver counts as queued but sends only with the next frame stay under half the target, and leave room for a frame as long as the last.
- A device that must hear from the app more often than its queue lasts gets that from its driver (§ 1.10), and only while the app is calling.

**FB3 and FB4: the held tail.** `hold` is the least of what it is today, `(budget + queued) / 2` and `(capacity − n) / 2`, rounded down, never negative.

| budget | queued | frame n | capacity | today | hold |
|---|---|---|---|---|---|
| 750 | 0 | 500 (FB4) | 3,687 | 166 | 166 |
| 750 | 0 | 3,000 (FB4) | 3,687 | 750 (stuck at the target) | 343 |
| 750 | 0 | 3,500 (FB3) | 3,713 | 750 | 106 |
| 25 | 725 | 500 (FB4) | 3,687 | 25 | 25 |

**FB3:** the frame limit is the capacity less ⌈rate × 5 ms⌉: 3,713 − 125 = 3,588 at 25,000. `[]` writes `max(1, ⌈budget / 383⌉)` blank transfers.

| Dark for 1 s | Host change with today's FB3 | With both |
|---|---|---|
| 25,000 pts/s | 60 sends, 6 blanks from the idle thread, so the card warns "The host stopped sending" | 60 sends, 0 |
| 60,000 pts/s | 60 and 97 | 60 and 0 |

**ILW: the feed.** One dark point at the last position when all three hold: 50 ms since the last points, under 50 ms since the app last called, and points still queued by the estimate.

| since points | since the app called | queued | feed? |
|---|---|---|---|
| 49 | 5 | 2,000 | no |
| 50 | 5 | 2,000 | yes |
| 50 | 50 | 2,000 | no: the app hangs, and the board goes dark 100 ms after the last feed |
| 60 | 5 | 0 | no |

**LSPS: a lost frame.** A frame sent 20 ms or more before the latest reply came, which that reply doesn't name or pass, no longer counts. `:sent` is `[frame points at-ms]`:

```clojure
;; a reply at 130 ms names frame 7, 0 queued; asked at 130
{:sent [[7 1853 0] [8 1853 74]]}    ;=> 0 queued: frame 8 went 56 ms before the reply, so it is lost
{:sent [[7 1853 0] [8 1853 120]]}   ;=> 1,853: it may still be on its way
```

A bridge that replies only when a packet comes hides the loss until the queue has run down. So § 3.7 asks it to reply at least every 20 ms while it has points. The bytes don't change.

| 1 frame in 10 lost, 25,000, 5 s | Today | Host rule, `sent-after` as is | Both |
|---|---|---|---|
| 500 points | 0 ms dark | 0 | 0 |
| 1,200 | 232 | 1,885 | 50 |
| 1,853 | 386 | 2,922 | 32 |

## 5. Invariants

For every frame, rate (1,000 to 100,000), Lead (5 to 250 ms) and device model:

- **BP-1.** A lit frame is sent only while queued < level and it fits. So the queue is never over the level plus one frame.
- **BP-2.** While the provider is lit and the queue moves, no `[]` is sent.
- **BP-3.** While the provider is dark, at most one `[]` a tick.
- **BP-4.** A lit answer to a tick's ask out of the dark is sent on that ask when it fits.
- **BP-5.** After a latch press, the provider is asked at the loop's next pass, at most one interval later.
- **BP-6.** A lit answer to a latch ask is never sent on it.
- **BP-7.** A queue that isn't moving gets `[]` every 200 ms, and nothing lit until it is under the level.
- **BP-8.** No wait passes one interval (the wait for a tick: the push loop's deadline, 50 ms at 60 fps, if the clock stalls), and `@running?` ends each.
- **BP-9.** What is sent is what the provider gave after the sanitizer and the cut, or `[]`. Never part of it.
- **BP-10.** While lit, and with no packet lost, a picture of under 50 ms goes out as today: the same frames at the same queue levels.

## 6. The text in `docs/OUTPUT_DRIVERS.md`

- **§ 1.4, How often a frame comes:** the keepalive is a push driver's. "A buffered driver with a known queue is called when its queue needs it (§ 1.6a), and asked for its queue at least once a frame interval."
- **§ 1.6a, When it asks again:** adds "After `[]`, at the show clock's next tick."
- **§ 1.6a, Keepalive** is replaced: "**A queue that holds points needs nothing.** However long since the last send, nothing goes out while the queue is at its level. A queue that hasn't moved for `MAX_GAP_MS` = 200 ms gets `[]`. A device that must hear from you more often gets it from your driver (§ 1.10)."
- **§ 1.6a, Dark** (new): one `[]` a tick, its `:point-budget` is what lasts past the next one, and BLACKOUT, E-STOP and Stop are sent at once whatever is queued. "If your device can drop its queue, do it on `[]`. If it can't, light goes out after the Lead and up to one frame."
- **§ 1.6a, Room:** the wait is at most one interval. `[]` no longer stands in for a frame that doesn't fit.
- **§ 1.6a, new bullet:** § 4's rule for points held back.
- **C-5:** for a buffered driver, an answered `:buffer-state` counts as an attempt.
- **C-14:** "A driver with `:buffer-state` gets a lit frame only when its queue is below its level and the frame fits, and `[]` at most once a tick, on a press that blacks out, or when its queue hasn't moved for 200 ms. While the queue is unknown it gets one frame a frame interval."
- **§ 1.10:** the "about every 200 ms at the least" there is a push driver's.
- **§ 3.2 and § 3.4:** with replies on, a stream may be quiet for as long as its queue lasts. "With no packet for more than 1 s **and nothing left to play**, or on `CLOSE`, go dark."
- **§ 3.7:** reply at least every 20 ms while points are queued.
