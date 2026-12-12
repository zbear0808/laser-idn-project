# Review P2 #01: engine and model (param-automation/p2-integration)

Reviewer, read-only. Diff `origin/master...HEAD` at the integration tip. Ran: kondo on the six touched src files (0/0); `clj -M:mac-arm:test` on param-curves, automation, model, timeline-handlers, effects and replay tests (221 tests, 14,463 assertions, 0 failures); two one-shot probes (`/tmp/p2probe.clj`, `/tmp/p2probe2.clj`).

## Findings, most severe first

1. **should-fix (must do before land): a stray 37 KB PNG named `on` at the repo root**, added by `6b1e7011`. It's a screenshot (421×748). Fix: `git rm on`. (Ran: `file on`.)

2. **should-fix: normal form now deletes curves depending on the global effect registry.** `model.clj:535-557` `drop-orphan-curves` treats `(nil? (effects/number-specs …))` as an orphan, and `number-specs` is nil for an effect that isn't registered. Ran a probe that requires only `timeline.model`, so no effect definitions were loaded: `normalize-timeline-cue` dropped the `:scale` curve track and its `:param` curve. After `animation.effects.points` was required, the same call kept both. `persistent.clj:313` normalizes on open and loads no effect definitions itself. Inside the app, `frame_service` loads them first, so nothing is lost today. But normal form is no longer a pure function of the data: any tool, test or future lazily loaded effect namespace would silently delete automation, and a later save would keep the loss. Fix: call it an orphan only when the effect id is missing from `track-effect-owners` or the slot is unknown. Check the spec only when `(effects/get-effect id)` is non-nil, and otherwise keep P1's inert "(effect removed)" behaviour.

3. **should-fix: the "● value" readout ignores loop wrap.** `modulator_param_control.clj` `redraw-readout!` reads `show-time/cue-beats`, which is the unwrapped `:accumulated-beats` (`show_time.clj:571`). It passes that beat to `automation/param-value-at`. The frame path wraps the beat first (`frame_service.clj:380`, `wrap-into-loop`). On a looping show the readout is wrong from the second pass on. Fix: wrap with `model/loop-of` the way the frame service does, and share one function for it. (Read.)

4. **should-fix (owner call): keyframe edits don't override.** This is the as-built deviation. With keyframes on, editing a keyframe value of an automated parameter changes nothing you can hear, because the curve wins. That is the dead control Q1 is meant to remove, and the owner's rule is that any hand edit in the timeline switches automation off. Fix: wrap `:keyframe/*` writes with an override hook. Diffing `:params` may not catch keyframe data, so diff what the keyframe edit changed. Or have the owner confirm the exemption.

5. **nit: a fader curve's points aren't in normal form, even though they are now editable.** `automation.clj` `normal-item` normalizes only `param-curve?` points, while `set-curve-points` (`model.clj:1259`) now edits `fader-curve?` items too. Ran a probe: `[[0.0 "x"] [##NaN 0.2] …]` survives normalize, and an `:add` builds on top of it. `layout/automation-points` filters out non-finite points, so on a bad file the canvas's point index doesn't match the raw index, and a move or remove hits the wrong point. The per-tick path is safe, because replay filters out non-finite points. Fix: `normal-item` should normalize `fader-curve?` points as well.

6. **nit: how drawn fader curves meet recorded ones.** An Intensity curve is added at 1.0 from beat 0 over the whole show, so live output jumps to full the moment it's added. A recorded take starts later, so it wins wherever it covers (`replay.clj:339`), and editing the drawn lane under it changes nothing you can hear. Fix: start the curve at the live fader's value, and dim the covered part of the lane. The runtime `fader-overrides` (`show_time.clj:457`) treats a drawn slot the same as a recorded one, which is fine. This isn't a safety issue: the dimmer runs before the safety stage.

7. **nit: the override misses envelopes on the children of group clips.** `every-effect` and `automated-keys` look only at top-level items, but C-4.2 plays those child envelopes. Today they only come from a hand edit.

## Checked and found fine
- **Safety:** Reroute is `:category :zone`, so it has no number specs and can't be automated or overridden. The hook only acts in `:timeline-items` and `:timeline-tracks`, and `grid-edits-never-override-test` pins that. The zone stage and `run-zone-stage` are untouched. No safety or oracle file is touched.
- **Per-frame path:** `effects.clj` only swaps a namespace, so no new allocation. The new normal-form passes run on the event thread only.
- **Undo:** the override lands in the same state as the edit. The test shows one coalesced step, and undo removes the override along with the value. Re-Enable is a single `apply-op` that returns the identical cue when nothing is off.
- **Orphans:** `track-effect-owners` walks disabled and grouped effects, and `:move-effect` stays inside one chain, so a curve survives when its effect is disabled or moved. Remove-then-paste loses the curve except through undo, the way Ableton does.
- **Deviations:** I'd accept all of them. The reversed require direction (2.0), the subscribed indicator (2.4), the `:params` diff (2.5, wider than the plan and correct), the conditional toolbar button, the `tl-auto-off-curve` colour, the Automate item re-enabling, the Y scale fixture, and the fader curve track (2.6) are all sound. The broader orphan rule in 2.1 is fine apart from finding 2.

## Remaining risk
I didn't check whether calibration-category effects with number specs can be put on a timeline chain. That would be P1 scope if so. Not run: the full suites, `TAKES_FUZZ_SEEDS=200`, and the contact sheets.

VERDICT: land after fixes (1 and 2; 3 and 4 are strongly advised)
