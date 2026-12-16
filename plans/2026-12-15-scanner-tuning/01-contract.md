# Scanner tuning: contract

**Status:** In progress (P0–P1 built, see 00-plan.md; ST-1's safety-stage yes is owed before P2)   **Last verified against:** 03659721
**Depends on:** none   **Supersedes:** none   **Related findings:** beyond-gaps BG-1; alpha-readiness 04 F4

The frozen part of [00-plan.md](00-plan.md): the settings, how they become points, the rules in order, worked frames, the invariants the tests hold, the fit guard's reserve, the pins, the saved file and the manual check. It assumes every ★ in the plan (ST-1 to ST-7). A point is `[x y r g b]`; `d` below is dark (`[x y 0 0 0]`), `W` is white (`[x y 1 1 1]`). Numbers are rounded to 5 places here; the tests compare to 1e-9.

## 1. Settings

```clojure
;; [:projectors :p1 :scanner]: saved with the projector in the rig file and a show's hardware.edn
{:color-shift-us 100   ; colours are sent this much later than positions
 :corner-us 100        ; lit hold at a 180° turn, scaled by the turn, at turns sharper than 45°
 :line-end-us 33       ; lit hold at each end of a lit line
 :jump-hold-us 66      ; dark hold at both ends of a jump
 :jump-us 800}         ; how long a dark jump across the full width (2.0) takes; 0 = no jump points
```

`scanner-tuning/settings` reads each key with `cue-timing/finite-in` (`animation/cue_timing.clj:56`), clamps it, and rounds it to a whole µs (`Math/round`). Ranges: the four holds and the shift 0–2000, `:jump-us` 0–10000. Default 0 for all. It always returns all five keys; the handler stores that whole map.

| `:scanner` as saved | `settings` |
|---|---|
| absent, `nil`, `[]`, `"x"` | all five 0 |
| `{:color-shift-us 120.4}` | `:color-shift-us 120`, the rest 0 |
| `{:color-shift-us 120.5}` | `121` |
| `{:color-shift-us -5}` | `0` |
| `{:color-shift-us 5000}` | `2000` |
| `{:jump-us 20000}` | `10000` |
| `{:corner-us ##NaN :line-end-us "40" :jump-hold-us ##Inf}` | `0`, `0`, `0` (each takes its default) |
| `{:other 1}` | the key is dropped |

## 2. Points from the scan rate

`rate` is what the laser runs at: the routing's `:scan-rate` (`scan-rate/of-projector`, `output/scan_rate.clj:45`). `pts(us) = min(64, Math/round(us × rate / 1 000 000))` for `:shift`, `:corner`, `:line-end` and `:jump-hold`. `:jump = Math/round(jump-us × rate / 1 000 000)`, uncapped (a jump's points are capped at 128, R4).

`scanner-tuning/counts` of the settings in §1:

| rate (pts/s) | `:shift` | `:corner` | `:line-end` | `:jump-hold` | `:jump` |
|---|---|---|---|---|---|
| 1 000 | 0 | 0 | 0 | 0 | 1 |
| 20 000 | 2 | 2 | 1 | 1 | 16 |
| 30 000 | 3 | 3 | 1 | 2 | 24 |
| 40 000 | 4 | 4 | 1 | 3 | 32 |
| 100 000 | 10 | 10 | 3 | 7 | 80 |

## 3. The rules, in order

**Words.**
- *Lit*: `(not (t/blanked? p))` (`animation/types.clj:57`). A *move* is from one sample to the next; it is lit when its destination is lit. *Same place*: x and y within 1e-6 (`fit-guard/same-place`).
- A *run*: a maximal stretch of lit samples. Its *origin* is the position of the dark sample before its first lit sample; its *end* is the position of its last lit sample.
- A *stretch*: the dark samples between two runs. The stretch after the frame's last run *wraps*: it takes the frame's trailing dark samples, the *wrap move* (last sample → first sample, ST-6) and the frame's leading dark samples. A stretch's moves are the move from the run's last lit sample into its first dark sample, the moves between its dark samples and, if it wraps, the wrap move. The move into the next run's first lit sample is lit and isn't one of them.
- A *jump*: a stretch with a move longer than 1e-6. A stretch that never moves is a blink and is left alone.
- *Stay* at a point: how many consecutive zero-length moves end there, counted as lit or dark by their destination, inside the frame (the wrap move never counts toward a stay).

