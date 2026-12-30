# Timeline user walks: blind agents do real jobs in the timeline editor

**Status:** In progress (2026-12-29)   **Last verified against:** ef5f93918
**Depends on:** none   **Supersedes:** plans/2026-12-12-agent-usability-runs   **Related findings:** 2026-12-03-ux-review 03 (TS-1 to TS-20) and 09

## Start here

Fourteen agents each get one job a laser operator would really do with the timeline, and a mouse, a keyboard and a screen to do it with. They have no way to read the code. We collect the jobs that took more work than they should, replay the worst ones to be sure, and hand you a ranked list.

A probe on this machine showed the setup works (§1). P1 is built: `.agents/skills/ui-walk/`. Its check passed: an agent dragged a clip, played, undid and sent timed keys through the tools, and could not read a file. The owner took every ★ in §8 (2026-12-29), with one change: the walks use Opus 5.6 (`us.anthropic.claude-opus-5-6` on Bedrock). P2 to P4 are done: read [01-report.md](01-report.md). The owner chose findings 1 to 9 (2026-12-29): each gets its own plan, briefed in [brief-plans.md](brief-plans.md). The nine plans are written; [02-order.md](02-order.md) has their questions, build order and overlaps. Wave 1 is built and on master; its five finished plans are deleted (git keeps them). **Next is** wave 2, once the owner has answered detail-panel-clip's D1 to D3 and said go to effect-cards-fold.

## 1. What the probe showed

Ran at `ef5f93918`, on a private virtual display (Xvfb with the openbox window manager, unpacked without root), with real X input from `xdotool`.

| Question | Result |
|---|---|
| Does the full app run where nobody sees it? | Yes, 32 s from launch to ready, in real windows with real menus |
| Do mouse, right-click and keys work? | Yes: Shows → right-click First Light → Open in Editor → Play |
| Does drag-and-drop work? | Yes: Star dragged from the browser onto a track made a clip. The headless setup agents use today can't do this (`.agents/skills/plorer/SKILL.md:233`) |
| Cost of a look | 0.2 s a screenshot; a click with its settling time about 1 s, a drag 2.6 s |
| Memory and CPU | About 0.9 GB per app, up to 3 cores while playing (software drawing). This machine has 8 cores and 6 GB free, so **two walks at once** |

It also turned up a likely first finding: after dropping a clip from the browser, **Space doesn't play**. It works again after a click on the timeline. The window had focus both times. Cause not looked into.

Not checked yet: what the preview shows with no laser added, and `pi` running with only our tools. Both are P1's first steps.

## 2. Why the earlier plan is replaced

`2026-12-12-agent-usability-runs` drove the app through plorer from its REPL. That can't drag, and it finds controls by id, so an agent never has to *see* a button to press it. It also kept agents out of the code only by asking. And it waited on a simulated studio that these jobs don't need.

## 3. How a walk works

**What the agent has.** `pi` started in an empty folder with built-in tools, MCP, skills and AGENTS.md all off, and one extension loaded:

| Tool | Does |
|---|---|
| `look` | A screenshot, whole or zoomed on one area |
| `mouse` | Click, double-click, right-click, drag, scroll, hover, with Shift, Ctrl or Alt held |
| `keys` | A key, a chord, a held key, or typed text |
| `play` | Several timed inputs in one call, such as four hits on the beat |
| `watch` | A strip of screenshots over a few seconds, to see movement |
| `note` | A diary entry: what I wanted, expected and got |
| `finish` | Done, or gave up and why |

No tool reads files, runs commands or reports app state.

**What each walk does.**
1. **First try.** Do the job as the persona, noting each surprise. Stop at 120 inputs, or when a real person would give up. Giving up is a result.
2. **Again, the short way.** The app resets and the agent repeats the job by the shortest route it now knows.
3. **Say what it should have taken**, and how BEYOND, Ableton or another tool they know does it. That comparison is from the model's memory and is marked so.

The second pass is what answers your question. Hard only the first time means it's **hard to find**. Still long the second time means it's **tedious**, whoever does it.

**Safety.** The app starts with `start-test!` (`src/laser_show/app.clj:379`), inside a sandbox with no network, its own home folder and its own rig file. It can't reach a laser, a CDJ or your projects.

## 4. The jobs

Each agent gets the story and nothing about which feature to use. Songs are given as a written bar sheet with a BPM, because the app plays no audio.

