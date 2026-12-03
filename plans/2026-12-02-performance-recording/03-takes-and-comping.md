# Performance recording, PR-T: takes and comping

**Status:** Ready (2026-12-03: the owner answered §14)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/Q1 (T1 step 7 only: `model/with-partners`)   **Supersedes:** none   **Related findings:** 00 §4 C-1–C-3 (this plan owns them), PR-Q §11 A and §12 (`01-quantize.md`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md` and "PR-Q" is `01-quantize.md` in this folder. Ids in examples are short names (`t1`, `k1`, `v1c`); in the app they are uuids. `v1 [1 2) +0.5` means an item starting at beat 1, ending at 2, with `:timeline/offset 0.5`; `⟵k1/v1` means `:take/source {:take-id k1 :item-id v1}`. The audit of every reader of a show's `:items` is in `03a-items-audit.md`.

## Start here

**The tier-2 question first (saved files): must files, add-ons or bridges made before this change still work?** Files made before it open and play exactly as before (R-6, pinned in T1 step 1), and no add-on, driver or bridge is touched. A show with takes need not open in an older build: the owner's answer to Q-T1 (2026-12-03) is "don't worry about older builds, i don't care abt backward compatibility". So there is no file version.

**What you get.** Each pass PR-R records becomes a take on each armed track. A track shows its take lanes under it. You audition a lane, select a range on it and press Enter to copy it into the main lane, or ⌘↓/⌘↑ to try the next or previous take there. Comped regions are highlighted in their lane. You can cut a clip at the cursor (⌘E) without its animation jumping, and rename, insert, duplicate, reorder and delete takes. Take lanes never play, except one you audition. This follows Live 12's take lanes (https://www.ableton.com/en/live-manual/12/comping/, sections 21.1–21.7).

**Decided (§14, answered 2026-12-03):**
- An overdub take holds what you heard: the main lane's content in the span plus the new presses (Q-T2).
- Trimming a clip's left edge keeps its content in place, as a split does (Q-T3, the owner's choice: "just like ableton, this is expected").
- A show's length counts its takes' spans, so a loop over a recorded pass keeps fitting (Q-T4).
- An audition plays only while the editor shows that show (Q-T5). Lane visibility is saved with the show (Q-T6).
- Move, nudge, duplicate and delete carry a press along with the clip it started, as Quantize does (Q-T7, PR-Q's question).
- Recording or comping over clips that no take holds first keeps them in a "Kept" take, as Live moves a clip you record over to a take lane, so nothing is lost while the show lock refuses Undo (PR-R §12 e).
- One function says which items play: the main lanes, or a lane you audition, minus muted tracks and what a pass is recording over. The render and PR-P's replay both call it (`model/playing-items`, PR-P §12).

**One contract item couldn't work as first written** (`d22c700a`; 00 §4 C-3 now says what this plan does). C-3 puts `add-take` in a NEW `laser-show.timeline.takes`, and C-6 makes `:add-take` an op, so `apply-op*` (`timeline/model.clj:658`) would call it; but cutting items needs `model`'s helpers. The two would require each other, the cycle PR-Q found for `quantize-items` (PR-Q §11 A). So the edits (`add-take`, comp, split, the take edits) and `playing-items` live in `model.clj`, and `takes` requires nothing (§12 A).

**Done:** nothing yet; the probe `plans/2026-12-02-performance-recording/probes/pr-t_facts.clj` ran at `426648c2` (§1). **Next is** T1 step 1, the pins: §14 is answered, and 00 §4 carries §12's changes. Read §4 (the contract), then §8 (the examples).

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

The rest of today's model, as it bears on takes:
- **A show** is a timeline cue map in `[:chains :shows id]` (`timeline/shows.clj:42`), saved under `:content` (`state/persistent.clj:86`). `check-shows!` (`:125-147`) only checks that `:items` and `:tracks` are sequences of maps.
- **Edits** are ops through `apply-op` (`timeline/model.clj:802`), which normalizes the result; `apply-op-to-state` and `op-effects` (`events/handlers/timeline.clj:141`, `:155`) make one undo step labelled by `op-label` (`model.clj:819`). The op's label wins over an event's `:history/description` (`events/handlers/history.clj:434`, PR-Q probe 1); a handler's own effects label wins too, as `handle-add-preset-to-track` shows (`events/handlers/timeline.clj:345`).
- **Every edit to a show** is normalized and its loop fitted on the way out (`wrap-normalize-timelines`, `:612`; `loop-inside`, `model.clj:739`).
- **Clip time.** A clip's window is absolute beats, at every level (decision D5, `timeline/playback.clj:46-47`). `move-clip` shifts nested starts with it (`model.clj:248`, `shift-nested-starts` `:235`). `trim-start` (`:259`) moves the start and keeps the end, so the clip's own clock restarts at the new start while its children stay where they were.
- **Ops that matter here:** `move-clips` (`:539`) sets `:track-id` only to a leaf; `duplicate-clips` (`:562`) deep-copies with fresh ids (`chains/deep-copy-items`, `chains.clj:280`); `delete-tracks` (`:570`) deletes the clips whose `:track-id` is a removed leaf; `set-clip-track` (`:683`); `:set-collapsed` (`:695`) is the precedent for a live field set by an op.
- **The editor** draws `layout/rows` (`timeline_editor.clj:887`) on one canvas and the header column (`timeline/header.clj:246`). Header ids are by row index (`timeline-track-header-<i>`, `header.clj:189`), and UI tests use them (`test/laser_show/ui_test/timeline_editor_test.clj:322`, `zones_test.clj:270`). Overlapping clips on a row are hatched (`draw-overlaps!`, `timeline_editor.clj:169`). There is no clip context menu (`on-press` takes the primary button only, `:369-370`; PR-Q Q3 adds one).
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
 :takes [{:id k1 :name "Take 1" :spans [[0.0 16.0]]} ; NEW, top to bottom
         {:id k2 :name "Take 2" :spans [[0.0 8.0] [16.0 24.0]]}
         {:id k3 :name "Take 3" :spans []}]          ; an inserted, empty lane
 :record {}}                                         ; PR-R's, reserved
```

- `:takes` is on leaf tracks only; normalize removes it from a folder. Absent means no lanes.
- A take's `:id` is unique on its track (normalize keeps the first of two). `:name` is text; a missing one is shown as "Take n" by position. Other keys (PR-R's `:recorded {:session :pass :ended}`) are kept as they are.
- `:spans` are what the take covers, silence included. Normal form: sorted, disjoint, touching spans merged, each `[s e]` with `s ≥ 0` and `e − s ≥ min-clip-length`. They always cover the take's items: normalize widens a span, or adds one, where a lane item pokes out. So a lane item that was moved or quantized stays comp-able.
- `:takes-shown?` is `true` or absent.

### C-2. Items

