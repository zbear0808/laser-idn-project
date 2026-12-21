# P3 as built: the static item and group chain cache

**Branch:** `packed-frame/chain-cache`, from `origin/master` `fc89ce84` (P1 and P2 landed). One lane.

## Commits

| Commit | What |
|---|---|
| `a3a866d0` | Test-only, on the unchanged code: scorecard metric `:tick-static-200` (the 200-laser stress cue with every rotation a still `{:angle 30.0}`, `rigs/static-stress-items`), and the stage probe's variant `laser-show.perf.stress-test/stage-times-static-rotation-at-200-lasers-test`. Every "before" number below is from this commit's `src/` |
| `1733f8f0` | `effects`: `static-chain?`, `chain-run`, `replay-reports!`. The body of `apply-effect-chain` is now the private `run-chain`, which takes a facts array; `apply-effect-chain` passes nil, so it runs the same code and allocates nothing extra; `chain-run` passes an array and returns `{:out :clean? :deferred? :instances}` |
| `b0339c62` | `frame-service`: `chain-memo`, `chain-frames`, `cached-chain`. `apply-item-effects` takes the memo, the cell and the zone. `show_clock/render` and `tick!` keep `:chain-frames` beside `:preset-frames` and drop it from the snapshot. `offline_render/play!` keeps its own. Docstring in `show_time.clj` |
| `ea3907fa` | `laser-show.services.chain-cache-walk-test` |
| `afec19de` | Docstrings cut to the comments test's line limits |
| `0c346f0e` | `:tick-static-200` baseline |
| `54a0e500` | verify-safety-stage `Sync:` `5ea84f40` → `afec19de` (TLC exit 0, every row as recorded; no step changed) |
| `8bea36a1` | deslop: `=` already checks identity, so the explicit `identical?` before it is gone |

## How it works

