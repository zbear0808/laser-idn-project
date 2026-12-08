# 06 tests A: `test/laser_show/events/**`, `ui_test/**`, `test_support/**`

**Verified:** the larger findings were re-checked at 998732ea in verify-e.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

Reviewer 06, read-only, at `998732ea` (worktree `consolidation-review`, branch `consolidation-review/review`). Everything here is *Read*, plus *Ran* scans: within-file and cross-file deftest similarity (token-normalised `difflib`, threshold 0.72), a duplicate-`defn` name census over the three folders, a 4-line duplicate-window scan, and a "UI test with no UI read" pass. Their scripts are `/tmp/cr06-*.py`. I ran no tests.

## 1. Summary

The deslop lane (`plans/2026-12-07-repo-deslop/as-built-tests.md`) already took the large copied UI helpers, and tech-debt/09 P5 owns the `run`/`handle`/`undo-depth`/tooltip families. What's left to cut is mostly in **the older event-handler tests**, which test one case per deftest: about 1,150 lines across `list_handlers_test`, `cue_chain_handlers_test`, `grid_handlers_test`, `ui_handlers_test`, `timing_handlers_link_test`, `menu_handlers_test`, `keyframe_handlers_test`, `zone_groups_handlers_test` and the early part of `projector_handlers_test`. Each case is a 10–15-line `let` of event, `handle` and `get-in`, so a `doseq` table would hold them. One behaviour, the curve-point rules of the path-agnostic `effect_params.clj`, is tested in full twice, once per domain. A handful of tests are fully covered by a neighbour. The rest is small: a second round of the UI kit (about 12 small private copies), `isolation.clj`'s three copied isolators, and two dead `init-state!` fixtures. I found little real UI-vs-unit redundancy. The UI tests mostly pin wiring the unit tests can't (enabled states, labels, one undo step per gesture), so I don't propose deleting any. **Total, roughly 0 src lines and ~1,000 test lines** (F1–F9; F6 is 09's and isn't counted).

## 2. Findings (ranked by lines saved × confidence)

### F1. Single-case handler tests become tables (Strong, ~480 test lines, M, low risk)
The older handler tests write each case as its own deftest, with the same `(testing "…" (let [event {:event/type … :state s} result (x/handle event)] (is (= … (get-in result [:state …])))))` around a one-line difference. A heuristic count found 73 such deftests in 12 files (956 lines), plus `timing_handlers_link_test`'s variant (`event {:state …}`, about 100 lines). Each cluster below becomes one deftest with a `doseq` over `[why state event path expected]` rows and a local reader. Every row keeps its assertion, so the assertion count stays the same or goes up (tech-debt/09 invariant 1).

| File | Cluster (`file:line`) | Now → table (est.) |
|---|---|---|
| `events/list_handlers_test.clj` | select-item single/ctrl-on/ctrl-off/shift `:14-67`; select-all `:208-232`; clear-selection, start-drag ×2, update-drop-target, clear-drag `:233-295`; perform-drop ×3 `:296-344`, `:375-397`; start/cancel-rename, empty-component `:345-374` | 256 → ~115 (−140, F3 deletions included) |
| `events/grid_handlers_test.clj` | move-cell ×4 `:41-95`; paste-cell valid/wrong-type/overwrite `:96-120`, `:197-209`; cell-clicked ×2 `:210-237`; copy/clear/select `:238-270` | 142 → ~70 (−70) |
| `events/timing_handlers_link_test.clj` | toggle-link-sync ×2 `:18-33`; link-enabled/disabled, link-bpm, link-peers `:101-137` | ~75 → ~20 (−55, F3 not included) |
| `events/ui_handlers_test.clj` | update-dialog-data ×6 `:26-88`, open-dialog `:90-99`, close-dialog `:141-148`, set-active-tab `:159-165` | 83 → ~35 (−45) |
| `events/keyframe_handlers_test.clj` | `:60-243`: 20 `testing` blocks each rebuild `(make-test-state [sample-effect-with-keyframes])` and read `kf-mod (get-in result [:chains :effect-chains [0 0] :items 0 :keyframe-modulator])` | 184 → ~120 (−60): one `kf` reader plus one table per op |
| `events/cue_chain_handlers_test.clj` | add-preset ×2 `:273-312` (each hand-runs the `:dispatch` that `run` `:494` already follows); set-item-effects ×2 `:337-366` | 70 → ~35 (−35) |
| `events/projector_handlers_test.clj` | add-manual nil/blank/whitespace host throws ×3 `:279-308`; update-settings valid/nil/without host `:327-346`, `:368-379` | 60 → ~22 (−40) |
| `events/menu_handlers_test.clj` | edit/copy grid-selected, fallback, effects `:39-85` (the same four `is` each) | 47 → ~22 (−25) |
| `events/modulator_handlers_test.clj` | set-type keyword/combo/square/random `:83-96`, `:502-517` | 30 → ~12 (−18) |
| `events/handlers/triggers_test.clj` | pad actions zone-map/pattern-pad/zone-step/tap-tempo `:407-452` (press dispatches X, release nothing, no bookkeeping) | 46 → ~25 (−20) |
| `events/zone_groups_handlers_test.clj` | select/add/create-new/edit `:31-131` | ~100 → ~85 (−15) |

