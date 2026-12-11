# As built: the review fix round (legacy removal)

**Branch:** `legacy-removal/fixes`, from `legacy-removal/integration` at `25fd806e`. **Worktree:** `../laser-idn-worktrees/legacy-removal-fixes`. Not merged; the integrator merges it.

## Commits

| # | Commit | Topic |
|---|---|---|
| 1 | `4dea157d` | **B1.** `menu_file_handlers_test:415` and `rig_report_test:118`, `:162`, `:180-181` build cues with `:target`, not `:destination-zone`. |
| 2 | `405933d5` | Dead old keys in hand-made test states (40 files). `starter_test:137` and `ui_handlers_test`'s `preview-has-no-zone-filter-test` are deleted. |
| 3 | `0ab00aee` | **S2.** The src docstrings: `zone_effects` ns, `rig/effective-order`, `settled-ids` and `custom-refs`, `model.clj:1295`, `handlers/timeline.clj:659`, `replay/index`, `targets/zone-name`, `persistent/checked-project-files` (it was circular), `learn-attempt/cell-behavior`. |
| 4 | `dcd6515b` | **S3.** Tests that pinned or described old builds (list below). |
| 5 | `bceac882` | `zone_shows/zones.edn` has its own MIDI and OSC again. |
| 6 | `fe9f3f7c` | The output review's findings: `addons_test`, `output_config_test` and `OUTPUT_DRIVERS.md`. |
| 7 | `bce2b07e` | **S1.** `common.util/maps-or-nil?` replaces the three copies. |
| 8 | `dfc3462e` | A `rig.edn` must have `:projectors`. |
| 9 | `c2f2ea9b` | **S4.** The plans. |

## What each did, and how it was checked

1. **B1.**
   - **Red first:** `menu-file-handlers-test` had 1 failure, and the headless `rig-report-test` had 2 errors (the same three failures as CI run 48883314130).
   - **Then green:** 49 tests, 0 failures; headless `rig-report-test`, 9 tests, 0 failures.
