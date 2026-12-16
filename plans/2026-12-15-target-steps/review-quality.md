# Quality review: target-steps/integration

Reviewer (read-only), `origin/master...HEAD` at `c75a20c4` (merge base `cb1681a4`). Skill: quality-review, plus the brief's per-tick and audience checks. Line numbers are at `c75a20c4`.

**Ran:** kondo on every src file the diff adds or modifies (0 errors, 0 warnings) and `clj -M:callgraph dead`. No var in a touched file is newly dead: the rows that point at touched files (`effects/list-effects`, `show-lock/locked?`, `offline-render/cue-ticks` …) were already there. **Read:** the whole src diff, the new namespaces in full, the plan § 7 and the as-built notes.

**Safety stage:** untouched. The diff doesn't touch `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `backend/`, `test_pattern.clj` or `idn-reference`. *Ran.*

**Audience (invariant 6):** holds. `targets/cue-refs` (targets.clj:220-238) counts the rows of every lit step and a `:target` saved beside them. Pinned by `library-test/cue-steps-reach-is-audience-test` (library_test.clj:205-224). Removing `steps-reach` or `target-refs` from the `concat` at targets.clj:237 fails "an item with its own target…" or "a stale :target beside steps…". Render and audience agree on a corrupt `:target-steps`: both read it as rests. *Read.*

**New state:** `[:ui :dialogs :step-grid-editor {:cue-key}]` is reset on Open and New (persistent.clj:226). The tick's `:target-steps {cell k}` is runtime only. Undoing `:target-steps/add` while the window is open leaves it showing "This cue has no steps.", which is acceptable. *Read.*

## Files over 1,000 lines

- No `src` file crossed 1,000 lines. `timeline/model.clj` (1,247) was over already and is the same size.
- Test files already over 1,000 that grew:
  - `services/frame_service_test.clj`: 1,007 → 1,067
  - `events/history_handlers_test.clj`: +3
  - `timeline/model_test.clj`: +9
  - `timeline/recording_test.clj`: +3
  - `ui_test/timeline_editor_test.clj`: +11

*Ran.*

## Findings, most severe first

### 1. should-fix: "does this cue have steps?" is answered three ways (check 2, copies disagree)

- **Truthy:**
  - `services/frame_service.clj:383` (`ts (:target-steps cue-chain)`)
  - `routing/targets.clj:92` (`if-let`)
  - `routing/targets.clj:236`
- **`some?`:** `timeline/recording.clj:168`
- **`map?`:**
  - `subs/routing.clj:159`, `:163` and `:192`
  - `events/handlers/step_grid.clj:25-28` (`steps-at`)
  - `routing/refs.clj:159`

A hand-edited `:target-steps "x"` or `7` is therefore read two ways:
- The tick and the audience count it as steps that are all rests, so the cue is dark.
- The UI counts it as no steps:
  - the chip shows the cue's `:target`;
  - there's no ⇄;
  - the menu offers "Steps…";
  - recording refuses the cue.

It fails dark, so nothing unsafe happens. Still, the next reader of the field has three idioms to pick from.

**Fix:** one public `targets/cue-steps [cue]` that returns the map or nil, called at all nine sites.

*Read.*

### 2. should-fix: two readers of a cue's `:rows`, and one throws (check 2)

- `routing/step_grid.clj:13-16`: `rows` = `(vec (distinct (filter keyword? (:rows params))))`.
- `routing/targets.clj:56-60`: `steps-rows` checks `sequential?` first.

A saved `:rows 7` (or `:rows :auto/left`) makes `step-grid/rows` throw. It is reached from:
- the `step-grid` sub (`subs/routing.clj:225`, via `normalize`);
- every `:step-grid/*` edit (`events/handlers/step_grid.clj:82`, `edit` → `normalize`).

So the window breaks on that file. The tick is fine: it goes through `targets/steps-rows`, and the open sweep's `{:rows 7 :steps "x"}` case passes. `refs/target-steps-refs` (`refs.clj:163-166`) is a third reader, and a correct one.

**Fix:** `step-grid/rows` calls `targets/steps-rows`.

*Read.*

### 3. should-fix: Rate and Offset are read finite but not bounded, so a saved 1e300 throws on the tick

- `routing/target_steps.clj:81-90`: `rate` and `offset` use `finite-or`.
- `routing/target_steps.clj:91-96`: `step-index` does `(long (Math/floor …))`.
- `routing/` has no `*unchecked-math*`, so `RT.longCast` throws "Value out of range for long" past ±9.2e18.

What a saved `:rate 1e300` or `:offset 1e300` does:
- **Live:** `show_clock.clj:40-50` catches it per cue. The cue goes dark and reports an error every tick.
- **Offline:** `offline_render.clj:57-70` has no per-cue catch, so the whole .ild export or contact sheet fails.

`read-setting` already clamps what the window sets (−8..8, −64..64). The reader on the tick doesn't. The sweep's `bad-values` (`open_sweep_test.clj:47`) has no huge finite number.

**Fix:**
- Read `rate` and `offset` with `cue-timing/finite-in` to the `settings` ranges.
- Add `{:rate 1e300 :offset -1e300}` to the sweep's target-steps list (`open_sweep_test.clj:203`).

*Read* (not run: the brief limits me to kondo or one test namespace).

### 4. should-fix: `window-title` was split into two copies (check 2)

- `views/dialogs/step_grid_editor.clj:18-26`
- `views/dialogs/reroute_editor.clj:14-22`

Each builds "X — Cue A1 "name"" or "X — Show "name"". Master had one function taking a `what` argument (`zone_pattern_editor.clj` `window-title [what cue-key cue-name]`). Both dialogs also read the cue's name with the same `get-in`.

