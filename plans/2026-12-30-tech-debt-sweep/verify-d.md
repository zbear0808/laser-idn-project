# Verify D · 07 F1, 11 #2, 05 #1, 04 F1

Checked at `120e3daba` (the branch adds only plan files after it). *Ran* means headless probes outside the repo that called the real handlers and functions, with the rig, settings and add-ons paths in a temp folder. No test suite was run. Paths are under `src/laser_show/`.

| Finding | Verdict | Severity given | Mine |
|---|---|---|---|
| 07 F1 IDN is a special case | confirmed but overstated | High | Med for the two shapes; Low to Med for the form bugs |
| 11 #2 log limit defeated | confirmed but overstated | Med | Low |
| 05 #1 old point count | confirmed | Med | Med |
| 04 F1 settings.edn | (a), (b) confirmed; the whole is overstated | Med | (b) Med, (a) Low, (c) already accepted |

## 07 F1 · IDN is a special case, not a driver

**Verdict: confirmed but overstated. Med.** *Ran* (the form), *Read* (the rest).

**The form bugs are real.** `:projectors/submit-manual-form` through the event pipeline:

| Typed | IDN | LSPS |
|---|---|---|
| Port `72x`, `99999`, `0` or blank | laser added on 7255, no notice | `99999` adds nothing |
| Host `" 10.0.0.5 "` | host, name and stable id all keep the spaces; `InetAddress/getByName` throws `UnknownHostException` | trimmed |

- The port falls back in `manual-port` (`events/handlers/projector.clj:347`) and `make-projector-config` (`:64`). The host is only tested for blank (`:355`).
- **Output number:** neither `idn-cells` has a Service field (`views/dialogs/add_projector_manual.clj:33`, `views/tabs/projectors.clj:43`), so a hand-added laser has `:service-id nil`, which is sent as 0.

**What the finding gets wrong:**
- **There was a decision.** It says it looked for one and found only `docs/OUTPUT_DRIVERS.md` §1.14. OD-3 of the deleted output-drivers plan says "IDN keeps `:host :port :service-id :output-config` at the top level", and its §10 rejects the move "for no user gain" (`git show e566a3175^:plans/2026-11-19-output-drivers/00-overview.md`). OD-3's main reason, no migration of saved shows, lapsed on 2026-12-09. So the change is allowed, but the owner should be told that it reverses OD-3.
- **The bad host isn't silent.** Add starts an address check (`h/with-checks`), and the card's text for this error is "Can't find … on the network: check its name, or use its IP address" (`status/words.clj:231`).
- **The bad port is mild.** 7255 is IDN's standard port and the new card shows it. Settings already trims the host and checks the port; only Add Manual doesn't.
- **"41 lines in 15 files"** depends on the pattern. Mine gives 57 lines in 16 files, some of them event names or strings. The scale is right.

**Severity:** no light, lost work or stopped show. I found no evidence that it slows most changes in the area, and the finding gives none.

**The fix:**
- **The small first step is right, and should be done alone.** `driver/coerce-config` with IDN's declared fields gave `{:host "10.0.0.5" :service-id 2}` with "Port must be 1–65535", and a blank port gave 7255. The handler (`manual-form-add`) and the sub (`add-manual-form`, `subs/projectors.clj:157`) must both use it, or Add stays enabled on a bad port. Keep the broadcast warning.
- **Tests that pin today's form:** `add-manual-idn-unchanged-test` (`:service-id nil`), `idn-fields-unchanged-test` and `setup_dialogs_test` (field ids). Keeping the ids and adding a Service cell changes the fewest. The bad-port and spaces rows belong in `projector_handlers_test`.
- **The full move (L) is at the root cause** but is optional tidying. Its risk is `match-discovered`, which keeps a laser's calibration and safety zone. It also touches `driver/frame-limit`, which sets the point limit the engine cuts frames to (`backend/streaming_engine.clj:136`). It needs its own plan.

## 11 #2 · The log limit is defeated when two steps share a key

**Verdict: confirmed but overstated. Low.** *Ran*.

| Probe | WARN with stack | "recovered" | Key left failing |
|---|---|---|---|
| `plan-iteration` throws, 5 `step!` calls | 5 | 5 | none |
| the stats job throws, 120 ticks (2 s of show time) | 8 | 8 | none |
| the same, reported under a key nothing clears | 1 | 0 | the new key |

