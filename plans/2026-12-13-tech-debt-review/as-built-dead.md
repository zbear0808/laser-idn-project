# As built: lane `dead` (01-dead-code recommendations 1–5, Q1, Q4)

Branch `tech-debt/dead`, worktree `../laser-idn-worktrees/tech-debt-dead`, base `tech-debt-review/review` b151dc39. Plan: `01-dead-code.md` §3 (Q1–Q3, M1–M3, L1), owner answers Q1 and Q4 in `00-overview.md`.

## Commits

| Commit | Subject |
|---|---|
| 697969a1 | callgraph: a type's constructors reach the type and its methods |
| daab4338 | callgraph: graph's docstring in three lines |
| e67ae763 | Make three own-namespace vars private |
| 2245d423 | callgraph: staged code leaves dead, and an uncalled src var fails its test |
| ad642614 | plans(protocols): Start here says what wave 1 built, and names the step that connects the staged dmx/ and Art-Net code |
| 34feaea3 | Move the rasterizer into test_support (Q4) |
| c7ad2b00 | routing: plan-points checked against projector-frame; delete compose/build |

## What changed

- **deftype/reify (Finding 8).** kondo gives a `deftype` method's uses to the type var, and nothing reached the type, so `subscription-cache/put` read as `none`. `graph` now adds a `:constructs` edge from `->T`/`map->T` to `T` (in `all-kinds` and `use-kinds`). A `reify`'s uses were already its holder fn's; the fixture now pins both (`fixture.lib/Box`, `reified`).
- **Private vars (Finding 5).** `handle-keep-gesture-open`, `idn.stream/write-point!` (no test reaches it by var, checked with grep of `test/`), `re-enable-button`: `defn-`, docstrings dropped per AGENTS.md.
- **Staged (Q1).** New config key `:staged` (regex → reason naming the plan step). `dead` leaves matching vars out and prints `N staged vars left out` to stderr; `staged` lists them. `scripts/callgraph.edn` stages `laser-show.dmx.*` (P3a-4) and the hub's `*artnet*` vars (P3a-9): 106 vars.
- **Protocols overview.** "Start here" now says wave 1 is on master and adds a "Staged, not connected" step (P3a-4, P3a-5, P3a-9), which deletes its `:staged` pattern when it wires the code. "Next is" points there.
- **Rasterizer (Q4).** `services/rasterizer.clj` → `test/laser_show/test_support/rasterizer.clj` (`laser-show.test-support.rasterizer`), its test with it; AGENTS.md's `services/` row drops it.
- **compose/build (M3).** Only `compose-test` called it. The app composes through `projector-frame` (same `pieces` + `concatenate-frames`). The test now counts `projector-frame`'s frame; `build` is deleted.
- **The uncalled check (L1).** `uncalled` = dead's `none` rows; `callgraph-test/the-repo-has-no-src-var-without-a-caller` builds the repo's graph and expects none. Cost: about 20 s more in CI's existing callgraph step (28.6 s total locally vs about 8 s before). I judged that cheap enough. If not, drop that one deftest.

`clj -M:callgraph dead`: 188 rows → 78 (24 dev-only, 54 test-only, 0 none, 0 internal), plus 106 staged.

## Tests

- callgraph-test: red first, 2 failures (deftype helper `none`), then green. Red for `staged`/`uncalled`: compile error, no such var. The repo check went red on a probe `zz-uncalled-probe` added to `common/util.clj` (then reverted), green without it. Final: 16 tests, 45 assertions, 0 failures.
- idn encoder-wire, reference, wire-property; events history-handlers; timeline recording-test: green (69 tests).
- test-support rasterizer-test, contact-sheet-test, docs-test, comments-test: green (32 tests).
- routing compose-test, scale-test: green (41 tests).
- kondo `src test scripts` at warning: 0/0. `clj -M:mac-arm:reflection`: passed.

## Deviations

- No contact sheet for the compose change: the deleted fn had no app caller, so no frame the app draws changed.
- The repo check makes `callgraph-test` analyse the whole repo (about 20 s); see above.
- `scripts/callgraph.edn` has no `:api-namespaces` entry for dmx. I used a new `:staged` key so the code stays visible (`staged`, the stderr count) and isn't counted as app-reached.

## Left

- `timecode_hub.clj` `on-artnet-tc!`'s docstring names `laser-show.input.dmx-node`, which doesn't exist yet (its planned caller, P3a-4). Left as is.
- The test-only seams in Finding 6 are kept (class C).
- The protocols overview's "Last verified against" isn't bumped: only Start here was re-checked.
