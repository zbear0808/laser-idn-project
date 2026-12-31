# As built: lane `errors` (03)

**Status:** Done (2026-12-30), on `tech-debt-phase2/errors`, not merged

| Phase | Commit | What it does now |
|---|---|---|
| P2 | `c98f85c8d` | The 22 file effects live in `events/effects/files.clj`, public. `:project/save`, `:project/load`, `:example/load` and `:settings/write` take a third argument, `continue`, which `events.core` fills with `effect-dispatch` (`continuing`), so they stay in the same turn. `events/core.clj` went from 1,001 lines to 777 |
| P1 | `90ebad2cd` | `output-errors/failure` gives `{:message :cause}`. A status carries `:cause`, and `:kind` `:ended` or `:not-installed` (with `:driver`). `words/laser-error` parses no text |
| P3 | `e70900ac9`, `9ebb5293a` | `common/files.clj`: `reason`, `failure`, `replace!`. The five "write beside it, then move" copies are gone |
| P4 | `242268308` | A Service field on an IDN laser's card, by § 7's table |
| P5 | `cb6040c38`, `21e0bcb1a` | `#settings-not-saved` in Settings. The show table reads no `:dispatch-later` |

This builds phase 4 of `plans/2026-12-04-tech-debt/04-effects-namespaces.md`; its phases 3 and 5 stay open.

## Red first

- **P1:** `output-errors/failure` didn't exist; the status had no `:cause` and no `:kind :ended` (3 failures).
- **P3:** settings gave a path instead of "blocker is in the way"; an unreadable jar and a cue saved in a folder that can't be made gave a path (3 failures).
- **P4:** `a-lasers-service-can-be-changed-test`, every row that changes the Service.
- **P5:** the Settings label. The show table's change keeps `edit-lifecycle-test` as it was.

## Tests

- **Green, warm JVM:** every unit namespace § 8 names, with `core`, `export`, `recovery-handlers`, `app-startup`, `routing-contract`, `ui-gallery-test` and the output walk at its default seeds.
- **Green, fresh JVM:** `comments`, `docs`, `files`, `persistent`, `recovery-store`, `rig-store`, `menu-file-handlers`, `output-runtime` and `applied-controls` (154 tests), at the last code commit.
- **UI, fresh JVM, headless (73 tests, green):** `status-band`, `problems`, `streaming-status`, `projector-drivers`, `setup-dialogs`, `rig-card`, `rig-strip`, `addons-settings`, `menu-bar`. Run before the show-file change below, which touches no view.
- kondo on `src test scripts` and on `dev` is clean, and the reflection check passes.
- **Gallery:** 46 of 46 screens. I looked at `tab-projectors.png` (Host, Port and Service in one column, nothing cut off) and `band-degraded.png`.
- **The full unit suite ran once, by mistake:** my edit of a script removed its `-n` list. 4,156 tests, one failure, whose name I lost with the output. It was probably `comments-test/short-docstrings`, which failed next, on docstrings of mine over three lines. They are fixed; the full suite hasn't run since. A warm JVM had passed that test, so check `comments-test` in a fresh one.

## Changed after the plan: the show file stays atomic-only

The integrator overrode § 7 while the lane ran, and the plan's rows are corrected. `files/replace!` takes `:no-atomic-move`, which every caller gives, with no default. `write-project!` gives `:refuse`: "Could not save A.zip: its disk can't replace a file in one step, so it wasn't saved, and the old file is untouched" (the last clause only when there is an old file). Everything else gives `:replace`. The recovery copy's zip goes through a new `persistent/write-recovery-zip!`, so that it can. `e70900ac9` had built the fallback for all of them.

## Deviations

- **`files/text-writer`** is a fourth public fn: the `write!` for the four files that are plain text.
- **`replace!` makes the folder and the temp file before its `try`:** when either fails there is nothing to delete, so nothing is logged about a temp file.
- **An unreadable jar says "Permission denied"**, not "no permission to read": `JarFile` throws `FileNotFoundException`, § 7's fifth row.
- **`rekordbox`, MIDI and cue file errors name the file**, no longer its whole path. A drive's root (`E:\`), which has no name, is given as it is.
- **"No host"** also left two tests that used it as any error text; they say "E-stop active" now.
- **`driver_test.clj`** (not in § 8) checks the ex-data that gained `:kind`.
- **`AGENTS.md`:** `files.clj` twice in the directory table. `docs/CLJFX_STATE_MANAGEMENT.md`: where an effect's fn is.

