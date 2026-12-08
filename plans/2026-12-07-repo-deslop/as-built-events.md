# Repo deslop, lane events: as built

Branch `repo-deslop/events`, from `repo-deslop/integration` at `fdf46b50`. Report: `03-events-state-input.md` § 5, batches 1–5 and 7. I left batch 6 alone (phase 1's `u/error-text`, and also the `recording.clj:48` `event-show` copy and the tempo-or-default helper, because the brief gives this lane batches 1–5 and 7 only).

## Commits

| Commit | Batch |
|---|---|
| `0c55eb57` refactor(state): deslop history-defaults | 1 |
| `53d6eec7` fix(projectors): Identify without an event time lasts 3 s from now, not from 1970 | 2 (B3) |
| `6bf4fd5c` refactor(projectors): deslop projector-defaults | 2 |
| `f324343d` refactor(events): deslop handler-domain-copies | 3 |
| `9a539f31` refactor(events): deslop finite-reads | 4 |
| `cb0487f9` refactor(state): deslop dead-code | 5 |
| `e24562cd` refactor(state): deslop the defaults no caller needs | 3 (serialization, JFR, add-ons dir) |
| `a40ff31d` refactor(events): deslop docstrings | 7 |
| `d003184f` refactor(events): deslop unused bindings (D1) | D1 |

## Tests

- **Red first:**
  - B3: `projector-handlers-test/identify-without-a-time-ends-after-now-test` failed (`(<= 1796707381570 3000)`), then passed.
  - Batch 4, before the fix: NaN and Inf cases failed in `rig-handlers-test/split-width-is-clamped-test` (Inf), `ui-handlers-test/grid-split-refuses-a-bad-number-test` (NEW), `djlink-handlers-test/set-latency-test` (NaN was written as 0, and Inf threw) and `timing-handlers-link-test/align-to-link-beat-…` (7 failures, 2 errors). After the fix, all green.
  - `link-test/a-nan-phase-from-carabiner-is-no-correction-test` (NEW) passed before the change too. A NaN phase already ended in no correction, so the test only documents it. To support it, `input/fixtures.clj` now prints `##NaN` for a NaN phase.
- **Green on the last tree:**
  - Unit `-n` runs: history, history-handlers, history-walk, persistent, rig-file, vibes engine-fuzz (default seed), projector-handlers, routing rig, every `*-handlers-test` batch 3 touched, input-mapper, triggers, input link and trigger, extractors, subs, serialization, clipboard, rig-store, recent-file, core (state and events), input events, midi and osc, timing-handlers, frame-profiler, menu-file, modulator-handlers, addons-handlers, app-startup, open-sweep, worker, util, comments, docs.
  - UI `-n` runs: dialogs, setup-dialogs, perform, addons-settings.
  - Reflection check passes. kondo is clean on the whole tree.

## Deleted test vars and cases (D6)

- `serialization-test`: `type-check-validation-test`, `clipboard-type-safety-test`, `file-operations-test`.
- `input.events-test`: `source-predicate-tests`, `event-id-test`.
- `input.link-test`: `test-connected-query`.
- `cue-chain-handlers-test/set-name-clears-given-dialog-flag-test` became `set-name-clears-the-editor-name-flag-test`. Its `:dialog-id` case went: no dispatcher passes one, so I removed the option.
- `timing-handlers-test/transport-stop-test`: its `:active-cue` assertion went. Nothing reads that key.
- `state.core-test`: `legacy-reads` is now `snapshot-reads` (on `get-raw-state`), with the same assertions.

## Left, and why

- `extractors/active-cues` and `resync-rate` keep their `or`s. Phase 1 kept them as the homes other readers use (§ 3, and `6a150333`).
- `zone_groups.clj` `:or {description "" color "#808080"}`: the colour belongs to tech-debt/01 D3, and its test "Create with defaults works" checks both values.
- `triggers.clj` `fnil conj #{}`: about 20 tests build trigger state without `:held-inputs`.
- `rig.clj` `(or seq 0)`, `(or mode :replace)` (timeline selection; a test and the editor's press maps send no mode), `app.clj` `(or initial-state (starter-state))` (tests pass nil), and the history label "Edit" (an undeclared slider sends no label) all stay.
- The per-cue `:toggle` literal needs `cue-chains/default-trigger-mode` in `animation/` (lane anim).
- `ex/link-connected?` stays: `subs/link-connected?` is its only caller, and that has no callers.
- The router's docstrings and test-only API (tech-debt/03 P3), and the clock fallbacks (02 P1).
- `docs/PROFILING.md` never named the two JFR events, so it needs no change. `docs/CLJFX_STATE_MANAGEMENT.md` no longer names `get-state`/`get-in-state`.
- `test-resources/reflection-baseline.edn`: the `input/midi.clj` entry went with the dead code that had it. The check requires that.

## Requests for other lanes

- **Phase 1 / integrator, `state/domains.clj`:**
  - Delete `:active-cue` (`:62`). Nothing writes or reads it now.
  - Make `:timing :tap`'s default `(tap/make)` (`laser-show.triggers.tap-tempo`). It now repeats tap/make's map, and `handlers/timing.clj` reads the key bare.
- **Lane views, `subs.clj:2014-2018`:** delete `link-connected?`, which has no callers. Then the integrator deletes `state/extractors.clj` `link-connected?` (`:151-157`).
- **Integrator, `events/handlers/projector.clj:64`:** my `:or` no longer has `port`; the body reads `:port (or port stream/IDN_PORT)`, because callers pass an explicit nil. Phase 1's service-id default goes on the same line, and it needs the same body `or` if callers pass nil.

## Round 2 (from `repo-deslop/integration` at `6e5f5a31`)

| Commit | Item |
|---|---|
| `af4b13c7` refactor(state): deslop domains: tap's default is tap/make, :active-cue goes | 1 |
| `9160ec9c` refactor(state): serialization's cause-text pass-through goes: u/error-text directly | 3 |
| `df655246` refactor(events): deslop phase 1's leftovers: identity curves, resync rate | 4 |

- **1:** `state.domains` may require `triggers.tap-tempo`: that namespace is pure and requires nothing, and no kondo ns-group bans it (lint is clean).
- **2, not built:** `rig/output-number` is private (`routing/rig.clj:151`, `defn-`), and `routing/` belongs to lane anim. The two `(or service-id 0)` readers (`events/handlers/projector.clj:229`, `:463`) stay until it's public (see Requests).
- **3:** every user-facing site in this lane's files uses `u/error-text`. `serialization.clj`'s `cause-text` just called it, so it's gone. Left: `ex-message` in log lines, and `events/core.clj:412`, the scan failure. Its handler drops a blank error and shows only "Could not scan the network", so `u/error-text` would add a class name to that notice.
- **4:** the only phase-1 home still read through an `or` was `ex/resync-rate`, which now reads bare. `projector.clj:79` `(or port stream/IDN_PORT)` is the constructor, the port's one home: callers pass an explicit nil. No `tc/default-fps` `or` is left in these files.
- **5, already done in round 1** (`e24562cd`): `events/core.clj` has no `addons-dir` fallback. `app/start!` names the folder once (`load-addons {:dir (addons/addons-dir)}`). `start-test!` always sets `[:backend :output :dir]`. The install and open-folder effects read it from their maps.
- **Tests:** timing-handlers, persistent, migration, subs, serialization, extractors, projector-handlers, show-time, show-clock, playback, and the 20 namespaces that tick show time or render frames (default seeds): all green. Reflection check passes. kondo on `src test` is clean.

### Requests (round 2)

- **Lane anim, or the integrator, `routing/rig.clj:151`:** make `output-number` public, with the docstring `"A projector's IDN service id as its scan and stable ids number it: the integer, else 0 (a hand-added projector has none)."`. Then `events/handlers/projector.clj:229` becomes `(let [service (rig/output-number service-id)`, and `:463` becomes `#(not= (rig/output-number service-id) (rig/output-number (:service-id %)))`.
