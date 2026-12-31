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
- *Unverified*: the cost of listing audio inputs every 3 s while LTC's is missing (H31 step 8).

## A slip with git stash

`git stash` is shared by all worktrees. At 19:04 this lane dropped the `points` lane's stash by position, and `points` applied this one's. Both were restored by hash. Checked after the lane's last code commit:

- The entry (`029d6032`, 33 files) and P3's commit (`ce45a690f`) are the same tree, so nothing of it was lost. At HEAD only `input/devices.clj` and `state/domains.clj` differ from it, by P4, P5 and the deslop commit.
- No commit here, nor the worktree, touches `points`' files (`animation/effects.clj`, `effects/points.clj`, its tests, the scorecard). The one file under an `animation/` folder is `test/.../show_time_test.clj`, this lane's own path change (P1, P2).

The lane used no stash after that: P5's red run put the old files back from `git show` and the new ones from copies.

## Fix round

From `review-inputs.md` (`835d313d8`, `b5d4ada1a`) and `review-structure.md` (`314c55db8`). Each finding held.

| Finding | What was done |
|---|---|
| inputs 1: a busy OSC port leaks | `open-server!` binds and closes a plain socket first, so a busy port starts no thread. It then makes osc-clj's peer and binds it itself, not through `osc-server`. **A port taken between the two is cleaned up, not only bounded:** the peer is stopped, bound to any free port so its listening thread ends, joined and closed. Its sending thread, which osc-clj polls every 10 s, ends within that: at most 4 at a 3 s try |
| inputs 2: LTC that stops at once | A reader that ends before 200 chunks (about 1 s) is a failure, told once. The wait grows: 2, 4, 8, then 10 checks (30 s). "Works again" is told once it has read 200 chunks. A line opened again keeps the position heard before (`ltc/reopened!`) |
| inputs 3: Link's switch | The derived value is merged last. `clean-settings` drops the keys the defaults don't have, for the five inputs, the CDJ network and timecode |
| inputs 4: a MIDI list that fails | `list-devices` throws: the check logs it once until it works. Refresh and Connect log it and get an answer |
| docstrings | The six are within the cap, checked in a fresh JVM |
| structure 1 | `:clock-transport?` and `:mmc?`, and also `[:djlink :enabled?]`, `[:midi :clock-input]` and `[:timecode :mtc-input]`, which it missed too |
| structure 3 | `:input/check-devices` is in the effects table |
| structure 5 | The second defaults go, with `midi-enabled?`; `clean-settings` alone checks the saved MIDI names |
| structure 7 | `:timing/choose-tempo-source {:source :fx/event}` for both cards' boxes; the toolbar's toggle stays |
| structure 9 | Dropped: `open-and-new-stop-the-test-pattern-test`, `session-reset-clears-vibe-runtime-test`, the search test but for "never set", and the New and Open lines of a vibes, a projector, a problems and two recording tests. Kept: `dark_contract_test`'s R16, the show lock's, and the learn, trigger and notice tests, which go through the handlers |

**Red first**, with the fix taken out: the OSC test (threads left, sockets open), the LTC test (46 opens in 0.6 s, a report each), `input-settings-contract-test` (unknown keys, then the switches), the MIDI list test (4 log lines for 1). Link's switch (`subs/input-test`, with the derived value merged first again).

**On the merge with integration (`4671bc3db`):** 861 focused unit tests, 0 failures; `comments-test`, `docs-test`, `or-defaults-test` and four of the lane's namespaces in a fresh JVM, 101 tests, 0 failures; the six UI namespaces, 59 tests, 0 failures; kondo clean, reflection at its baseline. The merge had no conflict.

**Known limits.** An input that reads for over a second and then dies, again and again, is still opened and told each time. The reader thread's own "stopped reading" warning is logged for the first death only, which no test counts.
