# As built: consolidation/del-input (wave 2, D1 input rows)

**Branch:** `consolidation/del-input`, base `7d1bb437`. **Owns:** `src/laser_show/input/**`, `src/laser_show/triggers/**` and their tests.
**Net:** src −224 (19 added, 243 deleted), test −166 (46 added, 212 deleted).

## Commits

| Commit | What |
|---|---|
| `510af989` | The router keeps `dispatch!`, `register-global-handler!`, `unregister-handler!`, `clear-handlers!` and the learn slot. Deleted: the store pass-throughs, the pattern map with `register-handler!` and `input-events/matches?`, `dispatch-many!`, `enable!`/`disable!`, the event log, the error-logging switch, the four `on-*`, `list-handlers`/`handler-count` (D-6 / Q5 ★) |
| `f1d272be` | `input-events/event-types`, `normalized-to-midi`, `scale-value`, `unscale-value` and their three tests |
| `889eda4e` | `learn-attempt/learning-target`. Its test sites read `(:target (binding-attempt s))` (04 #16) |
| `2093bffc` | `shuffle-bag` `reset`, `remaining-count`, `items`; `tap-tempo` `bpm`, `reset`. The tests read the keys |
| `765a566a` | `osc/enabled?`. Also trims `mtc/reset-decoder!`'s docstring to "(tests)" |
| `1dccb4f7` | deslop: `dispatch!` checks the event first, in one `let` |

## Tests moved or rewritten

- `router-test` keeps six deftests: register-global, unregister, clear-handlers, dispatch-global, multiple handlers and handler-error. They now run on global handlers and read the router atom, not `handler-count`. The pattern, log, switch, `on-*`, `dispatch-many` and `list-handlers` tests went with their code.
- `store-test`: `router-store-integration-test` went. `store-test`'s other deftests still pin the store.
- `events.handlers.input-test:899` reads `(:global-handlers @router/!router-state)`. `:38-39` read `[:backend :input :osc :enabled?]`.
- `ui-test.keyboard-trigger-test`: the key-edge recorder is a global handler that checks for `:keyboard`.

## Tests run (all green)

- **Unit:**
  - `laser-show.input.router-test`, `store-test`, `events-test`, `trigger-test`, `osc-test`, `mtc-test`;
  - `laser-show.events.handlers.input-test`, `input-mapper-test`, `events.trigger-walk-test`, `events.timing-handlers-test`;
  - `laser-show.triggers.tap-tempo-test`, `shuffle-bag-test`;
  - `laser-show.vibes.engine-fuzz-test` (default seeds);
  - `laser-show.comments-test`.
- **UI, headless:** `keyboard-trigger-test`, `vibes-test`, `zone-patterns-test`, `trigger-editor-test`, `zones-test`, `grid-test`, `perform-test` (126 tests, 0 failures).
- **kondo:** `src test --parallel --fail-level warning` gives 0 errors and 0 warnings.
- **Reflection check:** not run. No type-hinted directory was touched.

## Deviations

- **Errors always log now.** The router logs every handler error and every learn-listener error. Before, the `:log-errors` switch could silence them, and only `router-test`'s fixture ever turned it off. `handler-error-test` now logs one ERROR, which is expected.
- **Rows left on purpose:**
  - `[:input :router]` in `state/domains.clj`: `del-state-events` owns that file.
  - The Link queries, `midi/connected-devices`, `osc/server-running?` and the `initial-state` maps: these are D2, tech-debt/08 § 1.5.
  - The kept rows: `clear-handlers!`, `learn/waiting`, `gamepad/running?`, `djlink/simulated?` and the `djlink_sim` verbs.

## Left

- **12 § 1.3 lists these as reachable only from dead code**, but no D1 row names them, so they stay:
  - `store/get-continuous-value` and `clear-continuous-values!`: only tests use them (`show_clock_test`, `show_clock_replay_test`), as a seam;
  - `tap-tempo/beats-per-minute`: only tests use it, as the oracle in `timing_handlers_test:98-101`.
- **The optional `djlink_sim` tests** for `set-reverse!` and `decks` were not written.
