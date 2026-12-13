# Wave 1 review: quality (quality-review + deslop, across the whole diff)

Read at `protocols/integration` fddb4f94, base 89d2dd63 (`git diff 89d2dd63...HEAD`, 33 files). Lens: `.agents/skills/quality-review` and `.agents/skills/deslop`. Spec layout spot-checked against `specs/art-net.txt` and `specs/E1-31-2018.txt` (ArtPoll/ArtDmx/ArtTimeCode/ArtTrigger offsets, E1.31 Table 4-1 offsets, option bits, §6.7.2): no mismatch found. Correctness of the codecs is the other reviewers' lens.

Ran: kondo on the 33 diff files with `:unused-binding` on (0 warnings); `clj -M:callgraph dead` (new dmx and rasterizer vars are test-only, which is expected in wave 1: the node, P5b and P5c are their callers; nothing else new is dead). Files past 1,000 lines: none newly; `events/core.clj` was 1,110 and grows to 1,133 (finding 7).

## Findings, most severe first

No blocker.

1. **should-fix: stale UI text.** `src/laser_show/views/dialogs/ilda_export.clj:18` says `"Indexed, 64 colours (format 1)"`, but the fix round (9d47f00d) made format 1 a 256-entry palette (64 hues × 4 levels, `animation/ilda.clj` `export-palette`); 9d47f00d didn't touch the dialog. The operator is told the wrong thing. Fix: "Indexed, 256 colours (format 1)" or "Indexed (format 1)". Read.

2. **should-fix: an assertion no src change can fail.** `test/laser_show/services/offline_render_test.clj:23` compares `offline-render/cue-ticks` with `contact-sheet/cue-ticks`, but `test_support/contact_sheet.clj:127-132` is now a one-line wrapper over the same `offline-render/cue-ticks` (and `input-values` reads an empty store in both). Any change to `cue-ticks` changes both sides. The wrapper is a pass-through too (check 7), kept only for `rig-shows-test` and `takes-pin-test`. Fix: delete the wrapper, have its two callers call `offline-render/cue-ticks … (offline-render/input-values state)`, and drop line 23 (or pin the frames against `rig-shows/golden-frames`, which do come from outside this fn). Read.

3. **should-fix (plan item): a second copy of the clock's tick, now on a product path.** `services/offline_render.clj:63-99` (`render`, `tick`) copy `services/show_clock.clj:115-139` and `:230-285` (`render`, `tick!`). It moved out of test-support into src, and the `.ild` export now promises "the laser's frames as it is sent them" (Q-PR-1-e A). The copies already differ: the clock renders `live-state` (live edits), sets `:item-points?` for edited cells, catches each cue (`render-cue`), and merges `:automation`. None of that changes a laser's frame today, but the next stage added to `tick!` silently leaves the export behind, and no test compares the two. Fix: one pure "compose a tick" fn (state, runtime, input-values, routing → `{:cues :composed :projector-ctx …}`) in `frame_service` or `show_clock` that both call. It crosses `show_clock.clj`, outside this wave's lanes, so it's a plan item. Read.

4. **should-fix: the "lasers that are on, in rig order" check is now copied.** `events/handlers/ilda.clj:64-67` `export-lasers` copies `state/rig_file.clj:120-124` `show-lasers`: both are `filterv rig/enabled?` over `rig/effective-order`. Fix: `rig/enabled-order [projectors order]` in `routing/rig.clj`, called by both. Read.

5. **should-fix: protocol branching spread through `dmx/merge.clj`.** `(= protocol :sacn)` / `(= (first k) :sacn)` is checked at 8 sites: `:66`, `:82`, `:112`, `:116`, `:120`, `:124`, `:141`, `:143-144`. The "store the universe and its merged bytes" tail is written 3 times (`:106`, `:135`, `:146`), and "lose the universe" twice (`:105`, `:133`). Adding a third source kind, or changing Art-Net's policy (owner question 3 in the as-built), means editing every branch. Fix: a per-protocol policy map (`:max-sources`, `:select` (priority or all), `:sequenced?`, the expiry rule, the source-key and entry fns), plus `put-universe`/`lose-universe` helpers. Pure and in one lane, so it's cheap now. Read.

