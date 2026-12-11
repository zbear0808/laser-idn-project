# Review: wave 3 UI features and misc (086de549..2cde1f6f)

Reviewer, read-only. Scope: F-1 Open Recent, F-4 Save State Debug, F-3 learn-controls, the misc lane, 1944f096.

Ran: kondo on every file in scope (0/0). `open-recent-handlers-test` and `save-state-debug-test`: 10 tests, 0 failures. Headless `learn-controls-test`: 2 tests, 0 failures. A probe for B-1 (`/tmp/w3ui/probe.clj`).

## Blocker

**B-1 `src/laser_show/events/show_lock.clj:41`: the show lock doesn't refuse `:file/open-recent`.** (Ran)
`blocked-events` has `:file/open`, `:file/open-result` and `:file/project-loaded`, but not the new `:file/open-recent`. With the lock on, File > Open Recent goes through. `handle-file-open-recent` returns `:project/load`, which runs inline on the event agent. That effect reads the zip and calls `ilda-files/admit!` for each of its ILDA files. Only then is the inline `:file/project-loaded` refused.
- The probe, with the lock on: `blocked? false`, then `zip read under lock: [/tmp/w3ui/friday.zip]`, `current-file: nil`. `:file/open`, by contrast, is refused with nothing read.
- **Why it matters:** this breaks the lock's documented contract (show_lock.clj:5-8: a project file read blocks the event agent, probes v10/v12). It also breaks its invariant that a refused event changes only the notice, because the ILDA store changes. With a dirty show, the lock also lets the unsaved-changes dialog open.
- **Fix:** add `:file/open-recent` to `blocked-events`. In `show_lock_test.clj:168`, add a case that carries a `:file-path`.

## Should-fix

**S-1 `test/laser_show/ui_test/learn_controls_test.clj:85-86, 102, 119-120, 139`: state checks after a right-click use a bare `is`, outside `ui/wait-for!`.** (Read)
- `lc-menu-item` only waits for some ContextMenu to be showing. The text "Clear Control (MIDI Ch 1 Note 36)" comes from a render that follows the trigger-map write. The earlier waits are on state, not on that re-render.
- **Fix:** `(ui/wait-for! #(= "…" (lc-item-text …)))`, and the same for the disabled checks.

**S-2 `src/laser_show/state/domains.clj`: the docs now say the wrong thing.** (Read) The requests that would fix them went to `input-state`, which isn't in this merge.
- `:78-81`: the `triggers` defstate is still there. Its docstring says the definitions are "matched by input (laser-show.triggers.bindings)", which is no longer true, and nothing reads the key.
- `:85-86`: the `:active-triggers` doc says "Map of trigger ID". It is keyed by the lookup key now (1944f096).
- `:612-617`: the `recent` defstate doesn't declare `[:recent :shows]`, which menu.clj:169 writes, and its docstring says only "where that file is".
- **Why it matters:** AGENTS.md says docstrings about changed behaviour are fixed in the same commit.
- **Fix:** apply the as-built-w3-misc and file-menu requests here, or make sure the input-state lane lands them.

**S-3: the Learn / Cancel / Clear menu items are copied in several places, and their labels disagree.** (Read)
- The copies: `trigger_bank/learn-menu-items` against `zone_map_pads.clj:95-110` and `:195-210`, `vibe_pads.clj:88-100`, and `grid_cell.clj:300-316` and `:444-456`.
- The labels: the new items say "Learn Control…" and "Cancel Learning". The zone-map pads say "Learn control…", "Cancel learning" and "Clear control". The grid says "Learn Trigger..." and "Cancel Learning Trigger".
- **Fix:** a plan item, because it crosses lanes' files. Move the pads onto `learn-menu-items`, adding a clear-event parameter, and pick one set of labels.

## Nits

**N-1 `trigger_bank.clj:88-91`: `learn-prompt-style` is a static inline style.** (Read) `.vibe-learn-prompt` and `.grid-cell-learning-badge` already exist, and CSS_COLOR_SYSTEM §4 prefers classes. Add a `.learn-prompt` class to a css module.

**N-2 `events/core.clj:349-352`: `effect-read-recent` has no catch.** (Read) An exception inside the future is lost, and the list silently stays stale. `read-file` already catches, so the risk is low. Log it, as `effect-save-state-debug` does.

**N-3: the first File-menu open shows Open Recent greyed out until the future returns.** (Read) `[:recent :shows]` isn't filled at start. `app.clj:167`, which sets `[:recent :path]`, could fill it there too.

**N-4 `jfr_profiler.clj`: there is no stop now.** (Read) With `stop-recording!` gone, a REPL recording runs (to disk, at most 100 MB) until the JVM exits. PROFILING.md could say so.

## Checked, no finding

- **F-1, the menu items:** they carry a stable event map (`:file-path`), so there is no stale closure.
- **F-1, missing files:** a file that is missing is greyed out. A file that disappears after the menu opens gets Open's "Could not open" notice. Both are tested.
- **F-1, guards and threads:**
  - `parked-request` keeps `:file-path`, so Don't Save and Save re-send it with `:force?`.
  - A recording in progress is waited for.
  - The handlers do no I/O; the read runs on a future.
  - The load runs inline, as Open's does, so it needs no `:authorized`.
  - `:recent` isn't a document root, so undo, saves and the dirty flag don't see it.
- **F-4:** the write runs on a future, there is a notice for both outcomes, and the `dev/user.clj` call is updated.
- **misc, trigger definitions:** no saved file or migration ever held `[:triggers :definitions]`, and nothing wrote it. The keyboard override list only loses definitions that nobody wrote. 1944f096 changes nothing, since no action carries `:trigger-id`.
- **misc, `:active-triggers`:** it is only ever cleaned up, never read; that is tracked as 05 QW4/QW5.
- **misc, colour helpers:** the test copies match the src functions they replace.
- **misc, docs:** PROFILING.md and QUICKSTART.md:113-121 match the JFR API that is left.
- **F-3:** the `:id`s are stable. `:shows/delete` drops the show's bindings (shows.clj:388).

VERDICT: 1 blocker, 3 should-fix, 4 nits
