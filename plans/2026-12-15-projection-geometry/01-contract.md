# Contract: projection geometry

**Status:** Ready (owner: all ★, 2026-12-15; Q6 and Q7 safety yes owed before P5–P6)   **Last verified against:** 113fbdec

This is the contract half of [`00-plan.md`](00-plan.md) (tier 2). It gives the saved shapes, the pins that hold what's kept, and the safety rule for zones. Paths are under `src/laser_show/` unless they start with `test/` or `resources/`.

## 1. Saved shapes

Everything here lives in the rig file, `rig-file/rig-document` (`state/rig_file.clj:46-52`), through `[:chains :projector-effects]` and `[:virtual-projectors]` (`state/domains.clj:503`, `:509`). The show zip carries a copy of them, as today. Nothing goes on the wire, so IDN, LSPS, the driver map and the add-on API don't change.

```clojure
;; a laser's calibration chain, P1-P4 (keys as saved; :id and :enabled? from chains/ensure-item-fields, animation/chains.clj:148)
{:chains
 {:projector-effects
  {:projector-10-0-0-5-1
   {:items [{:effect-id :rgb-curves :id #uuid "…" :enabled? true :params {…}}
            {:effect-id :corner-pin :id #uuid "…" :enabled? true
             :params {:tl-x -0.5 :tl-y 1.0 :tr-x 0.5 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0}}
            {:effect-id :lens :id #uuid "…" :enabled? true :params {:amount -0.1}}
            {:effect-id :scanner-geometry :id #uuid "…" :enabled? true
             :params {:pincushion-x 0.0 :pincushion-y 0.08 :bow-x 0.0 :bow-y 0.0
                      :linearity-x 0.0 :linearity-y 0.0 :shear-x 0.0 :shear-y 0.0}}
            {:effect-id :grid-warp :id #uuid "…" :enabled? true
             :params {:mesh {:cols 3 :rows 3
                             :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0]
                                      [-1.0 0.0] [0.2 0.0] [1.0 0.0]
                                      [-1.0 1.0] [0.0 1.0] [1.0 1.0]]}}}]}}}

 ;; a projection zone, P5 (one key is new: :corners)
 :virtual-projectors
 {:zone {:name "Screen" :parent-projector-id :projector-10-0-0-5-1
         :zone-groups [:group/screens] :tags #{} :enabled? true
         :corners {:tl-x -1.0 :tl-y 1.0 :tr-x 0.0 :tr-y 1.0 :bl-x -1.0 :bl-y 0.0 :br-x 0.0 :br-y 0.0}}}}
```

**What each value means, read once where it enters:**

| Value | Meaning | A bad value from a file |
|---|---|---|
| Corner Pin's eight params | the corners the field's corners go to. A convex quad maps by its homography, any other quad bilinearly | as every float param today |
| `:lens :amount` | k in p·(1 + k·r²)/max(1 + k, 1 + 2k). Held to −0.15..0.15 by the effect | NaN: at rest; outside the range: held to it |
| `:scanner-geometry` terms | § 7.3 of the plan. Each held to ±0.3 by the effect | NaN: that term at 0 |
| `:grid-warp :mesh` | nodes row-major from the bottom row, x fastest, cols and rows 2..9 | wrong count, size or a non-finite point: the 3 × 3 identity (`warp/read-mesh`) |
| a zone's `:corners` | the zone's quad in its laser's field (−1..1), always convex when made in the app | a NaN corner: that corner at its rest value; outside −1..1: held to it; not convex: maps bilinearly |
| a zone's `:enabled?` | missing counts as on (`rig/enabled?`, `routing/rig.clj:16-19`) | as today |
| `:parent-projector-id` naming no laser | the zone draws nothing | — |

**Round trips.** NEW `laser-show.state.rig-file-test/zone-corners-round-trip-test`: a rig with a zone (corners set) and a laser chain holding every new effect writes and reads back equal. `laser-show.state.persistent-test` stays green. Its VP fixture (`:527`) has no `:corners`, which reads as the whole field.

## 2. Pins: what's kept, what changes

