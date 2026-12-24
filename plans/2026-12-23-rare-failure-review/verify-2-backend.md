# Verify 2: `01-backend.md` § 2.2, 2.3, 2.6 to 2.12

Code at `5ee1aba6`. **Nothing is refuted. One cut becomes a fold (§ 2.8), and three findings need a correction before they land** (§ 2.2, § 2.3, the thumbnail shrink in § 2.11). Several "the walk covers it" claims are false at the walk's default seeds; the verdicts mostly stand anyway, because the harm is minor.

**Method.** *Ran*: I copied the tree to `/tmp/verify-2-backend`, broke one guard at a time (24 mutants; § 2 lists the ones that matter), and ran the backend test namespaces said to cover it, with the output walk at its default seeds 1 to 10 where it was named. One JVM, no `^:timing` tests, no sweeps. Unbroken, everything was green except one "breaks IDN rules" report from `output_lifecycle_test`, for packets the app doesn't send; it didn't come back in later runs. Each walk result is a single run, and the walk depends on timing. For seeds 11 to 200 I only replayed the step generator and estimated the overlaps: *Read*, not run.

## 1. Verdicts

"Safety" is: touches light, saved files or a `Safety-reviewed` commit. Lines are what the change saves.

| Finding | Test | Area's | Mine | Test lines | Src lines | Safety |
|---|---|---|---|---|---|---|
| 2.2 | `old-return-cannot-revive-a-retired-session-test` | cut test | **confirmed**, *Ran* | 71 | 0 | no |
| 2.2 | `a-stopped-run-s-late-outcome-…` | shrink | **confirmed**, *Ran*, with a correction | 30, not 33 | 0 | no |
| 2.3 | `a-reopen-throw-after-stop-leaves-the-close-to-the-stop-test` | cut test | **confirmed**, *Ran*, medium: nothing else covers it | 26 | 0 | yes (commit) |
| 2.3 | `a-reopen-throw-after-the-stop-gave-up-is-closed-once-test` | cut test | **confirmed**, *Ran* | 10 | 0 | yes (commit) |
| 2.3 | `a-slow-on-error-past-the-close-sends-no-recovery-test` | cut test | **confirmed**, *Ran*; its coverage claim is wrong | 25 | 0 | yes (commit) |
| 2.3 | `a-reopen-throw-takes-the-session-at-once-test` | cut test | **confirmed**, *Ran* | 26 | 0 | yes (commit) |
| 2.3 | the helpers of those four | cut | **confirmed in part** | about 6, not 11 | 0 | no |
| 2.6 | `late-dark-frame-after-a-slow-ready-goes-nowhere-test` | cut test | **confirmed**, *Ran* | 19 | 0 | yes (the dark tail) |
| 2.6 | `a-second-stop-keeps-the-first-stops-deadline-test` | cut test | **confirmed**, *Ran* | 18 | 0 | yes (the dark tail) |
| 2.7 | `error-in-provider-keeps-the-engine-alive-test` | cut test | **confirmed**, *Ran*, now high | 20 | 0 | yes (light, pinned elsewhere) |
| 2.8 | `pull-no-send-after-close-from-blocked-buffer-state-test` | cut test | **milder: fold**, *Ran* | about 10, not 18 | 0 | yes (a lit frame after the close) |
| 2.9 | `failed-start-is-closed-and-reported-test` | cut both | **confirmed**, *Ran*, now high for src | 15 | about 13 | no |
| 2.10 | `a-thread-not-yet-started-is-starting-not-ended-test` | cut test | **confirmed**, *Ran* | 5 | 0 | no |
| 2.10 | `engine-creation-with-null-host-test`, `-blank-host-test` | cut test | **confirmed**, *Read* | 12 | 0 | no |
| 2.10 | `reopen-gets-no-dark-tail-test` | cut test | **confirmed**, *Read* | 11 | 0 | yes (commit) |
| 2.11 | five after-Stop throws into one table | fold | **confirmed**, *Ran* | about 14, not 18 | 0 | yes (light, commit) |
| 2.11 | three stuck-send tests | fold | **confirmed**, *Ran* | about 14 | 0 | yes (commit, one of them) |
| 2.11 | three IDN host tests | fold | **confirmed**, *Read* | about 23 | 0 | no |
| 2.11 | `stop-does-not-wait-for-a-host-lookup-test` | fold | **confirmed**, *Ran*, now high | 14 | 0 | no |
| 2.11 | `driver-error-calls-on-error-then-blanks-test` | fold | **confirmed**, *Read* | about 12 | 0 | no |
| 2.11 | `never-sent-gets-no-tail-test` | fold | **confirmed**, *Read* | 6 | 0 | yes (commit) |
| 2.11 | `busy-open-says-in-use-test` | shrink | **confirmed**, *Ran* | about 21 | 0 | no |
| 2.11 | `only-a-return-renews-freshness-test` | shrink | **confirmed**, *Ran*, but move one assertion | about 8, not 9 | 0 | no |

