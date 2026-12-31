# Tech debt sweep: what the deslop pass found

**Status:** Ready (2026-12-31)   **Last verified against:** `97195eadd`
**Depends on:** none   **Supersedes:** none   **Related findings:** 02 #4, 04 "Time as text", 06 (track helpers), 09 #3

## Start here

Four read-only reviews ran beside the repo-wide `deslop` pass (landed as `001c38158`). The owner agreed on 2026-12-31 to add their findings to this plan. **Next is** § 1 with batch 2 of `tech-debt-phase2`, whose files it shares. Each bug gets a failing test first. *Checked* means read again in the code at the commit above; *Reported* rests on its reviewer.

Already fixed on master, so not here: Enter comped the wrong take (`select-range` in `events/handlers/timeline/common.clj` now drops the time selection), and Enter on an unnamed cell added an undo step (`inline_edit.clj` `finish!`).

## 1. Bugs that change a show or mislead

| # | Bug | Where | Fix | Status |
|---|---|---|---|---|
| 1 | Insert Silence and Delete Time move a take's clips and not its `:spans`; Delete Time leaves take clips inside the cut. Take at [8, 12), insert 4 at 0: clip 12–16, span 8–16 | `timeline/region.clj` `insert-silence`, `delete-time` | Map the spans as the items are, cut take lanes too; both ops join `takes_walk_test` | Checked |
| 2 | Consolidating one clip over a wider region shifts its content: a clip at 2 over [0, 8) plays 2 beats early | `timeline/region.clj` `consolidate`, the one-light branch | Move `:timeline/offset` with the start, or use the group branch if a negative offset isn't dark before the content. Give `consolidate-preserves-offset-and-multiple-clips-test` a wider region | Checked |
| 3 | A rekordbox track of unknown length reads as 0, not nil: it beats OneLibrary's real length in a merge, and two such tracks with one title and artist are `:matched`, not `:suggested` | `rekordbox/pdb.clj` `:duration-ms`, `:file-size` | 0 is nil in `track-map` | Checked |
| 4 | A Reroute's place menu drops the "audience" mark | `parameter_controls.clj` `ref-menu-items` | 02 #4 has it. Take it early: it is where a picture is sent to the crowd | Checked |

## 2. Small bugs

| # | Bug | Where | Status |
|---|---|---|---|
| 5 | C arms a track while its show records; the arm button's handler refuses | `events/handlers/timeline.clj` `handle-toggle-arm-track`, `recording.clj` `handle-arm`: one handler | Checked |
| 6 | A text tempo in a show throws in the import dialog's sub | `rekordbox/apply.clj` `tempo-difference`: read with `cue-timing/tempo` | Checked |
| 7 | The default project name uses the computer's calendar and digits (year 2569 in Thai) | `state/persistent.clj` `get-default-project-filename`; with 04's one `time-text` | Checked |
| 8 | A cell's badge counts items that make no light; `cue-refs` skips them. Likely never seen | `routing/targets.clj` `content-resolutions` | Checked |
| 9 | Enter doesn't submit Add Projector or the zone group editor | no `:default-button` in either dialog | Checked |
| 10 | The two exports name a cue differently, and the ILDA one offers `A/B: x.ild` | `events/handlers/ilda.clj`, `services/export.clj` `title` | Reported |
| 11 | "TC" and "MTC" for one setting; 239.6 s is 3:59 and 4:00; "29.97 DF" and "29.97 fps" | `show_table.clj`, `timeline/inspector.clj`, `subs/rekordbox.clj`, `rekordbox_import.clj`: one writer each in `common/text.clj` | Checked |
| 12 | A selected effect the app doesn't know says "Select an effect from the chain" | `effect_parameter_editor.clj` `placeholder` | Reported |
| 13 | With keyframes on, an effect without `:ui-hints` shows ∿ on its numbers and a click does nothing | `effect_parameter_editor.clj` always takes the modulatable list; `effect_param_ui.clj` picks | Reported |
| 14 | A failed write names a temp file | `03-errors` P3 of phase 2 covers it | Covered |

## 3. Cleanups, low risk first

- **Dialogs' Cancel and OK row** is written in nine dialogs: two helpers in `dialogs/common.clj`. Leave `confirm` and `hazard`: which key answers there is a safety choice. About 55 lines.
- **Six off-thread effects** in `events/core.clj` repeat one answer shape. About 25 lines, after phase 2's `errors` lane.
- **Title bar:** five identical menu wrappers. About 38 lines.
- **Remove and Forget** build the same question (`projector.clj`, `rig.clj`). About 15 lines.
- **Item cutting and shifting** is written twice across `region`, `takes` and `model`, and three envelope ops in `model.clj` are one function. About 65 lines, with 2.7.
- **Tests:** eleven private "run an event" loops (09 #3) drop `:dispatch-n` or let an unregistered effect pass; `ui_test/clipboard_test.clj` has a wait with no timeout; `takes_walk_test` reads a clip's missing start as 0, so losing one can pass.
- **Not worth it now** (medium risk): one rename field for three, the parameter controls' rows, `playback.clj`'s two chase loops on the tick.

## 4. Decision

- **Project Save where the file system can't replace a file in one step.** The owner was asked on 2026-12-31 and took the ★: no fallback, the save is refused and says so, since a failed save is safer than a half-written show. `03-errors` P3 of phase 2 plans the plain replace for the show too; that row changes. The rig, settings and exports keep theirs.
