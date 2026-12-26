# Review: wave 3 calibration lane, concurrency, per-frame state and the model

Read at `43071bbe` (diff from `c9fbfdb4`). No fault found in the code: no light where there should be none, no missing error, no race. The findings are about the model, plus stale errors that were there before.

## Findings

### 1. should-fix · the model's `Cause` blames a chain that never ran · Ran
`.agents/skills/verify-safety-stage/SafetyStage.tla`, `Cause(s)`: the new `FailsOn(s.chain)` counts whatever the snapshot drew.

- **Wrong:** an idle laser with a readable chain that throws (`breaks`) has reported nothing, and the code reads it as OK. `Cause` still calls it a cause, so `ErrorOnlyWithCause` (P4c) accepts an error left over there. The table's P4c row says "the snapshot whose stages last reported had one".
- **Why it matters:** the check misses a stale D12 error. I took `<<"projEffects">>` out of `Undrawn` (as if `undrawn` stopped clearing it): every invariant held at the default bounds.
- **Fix:** `\/ FailsOn(s.chain) /\ s.draw \in {"show", "showBad", "pattern"}`. The real model still holds (1,217,792 states), and the same break then goes red on P4c in 9 steps.

### 2. should-fix · `PatternWithinCeiling` can't see what the hold leaves behind · Ran
`SafetyStage.tla`, `HeldToCeiling(hot) == {}`, with no `n` in `PatternContent`.

- **Wrong:** the hold is modelled as a constant empty set, so a held pattern is never `hot` by definition. The real `hold-to-ceiling` leaves `##Inf` and `##NaN` alone and relies on the sanitizer to drop those points. The model says neither.
- **Not fully vacuous:** pattern frames with `lifts` are reached, and making the hold the identity breaks P5 in 4 steps. So it does guard against dropping the hold.
- **Why it matters:** half of D11's argument (the sanitizer drops what the hold leaves) is unchecked. A sanitizer that kept such a point would leave P5 green.
- **Fix:** `HeldToCeiling(hot) == hot \cap {"n"}`, and add `"n"` to `PatternContent`. All ten invariants hold. With the sanitizer also changed to keep a hot `n`, P5 breaks in 4 steps.

### 3. nit · `ShowSafetyThrows` is wrong for a chain that fails · Ran
`SafetyStage.tla`, `ShowSafetyThrows`: with `showBad` and a failing chain it reports `[:safety id]`, cause `"safety"`.

- **In the code:** the failed chain gives `[]`, which `fill` and `apply-safety` pass, and `report-skips!` is skipped. With `apply-safety` made to throw on any frame with points, only `[:projector-effects id]` was reported. An unknown effect does the same (older than this lane), except when `report-skips!` is what throws.
- **Effect:** none on the results. With the action corrected for a failing chain, all ten invariants hold.
- **Fix:** add `~FailsOn(snap.chain)` to `ShowSafetyThrows`, and let `ShowThroughSafety` take `showBad` when `FailsOn(snap.chain)`.

### 4. nit · a "Left out" bullet is out of date · Read
`SKILL.md:100` still lists a chain that isn't a chain (`[{:type :group :items 5}]`) as left out. It is now the `unreadable` kind. Also missing from the list: a chain that throws on some frames only. The model's chains always fail or never do; the as-built note says this, the skill doesn't.

### 5. nit, older than this lane · E-STOP keeps a fixed chain's error · Ran
`multi_engine.clj:269-296`: while the dark latch is engaged the provider returns `latched-frame` before `projector-frame`, so nothing clears the laser's errors. The latch stays on for all of E-STOP.

- **Seen:** a show with a failing chain, then the latch on and the chain emptied. The card still says "Its calibration failed, so it stays dark: …" until the latch is released and a frame is drawn.
- **Why it matters:** E-STOP is a likely moment to fix the chain. It is an error too long, never a false OK, and the unknown-effect message does the same.
- **Fix:** none needed to land. Add it to the skill's list of errors that outlive their cause.

### 6. nit, older than this lane · a stopped laser's error is never forgotten · Ran
Nothing drops `[:projector-effects id]` when an engine stops (`output_errors/forget!` is called only for `[:engine id]` and the clock's `[:run …]` keys).

- **Disabled or streaming stopped:** if the chain is fixed meanwhile, the status reads the old failure until the first new frame, then clears.
- **Removed:** the key can stay for the session. Nothing shows it, since the status asks by id, but `failing?` stays true, so every laser's frames do the slower error checks. A failing chain's `[:effect instance]` keys stay the same way, even after the chain is emptied.
- **Fix, later:** forget the laser's keys when its engine leaves the registry. That is `output_runtime.clj`, which this lane doesn't own.

### 7. nit, older than this lane · a chain whose `:items` is a number reads as a safety-zone error · Ran
`multi_engine.clj:133`: `(seq items)` is outside `run-chain`'s `try`, so `:items 5` throws into `guard-safety`. The laser is dark with "Safety error: output off", not the calibration's sentence. Moving the `seq` inside the `try` would give the right one.

## Checked, nothing wrong

- **Live edits (Ran):** four threads, one per laser, drew from a snapshot replaced constantly with random zones, chains (working, failing, unreadable, unknown, lifting) and patterns. In 267,894 frames: nothing lit that should be dark, no dark laser without its error, no stale error after a drawn frame, no pattern channel above 0.5.
- **Two lasers sharing a chain (Ran):** 32,000 frames drawn by four threads over shared chain objects matched the same frames drawn one at a time, bit for bit. The setup cache is keyed by instance identity and holds parameters only; kernels are made per call; the context caches are per thread.
- **One state per frame (Read):** zone, chain and brightness all come from the one snapshot, so an edit inside a tick can't mix two states.
- **`vreset!` of `calibrated` (Ran):** the volatile is local to one call on one thread. A failed chain leaves `[]`, recounted as 0 points and `:dark? true`; `smooth` keeps the previous averages, so no infinity gets in.
- **The hold (Read):** it copies before writing and gives back the same frame when nothing is above, so no shared array is written.
- **Error order (Read):** the calibration's error is reported before `[:safety id]` is cleared, and a failure that lasts is never cleared between frames, so a status poll can't catch an OK in between.
- **Rename (Read):** keys use the laser's id, a random UUID, not its name.
- **Removed while its engine still draws (Ran):** the next tick without the laser clears its error.

## The model

| Run | Result |
|---|---|
| Clean, the default bounds | exit 0, 1,217,792 states, all ten as recorded, no covered code changed since the sync |
| Two edits | exit 0, 18,286,256 states, all ten as recorded |
| The model at `12e21af3`, before the fix | P2c and P5 break in 4 steps, traces d1382e60 and 9c1c0281, as the table says |
| `Calibrate` passes a failed chain | P2c breaks |
| The pattern's outline stays lit on a failure | P2c breaks |
| The failure isn't reported | P4a and P4b break |

- `DarkWhenCalibrationFails` is the right promise and isn't vacuous: it breaks on the show's path and on the pattern's path separately.
- `PatternWithinCeiling` is the right promise, with finding 2's gap.
- The step table's line numbers match the code. `replay.clj` prints what the skill says for FS1 to FS7.
- Also run: `laser-show.backend.calibration-dark-test`, 10 tests, 117 assertions, green.

## Verdict

**LAND AFTER FIXES**: findings 1 and 2, three lines of the model. The code can land as it is.
