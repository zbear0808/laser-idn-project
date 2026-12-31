# Review: the structure of the whole branch

**Read at:** `776f5a283` (all five lanes merged; before the fix rounds and the `af16c5a7f` merge), from a copy, against `origin/master` `97195eadd`. Line numbers are that commit's.
**Ran:** one headless probe, for findings 1 and 2. No test namespace.

VERDICT: land after fixes

No blocker. The branch leaves the code simpler: `src`, `dev`, `scripts` and the docs together gain about 80 lines, and `events/core.clj` drops from 1,001 to 777. Findings 1 to 4 are small and belong in this branch. 5 to 7 can go with them or with batch 2.

## Findings

### 1. should-fix: a saved MIDI Clock switch can show on and do nothing (check 2, *Ran*)

- **Where:** `input/status.clj:139` (`switches`) and `clean-settings`; readers `events/handlers/timing.clj:135` (`true?`) and `views/components/midi_clock_settings.clj:27` (`boolean`).
- **What:** `clean-settings` says it puts "each input setting Settings couldn't have made" at its default, but its list leaves out `[:midi :clock-transport?]` and `[:midi :mmc?]`. With `{:clock-transport? "yes" :mmc? 1}` in settings.edn, both boxes are ticked and neither acts. It was so before, but this branch made that function the one gate.
- **Fix:** add the two paths to `switches`, and a row to `input-settings-contract-test`. `:mmc-device-id`, `:clock-input`, `:timecode` and `:djlink` are cleaned where they are read: say so in the docstring.

### 2. should-fix: a list's address is written by hand at 11 places in `src` (checks 2 and 9, *Ran*)