## 2. What the mutants showed

"Only the cut test" means every other test I ran stayed green.

| Src change | Went red | Walk, seeds 1 to 10 |
|---|---|---|
| `report-error!` and `report-ok!` ignore the run | `a-stopped-run-s-late-…` | red: inv 5, seeds 3 and 4 |
| only `report-ok!` ignores it | `a-stopped-run-s-late-…` | **green** |
| `stop-all!` doesn't revoke the run | both thumbnail tests | red: inv 5, seeds 2, 3 and 4 |
| `record-outcome!` ignores its tokens | only `old-return-…` | not run |
| a reopen throw takes the session after Stop too | only `…-leaves-the-close-to-the-stop-test` | **green** |
| `drop-session!` closes a session left to the stop | that test, `…-gave-up-is-closed-once-…`, and `a-reopen-throw-after-stop-gets-no-tail-test`, which stays | red: C-4, seeds 4, 9 and 10 |
| `recover!` doesn't read `@running?` after `:on-error` | only `a-slow-on-error-…` | **green** |
| the session is taken in `drop-session!`, not at the throw | only `a-reopen-throw-takes-…` | **green** |
| no second `late?` after the late `:ready?` | only `late-dark-frame-…` | **green** |
| a second stop moves the deadline | only `a-second-stop-…`, on its equality check | **green** |
| `send-provided!` doesn't read `@running?` | **nothing** | **green** |
| `pull-loop` doesn't read it before `pull-step` | nothing | green |
| neither reads it | only `pull-no-send-after-close-…`: `[:close] [:send 900]` | **green** |
| the tail needs a send that returned | `a-first-send-that-throws-…` | red: C-13, seed 1 |
| a tail goes after a reopen throw past Stop | `…-gets-no-tail-test` and `…-leaves-the-close-…` | red: C-8, seeds 9 and 10 |
| a provider's throw escapes the loop | the cut test and `an-engine-sends-anything-but-a-frame-dark-test` | not run |
| the loop catches `Exception` only | the cut test and `send-error-keeps-the-engine-alive-test` | not run |
| a later plain error keeps `:busy?` | only the block being dropped | not run |
| the frame provider is asked on a skipped tick | only the block being dropped | not run |
| the status calls any thread that isn't alive "ended" | nothing, **not even the cut test** | red: inv 9, seeds 4, 8 and 10 |
| a join that ignores its deadline | both stop-doesn't-wait tests, and six others | not run |
| the § 2.9 cut itself | only the cut test | green |

**How far the nightly's 200 seeds reach** (*Read*, estimated):
- A slow `:on-error` that outlasts a stop's join: about two seeds (34 and 109), none in the default ten.
- A blocked `:buffer-state` that does: about three (17, 68 and 158), none in the default ten. Two of those three throw `{:reopen? true}`, which sends nothing anyway. So one seed can catch a send after the close.

The area counted steps taken and warned that a step may miss its window. For these two it does miss.

## 3. Reasoning where it isn't a plain confirmed

### 2.8 `pull-no-send-after-close-from-blocked-buffer-state-test`: milder, fold
- **Harm is understated.** With both `@running?` reads gone, the call after the close is a **lit** 900-point frame, not a `[]`. That is light after Stop on any driver whose closed session still takes a frame.
- **The coverage isn't there.** The walk stays green at its default seeds, and about one nightly seed can reach it. The invariants check the model, not the code.
- **The conditions are as rare as the area says**: a `:buffer-state` that blocks over a second breaks the contract. One rare condition with light is **fold** in the skill's table, not cut.
- **Do:** make it a row of § 2.11's after-Stop table: a `:buffer-state` held until the session is closed, which then returns, and no send after the `:close`. That row needs the harness's `:hold-until` and `:thread`, and a short `STOP_JOIN_MS`, which also saves most of its 1.26 s.

### 2.3 The four reopen and `:on-error` tests: confirmed, with corrections
- `…-leaves-the-close-to-the-stop-test`: the area is right that nothing else pins it. A dead device could cause both the hung send and the slow close, so I count those as one uncommon condition, not two. It still needs the throw late in the join. The harm is that `stop-all!` returns while a dead session's close still runs, which matters only at Quit. That is minor, so it is a cut. The mistake was made once (`4f95ac73`) and a review caught it (`6c8386e8`), so whoever does § 2.12 item 2 should know no test will catch it.
- `a-slow-on-error-…`: "walk `:slow-on-error`, checked as C-3" doesn't hold at the default seeds, and about two nightly seeds reach it. The harm is a `[]` to a closed session, so the cut stands on rarity and harm, not coverage.
- `a-reopen-throw-takes-…`: without the guard the window is the few instructions up to `drop-session!`, and the owner accepted the same race as FV6.
- **Helpers:** `stop-test-park!` and `:stopped-at` can go. `stop-test-closed?`, `:hold-until` and `:thread` stay for the § 2.8 row.

