# Review: target steps, runtime (routing, animation, services, vibes, timeline, state)

**Branch:** `target-steps/integration` at `c75a20c4`, diff `origin/master...HEAD`. **Reviewer:** runtime area. Read-only. I ran kondo on the six dirs (0 errors, 0 warnings) and one plain-Clojure probe outside the repo.

## Findings, most severe first

### 1. should-fix: a large finite `:rate` or `:offset` throws on every tick, and is no longer inside the zone stage's catch
- **Where:** `src/laser_show/routing/target_steps.clj:81-95` (`rate`, `offset`, `step-index`), called from `services/frame_service.clj:384`.
- **What's wrong:**
  - `rate` and `offset` only reject a value that isn't finite (`finite-or`), so they have no bound. `step-index` computes `(long (Math/floor …))`. That is `RT.longCast(double)`, which throws `IllegalArgumentException: Value out of range for long` when `|offset + rate·t| > 9.2e18`.
  - A hand-edited `:rate 1e300` throws on the first tick. `:rate 1e17` starts throwing after about 92 beats, so the open sweep (4 ticks) can't catch it.
  - *Ran:* in plain Clojure, `(long (Math/floor (+ 0.0 (* 1e300 1.0) 1e-9)))` throws exactly that exception.
- **Why it matters:**
  - On master, `pattern-step` ran inside `run-zone-stage`'s per-pattern try, so a bad pattern only skipped itself.
  - Now the step is worked out in `render-frames` before the stage. In the show clock, `render-cue`'s catch (`show_clock.clj:40-50`) darkens the **whole** cue, including items with their own target (invariant 3), and reports it every tick.
  - `offline_render.clj:61-70` has no per-cue catch at all, so the ILDA export fails (its effect reports "Couldn't export") and so does the contact sheet.
- **Fix:** read both with `cue-timing/finite-in`, using the ranges `settings` already declares (−8..8 and −64..64), so the tick and the toolbar share one bound. Add `{:rate 1e300}` and `{:offset 1e19}` to the open-sweep list at `test/laser_show/services/open_sweep_test.clj:203`, and a case to `a-rate-or-offset-that-isnt-a-finite-number-is-the-default-test`. *Read + Ran.*

### 2. should-fix: the press count isn't counted from the cue's start, as § 7 says
- **Where:** `target_steps.clj:123-135` (`step-t`).
- **What's wrong:**
  - For `:step-on :hit`, the step is `(get-in pulses [:hit :count])`. That is the show clock's running total since it last seeded (`animation/pulses.clj:33-40, 55`), not the presses since the cue started.
  - `:restart-on` applies only to `:clock`, so nothing can rebase a press-stepped cue.
  - Plan § 7's row says "3 HIT presses since the cue started, rate 1 → step 3". `target_steps_test.clj:48-49` claims the same, but it feeds `:count 3` directly, so it pins nothing about the cue's start.
  - The behaviour was carried over from zone patterns (`pattern-t`), and modulator Steps count the same way.
- **Why it matters:** a cue that steps on HIT starts on whatever step the clock's total HIT count lands on, not on step 0.
- **Fix:** either say "presses since the clock started" in the plan, the docstring and the test, or take away the count at the cue's start (with a test). This is an owner wording call. *Read.*

### 3. should-fix: two different checks decide whether a cue has steps
- **Runtime and static readers** count any non-nil `:target-steps` as steps:
  - `frame_service.clj:383` (`(when ts …)`);
  - `targets.clj:92` (`static-fallback`) and `:236` (`cue-refs`);
  - `recording.clj:168` (`some?`).
- **UI readers** use `map?`: `subs/routing.clj:159,163,192` and the handler's `steps-at` (`events/handlers/step_grid.clj:25-29`).
- **What happens:** a hand-edited `:target-steps "x"`, `7` or `[]` plays dark on every step (every `target-at` is a rest), counts as no audience reach and is refused for recording. Meanwhile the UI shows no steps: no "Remove steps", no ⇄ badge, the STEP row is hidden, and the chip shows a target.
- **Why it's safe but should still be fixed:** it's safe for light, because dark lights nothing. But it's one saved field with two readers, and the cue goes dark with no explanation. Picking a target does recover it (`cue_chain.clj:120` dissocs the steps).
- **Fix:** one reader, e.g. `targets/cue-steps` = `(let [ts (:target-steps cue)] (when (map? ts) ts))`, used by the frame service, `static-fallback`, `cue-refs`, `stage-effect-on?`, `reactions/listens-to` and the subs. *Read.*

