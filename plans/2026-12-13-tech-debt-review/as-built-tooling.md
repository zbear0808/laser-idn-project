# As built: tooling lane (06 quick wins)

**Branch:** `tech-debt/tooling`, from `tech-debt-review/review` (`b151dc39`).

## Commits

- `d2fd1898` tooling: delete prompts/, ai-code-review.yml and linux-install.sh
- `fe86dfbe` deps: drop :java-src-paths, hawk, the :exec-fn pairs and :test-all
- `36682386` docs: pin the deleted agent-practices plan's citations by sha
- `8b3d3b79` plans_check: read 00-overview.md as the entry doc before another 00- doc

## What changed

- **Deleted** `prompts/` (all of it, the Calva prompt too, as the brief said), `.github/workflows/ai-code-review.yml` and `linux-install.sh`. Links fixed: `prompts/**` is out of `build-and-test.yml`'s `paths-ignore`, `.opencode/commands/doc-audit.md` step 2.2 and `.agents/skills/integrate/SKILL.md`. `docs/LINUX_SETUP.md:57-59` downloads the upstream `linux-install.sh` by URL, so it stays as it is.
- **deps.edn:** dropped `:java-src-paths` (`build.clj`'s `compile-java` reads `java/` itself), `hawk/hawk` from `:dev` (nothing requires it), the `:exec-fn`/`:exec-args` pair on `:test` (every test alias runs through `:main-opts`), and `:test-all`, along with the places that named it: the `deps.edn` comment, the `test_runner.clj` ns docstring, `README.md:263`, and `one-receiver-in-every-alias-test`, which now counts 4 aliases.
- **Citations:** every "agent practices NN §x" outside the safety stage now reads `plans/2026-12-01-agent-practices-review/<doc>@74a2ebef §x`. `74a2ebef` is the parent of `38e56a76`, which deleted the plan. The pinned places: `reflection-baseline.edn:2`, `recording_driver_keep_test.clj:2`, `.clj-kondo/config.edn:11`, `build-and-test.yml:73` and `:313`, and `commit-trailers.yml:7` (plus its "20 §5.2"). The baseline's header now lists `dmx` in the output path.
- **plans_check:** `entry-doc` took the first `00-*.md` by name, so `2026-12-04-param-automation` showed `00-audit.md`'s "Review". It now prefers `00-overview.md`, `00-README.md` and `README.md` (the order next-plan's SKILL.md gives), then any `00-*.md`.

## Tests

- `one-receiver-in-every-alias-test`: red after the alias removal (`(not (<= 5 4))`), green after the test was updated.
- `plans_check.clj`: red, the plans table printed `2026-12-04-param-automation | Review`; green, it prints `In progress`, and a diff of the whole output shows no other change. The script has no test namespace: it's a script that calls `System/exit`.
- `laser-show.docs-test` 5/5, `laser-show.output.recording-driver-keep-test` and `laser-show.comments-test` (11 tests): green.
- kondo `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection`: passed.
- deslop: this branch's diff in `src test dev` is two docstrings and one assertion, and there was nothing to remove.

## Deviations

- I pinned more citations than the two the brief names, because they are the same finding (06 #1): the kondo config and the two workflows.
- `linux-install.sh` is also on `plans/2026-12-13-release-build/00-plan.md@5ad5a88d` P5's list to delete. This lane deleted it first, so P5 has one step fewer. I didn't edit that plan.

## Left

- `src/laser_show/animation/test_pattern.clj:27` "(agent practices 20 §5.3)" is in a safety-stage file. The pin would be `plans/2026-12-01-agent-practices-review/20-safety-and-throttling.md@74a2ebef §5.3`, and it needs the owner's yes or a `Safety-reviewed:` trailer.
- Short prose citations like "(01 §5.4)" in `output/*.clj`, `backend/streaming_engine.clj`, `state/rig_file.clj` and `css/shows.clj` name no plan. I didn't check which docs they mean.
- 06 Q4 (the 11-19 README row) and M1–M3 and L1–L2 were out of this lane's brief.
