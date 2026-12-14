# Show recovery P1–P3: as built

**Branch:** `show-recovery/p1-p3`, from master `a59fc769`. **Lane:** recovery (alpha wave 2). Owner: all ★, 2026-12-13.

## Commits

| Commit | What |
|---|---|
| `b598d5d9` | pin: `persistent-test/a-read-back-that-differs-refuses-test` (green on the old code) |
| `983b488e` | P1: `write-project!` compares `comparable` data, a NaN equal to a NaN (Q5 A: the file holds `##NaN`) |
| `7a899c61` | P1: the Palette keeps `cue-timing/finite` numbers; a `:text` field stores the typed string (`text-or-edn` gone) |
| `2f24321d` | P1: `open-sweep-test/every-swept-show-saves-again-test` |
| `8f3ad06a` | tech-debt/12 P3 ids: `inline-edit-text` takes `:id-prefix` (`<p>-name-label`, `<p>-name-field`); footer ids `cue-chain-triggers`, `-new-show`, `-close`, `effect-chain-active`, `-triggers`, `-close`; pins for Enter and Escape |
| `7ec6bd0f` | tech-debt/12 P3 (Q3 A): a dialog header's typed name is kept on focus loss |
| `01cdd279` | tech-debt/12 P3: a list row's typed name is kept on focus loss; id `list-rename-<item-id>` |
| `f853cc4c` | style: `clojure.walk :as cwalk` |
| `f0f0b3ce` | P2: NEW `state/recovery_store.clj` |
| `834ea90e` | P2: NEW `events/handlers/recovery.clj` `wrap-recovery`, the three effects, `app/exit!` discards |
| `180bab0e` | P3: `app/startup-offer`, the handlers, NEW `views/dialogs/recovery_offer.clj`, registry, domains, `handler-owned`, UI gallery shot |
| `ff41bd02`, `56a5b5c7` | docstrings within `comments-test`'s limits; deslop |

## Tests run (focused, mac-arm)

Red first, each recorded in its commit body:
- `a-show-holding-nan-saves-test`: 4 of 7 failed on the old read-back.
- `number-list-param-keeps-only-finite-numbers-test` and `text-field-keeps-the-typed-text-test`: 5 failed.
- `every-swept-show-saves-again-test`: the NaN show refused, on the old `persistent.clj`.
- `dialogs-test/a-chain-name-typed-then-clicked-away-is-kept-test`: failed in all three dialogs.
- `cue-chain-list-test/a-row-name-typed-then-clicked-away-is-kept-test`: timed out waiting for "Closer".
- `recovery-handlers-test`: with `wrap-recovery` taken out of the pipeline, 7 of 19 failed.

Green at the end:
- Unit: `persistent-test`, `modulator-handlers-test`, `open-sweep-test`, `recovery-store-test` (9), `recovery-handlers-test` (15), `app-startup-test`, `core-test`, `rig-autosave-test`, `menu-file-handlers-test`, `ui-handlers-test`, `views.dialogs.registry-test`, `list-handlers-test`, `child-context-retention-test`, `chain-editor-subscriptions-test`, `identify-input-test`, `comments-test`, `docs-test`. The brief's grep sweep also ran these 16 namespaces (437 tests, green): `engine-wire`, `multi-engine`, `output-errors`, `output-thumbnail`, `streaming-engine`, `history-handlers`, `menu-system-handlers`, `open-recent-handlers`, `projector-handlers`, `rig-handlers`, `show-lock`, `output-watch`, `probe`, `show-clock`, `controller-setup`, `preview`.
- UI (headless): `dialogs-test` (12, including `recovery-offer-restores-the-show-test` and the recovery offer in `each-dialog-opens-…`), `cue-chain-list-test`, `main-window-test`, `timeline-toolbar-test`, `timeline-editor-test` (`name-field-renames-the-show`, `escape-cancels-a-track-rename`), `modulator-editor-test`, `app-lifecycle-test`, `rig-report-test`, `menu-bar-test`, `rig-card-test`, `fixtures-test`.
- kondo `src test scripts` and `dev`: clean. `clj -M:mac-arm:reflection`: passed, baseline unchanged.
- Not run (the integrator's): the full unit and UI suites.

## Q4: what Save costs (P1 as-built)

`persistent/write-project!` (write, read back, move), 25 runs with the first 5 dropped, at `180bab0e`. Machine: Mac OS X aarch64, 8 cores, Java 25.0.5. **Not alone:** load average 9.9, with `mediaanalysisd` at ~115 % CPU. Treat these numbers as *unverified*.

| Show | Median | Max | Zip |
|---|---|---|---|
| default show | 19 ms | 28 ms | 1.8 KB |
| default show + 10 ILDA clips (two distinct files, 2.4 MB) | 54 ms | 67 ms | 1.06 MB |

Save runs inline on the event thread, so trigger presses wait about that long. The recovery writer does the same work on its own thread, at minimum priority, at most twice a minute.

## Deviations

- **`offer [rig-path]` and `app/startup-offer [state]`** drop the contract's `now` argument. Neither uses a time: the copy's age comes from file times. `startup-offer` reads the rig path from `[:rig-file]`, and it isn't pure, since it reads the recovery folder.
- **The recovery folder** is `recovery/` beside the rig file (private `recovery-dir`). For this machine's rig that is `<app folder>/recovery` (`app-dirs`; machine-settings P1). It is no longer `~/LaserShowProjects/recovery`.
- **`:recovery/set-aside` runs on the recovery writer**, not on the effects pool. It then comes after any write in flight and before any later one. `clear!` and `set-aside!` return the writer's `Future`, which the tests wait on.
- **Decline with no rig path** (UI tests) adds no `:recovery/set-aside`.
- **The load-failed notice** names `declined-<event time>.zip`. If that name is taken in the same second, the file gets a `-2` suffix and the notice is off by that suffix.
- **Only the save-problem refusal logs once per reason.** `write-project!` still logs each I/O failure itself.
- **tech-debt/12 P3:**
  - `#timeline-show-name` became `#timeline-show-name-label`, and `timeline_toolbar_test` was updated to match.
  - The plan's optional § 10 item was not done: the 16 section-header lines in `list.clj` are still there.
  - The ids use the prefixes `cue-chain`, `effect-chain` and `timeline-show`.
- **Two test changes:**
  - `core-test`'s effect-key set gained the three `:recovery/*` keys.
  - `docs/CLJFX_STATE_MANAGEMENT.md`'s effect table gained two rows.
- **`stop!` doesn't drop a pending recovery write.** A REPL restart can still write it up to 5 s later. `exit!` discards it.

## What's left

- **Integrator:** the full unit and UI suites, and CI's Linux and Windows jobs. `recovery-store-test`'s busy-stretch test uses real threads with wide margins (a 400 ms quiet time, a 300 ms max wait, a 2 s cap). Look at it if it's red under load.
- **Hardware or manual:**
  - The offer after a real crash or force-quit.
  - Exit with unsaved work answered Discard: is the copy gone?
- **Requests for other lanes:** the release lane's Known issues gets this line (Q4 A): "Save pauses key, MIDI and vibe presses while the show file is written and checked (about 20–60 ms for a typical show; the lasers keep drawing). The recovery copy means a slow or failed Save no longer risks the evening's work."
- **Status:** `00-plan.md` is In progress. tech-debt/12-view-components P3 is built here; that plan's status is the integrator's to update.