6. **should-fix (low): byte readers and refusals copied between the codecs.** `dmx/artnet.clj:56-70` and `dmx/sacn.clj:72-86` both define `u8`, a big-endian `u16` and `rejected`, and `edges.clj:33,35` and `merge.clj:59` inline `u8` again. `check!` (`artnet.clj:151-154`, `sacn.clj:219-222`) is copied with different messages: Art-Net's `(str … what …)` prints `:port-address`, sACN's `(name what)` prints `priority`. Fix: a `dmx/bytes.clj` (u8, u16be, u16le, u32be) and one `check!` taking the packet name. Read.

7. **should-fix: ILDA file writing lives in the event pipeline.** `events/core.clj:647-663` (`write-error-sentence`, and the render, `Files/write` and naming inside `effect-ilda-write`) grows a file already past 1,000 lines. The read side's file I/O and error sentences live in `state/ilda_files.clj` (`read-file`, `read-failure`, `source-name`), so the effect is the only place that knows how a write fails. `handlers/ilda.clj:130` `file-name` copies `core.clj:651`'s `(.getName (File. path))`. Fix: `ilda-files/write-file!` and `ilda-files/write-failure`, so the effect reads like `effect-ilda-read`. Read.

8. **nit: 0..1 clamps hand-written three times.** `animation/ilda.clj` `colour-byte` and `unit-of`, and `services/rasterizer.clj:56` `clamp01`, all restate `animation.types/clamp-unit`. Read.

9. **nit: the "is this point drawn" rule exists twice.** `services/rasterizer.clj:44-54` (`value`, `drawn?`) copies `views/components/preview.clj:45-56` (`value`, `on-canvas?`, `lit?`). They agree today, and the rasterizer's docstring says it follows the preview's rules. Keep the primitive, hinted form (the Keep list), but in one place: a public `rasterizer/drawn?` that the preview calls, or a predicate in `animation.types`. The as-built kept `drawn?` private because "nothing outside the rasterizer would call it", but the preview is that caller. Read.

10. **nit:** `backend/multi_engine.clj:160`: a docstring line runs past the others' width (safety-stage file: docstring only, no code change). `state/domains.clj:200` gives `:format 5 :beats 4.0`, where `(first ilda/export-formats)` already says 5. The dialog's `:beats` becomes the export's `:length` at `handlers/ilda.clj:144`: one name would read better. `dmx/edges.clj:39-43` works out the press and release conditions twice: bind them once. `services/offline_render.clj:64,85,135,189`: four parameters are named after the public fn `input-values`, so the docstring's "input-values (input-values)" is hard to read. Read.

11. **nit, bad value:** `services/offline_render.clj:138` (moved, now public in src) checks beats with `number?` and `(<= 0 %)`, so `##Inf` gets through and fails later with `Value out of range for long` instead of the sentence. Not reachable from the export, whose beats come from `frame-beats`. Fix: `(some? (cue-timing/finite %))`. Read.

Checked, nothing found:
- UI checks outside `ui/wait-for!`: `ui_test/ilda_export_test.clj:45,56-59` come after a wait-for on an event that follows them.
- New runtime state: only `[:ui :dialogs :ilda-export]`, which the handlers check again against the current state.
- Comments and private docstrings: none beyond spec citations.
- Unused bindings: none.

## Copies, grouped

- The clock's tick: offline_render 63-99 and show_clock 115-139, 230-285 (3).
- Enabled lasers in order: handlers/ilda 64 and rig_file 120 (4).
- dmx byte readers, `rejected` and `check!`: artnet, sacn, edges, merge (6).
- File name from a path: core 651 and handlers/ilda 130 (7).
- 0..1 clamp: ilda ×2, rasterizer, `t/clamp-unit` (8).
- The drawn-point rule: rasterizer and preview (9).

VERDICT: fix-first. Fix 1 and 2 (minutes); 4 to 7 are cheap in-lane cleanups; 3 is a plan item. No blocker.
