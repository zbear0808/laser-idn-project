# The pure directories hold no runtime: show time's clock state moves to services

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** none   **Supersedes:** none   **Related findings:** audit A1, A2, A3, A4 (A6, A7 in § 9); review 03 #15 and QW8 (item 3.10: this plan deletes `modulation_diagnostics.clj` and exempts `effects.clj`'s reports), 02 #17 and Q7 (item 3.10: the handler half stays tech-debt/02's), 03 MR3 (its cache key moves home with `!runtime`)

Paths are under `src/laser_show/` unless they start with `test/`, `.clj-kondo/` or `plans/`. **NEW** marks what doesn't exist yet. *Read* means read at `70b87435`; *Ran* means run there.

## Start here

- **Tier 1** by the path rules (`.agents/rules/planning-guide.md` § How much plan): nothing touches a saved file (rule 1), a wire format (2) or an outside API (3), and no safety-stage file or function is edited (5). The rule that comes closest is 4, the engine lifecycle. Phase 1 moves the code every engine waits on (`frame-signal`, `await-tick`) without changing it, so open, send, close, stop and config resend behave as they do now. It still takes rule 4's proof: the output-runtime walk at 200 seeds.
- **What changes:**
  - The show clock's runtime leaves `animation/show_time.clj` for **NEW** `services/ticks.clj`. That is show time between ticks, the newest tick, and the monitor engines wait on.
  - The routing debug's two atoms leave `routing/` for `laser-show.dev-config`, where IDN Stream Logging's flag already lives.
  - kondo then keeps runtime requires, atoms, locks and clock reads out of the pure dirs.
  - Phase 3 also did one step of review 03 QW8 (item 3.10), ahead of the rest: `animation/modulation_diagnostics.clj` and `modulation/any-param-requires-per-point?` are deleted (consolidation wave 3, `consolidation2/misc` `725ab8e8`, D2).
- **Phases:** 05-ticks (M), 05-routing-debug (S), 05-gate (S). They run in that order, by one agent (§ 10).
- **Safety:** phase 1 changes one call in `create-projector-frame-provider` (`backend/multi_engine.clj:278`). That function calls the safety-listed `projector-frame` and sends dark when the clock stalls. The change is a refactor that leaves the safety assertions alone, but it sits beside the list, so it asks for the owner's yes (decision 5).
- **Next is** phase 1, step 1: the pins (§ 8). Read these first: `animation/show_time.clj:594-715`, `services/show_clock.clj:272-333`, `backend/streaming_engine.clj:541-575`, and § 7's rename table.

## Decisions for the owner

"All ★" is a complete answer. Alternatives are argued in § 9.