### 4. nit: `target-at`'s cache thrashes above 16 cues that step at once
- **Where:** `target_steps.clj:218-229`.
- **Thread-safety is fine:**
  - It's an atom.
  - The value depends only on the `identical?` `:rows` and `:steps`, and on no rig input.
  - A race between the show clock and the offline render only adds a duplicate entry.
  - It doesn't go stale: new vectors miss, and undo's old vectors hit, correctly.
- **The problem:** entries go in at the front and a hit doesn't move an entry up. With more than 16 distinct stepping cues playing, every lookup misses, and each tick allocates `step-targets` plus a new 16-entry vector per cue. Invariant 7 only covers cues without steps, so this isn't a correctness bug.
- **Fix:** a bigger cache, or move a hit to the front. *Read.*

### 5. nit: `resolve-item`'s docstring is now wrong
`targets.clj:98` says ":target … never nil". A rest now resolves to `{:target nil :rest? true}`. Fix the docstring in the same commit. *Read.*

### 6. nit: `routing/pad_timing.clj` has no routing caller left
Only `timeline/recording.clj:192,199` uses it now, so it would sit better under `timeline/`. *Read.*

## Checked and fine
- **Rests** (`frame_service.clj:162-173`):
  - A preset that resolves to a rest draws nothing.
  - `inherited` passes a rest through a group that has no target of its own, so a child with its own target still draws (pinned by `target-steps-move-only-inheriting-items-test`).
  - A rest doesn't fall through to the column's or show's target (`rest-is-dark-not-the-column-test`).
  - Tracks with their own target win.
  - The loop window is applied before the step is read (`steps-loop-with-the-cue-test`).
- **No-steps cues:** they take the old path through `(when ts …)`. The snapshot's `:target-steps` key is added only when some cue steps, and `with-cue-step` is a private fn, so no closure is made per tick.
- **Audience** (invariant 6):
  - `targets/cue-refs` adds `steps-reach` and a stale `:target` whenever some preset draws.
  - `steps-reach` and the runtime's `step-targets` filter by the same `steps-rows` and `sequential?` checks, so the static reach equals the union of what the runtime can light.
  - `library_test/cue-steps-reach-is-audience-test` covers one step onto Crowd, an own-target item and a stale `:target`. Dropping `(target-refs (:target cue))` or the `steps-reach` arm would turn it red.
- **Refs** (`refs.clj:133-166, 249-255`): rows and steps are rewritten with the same replacements. A deleted group leaves its steps' rows, kept in row order; a rename that collides is deduplicated. `rewrite-target-steps` is in `rewrite-cue`, so it reaches both grid cues and shows.
- **Recording:** `copyable?` (`recording_takes.clj:31-33`) refuses a voice cue with steps, so the `voice-entry :target` that ignores steps (`recording.clj:129`) is never used for one. Record and Capture both refuse a show that has steps.
- **New / Open / undo:**
  - Open and New reset `[:ui :dialogs]` and history (`persistent.clj:221-226`).
  - Undo after Add Steps leaves the window saying "This cue has no steps."
  - The global `!cache` outlives New and Open. That's harmless: it's pure, keyed by identity, and holds at most 16 old vectors.
- **Reroute after the deletion:**
  - `stage-effects` and `run-zone-stage` keep their per-effect catch.
  - `routing-ctx` only has `:known?` now, and no reader of `:lasers` or `:live-style` is left.
  - Reroute's `:table` is a fixed key, so removing the modulated-choice step from `resolve-effect-params` changes nothing.
- **Safety stage:** `animation/safety.clj`, `idn/`, `events/safety_guard.clj`, `backend/` and `animation/test_pattern.clj` are not in the diff.
- **Lint:** kondo on routing, services, vibes, timeline, animation and state: 0 errors, 0 warnings (*Ran*).
- **Not covered here:** UI tests and their `wait-for!` use are the UI reviewer's area.

VERDICT: fix first (finding 1; 2 and 3 are cheap to do with it)
