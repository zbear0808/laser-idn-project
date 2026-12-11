# As built: lane E, P5's plan rewrites

**Branch:** `legacy-removal/p5-plans`, forked from `legacy-removal/plan` at `538588ca`. Docs only: no file under `src/`, `test/`, `dev/` or `scripts/` changed, and no code file under `plans/`.

## Commits

| Commit | Row | Plan(s) |
|---|---|---|
| `8a4590a3` | P2 | `plans/2026-12-04-param-automation/00-overview.md`: `:10` says No; R-1 and A1.1 stay; the sentence about older builds is gone; `old-builds-skip-param-curves-test` is now `automation-at-skips-param-curves-test`; "the legacy show tests" are the rig-shows golden |
| `93aebd18` | P3 | `plans/2026-12-02-performance-recording/00-overview.md`: C-8's pins and R-6 pin today's shows; `rig-shows-test`'s golden; "Version: none" cites No Users Yet |
| `696de289` | P4 | `plans/2026-12-07-consolidation-review/12-dead-code-plan.md`: the three saved keys go with their readers and `open-sweep-test` rows, with no `retired-keys` entry; added to § 12's Left |
| `d3831f7d` | P5 | `plans/2026-12-03-zones-revisions.md`: `:12` reworded; `:272` no "migrated"; `:285` deleted; Q-ZV6 B and § 10 have no migration, about 2–4 days (*unverified*); `:276`, `:426`, `:483-484` name `rig-shows-test` and `rig_shows/` |
| `d2e6aff0` | P7 | `plans/2026-12-04-tech-debt/08-device-sessions.md`: `link/connected?`, `subs/link-connected?` and `ex/link-connected?` are already gone (grep: no match in `src/` or `test/`; deleted in `3c52f52c` and earlier). Text only |
| `0d789ecc` | P6 | `tech-debt/06-streaming-loop.md` `:16`, `:20`, `:31` agree with No (the 14-scenario golden stays as a behaviour pin). The other tech-debt plans that still asked: `07-idn-hello.md` decision 1, `08-device-sessions.md` `:8` and decision 1, `10-event-contracts.md` `:10` and decision 1, `11-subs-by-domain.md:233` |
| `c997e229` | gates | `tech-debt/02:235` (drops `migration-test`), `05:187`, `:206`, `07:105`, `:298`, `13:76`, `:198`, `:200`: the rig-shows golden and `laser-show.test-support.rig-shows/open-show` |
| `68920da1` | P9 | `plans/2026-12-03-dark-means-dark/01-contract.md`: R17 "a saved `{:type :blackout}` binding"; § 4 is "no saved-shape change", without `migration-test` or `legacy-shows-test`. `00-plan.md:17` no longer asks the question |
| `86916630` | P13 | `plans/2026-12-03-controls-map/00-plan.md:217` drops "older" and `:13` drops the question; `01-contract.md:10` doesn't ask it either |
| `c852042e` | gates | `plans/2026-12-04-frame-copying/00-overview.md` `:122`, `:386`, `:410` (the gates later phases use) |
| `692cc2a3` | grep | `plans/2026-11-21-live-performance-ux/designs/E-stage-view.md:88` and `plans/2026-11-19-zones-needs/08-rig-setup-ux-future.md:64`: future work with no migration |
| `5cdb2cc8` | P1 | `plans/2026-12-03-safe-by-default/` (below) |

## safe-by-default (P1)