```clojure
{:id v7 :type :group :name "Groove · Hit 2" :items [...]
 :target :zone/a                       ; the cue's resolved target, a keyword (S-1; PR-R §12 b)
 :track-id t1
 :take-id k2                           ; on lane k2 of t1; absent = the main lane
 :timeline/start 12.0 :timeline/duration 0.94
 :timeline/offset 0.5                  ; beats into its own time at its start; absent = 0.0
 :recorded {:role :hit :voice :hit :cell [2 0] :vibe vibe-1 :session rec-1 :pass 2 :allow-audience? false}}   ; PR-R's (PR-R §0)

{:id v7c ... :track-id t1 :take/source {:take-id k2 :item-id v7}}  ; a main-lane copy; display only
{:id p7 :type :press :role :hit :track-id t1 :take-id k2
 :timeline/start 12.0 :timeline/duration 0.39 :press {:src :input}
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

- **Own time** is `beats − :timeline/start + :timeline/offset`. It drives the clip's modulators and keyframes only; windows of nested children and effects stay absolute (D5), so an offset never moves a child.
- **`:timeline/offset`** is a number ≥ 0. Ops write it only when it isn't 0 and remove it when it becomes 0; normalize removes one that isn't a finite number ≥ 0 and leaves a stored `0.0` alone.
- **`:take-id`** names a take of the item's own track, else normalize removes it. `:track-id` stays the track's, so a lane item resolves its target as the main lane does.
- **`:take/source`** is only on main-lane items. Normalize removes it from a lane item, and when its take isn't on the item's track. A missing source item is allowed (it just isn't highlighted).
- **What plays** (`model/playing-items cue {:audition a :pass p}`, §8.6): main-lane items of unmuted tracks; on a track with an audible audition, that take's items instead of the main lane's; minus what a recording pass quiets. `:pass` is PR-R's (PR-R §4): `{:tracks #{…} :fx? b :slots #{…} :bed? b}` quiets the items on `:tracks`, `:fx` items while `:fx?`, `:automation` items of `:slots`, and bed clips (`[:recorded :voice] :bed`) while `:bed?`. The render and PR-P's replay index both use it.
- **No light of their own:** `:press`, `:fx`, `:automation` and `:blackout` (`takes/no-light-types`). `:fx`, `:automation` and `:blackout` items change the light of the show they are in (PR-P), and a `:blackout` only takes it away: at replay it darkens its show's own frames for its span. **Marks** (instants, never cut, inside a range when their start is): `:press` (`takes/mark-types`). `:fx`, `:automation` and `:blackout` items are spans and cut like clips: a comp, a split or a pass boundary over part of one keeps the part inside.
- **Content stays in place** when an item is cut, split or comped, through the offset. Trimming keeps it in place too (Q-T3: A), and an `:automation` item's trim never moves its curve: its start can't go before its curve's own beat 0. An `:fx` item's effects run on the look's clock, not its own (PR-P §7.5), so cutting one never changes what it does.
- **Length:** `content-end` is the last end of any item, main lane or lane, or of any take span (Q-T4).

### C-3. `add-take`: how a pass reaches a track

`(model/add-take cue track-id {:id k :name "Take 3" :span [s e] :mode :replace|:overdub :items [...] :recorded {...}})`, **NEW**, also the op `{:op :add-take :track-id t :take {...}}`.

1. A `track-id` that isn't a leaf, or `e − s < min-clip-length`: the cue comes back identical.
2. The pass's items get `:track-id` t and `:take-id` k, lose `:take/source`, and keep their ids. Each is cut to `[s, e)` (`model/clip-to`, §8.3): a clip keeps the part inside, in time; a mark stays when its start is inside; a piece under 1/16 beat goes.
3. `:overdub` (Q-T2 a): the take also gets copies of the main lane's items in `[s, e)`, cut to it, with fresh ids and no `:take/source`.
4. The take: a new `k` is appended at the bottom, `{:id k :name (or name (takes/next-take-name takes)) :spans [[s e]] :recorded …}` (the pass's `:recorded`, when given). An existing take `k` on the track gains the span and the items instead, and keeps its own `:recorded` (Live's reuse, 21.3; `takes/reusable-take` finds one, §8.7).
5. `:replace` keeps what it replaces (PR-R §12 e): the track's **unbacked** main-lane items in `[s, e)` (no `:take/source`, or one naming no item still on its take) are first copied, cut to `[s, e)`, into a NEW take `{:id … :name "Kept 1" :spans [[s e]]}` just above `k` ("Kept n", the next free n). Live does the same: a clip you record over moves to a take lane. So a pass never loses main-lane content, even while the show lock refuses Undo.
6. The main lane, in both modes: the track's items without `:take-id` are cut out of `[s, e)` (the parts outside stay, in time), then a copy of each of the take's new items (steps 2 and 3) is added with a fresh id and `:take/source {:take-id k :item-id <lane id>}`.
7. It returns the cue normalized.

Invariants: no call removes a take or a take's item (R-4), and none loses main-lane content that no take backs (step 5), but for a sliver under 1/16 beat at the span's edge; a copy keeps its original's `:target`, `:role`, `:recorded`, `:effects`, `:fx/cell`, `:fx/beat-offset`, `:slot`, `:points` and, when it isn't cut, `:timeline/start`, `:timeline/duration` and `:timeline/offset` exactly (S-1, PR-Q's groups, PR-P's replay: a recorded clip with no offset replays a `:cue` pulse at its start, so a cut piece, which has one, doesn't); only the track's main lane changes, and only inside `[s, e)`; afterwards what plays on the track in `[s, e)` is exactly the take's items there. The examples are §8.2.

## 5. Changes per namespace

- `laser-show.timeline.takes` (**NEW**, pure, requires nothing):
  - `no-light-types` `#{:press :fx :automation :blackout}`, `mark-types` `#{:press}`.
  - `merge-spans [spans]`, `intersect [spans [a b]]` and `subtract [spans [a b]]` give spans in normal form (no length floor: callers drop slivers); `overlaps? [spans [a b]]`.
  - `plays? [item muted audition pass]`, the per-item rule; `audible [takes-by-track audition]` keeps the `{track-id take-id}` entries whose take exists.
  - `comp-regions [items track-id]` gives `{take-id [[a b] …]}` (§8.8); `used-take-ids [items track-id]`.
  - `swap-take-id [takes items track-id range direction]` (§8.7); `reusable-take [takes items track-id start]`; `next-take-name [takes prefix]` ("Take" for a pass or an inserted lane, "Kept" for what a replace or a comp keeps).
- `laser-show.timeline.model` (existing; requires `takes`):
  - **NEW** `takes-by-track [tracks]` gives `{leaf-id takes}` for leaf tracks with takes (`{}` without).
  - **NEW** `playing-items [cue {:keys [audition pass]}]`, the one "which items play" (C-2, §8.6): `(:items cue)` itself (`identical?`) when nothing is left out. **NEW** `playing-key [cue opts]` gives `{:muted :audition :pass}`, the filter's inputs after `audible`: with the same cue (`identical?`), an equal key means an equal result, which is what PR-P's index cache needs (PR-P §12).
  - `normalize-timeline-cue` (`:392`) and `normalize-item` (`:374`): §8.1's rules, after the leaf ids are final (`:413`); spans are widened last. Old shows come back `identical?`.
  - `content-end` (`:484`): also every span's end.
  - `trim-start` (`:259`): `offset′ = max(0, offset + (s′ − s))` (Q-T3 a); for an `:automation` item, `s′` is also kept at or after `s − offset`, so its curve never moves (§8.5).
  - **NEW** `clip-to [item a b]`, `split-clip [item at]`, `add-take [cue track-id pass]`, `comp-take [cue track-id take-id range]`. `add-take`'s `:replace` and `comp-take` first keep the unbacked main-lane items they would replace in a "Kept n" take (C-3 step 5, PR-R §12 e).
  - `move-clips` (`:539`): optional `:to-take`; with `:to-track` and no `:to-take` the clips land on that track's main lane. `:add-clip` (`:666`): optional `:take-id`. After Q1, `move-clips`, `duplicate-clips` (`:562`) and `:delete-clips` (`:664`) widen their ids with `with-partners` (Q-T7).
  - `apply-op*` (`:658`) gains `:add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take :insert-take :duplicate-take :show-takes`; `op-types` (`:718`) lists them; `op-label` (`:819`) labels them (§7).
  - `items-by-track` (`:178`) is deleted: nothing in `src/`, `test/` or `dev/` calls it.
- `laser-show.timeline.playback` (existing): `clip-timing-ctx` (`:41`) adds the offset to `local` (`:50`). `:window-beats` stays absolute.
- `laser-show.timeline.shows` (existing): **NEW** `audition-at [state k]`: the audition of the show at playback key `k` while the timeline editor is open on it (`[:ui :dialogs :timeline-cue-editor]`, as `edited-cells` reads it), else nil. The render, the contact sheet and PR-P's replay stage all read the audition through it.
- `laser-show.services.frame-service` (existing): `generate-frames-by-zone` (`:465`) reads `:audition` from its opts, and its items are `(model/playing-items cue-chain {:audition audition})` in place of the mute filter (`:476-478`). For a show with no muted track and no take that costs a walk of its tracks, as the mute filter's `muted-track-ids` does today, and gives the same vector.
- `laser-show.services.show-clock` (existing): `render` (`:122`) adds `:audition (shows/audition-at state (:cell run))` to each run's render context, beside `:item-points?` (`:142-143`). `test/laser_show/test_support/contact_sheet.clj`'s `render` (`:256-278`) does the same, so `legacy-shows-test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test` (`test/laser_show/routing/legacy_shows_test.clj:321`) still holds; PR-P's `cue-render` later folds both into one (PR-P §4).
- `laser-show.state.history` (existing): `live-item-paths` (`:63`) gains `[:takes-shown?]`.
- `laser-show.routing.targets` (existing): `cue-refs` (`:305`) skips items whose `:type` is in `takes/no-light-types` (P-4).
- `laser-show.events.handlers.timeline` (existing):
  - `show-handlers` (`:670`) gains `:timeline/select-range`, `:timeline/comp-range`, `:timeline/swap-take`, `:timeline/comp-take-into-range` and `:timeline/audition-take` (§7).
  - `prune-selection` (`:132`) also drops a `:range` and an `:audition` whose take is gone or whose lanes are hidden. `handle-select-items` (`:176`) with `:replace`, and `handle-clear-selection` (`:195`), clear `:range`.
  - `handle-add-preset-to-track` (`:329`) passes `:take-id`; `handle-add-effect-to-timeline-item` (`:347`) refuses a `:press`, `:automation` or `:blackout` target. An `:fx` item's `:effects` stay editable with the effect ops, as PR-P §5 needs.
- `laser-show.timeline.layout` (existing): in **T1**, `rows` (`:51`) puts only main-lane items in a track row's `:clips` and a folder's `:summary-clips`, so R1's takes don't draw twice on the main rows before T2 (PR-R §13, P-8). In **T2**: `metrics` (`:17`) gains `:take-h 30` and `:mark-px 6`; each track and folder row gets `:index` (its place among track and folder rows, for header ids); under a leaf track with `:takes-shown?` comes a row per take, `{:id [t k] :kind :take :track-id t :take-id k :take take :lane j :depth (inc d) :h take-h :color :muted? :clips}`. `content-beats` (`:98`) counts span ends. `hit-test` (`:366`) and **NEW** `mark-rect` hit marks first. **NEW** `visible-item-ids [rows]`. **NEW** `automation-points [view row item]`: an `:automation` item's curve in canvas coordinates, own beats placed at `start − offset + beat`, cut to the item's window.
- `views/components/visual_editors/timeline/gesture.clj` (existing, T2): `start` (`:36`) gives `:range` on a lane row's background, or with `:alt?` on any track or lane row; `update` (`:112`) gives `{:range {:track-id :take-id :start :end}}` and, for a move onto another row of the same track, `:to-track` with `:to-take`; `finish` (`:147`) gives `{:select-range …}`, or `{:lane-click {:track-id :take-id}}` for a click on a lane.
- `views/components/visual_editors/timeline_editor.clj` (existing, T2):
  - drawing: `draw-lanes!` (`:81`) gives lane rows `cc/tl-take-lane`; `draw-clips!` (`:185`) draws lane clips dimmed, comp regions bright, presses as ticks, `:fx` items as named bars, `:automation` items as curves (`automation-points`), `:blackout` items as dark bands, the range as a band, and a track's main-lane clips dimmed while it auditions; `draw-overlaps!` (`:169`) skips marks, curves and blackout bands, or every voice clip would be hatched with its own press.
  - input: `on-press` (`:365`) on a lane row neither clears the selection nor selects `[t k]` as a track (it selects `:track-id`); `on-release` (`:400`) dispatches `:timeline/select-range` or, for a lane click, `:timeline/comp-take-into-range` when the same track has a main-lane range, else `:timeline/clear-selection`.
  - keys: `on-key` (`:418`) handles Enter, ⌘↓/⌘↑ and ⌘E; ⌘A selects `visible-item-ids` (`:440-443`); `:claimed-keys` (`:969`) gains `:enter`. Chords stay unclaimed (`timeline_editor_test.clj:113`).
  - `editor-body` (`:874`) reads `:range` and `:audition` from `timeline-ui`.
- `views/components/visual_editors/timeline/header.clj` (existing, T2): a track row with takes gets `timeline-track-takes-<index>` (show/hide lanes) and menu items "Show/Hide Take Lanes", "Insert Take Lane", "Delete Unused Take Lanes", "Delete All Take Lanes" (`context-menu`, `:51`). **NEW** `take-header-row` for `:kind :take` rows: `timeline-take-header-<index>-<lane>`, the name (double-click renames: local `:renaming-id [t k]`, field `timeline-take-rename`), the audition toggle `timeline-take-audition-<index>-<lane>`, and a menu with Rename, Audition, Use Whole Take, Duplicate, Insert Take Lane, Move Up, Move Down, Delete Take. Lane headers are no drag source and no browser drop target. The track row ids, `timeline-track-header-`, `-target-`, `-mute-` and R1's `timeline-track-arm-<index>` (PR-R §4, `header.clj:174`), use `:index`, so they don't shift when lanes show.
- `views/components/visual_editors/timeline/inspector.clj` (existing, T2): `selection-target` (`:41`) gives `{:kind :press}` for one press, `{:kind :automation}` for one curve and `{:kind :blackout}` for one blackout, and `inspector` (`:352`) shows a PRESS section (role, start, held length), an AUTOMATION section (name, slot) or a BLACKOUT section (start, length), each with no target or effects; an `:fx` item uses the clip section without its Target field, and its effects show in the device chain (`device_chain.clj:23-48`); `clip-section` (`:72`) adds `timeline-clip-take` ("On Take 2", "From Take 2"); `timeline-section` (`:274`) counts main-lane clips and takes.
- `views/components/visual_editors/timeline/drop.clj` (existing, T2): `preset-target` (`:26`) on a `:take` row uses `:track-id` and adds `:take-id`; `effect-target` (`:44`) refuses a `:press`, `:automation` or `:blackout` clip and a lane row's background.
- `laser-show.css.canvas` (existing, T2): `tl-take-lane`, `tl-comp-highlight`, `tl-range`, `tl-mark`, `tl-curve` and `tl-blackout`, beside `tl-lane` (`css/canvas.clj:47`), made as its neighbours are.
- PR-Q's clip menu (Q3, `:on-context-menu` in `canvas_interaction.clj`): T2 adds Split at Cursor, and on a lane clip Copy to Main Lane (a comp of the clip's extent). Whichever of Q3 and T2 lands first builds the hook.

## 6. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:chains :shows id :tracks … :takes]` | document | take ops through `:timeline/apply-op`; PR-R's pass handler through `model/add-take` | yes / yes |
| a leaf track's `:takes-shown?` | document, live field (`history.clj:63`) | `:show-takes`, `:insert-take` | no / no (saved) |
| an item's `:take-id`, `:timeline/offset`, `:take/source` | document | ops, normalize | yes / yes |
| `[:ui :timeline-editor id :audition]` `{track-id take-id}` | UI state, session | `:timeline/audition-take`; pruned by edits | no / no |
| `[:ui :timeline-editor id :range]` `{:track-id :take-id :start :end}` (`:take-id` nil: the main lane) | UI state, session | `:timeline/select-range`, `:timeline/swap-take`; cleared by `:timeline/clear-selection`, `:timeline/select-items :replace`, pruning | no / no |
| the render context's `:audition` | a per-tick value on the show clock thread | `show-clock/render`, through `shows/audition-at` on the tick's state | — |
| `playing-items`'s `:pass` `{:tracks :fx? :slots :bed?}` | PR-R's recording runtime, while a pass records (PR-R §4) | PR-R's `render-cue` change; read by the render and PR-P's replay stage | — |
| `:renaming-id [t k]` | view-local (`fx/ext-state`, `timeline_editor.clj:1044`) | the lane header | — |

The editor reads audition and range through `subs/timeline-ui` (`subs.clj:273`), already passed to `editor-body`. New and Open drop `[:ui :timeline-editor]` (`test/laser_show/state/persistent_test.clj:384`), so neither outlives a session. The render and PR-P's replay read an audition only while the editor shows that show (`shows/audition-at`, the `edited-cells` precedent), so a show played from the Shows tab or by timecode always plays its main lanes.

## 7. Events and effects

| Event / op | Exists? | Dispatched from (file:line) | Undo label | Pure? |
|---|---|---|---|---|
| `:timeline/apply-op` | exists (`events/handlers/timeline.clj:162`) | as below | the op's `op-label` | yes |
| ↳ `{:op :add-take :track-id :take {:id :name :span :mode :items}}` | **NEW** | tests, the walk; PR-R calls `model/add-take` in its own handler | "Record Take 3" (`"Record " + name`) | yes |
| ↳ `{:op :split-clips :clip-ids :at}` | **NEW** | `on-key` ⌘E (`timeline_editor.clj:418`), the clip menu | "Split Clip", "Split 3 Clips" | yes |
| ↳ `{:op :comp :track-id :take-id :start :end}` (no range: the whole take) | **NEW** | lane menu Use Whole Take, clip menu Copy to Main Lane | "Comp Take" | yes |
| ↳ `:rename-take` `{:track-id :take-id :name}` | **NEW** | `take-header-row`'s field | "Rename Take" | yes |
| ↳ `:delete-take` `{:track-id :take-id}` | **NEW** | lane menu | "Delete Take" | yes |
| ↳ `:delete-takes` `{:track-id :unused?}` | **NEW** | track menu | "Delete Take Lanes", "Delete Unused Take Lanes" | yes |
| ↳ `:move-take` `{:track-id :take-id :to}` | **NEW** | lane menu Move Up/Down | "Move Take" | yes |
| ↳ `:insert-take` `{:track-id :take-id? :index? :name?}` | **NEW** | track and lane menus | "Insert Take Lane" | yes |
| ↳ `:duplicate-take` `{:track-id :take-id :new-take-id?}` | **NEW** | lane menu | "Duplicate Take" | yes |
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
| `:timeline/offset` −1.0, `"2"` or `##NaN`; `0.0` | removed; kept |
| `f` with `:takes` | `:takes` removed |
| spans `[[8 4]]`, `[[-2 3]]`, `[[0 4] [3 6]]`, `[[0 4] [4 6]]`, `[[0 0.01]]` | `[]`, `[[0 3]]`, `[[0 6]]`, `[[0 6]]`, `[]` |
| `k1` spans `[[0 8]]`, a lane item `[10 11)`; or `[7 9)` | `[[0 8] [10 11]]`; `[[0 9]]` |
| two takes `k1` on `t1` | the second removed; items naming `k1` stay on the first |

Invariants: normalizing twice gives the first result `identical?`; every `:take-id` names a take of its own track; spans are in normal form and cover their items.

**8.2 `add-take`** (track `t`, `:replace` unless said; every copy has a fresh id; `m…` are hand-made clips, so unbacked):

| # | Before | Pass | After |
|---|---|---|---|
| 1 | no takes, no items | `k1 [0 8]`: `v1 [1 2)`, `p1 [1 1.25)` | `:takes [{k1 "Take 1" [[0 8]]}]`; `v1`, `p1` on `k1`; main `v1c ⟵k1/v1`, `p1c ⟵k1/p1` |
| 2 | row 1 | `k2 [0 8]`: `v2 [3 4)` | takes `[k1 k2]`; `v1c`, `p1c` gone (backed by `k1`, so no Kept take); `v2` on `k2`; main `v2c ⟵k2/v2`; `k1` unchanged |
| 3 | row 2 | `k3 [0 8]` `:overdub`: `v3 [5 6)` | takes `[k1 k2 k3]`; `k3` holds `v2′ [3 4)` (a copy of `v2c`, no source) and `v3`; main `v2′c ⟵k3/v2′`, `v3c ⟵k3/v3` |
| 4 | main `m1 [6 10)` | `k1 [0 8]`, no items | takes `[Kept 1, k1]`; Kept 1 `[[0 8]]` holds `m1′ [6 8)`; main `m1 [8 10) +2.0`; `k1` `:spans [[0 8]]`, no items |
| 5 | main `m2 [12 20)` | `[16 24]`, no items | Kept 1 holds `m2′ [16 20) +4.0`; main `m2 [12 16)` |
| 6 | main `m3 [0 32)` | `[8 16]`: `v4 [9 10)` | Kept 1 holds `m3″ [8 16) +8.0`; main `m3 [0 8)`, `m3′ [16 32) +16.0`, `v4c` |
| 7 | main group `g [0 8)`, children `c1 [1 2)`, `c2 [5 7)` | `[4 6]`, no items | Kept 1 holds `g″ [4 6) +4.0`; main `g [0 4)`, children unchanged, and `g′ [6 8) +6.0` with `c1′ [1 2)`, `c2′ [5 7)` (fresh ids; `c2′` shows from 6) |
| 8 | — | `[8 16]`: `v5 [7.5 8.5)`, `p5 [7.9 8.0)` | `v5 [8 8.5) +0.5` on the lane; `p5` dropped (it starts before 8); main `v5c [8 8.5) +0.5` |
| 9 | `k1` spans `[[0 8]]` | `{:id k1 :span [16 24]}`: `v6 [17 18)` | `k1` spans `[[0 8] [16 24]]`; `v6` on `k1` |
| 10 | main `m4 [7.98 8.5)` | `[8 16]`, no items | Kept 1 holds `m4′ [8 8.5) +0.02`; `m4` gone from the main lane: 0.02 beats would be left before 8 |
| 11 | main `m5 [2 3)` on `t`, `m6 [2 3)` on `u` | `[0 8]` on `t` | Kept 1 on `t` holds `m5′`; `m5` gone; `m6` unchanged |
| 12 | — | items carrying `:track-id u :take-id kx :take/source …` | `t`, `k1`, no source |
| 13 | anything | span `[8 8]` or `[8 8.03]` | identical |
| 14 | anything | `track-id` a folder or unknown | identical |
| 15 | row 1, then `v1` deleted from `k1` | `k2 [0 8]`, no items | `v1c` is unbacked now: Kept 1 holds its copy; `p1c` is backed and just goes |

**8.3 Cutting and splitting.** `clip-to item a b` (the first piece keeps the id):

| Item | `[a b)` | Result |
|---|---|---|
| `c [2 6)` | `[0 8)` | `c` itself |
| `c [2 6)` | `[3 5)` | `c [3 5) +1.0` |
| `c [2 6) +0.5` | `[4 8)` | `c [4 6) +2.5` |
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
| main also has a hand-made `h1 [3 5)`; comp `k2 [0 4)` | as the first row, and first a take Kept 1 `[[0 4]]` holding `h1′ [3 4)` (step 5 of C-3); main `h1 [4 5) +1.0` |

Invariants: lane items never change (R-4); unbacked main-lane content in the comped range is kept in a take first, as `add-take` keeps it; afterwards what plays on `t` in `[a b) ∩ spans(k)` is exactly `k`'s items there; nothing outside it changes; each copy's `:target` equals its source's (S-1).

**8.5 Trim with offsets** (Q-T3 a). `trim-start`, snapping off:

| Clip | `:to` | Result |
|---|---|---|
| `c [1 5)` | 2.0 | `c [2 5) +1.0`: the content stays in place |
| `c [1 5) +1.0` | 0.5; 0.0 | `[0.5 5) +0.5`; `[0 5)`, offset removed |
| `c [1 5)` | 0.0 | `[0 5)`, no offset: as today |
| `c [1 5) +0.5` | −3.0 | `[0 5)`, offset removed (start clamped, `max 0`) |
| automation `a [4 16)` | 6.0; 2.0 | `[6 16) +2.0`; `[4 16)`: its start stops at its curve's own beat 0, so the curve never moves |
| automation `a [6 16) +2.0` | 3.0 | `[4 16)`, offset removed |

`trim-end` is unchanged: its content already stays. Existing tests check only start and length (`test/laser_show/timeline/model_test.clj:142`), so they stay green. A trimmed or cut recorded clip has an offset, so it no longer replays a `:cue` pulse at its new start (PR-P §7.3); one extended earlier with no offset does, at its new start.

**8.6 What plays** (`model/playing-items`, item by item `takes/plays?`):

| Item | Muted | Audition | `:pass` | Plays? |
|---|---|---|---|---|
| main on `t1` | — | — | — | yes |
| lane `t1/k1` | — | — | — | no |
| lane `t1/k1`; main `t1`; main `t2`; lane `t1/k2` | — | `{t1 k1}` | — | yes; no; yes; no |
| main `t1`; lane `t1/k1` | `#{t1}` | `{t1 k1}` | — | no; no |
| main `t1` | — | `{t1 k9}`, no such take | — | yes (`audible` drops the entry) |
| main `:fx` item; main `:automation :slider-1`; main `:automation :slider-2`; a clip on `t1`; a bed clip on `t2` | — | — | `{:tracks #{t1} :fx? true :slots #{:slider-1} :bed? true}` | no; no; yes; no; no |

A show with no muted track, no take and no `:pass` gives `(:items cue)` itself. `playing-key` of that show is `{:muted #{} :audition {} :pass nil}`, and it changes only when one of those inputs does.

**8.7 Which take.** Takes `k1 [[0 8]]`, `k2 [[0 8]]`, `k3 [[16 24]]`, `k4 [[0 8]]`; range `[2 4)`.

| Range on | ⌘↓ / ⌘↑ | Picks |
|---|---|---|
| lane `k1` | ↓ | `k2`, and the range moves to `k2` |
| lane `k2` | ↓ | `k4`: `k3` has nothing in `[2 4)` and is skipped (21.6) |
| lane `k4`; lane `k1` | ↓; ↑ | nothing (no wrap) |
| main, most of it from `k2` | ↓ | `k4`; the range stays on the main lane |
| main, no sources | ↓; ↑ | `k1`; `k4` |

`reusable-take` (the first take, top to bottom, with no span or item ending after `start`): `k1 [[0 8]]` at 16 → `k1`, at 4 → nil; `k1 [[0 8]]`, `k2 [[16 24]]` at 12 → `k1`; an empty lane at the top → it, at any start. `next-take-name`: `["Take 1" "Take 2"]` → "Take 3"; `["Take 1" "Chorus"]` → "Take 2"; after deleting Take 2 of three → "Take 4".

**8.8 Highlights** (`comp-regions`; a region shows where a copy's origin, start − offset, equals its source's): `a1c [1 2) ⟵k1/a1`, `a1 [1 2)` → `{k1 [[1 2]]}`; `a1c` cut to `[1.5 2) +0.5` → `{k1 [[1.5 2]]}`; `a1c` moved to `[1.5 2.5)` → `{}`; `a1` deleted → `{}`. A comp from a silent part leaves no copy, so no highlight there (Q-T8).

**8.9 Length** (Q-T4 a): main ends at 2.0 → 2.0, as today; plus `k1 [[0 16]]` → 16.0; an empty show whose first pass was `[0 8)` with no presses → 8.0, so its switched-on loop `[0 8)` keeps fitting (`loop-inside`, `model.clj:739`).

**8.10 Editor input** (T2):

| Press on | Modifiers | Drag? | Result |
|---|---|---|---|
| main-lane background | none | yes | marquee, as today |
| main-lane background, or a clip | Alt | yes | range on the main lane |
| lane background; a lane clip with Alt | — | yes | range on that lane |
| a lane clip | none | yes | move; onto another row of the same track: `:to-track t :to-take k` (or no `:to-take` for the main row) |
| lane background | none | no | with a main-lane range on the same track: comp this take into it (21.6); else clear and set the cursor, as a lane click does today |

| Key, canvas focused | Needs | Result |
|---|---|---|
| Enter | a range on a lane | `:timeline/comp-range` |
| ⌘↓ / ⌘↑ | a range | `:timeline/swap-take` |
| ⌘E | a clip selection | `:split-clips` at the cursor |
| ⌘A | — | the items of the rows shown (hidden lanes left out) |

## 9. Tests (named test vars and their fixtures)

**T1 step 1, the pins, committed and green at `426648c2` before anything changes:**
- `laser-show.timeline.takes-pin-test/pre-takes-show-plays-as-recorded-test` (**NEW**). Fixture `test/laser_show/timeline/pre_takes/show.edn`: a show with two folders, a muted track, a track with effects, a group clip with nested timed children, a clip with a sine modulator and a loop, opened as File > Open opens it (`persistent/apply-loaded-project`). Its frames at beats 0, 1.5, 7.25 and 12.5 (`contact-sheet/cue-ticks`, hashed as `legacy_shows_test.clj:106` does) equal `pre_takes/golden.edn`, written by its `record-golden!` at `426648c2`.
- `laser-show.timeline.takes-pin-test/pre-takes-show-normalizes-identical-test`: the opened show is `identical?` to its normalization.
- `laser-show.state.persistent-test/recorded-show-round-trips-test` (**NEW**, the one round-trip pin of all four plans; PR-R and PR-P reuse it) with fixture `test-resources/recorded-shows/recorded-show.edn` (**NEW**): one library show holding every C-1/C-2 key from all four plans, in T1's normal form. Takes with `:spans`, `:recorded` and `:takes-shown?`; a track's `:record {:input #{:hit}}` (PR-R §0); lane items, `:timeline/offset` and `:take/source`; voice clips whose `:recorded` has `:role`, `:voice`, `:cell`, `:vibe`, `:session`, `:pass` and `:allow-audience?` (PR-R §0); press items with `:recorded {:session :pass}`, one with `:press {:continued? true}` and a `:role :vibe` press with `:press {:to :from :src}`; and PR-P's `:fx` and `:automation` items (PR-P §7.1), and a `:blackout` item with `:recorded {:session :pass}` (PR-R). It saves and loads `=`, the project clean, no undo entry, and `normalize-timeline-cue` leaves it `identical?`. It passes before T1 (P-2), so it pins the format.
- `laser-show.perf.scorecard-test`: **NEW** metric `:tick-show-plain`, one show of four tracks and 200 clips playing, no takes; its baseline in `scorecard.edn` is recorded before T1 (R-7). It sits beside PR-P's `:tick-show`, a show with replay items (PR-P §7.10), and T1 adds `:tick-show-takes`, the same show with three takes a track, with its baseline in the commit that adds it.

**T1:**
- `laser-show.timeline.takes-test` (**NEW**): `merge-spans-test`, `plays?-examples-test`, `audible-test`, `comp-regions-examples-test`, `swap-take-id-examples-test`, `reusable-take-examples-test`, `next-take-name-test`, `used-take-ids-test`: §8's tables.
- `laser-show.timeline.model-test` (existing; `op-cue`, `clip` fixtures `:310`, `:316`): `normalize-takes-examples-test` (§8.1); `random-cue` (`:225`) gains take keys, so `normalize-timeline-cue-idempotent-test` (`:239`) covers them; `clip-to-examples-test`, `split-clips-examples-test` (§8.3); `add-take-examples-test` (§8.2, all 14 rows); `comp-examples-test` (§8.4); `take-edits-examples-test`; `trim-start-keeps-content-in-place-test` and `automation-trim-keeps-its-curve-test` (§8.5); `playing-items-examples-test` and `playing-key-test` (§8.6: the same cue and an equal key give an equal result; an old show gives `(:items cue)` itself); `copies-keep-replay-keys-test` (add-take, comp, duplicate and split keep `:recorded`, `:role`, `:fx/cell`, `:fx/beat-offset`, `:slot`, `:points`; a split's second half has an offset, so PR-P's `:cue` rule skips it); `move-clips-between-lanes-test`; `delete-tracks-removes-its-takes-test`; `move-tracks-keeps-takes-test`; `content-end-counts-take-spans-test` and `loop-fits-a-recorded-span-test` (§8.9); `op-label-test` (`:413`) gains every label in §7; `random-op` (`:379`) gains the take ops, so `apply-op-output-is-normalized-test` (`:401`) covers them.
- `laser-show.timeline.shows-test/audition-at-test`: the open editor's show gives its audition; another show, a closed editor or no audition give nil.
- `laser-show.timeline.layout-test/main-rows-hold-main-lane-items-test` (P-8 turned around): a track row's `:clips` and a folder's `:summary-clips` leave lane items out.
- `laser-show.timeline.takes-walk-test/takes-walk-test` (**NEW**): seeds `(walk/seeds "TAKES_FUZZ" [1 2 3 4 5])`, ids from `walk/counting-uuids`, 300 steps a seed, from: `add-take` (both modes, sometimes reusing a take), `:comp`, `:split-clips`, `:move-clips` (with and without `:to-take`), quantize-like moves of one item by ±0.05, `:trim-start`, `:trim-end`, `:delete-clips`, `:delete-take`, `:duplicate-take`, `:insert-take`, `:move-take`, `:delete-tracks`, `:show-takes`. Its passes hold every item kind: voice clips (presets and groups), presses, `:fx`, `:automation` and `:blackout` items. Each item that draws starts with its own `:target`. After every step: (1) the cue is `identical?` to its normalization; (2) R-4: every lane item of a take is still one, unless the step deleted it, its take or its track, or moved it off its lane; a split's halves cover the original window with its origin; an unbacked main-lane item that `add-take` or `:comp` replaces is in a Kept take afterwards, with the same origin and content; (3) S-1: no target appears that didn't exist, and a copy's target equals its source's when made; (4) R-5: with `presets/generate-frame` stubbed as `frame_service_test.clj:314` does, the show renders at beats 1, 5 and 9 exactly as the same show with its lane items and takes removed; (5) spans cover their items and `content-end` is at least every span's end. A failure prints `TAKES_FUZZ_SEED=<n>` and the shrunk steps (`walk/shrink`). Before merging: `TAKES_FUZZ_SEEDS=200`.
- `laser-show.timeline.playback-test/clip-timing-ctx-offset-test`: beat 3.0 of a clip at 2.0 with offset 2.0 is local 3.0; `:window-beats` stays 3.0.
- `laser-show.services.frame-service-test` (existing; `test-timing-ctx` `:37`): `lane-items-dont-play-test`, `auditioned-take-plays-instead-of-the-main-lane-test`, `audition-of-a-missing-take-is-ignored-test`, `split-clip-renders-as-the-whole-test` (a sine-rotated circle, split at 2.0, gives the same points at 1.5, 2.25 and 3.0), `no-light-items-draw-nothing-test` (`:press`, `:fx`, `:automation` and `:blackout` items alone give `{}`).
- `laser-show.services.show-clock-test/audition-reaches-only-the-edited-show-test`: two shows playing, the editor on one with an audition: only that one's lane plays; editor closed: neither. `legacy-shows-test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test` (`legacy_shows_test.clj:321`) stays green.
- `laser-show.state.history-test/takes-shown-is-a-live-field-test` (P-7 turned around); `laser-show.state.persistent-test/takes-shown-is-saved-test`.
- `laser-show.routing.targets-test/press-items-draw-nowhere-test` (P-4); `laser-show.routing.refs-test/lane-item-targets-are-named-and-rewritten-test` (P-5).
- `laser-show.events.shows-handlers-test/duplicate-keeps-takes-consistent-test` (P-1).
- `laser-show.events.timeline-handlers-test` (existing; `show-state` `:21`, `run` `:29`): `take-ops-are-one-undo-step-test` through `events/handle-event-pipeline`, as `drop-is-one-undo-step-test` (`:761`) does; `show-takes-is-no-undo-step-test`; `addressed-events` (`:381`) gains the five NEW events, so `edits-never-create-a-show-test` (`:413`) covers them.
- Step 7 (after Q1): `laser-show.timeline.model-test/press-goes-with-its-clip-test`: move, nudge, duplicate and delete of `v7c` carry `p7c` (PR-Q's §7 fixture); an old show's ids come back unchanged.

**T2:**
- `laser-show.timeline.layout-test` (existing): `rows-with-take-lanes-test`, `hidden-lanes-make-no-rows-test`, `track-index-skips-lane-rows-test`, `hit-test-lane-rows-and-marks-test`, `content-beats-counts-take-spans-test`, `visible-item-ids-test`, `automation-points-test` (a cut curve, offset 4.0, starts at its own beat 4).
- `laser-show.views.components.visual-editors.timeline.gesture-test` (existing): `range-on-a-lane-test`, `alt-drag-selects-a-range-test`, `move-between-lanes-test`, `lane-click-test` (§8.10).
- `laser-show.views.components.visual-editors.timeline.drop-test` (existing): `preset-drop-on-a-lane-row-test`, `effect-drop-on-a-no-light-item-is-refused-test` (a press, a curve and a blackout refuse it; an `:fx` item takes the drop).
- `laser-show.events.timeline-handlers-test`: `select-range-snaps-test`, `comp-range-test`, `swap-take-test` (§8.7), `comp-take-into-range-test`, `audition-take-toggles-test`, `deleted-take-leaves-no-audition-or-range-test`, `select-items-clears-the-range-test`.
- `laser-show.ui-test.takes-test` (**NEW**, headless TestFX; `fixtures/with-toolkit`, `fixtures/with-app`, a show copied from the cue at [0 0] as `timeline_editor_test.clj:62` does, given three takes by `model/add-take` and written with `events/write-state!` as setup): `show-take-lanes-test`, `rename-take-test`, `audition-take-test`, `^:os-specific drag-range-then-enter-comps-test`, `^:os-specific shortcut-down-swaps-the-take-test`, `^:os-specific click-a-lane-comps-into-the-main-range-test`, `lane-menu-take-edits-test` (insert, duplicate, move, delete), `^:os-specific shortcut-e-splits-at-the-cursor-test`, `^:os-specific drag-clip-between-lanes-test`, `^:os-specific select-all-leaves-hidden-lanes-test`, `press-mark-selects-and-deletes-test`. Each state check after an action is in `ui/wait-for!`; chords use `KeyCode/SHORTCUT`.
- `laser-show.ui-test.timeline-editor-test/timeline-headers-align-with-lanes` (`:310`) also runs with lanes shown; the existing header-id tests (`:322`, `zones_test.clj:270`) stay green unchanged.

**Contact sheets** (AGENTS.md "Frames"; `contact-sheet/cue-sheet!`, `contact_sheet.clj:379`): the pin show at `426648c2` and after T1 (the same); a clip whole and split at 2.0 (the same); a show with three takes and the same show without its lanes (the same); the same show with Take 2 auditioned (its frames in place of the main lane's). The as-built note names all four pairs.

## 10. Phases

- **T1 · The take model** (~4 d). Steps, a commit each:
  1. the pins (§9), green at `426648c2`, and the "before" contact sheet; **NEW** `docs/RECORDED_SHOWS.md` with every saved shape of C-1 and C-2 (§4), so R1 and P1 can check theirs against it;
  2. `laser-show.timeline.takes`;
  3. normalize, `content-end`, the offset in `clip-timing-ctx`, `trim-start`;
  4. `clip-to`, the ten ops and their labels, `:to-take`, `:take-id` on `:add-clip`; `items-by-track` deleted; C-3's rules added to `docs/RECORDED_SHOWS.md`, naming each function in full now that it exists (the docs test resolves backticked `laser-show.…/name`s, `test/laser_show/docs_test.clj:188`);
  5. `playing-items` and `playing-key`, the render through them, `shows/audition-at` in `show-clock/render` and the contact sheet's `render`, `live-item-paths`, `targets/cue-refs`, and `layout/rows`' main rows without lane items;
  6. the walk, with the 200-seed sweep;
  7. after Q1 merges: `with-partners` in move, duplicate and delete.

  **Done when** §9's T1 tests pass (`clj -M:mac-arm:test -n laser-show.timeline.model-test`, `-n laser-show.timeline.takes-test`, `-n laser-show.timeline.takes-walk-test`, `-n laser-show.services.frame-service-test`, `-n laser-show.state.persistent-test`, `-n laser-show.state.history-test`), the pins are unchanged and green, `docs/RECORDED_SHOWS.md` holds every shape of §4 and `-n laser-show.docs-test` passes with it (its paths exist and its names resolve), `:tick` and `:tick-show-plain` are inside their bands, kondo is clean, the reflection baseline isn't raised, and the four contact-sheet pairs are named. Speed is *unverified* until then: for a show without takes, `playing-items` walks its tracks as `muted-track-ids` (`model.clj:134`) already does each tick, and `content-end` (run every tick through `timeline-cfg`, `animation/show_time.clj:211-212`) also walks the spans.
- **T2 · Take lanes and comping** (~5 d): lane rows and headers, drawing, the range and the comp commands, audition, the lane menus, ⌘E, drops and the inspector, the clip menu entries. **Done when** §9's T2 tests pass headless (`clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.takes-test`, then `-n laser-show.ui-test.timeline-editor-test`) with the unit namespaces above.
- **T3 · Later** (Future): dragging a highlight's edge moves a comp's split point (21.7); Delete clears a range; ranges across tracks; Live's T key for audition (it would be taken from the keyboard triggers).

## 11. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| T1 | `performance-recording/t1` | `timeline/takes.clj`; the take section, normalize, `content-end`, `trim-start`, `move-clips`, `:add-clip`, `playing-items` and the op cases in `timeline/model.clj`; `timeline/playback.clj` `:41-60`; `timeline/shows.clj` (`audition-at`); `services/frame_service.clj` `:465-478`; `services/show_clock.clj` `render`; `test/laser_show/test_support/contact_sheet.clj` `render`; `state/history.clj` `:63`; `routing/targets.clj` `:305`; `timeline/layout.clj` `rows`' main-row filter only | §9 T1 | nothing; it runs beside Q1 (both add op cases: keep both in `apply-op*`, `op-types`, `op-label`, `random-op`); step 7 after Q1. PR-P's P1 (its `cue-render` refactor of the same `render`s) comes after T1 (PR-P §10) |
| T2a | `performance-recording/t2-canvas` | `timeline/layout.clj`, `gesture.clj`, `timeline_editor.clj`, `css/canvas.clj` | layout, gesture, UI canvas tests | T1, and R1's and Q2's toolbar edits |
| T2b | `performance-recording/t2-headers` | `header.clj`, `inspector.clj`, `drop.clj`, `events/handlers/timeline.clj` | handler, drop, UI header tests | T1; T2a's lane-row shape (§5 `rows`) is frozen first |

R1 (PR-R) also changes the header rows: T2 goes after R1, or each lane rebases on it by file. One owner merges T2a and T2b and runs the full suites once.

## 12. Contract changes proposed

- **A. C-3's function lives in `model`:** `model/add-take`, same arguments (it can't work as written: see Start here). Comp, split and the take edits are `model` ops too; `laser-show.timeline.takes` requires nothing. PR-R calls `model/add-take`, as it calls `model/quantize-items` (PR-Q §11 A).
- **B. C-3's semantics:** items are cut to the span; an `:id` naming an existing take appends to it; an overdub take holds what was heard (Q-T2), so overdub ends like a replace with the merged items; `:replace` and comps first keep unbacked main-lane content in a "Kept n" take, as PR-R §12 e asks and as Live moves a clip you record over to a take lane; the pass's `:recorded` goes on a new take; an empty span changes nothing; the result is normalized. Row 3 changes, rows 4 and 5 gain a Kept take, and rows 6–15 are new (§8.2).
- **C. C-1:** `:takes` on leaf tracks only; spans in normal form and widened to their items; `:takes-shown?` is a live field (reserved here; `live-item-paths` gains it).
- **D. C-2:** the offset is ≥ 0, absent when 0, and moves only the clip's own clock; `:take/source` is on main-lane items only; marks (`:press`) are never cut, while `:fx` and `:automation` items cut like clips; split, comp and trim keep content in place through the offset, and an `:automation` item's trim never moves its curve (PR-P §12).
- **D2. C-2's wording (PR-P §11.4, and PR-R's recorded BLACKOUT):** "`:press`, `:fx`, `:automation` and `:blackout` items make no light of their own; `:fx`, `:automation` and `:blackout` items change the light of the show they are in, and `:blackout` only takes it away." `takes/no-light-types` is that set. A `:blackout` (`{:type :blackout :timeline/start on :timeline/duration (off − on) :recorded {:session :pass}}`) is a span that cuts like a clip, not a mark.
- **D3. One "which items play" (PR-P §12, PR-R §4):** `model/playing-items [cue {:audition :pass}]` and its cache key `model/playing-key`, used by the render and PR-P's `replay/index`; the audition comes from `shows/audition-at`, the `:pass` (`{:tracks :fx? :slots :bed?}`) from PR-R's render context. This replaces C-2's "plus an auditioned lane's (PR-T)" with one function.
- **D4. One round-trip pin (the integrator's choice):** `test-resources/recorded-shows/recorded-show.edn` with `laser-show.state.persistent-test/recorded-show-round-trips-test`, holding every C-1/C-2 key of the four plans (§9). T1 step 1 commits it; PR-R and PR-P reuse it in place of their own. Its contract doc is `docs/RECORDED_SHOWS.md` (§4), which T1 writes.
- **E. C-2, length:** `content-end` counts take spans (Q-T4). This changes 00 §1's "Loop and length" row.
- **F. C-6:** the editor's events are `:timeline/*` in `show-handlers` (`events/handlers/timeline.clj:670`), not a `:takes/*` domain, so no route is added to `events/handlers.clj:84`. The ops are §7's list, plus `:to-take` on `:move-clips` and `:take-id` on `:add-clip`.
- **G. R-4, made exact:** a take's items leave it only through `:delete-clips`, `:delete-take`, `:delete-takes`, `:delete-tracks` and the track list's delete, or a move off the lane (`:move-clips` with `:to-track`/`:to-take`, `:set-clip-track`). It also covers the main lane: `:replace` and a comp keep unbacked content in a Kept take (B). **R-5:** an audition plays only while the editor shows its show (Q-T5).
- **H. Copies carry a press:** move, nudge, duplicate and delete widen their ids with `model/with-partners` (PR-Q's question, Q-T7). Shows without recorded items behave as before.
- **I. Labels:** every take op has an `op-label` case. `:add-take`'s is "Record " plus the take's name, so PR-R gets "Record Take 3" from either `op-label` or its own effects.
- **J. The clip menu:** whichever of Q3 and T2 lands first builds `:on-context-menu` (PR-Q §5 Q3); T2 adds Split at Cursor and Copy to Main Lane.

## 13. Requirements on other plans

- **PR-R (02):**
  - Call `model/add-take` once per armed track per pass, in the one handler that writes the pass (R-3). Give items in show beats, each with a fresh unique id; add-take keeps those ids on the lane and gives copies new ones, so the copies are found by `:take/source :item-id`.
  - Choose the take: a fresh id, or `takes/reusable-take` for Live's reuse (never inside a loop pass: a cycle always has content after its start). Name it ("Take 3": one name for all tracks of a pass), or let `next-take-name` do it. Pass `:mode` from your overdub switch.
  - Don't write a span under 1/16 beat (it's ignored). Keep `:recorded` as you want it copied: copies keep it exactly.
  - To show lanes after a pass, put `{:op :show-takes …}` in the same handler: a live field adds no undo step.
  - Draw a pass while it records (C-5.4) on the track's main-lane row, where its copy will be.
  - With Record Quantization as its own step (PR-Q §11 C), quantize the pass's lane items and their copies, not an overdub take's copies of older content.
  - While a pass records, give `playing-items` your `:pass` through the render context (`render-cue`, PR-R §4), in your shape `{:tracks :fx? :slots :bed?}`; PR-P reads the same.
- **PR-Q (01):** a quantized start moves an item as `move-clip` does, its offset kept; an end changes the duration only; `:take-id`, `:take/source` and `:target` stay. Lane items need no special case, and normalize widens a span a quantized lane item leaves. Already in PR-Q §7 and §12.
- **PR-P (04):**
  - Build `replay/index` from `model/playing-items`, with the audition from `shows/audition-at`, and key its cache by the cue's identity and `model/playing-key`. A lane plays, and replays, only while auditioned.
  - FX items cut like clips (PR-P §11.2): a cut keeps `:effects`, `:fx/cell` and `:fx/beat-offset`, and their effects run on the look's clock, so `:timeline/offset` means nothing to them. Automation reads its curve from `:timeline/offset` (§8.3, §8.5).
  - A `:blackout` item (PR-R's) replays as darkness on its show's own frames for its span, read from `playing-items` like the rest; a cut keeps the part inside (§8.3), and it never adds light.
  - The FX group rule compares the session and the pass (`[:recorded :session]`, `:pass`; 01 §7, 04 §7.8), which press items now carry: copies keep `:recorded` exactly, so groups survive `add-take`, comps and duplicates.
  - If tap-reaction readers (`vibes/reactions.clj:213`, `:254`) ever read a show, they read `playing-items`.

## 14. Questions for the owner (answered 2026-12-03)

The owner answered Q-T1 and Q-T3; the rest take their recommended answer, as this folder follows the zones plan's rule (`plans/2026-11-19-zones/10-questions.md:5`).

1. **Q-T1. Must a show with takes open in a build from before this change?** **No.** The owner: "don't worry about older builds, i don't care abt backward compatibility." Lane items stay top-level `:items`, every reader in `03a` keeps working, and there is no file version.
2. **Q-T2. What does an overdub take hold?** **What you heard** (recommended; Live does this): the main lane's content in the span, plus what you played. Comping or swapping to it gives back the whole layered result.
3. **Q-T3. Trimming a clip's left edge:** **A, it keeps its content in place, as a split does.** The owner: "dragging a clips left edge should keep content in place, just like ableton, this is expected." The offset grows; dragging the edge back undoes a split; extending a clip before its content's start starts the content at the new edge, as today. An `:automation` item's curve never moves (PR-P §12).
4. **Q-T4. Does a show's length count its takes?** **Yes, every take's spans** (recommended). A loop over a recorded pass keeps fitting, even with an empty main lane; a show whose takes run longer plays dark to their end, unless you set a length.
5. **Q-T5. Where does an audition play?** **Only while the editor shows the show** (recommended). The Shows tab, triggers and timecode always play the main lanes.
6. **Q-T6. Are shown lanes saved with the show?** **Yes, as a live field like a folder's collapse** (recommended).
7. **Q-T7. Do move, nudge, duplicate and delete carry a press with its clip?** **Yes, as Quantize does** (recommended). A replayed tap reaction then fires where its light starts.
8. **Q-T8. Comp highlights:** **only where a copied clip sits** (recommended): no new key.

## 15. Out of scope / alternatives considered

- **Lane items nested in their takes**, so that older builds play only the main lane: rejected (Q-T1: older builds don't matter). Every reader would have to walk them, and `refs/replace-refs` (`routing/refs.clj:423`) would otherwise leave a deleted zone group in a take for a comp to bring back.
- **`add-take`, comp and split in `takes`, with `apply-op` dispatching there:** rejected; it is the cycle of §12 A. **A new low namespace holding `clip-start`, `min-clip-length` and the trims:** a cleaner layering, but it moves code with many callers for no behaviour; refactor in place instead.
- **Negative offsets** (a clip extended before its content's start keeps the content in place): rejected. The clip would show its phase-0 state before the content starts, and every reader of the offset would need the case. An `:automation` item gets the same effect more simply: its start stops at its curve's own beat 0.
- **Splitting a group's children at the cut:** rejected. Children keep absolute windows (D5) and both halves keep all of them, so dragging an edge back shows them again, as Live keeps notes outside a clip's region.
- **A stored link from a clip to its press:** rejected, as PR-Q rejected it (PR-Q §9): every copy would have to remap it.
- **Live's Draw-mode comp gesture and the T key:** out (T3). A click on a lane fills a main-lane range instead (21.6).
- **Replace or refactor:** refactor in place. `model.clj` gains a take section, ten op cases and the normalize rules; the render's filter grows where the mute filter is; nothing is replaced.
