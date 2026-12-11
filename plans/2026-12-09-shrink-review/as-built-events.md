# As built: L2 events-state (shrink review, wave 1)

Branch `shrink-review/events`, base `shrink-review/review` (64895ef6). Plan: `10-implementation.md` § 4 L2.

**Lines:** `git diff --stat $(git merge-base shrink-review/review HEAD)..HEAD -- src test`: src 29 files, +276 −623 (net −347); test 7 files, +184 −24.

## Commits

| # | Item | Commit | Subject |
|---|---|---|---|
| 1 | 05 L1 | e70782b3 | fix(app): flush! on an interrupted thread returns false, so stop! runs to its end |
| 2 | 05 F3, F4 | 0de30139 | refactor(app): log each renderer and agent error once; shutdown hooks as a delay |
| 2 | (baseline) | 2401b13f | test(reflection): app.clj has no reflection left |
| 3 | 03 A3 | dc0e61c5 | refactor(events): :project/mark-clean moves into menu.clj beside Save |
| 4 | 02 F1 | dcdc3241 | refactor(events): Edit > Copy / Paste / Clear Cell as one command table |
| 5 | 01 F3 | d439f085 | refactor(events): drop the pass-through handlers |
| 6 | 05 F2 | 420898ff | refactor(events): one for-owner guard for the chain, keyframe and modulator handlers |
| 7 | 02 F9 (consolidation) | 7b6a5927 | refactor(events): list selection reads only the event's :items-path |
| 8 | 03 A2 pin | 64d64cb8 | test(state): pin the document's paths as literals |
| 8 | 03 A2 | 6bab27f2 | refactor(state): one table of the document's paths in domains.clj |
| 9 | 02 F3 / Q4a | e491d1c3 | refactor(safety): the guard reads rig/projector-name and safety/readable (trailer `Safety-reviewed:`) |
| 10 | 01 F2 | 9bc4f96d | docs(events): trim Parameters/Returns blocks that restate the arg list |

## Tests run (focused, mac-arm, one at a time)

- **Item 1, red first:** `events.core-test` and `state.rig-store-test` `flush-on-an-interrupted-thread-returns-false-and-keeps-the-flag-test` threw `InterruptedException`; `ui-test.app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test` failed (the dispatch fn was still set and the rig lock still held). After the fix: green, and the whole `app-lifecycle-test` is green (15 tests).
- Item 2: `renderer-wiring-test`, `backend.output-lifecycle-test` (the "registered once" hook check), `rig-store-test`: green.
- Item 3: `menu-file-handlers-test`, `menu-system-handlers-test`, `routing-contract-test`: green.
- Item 4: the new `menu-handlers-test/edit-cell-commands-test` (the command table's cases) passed on the old code and after; `menu-handlers-test`, `menu-file-handlers-test` green.
- Item 5: `projector-handlers-test` (unchanged), `zone-groups-handlers-test`, `safety-guard-test`, `handlers.input-test`, `handlers.vibes-test`: green.
- Item 6: `projector-handlers-test` (the late-chain and late-keyframe/modulator orphan tests), `chain-helpers-test`, `keyframe-handlers-test`, `modulator-handlers-test`: green.
- Item 7: `list-handlers-test`, `extractors-test`, `cue-chain-handlers-test`, UI `cue-chain-list-test` (17 tests): green.
- Item 8: `state.document-paths-test` passed on the old code (64d64cb8) and is unchanged after. Also green: `persistent-test`, `migration-test`, `routing.legacy-shows-test`, `rig-file-test`, `rig-store-test`, `rig-load-test`, `history-test`, `history-walk-test` (default seed), `services.open-sweep-test`, `show-lock-test`, `history-handlers-test`, `rig-autosave-test`, `handlers.vibes-test`, `menu-file-handlers-test`.
- Item 9: `safety-guard-test`, `animation.safety-test`, `animation.safety-as-before-test`, `projector-handlers-test`, `rig-handlers-test`, `history-handlers-test`, `show-lock-test`: green, and none of them was edited.
- Item 10: `comments-test`, `docs-test`, `keyframe-handlers-test`, `chain-params-handlers-test`, `serialization-test`, `state.core-test`: green.
- kondo `--lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. The reflection check passes; the `app.clj` entry is gone from the baseline (2401b13f).
- Deslop pass over the branch diff (unused-binding lint on the touched files, grep for `;`, `or` and private docstrings): nothing to change, so it has no commit.

## Deviations

- **Item 2:** `backend/output_runtime.clj` belongs to no wave-1 lane. I edited it because item 2 names both shutdown hooks. The delay also leaves `output_runtime`'s `lock` with fewer users, but it is still used.
- **Item 2:** the reflection baseline is lowered in its own commit (2401b13f) and not in 0de30139, because I don't rebase.
- **Item 3:** the `.clj-kondo/config.edn` alias row `laser-show.events.handlers.files files` (line 40) now names a deleted ns. It does no harm. It is L1's/L4's file, so it's listed below as a request.
- **Item 7:** `handle-perform-drop` keeps its `(or items-path [:chains domain entity-key :items])` fallback. Every sender passes `:items-path`, but the plan names only `:21-43`, and `list-handlers-test`'s perform-drop tests still exercise that fallback. Left for later.
- **Item 8:** the `:chains` root stays whole in the undo document (each chain row has `:document :whole`, and history reads roots), so a chain domain outside the four still counts, as before. `extract-document-state` is a loop over roots now, not a literal map. It runs on the event path only, not the 60 Hz one.
- **Item 8:** src lines for item 8 come to about +13 net, not the −25 the review guessed. The table and its docstring replace three lists and the prose policy table.
- **Item 9:** `guard/projector-name` is deleted rather than made to call `rig/projector-name`, and its callers in the projector, rig and history handlers call `rig/projector-name`. `write-zone`'s `::unreadable` try also uses `safety/readable`: `normalize` never returns nil, so behaviour is the same.
- **Item 10:** the examples stay. `events/helpers.clj`, `chain/helpers.clj` and `persistent.clj` had only `Example:` blocks.

## Left

- The `.clj-kondo/config.edn:40` alias row (request below).
- `handle-perform-drop`'s items-path fallback (see above).
- The UI-side readers of the projector name (`subs.clj:676`, `projectors.clj:474`, `:581`) are L3's.

## Requests for other lanes

- Owner of `.clj-kondo/config.edn` (L1 now, L4 in wave 2): delete the line `    laser-show.events.handlers.files files`.
