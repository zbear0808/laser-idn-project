# Verify 4: handlers (04 § 2), views (07 § 2), 03 F2 to F10

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

*Ran* = I broke `src/` in `/tmp/test-audit/v4` and read which tests went red. Three break runs (339, 91 and 188 tests) and one run of my proposed rows on unbroken `src/` (208 tests). *Read* = by reading. A break marked "theirs" is the report's own, not repeated. "Row (theirs)" is one the report already asks for; "row (new)" is mine.

## 1. Table

### Report 04

| Id | Test | Verdict | How |
|---|---|---|---|
| 1 | `examples_test`, one shared read | confirmed; **9 s**, or 11 s if `every-example-ships-…` shares it too | theirs (03 F2), *Read* |
| 2 | `ipv6-scan-…` and `reopened` | confirmed | *Read* |
| 2 | `toggle-zone-group-test` | confirmed with row (theirs): a custom group taken out from between two others, in `box-and-row-…` | *Read* |
| 2 | `update-driver-config-is-undoable-test` | confirmed: `undo-of-a-host-edit-requests-a-sync-test` has the undo half | *Read* |
| 2 | `add-manual-with-valid-host`, `add-manual-closes-…`, `scan-shows-a-notice-…`, `new-projectors-have-…`, the `:nope` lines, `add-effect` params, "a taken id" | confirmed | *Read* |
| 2 | `scan-rate-is-clamped-test` | confirmed. "The other updates still apply" is held nowhere else, but the only sender (`tabs/projectors.clj:251`) sends the rate alone | *Ran* |
| 2 | `manual-driver-projector-stable-id-test` | confirmed with row (theirs): the "settled apart" case in `rig-test` | *Read* |
| 2 | `remove-projector-stops-its-engine-test` | confirmed with row (theirs): Remove in `fingerprint-change-…`. The row passes on HEAD | *Ran* |
| 3 | `effect-only-pin-gets-a-retarget-choice-test` | **confirmed with a row first** (new) | *Ran* |
| 3 | `repin-reroutes-…`, `effect-only-group-use-…`, shrunk | confirmed | *Read* |
| 4 | `create-new-test`, `save-edit-test` | confirmed with rows (theirs). The selected group, which 04 doesn't mention, is held by `create-new-ids-are-unique-test` :410 | *Ran* |
| 4 | `add-test`, `unknown-event-test` | confirmed. A stale name on Add isn't caught by `add-test` today either | *Ran* |
| 5 | `reads-each-source-kind-test` | **confirmed with a row first** (new) | *Ran* |
| 5 | `apply-refuses-overlap-test`, second half | confirmed only with its replacement (theirs), seen red without `enforce-ts6` | *Ran* |
| 5 | the other five | confirmed | *Read* |
| 6 | `last-virtual-member-…`, `restored-member-definition-…` | confirmed. That a virtual projector counts as a member is `rig-file-test/group-copy-keeps-groups-with-lasers-test`'s | *Read* |
| 7 | `set-track-muted-test` | confirmed with row (theirs): unmute, in `undo-does-not-unmute-test` | *Read* |
| 7 | the rest | confirmed. The solo lines of 04 § 3 pass on HEAD | *Ran* for solo, else *Read* |
| 8 | all four | confirmed: `edit-that-overlaps-…` has which show goes off, `timecode-sync-examples-test` the plural words | *Ran* for `unlocking-tempo-…`, else *Read* |
| 9 | `imported-clip-lands-in-the-cue-test` | confirmed: with only `:file` sent it stays green, so its other params are the preset's defaults | *Ran* |
| 9 | the rest | confirmed | *Read* |

### Report 07

| Id | Test | Verdict | How |
|---|---|---|---|
| F1 | the UI gallery | **milder**: what is lost is more than the report says | *Read* |
| F2 | `status_bar_test` half | confirmed | *Read* |
| F2 | `preview_test` half | **milder**: drop the loop, keep one check | *Read* |
| F3 | renderer wiring | confirmed | theirs, *Read* |
| F4 | Enabled box | confirmed as one table | *Read* |
| F5 | `status_dot_test` | confirmed. `ui_test/streaming_status_test.clj:144` has the dot's id, and its grey, green and red | *Read* |
| F6 | `a-failed-stop-logs-…` | **milder**: a table, not a cut | *Ran* |
| F6 | `start-line-…`, first row of `start-failure-text-test` | confirmed | *Read* |
| F7 | `playing-cues-sub-test` | confirmed | *Ran* |
| F8 | `point-gestures-test` :299-300 | **confirmed with a row first** (new) | *Ran* |
| F8 | the rest | confirmed. :240-241 (a track row's background selects time), which the report doesn't mention, is in `canvas_input_test.clj:154` | *Read* |
| F9 | Record menu's learn items | confirmed. `learn-menu-items-test` has no waiting learn, but `grid_tab_test.clj:134` does | *Ran* |
| F10, F11, F13 to F17 | | confirmed | theirs, *Read* |
| F12 | `cue-warning-sub-test` | confirmed with row (theirs). The cell's own lookup is held by `cue_load_desc_test.clj:61` | *Ran* |

### Report 03

| Id | Test | Verdict | How |
|---|---|---|---|
| F2 | `examples_test` | confirmed; the same cut as 04's 1 | theirs |
| F3 | `a-copied-effect-keeps-its-keyframes-test` | **confirmed with a row first**, in another place than proposed (new) | *Ran* |
| F4 | `each-track-is-one-place-test`, `reroute-sends-…` | confirmed. Write the kept line as "no track **or clip** targets `:crowd`" | *Read* |
| F5 | `built-in-show-plays-test` | confirmed: `bare-list-opens-and-plays-test` uses the same table and double-click | *Read* |
| F6 | the show lock, :68-73 | **refuted** | *Read* |
| F6 | one of :36 and :37 | confirmed | theirs |
| F7 | the property | confirmed | theirs |
| F8 | `warm_up_test` :157-161 | confirmed: `output-wanted?` ignored turned both files red | *Ran* |
| F9 | joins counted | confirmed: joined pair by pair, the scorecard fails on `:tick-layers` (+71 %), `:tick-show-plain` (+19 %) and two more | *Ran* |
| F10 | an event that can't be made | confirmed | *Read* |

## 2. Refuted, milder, and rows first

**Refuted: 03 F6, the show lock lines (6).** 03 would move `:lead-test/use` and `-use-default` into `structure-edits`, if its "a real edit" check can take a computer setting. It can't: `show_lock_test.clj:288` compares `history/extract-document-state`, and this setting is no part of the document (`lead_test_handlers_test.clj:60` says it isn't even unsaved). The lines are the only check of `show_lock.clj:52`. They stay.

