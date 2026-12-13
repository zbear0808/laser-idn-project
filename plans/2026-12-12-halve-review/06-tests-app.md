# Halve review 06: Tests for events, subs, state, UI

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** halve-review/01 (its K4 questions decide the K4 rows here)   **Supersedes:** none   **Related findings:** consolidation-review 06 F1–F10, shrink-review 00 Phase 3 and Q13, tech-debt/09 P1/P5

## Start here

Reviewer 06, read-only, at `5ef3d8be` in `../laser-idn-worktrees/halve-review`. *Ran*: line counts (`grep -cv '^\s*$'`), a form splitter over every top-level form (`/tmp/hr06/split.py`: kind, lines, `get-raw-state`/`ui/…`/`dispatch!` counts per deftest), docstring and event-literal counts, `clj -M:callgraph dead`, and `clj -M:test-pyramid tests|leads` on CI run 49069300438's times. I ran no tests. *Read*: the files cited.

**Next is** the owner's answers to Q06-1…Q06-4, then § 3's quick wins (no decision needed).

## Summary

- **Slice today: 50,272 lines** — `events/` 21,156 (973 deftests, 5,567 `is`), `ui_test/` 18,625 (583 deftests, 2,132 `wait-for!`; `testfx.clj` 940, `fixtures.clj` 298), `state/` 3,845, `test_support/` 2,347, top level 4,299 (`subs_test.clj` 2,686, `test_runner.clj` 329, `renderer_wiring_test.clj` 306). Half is **≤ 25,136**.
- **The honest size.** These tests are already fairly tight: most event literals are one line (2,609 of 3,122), and most deftests pin one rule or one past bug by name. Cuts that keep **every guarantee** (K1–K3 without a decision) come to about **3,100 test lines (6 %)**. Test-policy decisions (Q06-1, Q06-2, Q06-4) can add **~3,200** at ★, and up to **~17,000** at their strongest options, which give up pins of past bugs. The rest is K4: feature cuts decided in slice 01 take **~8,000–9,000** of this slice's lines with them.
- **Reachable:** ★ answers everywhere + every K4 feature in § 2.4 ≈ **14,000 (28 %)**. Half needs Q06-1 (c) and Q06-2 (b), i.e. the UI suite cut to a smoke suite and handler tests cut to a per-event floor: K1–K3 ≈ 19,800, plus K4 net of what the floor already took (~5,000–8,000) ≈ **25,000–28,000 (50–56 %)**, at the cost of most regression pins (§ 4).
- **Src lines:** 0 (one K1 row touches src vars that slice 03 owns; counted there).

| Kind | Src | Test (no decision) | Test (★ decisions) | Test (strongest options) |
|---|---|---|---|---|
| K1 delete what nothing needs | 0 | ~50 | ~50 | ~50 |
| K2 same tests, less code | 0 | ~300 | ~910 (Q06-4 a) | ~910 |
| K3 fewer tests, same guarantees | 0 | ~2,760 | ~5,360 (Q06-1 b) | ~18,800 (Q06-1 c, Q06-2 b) |
| K4 feature cuts (slice 01 decides) | 01's | — | ~8,000–9,000 (§ 2.4) | ~5,000–8,000 net of the K3 overlap |

## 1. Prior reviews: still open at HEAD?