| # | Question | ★ Recommended | Other options | Needed by |
|---|---|---|---|---|
| 1 | May pure code require `state.extractors`? | Yes. Its functions are pure lookups, with defaults, over the state they are given (`state/extractors.clj:17` requires only `animation.chains`). The gate allows it, and AGENTS.md says so | No: inline the lookups | 05-gate |
| 2 | Help ▸ Zone Routing Debug | Keep the item. Its flag and its once-per-Play memory move to `laser-show.dev-config`, beside IDN Stream Logging | Delete it with its two log points; show it in dev mode only | 05-routing-debug |
| 3 | `animation/effects.clj` reports output errors from inside the chain (03 #15) | The gate exempts that one namespace and cites 03 #15. A later plan, after frame-copying/2, has the chain return its failures | Change the chain now | 05-gate |
| 4 | How far the gate reaches | Requires, plus `atom`, `locking` and clock reads, outside the 4 registry and cache namespaces it lists | Requires only | 05-gate |
| 5 | Phase 1's call beside the safety stage (`multi_engine.clj:278`) | Yes, as a refactor. Its commit carries `Safety-reviewed: a call moved namespace; no safety assertion changed (tech-debt/05 D5)` | – | 05-ticks |

## 1. Current behaviour

**Show time's runtime lives in a pure dir** (A2, *Read*). The audit's `:629-709` is `:594-715` at this commit.
- `animation/show_time.clj:75-86` `!runtime`: the clock thread writes it (`services/show_clock.clj:312`, `:331`). `show-clock/start!` (`:383`) and `app/start-test!` (`app.clj:446`) reset it.
- `:601-620`: `monitor`, `!snapshot`, `tick-counter` (an `AtomicLong`, imported at `:53`) and `!clock-running?`.
- `:622-648`: `publish!`, `latest` and `reset-runtime!`.
- `:673-715`: `set-clock-running!`, `newest-tick`, `max-wait-ns`, `await-tick` (`locking` at `:696`, `System/nanoTime` at `:698`, `.wait` at `:704`) and `frame-signal`, whose docstring names `streaming-engine/create-engine` (`:709`).
- Four arities read `!runtime` themselves: `active-runs [state]` (`:552`), `global-clock` (`:571-574`), `global-beats []` (`:578`) and `chase-id [k]` (`:590`).
- **Why it lives there:** readers needn't require the clock thread, "which itself needs frame-service and events.core" (`:8-10`). `show_clock.clj` requires `backend.multi-engine` (`:53`) and `events.core` (`:56`), so neither of those could require `show_clock.clj` without a cycle.
- **How engines wait:** `multi_engine.clj:329` hands `frame-signal` to every engine, whose loop calls its `:running?`, `:await` and `:tick` (`streaming_engine.clj:551`, `:570`, `:575`). The frame provider reads `latest` and sends dark once a tick is older than `STALE_MS` (`multi_engine.clj:278-282`).
- **The output-runtime walk runs `await-tick`** (*Read*): its clock publishes with `publish!` and switches `set-clock-running!` (`test/laser_show/backend/output_runtime_walk_test.clj:294`, `:308`), and its engines come from `create-engine-for-projector` (`backend/output_runtime.clj:162`), so that clock paces them.

**What show-time requires** (A1 confirmed, *Read*):
- `backend.output-errors` (`:47`), for `message` alone (`:229`, `:296`). That function turns a Throwable into text and is pure (`backend/output_errors.clj:33-44`).
- `state.extractors` (`:50`), for `ex/resync-rate` (`:222`) and `ex/bpm` (`:484`). The audit's list missed both of these uses. `vibes/engine.clj:47` requires `state.extractors` too.

**The routing debug** (A3 confirmed, *Read*):
- `routing/zone_effects.clj:13-14` keeps two atoms made with `def`. A dev reload therefore resets the flag to off while `[:debug :zone-routing-debug?]` still says on. `log-once` writes the log (`:30-46`).
- Nothing in `routing/` uses it. `services/frame_service.clj:276` and `:467` log through it. Help's toggle calls `enable-routing-debug!` and `disable-routing-debug!` inside its handler (`events/handlers/menu.clj:594-595`); the item ships in the app, not only in dev mode (`views/components/title_bar.clj:212-215`). Play calls `reset-zone-debug!` (`events/handlers/timing.clj:82`).
- Its IDN counterpart already lives in `dev_config.clj:22-38`, made with `defonce`.

**Caches** (A4 corrected, *Read*):
- `routing/rig.clj:428-447` `!each-laser` and `:563-584` `!refs` hold one entry each, keyed by `identical?` `[:projectors]` and `[:rig]`. That is everything they read: `rig-inputs` also reads `[:zone-groups]` for `:groups` (`:271-285`), but neither `map-lanes` nor `compute-refs` (`:548-561`) uses `:groups`.
- `routing/targets.clj:230-251` `!track-cache` holds 8 entries keyed by `identical?` tracks, newest first. A hit doesn't reorder, so it evicts first in, first out; it isn't the LRU the audit called it.
- **Thread safety:** each lookup derefs once and returns an entry only if that entry's keys are the caller's own. A race can only recompute; it never returns another state's value.
- **Who calls them:** the rig caches, the event and FX threads (`vibes/library.clj:99`, `:107`, `:167`, `:495`, `:572`; `events/handlers/zone_maps.clj:122`; `subs.clj:1350`), so the comments' "the engine threads" (`rig.clj:432`, `:565`) is wrong. The tracks cache, the clock thread (`frame_service.clj:481`) and the editors (`targets.clj:289`, `:330`, `:526`).
- `deps.edn` brings `org.clojure/core.cache` for cljfx contexts (`state/core.clj:35`), which keys by `=`. `core.memoize` isn't on the classpath (`.cpcache`).

**The gate today** (*Ran*: kondo 2026.10.26 with § 4's config, over the pure dirs):
- `.clj-kondo/config.edn:59` puts animation, timeline, routing, vibes and djlink in `pure-code`. `triggers/` isn't in it, and its four files require nothing.
- `:81-82` bans `state.core` and `device-io` (`:64`), a list of device namespaces.
- **Runtime requires in pure dirs:** `show_time.clj:47`; `animation/effects.clj:36` (`report!`, `ok!` and `failing?` at `:333-335`, `:419`, `:468-471`, `:527-530`); `routing/rig.clj:35`, `output.scan-rate`, which is pure over a driver's data on purpose (`output/scan_rate.clj:1-9`).
- **Atoms, locks and clock reads:** `show_time.clj` (above); `zone_effects.clj:13-14`; `animation/modulation_diagnostics.clj:27-32` and `:57`, a file nothing required (03 #15; deleted in consolidation wave 3); and the registries and caches, `animation/effects.clj:69`, `animation/modulator_registry.clj:18-39`, `rig.clj` and `targets.clj`.

## 2. Root cause

`services/` had no leaf namespace, so the state that every thread shares went into the one pure namespace they all already required. The gate lists device namespaces by name (`:64`) and checks only requires, so state, locks and clock reads in a pure dir pass lint. The routing debug stayed in `routing/` when zones Z4 moved the routing to `routing/targets.clj` (`zone_effects.clj:2-5`).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The runtime code, `show_time.clj:75-86`, `:601-648`, `:673-715` | Moved verbatim to `services/ticks.clj`, with the same names and the same lock discipline |
| `show-time/initial-runtime` (`:58-73`), `request-ids` (`:117-123`), `pulses/seed` (`animation/pulses.clj:44-49`) | The NEW pure `fresh-runtime`. It also replaces the private copy in `test/laser_show/test_support/contact_sheet.clj:206-214` |
| `output-errors/message` (`output_errors.clj:33-44`) | Its body becomes `common.util/error-message`, next to `u/exception->map` (`common/util.clj:198`) |
| `laser-show.dev-config` (`dev_config.clj:22-38`) | The zone routing flag and memory join IDN Stream Logging's flag |
| `rig/cached-routing` (`rig.clj:534-542`) | Unchanged: the pure pattern, a cache passed in and out and kept in `!runtime` |
| kondo's `:ns-groups`, `:discouraged-*` and per-namespace overrides (`config.edn:56-111`, as `laser-show.ui-test.testfx` does at `:77`) | The gate |

## 4. Changes per namespace

### Phase 1 · `tech-debt/05-ticks`
- **`laser-show.services.ticks` (NEW):**
  - **Holds:** `!runtime`, `publish! [snapshot]`, `latest []`, `reset-runtime! ([] [state])`, `set-clock-running! [running?]` and `frame-signal`, plus the private monitor, `!snapshot`, `tick-counter`, `!clock-running?`, `newest-tick`, `max-wait-ns` and `await-tick`.
  - **`reset-runtime!`** sets `!runtime` to `(show-time/fresh-runtime state)` and clears `!snapshot`.
  - **Requires** only `animation.show-time`.
  - **Why a new namespace, not `show_clock.clj`:** its readers include `multi_engine.clj` and `events/core.clj`, which `show_clock.clj` requires (`:53`, `:56`), and performance-recording R1 and P1 reshape `render`, `render-cue` and `tick!`.
- **`laser-show.animation.show-time` (existing):**
  - **Loses:** the moved code, the four implicit arities, `global-clock`, the `AtomicLong` import and its `backend.output-errors` require.
  - **Gains** NEW `fresh-runtime [state]`. `:229` and `:296` call `u/error-message`.
  - **Docstrings** (the namespace's, `:1-44`, and `global-beats-at`'s, `:655-662`) say where the runtime lives now.
  - **Untouched:** `step` (`:452-494`), `djlink-inputs` (`:528-543`), `STALE_MS`, `stale?` and `global-beats-at`.
- **`laser-show.common.util` (existing):** NEW `error-message [e]`, the body of `output_errors.clj:33-44`.
- **`laser-show.backend.output-errors` (existing):** `report!` (`:70`) calls `error-message`, and `message` goes.
- **Callers**, renamed by § 7's table: `show_clock.clj:52`, `:295`, `:312`, `:316`, `:331`, `:383`, `:388`, `:399`; `multi_engine.clj:34`, `:278`, `:329`; `output_runtime.clj:169`, `:184`; `events/core.clj:111`, `:591-593`; `input/link.clj:62`, `:338`; `frame_service.clj:36`, `:465`; `views/components/clock_view.clj:18`, `:70`; `app.clj:28`, `:446`.
- **Docstrings that name the moved code:** `show_clock.clj:26`, `multi_engine.clj:12-13` and `:255-257`, `streaming_engine.clj:162`, `output_runtime.clj:157`, `events/core.clj:587`, `clock_view.clj:4`, `state/domains.clj:55` and `:66`, `animation/pulses.clj:47`.
- **AGENTS.md:** the `services/` row of the directory table names `ticks.clj`.

### Phase 2 · `tech-debt/05-routing-debug`
- **`laser-show.dev-config` (existing):**
  - NEW `zone-routing-debug? []` and `set-zone-routing-debug! [on?]`. The one setter replaces `enable-routing-debug!` and `disable-routing-debug!`, the way `set-idn-stream-logging!` works.
  - NEW `reset-zone-routing-log! []`, `log-once*` and the `log-once` macro.
  - Both atoms are made with `defonce`.
- **`laser-show.routing.zone-effects`:** deleted.
- **Call sites:** `frame_service.clj:43`, `:276`, `:467`; `menu.clj:11`, `:594-595`; `timing.clj:24`, `:82`. If tech-debt/02 has already turned the last two into effects, the effect bodies change instead (§ 10).

### Phase 3 · `tech-debt/05-gate`
- **`.clj-kondo/config.edn`**, in this shape (*Ran*):

```clojure
;; :ns-groups (pure-code gains triggers; two NEW groups)
{:filename-pattern "(^|[/\\\\])src[/\\\\]laser_show[/\\\\](animation|timeline|routing|vibes|djlink|triggers)[/\\\\]" :name pure-code}
{:pattern "^laser-show\\.((backend\\.(?!output-errors$))|services\\.|idn\\.|input\\.|output\\.(?!scan-rate$)|profiling\\.)|^laser-show\\.(dev-config|events\\.core|common\\.timing)$" :name runtime-layer}
{:pattern "^laser-show\\.backend\\.output-errors$" :name output-error-log}
;; :config-in-ns: runtime-layer replaces device-io here (it covers it); each message names the replacement
pure-code {:linters {:discouraged-namespace {app-state {…as today} runtime-layer {…} output-error-log {…}}
                     :discouraged-var {clojure.core/atom {…} clojure.core/locking {…}}
                     :discouraged-java-method {java.lang.System {nanoTime {…} currentTimeMillis {…}}}}}
;; The registries and identity caches pure code may keep; effects' reports wait for review 03 #15
laser-show.animation.effects {:linters {:discouraged-namespace {output-error-log {:level :off}}
                                        :discouraged-var {clojure.core/atom {:level :off}}}}
laser-show.animation.modulator-registry, laser-show.routing.rig, laser-show.routing.targets: {:discouraged-var {clojure.core/atom {:level :off}}}
```

- **What it flags** (*Ran* at `70b87435`):
  - **Today:** `show_time.clj:47` (the output-errors require), `:86`, `:616`, `:620` (atoms), `:627`, `:677`, `:696` (`locking`) and `:698` (`nanoTime`); `zone_effects.clj:13` and `:14`; `modulation_diagnostics.clj:28` and `:57` (that file is deleted now).
  - **After phases 1 and 2 and the deletion below:** nothing.
  - **Never flagged:** `effects.clj:36` (exempt), `rig.clj:35` (`scan-rate`), `state.extractors` and `events.helpers`.
  - **Probes** in a scratch pure dir: every banned require, `atom`, `locking`, `nanoTime` and `currentTimeMillis` is flagged, and the existing `swap-state!` ban still applies.
- **Deleted already:** `animation/modulation_diagnostics.clj` (03 QW8: nothing required it), with `modulation/any-param-requires-per-point?`, its only src caller (consolidation wave 3, `725ab8e8`). Its kondo hits above are gone.
- **Fixes** the comments at `rig.clj:432` and `:565` to say "the event and FX threads".
- **AGENTS.md's dependency-direction line:** the pure dirs are animation, routing, timeline, vibes, djlink and triggers. They don't require the runtime (backend, services, input, idn, output, profiling, `dev-config`, `events.core`, `common.timing`) or `state.core`. They keep no atom, lock or clock read beyond the registries and caches the kondo config lists. They may read `state.extractors`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `ticks/!runtime`: the same value and keys as `show-time/!runtime` today. R1, P1, 03 MR3 and audition add keys through `step` and `initial-runtime` | runtime atom, `services/ticks.clj` | the show clock thread (`show-clock/tick!`); reset by `show-clock/start!` and `app/start-test!` | no |
| The newest tick, its counter, the running flag, the monitor | runtime, `services/ticks.clj` (private) | `publish!` (clock thread); `set-clock-running!` (`start!`, `stop!`); `reset-runtime!` clears the tick and never the counter | no |
| The zone routing flag and the logged keys | runtime atoms (`defonce`), `laser-show.dev-config` | Help's toggle (`menu.clj:587-597`) and Play (`timing.clj:78-83`): handler calls today, effects after tech-debt/02 | no |
| `[:debug :zone-routing-debug?]` | app state, session; unchanged, and undeclared (02 #15) | `:help/toggle-zone-routing-debug` | no |

## 6. Events and effects

No event or effect key is added or removed.

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:help/toggle-zone-routing-debug` | yes, `menu.clj:663` | `title_bar.clj:215` | No: it calls the setter (`:594-595`). tech-debt/02 (02 Q7) makes it return an effect |
| `:transport/play` | yes, `timing.clj:452` | `views/toolbar.clj:57`, `title_bar.clj:154`, and a `:dispatch` in `vibes/engine.clj:511` | No: it clears the log memory (`:82`). tech-debt/02 makes it return an effect too |
| `:show-clock/read` (`events/core.clj:580-595`, registered at `:1221`) | yes | handlers, e.g. `timing.clj:212` | It's an effect. It reads `@ticks/!runtime` through show-time's pure arities |

## 7. Data examples and invariants

**Rename table** (phase 1). Each file that uses a new name requires `[laser-show.services.ticks :as ticks]` and drops a `show-time` require it no longer needs.

| Before | After |
|---|---|
| `show-time/` `!runtime`, `publish!`, `latest`, `reset-runtime!`, `set-clock-running!`, `frame-signal` | `ticks/` with the same name |
| `(show-time/global-clock)` | `(:global @ticks/!runtime)` |
| `(show-time/global-beats)` · `(show-time/chase-id k)` · `(show-time/active-runs s)` | the same call with `@ticks/!runtime` passed as the runtime |
| `output-errors/message`, `oe/message` | `u/error-message` |

**`show-time/fresh-runtime`:**

| state | result |
|---|---|
| `nil` | `initial-runtime` (`:applied {}`, `:pulses {}`) |
| `{:playback {:requests {:restart {:id 7} :align {:id nil}}}}` | `initial-runtime` with `:applied {:restart 7}` |
| `{:playback {:pulses {:hit {:id 3 :held? true}}}}` | `initial-runtime` with `:pulses {:hit {:id 3}}` |

**`u/error-message`**, pinned today by `test/laser_show/backend/output_errors_test.clj:12`:

| e | text |
|---|---|
| `(ex-info "E-stop active" {})` | `"E-stop active"` |
| `(ex-info "" {})` | `"clojure.lang.ExceptionInfo"` |
| `(java.net.SocketException. "Network is unreachable")` | `"java.net.SocketException: Network is unreachable"` |
| `(NullPointerException.)` · `"No host"` | `"java.lang.NullPointerException"` · `"No host"` |

**`ticks` over time:** `publish!` a, then `publish!` b gives ticks n and n+1. `reset-runtime!` makes `(latest)` return nil. Another `publish!` gives n+2: the counter never resets, so a tick an engine has already seen stays older than every later one.

**`dev-config` over time:** with the flag off, `(log-once k msg)` logs nothing and evaluates neither k nor msg. With it on, three calls with one k log once. After `reset-zone-routing-log!`, it logs once more.

**Invariants:**
1. Frames don't change. The rig-shows golden stays green, and the contact sheets are byte-identical.
2. Engines wake on the same ticks: one monitor, one counter, and `await-tick`'s body unchanged.
3. `step` and every other pure function in `show_time.clj` returns what it does today.
4. Help's toggle and Play log as they do today, and the app-state key is the same.
5. After phase 3, no pure-dir file requires the runtime, holds an atom, locks or reads a clock, apart from the 4 listed namespaces.

## 8. Tests

**Phase 1.**
- **The pins go in first, green at the base, written against `show-time`.** The move then switches only their requires.
  - NEW `laser-show.services.ticks-test/tick-numbers-outlast-a-reset-test`: the ticks example in § 7.
  - NEW `laser-show.services.ticks-test/await-returns-on-each-exit-test`: a waiter with a 2 s deadline returns well inside it on each exit: a new tick, its own deadline, `set-clock-running!` flipping, and `keep-waiting?` going false. The `:each` fixture calls `set-clock-running! false` and `reset-runtime!` before and after.
  - NEW `laser-show.animation.show-time-test/fresh-runtime-is-what-a-start-resets-to-test`: § 7's table, checked through `reset-runtime!` at the pin and through `fresh-runtime` after the move.
  - NEW `laser-show.common.util-test/error-message-says-what-a-driver-said-test`: the assertions of `output_errors_test.clj:12-20`, which leaves with `message`.
- **Green before and after, with only the rename:**
  - `show-time-test`, e.g. `nil-request-ids-never-apply-test` (`:259`), `a-malformed-cue-stops-only-itself-test` (`:685`), `global-beats-at-runs-the-last-tick-on-test` (`:1452`) and `a-malformed-follower-stops-only-itself-test` (`:1604`);
  - `show-clock-test` `:195`, `:253`, `:286`, `:547`, `:581`, `:619`;
  - `streaming-engine-test` `engine-sends-once-per-tick-test` (`:298`), `:310`, `:351`, `frame-signal-loses-no-wakeup-test` (`:360`), `:385`, `:413`, `:543`;
  - `multi-engine-test` `stale-snapshot-sends-an-empty-frame-test` (`:442`), `:1013`, `same-tick-same-frame-test` (`:1074`);
  - `laser-show.routing.rig-shows-test`'s golden test (`test/laser_show/routing/rig_shows_test.clj`) and `contact-sheet-test/cue-sheet-writes-only-its-png-test` (`:300`);
  - `link-test`, `cdj-follow-test`, `output-lifecycle-test`, `templates-test`, `reactions-test`, `pulses-test`, `scorecard-test` (run only; this plan makes no speed claim) and the events `core-test` and `timing-handlers-test`;
  - the headless UI namespaces `rig-card-test`, `step-grid-test`, `timeline-editor-test`, `timeline-visual-test`, `zone-patterns-test` and `rekordbox-import-test`.
  - These are the 21 test files the rename touches; `streaming_engine_test.clj` has 32 sites and `multi_engine_test.clj` 22.
- **Before merging, alone on the machine:**
  - `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`, in the background;
  - `clj -M:mac-arm:test-timing ticks-advance-cues new-tick-goes-out`;
  - kondo, `clj -M:mac-arm:reflection` (`services/` allows no reflection) and `laser-show.docs-test`.

**Phase 2.**
- **Pins first, green on the old code.** They run through `events/event-handler`, so they hold whether the handlers call the setter or return effects.
  - NEW `laser-show.events.menu-system-handlers-test/zone-routing-toggle-switches-the-log-test`: two toggles turn the flag and `[:debug :zone-routing-debug?]` on, then off.
  - NEW `laser-show.events.timing-handlers-test/play-starts-a-fresh-zone-routing-log-test`, using `clojure.tools.logging.test`.
- **The old test file goes:**
  - `zone-effects-test/log-once-is-lazy-test` (`test/laser_show/routing/zone_effects_test.clj:25`) moves to NEW `laser-show.dev-config-test/log-once-is-lazy-test`.
  - The file is then deleted. Its `evaluate-zone-test` repeats `zone-routing-integration-test/evaluate-zone-test` (`test/laser_show/routing/zone_routing_integration_test.clj:163`).
- **Also run:** `frame-service-test` and `show-clock-test`.

**Phase 3.**
- NEW `laser-show.routing.rig-test/rig-caches-answer-for-their-own-state-across-threads-test`: two states and two threads make 1,000 calls each to `refs-for` and `each-laser-lanes`. Every answer equals the single-threaded answer for its own state. Run it with `refs-for-is-cached-by-identity-test` (`:180`) and `each-laser-lanes-are-cached-by-identity-test` (`:194`).
- NEW `laser-show.routing.targets-test/track-targets-answer-for-their-own-tracks-test`: nine trees evict the first, in first-in, first-out order, and every answer is still right across two threads. Run it with `track-targets-walk-folders-test` (`:170`).
- kondo over `src` and `test` is clean, and the scratch probe from § 4 is flagged.

**Contact sheets, every phase.** Use `cue-sheet!` (`test/laser_show/test_support/contact_sheet.clj:379`) on a grid cue and a timeline show, on a three-laser rig, before (on the phase's base) and after. Write them to `debug-output/tech-debt-05/<phase>-<cue>-{before,after}.png`; `cmp` must find them byte-identical.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor. The code moves verbatim and nothing is rewritten. Its seam is narrow (the callers in § 4), and its pins pass on the old code first.
- **Not `show_clock.clj`:** the cycles in § 1, and R1 and P1 own its render. **Not `backend/`:** views, `events.core` and Link read the runtime too.
- **The implicit arities aren't kept:** they hide a global read inside a pure namespace. `STALE_MS`, `stale?` and `global-beats-at` stay in show-time: they are pure over a value, and moving them would touch five views for nothing.
- **`error-message` isn't injected into `step`:** `step`'s signature belongs to R1 and P1. **`output-errors/message` isn't kept as a delegate:** that would give one rule two names.
- **D1, inline the lookups:** this would copy `resync-rate`'s default (`extractors.clj:119-122`).
- **D2's other options:**
  - **Delete the item:** that removes a Help item the app ships.
  - **Dev mode only** (`title_bar.clj:219`): the flag still needs a home.
  - **A logger injected into the render context:** that touches `frame_service.clj`'s render context, which T1, R1 and frame-copying/5 are changing.
- **D3, change the chain now:** frame-copying/2 rewrites every effect, so this collides with it.
- **D4, requires only:** that leaves "no runtime in pure dirs" to code review.
- **Caches:**
  - **Kept as they are:** AGENTS.md allows caches in pure dirs, and § 1 shows these are correct.
  - **No shared helper:** there are three sites in two shapes, one key against two. A helper taking a variable number of arguments would allocate once per cue on the clock thread (`frame_service.clj:481`). That cost is *unverified*, and the helper isn't worth it.
  - **No `core.cache`:** it keys by `=`, which hashes whole projector and track trees.
  - **A known limit, *unverified*:** more than 8 timeline shows with tracks in one tick would miss every lookup. An LRU wouldn't help a cyclic pattern either.
- **Found and not gated; each is its own change:**
  - Pure dirs require `events.helpers` and handler helpers (`vibes/engine.clj:44-45`, `vibes/faders.clj:17`, `vibes/reactions.clj:22`, `timeline/model.clj:34`).
  - `vibes/engine.clj:526` reads the wall clock through `h/current-time-ms` (`events/helpers.clj:12-19`). That is tech-debt/02's.
  - `vibes/library.clj:26` requires `state.domains`, which requires `state.core` (`state/domains.clj:17`). kondo only sees direct requires.
- **A6 and A7 wait for frame-copying/2.** A6 is the four registry atoms in `animation/`; A7 is the point accumulation repeated in `effects/points.clj` and `shape.clj`. The gate names the registries, so merging A6 only edits that list. Review 03 MR2's LUT cache in `effects/curves.clj` would add its namespace to the list the same way.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| 1 | `tech-debt/05-ticks` | `services/ticks.clj`; `show_time.clj` outside `step` and `djlink-inputs`; the renamed lines | § 8 phase 1 | `performance-recording/build`; before R1 branches |
| 2 | `tech-debt/05-routing-debug` | `dev_config.clj`, `zone_effects.clj`, its call sites | § 8 phase 2 | lane 1 (`frame_service.clj:465` and `:467` are adjacent lines); before tech-debt/02's toggle effects |
| 3 | `tech-debt/05-gate` | the `pure-code`, `runtime-layer` and `output-error-log` entries; `modulation_diagnostics.clj` (done in wave 3); the `rig.clj` comments; the AGENTS.md line | § 8 phase 3 | lanes 1 and 2 |

**Seams.** Whoever merges second resolves. Each is a one-symbol or docstring edit unless noted.
- **performance-recording:** R1 and P1 edit `show_time.clj` (`apply-request`, `reconcile-runs`, `advance` near `:229`, `step`, `initial-runtime`) and the publish form in `tick!` (`show_clock.clj:316`). Their plans cite `show-time/!runtime` and the snapshot's docstring, which now live in `ticks.clj` as the docstrings of `!runtime` and `!snapshot`. `performance-recording/build`, active now, edits `frame_service.clj` beside `:465` and `:467`, and `state/domains.clj` beside `:55` and `:66`.
- **frame-copying:** phase 5 owns `frame_service.clj`. Phase 2 owns `effects.clj`, which lane 3 exempts in the config without editing it.
- **tech-debt/02:**
  - It owns the toggle and Play call sites (`menu.clj:594-595`, `timing.clj:82`) and the `handlers` ban.
  - Lane 2 lands first, so 02's effects and ban name `dev-config/set-zone-routing-debug!`, `reset-zone-routing-log!` and `set-idn-stream-logging!`.
  - Suggestion: Play returns its effect only while `[:debug :zone-routing-debug?]` is on.
- **tech-debt/04:** `effect-show-clock-read` (`events/core.clj:591-593`): edit it wherever 04 has moved it.
- **tech-debt/06:**
  - Its files: `multi_engine.clj:34`, `:278` and `:329`, with their docstrings; `output_runtime.clj:157`, `:169` and `:184`; the docstring at `streaming_engine.clj:162`; three lines of the walk test.
  - The `frame-signal` map, `{:tick :running? :await}`, is the interface between the two plans. If 06 changes its shape, it does so in `ticks.clj`.
- **The others:**
  - tech-debt/08: `link.clj:62` and `:338`.
  - tech-debt/09: the test renames and `contact_sheet.clj:206-214`. New test names are unique to this plan.
  - tech-debt/12: `clock_view.clj:18` and `:70`.
  - tech-debt/03 and /04: `app.clj:28` and `:446`.
  - tech-debt/13: `config.edn` (its own gates), `common/util.clj` (it deletes `exception->map`), `dev_config.clj`, and `modulation_diagnostics.clj` (deleted in consolidation wave 3).
  - AGENTS.md's table: with 04 and 11.
- **UX plans** (branch `ux-review/analysis`, proposed):
  - honest-status P1 adds `status` to the same `pure-code` pattern; lane 3 keeps both;
  - audition edits `!runtime`'s docstring, now in `ticks.clj`, and `step`;
  - dark-means-dark edits Play's handler (`timing.clj:78-83`).
- **The CDJ follow gaps' G2:** `djlink-inputs` isn't touched.

## As built

Nothing yet.
