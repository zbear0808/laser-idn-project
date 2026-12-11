# Zones revisions: the owner's round-4 answers (Q-Z1 C, Q-Z2 B, Q-Z6 B, Q1)

**Status:** In progress (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** zones `00-overview.md` §9, `10-questions.md`

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. `00:89`, `01:92`, `05:362` and so on are lines of `plans/2026-11-19-zones/00-overview.md@e842569c`, `01-model-and-routing-spec.md`, `05-phase-z3-routing-core.md` and that folder's other docs. **NEW** marks what doesn't exist yet.

## Start here

**This plan is tier 2.** ZV2 changes where light goes (routing: it only takes light away) and what the vibes' audience rule counts, and it adds one field to saved zone maps. Truly free zone ids (not chosen, §10) would change every saved zone reference.

**The tier-2 question:** "Must files, add-ons or bridges made before this change still work?" The owner answered it on 2026-12-03, for other work, and the answer holds here: "don't worry about older builds, i don't care abt backward compatibility". So there is no file version. Shows saved since Z4 must still open, and §5.1 says what each kind looks like afterwards.

**The contract:** the EDN in §5 and §7, and the pin that ZV0 commits before anything changes: shows saved since Z4, and what every laser draws of them at `426648c2`. No version.

**What changed (2026-12-03):** the owner took the ★ of Q-ZV1 to Q-ZV6, and changed Q-ZV7: "don't worry abt a nice ui for 100 projectors, since most of them would have the same 'zone'" (§9). So ZV4 keeps the Each laser map, the scale tests (with a 100-laser rig whose lasers share a few groups and zones) and the timing probe, and the compact cards, the faster reordering, the laser submenus and the shared thumbnail timer wait (§10). Then the owner asked for the work to be built.

**Next is** integrating it, then what is owed. Every phase is built, on stacked branches (ZV0 `e041820f`, ZV1 `0799fadb`, ZV2 `feff2d1a`, ZV3 `8dd3ed20`, ZV4 `0f6851c0`; `zones-revisions/zv4` holds them all), and the full suites passed once on ZV4's tree. Whoever integrates reviews the branch's whole diff, merges master into it and runs the suites on that tree (AGENTS.md). Still owed:
- the timing probe run alone on a quiet machine, which decides whether §10's per-laser index is needed (ZV4's as-built note);
- the real-projector check of ZV1 (R-1: one laser, a picture in each half, at 25 and 40 kpps, no flicker).

| Phase | What you can do after it | Size | Needs |
|---|---|---|---|
| ZV0 | (the pin) Shows saved since Z4, and what each laser draws of them, are recorded | 0.5 d | – |
| ZV1 | A target that names both halves of a laser draws in each half (Q-Z2 B) | 0.5–1 d | ZV0 |
| ZV2 | Zones past a map's lanes go nowhere, and the author is told where they work; Unison still sends every zone to All (Q-Z1 C) | 1.5–2 d | ZV0 |
| ZV3 | A zone reads by its name everywhere: "Beams", not "A · Beams" (Q-Z6 B) | 1–1.5 d | ZV2 |
| ZV4 | 1 to over 100 lasers in the routing: an Each laser map, scale tests from 1 to 100 lasers (most of them sharing a few zones), a timing probe | 1.5–2 d | ZV1 (the tests); ZV2, ZV3 (the map) |

## 0. The owner's answers (2026-12-03)

| Question | Answer | In its words (`10-questions.md`) | Built as |
|---|---|---|---|
| Q-Z1 More zones than a map has lanes | **C** | "The extra zones go nowhere, with a warning." (:26), "so the author has to map them" (`00:217`) | A: they wrap |
| Q-Z2 A target that names both halves of one laser | **B** | "Drawn twice, once in each half." (:30) | A: once, whole |
| Q-Z3 A laser that goes offline mid-show | **A** | "It keeps its place." (:33) | A: no change |
| Q-Z4 Where a default target can be set | **A** | "Grid column and show default (plus item, track, group and cue)." (:37) | A: no change |
| Q-Z5 What "Used by N cues" counts | **A** | "Direct references, plus those through the current zone map, shown apart" (:42) | A: no change |
| Q-Z6 Zone names | **B** | "Free names instead of letters." (:47) | A: letters, a label each |
| Q1 How many lasers | – | "it shouldn't matter, because this system is designed to be extensible from just 1 or 2 lasers up to over 100" | open; sized for about 8 |

## 1. Current behaviour (file:line)

### 1.1 Zones wrap over a map's lanes (Q-Z1)
- `targets/zone-lane` (`routing/targets.clj:106-118`) gives a zone its override, else `(nth lanes (mod i n))` (:116). `zone-maps` aliases it (`routing/zone_maps.clj:59-63`), and its ns doc says zones wrap (:6-9); spec `01:92`, D-25 `00:89`, worked example j `01:160`. The routing carries the effective map's `:lanes` and `:overrides` (`routing/rig.clj:436-438`), and `rig/resolve-ref` turns no lane into `[]`: nothing is drawn (`rig.clj:454-464`).
- A zone already goes nowhere when the map has no lanes (`targets.clj:115-116`), when its lane is empty (:116-118; a group delete with "Nothing" leaves one, `routing/refs.clj:15-16`, `01:287`), when its lane is a zone (:117), or when its lane names a group that's gone or has no laser (`rig.clj:462`).
- What says so today: the map editor's `map-warnings` (`zone_maps.clj:260-288`; a lane's zones found by `mod`, :241-250; "zones B, D go nowhere", :252-255); `lane-text`'s "nothing ⚠" (`targets.clj:355-360`) in the Target menu, the chips and the badge tooltips (`views/components/target_control.clj:75, :101-105, :179-189`; `targets.clj:462-478`); the pattern warning "has no laser, so the picture vanishes on that step" (`routing/zone_patterns.clj:326, :340-341`). The vibes' audience rule reads the same `zone-lane`, over every map (`vibes/library.clj:102-111`).
- Built for wrapping: the step grid's note "A and C both go to Left" (`subs.clj:1803-1818`, shown by `views/dialogs/step_grid_editor.clj:89-90`); the map editor's "(wraps)" (`views/components/zone_maps_panel.clj:110-119`); Shift's preset A–D (`zone_patterns.clj:121`), which the Zone shift reaction takes (`vibes/reactions.clj:43-48, :76-77`); a step grid made from Every laser gets one zone per laser (`routing/step_grid.clj:259-273`, its note `subs.clj:1820-1828`).

### 1.2 Both halves of one laser are the whole laser (Q-Z2)
- `compose/region-of` (`routing/compose.clj:53-59`) says whole when an entry is whole, or when the entries hold both `:L` and `:R`. `contributions` (:81) and `merge-pictures` (:95) use it, and `plan-of` puts each picture in one bucket (:125-138). The ns doc's steps 2 and 4 (:12-16); spec `01:122-129`, example c `01:153`, invariant 4 `01:269`; D-26 `00:90`. The frame service shares a frame only between keys that hold the same object (`services/frame_service.clj:332-346`).
- Halves come from the fold (`rig.clj:293-325`): one laser (:302-304), and the middle laser of an odd rig, which splits by default (:313-325; `middle-policy` :256-260).
- The fit guard runs on each laser's composed frame (`backend/multi_engine.clj:228, :239`). Over the budget ⌊r / min-fps⌋ it thins to max(budget, ⌈0.6 N⌉) (`animation/fit_guard.clj:49-61, :175-209`). The cue warnings count before it (`compose.clj:201-207, :244-276`), four times a second (`services/show_clock.clj:75-77, :198-202`).

### 1.3 Zones are letters with an optional label (Q-Z6)
- A zone's id is its place: `zone-index` reads the letters (`targets.clj:56-63`, `[a-z]{1,12}`); `zone-ref` (:70-79), `zone-letter` (:81-86), `next-zone` (:88-92).
- The place picks the lane (`targets.clj:113-116`), the join order (`compose.clj:32-48`), the text order and the badge's "A–D" runs (`targets.clj:362-366, :416-440`), and the next new zone (`step_grid.clj:131-134`, `target_control.clj:74`).
- Labels are `[:zones :labels] {zone "text"}`: saved with the show (`state/persistent.clj:90`), undone (`state/history.clj:68-71, :90, :392`), set by `:zones/set-label` (`events/handlers/zone_maps.clj:40-48`; undo label "Rename Zone", `events/handlers/history.clj:308`; refused under the show lock, `events/show_lock.clj:77`), read through `targets/names` (`targets.clj:327-336`; `subs.clj:1324-1333`), shown as "A · Beams" by `ref-name` (`targets.clj:341-353`) and typed in `zone_maps_panel.clj:45-61`. Two zones can share a label.
- Letters show at 19 places: `targets.clj:347, 378, 409, 429-430`; `subs.clj:1815, 1823`; `vibes/library.clj:509, 532`; `zone_patterns.clj:160, 382`; `zone_maps.clj:254-255, 287`; `views/tabs/zones.clj:325`; `views/components/zone_pattern_editor.clj:222`; `target_control.clj:186`; `zone_maps_panel.clj:55, 175-176, 194`; `timeline/model.clj:306`.

