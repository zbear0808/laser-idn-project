---
name: ui-walk
description: Run a usability test of any part of the app. Blind agents do real jobs as a person would, with only a screen, a mouse and a keyboard, to find what is hard to find, tedious, silent or broken; then their claims are checked, replayed and traced to code in a report. Use when the user asks for a usability test or run, a UX or user test, a UI walk, "have agents try the app", "is this easy to use", or to replay UI claims. Linux only; costs about $3 a walk.
---

# UI walks

One walk is one agent, one job and one app. The app runs in real windows on a virtual display, in a sandbox with no network and its own home folder. The agent sees pictures and sends mouse and keys (`hands.ts`); it can't read files or code. It does the job, the app resets, it does it again the short way, then it reports.

You carry the request through: every step below, in order. All commands are `.agents/skills/ui-walk/walks.py`, shortened here to `walks.py`; `--help` lists them.

## 1. Choose the jobs

Ready ones are in `jobs/timeline/`: L1 to L3 live, B1 to B3 busking, E1 to E5 building and editing, P1 to P3 from Pangolin BEYOND. In `jobs/beyond/`, V1 to V14 are jobs BEYOND's own tutorials make look easy (the `beyond-tutorials` skill; `plans/2026-12-30-beyond-tutorials/00-overview.md` has BEYOND's count for each, to compare with). For another part of the app, write 4 to 14 cards in a folder of their own, `jobs/<area>/<id>.md`:

- **Who:** two sentences. A name, their trade, the programs they know, and that this one is new to them. It decides where they look first, so mix them: a newcomer, someone who does this nightly, someone from a rival program. Copy one from the timeline cards when it fits.
- **What they need, and why now,** in their words, with the numbers that make the result checkable (bars, BPM, names, how many).
- **How they'll know it worked.** End on something they can see, such as playing it back.
- **Never name the app's features, tabs or controls.** "Keep bars 9 to 12 going round", not "use Loop".
- Choose jobs people do often, or in front of an audience. One goal each, doable in 120 inputs.

A header sets where the app starts, all optional:

```
---
start: blank              # first-light (default: the project a new user gets), blank, or a saved project beside the card
lasers: Left, Right       # default Stage Left, Stage Right; none for an empty rig
inputs: 150               # default 120
---
You are Ana. ...
```

Say in the card what is there at the start. The rig has no sound, MIDI, CDJs, network or real lasers, so a scan finds nothing: leave out jobs that need them.

## 2. Say what it costs, then try two

A walk on Opus 5.6 is about $3 and 14 minutes ($1 to $8, 4 to 26 minutes), and replaying the claims adds about a third. **Tell the user the total before a full run**, unless they already agreed to one.

```sh
export JAVA_HOME=... PATH=$JAVA_HOME/bin:...    # java 25 and clojure
walks.py start timeline-trial E2 B1 --dry-run   # the walks, the cost, the time
walks.py start timeline-trial E2 B1             # returns at once
walks.py status timeline-trial                  # how far is it? ask as often as you like
walks.py wait timeline-trial --minutes 30       # or wait: 0 all done, 1 something has no report, 2 still going
```

Runs go in `~/bench/ui-walks/<run>`, or `UI_WALK_HOME`. Read both trial reports and some of their pictures. Fix a card that misled its agent and a rig that got in its way before going on.

## 3. The full run

`walks.py start <run> timeline` takes a folder of `jobs/`, ids, card files or `all`. It walks two at a time (`--at`; two suit 8 cores and 6 GB free) and ends with a finished file and summary.md in the run's folder.

