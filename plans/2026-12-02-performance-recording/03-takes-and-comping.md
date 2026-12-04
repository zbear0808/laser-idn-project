# Performance recording, PR-T: takes and comping

**Status:** In progress (T1 done on `performance-recording/build`, `0f8b80d8`…`924d44a3`, 2026-12-04; T2 next)   **Last verified against:** `924d44a3`
**Depends on:** performance-recording/Q1 (T1 step 7 only: `model/with-partners`)   **Supersedes:** none   **Related findings:** 00 §4 C-1–C-3 (this plan owns them), PR-Q §11 A and §12 (`01-quantize.md`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md` and "PR-Q" is `01-quantize.md` in this folder. Ids in examples are short names (`t1`, `k1`, `v1c`); in the app they are uuids. `v1 [1 2) +0.5` means an item starting at beat 1, ending at 2, with `:timeline/offset 0.5`; `⟵k1/v1` means `:take/source {:take-id k1 :item-id v1}`. The audit of every reader of a show's `:items` is in `03a-items-audit.md`.

## Start here

**The tier-2 question first (saved files): must files, add-ons or bridges made before this change still work?** Files made before it open and play exactly as before (R-6, pinned in T1 step 1), and no add-on, driver or bridge is touched. A show with takes need not open in an older build: the owner's answer to Q-T1 (2026-12-03) is "don't worry about older builds, i don't care abt backward compatibility". So there is no file version.

**What you get.** Each pass PR-R records becomes a take on each armed track. A track shows its take lanes under it. You audition a lane, select a range on it and press Enter to copy it into the main lane, or ⌘↓/⌘↑ to try the next or previous take there. Comped regions are highlighted in their lane. You can cut a clip at the cursor (⌘E) without its animation jumping, and rename, insert, duplicate, reorder and delete takes. Take lanes never play, except one you audition. This follows Live 12's take lanes (https://www.ableton.com/en/live-manual/12/comping/, sections 21.1–21.7).

**Decided (§14, answered 2026-12-03):**
- An overdub take holds what you heard: the main lane's content in the span plus the new presses, but not the layers the pass kept quiet, such as the old look while it records the look (Q-T2; PR-P §11.13).
- Trimming a clip's left edge keeps its content in place, as a split does, both ways: dragged before the content's start, the clip shows empty space there (Q-T3, the owner's choice: "just like ableton, this is expected"; negative offsets, the integrator's ruling of 2026-12-03).
- A show's length counts its takes' spans, so a loop over a recorded pass keeps fitting (Q-T4).
- An audition plays only while the editor shows that show (Q-T5). Lane visibility is saved with the show (Q-T6).
- Move, nudge, duplicate and delete carry a press along with the clip it started, as Quantize does (Q-T7, PR-Q's question).
- Recording or comping over clips that no take holds first keeps them in a "Kept" take, as Live moves a clip you record over to a take lane, so nothing is lost while the show lock refuses Undo (PR-R §12 e).
- One function says which items play: the main lanes, or a lane you audition, minus muted tracks and what a pass is recording over. The render and PR-P's replay both call it (`model/playing-items`, PR-P §12).

**Where the edits live:** in `model.clj`, not in the NEW `laser-show.timeline.takes`. The `:add-take` op runs in `apply-op*` (`timeline/model.clj:658`), and cutting items needs `model`'s helpers, so a separate namespace would give the require cycle PR-Q found for `quantize-items` (§12 A). `takes` requires nothing.

**Reviewed 2026-12-03:** citations checked at `426648c2` and fixed; a copy is now **backed** only while it still is its source cut to its own window (C-2; P-10, P-11), so a nudged, quantized or edited copy goes to a Kept take instead of being lost to the next replace or comp; a deleted take takes its items with it, which normalize would otherwise put on the main lane (§8.11, NEW); Kept takes are never reused; `:pass` gains PR-R's `:blackout?`; an overdub copies only what was heard, so quiet layers go as in a replace (PR-P §11.13); ⌘A leaves lane items out from T1 (P-12); §8.2 has 20 rows, §12 is shorter, and the walk checks the new rules; the review's probe is `review-pr-t_facts.clj` (P-10–P-14). Then, on the integrator's Q-T3 ruling: an offset may be negative, and a clip draws nothing while its own time is below 0 (C-2, §8.5, §15).

**Done:** T1, all seven steps, on `performance-recording/build` (`0f8b80d8` the pins, `b8bfdac5` takes, `9f3a7258` normalize and offsets, `c965f4e9` add-take, comp, split and the take ops, `1ff68126` what plays, `d3b0a9c5` the walk, `924d44a3` presses with their clips); see §16, As built (T1). **Next is** T2 (§10), after R1 (they share the header rows): lane rows and headers, comping from the editor. `docs/RECORDED_SHOWS.md` is the contract R1 and P1 check their shapes against.

## 1. Current behaviour (file:line)

The probe (`clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/pr-t_facts.clj`) put C-1/C-2's keys on a show as the code is today:

| # | What happens today | Where | So |
|---|---|---|---|
| P-1 | Duplicating a show renames every track, take and item id, and every reference follows: `:track-id`, `:take-id`, `:take/source` | `chains/fresh-ids` (`animation/chains.clj:239`), called by `duplicate-of` (`events/handlers/shows.clj:458`) | Duplicate needs no change, only a test |
| P-2 | `normalize-timeline-cue` passes every new key through, and keeps a `:take-id` that names no take | `timeline/model.clj:392`, `normalize-item` `:374` | normalize needs the take rules |
| P-3 | Every item plays: a lane item doubles the points (65 → 132); a `:press` item draws nothing | the mute filter is the only filter (`services/frame_service.clj:476-478`); an unknown type renders `{}` (`:316`) | lanes need a filter; presses need none |
| P-4 | `routing.targets/cue-refs` counts a `:press` item as drawing to its fallback (`#{:zone/b}` for a show holding only a press) | `routing/targets.clj:305-322` | it must skip items that make no light |
| P-5 | `routing.refs/cue-refs` names a lane item's `:target` | `routing/refs.clj:287-299` | right as it is: a deleted zone group must be cleared from takes too |
| P-6 | A take's `:spans` don't count in the show's length (2.0 with a span to 16) | `content-end` `timeline/model.clj:484`, `effective-length` `:489` | §8 Q-T4 |
| P-7 | A track's `:takes-shown?` would be an undo step; `:collapsed?` isn't | `live-item-paths` `state/history.clj:63-66` | add it there |
| P-8 | `layout/rows` puts lane items on their track's row | `timeline/layout.clj:51-91` (`:clips` by `:track-id`, `:86`) | the editor needs lane rows |
| P-9 | `clip-timing-ctx` ignores `:timeline/offset` (local beats 1.0, not 3.0) | `timeline/playback.clj:41-60`, `local` at `:50` | a cut clip needs the offset |

The review's probe (`clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/review-pr-t_facts.clj`, 2026-12-03, same commit):

| # | What happens today | Where | So |
|---|---|---|---|
| P-10 | A duplicate of a main-lane copy keeps its `:take/source`; duplicated with its source, the link follows to the new copy | `chains/deep-copy-items` (`animation/chains.clj:280`), used by `duplicate-clips` (`timeline/model.clj:562`) | "backed" can't mean "its source exists" (§4 C-2) |
| P-11 | An offset built by two trims differs in its last bit from one trim's in 736 of 10,000 trims on a 0.01-beat grid | double arithmetic | origins compare within 1e-9 |
| P-12 | ⌘A selects every top-level item, a lane's too | `on-key` (`views/components/visual_editors/timeline_editor.clj:440-443`) | from R1 on, ⌘A then Delete would delete takes no row shows, so T1 limits ⌘A to the rows shown |
| P-13 | An undo puts the current live fields back onto the restored document (`:collapsed?` here), and nothing normalizes or prunes after it | `graft-live-item` (`state/history.clj:241`); `restores-history?` (`events/handlers/timeline.clj:461`); `prune-selection` runs only from `apply-op-to-state` (`:152`) | an undone pass leaves its lanes shown, and an audition can name a take that's gone: its readers go through `takes/audible` |
| P-14 | A chord (⌘E, ⌘↓) passes the trigger filter to the focused canvas; a bare Enter bound to a trigger goes to the trigger unless the canvas claims it | `keyboard/decide` (`input/keyboard.clj:37`); the canvas's claims (`views/components/visual_editors/canvas_interaction.clj:112-122`) | `:enter` joins `:claimed-keys`; the chords need nothing |

The rest of today's model, as it bears on takes:
- **A show** is a timeline cue map in `[:chains :shows id]` (`timeline/shows.clj:42`), saved under `:content` (`state/persistent.clj:86`). `check-shows!` (`:125-147`) only checks that `:items` and `:tracks` are sequences of maps.
- **Edits** are ops through `apply-op` (`timeline/model.clj:802`), which normalizes the result; `apply-op-to-state` and `op-effects` (`events/handlers/timeline.clj:141`, `:155`) make one undo step labelled by `op-label` (`model.clj:819`). The op's label wins over an event's `:history/description` (`events/handlers/history.clj:434`, PR-Q probe 1); a handler's own effects label wins too, as `handle-add-preset-to-track` shows (`events/handlers/timeline.clj:345`).
- **Every edit to a show** is normalized and its loop fitted on the way out (`wrap-normalize-timelines`, `:612`; `loop-inside`, `model.clj:739`), only for the shows the event changed (`normalize-timeline-cues`, `model.clj:420`). Undo and redo restore a snapshot as it was, without normalizing it again (`restores-history?`, `:461`).
- **Clip time.** A clip's window is absolute beats, at every level (decision D5, `timeline/playback.clj:46-47`). A group's children render on their top-level clip's clock (`services/frame_service.clj:292`). `move-clip` shifts nested starts with it (`model.clj:248`, `shift-nested-starts` `:235`). `trim-start` (`:259`) moves the start and keeps the end, so the clip's own clock restarts at the new start while its children stay where they were.
- **Ops that matter here:** `move-clips` (`:539`) sets `:track-id` only to a leaf; `duplicate-clips` (`:562`) deep-copies with fresh ids (`chains/deep-copy-items`, `chains.clj:280`); `delete-tracks` (`:570`) deletes the clips whose `:track-id` is a removed leaf; `set-clip-track` (`:683`); `:set-collapsed` (`:695`) is the precedent for a live field set by an op.
- **The editor** draws `layout/rows` (`timeline_editor.clj:887`) on one canvas and the header column (`timeline/header.clj:246`). Header ids are the row's place in that list (`timeline-track-header-<i>`, `header.clj:189`, numbered by `map-indexed`, `:283`), and UI tests use them (`test/laser_show/ui_test/timeline_editor_test.clj:322`, `zones_test.clj:270`). Overlapping clips on a row are hatched (`draw-overlaps!`, `timeline_editor.clj:169`). There is no clip context menu (`on-press` takes the primary button only, `:369-370`; PR-Q Q3 adds one). The canvas claims Space, Escape, Delete, Backspace, Left and Right (`:969`); its chords (⌘D, ⌘A) need no claim (P-14).
- **Live fields** (`:collapsed?`, `:muted?`) are saved, never undone, never unsaved changes, and grafted back onto an undone document (`state/history.clj:63-66`, `graft-live-item` `:241`).
- **The render** gets the editor's show from app state once per tick (`edited-cells`, `services/show_clock.clj:111-120`) and sets `:item-points?` for it (`:139-143`): the precedent for passing the audition.

What Live does (checked in the manual): the main lane plays and take lanes play only when auditioned, one per track (21.1, 21.5); recording over material adds a lane per pass, and a lane with nothing after the punch-in point is reused (21.3); Enter copies a take-lane selection to the main lane, ⌘↑/⌘↓ replaces it with the next or previous take and skips empty lanes, and a click on a lane fills a main-lane selection (21.6); comps are independent copies (21.6); source material is highlighted only where the copy still matches its position (21.7); lanes can be inserted, duplicated, renamed, reordered and deleted, "Delete All Unused Take Lanes" included (21.2). Split is ⌘E (https://www.ableton.com/en/live-manual/12/arrangement-view/, 6.12). With MIDI Arrangement Overdub on, "takes capture successive MIDI overdubs rather than just the current input" (https://www.soundonsound.com/techniques/ableton-live-getting-creative-take-lanes; the manual, 19.3.1, https://www.ableton.com/en/live-manual/12/recording-new-clips/). Shortcuts: 42.17, https://www.ableton.com/en/live-manual/12/live-keyboard-shortcuts/.

## 2. Root cause

The show document has one lane per track. Every top-level item plays (P-3), every reader treats `:items` as that one lane (P-8, `03a`), a clip's own clock always starts at its start (P-9), and normalize has no take rules (P-2). Nothing records which take a main-lane item came from.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| top-level `:items` with `:track-id` (`timeline/model.clj:4-22`) | lane items stay top-level items, so refs rewrites (`routing/refs.clj:355`), target explanations (`routing/targets.clj:258`), the effects editor's paths (`events/handlers/chain/helpers.clj:36-60`), `prune-selection` (`events/handlers/timeline.clj:132`), `fresh-ids` and `delete-tracks` handle them unchanged |
| `apply-op*`, `op-types`, `op-label`, `apply-op` (`model.clj:658`, `:718`, `:819`, `:802`) | ten take ops; one undo step each |
| `normalize-timeline-cue`, `mapv-identical` (`:392`, `:342`) | the take rules, keeping old shows `identical?` |
| `move-clip`, `trim-end`, `min-clip-length`, `chains/deep-copy-item` (`:248`, `:267`, `:195`, `chains.clj:268`) | cutting, splitting and copying items |
| `:set-collapsed` and `live-item-paths` (`model.clj:695`, `history.clj:63`) | `:show-takes` and `:takes-shown?` |
| the mute filter (`frame_service.clj:476-478`) | `model/playing-items` takes its place, at the same cost for a show without takes |
| `edited-cells` (`show_clock.clj:111`) | its reading of the open editor is the model for `shows/audition-at`: the audition reaches only the edited show |
| `subs/timeline-ui` (`subs.clj:273`), `view-path` (`events/handlers/timeline.clj:59`) | audition and range are per-show UI state, merged in already |
| `layout/rows`, `hit-test`, `gesture/start` (`layout.clj:51`, `:366`; `gesture.clj:36`) | lane rows, marks and the range gesture |
| `header-row`, `context-menu` (`header.clj:174`, `:51`) | lane header rows and their menu |
| `model/with-partners` (PR-Q §4, **NEW** in Q1) | a press moves with its clip |
| `walk/seeds`, `walk/shrink`, `walk/counting-uuids` (`test/laser_show/test_support/walk.clj:14`, `:34`, `:25`) | the seeded walk |
| `record-golden!` and `digest` (`test/laser_show/routing/legacy_shows_test.clj:204`, `:106`), `contact-sheet/cue-ticks` (`test/laser_show/test_support/contact_sheet.clj:305`) | the pre-takes golden pin and the contact sheets |

**Why the NEW `laser-show.timeline.takes`:** C-6 names it. It holds what needs no item edit and requires nothing: span arithmetic, and the questions the render, the editor and PR-R ask (whether an item plays, which take ⌘↓ picks, which regions a comp highlights, which take a pass reuses, the next take name). `model`, `routing.targets`, the render and the views all require it without a cycle. This is PR-Q's split (PR-Q §3).

## 4. The contract: C-1, C-2 and C-3, final

This is the frozen part, in three pieces. **The contract doc:** T1 writes **NEW** `docs/RECORDED_SHOWS.md` with every saved shape of C-1 and C-2 (PR-R's and PR-P's included) and C-3's rules; R1 and P1 check their shapes against it. **The pins** (T1 step 1), committed before any change: the pre-takes golden, the shared round trip of every C-1/C-2 key (`test-resources/recorded-shows/recorded-show.edn`, `laser-show.state.persistent-test/recorded-show-round-trips-test`, which PR-R and PR-P reuse), and the `:tick-show-plain` scorecard baseline (§9). **Version:** none (Q-T1: no).

### C-1. Takes on a track

```clojure
{:id t1 :type :track :name "HIT" :color "#E67E22"
 :takes-shown? true                                  ; NEW live field: lanes shown (saved, never undone)
 :takes [{:id k4 :name "Kept 1" :spans [[0.0 8.0]]}  ; NEW, top to bottom; a Kept take has no :recorded
         {:id k1 :name "Take 1" :spans [[0.0 16.0]] :recorded {:session rec-1 :pass 1 :ended :stop}}
         {:id k2 :name "Take 2" :spans [[0.0 8.0] [16.0 24.0]] :recorded {…}}
         {:id k3 :name "Take 3" :spans []}]          ; an inserted, empty lane
 :record {:input #{:hit}}}                           ; PR-R's (PR-R §0)
```

- `:takes` is on leaf tracks only; normalize removes it from a folder. Absent means no lanes.
- A take's `:id` is unique on its track (normalize keeps the first of two, and removes a take with no `:id`). `:name` is text; a missing one is shown as "Take n" by position. Other keys (PR-R's `:recorded {:session :pass :ended}`, on a take a pass made; a Kept take, an inserted lane and a duplicated take have none) are kept as they are.
- `:spans` are what the take covers, silence included. Normal form: sorted, disjoint, touching spans merged, each `[s e]` two numbers with `s ≥ 0` and `e − s ≥ min-clip-length`. They always cover the take's items: normalize widens a span, or adds one, where a lane item pokes out. So a lane item that was moved or quantized stays comp-able.
- `:takes-shown?` is `true` or absent, and normalize leaves it alone. An undo keeps it as it is (P-13), so an undone pass leaves its track's lanes shown; a track with no takes shows none whatever it says.

### C-2. Items

```clojure
{:id v7 :type :group :name "Groove · Hit 2" :items [...]
 :target :zone/a                       ; the cue's resolved target, a keyword (S-1; PR-R §12 b)
 :track-id t1
 :take-id k2                           ; on lane k2 of t1; absent = the main lane
 :timeline/start 12.0 :timeline/duration 0.94
 :timeline/offset 0.5                  ; beats into its own time at its start; absent = 0.0; negative: empty space before its content
 :recorded {:role :hit :voice :hit :cell [2 0] :vibe vibe-1 :session rec-1 :pass 2 :allow-audience? false}}   ; PR-R's (PR-R §0)

{:id v7c ... :track-id t1 :take/source {:take-id k2 :item-id v7}}  ; a main-lane copy: highlighted and backed while it matches v7
{:id p7 :type :press :role :hit :track-id t1 :take-id k2
 :timeline/start 12.0 :timeline/duration 0.39 :press {:src :input :vibe vibe-1}
 :recorded {:session rec-1 :pass 2}}                                 ; PR-R writes it, PR-P replays it
{:id f2 :type :fx :name "Groove · Punch size" :effects [...]       ; PR-P's shape (PR-P §7.1)
 :fx/cell [4 1] :fx/beat-offset 3.0 :track-id t-look :take-id k2
 :timeline/start 4.0 :timeline/duration 28.0 :recorded {:vibe vibe-1 :by :set :session rec-1 :pass 2}}
{:id a3 :type :automation :name "Intensity" :slot :slider-1       ; PR-P's shape (PR-P §7.1)
 :points [[0.0 1.0] [3.5 0.42] [12.0 1.0]]                         ; [own beat, value], ascending from 0
 :track-id t-faders :take-id k2 :timeline/start 0.0 :timeline/duration 16.0 :recorded {:session rec-1 :pass 2}}
{:id b2 :type :blackout :track-id … :take-id k2                    ; NEW (PR-R): a recorded BLACKOUT; its track is PR-R's choice
 :timeline/start 14.0 :timeline/duration 1.5                        ; from BLACKOUT on to its release (off − on)
 :recorded {:session rec-1 :pass 2}}
```

- **Own time** is `beats − :timeline/start + :timeline/offset`. It drives the clip's modulators and keyframes, its children's included (they run on its clock, §1). Windows of nested children and effects stay absolute (D5), so an offset never moves a child's window. Only a top-level item's offset counts (`clip-timing-ctx` runs for top-level items, `services/frame_service.clj:491`).
- **`:timeline/offset`** is any finite number, absent when 0. Ops write it only when it isn't 0 and remove it when it becomes 0; normalize removes one that is 0 or isn't a finite number. A clip whose own time is below 0 draws nothing, its children and effects included, as Live shows empty space before a MIDI clip's notes: one check where the render builds the clip's clock, which only takes light away. An item's **origin** is `:timeline/start − :timeline/offset`, where its own beat 0 falls; with a negative offset it lies after the start.
- **`:take-id`** names a take of the item's own track, else normalize removes it, and the item joins the main lane and plays. So an op that removes a take removes its items (§8.11); only a move takes a lane item to a main lane. `:track-id` stays the track's, so a lane item resolves its target as the main lane does.
- **`:take/source`** is only on main-lane items. Normalize removes it from a lane item, and when its take isn't on the item's track. A missing source item is allowed. A copy is:
  - **highlighted** in its source's lane (§8.8) while its source is still on that take and their origins are equal, within 1e-9 (P-11);
  - **backed** while it still is its source cut to its own window: `(model/clip-to source s e)`, for the copy's own `[s e)`, equals the copy but for `:id`s at every depth, `:take-id`, `:take/source` and live fields, its timing within 1e-9. Only a backed copy may be removed without being kept (C-3 step 5, §8.4). A copy that was moved, quantized, duplicated (P-10), extended past its source, or had its effects or parameters edited is unbacked, and so is one whose source was. A copy made shorter by a trim or a split is still backed: a comp of its window gives it back exactly. Were it unbacked, every ⌘↓ over part of a take would make a Kept take of the last one's copies.
- **What plays** (`model/playing-items cue {:audition a :pass p}`, §8.6): main-lane items of unmuted tracks; on a track with an audible audition, that take's items instead of the main lane's; minus what a recording pass quiets. `:pass` is PR-R's (PR-R §4): `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` quiets every item on `:tracks`, an auditioned lane's too, `:fx` items while `:fx?`, `:automation` items of `:slots`, bed clips (`[:recorded :voice] :bed`) while `:bed?`, and `:blackout` items while `:blackout?`. The render and PR-P's replay index both use it.
- **No light of their own:** `:press`, `:fx`, `:automation` and `:blackout` (`takes/no-light-types`). `:fx`, `:automation` and `:blackout` items change the light of the show they are in (PR-P), and a `:blackout` only takes it away: at replay it darkens its show's own frames for its span. **Marks** (instants, never cut, inside a range when their start is, so cutting a range out of a lane removes the marks that start in it): `:press` (`takes/mark-types`). `:fx`, `:automation` and `:blackout` items are spans and cut like clips: a comp, a split or a pass boundary over part of one keeps the part inside.
- **Content stays in place** when an item is cut, split or comped, through the offset. Trimming keeps it in place too, both ways (Q-T3: A): dragged before its content's start, a clip gets a negative offset and draws nothing until its own time reaches 0. An `:automation` item's trim never moves its curve: its start can't go before its curve's own beat 0, so its offset never goes below 0. A `:press`, `:fx` or `:blackout` item has no own time (an FX item's effects run on the look's clock, PR-P §7.5; a blackout is dark over its window), so its trim just moves the edge; its offset follows as a clip's does, so highlights and backed copies work alike, and the render never reads it.
- **Length:** `content-end` is the last end of any item, main lane or lane, or of any take span (Q-T4).

### C-3. `add-take`: how a pass reaches a track

`(model/add-take cue track-id {:id k :name "Take 3" :span [s e] :mode :replace|:overdub :items [...] :recorded {...} :quiet {...}})`, **NEW**, also the op `{:op :add-take :track-id t :take {...}}`. `:quiet` is the pass's `:pass` (C-2, PR-R §4 `pass-quiet`): the layers it kept quiet while it recorded. Its `:tracks` is ignored here, and a call without it (by hand, a test) quiets nothing.

1. A `track-id` that isn't a leaf, or `e − s < min-clip-length`: the cue comes back identical.
2. The pass's items get `:track-id` t and `:take-id` k, lose `:take/source`, and keep their ids. Each is cut to `[s, e)` (`model/clip-to`, §8.3): a clip keeps the part inside, in time; a mark stays when its start is inside; a piece under 1/16 beat goes.
3. `:overdub` (Q-T2 a): the take also gets copies of what you heard: the main lane's items in `[s, e)` that `:quiet` didn't silence (`takes/plays?` with it, the track aside), cut to it, with fresh ids and no `:take/source`. The quiet ones (old FX items, curves of a slot, bed clips, `:blackout` items, while the pass recorded their kind) weren't heard: copied, an old look would stack on the new one, or two curves play on one slot (PR-P §11.13). They go as in `:replace` (steps 5 and 6), on whatever track they are.
4. The take: a new `k` is appended at the bottom, `{:id k :name (or name (takes/next-take-name takes "Take")) :spans [[s e]] :recorded …}` (the pass's `:recorded`, when given). An existing take `k` on the track gains the span and the items instead, and keeps its own name and `:recorded` (Live's reuse, 21.3; `takes/reusable-take` finds one with nothing after `s`, §8.7). Named by its `:id`, a take that already holds items in `[s, e)` keeps them beside the new ones, overlapping.
5. `:replace` keeps what it replaces (PR-R §12 e): the track's **unbacked** main-lane items in `[s, e)` (C-2: no `:take/source`, or a copy that is no longer its source cut to its window), and in `:overdub` the unbacked quiet ones of step 3, are first copied, cut to `[s, e)` with fresh ids, into a NEW take `{:id … :name "Kept n" :spans [[s e]]}` just above `k` (`next-take-name` with "Kept"). It has no `:recorded`, so `reusable-take` never picks it. Live does the same: a clip you record over moves to a take lane. So a pass never loses main-lane content, even while the show lock refuses Undo. With nothing unbacked to keep, no Kept take is made.
6. The main lane, in both modes: the track's items without `:take-id` are cut out of `[s, e)` (the parts outside stay, in time; a mark that starts inside goes), then a copy of each of the take's new items (steps 2 and 3) is added with a fresh id and `:take/source {:take-id k :item-id <lane id>}`.
7. It returns the cue normalized.

Invariants: no call removes a take or a take's item (R-4), and none loses main-lane content that no take backs (step 5), but for a sliver under 1/16 beat at the span's edge; a copy keeps its original's `:target`, `:role`, `:recorded`, `:effects`, `:fx/cell`, `:fx/beat-offset`, `:slot`, `:points` and, when it isn't cut, `:timeline/start`, `:timeline/duration` and `:timeline/offset` exactly (S-1, PR-Q's groups, PR-P's replay: a recorded clip pulses `:cue` at its origin when the origin lies inside it, before its end, so a piece cut after its origin doesn't); only the track's main lane changes, and only inside `[s, e)`; afterwards that lane holds inside `[s, e)` only the copies of step 6, every one backed (and the marks that started before `s`); a call adds at most two takes, `k` and one Kept take. The examples are §8.2.

## 5. Changes per namespace

- `laser-show.timeline.takes` (**NEW**, pure, requires nothing):
  - `no-light-types` `#{:press :fx :automation :blackout}`, `mark-types` `#{:press}`.
  - `merge-spans [spans]`, `intersect [spans [a b]]` and `subtract [spans [a b]]` give spans in normal form (no length floor: callers drop slivers); `overlaps? [spans [a b]]`.
  - `plays? [item muted audition pass]`, the per-item rule; `audible [takes-by-track audition]` keeps the `{track-id take-id}` entries whose take exists. Everything that reads an audition (the render, PR-P's replay, the editor's dimming) reads it through `audible`, because an undo can leave one naming a take that's gone (P-13).
  - `comp-regions [items track-id]` gives `{take-id [[a b] …]}` (§8.8); `used-take-ids [items track-id]`: the takes a main-lane copy's `:take/source` names.
  - `swap-take-id [takes items track-id range direction]` (§8.7); `reusable-take [takes items track-id start]`; `next-take-name [takes prefix]`: one more than the highest n of the names "<prefix> n" ("Take" for a pass or an inserted lane, "Kept" for what a replace or a comp keeps).
- `laser-show.timeline.model` (existing; requires `takes`):
  - **NEW** `takes-by-track [tracks]` gives `{leaf-id takes}` for leaf tracks with takes (`{}` without).
  - **NEW** `playing-items [cue {:keys [audition pass]}]`, the one "which items play" (C-2, §8.6): `(:items cue)` itself (`identical?`) when nothing is left out. **NEW** `playing-key [cue opts]` gives `{:muted :audition :pass}`, the filter's inputs after `audible`: with the same cue (`identical?`), an equal key means an equal result, which is what PR-P's index cache needs (PR-P §12).
  - `normalize-timeline-cue` (`:392`) and `normalize-item` (`:374`): §8.1's rules, after the leaf ids are final (`:413`); spans are widened last. Old shows come back `identical?`. It runs on the event thread, for the edited shows only (§1); at `426648c2` it costs 35 µs for 200 clips and 210 µs for 2,000 (review probe, M1 under load), and the take rules add one walk of the tracks and keys read in the item walk it already does.
  - `content-end` (`:484`): also every span's end.
  - `trim-start` (`:259`): `offset′ = offset + (s′ − s)`, both ways and with no clamp at 0, removed when it comes to 0 (Q-T3 a, §8.5); for an `:automation` item, `s′` is also kept at or after `s − offset`, so its curve never moves. The start still stays in `[0, end − min-clip-length]`. `trim-loop-start` (`:286`) reuses it, and `clip->loop` (`:278`) keeps only start and length, so loops don't change.
  - **NEW** `clip-to [item a b]`, `split-clip [item at]`, `add-take [cue track-id pass]`, `comp-take [cue track-id take-id range]`. `add-take`'s `:replace` and `comp-take` first keep the unbacked main-lane items they would replace in a "Kept n" take (C-3 step 5, PR-R §12 e).
  - `move-clips` (`:539`): optional `:to-take`, with `:to-track`; with `:to-track` and no `:to-take` the clips land on that track's main lane (their `:take-id` goes). `:add-clip` (`:666`): optional `:take-id`. After Q1, `move-clips`, `duplicate-clips` (`:562`) and `:delete-clips` (`:664`) widen their ids with `with-partners` (Q-T7).
  - `apply-op*` (`:658`) gains `:add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take :insert-take :duplicate-take :show-takes` (§8.11: a take that goes takes its items with it); `op-types` (`:718`) lists them; `op-label` (`:819`) labels them (§7).
  - `items-by-track` (`:178`) is deleted: nothing in `src/`, `test/` or `dev/` calls it.
- `laser-show.timeline.playback` (existing): `clip-timing-ctx` (`:41`) gives the own time, `local` (`:50`) plus the offset, without today's `max 0`, which mattered only before a clip's start, where it isn't drawn. `:window-beats` stays absolute.
- `laser-show.timeline.shows` (existing): **NEW** `audition-at [state k]`: the audition of the show at playback key `k` while the timeline editor is open on it (`[:ui :dialogs :timeline-cue-editor]`, as `edited-cells` reads it), else nil. The render, the contact sheet and PR-P's replay stage all read the audition through it.
- `laser-show.services.frame-service` (existing): `generate-frames-by-zone` (`:465`) reads `:audition` from its opts, and its items are `(model/playing-items cue-chain {:audition audition})` in place of the mute filter (`:476-478`). Where it builds each clip's clock (`:486-492`), a clip whose own time is below 0 renders `{}`, children and effects too (C-2); that only takes light away, and a show with no negative offset renders as before. For a show with no muted track and no take that costs a walk of its tracks, as the mute filter's `muted-track-ids` does today (under 0.4 µs a tick, review probe), and gives the same vector. A show with takes gets a filtered vector each tick, as a show with a muted track does today; `:tick-show-takes` measures it (§9).
- `laser-show.services.show-clock` (existing): `render` (`:122`) adds `:audition (shows/audition-at state (:cell run))` to each run's render context, beside `:item-points?` (`:142-143`). `test/laser_show/test_support/contact_sheet.clj`'s `render` (`:256-278`) does the same, so `legacy-shows-test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test` (`test/laser_show/routing/legacy_shows_test.clj:321`) still holds; PR-P's `cue-render` later folds both into one (PR-P §4).
- `laser-show.state.history` (existing): `live-item-paths` (`:63`) gains `[:takes-shown?]`.
- `laser-show.routing.targets` (existing): `cue-refs` (`:305`) skips items whose `:type` is in `takes/no-light-types` (P-4). The zones revisions change this file too (`zone-lane`, `pin`, the names: `plans/2026-12-03-zones-revisions.md` ZV2, ZV3), but not `cue-refs`, so either can merge first; find `cue-refs` by name.
- `laser-show.events.handlers.timeline` (existing, T2):
  - `show-handlers` (`:670`) gains `:timeline/select-range`, `:timeline/comp-range`, `:timeline/swap-take`, `:timeline/comp-take-into-range` and `:timeline/audition-take` (§7).
  - `prune-selection` (`:132`) also drops a `:range` and an `:audition` whose take is gone or whose lanes are hidden, and the selected lane items whose lanes are hidden, so Delete never removes what no row shows. It runs only after an op (`apply-op-to-state`, `:152`), not after an undo (P-13): the readers of `:audition` go through `takes/audible`, and the comp events check that the range's take is there. `handle-select-items` (`:176`) with `:replace`, and `handle-clear-selection` (`:195`), clear `:range`.
  - `handle-add-preset-to-track` (`:329`) passes `:take-id`; `handle-add-effect-to-timeline-item` (`:347`) refuses a `:press`, `:automation` or `:blackout` target. An `:fx` item's `:effects` stay editable with the effect ops, as PR-P §5 needs.
- `laser-show.timeline.layout` (existing): in **T1**, `rows` (`:51`) puts only main-lane items in a track row's `:clips` and a folder's `:summary-clips`, so R1's takes don't draw twice on the main rows before T2 (PR-R §13, P-8), and **NEW** `visible-item-ids [rows]` gives the ids of the items the rows show, for ⌘A (P-12). In **T2**: `metrics` (`:17`) gains `:take-h 30` and `:mark-px 6`; each track and folder row gets `:index` (its place among track and folder rows, for header ids); under a leaf track with `:takes-shown?` comes a row per take, `{:id [t k] :kind :take :track-id t :take-id k :take take :lane j :depth (inc d) :h take-h :color :muted? :clips}`. `content-beats` (`:98`) counts span ends. `hit-test` (`:366`) and **NEW** `mark-rect` hit marks first. **NEW** `automation-points [view row item]`: an `:automation` item's curve in canvas coordinates, own beats placed at `start − offset + beat`, cut to the item's window.
- `views/components/visual_editors/timeline/gesture.clj` (existing, T2): `start` (`:36`) gives `:range` on a lane row's background, or with `:alt?` on a track row's background or on a clip of a track or lane row (that row's lane); a folder row is as today. `update` (`:112`) gives `{:range {:track-id :take-id :start :end}}`, and a one-clip move onto another row (`:129-133`) gives `:to-track` that row's track and, on a lane row, `:to-take` its take. `finish` (`:147`) gives `{:select-range …}`, or `{:lane-click {:track-id :take-id}}` for a click on a lane.
- `views/components/visual_editors/timeline_editor.clj` (existing; ⌘A in T1, the rest in T2):
  - drawing: `draw-lanes!` (`:81`) gives lane rows `cc/tl-take-lane`; `draw-clips!` (`:185`) draws lane clips dimmed, comp regions bright, presses as ticks, `:fx` items as named bars, `:automation` items as curves (`automation-points`), `:blackout` items as dark bands, the range as a band, a clip's part before its origin (a negative offset) hollow, as it draws nothing there, and a track's main-lane clips dimmed while it has an audible audition; `draw-overlaps!` (`:169`) skips marks, curves and blackout bands, or every voice clip would be hatched with its own press.
  - input: `on-press` (`:365`) on a lane row sends only `:timeline/select-track` with the row's `:track-id` (never `[t k]`): it neither clears the selection nor moves the cursor; `on-release` (`:400`) dispatches `:timeline/select-range` after a drag, or, for a click, `:timeline/comp-take-into-range` when the same track has a main-lane range, else `:timeline/clear-selection` and `:timeline/set-cursor-beat`, as a lane press does today (`:384-388`).
  - keys: in **T1**, ⌘A (`:440-443`) selects `layout/visible-item-ids` of the rows, not every item (P-12). In T2, `on-key` (`:418`) handles Enter, ⌘↓/⌘↑ and ⌘E, and `:claimed-keys` (`:969`) gains `:enter` (P-14); the claims test (`timeline_editor_test.clj:113`) checks it, and chords stay unclaimed.
  - `editor-body` (`:872`) reads `:range` and `:audition` from `timeline-ui`.
- `views/components/visual_editors/timeline/header.clj` (existing, T2): a track row with takes gets `timeline-track-takes-<index>` (show/hide lanes) and menu items "Show/Hide Take Lanes", "Insert Take Lane", "Delete Unused Take Lanes", "Delete All Take Lanes" (`context-menu`, `:51`). **NEW** `take-header-row` for `:kind :take` rows: `timeline-take-header-<index>-<lane>`, the name (double-click renames: local `:renaming-id [t k]`, field `timeline-take-rename`), the audition toggle `timeline-take-audition-<index>-<lane>`, and a menu with Rename, Audition, Use Whole Take, Duplicate, Insert Take Lane, Move Up, Move Down, Delete Take. Lane headers are no drag source and no browser drop target. The track row ids, `timeline-track-header-`, `-target-`, `-mute-` and R1's `timeline-track-arm-<index>` (PR-R §4, `header.clj:174`), use `:index` in place of today's `map-indexed` place (`:283`), so they don't shift when lanes show.
- `views/components/visual_editors/timeline/inspector.clj` (existing, T2): `selection-target` (`:41`) gives `{:kind :press}` for one press, `{:kind :automation}` for one curve and `{:kind :blackout}` for one blackout, and `inspector` (`:352`) shows a PRESS section (role, start, held length), an AUTOMATION section (name, slot) or a BLACKOUT section (start, length), each with no target or effects; an `:fx` item uses the clip section without its Target field, and its effects show in the device chain (`device-chain`, `device_chain.clj:132`); `clip-section` (`:72`) adds `timeline-clip-take` ("On Take 2", "From Take 2"); `timeline-section` (`:274`) counts main-lane clips and takes.
- `views/components/visual_editors/timeline/drop.clj` (existing, T2): `preset-target` (`:26`) on a `:take` row uses `:track-id` and adds `:take-id`; `effect-target` (`:44`) refuses a `:press`, `:automation` or `:blackout` clip and a lane row's background.
- `laser-show.css.canvas` (existing, T2): `tl-take-lane`, `tl-comp-highlight`, `tl-range`, `tl-mark`, `tl-curve` and `tl-blackout`, beside `tl-lane` (`css/canvas.clj:47`), made as its neighbours are.
- PR-Q's clip menu (Q3, `:on-context-menu` in `canvas_interaction.clj`): T2 adds Split at Cursor, and on a lane clip Copy to Main Lane (a comp of the clip's extent). Whichever of Q3 and T2 lands first builds the hook.

## 6. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:chains :shows id :tracks … :takes]` | document | take ops through `:timeline/apply-op`; PR-R's pass handler through `model/add-take` | yes / yes |
| a leaf track's `:takes-shown?` | document, live field (`history.clj:63`) | `:show-takes`, `:insert-take` | no / no (saved); an undo keeps it as it is (P-13) |
| an item's `:take-id`, `:timeline/offset`, `:take/source` | document | ops, normalize | yes / yes |
| `[:ui :timeline-editor id :audition]` `{track-id take-id}` | UI state, session | `:timeline/audition-take`; pruned after an op, not after an undo (P-13), so it is read through `takes/audible` | no / no |
| `[:ui :timeline-editor id :range]` `{:track-id :take-id :start :end}` (`:take-id` nil: the main lane) | UI state, session | `:timeline/select-range`, `:timeline/swap-take`; cleared by `:timeline/clear-selection`, `:timeline/select-items :replace`, pruning | no / no |
| the render context's `:audition` | a per-tick value on the show clock thread | `show-clock/render`, through `shows/audition-at` on the tick's state | — |
| `playing-items`'s `:pass` `{:tracks :fx? :slots :bed? :blackout?}` | PR-R's recording runtime, while a pass records (PR-R §4 `pass-quiet`) | PR-R's `render-cue` change; read by the render and PR-P's replay stage | — |
| `:renaming-id [t k]` | view-local (`fx/ext-state`, `timeline_editor.clj:1044`) | the lane header | — |

The editor reads audition and range through `subs/timeline-ui` (`subs.clj:273`), already passed to `editor-body`. New and Open drop `[:ui :timeline-editor]` (`test/laser_show/state/persistent_test.clj:384`), so neither outlives a session. The render and PR-P's replay read an audition only while the editor shows that show (`shows/audition-at`, the `edited-cells` precedent), so a show played from the Shows tab or by timecode always plays its main lanes.

## 7. Events and effects

| Event / op | Exists? | Dispatched from (file:line) | Undo label | Pure? |
|---|---|---|---|---|
| `:timeline/apply-op` | exists (`events/handlers/timeline.clj:162`) | as below | the op's `op-label` | yes |
| ↳ `{:op :add-take :track-id :take {:id :name :span :mode :items :recorded :quiet}}` | **NEW** | tests, the walk; PR-R calls `model/add-take` in its own handler | "Record Take 3" (`"Record " + name`) | yes |
| ↳ `{:op :split-clips :clip-ids :at}` | **NEW** | `on-key` ⌘E (`timeline_editor.clj:418`), the clip menu | "Split Clip", "Split 3 Clips" | yes |
| ↳ `{:op :comp :track-id :take-id :start :end}` (no range: the whole take) | **NEW** | lane menu Use Whole Take, clip menu Copy to Main Lane | "Comp Take" | yes |
| ↳ `:rename-take`, `:delete-take`, `:delete-takes`, `:move-take`, `:insert-take`, `:duplicate-take` (§8.11) | **NEW** | `take-header-row`'s field and menu; the track menu | "Rename Take", "Delete Take", "Delete Take Lanes" or "Delete Unused Take Lanes", "Move Take", "Insert Take Lane", "Duplicate Take" | yes |
| ↳ `:show-takes` `{:track-id :shown?}` | **NEW** | `timeline-track-takes-<i>`, track menu | none: a live field | yes |
| ↳ `:move-clips` with `:to-take` | op exists (`model.clj:539`) | `on-release` (`timeline_editor.clj:400`) | "Move Clip to Take Lane" | yes |
| `:timeline/select-range` `{:show-id :track-id :take-id :start :end :snap?}` | **NEW** | `on-release` | none (UI) | yes |
| `:timeline/comp-range` `{:show-id}` | **NEW** | `on-key` Enter | "Comp Take 2", its own effects label | yes |
| `:timeline/swap-take` `{:show-id :direction :next\|:prev}` | **NEW** | `on-key` ⌘↓/⌘↑ | "Comp Take 3" | yes |
| `:timeline/comp-take-into-range` `{:show-id :track-id :take-id}` | **NEW** | `on-release`, a click on a lane | "Comp Take 2" | yes |
| `:timeline/audition-take` `{:show-id :track-id :take-id}` (same take again: off) | **NEW** | `timeline-take-audition-<i>-<j>` (`header.clj`), lane menu | none (UI) | yes |
| `:timeline/clear-selection`, `:timeline/select-items` | exist (`:195`, `:176`) | as today | — | yes |
| `:timeline/add-preset-to-track` with `:take-id` | exists (`:329`) | `drop.clj:26` on a lane row | "Add Clip" | yes |

The comp events read the range and the take from state, never from the event (stale-closure rule, `docs/STALE_CLOSURES.md`). No effect key is added: nothing here does I/O. The show lock refuses none of them (`events/show_lock.clj:34`), as it refuses no clip edit (S-5); their Undo waits for the unlock.

## 8. Data examples and invariants

**8.1 Normalize.** Tracks: `t1` with takes `[k1]`, `t2` with none; `f` a folder.

| In | Out |
|---|---|
| an old show, no take keys | the same map (`identical?`) |
| item on `t1` with `:take-id k1` | unchanged |
| item on `t1` with `:take-id k9`; item on `t2` with `:take-id k1` | `:take-id` removed |
| item on a deleted track with `:take-id k1` | moved to the first leaf (`:389`); its `:take-id` stays only if it names a take of that leaf |
| lane item with `:take/source`; main item with `:take/source {:take-id k9 …}` | `:take/source` removed |
| main item with `:take/source {:take-id k1 :item-id gone}` | kept (no highlight) |
| `:timeline/offset` `"2"`, `##NaN` or `##Inf`; `0.0`; `−1.0` | removed; removed (absent when 0); kept |
| `f` with `:takes` | `:takes` removed |
| a take with no `:id`; a span that isn't two numbers | the take removed; the span removed |
| spans `[[8 4]]`, `[[-2 3]]`, `[[0 4] [3 6]]`, `[[0 4] [4 6]]`, `[[0 0.01]]` | `[]`, `[[0 3]]`, `[[0 6]]`, `[[0 6]]`, `[]` |
| `k1` spans `[[0 8]]`, a lane item `[10 11)`; or `[7 9)` | `[[0 8] [10 11]]`; `[[0 9]]` |
| two takes `k1` on `t1` | the second removed; items naming `k1` stay on the first |
| `t1` with `:takes-shown? true` and no takes | unchanged |

Invariants: normalizing twice gives the first result `identical?`; every `:take-id` names a take of its own track; spans are in normal form and cover their items.

**8.2 `add-take`** (track `t`, `:replace` unless said; every copy has a fresh id; `m…` are hand-made clips, so unbacked; "backed" is C-2's):

| # | Before | Pass | After |
|---|---|---|---|
| 1 | no takes, no items | `k1 [0 8]`: `v1 [1 2)`, `p1 [1 1.25)` | `:takes [{k1 "Take 1" [[0 8]]}]`; `v1`, `p1` on `k1`; main `v1c ⟵k1/v1`, `p1c ⟵k1/p1` |
| 2 | row 1 | `k2 [0 8]`: `v2 [3 4)` | takes `[k1 k2]`; `v1c`, `p1c` gone (backed by `k1`, so no Kept take); `v2` on `k2`; main `v2c ⟵k2/v2`; `k1` unchanged |
| 3 | row 2 | `k3 [0 8]` `:overdub`: `v3 [5 6)` | takes `[k1 k2 k3]`; `k3` holds `v2′ [3 4)` (a copy of `v2c`, no source) and `v3`; main `v2′c ⟵k3/v2′`, `v3c ⟵k3/v3` |
| 4 | main `m1 [6 10)` | `k1 [0 8]`, no items | takes `[Kept 1, k1]`; Kept 1 `[[0 8]]` holds `m1′ [6 8)`; main `m1 [8 10) +2.0`; `k1` `:spans [[0 8]]`, no items. A second replace over `[0 8]` makes no Kept take, and nor does one after Kept 1 is comped back: its copy is backed |
| 5 | main `m2 [12 20)` | `[16 24]`, no items | Kept 1 holds `m2′ [16 20) +4.0`; main `m2 [12 16)` |
| 6 | main `m3 [0 32)` | `[8 16]`: `v4 [9 10)` | Kept 1 holds `m3″ [8 16) +8.0`; main `m3 [0 8)`, `m3′ [16 32) +16.0`, `v4c` |
| 7 | main group `g [0 8)`, children `c1 [1 2)`, `c2 [5 7)` | `[4 6]`, no items | Kept 1 holds `g″ [4 6) +4.0`; main `g [0 4)`, children unchanged, and `g′ [6 8) +6.0` with `c1′ [1 2)`, `c2′ [5 7)` (fresh ids; `c2′` shows from 6) |
| 8 | — | `[8 16]`: `v5 [7.5 8.5)`, `p5 [7.9 8.0)` | `v5 [8 8.5) +0.5` on the lane; `p5` dropped (it starts before 8); main `v5c [8 8.5) +0.5` |
| 9 | `k1` spans `[[0 8]]` | `{:id k1 :span [16 24]}`: `v6 [17 18)` | `k1` spans `[[0 8] [16 24]]`; `v6` on `k1`; main `v6c ⟵k1/v6` |
| 10 | main `m4 [7.98 8.5)` | `[8 16]`, no items | Kept 1 holds `m4′ [8 8.5) +0.02`; `m4` gone from the main lane: 0.02 beats would be left before 8 |
| 11 | main `m5 [2 3)` on `t`, `m6 [2 3)` on `u` | `[0 8]` on `t` | Kept 1 on `t` holds `m5′`; `m5` gone; `m6` unchanged |
| 12 | — | items carrying `:track-id u :take-id kx :take/source …` | `t`, `k1`, no source |
| 13 | anything | span `[8 8]` or `[8 8.03]` | identical |
| 14 | anything | `track-id` a folder or unknown | identical |
| 15 | row 1, then `v1` deleted from `k1` | `k2 [0 8]`, no items | `v1c` is unbacked now: Kept 1 holds its copy; `p1c` is backed and just goes |
| 16 | row 1, then `v1c` quantized or nudged to 1.25 (`p1c` goes with it, Q-T7); or `v1c`'s end dragged to 3 | `k2 [0 8]`, no items | moved, `v1c` and `p1c` are unbacked (their origins moved): Kept 1 holds both where they are now. Dragged long, `v1c` alone is unbacked (it overruns `v1`): Kept 1 holds it whole, and `p1c` just goes |
| 17 | row 1, then an effect added to `v1c`; or `v1c` trimmed to `[1 1.5)` | `k2 [0 8]`, no items | with the effect, `v1c` is unbacked: Kept 1 holds it, its effect included. Trimmed, it is still `v1` cut to its window, so backed: no Kept take, and a comp of `k1 [1 1.5)` gives it back |
| 18 | the Look track: main `f0 [0 8)`, an FX item no take holds, and a clip `n0 [2 3)` | `k1 [0 8]` `:overdub`, `:quiet {:fx? true}`: the new look `f1 [0 8)` | `f0` wasn't heard: Kept 1 holds `f0′`, and it leaves the main lane; `k1` holds `n0′` (heard) and `f1`; main `n0′c ⟵k1/n0′`, `f1c ⟵k1/f1`. The old look doesn't stack on the new one |
| 19 | the VIBE track: main `b0c ⟵k0/b0`, a bed clip, and `c0c ⟵k0/c0`, a vibe change | `k1 [0 8]` `:overdub`, `:quiet {:bed? true}`: `b1 [0 8)` | `k1` holds `c0c′` (a press plays through a pass, so it was heard) and `b1`; `b0c` just goes, backed by `k0`, so no Kept take; main `c0c′c`, `b1c` |
| 20 | the HIT track, in row 18's pass: main `v0 [1 2)` and an FX item `f9 [0 8)` dragged onto it | `k2 [0 8]` `:overdub`, `:quiet {:fx? true}`: `v1 [3 4)` | `f9` wasn't heard either: Kept 1 on this track holds it; `k2` holds `v0′` and `v1`. Without `f9` it is row 3 |

**8.3 Cutting and splitting.** `clip-to item a b` (the first piece keeps the id):

| Item | `[a b)` | Result |
|---|---|---|
| `c [2 6)` | `[0 8)` | `c` itself |
| `c [2 6)` | `[3 5)` | `c [3 5) +1.0` |
| `c [2 6) +0.5` | `[4 8)` | `c [4 6) +2.5` |
| `c [2 6) −1.0` (its content starts at 3) | `[4 8)`; `[0 3)` | `c [4 6) +1.0`; `c [2 3) −1.0`, which draws nothing |
| `c [2 6)` | `[6 8)`; `[5.97 8)` | nil; nil (0.03 left) |
| press `p [3 3.4)` | `[0 3.2)`; `[3.2 8)` | `p` whole; nil |
| group `g [0 8)` | `[4 8)` | `g [4 8) +4.0`, children unchanged |
| automation `a [0 16)`; `:fx` item `f [0 16)` | `[4 8)` | `a [4 8) +4.0`, `:points` whole; `f [4 8) +4.0`, `:effects`, `:fx/cell` and `:fx/beat-offset` as they were |
| blackout `b [12 16)` | `[0 14)`; `[13 14)` | `b [12 14)`; `b [13 14) +1.0`: the part inside goes on darkening, `:recorded` as it was |

`{:op :split-clips :clip-ids #{…} :at b}` (`b` snapped unless `:snap? false`; the editor sends the cursor):

| Item | `:at` | Result |
|---|---|---|
| `c [0 8)` | 3.0 | `c [0 3)`, `c′ [3 8) +3.0` (fresh ids inside) |
| `c [2 6) +1.0` | 4.0 | `c [2 4) +1.0`, `c′ [4 6) +3.0` |
| `c [2 6) −1.0` | 4.0 | `c [2 4) −1.0`, `c′ [4 6) +1.0` |
| `c [0 8)` | 0.0, 8.0 or 7.97 | unchanged (a part would be under 1/16 beat) |
| a press | any | unchanged |
| lane item on `k1`; main item `⟵k1/v1` | 4.0 | both halves keep `:take-id`; both keep the source |

**8.4 Comp.** Track `t`: `k1` spans `[[0 8]]`, items `a1 [1 2)`, `a2 [5 7)`; `k2` spans `[[0 8]]`, item `b1 [3 4)`; main `a1c ⟵k1/a1`, `a2c ⟵k1/a2`.

| Op | Main lane after |
|---|---|
| comp `k2 [0 4)` | `a1c` gone; `b1c [3 4) ⟵k2/b1`; `a2c` stays |
| comp `k2 [2 6)` | `a1c` stays; `a2c [6 7) +1.0`; `b1c` |
| comp `k2 [6 12)` | `a2c [5 6)`; nothing added: `k2` covers only `[6 8)` and is silent there; `[8 12)` untouched |
| comp `k1`, no range | fresh copies of `a1`, `a2` |
| comp `k2 [10 12)`; comp `k9` | identical |
| main also has a hand-made `h1 [3 5)`; comp `k2 [0 4)` | as the first row, and first a take Kept 1 `[[0 4]]`, just above `k2`, holding `h1′ [3 4)` (step 5 of C-3); main `h1 [4 5) +1.0` |
| `a1c` quantized to `[1.25 2.25)`; comp `k2 [0 4)` | first Kept 1 `[[0 4]]` holding `a1c` as it is, `[1.25 2.25)`; then as the first row |
| an effect added to `a2c`; comp `k2 [2 6)` | first Kept 1 `[[2 6]]` holding `a2c′ [5 6)` with the effect; then as the second row: `a2c [6 7) +1.0` keeps its effect |
| comp `k2 [0 4)`, then comp `k1 [0 4)` | the second comp keeps nothing (`b1c` is backed by `k2`): main `a1c′ ⟵k1/a1`, `a2c`. Swapping back and forth (⌘↓, ⌘↑) never makes a Kept take |

Invariants: lane items never change (R-4); unbacked main-lane content in the comped range is kept in a take first, as `add-take` keeps it, and with none no take is added; afterwards the main lane in `[a b) ∩ spans(k)` holds only backed copies of `k`'s items there (and marks that started before it); nothing outside it changes; each copy's `:target` equals its source's (S-1).

**8.5 Trim with offsets** (Q-T3 a). `trim-start`, snapping off: `offset′ = offset + (s′ − s)`, with the start kept in `[0, end − min-clip-length]` as today:

| Clip | `:to` | Result |
|---|---|---|
| `c [1 5)` | 2.0 | `c [2 5) +1.0`: the content stays in place |
| `c [1 5) +1.0` | 0.5; 0.0 | `[0.5 5) +0.5`; `[0 5)`, offset removed |
| `c [1 5)` | 0.0 | `[0 5) −1.0`: the content still starts at 1, and the clip draws nothing in `[0 1)` (today it would start at 0) |
| `c [1 5) +0.5` | −3.0 | `[0 5) −0.5`: the start stops at 0, the content stays at 0.5 |
| `c [2 5) −1.0` | 3.0; 4.0 | `[3 5)`, offset removed; `[4 5) +1.0`: dragged back, as a split leaves its second half |
| group `g [2 8)`, child `c1 [3 4)` | 1.0 | `g [1 8) −1.0`: nothing in `[1 2)`; from 2 the group's clock and `c1`'s window are as they were |
| automation `a [4 16)` | 6.0; 2.0 | `[6 16) +2.0`; `[4 16)`: its start stops at its curve's own beat 0, so the curve never moves |
| automation `a [6 16) +2.0` | 3.0 | `[4 16)`, offset removed |
| `:fx` item `f [4 8)`; `:blackout` `b [4 8)` | 2.0 | `f [2 8) −2.0`: it applies from 2, on the look's clock as before; `b [2 8) −2.0`: dark from 2. The edge just moves |

`trim-end` is unchanged: its content already stays. Existing tests check only start and length (`test/laser_show/timeline/model_test.clj:142`, `test/laser_show/events/timeline_handlers_test.clj:308`), so they stay green; their trims past the content's start (`:144`, `:314`) now also leave a negative offset. PR-P pulses `:cue` at a recorded clip's origin, when the origin lies inside the clip, before its end (PR-P §7.3). Trimmed later or cut, a clip's origin is before its start, so it pulses nothing; dragged earlier, it keeps its origin, and pulses there.

**8.6 What plays** (`model/playing-items`, item by item `takes/plays?`):

| Item | Muted | Audition | `:pass` | Plays? |
|---|---|---|---|---|
| main on `t1` | — | — | — | yes |
| lane `t1/k1` | — | — | — | no |
| lane `t1/k1`; main `t1`; main `t2`; lane `t1/k2` | — | `{t1 k1}` | — | yes; no; yes; no |
| main `t1`; lane `t1/k1` | `#{t1}` | `{t1 k1}` | — | no; no |
| main `t1` | — | `{t1 k9}`, no such take | — | yes (`audible` drops the entry) |
| main `:fx` item; main `:automation :slider-1`; main `:automation :slider-2`; a clip on `t1`; a bed clip on `t2`; a `:blackout` item on `t3` | — | — | `{:tracks #{t1} :fx? true :slots #{:slider-1} :bed? true :blackout? true}` | no; no; yes; no; no; no |
| lane `t1/k1` | — | `{t1 k1}` | `{:tracks #{t1}}` | no: a pass quiets its tracks' auditioned lanes too |

A show with no muted track, no take and no `:pass` gives `(:items cue)` itself. `playing-key` of that show is `{:muted #{} :audition {} :pass nil}`, and it changes only when one of those inputs does.

**8.7 Which take.** ⌘↓ and ⌘↑ comp the next or the previous take into the range, skipping a take none of whose spans meets it (Live skips an empty lane, 21.6; a take's recorded silence counts here, so swapping to it clears the range). Takes `k1 [[0 8]]`, `k2 [[0 8]]`, `k3 [[16 24]]`, `k4 [[0 8]]`; range `[2 4)`.

| Range on | ⌘↓ / ⌘↑ | Picks |
|---|---|---|
| lane `k1` | ↓ | `k2`, and the range moves to `k2` |
| lane `k2` | ↓ | `k4`: no span of `k3` meets `[2 4)` |
| lane `k4`; lane `k1` | ↓; ↑ | nothing (no wrap) |
| main, most of it from `k2` (its comp regions, §8.8; the upper take on a tie) | ↓ | `k4`; the range stays on the main lane |
| main, no sources | ↓; ↑ | `k1`; `k4` |

`reusable-take` (the first take, top to bottom, that a pass made (it has `:recorded`) or that is empty, with no span or item ending after `start`; so a Kept take is never picked): `k1 [[0 8]]` at 16 → `k1`, at 4 → nil; `k1 [[0 8]]`, `k2 [[16 24]]` at 12 → `k1`; an empty lane at the top → it, at any start; Kept 1 `[[0 8]]` above `k1 [[0 8]]`, at 16 → `k1`. `next-take-name`: `["Take 1" "Take 2"]` → "Take 3"; `["Take 1" "Chorus"]` → "Take 2"; after deleting Take 2 of three → "Take 4"; `["Kept 1" "Take 1"]` with "Kept" → "Kept 2".

**8.8 Highlights** (`comp-regions`; a region is where a copy's origin, start − offset, equals its source's within 1e-9, over the part of the copy's window inside the source's): `a1c [1 2) ⟵k1/a1`, `a1 [1 2)` → `{k1 [[1 2]]}`; `a1c` cut to `[1.5 2) +0.5` → `{k1 [[1.5 2]]}`; `a1c` moved to `[1.5 2.5)` → `{}`; `a1c` extended to `[1 3)` → `{k1 [[1 2]]}`; `a1c` dragged earlier to `[0.5 2) −0.5` → `{k1 [[1 2]]}`, its origin still 1 (it overruns `a1`, so it is unbacked, C-2); `a1` deleted → `{}`. A comp from a silent part leaves no copy, so no highlight there (Q-T8).

**8.9 Length** (Q-T4 a): main ends at 2.0 → 2.0, as today; plus `k1 [[0 16]]` → 16.0; an empty show whose first pass was `[0 8)` with no presses → 8.0, so its switched-on loop `[0 8)` keeps fitting (`loop-inside`, `model.clj:739`).

**8.10 Editor input** (T2, but ⌘A in T1):

| Press on | Modifiers | Drag? | Result |
|---|---|---|---|
| main-lane background | none | yes | marquee, as today |
| a track row's background, or a clip on a track or lane row | Alt | yes | range on that row's lane (a track row's is its main lane) |
| a lane row's background | none | yes | range on that lane |
| a clip on any row | none | yes | move, as today; one clip dropped on another row lands on that row's lane: a track row gives `:to-track`, a lane row `:to-track` and `:to-take` (any track's) |
| a lane row's background | none | no | with a main-lane range on the same track: comp this take into it (21.6); else clear the selection and set the cursor, as a lane press does today |
| a folder row | any | any | as today |

| Key, canvas focused | Needs | Result |
|---|---|---|
| Enter (claimed, P-14) | a range on a lane | `:timeline/comp-range` |
| ⌘↓ / ⌘↑ | a range | `:timeline/swap-take` |
| ⌘E | a clip selection | `:split-clips` at the cursor |
| ⌘A (T1) | — | the items of the rows shown: lanes hidden, and before T2 every lane, left out (P-12) |

**8.11 Take edits** (track `t`: Kept 1, `k1` holding `v1` and `p1`, `k2` holding `v2`; main `v1c ⟵k1/v1`, `p1c ⟵k1/p1`). A take that goes takes its items with it; were they left, normalize would drop their `:take-id` and they would play on the main lane.

| Op | After |
|---|---|
| `:rename-take {:take-id k1 :name "Verse"}`; `:name ""` | `k1` named "Verse"; its `:name` removed, so it shows "Take n" by place |
| `:delete-take {:take-id k1}` | `k1`, `v1` and `p1` gone; `v1c` and `p1c` stay, and normalize drops their `:take/source` |
| `:delete-takes {:unused? true}` | Kept 1 and `k2` gone, with their items: no main-lane copy names them (`used-take-ids`); `k1` stays |
| `:delete-takes {}` | `:takes` removed, and every lane item of `t`; the main lane stays, its sources dropped |
| `:move-take {:take-id k2 :to 0}`; `:to 9` | `[k2 Kept 1 k1]`; `[Kept 1 k1 k2]` (clamped) |
| `:insert-take {:take-id k1}`; `{:index 0}`; `{}` | an empty "Take 3" (`next-take-name`) just below `k1`; at the top; at the bottom; each also shows the lanes |
| `:duplicate-take {:take-id k1}` | "Take 3" just below `k1`, with its spans but no `:recorded` (a duplicate isn't a pass: PR-P §11.14, so its FX items join no group), and copies of `v1` and `p1` (fresh ids, the same timing); the main lane unchanged |
| `:show-takes {:shown? false}`; `{:shown? true}` on a track with no takes | `:takes-shown?` removed, no undo step; identical |
| any of them with a folder's id, or a take that isn't on `t` | identical |

## 9. Tests (named test vars and their fixtures)

**T1 step 1, the pins, committed and green at `426648c2` before anything changes:**
- `laser-show.timeline.takes-pin-test/pre-takes-show-plays-as-recorded-test` (**NEW**). Fixture `test/laser_show/timeline/pre_takes/show.edn`: a show with two folders, a muted track, a track with effects, a group clip with nested timed children, a clip with a sine modulator and a loop, opened as File > Open opens it (`persistent/apply-loaded-project`). Its frames at beats 0, 1.5, 7.25 and 12.5 (`contact-sheet/cue-ticks`, hashed as `legacy_shows_test.clj:106` does) equal `pre_takes/golden.edn`, written by its `record-golden!` at `426648c2`.
- `laser-show.timeline.takes-pin-test/pre-takes-show-normalizes-identical-test`: the opened show is `identical?` to its normalization.
- `laser-show.state.persistent-test/recorded-show-round-trips-test` (**NEW**, the one round-trip pin of all four plans; PR-R and PR-P reuse it) with fixture `test-resources/recorded-shows/recorded-show.edn` (**NEW**): one library show holding every C-1/C-2 key from all four plans, in T1's normal form. Takes with `:spans`, `:recorded` and `:takes-shown?`, and a Kept take; a track's `:record {:input #{:hit}}` (PR-R §0); lane items, `:timeline/offset` and `:take/source`; voice clips whose `:recorded` has `:role`, `:voice`, `:cell`, `:vibe`, `:session`, `:pass` and `:allow-audience?` (PR-R §0); press items with `:recorded {:session :pass}`, one with `:press {:continued? true}`, and `:role :vibe` presses with `:press {:to :from :src}`, one of them with `:pulse? false` (PR-P §7.3, §11.12); and PR-P's `:fx` and `:automation` items (PR-P §7.1), and a `:blackout` item with `:recorded {:session :pass}` (PR-R). It saves and loads `=`, the project clean, no undo entry, and `normalize-timeline-cue` leaves it `identical?`. It passes before T1 (P-2), so it pins the format.
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: **NEW** metric `:tick-show-plain`, one show of four tracks and 200 clips playing, no takes; its baseline in `test/laser_show/perf/scorecard.edn` is recorded before T1 (R-7). It sits beside PR-P's `:tick-show`, a show with replay items (PR-P §7.10), and T1 adds `:tick-show-takes`, the same show with three takes a track, with its baseline in the commit that adds it.

**T1:**
- `laser-show.timeline.takes-test` (**NEW**): `merge-spans-test`, `plays?-examples-test`, `audible-test`, `comp-regions-examples-test`, `swap-take-id-examples-test`, `reusable-take-examples-test`, `next-take-name-test`, `used-take-ids-test`: §8's tables.
- `laser-show.timeline.model-test` (existing; `op-cue`, `clip` fixtures `:310`, `:316`): `normalize-takes-examples-test` (§8.1); `random-cue` (`:225`) gains take keys, so `normalize-timeline-cue-idempotent-test` (`:239`) covers them; `clip-to-examples-test`, `split-clips-examples-test` (§8.3); `backed-examples-test` (C-2: a copy as `add-take`, a comp and a split make it, shortened, moved, quantized, duplicated, extended, with an effect added, and after its source moved or went); `add-take-examples-test` (§8.2, all 20 rows); `comp-examples-test` (§8.4); `take-edits-examples-test` (§8.11); `trim-start-keeps-content-in-place-test`, `trim-before-content-keeps-it-in-place-test` (§8.5's rows before the content's start: the negative offset, the start stopping at 0, dragging back) and `automation-trim-keeps-its-curve-test` (§8.5); `playing-items-examples-test` and `playing-key-test` (§8.6: the same cue and an equal key give an equal result; an old show gives `(:items cue)` itself); `copies-keep-replay-keys-test` (add-take, comp, duplicate and split keep `:recorded`, `:role`, `:fx/cell`, `:fx/beat-offset`, `:slot`, `:points`; a split's second half has its origin before its start, so PR-P's `:cue` rule skips it, and the first half keeps it); `move-clips-between-lanes-test`; `delete-tracks-removes-its-takes-test`; `move-tracks-keeps-takes-test`; `content-end-counts-take-spans-test` and `loop-fits-a-recorded-span-test` (§8.9); `op-label-test` (`:413`) gains every label in §7; `random-op` (`:379`) gains the take ops, so `apply-op-output-is-normalized-test` (`:401`) covers them.
- `laser-show.timeline.shows-test/audition-at-test`: the open editor's show gives its audition; another show, a closed editor or no audition give nil.
- `laser-show.timeline.layout-test/main-rows-hold-main-lane-items-test` (P-8 turned around): a track row's `:clips` and a folder's `:summary-clips` leave lane items out; `visible-item-ids-test`: the rows' items, no lane's.
- `^:os-specific` `laser-show.ui-test.timeline-editor-test/select-all-leaves-lane-items-test` (**NEW**, headless; the file's fixtures, the show given a take by `model/add-take` through `events/write-state!`): SHORTCUT+A then Delete leaves every lane item and its take (P-12).
- `laser-show.timeline.takes-walk-test/takes-walk-test` (**NEW**): seeds `(walk/seeds "TAKES_FUZZ" [1 2 3 4 5])`, ids from `walk/counting-uuids`, 300 steps a seed, from: `add-take` (both modes, sometimes reusing a take, sometimes with a `:quiet`), `:comp`, `:split-clips`, `:move-clips` (with and without `:to-take`), quantize-like moves of one item by ±0.05, `:trim-start`, `:trim-end`, `:add-effect` on a main-lane copy, `:delete-clips`, `:duplicate-clips`, `:set-clip-track`, `:delete-take`, `:delete-takes`, `:duplicate-take`, `:insert-take`, `:move-take`, `:delete-tracks`, `:show-takes`. Its passes hold every item kind: voice clips (presets and groups), presses, `:fx`, `:automation` and `:blackout` items. Each item that draws starts with its own `:target`. After every step:
  1. the cue is `identical?` to its normalization;
  2. R-4, lanes: every lane item of a take is still one, unless the step deleted it, its take or its track, or moved it off its lane; a split's halves cover the original window with its origin; only a move (`:move-clips`, `:set-clip-track`) puts a lane item on a main lane, so after `:delete-take`, `:delete-takes` and `:delete-tracks` none of their items is left anywhere;
  3. R-4, the main lane: every main-lane item that an `add-take` or a `:comp` removed or cut was backed before it (C-2, checked on the cue before the step), or is in that step's Kept take afterwards, cut to the span, with the same origin and otherwise equal but for ids; a step that removed nothing unbacked added no Kept take; and an overdub's take holds no copy of a layer its `:quiet` silenced;
  4. S-1: no target appears that didn't exist, and a copy's target equals its source's when made;
  5. R-5: with `presets/generate-frame` stubbed as `frame_service_test.clj:314` does, the show renders at beats 1, 5 and 9 exactly as the same show with its lane items and takes removed;
  6. spans cover their items, and `content-end` is at least every span's end.

  A failure prints `TAKES_FUZZ_SEED=<n>` and the shrunk steps (`walk/shrink`). Before merging: `TAKES_FUZZ_SEEDS=200`.
- `laser-show.timeline.playback-test/clip-timing-ctx-offset-test`: beat 3.0 of a clip at 2.0 with offset 2.0 is local 3.0; `:window-beats` stays 3.0.
- `laser-show.services.frame-service-test` (existing; `test-timing-ctx` `:37`): `lane-items-dont-play-test`, `auditioned-take-plays-instead-of-the-main-lane-test`, `audition-of-a-missing-take-is-ignored-test`, `split-clip-renders-as-the-whole-test` (a sine-rotated circle, split at 2.0, gives the same points at 1.5, 2.25 and 3.0), `negative-own-time-draws-nothing-test` (a clip trimmed from `[1 5)` to `[0 5) −1.0` gives `{}` at 0.5, a group's children included, and from 1 the points the untrimmed clip gives), `no-light-items-draw-nothing-test` (`:press`, `:fx`, `:automation` and `:blackout` items alone give `{}`).
- `laser-show.services.show-clock-test/audition-reaches-only-the-edited-show-test`: two shows playing, the editor on one with an audition: only that one's lane plays; editor closed: neither. `legacy-shows-test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test` (`legacy_shows_test.clj:321`) stays green.
- `laser-show.state.history-test/takes-shown-is-a-live-field-test` (P-7 turned around: no undo step, not unsaved, and an undo of the pass that showed the lanes keeps them shown, P-13); `laser-show.state.persistent-test/takes-shown-is-saved-test`.
- `laser-show.routing.targets-test/press-items-draw-nowhere-test` (P-4); `laser-show.routing.refs-test/lane-item-targets-are-named-and-rewritten-test` (P-5).
- `laser-show.events.shows-handlers-test/duplicate-keeps-takes-consistent-test` (P-1).
- `laser-show.events.timeline-handlers-test` (existing; `show-state` `:21`, `run` `:29`): `take-ops-are-one-undo-step-test` through `events/handle-event-pipeline`, as `drop-is-one-undo-step-test` (`:761`) does; `show-takes-is-no-undo-step-test`.
- Step 7 (after Q1): `laser-show.timeline.model-test/press-goes-with-its-clip-test`: move, nudge, duplicate and delete of `v7c` carry `p7c` (PR-Q's §7 fixture); an old show's ids come back unchanged.

**T2:**
- `laser-show.timeline.layout-test` (existing): `rows-with-take-lanes-test`, `hidden-lanes-make-no-rows-test`, `track-index-skips-lane-rows-test`, `hit-test-lane-rows-and-marks-test`, `content-beats-counts-take-spans-test`, `automation-points-test` (a cut curve, offset 4.0, starts at its own beat 4); `visible-item-ids-test` gains shown and hidden lanes.
- `laser-show.views.components.visual-editors.timeline.gesture-test` (existing): `range-on-a-lane-test`, `alt-drag-selects-a-range-test`, `move-between-lanes-test` (onto a lane row of its track and of another, and back to a track row), `lane-click-test`, `folder-rows-are-as-today-test` (§8.10).
- `laser-show.views.components.visual-editors.timeline.drop-test` (existing): `preset-drop-on-a-lane-row-test`, `effect-drop-on-a-no-light-item-is-refused-test` (a press, a curve and a blackout refuse it; an `:fx` item takes the drop).
- `laser-show.events.timeline-handlers-test`: `select-range-snaps-test`, `comp-range-test`, `swap-take-test` (§8.7), `comp-take-into-range-test`, `audition-take-toggles-test`, `deleted-take-leaves-no-audition-or-range-test`, `hidden-lanes-leave-the-selection-test`, `undone-take-leaves-a-silent-audition-test` (P-13: the audition stays in UI state, and nothing plays it), `select-items-clears-the-range-test`; `addressed-events` (`:381`) gains the five NEW events, so `edits-never-create-a-show-test` (`:413`) covers them.
- `laser-show.ui-test.takes-test` (**NEW**, headless TestFX; `fixtures/with-toolkit`, `fixtures/with-app`, a show copied from the cue at [0 0] as `timeline_editor_test.clj:62` does, given three takes by `model/add-take` and written with `events/write-state!` as setup): `show-take-lanes-test`, `rename-take-test`, `audition-take-test`, `^:os-specific drag-range-then-enter-comps-test`, `^:os-specific shortcut-down-swaps-the-take-test`, `^:os-specific click-a-lane-comps-into-the-main-range-test`, `lane-menu-take-edits-test` (insert, duplicate, move, delete), `^:os-specific shortcut-e-splits-at-the-cursor-test`, `^:os-specific drag-clip-between-lanes-test`, `^:os-specific select-all-leaves-hidden-lanes-test`, `press-mark-selects-and-deletes-test`. Each state check after an action is in `ui/wait-for!`; chords use `KeyCode/SHORTCUT`.
- `laser-show.ui-test.timeline-editor-test`: `timeline-headers-align-with-lanes` (`:310`) gains a lanes-shown case, which finds a track row's header by its `:index` and a lane's by `timeline-take-header-<index>-<lane>` (today it numbers headers by their place among all rows, `:321-322`); the claims test (`:113`) checks `:enter`; the header-id tests (`zones_test.clj:270`) stay green unchanged.

**Contact sheets** (AGENTS.md "Frames"; `contact-sheet/cue-sheet!`, `contact_sheet.clj:379`): the pin show at `426648c2` and after T1 (the same); a clip whole and split at 2.0 (the same); a show with three takes and the same show without its lanes (the same); the same show with Take 2 auditioned (its frames in place of the main lane's); a clip trimmed before its content's start and the clip as it was (the same, but dark before the content). The as-built note names all five pairs.

## 10. Phases

- **T1 · The take model** (~4 d). Steps, a commit each:
  1. the pins (§9), green at `426648c2`, and the "before" contact sheet; **NEW** `docs/RECORDED_SHOWS.md` with every saved shape of C-1 and C-2 (§4), so R1 and P1 can check theirs against it;
  2. `laser-show.timeline.takes`;
  3. normalize, `content-end`, the offset in `clip-timing-ctx`, `trim-start`;
  4. `clip-to`, the ten ops and their labels, `:to-take`, `:take-id` on `:add-clip`; `items-by-track` deleted; C-3's rules added to `docs/RECORDED_SHOWS.md`, naming each function in full now that it exists (the docs test resolves backticked `laser-show.…/name`s, `test/laser_show/docs_test.clj:188`);
  5. `playing-items` and `playing-key`, the render through them, `shows/audition-at` in `show-clock/render` and the contact sheet's `render`, `live-item-paths`, `targets/cue-refs`, `layout/rows`' main rows without lane items, and ⌘A through `layout/visible-item-ids` (P-12);
  6. the walk, with the 200-seed sweep;
  7. after Q1 merges: `with-partners` in move, duplicate and delete.

  **Done when** §9's T1 tests pass (`clj -M:mac-arm:test -n laser-show.timeline.model-test`, `-n laser-show.timeline.takes-test`, `-n laser-show.timeline.takes-walk-test`, `-n laser-show.timeline.layout-test`, `-n laser-show.services.frame-service-test`, `-n laser-show.state.persistent-test`, `-n laser-show.state.history-test`, and headless `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.timeline-editor-test`), the pins are unchanged and green, `docs/RECORDED_SHOWS.md` holds every shape of §4 and `-n laser-show.docs-test` passes with it (its paths exist and its names resolve), `:tick` and `:tick-show-plain` are inside their bands, kondo is clean, the reflection baseline isn't raised, and the five contact-sheet pairs are named. Speed is *unverified* until then. What the review's probe measured at `426648c2`, on an M1 under a load of 5.6: `muted-track-ids`, which `playing-items` walks the tracks like, under 0.4 µs a tick; `content-end` (every tick through `timeline-cfg`, `animation/show_time.clj:211-212`, for a show without `:timeline/length`) 5.9 µs for 200 clips and 52.5 µs for 2,000, to which T1 adds the spans.
- **T2 · Take lanes and comping** (~5 d): lane rows and headers, drawing, the range and the comp commands, audition, the lane menus, ⌘E, drops and the inspector, the clip menu entries. **Done when** §9's T2 tests pass headless (`clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.takes-test`, then `-n laser-show.ui-test.timeline-editor-test`) with the unit namespaces above.
- **T3 · Later** (Future): dragging a highlight's edge moves a comp's split point (21.7); Delete clears a range; ranges across tracks; Live's T key for audition (it would be taken from the keyboard triggers).

## 11. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| T1 | `performance-recording/t1` | `timeline/takes.clj`; the take section, normalize, `content-end`, `trim-start`, `move-clips`, `:add-clip`, `playing-items` and the op cases in `timeline/model.clj`; `timeline/playback.clj` `:41-60`; `timeline/shows.clj` (`audition-at`); `services/frame_service.clj` `:465-492`; `services/show_clock.clj` `render`; `test/laser_show/test_support/contact_sheet.clj` `render`; `state/history.clj` `:63`; `routing/targets.clj` `cue-refs`; `timeline/layout.clj` `rows`' main-row filter and `visible-item-ids`; ⌘A in `timeline_editor.clj` (`:440-443`) | §9 T1 | nothing; it runs beside Q1 (both add op cases: keep both in `apply-op*`, `op-types`, `op-label`, `random-op`); step 7 after Q1. PR-P's P1 (its `cue-render` refactor of the same `render`s) comes after T1 (PR-P §10). The zones revisions' ZV2 and ZV3 edit `routing/targets.clj` too, but not `cue-refs`: either merges first |
| T2a | `performance-recording/t2-canvas` | `timeline/layout.clj`, `gesture.clj`, `timeline_editor.clj`, `css/canvas.clj` | layout, gesture, UI canvas tests | T1, and R1's and Q2's toolbar edits |
| T2b | `performance-recording/t2-headers` | `header.clj`, `inspector.clj`, `drop.clj`, `events/handlers/timeline.clj` | handler, drop, UI header tests | T1; T2a's lane-row shape (§5 `rows`) is frozen first |

R1 (PR-R) also changes the header rows: T2 goes after R1, or each lane rebases on it by file. One owner merges T2a and T2b and runs the full suites once.

## 12. Contract changes

A–J are in 00 §4 and §5 (2026-12-03). D3's `:blackout?`, K, L and M come from the review (2026-12-03), and 00 §4 doesn't carry them yet.

- **A. C-3's function lives in `model`:** `model/add-take`, as PR-R calls `model/quantize-items` (PR-Q §11 A). Comp, split and the take edits are `model` ops too; `laser-show.timeline.takes` requires nothing.
- **B. C-3's semantics:** §4 C-3. Items are cut to the span, an `:id` naming an existing take appends to it, an overdub take holds what was heard (Q-T2), and `:replace` and comps keep unbacked main-lane content in a "Kept n" take (PR-R §12 e).
- **C. C-1:** `:takes` on leaf tracks only; spans in normal form and widened to their items; `:takes-shown?` a live field.
- **D. C-2:** the offset (any finite number, absent when 0, the clip's own clock only; a clip draws nothing while its own time is below 0: the integrator's Q-T3 ruling, 2026-12-03, which 00 §4 C-2 mirrors); `:take/source` on main-lane items only; marks never cut; `:fx`, `:automation` and `:blackout` items cut like clips; content kept in place by split, comp and trim, and an `:automation` item's trim never moves its curve (PR-P §12).
- **D2. No light of their own:** `takes/no-light-types`; a `:blackout` is a span cut like a clip (PR-P §11.4, PR-R's recorded BLACKOUT).
- **D3. One "which items play":** `model/playing-items` and its cache key `model/playing-key`, for the render and PR-P's `replay/index`; the audition from `shows/audition-at`, the `:pass` `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` from PR-R's render context (PR-R §4 `pass-quiet`). `:blackout?`, which quiets every `:blackout` item while a pass records BLACKOUT, is the review's: 00 §4 C-7 doesn't have it yet.
- **D4. One round-trip pin:** `test-resources/recorded-shows/recorded-show.edn` with `laser-show.state.persistent-test/recorded-show-round-trips-test` (§9); the contract doc is `docs/RECORDED_SHOWS.md`.
- **E. Length:** `content-end` counts take spans (Q-T4).
- **F. C-6:** the editor's events are `:timeline/*` in `show-handlers` (`events/handlers/timeline.clj:670`), so no route is added to `events/handlers.clj:84`.
- **G. R-4, made exact:** a take's items leave it only through a delete (clips, a take, takes, the track, the track list's delete) or a move off the lane (`:move-clips` with `:to-track`, `:set-clip-track`); `:replace` and a comp keep unbacked main-lane content in a Kept take. **R-5:** an audition plays only while the editor shows its show (Q-T5).
- **H. Copies carry a press:** move, nudge, duplicate and delete widen their ids with `model/with-partners` (Q-T7).
- **I. Labels:** every take op has an `op-label` case; `:add-take`'s is "Record " plus the take's name.
- **J. The clip menu:** whichever of Q3 and T2 lands first builds `:on-context-menu` (PR-Q §5 Q3).
- **K. Backed:** C-2's definition (the copy is still its source cut to its own window) replaces "no `:take/source`, or one naming no item still on its take" in C-3 step 5 and in the comp. So `:take/source` is no longer display only, and 00 §4 C-2's comment on it follows.
- **L. Takes and their items:** a take that goes takes its items (§8.11); a Kept take and a duplicated take have no `:recorded` (PR-P §11.14), a Kept take sits just above the take it was made beside, and `reusable-take` never picks either; §8.2 has 20 rows. 00 §4 C-1's example (it lists "Kept 1" below "Take 1") and C-3's count follow.
- **M. An overdub copies only what was heard** (PR-P §11.13): the pass's `:quiet` layers go as in a replace (C-3 steps 3 and 5). 00 §4 C-3 item 3 follows.

## 13. Requirements on other plans

- **PR-R (02):**
  - Call `model/add-take` once per armed track per pass, in the one handler that writes the pass (R-3). Give items in show beats, each with a fresh unique id; add-take keeps those ids on the lane and gives copies new ones, so the copies are found by `:take/source :item-id`.
  - Take each track's take from `takes/reusable-take` at the pass's start (Live's reuse, 21.3), and make a fresh one when it gives nil; a reused take keeps its name and its `:recorded`. Reuse only when every recorded track's `reusable-take` gives a take with the same `[:recorded :session]` and `[:recorded :pass]`, else make a fresh take on each, so lane FX items keep their groups (PR-P §11.14). It never gives a Kept or a duplicated take, which have no `:recorded`. Inside a loop it gives nil once each take there has a cycle ending after the next cycle's start, but a cycle can still land on an older take that ends before the cycle's start, as any pass can. Name a fresh take ("Take 3": one name for all tracks of a pass), or let `next-take-name` do it. Pass `:mode` from your overdub switch, and your `:pass` as `:quiet`, so an overdub copies only what was heard (C-3 step 3).
  - Don't write a span under 1/16 beat (it's ignored). Keep `:recorded` as you want it copied: copies keep it exactly.
  - To show lanes after a pass, put `{:op :show-takes …}` in the same handler: a live field adds no undo step.
  - Draw a pass while it records (00 §4 C-5's live view of a pass, PR-R §4 `recording-overlay`) on the track's main-lane row, where its copy will be.
  - With Record Quantization as its own step (PR-Q §11 C), quantize the pass's lane items and their copies together, not an overdub take's copies of older content: a copy quantized without its source is unbacked (C-2).
  - While a pass records, give `playing-items` your `:pass` through the render context (`render-cue`, PR-R §4), in your shape `{:tracks :fx? :slots :bed? :blackout?}`; PR-P reads the same.
  - An edit to the main lane while a pass records (a Quantize, a nudge) leaves an unbacked copy, which the pass's replace keeps in a Kept take (C-3 step 5).
- **PR-Q (01):** a quantized start moves an item as `move-clip` does, its offset kept; an end changes the duration only; `:take-id`, `:take/source` and `:target` stay. Lane items need no special case, and normalize widens a span a quantized lane item leaves. A quantized copy is unbacked unless its source moved with it, so a later replace or comp keeps it in a Kept take; PR-Q §7's note that a replace loses the move no longer holds.
- **PR-P (04):**
  - Build `replay/index` from `model/playing-items`, with the audition from `shows/audition-at`, and key its cache by the cue's identity and `model/playing-key`. A lane plays, and replays, only while auditioned.
  - FX items cut like clips (PR-P §11.2): a cut keeps `:effects`, `:fx/cell` and `:fx/beat-offset`, and their effects run on the look's clock, so `:timeline/offset` means nothing to them. Automation reads its curve from `:timeline/offset` (§8.3, §8.5).
  - A `:blackout` item (PR-R's) replays as darkness on its show's own frames for its span, read from `playing-items` like the rest; a cut keeps the part inside (§8.3), and it never adds light.
  - The FX group rule compares the session and the pass (`[:recorded :session]`, `:pass`; 01 §7, 04 §7.8), which press items now carry: copies keep `:recorded` exactly, so groups survive `add-take` and comps. On lanes it also compares the takes' `:recorded` (04 §7.8), which a Kept, an inserted or a duplicated take doesn't have, so their items join no FX group.
  - If tap-reaction readers (`vibes/reactions.clj:213`, `:254`) ever read a show, they read `playing-items`.

## 14. Questions for the owner (answered 2026-12-03)

The owner answered Q-T1 and Q-T3; the rest take their recommended answer, as this folder follows the zones plan's rule (`plans/2026-11-19-zones/10-questions.md:5`).

1. **Q-T1. Must a show with takes open in a build from before this change?** **No.** The owner: "don't worry about older builds, i don't care abt backward compatibility." Lane items stay top-level `:items`, every reader in `03a` keeps working, and there is no file version.
2. **Q-T2. What does an overdub take hold?** **What you heard** (recommended; Live does this): the main lane's content in the span, plus what you played. Comping or swapping to it gives back the whole layered result. A layer the pass kept quiet wasn't heard, so it goes as in a replace (C-3 step 3).
3. **Q-T3. Trimming a clip's left edge:** **A, it keeps its content in place, as a split does.** The owner: "dragging a clips left edge should keep content in place, just like ableton, this is expected." The offset follows the edge both ways: dragging it back undoes a split, and dragging it before the content's start leaves the content where it was, with empty space before it (a negative offset; the integrator's ruling, 2026-12-03). An `:automation` item's curve never moves (PR-P §12).
4. **Q-T4. Does a show's length count its takes?** **Yes, every take's spans** (recommended). A loop over a recorded pass keeps fitting, even with an empty main lane; a show whose takes run longer plays dark to their end, unless you set a length.
5. **Q-T5. Where does an audition play?** **Only while the editor shows the show** (recommended). The Shows tab, triggers and timecode always play the main lanes.
6. **Q-T6. Are shown lanes saved with the show?** **Yes, as a live field like a folder's collapse** (recommended).
7. **Q-T7. Do move, nudge, duplicate and delete carry a press with its clip?** **Yes, as Quantize does** (recommended). A replayed tap reaction then fires where its light starts.
8. **Q-T8. Comp highlights:** **only where a copied clip sits** (recommended): no new key.

## 15. Out of scope / alternatives considered

- **Lane items nested in their takes**, so that older builds play only the main lane: rejected (Q-T1: older builds don't matter). Every reader would have to walk them, and `refs/replace-refs` (`routing/refs.clj:423`) would otherwise leave a deleted zone group in a take for a comp to bring back.
- **`add-take`, comp and split in `takes`, with `apply-op` dispatching there:** rejected; it is the cycle of §12 A. **A new low namespace holding `clip-start`, `min-clip-length` and the trims:** a cleaner layering, but it moves code with many callers for no behaviour; refactor in place instead.
- **Negative offsets: chosen** (2026-12-03), where the first plan rejected them. A clip dragged before its content's start keeps the content in place, because the owner asked for it: "dragging a clips left edge should keep content in place, just like ableton, this is expected" (Q-T3). The reason first given against them, that the clip would show its phase-0 state before its content starts, no longer applies: a clip draws nothing while its own time is below 0 (C-2). The rejected alternative is an offset clamped at 0, which moved the content to the new edge. An `:automation` item still stops at its curve's own beat 0, since the curve has no value before it.
- **A copy backed only while it is its source's whole window** (a reading of the PR-Q review's rule): rejected. A comp of part of a take, a split and a shortening trim all make shorter copies that a comp of the same window gives back exactly; counting them unbacked would make a Kept take at every ⌘↓ over part of a take.
- **Alt for a main-lane range** (§8.10) is kept, though some Linux window managers take Alt+drag to move the window: there a lane's range with Enter, and ⌘↓/⌘↑ from it, still comp.
- **Splitting a group's children at the cut:** rejected. Children keep absolute windows (D5) and both halves keep all of them, so dragging an edge back shows them again, as Live keeps notes outside a clip's region.
- **A stored link from a clip to its press:** rejected, as PR-Q rejected it (PR-Q §9): every copy would have to remap it.
- **Live's Draw-mode comp gesture and the T key:** out (T3). A click on a lane fills a main-lane range instead (21.6).
- **Replace or refactor:** refactor in place. `model.clj` gains a take section, ten op cases and the normalize rules; the render's filter grows where the mute filter is; nothing is replaced.

## 16. As built (T1)

On `performance-recording/build`, on top of Q1 (`0e7fea4a`), 2026-12-04, macOS arm64:

| Step | Commit | What |
|---|---|---|
| 1 | `0f8b80d8` | the pins: `takes-pin-test` with `pre_takes/show.edn` and its golden (recorded on `0e7fea4a`, Q1's tree, before any T1 change), `recorded-show-round-trips-test` with `test-resources/recorded-shows/recorded-show.edn`, `:tick-show-plain`'s baseline, NEW `docs/RECORDED_SHOWS.md` (C-1, C-2) |
| 2 | `b8bfdac5` | `laser-show.timeline.takes`, `takes-test` |
| 3 | `9f3a7258` | normalize's take rules, `content-end` with spans, the offset in `clip-timing-ctx`, `trim-start` keeping content in place |
| 4 | `c965f4e9` | `clip-to`, `split-clip`, `backed?`, `add-take`, `comp-take`, the ten take ops and labels, `:to-take`, `:take-id` on `:add-clip`, `items-by-track` deleted; C-3 in the doc |
| 5 | `1ff68126` | `playing-items`/`playing-key`, the render through them, `shows/audition-at` in both `render`s, `live-item-paths`, `targets/cue-refs`, `layout/rows` and `visible-item-ids`, Cmd+A |
| 6 | `d3b0a9c5` | `takes-walk-test` |
| 7 | `924d44a3` | `with-partners` in move, nudge, duplicate and delete |

**Results.** Full unit suite on the merged branch: 2,709 tests, 671,157 assertions, 0 failures. Headless `laser-show.ui-test.timeline-editor-test`: 36 tests, 0 failures; `select-all-leaves-lane-items-test` failed with the Cmd+A change stashed (red first). `TAKES_FUZZ_SEEDS=200`: green (52 s); taking the Kept copy out of `lay-down` fails seeds 1–5 at once. Kondo clean; reflection at its baseline (nothing raised or lowered). The pins never changed after step 1 and stayed green at every step.

**Scorecard** (bytes per call, escape analysis off, macOS arm64): `:tick-show-plain` 722,296 before T1 (its baseline), 718,873 after: −0.5 %, noise inside the band, no claim, baseline kept; `:tick` 8,250,455 → 8,249,798, the same; NEW `:tick-show-takes` 742,625 (three takes a track, 600 lane items that don't play), its baseline.

**Contact sheets** (AGENTS.md "Frames"; `contact-sheet/cue-sheet!`, `contact_sheet.clj:379`): the pin show at `426648c2` and after T1 (the same); a clip whole and split at 2.0 (the same); a show with three takes and the same show without its lanes (the same); the same show with Take 2 auditioned (its frames in place of the main lane's); a clip trimmed before its content's start and the clip as it was (the same, but dark before the content). The as-built note names all five pairs.

## 10. Phases

- **T1 · The take model** (~4 d). Steps, a commit each:
  1. the pins (§9), green at `426648c2`, and the "before" contact sheet; **NEW** `docs/RECORDED_SHOWS.md` with every saved shape of C-1 and C-2 (§4), so R1 and P1 can check theirs against it;
  2. `laser-show.timeline.takes`;
  3. normalize, `content-end`, the offset in `clip-timing-ctx`, `trim-start`;
  4. `clip-to`, the ten ops and their labels, `:to-take`, `:take-id` on `:add-clip`; `items-by-track` deleted; C-3's rules added to `docs/RECORDED_SHOWS.md`, naming each function in full now that it exists (the docs test resolves backticked `laser-show.…/name`s, `test/laser_show/docs_test.clj:188`);
  5. `playing-items` and `playing-key`, the render through them, `shows/audition-at` in `show-clock/render` and the contact sheet's `render`, `live-item-paths`, `targets/cue-refs`, `layout/rows`' main rows without lane items, and ⌘A through `layout/visible-item-ids` (P-12);
  6. the walk, with the 200-seed sweep;
  7. after Q1 merges: `with-partners` in move, duplicate and delete.

  **Done when** §9's T1 tests pass (`clj -M:mac-arm:test -n laser-show.timeline.model-test`, `-n laser-show.timeline.takes-test`, `-n laser-show.timeline.takes-walk-test`, `-n laser-show.timeline.layout-test`, `-n laser-show.services.frame-service-test`, `-n laser-show.state.persistent-test`, `-n laser-show.state.history-test`, and headless `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.timeline-editor-test`), the pins are unchanged and green, `docs/RECORDED_SHOWS.md` holds every shape of §4 and `-n laser-show.docs-test` passes with it (its paths exist and its names resolve), `:tick` and `:tick-show-plain` are inside their bands, kondo is clean, the reflection baseline isn't raised, and the five contact-sheet pairs are named. Speed is *unverified* until then. What the review's probe measured at `426648c2`, on an M1 under a load of 5.6: `muted-track-ids`, which `playing-items` walks the tracks like, under 0.4 µs a tick; `content-end` (every tick through `timeline-cfg`, `animation/show_time.clj:211-212`, for a show without `:timeline/length`) 5.9 µs for 200 clips and 52.5 µs for 2,000, to which T1 adds the spans.
- **T2 · Take lanes and comping** (~5 d): lane rows and headers, drawing, the range and the comp commands, audition, the lane menus, ⌘E, drops and the inspector, the clip menu entries. **Done when** §9's T2 tests pass headless (`clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.takes-test`, then `-n laser-show.ui-test.timeline-editor-test`) with the unit namespaces above.
- **T3 · Later** (Future): dragging a highlight's edge moves a comp's split point (21.7); Delete clears a range; ranges across tracks; Live's T key for audition (it would be taken from the keyboard triggers).

## 11. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| T1 | `performance-recording/t1` | `timeline/takes.clj`; the take section, normalize, `content-end`, `trim-start`, `move-clips`, `:add-clip`, `playing-items` and the op cases in `timeline/model.clj`; `timeline/playback.clj` `:41-60`; `timeline/shows.clj` (`audition-at`); `services/frame_service.clj` `:465-492`; `services/show_clock.clj` `render`; `test/laser_show/test_support/contact_sheet.clj` `render`; `state/history.clj` `:63`; `routing/targets.clj` `cue-refs`; `timeline/layout.clj` `rows`' main-row filter and `visible-item-ids`; ⌘A in `timeline_editor.clj` (`:440-443`) | §9 T1 | nothing; it runs beside Q1 (both add op cases: keep both in `apply-op*`, `op-types`, `op-label`, `random-op`); step 7 after Q1. PR-P's P1 (its `cue-render` refactor of the same `render`s) comes after T1 (PR-P §10). The zones revisions' ZV2 and ZV3 edit `routing/targets.clj` too, but not `cue-refs`: either merges first |
| T2a | `performance-recording/t2-canvas` | `timeline/layout.clj`, `gesture.clj`, `timeline_editor.clj`, `css/canvas.clj` | layout, gesture, UI canvas tests | T1, and R1's and Q2's toolbar edits |
| T2b | `performance-recording/t2-headers` | `header.clj`, `inspector.clj`, `drop.clj`, `events/handlers/timeline.clj` | handler, drop, UI header tests | T1; T2a's lane-row shape (§5 `rows`) is frozen first |

R1 (PR-R) also changes the header rows: T2 goes after R1, or each lane rebases on it by file. One owner merges T2a and T2b and runs the full suites once.

## 12. Contract changes

A–J are in 00 §4 and §5 (2026-12-03). D3's `:blackout?`, K, L and M come from the review (2026-12-03), and 00 §4 doesn't carry them yet.

- **A. C-3's function lives in `model`:** `model/add-take`, as PR-R calls `model/quantize-items` (PR-Q §11 A). Comp, split and the take edits are `model` ops too; `laser-show.timeline.takes` requires nothing.
- **B. C-3's semantics:** §4 C-3. Items are cut to the span, an `:id` naming an existing take appends to it, an overdub take holds what was heard (Q-T2), and `:replace` and comps keep unbacked main-lane content in a "Kept n" take (PR-R §12 e).
- **C. C-1:** `:takes` on leaf tracks only; spans in normal form and widened to their items; `:takes-shown?` a live field.
- **D. C-2:** the offset (any finite number, absent when 0, the clip's own clock only; a clip draws nothing while its own time is below 0: the integrator's Q-T3 ruling, 2026-12-03, which 00 §4 C-2 mirrors); `:take/source` on main-lane items only; marks never cut; `:fx`, `:automation` and `:blackout` items cut like clips; content kept in place by split, comp and trim, and an `:automation` item's trim never moves its curve (PR-P §12).
- **D2. No light of their own:** `takes/no-light-types`; a `:blackout` is a span cut like a clip (PR-P §11.4, PR-R's recorded BLACKOUT).
- **D3. One "which items play":** `model/playing-items` and its cache key `model/playing-key`, for the render and PR-P's `replay/index`; the audition from `shows/audition-at`, the `:pass` `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` from PR-R's render context (PR-R §4 `pass-quiet`). `:blackout?`, which quiets every `:blackout` item while a pass records BLACKOUT, is the review's: 00 §4 C-7 doesn't have it yet.
- **D4. One round-trip pin:** `test-resources/recorded-shows/recorded-show.edn` with `laser-show.state.persistent-test/recorded-show-round-trips-test` (§9); the contract doc is `docs/RECORDED_SHOWS.md`.
- **E. Length:** `content-end` counts take spans (Q-T4).
- **F. C-6:** the editor's events are `:timeline/*` in `show-handlers` (`events/handlers/timeline.clj:670`), so no route is added to `events/handlers.clj:84`.
- **G. R-4, made exact:** a take's items leave it only through a delete (clips, a take, takes, the track, the track list's delete) or a move off the lane (`:move-clips` with `:to-track`, `:set-clip-track`); `:replace` and a comp keep unbacked main-lane content in a Kept take. **R-5:** an audition plays only while the editor shows its show (Q-T5).
- **H. Copies carry a press:** move, nudge, duplicate and delete widen their ids with `model/with-partners` (Q-T7).
- **I. Labels:** every take op has an `op-label` case; `:add-take`'s is "Record " plus the take's name.
- **J. The clip menu:** whichever of Q3 and T2 lands first builds `:on-context-menu` (PR-Q §5 Q3).
- **K. Backed:** C-2's definition (the copy is still its source cut to its own window) replaces "no `:take/source`, or one naming no item still on its take" in C-3 step 5 and in the comp. So `:take/source` is no longer display only, and 00 §4 C-2's comment on it follows.
- **L. Takes and their items:** a take that goes takes its items (§8.11); a Kept take and a duplicated take have no `:recorded` (PR-P §11.14), a Kept take sits just above the take it was made beside, and `reusable-take` never picks either; §8.2 has 20 rows. 00 §4 C-1's example (it lists "Kept 1" below "Take 1") and C-3's count follow.
- **M. An overdub copies only what was heard** (PR-P §11.13): the pass's `:quiet` layers go as in a replace (C-3 steps 3 and 5). 00 §4 C-3 item 3 follows.

## 13. Requirements on other plans

- **PR-R (02):**
  - Call `model/add-take` once per armed track per pass, in the one handler that writes the pass (R-3). Give items in show beats, each with a fresh unique id; add-take keeps those ids on the lane and gives copies new ones, so the copies are found by `:take/source :item-id`.
  - Take each track's take from `takes/reusable-take` at the pass's start (Live's reuse, 21.3), and make a fresh one when it gives nil; a reused take keeps its name and its `:recorded`. Reuse only when every recorded track's `reusable-take` gives a take with the same `[:recorded :session]` and `[:recorded :pass]`, else make a fresh take on each, so lane FX items keep their groups (PR-P §11.14). It never gives a Kept or a duplicated take, which have no `:recorded`. Inside a loop it gives nil once each take there has a cycle ending after the next cycle's start, but a cycle can still land on an older take that ends before the cycle's start, as any pass can. Name a fresh take ("Take 3": one name for all tracks of a pass), or let `next-take-name` do it. Pass `:mode` from your overdub switch, and your `:pass` as `:quiet`, so an overdub copies only what was heard (C-3 step 3).
  - Don't write a span under 1/16 beat (it's ignored). Keep `:recorded` as you want it copied: copies keep it exactly.
  - To show lanes after a pass, put `{:op :show-takes …}` in the same handler: a live field adds no undo step.
  - Draw a pass while it records (00 §4 C-5's live view of a pass, PR-R §4 `recording-overlay`) on the track's main-lane row, where its copy will be.
  - With Record Quantization as its own step (PR-Q §11 C), quantize the pass's lane items and their copies together, not an overdub take's copies of older content: a copy quantized without its source is unbacked (C-2).
  - While a pass records, give `playing-items` your `:pass` through the render context (`render-cue`, PR-R §4), in your shape `{:tracks :fx? :slots :bed? :blackout?}`; PR-P reads the same.
  - An edit to the main lane while a pass records (a Quantize, a nudge) leaves an unbacked copy, which the pass's replace keeps in a Kept take (C-3 step 5).
- **PR-Q (01):** a quantized start moves an item as `move-clip` does, its offset kept; an end changes the duration only; `:take-id`, `:take/source` and `:target` stay. Lane items need no special case, and normalize widens a span a quantized lane item leaves. A quantized copy is unbacked unless its source moved with it, so a later replace or comp keeps it in a Kept take; PR-Q §7's note that a replace loses the move no longer holds.
- **PR-P (04):**
  - Build `replay/index` from `model/playing-items`, with the audition from `shows/audition-at`, and key its cache by the cue's identity and `model/playing-key`. A lane plays, and replays, only while auditioned.
  - FX items cut like clips (PR-P §11.2): a cut keeps `:effects`, `:fx/cell` and `:fx/beat-offset`, and their effects run on the look's clock, so `:timeline/offset` means nothing to them. Automation reads its curve from `:timeline/offset` (§8.3, §8.5).
  - A `:blackout` item (PR-R's) replays as darkness on its show's own frames for its span, read from `playing-items` like the rest; a cut keeps the part inside (§8.3), and it never adds light.
  - The FX group rule compares the session and the pass (`[:recorded :session]`, `:pass`; 01 §7, 04 §7.8), which press items now carry: copies keep `:recorded` exactly, so groups survive `add-take` and comps. On lanes it also compares the takes' `:recorded` (04 §7.8), which a Kept, an inserted or a duplicated take doesn't have, so their items join no FX group.
  - If tap-reaction readers (`vibes/reactions.clj:213`, `:254`) ever read a show, they read `playing-items`.

## 14. Questions for the owner (answered 2026-12-03)

The owner answered Q-T1 and Q-T3; the rest take their recommended answer, as this folder follows the zones plan's rule (`plans/2026-11-19-zones/10-questions.md:5`).

1. **Q-T1. Must a show with takes open in a build from before this change?** **No.** The owner: "don't worry about older builds, i don't care abt backward compatibility." Lane items stay top-level `:items`, every reader in `03a` keeps working, and there is no file version.
2. **Q-T2. What does an overdub take hold?** **What you heard** (recommended; Live does this): the main lane's content in the span, plus what you played. Comping or swapping to it gives back the whole layered result. A layer the pass kept quiet wasn't heard, so it goes as in a replace (C-3 step 3).
3. **Q-T3. Trimming a clip's left edge:** **A, it keeps its content in place, as a split does.** The owner: "dragging a clips left edge should keep content in place, just like ableton, this is expected." The offset follows the edge both ways: dragging it back undoes a split, and dragging it before the content's start leaves the content where it was, with empty space before it (a negative offset; the integrator's ruling, 2026-12-03). An `:automation` item's curve never moves (PR-P §12).
4. **Q-T4. Does a show's length count its takes?** **Yes, every take's spans** (recommended). A loop over a recorded pass keeps fitting, even with an empty main lane; a show whose takes run longer plays dark to their end, unless you set a length.
5. **Q-T5. Where does an audition play?** **Only while the editor shows the show** (recommended). The Shows tab, triggers and timecode always play the main lanes.
6. **Q-T6. Are shown lanes saved with the show?** **Yes, as a live field like a folder's collapse** (recommended).
7. **Q-T7. Do move, nudge, duplicate and delete carry a press with its clip?** **Yes, as Quantize does** (recommended). A replayed tap reaction then fires where its light starts.
8. **Q-T8. Comp highlights:** **only where a copied clip sits** (recommended): no new key.

## 15. Out of scope / alternatives considered

- **Lane items nested in their takes**, so that older builds play only the main lane: rejected (Q-T1: older builds don't matter). Every reader would have to walk them, and `refs/replace-refs` (`routing/refs.clj:423`) would otherwise leave a deleted zone group in a take for a comp to bring back.
- **`add-take`, comp and split in `takes`, with `apply-op` dispatching there:** rejected; it is the cycle of §12 A. **A new low namespace holding `clip-start`, `min-clip-length` and the trims:** a cleaner layering, but it moves code with many callers for no behaviour; refactor in place instead.
- **Negative offsets: chosen** (2026-12-03), where the first plan rejected them. A clip dragged before its content's start keeps the content in place, because the owner asked for it: "dragging a clips left edge should keep content in place, just like ableton, this is expected" (Q-T3). The reason first given against them, that the clip would show its phase-0 state before its content starts, no longer applies: a clip draws nothing while its own time is below 0 (C-2). The rejected alternative is an offset clamped at 0, which moved the content to the new edge. An `:automation` item still stops at its curve's own beat 0, since the curve has no value before it.
- **A copy backed only while it is its source's whole window** (a reading of the PR-Q review's rule): rejected. A comp of part of a take, a split and a shortening trim all make shorter copies that a comp of the same window gives back exactly; counting them unbacked would make a Kept take at every ⌘↓ over part of a take.
- **Alt for a main-lane range** (§8.10) is kept, though some Linux window managers take Alt+drag to move the window: there a lane's range with Enter, and ⌘↓/⌘↑ from it, still comp.
- **Splitting a group's children at the cut:** rejected. Children keep absolute windows (D5) and both halves keep all of them, so dragging an edge back shows them again, as Live keeps notes outside a clip's region.
- **A stored link from a clip to its press:** rejected, as PR-Q rejected it (PR-Q §9): every copy would have to remap it.
- **Live's Draw-mode comp gesture and the T key:** out (T3). A click on a lane fills a main-lane range instead (21.6).
- **Replace or refactor:** refactor in place. `model.clj` gains a take section, ten op cases and the normalize rules; the render's filter grows where the mute filter is; nothing is replaced.

## 16. As built (T1)

On `performance-recording/build`, on top of Q1 (`0e7fea4a`), 2026-12-04, macOS arm64:

| Step | Commit | What |
|---|---|---|
| 1 | `0f8b80d8` | the pins: `takes-pin-test` with `pre_takes/show.edn` and its golden (recorded on `0e7fea4a`, Q1's tree, before any T1 change), `recorded-show-round-trips-test` with `test-resources/recorded-shows/recorded-show.edn`, `:tick-show-plain`'s baseline, NEW `docs/RECORDED_SHOWS.md` (C-1, C-2) |
| 2 | `b8bfdac5` | `laser-show.timeline.takes`, `takes-test` |
| 3 | `9f3a7258` | normalize's take rules, `content-end` with spans, the offset in `clip-timing-ctx`, `trim-start` keeping content in place |
| 4 | `c965f4e9` | `clip-to`, `split-clip`, `backed?`, `add-take`, `comp-take`, the ten take ops and labels, `:to-take`, `:take-id` on `:add-clip`, `items-by-track` deleted; C-3 in the doc |
| 5 | `1ff68126` | `playing-items`/`playing-key`, the render through them, `shows/audition-at` in both `render`s, `live-item-paths`, `targets/cue-refs`, `layout/rows` and `visible-item-ids`, Cmd+A |
| 6 | `d3b0a9c5` | `takes-walk-test` |
| 7 | `924d44a3` | `with-partners` in move, nudge, duplicate and delete |

**Results.** Full unit suite on the merged branch: 2,709 tests, 671,157 assertions, 0 failures. Headless `laser-show.ui-test.timeline-editor-test`: 36 tests, 0 failures; `select-all-leaves-lane-items-test` failed with the Cmd+A change stashed (red first). `TAKES_FUZZ_SEEDS=200`: green (52 s); taking the Kept copy out of `lay-down` fails seeds 1–5 at once. Kondo clean; reflection at its baseline (nothing raised or lowered). The pins never changed after step 1 and stayed green at every step.

**Scorecard** (bytes per call, escape analysis off, macOS arm64): `:tick-show-plain` 722,296 before T1 (its baseline), 718,873 after (−0.5 %: a clip whose own time is below 0, before its start, now skips its render, and `playing-items` takes the mute filter's place at no extra cost); `:tick` 8,250,455 → 8,249,798; NEW `:tick-show-takes` 742,625 (three takes a track, 600 lane items that don't play: +3 % over plain for the filtered vector). Baselines unchanged but the new one.

**Contact sheets** (`plans/2026-12-02-performance-recording/probes/t1_sheets.clj`, into `debug-output/`): (1) the pin show before and after T1: byte-identical PNGs; (2) a sine-rotated star whole and split at 2.0: byte-identical; (3) a show with three takes and a Kept take, and the same without its lanes and takes: byte-identical (Take 3's copy on the main lane plays); (4) the same with Take 2 auditioned: Take 2's triangle from 0.5 to 3.5 in place of the main lane's shape, the other track's circle unchanged; (5) a clip at [1 5) trimmed to [0 5) −1.0, and the clip as it was: byte-identical, both dark before beat 1 and the same star from 1.

**Changed from the plan, and why:**
- The render's "own time below 0 draws nothing" check landed in step 3 with the offset (not step 5), so no modulator ever saw a negative clock between commits. `playback-test`'s "before the clip starts, local time is 0" now says below 0, as §5 asks (`max 0` gone).
- The golden was recorded on `0e7fea4a`, not `426648c2`: the branch's base. Q1 changed no render. The pin hashes each tick's zone frames and each laser's composed frame (legacy-shows-test's `digest`), not the preview cells.
- `:tick-show-takes` came with step 5, the step that renders through `playing-items`.
- `layout/visible-item-ids` counts folder rows' summary clips too, so Cmd+A still selects a collapsed folder's clips, as before; only lane items are left out (P-12).
- `:show-takes` has a label ("Show Take Lanes"), as `op-label-test` wants one for every op; it makes no undo step because `:takes-shown?` is a live field. An undone `:insert-take` leaves its lanes shown, by the same rule (P-13).
- `:insert-take` and `:duplicate-take` take an optional `:new-take-id` (tests and the walk); without it, a random uuid.
- `add-take` refuses a span that isn't two finite numbers and clamps a start below 0 to 0; its label is "Record Take" when the pass names no take.
- Normalize gives a take without `:spans` `[]`, and a `:takes` that isn't a sequence `[]`.
- `routing.targets` now requires `timeline.takes` (which requires nothing); its docstring says so.
- New public helpers beyond §5: `model/clip-to`, `split-clip`, `backed?`, `with-offset`; `takes/origin`, `same-origin?`, `copy-source`.
- With step 7, `:move-clips` with `:to-track` takes a clip's press to the new track too.

**Review fixes** (two read-only reviews of `0e7fea4a..924d44a3`, no blockers): the walk judges "backed" with its own oracle, and checks that a pass or a comp changes nothing outside its span or off its track's main lane, and that a straddling item's first outside part keeps its id, start and origin; `widen-spans` builds no map of every lane item, only of the ones that poke out (bytes per `normalize-timeline-cue` of a 2,000-clip show with 500 lane items, escape analysis off, M1: 782,840 before, 577,208 after, against 469,840 for the same show without takes; wall time under a load of 14–23 was too noisy to quote: *unverified*); spans cover an item within 1e-9; `with-offset` drops an offset within 1e-9 of 0; normalize drops a negative offset on an `:automation` item; `:insert-take` beside a take not on the track changes nothing; `:set-clip-track` is a move off the lane, with the clip's press.
- An untimed item (no `:timeline/start`, so its own time is the cue's beat) is now dark while the cue's effective beat is below 0, where before it drew at time 0. Nothing gives a show a negative beat today.
- `routing.targets/cue-refs` counts no `:fx` item: its reach is its effect cell's (`:fx/cell`). **PR-P (P1) must add a test** that an `:fx` item whose effect cell holds an audience-zone pattern still trips the audience rule.
- For T2: a drag within a lane must always send `:to-take` (its own take), or the item lands on its track's main lane (`:move-clips` with `:to-track` and no `:to-take`).

**Left for T2 / the owner:** nothing needs the owner. T2 owns the lane rows and headers, `prune-selection` of `:range`/`:audition`, the comp events, `content-beats` with spans, and `handle-add-preset-to-track`'s `:take-id`. PR-R calls `model/add-take` with its `:quiet`; PR-P reads `model/playing-items` and `playing-key`.
