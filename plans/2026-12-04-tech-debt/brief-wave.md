# Brief: tech-debt wave of 2026-12-12

Shared context for the four lanes of this wave. The owner answered **all ★** on 2026-12-12 (`00-overview.md` § Status, the Decisions line). Each lane forks from `tech-debt/wave` and writes its As built in its own plan file's `## As built` section (and its Status line).

## Read first

- `00-overview.md` § Status at `e842569c`: your plan's row.
- Your plan, and its status report: 04 and 13 are in `status-d.md`, 09 in `status-g.md`, 11 in `status-e.md`. The reports have the current file:lines as of `e842569c`, and the edits a refresh needs.
- `origin/master` has moved about 450 commits since then, including the legacy removal (`02e266e3`: `state/migration.clj` is gone, `test-support.rig-shows` replaced `routing.legacy-shows-test`, `common.util/maps-or-nil?` is new). **Re-check every citation at HEAD before you edit.** Refresh the plan sections for your phases (current behaviour, file:lines, counts) in your first commit, and mark them built in your last.

## Rules

- AGENTS.md applies, especially the § Parallel Agents focused-tests rule, § No Users Yet, and the Safety Stage.
- Each behaviour change gets its failing test first. Run it red, then green, and record the red run in the commit body.
- Edit only what your section owns. A change you need elsewhere goes under "Requests for other lanes" in your reply.
- Before your last report: kondo as CI runs it (`clj -M:kondo --lint src test scripts --parallel --fail-level warning`); the reflection check (`clj -M:mac-arm:reflection`) if you touched a type-hinted directory or the baseline; `docs-test` and `comments-test`; the `deslop` skill on your diff. Leave `git status` clean.
- Platform `mac-arm`. UI tests run headless, one namespace at a time (`targeted-ui-testing` skill).

## Lane 04: plan 04 phases 1–2 (`tech-debt/04-p1p2`)

The scheduler, then the async helper, which fixes two live bugs:
- an `Error` in the device scan leaves Scan stuck (`events/core.clj`, the scan's `catch Exception`);
- `:recent/read`'s future has no catch.

Write both bugs' failing tests first. The decisions are 04.1 ★ (no timer ids), 04.2 ★ (a stopped app's timers fire and are dropped) and 04.3 ★ (the FX-thread effects use the async helper). Reuse `common.worker/daemon-factory`. Count the bare futures again at HEAD: there were 10 at `e842569c`.

Owns: `events/core.clj`, plan 04's NEW namespaces for phases 1–2, `app.clj`'s `events/set-dispatch-fn!` lines, `.clj-kondo/config.edn`'s `events.core` sleep exemption and the `future` ban entry, `test-resources/reflection-baseline.edn`'s `events/core.clj` entry, their tests, and plan 04.

## Lane 13: plan 13 phases 2, 4 and 5 (`tech-debt/13-lint`)

Then delete the plan (rule 11) as the last commit, after pinning code links with `plan_links.clj`.

- **Phase 2 and 5:** the `^long` hint on `fit-guard/budget`; every redundant coercion (11 at `e842569c`; recount); the nine info linters to warning (13.3 ★); lint `dev/` in its own CI step and AGENTS.md command (13.2 ★).
- **Phase 4's leftovers:**
  - narration in `cue_chain.clj` and `effects.clj`;
  - the dead `:chain/add-item` name;
  - `faders.clj`'s restated cue slots and their two pins;
  - the `app.clj` logs that drop their throwable;
  - consolidation 09 F4's two items (inline `keepv-indexed`, make `max-park-nanos` private).

Owns: `.clj-kondo/config.edn`'s linter levels, `deps.edn`'s kondo alias if needed, `.github/workflows/build-and-test.yml`'s lint step, AGENTS.md's lint command line, every file a coercion or `dev/` lint fix lands in, `app.clj`'s log lines, `animation/fit_guard.clj`, `common/util.clj` and `common/timing.clj`, `cue_chain.clj`, `effects.clj`, `faders.clj`, and plan 13.

## Lane 09: plan 09 P1 and P2's leftovers (`tech-debt/09-p1`)

- **P1:** NEW `test-support.pipeline` (`run-event` and the undo helpers), with consolidation `06-tests-a` F6's six runners in mind; `ui/holds-for!`, `tooltip-text`, `start-test-drag!`; and an `assert-no-node!` that waits. Adopt the helpers only where P1 itself says; P5's mass adoption is a later wave.
- **P2's leftovers:**
  - the `^:os-specific` tags on `dialogs_test` and `setup_dialogs_test`;
  - the two positive controls;
  - the non-gating macOS step.
- **The replay flake** (plan 09 § Handed over, from legacy-removal): make `show_clock_replay_test/a-pass-recording-the-look-leaves-it-on-test` wait on its write, as written there. The 50-runs-alone check waits for the integrator.
- The decisions are D1–D4 ★.

Owns: `test/laser_show/test_support/**` (NEW `pipeline.clj`), `test/laser_show/ui_test/testfx.clj` and the UI files P2 tags, `show_clock_replay_test.clj`, `.github/workflows/build-and-test.yml`'s macOS steps only, and plan 09.

## Lane 11: plan 11 P1, plus P2's missing pin (`tech-debt/11-p1`)

- **P1:** NEW `chrome_reads_test.clj`, which pins what the toolbar, tab bar and status bar read.
- **P2's missing pin:** `rig-test/output-key-covers-drivers-test`.
- Strike P2 from the plan as built (`3c52f52c`, `5c82a39b`, `e2627d0a`).
- Decisions 11.1–11.3 are ★.

Owns: NEW `chrome_reads_test.clj`, `test/laser_show/routing/rig_test.clj` (the one new test), and plan 11. Tests only: if a pin shows a view reading too much, report it, don't fix it.

## Shared files

- **`.clj-kondo/config.edn`:** lanes 04 and 13 own separate entries.
- **`.github/workflows/build-and-test.yml`:** lane 13 owns the lint step, lane 09 the macOS steps.
- **`app.clj`:** lane 04 owns the dispatch lines, lane 13 the log lines.
- **`test-support`:** lane 09 owns it. A new test in another lane may call a helper on `origin/master`, but not one lane 09 is adding.

## Reply

Under 3,500 characters: commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.
