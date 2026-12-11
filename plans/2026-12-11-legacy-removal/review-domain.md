# Review: domain, routing, events, views (legacy removal, `c8d6e365`)

**Reviewer:** domain lane (read only). **Diff:** `git diff origin/master...c8d6e365` over `src/laser_show/{animation,routing,timeline,vibes,triggers,events,views,input}/**`, `subs.clj`, their tests, `test/laser_show/routing/rig_shows/**`, `rig_shows_test.clj`, `test_support/rig_shows.clj`, `zone_shows/**`.

**What I ran:**
- Focused unit namespaces, 353 tests and 20,057 assertions, all green: rig-shows, zone-shows, targets, rig, triggers, projector-handlers, ui-handlers, timeline.model, vibes.library, keyframes, zone-routing-integration, routing-contract, preview, rig-file-status, takes-pin, trigger-walk, effects-coverage.
- `menu-file-handlers-test`: **red** (B1).
- Headless `laser-show.ui-test.rig-report-test`: **2 errors** (B1).
- kondo on my paths: 0 errors, 0 warnings.
- CI run 48883314130 on `c8d6e365` is red with these same three failures and nothing else (`scripts/ci-failures`).

One slip on my part: a stray `git checkout c8d6e365` detached HEAD in the integration worktree. It was the same commit, so no file changed, and I re-attached it with `git switch legacy-removal/integration`.

## Blocker

**B1. Three tests still build cues with the pre-Z4 `:destination-zone`, which only migration read.** Now nothing reads it, so the cue has no target and the tests fail. This is the whole of CI's red.
- `test/laser_show/events/menu_file_handlers_test.clj:415` (`open-shows-the-report-only-with-a-warning-test`, "a cue pinned to a laser this rig doesn't have"). Use `{:items [] :target :auto.laser/p-r}`. I checked this by probe: with `:target`, the report opens (`{:open? true :mode :report}`).
- `test/laser_show/ui_test/rig_report_test.clj:162` (`report-choose-lasers-opens-the-group-test`): use `:target :graphics`.
- `test/laser_show/ui_test/rig_report_test.clj:180-181` (`report-pin-to-repins-the-cues-test`): use `:target :auto.laser/projector-10-0-0-9-1`.
- `test/laser_show/ui_test/rig_report_test.clj:118` (`open-on-an-empty-rig-asks-to-set-it-up-test`) still passes, because an empty rig always asks. But its pin is now inert, so give it the same `:target`.

## Should-fix

**S1. About 20 other test files still carry Z0 keys that nothing reads.** They pass, but the key now does nothing, and it reads as if it routes.
- `:destination-zone {:zone-group-id :all}` on cues appears in:
  - `vibes/engine_test.clj:16`
  - `views/cue_load_desc_test.clj:58`, `:82`
  - `events/list_handlers_test.clj:575`
  - `animation/chains_test.clj:253`
  - `animation/show_time_test.clj:22`, `:27`
  - `services/show_clock_test.clj` (5)
  - `services/show_clock_replay_test.clj:46`
  - `services/frame_service_test.clj:731`
  - `services/cdj_follow_test.clj:34`
  - `services/reproduction_test.clj:62`
  - `backend/multi_engine_test.clj` (4)
  - `backend/output_lifecycle_test.clj`
  - `test_support/starter_test.clj`
  - the `ui_test` files `rig_card`, `cue_load` (3), `streaming_status`, `projector_drivers`, `discovery_drivers`.
- Items and tracks carry `:zone-group-id :all` in `services/reproduction_test.clj:26`, `ui_test/projector_drivers_test.clj:588` and `ui_test/discovery_drivers_test.clj:200`.
- A cue with no target ends at All anyway, so deleting the key keeps each test's meaning. Use `:target :all` only where a test means to pin All.
- Survey 05's T5 item is also still open: `test_support/starter_test.clj:137` asserts "no old destination", which is now vacuous. Delete it.

**S2. Survey 03's docstring rewordings weren't done** (items 8, 11, 12, 13; none of the as-built notes claims them):
- `routing/zone_effects.clj:3-5`: "the Zone Selector and :zone-group-id readers that were here went with it". Leave only the debug toggle.
- `routing/rig.clj:673` (`settled-ids`): "an old show made one per IP". Its real case today is two lasers added by hand at one address (overview § Start here).
- `routing/rig.clj:226-228` (`effective-order`): "So an old show is ordered by IP".
- `timeline/model.clj:1295` and `events/handlers/timeline.clj:659`: "(an old file's)" loop past the end. Keep the code; it is defensive.
- `routing/targets.clj:332` (`zone-name`): "(a show saved before names were unique)". Make it "a hand-edited file".

## Nits

