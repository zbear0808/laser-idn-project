# Brief: one plan per walk finding

For the agents that write the plans. Read this, then `01-report.md` in this folder (your row, "Also found", and the caveats), then `.agents/rules/planning-guide.md`, which decides the plan's tier and shape. AGENTS.md is already in your context.

## The owner's rulings (2026-12-29)

- Plan findings 1 to 9. **Not 10** (search words): leave it out of every plan.
- **Escape turns on BLACKOUT, not E-STOP.** This replaces the report's "keep the key" for 5.

## The plans

| # | Folder under `plans/` | Owns | Leaves to |
|---|---|---|---|
| 1 | `2026-12-29-edit-many-clips` | With several clips selected: shared settings (colour, length, target, params), trimming together, dragging to other tracks together, one effect put on all; Shift and Ctrl-click on a clip's body | 9: swapping what a clip draws |
| 2 | `2026-12-29-editor-preview` | A picture inside the timeline editor | 4: the words when the master is at zero |
| 3 | `2026-12-29-editor-keyboard-focus` | Who gets a key in the timeline editor: Space, F9 and learned keys after a click, a drop, a typed number, or Record; Enter and Escape leaving a number box | 5: what Escape does once nothing else takes it. 8: the Period field |
| 4 | `2026-12-29-master-in-sight` | The Master automation shown outside Automation Mode; saying why the picture is black | 2: the editor's own preview |
| 5 | `2026-12-29-escape-blackout` | Escape as BLACKOUT in every window (one key, one meaning), the menu item's key, E-STOP and BLACKOUT shown in the timeline editor, the README | 3: leaving a number box |
| 6 | `2026-12-29-loop-that-fits` | What Loop covers when first switched on, the playhead staying put, the range as numbers in bars, a loop switch in the Shows player; ⏮ in that player starting another show; the click on the ruler at the show's end | 7: the Loop Selection menu item |
| 7 | `2026-12-29-time-commands-menu` | The commands that exist only as shortcuts, put in menus with their keys, and in the README | 6: how Loop behaves |
| 8 | `2026-12-29-keyframe-period` | Typing in Period (and any other number field with the same fault), and what period and loop mode a new keyframe animation on a clip starts with | 3: where the keyboard goes after Enter |
| 9 | `2026-12-29-replace-clip-content` | Swapping what one or many clips draw, keeping time, track, target and effects; what a drop on a clip does | 1: the panel for several clips |

Two more (the owner, 2026-12-29). Plans 1 to 9 are answered and Ready, and 3 to 8 are being built now:

| # | Folder under `plans/` | Owns | Leaves to |
|---|---|---|---|
| 11 | `2026-12-29-detail-panel-clip` | The left part of the editor's bottom panel (`timeline/inspector.clj`): the preset's settings folding away; what it lists when a track, a folder or a group is selected | 12: the effect cards. 1: the panel for several clips |
| 12 | `2026-12-29-effect-cards-fold` | The right part (`timeline/device_chain.clj`): folding an effect's card, as Ableton folds a device | 11: everything left of the cards. 2: the picture beside them |

Where your plan needs a neighbour's part, name that plan's folder under Depends on or in Out of scope. Don't design it.

## Rules

- Write only your own folder: `00-plan.md`, plus a contract file if the guide's tier 2 needs one. **Don't commit**, and touch no other file: nine of you share this worktree, and the integrator commits.
- Re-check every claim in the report against the code at HEAD before you build on it: its causes were read, not tested. If the report is wrong, say so in §1.
- **Start no JVM:** no tests, REPL, app, kondo or `plans_check`. A latency benchmark is running on this machine. Use grep, git and reading.
- Match the plan to the change. A one-line fix is a Tier 0 or Tier 1 brief of 40 lines or fewer, not a full template.
- Prefer the smallest change that fixes what the walker met. Split anything bigger into phases that each ship alone, the most useful first.
- Follow Ableton where it has a clear answer: the editor already does, and the walkers expected it.
- For each plan, name the walk to run again afterwards (`.agents/skills/ui-walk/jobs/timeline/`) and what its inputs should drop to.
- Questions for the owner: only real choices, with a ★, in words a laser operator uses.

## Reply

Under 2,500 characters: the plan's path and tier; its phases, one line each; what the report got wrong; each owner question with its ★; and anything a neighbour's plan must know.
