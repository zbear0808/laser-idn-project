# Review P1-01: the per-frame engine and saved shape

Branch `param-automation/integration` at `013dd6c4`, diff `origin/master...HEAD`. I only read and ran things. I made no commits.

**Ran:**
- kondo on the seven engine files, `automation_test` and `frame_service_test`: 0 errors, 0 warnings.
- `clj -M:mac-arm:test` on `automation-test`, `effects-test`, `replay-test`, `frame-service-test` and `effects-pin-test`: 123 tests, 0 failures.
- A `:reload-all` load of automation, effects, replay and frame-service with `*warn-on-reflection*` on: no reflection or boxed-math warnings from them.
- A probe of `make-effect-transducer` with a bad `:automation-off`.

## Findings

### 1. should-fix: `:automation-off` is read every frame and never put in normal form
- **Where:** `src/laser_show/animation/effects.clj:168-170`, `(contains? off k)`. `timeline/automation.clj:84-92` (`normal-effect`) leaves the key alone.
- **What's wrong (Ran):** in P1 nothing writes `:automation-off`, and normal form doesn't touch it, so a hand-edited file can hold any value.
  - A number or a string makes `contains?` throw. The Scale effect then fails to build, gets reported, and is dropped from every frame. My probe: `5` and `"x"` both gave the point unscaled.
  - A vector `[:x-scale]` silently doesn't turn the key off.
- **Why it matters:** this is a saved value read on the per-tick path without the bad-values rule (AGENTS.md § Testing, "Bad values"). The open sweep doesn't reach it. It never goes dark or unsafe, because the catch skips the effect.
- **Fix:** in `normal-effect`, keep `:automation-off` only as a set of keywords: `(when (coll? off) (not-empty (into #{} (filter keyword?) off)))`, and `dissoc` it otherwise. Then add `:automation-off` to the open-sweep fixture. The other option is to stop reading it until P2.5 writes it.

### 2. nit: track curves also reach clip effects that share the track effect's id
- **Where:** `frame_service.clj:378-382` puts `:param-automation` on the show's ctx. `playback.clj:69` (`clip-timing-ctx`) copies it onto every clip's ctx, and `effects.clj:164` looks it up for any instance id.
- **What's wrong (Read):** §7.10.3 says track curves name only track or folder effects. A clip effect with a track effect's id gets driven too.
- **Why it's only a nit:** it takes a hand edit. Paste and duplicate go through `chains/fresh-ids`, which also remaps `:param {:effect …}`.
- **Fix:** add one line to C-4.2 ("an effect anywhere in the show with that id"), or `dissoc` the key in `clip-timing-ctx` when it's present. The `dissoc` allocates only on shows that have curves.

### 3. nit: a grid cell's timeline cue never plays `:param` curves, but does play envelopes
- **Where:** `show_time.clj:410-431`. `index-replays` only walks `show-owners`, which holds `play-key?` keys.
- **What's wrong (Read):** this can't happen today, because the editor and `:timeline/automate-track-param` only open shows. Worth a line in C-4.2 so it doesn't surprise anyone later.

### 4. nit: nothing committed pins the automated frames themselves
- **Where:** `replay-frames-golden.edn` comes from `replay-show.edn`, which has no automation. That makes it an R-1 pin, not a pin of the new output.
- **What's wrong (Read):** the new behaviour is covered only by the width checks in `frame_service_test.clj:853+`. The contact sheets are in the gitignored `debug-output/`.
- **Fix (optional):** a small golden of `recorded-show.edn` at beats 8, 10, 12 and 15.

## Checked and fine
- **P1.1 pins:**
  - `71c4d7b2` comes before `616cf164`.
  - `git diff 71c4d7b2 HEAD -- test-resources/` is empty, so neither the golden nor the fixture was re-recorded.
- **R-1:**
  - `automated` returns `user-params` identical when there's no own beat and no track entry (the test covers this).
  - `param-index` is nil without `:param` curves, and then `cue-render` adds no key.
  - The only shape change is an internal `:params nil` on each runtime `:replay` entry.
- **Ranges:** normal form clamps 0..1 on open and after every op. `value-at` interpolates between clamped values and can't divide by zero: the segment it picks always has x0 ≤ beat < x1. `scaled` maps onto `[:min :max]` and gives a long for `:int`.
- **NaN and Inf:** a NaN start or offset falls back to the first point, which is finite.
- **Zone and safety:**
  - `number-specs` is `{}` for `:category :zone`.
  - `resolve-effect-params` never calls `automated`.
  - The show look gets `(dissoc timing-ctx :param-automation)`, which doesn't allocate when the key is absent.
  - The grid uses `global-ctx`.
  - Nothing touches the safety files.
- **Speed:**
  - The hook costs two keyword lookups per effect per frame, and allocates only when automation is present.
  - `param-values-at` builds one small map per tick, and only for a show with curves.
  - The index is rebuilt only when the cue changes (the cache is keyed on `identical?`).
  - No new reflection.
- **`5c746112` doesn't change the output (Read):**
  - The new `active-at?` check uses the same `playback/window-beats` that `render-item-tree-by-zone` checks. `clip-timing-ctx` keeps `:window-beats` as the absolute beat.
  - An inactive item gave `{}` before and still gives `{}`, and `keepv` keeps `{}`, so `:item-points` still lines items up with their frames.
  - The only difference: `clip-timing-ctx` is no longer run for inactive clips. The goldens are green.
- **Deviations:**
  - The op shape, the registry read, `track-effect-owners` living in the model, and the zone check by `:category` are all fine. `resolve-effect-params` ignores automation anyway, so only the menu depends on `:category`.
  - Honouring `:automation-off` early is what finding 1 is about.
  - Using `recorded-show.edn` as the open-sweep show is fine.

VERDICT: land after fixes (finding 1)
