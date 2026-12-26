# Kept plans, wave 1: shared brief

**Status:** In progress (2026-12-25)   **Last verified against:** 146bd13be
**Depends on:** none   **Supersedes:** none   **Related findings:** none

The owner (2026-12-25), after an audit of every open plan: "let's work on everything you labelled keep with parallel sub agents". Every other open plan stays as it is: delete none of them, nor the unused DMX and virtual-projector code.

## Lanes

| Lane | Branch | Builds | Merges |
|---|---|---|---|
| deck-bpm | `kept-plans/deck-bpm` | `plans/2026-12-13-real-peers/00-plan.md` F4 | first |
| cue-groups | `kept-plans/cue-groups` | `plans/2026-12-19-cue-groups/` P1, then P2 | second |
| status | `kept-plans/status` | `plans/2026-12-03-honest-status/00-plan.md` P1, then P2; not P4 or P5 | third |
| scanner | `kept-plans/scanner` | `plans/2026-12-15-scanner-tuning/` P2, P3, P4 | last, only after the owner's yes to ST-1 |

The timeline editor (`ableton-timeline/qa1-qa3`) belongs to another session. It rewrites `timeline/`, `events/handlers/timeline*`, `subs/timeline.clj` and `views/components/visual_editors/timeline*`: don't edit those files. If you must, ask in your report.

## Decisions

- **cue-groups:** the owner said to build it and didn't answer Q1 to Q7 one by one, so build each ★. Say in the as-built note that they are defaults taken, not answers.
- **status:** every ★ was answered on 2026-12-13.
- **scanner:** every ★ was answered on 2026-12-15 but ST-1, the safety-stage yes, which is asked for and not given. Build it on the branch. Don't write a `Safety-reviewed:` trailer that says the owner approved.

## Rules for every lane

- The plans are days to weeks old and master moved a lot (Ableton timeline, packed frames, UI consistency, `subs/` split by domain). Re-check every citation at HEAD first, and follow the plan's intent where the code has moved. Skip what is already built and say so.
- Shared files (`events/handlers/history.clj`, `events/show_lock.clj`, `state/domains.clj`, `css/`, `AGENTS.md`, `.clj-kondo/config.edn`): add only your own lines, and don't tidy around them.
- Your as-built note is `as-built-<lane>.md` in your plan's folder; set the plan's Status and "Next is" too.
- Other lanes are running tests on this machine at the same time: focused namespaces only, one JVM at a time.

## The lane role

`.opencode/agent/lane.md` applies in full.