| Id | Who | Job |
|---|---|---|
| **Live** | | |
| L1 | Touring operator | Doors in 10 minutes. The DJ's edit has 8 extra bars before the drop: make everything from bar 33 come 8 bars later |
| L2 | Touring operator | The show is playing and the DJ is stretching the breakdown. Hold those 4 bars until he lets go, then carry on into the drop |
| L3 | Touring operator | The right-hand laser dies mid-show. Get its parts onto the left one without stopping |
| **Busking** | | |
| B1 | Club busker | Run a show as a bed, throw extra looks over it by hand, then get back to just the show |
| B2 | Club busker | Record 16 bars of playing from the keyboard, tighten the late hits, and keep the better of two tries |
| B3 | Club busker | From nothing, get a 4-bar loop running quickly, then swap one look in it while it plays |
| **Building and editing** | | |
| E1 | Ableton user, new to lasers | Build 32 bars from a bar sheet: quiet verse, rising build, big drop |
| E2 | Ableton user, new to lasers | Use the chorus at bar 17 again at bar 49, in red, leaving the first one as it was |
| E3 | Show programmer | Fade in over 4 bars, spin faster toward the drop, strobe the last bar |
| E4 | Show programmer | Left and right answer each other every beat for 8 bars |
| E5 | Show programmer | Client notes on a show someone else made: "the thing around one minute is too fast and too bright, and the big circle should land 2 beats sooner" |
| **From Pangolin BEYOND** | | |
| P1 | BEYOND user, 10 years | Put one colour chase over six different clips at once, then change its speed in one place |
| P2 | BEYOND user, 10 years | Lyrics: four words, each on its own beat, each coming in a different way |
| P3 | BEYOND user, 10 years | Take the drop from one show and use it in another, then set that show to start at timecode 01:00:00:00 |

L1–L3, B1, E2, E5 and P1 start from a prepared copy of First Light, the show every new project comes with.

## 5. Turning walks into findings

Example record:

```clojure
{:job :E2 :outcome :done            ; or :gave-up, :out-of-inputs, :wrong-result
 :first-try {:inputs 74 :wrong-turns 6}
 :short-way {:inputs 31}
 :should-take 8
 :findings [{:kind :tedious         ; or :hard-to-find :unclear :no-feedback :surprising :bug
             :wanted "Copy the whole chorus, all tracks"
             :got "Pasted onto one track only"
             :shots ["012.png" "015.png"]}]}
```

- **Counts come from the tool's log**, not from the agent. A drag counts as one input, and `look`, `watch` and `note` count as none.
- **"Done" is checked.** `finish` saves the show's data and a picture. I compare them, and the pictures taken while it played, with the job, since an agent can believe it succeeded.
- **Agents' own trouble is thrown out.** They misread small icons and miss small targets, and they're slow, so no finding rests on speed. A finding that depends on one of these is dropped, or kept only if a person would plausibly hit it too.
- **Everything ranked High is replayed** from a fresh app by a second agent that sees only the steps. If it doesn't happen again, it isn't reported as High.
- **Only then does anyone read code**, to name the cause and the `file:line`, and to mark what `plans/` already tracks or an unmerged branch already fixes.
- **Ranking:** how common the job is, times the inputs wasted, with anything that could go wrong in front of an audience first.

The report is `01-report.md` here: the top ten with pictures, the full table, the jobs that went well, and a suggested fix and size for each.

## 6. Phases

| Phase | What | Done when |
|---|---|---|
| **P1 Rig** | NEW skill `.agents/skills/ui-walk/`: set-up script, launcher, the `pi` extension, the job cards; its line in AGENTS.md | A scripted walk repeats §1's drag and playback through the tools, and an agent asked to read a file can't |
| **P2 Trial** | E2 and B1, one at a time. Fix the tools and wording | Both logs make sense to a reader, and no finding is the rig's own fault |
| **P3 Walks** | The other twelve, two at a time | Every job has a record, including the ones given up on |
| **P4 Report** | Check results, replay the Highs, find causes, rank | `01-report.md` is committed and you have the top ten |

- **Time:** roughly 2 to 3 hours for me to do all four: about 30 minutes for P1 and P2, 1 to 1.5 hours of walks, and the rest checking. The walks are the uncertain part; P2 gives a real figure.
- **Latest code:** P3 starts from master as it is then, and every walk uses that one commit. `lanes-on-demand/build` changes how automation is added (E3, P1), so it's worth having landed first. `timeline-smooth/build` is also waiting.
- **Shared machine:** walks would spoil a benchmark, so P3 waits until none is running.

## 7. Reuse, tests and what's left out

| Existing | Use |
|---|---|
| `laser-show.probe` (`dev/laser_show/probe.clj`) | Starts the isolated app, with a small script that starts the show clock and waits |
| First Light (`dev/laser_show/builtin_show.clj`) | The show to edit |
| ux-review 03 and 09 | What's already known, for marking repeats |

Nothing in `src/` changes, so there is no app state, event or saved format to plan. The rig's tests are P1's scripted walk and its can't-read-files check.

Left out: other tabs except where a job leads there; MIDI controllers and CDJs (keyboard and mouse only); how good a show looks; reaction time and feel on stage; fixing what's found.

## 8. Decisions for you

- **D1. What do agents know going in?** Blocks P2.
  - ★ Only their persona's background and what's on screen, so missing guidance shows up.
  - The README's timeline section too. Fairer to a user who reads manuals, but hides things that are hard to find.
- **D2. Which model walks?** Blocks P2.
  - **Decided: Opus 5.6 for all fourteen.** ★ was a strong one, Opus 5.5. Weaker ones misread the screen more, and that noise costs checking time.
  - A cheaper one, such as Sonnet 5.5. Token cost isn't known for either until P2.
- **D3. What happens after the report?** Blocks nothing before P4.
  - ★ Stop there, and you pick what gets fixed.
  - Go straight on to fix the small ones (labels, focus, missing shortcuts), each with a test.

Reply "all ★", or name the ones you'd change. Jobs to add or drop from §4 are welcome too.
