# As built: the engine lane (01)

Branch `rare-failure-review/engine`, from `81e91e9e`. Every finding of 01 is done except § 2.12 (D9). Wave 4 changed none of these tests or guards in a way that touches a finding's reasoning. `stop-all-interrupted-still-joins-each-engine-test` stays.

**Lines** (`git diff --numstat 81e91e9e`): test 186 added, 710 removed, net **-524**; src 9 added, 24 removed, net **-15**. The verify reports expected about 503 test lines and 13 src.

## By finding

| Finding | Commit | Done |
|---|---|---|
| § 2.1 | `fe60ebfa` | folded to the variant where `se/start!` returns after the drain; `drain-racing-a-start` is inlined |
| § 2.4 | `6dc0a4af` | cut |
| § 2.5 | `4ee86a2d` | both cut; `drain!` and the walk's `:interrupt` choice untouched |
| § 2.9 | `494f2286` | test cut; the catches in `register-and-start!`, `start-engine!` and `se/start!` gone, with the docstring's clause and the model's `RegisterAndStart` clause |
| § 2.10 | `5ae636b1`, `bbe0f7ab` | four tests cut |
| § 2.2 | `639f6cdb` | one cut, one shrunk to its last block with its own failed send, and renamed `an-error-the-old-run-left-isn-t-the-new-run-s-test` |
| § 2.3 | `6597b5e4` | four cut, with `stop-test-park!` and `:stopped-at` |
| § 2.8, § 2.11 | `9078f91f` | six tests become the six rows of `a-driver-call-under-way-across-stop-test` |
| § 2.6 | `c7f830f9` | two cut, with `ready-once-closed`, `second-run` and `ready-of` |
| § 2.7 | `323e1155` | cut, with `frames-after` |
| § 2.11 | `d93a4119` | the host lookup folds into the blocking open |
| § 2.11 | `4dd04a28` | `busy-open-says-in-use-test` keeps the holder row |
| § 2.11 | `639f6cdb` | the skipped tick leaves `only-a-return-renews-freshness-test`; "the provider isn't asked" is now in `device-paced-driver-skips-a-tick-test` |
| § 2.11 | `7c3dad7d` | stuck send, driver error, never sent |
| § 2.11 | `737f0227` | the three host tests, into `engines-skip-invalid-hosts-test` |

## Red runs

Each guard broken in the working copy, then restored:

| Broken | Red |
|---|---|
| `se/start!` outside the lock | the raced start: running after `drain!` |
| `join-until` ignores its deadline | `stop-does-not-wait-for-a-blocking-open-test`: 1007 ms, for 650 |
| provider asked on a skipped tick | `device-paced-driver-skips-a-tick-test` |
| `claim-run!` keeps the old error | `an-error-the-old-run-left-…` |
| a throw clears `sent?` | the four C-13 rows |
| neither `send-provided!` nor `pull-loop` reads `@running?` | the C-3 row: `[0 :lit]` after `[0 :close]` |
| a tail after a reopen throw | the C-8 row |
| join 80 ms short; no warning | `stuck-send-gets-its-close-without-a-tail-test`, one assertion each |
| `:on-error` not called | `error-without-reopen-keeps-the-session-test` |
| a tail with no frame made, and the loop entered after Stop | `open-sees-cancelled-after-stop-test` |
| `idn-host?` lets blanks through | `engines-skip-invalid-hosts-test` |

A join only 20 ms short stayed green once, on a loaded machine: the check needs the shortfall to exceed the scheduling delay, as it did before the fold.

## Tests run (mac-arm, other lanes' JVMs busy)

- All 16 `laser-show.backend` namespaces, the walk at its default seeds: 236 tests, 7,795 assertions, green. The deslop commit after it changed only the stop test, rerun green.
- `output.addons`, `idn.encoder-wire`, `services.show-clock` (they start engines), `comments`, `or-defaults`: 116 tests, green.
- kondo on `src test scripts`: 0 warnings. Reflection check: passed.
- `pull-unknown-buffer-state-paces-like-push-test` went red once, in the § 2.9 run: one gap of 32.7 ms, for 30. It asserts wall-clock gaps and was green in the two later runs. I read it as load and did not check it further.
- `output-thumbnail-test` went red once while I wrote the shrunk test: `returned!` sees the thumbnail before the stats count the frame. The test now waits for `:streaming`. The old one had the same race.

## Left for the integrator

- **TLC and the 200-seed output walk**, for § 2.9. The model's sync commit isn't moved. `scripts/check-trailers` also lists `verify-safety-stage` as behind, as it covers the same two src files; nothing in its steps changed, by reading.
- **Untested now, guards kept:** the wait for a dead session's close after a late reopen throw; `recover!`'s second `@running?`; the take at the throw; the second `late?`; a second stop's deadline.
- `6597b5e4` alone has one kondo warning (`stop-test-closed?` unused); the next commit uses it.
- `.agents/skills/rare-failure-audit/SKILL.md` names two of the cut tests as worked examples "at `5ee1aba6`". Left, as they are dated.
