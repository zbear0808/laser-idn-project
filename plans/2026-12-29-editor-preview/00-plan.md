# A picture inside the timeline editor

**Status:** Built, not merged (P1 and P2 2026-12-30); P2 waits for its timing check   **Last verified against:** 474be065c
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #2; 2026-12-03-ux-review TS-6

**The owner decided (2026-12-29):** D1 to D3 are ★.

Tier 1: a view, a side panel and a render that is never sent. No saved show, wire format or safety code changes. P1 and P2 are built (§ As built). **Next is** the integrator's: time P2's still, alone on the machine, before it lands. Paths are under `src/laser_show/`; `timeline_editor.clj` is in `views/components/visual_editors/`.

**Now.** The editor is a 1280 × 760 window (`views/dialogs/timeline_cue_editor.clj:61`) over the main window, whose Preview sits at the right (`views/root.clj:93`). Its body has a toolbar, browser, lanes and detail panel, and no picture (`timeline_editor.clj:358-365`, `:448-485`). Walkers shrank it, dragged it off the screen or closed it to see anything. A stopped show draws nothing anywhere: the clock renders only while playing (`services/show_clock.clj:281`), so even a clear view of the Preview shows a moment only by playing it, to the lasers if Stream is on.

**An earlier design** (the audition plan, P3) was retired unanswered on 2026-12-18 (`fd2cefaaf`). This one is much smaller, because two parts have been built since: side panels (`views/components/side_panel.clj`) and browser items drawn on screen only (`services/audition.clj:132`).

