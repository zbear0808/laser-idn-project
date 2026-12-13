# Effects out of events/core.clj: one async helper, one scheduler

**Status:** In progress (phases 1–2 built, `bbd0f7a1`, `508b162f`, merged with the tech-debt wave of 2026-12-12; phases 3–6 open; the owner answered all ★)   **Last verified against:** `d8ee4e02` (§ 1's off-thread work and timers, and phases 1–2); `70b87435` (the rest)
**Depends on:** none   **Supersedes:** none   **Related findings:** E2, E3, E14, G5 (part); 02 #6 and #14 (02 M2 and M7, item 2.7, built here); 02 #8 (item 1.17, kept as built); 02 M1 (item 1.12, a seam)

## Start here

- `events/core.clj` is 1,420 lines and does five jobs. This plan leaves it the pipeline, the co-effects, the app instances, the event thread's API and the one effect registry, and moves 30 of its 37 effect keys into four namespaces under `events/effects/`. On the way, every effect's off-thread work goes through one helper (named daemon threads, nothing lost), and `:dispatch-later` gets one scheduler.
- It builds review item 2.7: 02 M7 is phase 1, and 02 M2 is phase 6 (decision 5). It keeps lane A's 1.17 as built: a throwing effect becomes a notice, and strict events rethrow in tests.
- **Tier 1**, by path (planning guide § "How much plan"). `events/core.clj`, `app.clj` and the new files are on no tier-2 path. The effects that reach a tier-2 path (`:project/*`, `:rig/*`, `:multi-engine/*`, `:addons/install`) move with their bodies as they are. The full template is used because there are six phases on one shared file; each phase block in § 4 is that phase's brief.
- Every decision is answered: all ★ (the owner, 2026-12-12). Phases 1 and 2 are built (the scheduler, `events.effects.timers`; the async helper, `events.effects.async`, which fixed the stuck scan and the unlogged recent read). **Next is** phase 3 (desktop effects); phase 6 (follow-ups last) needs the 200-seed trigger and output walks (§ 8). Read first, at `d8ee4e02`: `events/core.clj:211-315` (the turn, the timers, the gesture alarm), `:337-684` (the off-thread effects), `:794-855` (`state-first`, `guard-all`) and `:857-980` (the registry); `test/laser_show/events/core_test.clj:39-91` and `:165-191`.

## Decisions for the owner

"All ★" is a complete answer. Alternatives are argued in § 9.
1. **Timers by id** (02 M7's option). ★ No: `:dispatch-later` keeps its two shapes, and each timer fires once. Every caller already ignores a stale timer by a token: `:ui/clear-notice` clears only its `:id` (`events/handlers/ui.clj:124-131`), and `:projectors/identify-ended` checks `:until` (`events/handlers/projector.clj:781-786`). *Otherwise:* an optional `:id` replaces a pending timer with the same id.
2. **A stopped app's pending timers.** ★ They fire, and the retired instance drops them with a log line, as today (`instance-handler`, `events/core.clj:1291-1308`). *Otherwise:* `app/stop!` cancels every pending timer, which needs a set of cancel fns.
3. **The FX-thread effects on the helper.** ★ Yes: the two clipboard effects, fullscreen and the chooser run through the helper's `:on :fx` and lose 7 catches, and outside the views only one namespace calls `Platform/runLater`. With no JavaFX toolkit (never in the app), the chooser then answers "cancelled" instead of throwing. *Otherwise:* the helper serves the pool only, and those four keep their catches.
4. **The module atoms (E14).** ★ Each stays with its owner and its one setter; three move with their effects. *Otherwise:* one runtime map, or fields of the app instance.
5. **02 M2, follow-ups run last.** ★ Here, as phase 6, after the moves. *Otherwise:* its own tier-1 brief, at the same point in the order.

## 1. Current behaviour (file:line)

All *Read* at `70b87435`, except the two marked *Ran*. Paths are under `src/laser_show/` unless they start with `test/`, `dev/` or a dot.
- **Five jobs** (E2, confirmed): the co-effects (`events/core.clj:122-135`, `:1101-1106`); the app instances (`:137-181`, `:1275-1308`); 31 effect fns behind 37 keys (`:256-941`), not "about 25"; the pipeline (`:944-1099`) and `guard-all` (`:1108-1141`); and the event thread and its API (`:1310-1420`). `def effects` is `:1143-1264`: a 70-line docstring (`:1144-1213`) that restates each effect's own docstring, then the 51-line map (`:1214-1264`).
- **Off-thread work at `d8ee4e02`** (*Read*): ten bare `future`s in core, three more than below. The new ones are `:debug/save-state` (`events/core.clj:341`), `:recent/read` (`:351`) and `:ilda/read` (`:681`, no catch at all); the old seven are now `:241` (`:dispatch-later`), `:380` (`:rig/flush`), `:429` (`:projectors/scan`), `:476` (`:addons/install`), `:502` (`:system/open-url`), `:550` (`:system/open-folder`) and `:669` (`:rekordbox/read`). The scan still catches `Exception` only (`:431`). `:recent/read` has had a `catch Exception` around its read and its dispatch since `b9038680`, so the status report's "no catch" is out of date; an `Error` there is still lost without a log line, and that is the bug phase 2 pins. The FX effects wrap `Platform/runLater` at `:405`, `:422`, `:601` and `:644`. There are 20 `catch`es: 17 in effects, 2 in the pipeline (`:823`, `:862`) and `flush!`'s `InterruptedException` (`:1123`). The registry has 41 keys (`:939-980`): § 6's 37, plus `:recent/remember`, `:recent/read`, `:debug/save-state` and `:ilda/read`.
- **Timers at `d8ee4e02`** (*Read*): `effect-dispatch-later` is `events/core.clj:237-243`, and `effect-failed!` calls it at `:272`. The gesture alarm is `:274-315`; its executor already uses `worker/daemon-factory "laser-show-gesture-alarm"` (`:278-281`), and `schedule-gesture-wake!` is `:283-289` (`core_test.clj:65` replaces it). The `Thread/sleep` and `runLater` exemption is `.clj-kondo/config.edn:195-200`. `app.clj:332` calls `events/dispose-gesture-alarm!` (its docstring `:296`); `set-dispatch-fn!` is `app.clj:225`, `:335` and `:394`.
- **Off-thread work** (E3, corrected, at `70b87435`):
  - Seven bare `future`s, on Clojure's send-off pool (`clojure-agent-send-off-pool-<n>`, not daemon threads). Six do I/O: `:485` (`:rig/flush`), `:556` (`:projectors/scan`), `:643` (`:addons/install`), `:676` (`:system/open-url`), `:737` (`:system/open-folder`, which returns its future; `test/laser_show/events/core_test.clj:894` derefs it) and `:902` (`:rekordbox/read`). The seventh is `:dispatch-later`'s (`:299`). The lead's line numbers are the defns' (`:476`, `:636`, `:892`); open-folder's defn is at `:729`.
  - Each catches inside its future, then dispatches outside its `try`. A throw in `dispatch`, or one its catch misses, stays in a future nobody reads: no log, no event. The scan catches `Exception` only (`:558`), so an `Error` there leaves `[:projector-ui :scanning?]` true (`events/handlers/projector.clj:124`); only a result clears it (`:135-138`).
  - The four FX effects (`:514`, `:531`, `:794`, `:847`) repeat the pattern around `Platform/runLater`. Of the 17 catches in `:488-1139` (13 `Throwable`, 3 `Exception`, 1 `IllegalStateException`), 15 are the effects' and 2 the pipeline's (`:1085`, `:1139`).
  - `:project/save` and `:project/load` (`:413-439`) have no future and no catch, despite the lead: they run inline, and a throw reaches `guard-all`. 02 § 3 keeps them on the event thread.
- **Timers** (02 #14; G5, confirmed):
  - `:dispatch-later` (`:293-301`) starts one future per timer, which `Thread/sleep`s (`:300`). `.clj-kondo/config.edn:102-104` exempts the sleep, together with `Platform/runLater`. The callers are `h/show-notice` (`events/helpers.clj:73-87`, 6 s), `h/merge-notice` (`:91-127`), Identify (`events/handlers/projector.clj:778`, 3 s) and `effect-failed!` (`events/core.clj:351`).
  - Without an app, cljfx's one-argument `wrap-effects` dispatches synchronously (cljfx 1.10.6, `cljfx/event_handler.clj`). So a unit test's notice timer runs its event 6 s later on the future's thread, inside whichever test is running then.
  - The gesture alarm (`:353-411`) already has the better shape: one daemon scheduled thread (`:363-370`) and a replaceable `schedule-gesture-wake!` (`:372-378`), which `core_test.clj:83` replaces.
- **Module state** (E14, confirmed): 9 `defonce`s, 7 of them atoms: `!instances` `:151`, `!live-instance` `:155`, `!gesture-alarm` `:358`, `gesture-alarm-executor` `:363`, `!exit-fn` `:659`, `!folder-opener` `:708`, `!event-thread` `:1316`, `event-executor` `:1321` and `*dispatch-fn` `:1342`. Each has one setter. `app.clj` sets the dispatch fn (`:258`, `:453`) and the exit fn (`:260`), and `stop!` retires and clears them in order (`:385-392`). Only tests call `set-folder-opener!` (`core_test.clj:886`, `test/laser_show/ui_test/addons_settings_test.clj:213`).
- **Follow-up order** (02 #6): `state-first` (`events/core.clj:1053-1067`) runs `:state`, then `:input/sync-learn`, then the rest in map order. So a `:dispatch` runs inline before the event's own `:rig/write` and `:multi-engine/refresh`, which middleware adds after the handler's keys (`events/handlers/rig_autosave.clj:61`, `events/handlers/output_sync.clj:33`). The older rig or sync is then the one left pending.
- *Ran*, kondo on `events/core.clj` and `app.clj`: 0 errors, 0 warnings. *Ran*, a one-shot `require` with `*warn-on-reflection*`: the file's one baselined warning (`test-resources/reflection-baseline.edn:9`) is `xdg-open!`'s `ProcessBuilder` constructor, at `events/core.clj:698`.

## 2. Root cause

- Every effect was added beside the pipeline, because the registry, `run-inline` and the instance live there. Nothing gave an effect another home that could still continue the turn.
- There is no helper, so each off-thread effect wrote its own `future`, `try`, log and `dispatch`. The sleeping timer is older than the gesture alarm's scheduler and was never moved onto it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The gesture alarm's executor and `schedule-gesture-wake!` (`events/core.clj:363-378`) | They become the one scheduler, with the same shape: `(schedule! delay-ms f)` returns a cancel fn |
| `guard-all`, `uncaught`, `effect-failed!` (`:1108-1141`, `:335-351`) | Unchanged: they wrap every registered effect, wherever its fn lives |
| The registry's literal map (`:1214-1264`) | Stays the one registry, in core; its values point into `events/effects/` |
| `run-inline`, `current-instance`, `retired` (`:200-212`, `:164-176`) | The registry passes them to the five effects that continue the turn or check the instance, so no effect requires core |
| The tests' seams: `set-folder-opener!` (`:713-718`), `main-stage` (`:785-792`), `put-system-clipboard-text!` and `system-clipboard-text` (`:497-506`), `make-chooser` (`:818-837`) | Move as they are |
| The recording scheduler in `core_test.clj:83-86`; `laser-show.test-support.strict-events/with-strict-events` (`test/laser_show/test_support/strict_events.clj:15-26`) | M7's test; the helper's tests, with strict events on and off |
| The daemon thread factories (`input/devices.clj:221-225` and four more) | The pattern for the pool's and the timer thread's factories |

The NEW namespaces, and why each is needed: `async` (one helper for ten effects' off-thread work); `timers` (one scheduler for both timer effects); and `desktop`, `files` and `runtime` (the effects grouped by who does the work, so core keeps only the turn).

## 4. Changes per namespace, by phase

One branch per phase. They are serial, because each one edits the registry. Each phase fixes the docstrings that describe what it changed (AGENTS.md § Conventions).

**Phase 1 · `tech-debt/04-scheduler` (02 M7, G5) · S · built (`bbd0f7a1`, see As built)**
- `laser-show.events.effects.timers` (NEW):
  - `schedule!` `[delay-ms f]` returns a cancel fn. It runs `f` once, `(max 0 delay-ms)` from now, with the caller's bindings, on one daemon thread, `laser-show-timers`, made on first use. A throw in `f` is logged at ERROR and the thread carries on.
  - `effect-dispatch-later` `[value dispatch]` makes one `schedule!` call per entry. `!gesture-alarm`, `effect-gesture-alarm` and `dispose-gesture-alarm!` move here unchanged and schedule through `schedule!`.
- `laser-show.events.core` (existing): delete `effect-dispatch-later` (`:293-301`), the alarm (`:353-411`) and `schedule-gesture-wake!`. The registry points at `timers`, and `effect-failed!` (`:351`) calls `timers/effect-dispatch-later`.
- `laser-show.app` (existing): `stop!` calls `timers/dispose-gesture-alarm!` (`app.clj:332`, and its docstring at `:296`). `.clj-kondo/config.edn:198`: drop the `Thread/sleep` exemption. The thread comes from `common.worker/daemon-factory`, as the alarm's does today.
- **Keeps:** `:dispatch-later`'s two shapes; each event dispatched once, through the dispatch fn the effect was given, never before its delay, and in the app on the event thread; the gesture alarm's rules for replacing, cancelling and disposing.
- **Changes on purpose:** one thread for every timer, where today each has a sleeping thread of its own; the alarm's thread is renamed; and the malformed delays in § 7.

**Phase 2 · `tech-debt/04-async` (E3) · S–M · built (`508b162f`, see As built)**
- `laser-show.events.effects.async` (NEW): `submit!` `[dispatch task]` (the contract is in § 7); a `defonce`d pool; and a private hand-off around `Platform/runLater`, which is the tests' seam.
- `laser-show.events.core` (existing), edited in place:
  - Rig-flush, scan, addons-install, open-url, open-folder, rekordbox-read, and the three added since (`:debug/save-state`, `:recent/read`, `:ilda/read`) go through `submit!` on the pool: nine pool tasks. Clipboard write and read, fullscreen and the chooser go through `:on :fx` (decision 3).
  - The OS calls stay separate fns, because tests replace them: `put-system-clipboard-text!` and `system-clipboard-text` (`test/laser_show/ui_test/clipboard_test.clj:154`, `:238`), `desktop-open!` and `xdg-open!`. Two effect catches remain: `try-open` (`:720-727`, the fallback between openers) and `:dev/reload` (`:756-768`, which runs inline).
- `.clj-kondo/config.edn`: core's `runLater` exemption (`:199-200`) moves to `laser-show.events.effects.async`. A NEW ns-group, `event-effects` (`^laser-show\.events\.(core|effects\..+)$`), bans `clojure.core/future` and `future-call`: "an effect's off-thread work goes through events.effects.async/submit!". The messages at `:124`, `:127` and `:135` name `submit!` instead of `events/core.clj`, and AGENTS.md:68 names `events.effects.async` where it names `events.core`.
- **Keeps:** what each effect dispatches on success and on failure, the kind of thread it works on, and the Future that open-folder returns.
- **Changes on purpose:** an `Error` in the scan ends the scan as `:projectors/scan-failed`; a throw in `dispatch` is logged; log lines carry the throwable; the chooser without a toolkit (decision 3).

**Phase 3 · `tech-debt/04-desktop` (E2) · S**
- `laser-show.events.effects.desktop` (NEW): `:fx/show-file-chooser`, `:window/set-fullscreen`, `:clipboard/write`, `:clipboard/read`, `:system/open-url` and `:system/open-folder`, with their helpers (`make-chooser`, `show-chooser`, `main-stage`, the clipboard fns, `folder-opener`, `!folder-opener`, `set-folder-opener!`, `try-open`, `desktop-open!`, `xdg-open!`). Names and bodies are unchanged, so `git diff --color-moved` shows only moves. `xdg-open!`'s constructor is hinted, and core's reflection-baseline entry is deleted.
- Callers updated: `core_test.clj:217`, `:223`, `:229`, `:262-263`, `:886`, `:897`; `clipboard_test.clj:154`, `:238`; `addons_settings_test.clj:213`, `:219`, `:224`; `test/laser_show/ui_test/menu_bar_test.clj:190`; `dev/jar_smoke.clj:57`.
- **Keeps:** every key registered, and each test's seam, under its new name.

**Phase 4 · `tech-debt/04-files` · S**
- `laser-show.events.effects.files` (NEW): `:project/save` and `:project/load` (`[value dispatch continue]`, where `continue` is core's `run-inline`), `:rig/write` (`[value dispatch instance]`, with `carried-then`), `:rig/flush`, `:addons/install`, and `:rekordbox/read` (with `read-error-sentence`).
- **Keeps:** Save and Open inline on the event thread, with their follow-ups in the same turn; a retired app's Save follow-up does nothing; a rig's waiting Exit continues only for its own instance. See § 10 for the order with item 1.12 and honest-status/p2.

**Phase 5 · `tech-debt/04-runtime` (E2, E14) · S–M**
- `laser-show.events.effects.runtime` (NEW): `:link/connect`, `device-request`'s five keys, `djlink-request`'s two, `:multi-engine/*`, `:output/error`, `:projectors/scan`, `:show-clock/read` (`[value dispatch continue]`), `:input/sync-learn` (`[value dispatch retired?]`) and `:dev/reload`.
- `laser-show.events.core` (existing):
  - It keeps `:state`, `:dispatch`, `:dispatch-n`, `:output/write-status`, `:dev/deliver`, `:dev/swap-state` and `:system/exit`, which stays with `set-exit-fn!`, beside `set-dispatch-fn!`. Its requires drop every device, file and FX namespace.
  - The ns docstring (`:2-81`) and the registry's docstring (`:1144-1213`) are rewritten to the pipeline's rules; each effect's own docstring keeps what it does and where it calls back. The section-header comments go, and the three explanatory blocks (`:183-189`, `:353-356`, `:493-495`) become the new namespaces' docstrings.
  - `*dispatch-fn` becomes `!dispatch-fn`, as the other atoms are named. `app.clj:258`, `:392` and `:453` are unchanged (decision 4).
- Docs: AGENTS.md:17's `events/` row names `effects/`; the message at `.clj-kondo/config.edn:79`; the docstring at `test/laser_show/reflection_check.clj:30-33`.

**Phase 6 · `tech-debt/04-follow-ups-last` (02 M2) · S**
- `laser-show.events.core` `state-first` (`:1053-1067`): for a result with `:state`, NEW `trailing-effects`, `[:dispatch :dispatch-n]`, run after every other effect. A result without `:state` is unchanged, as today. Its docstring and `leading-effects` (`:1047-1051`) say so.
- First step: list in As built the handlers that return `:dispatch` or `:dispatch-n` together with `:state` and another effect. There are about 50 `:dispatch`/`:dispatch-n` returns in `events/handlers/` and `vibes/` (grep), and middleware adds `:rig/write` and `:multi-engine/refresh`.
- **Keeps:** `:state` first and the learn slot second; follow-ups inline, each through the whole pipeline; the show lock innermost.
- **Safety-adjacent:** a safety question's Allow is a follow-up (the `:dispatch` of `:ui/confirm`, `events/handlers/ui.clj:149-154`). Its tests must stay green unchanged; if one fails, the phase stops and reports (AGENTS.md § Safety). No safety file or fn is edited.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| App state | No key is added, moved or removed | — | — |
| The timer thread, `laser-show-timers` (NEW) | Runtime: one daemon `ScheduledExecutorService` in `timers`, made on first use; `defonce` keeps it across reloads | `timers/schedule!` | no |
| The effects pool, `laser-show-effect-<n>` (NEW) | Runtime: a cached pool of daemon threads in `async`, made on first use | `async/submit!` | no |
| `!gesture-alarm` (`events/core.clj:358`) | Runtime atom; moves to `timers` | `effect-gesture-alarm`; `dispose-gesture-alarm!`, called from `app/stop!` | no |
| `!folder-opener` (`:708`) | Runtime atom; moves to `desktop` | `set-folder-opener!` (tests only) | no |
| `!dispatch-fn` (was `*dispatch-fn`, `:1342`), `!exit-fn`, `!instances`, `!live-instance`, `!event-thread`, `event-executor` | Runtime; they stay in core | As today | no |

Each async completion recognizes its request as it does today, by `:scan-id`, `:request-id`, the rig's `:seq` or a session.

## 6. Events and effects

No event or effect key is added, renamed or removed, and no dispatcher changes. Where each effect goes:

| Keys | Today (`events/core.clj`) | After | Phase |
|---|---|---|---|
| `:state`, `:dispatch`, `:dispatch-n` | `:256`, `:282`, `:287` | Core: the turn | – |
| `:output/write-status`, `:dev/swap-state`, `:dev/deliver` | `:921`, `:776`, `:770` | Core: the turn's path writes, and `flush!`'s marker | – |
| `:system/exit` | `:664` (`!exit-fn` `:659`, `set-exit-fn!` `:1352`) | Core: app wiring, beside `set-dispatch-fn!` | – |
| `:dispatch-later`, `:history/gesture-alarm` | `:293`, `:380` | `timers` | 1 |
| `:fx/show-file-chooser`, `:window/set-fullscreen`, `:clipboard/write`, `:clipboard/read` | `:847`, `:794`, `:514`, `:531` | `desktop` | helper `:fx` in 2; moved in 3 |
| `:system/open-url`, `:system/open-folder` | `:673`, `:729` | `desktop` | helper in 2; moved in 3 |
| `:project/save`, `:project/load`, `:rig/write` | `:413`, `:430`, `:454` | `files`, given `run-inline` or the instance | 4 |
| `:rig/flush`, `:addons/install`, `:rekordbox/read` | `:476`, `:636`, `:892` | `files` | helper in 2; moved in 4 |
| `:link/connect`, `:input/midi-list`, `-connect`, `-disconnect`, `:input/osc-start`, `-stop`, `:djlink/start`, `:djlink/stop` | `:567`, `device-request` `:614`, `djlink-request` `:625` | `runtime` | 5 |
| `:multi-engine/start`, `/refresh`, `/stop`, `:output/error`, `:dev/reload` | `:914`, `:928`, `:934`, `:756` | `runtime` | 5 |
| `:projectors/scan` | `:551` | `runtime` | helper in 2; moved in 5 |
| `:show-clock/read`, `:input/sync-learn` | `:580`, `:599` | `runtime`, given `run-inline` or `retired` | 5 |

## 7. Data examples and invariants

**The registry after phase 5** (abridged; 37 keys):
```clojure
(def effects
  (guard-all
   {:state effect-state
    :dispatch-later timers/effect-dispatch-later
    :project/save #(files/effect-save-project %1 %2 run-inline)
    :rig/write #(files/effect-rig-write %1 %2 (current-instance))
    :clipboard/read desktop/effect-clipboard-read
    :show-clock/read #(runtime/effect-show-clock-read %1 %2 run-inline)
    :input/sync-learn #(runtime/effect-sync-learn %1 %2 retired)
    :input/midi-list (runtime/device-request :midi/list)}))
```

**The helper's task, as data:**
```clojure
(async/submit! dispatch
  {:task :rekordbox/read                 ; names it in the log
   :on :pool                             ; or :fx; :pool if absent
   :work (fn [] lib)                     ; the body
   :done (fn [lib] event-or-nil)         ; the success event
   :failed (fn [throwable] event-or-nil) ; the failure event
   :level :warn                          ; how a :work throw is logged: the effect's level today
   :message "Couldn't read the rekordbox library at /Volumes/DJ"})
;; :pool returns a java.util.concurrent.Future of the event dispatched; :fx returns nil
```

| Case | Dispatched | Logged | The pool's Future |
|---|---|---|---|
| `:work` returns v | `(done v)`, unless it is nil | Nothing | That event |
| `:work` throws t | `(failed t)`, unless it is nil | One line at `:level`: `:message`, with t | That event |
| `dispatch`, `done` or `failed` throws x | Nothing | ERROR, "Effect <task> couldn't dispatch <type>", with x | Holds x, so `deref` rethrows it |
| `:on :fx`, and `runLater` is refused (no toolkit) | `(failed t)`, from the calling thread | One line at `:level` | None |

- `:pool` work runs on `laser-show-effect-<n>`: daemon threads in a cached pool (an idle thread ends after 60 s), unbounded as `future`'s pool is, and never the event thread. It runs with the caller's bindings, as `future` conveys them, so `log-test/with-log` still sees its lines.
- `:fx` work runs on the FX thread without conveyed bindings, as `runLater` does today. Neither mode reads strict events: a `:work` throw is the effect's normal failure path, as it is today.

| Effect | `:done` | `:failed` | `:level` |
|---|---|---|---|
| `:rig/flush` | `:then` | `:then` | warn |
| `:projectors/scan` | `:projectors/scan-complete` or `-failed`, with `:scan-id` | `:projectors/scan-failed {:error}`, with `:scan-id` | error |
| `:addons/install` | `:addons/installed {:file :replaced? :descriptor}` | `:addons/install-failed {:file-path :error}` | warn |
| `:system/open-url` | nil | nil | error |
| `:system/open-folder` | nil, or `:on-failed` with `:path` when nothing opened | `:on-failed` with `:path` | warn |
| `:rekordbox/read` | `:on-result` with `:library` | `:on-result` with `:error` | warn |
| `:debug/save-state` | `:on-result` with `:path` | `:on-result` with `:error` | warn |
| `:recent/read` | `:on-result` with `:shows` | nil: the menu keeps the shows it has, as today | warn |
| `:ilda/read` | `:on-result` merged with the reader's result | `:on-result` with an `:error` sentence | warn |

**The scheduler** (phase 1):

| `:dispatch-later` value | Timers | Dispatched |
|---|---|---|
| `{:event {:event/type :ui/clear-notice :id n} :delay-ms 6000}` | One, 6000 ms | Once, at least 6 s later, from `laser-show-timers`. In the app the event is queued on the agent and handled on `laser-show-events` |
| `[{:event a :delay-ms 3000} {:event b :delay-ms 6000}]` | Two | `a`, then `b` |
| `[]` | None | Nothing |
| `{:event e :delay-ms -5}` | One, 0 ms | `e` at once. Today `Thread/sleep` throws inside the future, and `e` is lost |
| `{:event e}` | None | The effect throws on the event thread: a notice, or the throw under strict events. Today `e` is lost inside the future |

**Follow-ups last** (phase 6). An event's handler returns `{:state s1 :dispatch F}` and changes the rig; `wrap-rig-autosave` adds `:rig/write r1`, and `F`'s own turn adds `:rig/write r2`:

| | Effects run, in order | Rig left pending |
|---|---|---|
| Today | `:state s1`, `:dispatch F` (`F`: `:state s2`, `:rig/write r2`), then `:rig/write r1` | `r1`, the older one |
| After phase 6 | `:state s1`, `:rig/write r1`, then `:dispatch F` (`F`: `:state s2`, `:rig/write r2`) | `r2` |
| `(array-map :dispatch 1 :system/exit true)`, with no `:state` | Unchanged | — |

**Invariants:**
1. `(set (keys events/effects))` is the same 37 keys after every phase.
2. What each effect dispatches, and the kind of thread it works on (the event thread, the pool, the FX thread, or a runtime owner's thread), is unchanged, except for each phase's "changes on purpose".
3. A throwing effect is still logged and becomes a notice, and the event's other effects still run (`guard-all`). Under strict events it rethrows. `:state`, `:dev/swap-state`, `:dispatch` and `:dispatch-n` stay uncaught.
4. No `events.effects.*` namespace requires `events.core`: what an effect needs from the turn comes in as an argument. The registry is one literal map, so a duplicate key is a read error.
5. Neither `events.core` nor any `events.effects.*` namespace calls `future` (kondo) or `Thread/sleep`. Only `events.effects.async` calls `Platform/runLater`.
6. A timer fires once, and never before its delay. One thread holds every timer, and a timer whose dispatch throws doesn't stop the next one.

## 8. Tests (named test vars + fixtures)

The fixtures are each namespace's own: `core_test.clj:31-35` (`init-state!`, with no dispatch fn and no exit fn), and `with-toolkit` and `with-app` for the headless UI tests. New files have no reflection warnings, because the baseline has no entry for them.

**Phase 1:**
- Pins first, green on the old code: `laser-show.events.core-test/effects-and-co-effects-are-shared-maps-test` checks the exact set of 41 keys (at `d8ee4e02` it lists 33 with `every?`); NEW `…/dispatch-later-keeps-the-callers-bindings-test`.
- NEW `laser-show.events.core-test/dispatch-later-runs-on-the-scheduler-test`. With `timers/schedule!` replaced by a recorder, each entry is one task with its delay, nothing is dispatched until its task runs, and each task dispatches once. With the real scheduler, the dispatch runs on `laser-show-timers`, a daemon thread, 50 timers leave only one such thread, and a negative delay fires at once.
- NEW `laser-show.events.core-test/a-timer-whose-dispatch-throws-is-logged-and-the-next-fires-test`.
- Kept green: `…/dispatch-later-calls-back-through-the-dispatcher-test`, `…/dispatch-later-takes-a-vector-test`, `…/gesture-alarm-replacement-and-retirement-test` (its recorder now replaces `timers/schedule!`; its assertions are unchanged), `laser-show.events.helpers-test`; headless UI `laser-show.ui-test.reentry-test/dispatch-later-runs-on-the-agent-test`, `laser-show.ui-test.status-bar-test/notice-goes-by-itself-after-6-s-test` and `-n laser-show.ui-test.app-lifecycle-test`; kondo on `src test`, without the sleep exemption.

**Phase 2:**
- Pin first, green on the old code: NEW `laser-show.events.core-test/rig-flush-dispatches-then-even-when-the-wait-fails-test` (`rig-store/flush!` stubbed to return, then to throw, and once with no `:then`).
- Red first: NEW `…/a-scan-that-throws-an-error-still-ends-test` (`discovery/scan` stubbed to throw `StackOverflowError`). Today its deref times out; after the phase it gets `:projectors/scan-failed` with its `:scan-id`.
- Red first: NEW `…/a-recent-read-that-throws-an-error-is-logged-test` (`recent-file/shows` stubbed to throw `StackOverflowError`). Today no line is logged; after the phase one WARN line carries the throwable.
- NEW, in `test/laser_show/events/effects/async_test.clj`: `laser-show.events.effects.async-test/done-s-event-is-dispatched-test`, `…/a-throw-in-work-dispatches-failed-s-event-test`, `…/a-dispatch-that-throws-is-logged-and-kept-in-the-future-test`, `…/pool-threads-are-named-daemons-with-the-callers-bindings-test`, and `…/a-refused-fx-hand-off-goes-to-failed-test` (the hand-off stubbed to throw `IllegalStateException`).
- Kept green: all of `-n laser-show.events.core-test` (the two install tests, the two open-folder tests, the eight scan tests, `rekordbox-read-calls-back-with-the-library-test`, `set-fullscreen-reports-back-without-a-main-window-test`, and the notice and strict-events tests); `laser-show.events.menu-system-handlers-test/exit-waits-for-a-rig-write-in-flight-test`; headless UI `-n laser-show.ui-test.clipboard-test`, `-n laser-show.ui-test.addons-settings-test` and `laser-show.ui-test.menu-bar-test/fullscreen-follows-the-main-window-test`.
- kondo: the `future` ban, red first. A `future` planted in core and one planted in an effects namespace both error; then they are reverted.

**Phase 3:** all of `-n laser-show.events.core-test` and `-n laser-show.jar-smoke-test`; headless UI phase 2's three, plus `-n laser-show.ui-test.main-window-test` (the chooser); `laser-show.events.routing-contract-test/every-event-type-literal-names-a-routed-domain-test` and `…/every-event-type-literal-is-a-branch-of-its-domain-test` (the moved event literals are still read from `src/`); `laser-show.state.history-walk-test/every-effect-key-is-registered-test` and `laser-show.timeline.transport-walk-test/every-effect-key-is-registered-test`; `clj -M:mac-arm:reflection` (core's entry is gone, and `desktop` has none).

**Phase 4:** all of `-n laser-show.events.menu-file-handlers-test`, `-n laser-show.events.menu-system-handlers-test`, `-n laser-show.events.rig-autosave-test`, `-n laser-show.events.addons-handlers-test` and `-n laser-show.events.rekordbox-import-handlers-test`. In `laser-show.events.core-test`: `what-a-retired-instance-continues-inline-does-nothing-test`, `a-retired-app-s-try-again-never-quits-the-next-app-test`, `a-throwing-effect-shows-a-notice-and-the-rest-run-test` and `strict-events-rethrow-an-effects-throw-test`. `-n laser-show.state.persistent-test` runs as a guard; its file is untouched.

**Phase 5:** `-n laser-show.input.devices-test`, `-n laser-show.input.link-test`, `-n laser-show.events.timing-handlers-link-test`, `-n laser-show.events.djlink-handlers-test`, `-n laser-show.events.handlers.input-test`, `-n laser-show.services.show-clock-test`, `-n laser-show.backend.output-lifecycle-test`, `-n laser-show.backend.output-runtime-walk-test` (default seeds), `-n laser-show.events.trigger-walk-test`, `-n laser-show.renderer-wiring-test`, `-n laser-show.docs-test` (for the AGENTS.md edits) and all of `laser-show.events.core-test`.

**Phase 6:**
- Red first: NEW `laser-show.events.core-test/follow-ups-run-after-the-events-own-effects-test` (§ 7's table, with `rig-store/submit!` and `output-runtime/submit-sync!` recording); NEW `laser-show.events.rig-autosave-test/an-event-and-its-follow-up-leave-the-newest-rig-pending-test` (a stub handler, through `with-redefs` of `handlers/handle-event`; today `r1` stays pending).
- Changed by design: `…/state-first-keeps-the-other-effects-in-order-test` (`:dispatch` goes last; its "without :state, unchanged" block stays). The third block of `…/a-throwing-effect-shows-a-notice-and-the-rest-run-test` (`core_test.clj:653-663`): the event's own failing save now runs before its follow-up's, so the last notice names the follow-up; each log line still names its own event.
- Kept green, unchanged: `…/state-runs-first-test`, `…/dispatch-continues-inline-test`, `…/dispatch-n-continues-with-each-event-in-order-test`; `-n laser-show.events.menu-file-handlers-test` (`then-queued`, `events/handlers/menu.clj:115-126`); `-n laser-show.events.ui-handlers-test`, `-n laser-show.events.projector-handlers-test` and `-n laser-show.events.show-lock-test` (the safety questions and the lock).
- Before merging, once no lane is running: the full unit and UI suites, once, because an effect order changes (as 02 M2 says); `TRIGGER_FUZZ_SEEDS=200 clj -M:mac-arm:test -n laser-show.events.trigger-walk-test`, because its runner follows `ordered-pipeline`'s order (`test/laser_show/events/trigger_walk_test.clj:271-294`); and, in the background, `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`, because it dispatches through `events/event-handler` (`test/laser_show/backend/output_runtime_walk_test.clj:403`).

No phase touches `animation/`, `routing/` or `services/frame_service.clj`, so no contact sheet is needed. No speed claim is made. One timer thread in place of a sleeping thread per pending timer holds by construction (*Read*). No change to the scorecard's counts is claimed (*unverified*).

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12): refactor.** The registry stays the one literal map, and every caller keeps it: `app.clj:131`, the tests' `events/effects`, and the `with-redefs` at `addons_settings_test.clj:64`. The effect fns move with their names and bodies. The off-thread ones are first rewritten in place in core (phase 2), where the old code sits beside the new.
- **Other layouts, rejected:** one `events/effects.clj` (about 700 lines doing four jobs again); one namespace per effect (25 files); effects namespaces exporting maps that core `merge`s (a duplicate key would silently win); effects that require core for `run-inline` (a load cycle). An `events/instances.clj` isn't needed once the registry passes the instance.
- **The folder's name:** `events/fx/` and `events/io/` were considered. "fx" is the prefix of JavaFX and of cljfx itself, and not every effect does I/O. "Effects" already means side effects here (the registry, `docs/CLJFX_STATE_MANAGEMENT.md`), beside the laser effects in `animation/effects` and `events/handlers/effects.clj`.
- **The pool:** naming each task's thread (renaming a pool thread while it runs) isn't done; the log line names the task. A bounded pool is rejected: a stuck scan, or `xdg-open` (up to 5 s, `events/core.clj:699`), must not hold up `:rig/flush`, which Exit waits on.
- **Decision 4's alternatives:** one runtime map would put six writers behind one atom. Moving the dispatch fn into the instance would change `stop!`'s window (`app.clj:385-392`): today a late `dispatch!` between `retire!` and clearing the dispatch fn is dropped, and it would instead run synchronously in whatever context is current.
- **What stays:** `:system/exit` stays in core, because `set-exit-fn!` is app wiring, like `set-dispatch-fn!`, and 31 test call sites in six files use `events/set-exit-fn!`. Moving Save and Open off the event thread is not proposed (02 § 3, deferred on 2026-11-23).
- **Phase 6's trailing set** leaves out the other inline continuations. `:show-clock/read` is never returned with `:state` (`events/handlers/zone_maps.clj:297`, `zone_patterns.clj:94`, `timing.clj:212`), and `:project/save` must run before `then-queued`'s `:dispatch-n` (`events/handlers/menu.clj:115-126`).
- **Left to others:** fake timers for every unit test, so that a notice's timer never fires inside a later test, belong to tech-debt/09, with phase 1's `timers/schedule!` as the seam. One shared daemon-thread factory for the five copies (`input/devices.clj`, `input/link.clj`, `input/djlink.clj`, `backend/output_runtime.clj`, `state/rig_store.clj`) is left to the plans that own those files.

## 10. Lanes and merge order

One lane. Phases 1 to 6 merge in order, because each edits the registry, and each runs its own focused tests. The integrator runs the full suites after phase 6.

| Who | Where we meet | Rule and order |
|---|---|---|
| tech-debt/02 | The co-effects (`events/core.clj:122-135`, `:1101-1106`), `with-fresh-learn-id` (`:982-1001`), `h/show-notice` and `h/merge-notice` | This plan edits none of those lines. `:dispatch-later`'s shapes are the contract between 02's helpers and phase 1. Either order; the second rebases core's ns docstring and requires |
| tech-debt/03 | `events/dispatch!` (`:1359-1387`), and `app.clj:258`, which comes before 03's `:261` | `dispatch!` keeps its name, arity and fallback. The mapper must not require `events.core`: core reaches `input.learn`, which requires the mapper (`input/learn.clj:21`), so that would be a load cycle. Pass `events/dispatch!` in, as `app.clj:261` does. Either order |
| tech-debt/05 | `:show-clock/read` calls `show-time/chase-id`, `global-beats` and `frame-signal` (`events/core.clj:591-593`) | Whichever lands second points `runtime`'s require at their new home |
| tech-debt/06, tech-debt/08 | `runtime` calls `output-runtime/submit-sync!`, `submit-stop!`, `link/connect!`, `devices/submit!` and `djlink/submit!`; core reads `output-runtime/status-path` | Call sites only: a rename there updates `runtime.clj`. In `.clj-kondo/config.edn`, 08's `:110-111` and this plan's `:98-104` are separate hunks |
| tech-debt/09 | The test call sites in § 4: `core_test.clj`, `clipboard_test.clj`, `addons_settings_test.clj` and `menu_bar_test.clj` | Small edits; the second rebases |
| tech-debt/10 | `failure-text` calls `history-handlers/format-event-description` (`events/core.clj:307`); the routing contract test reads all of `src/` | A rename in 10 updates `:307`. The new files' event literals are read as before |
| tech-debt/13 | Core's docstrings (`:2-81`, `:1144-1213`) and `dev/jar_smoke.clj:57` | Phase 5 rewrites both docstrings; 13 leaves `events/core.clj`'s docstrings to this plan |
| Item 1.12 (02 M1, tier 2) and honest-status/p2 | `effect-save-project` and `effect-load-project` (`:413-439`) gain a failure reason | Phase 4 goes first, and they then edit `events/effects/files.clj`. If either has merged first, phase 4 moves its version |
| honest-status/p3 | The scan effect (`:551-563`) adds `:networks` | After phase 2 that goes in the task's `:done`; after phase 5 it is in `runtime.clj` |
| controls-map/p5 | Adds a type to `learn-starts` (`:982-986`) | That is the pipeline, which this plan doesn't touch |
| performance-recording R1 | Adds `wrap-capture` to `handle-event-pipeline` (`:1032-1045`), and uses `:show-clock/read` and `:dispatch` | No shared lines. Phase 6 should land before R1, so that R1's tests are written for follow-ups last; otherwise R1's owner reruns them after phase 6 |
| cdj-follow-gaps G1; frame-copying; ci-macos-timing | G1 adds a `:dispatch-later` retry that carries a session; the other two touch none of these files | Unaffected |

## As built

Phases 1 and 2, on one branch, `tech-debt/04-p1p2`, forked from `tech-debt/wave` (`d8ee4e02`).

- `ebf44fa1` refreshes § 1, § 4, § 7 and § 8 for phases 1–2 at `d8ee4e02`: 41 keys, 10 futures, the line numbers.
- `a397c358` adds the pins, green on the old code: the exact 41-key set (`effects-and-co-effects-are-shared-maps-test`), `dispatch-later-keeps-the-callers-bindings-test` and `rig-flush-dispatches-then-even-when-the-wait-fails-test`.
- **Phase 1, `bbd0f7a1`.** NEW `laser-show.events.effects.timers`: `schedule!`, `effect-dispatch-later`, and the gesture alarm moved there unchanged (`!gesture-alarm`, `effect-gesture-alarm`, `dispose-gesture-alarm!`). One daemon thread, `laser-show-timers`, made with `worker/daemon-factory`; the `laser-show-gesture-alarm` thread is gone. An entry without a number `:delay-ms` throws before any timer is set, so a vector with one bad entry sets none. `app/stop!` calls `timers/dispose-gesture-alarm!`. The `Thread/sleep` exemption for `events.core` is gone. `dispatch-later-takes-a-vector-test` lost its empty-vector block and its 30 ms sleep, because the recorder in `dispatch-later-runs-on-the-scheduler-test` now checks that. Red first: six failures in the two NEW tests (the commit body lists them).
- **Phase 2, `508b162f`.** NEW `laser-show.events.effects.async/submit!`, with § 7's contract. The ten futures are gone: one went to the scheduler in phase 1, and nine are now pool tasks. The four FX effects use `:on :fx`. `events.core` has two effect catches left (`try-open`, `:dev/reload`), plus the pipeline's two and `flush!`'s. `rg future src/laser_show/events/core.clj` finds only docstrings. Red first: `a-scan-that-throws-an-error-still-ends-test` timed out, and `a-recent-read-that-throws-an-error-is-logged-test` logged nothing. The kondo ban was red first too: a planted `future` in core and one in `timers` linted clean before the ban, and error after it.
- **Deviations:**
  - The pool's threads are all named `laser-show-effects`, not `laser-show-effect-<n>`: `worker/daemon-factory` gives every thread one name (the brief says to reuse it), and the log line names the task.
  - `:on` is required (`:pool` or `:fx`), not `:pool` by default (AGENTS.md § Defaults). `:done` and `:failed` may be nil, which dispatches nothing.
  - A throw in `:done` or `:failed` is logged as "Effect <task> couldn't make its event"; a throw in `dispatch` is logged as § 7 says.
  - The `:recent/read` "no catch" bug from the status report was out of date: `b9038680` had added a `catch Exception`. What was still live was an `Error` lost without a log line, and that is what the red test pins. A failed read still dispatches nothing, so the menu keeps its list.
  - `:ilda/read` had no catch: an `Error` there now reports `{:error "Couldn't read <path>: <class or message>."}` through `:on-result`.
  - `:system/open-folder` reads its opener when the effect runs, not later on the pool thread.
  - The `rig-flush` pin's log assertion now names `events.effects.async` and the throwable, because the line moved there.
  - The FX-thread `fx/on-fx-thread` and `runLater` kondo messages, and AGENTS.md's kondo-bans line, name `events.effects.async/submit!`.
- **Tests run** (focused, per AGENTS.md § Parallel Agents): `-n laser-show.events.core-test`, `-n laser-show.events.effects.async-test` (5 NEW), helpers, history handlers, open-recent, save-state-debug, ilda, menu-system, menu-file, addons, rekordbox-import, projector handlers, routing-contract, `every-effect-key-is-registered`, docs-test and comments-test. Headless UI: `reentry-test/dispatch-later-runs-on-the-agent-test`, `notice-goes-by-itself-after-6-s-test`, and `-n` app-lifecycle, clipboard, addons-settings, main-window and menu-bar. Also kondo on `src test scripts` and the reflection check (core stays at 1, and the new files have none). Left for the integrator: the full unit and UI suites.
- **Not done here:** phases 3–6. The reflection warning still counted for `events/core.clj` (baseline 1) is phase 3's.