The code is as described: `services/show_clock.clj:356` then `:367`; `:147` then `:164`.

**Why Low:** neither throw is known to happen. `plan-iteration` is a small pure function, and the stats job only summarises the profiler's own rings. If `plan-iteration` did keep throwing, no tick would run and the lasers would go dark, so the log would be the lesser problem. The stats case writes about 4 stacks a second (`frame-stats-interval-ms` is 250), not 60. The cost is a harder diagnosis.

**The fix, step 1, needs more care than the finding says:**
- **Stats:** a key of its own isn't enough. The job's result is read about 4 times a second, but `stats-step` returns normally on every tick between. An `ok!` at the end of its `try` would clear the new key each time and bring the flood back. Call `ok!` only on the branch where `done?` and `.get` returned.
- **Clock:** "call `ok!` only when `plan-iteration` returned" leaves the same fault. A `tick!` that threw is cleared by the next iteration that only waits for E-STOP. Call `ok!` only after `tick!` returned.
- **Tests:** no test calls `step!` or `plan-iteration`. Two rows in `show_clock_test.clj` would hold it. `open_sweep_test.clj:34` lists the darkening keys; a stats key doesn't darken, so it stays out.

**Steps 2 to 4** (a `guarded` helper, the move to `common/`, dropping dead keys) are separate tidying. The router, truncation, recovery and clock-widget throttles are as the table says, and work. The gamepad loop does log an ERROR each second while it fails. I didn't measure the cost of `failing?` staying true; the finding doesn't either.

## 05 #1 · Effects after Warp, Clip or Decimate use the old point count

**Verdict: confirmed. Med.** *Ran*.

A 13-point square and a 128-point circle, `apply-effect-chain`, Intensity on Point Index 0 to 1:

| Chain | Points | One chain | Two chains |
|---|---|---|---|
| Warp, Intensity | 49 | 37 points at 1.0 | 1 point at 1.0 |
| Warp, Trace Fade | 49 | 11 lit | 44 lit |
| Decimate, Intensity | 50 | ends at 0.386 | ends at 1.0 |
| Clip, Intensity | 17 | differs | as expected |
| Grid Warp, Corner Pin on Point Index, through `multi_engine`'s `run-chain` | 49 | differs from two chains, and counts as clean | – |

My Warp handle differs from the finding's, hence 49 points and not 69.

- **A laser's calibration can meet it:** its parameter menu removes only the `:pulse` modulators (`views/components/modulator_param_control.clj:53`).
- **Shipped content barely shows it.** Four shipped chains have a point-index effect after a Warp or Clip: one each in the default show, `sheets-1`, `cones-1` and `fans-of-beams-1`. At the one beat I drew, `cones-1` had 2 of 131 points in the wrong colour, and the two Warp chains had none (their 202-point line gained no points). The `fans-of-beams-1` cue uses an ILDA file the probe didn't load. Sparse shapes suffer most.
- **Known for Decimate:** its docstring says so (`animation/effects/points.clj:4-5`). Nothing says it for Warp or Clip.
- **"The right picture from the effects grid"** holds for a Warp on the cue and an Intensity in the grid. Effects that reach the grid's own chain together share one count and are wrong too (*Read*).

### Which safety-stage functions the finding's fix touches

By AGENTS.md's list, in `animation/effects.clj`:

| Function | On the list? | Touched by "build up to a frame-op, run, build the rest"? |
|---|---|---|
| `chain-run`'s `:clean?` | yes | **Yes.** The private `run-chain` (`:531`) works it out in `facts`, and that is the function to be rewritten |
| `make-effect-stage` | yes | Called, not edited |
| `run-chain`, `chain-failed`, `calibrate`, `apply-projector-effects`, `unknown-in` in `backend/multi_engine.clj` | yes | No. This `run-chain` shares only its name |
| `effect-stages`, `unknown-in?`, `run-stages`, `chain-stages`, `apply-pairs-one-by-one` | no | Some |

So it touches **one listed item: `chain-run`'s `:clean?`**. That brings the model check, the several reviews and the cost figures AGENTS.md asks of any safety-stage change. It is not on the "needs the owner's yes" list as such: no limit, expected value or stage moves, and the safety zone still runs last.

