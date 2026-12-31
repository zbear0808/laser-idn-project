# Review: light and safety, the whole branch

**Read at:** `47950b0ad`, against merge-base `a80a38161`. One finding, in the tests. I found nothing in the code that lets light reach somewhere new, keeps it on after BLACKOUT, E-STOP or Stop, or hides a failure.

## Finding

### 1. No test notices if a held key keeps a cue lit through an audience edit or BLACKOUT · should-fix · *Ran*

`src/laser_show/vibes/engine.clj:598` (`refresh-audience`), `:404` and `:406` (`blackout`), `:394` (`go-estop`); the test is `test/laser_show/events/handlers/triggers_test.clj:555`.

Since 1.12, `stop-voice` leaves a cue on while a While-held key holds it. Those three places must therefore call `cut-voice`, and today they do. In a copy of the tree I changed all four uses (lines 394, 404, 406, 598) back to `stop-voice`. `triggers-test`, `vibes-test`, `engine-test`, `engine-fuzz-test`, `trigger-walk-test`, `dark-contract-test` and `show-clock-test` still passed (221 tests, 0 failures).

A probe with key A and HIT both down on one cue shows what the change does:

| Then | This branch | With `stop-voice` |
|---|---|---|
| the vibe stops allowing the audience, and the cue reaches it | cue off | **cue stays lit** |
| BLACKOUT | dark, cue gone | dark, cue kept |
| BLACKOUT, then Play | cue stays off | **cue lights again** |
| E-STOP, then Play | dark | dark (`let-go-all` covers it) |

The probe stubbed `library/playable-cells` to refuse the cue once the vibe stopped allowing the audience.

`as-built-holds.md` ("Dark") says these cases are tested with keys and HIT down. The BLACKOUT, E-STOP and Stop rows in `a-cue-plays-until-every-hold-on-it-is-let-go-test` count a cue as lit only while `:playing?` is true. BLACKOUT sets that false whatever happens to the cue, so the rows pass either way. No row makes the audience edit.

**Fix:** two rows in that test, no new `deftest`:
- A down, HIT down, then an edit that takes the cue from the audience: off. This catches `refresh-audience`.
- A down, HIT down, BLACKOUT, `:transport/play`: the cue isn't playing. This catches `blackout`.

E-STOP needs no row.

## What I checked

**Safety stage: unchanged.** *Read*
- Nothing under `backend/`, `idn/`, `output/`, `routing/` or `dmx/` changed, nor did `safety.clj`, `test_pattern.clj`, `effects.clj`, `safety_guard.clj` or `latching.clj`. In `animation/` only `item_tree.clj` changed; in `services/`, only `show_clock.clj`.
- `8e067cc60` is the only change to a safety test. It fails on the case the walk found even when a replay passes. No limit, tolerance, seed or trial count changed, and it carries the trailer.

**Test helpers: none weaker.** *Read*
- Fake DAC: only its port changed (20000 to 29999, checked free first). Its rule checks are the same.
- Output walk: the port is added to its messages. No check, step or fault changed.
- `show_lock_test`: rows added, none changed. `dark_contract_test`: not touched.
- Trigger walk: a new check (I-8). It leaves `:switched?` out of one comparison, and `vibes_test` covers that flag.
- CI's OS-specific step picks its tests by tag now. Both namespaces it used to name carry the tag.

**Show clock.** *Read*
- `[:show-clock]` clears only after a tick that worked. Before, a failed plan was cleared in the same step.
- The frame stats have their own key, cleared only when a result arrives. Before, the status step cleared their failure on the same tick.
- Nothing that was reported has stopped being reported.

**Holds.** *Read, and the probe above*
- BLACKOUT, E-STOP and Stop with keys, HIT or FLASH down: dark at once, and no release lights anything.
- A key whose release was lost keeps its cue on for at most the hold limit from its own press; passing the run on doesn't restart that clock.
- A source that goes away still lets go of its own holds.

**Master, While-held.** *Read*
- On by a click: the release leaves it on, so nothing gets brighter. Save, Undo and a retired source read the same flag. `vibes_test` covers a Master that is on.
- Off: on while held, then off, as before.

**Corner Pin and Grid Warp calibration.** *Read*
- The canvases change only how pixels map to values. Points are still clamped to the same bounds, and dragging the whole shape now stops at the edge instead of squashing it.
- Calibration still runs before the safety zone. The zone's own canvas uses no arrow keys, so the new Undo grouping doesn't reach it.

**The rest.** *Read*
- SHOW LOCK only refuses more. A laser added by hand still starts switched off.
- A second window no longer saves settings, and its banner says so. If the lock file can't be made, the window still counts as the writer and saves.

**Tests run on this tree.** *Ran:* `dark-contract`, `test-pattern-ceiling`, `trigger-walk`, `show-lock`, `engine-fuzz`, `fake-dac` and `safety-guard`: 63 tests, 1,444 assertions, 0 failures. I ran no UI tests and no sweeps.

VERDICT: land after fixes
