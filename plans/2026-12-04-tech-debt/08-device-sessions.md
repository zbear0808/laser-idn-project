# Device sessions: one worker for Link, the CDJ network and MIDI/OSC, and no sleeping loops

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** cdj-follow-gaps/G1 (phase D only)   **Supersedes:** none   **Related findings:** I1, I2, I6, I7, I8; 05 #6, #17, QW6 steps 3–5 (item 3.10), M3 (item 2.5), L3; honest-status decision 6 and P2

## Start here

**The owner question (tier 2, phase D):** "Must the CDJ network, and a DJ's Pro DJ Link setup made before this change, see exactly what they see today?" ★ Yes (decision 1).

- **Tier.** Phase D is tier 2 by the planning guide's rule 2 (Pro DJ Link, where the app joins the DJ's network as a player: `input/djlink.clj`) and rule 3 (beat-link). Phases A–C are tier 1: rule 2 names IDN, LSPS and Pro DJ Link, rule 3 names beat-link, and neither names beat-carabiner, Carabiner's line protocol, javax.sound.midi, osc-clj or Jamepad; rule 4 is the output driver's lifecycle. Nothing here is on the safety list or an outside oracle, so no `Safety-reviewed:` or `Oracle-change:` trailer. No file in `animation/`, `routing/` or `services/frame_service.clj` changes, so no contact sheet.
- **Phase D's frozen contract.** The doc: `input/djlink.clj`'s ns doc gets each request's seam calls as EDN (§ 7.3). The pin: § 7.3's golden, committed alone and green on the old code before any change. The version: none applies, as nothing of ours on a wire or in a file changes; a change to the seam calls would be a plan of its own.
- **What it does.** The worker lifecycle that `input/devices.clj`, `input/link.clj` and `input/djlink.clj` each write out (§ 1.1) becomes one NEW helper, `laser-show.input.owner`. The two device polls park on `common.timing/park-until`, so both `Thread/sleep` exemptions go. The gamepad loop becomes a pure step and a thin loop. Every log in a catch keeps its throwable. This plan builds the Link part of item 3.10's 05 QW6 (steps 3–5). It builds neither item 2.5 nor honest-status P5's MIDI poll; § 7.4 says how the worker takes either.
- **What doesn't change.** Each owner's public fns (names, args, returns) and the events they send; the effects that call them (`events/core.clj:567-576`, `:614-621`, `:625-632`); the beat-link seam (`input/djlink.clj:196-280`) and its listeners (`:351-392`); the one line sent on Carabiner's query connection (`phase-at-time <us> 1`, `input/link.clj:293`); app state.
- **Nothing is built.** Next is the answers below, then phase A. Read § 1, then § 7.

### Decisions for the owner

"All ★" is a complete answer.

