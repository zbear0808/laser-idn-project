# As built: safe-by-default P1–P5 (lane sbd)

Branch `safe-by-default/p1-p5`, worktree `../laser-idn-worktrees/safe-by-default-p1p5`, from master `a59fc769`. Decisions as answered: 1 A, 3 as written, 4–9 ★ (owner all-★, 2026-12-13).

## Commits

| Commit | What |
|---|---|
| `bb5419bd` | The pin: `state/audience_rig.edn`, `audience_rig_golden.edn` (recorded once at `a59fc769` by `record-golden!`), `audience-rig-test` (routing kept, audience only grows, rig file round trip). Green on the base. |
| `bd3ce947` | P1: `rig/audience?` (either key); vibes and the lint read it; the inspector's in-All offer for either switch; Copy/Mirror/Pin menus mark audience lasers; Graphics tooltip; README. |
| `e47f7b7f` | P2: Add Manual adds off; Set up rig and Import bring new lasers off, one here keeps its On; `set-up?` counts a stored order; Import's notice; first On of a never-set laser asks once (`turn-on`, `answer-turn-on`); `:projectors/accept-whole-range`; Never set line and Keep the whole range; Copy/Mirror wait for a set zone; `update-settings` drops `:enabled?`. |
| `e452713c` | P3 (`Safety-reviewed:` trailer): `guard/light-changes`, `light-text`, `light-zones`, `lets-light-out?`; Undo/Redo ask (growth alone: today's question word for word) and say what they switched; Set up rig asks the same; Copy asks for an audience laser off the air; Remove/Forget preset Leave them pinned. |
| `e0792ac7` | P4: `routing.rig-check/problems`, `subs/rig-problems` (honest-status's interface), `rig-cards` `:audience? :zone :blocked :blocked-areas`, Check rig (n), the panel, card badges, blocked areas in the thumbnail, `[:rig-ui :looked-at]`, `:rig/toggle-check`. |
| `ec2db17b` | P5: `rig/tag-groups`, `switch-on?`, `with-switch`; set-tag, the group row (projectors and virtual projectors), adopt-group, Graphics' delete set both keys; Crowd Scanning can't be deleted and explains itself; README. |
| `096555e7` | deslop: one `rig/group-tag`; `rig-cards` reads its zone once. |

## Citations re-found at a59fc769 (the plan's were 426648c2's)

`vibes/library.clj:63` `crowd?`, `:73` `audience-groups`, `:416` `scanner-through`; `routing/rig.clj:16` `enabled?`, `:442` `reaching`; `events/handlers/projector.clj:177` enable-all-by-ip, `:203` add-manual, `:282` update-settings, `:319` set-enabled, `:335` set-tag, `:367` toggle-zone-group, `:386` request-remove, `:527` copy-safety; `events/handlers/history.clj:97` `ask-first-if-it-grows`; `events/handlers/rig.clj:118` `ask-if-it-grows`, `:185` import, `:230` request-forget; `state/rig_file.clj:97` `set-up?`, `:154` `bring-lasers`, `:320` `adopt-group`; `events/handlers/zone_groups.clj:66` `strip-membership`, `:92` `retarget-options`, `:174` request-remove; `events/safety_guard.clj:289` `ask-review`; `views/tabs/projectors.clj:233` the rig settings; `views/components/safety_editor.clj:208` `copy-menu`; `views/dialogs/rig_report.clj:97` `lasers-in-order`; `subs.clj:1330` `rig-cards`; `views/components/rig_strip.clj:73` `rig-header`; `views/components/preview.clj:135` `draw-thumbnail!`; `state/domains.clj:344` rig-ui. Gone since 426648c2: `:projectors/toggle-enabled` and `:projectors/set-service-enabled` (nothing to change).

## Tests run (focused; all green at `096555e7`)

- Red first, per phase: P1 `library-test/group-only-laser-is-an-audience-laser-test` 5 failures, `rig-test` didn't compile, the two UI tests timed out; P2 `projector-handlers-test` didn't compile (no `rig/zone-set?`), `rig-file-test` 3 failures on decision 6, the UI tests that tick On timed out on the new question; P3 the new guard/history/rig/projector tests didn't compile or failed (Undo silent, preset `:all`); P4 no ns, subs or `#rig-check-button`; P5 the switch-table, adopt-group and built-in tests failed on separate keys.
- Unit, one batch of every namespace naming a changed fn, event or text (83 files grepped; 1518 tests, 0 failures), plus `rig-check-test`, `comments-test`, `docs-test`, `ui-gallery-test`, `rig-shows-test`, `persistent-test`, `starter-test`.
- UI: `rig-strip`, `rig-card`, `rig-report`, `safety-editor`, `setup-dialogs`, `discovery-drivers`, `projector-drivers`, `addons-settings`, `projectors-layout`, `zone-groups-tab`, `zones`, `main-window`, `dialogs`, `calibration-editor`, `streaming-status`, `preview`, `window-size`, `app-lifecycle`, `clipboard`, `perform`, `vibes`, `rekordbox-import`, `shows-tab`: 0 failures.
- Seeds, small (lane rule): `ZONES_FUZZ_SEEDS=20` library, `UNDO_FUZZ_SEEDS=60` history walk, both green.
- kondo (src test scripts; dev) 0/0; reflection check passed. Probe screenshot of the check panel and badges looked at (debug-output, not committed).

## Deviations, and why

- **P1's `#projector-audience-by-group` line and its interim Graphics tooltip:** not built. P5 lands in the same lane and removes them; the box itself now shows either key (the UI test checks the box ticked for a group-only laser).
- `setup-dialogs-test/add-manual-adds-it-off-test` folded into `add-projector-by-hand-test` (off, selected, Never set shown).
- Use the show's… keeps its growth-only question; only Set up rig widens to `light-changes` (its title: "Set up rig from the show?"). Set up rig's other sentences reuse `light-text` with verb "Set up rig".
- Remove's notice reads "references in 2 cues stay pinned to it: they draw nowhere" (the plan: "3 cues stay pinned…"), the same shape as the other retarget notices. A raw `:projectors/remove` with no `:retarget-to` still goes to All; only the dialog presets `:keep`.
- The line after an Undo or Redo also names a laser that comes back on with a removed one.
- Test fixtures that met the new questions: `show-lock-test` puts the projector back with Stream off (on the air its Undo would ask while a question is open); the audience fuzz's routing side counts every audience laser; the undo walk answers a question as the user's Allow and its lasers have zones (and checks invariant 6 on edits); `output-runtime-walk-test` and `output-lifecycle-test` lasers have whole-range zones (frames unchanged); `output-sync-test`: Add Manual no longer syncs (it adds off); `ui_gallery` turns its two added lasers on.
- Crowd Scanning's stored description is now "Lasers set to Scans the audience" (`domains.clj`, `resources/default-show/hardware.edn`); the tab shows the sentence in its place.
- No contact sheet: nothing in animation/, routing composition or the frame path changed (`rig_check.clj` is a read-only report).

## Incident: the shared stash

Twice I took a red run with `git stash push src/` / `pop`. `git stash` is shared by every worktree of the repo, and the second pair crossed lane light's: each popped the other's stash. I saved both patches outside the repos (`../sbd-p1-recovered-from-first-light.patch`, `../first-light-stash-recovered-from-sbd.patch`), restored my five P1 files, removed light's files from my worktree without touching theirs, and told lane light (it restored its own). Red runs after that used `git diff > debug-output/…patch; git checkout; git apply`. Checked against `a59fc769`: the branch's diff holds none of light's work (no `status/`, discovery, `events/core.clj`, Hello/Check address, card status text or README First light) and all of mine.

## For the integrator

- Light's Add Manual IDN branch returns `(h/with-checks {:state …} [projector-id] nil)`; keep that wrapper where this branch sets `:enabled? false` (`handle-projectors-add-manual`).
- `rig_strip.clj`: this lane added `check-button-text`, the Check rig button, `check-row`, `rig-check-panel`, `badge`, `zone-badge`, `card-badges`, the `:blocked` pass-through and 18 px in `cards-height`; light owns the status text.
- README: this lane edited the Projectors paragraph (l.102/104), the groups paragraph (l.112), the audience lines (l.116, l.225) and Undo (l.252).
- Still to run on the merged tree: `VIBE_FUZZ_SEEDS=200` engine fuzz, `UNDO_FUZZ_SEEDS=200` history walk, `ZONES_FUZZ_SEEDS=200` library, `OUTPUT_WALK_SEEDS=200` output-runtime walk (its fixture changed), the full unit and UI suites.

## What's left

- honest-status's `subs/problem-sources` doesn't exist yet: once it does, add `subs/rig-problems` to it (`:group :rig`), as §4 P4 says.
- Later work as the plan lists it (saved "checked at this venue", E3's cap, hand over, absent `:enabled?` as Off).
