# Perform tab: fewer controls, and learning in one place

**Status:** Done (integrated on `perform-vibes/integration`, not landed; 2026-12-15)   **Last verified against:** a0080cee
**Depends on:** none   **Supersedes:** none   **Related findings:** ui-consolidation-review 07 U-4 / Q-U4; simple-ux-review U5, S5, "Right-click to learn once"; vibes-calm (the sibling plan, built beside this one)

## Start here
The owner (2026-12-15): "way too many controls for users to sit through, too much stuff going on that they probably won't use … simplify and consolidate", and approved the work up front ("assume I approved all the work, but don't merge into master"). All §11 questions are therefore answered ★. This plan and `plans/2026-12-15-vibes-calm/00-plan.md` are built in parallel lanes (§10); the shared lane rules are in `brief-lanes.md` beside this file.

**Integrated** on `perform-vibes/integration` (worktree `../laser-idn-worktrees/perform-vibes-integration`): both lanes and their fix rounds merged, master (`6f7df0f4`) merged in, and the integrator's consolidation `d6f02338` (role names in `library/role-names`, fader names in `faders/slot-names`, Perform's hint through `library/heard-roles`). Reviews: `plans/2026-12-15-perform-calm/review-perform.md`, `plans/2026-12-15-perform-calm/review-quality.md` and `plans/2026-12-15-vibes-calm/review-vibes.md`, no blockers, every should-fix done. The gate at `ed9aa683`: kondo (src test scripts, and dev), reflection, unit (3751 tests), the whole headless UI suite (636), the three dev-mode suites, `UNDO_FUZZ_SEEDS=200` and `VIBE_FUZZ_SEEDS=200`, `test-timing` alone on the machine: all green; CI run 49512799838 green on every job, macOS too. Then docs only: README's screenshots re-shot (`a0080cee`).

**Not landed:** the owner asked to stop short of master. To land: merge master in again, re-run the gate if a code commit came in, delete both plan folders (rule 11) as the last commit, and land exactly as the `integrate` skill says.

## 1. Current behaviour (file:line)
Perform (`views/tabs/perform.clj:212-228`) stacks eight parts. Counted on `tab-perform.png` (starter show, A1 playing): 27 clickable things and 14 copies of a learn hint.