- **Slot** `[cell item-id zone]`: a preset's resolved target, or the group's zone-id. Only item and group chains use it. Tracks pass no memo.
- **Static** (`static-chain?` over `chains/flatten-chain`): every enabled instance must be registered, `(reads-time? def)` false, `keyframe-kind :none`, with no top-level param that is `mod/modulator-config?`, not `automating?` at this ctx (`:automation` under `:clip-own-beats`, or `:param-automation` for its id), and not `made-each-tick`. A modulator that is switched off still makes the chain non-static, because `make-param-resolver` resolves its knobs (`with-knobs`) from input values. A changed effect registry misses, because the entry stores `@!effect-registry` and the hit compares it by `identical?`.
- **Hit:** the key is in `prev`, the input is `identical?`, the effects are `=`, and the registry is the same. A hit puts the entry in `next`, calls `replay-reports!` (each instance's NaN report again, from the setup cache or `nan-param`, then `ok!` of each `[:effect id]` when anything is failing), calls `:defer-final-xy!` when the run deferred, calls `ok!` of `[:item-effects id]`, and returns `out`.
- **Miss:** runs `chain-run` and stores the entry only when the run is `:clean?` (no unknown effect, no failed build, no throw). A non-static chain, or a slot already in `next` this tick, runs through `guarded-chain` as before and stores nothing.
- `apply-item-effects` passes `(:effects item)` itself when every effect is in its window.
- **Not the safety stage, confirmed by reading:** calibration runs `multi_engine/run-chain` → `effects/apply-effect-chain` → `run-chain` with nil facts, the same steps as before. `cached-chain` exists only in `frame_service.clj`, on the show clock thread (and in the offline render's own loop). None of the changed files is on the commit-trailers safety list.

## Tests (red first, then green)

- `laser-show.animation.effects-static-test` (NEW): `static-chain-test` (every rule, in groups, disabled, knob, inactive modulator, keyframes on/off/spatial, envelope in and out of a clip, a show's automation, made-each-tick, unregistered, a def that doesn't say `:reads-time?`), `chain-run-says-how-it-ran-test`, `replay-reports-test`. Red: no such var.
- `laser-show.services.chain-cache-test` (NEW): `chain-cache-returns-the-same-frame-while-static-test` (E7, a window-filtered effect, a one-child group hitting on its child's kept frame, a two-child group missing), `chain-cache-never-shares-a-frame-between-slots-test` (two cells, one id in two cells, one id in two zones, one slot twice in a tick), `chain-cache-skips-what-reads-time-test` (E8, one case each), `chain-cache-replays-reports-test` (E9, a deferred clamp on a hit, a throwing static effect not kept), `chain-cache-misses-on-a-new-registry-test`, `chain-cache-carries-over-in-the-clock-and-offline-test`. Red: no `chain-memo`. Mutations: dropping the replay or the defer call turns this namespace red.
- `laser-show.services.chain-cache-walk-test/memo-on-draws-as-memo-off-test` (NEW): seeds `[20261220 7 4242]`, 400 steps plus openers. Each tick is compared memo on against memo off: the frames by `doubleToLongBits`, the failure counts by key, and no frame object in two places that memo off keeps apart. I checked it against mutations of the code. It goes red when any one of these is removed: the static check, `reads-time?`, keyframes, modulators, automation, the input-identity check, effects `=`, the clean-only store, the replay, the defer. It stays green without the twice-a-tick rule (the preset memo's own rule already gives each slot its own input) and without the hit's `ok!` (unreachable in the walk). The unit tests cover both. Shrinking works: a stored unclean run shrank to 4 steps.
- Green on `8bea36a1`: the namespaces above plus frame-service, show-clock, offline-render, compose, open-sweep, rig-shows, effects, effects-bits, effects-pin, effects-kernel, multi-engine, calibration-dark, registry-property, comments, or-defaults and docs. 360 tests, 0 failures.
- kondo `src test scripts` at warning: 0. `clj -M:mac-arm:reflection`: passes at the baseline. `clojure -X:callgraph callgraph-test/run`: 16 tests, 0 failures. `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0, every row as recorded.

## Numbers (macOS arm64, 8 cores; every run "no other busy JVM"; before = `a3a866d0`'s src, run back to back with after)

- Scorecard (bytes per call, escape analysis off): `:tick-static-200` goes from **14,199,160 to 461,855** (−96.7 %). The other ticks rise 0.2 to 2.8 %, all within the band, so their baselines stay (`:tick-stress-10` 770,346 → 773,802; `:tick-ilda` 45,290 → 46,579). The rise is the per-tick memo, its runtime key, and `static-chain?`'s flatten on a modulated item.
- Stage probe, static 30° at 200 lasers, medians: **tick 3.08 → 0.47 ms** (p95 3.87 → 0.88). Frames 0.55 → 0.53, sanitize 1.18 → 1.19, packet 2.12 → 2.15 (unchanged: no engine stage memos by identity yet). All 6.93 → 4.34 ms.
- Stage probe, modulated (as before) at 200: tick 3.27 → 3.32 ms. That is within run-to-run noise, and it has no gain, as the plan expected.
- Contact sheets: `debug-output/p3-sheets/{before,after}/`, made by `debug-output/p3-sheets/sheets.clj` (gitignored). They cover every cue of the starter and item-zones shows, plus a cue with static scale + set-color, a static rotation, a one-child group with translate, and a two-child group with a sine rotation, a deferred-clamp scale and a trace-fade. 17 beats each. All 15 PNGs are byte-identical before and after.

## Deviations

- The tests are in new namespaces (`effects-static-test`, `chain-cache-test`), not in `effects-test` and `frame-service-test` as §8 named them. Those files are 968 and 1,220 lines, and this lane would have pushed them further past 1,000.
- `chain-run` returns `:instances` (the enabled instances it ran), not `:reports`. `replay-reports!` derives each NaN key from the setup cache, or from `nan-param`, at the hit, so a run allocates no report list.
- The entry holds the run (`{:in :effects :registry :run}`) and reads `:out` from it.
- `static-chain?` also treats a modulator that is switched off as non-static (see How it works). This is stricter than "any enabled modulator".

## Left for the integrator

- The 200-seed sweep `CHAIN_CACHE_FUZZ_SEEDS=200 clj -M:mac-arm:test -n laser-show.services.chain-cache-walk-test` (about 0.4 s a 3-seed run, so expect about 30 s), and the full suites.
- A follow-up, out of P3: memo the merge for a group with two or more children, and memo the engine stages per laser by frame identity. The static probe shows frames, sanitize and packet are unchanged.
