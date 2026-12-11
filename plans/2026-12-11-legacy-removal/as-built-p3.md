# As built: lane C, P3 (projector id renames, rig and recent file versions)

**Branch:** `legacy-removal/p3`, forked from `legacy-removal/plan` at `538588ca`. Worktree `../laser-idn-worktrees/legacy-removal-p3`.

## Commits

- `0509bb12` refactor(rig): P3: no projector id renames on scan, and no rig.edn or recent.edn version
- this note (docs commit after it)

## What went

**Item 8, projector id renames.**
- `routing/rig.clj`: `readable-id?` and `readable-renames` deleted, and the `clojure.edn` require they needed.
- `events/handlers/projector.clj`: `follow-renames` deleted. `handle-projectors-scan-complete` matches `(:projectors state)` directly. It no longer renames, logs renames, or backfills history for them. The `state.rig-file` require went with it.
- `state/rig_file.clj`: `rename-projectors` and its private helpers `rename-keys-in` and `renamed-projector` deleted.
- Tests: `rig_test/readable-renames-test`, `projector_handlers_test/scan-renames-an-id-that-doesnt-read-back-test` and the `match-discovered-ipv6-test` block "one known by its IPv6 address is found there, whatever its id" (it used an id from an old build) are deleted, along with `rig_file_test/rename-projectors-test`. The read-back pins on today's ids are kept. `rig_test` has a private `reads-back-from-edn?`, and `projector_handlers_test` inlines the check.

**Item 10, the version and the "newer build" paths (Q1 A).**
- `state/rig_file.clj`: `version`, `newer?` and the `:rig-file/version` key in `rig-document` are gone. `valid-rig-document?` checks only the shape: a map, with maps (or nil) at the rig paths, `[:chains]` and `:zone-groups`, and a map for each projector.
- `state/rig_store.clj`: `read!` has no `:newer` status. `parse` reads the file with plain `edn/read-string`, as a show's members are read. It used `{:default tagged-literal}`, which was there only so that a newer build's tags would read (commit `f86e234d`'s docstring said so).
- `state/rig_load.clj`: `read-only?` is `(not locked?)`.
- `views/components/rig_file_status.clj`: the `:newer` banner text is gone. A read-only rig shows the locked text.
- `state/recent_file.clj`: `version`, `:recent/version` in the file, `:newer?` and `{:skipped :newer}` are gone. `remember!` always writes.
- Tests: the version keys are dropped from every fixture doc I own. Deleted: `rig_store_test/newer-version-is-read-only-test`, `recent_file_test/newer-version-is-never-written-test`, the `:newer` rows in `rig_load_test` and `rig_file_status_test`, and the newer-build half of `ui_test/rig_report_test/read-only-rig-shows-a-banner-test`. That UI test is the only one that shows the banner. It isn't in my list in the brief, but it tested the deleted path.
- `plans/2026-12-04-default-project.md`: the version lines (§ 7's example, the two table rows, the Phase 2 test list and Q5(a)) are reworded.

## Behaviour changes, test first

1. **A rig file without a version is a rig.** NEW `rig_file_test/valid-rig-document-checks-shape-only-test`. Before the fix it was red with 3 failures: `{}`, a full doc without a version, and a doc with an extra key were all refused. The 10 invalid shapes already passed. Green after the fix. `rig_store_test/unreadable-file-without-backup-starts-empty-test` now uses `{:projectors [:p]}` as its wrong shape, where it used `{:rig-file/version "one"}`.
2. **An unknown tag makes a rig file unreadable.** NEW `rig_store_test/a-file-is-a-rig-by-its-shape-test`. Its tag case was red with 2 failures: the file read as `:ok` and wasn't kept aside. Green after the fix. The same test pins that an extra key still reads `:ok` and that `{}` is an empty rig (the cost Q1 A named).

## Tests run (mac-arm), all green

- Unit: `projector-handlers-test`, `rig-test`, `rig-file-test`, `rig-store-test`, `rig-load-test`, `recent-file-test`, `views.components.rig-file-status-test`, `persistent-test`, `docs-test`, `comments-test`, and the other users of the recent and rig files: `app-startup-test`, `controller-setup-test`, `menu-system-handlers-test`, `menu-file-handlers-test`, `open-recent-handlers-test`, `events.core-test`. Ran 387 tests with 6,168 assertions: 0 failures, 0 errors.
- Headless UI: `laser-show.ui-test.rig-report-test`. Ran 9 tests with 37 assertions: 0 failures.
- kondo (as CI runs it): 0 errors, 0 warnings. kondo with `:unused-binding` on the touched files: none.
- Reflection check: passed.
- `clj -M:callgraph dead`: nothing in the touched namespaces.
- **Contact sheets** (`routing/rig.clj` changed): I sheeted cue `[0 0]` of the `starter` and `destination` shows from `routing/legacy_shows/`, before (the base tree, stashed) and after. The four files are in `test-output/p3-sheets/` (gitignored): `before-starter.png`, `after-starter.png`, `before-destination.png` and `after-destination.png`. Each pair is byte-identical (`cmp`). That's expected, since the deleted fns aren't on the frame path.

## Deviations

- **One commit, not two.** Items 8 and 10 both edit `rig_file.clj` and `rig_file_test.clj`. The commit message names both.
- **`rig_store/parse`'s `:default tagged-literal` went too.** The brief doesn't name it, but it was "newer build" handling (Q1 A says all of it). It's a behaviour change, so its test came first (above).
- **I edited `ui_test/rig_report_test.clj`.** I deleted its newer-build half and its fixture's version key. The brief said to run any UI test that shows the banner, and this test exercised the deleted path.

## Requests for other lanes and the integrator

- **Lane B** (owns `state/domains.clj`'s docstrings), or the integrator: `state/domains.clj:589`, `:591`.
  - `:status` doc: replace `(rig-store/read!: :missing :ok :recovered :reset :newer)` with `(rig-store/read!: :missing :ok :recovered :reset)`.
  - `:read-only?` doc: replace `"Another window has the rig file, or it comes from a newer build: the rig is used, but never written"` with `"Another window has the rig file: the rig is used, but never written"`.
- **Integrator:** `test/laser_show/events/menu_system_handlers_test.clj:192` and `:228` still pass `:rig-file/version 1` in hand-made rig docs. It's harmless, since an extra key is valid, but it's dead. Drop the key: `doc {:projectors {} :virtual-projectors {} :rig {:order []} :chains {:projector-effects {}} :zone-groups {}}` and `(rig-store/submit! path {} (fn [_]) 0)`.
- **Lane A or the integrator** (not my hunks of `rig_file.clj`):
  - `apply-rig-document`'s docstring says "the settings an older build didn't save (keyframes/filled)". Q3's wording: "the settings a file lacks (keyframes/filled)".
  - The `pin-map` and `rename-pins` docstrings still mention "a show from before Z2" and "an old show's Zone Selectors were converted on load" (survey 01, item 10).

## What's left

Nothing in P3. The integrator merges, and P5 picks up the docstring requests above if no lane takes them.
