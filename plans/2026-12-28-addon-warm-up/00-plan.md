# A dark warm-up at launch, with an optional part for each output driver

**Status:** In progress (2026-12-28)   **Last verified against:** `2559a0e7d`
**Depends on:** none   **Supersedes:** none   **Related findings:** `docs/PROCESS_PRIORITY.md` (a cold start isn't helped by priority)

## Start here

**The fault.** The first seconds after Stream on are the worst of a show: the JVM runs slow code until it has compiled the send path. On a Windows laptop with 96 simulated FB4s and a 20 ms lead, a cold start left queues dry 18,812 to 24,827 times, nearly all in the first 8 s. After a 60 s rehearsal, in the same JVM and at raised priority, it was 0 (one run).

**The fix.** At launch, the app runs its real streaming engine on made-up frames into sessions that reach no device. The app can warm its own code; only a driver can warm its encoder and socket code, so a driver may bring `:open-dry`.

P1a (`c01ad3d`) and P1b (`ff127fd`) are built, not merged. **Next is** P2, then P3. The contract is [01-contract.md](01-contract.md).

| Phase | What | Where |
|---|---|---|
| P1a | `:open-dry` for `:pangolin/fb4` and `:pangolin/fb3` | the Pangolin add-on, `addon-warm-up/build` |
| P1b | `:open-dry` for `:ildawave/ilw` | the ILDAWave add-on, `addon-warm-up/build` |
| P2 | The driver key, `:open-dry` for `:idn` and `:lsps`, the warm-up service, its place in `start!`, docs | this repo |
| P3 | Measured on `zulaptop`: how short it can be, and its gain | this repo, the bench branch |

P1 can land before P2: a driver key the app doesn't know is ignored (`output/driver.clj:36` checks only the ones it knows).

### Decided (the owner, 2026-12-28)

- **WU1:** by itself at every launch, in the background; the UI stays usable.
- **WU2:** Stream pressed while it runs stops it, and output starts at once.
- **WU3, its length: seconds, not a minute.** It cycles through about 60 cues, two frames each, then ends. Measured: a cold start is steady after about 2 s at 96 lasers, and minutes 2 to 13 of a cold run were no worse than a warmed one's (one run each).

**What WU3 has to get right.** The JVM compiles by how often code has run, not by how long. 120 ticks are 11,520 frames with 96 lasers but 480 with 4, so the number of dry sessions is part of the design, not the rig's own count. Each cue plays on every dry session at once. `short.plan` on the bench branch measures 2, 5 and 10 s.

## 1. Current behaviour (file:line)

- `start!` (`app.clj`) starts the show clock, not the engines. They start on Stream on: `sync!` (`backend/output_runtime.clj:141`) → `me/create-engine-for-projector` (`backend/multi_engine.clj:343`) → `se/start!` (`backend/streaming_engine.clj:754`).
- An engine is data with a driver and a frame provider: `se/create-driver-engine` (`backend/streaming_engine.clj:117`). It needs no registry entry, so one can run apart from the rig's.
- `run-engine` calls `(:open driver)` and then the pull or push loop with the session. So the driver `(assoc driver :open (:open-dry driver))` runs all of it for real, but for where the bytes go.
- `offline-render/cue-ticks` (`services/offline_render.clj:138`) gives the clock's ticks for a cue without touching show time or app state, and `me/projector-frame` (`backend/multi_engine.clj:244`) a laser's frame of one, through calibration and the safety zone.

## 2. Root cause

Nothing runs the send path before the first lit frame.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `se/create-driver-engine`, `se/start!`, `se/stop-all!` | the warm-up's engines, unchanged |
| `offline-render/cue-ticks`, `me/projector-frame` | its frames |
| `output-errors/without-reports` | keeps them out of the status |
| `events.effects.async/submit!` | the background thread |

## 4. Changes per namespace

- `laser-show.output.driver` (`:30`): `:open-dry` joins `optional-fns`.
- `laser-show.idn.driver`, `laser-show.output.lsps`: `:open-dry`, a UDP socket to a loopback socket of their own.
- `laser-show.services.warm-up` (**NEW**): `dry-config` (pure: a driver's fields and config → what `:open-dry` gets), `start!`, `stop!`. A runtime atom holds its engines.
- `laser-show.app`: `start!` starts it after the add-ons load; `stop!` stops it; `start-test!` doesn't run it.
- WU2: a `:sync` that wants an engine stops the warm-up first, on the lifecycle thread, without waiting for its sessions to close. `backend/` must not require `services/`: `app` hands `output-runtime` a no-arg fn.
- `docs/OUTPUT_DRIVERS.md` § 1.2 and a new § on `:open-dry`: the contract moves there when P2 lands.

## 5. State placement

Engines, sockets and the running flag: a runtime atom in `services.warm-up`, written by `start!`/`stop!`. Nothing in app state, nothing saved, no undo.

## 6. Events and effects

None new.

## 7. Data examples and invariants

`dry-config` for an FB4 in the rig:

| Field type | In | Out |
|---|---|---|
| `:host` | `:host "192.168.1.20"` | left out |
| `:string` | `:key-table "/keys/fb4.bin"` | left out |
| `:int` `:choice` `:boolean` | `:port 3348 :display-time :immediate` | kept |

The cues come from the open show's grid first, then the built-in default show's, then each preset alone, until there are about 60; one that throws is skipped. The frames of a tick are `me/projector-frame`'s, for a made-up rig of dry lasers with a default calibration and safety zone, so the frames stay lit and the owner's rig isn't used.

Which drivers: each one the rig uses, else `:idn` alone. ILW warms one `:format` a session, so a rig with both needs both; FB4 over legacy UDP throws and is skipped.

Invariants: no byte leaves this machine; no USB device is opened or listed; no warm-up engine is in `output-runtime/registry`, its errors aren't in the status, and E-STOP, the kill latch and the input store are untouched; after `stop!` no thread or socket of it is left.

## 8. Tests

- `output.driver-test`: a non-fn `:open-dry` is refused (a row).
- `services.warm-up-test` (**NEW**): `dry-config`'s table; a recording driver's `:open` is never called; a driver with no `:open-dry` is skipped; one that throws doesn't stop the others; `stop!` leaves no thread.
- `idn.driver-test`, `output.lsps-test`: a dry session's packets go only to loopback, the same bytes as a real one's.
- Each add-on: 01-contract.md § Tests.

## 9. Out of scope / alternatives considered

- **Frames with no light.** They would leave the lit paths uncompiled, which is what stalled every laser at the first pure blue point. Withholding the address keeps them from a laser instead.
- **A `:warm-up` fn the driver loops by itself:** each add-on would rebuild the engine's calls, and the engine's own code would stay cold.
- **A saved AOT cache:** needs its own trial with ZGC; it doesn't replace this.

## 10. Lanes

| Lane | Repo and branch | Owns | Merges after |
|---|---|---|---|
| pangolin | laser-show-pangolin-addon, `addon-warm-up/build` | the add-on's `src/`, `test/`, docs | none |
| ildawave | laser-show-ildawave-addon, `addon-warm-up/build` | the same | none |
| host | this repo, `addon-warm-up/host` | everything here but `plans/` | none |