### A fix outside them exists

**Change only `effect-stages` (`:443`) and `run-stages` (`:482`).** `effect-stages` puts on each stage the count it was made for and a function that calls `make-effect-stage` again for another count. `run-stages` knows the frame's real count before each stage or run of kernels, and remakes a stage whose count differs. If the remake fails, it throws, and the existing fallback handles it.

I ran this by replacing the two private vars in the probe:

| Check | Result |
|---|---|
| Every chain in the table above | equal to the separate-chains result, calibration included |
| An effect that can't be made for the new count | `:clean?` false, the effect named in `:failed`, and `multi_engine` returns `ChainFailed` (dark) |
| An unknown effect after a Warp | `[]`, before anything runs |

`run-chain`, `chain-run`, `make-effect-stage` and `apply-pairs-one-by-one` stay as they are. The fallback also gets the right count, which removes the risk the finding names.

**Limits:**
- **It is outside the list by function name, not by effect.** A calibration chain runs through it, so some lasers' calibrated picture changes (to the right one), and a remake that fails darkens the laser. Tell the owner, and have a reviewer read the dark path.
- **Cost, *unverified*:** a chain whose count changed makes its later stages twice a tick. Remaking only effects that read the count would cut that. It needs the allocation scorecard.
- **Tests:** I ran none against it. `effects_bits_test`, `effects_pin_test`, `chain_cache_walk_test`, `calibration_dark_test` and the sent-frames golden should hold it. Add rows for a count-changing effect before a counting one, one of them in `calibration_dark_test`.
- Decimate's docstring line goes with the fix. Warp's own recount (`animation/effects/shape.clj:225`) must stay.

## 04 F1 · settings.edn without the rig file's rules

**Verdict: (a) and (b) confirmed; overstated as one Med finding.** *Ran* (a, b), *Read* (c, d).

**(b) A second window's exit overwrites the first one's settings. Med.** Window A saved OSC port 9555. B, opened earlier with its rig read-only, then handled `:file/exit`: its effects were `:settings/write` and `:system/exit`, and the file was back at 9000.
- **Exit isn't the only way.** Changing the CDJ latency in B also wrote B's whole document, with port 9000.
- It needs two windows and a setting changed in A after B opened. The loss is silent, and the settings are the MIDI, OSC, CDJ, Link and timecode ones. The locked-window banner speaks only of the rig.

**(a) The problem row stays. Low.** After a failed write and then a good one (the file held 9124), the `[:settings]` row and `[:settings-file :error]` were both still there. The user can dismiss the row (`:problems/dismiss`), so the cost is a false "1 problem". The settings plan's as-built note already recorded that a good write never clears the error.

**(c) The disk sync on the event thread was accepted**, which the finding doesn't say: "A Settings click is rare … one fsync of under 1 KB per Settings change" (`git show b6880ba5a^:plans/2026-12-13-machine-settings/01-contract.md`). The same plan's §9 says the rig's lock, backup and writer are things "settings don't need". It doesn't discuss two windows, so (b) is an oversight, not a decision.

**(d)** is true and harmless.

**The fix is bigger than the bugs need.** Two small changes cover (a) and (b), with no new `machine_file.clj` and no change to Exit's order:
1. **(b), S:** `settings-autosave/write-request` (`events/handlers/settings_autosave.clj:12`) returns nil when `[:rig-file :read-only?]` is true. Autosave and Exit both go through it. A second window then loses its own settings changes, so the banner's text must say so. Merging only the changed keys into the file as it is now would avoid that, at more cost.
2. **(a), S:** on success, `effect-settings-write` (`events/core.clj:192`) sends NEW `:settings/written`, which clears the error and calls `h/resolve-problem [:settings]`. Send it only while `[:settings-file :error]` is set, so ordinary writes add no event.

**Tests:** (a) extend `write-failure-shows-a-notice-test` to fix the path in the same state; today it starts from a fresh one, as the finding says. (b) add a read-only row beside `exit-writes-the-window-size-test` (`controller_setup_test.clj:274`), whose state has no read-only rig and so stays green.

The shared debounced writer stands on its own as tidying (04 F7, 11 #4). Neither bug should wait for it.
