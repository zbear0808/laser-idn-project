# Loop that fits: Loop covers the show, says its bars, and leaves the playhead alone

**Status:** Built, not merged (P1 2026-12-29, P2 2026-12-30)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #6 and "Also found" (⏮, the ruler's end); 2026-12-03-ux-review TS-10, part of TS-11

**The owner decided (2026-12-29):** LF-1 is A. **LF-2 is B: keep the jump back, so P3 is dropped.**

## Start here

P1 is built on `timeline-walk-fixes/loop` (As built, at the end). P2 is built on `timeline-panel/picture-loop` (As built). P3 is dropped. Nothing is left to build; the integrator's sweeps and the walk again are. The saved `:loop {:enabled? :start :duration}` keeps its shape, so there's no contract file. Paths are under `src/laser_show/`; `editor/` is `views/components/visual_editors/timeline/`.

## 1. Current behaviour (read, not run)

- **Loop's first range.** `handle-toggle-loop` (`events/handlers/timeline/region.clj:265`) sends only `:enabled?`. `edit-loop` (`timeline/model.clj:987`) merges it onto `empty-loop` (`:226`), beats 0 to 4. The report says Loop *always* does this: no, only until the show has a loop. Off and on again keeps the range (L2 relied on it).
- **Thrown back.** `update-cue-timing` (`animation/cue_timing.clj:227`) wraps any position at or past the loop's end, even one that never was inside. With bar 1 as the default, that is nearly every playing show.
- **"The selection, or else the whole show" would fail B3.** Adding a clip selects it (`events/handlers/timeline.clj:420`), so B3 pressed Loop with only its last clip selected and would have got that clip alone. Hence the rule in P1.
- **No numbers.** The range shows only in the inspector's TIMELINE section, in beats from 0 (`editor/inspector.clj:421`), hidden while a clip or track is selected.
- **Shows player.** `views/components/now_playing.clj:132` has ⏮ ⏯ ⏹ ⏭ and no loop. It does know the state: "loop" stands in for the time left (`:25`).
- **⏮** sends `:shows/previous`, and `handle-step` (`events/handlers/shows.clj:544`) plays the visible row above. The editor's ⏮, the same icon, is "Back to start" (`editor/toolbar.clj:299`).
- **The ruler at the show's end.** Within 4 px of the end `hit-test` gives `:end` (`timeline/hits.clj:152`). `on-press` sends nothing for it (`editor/canvas_input.clj:121`), and `gesture/finish` returns nil for an `:end` that didn't move. Only with Loop off: a looping show has no end marker (`timeline/layout.clj:847`).

## 2. Phases

### P1. Loop covers the show, and is in the Shows player (small)

**First Loop**, when the show has no usable range (`model/loop-brace`, `model.clj:230`, is nil):

| State | Loop on gives |
|---|---|
| 64-bar show, nothing selected | `{:enabled? true :start 0.0 :duration 256.0}` |
| Three clips over bars 1 to 4, the last one selected (B3) | `{:enabled? true :start 0.0 :duration 16.0}`: a selected clip doesn't count |
| Time selected over bars 9 to 12 | `{:enabled? true :start 32.0 :duration 16.0}` |
| `:loop {:enabled? false :start 32.0 :duration 16.0}`, anything selected | the same range, on |
| `:loop {:enabled? true :start ##NaN :duration 4.0}`, Loop pressed | off, as today; pressed again, the whole show |
| Empty show (shorter than `takes/min-clip-length`, `timeline/takes.clj:234`) | unchanged state, no `:loop` written, so the next press isn't stuck with a saved bar 1 |

- `timeline/model.clj`: **NEW** `whole-loop [show]`, `{:start 0.0 :duration …}` over `effective-length` (`:545`), nil when too short. Both users below need it.
- `region.clj:265`: `handle-toggle-loop` adds `:start` and `:duration` to its `:set-loop` op by the table, using `region/active-time-selection?` (`timeline/region.clj:91`). Ctrl+L with nothing selected already ends here (`:285`).
- `editor/inspector.clj:354`, `:418`: show `whole-loop` when there's no range; the checkbox sends `:timeline/toggle-loop` from `:on-action`, so it follows the same rule as the button.
- `views/components/now_playing.clj`: **NEW** toggle `#now-playing-loop` after ⏭, on when `:loop?` (`subs/shows.clj:176`), sending `:timeline/toggle-loop` with the bar's `:show-id`. It is the show's one loop, the same as the editor's: undoable, saved. Off with the bar's chase tooltip while timecode or a CDJ drives the show.
- Both Loop buttons are disabled for an empty show, with the tooltip "Nothing to loop yet".
- **⏮ (LF-1 ★):** sends the existing `:shows/seek` at beat 0.0 (`shows.clj:520`; it keeps Pause paused), tooltip "Back to start", disabled while stopped, when a show starts from 0 anyway (`:24`). Delete `:shows/previous` and `neighbour`'s backward half (`:533`); nothing else sends it.
- **The ruler's end:** `gesture/finish` returns `{:seek (:original gesture)}` for an unmoved `:end`, as a scrub does. `on-release` already turns `:seek` into `:timeline/seek`. The cursor lands exactly on the end, so a paste there butts up. A drag still sets the length.
- `README.md`: the Shows player's Loop and ⏮, and what Loop first covers.