### 1.4 Sized for about 8 lasers (Q1)
Nothing limits the count of lasers. These parts assume a small rig:
- The strip is one grid of 136 px cards in a scroll pane (`views/components/rig_strip.clj:35-37, :552-602`), with room for its scroll bar past 6 cards (:503-512), and a nudge moves a card one place whatever its delta (`events/handlers/rig.clj:44-53`; keys `rig_strip.clj:470-485`). There are no compact cards (`04:517`; needs/08 R-14, `plans/2026-11-19-zones-needs/08-rig-setup-ux-future.md:127-130`).
- Each thumbnail has its own AnimationTimer (`views/components/preview.clj:299-331`, `views/components/clock_view.clj:44-79`); a draw costs 15–200 µs, up to 10 times a second (`05:362`). The group rows are a label with a tooltip per row and laser (`views/components/group_matrix.clj:153-190`).
- The Target menu lists every laser, and Combine every zone and group (`rig.clj:538-561`; `target_control.clj:77-79, :106-117`). Copy to… and Mirror to… list every other laser (`views/components/safety_editor.clj:258-275`).
- Each engine scans every entry of each key's refs (`compose.clj:75-77`), so composing a tick grows with lasers² × keys, spread over the engine threads. The cue warnings grow with cues × lasers² × keys on the clock thread, four times a second (`compose.clj:258-272`). Z3 estimated them at "cues × lasers × 1 µs" (`05:361`); nothing has measured either past 6 lasers.
- The automatic groups only halve the rig (`rig.clj:293-325`), and the built-in maps have at most 2 lanes (`zone_maps.clj:28-33`).
- Tests: composition on 1–6 lasers (`test/laser_show/routing/compose_test.clj:285-293`), the fold on 0–12 (`test/laser_show/routing/rig_test.clj:432-436`), the legacy rig's 5 (`test/laser_show/routing/legacy_shows_test.clj:46-58`), and 3 in the strip's UI tests (`test/laser_show/ui_test/rig_strip_test.clj:31-38`).

### 1.5 The conflicts the answers meet
1. **Unison relies on wrapping.** Its one lane is All (`zone_maps.clj:33`), and `(mod i 1)` sends every zone there. Without wrapping, zones B, C… go dark under Unison. That breaks spec invariant 10 (`01:275`), `rig_test.clj:697-702`, `compose_test.clj:127-132` and the audience rule's Unison case (`test/laser_show/vibes/library_test.clj:194-199`). A copy of Unison (`events/handlers/zone_maps.clj:81-89`) has the same lanes.
2. **Q-Z2 B reaches past one-laser rigs.** Every odd rig of 3 or more splits its middle laser by default (`rig.clj:313-325`). A target naming a Left zone and a Right zone then draws twice on that laser, while the others draw it once, whole. The same goes for a pinned `[:auto/left :auto/right]`, for one laser's Every laser lane (its halves, `routing/zone_remap.clj:133`) and for a step-grid step that lights A and B (`08:171, :173`). A `:both` middle isn't affected: its entries are whole (`rig.clj:316`).
3. A smaller one: on two places a Shift is a Swap (`zone_remap.clj:201-205`), so a Shift that starts on A–B (Q-ZV4) does what Swap does.

## 2. Root cause, and what each changed answer needs

Each behaviour in §1 is a ★ answer built as written: D-25's wrapping (`targets.clj:116`), D-26's "both halves = whole" (`compose.clj:57`), Q-Z6 A's labels (`targets.clj:341-353`) and Q1's guess of about 8 cards (`04:517`). None of it is a bug.

| Answer | What it needs | Saved files | Light | Size |
|---|---|---|---|---|
| Q-Z1 C | `zone-lane` without `mod`; a rule for Unison (Q-ZV1); new warnings and defaults | NEW `[:zone-maps id :past-lanes]`; no migration | only taken away | 1.5–2 d |
| Q-Z2 B | a `:both` region in `compose` | none | moves, inside the safe area | 0.5–1 d |
| Q-Z6 B | names shown in place of letters (Q-ZV6) | none | none | 1–1.5 d |
| Q1 | an Each laser map; tests and a probe at 100 lasers (Q-ZV7: the UI as it is) | `[:zone-map :active]` may hold `:map/each-laser` | Each laser sends zones to lasers | 1.5–2 d |

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `zone-lane`, `lane-text`, `target-text` (`targets.clj:106-118, :355-360, :368-381`) | the one rule and its "nothing ⚠": every caller follows a change to it |
| `map-warnings` (`zone_maps.clj:260-288`) | gains the lines for zones past the lanes |
| the routing's map keys, `resolve-ref` (`rig.clj:436-438, :454-464`) | carry `:past-lanes` as they carry `:lanes` |
| the `:zone-maps` ref place, `replace-refs` (`refs.clj:413-421, :423-435`) | a group delete re-targets `:past-lanes` as it does a lane |
| `edit-map`, `lane-ref` (`events/handlers/zone_maps.clj:91-97, :105-111`); the history's `:zone-maps` root (`history.clj:68-71, :89, :391`) | write and check `:past-lanes`; undo it with its map, unchanged |
| `region-of`, `merge-pictures`, `plan-of` (`compose.clj:53-59, :86-99, :125-138`) | gain `:both`; `plan-points` and `cue-points` (:149-157, :201-207) then count it twice by themselves |
| `targets/names` and its `:labels` (`targets.clj:327-336`); `h/show-notice` (`events/helpers.clj:73`) | the names ZV3 shows, and its refusal of a name that's taken |
| `play`, `digests`, `record-golden!` (`legacy_shows_test.clj:154-214`); `contact-sheet/cue-sheet!` (`test/laser_show/test_support/contact_sheet.clj:379`) | ZV0 reads and records frames as the legacy golden does; the before-and-after sheets |
| `zone-remap/lane`'s one-laser rule, `e-order`, `laser-ref` (`zone_remap.clj:133`; `rig.clj:286-289, :49-52`) | the Each laser map's lanes |

## 4. Phases

Every phase ends with an "As built" note here, naming its commits and its sheets. Each runs its focused namespaces on every commit (`clj -M:<platform>:test -n <ns>`, `clj -M:test-ui:<platform>:test-ui-headless -n <ns>`); the integrator runs the full suites once on the merged tree (AGENTS.md).

### ZV0 · The pin (0.5 d)
Branch `zones-revisions/zv0`, committed before any other phase. ZV1 and ZV2 branch from it.
- NEW `test/laser_show/routing/zone_shows/zones.edn`: one show's files as `persistent/project-files` (`state/persistent.clj:237`) writes them at `426648c2` (§7.0). NEW `zone_shows/golden-426648c2.edn`: the digest of what every laser draws of each cue (as `legacy_shows_test.clj:115-124` reads it) at beats 0, 1.5 and 7.25, on the legacy rig (`legacy_shows_test.clj:46-63`) and on that rig with p2 and p3 off (one laser), under five maps. A NEW `record-fixtures!`, beside the legacy `record-golden!` (:204-214), writes both once, at `426648c2`, and never again. The legacy test's `digest` (:106) and `digests` (:178) become public; its golden doesn't change.
- NEW `laser-show.routing.zone-shows-test`:
  - `zone-shows-open-as-saved-test`: opening through `apply-loaded-project` (`persistent.clj:354-389`) leaves the show not unsaved, with no undo step and no notice, and its cue chains, zone maps and labels identical to the file's. Saving it again gives the same files.
  - `zone-shows-route-as-recorded-test`: every entry equals the golden, except those in `expected-changes`, which must differ and equal the digest their row records. Empty at ZV0.

**Done when** both pass at `426648c2`, and `laser-show.routing.legacy-shows-test` passes unchanged.

**Status:** Done (`e041820f`, branch `zones-revisions/zv0`).

