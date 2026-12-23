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
