# Verify B: 05 C-6, 07 U-1, 07 U-4

**At:** HEAD 6e3c5ccc (branch ui-consolidation-review/review); no src/test/dev change since 4e9fd7bd. *Read* only (grep and line counts); no tests, app or REPL. Paths are under `src/laser_show/` unless they start with `test/` or `dev/`.

## 05 C-6: three surfaces edit the same group membership

**Verdict: confirmed, slightly overstated. Saving ≈100 (not 110). It is the same owner decision as U-1, so its saving must not be added to U-1's.**

- The duplication is real. `views/tabs/zones.clj:125-131` `member-event` sends the same two events as `views/components/group_matrix.clj:80-86` `cell-event` (the case branches are in a different order). Both show `zone-chips/member-mark` (`zones.clj:156`, `group_matrix.clj:144`). The matrix covers lasers only: `routing/rig.clj:547-561` `matrix`, whose `:columns` is `(:order inputs)`.
- **Overstated:** "three places" is true only for Graphics, Crowd Scanning and All. The inspector's boxes (`views/tabs/projectors.clj:234-296`, `projector-rig-settings`: `projector-tag-*`, `projector-exclude-from-all`) don't cover custom groups, so a group of your own has two editors, not three.
- **What only the tab has (confirmed by grep):**
  - Edit… and Delete…: `:zone-groups/edit` and `:zone-groups/request-remove` are sent only from `zones.clj:333,345`.
  - The show's default target: `:zone-groups/set-default-target` is sent only from `zones.clj:384`.
  - Reach counts.
  - Virtual-projector membership: `:projectors/vp-toggle-zone-group` is sent only from `zones.clj:177`.
- **Count:**

  | Code | Lines |
  |---|---|
  | `member-event` 125-131 | 7 |
  | `laser-item` 133-173 | 41 |
  | `members-panel` 194-247 | 54 |
  | `outputs-panel` 249-258 | 10 |
  | **Total** | **112** |

  C-6's own fix keeps the explanation (`:225-229`) and the VP section (`:242-247`) in a new group inspector, so about 11 lines come back: net **≈100**.
- **Wrong cites:**
  - The tab is at `views/root.clj:63`, not `:62`. Its require is at `:39`.
  - `handle-zone-groups-show` is at `events/handlers/zone_groups.clj:24-28`.
- **Tests and ids:**
  - These checks are correct: `test/laser_show/ui_test/rig_report_test.clj:162` (`[:zones :graphics]`) and `test/laser_show/ui_test/rig_strip_test.clj:307-313` `row-name-opens-the-group-test`.
  - Also at risk: every `#zones-tab` click (list under U-1).

## 07 U-1: the Zone Groups tab duplicates the matrix

**Verdict: confirmed. Saving ≈420 src lines (the claim of ≈415 holds). The supporting claims check out, but several cites and the test list are off.**

- **Supporting claims:**
  - **Confirmed:**
    - Same events: `zones.clj:125-131` vs `group_matrix.clj:80-86` (not `:78-84`).
    - The same `:zone-groups/add` from `zones.clj:75` and `group_matrix.clj:152-159` (not `:151`).
    - A row name jumps to the tab: `group_matrix.clj:114`.
    - The tab sends you back: `zones.clj:231-241`.
    - The chip: `zones.clj:374-385`.
    - `cue-usage-text`: `zones.clj:260-272`. The delete confirm counts users itself (`events/handlers/zone_groups.clj:171-176`).
    - `zone-group-ui`: `state/domains.clj:331-336`. Its persistence line: `state/persistent.clj:225`.
    - `handle-choose-lasers`: `events/handlers/rig.clj:182-188`.
  - **Under-counted:** the tab-only things also include:
    - a custom group's description (`zones.clj:315`);
    - the kind label (`:307-310`);
    - the per-laser groups' own entries (the matrix has a single "Each laser" row, `routing/rig.clj:556`).

    U-1 drops the description to the tooltip, as U-9 does. That's acceptable, but name it.
  - The crowd tooltip also needs `audience-names` (`zones.clj:284-288`, 5 lines) to be kept.
- **Subs:**
  - These are used only by the tab: `subs/routing.clj:16-25` (10 lines), `:101-121` (21) and `:278-310` (33), so 64 as claimed.
  - **Missed:** `ref-reach` (`:27-32`, 7 lines) is also tab-only. That makes 71.
  - `target-groups-by-id` stays: `views/components/preview.clj:293` uses it.
