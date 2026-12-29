# Buffer calibration: measure how much buffer this computer needs

**Status:** In progress (2026-12-29: P1 only; P2 waits on the answers below)   **Last verified against:** `749b367ad`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-24-buffered-pacing/` BP2 (what FB3 and FB4 still draw after a BLACKOUT)

Paths are under `src/laser_show/` unless they start with another folder. **NEW** marks what doesn't exist yet. "Lead" is the card's name for the buffer: how many ms of points a laser's queue is kept filled with (`output/fields.clj:55`, 5 to 250, default 30).

**Tier 2:** P2 saves a setting and changes what a laser's lead is read from. P1 saves nothing and changes no laser.

## Start here

The app plays its cues on this computer into sessions that reach no device, waits for the JVM to warm up, and records the most any send used of its buffer. A pure rule turns that into a lead.

| Phase | What | State |
|---|---|---|
| P1 | The rule and the measuring service, from a REPL | done, see As built |
| P2 | The setting, the button in Settings, how lasers take the number | blocked on BC1 to BC4 |

**Next is** the owner's answers, then P2 (and the full suites, by the integrator).

### Questions for the owner

- **BC1 · Where does the measured buffer live, and what about a laser whose Lead you typed yourself?** Today each laser has its own Lead, kept with the rig, and a saved show carries a copy of it. A number measured on this computer is wrong on another one. Blocks P2.
  - ★ A: it's a setting of this computer, never in a show or rig. Every laser follows it, unless you typed a Lead on that laser's card: that one stays yours, and the card gets a "Use this computer's" button. Costs one change you'll notice: lasers already in your rig all have a saved 30, which counts as typed, so you press that button once on each.
  - B: the test writes its number into every laser's own Lead. Simplest, but it overwrites what you typed, and the number travels to other computers with the show.
  - C: the test only tells you the number, and you type it in. Nothing can go wrong, but it is work on every laser.
- **BC2 · When the test ends, does the new buffer apply by itself?** A longer buffer makes lasers react later. Blocks P2.
  - ★ A: no. It shows the result with a "Use 45 ms" button, so you decide. Costs one click.
  - B: yes, at once. Costs a rig that reacts differently without you having chosen it.
- **BC3 · How long may the test make the buffer?** FB3 and FB4 can't throw away what is queued, so after E-STOP or BLACKOUT they still draw about one buffer plus the picture in progress. Past the limit, the app says this computer needs more than it allows, and to close other programs or use fewer lasers. You can still type up to 250 on a card. Blocks P2; P1 uses ★ meanwhile.
  - ★ A: 60 ms. Twice today's 30, so up to 30 ms more light after E-STOP. On the 4-core test laptop, 64 lasers never used more than 27 ms in 2 hours, and 96 went past 60 about once an hour.
  - B: 40 ms. Only 10 ms more light after E-STOP, but 96 lasers there went past it about 3 times an hour.
  - C: 100 ms. Covers more stalls. Costs up to 70 ms more light after E-STOP, and every cue reacts that much later.
- **BC4 · May the test suggest less than 30 ms on a fast computer?** Less means lasers react sooner. Blocks P2; P1 uses ★ meanwhile.
  - ★ A: no, 30 is the least. Ten quiet minutes can't show that a rare stall won't come during a show.
  - B: yes, down to 20 ms. Reacts up to 10 ms sooner. Costs a bigger chance of a short dark gap.
- **BC5 · How long does the test run?** Many stalls come from other programs that wake once a minute, so a short test misses them. At 96 lasers, 4-minute runs peaked at 22 ms, and 10-minute runs reached 198. Blocks only P2's text and button.
  - ★ A: 10 minutes, after 1 minute of warming up. It passes ten full minutes on the clock. Costs 11 minutes without output.
  - B: 3 minutes and the warm-up. Quick, but it misses more, so its number is worth less.
  - C: 30 minutes and the warm-up. Finds more. Good before a big show, too long for most people.
- **BC6 · What does the test play?** It decides which rig the number is right for. Blocks only P2's text.
  - ★ A: as many lasers as your rig has turned on, of the same types, each drawing the whole picture of your open show's cues, one cue after another (built-in cues fill up a short show). Close to your show, a bit heavier per laser. Costs a new test when the rig grows.
  - B: the same, with half as many lasers again. Leaves room to grow, but may suggest a longer buffer than you need.
  - C: always 96 lasers. One number for any rig, but far too long a buffer for a small one.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

- **A lead is a laser's own.** `make-projector-config` writes 30 into every new laser (`events/handlers/projector.clj:48`, `:62`, `:75`), the card's field changes it (`views/tabs/projectors.clj:153`, `:projectors/update-settings`, clamped at `events/handlers/projector.clj:385`), and it is saved with `[:projectors]`: the rig file, and a copy in the show's `hardware.edn` (`state/domains.clj:493`).
- **The engine reads it live,** through `lead-ms-of` (`backend/multi_engine.clj:334`), on each ask of the pull loop (`backend/streaming_engine.clj:555`). A missing one reads as 30.
- **Only a driver with a `:buffer-state` has a queue:** FB3, FB4, ILDAWave, and LSPS when its bridge replies. IDN is pushed one frame a tick; its lead does nothing and its card shows none (`views/tabs/projectors.clj:245`).
- **Each send's queue is already recorded:** `record-send!` (`profiling/frame_profiler.clj:89`) keeps `queued-us`, `taken-ns` and `sent-ns` in a ring of the engine's last 1,000 sends.
- **The warm-up already does the hard part** (`services/warm_up.clj`, `docs/OUTPUT_DRIVERS.md` §1.15): real engines, a driver's `:open-dry`, no address handed on, nothing in the status, ended by the first Stream (`before-start!`, `backend/output_runtime.clj:141`).

## 2. Root cause

How late a thread runs is the computer's doing (cores, other programs, the OS), so one default can't fit: 4 to 48 lasers on the test laptop never used over 16 ms, and a busy Mac used over 100. Nobody can guess their own, and nothing in the app says it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `services/warm_up.clj` `dry-config` `:52`, `output-kind` `:60`, `dry-driver` `:80`, `engines` `:94`, `cues` `:141`, `stop-engines!` `:175`, `cancel!` `:200`, `stop!` `:207` | moved to **NEW** `services/dry_run.clj`, used by both. One slot holds the one dry run there is, so one `cancel!` ends either |
| `offline-render/play!` (`services/offline_render.clj:111`) | renders each cue tick by tick as it is played, so the rendering's load is there throughout |
| `samples-since` (`profiling/frame_profiler.clj:40`) | read for one ring, by **NEW** `sends-since` |
| `fields/lead-ms` (`output/fields.clj:55`) | the least the rule suggests is its `:default` |
| settings.edn (`state/settings_file.clj`, `domains/machine-config-keys` `:479`) | P2: where a computer's own settings already live |

## 4. Changes per namespace

**P1**
- `laser-show.services.dry-run` (**NEW**): what the warm-up and the test share. `start! [thread-name work]` stops the run before it, gives a promise of what `(work going?)` returns, `:streaming` when output is wanted, `:failed` when it throws. It is a namespace of its own because the test isn't a warm-up.
- `laser-show.services.warm-up` (existing): keeps its numbers (96 sessions, 60 cues, 2 ticks) and `start!`.
- `laser-show.output.lead-advice` (**NEW**, pure): `used-ms [lead-ms send]`, `advice [readings limits]`, `limits`.
- `laser-show.services.buffer-calibration` (**NEW**): `start! [state times]`, `standard-times`.
- `laser-show.profiling.frame-profiler`: **NEW** `sends-since [ring from-ns]`.
- `laser-show.app`: gives `dry-run/cancel!` to `output-runtime/open!`, in `start-test!` too, so a run from a test-mode REPL also ends on Stream.

**P2, on the ★ answers**
- `state/domains.clj`: **NEW** `[:config :output]`, in `machine-config-keys`; and how the running test shows, **NEW** `[:backend :buffer-calibration]`.
- `events/handlers/projector.clj`: a new laser has no `:lead-ms`; a cleared field removes it.
- `backend/multi_engine.clj`: `engine-inputs` (`:34`) carries this computer's lead, and `lead-ms-of` reads the laser's, then this computer's, then 30. No safety-stage fn changes.
- `views/tabs/projectors.clj`: the card says which of the two it is, with "Use this computer's".
- `views/tabs/settings.clj`: a Buffer section under OUTPUT with Test, Stop, the result and "Use N ms". The app never offers the test by itself.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| the running dry run (P1) | an atom in `services/dry_run.clj` | `start!`, `stop!` | no |
| `[:config :output :lead-ms]`, `:lead-test` (**NEW**, P2) | settings.edn: this computer's | the "Use N ms" handler | no, as the other machine settings |
| `[:backend :buffer-calibration]` (**NEW**, P2) `{:run-id :state :result}` | runtime state, not saved | the start handler, then the completion event, ignored unless its `:run-id` is the current one | no |
| `[:projectors id :lead-ms]` (existing) | the rig | `:projectors/update-settings`, as now | yes, as now |

## 6. Events and effects (P2)

| Key | Exists? | From | Pure? |
|---|---|---|---|
| `:output/test-buffer`, `:output/stop-buffer-test`, `:output/buffer-tested`, `:output/use-tested-lead` | **NEW** | the Settings section; `buffer-tested` from the effect | yes |
| effect `:output/run-buffer-test` | **NEW**: `buffer-calibration/start!` off the event thread, dispatches `buffer-tested` | the first handler | no |
| `:settings/write` | yes (`events/core.clj:831`) | as now | no |

## 7. The rule, data and invariants

**Used** of one send = lead − queue when the engine asked + the time until the send returned. At or over the lead, the queue ran dry.

**The test's lead is the limit (60),** not 30: a queue can't show a stall longer than itself, and nothing over the limit is ever suggested.

**The suggestion** = worst + the larger of 10 ms and half the worst, rounded up to 5, then held between the least (30) and the limit (60).

| Worst used, ms | With margin | Suggests | Verdict |
|---|---|---|---|
| 8 | 18 | 30 | `:enough` |
| 16 (4 to 48 lasers, laptop) | 26 | 30 | `:enough` |
| 21.9 (96 lasers, a 4-minute run) | 32.9 → 35 | 35 | `:longer` |
| 27 (64 lasers, the worst of 2 h) | 40.5 → 45 | 45 | `:longer` |
| 40 | 60 | 60 | `:longer` |
| 41 | 61.5 → 65 | 60 | `:too-slow`: needs more than the limit |
| no reading | – | nil | nothing had a queue |

**Why that margin.** The least, 10 ms, covers what a reading can't see: FB3 and FB4 count points they still hold back as queued, up to about 5.5 ms of a 500-point picture. Half the worst is for stalls rarer than the test is long. It is a judgement, *unverified*: at 96 lasers on the laptop the stalls thin out about 2.7 times every 14 ms (37 episodes of 20 ms or more in 2 h, 18 of 30, 6 of 40, 2 of 60), so an honest 2-hour promise from 10 minutes would need about 34 ms more, over any limit worth having.

**What the user is told (P2):** "During this test your computer needed up to 27 ms. 45 ms leaves room for a bit more. It can't promise that nothing slower happens during a show: test again after you add lasers, or on the show computer with the programs you'll have open." With `:too-slow`: "This computer needs more than the 60 ms allowed. Close other programs, or run fewer lasers." It also names the time of the worst stall, since one on a full minute points at another program.

**A result:**

```clojure
{:outcome :measured :verdict :longer :lead-ms 45 :needs-ms 45 :worst-ms 27.0
 :worst-at-ms 1798545660031 :stalls 1   ; times a 30 ms buffer would have run dry
 :lasers 64 :measured 64 :left-out 0 :secs 600}
{:outcome :no-queue}   ; IDN only, or no driver that knows its queue
{:outcome :streaming}  ; not started: output is on
{:outcome :stopped}    ; Stream was pressed, or stop!: no number from part of a test
{:outcome :failed :message "…"}
```

**What it plays (BC6).** One dry session per laser that is on, with its own driver, scan rate and settings. Push drivers play along for their load and are not measured. Each session is in every zone group. A cue plays for half a second, 60 cues over and over, so the warm-up minute plays each twice and compiles it: a cue first seen in the test would count the compiler as the computer's fault. When a picture is dark, a laser repeats its last lit one: a dark queue runs dry by design, and would read as a stall.

**While streaming** it refuses, since it would take CPU from the show. Stream during a test ends it at once; its sessions close behind it, as the warm-up's do.

Invariants:
1. Only `:open-dry` is called, with no address; nothing in the status, the registry, the error list or app state.
2. The suggestion is a multiple of 5 within the limits, and never falls when the worst rises.
3. `:needs-ms` is at least 10 ms over the worst.
4. A stopped or refused test gives no number.

**What it can't tell:** the network, USB and the DAC's own clock (dry sessions stay on this machine); a device whose queue is shorter than 60 ms, or a picture too long for the room left beside 60 ms of points (over about 1,880 at 30,000 pts/s on FB3 and FB4), both of which read as using more than they did; stalls rarer than the test is long. LSPS isn't measured: no bridge answers a dry session.

**P2's contract:** settings.edn gains `:output {:lead-ms 45 :lead-test {:at-ms 1798545720000 :worst-ms 27.0 :lasers 64}}`. A `:lead-ms` that is missing or not a number is none; others are clamped (`fields/clamp-lead-ms`). It is never in a show zip or rig file. Pinned first: `persistent_test`'s show and rig round trips.

| Laser's own | This computer's | Lead |
|---|---|---|
| – | – | 30 |
| – | 45 | 45 |
| 30 | 45 | 30 |
| `##NaN` | 45 | 45 |

