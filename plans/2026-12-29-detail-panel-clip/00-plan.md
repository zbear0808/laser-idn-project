# The bottom panel's left part: settings that fold, and what's inside

**Status:** Built (2026-12-30), not landed: P1 and P2   **Last verified against:** a6098c2b8
**Depends on:** none (order with its neighbours: below)   **Supersedes:** none   **Related findings:** none; the owner's own request, 2026-12-29

**Decided (2026-12-30):** D1, D2 and D3 are ★: a folder lists its tracks, a click on a preset inside a grid cue's clip opens its settings, and the settings start shut. The owner said "continue" with the recommendations in front of him, and it was read as a yes to them: say so if a detail comes up that he would want to choose.

Tier 1: one view, one new event, one more remembered flag in this computer's settings. No show file, wire format or safety code changes. Both phases are built (As built, at the end). **Next is** the gate, and the two walks. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`.

## Now
- **One preset selected:** `tl/inspector.clj` shows name, take, Start, Length, Track and Target (`clip-section`, `:132`), then all the preset's settings under PARAMS (`clip-params-section`, `:159`). They don't fold.
- **A grid cue selected:** its clip is a `:group` that holds copies of the cue's items (`grid-cue-content`, `events/handlers/timeline/common.clj:154`). The PARAMS place is **empty** (`:161` wants a `:preset`). Its presets are never listed and their settings can't be reached, though effects inside it have cards (`nested-effects`, `tl/device_chain.clj:102`).
- **A track or folder selected:** name, target, Muted and a track's colour (`track-section`, `:226`). Nothing says what is on it.

## What "group" and "top level below" mean here (D1)

| Selected | Heading | Listed, one level down | Not listed |
|---|---|---|---|
| A clip that holds a group (a grid cue, a recorded cue, a consolidated clip) | CUES · 3 | Its items, in the cue's order | What's inside a group in it: that is one row, "Beams (4)" |
| A track | CLIPS · 30 | Its clips by start | Take lanes; presses, FX, blackouts and notes (`takes/no-light-types`), which aren't cues |
| A folder | TRACKS · 2 | The tracks and folders directly in it, each with its count | The clips on them |

The list shows with or without effects. A preset clip, an FX clip, several clips and the empty selection get none.

## P1. The preset's settings fold (small)
- **What folds:** all of PARAMS, with Looks and the figure. **What stays:** everything above it. The heading becomes a button, "▸ Circle settings" (`#timeline-preset-fold`), with a folder's chevron (`tl/header.clj:413`) and, like it, no keyboard focus, so Space still plays. It is not a `:titled-pane`: folded, the settings aren't built at all.
- **One switch for all clips, on this computer,** like the side panels (D3 says how it starts). `specs` (`state/panels.clj:15`) gets `:timeline/preset {:title "preset settings" :hidden? true}`: no size, no `:unit`. `subs/panel-shown?` (`subs.clj:106`), `with-shown` and `from-saved` read it as they are, and `saved-size` refuses it a size.
- **NEW event `:ui/show-panel {:panel id}`,** beside `:ui/hide-panel` in `handle-ui-panel` (`events/handlers/ui.clj:112`, routed at `:193`), calling `h/show-panel` (`events/helpers.clj:218`). The button sends show or hide, whichever it isn't. No key and no toolbar button.
- **`tl/inspector.clj`:** `clip-params-section` splits into NEW `preset-settings [show-id item]`, the controls alone (P2 uses it too), and NEW component `preset-fold`, which reads the switch through its own context.
- **The cost:** a new Text clip's words are in there too. Whoever types lyrics opens the fold once, and it stays open.

