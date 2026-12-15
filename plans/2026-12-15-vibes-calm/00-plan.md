# Vibes tab: one vibe at a time, in the pads' words

**Status:** Done (integrated on `perform-vibes/integration`, not landed; 2026-12-15)   **Last verified against:** a0080cee
**Depends on:** none   **Supersedes:** none   **Related findings:** simple-ux-review S5, "Tap reactions twice", "BED, FX set, Decay / Gate / Sustain are jargon"; ui-consolidation-review 07 U-4 (built by perform-calm P1); perform-calm (the sibling plan)

## Start here
The owner (2026-12-15) asked to simplify and consolidate Perform and Vibes, and approved the work up front; all §11 questions are answered ★. Built in a lane beside `plans/2026-12-15-perform-calm/00-plan.md`; shared lane rules in `plans/2026-12-15-perform-calm/brief-lanes.md`. **The Controls panel's move is the perform lane's** (it deletes `vibe_controls.clj` and its mount, `views/tabs/vibes.clj:15,366`); this lane leaves those two lines alone.

**Integrated** on `perform-vibes/integration` (worktree `../laser-idn-worktrees/perform-vibes-integration`): both lanes and their fix rounds merged, master (`6f7df0f4`) merged in, and the integrator's consolidation `d6f02338` (role names in `library/role-names`, fader names in `faders/slot-names`, Perform's hint through `library/heard-roles`). Reviews: `plans/2026-12-15-perform-calm/review-perform.md`, `plans/2026-12-15-perform-calm/review-quality.md` and `plans/2026-12-15-vibes-calm/review-vibes.md`, no blockers, every should-fix done. The gate at `ed9aa683`: kondo (src test scripts, and dev), reflection, unit (3751 tests), the whole headless UI suite (636), the three dev-mode suites, `UNDO_FUZZ_SEEDS=200` and `VIBE_FUZZ_SEEDS=200`, `test-timing` alone on the machine: all green; CI run 49512799838 green on every job, macOS too. Then docs only: README's screenshots re-shot (`a0080cee`).

**Not landed:** the owner asked to stop short of master. To land: merge master in again, re-run the gate if a code commit came in, delete both plan folders (rule 11) as the last commit, and land exactly as the `integrate` skill says.

## 1. Current behaviour (file:line)
`views/tabs/vibes.clj:342-384`, counted on `tab-vibes.png`: about 60 clickable things.

| Part | Where | What |
|---|---|---|
| Checklist | `vibes.clj:18-27`, `library/checklist` (`vibes/library.clj:567-581`) | four steps, shown even when all are ✓ |
| Vibe list | `vibes.clj:44-95` | New vibe, One per grid row, the cards ("Shapes ●●○○ · now"), then ↑ ↓ Duplicate Delete |
| Controls and faders | `vibes.clj:366` → `vibe_controls.clj` | moved by perform-calm P1 |
| Editor header | `vibes.clj:181-205` | name, eight colour swatches, **Energy ●●○○ (four buttons)**, a **Tap reactions menu for VIBE**, "plays now", and the checkbox "Allow audience cells: cues that can reach the crowd may play in this vibe" |
| Slot tabs | `vibes.clj:207-229` | **six**: HIT, ACCENT, FLASH cue, BED, FX set, FLASH effects (`library/slots` `library.clj:161`) |
| Slot options | `vibes.clj:231-290` | HIT/ACCENT: Plays Decay/Gate/Sustain + a hint, Beats ½ 1 2 4 8, Order Shuffle/In order (10 buttons), then **a second Tap reactions menu**; FLASH: Solo; BED and FX set: a note |
| Picker | `vibe_picker.clj` | the cue or effects grid; unchanged |
| Lint | `vibes.clj:292-310`, `library/lint` (`library.clj:541-565`) | "BEFORE THE SHOW", its last row "0 of 5 controls learned" repeating the checklist (`library.clj:561-562`) |
| Rules of thumb | `vibes.clj:312-334` | seven sentences in a collapsed pane |

Energy (`:energy` 1–4, `library/new-vibe` `library.clj:200`, `set-energy` `:275-280`, `:vibe/set-energy` `events/handlers/vibes.clj:197`) changes nothing that plays: it is read only to draw dots (`vibe_strip.clj:9-24`, `vibes.clj:41`, `perform.clj:170`).

