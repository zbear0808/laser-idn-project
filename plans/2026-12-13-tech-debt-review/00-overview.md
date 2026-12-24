# Tech-debt review: overview

**Status:** In progress (2026-12-13): Phases 0–2 landed; Phase 3 open   **Last verified against:** 801b24f4

Six reviewer agents, one perspective each, read the code at 801b24f4. Fresh reviewers then checked each High finding against the code.

| # | Perspective | File | Highs | Verdicts |
|---|---|---|---|---|
| 01 | Dead code | `01-dead-code.md` | 0 | – |
| 02 | Duplication | `02-duplication.md` | 0 | – |
| 03 | Conventions | `03-conventions-slop.md` | 0 | – |
| 04 | Architecture | `04-architecture.md` | 2 | 2 confirmed (A's counts are low: 284 defs, 214 commits) |
| 05 | Test debt | `05-test-debt.md` | 1 | confirmed, but overstated: `busy-open-says-in-use-test` partly covers it |
| 06 | Docs and tooling | `06-docs-tooling.md` | 0 | – |

**Deleted once finished (2026-12-24):** `brief-phase01.md`, `brief-phase2.md`. Read one with `git show 3feab830:plans/2026-12-13-tech-debt-review/<file>`.

## Cross-cutting themes

1. **Bad-number checks written by hand** (02, 03): `vibes/rotation.clj:19`, `animation/fit_guard.clj:19` and `animation/effects.clj:197` check finiteness themselves. Fix: use `cue-timing/finite`/`finite-in`. The copies in `safety.clj` and `frame_rules.clj` need the owner's yes.
2. **Helpers left in view namespaces** (02, 04): `count-text`, `whole-long`, `owners-text`, `number-text` and `addon-title` are copied, and the copies disagree (`##Inf` → `Long/MAX_VALUE`). Fix: one shared `common/text` namespace. `events.helpers` moves to `common/` too, and kondo then bans it.
3. **`or` defaults and copied colour palettes** (03, 02): 29 literal `or` defaults, 9 `:or` blocks in `generators.clj`, and 4 copies of the colour palette. Fix: put each default in a constructor or `state/domains`, keep one palette, and add a source test whose allowlist only shrinks.
4. **Plans the 12-07 reviews made that nobody carried out or retired** (04, 06, 01): `survey-followups`, the protocols overview and `zones-revisions` are out of date. Fix: re-check them, then delete or shrink them.
5. **Shared test helpers not used** (02, 05): private `eventually` loops, temp-dir helpers, `close?`/`near?` helpers, and 39 files that call `Thread/sleep`.

## Ranked priorities

**Phase 0: safety net**
- Fix the output-lifecycle flake and untag `output_lifecycle_test.clj:817`. This needs an output walk step and a 200-seed sweep (05).
- Add a test that compares `pass-takes` with the `sp-*` overlay fold before anything merges them (04).
- Add a source test for `or`/`:or` defaults in the pure dirs (03).

**Phase 1: quick correctness wins**
- Theme 1, using the finite helpers (02, 03).
- Theme 2: one `number-text` and one `owners-text`, with a test for Inf and NaN (02).
- One port-range check, read from the driver's descriptor (02).
- Make three vars private, and fix the call graph's handling of `deftype` (01).
- Delete the leftover tooling: `prompts/`, `ai-code-review.yml`, `linux-install.sh`, and the dead keys in `deps.edn` (06).
- Untag the dialogs flake, which is a real Enter-cancels bug (05).

**Phase 2: structural**
- Split `subs.clj` by domain, starting with `subs/vibes.clj` (04).
- Split the boundary in `recording/boundary` into a classifier and an apply step, then use one fold, then split the file (04).
- Move take editing out of `timeline/model.clj` into `takes.clj` (04).
- Close the dependency gaps: `events.helpers` and `input/learn` (04).
- Theme 3 defaults: `generators.clj`, `timeline/replay.clj` and `rig_file.clj`. Check frame contact sheets before and after (03).

**Phase 3: polish and test speed**
- Move pure rules out of the slow cross-OS UI tests: dialogs, clipboard, cue-chain and automation (05).
- Add unit tables for `normalize-spans` and `crossed?` (05).
- Move the shared test helpers in (theme 5).
- Cut `CLJFX_STATE_MANAGEMENT.md` down to the app's own rules (06).
- Retire stale plans and add a deleted-plan citation check to `plans_check` (06).

## Dependencies

- `subs.clj` split: run it when few lanes are open, because it conflicts with every UI lane.
- Theme 2 comes before the `subs.clj` split, since `addon-title` lives in `subs`.
- Merging the two recording folds waits for the Phase 0 comparison test.
- The test-helper cleanup belongs to one lane, since it overlaps 02 and 05.

## Open decisions

- **Q1. Unconnected protocol code** (`dmx/`, and Art-Net timecode in `timecode_hub.clj:95-146`, about 105 call graph rows): connect it in the protocols plan, or mark it staged in the call graph config? *Recommend:* mark it staged now, and add a protocols step that connects it.
- **Q2. Safety-stage finite copies** (`safety.clj`, `frame_rules.clj`): may they use `cue-timing/finite`? It's a refactor that leaves the safety assertions alone. *Recommend:* yes, with a `Safety-reviewed` trailer.
- **Q3. Unmerged branches no plan names** (cue-browser ×3, journey-tests, ui-gallery and others, per 06): keep them or prune them? *Recommend:* prune, after a last `scripts/lanes` look.
- **Q4. `services/rasterizer.clj`**: move it to `test_support` now, or keep it for NDI output? *Recommend:* move it; it can come back with the NDI phase.

**Owner answers (2026-12-13): all ★.** Q1: mark it staged and add a protocols step. Q2: yes, with a `Safety-reviewed` trailer. Q3: prune. Q4: move it.

## 10. Lanes, Phases 0 and 1 (base `tech-debt-review/review`)

| Lane | Branch / worktree | Owns |
|---|---|---|
| finite | `tech-debt/finite` | finite helpers (theme 1, including the safety copies per Q2), shared text helpers (theme 2), the port-range check, `addon-title` |
| dead | `tech-debt/dead` | 01: three vars made private, `deftype` in the call graph, staged rows (Q1), moving the rasterizer (Q4), the protocols header |
| tooling | `tech-debt/tooling` | 06 quick wins: delete `prompts/`, `ai-code-review.yml`, `linux-install.sh` and the dead keys in `deps.edn`; the reflection-baseline header; pin the deleted-plan citations outside the safety files |
| lifecycle | `tech-debt/lifecycle` | 05 #5: the output-lifecycle flake, the walk step, untagging the test |
| pins | `tech-debt/pins` | Phase 0: the `pass-takes` vs `sp-*` comparison test, and a source test for `or` defaults with an allowlist that only shrinks |
| dialogs | `tech-debt/dialogs` | 05: the Enter-cancels bug in `dialogs_test.clj:261`, and the `streaming_status` flaky-mac tag |

Merge order: tooling, dead, finite, pins, dialogs, lifecycle.

## Found during the Phase 0/1 gate

- **G1. C-13, a close after a lit frame with no dark tail.** The 200-seed `output-runtime-walk-test` fails 1–2 seeds in 200, with nothing else running on the machine. It fails on master (`origin/master` at the merge: seeds 19 and 103) as well as on this branch (seeds 100 and 141), and each seed passes when run alone. So it is a race in the engine's close path that this work didn't cause. Dark on close is a safety invariant, so the fix goes to the owner before it is built. Next: reproduce with a fixed seed under load, then name the race at `file:line`.
- **G2. Windows clipboard flake.** `clipboard_test.clj:244` (`copy-lights-the-same-chains-paste-test`) timed out waiting for the paste on Windows UI shard 4/4, in run 49355848664. It passed on Windows one commit earlier, in run 49351400803, and the only commit between the two doesn't touch the UI. It passes locally on macOS. It failed again the same way on Windows 4/4 in run 49364556404 (`default-project/p3`, which doesn't touch the clipboard or the projectors tab) and passed 3 of 3 locally: a Windows-only flake, tracked here.
- **G3. Open question:** should the quantize, ILDA export and rekordbox import dialogs also open with OK focused? A dropdown takes focus first in those, so Enter doesn't cancel today. The answer for now is no.
- **G4.** Citations like `(01 §5.4)` that name no plan, in `output/*.clj`, `backend/streaming_engine.clj`, `state/rig_file.clj` and `css/shows.clj`: trace them in Phase 3.

## Phase 2 (landed 2026-12-14)

Lanes: deps, defaults, timeline, subs (as-built notes are in `as-built-p2-*.md`). Left over:
- `recording_test.clj` still covers all three recording namespaces.
- `recording/leaf-tracks` copies model's `every-track`.
- `timeline/model.clj` is still 1,247 lines.
- The LTC and gamepad subs still use literal paths, because `input.status` has no accessor for them.
- `dev/user.clj:186` has a device-io lint error in its `comment` block (CI doesn't lint `dev/`).
