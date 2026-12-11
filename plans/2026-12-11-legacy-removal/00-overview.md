# Legacy removal: overview

**Status:** Approved, building (2026-12-11: the owner answered all ★)   **Last verified against:** `2ac2f5d8`
**Depends on:** none   **Supersedes:** none   **Related findings:** tech-debt/00 § Status; consolidation 12 § 12; shrink-review Q2; protocols Q-PR-1, Q-PR-2-a

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `resources/`, `docs/`, `plans/` or `.agents/`.

## Start here

- **Why.** The app has no users (AGENTS.md § No Users Yet, the owner, 2026-12-09), and the owner wants every piece of legacy and migration code gone: anything that exists only so that something made by an older build of this app still works.
- **How this was found.** Five read-only surveys ran on 2026-12-11 at `2ac2f5d8` (brief: `brief-survey.md`). Each report has its items with file:line, callers (from `clj -M:callgraph callers`), risks and focused tests:
  - `01-saved-files.md`: state/, open, save, the clipboard;
  - `02-output-addons.md`: output/, idn/, backend/, the add-on API;
  - `03-domain-events-views.md`: animation/, routing/, timeline/, events/, subs, views;
  - `04-input-bindings.md`: input/, bindings, rekordbox, CDJ;
  - `05-tests-docs-tooling.md`: tests, docs, skills, open plans, tooling.
- **The size.** It's less than the grep suggested.
  - Source: about **450 lines**. Most of it is `state/migration.clj` (293).
  - Tests: about **800 lines**, more if Q7 is A.
  - Fixtures: six old shows (about 1,850 lines) are saved again in today's format, not deleted.
  - Output, IDN and the add-on API have no migration, shim or negotiation. The add-on `:api` marker is the one item there (Q6).
- **What stays, because it isn't legacy:**
  - the outside formats (IDN, Pro DJ Link, rekordbox, ILDA, the oracles);
  - the safety stage;
  - defensive reads of today's files (`cue-timing/finite`, `keyframes/filled`'s repair of a bad `:period`, the open sweep);
  - defaults for keys today's build writes but a partial file lacks (Q3);
  - `rig/settled-ids` (two lasers added by hand at one address reach it today);
  - `cue-chains/timeline-cue?`'s shape check (there from the start, 18 callers);
  - the IDN port and bit-depth defaults in `driver/idn-config`;
  - the LSPS version byte (Q8);
  - the twelve `*_as_before*` tests, which pin refactors against a copy of old code. Q7 asks about two of them.
- **Decisions:** the owner answered all ★ on 2026-12-11 (§ 3).
- **Next is** the four lanes in § 10. The integrator does P5 and the gate.

## 1. What goes

