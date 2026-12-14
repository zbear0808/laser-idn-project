# As built: lane C, the recording driver checks the driver contract

**Branch:** `real-peers/recording-contract` (base `real-peers/integration` at `69a99374`). Plan: `00-plan.md` §4 C.

## Commits
- `5723be62` test: the recording driver checks the driver contract itself (C-1, C-2, C-3, C-4, C-7, C-8, C-12), and close ends a :block-send-ms send
- `d2c5fff9` test: the output walk reads the recording drivers' violations instead of its own copies of C-2, C-3, C-4, C-7, C-8 and C-12
- `1b9341c8` test: every streaming-engine test checks that the app kept the driver contract with each recording driver it made
- `50cb219a` refactor: deslop real-peers/recording-contract

## What it does
- `recording-driver` checks each call as it arrives, always. `rd/violations` returns `[{:clause :call :session :thread :what} …]`. Clauses (`rd/clauses`):
  - `:c-1`: the frame is a vector of `[x y r g b]` finite numbers, empty or 2+ points, with a dark first point (each colour < 1e-6).
  - `:c-1-doubles`: every value is a double.
  - `:c-2`: after a send or `:ready?` that threw without `:reopen?`, the next send is `[]` (§1.4's error row).
  - `:c-3`: no call after `:close!`; no call on a session `:open` never returned; no send or `:ready?` while another is running.
  - `:c-4`: `:close!` at most once.
  - `:c-7`: thread names, from `ctx :id`: `output-streaming-<id>`, `output-close-<id>`, `output-status`.
  - `:c-8`: after a `{:reopen? true}` throw, only `:close!`.
  - `:c-12`: no more points than the `:capabilities` option's `:max-points-per-frame` (a positive number, rounded down, at least 2).
- `:unchecked {clause reason}` turns a clause off. The reason must be a non-blank string, and the clause must be one in the set.
- `:capabilities` goes into the driver map. A test that `assoc`s capabilities onto the driver afterwards gets no C-12 check.
- `:block-send-ms` now waits on the session's close latch. `:close!` ends the wait, and the send then throws `test: send ended by its session's :close!`. `:block-open-ms` and `:block-close-ms` still sleep, because nothing in the contract ends a stuck open or close. `:blocked` counts the calls in a scripted block.

## The walk test
- Deleted: `check-threads`' C-7 thread names; `check-sessions`' closed-twice, after-close and after-reopen checks; `b-check-dark-after-error`; the over-the-limit case of `b-check-cut!`; and the `:reopens` and `:b-sends` bookkeeping.
- Kept:
  - every opened session is closed exactly once at the end (0 times for the running one);
  - a frame of exactly `B_MAX_POINTS` that ends lit is flagged, because the walk knows its frames are longer than the limit. The driver can't know that.
- Added: `check-contract`, which reports each recording driver's violations.
- `:send-block` now blocks inside the driver, so Stop's close ends it. `settle!` and the cleanup also wait for the drivers' `:blocked`.

## Users of `:block-send-ms`
- `output_lifecycle_test` `stuck-driver-shows-not-responding-test` (`{10 1000}`): nothing closes the session while the send blocks, so its meaning is unchanged.
- `output_lifecycle_test` `drain-during-a-slow-stop-closes-every-session-test`: the close now ends the 800 ms sends. Stop's time comes from `:block-close-ms` 300 × `CLOSE_MS`, so it is unchanged and the test is green.
- `streaming_engine_test` `stop-all-warns-of-a-thread-still-running-after-its-join-test`: the warning comes before the close, so it is unchanged. The send now ends at the close instead of 1.5 s later.
- `projector_drivers_test` `not-responding-driver-shows-on-card-test` (UI), changed on purpose: the stuck send now ends when Stop closes the session, as it would on a socket. The test is time-based ("Stop returned before `stuck-send-ms`"), so it still passes (run headless: 1 test, 7 assertions, green).
- The walk: see above.

## streaming_engine_test
The fixture `keeps-the-driver-contract` (`:each`) uses `with-redefs` to collect every `rd/recording-driver` the test makes. Afterwards it asserts `(= [] (rd/violations rec))`, and the failure names the test. Its first run failed 5 tests. Fixing those took edits beyond the fixture:
- `poll-driver-status-asks-only-a-running-session-test` and `poll-driver-status-ignores-what-throws-test`: `:unchecked {:c-3 "it polls :status with a session made by hand…"}`.
- `driver-gets-sanitized-frames-test`: `:unchecked {:c-1-doubles …}`. Its provider has longs, which `sanitize-frame` passes on. This is a safety-stage test, so its expected frames were left alone.
- `stop-all-warns-…-test` and `driver-result-defaults-test`: their frames were longs for no reason of their own, and are now doubles.

## Tests run
- Red first: `recording-driver-test` against the old driver didn't load (`No such var: rd/violations`).
- Green:
  - `laser-show.output.recording-driver-test` + `recording-driver-keep-test`: 12 tests.
  - `laser-show.backend.streaming-engine-test`: 36 tests.
  - `laser-show.backend.output-runtime-walk-test`: default seeds, 10 walks, green. Wiring check: with the expected close thread broken on purpose, seed 1 failed at step 7 naming c-7.
  - `laser-show.backend.output-lifecycle-test`: 41 tests.
  - `laser-show.comments-test`.
  - kondo on `src test scripts`: 0 warnings.
- `src/` was not touched, so the reflection check was not run.

## Fix round 1 (integrator's review)
Commits:
- `f2a4b58e` test: rd's `:block-send-ms {:ms :ignores-close? true}` sleeps through the close; a failed [] needs no second []; keeps-the-contract is rd's fixture
- `b27b9e34` test: the output walk's `:block-send` picks, seeded, whether its send ends at the close or sleeps through it
- `68caaa82` test: the not-responding card test's send sleeps through Stop's close, and Stop returns while it is still in its block

Changes, by review item:
1. **Sends that outlive their close.** A `:block-send-ms` value of `{:ms n :ignores-close? true}` sleeps through the close (a plain `ms` still ends there). The walk's `:block-send` step now draws `:ignores-close?` from its rng, so it walks both paths. The extra draw changes the default seeds' walks; they stay green. A probe, since removed, counted how often each path ran:
   - default seeds: 3 sends outlived a close, and none was ended by one;
   - `OUTPUT_WALK_SEEDS=30`: 5 and 1.
   So the default seeds alone don't walk the ended-by-close path. The 200-seed sweep does.
2. **`not-responding-driver-shows-on-card-test`.** It now uses `:ignores-close?`, and a new assertion checks that `@(:blocked rec)` is 1 when Stop returns. Red with the plain ms (`:blocked` was 0); green after, headless (1 test, 8 assertions).
3. **C-2.** A `[]` send that throws no longer asks for a second `[]`. Red first: `c-2-blank-after-a-failed-call-test` flagged the next send as `:c-2`.
4. **The fixture.** It is now `rd/keeps-the-contract`, and `streaming_engine_test` uses it. It isn't adopted in other files.
5. **Copies of src.** The C-12 limit is now `driver/frame-limit` (with no `:id`, so never IDN's), and "dark" is now `api/blanked?`. `finite-number?` stays: it is C-1's own "finite" check on each value, not part of the limit.
6. **The poll-driver-status tests.** They now open their session through `(:open driver)`. Only `:c-7` is off ("it opens a session and polls :status from the test's own thread"); C-3, C-4 and C-8 are checked again. Wiring check: removing that `:unchecked` made the fixture fail the test, naming both C-7 calls.
7. **Waiting for a block.** `recording-driver-test` uses one helper, `blocked!` (`wait/until`, 2 s).
8. **The walk's bookkeeping.**
   - Done: the walk's own `opened` atom is gone. `check-sessions` reads the new `rd/sessions`, and flags only an old session never closed or a closed running one, since rd already reports a double close (C-4).
   - Left alone: the walk's `block!` counter for its open and close blocks. `block-open` gives up on `:cancelled?` and `block-close` blocks after rd's close, and neither of rd's fixed sleeps does that.

Tests in this round:
- `recording-driver-test` + keep test: 12 tests.
- `streaming-engine-test`: 36 tests.
- `output-lifecycle-test`: 41 tests.
- `comments-test`.
- The walk, default seeds.
- The one UI test above.
- kondo: 0 warnings.

## Left for the integrator and owner
- **C-1 "doubles" vs the sanitizer.** `frame_rules/sanitize-frame` keeps any finite number, so a long reaches the driver. C-1 promises doubles. Either the doc should say "numbers", or the sanitizer should coerce to double. The sanitizer is in the safety stage, so this is the owner's call.
- `OUTPUT_WALK_SEEDS=200` on the merged tree.
- Possible race, not seen: `poll-driver-status!` reads the session and then calls `:status`. A stop or a reopen can close the session in between, which would show up as a C-3 or C-8 violation for drivers with `:status`.
