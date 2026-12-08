# Review: consolidation/integration, correctness of the deletions and new code

Diff `7d1bb437..f212b3d6`, HEAD `f212b3d6`. Reviewer, read-only.

VERDICT: 0 blockers, 2 should-fix, 4 nits

## Checked and fine
- **Deleted vars (110 + 3 aliases):** I listed every `-(def…` in `src/` and searched HEAD for each one: src, test, dev, docs, .agents, scripts, test-resources, README, QUICKSTART, AGENTS, build, deps, .clj-kondo, .github, resources, plus keywords and resolve symbols. Nothing still uses any of them. The only leftover names are the ones in nits 1 and 2. `experiments/` has no references left, and its reflection-baseline row is gone. (Read)
- **Hold list (§ 10):** all of it is still there: save-state-debug!, recent-file, serialization, persistent, the config/debug keys, the trigger branches, the gamepad events, JFR start/dump, effect-presets. Hello's ping and close stay too. No hold-list file is in the diff. (Read)
- **oscillate** (`animation/time.clj:13`): the sine, triangle and sawtooth arithmetic is the same, and `IFn$DDDOO` gives the same boxed return as the old 4-arity, so it allocates no more. The `:square` and default arms had no caller (`modulator_evaluators.clj:74-84`, and eval-square has its own). Ran modulation-test.
- **Router cut:** the learn slot and `:learn-only?` are kept. The always-on error log is noted in as-built-del-input. Ran router-test.
- **IDN tests:** the deps.edn pin is unchanged. reference_test, test-resources/idn-reference and encoder_wire_test are untouched. `decode-all` returns one message per datagram, so `take-last 2` in streaming_engine_test does pick the channel close. Config header bytes are still pinned at idn_stream_test:73-81. Ran idn-stream, fragmentation and streaming-engine tests.
- **Gamepad card:** it has an `:id`, uses a sub, sends an event map and asserts with `ui/wait-for!`. It copies the keyboard card, and the event it sends (`:input/gamepad-enable` or `-disable`) is idempotent, so a stale value does no harm. (Read)
- **defstate hook:** returns `:defined-by`. kondo on `src test scripts` gives 0 errors and 0 warnings. (Ran)
- **Moved tests:** pin-test moved to targets_test, normalize-target is covered by targets normal-form-test, spans-minus is in the walk test, zone-reaction? is a local helper, and the fallback test now forces it through `compose-pairs`. All of them still pin the behaviour. Ran 177 tests, 0 failures.

## Should-fix
1. **`.clj-kondo/config.edn:106-107`** (Read)
   - What's wrong: after D-1 the comment is false. The comment says the idn namespaces "define each IDN spec table whole … used or not", but `ccb66525` deleted 28 of those values, so no table is whole any more.
   - Why it matters: the exclusion now mainly hides Hello's dead `ping-dac!`, `close-dac-connection!`, `abort-dac-connection!` and `discover-and-register*`. The owner's 2026-12-07 keep reason that the old comment gave is gone.
   - Fix: say the real reason (Hello's ping and close kept by the owner, D-3's registry), or narrow the regex to those vars.
2. **`test/laser_show/views/components/drag_drop_cell_test.clj`** (Read)
   - What's wrong: the deleted payload tests were the only pin on `cell-coords?` (`drag_drop_cell.clj:59`). The live cell drop uses it at `:252`, and those tests checked that `:col -1` and `:col "0"` are rejected. The bank tests cover reader-eval and oversize only for the shared parser.
   - Why it matters: nothing now fails if a bad cell coordinate gets through a drop.
   - Fix: add a round trip and the two bad-coordinate cases through `(dd/parse-drag-payload s :grid-cell @#'dd/cell-coords?)`.

## Nits
1. **`.clj-kondo/config.edn:8-9`:** the `:unused-private-var` exclude and its comment name `apply-effects-one-by-one`, which is deleted. Delete both. (Read)
2. **`scripts/callgraph.clj:8`:** the usage example names the deleted `laser-show.input.router/register-handler!`. Use a live var. (Read)
3. **`src/laser_show/state/domains.clj:575-577`:** `[:backend :input :router] {:handlers {} :event-log [] :enabled? true}` describes router state that no longer exists, and nothing reads it. as-built-del-input hands it to del-state-events; make sure that lane's list has it. (Read)
4. **`test/laser_show/backend/idn_stream_test.clj:91`:** the label says "Default tags", but it now pins `tags-16bit-xy-8bit-color`, which is standard-config's table. default-config uses 16-bit colour. Rename the label. (Read)

## Risks
- I didn't run the gamepad TestFX test or the UI suite; those are for CI.
