# Brief: fixes from wave 3's reviews

The reviews are `review-w3-clips.md`, `review-w3-rest.md` and `review-w3-structure.md` in this folder, at `d60be2e20`. Each finding has its place, its fix and its test there. The rules of `brief-wave3.md` hold (failing test first, focused tests, the JVM lock, keep up with master). Your branch is fast-forwarded to `timeline-panel/integration`: work on top of it.

| Lane | Findings |
|---|---|
| A `clips` | clips 1 (a press's copies share ids across takes), 2 (a whole-number slider saves a decimal, and a value it already had makes an undo step), 4 (look at Custom Color from "Mixed" once, headless with a picture), 5 (two checks that can pass too early); structure 4 (one answer to "which clips have a colour"), 8 (the "and N more" words) |
| B `cards` | structure 3 and clips 3, one fault: keyframes or a modulator switched on and off again leave settings behind, and the effect can't be edited together any more. What is switched off doesn't count as different. Say in the card why, where something still does; structure 5 (name the repeated `clips-to-edit` call) |
| C `picture-loop` | rest 1 (the still follows a drag in a visual editor), 2 (`loop-range` fitted into the show); structure 2 (`bar-beat-sub` moves to `timeline/bars.clj`, floor kept, and the preview and the inspector stop requiring the toolbar), 6, 7, 9 |

The compiled Python file is gone already. Left as it is: rest 4 (the last pose shows the clip's middle), by the answered table.

Rest 1 adds work to each draw of the still: say in the as-built note what it adds, and the integrator times it again.

Add what you did to the As built of the plan it belongs to. Reply with the commits, the tests run, and anything you didn't fix and why.