| Item | Where | State at 5ef3d8be | Evidence |
|---|---|---|---|
| cons. 06 F1 one-case deftests → tables (~480) | `events/list_handlers_test.clj:14-67`, `grid_handlers_test`, `ui_handlers_test`, … | **Open** | `list_handlers_test.clj:14,27,40,53` still four deftests |
| cons. 06 F2 curve-point rules twice (~235) | `events/effects_handlers_test.clj` (34 `curve` lines), `cue_chain_handlers_test.clj` (50) | **Open** | grep |
| cons. 06 F3 neighbour-covered tests | `list_handlers_test.clj:68`, `:205`; `ui_handlers_test.clj:47`; `ui_test/vibes_test.clj:118` | **Open** (the negative phase-offset test is gone; keep the carabiner one, verify-e) | grep |
| cons. 06 F4 UI kit round 2 | `fixtures.clj:244` `circle-cue`, `:266` `note`, `:273` `open-perform!`; `testfx.clj:146` `window-showing?` | **Mostly done**; 85 helper names still repeat across `ui_test/` files, 365 extra lines (e.g. `texts` ×4, `tooltip-text` ×6, `fire!` ×5, `open-settings!` ×4, `app-state` ×15) | splitter |
| cons. 06 F5 three isolators | `test_support/isolation.clj:30,41,53` | **Open** | grep |
| cons. 06 F6 / tech-debt/09 P5 runner copies | ~40 private `run`/`handle`/`pipeline` (e.g. `events/addons_handlers_test.clj:54`, `shows_handlers_test.clj:42-47`, `rig_handlers_test.clj:21-24`, `timeline_handlers_test.clj:32`, `:1395`) | **Open**: no file in the slice calls `test-support.pipeline/run-event` (`test_support/pipeline.clj:30`) | grep, 0 callers |
| cons. 06 F7 dead `init-state!` fixtures | — | **Done** | grep |
| cons. 06 F8 one-clip show builder | `shows_handlers_test.clj:23`, `timeline_handlers_test.clj`, `ui_test/shows_*` | **Open** (`a-show` ×2, no `test-support.shows`) | grep |
| cons. 06 F10 / shrink Q13 scan-complete test | `events/projector_handlers_test.clj:309-325` | **Open**: still passes either way | Read |
| 9 `(def base-state … (build-initial-state))` | `cue_chain_handlers_test.clj:20`, `effects_handlers_test.clj:27`, `grid_handlers_test.clj:14`, `menu_handlers_test.clj:12`, `projector_handlers_test.clj:33`, `timeline_handlers_test.clj:19`, `timing_handlers_link_test.clj:6`, `ui_handlers_test.clj:15`, `zone_groups_handlers_test.clj:16` | **Open** | grep |

## 2. Findings

### 2.1 K1: delete what nothing needs (~50 test)

- **K1-1** (Low, S) cons. 06 F3's four leftovers: `list_handlers_test.clj:68` `select-item-ctrl-shift-range-test` (pinned by `:83`'s `:ctrl-shift` case), `:205` `select-all-state-items-test` (pinned by `:192`), `ui_handlers_test.clj:47` (pinned by `:57`), `ui_test/vibes_test.clj:118` "an empty cell isn't put in" (pinned by `events/handlers/vibes_test.clj` `picker-clicks-leave-empty-cells-out-test`). −40.
- **K1-2** (Low, S) `projector_handlers_test.clj:309-325`: pin "skips it" (shrink Q13 ★) as one `is`. −10.
- `clj -M:callgraph dead` finds nothing else whose tests sit in this slice: `state/extractors.clj:71,77,83` have no callers and no tests (`state/extractors_test.clj` tests only `ex/bpm`); `history/undo-label` `state/history.clj:472` is test-only by design (78 test callers). Tests of the test-only `dmx/` tree are slice 07's.

### 2.2 K2: the same tests, less code (~300; ~910 with Q06-4)