- Both files' Status: "Proposed (rewritten 2026-12-11 for No Users Yet; needs the owner's review)". Start here now opens with "What changed (2026-12-11), and what to answer again".
- The contract's § 0 question is gone: nothing old has to work, no load converts anything, and no version goes up. There is no `tag-rows` or `crowd-group`. § 2's fixture is today's shape (`audience_rig.edn`), and § 3 shows what a file opens as (as saved) and what P5 writes. § 4's pin is `audience-rig-test` with `routing-is-kept-test`, `audience-only-grows-test` and `rig-file-round-trip-test`, which hold in every phase. § 5's rows 15 and 17 lose their load step.
- Decision 2 is gone (its number kept). Decision 1 is to be answered again, with a new option B (one key: membership), because § 9 turned it down only for old files; ★ stays on A, the pairing. Decision 3 follows decision 1. Decision 5's wording no longer talks about upgraded lasers. Invariants 6 and 7, § 3, § 5, § 8, § 9, § 10 and the lanes table lose the migration. A rule-13 closing line was added.
- No safety design changed beyond that. The code citations are still 426648c2's: the rewrite didn't re-verify them, and Start here says P1's first step does.

## Checks

- `clj -M:mac-arm:test -n laser-show.docs-test`: 5 tests, 0 failures, 0 errors.
- `clj -M .agents/skills/next-plan/plans_check.clj`: the same 6 ✗ status words as on `538588ca` (zones-needs ×2, live-performance-ux, manual-checks, tech-debt/07, legacy-removal's "Approved"); none of them is new.
- Not run: kondo, the reflection check and `comments-test`, since nothing under `src/`, `test/` or `scripts/` changed.

## Deviations and assumptions

- **Names from lane A, assumed:** `laser-show.routing.rig-shows-test`, `test/laser_show/routing/rig_shows/`, and `laser-show.test-support.rig-shows` holding `open-show`, `rig-state` and `show-file`, with `record-golden!` left in the test (`tech-debt/07:105`). Lane A hadn't committed when this lane ran. The plans name the golden test by its namespace, not by its var (`old-shows-route-as-before-test` may get renamed). The integrator checks these names once lane A lands.
- **`takes_pin`/`pre_takes` were not renamed:** lane A's brief keeps `takes-pin-test`, so performance-recording still names it and "the pre-takes golden".
- **History was left alone:** as-built paragraphs, the "Done when" lines of finished phases (zones-revisions ZV0–ZV4) and commit tables (frame-copying `:516-518`, `:619`) record what was run then.

## For the integrator

- **P8** (`plans/2026-12-09-timeline-ui/editor-fps-plan.md:405`, in flight on `timeline-ui/editor-fps`): left alone. Only its reason is stale: the option it rejected would now be a saved-shape change with no migration. Pass this to that lane's owner.
- **P11** (protocols plan, branch `protocols/plan`): with no users, Q-PR-2-a B's migration and Q-PR-1 B's rebuilt add-on jars cost nothing. Pass this to its owner.
- **P12** (shrink-review, branch `shrink-review/review`): Q2 (b) needs a reshape, not a rig-file migration, and `10-implementation.md:54` should gate on `rig_shows_test`, not `migration_test` or `legacy_shows_test`. Pass this to its owner.
- **P10** (`plans/2026-12-04-default-project.md`) belongs to lanes A and C.
- `plans/2026-12-04-tech-debt/03-input-mapper.md:236` names `legacy-cue-trigger-dispatches-grid-event`, which lane B renames (04 item 13). Update the name once that lands.
- Code under `plans/` still reads `legacy_shows`: `plans/2026-12-04-frame-copying/bench/**`, `probes/scenarios.clj` and `probes/sheets.clj`, `research/phase3-safety/run_tests_with_prototype.clj`, and `plans/2026-12-02-performance-recording/probes/p2_sheets.clj`. They are probes, not part of the suites. This lane touches no code, so they still need fixing or pinning once the rename lands.
- Left on purpose: `plans/2026-12-04-tech-debt/status-b.md:98` and `status-f.md:58` still list 10.1 and 06.1 as Open. They are dated status reports, and `00-overview.md:28` records the No. `plans/2026-11-19-zones-needs/02-needs.md`, `03-conflicts.md` and `09-questions.md` (Q17, N-23, C-11) are the zones work's needs survey, which has been built, so they stay as history.
- The safe-by-default rewrite goes back to the owner: decisions 1 and 3, and the contract's § 0 and § 2–§ 4.
