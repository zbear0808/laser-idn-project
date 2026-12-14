# As built: pins lane (Phase 0)

Branch `tech-debt/pins`, base `tech-debt-review/review` (b151dc39).

## Commits
- `58fd90a4` recording: pin a run of drawn passes against their writes
- `9a09b0fe` test: an or-defaults ratchet over the pure dirs
- (this note)

## (a) pass-takes vs the sp-* overlay fold
At HEAD, `recording_spans_test.clj` already compares `pass-takes` with `pass-spans` on single passes: a fixed case, two seeded walks (40 trials × 3 seeds, dips up to 4.1 beats), faders included, plus one fixed three-pass case. It doesn't cover a run of unwritten passes, where `draw-passes` folds each pass from the one before's `sp-carry` while the writer folds it from the session that `write-pass` merged the carry into.

New: `consecutive-passes-agree-with-their-writes-test` (same file, `sp-chain-*` helpers). Each trial is a random carry and a random log of 5 to 64 groups, cut into 2 to 4 consecutive passes. The writer's chain is `pass-takes`, then `merge` the carry into the session, then drop the stamped entries. The overlay's chain is one `draw-passes` over all the reports. For each pass it checks that:
- the span shapes by role are equal, faders aside (`:samples {}`);
- `carry-of` the next session equals `sp-carry` of the overlay's acc. These are private, reached through the var.

Failures shrink with `walk/shrink` and print the seed. The seeds are `RECORD_SPANS_FUZZ` (defaults 20261213, 7, 4242).

- Green at HEAD on the default seeds, and on `RECORD_SPANS_FUZZ_SEEDS=40` (1,200 assertions). **No disagreement found**, so there is no pending finding.
- No behaviour changed, so there is no red run of the code. To check the test can fail, I forced `sp-carry`'s `:dark?` to false: seed 20261213 then failed on trials 0, 1, 2 and 4. I reverted that edit.
- `recording.clj` is unchanged.

## (b) or-defaults source test
- `test/laser_show/or_defaults_test.clj` reads the code without loading it, using its own reader (the same resolver as `source-comments`). It scans `src/laser_show/{animation,routing,timeline,vibes}` for two things:
  - each defaulted key of a destructuring `:or` map. Each key is its own site, so dropping one default shrinks the list by one, and reordering the keys changes nothing.
  - `(or … <literal>)` where some earlier argument is `(:k m)`, `(get m k)` or `(get-in m ks)`. A literal is a number, string, keyword, boolean, char, or a collection of literals.
- Sites are keyed `[top-level form name, printed site]`, with no line numbers, so edits elsewhere don't break the test.
- The allowlist is `test-resources/or-default-baseline.edn`: 111 sites in 18 files (73 `:or` keys, 38 `or` forms). The test fails on an unlisted site ("new") and on a listed site that is gone ("delete it from the baseline").
- Red: with an empty baseline, 17 file assertions failed, and the `get`/`get-in` examples found nothing until the lookup accepted 3-element forms. Checked it can fail: a new `:or` and a new `or` default in `fit_guard.clj` failed as new, and removing `smooth`'s `(or (:samples prev) 0)` failed as gone. I reverted both.

## Tests run
- `laser-show.timeline.recording-spans-test`: 14 tests, 3,092 assertions, green.
- `consecutive-passes` with `RECORD_SPANS_FUZZ_SEEDS=40`: green.
- `laser-show.or-defaults-test`: 2 tests, 48 assertions, green.
- `laser-show.comments-test` and `laser-show.docs-test`: green.
- kondo on `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. I touched no type-hinted dir, so I didn't run the reflection check.

## Deviations
- (a) extends the existing spans test file instead of adding a new one, because it reuses that file's generators (`sp-random-events`, `sp-random-carry`, `sp-pass-of`).
- (b) also counts `get` and `get-in` lookups, so switching `(:k m)` to `get` can't get past the test.

## Left for the integrator
- **The finite lane** (theme 1) removes `or` defaults in these dirs, for example `rotation.clj`, `fit_guard.clj` and `effects.clj`. After merging it, `or-defaults-test` names each removed site as "gone"; delete those entries from the baseline, which is the shrink the test expects.
- AGENTS.md's "Defaults, not `or`" bullet could name the test and its baseline. That file isn't this lane's.
