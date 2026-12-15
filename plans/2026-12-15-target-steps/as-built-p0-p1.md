# Target steps: P0 and P1, as built

**Branch:** `target-steps/p0-p1` (worktree `../laser-idn-worktrees/target-steps-p0p1`), base `3894a28c`. Not merged.

## Commits

| Commit | What |
|---|---|
| `e1446d66` | P0: `steps-pattern-golden-test`. The § 7 grid as a Steps zone pattern on a cue targeting All (rate 2.0, `:clock :cue`), played for 64 ticks an eighth of a beat apart on the rig shows' rig (Lasers 1 to 3, Laser 4 off, Crowd out of All). Each laser's frames are pinned in `test/laser_show/routing/rig_shows/steps-golden.edn`, a tick per line. `rig-shows/play-ticks` plays a cue at any ticks. Green on today's code. |
| `194744af` | NEW `routing.target-steps`; the step clock moved out of zone-remap; the `targets` readers learn `:target-steps`; `reactions/listens-to` hears steps. |
| `69b22182` | The frame service plays steps (the rest guard, `:target-step` meta); the show clock's snapshot gets `:target-steps`; the golden's second assertion; the open-sweep fixture. |
| `1a8dea27` | `refs`: a group rename or delete reaches a cue's steps. |
| `cafd637c` | Audience tests on steps (library, subs/vibes). |
| `3982cacc` | Recording refuses a cue or show with steps (Q8). |
| `a0ebb5e2` | Invariant 1 in events: `:cue-chain/set-target` and the `:set-cue-target` op remove `:target-steps`. |
| `b76f7667` | deslop: no aliases (`step-sources`, `start-styles`); one `step-clock` ctx shared by steps and the zone stage. |
| `bdd1d240`, `4e5cc14c` | perf: invariant 7 (see Scorecard). |

## What was built (plan § 4, § 7)

- `routing.target-steps`:
  - **What it holds:** `defaults`, `min-length`, `max-length`, `fill-styles`, `step-sources`, `grid-steps`, `in-row-order`, `step-on`, `rate`, `offset`, `step-index`, `ring-index`, `scatter-index`, `step-t` (was `pattern-t`, now with no `or`), `step`, `sources`, `lit-set` (Alternate, Chase, Ping-pong and Random), `center-out`, `fill`, `target-at`, `rate-text`, `describe`, `zone-step-learned?`, `warnings`, `laser-count` and `fold-text`.
  - **`target-at` caching:** it works each step's normal target out once per `identical?` `:rows` and `:steps`, with a 16-entry cache in the style of `track-targets`. A step that lights no row, or steps that are missing or bad, give `targets/rest-step`.
  - **Moved code:** `zone-remap`, `step-grid` and `zone-patterns` call these functions; nothing is copied. The two `or` sites for `zone_remap.clj` are gone from `or-default-baseline.edn`.
- **`targets`:**
  - `rest-step`, `steps-rows` and `steps-reach` live here (see the reach deviation).
  - `cue-fallback` has a 5-arity that takes the step's target. A rest is `{:target nil :from :steps :rest? true}` and doesn't fall through.
  - `explain-cue`, `cue-refs`, `content-resolutions` and `cell-badge` read steps as their union. `cue-refs` also adds the steps' reach when no item inherits it, for invariant 6.
  - `from-text` gives "from the cue's steps".
- **`frame-service`:** the step is read after the loop window (`step-clock`). A preset that resolves to a rest draws nothing. A group passes the rest to its children, so a child with its own target still draws. Frames carry `:target-step k`, a rest's too.
- **`show-clock`:** the snapshot's `:target-steps {cell k}` is present only when some cue steps. `:zone-steps` stays until P3.
- **`refs`:** `rewrite-cue` and `cue-refs` cover `:target-steps`, through `rewrite-rows-and-steps`, which a pattern's `:zones`/`:steps` now share.
- **`recording`:** `stage-effect-on?` counts `:target-steps`. The words are now "with steps, a zone pattern or a Reroute" and "(steps, a zone pattern or a timeline)".

## Tests (focused only)

- **Red first, on the old src:** `git stash` of `src` and `test-resources`, then the new tests. 116 failures:
  - the golden on `:target-steps`: 64;
  - frame-service: 11;
  - refs: 7;
  - library: 4, and subs/vibes: 15;
  - reactions: 5;
  - recording, recording-handlers and the voice clip;
  - cue-chain: 2, and model: 2.
  - Three namespaces didn't load at all: `target-steps-test`, `targets-test` and `show-clock-test` (no ns, no `rest-step`).
- **Green:** 31 namespaces, 813 tests and 223,813 assertions, 0 failures. They are the § 8 list plus the neighbours that call moved code:
  - from the § 8 list: target-steps, targets, frame-service, show-clock, refs, library, subs.vibes, reactions, recording-handlers, cue-chain-handlers, timeline.model, open-sweep, zone-remap, step-grid, rig-shows, or-defaults and comments;
  - the neighbours: zone-patterns, compose, the zone-pattern-editor component, subs.routing, recording, step-grid-handlers, rig-file, effects, timeline-handlers, zone-patterns-handlers, show-clock-replay, docs, and the step-grid component.
