# E-STOP and BLACKOUT: the contract

Each row is one test in `laser-show.events.dark-contract-test` (rows R1–R19 kept from `plans/2026-12-03-dark-means-dark@6f7df0f4`'s contract, changed where this plan changes them; R17 replaced; R20–R23 **NEW**). States go through the real pipeline, each `:dispatch` run inline. "Lit" is the active cues while `:playing?`; "held" is the active cues while not.

## 1. Rows

| Row | Given | Do | Then |
|---|---|---|---|
| R1 | a grid cue, a show, a test pattern, Identify | ■ Stop (Space) | nothing lit, both held, a restart request, test pattern and Identify off |
| R2 | R1 after | Play (Space); Retrigger | Play lights both held; Retrigger lights nothing |
| R3 | R1 after | a click, a show's start, a momentary press, a Toggle click | the started one lights alone, the held let go; a Toggle click on a held cell stops it |
| R4 | playing, stopped or idle | Esc (Transport → E-STOP) | the item reads `E-STOP`, enabled; E-STOP on, nothing lit. While on it reads `E-STOP is on`, disabled, and Esc never clears it |
| R5 | a learn waits | Esc | the learn cancels, nothing else |
| R6 | vibe world (bed, HIT, a grid cue) | toolbar `#estop-btn` press and release | E-STOP on, **nothing held** (every cue let go); a tap while on: still on; a 1 s hold: cleared, **nothing lit, nothing held** |
| R7 | vibe world, a test pattern | Perform's BLACKOUT pad press | dark: transport stopped, the grid cue and the bed held, HIT/ACCENT/FLASH off, the FX set kept, test pattern off, `:blackout? true`, no hold recorded; a second press, a tap or a hold: the same; its learned note: the same |
| R8 | E-STOP on | a click | nothing lit; it joins the held; no `:cue` pulse; voices stay off |
| R9 | E-STOP on | Play | nothing lit; notice `E-STOP is on. Hold E-STOP for 1 s to clear it.` |
| R10 | E-STOP on | HIT, ACCENT, FLASH, VIBE, BLACKOUT press and release | playback and voices unchanged |
| R11 | E-STOP on, with and without held cues | timecode takes a show over | it waits held |
| R12 | E-STOP on, a test pattern refused, a start during it | the 1 s hold's release | `:estop? false`, `:blackout? true` (dark until a person starts something: auto-advance and vibe edits wait); `:active-cues` empty, `:playing?` false; FX off; no test pattern; no `:transport/play` dispatched |
| R13 | E-STOP on | test pattern toggle; Identify | neither turns on; no dialog; no timer |
| R14 | playing | Stop streaming, then Stream | engines stop, playback kept, never asks; Stream lights what plays |
| R15 | the show lock on | each of R1, R2, R3, R6, R7, R4, R8, R13, R14 | the same outcome as unlocked; the E-STOP hold too |
| R16 | E-STOP on | File → New, File → Open | E-STOP stays on, nothing lit; the next start waits held |
| R17 | any | the toolbar | no `#play-btn` or `#stop-btn`; `#retrigger-btn`, `#estop-btn`, `#blackout-btn`; a saved `{:type :stop-all}` binding does nothing |
| R18 | E-STOP on, its hold down | focus lost, the watchdog | the hold goes, E-STOP stays on; a late release does nothing |
| R19 | a moved cell held, stopped or after BLACKOUT | undo, redo | the transport stays stopped; the emptied cell's intent goes |
| R20 **NEW** | BLACKOUT world (R7 after) | a click; a show's start; HIT; Play | each lights and brings the held cues and the bed back with it (Play: only those); the FX set on; no test pattern; `:blackout? false` after |
| R21 **NEW** | BLACKOUT world | the rotation due; a vibe edit of the bed | nothing lights; `:blackout?` stays |
| R22 **NEW** | idle | BLACKOUT press through `events.latching` | the latch engaged, the press stamped with its generation, `[:vibe-runtime :latch-gen]` that generation |
| R23 **NEW** | E-STOP on | BLACKOUT press through `events.latching` | E-STOP stays on, nothing changes in playback; `:latch-gen` written, and the show clock releases it only once E-STOP is off |

`laser-show.services.show-clock-test/blackout-latch-release-test` **NEW** pins invariant 4: a tick of a state with `:latch-gen g` releases `g` after its publish, never during E-STOP, and a newer generation (E-STOP, Stop streaming) is left engaged. R22 pins that only the last, dark state of a press's chain carries `g`.

## 2. EDN

```clojure
;; R7: Perform's BLACKOUT pad, pressed twice
{:event/type :vibe/press :role :blackout :src :pad :dark-latch/gen 4}
;; => [:vibe-runtime] {:blackout? true :estop? false :latch-gen 4 :voices {:bed {...}} :held {} :fx-on [[0 3]]}
;;    [:playback]     {:playing? false :active-cues {[2 0] {...} [0 1] {...}}}
;;    :dispatch       {:event/type :transport/stop :reason :blackout}

;; R6 / R12: the toolbar's E-STOP
{:event/type :vibe/press :role :estop :src :pad :dark-latch/gen 5}
;; => [:vibe-runtime] {:estop? true :held {} ...}  [:playback] {:playing? false :active-cues {}}
;;    :dispatch {:event/type :transport/stop :reason :estop}
{:event/type :vibe/press :role :estop :src :pad}        ; at t, while on
;; => [:vibe-runtime :held :estop] {:at t :src :pad}
{:event/type :vibe/release :role :estop :src :pad :dark-latch/gen 5}   ; at t + 1000
;; => [:vibe-runtime :estop?] false, [:playback] {:playing? false :active-cues {}}
;;    :output/release-dark-latch {:gen 5}

;; R20: after BLACKOUT, a start
{:event/type :grid/trigger-cell :col 1 :row 0}
;; => [:playback] {:playing? true :active-cues {[1 0] {...} [2 0] {...} [0 1] {...}}}  [:vibe-runtime :blackout?] false
```
