# Brief: legacy removal lanes (2026-12-11)

Shared context for the four lanes that build `00-overview.md`. The owner answered all ★ (Q1–Q8 all A). Read `00-overview.md` (§ 1 items, § 2 phases, § 3 decisions) and your area reports before you edit. They cite `2ac2f5d8`, and your base is `legacy-removal/plan`, which adds only plans to it, so the lines still hold.

## Rules for every lane

- AGENTS.md § No Users Yet: nothing made by an older build has to keep working. Delete old readers outright. Add no migrations, shims or aliases.
- **Keep what isn't legacy** (overview § Start here): the outside formats, the safety stage, the defensive reads of today's files (`cue-timing/finite`, `keyframes/filled`'s repair of a bad period, the open sweep), the defaults for keys a partial file lacks (Q3), `rig/settled-ids`, `cue-chains/timeline-cue?`, the IDN port and bit-depth defaults, the LSPS version byte, and the safety-stage as-before tests.
- **Deleting legacy needs no failing test first.** A deletion is checked by the focused tests going green with the old tests removed or rewritten. Any *behaviour change* to today's files gets its test first, run red, then the fix (for example lane B's controller-setup rule). Record the red run.
- **Every deletion carries its doc edit in the same commit.** `laser-show.docs-test` fails on a path or var that's gone, and `laser-show.comments-test` fails on a comment. Run both before your last commit.
- Edit only the files your section owns. A shared file lists the hunks each lane owns; touch no other hunk. A change you need elsewhere goes under "Requests for other lanes" in your reply, with the exact text.
- Focused tests only (AGENTS.md § Parallel Agents): never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark. UI tests run headless, one namespace at a time (`targeted-ui-testing` skill). Platform: `mac-arm`.
- For a change to `animation/` or `routing/`, make a frame contact sheet before and after (`laser-show.test-support.contact-sheet`, see the `targeted-ui-testing` skill). Keep the PNGs out of git and name them in your as-built.
- Before your last report: `clj -M:kondo --lint src test scripts --parallel --fail-level warning`, the reflection check (`clj -M:mac-arm:reflection`) if you touched a type-hinted directory, and the `deslop` skill on your diff. `git status` is clean.
- As built: write `plans/2026-12-11-legacy-removal/as-built-<lane>.md` with the commits, the tests run and their results, deviations and why, and what's left.

## Shared files

| File | Lane A owns | Lane B owns | Lane C owns |
|---|---|---|---|
| `src/laser_show/subs.clj` | the `:hidden?` filter (`:535-543`) | the old preview cell (`:854-859`) | – |
| `test/laser_show/subs_test.clj` | hidden-effect assertions | preview-cell and binding-behaviour assertions | – |
| `src/laser_show/state/persistent.clj` | the migration call (`:358-362`), its requires, and the docstrings about Z2/Z4 | the controller-setup test (`:251-266`) and the docstrings about F-2 and `:macro-map` | – |
| `test/laser_show/state/persistent_test.clj` | the Z2/Z4 and migration tests, and the pre-Z2 helper | the `:macro-map`, F-2 and controller tests | – |
| `src/laser_show/state/rig_file.clj` | the migration calls (`:254`, `:382`) | – | the version fields, the "newer" paths, `rename-projectors` |
| `test/laser_show/state/rig_file_test.clj` | migration-only tests | – | version and rename tests |

## Lane A: P0 then P1 (`legacy-removal/p0p1`)

Read `01-saved-files.md`, `03-domain-events-views.md` (items for the Zone Selector and `:hidden?`), and `05-tests-docs-tooling.md` (H1, H3).

