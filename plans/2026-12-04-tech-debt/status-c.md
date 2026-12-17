# Status check c: plans 03 and 08 (at `e842569c`)

Reviewer c, read-only. *Read* = by reading code and git; *Ran* = a command whose output is quoted. Ran at HEAD: `clj -M:kondo --lint src/laser_show/input src/laser_show/events/handlers/input_mapper.clj src/laser_show/events/handlers/triggers.clj` → 0 errors, 0 warnings; `clj -M:mac-arm:test -n laser-show.events.handlers.input-mapper-test` → 14 tests, 77 assertions, 0 failures (the same counts as the plan's run at `70b87435`).

## Plan 03: The input mapper leaves the handlers

**Verdict:** partly done. Consolidation D1 built most of P3 (the router cut, the input-events and state-key deletions, decision 2), but P1 and P2, the heart of the plan, haven't started: the mapper is still `events/handlers/input_mapper.clj` with its own dispatch atom.

### Phases

| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P1 · pure `map-input`, move to `input.mapper`, `start!` takes its dispatch | **Open** (*Read*) | Still `src/laser_show/events/handlers/input_mapper.clj`: `*dispatch-fn` `:23`, `set-dispatch-fn!` `:25-28`, `store-keys` `:30-49` (now built with `store/store-key`, `ff456782`), `update-input-value!` `:51-53`, `process-input-event!` `:62-87` (it still sends `:time` at `:85` and warns with no dispatch at `:86`; All Notes Off is still dropped silently with no dispatch, `:68`), `start-mapper!`/`stop-mapper!` `:89-98`. The ns doc still says "bypass cljfx's event queue" (`:16-17`). Wiring: `app.clj:34` (require), `:229` (set-dispatch), `:247` (start), `:322` (stop). Requires for `store-keys`: `input/learn.clj:22`, `:72`; `events/handlers/input.clj:38`, `:440`. kondo exemption: `.clj-kondo/config.edn:157-159` (the lookahead), alias at `:44`. `triggers.clj:20`'s ns doc still names `handlers/input_mapper.clj` | All of P1: the pin first, then `map-input`, the move, `start!`/`stop!`, `app/start-input-mapper!`, dropping `:time` |
| P2 · unbound inputs cost nothing (05 QW4, item 3.1) | **Open**, smaller (*Read*) | No `press-matters?` anywhere. `handle-input` (`events/handlers/triggers.clj:178-208`) still calls `run-action … nil` for an unbound press (`:204-208`) and keeps the `:held-inputs` release branch (`:196`); `update-runtime` (`:125-141`) still writes `:held-inputs` and `:active-triggers`. `trigger-release-removes-held-input` is still at `triggers_test.clj:53-62` | All of P2. Two bookkeeping writes per unbound press now, not three: `:last-input-time` is gone (`38318c48`). `press-matters?` needs no definitions lookup: `[:triggers :definitions]` and `definition-action` are gone (`e6253a09`, wave 3 misc) |
| P3 · router tidy, event model, dead keys | **Partly done** (*Read*) | Done by consolidation D1: router cut to globals and the learn slot, with the pass-throughs, `dispatch-many!`, `on-*`, event log, enable/disable, `list-handlers` deleted (`510af989`); `event-types` (with `:pitch-bend`) and the three scaling helpers deleted (`f1d272be`); `[:backend :input :router]`, MIDI `:note-mappings` and `:cc-mappings` deleted (`38318c48`). Router now 79 lines | (1) The rate-limited error log with handler id and stack (§7.4): open. Both catches still log only `.getMessage` with no handler id: `input/router.clj:57-60` (learn listener), `:75-78` (handlers). (2) `!router-state` is still public (`router.clj:14-16`), and **two tests now read it** (`router_test.clj:17`, `input_test.clj:914`), since `list-handlers` is gone: making it private needs a test accessor or `@#'router/!router-state`. (3) `[:backend :input :values] {}` still at `state/domains.clj:550`, read by nothing (*Read*, grep) |

### Findings and items not tied to a phase

| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| Decision 2 (`:pitch-bend`, scaling helpers, `unscale-value`'s divide by zero) | **Done** | `f1d272be` | – |
| E14 (the mapper's dispatch global) | Open | `input_mapper.clj:23`; the other is `events/core.clj:1050-1058` (plan 04's) | P1 |
| §10's "five `with-input-mapper` copies" (09's fold) | **Done** by another plan | one shared `fixtures/with-input-mapper` (`test/laser_show/ui_test/fixtures.clj:227-237`, `aae220ca`, deslop B1), used by perform, learn_controls, vibes, zones, zone_patterns; keyboard_trigger_test keeps its own (`:34-48`) | P1 edits one fixture, not five |
| survey-followups item 7 ("`input/learn.clj` requires `handlers.input-mapper`") | Open, same as P1's `store-keys` move | `plans/2026-12-07-survey-followups.md:20`; `learn.clj:22` | Taken by P1; the survey item can point here |
| consolidation 04 #7 (`input-events/press?`/`release?`, which touches the mapper's predicate at `input_mapper.clj:72-75`, `:80`) | Open | `pressed?`/`released?` exist only in `triggers/bindings.clj:31-41` | Land with or before P1 (consolidation 04 § 4 says so) |
| 05 QW5 (the write-only trigger runtime) | Partly done | definitions gone (`e6253a09`); `:held-inputs`, `:active-triggers` still in `state/domains.clj:78-85` and written by `update-runtime`; `persistent.clj:268` resets them | Out of scope here, as planned; after P2 they are written only by a bound, non-quiet press |

### Dependencies and blockers

| Depends on | Landed? | Evidence |
|---|---|---|
| none (plan header) | – | – |
| P3's `domains.clj` after `performance-recording/q2` | **Landed** | `91000451` merge of `performance-recording/q2` |
| consolidation Q5 (the owner's reversal of P3's keep) | **Answered and built** | `510af989`; the plan's own Start here notes it |
| 05 M1 (item 1.7), a seam | Not landed | `triggers.clj` `still-holds?` docstring still says "until its M1"; no commit names 05 M1 |
| 05 L2 (item 2.6) | Not landed | no commit; plan says it changes nothing here |

### Decisions

| Id | Still open? | Evidence of an answer |
|---|---|---|
| 03.1 (where an unbound press stops) | **Open** | No commit or plan names it; nothing built |
| 03.2 (drop `:pitch-bend` and the helpers) | **Answered, built** | consolidation's all ★ (Q5 and D1, `8045f8f9` merge); `f1d272be` |

### Stale in the plan

- Start here says "Nothing is built": P3's router, input-events and three of the four state keys are built. Only `:values` (`domains.clj:550`) is left of the dead keys.
- Every `input_mapper.clj` citation has moved: `store-keys` `:33-52` → `:30-49`; `update-input-value!` `:54-60` → `:51-53`; `process-input-event!` `:75-112` → `:62-87`; `start-mapper!`/`stop-mapper!` `:116-125` → `:89-98`; the handler id is `::generalized-mapper`, not `::mapper`.
- `app.clj:33,261,287,377` → `:34`, `:229`, `:247`, `:322`. `.clj-kondo/config.edn:65-67` → `:157-159`. `learn.clj:21,67,74` → `:22`, `:72` (one use now). `handlers/input.clj:21,594` → `:38`, `:440`. `triggers.clj:248-279` → `:178-208`; `:267` → `:196`; `triggers.clj:301` docstring: gone, only `:20` names the mapper. `events/core.clj:1342` → `:1050`.
- §1 "Unbound inputs": three bookkeeping writes → two (`:last-input-time` deleted, `38318c48`); "two subs that no view uses (`subs.clj:2159-2167`)": gone. §4 P2's "definitions included until 05 QW5": definitions are gone.
- §1 "The router" and §4 P3's router bullets: `:16-38`, `:179-183`, `:239-269`, the `store` require are deleted; the catches are now `router.clj:57-60`, `:75-78`. §7.4's row citing `disable-error-logging!` (`router.clj:220-223`) and §8 P3's "Deleted with what they test" list are done (only `handler-error-test`, `router_test.clj:60`, is left). `input_test.clj:970`'s `list-handlers` → `:914` reads `!router-state` directly.
- §10's test-file list: 11 files → 8 that call the mapper API (`osc_test`, `gamepad_test`, `keyboard_trigger_test`, `addons_settings_test`, `ui_test/fixtures`, `trigger_walk_test` `:60`, `:211-217`, `input_mapper_test`, `show_clock_test` `:19`, `:922-931`). Five more use `fixtures/with-input-mapper` by name and need no edit if the fixture keeps its name. `learn_controls_test` is new among them.
- `keyboard_trigger_test.clj:43`'s `register-handler!` is now `register-global-handler!` at `:38` (D1).

### Recommended next step

P1's pin commit (`mapper-sends-todays-events-test`, green on today's code), then `map-input` and the move. Decision 03.1 can wait until P2. Before P1, fold the plan's P3 down to the error log, the private atom and `:values`, and re-cite §1/§10.

