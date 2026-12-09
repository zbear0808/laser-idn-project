# Pure handlers: time, ids and the machine come in, and the ban says so

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** `performance-recording/Q1`, `performance-recording/T1`, `performance-recording/Q2`, `cdj-follow-gaps/G1`, `tech-debt/10` (P7 only; P1–P6 need none)   **Supersedes:** none   **Related findings:** audit E4, E5, E10, E13; 02 #17 and Q7 (part of item 3.10); 06 #11 and Q6 step 1 (part of item 3.9); 02 Q5 (item 3.2, seam); 05 L2 with 02 M6 (item 2.6, decision 21, seam); 02 #10 (fixed by item 1.2, `18c28d9e`)

## Start here

- **Recount (2026-12-08, `plans/2026-12-08-test-pyramid-review/05-impure-app-src.md@af27a45b` F1, F2, `verify-c.md`).** At `8045f8f9`: 21 callers of `h/current-time-ms` (§ 1 counted 14); 28 `random-uuid` lines under `events/` (27); five walks and one property test redefine `random-uuid` (9 `counting-uuids` sites). P4 misses 13 sites in `timeline/` (`recording.clj`, 10; `replay.clj:425`, `:477`; `playback.clj:108`) and `state/recent_file.clj:79`; `persistent.clj`'s are now `:253` and `:435`. No test touches the two debug toggles, so P3 adds their first tests. Re-check § 1's lines at HEAD before P1.
- **Status.** Nothing is built yet. Next are your answers in § Decisions ("all ★" is a complete answer), then P1.
- **Tier 1, by the path rules** (the planning guide's "How much plan"). No step touches any of tier 2's five kinds of path: a saved file's mapping or shape, a wire format, an outside API, the driver lifecycle, or a safety-stage file. New ids keep `random-uuid`'s shape, so shows and rigs read and write as before. The plan uses the full template only because it spans seven phases and about 30 files.
- **What it builds:** 02 Q7 (Help's debug actions become effects) and 06 Q6 step 1 (the `resolve`/`require` ban).
- **What it leaves to other items:** item 3.2 (02 Q5) keeps its three press log lines and `logback.xml`. Item 2.6 (decision 21) keeps the base of `:time`, which after P1 lives in one fn, `co-effect-time`.
- **Read first:** § 1's inventory, then `events/core.clj:1003-1045` (the pipeline) and `:1101-1106` (the co-effects).

## 1. Current behaviour (file:line)

Everything below is *Read* at `70b87435`, except where it is marked *Ran*. The table after this list gives every site's file and line.

- **Pipeline.** cljfx's `wrap-co-effects` assocs each co-effect into every event, overwriting what the event carried (cljfx 1.10.6 `event_handler.clj`). The app passes `events/co-effects` (`app.clj:130`): `:state`, plus `:time` = `System/currentTimeMillis` (`co-effect-time`, `events/core.clj:132-135`, `:1101-1106`). Every follow-up gets its own co-effects, through `run-inline` → `event-handler` (`:200-212`, `:1266-1271`). Tests and walks call `handle-event-pipeline` (`:1003-1045`) or a domain `handle` directly, often without `:time`.
- **Time.** `h/current-time-ms` returns `:time`, else the wall clock (`helpers.clj:12-19`). It has 14 callers, `vibes/engine.clj:526` among them. History reads the clock itself when `:time` is missing (`history.clj:114`, `:489`). Save As's default name reads the date (`persistent/get-default-project-filename`, `persistent.clj:488-499`).
- **Ids.** No co-effect gives ids, so every id maker calls `random-uuid`: 23 calls in handler files, 3 in helpers, the learn ids (`core.clj:988-991`), and 10 in the pure code handlers call.
  - Those 10 are `animation/chains.clj:232`, `:254` and `:266`, `animation/cue_chains.clj:54`, `routing/zone_maps.clj:219`, `persistent.clj:297` (`begin-document`, which is why `prepare-open` is "Pure, but for…") and `timeline/model.clj:63`, `:420`, `:686` and `:693`.
  - `performance-recording/build` adds four more in `timeline/model.clj`.
  - Ids are already deterministic in three places. Safety questions use a serial in state (`safety_guard.clj:99-100`, `:329`). The gesture id is made on the FX thread and carried by its press (`views/components/gesture.clj:63-75`). Model ops take ids as arguments (`activate-cue`'s run, `:clip-id`, `rekordbox.apply`'s `:new-key-fn`).
- **The machine.** `"user.home"` is read in `addons.clj:33` and `rekordbox_import.clj:102`. In `menu.clj:195` and `:327` the read is a dead `or` branch: `persistent/default-projects-dir` is never nil (`persistent.clj:28-30`). Help's toggles flip globals, and the IDN one reads its global back (`menu.clj:578-597`, `:581`). Save State Debug calls `require` and `resolve`, and writes a file (`:612-619`). Play resets a debug atom (`timing.clj:82`).
- **The ban.** The `handlers` group (`config.edn:65-67`) bans I/O and atom vars (`:83-96`). It leaves out `helpers.clj` and the router, and it bans no clock, environment, random source, dynamic load or debug namespace. No handler calls `rand`, `rand-int`, `rand-nth`, `shuffle`, `System/nanoTime`, `System/getenv` or `UUID/randomUUID`. The vibe engine already seeds its shuffle bag from the event's time (`vibes/engine.clj:305`).
- **Logs.** There are 77 `log/` calls in `events/handlers/` (*Ran*): 26 INFO, 28 DEBUG, 8 TRACE, 11 WARN and 4 ERROR. 35 of them restate their own event, such as "File > Open". All of them print in the app, because `laser-show` ships at DEBUG (`logback.xml:16-17`).
- **Walks.** The history, transport and trigger walks replace `random-uuid` globally with `walk/counting-uuids` (`test_support/walk.clj:25-32`; `history_walk_test.clj:421`, `transport_walk_test.clj:465`, `trigger_walk_test.clj:246`), and each step passes `:time`. The vibe walk's invariant 11 compares only an event's own effects, because "Stop's restart request has a random id" (`engine_fuzz_test.clj:141-146`, `:791-792`; the id is made at `timing.clj:38`).

### Every site, by file (phase in brackets; paths under `src/laser_show/events/`)

| File | Time | Ids | Machine, globals | Logs |
|---|---|---|---|---|
| `helpers.clj` | `:19` fallback [P1] | `:31`, `:84`, `:115`; `parked` `:130-136` [P2] | – | – |
| `core.clj` (co-effects) | `:132-135`, the one read (stays) | `:991` [P2] | the chooser `:818-837` [P3] | – |
| `handlers/history.clj` | `:114`, `:489` [P1]; `:67` and `:100` read `:time` with no fallback (they stay) | – | – | `:143`, `:196`, `:210`, `:374` [P7c] |
| `handlers/grid.clj` | `:174` | `:50` [P2] | – | `:29`, `:107` (item 3.2's) |
| `handlers/list.clj`, `effects.clj`, `files.clj` | `list.clj:262`, `:283`; `effects.clj:68`; `files.clj:20` | – | – | `list.clj:350` keep |
| `handlers/vibes.clj` | `:106`, `:119`, `:133`, `:194` | – | – | – |
| `handlers/step_grid.clj` | `:365`; `:305` reads `:time` | `:255` [P2] | – | – |
| `handlers/timing.clj` | `:63` | `:38` [P2] | `:82` [P3] | `:435` [P5] |
| `handlers/projector.clj` | `:367` (an id made from the time) | `:48`, `:54`, `:123`, `:260`, `:341` [P2] | – | `:254`, `:269`, `:283`, `:285` [P5] |
| `handlers/input.clj` | `:575` | `:53` [P2] | – | – |
| `handlers/shows.clj` | – | `:50`, `:84`, `:98`, `:152`, `:472`, `:745` [P2] | – | `:808` keep |
| `handlers/rekordbox_import.clj` | – | `:66`, `:279` [P2] | `:102` [P3] | – |
| `handlers/addons.clj` | – | – | `:33` [P3] | – |
| `handlers/menu.clj` | `:333`, via persistent [P3] | via `prepare-open` [P4] | `:195`, `:327`, `:578-597`, `:612-619` [P3] | 33 [P3, P5] |
| `handlers/timeline.clj` | – | `:285`, `:334`, `:412`, `:418`, `:450` [P7a, after performance-recording Q1, T1 and Q2 merge] | – | `:169`, `:740` keep |
| `handlers/djlink.clj` | – | `:127` [P7b, after cdj-follow-gaps G1 merges, because G1 edits this `sync-connection`] | – | – |
| `handlers/ui.clj` | – | the co-effect keys, `:83-90` [P2] | – | 7 [P5] |
| `handlers/cue_chain.clj`, `modulator.clj`, `keyframe.clj`, `chain/core.clj`, `chain/params.clj`, `triggers.clj` | – | – | – | 20 [P5]; `keyframe.clj:217` is item 3.2's |
| `handlers/input_mapper.clj` | `:110`, a dead `:time` | – | – | `:111`, `:120`: tech-debt/03's file |
| `safety_guard.clj` (ask first) | – | none: its ids are a serial | – | – |
| `show_lock.clj`, `handlers.clj` | – | via `h/show-notice` (`show_lock.clj:226`) | – | `handlers.clj:92` keep |

| Lead | Verdict | How |
|---|---|---|
| E4 | Confirmed, with 14 callers. `core.clj:132-135` is the co-effect itself, not a fallback | Read |
| E5 | Confirmed at `addons.clj:33` and `rekordbox_import.clj:102`. `menu.clj:195` and `:327` are dead branches. Of the five chooser maps, only Open and Save As share anything (the zip filter and the folder) | Read |
| E10 | Confirmed: 23 in handler files (the lead misses `grid.clj:50`), 3 in helpers, 1 in core, and 10 in the pure code handlers call (14 on `performance-recording/build`) | Read |
| E13 | Confirmed: 77 | Ran |
| 02 #17, 06 #11 | Confirmed. The IDN toggle also reads the global (`menu.clj:581`), and `:616-617` is the only dynamic load | Read |
| The bans | Each proposed form fires in a handlers-group namespace. The ns form's `:require` doesn't trip `clojure.core/require`. The widened pattern takes `helpers` and the router but not `input-mapper`. A per-namespace entry can exempt one var. `(java.util.Date.)` can't be banned this way | Ran (kondo, scratch files) |

## 2. Root cause

- **The clock fallback.** The co-effects exist, but `h/current-time-ms` grew a fallback so that a handler called without them still runs, and history copied it. A missing `:time` stays hidden, and each reader reads the clock again.
- **No id co-effect.** No co-effect gives ids, so every id maker calls `random-uuid`, and tests replace it globally.
- **Debug work in handlers.** The reloads have an effect (`:dev/reload`, `core.clj:756-768`), but the debug toggles and the state dump don't, so their handlers do the work themselves.
- **A narrow ban.** The ban names I/O vars only. It says nothing about the clock, the environment, randomness, `resolve` or the debug namespaces, and nothing says what a handler logs.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `co-effect-time`, `co-effects` (`core.clj:132-135`, `:1101-1106`) | Stays the one clock read. `:id-seed` joins it, and the pure pipeline's defaults call the same fns |
| `with-fresh-learn-id` (`core.clj:993-1001`), `turn-type` (`:193-198`) | Precedents: a pipeline step that gives an event an id, and per-turn context on the event thread |
| `walk/counting-uuids` (`test_support/walk.clj:25-32`) | The walks stay deterministic with no edit: it now stubs one seed per event |
| `h/current-time-ms` (`helpers.clj:12-19`) | Keeps its name and its 14 callers |
| `make-chooser` (`core.clj:818-837`) | Already drops a folder that doesn't exist; it gains a home default |
| `persistent/get-default-project-filename` (`persistent.clj:488-499`) | Called by the chooser effect instead of the handler |
| `effect-dev-reload` (`core.clj:756-768`); `reload-handlers-return-effects-only-test` (`menu_system_handlers_test.clj:469`) | The shape of the debug effects (do it, log it) and of their handlers' test |
| `ze/*` (`zone_effects.clj:16-23`), `dev-config/set-idn-stream-logging!` (`dev_config.clj:30-38`), `state/save-state-debug!` (`state/core.clj:361`) | What the new effects call |
| `[:debug :zone-routing-debug?]`, read from state (`menu.clj:591`) | The IDN toggle reads its own flag the same way |

## 4. Changes per namespace

**P1 · one clock** (`tech-debt/02-time`)
- `h/current-time-ms` (`helpers.clj:12-19`) returns `:time`, and throws an `ex-info` naming the event type when there is none. `history.clj:114` and `:489` call it; they are the only `history.clj` lines this plan touches.
- NEW private `with-co-effects` is the outermost step of `handle-event-pipeline` (`core.clj:1032-1045`). It gives an event that has no `:time` one `(co-effect-time)`. The docstrings change to match.

**P2 · ids from a seed** (`tech-debt/02-ids`)
- NEW `laser-show.common.ids`:
  - `new-id []` returns the next id from the source bound for the event being handled, else `(random-uuid)`.
  - `with-seed [seed f]` calls `(f)` with a source bound whose k-th id is a pure function of the seed and k.
  - It lives in `common/` so the pure dirs, which can't require events code, can call it too.
- `core.clj`: NEW `co-effect-id-seed` (one `random-uuid` per event) joins `co-effects`. `with-co-effects` adds `:id-seed` when it is absent and runs the pipeline inside `ids/with-seed`. `new-learn-id` (`:991`) calls `ids/new-id`, and the docstring at `:20` follows.
- `helpers.clj`: `:31`, `:84` and `:115` call `ids/new-id`. NEW `co-effect-keys` `#{:state :time :id-seed}` is the one list of co-effects: `parked` (`:136`) strips them, and `not-dialog-fields` in `ui.clj` (`:83-90`) includes them.
- The 17 handler-file sites marked [P2] in § 1 change one token, `(random-uuid)` → `(ids/new-id)`. One docstring line in tech-debt/10's file (`handlers.clj:41`) lists the co-effects.

**P3 · the machine and globals become effects** (`tech-debt/02-machine`)
- The effects, in `core.clj` or wherever tech-debt/04 has moved them:
  - `make-chooser` starts in `user.home` when the request names no folder, and still drops a folder that doesn't exist.
  - `:initial-file-name :dated-project` becomes `get-default-project-filename`'s name as the dialog opens.
  - NEW `:debug/idn-stream-logging` (boolean), `:debug/zone-routing` (`:on`, `:off` or `:new-session`) and `:dev/save-state` (`true`). Each logs what it did, and each is registered in `effects` (`:1214-1264`).
- `addons.clj:31-36` and `rekordbox_import.clj:100-104` drop `:initial-directory`.
- `menu.clj`:
  - The dead `or` branches (`:194-195`, `:326-327`) go. NEW private `project-filters` holds the filter Open and Save As share, and Save As with no file asks for `:dated-project` (`:331-333`).
  - The toggles (`:578-597`) flip their flag in state and return their effect. Save State Debug (`:612-619`) returns `{:dev/save-state true}`. The `dev-config` and `zone-effects` requires go.
- Play (`timing.clj:78-83`) returns `:debug/zone-routing :new-session`, and the require at `:24` goes.

**P4 · the pure code's ids** (`tech-debt/02-pure-ids`)
- One token each: `animation/chains.clj:232`, `:254`, `:266`; `animation/cue_chains.clj:54`; `routing/zone_maps.clj:219`; `state/persistent.clj:297`. That last one is outside `persistent-state-mapping`, and `[:project :document-id]` is never saved (`state/domains.clj:280-281`).
- Update the docstrings at `persistent.clj:291-295` and `menu.clj:232-233`.
- Take a contact sheet (`laser-show.test-support.contact-sheet`) before and after. No id reaches a frame, so the frames must match.

**P5 · logs** (`tech-debt/02-logs`)
- **The rule.** A handler logs only what its event and effects don't already say: a problem (WARN or ERROR), a change to the show's file or one from outside (INFO), or a fact for debugging (DEBUG). It never restates its own event.
- **Requires.** A file left with no log call drops its `clojure.tools.logging` require: `cue_chain.clj`, `chain/params.clj`, `timing.clj:31`.

| What | Lines |
|---|---|
| Delete (35) | `cue_chain.clj:65`, `:273`; `modulator.clj:146`, `:231`, `:245`, `:275`, `:289`; `chain/params.clj:190`; `chain/core.clj:24`, `:29`; `keyframe.clj:524`; `ui.clj:55`, `:198`, `:211`, `:219`, `:225`; `timing.clj:435`; `menu.clj:191`, `:322`, `:387`, `:458`, `:464`, `:481`, `:487`, `:503`, `:509`, `:523`, `:529`, `:540`, `:548`, `:569`, `:575`, `:603`, `:609`, `:615` |
| Move into P3's effects (3) | `menu.clj:584`, `:596`, `:618` |
| INFO → DEBUG (3) | `projector.clj:254`, `:283`; `menu.clj:105` |
| Keep (27) | WARN/ERROR: `list.clj:350`, `projector.clj:285`, `modulator.clj:298`, `shows.clj:808`, `keyframe.clj:608`, `ui.clj:53`, `:120`, `chain/core.clj:75`, `timeline.clj:169`, `:740`, `menu.clj:268`, `:279`, `:299`, `:314`. DEBUG: `triggers.clj:180`, `:183`, `modulator.clj:308`, `keyframe.clj:618`, `chain/core.clj:89`. INFO: `menu.clj:178`, `:210`, `:263`, `:270`, `:293`, `:356`, `:389`, `projector.clj:269` |
| Elsewhere (9) | Item 3.2: `grid.clj:29`, `:107`, `keyframe.clj:217`. P7c: `history.clj:143` (→ DEBUG), `:196`, `:210`, `:374`. tech-debt/03: `input_mapper.clj:111`, `:120` |

**P6 · the ban** (`tech-debt/02-ban`)
- The group pattern (`config.edn:65-67`) becomes `^laser-show\.events\.(helpers|safety-guard|show-lock|handlers(\.(?!input-mapper$).+)?)$`.
- Its `:config-in-ns` entry (`:83-96`) gains the errors below. Each message names the replacement.
- Red first: a scratch file with one call of each banned form fails with each message, as § 1's probe did. Then the file is deleted.
- Until P7a and P7b land, a one-namespace entry turns `random-uuid` off for `…handlers.timeline` and for `…handlers.djlink`, with a comment that names P7.

| Banned | The message points to |
|---|---|
| `random-uuid`, `java.util.UUID/randomUUID` | `(ids/new-id)` |
| `System/currentTimeMillis`, `System/nanoTime`, `java.time.Instant/now`, `java.time.LocalDateTime/now` | the event's `:time` |
| `System/getProperty`, `System/getenv` | an effect, which reads the machine |
| `resolve`, `requiring-resolve`, `require` | the ns form, or an effect such as `:dev/reload` |
| `rand`, `rand-int`, `rand-nth`, `shuffle`, `random-sample` | a seed from the event, as `vibes/engine.clj:305` does |
| the namespaces `laser-show.dev-config`, `laser-show.routing.zone-effects`, `app-state` | `:debug/*` or `:dev/save-state` |

**P7 · after the in-flight work.** Each branch removes its exemption once its site is done:
- P7a (`tech-debt/02-late-timeline`): `timeline.clj`'s 5 sites and `timeline/model.clj`'s 8.
- P7b (`tech-debt/02-late-djlink`): `djlink.clj:127`.
- P7c (`tech-debt/02-late-history`): `history.clj:143` to DEBUG.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:id-seed` (NEW) | the event only; `h/parked` and `not-dialog-fields` keep it out of app state | cljfx's co-effects, or `with-co-effects` when absent | no |
| the id source (NEW) | a binding on the thread handling the event, for that one event | `with-co-effects` | no |
| `[:debug :idn-stream-logging?]`, `[:debug :zone-routing-debug?]` | app state, session only (undeclared, see 02 M8); read by `title_bar.clj:190-191` (`fx/sub-val`) | Help's handlers (`menu.clj:578-597`) | no |
| the IDN flag (`dev_config.clj:22`), the routing-debug atoms (`zone_effects.clj:13-14`) | runtime atoms | only the NEW `:debug/*` effects | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:help/toggle-idn-stream-logging`, `:help/toggle-zone-routing-debug` | yes | `title_bar.clj:210`, `:215` | becomes pure: `:state` plus its `:debug/*` effect |
| `:help/save-state-debug` | yes | `title_bar.clj:234` | becomes pure: `:dev/save-state` |
| `:transport/play` | yes | `toolbar.clj:57`, `title_bar.clj:154`, `vibes/engine.clj:511` | becomes pure: `:state` plus `:debug/zone-routing :new-session` |
| `:addons/pick-install`, `:rekordbox-import/choose-xml`, `:file/open`, `:file/save-as` | yes | `addon_settings.clj:97`, `dialogs/rekordbox_import.clj:61`, `title_bar.clj:73`, `:86` | becomes pure: no machine read |
| `:fx/show-file-chooser` | yes (`core.clj:847-880`) | the four above, and `rekordbox_import.clj:89` | effect: home default, dated name |
| `:debug/idn-stream-logging`, `:debug/zone-routing`, `:dev/save-state` | NEW | the handlers above | effects |

## 7. Data examples and invariants

```clojure
;; The app: cljfx gives every event its co-effects
{:event/type :grid/trigger-cell :col 0 :row 0 :state s :time 1764850000123 :id-seed #uuid "9b2e…"}
;; A test through the pure pipeline without them: one :time and one :id-seed are added
(events/handle-event-pipeline {:event/type :project/mark-clean :state s})   ;; => {:state (assoc-in s [:project :last-saved] t) …}
;; A handler called directly without :time
(grid/handle {:event/type :grid/copy-cell :col 0 :row 0 :state s})   ;; throws (ex-info "… :grid/copy-cell has no :time …" {:event/type :grid/copy-cell})
;; Help, with [:debug :zone-routing-debug?] false
(menu/handle {:event/type :help/toggle-zone-routing-debug :state s})  ;; => {:state (assoc-in s [:debug :zone-routing-debug?] true) :debug/zone-routing :on}
(menu/handle {:event/type :help/save-state-debug :state s})           ;; => {:dev/save-state true}
;; Install add-on…: no folder in the request; the effect starts at home
{:fx/show-file-chooser {:title "Install add-on" :mode :open :extension-filters […] :on-result {:event/type :addons/install-picked}}}
```

| Run | `:time` | `:id-seed` | Result |
|---|---|---|---|
| `:transport/stop` through `handle-event-pipeline` | 1000 | `#uuid "…a1"` | `[:playback :requests :restart :id]` is X |
| the same event and state, again | 1000 | `#uuid "…a1"` | `=` the first run, X included |
| the same, with another seed | 1000 | `#uuid "…a2"` | the same, except the id is Y ≠ X |
| `:grid/trigger-cell` twice through `event-handler` | the clock | random | two different run ids |

Invariants:
1. The same event, `:state`, `:time` and `:id-seed` through `handle-event-pipeline` give `=` effects. Every id and time made by handlers, middleware or the pure code they call comes from those keys: for handlers after P2, and for the pure code after P4 and P7a. The one exception is a throwing event's notice: it is made outside the source (`with-handler-errors`), so its id is random.
2. Two events never share an id. Seeds are random, and one seed's ids are distinct. The walks' `counting-uuids` seeds share no ids either.
3. A follow-up gets its own `:time` and `:id-seed`. Handlers build follow-ups as new maps or through `h/parked`, and grep finds none that forwards its incoming event.
4. Ids keep `random-uuid`'s shape (version 4, IETF variant). Nothing a file holds or reads changes.
5. `:time` has one base, `co-effect-time`. After P3 no handler formats it as a date, so item 2.6 changes it in one place.
6. Handlers keep their state and effects, except for: the id values, the chooser request (no folder; `:dated-project`), the debug effects, Play's effect, and the log lines.
7. After P6, no handler, helper or middleware reads the clock, the environment, a random source or a debug global, or loads code.

## 8. Tests (named test vars + fixtures)

- **Fixtures:** state comes from `domains/build-initial-state` with the starter cues, as `world-state` builds it (`history_walk_test.clj:67-92`). Strict events are on (the runner sets them). Effect tests restore their flags in `finally`.
- **How each phase runs:** `clj -M:mac-arm:test -n …` on its namespaces, then kondo on the changed files.

**P1** (red first):
- NEW `laser-show.events.helpers-test/current-time-ms-reads-only-the-event-test`.
- NEW `laser-show.events.core-test/an-event-without-time-gets-one-time-test`. With `co-effect-time` redefined to 4242, `:project/mark-clean` gets `:last-saved` 4242, and an undoable edit's snapshot gets `:timestamp` 4242.
- The first run lists the direct handler calls that now throw, and each gets a `:time`. Example: `laser-show.events.projector-handlers-test/new-projectors-are-in-all-without-listing-it-test` (`projector_handlers_test.clj:200-203`).
- Kept green: `laser-show.events.core-test/tap-tempo-sets-bpm-in-one-state-test`, `laser-show.events.history-handlers-test`, `laser-show.events.handlers.vibes-test`, `laser-show.vibes.engine-test`, `laser-show.events.timing-handlers-test`. Also the four walks at their default seeds: `laser-show.state.history-walk-test`, `laser-show.timeline.transport-walk-test`, `laser-show.events.trigger-walk-test` and `laser-show.vibes.engine-fuzz-test`.

**P2:**
- The pin goes in first, green before and after: NEW `laser-show.events.core-test/two-events-never-share-an-id-test`.
- NEW `laser-show.common.ids-test`: `a-seed-gives-the-same-ids-test`, `one-seed-s-ids-differ-test` (10,000), `ids-have-random-uuid-s-shape-test`, `the-walks-seeds-share-no-ids-test` (1,000 `counting-uuids` seeds × 100 ids) and `without-a-seed-ids-are-random-test`.
- NEW `laser-show.events.core-test/the-same-event-and-co-effects-give-the-same-effects-test`, red first. It runs each of these twice: `:grid/trigger-cell`, `:transport/stop`, `:shows/create`, `:shows/duplicate`, `:projectors/add-manual`, `:projectors/scan-network`, `:rekordbox-import/source-chosen`, and `:file/project-load-failed` (a notice).
- NEW `laser-show.events.helpers-test/parked-drops-every-co-effect-test`.
- Updated: `laser-show.events.core-test/effects-and-co-effects-are-shared-maps-test` (`core_test.clj:54-55`) checks against `h/co-effect-keys`, and `laser-show.events.ui-handlers-test/update-dialog-data-writes-no-co-effects-test` (`ui_handlers_test.clj:391-395`) now covers `:id-seed`.
- Kept green:
  - `laser-show.events.grid-handlers-test/paste-cell-regenerates-ids-test`, `laser-show.events.list-handlers-test/paste-regenerates-ids-at-every-depth-test` and `laser-show.events.projector-handlers-test/scan-records-a-new-id-test`.
  - `laser-show.events.helpers-test/merge-notice-examples-test`. Its `with-redefs` still pins a helper that is called with no source.
  - `laser-show.events.handlers.input-test`, `…shows-handlers-test`, `…rekordbox-import-handlers-test`, `…routing-contract-test` and `…show-lock-test`.
  - The four walks. Every id value changes, so each default seed walks a new path. A failure there is a bug to fix, not a reason to change the seed.

**P3:**
- NEW `laser-show.events.menu-system-handlers-test/debug-toggles-return-effects-test` (02 Q7's name). Each toggle flips its flag from state and returns its effect, with the setters redefined to throw. Save State Debug writes nothing.
- NEW `laser-show.events.timing-handlers-test/play-asks-for-a-new-zone-debug-session-test`.
- NEW `laser-show.events.core-test/debug-effects-set-their-flags-test`, with `state/save-state-debug!` redefined to record its calls.
- NEW `…core-test/a-chooser-without-a-folder-starts-at-home-test` and `…/a-dated-project-name-is-made-as-the-chooser-opens-test`, both through `#'events/make-chooser`.
- NEW `laser-show.events.menu-file-handlers-test/save-as-without-a-file-asks-for-a-dated-name-test`.
- Updated to expect no `:initial-directory`: `laser-show.events.addons-handlers-test/pick-install-opens-chooser-test` (`:61-70`), and headless UI `laser-show.ui-test.addons-settings-test/install-button-installs-and-shows-pending-test` (`:158-175`).
- Kept green: `…core-test/directory-mode-makes-a-directory-chooser-test` (`:215-229`), `…menu-system-handlers-test/reload-handlers-return-effects-only-test`, `laser-show.routing.zone-effects-test` and `…rekordbox-import-handlers-test/choose-gives-the-chooser-test`.

**P4:**
- The determinism test gains these rows, red first: `:grid/paste-cell`, `:cue-chain/add-preset`, `:file/new-project`, and a pending zone map switch.
- Kept green: `laser-show.animation.chains-test/fresh-ids-renames-every-inner-id-test`, `…/fresh-ids-keeps-inner-references-test`, `…/deep-copy-item-regenerates-nested-effect-ids-test`, `laser-show.animation.cue-chains-test`, `laser-show.routing.zone-maps-test`, `laser-show.state.persistent-test`, `laser-show.state.migration-test` and `laser-show.routing.legacy-shows-test`.
- The contact sheet, before and after.

**P5–P7:**
- P5 changes no behaviour. The handler namespaces of the touched files, and kondo, stay green.
- P6 goes red first with the scratch file; after that, `clj -M:kondo --lint src test --parallel --fail-level warning` is clean.
- P7 runs as P2 does, for its own files, adding `laser-show.events.timeline-handlers-test`, the model's tests and `laser-show.events.djlink-handlers-test`.

**What the walks gain later** (tech-debt/09's edit). With one `:id-seed` recorded per step, a shrunk replay gives the kept steps the same ids. Today a dropped step shifts every later counting id, so maps keyed by uuid iterate in another order. With that in place, the vibe walk's invariant 11 could cover follow-ups too.

## Decisions for the owner

| # | Question | ★ Recommended | Other options (§ 9) | Needed by |
|---|---|---|---|---|
| 1 | How does a handler get new ids? | A seed co-effect, `:id-seed`, whose id source the pipeline binds. Every id maker calls `ids/new-id` | Ids derived from the event by purpose, threaded through every helper; ids carried from the UI | P2 |
| 2 | Is `:time` mandatory? | Yes, for handlers. Nothing in them reads the clock, and `h/current-time-ms` throws without `:time`. The pure pipeline gives an event without it the co-effect's time, once | Keep the fallback; default to 0; throw in the pipeline too | P1 |
| 3 | Where do the home folder and Save As's dated name come from? | The chooser effect. No folder means home, and `:dated-project` names the file as the dialog opens | A `:home` co-effect; a constant read at load; a name built from `:time` | P3 |
| 4 | What replaces `log/info`? | Delete the narration (35 lines), move 3 into P3's effects, lower 3 to DEBUG, keep 27. No `:log` effect and no line per event | A `:log` effect; a TRACE line per event in the pipeline; a kondo ban on INFO | P5 |
| 5 | When does the ban land? | After P1–P3, with one-namespace exemptions for `timeline.clj` and `djlink.clj` until P7a and P7b | Wait for both merges | P6 |

## 9. Out of scope / alternatives considered

**Ids** (decision 1):

| Option | Handlers write | Walks gain | Handler tests gain | Cost |
|---|---|---|---|---|
| ★ A seed plus a bound source | `(ids/new-id)`: one token per site, including in the pure fns | Per-step seeds without `with-redefs`; shrinks keep their ids; invariant 11 widens | Pass `:id-seed` through `handle-event-pipeline`, or use `ids/with-seed` | One binding per event. An id made in a lazy seq that is realized after the pipeline falls back to random; the determinism test catches that for the events in its table |
| Ids by purpose, `(h/new-id event [:notice])` | The event threaded into `show-notice` (45 callers), `ensure-item-fields` (12), and 6 pure fns in 4 owners' files | Handler ids only, until every pure fn is threaded | The same, and it also works for a domain `handle` called directly | Two matching purposes in one event give one id twice; the largest diff |
| Ids from the UI, as the gesture id is made (`gesture.clj:71`) | Only presses sent by an FX-thread listener | Nothing: the walks dispatch events | Nothing | A view's description can't hold a fresh id: every click would get the same one (`with-fresh-learn-id`'s rule, `core.clj:993-997`). Triggers, timers, scans and the show clock have no view |

Two more id options were weighed and dropped:
- A serial in state, like the safety guard's (`safety_guard.clj:99-100`), fits notices only. New and Open reset `[:ui :notice]` (`persistent.clj:325`), so a late clear could remove a new notice.
- A cheaper seed (a boot UUID plus an event counter) waits for a press metric that shows `random-uuid`'s cost (*unverified*).

**Time** (decision 2). Keeping the fallback leaves a second clock for 2.6 to find. A default of 0 dates a hold at 1970, and the watchdog would let it go at once. A throw inside the pipeline makes every test that calls it without `:time` add one, for no gain: `rig_handlers_test.clj`'s `pipeline` helper (`:24-25`) alone has 21 uses. Renaming `current-time-ms` would touch `vibes/engine.clj:525-526`, which 2.6 edits.

**Home folder** (decision 3). A `:home` co-effect adds a key to every event for five dialogs. A constant read at load keeps a machine read in handler code. A name built from `:time` breaks once 2.6 moves `:time` off the wall clock. A chooser-map builder doesn't earn its place: the five maps come in three shapes, and only Open and Save As share anything (`project-filters`). The USB chooser's `"/Volumes"` (`rekordbox_import.clj:93`) stays, since it is a portability question rather than a machine read.

**Logs** (decision 4). A `:log` effect adds a key to most events and builds its message even when the level is off, which the logging macros avoid. Logging changes no state, so invariant 1 doesn't need one. A line per event in the pipeline would log every show-clock report. Item 3.2 owns the press lines and the shipped level.

**Out of scope:**
- the base of `:time`, input stamps and `:now-ms` (`core.clj:594`): item 2.6;
- `input_mapper.clj:110`: tech-debt/03 (05 QW4);
- declaring `[:debug]`: 02 M8;
- linting `dev/`: tech-debt/13;
- the walks' per-step seeds: tech-debt/09.

**Replace or refactor (rule 12):** refactor in place. Helpers keep their names and signatures, each site changes one token, and nothing is replaced.

**Speed:** no claim. Each event gains one co-effect (a `random-uuid`) and one binding (*unverified*). No scorecard metric counts an event (`scorecard_test.clj:174-180`). If item 3.2's `:grid-press` exists by P2, quote it before and after.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `tech-debt/02-time` | `helpers.clj:12-19`; `history.clj:114`, `:489`; `with-co-effects` (`:time`) | § 8 P1 | — |
| P2 | `tech-debt/02-ids` | NEW `common/ids.clj`; in `core.clj`, the co-effects, `with-co-effects` and `new-learn-id`; `helpers.clj`; `ui.clj:83-90`; the 17 sites | § 8 P2 | P1 |
| P3 | `tech-debt/02-machine` | the chooser and three NEW effects; the choosers in `addons.clj`, `rekordbox_import.clj` and `menu.clj`; Help; `timing.clj:78-83` | § 8 P3 | P1; tech-debt/04, if it is in progress |
| P4 | `tech-debt/02-pure-ids` | `animation/chains.clj`, `animation/cue_chains.clj`, `routing/zone_maps.clj`, `state/persistent.clj:291-297` | § 8 P4, and the contact sheet | P2 |
| P5 | `tech-debt/02-logs` | § 4's log lines | § 8 P5 | P3 (both edit `menu.clj` and `timing.clj`) |
| P6 | `tech-debt/02-ban` | `.clj-kondo/config.edn:65-67`, `:83-96` | kondo | P1, P2, P3 |
| P7a–c | `tech-debt/02-late-*` | `timeline.clj` and `timeline/model.clj`; `djlink.clj:127`; `history.clj`'s logs | § 8 P7 | their in-flight work, then P6 |

Seams:
- **tech-debt/04** moves the effects out of `core.clj`. P1 and P2 touch only the co-effects, the pipeline step and `new-learn-id`. P3 goes first if 04 hasn't started. If 04 is in progress, P3 waits for it and puts its effects where 04 puts the system and dev effects.
- **tech-debt/05** changes the routing-debug API. P3's effect calls `ze/*` as the API stands, and 05 later changes the effect's body. P6 bans the namespace, not its vars, so a rename stays covered. Once P4 and P7a land, 05's pure-code group can ban `random-uuid` too.
- **tech-debt/10** owns `history.clj`'s middleware, `event-descriptions`, `handlers.clj` and `show_lock.clj`. This plan edits only `history.clj:114` and `:489` (P1) and the docstring line at `handlers.clj:41` (P2). P6 adds `show_lock.clj` to the lint group; it has no sites. Whichever plan lands second keeps both changes.
- **tech-debt/03.** Once `input_mapper.clj` leaves `events/handlers/`, whichever of 03 and P6 lands second drops `(?!input-mapper$)` and its comment (`config.edn:65-66`).
- **tech-debt/08 and 13** edit other `config.edn` entries; merge entry by entry.
- **tech-debt/09.** These tests go in existing namespaces, plus the NEW `ids_test.clj`, with lane-unique helper names.
- **Work in flight:**
  - performance-recording → P7a; its model ops already take ids (`:new-take-id`).
  - cdj-follow-gaps G1 → P7b; it edits `djlink.clj:115-135`.
  - On ux-review: honest-status's `h/report-problem` reads `h/current-time-ms`, which is compatible. dark-means-dark changes `timing.clj:78-83`, and whichever lands second keeps both its BLACKOUT refusal and P3's effect. audition's `:off-air/restart` would use `ids/new-id`.
  - frame-copying and ci-macos-timing touch none of these files.
- **Safety.** No step edits a safety-stage file or fn. `safety_guard.clj` has no sites (*Read*). Adding it to the lint group in P6 is tightening, and it touches no path that the trailer check watches (`.github/workflows/commit-trailers.yml:43`). `h/parked`, which `guard/ask` uses for its confirm event (`safety_guard.clj:60`), still strips every co-effect, so a parked question is the same map as today.

## As built

Nothing yet.