| Part | Where | What it shows |
|---|---|---|
| BLACKOUT banner, NO OUTPUT banner | `perform.clj:24-38` | hidden while empty |
| Header, row 1 | `perform.clj:128-165` | vibe name, LOCKED, AUDIENCE ALLOWED, ● REC, **Back to show** (always there, disabled unless a show's automation was overridden, `:115-126`), BPM and four beat squares (`:56-80`) |
| Header, row 2 | `perform.clj:166-180` | **"energy ●●○○"** (`:167-170`), the learn prompt (`:171-176`, only `{:type :vibe}` learns: `subs/vibes.clj:51-54`), countdown and AUTO (`vibe_rotation.clj:47-62`), SHOW LOCK (`perform.clj:40-54`) |
| Vibe strip | `vibe_strip.clj:26-33` | a chip per vibe, "· now" / "· next" |
| Five pads | `vibe_pads.clj:49-139` | role, what plays, reactions, pulse bar, and **"Right-click to learn a control"** on every unlearned pad (`:113-118`) |
| Meters | `slider_meters.clj:32-63` | Intensity and Morph, "– · not wired"; **no menu**: a fader is learned only on the Vibes tab |
| ZONE PATTERN row | `pattern_pads.clj:157-169` | nine large pads (As set, Off, six styles, STEP), each **"Right-click to learn"** (`:32-48`); the Grid tab shows the same pads as a one-line strip (`:143-155`, `views/tabs/grid.clj:30`) |
| Status line | `perform.clj:190-210` | **"Output: Not streaming"** (the toolbar says the same, `views/toolbar.clj`, beside Stream), **"MIDI: none connected"** even with nothing learned from MIDI, the refused-effect text |

Learning the five controls in a row (Learn all, its wizard) and the two faders (Learn, Clear, Add master intensity, Add Morph) lives on the **Vibes** tab, `views/components/vibe_controls.clj:1-151`, mounted at `views/tabs/vibes.clj:366`, though the pads already learn by right-click (`vibe_pads.clj:78-85`, `trigger-bank/learn-menu-items` `trigger_bank.clj:67-89`).

## 2. Root cause
Each feature added its own row and its own hint to the tab, and none took one away: the learn hint is drawn per pad instead of once; learning was built on the Vibes tab before the pads had menus, and stayed there; the zone pattern row was built large for Perform although the Grid tab's strip carries the same pads and menus; the status line repeats the toolbar. The energy dots are a label with no effect (the sibling plan removes energy).

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| `trigger-bank/learn-menu-items` (`trigger_bank.clj:67`) | the meters' Learn / Cancel / Clear items; grows a `:capture` key passed to `:input/start-learn` |
| `trigger-bank/binding-label` (`:36`), `fader-label` (`:118`) | `binding-label` hands a store key (a vector) to `fader-label`, so the Clear item names a fader's control |
| `vibe_controls.clj` `learn-all` (`:63-95`), `fader-buttons` (`:114-138`) | their events move to Perform unchanged: `:vibe/learn-all`, `:vibe/wizard-cancel`, `:vibe/add-master`, `:vibe/add-morph` (`events/handlers/vibes.clj:186-187,204-205`) |
| `subs/vibes.clj` `vibe-wizard` (`:428`), `vibe-fader-bindings` (`:440`), `fader-cells` (`:470`), `faders/master-at` (`faders.clj:100`), `reactions/first-empty-effect-cell` (`reactions.clj:127`), `faders/morph-templates` (`faders.clj:56`) | the meters' menus and the header's learn prompt |
| `pattern-pads/pattern-strip` (`pattern_pads.clj:143`) | Perform shows the Grid tab's strip instead of the large row |
| the pad's `:label` + `:graphic` shape (`vibe_pads.clj:57-79`) | a meter becomes the same shape, so it takes a `:context-menu` |

## 4. Changes per namespace

### P1 · Learning lives on Perform
- `views/components/slider_meters.clj` (`:32-63`): `meter` is a `:label` with its bar and text as `:graphic` and a `:context-menu`: `learn-menu-items` with `:noun "Fader"`, `:target {:type :macro :slot slot}`, `:capture :continuous`, `:bindings` (store keys), `:clear {:event/type :vibe/clear-control :slot slot}`; then, for `:slider-1`, "Add master intensity" (`vibe-add-master`, disabled while a Master exists or no effect cell is free); for `:slider-2`, a submenu "Add Morph to <playing vibe>" (`vibe-add-morph`, items `vibe-add-morph-<kind>` from `faders/morph-templates`, disabled without a vibe or a free cell). A meter waiting to learn gets the class `vibe-meter-learning`.
- `views/components/trigger_bank.clj`: `learn-menu-items` passes `:capture` into the start event when the caller gives one; `binding-label` names a store key with `fader-label`.
- `subs/vibes.clj`: `vibe-meter` (`:456`) adds `:bindings` (`vibe-fader-bindings`), `:learning?`, and for the menus `:master`, `:free?`, `:vibe` and `:vibe-name` of the **playing** vibe (`vibe-current-id`), not the edited one. `learning-role` (`:51`) becomes **NEW** `learning-target`: `{:role r}` for a `:vibe` learn, `{:slot s}` for a `:macro` learn; `vibe-header`'s `:learning` carries it, plus `:wizard` (`vibe-wizard`). Delete `vibe-control` (`:413`), `vibe-fader-control` (`:447`), `vibe-fader-actions` (`:473`) and `fader-labels` (`:436`), whose only reader is the panel.
- `views/tabs/perform.clj`: the header's learn prompt (`:171-176`) reads `learn-prompt-text` (**NEW**, public, pure), and while Learn all runs shows a Cancel (`vibe-wizard-cancel`, `{:event/type :vibe/wizard-cancel}` merged with `input-subs/learn-for-target`, as `vibe_controls.clj:90-95`). The status line gets "Learn all" (`vibe-learn-all`, `{:event/type :vibe/learn-all :document-id …}`, hidden while the wizard runs) and one hint, "Right-click a pad or fader to learn a control", while any of the five roles or two faders has no binding.
- `views/components/vibe_pads.clj` (`:113-118`): the keys label shows only while the pad has bindings (visible/managed); no per-pad hint.
- Delete `views/components/vibe_controls.clj`, its require and mount in `views/tabs/vibes.clj:15,366` (the only two lines of that file this lane touches), and its CSS (`css/vibes.clj:348-367`: `.vibe-control-*`, `#vibe-add-morph`, `.vibe-wizard-status`).

### P2 · Header and status line say each thing once
- `perform.clj` `back-to-show` (`:115-126`): visible and managed only while `automation-overridden?`; no disabled state, one style class.
- `perform.clj` header row 2: delete the energy label (`:166-170`); `vibe-header` (`subs/vibes.clj:56`) drops `:energy`. Row 2 holds the learn prompt, then the countdown, AUTO and SHOW LOCK.
- `perform.clj` `status-line` (`:190-210`): delete "Output: …" (`:198-201`); the MIDI label reads `midi-text` (**NEW**, public, pure) over **NEW** sub `vibe-perform-status` and is hidden while it returns nil.
- `subs/vibes.clj` **NEW** `vibe-perform-status`: `{:devices (sorted vector) :midi-bound? :all-learned?}`; `:midi-bound?` is any `[:config :input :trigger-map]` key with `:source :midi` or any `[:config :input :macro-map]` key whose first element is `:midi`; `:all-learned?` is every role of `library/roles` and every slot of `faders/slots` bound.

### P3 · Zone patterns as the Grid tab's strip
- `perform.clj:227`: mount `pattern-pads/pattern-strip` instead of `pattern-pad-row`.
- `pattern_pads.clj`: delete `pattern-pad-row` (`:157-169`), the `:large` branches of `pattern-pad` (`:78-101`) and `step-pad` (`:121-141`) and their `:size` prop, `keys-label` (`:42-48`), `large-widths` (`:76`), `redraw-count!` (`:103-106`) and `node-id`'s large branch (`:66-67`). Every pad is a chip, `pattern-chip-<pad>`.
- `switch_pad.clj`: delete `large` (`:62-76`), `row` (`:98-112`) and `state-text` (`:24-31`) once nothing calls them; update the ns docstring.
- `css/zones.clj`: delete `.switch-pad-row-title` (`:92`), `.pattern-pad-large` (`:146`), `.pattern-pad-name`, `-state`, `-keys`, `.pattern-step-count` (`:153-165`).

## 5. State placement
No new state. `[:config :input :trigger-map]`, `[:config :input :macro-map]` (document, saved, undo through the existing learn and clear events) and `[:ui :input-learn :active]` (UI state, the learn attempt) are read, written only by the existing handlers. Subscriptions: `vibe-meter` (meters), `vibe-header` (header), `vibe-perform-status` (status line).

## 6. Events and effects
| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:input/start-learn` with `:capture :continuous` | yes (`events/handlers/input.clj:530`) | meter menu (was `vibe_controls.clj:108`) | yes |
| `:input/cancel-learn` | yes | meter menu, `learn-menu-items` | yes |
| `:vibe/clear-control :slot` | yes (`events/handlers/vibes.clj:67`) | meter menu (was `vibe_controls.clj:110`) | yes |
| `:vibe/add-master`, `:vibe/add-morph` | yes (`:186-187`) | meter menus (was `vibe_controls.clj:122,135`); add-morph now names the playing vibe | yes |
| `:vibe/learn-all`, `:vibe/wizard-cancel` | yes (`:204-205`) | Perform status line and header (was `vibe_controls.clj:79,95`) | yes |
| `:automation/re-enable` | yes (`events/handlers/timing.clj:353`) | Back to show, unchanged | yes |
No new effect. All four edits stay show-locked (`events/show_lock.clj:26`).

## 7. Data examples and invariants
`learn-prompt-text [learning wizard]`:
| `:learning` | `:wizard` | text |
|---|---|---|
| nil | nil | nil (prompt hidden) |
| `{:role :hit}` | nil | "Press the key for HIT" |
| `{:role :accent}` | `{:role :accent :step 2 :of 5 :refused nil}` | "Press the key for ACCENT (2 of 5)" |
| `{:role :flash}` | `{:role :flash :step 3 :of 5 :refused :hit}` | "Press the key for FLASH (3 of 5) · that key is HIT's already" |
| `{:slot :slider-1}` | nil | "Move the fader for INTENSITY" |

`midi-text [{:keys [devices midi-bound?]}]` → `[text warn?]` or nil:
| devices | midi-bound? | result |
|---|---|---|
| `["APC40 mkII"]` | false | `["MIDI: APC40 mkII ✓" false]` |
| `["A" "B"]` | true | `["MIDI: A, B ✓" false]` |
| `[]` | true | `["MIDI: none connected" true]` |
| `[]` | false | nil |

Meter menu, `:slider-1`, Master at `[0 3]`, no binding: items `vibe-meter-slider-1-learn` "Learn Fader…", `-cancel-learn` (disabled), `-clear` "Clear Fader" (disabled), separator, `vibe-add-master` (disabled: a Master exists).

Invariants: every event Perform sends existed before (no new handler); a pad's or meter's press and release still reach it (menus don't change `:on-mouse-pressed`); the banners stay mounted while hidden (`perform.clj:1-6`); nothing in the safety stage changes.

## 8. Tests
- **NEW** `laser-show.ui-test.perform-learn-test` (`test/laser_show/ui_test/perform_learn_test.clj`), ported from `test/laser_show/ui_test/vibes_test.clj` with the same fixtures (`fixtures/open-perform!`, the MIDI test receiver): `learn-all-binds-five-roles-in-order-test` (:162), `old-learn-callback-cannot-disarm-next-step-test` (:192), `learn-a-fader-binds-a-slot-test` (:256, now through `#vibe-meter-slider-1`'s menu), `fader-buttons-add-the-master-and-a-morph-test` (:303, now the meter menus; Morph goes to the playing vibe). The four leave `vibes_test.clj` in this lane.
- `laser-show.views.tabs.perform-test` (`test/laser_show/views/tabs/perform_test.clj`): **NEW** `learn-prompt-text-test`, `midi-text-test` (the tables above).
- `laser-show.subs.vibes-test`: rewrite `fader-subs-test` (:343) for the new `vibe-meter` keys; delete `vibe-controls-sub-test` (:327) but keep its `vibe-wizard` checks as **NEW** `vibe-wizard-sub-test`; **NEW** `vibe-perform-status-sub-test`.
- `laser-show.views.components.trigger-bank-test/learn-menu-items-test` (:30): a `:capture` case and a store key's Clear label.
- `laser-show.ui-test.perform-test`: `perform-tab-shows-five-pads-test` (:92; no energy, no per-pad hint, one status hint), `re-enable-automation-button-test` (:613; hidden until overridden, then visible), `meters-follow-the-store-and-say-not-wired-test` (:425) unchanged.
- `laser-show.ui-test.zone-patterns-test`: `pattern-pad-switches-test` (:351), `pending-pattern-pad-says-it-waits-test` (:383), `pattern-pad-learns-a-note-test` (:399; keys in the tooltip), `step-pad-steps-a-pattern-test` (:438) at `#pattern-chip-*` on Perform. `laser-show.views.components.pattern-pads-test`, `vibe-pads-test`.
- The gallery's `tab-perform.png` before and after (no frames change, so no contact sheet).

## 9. Out of scope / alternatives considered
- Dropping the header's BPM and beat squares (the toolbar has both): kept, it is read from two metres and is not a control.
- Folding the vibe strip into the header: kept as its own row; the header's colour is the vibe's and the chips have their own.
- Keeping the large pattern pads with no hint: still 150 px for what the Grid tab shows in one line.
- Refactor in place (rule 12): every file stays; `vibe_controls.clj` is deleted because its contents move.

## 10. Lanes and merge order
| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| perform | `perform-calm/all` (`../laser-idn-worktrees/perform-calm-all`, from `perform-vibes/plans`) | `views/tabs/perform.clj`, `views/components/{slider_meters,vibe_pads,pattern_pads,switch_pad,vibe_rotation,trigger_bank}.clj`, deleting `vibe_controls.clj` and `views/tabs/vibes.clj:15,366`, `css/vibes.clj:25-222,348-367`, `css/zones.clj` pattern-pad rules, `subs/vibes.clj` `learning-role`..`vibe-header` (`:51-68`), `vibe-control`..`vibe-fader-actions` (`:413-483`), NEW `vibe-perform-status`; tests: `ui_test/perform_test.clj`, NEW `ui_test/perform_learn_test.clj`, `vibes_test.clj:162-323` (deleting the four), `ui_test/zone_patterns_test.clj`, `views/tabs/perform_test.clj`, `views/components/{pattern_pads,vibe_pads,trigger_bank}_test.clj`, `subs/vibes_test.clj:327-368` | the ones in §8 | — |
| vibes | `vibes-calm/all` | see the sibling plan's §10 | | perform |
At merge: delete `vibe-strip/energy-dots` (`vibe_strip.clj:9`) if neither lane calls it any more.

## 11. Questions for the owner (answered ★: approved 2026-12-15)
| Id | Question | Options | ★ |
|---|---|---|---|
| PQ1 | Move learning the five controls and two faders to Perform (= Q-U4)? | A move (right-click a meter, Learn all in the status line); B keep both | ★ A: one place, where the pads are |
| PQ2 | Zone patterns on Perform | A the Grid tab's one-line strip; B the large pads without hints | ★ A: a third of the tab's height back |
| PQ3 | "Back to show" while nothing was overridden | A hidden; B disabled, as now | ★ A |
| PQ4 | The status line's Output and MIDI | A drop Output, MIDI only when connected or something is learned from MIDI; B as now | ★ A |

## As built
Lane perform, branch `perform-calm/all` from `85860359`. P1, P2, P3 built in that order.

**Commits:** `dff87d32` learn-menu-items `:capture`, binding-label names a store key · `ce75e146` P1 learning lives on Perform · `1e31f4a3` P2 header and status line · `00cfaeac` P3 the pattern strip · `ce6510eb` docstrings within the length rule · `e0cb95d6` deslop.

**Red, then green:** trigger-bank-test had 3 failures; subs.vibes-test had 8 (P1) and 6 (P2); views.tabs.perform-test wouldn't load (P1 and P2, the new fns were missing), then had 3 failures (P3). Run against the old src (`git stash -- src`): ui-test.perform-test's five-pads and re-enable tests had 5 failures and 1 error, and zone-patterns-test's four Perform tests had 4 errors. perform-learn-test first ran after the P1 src was in, and failed on the prompt's visibility (a real bug, fixed).

**Tests at e0cb95d6, all green:** unit `views.tabs.perform-test`, `subs.vibes-test`, `views.components.{trigger-bank,pattern-pads,vibe-pads}-test`, `views.whole-map-reads-test`, `views.zone-patterns-desc-test`, `views.vibes-desc-test`, `comments-test`, `docs-test`, `or-defaults-test` (75 tests, 879 assertions). UI headless `ui-test.{perform,perform-learn,zone-patterns,vibes}-test` (56 tests, 466 assertions). Kondo on `src test scripts`: 0 warnings. Reflection check passed, baseline unchanged. Not run: the full suites, sweeps and `^:timing` tests (the integrator's).

**Gallery:** I checked `tab-perform.png` before, after P1 and after P3, and `tab-vibes.png` after. After P3: no energy dots, no "Output:" line, no MIDI line (nothing learned from MIDI), no Back to show, no per-pad hint, the meters' bars fill their width, the pattern strip sits under the meters, and the status line has the hint and Learn all. The Perform pane is narrower in the default split: the large pattern row was what forced its minimum width. The Vibes tab's left column now holds only the vibes list.

**Deviations:**
- The meter is a `:label` with `:graphic`. A Labeled lays out its graphic at the graphic's preferred width, so `redraw-meter!` sets the graphic's preferred width to the label's inner width (`fill-width!`; it compares on each frame and writes only on a change). Without that, the bar wouldn't stretch.
- `learn-all-cancel-ends-it-test` is new in perform-learn-test: it covers the header's Cancel.
- The P3 pending test asserts "Chase ◌" on Perform, since a chip has no "next beat" or "next bar" line. The step test no longer checks a count, since a chip has none.
- The pads' CSS keeps `.pattern-pad-small` on every chip.
- README.md:243,245 now say to learn on Perform.

**Edits outside my ranges** (per the integrator's ruling):
- `test/laser_show/subs/vibes_test.clj:93,95`: vibe-header's map (adds `:wizard nil`, drops `:energy 2`), and `:learning` is `{:role :hit}`.
- `test/laser_show/ui_test/vibes_test.clj`: the `.vibe-control` count is 0 (was 5), and five requires plus the `learning-target` helper are gone, since nothing used them after the four tests moved.
- `test/laser_show/views/whole_map_reads_test.clj`: mounts `pattern-strip` (`pattern-pad-row` is gone, so it wouldn't compile).
- `test/laser_show/views/zone_patterns_desc_test.clj:33,35`: `pattern-strip` on Perform.

**What's left (for the vibes lane or the integrator):**
- The `views/tabs/vibes.clj:2` docstring still names "the Controls panel".
- The `ui_test/vibes_test.clj:2-3` docstring still names "Learn all, fader learning and buttons".
- The checklist step "Learn the five controls" could say where: on Perform.
- `vibe-strip/energy-dots`: Perform no longer calls it.

**Fix round** (from `review-perform.md` and `review-quality.md`):
- **Commits:** `a2653d9f` the meter's bar is sized by layout · `00a85e33` the meter's border is always there · `3298d13a` `:midi-bound?` from the subscribed maps · `9fa9a898` switch_pad folded into pattern_pads · `bd7e4f13` `bindings-text` takes no fallback · `fcd00a9b` `meter-menus-learn-and-add-test` renamed.
- **The bar's width (1):** I measured it rather than adding a listener. A graphic-only Label already lays its graphic out at the label's inner width: headless, with no clock ticks, the bar was 344 of 344 px at 1200 and 419 of 419 at 1500, with `fill-width!` commented out. So `fill-width!` did nothing a layout pass doesn't. It's deleted, and nothing replaces it. The new `meter-bar-fills-its-width-without-a-clock-test` pins the width across a resize with no clock; it passes with and without the old fn.
- **The border (2):** the same test's learning step was red first (the bar went from 419 to 413 px) and is green with the always-there transparent border.
- **`:midi-bound?` (3):** red first. `vibe-perform-status-sub-test` ran `midi-bound?` once on a status write, and now runs it none.
- **Folding switch_pad (4):** no behaviour change, and no test required `switch-pad`. `pattern-chip-*` ids and the CSS classes are unchanged.
- **`bindings-text` (5):** red first. The new `bindings-text-test` errored on arity against the old src. `toolbar.clj:65` (outside my ranges) drops its `""` too, since it would not compile otherwise.
- **Tests at `fcd00a9b`, all green:** unit (76 tests), and UI `perform`, `perform-learn`, `zone-patterns`, `vibes` and `learn-controls` (59 tests). Kondo 0 warnings, reflection passed, deslop found nothing.
- **Left for the integrator:** the README screenshots (`docs/images/perform.png`, `vibes.png`), and the display-name and `:all-learned?` copies, as the round's brief said.
