# PR-T detail: every reader of a show's `:items`

**Status:** Done (the readers it lists were handled in T1, built and merged on `performance-recording/build` (2026-12-04))   **Last verified against:** `8f45affe`
**Depends on:** none   **Supersedes:** none   **Related findings:** `03-takes-and-comping.md` §1 (probes P-1…P-9), 00 C-2

The audit `03-takes-and-comping.md` §5 works from. Found by grepping `src/` for `:items`, `clip-start`, `clip-end`, `effective-length`, `content-end`, `layout/rows`, `cue-refs` and `fresh-ids`, then keeping the readers a show's `:items` reach (a show is a timeline cue map in `[:chains :shows id]`; grid cells are readers only where a show can get into one). The review (2026-12-03) checked the citations and verdicts, and folded the readers it found missing into rows 5, 11, 16, 22 and 52. For each reader: what it must do with **lane items** (items with a `:take-id`) and with the **no-light types** (`:press`, `:fx`, `:automation`, `:blackout`, 00 C-2 as `03` §4 words it). "None" means the reader is right as it is; the test that pins it is named in `03` §9. Paths are under `src/laser_show/`.

## 1. What plays and how it is drawn (the show clock thread)

| # | Reader (file:line) | Reads | Lane items | No-light items | Change |
|---|---|---|---|---|---|
| 1 | `generate-frames-by-zone`, the mute filter (`services/frame_service.clj:476-478`) | every top-level item but a muted track's | play today (P-3) | render `{}` | T1: items are `model/playing-items` (main lanes, or an auditioned lane; minus what a pass quiets) |
| 2 | `render-item-tree-by-zone` (`frame_service.clj:254-316`) | `:preset` and groups; `:else {}` (`:316`) | — | `{}`, so they draw nothing (P-3), a `:blackout` too; PR-P's replay reads `:fx`, `:automation` and `:blackout` (a `:blackout` darkens its show's own frames for its span) | none; `no-light-items-draw-nothing-test` pins it |
| 3 | each clip's clock (`frame_service.clj:486-492`, `timeline/playback.clj:41-60`) | `:timeline/start` | — | an `:fx` item's effects run on the look's clock (PR-P §7.5), not this one | T1: `local` adds `:timeline/offset`, which may be negative (P-9), and a clip whose own time is below 0 renders nothing, its children and effects included |
| 4 | track effects (`frame_service.clj:494-503`, `render-track-tree` `:371`) | items grouped by `:track-id` | get the filtered items | — | none |
| 5 | `:item-points` (`frame_service.clj:518-526`) → cue warnings (`routing/compose.clj:212`, `:244`), and their item names (`subs/item-name`, `subs.clj:632-640`) | the filtered items' points | not counted unless auditioned | no points | none |
| 6 | `active-runs` (`animation/show_time.clj:476-489`, `(seq (:items chain))` `:488`) | whether a chain has items | a show with only lane items still runs, and draws nothing | — | none |
| 7 | `advance` → `playback/timeline-cfg` → `model/effective-length` (`show_time.clj:211-212`, `timeline/playback.clj:28-31`), every tick | `content-end` (`timeline/model.clj:484`) | counted, as today | counted | T1: take spans count too (Q-T4); one more walk per tick, measured by `:tick-show-plain` and `:tick-show-takes` |
| 8 | `show-clock/render` (`services/show_clock.clj:122-151`) and its copy in `test/laser_show/test_support/contact_sheet.clj:256-278` | the run's cue | — | — | T1: `:audition` from `shows/audition-at` for the edited show |

## 2. The document model (`timeline/model.clj`)

