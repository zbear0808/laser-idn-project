# Brief: fixes from the wave 1 reviews

The reviews are `review-w1-*.md` in this folder, against `b3c956c0d`. Each finding has its place, its fix and its test there. The rules of `brief-wave1.md` still hold (benchmark, JVM lock, focused tests, failing test first). Your branch is fast-forwarded to `timeline-walk-fixes/integration`: work on top of it.

## Lane A (`keys`): the dark key

1. **A tooltip or a colour palette and Escape** (dark-escape 1 and 2, dark-races 1). One listener on the open windows: a showing tooltip still hides but lets Escape through; a palette's popup keeps it.
2. **Menu buttons that eat Escape** (dark-escape 3), all three.
3. **A picked automation point** (dark-escape 4): the first Escape only drops it.
4. **Holding a key** (dark-races 2, dark-escape 7, dark-light 1): one rule in the scene's filter. Escape, and Space where the canvas claims it, act on the first press; repeats are taken until the release or the focus is lost.
5. **Two quick Escapes with something selected** (dark-races 3, dark-light 3): the second goes dark even if the first clear hasn't run. Not from a repeat.
6. **E-STOP held in the editor when it loses focus** (dark-races 4) clears nothing, as in the main window.
7. **Play in the editor after BLACKOUT, for a show that follows timecode or a CDJ** (dark-light 2): Space, Shift+Space and ▶ bring the light back, as Space in the main window does.
8. **A held show isn't playing** (structure 1): one `live-timing`, used by all of them, `marker-edit` included.
9. **Escape on a browser row that is playing an item, and in the Shows search** (dark-escape 5): the integrator's call is to keep them, because an Escape with something to cancel only cancels. Say so in the README's sentence and the contract.
10. The docstring in `latching.clj` (structure 7), and dark-races 5 if it is as small as it looks.

Leave alone: structure 3 (the Cancel flag), dark-escape 6, dark-light 4 (Record after Stop) and Identify. The integrator tracks them.

## Lane B (`loop`): the rest

1. **Loop start does nothing on a whole-show loop** (rest 1).
2. **Docs:** `docs/VISUAL_EDITORS.md` lines 245 and 309 (rest 2, structure 2).
3. **`comments-test/short-docstrings` is red:** `number-spinner`'s docstring is over three lines. Run that namespace: it is the one unit failure of the full suite.
4. **Three UI tests are red on CI's Linux only** (run 52686333841, full logs in the integration worktree's `test-results/ci/`): `timeline-cell-switch-keeps-detail-height`, `timeline-long-show-reachable`, `timeline-zoom-buttons-change-zoom`. They click the zoom buttons at 1400 px. The two new buttons fill the bar and CI's fonts are wider, so zoom has probably gone into the » menu: confirm that from the failure pictures (`gh run download 52686333841 -n ui-test-results-linux-2`, and `-3`), then make `roomy-editor-width` roomy enough. Look for other tests that sit near that edge.
5. **Tests that repeat** (structure 4 and 5).

Add what you did to the As built of the plan it belongs to, and reply with the commits, the tests run, and anything you didn't fix and why.