- **N1. Fixture and test headers still tell the old history.**
  - The `rig_shows/*.edn` headers say "saved before zones Z4/Z2", and `selectors.edn` says "routed by Zone Selector effects".
  - The `rig-shows-test` ns docstring says "recorded … before zones Z4 … saved before Z4 and saved again".
  - `zone_shows_test`'s rig key is `:legacy`. It is baked into `golden-426648c2.edn`, so leave the golden, but the name is legacy.
  - `model_test.clj:205` and `:1478` say "an old show", where they mean a show with no takes.
  - `timeline/replay.clj:151` "(an old show: R-6)" means a show with nothing recorded. Survey 03 suggested rewording it.
- **N2. `zone_shows/zones.edn` was re-saved with the setup that was in use, not its own.** `:midi :enabled?` went from false to true, and `:osc :port` from 8000 to 9000. That happened because the old "names devices" check didn't count its pre-F-2 part as its own. It is in today's shape, and routing doesn't read either value. The header's "so its MIDI and OSC setup is in today's form" is true, but it doesn't say that the values changed.
- **N3. `zone_routing_integration_test` no longer checks that an item's target beats the cue's.** Its old first case had a cue at All and an item selector at :left; the new item-target cue has no cue target. `item-zone-overrides-track-zone-test` and `targets_test` cover the precedence, so this is minor.
- **N4. `input/learn_attempt.clj` `cell-behavior` docstring:** "a binding with no behaviour follows the cue's mode". The code makes any value other than `:momentary` follow, so "any behaviour but :momentary" is the accurate wording.

## Checked and fine

- **Golden data unchanged.** `rig_shows/golden.edn` against `origin/master:…/legacy_shows/golden.edn` differs only in the header comment (2 lines). `pre_takes/golden.edn` likewise.
- **The six re-saved `rig_shows` fixtures are in today's shape.**
  - They have no `:destination-zone`, `:zone-group-id`, `:zone-selector`, `:target-zone`, `:zone-group-filter`, `:version`, `:parent-id` or `:path` on tracks, and no track `:enabled?`.
  - Tracks are nested `:type :group` folders with `:items`. `timeline.edn` cue [1 0] was nested by hand, and the unchanged golden still passes.
  - `rig-shows-open-clean-and-save-as-they-opened-test` proves that open and then `project-files` gives back each file exactly.
- **`targets.clj` folder walk.** The parent comes only from nesting. `:folder?` matches `model/track-group?` (`:group` or has `:items`). The `seen` cycle guard stays, and is still exercised by the folder-and-track-sharing-an-id case. No writer makes `:type :folder`, `:parent-id` or `:path` on a track (`:parent-id` is only an op argument).
- **`migrate-track-enabled` deletion.** No writer puts `:enabled?` on a track. `recording.clj:1027`'s `:enabled? true` is on a group clip, not a track.
- **Deleted binding types (Q5 A).** Nothing in `src/`, `resources/`, `test-resources/`, `dev/` or `docs/` still sends or offers `:start-timeline`, `:stop-timeline`, `:apply-preset`, a `{:type :blackout}` binding or `:preset/apply`. `routing-contract-test` lost its known exception (`:preset/apply`) and is green. `:active-triggers` has no reader or writer left. The walk and recording tests use `:stop-all` instead.
- **The projector scan without renames.** `readable-renames`, `readable-id?`, `follow-renames` and `rig-file/rename-projectors` are gone, with no callers left. `projector-id` and `driver-projector-id` make ids that read back (`id-safe`), and tests pin that through a private helper. `prune-projector-ui` keeps its other callers. The backfill is now just `found-in-scan`.
- **The Zone Selector and `:hidden?`.** Both are deleted, and no other effect used `:hidden?`. The TestFX `timeline_editor_test` uses `:zone-pattern`, and `compact_editors_test` dropped `(remove :hidden?)`.
- **Old preview cells.** `{:zone-group-id}` cells are gone from `subs`, `preview.clj` and `ui.clj`. The one sender (`preview.clj:301`) sends `:target`.
- **Moved functions behave as before.**
  - `vibe-role-defaults` is identical to `migration.clj`'s version.
  - `keyframe-defaults` became `(u/update-same :chains kf/filled)`, inline in `persistent/apply-loaded-project`.
  - Both moved with their tests, `keyframes_test` and `library_test`, which include the bad-value repairs (NaN, text, nil).
- **The rig-file "newer" banner** is gone, with its test. The `:locked` banner remains and is tested.

## Verdict

Fix B1 first: the three tests fail in CI and locally. Do S1 and S2 in the same pass; they are mechanical. Nothing deleted in `src/` is still needed by a current path.

Verdict: fix first
