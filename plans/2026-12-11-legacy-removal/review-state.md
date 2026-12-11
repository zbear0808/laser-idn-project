# Review: state and saved files (legacy removal)

**Reviewer:** state area, read-only. **Diff:** `origin/master...c8d6e365` on `legacy-removal/integration`, paths `src/laser_show/state/**`, `src/laser_show/app.clj` (no change), `test/laser_show/state/**`, `test/laser_show/services/open_sweep_test.clj` (no change), `test-resources/**`. I also read `vibes/library.clj` and `animation/keyframes.clj`, where the two repairs went.

**Ran:** `clj -M:mac-arm:test` on `persistent-test`, `controller-setup-test`, `clipboard-test`, `rig-file-test`, `rig-store-test`, `rig-load-test`, `recent-file-test`, `history-test`, `open-sweep-test`, `vibes.library-test` and `keyframes-test`: 216 tests, 1,498 assertions, 0 failures. Kondo on the area's paths: 0 errors, 0 warnings.

**Verdict: land.** I found no blockers. One should-fix is wording only, and the other items are nits.

## Findings

### Should-fix

1. **`persistent_test` still talks about older files.** Q3 A said to keep partial-file defaults and to reword their "old show" wording, and the survey (01 #16) said to rename the `old-project-…` tests "a file without …". Lane A reworded some of them (`:310`), but these are left:
   - `test/laser_show/state/persistent_test.clj:427`: `old-project-gets-the-default-vibes-test`. At `:431` its message is "a file from before vibes".
   - `:699`: "a file from before: Left / Right".
   - `:869`: "absent: a file from before the library".
   - `:879`: "an old one's paths default".

   These are messages and names only, and the behaviour they pin (Q3) stays. Suggested wording: "a file without :vibes", "a file without :zone-map", "absent", "a missing member's paths default".

### Nits

2. **Q1 A's cost: any map at `rig.edn` now loads as a rig.** `valid-rig-document?` (`state/rig_file.clj:405-411`) checks shape only. So `{}`, or a stray map that isn't a rig (a show's `project-metadata.edn` copied there by hand, for example), reads `:ok` as an empty rig. The next rig write then replaces it with no keep-aside. Before, the missing `:rig-file/version` kept it aside, and the backup was used instead.
   - The owner accepted this cost (01 § H5, Q1 A), and `rig_store_test/a-file-is-a-rig-by-its-shape-test` pins it.
   - Truncated or broken files are still kept aside: `write!` is atomic and the parse fails.
   - If the owner wants the net back, the narrowest fix would be to require `:projectors`, which `rig-document` always writes. That conflicts with treating the rig file as partial-tolerant, so I'd leave it as it is unless the owner asks.
3. **Circular docstring:** `state/persistent.clj:151` says "their paths then take their defaults, as a missing path does". Suggested: "their paths then take their defaults".
4. **`rig_store/parse` dropped `{:default tagged-literal}`** (`state/rig_store.clj:48`). A rig.edn with an unknown tag is now unreadable and kept aside, as a show is. This is in Q1's scope (the tag tolerance was there for newer builds' files), and `rig_store_test.clj:110-113` tests it. I note it because it changes behaviour beyond deleting the version. I think it's correct.

## Checked and fine

- **Open path without the migration** (`persistent/apply-loaded-project`):
  - The pipeline is now normalise, then bpm, then `(u/update-same :chains kf/filled)`, then `library/vibe-role-defaults`, then `rename-pins`, then the group copy, then `mark-clean`. The `kf/filled` call is the same as the old `migration/keyframe-defaults` body.
  - The repairs therefore still run before the baseline is taken, and `open-sweep-test` is green and unchanged.
  - Nothing deleted ran on a file today's build writes. Z2 needed a hardware.edn with no `:rig`, Z4 keys nothing writes, and `retired-keys` a key nothing writes.
  - One side effect is a small improvement. A partial hardware.edn with no `:rig` used to be misread as a show from before Z2: All-ticks became `:exclude-from-all?`, and stable ids were made up. It is now read as it is, and `rig/settled-ids` still covers a missing `:stable-id`.
- **The controller-setup rule (Q4 A)** (`with-setup-in-use`, `setup-keys`):
  - It tests the raw file data, `(map? (get-in file-data [:config k]))`, not the merged state, so a missing part keeps the setup in use.
  - `default-show-files` dissocs the same keys, and the default show's resources have no `:midi` or `:osc`.
  - The new `controller_setup_test/a-show-with-a-setup-part-at-all-has-its-own-test` isn't vacuous: `in-use` differs from the defaults. It covers MIDI only, OSC only, neither part (including no sync requests) and New.
  - Its `{:midi {}}` and `{:osc … no mappings}` cases also pin the nested `[:config]` merge-defaults. The deleted `old-project-without-macro-map-loads-test` used to pin that, so Q3's mechanism keeps a test.
  - No fixture anywhere still holds the pre-F-2 `{:enabled? false :device nil}`.
- **`rig_file`, `rig_store`, `rig_load` and `recent_file` without versions:**
  - No `:newer`, `newer?`, `:rig-file/version`, `:recent/version` or `{:skipped :newer}` is left in `src`, `test`, `test-resources`, `docs` or `.agents`. `remember!`'s only caller (`events/core.clj:337`) ignores its result.
  - `rig_load` is read-only only when the file is locked.
  - The new `valid-rig-document-checks-shape-only-test` lists its accepted and refused shapes.
  - An empty `rig.edn` (0 bytes) reads as nil, so it is still kept aside.
- **`rename-projectors` deleted:** nothing references it.
- **The clipboard's `parts-hold?`:**
  - It accepts everything copy builds: `list-clip`'s vectors of maps, and `cell-clip`'s cell with `:items` and `:tracks` as sequences of maps.
  - It refuses the 9 new malformed cases.
  - The `try` around `kf/filled` went. `filled` only walks maps and vectors, and passes anything else through. The old `catch Exception` didn't catch `StackOverflowError` either, so a very deep clip behaves as before.
  - `:step-grid` is unchecked, as before.
- **The two repairs' new homes:**
  - `vibe-role-defaults`, `role-filled` and `vibe-filled` moved to `vibes/library.clj` word for word, with only the docstring changed. Their test moved to `library_test`, also word for word.
  - The keyframe test moved to `keyframes_test/filled-fills-every-animation-in-the-chains-test`, which now calls `kf/filled` on the chains. It includes the not-a-map cases.
- **`history/restore-snapshot`:** `make-snapshot` always writes `:rig-only-group-definitions`, because `u/->map&` keeps nil values and `rig-only-definitions` returns a map. No code or test builds a snapshot by hand without it. The "present {}" case is still tested (`history_test.clj:194`).
- **`domains.clj`:**
  - The docstrings no longer mention F-2, Z2 or migration.
  - `:active-triggers` is gone (Q5 A), and nothing in `src`, `test` or `dev` reads it.
  - `:preview-zone-selector-open` is today's preview popup, not the Zone Selector effect.
  - The "zones plan Z4" mentions that remain cite the design, not old files.
- **`test-resources`:** `api2/` is gone, and `:api` is gone from every descriptor and fixture driver. `addons/README.md` was updated.
- **Docs:** AGENTS.md's `state/` row has no `migration.clj`, and nothing in `docs/` still describes a rig or recent-file version or the pre-F-2 markers.

## Remaining risks

- Finding 2 is a deliberate trade. Only an owner's decision would undo it.
- I didn't review `test/laser_show/test_support/rig_shows.clj` or the re-saved `routing/rig_shows/*.edn`. They are outside this area, and lane A reports that the golden is byte-identical and that every show round-trips.
- `plans/2026-12-11-legacy-removal/review-output.md` is untracked in the worktree. It isn't mine, and I left it alone.
