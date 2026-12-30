# Agent usability runs: agents do user tasks in a simulated studio and report friction

**Status:** Superseded (2026-12-28) by `plans/2026-12-28-timeline-user-walks`   **Last verified against:** 80bead59
**Depends on:** journey-tests/P1 (the simulated studio)   **Supersedes:** none   **Related findings:** 2026-12-03-ux-review 00 §1 (nine hand-run reviews), 09 (task list)
Companion: `plans/2026-12-12-journey-tests/00-plan.md`.

## Start here
Nothing is built. The 2026-12-03 UX review was one manual fan-out of nine reviewers that read code and screenshots. This plan makes that a repeatable workflow you can start with one command, where agents **use** the app like a person: blind to the source, one task each, in a studio with simulated lasers, controllers and CDJs. Each run ends in a ranked friction list. Next is your answers to §10, then P1 (the studio, shared with journey-tests P1), then P2 (the task cards and runner).

## 1. Current behaviour
- Agents can already drive the live UI: `plorer` skill (`.agents/skills/plorer/SKILL.md`, helpers `helpers.clj`: `click!`, `fill!`, `outline`, `shot!`, `wait-for`) and the app-repl skill (REPL or one-shot `laser-show.probe`, `dev/laser_show/probe.clj`; deps alias `:probe`, `deps.edn:119`).
- Agents can see output: `laser-show.output-watch/watch!` (`dev/laser_show/output_watch.clj:138`).
- Simulated devices exist but are separate: fake DAC (`idn-mock.receiver`), simulated CDJs (`input/djlink_sim.clj:52`), real-shaped MIDI/OSC builders (`test/laser_show/input/fixtures.clj`). There is no simulated MIDI controller or OSC client an agent can call from the REPL, and no gamepad one.
- The last review (`plans/2026-12-03-ux-review/`) used personas (Sam, Rae, Dev, Jo, Max, Kai) with code access, and its tour scripts and 62 screenshots (`screens/INDEX.md`) were one-off.
- No record of effort: nothing counts the clicks an agent made, backtracks, or dead ends.

## 2. Root cause of the gap
A review that reads code finds code smells and missing labels, but not "I didn't know where to start". The signals for pain (steps beyond the shortest path, wrong turns, errors that don't say what to do, a control it couldn't find) only appear when an agent tries to **do** a task with only what a user has. There's no harness that supplies the world, hides the source, measures effort and collects the result in a fixed shape.

## 3. Reuse / extend
| Existing | Use |
|---|---|
| plorer helpers (`.agents/skills/plorer/helpers.clj`) | The agent's only hands and eyes (plus screenshots read with `read`) |
| `laser-show.probe` (`dev/laser_show/probe.clj`) | One JVM per agent, so parallel agents never share a REPL (AGENTS: parallel agents share a worktree) |
| `test_support/studio` (journey-tests P1, NEW there) | The simulated world |
| `test_support/isolation.clj:76` | Rig file and add-ons in temp folders |
| journey tests (J1–J8) | Each is the **reference path** for a task: its step count is the optimal click count |
| `review-plan` skill, `reviewer` agent (`.opencode/agent/reviewer.md`) | Fan-out and merge pattern; the reducer is a reviewer |
| ux-review reports 09 task list | Seed task cards |

