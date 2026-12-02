# 13. Durable and replayable state

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (read at `d37a9449`; no cited file changed in between)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** Agent runs already resume from plans and branches, so write that habit down. Don't event-source the app, but a dev-only recorder of recent events, each with the state before it, is cheap here.

## 1. The idea, for this repo

For agent runs: a long run survives a crash, a context reset or a hand-off without losing or redoing work. For the app: undo, crash recovery and bug replay from an event history. Here replay can only cover app state. Frames also depend on the show clock and the input store, which no event log holds.

## 2. What already exists (file:line)

- **Plans as checkpoints.** `**Status:**` headers with commit hashes, and `## Start here` (`.agents/rules/planning-guide.md:30,37`; e.g. `plans/2026-11-19-output-drivers/00-overview.md:3`). 28 plan files say "as built"; 63 of the 701 commits since 1 November say "as built", "done at" or "landed". Owed checks: `plans/2026-11-25-manual-checks.md`. `next-plan` checks Status headers against git (`.agents/skills/next-plan/SKILL.md:15,37-42`).
- **Not written down** (grep of `.github/`, `.agents/`, `docs/`): one branch per phase, the as-built record, a checkpoint before stopping. The hand-off skill is the harness's, not the repo's.
- **Undo** stores whole-document snapshots, 50 deep, with coalescing and gesture transactions (`state/history.clj:44-46,470-519,546-633`). Its plan was finished and deleted in `2d1f8130`.
- **Files.** Saves are staged, read back and moved atomically (`state/persistent.clj:425-478`). The rig file saves itself 500 ms after a change and falls back on a backup (`state/rig_store.clj:104-129,252`).
- **Pipeline.** Events run on one thread through `handle-event-pipeline` (`events/core.clj:868-910`), with `:time` as a co-effect (`:122-125`). Inline follow-ups go through the same pipeline (`:183-189`).
- **Replay in tests.** `vibes/engine_fuzz_test.clj:124-137` feeds events to the pipeline with `:state` and `:time`. A failure prints the seed and the shortest failing prefix (`:25-27`).
- **Precedents.** An opt-in, bounded log of input events (`input/router.clj:44-52,121-133`) and a whole-state EDN dump (`state/core.clj:361-385`). `dev/event_audit.clj` is a static scan, not a trace.

## 3. Evidence of need

- **Lost agent work:** none found, and no WIP commits. Of 18 unmerged local branches, 10 `output-*` are leftovers whose work landed squashed (`5a9a41c2`, `4b223681`); 8 are live rekordbox work.
- **Stale checkpoints:** the master checkout has an untracked `plans/2026-11-25-rekordbox-cdj-sync/00-overview.md` saying "Proposed"; the branch copy says "In progress". `plans/2026-11-18-zones-ux/00-overview.md:4` says "Nothing has been built yet", though the built zones plan superseded it (`plans/2026-11-19-zones/00-overview.md:4-5`).
- **Replay:** no commit or plan says a bug went unreproduced for lack of a trace. But one recent bug class is about event order: an edit queued behind a reorder hit the wrong target (`d33e2e13`, `e3471c5c`, `99d5e284`, `59aa2f06`, `2e1ec8af`). Agents rebuilt each case by reasoning and mounted tests; recent events with their payloads would have shown it directly.
- **Crash recovery** for show edits was deferred on purpose (`plans/2026-11-13-keyboard-focus-window-lifecycle/01-phase1-unsaved-guard.md:138`). No plan mentions event sourcing.

Checked by running git and grep: the branch, commit and count figures, the two plan copies, the diff since `0bb4814d`. The rest is from reading; no code was run.

## 4. Cost and risks here

A recorder is one dev-mode wrapper (`dev-config/dev-mode?`, as at `events/core.clj:223`) plus a ring buffer. These break replay:
- **Random ids.** 24 `random-uuid` calls in 9 files under `events/` (e.g. `handlers/timeline.clj:284,333`). A multi-step replay goes wrong once a later event names an id an earlier step made. One step from its recorded `:before` state is safe.
- **JavaFX objects.** `:fx/event` is sometimes a JavaFX event the handler reads (`handlers/vibes.clj:51-56`, `zone_maps.clj:227`): fine in the running JVM, not EDN.
- **Non-data events and side writes.** `:dev/flush` and `:dev/write-state` carry a promise and a fn (`events/core.clj:1198,1211`). `:output/write-status` writes state outside `:state` (`:795-800`).
- **Clock reads.** Wall-clock fallbacks when `:time` is missing (`events/helpers.clj:19`, `state/history.clj:481,508,583`). `:show-clock/read` fills follow-up events from the running clock (`events/core.clj:500-515`); a wrapper on the outermost pipeline step records them already filled.

The document is valid EDN, since every save checks it reads back (`persistent.clj:446-449`). *Unverified:* whether the rest of app state is, and the recorder's memory and time cost.

## 5. Recommendation

**Agent runs: KEEP, and tighten.** Add four lines to the planning guide:
- one branch per phase;
- after each step, commit and put the hash in the phase's Status;
- before stopping mid-step, commit on the branch and write "Next is …";
- a plan's live copy lives on its branch, never untracked on master.

Have `next-plan` flag untracked plan files. **Flex scheduling and VM suspension: DROP.** Agents run locally, so idle time costs nothing.

**Event-sourcing the app: DROP.** Snapshot undo is settled and tested, and saves are atomic. Show autosave is a product feature, deferred on purpose; a show lost to a crash would reopen it.

**Event recorder: ADAPT (S).** In dev mode, wrap `handle-event-pipeline` and keep the last ~200 `{:event (dissoc e :state) :before state}` entries, skipping `:dev/*`. Add a `recent-events` function, a dump that writes `:fx/event` as a string, and a test helper that replays one recorded event, like the fuzz test's `run`. Point the `app-repl` skill at it. No multi-step replay until ids come from a co-effect. If nobody uses it within a month, delete it.

## 6. Overlaps
- 08: the seeded fuzz walk is the test side of replay.
- 10: agents would read the recorder from the live REPL through `app-repl`.
- Leftover branches and 21 worktrees: for whoever reviews parallel agents.