- **Recount:**

  | Change | Lines |
  |---|---|
  | Delete `zones.clj` | −418 |
  | Keep `group-explanation`, `crowd-text` and `audience-names` | +43 |
  | Move the chip | +13 |
  | Row menu, new | +20 |
  | Tooltip wiring (`rows` needs rig settings and audience names), new | about +10 |
  | Subs | −71 |
  | Handlers: select and show (`zone_groups.clj:18-29`, 12 lines), their two dispatch lines (`:257-258`) and about 3 lines of `selected-group` writes (`:63`, `:208-213`) | −17 |
  | `domains` and `persistent` | −7 |
  | **Net** | **≈ −427, so ≈420** |

  U-1's formula (366 + 64 + 20 − 33) reaches the same place, but its "+20" is ambiguous: it reads as the handler deletions, while the 20-line menu is new code.
- **Tests:**
  - **Wrong cite:** `setup_dialogs_test.clj:260` doesn't click `#zones-tab` then `#zone-groups-add-button`. That pair is at `test/laser_show/ui_test/main_window_test.clj:260-261` and `setup_dialogs_test.clj:158-159`.
  - **Missing from U-1's list:**
    - `setup_dialogs_test.clj` `create-zone-group-test` (:153), `click-a-projector-to-add-it-to-the-group-test` (:183, `#zones-subtitle`, `:zone-groups/select`), the delete-with-users test (:250-261, `#zone-group-cue-usage`, `#zone-group-delete-button`) and `all-has-no-delete-test` (:263);
    - `rig_report_test.clj:162`;
    - `rig_strip_test.clj:307` `row-name-opens-the-group-test`.
  - **Correct:**
    - `zone_groups_tab_test.clj` is 158 lines with 6 tests, and `:107` `both-tabs-show-the-same-membership-test`;
    - `zones_test.clj:279`;
    - `views/zones_desc_test.clj:79`;
    - `views/tabs/zones_test.clj` is 39 lines, and its `group-explanation` and `cue-usage-text` tests must move with the kept fns;
    - `main_window_test.clj:39`;
    - `subs/routing_test.clj` has 14 refs;
    - `dev/laser_show/ui_gallery.clj:137,144`.

## 07 U-4: vibe learning moves to Perform

**Verdict: confirmed. Saving ≈75 view lines plus ≈12 CSS, so ≈85 (the claim of ≈70 is conservative). One more test is affected, and one small API gap.**

- **Perform's pads already learn, confirmed:**
  - `views/components/vibe_pads.clj:78-85`: the context menu with `trigger-bank/learn-menu-items`.
  - The pads cover all five `library/roles` (`vibes/library.clj:23-25`, `vibe_pads.clj:139`).
  - Each pad shows its bindings, or "Right-click to learn a control" (`vibe_pads.clj:113-119`).
  - The pads are mounted on Perform at `views/tabs/perform.clj:225`.
- **The meters have no learn menu, confirmed:** `views/components/slider_meters.clj` (63 lines) has no `context-menu`. The panel is mounted at `views/tabs/vibes.clj:366`.
- **API gap:** `trigger-bank/learn-menu-items` (`views/components/trigger_bank.clj:67-89`) has no `:capture` argument, so a fader's `:capture :continuous` needs a 1–2 line extension.
- **Display gap:** the meters don't show a fader's learned bindings. Today `fader-row` (`vibe_controls.clj:103-106`) shows them.
- **Count (`vibe_controls.clj`, 151 lines):**

  | Code | Lines |
  |---|---|
  | Delete `learn-row` 15-44 | 30 |
  | Delete `control-row` 46-58 | 13 |
  | Delete `fader-row` 97-112 | 16 |
  | Delete `controls-panel` 140-151 | 12 |
  | Delete the ns header | most of 13 |
  | Move `role-name` and `learn-all` (60-95) | 35 |
  | Move `fader-buttons` (114-138) | 25 |

  Net: −151 + 60 moved + 12 menu + 2 capture + about 5 (requires, mounting on Perform) − 2 (vibes.clj require and mount) ≈ **−75**.
- **Dead CSS:** `css/vibes.clj:348-359` (`.vibe-control-role`, `.vibe-control-keys`, `.vibe-control-waiting`), ≈12 lines. `#vibe-add-morph` and `.vibe-wizard-status` move with their nodes. `vibe-section-title` stays (`vibes.clj:52,299`).
- **Tests:**
  - These are correct and move: `:162`, `:192`, `:256`, `:303`.
  - **Missed:** `vibes-tab-shows-the-vibes-and-edits-the-first-test` (`test/laser_show/ui_test/vibes_test.clj:65`, `(ui/assert-count! ".vibe-control" 5)`) breaks.
  - The file has 29 refs, not 28.
  - `test/laser_show/subs/vibes_test.clj` (9 refs) tests the subs, which stay.
- **Checklist:** the step "Learn the five controls" (`vibes/library.clj:580`) is pure text, so it needs a Perform link, as U-4 says.