## 4. Changes per namespace and file
- `dev/laser_show/studio.clj` (NEW, dev classpath): REPL-facing surface over `test_support/studio`: `(studio/start! {:lasers 3 :decks 2 :midi :apc40 ...})`, `(studio/stop!)`. Agents call it in their probe script. Dev-only and refuses outside test mode, like `watch!` (`output_watch.clj:44-63`).
- `dev/laser_show/sim_controller.clj` (NEW): a fake MIDI controller and OSC client: `(press-note! 36)`, `(turn-cc! 1 64)`, `(osc! "/fader/1" 0.5)`, built from the real-shaped messages in `test/input/fixtures.clj` (move the builders to `test_support` so dev and test share them) and fed through the handlers at `input/midi.clj:82`, `input/osc.clj:124`. A device is listed by `input/devices.clj` as a named virtual device so Settings → Inputs shows something to enable. **Check:** how `devices.clj` enumerates devices (unverified).
- `dev/laser_show/usability.clj` (NEW): the recorder. Wraps the plorer actions the helpers call (not the app) and appends EDN lines `{:t :action :target :tab :ok?}` to a run log; counts actions, tab switches, dialogs opened and closed without a change, failed finds (`wait-for` timeouts, "no node matches"), screenshots taken, and app errors/uncaught. Pure functions over the log compute the scores in §7.
- `.agents/skills/usability-run/` (NEW skill): `SKILL.md` (how to run the workflow, how to read the report), `tasks/*.edn` (task cards), `personas/*.md`, `run.clj` (launches agents), `reduce.clj` (merges reports).
- `docs/USER_GUIDE.md`: **does not exist** (unverified; grep before assuming). Agents get only: the Help menu's text, tooltips and labels visible in the UI, and a one-page "what this app is" blurb written for each persona. If no user-facing docs exist, that is itself finding #1 on every run.
- Nothing in `src/` changes.

## 5. State placement
No app state. Run artefacts: `debug-output/usability/<run-id>/` (gitignored: raw logs and screenshots) and the merged report in `plans/<date>-usability-run-<n>/` (committed on a branch like other reviews).

## 6. Events and effects
None new. Agents use the real UI and the simulated devices' real input paths, so they exercise the real dispatchers.

## 7. Data examples and invariants

**Task card** (`tasks/first-light.edn`):
```clojure
{:id :first-light
 :persona :sam
 :goal "You just unboxed a laser at 192.168.1.50. Get a shape on the wall."
 :studio {:lasers [{:name "Unnamed" :address "127.0.0.1" :port :fake-dac}] :decks 0 :midi nil}
 :reference-journey 'laser-show.journey.first-light-test
 :reference-steps 9
 :success {:dac-lit? true}
 :budget {:actions 120 :minutes 15}
 :hints-allowed? false}
```
Initial task list (from ux-review 09 and the journeys): first light; build a cue from scratch; make a cue pulse to the beat; set up a second laser and a safe zone; map a MIDI pad to a cue; run a vibe live for a night (Perform tab); build a timeline show to a track; follow a CDJ; recover from a laser that went offline; undo a mistake; save and reopen; find what's wrong when nothing lights.

**Agent rules** (in the prompt): you are the persona; you may use only the plorer helpers, `studio`, `sim-controller`, screenshots; you may **not** read `src/`, `test/`, `plans/`, `docs/`; narrate what you expected, what you saw and when you were confused; stop on success, on budget, or when you would give up as a user (say so: giving up is data).

**Per-run report** (one EDN + one markdown per agent):
```clojure
{:task :first-light :persona :sam :outcome :succeeded|:gave-up|:budget
 :actions 41 :reference-steps 9 :ratio 4.6 :backtracks 5 :dead-ends 3
 :findings [{:id "f1" :severity :high :kind :discoverability
             :where {:tab :projectors :id "#add-manual-btn"} :screenshot "f1.png"
             :quote "I looked for 'Add laser' and found 'Add Manual…' only after trying Scan"
             :idea "Rename or add a first-run hint"}]}
```
`:kind` ∈ `:discoverability :tedium :unclear-error :missing-feedback :wrong-default :inconsistency :crash`.

**Scores** (pure, from the log): effort ratio = actions ÷ reference steps; backtrack = same control or tab revisited without a state change in between; dead end = dialog opened then cancelled; silent failure = action with no state change and no visible message.

**Invariants:** a run never leaves its temp dirs, never opens a real device (`start!` and `watch!` stay refused; `studio` is test-mode only); an agent that hits an uncaught exception reports a `:crash` finding with the trace; a run that touches the safety stage does so only through the UI (no limit values edited in code).

**Reducer:** merges reports; a finding's fingerprint is `[kind where-id-or-tab]`; counts how many persona runs hit it; drops what `plans/` already tracks (grep of the `file:line` and the finding text against `plans/*/`); output is a ranked list: `(severity × runs-hit × effort-ratio)`, split into "new", "already tracked" and "stale (fixed since)". Re-running after a fix should drop the finding.