## P2. What's inside, listed (small to medium)
- **NEW pure `inspector/contents [cue target]`** gives the rows; NEW component `contents-list` draws them where PARAMS would be, below Target, Muted and Colour. Rows are buttons in the browser's row style, without keyboard focus. An off clip (`:muted?`) or item (`:enabled? false`) says "off".
- **A click:**
  - **on a clip:** selects it (`:timeline/select-items`, `:replace`), so the panel shows that clip. Escape deselects and the track's list is back, since the track stays selected behind it. If the clip's start is out of sight, the lanes scroll to it (NEW `viewport/reveal-beat!`, over `scroll-view!`, which stops Follow; `viewport` joins `:inspector-props`, `timeline_editor.clj:466`). The cursor doesn't move and nothing plays.
  - **on a track or folder:** selects it (`:timeline/select-track`), so the panel shows its list.
  - **on a cue in a clip:** opens its settings under the row, one at a time (D2). `:timeline/update-clip-param`, `-color` and `apply-clip-look` already work with its id: `show-clip` and op `:set-clip-params` search inside groups (`common.clj:181`, `timeline/model.clj:1193`, `:550`). A group in the clip doesn't open.
- **A long list** doesn't change the panel's size: the left part scrolls, as it does now. It draws the first 100 rows, then "and 140 more, on the track". The heading counts them all.
- **State:** which cue is open is local to `contents-list` (`fx/ext-state`, reset by the clip's id), so another clip, New or Open closes it and undo ignores it. An open cue that undo removes simply isn't drawn.

```clojure
;; First Light's "Left" track
{:kind :clips :total 30
 :rows [{:id a :name "Rising line" :at "9.1.1" :off? false} {:id b :name "Rising line" :at "11.1.1" :off? false} …]}
;; a folder: "Sides", with that track and a folder of two in it
{:kind :tracks :total 2 :rows [{:id l :name "Left" :holds "30 clips"} {:id m :name "Middle" :holds "2 tracks"}]}
;; the grid cue "Drop" as a clip
{:kind :cues :total 3 :rows [{:id c :name "Circle" :off? false :opens? true} {:id s :name "Square" :off? true :opens? true}
                             {:id g :name "Beams" :holds "4 cues" :opens? false}]}
;; an empty track: {:kind :clips :total 0 :rows []}, drawn as "No clips"
```
**Invariants:** never an item from two levels down; `:total` counts what one level holds, whatever is drawn; a click on a clip or track changes only the selection and the view, with no undo step; a setting changed in a listed cue changes that cue only, in one undo step.

**Cost, unverified:** the rows are worked out on the FX thread at each edit of the show, so a slider drag on a track's effect redraws up to 100 of them. Try it on a 200-clip track before landing.

## Tests (existing ones get rows first)
- P1: `panels-test/every-panel-is-whole-test`: a spec without `:unit` has no size, and needs a title. `ui-handlers-test/panel-size-is-this-machines-setting-test`: show and hide `:timeline/preset`; not dirty, not undone, in settings.edn. `settings-file-test`'s panel table: one row. `ui-test.timeline-editor-test/text-clip-edit-test`: opens the fold first, and Start stays visible while it's shut. `ilda-timeline-import-test` there writes the switch open.
- P2: **NEW** `inspector-test/contents-test`: the four cases above, plus a take's clip, a press and a note left out, and clips saved out of order. **NEW** `ui-test.timeline-editor-test/track-list-opens-its-clips-test`: click a listed clip, Escape, the list again. `timeline-handlers-test/update-clip-param-test`: a preset inside a group clip; its sibling is unchanged.
- README `:195` and `docs/images/timeline-editor.png`, in each phase's commit.

**Walk again** (`.agents/skills/ui-walk/jobs/timeline/`): no walk asked for this, so none has inputs to win back. P2 (lyrics, 118 inputs) checks the fold: at most 1 more. P1 (one chase over six clips, 52) checks the list, if its walker makes a folder: no more than now. E5's hunt, "which clip did they mean", is where the list should help; compare its notes, not its count.

## Order with the neighbours
- **`2026-12-29-edit-many-clips` P1 lands after this P1, before this P2.** Its shared PARAMS for several clips go in this fold, with this `preset-settings`. It also turns `:clip-id` into `:clip-ids`, so P2 sends a set of one. **It must look ids up with `show-clip`, not among the show's own items,** or a cue inside a clip counts as "gone". Its E2 estimate gets 1 click more, once. Its P4 changes only the cards: any order.
- **`2026-12-29-editor-preview` P1: any order.** It takes room from the effect cards, not from here. Both add a line to `specs` and to `detail-panel`'s caller.
- **`2026-12-29-effect-cards-fold`** owns everything right of this. It may use `:ui/show-panel` only for a switch that is one per computer.
- **`2026-12-29-editor-keyboard-focus`:** nothing needed. The new buttons never take the keyboard.

## Left out
- Selecting a cue inside a clip as if it were a clip: `prune-selection` (`common.clj:98`) drops it at the next edit, and trims and moves would mean nothing.
- One row for a run of equal clips ("Rising line ×30"): shorter, but then a click can't say which one.
- Adding, removing, reordering or switching off cues inside a clip; choosing several from the list; a list for the whole show.

## Questions for the owner
- **D1. Did I read "group" and "top level below" right?** Blocks P2. A track lists its clips, and a grid cue's clip lists the presets in it; the doubt is a **folder**.
  - ★ **Its tracks,** each with how many clips it has. It's one level down, it stays short, and a click takes you to that track's clips.
  - **All the clips on all its tracks,** in time order. These are the cues themselves, but it's two levels down, and First Light's Left and Right in one folder would make 60 rows.
- **D2. What does a click on a preset inside a grid cue's clip do?** Blocks part of P2.
  - ★ **Opens its settings right there.** Today nothing in the timeline can change them. It changes this clip only, not the cue in the grid.
  - **Nothing,** the list is only for reading. Smaller, and you replace the clip to change it.
- **D3. The preset's settings: shut or open the first time?** Blocks P1. Either way it then stays as you left it, for every clip and show on this computer.
  - ★ **Shut.** You said you rarely want them. The cost is one click, once, for whoever does, including to type a text clip's words.
  - **Open,** as now, until you shut it.

Reply "all ★", or name the ones you'd change.

## As built

Branch `timeline-panel/clips`, 2026-12-30. The faults were as written.

| Commit | What |
|---|---|
| `5492f70a7` | P1: the fold, `:ui/show-panel`, `:timeline/preset` |
| `9e4aaeb8f` | `docs/images/timeline-editor.png`, folded (First Light, taken headless) |
| `2f7a84658` | P2: `inspector/contents`, `contents-list`, `viewport/reveal-beat!` |

- **Red first.** P1: 8 failures in `ui-handlers-test` and `settings-file-test`, and `text-clip-edit-test` timed out waiting for the fold. P2: no `inspector/contents`; both new UI tests timed out waiting for a row.
- **Tests,** focused, all green: `panels-test`, `ui-handlers-test`, `settings-file-test`, `inspector-test`, `timeline-handlers-test`, `applied-controls-test`, `child-context-retention-test`, `comments-test`, `or-defaults-test`, and TestFX `timeline-editor-test`, `resizable-panels-test`, `shows-cdj-views-test`, `timeline-automation-test`, `timeline-record-test`. kondo and reflection clean. The full suites haven't run.
- **What differed:**
  - `preset-settings` takes `{:ids :preset-id :values}`, not an item, so several clips use it too.
  - NEW `grid-cue-lists-its-presets-test` (TestFX): opening a listed preset is local view state, which no lower test sees.
  - A preset inside a clip was already reached by its id: its row in `update-clip-param-test` was green at once.
  - The README image wasn't taken again for P2: it shows a clip, which P2 doesn't change.
- **The cost, tried once** on a track of about 230 clips: an edit of the show to its render was 30 ms (median) with the list showing, and 22 ms with one clip selected. *Unverified*: 60 edits each, on a machine that other lanes were using.
- **Master** (Linux's real-time priority, `4008c8f59`) changed nothing for this plan.
- **After its review** (`brief-fixes3.md`, lane A), each red first: a clip recorded onto two tracks shares no id with its copy, so a listed preset's setting changes one take only (`recording_takes.clj`; older than this plan); "on the track" is said only of a track's clips; "nothing to undo" waits for the event.
- **Left:** the gate; the walks P2 and P1 again.
