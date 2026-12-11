# The streaming loop as pure decisions

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** none   **Supersedes:** none   **Related findings:** audit B1, B2, B3, B7 (backend part), B9 (backend part), B11; 04 #9, #17 (backend parts), 04 QW4 steps 1–2, 04 QW5's leftovers (backend part), 04 LE1; items 2.1, 3.9 (part), 3.10 (04 QW4's part)

## Start here

**Tests it frees (2026-12-08, `plans/2026-12-08-test-pyramid-review/04-impure-runtime-src.md@af27a45b` F4, `02-threads-timing.md` F12, `verify-b.md`):** after P1, four of the five `streaming-engine-test` pacing windows become virtual-time tables of `next-action`, keeping the longest-gap test as the one wall-clock check (≤ ~5.6 s of the unit suite). The engine's timings are no longer `^:const` (test-pyramid/out), so tests rebind them.

**Tier 2**, by the planning guide's path rule 4: every phase touches the engine lifecycle (open, send, close, stop). P1 also moves the sanitize call, which is on AGENTS.md's safety list (decision 2).

Nothing is built. Next is the owner's answers below ("all ★" is a complete answer), then P0 on `tech-debt/06-p0`. Read § 1, then § 7.

This plan builds 04 QW4's steps 1–2 (04 #9, part of item 3.10) as P2, and the backend half of 04 QW5's leftovers (04 #17, part of item 3.9) as P3. The IDN half of 04 #17 (`idn/driver.clj:198`, `:218`, `:228`) is tech-debt/07's. It makes room for item 2.1 (04 LE1) without building it (§ 9).

**Old add-ons and drivers:** nothing made before has to keep working (the owner answered No on 2026-12-09; AGENTS.md § No Users Yet). This plan still changes nothing driver-facing: every driver gets the same calls, in the same order, on the same threads, with the same frames and `ctx`. The 14-scenario golden recorded in P0 pins that as the behaviour these refactors keep; a phase that means to change a call changes the golden in the same commit.

### Decisions for the owner

1. **Old add-ons and drivers.** Answered: No (the owner, 2026-12-09; AGENTS.md § No Users Yet). Nothing to decide.
2. **P1 moves the sanitize call** (`backend/streaming_engine.clj:586`, safety list) into the shell's produce action. It stays unchanged: the same input `(or frame (t/empty-frame))` (`streaming_engine.clj:586`; `t/empty-frame` is `[]`, `animation/types.clj:151-154`), after the provider and before `send-frame!`, with nothing new between them. ★ Yes, as a refactor that leaves the safety assertions alone, with a `Safety-reviewed:` trailer on that commit. *Otherwise:* the old produce-gap-send expression stays whole, and the step can't decide the gap between produce and send (§ 9).
3. **04 #9 here, as P2** (a restarted engine map breaks C-10 and C-3). ★ Yes, right after P1, in the same file. *Otherwise:* left to item 3.10.
4. **B11** (fold `backend/output_runtime.clj`'s five atoms and its lock into one value). ★ Not now: Future (§ 9). *Otherwise:* a P4 after item 2.1 settles `engine-status`.

### The frozen contract

- **Doc:** `docs/OUTPUT_DRIVERS.md` §1.2's `:open` row (`:50`) and §1.4–§1.8 (`:88-168`, C-1…C-11 at `:140-150`), word for word. P2 makes C-10 true for a restarted engine map, which the app never makes (§ 1).
- **Pin, committed before P1:**
  - NEW `test-resources/engine-calls.edn`: every driver call, error report and clear an engine makes in 14 scripted scenarios, each with its virtual time, recorded on P0's code (§ 7.5);
  - the output-runtime walk with P0's new faults at `OUTPUT_WALK_SEEDS=200`.
- **Version:** none. Nothing driver-facing changes, so `laser-show.output.api/api-version` (`output/api.clj:24`) is untouched; a later change to the API would change it outright, with no bump.

### Phases

| Phase | Branch | What | Size | Merges after |
|---|---|---|---|---|
| P0 pins | `tech-debt/06-p0` | the engine's clock seam; the golden; the walk's new faults | M | – |
| P1 the step | `tech-debt/06-p1` | NEW `backend.engine-step`; the loop and the run become shells | M–L | P0; decisions 1, 2 |
| P2 one run | `tech-debt/06-p2` | an engine map runs one run at a time (04 #9) | S | P1; decision 3 |
| P3 leftovers | `tech-debt/06-p3` | multi-engine's per-frame waste; B3; B9's pin; `create-engines` | S | P2 |
| P4 | – | B11 | Future | decision 4 |

## 1. Current behaviour (file:line at `70b87435`)

**The engine** (`backend/streaming_engine.clj`, 888 lines). Each projector has one streaming thread (`thread-name`, `:647-652`), started by `start!` (`:758-788`), which runs `run-engine` (`:741-756`):
- `open-session!` (`:685-727`) opens the driver's session on that thread (C-7), retrying every `REOPEN_MS` = 1000 (`:58-61`, `:719`).
- `streaming-loop` streams until a `{:reopen? true}` error ends it. `drop-session!` (`:729-739`) then closes the dead session, and the run opens again `REOPEN_MS` later (`:754`).
- `stop-all!` (`:805-825`) clears every `running?` first, revokes each run (`:290-295`), joins the threads within one `STOP_JOIN_MS`, and closes each session once on `output-close-<id>` (`:664-683`, `:794-803`). *Read.*

**B1 · `streaming-loop`** (`:509-637`, 129 lines; the docstring is `:510-540`). One `while` (`:567`) over five volatiles (`:552-560`) does everything:
- **pacing:** `paced?` is read before the wait (`:568`). The loop takes the clock's `:await` for a newer tick, up to the last attempt plus the keepalive (`:569-572`, `max-gap-ns` `:117-141`), or else parks until the deadline (`:573`). After each attempt the deadline is an interval from now while paced, else `timing/next-deadline` (`:632-634`, `common/timing.clj:106-115`).
- **device pacing:** `await-ready!` (`:437-454`, called at `:578-580`) polls `:ready?` every 500 µs for up to an interval, on `System/nanoTime` and `LockSupport/parkNanos` (`:450-452`). A tick it isn't ready for counts in `:frames-skipped`.
- **the frame:** the provider (`:582`), its `{:tick :at-ns :fit}` (`:583-585`), **the sanitize call** (`:586`), the min gap of half an interval, only while self-paced (`:588`, `await-gap!` `:561-563`), the send (`:590`), the profiler (`:594`), the stats (`:595-597`, `update-stats` `:460-507`), `report-ok!` (`:598`).
- **errors:** a `catch Throwable` at `:600`, with two more nested inside it: `:612` around `:on-error` and `:619` around the blanking send. The observation goes unknown and the error is reported (`:601-602`). Then: nothing while stopping, the end for a reopen, else `:on-error` and `[]` after the min gap (`:603-622`).
- **bookkeeping:** the newest tick seen, the last attempt, the stats' `:last-attempt-ns` (`:623-631`).

Corrections to the lead: the catches at `:674` and `:712` are in `close-session!` and `open-session!`, not in the loop. The loop has no backoff: a failed send waits for the next tick or keepalive like any other attempt (`failing-sends-wait-for-the-next-tick-test`, `test/laser_show/backend/streaming_engine_test.clj:425`). The only retry delay is the constant `REOPEN_MS`. *Read.*

**It is pinned on the wall clock only.** `streaming_engine_test.clj` sleeps through its pacing rules (`:298`, `:310`, `:351`, `:400`, `:413`, `:425`, `:486`, `:543`; the tightest, `:328`, is `^:timing`) and checks call sequences (`:609`, `:669`, `:697`, `:753`, `:766`, `:820`, `:832`, `:865`). `engine_wire_test.clj` checks the wire (`:199`, `:229`, `:291`), and the walk checks C-2, C-3, C-4, C-7 and C-8 under faults (`output_runtime_walk_test.clj:33-57`). The last two pacing fixes were found by 1.5–1.7 s tests: `7e21e7f2` (a frame at least every 200 ms) and `ddb74cc4` (the deadline after the clock stops). Untested: §1.6 E, a `:ready?` that throws a plain error (04 § 2.3), and an `:on-error` that throws. *Read.*

**B2:** `create-driver-engine` (`:143-193`) is 51 lines, and `create-engine` (`:195-244`) is 50, not 73. `create-engine` builds IDN's config from `idn-driver`'s defaults and calls `create-driver-engine`, so no setup is duplicated. Nothing in `src/` calls it; 18 sites in four test files do. `update-stats` (`:460-507`, 48 lines) is pure and pinned (`streaming_engine_test.clj:121`, `:140`, `:168`). *Read.* **Done** (consolidation wave 3, D-2 ★): `create-engine` and `stop!` moved to `test/laser_show/test_support/engines.clj`, and their test call sites renamed.

**B3:** `record-outcome!` (`:314-331`) wraps a `swap!` of a total function in an empty `(catch Throwable _)` (`:330`). The catch in `describe` (`:343`) isn't empty: when a driver's `:describe` throws, it logs the driver's id instead (add-on code runs there, C-7). *Read.*

**04 #9:** `start!` refuses only while `running?` is true (`:766-767`). `:open`'s `:cancelled?` reads that shared flag (`:703`), and `close!` drops the thread (`:802`). So `start!` on a map whose stopped run is stuck in `:open` turns that run's `cancelled?` false again, against C-10, and if that open then returns, two runs share `:session` (C-3, C-4). The runtime builds a fresh map for every start (`backend/output_runtime.clj:172-176`), so only tests and the REPL can reach this. *Read.*

**`backend/multi_engine.clj`** (346 lines). The safety-listed fns are untouched by every phase: `guard-safety` (`:139-155`), `projector-frame` (`:187-212`) and `engine-inputs`' clamp (`:80-81`).
- **B7:** `routing-log-counter` (`:56`, a plain `def`) is bumped by every `show-frame` (`:230`), before the logging check (`:231-232`). That is a CAS on one atom from every projector's thread, every frame, with logging off. *Read.*
- **04 #17:** while any output error is failing (`:93`), `report-skips!` copies the whole error map once per frame per projector (`output-errors/snapshot`, `:94`, `backend/output_errors.clj:105-108`). Some keys stay failing until a restart (`output_errors.clj:19-23`). While the tick is older than `STALE_MS`, the provider throws `stalled`'s ex-info on every frame (`:128-132`, `:279-282`), only to reach its own catch (`:288-291`). *Read.*
- **`create-engines`** (`:331-346`) has no caller in `src/`; only `multi_engine_test.clj:124` and `:244` call it. It is the namespace's one read of app state (`:336`), against its docstring (`:23-28`), and the only reason the namespace requires `state.core` and `state.extractors` (`:38-39`). *Read.* **Done** (consolidation wave 3, D-2 ★): deleted with those requires.

**`backend/output_runtime.clj`** (467 lines):
- **B9:** the four `catch Throwable` are at `:165`, `:180`, `:219` and `:359`. Each must keep catching Errors:
  - `:359`: the status thread is a `scheduleWithFixedDelay` task (`:376-378`), and a task that throws suppresses every later run, so one AssertionError would end the status for the rest of the session.
  - `:165` and `:180`: an Error while building or starting one engine (an assertion, or `OutOfMemoryError` from `Thread.start`) must fail that projector alone and clean up its entry (04 #6; `output_lifecycle_test.clj:336`, `:782`).
  - `:219`: it doesn't keep the lifecycle thread alive (its executor replaces a worker that dies), but it is the only log of which command failed.

  None narrows. Only `:359`'s Error case is untested. *Read.*
- **B11:** five `defonce` atoms (`:75`, `:77-80`, `:82-84`, `:86-89`, `:93`) and a lock (`:91`), with the hook installed once (`:458-467`). `status` (`:292-338`) and `thumbnail-observation` (`:104-120`) read three of the atoms in separate derefs. A status can be one tick (250 ms) out of step with itself; the next publish corrects it. *Read.*

kondo on the three files: 0 errors, 0 warnings. *Ran.*

## 2. Root cause

1. The loop's rules and its effects are one expression. Each rule reads `System/nanoTime`, parks or calls the driver at the point where it decides, so a rule can be tested only by running a thread against real time.
2. Nothing can drive the engine on a known clock (`:552-634`, `:450-452`, `:704-719`), so there can be no golden of what it does.
3. The run token was added later (`6aad841f`) beside the shared `running?`, `:thread` and `:session`, and `start!` and `:cancelled?` still read the shared ones (04 #9).
4. In `multi_engine.clj`, code written for the failing case (a debug log, the skip report, the stale clock) runs and allocates on every frame.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `timing/park-until`, `next-deadline`, `fps->interval-nanos` (`common/timing.clj:92-115`, `:163-172`) | the real clock's park; the step's deadline and interval |
| `max-gap-ns`, `update-stats`, `frame-result`, `send-frame!`, `close!`, `close-session!`, `report-error!`, `report-ok!` (`streaming_engine.clj:117-141`, `:460-507`, `:362-378`, `:423-435`, `:794-803`, `:664-683`, `:389-415`) | kept where they are. The shell calls them, and tests call or redefine them by var (`streaming_engine_test.clj:119`, `:475`, `:723`, `:760`; `output_lifecycle_test.clj:516-527`, `:553-563`) |
| the frame signal's shape `{:tick :running? :await}` (`animation/show_time.clj:707-715`) | the shell's only view of the show clock; the golden's scripted signal has the same shape |
| `laser-show.output.recording-driver` (`test/laser_show/output/recording_driver.clj:40-131`) | the golden's driver (`:ready`, `:fail-*`, `:on-open`), wrapped so that its blocks advance virtual time |
| `laser-show.test-support.walk/seeds`, `shrink` (`test/laser_show/test_support/walk.clj:14-23`, `:34-66`) | the step's seeded property test |
| the walk's driver, steps and checks (`output_runtime_walk_test.clj:140-206`, `:376-444`, `:625-639`, `:705-720`) | P0's new faults; invariant 7 over `:ready?` |

## 4. Changes per namespace

**P0 · pins** (no behaviour change)
- `laser-show.backend.streaming-engine`:
  - `create-driver-engine` (`:143-193`) takes the NEW option `:clock`, `{:now-ns (fn [] ns) :park-until (fn [target-ns keep-waiting?])}`. It defaults to `System/nanoTime` and `timing/park-until`, and lives in the engine map.
  - The loop, `await-ready!` and `open-session!` read time and park only through it. The one difference: a spurious wake-up of `parkNanos` no longer asks `:ready?` early.
  - The edit rewrites the time reads beside the sanitize call (`:581`, `:587`, `:589`), not the call itself.
  - The thumbnail's stamp stays on `timing/nanotime` (`:434`). The views compare it with that clock (`views/components/preview.clj:282`), and three tests fake it (`output_thumbnail_test.clj:52`, `idn/driver_test.clj:28`, `ui_test/rig_card_test.clj:174`).
  - Outside tests the clock must be `System/nanoTime`'s, because `stuck?` compares the stats' ns with it (`output_runtime.clj:227-234`).
- Test: NEW `laser-show.backend.engine-golden-test` and NEW `test-resources/engine-calls.edn` (§ 7.5).
- Test: `output_runtime_walk_test.clj`:
  - `:b`'s walk driver gets `:ready?`, so `:b` is device-paced in every seed; `:a` stays plain.
  - NEW steps: `:not-ready` (`:b` isn't ready for 50–300 ms), `:throw-ready` (`:b`'s next `:ready?` throws plainly, with `{:reopen? true}`, or busy) and `:throw-on-error` (the next `:on-error` throws). Their 5 percent come from steps other than `:wait` and `:color-depth`, so those keep their 12 check points (`:376-400`).
  - `run-step!` sets the new faults (`:405-444`), and `check-threads` expects `:ready?` on `output-streaming-<id>` (`:625-639`).
  - Invariant 7 also counts a `:ready?` that threw without `:reopen?` (`:705-720`); the per-session log records it.
  - New helpers are prefixed `st-`.

**P1 · the step** (no behaviour change)
- `laser-show.backend.engine-step` (NEW, pure: no atoms, no clock, no driver calls): what the engine does next, as data. It is a new namespace because kondo groups `streaming_engine.clj` with device I/O (`.clj-kondo/config.edn:64`), and the rules need a home that can't call a driver.
  - `begin [params now-ns]` → `{:state :do}`; `next-action [state event]` → `{:state :do :notes}` (§ 7.1);
  - `after-failure [failure]` → `:recover`, `:continue`, `:reopen` or `:stop` (§ 7.2);
  - `next-open [outcome]` → the run's next move: its backoff transition (§ 7.3).
- `laser-show.backend.streaming-engine`:
  - `streaming-loop` (`:509-637`) keeps its name and params, since `streaming_engine_test.clj:220` redefines it. It becomes a shell: one `loop` that performs each action and hands back its outcome.
  - Each driver call keeps its own `catch Throwable`, which records the observation as unknown and reports before the step hears of the failure (`:600-602`, `:612-613`, `:619-622`). The send action's try still covers its bookkeeping (`:590-598`).
  - `await-ready!` (`:437-454`) and `await-gap!` (`:561-563`) go: they become the step's `[:ask-ready]` and `[:park …]`.
  - `run-engine` and `open-session!` (`:685-756`) ask `next-open` how long to wait, and keep their session CASes (C-4; `:721-727`, `:737-738`).
  - The rules' docstrings (`:510-540`, `:117-137`) move to the step.
- `.clj-kondo/config.edn`: NEW `:config-in-ns` entry for `laser-show.backend.engine-step`, which makes requiring `device-io` or `app-state` namespaces, calling `java.lang.System/nanoTime`, and using `swap!`, `reset!` or `future` errors.
- `AGENTS.md`: the `backend/` row (`:26`) names `engine_step.clj` (what an engine does next, as data).

**P2 · one run per engine map** (a fix; failing tests first)
- `start!` (`:766-767`) also refuses while the last run's thread is alive, and `close!` (`:802`) keeps the ended thread in `:thread`.
- The run's `:cancelled?` (`:703`) and the shell's `:live?` read `(and @running? (owns? engine run))` (`:297-301`). A run that loses the engine never gets it back, so C-10's "never turns false again" holds for each run.

**P3 · leftovers** (failing tests first, except B9's pin)
- `laser-show.backend.multi-engine`:
  - `show-frame` bumps `routing-log-counter` only while `(dev-config/idn-stream-logging?)` (`:228-237`). `show-frame` is `projector-frame`'s callee; the edit leaves `guard-safety`'s call and its arguments as they are.
  - `report-skips!` asks NEW `output-errors/failing-key?` about each item instead of copying `snapshot` (`:93-96`).
  - For a stale tick, the provider reports the string "Show clock stalled" and returns nil without building an ex-info (`:278-282`); `stalled` (`:128-132`) goes. A stale clock still goes dark (`:442`).
  - ~~`create-engines` (`:331-346`) goes, and with it the requires of `state.core` and `state.extractors` (`:38-39`).~~ Done in consolidation wave 3 (D-2 ★), with `create-engine` and `stop!` moved to `test_support/engines.clj`.
- `laser-show.backend.output-errors` (no sibling owns it): NEW `failing-key? [key]`.
- `laser-show.backend.streaming-engine`: `record-outcome!`'s transition becomes the NEW private pure fn `observe [slot owner outcome]`, and the empty catch (`:330`) goes.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the step's state (§ 7.1), which replaces the volatiles (`:552-560`) | a local of the streaming thread's loop, never shared | `next-action`'s return, on that thread | no (runtime) |
| `:clock` in the engine map (NEW, P0) | the engine map, immutable | `create-driver-engine` | no |
| `:thread`, kept after `close!` (P2) | the engine's atom (`:182`) | `start!` | no |
| `:stats`, `:session`, `:thumbnail`, `:busy?` | unchanged (`:172-193`) | as today | no |

No app state, saved file or event changes. The status reaches app state only through `:output/status`, as today (`output_runtime.clj:358`).

## 6. Events and effects

None added and none changed. `:output/status` stays as it is (dispatched at `output_runtime.clj:358`). The engine's step "events" in § 7 are local data on the streaming thread, not pipeline events.

## 7. Data examples and invariants

**Thread and rate.** All of § 7.1–7.3 runs on the projector's streaming thread (one per projector). It makes one attempt per show-clock tick (60 Hz) while the clock runs, or else one per interval at the engine's `:fps` (5–60; the app's projectors run at 60). A keepalive comes at most `max-gap-ns` after the last attempt (50 ms at 60 fps). `next-action` runs 4–7 times per attempt, and more while a device-paced driver isn't ready (once per 500 µs poll). Its garbage per attempt is *unverified*: P1's As built quotes a ThreadMXBean probe of the golden's `:self-paced` scenario with the old shell and the new, naming the machine and its load.

### 7.1 `next-action`

```clojure
;; params for one session, here at 10 fps (all times in ns)
{:interval-ns 100000000 :min-gap-ns 50000000 :keepalive-ns 135000000 :poll-ns 500000
 :device-paced? false :on-error? true}
;; the state: today's five volatiles, and where the attempt is
{:phase :next :seen -1 :deadline-ns 1000000000 :last-sent-ns nil :last-attempt-ns nil
 :reopen? false :paced? nil :tick nil :give-up-ns nil :frame nil}
```

**Events.** Every event has `:now-ns` (the engine's clock) and `:live?` (the run still runs). The kinds:
- `:next`, with `:clock-running?`: the top of the loop;
- `:woke`, with `:tick`: after a wait;
- `:parked`;
- `:ready`, with `:answer`;
- `:produced`, with `:tick :at-ns :fit :points :took-ns`: the sanitized frame's metadata, never its points;
- `:sent`, with `:transfers :duration-us :took-ns`: `frame-result`'s pair;
- `:failed`, with `:call` and `:error` `{:reopen? :busy?}`: sent after the shell has recorded the observation and reported the error;
- `:on-error-done`.

**Actions:** `[:next]`, `[:await-tick seen until-ns]`, `[:park until-ns]`, `[:ask-ready]`, `[:produce]`, `[:send :normal]`, `[:send :recovery]`, `[:on-error]`, `[:end :reopen]` and `[:end :stopped]`.

**Notes**, which the shell applies as today:
- `[:sent {:at-ns :transfers :duration-us :tick-to-send-us :fit :streaming-us}]`: stats, profiler, `report-ok!`;
- `[:skipped]`;
- `[:attempted now-ns]`: the stats' `:last-attempt-ns`.

At `:next`, `:reopen? true` gives `[:end :reopen]`, and otherwise `:live? false` gives `[:end :stopped]`.

| # | State (what matters) | Event | → `:do` | `:notes`; the state after |
|---|---|---|---|---|
| 1 | `:deadline-ns 1000000000`, nothing sent | `{:event :next :clock-running? false}` | `[:park 1000000000]` | `:paced? false` |
| 2 | after 1 | `:woke`, then `{:event :produced :tick nil :points 2}` | `[:produce]`, then `[:send :normal]`: no send yet, so no gap | |
| 3 | after 2 | `{:event :sent :now-ns 1000400000 :transfers 1 :duration-us 40}` | `[:next]` | `[[:sent {:at-ns 1000400000 … :tick-to-send-us nil}] [:attempted 1000400000]]`; `:deadline-ns 1100000000` |
| 4 | paced, `:seen 41`, `:last-attempt-ns 2000000000` | `{:event :next :clock-running? true}` | `[:await-tick 41 2135000000]`: the keepalive | `:paced? true` |
| 5 | paced, `:seen 41`, `:last-sent-ns 2000000000` | `{:event :produced :now-ns 2010000000 :tick 42 :at-ns 2009000000}` | `[:send :normal]` at once: no min gap under the clock (A2) | its `:sent` at 2010500000: `:tick-to-send-us 1500.0`, `:seen 42`, `:deadline-ns 2110500000` |
| 6 | self-paced, `:last-sent-ns 3080000000` | `{:event :produced :now-ns 3100000000}` | `[:park 3130000000]`; on `:parked`, `[:send :normal]` | |
| 7 | device-paced, woke at 4000000000 | `{:event :ready :now-ns 4099800000 :answer false}` | `[:park 4100000000]` (the give-up is sooner than now plus the poll), then `[:ask-ready]` | `:give-up-ns 4100000000` |
| 8 | as 7 | `{:event :ready :now-ns 4100000000 :answer false}` | `[:next]` | `[[:skipped] [:attempted 4100000000]]`; the tick is seen (§1.6 C) |
| 9 | self-paced, `:last-sent-ns 4950000000` | `{:event :failed :call :send :now-ns 5000200000 :error {}}` | `[:on-error]`; on `:on-error-done`, `[:send :recovery]`: 5000000000 has passed | |
| 10 | after 9 | the `[]`'s `{:event :sent :now-ns 5000300000}` | `[:next]` | only `[[:attempted 5000300000]]`: not a frame sent, and the error stays until one is (`output_thumbnail_test.clj:244`) |
| 11 | any | `{:event :failed :call :ready :error {:reopen? true}}` | `[:next]`, then `[:end :reopen]` | `[[:attempted …]]`, `:reopen? true` |
| 12 | waiting | `{:event :woke :live? false}` | `[:end :stopped]` | none: a stopped wait ends the loop with nothing more (`:574`) |

### 7.2 `after-failure`

| `:live?` | `:error` | `:call` | → | What follows |
|---|---|---|---|---|
| false | any | any | `:stop` | the attempt's notes, then `[:end :stopped]`; Stop closes the session (C-3) |
| true | `{:reopen? true}` | any | `:reopen` | the notes, then `[:end :reopen]`; the session gets only its close (C-8) |
| true | otherwise | `:ready`, `:produce`, `:send` | `:recover` | `[:on-error]` if the driver has one, then `[:send :recovery]` with `[]` after the min gap (C-2) |
| true | otherwise | `:recovery` | `:continue` | the notes; no second `[]` |

An `:on-error` that throws is reported, and the blanking frame follows as if it had returned (`:609-613`).

### 7.3 `next-open`, the backoff transition

| Outcome | → |
|---|---|
| `{:start true}` | `{:wait-ms 0}`, then the open |
| `{:opened false :live? true}` | `{:wait-ms 1000}`; the error is reported as the run's, and the open is tried again "every second" (docs §1.2, §1.4) |
| `{:opened false :live? false}` | `:end`, not reported (G3) |
| `{:opened true :live? true}` | `:stream` |
| `{:opened true :live? false}` | `:close` at once unless Stop took it (C-4), then `:end` |
| `{:streamed :reopen}` | `:drop` the dead session (C-8), then `{:wait-ms 1000}` |
| `{:streamed :stopped}` | `:end` |

### 7.4 Invariants (each one is a test in § 8)

1. **The min gap, corrected:** while the engine paces itself, and before every blanking frame, a send starts at least `min-gap-ns` after the last send returned. Under the clock, a new tick's frame goes out at once (A2, `streaming_engine_test.clj:328`), so "never faster than the min gap" is false as a general rule.
2. **The keepalive:** every wait ends by the last attempt plus `keepalive-ns` (paced), or by the deadline, at most one interval after the last attempt (self-paced). `max-gap-ns` is at least an interval at every `:fps` ≥ `MIN_FPS`.
3. **After a failure without `:reopen?`** (of `:ready?`, the provider or a send) while the run is live: `:on-error` if there is one, then `[]`, then nothing more in that attempt. After a failed `[]`, no second one (walk invariant 7, C-2).
4. **After `{:reopen? true}`**, the session gets nothing but its close (C-8).
5. **Not live:** once the step has seen `:live? false`, no driver call starts except the close, and every session that was opened is closed once (walk invariant 3, C-3, C-4).
6. **Retry:** every wait before an open is 0 (the first) or `REOPEN_MS`. Nothing grows, so the backoff is capped by construction.
7. **Frames:** `send-frame!` gets either the produce action's `(sanitize-frame (or provided []))` or the literal `[]`, and nothing else. The step sees only `{:tick :at-ns :fit}` and the point count (C-1).
8. **Ticks:** `:seen` never decreases. While the clock paces the engine, a tick's frame goes out again only as a keepalive (`keepalive-repeats-only?`, `streaming_engine_test.clj:294-296`). Self-paced, the newest tick's frame goes out every interval (`:413`).
9. **A skip** counts once, and its tick is seen (§1.6 C).
10. **P2:** a run's `:cancelled?` never turns false again, and two runs of one map never overlap (C-10, C-3).

### 7.5 The golden

```clojure
;; test-resources/engine-calls.edn: {scenario {:calls [...] :stats {...}}}, in µs of virtual time (illustrative)
{:send-throws
 {:calls [[:open 0] [:send 2 0] [:send 2 16666] [:send 2 33333] [:error "test: send 2 failed"]
          [:on-error 33333] [:send 0 33333] [:send 2 49999] [:cleared] … [:close …]]
  :stats {:frames-skipped 0 :frames-sent … :send-fps … …}}}
```

| Scenario | Script (60 fps and instant sends unless said) | It pins |
|---|---|---|
| `:self-paced` | no signal, to 200 ms | a frame each interval (§1.4) |
| `:slow-send` | no signal; each send takes 30 ms | skipped deadlines and the min gap (`engine_wire_test.clj:291`'s rule) |
| `:clock-paced` | a tick every 16.667 ms for 200 ms, then none for 300 ms | one send a tick, then a keepalive every 49,999,998 ns |
| `:late-tick` | ticks at 0, 26.7 and 33.3 ms | the late tick goes at once, with no min gap (A1, A2) |
| `:clock-stops` | 10 fps; 60 ticks a second for 1 s, then no clock | its own pace from its last frame (`ddb74cc4`) |
| `:slow-clock-send` | a tick every 16.667 ms; each send takes 30 ms | the newest tick goes; the ones between are skipped |
| `:device-paced` | 5 fps; `:ready?` false twice, then true; then false for a whole interval | §1.6 B and C |
| `:send-throws` | send 2 throws; send 6 throws `{:busy? true :holder "Golden"}` | the report, `:on-error`, `[]`, the clear, the busy message |
| `:ready-throws` | `:ready?` call 3 throws plainly | §1.6 E |
| `:on-error-throws` | send 2 throws, and so does its `:on-error` | `[]` still goes out |
| `:recovery-throws` | send 2 throws, and so does its `[]` | no second `[]` |
| `:reopen` | send 3 throws `{:reopen? true}`; in a second run, `:ready?` call 2 does | close, `REOPEN_MS`, open again (C-8) |
| `:open-fails` | opens 0 and 1 throw | opens at 0, 1 and 2 s, with nothing sent before |
| `:stop` | Stop at the end; Stop during an open that gives up; an open that returns after Stop | the close, once; nothing sent; closed at once |

**The harness.** Its NEW private helpers live in `engine-golden-test`, prefixed `st-`: a virtual clock whose `:park-until` jumps to its target, and past the scenario's end polls `keep-waiting?` every 1 ms of real time until Stop; a scripted signal whose `:await` jumps to the next tick or to its deadline the same way; the recording driver, whose blocks advance the clock instead of sleeping; and `output-errors/report!` and `ok!`, wrapped as the walk wraps them (`output_runtime_walk_test.clj:354-359`), logging `[:error message]`, and `[:cleared]` only when the key was failing.

The streaming thread only moves virtual time, so each scenario's log is fixed. The golden is recorded once on P0's code. P1–P3 compare it byte for byte, and only a deliberate change re-records it, with the reason in the commit. It isn't an outside oracle.

## 8. Tests

**P0.** Must not change: anything an engine does.
- The seam is pinned by the existing tests, unchanged: `laser-show.backend.streaming-engine-test`, `engine-wire-test` (fixture `with-fake-dac`), `output-lifecycle-test` (`with-fake-dac`, `stopping-every-engine`), `output-thumbnail-test` (`with-runtime`), `multi-engine-test`, and `laser-show.idn.encoder-wire-test`.
- NEW `laser-show.backend.engine-golden-test/engine-calls-match-the-golden-test`: every scenario in § 7.5. Fixture: NEW `st-with-virtual-engine` (the harness, a fresh recording driver, output errors cleared).
- NEW `…/golden-scenarios-are-deterministic-test`: each scenario run twice gives the same log.
- `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` (fixture `with-world`) with the new faults: default seeds, then `OUTPUT_WALK_SEEDS=200` in the background. A failure on this old code is a finding: stop, report it in As built, and fix it first in its own commit with its own test.

**P1.** Must not change: any driver call, its order, thread, frame or time; any report; the stats. Pinned by the golden, byte for byte, and P0's list unchanged.
- NEW `laser-show.backend.engine-step-test/next-action-examples-test` (§ 7.1's rows), `…/after-failure-table-test` (§ 7.2), `…/next-open-table-test` (§ 7.3).
- NEW `…/step-invariants-test`, seeded: a simulated world answers each action (ticks at random times, `:ready?` answers, sends that take 0–40 ms or fail plainly, busy or with `:reopen?`, and the run stopping), for 2,000 steps a seed, with invariants 1–9 checked on the trace. `ENGINE_STEP_FUZZ_SEED` and `ENGINE_STEP_FUZZ_SEEDS`; default seeds 1–20. A failure prints its seed and its answers, shrunk with `walk/shrink`.
- The walk at `OUTPUT_WALK_SEEDS=200`. No contact sheet: no file in `animation/`, `routing/` or `services/frame_service.clj` changes, and the golden (point counts) and `engine-wire-test` (samples) hold the frames.

**P2.** Must not change: what the runtime's engines do (they never restart). Pinned by the golden, `output-lifecycle-test`, `open-sees-cancelled-after-stop-test` (`streaming_engine_test.clj:865`) and `stop-does-not-wait-for-a-blocking-open-test` (`output_lifecycle_test.clj:883`).
- NEW `laser-show.backend.streaming-engine-test/cancelled-stays-true-after-a-restart-test`: an `:open` that waits on `cancelled?` and records each answer; Stop; a `start!` of the same map is refused while that open lives; the answers stay true, including after the thread ends and the map starts again.
- NEW `…/restart-while-a-stuck-open-lives-is-refused-test`: an open that ignores `cancelled?` for 1.5 s. `start!` throws while it lives. Once the open returns, its session is closed once and gets no send, and then `start!` works.
- The walk at 200 seeds. The runtime never restarts a map, so there's no walk step for this; the two tests above are its pin.

**P3.** Must not change: every frame (`multi-engine-test`, with `safety-runs-after-projector-effects-test`, `failing-safety-sends-an-empty-frame-test`, `unreadable-safety-fails-closed-test` and `failing-calibration-is-still-clipped-test` unchanged), and the status texts ("Show clock stalled", `multi_engine_test.clj:780`; "Test: corner pin fails skipped", `:530`).
- NEW `laser-show.backend.multi-engine-test/stale-tick-builds-no-exception-test`, counting `ex-info` as `:466` does. It fails today, with one ex-info per call.
- NEW `…/routing-log-counts-only-while-logging-test`. It fails today.
- NEW `…/skipped-calibration-copies-no-error-map-test`: `output-errors/snapshot`, redefined to count, is never called on the frame path. It fails today.
- Done (consolidation wave 3): `…/engines-skip-invalid-hosts-test` (was `create-engines-skips-invalid-hosts-test`) and `…/multiple-engines-get-unique-channel-ids-test` build their engines through `output-runtime/wanted` and `create-engine-for-projector`, keeping their assertions.
- NEW `laser-show.backend.output-errors-test/failing-key-test`, and NEW `laser-show.backend.streaming-engine-test/observe-examples-test`: every slot shape against every outcome; the transition is total.
- NEW `laser-show.backend.output-lifecycle-test/status-thread-survives-an-error-test`, B9's pin: `output-runtime/status` throws an AssertionError once, and the next status is still published. Green before and after.
- `laser-show.ui-test.preview-test` (`preview-shows-a-stalled-clock-test`, `:137`), headless; the walk at 200 seeds.

## 9. Out of scope / alternatives considered

- **Rule 12: refactor in place.** `streaming-loop`, `send-frame!` and `close!` keep their names, which their callers and tests use (`:777` → `run-engine` → `streaming-loop`; § 3's test vars). The golden and today's tests pass on the old code first.
- **Decision fns only, with the loop kept:** rejected. The sequencing (`:on-error`, then the gap, then `[]`; the skip; the reopen at the top) would stay in the shell, which is where the last pacing bugs were.
- **A backoff that grows** for `:open`: not here. The docs promise "every second" (§1.2), so it is driver-facing: a tier-2 plan of its own, likely with item 2.1's occupied DAC.
- **`with-redefs` of `timing/` instead of `:clock`:** rejected. It is global, and three tests already fake `timing/nanotime` for the thumbnail, so the engine's pacing would follow their frozen clocks.
- **The old loop kept in a test, compared old against new** (as frame-copying phase 3 does): rejected. The loop is about 250 lines over private fns; a recorded log is smaller and outlives the refactor.
- **B2:** `create-engine` moved to `test_support/engines.clj` with `stop!` (consolidation wave 3, D-2 ★): a constructor for the IDN tests, which `src/` never calls. `update-stats` and `max-gap-ns` stay in `streaming-engine`: they are pure already, and tests call them by var. `create-engines` goes (P3) because it reads app state.
- **B9:** no catch narrows (§ 1).
- **04 QW4 step 3** (doubles in `sanitize-frame`): `idn/frame_rules.clj`, safety list and active on frame-copying/p4-encode. Not here.
- **B11 (decision 4):** Future. The trigger would be a walk failure traced to a status read across atoms, or item 2.1's `:reply` needing one snapshot.
- **Item 2.1 (04 LE1), the room it gets.** LE1 puts IDN's acknowledgements in the driver: a reader thread of its own (§1.10) and a `:status` that the card already shows (C-9), so the loop needn't change. Where it does want a change, the step makes it a row, not a branch: an occupied DAC (0xEC) that should back off is a `next-open` row for a new ex-data key, and a reply's latency is a key on the `:sent` event. The shell's actions (open, `:ready?`, send, `:on-error`, close, park, await) stay as they are.

## 10. Seams and merge order

One agent builds P0–P3 in order: P0–P2 change one function's state shape, and `^:timing` runs wait until no lane is running.

| With | Where we meet | Order |
|---|---|---|
| tech-debt/05 | `show-time/latest`, `stale?` and `frame-signal`, called at `multi_engine.clj:278`, `:281` and `:329`. The engine reaches the signal only through its map | 05's move first; P3 rebases its local edit to the provider. The signal's shape (`show_time.clj:707-715`) is the engine's interface and stays |
| tech-debt/07 | `idn/driver.clj`'s counters and guard (04 #17's IDN half). `engine_wire_test` and `encoder_wire_test` stay this plan's IDN pins, unchanged | any |
| tech-debt/09 | this plan's test files (§ 8). The `streaming-loop` redef with one param for three (`streaming_engine_test.clj:220`) is 09's to fix | whichever lands second resolves; 09 leaves the walk's step table and the golden harness alone |
| tech-debt/13 | `common/timing.clj`'s `park-until`, `next-deadline`, `fps->interval-nanos` and `nanotime` stay; the three backend files' docstrings are this plan's | any |
| 02, 05, 08, 13 | `.clj-kondo/config.edn` | P1 adds its own `:config-in-ns` key; keep every sibling's entries |
| tech-debt/04 | the output effects call `output-runtime`'s public fns, which stay | any |
| frame-copying/p4-encode (active) | `sanitize-frame`'s body; P1 moves only the call | any; no shared lines |
| item 1.3 (04 MR1, open) | it passes the driver's limit to `sanitize-frame` at the call P1 moves | P1 first; 1.3 then edits the produce action |
| honest-status (proposed) | it reads `output-runtime/status` and reserves `:reply` in `engine-status` (`output_runtime.clj:261-290`) | this plan doesn't touch either |

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/09 § 1.2:** this plan owns the fixed sleeps in `backend/streaming_engine_test.clj` (15) and `backend/output_lifecycle_test.clj` (15).
  - Where the test can wait for a signal instead, replace the sleep with 09 P1's `test-support.wait` helpers (`until`, `holds-for`).
  - Keep the rest, each with its reason, under 09's per-file sleep ratchet (09 D1).
  - Do it on the branch that next rewrites the test. P0's golden harness replaces several pacing windows anyway.
- **From the 2026-12-03 review's § 10:** three `^:timing` tests in `output_lifecycle_test` failed on master: the IDN config was sent 272–279 ms apart, and the old fake DAC's `:config` rule flagged it. Check whether they still fail now that the fake DAC has been replaced by idn-mock-receiver (`70b87435`). If they do, fix the cause in P0. Moving the receiver pin is never the fix (AGENTS.md § Outside Oracles).

## As built

Nothing yet.