## Plan 08: Device sessions

**Verdict:** partly done. The shared lifecycle in phase A was built under another name: `common/worker.clj` (`e6e14d64`, `f1390fd5`, merged `fe22cae7`, skill-review/worker-dedupe, 2026-12-06). Decision 4 is done. Phases B–D (Link's leftovers, the gamepad loop, the CDJ wait) and every log site are still open, and D is still blocked on G1.

### Phases

| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| A · one worker helper, MIDI/OSC on it, their logs | **Changed / partly done** (*Read*) | `common/worker.clj` gives `idle`, `closed?`, `current?`, `execute!`, `open!`, `close!`, `stop!`, `daemon-factory`, `daemon-thread`, `join-fully` as fns over the **owner's** runtime atom: the owner keeps its lock and its executor constructor (`worker.clj:11-13`). `devices.clj`, `link.clj` and `djlink.clj` all use it (`f1390fd5`). There is no `input.owner` and no `worker` value holding `{:name :lock :runtime}`; `worker_test.clj` exists | (1) Consolidation 04 #17's three wrappers, still copied in each owner: `run-request!` (`devices.clj:171-177`, `djlink.clj:487-493`, `link.clj:379-386`), `submit!`'s closed-then-execute (`devices.clj:179-194`, `djlink.clj:495-519`, `link.clj:388-403`), the same `open!` (`devices.clj:196-201`, `djlink.clj:521-526`, `link.clj:405-410`). (2) There's still no shared `schedule!`: Link's own is `link.clj:290-300`. (3) Every log in §1.4 for midi, osc and devices still drops the throwable (below). (4) `docs/CLJFX_STATE_MANAGEMENT.md:21` still names only devices, link and learn, not djlink or the worker |
| B · Link on the worker, QW6's Link parts, its logs | **Partly done** (*Read*) | Link's runtime is `worker/idle` (`link.clj:165-167`) through `worker/execute!`; `connected?`, `carabiner-connected?`, `link-enabled?`, `sync-enabled?`, `initial-state`, `enable-sync`/`disable-sync` deleted (`44593116`) | `enable-link!`/`disable-link!` still return the map and log (`link.clj:436-460`), called from `events/handlers/timing.clj:229-230`. `stop-checks!` (`link.clj:308-311`) still reflects: `"laser_show/input/link.clj" 1` in `reflection-baseline.edn`. Logs: `:205` WARN message only (each check while the port refuses), `:253` DEBUG message only, `:183` and `:432` pass the throwable and its message again. Decision 3's run counting (`:query-failures`) not built |
| C · gamepad `poll-step`, `park-until`, exemption | **Open** (*Read*) | `poll-loop` `gamepad.clj:111-133` has `Thread/sleep` at `:121` and `:129`, `::stop` and a nested try. Only the thread plumbing moved: `worker/daemon-thread` (`:178`) and `worker/join-fully` in `stop!` (`:146-149`). Logs: `:127` ERROR message only, every second; `:158`, `:187` message only. Exemption still at `.clj-kondo/config.edn:206` | All of C |
| D · CDJ golden, device wait on `park-until`, worker, exemption | **Open; blocked** (*Read*) | `await-devices!` `djlink.clj:405-413` still has `Thread/sleep 100` (`:413`). No `seam-calls-and-statuses-per-scenario-test` (grep). Exemption at `config.edn:207`, its comment at `:204-205`. The coalescer is still scheduled raw (`djlink.clj:461-463`), so a `release!` that shuts the executor down between the online check and the schedule still gives `run-request!`'s ERROR (`:491-493`): §1.1's drift is still there | All of D, after G1 |

### Findings and items not tied to a phase

| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| Decision 4 / §1.5's unused fns, and consolidation 04 #3's setters | **Done** | `2fc44fba`, `44593116`, marked in the plan by `79a3885a` (wave 3 input-state) | – |
| I1, the sleep count | Open, unchanged: 3 | `gamepad.clj:121`, `:129`, `djlink.clj:413` (*Ran* grep of `src`; the fourth, `events/core.clj:242`, is plan 04's) | C and D |
| I7 / §1.4, the message-only logs | **Open**, all of them (*Read*) | `midi.clj:28`, `:131`, `:133`, `:136`; `osc.clj:150`, `:154`; `devices.clj:107`, `:147`; `link.clj:205`, `:253`; `gamepad.clj:127`, `:158`, `:187`. `djlink.clj:433` (port-in-use) stays, as planned | A, B, C |
| "Handed over" from 09: `link_test.clj`'s eight sleeps | **Mostly done** by another lane | `ece6ef22` (review-quality 4: `wait/holds-for`, `wait/until`); one is left, the ticker's pacing at `link_test.clj:406` | Keep `:406` with its reason under 09's ratchet, or leave it |
| `subs/link-connected?`, `ex/link-connected?` (handed to 11) | **Done** | no `link-connected?` in `src` (grep) | – |
| §9's `app.clj` message-only logs (handed to 13) | not checked here | – | plan 13's |

### Dependencies and blockers

| Depends on | Landed? | Evidence |
|---|---|---|
| cdj-follow-gaps G1 (phase D only) | **No** | `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5`: Status Proposed, As built "Nothing yet"; no retry in `events/handlers/djlink.clj` (grep `dispatch-later`/`retry`: none) |
| honest-status P2 (sentences in `devices.clj:146-148`) and P5 (MIDI poll) | No | `plans/2026-12-03-honest-status/00-plan.md` Status Proposed; `devices.clj:107`, `:147` unchanged |
| item 2.5 (05 M3, the MIDI unplug watch) | No | no commit names 05 M3 or item 2.5 |
| consolidation 04 #17 (`worker/submit!`) | Not built. It says it belongs "inside plan 08" (`04-timeline-vibes-input.md:208`) | this is what's left of phase A |

### Decisions

| Id | Still open? | Evidence of an answer |
|---|---|---|
| 08.1 (CDJ network sees exactly what it sees today) | **Open** | no commit or plan answer; D not started |
| 08.2 (gamepad keeps its own thread, `park-until`) | **Open** | none |
| 08.3 (a repeating failure logged once a run) | **Open** | none |
| 08.4 (delete unused fns) | **Answered, done** | wave 3 all ★ (`d3a33a59`); `2fc44fba`, `44593116` |

### Stale in the plan

- Start here and §4 phase A describe a NEW `input.owner` worker value (`make`, `submit!`, `schedule!`, `release!`). `common.worker` replaced most of it with a different shape: fns over each owner's atom, under the owner's lock. A refresh rewrites phase A as "absorb the three wrappers into `common.worker`" (consolidation 04 #17), plus a `worker/schedule!` lifted from `link.clj:290-300`, plus the logs. It drops the NEW namespace and the six `owner-test` vars, except the schedule ones. The overview's "`common/` starts no threads" alternative is contradicted: `common.worker` now holds the executors' lifecycle.
- §1.1's whole table: `!runtime` is `worker/idle` in all three (`devices.clj:51-53`, `link.clj:165-167`, `djlink.clj` among `:100-126`); the locks are `devices.clj:55`, `link.clj:169`, `djlink.clj:128`; `current?`, `daemon-factory` and the `release!` halves are already shared (`worker/current?`, `worker/daemon-factory`, `worker/close!`, `worker/stop!`).
- §1.2: `gamepad.clj:143`, `:151`, `djlink.clj:461` → `:121`, `:129`, `:413`; exemptions `config.edn:108-111` → `:204-207`; the device wait's citations `:451-461` → `:405-413`, `go-online!` `:477-478` → `:415-435`.
- §1.3: `poll-loop` `:127-156` → `:111-133`.
- §1.4: every line moved (see the table above). `devices.clj:181` → `:147`; `link.clj:231`, `:545` → `:183`, `:432`.
- §1.5 still lists the deleted fns. It is marked Done, but its first bullet (`link/connected?`) and the midi/osc lines can go.
- §4 B: `events/handlers/timing.clj:340-342`, `:399` → `:229-230`, and there is no docstring mention left. `enable-link!` is `link.clj:436-452`, `stop-checks!` `:308-311`.
- §8 A: "`devices-test` (all 10)" and §8 D "`djlink-test` (all 10)": djlink-test has 12 vars now (`djlink_test.clj:58-251`). The B pins `a-connect-that-finishes-after-release-is-undone-test` and the `@@#'devices/!runtime` peek need re-reading against `common.worker`.
- "Handed over by sibling plans": seven of the eight `link_test` sleeps are gone (`ece6ef22`).
- §10's seam with 03 cites `gamepad.clj:67`, `:81`, `:100`, and `devices.clj:116`, `:176`; those lines have moved.

### Recommended next step

Phase C is the smallest self-contained piece: `poll-step`, `park-until`, and the gamepad exemption goes. It's tier 1, touches one file and needs decisions 08.2 and 08.3. Before that, rewrite phase A as consolidation 04 #17 plus the logs, since `common.worker` already did the rest. D waits for G1.