## 8. Tests

P1, unit:
- **NEW** `laser-show.output.lead-advice-test`: `used-ms-test`; `advice-test` (the table above, the invariants over 0 to 100 ms, stalls merged within a second).
- `laser-show.services.warm-up-test` (existing) holds that no dry run reaches a device.
- **NEW** `laser-show.services.buffer-calibration-test`: a fake queue is measured, and a stall made on purpose shows; only `:open-dry` is called; Stream ends it with `:stopped`; it refuses while streaming; a rig of IDN alone gives `:no-queue` at once.

P2: rows in `multi_engine_test/lead-ms-of-reads-the-newest-snapshot-test`, `projector_handlers_test/lead-ms-clamps-test`, `persistent_test` (settings.edn has it, a show and a rig don't) and the open sweep's fixture; one **NEW** TestFX test of the Settings section with the service stubbed.

By hand, when a machine is quiet: the test on `pop-os` with 64 and 96 simulated FB4s, beside the probe's numbers.

## 9. Out of scope / alternatives considered

- **Changing the lead while the show runs, from its own late sends:** the honest cure for rare stalls, but it moves the E-STOP delay without asking. Later, if the test proves too short-sighted.
- **The launch warm-up as the test:** 4 s long and on cold code; it measures the compiler.
- **A synthetic load instead of the app's cues:** measures the wrong code.
- **Measuring at 30 ms:** any stall past 30 would read as about 30, so "needs 45" and "needs 200" would look the same.
- Refactor in place: `warm_up.clj` splits, its behaviour stays.

## As built: P1 (2026-12-29, branch `buffer-calibration/plan`)

| Commit | What |
|---|---|
| `08bf9cf15` | `output/lead_advice.clj`: the rule of § 7 and its table test |
| `363d64e5f` | `services/dry_run.clj` out of `warm_up.clj`; the profiler's `sends-since`; the app gives `dry-run/cancel!` to the output runtime |
| `9b79c95f6` | `services/buffer_calibration.clj`, its tests, `docs/OUTPUT_DRIVERS.md` §1.15, AGENTS.md's table |

**From a REPL,** with output off, in the app or its test mode (11 minutes):

```clojure
(require '[laser-show.services.buffer-calibration :as calibration])
(def result (calibration/start! (laser-show.state.core/get-raw-state) calibration/standard-times))
(deref result 0 :running)
(laser-show.services.dry-run/cancel!)   ; or press Stream
```

**Tests, green:** `lead-advice-test`, `buffer-calibration-test`, `warm-up-test`, `docs-test`, `comments-test`, `or-defaults-test`, the profiler's, and the headless `start-loads-addons-before-the-scan-test`; kondo on `src test scripts`, and the reflection check. Red with the code broken on purpose: without the lit repeat `a-dark-cue-is-no-stall-test`, without the stopped check `no-number-test`, without the ring read `a-stall-reaches-the-result-test`.

**Smoke on the Mac** with the Pangolin add-on's real dry sessions (`latency-bench`'s checkout), 30 s and 30 s, other programs running, so not evidence of speed: 4 FB4s, 16 FB4s and 4 FB3s all measured, worst 10.1, 7.5 and 13.4 ms, no false stall over the 60 cues; IDN alone gave `:no-queue` at once; no thread, engine or status left behind.

**Different from § 4:**
- The warm-up now renders each cue's second tick while the first plays, not both before. Same cues, ticks and pace; its effect on the first second of output is *unverified* and was last measured on the Windows laptop before this.
- `start-test!` gives the runtime `dry-run/cancel!` too.

**Left:** P2. The full 10 minutes has not been run, nor anything at 64 or 96 lasers; both wait for a quiet machine. Nothing here touches the safety stage.
