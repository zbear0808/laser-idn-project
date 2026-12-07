# Helper reuse: the follow-ups waiting on the owner

**Status:** In progress (2026-12-07, lanes on `helper-followups/integration`)   **Last verified against:** 7ac93ff7
**Depends on:** none   **Supersedes:** none   **Related findings:** the deleted plan `plans/2026-12-07-helper-reuse/` (read it with `git log --diff-filter=D --format=%h -1 -- plans/2026-12-07-helper-reuse/00-overview.md`, then `git show <hash>^:<path>`), its reviews `review-0{1-4}-*.md` and `merged-review-{A,B,C,D,Q}.md`

The helper-reuse work landed: the shared helpers in `common/util.clj`, `cue-timing`, `types`, `fit-guard`, `shows`, `step-grid`, `worker` and `timing`, used across `src/`, with the bad-value fixes it found. Each item below is tier 0 or 1 once answered. None touches the safety stage.

## Start here

The owner answered all ★ on 2026-12-07 and asked for the work to be merged. QH2, QH3, QH5 and QH6 stay as they are (no change). QH1, QH4, QH7, QH8 and QH9 are built by the three lanes in §10, then integrated and landed (`integrate` skill). Lanes read `brief.md`.

## Questions for the owner

- **QH1.** A zone pattern's saved rate of NaN freezes it at step 0, and ±Inf makes it throw each tick (the per-pattern catch reports it and skips the pattern; merged-review-A nit 2). ★ Read rate and offset through `cue-timing/finite` and take the default, adding both to the open-sweep fixture. Or leave as is.
- **QH2.** `rig/split-width` of ±Inf clamps to an end today; ★ leave it (it looks deliberate), or take the default 0.75.
- **QH3.** Smart Size's whole-frame buffer (01 C8): ★ leave it (sharing it costs a vector per frame).
- **QH4.** Delete the test-only `timing` fns (02 A7), the four unused IDN Hello senders, and `osc/mapping-summary` and `format-address-mapping`? ★ Yes, in one commit after the land.
- **QH5.** `driver/clamp-scan-rate`, a pass-through to `scan-rate/clamp-to-range`: ★ keep it as the driver API's name.
- **QH6.** The Link, OSC and MIDI settings dots now take the rig cards' theme colours (#3D8B40, #FF9800, #4992db for #4CAF50, #FFA500, #2196F3). ★ Keep them: one status colour set.
- **QH7.** An `:int` modulator param's text field throws for a saved value past the long range (1e19). ★ Guard only values outside the long range, keeping 2.5 → "2".
- **QH8.** A follower whose timecode start or length is text now stays dark with no `:show-clock/run-failed` notice (`timecode-problem` says `:empty`). ★ Report it as a bad start in `timecode-problem`, so the Shows table says why.
- **QH9.** Should the rest of `pattern-parameters`' `:default`s read from `zone-remap/pattern-defaults`? ★ Yes, when QH1 is done.
- The safety-stage copies (01 E, 02 B7, 03 safety, 04 E) stay as they are.

Reply all ★, or name the ids you'd change.

## 10. Lanes and merge order

| Lane | Branch / worktree | Builds | Owns | Focused tests | Merges after |
|---|---|---|---|---|---|
| patterns | `helper-followups/patterns` · `../laser-idn-worktrees/helper-followups-patterns` | QH1: `routing/zone_remap.clj`'s `number-or` reads through `cue-timing/finite`, so a NaN or ±Inf `:rate`/`:offset` takes its default (pattern and Map cycle), red first, and both bad values go into the open-sweep fixture (`laser-show.services.open-sweep-test` or `replay-show.edn`). QH9: every `:default` in `zone_patterns.clj`'s parameter tables that has a `zone-remap/pattern-defaults` entry reads it, so the two can't drift. | `src/laser_show/routing/zone_remap.clj`, `src/laser_show/routing/zone_patterns.clj`, their tests, the open-sweep test and its fixture | zone-remap, zone-patterns, step-grid, open-sweep tests; contact sheet before/after | — |
| prune | `helper-followups/prune` · `../laser-idn-worktrees/helper-followups-prune` | QH4: delete the `common/timing.clj` fns no `src` or `dev` code calls (`nanotime-us`, `nanotime-ms`, `precise-sleep-until`/`-nanos`/`-us`/`-ms`, `measure-nanos`/`-us`/`-ms`, `fps->interval-us`/`-ms`, `interval-nanos->fps`/`-us->fps`/`-ms->fps`, and `max-busy-wait-nanos` if only they use it) with their tests; the four IDN Hello senders nothing calls (`send-ping`, `send-rt-channel-message`, `send-rt-channel-message-with-ack`, `send-rt-close` in `idn/hello.clj`, after checking `src`, `dev` and add-on code for callers) with their tests; `osc/mapping-summary` and `osc/format-address-mapping`. Keep any fn something still calls; fix docs, kondo config or AGENTS.md text that names a deleted fn. | `src/laser_show/common/timing.clj`, `src/laser_show/idn/hello.clj`, `src/laser_show/input/osc.clj`, their tests, docs and `.clj-kondo/` mentions | timing, hello, osc tests; `idn.reference-test` | — |
| status | `helper-followups/status` · `../laser-idn-worktrees/helper-followups-status` | QH8: `timeline/shows.clj`'s `problem-against` (so `timecode-problem` and `invalid-timecode-ids`) reports `{:reason :bad-start}` when `:timeline/tc-start` is present but not a finite number (`shows/tc-start` nil), before `:empty`; every `case` over a problem `:reason` handles it (`views/components/show_table.clj` `problem-text`, `events/handlers/timeline.clj` ~562 and ~577, `rekordbox/apply.clj` ~158, `rekordbox/timecode.clj` ~54, `events/handlers/rekordbox_import.clj` ~183, `views/.../timeline/inspector.clj` ~304, and any other: grep `:reason`), with words like "its timecode start can't be read". QH7: an `:int` modulator param's text field and spinner bounds (`views/components/modulator_param_control.clj`) don't throw for a saved value outside the long range (1e19, ±Inf, NaN); a value inside it shows as today (2.5 → "2"). | `src/laser_show/timeline/shows.clj`, the reason consumers named, `subs.clj` docstrings that list the reasons, `views/components/modulator_param_control.clj`, their tests | shows, rekordbox, timeline-handler, subs tests; targeted TestFX for the Shows table, the inspector and the modulator editor | — |