2. **Dead keys.**
   - **Checked against src first** (grep; these are keys, so `callgraph` doesn't see them):
     - `:destination-zone`: no reader in `src/`.
     - `:zone-group-id`: read in src only as an event argument (`:projectors/toggle-zone-group`, `vp-toggle-zone-group`). Those event maps in tests were left alone. On cues, items and tracks it has no reader.
     - A projector's or virtual projector's `:zone-groups` **is still current.** `rig/custom-refs` reads it, and `rig_file`, `zone_groups`, `subs/group-members` and `history` read it too. But `custom-refs` drops `:all` and the automatic groups. The VP checkbox (`subs.clj:1769`) only shows for custom groups, and the toggle handlers refuse derived refs.
   - **What was removed:** only the `:all` inside those lists. `[:all]` dropped the key, `[:all :left]` became `[:left]`, and `[:left :all]` became `[:left]`.
   - **One pin added.** Nothing pinned the `custom-refs` filter except these incidental states, so `rig_test/refs-and-names-test` now asserts it directly.
   - `output_lifecycle_test:294`'s expected `[:all :left]` became `[:left]`.
   - **Tests:** the 34 touched unit namespaces, 982 tests, green, including `output-runtime-walk-test` at its default seed and `scorecard-test`. The scorecard's routing is computed outside what it measures, so the change can't move its bytes. The 8 touched UI namespaces ran headless: 95 tests, green.
3. **S2.**
   - `settled-ids` gives today's reason: two lasers added by hand at one address.
   - `zone-name` says "a hand-edited file", and the loop docstrings say "a hand-made or damaged file's".
   - `cell-behavior` says "any behaviour but :momentary follows".
   - **Tests:** docs-test, comments-test, rig, model, learn and targets tests: 133 tests, green.
4. **S3.**
   - **Deleted:** the vibes and subs `:macro-map` cases. Open always merges `:macro-map`, so they tested a state the app can't reach.
   - **Reworded:**
     - faders-test's two nil cases now say "no fader map".
     - **persistent-test:**
       - renamed `a-file-without-vibes-gets-the-default-vibes-test`;
       - the `old` locals and `"old.zip"` are now `without`;
       - the messages say "a file without :vibes", "a file without :zone-map", "absent" and "a missing member's paths default".
     - **Other wording:** rig_test:331, projector_handlers_test (`:108`, `:1428`), zone_maps_test:74, rotation, watchdog, set_color_picker, model_test (`:205`, `:1478`), targets_test:269, timeline_handlers_test:354, modulation_test:779 and compose_test:126.
     - **Renamed:** `replay_test`'s test is now `a-show-with-nothing-recorded-has-no-index-test`, and `show_time_test`'s is `a-show-with-nothing-recorded-has-no-replay-on-its-entry-test`.
   - **Headers and docstrings:**
     - the takes pin's ns and `record-golden!` docstrings;
     - the header line it prints;
     - the `pre_takes/show.edn` and `golden.edn` headers;
     - the six `rig_shows/*.edn` headers;
     - rig-shows-test's ns docstring.

     None of them tells the pre-Z4 or pre-takes history now (`docs/RECORDED_SHOWS.md:5`).
   - **The rig name.** zone-shows-test's rig `:legacy` is now `:five-lasers`, in the test and in `golden-426648c2.edn`'s keys. Checked by reading both goldens: 360 entries each, and equal once the old one's `:legacy` is mapped to `:five-lasers`. So no recorded value changed.
   - **Tests:** 22 namespaces, 716 tests, green.
5. **zones.edn.**
   - `:midi :enabled?` is false again, and `:osc :port` is 8000 again, both as `origin/master` had them, in today's shape (`:devices #{}`, `:channel-filter nil`, `:address-mappings {}`).
   - Its header and zone-shows-test's docstring no longer tell the re-save.
   - The golden is unchanged. zone-shows-test is green.
6. **Output.**
   - `addons_test`'s third `stale-jar` block is deleted.
   - **NEW** `output_config_test/nan-gives-zero-test`: four asserts (xy and colour, 16 and 8 bits). They passed on today's code. A scratch mutation (NaN becomes 1.0 before each clamp in `output_config.clj`) made all four fail (`actual: 32767`, `127`, `65535`, `255`), and it was reverted (no src diff).
   - **`OUTPUT_DRIVERS.md`:**
     - `:12` now says load "usually" catches an older add-on, and that a change in what a call means isn't caught.
     - §4.6's back-pointing row is replaced by a sentence under the table.
7. **S1.**
   - **NEW** public `common.util/maps-or-nil?`, with `util_test/maps-or-nil?-test`.
   - It is used by `persistent/check-grid!`, `check-shows!` and `clipboard/parts-hold?`. Both namespaces already sit above `common.util`, so there's no cycle.
   - **Tests:** util, clipboard, persistent and open-sweep, green.
8. **rig.edn shape.**
   - `valid-rig-document?` now requires `(map? (:projectors doc))`.
   - **Test first:**
     - `rig_file_test/valid-rig-document-checks-shape-only-test` refuses `{}`, `{:projectors nil}`, `{:rig …}` and a show's metadata. Its accepted and refused cases now carry `:projectors`.
     - `rig_store_test/a-file-is-a-rig-by-its-shape-test`: `{}` and a show's metadata read `:reset` and are kept aside.
   - **Red:** 8 failures. **Then green:** rig-file, rig-store, rig-load, rig-autosave, rig-file-status, menu-file-handlers, persistent, core, history-handlers, menu-system-handlers, projector-handlers, rig-handlers, show-lock, isolation and open-sweep; headless rig-report and app-lifecycle.
9. **Plans.**
   - `safe-by-default/01-contract.md:12` now says there is no version to raise, and its fixture has no `:rig-file/version`.
   - `tech-debt/06-streaming-loop.md:31` and `dark-means-dark/01-contract.md:204` now say "the add-on API has no version (legacy-removal P4)".
   - The consolidation review's findings are left alone.

## Gate (this lane's)

- **Focused unit run on the final tree:** every touched namespace, plus rig-shows, zone-shows, takes-pin, persistent, rig-file, rig-store, rig-load, clipboard, open-sweep, docs and comments. 1,443 tests, 222,011 assertions, 0 failures. Log: `test-results/logs/20261211-142921-034.log`.
- **Lint:** `clj -M:kondo --lint src test scripts --parallel --fail-level warning` gives 0 errors and 0 warnings.
- **Reflection:** `clj -M:mac-arm:reflection` passed, with no baseline change.
- **Not run (lane rules):** the full suites, sweeps, `^:timing` and contact sheets. No `animation/` or `routing/` code changed, only docstrings in `routing/`, so no contact sheet is needed.

## Deviations

- **The golden's keys were renamed** (`:legacy` → `:five-lasers`). The domain review said to leave the golden, but the brief asked for the rename. Its 360 values are unchanged, which was checked by reading both goldens and comparing them.
- **Item 2 added one pin** (`custom-refs`) rather than only deleting, so the filter keeps a test.
- **Item 4 did more than the named list:** the same old-build wording in model, targets, timeline-handler, modulation and compose tests, which pin the docstrings reworded in item 3.

## Left, for the integrator or the owner

- **`dark-means-dark` rests on a deleted binding.** Its rows R17 (`01-contract.md:43`, `:156-159`, `:203`) and `00-plan.md:17`, `:47`, `:237` all pin a saved `{:type :blackout}` binding, which Q5 A deleted. The plan needs that row rewritten or dropped. It's a plan decision, so I left it.
- **The grid timeline wording is left.** `timeline_handlers_test:305`, `:665` and `transport_walk_test:6` call a grid timeline cue "an older file's". If today's build can't make one, that is legacy wording for `cue-chains/timeline-cue?`'s grid case, which the overview keeps. Left until that is decided.
- **Nits not done:**
  - quality N2 (one read-back helper);
  - quality N3's two long docstring lines (`persistent.clj:445-447`, `rig_file.clj:111`);
  - output nit 4 (a pin for the facade require);
  - quality N4 and N5's other plan lines (`default-project.md:44`, `:79`, `tech-debt/07-idn-hello.md:332`).
