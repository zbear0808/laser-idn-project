# Review P1-02: document ops, normal form, handlers, subs, layout

Scope: `git diff origin/master...HEAD` on `param-automation/integration`: timeline/model.clj, timeline/automation.clj (the edit and normal-form fns), timeline/layout.clj, events/handlers/timeline.clj, subs.clj, and their tests.

**Ran:**
- `clj -M:mac-arm:test` with model-test, automation-test, layout-test and timeline-handlers-test: 168 tests, 0 failures.
- kondo on the five src files: 0 errors, 0 warnings.
- Three probes through `clojure.main` on the test classpath. Their results are quoted below.

## Findings

### 1. should-fix: some selection writers leave `:automation-edit` open
- **Where:** `events/handlers/timeline.clj:332` (`handle-select-range`), `:456` (`handle-add-preset-to-track`), `:511`/`:513` (`handle-add-effect-to-item…`), `:248`/`:262` (`handle-automate-track-param`).
- **What's wrong:** §7.9 and §5 say the edit is kept only while the selection stays `#{its clip}`. `keep-envelope-for` (`:212`) is applied only in `select-items`, and `clear-selection` dissocs the edit itself. These other handlers write `:selection` straight, so the edit survives.
- **Ran (probe on `opened`):**
  - `:timeline/select-range` gives selection `#{}` and the edit is kept.
  - `:timeline/add-preset-to-track` gives selection `#{new-clip}` and the edit is kept.
- **Why it matters:** the envelope row stays open, and editable, under a clip that is no longer selected. A canvas range drag, or a click in the browser, does this.
- **Fix:** one private `set-selection [state show-id sel]` that does `view-assoc` plus `keep-envelope-for`, used by every `:selection` write in the file. Add a handlers-test row for `select-range` and for `add-preset-to-track`.

### 2. nit: `or` defaults for ids in `add-param-curve`
- **Where:** `timeline/model.clj:1241`, `:1246`.
- **What's wrong:** `(or track-id (random-uuid))` and `(or clip-id (random-uuid))`. The only caller (`timeline.clj:257-260`) always passes both, and so does every test. AGENTS.md bans `or` defaults. `:add-clip` has the same pattern, so it is precedent, not a regression.
- **Fix:** make `:track-id` and `:clip-id` required (refuse the op without them). Or let the model mint them and have the handler find the new item by `:param`, which is what the plan's "the model mints ids" asks for.

### 3. nit: two readers of a param's own value that disagree
- **Where:** `events/handlers/timeline.clj:231` (`start-value`) and `timeline/layout.clj:224` (`:static`).
- **What's wrong:** `start-value` reads the enabled keyframe and then `reg/get-static-value`. The layout reads `(if (number? p) p (:default spec))`. So for a modulated param the dashed "no envelope yet" line is drawn at `:default`, not at the modulator's static value. Neither reader is finite-checked.
- **What a bad value does:** a `##NaN` param makes `:static` NaN. In `automate-track-param` it makes the op a silent no-op. Ran: the model refuses the op through `finite-numbers?`, so nothing is corrupted, but the Automate item then does nothing.
- **Fix:** one public `automation/param-value [fx k spec]` that reads with `cue-timing/finite` and falls back to `:default`, used by both.

### 4. nit: the model accepts recording setup on a curve track
- **Where:** `timeline/model.clj:1308`.
- **What's wrong:** `:set-track-input` (and `:recording/arm`) still accept a curve track. Ran: `:set-track-input` on a curve track changes the cue. Only the header hiding the arm stops a recording from landing clips there.
- **Fix:** add `(not (curve-track? …))` to `leaf?` and `:set-track-input`, so the model refuses it, like `:set-clip-track`.

### 5. nit: no pure test of envelopes through takes ops
- **Where:** `test/laser_show/timeline/automation_test.clj:133`.
- **What's wrong:** §7.3 lists Kept take, comp and Copy to Main Lane. The test covers split, trim, move and duplicate only. Read: `clip-to` keeps the offset following its start, so it should hold, but nothing pins it. P2 plans `envelopes-ride-with-their-clips-test` in the takes walk.
- **Fix:** one comp row and one lane-copy row in the same test.

## Checked and OK (Read, plus the tests Ran)
- **Undo:**
  - Each point op is one step, labelled Add, Move or Delete Automation Point.
  - `:add-param-curve` is one step, "Automate Parameter", with its track and item together.
  - Opening, closing and the select-only branch of `automate-track-param` make no step (pinned through the pipeline).
- **New and Open:** `reset-session` resets `[:ui :timeline-editor]`, so the edit goes. After an undo a stale edit just draws no row (`with-envelope-row` guards), as §7.7 says.
- **Pruning:** `prune-selection` clears the edit when its clip or effect is gone (tested for delete-clips and remove-effect). Split keeps it.
- **Curve tracks refuse clips:** `insert-track`, `first-leaf-track`, `:set-clip-track` both ways, and `:move-clips` all refuse. Normal form (`normal-envelope`, `normal-item`) is idempotent and keeps itself `identical?` when nothing changes.
- **Edit clamps:** they match §7.6.
- **Handlers:** pure. Ids come from `random-uuid` as in the existing handlers, and the registry reads have precedent.
- **The sub:** `subs/automated-params` is memoized through `sub-ctx`.
- **Deviations:** all accepted.
  - The `:edit` op shape keeps the move ordering and one op per step.
  - `:value` in the param's own units is fine.
  - `track-effect-owners` in the model keeps the dependency direction.
  - `edit-envelope` selecting its clip is fine.
  - Clamping a point to own beat 0 is fine.
  - Reading the zone stage from `:category` works, but it is brittle: only the two `:zone` effects mark it today.

## Remaining risks
- `handle-select-range`/`leaf-at` and the take ops treat curve tracks as leaves. Whether a range or comp can start on a curve row depends on gesture.clj, which is outside this area.

VERDICT: land after fixes (fix 1; the rest are nits)
