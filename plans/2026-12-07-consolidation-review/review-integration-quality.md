# Integration quality review: `7d1bb437..f212b3d6`

Reviewer, read-only, on `consolidation/integration` at `f212b3d6`. Scope: the quality-review skill across the whole diff, plus `scripts/callgraph.clj` with its test, fixture, CI, AGENTS.md and skill edits. Checks that don't fit: decide-and-act tangles (#5) and feature logic in shared paths (#6). The diff is almost all deletion, so they have nothing to apply to.

## What I ran

- `clj -M:kondo --lint src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -X:callgraph callgraph-test/run`: 11 tests, 34 assertions, 0 failures.
- `clj -M:mac-arm:test -n laser-show.comments-test`: 9 tests, 95 assertions, 0 failures. This covers `scripts/` and the fixture.
- `clj -M:callgraph dead`, run on `f212b3d6` (170 rows) and on a `git archive 7d1bb437` tree in `/tmp` with the same script and config (271 rows).
  - **No var is newly dead.** Only two rows changed class: `input.store/get-continuous-value` and `clear-continuous-values!` went from transitive to direct test-only, because the router's pass-throughs are gone.
  - Both of those are on the plan's held test-seam list (12 § 1.3 line 73, as-built-del-input:47).
  - Every other dead row in a touched file is already named in an as-built as held or as D2: `osc/initial-state`, `server-running?`, `tap-tempo/beats-per-minute`, `router/clear-handlers!`, `mtc/reset-decoder!`, the Hello registry, and `list-effects`.
- File length: no file newly crosses 1,000 lines. `subs.clj` grew from 2858 to 2864 lines but was already over.
- Reflection baseline: the only change is the removed `experiments/dnd_repro.clj` line, and no other file with a count was touched.
- I grepped every deleted name across `docs/ README.md QUICKSTART.md AGENTS.md .agents/ .clj-kondo/ scripts/ plans/2026-12-04-tech-debt/`. The only stale hits are the ones below.

## Should-fix

1. **`.clj-kondo/config.edn:8-9`: a stale kondo exemption.** `:unused-private-var {:exclude #{laser-show.animation.effects/apply-effects-one-by-one}}` and its comment ("Tests call this through the var") still name a fn deleted in `236320b0`.
   - Fix: delete both lines.
   - *Ran* (rg).
2. **`.clj-kondo/config.edn:106-108`: the idn exclusion gives a false reason.** `7fca745d` rewrote it to "define each IDN spec table whole … used or not". Then `ccb66525` deleted the 28 unused spec values.
   - What the regex hides now is mostly Hello's registry, ping, close, abort and discover fns, plus `service-type-name(s)` (about 30 `hello.clj` rows in `dead`). Those are held for D-3 and tech-debt/07 P1, not spec tables.
   - Fix: state the real reason (held Hello protocol helpers, D-3), and narrow the regex to `laser-show\.idn\.hello`.
   - *Ran*.
3. **`scripts/callgraph.clj:8`: the docstring's example var is gone.** It runs `callers 'laser-show.input.router/register-handler!'`, which `510af989` deleted. Running it prints "is not in the graph".
   - Fix: use `register-global-handler!`.
   - *Ran*.
4. **A reader copied to 12 places (check 2).** Deleting `learn-attempt/learning-target` inlined `(:target (learn-attempt/binding-attempt …))` at 12 sites in 10 test files.
   - Three of those files carry a same-named private helper: `test/…/events/handlers/input_test.clj:200`, `ui_test/vibes_test.clj:36` and `ui_test/keyboard_trigger_test.clj:24`.
   - It was a test seam, not dead code.
   - Fix: one `test-support` helper, or keep the src fn as a seam, as the store's are kept.
   - *Read*.
5. **Two Proposed tech-debt plans still describe work D1 has done.**
   - `plans/2026-12-04-tech-debt/03-input-mapper.md` still names the deleted router API as live: lines 63, 221, 238-240, and line 260 ("the router's event log, enable/disable and `list-handlers` … stay"). D-6 has superseded its P3 keep list.
   - `07-idn-hello.md:35` still lists `LINK_TIMEOUT_MS` and the five service-type constants as left to delete.
   - Fix: note in each that this part was done by consolidation D1, with the sha.
   - *Read*.

## Nits

- `scripts/callgraph.clj:53`: `:config` is indented 2 columns short of its siblings.
- `scripts/callgraph.clj`, `run`:
  - its `case` has no default, so a typo'd command ends in an `IllegalArgumentException` trace;
  - `--depth x` parses to nil, which silently means no limit;
  - `app-roots` uses `(filter nodes …)`, which drops a stale `:keep` or `:roots` entry without a word. All 8 entries resolve today (*Ran*).
- `src/laser_show/animation/time.clj:24`: `:sawtooth (- 1.0 (u/fmod p 1.0))` takes the fraction of `p` again, though `p` is already one. It can be `(- 1.0 p)`.
- `test/laser_show/timeline/model_test.clj:802`: `quantize-items-pass-test` is named after the deleted fn. It tests the `:quantize` op.
- The same fallback trick, `with-redefs-fn {#'effects/compose-pairs <throw>}`, is written twice, through a private var: `effects_test.clj:363` and `effects/points_test.clj:120`.
- With `list-handlers` gone, two tests read the router atom's shape, `(:global-handlers @router/!router-state)`: `router_test.clj`'s `global-handler-ids` and `input_test.clj:899`.
- `views/components/gamepad_settings.clj`:
  - it is a third near-verbatim copy of the switch card header (`keyboard_settings.clj:29-46`; osc and midi too). That's a plan item: a shared switch-card fn.
  - `:on-action {:event/type (if enabled? …)}` picks the event from the value at render time, as keyboard does.
- `test/…/test_support/idn_datagrams.clj` repeats `encoder_wire_test.clj:29`'s `datagram` and `output_watch_test.clj:58`'s inline wrap.
- `AGENTS.md:69`: the Comments rule's path list lacks `scripts/` and `test-resources/callgraph-fixture/`, which `source_comments.clj:19-20` now covers.
- `src/laser_show/state/domains.clj:32`: the `#_{:clojure-lsp/ignore …}` is now redundant. The kondo-defstate as-built flagged it, and it is still there.
- `deps.edn:272`: "Use: clj -M:kondo --lint src test dev" no longer matches what CI runs. This predates the diff.

## Copies, grouped

- The learn target reader: 12 sites, 3 helpers (should-fix 4).
- The router atom's handler map: 2 tests.
- The `compose-pairs` fallback redef: 2 tests.
- The Hello datagram wrap: 3 tests.
- The input switch card: gamepad, keyboard, osc and midi settings (plan item).

None of the copies disagree.

VERDICT: 0 blockers, 5 should-fix, 11 nits
