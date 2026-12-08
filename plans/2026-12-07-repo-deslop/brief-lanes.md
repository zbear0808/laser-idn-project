# Repo deslop: phase 2 lane brief (shared by the six area lanes)

Each lane's own brief names its worktree (`../laser-idn-worktrees/repo-deslop-<lane>`), its branch (`repo-deslop/<lane>`) and its area. This file is what they share.

**Base (the owner asked on 2026-12-07 for phase 2 and 3 to run alongside phase 1):** every lane forks from `repo-deslop/integration`, which is phase 1's work up to `3519e9bf` merged with master after the alias sweep (`ba5cd4a0`). Phase 1 is still finishing three homes on `repo-deslop/homes`: the service-id default 0 in `make-projector-config`, `u/error-text`, and `takes/clip-offset`. **Leave every call site of those three as it is**, even in your files: phase 1 changes them, and the integrator merges its last commits into your branch.

**Read first:** the plan `00-overview.md` in this folder (§ 4 "Phase 2", § 7 invariants, § 9 out of scope, § 10 your row, § 12 as built for phase 1), your area's report (`01-views.md` … `06-tests.md`), and the `deslop` skill (`.agents/skills/deslop/SKILL.md`), whose Remove and Keep lists are the rules.

**The owner's answers that reach the lanes** (§ 11, all ★):
- D1: turn kondo's `:unused-binding` on for your own files (the deslop skill's Remove 5 config) and fix what it reports. Don't edit `.clj-kondo/config.edn`: the integrator turns it on after the last merge.
- D4 (lane timeline): an unnamed cell in a recorded clip is named by `u/cell-label` ("A1").
- D6: delete code that only tests call, with the tests that only test it. List each deleted test var in the as-built.
- D7: leave public fns public, even when only their own file uses them.
- D8: the safety-stage lines go to phase 3. Don't touch them, even where the report lists them.

**Phase 1 already did** (`git log 39169412..3519e9bf` on your branch lists it; § 12 of the plan gets its as-built later): the bugs in § 1, every new default and shared helper in § 4's homes table, and their cross-area call sites. Your report's batches that phase 1 took are named in § 4 phase 2. Use those homes; don't re-add a default they hold. If a report item now reads differently at HEAD, trust HEAD and say so in the as-built.

**Rules for every lane:**
- Re-check each report citation at HEAD before editing: the alias sweep renamed aliases (`plans/2026-12-07-alias-drift.md` § 3), and phase 1 moved some lines.
- Behaviour stays the same. A real bug you find gets its own commit with a failing test first, or goes in your reply if it's outside your files.
- Keep list (the deslop skill): type hints and coercions, `cue-timing/finite` reads, per-tick and per-stage catches, catches that go dark, event maps, fine-grained subscriptions, real fallback chains.
- Never delete or loosen a test assertion, except a test that only tests code you delete under D6.
- One commit per report batch, at most ~25 files, `refactor(<area>): deslop <batch>`. Its focused test namespaces run green before the commit.
- Focused tests only: never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark. Six lanes share this machine.
- A frame-touching commit (`animation/`, `routing/`, `services/frame_service.clj`, an effect) takes a contact sheet before and after, named in the as-built.
- Lint before each commit: `clj -M:kondo --lint <your files> --fail-level warning`; before your reply, the whole tree (`clj -M:kondo --lint src test --parallel --fail-level warning`) and `clj -M:mac-arm:reflection` if you touched a type-hinted directory.
- New test helpers get names unique to your lane (kondo `:redefined-var`).

**As built:** `plans/2026-12-07-repo-deslop/as-built-<lane>.md` (NEW, one per lane, so lanes don't conflict): the commits, the tests run with results, what you left and why, and requests for other lanes with the exact text.