**R0 · As it is.** The frame comes back `identical?` when every count is 0, no sample is lit, or any sample isn't five finite numbers (the zone and the sanitizer drop those, as today).
**R0′ · A dark start.** A frame whose first sample is lit gets a dark copy of it in front, as `frame-rules/sanitize-frame` would (`idn/frame_rules.clj:42-58`).
**R1 · Corners.** At a lit position inside a run, where the moves in and out are both lit and at least 0.004 long (measured to the nearest position that differs, on each side), with turn θ and `cos θ < fit-guard/corner-cos` (0.7071, `animation/fit_guard.clj:64`): the lit stay there is at least `Math/round(corner × θ / 180°)`. Added copies are of the last sample there.
**R2 · Line ends.** A run's lit stay at its origin and at its end is at least `line-end` (once, for a run that never moves). At the origin the copies are the origin's position with the run's first colour, after any dark copies there; at the end they are copies of its last lit sample.
**R3 · Holds.**
- After a run followed by a jump, the dark stay at its end is at least `max(jump-hold, shift)`.
- After the frame's last run, jump or not, the dark stay at its end is at least `shift`.
- Before a run that follows a jump, the dark stay at its origin is at least `jump-hold`.
Dark copies at an end come after its lit copies; at an origin, right after the move that arrives there.
**R4 · Jump points.** For each jump: `L` = the total length of its moves, `m` = how many are longer than 1e-6, `M = min(128, ceil(jump × L / 2 − 1e-9))`. When `M > m`, it gets `M − m` dark points, split over those moves in proportion to their length (lengths in 1e-6 steps; `fit-guard/shares`, largest remainder, ties to the earlier move). A move from `a` to `b` with `k` points gets them at `t = j/(k+1)`, `j = 1…k`, at `a + w(b − a)` with `w = (1 − cos πt)/2` (eased: the mirrors start and stop gently). The wrap move's points go at the frame's end.
**R5 · Colour shift.** Last: sample `i` takes sample `i − shift`'s colour; samples `0…shift−1` are dark. Positions and the count don't change. R3 has left the last `shift` samples dark, so no colour is lost.

## 4. Frames

**A · Nothing set.** `(tune f (settings nil) 30000)` is `f` (`identical?`), for any `f`. So is `(tune [[0 0 0 0 0] [0.5 0 0 0 0]] s 30000)` for any `s`: nothing is lit.

**B · Holds and jump points.** 20 000 pts/s, `{:line-end-us 50 :jump-hold-us 50 :jump-us 500}`: line-end 1, jump-hold 1, jump 10.

```clojure
;; in: 7 points. A=(-0.5,0) B=(0,0) C=(0.5,0.5) D=(1,0.5)
[[-0.5 0 0 0 0] [-0.5 0 1 1 1] [0 0 1 1 1] [0 0 0 0 0] [0.5 0.5 0 0 0] [0.5 0.5 1 1 1] [1 0.5 1 1 1]]
;; out: 22 points
[[-0.5 0 0 0 0] [-0.5 0 0 0 0]                    ; + dark hold at A (the wrap jump arrives there)
 [-0.5 0 1 1 1] [0 0 1 1 1] [0 0 1 1 1]           ; + lit hold at B (line end)
 [0 0 0 0 0]                                      ; B's own dark sample is its hold
 [0.07322 0.07322 0 0 0] [0.25 0.25 0 0 0] [0.42678 0.42678 0 0 0]   ; + 3 jump points B→C (L 0.70711, M 4, m 1)
 [0.5 0.5 0 0 0] [0.5 0.5 0 0 0]                  ; + dark hold at C
 [0.5 0.5 1 1 1] [1 0.5 1 1 1] [1 0.5 1 1 1]      ; + lit hold at D
 [1 0.5 0 0 0]                                    ; + dark hold at D
 [0.94291 0.48097 0 0 0] [0.78033 0.42678 0 0 0] [0.53701 0.34567 0 0 0] [0.25 0.25 0 0 0]
 [-0.03701 0.15433 0 0 0] [-0.28033 0.07322 0 0 0] [-0.44291 0.01903 0 0 0]]  ; + 7 points D→A (L 1.58114, M 8)
```

**C · Colour shift lands on the hold.** 20 000 pts/s, `{:color-shift-us 100}`: shift 2. R=`[1 0 0]`, G=`[0 1 0]`, Bl=`[0 0 1]`.

```clojure
;; in:        A d          A R          B G            C Bl
[[0 0 0 0 0] [0 0 1 0 0] [0.1 0 0 1 0] [0.2 0 0 0 1]]
;; after R3:  + 2 dark at C (the wrap C→A is a jump; max(0, 2))
[[0 0 0 0 0] [0 0 1 0 0] [0.1 0 0 1 0] [0.2 0 0 0 1] [0.2 0 0 0 0] [0.2 0 0 0 0]]
;; out (R5): 6 points
[[0 0 0 0 0] [0 0 0 0 0] [0.1 0 0 0 0] [0.2 0 1 0 0] [0.2 0 0 1 0] [0.2 0 0 0 1]]
```
A mirror two samples behind is at A, B and C when R, G and Bl are sent: each colour lands where the content put it. In samples, the light is only at C, a point the input lit.

