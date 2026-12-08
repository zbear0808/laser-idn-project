# Review: integration of del-state-events (`3ab1d334..dbbad0d7`)

Reviewer, read-only. Worktree `consolidation-integration`, HEAD `dbbad0d7`.

VERDICT: 0 blockers, 1 should-fix, 5 nits

## What I ran
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:test -n laser-show.events.routing-contract-test`: 3 tests, 0 failures.
- `-n state.clipboard-test -n state.serialization-test -n events.show-lock-test -n state.core-test`: 48 tests, 981 assertions, 0 failures.
- A mutation, in a `/tmp` copy (`git archive HEAD`): put `:grid/select-cell` back in `grid.clj` and add `:timeline/play` to `b-known-unsent`. Both assertions of `every-branch-is-sent-test` fail, and each message names the right type.
- A probe, in the `/tmp` copy: every handled type that no `{:event/type …}` literal sends (31 of them) does have a real sender (a view, `devices.clj`, `list_dnd.clj`). The test hides no dead branch today.
- A probe of `history-walk` on its 3 default seeds: `:shows/commit-edit` changed a show only 2 times.

## Checks
1. **Deleted types, subs, extractors and keys.** I searched `src dev test test-resources resources docs .agents .clj-kondo AGENTS.md` for all 22 event types and every deleted sub, extractor and fn. Nothing still names them, and nothing builds them with `(keyword …)`. The trigger action table (`triggers.clj:30-123`) and the OSC mappings send none of them. No deleted state key is a saved path (`persistent.clj:70-87` saves only `:timing :bpm`, and `:backend`, `:ui` and `:projector-ui` aren't saved). No fixture holds one, so no migration or open-sweep row is needed. Nothing on the hold list was deleted (gamepad pair, broadcast address, trigger branches, `:shows/toggle-run`, `load-strict`, `entry-bytes`, `read-edn-member`, `save-to-zip!`). (Ran)
2. **Show lock (`d9bea624`).** It removes exactly 7 entries, and all 7 name deleted types. Every event the UI sends for them is still blocked. The `Safety-reviewed:` trailer is present. (Read)
3. **every-branch-is-sent-test.** It is real (see the mutation). The allow-list is right: `gamepad_settings.clj:26` sends the gamepad pair, and the stale check would catch it otherwise. (Ran)
4. **D-4.** `reset-state!` was `(swap! *context successor (constantly v))` and `assoc-in-state!` was `(swap-state! assoc-in p v)`, so the rewrite behaves exactly the same. I read about 25 sites, including the multi-line `(constantly (-> …))` ones in `menu_file_handlers_test.clj:216,1037,1064`: all correct. (Read)
5. **Serialization.** `write-project!` makes the folder itself (`persistent.clj:462`). The tests that call `save-to-zip!` directly write to temp folders. The clipboard catches `Exception`, and `clipboard_test:71-75` covers `"{:type"` and an unknown tag. (Ran)
6. **Walks.** The `transport`, `trigger` and `engine-fuzz` walks are still meaningful. The `engine-fuzz` list keeps its 5 entries and its 3:2 undo-to-redo mix. See the nits for `history` and `recording`. (Read and Ran)
7. **Docs.** The `CLJFX_STATE_MANAGEMENT.md` line and the `manual-checks` line are both correct. (Read)

## Findings
- **should-fix** `src/laser_show/state/history.clj:619` `clear-history`: its only src caller, `handle-clear`, is gone, so it is now test-only (`ui_test/modulator_editor_test.clj:246`). Fix: inline `{:undo-stack [] :redo-stack [] :transaction nil}` in that test and delete the fn. (Read)
- **nit** `src/laser_show/events/handlers/projector.clj:664-665`: deleting `toggle-device-expand` left two whitespace-only lines before `{}`. Fix: drop them. (Read)
- **nit** `test/laser_show/state/history_walk_test.clj:179-184`: the 3-step start/draft/commit chain replaced the one-step `set-info` and `set-bpm`. On the default seeds only 2 commits change a show, where the old picks changed one almost every time. Fix: make one step that sends all three, or rely on the integrator's 200-seed sweep. (Ran)
- **nit** `test/laser_show/timeline/recording_walk_test.clj:213`: the op `:pause` now sends `:timeline/toggle-play`, which also starts a stopped show. Fix: rename the op `:toggle-play`. (Read)
- **nit** `test/laser_show/events/routing_contract_test.clj:155-165`: any qualified keyword in a table outside the three excluded ones counts as "sent" (a set in `safety_guard`, a label map in another handler file). A future dead branch listed only in such a table would pass. Fix: none needed now; document it, or exclude more tables as they appear. (Read)
- **nit** `6de2fa1d` and `1230a22f`: `show-lock-test` is red at both commits, which is a bisect hazard (the as-built admits it). Fix: nothing, since history isn't rewritten. (Read)

## Remaining risk
- `input/midi.clj:187-197` `initial-state` still carries `:note-mappings` and `:cc-mappings`. It is dead and owned by tech-debt/08 §1.5, so it is out of this lane.
- The walk sweeps (`UNDO`, `RECORD`, `TRANSPORT` and the trigger walk at 200 seeds) are still the integrator's to run.
