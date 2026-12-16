# A FLASH pressed with input latency just after a tap records off its beat

**Status:** Proposed (2026-12-15)   **Last verified against:** 113fbdec
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 1 brief. Found by the 200-seed recording sweep on `estop-and-blackout/p1`: the walk's changed step mix (no `:binding-stop`, BLACKOUT's restore by Play) reaches it at seeds 1 and 52; master's default and 200 seeds don't, but the shrunk cases fail on master too (113fbdec), so the bug is older than that branch.

## Repro

`laser-show.timeline.recording-walk-test`, private `replay` (`test/laser_show/timeline/recording_walk_test.clj`):

```clojure
(replay 1 [[:record] [:pause] [:tick 26] [:record] [:tap] [:tick 26] [:tap] [:press :flash :input 300]])
;; => {:invariant :ledger :why "a press item no press played" :item [:flash 0.4] :presses [[:flash 0.328]] :step 8}
(replay 52 [[:toggle-play] [:tap] [:tick 29] [:tick 25] [:tap] [:record] [:tick 1] [:press :flash :input 13] [:tick 2]])
;; => {:invariant :ledger :why "a press played in a pass is missing" :press {:role :flash :pass 1 :beat 1.77 ...} :items []}
```

Both: two taps change the tempo, then a FLASH press whose `:input-time` is before the last tap (latency 300 ms, or 13 ms right after a Record). The take's beat for it (`timeline/recording.clj:195` `press-beats`, through `routing/pad_timing.clj:35`) and the walk's ledger (`ledger-press`, `recording_walk_test.clj:374`) disagree on which tempo spans the latency.

## To decide, then fix

Which tempo a press played before a tap should be placed with (the one at its input time, as the ledger says, or the one now), then fix the side that's wrong and keep both seeds in the walk's default set.
