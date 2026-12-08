# As built: kondo-defstate lane

Branch `consolidation/kondo-defstate`, base `950c4b1b`.

## Commits

- `7a27d530` fix(kondo): the defstate hook names defstate as the definer, so unused-public-var's `:exclude-when-defined-by` matches the `*-initial` defs
- `7fca745d` chore(kondo): drop events.core's stale `reset-state!` exemption; the idn unused-var exclusion's reason is the spec tables

## The cause

kondo's `analyze-call` hooks don't record the hooked macro as `:defined-by` by themselves: `analyze-expression**` analyzes the expanded node with `(assoc-some ctx :defined-by (:defined-by transformed))` (clj-kondo 2026.10.26, `clj_kondo/impl/analyzer.clj:4042`), so the `def` our hook emits fell back to `clojure.core/def`. A hook can return `:defined-by` next to `:node` (the hooks doc doesn't mention it, but kondo reads it). `.clj-kondo/hooks/laser_show/state/core.clj` now returns `{:node … :defined-by 'laser-show.state.core/defstate}`. Option 1 of the brief was enough, so the macro in `state/core.clj` is unchanged and the 24 defs stay public.

## Checks

kondo analysis of `src/laser_show/state/domains.clj` (`clj-kondo.core/run!`, `:analysis {:var-definitions {:meta true}}`; script in `/tmp/kdefstate/an.clj`):

- before: `{:ns laser-show.state.domains, :name timing-initial, :defined-by clojure.core/def, :defined-by->lint-as clojure.core/def}` (this is the red run)
- after: `{:ns laser-show.state.domains, :name timing-initial, :defined-by laser-show.state.core/defstate, :defined-by->lint-as clojure.core/def}`, and the same for all 24

clojure-lsp `clj -Sdeps '{:deps {com.github.clojure-lsp/clojure-lsp-standalone {:mvn/version "2026.10.15-11.42.38"}}}' -M -m clojure-lsp.main diagnostics --project-root . --raw` (30 s):

- before: 65 `unused-public-var`, 23 of them `laser-show.state.domains/*-initial` (`timing` is quiet through its `#_{:clojure-lsp/ignore …}`; `ui`, `config`, `projector-ui` have readers)
- after: 42, none in `state.domains`. Apart from those 23 lines the output is identical

With the idn exclude removed for one run, it hides 36 vars: 31 are IDN-Stream and IDN-Hello constant tables (chunk types, service modes, tags, service types, `LINK_TIMEOUT_MS`), plus `max-points-for-size`, `service-type-name` and Hello's `ping-dac!`, `close-dac-connection!`, `abort-dac-connection!`, `discover-and-register!` and `discover-and-register-with-services!` (the last five go under D-3). So the `;;` comment now gives the spec tables as the reason.

Tests and checks:

- `clj -M:mac-arm:test state`: 221 tests, 1692 assertions, 0 failures
- `laser-show.comments-test`: 9 tests, 0 failures
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings

## Deviations

- I added no automated test for the hook. clj-kondo isn't on the test classpath (it's only in the `:kondo` alias), and adding it would be a new dependency. The red and green runs above are the analysis script's output. The callgraph lane's script (kondo analysis) can hold this check: a var defined by `laser-show.state.core/defstate` is a root.

## What's left

- `src/laser_show/state/domains.clj:32`'s `#_{:clojure-lsp/ignore [:clojure-lsp/unused-public-var]}` over `(defstate timing …)` is now redundant. This lane doesn't own that file.
- The `:discouraged-var` entries for `reset-state!` and `assoc-in-state!` go when those fns do (10-dead-state-subs.md, step 4).
