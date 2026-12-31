# Brief: read BEYOND's tutorials, find what is much easier there

**The question, from the owner:** are there jobs that are much easier in Pangolin BEYOND than in this app? Your answer picks what blind agents will try in the app next (`.agents/skills/ui-walk`).

**Where:** worktree `~/bench/laser-idn-worktrees/beyond-tutorials-build`, branch `beyond-tutorials/build`. Read-only but for your report. Others work beside you: write no other file here, start no app, run no tests.

**Read first:** `.agents/skills/beyond-tutorials/SKILL.md` (the tool, and how to count), this app's `README.md`, and `plans/2026-12-15-beyond-gaps/00-overview.md` (a comparison by feature; parts are out of date, since much of it has been built). Then every lesson in your list, whole.

## What to do

1. Pull out the **jobs** the lessons do, as an operator would say them, naming no feature of either program. Merge lessons that do one job. Leave out jobs only a Pangolin owner has (licences, FB4 files, their cloud).
2. For each, the shortest way in BEYOND that a lesson shows, and the shortest way here. Look here in the README first, then in the code: menus, shortcuts and right-click items are easy to miss, and a false "can't" is the worst mistake you can make. Before writing one, search `src/` three ways.
3. Count inputs on both sides from the same start: the main window open, with what a new project has. Name what each side needs made beforehand, and count it if the other side doesn't need it.
4. For every job you call **much easier there**, look at the pictures (`tutorials.py sheet`) and count what you see. Narration skips clicks.

**Much easier there** means half the inputs or fewer and at least three saved, or that here you must know something the screen doesn't show. A tutorial shows what its maker does well, so say as plainly when this app is the easier one.

## Your report

Write it as you go. Own words only: this repo is public, so no transcript, no pictures, and no quote longer than a few words.

```markdown
# <Area>: jobs in BEYOND's tutorials, and here

**Status:** Review (2026-12-30)   **Last verified against:** <HEAD's short hash>

## The short version
Three to six sentences: what is much easier there, what is easier here, what surprised you.

## Jobs
### <letter>1. <the job in a few words>
- **Job:** what the operator wants, and when they'd want it
- **BEYOND, <n> inputs** (counted from pictures | from narration): the steps. `<video id> <time>`, <year>
- **Here, <n> inputs** (read, not run): the steps. README section or `file:line`
- **Verdict:** can't here | much easier there | about the same | easier here. One sentence on why
- **How often:** every show | often | seldom
- **A walk could try it:** yes | no, it needs <sound, MIDI, DMX, a network, a second screen>
- **Already tracked:** `plans/<path>` or a branch | no

## Worth walking
The five best, most telling first, each with one line on what a blind agent would have to do.

## Lessons with nothing to compare
Ids and a reason of a few words.
```

Reply with your five best, the counts of each verdict, anything you couldn't settle, and the report's path.
