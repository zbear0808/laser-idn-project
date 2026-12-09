# As built: review fix round (test-pyramid-followups/fixes)

Branch `test-pyramid-followups/fixes`, base `test-pyramid-followups/integration` @ `5b2b53f4`. Fixes from `review-quality-followups.md` (S1, N1, N5, N6), `review-desc-tier.md` (N1, N2, N3) and `review-target-zone.md` (F2, F3).

## Commits

| Commit | What |
|---|---|
| `54e8e194` | refactor(chains): `ensure-item-fields` moves from `events.helpers` to `animation.chains` (needed for S1, see Deviations) |
| `91864dd6` | fix(clipboard): an older build's clip is put in Z4's form once, in `<-system-text` (S1, N1) |
| `dbc3bd60` | test(desc): `desc/label-texts`; tech-debt/09 names `through-pipeline`'s two copies (N5) |
| `76c25b9d` | refactor(vibes tab): `tap-menu-section`, used by the menu and by vibes-test (N6) |
| `51ada979` | test(vibes): tables for the tap templates' words, the role headers and the checklist (desc-tier N2) |
| `e8cfc84f` | test(cue load): the warning is built by the clock's `cue-warnings` over compose's (desc-tier N1) |
| `156e03eb` | test(grid UI): the two pointers go into the ns docstring (desc-tier N3) |
| `0ceee9d9` | test(child context): the Map cycle's maps picker sees a new map (target-zone F3) |

## What changed

- **S1.** After `kf/filled`, `state.clipboard/<-system-text` converts each clip by `:type`:
  - `:cue-chain`: `cue-z4` on `:data`
  - `:cue-chain-items`: `items-z4` on `:items`
  - `:item-effects`: `effects-z4` on `:effects`
  - `:effects-cell`: `effects-z4` on `[:data :items]`

  If the conversion throws, the clip reads as nil, as foreign text does. One example is `{:type :cue-chain :data {:items 5}}`: before this change the paste handler threw on it.

  The four handler sites are gone: `grid.clj`'s `cue-z4`, `effects.clj`'s `effects-z4`, and `list.clj`'s `effects-z4` and `items-z4`. So is `helpers.clj`'s second empty check. `accepts?` now sees the converted clip, so a clip of selectors alone offers no Paste.
- **N1.** `handle-paste-from-clipboard` had one caller left. It is inlined into `effects.clj` as `with-clipboard` + `accepts?` + `fresh-ids`.
- **N5.** `desc/label-texts tree id` is in `test-support.desc`. It replaces vibes-desc's `cell-label-texts` and zones-desc's `warnings`. `plans/2026-12-04-tech-debt/09-test-suite.md`'s "Built early" line now names the two `through-pipeline` copies.
- **N6.** `views.tabs.vibes/tap-menu-section role hints` returns `{:header :entries [{:kind :text :hint}]}`. The view builds its menu items from it, and vibes-test's `tap-menu-texts` calls it instead of reading `@#'role-names`.
- **desc-tier N1.** `cue_load_desc_test`'s `clock-warning` builds the warning with `#'show-clock/cue-warnings`:
  - the snapshot holds a 3,000-point frame, with or without `:item-points` meta;
  - the routing is `rig/routing` of the test state.

  Compose makes `:item` and the clock rounds it, so renaming it breaks the editors' line in this test.
- **desc-tier N2.** These words are now pinned by a test:
  - every template's `[:kind :role :menu :name]`: `reactions-test/each-template-says-what-it-is-test`;
  - the checklist's four `[:step :text]`: `library-test/checklist-says-each-step-test`;
  - the role headers, and the entry a hint greys out: `vibes-desc-test/tap-menu-sections-name-their-role-test`.
- **desc-tier N3.** The two `testing` strings in `grid_test.clj` that only pointed to other tests are gone. Both pointers are now in the ns docstring, and the learn test's wrapper `testing` is dropped.
- **target-zone F3.** `unchanged-child-props-still-track-selection-and-maps-test` (renamed from `…-selection-test`) has a new block:
  - a Map cycle in `effect-parameter-editor`, shown in a Stage;
  - a new map is added to `[:zone-maps]`;
  - the `map-cycle-add` picker offers it.

## Tests run

- **Red runs:**
  - S1, before the fix: `clipboard-test` had 14 failures, 13 in `an-older-builds-clip-reads-in-z4s-form-test` (selectors kept; `accepts?` true for a selectors-only clip on `:effects-cell` and `:item-effects`) and 1 from the foreign text read as a clip.
  - After the fix and before the tests were re-pointed, the old handler tests failed: grid row 3, effects, and list (the clip sat in the slot unconverted).
- **Red checks** (the src change was reverted after each):
  - desc-tier N1: renaming `:item` to `:heaviest` in `compose.clj` and `show_clock.clj` fails 2 cue-load-desc tests.
  - F3: making `param-map-list` drop the new map fails its last 2 assertions.
- **Green, unit:**
  - clipboard, grid-, effects-, list-, helpers-, cue-chain-, projector-, step-grid-handlers, zone-patterns-handlers, faders: 235 tests, 1815 assertions.
  - reactions, library, vibes-desc, zones-desc: 59 tests, 637 assertions.
  - cue-load-desc: 3 tests. child-context-retention: 4 tests, 59 assertions.
  - comments-test and docs-test: 14 tests.
- **Green, UI (headless):** ui-test.clipboard-test (15 tests), ui-test.vibes-test (15), ui-test.grid-test (16).
- **Checks:** kondo `src test scripts --fail-level warning`: 0 errors, 0 warnings. Reflection check passed.

## Deviations

- **`ensure-item-fields` moved (`54e8e194`).** The review said S1 has no require cycle, but it does. `state.clipboard` → `state.migration` → `vibes.library` → `vibes.reactions` → `events.helpers` → `state.clipboard`. `vibes.reactions` and `vibes.faders`, which are pure dirs, required `events.helpers` only for `ensure-item-fields`, a pure item helper. It now lives in `animation.chains`, beside `fresh-ids`, and its 11 call sites were updated. This touched handler files outside the brief's list (`cue_chain`, `projector`, `step_grid`, `zone_patterns`): only the call and the require changed.
- **`vibes.engine` still requires `events.helpers`.** It uses `current-time-ms`. That isn't in the cycle, so it was left alone.
- **target-zone F2 is accepted, not fixed.** An older build's effects pasted into an item's effects list lose their Zone Selector's routing. A cue-items paste gives the item a `:target`, but an `:item-effects` clip has no item to carry one. Before Z4 the pasted selector did nothing either, and this only affects old clipboard text.
- **The selectors-only case now gets a notice.** A clip of selectors alone, read from the OS, now says "Nothing to paste here" (`with-clipboard` after a read). Before, the paste returned `{:state s}` with the clip in the slot. The handler tests assert the notice.

## Left

- `through-pipeline` ×2: tracked in tech-debt/09 P1 (`run-event`).
- `vibes.engine` → `events.helpers` (`current-time-ms`) is a pure dir requiring an events ns. It could be lifted the same way. Not done here.