| # | Reader | Reads | Lane items | No-light items | Change |
|---|---|---|---|---|---|
| 9 | `items-by-track` (`:178`) | groups by `:track-id` | would mix lanes into the main lane | — | T1: deleted; it has no caller in `src/`, `test/` or `dev/` |
| 10 | `normalize-item`, `normalize-timeline-cue` (`:374`, `:392`) | timing, `:track-id` | keep a dangling `:take-id` (P-2) | timing as for any item | T1: §8.1's rules |
| 11 | `content-end`, `effective-length` (`:484`, `:489`), and the length's other readers: `start-beat` (`events/handlers/timeline.clj:391-401`), `playback/seek-beat` and `inside?` (`timeline/playback.clj:33-39`, `:131-134`), `layout/end-beat` (`timeline/layout.clj:358-364`), `shows/djlink-problem` (`timeline/shows.clj:210-223`), the inspector's length (`views/components/visual_editors/timeline/inspector.clj:274-278`) | every item's end | counted | counted | T1: spans count too, so every one of them follows Q-T4 with no change of its own |
| 12 | `update-items-by-id`, `remove-ids`, `top-level-clips` (`:504`, `:514`, `:522`) | items by id | top-level items like any | like any | none |
| 13 | `clips-span` (`:530`), for duplicate's offset | the selection's span | — | a press widens it | after Q1: partners included (`with-partners`) |
| 14 | `move-clips` (`:539`) | `:to-track` a leaf | a lane item moved to another track lands on its main lane (normalize drops the take) | moved as clips | T1: `:to-take`; with `:to-track` and no `:to-take` it removes `:take-id` itself, so a move to its own track's main row lands there too; after Q1: partners |
| 15 | `duplicate-clips` (`:562`) | deep copies, fresh ids | copies keep `:take-id` (the take isn't inside them, so its uuid stays) and stay on the lane; a main-lane copy's duplicate keeps its `:take/source`, and is unbacked where it lands (P-10; duplicated with its source, the link follows the new copy) | copies keep `:fx/cell`, `:slot`, `:points` | after Q1: partners |
| 16 | `delete-tracks` (`:570`); the track list's delete (`handle-update-tracks`, `events/handlers/timeline.clj:244-261`) | clips whose `:track-id` is a removed leaf | lane items carry the track's id, so they go too; the takes are inside the track map | go too | none |
| 17 | `move-tracks` (`:599`), the sidebar drop (`events/handlers/timeline.clj:244`) | track maps | `:takes` move with their track | — | none |
| 18 | `:delete-clips` (`:664`) | ids | an explicit delete (R-4's exception) | — | after Q1: partners |
| 19 | `:add-clip` (`:666`) | `insert-track` | — | — | T1: optional `:take-id` |
| 20 | `:set-clip-track` (`:683`) | a leaf | lands on the new track's main lane | — | none |
| 21 | `update-effects` (`:612`) | an item by id | like any | an `:fx` item's `:effects` are edited here (PR-P §5) | none |
| 22 | `trim-start` (`:259`), and `trim-loop-start` (`:286`), which reuses it | start and end | — | an `:automation` item's start stops at its curve's own beat 0; a `:press`, `:fx` or `:blackout` item has no own time, so its edge just moves | T1: the offset follows the edge both ways, below 0 too (Q-T3); `clip->loop` (`:278`) keeps only a loop's start and length, so loops don't change |
| 23 | `loop-inside` (`:739`) | `effective-length` | counted | counted | none (row 11 feeds it) |
| 24 | `chains/fresh-ids` (`animation/chains.clj:239`), the show's Duplicate (`events/handlers/shows.clj:458`) | every uuid | `:take-id` and `:take/source` follow their take and item (P-1) | effects inside `:fx` items get fresh ids | none |

## 3. The editor (views)

| # | Reader | Reads | Lane items | No-light items | Change |
|---|---|---|---|---|---|
| 25 | `layout/rows` (`timeline/layout.clj:51`) | `:clips` by `:track-id` (`:86`) | drawn on the main row today (P-8) | drawn as clips | T1: main rows hold main-lane items only (PR-R §13); T2: lane rows |
| 26 | `layout/content-beats` (`:98`) | item and loop ends | — | — | T2: span ends too |
| 27 | `clip-rect`, `clip-draw-order`, `hit-test` (`:327`, `:338`, `:366`) | row clips | from lane rows | a press is a mark (`mark-rect`) and hits first | T2 |
| 28 | `draw-overlaps!` (`views/components/visual_editors/timeline_editor.clj:169`) | overlapping row clips | per row | a press overlaps its own clip: skip marks, curves and blackout bands | T2 |
| 29 | `draw-clips!` (`:185`) | row clips | dimmed, comp regions bright; a clip's part before its origin hollow | presses as ticks, `:fx` as named bars, `:automation` as curves (PR-P §12), `:blackout` as a dark band | T2 |
| 30 | `draw-empty-state!` (`:255`, `(empty? (:items cue))` `:263`) | any item | a show with only takes shows no hint | — | none |
| 31 | `preview-value` (`:345-360`) | `layout/rows` of the dragged cue | the same rows | — | none (row 25) |
| 32 | ⌘A (`:440-443`) | every item | selects lanes, hidden or (before T2) never drawn, so Delete could remove them (P-12) | — | T1: `layout/visible-item-ids` |
| 33 | ⌘D (`:434-438`), nudge (`events/handlers/timeline.clj:233`), Delete (`:200`) | the selection | stay on their lane | — | after Q1: partners (row 13–18) |
| 34 | `gesture/marquee-ids` (`views/components/visual_editors/timeline/gesture.clj:93`) | rows' `:clips` | shown lanes' items are selectable | — | none |
| 35 | `gesture/update`'s move (`gesture.clj:127-136`) | `to-track` for a `:track` row | — | — | T2: `:to-take` for lane rows |
| 36 | `inspector/selection-target`, `clip-section`, `timeline-section` (`views/components/visual_editors/timeline/inspector.clj:41`, `:72`, `:274`) | one item; the item count | "On Take 2"; the track combo lands on a main lane | a PRESS, AUTOMATION or BLACKOUT section, with no target or effects; `:fx` without a Target field | T2 |
| 37 | `device-chain` (`views/components/visual_editors/timeline/device_chain.clj:132`) | the selected clip's `:effects` | like any | an `:fx` item's chain shows; a press, curve or blackout has none | T2 (by row 36) |
| 38 | `drop/preset-target`, `effect-target` (`views/components/visual_editors/timeline/drop.clj:26`, `:44`) | the hit row and clip | `(:id row)` is `[t k]` on a lane row: use `:track-id` | effects refused on a press, curve or blackout, taken by an `:fx` item | T2 |
| 39 | `handle-add-effect-to-timeline-item` (`events/handlers/timeline.clj:347`) | the target id | like any | refuses a press, curve or blackout | T2 |
| 40 | `prune-selection` (`events/handlers/timeline.clj:132`), run only after an op (`apply-op-to-state`, `:152`), never after an undo (P-13) | `(:items cue)` ids | kept | kept | T2: also prunes `:range` and `:audition`, and the selected items of hidden lanes; an audition an undo leaves is read through `takes/audible` |
| 41 | `header-row` (`views/components/visual_editors/timeline/header.clj:174`) | rows | `take-header-row` for `:kind :take` | — | T2 |
| 42 | the `:timeline-items` effect domain (`events/handlers/chain/helpers.clj:36-60`) | paths into `[:chains :shows id :items]` | top-level, so paths work | an `:fx` item's effects edit here | none |
| 43 | `open-editor` (`events/handlers/shows.clj:89-114`; `(empty? (:items show'))` `:105`) | any item; normalizes as a backfill (`:110`) | a show with only takes doesn't open the browser | — | none |

## 4. Targets, zones and the rig

| # | Reader | Reads | Lane items | No-light items | Change |
|---|---|---|---|---|---|
| 44 | `targets/cue-refs` (`routing/targets.clj:305-322`), via `show-draw-refs` (`subs.clj:1522-1529`) and `ref-usage` (`subs.clj:1543-1549`, `zone-maps/usage` `routing/zone_maps.clj:306`) | where each non-group item resolves | counted: an auditioned lane draws there | a press counts as its fallback today (P-4) | T1: skip `no-light-types`. The zones revisions (`plans/2026-12-03-zones-revisions.md`, ZV2, ZV3) edit this file but not this function |
| 45 | `targets/explain-cue` (`routing/targets.clj:258`), `subs/show-target-explain` (`subs.clj:1594-1601`) | every item's resolution | entries, for the chips | entries, unused | none |
| 46 | `targets/content-resolutions`, `cell-badge` (`routing/targets.clj:480`, `:503`) | a grid cell's items | grid cells only | — | none |
| 47 | `refs/cue-refs`, `rewrite-cue` (`routing/refs.clj:287`, `:355`), `shows-using` (`:333`), `zones-in-use` via `show-zone-refs` (`subs.clj:1390-1396`) | every item's and track's `:target` | named and rewritten (P-5): a deleted group leaves no take. With ZV2, the map editor's warnings read `zones-in-use` (`:in-use`), so a zone only a take names is warned about too, as a comp can bring it back | no `:target` | none |
| 48 | `ref-owners` (`state/rig_file.clj:319-324`) | `refs/chain-ref-usage` with shows | lane items count as uses, so the rig report warns before a comp brings a missing group back | — | none |

## 5. Vibes, the grid, the clipboard, files

| # | Reader | Reads | Lane items | No-light items | Change |
|---|---|---|---|---|---|
| 49 | `reactions/effects-in`, `listens-to` (`vibes/reactions.clj:213`, `:254`) | a chain's effects | grid cells only (`:302`, `vibes/library.clj:617`) | an `:fx` item holds tap reactions | none now; a later reader of a show uses `playing-items` (`03` §13, PR-P) |
| 50 | `faders/master-at`, `master-only?` (`vibes/faders.clj:109-124`) | effect cells | grid only | — | none |
| 51 | `library/audience-cue?` (`vibes/library.clj:113-138`) | a grid cell's `targets/cue-refs` | grid only: shows aren't audience-gated by vibes | — | none |
| 52 | `cue-chains/grid-content` (`animation/cue_chains.clj:78`; `events/handlers/grid.clj:65`, `subs.clj:346`, `:373`), and `timeline-cue?` (`:60-76`), which looks at items' keys only without an `:editor-type` | a grid cell's presets | grid only; a show has `:editor-type :timeline` | — | none |
| 53 | `clipboard/payload`, `untimed` (`state/clipboard.clj:170`, `:162-168`) | a copied cell's items | no Copy reaches a show's clips (`list-type` is nil for `[:timeline-tracks id]`, `:92`; a timeline cell pastes nowhere, `:154`) | — | none; a later timeline Copy must also drop `:take-id`, `:take/source` and `:timeline/offset` |
| 54 | `check-shows!` (`state/persistent.clj:125-147`) | `:items` and `:tracks` are sequences of maps | — | — | none; `:takes` is normalize's |
| 55 | `zones-z4` (`state/migration.clj:297`) | grid cue chains | shows aren't migrated | — | none |
| 56 | `rekordbox/apply` (`rekordbox/apply.clj:7`) | never changes `:items` or `:tracks` | — | — | none |
| 57 | `tc-range`, `timecode-problem`, `length-beats` (`timeline/shows.clj:124`, `:172`, `:312`), `now-playing-show` (`subs.clj:3153-3172`) | `effective-length` | counted (row 11): a show's timecode slot covers its takes | counted | none (Q-T4) |
| 58 | `live-item-paths`, `live-item-index`, `graft-live-item` (`state/history.clj:63-66`, `:226-232`, `:241`) | maps with an `:id` | — | — | T1: `[:takes-shown?]` (P-7); take ids are unique, so grafting finds them, and an undo keeps a track's lanes shown (P-13) |
| 59 | `show-lock/blocked-events` (`events/show_lock.clj:34`) | event types | take ops go through, as clip edits do (S-5) | — | none |
