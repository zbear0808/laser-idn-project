# The input mapper leaves the handlers: one dispatch, a pure routing step

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** none   **Supersedes:** none   **Related findings:** E1; E14 (the mapper's half); I2 (the router's half); 05 #14, #17, #18; 05 QW4 (item 3.1); 05 QW6 steps 1–3 and 6 (item 3.10, that part); 02 #12's dead `:time` (`02-events-state.md:169`, the last step of 02 M6, item 2.6); 05 M1 (item 1.7, decision 11) is a seam, not built here

Paths are under `src/laser_show/` unless they start with `test/`, `.clj-kondo/` or `plans/`. Review items are `plans/2026-12-03-improvement-review/`'s.

## Start here

- **Router deletions done by consolidation D1** (`consolidation/del-input`, `510af989`, 2026-12-08). The router is now `dispatch!`, the global handlers, `unregister-handler!`, `clear-handlers!` and the learn slot. Its pattern map, `on-*` helpers, `dispatch-many!`, event log, enable/disable, `list-handlers` and `handler-count` are gone, as are `scale-value`, `unscale-value` and `normalized-to-midi` (★2). The owner reversed this plan's keep of the log, switches and `list-handlers` (consolidation Q5 ★). P3's router and input-events steps are built. Re-read the rest of P3 at HEAD before building it.

- **What.** The input mapper is the router's listener that writes the input store and queues trigger events. It lives under `events/handlers/` with a kondo exemption and a second dispatch global. This plan builds three phases:
  - **P1:** the mapper's decision becomes a pure `map-input`. It moves to `laser-show.input.mapper`, and `start!` takes its dispatch.
  - **P2:** unbound inputs cost nothing: 05 QW4, item 3.1.
  - **P3:** the router, the event model and four dead state keys are tidied: 05 QW6 steps 1–3 and 6, and I2.
- **Tier 1, by the path rules.** It touches no path in the guide's tier-2 list: `[:config :input :trigger-map]` is read and never written, `[:backend :input]` isn't saved (`state/persistent.clj:71-90`), and BLACKOUT's key sends the same events (§7.5 I-3). It uses the template, not a brief, because it has three phases.
- **Not touched:** no safety-stage file, no outside oracle, and nothing in `animation/`, `routing/` or `services/frame_service.clj`. So it needs no `Safety-reviewed:` trailer and no contact sheet.
- **Nothing is built.** Next is P1's first commit, the pin (§8). Read §1, §7 and §10 first.

## Decisions for the owner

"All ★" is a complete answer. The body assumes ★.

1. **Where an unbound press stops (05 QW4).** ★ At both ends:
   - The mapper queues a press only when its key has a binding or an activation (NEW `triggers/press-matters?`). That is one app-state read per press, on the input's thread, as the key filter already does (`views/key_triggers.clj:38`, `:54-55`).
   - Every release still queues.
   - The handler answers `{}` to an input that has neither a binding nor an activation.

   *If "the handler only":* P2 keeps the handler's `{}` and its test. `press-matters?`, `start!`'s `:press-matters?` and the predicate in `app/start-input-mapper!` are not built, and `map-input` drops its second argument. Then 1,000 unbound messages still queue 1,000 events, each with no commit.
2. **05 QW6 step 6.** ★ Two deletions:
   - `:pitch-bend` leaves `event-types`, since nothing makes one.
   - The three scaling helpers that nothing in `src/` calls go with their tests: `normalized-to-midi`, `scale-value` and `unscale-value` (`input/events.clj:172-185`). The divide by zero goes with `unscale-value`.

   *If "fix it":* `unscale-value` returns nil when min equals max, as 05 QW6 wrote, with NEW `laser-show.input.events-test/unscale-value-of-an-empty-range-is-nil-test`, and the other two helpers stay. Pitch bend as a CC-like value is a feature in plan 08's `input/midi.clj` either way.

## 1. Current behaviour (file:line)

