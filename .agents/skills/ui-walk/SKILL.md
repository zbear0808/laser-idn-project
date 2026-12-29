---
name: ui-walk
description: Have agents do real jobs in the app as a person would, with only a screen, a mouse and a keyboard and no way to read the code, to find common tasks that take more work than they should. Use when the user asks for a usability run, a UI walk, or blind agents trying the app. Linux only.
---

# UI walks

Each walk is one agent, one job and one app. The app runs in real windows on a virtual display, in a sandbox with no network and its own home folder. The agent is a `pi` process whose only tools are those in `hands.ts`: look, mouse, keys, play, watch, note, finish, report.

## Run one

```sh
.agents/skills/ui-walk/walk.sh E2 ~/bench/ui-walks/<run>/E2 91              # job, output folder, a free display number
.agents/skills/ui-walk/walk.sh E2 ~/bench/ui-walks/<run>/E2 91 --rig-only   # the app alone, until ctl/quit exists
UI_WALK_RULES=.agents/skills/ui-walk/replay-rules.md UI_WALK_INPUTS=220 .agents/skills/ui-walk/walk.sh checks.md <out> 91   # replay a list of claims
```

- `java` 25 and `clojure` must be on `PATH`, with `JAVA_HOME` set. The first run unpacks Xvfb, openbox and xdotool into `~/.cache/ui-walk`, without root.
- `UI_WALK_MODEL` and `UI_WALK_PROVIDER` pick the model (default Opus 5.6 on Bedrock).
- An app takes about 1 GB and up to 3 cores: two walks at once on 8 cores, and none beside a benchmark or a timed test run.
- Run every walk of a batch from one commit.

## What a walk leaves

In its output folder:

- **The result and the report:** the outcome and inputs of each try, and the agent's findings, as JSON.
- **The log:** every tool call, with the inputs used so far. Counts come from here, not from the agent.
- **The shots:** every picture, numbered as the report cites them.
- **The dumps under ctl:** the shows as they were at the end of each try, as EDN, to check a "done".
- **The app's log, the agent's errors and its session:** for when something broke.

## Read the results

1. Check each "done" against the saved show and the pictures. An agent can believe it succeeded.
2. Drop findings that come from the agent's aim, eyesight or speed, and any the rig causes.
3. Hard only on the first try means hard to find. Still long on the second means tedious.
4. Replay every High from a fresh app before reporting it (`replay-rules.md`, with a card that lists the claims). Before calling a command missing, look for it in the code: it may exist with no menu.
5. Only then read the code for the cause, and mark what `plans/` or an unmerged branch already has.

## Add a job

A file in `jobs/`: who the person is, what they need and how they'll know it worked. Don't name the app's features or controls. The app starts with First Light and two lasers, Stage Left and Stage Right (`app.clj`).
