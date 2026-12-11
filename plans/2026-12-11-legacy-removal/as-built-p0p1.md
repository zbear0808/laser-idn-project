# As built: lane A, P0 and P1 (legacy removal)

**Branch:** `legacy-removal/p0p1`, from `legacy-removal/plan` at `538588ca`.

## Commits

| Commit | What |
|---|---|
| `6d7f1db6` | P0. The six shows were saved again in today's form as `test/laser_show/routing/rig_shows/`, and `golden.edn` was kept byte for byte (a `git mv`). The shared rig and the play and digest helpers moved to NEW `test/laser_show/test_support/rig_shows.clj`. The test became `laser-show.routing.rig-shows-test`. The 9 namespaces that used the old vars were repointed. `zone_shows/zones.edn` was saved again. |
| `1d92a794` | P1. `state/migration.clj` and `migration_test` are deleted, and so are their three call sites, the Zone Selector, `:hidden?` and the migration-only tests. The two repairs stay. The clipboard gets a shape check. The docs are reworded. |
| (this file) | As built. |

## P0: how the fixtures were saved again

- Each show was opened with `rig-shows/open-show`, which runs today's `apply-loaded-project` (the migration still existed), and written with `persistent/project-files`. Each fixture got a new header.
- **The `timeline.edn` seam (lane B's relay).** Cue `[1 0]` "Old flat tracks" was in the flat form (`:type :folder`, `:path`, `:parent-id`), which the migration doesn't convert. I nested it by hand: `{:id "pf" :type :group :name "Folder" :collapsed? false :target :auto/right :items [pt pu]}`, with `pv` beside it, and no `:path` or `:parent-id` anywhere.
  - Checked with today's `targets.clj`: the golden is green.
  - Checked without the flat readers: in the REPL I swapped `targets/index-tracks` (`with-redefs`) for one that has no `:parent-id` or `:path` fallback. The golden was green (259 assertions, 0 failures, the swapped fn called 4 times).
- **Every re-saved show round-trips exactly:** `(= (show-file s) (project-files (open-show s)))` holds for all six. `legacy-loads-are-clean-test` became `rig-shows-open-clean-and-save-as-they-opened-test`, which asserts exactly that, so it is stronger than before.
- **`zones.edn`:** the only difference from before is `[:config :midi]` and `[:config :osc]`, now in today's shape (`{:enabled? true :devices #{} :channel-filter nil}` and `{... :port 9000 :address-mappings {}}`). The stale `:device` is gone. `zone-shows-open-as-saved-test` now compares the whole files, with no `without-setup`. Under lane B's Q4 rule this file still opens with the setup it holds, which equals the setup in use on `rig-state`. Its golden is unchanged.
- The `:legacy` rig id in `zone_shows_test` stays: it is a key in `golden-426648c2.edn`.
- P0 also deleted the part of `old-show-loses-the-preview-zone-filter-test` that read `:zone-group-filter` from the fixtures. The re-saved files don't have it.

## P1

- **Repairs kept:**
  - Open runs `(u/update-same :chains kf/filled)`.
  - `library/vibe-role-defaults` (with `role-filled` and `vibe-filled`) is now in `vibes/library.clj`.
  - Their tests moved to `keyframes_test/filled-fills-every-animation-in-the-chains-test` (it includes the no-chains cases) and `vibes.library-test/vibe-role-defaults-fill-what-is-missing-test`.
- **Calls removed:**
  - `persistent/apply-loaded-project`: Z2, Z4 and `retired-keys`.
  - `rig-file/set-up-from-show` and `import-new-lasers`: `zones-z2-rig`.
  - `clipboard/<-system-text`: `z4-form`.
- **Zone Selector:** its registration, `:hidden?` (the `effects.clj` doc and the `subs/effect-bank-categories` filter) and `compact_editors_test`'s `(remove :hidden?)` are gone. `timeline_editor_test:731` drops `:zone-pattern`.
- **Tests deleted:**
  - all of `migration_test`;
  - in `persistent_test`: `pre-z2-show-files`, `old-show-loads-clean-test`, `old-show-loses-the-preview-zone-filter-test`, `old-built-ins-are-judged-by-the-shows-own-hardware-test`, and the pre-Z2 case of `checked-open-…` (renamed `checked-open-accepts-saved-and-empty-shows-test`);
  - `rig_file_test/set-up-converts-old-hardware-first-test`;
  - `clipboard_test/an-older-builds-clip-reads-in-z4s-form-test`;
  - `effects_coverage_test/zone-selector-stays-registered-but-hidden-test` and its expected id;
  - the `[:zone-selector nil]` entry in `effects_pin.edn`.
- **Tests rewritten in today's shapes:**
  - `grid_handlers_test` paste row 3: a plain cue from the OS clipboard with `:target`, which keeps the fresh-ids check.
  - `persistent_test/friday`'s cue now has `:target` (it was `:destination-zone`).
  - `zone_routing_integration_test`: every check routes by `:target` on a cue, item, group or nested track folder. The conversion-only checks are gone: the disabled selector, and the duplicate `projector-receives-zone-frames-test`.
- **Behaviour change (red first):** `clipboard/<-system-text` used to refuse `{:type :cue-chain :data {:items 5}}` only because `migration/items-z4` threw on it. I added 9 malformed-part cases to `system-text-ignores-foreign-text-test` and ran it red (9 failures). Then I added `parts-hold?`: for each type, its `:items`, `:tracks` or `:effects` must be nil or a sequential of maps, and `:data` a map. That makes the test green. The `try` around `kf/filled` went, because `filled` is total on EDN (checked in the REPL).
- **Docs:**
  - AGENTS.md (the directory table, and the Defaults rule loses "a migration");
  - `planning-guide.md:20`, `deslop/SKILL.md:20`, `targeted-ui-testing/SKILL.md:78` (in P0);
  - `docs/RECORDED_SHOWS.md:5` and `:104`;
  - `plans/2026-12-04-default-project.md:62`;
  - docstrings in `persistent` (`apply-loaded-project`, `checked-project-files` per Q3, `default-show-files`), `rig_file` (`pin-map`, `rename-pins`, `set-up-from-show`, `apply-rig-document`: lane C's relay), `clipboard`, `keyframes/filled`, `effects/zone`, `routing/refs`, `zone_effects_test`.

## Tests run

| Run | Result |
|---|---|
| Focused set (25 namespaces: rig-shows, zone-shows, takes-pin, persistent, rig-file, clipboard, grid/list/effects handlers, open-sweep, keyframes, vibes.library, effects-coverage, effects-pin, effects, subs, zone-routing-integration, refs, zone-effects, contact-sheet, show-clock-replay, controller-setup, starter, docs, comments) | 461 tests, green apart from the docs paths (since fixed), the clipboard red run (since fixed) and show-clock-replay (below) |
| Again after the fixes: docs, comments, persistent, open-sweep, rig-shows, subs, vibes.library, keyframes; clipboard and the three handlers | 0 failures |
| Headless `laser-show.ui-test.timeline-editor-test` | 46 tests, 0 failures |
| Headless `laser-show.ui-test.compact-editors-test` | 4 tests, 0 failures |
| `clj -M:kondo --lint src test scripts --parallel --fail-level warning` | 0 errors, 0 warnings |
| `clj -M:mac-arm:reflection` | passed |
| `clj -M:callgraph dead` | no new dead var against the P0 commit |
| The golden on the re-saved shows | green with the migration (P0) and without it (P1) |

**Contact sheets.** `debug-output/p1-{before,after}-{starter-0-0,selectors-0-0,selectors-1-0,timeline-0-0,timeline-1-0,item-zones-0-0}.png`, made with `contact-sheet/cue-sheet!` on the rig-shows states. Before and after are byte-identical. The PNGs are not in git.

**Flaky: `show-clock-replay-test/a-pass-recording-the-look-leaves-it-on-test` (`:453`).**
- On the branch it failed in 5 of 10 runs, all at load 24 to 50, and passed 5 times, the last 3 in a row. At the base (`538588ca`, or the stashed P0 tree) it passed 5 of 5.
- The recorded FX items' durations differ from run to run (0.072 against 0.082 beats), so the test depends on wall time.
- It uses none of the changed code. Its namespace only swapped `legacy/rig-state` for `rig-shows/rig-state`, in two other tests.
- The integrator should run it alone on the machine. If it still fails there, it needs a look.

## Deviations

- `keyframe-defaults` didn't become a new function in `keyframes.clj`: it was `(u/update-same state :chains kf/filled)`, so Open calls `kf/filled` directly. Its tests moved to `keyframes_test`.
- The brief says "a zone pattern" for `zone_routing_integration_test`. I gave it `:target` shapes instead, because its checks were static routing. Zone patterns are already pinned by `zone_shows_test` and `zone_patterns_test`.
- Files outside the brief's list that the deletion broke or left stale, each cut to the old-shape assertions:
  - `effects_test` (two `:zone-selector`/`:hidden?` lines);
  - `list_handlers_test` and `effects_handlers_test` (one old-build paste test each);
  - `refs_test/old-keys-are-no-places-test`;
  - `compact_editors_test:37`;
  - `zone_effects_test` (docstring);
  - `src/laser_show/routing/refs.clj` (docstring);
  - `timeline/pre_takes/show.edn` (header comment only).
- I kept `grid_handlers_test` row 3 in today's shape instead of deleting it.

## Requests for other lanes

- **Lane B** (owns the `state/domains.clj` docstrings): `:280` still says "An old cell {:zone-group-id x} reads as {:target x} (subs/preview-cell-config), and an old show's :zone-group-filter goes when it opens (state.migration/retired-keys)". Delete both clauses. `:409-413` ends "… \"Left (manual)\" (state.migration)": drop the sentence about shows from before.
- **Integrator:** `shrink-review`'s `10-implementation.md:54` names `migration_test` and `legacy_shows_test`. They are now gone and `laser-show.routing.rig-shows-test`.

## Left

Nothing in lane A. P5's plan rewrites are the integrator's.