- **Where:** a show's tracks: `events/handlers/timeline/common.clj:18`, `events/handlers/shows.clj:326`, `timeline/header.clj:251`, `timeline_editor.clj:469`. A laser's: `events/handlers/projector.clj:632`, `views/tabs/projectors.clj:486` and `:584`. A cue's: `cue_chain.clj:36`, `cue_chain_editor.clj:193`. An effect cell's: `effects.clj:138`, `effect_chain_editor.clj:61`. (`common.clj`'s is the only one with a shared name, and views can't require it.)
- **Why:** the map is both the way to the items and the key of the selection, so one built differently fails silently. A show's tracks take the play key `[:show id]`, not the id the old key had: with the bare id, `:list/select-all` gives `{}`, with no log line. `02-lists.md` § 4 names the risk ("a list whose address is built two ways has two selections").
- **Fix:** one constructor for each kind in `animation/chain_paths.clj`, which owns domains and entity keys and which views and handlers may both require: `cue-list`, `cell-list`, `laser-list`, `tracks-list`, and `effects-of` for `:owner-id`. `tc/tracks-list-id` goes (it returns no id, and `list-view/list-id` now means the node's). `test-support/grid`'s three helpers call them.

### 3. should-fix: `docs/CLJFX_STATE_MANAGEMENT.md` leaves out the new effect (stale doc, *Read*)

The table of where each effect runs lists `:input/midi-*`, `:input/osc-*` and `:input/ltc-*` for the device's worker. `:input/check-devices` matches none. It is now what opens every input at start. **Fix:** add it to that row.

### 4. should-fix: `settings-file/write!` and `recent-file/write!` are the same function (check 2, *Read*)

- **Where:** `state/settings_file.clj:58`, `state/recent_file.clj:63`. Same `replace!` call, catch, log line and `{:at}` or `{:error}`; only the map differs. `rig-store/write!` (`:88`) is the same with a backup step.
- **Why:** P3 set out to leave one way to write a file, and the next change to a failure's words has three places again.
- **Fix:** `files/write-text!` `[path text opts]`, giving `{:at ms}` or `{:error reason}`. The three callers keep their header and, for the rig, `:before-move!`.

### 5. should-fix: input defaults given again where they are read (check 3, *Read*)

After P1 the defaults are in `state/domains.clj` and `clean-settings` puts bad values right, so these fallbacks can't be reached in the app:

| Site | Second default |
|---|---|
| `input/status.clj:34` | `:enabled?` → `true` |
| `app.clj:297`, `views/key_triggers.clj:42` | gamepad, keyboard → `true` |
| `views/components/osc_settings.clj:52-56` | `false`, `9000` (it is `domains/default-osc-port`), `{}` |
| `input/link.clj:99` | `(not (false? …))`: a nil `:beat-sync?` is on |

`saved-midi-inputs` is the same: `clean-settings` applies it, and four readers apply it again. **Fix:** drop them, and the row "Align beats unset is on" in `link_test.clj`, a state the app no longer makes. Tests with a bare state then need `build-initial-state`.

### 6. should-fix: "not installed" is made in two places, and is now a contract (check 2, *Read*)

`output/driver.clj:176` and `backend/multi_engine.clj:356` throw the same sentence, and both had to gain `{:kind :not-installed :driver id}` for the card's words. A third site, or a missed key, loses the advice without a failing test. **Fix:** `driver/lookup!`, which returns the driver or throws; both call it.

### 7. nit: `:clock-follow?` is no setting any more (*Read*)

`timing.clj:168` takes `:timing/midi-clock-sync` with `:setting :clock-follow?` as a special case that writes `[:config :tempo-source]`, so a reader looks for a key that is gone. Three events now choose the source. **Fix:** `:timing/choose-tempo-source {:source :on?}` for the MIDI Clock card's box and Link's; the toolbar's toggle stays.

### 8. should-fix: tests of `files/replace!` repeated by its callers (check 10, *Read*)

`files_test/replace-is-whole-or-nothing-test` now holds the rule: forced, then checked, then moved; a failed write, check or move leaves the old file and no temp file. These test it again through a caller:

| Test | What to do |
|---|---|
| `persistent_test:805` `a-save-is-forced-to-disk-before-it-replaces-the-show-test` | Drop. A zip left unfinished fails the read-back, which `write-project-says-why-test` holds |
| `persistent_test:848` "a disk that can't be forced" | Drop: "a full disk" beside it is the same path |
| `rig_store_test:122` "the temp file can't be written" | Drop. Keep "the move fails" and the backup's rows, which are the rig's own |

Keep `persistent_test:783` (`:refuse`) and `a-copy-is-written-where-no-move-is-atomic-test` (`:replace`): each shows which choice its caller makes.

### 9. should-fix: "New and Open" and "the list is gone" tested twice (check 10, *Read*)

- `new-and-open-keep-or-reset-each-field-test` has every field as a row, for New and Open. `open-and-new-stop-the-test-pattern-test` (`persistent_test:404`) checks two of those rows again: drop it. `session-reset-clears-vibe-runtime-test` (`:272`) and the search half of `session-reset-keeps-show-search-test` (`:242`) are rows too. Its "nothing set yet" case isn't, so keep that.
- `handlers.list/handle` has one `if` for a gone list, and `a-lists-items-are-found-where-they-are-now-test` has the cases of what counts as gone. `an-item-effects-list-acts-on-its-own-item-test` (`list_handlers_test:469`) then sends 11 event types through that `if`. Keep one, the paste that comes back late.

### 10. nit: new `deftest`s that could be a row (check 10, *Read*)

| New test | Row of |
|---|---|
| `a-list-without-a-type-copies-and-cuts-nothing-test`, `cut-with-nothing-selected-does-nothing-test` (and the older `copy-selected-with-nothing-selected-does-nothing-test`) | one table, "copy and cut with nothing to take", with `a-selection-of-items-that-are-gone-is-none-test` |
| `cut-selected-is-one-state-update-test` | its items, selection and label are in `list-operation-labels-test`; only the clip and its OS write are its own, which fit `copy-selected-writes-the-slot-and-asks-for-an-os-write-test` |

The other new tests hold something no other test does.

## Checked, no finding

- **Files past 1,000 lines:** the diff takes none in `src` past it, and no `src` file it touches is over it. `effects.clj` is 810, `devices.clj` 408.
- **Dependency direction:** `timeline.playback` now requires `triggers.holds` and `state.extractors`, both pure. No view or sub requires a handler.
- **Playing a show:** start, pause, stop and seek each have one function in `timeline/playback.clj`, and both handler files use them. Record's own start is F2 of `review-playing.md`.
- **Moves left outside `files/replace!`:** `export.clj:229` moves a folder, `cell_file.clj:164` must never replace a file, `addons.clj` swaps in a finished jar. Each is another rule.
- **Decide and act:** `handlers/list.clj` has one `edited` and one `merge-ui`; `devices.clj` reports through one `settle!`.
- **Docs:** AGENTS.md's table, README, `VISUAL_EDITORS.md`, `STALE_CLOSURES.md`, `OUTPUT_DRIVERS.md` and the plorer skill match the code. No old event or key name is left in them.
- **Safety stage:** `effects.clj` left to the three points reviews.

## For batch 2

`(.getName (io/file path))` with a fallback of its own is written as `path-name` (`effects/files.clj:27`), `file-name` (`ilda_files.clj:46`, `handlers/menu.clj:178`, `handlers/addons.clj:14`), and inline for most `files/reason` calls. `common/files.clj` could own one. Most of these predate the branch.
