# Output lifecycle fixes: as built, the engine lane

Branch `output-lifecycle-fixes/engine`, from origin/master 0724864a.

## Phase 0 (1b254d2d)

- **The replays' drift.** `replays/support.clj`'s `lit-frame` is a `frame/from-vectors` Frame; `fv1`'s and `fv10`'s holds arm on `(pos? (count frame))`, `fv2`'s on `(zero? (count frame))`; `fv7`'s `se/start!` redef is variadic, as `start-engine!` calls `(se/start! e open-after-ms)`. The same three edits as the plan's scratch copy, nothing else.
- **The sync.** Not moved: 99c0364f already set it to 411be0e9, and no covered file has changed since (`git log 411be0e9..HEAD -- src/laser_show/backend docs/OUTPUT_DRIVERS.md` lists none). TLC wasn't rerun: no model or covered code changed.
- **The pins.** NEW `laser-show.backend.streaming-engine-stop-test`, fixture `rd/keeps-the-contract`, helpers `stop-test-…`, waits through `laser-show.test-support.wait/until`:
  - `a-tail-send-that-throws-ends-the-tail-test`: the tail's first `[]` throws (through the recorder's `:result`, which needs no send index): `[[0 :open] [0 :lit n] [0 :dark] [0 :close]]`, no violation.
  - `a-reopen-throw-after-stop-gets-no-tail-test`: a lit send held until `:running?` is false, then `{:reopen? true}`: `[[0 :open] [0 :lit n] [0 :close]]`, `{0 {:closes 1}}`, no violation.
  - Green 4 runs out of 4 on today's code.
- **The replays, all, `clj -M:mac-arm:test:fv-replay`:** exit 0, each red as its row says. `fv1` closed 1 ms *before* the deadline this run (the plan's scratch run: 3 ms after), so the join didn't give up and C-13 fires; that window is within jitter, as the plan says for A2's test. `fv2`: one `[]`, no violation. `fv3`, `fv4`: C-3 `:send`. `fv5`: C-3 `:status`. `fv6`, `fv6-send`: C-8 `:status`. `fv7`: `running? [true]` after `drain!` returned; `fv7-late`: `[true]` 1.5 s later, 8 sends. `fv8`, `fv9`, `fv12`: C-13. `fv10`: no recorder violation, "C-13 as written: closed after a lit frame with no []". `fv11`: C-3 `:session-info`. `h1`: none.
- **Left alone.** `replays/fv1.clj:26`'s unused `cutoff` binding (a kondo warning on the replays dir, there before this phase).

## Phase A1 (facce236, 4f95ac73), the lane's last phase

The owner dropped A2, B, C and F on 2026-12-23, so A1 is where this lane stops.

- **The recorder (facce236).** `no-dark-tail?` lost its `send-threw?` exemption. No `:dark-threw?` replaced it: a `[]` that threw is the last frame anyway, and `last-lit?` is false after it, so the exemption needs no flag. Red first: `c-13-dark-tail-before-close-test`'s new row "a lit send threw last" gave `[]` and not `[[:c-13 :close]]`. Its `:c-13` docstring ran to four lines, which `comments-test` refuses; 4f95ac73 cuts it to three.
- **The engine (4f95ac73).**
  - `new-loop-state` has `:sent?` and `:dead`; `:last-threw` and `:reopen` are gone. `sent?` is set just before each `send-provided!`, in both loops.
  - `recover!`: a `{:reopen? true}` from `e` or `e2` goes to the new private `take-dead-session!`, running or not; the recovery `[]` goes only `(when @running? …)` after `await-gap!`.
  - `end-loop!` returns `:taken`/`:lost`, or sends the tail when `sent?`. The tail's first `[]` is at `last-sent + interval/2`, or now; `send-dark-tail!` takes that start (`first-at`) and computes nothing from `last-sent`.
  - `drop-session!` takes the `dead` value and closes only `:taken`.
- **The tests** (`streaming-engine-stop-test`, red on the old engine, 16 failures, then green): `a-send-that-throws-after-stop-gets-the-tail-test`, `a-first-send-that-throws-after-stop-gets-the-tail-test`, `a-ready-that-throws-after-stop-gets-the-tail-test` (`:ready?` throws once), `a-buffer-state-that-throws-after-stop-gets-the-tail-test`, `a-slow-on-error-past-the-close-sends-no-recovery-test` (`STOP_JOIN_MS` 300, `:on-error` 800 ms), `a-reopen-throw-takes-the-session-at-once-test`. The first-send test is the path TLC prints for `DarkAfterSendThrew` once `LoopEnds` reads `sent?`.
- **The model.**
  - `loopSent` is the code's `sent?`, set in `SendSeesRunning` and `SendSkipped`. The ghost `sent[s]` keeps its own meaning: any send, the recovery `[]` included, so it isn't renamed to the contract's "`LoopEnds` reads `sent`". `lastSent` goes (nothing reads it), and `lastThrew` becomes the ghost `threw`, which only `tailFate` reads.
  - The reopen take is its own action, `TakeSession`, after the throw's return. The CAS is a shared write that a close or a status read can come between.
  - Steady gains `take` and `recoverySend`. The Time paragraph in SKILL.md isn't edited: its general rule covers both, and it shares a line with the runtime lane's text.
- **TLC** (on a loaded machine, 11.2 M states, 396 s): every row as recorded in 4f95ac73's SKILL.md, which has the before and after of each moved cell.
  - Shown to fail, uncommitted and restored: `NoLoopCallAfterClose` breaks in 17 steps (586be7bf) without `recover!`'s second `@running?`, and `CloseAtMostOnce` breaks in 17 (9c8180b0) with `drop-session!` closing a `:lost` session.
  - The sync stays at 411be0e9 for the integrator to move.
- **The walk.** Both new faults are kept: `:slow-on-error {:id :ms (pick [300 1100 1500])}` (2 %, taken from `:block-close`), which wraps `:on-error`, and `:block-buffer-state`'s `:then (pick [nil :plain :reopen])`. They reach FV3 and FV12, both fixed in A1, and the default seeds 1–10 are green. Seeds 1, 5 and 8 take `:slow-on-error`; seeds 4 and 10 take `:block-buffer-state` with a `:then`. No added fault reaches a dropped finding: the walk's recording drivers have no `:ready?` and no `:status`. So nothing that A2's and B's §1 asked for is in the walk: projector `:d`, `:send-until-deadline`, `:ready-no`, `:ready-block`, `:slow-status`, and `:session-info` on `:c`.
- **The replays** (`clj -M:mac-arm:test:fv-replay`, exit 0):
  - Fixed: `fv3`, `fv10` and `fv12` print no violation. `fv10` also prints "C-13 as written: kept".
  - `fv6` and `fv6-send` print no violation too: the take empties `:session` before the held `drop-session!`. The model's FV6 path, a `:status` that read the session before the throw, is still there, and the owner accepted it.
  - Still red as their rows say: `fv1`, `fv4`, `fv5`, `fv8`, `fv11`, `fv7`/`fv7-late` (the runtime lane), and `fv9`. `fv9` is the every-call form, whose tail `:ready?` throws too.
  - The docstrings of `fv3`, `fv6`, `fv9`, `fv10` and `fv12` say so.
- **The docs.**
  - `docs/OUTPUT_DRIVERS.md` gains C-13's "after a … that threw, too", the error row's "the dark tail is that `[]`", and §1.8's "the streaming thread closes the dead session itself (unless the stop's close took it first)".
  - C-8 gains only "The app takes the session off the projector at the throw". The contract's "so no `:status` starts on it after it either" is left out: it was B's promise, and B is dropped.
  - `docs/FORMAL_VERIFICATION.md`'s output-lifecycle section is left for Phase E.