- Fold in the fixture boilerplate these files share: seven `(def base-state "Base state using actual app initial state structure." (build-initial-state))` (`effects_handlers_test.clj:27`, `timeline_handlers_test.clj:17`, `projector_handlers_test.clj:32`, `grid_handlers_test.clj:13`, `menu_handlers_test.clj:11`, `ui_handlers_test.clj:15`, `cue_chain_handlers_test.clj:20`). Drop the docstring, or call `build-initial-state` where it's used.
- **Pinned by:** the tables themselves (the same assertions). Check: `clj -M:mac-arm:test -n <ns>` before and after each file, with M (assertions) unchanged or up.
- **Seams:** `projector_handlers_test` is tech-debt/09 D4's (a split) and tech-debt/02's (the projector phase). `:279-379` holds no "safety" line, so no trailer is needed. `ui_handlers_test.clj:262` (`a-forged-safety-question-…`) stays out.

### F2. The curve-point rules are tested in full in two domains (Strong, ~235 test lines, S, low risk)
`src/laser_show/events/handlers/effect_params.clj:15-82` (`add-curve-point`, `update-curve-point`, `remove-curve-point`) is path-agnostic by its own docstring, and `chain/core.clj:31-38` routes every domain to it. The rules (insert sorted, corners move only in Y, re-sort on move, corners can't be removed) are each pinned twice:
- `events/cue_chain_handlers_test.clj:63-216`: 10 deftests on `:cue-chains` (154 lines), and spatial params `:217-272` (56 lines).
- `events/effects_handlers_test.clj:38-129`: the same rules on `:effect-chains` (92 lines), with the same corner/middle/sort cases.
- `events/chain_params_handlers_test.clj:236-241`: add, update and remove once more on `:projector-effects`, through the pipeline.

**Proposal:** one table in `cue_chain_handlers_test` with a `:domain` column: each rule once, plus one add row per domain (cue-chains `[0 :effects 0]`, effect-chains `[0]`) to keep the routing pinned. Delete `effects_handlers_test.clj:38-129`. Spatial params becomes three rows. About 300 → ~65 lines. **Pinned by:** the new table, and `chain_params_handlers_test.clj:236-241` for the third domain.

### F3. Tests a neighbour already covers (Strong, ~75 test lines, S, low risk)
Each deletion names the test that still pins the behaviour:
- `timing_handlers_link_test.clj:35-53` (`test-carabiner-connected`, `test-carabiner-disconnected`): pinned by `:55` `carabiner-connected-is-plain-status-test`, which checks the whole `:link` map after a connect and after a failure (`timing.clj:270-280`). 19 lines.
- `timing_handlers_link_test.clj:150-157` (`test-set-negative-phase-offset`): pinned by `:139` `test-set-phase-offset-target`. The handler is `(request state :shift {:offset (double …)})` (`timing.clj:133-135`), with no sign branch. 8 lines.
- `list_handlers_test.clj:68-81` (`select-item-ctrl-shift-range-test`): it sends `:mode :shift` with overrides, the same path as `:53`. The real ctrl-shift case is `:83`'s third `testing` (`:mode :ctrl-shift`). 14 lines.
- `list_handlers_test.clj:221-231` (`select-all-state-items-test`): pinned by `:208` `select-all-test`, which reads the same `:items-path` and also proves `:all-ids` is ignored. 11 lines.
- `ui_handlers_test.clj:47-55` (`…-with-extra-keys`): pinned by `:57` `…-multiple-extra-keys` (the same merge, with three keys). 9 lines.
- `ui_test/vibes_test.clj:122-127` ("an empty cell isn't put in"): pinned by `events/handlers/vibes_test.clj:434-437` (`picker-clicks-leave-empty-cells-out-test`). 6 lines, one UI `flush!`.
- `effects_handlers_test.clj:38-129`: see F2.

### F4. UI kit, second round: the private copies the deslop B1 lane left (Strong, ~95 test lines, S, low risk)
None of these is in deslop 06 § 3.2 or tech-debt/09 § 1.3.
- `note` (a MIDI note event at wall-clock time), 4 identical copies: `ui_test/perform_test.clj:61`, `zones_test.clj:362`, `zone_patterns_test.clj:263`, `vibes_test.clj:53` → `fixtures/note` beside `with-input-mapper` (`fixtures.clj:227`), which every caller uses. The unit copies `events/handlers/triggers_test.clj:91` (`:timestamp 1`) and `input_test.clj:241` (no type) differ on purpose. −9.
- `open-perform!`: `zones_test.clj:358` and `zone_patterns_test.clj:259` are identical; `perform_test.clj:51` clicks the tab instead → one helper with that one difference. −5.
- `has-class?` (`zones_test.clj:298`, `zone_patterns_test.clj:252`) duplicates `ui/has-style-class?` (`testfx.clj:147`), which matches any node, not only the first visible one. `blink?`/`pseudo?` (`zones_test.clj:354`, `zone_patterns_test.clj:255`) → `ui/pseudo-class?`. −8.
- `node` (`(first (ui/query-all sel))`), 6 copies: `grid_test.clj:31`, `preset_param_editor_test.clj:29`, `item_effects_test.clj:32`, `calibration_editor_test.clj:27`, `modulator_editor_test.clj:53`, `clipboard_test.clj:162` → `ui/first-node`. It differs from `ui/query` (the topmost window first) on purpose. −15.
- `window-showing?`/`window-open?`, 4 copies: `projector_drivers_test.clj:42`, `setup_dialogs_test.clj:22`, `step_grid_test.clj:59`, `zone_patterns_test.clj:70` → `ui/window-showing? [title]` beside `ui/window-titles`. −6.
- `circle-cue`, 4 copies: `discovery_drivers_test.clj:196` and `projector_drivers_test.clj:590` are identical; `rig_card_test.clj:55` has no `:zone-group-id`; `streaming_status_test.clj:227` takes a `:target` → one `[n & kvs]` builder in `fixtures` or a new `test-support.cues`. `play!` ×3 (`streaming_status_test.clj:233`, `rig_card_test.clj:61`, `cue_load_test.clj:31`; the last takes the cell) goes with it. −20.
- `key-press!` (a router keyboard trigger): `grid_test.clj:521` and `trigger_editor_test.clj:191` are identical. −3.
- Menu text readers, 6 copies of 2 ideas: context-menu items `grid_test.clj:253`, `:429`, `vibes_test.clj:469`; MenuButton items `menu_bar_test.clj:97`, `step_grid_test.clj:61`, `setup_dialogs_test.clj:373` → `ui/context-menu-texts`, `ui/menu-button-texts`. −12.
- `chase-of`: `shows_tab_test.clj:340` and `shows_cdj_views_test.clj:51` are identical. The three `open-shows!` (`now_playing_test.clj:30`, `shows_tab_test.clj:53`, `shows_cdj_views_test.clj:57`) differ only in whether they seed the library first and in what they wait for. −8.
- The timeline editor opener: `timeline_editor_test.clj:56-60` (`open-timeline!`), `timeline_record_test.clj:36-41` (`tr-open!`) and `takes_test.clj:49-50` each run `show-editor/new-show-from-cue! 0 0`, then `editor-shown?`, then `#timeline-lanes` → `show-editor/open-new-show!`. Also drop `timeline_editor_test.clj:49-53`, three `(def ^:private x show-editor/x)` aliases (pass-throughs). −10.
- **Pinned by:** each caller's namespace, `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.<ns>`. Out of scope here: `safety_editor_test.clj` (safety-listed whole).

### F5. `isolation.clj`'s three isolators are one fn (Strong, ~22 test lines, S, low risk)
`test_support/isolation.clj:20-53`: `isolate-rig-file!`, `isolate-addons-dir!` and `isolate-recent-file!` are the same body over `[property temp-prefix file-name]`, each with a 4–5-line docstring. Nothing outside the namespace calls them (*Ran* `rg`); only `isolate!` `:54` does. → a private `(isolate-property! [property prefix file])`, and `isolate!` reduces over a 3-row table. **Pinned by:** `laser-show.test-support.isolation-test`, `laser-show.ui-test.fixtures-test`.

### F6. tech-debt/09 P5's `run`/`handle` list is stale (owned by 09, not counted; ~80 test lines)
09 § 1.3 and P5 list the event runners at `70b87435`. At `998732ea` there are also: `run` at `cue_chain_handlers_test.clj:494`, `modulator_handlers_test.clj:332`, `output_sync_test.clj:30`, `rekordbox_import_handlers_test.clj:45`, `djlink_handlers_test.clj:15`, `ui_handlers_test.clj:101` (`run-turn`); `(def pipeline events/handle-event-pipeline)` aliases at `shows_handlers_test.clj:45`, `rekordbox_import_handlers_test.clj:43`, `history_handlers_test.clj:34` (a safety-hunk file), `output_sync_test.clj:14`; and `pipeline` fns at `keyframe_handlers_test.clj:302`, `rig_handlers_test.clj:24`. Add them to P5's table. Also stale: 09 § 1.4's row `events/handlers/list/helpers_test.clj:384`. That file moved out with `f346808f` (now `animation.item-tree`, area 07's).

### F7. Dead `init-state!` fixtures (Strong, ~14 test lines, S, low risk)
`grid_handlers_test.clj:17-21` and `menu_handlers_test.clj:14-18` (`init-state-fixture` plus `use-fixtures`) set the app's global state before each test. No test in either file reads it: the files have no `get-raw-state`, `dispatch!` or `event-handler` (*Ran* `rg -c`), and `events/handlers/grid.clj` and `menu.clj` have no `state/` reference. The one `state/` use left, `grid_handlers_test.clj:142` `state/cache-factory`, makes its own context. Delete both, and the requires they leave unused. **Pinned by:** both namespaces green without them.

### F8. One shared builder for a one-clip timeline show (Worth exploring, ~30 test lines here, more across areas, S, low risk)
A normalized one-track, one-clip show is written out at `shows_handlers_test.clj:23` (`a-show`) and `:578` (`tc-show`), `timeline_handlers_test.clj:408` (`a-show`), `ui_test/shows_tab_test.clj:328` (`tc-show`), `ui_test/shows_cdj_views_test.clj:30` (`a-show`) and `ui_test/now_playing_test.clj:24`. There are 198 `:editor-type :timeline` literals across `test/`. `shows/new-show` (`timeline/shows.clj:67`) makes an empty one. → `test-support.shows/one-clip-show [& {:keys [name bpm beats track-id clip-id tc-start]}]`, built on `shows/new-show`. Tests that assert literal ids pass them in. **For 08:** the timeline and rekordbox tests (area 07) hold most of the 198.

### F9. The nested-pattern retarget is pinned through two entries (Worth exploring, ~12 test lines, S, low risk)
`zone_groups_handlers_test.clj:297-328` and `projector_handlers_test.clj:810-841` each build a group holding a keyframed zone-pattern and check its `:zones`/`:from`/`:steps` rewrite and keyframes for both replace and clear. The rewrite is shared code (`events/handlers/zone_groups.clj:148-154`). Slim the projector test to what is its own: the two questions' messages and that the laser that goes is never offered. Keep one replace row so the projector route stays pinned. **Note:** `projector_handlers_test.clj:830`'s message contains "safety", so that hunk needs a `Safety-reviewed:` trailer (`commit-trailers.yml:52`). Pinned by `zone_groups_handlers_test.clj:297`.

### F10. Smaller items (Speculative, ~30 test lines)
- `source_comments.clj:21` `exempt`, `:36` `keep-comment?` and `:43` `workaround-text?` have no caller outside the namespace (*Ran* `rg`). Make them private and drop their docstrings (AGENTS.md: no docstring on a private var). −8.
- `projector_handlers_test.clj:309-325` (`handle-scan-complete-skips-invalid-devices-test`) catches `AssertionError` and then passes if either outcome happened. Its name says "skips" and its `testing` text says "are created". It pins nothing. The owner decides which behaviour it pins, then it becomes one `is`. −6.
- 19 one-line aliases of `state/get-raw-state` in UI tests (`app-state` ×15, e.g. `dialogs_test.clj:34`; `st` ×3, `shows_tab_test.clj:44`; `tr-state`, `timeline_record_test.clj:34`). Deleting them saves ~20 lines but touches about 400 call sites. Only do it with F4's files.

## 3. Proposed work

**Quick wins (S, one commit each, focused `-n` runs):**
1. F3 deletions and F7 dead fixtures: `timing_handlers_link_test`, `list_handlers_test`, `ui_handlers_test`, `grid_handlers_test`, `menu_handlers_test`, `ui_test/vibes_test`. ~90 lines.
2. F5 `isolation.clj`: run `isolation-test`, `fixtures-test`. ~22 lines.
3. F2 the curve-point table: `cue_chain_handlers_test`, `effects_handlers_test`, `chain_params_handlers_test`. ~235 lines.

**Medium (M):**
4. F1 file by file, smallest first: menu → modulator → triggers → ui → timing-link → grid → cue-chain → keyframe → list → zone-groups → projector (last, after tech-debt/02's projector phase or folded into 09 D4's split). Per file: M before and after; one planted bug per table (e.g. a corner point that moves in X) goes red, then is reverted.
5. F4 UI kit round 2: `testfx.clj` (`first-node`, `window-showing?`, `pseudo-class?`, `context-menu-texts`, `menu-button-texts`), `fixtures.clj` (`note`, `open-perform!`, `circle-cue`, `play!`), `show_editor.clj` (`open-new-show!`), and the ~20 callers listed in F4. Run each caller's UI namespace headless.

**Larger / needs a decision:**
6. F8 the shared show builder, with area 07 (most of its literals are there).
7. F9 and F10's scan-complete test: the owner answers what `scan-complete` does with a nil address. F9 needs the trailer.

## 4. Order and dependencies
- **tech-debt/09:** F6 updates its P5 list; F1's tables should use P1's `pipeline/run-event` where they run the pipeline (`cue_chain_handlers_test` add-preset). F4 edits the same `testfx.clj` region as P1 and P5: merge after P1, or in the same branch.
- **tech-debt/02:** `projector_handlers_test` rows in F1 and F9 come after its projector phase. tech-debt/10 owns `show_lock_test.clj`, which I left alone.
- **02 events/state:** `timing.clj:135` `(or offset 0.0)` reads like a deslop `or` default. It's src, so it's 02's to judge.
- **07 tests B:** F8's builder; `animation/item_tree_test` (F6's stale 09 row).
- **08 cross-cutting:** F4's `circle-cue`/`play!` builders may have copies in `backend/` or `output/` tests (area 07); the MIDI `note` builders at `events/handlers/triggers_test.clj:91` and `input_test.clj:241` beside `input/*_test`.

## 5. Rejected (looked at, kept)
- **Deleting UI tests that check a handler's state result.** I read timeline snap and zoom (`timeline_editor_test.clj:142-163` against `timeline_handlers_test.clj:199`, `:368`), rig move buttons (`rig_strip_test.clj:176` against `rig_handlers_test.clj:46`) and vibe add/rename (`vibes_test.clj:81` against `events/handlers/vibes_test.clj:457`). Each UI test pins wiring, enabled states, labels or one undo step per gesture, which no unit test sees. AGENTS.md asks for a TestFX test per interaction. Only F3's 6-line `vibes_test` overlap goes.
- **Moving `ui_test/reentry_test.clj` and the eventless `app_lifecycle_test` tests to the unit suite.** They need the mounted app's agent and lifecycle, and moving them saves no lines.
- **The per-domain "unknown event returns {}" tests** (`zone_groups_handlers_test.clj:176`, `modulator_handlers_test.clj:496`, `shows_handlers_test.clj:322`). No central test pins every domain's default branch, and `routing_contract_test` checks only the types that are sent. They stay until such a table exists.
- **`texts`, `items`, `text-of`, `slider-value`, `fire!`, `open-settings!`, `undo-label`, `laser`, `with-lasers!`, `starter`, `fresh`, `base`, `schedule`, `intent`, `rt`, `learning-target`:** each has the same name in 2–5 files but different bodies (other roots, paths or waits). The shared part is one line.
- **Merging `zone_maps_handlers_test` and `zone_patterns_handlers_test`** (their `fresh`, `schedule` and `:72`/`:135` look alike): two domains with their own events; the shared part is the clock shape.
- **`test_support/starter.clj` `create-starter-effects` going private:** deslop D7 kept it public.
- **`ticked` vs `selected?`, the `mouse`/`touch` builders, `ran-types`:** deslop as-built-tests explains why each stays.
- **`show_lock_test.clj` tables** (`:589`/`:646`, `:896`/`:914` look alike): tech-debt/10 owns the file and keeps `:445` whole (09 D3).
- **`close?`/`near?`, `random-frame`, `lit`:** 09 § 1.3 explains why each stays.
