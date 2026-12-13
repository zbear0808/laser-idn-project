# Halve review P0: tooling lane, as built

**Status:** Done (2026-12-13)   **Last verified against:** 29b58e33
**Branch:** `halve-review/p0-tooling` from `halve-review/integration` at daee4a3f

## Commits

| Commit | What |
|---|---|
| `0a8f7d78` | `plan_links.clj` also pins `plans/` links in `plans/`, `docs/` and `.github/` (`.md`, `.yml` too) |
| `ac15eb05` | Delete the 146 probe files under `plans/` (87 `.clj`/`.edn`, plus their `.sh`/`.py`/`.java`/`.patch` and the `.txt`/`.tsv` results they wrote); 36 links pinned `@0a8f7d78` first |
| `ee4f870f` | `plans_check.clj` warns on a tracked file under `plans/` that isn't Markdown, a `mockups/` file or an image; planning-guide rule 11 says so, and that `plan_links` now covers `plans/`, `docs/`, `.github/` |
| `b5f71328` | Delete `scripts/alias_sweep.clj`; its two mentions (`.clj-kondo/config.edn` comment, `clojure-practice` skill) now say rename what kondo lists |
| `3c057454` | Replay golden one row per line; rig-shows golden one cue per line, same `{show {cell {beat …}}}` shape; both writers print the new layout |
| `29b58e33` | Docstring cap in `scripts/`, `dev/`, `build.clj`, the skills' scripts |
| (next) | For the devices lane: `scripts/callgraph.edn` drops the five `jfr-profiler` REPL vars from `:keep` and the IDN-constants `:keep-regex`. On this branch alone `clj -M:callgraph dead` lists those vars until devices merges; `callgraph-test` (fixture config) and `test-pyramid check` are green |

## Tests run

- `laser-show.routing.rig-shows-test`, `laser-show.timeline.replay-test`: green on the old goldens with the new writers, and on the new goldens (30 tests, 527 assertions). `record-golden!` rewrote the rig golden; the replay golden written by the test when missing is byte for byte the committed one.
- `clojure -X:callgraph callgraph-test/run` (12/38), `clojure -X:test-pyramid test-pyramid-test/run` (13/42): green.
- `laser-show.docs-test`, `laser-show.comments-test`: green.
- `plans_check.clj`: 0 warnings at HEAD; a staged `plans/…/probe.clj` gives the new warning. `plan_links.clj --check` ran before the deletion (36 to pin, 0 by hand).
- `clj -M:strip-comments --check scripts dev build.clj .clj-kondo/hooks .agents`: nothing.
- kondo `src test scripts` and `dev` at `--fail-level warning`: 0/0. The reflection check: passed.

## Lines (count-loc rule: non-blank, non-`;`)

| Path | Before | After |
|---|---|---|
| `plans/` (Clojure) | 6,344 | 0 |
| `scripts/` | 1,369 | 1,146 |
| `dev/` | 1,113 | 1,007 |
| `build.clj` | 74 | 66 |
| `.agents/` scripts | 969 | 973 |
| `replay-golden.edn` | 2,236 | 65 |
| `rig_shows/golden.edn` | 1,164 | 48 |
| writers (`rig_shows_test`, `replay_test`) | 684 | 692 |
| **Repo, `count-loc.sh` Clojure Code** | **185,940** | **175,984 (−9,956)** |

## Deviations

- Deleted the probes' non-Clojure scripts and printed results too (08 item 2; the integrator's note allowed the results), so the new `plans_check` warning starts at zero. Mockups, screenshots and every `.md` stay.
- Pinning edited five Markdown files: `ux-review/04-live-operation.md`, `consolidation-review/{10-dead-input,brief-dead-code,brief-wave2}.md`, `halve-review/08-tooling-docs.md`. A link to a folder pins as `…/probes/@sha` (the tool puts `@` after the slash). `plan_links` only finds full `plans/…` paths: relative mentions inside a folder (`probes/x.clj`) stay unpinned (verify-b counted ~188).
- Edited `.clj-kondo/config.edn` (one comment) though I own only `hooks/`: it was alias_sweep's reference.
- Contracts moved out of capped docstrings: the call graph's model to a new "The call graph" section in `.agents/skills/architecture-review/SKILL.md`; `watch!`'s `:close-arrived?` to `app-repl`'s list. The other ones were already in `docs/CLJFX_DEV_TOOLS.md`, `app-repl` or `test-pyramid`'s skill. No `docs/` file changed.
- `.agents` grew 4 lines: the `plans_check` warning.

## Left

- `dev/cljfx/dev/help.clj` (Q08-4), the Markdown folders (H-5, Q08-2, Q08-3), `ai-code-review.yml` (08 F5, not in this lane's list).
- `rig_shows_test.clj` and `replay_test.clj` ns docstrings: the domain lane's.
