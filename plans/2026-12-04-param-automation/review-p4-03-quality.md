# P4 review 03: structure (quality-review lens)

Tree: `param-automation/p4-integration` (origin/master 21aa1690 + param-automation/p4 at 74f9965c). Read-only. I ran `clj -M:callgraph dead`: P4 adds no dead var. Every finding below comes from reading the code.

## Findings (most severe first; none is a blocker)

1. **should-fix: one check written twice (Read).** The test "Automation Arm on, the session not stopping" appears twice: in `timeline/param_recording.clj:76-81` (`records?`) and in `timeline/recording.clj:830` (`sample-params`, both use `(true? (get-in state [:recording :settings :automation-arm?]))` and `(nil? (:stop sess))`). The two copies agree today. But one decides whether an edit records instead of overriding (C-4.3), and the other decides whether the clock samples it. If they drift, an edit is neither overridden nor recorded and the move is lost. Fix: add a public `param-recording/arm-on? [state]` and call it from both.

2. **should-fix: pass-writes re-derives readers that already exist (Read).**
   - `param_recording.clj:187-188` (`clip-of`) and `:254-257` (the `fx` and `spec` lookups) copy `automation/envelope-of` (`automation.clj:202`).
   - The track branch's spec (`:257`) copies `model/curve-param-spec` (`model.clj:106`).
   - `curve-track` (`:190-194`) copies the private `model/curve-track-of` and `every-track` (`model.clj:1311`, `:144`).
   
   Why it matters: P5's envelope commands will touch the same lookups, and four copies of the "which spec drives k" rule (with `replay.clj:372` and `layout.clj:96`) leave four places to get wrong. Fix: call `envelope-of` and `curve-param-spec`, and make `curve-track-of` public (or add `model/curve-track-id`).

3. **should-fix: a second reader of "which effects are recordable" (Read).** `show-effects` (`param_recording.clj:43-46`) walks the tracks with `automation/effects-in`. `pass-writes` and `replay/param-index` use `model/track-effect-owners`, which is the documented "effects a :param curve can drive". Both walks flatten effect groups and include disabled effects, so they agree today. If either changes, `records?` would claim an effect (no override) that `pass-writes` silently skips (`owner` nil → `spec` nil). Fix: take the track side as `(keys (model/track-effect-owners tracks))`. The clip side already matches `envelope-of`'s reach (top-level items, top-level effects).

4. **should-fix: a copy that predates P4 and that P4 extended (Read).** The render context for each run is built twice: in the clock (`services/show_clock.clj:128-135`) and in the contact sheet (`test/.../contact_sheet.clj:209-218`). P4 adds `:automation-touch` to both, and commit `671ed739` exists only to mirror it. Fix: one pure `recording/run-render-extras [state rec cell]` returning `{:pass … :automation-touch …}`, used by both.

5. **should-fix: a second sampler shape (Read).**
   - Fader samples live on the pass (`[:passes n :samples]`, closed by `close-samples`, `recording.clj:793`).
   - Parameter runs live on `[:param :runs]` and move to `:param-runs` at `close-pass` (`recording.clj:603-605`), closed by `closed-runs`. That step re-implements close-samples' rule: end at the pass end with the last value.
   - So the overlay needs `pass-runs` (`views/.../timeline/recording.clj:255-262`), a copy of `pass-samples` with a special case for the current pass.
   
   Fix now: one view helper keyed by `:samples` or `:param-runs`. Plan item: keep the open runs on the pass, as samples are, with touches still in `:param`.

6. **should-fix: a stale doc (Read).** `state/domains.clj:90` still says "Automation Arm beside ●". The arm now sits in the track list's corner (`a432f43b`). The plan's text (`00-overview.md:23`, the §-table row at `:375` naming `record-controls`) says the same and also needs updating.

7. **nit (Read):**
   - `show_clock.clj:20`: one docstring line wasn't reflowed (about 110 columns).
   - `effects.clj:193`: the `when-let` is needless; `(get (:automation-touch timing-ctx) (:id instance))` does the same.
   - `run-lanes` (`views/.../recording.clj:286-294`) is a third row → `[effect key]` reader, beside `header.clj:370` and `:512`. It could be a `layout/row-param` helper.

8. **plan item: file length (Read).** `timeline/recording.clj` grows from 1,743 to 1,770 lines. P4 rightly put the touch rules in a new namespace. The natural seam is the overlay support at `:1465-1624` (`sp-*`, `draw-passes`, `fader-spans`, `pass-spans`), which would become `timeline.recording-draw`. Its only callers are the view and the tests, so no require cycle needs breaking.

## Checks that came up clean
- **Dependency direction:** `param_recording` requires only pure namespaces plus `state.history` (`gesture-id`, a pure read, as the plan's §2 allows), never `state.core` or a handler. `chain/core.clj` (a handler) calls `param-recording/records?`, which is the allowed direction.
- **`or` defaults:** `subs/recording-settings` now merges `recording/default-settings`, so there is one default. That's good. `pass-runs`' `or` is the same fallback chain `pass-samples` uses.
- **Decide-and-act:** `touch-step` is dense but returns data. `pass-writes` returns ops. Neither does I/O.
- **Comments:** no `;` comment and no private docstring.
- **Dead code:** `callgraph dead` names nothing from P4.
- **Tests:** no `#'` reach into private vars.

## Files over 1,000 lines
`timeline/recording.clj` (1,743 → 1,770) and `subs.clj` (2,473 → 2,474; that change is the default-settings dedupe).

## Copies by what they copy
- arm-on predicate: `param_recording.clj:79` and `recording.clj:830`.
- clip, effect and spec lookup: `envelope-of` and `pass-writes`.
- track spec: `curve-param-spec`, `pass-writes:257`, `replay.clj:372`.
- curve track lookup: `model/curve-track-of` and `param_recording/curve-track`.
- recordable track effects: `track-effect-owners` and `show-effects`.
- per-run render context: `show_clock` and `contact_sheet`.
- end-of-pass close: `close-samples` and `closed-runs`.
- view pass readers: `pass-samples` and `pass-runs`.
- row → param: `header.clj:370` and `:512`, `run-lanes`.

VERDICT: land after fixes (1, 2, 6 are small; 3–5 can be fixed alongside them or tracked)
