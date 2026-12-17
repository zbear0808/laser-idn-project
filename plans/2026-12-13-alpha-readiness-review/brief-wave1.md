# Alpha build, wave 1: shared lane brief

The owner answered **all ★** on every alpha plan (2026-12-13), including the questions that ask for a safety yes. A commit that changes a safety-stage file (AGENTS.md § Safety Stage) carries `Safety-reviewed: owner all-★ on <plan> <question id>, 2026-12-13`. Standing approval applies: build your phases to the end without asking, unless you hit a new decision, a safety test you can't make pass, or work that needs hardware. Then stop and report.

The integrator is the session that started you. It merges each lane into `alpha/integration`, fixes what breaks where lanes meet, runs the full gate once, and lands on master. You never merge, rebase or push. The exception is the release lane, which may push its own branch and dispatch workflows on it.

## Lanes (all branch from master `661d158f`)

| Lane | Worktree (`../laser-idn-worktrees/…`) | Branch | Plan and phases | Owns |
|---|---|---|---|---|
| dark | `dark-means-dark-p1p3` | `dark-means-dark/p1-p3` | `plans/2026-12-03-dark-means-dark/@5ad5a88d` P1–P3 | what its plan names: timing/transport handlers, `animation/cue_timing.clj`, `vibes/engine.clj`, the BLACKOUT button(s), the New/Open reset of BLACKOUT |
| diag | `diagnostics-p1p4` | `diagnostics/p1-p4` | `plans/2026-12-13-diagnostics/@5ad5a88d` P1–P4 | NEW `common/build_info.clj`, `resources/logback.xml`, `app.clj` (`-main`, logging), the Help menu items, `views/dialogs/about.clj`, save/open failure reasons in `state/persistent.clj` |
| settings | `machine-settings-p1p3` | `machine-settings/p1-p3` | `plans/2026-12-13-machine-settings/@5ad5a88d` P1–P3 | NEW app-dirs module, `settings.edn`, the rig, recent and add-on paths, the `[:config]` split, the menu Open/New sync dispatches, MIDI device in bindings |
| release | `release-build-p1p3` | `release-build/p1-p3` | `plans/2026-12-13-release-build/@5ad5a88d` P1–P3 | `.github/workflows/release.yml`, `build.clj`, NEW `build_test.clj`, the Info.plist resources, `dev/jar_smoke.clj` |
| safety | `alpha-safety-gaps-p0p5` | `alpha-safety-gaps/p0-p5` | `plans/2026-12-13-alpha-safety-gaps/@5ad5a88d` P0–P5 | `plans/2026-11-25-manual-checks.md` rows, `views/dialogs/confirm.clj` and the safety-question marking, the laser-safety notice dialog and README section, the dark frames before close (streaming engine, driver contract C-13), the scan-rate warning, the wall-clock stale check |

## Where the lanes touch

The integrator resolves these overlaps; don't edit another lane's lines to avoid them:
- diag and settings both edit `state/persistent.clj`. diag owns `write-project!`/`open-project`'s reasons; settings owns paths and the `[:config]` mapping. diag's log folder uses its stopgap `persistent/default-log-dir`, which settings P1 replaces after the merge.
- diag, settings and safety all edit `events/handlers/menu.clj` and the menu view: Help items (diag, safety's Help → Laser safety…) and the Open/New sync (settings).
- diag (`-main`) and safety (the notice at start) both edit app start. The notice shows after the stage opens, from the view/event side; `-main` only catches and logs.
- dark and safety both touch the stop path. dark owns what Stop and BLACKOUT do to cues; safety owns what an engine sends at close, and the stale check.
- release reads diag's version and log line for P4's smoke. Wave 2 does P4, so you don't need them now.

## Rules for every lane

- Your plan's as-built note goes in the plan folder as `as-built-<branch-suffix>.md`, e.g. `plans/2026-12-13-diagnostics/as-built-p1-p4.md@5ad5a88d`. Commit it on your branch, and set your plan's Status line to `In progress` with your commits.
- Focused tests only (AGENTS.md § Parallel Agents). Name new test helpers with your lane's prefix.
- Before your last reply: kondo `clj -M:kondo --lint src test scripts --parallel --fail-level warning` is clean; run the reflection check (`clj -M:mac-arm:reflection`) if you touched a type-hinted dir; the `deslop` skill on your diff; `git status` clean.
- This machine is mac-arm.
