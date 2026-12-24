# Tech-debt audit 2026-12-04: overview

**Status:** In progress: 04 P1–2, 09 P1–2, 11 P1–2 and 12 P3 built, 13 done and deleted; 01–03, 05–08, 10 and the rest of 04, 09, 11, 12 open   **Last verified against:** 5ad5a88d (the status table's built rows); `e842569c` (the rest of the table); `70b87435` (everything else)
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-03-improvement-review/`. § 3 names the review items each plan builds.

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `.clj-kondo/` or `.github/`.

**Deleted once finished (2026-12-24):** `01-theme-tokens.md`, `brief-status.md`, `brief-wave.md`, `review-wave-events.md`, `review-wave-quality.md`, `review-wave-tests.md`, `status-a.md`, `status-b.md`, `status-c.md`, `status-d.md`, `status-e.md`, `status-f.md`, `status-g.md`. Read one with `git show 3feab830:plans/2026-12-04-tech-debt/<file>`.

## Status at `e842569c` (2026-12-09)

Seven read-only reviewers checked every phase against `origin/master` `e842569c`, 1,039 commits after these plans were written (brief: `brief-status.md`; reports: `status-a.md`…`status-g.md`, each with current file:lines and the edits a refresh would make). No plan here was built as a plan. Consolidation waves 1–3, repo-deslop, the comment strip and performance-recording built parts of them without updating them. **Every plan's citations have drifted:** refresh a plan from its status report before you build it.

| Plan | Verdict | Done by other work | Left | Next | Report |
|---|---|---|---|---|---|
| 01 theme tokens | partly | 298 → 208 literals (views 177 → 87); canvas colours cached (`fbe17893`), so P6 is mostly done and P5's safety half is done, under other names; P7 status dot (`7a2579a3`) | P1 (gate gaps, reload order, timeline and canvas literals), P2, P3, P4, P8; all 121 CSS-module literals | refresh § 7, then P1 | a |
| 02 pure handlers | partly | Save State Debug is an effect (`92ce773f`); the dead `user.home` branches are gone | P1–P6 open; P4 grew (+13 `timeline/` sites); P7a is unblocked, P7b still waits on cdj-follow-gaps G1 | answers 02.1–02.5, then P1 | b |
| 03 input mapper | partly | P3 mostly done (consolidation D1: `510af989`, `f1d272be`, `38318c48`); decision 03.2 built | P1 (pure `map-input`, the move, one dispatch), P2, three P3 leftovers | P1's pin | c |
| 04 effects namespaces | partly | phases 1–2 built (2026-12-12, `bbd0f7a1`, `508b162f`): one timer scheduler, one async helper, `future` banned in events; the stuck scan and the unlogged recent read are fixed | phases 3–6: the effects move out of `events/core.clj` (1,110 lines) | phase 3 | d |
| 05 pure dirs, runtime | **open** | `modulation_diagnostics` deleted; events.handlers ban in pure dirs (`a39b50d3`) | ticks, routing-debug, gate; the gate now finds 17 sites, not 11 (six new) | phase 1 (ticks), pins first | e |
| 06 streaming loop | **open** | P3's `create-engines` deletion (`11d68932`); review item 1.3 landed first (sanitize now takes 2 args) | P0–P3; 06.2's wording is stale | answers 06.1–06.4, then P0 (no behaviour change) | f |
| 07 IDN Hello | partly | most of P1 (`92b9d8a0`, `5ba062b0`, `fec237b8`, `af812cbd`, `2cde1f6f`, `6ebb83ce`); 07.3 and 07.4 answered | the rest of P1 (byte golden, `stream-log-counter`, three dead arities), P2, P3 (the scan still ignores `timeout-ms`) | answers 07.1 and 07.2, then finish P1 | f |
| 08 device sessions | partly | phase A's shape done differently by `common/worker.clj` (`fe22cae7`), so NEW `input.owner` is moot; § 1.5 deletions; 7 of 8 `link_test` sleeps | A's leftovers (consolidation 04 #17's wrappers, logs), B's rest, C (gamepad sleeps), D (blocked on G1) | rewrite A, then phase C | c |
| 09 test suite | partly | `test-support.wait` (`517d4ba1`); P1 built (2026-12-12): `test-support.pipeline`, `ui/holds-for!`, `tooltip-text`, `start-test-drag!`, a waiting `assert-no-node!`; P2 built (`52bd02ea`, `a42821f7`): tags, controls and macOS `:flaky-mac` report; the replay test on one clock | P3 (UI sleeps), P4's rest, P5 (adopt the helpers), P6, P7 | P5 or P3 | g |
| 10 event contracts | partly | P0 done (12 types; `d9bea624` answers 10.6) | P1 pin, P2–P4; 104 blocked types now, 31 labels to write | P1 (tests only) | b |
| 11 subs | partly | P2 done (all 23 dead subs, `3c52f52c`…); 11.4 done; P1 chrome pins and P2's `rig/output-key` pin built (2026-12-12, `0f34d462`, `73a7b632`) | P3 library reads (refresh first: two of its subs are gone and the cache changed); split still Future | P3 | e |
| 12 view components | partly | P7's reflection hints; P5's keyframe half is obsolete (`4f228f76`); P3 built by show-recovery Q3 (`7ec6bd0f`, `01cdd279`) | P1, P2, P4–P7; T2 added three more toggles with the two-press bug (`header.clj:231`, `:300`, `:62`) | P2 (the toggles) with P1's kondo half | a |
| 13 lint gates | **done, deleted** (2026-12-12; read it at `5dc9e198`) | everything: kondo's nine info linters at warning, `dev/` linted in its own run, the small fixes | – | – | d |

**Decisions: all answered (the owner, 2026-12-12: "all ★").** Every ★ in § 5 and in each plan's Decisions section is the answer, including the visible changes 01.1–01.3 and the safety-stage yeses 05.5 and 06.2 (each commit that moves those calls carries `Safety-reviewed: owner 05.5 ★` or `06.2 ★`). The four tier-2 questions 06.1, 07.1, 08.1 and 10.1 were answered **No** on 2026-12-09 (AGENTS.md § No Users Yet): a plan's golden pins the behaviour it keeps, not compatibility. 10.7 had no ★: it stays open until 10 P2's pin, as § 5 suggests.

**Wave of 2026-12-12** (lanes in `brief-wave.md`): 04 phases 1–2, 13 phases 2+4+5, 09 P1, 11 P1. **Smallest next steps, as of 2026-12-09:** 13 phases 2+5 plus phase 4's leftovers (then delete 13); 09 P1 (tier 0, unblocks four plans); 11 P1; 10 P1 once 10.1 is answered; 04 phases 1–2, which fix two live bugs, once 04.1 and 04.3 are answered.

## Start here

- **How the audit ran.** On 2026-12-04, seven read-only audits ran in parallel, one per area (§ 1). They worked at grep level, so what they reported are **leads**.
- **How the plans were written.** Thirteen agents then wrote one plan each. Each agent:
  - checked its leads against the code at `70b87435`. Of the audit's 74 leads, 37 were confirmed, 12 changed and 11 false. The other 14 are left to other work, or need nothing (§ 2);
  - reconciled them with the 2026-12-03 improvement review and with the work in flight;
  - followed `.agents/rules/planning-guide.md`.

  The integrator then removed the overlaps between plans (§ 4.3), so each item has exactly one home.
- **Each plan stands alone.** It owns its files (§ 4.1), names its phases and branches (`tech-debt/<NN>-<phase>`), and names the tests that pin each phase. Where two plans share a file, § 4.2 gives the seam and the order.
- **Bugs the plans found.** Besides tidying, the plans turned up real bugs, and each one's fix is in a plan (§ 2.8). For example:
  - an `Error` in the device scan leaves Scan stuck;
  - three toggles work out their new value from the last render, so two quick presses send the same value twice;
  - a typed name is lost when its field loses focus;
  - a timer outlives its table;
  - Reload styles misses theme edits.
- **Next is** the owner's answers in § 5.
  - Four tier-2 questions, three safety-stage yeses, and three visible colour changes need a real answer.
  - "All ★" answers the rest.
  - Then wave 1 (§ 4.4).
- **Read first:** § 3, then § 4.4. Read a plan's own Start here before working on it.

## 1. The audit

| Area | Scope | Leads |
|---|---|---|
| E · events | `events/`: core, handlers, safety guard, show lock | E1–E14 |
| V · views | `views/`, `css/`, `subs.clj` | V1–V14 |
| B · output | `backend/`, `output/`, `idn/`, `services/` | B1–B12 |
| A · pure dirs | `animation/`, `routing/`, `timeline/`, `vibes/`, `triggers/`, `djlink/` | A1–A10 |
| I · input and state | `input/`, `state/`, `rekordbox/`, `common/`, `profiling/`, `dev/`, `app.clj` | I1–I9 |
| T · tests | `test/`, `test-resources/` | T1–T8 |
| G · guidelines | `AGENTS.md`'s rules across the repo, kondo, the largest files, plans | G1–G7 |

**Clean on 2026-12-04:**
- kondo on `src test`: 0 errors, 0 warnings, 9 infos (G6).
- No TODO, FIXME, HACK, "workaround" or "for now" comment in `src/`.
- No `fx/on-fx-thread` call.
- `Platform/runLater` appears only where `AGENTS.md` allows it.
- No direct state writer outside `state/core.clj`.
- Every directory in `AGENTS.md`'s table exists.
- No stale closure in the `:on-*` props (V8, checked by plan 12).

## 2. Leads, checked

**Confirmed** means the lead held, sometimes with its numbers corrected. **Changed** means part of it held. **False** means it didn't hold. Each plan's § 1 has the evidence, *Read* or *Ran*.

### 2.1 Events

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| E1 | `input_mapper.clj` holds a second dispatch atom, dispatches and writes the store directly | Confirmed. It runs on the input's own thread (MIDI, OSC, gamepad poll or FX), not a router thread. With no dispatch set, All Notes Off's two events are dropped without a word | 03 |
| E2 | `events/core.clj` does five jobs; its effects map is 123 lines | Confirmed: 37 effect keys and 31 fns | 04 |
| E3 | future, try, catch, log, dispatch repeated about 17 times | Changed: seven bare futures; Save and Open have none. Of the catches, 15 are in effects and 2 in the pipeline | 04 |
| E4 | `h/current-time-ms` falls back to the wall clock | Confirmed: 14 callers. `core.clj:134` is the co-effect itself | 02 |
| E5 | `user.home` read in handlers; chooser maps duplicated | Confirmed. Two of the reads are dead `or` branches, and the maps share too little to need a builder | 02 |
| E6 | big `case` dispatchers should be tables | False. `case` is right, and the routing contract test reads `case` forms | 10 (§ 1) |
| E7 | `event-descriptions` kept by hand | Confirmed: 116 lines, 111 labels, four label sources | 10 |
| E8 | `blocked-events` kept by hand | Confirmed: 109 types | 10 |
| E9 | handler namespaces over 700 lines | Not planned (§ 6) | – |
| E10 | `random-uuid` in handlers | Confirmed: 23 handler sites, 3 in helpers, 1 in core, and 10 in pure code | 02 |
| E11 | defensive `(or % {})` history defaults | False. The initial state has `:history`; the defaults serve bare test states | 10 (§ 1) |
| E12 | section headers and narration in `events/` | Confirmed. The gate counts them, and they go as files are touched | 13 |
| E13 | about 77 `log/` calls in handlers | Confirmed: 35 deleted, 3 moved into effects, 3 lowered to DEBUG | 02 |
| E14 | module atoms in core and the mapper | Confirmed: 9 `defonce`s. Each stays with its owner; the mapper's goes | 04, 03 |

### 2.2 Views, CSS, subscriptions

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| V1 | hex literals in the CSS modules | Confirmed, with counts corrected (timeline 34, shows 13, visual editors 17) | 01 |
| V2 | the safety editor's canvas colours | Confirmed. The file is a view, not on the safety list; each colour keeps its meaning | 01 (P5) |
| V3 | hex literals in views; duplicated status palettes | Confirmed, and wider: `osc_settings` repeats the palette, and the `#808080` fallback is in 11 places | 01 |
| V4 | literals in the visual editors | Confirmed | 01 (P6) |
| V5 | views read `get-raw-state` | Confirmed and justified: both read at input time. A gate stops a third | 12 (P1) |
| V6 | atoms in views | False. Each is a per-node or gesture store, a JavaFX format cache or a test counter | 12 (§ 1) |
| V7 | `swap-state` props can go stale | False. `ext-state` makes it once per instance | 12 (§ 1) |
| V8 | `(fn [on?] …)` closures in `:on-*` | False at all 14 sites. Review 01 #8's bug is real elsewhere (§ 2.8) | 12 |
| V9 | `subs.clj` is 3,245 lines, unaudited | Changed. The size holds, but the reactivity plans had already audited the subs. Splitting the file is **Future** (decision 11.1) | 11 |
| V10 | long components | Changed. Only two parents read state for a child; `grid-cell` needs no split | 12 (P5) |
| V11 | large view files | Not planned (decision 12.4) | – |
| V12 | comments that only restate the code, like `;; Green` | Confirmed | 01 |
| V13 | section headers in views, CSS and subs | Confirmed. The gate counts them | 13 |
| V14 | timers in views | Confirmed for one: the Shows table's slow-click timer outlives its table | 12 (P4) |

### 2.3 Output

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| B1 | `streaming-loop` is about 134 lines with nested catches | Confirmed. It is 129 lines, with three nested catches and no backoff, only a constant 1 s retry | 06 |
| B2 | `create-engine` duplicates setup; `update-stats` is impure | False. `create-engine` delegates, and `update-stats` is pure and tested | 06 (§ 1) |
| B3 | two empty `catch Throwable` blocks | Changed: one is empty (`:330`); the other falls back to the driver id | 06 (P3) |
| B4 | long fns in `frame_service.clj` | Not planned: that file is in flight (§ 6) | – |
| B5 | `idn/hello.clj` mixes codec, registry, discovery and `-main` | Confirmed, with sizes corrected | 07 |
| B6 | two sequence counters | Confirmed. The session counter stays, and its 16-bit wrap gets its first test | 07 |
| B7 | throttled-log atoms bumped every frame | Confirmed. The `multi_engine` one is 06's, `idn/driver` is 07's, and `idn/stream.clj:331` waits for frame-copying p4 | 06, 07 |
| B8 | commented-out debug code; section headers | Changed. `frame_service.clj:103-105` goes to review item 1.5; the headers are counted by the gate | 13 |
| B9 | `catch Throwable` everywhere | Changed. `output_runtime`'s four must keep catching Errors: one uncaught Error stops the status thread for the session. A pin goes in | 06 (P3) |
| B10 | `output/addons.clj` mixes validation and class loading | Not planned (§ 6) | – |
| B11 | `output_runtime.clj`'s atoms and lock | Confirmed. Future (decision 06.4) | 06 |
| B12 | `output_errors`' one atom | Fine as it is | – |

### 2.4 Pure directories

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| A1 | `animation/show_time.clj` requires `backend.output-errors` and `state.extractors` | Confirmed, with two more uses the audit missed. `state.extractors` is allowed (decision 05.1) | 05 |
| A2 | show time holds the clock runtime and its monitor | Confirmed, at `:594-715`, with `!runtime` at `:75-86` | 05 |
| A3 | routing debug atoms in `routing/zone_effects.clj` | Confirmed. A dev reload also resets them | 05 |
| A4 | hand-rolled caches, one of them an LRU | Changed. The targets cache evicts first in, first out, and all three are keyed by identity and safe under races | 05 |
| A5 | large files in the pure dirs | Not planned (§ 6) | – |
| A6 | four registry atoms | Not planned until after frame-copying/2 | 05 (§ 9) |
| A7 | point accumulation copied in two effects | Goes to frame-copying phase 2, which rewrites every effect's point loop | – |
| A8 | `timeline/layout.clj`'s flatten is quadratic | False: it is O(n) | 13 (§ 1) |
| A9 | the vibe cell lookups are duplicated | Changed. It holds for `faders.clj` only: `reactions.clj` can't reuse the helper, and `rig.clj:531`'s nested `get` is the cheap form on a hot path | 13 (P4) |
| A10 | a comment names `input.midi` | Nothing to do | – |

### 2.5 Input and state

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| I1 | `Thread/sleep` in gamepad and djlink loops | Confirmed, kondo *Ran*: `gamepad.clj:143`, `:151`, `djlink.clj:461` | 08 |
| I2 | lock, generation and runtime written three times; `!router-state` is public | Confirmed. Also, the CDJ copy lacks Link's shutdown guard (§ 2.8). The router half is 03's | 08, 03 |
| I3 | large files (`state/history.clj`, `domains.clj`, `app.clj` and others) | Not planned (§ 6) | – |
| I4 | narration in `state/domains.clj`'s docstrings | False: those are field docs | 13 (§ 1) |
| I5 | the direct writers' kondo exemptions | Not planned: kondo holds the ban | – |
| I6 | the gamepad loop isn't testable | Confirmed | 08 (C) |
| I7 | catches log only `.getMessage` | Changed. 13 catches really drop the throwable, and `app.clj`'s five go to 13 | 08, 13 |
| I8 | MIDI, OSC and gamepad repeat one lifecycle | False. MIDI and OSC already share `input.devices` | 08 (§ 1) |
| I9 | persistence robustness | Review item 1.12 (02 M1, decision 12) | – |

### 2.6 Tests

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| T1 | fixed sleeps in UI tests | Confirmed, and wider: 40, not 17. 7 are deleted, 7 replaced by a signal, 18 become "nothing happens for N ms" checks and 8 stay | 09 (P3) |
| T2 | tests missing `^:os-specific` | Mostly false. Only `setup_dialogs_test:231` needs the tag | 09 (P2) |
| T3 | sleeps in non-UI tests | Confirmed. The engine and device files are 06's and 08's | 09, 06, 08 |
| T4 | deftests over 60 lines | Confirmed. Eight are split, and the two safety ones stay (decision 09.3) | 09 (P6) |
| T5 | same-named private helpers | Confirmed. Shared helpers go in `test-support` | 09 (P1, P5) |
| T6 | huge test files | Changed. `show_time_test` splits with plan 05; `subs_test` is Future with 11; `projector_handlers_test` stays (decision 09.4) | 09 |
| T7 | tests pinning internals | Confirmed. The real risk is two tests that can pass vacuously | 09 (P2) |
| T8 | dead tests | Mostly false: there is one commented-out assertion, which would pass (*Ran*) | 09 (P4) |

### 2.7 Guidelines

| Lead | The audit said | Verdict | Plan |
|---|---|---|---|
| G1 | 162 hex literals in views | Count wrong: the gate counts 177 in views and 298 in all | 01 |
| G2 | 58 section-header lines | Changed. By the gate's rule there are 1,466 header lines, and the audit missed `model.clj`'s 12 | 13 |
| G3 | the largest files | See 04, 07, 11 and § 6 | – |
| G4 | `Platform/runLater` | Clean | – |
| G5 | `Thread/sleep` exemptions | Confirmed. Plan 08 removes the gamepad and djlink ones, 04 `events.core`'s, and 13 `common.timing`'s | 08, 04, 13 |
| G6 | 9 kondo infos | Confirmed. Three need a `^long` hint on `fit-guard/budget` first, or dropping the coercion boxes the maths | 13 |
| G7 | plan hygiene | § 7 | – |

### 2.8 Bugs and surprises the plans found

| Found | Where | Fixed by |
|---|---|---|
| An `Error` in the device scan leaves `[:projector-ui :scanning?]` true, because the scan catches only `Exception` (`events/core.clj:557-559`) | Scan stays stuck | 04 P2, with a failing test first |
| AUTO, Uniform Scale and Clamp-after work out their new value from the last render, `(not rendered)`, so two quick presses send the same value twice (review 01 #8; Clamp-after is new). Example: `vibe_rotation.clj:69` | Vibes, editors | 12 P2. SHOW LOCK stays as it is (decision 12.1); the timeline toggles go in 12 P7 |
| A name typed in a dialog header or list row is lost when its field loses focus (review 01 #7) | Editors, lists | 12 P3 |
| The Shows table's 500 ms slow-click timer outlives its table | Shows | 12 P4 |
| Reload styles rebuilds ten CSS modules before `theme`, so they keep old colours until a second reload | Dev | 01 P1 |
| The CDJ coalescer is scheduled without Link's shutdown guard, so a stop during a start logs a spurious ERROR | CDJ follow | 08 D |
| `reviewed-edits` in the show lock can drift from the safety guard's `zone-edit-proposal` | Show lock | 10 P2 (a test only) |
| Under SHOW LOCK, `:keyframe/select`, `:chain/set-ui-mode` and `:modulator/retrigger` on a zone pattern are refused as edits | Show lock | Your question 10.7 |
| `fragment-count` says 256 where the split makes 273 fragments (3,000 points at a 100-octet MTU). The cap applies only to a test-only fn | IDN | 07 P1 deletes the cap (decision 07.4) |
| `vibes/library` loads `state.core` through `state.domains`; `vibes/engine.clj:526` reads the wall clock; five pure-dir requires reach `events.*` | Pure dirs | 05's gate, and 02 P1 for the clock |
| Perform's subscription cache holds 5 entries per library show, so the 4,096-entry cache fills at about 760 shows (worked out from plan 36's numbers, not measured). There are also 23 dead subs | Perform | 11 P3, P2 |
| `reproduction_test.clj:92`'s commented-out assertion would pass (*Ran*), and two tests can pass vacuously | Tests | 09 P4, P2 |
| `create-engines` has no caller; `streaming_engine_test.clj:220` redefines `streaming-loop` with the wrong arity | Output | 06 P3; 09 P4 |
| Review 05 QW4's "forward only releases with an activation" would leave a cue bound to an OSC tap lit for good | Input | 03 P2 queues every release |
| kondo gives `user` the config of whichever file it reads first, and a per-namespace `:info` doesn't override a global `:warning` | Lint | 13 P2 lints `dev/` in its own run |

## 3. The plans

| # | Plan | Tier (why) | Size | Phases, in order | Builds review items | Depends on |
|---|---|---|---|---|---|---|
| 01 | Colours through the theme (`plans/2026-12-04-tech-debt/01-theme-tokens.md@3feab830`) | 1 (new gate rules, and visible moves for you to pick) | L, 8 small branches | P1 tour, gate gaps, timeline and canvas tokens, reload order · P2 dead classes · P3 CSS modules · P4 views · P5 safety editor, preview, step grid · P6 visual editors · P7 status accessor (visible) · P8 greys and fallbacks (visible), baseline deleted | 3.8 (01 MR1 steps 2–3) | none |
| 02 | [Pure handlers](02-pure-handlers.md) | 1 (no saved format changes) | M, 7 branches | P1 time · P2 ids · P3 the machine (chooser, debug effects) · P4 the pure code's ids · P5 logs · P6 the ban · P7a–c files others are changing | 02 Q7; 06 Q6 step 1 | P7 only: performance-recording Q1, T1, Q2; cdj-follow-gaps G1; tech-debt/10 |
| 03 | [The input mapper leaves the handlers](03-input-mapper.md) | 1 | M | P1 pin, pure `map-input`, `input.mapper`, one dispatch · P2 unbound inputs cost nothing · P3 router tidy | 3.1 (05 QW4); 05 QW6 steps 1–3, 6 | none |
| 04 | [Effects out of `events/core.clj`](04-effects-namespaces.md) | 1 | M, 6 branches | 1 one scheduler · 2 one async helper · 3 desktop effects · 4 file effects · 5 runtime effects · 6 follow-ups run last | 2.7 (02 M7, M2) | none |
| 05 | [Pure dirs hold no runtime](05-pure-dirs-runtime.md) | 1 (still runs the 200-seed walk) | M + S + S | ticks: the runtime to NEW `services/ticks.clj` · routing-debug: to `dev-config` · gate: kondo keeps runtime out of pure dirs | part of 3.10 (03 QW8) | none |
| 06 | [The streaming loop as pure decisions](06-streaming-loop.md) | **2** (rule 4: engine lifecycle) | L | P0 pins: `:clock`, a 14-scenario golden, 3 walk faults · P1 the step and the shells · P2 one run at a time (04 #9) · P3 leftovers · P4 Future | 04 QW4 steps 1–2; 04 QW5's backend part | none |
| 07 | [IDN Hello](07-idn-hello.md) | **2** (rule 2: IDN wire format) | S, S, S–M | P1 dead code out, after the golden · P2 `idn.udp`, `idn.discovery` · P3 one scan, every network, inside its deadline | 2.2 (04 MR4); 04 QW5's IDN part; 06 Q7's Hello part | none |
| 08 | [Device sessions](08-device-sessions.md) | 1; **2** for phase D (rules 2–3: Pro DJ Link, beat-link) | M | A one worker helper, with MIDI and OSC · B Link · C gamepad · D CDJ network, after its golden | 05 QW6 steps 3–5 | cdj-follow-gaps/G1 (D only) |
| 09 | [The test suite](09-test-suite.md) | 1 (P7); the rest tier 0 | M | P1 shared helpers · P2 `ci-macos-timing`'s four commits, tags · P3 UI sleeps · P4 non-UI sleeps, leftovers, the ratchet · P5 adopt the helpers · P6 split long tests · P7 `visible?` | 06 #17; 06 Q4 steps 1–3 | frame-copying/2, /4; tech-debt/02 (one P4 step each) |
| 10 | [Every event classified](10-event-contracts.md) | **2** (rule 5: the show lock) | S–M | P0 dead handlers (handed over) · P1 pin · P2 classes · P3 labels (02 Q4) · P4 one table | 02 Q4; extends 0.3 | improvement-review/0.3 (built) |
| 11 | [Subscriptions that read too much](11-subs-by-domain.md) | 1 | S × 3 | P1 chrome pins · P2 23 dead subs · P3 library reads. The file split is Future | part of 3.10 | none |
| 12 | [Views that follow cljfx](12-view-components.md) | 1 (decision 12.1 keeps it out of rule 5) | S–M, 7 S phases | P1 gates · P2 toggles · P3 kept names · P4 timer, hints, dead code · P5 parents stop reading for children · P6 untested controls · P7 timeline, after T2 | 01 QW5, MR4 | performance-recording/T2 (P7 only) |
| 13 | Lint and comment gates (done; `git show 5dc9e198:plans/2026-12-04-tech-debt/13-lint-gates.md`) | 1 | S × 5 | 1 header gate · 2 kondo infos, `dev/` linted · 3 dead `common/` helpers · 4 small fixes · 5 last infos (blocked) | 3.9 (06 Q6 step 2); 02 Q6's `common/` part | phase 5 only: frame-copying/2; performance-recording Q1, T1 |

Every plan has its decisions, its pins and its named tests, and ends in an empty As built.

## 4. Ownership, seams and order

### 4.1 Who owns what

| Plan | Owns |
|---|---|
| 01 | Colour literals in `css/*.clj` and `views/**`; new tokens in `css/theme.clj`; `css/reload.clj`'s order; `test-resources/colour-literal-baseline.edn` |
| 02 | `events/helpers.clj`; the clock, id, environment, log and debug sites in `events/handlers/*.clj`; the co-effects in `events/core.clj`; NEW `common/ids.clj`; the `handlers` group in `.clj-kondo/config.edn` |
| 03 | `events/handlers/input_mapper.clj`, which moves to NEW `input/mapper.clj`; `input/router.clj`, `input/store.clj`, `input/events.clj`; the mapper's lines in `app.clj` (`:255-261`, `:287`, `:377`) |
| 04 | Everything else in `events/core.clj`; NEW `events/effects/*`; `app.clj`'s `events/set-dispatch-fn!` lines (`:258`, `:392`, `:453`) |
| 05 | The runtime half of `animation/show_time.clj`, which moves to NEW `services/ticks.clj`; `routing/zone_effects.clj` (deleted); the routing caches; `animation/modulation_diagnostics.clj` (deleted); the `pure-code` group in `.clj-kondo/config.edn` |
| 06 | `backend/streaming_engine.clj` (the sanitize call only by decision 06.2); NEW `backend/engine_step.clj`; `backend/multi_engine.clj` outside `guard-safety`, `projector-frame` and `engine-inputs`; `backend/output_runtime.clj`; the output walk and the engine test files |
| 07 | `idn/hello.clj`, NEW `idn/udp.clj` and `idn/discovery.clj`, `idn/driver.clj`, `idn/fragmentation.clj`, `test/integration/` (deleted) |
| 08 | `input/link.clj`, `input/djlink.clj`, `input/devices.clj`, `input/gamepad.clj`, `input/midi.clj`, `input/osc.clj`; NEW `input/owner.clj`; their tests |
| 09 | Test hygiene across `test/**`; `test/laser_show/test_support/`; `test/laser_show/ui_test/testfx.clj`; NEW `test-resources/test-sleep-baseline.edn` |
| 10 | `events/show_lock.clj`; `event-descriptions` and the middleware in `events/handlers/history.clj`; `events/handlers.clj`; the event contract tests; `test/laser_show/events/show_lock_test.clj` |
| 11 | `subs.clj` (dead subs and the library reads) and its tests |
| 12 | The views' component structure and view-held state (not colour literals); NEW id baseline |
| 13 | NEW header gate and its baseline; kondo's info levels and `dev/` linting; `common/util.clj` and `common/timing.clj`'s dead vars; the small fixes in files no other plan owns |

### 4.2 Files two plans share

The second plan to land rebases. Each plan's § 10 has its own side of the seam.

| File | Plans | How they meet |
|---|---|---|
| `.clj-kondo/config.edn` | 02, 03, 04, 05, 07, 08, 12, 13 | Separate entries: the handlers ban (02), dropping the mapper exclusion (03 or 02, whichever lands second), the `future` ban (04), the pure-code gate (05), the views gate (12), the sleep exemptions (04, 08, 13), the info levels (13) |
| `app.clj` | 03, 04, 13 | 03 owns the mapper lines, 04 the dispatch lines. 13 fixes the five message-only logs after both |
| `events/core.clj` | 02, 04 | 02 owns the co-effects and the bare-event `:time`; 04 owns the rest |
| `events/handlers/history.clj` | 02, 10 | 02: the clock sites `:114`, `:489`. 10: descriptions and middleware |
| `events/handlers/*.clj` | 02, 10, 13 | 02's sites, 10 P0's dead `case` branches, and 13's narration lines are different hunks |
| `backend/multi_engine.clj` | 05, 06 | 05 moves three show-time calls, including `:278`. 06 removes per-frame waste. **05's ticks land first** |
| `common/util.clj`, `common/timing.clj` | 05, 13, 06, 08 | 05 adds `error-message`, and 13 deletes 30 dead vars. `park-until`, `next-deadline`, `fps->interval-nanos`, `nanotime` and `max-park-nanos` stay, because 06 and 08 use them |
| `test-resources/reflection-baseline.edn` | 04, 08, 12 | Each lowers its own file's entry in the commit that hints it |
| Gate baselines | 01 (colours), 09 (sleeps), 12 (ids), 13 (headers) | A plan that removes a counted thing lowers that file's entry in the same commit. The gate prints the entries to change |
| `AGENTS.md` | 04, 07, 12, 13 | 04 phase 5 (effects); 07 P1 (the integration suite); 13 phase 3 (the `Thread/sleep` clause); 12 P1's gate in the dependency-direction line, at the integrator's call |
| `.github/workflows/build-and-test.yml` | 07, 09, 13 | 07 deletes the integration step, 09 adds a non-gating macOS step, 13 adds `dev/` linting |
| `state/domains.clj` | 03, performance-recording | 03 P3's dead keys land after `performance-recording/q2` |
| Many test files | All | Different hunks. 09 P1's helpers land first, so new tests use them |

### 4.3 Overlaps the integrator removed

Each of these had two homes, or none, across the drafts. Each now has one.

- **`show_lock_test.clj:445`:** 09 wanted 10 to split it, and 10, which owns it, keeps it whole. Decision 09.3 now reads "neither is split".
- **`sleep-comparison-test`:** 09 P4 and 13 phase 3 both deleted it. It now goes with 13, which deletes the helpers it times.
- **Items handed over without a taker** now sit in the "Handed over by sibling plans" section of the plan that takes them:
  - 01 takes `css/forms.clj`'s headers and narration, from 13.
  - 06 takes its test files' sleeps, from 09, and the red `^:timing` lifecycle tests, from review § 10.
  - 08 takes `link_test.clj`'s sleeps, from 09.
  - 09 takes the wrong-arity redef, from 06.
  - 10 takes the 11 dead handlers (review 02 #16), from 13.
  - 12 takes `list.clj`'s headers, from 13.
  - 13 takes `app.clj`'s logs, from 08, and `handle-list-event`'s docstring, from 10.
- **Picked up already:**
  - 02 took the keyframe trace line, from 10.
  - 11 took the dead `link-connected?` sub, from 08.
  - 01 took `preview.clj:433`, from 12.
  - `grid_cell.clj:123` goes to the proposed audition plan's P1.
- **Renamed ids:** plan 11's subscription rows were B1–B10, which clashed with the leads, so they are now W1–W10.

### 4.4 Order: three waves

`AGENTS.md` § Parallel Agents applies:
- Each plan is a lane.
- One owner merges the lanes and runs the full suites once on the merged tree.
- `^:timing` tests, 200-seed walks and performance numbers wait until no lane is running.

**Wave 1.** Pins, gates, and the phases that must beat in-flight work. They start once their own decisions are answered.

| Phase | Why now |
|---|---|
| 09 P1, the shared test helpers | 02, 03, 04, 06, 07, 08 and 10 write their new tests with them |
| 13 phases 1–2, the header gate, kondo infos and `dev/` lint | They stop new debt while the rest lands |
| 05 `05-ticks` | It must land before performance-recording R1 branches, and before 06. It is the widest rename (about 36 files), so it goes first among the code phases |
| 01 P1 | Before performance-recording T2, so T2's take-lane colours land as tokens |
| 12 P1–P2 | The gates, and the toggle bug |
| 04 phases 1–2 | The scheduler, and the async helper with the scan fix |
| 03 P1, 11 P1–P2 | Small, and in files nothing else touches now |
| The pins of the tier-2 plans | 06 P0, 07 P1's golden and 10 P0–P1, once § 5's tier-2 answers are in |

**Wave 2.** The bulk.
- 02 P1–P6. It goes after 09 P1, and after 05 `05-routing-debug`, so P3's debug effect calls `dev-config` and not `ze/*`.
- 04 phases 3–6:
  - phase 4 before review item 1.12 and honest-status P2, which edit Save and Open;
  - phase 6 before performance-recording R1.
- 06 P1–P3, after 05's ticks. P1 lands before review item 1.3, which edits the sanitize call's site.
- 07 P2–P3; 08 A–C; 10 P2–P3; 03 P2, then P3 after `performance-recording/q2`; 01 P2–P7; 05 routing-debug and gate; 09 P2–P7; 11 P3; 12 P3–P6; 13 phases 3–4.

**Wave 3.** Waiting on other plans.

| Phase | Waits for |
|---|---|
| 01 P8 | `performance-recording/q2` and `/build` |
| 02 P7a–c | performance-recording Q1, T1, Q2; cdj-follow-gaps G1; tech-debt/10 |
| 08 D | cdj-follow-gaps G1 |
| 10 P4 | 10 P2 and P3, with your yes on its diff |
| 12 P7 | performance-recording T2 |
| 13 phase 5 | frame-copying/2; performance-recording Q1, T1 |
| **Future:** 11's file split, and 06 P4 (`output_runtime`'s atoms) | Their own revisit points |

**Run alone** (one agent on the machine, `AGENTS.md`), each before its plan merges:
- the 200-seed output walk, for 05's ticks and 06 P0–P2;
- 09 P3–P4's three-times-green runs;
- 09 P7's counting run of `visible?`;
- the timing checks in 06 and 08.

## 5. Decisions for the owner

"All ★" is a complete answer for the rows marked ★ only. Four kinds of row need a real answer.

**Tier-2 questions** ("must what was made before still work?"). **Answered No, all four** (the owner, 2026-12-09; AGENTS.md § No Users Yet). The ★ column below is the original recommendation, kept for the record; a golden now pins only what a phase means to keep:

| # | Question | ★ |
|---|---|---|
| 06.1 | Must add-ons and drivers made before still work? | Yes. Same calls, same order, same threads, no `api-version` bump. The 14-scenario golden proves it |
| 07.1 | Must DACs that worked before still work? | Yes. Every datagram stays byte-identical, against a golden recorded first. No oracle changes |
| 08.1 | Must the CDJ network see exactly what it sees today? | Yes. Phase D moves thread work only, behind a 12-scenario golden |
| 10.1 | Must shows and bindings saved before still do what they do? | Yes. P1's golden pins every routed type's lock class and label |

**Safety stage** (`AGENTS.md` § "Safety Stage: Ask First"). Each is a refactor that leaves the safety assertions alone, with a `Safety-reviewed:` trailer:

| # | What moves | ★ |
|---|---|---|
| 05.5 | `create-projector-frame-provider`'s `show-time/latest` call (`backend/multi_engine.clj:278`) changes namespace. This sits beside the list, not on it, and the plan asks anyway | Yes |
| 06.2 | The sanitize call (`backend/streaming_engine.clj:586`) moves into the shell's produce action. It keeps the same input, `(or frame (t/empty-frame))`, after the provider and before `send-frame!`, with nothing new between them | Yes |
| 10.6 | Delete the 11 handlers nothing dispatches, as 10 P0, before the pin. `:projectors/toggle-enabled` leaves `blocked-events` (`events/show_lock.clj:52`), which shrinks the blocked set | Yes |

Every commit to `show_lock.clj` or to 10's golden classes carries the trailer (plan 10, decision 5).

**Visible changes** (pick or keep):

| # | Change | ★ |
|---|---|---|
| 01.1 | 14 near-duplicate greys move onto a neighbour. 12 of them shift 1–8 levels out of 255; the rig-file warning's text and the group matrix's mark shift more | Move them |
| 01.2 | The Link, MIDI, OSC and identify dots go from Material colours (`#4CAF50`, `#FFA500`, `#2196F3`) to the theme's accents | One `css/status-color` accessor |
| 01.3 | A group, zone or item with no colour draws `#808080`, today's All colour. Two stand-ins are `#888888`, two are `#666666`, and one, `#5BA5F5`, is never drawn | One `:group-default` token |

**Questions with no ★:**

| # | Question | Suggested |
|---|---|---|
| 10.7 | Under SHOW LOCK, `:keyframe/select`, `:chain/set-ui-mode` and `:modulator/retrigger` on a zone pattern are refused as edits (`show_lock.clj:123-144`). Should selecting and the UI mode pass? | Decide after 10 P2's pin. Letting an event through the lock is tier 2 and needs your yes. Retrigger changes output, so it stays refused |

**The rest, with ★** (each plan's Decisions section gives the alternatives):

| # | ★ |
|---|---|
| 01.4 | A permanent unused-CSS-class test |
| 02.1 | Ids from an `:id-seed` co-effect and an id source bound per event. Watch: an id made in a lazy seq realized after the pipeline falls back to random. The determinism test covers only its table (02's biggest risk) |
| 02.2 | `:time` is mandatory in handlers; the pipeline gives a bare event one |
| 02.3 | The chooser effect resolves the home folder and Save As's dated name |
| 02.4 | Delete the narration logs. No `:log` effect |
| 02.5 | The ban lands after P1–P3, exempting `timeline.clj` and `djlink.clj` until their merges |
| 03.1 | Unbound presses stop at both the mapper and the handler; every release still queues |
| 03.2 | Drop `:pitch-bend` and the three unused scaling helpers, and with them `unscale-value`'s divide by zero |
| 04.1 | No timer ids |
| 04.2 | A stopped app's timers fire and are dropped, as today |
| 04.3 | The FX-thread effects use the async helper |
| 04.4 | Module atoms stay with their owners |
| 04.5 | Follow-ups run last (02 M2), as 04's phase 6 |
| 05.1 | Pure code may require `state.extractors` |
| 05.2 | Keep Help ▸ Zone Routing Debug, moved into `dev-config` |
| 05.3 | Exempt `effects.clj`'s output-error reports until after frame-copying/2 |
| 05.4 | The gate covers requires, atoms, locks and clock reads, with 4 namespaces exempt |
| 06.3 | 04 #9 (an engine map that restarts) is built here as P2 |
| 06.4 | `output_runtime`'s atoms: Future |
| 07.2 | `hello` keeps the codec; NEW `idn.udp` and `idn.discovery`. idn-mock-receiver's own interop test, in its repo, needs one line; the pin here doesn't move |
| 07.3 | Delete `test/integration/` and `:test-integration`; `:test-all` keeps its receiver line |
| 07.4 | Delete `MAX_FRAGMENTS_PER_FRAME`. Applying it would cut frames after the safety stage |
| 07.5 | Build review item 2.2 here, as P3 |
| 07.6 | A scan ends at its budget, or after a quiet second |
| 08.2 | The gamepad keeps its own thread, parked with `park-until` |
| 08.3 | A failure that repeats is logged once with its throwable, then at DEBUG, then one INFO on recovery |
| 08.4 | Delete the unused fns in `midi.clj`, `osc.clj` and `link.clj` |
| 09.1 | A ratchet: test sleeps per file may only go down |
| 09.2 | Fix `ui/visible?` in place, after a counting run |
| 09.3 | Neither long safety test is split |
| 09.4 | Don't split `projector_handlers_test.clj` |
| 10.2 | One central classification table in `show_lock.clj` |
| 10.3 | The 34 new labels |
| 10.4 | P4, the lock dispatching on its table, after P2 and P3, with your yes on its diff |
| 10.5 | A later plan that moves a pinned type edits the golden in the same commit. A move into blocked is free; a move out needs your yes |
| 11.1 | Split `subs.clj`: Future |
| 11.2 | Keep the vibe lint's two set-up triggers, pinned by P1 |
| 11.3 | Build P3, one library-wide subscription each |
| 11.4 | Delete `zone-group-usage`, and drop it from the manual checks' Decided list |
| 12.1 | SHOW LOCK keeps sending `(not locked?)`, so a double press stays locked |
| 12.2 | An id-count gate per file |
| 12.3 | A typed name is kept on focus loss; Escape still cancels |
| 12.4 | Split a component only where a parent reads state for a child |
| 13.1 | The gate counts all four header kinds |
| 13.2 | It counts `src/`, `test/` and `dev/` |
| 13.3 | Raise all nine info linters to warning |
| 13.4 | Narration is reviewed, not gated |
| 13.5 | Delete all 30 dead `common/` helpers |

## 6. Not planned here, and why

| Lead | Why not |
|---|---|
| E9, I3, A5: the largest namespaces (`events/handlers/projector.clj`, `state/history.clj`, `app.clj`, `timeline/model.clj`, `routing/rig.clj`, `vibes/*`) | Splitting moves code that 02, 10 and in-flight plans are editing. `timeline/model.clj` belongs to performance-recording. Revisit after wave 2. `app.clj`'s `start!` (02 #18) stays in review item 3.10 |
| V11: large view files | Decision 12.4: split only where it changes what re-renders |
| B4: `frame_service.clj`'s long fns | In flight: frame-copying phase 5 and performance-recording. Its commented-out debug lines go with review item 1.5 |
| B10: `output/addons.clj` | The add-on API is tier 2 (planning guide rule 3), and the lead had no finding beyond its shape |
| A6, A7: the registries and the effects' point loops | Frame-copying phase 2 rewrites every effect first |
| I5: the state writers' exemptions | The bans hold: kondo has 0 errors |
| I9: saving and loading | Review item 1.12 (02 M1, decision 12) |
| The `subs.clj` split; `output_runtime`'s atoms | Future (11.1, 06.4) |

## 7. Plan hygiene

- `clj -M .agents/skills/next-plan/plans_check.clj` reads each of the 14 docs here and resolves every Depends on.
- `plans/2026-11-07-improvement-review/00-overview.md@e842569c` still has no Status line (review decision 26).
- Several plans here cite the five proposed UX plans on the unmerged `ux-review/analysis` branch. Merge or drop that branch before those seams matter.
- Every citation is at `70b87435`. Line numbers will drift in the files performance-recording is changing: `events/handlers/timeline.clj`, `services/frame_service.clj`, `state/domains.clj`, `subs.clj` and `timeline/*`. Check them again before each phase.