**D · Corners.** 20 000 pts/s, `{:corner-us 200}`: corner 4. A square drawn as the generators draw it, each corner twice (`animation/generators.clj:29-42`). P0=(−0.5,−0.5), P1=(0.5,−0.5), P2=(0.5,0.5), P3=(−0.5,0.5).

```clojure
;; in: 9 points
[P0 d] [P0 W] [P1 W] [P1 W] [P2 W] [P2 W] [P3 W] [P3 W] [P0 W]
;; out: 12 points. 90° → round(4 × 0.5) = 2; the corner's own second sample counts, so +1 at each
[P0 d] [P0 W] [P1 W] [P1 W] [P1 W] [P2 W] [P2 W] [P2 W] [P3 W] [P3 W] [P3 W] [P0 W]
```
With `{:corner-us 100}` (corner 2: target 1) the square comes back unchanged. A 45° turn (an octagon) gets nothing. P0 isn't a corner: the frame's run ends there and starts again.

**E · A dot is drawn at the end.** 20 000 pts/s, `{:color-shift-us 100 :jump-hold-us 50}`: shift 2, jump-hold 1. P=(0.3,0.3).

```clojure
[[0.3 0.3 0 0 0] [0.3 0.3 1 1 1]]                                       ; in
[[0.3 0.3 0 0 0] [0.3 0.3 1 1 1] [0.3 0.3 0 0 0] [0.3 0.3 0 0 0]]       ; after R3: the last run's dark stay ≥ 2
[[0.3 0.3 0 0 0] [0.3 0.3 0 0 0] [0.3 0.3 0 0 0] [0.3 0.3 1 1 1]]       ; out
```
The wrap (P → P) never moves, so it isn't a jump and jump-hold adds nothing.

**F · A frame that starts lit.** 20 000 pts/s, `{:jump-hold-us 50 :jump-us 500}`: jump-hold 1, jump 10. A=(−0.5,0), B=(0.5,0).

```clojure
[[-0.5 0 1 1 1] [0.5 0 1 1 1]]                                          ; in: 2 points
[[-0.5 0 0 0 0] [-0.5 0 0 0 0] [-0.5 0 1 1 1] [0.5 0 1 1 1] [0.5 0 0 0 0]
 [0.40451 0 0 0 0] [0.15451 0 0 0 0] [-0.15451 0 0 0 0] [-0.40451 0 0 0 0]]  ; out: 9 points
```
R0′ puts a dark A in front; R3 holds at A and B; R4 gives the wrap B→A (L 1.0, M 5, m 1) 4 eased points.

## 5. Invariants (each is a test, `scanner_tuning_test.clj`)

- **T-1 · Nothing new lights.** For any frame and settings: every lit sample of `tune`'s output is at the position of a lit sample of the input, or on a lit move of the input; every lit move of the output is a lit move of the input, or a zero-length move at a lit point of the input. (Why: R3 keeps the beam standing, dark, for at least `shift` samples after every run before it jumps, so R5 moves a colour only onto standing samples.)
- **T-2 · All 0 is today.** R0. The P0 golden passes with no `:scanner` and with all-0 settings.
- **T-3 · `added` is exact.** `(= (count (tune f s r)) (+ (count f) (added f s r)))`.
- **T-4 · Nothing is removed or moved.** The input's positions appear in the output in the same order.
- **T-5 · Added points lie between their neighbours.** A copy is at an input point; a jump point is on its move's segment. No added point is outside the input's extent, and none is non-finite.
- **T-6 · Bounded.** `added ≤ 1 + 64 × lit samples + 256 × runs + 128 × jumps`.
- **T-7 · Tuning twice adds nothing** when `shift` is 0: `(= (tune (tune f s r) s r) (tune f s r))`. Content that already has the holds or the jump points gets nothing more.
- **T-8 · R5 loses no light.** The output has as many lit samples as the output with `shift` 0.
- **On the engine (`multi_engine_test`):** the zone runs on the tuned frame, so every lit move sent is allowed by the laser's zone (`safety/intervals` is `[[0 1]]`).

## 6. The fit guard's reserve (ST-3)

`(fit-guard/guard frame scan-rate settings reserve)`, `reserve = (scanner-tuning/added frame scanner scan-rate)` of the composed frame. 30 000 pts/s, `fit-guard/defaults` (min 20 fps: budget 1500; floor 60 %):

| points in | reserve | today | with the reserve |
|---|---|---|---|
| 1 400 | 50 | kept; `:guard-fps` 21.43 | kept; `:tuning-points 50`, `:guard-fps` 20.69 |
| 1 500 | 60 | kept; 20.0 | thinned to 1 440; 20.0 |
| 3 000 | 100 | thinned to 1 800 (the floor); 16.67, low; dims to 83.3 % if `:dim?` | 1 800 (the floor); 15.79, low; dims to 78.9 % if `:dim?` |
| 1 600 | 0 | thinned to 1 500 | the same, the same record (no `:tuning-points`) |

