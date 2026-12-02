# 02. Namespace boundaries

**Status:** Review, no decisions yet   **Last verified against:** d37a9449 (0bb4814d plus 4 commits; no `ns` form changed)
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** Make the dependency directions that already hold into four kondo `:discouraged-namespace` errors. They flag 0 namespaces today. The main one, "core code never requires UI code", would have caught three core→UI edges that were later removed by hand.

## 1. The idea, for this repo

When an agent edits a directory, it should be clear what that code may depend on, and CI should fail when it reaches across. The write-up borrows Electron's process split, where a wrong import costs lag and privileges. This app is one JVM, so a view that *loads* a socket namespace costs nothing. What does cost here:

- core code that depends on views (load cycles, render code tied to UI code);
- blocking I/O on the FX thread or the event thread;
- pure code that reads global state.

The directories already exist, so nothing moves to `src/lighting/...`. The write-up's rule that timeline code has no side effects is not something kondo can check.

## 2. What already exists (file:line)

- kondo gates CI: `.github/workflows/build-and-test.yml:64` (`--fail-level error`).
- A precedent: `:discouraged-var` on app-state writes, with `:ns-groups`/`:config-in-ns` exemptions (`.clj-kondo/config.edn:13-42`, added in `94218f27`). The same mechanism is needed here.
- Boundary rules that exist only as prose:
  - `copilot-instructions.md:23` (vibes "All pure") and `:27-28` (how backend code reads and writes state);
  - `.agents/rules/planning-guide.md:24` (side effects are effects);
  - `timeline/model.clj:24-26` ("Must not require views, events or state");
  - `docs/OUTPUT_DRIVERS.md:606` (add-ons use only `laser-show.output.api`).
- The Key Directories table (`copilot-instructions.md:13-23`) leaves out `timeline/`, `routing/`, `input/`, `output/`, `idn/` and `services/`.
- Nothing checks which way dependencies point.

## 3. Evidence of need

**Checked by running:** one kondo run on `src` with the candidate rules and `:java-class-usages` analysis (263 namespaces, 1,357 requires). A Python parse of the `ns` forms found the same edges.

| Rule: who → may not require | Today | Where |
|---|---|---|
| R1 core (`events state animation timeline routing vibes idn backend output services input common triggers profiling`) → UI (`views.*`, `css.*`, `subs`) | **0** | – |
| R2 UI → device namespaces (`idn.driver/hello`, `output.lsps/discovery/addons`, `backend.streaming-engine/multi-engine`, `input.midi/osc/link/gamepad/mtc/devices`) | **0** | – |
| R3a pure (`animation timeline routing vibes`) → `state.core` | **0** | – |
| R3b pure → device namespaces | **0** | – |
| UI → engine runtime (`backend.output-runtime/-errors`, `services.*`) | 1 | `views/components/preview.clj:21` (thumbnail snapshot) |
| pure → engine runtime | 1 | `animation/effects.clj:36` (error reporter) |
| pure → `events.*` | 5 | `timeline/model.clj:31` (documented exception), `vibes/engine.clj:39-40`, `vibes/faders.clj:17`, `vibes/reactions.clj:22` |
| handlers → device namespaces | 3 | `events/handlers/input.clj:23-24`, `timing.clj:23`, all for pure state helpers |
| handlers → engine runtime | 1 | `events/handlers/output_sync.clj:11` |

**History, from git log.** Core→UI edges have happened three times:

- `events/handlers/timeline.clj` required a views namespace (`track-logic`) from `efa1f231` (2026-02-21) until `ad190728` (2026-11-11).
- `004fa4b0` and `85b44676` added the same require to `services/frame_service.clj` (the render path) and `state/persistent.clj`. The same day, `7dda99a3` moved the helpers into `timeline/model.clj`.
- `7d39db63` made `events/handlers/zone_groups.clj` require `views.dialogs.common`. `61deae2e` removed it four days later because it was about to form a load cycle.

Two more boundaries broke and have since been fixed by hand:

- Pure code reading app state (review 03 #22), fixed in `378db47e`.
- Handlers doing device I/O (review 02 #19), moved to the device worker in `797d44ef`.

**Device calls today.** Of the 45 public `!` functions in the device namespaces and `output-runtime`, views and pure code call none. Handlers call only `link/enable-link!` and `link/disable-link!`, which only `assoc` and log (`input/link.clj:556-581`).

**UI → hardware**, the write-up's main rule, has never broken here. No view uses a `java.net` or `javax.sound` class.

**Purity.** vibes has no impure calls, and timeline only `random-uuid`. animation and routing keep registries, caches and debug flags by design (`animation/effects.clj:69`, `routing/targets.clj:215-219`), plus `show_time.clj`'s runtime atom. None has a future, thread, socket or file call.

## 4. Cost and risks here

- About 20 lines of config. The run took 14 s wall time. Nothing changes in code: the four `:error` rules flag 0.
- What the rules can't see:
  - `requiring-resolve` calls (`events/core.clj:671`);
  - transitive loads: `output/driver.clj:19,22` pulls socket code into three UI namespaces, which is harmless in one JVM;
  - Java classes: kondo has no class-level linter. `:discouraged-java-method` matches only `Class/method` calls (`clj_kondo/impl/analysis/java.clj:318-330`).
- File patterns stop matching silently if a directory is renamed or added (for example `plugins/`).
- kondo matches `:filename-pattern` against the raw path (`clj_kondo/impl/config.clj:532-541`). On Windows a `/`-only pattern won't fire locally, although Linux CI still enforces it. The existing `test-code` pattern has the same gap (not checked on Windows).
- Groups keyed on namespace names would pull in tests: 10 of 135 test namespaces under core prefixes require UI code (Python parse of `test/`). That is why the groups are keyed on file paths.

## 5. Recommendation

1. **Add this to `.clj-kondo/config.edn`.** Tested as written; only the messages are new. For Windows, write `[/\\\\]` for each `/` in the file patterns.

```clojure
:ns-groups [{:filename-pattern "(^|/)test/" :name test-code}
            {:filename-pattern "(^|/)src/laser_show/(views|css)/|(^|/)src/laser_show/subs\\.clj$" :name ui-code}
            {:filename-pattern "(^|/)src/laser_show/(events|state|animation|timeline|routing|vibes|idn|backend|output|services|input|common|triggers|profiling)/" :name core-code}
            {:filename-pattern "(^|/)src/laser_show/(animation|timeline|routing|vibes)/" :name pure-code}
            {:pattern "^laser-show\\.(views|css)\\.|^laser-show\\.subs$" :name ui-layer}
            {:pattern "^laser-show\\.state\\.core$" :name app-state}
            {:pattern "^laser-show\\.(idn\\.(driver|hello)|output\\.(lsps|discovery|addons)|backend\\.(streaming-engine|multi-engine)|input\\.(midi|osc|link|gamepad|mtc|devices))$" :name device-io}]
:config-in-ns
{;; the existing entries stay
 core-code {:linters {:discouraged-namespace {ui-layer {:level :error :message "Only views, css, subs and app require UI code: move the helper to common/ or a pure dir"}}}}
 ui-code   {:linters {:discouraged-namespace {device-io {:level :error :message "Views don't touch devices or sockets: dispatch an event; its effect does the I/O (events/core.clj)"}}}}
 pure-code {:linters {:discouraged-namespace {app-state {:level :error :message "Pure code takes state as an argument: don't require laser-show.state.core"}
                                              device-io {:level :error :message "Pure code does no device or network I/O"}}}}}
```

2. **Check it:** `clj -M:kondo --lint src test --parallel --fail-level error` should report no new findings.
3. **Prompt:** add the six missing directories to Key Directories, plus one line: "Dependency direction (kondo errors): only views, css, subs and app require UI code; views and pure dirs don't require device namespaces; pure dirs don't require `state.core`."
4. **Leave the other table rows unchecked.** Their edges are legitimate helper uses or runtime reads.
5. **When the plugins plan's P1 lands,** add `plugins/` to `core-code`, and its pure namespaces (`plans/2026-11-24-plugins/01-plugin-api.md` §3–5) to `pure-code`. The SCI sandbox (§9) and the add-on API apply at runtime or to outside jars, so they need no lint.

**What would make me extend it:** a handler or view found doing device I/O again. Then add `:discouraged-var` entries for the device entry points, exempting `events/core.clj`, like the state-write rule.

## 6. Overlaps

- Mechanical checks in CI: these rules ride the existing kondo step.
- Pure handlers and the state-write discipline: R3a, and the "dispatch an event" message.
- Agent instruction files: the Key Directories fix.