### 2.2 The thumbnail tests: confirmed, with a correction
- `old-return-…`: `start-engine!` is the only src route to `se/start!`, and it builds a new engine each time. The only assertion that needs the tokens reads the old engine's slot, which nothing shows once the engine leaves the registry.
- `a-stopped-run-s-late-…`: the block that stays starts from the error the dropped second block leaves behind. It needs its own failed send, about 3 lines, or it fails on its first assertion.
- Inv 5 covers the late error, but at the default seeds not a late return that clears the new run's error. That is a wrong label until the new run's next send, so the drop is still right.

### 2.6 The late dark frame and the second stop: confirmed
- Neither has any coverage in code; `NoLateDarkAfterClose` and `StopAgain` are model only. Both cuts rest on rarity and harm.
- **Late dark frame:** two rare conditions, a `[]` and not light, and no driver in the repo has `:ready?`. The owner accepted FV4, the same harm on the ordinary tail.
- **Second stop:** I looked for a likelier second stopper. `drain!` waits up to 2 s for the lifecycle thread, longer than the 1 s join. A second `drain!` goes straight to stopping, but only the shutdown hook makes one during Quit. The deadline that `stop-all!` joins to is its own local, so moving the atom can't delay the close, and `held?` ends the tail once the session is gone.

### 2.7 A provider that throws: confirmed, now high
`create-projector-frame-provider` is the only provider in src, its catch takes every Throwable, and no add-on can supply one. Both ways of breaking the loop's catch turn a test that stays red.

### 2.9 `se/start!` throws: confirmed, both halves
With the src lines gone, the lifecycle, engine, stop, thumbnail and walk tests pass, except the test being cut. `retire-run!` and `output-errors/message` have other users. Still to do when it lands: the TLC run, the 200-seed walk, and the clause about a throwing `start!` in the `RegisterAndStart` row.

### 2.10 A thread not yet started: confirmed, and stronger than claimed
The bug was seen in CI, but **this test can no longer fail for it**. Its engine was never started, so `:running?` is false, and "The streaming thread ended" now needs a running engine. Inv 9 does catch it, at three default seeds.

### 2.11 Folds and shrinks
- **After-Stop throws:** the first-send row can go, as the area says: seed 1 catches it. I'd still keep it and the `:ready?` row, at a line or two each: this is about light, and the walk has no device-paced driver. The rows need different drivers, so I put the saving at about 14 lines.
- **Host lookup:** a join that ignores its deadline turns `stop-does-not-wait-for-a-blocking-open-test` red too, and `a-name-that-is-not-found-leaves-no-socket-test` pins the lookup inside `:open`.
- **`busy-open-…`:** the dropped "an error that isn't busy" block is the only check that `:busy?` clears on another error. The harm is nil today: I found no view, sub or handler that reads the status's `:busy?`, and the message is right either way.
- **`only-a-return-…`:** the dropped block holds the only check that a tick the driver isn't ready for doesn't ask the frame provider. `device-paced-driver-skips-a-tick-test` doesn't check that. An unready device is ordinary for such a driver, so move that assertion there.

## 4. § 2.12, my view only
1. **Run and session tokens:** reasonable. An engine has one run in src, and revoking already empties the slot. Keep the walk's inv 5, and give the thumbnail another repaint key first.
2. **`mark-dead!`:** possible; taking the session in `drop-session!` broke only the test being cut. Keep the `@running?` read and the CAS: after § 2.3 no test notices if the read goes.
3. **The lock on `:stop-deadline`:** little gain for a change to C-13's text. I'd leave it.
4. **`join-until`'s short park:** fine if it rounds up. `stop-gives-up-at-its-deadline-not-before-test` must survive the stuck-send fold, since it guards against rounding down.

**A gap to note, not a cut:** removing `send-provided!`'s `@running?` read alone turns nothing red. § 2.8's "serves every stop" is true of the code, but no test shows it for a push driver.

## 5. What survives

| | Area's claim | Survives |
|---|---|---|
| cut both | 1 test, 15 lines, about 13 src lines | the same |
| cut test | 13 tests, 272 lines | 12 tests, about 249 lines |
| fold (including § 2.8) | 14 tests, 87 lines | 15 tests, about 93 lines |
| shrink | 3 tests, about 63 lines | 3 tests, about 59 lines |
| **total** | **about 437 test lines, 13 src** | **about 416 test lines, 13 src** |

By test: 30 confirmed, 1 milder, 0 refuted. The seconds are nearly unchanged from the area's figures.