| # | Item | Where (at `2ac2f5d8`) | Keeps working | Report |
|---|---|---|---|---|
| 1 | The migration namespace: the Z2 rig, Z2 show, Z4 zones, cues, items and effects steps, and `retired-keys` | `state/migration.clj` (293 lines); called at `state/persistent.clj:358-362`, `state/rig_file.clj:254`, `:382`, `state/clipboard.clj:112-119` | Shows, rigs and pastes from before zones Z2 and Z4 | 01 |
| 2 | `migration_test` (453 lines) and the migration-only tests in `persistent_test`, `rig_file_test`, `clipboard_test` and `grid_handlers_test` (paste row 3) | `test/laser_show/state/…`, `test/laser_show/events/grid_handlers_test.clj:156-190` | The same | 01 |
| 3 | The hidden Zone Selector effect, `:hidden?` and its filter | `animation/effects/zone.clj:34-41`, `animation/effects.clj:98`, `subs.clj:535-543` | Effects from before Z4, which migration converts | 03 |
| 4 | `zone_routing_integration_test` (425 lines), built on Zone Selector input | `test/laser_show/routing/zone_routing_integration_test.clj` | The same | 01, 03 |
| 5 | Old preview cells `{:zone-group-id x}` | `subs.clj:854-859`, `views/components/preview.clj:137`, `:143`, `events/handlers/ui.clj:139` | Preview settings from before targets | 03 |
| 6 | Track folders found by `:parent-id`, `:path` or `:type :folder` | `routing/targets.clj:190`, `:223`, `:240` | Flat track lists from before nesting | 03 |
| 7 | `migrate-track-enabled` (a track's `:enabled?` becomes `:muted?`) | `timeline/model.clj:343-356`, called at `:529` | Tracks from before mute | 01, 03 |
| 8 | Projector id renames on each scan, and `rig_file/rename-projectors` | `routing/rig.clj` (`readable-renames`, `readable-id?`), `events/handlers/projector.clj:168-198`, `state/rig_file.clj` | Ids an older build made from IPv6 hosts | 03, 01 |
| 9 | The "names devices / names mappings" test for a saved controller setup | `state/persistent.clj:251-266` | Shows saved before F-2 (Q4) | 04 |
| 10 | The `rig.edn` and `recent.edn` version and the "newer build" handling | `state/rig_file.clj`, `state/recent_file.clj`, `views/components/rig_file_status.clj:18` | A newer build's file opened by an older build (Q1) | 01, 03 |
| 11 | The add-on `:api` marker | `output/addons.clj:35-39`, `:140-144`, `output/driver.clj:35`, `:90-91`, `output/api.clj:26-28`, both built-in drivers, `test-resources/addons/api2/`, `docs/OUTPUT_DRIVERS.md` §1.2, §4 | Nothing; it refuses other numbers, and the number may never change now (Q6) | 02 |
| 12 | `history/restore-snapshot`'s branch for a snapshot without `:rig-only-group-definitions` | `state/history.clj` | Snapshots from before reactivity, in a REPL that survived a reload | 01 |
| 13 | Tests and docstrings that pin old binding behaviours (`:retrigger`, `:toggle`, `:quantized-decay`, `:one-shot`) and projects without `:macro-map` | `input/learn_attempt.clj` docstring, `subs_test`, `trigger_editor_test`, `triggers_test`, `persistent_test` | Nothing in code; the normaliser and the `{}` default stay | 04 |
| 14 | About 45 docstring and doc lines about old builds | Each report's list; AGENTS.md lines 23 and 77 (the Defaults rule names "a migration"), `planning-guide.md:20`, `deslop/SKILL.md:20`, `targeted-ui-testing/SKILL.md:78`, `docs/RECORDED_SHOWS.md:5`, `:104` | – | all |
| 15 | Open plans that schedule migrations or assume old files must work (13 of them; safe-by-default is the biggest) | `05-tests-docs-tooling.md` § Plans, rows P1–P13 | – | 05 |

Two items move rather than go. `keyframe-defaults` and `vibe-role-defaults` (`state/migration.clj`) also repair bad values in today's files, which `open_sweep_test` pins. They move to `animation/keyframes.clj` and `vibes/library.clj`, the namespaces that own the data, and their tests move with them.

## 2. Phases

Each phase is one branch, `legacy-removal/<phase>`, and stays green on its own. Each carries the doc edits for what it deletes in the same commit, because `laser-show.docs-test` fails on a path or var that's gone. Each report lists the full set of focused tests for its phase.

| Phase | What | After | Tier | Focused tests |
|---|---|---|---|---|
| **P0** fixtures | Save the six shows in `test/laser_show/routing/legacy_shows/` in today's format, opened through today's migration and written with `persistent/project-files`. `golden.edn` stays byte for byte: that proves the conversion kept every route. Rename to `rig_shows`, and move the shared vars (`rig-state`, `open-show`, `show-file`, `digest`, `play`, `digests`) to NEW `test/laser_show/test_support/rig_shows.clj` for the 9 namespaces that call them. Re-save `zone_shows/zones.edn` without its pre-F-2 `:midi`/`:osc` and its stale `:device` key. Give `pre-f2-show.edn`'s test a `hardware.edn`, or delete it with P2 | – | 1 | the renamed golden test, `zone-shows-test`, `takes-pin-test`, `persistent-test`, `docs-test`; a frame contact sheet before and after |
| **P1** migration | Items 1–4: delete `state/migration.clj` after moving its two repair fns; drop its three call sites; delete the Zone Selector registration and `:hidden?`; give `zone_routing_integration_test`'s routing checks today's shapes (a zone pattern), and delete its checks that only test conversion; reword the default show's empty `:rig` reason (`plans/2026-12-04-default-project.md:62`) | P0 | 2 (saved files) | `persistent-test`, `rig-file-test`, `clipboard-test`, `grid-handlers-test`, `open-sweep-test`, `keyframes-test`, `vibes.library-test`, `effects-coverage-test`, `subs-test`, `zone-routing-integration-test`, the rig-shows golden; headless `timeline-editor-test` (`:731` uses `:zone-pattern`) |
| **P2** small readers | Items 5–7, 9, 12, 13: the old preview cell, track-folder readers, `migrate-track-enabled`, the controller-setup test (Q4 ★), the snapshot branch, the binding-behaviour and `:macro-map` pins; plus, if Q5 is A, the four binding types no build offered and the never-read active-trigger record | – | 2 for item 9; 1 otherwise | `subs-test`, `ui-handlers-test`, `targets-test`, `model-test`, `controller-setup-test`, `persistent-test`, `triggers-test`, `input-mapper-test`, `trigger-walk-test`; headless `preview-test`, `trigger-editor-test`; a contact sheet (it touches `routing/`) |
| **P3** ids and versions | Items 8 and 10: the projector renames and `rename-projectors`; the version fields and the "newer" paths and banner (Q1) | – | 2 | `projector-handlers-test`, `rig-test`, `rig-file-test`, `rig-store-test`, `rig-load-test`, `recent-file-test`, `rig-file-status-test` |
| **P4** add-on API | Item 11 (Q6), and Q7's two test deletions | – | 2 (add-on API) | `addons-test`, `driver-test`, `addons-handlers-test`, `encoder-wire-test`, `wire-property-test`, `reference-test`; the integrator runs `OUTPUT_WALK_SEEDS=200` |
| **P5** words and plans | Items 14–15 that no code phase took: AGENTS.md's Defaults rule loses "a migration", and the directory table loses `migration.clj`; the skills and the planning guide; and the 13 plans. safe-by-default is rewritten with no migration and comes back to the owner as a plan, because it touches audience gating. The protocols and shrink-review branches get a note, not an edit | P1–P4 | 0 (docs) | `docs-test`, `comments-test` |

**Lanes.** P0 → P1 is one lane (it owns `state/migration.clj`, `persistent.clj`'s open path, `clipboard.clj` and the routing fixtures). P2, P3 and P4 are three more lanes, run in parallel with it. They share `state/persistent.clj` (P1: `:358-362`, P2: `:251-266`) and `state/rig_file.clj` (P1: `:254`, `:382`, P3: the version and `rename-projectors`), in different hunks: the second to land rebases. The integrator does P5 on the merged tree and runs the gate once (AGENTS.md § Merging), with the 200-seed output walk for P4 and the trigger and recording sweeps for P2.

**In flight elsewhere:**
- None of `shrink-review/*`, `timeline-ui/editor-fps` or `protocols/plan` edits these lines (survey 03 checked their diffs).
- `shrink-review`'s `10-implementation.md:54` names `migration_test` and `legacy_shows_test` as gates: tell its owner once P0 and P1 land.

## 3. Decisions for the owner

| # | Question (in your terms) | Options | ★ | Blocks |
|---|---|---|---|---|
| Q1 | The rig file and the recent-files list carry a format number, so that an older build won't overwrite a newer build's file. No build may raise it now, so it stays at 1 for good | **A** delete the number and the "made by a newer build" handling and banner · **B** keep `version 1` as a required marker, and delete only the "newer" handling · **C** keep both | A. The code behind it can't be reached any more | P3 |
| Q2 | The six old test shows behind the main routing test are in a format from before zones Z4 | **A** save them once in today's format and keep the recorded routes unchanged · **B** delete them and the recorded routes, and point their users at the starter show · **C** convert them, drop the recorded routes | A. The recorded routes are the widest check of what each laser is sent after calibration and the safety zone, and keeping them unchanged proves the conversion lost nothing | P0, P1 |
| Q3 | A show file that lacks a newer setting opens with that setting's default. This isn't for old files: it's how a new setting reaches the shows you already have, and the protocols plan relies on it | **A** keep it, and reword its "old show" wording · **B** refuse any file that lacks a key today's build writes | A. With B, every new setting breaks every saved show | P1 (wording only) |
| Q4 | Opening a show keeps your MIDI and OSC setup unless the show saved its own. A show "saved its own" today if its MIDI part names devices and its OSC part names mappings. That test exists only for shows from before F-2. File ▸ New uses the same path, and the default show ships no setup on purpose | **A** a show saved its own setup if it has a MIDI or OSC part at all · **B** keep the test, fix its wording · **C** put a setup in the default show and delete the function (New would reset your channel filter and OSC port) | A. Every file today's build writes behaves as now | P2 |
| Q5 | Not legacy but dead, in the files P2 edits: four binding types no build ever offered (start show, stop show, apply preset (which sends an event nothing handles), an old blackout), and a record of active triggers written on every press and never read | **A** delete them in P2 (keep tap tempo, which is tested as a planned feature) · **B** leave them to the dead-code plans · **C** delete only the never-read record | A. Same files, same tests | P2 |
| Q6 | Add-on jars name the output API number they were built for (`:api 1`), and the app refuses any other. The number can never change now | **A** delete it everywhere; a stale jar still fails at load with its specific problem · **B** keep only the descriptor check · **C** keep it | A | P4 |
| Q7 | Two test files compare today's IDN encoder with a frozen copy of the old one (`encode_as_before_test`, and the sample-format pin). They're refactor pins, not old-file support, and they freeze the old code's throws on bit depths the app can't make. The bytes stay pinned against the outside receiver and the reference packets either way. The two safety-stage copies (`safety_as_before_test`, `frame_rules_as_before_test`) aren't in question | **A** delete the two (−330 test lines) · **B** keep them | A. The outside oracles already pin every byte; the copies only block simplifying the encoder | P4 |
| Q8 | The LSPS bridge protocol starts each packet with a version byte. No older bridge exists, so it isn't legacy, but it's the same kind of number as Q6's | **A** keep it (deleting saves 4 lines and shifts every header offset in the published receiver rules) · **B** delete it | A | – |

**Answered 2026-12-11: all ★** (Q1 A, Q2 A, Q3 A, Q4 A, Q5 A, Q6 A, Q7 A, Q8 A).

## 10. Lanes

Shared context: `brief-lanes.md`. Each lane forks from `legacy-removal/plan` and writes `as-built-<lane>.md` in this folder.

| Lane | Branch | Worktree | Phases | Owns |
|---|---|---|---|---|
| A | `legacy-removal/p0p1` | `../laser-idn-worktrees/legacy-removal-p0p1` | P0, then P1 | see `brief-lanes.md` § Lane A |
| B | `legacy-removal/p2` | `../laser-idn-worktrees/legacy-removal-p2` | P2 | § Lane B |
| C | `legacy-removal/p3` | `../laser-idn-worktrees/legacy-removal-p3` | P3 | § Lane C |
| D | `legacy-removal/p4` | `../laser-idn-worktrees/legacy-removal-p4` | P4 | § Lane D |
| integrator | `legacy-removal/integration` | `../laser-idn-worktrees/legacy-removal-integration` | P5, merges, the gate | everything left |
