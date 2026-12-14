# As built: tech-debt Phase 2, lane deps

Branch `tech-debt-p2/deps`, base `tech-debt-p2/integration` (0a5a4067). Findings 6 and 7 of `04-architecture.md` (QW2, QW3).

## Commits

- `414f0420` refactor(common): `notice-ms`, `show-notice`, `blackout-hint` and `merge-notice` go to a new `common/notice.clj`; `parse-number-text` goes to `common/text.clj`; `current-time-ms` goes to `common/timing.clj`. Every caller (the handlers, `events/core`, `show_lock`, `vibes/engine`, `views/toolbar`, the timeline inspector, and the tests) now requires those namespaces, and none of these fns is left in `events.helpers`. `events/helpers_test.clj` becomes `common/notice_test.clj`. `parse-number-text-test` moves from `chain_params_handlers_test` to `common/text_test`. In `handlers/vibes.clj`, `handlers.timing`'s alias becomes `timing-handlers` so that it doesn't clash with `common.timing`'s `timing`. The `state/domains` doc now points at `common.notice/show-notice`.
- `776bd82d` lint: a new `event-helpers` ns-group, banned in the `handler-free` group (the pure dirs, views, css and `subs.clj`). Red: with the old requires, kondo on `vibes/engine.clj`, `views/toolbar.clj` and `timeline/inspector.clj` gave 3 `events.helpers` errors. Green after the move.
- `74627fd6` refactor(input): `events/handlers/input_mapper.clj` moves to `input/mapper.clj` (`laser-show.input.mapper`, alias `input-mapper` still), and its test moves to `test/laser_show/input/mapper_test.clj`. `store-keys` moves to `input.store`, next to `store-key` and `device-store-key`. `learn.clj` and `handlers/input.clj` now call `store/store-keys`. The `(?!input-mapper$)` lookahead and the comment above it are gone from the `handlers` pattern. Red: with the lookahead gone and the mapper still under `events/handlers/`, kondo gave "Handlers are pure" on its `reset!`. Green after the move.

## Tests run

- `common.notice-test`, `common.text-test`, `common.timing-test`, `events.chain-params-handlers-test`, `vibes.engine-test`, `events.shows-handlers-test`, `events.ui-handlers-test`: 134 tests, 0 failures.
- `input.mapper-test`, `input.store-test`, `input.learn-test`, `input.osc-test`, `input.gamepad-test`, `events.trigger-walk-test`, `events.handlers.input-test`: 71 tests, 0 failures.
- UI: `ui-test.keyboard-trigger-test`: green.
- `comments-test`, `docs-test`, `or-defaults-test`: 20 tests, 0 failures.
- kondo `src test scripts` and `dev` at `--fail-level warning`: 0 errors and 0 warnings. The reflection check passed.

## Deviations

- **The whole mapper moved.** The brief asked only for what `learn.clj` uses (`store-keys`) to move to `input/`. But the lookahead never allowed `learn.clj`'s require. What it did was keep the mapper out of the `handlers` purity group, because the mapper `reset!`s its dispatch fn. Moving `store-keys` alone would not let the lookahead go. With the mapper moved, the purity rule covers every namespace under `handlers/` with no exception.
- **`merge-notice` moved too.** It is the other half of the notice and is built on `notice-ms`, so all the notice code is now in one namespace.
- **Lines touched in other lanes' files.** `handlers/projector.clj` and `handlers/zone_groups.clj` (defaults lane) changed only their require lines and the `h/show-notice` → `notice/show-notice` call sites.

## Left

- The subs lane: once `subs.clj` is split, the `handler-free` (and `ui-code` / `ui-layer`) patterns that match `subs\.clj$` must also match `subs/`.
- The AGENTS.md `input/` row could name the mapper.
