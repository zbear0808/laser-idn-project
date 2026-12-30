# As built: lane `holds` (1.4, 1.12, 1.3, 1.11)

**Status:** Built, not merged (2026-12-30)   **Branch:** `tech-debt-sweep/holds`, from `b5e9232e4`

Every row of the § 7 tables for 1.3, 1.4 and 1.12 is met, with no new hold table.

| Item | Commit | What it does now |
|---|---|---|
| 1.4 | `6ca136ff2` | The press records `:switched?` when the cell was off; a release without it does nothing. `fx-owners` (Undo) and Save read the same flag |
| 1.12 | `5bc94bd52` | A hold names the run it plays. A held press that starts the cue again passes the new run to the holds there were (`triggers/holds.clj`); a release or the hold limit ends the cue only when none is left |
| 1.3 | `063195af2` | `:chain/set-items` on an effects cell and the bank's add are run, and the cells' Reroutes compared, stored and running |
| 1.11 | `2d2f7e959` | `rtc/assign` counts a refused show that follows timecode where it stays, so the preview, the offset list and Apply agree. `enforce-ts6` and its rollback are gone |

## 1.12 in detail

- **What counts as a hold:** a While-held key or grid pad, and HIT, ACCENT or FLASH while down, each only for the run that plays now. A click that starts the cue again is no hold: a key held since before it doesn't keep the cue on, which matches the hold limit's rule.
- **Two keys on HIT, ACCENT or FLASH:** the first release does nothing. A new press of a role nobody holds forgets older keys of it, so a key whose release was lost can't keep the next press on.
- **Dark:** BLACKOUT, E-STOP and an edit that takes a cue away from the audience stop the voice whatever a key holds (`cut-voice`). Stop is untouched. Tested with keys and HIT down, and through every release after.
- **Changed test:** `triggers_test`'s "held twice, emptied, let go twice" pinned the old rule. The last release ends the cue now, not the first.

**Behaviour to know about**
- A key whose release was lost keeps its cue on after a second key lets go, until the hold limit (60 s by default) ends it. Before, the second key's release ended it.
- A solo FLASH no longer steps a HIT's cue aside while a key also holds that cue, as it never did for a cue held by a key alone.

**Not covered; none is in the table**
- A Perform pad and a key on the same role: the last press owns it, as before. The pad press leaves no activation, so nothing knows it is still down.
- HIT and FLASH down on the same cue: FLASH's release still ends it.
- Two While-held keys on one *show*, or on one effect cell: the first release still ends it.
- Two keys on VIBE: unchanged on purpose, as its release is the action.

## Deviations

- Two files outside the lane: the `:activations` doc in `state/domains.clj`, and `state/history_test.clj`, whose owners row needed the flag.
- 1.11 is in `rekordbox/timecode.clj`, not `apply.clj`: `assign` already does the overlap check, so `apply.clj` didn't change. Its old test replaced `rtc/assign` to reach the second check; the real case replaces it.
- No warm JVM, per § 8. Runs used a copy of the tree under `/tmp/tech-debt-sweep/`, so edits could go on while they waited for the slot.
- The docstring limit (`comments-test`) is red at `6ca136ff2` alone and green from `2d2f7e959`.

## Tests

- **Red first:** 1.4, 4 assertions of `a-held-key-switches-off-only-the-cell-its-press-switched-on-test`, plus history's owners row. 1.12, 13 of its 17 rows, each at two HIT lengths, and the walk. 1.3, the 7 refused rows. 1.11, `apply-refuses-overlap-test` and `refuses-overlap-test`.
- **Green on the final tree:** 21 unit namespaces (265 tests, 3,235 assertions), among them the trigger, vibe engine, transport and history walks, `dark-contract-test` and `comments-test`; headless UI `keyboard-trigger-test`, `rekordbox-import-test` and `perform-test` (51 tests). The recording walk, spans, property and handler namespaces too (53 tests). kondo on `src test`: 0 errors, 0 warnings. No type-hinted directory was touched.
- **The trigger walk** has a new check, I-8: a release ends no cue another key or held role still holds. ACCENT is on two keys there, and HIT and ACCENT share cues with While-held keys. Seeds 1 to 12 pass.

## For the integrator to sweep, at 200 seeds

| Walk | Command prefix |
|---|---|
| `events.trigger-walk-test` (the one that matters most) | `TRIGGER_FUZZ_SEEDS=200` |
| `vibes.engine-fuzz-test` | `VIBE_FUZZ_SEEDS=200` |
| `timeline.recording-walk-test`, as a HIT voice can now take a key's run | `RECORD_FUZZ_SEEDS=200` |
| `state.history-walk-test`, for the Undo owners | `UNDO_FUZZ_SEEDS=200` |
