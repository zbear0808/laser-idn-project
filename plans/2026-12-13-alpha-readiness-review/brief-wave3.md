# Alpha build, wave 3: shared lane brief

The rules are those of `brief-wave1.md` and `brief-wave2.md` in this folder. The owner answered all ★ on every plan, safety yes included. Run focused tests only. Your as-built note goes in your plan's folder. Never merge, rebase, push or use `git stash`: the stash is shared by every worktree. Use a WIP commit or a patch file outside the repo instead.

Waves 1 and 2 are on master. Before you reply, grep `test/` for every function, event key, state path and UI text you changed, and run each namespace that names one, UI namespaces included.

## Lanes (both branch from master `<BASE>`)

| Lane | Worktree | Branch | Plan and phases | Owns |
|---|---|---|---|---|
| grid | `grid-addressing-p0p3` | `grid-addressing/p0-p3` | `plans/2026-12-13-grid-addressing/@6770f13d` P0, P1 (with P1t: H-1 is unanswered and the Shows stack stays), P2, P3 | the cue and effect grids' state shape, `state/grid.clj` (NEW), `vibes/refs.clj`, play keys, bindings' targets, the reader for `[:grid]` and the chains, the default show, the Grid tab's size control |
| formats | `file-format-versions-p3p5` | `file-format-versions/p3-p5` | `plans/2026-12-13-file-format-versions/@6770f13d` P3, P4, P5 only | `output/api.clj`'s frame readers and the add-on `:api` check (`output/addons.clj`, `docs/OUTPUT_DRIVERS.md`, `test-resources/addons/`), unknown effects (`animation/effects.clj` and its report), `safety/normalize`'s refusal of unknown zone keys |

P1, P2 and P6 of file-format-versions (the stamps, newer files read-only, the AGENTS.md text) come after grid lands, so format 1 is born with grid ids.

## Where they touch

- formats P4 (unknown effects) and grid P2 (the effects grid by id) both touch the effect chain path. formats owns what happens to an unknown effect id; grid owns how a cell is keyed.
- formats P5 is the safety stage (`animation/safety.clj`). Its commits carry `Safety-reviewed: owner all-★ on file-format-versions Q5, 2026-12-13`.
