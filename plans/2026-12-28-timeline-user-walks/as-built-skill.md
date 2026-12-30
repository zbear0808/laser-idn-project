# As built: the ui-walk skill in one command

**Status:** Done (2026-12-29)   **Branch:** `ui-walk-skill/build`

## What there is

| File in `.agents/skills/ui-walk/` | Does |
|---|---|
| `walks.py` | `start`, `status`, `wait`, `stop`, `summary`, `shows`, `quiet` |
| `results.py` | Reads the walks' folders for `walks.py` |
| `walk.sh` | One walk, called by `walks.py`. The X server now picks its own free display |
| `app.clj` | Starts from the card's project and lasers; saves the state at the start, and all of the saved document after each try |
| `jobs/timeline/` | The fourteen timeline jobs, moved, words unchanged |
| `jobs/replay-example.md` | A claims card: `kind: replay` in a header, run with `start` like any other |

## Choices

- **No name searches.** A run is its folder: a lock, the launcher's pid with its start time, and a finished file. Benchmarks are spotted in `/proc` as the program itself or a script given to an interpreter, so a shell, `grep` or `pgrep` that mentions one doesn't count.
- **A walk starts after 60 quiet seconds,** since a benchmark's runs have gaps between them. Only one run walks at a time; a second waits.
- **One version of the app per run.** It refuses to start with uncommitted changes in `src`, `dev`, `resources` or `deps.edn`, and ends early if they change.
- **Grouping is by shared words** (rare ones count more, titles four times), and never joins two findings of one walk. A replay card gets a list of verdicts instead.
- **`hands.ts` changed in one place:** a reset or save that fails in the app now stops the try with the reason. It used to pass silently.

## Checked

- **One real walk through the launcher:** L3, `~/bench/ui-walks/skill-test/one`. It waited about 1 h 45 for other agents' benchmarks, then took 4 minutes and $0.69: done in 23 inputs, then 7. The same two findings as in run1. `shows` lists the safety zone that switching the laser back on had set.
- **Summary on run1:** 955 inputs, then 625, against 278, which are the report's totals. 79 findings in 45 groups; the editor over the Preview (7 walks) and double-click on a show (7) each came out whole. About four of the sixteen groups of several walks join unrelated problems, and the clip selection finding is split in three. Replay's 22 claims list with their verdicts.
- **Shows on run1:** E2, E5, L1, P3, B2 and E4 read as the jobs asked. run1 has no saved start, so the comparison was tried with another walk's state as the start.
- **The launcher's other paths, with a stub in place of a walk:** a failed walk, two at once, a second run waiting, starting twice, stop, a launcher killed with a walk still going, going on after it, and changed code.
- **Starts, app only:** a blank project with no lasers, and a saved project with one. Both reset to the same state.
- `bash -n` on both scripts; kondo on `.agents/skills`: 0 errors, 0 warnings; `laser-show.docs-test` and `laser-show.comments-test`: 19 tests, 115 assertions, 0 failures.

## Not checked

- A real run of two walks at once, or a real replay card, through this launcher.
- The app's file choosers inside the sandbox: a card that needs Save As or Open should be tried first.
- That a benchmark which starts during a walk is safe: the launcher only holds back the next walk. `run_one.sh` waits for busy JVMs by itself; others may not.
