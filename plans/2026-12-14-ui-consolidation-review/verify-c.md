# Verify C: 06-css-subs.md Y-2 and Y-3

Verifier: read-only, at HEAD 6e3c5ccc. `src/` is the same as 4e9fd7bd: `git diff --stat 4e9fd7bd HEAD` touches only `plans/`. Probes were run outside the repo (`/tmp/verifyc/`) with `clj -M:mac-arm -i`: `p.clj` writes out `list/list`'s generated CSS, and `dups.clj` is 06's dedup probe run again (518 leaf rules, which matches 06).

## Y-2: drop-target rules written twice; the depth-0 border wins

**Verdict: Confirmed (bug and saving). The severity is overstated: Med/Low, not High. The test-coverage claim is wrong.**

Evidence:
- `css/list.clj:91-107` nests `.group-header-drop-into/-before/-after` under `.group-header`. `:116-133` writes `.group-header.group-header-drop-*` again with the same bodies. `:224-229` adds `.group-header.group-depth-N {:-fx-border-color (depth d)}` to the same hash map (`into {…} (for …)`), so cljfx.css writes the rules in hash order.
- In the generated CSS (1-indexed; 06 used 0-indexed, off by one):

  | Line | Selector |
  |---|---|
  | 8 | `.group-header.group-depth-3` |
  | 26 | `.group-header.group-header-drop-into` |
  | 32 | `.group-header.group-header-drop-after` |
  | 51 | `.group-header.group-header-drop-before` |
  | 60 | `.group-header.group-depth-2` |
  | 66 | `.group-header.group-depth-1` |
  | 69 | `.group-header.group-header-drop-after` |
  | 120 | `.group-header.group-header-drop-into` |
  | 140 | `.group-header.group-depth-0` |
  | 143 | `.group-header.group-header-drop-before` |

- Every one of these selectors has two classes, and all are in one stylesheet, so in JavaFX the later rule wins. `.group-depth-0` (140) comes after both `drop-into` copies (26, 120) and both `drop-after` copies (32, 69). A depth-0 header in drop-into or drop-after state therefore gets `-fx-border-color: #4A7B9D` (`theme.clj:22` cat-blue, `:115` depth-0), not `#4992db` (`:18`, `:102` drop-target-border). `drop-before` is unaffected, because 143 comes after 140. Depths 1–3 are unaffected: a drop copy comes after each of them.
- `views/components/list.clj:95` always adds `group-depth-N`, and `list_dnd.clj:76-94` adds and removes the drop classes, so the clash really happens.
- Only the border colour is wrong. The background (`#4992db`), width and glow still apply, and the two colours are both blue. That makes it a minor cosmetic bug, not a High one.
- The fix is sound. `.group-depth-N` becomes a single class (specificity 1), every drop rule (2 classes) beats it in any order, and no other rule uses `group-depth-`.

Numbers: deleting `list.clj:116-133` removes **18 lines**: 3 rules of 5 lines plus 3 blank lines. The saving is right.

Risk correction: 06 says `cue_chain_list_test` "covers the classes". No test refers to `group-header-drop-*` or `group-depth-*` (grep of `test/`), so nothing checks this. The ids are unaffected. The "deletion reshuffles the hash order" explanation of consolidation's verify-a was not re-run (*unverified*), but it fits the equal-specificity cause that verify-a gave (`verify-a.md:32`).

## Y-3: ~50 module classes copy a typography role

**Verdict: The CSS dedup is confirmed and the line saving is about right. The count, the severity and the risk are overstated.**

- **Groupings:** I ran the probe again, and every group in the table appears with identical property maps (`/tmp/verifyc/dups.out`). File:line for each rule: `visual_editors.clj:17`; `typography.clj:16,25,30,47,51`; `cue_chain_editor.clj:58,62`; `rekordbox_import.clj:13,19,25,54,71,74,92,95`; `timeline.clj:79,128,267,275`; `zones.clj:40,89,116,160,209`; `components.clj:125`; `theme.clj:168`; `vibes.clj:112,190,364`; `list.clj:166`.
- **"~50" is overstated:** the table names about **24** module classes to remove, not ~50.
- **Line saving, counted per rule** (key line + body + blank line where the module uses one):

  | Row | Saved |
  |---|---|
  | hint | 4–5 |
  | text-secondary 10 | 7 |
  | label-section (12 − 4) | 8 |
  | warning | 9–10 |
  | text-muted 11 bold | 4 |
  | label-muted (12 − 3/4) | 8–9 |
  | placeholders | 7–8 |
  | vibe-badge (14 − 4/5) | 9–10 |
  | text-muted 10 | 3–4 |
  | rk-chip | 3 |

  **Total ≈ 60–68 lines; 06's ≈ 60 holds.**
- **Row caveats:**
  - `.step-number` keeps its compound modifier at `zones.clj:212`, so it can't simply be deleted.
  - `.pattern-pad .pattern-pad-keys` (`zones.clj:160`) is a descendant selector, not a leaf class.
  - `rk-chip-*` is built with `str` (`views/dialogs/rekordbox_import.clj:141`).
- **Severity:** about 60 CSS lines and no bug. That is **Med**, not High.
- **The risk claim "none; no test selects by class" is wrong:**
  - `test/laser_show/views/step_grid_desc_test.clj:48` finds hints by class: `desc/with-class % "zone-pattern-hint"`. Renaming `zone-pattern-hint` breaks that test unless the test changes with it.
  - `zone-pattern-hint` is stacked on `label-hint` at `zone_pattern_editor.clj:243,283` and `step_grid.clj:387`. Today the zones stylesheet loads after typography (`css/core.clj:24-40`), so its size 11 beats `label-hint`'s 10 while the italic stays. If the replacement `label-muted` lives in typography, which one wins depends on the hash order within that module, so the look can change. Those three sites need `label-hint` dropped, or the result checked.
  - The ids the tests use (`#vibe-wizard-status`, `#target-from-*`) are confirmed as ids, and are safe.
  - `.target-chip .label` (`zones.clj:24`) is more specific than either class, so `target-from` is unaffected.

**Corrected numbers:** ≈ 24 classes (not ~50), ≈ 60–68 lines, Med. Cost: `step_grid_desc_test` must change, plus a check of the look on the 3 `label-hint`+`zone-pattern-hint` sites.
