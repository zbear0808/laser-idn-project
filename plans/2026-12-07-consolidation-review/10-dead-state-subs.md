# 10 dead and test-only code: state / subs / events / dev / css

**Status:** Review (2026-12-08)   **Read at:** `998732ea` (branch `consolidation-review/review`)
**Scope:** the 48 rows of `dead-vars.tsv` under `src/laser_show/{state,events,dev,css}/**` and `subs.clj`. **Builds on:** 02 F5 (the extractors), 02 F6 and verify-b (the dead subs). Their findings are only cited here, not repeated.
**Method:** *Read* each var and its callers. *Ran* `rg` over `src dev test .agents docs plans .clj-kondo`, `git log -S` for each var and for each `subs/<name>` reader, and `git show` on the commits that removed the readers. No tests and no kondo runs: no claim here depends on a test's outcome.

## 1. Summary

| Class | n | Vars |
|---|---|---|
| A incomplete | 0 | none |
| B superseded | 7 | 6 subs (`project-file`, `preview-config`, `enabled-projector-services`, `selected-zone-group`, `zone-group-usage`, `show-list-rows`); `migration/zones-z2` |
| C test seam | 7 | `reset-state!`, `assoc-in-state!`, `get-registered-domains`, `set-folder-opener!`, `history/undo-label`, `redo-label`, `persistent/owned-paths` |
| D spec/API | 0 | none |
| E false positive | 27 | 24 `*-initial` (the `defstate` macro), `reload-all-styles!`, `reload-app-code!` (`requiring-resolve`), `save-state-debug!` (`resolve` in `dev/user.clj`) |
| F dead | 7 | `end-learn`, `ex/link-connected?`, subs `midi-enabled?`, `midi-channel-filter`, `osc-port`, `trigger-runtime`, `link-bpm` |

- **Lines that delete:** **~205 src** and **~35 test net** (−50 in `subs_test`, +~15 of moved helpers).
  - About 120 of the src lines are 02 F5/F6 (the subs and their extractors), counted once here.
  - What this report adds is about 85 src: `end-learn`, the two writers, the debug writer, `zones-z2`, `owned-paths`, `get-registered-domains` and `:fields`, and the kondo entries.
  - Renaming the writers changes **131 test call sites**, which is mechanical.
- **Features worth finishing:** none. Nothing in this area is half built. Each B row's replacement shipped and has its own tests.
- The script misses cascades. Three more subs die once their only readers go: `zone-group :1141`, `projectors-in-zone-group :1165`, `virtual-projectors-in-zone-group :1172` (verify-b). So do the private `show-title :2629` and the extractors `project-file`, `preview-config` and `link-bpm`. None of them is in the TSV, because each has a reader in its own namespace.
- Not safety-stage code, and no oracle.

## 2. Table

