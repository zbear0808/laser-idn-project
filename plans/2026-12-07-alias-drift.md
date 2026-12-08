# Alias drift: one alias per namespace, then kondo keeps it

**Status:** In progress (sweep built at 014d297d, CI and landing next)   **Last verified against:** 39169412
**Depends on:** none   **Supersedes:** none   **Related findings:** `.agents/skills/clojure-practice/SKILL.md` §4 (alias drift, printing); no plan in `plans/` covers aliases

Tier 1: it renames aliases and changes no saved file, wire format or lifecycle.

## Start here

**As built (2026-12-07, on `alias-drift/sweep` from `39169412`):** steps 1–6 are done; step 7 (CI on the branch, landing) is the integrator's.
- `b44f27e2` adds `scripts/alias_sweep.clj`. Before it rewrites anything, it refuses a table alias that two namespaces share, or that a namespace outside the table uses. It refuses a file whose aliases would name two namespaces, and it skips namespaces whose `:config-in-ns` turns the linter off. On this tree it changed 164 files and refused none. Run again, it changes 0 (idempotent). Rerun on 3 files restored from master, it rewrote them byte for byte as the first run did.
- `014d297d` is the sweep: **82 rows** in `.clj-kondo/config.edn` at `:error`, off for `laser-show.idn.reference-test` (unchanged, Q1). It changes 169 files (51 src, 118 test), plus the config and SKILL.md §4. `dev/` needed no rename. 25 docstring lines in 15 files that named an old alias were fixed by hand, the two docstring requires (`dev_config.clj`, `contact_sheet.clj`) among them (the script's leftover report, plus a scan for `old/name` where `name` is a var of the namespace `old` used to alias). The plan's step 3 line citations had moved since `961dcba0`, and most of those comments were already gone. Continuation lines aligned to a renamed call were re-indented (274 lines). That changed only whitespace: every file reads as the same forms before and after (`read` with a stub resolver).
- The re-verify at HEAD found 80 drifting namespaces (§1). New rows: `animation.item-tree` → `item-tree`, `curve-canvas`, `keyframe-modulator-panel` → `keyframe-panel`, `keyframe-timeline` → `keyframe-timeline` (NEW), and `scale-canvas`. `events.handlers.list.helpers` is gone, so its row went with it. `spatial-canvas` keeps the approved `spatial-canvas`, though `spatial` is now the most-used (⚖ in §3). The script checked all three invariants of §3.
- The grep in SKILL.md excludes `reference_test.clj`: the oracle keeps `oc`, so without the exclude the grep would always print `laser-show.idn.output-config`.
- Checks: kondo on `src test` (0 errors, 0 warnings); the linter bites in a scratch file ("Expected cwalk instead of walk"); the grep prints nothing; the only token changes are alias tokens (checked by script); the reflection check passes. Unit: `docs-test`, `comments-test`, `child-context-retention-test`, `safety-test`, `frame-rules-test`, `fragmentation-test`, `effects-handlers-test`. Headless UI: `fixtures-test`, `grid-test`, `rig-strip-test`, `cue-chain-list-test` (55 tests, 0 failures). `clj -M:kondo --lint dev` has 9 errors in `dev/cljfx/dev/help.clj`, `dev/laser_show/dev_renderer.clj` and `dev/user.clj`. The same errors show with master's config, and none is about aliases.

## 1. Current behaviour

**80 namespaces are required under two or more aliases** in `src`, `test` and `dev` (kondo's analysis, 39169412; 76 at 961dcba0): 357 namespaces are aliased, in 586 files. `dev/` has no drift against the table below.

The skill's grep (`.agents/skills/clojure-practice/SKILL.md:50`) says 79: three false positives, and it misses nothing on this tree.
- `kind`: destructuring, `[kind :as cmd]` (`src/laser_show/backend/output_runtime.clj:380`, `src/laser_show/state/rig_file.clj:228`).
- `laser-show.dev-config` and `laser-show.test-support.contact-sheet`: a `require` inside a docstring (`src/laser_show/dev_config.clj:34` `:as dev`; `test/laser_show/test_support/contact_sheet.clj:440` `:as sheet`).
- The tree has no `:as-alias`, no prefix lists (`[laser-show.x [a :as b]]`) and no libspec split across lines: kondo's per-file (file, ns, alias) tuples (3,380) are a subset of the grep's (3,395).

How it was counted: `clj -M:kondo --lint src test --parallel --config '{:output {:format :edn} :analysis {:namespace-usages true :locals true :keywords true :var-usages true}}'`, then group `:namespace-usages` with an `:alias` by `:to`. The grep, fixed to need a dotted name (it then counts 78: the 76 plus the two docstrings):

```sh
grep -rhoE '\[[a-z][a-z0-9-]*\.[a-z0-9._-]+ :as [a-z0-9.-]+' src test dev | sort -u | awk '{print $1}' | uniq -c | awk '$1 > 1' | sort -rn
```

## 2. Root cause

Nothing checks aliases: `.clj-kondo/config.edn` has no `:consistent-alias` entry, so kondo runs it with an empty table (its default, `{:level :warning :aliases {}}`, `clj_kondo/impl/config.clj:119` in the 2026.10.26 jar that `deps.edn:262` pins). Each file picked its own, often to dodge another namespace's alias (`events`, `effects`, `h`, `ui`, `fixtures`, `walk`), so the drift clusters where two namespaces share a last segment.

## 3. The canonical alias table

Rule: the most-used alias, unless it is ambiguous or another namespace has it; then the last segment, or the last two joined. `events.handlers.X` takes `X-handlers` and `views.tabs.X` takes `X-tab` when `X` is taken, as most of them already do. After the sweep, no two namespaces in the table share an alias, no table alias is another namespace's, and no file has one alias twice (all three checked by script). ⚖ marks a judgement call (Q2). "Files" is how many files change. `laser-show.` is dropped from the names. Two rows aren't drift, `events.handlers.zone-patterns` and `views.dialogs.zone-pattern-editor`: they move off an alias a drifting row keeps. 82 rows (counts at 39169412; Notes' line citations are as at 961dcba0).

Locals: an alias never clashes with a local or a var (`output-config/x` resolves the alias even with a local `output-config` in scope), so a row's "local named" note is about readability only. `state` (alias of `state.core`, 104 files) and the handler parameter `state` live together all over the tree already.

| Namespace | Aliases (files) | Canonical | Files | Notes |
|---|---|---|---|---|
| `animation.item-tree` | `item-tree` 3, `h` 1 | `item-tree` | 1 | new since 961dcba0; `h` is `events.helpers`' |
| `clojure.pprint` | `pprint` 8, `pp` 1 | `pprint` | 1 |  |
| `clojure.test` | `t` 3, `test` 1 | `test` | 3 | ⚖ `t` is `animation.types`' (41 files); `test` is also a clojure.core name (legal: an alias never clashes with a var). `::t/each-fixtures` in `test/laser_show/ui_test/fixtures_test.clj:65,103,133` becomes `::test/each-fixtures` |
| `clojure.tools.logging` | `log` 59, `tlog` 1 | `log` | 1 |  |
| `clojure.tools.namespace.find` | `ns-find` 3, `find` 1 | `ns-find` | 1 |  |
| `clojure.walk` | `walk` 9, `cwalk` 1 | `cwalk` | 9 | ⚖ `walk` is `test-support.walk`'s (21 files), and `test/laser_show/timeline/takes_walk_test.clj:31,34` needs both. Alternative: `test-support.walk` → `twalk` (21 files) and `clojure.walk` keeps `walk` (1 file) |
| `animation.cue-timing` | `cue-timing` 54, `ct` 5 | `cue-timing` | 5 | a local named `cue-timing` in 1 of the changed files |
| `animation.effects` | `effects` 42, `registry` 2 | `effects` | 2 | a local named `effects` in 1 of the changed files |
| `animation.fit-guard` | `fit-guard` 14, `fg` 2 | `fit-guard` | 2 |  |
| `animation.modulator-evaluators` | `eval` 1, `me` 1, `mod-eval` 1 | `mod-eval` | 2 | 3-way tie; `eval` is clojure.core's, `me` is `multi-engine`'s |
| `animation.modulator-registry` | `reg` 16, `mod-reg` 2, `modulator-registry` 2, `modulators` 1 | `reg` | 5 | ⚖ kept the most-used `reg`, though it sits beside `registries` (`animation.registries`); `modulator-registry` would change 19 files |
| `animation.test-pattern` | `test-pattern` 2, `tp` 1 | `test-pattern` | 1 |  |
| `backend.multi-engine` | `me` 9, `multi-engine` 4 | `me` | 4 |  |
| `backend.output-errors` | `output-errors` 17, `oe` 8 | `output-errors` | 8 |  |
| `backend.streaming-engine` | `se` 9, `engine` 3 | `se` | 3 | `engine` is `vibes.engine`'s |
| `events.handlers.chain.helpers` | `chain-helpers` 8, `helpers` 1 | `chain-helpers` | 1 |  |
| `events.handlers.djlink` | `djlink` 3, `handlers` 1 | `djlink-handlers` NEW | 4 | `djlink` is `input.djlink`'s (9) |
| `events.handlers.effects` | `effects` 3, `effects-handlers` 1 | `effects-handlers` | 3 | `effects` is `animation.effects`' (42). Comment `test/laser_show/events/effects_handlers_test.clj:166` |
| `events.handlers.files` | `files` 1, `project` 1 | `files` | 1 | ⚖ tie with `project`; last segment |
| `events.handlers.grid` | `grid` 5, `grid-handlers` 1 | `grid` | 1 |  |
| `events.handlers.history` | `history-handlers` 6, `history` 3 | `history-handlers` | 3 |  |
| `events.handlers.input` | `input` 3, `input-handlers` 2 | `input-handlers` | 3 | ⚖ the most-used `input` is ambiguous beside the `laser-show.input.*` namespaces the same files require; keeping it changes 4 files. Comment `src/laser_show/events/handlers/vibes.clj:207` (`input/start`) |
| `events.handlers.input-mapper` | `input-mapper` 10, `mapper` 4 | `input-mapper` | 4 |  |
| `events.handlers.list` | `list` 2, `list-handlers` 1 | `list-handlers` | 2 |  |
| `events.handlers.projector` | `projectors` 3, `projector` 2, `projector-handlers` 1 | `projector-handlers` | 5 | `projectors` is the projectors tab's. Docstring `test/laser_show/events/projector_handlers_test.clj:1006` |
| `events.handlers.recording` | `recording-handlers` 2, `recording` 1 | `recording-handlers` | 1 |  |
| `events.handlers.rekordbox-import` | `rekordbox-import` 1, `rk` 1 | `rekordbox-import-handlers` NEW | 2 | ⚖ tie; `rekordbox-import` is also the CSS and dialog namespaces', `rk` is vague |
| `events.handlers.rig` | `rig` 1, `rig-handlers` 1 | `rig-handlers` | 1 |  |
| `events.handlers.shows` | `shows-handlers` 2, `shows` 1 | `shows-handlers` | 1 |  |
| `events.handlers.step-grid` | `step-grid` 3, `sg` 1, `step-grid-handlers` 1 | `step-grid-handlers` | 4 | `step-grid` stays `routing.step-grid`'s |
| `events.handlers.timeline` | `timeline-handlers` 4, `timeline` 3 | `timeline-handlers` | 3 |  |
| `events.handlers.ui` | `ui` 3, `ui-handlers` 2 | `ui-handlers` | 3 | `ui` is `ui-test.testfx`'s (54) |
| `events.handlers.zone-patterns` | `zone-patterns` 2 | `zone-patterns-handlers` NEW | 2 | one alias today; renamed so `zone-patterns` names only `routing.zone-patterns` (40 files) |
| `events.safety-guard` | `guard` 6, `safety-guard` 1 | `guard` | 1 |  |
| `idn.driver` | `idn-driver` 5, `driver` 1 | `idn-driver` | 1 | `driver` is `output.driver`'s |
| `idn.fragmentation` | `frag` 2, `fragmentation` 2, `sut` 1 | `fragmentation` | 3 |  |
| `idn.frame-rules` | `frame-rules` 3, `rules` 3 | `frame-rules` | 3 | tie; last segment. Two of the 3 files are safety tests (alias only) |
| `idn.hello` | `hello` 11, `idn-hello` 4, `idn` 2 | `hello` | 6 | Docstring `test/laser_show/events/core_test.clj:949` |
| `idn.output-config` | `output-config` 10, `oc` 8 | `output-config` | 7 (+1, Q1) | ⚖ `oc` is in 8 test files, 3 of them with a local named `output-config` (legal, readability only). `test/laser_show/idn/reference_test.clj` is an outside oracle: Q1 |
| `idn.stream` | `stream` 20, `idn-stream` 4 | `stream` | 4 |  |
| `input.events` | `input-events` 11, `events` 6, `ie` 1, `input` 1 | `input-events` | 8 | `events` is `events.core`'s |
| `input.fixtures` | `fixtures` 6, `input-fixtures` 3, `fx` 2 | `input-fixtures` | 8 | `fixtures` is `ui-test.fixtures`' (52), `fx` is `cljfx.api`'s |
| `input.osc` | `osc` 11, `osc-input` 1 | `osc` | 1 |  |
| `input.router` | `router` 17, `input-router` 7 | `router` | 7 |  |
| `input.store` | `store` 10, `input-store` 6 | `store` | 6 |  |
| `rekordbox.apply` | `apply` 2, `rk-apply` 2 | `rk-apply` | 2 | ⚖ tie; `apply` is a clojure.core name |
| `rekordbox.onelibrary` | `ol` 1, `onelibrary` 1 | `onelibrary` | 1 |  |
| `rekordbox.read` | `read` 3, `rekordbox-read` 1 | `rekordbox-read` | 3 | ⚖ `read` is a clojure.core name |
| `rekordbox.xml` | `rx` 1, `xml` 1 | `xml` | 1 | `rx` is `output.lsps-receiver`'s |
| `routing.step-grid` | `step-grid` 4, `sg` 1 | `step-grid` | 1 |  |
| `routing.zone-effects` | `ze` 3, `zone-effects` 1 | `ze` | 1 |  |
| `routing.zone-patterns` | `zone-patterns` 41, `zp` 4 | `zone-patterns` | 4 |  |
| `routing.zone-remap` | `zone-remap` 10, `zr` 1 | `zone-remap` | 1 |  |
| `services.frame-service` | `frame-service` 7, `fs` 5, `sut` 1 | `frame-service` | 6 |  |
| `state.clipboard` | `clipboard` 10, `clipboard-rules` 1 | `clipboard` | 1 |  |
| `state.core` | `state` 107, `state-core` 1 | `state` | 1 | the one `state-core` file (`test/laser_show/events/step_grid_handlers_test.clj`) has a local `state`, as most of the 104 do |
| `state.serialization` | `ser` 8, `serialization` 1 | `ser` | 1 |  |
| `test-support.strict-events` | `strict` 3, `strict-events` 1 | `strict` | 1 |  |
| `timeline.takes` | `takes` 16, `tk` 1 | `takes` | 1 | a local named `takes` in 1 of the changed files |
| `triggers.tap-tempo` | `tap` 2, `tap-tempo` 1 | `tap` | 1 |  |
| `views.components.drag-drop-cell` | `dd` 6, `dnd` 2, `drag-drop` 2, `drag-drop-cell` 2 | `dd` | 6 | `::dnd/`, `::drag-drop/`, `::drag-drop-cell/active-drag` and `#'…/open-dragboard!` in 4 UI tests change with it. Comment `test/laser_show/ui_test/cue_chain_list_test.clj:588` |
| `views.components.effect-parameter-editor` | `param-editor` 3, `effect-param-editor` 2 | `param-editor` | 2 |  |
| `views.components.grid-cell` | `grid-cell` 5, `cell` 1 | `grid-cell` | 1 |  |
| `views.components.list` | `list` 5, `list-comp` 1 | `list-view` NEW | 6 | ⚖ NEW: `list` is `css.list`'s and `clojure.core/list`; `list-comp` reads as a list comprehension. `::list/address` in `test/laser_show/views/child_context_retention_test.clj:219`; comment `src/laser_show/views/tabs/projectors.clj:703` |
| `views.components.list-dnd` | `dnd` 3, `list-dnd` 3 | `list-dnd` | 3 |  |
| `views.components.load-warning` | `load-warning` 5, `lw` 2 | `load-warning` | 2 |  |
| `views.components.slider-meters` | `slider-meters` 2, `meters` 1 | `slider-meters` | 1 |  |
| `views.components.step-grid` | `step-grid` 3, `grid-view` 1 | `step-grid-view` NEW | 4 | `step-grid` stays `routing.step-grid`'s |
| `views.components.visual-editors.curve-canvas` | `curve` 1, `curve-canvas` 1 | `curve-canvas` | 1 | new since 961dcba0; tie, last segment |
| `views.components.visual-editors.gradient-cache` | `gc` 1, `grad` 1 | `gradient-cache` NEW | 2 |  |
| `views.components.visual-editors.hue-canvas` | `hue` 1, `hue-canvas` 1 | `hue-canvas` | 1 |  |
| `views.components.visual-editors.keyframe-modulator-panel` | `keyframe-panel` 2, `kmp` 1 | `keyframe-panel` | 1 | new since 961dcba0 |
| `views.components.visual-editors.keyframe-timeline` | `kt` 1, `timeline` 1 | `keyframe-timeline` NEW | 2 | new since 961dcba0; `timeline` is `css.timeline`'s, `kt` is vague |
| `views.components.visual-editors.scale-canvas` | `scale` 1, `scale-canvas` 1 | `scale-canvas` | 1 | new since 961dcba0; tie, last segment |
| `views.components.visual-editors.spatial-canvas` | `spatial` 2, `spatial-canvas` 1 | `spatial-canvas` | 2 | ⚖ kept as the owner approved it, though `spatial` (2 files) is now the most-used: it matches `hue-canvas`, `curve-canvas` and `scale-canvas` |
| `views.components.zone-pattern-editor` | `zone-pattern-editor` 6, `zpe` 1 | `zone-pattern-editor` | 1 |  |
| `views.dialogs.cue-chain-editor` | `cue-editor` 3, `cue-chain-editor` 1 | `cue-editor` | 1 |  |
| `views.dialogs.effect-chain-editor` | `effect-editor` 3, `effect-chain-editor` 1 | `effect-editor` | 1 |  |
| `views.dialogs.zone-pattern-editor` | `zone-pattern-editor` 3 | `zone-pattern-dialog` NEW | 3 | ⚖ one alias today; renamed so the component keeps `zone-pattern-editor` (6 files). Alternative: the component takes a NEW alias (6 files) |
| `views.harness` | `h` 7, `harness` 1 | `harness` | 7 | `h` is `events.helpers`' (42) |
| `views.tabs.projectors` | `projectors` 2, `projectors-tab` 1 | `projectors-tab` | 2 |  |
| `views.tabs.zones` | `zones` 1, `zones-tab` 1 | `zones-tab` | 1 |  |

Still shared after the sweep, by namespaces with one alias each (not drift, so out of scope; the linter can't see it): `addons`, `colors`, `common`, `css`, `fx`, `gesture`, `grid-tab`, `layout`, `library`, `refs`, `registries`, `rekordbox-import`, `runner`, `shows`, `timeline`, `timing`, `title-bar`, `vibes`, `zone-maps`. Most are a `css.X` beside a view or handler `X`. A later pass can give them rows in the same table.

**Printing** (`println`/`prn` in `src/` outside `experiments/` and `(comment …)`; 49 calls, in 4 files):
- `src/laser_show/app.clj:61,63,65` (`renderer-error-handler`): **stray**. It repeats `log/error ex` (`app.clj:59`) on stderr, with `pprint` and `printStackTrace` (`:64`, `:66`). Delete it, or keep it on purpose and say why.
- `src/laser_show/animation/modulation_diagnostics.clj:90-146` (21): intentional, REPL diagnostics (the ns docstring says so). No other namespace requires it, so it may be dead code: a separate finding.
- `src/laser_show/idn/hello.clj:871-897` (5): intentional, `-main`, a CLI (its docstring says so).
- `src/laser_show/profiling/jfr_profiler.clj:153-428` (20): intentional, profiler output. `:265` and `:349` print from the JFR event stream's callback, not the caller's thread.

## 4. The sweep, as steps

1. **Table into config.** Add the 82 rows to `.clj-kondo/config.edn` as the one copy (clj-kondo `doc/linters.md#consistent-alias`; keys `:level` and `:aliases`, ns symbol → alias symbol). The check is `lint-alias-consistency` (`clj_kondo/impl/analyzer/namespace.clj:87-96`): it fires on `:as` for a listed namespace with the message "Inconsistent alias. Expected X instead of Y." It never checks that two namespaces share an alias, so §3 keeps that by hand.
   ```clojure
   :consistent-alias {:level :error
                      :aliases {clojure.test test, clojure.walk cwalk,
                                laser-show.input.events input-events, …}} ; all 82 rows
   ;; in :config-in-ns (config.edn:69), with Q1's ★:
   laser-show.idn.reference-test {:linters {:consistent-alias {:level :off}}}
   ```
2. **Rewrite** with **NEW** `scripts/alias_sweep.clj`, run as `clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}}}' -M scripts/alias_sweep.clj`. It is committed so a branch that merges master after the sweep can run it again (it is idempotent). It reads the table from `config.edn`, runs `clj-kondo.core/run!` with analysis on, and edits only the exact spans kondo reports:
   - `:as old` in the ns form (`:alias-row`/`:alias-col` of a namespace usage);
   - `old/x` calls and `#'old/x` var quotes (a var usage's `:alias` and `:name-row`/`:name-col`; 28 lines have `#'old/`, e.g. `src/laser_show/views/root.clj:242-246`);
   - `::old/x` keywords (a keyword's `:alias`): `::t/` ×3, `::list/` ×1 and `::dnd/`, `::drag-drop/`, `::drag-drop-cell/` in four UI tests. They resolve to the same keyword, because only the alias changes, not the namespace.

   It works on one file at a time: it renames every row at once, so a swap such as `effects`↔`registry` in `test/laser_show/events/effects_handlers_test.clj:8,10` works, and refuses a file whose final alias map has one alias twice. It edits from the end of the file back, checks that the text at each span is the old token before replacing it, and skips files that use no old alias.
3. **By hand**, from the script's leftover report (`old/` in comments, strings and docstrings): the 6 comments or docstrings in §3's Notes, plus `src/laser_show/dev_config.clj:34` and `test/laser_show/test_support/contact_sheet.clj:440` (docstring requires: `:as dev-config` and `:as contact-sheet`). Calls whose continuation lines were aligned to the first argument go out of line when the alias gets longer. No formatter runs here, so re-indent only where it reads badly.
4. **SKILL.md §4:** the dotted grep from §1, and "kondo's `:consistent-alias` covers the listed namespaces; the grep finds new drift".
5. **Lint:** `clj -M:kondo --lint src test dev --parallel --fail-level warning`. A missed `old/x` fails here too, as `:unresolved-namespace` (`config.edn:4`, `:error`).
6. **One commit**, `refactor: one alias per namespace; kondo's consistent-alias keeps it (plans/2026-12-07-alias-drift.md)`, with a `Safety-reviewed: alias renames only; no limit, expected value or stage changed` trailer. `test/laser_show/animation/safety_test.clj` and `test/laser_show/idn/frame_rules_test.clj` are whole-file safety stage (`.github/workflows/commit-trailers.yml:43`). It changes 169 source and test files (51 src, 118 test; 163 planned at 961dcba0), plus `config.edn`, the script and SKILL.md.
7. **CI on the branch:** `gh workflow run build-and-test.yml --ref alias-drift/sweep` (unit, UI and dev-mode suites). No sweep or timing test is called for: no behaviour changes. Land it as the `integrate` skill says, then tell each open branch: merge master, take master's side of each ns-form conflict, rerun the script, and lint.

## 5. Acceptance

- `clj -M:kondo --lint src test dev --parallel --fail-level warning` exits 0 with the linter at `:error`.
- The linter bites: in a scratch copy, `[clojure.walk :as walk]` gives "Inconsistent alias. Expected cwalk instead of walk."
- The dotted grep in §1 prints nothing.
- `git diff --word-diff=porcelain master` changes only alias tokens (`:as`, `old/`, `#'old/`, `::old/`) and the §4 step 3 lines.
- `test/laser_show/idn/reference_test.clj` is unchanged (Q1 ★).
- CI is green on the branch and then on master (`scripts/ci-failures --watch <sha>`).

## 6. Questions for the owner

- **Q1. The IDN reference test.** `test/laser_show/idn/reference_test.clj` aliases `idn.output-config` as `oc`. It is an outside oracle: CI fails any commit that touches it without an `Oracle-change:` trailer (`commit-trailers.yml:41,91`). ★ (a) Leave it out of the sweep and turn the linter off for that one namespace (step 1): it costs one exemption, and the oracle stays untouched. (b) Rename it in its own commit with `Oracle-change: alias only, no literal changed`: it costs a trailer whose meaning gets diluted. Blocks step 1.
- **Q2. The ⚖ rows** (11). The ★ is the Canonical column as written: it follows the rule, and where the rule is silent it avoids clojure.core names and the aliases of busier namespaces. The costliest alternative is `clojure.walk` (keep `walk` and move `test-support.walk` to `twalk`: 21 files, not 9). Blocks step 1.

**Answered 2026-12-07 by the owner: all ★.** Q1: (a), `reference_test.clj` stays out of the sweep, with the linter off for that namespace. Q2: the Canonical column as written, all 11 ⚖ rows. Also approved: the `Safety-reviewed: alias renames only; no limit, expected value or stage changed` trailer on the sweep commit, for `safety_test.clj` and `frame_rules_test.clj`.

## 7. Alternatives considered

- **rewrite-clj:** a new dependency, and it would have to resolve aliases again where kondo already reports every use with its position.
- **sed on `old/`:** it matches inside strings and longer names (`h/` in `math/`), and can't tell which namespace an alias names in a file that has two.
- **Sweep now:** the owner said no (Start here).
- **The linter at `:warning`:** CI's `--fail-level warning` would fail on it as well, but `:error` says what's meant.
