# subs.clj: the split by domain, and the subscriptions that read too much

**Status:** In progress (2026-12-12): P1 and P2's pin built on `tech-debt/11-p1` (`0f34d462`, `73a7b632`); P2 built outside this plan (`3c52f52c`, `5c82a39b`, `e2627d0a`); P3 open   **Last verified against:** `d8ee4e02` (P1 and P2 sections; P3's at `70b87435`)
**Depends on:** none   **Supersedes:** none   **Related findings:** V9; T6 (part); 02 § "Subscriptions: checked, nothing new" (`plans/2026-12-03-improvement-review/02-events-state.md:228-232`); 01 lead 3 (`01-views-ui.md:166`); item 3.10's 05 QW5 and 02 Q6 (left to them); `plans/2026-11-25-manual-checks.md:166`; cljfx-reactivity 35–37 and follow-up N9 (`git show 385b6bac:plans/2026-11-23-cljfx-reactivity/37-derived-input-costs.md`)

## Start here

- **(1) Split `subs.clj` by domain now?** No: the split is **Future** (decision 1). It would change 59 view namespaces, 9 test namespaces and six plans in flight that write new subscriptions into the file. Its main benefit, fewer merge conflicts, isn't there: 85 commits touched the file in two weeks, and no merge recorded a conflict in it (§ 1.2). The matching split of `subs_test.clj` (T6) goes with it. § 9 says what a later split needs.
- **(2) Breadth.** The reactivity plans 33–37 and two reviews already narrowed the hot paths, and plan 36 measured no view body for an unrelated write on every tab it measured. The audit (§ 1.3) finds three things worth doing, one phase each:
  - **P1** pins with counts what the always-mounted chrome (toolbar, tab bar, status bar) runs for the writes a show makes and for those set-up makes. Tests only.
  - **P2** ~~deletes 23 subscriptions that nothing reads (184 lines)~~. Built by the consolidation review and the deslop passes (`3c52f52c`, `5c82a39b`, `e2627d0a`), which skipped one step: the pin `rig-test/output-key-covers-drivers-test`, which this plan's lane adds.
  - **P3** stops the Perform tab's cache working set from growing with the show library: today it holds 5 entries per show (W10).
  - Everything else in § 1.3 stays, each with its reason. Decision 2 covers the vibe lint's two set-up triggers (W1, W2).
