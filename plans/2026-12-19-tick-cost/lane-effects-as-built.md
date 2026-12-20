# Lane C, the effects: as built

**Branch:** `tick-cost/effects`, from `tick-cost/integration` at 06ef2524. **Report:** `plans/2026-12-19-tick-cost-review/02-effects-modulation.md` F1, F2, F3, plus the owner's D3.

## Commits

| Commit | What |
|---|---|
| dd5064be | F1: rotation's `toRadians`/`cos`/`sin` once a frame for a `ConstantNumber` angle (`effects/shape.clj` `rotation-xf`); the per-point fn stays for per-point angles |
| 9cc52b5a | F2: one modulator context per timing context: a one-entry `ThreadLocal` in `effects.clj` (`shared-mod-context`) keeps the last timing context and its delay, reused only while `identical?` |
| f111ea30 | F3: a per-instance setup cache in `effects.clj` (`setup-params`): the NaN answer and the merged, ranged, defaulted params, keyed by the instance's identity and checked against the registered def |
| 1d8c7d51 | D3: `:reads-time?` on every built-in effect (true only on trace fade), `effects/reads-time?` (absent counts as true), and `register-effect!` refuses a non-boolean |
| 62b9067d | deslop: a `Setup` deftype with named fields, a flat `setup-params`, a const limit, hints on bindings |

## How it works

- **F1:** the hoisted branch is the same expression on the same double, so the output is bit-identical, NaN and ±Inf angles included.
- **F2:** it's per thread, so the engines' calibration chains don't evict the show clock's entry. `frame_service.clj` didn't change (the report's alternative put the delay in the render context, but that file is lane B's). Any `assoc` to the timing context misses, so the cache can't go stale. The base context stays per item: it carries `:point-count`.
- **F3:**
  - The cache is a `ConcurrentHashMap` keyed by an identity wrapper (`InstanceKey`). It's shared by the show clock, offline render and the engine threads' calibration.
  - It holds at most 4096 entries and is cleared when full.
  - An entry misses when the instance isn't `identical?`, as after an edit, or when the effect was registered again (a new def object).
  - Automation bypasses it: an envelope with `:clip-own-beats` set, or a `:param-automation` track for the instance. A bypassed call does today's full setup and stores nothing.
  - Time keyframes (enabled, not spatial) keep the cached NaN answer, but evaluate their params every call. Spatial keyframes are cached.
  - The NaN is still reported every call, from the cached answer, before the params are built, in the same order as before.
- **Calibration:** `apply-effect-chain`, the one-by-one fallback and the unknown-effect path are unchanged. The cached params are the same pure function of (instance, def) as before, so calibration output doesn't change. There are no identity shortcuts.

## Tests (all `clj -M:mac-arm:test -n …`)

- **NEW** `laser-show.animation.effects.shape-test/rotation-hoist-matches-per-point-trig-test`: 200 seeded frames and angles (NaN, ±Inf, -0.0), clamped or not, compared by raw bits against per-point trig on both paths. It's an equivalence pin: green before and after, since nothing should change.
- **NEW** `laser-show.animation.effects-test/mod-context-is-built-once-per-timing-context-test`. Red before: 3 `make-context` calls for three items at one timing context. Green after: 1. It also checks that an equal but new timing context, and a later one, each build their own.
- **NEW** `…/instance-setup-cache-misses-on-edit-test`. Red before: 5 setups in 5 ticks, and 3 for spatial keyframes. Green after: 1. It covers an edit, an equal copy, a re-registered def, and time keyframes (3 a tick, by design).
- **NEW** `…/cached-setup-reports-a-nan-every-tick-test`. Red before: 4 setups. Green after: 1 setup and 4 reports.
- **NEW** `…/automation-bypasses-the-setup-cache-test`. Red before on the one cached case (outside a clip). The bypassed cases pin today's behaviour.
- **NEW** `…/every-effect-declares-whether-it-reads-time-test`. Red before (`effects/reads-time?` didn't exist), green after.
- **Changed** `one-context-per-chain-test`: it passes `(into {} half-a-beat-in)`, because the def'd context may already be cached by an earlier test.
- **Green on the final tree** (491 tests, 0 failures), over 30 namespaces:
  - effects, modulation, all of `effects/*`, effects-pin, effects-coverage, registry-property, spread, chains, types, keyframes, chain-paths;
  - multi-engine, calibration-dark, sent-frames-golden, output-lifecycle;
  - rig-shows, frame-service, offline-render, open-sweep;
  - registries-handlers, effects-handlers, cue-chain-handlers, subs, published-effects;
  - comments, or-defaults, docs.
- Re-run after the deslop commit: effects, the effects/* tests, modulation, effects-pin, multi-engine, calibration-dark, registry-property, or-defaults and comments, all green.
- kondo on `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. The reflection check passed. No boxed-math warnings in the files touched.

## Contact sheets

- **Before:** made on 06ef2524, before any edit. **After:** made on the final tree, in a fresh REPL. Both are in `debug-output/`, which is gitignored.
- **What they cover:**
  - the starter show's cues [0 0] (circle), [3 0] and [5 0];
  - its [1 0] square with three rotations: a `:sine` angle, 30°, and a sine with `:spread`;
  - its [2 0] triangle with trace fade;
  - beats 0 to 2, stages render, calibrated and sent.
- Every PNG is byte-identical before and after (`cmp`). So is `lane-c-frames-*.edn`, the `pr-str` of the composed frames of those five cues at 32 beats from 0 to 3.875.

## Deviations

- **F2:** a per-thread one-entry cache inside `effects.clj`, instead of the report's delay carried in the render context (`frame_service.clj`, lane B's file). It has the same identity rule.
- **One extra test var**, `cached-setup-reports-a-nan-every-tick-test`, for the brief's "still reports a NaN every tick".

## What's left

- For the integrator: the scorecard case and the stage probe for F1, F2 and F3. None of these gains is measured here, so all of them are *unverified*.
- Phase 3b will read `reads-time?`.