## What to know

- **Show export into a folder deleted meanwhile** still fails, now with "its folder isn't there": `write-folder!` makes its temp folder there first. A single file's folder is made.
- **A kill in the middle of a write** leaves a hidden `.<name>.<uuid>.tmp`. The rig used to reuse one name, `rig.edn.tmp`.
- **A temp file's name is 42 characters longer than the file's**, so a name over about 210 characters can't be exported.
- **Blank Service on a unit with several outputs** is taken over by a scan only when the unit lists one, as for a laser added by hand.

## Files another plan also names

| File | Edit |
|---|---|
| `events/core.clj` | The file effects, their requires and registry rows; `continuing` |
| `events/handlers/shows.clj` | `apply-edit` folded into `commit-current`; its two callers |
| `views/tabs/projectors.clj` | The connection rows, the rate row's offset, the "Output:" row |
| `events/handlers/projector.clj` | `field-of`, `service?`, `follow-service`; the two update handlers |
| `views/tabs/settings.clj` | `not-saved`, one `conj` under the title, the cljfx require |
| `backend/multi_engine.clj`, `output/driver.clj` | One `throw`'s ex-data each |

## Left for the integrator

The output walk at 200 seeds (AGENTS.md § Testing), and the full suites. No safety-stage fn was edited.

## Fix round (on `34fdfe6dc`)

Both findings of `review-errors.md` hold.

| Finding | What was done |
|---|---|
| 1. A typed Service `0` got a second card | IDN-Stream § 2.2 has service ID 0 connect to the default service, and IDN-Hello lists outputs 1–255 ("a value of 0 is not valid"), so 0 is never an output of its own. `typed-service` (`events/handlers/projector.clj`) reads a typed 0 as a blank, on the card and in Add Manual. `rig/match-discovered` is unchanged. A 0 a scan gave stays, with its unit's identity, also when 0 is typed over it |
| 2. Two tests deleted | A slip: my script cut from `file-error-text-test` to the end of the file. `error-text-test` and `maps-or-nil?-test` are back as they were |

- **Red first:** 7 failures: `["0" 1]`'s scan rows and the `"0"` rows of `a-lasers-service-can-be-changed-test`, and Add Manual's typed 0. § 7's row and the Add Manual test are corrected.
- **Green, fresh JVM:** `projector-handlers`, `util`, `subs.projectors`, `applied-controls`, `docs`, `or-defaults`; UI `setup-dialogs` and `projector-drivers` (17 tests). kondo is clean.
- **Red, not from this lane:** `comments-test/short-docstrings`, on six docstrings of lane `inputs`: `events/handlers/input.clj:2`, `events/handlers/timecode.clj:2`, `input/devices.clj:2` and `:369`, `state/core.clj:143`, `state/domains.clj:545`. A warm JVM can miss it.

### Second round (on `77d2101da`)

Findings 4, 6 and 8 of `review-structure.md` hold; none was skipped.

| Finding | What was done |
|---|---|
| 4. One writer | `ser/write-file!` `[path header doc opts]` for the settings, recent shows and rig; the rig adds its backup as `:before-move!`. In `state/serialization.clj`, not `common/files.clj` as the review has it: all three also repeated the header and the pretty EDN, and making that text stays inside the `try`, so a throw there is still an `{:error}` |
| 6. "Not installed" | `driver/lookup!` returns the driver or throws; `projector-config` and `create-engine-for-projector` (not on the safety stage's list) call it |
| 8. Repeated tests | `a-save-is-forced-to-disk-…` and the rows "a disk that can't be forced" (`persistent_test`) and "the temp file can't be written" (`rig_store_test`) are gone |

- **Kept from the dropped tests, in `replace-is-whole-or-nothing-test`:** a disk that can't be forced leaves the old file and no temp file, and every byte has reached the temp file when it is forced. The second was held only by the dropped test: without `(.flush out)` nothing else failed. Each goes red when its line in `replace!` is broken.
- **No longer checked:** that the rig's backup is untouched when the write fails before the move.
- **The log only:** a failed settings or recent-shows write is now an ERROR with its stack, as the rig's was; it was a WARN. The rig's line says "Could not write <path>".
- **A slip put right:** four `ex-info`s in `files_test` had `{:no-atomic-move :replace}` as their data, from an edit by script.
- **Tests, fresh JVM:** 21 namespaces, 418 tests; the only failure is `short-docstrings`, on lane `inputs`' six. kondo and the reflection check are clean. No UI test was run: no view changed.
