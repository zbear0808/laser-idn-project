# Space-time modulation: contract

**Status:** Ready: C-1 to C-6 (owner: all ★, 2026-12-15); C-7 and C-8 wait for Q9 and Q10   **Last verified against:** 475e97221 for C-6 to C-8, 113fbdec for the rest
**Depends on:** none (the phases' edges are in `00-plan.md`)   **Supersedes:** none   **Related findings:** beyond-gaps BG-4

What a saved show holds after each phase, and the pins that keep today's output where nothing new is set. No version or migration (AGENTS.md § No Users Yet). If file-format-versions has landed when a phase starts, its rule for added keys applies. Every number below enters from a file, so its one reader reads it with `cue-timing/finite` or `finite-in` (`animation/cue_timing.clj:37-64`), and `laser-show.services.open-sweep-test` sweeps it.

## C-1 Reveal (S1)

```clojure
{:id #uuid "…" :effect-id :reveal :enabled? true
 :params {:start 0.0 :end {:type :sawtooth :min 0.0 :max 1.0 :period 4.0 :loop-mode :once}
          :offset 0.0 :along :frame}}
```

| Key | Type, range | Default | A bad value reads as |
|---|---|---|---|
| `:start` | float 0..1, modulatable | 0.0 | 0.0 |
| `:end` | float 0..1, modulatable | 1.0 | 1.0 |
| `:offset` | float −1..1, modulatable; the window wraps | 0.0 | 0.0 |
| `:along` | `:frame` (strokes one after another) or `:stroke` (each stroke on its own) | `:frame` | `:frame` |

- Resolved once a frame (`effects/resolve-params-global`). A per-point modulator on one of them reads as it does without a point.
- Output: the same number of points. A point dark in the input stays dark. Only the two points at the cuts move, each along its own segment (`00-plan.md` §7.1).
- Pin: its rows in `test/laser_show/animation/effects_pin.edn`, recorded in the commit that adds it. Every other row is unchanged.

## C-2 Spread on a wave (S2)

```clojure
{:type :sine :min -0.3 :max 0.3 :period 2.0 :phase 0.0
 :spread 1.0 :across :points}
```

| Key | On | Type, range | Default | A bad value reads as |
|---|---|---|---|---|
| `:spread` | Sine, Triangle, Sawtooth, Square, Ease In, Ease Out, Ease In-Out | float −8..8, cycles across the shape | 0.0 | 0.0 |
| `:across` | the same | `:points :x :y :radius :angle` | `:points` | `:points` |

- `:spread` 0, absent or bad: the config resolves exactly as today, to one number a frame. Pin: `effects_pin.edn`, unchanged.
- Any other `:spread`: per point, `value = wave(base − spread × position)`. Position is defined in `00-plan.md` §7.2.
- `:spread` or `:across` on another type is ignored: `with-defaults` only fills a type's own keys, and its evaluator never reads them.

## C-3 Moves on a spatial keyframe animation (S2)

```clojure
{:enabled? true :driver :point-index :moves :forward
 :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp :normalize? true
 :keyframes [{:position 0.0 :params {:amount 0.0}}
             {:position 0.2 :params {:amount 1.0} :interpolation :exp-decay}
             {:position 1.0 :params {:amount 0.0}}]}
```

- `:moves` is `:still`, `:forward` or `:back`, default `:still`. A missing or bad one is filled to `:still` on open (`kf/filled`, `animation/keyframes.clj:44-56`).
- With `:driver :time` it is ignored. `:still` is today's behaviour. Pin: the spatial keyframe rows of `effects_pin.edn`, unchanged.

## C-4 A knob in a modulator's setting (S3)

```clojure
{:type :sine :min 0.0 :period 1.0 :spread 0.0
 :max {:type :midi :channel 1 :cc 21 :min 0.0 :max 2.0}
 :phase {:type :macro :slot :slider-2 :min 0.0 :max 1.0 :default 0.0}}
```

- Fields that may hold a knob: `:min` and `:max` of every type but MIDI CC, OSC and Fader; `:phase` and `:spread` of the seven waves. The registry marks them `:knob? true`.
- A knob is a config of type `:midi`, `:osc` or `:macro` with its own fields as that type defines them, none holding a knob. It may be `:active? false` with a `:value`, and then reads as that value.
- Anything else in such a field (a per-point or time type, a knob inside a knob, text) reads as the field's registry default. That keeps a hand-edited file safe.
- Resolved once a frame, before the outer config is evaluated or compiled. The outer value is then bounded to its parameter's range as today (`mod/bounded`).
- Pin: a config with no map in any field resolves as today (`effects_pin.edn`, and the scorecard's `:chain-1fx` within its band).

## C-5 A grid cue's Speed (S4, if Q6 is C)

```clojure
{:items [...] :speed 1.5}
{:items [...] :speed {:type :midi :channel 1 :cc 22 :min 0.25 :max 4.0}}
```

- A number 0.25..4 or a knob (C-4's rule). Absent or bad reads as 1.0.
- Read once a tick by the show clock when it advances the cue (`show-time/advance-run`). Both the cue's beats and its seconds scale. A timeline cue ignores it.
- Pin: `laser-show.animation.show-time-test` and `laser-show.animation.cue-timing-test` as they are: a cue without `:speed` advances as today.

## C-6 An item's Laser delay (S5)

```clojure
{:id #uuid "…" :type :preset :preset-id :circle :laser-delay 0.5 :effects [...]}
{:id #uuid "…" :type :group :laser-delay {:type :macro :slot :slider-2 :min 0.0 :max 2.0 :default 0.0} :items [...]}
```

- Beats of the item's own clock, −4..4, or a knob: a MIDI CC, an OSC value or a Fader (`mod/knob?`, as a cue's Speed; not a wave, which C-4's settings may follow since). Absent, 0 or bad: off. A handler that would write 0 removes the key instead. ∿ starts a knob over 0..2.
- On a preset or group item, in a grid cue. A clip carries it only when copied whole from one, and then plays it.
- Positive: the k-th laser (from 0) the item reaches, in rig order, plays it k × delay beats late. Negative: counted from the last laser. The item's time is held at 0 until its laser's turn.
- "Reaches" is after the Reroutes, and only lasers that are on.
- Only the item's own clock shifts. Its window (`model/active-at?`), the cue's target or target step, and every frame key are read unshifted.
- Until C-8, presses reach every laser at once.
- Runtime only, never saved. A rendered cue:

```clojure
{:cell k :run r
 :zone-frames {:all f0}
 :late [{:pids #{:l2} :zone-frames {:all f1}}
        {:pids #{:l3} :zone-frames {:all f2}}]}
```

- `:zone-frames` is the render with no shift. `:late` is absent when no laser is late. A laser is in at most one entry, and one in none reads `:zone-frames`. A laser in an entry reads that entry **only**: an empty one is a dark laser.
- **Safety:** each laser's pictures still come through this tick's routing, and still pass its fit guard, calibration, safety zone and sanitizer. No laser is lit in a place it couldn't be, and no brightness goes up. A late laser holds a still picture until its turn, as any still cue does. E-STOP and BLACKOUT darken the output after this, so they stop every laser at once, with no delay. No safety-stage file changes (AGENTS.md § Safety Stage).
- Pins, which stay as lasting tests:
  - `laser-show.routing.rig-shows-test/rig-shows-route-as-recorded-test` (`test/laser_show/routing/rig_shows_test.clj:102`, golden `rig_shows/golden.edn`): every cue without a delay composes as recorded.
  - `laser-show.routing.compose-test/composition-invariants-test` (`test/laser_show/routing/compose_test.clj:365`): it holds with `:late` too.

## C-7 An effect's Laser delay in an effects cell (S6, if Q9 is A)

```clojure
{:active? true
 :items [{:id #uuid "…" :effect-id :scale :laser-delay 1.0 :params {...}}
         {:id #uuid "…" :effect-id :hue-shift :params {...}}]}
```

- The same values and rules as C-6. The clock is the global one.
- The order is the laser's place among all lasers that are on, whatever the cues reach.
- Read on effects in an effects cell and in a recorded look. Ignored on an item's or a track's effect, a projector's calibration and a Reroute.

## C-8 Presses under a Laser delay (S7, if Q10 is A)

- Nothing is saved. A shifted clock's `:pulses` are `pulses/delayed` by the same beats, at the cue's tempo (`00-plan.md` §7.8).