## 2. Root cause
The editor exposes the data model's six slots one to one, so FLASH (one key) and "what plays all through the vibe" each take two tabs; the pool's three settings (`:mode`, `:beats`, `:select`) are three button groups; the tap reactions of the VIBE key had no tab, so they got a menu in the header beside the slot's own. The list carries every list action as a permanent button. Energy was added as a label and never acquired a meaning.

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| `:vibe/set-slot` (`events/handlers/vibes.clj:144`), `[:ui :vibes :slot]` | the four tabs and their two-way switch pick one of the same six slots: no handler or state change |
| `tap-menu`, `tap-menu-section`, `role-reactions` (`vibes.clj:137-179`) | one per tab: HIT `[:hit :any]`, ACCENT `[:accent :any]`, FLASH `[:flash :any]`, BACKGROUND `[:vibe]` |
| `library/set-role-option` (`library.clj:326`) | **NEW** `library/set-length` sets `:mode` and `:beats` through it, one edit |
| `:vibe/duplicate`, `:vibe/move`, `:vibe/remove`, `:vibe/make-from-rows` (`events/handlers/vibes.clj:189-194`) | the card's context menu and New vibe's split menu send the same events |
| `applied-value/applied-control` (`vibes.clj:198-205`) | the Allow audience box keeps it |

## 4. Changes per namespace

### V1 · Energy goes
- `vibes/library.clj`: drop `:energy` from `new-vibe` (`:200`) and the ns docstring (`:4`); delete `set-energy` (`:275-280`).
- `events/handlers/vibes.clj:197`: delete `:vibe/set-energy`; `events/show_lock.clj:24` and `events/handlers/history.clj:308` lose it.
- `subs/vibes.clj` `vibe-strip` (`:39-49`): no `:energy`. (`vibe-header`'s `:energy` is the perform lane's.)
- `views/components/vibe_strip.clj:23`: the chip text loses its dots; `views/tabs/vibes.clj:41` the card's; delete `energy-buttons` (`vibes.clj:121-132`) and `.vibe-energy` (`css/vibes.clj:264`). Leave `energy-dots` (`vibe_strip.clj:9`): `perform.clj` still calls it on this branch; the integrator deletes it after the merge.
- `resources/default-show/project-metadata.edn:32,48,64`, `test/laser_show/test_support/starter.clj:40,45`, `test/laser_show/events/dark_contract_test.clj:41`, `test/laser_show/vibes/engine_fuzz_test.clj:43,48`: drop `:energy`. `test-resources/recorded-shows/recorded-show.edn` too if it has one.

### V2 · The list: one button, a menu per card
- `vibes.clj` `vibe-list` (`:44-95`): "New vibe" becomes a `:split-menu-button` (`vibe-add`, `{:event/type :vibe/add}`) whose one item is "One vibe per grid row" (`vibe-make-from-rows`). Each card (`vibe-card`, `:29-42`) gets a `:context-menu`: Duplicate (`vibe-card-<id>-duplicate`), Move up (`-up`), Move down (`-down`), Delete (`-delete`), the last two disabled at the ends. Delete the ↑ ↓ Duplicate Delete row. The card keeps "· now".
- `no-vibes` (`:336-340`): "No vibes yet. Click New vibe, or its arrow for one per grid row."

### V3 · Editor header and tabs
- `editor-header` (`:181-205`): name, colour swatches, then the Allow audience box worded "Allow audience cues", the long sentence as its tooltip; delete the VIBE Tap reactions menu and "plays now" (`vibe-editor-now`, `.vibe-editor-now` `css/vibes.clj:271`).
- `slot-tabs` (`:217-229`): four tabs `vibe-tab-hit`, `vibe-tab-accent`, `vibe-tab-flash`, `vibe-tab-background`, text from **NEW** public `tab-text`; a click sends `:vibe/set-slot` with **NEW** public `tab-slot`. FLASH and BACKGROUND show a two-button switch under the tabs, "A cue" / "Effects": `vibe-slot-flash-cue` / `vibe-slot-flash-fx`, `vibe-slot-bed` / `vibe-slot-fx`, each `:vibe/set-slot`. **NEW** private `slot-tab` maps a slot to its tab. `slot-names`, `slot-text` (`:207-215`) go.
- `pool-options` (`:246-263`) → "Plays" + a menu button `vibe-length` whose text is **NEW** public `length-text` and whose items are `vibe-length-0.5`, `-1`, `-2`, `-4`, `-8` ("for ½ beat" … "for 8 beats"), a separator, `vibe-length-gate` "while held", `vibe-length-sustain` "until the next press"; then a check box `vibe-in-order` "In order" (`:vibe/set-option :key :select`, `:sequence` / `:shuffle`). Delete `option`, `modes`, `beat-options` (`:231-244`) and `.vibe-option*` if nothing else uses them.
- `slot-options` (`:265-290`): every tab ends with its one Tap reactions row (roles above); FLASH keeps Solo; BED/FX set's notes go into the picker hints (`vibe_picker.clj:111-117`), which already say it.
- `events/handlers/vibes.clj`: **NEW** `:vibe/set-length {:vibe :role :mode :beats}` → `(handle-edit event library/set-length …)`; add it to `events/show_lock.clj` `blocked-events` and to `history.clj`'s labels as "Change Vibe Option".
- `vibes/library.clj`: **NEW** `set-length [vibes id role mode beats]`: `:mode` always, `:beats` only with `:decay`; nothing for an invalid pair.

