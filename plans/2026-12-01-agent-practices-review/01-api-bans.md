# 01. Categorical API bans

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (re-read at `d37a9449`: `src/` differs only in 2 lines of `inline_edit.clj`, and no cited line moved)
**Verdict:** KEEP (tighten)   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** The state-writer ban is the right model. Add five kondo errors for APIs that already went wrong here once; together they need one line of `src/` changed. Drop the write-up's bans on views.

## 1. The idea, for this repo

When an API has caught agents out, make kondo refuse it with a message that names the replacement, instead of adding another "never" to the instructions. The write-up aims at JavaFX threading and atoms in views. Here, background threads reach the UI only through events, and the `runLater` calls, listeners and atoms in views are FX-thread code the docs allow. What broke here instead: waiting on the FX thread, sleep pacing, I/O in handlers, and a platform-specific key in tests.

## 2. What already exists (file:line)

- **The ban.** `.clj-kondo/config.edn:11-42`: `:discouraged-var` at `:error` on the six state writers.
  - The message names the alternative.
  - Exemptions are per namespace; tests are exempt through a `:filename-pattern` group.
  - CI fails on it (`.github/workflows/build-and-test.yml:63-64`).
- **The runtime guard.** `state/core.clj:140-160` covers what kondo can't see: the REPL, tests and `resolve`.
- **How it was introduced.** It came in `94218f27`, the last step of deleted plan 02 (`git show 8723420f:plans/2026-11-20-state-integrity/02-direct-state-writes.md` §1.2, §11).
  - The 13 writer rows and 132 test lines were migrated first (`03cd7fc5`..`db372d2f`); the probes had found real losses (a lost Link connection, devices closed twice).
  - Since then, git records no hit (CI logs aren't kept there). The only ignore in `src/` is `css/list.clj:24`, for `:redefined-var`.
- **The wrappers**, the principle's other half: `:dispatch-later` (`events/core.clj:270-278`), `clock_view.clj` (every `AnimationTimer`), `applied-value`, `commit-field`, `gesture`, `list-dnd`, and the deadline waits in `common/timing.clj:39-103`.
- **Rules that are prose only:** hex colours (`.github/copilot-instructions.md:62`), `KeyCode/SHORTCUT` (`:117`), stale closures (`:51-59`).

## 3. Evidence of need

Each ban in §5 has a past failure:
- **`@(fx/on-fx-thread …)` on the event agent.** While the FX thread was busy, a BPM change queued behind a list copy waited 514–535 ms, and MIDI, OSC and vibe keys waited the same way (`plans/2026-11-13-keyboard-focus-window-lifecycle/04-phase4-clipboard.md:59`). Removed in `1113d9a4` (2026-11-21).
- **Sleep pacing.** It gave 44–48.5 fps (`plans/2026-11-16-output-runtime/05-phase5-frame-timing.md:25`). Fixed in `eba8b2f7`.
- **Handlers doing I/O and JavaFX work** (`plans/2026-11-07-improvement-review/02-events-state.md:138-144`, `05-input-triggers.md:100-107`):
  - they opened MIDI ports, bound the OSC socket and spawned futures;
  - `events/handlers/timeline.clj` held `ScrollPane`s in a `defonce` atom and mutated them through `Platform/runLater`, from `8f5aae91` to `ad190728`.

  Fixed in `797d44ef` and the timeline rewrite. None of these calls is in `events/handlers/` today, except `input_mapper.clj:28`, a router listener filed there.
- **`KeyCode/CONTROL`.** `98ac25f5` switched the UI tests to `SHORTCUT`, and the prose rule followed.
- **Prose alone doesn't hold.** The hex rule dates from `2d1f273f` (2026-01-31). Even after `css/canvas.clj` landed (`26e0f84a`), commits added 29 hex lines to `views/` (and removed 40), 6 of them in new code (`17a3ad76`).
- **Against the view bans:**
  - Every other `Platform/runLater` ever added went into a view or an `events/core.clj` effect.
  - The stale-target bugs (`517b96ed`: Delete in cell B's list deleted cell A's item) were fixed with `:user-data` and wrappers. The newest view follows that fix (`show_table.clj:305,316`).

## 4. Cost and risks here

- **Size.** About 40 lines of config and one code edit: `idn/hello.clj:851` sleeps inside a `comment` block, which kondo lints.
- **Not run.** I read clj-kondo 2026.10.26 from its jar:
  - `:discouraged-java-method` is keyed `{Class {member …}}` and uses the namespace's merged config (`clj_kondo/impl/analysis/java.clj:318-331`, `analyzer/namespace.clj:566-584`). So `:config-in-ns` exemptions work as they do for `:discouraged-var`.
  - It matches `Class/member` only. Static fields go through the same lookup (`namespace.clj:521-541`).
  - Each rule needs plan 02's red-first check: add one violation, see 1 error, remove it.
- **No kondo route** for instance calls (`.setText`), map keys (`:on-created`) or string contents: hooks fire only on var calls. Those need a grep test.
- **Escape hatch.** `#_:clj-kondo/ignore`. `src/` has one today, so new ones stand out.

## 5. Recommendation

Mechanical, in `.clj-kondo/config.edn`, each at `:error` with a message that names the replacement:
1. **`fx/on-fx-thread`.** `:discouraged-var` on `cljfx.api/on-fx-thread` and `cljfx.platform/on-fx-thread`. Message: "From an effect, call Platform/runLater and dispatch the result (`events/core.clj:464`)". Tests stay exempt through `test-code` (454 uses).
2. **Handlers.** A group `{:pattern "laser-show\\.events\\.handlers\\..*"}`:
   - `:discouraged-var` on `slurp`, `spit`, `future`, `future-call`, `send`, `send-off`, `swap!`, `reset!` and `clojure.java.io/reader`, `writer`, `input-stream`, `output-stream`, `copy`;
   - message: "Handlers are pure: return a registered effect; a worker dispatches the result";
   - exempt `…handlers.input-mapper`, or move it to `input/`.
3. **`Thread/sleep`.** `:discouraged-java-method {java.lang.Thread {sleep …}}`. Message: "Output is paced by the show clock (`common.timing`); a delayed event is `:dispatch-later`". Turn it off in `common.timing`, `events.core`, `input.gamepad`, `profiling.async-profiler` and `test-code`.
4. **`Platform/runLater`.** `{javafx.application.Platform {runLater …}}`, off for a views group, `events.core` and `app`.
5. **`KeyCode/CONTROL`.** In `test-code`, `{javafx.scene.input.KeyCode {CONTROL …}}`, off in `ui-test.testfx`.

Then shorten the matching prose to a pointer, as `copilot-instructions.md:28` does.

- **Hex colours: DEFER** until a second theme or the CSS cleanup (review row 19, `00-overview.md:37`) starts. Then migrate, and add a grep test over `views/`.
- **The rest: DROP.**

| # | Candidate ban | In `src/` today | Replacement exists | Kondo | Worth it |
|---|---|---|---|---|---|
| – | App-state writers (existing) | 0 outside the 3 owning namespaces | yes | yes, done | keep |
| 1 | `fx/on-fx-thread` | 0 | yes: effect + `runLater` + dispatch | yes, `:discouraged-var` | **yes** |
| 2 | Blocking or mutating calls in `events/handlers/` | 0 (`input_mapper.clj:28` is runtime code) | yes: effect + worker (`797d44ef`) | yes, ns group + `:config-in-ns` | **yes** |
| 3 | `Thread/sleep` outside the timing primitives | 6 lines: `events/core.clj:277`, `common/timing.clj:65`, `input/gamepad.clj:143,151`, `profiling/async_profiler.clj:65`, `idn/hello.clj:851` (in a `comment`) | yes: `common.timing`, `:dispatch-later` | yes, `:discouraged-java-method` | **yes** |
| 4 | `Platform/runLater` outside views, `events.core`, `app` | 0 | yes: dispatch, or an effect | yes | **yes** |
| 5 | `KeyCode/CONTROL` in UI tests | 0 outside `ui_test/testfx.clj:280,291` | yes: `SHORTCUT` | yes (static field, by reading) | **yes** |
| 6 | Hex literals outside `css/` | 148 lines: 126 in views, 22 stored colours or `experiments/` | partly: 16 accessors in `css/core.clj`, `css/canvas.clj` | no: grep | defer |
| 7 | Wall clock in the output path | 7, all deliberate (state's time base, start and error stamps, log throttling, discovery age) | pacing and timestamps on `nanoTime` already (`eba8b2f7`) | yes | no |
| 8 | `Platform/runLater` in views | 16 in 10 files: focus, select, layout and gesture-end deferrals on the FX thread | no: cljfx 1.10.6 has no declarative focus | yes | no |
| 9 | Native listeners, `:on-created` in views | 40 lifecycle fns (27 inline), 27 `.addListener`, 15 `.addEvent…`, 14 `.setOn…`, 15 `.setText`, in 30 files; the fast paths are by design (`7d67affb`) | partly: event props, `:user-data`, wrappers | no: grep | no |
| 10 | `atom`/`defonce` in views and css | 10 in 7 view files (gesture state, caches, test counters); 0 in css | – | yes | no |

Counts: grep at `d37a9449`. History: `git log -S`/`-G`. Plan findings: read.

## 6. Overlaps

- 02: namespace-level bans (handlers → device namespaces). This report bans calls only.
- 03: a `#_:clj-kondo/ignore` is an excuse comment.
- 16: sleep pacing and frame timing.
- 19: lint bans belong to the machinery tier.
