# Review: wave 3, input-state lane + Open's :input/sync (`b9038680..15ae89f3`)

Reviewer, read-only. Worktree `consolidation2-integration`, branch `consolidation2/integration` at `15ae89f3`.

**What I ran:** kondo on the changed src files and `controller_setup_test.clj` (0/0). `-n laser-show.state.controller-setup-test` (11 tests, 75 assertions, green). `-n laser-show.state.persistent-test -n laser-show.services.open-sweep-test` (59 tests, 451 assertions, green). Two scratch probes (`/tmp/rv-w3/probe.clj`, `p2.clj`), which call `apply-loaded-project` and `:input/sync` on the pre-F2 fixture with bad values put in.

VERDICT: 0 blockers, 4 should-fix, 4 nits

## Should-fix

**S1. Open now refuses a show whose `[:config :window]` isn't a map** (`src/laser_show/state/persistent.clj:264`, `with-setup-in-use`). *Ran.* `checked-project-files` only checks that `[:config]` is a map. `replace-document`'s merge-with keeps a loaded `:window "abc"` or `:window 5`, and then `(update-in [:config :window] merge …)` throws a ClassCastException (probe). Before this change the show opened: `root.clj` used `(:width "abc" 1200)`. Now Open says "can't be opened", and the reopen at start-up fails too (`app.clj:175`), because `with-saved-window-size` guards with `map?` but `apply-loaded-project` doesn't. This is tier 2: a file that opened before must still open. **Fix:** `(assoc-in s [:config :window] (merge (when (map? w) w) size))`, plus an open-sweep or controller-setup row with `:window` as text or a number.

**S2. `:input/sync` throws on an OSC mapping value that is a list** (`src/laser_show/events/handlers/input.clj:226`, `mapping?`). *Ran.* The arg vector destructures `{:keys …}` before the `(map? mapping)` check. Seq destructuring of an odd-length list throws IllegalArgumentException (`(mapping? ["/a" '(1 2 3)])` throws). An even-length list gets through as a "mapping". So with a hand-edited `:address-mappings {"/a" (1 2 3)}`, the sync at start-up or after Open throws, and none of the setup is applied, MIDI included. That breaks open-sweep's stated contract ("no … :input/sync may throw"). **Fix:** take `[address mapping]` and destructure only after `(map? mapping)`. Add a list-valued case to `sync-leaves-out-a-saved-value-settings-couldnt-make-test`.

**S3. A `:save?` result that arrives after New or Open writes into the new show** (`input.clj:118`, `:141`, `:173`, `with-saved`). *Read.* `latest?` only compares request ids. Take a Connect, Auto-Connect or Start Server whose result comes back after New, or after an Open whose sync asked for nothing (`connect?` false because the status hadn't caught up yet). Its result is still the latest, so it saves `:devices` or `:enabled?` into the new show. That marks the show unsaved right after it opened, and saves a device the show never named. It needs a click inside the worker's latency (CoreMIDI listing plus a port open), but the repo already has the primitive. **Fix:** stamp `:save?` requests with `h/for-document`, and save only when `h/same-document?`.

**S4. Open silently disconnects the operator's inputs and stops their OSC server when the opened show saved none** (`input.clj:263-277`). *Read.* Every show saved after F-2 has `:devices` (the domain default `#{}`), so it counts as "its own setup". Here is a case: a show is made on a laptop with no controller, and opened at the venue after Connect. `connect?` is true, and `:only? []` closes the controller. OSC `:enabled? false` stops a running server the same way. No notice is shown (only "not found" errors are). This is the as-built's design, but it is the "disconnects at the wrong time" case, mid-gig. **Fix (owner decision):** either (a) a notice naming what sync disconnected or stopped, or (b) treat an empty saved `:devices` as "keep the inputs in use" and disconnect only inputs the show doesn't name when it names at least one.

## Nits

**N1. A finite positive window size can still be unusable** (`persistent.clj:428-439`). *Read.* The start opens at a saved `:width 1` or `1e6`. Clamp it to a minimum (e.g. 400×300) and to the screen's visual bounds. A maximized window's size is also saved and reopened unmaximized, and the OS's own full-screen button may record the full-screen size: `report-fullscreen-changes!` and the size listeners fire in no set order (*unverified*).

**N2. `:only?` isn't idempotent with `find-device`'s substring fallback** (`input/devices.clj:110-133`). *Read.* Say the saved name is `"APC40"` and the input present is `"2- APC40"`. `disconnect-others!` closes that input, then `connect-named!` reopens it by substring. Status never equals the saved set, so every sync (each Open) closes and reopens the port and dispatches a retire. **Fix:** resolve the targets with `find-device` first, then disconnect the inputs that aren't among the resolved names.

**N3. Sync's MIDI retire goes out before the worker closes the input** (`input.clj:268-273`). *Read.* Settings' Disconnect retires on its result (`:146`). A press that arrives in between can stay held after the input is gone. **Fix:** retire on the sync's `:input/midi-connected` result when it dropped inputs.

**N4. The as-built is stale** (`plans/.../as-built-w3-input-state.md`, "Left"). It still says "Open doesn't send `:input/sync` yet", which `15ae89f3` fixed. Also, `08-device-sessions.md:86-87` has a doubled blank line.

## Checked, fine

- (1) The pin fixture: old shows open clean with their bindings, and the setup in use is unchanged. `with-setup-in-use` reads the raw file data, not the merged config, so the defaults' `:devices` doesn't count as the show's own setup. Bad `:midi`/`:osc` values (NaN, Inf, text, out of range, wrong type) are left out of the live setup (probe: `:devices "abc"`, `:channel-filter [NaN 99]`, `:port ##Inf`/`70000`). No per-tick path reads `[:config :midi]`/`[:config :osc]`.
- (2) `:midi` and `:osc` are `prefs-config-keys`: not undoable, and `restore-snapshot` keeps the current ones, so undo can't put the live devices and the slot out of step. A resize touches only `[:ui]`, so it doesn't mark the show unsaved. Connect marks it unsaved only when the connected set changes.
- (3) Device work goes only through registered effects (`:input/midi-connect` and the OSC start/stop effects). The worker is serial and superseded results are dropped. A repeated sync sends the same requests again, which do no harm.
- (4) The setter inlines behave the same; the only addition is the slot write. `osc-start`'s port has no `or` default and reads the domain default (9000).
- (5) `resources/default-show/project-metadata.edn`: only the `:osc` and `:midi` slots are removed.
- (6) `[:ui :window-size]` is session only; Save merges it in; full screen is excluded; the start-up read keeps only finite positive values.
- (7) `15ae89f3`: `:dispatch-n [djlink/sync input/sync]`, with `remember-recent` kept. New needs no sync (it keeps the setup).