### V4 · Before the show, once
- `checklist` (`vibes.clj:18-27`): hidden (not managed) once every step is done. `library/checklist`'s controls step (`library.clj:580`) reads "Learn the five controls on Perform (n of 5)".
- `library/lint`: delete the "n of 5 controls learned" row (`library.clj:561-562`).
- `lint` (`vibes.clj:294-310`): hidden while it has no rows (no "Nothing to fix").
- Delete `rules` and `rules-of-thumb` (`vibes.clj:312-334`) and `.vibe-rules`, `.vibe-rule` (`css/vibes.clj:338-347`).

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :vibes :library <id> :energy]` | document | nothing (deleted) | — |
| `[:config :vibes :library <id> <:hit/:accent> :mode/:beats]` | document (exists) | **NEW** `:vibe/set-length` handler | yes, one step |
| `[:ui :vibes :slot]` | UI state (exists) | `:vibe/set-slot` (exists) | no |
The tabs read `vibe-subs/vibe-editor` (`subs/vibes.clj:216`), as now.

## 6. Events and effects
| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:vibe/set-length` | **NEW** | `vibe-length` items | yes |
| `:vibe/set-option :key :select` | yes | `vibe-in-order` | yes |
| `:vibe/set-slot` | yes | the four tabs and the switch | yes |
| `:vibe/duplicate`, `:vibe/move`, `:vibe/remove` | yes | card menu (was `vibes.clj:73-95`) | yes |
| `:vibe/make-from-rows` | yes | New vibe's menu (was `vibes.clj:59-63`) | yes |
| `:vibe/set-energy` | deleted | — | — |
No effects.

## 7. Data examples and invariants
`tab-slot [vibe tab slot]` (the slot a tab click selects):
| vibe | current slot | tab | → |
|---|---|---|---|
| `:flash {:cue [5 0] :fx []}` | `:hit` | `:flash` | `:flash-cue` |
| `:flash {:cue nil :fx [[0 3]]}` | `:hit` | `:flash` | `:flash-fx` |
| `:flash {:cue nil :fx []}` | `:bed` | `:flash` | `:flash-cue` |
| any | `:flash-fx` | `:flash` | `:flash-fx` |
| `:bed nil :fx [[1 1]]` | `:hit` | `:background` | `:fx` |
| any | `:bed` | `:hit` | `:hit` |

`tab-text [vibe tab]`: `:hit` with four cells → "HIT 4"; `:flash {:cue [5 0] :fx []}` → "FLASH A6"; `{:cue nil :fx [[0 3] [1 3]]}` → "FLASH 2 fx"; `{:cue [5 0] :fx [[0 3]]}` → "FLASH A6 + 1 fx"; `:background` with `:bed nil :fx []` → "BACKGROUND –".

`length-text [pool]`: `{:mode :decay :beats 1.0}` "for 1 beat"; `0.5` "for ½ beat"; `2.0` "for 2 beats"; `3.0` "for 3 beats"; `{:mode :gate}` "while held"; `{:mode :sustain}` "until the next press".

`library/set-length`: `(set-length vibes :vibe-1 :hit :decay 2.0)` → `:hit` `{:mode :decay :beats 2.0 …}`; `(… :gate nil)` → `:mode :gate`, `:beats` unchanged; `(… :decay 0.1)` → unchanged (beats out of 0.25–64); `(… :flash :gate nil)` → unchanged.

