# Deslop: the core lane, as built

**Status:** Built (2026-12-30), waiting for integration   **Branch:** `deslop-repo/core`

Scope: `animation/`, `routing/`, `vibes/`. No test, safety-stage file or excluded file was edited.

## Commits

- \`3c39f567e\` refactor: drop or defaults every caller already gives, in animation and routing
- \`bce123b3f\` refactor: make fns only their own namespace calls private, in animation and routing
- \`4eac149ee\` refactor: read finite numbers with finite-or and positive in text and svg
- \`4a364cdec\` refactor: give a modulator's :retrigger? once, where its row is registered

## Changed

- **Defaults** (nine baseline entries removed): `create-preset-instance` `:params` (`merge` takes nil) and `:enabled?` (no caller gave it, so the option is gone); `make-context` `:input-values` (only read with `get`); `get-params` `[]` (every caller takes nil); `register-modulator!` `:per-point?`, `:retrigger?` (both given in `modulators.clj`) and `:icon-style` (its one reader, `modulator_param_control.clj`, has the default); `join-source`'s two `:count`s (every view has one). Not in the baseline: `press-beats` `:beats` (its caller checks it) and `match-discovered` `projectors` (the domain's default is `{}`).
- **Private:** `chains/get-item-at-path`, `frame/slot`, `rig/groups-of`.
- **Finite checks:** `text/scroll-frame` uses `finite-or`, `svg/fit-transform` uses `positive`.
- **Dead vars:** none deleted.

Returned data differs in two ways nothing reads: a registered modulator has no `:icon-style` when its row gives none, and a context made without input values has nil there.

## Left, and why

- `create-preset-instance` `:effects`: a constructor's default; no `src/` caller gives it, but tests outside this lane do.
- `make-context` accumulators: `cue-speed` and many tests make a context with no clock.
- `eval-midi`, `eval-osc`, `eval-random`, `press-stamp`, `stamp-one`, `step-value`, `newest-tick`: nil means none yet (a control not moved, no press, no tick).
- `run-for` `:start-beat`: a grid cue's intent has none.
- `take-id` `:next-id`: a saved file's value, and a test covers its absence.
- `engine/press` `:src`: input events carry none, and `recording_capture.clj` reads it the same way. See the request below.
- `fit-cursor`: a nil cursor is its documented case.
- `fit_guard/smooth`: excluded file.
- Macros `types/dark-sign` and `colors/let-linear-of-oklab`: other macros expand to them in other namespaces.
- Test-only vars in `warp`, `compose`, `frame` and `types`: reference implementations and test constructors. Those in `safety`, `scanner_tuning` and `fit_guard`: excluded.
- `Double/isFinite` in `frame`, `warp`, `effects/color`, `effects/shape`: primitive, per point.
- `(get params k default)` in `effects/intensity.clj`: not looked into; the brief's kinds are `or` and `:or`.

## Requests for other lanes

- io and timeline, only if wanted: put `:src :input` on vibe events where input makes them, then drop `(or (:src event) :input)` from `vibes/engine.clj` and `timeline/recording_capture.clj` together.

## Tests

- Warm JVM, 34 namespaces (the touched ones, the effect pins, sent-frames golden, open sweep, show clock replay, recording): 706 tests, 1 failure, `macro-is-registered-and-listed-test` (`:retrigger?` nil, not false). Fixed in the last code commit; that namespace and five others then passed (225 tests). Of the first 34, 29 were not run again after that fix (`docs-test` was, and passed).
- Headless `modulator-editor-test`: 40 tests, green.
- kondo on `src test`: 0 warnings; after the last fix, on `animation` and `routing` only. Reflection check: passed before the last fix, and again after it.
- No contact sheet was made; the goldens and effect pins stand in for it.