**As built (2026-12-03).** `record-fixtures!` wrote `zone_shows/zones.edn` (the show's three files) and `zone_shows/golden-426648c2.edn` once, on a tree whose `src/` and `test/` were `426648c2`'s. The golden is flat, `{[rig map cell beat laser] digest}`, one line an entry: 360 entries (two rigs, five maps, four cues, three beats, and each laser that is on: p1 p2 p3 and Crowd, or p1 and Crowd), so a phase's `expected-changes` rows name entries. One deviation from §7.0: [0 0]'s four items are a circle, a square, a triangle and a star (zones A to D), so a sheet tells them apart; [2 0]'s circle is in zone A, which its Shift moves. `zone-shows-route-as-recorded-test` writes a sheet of a cue that routes otherwise to `test-results/zone-shows/<rig>-<map>-<col>-<row>.png`. Tests: `laser-show.routing.zone-shows-test` 2 tests, 375 assertions; `laser-show.routing.legacy-shows-test` 5 tests, 363 assertions, `golden.edn` untouched; kondo clean.

### ZV1 · Both halves are drawn, once in each (Q-Z2 B; 0.5–1 d)
Branch `zones-revisions/zv1`. Assumes Q-ZV5 A.
- `laser-show.routing.compose` (`compose.clj`): a contribution's `:region` is nil (whole), `:L`, `:R` or NEW `:both`. `region-of` (:53-59) gives nil when an entry is whole, `:both` when the entries hold `:L` and `:R`, else that one half; `merge-pictures` (:86-99) merges regions by the same rule; `heaviest-item` (:212-224) counts a `:both` key's points twice.
- `plan-of` (:125-138) puts a `:both` picture in `:L` and in `:R`. On a laser with no halves (routing `:regions` nil) it goes in whole, as today, and `projector-frame` says `:no-room?` as it does for other half content (:197-199). Rewrite the ns doc's steps 2 and 4 (:9-25) and the docstrings at :53-56, :86-89 and :140-143; `frame-service/map-frames-once`'s (`frame_service.clj:332-334`) says "once in each half it is in".
- Docs: `01` §6 steps 2 and 4, §6.2 c and invariant 4 (`01:122-129, :153, :269`); D-26 (`00:90`); `05:322, :325`; `08:171, :173`; `07:466`.

**Tests.** In `laser-show.routing.compose-test`:
- `example-c-both-halves-of-one-laser-is-the-whole-laser-test` (:76-78) becomes NEW `example-c-both-halves-draw-in-each-test`, and `same-picture-under-two-keys-is-drawn-once-test` (:142-153) NEW `same-picture-is-drawn-once-per-half-test`. `cue-warnings-name-the-worst-laser-test` (:362-368): 1,300 points become 2,602. `step-grid-on-one-laser-test` and its `where-drawn` (:496-505, :578-599): beats 2.0 and 3.5 draw in both halves. `composition-invariants-test` (:309-339): once per region.
- NEW `split-middle-draws-both-halves-test`, `whole-entry-wins-test`, `both-middle-stays-whole-test`, `no-room-draws-both-halves-whole-test`, and `two-halves-fit-guard-table-test` (§7.1's table, through `fit-guard/guard`).
- `laser-show.routing.zone-shows-test` gains ZV1's rows (§7.1). `laser-show.routing.legacy-shows-test` passes unchanged: its shows name single refs only.

**Sheets** (`cue-sheet!`, before and after): ZV0's cue [1 0] on one laser and on the legacy rig, and [3 0], the step grid, on one laser. **Done when** those pass, the sheets show one copy of the picture in each half, and the real-projector check is listed as owed: one laser, a picture in each half, at 25 and 40 kpps, with no flicker (R-1; `plans/2026-11-25-manual-checks.md:42-43`).

**Status:** Done (`167f9261` red tests, `0799fadb` the change, branch `zones-revisions/zv1`). **Owed:** the real-projector check above (R-1): one laser, a picture in each half, at 25 and 40 kpps, no flicker.

**As built (2026-12-03).** As planned: `region-of` gives `:both`, `merge-pictures` merges by it, `plan-of` puts a `:both` picture in `:L` and `:R` (whole, once, with no halves, and `:no-room?`), `heaviest-item` counts a `:both` key twice when the laser has halves; the ns doc and the docstrings, `map-frames-once`'s, and the docs (`01` §6 steps 2, 4 and 6, §6.2 c, invariant 4; D-26; `05` rows c and –; `08` beats 2.0 and 3.5; `07` §8.9 invariant 3) say so. No safety file changed: the halves are `region-fits`' boxes inside each laser's limit, and the safety stage still runs last. Tests: `laser-show.routing.compose-test` 36 tests, 113,044 assertions (the plan's renames and NEW tests; `where-drawn` now says `:both`; the invariants test checks each picture at most once in each region, and that a whole one is in no half); `laser-show.routing.zone-shows-test` 2 tests, 395 assertions, with ZV1's 20 rows (`both-halves-rows`: [1 0] at every beat and [3 0] at 1.5, on one laser under Left / Right, Odd / Even and Quad, 132 points in 2 halves; on the legacy rig's Laser 2 under Left / Right and Quad); `laser-show.routing.legacy-shows-test` unchanged, its golden byte for byte. The focused run of `laser-show.routing.`, `laser-show.services.`, `multi-engine`, `contact-sheet`, `vibes.library` and `fit-guard` (392 tests) failed only on those 20 entries before they were recorded. Sheets, in `debug-output/zones-revisions/` (not committed): `before-one-laser-left-right-1-0.png`, `before-legacy-left-right-1-0.png` and `before-one-laser-left-right-3-0.png` show the circle once, whole; `zv1-after-one-laser-left-right-1-0.png` and `zv1-after-legacy-left-right-1-0.png` show it once in each half of Laser 1 and of Laser 2 (two overlapping circles, each fitted into 75 % of the width), Lasers 1 and 3 of the legacy rig unchanged; `zv1-after-one-laser-left-right-3-0.png` the same on the steps that light A and B (beats 1.5–1.75 and 2.5–2.75), the single-zone steps unchanged.

### ZV2 · Zones past the lanes go nowhere (Q-Z1 C; 1.5–2 d)
Branch `zones-revisions/zv2`. Assumes Q-ZV1 to Q-ZV4 A.
- `laser-show.routing.targets`: `zone-lane` (:106-118) gives the override, else lane i when i < n, else the map's NEW `:past-lanes`; still nil for a lane that is a zone or isn't a keyword. NEW `goes-nowhere? [m zone]`. `pin`'s docstring (:120-123): a zone past the lanes goes too.
- `laser-show.routing.zone-maps`: Unison gets `:past-lanes :all` (:33); the ns doc (:6-9) and the alias's doc (:59-63) lose "wrap". `lane-zones` (:241-250) is lane i's zone alone. `map-warnings` (:260-288) gains §7.2's line for the zones the show uses (NEW ctx key `:in-use`, from `subs/zones-in-use`, `subs.clj:1408-1423`) that are past the lanes with no override, and treats `:past-lanes` as a lane (gone, no projector, the audience). Docs: `01:92, :160, :275`; D-25 and R-6 (`00:89, :192`).
- `laser-show.routing.rig/routing` (`rig.clj:430-452`) carries `:past-lanes` beside `:lanes` and `:overrides`. `laser-show.routing.refs`'s `:zone-maps` place (:413-421) rewrites `:past-lanes` as it does a lane (re-targeted; "Nothing" leaves nil); docstring :14-17.
- `laser-show.routing.zone-patterns`: Shift's preset becomes `[:zone/a :zone/b]` (:121), which Zone shift takes. A place that goes nowhere warns "C goes nowhere under Left / Right, so the picture vanishes on that step" (:326, :340-341), and `fold-text` says "C goes nowhere" (:383-401).
- `laser-show.events.handlers.zone-maps`: NEW `handle-set-past-lanes` (§6); `handle-duplicate` (:81-89) copies `:past-lanes`; the docstrings at :135 and :143 lose "wrap". `events/show_lock.clj:77-79` and `events/handlers/history.clj:311-315` list the new event.
- `laser-show.subs`: `wrap-note` (:1803-1818) becomes NEW `lane-note`: the rows that share a lane, then the rows that go nowhere, under the key `:lane-note` (:1864). `map-warnings` (:2581-2590) passes `:in-use`. `step_grid_editor.clj:89-90` shows the note as `#step-grid-lane-note`.
- `laser-show.views.components.zone-maps-panel`: `zones-line` (:110-119) drops "(wraps)"; the map editor (:232-298) gains a "Past the lanes" chip on your maps (§6), and the text "Past the lanes: All" or "… nowhere" on a built-in.
- `laser-show.views.components.target-control`: NEW scope `:past-lanes` (Nowhere, All, the groups) in `menu-model` (:51-120); the compact chip (:183-189) adds " ⚠" when a zone in it goes nowhere.
- `laser-show.vibes.library`: NEW `nowhere-rows`, from `cell-problems` (:541-549), under the manual map as the lint world holds it (`subs.clj:2750`): "Groove: A1 draws into Zone C, which goes nowhere under Left / Right".