- **UI:** `laser-show.ui-test.step-grid-test` passed 16 of 16. I renamed one reference in `views/components/step_grid.clj`; no other view changed.
- kondo on `src test scripts` and on `dev`: 0 warnings. The reflection check passes at its baseline.

## Contact sheets

Both sets are under `test-results/contact-sheets/` (gitignored), played on the "starter" rig at beats 0, 0.5, 1, 1.5 and 2.
- **Before:** `target-steps-before/steps.png`, `alternate.png` and `own-laser.png`.
- **After:** the same three files in `target-steps-after/`, plus `target-steps.png` (the steps cue written with `:target-steps`) and `target-steps-own-laser.png`.
- **Result:** each after sheet is byte-identical (`cmp`) to its before sheet, and `target-steps.png` is byte-identical to `steps.png`, as `target-steps-own-laser.png` is to `own-laser.png`. No point or colour changed (invariant 8). The square with its own target stays on Laser 3 through every step and rest (invariant 3).

## Scorecard (`clj -M:mac-arm:test scorecard`, bytes a call, escape analysis off, macOS arm64)

| metric | before | after P1 | after the fixes | integrator, at `4e5cc14c`+1 |
|---|---|---|---|---|
| tick | 2,896,880 | 2,897,327 | 2,896,896 | 2,896,881 |
| tick-show-plain | 217,955 | 218,404 | 217,973 | 217,964 |
| tick-show-param-curves | 323,414 | 323,837 | 323,408 | 323,399 |
| tick-show-takes | 241,707 | 242,157 | 241,723 | 241,709 |
| tick-recording | 474,326 | 474,773 | 474,341 | 474,326 |
| tick-show | 731,205 | 731,652 | 731,222 | 731,203 |
| tick-capture | 217,957 | 218,403 | 217,971 | 217,958 |
| tick-ilda | 48,161 | 48,612 | 48,169 | 48,165 |
| zone-params | 4,754 | 4,754 | 4,754 | 4,754 |

- **After P1:** a snapshot key on every tick added about 450 bytes a tick. `bdd1d240` adds the key only when some cue steps.
- **After the fixes:** the second run still read 14 to 18 bytes over. That was the reducing fn, which with escape analysis off was made anew each tick. `4e5cc14c` makes it a private fn; a dev-REPL probe gave 36.5 bytes a call before and 7.4 after.
- **Integrator's run** (after `4e5cc14c` and the audience fix): every tick row within 15 bytes of before, in both directions: invariant 7 holds. tick-ilda's +6.3 % over the baseline was there before P0.
- **Not re-measured (lane):** the third column predates `4e5cc14c`. The scorecard hasn't run after that commit (the brief allowed two runs and I used a third), so whether invariant 7 holds exactly is *unverified*. The integrator should run it once on the merged tree.

## Deviations

- **Reach and the rest marker live in `targets`:** `steps-reach` (the plan's `reach`), `steps-rows` and `rest-step` sit there rather than in `target-steps`. `targets` can't require `target-steps`, which needs `normalize-target` and `ref-name`, and the static readers need the reach. Their tests are in `target-steps-test` (`reach-is-every-lit-row-test`, `rest-is-rest-test`).
- **`step-t` defaults to the cue's clock:** a missing or bad `:clock` counts from the cue, as `defaults` says. Today's `pattern-t` counted from the show. A zone pattern is unchanged, because `pattern-step` fills in `:clock :global` first. The moved `pattern-t-test` expects 3.5 (the cue's beats), where it expected 18.25.
- **`zone-patterns/warnings` stays its own:** its words differ ("This pattern needs two places"), so it doesn't call `target-steps/warnings`. It shares `zone-step-learned?`, `rate-text` and `step-sources`, and P3 deletes it. `zone-patterns/fold-text` delegates its general case to `target-steps/fold-text`.
- **A stale `:target` beside steps is ignored:** a hand-edited cue with both draws through its steps, and the audience rule reads the steps. A test pins this.
- **Not built in P1:** the replay's dark branch publishes no step. The steps window's readout would say "Not playing" there; P2 can decide.
- **Test-only for now:** `describe`, `warnings` and `fold-text` have no src caller until the P2 UI (`clj -M:callgraph dead` lists them as test-only).

## Left for later phases

- P2: the window, the handlers, the Target menu and the badge.
- P3: deleting zone patterns, `:zone-steps`, the pattern arm of `audience-cue?`, and the pattern tests the surveys list.
- The subs/vibes lint and FX-picker cases (`:781`, `:889`) are effects-cell patterns, which go in P3. This phase added steps versions of the two cue audience tests.
