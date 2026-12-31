# As built: point counts (`04-points.md`)

**Branch:** `tech-debt-phase2/points`   **State:** built; the integrator's part is below.

## Commits

| Commit | What |
|---|---|
| `9ab52d6cb` | the `:chain-recount` metric, 84,681 B on the old code |
| `5a5f564e3` | the fix, its tests, the golden, the new baseline, the Decimate docstring (`Safety-reviewed:`, D8) |
| `217638f11` | `verify-safety-stage`: the covered code and the "Left out" entry |
| `d91f5fbf1` | its `Sync:` line |

## Red first, on the old code

- `every-chain-keeps-its-output-in-range-test`, one seed at a time: 20261201, 7 and 4242 each red ("doesn't draw what its effects draw in one chain each").
- `calibration-dark-test`, the new row: red for a show and for the test pattern (lit, no error, `:streaming`).
- `effects-static-test/a-chain-makes-its-effects-for-the-count-they-meet-test`: red.
- § 9.2's break (a pair that can't be remade is dropped, uncommitted): the new `calibration-dark-test` row went red, and so did the new `effects-static-test` cases. Restored.

## Checks (Apple M1, macOS arm64, JDK 27)

- **Focused tests**, green with the fix: `effects-static`, `calibration-dark`, `registry-property`, `effects-pin`, `effects-kernel`, `effects`, `effects-bits`, `multi-engine`, `sent-frames-golden`, `test-pattern-ceiling`, `chain-cache`, `chain-cache-walk`, `open-sweep`, `or-defaults`, `comments` (fresh JVM). No existing safety assertion, limit or tolerance changed.
- **Golden:** only `[:chain :decimate-then-move]` changed.
- **kondo** on `src test`: 0 errors, 0 warnings. **Reflection check:** passed.
- **TLC:** exit 0, 1,473,880 states, every result as recorded, before and after the sync commit moved. The model is unchanged.
- **Scorecard**, before → after: `:chain-1fx` 42,258, `:chain-4fx` 45,066, `:chain-3fx-identity` 2,169, `:calibration` 3,577, `:projector-frame` 7,945 and `:projector-frame-blocked` 51,586, all unchanged; `:clip` 43,762 → 43,761, `:projector-frame-pin` 51,593 → 51,594, `:projector-frame-limit` 50,266 → 50,265 (rounding of an average); `:chain-recount` 84,681 → 86,506 (+2.2 %).
- **Contact sheets**, in `debug-output/` (gitignored, in this worktree; script `points-sheets.clj`, run with `SHEET=before` or `after`):
  - `points-cones-before.png`, `points-cones-after.png`: `cones-1` slot [3 1], beats 4 to 6. The shape is the same; the colour edges move a few points along the arcs (clearest at beat 5.25, the right arc's lower end). Beat 5, where nothing is clipped, is identical.
  - `points-warp-pin-before.png`, `points-warp-pin-after.png`: a square through Grid Warp, then Corner Pin with its top-left x on Point Index, `:render :calibrated :sent`. Render is identical. Before, the pin ran past its range and threw the end of the square towards the top right corner; after, it stays within it.
- **Not run** (the integrator's): the full suites, the three 200-seed sweeps, the timing probe, the reviews.

## Deviations from the plan

- `pairs-after` finds the op by its stage's identity, not by counting stages, so dropped pairs can't shift it. It also remakes the pairs (`remade-or-throw`).
- The effects are made again whenever a pair follows the op, not only a stage: an effect with nothing to do for the old count may have something to do for the new one. A test case covers it.
- A mid-chain result that is no Frame, `[]` or nil isn't counted (`recounted?`): it goes on to the next stage and fails there, as before.
- `apply-pairs-one-by-one` runs a stage through the new `run-stage`, not `run-stages`: `effects-test` stubs `chain-stages` to force the fallback, and stays unedited.
- § 5's rows are in a `deftest` of their own beside `chain-run-says-how-it-ran-test`, since they share stubs. A hang fails after 10 s.
- `effects.clj` grew by about 50 lines, not 40 changed.

A NaN parameter on an effect that is made again is reported twice that tick: its count rises faster, and the log limit holds.

## Timing probe

**Unverified: no timing claim is made.** Save this as `debug-output/points-probe.clj` in a worktree of the old code (`9ab52d6cb`) and in one of the new, and with no lane running alternate at least five runs of each:

```sh
clj -M:mac-arm:dev -i debug-output/points-probe.clj
```

It prints the median and p99 of `projector-frame` over `CALLS` calls (20,000, after as many to warm up) for the four chains of § 9.5. `default` and `pin` must be within the runs' own spread. I ran it once with `CALLS=300`, on a busy machine, only to see that it works: every chain drew, with no error.

```clojure
(require '[laser-show.animation.cue-timing :as cue-timing]
         '[laser-show.animation.frame :as frame]
         '[laser-show.backend.multi-engine :as me]
         '[laser-show.backend.output-errors :as output-errors]
         '[laser-show.events.handlers.projector :as projector-handlers]
         '[laser-show.routing.rig :as rig]
         '[laser-show.services.frame-service]
         '[laser-show.state.domains :as domains])
(let [calls (parse-long (or (System/getenv "CALLS") "20000"))
      fx (fn [n id params] {:id (java.util.UUID. 0 n) :effect-id id :enabled? true :params params})
      pin {:tl-x -0.8 :tl-y 0.9 :tr-x 0.8 :tr-y 0.9 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0}
      warp (fx 1 :grid-warp {:mesh {:cols 2 :rows 2 :points [[-0.9 -1.0] [1.0 -0.8] [-1.0 1.0] [0.8 0.9]]}})
      circle (frame/from-vectors (for [i (range 1000) :let [a (* 2.0 Math/PI (/ i 1000.0))]]
                                   (if (zero? (mod i 250)) [(- (Math/cos a)) 0.0 1.0 0.6 0.2]
                                       [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2])))]
  (doseq [[label chain] [["default" projector-handlers/DEFAULT_PROJECTOR_EFFECTS]
                         ["pin" [(fx 2 :corner-pin pin)]]
                         ["warp-pin" [warp (fx 2 :corner-pin pin)]]
                         ["warp-pin-index" [warp (fx 2 :corner-pin (assoc pin :tl-x {:type :point-index :active? true :min -1.0 :max -0.6}))]]]]
    (let [state (-> (domains/build-initial-state)
                    (assoc :projectors {:p {:name "P" :host "10.0.0.5" :enabled? true}})
                    (assoc-in [:chains :projector-effects :p :items] (vec chain)))
          tick {:tick 1 :at-ns 0 :playing? true :cues [{:cell [0 0] :zone-frames {:all circle}}]
                :projector-ctx (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0)
                :routing (rig/routing (rig/routing-inputs state))
                :engine-inputs (me/engine-inputs state 0)}
          _ (dotimes [_ calls] (me/projector-frame :p tick))
          times (long-array calls)]
      (dotimes [i calls]
        (let [t (System/nanoTime)]
          (me/projector-frame :p tick)
          (aset times i (- (System/nanoTime) t))))
      (java.util.Arrays/sort times)
      (println (format "%-15s points %5d  median %7.1f us  p99 %7.1f us" label (frame/n (me/projector-frame :p tick))
                       (/ (aget times (quot calls 2)) 1000.0) (/ (aget times (quot (* 99 calls) 100)) 1000.0)))))
  (println (output-errors/snapshot)))
(System/exit 0)
```

## The shared stash

`git stash` is one list for every worktree. At 19:04 my `stash pop` took lane `inputs`' stash and theirs took mine. Both are recovered: their stash is intact at `029d6032`, and my worktree and commits hold none of their files. My next commit then made git's `rerere` record this branch's side as the resolution of seven of their files (the shared `rr-cache`); I deleted those seven entries. If a merge of `inputs` prints "Resolved … using previous resolution", check that file.