Invariants: the six slots and their data are unchanged (only grouped in the view); every edit stays one undo step and show-locked; the audience box keeps its id, event and applied-value; no change to what plays.

## 8. Tests
- `laser-show.views.vibes-desc-test` (`test/laser_show/views/vibes_desc_test.clj`): **NEW** `tab-slot-test`, `tab-text-test`, `length-text-test`; `tap-menu-sections-name-their-role-test` (:51) stays.
- `laser-show.vibes.library-test`: the energy cases (:358-360) go; **NEW** `set-length-test`; the lint and checklist cases for the dropped row and the new wording.
- `laser-show.events.handlers.vibes-test`: the `:vibe/set-energy` label row (:379) becomes `:vibe/set-length`.
- `laser-show.events.show-lock-test/blocked-events-name-real-events-test` (:285) and `locked-blocks-structure-edits-test` (:117) with `:vibe/set-length`.
- `laser-show.state.history-walk-test` (:162): the energy step becomes a set-length step.
- `laser-show.subs.vibes-test`: `vibe-strip-sub-test` (:78), `vibe-checklist-test` (:248), `vibe-lint-sub-test` (:275).
- `laser-show.ui-test.vibes-test` (not :162-323, which the perform lane deletes): `new-vibe-is-selected-test` (:67, no energy), `make-from-rows-button-test` (:144, the split menu), `deleting-the-current-vibe-keeps-perform-working-test` (:324) and `undo-restores-a-deleted-vibe-test` (:343) through the card menu, `tap-reaction-menu-adds-a-cell-to-the-vibe-test` (:373) and `zone-reactions-in-the-tap-menus-test` (:418) through the tabs, `applied-boxes-go-with-their-node-test` (:483) through `#vibe-tab-flash`; **NEW** `length-menu-sets-mode-and-beats-test`, `flash-tab-switches-cue-and-effects-test`.
- `laser-show.ui-test.grid-test` (:449): `#vibe-tab-background` before `#vibe-slot-fx`.
- The gallery's `tab-vibes*.png` before and after.