- **Mistake.** A one-off `clj -A:mac-arm:test -M -e …`, meant to print the walk's steps, ran the unit runner instead. Its 280 s timeout killed it partway; the seeds' steps were then worked out in Python.

## Fix round after the integration review (6c8386e8, sync 6355e745)

- **The reopen take after Stop (threads #1).** A1 took and closed the session on a `{:reopen? true}` throw even after Stop's CAS. Stop's `close!` then found nothing, so `stop-all!` could return while the driver's `:close!` still ran. `mark-dead!` (was `take-dead-session!`) now takes only while `@running?`. After Stop, `dead` is `:left` and Stop closes and waits, as on master. The recovery `[]`'s throw does the same. `:lost` is folded into `:left`.
  - Red first: `a-reopen-throw-after-stop-leaves-the-close-to-the-stop-test`, with `STOP_JOIN_MS` 300, `CLOSE_MS` 3000, the throw 150 ms after Stop and a 600 ms `:close!`.
  - Model: the take is `TakeSeesRunning`/`TakeLeaves`, then `TakeSession`'s CAS, so a stop between the read and the CAS is checked (`CloseAtMostOnce` holds). No Recorded cell moved.
  - A stop landing in that gap leaves the thread's close inside the stop's join, which waits `STOP_JOIN_MS` (1000 ms), longer than `CLOSE_MS` (500 ms). No invariant checks that; it's reasoned, not checked.
- **The left session (structure #4).** New test: `a-reopen-throw-after-the-stop-gave-up-is-closed-once-test`. A `drop-session!` that closes every dead session fails it and the Phase 0 reopen pin (two closes, C-4). In the model the same change breaks `CloseAtMostOnce` in 16 steps, trace f4b5ff25, recorded in its row.
- **Words.** `sent?` stays where it is (threads #2, structure #1).
  - C-13, §1.4's stop row and `LoopEnds` say: a tail goes when Stop came while the first frame was being made; none for a session no frame was made for, which includes one that only got the `[]` after an error.
  - C-8 and §1.8 limit the take to the loop's own calls while running; a tail's reopen throw just ends the tail.
  - FORMAL_VERIFICATION trigger 5: the `drain!` example was rerun on bc792e60's OutputRuntime with the jar. Without the waits, P3a holds and P3b breaks in 12 steps, not 14. The join and tail examples lost their counts.
- **Tests (structure #6, #7).** `stop-test-across-stop!` holds a call until a predicate, stops, and joins; it serves the six tests that held a call across Stop. The slow `:on-error` waits for the close to be recorded. The per-test `rd/violations` checks are gone; the fixture makes them.
- **fv3, walk-races (#8, #5).** fv3's log line and "Left out" say FV3 is fixed. walk-races §2 names `0724864a`, the last master commit with the old walk generator (identical at facce236), for seeds 86 and 59.
- **Checks.** Focused namespaces 153 tests, 0 failures; the walk at its default seeds green; TLC every row as recorded, before and after the sync; kondo and reflection clean.
