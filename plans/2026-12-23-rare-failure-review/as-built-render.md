# As built: the render lane

Branch `rare-failure-review/render`, from `81e91e9e`. 17 commits before this note. Tests +298 / −1,237 lines, src +69 / −89 (`git diff --shortstat`). About 80 of the added test lines are the rig-shows and walk re-keys, not new checks.

**Two tests in the domain lane's files are red on this branch until their cut lands:** `grid-handlers-test/save-cue-to-project-test` and `timeline-handlers-test/reconcile-chase-sources-test`. Exact text under Requests.

## Per finding

| Finding | Commit | Result |
|---|---|---|
| 05 F2, F3 | `a6d238c6` | done. Five tests and two branches out; three `stamp` rows and one `the-first-pass-opens-test` row in |
| 05 F4 | `133335f3` | done, the forced disk folded into `write-project-says-why-test` (verify-5) |
| 05 F5 | `c34a753f` | done, both src expressions |
| 05 F6 | `57f4f4d4` | done. The clamp stays, its test goes |
| 05 F8 | `6bebaa11` | done |
| 05 F10 | `67f6fc80` | done, but the rig part (events lane). A zip with `content.edn` twice is still refused: run by hand, "it is 7 bytes, its zip says 6" and, for equal lengths, the CRC |
| 06 R1 | `89b837d0`, `ebd21695`, `c0cd2c9b` | done, see below |
| 06 R2 | `048d3988` | done, with verify-5's case. Both tables stay |
| 06 R3 | `8d6b5af0` | half was gone: wave 4 replaced `infinite-colours-fail-as-they-did-test` with a test of the new behaviour, which stays. Decimate is a row with its own 100-point circle |
| 06 R4 | `9d9f3f7e` | done |
| 06 R5 | `f0edf80d` | done, tests only |
| 06 R6 | `6b717f6c` | done, with `forget-run-errors!` |
| 06 R7 | `9d9f3f7e`, `87a3cdfe`, `688686ad` | done, all six |
| 06 R8 | `9d9f3f7e`, `87a3cdfe` | done, all three |
| 04 F11 | `d9edebeb` | rows only (D7) |

No finding was left because of wave 4. No safety-stage file or test changed.

## 06 R1

- `check-cells!` refuses `cue-chains/timeline-cue?`, so an inferred timeline (items with a start, no `:editor-type`) too: "content.edn at [:chains :cue-chains #uuid …] is a timeline, in cell A1: timeline shows live in the Shows tab". No cell is named for one placed nowhere. Save reads its file back through the same check, so a timeline in the grid would also stop a save. I looked for a way in from the UI and found none: paste, cue files and list pastes all strip or refuse timing.
- Src gone: the grid half of `playable-shows`, the chase test in `press-cue`, `:timecode` in `unplayable` with its lint row, the notice in `save-cue`, the grid half of the chase versions. Paste's and `cell_file`'s refusals stay.
- **Under `views/`:** `views/components/vibe_picker.clj`: `blocked-text` had one word left, so it is gone and the label says "audience".
- `cue-domains` still lists the grid for normalizing and loop fitting: not in R1's list, so left. It is dead for the same reason.
- The rig-shows fixture `timeline.edn` held four timelines in the grid, which no report names. They moved to the show library under the same ids. `golden.edn`: only the four keys changed, every digest is as it was, so this is also the contact-sheet check that nothing draws otherwise. The fourth, "A plain cue with tracks", had no `:editor-type`; it is now "One track, three clips" with one.

**The transport walk's re-key first weakened it.** With the grid follower simply made a show, the walk stayed green at its default seeds with the `:restart` check out of `install-chase` (the light case), and found it at 12 of 163 seeds. The old walk found it at 12 of 43. Two causes:
1. A timecode show may not overlap another, so the follower's window moved from 3,604 s to 3,608 s.
2. `:timeline/stop` does nothing to a chased show, so "let go of everything" (`:quiet`) let go of no follower. It now presses the show twice, as an operator would.

With both, the default seeds go red at two of three, as before, and 22 of 43 seeds find it. The two mutations of an end's position ids are red at all three.

The vibe walk's `[3 1]` is an empty cue now. It is still red at its default seeds with a watchdog report that names no press, and with holds timed by the wall clock.

## Red runs

Each guard was broken in a REPL, one at a time, and the row that stays was watched to fail.

| Row | Broken |
|---|---|
| `stamp-examples-test` | no pass floor for a closing pass; none for the open one; no cap under a closed pass's end |
| `the-first-pass-opens-test`, `a-stop-closes-the-open-pass-test` | no first-pass seek rule; no brace end at a Stop |
| `capture-takes-what-came-after-the-last-tick-test` | the mark past what the take holds |
| `write-project-says-why-test` | a failed force swallowed; no read-back check |
| `bad-numbers-read-as-missing-test` | no finite read; no range check |
| `chain-without-errors-is-unchanged-test` | the fallback keeps a stage only when its point count is unchanged |
| `chase-reports-respect-explicit-stop-test` (new case) | `:allowed?` always true; no restart id |
| `end-requires-a-current-run-…` | no position ids; no run |
| `chase-transition-requires-…` | no restart check; no owner check |
| `checked-project-files-test` | before the fix: all three timelines accepted |
| `a-stopped-show-stays-stopped-…` | `toggle-chase` never re-arms; the clock ignores `:chase-stopped`. "New and Open let go of it" was moved as it was and not broken |

## Tests run

- 48 unit namespaces in one run of the real runner: 1,048 tests, 4 failures and 1 error. Four of the five are the two domain-lane tests above; the fifth was a docstring over three lines, fixed in `c0cd2c9b`, after which `comments-test` and `persistent-test` are green (68 tests).
- About 100 more namespaces that mention timelines, in a REPL: green, except `routing-contract-test`, which only failed from how I had loaded the code and passes in the runner.
- `ui-test.vibes-test`: 14 tests, green. The reflection check passes. kondo is clean on `src test scripts`.
- `show-clock-test` and a few others ran whole in the REPL, so their `^:timing` tests ran too. Nothing here rests on a timing.

## Requests for other lanes

**domain**, `test/laser_show/events/grid_handlers_test.clj`, `save-cue-to-project-test`: delete the whole block `(testing "a timeline cue isn't saved as a cue file: it couldn't load back" …)`, six lines.

**domain**, `test/laser_show/events/timeline_handlers_test.clj`, `reconcile-chase-sources-test`:
1. Delete the block `(testing "a grid cue that follows is versioned by its cue key" …)`, three lines.
2. In the next block, delete the line `(tg/with-cue [5 5] follower)`, change its label to `"a new document: its followers start at 0, the counter at the new one's"`, and the expected value to `{:next 1 :cells {(k u0) 0 (k u1) 0}}`.

## Left for the integrator

- The 200-seed sweeps of `TRANSPORT_FUZZ` and `VIBE_FUZZ`: both walks' worlds changed. I ran 43 seeds of the transport walk only with a guard broken, and the default seeds without.
- `RECORD_FUZZ` at 200 as well: after 05 F2, only seed 34 there holds that `stamp-new` keeps `:pass-floor`.
