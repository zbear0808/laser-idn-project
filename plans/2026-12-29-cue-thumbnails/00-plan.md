# Thumbnails on the cue and effects grids

**Status:** Proposed   **Last verified against:** 12c9bf385
**Depends on:** none   **Supersedes:** none   **Related findings:** ux-review 02 (`plans/2026-12-03-ux-review/02-building-looks.md:164`: cells have no thumbnail)

## Start here

Tier 1: no saved file, wire format or output path changes. Next is the owner's answers to D1 and D2, then step 1. The rule to keep: **a grid at rest costs nothing**, so no timers, no polling and no renders, and a drag in an editor starts none either.

## 1. Current behaviour and costs

- The browser's picture is `audition/thumbnail` (`services/audition.clj:226`): 8 pictures over 4 beats, thinned to about 160 points, made on one background thread and cached by the cue's content. Each row's canvas polls it 10 times a second with its own timer (`views/components/audition_view.clj:48`, `:59`).
- `grid-cell` and `effects-cell` (`views/components/grid_cell.clj:275`, `:403`) draw text only. A parameter edit doesn't describe them again today, because `subs/cell-display-data` (`subs.clj:192`) comes out equal.
- Measured with headless probes (M1, no other JVM, default show's 32 cues, warm unless it says cold):

| What | Cost |
|---|---|
| All 32 thumbnails | 17 to 30 ms, 19 MB, on one background thread; the first time (cold) 641 ms |
| The same, with the show clock's memos shared across a cue's 8 pictures (before thinning) | 20 ms against 30, 14 MB against 19; pictures identical |
| FX thread's part of drawing one | about 4 µs (244 in 0.95 ms); the GPU's part is *unverified* |
| Show clock tick, 8 cues playing, a thumbnail thread that never stops | p50 and p95 within the runs' own spread; p99 too noisy to call |

So a picture is cheap once. Copying the browser's way into the grid would go wrong in repetition: up to 208 cue cells polling, and a slider drag making a new thumbnail (about 0.6 MB) per event, each a new cache entry until the 400-entry cache (`audition.clj:37`) empties itself.

## 2. Changes

1. **Cheaper render**, `services/audition.clj`: `cue-thumbnail` (`:182`) passes one `frame-service/preset-memo` and `chain-memo` (`services/frame_service.clj:141`, `:193`) along its 8 pictures, as `offline-render/play!` does. The browser gains too.
2. **Ask once, hear once**, `services/audition.clj`: **NEW** `cached-thumbnail [item]` (nil when not made; starts nothing) and **NEW** `make-thumbnail! [item delay-ms wanted? deliver!]`. After the delay, on the existing thread, it does nothing unless `(wanted?)`; else it makes or finds the thumbnail and calls `(deliver! made)`. After each render that thread rests 4 times as long as the render took, 50 ms at most, so a big show filling in stays a trickle. `read-item` (`:116`) gains `:grid-effects`, and the cache key gains the item's `:effects`.
3. **The canvas**, `views/components/audition_view.clj`: **NEW** `grid-picture {:item :side}`, a `:canvas` with a `make-ext-with-props` prop (as `text.clj:67`), so its setter runs only when the item or size changes. Cached: draw now. Empty canvas: ask with no delay. Otherwise keep the old picture and ask 300 ms after the last change; `wanted?` is "this canvas is still in a scene and still wants this item", so a drag's earlier requests do nothing. A resize redraws the picture it holds. Drawing stays `preview/draw-thumbnail!` (`preview.clj:155`), so it looks as in the browser.
4. **The cells**, `grid_cell.clj`: `generic-grid-cell` (`:98`) takes an optional `:picture` desc, which the vibe picker doesn't pass. **NEW** private components `cue-picture` and `effects-picture` hold the content subscriptions, so an edit describes one canvas and not the cell with its menus. Their items leave out what doesn't change the picture (the name, on or off). No picture for an empty cell or one with only Reroutes. The label is one line with an ellipsis, the full name goes in the tooltip, and ⚡, ⚠ and the playing dot move to the top-left corner. CSS in `css/grid_cells.clj`.
5. **Motion** (D2 ★): entering a cell starts one timer for that canvas, stepping its 8 kept pictures every 250 ms; leaving, or the canvas going, stops it and draws the still. Nothing renders.

Pictures stay in the service's cache and on the canvas, never in app state: no events, no undo, not saved.

## 3. Tests

- `audition-test/thumbnails-move-test`: a row that memoized pictures equal `picture`'s. **NEW** `audition-test/only-the-wanted-thumbnail-renders-test`: 60 requests, the last wanted: one render, one delivery.
- `grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test`: a row where a parameter edit describes no cell.
- **NEW** `ui-test.grid-test/cells-show-their-pictures-test`: a cue and an effects cell light pixels; `clock-view/running-timers` (`clock_view.clj:89`) is the same with a full grid and an empty one; hovering moves the picture and leaving stops it.
- Kept green: `cache-working-set-test` (1,492 entries today, 2,048 allowed), `cells-grow-with-the-window-test`, and the drag tests in `grid-test`.
- **Speed gate**, alone on the machine, before and after, with the shipped JVM flags: tick p99 and frame send lateness with 8 cues playing, for a grid at rest, a 10 s slider drag, and opening a 208-cue show; plus JavaFX's pulse log for the Grid tab opening. At rest must match before. If the drag or the opening moves p99 past the runs' spread, it doesn't land.

## 4. Decisions

- **D1, where the picture sits.** ★ (a) Above a one-line name (`mock-under.png`): both stay readable, but long names are cut. (b) Filling the cell behind the name (`mock-behind.png`): a bigger picture, but lines run through the text. The mock-ups still wrap names onto two lines; (a) wouldn't.
- **D2, what moves.** ★ (a) Only the cell under the pointer, as in the browser. (b) Playing cells too, from the same 8 kept pictures: livelier, for 4 small redraws a second per playing cue, and it's a loop, not the live output.

Reply all ★, or name the ids you'd change.

## 5. Alternatives considered

- **Live pictures from the show clock:** a redraw per cell per tick, and nothing to show for cues that aren't playing.
- **Bitmaps made off the FX thread:** saves 4 µs a cell and adds a second drawing routine that has to match the first.
- **Rendering only scrolled-in rows:** all 208 cells come to about 0.2 s of background work once, so tracking the scroll isn't worth it.
- **Moving the browser off polling:** separate; it polls only the rows in view.
