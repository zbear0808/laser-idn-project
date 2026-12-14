# Show recovery: a NaN can't lock a show, a crash doesn't lose the evening, a rename isn't dropped

**Status:** In progress: P1–P3 built on `show-recovery/p1-p3` (`b598d5d9`…`56a5b5c7`), as built in `as-built-p1-p3.md` (owner: all ★, 2026-12-13)   **Last verified against:** `2779e7f0` (base `ae55a75c` plus plan docs)
**Depends on:** tech-debt/12-view-components/P3 (item c, typed names kept on blur)   **Supersedes:** none   **Related findings:** alpha-readiness 02 F1, F3, F7; 04 F3; 05 #8, #10; improvement-review 02 #19 and row 14 (Save inline, deferred 2026-11-23); improvement-review item 1.12 and honest-status/P2 (save failures give a reason)

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

- **Tier 2.** P1 changes `write-project!`'s read-back in `state/persistent.clj`. P2 and P3 add two files the app writes and reads back (`recovery/show.zip`, `recovery/show.edn`). Contract: `01-contract.md`. A recovery zip is an ordinary show zip, so it gets whatever format stamp the format-versions plan adds, with no work here.
- **Neighbouring plans:**
  - machine-settings P1 moves `rig.edn` into a per-OS app folder. The recovery folder is derived from the rig file's path, so it moves with it, and it stays machine-local.
  - diagnostics §7.3 words a save failure that doesn't read back. After P1 here, a NaN is no longer one of those failures.
- **What it builds:**
  - **P1:** one NaN no longer makes a show unsavable. The Palette and OSC Path fields stop taking NaN.
  - **P2:** a recovery zip is written off the event thread while the show has unsaved changes, and removed on Save, New, Open and Exit.
  - **P3:** the next start offers the recovery copy.
- **Item (c), rename on blur, is already planned** as tech-debt/12-view-components P3 (its D3 ★ keeps a typed name on focus loss). This plan doesn't plan it again. Q3 asks to pull that phase ahead of its P1 for the alpha.
- **Item (d), Save off the event thread,** isn't planned here. § 9 and Q4 give the reason: it isn't cheap.
- **Findings checked at HEAD** (*Read* unless marked):
  - 02 F1 confirmed. The parse is in `events/handlers/modulator.clj:102-106`, not under `views/`.
  - 02 F1's other routes: the OSC Path field and an OS clipboard paste take `##NaN` too (§ 1.2). The rest of the parse sites are finite-safe.
  - 02 F3 / 04 F3 / 05 #8 confirmed: no recovery or autosave for the show anywhere in `src/`.
  - 02 F7 confirmed. It is the same deferral improvement-review 02 made on 2026-11-23 (`plans/2026-12-03-improvement-review/02-events-state.md:48`, `:60`), and tech-debt/04 keeps Save inline as well (`plans/2026-12-04-tech-debt/04-effects-namespaces.md:89`, `:253`).
  - 05 #10 confirmed (`views/components/inline_edit.clj:20-24`). tech-debt/12 P3's line numbers for `list.clj` are stale: the rename field is now `views/components/list.clj:179-201`.
- **Next is** P1, starting with the red test `persistent-test/a-show-holding-nan-saves-test`. Read `01-contract.md` § 1 first.

## Questions for the owner

