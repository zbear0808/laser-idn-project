# Review W2 quality: L4 sweep (`e2cbfb4b..ccd2ee70`)

Reviewer, read-only. Lens: quality-review plus deslop leftovers; callgraph's `internal` kind and its test.
Ran: `clj -X:callgraph callgraph-test/run` (12 tests, 38 assertions, 0 failures); `clj -M:callgraph dead` (65 rows, no `internal` row). Everything else *Read*.

## Findings (most severe first)

### should-fix 1: `:keep-public` misses macro-expansion targets that a test is the only thing keeping public
`scripts/callgraph.edn:24-28`, `scripts/callgraph.clj:292-314` (check 7/tool).
`zone-effects/log-once` expands to `(routing-debug?)` (`zone_effects.clj:40`), and `colors/let-oklab`/`let-rgb-of-oklab` expand to `srgb->linear`/`linear->srgb` (`colors.clj:100-102,124-126`); `frame_service` and `effects/color.clj` use those macros. All three stay public only because `menu_system_handlers_test:421` and `effects_pin_test:279-302` call them. If those tests change, `dead` lists them as `internal`, and making them private breaks compilation of `frame_service` and `effects/color`. The hand-kept list already names `log-once*` and `register-domain!` for the same reason, so it's incomplete by design: each new macro needs someone to remember.
Fix: in `internal`, skip a var whose same-ns users include a `defmacro` node (`(:defined-by (nodes u)) = 'clojure.core/defmacro`). This is conservative: a helper used only at expansion time stays public. That would cover `log-once*`, `register-domain!` and the three above, and leave `:keep-public` for `:inline` (`unit-box`), `parse-hex` and the safety stage. The fixture's "a macro's expansion reads as a use from inside the namespace" test then flips to "a var a macro uses is never internal". At the least, add the three vars to `:keep-public`. *Read*

### nit 1: `stop-all!`'s warning can name the wrong wait
`src/laser_show/backend/streaming_engine.clj:563-564`. When an interrupt ends the join early (the docstring's drain! case), the log still says "still sending after 1000 ms". Fix: say "after its join" or log the real elapsed time. The docstring at `:548-549` also has an unwrapped long line. *Read*

### nit 2: two leftover copies of the nil-means-IDN rule
`events/handlers/projector.clj:67` and `:241` still test a bare driver with `(and driver (not= :idn driver))`. They agree with `rig/driver-id`, so this is not a bug. A `rig/idn-driver? [driver]` (with `idn?` calling it) would leave one rule. `output/driver.clj:4`'s ns docstring says "absent = :idn"; now nil counts as IDN too. *Read*

## Checked, no finding
- `internal`: same-ns users only (test and dev nodes are in the graph, so a test or `with-redefs` caller keeps a var public); it skips app roots and recursion (`disj id`); in file order. Fixture: `helper`, `registered`, `kept-helper` listed; `expanded` kept public by config. The `-main` callees row changes as expected. *Ran*
- `rig/driver-id` `(or (:driver m) :idn)`: it's the one reader, so this `or` is allowed. It's deliberate: explicit nil reads as IDN. No hand-written `(:driver x :idn)` is left in src or dev (`output_watch` was fixed by the integrator commit). *Read*
- `zone-remap/step-on`: every reader goes through it; `cycle-rate-text` only behaves differently for a non-keyword (the named fix). The test fails on the old readers. *Read*
- `bar-beat-label` floor: the ruler only passes `Math/rint` beats, so it renders the same. `beats-per-bar` is a `^:const` long: every division by it has a double operand (`every-text`'s `n` is double), so no ratio can appear. *Read*
- `domains/loaded-value`: `[:rig]`'s defaults are flat (`:order [] :middle :split-width`), so the deeper merge gives the same result. The other `:owner :rig` rows don't have `:merge-defaults?`. *Read*
- `safety/readable` swap: agree with the lane's ExceptionInfo analysis. *Read*
- `display-name`: the old fake-state `projector-name` calls are gone; `projector-name` keeps its state callers, so it passes the deletion test. *Read*
- 198 `defn-` with no docstrings; no `^:private` or `^{:doc}` leftovers in the added lines. No file crossed 1,000 lines. The only added `or`s are moved lines that predate the diff. *Read*

## Over 1,000 lines / copies
None created or grown. Copies: the driver-is-IDN rule (nit 2) and the macro-expansion keep list (should-fix 1).

VERDICT: land (should-fix 1 can follow as a callgraph-only commit; nothing here breaks behaviour)
