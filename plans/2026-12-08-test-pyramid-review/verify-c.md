# Verify C: 05 F1, F2, F4, F7

**Read at:** source 8045f8f9 (branch `test-pyramid-review/review`, HEAD 421ff73d adds plans only). *Read* = read there; *Ran* = a scratch eval outside the repo (a verbatim copy of `parse-channel-filter` in a bare `clojure -M`). No repo test run.

## Verdicts

| Finding | Verdict |
|---|---|
| F1 handlers read clock / random / machine | **confirmed-with-corrections** |
| F2 `random-uuid` in the pure dirs past 02 P4 | **confirmed-with-corrections** |
| F4 `app/load-rig` decides and acts, no direct test | **confirmed-with-corrections** |
| F7 MIDI channel filter bug | **confirmed-with-corrections** (bug real, worse than stated) |

## F1 · confirmed-with-corrections (*Read*)

Confirmed:
- `events/helpers.clj:13-20` `current-time-ms` falls back to `System/currentTimeMillis`. Exactly **21** `h/current-time-ms` call sites in `src/` (engine 1, input 1, effects 1, projector 2, timing 2, step_grid 1, files 1, recording 4, vibes 5, list 2, grid 1). 02 counted 14.
- `history.clj:89` and `:413` have their own `(or time (System/currentTimeMillis))`.
- `random-uuid`: exactly **28** lines under `src/laser_show/events/` (helpers 3, core 1 = `new-learn-id` `:710`, timeline 5, shows 6, projector 5, rekordbox_import 2, recording 2 `:109-110`, input/djlink/timing/step_grid 1 each). 02 had 27, so it grew by 1 net, not by much.
- `user.home`: `addons.clj:28`, `rekordbox_import.clj:88`. IDN toggle reads and sets the global (`menu.clj:417`, `:419`); zone toggle calls `ze/enable|disable-routing-debug!` (`:428-429`), reading current from state. `require`/`resolve` at `menu.clj:446-447`. `timing.clj:69` `ze/reset-zone-debug!` in Play. Save As → `persistent.clj:487-497` reads the date.
- `(with-redefs [random-uuid (walk/counting-uuids)])` appears exactly 9 times (history_walk 2, transport_walk 2, takes_walk 2, trigger_walk 1, recording_walk 1, recording_property 1).

Corrections:
1. **"menu-system-handlers-test has to restore them" is wrong.** No test anywhere names `toggle-idn-stream-logging`, `toggle-zone-routing-debug` or `set-idn-stream-logging!`. The toggles are **untested**, which is the cost of the globals. The P3 effect split would make them testable.
2. Context: through the pipeline `:time` is always a co-effect (`core.clj:130-132`, `:805-807`). The fallback only reads the wall clock when a handler is called directly (tests, `vibes/engine.clj:416`), and it hides a missing `:time` there. So the cost is in isolation and determinism, not production.
3. Summary says "four walks". It is 5 walk namespaces plus 1 property test.
4. Vibe walk inv 11 (`engine_fuzz_test.clj:658-659`) compares `handle-event-pipeline` output for the same state, event and time. The "excludes follow-ups" reason comes from 02 and was not re-derived here: *unverified*.

## F2 · confirmed-with-corrections (*Read*)

Confirmed: all 13 listed lines hold `random-uuid`: `recording.clj:490-491` (`start-plan`), `:1024` (`voice-clip`), `:1034` (`press-item`), `:1128`, `:1148` (`pass-takes`), `:1180` (`take-plan`), `:1183` (`refresh-ids`), `:1737`, `:1751` (`capture-plan`); `replay.clj:425` (`automation-items`), `:477` (`fx-items`); `playback.clj:108` (`start-cue`). 02's P4 lane (§10 row: chains, cue_chains, zone_maps, persistent) names none of them. `write-pass` (`:1230`) reaches them through `pass-takes` and `take-plan`. The model's 8 sites match P7a. `rekordbox_import.clj:223` `:new-key-fn` precedent: confirmed.