- **Tier 1** (planning guide § How much plan): no phase touches a tier-2 path (items 1–5: saved files, wire formats, outside APIs, the lifecycle, safety), and P3 is more than tier 0's one-handler fix. P1 and P2 are tier 0 on their own. No phase comes near the safety stage (AGENTS.md § Safety Stage): `rig-cards` keeps reading `safety/normalize` (:1961) for its thumbnail, as it does now. No frame path changes, so no contact sheet is needed.
- **Next is** P3 (P1 and P2's pin are built: § As built). Read § 1.1 first, then `test/laser_show/views/whole_map_reads_test.clj` and `test/laser_show/views/harness.clj`, which P1 and P3 copy. P3's sections were last checked at `70b87435`, and the subscriptions it names have moved since (`show-zone-refs` and `zones-in-use` are gone, the cache is no longer an LRU): refresh them before building it.

## 1. Current behaviour

### 1.1 How a subscription runs again (cljfx 1.10.6, `deps.edn:13`; *Read* in the jar)
- `sub-ctx` caches by `[f & args]`, compared by value (`cljfx/context.clj:106-107`). On a new generation, an entry is reused when each dependency's value is `=` to the stored one. Otherwise its body runs (`sub-from-dirty`, `:91-99`).
- A `sub-val` is an entry that depends on the whole context (`:129-138`). It is recomputed on every commit that a mounted reader asks about, and its reader runs again only if its value changed.
- A function component is `(sub-ctx context call-context-fn desc)` (`cljfx/lifecycle.clj:525-530`). Its body runs again only when a subscription it read changes value.
- So a wide read costs in one of two ways. A `sub-ctx` whose `sub-val` takes a whole domain runs its body on every write to that domain. A subscription whose *value* holds a whole domain passes every such write on to its readers.
- Only the active tab's content is mounted (`views/root.clj:68-82`). The title bar, toolbar, tab bar and status bar always are (`:227-232`).

### 1.2 The file (*Read*: wc, grep, git log; *Ran* where marked)
- `subs.clj` has 3,245 lines: 231 public and 76 private fns under about 30 section comments. At `d8ee4e02`: 2,473 lines, 177 public and 93 private fns; 62 view namespaces require it, with 305 `fx/sub-ctx … subs/` calls; `subs_test.clj` has 2,839 lines and 93 deftests.
  - 59 view namespaces require it as `subs`, with 325 `fx/sub-ctx … subs/` calls between them.
  - 9 test and dev namespaces reference it 477 times.
  - `subs_test.clj` has 3,366 lines and 98 deftests.
- Since 2026-11-20, 85 commits touched `subs.clj` and 71 touched `subs_test.clj`. The repo had 181 merges since 2026-11-01. Of those whose message kept git's conflict list, none names either file.
- These plans write into it now or next:
  - performance-recording: `q2` and `build` (`subs.clj:280-283`, `0e7fea4a`), and its R1 and P1, which add `recording-status`, `armed-tracks` and `automation-overridden?` (`02-record.md:226`, `04-replay-and-automation.md:136-151`).
  - The five UX plans on `ux-review/analysis`, each of which adds subscriptions: honest-status cites the file 22 times and adds seven; safe-by-default cites it 8 times, dark-means-dark 10, controls-map 8, audition 6.
- kondo on `subs.clj` with `--fail-level warning`: 0 errors, 0 warnings (*Ran*). The counting harness runs in the unit runner: `clj -M:mac-arm:test -n laser-show.views.whole-map-reads-test` gave 1 test, 4 assertions, 0 failures (*Ran*).

### 1.3 The audit (`subs.clj` lines; every row *Read*; times *unverified*)

| # | Subscription | What it reads, and what runs it again | Readers | Narrower dependency · verdict |
|---|---|---|---|---|
| W1 | `audience-rig-inputs` :2430 → `vibe-audience-routing` :2447 → `lint-world` :2756 → `vibe-lint` :2779 (at `d8ee4e02`: :1821, :1833, :2068, :2080) | Keeps all of `:projectors`, `:virtual-projectors` and `:rig` in its value. So every projector write runs the whole `library/lint` (`vibes/library.clj:693-720`, which works out a routing for each zone stage, `routing/zone_patterns.clj:301-304`). Such writes include each step of a safety-zone drag (`views/components/safety_editor.clj:326-335`) and a fit, driver, host or name edit (`events/handlers/projector.clj:507-607`). The lint's value stays equal, so no view runs | `root/tab-bar` on every tab, via `vibes-tab-label` :2972 (`root.clj:103-104`; at `d8ee4e02` :2252 and `root.clj:84-87`); the Vibes tab's rows and checklist (`views/tabs/vibes.clj:323`, `:40`); the picker's cells (`vibe_picker.clj:101`, `:119`) and the pads (`vibe_pads.clj:64-65`) while mounted | The keys the rig and audience rules read: `fold-projector-keys` (:1648) plus `:tags`. **Leave** (decision 2): audience gating is tier 2 (planning guide, tier 2 item 5), its indicators must agree with the full state, and P1 pins the count |
| W2 | `vibe-owned-chains` :2741 (at `d8ee4e02` :2060), inside `lint-world` | Each named cell's whole chain, including its presets' parameters. Each value of a parameter drag (`parameter_controls.clj:143-159`) in a cell that a vibe names runs the lint | as W1 | Per-cell lint parts, which would be a second linter. **Leave** (decision 2; reactivity 37 § 9) |
| W3 | `low-fps-projectors` :615, `connection-status` :663, `key-cue-warning` :643 (at `d8ee4e02` :620, :730, :646) | All of `:projectors`, for the names only; any projector write runs them | `toolbar.clj:266`, `:284`; `status_bar.clj:219` (at `d8ee4e02` `toolbar.clj:243`, `:252`; `views/status_bar.clj:211`); `tabs/perform.clj:166`; `load_warning.clj:150`; `grid_cell.clj:304` | `{id name}`. **Leave**: the first two run again on every `:output/status` anyway (at most every 250 ms, `backend/output_runtime.clj:34`, `:348-358`), and the work is a few strings |
| W4 | `ref-reach` :1274, `target-groups` :1307, `each-laser-lanes` :1346, `rig-matrix` :1964, `rig-settings` :1972, `group-members` :2007, `vibe-tap-hints` :2806 | All of `:projectors`; any projector write runs them. Their values stay equal unless a key the groups read changes | `preview.clj:393`, `:479`; `tabs/zones.clj:77`, `:241`; `rig_strip.clj:560`; `zone_maps_panel.clj:225`; `custom_param_renderers.clj:521`; `keyframe_modulator_panel.clj:414`; the Vibes tab | W1's keys. **Leave**: each is one pass over the projectors. Only `rig-matrix` and `rig-settings` are mounted where projector writes come from (the Projectors tab) |
| W5 | `pattern-world` :1636 | Keeps five whole domains in its value, `[:zone-map]` among them, so a map switch re-renders an open pattern window | `zone_pattern_editor.clj:409-415` (works out the lane and the warnings in its body); `step-grid` :1872 (`step_grid_editor.clj:57`) | **Leave**: the warnings name the map in use (`zone_patterns.clj:301-304`, `:343-344`), and reactivity 37 kept this read |
| W6 | `show-rows` :3002, `show-timecode-problem` :3077 | Any show edit works out the whole library again: two `model/effective-length` calls (`timeline/model.clj:497`) per show (`timeline/shows.clj:330-356`). Each visible row that doesn't follow MTC also works out the `tc-range` of every show that does (`shows.clj:152-181`) | `show_table.clj:650`, `:390`; `visual_editors/timeline/inspector.clj:270` | Each show's own row and range. **Leave**: edits are user-paced (`timeline_editor.clj:400-407`). Per-show subscriptions would add cache entries for each show (W10), and one library-wide ranges subscription is slower for a library that follows MTC throughout (§ 9) |
| W7 | `frame-stats` :886, `link-status` :2191, `djlink-status` :2206, `show-row-status` :3064 | A whole backend map, or all the intents; any status write runs them | `status_bar.clj:136`; `toolbar.clj:206-215` (uses six of the Link map's keys); Settings; `show_table.clj:358` | **Leave**: these are lookups, and their values are either used or stay equal |
| W8 | `preview-grid-layout`, `-cells`, `preview-show-labels?` :898-918; `projector-effect-ui-state` :1148; `list-ui-state` :1175; `active-projector-id` to `projector-scanning?` :939-966; `dialog-open?`, `dialog-data` :734-748 | A whole domain (`:config`, `:ui`, `:list-ui`, `:projector-ui`, the dialogs), then one lookup | the preview, the Projectors tab, lists, dialogs | `get-in`. **Leave**: their values stay equal, and reviews 01 and 02 checked them |
| W9 | `vibe-meter`, `vibe-reactions`, `checklist-world`, `effect-ref-inputs`, `vibe-fader-actions` | A whole grid | Perform, the Vibes tab, the rig report | **Decided** (`manual-checks.md:166`). The sixth on that list, `zone-group-usage` :1284, has had no reader since `23639b85`. P2 deletes it (decision 4) |
| W10 | `zones-in-use` :1419, `zone-patterns-in-use?` :1708 (via `zone-map-pads-shown?` :1726), `ref-usage` :1554 | Too fine rather than too wide: they make one subscription per library show (`show-zone-refs` :1401, `show-has-zone-patterns?` :1703, `show-draw-refs` :1533, each with `show-cue` :263 and its `sub-val`). Perform's pad rows (`perform.clj:205-206`) hold 3 to 5 cache entries per show, 5 when nothing has a zone pattern | `zone_map_pads.clj:304`, `:324`; `pattern_pads.clj:237`, `:259`; `target_control.clj:211`; `zone_maps_panel.clj:66`, `:257`; `tabs/zones.clj:339` | One subscription over the library each. **P3** (decision 3). Perform's starter working set is 296 entries (`state/core.clj:66-67`). At 5 entries per show, the 4,096-entry cache fills at about 760 shows, and the 2× headroom rule breaks at about 350. Past 4,096 entries every render evicts, and views run again as they would on a cache that is too small |

- **`sub-val`s that do derived work.** A `sub-val` runs on every commit while a mounted reader asks for it (`context.clj:129-138`). These do more than one lookup:
  - `first-chased-show` (:3170) filters and sorts the playback keys;
  - `show-play-state` (:3161), `fold-map-id` (:1654, `zone_maps.clj:98-112`), `fader-cells` (:2910) and `learn-all-attempt` (:2848);
  - `input/cell-behavior` (`events/handlers/input.clj:364-380`) scans the trigger map while the trigger editor is open;
  - the `library` and `rotation` lookups (`vibes/library.clj:48-56`, `:261-266`; `vibes/rotation.clj:25-43`).

  Each reads small maps. **Leave.**
- **Arguments that defeat memoization: none.** Every `sub-ctx` argument in views and subs is plain data (`[col row]`, keywords, `{:type :vibe :role role}`, `[:cue-chain col row]`, `(:zones params)`), equal from one render to the next. Nothing in `src/` subscribes with an anonymous, partial or composed function (grep).
- **View bodies that read too much** (in tech-debt/12's files; noted, not planned here). Each costs little:
  - `output-health` reads all of `streaming-status` (`status_bar.clj:219-220`), so it re-renders on a publish that changed only a laser's `:load`.
  - Every visible ▶ cell reads all of `show-row-status` (`show_table.clj:358`).
  - `lasers-in-order` sorts the lasers on every commit while the rig report is open (`rig_report.clj:112-116`).
  - `effect-lines` reads all of `:zone-maps` (`grid_cell.clj:446`).
- **Dead (P2, built).** At `70b87435`, 23 public subscriptions had no reader in `src/`. `3c52f52c` deleted 14 and the four extractors they freed, renamed the test to `zone-groups-tab-counts-derived-refs-test` and dropped `zone-group-usage` from `manual-checks.md`; `5c82a39b` and `e2627d0a` deleted the rest, with the three trigger subscriptions left to 05 QW5. `clj -M:callgraph dead` finds no dead or test-only `laser-show.subs` var (status-e, at `e842569c`). The list as it was:
  - `project-file` :126, `preview-config` :174, `zone-groups-by-id` :303
  - `enabled-projector-services` :969, `expanded-discovered-devices` :977, `projector-zone-groups` :1214
  - `zone-groups-list` :1226, `zone-group` :1236, `selected-zone-group` :1253, `projectors-in-zone-group` :1260, `virtual-projectors-in-zone-group` :1267, `zone-group-usage` :1284, `zone-map-state` :1336
  - `midi-enabled?` :2039, `midi-available-devices` :2051, `midi-channel-filter` :2057, `osc-enabled?` :2081, `osc-server-running?` :2087, `osc-port` :2093, `osc-address-mappings` :2099
  - `link-connected?` :2173, `link-bpm` :2185, `show-list-rows` :2988

  `trigger-definitions`, `trigger-runtime` and `active-trigger-count` (:2154-2167) are left to 05 QW5.

## 2. Root cause
- **The split.** The cost sits in the callers and in the plans in flight. The benefit is navigation, and the section comments already give that. Git merges parallel edits to different sections of one file cleanly, so the file's size hasn't cost conflicts.
- **Breadth.** The reactivity plans narrowed what runs while a show plays, and plan 36 sized the cache on the starter show. What is left has three sources:
  - set-up writes reach selectors whose inputs hold a whole domain (W1, W2, W4), mostly on purpose;
  - N9's rule of one subscription per item suits the grid, which bounds the count, but it was applied to shows too, and nothing bounds the library (W10);
  - some subscriptions outlived the views that read them (the 23).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `views.harness` `mounted`, `each-render`, `unrelated` (`test/laser_show/views/harness.clj:80-103`); its cache read (`:152-160`) | P1 and P3 mount the views and count bodies and cache entries |
| The counting `with-redefs-fn` (`whole_map_reads_test.clj:46-57`); `runs-per-edit` (`subs_test.clj:2343-2358`) | P1's selector counts |
| `reference-zones-in-use`, `reference-ref-usage`, `named-everywhere` (`subs_test.clj:2360-2410`) | P3's oracle, extended with the library's shows |
| `refs/cue-refs` (`routing/refs.clj:290`), `targets/cue-refs` (`routing/targets.clj:322`), `targets/zone-ref?` (`:73`), as `show-zone-refs` and `show-draw-refs` call them (:1401-1407, :1533-1540) | P3's library subscriptions call the same functions over every show, so no rule is copied |
| kondo `:unresolved-var :error` (`.clj-kondo/config.edn:5`); `laser-show.docs-test` | P2's check that nothing still calls a deleted subscription |
| `laser-show.test-support.walk/shrink` (`test/laser_show/test_support/walk.clj:34`) | P3's seeded walk |

## 4. Changes per namespace

**P1 · `tech-debt/11-p1` · tier 0 · S · built (`0f34d462`).** No change to `src/`.
- `laser-show.views.chrome-reads-test` (**NEW**, `test/laser_show/views/chrome_reads_test.clj`): `chrome-show` (fixture), and two deftests (§ 8).
  - It mounts `toolbar/toolbar` (`toolbar.clj:285`), `root/tab-bar` (private, `root.clj:84`, through its var) and `status-bar/status-bar` (`views/status_bar.clj:242`), and counts `#'subs/vibe-lint` (:2080), `connection-status` (:730), `low-fps-projectors` (:620), `playing-cues` (:429) and `vibes-tab-label` (:2252).
  - A new namespace rather than more steps in `whole-map-reads-test`, because that one is about Perform's rows.

**P2 · built (`3c52f52c`, `5c82a39b`, `e2627d0a`) · tier 0 · S.** ~~Every other subscription keeps its value.~~ § 8's pin is built too (`73a7b632`).
- ~~`laser-show.subs` (`subs.clj`): delete the 23 subscriptions in § 1.3.~~ Done.
- ~~`laser-show.state.extractors`: delete the four fns that only those subscriptions call: `preview-config` (:84-85), `link-connected?` (:170-176), `link-bpm` (:185-186) and `project-file` (:195-196).~~ Done in `3c52f52c`.
- ~~Tests (§ 8). Then drop `zone-group-usage` from `plans/2026-11-25-manual-checks.md:166` (decision 4).~~ Done in `3c52f52c`, except § 8's pin.

**P3 · `tech-debt/11-library-reads` · tier 1 · S.** `zones-in-use`, `zone-patterns-in-use?`, `zone-map-pads-shown?`, `map-zones`, `ref-usage` and `map-warnings` keep their values. The walk in § 8 pins that, and goes in first.
- `laser-show.subs`:
  - **NEW** private `library-zone-refs [context]`: every zone that a library show names, as a set.
  - **NEW** private `library-has-zone-patterns? [context]`: whether any library show has a zone pattern.
  - Both read `(fx/sub-val context get-in [:chains :shows])` and call `refs/cue-refs` and `targets/zone-ref?` as before.
  - `zones-in-use` (:1419) and `zone-patterns-in-use?` (:1708) read the two new subscriptions. `show-ref-sets` (:1549) maps `targets/cue-refs` over the library's shows itself.
  - Delete `show-ids` (:257), `show-zone-refs` (:1401), `show-draw-refs` (:1533) and `show-has-zone-patterns?` (:1703).
  - The docstrings at :1419-1428, :1549-1550 and :1708-1713 say that the library is read whole, and why: nothing bounds it.

## 5. State placement
No key is new or changed. Every **NEW** value is derived and lives in the cljfx context cache (`state/core.clj:61-74`). Nothing writes it, and it enters neither undo nor dirty tracking.

## 6. Events and effects
None are added or changed. P1 replays writes as their dispatchers make them:
- `:show-clock/status` (`services/show_clock.clj:172-194`), through `events.handlers/handle-event`, which writes `show-time/status-paths` (`animation/show_time.clj:104-110`): the MTC, the cue warnings and the overridden automation. The beat and the frame stats no longer go through app state (`status_bar.clj:155-166` draws the frame times from the show clock's newest tick);
- `:output/status` (`output_runtime.clj:330-339`, handled at `events/handlers/connection.clj:24-26`, written by `:output/write-status`, `events/core.clj:690-692`, at `[:backend :streaming :status]`);
- a `:projectors/drag-safety` step (`safety_editor.clj:106`, `projector.clj:618`), as the write it ends in: `[:projectors :p1 :safety :limit]`;
- a slider step (`parameter_controls.clj:163-181`), as the write it ends in: a preset parameter of cue [0 0].

## 7. Data examples and invariants

**P1.** The fixture is the starter cue chains, vibes and effects (`whole_map_reads_test.clj:29-35`). It adds two enabled projectors with safety zones, `[:backend :streaming :running?] true`, a status in which both stream and a show clock status. Nothing plays. Each step changes the state left by the step before:

| Step (a fn of the state) | lint | connection | low-fps | playing-cues | tab label | view bodies |
|---|---|---|---|---|---|---|
| `h/unrelated` | 0 | 0 | 0 | 0 | 0 | 0 |
| `:show-clock/status` with new MTC text | 0 | 0 | 0 | 0 | 0 | not asserted |
| `[:backend :streaming :status :projectors :p1 :fps]` 59.8 → 60.1 | 0 | 1 | 1 | 0 | 0 | not asserted |
| `[:projectors :p1 :safety]` with its `:limit` moved | 1 | 1 | 1 | 0 | 0 | 0 |
| a preset parameter of a cue that a starter vibe names (`library/slot-cells`, `vibes/library.clj:197`) | 1 | 0 | 0 | 0 | 0 | 0 |

The two 1s in the lint column are W1 and W2, kept by decision 2. Steps 2 and 3 assert no view counts, so tech-debt/12 can split the toolbar without touching this test.

**P3.** An example, with `[:chains :shows]` holding:

```clojure
{#uuid "…aa" {:editor-type :timeline :tracks [{:id "t1" :type :track :target :zone/k}]
              :items [{:type :preset :id "c1" :preset-id :circle :track-id "t1" :timeline/start 0.0 :timeline/duration 4.0}]}
 #uuid "…bb" {:editor-type :timeline :target :zone/c
              :zone-patterns [{:effect-id :zone-pattern :enabled? true :params {:zones [:zone/a :zone/d]}}]}}
```

| Input | Before P3 | After P3 |
|---|---|---|
| `zones-in-use` | the shows' part is `#{:zone/k :zone/c :zone/a :zone/d}`, merged with the cues', cells' and defaults' | the same vector |
| A clip of `…aa` moved | `show-zone-refs …aa` runs; `zones-in-use` doesn't | `library-zone-refs` walks both shows; `zones-in-use` doesn't run (equal) |
| A show added that names `:zone/m` | its parts run, then `zones-in-use` | `library-zone-refs` runs, then `zones-in-use` |
| A cue's parameter | `cue-zone-refs` (:1392) for that cell | the same: the cue parts are unchanged |
| Pad rows, 400 shows, no zone pattern anywhere | about 2,000 more cache entries than with no shows | at most 4 more |

Invariants:
1. For every state, the six selectors in § 4 P3 equal the oracle: the grid rule plus `refs/cue-refs` of every library show, and for `ref-usage`, `zone-maps/usage` (`zone_maps.clj:347-365`) with the shows' ref sets.
2. A cell edit runs no library subscription.
3. Perform's working set doesn't depend on the number of shows.

**P2.** Built. ~~No caller is left (kondo's `:unresolved-var` is an error). Every other subscription returns what it did.~~

## 8. Tests

**P1** (built, `0f34d462`): `clj -M:mac-arm:test -n laser-show.views.chrome-reads-test`
- **NEW** `laser-show.views.chrome-reads-test/show-time-writes-leave-the-lint-alone-test`: fixture `chrome-show`, mounted with `h/each-render` on `state/cache-factory`; steps 1–3 of § 7.
- **NEW** `…/set-up-writes-rerun-the-lint-test`: the same fixture; steps 4–5.
- Kept: `laser-show.views.whole-map-reads-test`.

**P2.** **NEW** `laser-show.routing.rig-test/output-key-covers-drivers-test`, which passes on the old code. `3c52f52c` deleted `subs-test/enabled-outputs-cover-drivers-test` with nothing in its place, and `rig/output-key` (`routing/rig.clj:178-185`; callers `subs.clj:1449`, `:1454` and `projector.clj:211`) has no direct test. It checks `rig/output-key` on the projectors of `driver-rig` (`subs_test.clj:2259-2269`), plus an IDN projector with no service and one with no host, and a device id of another driver. The rest of P2's tests were done in `3c52f52c`:
- ~~delete `laser-show.subs-test/zone-group-usage-counts-cues-test` (:1079), `enabled-outputs-cover-drivers-test` (:2817) and `show-list-rows-test` (:3019);~~
- ~~rename `zone-group-usage-counts-derived-refs-test` (:1862) to `zone-groups-tab-counts-derived-refs-test`, keeping its tab-list and group-members blocks.~~

Kept green: `laser-show.routing.rig-test`, kondo on `src test`, as CI runs it.

**P3.** First, **NEW** `laser-show.subs-test/library-zone-parts-match-the-whole-rule-test`, a seeded walk that passes on the old code:
- Fixture: `named-everywhere` with six library shows. Each step adds or deletes a show, sets a track's, an item's or the show's own `:target`, switches a zone pattern on or off, or moves a clip.
- After each step, on the next context: `zones-in-use`, `zone-patterns-in-use?` and `ref-usage` for `[:all :graphics :zone/a :zone/k]` equal **NEW** private `reference-zones-in-use-with-shows` and `reference-ref-usage-with-shows`, written beside `subs_test.clj:2360-2385`.
- The default seed is fixed. `LIBRARY_SUBS_FUZZ_SEED` runs one seed and `LIBRARY_SUBS_FUZZ_SEEDS` runs seeds 1 to n. A failure prints its seed and its steps, shrunk. Run a 200-seed sweep by hand before merging.

Then **NEW** `laser-show.views.library-working-set-test/perform-pads-hold-no-entry-per-show-test`, which fails first:
- It mounts `zone-map-pads/map-pad-row` (`zone_map_pads.clj:318`) and `pattern-pads/pattern-pad-row` (`pattern_pads.clj:253`) with `h/mounted` on `state/cache-factory`. The state has no zone pattern in any cue, cell or show; it is mounted once with no library shows and once with 400.
- Assert: the cache's entry count after one render differs by at most 4. Today it differs by about 2,000 (5 per show).

Kept green:
- unit: `zone-catalogue-and-usage-read-each-cue-on-its-own-test` (:2412), `shows-count-in-the-zone-subs-test` (:2697), `ref-usage-direct-and-through-test` (:2721), `ref-usage-counts-shows-apart-test` (:3164), `laser-show.views.whole-map-reads-test`, `laser-show.views.child-context-retention-test`;
- UI: `laser-show.ui-test.perform-test`, `zone-patterns-test`, `zones-test`, `zone-groups-tab-test`.

## 9. Out of scope / alternatives considered
- **The split, if decision 1 says now or later.**
  - Domains:
    - core (timing, playback, selection, project, history, the UI, learn, the clipboard);
    - the grid cells; the effects grid and the registries;
    - projectors (drivers, add-ons, calibration);
    - routing (zones, maps, targets, patterns, the step grid, the rig strip, the Zone Groups tab);
    - input (MIDI, OSC, triggers, Link, CDJ);
    - vibes; shows; the rekordbox import.
  - Move one domain per commit into **NEW** `laser-show.subs.<domain>`, and change every caller's ns form and its calls in that same commit.
  - No re-export shim:
    - `whole_map_reads_test.clj:57` and `runs-per-edit` redefine `#'subs/…`, so through a shim they would count nothing that the views call;
    - re-evaluating one domain namespace at the REPL would leave the shim's copy stale.
  - Dev reload copes as it is. `discover-namespaces` (`src/laser_show/dev/reload.clj:70-83`) finds new files under `src/` and sorts them ahead of the views that require them. Views pass the var's current fn on their next render.
  - kondo: widen `ui-code` (`config.edn:57`) and `ui-layer` (`:60`). Both match only `subs.clj` and `laser-show.subs`, so a `laser-show.subs.<domain>` namespace would fall into no group.
  - Order: after tech-debt/01 and /12, which change the same view files' bodies.
  - `subs_test.clj` splits along the same lines. Its fixtures (`base-state`, `context`, `waiting-to-learn`, `status-write`, `subs_test.clj:41-70`) go into one shared test-support namespace.
- **Shrink instead of split.** Move pure derivations into their domains: the rekordbox import's rows (:789-878), the step grid's notes (:1802-1852) and `driver-info-text` (:1054-1072). honest-status moves its status words into a pure `status/` the same way. This is not planned: it touches pure dirs, and the file's size isn't what hurts.
- **W3 `projector-names`:** rejected. Those subscriptions run on the 250 ms status anyway.
- **W4 projection:** rejected. The gain is small, and it would hand the identity caches of `rig/refs-for` and `rig/each-laser-lanes` (`rig.clj:428-447`, `:563-584`; tech-debt/05's) a second map to compare.
- **W6 with one library-wide ranges subscription:** it cuts each visible row's walk of the MTC shows. But it walks every MTC show on each edit, which is worse for a library that follows MTC throughout. Left until a measured edit shows a hitch.
- **A bigger cache instead of P3:** it only moves the threshold, and each stale grid-cell description it keeps costs about 16 KB (`state/core.clj:71-72`).
- **Replace or refactor (rule 12):** refactor in place. P2 deletes only code that nothing calls. P3 keeps the same domain functions and checks against the old rule as its oracle.

## 10. Lanes and merge order
One lane, in order: `tech-debt/11-p1` (P1 and P2's pin, in the wave of 2026-12-12), then `tech-debt/11-library-reads`. ~~`tech-debt/11-dead-subs`~~: P2 was built in `3c52f52c`, `5c82a39b` and `e2627d0a`. Each merges by itself.

| Meets | Where | Rule |
|---|---|---|
| performance-recording `q2` and `build` (active); R1, P1 and T1 later | `subs.clj:280-283`; new subscriptions; T1's audit rows 44 and 47 (`03a-items-audit.md:70`, `:73`) cite `show-draw-refs` and `show-zone-refs` | No hunk is shared with P2 or P3. Their new subscriptions are additive. P3 deletes the two fns that T1 cites but still calls `targets/cue-refs` and `refs/cue-refs`, so T1's change to those reaches the library subscriptions. Whichever merges second rebases |
| UX plans (proposed); honest-status P1 | toolbar, status bar, root; `vibe-output-banner` | P1 asserts selector counts, plus zero view bodies only for unrelated and set-up writes. The band must keep those too (its `status-band-ignores-fps-test`). None of P2's subscriptions is theirs |
| tech-debt/01, /12 | view bodies | P1 names only the three top-level components. P2 and P3 edit no view file. The view reads noted in § 1.3 are 12's |
| tech-debt/13 | `state/extractors.clj`; `subs.clj` docstrings | ~~P2 deletes the four extractors, so 13 leaves them.~~ Done (`3c52f52c`). 13's docstring edits in `subs.clj` are free of P2 now |
| tech-debt/09 | `test/laser_show/routing/rig_test.clj` | P2's pin appends one deftest, on `tech-debt/11-p1` (the wave of 2026-12-12, `brief-wave.md`) |
| tech-debt/05 | the caches in `routing/rig.clj` | Untouched. Decision 2's alternative would meet them |
| item 3.10 | 05 QW5's three trigger subscriptions; 02 Q6's dead `:projectors/toggle-device-expand` | Left to them. P2's `expanded-discovered-devices` doesn't depend on that handler |
| frame-copying, cdj-follow-gaps | — | No shared file |

## Decisions for the owner

**Answered:** all ★, by the owner on 2026-12-12 (`00-overview.md` § Status). Decision 4 was already done in effect (`3c52f52c`).

| # | Question | ★ Recommended | Other options | Needed by |
|---|---|---|---|---|
| 1 | Split `subs.clj`, and `subs_test.clj` with it, by domain? | ★ Future. Revisit once performance-recording's R1, P1 and T2 and the five UX plans have landed or been dropped, and tech-debt/01 and /12 have merged; or sooner, if a merge first conflicts in the file | Now, one domain per commit (§ 9); or shrink the file instead (§ 9) | the Future item |
| 2 | The vibe lint runs once per projector write, and once per edit to a cell that a vibe names (W1, W2) | ★ Keep both. P1 pins both counts, so a third trigger fails a test. Time the lint on the largest real show before revisiting | Narrow `audience-rig-inputs` to the rig's keys, with a parity walk (tier 2, audience gating); or per-cell lint parts (a second linter, which reactivity 37 rejected) | P1's expected counts |
| 3 | Should the Perform tab's working set stop growing with the show library (W10)? | ★ Yes, P3. Each show edit then walks the library once per library subscription, at the edit's own pace | Leave it until a real library nears 350 shows; or raise the cache (§ 9) | P3 |
| 4 | `zone-group-usage` is on manual-checks' Decided list, but no view has read it since `23639b85` | ★ Delete it in P2, and drop it from `manual-checks.md:166` | Keep it for a future usage view | P2 |

## As built

**P1** (`0f34d462`, `tech-debt/11-p1`): `test/laser_show/views/chrome_reads_test.clj`, as § 4, § 7 and § 8 say, with these differences:
- The fixture (`chrome-show`) also holds a show clock status, written through `events.handlers/handle-event` as `:show-clock/status`, so step 2 changes only the MTC text. The beat index and the frame stats that § 7 named for step 2 no longer go through app state.
- `root/tab-bar` is private; the test mounts it through its var (`@#'root/tab-bar`).
- Steps 3–5 are the writes the dispatchers end in (`[:backend :streaming :status]`, `[:projectors :p1 :safety :limit]`, `[:chains :cue-chains [0 0] :items 0 :params :radius]`), not the events: the drag goes through the safety guard, which a count of reads has no need of.
- Every count came out as § 7's table said: no view reads too much, so nothing is reported to tech-debt/12.
- Red check: `lint-world` made to keep `[:backend :input :mtc]` in its value fails `show-time-writes-leave-the-lint-alone-test` (`{:lint 1 …}` on the clock step). The pin counts `vibe-lint`'s body, which runs again only when `lint-world`'s value changes: a new read in `lint-world` whose value it drops (a first try at the red check) passes.
- `clj -M:mac-arm:test -n laser-show.views.chrome-reads-test`: 2 tests, 5 assertions, 0 failures.

**P2's pin** (`73a7b632`): `laser-show.routing.rig-test/output-key-covers-drivers-test` checks `rig/output-key` on `driver-rig`'s projectors (copied into the test, not shared with `subs_test`), plus an IDN projector with no service and one with no host, and a device id of another driver; and that popping a key gives the device. It passes on the code; red check: `output-key` without its `(= driver d)` check fails it. `laser-show.routing.rig-test`: 34 tests, 0 failures.

No frame path or view changed, so no contact sheet. kondo as CI runs it: 0 errors, 0 warnings. `docs-test` and `comments-test` green.
