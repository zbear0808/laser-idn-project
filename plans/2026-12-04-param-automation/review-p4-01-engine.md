# Review P4-01: the engine (param_recording, recording, clock, render, override)

Reviewer, read-only. Tree `param-automation/p4-integration` (origin/master 21aa1690 + P4). Ran: `clj -M:mac-arm:test` on param-recording, recording, recording-walk, show-clock, frame-service, effects, recording-handlers, timeline-handlers: 333 tests, 2229 assertions, 0 failures. I also ran a probe of `pass-writes` on its own (`/tmp/p4rev01.clj`).

Checked and fine:
- §7.14 and §7.15 tables against the code.
- The per-tick path. With the arm off, `touch-step` returns the same nil. With the arm on and nothing touched, it returns the same prec, so nothing is allocated in count-in or with no pass open. `static-value` reads with `finite`, so NaN can't reach a run. The render's catch covers the touch.
- Threads. The clock thread writes only `!runtime`, and the write goes through `:recording/pass-ended`.
- Punch, loop wrap, count-in and Stop, which follow `close-pass` and `closed-runs`.
- Undo and the session state. The pass write is one labelled step, and the arm survives New and Open.
- Reroute and zone effects never record: they have no number specs, and `stage-effect-on?` refuses the show.
- No re-enable is needed after a pass: `set-envelope` and `set-curve-points` re-enable the key.

## Findings

1. **should-fix — `param_recording.clj:274-275` (`curve-track` → `run-edits` → `automation/lane-targets`). A run on a `:param` curve is cut to the curve items it overlaps.** Ran. On a curve item [0,16] with points `[[0 0] [16 1]]`, a run 14→20 writes only [14,16]: `[[0 0] [14 .875] [14 .25] [16 .375] [16 1.0]]`. Beats 16-20 are lost and the curve jumps back at 16. A run before the first item's start (item at 8, touch at 2-4) writes `[]`, nothing at all.
   - When this happens: curve items are made at the show's length when they are created (`with-curve-track`), and P3 lets you trim and move them. So a show that grew later, or a trimmed curve, drops what you played.
   - Why it matters: in Ableton the envelope covers the whole Arrangement, so a touch records wherever it lands.
   - Fix: write the parts of a run that no item covers into the governing item, or the first item, and extend it. `set-curve-points` already grows `:timeline/duration`. Or open a curve item there. Add these two rows to `pass-writes-table-test`.

2. **should-fix (an owner question, to fold into the planned history fix) — `chain/core.clj:33` together with `param_recording.clj:133`. A pass is not one undo step from the user's side, and undoing during a pass records points.** Read.
   - A recorded effect's drag still commits its own "Adjust Amount" step, so a pass is N+1 steps.
   - Undo or Redo during a running session (the walk does this) restores a snapshot. The static values change, `touch-step` sees a change with no press, and a one-point `:add` is written at the pass's end that nobody played. Toggling keyframes on also changes `static-value` and does the same.
   - Fix: decide whether hand edits of a recorded effect join the pass's step, as Live's single recording undo does. In any case, ignore value changes on a tick where the history's undo or redo stack moved.

3. **nit — `param_recording.clj:141`. A no-press edit (a typed value) made while another control's press is open takes that press's gesture id.** Read. Its touch then lasts until that press ends and writes a flat line over that span. Fix: open a touch with the gesture only when that transaction's source changed this key; otherwise use nil.

4. **nit — `param_recording.clj:136`. An aborted drag still writes what was sampled.** Read. Escape fires `abort-transaction`, which restores the baseline, but the samples stay in the run. Fix: drop the open run when its gesture was aborted, not committed. Alternatively, document the behaviour in C-4.6.

5. **nit — `recording_walk_test.clj`. The walk's touch step only reaches a track effect's `:param` curve.** Read. Invariant 16 skips any parameter with a one-point run, and no clip envelope or folder effect is walked. Add a clip-effect envelope target and check invariant 16 on envelopes too.

Remaining risks:
- The deferred issue that a pass write seals an open press (as-built) also loosens walk invariant 1 through `sealed`. Re-tighten it when that is fixed.
- The 200-seed sweep is not run here.

VERDICT: land after fixes

Report: /Users/zubair/Documents/github/laser-idn-worktrees/param-automation-p4-integration/plans/2026-12-04-param-automation/review-p4-01-engine.md