**Tests.**
- `laser-show.routing.zone-maps-test`: `zones-wrap-over-lanes-test` (:41-50) becomes NEW `zones-past-the-lanes-go-nowhere-test`, and `overrides-beat-the-wrap-test` (:52-57) NEW `overrides-reach-past-the-lanes-test`. `empty-lanes-go-nowhere-test` (:59-64) and `map-warnings-test` (:205-235) take §7.2's values; `built-in-maps-test` (:23) checks Unison's `:past-lanes`. NEW `past-lanes-sends-the-rest-test`, and the seeded NEW `no-zone-reaches-more-than-it-did-test`, which keeps the old rule as its oracle (`ZONES_FUZZ_SEED`, `ZONES_FUZZ_SEEDS`).
- `laser-show.routing.rig-test`: `unison-sends-every-zone-to-all-test` (:697-702) passes unchanged (conflict 1's guard); `wrapped-zones-share-a-lane-test` (:704-711) becomes NEW `zones-past-the-lanes-reach-nothing-test`.
- `laser-show.routing.compose-test`: `example-j-zones-wrap-over-two-lanes-test` (:134-140) becomes NEW `example-j-zones-past-two-lanes-are-dark-test`. In `fold-tables-test` (:540-541), Chase over A–D is dark on its steps 2 and 3 under the 2-lane maps. `example-i-unison-draws-every-zone-everywhere-test` (:127-132) passes unchanged.
- `laser-show.routing.targets-test/badge-text-test` (:225-226) and `ref-name-test` (:260); `laser-show.routing.refs-test` NEW `past-lanes-is-a-ref-place-test`; `laser-show.routing.zone-patterns-test`, the preset lanes (:52-54) and NEW `warnings-say-a-zone-goes-nowhere-test`; `laser-show.vibes.reactions-test` (:349).
- `laser-show.vibes.library-test`: `unison-counts-when-all-reaches-the-crowd-test` (:194-199) passes unchanged; NEW `lint-names-a-zone-that-goes-nowhere-test`; the seeded NEW `audience-rule-matches-what-the-routing-reaches-test`.
- `laser-show.events.zone-maps-handlers-test` NEW `set-past-lanes-test`, `duplicate-copies-past-lanes-test`; `laser-show.events.show-lock-test/locked-blocks-structure-edits-test` (its list, :119-129); `laser-show.events.history-handlers-test/history-labels-name-real-events-test` (:340); `laser-show.state.persistent-test/zone-data-survives-save-and-load-test` (:699) with a `:past-lanes`; `laser-show.views.components.target-control-test` NEW `compact-chip-marks-a-zone-that-goes-nowhere-test`, `past-lanes-scope-offers-nowhere-test`; `laser-show.subs-test`, the note (:2805-2810).
- UI, with `fixtures/with-toolkit` and `fixtures/with-app` (`test/laser_show/ui_test/fixtures.clj:19, :58`): `laser-show.ui-test.zones-test` NEW `map-editor-says-zones-past-the-lanes-go-nowhere-test`, `past-lanes-chip-sends-the-rest-test`; `laser-show.ui-test.step-grid-test/rows-say-where-they-go-test` (:576-597). `laser-show.routing.zone-shows-test` gains ZV2's rows; `legacy-shows-test` passes unchanged.

**Sheets:** ZV0's [0 0] and [2 0] under Left / Right, and [0 0] under its Unison copy, on the legacy rig, before and after. **Done when** those pass, a 200-seed sweep of the two seeded tests passes, and the sheets show only zones past the lanes going dark.

**Status:** Done (branch `zones-revisions/zv2`: `c9ed072a` and `d90e0864` red, `cd45d7cf` the rule; `a5a90159` red, `6736da61` the events; `34df1d67` red, `feff2d1a` the views and the lint). Branched from ZV1's tip, not ZV0's, so the phases stack.

**As built (2026-12-03).** As planned, with these deviations, each a consequence the plan didn't list:
- `zone-groups/maps-using` (a group delete's question) and the vibes' `cycle-audience` read `:past-lanes` too; `subs/pattern-fold-world` keeps it for the fold line.
- `map-warnings` names lane i's own zone only (zone i, unless overridden), says nothing of an empty lane whose zone has an override, and says Past the lanes' audience line only when no lane names that group. Its ctx gives `:in-use` and drops `:zones`.
- `fold-text` says " is" on the first place that reaches a laser.
- The Pattern chip's menu (`zone_pattern_editor.clj` `style-lanes`) says Shift's new preset, "A → B".
- `handle-set-past-lanes` takes the key away for Nowhere, so a map you never set has none.
- Tests that followed from the rule: `resolve-levels-test`, `ref-usage-direct-and-through-test` (Used by: 9 cues through A, not 11 through A and C), `target-control-test`'s menu texts, `vibes-test`, `step-grid-test` and `zone-pattern-editor-test` (the Shift preset), `reactions-test` (its shift test names A to D; the template's own A–B trades like a swap), and the UI tests' "nothing ⚠" texts and compact chips ("C ⚠").

Tests: `laser-show.routing.zone-maps-test` 14 tests, 149 assertions; `compose-test` 36, 112,979; `zone-shows-test` 2, 460, with ZV2's 65 rows (`past-the-lanes-rows`); `vibes.library-test` 30, 221; `events.zone-maps-handlers-test` 20, 150; `target-control-test` 5, 68. The focused unit run (`laser-show.routing.`, `.services.`, `.vibes.`, `.events.`, `subs-test`, `.state.`, `.views.`, `multi-engine`, `contact-sheet`, `.timeline.`): 1,771 tests, 155,131 assertions, 0 failures. UI, headless: `zones-test` 20 tests (163 assertions), with `step-grid-test` and `zone-patterns-test` 50 tests; `timeline-editor-test`, `perform-test`, `main-window-test`, `keyboard-trigger-test` and `preview-test` 105 tests, 558 assertions; 0 failures. `ZONES_FUZZ_SEEDS=200` on the two seeded tests: 400 assertions, 0 failures (3.5 min). A mutant whose audience rule still wraps fails the audience property at seed 20261203. `legacy-shows-test` passes, its golden byte for byte. Kondo clean; reflection at its baseline.

Sheets, in `debug-output/zones-revisions/` (not committed), before and after:
- [0 0] under Left / Right: `before-legacy-left-right-0-0.png` shows Laser 1 drawing circle + triangle (A + C), Laser 2 those in its left half and square + star (B + D) in its right, and Laser 3 square + star. `zv2-after-legacy-left-right-0-0.png` shows only the circle on Laser 1, circle and square on Laser 2 and the square on Laser 3.
- [2 0] (Shift): `before-legacy-left-right-2-0.png` moves the circle every beat; in `zv2-after-legacy-left-right-2-0.png`, beats 2 to 3.75 (steps C and D) are dark on every laser.
- [0 0] under its Unison copy: `before-legacy-custom-2-0-0.png` shows every laser with all four shapes; `zv2-after-legacy-custom-2-0-0.png` shows the circle alone.
- In each sheet the Master row is unchanged, and nothing new lights.

### ZV3 · Names in place of letters (Q-Z6 B; 1–1.5 d)
Branch `zones-revisions/zv3`, after ZV2: they share files (§11). Assumes Q-ZV6 A.
- `laser-show.routing.targets`: NEW `zone-name [names zone]`: the label, else the letters; a label that two zones share gets the letters too, "Beams (B)". `ref-name` (:341-353) and `target-text` (:368-381) name zones with it; `short-name` (:403-414) cuts a name to 5 letters, as it does a group's; `zone-runs` (:416-430) runs only unnamed zones into "A–C".
- The other places that show letters (§1.3) call `zone-name`. Where no names reach them today, their caller passes them: `zone_maps.clj:252-255` (from `map-warnings`' ctx), `views/tabs/zones.clj:315-329` (`subs/names-ctx`) and `subs.clj:1820-1828`. The map editor's row reads "Zone names:", with each field beside its letters (`zone_maps_panel.clj:45-61`). `timeline/model.clj:300-307` keeps letters: it writes a folder's name into the show once, and a later rename would leave that stale.
- `laser-show.events.handlers.zone-maps/handle-set-label` (:40-48): refuses a name another zone has (trimmed, any case) or another zone's letters, with `h/show-notice` and no other change; a blank name still clears it. A cue pasted into another project keeps `:zone/a` (`state/clipboard.clj:1-23`), and reads as that show names zone A.

**Tests:** `laser-show.routing.targets-test`: `ref-name-test` (:246-261), `badge-text-test` (:219-244), NEW `zone-name-test`, NEW `runs-join-only-unnamed-zones-test`. `laser-show.events.zone-maps-handlers-test` NEW `zone-names-are-unique-test`. A named case each in `laser-show.routing.zone-maps-test/map-warnings-test`, `laser-show.routing.zone-patterns-test/describe-test` (:78-91) and `laser-show.vibes.library-test/lint-names-the-zone-and-its-map-test` (:201-206). `laser-show.subs-test` at :1614, :1701, :2107, :2265 and :2790. NEW `laser-show.state.clipboard-test/pasted-cue-keeps-its-zone-places-test`. UI: `laser-show.ui-test.zones-test` (:112, :494) and NEW `named-zone-reads-its-name-everywhere-test`; `laser-show.ui-test.preview-test` (:21). `laser-show.state.persistent-test` (:704) and `zone-shows-open-as-saved-test` pass unchanged.

**Sheets:** no frame changes; one sheet of ZV0's [0 0], before and after, shows that, and screenshots of the Target menu, a badge and the map editor at 1200 × 800 show the names. **Done when** those pass, and a named zone shows its letters nowhere but the map editor's row.

**Status:** Done (branch `zones-revisions/zv3`: `cc4b3a82` red, `8dd3ed20` the change).

**As built (2026-12-03).** As planned, with these choices and deviations:
- **"Another zone's letters".** Every string of 1–12 letters is some zone's letters, so the plan's rule needed a bound. `:zones/set-label` refuses the letters of the zones the show has: A and B, every zone its cues, shows, effect cells, column defaults, show default and maps name, the zones with a name, and the next new zone after those (the one the Target menu offers). So "a" and "c" are refused in a new show ("A is already a zone"), and "Fans" is a name. Refusals are `h/show-notice` warnings, with no undo step; the field goes back to the name it has.
- **Pin.** The Target menu's Pin row named zones by their letters; it now names them like the rest ("Pin: Beams → Left").
- **The fold line** says names, so `fold-names` reads the zones' names: renaming a zone recomputes the folds (`subs-test`'s fold count for that edit is now all of them).
- **Every laser's note** in the step grid says a run of unnamed zones as "C–F", else each by name.
- **`usage-text`** takes the names (one arity keeps the old call).
- **Kept as letters:** `timeline/model.clj:306`, as planned; the handler's notice ("Zone A is already called Beams") names the other zone by its letters.

Tests: `laser-show.routing.targets-test` 12 tests, 180 assertions (NEW `zone-name-test`, `runs-join-only-unnamed-zones-test`); `events.zone-maps-handlers-test` 21, 161 (NEW `zone-names-are-unique-test`); `state.clipboard-test` 11, 97 (NEW `pasted-cue-keeps-its-zone-places-test`); `subs-test` 95, 1,564; `zone-shows-test` 2, 460, unchanged (no frame changes). The named cases in `zone-maps-test`, `zone-patterns-test` (`describe-test` and the fold), `library-test` and `target-control-test`. The focused unit run (the same namespaces as ZV2's): 1,775 tests, 155,170 assertions, 0 failures. UI, headless: `zones-test` 21 tests, 169 assertions (NEW `named-zone-reads-its-name-everywhere-test`); with `preview-test`, `zone-patterns-test`, `step-grid-test` and `timeline-editor-test`, 98 tests, 0 failures. Kondo clean; reflection at its baseline. `persistent-test` and `zone-shows-open-as-saved-test` pass unchanged.

Evidence, in `debug-output/zones-revisions/` (not committed):
- `zv3-after-legacy-left-right-0-0.png` is byte for byte `zv2-after-legacy-left-right-0-0.png` (the same MD5).
- At 1200 × 800, with A named Beams and B named Fans, from a throwaway headless TestFX script:
  - `zv3-grid-badges.png`: the badges "Beams", "Beams+Fans" and "Fans";
  - `zv3-zones-tab.png`: "Zone names: A [Beams] B [Fans]", "Zones Beams → Left · Fans → Right" and the warnings by name;
  - `zv3-target-menu.png`: "✓ Beams → Left", "Fans → Right", "New zone (C → nothing ⚠)", and, before the Pin fix above, "Pin: A → Left".

### ZV4 · From 1 to over 100 lasers, in the routing (1.5–2 d)
Branch `zones-revisions/zv4`, after ZV3: the Each laser map shares `zone_maps.clj`, `rig.clj`, `subs.clj` and `vibes/library.clj` with ZV2 and ZV3, and the scale tests check ZV1's rule. Assumes Q-ZV4 A. Q-ZV7 as answered (§9): the strip, the menus and the thumbnails stay as they are, since a big rig puts many lasers in one zone; what has to hold from 1 to over 100 lasers is the routing.

**4a: the scale tests and the probe (0.5–1 d)**
- NEW `test/laser_show/test_support/rigs.clj` (`laser-show.test-support.rigs`): `rig-state [n & {:keys [middle groups excluded disabled limits]}]`, :p1 … :pn at unique 10.x.y.z hosts; and `shared-rig`, 100 lasers in three custom groups of neighbours (Front p1–p45, Mid p41–p70, Back p71–p100, so p41–p45 are in two) and a map whose lanes are those groups (§7.4). Three private copies of a rig maker exist (`compose_test.clj:24-34`, `rig_test.clj:19-28`, `rig_strip_test.clj:31-38`) and stay; the new tests share this one.
- NEW `laser-show.routing.scale-test`: `fold-holds-from-1-to-100-lasers-test` (spec §3 at 1, 2, 3, 8, 24 and 100 lasers, every middle policy), `composition-holds-from-1-to-100-lasers-test` (seeded: ZV1's once per region, at most 2 halves, the point count), `shared-zones-at-100-lasers-test` (the shared rig: each zone reaches its group's lasers, whole, each of them draws its zone's picture once, and a laser in two groups draws both), `cue-warnings-at-100-lasers-test`.
- NEW `^:performance` `laser-show.routing.scale-timing-test/compose-and-warnings-at-100-lasers-test`: 100 lasers and 10 cues of 3 keys (All, a zone, a union) with 1,000-point frames, on the shared rig and under Each laser. It prints the µs per tick of every laser's `projector-frame` and of one `cue-warnings`, with the machine and its load, and asserts only that they finish. Run it alone on the machine: `clj -M:<platform>:test-timing scale`. Until it has run, every speed claim in this plan is *unverified*.

**4b: the Each laser map (1 d)**
- `laser-show.routing.zone-maps` (:28-33): NEW built-in `{:id :map/each-laser :name "Each laser" :lanes [] :each-laser? true :overrides {} :built-in? true}`, with no `:past-lanes`.
- `laser-show.routing.rig`: NEW `map-lanes [inputs m]`: m's own lanes; for `:each-laser?`, E's lasers' own refs (`laser-ref` :49-52, `e-order` :286-289), or one laser's halves, as `zone_remap.clj:133` has them. `routing` (:430-452) takes its lanes from it, and so do `subs/zone-map` (`subs.clj:1345-1348`; through it `active-zone-map`, :1350-1357) and the audience rule (`vibes/library.clj:102-111, :491-539`). The step grid's Every laser note (`subs.clj:1820-1828`) names Each laser.

**Tests:** `laser-show.routing.scale-test` NEW `each-laser-map-lanes-test`; `laser-show.routing.zone-maps-test` NEW `each-laser-is-a-built-in-test`; `laser-show.vibes.library-test` NEW `each-laser-counts-for-the-audience-test`; `laser-show.state.persistent-test/show-reopens-on-its-map-test` (:727) with Each laser. A fourth built-in is a fourth map pad and a fourth row in the map list: the zones UI tests (`laser-show.ui-test.zones-test`) run.

**Sheets:** ZV0's [0 0] under Each laser, on 3 and on 8 lasers. **Done when** those pass and the probe's numbers are in the as-built note. If composing for 100 lasers takes more than about 1 ms of a laser's frame, or a cue-warnings run more than about 10 ms, a follow-up adds the per-laser index (§10).

**Status:** Done (branch `zones-revisions/zv4`: `0b33ef47` red, `54ead52f` Each laser, `0f6851c0` the docs; the review's fixes on `zones-revisions/review`, §4's Review fixes). **Owed:** the probe, run alone on a quiet machine (below), and Each laser on real projectors: zone A on the first laser, B on the second.

**As built (2026-12-03).** As planned for the reduced scope.
- **The tests.** NEW `laser-show.test-support.rigs` (`rig-state`, `shared-rig`). NEW `laser-show.routing.scale-test`, 5 tests, 154 assertions:
  - `fold-holds-from-1-to-100-lasers-test` checks spec §3 for every size and middle policy;
  - `composition-holds-from-1-to-100-lasers-test` is seeded (`ZONES_FUZZ_SEED`/`ZONES_FUZZ_SEEDS`; 40, 12 or 4 worlds a size): at most 2 halves, each picture at most once in each region, never both whole and in a half, the points;
  - `shared-zones-at-100-lasers-test` checks §7.4's table: 45, 30 and 30 lasers draw A, B and C, p43 draws A + B, one object under two zones is drawn once;
  - `cue-warnings-at-100-lasers-test`;
  - `each-laser-map-lanes-test`.
- **Each laser.** `rig/map-lanes` gives a map's lanes on the rig. `routing`, `subs/zone-map` (through a NEW private `each-laser-lanes` sub) and the audience rule's NEW `rig-maps` read it (`rig-maps` was meant to be lazy, but `map` over a vector reads 32 at a time, so it read the rig on every zone; see the review fixes). Two deviations: `cycle-audience` (a Map cycle's maps) reads it too, and a copy of Each laser takes the lasers it has then as fixed lanes (`handle-duplicate`). The step grid's Every laser note names Each laser.
- **What else changed because of the fourth built-in.** `map-pad-sub-test` lists it, `perform-test` counts 5 pads, `step-grid-test` and `subs-test` have the note's new words, and `persistent-test` reopens a show on Each laser.
- **Tests:** `zone-maps-test` 15 tests, 159 assertions; `vibes.library-test` 31, 226 (NEW `each-laser-counts-for-the-audience-test`: under the audience rule Unison already sends every zone to All, so Each laser shows only through a Map cycle over it); `events.zone-maps-handlers-test` 21, 162; `persistent-test` 42, 366.
- **The full suites, once, on this tree (`0f6851c0`):**
  - unit `clj -M:mac-arm:test`: 2,569 tests, 624,959 assertions, 0 failures (3.4 min);
  - the full headless UI suite: 497 tests, 3,331 assertions, 0 failures (12 min);
  - kondo: 0 errors, 0 warnings; reflection: passed, at its baseline.
- **Sheets**, in `debug-output/zones-revisions/` (not committed):
  - On 3 lasers (legacy rig): `before-3-lasers-each-laser-0-0.png` is Left / Right, which is what an older build draws for an id it doesn't know. `zv4-after-3-lasers-each-laser-0-0.png`: Laser 1 draws the circle (A), Laser 2 the square (B), Laser 3 the triangle (C), and the star (D) goes nowhere.
  - On 8 lasers: `before-8-lasers-each-laser-0-0.png` has circle on 1–4 and square on 5–8. `zv4-after-8-lasers-each-laser-0-0.png` has A–D on lasers 1–4, and 5–8 dark (the cue has no zones E–H).

**The probe** (`clj -M:mac-arm:test-timing scale`). *Unverified for a quiet machine.* It ran on an Apple M1 (8 cores, Java 25) while other agents' JVMs ran: load average 27–47, and 5 JVMs on the machine. Two runs; median µs each:

| Rig | Every laser's `projector-frame`, one tick (a laser) | One `cue-warnings` | Building the routing |
|---|---|---|---|
| Shared rig (Front / Mid / Back) | 40,119 (401) · 120,600 (1,206) | 6,324 · 12,171 | 1,101 · 1,036 |
| 100 lasers, Each laser | 14,856 (149) · 24,328 (243) | 3,474 · 5,107 | 745 · 809 |

The first run is under both of §10's thresholds (1 ms of a laser's frame, 10 ms a cue-warnings). The second, on a busier machine, is over both for the shared rig. Whether the per-laser index is needed waits for the probe run alone on the machine. Each laser composes faster because each zone reaches one laser. On the shared rig each laser joins its group's zone and union frames as well as All's, up to 30 frames of 1,000 points a tick.

### Review fixes (2026-12-04)

Branch `zones-revisions/review`, from ZV4's tip (`8b3f8bac`), after two reviews of `426648c2..zones-revisions/zv4`.
- **The lint under Each laser** (must fix). `nowhere-rows` read the manual map's own `:lanes`, and Each laser's are `[]`, so on 3 lasers a cue on A and B read "Zones A and B, which go nowhere under Each laser". Red `e5da675e`, fixed in `b39c9ca7`: NEW `rig/rig-map [state m]` gives a map its lanes on the rig, and `nowhere-rows`, `rig-maps` (so `audience-ref?`, `place-audience` and `audience-text`), `cycle-audience` and Duplicate read maps through it. Every other read of a map's lanes is the routing's (`map-lanes`), `subs/zone-map`'s (the Target menu and chips, the map editor, the step grid's notes), a name or an id, or one of your stored maps (`maps-using`, for a group's delete: a group is never an Each laser lane).
- **The audience rule read the rig on every zone** (should fix, `d9863c31`). `map` over a vector reads 32 at a time, so `rig-maps`'s delay was forced on the first map, and every `audience-ref?` ran `rig/rig-inputs`. NEW `rig/each-laser-lanes` keeps Each laser's lanes for the identity of `[:projectors]` and `[:rig]`, as `refs-for` keeps the refs; `subs/each-laser-lanes` reads it too. At 100 lasers, back to back on an Apple M1 (8 cores, Java 25.0.5) at load average 7.0–7.5 (other agents' JVMs): `audience-ref?` of a zone took 505 µs before and 5.7 µs after; `playable-cells` of HIT's 4 cells, what a press runs, 1,984 µs before and 55 µs after. *Not on a quiet machine.*
- **Tests and texts.** `heaviest-item` on a key of zones: 2,600 on both of one laser's halves, 1,300 with a whole entry (`4ee6d70e`). The Pattern chip's menu says the presets' lanes by the zones' names, through `zone-patterns/lane-text` (red `214a62eb`, fixed in `84299185`). Each laser in the subs: A → Laser 1 on 3 lasers, the lanes after a laser goes off, and the map editor's Lanes, in the subs test and NEW UI `each-laser-map-editor-names-the-lasers-test` (`b6d6928b`). `pattern-fold`'s docstring (`ef54159b`).
- **Docs** (`cf035045`, `5d1ee036`). 06, 07 and 08 open with a pointer to this plan. 07's menu mock-up, §8.5 and §11, and 08's texts and S-5, no longer wrap. Q-Z1 to Q-Z6 and Q1 read as answered in `00` and `10`, and Q1 in the live-performance plan. `00`'s Start here lists Each laser. README has Each laser and no "(A to D)", and neither has `vibes/reactions.clj`. Spec R5 says what a group's delete does to Past the lanes, and 05 and 06 give the tests' new names.
- **Nits** (`0e410b88`..`f433ebce`). A compact Target chip whose zone goes nowhere gets `target-chip-missing` (NEW UI `compact-chip-marks-a-zone-that-goes-nowhere-test`). The Every laser note offers Each laser only for zones from A. `usage-text` takes names, and its 1-arity goes. Locals that hold names are `said`. The stale docstrings in `target_control.clj`, `zone_maps_panel.clj`, the timeline header, `state/domains.clj` and `routing/refs.clj` are fixed. The no-letters check looks for a bare A. The scale property picks Each laser too, and a failure prints the rig and the cues, shrunk.
- **Not as asked.** A scanner that isn't in All can't test Each laser: out of All, it is out of E, so it has no Each laser lane; in All, Unison's All reaches it from every zone. So `each-laser-counts-for-the-audience-test` counts the scanner's own group alone, and the audience property also checks each map's lane against that map's routing. With `rig-map` returning the map's own lanes, that check fails in 189 of the 300 worlds of the default seed, and the any-map check alone fails in none of them.
- **The checks, once, on `5d1ee036`'s tree:** unit 2,572 tests, 624,984 assertions, 0 failures; the headless UI suite 500 tests, 3,340 assertions, 0 failures (12 min); kondo 0 errors, 0 warnings; reflection passed, at its baseline; `ZONES_FUZZ_SEEDS=200` over `no-zone-reaches-more-than-it-did-test`, `audience-rule-matches-what-the-routing-reaches-test` and `composition-holds-from-1-to-100-lasers-test`, 1,600 assertions, 0 failures.

## 5. State placement

| Key / path | Phase | Lives in | Written by | Undo / dirty |
|---|---|---|---|---|
| NEW `[:zone-maps id :past-lanes]`: a ref, or nil for nowhere | ZV2 | document: the show's `content.edn` (`persistent.clj:89`) | NEW `:zone-maps/set-past-lanes`; `:zone-maps/duplicate` copies it (`events/handlers/zone_maps.clj:81-89`); `refs/replace-refs` re-targets it (`refs.clj:423-435`) | yes / yes (`history.clj:68-71, :89, :391`) |
| Unison's `:past-lanes :all` | ZV2 | derived, never saved (`zone_maps.clj:28-33`) | – | – |
| NEW routing `:past-lanes` | ZV2 | runtime, each tick's snapshot (`rig.clj:413-452`) | the show clock, through `cached-routing` (`rig.clj:466-474`) | no |
| `[:zones :labels]`, now the zones' names | ZV3 | document (`persistent.clj:90`) | `:zones/set-label`, which refuses a taken name | yes / yes (`history.clj:90, :392`) |
| NEW built-in `:map/each-laser` | ZV4 | derived, never saved; its lanes from E | – | – |
| `[:zone-map :active] :map/each-laser` | ZV4 | saved with the show, live (`persistent.clj:76`; `01:93`) | the map pads and Use now, as today | no / no |

### 5.1 What a show saved since Z4 looks like afterwards
Nothing is migrated: a show saved at or before `426648c2` opens with its data as saved, not unsaved, with no notice (`zone-shows-open-as-saved-test`).

| The show has… | After |
|---|---|
| no zones (the legacy fixtures) | the same (`legacy-shows-test`) |
| a target or step that names both halves of a laser (one laser, or the split middle) | ZV1: drawn in each half, 2P + 2 points |
| zones past the lanes of the map in use (C or later under Left / Right or Odd / Even) | ZV2: dark under that map; the map editor, the chips and the menu, the timeline's chips, the pattern window and the vibe lint say so |
| one of your maps with fewer lanes than the zones it is used with | ZV2: those zones dark unless an override sends them; setting Past the lanes sends the rest |
| Unison; a copy of Unison (lanes `[:all]`, no `:past-lanes`) | ZV2: Unison the same; the copy shows only zone A on All, warned, and Past the lanes: All gives the old look |
| a Shift over A–D (a pattern, or a Zone shift reaction) | ZV2: kept as saved, so C and D are dark half its steps under 2-lane maps, warned; only new ones start on A–B |
| a step grid with rows C or later | ZV2: those rows silent under 2-lane maps |
| zone labels | ZV3: read as names, "Beams"; two zones that share one read "Beams (A)", "Beams (B)" until one is renamed |

A show saved by this build may hold `:past-lanes` (ZV2) and `:map/each-laser` (ZV4). An older build ignores the first and opens the second as Left / Right (`zone_maps.clj:104`); the owner doesn't need older builds to work.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from (file:line) | Pure? / undo label |
|---|---|---|---|
| NEW `:zone-maps/set-past-lanes {:map id :target ref-or-nil}` | ZV2 | the NEW Past the lanes chip, in the map editor (`zone_maps_panel.clj:232-298`) | pure, through `edit-map` and `lane-ref` (built-ins refused); "Edit Zone Map"; refused under the show lock |
| `:zone-maps/duplicate {:map id}` | yes, `events/handlers/zone_maps.clj:81-89` | `zone_maps_panel.clj:259-263` | pure; now copies `:past-lanes` |
| `:zones/set-label {:zone :label}` | yes, `:40-48` | `zone_maps_panel.clj:56-60` | pure; ZV3 refuses a taken name with a notice (`events/helpers.clj:73`), and then nothing else changes |

No new effect, and no I/O: every change is a pure handler or a view.

## 7. Data examples and invariants

### 7.0 The pin's fixture (ZV0)
```clojure
;; test/laser_show/routing/zone_shows/zones.edn, as project-files writes it (an excerpt)
{"content.edn"
 {:chains {:cue-chains {[0 0] {:items [<circle → :zone/a> <→ :zone/b> <→ :zone/c> <→ :zone/d>]}
                        [1 0] {:items [<circle → [:zone/a :zone/b]>]}
                        [2 0] {:items [<circle>] :zone-patterns [<Shift A–D, 1 a beat: 426648c2's preset>]}
                        [3 0] {:items [<circle>] :zone-patterns [<step grid, rows A B C, steps [A] [] [B] [A B] [C] [A B C]>]}}}
  :zone-maps {:map/custom-1 {:name "Quad" :lanes [:auto/left :auto/right] :overrides {:zone/c :auto/center}}
              :map/custom-2 {:name "Unison copy" :lanes [:all] :overrides {}}}
  :zones {:labels {:zone/a "Beams"}}}
 "project-metadata.edn" {:zone-map {:active :map/left-right} …}}
;; Played on the legacy rig (E = p1 p2 p3, p2 the split middle) and on one laser, under
;; :map/left-right, :map/odd-even, :map/unison, :map/custom-1 and :map/custom-2.
```

### 7.1 ZV1: both halves
| Rig | A cue's frames (A: one picture) | Today | After ZV1 |
|---|---|---|---|
| 1 laser, Left / Right | `{[:zone/a :zone/b] A}` | A whole, once: P points, 0 halves | A in `:L` and in `:R`: 2P + 2, 2 halves |
| 1 laser | `{:auto/left A :auto/right A}` (one object) | whole, once | once in each half |
| 1 laser | `{[:all :zone/a] A}` | whole, once | whole, once: whole wins |
| 3 lasers, `:split` | `{[:zone/a :zone/b] A}` | p1, p2, p3 whole | p1, p3 whole; p2 in each half (Q-ZV5 A) |
| 3 lasers, `:both` | the same | p2 whole | p2 whole |
| 1 laser, a safe box 0.04 wide (no halves) | `{[:zone/a :zone/b] A}` | whole, once | whole, once, and `:no-room?` |

```clojure
(compose/cue-plan {[:zone/a :zone/b] A} one-laser :p1 false)
;; today {:L [] :whole [A] :R []}        ZV1 {:L [A] :whole [] :R [A]}
;; zone-shows-test's rows after ZV1 (each :now is the digest the phase records, sheet checked)
{[:one-laser :map/left-right [1 0] 0.0 :p1] {:why :both-halves :now {:points … :hash … :regions 2}}
 [:legacy :map/left-right [1 0] 0.0 :p2]   {:why :both-halves :now {…}}}   ; p1 and p3: unchanged
```

The fit guard on a picture drawn twice, at 25 kpps with a 20 fps minimum (budget 1,250). Computed from the formulas (`fit_guard.clj:49-61, :196-209`; `compose.clj:149-157`), not measured:

| Picture (points) | Once, whole | Twice: 2P + 2 points | Cue ⚠ (before the guard) | After the guard |
|---|---|---|---|---|
| 500 | 50 fps | 1,002: 25 fps | no | as it is |
| 625 | 40 fps | 1,252: 19.97 fps | yes | thinned to 1,250: 20 fps |
| 800 | 31 fps | 1,602: 15.6 fps | yes | thinned 22 % to 1,250: 20 fps |
| 1,041 | 24 fps | 2,084: 12.0 fps | yes | the 60 % floor, 1,251: 19.98 fps, LOW FPS |
| 1,200 | 20.8 fps | 2,402: 10.4 fps | yes | the floor, 1,442: 17.3 fps, LOW FPS |
| 2,000 | 12.5 fps, thinned to 20 | 4,002: 6.2 fps | yes | the floor, 2,402: 10.4 fps, LOW FPS |

**Invariants:** a laser draws each (cue, key) at most once in each region, and each picture at most once in each region; a whole entry wins, and a picture with one is drawn once, whole; a laser still has at most 2 halves; its points are each picture's points once per region it's in, plus 2 per join; a `:both` picture lies inside the halves `region-fits` makes from the safety limit (`rig.clj:360-378`), and the safety stage still runs last (`multi_engine.clj:242-244`), so no light reaches past the limit or into a blocked area; a key that reaches no laser's two halves routes exactly as before.

### 7.2 ZV2: no wrapping
```clojure
{:id :map/left-right :name "Left / Right" :lanes [:auto/left :auto/right] :overrides {} :built-in? true}   ; built in: past B, nowhere
{:id :map/unison :name "Unison" :lanes [:all] :past-lanes :all :overrides {} :built-in? true}
{:map/custom-1 {:name "Quad" :lanes [:auto/left :auto/right] :overrides {:zone/c :auto/center} :past-lanes nil}}  ; yours, saved
{:map :map/unison :lanes [:all] :overrides {} :past-lanes :all :refs {…} :outputs {…}}  ; the routing a tick carries
```

| Map | Zones | Today | After ZV2 |
|---|---|---|---|
| Left / Right | A B C D E | Left Right Left Right Left | Left Right – – – |
| Unison | A Z AA | All All All | All All All |
| Quad (override C → Center) | C D | Center Right | Center – |
| `{:lanes [:auto/left nil]}` | B D | – – | – – |
| a copy of Unison saved before (`{:lanes [:all]}`) | B | All | –, warned |
| `{:lanes [:graphics] :past-lanes :all}` | Q | Graphics | All |

What `map-warnings` says, with A, B and D in use:
- `{:lanes [:auto/left :all]}`: "Zone D goes nowhere: this map has 2 lanes. Give it a lane or an override, or set Past the lanes." Today: nothing.
- Left / Right (built in): "Zone D goes nowhere: Left / Right has 2 lanes. Duplicate it to send D somewhere."
- `{:lanes [:auto/left nil]}`: "Lane 2 is empty: zone B goes nowhere." (today "zones B, D"), then D's line.
- `{:lanes [:auto/left :graphics] :past-lanes :graphics}`, Graphics with no laser: "Lane 2 (Graphics) has no projector: zone B goes nowhere." and "Past the lanes (Graphics) has no projector: zone D goes nowhere."

What plays where, for a show with zones A–D under a 2-lane map:

| Content | Today (wrapping) | After ZV2 |
|---|---|---|
| a picture in each of A–D, 2 lasers | p1: A and C overlaid; p2: B and D | p1: A; p2: B; C and D dark |
| the same, 1 laser | left half: A + C; right half: B + D | left half: A; right half: B |
| the same, 3 lasers (split middle) | p1: A + C; p2: A + C left, B + D right; p3: B + D | p1: A; p2: A left, B right; p3: B |
| the same, under Unison | every laser: A–D overlaid | the same (Q-ZV1 A) |
| Chase over A–D | Left, Right, Left, Right | Left, Right, dark, dark |
| Shift over A–D, a picture in A | Left, Right, Left, Right | Left, Right, dark, dark |
| Alternate over A–D | A C ⇄ B D: Left ⇄ Right | the same places; C's and D's pictures dark |
| a step grid with rows A–C | C lights Left | C silent |

Swap A ⇄ B and an override C → Center play as before.

```clojure
;; zone-shows-test's rows after ZV2 (illustrative)
{[:legacy :map/left-right [0 0] 0.0 :p1]  {:why :past-the-lanes :now {…}}   ; A + C overlaid → A
 [:legacy :map/left-right [2 0] 7.25 :p3] {:why :past-the-lanes :now nil}   ; step 7 is D: nothing reaches p3
 [:legacy :map/custom-2 [0 0] 0.0 :p1]    {:why :past-the-lanes :now {…}}}  ; the Unison copy: A alone
```

**Invariants:** a zone has a lane only by its place (i < n), an override or `:past-lanes`, never by wrapping; for every built-in map, zone and rig, what a zone reaches after ZV2 is a subset of what it reached before, and under Unison the same (`no-zone-reaches-more-than-it-did-test`); Unison sends every zone to All (spec invariant 10, kept); the routing, the preview, the cue warnings and the audience rule read one rule, `targets/zone-lane`, so a zone counts as reaching the crowd exactly when some map draws it there; opening a show saved since Z4 rewrites none of its data.

### 7.3 ZV3: names
| Labels | What | Today | After ZV3 |
|---|---|---|---|
| `{:zone/a "Beams"}` | `ref-name :zone/a` | "A · Beams" | "Beams" |
| the same | `target-text [:zone/a :zone/b]`, Left / Right | "A + B → Left + Right" | "Beams + B → Left + Right" |
| `{:zone/b "Fans"}` | the badge of A, B, C | "A–C" | "A Fans C" |
| `{:zone/a "Beams" :zone/b "Beams"}`, saved before | `ref-name` of A, B | "A · Beams", "B · Beams" | "Beams (A)", "Beams (B)" |
| `{:zone/a "Beams"}` | `:zones/set-label :zone/b "beams"` | set | refused: "Zone A is already called Beams" |
| `{}` | `:zones/set-label :zone/b "a"` | set | refused: "A is already a zone" |
| copied where A is "Beams", pasted where A is "Fans" | the pasted cue's target | `:zone/a` | `:zone/a`, which reads "Fans" |

**Invariants:** no saved data changes shape: refs stay `:zone/<letters>` and names stay `[:zones :labels]`; a zone's place, and so its lane, never depends on its name; a name set from now on is unique in the show (trimmed, any case) and is no other zone's letters; an unnamed zone reads its letters everywhere, and a named one its name everywhere but the map editor's row, which shows both.

### 7.4 ZV4: scale
| E | Each laser's lanes | Zone A | Zone C | Zone CV (place 100) | Zone CW (101) |
|---|---|---|---|---|---|
| p1 | `[:auto/left :auto/right]` | the left half | – | – | – |
| p1 p2 p3 | `[:auto.laser/p1 :auto.laser/p2 :auto.laser/p3]` | p1 | p3 | – | – |
| p1 … p100 | 100 lanes | p1 | p3 | p100 | – |

The shared rig (Q-ZV7: "most of them would have the same 'zone'"): 100 lasers, Front p1–p45, Mid p41–p70 (so p41–p45 are in both), Back p71–p100, and a map `{:lanes [:front :mid :back]}`:

| Cue | p1 | p43 | p60 | p100 |
|---|---|---|---|---|
| `{:zone/a A}` | A, whole | A | – | – |
| `{:zone/a A :zone/b B}` | A | A + B, overlaid | B | – |
| `{[:zone/a :zone/c] A}` | A | A | – | A |
| `{:all A}` | A | A | A | A |

**Invariants:** the fold, composition and cue-warning properties hold at 1, 2, 3, 8, 24 and 100 lasers; on the shared rig a zone reaches exactly its lane's lasers, whole, and each of them draws a picture at most once; under Each laser, zone i goes to the (i+1)-th laser of E, and a zone past E goes nowhere.

## 8. Tests and fixtures

Each phase's named tests are in §4. The fixtures are ZV0's (`test/laser_show/routing/zone_shows/`), the legacy shows' (`test/laser_show/routing/legacy_shows/`, unchanged), NEW `laser-show.test-support.rigs` (ZV4), and the UI fixtures `with-toolkit` (once) and `with-app` (each) (`test/laser_show/ui_test/fixtures.clj:19, :58`). The seeded tests use fixed default seeds, with `ZONES_FUZZ_SEED` and `ZONES_FUZZ_SEEDS`, and get a 200-seed sweep before merging. The `^:performance` probe runs only through `:test-timing`, when no lane is running.

## 9. Questions for the owner

**Answered 2026-12-03.** Q-ZV1 to Q-ZV6: the ★ (A), by the rule "you only need to answer the ones where you disagree" (`plans/2026-11-19-zones/10-questions.md@e842569c:5`). Q-ZV7: none of A–C, in the owner's words "don't worry abt a nice ui for 100 projectors, since most of them would have the same 'zone'". So ZV4 builds the Each laser map (Q-ZV4 A), the scale tests at 1, 2, 3, 8, 24 and 100 lasers (one rig with most of its 100 lasers in a few shared groups and zones) and the timing probe; A's UI is later work (§10). The owner then asked for the work to be built.

**Q-ZV1 · Unison once zones stop wrapping.** **Answered A.** Its one lane is All (`zone_maps.clj:33`), and only wrapping sends B, C… there.
- **A ★** A map field, `:past-lanes`: where the zones past a map's lanes go. Unison's is All; Left / Right's and Odd / Even's is none; a duplicate copies it; your maps can set it ("Past the lanes" in the map editor). Unison keeps every zone on All (spec invariant 10). One more field in your saved maps.
- **B** Unison is special-cased by its id. No saved field, but a duplicate of Unison sends only zone A to All.
- **C** Unison sends only zone A, as Q-Z1 C reads literally. Invariant 10 goes, and so do the "doesn't move under Unison" texts (`zone_patterns.clj:342-343, :388-389`).

**Q-ZV2 · Shows built with wrapped zones** (saved since Z4, using zones past a map's lanes). **Answered A.**
- **A ★** They go dark there, with the warning, and the author maps them, as Q-Z1 C says. No migration: the files open as saved (§5.1).
- **B** Converted on open: in each of your maps, a zone the show uses past the lanes gets an override to the lane it wrapped to. Built-in maps can't hold overrides, so under those it goes dark anyway, unless the open also makes copies of them.
- **C** Shows saved before keep wrapping, through a saved `:wrap?` flag per show that the author turns off.

**Q-ZV3 · Where "goes nowhere" shows.** **Answered A.**
- **A ★** Where authors work: the map editor's warnings, the Target chip and menu ("C → nothing ⚠"), the cue and timeline editors (the timeline's compact chips gain ⚠), the pattern window and the vibe lint. Not on the live map pads.
- **B** Also on the map pads: a ⚠ on a pad whose map sends a zone the show uses nowhere.
- **C** Also a toolbar chip while a playing cue draws into a zone that goes nowhere.

**Q-ZV4 · The defaults built for wrapping.** **Answered A.** Shift's preset, and so the Zone shift reaction, is A–D (`zone_patterns.clj:121`, `vibes/reactions.clj:76-77`), and a step grid made from Every laser gets one zone per laser (`step_grid.clj:259-273`).
- **A ★** Shift and Zone shift start on A–B, and a built-in **Each laser** map is added (lane k is E's k-th laser; one laser, its halves), so a show's zones have somewhere to go on any rig. On two places a Shift is a Swap, so a new Zone shift does what Zone swap does until the author adds zones.
- **B** A–B, and no new map.
- **C** As many zones as the map in use has lanes when the pattern is made: A–B under Left / Right, A–D under a 4-lane map.
- **D** Keep A–D: they warn at once under the 2-lane maps.

**Q-ZV5 · Drawing twice, beyond one laser.** **Answered A.**
- **A ★** The split middle laser of an odd rig draws twice too, once in each half, as Q-Z2 B says of any laser whose two halves a target names. A whole entry (All, Center, a custom group) still wins, and the picture is drawn once, whole. A `:both` middle is unchanged.
- **B** Only a one-laser rig draws twice; the split middle still draws such a target once, whole.

**Q-ZV6 · What a free name is.** **Answered A.**
- **A ★** A name shown in place of the letters. The zone stays `:zone/a` underneath and keeps its place, so the first zone is still lane 1. Names are unique in a show. A cue pasted into another project keeps its places: zone A there, by that show's name. No saved-format change.
- **B** Truly free zones, with ids of their own and an order you edit: a saved-format change and a migration, 3–5 days (§10).
- **C** As A, but a pasted cue matches zones by name, making a zone when the other show has none of that name.

**Q-ZV7 · From 1 to over 100 lasers on screen.** **Answered: none of these** (2026-12-03): "don't worry abt a nice ui for 100 projectors, since most of them would have the same 'zone'". The layouts weren't given, so ZV4's shared rig is front, middle and back groups of neighbours (§7.4). Please also tell us the layouts you run (a line on a truss, sides + center, front and back, audience scanners): they set ZV4's test rigs' groups, and which built-in maps come after Each laser.
- **A ★** Compact cards past 12 (a small thumbnail, the meter as a dot: R-14), the strip scrolling, Shift+Alt+←/→ moving a card 10 places, and the lasers in a submenu in the Target and copy menus. Was ZV4's; now later (§10).
- **B** Past 24 lasers, a table of lasers instead of cards.
- **C** A Wall of every laser's thumbnail, and a stage map in 2-D (needs/08 R-14 and its stage map).

## 10. Out of scope / alternatives considered

- **Truly free zone ids** (Q-ZV6 B), 3–5 days. Zones would get ids of their own and a stored order (NEW `[:zones :order]` and `[:zones :names]`), with a migration of every `:zone/<letters>` in the ref places (`refs.clj:5-21`), the history's zones root (`history.clj:90, :392`), every use of the place (§1.3) and a rule for pasting between shows. A letters-only name would read as a place (`targets.clj:60-63`), so the ids need a digit or a hyphen. Not chosen: positions still pick lanes, so names over letters give what Q-Z6 B asks for.
- **Unison by its id** (Q-ZV1 B), **converting wrapped zones on open** (Q-ZV2 B) and **a per-show wrap flag** (Q-ZV2 C): see §9.
- **Two contributions for a both-halves key**, instead of one with `:both`: the same frames, but "each key once" could no longer count keys. **Dropping a `:both` picture on a laser with no room for halves**, as half-only content is dropped: a tiny safe area would go dark where it drew before, so it is drawn whole instead.
- **Each laser through positional refs** (NEW `:auto.place/<k>`): Pin (`targets.clj:120-125`) would save them into shows. Its lanes are each laser's own ref instead.
- **Later (Q-ZV7, 2026-12-03): the UI for big rigs.** Compact cards past 12 (a 28 px thumbnail, the meter as a dot: needs/08 R-14, `08-rig-setup-ux-future.md:127-130`; the address, driver line and fit note in the card's tooltip, `rig_strip.clj:330-337, :391-454`); Shift+Alt+←/→ moving a card 10 places, with `:rig/nudge-projector` (`events/handlers/rig.clj:44-53`) moving |delta| places; the lasers in a "Lasers ▸" submenu of the Target and Combine menus (`target_control.clj:51-174`) and of Copy to… (`safety_editor.clj:258-275`); one AnimationTimer for every rig thumbnail, which skips those off screen (`clock_view.clj:86-104`, `preview.clj:299-331`). The owner: "don't worry abt a nice ui for 100 projectors, since most of them would have the same 'zone'".
- **A virtual flow for the strip** (only the visible cards made): the group rows line up with the cards in one grid (`rig_strip.clj:552-602`), which a flow would split.
- **An index of each laser's entries in the routing**, now: it waits for the probe (rule 9).
- **Later:** thirds, quarters and other maps that grow with the rig (Q-ZV7); a Wall and a stage map (needs/08); the zones plan's owed real-projector checks (`00:4`); the live-performance plan's big-rig stage view (`plans/2026-11-21-live-performance-ux/designs/E-stage-view.md:113`).
- **Replace or refactor (rule 12):** every change is a refactor in place; nothing is replaced.

## 11. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| ZV0 | `zones-revisions/zv0` | `test/laser_show/routing/zone_shows/`, `zone_shows_test.clj`; two `defn-` in `legacy_shows_test.clj` | `zone-shows-test`, `legacy-shows-test` | – |
| ZV1 | `zones-revisions/zv1` | `routing/compose.clj`; `map-frames-once`'s docstring; ZV1's tests in `compose_test.clj` | `compose-test`, `zone-shows-test`, `legacy-shows-test` | ZV0 |
| ZV2 | `zones-revisions/zv2` | `zone-lane`, `pin`, `goes-nowhere?` (`targets.clj`); `zone_maps.clj`; `rig/routing`; `refs.clj`; `zone_patterns.clj`; `events/handlers/zone_maps.clj`; `show_lock.clj`; the history labels; `lane-note`, `map-warnings` (`subs.clj`); `zone_maps_panel.clj`; `step_grid_editor.clj`; the `:past-lanes` scope and compact chip (`target_control.clj`); `nowhere-rows` (`vibes/library.clj`) | ZV2's (§4) | ZV0 |
| ZV3 | `zones-revisions/zv3` | the names in `targets.clj`; the display sites of §1.3; `handle-set-label` | ZV3's (§4) | ZV2 |
| ZV4a | `zones-revisions/zv4` | `test_support/rigs.clj`, `scale_test.clj`, `scale_timing_test.clj` | ZV4's (§4) | ZV1 (its scale test checks ZV1's rule) |
| ZV4b | `zones-revisions/zv4` | the Each laser built-in (`zone_maps.clj`), `map-lanes` (`rig.clj`), `zone-map` (`subs.clj`), the audience rule (`vibes/library.clj`) | ZV4's (§4) | ZV2, ZV3 |

- **Side by side:** ZV1, ZV2 and ZV4a, once ZV0 is in; ZV4a is rebased onto ZV1 before it merges. ZV1 and ZV2 both edit `compose_test.clj` (different tests) and both add rows to `zone-shows-test`'s `expected-changes`: the integrator merges the rows. ZV2 and ZV3 touch different functions of `target_control.clj`.
- **One after another:** ZV3 after ZV2, since they share `targets.clj`, `zone_maps.clj`, `zone_patterns.clj`, `subs.clj`, `vibes/library.clj`, `zone_maps_panel.clj`, `target_control.clj` and `events/handlers/zone_maps.clj`. ZV4b after ZV2 and ZV3 (`zone_maps.clj`, `rig.clj`, `subs.clj`, `vibes/library.clj`).
- Each lane names its new test helpers uniquely (AGENTS.md). One integrator merges the lanes, runs the full unit and UI suites once on the merged tree, and runs the timing probe last, alone on the machine.
