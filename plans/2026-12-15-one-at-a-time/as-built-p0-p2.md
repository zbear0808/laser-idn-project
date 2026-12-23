# One at a time P0–P2: as built

**Branch:** `one-at-a-time/build` (worktree `laser-idn-worktrees/one-at-a-time-build`), from origin/master `853fac6b`. Not merged, not pushed.

## Commits

| Phase | Commit | Subject |
|---|---|---|
| plan | `d0e287a2` | refresh the plan's citations to 853fac6b; the start path still fits |
| P0 | `d6904671` | pin today's layering in a plain column, by click, key, MIDI and OSC |
| P1 | `2ecc39a9` | cue-timing: `let-go`; `activate-cue` and `let-go-all` call it |
| P1 | `2d3b930b` | playback: `press-cue`, `one-at-a-time?` |
| P1 | `673af2d2` | `[:grid :one-at-a-time]`, `:grid/set-one-at-a-time`; saved, undo, Show Lock, Open |
| P1 | `2169dc13` | the handlers call `press-cue`; contract rows O1–O17 |
| P1 | `199bef93` | dark contract with every column on, open sweep, trigger walk I-5, vibe walk |
| P1 | `372c620e` | rig shows and history-test hold the new key; docstrings fit |
| plan | `ad7ee8c2` | P0 and P1 commits in Status and Start here |
| P2 | `73f23565` | the menu item, the header's "1×", its mark and tooltip |
| – | `1560a40f` | deslop |
| plan | `a40c047d` | as-built note; Status |
| fix | `615eca19` | refactor: `state.grid` owns `one-at-a-time?` and `column-cues`; the walk's two scans share `c-column-cues` |
| fix | `f945efd4` | `:grid/set-one-at-a-time` relies on domains' `#{}` (no `fnil`) |
| fix | `a93a894e` | undo label "Set One at a Time" |
| fix | `abdd2e59` | tooltip says its column once; green (`accent-success`) mark; a transparent 2 px border on every header; gallery scene |
| fix | `7141e015` | O10 and O16 can fail; O11b pins the timecode re-arm; O17 deleted |
| plan | (this note's commit) | fix round in the note and Status |

## Red, then green

- `let-go`: cue-timing-test didn't load (no such var), then green.
- `press-cue`: playback-test didn't load. Then the timecode row failed (a column-mate was let go when the pressed cue follows timecode). Green once `press-cue` checks `chases?`.
- `:grid/set-one-at-a-time` and the saved key: 13 failures in grid-handlers-test and document-paths-test, and 6 in persistent-test's `opened-columns-keeps-only-columns-test`. Then green.
- Handlers: one-at-a-time-test had 19 failing assertions in O2, O4–O8, O10, O11, O14 and O16 while the handlers still called `start-cue`. Green on `press-cue`.
- Trigger walk I-5: put the handlers back on `start-cue` and it fails on seed 20261203, shrunk to 2 steps. Green on `press-cue`.
- UI: with the view changes stashed, `one-at-a-time-column-swaps-on-click-test` gave 2 errors (no `#grid-column-one-2`). Green after.

## Tests run (focused, mac-arm), all green at `1560a40f`

- Unit: `one-at-a-time-test` (19 tests: the P0 pin, and O1–O17 with O5 by binding and by pad), `playback-test`, `cue-timing-test`, `grid-handlers-test`, `persistent-test`, `document-paths-test`, `show-lock-test`, `history-handlers-test`, `history-test`, `dark-contract-test` (24 tests, with the new every-column run), `open-sweep-test`, `trigger-walk-test` (default seeds, `:swapped` reached), `engine-fuzz-test` (default seeds), `examples-test`, `rig-shows-test`, `grid-addressing-test`, `subs.routing-test`, `zones-desc-test`, css `colour-literals`/`stylesheets`/`theme`, `comments-test`, `docs-test`, `or-defaults-test`, plus 13 neighbouring namespaces (state grid, history walk, recovery store, menu-file, rig-autosave, effects, vibes engine, show-time, app-startup, recording, subs …).
- UI headless: `grid-test/one-at-a-time-column-swaps-on-click-test`, `zones-test` (8 tests).
- kondo `src test scripts` and `dev`: 0 errors, 0 warnings. Reflection check passed: every file at its baseline.
- UI gallery (`:ui-gallery`): exit 0. `menu-grid-column.png` shows "One at a time" under Combine. The scene was already there, so the gallery didn't change.
- Contact sheets: `debug-output/one-at-a-time-before-a1.png` (853fac6b's cue-timing, playback, grid handler, subs and view) and `-after-a1.png` (branch). Both are the starter rig show's A1, and they are byte-identical (same md5): `let-go` changes no frame.

## Fix round (integrator's review, on `d77bcd01`)

- **Red, then green:** O10 fails with `release-pool`'s `forget-stale` taken out (a ghost `{:hold? false}` intent on B3). O16 fails when a move drops the moved cue's intent. O14 and O15 fail on the old label. The UI test's tooltip wait times out on the old tooltip. O11b pins today's behaviour, so it is green from the start.
- **Focused runs, green at `7141e015`:** one-at-a-time (19 tests), state grid, playback, grid-handlers, history-handlers, show-lock, subs.routing, trigger-walk, dark-contract, engine-fuzz, comments, docs and the css tests. UI: `one-at-a-time-column-swaps-on-click-test` and `zones-test`. kondo `src test scripts` and `dev`: clean.
- **Gallery:** exit 0. The new `menu-grid-column-one-at-a-time.png` shows column 2 (target and tick), column 3 (tick) and column 4 (target). Their labels sit on the same line as the plain columns', and the green underline is clearly apart from the blue target text.
- **Tooltip** (a change to Q5's words): the second line reads "Plays one cue at a time: a press stops the others here", so it no longer names the column a second time.

## Question for the owner

- **Timecode re-arm (O11b, the exception to invariant 1).** In a one-at-a-time column, a Toggle on a chase-stopped timecode cue only re-arms it. It stops no column-mate, and the next clock report lights it beside them. That is today's behaviour, now pinned. Should the re-arm let go of the column-mates, as a start does?

## Deviations, and why

1. **One branch** for P0–P2, as the brief asked. The plan's §10 names a branch per phase.
2. **`let-go-of-held` is deleted, not kept as a caller of `let-go`.** It would only have wrapped a single call, so `activate-cue` calls `let-go` itself.
3. **A press on a cue that follows timecode lets go of nothing.** `start-cue` starts nothing for it, and "the swap happens in the event that starts the pressed cue". A Toggle on a chase-stopped cue (`toggle-chase`'s resume) stops no column-mate either. That matches §9: timecode never stops what a person started.
4. **Files outside §4**, all forced by the new saved key:
   - `resources/default-show/` and `resources/examples/*/project-metadata.edn`, exported again with `laser-show.default-show/export!` and `export-example!`. The round-trip tests fail without the key.
   - `test/laser_show/routing/rig_shows/*.edn`: `:one-at-a-time #{}`.
   - `history-test`, `engine-fuzz-test` (columns 0 and 5 on), `open-sweep-test` (bad values), and `dark-contract-test` (a private dynamic var for the every-column run).
5. **Tooltip:** when on, the Q5 sentence goes on a second line under the target tooltip, so the target text isn't lost.
6. **Header mark:** `grid-column-header-one` colours the header's 2 px bottom border `accent-success` (green). The border is transparent on every header, so the label doesn't move.
7. **O17** was deleted in the fix round: `persistent-test/one-at-a-time-round-trips-test` covers Save, Open and New.
8. **Invariant 4, Open stops nothing:** not a separate row. Open resets the session as it always has (dark contract R16).

## For the integrator

- The full unit, headless UI and dev-mode suites; CI's Linux and Windows jobs.
- Sweeps: `TRIGGER_FUZZ_SEEDS=200 … -n laser-show.events.trigger-walk-test` (now with I-5) and `VIBE_FUZZ_SEEDS=200 … -n laser-show.vibes.engine-fuzz-test`.
- No safety-stage, backend, output or idn file is touched. No output lifecycle change, so the output walk isn't needed.
- After the land: the plan is done (P3 only if Q4 changes), so delete it per planning rule 11.
