# Grid addressing P0–P3: as built

Branch `grid-addressing/p0-p3`, worktree `../laser-idn-worktrees/grid-addressing-p0p3`, base master `85213beb`.
Answers taken: G1 B (stable cue ids), G2 a (the effects grid too, reading order), G3 a (resizable to 16×16).

## Commits

| Commit | Phase | What |
|---|---|---|
| `eb69669d` | P0 | `test(grid)`: five pins in `laser-show.events.grid-addressing-test`, positional events only, read back by slot |
| `eb6e1519` | P1 (+P1t) | `feat(grid)`: cues by stable id, the grid a layout over them |
| `3e728b1a` | P3 | `feat(grid)`: the Grid tab sets the grid's size, up to 16×16 |

**P2 did not land** (see Deviations). Its work in progress is a patch outside the repo:
`/Users/zubair/Documents/github/laser-idn-worktrees/grid-addressing-p2-wip.patch` (6,762 lines, applies on `eb6e1519`).

## What P1 built (citations at `eb6e1519`)

- NEW `src/laser_show/state/grid.clj`: keys `[:cue id]` / `[:fx id]`, the layouts `[:grid :cues]` and `[:grid :effects]` (`{[col row] uuid}`), `ensure-at` (`:171`), `delete` (`:179`: chain, slot, bindings, vibe refs, run), `move` (`:194`: the layout only; a filled target is deleted first), `prune-empty` (`:246`) and `keep-empty` (`:262`): a cue an editor or learn made on an empty slot is no edit, isn't saved, and survives undo.
- `state/persistent.clj`: `check-cues!` (`:87`) refuses a non-uuid cue key, a slot naming no cue, a cue placed twice, a cue with items on no slot; `grown-to-layout` (`:288`) grows `[:grid :size]` to show every slot. `project-files` prunes empty cues.
- `state/domains.clj`: `[:grid :cues]`, saved under `[:grid]` in `project-metadata.edn`, undoable.
- Everything that names a cue holds its key: bindings (`:trigger-cue :target`), vibe pools, flash cue and bed, `[:playback :active-cues]`, chase markers and `:chase-sources`, voices, recorded clips' `:recorded :cell` (P1t), cue warnings. Bindings dispatch NEW `:grid/trigger-key`, `:grid/activate-key`, `:grid/release-key`; the views stay positional.
- `vibes/refs.clj`: `move-cue` and the rename helpers are gone.
- `timeline/shows.clj`: `key-order` (`:86`) takes state (placed cues by slot, unplaced by id, then shows); `cue-at` (`:63`) and `grid/chain` read without building a path (the per-tick cost: `tick-ilda` back under its baseline).
- `input/learn_attempt.clj`: `cell-target` (`:59`) is the cue's key, or the slot while empty; `resolved-target` (`:68`) places an empty cue for it when the learn starts.
- Cue editor: `:cue-chain/open-editor` stores `:cue id`; the view (`views/dialogs/cue_chain_editor.clj:24` `editor-cue`) follows its cue's slot while it moves.
- `services/frame_service.clj:104`: the render context carries `:cue-layout`, so a cue's column target follows its slot.
- Default show and `test-resources/recorded-shows/*.edn` rewritten to ids. The default cues' ids equal the test helper's ids for their slots.
- Test support: `test/laser_show/test_support/grid.clj` (`tg/cid`, `tg/ck`, `tg/with-cue`, `tg/set-cues`, `tg/placed`, `tg/cue-path`, `tg/assoc-cue-in` …).

## What P3 built (at `3e728b1a`)

- `events/handlers/grid.clj:129` NEW `:grid/set-size {:cols :rows}`: either dimension, 1–16 (`grid/size?`); a shrink that would hide a cue or effect cell is refused with a notice naming the slots ("D6"). Undo label "Resize Grid"; the show lock refuses it.
- `views/tabs/grid.clj:29` `size-control`: Columns and Rows spinners (`#grid-size-cols`, `#grid-size-rows`) through `applied-value`, so a refused shrink shows the size that applies.

