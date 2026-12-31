# Brief: one plan per big gap

For the agents that write the plans. Read this, then `00-overview.md` in this folder and the jobs your row names in the area reports, then `.agents/rules/planning-guide.md`, which decides the plan's tier and shape.

**Where:** worktree `~/bench/laser-idn-worktrees/beyond-tutorials-build`, branch `beyond-tutorials/build`. Check both first.

**What the owner asked (2026-12-30):** look at the biggest gaps between this app and BEYOND, one agent for each. Nothing is approved to build yet: your plan and its questions are what they decide from.

## The plans

| # | Folder under `plans/` | Owns | Jobs | Leaves to |
|---|---|---|---|---|
| 1 | `2026-12-30-live-sliders` | Changing everything that plays by hand, on screen: size, position, brightness, perhaps colour and speed. Perform's Intensity and Morph meters, which look draggable and aren't. How an on-screen drag and a real fader share one value | A3, A4, B14, C16 | 2: differences between lasers |
| 2 | `2026-12-15-space-time-modulation` (exists: edit it in place) | S5, Laser delay: a move that ripples from laser to laser. Bring its S5 parts up to HEAD, check its design still holds, and say what is left to decide. Leave S1 to S4's record alone | A1, B1; say what S5 does and doesn't give B4 and B6 | 3: the ∿ button itself |
| 3 | `2026-12-30-beat-motion` | Making one cue's size, position or angle move with the beat: the ∿ hidden behind **Numeric**, the range a new wave starts with (BL-12 in `plans/2026-12-03-ux-review/02-building-looks.md`), finding **Spread**. The README's wrong Sawtooth advice for Reveal | C1, C2, C10, C11, C15, E2 | 2: offsets between lasers. E9, a preview in the cue editor: name it, don't plan it |
| 4 | `2026-12-30-keep-whats-playing` | Saving the cues, and perhaps the effect cells, that are on now as one cue in a cell, each part keeping its target, speed and timing | A22, B7, E18 | 5: how cells are triggered |
| 5 | `2026-12-30-play-the-grid` | Playing the grid from the computer keyboard with little or no setup; show only while held, for all cues at once; one look at a time across the grid; back to the last look. The Trigger tooltip that promises a mode the toolbar lacks | A5, A6, A7, A9 | 4: saving a combination. A8, fading between cues: the owner chose a cut |
| 6 | `2026-12-30-clip-fades` | Fading a timeline clip in and out by hand, on one clip or several, and Intensity's curve lane reaching 300 % | D1 | Everything else in the editor belongs to `timeline-panel/integration` |

Where your plan needs a neighbour's part, name its folder under Depends on or in Out of scope. Don't design it.

## Rules

- Write only in your own folder: `00-plan.md`, plus a contract file if the guide's tier 2 needs one. **Don't commit:** six of you share this worktree, and the integrator commits.
- **Check the gap first.** The reports' counts of our side were read, not run, and some may be wrong. Trace the shortest way at HEAD yourself, menus, shortcuts and right-click included, and say in §1 what the report got wrong. If the gap is smaller than claimed, say so plainly: that is a good result.
- BEYOND's side: `.agents/skills/beyond-tutorials/SKILL.md` has the tool; the lessons' text is in `~/bench/beyond-tutorials/videos/`. Look at how BEYOND behaves where it matters to the design. Don't copy a design only because BEYOND has it. This repo is public: no transcripts, pictures or long quotes.
- **Earlier decisions stand** unless the owner changes them. Search `plans/` and git's deleted plans for ones about your part, cite them, and ask when your plan would reverse one.
- **`timeline-panel/integration` is being landed by someone else.** Read what it changes in your files (`git diff origin/master...timeline-panel/integration -- <path>`), and plan for the code after it. Don't touch its worktree.
- The safety stage (AGENTS.md) is ask-first. A plan that lets a control make more light than before says so, and says what E-STOP, BLACKOUT and SHOW LOCK do to it.
- Start no JVM: no tests, REPL, app or kondo. Others are using this machine.
- The smallest change that closes the gap comes first. Split the rest into phases that each ship alone, the most useful first. Say what each phase brings the count down to.
- Name the walk card that proves it (`.agents/skills/ui-walk/jobs/beyond/`) and what its second try should drop to.
- Questions for the owner: only real choices, each with a ★, in words a laser operator uses.

## Reply

Under 2,500 characters: the plan's path and tier; what the report got wrong; the phases, one line each, with the count each leaves; each owner question with its ★; and anything a neighbour's plan must know.