**Tests** (existing vars first):
- `events.timeline-handlers-test/every-switched-on-loop-stays-inside-its-show-test`: the table's rows; the 2-beat row stays; the empty show expects no `:loop`.
- `views.components.visual-editors.timeline.gesture-test/scrub-and-end-marker-test`: an unmoved `:end` gives `{:seek 6.0}`.
- `events.shows-handlers-test/next-previous-follow-visible-order-test`: drop the `:shows/previous` rows and rename it.
- `views.components.now-playing-test`: **NEW** `loop-and-back-to-start-test` (view description): Loop's event and state, ⏮'s event, disabled while stopped; the chased row goes in `timecode-show-disables-transport-test`.

### P2. The range as bars (small to medium)

One field beside Loop, `#timeline-loop-range`, reads and takes the bars an operator would say: **9–12** is the start of bar 9 to the end of bar 12. Each side is `bar[.beat[.sixteenth]]`, from 1, and the last one named is included.

| Text | Beats | |
|---|---|---|
| `1–64` | [0, 256) | |
| `9-12`, `9 – 12` | [32, 48) | shown as `9–12` |
| `9` | [32, 36) | one bar |
| `9.3–12.2` | [34, 46) | bar 9 beat 3 to the end of bar 12 beat 2 |
| `12–9`, `0–4`, `9.5`, `abc` | none | the old text comes back |

- Invariants: parsing the text of a range on sixteenths gives that range back; a range off the sixteenths shows the nearest and isn't changed unless you type.
- **NEW** pure `timeline/bars.clj`: `range-text [start end]`, `parse-range [text]`. New because the toolbar, inspector, player and canvas all need it and `layout.clj` is at 886 lines. `layout/bar-beat-label` (`layout.clj:592`) can't serve: it drops sixteenths and has no parser.
- Toolbar (`editor/toolbar.clj:410`): a `commit-field` in its own unit next to `:loop`, which tucks right after zoom. It shows the range Loop would turn on, even while off. A commit sends one `:set-loop` op with `:start` and `:duration`, so one Undo; it doesn't switch Loop on.
- Inspector: the same field replaces "Loop start" and "Loop length" (`inspector.clj:421`). It covers a window too narrow for the toolbar's.
- While an end is dragged, the canvas readout shows the range (`readout`, `editor/canvas_input.clj:29`).
- The player says "loop 9–12" when the loop isn't the whole show (`clock-texts`), so a leftover range is no surprise there.
- **Check the width first:** `ui-test.timeline-toolbar-test/timeline-toolbar-fits-the-default-editor-test` holds that nothing tucks at 1280 px, and the bar is already full there. If the field doesn't fit, stop and bring a screenshot; don't loosen the test.

**Tests:** **NEW** `timeline.bars-test/range-text-round-trips-test` (the table and the invariants); the loop rows of `inspector-test` move to the new field; one row each in `canvas-input-test/preview-value-test` and `now-playing-test/clock-texts-test`.

### P3. Dropped (LF-2 is B): a loop behind the playhead lets the show play on

As in Ableton, a show loops when it reaches the loop's end from inside. Set bars 9 to 12 while bar 20 plays, and bar 20 plays on; click bar 9 on the ruler to go back in.

| Before the tick | Loop, show length | After |
|---|---|---|
| 47.9 | [32, 48), 256 | wraps to 32.x |
| 80.0 | [32, 48), 256 | 80.x; at 256 the show ends |
| 48.0 (clicked bar 13) | [32, 48), 256 | 48.x: the way out of a loop |
| 256.0 | [192, 256), 256 | wraps to 192.x: nothing left to play |
| 30.0, show just cut to 16 | [0, 16), 16 | wraps, never dark |

