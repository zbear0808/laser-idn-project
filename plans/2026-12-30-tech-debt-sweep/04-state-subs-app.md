# 04 · State, subs and the app's frame

**Read at** `120e3daba`. Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`. *Ran* means a one-shot headless JVM with a scratch script outside the repo (events through `handle-event-pipeline` and `event-handler`, no app). No speed was measured.

## 1. Summary

This area is in good shape. The write path, undo gestures, the rig file, the status words and the sub split are sound, and `domains/document-paths` already gives save, dirty and undo one table. The debt left is of one kind: **a fact with two homes or two policies**. This computer's settings are written by a weaker copy of the rig file's store, which causes two real bugs. An effect cell's on/off lives inside the show's content, so undo, save and subs each work to take it out again. Eleven input settings are stored twice. The recovery copy uses a coarser idea of "changed" than the unsaved flag does. None of it needs a redesign.

## 2. Findings

### F1. settings.edn has the rig file's job without the rig file's rules
**Parallel concept · Med · *Ran* (a, b), *Read* (c, d)**

| | rig.edn | settings.edn | recent.edn |
|---|---|---|---|
| Store | `state/rig_store.clj:70`, `:123` | `state/settings_file.clj:48`, `:66` | `state/recent_file.clj:38`, `:71` |
| When and where written | 500 ms after the last change, on `rig-writer` (`rig_store.clj:229`) | at each change, on the event thread, forced to disk (`events/core.clj:192`) | on the event thread (`events/core.clj:188`) |
| A second window | read only (`handlers/rig_autosave.clj:10`) | writes the whole document | reads again, then writes (`recent_file.clj:85`) |
| A failed write | a live row, gone once a write works (`status/problems.clj:53`) | a kept row that nothing takes away | logged only |
| An unreadable file | kept under a dated name, backup used | one `.unreadable` file, replaced next time (`settings_file.clj:34`) | written over |

What it costs:
- **(a) The problem row stays after it is put right.** I made a write fail, removed the cause and changed another setting. The file was then written, but the row `[:settings]` was still in `[:ui :problems :stored]` and `[:settings-file :error]` was still set. OSC, MIDI, scan, open and save all call `h/resolve-problem` on success; `effect-settings-write` reports only failures. Nothing in `src/` reads `[:settings-file :error]`.
- **(b) A second window undoes the first one's settings.** Window A set the OSC port to 9555. Window B, opened earlier, then exited, and the file was back at 9000. Exit always writes all of B's settings (`handlers/menu.clj:326`).
- **(c)** A settings change makes the presses behind it wait for a disk sync. The rig's writer exists to avoid that.
- **(d)** `settings_file.clj` and `recent_file.clj` require `rig-store` only for `write-text!`.

**Root cause:** each file was added by copying the last one's shape, not its rules. A fourth copy, `places_file.clj`, was removed in review.

**Fix:** NEW `state/machine_file.clj`: `path-of` (property or app folder), `read-edn` (valid?, keep aside), and `writer` (a debounced single-thread writer with `submit!`, `flush!` and `:on-result`). `rig_store` keeps its lock, backup and notices, and settings uses the same writer. Then add `:settings/written`, which resolves the row; derive the row from `[:settings-file :error]` as the rig's is; and let only the window that holds the rig lock write settings. Exit must flush settings too, since its write is no longer inline.
- (a) alone is S and can land first.
- **Files:** `settings_file`, `recent_file`, `rig_store`, `events/core`, `handlers/settings_autosave`, `handlers/menu`, `status/problems`, `subs/status`. **Size** M. **Risk** low to medium (Exit's order).
- **Tests:** `settings_autosave_test` (its "a write that works" case starts from fresh state, so it can't see (a)), `settings_file_test`, `controller_setup_test`, the rig store tests.
- **Tried to refute:** the second window's banner is about the rig only, and no plan or doc I found accepts the settings loss.

### F2. An effect cell's on/off is live state kept inside the show's content
**Architecture · Med · *Read***

A cue's "is it playing" is in `[:playback :active-cues]`. An effect cell's is `:active?` inside `[:chains :effect-chains id]`, a saved, undoable document path. Code then has to take it out again:
- **Undo:** `state/history.clj:93` (`entry-equiv?`), `:208` (`replaced?`), `:219` (`restored-effect-active`), `:225` (`kept-effect-cells`), `:237` (`replaced-effect-cells`), and a branch of `:248` (`graft-live-chains`).
- **Save:** `state/persistent.clj:182` (`vibe-switches-off`) edits the show before writing it, so a vibe's switches aren't saved.
- **Grid and cell files:** `state/grid.clj:223` (`empty-chain?`), `state/cell_file.clj:82` and `:126`.
- **Subs:** `subs/vibes.clj:24` and `:391`, and `subs/routing.clj:69` (`effect-ref-inputs`), rebuild chains without it so a switch doesn't re-run them.

**What it has cost:** `f04c7efa6` (Undo took a vibe's switches; 218 lines in 6 files) and `e2ae1da7c` (Undo of a move lost a cell's switch; 452 lines in 6 files). F3 is partly the same problem.

**Fix:** keep the set of cells that are on beside the cues, `[:playback :active-effects] #{id}`, read and written through `state.grid` (`on?`, `switch`). Save writes the set less the vibe's `:fx-on`; Open seeds it. The keyframe selection made the same move in `56cc6f1b3`, and that deleted its history workarounds.
- **What stays:** `vibes/refs.clj:116-154` (which press or vibe owns a switch), and one snapshot field, so Undo of a move onto a lit cell can light it again.
- **Files:** about 12: `grid`, `history`, `persistent`, `domains`, `cell_file`, `frame_service`, `vibes/{engine,faders,reactions,refs}`, `timeline/recording`, `handlers/{effects,triggers,reroute}`, subs; the default show and examples are exported again. **Size** L. **Risk** medium: it decides what is lit.
- **Tests:** `history_test`, `refs_test`, `handlers/vibes_test`, the vibe engine and recording walks, a contact sheet before and after.
- **Tried to refute:** the switch really is saved with the show, so it can't simply become session state. That is why the set must still be written. If nobody plans more work on effects or undo, leaving this is defensible.