Owns: `state/migration.clj` (deleted), `state/clipboard.clj`, the hunks of the shared files above, `animation/effects/zone.clj`, `animation/effects.clj` (`:hidden?`), `animation/keyframes.clj` and `vibes/library.clj` (which take `keyframe-defaults` and `vibe-role-defaults`), `resources/default-show/` (the empty `:rig`'s reason only), `test/laser_show/routing/legacy_shows*` (renamed to `rig_shows*`), NEW `test/laser_show/test_support/rig_shows.clj`, the requires of the 9 namespaces that call the legacy-shows vars, `test/laser_show/routing/zone_shows/`, `migration_test`, `zone_routing_integration_test`, `clipboard_test`, `grid_handlers_test` (paste row 3), `keyframes_test`, `vibes/library_test`, `effects_coverage_test`, `effects_pin_test` (Zone Selector rows), `ui_test/timeline_editor_test.clj:731`, and the doc lines that name the migration or the legacy shows: AGENTS.md (the directory table's `migration.clj`; the Defaults rule's "a migration"), `.agents/rules/planning-guide.md:20`, `.agents/skills/targeted-ui-testing/SKILL.md:78`, `.agents/skills/deslop/SKILL.md:20`, `docs/RECORDED_SHOWS.md:5`, `:104`, `plans/2026-12-04-default-project.md:62`.

- **P0 first, as its own commits:** re-save the six shows in today's format. Open each through today's code, write it with `persistent/project-files`, keep `golden.edn` byte for byte, rename the test and folder to `rig_shows`, and move the shared vars to `test-support/rig_shows.clj`. Re-save `zone_shows/zones.edn` without its pre-F-2 `:midi`/`:osc` and stale `:device`, with its golden unchanged. The golden test must be green on the re-saved shows **while the migration still exists, and again after P1**.
- **Then P1:** move the two repair fns, with their tests, to the namespaces that own the data. Delete the migration and its three call sites, the Zone Selector and `:hidden?`, and the migration-only tests. Give `zone_routing_integration_test`'s routing checks today's shapes (a zone pattern), and delete its checks that only test conversion.
- **Focused tests:** the renamed golden test, `zone-shows-test`, `takes-pin-test`, `persistent-test`, `rig-file-test`, `clipboard-test`, `grid-handlers-test`, `open-sweep-test`, `keyframes-test`, `vibes.library-test`, `effects-coverage-test`, `effects-pin-test`, `subs-test`, `zone-routing-integration-test`, the 9 namespaces that call the rig-shows vars, `docs-test`, `comments-test`; headless `laser-show.ui-test.timeline-editor-test`.

## Lane B: P2 (`legacy-removal/p2`)

Read `03-domain-events-views.md` (items 2–4), `04-input-bindings.md` (all), and `01-saved-files.md` (the snapshot branch).

Owns: the hunks of the shared files above, `views/components/preview.clj` (`:137`, `:143`), `events/handlers/ui.clj` (`:139`), `routing/targets.clj`, `timeline/model.clj` (`migrate-track-enabled`), `state/domains.clj` (docstrings), `state/history.clj` (the `restore-snapshot` branch), `input/learn_attempt.clj`, the trigger and binding namespaces that hold the four never-offered binding types and the never-read active-trigger record (Q5; keep tap tempo), and their tests: `ui_handlers_test`, `targets_test`, `model_test`, `controller_setup_test` and `controller_setup/pre-f2-show.edn`, `triggers_test`, `input/trigger_test`, `input_mapper_test`, `trigger_editor_test`, `ui_test/preview_test.clj:227-233`, `history` tests.

- **Q4's rule changes how a show opens.** A show has its own setup if it has a MIDI or OSC part at all. Write the test first (a show with an empty MIDI part replaces the setup in use; a show with neither keeps it; File ▸ New keeps it), run it red, then change the code.
- **Focused tests:** `subs-test`, `ui-handlers-test`, `targets-test`, `model-test`, `controller-setup-test`, `persistent-test`, `triggers-test`, `input-mapper-test`, `input.trigger-test`, `trigger-walk-test` (default seed), `history-handlers-test`, `docs-test`, `comments-test`; headless `laser-show.ui-test.preview-test` and `laser-show.ui-test.trigger-editor-test`. Make a contact sheet: `routing/targets.clj` changes.

## Lane C: P3 (`legacy-removal/p3`)

Read `03-domain-events-views.md` (item 5) and `01-saved-files.md` (Q1, the version items).

Owns: `routing/rig.clj` (`readable-renames`, `readable-id?`), `events/handlers/projector.clj` (`:168-198`), `state/rig_file.clj`'s hunks above, `state/recent_file.clj`, `state/rig_store.clj` and `state/rig_load.clj` (the "newer" handling), `views/components/rig_file_status.clj`, `plans/2026-12-04-default-project.md` (its version lines, `:118-144`, `:166`, `:210`), and their tests: `projector_handlers_test`, `rig_test`, `rig_file_test`'s hunks, `rig_store_test`, `rig_load_test`, `recent_file_test`, `rig_file_status_test`.

- **Q1 A:** `rig.edn` and `recent.edn` lose their version key and all "made by a newer build" handling, including the read-only state and its banner. A file is valid by its shape. Give the shape check a test first if none pins it.
- **Focused tests:** the namespaces above, plus `persistent-test`, `docs-test` and `comments-test`; headless for any UI test that shows the rig-file banner (grep `ui_test` for it).

## Lane D: P4 (`legacy-removal/p4`)

Read `02-output-addons.md` (all).

Owns: `output/api.clj`, `output/addons.clj`, `output/driver.clj`, the `:api 1` in the built-in drivers, `test-resources/addons/**` (delete `api2/`; drop `:api` from every descriptor and driver map), `test/laser_show/output/jar_builder.clj`, `docs/OUTPUT_DRIVERS.md` (§ 1.2, § 4 and any other API-number line; keep the LSPS version byte, Q8), `test/laser_show/idn/encode_as_before_test.clj` and `test/laser_show/output/sample_format_as_before_test.clj` (deleted, Q7), and the tests and helpers that build driver maps with `:api` (`driver_test`, `api_test`, `addons_test`, `core_test.clj:779-790`, `addons_handlers_test`, `recording_driver.clj`, `ui_test/projector_drivers_test.clj`, `views/applied_controls_test.clj`).

- **Keep** `frame_rules_as_before_test` and `safety_as_before*` (safety stage), and the LSPS version byte.
- This is the add-on API (tier 2): the contract in `docs/OUTPUT_DRIVERS.md` changes in the same commit as the code. A stale jar must still fail at load with its specific error: pin that with a test.
- **Focused tests:** `driver-test`, `api-test`, `addons-test`, `addons-handlers-test`, `events.core-test` (the add-on rows), `encoder-wire-test`, `wire-property-test`, `reference-test`, `sample-format-test`, `lsps-test`, `docs-test`, `comments-test`; headless `laser-show.ui-test.projector-drivers-test`. The integrator runs the 200-seed output walk.

## Reply

Under 3,500 characters: commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner. The detail goes in your as-built.
