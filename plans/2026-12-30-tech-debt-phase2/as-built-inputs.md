# As built: inputs (01)

**Status:** Built, not merged (2026-12-30). P1 to P5, in order, on `tech-debt-phase2/inputs`.

| Commit | What |
|---|---|
| `2775cfe15` | Input settings live only in [:config] |
| `f72b598c8` | One tempo source: [:config :tempo-source] replaces two switches |
| `ce45a690f` | MIDI, OSC and LTC open whatever [:config] names and isn't open |
| `77484c4e9` | Undo's restore reads document-paths |
| `64faad9c4` | Each session field declares what New and Open do to it |

A last commit, `refactor: deslop`, reflows a docstring and adds this note.

## What the user gets

As the plan's § 2. Start Server on a busy port saves OSC on, and the button reads Stop Server; a port typed while it waits is tried at once (`:input/check-devices`). A disconnected input stays disconnected: Disconnect takes the name out of `[:config]` before its request goes out, and a check opens only what is named. A failure is logged and told when it starts, not at each 3 s try.

## Tests

- Focused unit namespaces (`clj -M:warm`): 35 namespaces, 577 tests, 0 failures, on P5's commit.
- UI, headless in a fresh JVM: `settings`, `toolbar`, `midi-clock-settings`, `keyboard-trigger`, `app-lifecycle`, `timecode-settings`: 59 tests, 0 failures, on P5's commit.
- kondo on `src test scripts`: clean. Reflection: at the baseline.
- **Red first.** P2: HIT sent a tap under MIDI Clock (`engine-test/hit-press-starts-a-pool-cue-test`). P3, new tests on the old `src`: `input-test` (Start leaves OSC on; the typed port is tried), `controller-setup-test` (a check saves and forgets nothing). P5: `persistent-test/new-and-open-keep-or-reset-each-field-test` failed on `:preview-zone-selector-open` only, for New and for Open.
- `devices-test`'s P3 cases were not run on the old `src`, which has no `:check`.
- P5's rows for E-STOP, BLACKOUT, `:latch-gen` and the test pattern pass on the old and the new `src`.
- No real device: MIDI, OSC and LTC are fakes throughout.

## Deviations

- **LTC says why it isn't open.** An input that isn't listed reads "The audio input X isn't there", a Start by hand included; "Could not open…" is now only for one that is there and refuses. `ltc/list-inputs` throws when listing fails, and the worker catches it, so a failing list is logged once too.
- **`:failed`** is a map of sets by kind, not one set of pairs, with a `:check` kind for a check that throws.
- **Stop Server** also clears the kept OSC problem.
- **LTC's label** reads "Not open: trying again" when an input is chosen and not open.
- **`status/midi-state` and `osc-state`** merge the settings with what the device reports, for the handlers and the cards.
- P2's commit left `document-paths-test` red (its literal lacked `:tempo-source`); P4's commit fixes it.

## Shared files touched

`state/domains.clj`, `state/persistent.clj` (`apply-settings`, `reset-session`), `state/history.clj` (`restore-document`, prefs), `events/core.clj` (one effect key), `status/words.clj` (`listen-failure`), `status/problems.clj` (`midi-rows`), `subs/status.clj` (`select-midi`), `vibes/engine.clj`, `services/show_clock.clj`, `views/key_triggers.clj`, `app.clj`, `README.md`, manual check H31.

**For the merge:** a `register-domain!` or a `:by-field` domain's field added by another lane without `:on-open` throws at load, naming the field.

## Left

- Integrator: `LTC_LINE_FUZZ_SEEDS=200` on `ltc-lifecycle-walk-test` (it has a `:check` step now), and the trigger walk's sweep.
- `midi/list-devices` logs an ERROR at each listing that fails, so a MIDI system that can't list at all logs every 3 s while an input is named, as it did while one was connected.
- *Unverified*: the cost of listing audio inputs every 3 s while LTC's is missing (H31 step 8).

## A slip with git stash

`git stash` is shared by all worktrees. At 19:04 this lane dropped the `points` lane's stash by position, and `points` applied this one's. Both were restored by hash. Checked after the lane's last code commit:

- The entry (`029d6032`, 33 files) and P3's commit (`ce45a690f`) are the same tree, so nothing of it was lost. At HEAD only `input/devices.clj` and `state/domains.clj` differ from it, by P4, P5 and the deslop commit.
- No commit here, nor the worktree, touches `points`' files (`animation/effects.clj`, `effects/points.clj`, its tests, the scorecard). The one file under an `animation/` folder is `test/.../show_time_test.clj`, this lane's own path change (P1, P2).

The lane used no stash after that: P5's red run put the old files back from `git show` and the new ones from copies.