| Pin | Recorded | Holds |
|---|---|---|
| `test/laser_show/animation/effects_pin.edn` (`effects-pin-test/effects-as-recorded-test`) | today's file | P1, P3 and P4 **add** the new effects' lines and change no other line. P2 **changes** exactly the nine `:corner-pin` lines and no other (the commit's diff shows it) |
| `test/laser_show/routing/rig_shows/golden.edn` (`rig-shows-test/rig-shows-route-as-recorded-test`) | today's file | P5 and P6 leave it untouched: a rig with no zones composes, and is sent, exactly as before |
| `multi-engine-test/safety-runs-after-projector-effects-test` (`:530`), `failing-calibration-is-still-clipped-test` (`:570`), `failing-safety-sends-an-empty-frame-test` (`:545`), `unreadable-safety-fails-closed-test` (`:561`), `test-pattern-is-never-brighter-than-half-test` (`:621`), `blackout-hides-the-test-pattern-test` (`:645`) | today's tests | unchanged in every phase; they're the safety assertions the zones must keep |
| `vibes/library_test.clj:92-96`, `:741-745` | today's tests | kept true under Q6 A (a tagged zone, or a zone in Crowd Scanning, still makes its groups, and its laser's, audience groups) |
| contact sheets (`laser-show.test-support.contact-sheet`) | before each phase, on the old code | the test pattern through each new effect, a keystoned Corner Pin before and after, and a rig with a zone |

## 3. The safety rule for zones

Each physical laser's safety zone stays its last stage. With zones, one laser's frame is made in this order:

```
cues ─▶ compose (compose/projector-frame)
          ├─ the laser's own pictures (whole, or its halves)            ┐
          └─ each zone's pictures, placed in the zone's quad (NEW)       ┘ joined
       ─▶ fit guard (frame-service/laser-frame)            show clock thread
       ─▶ the laser's calibration chain (apply-projector-effects)       ┐
       ─▶ the laser's safety zone (guard-safety)                         │ engine thread
       ─▶ the driver's sanitizer                                         ┘
```

What that means for a zone's own geometry:
1. A zone's corners are a **placement**, applied in compose. The fit guard, the laser's calibration chain and the laser's safety zone all run after it.
2. A zone has **no safety zone and no calibration chain** of its own. Nothing a zone holds is read after `apply-projector-effects` (`backend/multi_engine.clj:67-78`). Its domain's docstring says so (P5).
3. **No corner can take light past the laser's safety zone.** `guard-safety` (`multi_engine.clj:93-102`) clips the joined frame, and a failure there goes dark. NEW `zone-outside-the-safety-zone-is-clipped-test` holds it.
4. A zone draws **only while its laser draws**. The dark latch, BLACKOUT (E-STOP once that lands), Identify and the test pattern act on the laser's frame, so they act on its zones too (`projector-frame`, `multi_engine.clj:127-144`, is unchanged by P5).
5. **The test pattern's zone outlines (P6, Q7)** are added to the content layer, before calibration, at the pattern's clamped brightness. The safety layer and `guard-safety` follow as today. This touches `test-pattern-frame` (`multi_engine.clj:115-125`), a safety-stage fn, so the commit carries `Safety-reviewed: zone outlines are drawn before calibration at the test pattern's clamped brightness, then clipped by the laser's safety zone`.
6. **A stricter limit for one zone** (an audience band) is not in this plan. It would add a second clip in output space, which is a change to the safety stage.
7. **Audience (Q6 A):** a laser scans the audience if its own switch is on or one of its zones' is. This only adds audience groups, except in one hand-edited case, where neither the laser nor its zone draws All (plan § 11 Q6). The audience gate's tests keep their expected values. New tests add to them and loosen nothing.

## 4. Routing, as compose and the subs read it (runtime, not saved)

```clojure
{:refs    {:all [[:p1 nil nil]] :group/screens [[:zone nil nil]]}
 :by-laser {:all {:p1 [[:p1 nil nil]]} :group/screens {:zone [[:zone nil nil]]}}
 :zones   {:zone {:parent :p1 :quad {:kind :homography :h [a b c d e f g h]}}}
 :outputs {:p1 {:index 0 :scan-rate 30000 :fit {…} :regions {…} :zones [:zone]}}}
```

- A zone entry is `[zone-id nil nil]`, and it always comes after the lasers' entries in a ref.
- A zone id is never a projector id: `rig/unique-projector-id` (`routing/rig.clj:573-580`) draws it from both maps' keys.
- `:outputs` keeps one key per laser. A zone never becomes an output, so `frame-service/laser-frames` (`services/frame_service.clj:464-471`) still makes one delay per laser, and the engines are unchanged.
- `rig/cached-routing` (`rig.clj:440-448`) rebuilds routing when `:virtual-projectors` changes identity, as it does for the other `routing-keys` (`:376`).
