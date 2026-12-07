# Helper reuse: the follow-ups waiting on the owner

**Status:** Proposed (2026-12-07)   **Last verified against:** df3eb79c
**Depends on:** none   **Supersedes:** none   **Related findings:** the deleted plan `plans/2026-12-07-helper-reuse/` (read it with `git log --diff-filter=D --format=%h -1 -- plans/2026-12-07-helper-reuse/00-overview.md`, then `git show <hash>^:<path>`), its reviews `review-0{1-4}-*.md` and `merged-review-{A,B,C,D,Q}.md`

The helper-reuse work landed: the shared helpers in `common/util.clj`, `cue-timing`, `types`, `fit-guard`, `shows`, `step-grid`, `worker` and `timing`, used across `src/`, with the bad-value fixes it found. Each item below is tier 0 or 1 once answered. None touches the safety stage.

## Start here

Answer the questions, then take the items in any order. Next is the owner's answers.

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
