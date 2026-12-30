# Escape and BLACKOUT: the contract

Part of [00-plan.md](00-plan.md). It adds to R1 to R23 of `plans/2026-12-15-estop-and-blackout/01-contract.md@a6764777`, which `laser-show.events.dark-contract-test` holds and which stay as they are, but for R4. "Lit" is the active cues while `:playing?`; "held" is the same cues while not.

**Pin:** R6 to R23 are green before P1 and after every phase. A row marked *today* is what the code does now; P1 writes it first as a failing test.

## 1. What Escape does

| Row | Where | Given | Escape does | Today |
|---|---|---|---|---|
| X1 (R4) | main window | playing, stopped or idle | BLACKOUT on: nothing lit, cues held | E-STOP on, cues let go |
| X2 (R4) | anywhere | BLACKOUT on | the same again | – |
| X3 (R4) | anywhere | E-STOP on | E-STOP stays on, playback unchanged (R23) | nothing |
| X4 (R5) | anywhere | a learn waits | cancels the learn only | the same |
| X5 | timeline editor | mid-drag | cancels the drag only | the same |
| X6 | timeline editor | clips, time, automation or a point selected | clears it only (E3) | the same |
| X7 | timeline editor, canvas focused or not | nothing selected | BLACKOUT on, latched at the key press | E-STOP on; latched only from the canvas |
| X8 | cue, effects, Steps, Reroute, Controls windows | nothing else takes it | BLACKOUT on, latched | nothing |
| X9 | any list | items selected / none | clears them only / BLACKOUT | clears / swallowed |
| X10 | any rename field | editing | cancels the rename only | cancels, and E-STOP in the main window |
| X11 | a window with Cancel; every modal question | – | Cancel only | the same |
| X12 | a focused row of the timeline's or the file browser, an item playing; the Shows search, with text | – | stops the item, or clears the text, only (the integrator, 2026-12-29) | the same |
| X13 | anywhere | the key held down | one press: repeats do nothing until it is let go or the window loses focus | each repeat a press |
| X14 | anywhere | a tooltip showing / a colour palette open | the row for the window, and the tooltip hides / closes the palette only | the tooltip took it / both |
| X15 | timeline editor | a second Escape before the first one's clear has run | BLACKOUT | clears again |
| X16 | main window | the menu bar chosen with no menu open: a menu opened and shut by a click, F10, Alt tapped | the row for the window, and the menu bar lets go | leaves the menu bar only, though after the clicks nothing shows that it is chosen |

## 2. What lights after BLACKOUT

`s1` is a show, held by the BLACKOUT together with grid cue `[2 0]`.

| Row | Input | After P1 | Today |
|---|---|---|---|
| Y1 | Space in the editor | `s1` lit from the cursor, `[2 0]` with it, BLACKOUT over | `s1` let go, still dark |
| Y2 | ▶ or Shift+Space in the editor | as Y1 | pauses it, then unpauses it: dark for good |
| Y3 | ▶ in the Shows player | `s1` lit from its start, `[2 0]` with it | as Y2 |
| Y4 | Y1 to Y3 after Stop, not BLACKOUT | `s1` alone; `[2 0]` let go (R3) | as Y1 to Y3 today |
| Y5 | Y1 to Y3 with E-STOP on | held, nothing lit (R8) | the same for a show not held |
| Y6 | ■ in the editor | `s1` let go, still dark | the same |
| Y7 (E4 is B) | timecode or a CDJ starts a show, nothing held | it lights, and BLACKOUT is over | the same |
| Y8 | the same after Stop | it lights | the same |
| Y9 | Y1 or Y2 in the editor of a show that follows timecode or a CDJ, after BLACKOUT | all that is held, as Space in the main window: BLACKOUT over | nothing |

## 3. EDN

```clojure
;; X1, X7, X8: the one event
{:event/type :vibe/press :role :blackout}
;; as queued, once latching has engaged generation 41
{:event/type :vibe/press :role :blackout :dark-latch/blackout 41}
;; => [:vibe-runtime] {:blackout? true :estop? false :latch-gen 41 :held {}}
;;    [:playback]     {:playing? false :active-cues {[:show s1] {:run r1 :timeline? true} [2 0] {:run r2}}}

;; canvas-input/escape-event
;; its value is the view with :cue and :rows; the last argument is the view at the window's last Escape
(escape-event s1 {:auto-selection {:lanes [...]} :selection #{:c1}} nil) => {:event/type :timeline/clear-automation-selection :show-id s1}
(escape-event s1 {:selection #{:c1}} nil)                                => {:event/type :timeline/clear-selection :show-id s1}
(escape-event s1 {:selection #{} :range nil :time-selection nil} nil)    => {:event/type :vibe/press :role :blackout}

;; Y1: Space in the editor, the cursor at beat 16, from the state above
{:event/type :timeline/play-from-cursor :show-id s1}
;; => [:playback]     {:playing? true
;;                     :active-cues {[:show s1] {:run r3 :timeline? true :start-beat 16.0} [2 0] {:run r2}}}
;;    [:vibe-runtime] {:blackout? false}

;; the Transport menu, E-STOP off / on
[{:text "Play" :accelerator [:space]} {:text "E-STOP"} {:text "BLACKOUT" :accelerator [:escape]} {:text "Retrigger" :accelerator [:r]}]
[{:text "Play" :accelerator [:space]} {:text "E-STOP is on" :disable true} {:text "BLACKOUT" :accelerator [:escape]} {:text "Retrigger" :accelerator [:r]}]
```