## Tests run

- P0: the five pins green on `85213beb`, unchanged in their assertions through P1 (only the two helpers' bodies changed).
- P1, CLI: the 122 unit namespaces that name a changed fn, event key or path: 2,243 tests, 240,489 assertions, 0 failures. Headless UI: 48 namespaces that touch the grid, vibes, triggers and editors (515 tests; 13 red on the first run, fixed, the 9 namespaces re-run: 108 tests green). `comments-test`, `docs-test`, the reflection check and kondo (`src test scripts`, warning level) clean. `laser-show.events.core-test` and `routing.rig-shows-test` fail only in a `:dev` REPL (dev-mode's lost-update metadata); green in the CLI.
- P1's new tests (`state.grid-test`, `grid-handlers-test/move-onto-a-filled-cell-deletes-its-cue-test`, `persistent-test/a-layout-naming-a-missing-cue-is-refused-test`) were written with the change, not run red on the old code first: a deviation from red-then-green. The P0 pins were the red/green guard: green before and after.
- P3: `grid-handlers-test/set-size-refuses-to-hide-a-cue-test` red first (8 failures, no handler), then green; `grid-handlers-test`, `history-handlers-test`, `show-lock-test`, `views.grid-desc-test`, `applied-controls-test`, `grid-tab-test`, `comments-test`, `docs-test` green; UI `grid-test` (with NEW `the-grid-grows-to-the-size-set-test`), `applied-value-test`, `toolbar-test` green (41 tests).
- Not run (the integrator's): the full unit and UI suites, `VIBE_FUZZ_SEEDS=200`, the history and replay walks' sweeps, `^:timing` tests.

## Deviations, and why

1. **P2 is not landed.** Its source changes are written (effect chains `{uuid chain}`, `[:grid :effects]`, `[:fx id]` keys everywhere a cell is named, `:effects/toggle-key`, reading-order combining, `refs/move-fx` deleted, `effect-cells-using` by layout, history sources as fx keys, the effect editor following its cell), but about 45 unit namespaces were still red when the lane ran out of room, and the WIP showed `tick-show` allocating +79 % over its scorecard baseline (1.31 MB vs 0.73 MB a tick): something in the show path (`show-grid`/`lit-cells` per tick, or the replay's `live-cells`) needs a look before it lands. The patch above holds all of it, including the test conversions and `tg/fid`, `tg/fk`, `tg/with-fx` … helpers.
2. **P3 before P2.** The plan's lanes table makes P3 depend on P1 only; done first so a whole phase landed.
3. **Contact sheets:** P1 changed `services/frame_service.clj` only in how a cue's column is found; the frame goldens and `rig-shows-test` (which plays cues through the contact-sheet path) stayed green, but no before/after sheet was drawn for P1. For P2 the "before" sheet is `debug-output/p2-two-point-cells-before.png` (a circle, Translate x 0.5 at [3 3] then Rotation 90° at [0 3], map order: the circle moves up); no "after" yet. In reading order it should move right.
4. The cue editor keeps `:col :row` beside `:cue`: if its cue is deleted (another cue moved onto it), the view falls back to the stored slot, which may now hold the moved cue. The list selection state is still keyed `[:cue-chain col row]`.

## What's left

- P2: apply the patch on this branch, fix the remaining red namespaces (the list is the 45 in the lane's last run: vibes handlers, subs, step-grid, engine, show-clock-replay, history …), find the `tick-show` allocation, draw the after sheet, then the effects-grid contact sheets per AGENTS.md § Frames.
- The formats lane's `menu/unknown-effects-text` reads `[:chains :cue-chains]`, `[:chains :effect-chains]` and `[:chains :shows]` with `select-keys` at any depth: cues stay under `[:chains :cue-chains]` (uuid keys), so nothing to change for P1; P2 keeps `[:chains :effect-chains]` too.