- **K2-1** (Med, M) The ~40 private event runners (§ 1 row F6) → `test-support.pipeline/run-event` / `event-effects` (`test_support/pipeline.clj:20,30`), or one NEW `test-support.pipeline/handle [state event]` for the pure `handle` arm (the copies are `(x/handle (assoc event :state s))`, often with `:state` read out). −120. Pinned by each namespace's assertion count, unchanged.
- **K2-2** (Low, S) `isolation.clj:30-63`: one private `isolate-property!` and a 3-row table for `isolate!` `:64`. −22. Pinned by `test_support/isolation_test.clj`, `ui_test/fixtures_test.clj`.
- **K2-3** (Low, S) the 9 `base-state` defs (§ 1) → `(build-initial-state)` at the use, or one in `test-support.starter`. −15.
- **K2-4** (Low, M) the 85 repeated helper names in `ui_test/` (365 extra lines): the ones with one body (`tooltip-text`/`tooltip-of` ×11, `undo-depth` ×6 → `pipeline/undo-depth`, `open-settings!` ×4, `cell-tooltip` ×4, `open-shows!` ×3, `with-lasers!`/`with-projector!`) into `testfx`/`fixtures`; leave the ones cons. 06 § 5 kept (different roots or waits). −150.
- **K2-5** (Low, S, **Q06-4**) test namespaces' docstrings: **611 lines** across the slice's `*_test.clj` files (the shared helpers' 771 docstring lines, `test_support/`, `testfx.clj`, `fixtures.clj`, stay). Deftest names already say what each pins; many docstrings cite plans (`plan_links.clj` pins them first, rule 11). −611.

### 2.3 K3: fewer tests, same guarantees (~2,760; +2,600 with Q06-1 ★)

- **K3-1** (High, M) **One handler contract table** (NEW `test/laser_show/events/handler_contract_test.clj`). The same five checks are written by hand in every domain's test: an unknown target changes nothing (62 `:nope`/`:missing`/`:gone` literals, e.g. `projector_handlers_test.clj:112`), a bad value changes nothing (33 `"yes"`/`##NaN`, `:111`, `:130`), a setter sets and never toggles (`:110`, `:129`), its undo label (132 `undo-label`/`:history/description` lines in `events/`, e.g. `timeline_handlers_test.clj:93,95`), and the show lock's set (`timeline_handlers_test.clj:119`), plus per-domain "unknown event returns {}" (`zone_groups_handlers_test.clj:176`, `modulator_handlers_test.clj:496`; cons. 06 § 5 kept them "until such a table exists"), and ten "X is not undoable" deftests (`history_handlers_test.clj:120,126,140,160,169,752,759,787,797,965`). One table row per setter event runs all of them:
  ```clojure
  {:event {:event/type :projectors/set-tag :projector-id :proj-1 :tag :graphics :on? true}
   :state ::one-projector, :missing {:projector-id :nope}, :bad {:on? "yes"}
   :label "Change Tags", :undo? true, :locked? false}
  ```
  Reuse: `routing_contract_test.clj:44-56` already reads every sent `:event/type` from `src/`, so the table can fail when a routed setter has no row. Saves ~1,100 hand-written assertions' lines for a ~300-line table: **−800** (*estimate*, from the counts above). Pinned by: the table; a planted bug (a setter that toggles) must go red.
- **K3-2** (Med, M) cons. 06 F1 (still open), widened from 11 files to all of `events/` and `state/`: deftests that differ in one value become a `doseq` table. F1 measured −480 on 11 files; the other 70 files show the same shape at a lower rate. **−1,000** (*estimate*; measure per file, assertion count M unchanged or up).
- **K3-3** (Med, S) cons. 06 F2: curve-point rules once with a `:domain` column. −235.
- **K3-4** (Med, S) `state/persistent_test.clj`: 13 "X survives save and load" / "round-trips" deftests (`:192,210,305,331,427,492,649,673,692,728,967,1029`; `:542` is safety, kept) → one round trip of a document that fills every path of `persistent-state-mapping` (`src/laser_show/state/persistent.clj:55`), plus the rows that check a shape (recorded show `:349,:371`). Since nothing old must load (AGENTS.md § No Users Yet), equality on every mapped path is the whole guarantee. −250.
- **K3-5** (Low, M) `subs_test.clj`: the five "ignores unrelated changes" deftests (`:114,554,813,2037,2549`) and the 49 `identical?` checks become one table `[sub args write]` → `identical?`; the larger example tests (`:67`, `:2291` 87 lines, `:1428`) become row tables. −400 (*estimate*). Subs stay fine-grained (brief).
- **K3-6** (High, L, **Q06-1**) **UI tests pin wiring; outcomes live in handler tests.** The splitter puts 129 UI deftests (2,557 lines) as click → app-state with no UI read, 75 (1,829) as dispatch → state, and 119 (1,816) as render-only with no click. E.g. `ui_test/timeline_editor_test.clj:161` (zoom buttons), `:186` (snap toggle), `:94` (add track / add content / loop) each click and read one state path that `events/timeline_handlers_test.clj` already pins. Proposal: one wiring table per view, rows `[selector gesture expected-event]`, checked either in TestFX (`fixtures/record-dispatches!` `ui_test/fixtures.clj:258` records what a click sends) or on the description (`test_support/desc.clj`: `:on-action` is an event map, data, so a desc test reads it without a toolkit). Keep whole: `^:os-specific` (108), drag and drop, focus and keys, the lifecycle tests (`app_lifecycle_test.clj`), one-undo-step-per-gesture tests (58 `undo-label` in `ui_test/`), stale-closure and re-render regressions (`modulator_editor_test.clj:598`, `:647`). **−3,000 UI, +~400 rows ≈ −2,600 net** (*estimate*; part of the rows land in `test/laser_show/views/`, slice 02's).
- **K3-7** (High, L, **Q06-2 b only**) a per-event floor for handler tests: 434 event types are tested in `events/` (49 lines each today); one table of ~4–5 rows per type plus the pipeline, history, file and lock tests (`core_test`, `menu_file_handlers_test`, `history_handlers_test`, `show_lock_test` kept as they are) ≈ 12,000 lines. **−7,000** beyond K3-1/K3-2. Loses the tests named for a past bug whose rule isn't one row (e.g. `projector_handlers_test.clj:1393` late keyframe writes, `menu_file_handlers_test` `chooser-open-rechecks-a-document-changed-while-choosing-test`).

### 2.4 K4: what feature cuts take from this slice (slice 01's questions decide)

Direct files only; mentions in shared files (e.g. 74 show-lock lines in `projector_handlers_test.clj`, 57 in `subs_test.clj`) come on top, roughly +10–15 %.

| Feature | Files in this slice | Lines |
|---|---|---|
| Performance recording, takes | `events/recording_handlers_test`, `ui_test/timeline_record_test`, `takes_test` | 1,240 |
| Step grid | `events/step_grid_handlers_test`, `ui_test/step_grid_test` | 1,285 |
| Vibe mode | `events/handlers/vibes_test`, `ui_test/vibes_test`, `test_support/vibe_starter` | 1,472 |
| Zone patterns / pattern pads | `events/zone_patterns_handlers_test`, `ui_test/zone_patterns_test` | 856 |
| Modulator editor | `events/modulator_handlers_test`, `ui_test/modulator_editor_test` | 1,224 |
| Keyframes + timeline automation | `events/keyframe_handlers_test`, `ui_test/timeline_automation_test` | 829 |
| Pro DJ Link | `events/djlink_handlers_test`, `ui_test/shows_cdj_views_test`, `djlink_settings_test` | 501 |
| rekordbox import | `events/rekordbox_import_handlers_test`, `ui_test/rekordbox_import_test`, `rekordbox_import_subs_test` | 466 |
| Add-ons | `events/addons_handlers_test`, `ui_test/addons_settings_test` | 386 |
| ILDA import/export | `events/ilda_handlers_test`, `ui_test/ilda_export_test`, `test_support/ilda`, `persistent_test.clj:1029-1090` | ~410 |
| Timecode (LTC/MTC) + MIDI clock | `events/timecode_handlers_test`, `ui_test/timecode_settings_test`, `midi_clock_settings_test`, `test_support/ltc` | 314 |
| Ableton Link | `events/timing_handlers_link_test` | 156 |
| Show lock (*safety tier*, owner only) | `events/show_lock_test`, `ui_test/show_lock.clj` | 901 |

Larger areas that are core rather than cuttable (timeline 2,995; rig files and setup 3,075; triggers 1,985; controllers 1,904; history 1,788; shows 1,601) shrink only through K3.

## 3. Proposed work

**Quick wins (S, one commit each, `clj -M:mac-arm:test -n <ns>` before/after, M unchanged or up):**
1. K1-1, K1-2 (with shrink Q13 ★), K2-2, K2-3. ~90.
2. K3-3 curve points. ~235.
3. K3-4 persistent round trip (run `laser-show.state.persistent-test`, `laser-show.services.open-sweep-test`). ~250.

**Medium (M):**
4. K2-1 runners onto `test-support.pipeline` (with tech-debt/09 P1/P5; one lane per handler file group). ~120.
5. K3-1 the contract table, then delete the per-file copies it covers, file by file (skip `history_handlers_test.clj:815,839,902` and every hunk naming safety: `Safety-reviewed:` trailer needed, `.github/workflows/commit-trailers.yml`). ~800.
6. K3-2 tables, smallest file first (cons. 06 § 3 order). ~1,000.
7. K3-5 subs tables. ~400.
8. K2-4 UI helpers into `testfx`/`fixtures`; run each caller's UI namespace headless. ~150.

**Larger / owner decides:**
9. K3-6 wiring tables per view (Q06-1), view by view; the desc rows with slice 02. ~2,600.
10. K2-5 test ns docstrings (Q06-4), after `plan_links.clj` pins any plan link. ~611.
11. K3-7 per-event floor (Q06-2 b). ~7,000.

Risk: K3-1/K3-6 change where a guarantee lives; each deletion names the row that pins it, and one planted bug per table goes red before the old tests go.

## 4. Questions for the owner

- **Q06-1. What a TestFX test is for.** Today most UI tests click a control and then check the app state, which the handler tests check again; AGENTS.md asks for a TestFX test per interaction. (a) Keep as is (0). (b) ★ A UI test pins the wiring: one row per control in a per-view table (click → the event it sends), plus whole tests for OS behaviour, drag and drop, focus and keys, one undo step per gesture and the re-render regressions; the outcome lives in the handler test (−2,600). ★ because the rows still catch a control that sends the wrong event or none, and the handler tests already hold the outcomes. (c) A smoke suite: every window and dialog opens, plus the 108 `^:os-specific` tests (−9,000; loses most of the stale-closure and re-render pins, which only show end to end). Blocks K3-6; (c) is needed for half.
- **Q06-2. How deep a handler test goes.** (a) ★ Every rule keeps its test, written as the contract table (K3-1) and row tables (K3-2) (−1,800). ★ because each past bug keeps its pin. (b) A floor of ~4–5 rows per event type; tests named for a past bug go unless a row covers them (a further −7,000). Blocks K3-7; (b) is needed for half.
- **Q06-3. Feature cuts' tests.** Decided by slice 01's K4 questions; § 2.4 gives this slice's lines per feature (~8,000–9,000 if all go). No separate answer needed.
- **Q06-4. Docstrings on test namespaces.** A test file's ns docstring says what the file covers; deftest names say it too. (a) ★ Delete them in `*_test.clj` files, keep them on the shared helpers (`test_support/`, `testfx`, `fixtures`) (−611). ★ because nothing reads them and they drift. (b) Keep them.

Reply all ★, or name the ids you'd change.

## 5. Order and dependencies

- **Slice 01** decides § 2.4; do K3-1/K3-2 on a file only after its feature's K4 answer (no point tabling tests that go).
- **Slice 02** owns `test/laser_show/views/`, where K3-6's desc rows land, and `test_support/desc.clj`'s users there.
- **Slice 03:** if `state/persistent.clj` becomes a generic reader/writer (No Users Yet), K3-4 grows: most of `persistent_test.clj`'s 994 lines go with it. `state/extractors.clj:71,77,83` dead vars are 03's.
- **Slice 07** holds the domain tests that K3-1's rows must not copy (pure fns tested there; e.g. `test/laser_show/vibes/` for `subs_test` vibe rows).
- **tech-debt/09 P1/P5** own the runner list (K2-1); tech-debt/10 owns `show_lock_test.clj` (kept whole here).
- Safety: `history_handlers_test.clj:815,839,902`, `ui_test/safety_editor_test.clj`, `events/safety_guard_test.clj`, `persistent_test.clj:542,597` and the safety hunks of `projector_handlers_test.clj` are out of every cut above.

## 6. Rejected (looked at, kept)

- **Replacing `ui_test/testfx.clj` (1,045 lines, 96 fns) with cljfx.plorer** (`deps.edn:99`, dev alias): plorer synthesises events (`cljfx/plorer.clj` `mouse-click!`, `key-tap!`), so the OS-specific tests (clipboard, drag and drop, focus) still need the robot; maybe −300 for the rest. *Speculative*, not counted.
- **`test_runner.clj` (329) onto cognitect test-runner** (already in `deps.edn:194`): the shard, log split, `Machine:` line and times TSV are what CI and the gate read; slice 08's call.
- **`comments_test` + `test_support/source_comments.clj`**: `:strip-comments` (`deps.edn:262`) runs the same namespace.
- **Walk tests** (`events/trigger_walk_test.clj`, `state/history_walk_test.clj`): they're the property layer the example tests could lean on; kept, and they don't replace the examples' exact values.
- **`renderer_wiring_test.clj`, `app_startup_test.clj`, `ui_test/app_lifecycle_test.clj`**: wiring and lifecycle only a mounted app shows.

## Verification (2026-12-12)

- K3-1: **overstated**, ~−50…−150 net (50 unknown-id uses, 39 bad-value with 10 assertion lines; count-built undo labels don't fit a row).
- K3-6: **partly refuted**: 11 click→state tests (190 lines) and 12 dispatch→state (347) have no UI read, not 129 / 75; 6 of 10 sampled pin what only the mounted UI shows; cljfx event maps bypass `record-dispatches!`. A few hundred lines.
- K3-7: 434 events and ~49 lines each **confirmed**; saving ≤ −5k, and 46 tests (1,230 lines) touch safety.
- K3-4: **overstated**, ~−80…−120 (the 12 tests are 202 lines; 4 pin more than equality). All from `verify-c.md`.