### F3. The recovery copy is rewritten when nothing unsaved changed
**Jank · Med · *Ran* (what triggers it); its effect on frames is *unverified***

- **Where:** `events/handlers/recovery.clj:32` asks `document-roots-identical?`, a fast-path check on whole roots. The unsaved flag asks `persisted-changed?` (`handlers/history.clj:481`).
- **Result:** with a show already unsaved, each of these returned `:recovery/write` while `persisted-changed?` was false: a BPM change, a grid cue press (it sets `[:grid :selected-cell]`), an effect toggle, a HIT, and an OSC port change.
- **Cost:** `persistent/project-files` runs on the event thread for each such press. The `recovery-writer` thread then writes, reads back and compares the whole zip 5 s after the last one, or every 30 s in a steady set. `plans/2026-12-22-improvement-review/` measured 226 MB allocated per write of the default show. That is a normal live set with one unsaved edit.
- **Root cause:** a check meant for "can we skip the real comparison?" is used as the comparison.
- **Fix:** keep the identity check as the fast path, then require `persisted-changed?` between the two extracted documents. Better, have `wrap-dirty` pass on what it already worked out, so it isn't compared twice.
- **Files:** `recovery.clj`, perhaps `handlers/history.clj`. **Size** S. **Risk** low. The copy can then hold an older BPM or switch; neither counts as unsaved today.
- **Tests:** `recovery_handlers_test`: `a-dirty-show-whose-document-is-unchanged-writes-nothing-test` gets these events as rows.
- **Tried to refute:** `submit!` debounces, which bounds the writes but not the per-press work, and doesn't stop them.

### F4. Eleven input settings are stored twice and kept in step by hand
**Architecture · Med · *Read***

The same value is in `[:config …]` (saved) and `[:backend …]` ("the live copy"): MIDI `:enabled?` and `:channel-filter`; OSC `:enabled?`, `:port` and `:address-mappings`; Link's four; the gamepad's and keyboard's `:enabled?`. Each also has two defaults in `state/domains.clj`.

