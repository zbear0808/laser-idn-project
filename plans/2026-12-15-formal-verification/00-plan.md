# Formal verification: port pstack's skills, and model-check the output lifecycle

**Status:** In progress: Phases 1, 2 and the review fix round landed (2026-12-15), the model updated at `cee7a22c` (the skill's sync); left: fix plans for FV1, FV5, FV6, FV8, FV9, FV10 (none exists; FV3, FV4, FV11, FV12 are tracked in `2026-12-16-walk-races` §3)   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-13-tech-debt-review G1 (00-overview.md:84), 2026-12-13-real-peers F1 (00-plan.md:16)

## Start here

Built and landed: `clj -M:tlc` (`scripts/tlc.clj`), `create-formal-verification-skill`, `maintain-formal-verification-skill`, `docs/FORMAL_VERIFICATION.md`, and `.agents/skills/verify-output-lifecycle/` with its replays (`clj -M:<platform>:test:fv-replay`). As built: `as-built-p1.md`, `as-built-p2.md`, `as-built-fix-runner.md`, `as-built-fix-model.md`; reviews: `review-model.md`, `review-quality.md`.

The model breaks on these orderings in the code, each replayed against the real engine: FV1, FV8, FV9, FV10 (no `[]` before the close), FV3, FV4 (a call after `:close!`), FV5, FV6 (`:status` after a close or a reopen throw). FV2 is the recorder's stricter rule, allowed by Q2. FV7 (`drain!` returns while an engine runs) needs the lifecycle thread descheduled across both of `drain!`'s waits and is outside the model. G1 is most likely H1 (the recorder's stand-in for "the app gave up"), not shown.

Next is the owner's two answers, then one tier-2 fix plan for the findings: (a) FV10 and FV9: widen C-13's text to "a send that throws", or send the tail after such a throw; (b) FV1, FV8, FV9 change the dark tail, so they need the owner's yes (AGENTS.md § Safety Stage). When that plan exists, delete this one (planning guide rule 11).

**Owner's answers (2026-12-15):** "let's work on making this", with every ★: Q1 A (the output lifecycle), Q2 A (at least one `[]` last is P1; all 3 is P1b, reported), Q3 A (CI runs the runner's own test and the docs test, not TLC), Q4 A (statechart later, by name only), Q5 A (port the maintain skill now), Q6 A (a finding is reported with its replay and gets a tier-2 plan of its own). The owner added one requirement: **clear documentation on when and why the model has to change** (§4.1, `docs/FORMAL_VERIFICATION.md`), and every skill the work needs.

**Tier.** Tier 1 by the paths it changes (`.agents/skills/`, `scripts/`, `deps.edn`, `AGENTS.md`, one CI step): no saved file, wire format, outside API, lifecycle code or safety-stage file changes. It uses the full template because it ships a tool, and what that tool reads is tier 2 (the driver and engine lifecycle). It has no contract part: nothing it changes is saved or sent. A finding the model makes about product code becomes a tier-2 plan of its own (Q6).

**Probes**, at 6f7df0f4, outside the repo (`~/scratch/fv-probe/`), on the owner's Mac (Apple silicon):
- `java -version`: OpenJDK 25.0.5 (Homebrew). CI sets up Temurin 25 in every job (`.github/workflows/build-and-test.yml:49-52`, `:181-184`, `:292-295`).
- tla2tools.jar v1.7.4 from `https://github.com/tlaplus/tlaplus/releases/download/v1.7.4/tla2tools.jar`: 2,274,532 bytes, sha256 `936a262061c914694dfd669a543be24573c45d5aa0ff20a8b96b23d01e050e88`, the same pin statechart uses (`~/scratch/pstack/statechart/scripts/run.ts:67-68`). It reports "TLC2 Version 2.19 of 08 August 2024". It is not on Maven Central (`search.maven.org` finds no `tla2tools`; `repo1.maven.org/maven2/org/lamport/tla2tools/` is 404), so no `deps.edn` coordinate can fetch it.
- A 4-state spec (`Tiny.tla`, one invariant that breaks) under `java -cp tla2tools.jar tlc2.TLC -workers 1`: the violation and its 3-step trace ("State 2: <Inc line 5 …>"), in 0.68 s wall. 1.7.4 has no `-dumpTrace`; the trace is read from TLC's text output.
- statechart: `node --version` v26.13.0 (its launcher takes Node ≥ 23.6; Deno 2 is also installed). No `mise`, so it can't install TLC itself; with `TLA2TOOLS=<the jar>` set (`run.ts:186-188`) it ran `Tiny.tla`: exit 1, `report.md` with "Small breaks / The shortest path has 3 steps", and `chart.mmd`. Its one npm dependency, `fast-check`, is only for its own tests (`scripts/package.json`).

## 1. Current behaviour (file:line)

### 1.1 The lifecycle, as threads and atoms

| Thread | What it runs | Shared state it touches |
|---|---|---|
| `output-streaming-<id>` (`idn-streaming-<id>`) | `run-engine` (`streaming_engine.clj:479`) → `open-session!` (`:440`) → `streaming-loop` (`:312`) → `send-dark-tail!` (`:299`) → `drop-session!` (`:472`) on a reopen | `:running?`, `:session`, `:stop-deadline`, `:thumbnail` (`create-driver-engine`, `:87`) |
| `output-lifecycle` | `run-next!` (`output_runtime.clj:153`) → `sync!` (`:134`) / `stop!` (`:149`) → `start-engine!` (`:121`), `stop-engines!` (`:88`) → `se/stop-all!` (`streaming_engine.clj:530`) | `!registry`, `!runtime`, `!queue`, `!intent` (`output_runtime.clj:50-63`), each engine's `:running?` and `:session` |
| the caller of `drain!` (`output_runtime.clj:352`): `app/stop!` (`app.clj:281`, 2000 ms) or `output-drain-on-shutdown` (`:377`) | closes the runtime under `lock`, waits for the lifecycle thread (`stop-lifecycle!`, `:340`), then `stop-engines!` (`:368`) | the same |
| `output-close-<id>` | `close-session!` (`streaming_engine.clj:423`): the driver's `:close!`, joined for `CLOSE_MS` (`:32`) | the session |
| `output-status` | `publish-status!` (`output_runtime.clj:271`) → `poll-driver-status!` (`streaming_engine.clj:559`) | `:session`, `:running?` |

The steps that matter, each one atom operation or one driver call:
- **Stop** (`stop-all!`, `:530-546`): set `:stop-deadline` to now + `STOP_JOIN_MS` (`:519`, 1000 ms); CAS `:running?` true → false (`:537`); `revoke-run!`; join the thread until the deadline (`:541`; an interrupt ends the join and stays set, `join-within`, `:416`); then `close!` (`:523`): `reset-vals!` `:session` to nil (`:525`), and `:close!` on a new `output-close-<id>` thread.
- **The streaming loop** (`:336-401`): checks `@running?` at the top (`:336`), parks, checks it again (`:343`), calls the frame provider (`:351`), sanitizes, then `:send-frame!` (`:359`). Nothing between `:343` and `:359` reads `:running?` or `:session` again.
- **The dark tail** (C-13, `:403-404`, `:299-310`): only when a frame went out and the last didn't throw. `cutoff` is the stop deadline less a quarter interval (`:301`); `in-time?` is "before `cutoff`, and `:session` still holds this session" (`:302-303`). Each of the `DARK_FRAMES` (`:37`, 3) `[]` goes only while `in-time?` (`:309`); a device-paced driver whose `:ready?` says no skips that one (`dark-frame!`, `:286`).
- **The runtime's start** (`start-engine!`, `output_runtime.clj:121-132`): `create-engine`, then `register!` (`:103`, refused once closed), then `se/start!` (`:125`, which sets `:running?` true, `streaming_engine.clj:491`), then `(when (closed?) (stop-engines! [id]))` (`:127`).
- **The runtime's stop** (`stop-engines!`, `:88-101`): `stop-all!` on the entries, then drops every entry whose engine is in the stopped list or isn't running (`:93`), since d4ea8e25 ("drain! clears an engine another stop already ended").

The contract these promise to a driver is `docs/OUTPUT_DRIVERS.md` §1.7: C-3 (`:141`, never used after `:close!`), C-4 (`:142`, `:close!` at most once, and it must work under a stuck send), C-8 (`:146`), C-9 (`:147`), C-13 (`:151`, `[]` up to 3 times before the close, with the cases that send none).

### 1.2 What tests reach today

- `laser-show.backend.output-runtime-walk-test` (`test/laser_show/backend/output_runtime_walk_test.clj`): seeded walks of Stream, Stop, edits, drains (timeout 0/50/250/2000 ms, interrupted before or during, `:291`) and driver faults (blocked opens, sends and closes, `:285-290`), over real threads. Its contract check is the recording driver's monitor.
- `laser-show.output.recording-driver` (`test/laser_show/output/recording_driver.clj`): a pure monitor `step` (`:133`) over each call's enter and exit, checking C-1, C-2, C-3, C-4, C-7, C-8, C-12 and C-13 (`clauses`, `:11-16`). Its C-13 check (`:102`) fires when a close comes with no dark tail **and the sender thread is not alive at the moment `:close!` is called** (`:259-261`, added in ff41d918 "C-13's check skips a close the app forced under a live streaming thread"). That is a stand-in for the doc's "the app gave up waiting for the projector's thread".
- `output-lifecycle-test`, `streaming-engine-test`, `output-runtime-test`: fixed orderings, made with latches and blocks.

No test controls the order of the threads: the walk tries random timings, so a race shows up as a seed that fails 1 time in 100 and passes alone.

### 1.3 Open findings in this area

- **G1** (`plans/2026-12-13-tech-debt-review/00-overview.md:84`, written 2026-12-14 10:43, after d4ea8e25 at 02:08): the 200-seed walk fails C-13 on 1–2 seeds in 200, on master too, and each seed passes alone. "Next: reproduce with a fixed seed under load, then name the race at `file:line`." Open. `streaming_engine.clj` hasn't changed since 7db3c13f (2026-12-14 02:31).
- **real-peers F1** (`plans/2026-12-13-real-peers/00-plan.md:16`): `poll-driver-status!` reads `:session` (`streaming_engine.clj:566`) and `:running?` (`:568`), then calls `:status` with no lock, so a close in between gives a driver `:status` after `:close!` (C-3) or after a `{:reopen? true}` throw (C-8). "No test sees it yet." Open.

### 1.4 Orderings read from the code: the model's first questions

These come from reading the code. None has been run. The model's first run says whether each is reachable, and each one it reaches is replayed against the real code (§8) before anyone calls it a bug.

| # | The ordering | What it breaks | Where |
|---|---|---|---|
| H1 | A stop's join runs out or is interrupted (`drain!` with 0 ms interrupts the lifecycle thread, `output_runtime.clj:347-349`) while the tail runs; `close!` clears `:session` (`streaming_engine.clj:525`), so `in-time?` turns false (`:303`) and the tail ends; the streaming thread exits before `output-close-<id>` reaches `:close!`, so the recorder sees a dead sender and flags C-13. | The recorder's C-13 check only: the doc exempts a stop whose wait ran out or was interrupted (`OUTPUT_DRIVERS.md:151`). If this is G1, G1 is a race in the test's stand-in, not in the code. | `recording_driver.clj:102`, `:259-261` |
| H2 | A lit send stuck until just before `cutoff` returns; the first `[]` goes, and the next ones fall past `cutoff`. The thread ends inside the join's deadline: the app did not give up waiting. | The recorder's C-13 (it wants the last 3 sends dark, `no-dark-tail?`, `:79-85`); the doc says "up to 3" (Q2). | `streaming_engine.clj:301-310` |
| H3 | The frame provider is slow past `:343`; the join runs out at `STOP_JOIN_MS`; `close!` closes the session; the thread then calls `:send-frame!` on it with a lit frame. | C-3 (a call that *starts* after `:close!`; C-4 covers one already in flight). The DAC's last picture is lit, after the close. | `:343`, `:351`, `:359`, `:541-546` |
| H4 | F1: `:status` after `:close!`. | C-3, C-8 (C-9) | `:559-576` |
| H5 | `drain!`'s waits run out while the lifecycle thread is between `register!` and `se/start!`; `drain!`'s `stop-engines!` finds the engine not running, so `:93` drops it; then `se/start!` starts it, and `:127`'s `stop-engines! [id]` finds no entry. The engine streams on with no entry, after `drain!` returned. | P3 (§2) | `output_runtime.clj:88-101`, `:121-132`, `:352-371` |

## 2. Root cause

Why tests leave this open: the lifecycle's promises are about the order of four threads' atom operations, and the walk samples orders by timing. It found G1 and can't name it; it never reaches H5, whose window is a few instructions wide and needs a 2.5 s stall there (in the walk, 0.5 s with a 0 ms drain). A model checker tries every order of the modelled steps, so it either names the shortest order that breaks a promise or says none does, within its bounds.

### 2.1 The target, ranked

| Rank | Candidate | Concurrent? | Why |
|---|---|---|---|
| 1 | **Output lifecycle** (`backend/streaming_engine.clj`, `backend/output_runtime.clj`, C-1…C-13) | yes: 4–5 threads over shared atoms (§1.1) | Two open races (G1, F1), three more orderings read from code (§1.4); a break is light after Stop, a send to a closed DAC, or a thread left streaming after quit; the walk reaches it only by chance. Tier 2 (planning guide 4). |
| 2 | Kill latch (`backend/dark_latch.clj`, `events/latching.clj`, the check in `multi_engine.clj:181`) | yes: dispatching threads, the event thread, every streaming thread | BLACKOUT's harm is the worst (light after a kill). But it's 97 lines built around one CAS'd `AtomicLong`, designed against this very race (`dark_latch.clj:1-6`), with 3 + 7 tests (`dark_latch_test.clj`, `latching_test.clj`) and no open finding. One question a model could answer: how many lit frames can follow an engage (the provider reads `engaged?` once per frame, `multi_engine.clj:181`, then builds it). The second target, after this plan. |
| 3 | Event pipeline's write-on-event-thread rule (`events/core.clj`) | yes | Enforced at run time: the strict guard throws off the event thread (`plans/2026-12-12-halve-review/verify-b.md@5257d6b5:12`). A model would restate a guard that already fails loudly. |
| 4 | Vibes engine's five keys and stuck-key watchdog (`vibes/engine.clj`) | no: pure handlers on the event thread | A sequential state machine: `engine_fuzz_test.clj`'s seeded walks over the real pure fns are the right tool, and already run. |
| 5 | Show lock (`events/show_lock.clj`), timecode hub (`input/timecode_hub.clj`) | no: pure guards; pure decoders behind one atom (`timecode_hub.clj:132`) | Table tests over pure fns reach every case. |

### 2.2 The properties

Each a TLA+ `INVARIANT` in `OutputEngine.tla` (P1, P2) or `OutputRuntime.tla` (P3).

- **P1, dark before close (C-13).** *Property:* when a stop closes a session whose streaming thread ended inside the join's deadline, the last frame that session was sent is `[]`, if it was sent any frame and the last send didn't throw. *Harm:* over UDP a lost close leaves a DAC that holds its last frame drawing a lit picture after Stop. Code: `streaming_engine.clj:299-310`, `:403-404`, `:523-546`. A second invariant, P1b, checks the recorder's stricter form (the last `DARK_FRAMES` sends all `[]`); which one is the promise is Q2.
- **P2, no call after close (C-3, C-4, C-8).** *Property:* no `:send-frame!`, `:ready?` or `:status` on a session starts after its `:close!` began or after its `{:reopen? true}` throw, and `:close!` runs at most once per session. *Harm:* a frame built before Stop reaches the DAC after its close (its last picture lit), and an add-on's `:status` or `:send-frame!` runs on a handle it already freed. Code: `:336-359`, `:440-477`, `:523-546`, `:559-576`.
- **P3, nothing left running after drain! (C-10, inv 1 of the walk).** *Property:* when `drain!` returns, no engine's `:running?` is true and every session that was opened is closed or closing. *Harm:* a projector keeps streaming after Quit or `app/stop!`, and nothing in the app can stop it any more. Code: `output_runtime.clj:88-132`, `:340-371`.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `.agents/skills/deslop/SKILL.md`, `quality-review/SKILL.md` (both "Adapted from cursor/plugins …") | The port's voice: a first line naming the source, the repo's words, no Cursor names |
| `review-plan` skill (`.agents/skills/review-plan/SKILL.md`) and `.opencode/agent/reviewer.md` | Replace pstack's `arena`/subagent fan-out: the create skill's target survey fans out to `reviewer` agents, as review-plan does |
| `clojure-practice` skill §1 (a loop before a theory) | The replay of a counterexample against the real code |
| `laser-show.output.recording-driver/recording-driver` (`test/laser_show/output/recording_driver.clj:164`), its block and fail hooks (`:166-167`) | Replays each counterexample in order against the real engine (§8). Its `step` (`:133`) is what P1/P2 must agree with, clause for clause |
| `output-runtime-walk-test` (`OUTPUT_WALK_SEED`, `:32-33`) | The seed G1 names is one replay; the model doesn't replace the walk |
| `scripts/callgraph.clj` + `:callgraph` alias (`deps.edn:249-252`) + `scripts/callgraph_test.clj`, run by CI's lint job (`build-and-test.yml:87-89`) | The shape of the new runner: a `scripts/` namespace, an alias with `:replace-paths ["scripts"]`, a test the lint job runs |
| `laser-show.docs-test/prose-names-resolve` (`test/laser_show/docs_test.clj:164`), `instruction-paths-exist` (`:95`), `instruction-aliases-are-in-deps-edn` (`:109`) | Free drift alarms: every backticked `laser-show.x/name`, path and `clj -M:` alias in a SKILL.md must resolve, so a renamed or moved covered fn turns docs-test red in CI (it runs in the dev-mode job, `build-and-test.yml:246`) |
| `laser-show.comments-test` over `.agents/skills` and `scripts` (`test/laser_show/test_support/source_comments.clj:14-17`) | Holds the new `.clj` files to the no-comments rule. It reads only `.clj/.cljc/.cljs/.bb` (`:402-410`), so `.tla` files are outside it |
| `scripts/lanes` | Names the scratch worktree for the breaks (§8), and its cleanup |

## 4. Changes per file

### Phase 1: the ports and the runner (branch `formal-verification/p1`)

- `.agents/skills/create-formal-verification-skill/SKILL.md` (**NEW**): the port of pstack's (§9.2 lists every change).
- `.agents/skills/maintain-formal-verification-skill/SKILL.md` (**NEW**): the port of pstack's, if Q5 says now.
- `scripts/tlc.clj` (**NEW**, ns `tlc`): the one TLC runner every verify skill uses. Justified: no repo code runs Java tools from a pinned download, and every verify skill would otherwise copy the fetch and the trace reading. Fns (public, docstrings; the rest private, none):
  - `jar-file []`: `~/.cache/laser-show/tla2tools-1.7.4.jar`, downloaded over `java.net.http` when missing, and its sha256 checked on every run; a mismatch deletes it and stops.
  - `run-spec [tla-file]`: TLC with `-workers 1 -deadlock -config <same name>.cfg`, through the `java` of `java.home`, in a temp `-metadir`; returns `{:spec :states :seconds :results [{:invariant :holds? :trace [{:action :line :vars}]}]}`. On a violation it reruns without that invariant, as statechart does (`SKILL.md`, "Read the TLA+ report"), so each invariant gets its own result.
  - `labels [skill-dir]`: reads the skill's step table (the `| Action | Step in the code |` table in its SKILL.md) so a trace prints in the code's words.
  - `stale [skill-dir]`: reads the skill's `Sync:` line and the paths in its coverage table, and lists `git log --oneline <sync>..HEAD -- <paths>`.
  - `-main [skill-dir | --jar]`: runs every `*.tla` in the folder, prints §7.2's report, exits 1 when any invariant breaks, 2 on a tool error. `--jar` prints the jar's path (for `TLA2TOOLS` if statechart is installed, Q4).
- `scripts/tlc_test.clj` (**NEW**): the trace reader over canned TLC 2.19 output, the step-table reader, the sha mismatch path; no download, no Java child.
- `deps.edn` (existing): **NEW** alias `:tlc {:replace-deps {} :replace-paths ["scripts"] :main-opts ["-m" "tlc"]}`, with the usage line the other tool aliases carry.
- `.github/workflows/build-and-test.yml` (existing): one lint-job step, `clojure -X:tlc tlc-test/run`, beside the callgraph test (Q3 decides whether TLC itself runs).
- `AGENTS.md` § Skills and Commands (existing): one line each for the two skills (and `verify-output-lifecycle` in Phase 2). `.agents/skills/integrate/SKILL.md` (existing): one line in the gate: when the diff touches a file in a verify skill's coverage table, run that skill.

### Phase 2: the first verify skill (branch `formal-verification/p2`)

Run the create skill once, as written. One agent alone (AGENTS.md § Parallel Agents: one function and state shape).

- `.agents/skills/verify-output-lifecycle/SKILL.md` (**NEW**): §7.1.
- `.agents/skills/verify-output-lifecycle/OutputEngine.tla`, `OutputEngine.cfg` (**NEW**): one engine, its streaming thread, one stop, the close thread, the status thread; P1, P1b, P2.
- `.agents/skills/verify-output-lifecycle/OutputRuntime.tla`, `OutputRuntime.cfg` (**NEW**): the lifecycle thread's start and stop, one `drain!`, the registry; the engine abstracted to `:running?`, its thread and its session; P3.
- `plans/2026-12-15-formal-verification/as-built-p2.md` (**NEW**): each property's result, each counterexample in the code's words, its replay (§8), the breaks the model caught.

No `src/` or `test/` file changes in this plan. The spec files hold no comments: their action and variable names are the code's, and the step table in SKILL.md is the one place that ties each action to its code (one copy).

### 4.1 When and why the model changes (the owner's requirement)

- `docs/FORMAL_VERIFICATION.md` (**NEW**, Phase 1; Phase 2 adds its output-lifecycle section): for a reader who has never seen TLA+.
  - **What a model is here:** a hand-written description of the steps where threads meet, checked by TLC over every order; it never reads `src/`, so it can pass while describing code that no longer exists. That is *why* it must change with the code.
  - **Change the model when a change to covered code alters any of:** (1) the order of two steps in the step table; (2) what one step does in one go (a step split in two, two merged, a lock added or removed); (3) shared state another thread reads or writes (a new atom field, a new thread, a new driver call); (4) a guard (a `closed?`, `running?` or session check added, removed or moved); (5) a wait, timeout or deadline being added, removed or changing what happens when it runs out (not its value in ms); (6) the promise itself (a C-n clause in `docs/OUTPUT_DRIVERS.md` §1.7, which becomes an invariant); (7) a case the bounds can't reach (two engines sharing a stop deadline).
  - **Don't change the model for:** frame content and the safety stage's maths, a constant's value, logging, status words, a rename (update the step table only; the docs test fails until you do), or a refactor that keeps every step and its order. Each of these still moves the sync commit, after you confirm the model describes the new code.
  - **How you find out:** `clj -M:tlc <skill dir>` prints the covered files changed since the sync commit; `integrate` runs the verify skill when a diff touches covered code; the docs test fails when a function named in a step table is renamed or moved.
  - **When TLC goes red after a change:** a modelling error or a bug in the code; replay the trace against the real engine with the recording driver to tell which, and never weaken an invariant to make it pass.
  - A worked example for each trigger, from the output lifecycle (Phase 2): e.g. trigger 1 is B2 of §7.5, trigger 4 is B4, trigger 6 is Q2's "at least one `[]`".
  - The step table and coverage list stay in the verify skill (one copy); the doc points at them and doesn't repeat them.
- `AGENTS.md` § Key Documentation: one line for the doc. `docs/OUTPUT_DRIVERS.md` §1.7 (existing, not the safety stage): one sentence saying a change to the lifecycle's order of steps changes the model, linking the doc. `create-formal-verification-skill` tells the next model's author to add its section to the same doc.

## 5. State placement

n/a: the plan adds no app state, runtime atom or saved key. The one new file outside the repo is the jar cache, `~/.cache/laser-show/tla2tools-1.7.4.jar`, written only by `tlc/jar-file`.

## 6. Events and effects

n/a: no event, handler or effect is added or changed. The model describes threads, not events.

## 7. Data examples and invariants

### 7.1 The verify skill's frontmatter and coverage record

```markdown
---
name: verify-output-lifecycle
description: Model-check the output lifecycle (a projector's streaming thread, Stop's stop-all! and close, drain! on quit) with TLC against three promises - dark before close (C-13), no driver call after :close! (C-3, C-4, C-8), and no engine left running after drain!. Use before changing or reviewing backend/streaming_engine.clj, backend/output_runtime.clj or §1.4/§1.7 of docs/OUTPUT_DRIVERS.md, when output-runtime-walk-test fails a seed, or when asked whether a stop or close ordering is safe.
---
```

The record, one table in the SKILL.md, one row per action (excerpt):

| Action | Step in the code | Covers |
|---|---|---|
| `StopSetsDeadline` | `laser-show.backend.streaming-engine/stop-all!` resets `:stop-deadline` | P1 |
| `StopClearsRunning` | `stop-all!`'s CAS of `:running?` | P1, P2, P3 |
| `JoinEnds` / `JoinTimesOut` / `JoinInterrupted` | `stop-all!`'s `join-within` | P1, P2 |
| `CloseClearsSession` | `close!`'s `reset-vals!` of `:session` | P1, P2 |
| `DriverClose` | `:close!` on `output-close-<id>`, `close-session!` | P2 |
| `LoopSeesRunning` | `streaming-loop`'s second `@running?` | P2 |
| `SendLit` | `streaming-loop`'s `send-frame!` `:normal` | P1, P2 |
| `TailInTime` | `send-dark-tail!`'s `in-time?` | P1 |
| `SendDark` | `dark-frame!`'s `send-frame!` `:stop` | P1 |
| `StatusCall` | `poll-driver-status!` | P2 |
| `RegisterEngine` / `StartEngine` / `ClosedRecheck` | `output-runtime`'s `register!`, `se/start!`, `(when (closed?) …)` in `start-engine!` | P3 |
| `DrainCloses` / `DrainWaitEnds` / `DrainStops` | `drain!` | P3 |

```text
Sync: 6f7df0f4  (move it only after confirming the models describe the code at the new commit)
Covers: src/laser_show/backend/streaming_engine.clj, src/laser_show/backend/output_runtime.clj,
        docs/OUTPUT_DRIVERS.md §1.4, §1.7
Bounds: 1 engine, at most 2 sessions (one reopen), 2 lit frames, DARK_FRAMES = 3, 1 stop, 1 drain
Time: abstract; "past the cutoff" and "past the deadline" are flags that turn on once, in either order
       with any other step, so every timing is in the model (it can't say how likely an order is)
Left out: frame content (the safety stage), the show clock and keepalive pacing, :on-error, status words,
          IDN's own close pair, two engines sharing one stop deadline
```

The docs test checks each backticked `laser-show.backend.streaming-engine/stop-all!` and path in it (§3).

### 7.2 The one command, and its report

```text
$ clj -M:tlc .agents/skills/verify-output-lifecycle
TLC 2.19 (tla2tools 1.7.4, sha256 936a2620…), 1 worker
OutputEngine: 38,412 states, 4.1 s                       (illustrative numbers)
  DarkBeforeClose (P1)      holds
  DarkTailOfThree (P1b)     BREAKS in 9 steps:
     1. StreamOpens          :open returns session 1
     2. LoopSeesRunning      the loop sees :running? true
     3. SendLit              send-frame! of a lit frame (stuck)
     4. StopSetsDeadline     stop-all! sets the stop deadline
     5. StopClearsRunning    stop-all! clears :running?
     6. SendReturns          the stuck send returns
     7. TailInTime           in-time?: before the cutoff, session 1 current
     8. SendDark             [] number 1
     9. PastCutoff           the cutoff passes; the tail ends; the thread ends; the join ends; :close!
  NoCallAfterClose (P2)     holds
OutputRuntime: 2,906 states, 1.2 s
  NothingRunsAfterDrain (P3) holds
Covered code changed since sync 6f7df0f4: none
exit 1
```

### 7.3 The hand-off the create skill ends with

```markdown
Verified: P1, P2, P3 (§7.1 says each in one sentence) with TLC 2.19, because the question is
which order of four threads' steps breaks a promise.
Bounds: 1 engine, 2 sessions, 1 stop, 1 drain; time abstract. Not covered: frame content, pacing,
two engines.
Found: P1b breaks: a stuck lit send that ends just before the cutoff leaves time for one [] only
(9 steps above); replayed against the real engine with the recording driver: red, the same 9 steps.
P1 holds. So G1's seeds are H1, the recorder's stand-in for "the app gave up", not the engine.
Run: clj -M:tlc .agents/skills/verify-output-lifecycle
Next: the kill latch (2.1 rank 2). Upkeep: maintain-formal-verification-skill.
```

(What it finds is not known yet: these lines show the shape only.)

### 7.4 Invariants of the runner

- The jar on disk always has the pinned sha256, or the run stops before Java starts.
- One invariant's result never hides another's: a violation reruns the rest (§4).
- A trace prints every step TLC printed, in order; a step whose action has no row in the table prints its TLA+ name and is a modelling error the report names.
- The exit code is 0 only when every invariant of every spec held.

### 7.5 Being able to fail: the scratch breaks

A hand model doesn't read `src/`: breaking the code changes nothing TLC sees. So "the check catches the break" means: an agent who follows the verify skill on the scratch change sees `stale` list the file, finds the changed step in the table, changes that action to say what the code now does, and TLC goes red. Each break is made in a scratch worktree (`../laser-idn-worktrees/formal-verification-breaks`, never committed, removed after), and every one must turn its property red; then the worktree is dropped and the check is back to its first result.

| Break (in the real code) | Model change it forces | Must break |
|---|---|---|
| B1: delete the `send-dark-tail!` call (`streaming_engine.clj:403-404`) | the loop's end goes straight to "thread ends" | P1 |
| B2: in `close!`, close the session before clearing `:session` (swap the two steps at `:525-526`) | `DriverClose` before `CloseClearsSession` | P2 (a tail `[]` after `:close!`) |
| B3: in `stop-all!`, close without the join (drop `:540-544`) | no `Join*` actions | P1 and P2 |
| B4: drop `register!`'s `closed?` check (`output_runtime.clj:106`) | `RegisterEngine` without its guard | P3 |
| B5: drop `poll-driver-status!`'s `@running?` test (`streaming_engine.clj:568`) | `StatusCall` without it | P2 (if P2 already breaks on H4, it must break in fewer steps or on a new path) |

## 8. Tests (named test vars + fixtures)

- `tlc-test/run` (**NEW**, `scripts/tlc_test.clj`, `clj -X:tlc tlc-test/run`, CI lint job): `reads-a-violation-trace` (fixture: the probe's `Tiny` output, `State 1: <Initial predicate>` … `State 4: <Inc line 5, col 8 …>`), `reads-a-pass` (`Model checking completed. No error has been found.` with the state counts), `reads-the-step-table`, `refuses-a-jar-with-the-wrong-sha`.
- `laser-show.docs-test` (existing): the three new SKILL.md files pass `instruction-paths-exist`, `instruction-aliases-are-in-deps-edn` and `prose-names-resolve`. `laser-show.comments-test` (existing): `scripts/tlc.clj`, `scripts/tlc_test.clj` clean.
- **Replays** (Phase 2, not committed): each counterexample TLC prints is run against the real engine in the order it gives, with the recording driver's hooks holding each thread where the trace says (`:block-send-ms`, `:on-open`, a frame provider that waits on a latch), from a one-shot probe or `clj -M:<platform>:test` scratch namespace outside `test/`. A step the code can't take means the model is wrong (fix the model, say what was wrong). A replay that reproduces is the finding's evidence in `as-built-p2.md`, and becomes the red-first test of the fix plan (Q6). G1's seeds (`OUTPUT_WALK_SEED=19`, `103`, `100`, `141`) are read against the model's paths.
- Timing tests, the 200-seed walk and the UI suites: not run by this plan (no product code changes); the integrator runs what `integrate` says for the diff.

## 9. Out of scope / alternatives considered

### 9.1 The tool

- **TLA+ with TLC (chosen).** The question is which order of steps breaks a promise, which is pstack's default case for a model checker. Java 25 is everywhere the repo runs, TLC is one pinned jar, and the probe ran in under a second.
- **Exhaustive enumeration over the real pure fns, or test.check.** The pure parts (`projector-status`, `stuck?`, `enqueue`, `wanted`, the recorder's `step`) are table-tested already; the races live in the impure fns' atom operations across threads, which no pure fn sees. test.check over the real threads is what the walk does, and it finds G1 without naming it.
- **A controlled scheduler over the real JVM code** (Lincheck's model-checking mode, CMU's Fray). Truest to the code, but the code under test starts its own threads and parks on `LockSupport`; whether either tool drives Clojure code like this is *unverified* and needs its own probe. Future, if a hand model drifts too often.
- **A model checker written in Clojure.** The same hand model, plus a checker of our own to trust. No gain over TLC.
- **Lean or another prover.** No property here needs every size: one engine and one stop are the unit, and a bound covers it.

### 9.2 How the port changes pstack's text

| pstack | Here |
|---|---|
| `disable-model-invocation: true` | dropped; this repo's skills carry `name` and `description` only, and the description says "Use only when the user asks…" for the create skill |
| `/create-formal-verification-skill`, `/maintain-…`, `/statechart` slash names | the skill's name in prose ("the `maintain-formal-verification-skill` skill"), as AGENTS.md § Skills names skills |
| `../statechart/SKILL.md`, "the pstack `/statechart` skill" | `clj -M:tlc <skill dir>` reads every result; statechart is named only as an optional pstack install (Q4), never by path or command |
| Mise installs TLC and Java | `scripts/tlc.clj`: the pinned jar, its sha256, the `java` of the running JVM |
| "choose the strongest target in the repo" (no pointers) | plus where to look here: the planning guide's tier-2 list, open findings in the latest `*-improvement-review/` and `*-tech-debt*` plans, a seeded walk that fails 1 in 100 |
| "ask the user only what you cannot observe" | plus AGENTS.md § Safety Stage: a model may read the safety stage; a fix or a changed limit is the owner's |
| "Do not change product code unless the user asks" | kept, plus: each finding goes to the owner as a tier-2 plan, safety findings with `Safety-reviewed` (Q6) |
| Scratch work "outside the repo" | `~/scratch/` for probes; a scratch worktree under `../laser-idn-worktrees/` for the breaks (kept out of the temp folder, AGENTS.md § Parallel Agents) |
| Fan-out (pstack's `arena` and Cursor agent types) | `reviewer` agents, as `review-plan` does; one agent alone for the model itself |
| Replay "as a test or live repro" | the recording driver and a one-shot probe; no hardware (`plans/2026-11-25-manual-checks.md` gets anything that needs a DAC) |
| "Put the verification updates in a change of their own" (maintain) | a commit of its own, on the branch, with the plan's as-built note |
| Hand-off | plus the repo's last line: branch and commit, merged and pushed, CI, plan paths |
| (absent) | The generated skill's spec files hold no comments; names come from the code; the step table is the one record (§4) |

### 9.3 Names and places

- `.agents/skills/verify-<area>/` holds the specs, since `plans/` warns on anything but Markdown (`plans_check.clj`) and the specs live as long as the skill. Not `test-resources/`: they aren't test input.
- pstack's names are kept for the two ported skills (as `deslop` kept its name), so the source stays findable; `verify-output-lifecycle` follows pstack's `verify-<area>` advice.

### 9.4 Replace or refactor

Neither: nothing existing is replaced. The model sits beside the walk, which stays the test of the real threads.

## 10. Lanes and merge order

No lanes. Phase 1 is one small branch; Phase 2 is one agent alone on the machine (the model, the replays and the breaks share one function and state shape). Merge order: p1, then p2. The integrator runs, per `integrate`: kondo on `scripts`, `clj -X:tlc tlc-test/run`, `laser-show.docs-test`, `laser-show.comments-test`, and the new skill's command; no app suite is affected, but the gate runs as the skill says for the diff.

## 11. Questions for the owner

**Q1. The first target.** Which part of the app the first model checks. Affects nothing on stage; it decides what the agents can prove first.
- ★ **A. The output lifecycle** (§2.2, P1–P3): two open races (G1, F1) and three orderings read from code; the harm is light after Stop or a thread left streaming after Quit. About 2 days for both specs and replays.
- B. The kill latch: BLACKOUT's harm is worse, but it is small, designed for this race, and has no open finding: the model would most likely confirm it. About 1 day.
- C. Both now: the latch as a third spec in Phase 3. Twice the upkeep from day one.
Blocks Phase 2.

**Q2. What "dark before close" promises** (C-13, a safety invariant: reading and modelling it only, no change to the code). Today the doc says a stop sends `[]` "up to 3 times" (`OUTPUT_DRIVERS.md:151`), and the test's check wants the last 3 sends all dark (`recording_driver.clj:79-85`). The model needs one sentence to check.
- ★ **A. At least one `[]` last, before the close, whenever the app didn't give up waiting; and report "all 3" as a second rule.** It is what keeps a DAC dark if the close is lost; the second rule shows how often fewer than 3 go. Costs nothing extra.
- B. All 3, always: matches the test, and makes a short stop (H2) a failure of the code.
- C. Only what the test checks today, including its "sender thread alive" stand-in. Would hide H1 instead of naming it.
Blocks P1's wording in Phase 2.

**Q3. What CI runs.** A model's result depends only on its spec, not on `src/`, so a CI run of TLC proves the spec still parses; drift shows up as covered code changing.
- ★ **A. CI runs only the runner's own test (`tlc-test/run`, offline, seconds) and the docs test it already runs**, which goes red when a covered fn is renamed or moved; the verify skill runs where it matters, when an agent or the integrator changes covered code (the `integrate` line in §4).
- B. A also runs TLC on both specs in the lint job: +2.2 MB download (cached), +about 10 s, catches a spec that no longer parses.
- C. B, and CI fails when covered files changed since the sync commit: every engine change must touch the skill. Strict, and noisy.
Blocks Phase 1's CI step.

**Q4. statechart** (pstack's chart and plain-words report over TLC; TypeScript, Node 22.18+ or 23.6+, 30-odd files, half of them for Lean proofs).
- ★ **A. Later, by name only:** the runner prints each counterexample as numbered steps in the code's words; the skills say that if pstack's statechart is installed (Claude Code: the pstack plugin), it can draw the chart, with `TLA2TOOLS` from `clj -M:tlc --jar`. It ran here (Node 26) that way.
- B. Vendor it now into `.agents/skills/statechart/`, pinned to a pstack commit: charts for the owner from day one; a TypeScript tree no repo check covers.
- C. Never.
Blocks the wording of both skills.

**Q5. The maintain skill.**
- ★ **A. Port it now, in Phase 1:** text only, and the engine changes often (50 commits to these two files since 2026-11-24), so the first drift is near.
- B. Later, when the first drift comes.
Blocks Phase 1's file list.

**Q6. What happens to a bug the model finds** (H3: a lit frame to a closed DAC; H5: a projector streaming after Quit).
- ★ **A. The plan reports it, with its replay against the real engine, and each becomes a tier-2 plan of its own** (its own contract and the 200-seed walk); a fix to the dark tail asks you first, as G1 says.
- B. Fix it in a Phase 3 of this plan: faster, but mixes a tool with lifecycle changes.
Blocks nothing before Phase 2's report.

Reply all ★, or name the ids you'd change.
