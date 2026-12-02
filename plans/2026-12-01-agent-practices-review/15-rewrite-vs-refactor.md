# 15. Rewrite vs refactor

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (master is now d37a9449; the later commits don't touch this topic)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** The repo already replaces bad modules behind a contract in planned phases, and those replacements needed few fixes. Write that down as a short "replace or refactor" rule. Don't adopt "wipe the namespace and regenerate".

## 1. The idea, for this repo

When an agent-written namespace has the wrong abstraction, write a new one against a stated contract and delete the old one, instead of patching it turn after turn. This needs a real contract: named tests that pass on the old code, golden output, and saved-file and driver tests.

## 2. What already exists (file:line)

- The planning guide asks for most of the contract: invariants that "become the tests" (`.agents/rules/planning-guide.md:26`), named test vars (`:29`), reuse first (`:17`), alternatives (`:53`). It doesn't say when to replace a module rather than edit it.
- `.github/copilot-instructions.md` says nothing about rewriting, refactoring or saved-file compatibility.
- `prompts/refactor-clojure-file.md:101` ("this is refactoring, not rewriting") is a whole-file style pass, run in batch by `prompts/scripts/refactor_clojure.py`. No agent instruction, skill or CI job refers to either (grep). The script's only commit is `b38e5479` (2026-01-23); the prompt's only later change, `44bf2a43`, aligned its cljfx text.
- Contracts that would guard a rewrite:
  - `test/laser_show/routing/legacy_shows_test.clj:1-15`: six saved shows checked against `golden.edn`, recorded from the old code at `c067030`;
  - `state/persistent_test.clj` (41 tests) and `state/migration_test.clj` (21);
  - for the driver API (`:api 1`, `docs/OUTPUT_DRIVERS.md:46`), `output/addons_test.clj` (28) with `test-resources/addons/`.

## 3. Evidence of need

From git log, grep and wc; nothing was run.

**Early era (Dec 2025–Feb 2026, no plans): wipes.** A first cljfx UI (`ui_fx/`, +6,368 lines, `07f381f5`) was "mostly broken" 3 hours later (`e09a927b`). `68281cc8` deleted it with the seesaw UI (−13,315 lines), and a new grid was up 2 hours later (`737688cc`). Zones were removed (`839e2d44`), and zone routing worked again 3 weeks later (`a2043c27`). State kept being redone (`181c01b2`: "won't be the last"). The wipes were fast, but with no contract each area came back again.

**Agent era (Nov 2026): replacement behind a contract.** 112 src files were added and 5 deleted. Each replacement wrote a new namespace with named tests, moved the callers to it and deleted the old code in the same phase:

| Replacement | Contract | Commits / fixes |
|---|---|---|
| NEW `timeline.model` and `timeline.layout`; `track_logic.clj` deleted (`26e0f84a`); editor rewritten, +620/−1,112 (`ad190728`) | timeline-rework 00:47, :115; 02:78 (at `2d1f8130^`) | model 10/0; layout 4/0; editor 2 fixes since |
| Vibes replaced `triggers/core`, `definitions` and `state_machine` (`9177b1e3`) | vibe-mode 00:341 "no reader or dispatcher … `[:triggers]` is not saved (probe v3)"; :408 rejects the generic machine (at `6bedf257^`) | `vibes/engine.clj` 8/1; the 4 small trigger helpers were kept |
| Show clock replaced the preview timer | show-clock 00:14, probe c9: frames "byte-identical to the ones before" | 19/4 |
| NEW `routing/compose.clj` | `legacy_shows` golden | 5/1 |

The long refactors were different work. The most-changed files are registries: `subs.clj` (140 commits), `state/domains.clj` (115), `events/core.clj` (87). Most of their commits since November are `feat` (51 of 98, 39 of 77): growth, not a treadmill. The largest refactor, the cljfx reactivity pass, fixed one pattern spread across the views: about 70 commits over 60 src files between the audit and its retirement (`44bf2a43..2c92ae60`). Regenerating wouldn't have helped.

The principle's own example doesn't apply: `animation/interpolation.clj` is 54 lines, pure, with 2 commits and 8 tests.

## 4. Cost and risks here

- Views and registries have weak contracts. Views have some unit tests (31 files), but the TestFX suite pins most of their behaviour (about 50 files; the macOS job takes about 60 min, `c3de6b62`). A regenerated view can pass kondo and the unit tests and still break.
- Users see saved project, rig and show files and add-on drivers. A regenerated namespace that renames a saved key or a driver key breaks them unless the §2 tests run.
- Regenerating drops fixes that live only in code, such as the 12 Link, timecode and playback fixes in `events/handlers/timing.clj` since November. Tests must pin them first.
- Git doesn't record turns or tokens, so "went better" rests on fix counts.

## 5. Recommendation

Add rule 12 to `.agents/rules/planning-guide.md`, with a line in template §9:

> **Replace or refactor.** If the abstraction is the problem, say which you'll do and why. Replace (write the new one, delete the old in the same phase) only if: (a) the module has a narrow seam and its callers are listed with `file:line`; (b) named tests, plus golden data for output or saved files, pass on the *old* code first; (c) `persistent_test`, `migration_test`, `legacy_shows_test` and the add-on tests stay green, or the plan names the migration. Otherwise refactor in place. Registries and view namespaces are refactored, never regenerated.

On a phase branch, if fresh agent code still fails its named tests after 2–3 fix rounds, reset the branch and re-run the phase with a tighter contract.

Modules that would qualify today: `timeline/model`, `timeline/layout`, `routing/compose`, `routing/step_grid` (21 tests), `routing/refs` (16), `animation/keyframes` (17), `idn/fragmentation` (8, plus `fake_dac`). None needs replacing now. Leave the refactor prompt as a style pass, or retire it and its script.

## 6. Overlaps

- Tests and golden data as the contract: the testing principle.
- Plans as specs, one branch per phase: the planning principles.
- Stale prompt files: the instruction-hygiene principle.