- **Rule** in `update-cue-timing`: past the loop is `before >= end`, and the end is short of the show's length or no length is given. Past it there's no wrap, the show's end applies, and `:wrapped?` is cleared (`replay/pulses-at`, `timeline/replay.clj:225`, reads it).
- **Delete `model/window-beat`** (`model.clj:248`). It wraps the drawn beat a second time, so frames would show bar 9 while the playhead is in bar 20. Callers: `services/frame_service.clj:435`, `:446`, `:527`; `param_readout.clj:18`; `keyframe_timeline.clj:379`. By reading, it already does this to a looping show that follows timecode or a CDJ, whose playhead never wraps; this fixes that too.
- `animation/show_time.clj:222` `recorded-key`: drop its loop check, or a recording past the loop stops at the show's end.
- `start-beat` (`timeline.clj:489`): drop its loop check, or Play with the cursor at the end stops at once.
- `timeline/recording.clj:217`, `:226`: Punch while playing past the brace refuses with Loop on too, since playback no longer comes back.

**Tests:** the table in `cue-timing-test` beside `a-wrap-marks-the-run-test`; `recording-test/pass-boundaries-test`'s "a loop switched on under the playhead" row becomes no jump; `param-readout-test`'s wrap row goes; a frame-service row where a show past its loop draws its own beat; `timeline.transport-walk-test` gains "a loop edit never moves a playhead back unless it crossed the loop's end" (the integrator sweeps 200 seeds). Frame contact sheets before and after. The per-tick cost is *unverified*; quote the scorecard.

## 3. State and events

| Path | Lives in | Written by | Undo, dirty |
|---|---|---|---|
| `[:chains :shows id :loop]` | document, same shape | `:timeline/toggle-loop`, `:timeline/apply-op` `:set-loop` | yes, "Edit Loop" |
| the show's position | show clock runtime | `:shows/seek`, `:timeline/seek` through `request-seek` | no |

No new events or effects; `:shows/previous` goes.

## 4. Out of scope, and alternatives

- **The Loop Selection menu item and its key:** `2026-12-29-time-commands-menu`. **The keyboard after Enter in the range field:** `2026-12-29-editor-keyboard-focus`. **The master at zero:** `2026-12-29-master-in-sight`. The other beat fields (clip and show length) stay TS-11's.
- **A loop that grows with the show** (saved as "all"): every reader of `:loop` would change. As in Ableton, clips added past the loop aren't played until you widen it.
- **Ableton's two fields, start and length:** twice the room in a full toolbar, and two entries where "9-12" is one.
- **Drawing the loop by dragging on the ruler:** a drag there scrubs. Dragging time in a lane, then Loop, does it.

## 5. Walk again