## 8. Tests (to keep the tooling honest; named vars)
- `dev/usability_test` (NEW, runs with the `:dev` step like `output_watch_test.clj`): `recorder-counts-actions-test`, `backtrack-detection-test` (log fixtures), `reducer-merges-duplicates-test`, `reducer-drops-tracked-test`.
- `sim-controller-test/note-press-reaches-the-router-test`, `.../refuses-outside-test-mode-test`.
- `studio-run-smoke-test`: the probe runs a canned script (`first-light` reference steps through the helpers), asserts DAC lit and report written, no network.
- Acceptance of the workflow itself: P3's first full run must rediscover at least 5 of the known High findings from 2026-12-03-ux-review that are still open (a recall check against a known set).

## 9. Out of scope / alternatives considered
- **Agents judging visual taste**: poor at it, and the 2026-12-03 review already covers heuristics. Reports can flag "looks off", but severity there is capped at Low.
- **Real user testing**: agents are a cheap proxy that finds structure problems (hidden controls, too many steps, vague errors), not feel, timing on stage or hand ergonomics. Those go to `plans/2026-11-25-manual-checks.md`.
- **Code-aware reviewers** (what the 2026-12-03 review did): kept as a second mode (`--sighted`), where the agent may read code to explain a friction. Default is blind, because blind is what a user is.
- **Recording and replaying agent runs as regression tests**: not in scope; promote a good run into a journey test by hand.
- **Tokens and time**: a full sweep is ~12 tasks × 3 personas ≈ 36 agent runs; cost is not estimated (*unverified*). P3 measures one run first; `--quick` runs one persona per task.
- Replace or refactor (rule 12): refactor; the probe, plorer and `watch!` stay, and `studio` composes them.

## 10. Phases, lanes, questions
| Phase | Content | Branch | Owns |
|---|---|---|---|
| P1 | `dev/studio.clj` over journey-tests P1; sim controller; builders moved to `test_support` | `agent-usability-runs/p1-studio` | `dev/`, `test_support/` (after journey P1) |
| P2 | recorder, task cards, persona files, skill with the one-agent runner; one task end to end | `.../p2-runner` | `.agents/skills/usability-run/`, `dev/usability.clj` |
| P3 | parallel runner (one probe JVM per agent), reducer, the first full sweep and its report | `.../p3-sweep` | `reduce.clj`, `run.clj` |
| P4 | `--quick`, the report-diff between sweeps, a line in the integrate skill ("optional: run `/usability-run` before a land touching `views/`") | `.../p4-routine` | skill files |

P1 and P2's recorder can run in parallel (separate files). Agents running as lanes use focused tests only; a sweep itself is run by one owner alone on the machine, because each agent JVM runs JavaFX and it's heavy (AGENTS: parallel agents).

**Questions for the owner**
- Q1 Blind or sighted by default? (a) blind ★ models a real user; (b) sighted: reads code, finds root causes faster but less real; (c) both per run, cost doubles. Blocks P2.
- Q2 Personas: reuse Sam, Rae, Dev, Jo, Max, Kai from the UX review ★, or give you the list to edit? Blocks P2.
- Q3 How do you want the result? (a) one markdown with a ranked list and screenshots, saved to `plans/` ★; (b) also opened as a new plan skeleton per top finding; (c) a bare list in chat. Blocks P3.
- Q4 Which model runs the agents? (a) the cheapest that can drive plorer reliably ★, calibrated in P2; (b) the strongest, because findings are judgment. Blocks P3.
- Q5 Should a sweep run on a schedule (e.g. weekly via paseo schedule) or only when you ask? ★ only when you ask until P3 shows its cost. Blocks P4.
- Q6 The user-facing docs question (§4): do you want the agents to get a short "what is this" blurb per persona, written by you, or only what the UI shows? ★ only the UI, plus a one-line goal, so missing guidance shows up as a finding.
Reply all ★, or name the ids you'd change.