- **Three ways to write both:** `with-setting` (`handlers/input.clj:26`), `set-link-setting` (`handlers/timing.clj:99`), `saving`/`with-saved` (`handlers/input.clj:32-39`).
- **Two ways to copy saved to live at start:** `persistent/with-live-settings` (`state/persistent.clj:415-433`) for Link, gamepad and keyboard; `handle-sync` (`handlers/input.clj:252`) for MIDI and OSC. Each has its own bad-value rules.
- **The other settings don't do it:** `:djlink`, `:timecode`, `:output` and MIDI's own clock switches are read from `[:config]`. So half of MIDI's settings have a live copy and half don't, and `input/devices.clj:72-78` joins the two for its handler.
- **What it has cost:** the live copy hid that six switches were never saved (02 #3 of the 12-22 review). The fix, `8effa14c1`, touched 12 files and added the second start-up path.

**Fix:** settings live only in `[:config]`; `[:backend]` keeps only what a device reports (`:connected-devices`, `:server-running?`, `:listening-port`, `:link-bpm` …). `apply-settings` cleans bad values once for every device. `with-live-settings`, `with-setting` and `set-link-setting` go.
- **One real difference:** a failed OSC start turns the live switch off and leaves the saved one on, so the next start tries again. `:server-running?` already says the first half, but the Settings switch must then show it.
- **Files:** `domains`, `persistent`, `input/{status,devices,link,learn_attempt}`, `handlers/{input,timing}`, `app.clj:299`, `views/key_triggers.clj:39`, three settings views, `subs/input`. **Size** M. **Risk** medium: many small readers.
- **Tests:** `settings_file_test`, `settings_autosave_test`, `controller_setup_test`, `handlers/input_test`, `ui_test/settings_test`.
- **Order:** agree it with the input area's lane.

### F5. How long session state lives is prose in one file and a hand-kept list in another
**Architecture · Med · *Read***

- **Where:** `state/persistent.clj:251-278`. `reset-session` names about 20 paths to reset on New and Open, with `select-keys` for what to keep. `state/domains.clj` says the same thing in `:doc` text: 15 of its 124 `:doc` strings name New and Open.
- **Why it matters:** nothing connects a new field to the list, and a forgotten one leaks silently into the next show. `[:ui :projector-effect-ui-state]` was reported in two reviews before `9bf907eda` fixed it. Still open: **cljfx C2-6**, `[:ui :preview-zone-selector-open]` (`domains.clj:195`) survives New and Open.
- **A state domain nobody declared:** `[:effects :selected-cell]` (written at `handlers/effects.clj:39`, `:79` and `handlers/reroute.clj:44`) has no `defstate`, so `reset-session` needs `(contains? state :effects)`. Its twin, `[:grid :selected-cell]`, is declared, and only the twin is in undo's `ui-context` (`handlers/history.clj:74`).
- **Fix:** `defstate` fields take `:on-open :reset` or `:keep` (or a vector of keys to keep), and `reset-session` folds over the registry. A session field without one fails when the namespace loads. Special cases such as `:vibe-runtime`'s three kept keys and `:recording`'s settings fit the vector form; `clear-input-holds` and `begin-document` stay code. Declare the effects grid's selection beside the cue grid's.
- **Files:** `state/{core,domains,persistent}`, and the six `[:effects :selected-cell]` readers and writers. **Size** M. **Risk** low.
- **Tests:** `persistent_test`'s reset cases stay as they are and hold it.
- **Tried to refute:** a generic rule could hide a safety-relevant exception (E-STOP is kept). Declaring it on the field puts it where the field is read, which is safer than today.

### F6. Undo's restore doesn't read the table that defines the document
**Architecture · Low · *Read***

- `domains/document-paths` calls itself "the one place one is named". `history/restore-document` (`state/history.clj:265-283`) lists every root and all four grid keys again by hand. `extract`, dirty, save, load and the rig file all read the table.
- So a new saved grid key is captured, marks the show unsaved and is saved, but Undo doesn't bring it back until someone adds the line. `673af2d27` (`:one-at-a-time`) had to edit both.
- Two more leftovers: which config keys aren't undoable is `prefs-config-keys` (`history.clj:32`), not a column of the table, though the table has `:undo?`; and "saved value merged over its default" is written twice, `domains/loaded-value` (`domains.clj:506`) and `persistent/loaded-key` (`persistent.clj:213`). They treat a value of the wrong type differently: `loaded-key` falls back to the default, `loaded-value` keeps the bad value.
- **Fix:** split the `[:config]` show row into an undoable one and a prefs one, fold `restore-document` over the `:undo?` rows (chains keep their graft), and keep one merge function: `loaded-key`'s rule.
- **Files:** `domains`, `history`, `persistent`. **Size** S. **Risk** low. **Tests:** `document_paths_test`, `history_test`, `rig_file_test`.

### F7. "Write beside it, then move" is written five times
**Reuse · Low · *Read***

| Site | Forced to disk | If an atomic move isn't supported |
|---|---|---|
| `state/rig_store.clj:109` `write-text!` | yes | plain replace |
| `state/persistent.clj:506-513` | yes, in `serialization.clj:29` | fails the save |
| `state/ilda_files.clj:53` `write-file!` (also every exporter's) | no | fails |
| `output/addons.clj:405-416` | no | plain replace |
| `state/cell_file.clj:163` `write-edn!` | no | not atomic: it must never replace a file |

- **Which is wrong:** probably none in practice, since a temp file beside its target can nearly always be moved atomically. The missing disk sync on ILDA and add-on exports is a small real gap.
- **Fix:** NEW `common/atomic_file.clj`: `(replace! target write-to-stream opts)` with `:before-move!`, used by the first four. **Leave `cell_file` apart:** claiming a free name is a different job. `services/export.clj:228` moves a folder; leave it too.
- **Size** S to M. **Risk** low. Do it with F1, which moves `write-text!` anyway. **Tests:** each store's own.

### F8. Small rules with several copies
**Reuse · Low · *Read***

- **Time as text:** `rig_store.clj:44` and `status/lead_test.clj:14` are the same private `time-text`. The same formatter is built again in `status/words.clj:102`, `recovery_store.clj:176`, `views/dialogs/recovery_offer.clj:22`, `views/components/rig_file_status.clj:20` and `persistent.clj:561` (with `SimpleDateFormat`). One `common.text/time-text [pattern ms]` serves all.
- **First free file name:** `cell_file.clj:66` (`unique-name`), `recovery_store.clj:189`, `rig_store.clj:47-53`. The last two can use the first.
- **"Is Stream on?"** is spelled out as a path on 19 lines of `src/`, as `true?`, `boolean` or bare, although `subs.projectors/stream-on?` exists. Add `extractors/stream-on?` for handlers and services, as `estop?` has.
- **Undo labels:** `subs.clj:80-101` works out can-undo and the labels again. `history/undo-label` and `redo-label` have no caller in `src/`, so their tests don't cover what the menu shows. The subs should call them.
- **Size** S in all. **Risk** low.

## 3. Looked at and left alone

- **`start!`, `start-test!` and `stop!`** (`app.clj:239`, `:384`, `:341`). They repeat four `open!` calls, but a service table would hide `stop!`'s order, which matters: engines before the latch release, events before the rig's last write. `start!` stops first, and a failed start stops too.
- **Rig and recovery writers.** Both debounce on one thread, but recovery has a maximum wait, a low priority and deletes ordered behind writes. F1's writer could take `:max-wait-ms`; don't force it.
- **Two shutdown hooks** (`output_runtime.clj:398`, `rig_store.clj:262`). They are independent and each is safe alone.
- **Runtime atoms.** I listed them by namespace. In my scope each has one owner, and device handles belong outside app state. One registry would add only indirection.
- **Subs that build a slice of state for a pure function** (`lint-world`, `checklist-world`, `rig-check-inputs`, `steps-world`, `lead-test-facts` …). They look like a second list of what the function reads, and they are, but they are what keeps the lint from running on every press, and tests compare the main ones with the full state (`subs/vibes_test.clj:730`, `:745`). `steps-world` leaves out `:drivers` and `:projector-effects`, which `rig/routing` takes; `warnings` uses only `:refs`, so nothing is wrong today.
- **Extractors against subs.** The split is right: pure reads against memoized ones. One-line subs over an extractor are the app's convention.
- **`connection-status-of` in `subs/projectors.clj:43`.** It is pure and would sit better in `status/`, but only its own sub and tests use it. Move it when it next changes.
- **`:muted?`, `:collapsed?`, `:takes-shown?` as live fields.** Documented in `docs/RECORDED_SHOWS.md:27`. Whether mute should be undoable is still an open owner question (`plans/2026-12-03-ux-review/03-timeline-and-sync.md:259`).
- **The rig's group copy** (`[:rig-file :group-copy]`). It looks like derived data that is stored, but it holds definitions the open show may lack.
- **`:project/save` on the event thread.** The owner decided it (D15 ★).
- **`subscription_cache.clj`, `clipboard.clj`, `panels.clj`, `common/worker.clj`, `status/*`.** Sound.

## 4. For other areas

- **Timeline:** `timeline/model.clj:56-94` keeps wrappers that only call `timeline/tracks.clj` (`track-effects?`, `track-effect-owners`, `first-leaf-track`, `every-track`, `clip-track-ids`), and its own copies of `find-track` (`:49`) and `muted-track-ids` (`:113` against `tracks.clj:94`). Finish the move.
- **Events:** `handlers/rig_autosave.clj`, `settings_autosave.clj` and `recovery.clj` are three middlewares of one shape: compare old and new state, add a write effect. F1 and F3 are where they disagree.
- **Input:** F4 is mostly in `events/handlers/input.clj` and `timing.clj`.
- **Dependencies:** `animation/chain_paths.clj` requires `state.grid` and `timeline.shows`, so `animation/` depends on both.
- **Subs:** `subs/timeline.clj:221`, `:238` (`browser-search-items`, `browser-items`) is a pure catalogue and search that belongs in `timeline/`.

## 5. Not read

- All of my scope's source was opened. `common/process_priority.clj`, `common/log_file.clj`, `state/examples.clj` and `state/midi_files.clj` got a skim only.
- Tests were read only where a finding names them.
- `plans/2026-12-04-tech-debt/`'s area files, and the cljfx review's area files beyond the parts cited.
- Nothing was run in the live UI, on Windows or with hardware.