| # | Question (context) | Options (cost) | ★ and why | Blocks |
|---|---|---|---|---|
| Q1 | **How often the recovery copy is written.** The copy is a full show zip written in the background. More often loses less work after a crash, but uses more CPU beside the laser threads. | **A** 5 s after you stop editing, and never more than 30 s behind. **B** a fixed 60 s while unsaved (up to a minute lost). **C** every 5 min (cheapest; up to 5 min lost). | **A** ★: a crash loses at most 30 s of work, and a stretch of steady editing writes at most twice a minute. | P2 |
| Q2 | **What "Don't restore" does with the copy at start.** | **A** move it to `recovery/declined-<time>.zip` and keep the newest 5. **B** delete it. **C** keep every declined copy. | **A** ★: a mis-click or Esc doesn't destroy an evening's work, and the folder stays bounded. | P3 |
| Q3 | **Rename lost on blur** (05 #10): the fix is tech-debt/12 P3. That phase waits on its own P1 (an id gate) and on D3. | **A** answer D3 ★ (keep the name on blur, Escape cancels) and build tech-debt/12 P3 now, ahead of its P1. **B** keep tech-debt/12's order. **C** a known-issues line for the alpha. | **A** ★: S-sized, it loses work today, and P3 doesn't need P1's gate to work. | tech-debt/12 P3 |
| Q4 | **Save pauses triggers while it runs** (02 F7). Key, MIDI and vibe presses wait until the zip is written and checked. The lasers keep drawing. | **A** not for the alpha: a known-issues line, and a timing probe in P1's as-built. **B** move Save onto a worker now (M, § 9). | **A** ★: with P2 in, Save isn't the only copy. Moving it needs a new rule for what "clean" means while edits arrive (§ 9). Its cost is *unverified*. | none |
| Q5 | **A NaN already in a show** (from a file or a paste): what Save does with it. | **A** save it as it is: the file holds `##NaN`, and Open already copes (open-sweep). **B** replace it with nil on save (changes your show quietly). **C** refuse, naming the field (still can't save). | **A** ★: saving is the point, and nothing else changes. | P1 |

Reply all ★, or name the ids you'd change.

## 1. Current behaviour

### 1.1 The read-back
- `persistent/write-project!` (`state/persistent.clj:419-459`): it writes a staged zip, then publishes only if `(= files (read-project staged))` (`:445`). `(= ##NaN ##NaN)` is false. `=` on collections returns true only when the very same `Double` object is on both sides, and a read-back always makes new objects. So a show holding one NaN fails every save. The log says "what was written doesn't read back as the show", and the notice says "Could not save <name>" (`events/handlers/menu.clj:240-243`).
- `write-project!` and `save-problem` (`:398-408`) return no reason for this case. Giving one is honest-status/P2's job (`plans/2026-12-03-honest-status/00-plan.md:131`, `:181`).

### 1.2 The ways a NaN gets in
| Site (file:line) | Takes NaN/∞? |
|---|---|
| Step modulator **Palette** (`animation/modulators.clj:75`, `:number-list`): `parse-number-list` `Double/parseDouble` (`events/handlers/modulator.clj:102-106`), dispatched by `modulator-param-number-list` (`views/components/modulator_param_control.clj:135-147`) | **Yes**: `"NaN"`, `"Infinity"`, `"1e400"` |
| OSC modulator **Path** (`animation/modulators.clj:121`, `:text`): `text-or-edn` (`modulator.clj:108-117`) reads text that starts with `[`, `{` or `:` as EDN | **Yes**: `[##NaN]` is stored as a vector |
| OS clipboard paste: `clipboard/<-system-text` (`state/clipboard.clj:99-110`), any EDN | **Yes** (not typed, but it's text from outside) |
| Open of a file (`ser/read-edn-member`, `state/serialization.clj:66`) | **Yes**. Ticks cope (`test/laser_show/services/open_sweep_test.clj`), but Save doesn't |
| Typed numeric fields: `h/parse-number-text` (`events/helpers.clj:26-37`) | No |
| Safety coordinate (`views/components/safety_editor.clj:162-165`) | No: the range check is false for NaN |
| ILDA export Beats (`views/dialogs/ilda_export.clj:71`): the handler keeps finite values only (`events/handlers/ilda.clj:85-91`) | No, and it's UI state only |
| BPM (`views/toolbar.clj:105-108`, `cue-timing/tempo`), scan rate (`views/tabs/projectors.clj:40-46`, regex), show BPM / length (`events/handlers/shows.clj:197`, `timeline/shows.clj:333`, regex), `commit_field.clj:16` (`parse-long`) | No |
| Spinners (`keyframe_modulator_panel.clj:191-198`, `:275-281`, `link_settings.clj:98-105`) | Not editable: no typed text |

### 1.3 No show recovery
- Only Save writes the show. The rig has its own writer (`state/rig_store.clj:218-277`, `events/handlers/rig_autosave.clj:34-48`).
- Exit and window close ask about unsaved work (`menu.clj:292-305`, `views/root.clj:208-210`). A crash, a force-quit or a power cut asks nothing.
- Start reopens the most recent show (`app.clj:141-166`, called at `:189`).

### 1.4 Save on the event thread
- `save-to` (`menu.clj:222-238`) checks on the event thread that this build can open the files again (`prepare-open`).
- `effect-save-project` (`events/core.clj:195-205`) then writes, reads back and re-hashes inline, and `run-inline`s `:project/mark-clean` with `:then`.
- `then-queued` (`menu.clj:67-74`) relies on that order.

### 1.5 Rename on blur
- `inline_edit/rename-text-field` (`views/components/inline_edit.clj:12-34`) dispatches `on-cancel` on focus loss (`:20-24`). `list/rename-text-field` (`views/components/list.clj:179-201`) does the same (`:183-187`).

## 2. Root cause

- **The NaN:**
  - The read-back uses `=`, which isn't equality of values once a NaN is present.
  - Two text parsers skip the repo's finite rule (`cue-timing/finite`, `animation/cue_timing.clj:37-45`), which `h/parse-number-text` follows.
- **The lost work:** the show has one writer, Save, by design (`plans/2026-12-04-default-project.md:176` put recovery out of scope because Exit asks).
- **The rename:** blur was wired to cancel before `commit-field`'s rule (Enter or focus loss commits; `views/components/commit_field.clj:57-97`) existed.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `cue-timing/finite` (`animation/cue_timing.clj:37-45`) | P1: the Palette keeps finite values only |
| `persistent/write-project!` (`state/persistent.clj:419-459`) | P2 writes the recovery zip with it unchanged: staged, read back, moved atomically |
| `persistent/project-files` (`:150-162`) | What the recovery zip holds, the same as Save |
| `persistent/open-project` through `:project/load` (`events/core.clj:207-212`, registry `:753`) | P3 restores through the existing effect |
| `menu/prepare-open` (`events/handlers/menu.clj:177-193`) | P3 opens the recovered contents as Open does, on the source path |
| `rig-store`'s writer pattern: one scheduled daemon executor and a coalescing pending slot (`state/rig_store.clj:218-256`), `flush!` (`:258-277`) | The model for **NEW** `recovery-store`: one thread, so a clear always runs after any write in flight |
| `rig-store/write-text!` (`:119-131`) | P2 writes `show.edn` atomically |
| `rig-store`'s `keep-aside!` naming (`:57-69`, private) | P3's `declined-<time>.zip` follows its unique-name rule. Written again in the new namespace, not shared, because it's 10 lines and private |
| `rig-autosave/writable?` (`events/handlers/rig_autosave.clj:9-13`) | Gate: recovery only in a session that holds the rig lock and has a rig path. So a second instance, or a test with no rig, writes nothing |
| `history/document-roots-identical?` (`state/history.clj:61-64`), `[:project :dirty?]` (derived by `wrap-dirty`, `events/handlers/history.clj:438-460`) | P2's middleware decides write or clear from them, adding no new comparison |
| `wrap-rig-autosave` (`rig_autosave.clj:34-48`), its slot in `handle-event-pipeline` (`events/core.clj:650-662`) | **NEW** `wrap-recovery` sits beside it, outside `wrap-dirty` |
| `h/show-notice` (`events/helpers.clj:64-72`), `h/remember-recent` (`:180`) | P3's "Restored…" notice; recents name the source, never the recovery zip |
| `dialog-registry` (`views/root.clj:163-180`), `[:ui :dialogs]` defaults (`state/domains.clj:160-175`), `handler-owned` (`events/handlers/ui.clj:22-25`), `common/dialog-stage` (as `views/dialogs/confirm.clj:86-98` uses it) | P3's offer dialog |
| `test-files/with-temp-dir` (as `test/laser_show/app_startup_test.clj:26-35`) | Fixtures for the store and start tests |

The shared `:confirm` dialog is not reused. Its Cancel only closes, and it carries the safety review's scoping (`events/handlers/ui.clj:39-48`, `:77-91`). Giving it a cancel event would touch the safety-question path.

## 4. Changes per namespace

**P1 · NaN can't lock a show** (branch `show-recovery/p1`, S)
- `laser-show.events.handlers.modulator` (existing):
  - `parse-number-list` (`:102-106`) keeps only `cue-timing/finite` values of `parse-double`.
  - `text-or-edn` (`:108-117`) goes: a `:text` field stores the typed string (`field-value`, `:122-139`). The only `:text` modulator field is the OSC Path (`modulators.clj:121`), which is a string.
- `laser-show.state.persistent` (existing):
  - **NEW** private `comparable [data]` returns data with every NaN replaced by `::nan` (map keys and set members too).
  - `write-project!`'s check (`:445`) compares `(comparable files)` with `(comparable (read-project staged))`.
  - Docstring: "read back equal, a NaN equal to a NaN".

**P2 · The recovery copy is written and cleared** (branch `show-recovery/p2`, M)
- `laser-show.state.recovery-store` (**NEW**, `state/recovery_store.clj`): the I/O side, as `rig_store` is. It's new because no namespace owns a background show write. It has one daemon thread, `recovery-writer` (`common/worker` `daemon-factory`, at `Thread/MIN_PRIORITY`).
  - `recovery-dir [rig-path]`: `<rig file's folder>/recovery`.
  - `submit! [rig-path files source]`: keeps the newest, then writes `quiet-ms` after the last submit, never more than `max-wait-ms` after the first unwritten one (Q1). The write puts `show.edn` first (`write-text!`), then `show.zip` (`write-project!`). A refusal (`save-problem`) logs once per distinct reason.
  - `clear! [rig-path]`: cancels the pending write and deletes both files on the writer thread, so after any write in flight.
  - `discard! [timeout-ms]`: clears the last dir written, then waits like `rig-store/flush!`. True when nothing was ever submitted.
  - `offer [rig-path now]`: see contract § 2.
  - `set-aside! [rig-path now]`: Q2.
  - `quiet-ms`, `max-wait-ms`, `flush-ms`: public defs.
- `laser-show.events.handlers.recovery` (**NEW**, `events/handlers/recovery.clj`): `wrap-recovery [handler]` (contract § 3's table), and `handle` for the `:recovery/*` events (P3). It's new because neither the menu nor rig autosave owns this rule. It's pure: it only returns effects.
- `laser-show.events.core` (existing):
  - Effects **NEW** `:recovery/write` and `:recovery/clear` call the store (registered beside `:rig/write`, `:757`).
  - `wrap-recovery` goes in `handle-event-pipeline` next to `rig-autosave/wrap-rig-autosave` (`:659`), with its docstring updated.
- `laser-show.app` (existing): `exit!` (`:293-298`) calls `(recovery-store/discard! recovery-store/flush-ms)` before `stop!`. `exit!` runs only after `:file/exit` passed its unsaved check (`menu.clj:292-305`), so the user has saved or chosen Discard.

**P3 · Start offers the copy** (branch `show-recovery/p3`, S–M)
- `laser-show.app` (existing): `start!` (`:174-246`) puts `(recovery-store/offer path now)` into `[:ui :dialogs :recovery-offer]`, after `startup-show` (`:189`), when the rig is locked (`load-rig`, `:131-139`).
- `laser-show.events.handlers.recovery`: handlers for `:recovery/restore`, `:recovery/loaded`, `:recovery/load-failed` and `:recovery/decline`.
- `laser-show.events.core`: effect **NEW** `:recovery/set-aside`.
- `laser-show.events.handlers` (existing, `:40-66`): route `"recovery"` to `recovery/handle`.
- `laser-show.views.dialogs.recovery-offer` (**NEW**): "Recover unsaved work?", with the source name and time, **Restore** (default) and **Don't restore**. Closing the window counts as Don't restore.
- `views/root.clj` `dialog-registry` (`:163-180`): add `[:recovery-offer …]` after `:rig-report`.
- `state/domains.clj` dialogs (`:160-175`): `:recovery-offer {:open? false}`.
- `events/handlers/ui.clj` `handler-owned` (`:22-25`): add `:recovery-offer #{}`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:ui :dialogs :recovery-offer] {:open? :source :written-at}` | UI state (session); `reset-session` clears it on Open (`persistent.clj:230`) | `app/start!` (initial state, before `init-state!`); `:recovery/decline`, `:recovery/loaded` | No |
| The pending write, the last dir, the logged reason | Runtime atoms in `recovery-store` | `submit!` / `clear!` (from effects), the writer thread | No |
| `recovery/show.zip`, `recovery/show.edn` | Disk, beside the rig file | `recovery-writer` | No |
| `[:project :saved-document]` after a restore | Document baseline (existing, `history.clj:352-357`) | `:recovery/loaded`: the state before the restore keeps its baseline, so the restored show is dirty against it | Derives dirty (that's the point); no undo entry (reset-session clears history) |

Consumer: the new dialog reads `(fx/sub-ctx context subs/dialog-data :recovery-offer)`, as `confirm.clj:39` does.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:modulator/update-param` with `:text-field? true` | yes | `modulator_param_control.clj:135-147` (Palette), `:149+` (text) | yes |
| `:recovery/write {:rig-path :files :source}` | NEW | `wrap-recovery` | effect |
| `:recovery/clear {:rig-path}` | NEW | `wrap-recovery` (dirty → clean: Save's `:project/mark-clean` via `effect-save-project` `core.clj:195-205`, New, Open, undo back to the saved state) | effect |
| `:recovery/restore` | NEW | offer dialog's Restore | yes → `:project/load` |
| `:project/load {:file-path zip :on-loaded {:event/type :recovery/loaded :source s} :on-failed {:event/type :recovery/load-failed}}` | yes (`core.clj:207-212`) | `:recovery/restore` | effect |
| `:recovery/loaded {:contents :source}` | NEW | `effect-load-project`'s `run-inline` | yes |
| `:recovery/load-failed`, `:recovery/decline` | NEW | `effect-load-project`; the offer's Don't restore and close request | yes → `:recovery/set-aside` |
| `:recovery/set-aside {:rig-path}` | NEW | the two above | effect (pool) |
| `recovery-store/discard!` | NEW fn, not an effect | `app/exit!` (`app.clj:293`) | I/O |

## 7. Data examples and invariants

See `01-contract.md` (§ 1 read-back, § 2 files, § 3 middleware, § 4 restore). In short:

| Palette text | Stored `:values` |
|---|---|
| `"200 NaN 320"` | `[200.0 320.0]` |
| `"Infinity, -Infinity"` | `[]` |
| `"1e400 5"` | `[5.0]` |
| `"200, 215 320"` | `[200.0 215.0 320.0]` (as today) |

Invariants:
- A show that saves today saves and reads back the same.
- A read-back that differs anywhere but in a NaN still refuses.
- The recovery copy exists only while the show is dirty, the rig is locked, and the start offer isn't open.
- A clear always runs after the write in flight.
- Recents never name a recovery zip.
- Restore never changes the rig, and never starts output (it is Open).

## 8. Tests

**P1**
- Pin first, green on the old code: **NEW** `laser-show.state.persistent-test/a-read-back-that-differs-refuses-test` (redefine `read-project` to drop one cue: false, and the old zip stays). It sits beside the existing `a-filled-show-round-trips-test` and `rejected-save-preserves-existing-archive-test`.
- Red first: **NEW** `persistent-test/a-show-holding-nan-saves-test`. A step modulator `:values [##NaN 1.0]` in a cue saves (true), and reads back with a NaN at that path. The same goes for `##Inf`.
- **NEW** `laser-show.events.modulator-handlers-test/number-list-param-keeps-only-finite-numbers-test` (§ 7 table). The existing `number-list-param-parses-the-palette-test` stays green.
- **NEW** `modulator-handlers-test/text-field-keeps-the-typed-text-test`: Path `"[##NaN]"` is stored as that string, and `"/deck/1"` as `"/deck/1"`.
- **NEW** `laser-show.services.open-sweep-test/every-swept-show-saves-again-test`: each `##NaN`/`##Inf` variant the sweep opens saves with `write-project!` into a temp dir.
- As-built (Q4 A): the time `write-project!` takes on the default show and on a fixture with 10 ILDA clips, with the machine named, from the one agent alone on it; else *unverified*.

**P2**
- **NEW** `laser-show.state.recovery-store-test`, with `test-files/with-temp-dir` and short `quiet-ms`/`max-wait-ms` bound through `with-redefs`:
  - `writes-after-the-quiet-time-test`
  - `a-busy-stretch-writes-by-the-max-wait-test`
  - `submits-coalesce-to-the-newest-test`
  - `clear-after-a-write-in-flight-leaves-nothing-test`
  - `discard-with-nothing-submitted-is-true-test`
  - `a-refused-write-logs-once-test`
- **NEW** `laser-show.events.recovery-handlers-test`, through `events/handle-event-pipeline`:
  - one test per row of contract § 3
  - `save-clears-the-recovery-test` (`:project/mark-clean`)
  - `open-and-new-clear-the-recovery-test`
  - `read-only-rig-writes-no-recovery-test`
- Kept green: `-n laser-show.events.rig-autosave-test`, `-n laser-show.events.menu-file-handlers-test`, `-n laser-show.events.core-test` (`every-effect-key-is-registered`).

**P3**
- `laser-show.app-startup-test`:
  - **NEW** `a-newer-recovery-is-offered-test`
  - **NEW** `an-older-recovery-is-not-offered-and-is-removed-test`
  - **NEW** `a-recovery-without-its-zip-is-not-offered-test`
  - **NEW** `a-read-only-rig-is-offered-nothing-test`
  - These call **NEW** public `app/startup-offer [state rig-path now]`, the pure step `start!` uses.
- `recovery-handlers-test`:
  - **NEW** `restore-opens-dirty-on-the-source-path-test` (`:current-file` = source, `:dirty?` true, recents name the source)
  - **NEW** `restore-of-an-untitled-show-has-no-file-test`
  - **NEW** `decline-sets-the-copy-aside-test`
  - **NEW** `a-copy-that-wont-open-is-set-aside-with-a-notice-test`
- `recovery-store-test/set-aside-keeps-the-newest-five-test` (Q2 A).
- UI (headless): **NEW** `laser-show.ui-test.dialogs-test/recovery-offer-restores-the-show-test`. Ids `recovery-offer-dialog`, `recovery-offer-restore`, `recovery-offer-decline`. It runs `start-test!` with a temp rig path and a seeded recovery dir, and each assertion is in `ui/wait-for!`.

## 9. Out of scope / alternatives considered

- **Save off the event thread (item d, 02 F7): not planned, Q4.** `mark-clean` (`history.clj:352-357`) takes the *current* state as the baseline. An async save that finishes after another edit would mark that edit clean although the file lacks it. Doing it right means:
  - `:project/mark-clean` takes the saved document as its baseline and re-derives dirty;
  - `then-queued` (`menu.clj:67-74`) and the confirm-save path (`:321-330`) wait for completion;
  - the work lands in `events/effects/files.clj` once tech-debt/04 phase 4 has moved it.

  That is M, and the gain is *unverified* (P1's as-built measures it). With P2, a slow Save no longer risks work, only latency.
- **Clean NaNs on Open or paste** (Q5 B): it changes a show quietly, and the read-back fix already covers every route.
- **A recovery write on a timer that reads `state/get-raw-state`:** no event is needed, but a write that raced a Save could leave a stale copy, because the clear wouldn't be ordered after it. The effect-plus-single-writer design orders them.
- **Debounce only, as the rig does:** steady editing would never write. Hence the max wait.
- **Recovery metadata inside the zip:** `write-project!` compares with a read of exactly `member-names` (`persistent.clj:54`, `:371`, `:445`), so a fourth member would fail its own check. Hence the `show.edn` sidecar.
- **Also on each Stream On (04 F3):** the edit-driven writes already cover it.
- **Replace or refactor (rule 12):** refactor in place. `write-project!` keeps its seam and gains one compare. The store and the middleware are new, beside their rig twins, which stay as they are.
- **Performance:** the writer is a daemon at minimum priority, off the show clock (60 Hz) and the streaming threads. A write costs one EDN pprint, zip and read-back of the show at most twice a minute (Q1 A), only while unsaved: *unverified*. A dirty show during a performance writes on the same cap, because cue toggles change `:chains`. Live drags go through `inner-pipeline` (`events/core.clj:639-647`), which has no `wrap-recovery`.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `show-recovery/p1` | `events/handlers/modulator.clj`, `state/persistent.clj` (`write-project!`) | `-n laser-show.state.persistent-test`, `-n laser-show.events.modulator-handlers-test`, `-n laser-show.services.open-sweep-test` | none |
| P2 | `show-recovery/p2` | `state/recovery_store.clj`, `events/handlers/recovery.clj` (middleware), the effects in `events/core.clj`, `app.clj` `exit!` | `-n laser-show.state.recovery-store-test`, `-n laser-show.events.recovery-handlers-test`, `-n laser-show.events.rig-autosave-test`, `-n laser-show.events.menu-file-handlers-test` | P1 (so that a NaN can't block recovery writes either) |
| P3 | `show-recovery/p3` | the offer dialog, `app.clj` `start!`/`startup-offer`, the recovery handlers, routing, domains, registry | `-n laser-show.app-startup-test`, `recovery-handlers-test`, UI `-n laser-show.ui-test.dialogs-test` | P2 |

If tech-debt/04 phase 4 lands first, the new effects go into `events/effects/files.clj` beside `:project/save`.