1. **The CDJ network (phase D).** ★ Yes, it sees exactly what it sees today: phase D moves only the thread work around the seam. The seam fns, the listeners, the coalescer's `changes` (`djlink.clj:397-413`) and every status map stay, held by § 7.3's golden, committed first. *Otherwise:* the device wait may also listen for beat-link's `deviceFound` instead of polling `DeviceFinder`, a new use of beat-link that needs manual check H9 on real players before it merges.
2. **The gamepad's loop (phase C).** ★ Its own thread, parked with `park-until`: a stop ends it within one 5 ms park, and its loop tests stay as they are (`gamepad_test.clj:69-97`, `:198-217`). It wakes about 4 times per 16 ms poll instead of once, and 20 times per 100 ms while gamepads are off (`common/timing.clj:87-104`); the cost is *unverified*, and the show clock and every engine already wait this way. *Otherwise:* run it on a worker, re-armed with each step's delay, so all four owners share one shape, with both loop tests rewritten; or keep `Thread/sleep` and its exemption.
3. **A failure that repeats every tick or check** (`gamepad.clj:149`, every second while the read fails; `link.clj:264`, every check while Carabiner's port refuses). ★ The first of a run is logged at today's level with its throwable, the rest of the run at DEBUG, and one INFO line says when it works again, after how many failures. *Otherwise:* the throwable every time (a stack trace a second); or as today, a message a second without the stack.
4. **Unused pure fns in these files** (§ 1.5). ★ Delete them in phases A and B, with the three link tests that test only them; git keeps `midi-note-name` for a later label. *Otherwise:* keep them.
   **Done** (consolidation wave 3, `consolidation2/input-state`, D2): every name in § 1.5 is gone, with the five link tests of them, and so are the one-line setters (consolidation 04 #3: midi `enable`, `disable`, `set-channel-filter`; osc `remove-address-mapping`, `set-mappings`, `load-default-mappings`; link `enable-sync`, `disable-sync`), each now its handler's own `assoc`. Phases A and B build no deletion.

### Phases

| Phase | Branch | What | Tier | Size | Merges after |
|---|---|---|---|---|---|
| A | `tech-debt/08-owner` | `input.owner` (NEW) and the MIDI/OSC worker on it; their logs; decision 4 in midi and osc | 1 | M | – |
| B | `tech-debt/08-link` | the Link thread on a worker; 05 QW6's Link parts; its logs | 1 | S–M | A |
| C | `tech-debt/08-gamepad` | `poll-step`, the loop on `park-until`, its logs; the gamepad exemption goes | 1 | S | – |
| D | `tech-debt/08-djlink` | the golden first; the device wait on `park-until`; the worker on `input.owner`; the djlink exemption goes | 2 | M | A, cdj-follow-gaps/G1 |

## 1. Current behaviour

### 1.1 One lifecycle, written three times (I2: confirmed, Read)

| Piece | `input/devices.clj` | `input/link.clj` | `input/djlink.clj` |
|---|---|---|---|
| `!runtime`, `{:state :generation :executor}` | `:52-56` | `:200-205` | `:121-125` |
| the lock | `:58` | `:207` | `:144` |
| `current?` | `:67-72` | `:216-221` | `:431-436` |
| the first request makes the worker; none after `release!` | `submit!` `:227-246`: a single-thread executor, "input-devices" | `connect!` `:487-508`: a `ScheduledThreadPoolExecutor`, "link-carabiner", two policies (`:503-504`) | `submit!` `:557-585`: a single-thread scheduled executor, "djlink" |
| run only while current, catch, log | `run-request!` `:211-219` | `run-connect!` `:469-479` | `run-request!` `:543-549` |
| `daemon-factory` | `:221-225` | `:481-485` | `:551-555` |
| `open!` | `:251-257` | `:510-516` | `:590-596` |
| `release!`: bump and close under the lock; `shutdown`, wait, `shutdownNow` | `:264-274` | `:526-536` | `:603-614`, clearing `!wanted` under the lock (`:608`) |
| scheduling that checks the generation | none | `schedule!` `:344-357`: a refused schedule is nil | none: the coalescer is scheduled raw (`:515-517`) |

`current?`, `daemon-factory` and `open!` are the same three times; the rest differ in names, threads and log sentences. The other atoms are each owner's own state and stay: devices' `!registry` (`:46-50`), link's `!connection` and `!query` (`:184-198`), djlink's `!positions`, `!snapshot`, `!sent`, `!active`, `!wanted` and `!simulated` (`:104-142`). The lead's counts (seven atoms, three, two, each with a lock) are right; only `!runtime` and the lock are the shared pattern.

The copies have drifted once (Read). If `release!` shuts djlink's executor down between a start's online check (`:510-513`) and its coalescer's schedule (`:515-517`), the schedule throws `RejectedExecutionException`: `run-request!` logs an ERROR with a stack (`:548-549`), no online status goes out, and `release!` takes the connection down (`:615`). The outcome is right and the log isn't. Link's `schedule!` returns nil there (`:356-357`).

**I8 is false** (Read). MIDI and OSC already share one owner, `input.devices`: one worker and one registry. `midi.clj:146-183` and `osc.clj:171-199` are only each library's open and close, called from `devices.clj:119-182`. The gamepad has a lifecycle of its own (`gamepad.clj:162-214`: a thread, a `running` atom, no generation), which suits a loop that takes no requests (decision 2).

### 1.2 Sleeping loops (I1: confirmed, Ran)

kondo with the exemptions (`.clj-kondo/config.edn:108-111`) set back to `:error` reports exactly three: `gamepad.clj:143` (the poll interval: 16 ms, or 100 ms while off, `:41-43`), `gamepad.clj:151` (the 1 s backoff after an error) and `djlink.clj:461` (`await-devices!`: `device-count` every 100 ms for up to `device-wait-ms`, 5 s, `:54-56`, `:451-461`). kondo on `src/laser_show/input` as configured: 0 errors, 0 warnings (Ran).
- A `:stop` or `release!` ends the device wait at its next check, up to 100 ms later (`stop-while-waiting-for-devices-test` allows 1.5 s, `djlink_test.clj:166-176`). An interrupt (`release!`'s `shutdownNow` after its timeout, `:612-614`) throws out of `Thread/sleep`, and `go-online!` makes it `{:cancelled? true}` (`:477-478`), with the thread's interrupt flag cleared.
- The app's other waits use `common.timing/park-until` (`common/timing.clj:92-104`: it parks at most 5 ms at a time and returns once `keep-waiting?` is false): `services/show_clock.clj:352`, `backend/streaming_engine.clj:563`, `:573`, `:704`, `:719`.

### 1.3 The gamepad loop (I6: confirmed, Read)

`poll-loop` (`gamepad.clj:127-156`): one try (`:138-154`) reads, diffs, dispatches, sleeps and moves the baseline. Its Exception catch sleeps 1 s in a nested try (`:148-154`). An InterruptedException in either becomes `::stop` (`:145-147`, `:153-154`), checked at `:155`. The error is logged as its message only (`:149`). The diff and the baseline are already pure (`diff-controller-states`, `:55-87`; `next-poll-baseline`, `:89-108`). Tests run the private loop on the test thread with the read and both intervals redefined (`gamepad_test.clj:69-97`), and on a thread over a proxy manager (`:198-217`).

### 1.4 Logs that drop the throwable (I7: corrected, Read)

The lead's counts are every `catch` (link 9, djlink 6, midi 6, gamepad 5, osc 3 rather than 4, devices 3), not the ones that drop the throwable. These do:

| Site | Today | How often |
|---|---|---|
| `link.clj:264` (`open-query!`) | WARN, message only | each check (1 s) while Carabiner's port refuses |
| `link.clj:312` (`query-phase!`) | DEBUG, message only | each failed query |
| `midi.clj:32`, `:153`, `:155`, `:158` | message only | once per listing or close |
| `osc.clj:178`, `:182` | message only | once per close |
| `devices.clj:147`, `:181` | `ex-message` only | once per request |
| `gamepad.clj:149` | ERROR, message only | every second while the read fails |
| `gamepad.clj:182`, `:213` | message only; `:213` is SDL failing to load | once |

`link.clj:231` and `:545` pass the throwable and then its message again. `djlink.clj:482` logs only the message for `port-in-use`, the expected "rekordbox runs here" case, and `:483` keeps the stack for the rest: it stays. The silent catches stay too: closing a socket (`link.clj:241`, `:263`), a schedule refused after `release!` (`:357`), an interrupt as a cancel (`djlink.clj:477`).

### 1.5 Link's leftovers (05 QW6 steps 3–5: confirmed, Read), and unused fns

**Done:** the deletions below (decision 4), in consolidation wave 3; `link/connected?` and the deslop pass's names went earlier. `enable-link!`/`disable-link!` and `stop-checks!`'s hint are still phase B's.


- `link/connected?` (`link.clj:621-627`) is deprecated, with no caller outside `link_test.clj:48-56`.
- `enable-link!` and `disable-link!` (`:556-581`) take and return the link map, and log (`:568`, `:571`, `:579`). Their one caller is `handle-timing-link-toggle` (`events/handlers/timing.clj:340-342`), named again in a docstring (`:399`).
- `stop-checks!` hints a `some->` form (`:372`), whose expansion drops the hint, so `.cancel` reflects: `link.clj`'s 1 in `test-resources/reflection-baseline.edn:14`.
- No caller in `src/`, `dev/` or `test/` (grep): midi's `connected-devices` (`:185-188`), `clear-channel-filter` (`:202-206`), `initial-state` (`:233-243`), `midi-note-name` (`:249-255`) and `midi-cc-name` (`:257-282`); osc's `server-running?` (`:201-204`), `get-port` (`:206-209`), `set-address-mapping` (`:215-221`), `get-mappings` (`:241-244`, used only by `mapping-summary`), `initial-state` (`:271-279`), `format-address-mapping` (`:285-295`) and `mapping-summary` (`:297-304`). Link's `carabiner-connected?`, `link-enabled?` and `sync-enabled?` (`:587-595`, `:615-618`) have tests and no caller.

### 1.6 State (Read)

Every native handle and thread is in a runtime atom, which is right (`docs/CLJFX_STATE_MANAGEMENT.md:21`), and app state gets plain status by events. Nothing should move into app state:
- `!wanted` (`djlink.clj:133-137`) is set on `submit!`'s thread under the lock, before the worker sees the request, so a `:stop` cancels a start that is still waiting (`:438-440`, `:575-578`). App state's `[:backend :djlink :session]` comes an event later.
- `!simulated` (`:139-142`) refuses a `:start` at once (`:569-571`) and makes `set-simulated!` throw while beat-link runs (`:182-186`); `[:backend :djlink :simulated?]` (`state/domains.clj:598-608`) mirrors it for the UI.
- `!positions` is written at listener rate and read by the show clock at 60 Hz (`:104-109`). `djlink_sim.clj:31` (`!sim`; `:38` is its lock, not an atom), `mtc.clj:210` (the decoder, 100+ writes a second, `mtc.clj:8-12`) and `gamepad.clj:162` (the SDL manager and its thread) are right as they are.

## 2. Root cause

Each owner copied the one before it, because no helper held the lifecycle, so a fix in one copy (Link's guarded `schedule!`) never reached the others. The `Thread/sleep` ban's message points at the show clock and `:dispatch-later` (`.clj-kondo/config.edn:50`), neither of which fits a device poll, so the two polls were exempted (`:108-111`) instead of moved onto `park-until`. The message-only logs are one site's habit, copied to the next.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `common.timing/park-until` (`common/timing.clj:92-104`) | both waits, with "still running" or "still wanted" as `keep-waiting?` |
| Link's executor and its two policies (`link.clj:502-504`) | every worker's executor |
| Link's `schedule!` (`:344-357`) | becomes `owner/schedule!`, with its generation check and its nil for a refused schedule |
| the three `current?`, `open!` and `release!` bodies (§ 1.1) | become the worker's |
| `diff-controller-states`, `next-poll-baseline` (`gamepad.clj:55-108`) | `poll-step` composes them, unchanged |
| `with-fake-beat-link` (`djlink_test.clj:43-55`); `midi-source`, `with-carabiner`, `with-phase-server` (`test/laser_show/input/fixtures.clj:78-123`, `:138-191`, `:250-285`) | the pins and the new tests: no device, socket or daemon is real |
| `clojure.tools.logging.test`'s `with-log` and `logged?`, which matches a throwable class (used at `link_test.clj:303`, `devices_test.clj:320`) | the log tests |

## 4. Changes per namespace

**Phase A**
- `laser-show.input.owner` (NEW): a device owner's worker. `make [thread-name]` returns a worker, `{:name :lock :runtime}`; `state [worker]`; `current? [worker generation]`; `submit! [worker f]`, where `f` gets the generation it was queued at; `schedule! [worker generation delay-ms period-ms f]`, once when the period is nil; `open! [worker]`; `release! [worker timeout-ms closing]`, where `closing` runs under the lock with the bump. Its ns doc carries § 7.1. Why NEW: three copies (§ 1.1), one already drifted, and item 2.5's watch would need scheduling on the devices worker, which only Link's copy has.
- `laser-show.input.devices` (existing): `!runtime`, the lock, `current?`, `daemon-factory`, `open!`'s body, `submit!`'s queueing (`:239-246`) and `release!`'s first half (`:265-274`) become a `worker` var (NEW, made as "input-devices") and the helper's fns. `keep!` (`:74-82`) checks `owner/current?` under the worker's lock. `run-request!` keeps its catch. `:147` and `:181` keep their throwable. The ns doc (`:1-32`) names the worker.
- `laser-show.input.midi`, `laser-show.input.osc` (existing): § 1.4's sites keep their throwable (decision 4's deletions are done; `midi.clj` has no baseline entry left).
- `docs/CLJFX_STATE_MANAGEMENT.md:21` (Lifetimes): names `input/djlink.clj` beside the other owners, and the worker from `input/owner.clj`.

**Phase B**
- `laser-show.input.link` (existing): `!runtime`, the lock, `current?`, `schedule!`, `daemon-factory`, `connect!`'s queueing (`:499-508`), `open!` and `release!`'s first half (`:526-536`) become `worker` ("link-carabiner") and the helper. `forget!`, `closed!`, `register!`, `connect-now!` and `query-connection!` lock the worker's lock; `register!` and `check-soon!` (`:359-365`) schedule with `owner/schedule!`; `stop-checks!` hints the deref'd future in a local (`:372`). `connected?` and its three siblings are gone (decision 4, done). `enable-link!` and `disable-link!` become `enable-link` and `disable-link`, without their three log lines: a fn a handler calls returns data, and Settings shows Link's switch. `:231` and `:545` drop the repeated message; `:264` follows decision 3; `:312` stays at DEBUG, with its throwable. The ns doc's connection paragraph (`:27-54`) names the worker.
- `laser-show.events.handlers.timing` (existing): `:341-342` call the new names; the docstring at `:399` too.
- `test-resources/reflection-baseline.edn`: `link.clj`'s entry (`:14`) goes.

**Phase C**
- `laser-show.input.gamepad` (existing): `poll-step` (NEW, public, pure): `[baseline enabled? sample]` returns `{:emit :baseline :delay-ms}`. `poll-loop` keeps its args, `[manager dispatch-fn enabled-fn running]`: each pass reads (nothing while off), steps, dispatches and parks with `park-until` for `:delay-ms`, while `running` is true and the thread isn't interrupted; one try a pass, and no `::stop`. `error-backoff-ms` (NEW private def, 1 000: the `1000` at `:151`). Logs: `:149` by decision 3, `:182` and `:213` with their throwable.
- `.clj-kondo/config.edn:110` goes, and the comment above it (`:108-109`) names only the CDJ worker, or goes if D merged first.

**Phase D**
- `laser-show.input.djlink` (existing): `await-devices!` takes a `keep-waiting?` fn instead of `session generation` (`go-online!` passes its start's `wanted?`, `:438-440`), parks with `park-until` between its 100 ms checks, and takes an interrupt as a cancel, clearing it. `!runtime`, the lock, `current?`, `daemon-factory`, `open!`, `submit!`'s queueing (`:579-585`) and `release!`'s first half (`:604-614`, with `!wanted`'s reset as its `closing`) become `worker` ("djlink"). The coalescer (`:515-517`) goes through `owner/schedule!`. The ns doc's seam paragraph (`:38-40`) gets each request's seam calls as EDN (§ 7.3): the contract doc.
- `.clj-kondo/config.edn:111` goes, with what is left of the comment at `:108-109`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| a worker's runtime, `{:state :generation :executor}` (today's `!runtime` shape) | a runtime atom in each owner's `worker` var (NEW) | `owner/submit!`, `open!` and `release!`, under the worker's `:lock` | no |
| `:query-failures` in Link's `!connection` value (NEW): failed query opens in a row | runtime atom (`link.clj:184-191`) | the Link thread (`query-connection!`); each connection starts at 0 | no |
| the gamepad loop's failures in a row (NEW) | a `loop` local in `poll-loop` | the `gamepad-poll` thread | no |

Nothing new in app state, and nothing moves there (§ 1.6).

## 6. Events and effects

None is added or changed. These stay as they are:

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:link/connect` (`events/core.clj:1220`; `:567-576`) | yes | `events/handlers/timing.clj:381`, `:393` | effect: `link/connect!` |
| `:input/midi-list` … `:input/osc-stop` (`events/core.clj:1224-1228`; `:614-621`) | yes | `events/handlers/input.clj:100`, `:117`, `:125`, `:144` … | effect: `devices/submit!` |
| `:djlink/start`, `:djlink/stop` (`events/core.clj:1230-1231`; `:625-632`) | yes | `events/handlers/djlink.clj:129`, `:133`, `:169` | effect: `djlink/submit!` |
| `:timing/carabiner-connected`, `:timing/link-bpm-changed`, `:timing/link-peers-changed`, `:timing/align-to-link-beat` | yes | the Link thread (`link.clj:112`, `:115`, `:340`, `:406`, `:452-467`, `:479`) | handlers |
| `:input/midi-listed`, `:input/midi-connected`, `:input/midi-disconnected`, `:input/osc-started`, `:input/osc-stopped` | yes | the devices worker (`devices.clj:198-209`) | handlers |
| `:djlink/status`, `:djlink/decks` | yes | the djlink worker (`djlink.clj:409-412`, `:520`, `:527`, `:535`, `:541`); `submit!` (`:570`) | handlers |
| the gamepad's `:trigger`, `:trigger-release` and `:control-change` inputs | yes | `gamepad-poll`, to `router/dispatch!` (`app.clj:291`) | router |

## 7. Data examples and invariants

### 7.1 The worker

```clojure
(owner/make "input-devices")
;; => {:name "input-devices" :lock <Object> :runtime <atom>}
;; the runtime: as made; after the first submit!; after release!; after open!
{:state :idle :generation 0}
{:state :open :generation 0 :executor <ScheduledThreadPoolExecutor, 1 daemon thread "input-devices">}
{:state :closed :generation 1}
{:state :idle :generation 1}
```

| Runtime before | Call | Runtime after | Returns, and what runs |
|---|---|---|---|
| idle, gen 0 | `(submit! w f)` | open, gen 0, an executor | `true`; `(f 0)` on "input-devices", with the caller's bindings |
| open, gen 0 | `(submit! w f)` | the same | `true`; `f` after the tasks queued before it |
| open, gen 0 | `(schedule! w 0 250 250 f)` | the same | a `ScheduledFuture`: `(f)` every 250 ms |
| open, gen 0 | `(schedule! w 3 0 nil f)` | the same | nil: generation 3 isn't current |
| open, gen 0, a task running | `(release! w 1000 closing)` | closed, gen 1 | `true` once the running task ends within 1 000 ms, else `false` after interrupting it; queued and scheduled tasks dropped; `(closing)` ran under the lock with the bump |
| closed, gen 1 | `(submit! w f)`, `(schedule! w 1 0 nil f)` | the same | `false`, nil: nothing runs, and the owner logs its own "dropping" line |
| closed, gen 1 | `(open! w)` | idle, gen 1 | nil |
| idle, gen 1 | `(release! w 1000 nil)` | closed, gen 2 | `true`: no thread to wait for |

- **O-1** A task queued or scheduled at generation g runs its body only while `(current? w g)`: nothing asked for before a `release!` keeps what it opens, with each owner's own check unchanged (`devices.clj:74-82`, `link.clj:441-467`, `djlink.clj:510-513`).
- **O-2** One daemon thread per worker, named as made, started by the first `submit!`, so tests without an app can use an owner before any `release!` (`devices.clj:29-32`).
- **O-3** Tasks run one at a time, in submission order, with the submitter's bindings (`bound-fn*`, as all three do now).
- **O-4** After `release!`, `submit!` is false and `schedule!` is nil until `open!`.
- **O-5** A task's throw is logged with its throwable under the worker's name, and stops neither the worker nor a periodic schedule. An owner that answers a failure keeps its own catch (`run-connect!`'s `:connected? false`, `link.clj:477-479`).
- **O-6** `release!` is idempotent and never throws, and every call moves the generation on. Queued and delayed tasks are dropped at once (Link's policies, `link.clj:503-504`) where the devices and djlink executors ran them as no-ops (`current?` false): the same effect outside.
- **O-7** Each owner's own checks and `owner/submit!` hold the worker's one `:lock` (Java's monitors are re-entrant); `release!` waits for the thread outside it, as all three do now.

### 7.2 The waits and the logs

The device wait, `device-count` checked every 100 ms:

| `device-count` | The start still wanted | Interrupted | Returns | When |
|---|---|---|---|---|
| 1 | yes | no | `:found` | at once |
| 0, then 1 | yes | no | `:found` | at the next 100 ms check |
| 0 | yes | no | `:none` | at `device-wait-ms` |
| 0 | no (a `:stop`, a `release!`) | no | `:cancelled` | within one park, ≤ 5 ms (today ≤ 100 ms; read, not measured) |
| 0 | yes | yes | `:cancelled`, the flag cleared | at once |

`poll-step`, its events written as the tests summarise them:

| baseline | enabled? | sample | `:emit` | `:baseline` | `:delay-ms` |
|---|---|---|---|---|---|
| `{}` | true | `{0 {:buttons {:a true} :axes {:left-x 0.5}}}` | `[[:trigger [0 :a]]]` | `{0 {:buttons {:a true} :axes {}}}` | 16 |
| `{0 {:buttons {:a true} :axes {}}}` | false | `{}` | `[[:trigger-release [0 :a]]]` | `{}` | 100 |
| `{0 {:buttons {} :axes {:left-x 0.6}}}` | true | `{0 {:buttons {} :axes {:left-x 0.604}}}` | `[]` | unchanged | 16 |
| `{0 {:buttons {} :axes {:left-x 0.6}}}` | true | `{0 {:buttons {} :axes {:left-x 0.8}}}` | `[[:control-change 0 :left-x 0.8]]` | `{0 {:buttons {} :axes {:left-x 0.8}}}` | 16 |

A run of failures (decision 3 ★), the gamepad's; Link's failed query opens go the same way, counted per connection:

| Pass | Read | Logged | Baseline after | Parks |
|---|---|---|---|---|
| 1 | ok | – | b1 | 16 ms |
| 2 | throws | ERROR "Gamepad poll failed", with the throwable | b1 | `error-backoff-ms` |
| 3 | throws | DEBUG | b1 | `error-backoff-ms` |
| 4 | ok | INFO "…recovered after 2 failures" | b4 | 16 ms |

- **W-1** The loop sends, sample by sample, what it sends today (the three scripted tests, § 8 C).
- **W-2** It ends when `running` is false or its thread is interrupted (its docstring, `gamepad.clj:131-132`); an error keeps the baseline.
- **L-1** A log in a catch passes the throwable it has. **L-2** A failure that repeats each tick or check logs its stack once a run. **L-3** No line changes level, but a repeat's.

### 7.3 The CDJ golden (phase D's pin, recorded first)

The contract doc's EDN, each request's calls into the seam (`add-listeners!`, `start-device-finder!`, `start-virtual-cdj!`, `start-finders!`, `remove-listeners!`, `stop-finders!`, `djlink.clj:196-280`), from rows 1, 2 and 5–7 below:

```clojure
{:start-joined       [:add-listeners :device-finder :virtual-cdj :finders]
 :stop-while-online  [:remove-listeners :stop]
 :start-port-in-use  [:add-listeners :remove-listeners :stop]
 :start-no-device    [:add-listeners :device-finder :remove-listeners :stop]
 :start-cannot-join  [:add-listeners :device-finder :virtual-cdj :remove-listeners :stop]}
```

`seam-calls-and-statuses-per-scenario-test` runs each scenario through `submit!` and `release!` under `with-fake-beat-link`, and checks the seam calls in order, the `:djlink/status` events that carry `:connection` (the coalescer's `{:devices …}` ones are `coalescer-sends-only-changes-test`'s), `active?` after, and `positions` empty after each shutdown. "Up" is `:add-listeners :device-finder :virtual-cdj :finders`; "down" is `:remove-listeners :stop`. The rows are what reading gives; the run on the old code is what gets recorded, and a difference goes in As built.

| # | Scenario | Seam calls | Statuses | `active?` |
|---|---|---|---|---|
| 1 | start | up | `:online`, player 5 | true |
| 2 | start, stop | up, down | `:online`, `:offline` | false |
| 3 | start `:s1`, start `:s2` | up, down, up | `:s1 :online`, `:s2 :online` | true |
| 4 | start, `:lost` | up, down | `:online`, `:error` `lost-network` | false |
| 5 | `start-device-finder!` throws a `BindException` | `:add-listeners`, down | `:error` `port-in-use` | false |
| 6 | no device (`device-wait-ms` 200) | `:add-listeners :device-finder`, down | `:error` `no-devices` | false |
| 7 | `start-virtual-cdj!` gives nil | `:add-listeners :device-finder :virtual-cdj`, down | `:error` `could-not-join` | false |
| 8 | a stop while it waits for a device | `:add-listeners :device-finder`, down | `:offline` | false |
| 9 | `release!` while it waits for a device | `:add-listeners :device-finder`, down | none | false |
| 10 | `release!` while online | up, down | `:online` | false |
| 11 | a start while simulated | none | `:error` `simulation-running`, at once | false |
| 12 | a stop with nothing running | none | `:offline` | false |

### 7.4 Room for item 2.5 (05 M3, decision 20)

Its MIDI unplug watch has two proposals, and the worker takes either. 05 M3 step 1 lists the inputs on the devices worker every few seconds: that is `owner/schedule!` at the generation of the connect that started it, ended by `release!` (O-4), its answers going through that request's dispatch fn as every devices result does (`devices.clj:211-219`). honest-status decision 6 sends the existing `:midi/list` request from a handler's `:dispatch-later` chain, and needs nothing new here. This plan builds neither, and decision 20's hold limit doesn't touch the worker.

## 8. Tests

They all keep devices off: fake MIDI sources, a stubbed OSC server, Carabiner stood in for at beat-carabiner and on a loopback port, the beat-link seam stubbed, a proxy `ControllerManager`. Each phase runs its focused tests and kondo on `src test` on every commit, and its headless UI test before it merges.

**A.** Must not change: each port opens once and closes once, every request gets its result, and nothing opened after `release!` is kept. Pins, green before and after: `laser-show.input.devices-test` (all 10; the fixture at `devices_test.clj:23-33`, with `with-app` and `with-fake-server`), where `a-port-opened-during-release-is-closed-test` waits on `owner/state` instead of `@@#'devices/!runtime` (`:389`); `laser-show.input.midi-test` and `laser-show.input.osc-test`; `laser-show.ui-test.app-lifecycle-test/stop-writes-nothing-and-closes-each-device-once-test` (headless); `laser-show.docs-test`. NEW:
- `laser-show.input.owner-test/a-worker-goes-idle-open-closed-idle-test` (§ 7.1, row by row), `…/a-task-queued-before-release-runs-nothing-test`, `…/release-gives-the-running-task-its-timeout-then-interrupts-test`, `…/a-schedule-ends-with-release-test`, `…/tasks-run-in-order-with-the-callers-bindings-test`, `…/a-periodic-task-that-throws-keeps-its-schedule-test`. Each makes its own worker; real threads, waits on promises with timeouts.
- `laser-show.input.midi-test/a-close-that-throws-logs-its-throwable-test` (a transmitter and a device that throw, built as `devices_test.clj:196-205` builds them, and a listing that throws; `with-log`); `laser-show.input.osc-test/a-close-that-throws-logs-its-throwable-test`; `laser-show.input.devices-test/a-port-that-wont-open-logs-its-throwable-test` (`with-fake-server` refusing 9000, `submit!` from the test thread so `with-log`'s binding reaches the worker).

**B.** Must not change: one connection with one listener pair, a close reported once, a late connect undone, and nothing sent on the query connection but `phase-at-time` (`link_test.clj:534-536`). Pins: `laser-show.input.link-test` (with `with-carabiner`, `with-phase-server` and `with-link-beats`), where `a-connect-that-finishes-after-release-is-undone-test` and `release-during-a-repeated-connect-disconnects-once-test` read `owner/state` (`:252`, `:276`); `laser-show.events.timing-handlers-link-test/test-link-enabled` and `test-link-disabled`; `laser-show.ui-test.app-lifecycle-test/link-connection-survives-an-event-in-flight-test` (headless); `clj -M:mac-arm:reflection`. Already deleted with their fns: `link-test/test-connected-query`, `test-carabiner-connected-query`, `test-link-enabled-query` and `test-sync-enabled-query`. NEW: `laser-show.input.link-test/a-query-port-that-refuses-warns-once-a-run-test` (`with-carabiner`'s `:port` a closed one for three checks, then `with-phase-server`'s: one WARN with a `ConnectException`, DEBUG after it, one INFO when it opens).

**C.** Must not change: what each pass sends (W-1). Pins, unchanged: `laser-show.input.gamepad-test/slow-sweep-reaches-the-fast-store-test`, `jitter-is-relative-to-each-emitted-axis-test` and `disconnect-and-disable-forget-only-poll-memory-test` (the real loop on the test thread), `poll-loop-stops-and-respects-enabled-test`, `stop-without-start-is-safe-test`, the four diff tests and `gamepad-events-through-router-test`; `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test`. NEW: `laser-show.input.gamepad-test/poll-step-test` (§ 7.2), `a-failing-read-keeps-its-baseline-and-logs-once-a-run-test` (a `:throw` pass in the script, `error-backoff-ms` 0, `with-log`), `an-interrupted-poll-loop-ends-test` (`running` stays true).

**D.** Must not change: § 7.3's rows, and the simulated decks' exclusion of the real connection. Step 1, committed alone and green on the old code: `laser-show.input.djlink-test/seam-calls-and-statuses-per-scenario-test` (§ 7.3; the ns fixture at `djlink_test.clj:12-21`, and `with-fake-beat-link`). Pins: `laser-show.input.djlink-test` (all 10), `laser-show.input.djlink-sim-test` (4), `laser-show.services.cdj-follow-test` (5), `laser-show.events.djlink-handlers-test`, `laser-show.ui-test.djlink-settings-test` (headless). NEW: `laser-show.input.djlink-test/an-interrupted-device-wait-is-cancelled-test` (`await-devices!` with `(constantly true)` on a pre-interrupted test thread, `device-count` 0: `:cancelled`, the flag clear).

## 9. Out of scope / alternatives considered

**Replace or refactor (rule 12): refactor in place.** Each owner keeps its namespace, public fns, own state and tests; only the lifecycle plumbing moves into `input.owner`, one owner per phase, behind its tests, and for the CDJ network behind the golden. Its callers stay as they are: `events/core.clj:575`, `:621`, `:632`; `app.clj:250-252`, `:315-323`, `:448-450`; `input/djlink_sim.clj:65-86`.

**Alternatives:**
- One atom for djlink's seven: no. `!positions` is hot and the others guard different invariants; merging them adds contention and changes nothing a test can see.
- One thread for every owner, or core.async: no. A beat-link start can hold its thread for 5 s, and a MIDI connect shouldn't wait behind it.
- The worker in `common/`: no. Only `input/` uses it, and `common/` starts no threads.
- Each decision's *otherwise*.

**Found on the way, not here (Read):**
- `app.clj`'s message-only logs (`:305`, `:317`, `:321`, `:325`, `:337`): `app.clj` is shared by tech-debt/03 and 04, so they're for tech-debt/13's tier-0 pass after those.
- 05 QW6 step 3's dead keys (`state/domains.clj:568-569`, `:579-582`): performance-recording is editing that file now; for whoever takes the rest of QW6 once it merges.
- `subs/link-connected?` (`subs.clj:2173-2177`), which no view reads, over the deprecated `ex/link-connected?` (`state/extractors.clj:170-176`): `link/connected?`'s twins, for tech-debt/11 and 13.
- A failed beat query stays at DEBUG (`link.clj:307-314`), so a Carabiner that refuses `phase-at-time` aligns nothing and says so only at DEBUG. honest-status's Carabiner row could show it.
- A lint gate for a log that drops its throwable: tech-debt/13's, once A–D have cleared `input/`.
- 05 L3, gamepads by controller (tier 2, the trigger map's keys, and it needs real pads): `poll-step` keeps the `[slot button]` ids.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| A | `tech-debt/08-owner` | `input/owner.clj` (NEW), `input/devices.clj`, `input/midi.clj`, `input/osc.clj`, `docs/CLJFX_STATE_MANAGEMENT.md:21`, `test/laser_show/input/owner_test.clj` (NEW) | owner, devices, midi, osc, docs; headless app-lifecycle | – |
| B | `tech-debt/08-link` | `input/link.clj`, `events/handlers/timing.clj:340-342` and `:399`, `reflection-baseline.edn:14` | link, timing-handlers-link; headless app-lifecycle; reflection | A |
| C | `tech-debt/08-gamepad` | `input/gamepad.clj`, `.clj-kondo/config.edn:108-110` | gamepad, trigger-walk | – |
| D | `tech-debt/08-djlink` | `input/djlink.clj`, `.clj-kondo/config.edn:108-109` and `:111` | djlink, djlink-sim, cdj-follow, djlink-handlers; headless djlink-settings | A, cdj-follow-gaps/G1 |

C can run beside A. One owner merges A–D and runs the full unit and headless UI suites once.

**Seams:**
- **cdj-follow-gaps G1** (item 1.22, decision 14): its retry lives in `events/handlers/djlink.clj`. If it adds a key to the two error statuses (`djlink.clj:527`, `:541`), D keeps both maps as they are and moves only the code around them. Order: G1 first, so D's golden is recorded on top of it and rows 4–7 carry G1's keys; if D goes first, G1 updates those rows.
- **honest-status P2** (proposed, on `ux-review/analysis`) rewrites the sentences in `devices.clj:146-148` and `:180-182`, the catches whose logs A changes. The second to merge keeps both: P2's sentence and A's throwable.
- **Item 2.5 and honest-status P5:** § 7.4.
- **tech-debt/03:** `gamepad.clj` calls `input.events`' `trigger`, `control-change` and `control-change?` (`:67`, `:81`, `:100`), and `devices.clj` calls `router/dispatch!` (`:116`, `:176`). This plan keeps those calls; a rename in 03 edits these lines in its own commit.
- **tech-debt/04** moves `effect-link-connect`, `device-request` and `djlink-request` (`events/core.clj:567-576`, `:614-632`) into `events/effects/*`. The fns they call keep their signatures, so either order works.
- **tech-debt/05:** `link.clj:338` reads `@show-time/!runtime`, and `link_test.clj:456-477` writes it. B touches neither; if 05 moves the atom, it edits both, and the second to merge rebases.
- **tech-debt/02** edits other sites in `events/handlers/timing.clj`; B touches only `:340-342` and `:399`.
- **tech-debt/09:** A–D add vars to six test files and change three private peeks. 09's hygiene there (each file's own `eventually?`: `link_test.clj:154`, `devices_test.clj:58`, `djlink_test.clj:23`) is in other hunks.
- **tech-debt/13:** its docstring pass meets the ns docs that A, B and D rewrite (`devices.clj:1-32`, `link.clj:1-57`, `djlink.clj:1-40`). Order: 13 takes those files after this plan's phases merge.
- **Shared files:** `.clj-kondo/config.edn`: C deletes `:110` and D `:111`, and the comment at `:108-109` goes with the second; tech-debt/02 and 05 edit `:59`, `:65-67` and `:81-96`. `reflection-baseline.edn`: B's line `:14`, and A's midi line if confirmed.
- **In flight:** frame-copying, performance-recording and `ci-macos-timing` touch none of these files (their plans' file lists; `git diff master...ci-macos-timing`).

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/09 § 1.2:** phase B owns the eight fixed sleeps in `input/link_test.clj`: its poll (`:154-161`), the negative windows (`:233`, `:559`, `:570`, `:580`, `:601`), one window (`:528`) and pacing (`:471`).
  - Where a signal exists, replace the sleep with 09 P1's `test-support.wait` helpers.
  - Otherwise keep it, with its reason, under 09's per-file sleep ratchet (09 D1).

## As built

Nothing yet.
