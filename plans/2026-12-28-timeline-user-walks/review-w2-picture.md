# Review: wave 2, the editor's preview (P1) and the `preview.clj` refactor

Commit read: `079e75225`, 2026-12-30. Paths are under `src/laser_show/`. Lens: the cost and the truth of the picture, and the quality-review skill on this part. No blocker.

## Findings

**1. should-fix (can go with P2). A show that plays but draws nothing says "Nothing playing".** `views/components/preview.clj:201`: `:playing?` is "has the preview any points", not "does a cue play", though `empty-message`'s docstring (`:167`) says "while no cue plays". *Ran:* First Light with every track muted, in the tick (`(count (:cues pic))` is 1): the editor's Master pane says "Nothing playing".
- Why it matters: the main Preview has the same fault, but in the editor it is met often: a gap between clips, the dark beats before First Light's drops, a muted or soloed-out track. The playhead runs while every pane says nothing plays, so the user looks at Play instead of the mute.
- Fix: in `draw-pane!`, `:playing? (some? (seq cues))`, and in `empty-message` words for no points with no target, P2's "Nothing here" (today they would be "Nothing aimed at Master"). This changes the main Preview's words too. Test: a row for the words in `preview-test/empty-message-test`, and one check in `ui-test.preview-test` that a playing show with its track muted says them.

**2. nit. One pane that throws freezes the panes after it.** `views/components/editor_preview.clj:16`: one painter draws all panes, so a throw in pane 1 leaves 2 and 3 on their last picture, with one log line. *Ran:* a laser whose `:fit` is nil makes `cell-points` throw. *Read:* `fit-guard/settings` never gives that, and I found no way to reach a throw from a saved show. The plan's "Left" says the same. P2 draws moments that can fail ("Can't draw this moment"), so give each pane its own catch there.

**3. nit (check 2, a copy). `preview/stale?` (`preview.clj:188`) is `clock-view/fresh-tick`'s rule written again,** now public and with a second caller. `(and snapshot (nil? (clock-view/fresh-tick snapshot)))` keeps the rule in one place.

## What I checked and found sound

**Cost on the FX thread.** *Ran* (the third run; the first failed and the second shared the machine, see the end), begun with no other JVM and a load average of 4.9: First Light, 900 ticks from beat 60, about 290 points, the picture and its panes onto real canvases, headless with software rendering. Another agent's JVM started for the last 23 s of 55.

| Lasers | Panes | p50 ms | p95 | p99 | max | Garbage a draw |
|---|---|---|---|---|---|---|
| 1 | 4 groups | 0.06 | 0.11 | 0.15 | 1.7 | 24 KB |
| 4 | 4 groups | 0.04 | 0.09 | 0.11 | 0.8 | 25 KB |
| 4 | 6 laser panes | 0.10 | 0.18 | 0.23 | 0.4 | 90 KB |
| 50 | 6 laser panes | 0.16 | 0.29 | 0.38 | 0.7 | 217 KB |
| 200 | 4 groups | 0.09 | 0.17 | 0.24 | 1.0 | 88 KB |
| 200 | 6 laser panes | 0.38 | 0.73 | 0.85 | 1.4 | 578 KB |

At 30 draws a second the worst row is about 11 ms of each second at p50, and 17 MB of garbage. The plan's "Cost unverified" can be closed for P1's FX-thread work. Not measured: the render thread painting the canvases, a real GPU, and P2's `still`.

- **When it draws** (*read*): hiding the panel or the detail panel removes the canvases and their timer after the slide. With the editor closed the timer runs but draws nothing (`clock_view.clj:143`, `showing?`). A minimised window still counts as showing, so it goes on, as the main Preview does.
- **The show clock and the engines** (*read*): `picture` makes its own delays from the tick's `:cues` and `:routing`. It never forces the tick's `:composed`, `:pictures` or `:preview`, so no engine can wait on it, and nothing it makes is put in the snapshot. Frames are shared with the tick but only read. Using the tick's `:preview` when one show plays alone would save little and bring back a shared lock: leave it.
- **The main Preview** (*ran*): the old and new `redraw-cell!` side by side, First Light on 4 lasers, 128 ticks × 5 panes at 200 px. No pane with a picture differs by a pixel, and the words are the same. The 208 panes with a message differ only in where and how big the words are, which `78998f4b5` meant. *Read:* pane sizes, ids, the picker and `:user-data` are as before.
- **Which cues** (*read*): only `(shows/play-key show-id)` is kept, so grid cues and other shows stay out; a chased show has the same key. Solo, mute and the auditioned take are already in the tick's frames (`show_clock.clj:103`).
- **New, Open, undo** (*read*): nothing is kept but each canvas's last picture. The next tick has the new state's cues; a show that is gone gets the "no longer in the library" view, without panes.
- **Structure:** the pieces taken out of `preview-cell` each have two callers and no option only one uses, but `pane-label`'s click. No file passes 1,000 lines, no `or` default was added, `services/editor_picture.clj` keeps the view off the frame service, and the new tests each check something no other does.

## Outside this branch

- **`walks.py quiet` doesn't see the benchmark in `~/bench/linux-priority`.** Its list (`TIMED`, `.agents/skills/ui-walk/walks.py:17`) has other names, and it doesn't look at `~/bench/machine.lock`. It said quiet twice while run `idn-4-app-2` was going.
- **So two of my JVMs ran beside that run,** about 05:21:05 to 05:21:35 and 05:23:50 to 05:24:20. Its owner should take `idn-4-app-2` again. The table above is from a third run, begun once `machine.lock` was free.

The probe is `/tmp/w2-picture/probe.clj`. No test namespace was run.

**Verdict: LAND.** Finding 1 can follow with P2.