On the second try, before → after (counted from the walks' logs, *estimates*):

| Job | Now | After P1 | After P2 |
|---|---|---|---|
| B1 Busk over a running show | 26 | 21 | 21 |
| B3 A four-bar loop from nothing | 22 | 20 | 20 (the rest is finding 9's) |
| L2 Hold four bars | 13 | 12 | 10 |

L2 set its loop before Play both times. For P3, replay by hand: play past bar 13, then loop bars 9 to 12.

## 6. Questions for the owner

**LF-1. What should ⏮ in the Shows player do?** Today it starts the show above yours in the table. Blocks P1's ⏮ step.
- **A ★ Back to the start of this show, always.** The same as ⏮ in the editor, and it can't put another show on the lasers. You start an earlier show by double-clicking it.
- B. Like a CD player: back to the start, or the show above if you press it in the first 3 seconds. Keeps a "previous" button, but a double press on stage changes the show.
- C. Leave what it does and change its icon. The surprise stays.

**LF-2. You switch on a loop over bars the show has already passed. What happens?** Today the show jumps back into the loop at once, on the beat. Blocks P3.
- **A ★ It plays on, as in Ableton.** Switching on a loop never moves the show; click the ruler to go back. Cost: if you're a beat late to hold a breakdown, Loop alone won't catch it.
- B. Keep the jump. It rescues a late press, and P3 is dropped. After P1 it happens only with a range you chose.

Reply "all ★", or name the ids you'd change.

## As built

**P1, 2026-12-29, `15fdf5d1c` on `timeline-walk-fixes/loop`.** Every row of P1's table holds. The cause was as read: 20 assertions were red first, a 256-beat show's loop coming out as `{:start 0.0 :duration 4.0}`.

What differed:
- **A time selection counts only while the show's editor is open** (`shows/time-selection-at`, the rule solo and audition follow). The selection stays in app state after the editor closes, so the Shows player's Loop would have looped bars nobody can see selected.
- `subs.shows/now-playing` has a new `:loopable?`, so the player needn't work out the show's length.
- The inspector's Loop start and Loop length each send the whole range. Typing one on a show without a range would otherwise have merged onto the old four beats, not the range shown.
- The inspector's Loop checkbox is disabled for an empty show too, and has an id, `#timeline-loop`. The player's ⏮ is `#now-playing-to-start` (was `-prev`).
- `next-previous-follow-visible-order-test` is `next-follows-visible-order-test`.

**Tests, all green:** timeline-handlers, shows-handlers, now-playing, gesture, timeline-editor, inspector, subs.shows, recording, recording-walk and transport-walk (255 tests); headless UI: now-playing, shows-cdj-views, timeline-toolbar and `timeline-end-marker-drawn-in-trims-the-loop` (19 tests).

**Left:** P2. The integrator's 200-seed sweeps of the transport and recording walks, which press Loop. The walk again (§5).

**After wave 1's review, `fa07da2d0`.** Typing a Loop start on a loop that covers the show did nothing (review-w1-rest 1): red for 32 over `[0, 256)`, on and off. It now gives `[32, 256)`. A start with no room left before the show's end keeps the loop's length, so the loop ends at the show's end, as before: the review's fix would have made a loop of the shortest length there. Test: `inspector-test/loop-start-typed-keeps-the-loop-inside-the-show-test`.

**P2, 2026-12-30, `7e5d4f188` on `timeline-panel/picture-loop`.**

What differed:
- **No field in the bar** (the brief). `#timeline-loop-range` replaces Loop start and Loop length in the inspector. `#timeline-overflow-loop-range-field` is among Loop's » items, so it shows only when Loop is tucked, which isn't so at 1280 px. There, with a clip selected, the range is read from Loop's tooltip.
- **Loop's tooltip** (the brief): "Loop bars 9–12 (off)", "(on)", and "Loop bars 9–12: jumps back now" while the show plays at or past the loop's end and Loop is off. A paused show isn't said to jump: it does so only once it plays on. The editor and the Shows player have one button for it, **NEW** `views/components/loop_toggle.clj`, so P1's `:loopable?` is gone from `subs.shows/now-playing`.
- **What Loop would turn on is one function,** **NEW** `shows/loop-range`, for the press, the tooltip and the field. So the field shows the time selected too, which the inspector's old fields didn't.
- **Typed past the show's end,** a range is cut there ("61–70" in 64 bars gives 61–64); one that starts past it is refused.
- **`9.3–9` is shown as `9.3–9.4`:** inside one bar the end is named as finely as the start. Both are read.
- **A fault met on the way:** a range half typed in the open » menu was applied by the Escape that closed the menu, as the box loses the focus. `commit-field` now puts its text back there. Red first: 4.0 for 32.0.

**Tests.** Red over `76e31d712`'s `src/`: 6 assertions in `subs.shows-test`, `now-playing-test`, `canvas-input-test` and `timeline-editor-test`. Green, each in a fresh JVM: `bars-test`, `loop-toggle-test`, those four, `inspector-test`, `timeline-handlers-test`, `commit-field-test`; headless UI: `timeline-toolbar-test`, `dark-controls-test` (rows for both fields), `now-playing-test`. The full suites haven't run.

**Left:** the 200-seed sweeps of the transport and recording walks (P1's), and the walk again (§5).

**Master:** nothing had come in since `76e31d712` when P2 was done, so nothing changed for it.

**After wave 3's reviews, 2026-12-30, `be9420e47` and `65ffa3034` on `timeline-panel/picture-loop`.**
- **What Loop says is what it does** (review-w3-rest 2). `shows/loop-range` gives the range fitted into the show by `model/loop-inside`, the function the edit goes through. Red first: time selected over bars 76–79 or 61–68 of 64, a range saved before the show was cut to 4 bars, and an unreadable range with time selected, each named as it was and not as the press loops it. Rows in `every-switched-on-loop-stays-inside-its-show-test`.
- **One place writes bar.beat.sixteenth** (review-w3-structure 2): `bar-beat-sub` is in `timeline/bars.clj`, still rounding down where a range takes the nearest. The preview, the inspector and the device chain no longer require the toolbar.
- **The » menu's Loop** reads its tick from `loop-state`, as the button does (7); the `:loop-enabled?` prop is gone. `builtin_show.clj` has a plain `or`, and "Mixed" is `views.components.text/mixed` for all its users (9): `parameter-controls` requires `target-control`, so its own name for it couldn't be read there.

**Master:** `cadfeb796` (the test audit) came in before these fixes. It touched none of this plan's `src/`. Two test files conflicted, `notes_test.clj` and `timeline_handlers_test.clj`: master's cut is kept (a note takes no effect is one row now), written with this branch's `:target-item-ids`.
