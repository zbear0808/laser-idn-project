# Grid addressing P2: as built

Branch `grid-addressing/p2`, worktree `../laser-idn-worktrees/grid-addressing-p2`, base `alpha/integration3` at `c0e7314d` (master `85213beb` + file-format-versions P3–P5 + grid-addressing P0, P1, P3). Answers taken: G2 ★ a; the owner's 2026-12-14 answers below.

## Commits

| Commit | What |
|---|---|
| `fab4aca1` | test: the offline render's tests play cues by key; `contact-sheet/cue-sheet!` takes a slot (14 errors on the merged tree) |
| `88fc3e0e` | test: the starter vibes' names are cue keys (10 failures) |
| `a96f3e2d` | refactor: delete `:grid/activate-cell` and `:grid/release-cell`, which nothing sends since P1 (routing-contract-test); their tests press a key |
| `860deb36` | test: formats P4's unknown-effects Open tests place their cue on the grid (6 failures) |
| `6a257687` | docs(test): `cue-sheet!`'s docstring within the 3-line cap |
| `563d8d8e` | feat: P2, the effects grid by stable id, combined in reading order |
| `1e0d250b` | style(test): the grid helpers' require in its sorted place |

## What P2 built (at `563d8d8e`)

- `[:chains :effect-chains] {uuid chain}`, placed by `[:grid :effects] {[col row] uuid}` (`state/domains.clj`), saved under `[:grid]` and undone with the cue layout; `persistent/check-cues!` checks both grids.
- Everything that names an effect cell holds `[:fx id]`: effect bindings (dispatch NEW `:effects/toggle-key`), FX sets and flash FX, `:fx-on`, the flash voice, holds, a recording's look and a show's `:fx/cell`. A move edits the layout; a move onto a filled cell deletes the cell there with its bindings and vibe names (`state/grid.clj` `move`). `refs/move-fx` is gone.
- `services/frame_service.clj:41` `lit-cells`: the lit cells in reading order, found once per render context and shared by the point chain, the zone stage and the show grid (`render-context-with-inputs`). `state/grid.clj` `reading-order` sorts with a comparator and returns `[]` for an empty layout.
- `state/history.clj` `replaced?`, `effect-cell-sources`, `replaced-effect-cells`: on/off on Undo and Redo follows the id; a cell a move deleted (its slot now holds another cell of the snapshot) comes back as it was, a cleared one off. The item-id matching that positional moves needed is deleted.
- `grid/prune-empty` ignores `:active?`, which is live: switching an empty cell is no edit and isn't saved.
- `subs.clj` `effect-cell-items`: a cell's stored content reads only its `:items`, so switching it walks nothing.
- `timeline/recording.clj`, `timeline/replay.clj` `fx-name`: a look entry carries its slot's `:label`, so an unnamed cell's FX item is still "Groove · B3".

## The allocation regression

The WIP's `tick-show` +79 % was the scorecard fixture, not the code: `:vibe-runtime :fx-on [[0 3]]` and the session's `:master-cell [0 3]` still named slots, so the FX set's four effects ran on the replay. With them by key, and the lit cells found once a tick, every tick metric is at or under the merged base (bytes per call, EA off, mac-arm, no other busy JVM):

| Metric | base `c0e7314d` (integrator's run) | WIP | P2 |
|---|---|---|---|
| tick-show | 732,276 | 1,308,725 | 733,382 |
| tick-show-plain | 221,444 | 224,645 | 220,772 |
| tick-ilda | 48,339 | 51,545 | 47,662 |

No baseline changed.

## Frames

Contact sheets in `debug-output/` (gitignored): `p2-two-point-cells-before.png` (drawn by the P0–P3 lane at `eb6e1519`, whose effects grid was positional as at the base: a circle, Translate x 0.5 at D4 put before Rotation 90° at D1; map order, so the circle moves up) and `p2-two-point-cells-after.png` (the same, one laser: reading order, D1's rotation then D4's translate, so it moves right). `rig-shows-test`'s golden and the replay goldens are unchanged: no fixture lights two point cells.

## Owner's answers (2026-12-14)

- A move onto a filled cell deletes that cell with its bindings: kept, for both grids (`effects-handlers-test/move-onto-a-filled-cell-deletes-its-cell-test`, `grid-handlers-test/move-onto-a-filled-cell-deletes-its-cue-test`).
- The default show's fixed ids stay. NEW `grid-handlers-test/every-new-cell-gets-an-id-of-its-own-test`: from the default show, a new cue (the editor on an empty slot), three pastes, the Master, a tap reaction, a zone pattern and an effect paste each get an id of their own; no two cells share one, and none takes a default cue's id. Cues have no Duplicate, and an import makes shows, not cues; a show's Duplicate already mints fresh ids (`shows-handlers-test/duplicate-keeps-takes-consistent-test`).

## Tests run

- Red then green, each by undoing the behaviour in `src` and restoring it: `frame-service-test/point-cells-combine-in-reading-order-test` (2 failures with layout map order), `effects-handlers-test/move-onto-a-filled-cell-deletes-its-cell-test` (3 with no delete on a move), `grid-handlers-test/every-new-cell-gets-an-id-of-its-own-test` (2 with `put` minting a fixed id). The tests came after the WIP's code, so this is how they were run red.
- The cause-by-cause fixes of task 1: each failing namespace red as in the integrator's run, then green.
- Final, on `1e0d250b`: 226 unit namespaces that name a changed fn, key, path or fixture, plus docs-test and comments-test (3,180 tests, 0 failures; scorecard green); 19 headless UI namespaces that name the effects grid, vibes, triggers or editors (249 tests, 0 failures); kondo on `src test scripts` at warning; the reflection check.
- Not run (the integrator's): the full unit and UI suites, `VIBE_FUZZ_SEEDS=200`, the history and replay walks' sweeps, `^:timing` tests, `output-runtime-walk-test`.

## Deviations

1. The three new tests were written after the WIP's code; their red runs are by mutation (above).
2. Undo of a move onto a filled effect cell gives the deleted cell its own on/off only when another cell of the snapshot now holds its slot; a cell cleared and left empty comes back off, as before.
3. `rig_shows/selectors.edn` lost its empty `[2 2]` effect cell: P2's prune drops an empty cell on save, so the fixture no longer round-trips with it.
4. The 44 test files whose only change was the require's place are a commit of their own; in the other 60 it rides in the P2 commit.