**The mapper's two paths** (`events/handlers/input_mapper.clj:1-125`, *Read*). `start-mapper!` (`:116-120`) registers `process-input-event!` (`:75-112`) as the router's global handler.
- It runs on whichever thread called `router/dispatch!` (`input/router.clj:151-177`); there is no "router thread". The callers are the MIDI receiver (`input/devices.clj:116`), the OSC listener (`:176`), `gamepad-poll` (`app.clj:291`) and the FX thread for keys (`views/key_triggers.clj:33`, `:63`, `:65`).
- **A control change** writes each `store-keys` key (`:33-52`) with its value (`:84-86`), through `update-input-value!` (`:54-60`) to `store/set-continuous-value!` (`input/store.clj:10-15`). It reads no app state, since the render derives the faders from the store once a tick (`services/show_clock.clj:286`, `vibes/faders.clj:27`); `test/laser_show/events/handlers/input_mapper_test.clj:151-160` pins this (`cc-reads-no-app-state-test`). MIDI CC 120 or 123 also dispatches `:vibe/release-all` with `:input-time`, then `:trigger/retire {:source :midi}` (`:87-89`).
- **A note or a button:** an OSC one with a numeric `:value` writes `[:osc path]`, clamped to 0..1 (`:99-101`). Then, unless it is a press marked `:learn-only?` (`:105-106`), the mapper dispatches `{:event/type :trigger/input :input-event e :time (:timestamp e)}` (`:107-110`), bound or not (05 #14).

**The dispatch fn** (*Read*):
- It is a module atom, `*dispatch-fn` (`:23`), set by `set-dispatch-fn!` (`:25-28`) from `app.clj:261` and from 11 test files (§10).
- With none set, a trigger is logged and dropped (`:111-112`). All Notes Off's two events are skipped without a word (`:87`).
- The other dispatch global is `events/core.clj:1342` (E14).

**The `:time` key never reaches a handler** (*Read*):
- cljfx's `wrap-co-effects` assocs the pipeline's `:time` (`events/core.clj:132-135`, `:1101-1106`) over the event's own (cljfx 1.10.6, `cljfx/event_handler.clj:8-13`).
- The input's time is `[:input-event :timestamp]`. The trigger handler passes it on as `:input-time` (`events/handlers/triggers.clj:127-131`, `:147`, `:153`, `:157`, `:175`).
- Only `input_mapper_test.clj:46` sees the mapper's `:time`. The ns doc still says the mapper bypasses the event queue (`:16-17`).

**Filed under handlers/, but not a handler** (*Read*):
- `.clj-kondo/config.edn:65-67` exempts it from the handlers group with a lookahead, because it writes the store.
- `input/learn.clj:21`, `:67`, `:74` and `events/handlers/input.clj:21`, `:594` require it only for `store-keys`. That leaves `input/` requiring `events.handlers`, and a pure handler requiring a router listener.

**Unbound inputs** (05 #14, *Read*):
- `handle-input` (`triggers.clj:248-279`) answers an unbound press with `run-action … nil` (`:274-279`). That writes `:last-input-time`, `:held-inputs` and `:active-triggers` (`update-runtime`, `:192-211`).
- The release of such a key does the same (`:267`).
- The review's probe C2 counted 1,000 commits for 1,000 unbound OSC fader messages.
- Nothing reads those three keys except `:267` itself and two subs that no view uses (`subs.clj:2159-2167`).

**The router** (`input/router.clj`, *Read*):
- `!router-state` (`:45-53`) is public, and nothing outside the file reads it (I2, by grep).
- It wraps the store (`:16-38`) and offers `dispatch-many!` (`:179-183`) and four `on-*` helpers (`:239-269`). Only tests use them (`test/laser_show/input/store_test.clj:35-40`; `router_test.clj:118-125`, `:174-205`; `test/laser_show/ui_test/keyboard_trigger_test.clj:43`).
- A throw logs only its message, with no handler id, no stack and no limit: the learn listener at `:141-145`, the handlers at `:163-167` and `:172-176`.

**The event model and dead state** (*Read*):
- In `input/events.clj`, nothing reads `event-types` (`:7-15`), and nothing makes its `:pitch-bend`.
- `unscale-value` (`:182-185`) divides by zero when min equals max. It, `scale-value` (`:177-180`) and `normalized-to-midi` (`:172-175`) are called only by `test/laser_show/input/events_test.clj:143-161`.
- In `state/domains.clj`, nothing reads or writes `[:backend :input :midi :note-mappings]` and `:cc-mappings` (`:568-569`; the review's `:566-567`), `[:backend :input :router]` (`:579-581`) or `:values` (`:582`; the review's `:577-580`).

*Ran* at `70b87435`: `clj -M:mac-arm:test -n laser-show.events.handlers.input-mapper-test` gave 14 tests, 77 assertions, 0 failures; kondo on the mapper and `input/{router,store,events,learn}.clj` gave 0 errors, 0 warnings.

## 2. Root cause

1. What an input maps to and its side effects are one function. Its outcome can only be tested through the router, the store and a captured dispatch.
2. The dispatch fn is a global set from outside. So it can be unset (the warning path), outlive an app (eleven test files clear it by hand), and sit beside `events/core.clj`'s.
3. The mapper was filed under `handlers/`, so the handlers group needs an exemption, and a fader's learn needs a handler namespace for a pure fn.
4. The mapper never asks whether a press can do anything. Every unbound press reaches the one event thread, which commits bookkeeping for it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `store-keys` (`input_mapper.clj:33-52`) | Moves unchanged to `laser-show.input.events`. It gives the keys of `map-input`'s writes and of a fader's learn |
| `router/register-global-handler!`, `unregister-handler!` (`input/router.clj:72-88`) | `start!` registers a closure over its dispatch; `stop!` removes it |
| `store/set-continuous-value!` (`input/store.clj:10-15`) | The shell's writes; the mapper stays the store's only writer |
| `lookup-key`, `configured-action`, `activation` (`triggers.clj:31-41`, `:57-59`, `:69-72`), as `bound?` uses them (`:85-89`) | `press-matters?` uses the same lookups, so the mapper and the handler agree on what a binding is |
| `events/dispatch!` (`events/core.clj:1359-1387`) | The one dispatch, passed to `start!` |
| `test/laser_show/input/fixtures.clj`, `osc/osc-msg->events` (`input/osc.clj:132-141`), `midi/midi-msg->event` (`input/midi.clj:81-96`), `gamepad/diff-controller-states` (`input/gamepad.clj:55-87`) | Inputs shaped as the libraries make them, for the table tests |
| A watch on `(state/get-context-atom)` (`state/core.clj:80`), as in `test/laser_show/input/gamepad_test.clj:127`; `clojure.tools.logging.test`, as in `test/laser_show/events/core_test.clj:11`; `events/event-handler` (`events/core.clj:1266-1271`) | Counting commits; reading the router's log; running a queued event as the app would |
| `common.timing/nanotime-ms` (`common/timing.clj:25-29`) | The router's rate-limit clock, monotonic |

## 4. Changes per namespace

**P1 · `tech-debt/03-mapper`**
- `laser-show.events.handlers.input-mapper` (existing; NEW `laser-show.input.mapper`, `src/laser_show/input/mapper.clj`). In order:
  1. NEW `map-input [event press-matters?]` → `{:store-writes [[k v] …] :events [event …]}`, pure (§7.1). It drops a press for which `press-matters?` is false; P1's shell passes one that is always true.
  2. `process-input-event!` (`:75-112`) applies it: the writes, then each event, in order.
  3. The file moves (`git mv`).
  4. NEW `start! [{:keys [dispatch]}]` replaces `start-mapper!` (`:116-120`). It throws `ex-info` without a `:dispatch` fn and registers `::mapper`. NEW `stop! []` replaces `stop-mapper!` (`:122-125`).
  5. Deleted: `*dispatch-fn` (`:23`), `set-dispatch-fn!` (`:25-28`), `update-input-value!` (`:54-60`), `process-input-event!`, the unset-dispatch warning, and the section-header comments. The ns doc is rewritten.
  6. The last commit drops `:time` from `:trigger/input` (05 QW4 step 3; the last step of 02 M6).
- `laser-show.input.events` (existing): `store-keys`, moved, placed after `matches?` (`:140-147`).
- `laser-show.input.learn` (existing): `:21` loses the require, and `:67` and `:74` say `input-events/store-keys` (the alias is `:22`).
- `laser-show.events.handlers.input` (existing): `:21` loses the require, and `:594` calls `input-events/store-keys` (the alias is `:25`).
- `laser-show.events.handlers.triggers` (existing): the docstrings at `:20` and `:301` name `input/mapper.clj`.
- `laser-show.app` (existing):
  - `:33` requires `laser-show.input.mapper`, and `:261` is deleted.
  - NEW public `start-input-mapper! []` runs `(mapper/start! {:dispatch events/dispatch!})`. `start!` calls it at `:287`, and so do UI tests that send input after `start-test!` (`:407-459`), which starts no input.
  - `:377` becomes `(mapper/stop!)`.
- `.clj-kondo/config.edn`: the handlers pattern (`:67`) loses `(?!input-mapper$)`, and its comment (`:65-66`) goes.
- `AGENTS.md` (Key Directories, the `input/` row) adds "the mapper".

**P2 · `tech-debt/03-unbound`**
- `laser-show.events.handlers.triggers`:
  - `handle-input` (`:248-279`) answers `{}` to an input that has neither a binding nor an activation. The `:267` bookkeeping branch goes, and the docstring says so.
  - NEW `press-matters? [state input-event]` sits beside `bound?`. It is true when the press's key has a binding now (`configured-action`, definitions included until 05 QW5) or an activation.
- `laser-show.input.mapper`: `start!` takes an optional `:press-matters?` (a fn of the event; the default is every press, today's behaviour) and hands it to `map-input`.
- `laser-show.app`: `start-input-mapper!` passes `#(triggers/press-matters? (state/get-raw-state) %)`.

**P3 · `tech-debt/03-tidy`**
- `laser-show.input.router` (existing):
  - Throws are logged with the handler id, the event's `:type` and `:source`, and the stack, at most once a second per handler, with a count of the ones in between (§7.4). This covers `:141-145`, `:163-167` and `:172-176`.
  - NEW private `!error-log` and `now-ms`. `!router-state` becomes `^:private` (I2).
  - `:16-38`, `:179-183` and `:239-269` are deleted, and with them the `store` require (`:14`).
- `laser-show.input.events`: `:pitch-bend` leaves `:15`, and `:172-185` is deleted (★2).
- `laser-show.state.domains`: `:568-569` and `:579-582` are deleted.
- `laser-show.input.store`: unchanged.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| The mapper's dispatch and `:press-matters?` (NEW) | A closure in `[:global-handlers ::mapper]` of the router's atom (`router.clj:45`) | `mapper/start!`; `stop!` removes it | no |
| `*dispatch-fn` (`input_mapper.clj:23`) | deleted | — | — |
| `!continuous-values` (`input/store.clj:7-8`) | A runtime atom, unchanged | The mapper's shell on the input's thread, never the event agent | no |
| `[:trigger-runtime :held-inputs]`, `:active-triggers`, `:last-input-time` (`state/domains.clj:105-114`) | Session state | After P2, only a bound press of a non-quiet action (`update-runtime`). 05 QW5 deletes them | no |
| `!error-log` (NEW, `input/router.clj`): `{handler-id {:at ms :suppressed n}}` | A runtime atom | `router/dispatch!`'s catch, on the input's thread, on a throw only | no |
| `[:backend :input :midi :note-mappings]`, `:cc-mappings`, `[:backend :input :router]`, `:values` | Unsaved defaults | nobody: deleted in P3 | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:trigger/input` `{:input-event e}` (no `:time` after P1) | yes, `triggers.clj:337` | Only the mapper (`input_mapper.clj:107-110`, then `map-input`) | yes |
| `:vibe/release-all` `{:input-time t}` | yes, `events/handlers/vibes.clj:231` | The mapper on MIDI CC 120 and 123 (`:88`); also `triggers.clj:322`, `vibes.clj:88` | yes |
| `:trigger/retire` `{:source :midi}` | yes, `triggers.clj:339` | The mapper (`:89`); `events/handlers/input.clj:92`, `:164`, `:189`, `:217`, `:222`, `:233` | yes |

There is no new event or effect key. A store write isn't an effect: the shell writes the store on the input's thread, as today, so a fader never visits the event agent (AGENTS.md § State).

## 7. Data examples and invariants

### 7.1 `map-input`

`ti` is `{:event/type :trigger/input :input-event <input>}`. Until P1's last commit, it also carries `:time (:timestamp <input>)`. The `press-matters?` column is P2's; until P2 every press counts as true. HIT's key is note 36 on channel 0. Fader 1's binding is `[:config :input :macro-map] {[:midi 0 1] :slider-1}`.

| # | Input, as its library delivers it | `press-matters?` | `:store-writes` | `:events` |
|---|---|---|---|---|
| 1 | MIDI CC 1, ch 0, value 64 (fader 1's): `{:type :control-change :source :midi :channel 0 :control 1 :value 0.5039 :timestamp 1000}` | not called | `[[[:midi 0 1] 0.5039]]` | `[]` |
| 2 | MIDI CC 2, ch 0, value 64, bound to nothing | not called | `[[[:midi 0 2] 0.5039]]` | `[]` |
| 3 | Note on 36, velocity 100: `{:type :note-on :source :midi :channel 0 :note 36 :velocity 0.7874 :timestamp 1000}` | true | `[]` | `[ti]`, then `:vibe/press :role :hit :input-time 1000` |
| 4 | Its note off, `:timestamp 1400` | not called | `[]` | `[ti]`, then `:vibe/release :role :hit :input-time 1400` |
| 5 | Note on 37, with no binding and no activation | false | `[]` | `[]` (before P2: `[ti]`, and three bookkeeping writes) |
| 6 | OSC `/w/push1 1.0`, unmapped: `{:type :trigger :source :osc :id "/w/push1" :state :pressed :path "/w/push1" :value 1.0 …}` | per binding | `[[[:osc "/w/push1"] 1.0]]` | `[ti]` when true, `[]` when false |
| 7 | OSC `/w/go` with no arguments: a press, then a release without `:value`, at one timestamp (`input/osc.clj:77-88`) | press: per binding | press: `[[[:osc "/w/go"] 1.0]]`; release: `[]` | press: `[ti]` or `[]`; release: `[ti]` |
| 8 | OSC `/w/x 1000` (an int, unmapped; `:value 7.874`) | per binding | `[[[:osc "/w/x"] 1.0]]`, clamped | as row 6 |
| 9 | OSC `/fader1 0.5` under the default mappings: `{:type :control-change :source :osc :channel 0 :control 1 :value 0.5 :path "/fader1" …}` | not called | `[[[:osc "/fader1"] 0.5] [[:osc 0 1] 0.5]]` | `[]` |
| 10 | Gamepad 0's left stick to 0.8: `{:type :control-change :source :gamepad :channel 0 :control :left-x :value 0.8 …}` | not called | `[[[:gamepad 0 :left-x] 0.8]]` | `[]` |
| 11 | All Notes Off: MIDI CC 123, ch 0, value 0, `:timestamp 2000` (CC 120 on any channel does the same) | not called | `[[[:midi 0 123] 0.0]]` | `[{:event/type :vibe/release-all :input-time 2000} {:event/type :trigger/retire :source :midi}]` |
| 12 | Row 6's press marked `:learn-only?` (a learn waits) | not called | `[[[:osc "/w/push1"] 1.0]]` | `[]` |
| 13 | A program change | not called | `[]` | `[]` |

### 7.2 `press-matters?` and the handler (P2)

Key `k` is `{:source :midi :channel 0 :note 60}`.

| State | Input on k | `press-matters?` | `handle-input` after P2 |
|---|---|---|---|
| k bound to `{:type :trigger-cue :target [0 0] :behavior :momentary}` | note on | true | `:grid/activate-cell` A1, as today |
| nothing bound, no activation | note on | false | `{}` (today: three bookkeeping writes) |
| nothing bound; activation `{:type :vibe :role :hit}`, kept by a Clear (`events/handlers/vibes.clj:91-106`), and the watchdog has let go of HIT | note on | true | The stale activation goes and nothing plays, as today |
| the same, but an input still holds HIT | note on | true | `{}`, a repeat, as today |
| nothing bound, no activation | note off | not asked: a release always queues | `{}` (today: bookkeeping if `:held-inputs` has k) |
| a `[:triggers :definitions]` entry matches | its press | true | its action, as today |

### 7.3 Counts and the tap (P2)

| 1,000 messages from an unbound `/xy/accel`, with floats in (0, 1] | Dispatches | Commits |
|---|---|---|
| At `70b87435` (probe C2) | 1,000 | 1,000 |
| After P2 | 0 | 0 |
| After P2, plus one `/xy/accel 0.0` | 1 (its release) | 0 |

The OSC listener dispatches a tap's press and its release back to back (`input/osc.clj:156-161`), before the event thread runs the press. Take `/w/go` bound to A1, While held: the press queues because it has a binding, and the release queues because every release does. A1 goes on, then off, as today. If the release were checked for an activation instead, it would find none yet and be dropped, and A1 would stay on for good. Latency on the event thread is *unverified*. `map-input` adds a small result map per input on the input's thread, never on the render or output threads: *unverified*.

### 7.4 Router error log (P3)

| Monotonic ms | Throw | Logged (ERROR, with the stack) | `!error-log` after |
|---|---|---|---|
| 1000 | `::mapper`, on a `:note-on` from `:midi` | "Input handler :laser-show.input.mapper/mapper failed on :note-on from :midi" | `{::mapper {:at 1000 :suppressed 0}}` |
| 1400 | `::mapper` | nothing | `:suppressed 1` |
| 1500 | `:other` | its own line | gains `:other` |
| 2000 | `::mapper` | the same line, with "(1 more since)" | `{:at 2000 :suppressed 0}` |
| any, after `disable-error-logging!` (`router.clj:220-223`) | any | nothing | unchanged |

### 7.5 Invariants

- **I-1.** A control change gives no event unless it is MIDI CC 120 or 123. Faders never go through the event agent.
- **I-2.** `map-input` asks `press-matters?` only for a press (note on, trigger) that isn't `:learn-only?`. A control change never reads app state.
- **I-3.** A bound input gives today's events, in today's order. The only difference is `:time`, which the pipeline replaces. Every release gives exactly one `:trigger/input`.
- **I-4.** `:store-writes` names exactly `(input-events/store-keys event)`. The shell writes them before it dispatches anything.
- **I-5.** If `(press-matters? s e)` is false, then `(handle-input {:state s :input-event e})` is `{}`.
- **I-6.** A learn's binding is in state before its slot lets presses through unmarked: `:state` runs before `:input/sync-learn` (`events/core.clj:1047-1067`). So no press after a learn is dropped. That closes the race 05 QW4 noted.
- **I-7.** The router logs at most one line per handler per 1,000 ms. A throw still never stops the other handlers.

## 8. Tests (named test vars + fixtures)

**P1**
1. **The pin**, committed first and green on `70b87435`'s code: NEW `laser-show.events.handlers.input-mapper-test/mapper-sends-todays-events-test`. The §7.1 rows (row 5 as today, `[ti]`), each built by its library (`fixtures/control-change`, `note-on`, `note-off`, `osc-msg` through `osc/osc-msg->events`; `gamepad/diff-controller-states`), go through `router/dispatch!` to the mapper on a capturing dispatch, over `(domains/build-initial-state)` with HIT's binding. It asserts the captured events exactly, and `store/get-all-continuous-values` (`input/store.clj:25-29`), per row. Its fixture clears the router, the store and the learn slot afterwards.
2. NEW `…/map-input-table-test`: `map-input` on the same rows, with `(constantly true)` and `(constantly false)`; no router, no store, no app state.
3. **The move:** the namespace becomes `laser-show.input.mapper-test` (`test/laser_show/input/mapper_test.clj`). NEW `…/start-needs-a-dispatch-test`: `(mapper/start! {})` throws and registers nothing (`router/list-handlers`, `router.clj:275-280`). The wiring in §10's files changes to `start!`, `stop!` and `app/start-input-mapper!`.
4. **`:time`:** the pin and `:46` expect no `:time`.

On each commit:
- Unit: `laser-show.events.trigger-walk-test` at default seeds (its invariants, steps, seeds and counts don't change, only its wiring at `:60`, `:226-227`, `:231-232`); `laser-show.events.handlers.triggers-test`, with the trigger table's pin `trigger-actions-send-only-performer-events-test`; `gamepad-test`, `osc-test`, `show-clock-test`, `laser-show.events.handlers.input-test`, `router-test`, `laser-show.docs-test`; `laser-show.events.routing-contract-test`, which reads every `src/` file (`:65-73`), so the moved event literals stay checked; kondo on `src test`, clean without the exemption.
- Headless UI tests whose fixtures changed: `perform-test/a-learned-note-plays-through-the-mapper-test`, `keyboard-trigger-test`, `vibes-test/learn-all-binds-five-roles-in-order-test`, `zones-test/map-pad-learns-a-note-test`, `zone-patterns-test/pattern-pad-learns-a-note-test`, `addons-settings-test/start-loads-addons-before-the-scan-test`.

**P2**
1. NEW `laser-show.input.mapper-test/an-unbound-osc-fader-commits-and-queues-nothing-test`, committed first: on P1's tree it is red, with 1,000 dispatches and 1,000 commits. Nothing is bound; the mapper runs with the app's predicate and a dispatch that counts each event and runs it through `events/event-handler`; a watch on the context atom counts commits. It asserts §7.3's rows, and that the store holds the last value.
2. NEW `…/a-taps-release-queues-before-its-press-is-handled-test`: §7.3's tap, with the dispatch captured but not run. Both events are queued; run in order, A1 goes on, then off.
3. NEW `laser-show.events.handlers.triggers-test/an-unbound-input-commits-nothing-test`: rows 2 and 5 of §7.2.
4. NEW `…/a-press-the-mapper-drops-is-one-the-handler-ignores-test`: I-5, over every row of §7.2 and the states of `bound-agrees-with-handle-input-test` (`:37-53`).
5. Changed: `triggers-test/trigger-release-removes-held-input` (`:55-63`; the review's `:52-60`) loses its premise, an unbound key in `:held-inputs`, so it expects `{}` and becomes `a-release-with-no-activation-commits-nothing-test`. `mapper-test`'s `with-macro-map` (`input_mapper_test.clj:114-131`) passes the app's predicate, so `cc-reads-no-app-state-test` pins I-2.
6. Unchanged: the walk (also by hand with `TRIGGER_FUZZ_SEEDS=200` before merging), the trigger table's pin (`triggers_test.clj:845-870`), `legacy-cue-trigger-dispatches-grid-event` (`:21-35`), the All Notes Off tests (`input_mapper_test.clj:247-347`); UI: `keyboard-trigger-test` and the `perform-test` var above.

**P3**
- NEW `laser-show.input.router-test/a-failing-handler-is-logged-once-a-second-test`: §7.4's rows, with `log-test/with-log` and `with-redefs-fn {#'router/now-ms …}`.
- Deleted with what they test: `router-test/dispatch-many-test`, `on-note-test`, `on-control-test`, `on-trigger-test`, `on-any-test`; `store-test/router-store-integration-test`; under ★2, `events-test/normalized-to-midi-test`, `scale-value-test`, `unscale-value-test`.
- Changed: `keyboard_trigger_test.clj:43` calls `router/register-handler! ::key-edges {:source :keyboard} …` (`router.clj:59-70`), which is what `on-any!` did (`:264-269`).
- Unchanged: `router-test/handler-error-test` (`:225-231`), `input-test`'s learn-slot tests (`router/list-handlers` at `input_test.clj:970`), `persistent-test`, `history-test`, kondo on `src test`.

## 9. Out of scope / alternatives considered

**Replace or refactor (rule 12): refactor, then move.** P1 extracts `map-input` in place, behind a pin that passes on the old code first. The move then replaces the namespace whole, which rule 12 allows: (a) its seam is the four calls and three requires listed in §1 and §4; (b) the pin and the 14 existing tests pass on the old code (*Ran*); (c) it touches no saved file.

**Alternatives:**
- *Keep the mapper under `handlers/`, with its exemption:* it isn't a handler. It writes a runtime atom on device threads.
- *A mapper that requires `state.core` and the trigger handler:* passing the predicate to `start!` keeps the mapper off both, and lets tests choose it.
- *Releases checked for an activation:* this loses a tap's release (§7.3).
- *A mapper-local set of the presses it queued:* this is safe against the tap race, but it is a second record of activations, which retires, New, Open and learns would all have to keep in step. A release costs only one `{}` event.
- *`:time` renamed `:input-time`* (2026-11-07 02 Q5): handlers already read `:input-time` from `[:input-event :timestamp]`.
- *`store-keys` stays in the mapper:* a pure handler (`input.clj:594`) would then require the router's listener.
- *The walk passes the app's predicate over its world's state:* that is a change to the walk, left for later. P2's examples pin the predicate.

**Out of scope:**
- **05 QW5.** It covers the write-only trigger runtime, `[:triggers :definitions]`, `handle-fire`, and `subs.clj:2159-2167` (plan 11's). It lands after P2. P2 already drops the `:267` branch, and `press-matters?` loses its definitions lookup together with `definition-action`.
- **Plan 08's files.** QW6 steps 4–5, step 3's `link/connected?`, and `input/midi.clj:233-243`'s unread `initial-state` are all in plan 08's files.
- **05 M1** (item 1.7) lands separately, in `input/osc.clj` and `input/learn.clj:55-78`. P1 makes it easier: its invariant "every numeric message still writes `[:osc path]`" becomes a row of `map-input-table-test`, and a level that no longer presses can reach the store as an OSC control change with a `:path` and no `:control`, which `store-keys` already covers (`input_mapper.clj:46`), with no mapper change.
- **05 L2** (item 2.6): the mapper copies `:timestamp`, so L2 changes nothing here.
- ~~**The router's event log, enable/disable and `list-handlers`** (an API only tests use) stay.~~ Reversed by the owner: deleted by consolidation D1 (`510af989`).

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `tech-debt/03-mapper` | The mapper (it moves); `store-keys`; `learn.clj:21,67,74`; `input.clj:21,594`; `triggers.clj:20,301`; `app.clj:33,261,287,377` and `start-input-mapper!`; `.clj-kondo/config.edn:65-67`; AGENTS.md's `input/` row; the mapper wiring in 11 test files | §8 P1 | — |
| P2 | `tech-debt/03-unbound` | `triggers.clj` (`handle-input`, `press-matters?`); `start!`'s option; `start-input-mapper!` | §8 P2 | P1 |
| P3 | `tech-debt/03-tidy` | `input/router.clj`; `input/events.clj:7-15,172-185`; `state/domains.clj:568-569,579-582`; their tests | §8 P3 | none. For `domains.clj`, after performance-recording/q2 |

The 11 test files are the moved mapper test and these ten: `test/laser_show/input/gamepad_test.clj:3,50-51,62,108-109,113`; `osc_test.clj:3,16,61-62,70-71,81-82`; `test/laser_show/services/show_clock_test.clj:19,853-854,861-862`; `test/laser_show/events/trigger_walk_test.clj:60,226-227,231-232`; and in `test/laser_show/ui_test/`, `perform_test.clj:34-44`, `vibes_test.clj:27-37`, `zones_test.clj:393-403`, `zone_patterns_test.clj:280-290`, `keyboard_trigger_test.clj:36-54` and `addons_settings_test.clj:22,259,265` (which redefines `mapper/start!` instead).

**Seams with sibling plans:**
- **04** owns `events/core.clj`'s dispatch global and `app.clj:258`, `:392`, `:453`. P1 deletes `:261`, in the same `let` (`:255-261`) as `:258`: whichever merges second takes a one-line conflict at most. `start-input-mapper!` passes `events/dispatch!`; if 04 replaces that, 04 changes the one line.
- **02** owns the kondo handlers group and `triggers.clj`'s logging sites (`:180`, `:183`). P1's edit removes a lookahead that names a namespace that is gone; if 02 rewrote that entry first, it simply loses `(?!input-mapper$)`. P2's hunk (`:248-279`) is clear of 02's.
- **08** owns the device namespaces. P1 edits only the mapper wiring in `osc_test` and `gamepad_test`. Whichever lands second rebases those lines.
- **09** owns test hygiene. The five `with-input-mapper` copies stay copies; folding them into one fixture is 09's.
- **10:** P1 doesn't edit the routing contract test.
- **11:** P1 doesn't touch QW5's subs.

**Seams with in-flight and proposed work:**
- **performance-recording/q2** edits `state/domains.clj` in hunks at `:47-54`, `:68-75` and `:224-231`. P3's hunks don't overlap them. Its later replay phase adds fader tests to `show_clock_test.clj` through `with-faders` (`:837-864`), whose mapper lines P1 changes.
- **controls-map** (`ux-review/analysis`, proposed) starts an `input.monitor` router handler beside the mapper in `app/start!` and in UI fixtures. It can follow `start-input-mapper!`'s shape, and P3's log names that handler when it throws. Its edits to `learn.clj` and `input.clj` are on other lines.
- **dark-means-dark** (proposed) adds NEW `dark-controls-input-mapper`, a copy of the old fixture. If it lands after P1, it calls `app/start-input-mapper!`.

**Old citations left as they are:** the parked plugins plan cites the old path (`plans/2026-11-24-plugins/00-overview.md@5257d6b5:49`, `:175`, `:209`; `01-plugin-api.md:170`; `02-phases.md:107`), and `plans/2026-11-19-zones/probes/vibe_probes_test.clj@e842569c:43`, `:256-269` calls the old API, but no classpath includes `plans/` (`deps.edn:1`, `:77`).

## As built

Nothing yet.