**Fix:** one `cue-window-title [what cue-key name]` in `views.dialogs.common`. That namespace already has the chain editors' `window-title` (`common.clj:22`); put the cue one beside it.

*Read.*

### 5. should-fix: leftovers from zone patterns in `lit-set` (check 9, dead options)

- `routing/target_steps.clj:154-190`: `lit-set`, `clamp-width` and `window` still read `:width`, `:path` and `:seed`.
- Its only caller, `fill` (`:197-207`), passes the cue's steps, which never hold those keys: `settings` has no Width, Path or Seed.
- So Chase is always width 1 on a loop, and Random always uses seed 0.
- `target_steps_test.clj:134` ("a width") pins an option nothing can reach.

**Fix:**
- Drop the `params` argument.
- Chase becomes `ring-index … :loop` of width 1, and Random uses seed 0.
- Delete the width case of the test.

*Read.*

### 6. should-fix: stale docstrings and docs

- **`routing/step_grid.clj:91-93` (`add-row`) and `:106-108` (`replace-row`):** they say Every laser is refused (S-4). `row-ref?` is gone, so any keyword is now accepted.
- **`routing/targets.clj:96-99` (`resolve-item`):** it says ":target in normal form, never nil". A rest passes through with `:target nil` (`rest-resolution`, `:52-53`). A new caller that keys frames by `(:target res)` would key them on nil. `frame_service.clj:166` checks `:rest?`; the docstring should say so.
- **`routing/step_grid.clj:38`:** "(08 invariant 2)" now means target-steps § 7 invariant 5. Harmless; a plan citation.
- **`AGENTS.md:29`:** routing still "holds maps and patterns". It should name target steps and Reroute (the as-built note left this to `/doc-audit`).

*Read.*

### 7. should-fix for the gate: the scorecard baseline

`:zone-params` used to measure a Reroute and an Alternate pattern resolved together. It now measures a Reroute alone (`scorecard_test.clj:427-434`). The baseline is still 4,754 (`scorecard.edn:111-119`), and the comment still describes the old pair. The integrator lowers it to what the run gives, and rewrites the comment.

Nit: no metric covers a tick with a stepping cue. Invariant 7 only pins cues without steps, so this is optional.

*Read.*

### 8. nit: a one-implementation zone-stage seam (checks 7 and 2; a plan item, owner Q2)

With only Reroute left, "is this a zone-stage effect?" has two answers:
- `reroute/zone-stage-ids` `#{:reroute}`, used at `refs.clj:62`, `show_lock.clj:68` and `grid_cell.clj:335`;
- `effects/zone-stage-effect?` (`:run-zones`), used at `frame_service.clj:69` and `:239` and `library.clj:110`.

Other one-implementation leftovers:
- `stage-words` is a one-key map (`library.clj:420-421`).
- `:reach (fn [_state params] …)` keeps a state argument nothing uses (`effects/zone.clj:24`).
- `routing.reroute` (52 lines) and `routing.zone-remap` (~70 lines) split one effect's model and stage between two namespaces.

These would merge into `routing.reroute`. That's a plan item, not part of this land.

*Read.*

### 9. nit: other hand-made readers

- **`views/components/step_grid.clj:63-70` (`beat-lines`):** it reads `:rate` and `:offset` raw, with `(number? offset)` (check 4). It doesn't throw, because `whole-long` checks for finite values, but it should read through `target-steps/rate` and `target-steps/offset`. The diff touched this function.
- **`services/frame_service.clj:341-345` (`step-clock`):** the frame service builds the steps' clock context itself (check 6, small). It could be one `target-steps` function given the window's beats, the global beats and the pulses.

*Read.*

### 10. nit: CSS and words

- **`parameter_controls.clj:292`:** `reroute-place-remove` has no CSS rule. It was a no-op on master too, because the old rule needed a `.zone-pattern-place` parent.
- **History labels:** they still say "Edit Step Grid" (`history.clj:280-296`), where the window and menu now say "Steps" (Q9). Plan § 3 kept the labels, so this is the owner's call.

*Read.*

### 11. nit: a UI check outside `ui/wait-for!`

- **Where:** `ui_test/step_grid_test.clj:373-375`, "text that sets nothing is put back".
- **What it does:** it waits for the field's text, which `commit-field` restores locally, then checks the state with a bare `is`. The event may not have landed yet.
- **Why it matters:** a regression that wrote a bad rate could still pass.
- **Fix:** add `events/flush!` or a `wait-for!` before the `is`.

The other bare `is` calls I checked (`step_grid_test.clj:95-137`) follow a `wait-for!` on the same event's result.

*Read.*

### 12. nit: plan folder hygiene

`survey-*.md` and `brief-*.md` in `plans/2026-12-15-target-steps/` are for planning rule 11 at the land.

## Copies, grouped

| What is copied | Sites | Agree? |
|---|---|---|
| has-steps predicate | frame_service:383; targets:92, 236; recording:168; subs/routing:159, 163, 192; handlers/step_grid:25; refs:159 | no (truthy / `some?` / `map?`) |
| `:rows` reader | step_grid:13; targets:56; refs:163 | no (step-grid throws on a non-seq) |
| `:rate`/`:offset` reader | target_steps:81-90 (finite, unbounded); target_steps `read-setting` (clamped); view step_grid:66-67 (raw `number?`) | no (bounds) |
| cue window title | step_grid_editor:18; reroute_editor:14 | yes (was one fn on master) |
| zone-stage membership | reroute/zone-stage-ids (3 sites); effects/zone-stage-effect? (3 sites) | yes today (one effect) |