- It waits while a benchmark or timed tests run, for hours if need be (`status` says what for), and `walks.py quiet` does the same for your own JVMs. It knows them by script name (`UI_WALK_TIMED`) and by the lock file benchmarks share on this machine (`UI_WALK_LOCK`): set these for others. Don't start a benchmark while it walks.
- Commit first. It refuses to mix versions of the app: stay off that worktree's `src/` until it ends.
- A walk that fails doesn't stop the others. `start` with the same run name walks again whatever has no report. To redo one that has, rename its folder to `<job>-void`.
- **Never look for a run with `pgrep`:** the pattern matches the waiting command itself. Use `status`, `wait` and `stop`.
- `UI_WALK_MODEL` and `UI_WALK_PROVIDER` change the model. Credentials that run out mid-run show in the summary; renew them and `start` again.

## 4. Check the results

```sh
walks.py summary <run>          # numbers, and the findings grouped (also in summary.md)
walks.py summary <run> E2 L1    # those walks' full reports: steps, ideas, pictures
walks.py shows <run> [E2 L1]    # what each try left: clips by track, length, tempo, loop, timecode, and what else changed
```

1. **Is each "done" true?** Compare `shows` and the last pictures with the card. Agents can believe they succeeded.
2. **Read the groups.** They go by shared words alone: split those that hold two problems, join those that say one thing differently. Then count walks per problem.
3. **Throw out the rig's faults and the agent's own.** Aim, eyesight, speed and "it took me long" are the agent's. Look at the cited pictures. Rig faults met so far:
   - learned keys and Alt-click did nothing: the rig had no input mapper running, and its window manager kept Alt (both fixed)
   - letters scrambled in a search box: only at machine typing speed, never at a person's 120 ms a letter
   - a feature that needs sound, a device or the network looks broken
4. **Long only on the first try means hard to find; still long on the second means tedious.** Compare both with what the agents say it should take, which is a guess.

Each walk's folder has the log of every call, the numbered shots, the saved states under ctl, the app's log and walk.out, for when something broke.

## 5. Replay the claims

Replay every finding you'd call High, and any you doubt, from a fresh app. Write a card like `jobs/replay-example.md`: `kind: replay` in its header, then numbered checks, each with exact steps and "Report: …", in neutral words and without your opinion. About 8 to a card. Leave out who found it.

```sh
walks.py start <run>-replay R1.md R2.md     # about $6 and 22 minutes a card
walks.py summary <run>-replay               # TRUE, FALSE, PARTLY or UNSURE for each, with what was seen
```

One that doesn't hold isn't reported as a problem; say it was checked and false.

## 6. Find the causes

Only now read the code.

- Name the cause and its `file:line` for each finding you keep. Say it was read, not tested.
- **Before calling a command missing, look for it:** key handlers, menus, the README. Two walks asked for "insert time" and "loop selection"; both existed as shortcuts in no menu. That is a finding, but another one.
- Behaviour that looks wrong may be a decision: read the tests and docstrings.
- Mark what `plans/` or an unmerged branch (`scripts/lanes`) already has.

## 7. Report

Write it in a plan folder, as `plans/2026-12-28-timeline-user-walks/01-report.md` does:

1. **The short version:** jobs done, inputs used against needed, the two or three causes behind most of it, what people liked.
2. **Top ten,** ranked by how common the job is times what it wastes, with anything that can go wrong in front of an audience first: what happens, walks that met it, cause, fix and size, a picture.
3. **Also found,** and **not problems, or not shown to be.**
4. **The jobs:** inputs on each try, what it should take, what it went on.
5. **Suggested order,** then **how far to trust this:** commit, model, cost, what was checked and what wasn't, rig changes mid-run.

Copy the few pictures it needs beside it; the rest stay out of git. Agents find dead ends, hidden commands and silent failures. They say nothing useful about feel, speed or looks, and one agent per job means "1 walk" can still be common. Stop there: the user picks what gets fixed. Commit the new cards.

## The rig

The first run unpacks Xvfb, openbox and xdotool into `~/.cache/ui-walk` (Debian or Ubuntu, no root). To work on the rig, `walk.sh <out-dir> --rig-only` starts the app alone; its display number is in the display file there, and creating ctl/quit ends it.