| file:line | var(s) | Class | Evidence | Recommendation | src / test lines |
|---|---|---|---|---|---|
| `state/domains.clj:33-638` | 24 `*-initial` (`timing-initial` … `recent-initial`) | E | *Read* `state/core.clj:243-289`: `defstate` emits `(def <name>-initial …)` for each domain, and the kondo hook (`.clj-kondo/hooks/laser_show/state/core.clj`) mirrors it. `config.edn:109` already exempts them (`:exclude-when-defined-by defstate`). Three siblings are read: `ui-initial` (`cue_chain.clj:54`, `effects.clj:94`), `config-initial` (`vibes/library.clj:33`) and `projector-ui-initial` (`multi_engine.clj:72`). | **Keep.** Each domain gets one uniform var. Dropping the unread 24 would make the macro emit a def for some domains only, for no lines saved: the defs are generated, not written. | 0 / 0 |
| `state/core.clj:154`, `:196` | `reset-state!`, `assoc-in-state!` | C | *Ran* rg: no `src`/`dev` caller. kondo bans both in `src` (`config.edn:116-125`). 66 and 65 test uses, most of them in `menu_file_handlers_test`, `multi_engine_test` (35 each), `show_clock_test` (22) and `show_time_test` (15). Each is one line over `swap-state!` (`swap-state! (constantly s)`, `swap-state! assoc-in p v`), which tests already call 108 times. `config.edn:207` still exempts `reset-state!` in `events.core`, which calls only `reset-state-vals!` (`core.clj:217`): the exemption is stale. | **Delete.** Rewrite the call sites mechanically to `state/swap-state!`, so no test-support helper is needed. Drop the two `:discouraged-var` entries, the stale exemption, `docs/CLJFX_STATE_MANAGEMENT.md:264`'s mention and `core.clj:253`'s. | −22 src, −7 kondo / ±131 sites |
| `state/core.clj:235` | `get-registered-domains` | C | One test, `persistent_test.clj:285` `test-obsolete-domains-removed`, checks that `:cues` and similar keys aren't registered. The registry's `:fields` (`core.clj:231-233`) has no reader at all (*Ran* rg `:fields`: no `state/` hit). | **Delete.** Store only `:initial` in `register-domain!` (drop its `field-specs` arg). The test reads `(domains/build-initial-state)`'s keys instead, which pins the same thing. | −8 src / ±2 test |
| `state/core.clj:291-320` | `save-state-debug!` (+ private `debug-output-dir`, `timestamp-formatter`; `pprint`, `LocalDateTime`, `DateTimeFormatter` imports) | E | Read only through `(resolve 'laser-show.state.core/save-state-debug!)` at `dev/user.clj:328` (a 16-line wrapper), since `ade690a6` (2026-02-01). 08 § 6 says "the debug writer goes". 05 F12 suggests calling it directly. | **Move to `dev/user.clj`.** It is a REPL tool shipped in the app jar. Its body (≈8 lines: `pprint` the raw state to `debug-output/state-debug-<ts>.edn`) replaces the wrapper. Do it with 05 F12 (area 05 owns `dev/user.clj`). | −32 src, dev ≈ −6 net / 0 |
| `state/extractors.clj:151` | `link-connected?` | F | No caller anywhere (verify-b). Tech-debt 11 P2 lists it too. | **Delete** with 02 F5. | −8 / 0 |
| `state/history.clj:475`, `:480` | `undo-label`, `redo-label` | C | 99 and 2 test uses: tests read the label an edit leaves. Their siblings `can-undo?`/`can-redo?` have src callers (`handlers/history.clj:160`, `:174`). `subs.clj:120-128` copies them on purpose. Those subs read the two stacks by path, so a `:transaction` change during a drag (`domains.clj:614`) doesn't re-run them. Reading `:history` through `history/undo-label` would make the subs re-run then. | **Keep public.** They are the domain's query, next to the two it ships. Moving them to test-support saves 8 lines and splits the domain's reads. (Same call as 02 F13 and 08.) | 0 / 0 |
| `state/migration.clj:144` | `zones-z2` | B | Replaced by `zones-z2-show` (`:155`, read by `persistent.clj:333`) and `zones-z2-rig` (`:164`, read by `rig_file.clj:254`, `:382`) in `39bde4d5` (2026-11-20, zones ZR). Its own docstring says so. 10 calls in `migration_test.clj:76-171` pin the composed Z2 conversion. | **Move to test.** Make it a private `z2` in `migration_test`: `(if (migration/old-hardware? hw) (merge (migration/zones-z2-show s hw) (migration/zones-z2-rig (select-keys s [:projectors :virtual-projectors]))) s)`. The `if` keeps `:167`'s `identical?` check. The tests pin the halves that src runs. | −10 / +5 |
| `state/persistent.clj:177` | `owned-paths` | C | Only `rig_file_test.clj:50-53` reads it. The test checks that `rig-file/rig-paths` (`rig_file.clj:24`, hand-written) equals the mapping's `:owner :rig` paths. `rig_file` can't derive the list itself, because `persistent` requires `rig-file` (`persistent.clj:22`). `all-path-specs` stays: `:246` reads it. | **Move to test.** Inline it in `rig_file_test` over the public `persistent-state-mapping`, which `:54` already reads. (Alternative: derive each path's `:owner` in persistent from `rig-file/rig-paths` and drop the hand marks and the test. That removes the copied list, for ~same lines. It's the owner's call: the marks document the mapping.) | −5 / +3 |
| `subs.clj:106` | `project-file` (+ `ex/project-file :172`) | B | Its reader, File > Export…, went in `81543135` (2026-11-23). The title bar reads only `project-dirty?` (`title_bar.clj`). | **Delete** (02 F6). | −6 / 0 |
| `subs.clj:145` | `preview-config` (+ `ex/preview-config :78`) | B | Replaced by the pane's measured `:width`/`:height` and `preview-grid-layout` (`subs.clj:855`) in `e3d6d1b6` (2026-11-19). | **Delete** (02 F6). | −6 / 0 |
| `subs.clj:920` | `enabled-projector-services` | B | Its reader, `device-discovery-panel`, went with the device list in `bc8a9e23` (2026-11-19, the Projectors tab's cards). Its docstring says so. | **Delete**, with `subs_test.clj:2646-2652`. | −8 / −7 |
| `subs.clj:1158` (+ `zone-group :1141`) | `selected-zone-group` | B | Replaced by `selected-target-group` (`subs.clj:1816`) in `93c534e4` (2026-11-19). `zone-group`'s only reader is `:1163`. | **Delete** both. | −18 / 0 |
| `subs.clj:1189` (+ `:1165`, `:1172`) | `zone-group-usage`, `projectors-in-zone-group`, `virtual-projectors-in-zone-group` | B | Replaced by `ref-usage` (`subs.clj:1418`) in `23639b85` (2026-11-20). The two `*-in-zone-group` subs feed only it. | **Delete**, with `subs_test.clj:1038-1050` and `:1755-1768` (keep the `zone-groups-tab-list` block). Drop it from `plans/2026-11-25-manual-checks.md:201`. `ref-usage` is pinned by `reference-ref-usage` (`subs_test`). | −32 / −28 |
| `subs.clj:1850`, `:1862`, `:1886` | `midi-enabled?`, `midi-channel-filter`, `osc-port` | F | Added in `6928e695` (2026-01-17). *Ran* `git log -S'subs/<name>' -- src`: never read. The settings cards read the whole config (`midi_settings.clj:59-63`, `osc_settings.clj:63`). | **Delete.** | −18 / 0 |
| `subs.clj:1940` | `trigger-runtime` | F | Added in `23fc7cc9` (2026-10-18), never read by any `subs/` caller. Tech-debt 11 leaves it to 05 QW5 (`11-subs-by-domain.md:72`). | **Delete** with the subs batch. The domain stays: `vibes/refs.clj` and `handlers/triggers.clj` use it. QW5 then drops only the dead keys. | −4 / 0 |
| `subs.clj:1950` | `link-bpm` (+ `ex/link-bpm :166`) | F | Never read through `subs/`. The toolbar and Link settings read `link-status` (`toolbar.clj:185`, `link_settings.clj:128`). | **Delete** (02 F5/F6). | −8 / 0 |
| `subs.clj:2634` (+ private `show-title :2629`) | `show-list-rows` | B | Replaced by `show-rows` (`:2644`) and the Shows table in `4bb3f3e3` (2026-11-25, S3). Its title sort is the table's job now (`timeline/shows.clj:462-481`, `shows_test`). | **Delete**, with `subs_test.clj:2837-2859`. | −15 / −23 |
| `events/handlers/input.clj:222` | `end-learn` | F | Written in `0fe3f454` (2026-11-24) and never called (*Ran* `git log -S'end-learn state'`: nothing). `cancel` (`:241-248`) inlines the same `(if (current? …) (over …))`. | **Delete**, and drop "end-learn," from the ns docstring (`:10`). | −8 / 0 |
| `events/core.clj:512` | `set-folder-opener!` | C | Its 5 test uses (`core_test.clj:804-813`, `addons_settings_test.clj:197-208`) stub the platform calls that `:system/open-folder` makes in a `future`. A test can't reach the private `!folder-opener`, and `with-redefs` of the private fns races the effect's thread in UI tests. | **Keep public.** Tech-debt 04 moves it into `events.effects.desktop` (`04-effects-namespaces.md:111`). | 0 / 0 |
| `dev/reload.clj:72` | `reload-app-code!` | E | Read by symbol: `events/core.clj:546` `dev-reload-fns`, through `requiring-resolve`, and by the `clojure-practice` skill. | **Keep.** | 0 / 0 |
| `css/reload.clj:38` | `reload-all-styles!` | E | Read by symbol in `events/core.clj:545` and `dev/user.clj:160`, and named in the `app-repl` skill (`SKILL.md:148`). | **Keep.** | 0 / 0 |

## 3. Clusters to decide

- **The dead subs (B ×6, F ×5, plus 3 cascades).**
  - Each B sub lost its last view in the Nov 19–25 rewrites: the Projectors cards, the Zone Groups tab, the Shows table, the preview sizing and File > Export. Their replacements are `selected-target-group`, `ref-usage` and `show-rows`, each with its own tests.
  - The F subs (`midi-enabled?`, `midi-channel-filter`, `osc-port`, `trigger-runtime`, `link-bpm`) never had a reader.
  - There is nothing to finish. **★ Delete** all 14 with their 3 test blocks and 4 extractors: −120 src / −58 test.
  - This is 02 F6 + F5. Tech-debt 11 P2's list is stale, so it should point here.
- **The direct writers `reset-state!` and `assoc-in-state!` (C).**
  - They exist only for tests, and kondo bans them in src already.
  - **Option 1:** rewrite the 131 call sites to `swap-state!`, which tests already use 108 times. Cost: one sed-able commit across 12 test files, which will conflict with any open 06/07 test lane. Gain: 22 src lines, the 6-to-4 shrink of the "direct writer" API, and 7 kondo lines.
  - **Option 2:** keep them. Cost: nothing.
  - **★ Option 1**, landed after the test lanes. Either way, remove the stale `reset-state!` exemption in `config.edn:207` now.
- **`save-state-debug!` (E).** A dev REPL tool living in the shipped `state/core.clj`. **★ Move** its 8-line body into `dev/user.clj` in place of the `resolve` wrapper: −32 src. The other choice is to delete both, as 08 § 6 suggests. That's for the owner: does anyone still dump state this way? Nothing in `.agents/skills/` or `docs/` names it.
- **`zones-z2` (B) and `owned-paths` (C).** Both are pure helpers that only tests compose. **★ Move** each into its test as a private helper. The tests keep pinning what src runs.
  - `owned-paths` has an alternative: derive `:owner` from `rig-file/rig-paths`. That removes the two-list sync, but the mapping loses its self-describing marks. Owner's call; it's worth S either way.

## 4. Order

1. **Now, independent, one commit:** `end-learn`; `get-registered-domains` plus the registry's `:fields`; `zones-z2` and `owned-paths` to tests; the stale `config.edn:207` `reset-state!` exemption. Run `migration-test`, `rig-file-test`, `persistent-test` and the input-handler tests.
2. **With 02 F5/F6 and tech-debt 11 P2, one owner:** the 14 subs and the 4 extractors. Land it before tech-debt 11 P3, which deletes `show-ids`, the one input of `show-list-rows`, so the order avoids a conflict. `multi_engine.clj:253` (`projectors-items`) is area 05's edit in F5, not this list's.
3. **With 05 F12 (`dev/user.clj`):** `save-state-debug!`.
4. **Last, after the 06/07 test lanes:** the `reset-state!`/`assoc-in-state!` rewrite, since it touches `show_clock_test`, `multi_engine_test` and `menu_file_handlers_test`. Then `clj -M:kondo --lint src test` for the removed `:discouraged-var` entries.
5. **Stays:** `set-folder-opener!` (tech-debt 04 moves it), the two reload fns, `history/undo-label` and `redo-label`, and the `*-initial` defs.