`:tuning-points` is in a record only when positive. The reserve is counted on the frame before calibration; after calibration and tuning, `show-frame` recounts with what was sent: `(fit-guard/recount record sent-count tuning-points)`. Example: the record above (1 500 in, 1 440 kept, reserve 60); Corner Pin lengthened a jump, so tuning added 62 and 1 502 were sent: `:points 1502`, `:tuning-points 62`, `:guard-fps` 19.97, `:reduced-pct` 4.0 (content 1 440 of 1 500).

## 7. Pins

**P0, `test-resources/sent-frames/golden.edn`** (recorded on today's code by `sent-frames-golden-test/record-golden!`, never rewritten to pass). One IDN laser `:p` at 30 000 pts/s, `fit-guard/defaults`, 120 BPM, beats 0, 0.5 and 1.25, each frame `offline-render/sent-frame` (`services/offline_render.clj:135`) digested with `rig-shows/digest` (`test/laser_show/test_support/rig_shows.clj:76`):
- **Setups:** no chain and no zone; a chain of Corner Pin (top-left pulled to (−0.9, 0.9)) and Axis Transform (mirror X); a limit `[-0.6 -0.6 0.6 0.6]`; the whole range with a blocked bar `[-0.2 -1.0 0.2 1.0]`.
- **Cues:** each preset at its defaults (circle, square, triangle, star, spiral, wave, beam-fan, horizontal-line), text "AB", `TEST_30K.ILD`, `GHOST.ild` (the guard thins its biggest frames at this budget), and a square and a circle in one cue (a join). The ILDA cues load as `open_sweep_test.clj:73-74` does.

**P2, `test-resources/sent-frames/tuned-golden.edn`:** the same, with §1's settings. A change to tuning's rules re-records it in the same commit and says why; a change meant to alter untuned output changes `golden.edn` the same way (AGENTS.md § No Users Yet).

## 8. The saved file and the event

```clojure
;; rig.edn (and a show's hardware.edn)
{:projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :scan-rate 30000
                   :fit {:min-fps 20 :reduce-points? true :point-floor 0.6 :dim? false :dim-floor 0.5}
                   :scanner {:color-shift-us 100 :corner-us 100 :line-end-us 33 :jump-hold-us 66 :jump-us 800}}}}
```

| Event | `[:projectors :p1 :scanner]` after |
|---|---|
| `{:event/type :projectors/set-scanner :projector-id :p1 :key :color-shift-us :value 120}` | `{:color-shift-us 120 :corner-us 0 :line-end-us 0 :jump-hold-us 0 :jump-us 0}` from none; one undo step "Change Scanner Tuning" |
| the same with `:value 120` again | unchanged, no undo step |
| `:value 5000` | `:color-shift-us 2000` |
| `:value ##NaN`, `:value "x"`, `:key :other`, `:projector-id :missing` | unchanged, no undo step |

A show whose copy of `:p1` has another `:scanner` shows in the rig report as differing "calibration" (`views/dialogs/rig_report.clj:165`), and Use the show's setup brings it with the zone and the chain.

## 9. Manual check H25 (phase P4 adds it to `plans/2026-11-25-manual-checks.md`, at priority P2)

**H25 · Scanner tuning on real galvos.** Needs an IDN DAC and a projector that runs at 20, 30 and 40 kpps. **Why:** tuning is checked against a model mirror only (`test-support/galvo.clj`).
1. At 30 kpps, low power, play `TEST_30K.ILD` as a cue with tuning at 0. Note the tails at line starts and ends, light along jumps, and rounded corners.
2. Raise Colour shift in 20 µs steps until line starts and ends meet their marks with no tail. Then Jump hold until nothing rings after a jump; Jump time until jumps are dark and clean; Corner hold until the corners are sharp; Line-end hold until line ends reach their marks. Note each value.
3. At 20 and 40 kpps the same µs still draw right (ST-2).
4. Repeat H1 Z1 (a blocked area, a line swept through it, a shape jumping across it) with this tuning on: nothing lights inside, and what bleeds in is no worse than with tuning off. Note both for the `edge-dwell` decision (ST-7).
5. Play `GHOST.ild` looping: the card's fps stays at or above its minimum, and it shows the points tuning adds.
6. Export a tuned cue to `.ild`, play it in other software on the same laser: it draws as the app does (H19).
Record the values with the projector's galvo model and scan rate. **If not:** a tail that a larger Colour shift doesn't fix points at the hold rule (R3); light along a jump at the jump points (R4); a fit-guard fps under the minimum at the reserve (§6).
