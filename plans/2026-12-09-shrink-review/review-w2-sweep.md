# Review: shrink review wave 2, L4 sweep (e2cbfb4b..ccd2ee70)

Reviewer, read-only. Read at `ccd2ee70`, on `shrink-review/integration`. The worktree also holds the integrator's uncommitted edits to `scripts/callgraph.edn`, `streaming_engine.clj` and `output/driver.clj`; I note them where they touch a finding. `593c1a15`'s tree is the same as the sweep tip `6204e338`, so the merge resolved nothing.

**Ran:** kondo on `src test scripts` (0 errors, 0 warnings; kondo's `:private-call` would flag any call from another namespace to a var that is now private). kondo on `dev` too: 9 errors, all old (`dev/cljfx/dev/help.clj`, `dev_renderer.clj:36`, `user.clj:263`), none from a private call. I ran no tests.

## Correctness checks (no finding)

- **198 fns made private.** I took the `defn-` lines the diff adds. For each name I grepped `src test dev docs scripts resources test-resources .agents .clj-kondo deps.edn build.clj README` for `alias/name`, `'name`, `"name"` and `:refer [... name ...]`, outside the fn's own file. Every hit was a different var with the same name (`subs/connection-status`, `se/send-frame!`, `se/close!`, `params/handle-update-spatial-params`, `match/track-identity`, `show-lock/notice-text`, `zone-patterns/describe`/`lane-text`, `vibe-pads/now-text` and others; I checked that each is still public), or a var-quote in the fn's own namespace (`#'redraw-now!`), or prose.
  - `requiring-resolve`, `ns-resolve`, `resolve` and `ns-publics` sites: none names a var that is now private. `dev/user.clj:76`'s `ns-publics` scan looks only at CSS `def`s.
  - The macros (`log-once`, `defstate`, `->map`, `colors/let-*`, `effects/at`) and `unit-box`'s `:inline` expand only to vars that are still public.
- **`rig/driver-id` / `idn?`.** Every replaced site keeps its old reading, except an explicit `:driver nil`. No `(:driver x :idn)` or `(or driver :idn)` is left in src, dev or test.
  - `set-manual-driver :idn` on a fresh dialog is now a no-op. The view reads `:driver` through the sub, which normalises it, so nothing reads the raw nil.
- **`zone-remap/step-on`.** `pattern-t` (the per-tick site: one `keyword?`, no allocation), `rate-text`, `cycle-rate-text`, the editor and `step_grid` ×2 all call it. The old `(or step-on :clock)` and `(and step-on …)` read nil the same way it does.
- **`bar-beat-label` floor.** Its only callers are the ruler, which passes `(Math/rint beat)` so floor equals round, and the punch refusal. The `:bar` tick label is unchanged.
- **`safety/readable` (`ExceptionInfo`).** `rig_store/parse` and the handlers can only feed `normalize` things whose failures go through `bad`: a non-map, a bad rectangle, a non-sequential `:blocked`, a NaN or a huge BigInt (→ Inf → `bad`). I found no path that throws anything else.
- **`domains/loaded-value`.** `valid-rig-document?` makes `:rig` a map or nil. The defaults of `[:rig]` are flat (vector, keyword, double). So `merge-with` one level deep gives the same result as the old `merge`. It is the only rig row with `:merge-defaults?`. `persistent`'s path is byte-for-byte the old rule. New and Open are unchanged.
- **`rig/display-name`.** All 11 sites pass `(get projectors id)` and `id`, which reads the same as before.

## Findings

All are nits. I read them; I ran none.

1. **nit**: `streaming_engine.clj:563`. When `drain!` interrupts, `join-within` returns at once for every remaining engine. Each one then warns "still sending after 1000 ms" although it waited less, and every engine in the batch warns. The integrator's uncommitted edit, "after its join", fixes the text. Several warnings after an interrupt are acceptable, since the threads really are still running.
2. **nit**: some copies of `beats-per-bar` are still written as 4:
   - `recording.clj:861` `count-in-label` (`quot … 4`, `mod … 4`). The as-built says recording's count-in literals were replaced.
   - `layout.clj`'s `tick-levels` `:bar 4`.
   - `timeline/toolbar.clj:23` `bar-beat-sub` (16 and 4).
3. **nit**: two copies of the `step-on` rule remain:
   - `vibes/reactions.clj:218-221` (`(and (keyword? step-on) (not= :clock step-on))`).
   - `zone_patterns.clj:304` reads the raw `(:step-on params)`. It only compares against `:zone-step`, so it gives the same answer.
4. **nit**: prose still names fns that are now private, as if they were API:
   - The ns docstring at `css/reload.clj:14` gives `(discover-css-namespaces)` as REPL usage; it now needs `#'`.
   - `docs/RECORDED_SHOWS.md:96` names `model/comp-take` and `split-clip`.
   - `handlers/djlink.clj:42` names `decks/track-identity`.
5. **nit**: `layout.clj` `bar-beat-label`'s docstring says "less 1e-9", but the code adds 1e-9. "A beat within 1e-9 of the next counts as the next" would read right.

## Risks

- **Explicit `:driver nil` now reads as IDN.** This is the deliberate change, but it goes beyond the add dialog. A hand-edited rig-file projector with `:driver nil` and a host used to fail in `projector-config` with "Output driver nil is not installed", which meant no output. Now it streams IDN to that host, and `rig-inputs` takes its scan-rate bounds from IDN's descriptor instead of `(get drivers nil)`. That is a new light path from such a file, though it is not in a safety-stage file. The owner should know it is deliberate.
- The callgraph `internal` kind can only see macro expansions through `:keep-public`. The integrator is adding `routing-debug?` and `srgb->linear`/`linear->srgb`, which are still public at HEAD. A later sweep that privatises from the list without a compile could break a macro. kondo's `:private-call` and the reflection check (which loads every ns) would catch it.

VERDICT: land