## 9. Out of scope / alternatives considered
- Six tabs with shorter names: still six places for four keys.
- One Tap reactions menu for every role in the header: loses the tab's context; one per tab, the VIBE key's on BACKGROUND (a vibe's start is when it fires).
- Keeping energy as a sort key for auto-advance: nothing reads it; the order is the list's.
- Drag to reorder cards: the context menu is enough for 4–6 vibes.
- Refactor in place (rule 12). The saved vibe loses `:energy` outright (AGENTS.md § No Users Yet): no migration.

## 10. Lanes and merge order
| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| vibes | `vibes-calm/all` (`../laser-idn-worktrees/vibes-calm-all`, from `perform-vibes/plans`) | `views/tabs/vibes.clj` except `:15,366`, `views/components/vibe_strip.clj`, `vibe_picker.clj`, `vibes/library.clj`, `events/handlers/vibes.clj`, `events/show_lock.clj`, `events/handlers/history.clj`, `css/vibes.clj:224-347`, `subs/vibes.clj` `vibe-strip` (`:39-49`) and `vibe-checklist` (`:400-411`), `resources/default-show/project-metadata.edn`; tests: `ui_test/vibes_test.clj` except `:162-323`, `views/vibes_desc_test.clj`, `vibes/library_test.clj`, `events/handlers/vibes_test.clj`, `events/show_lock_test.clj`, `state/history_walk_test.clj`, `subs/vibes_test.clj:78-100,248-295`, `ui_test/grid_test.clj:449`, the energy fixtures in V1 | the ones in §8 | perform |
| perform | `perform-calm/all` | the sibling plan's §10 | | — |
The in-flight `alpha/integration3` (grid addressing) rewrites `slot-text` (`vibes.clj:210`) to read cells through `subs/key-slot`; whoever lands second carries that into `tab-text`.

## 11. Questions for the owner (answered ★: approved 2026-12-15)
| Id | Question | Options | ★ |
|---|---|---|---|
| VQ1 | Remove a vibe's energy (the four dots: a label nothing plays by)? | A remove; B keep | ★ A |
| VQ2 | Slots as four tabs named after the pads (HIT, ACCENT, FLASH, BACKGROUND), FLASH and BACKGROUND each with "A cue / Effects"? | A four; B six as now | ★ A |
| VQ3 | A pool's Decay/Gate/Sustain + Beats as one "Plays for 1 beat ▾" menu, Order as an "In order" box? | A one menu; B as now | ★ A |
| VQ4 | Duplicate, reorder and delete in a card's right-click menu, One per grid row under New vibe's arrow? | A menus; B buttons as now | ★ A |
| VQ5 | Delete Rules of thumb; hide the checklist and the lint when there's nothing to say? | A yes; B keep | ★ A |

## As built
Lane `vibes-calm/all`, from `perform-vibes/plans` at 85860359. Every phase built as §4 says, the ★ options throughout.

**Commits**
- `43dd8dba` refactor(vibes): a vibe has no energy (V1)
- `f539099c` feat(vibes): New vibe's arrow and a menu per card (V2)
- `08b87a73` feat(vibes): four tabs named after the pads, one Plays menu (V3)
- `b6098a20` feat(vibes): before the show, once (V4)
- `19a35950` refactor: deslop vibes-calm/all

**Red, then green** (named in each commit body): V1 library-test add-vibe/make-from-rows and subs vibe-strip-sub-test on `:energy 2`; V2 the four list UI tests with no menus; V3 vibes-desc-test (vars missing), set-length-test, the undo-label and show-lock rows, and ui vibes-test against the old view (3 failures, 7 errors, run with the view stashed); V4 the lint/checklist unit tests and `checklist-and-lint-hide-when-done-test`.

**Tests run, last on 19a35950, all green:** unit `vibes-desc-test`, `vibes.library-test`, `events.handlers.vibes-test`, `events.show-lock-test`, `state.history-walk-test`, `subs.vibes-test`, `events.dark-contract-test`, `vibes.engine-fuzz-test` (default seed), `views.chrome-reads-test`, `comments-test`, `or-defaults-test`, `docs-test`; UI `ui-test.vibes-test` (19 tests), `ui-test.grid-test`, `ui-test.perform-test`. kondo on src test scripts at warning: 0/0. `clj -M:mac-arm:reflection`: passed, baseline unchanged.

**New tests:** `tab-slot-test`, `tab-text-test`, `length-text-test` (vibes-desc-test); `set-length-test` (library-test); UI `card-menu-duplicates-and-moves-test`, `length-menu-sets-mode-and-beats-test`, `flash-tab-switches-cue-and-effects-test`, `checklist-and-lint-hide-when-done-test`. The history walk has a `:vibe/set-length` step where the energy step was.

**Gallery** (`clj -M:mac-arm:dev:test-ui-headless:ui-gallery`): I looked at `tab-vibes.png`, `tab-vibes--scroll-1.png`, `tab-vibes-new.png`, `tab-vibes-new--scroll-1.png` and `-2.png` before; then after V2, V3 and V4. After V4 the tab fits in one screen, so the gallery no longer makes the `--scroll-*` shots. The checklist reads "Learn the five controls on Perform (0 of 5)", New vibe is a green split button, the cards have no dots, the header is name, swatches and "Allow audience cues", there are four tabs (HIT 4, ACCENT 1, FLASH A6, BACKGROUND –), one "Plays [for 1 beat ▾] ☐ In order" row and one Tap reactions row, and the lint has only its real rows.

**Deviations**
- The switch under FLASH and BACKGROUND keeps the `.vibe-option` / `.vibe-option-active` style (the tap menus use `.vibe-option` too), so those rules stay; the `option`, `modes` and `beat-options` helpers are gone.
- New CSS `.vibe-add` colours the split button green, like `button-primary`.
- "In order" is an `applied-value/applied-control`, like Solo and Allow audience, so a show-locked click shows the stored value. That is why `applied-boxes-go-with-their-node-test` now goes FLASH → BACKGROUND (HIT has a box of its own now).
- The lint still says "Allow audience cells" (`library.clj` lint text, `subs/vibes.clj:305`), while the box now says "Allow audience cues". The subs line is outside my ranges; left as it is (below).
- `test/laser_show/routing/rig_shows/starter.edn` still has `:energy`: it isn't in §4's list, and a saved key that nothing reads does no harm.

**Edits outside my ranges** (integrator ruling, kept minimal)
- `test/laser_show/subs/vibes_test.clj:93-94` (the vibe-header map): compares the map with `:energy` dissoc'd. This line is perform's. The starter has no energy now, so `vibe-header` returns `:energy nil` until perform drops the key.
- `test/laser_show/ui_test/perform_test.clj:99`: deleted the `#vibe-header-energy` "energy ●●○○" assertion. The label is perform's, and they delete it.
- `test/laser_show/ui_test/vibes_test.clj` first test: dropped the `.vibe-control` count of 5 (perform deletes the panel) and the `#vibe-rules` check. And `:204` (perform's range 162-323): the expected `#vibe-check-controls` text is now "✓ Learn the five controls on Perform (5 of 5)".
- `views/tabs/vibes.clj` ns form: dropping the unused `vibe-strip` require changes line 16, beside perform's line 15. The integrator resolves it by dropping both requires.

**Left for the merge / later**
- `vibe-strip/energy-dots` is still there for `perform.clj:170`. Delete it once perform's header loses energy.
- The ns docstring of `views/tabs/vibes.clj` still names "the Controls panel". Drop the words when the panel moves.
- `vibe-editor`'s `:current?` (`subs/vibes.clj:222`) no longer has a reader in the editor. The sub isn't in my ranges.
- Lint wording "Allow audience cells" → "Allow audience cues" (library.clj :463, :483 and subs/vibes.clj:305, with their tests): a one-commit follow-up.
- `alpha/integration3` rewrites `slot-text`: carry its cell reading into `tab-text` (already uses `library/slot-cells`).

**Fix round** (from `review-vibes.md` and `review-quality.md` on `perform-vibes/integration`)
- `7cacb9db` test(vibes): card moves on three vibes; In order and Plays under the lock. `card-menu-duplicates-and-moves-test` duplicates first, then moves the middle card up, down and down again, so a stale `:to` would land somewhere else. Without the third vibe, `u/insert-at` clamps it. `locked-vibe-options-and-name-show-applied-values-test` checks that a locked In order click and a locked "while held" item change no stored value and no undo depth, and that the controls show the stored values. Checked red by taking `:vibe/set-length` out of `blocked-events` (the test times out waiting for the refusal), then green with it back.
- `d46baadb` test(vibes): UI checks after an interaction wait for the render. Nine bare checks in my tests are now `ui/wait-for!`, flash-tab :408 and :419 among them.
- `9f262f37` refactor(vibes): tabs read through slot-cells; vibe-length-half.
  - `cue-and-fx` reads FLASH's and BACKGROUND's cells through `library/slot-cells` over `tab-slots`.
  - The ½-beat item's id is now `vibe-length-half`.
  - `slot-options` draws nothing for a slot it doesn't know.
  - The `vibes-tab` docstring now reads "the vibes on the left".
  - Red: `length-menu-sets-mode-and-beats-test`, which fires `vibe-length-half`, timed out against the old view.
- `798ff451` refactor(vibes): one role-names map; heard-roles public; BACKGROUND cue.
  - The public `library/role-names` replaces the lint's `source-names` and the view's `role-names`.
  - `heard-roles` is public, with a docstring, for Perform's learned hint.
  - The lint names the bed "BACKGROUND cue <cell>".
  - `slots`' docstring is fixed.
  - Red: library-test didn't compile. New tests: `heard-roles-test`, `role-names-test`, and a BACKGROUND cue lint row.
- The last commit drops `:energy` from `test/laser_show/routing/rig_shows/starter.edn`, and the four test names now say "Allow audience cues". `perform_test.clj:555` is the other lane's file, changed by one line as allowed.
- Tests, all green: unit vibes-desc, vibes.library, subs.vibes, events.handlers.vibes, vibes.engine, subs, routing.rig-shows, events.show-lock, state.history-walk, comments, docs; UI ui-test.vibes-test (19 tests) and ui-test.perform-test (24). kondo on src test scripts: 0/0. The reflection check passed with the baseline unchanged.
- Not done here: making `vibe-list` the left scroll-pane's `:content`. On this branch that v-box still holds perform's `vibe-controls/controls-panel` mount (`views/tabs/vibes.clj:366`), and dropping it would break the Learn-all and fader tests still in `vibes_test.clj:162-323`. On the merged tree, replace `:content {:fx/type :v-box :spacing 18 :padding {:right 8} :children [{:fx/type vibe-list}]}` with `:content {:fx/type vibe-list :padding {:right 8}}`, which needs `vibe-list`'s v-box to take `:padding {:right 8}`.
- Still open: the lint's "Allow audience cells, or take it out" (`library.clj` lint rows, `subs/vibes.clj:305`) and the stale `docs/images/vibes.png`.