Corrections:
1. "`recording-spans-test` 4.2 s … the largest pure-dir namespace" is wrong. It is 4.217 s over 13 tests, the largest **timeline** namespace. `animation.safety-test` (6.25 s) is larger. `safety-as-before-test` is 3.75 s, just behind it. The ids don't cause that time, and F2 claims no saving.
2. Also outside P4's list, in `state/`: `recent_file.clj:79`. 02's `persistent.clj:291-297` has drifted to `:253`, `:435`.

## F4 · confirmed-with-corrections (*Read*)

Confirmed:
- `app.clj:141-156`: `lock!`, `read!` with `:read-only? (not locked?)`, `.lastModified`, then `:status` (`:locked` unless locked), `read-only?` (`(or (not locked?) (= :newer status))`), `:written-at (when doc modified)`, group-copy merge plus `history/backfill-baseline`, and `recovered?` (`:recovered` and not read-only).
- Only callers: `start!` `:215` and `start-test!` `:385`. No test calls it. The `:recovered` → `:rig/retry-write` decision (`after-rig-loaded!` `:188-193`) is reached by no test; `:recovered` appears only in `rig_store_test`.
- `rig_report_test`: `read-only-rig-shows-a-banner-test` 1.641 s, two starts (lock, then `:newer`), `Thread/sleep 800` at `:114`. `rig-status-line-says-saved-test` 2.214 s, two starts. Times match `combined-sorted.tsv`.
- `rig_autosave_test.clj:94` covers "read-only → no write", but only by setting `:read-only? true` by hand, so the lock → read-only decision has no unit test today.

Corrections:
1. **The proposed home doesn't work.** `state.history` requires `state.rig-file` (`history.clj:41`). So `rig-file/loaded-rig` can't call `history/backfill-baseline`: that would be a require cycle. Put the pure fn in `app.clj` as a public `loaded-rig`, or in a new ns above both (e.g. `state/rig_load.clj`). Another option: `rig-file` returns the merged state, and `app` applies the backfill.
2. Saving ~1.5 s is optimistic. The sure part is the 0.8 s sleep. `rig-status-line-says-saved-test` checks the status line, autosave and undo, which is wiring, and it needs both starts (missing file, then file present). Only its three load assertions move to the unit table. Realistic: **~0.8–1.2 s**.
3. The unit table should add `:written-at` nil when there's no doc, and the group-copy merge into `:zone-groups` with the baseline (the "not dirty" assertion at `:86`).

## F7 · confirmed-with-corrections (*Read*, *Ran*)

Confirmed:
- `midi_settings.clj:40-51` `parse-channel-filter`, and `:132-136` `:on-action` only, calling `events/dispatch!`.
- The handler (`handlers/input.clj:125-129`) goes to `midi/set-channel-filter` (`input/midi.clj:167-173`, nil → all channels, otherwise `(set channels)`).
- Downstream, `midi.clj:107-108` passes a message only if the filter is nil or `contains?` its channel. MTC is exempt (`:103-104`). That is the only reader of `:channel-filter` in `src/`.
- Ran, verbatim copy: `"1, x"` → `nil` (filter silently cleared to all channels); `"16"`, `","`, `"-1"` → `#{}`, so every non-MTC MIDI message is dropped; `"1 2"`, `"1,,2"` → `#{1 2}`; `""` → `nil`.
- No test of the parse. `settings-test/midi-channel-filter-commits-test` is 0.835 s Linux UI (0.89 and 1.03 s in other files).

Corrections:
1. It's worse than stated: `"1, 16"` → `#{1}`, so an out-of-range token is dropped silently even when others are valid. The new parse should refuse any out-of-range token (return nil = reject), not filter it.
2. With `commit-field`, nil from `:on-commit` means *reject and put the text back* (`commit_field.clj:66-71`). So blank must return the event with `:channels nil`, not nil. Spell that out.
3. "Unlike every other field in the app" is overstated: `timeline/header.clj:322-325` (take rename) also commits only on Enter.
4. Path fix for the side list: `views/components/visual_editors/custom_param_renderers.clj:417-420`. The other sites are as cited, and so is the "40 redefinitions" count (exactly 40 `events/dispatch!` redefinitions, in 14 files).
5. The filter lives in `[:backend :input :midi]`, which isn't saved, so the bug lasts one session. Severity Med stands.
