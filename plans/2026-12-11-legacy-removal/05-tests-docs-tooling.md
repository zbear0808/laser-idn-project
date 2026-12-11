# Tests, docs, plans and tooling: legacy survey

Area 05 of the legacy removal survey (`brief-survey.md`). Read at `2ac2f5d8` (the worktree's HEAD `78f35734` adds only the brief: `git diff --stat 2ac2f5d8 HEAD`, *Ran*). Every line number is at `2ac2f5d8`. The tags mean: *Read* is from reading the code, *Ran* is from a command (rg, `clj -M:callgraph callers`).

## Summary

Tooling is clean. `.clj-kondo/`, `scripts/`, `dev/`, `.github/`, `deps.edn` and `build.clj` hold no migration, legacy alias or version check (*Ran*: rg). The one tooling fact that matters is that `laser-show.docs-test` fails when an instruction file names a deleted path or var, so each deletion phase edits AGENTS.md, the planning guide, the skills and `docs/` in the same commit. The legacy in my area is:
- ~10 instruction and doc lines that require or describe migrations;
- ~12 open plans that still schedule migrations, or assume old files must work;
- one large hard case, `routing/legacy_shows_test.clj`.

That namespace is a compatibility pin: six shows saved before zones Z4, loaded through `state.migration`. It is also the shared fixture hub of 9 other test namespaces, and its golden is the main routing regression golden that 6 plans cite. It can't be deleted. Its fixtures must be re-saved in today's format **before** area 01 deletes `zones-z4`/`zones-z2-*`, and its helpers moved to test-support. All 12 `*_as_before*` pins are refactor pins: verbatim copies of old *code* (b3a22dc8, 309ba9f1), checked against today's code. None is a compatibility pin, so they are not legacy. Two of them are safety tests. Lines my area removes: about 40 in tests and about 40 in docs and plans. My area deletes almost nothing in `src/`. Its work is mostly converting fixtures and rewording.

## Items

Legend: **T2** means a tier-2 path (saved file, wire, add-on API). **S** means the safety stage. Lines are src/test, or docs for instruction files and plans.

### Tests and fixtures (the residue no other area owns, plus the cross-area hub)

| # | file:line | What it is | Keeps what working | Action | Depends on | Risk | Tier 2 / safety | Lines src/test |
|---|---|---|---|---|---|---|---|---|
| T1 | `test/laser_show/routing/legacy_shows_test.clj:1-325`, fixtures `legacy_shows/{destination,item-zones,selectors,timeline,preview,starter}.edn` (349 lines), `legacy_shows/golden.edn` (1167) | Six show files saved before Z4. They hold `:destination-zone`, `:zone-group-id`, `:zone-selector`/`:target-zone`, `:zone-group-filter` and `{:zone-group-id x}` preview cells, and `starter.edn` has no `:rig` in hardware, so it is from before Z2 (*Ran*: rg on each fixture). The test opens each one through `persistent/apply-loaded-project`, which runs `migration/zones-z2-show`, `zones-z4` and `retired-keys` (`state/persistent.clj:358-362`, *Read*). It then checks routing against a golden recorded before Z4. | Shows from before Z2 and Z4 load and route as they did | **Simplify.** Re-save the six fixtures in today's format with `persistent/project-files` of `open-show`, on a tree that still has the migration. `legacy-loads-are-clean-test` (`:312-325`) already shows that save-then-open gives back the same cues, effects, zone groups and preview (*Read*). Keep `golden.edn` byte for byte: it then pins today's routing. Move the hub vars (`rig-state :60`, `show-file :65`, `open-show :75`, `beats :80`, `digest :98`, `play :135`, `digests :159`, `rig-projectors :46`, `show-names :41`) to NEW `laser-show.test-support.fixture-shows`, and rename the test (for example `routing.fixture-shows-test`, fixtures in `routing/fixture_shows/`). Keep `old-shows-route-as-before-test` as a routing golden under a new name. Cut `legacy-loads-are-clean-test` down to the round trip, or delete it, since `persistent-test` covers open-is-clean. | Its vars are called from 9 namespaces (*Ran*: `clj -M:callgraph callers`): `rig-state` from show-clock-replay, persistent, subs, takes-pin, zone-shows, contact-sheet-test; `open-show` from persistent (2) and contact-sheet-test (7); `show-file` from keyframes-test, persistent (2), subs; `digest` from takes-pin; `play`/`digests` from zone-shows. Docs: `.agents/skills/targeted-ui-testing/SKILL.md:78`; `test_support/contact_sheet.clj:374` (docstring). Plans: frame-copying 00 `:36,:122,:166,:410,:421-427`, tech-debt 05 `:187,:206`, 07 `:105`, 13 `:76,:198-200`, zones-revisions `:97,:111,:126,:483-484`, perf-recording 00 `:203`, safe-by-default 00 `:307`, shrink-review 10 `:54`, dark-means-dark 01 `:203` | **High if done in the wrong order.** Once area 01 deletes `zones-z4`, these fixtures load with keys that nothing reads, the cues lose their targets, and the golden goes red. Re-save first, then delete the migration. | T2 (saved-file pin), not safety. It isn't in the CI safety list (`.github/workflows/commit-trailers.yml:44-59`, *Read*), although its rig gives Laser 2 a smaller safety zone and the golden has a "sent" row. | 0 / about −25 (framing, the clean test); about 100 lines move; fixtures rewritten, net about 0 |
| T2 | `test/laser_show/timeline/takes_pin_test.clj:1-73`, `timeline/pre_takes/{show,golden}.edn` | "A show saved before takes plays as it did." The fixture holds no old key (*Ran*: rg), has `:rig`, and `pre-takes-show-normalizes-identical-test` (`:70`) shows that `model/normalize-timeline-cue` leaves it unchanged, so it is already in today's normal form. `:takes` absent means no lanes in today's format (`docs/RECORDED_SHOWS.md:23`). | Nothing old: it is a playback golden for a show without takes | **Keep, renamed** (`no_takes/`, `no-takes-show-plays-as-recorded-test`), with the docstring reworded. Point it at T1's new hub. | `legacy/rig-state`, `legacy/digest`, `@#'legacy/rig-projectors` (`:30,:34,:41,:44`); `docs/RECORDED_SHOWS.md:5`; perf-recording 00 `:200` | Low. Its only coupling is to the T1 hub. | T2 (saved-file pin) | 0 / about −5 |
| T3 | `test/laser_show/routing/zone_shows_test.clj:1-252`, `zone_shows/{zones.edn,golden-426648c2.edn}` | Shows saved at 426648c2 (after Z4) "open as saved and route as they did". `zones.edn` has `:rig` and today's zone keys, but its `project-metadata.edn` `[:config]` holds `:midi`/`:osc` from before F-2. `zone-shows-open-as-saved-test:228-230` strips them before its round-trip check ("a show saved before F-2 takes the one in use") (*Read*). | Shows from 426648c2 open clean; the F-2 controller-setup carry-over | **Keep** as a routing golden. Reword the docstring. Drop the `without-setup` clause, and re-save `zones.edn`, when area 01/04 deletes the F-2 carry-over (`persistent/with-setup-in-use`, `:353`). | `legacy/play`, `legacy/digests`, `legacy/rig-state`, `legacy/beats` (`:48-49,:67,:107,:229`); frame-copying 00; zones-revisions | Medium. It breaks only if F-2's carry-over changes how `[:config :midi]` loads. That seam is owned by **01** (saved files) and **04** (bindings). | T2 | 0 / about −5 |
| T4 | `test/laser_show/state/controller_setup/pre-f2-show.edn`, `state/controller_setup_test.clj:52,:60` | A show as builds before F-2 saved it, with no `hardware.edn` (so it is also from before Z2) | Shows from before F-2 | Named at the seam: **owned by 01/04**. Delete with the F-2 carry-over. | `controller_setup_test` | The fixture has no hardware, so `migration/old-hardware?` is true and `show-rows` runs. Deleting Z2 alone breaks it. | T2 | – |
| T5 | `test/laser_show/test_support/starter_test.clj:134-137` | Asserts the starter cues have no `:destination-zone` (the key before Z4) | A guard that the starter carries no old key | **Delete** the `:137` assertion when area 03 deletes `:destination-zone`'s readers (it becomes vacuous). | – | None | – | 0 / −2 |
| T6 | `test/laser_show/animation/safety_as_before.clj` (205) + `safety_as_before_test.clj` (490) | A verbatim copy of the safety clip at b3a22dc8, and a 20,000-case seeded pin against it (frame-copying phase 3, the owner's yes in §11 Q1) | **A refactor pin, not compatibility**: it compares new code with a copy of old code, on live inputs | **Keep.** Deleting it needs the owner's yes. | `scripts/test_pyramid.edn:129` (`dont-flag`) | – | **S** | – |
| T7 | `test/laser_show/idn/frame_rules_as_before_test.clj` (178) | `sanitize-frame` as at 309ba9f1, against today's, seeded | A refactor pin | **Keep**: `sanitize-frame` is on the safety list | `scripts/test_pyramid.edn:131` | – | **S** | – |
| T8 | `test/laser_show/idn/encode_as_before_test.clj` (256), `output/sample_format_as_before_test.clj` (74) | The IDN encoder's conversions, `write-point!` and packets as at 309ba9f1, and the old clamp; seeded pins | A refactor pin. The bytes are today's IDN; nothing old is read. | **Keep** (area 02 may retire them in a test-pyramid pass; it isn't legacy) | – | – | wire, but pinned to today's code | – |
| T9 | `animation/effects_pin_test.clj:405,:421,:440` (`p2-…-as-before` fns), `fit_guard_test.clj:415` (`thinned-as-before`, `mask-as-before`), `effects/calibration_test.clj:93` (`hr-a-curve-as-before`), `timeline/model_test.clj:335,:346` (`legacy-in-timeline-window?`), `routing/targets_test.clj:299` (`as-before`), `routing/compose_test.clj:357,:364` (`old-frame`) | Copies of old implementations, kept as oracles for refactors | Refactor pins | **Keep** (owned by 03). Rename the "legacy" in `active-at?-matches-legacy-window-test` if wanted. | – | – | – | – |
| T10 | `services/frame_service_test.clj:645` `no-pattern-renders-as-before-test` | "No pattern means the render is unchanged" | Today's behaviour | **Keep**; not legacy | – | – | – | – |

Every other test named legacy, old, migrated or older, and who owns it (*Ran*: rg over `deftest` names; *Read*: each body):

| Test | Compat? | Owner |
|---|---|---|
| `state/migration_test.clj` (all of it: `:176,:186,:334,:343,:350`) | yes | 01 |
| `state/persistent_test.clj:253,:268,:475,:542,:692,:966` (`old-show-*`, `old-project-*`, `old-built-ins-*`, `checked-open-accepts-old-*`) | yes; `:268,:966` use T1's hub | 01 |
| `state/clipboard_test.clj:79` `an-older-builds-clip-reads-in-z4s-form-test` | yes | 01 |
| `state/rig_file_test.clj:294` `set-up-converts-old-hardware-first-test` | yes | 01 |
| `state/rig_store_test.clj:104`, `state/recent_file_test.clj:40` (`newer-version-*`) | a version marker (`:rig-file/version`, `:recent/version`): it blocks writing a file from a *newer* build | 01 (owner decides) |
| `state/controller_setup_test.clj:52,:60` | yes (T4) | 01/04 |
| `events/list_handlers_test.clj:592`, `events/effects_handlers_test.clj:224` (`an-old-builds-*-paste-*`) | yes (an old clipboard shape) | 01 (clipboard) / 03 |
| `events/ui_handlers_test.clj:404` `old-preview-cell-reads-as-a-target-test` | yes | 03 |
| `routing/refs_test.clj:108` `old-keys-are-no-places-test` | yes | 03 |
| `timeline/model_test.clj:248` `normalize-migrates-disabled-tracks-to-muted-test` | yes (`:enabled?` became `:muted?`) | 03 |
| `animation/modulation_test.clj:732` `eval-keyframe-backward-compatibility-test` | a default for a missing `:interpolation` (see `migration/keyframe-defaults`) | 03 (move the default, don't delete it) |
| `ui_test/transform_clamp_test.clj:31` ("opening an old show does not write a default") | maybe: a default for an absent `:clamp-after?` | 03 |
| `events/handlers/triggers_test.clj:22` `legacy-cue-trigger-dispatches-grid-event` | the name is misleading: `:trigger-cue` is today's action (`subs.clj:162,:1825`) | 04 (rename) |
| `timeline/replay_test.clj:52`, `animation/show_time_test.clj:1727` (`old-show-has-no-index`, `an-old-show-has-no-replay`) | no: "old" means a show with nothing recorded, today's shape | 03 (rename only) |
| `events/handlers/grid_trigger_test.clj:143` (`…-migrates-triggers-test`) | no: moving a cell moves its bindings | – |
| `*retired*`, `*old-run*`, `*old-callback*`, `*older-request*` (core, app-lifecycle, show-time, worker, input, output-thumbnail, step-grid) | no: a newer instance or request makes an earlier one stale | – |

`test-resources/` (*Read*): `recorded-shows/recorded-show.edn` and `replay-show.edn` are in "T1's normal form" and current; `ilda-files/`, `rekordbox/` and `idn-reference/` are outside oracles; `addons/api2/` is an add-on API version fixture, **owned by 02**. `resources/default-show/` is current, but its empty `:rig` exists so that `zones-z2-show` doesn't treat it as a show from before Z2 (`plans/2026-12-04-default-project.md:62`), **owned by 01**.

### Instruction files and docs (the docs-test checks these)

| # | file:line | What it is | Action | Depends on | Risk | Lines |
|---|---|---|---|---|---|---|
| D1 | `AGENTS.md:23` | The directory table: "`rig_file.clj` and `migration.clj` (saved files)" | Drop `migration.clj` in the commit that deletes the file | `docs-test/instruction-paths-exist` (`test/laser_show/docs_test.clj:100`) fails otherwise (*Read*) | Low | −1 |
| D2 | `AGENTS.md:77` | "give the default once where the data is made: a constructor, `state/domains.clj`, **a migration**, or the one reader…" | Remove "a migration" (this is the brief's example) | `.agents/skills/deslop/SKILL.md:20` repeats it | None | edit |
| D3 | `AGENTS.md:8` | "Delete an old migration or legacy test when it gets in the way" | After the removal: "There are none; add none" (keep the "add no migrations…" half) | – | None | edit |
| D4 | `.agents/skills/deslop/SKILL.md:20` | "…in a constructor or **in a migration**" | Remove it | – | None | edit |
| D5 | `.agents/rules/planning-guide.md:20` | Tier 2, saved files: lists `state/migration.clj` | Drop it with the file | `docs-test` path check | Low | −1 |
| D6 | `.agents/rules/planning-guide.md:26`, `:46` (rule 12c) | "It needs no migration, legacy fixture or version bump"; "(no migration is needed…)" | **Keep**: they forbid adding legacy. They could be shortened once nothing is left. | – | – | 0 |
| D7 | `.agents/skills/targeted-ui-testing/SKILL.md:78` | Names `test/laser_show/routing/legacy_shows_test.clj` as the mismatch-sheet example | Rename it with T1 | `docs-test` path check | Low | edit |
| D8 | `docs/RECORDED_SHOWS.md:5` | "A show with takes need not open in a build from before takes; a show saved before takes opens and plays exactly as before (`takes_pin_test.clj`, `pre_takes/`)" | Keep "There is no file version". Delete the rest, or reword it to "a show without takes plays as today" with T2's new path. | `docs-test` path check | Low | −1 |
| D9 | `docs/RECORDED_SHOWS.md:104` | "A build from before recording plays nothing for it… A build without Capture plays nothing for it" (how older builds read new files) | Delete both sentences | – | None | −2 |
| D10 | `docs/OUTPUT_DRIVERS.md:12,:20,:46,:319,:410,:433,:496,:530,:584,:590,:612,:644,:670-671` | Output API 1, `laser-show.output.api/api-version`, the add-on `:api` key and its refusal message, the LSPS v1 version byte | **Owned by 02.** If 02 deletes `api-version` or `:api`, edit these lines in the same commit: `docs-test/prose-names-resolve` (`:169`) fails on a backticked `laser-show.output.api/api-version` that no longer resolves. The LSPS version byte is a wire-format marker: the owner decides (02). | `docs-test` | Low | ~10 if removed |
| D11 | `test/laser_show/test_support/contact_sheet.clj:374` (docstring) | Its example uses `laser-show.routing.legacy-shows-test/open-show` | Rename it with T1 | – | None | edit |
| D12 | `src/laser_show/state/domains.clj:280` (the `:doc` on preview config) | "An old cell `{:zone-group-id x}` reads as `{:target x}` … an old show's `:zone-group-filter` goes when it opens (state.migration/retired-keys)" | **Owned by 01/03.** Edit it with those readers. | – | – | – |

Clean, and nothing to do (*Ran*: rg for migrat, legacy, compat, deprecat, older, version): README.md, QUICKSTART.md (its "compatibility" is JavaFX's), CONTRIBUTING.md, `.github/copilot-instructions.md`, `.opencode/**`, the other skills, `docs/CLJFX_*`, `STALE_CLOSURES.md` ("old data" means stale closures), `PROFILING.md`, `CSS_COLOR_SYSTEM.md`, `docs/ILDA_IDTF14_rev011.md` (an outside spec).

### Tooling

| # | file:line | What | Action |
|---|---|---|---|
| K1 | `scripts/test_pyramid.edn:129,:131` | `dont-flag` for `safety-as-before-test` and `frame-rules-as-before-test` | Keep, with T6 and T7 |
| K2 | `test/laser_show/docs_test.clj:46-53,:100,:169` | Fails on a backticked path or `ns/var` in AGENTS.md, `.agents/**`, `.opencode/**`, `docs/*.md`, README, QUICKSTART or CONTRIBUTING that is gone | Not legacy. It is why each deletion phase carries its doc edits (D1, D5, D7, D8, D10). Run `clj -M:<platform>:test -n laser-show.docs-test` in every phase. |
| K3 | `test-resources/reflection-baseline.edn:12` (`state/rig_store.clj` 1) | The check fails on a file *under* its count too | Only if area 01 removes the reflective call in `rig_store` along with the version check: lower the count in the same commit |
| K4 | `.clj-kondo/config.edn`, `scripts/callgraph.edn`, `.github/workflows/*`, `dev/**`, `build.clj`, `deps.edn` | No migration, legacy or version entry (`deps.edn:330` is about JavaFX's Monocle; `dev/cljfx/dev/help.clj:403` is cljfx's own "deprecated" prop) | None |

### Plans that still schedule migrations, legacy fixtures or version bumps

Every row is a docs edit in the plan's own file, with no code. Statuses come from each header (*Read*).

| # | file:line | Status | What it schedules | Action |
|---|---|---|---|---|
| P1 | `plans/2026-12-03-safe-by-default/01-contract.md:7-14,:26-58,:68-80,:103-106`; `00-plan.md:13,:22,:41,:90,:140-141,:154,:247,:268,:302,:307,:366` | Proposed | The opening question answered "★ **Yes**", decision 2 ("Old files take the safer reading, and route as before"), NEW `migration/tag-rows` and `migration/crowd-group`, NEW `audience-files-test/old-files-route-as-before-test` with an "old files" fixture (§2), "no version goes up" | **Rewrite**: the answer is No (AGENTS.md § No Users Yet). P5 changes the shape outright: no `tag-rows` or `crowd-group` migration, no old-files fixture or test. Decision 2 collapses. **Safety-adjacent** (audience gating, planning guide tier 2 item 5): the rewritten plan goes back to the owner as a plan, without asking the forbidden question. |
| P2 | `plans/2026-12-04-param-automation/00-overview.md:10,:210,:220` | Proposed | "This plan assumes **yes**: a show saved before it opens and plays byte for byte as before (§7 R-1)", and the reasoning on what older builds do with new files | Reword `:10` to No. R-1 (`:210`, a show with no curve renders as today) and the A1.1 pin stay: they pin current behaviour. Delete the sentence about older builds. |
| P3 | `plans/2026-12-02-performance-recording/00-overview.md:200,:203,:230` | Future (T3, R3, P3) | R-6 "Old shows still work… open and play exactly as before (C-8)"; the pre-takes golden; the legacy golden "byte for byte" | Reword R-6 as a regression pin of today's shows, renamed with T1 and T2 |
| P4 | `plans/2026-12-07-consolidation-review/12-dead-code-plan.md:220` | In progress (§12 left) | "deleting a saved key needs a `migration/retired-keys` entry and an `open-sweep-test` row (tier 2)" for `[:config :idn]`, `[:config :grid]`, `:preview :show-labels?` | Drop the `retired-keys` requirement: the keys go with their readers and their `open-sweep-test` rows. This conflicts with area 01 if `retired-keys` is deleted first. |
| P5 | `plans/2026-12-03-zones-revisions.md:12,:272,:285,:459,:469` | In progress | Q-ZV6 B "Truly free zone ids… a saved-format change **and a migration**, 3–5 days"; §5.1 "Nothing is migrated"; what an older build does (`:285`) | In Q-ZV6 B, drop the migration and lower the cost. Delete `:285`. `:483-484` name `legacy-shows-test`: rename them with T1. |
| P6 | `plans/2026-12-04-tech-debt/00-overview.md:343`; `06-streaming-loop.md:20,:31` | Review / Proposed | 06.1 "Yes. Same calls, same order… no `api-version` bump", and "`api-version` stays 1". `00-overview.md:28` records that the owner answered No on 2026-12-09. | Make `06-streaming-loop.md:20,:31` agree with No (the 14-scenario golden stays as a behaviour pin) |
| P7 | `plans/2026-12-04-tech-debt/08-device-sessions.md:87,:287` | Proposed | The deprecated `link/connected?` (`link.clj:621-627`) and `ex/link-connected?` | **Owned by 04**: a deprecated alias, so delete it |
| P8 | `plans/2026-12-09-timeline-ui/editor-fps-plan.md:405` | In progress (`timeline-ui/editor-fps`) | Rejected "stable keyframe and curve-point ids" because they would be "tier 2, a migration" | Only the reason is stale: with no users there's no migration, just a saved shape change. Note it for the lane's owner, and don't reopen the option from here. |
| P9 | `plans/2026-12-03-dark-means-dark/01-contract.md:43,:201-204` | Proposed | R17 "an old file's `{:type :blackout}` binding" (that is today's shape); §4 "An old file opens as before" | Reword: "a saved `{:type :blackout}` binding". Shorten §4 to "no saved-shape change". |
| P10 | `plans/2026-12-04-default-project.md:62,:118-144,:166,:210` | In progress | The empty `:rig` in the default show so that `zones-z2-show` leaves it alone; `:recent/version` 1 and the newer-version read-only rule | **Owned by 01**. Reword `:62` when Z2 goes. The owner decides on the version marker. |
| P11 | `protocols/plan:plans/2026-12-09-protocols/02-phase-p2-smpte-timecode.md:27`; `00-overview.md:72-73,:216`; `audit/02…:13` | Proposed, on its branch | Q-PR-2-a option B "Rename `:mtc` to `:timecode`, **with a migration** in `state/migration.clj`… a migration test"; option B of Q-PR-1 "`api-version` 2 … every add-on jar needs a rebuild" | The protocols plan owns these, on its branch. With no users, B's migration and the cost of rebuilding jars go away, which changes the cost of each option. Tell that plan's owner. |
| P12 | `shrink-review/review:plans/2026-12-09-shrink-review/04-architecture-pure-output.md:70-72,:105`; `00-overview.md:86,:99`; `10-implementation.md:54,:98` | Review, on its branch | Q2 "IDN projectors stored like other drivers… needs a rig-file migration" | The shrink-review owns this. Q2 (b) no longer needs a migration, only a reshape, so it costs less. `10-implementation.md:54` lists `migration_test` and `legacy_shows_test` as green gates: rename them after the removal. |
| P13 | `plans/2026-12-03-controls-map/00-plan.md:217` | Proposed | "a pad or fader with 2 or more (an older or hand-edited file)" | Keep the row (a hand-edited file stays guarded) and drop "older". |

The done or review-only plans (improvement-review, ux-review, consolidation reviews 00–13, frame-copying §5–§8 as-built) mention legacy only as history. Leave them; rule 11 deletes them when done.

## Hard cases

### H1. `legacy_shows_test` is a compatibility pin, the routing golden and a fixture hub at once

Evidence (*Ran*: callgraph callers, rg; *Read*):
- The fixtures hold keys from before Z2 and Z4 (T1).
- `open-show` (`:75`) runs the whole migration pipeline (`persistent.clj:358-362`).
- 9 namespaces outside it call its vars.
- `golden.edn` (recorded at c067030, before Z4) is the frame golden that frame-copying, tech-debt 05, 07 and 13, zones-revisions and perf-recording use as their "frames don't change" gate.
- `legacy-loads-are-clean-test` (`:312-325`) already shows that saving each opened fixture and opening it again gives equal cues, effect chains, zone groups and preview config. That is the basis for re-saving the fixtures without changing what they route.

**Q-L5-1. What happens to the six "old shows" the routing tests play?** These are six test shows saved by a build from before zones. Each test opens them through the code that upgrades old files, and checks what every laser draws against a recorded answer. Once the upgrade code is gone, they can't be opened.
- **A ★** Save each one once more with today's build, while the upgrade code still exists. Keep the recorded answer unchanged, which proves the re-save routes the same. Move the shared helpers to a test-support namespace, and rename the test and folder to drop "legacy". *Cost:* one small phase (about 100 lines moved, six fixtures rewritten, 9 requires changed). It keeps the widest routing golden the repo has.
- **B** Delete the six shows and their recorded answer, and let `zone-shows-test` plus new tests carry routing. *Cost:* you lose 6 shows × every cue × 3 beats of frame coverage that 6 plans gate on. The 9 dependent namespaces need a new rig and digest hub anyway, and contact-sheet-test needs new shows.
- **C** Keep them as they are, and keep only the Z2/Z4 upgrade until later. *Cost:* the "delete all legacy" goal isn't met.

★ A: the coverage stays, the cost is low, and the golden itself proves the conversion. It blocks area 01's phase that deletes `zones-z2-*`, `zones-z4` and `retired-keys`.

### H2. The `*_as_before*` tests are refactor pins

All 12 (T6–T10) compare today's function with a verbatim copy of its earlier *code* (safety at b3a22dc8, the encoder, `sanitize-frame` and the clamp at 309ba9f1, and the phase-2 effects helpers). They don't load anything an older build made. The brief keeps refactor pins (AGENTS.md:10 "A golden recorded before a refactor is still a good pin"). The only `as-before` that *is* compatibility is `migration_test/old-show-routes-as-before-test` (area 01) and T1's `old-shows-route-as-before-test`, which A in H1 turns into a pin of today's routing. There is no owner question: they stay. Whether the non-safety ones (T8, T9, about 600 test lines) have done their job is a test-pyramid question for another pass. Retiring T6 or T7 needs the owner's yes (safety stage).

### H3. Fixtures that look current but carry an older build's leftovers

`zone_shows/zones.edn` (426648c2) still carries `[:config :midi]`/`[:config :osc]` from before F-2. `pre-f2-show.edn` has no `hardware.edn`, so `old-hardware?` is true. The default show keeps an empty `:rig` only to avoid `zones-z2-show`. Each one changes the moment area 01 or 04 deletes the matching step. Each phase that deletes one of those steps runs these three: `routing.zone-shows-test`, `state.controller-setup-test` and `state.persistent-test`. The owner has nothing to decide here.

### H4. Plans that assumed "Yes, old files must work"

safe-by-default (P1) builds decision 2 and two new migrations on that assumption, and param-automation (P2) assumes it in its first paragraph. AGENTS.md:9 says not to ask the owner this question, so they are rewritten without asking. P1 touches audience gating, which is tier 2 safety, so the rewritten plan still goes to the owner as a plan before anyone builds it.

## Suggested phases

Each phase is one commit or short branch that stays green. Each runs `laser-show.docs-test` plus the tests named.

1. **L5-a: re-save and rehome the fixture shows** (before any deletion in area 01).
   - Add NEW `test-support/fixture_shows.clj`.
   - Write the six fixtures as `persistent/project-files` of `open-show` (with the merged `:projectors` stripped back out, as `show-file` adds them).
   - Rename `routing/legacy_shows*`, keeping `golden.edn` byte for byte, and update the 9 requires and `contact_sheet.clj:374`.
   - Rename `takes_pin`/`pre_takes` (T2), and update `targeted-ui-testing/SKILL.md:78` and `RECORDED_SHOWS.md:5`.
   - Tests: the renamed fixture-shows test, `timeline.takes-pin-test` (renamed), `routing.zone-shows-test`, `test-support.contact-sheet-test`, `state.persistent-test`, `subs-test` (`-n`, or only `preview-grid-layout-without-key-is-domain-default-test`), `animation.keyframes-test`, `services.show-clock-replay-test`, `laser-show.docs-test`.
   - Frames: the before and after contact sheet of one fixture cue (AGENTS.md § Frames), which should be the same bytes.
2. **Area 01/03/04's deletions** (their phases). Each commit that deletes a migration step also carries:
   - D1/D5 (`migration.clj` paths, with the last step);
   - D12, and T5 (with `:destination-zone`);
   - T3's `without-setup` clause, and re-saving `zones.edn` (with F-2);
   - the D10 lines (with `api-version`, area 02);
   - K3 (with `rig_store`'s version check, if it goes).
   Tests: each area's, plus `routing.zone-shows-test`, `state.controller-setup-test`, the renamed fixture-shows test, `services.open-sweep-test`, `laser-show.docs-test`.
3. **L5-b: wording**, after the deletions.
   - AGENTS.md:8 and :77 (D2, D3), `deslop/SKILL.md:20` (D4), `RECORDED_SHOWS.md:104` (D9).
   - The plan rewrites P1–P6, P9, P10 and P13 on master.
   - P7 goes to area 04. P8, P11 and P12 are notes to their branches' owners, with no edit from here.
   - Tests: `laser-show.docs-test`, `laser-show.comments-test`.

Lines removed by this area: about 40 in tests (T1's framing and clean test, T2, T3, T5) and about 40 in docs and plans (D1–D9 and the plan lines). About 100 test lines move, and the six fixtures are rewritten. `src/` is unchanged by this area (D12 belongs to 01/03).
