# Review: structure and docs across the whole diff (legacy removal)

**Reviewer:** structure and docs (quality-review skill), read-only.  **Read at:** `c8d6e365` on `legacy-removal/integration`, diff `origin/master...c8d6e365` (171 files).
**Ran:** kondo on every changed `.clj` under `src/` and `test/` (0 errors, 0 warnings; one info at `routing/rig.clj:134`, which this diff didn't touch); `clj -M:mac-arm:test -n laser-show.docs-test -n laser-show.comments-test` (14 tests, 0 failures, log `test-results/logs/20261211-135706-451.log`); the over-1,000-lines script; greps for every deleted var, key and file name across `src test dev docs .agents .opencode AGENTS.md resources test-resources plans`.

**Summary.** No blockers. The code deletions are clean. Nothing deleted is still called. None of the things overview § Start here keeps went missing: `kf/filled`, `vibe-role-defaults`, `settled-ids`, the `[:config]` default merge and the open sweep are all still there. AGENTS.md, the planning guide, the deslop and targeted-ui-testing skills, `docs/OUTPUT_DRIVERS.md`, `docs/RECORDED_SHOWS.md` and the add-ons README all agree with No Users Yet and with what was deleted.

What's left:
- one copied shape check, which the diff adds;
- about a dozen src docstrings and three dozen test names or messages that still describe older builds (several of them were listed by the surveys and never done);
- two open plans that cite deleted vars as if they still exist.

## Should-fix

**S1. Check 2 (a copy). `clipboard/maps-or-nil?` repeats `persistent/maps-or-nil?`.**
- Where: `state/clipboard.clj:110-112` is a copy of `state/persistent.clj:121-122`, which also appears inline at `persistent.clj:118`. `parts-hold?`'s `:cue-chain` arm (`clipboard.clj:117`) repeats `check-shows!`'s `[:items :tracks]` loop (`persistent.clj:134-136`).
- The copies agree, so this isn't a bug.
- Why it matters: the next change to what counts as a saved list of maps has to find three sites.
- Fix: one public helper in the namespace that owns saved-shape checks (`persistent`, or `serialization` if `clipboard` shouldn't require `persistent`), used by `check-grid!`, `check-shows!` and `parts-hold?`. *Read.*

**S2. Src docstrings that still describe older builds or deleted code.** Overview item 14 is "each report's list"; these entries were on the surveys' lists and weren't done:
- `routing/zone_effects.clj:3-5`: "the Zone Selector and :zone-group-id readers that were here went with it". Survey 03 #11 said to reword it to the debug toggle alone.
- `routing/rig.clj:673` (`settled-ids`): "(an old show made one per IP)". `:226-227` (`effective-order`): "So an old show is ordered by IP". Survey 03 #8. The overview keeps `settled-ids` because *two lasers added by hand at one address* reach it today, so the docstring should give that reason.
- `timeline/model.clj:1295` "(an old file's)" and `events/handlers/timeline.clj:659` "an old file's loop past its end too". Survey 03 #12: keep the code, and call it a hand-made or damaged file's loop.
- `timeline/replay.clj:151`: "(an old show: R-6)". Survey 03 § notes: it means a show with nothing recorded.
- `routing/targets.clj:332`: "(a show saved before names were unique)". It's in no survey. Either delete the case as legacy, or keep it as a defence against a hand-edited file and reword it.

All are *Read*. They're cheap, and they are the plan's own deliverable.

**S3. Tests that still pin or describe older builds.**
- **Missed by item 13 (the `:macro-map` pins):**
  - `events/handlers/vibes_test.clj:749`, `subs_test.clj:780-785`, and `vibes/faders_test.clj:108`, `:129`: "a project from before the faders".
  - After Open, the `[:config]` merge always supplies `:macro-map`. So the vibes and subs cases test a state the app can't reach: delete them.
  - The faders cases call a pure fn with `nil`. Keep them, and reword them as a nil argument.
- **Missed by survey 05 T2 (`takes_pin_test`):** the ns docstring at `timeline/takes_pin_test.clj:2`, its `println` at `:57`, and the headers of `pre_takes/show.edn:1` and `golden.edn:1` still say "a show saved before takes … as it did". `docs/RECORDED_SHOWS.md:5` was reworded to "a show with no takes plays and normalizes as its golden records", so the doc and the test now disagree.
- **Survey 05 T5:** `test_support/starter_test.clj:137` asserts "no old destination" (`:destination-zone`). That key has no reader now, so the check is vacuous: delete it.
- **Survey 05 § names:** rename `timeline/replay_test.clj:52` (`old-show-has-no-index-test`) and `animation/show_time_test.clj:1727-1728` ("R-6: an old show's entry").
- **Tests of something deleted:** `events/ui_handlers_test.clj:408-411` (`preview-has-no-zone-filter-test`) pins a deleted event and a deleted key. Delete it.
- **Wording only (defensive reads that stay, Q3):**
  - `routing/rig_test.clj:329`;
  - `state/rig_file_test.clj:190-191`, whose fixture `old` also carries the pre-Z2 `:zone-groups [:all]`;
  - `events/projector_handlers_test.clj:109` ("an old file's vector") and `:1433` ("an earlier build left");
  - `state/persistent_test.clj:869`, `routing/zone_maps_test.clj:74`, `routing/zone_shows_test.clj:2`;
  - `vibes/rotation_test.clj:34`, `vibes/watchdog_test.clj:84`;
  - `views/components/visual_editors/set_color_picker_test.clj:50`.
- **Plan item, not a fix in the review: dead old shapes in hand-made test states.**
  - `:destination-zone` has no reader in `src/`, but appears on 34 lines in 20 test files (for example `chains_test.clj:253`, `show_time_test.clj:22`, `:27`, `multi_engine_test.clj:356`, `ui_test/cue_load_test.clj`).
  - The pre-Z2 `:zone-groups [:all …]` appears on 90 lines in 27 files (for example `multi_engine_test.clj:53-136`, `engine_wire_test.clj:140`).
  - It reads as routing but does nothing. `vibes/library_test.clj`'s `shape` was cleaned and the others weren't.
  - It's too broad for this branch: open a follow-up row.

All are *Read* (grep).

**S4. Open plans that cite deleted vars as live.**
- `plans/2026-12-03-safe-by-default/01-contract.md:12`: "No version goes up: `rig-file/version` (`state/rig_file.clj:21-24`), `api-version` (`output/api.clj:24`) … are untouched". Both are gone. Its NEW fixture at `:30` gives `rig.edn` a `:rig-file/version 1` that today's build doesn't write. This plan goes back to the owner, so fix it before it does: say "no version exists" and drop the key from the fixture. Lane E wrote it before lanes C and D landed.
- `plans/2026-12-04-tech-debt/06-streaming-loop.md:31`: "`laser-show.output.api/api-version` (`output/api.clj:24`) is untouched". Change it to "there is no API version (legacy-removal P4)".

## Nits

- **N1.** `output/addons_test.clj:145-150`, "a descriptor or driver that still names an API number loads". It pins tolerance of the deleted key, which is a compatibility pin. Reframe it as "a key the app doesn't read is ignored", or drop it. The two stale-jar cases above it are the pin Q6 asked for.
- **N2.** The read-back check is in two tests: `routing/rig_test.clj:263-266` `reads-back-from-edn?` (which catches) and `events/projector_handlers_test.clj:1466` (inline, which doesn't). That's harmless, but one helper would do.
- **N3.** Docstring reflow and wording:
  - `state/persistent.clj:445-447` (`default-show-files`): one line runs past the width;
  - `state/rig_file.clj:111` (`rename-pins`): the same;
  - `persistent.clj:151-152` "take their defaults, as a missing path does" is circular. Say "take their defaults".
- **N4.** `plans/2026-12-04-default-project.md:44` says Open "migrates". `:79`'s `:newer? bool` is the built Phase 2's text, so it's history.
- **N5.** `plans/2026-12-03-dark-means-dark/01-contract.md:204` ("No `api-version`") and `plans/2026-12-04-tech-debt/07-idn-hello.md:332` (`encode_as_before_test.clj`, a seam with frame-copying p4, which merged long ago) name deleted things.
- **N6.** The fixture `rig_shows/selectors.edn` no longer holds a Zone Selector. Renaming it changes `golden.edn`'s keys, so leave it.

## Checked and fine (*Read* unless marked)

- **AGENTS.md:8** ("an add-on API version number"), the directory table and the Defaults rule; `planning-guide.md:20`, `:26`, `:46`; `deslop/SKILL.md:20`; `targeted-ui-testing/SKILL.md:78`. `.opencode/` and `docs/` have no reference to a deleted name (*Ran* grep).
- **`docs/OUTPUT_DRIVERS.md`:** no "API 1", `:api` or `api2` is left. §4.6's new row describes today's failure, and `stale-jar-fails-with-its-problem-test` pins it.
- **`rig_store/parse`** dropping `{:default tagged-literal}` matches how a show is read (`serialization/deserialize` is plain `edn/read-string`), and `a-file-is-a-rig-by-its-shape-test` pins it.
- **`history/restore-snapshot`:** the only snapshot maker (`history.clj:413-425`) always sets `:rig-only-group-definitions`, so the dropped branch was unreachable.
- **`addons.clj`'s bare `laser-show.output.api` require** has a reason, and its ns docstring says why (a classloader reason, not a pass-through).
- **`with-setup-in-use` and `default-show-files`** share one `setup-keys`. The `domains.clj` `:midi` and `:osc` docstrings match Q4 A.
- **Checks that don't fit the diff:** check 1 (no file grows), check 4 (no finite check added), check 5 (`run-action` only got simpler), check 6 (no shared path gained feature logic), check 7 (no new seam), check 8 (no new requires across directions). No `or` default was added (check 3).

## Files over 1,000 lines the diff created or grew

None. `subs.clj` 2,748 → 2,745 and `timeline/model.clj` 1,437 → 1,422 both shrink. *Ran.*

## Copies, grouped

- **"A sequence of maps, or nil":** `clipboard.clj:110-112`, `persistent.clj:118`, `persistent.clj:121-122` (S1).
- **"An id reads back from EDN"** (tests only): `rig_test.clj:263-266`, `projector_handlers_test.clj:1466` (N2).

Verdict: fix first. S1, S2, S4 and S3's targeted items are small and part of the plan's own scope; nothing found is a correctness blocker. S3's sweep of dead test-data shapes is a follow-up plan row.