**Milder: 07 F1, the gallery.** The report says only a broken gallery would go unnoticed. But CI runs it with `:dev-validate` (`build-and-test.yml:262`), which checks every render against cljfx.dev's specs. Only the Settings tab, the inspector and the wiring tests also run that way. So it is the one run that validates the description of every dialog and most tabs. Every dialog is also opened by some UI test, without validation. The owner should decide with that in view: drop it, or move it to `nightly.yml`.

**Milder: 07 F2, `preview_test.clj:99`.** Nothing else mentions `preview-frame-stats`. Without this test the label can fall out of the header with no test red. Drop the dev-mode loop and the layout selector (`ui_test/preview_test.clj:29` uses it), and keep one `is` for the label: about 5 of 11 lines stay.

**Milder: 07 F6, `app_logs_test.clj:43`.** The report calls the harm "a log line without its trace". These catches also keep `app/stop!` going. If `drain!` throws at `app.clj:354`, all that follows is skipped: the kill latch's release, the devices, the rig file's last write and its lock, and `exit!` never reaches `exit-jvm!`. *Ran*: with the catch taken out only this test went red, and no other test makes these calls throw. Make the three blocks one table of three rows, about 8 lines saved instead of 18.

**Row first: 04 § 2.3, `effect-only-pin-…`.** *Ran*: with the effect cells left out of the count in Remove and in Forget (`projector.clj:568`, `rig.clj:261`), only this test went red. A user would remove a laser that a Reroute in an effect cell names, and not be asked where the reference goes. The tests that stay have a show, or a cue, and no effect cell. **Row:** in `a-show-pinned-to-the-laser-counts-test`, add an effect cell with a Reroute to the laser. The question then says "1 effect cell and 1 show refer to it." and the notice "references in 1 effect cell and 1 show now name Left" (passes on HEAD). Forget has its own copy of the count, so give the pinned part of `forget-is-z0s-remove-test` an effect cell too.

**Row first: 04 § 2.5, `reads-each-source-kind-test`.** *Ran*: with OneLibrary read even when the stick has none, every `export.pdb` stick gets a false warning, and only :47 went red. **Row:** `(is (nil? (:warnings lib)))` in `with-analysis-fills-playlist-tracks-test`.

**Row first: 07 F8, `point-gestures-test` :299-300.** The report says Ableton's test has it. That one clicks exactly on a beat (x = 200), this one between beats (x = 196). *Ran*: a click on the line that adds its point unsnapped turned only :300 red. **Row:** in `ableton-breakpoint-gestures-test`, click at `[196 (env-y 0.6175)]` and expect `[1.75 0.615625]`, as HEAD gives there.

**Row first: 03 F3, the copied effect.** The report folds the keyframes into `system-text-round-trip-test`, which never goes through a list copy or paste. *Ran*: with `deep-copy-items` dropping `:keyframe-modulator`, only the test that goes went red. `deep-copy-item-test` compares the effect's id and params, and `paste-regenerates-ids-…` only ids. **Row:** in `deep-copy-item-test`, an effect with a keyframe map is equal to its copy but for `:id`. Do the same for `deep-copy-items`, which list copy calls, and keep the round-trip row too.

## 3. Corrected totals

| Report | Tests | Net lines | CI seconds |
|---|---|---|---|
| 04 § 2 | 32 | about 485 (was 490) | about 9 to 11, nearly all from `examples_test` |
| 07 § 2 without F1 | 19 by my count (the report says "about ten" and a file) | about 370 (was 390) | under 1 |
| 03 F2 to F10 | 3 | about 63 (was about 72) | 1.8 (`examples_test` is counted above) |
| **Together** | **54** | **about 920** | **about 11 to 13** |

The gallery is apart, for the owner: 1 test, 17 lines, 33.7 s. The line totals start from the reports' own; I changed only what the verdicts above change.

## 4. Cuts on a light path, for the owner

All confirmed unless it says otherwise.
- **04:** `remove-projector-stops-its-engine-test` (a removed laser's stream stops: row first); `scan-rate-is-clamped-test` (the scan-rate bounds; the same numbers stay in `scan-rate-clamps-to-driver-capabilities-test` and `clamp-scan-rate-test`); `handle-projectors-toggle-zone-group-test` (its example takes a laser out of `:crowd`); `set-track-muted-test` (row first); `play-refused-while-following-timecode-test` (the transport's Stop on a chasing show; a merge, no assertion lost).
- **07:** F6, the streaming engines' stop at exit (milder: the rows stay); F7 `playing-cues-sub-test` and F16 `output-held-sub-test` (what Stop holds, as shown; the handler's test stays whole).
- **03:** F8, a warm-up started while output is wanted (dry sessions); F4, no track or clip of the shipped show on `:crowd`.
