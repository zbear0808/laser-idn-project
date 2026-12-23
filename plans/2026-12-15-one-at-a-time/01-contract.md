# One at a time: the contract

Each row is one test in `laser-show.events.one-at-a-time-test` (NEW), run through the real pipeline with each `:dispatch` inline. Keys are grid-addressing's: `#a` is `[:cue #a]`, the cue at A3 (`[2 0]`). The fixture is 00-plan §7's: column 2 (on screen "3") is one at a time, A3 `#a` and B3 `#b` are Toggle, C3 `#c` is Retrigger, A6 `#x` and B6 `#y` are in plain column 5. "Lit" means the active cues while `:playing?`, and "held" means them while not.

## 1. Rows

| Row | Given | Do | Then |
|---|---|---|---|
| O1 | idle | click A3 | `{#a r1}`, lit |
| O2 | A3 and A6 lit | click B3 | `{#x r9, #b r2}`: A3 stopped in the same event, A6 kept |
| O3 | B3 lit | click B3 (Toggle) | `{}`, `:playing?` false |
| O4 | B3 lit | click C3; click C3 again | `{#c r3}`; `{#c r4}` (a new run, alone) |
| O5 | C3 lit; note 36 bound to A3, While held | note-on; note-off | `{#a r5}`; `{}` (Q3 A) |
| O6 | the same with a key, an OSC message, a gamepad button bound to A3 (Toggle) | press | as a click: `{#a …}` alone in column 3 |
| O7 | BLACKOUT world: B3 and A6 held | click A3 | `{#x r9, #a r6}` lit, `:blackout? false` (S2's R20, with B3 let go) |
| O8 | E-STOP on | click A3; click B3; hold E-STOP 1 s | `{#a r7}` held; `{#b r8}` held; `{}` (S2's R12) |
| O9 | A3 lit; the vibe's HIT pool `[B3]` | HIT press | `{#a r1, #b v1}` (Q2 A) |
| O10 | A3 lit; HIT held on `[B3]` | click C3; release HIT (a quick tap) | `{#c r3}`; the release finds the HIT voice forgotten (`forget-stale`) and marks no intent on B3 |
| O11b | C3 follows timecode, chase-stopped as episode 4; A3 lit | click C3 (Toggle); the clock reports episode 4 | C3 re-armed, A3 still lit; then `{#a, #c chasing}`: the exception to invariant 1 |
| O11 | C3 holds a show following timecode, chased as episode 4 | click A3 | `{#a r10}`, `[:playback :chase-stopped]` `{#c 4}`; episode 4 isn't drawn again |
| O12 | a show `[:show #s]` playing | click A3 | both lit |
| O13 | A6 lit | click B6 | `{#x r9, #y r13}` (a plain column layers) |
| O14 | Show Lock on | tick One at a time on column 3 | refused: "Show lock is on: Set One at a Time refused. Unlock it on the Perform tab"; presses as O1–O13 |
| O15 | A3 and B6 lit, column 6 plain | tick One at a time on column 6, Undo, Redo | `#{2 5}`, `#{2}`, `#{2 5}`; `:active-cues` unchanged by all three |
| O16 | B6, A3 and B3 lit (column 3 switched on after they started) | move B6 to D3; then click C3 | all three stay lit; then `{#c …}` |

Save, Open and New (`#{2}` saved opens as `#{2}`; New gives `#{}`) are `laser-show.state.persistent-test/one-at-a-time-round-trips-test`.

## 2. EDN

```clojure
;; the switch (P2's menu item)
{:event/type :grid/set-one-at-a-time :col 2 :on? true}
;; => [:grid :one-at-a-time] #{2}, history label "Set One at a Time"

;; project-metadata.edn, the [:grid] row (grid-addressing's :cues beside it)
{:grid {:cues {[2 0] #uuid "a…" [2 1] #uuid "b…" [2 2] #uuid "c…" [5 0] #uuid "x…"}
        :column-targets {0 :auto/left}
        :one-at-a-time #{2}}}

;; what Open keeps (persistent/opened-columns)
#{2 "x" -1 2.5}  ;; => #{2}
[2 2]            ;; => #{2}
"x"              ;; => #{}
nil              ;; => #{}

;; O2 as state
;; before
{:playback {:playing? true
            :active-cues {[:cue #uuid "a…"] {:run #uuid "r1…"}
                          [:cue #uuid "x…"] {:run #uuid "r9…"}}}}
{:event/type :grid/trigger-cell :col 2 :row 1}
;; after: one event, so the show clock's next tick draws B3 and A6, never A3 with B3
{:playback {:playing? true
            :active-cell [:cue #uuid "b…"]
            :active-cues {[:cue #uuid "x…"] {:run #uuid "r9…"}
                          [:cue #uuid "b…"] {:run #uuid "r2…"}}}}
```

## 3. Pins committed before the change (P0)

- `laser-show.events.one-at-a-time-test/a-plain-column-layers-test`: today's layering by click, key, MIDI and OSC. It stays green after P1 for every plain column (O13).
- `laser-show.state.persistent-test/a-filled-show-round-trips-test`: unchanged, and in P1 its fixture gains `:one-at-a-time #{2}` on purpose.
- `laser-show.events.dark-contract-test` (estop-and-blackout S2): every row unchanged after P1, run once more with every column switched on (invariant 5).