## P1. See the show while it plays (small)
- **The panel.** `:timeline/preview` (**NEW**) in `specs` (`state/panels.clj:15`): 300 px, min 180, shown by default, `:inside :timeline/detail`. In `places` (`:37`) it is the editor's `:right`. `detail-panel` (`timeline_editor.clj:358`) puts it right of the effects, where two 320 px effect cards still fit. Drag, hide, size and the toolbar button come with `side-panel` and `panel-buttons`.
- **The key: Ctrl+Alt+V**, Live's Video Window key (from memory, not checked). Ctrl+Alt+B stays the browser's. Add it to `key-slot` (`panels.clj:51`), `slot-keys` and `on-key` (`views/components/panel_buttons.clj:15`, `:63`). The canvas must let it go: its Paste (`timeline/canvas_input.clj:524`) doesn't check Alt.
- **The panes.** `views/components/editor_preview.clj` (**NEW**; `preview.clj` is the main window's, with its picker and ids). It uses the main Preview's layout and targets (`subs/preview-grid-layout`, `preview-cell-config`), `canvas-side` and `draw-preview`, without the picker. One painter for all panes, at most 30 times a second (`clock-view/ext-clock-redraw`), so the show's data is built once per draw.
- **The data.** `services/editor_picture.clj` (**NEW**; views may not require `offline-render`, `.clj-kondo/config.edn:178`): `picture [state snapshot show-id]`. It keeps only this show's entry of the tick's `:cues` and gives it to `frame-service/preview-data` and `laser-frames` (`services/frame_service.clj:608-619`). Other cues that play stay out.
- Empty panes use `preview/empty-message` (`:123`), so the words `2026-12-29-master-in-sight` adds there show here too.

## P2. See the moment while it's stopped (medium)
- `offline-render/still [state k beat inputs play-opts]` (**NEW**, beside `play!`): the tick you'd get by pressing Play at that beat. It takes one paused `show-time/step` from `:start-beat`, not every step from bar 1 as `play!` does. It honours the editor's soloed tracks and auditioned take, drops any recording session, and reports no errors to the live status (`output-errors/without-reports`).
- `picture` uses it when the tick has no entry for this show. It draws again only when app state or a fader changed. It never enters the snapshot, so no engine can send it.
- **Which moment:** the cursor, unless it is outside every selected clip; then the middle of the first one. Adding a clip selects it and moves the cursor to its end (`events/handlers/timeline.clj:419`), and a click on a clip's title doesn't move the cursor, so the cursor alone would often show black.

| Selected clips (beats) | Cursor | Picture at | Caption |
|---|---|---|---|
| none | 64 | 64 | "17.1.1 · not sent" |
| 0–4, just added | 4 | 2 | "1.3.1 · not sent" |
| 0–4 and 8–12 | 9 | 9 | "3.2.1 · not sent" |
| any | any, show playing | the live tick | "Playing" |
| none | 300, past the end | the show's end | "Nothing here" in the panes |

- A moment that can't be drawn (a bad saved number) says "Can't draw this moment"; the painter goes on. Movement on the Effects grid stands at its start in a still.
- **Cost, unverified.** It runs on the FX thread, never the clock's. Before landing, alone on the machine: First Light and a 200-clip show, dragging a slider. Over 8 ms at p95, `still` moves to a low-priority worker, as the browser's thumbnails do.

**State.** The panel's size and hidden flag go in `[:config :window :panels]` with the others: this computer's settings, never undone. The last picture is kept on the canvas node. New, Open and undo need nothing: the next draw reads the state they leave. No new events.

**Tests** (existing ones get rows first)
- P1: `panels-test/key-slot-test`, a row for Ctrl+Alt+V. `resizable-panels-test/shortcuts-test`, the key with the lanes focused, and nothing pasted. `timeline-toolbar-test`'s `inspector-toggle-right` reads the new last button. **NEW** `editor-picture-test/only-this-show-test`: a grid cue in the same tick stays out. **NEW** `ui-test.timeline-editor-test/preview-pane-draws-the-show-test`: Play lights pane 0; hiding the panel removes its canvases.
- P2: **NEW** `offline-render-test/still-is-the-played-moment-test`: over First Light, `still` equals `cue-ticks` at the same beats. **NEW** `editor-picture-test/moment-test`: the table. The UI test gets a stopped case: moving the cursor changes the picture and `[:playback]` doesn't change. `open-sweep-test` also calls `picture` on each bad number.
- Run too: `compact-editors-test` (cards in a narrower row) and `child-context-retention-test`.
- README `:76` and `:195`, and `docs/images/timeline-editor.png`.

**Walk again:** E1 and E4 (`.agents/skills/ui-walk/jobs/timeline/`). Inputs spent moving, shrinking or closing the editor to see: 0. Totals drop only a little (E1 took 68, E4 37); the gain is that E1 sees each part as it builds it, which its notes should say.

**Out of scope:** why the picture is black with the Master at zero (`2026-12-29-master-in-sight`); showing E-STOP and BLACKOUT here (`2026-12-29-escape-blackout`); playing a stopped show on screen only; pictures in the cue and effect editors; a pane picker in the editor.

## Questions
- **D1. Where does the picture go?** Blocks P1. ★ Bottom right, beside the effects: that space is often empty and the tracks keep their full width, but hiding the bottom panel hides it. Or right of the tracks: always there, but about 300 px less timeline.
- **D2. One picture or several?** Blocks P1. ★ The same panes as the main Preview (Master, Left, Right and Center at first), as Left and Right lie on top of each other in one picture. Each is about 130 px until you widen the panel. Or one large picture of everything, with left and right mixed.
- **D3. May a stopped show draw its moment in the editor, without sending it?** Blocks P2. ★ Yes, a still that follows the cursor or the selected clip: you see a look without lighting the room. Or no: the panes stay empty until you press Space, and P2 goes.

Reply "all ★", or name the ones you'd change.

## As built

**P1, 2026-12-30,** branch `timeline-fewer-clicks/picture`, not merged.

| Commit | What |
|---|---|
| `e54d8abef` | `views/components/preview.clj`: `pane-layout`, `pane`, `framed-pane`, `pane-label`, `pane-grid`, `draw-pane!` and `stale?` taken out of the main Preview's cell. No change to what it shows |
| `78998f4b5` | What an empty pane says fits the pane |
| `be681bc58` | The panel, its button and key, `services/editor_picture.clj`, `views/components/editor_preview.clj`, the tests |
| `205f7a769` | README: the key, a sentence on the preview, `docs/images/timeline-editor.png` (First Light playing, taken headless) |

**Differs from the plan**
- **`picture` is `[snapshot show-id]`,** without `state`: P1 reads nothing from it. P2 adds the argument with its first use. It gives `{:cues :preview}`, as the "Master is at 0 %" words need the show's own cues.
- **The empty pane's words** didn't fit: "Nothing aimed at Left" lost both ends in a 117 px pane. They are measured, centred and made smaller (9 px at least). The main Preview's small panes get this too.
- **Panes are 117 px,** not about 130: the panel's height (300 px) limits them, so a wider panel alone doesn't enlarge them; a taller detail panel does.
- **The panel's limits:** at most 900 px, and it leaves the effects 320 px, one card. At 960 × 560 one whole card shows beside it.
- **The key** was swallowed as written: with the slot known but Paste unchanged, `shortcuts-test` still failed.
- **Focus:** nothing in the panel takes the keyboard or opens a popup, so `dark-controls-test` has no new row.

**Tests.** Red first, as the commits say. Last runs, warm JVM, all green: `ui-test.timeline-editor-test` (55), `ui-test.preview-test`, `timeline-toolbar-test`, `compact-editors-test` and `resizable-panels-test` (32), `canvas-input-test` (34). Before the last edit to the UI test, also green: `ui-test.dark-controls-test`, `rig-card-test`, `child-context-retention-test`, `settings-file-test`, `ui-handlers-test`, `panels-test`, `editor-picture-test`. `comments-test` in a fresh JVM, the reflection check, and kondo on `src test`. The full suites haven't run.

**A flake, not from this change as far as the runs show.** `ui-test.timeline-editor-test` failed in 2 of 8 whole runs with the change, each time one test waiting after a double-click on a browser item (`text-clip-edit-test`, `hidden-bank-preview-follows-the-gesture-source-test`), and in 2 of 8 with `src/` as before it (the second of those again, and `a-track-rename-takes-the-focus-and-commits-on-blur-test`). Other JVMs were busy in some runs. The cause wasn't looked for.

**Left**
- **Cost unverified:** the FX thread joins the show's frames again up to 30 times a second while it plays, beside the main Preview's own. Time it with P2's check.
- **A laser's pane whose composition throws** stops the panes after it from drawing (one painter draws them all; the main Preview has one each). Nothing is known to throw there.
- Walk E1 and E4 again.

**P2, 2026-12-30, `e286b80d0` on `timeline-panel/picture-loop`.**

| Where | What |
|---|---|
| `services/offline_render.clj` | **NEW** `still`: one paused step at the beat, no recording session, nothing reported, its lasers' frames neither when a pane reads them later |
| `services/editor_picture.clj` | `picture [state snapshot show-id was]`: the tick's show, else the still; **NEW** `moment`, the beat it stands at |
| `views/components/editor_preview.clj` | the caption, `#editor-preview-caption`, under the panes; a catch for each pane |
| `views/components/preview.clj` | `draw-pane!` takes a picture's `:message`; `stale?` is `fresh-tick`'s rule (finding 3 of `review-w2-picture.md`) |

**Differs from the plan**
- **The loop doesn't move a still.** Play at bar 20 with Loop on bars 9 to 12 jumps into the loop, so the tick Play would give there is bar 9's picture. The still shows bar 20's, the cursor's.
- **`picture` has a fourth argument,** the last picture, which it gives back while app state is the same object and no fader has moved. The view keeps it on the panes' node.
- **A paused show's caption is "Paused",** and a stalled clock's is empty: neither plays. A show that BLACKOUT or Stop holds has no entry in the tick, so it shows its cursor, "not sent".
- **"Can't draw this moment"** comes from numbers that throw as the live render does (a shape's point count or colour that is text). `open-sweep-test` holds that `picture` itself never throws.
- **The panes are about 9 px smaller,** for the caption.
- **Not changed:** the `.ild` export and the contact sheet of a show take the editor's auditioned take, as before, but not its soloed tracks in what is drawn, though the replay index does. `still` takes both.

**Tests.** Red over P1's `src/`: `preview-pane-draws-the-show-test`, no caption or picture while stopped. Green, each in a fresh JVM: `editor-picture-test` (**NEW** `moment-test` with the table, one for redrawing, one for a still that throws), `offline-render-test` (**NEW** `still-is-the-played-moment-test`: First Light at seven beats, its loop, its end, a soloed track, the error status), `open-sweep-test`, `child-context-retention-test`, `comments-test`; headless UI: `timeline-editor-test`, `preview-test`, `compact-editors-test`, `resizable-panels-test` (76). Looked at too: First Light stopped at beat 80, and with a clip selected away from the cursor. The full suites haven't run.

**Left**
- **The still's cost is unmeasured** (the brief): First Light and a 200-clip show, dragging a slider. It runs on the FX thread at most 30 times a second, once for each change of app state, whatever changed. Over 8 ms at p95, it moves to a worker.
- `docs/images/timeline-editor.png` is P1's, without the caption.
- Walk E1 and E4 again.

**Master:** nothing had come in since `76e31d712` when P2 was done, so nothing changed for it.

**P2's timing** (2026-12-30, the integrator; `332915ed5`; Linux, 8 cores, no other JVM, load 0.8 before it; headless, so software drawing). `redraw-panes!` on the FX thread while a stopped show's clip had a setting changed every 16 ms, after a warm-up of the same length, four panes:

| Show, cursor at bar 27 | p50 | p95 | p99 | max |
|---|---|---|---|---|
| First Light (86 clips) | 1.1 ms | 2.5 ms | 3.1 ms | 3.2 ms |
| 220 clips, 9 of them at the cursor | 1.4 ms | 3.1 ms | 3.9 ms | 5.2 ms |

Under the 8 ms at p95, so `still` stays on the FX thread.

**After wave 3's reviews, 2026-12-30, `763104e75` on `timeline-panel/picture-loop`.**
- **The still follows a drag in a visual editor** (review-w3-rest 1). It draws `live-edits/render-state` of app state and the live edits, and both are in what it compares with the last picture. It leaves the clock's own `tick-state` alone. Red first: a Scale dragged to 0.25 and 0.5 drew full width both times. **NEW** `editor-picture-test/a-still-follows-a-drag-test`.
- **What it adds to a draw:** with no drag, one read of the live edits and one identity check at every draw, and nothing to what is drawn. During a drag, each new position is a new still, up to 30 a second, where there was none before; each runs the drag's newest events (one a value or point moved) through the event handlers' inner pipeline first. *Unverified*: the timing above changed a setting in app state, so it holds the still but not that pipeline.
- **A drag left still past its press's deadline** keeps its last picture until app state or the edits change, as the clock's own memo does.
- `moment` reads the editor's view through `editor-defaults/view` (review-w3-structure 6).
- Left as it is, by the answered table: a cursor at a clip's very end shows the clip's middle (rest 4).

**Timed again with a drag** (2026-12-30, the integrator; `07d9293e7`; same machine, no other JVM, load 1.5 before it). A Rotation's angle put live every 16 ms, so every draw is a new still and first runs the drag's event through the handlers' pipeline:

| Show, cursor at bar 27 | p50 | p95 | p99 | max |
|---|---|---|---|---|
| First Light, dragging | 2.8 ms | 7.0 ms | 10.6 ms | 14.2 ms |
| 220 clips, dragging | 3.6 ms | 8.3 ms | 13.7 ms | 22.6 ms |
| 220 clips, no drag | 1.4 ms | 2.3 ms | 2.9 ms | 3.1 ms |

The 220-clip drag is just over the plan's 8 ms at p95. It stays on the FX thread all the same: it is the worst case, at most 30 times a second, only while the show is stopped, and no laser waits on it. If a drag ever feels rough in a big show, this is the first place to look; the pipeline is about two thirds of it.
