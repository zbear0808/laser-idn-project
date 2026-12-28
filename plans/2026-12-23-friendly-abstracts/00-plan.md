# Friendly abstracts: start from a picture, edit in plain words

**Status:** In progress (P1 and P2 built, 2026-12-24)   **Last verified against:** 47bf79e4
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-22-improvement-review` 03 #8

## Start here
Tier 1: no saved format, preset id, param key or generator changes, so saved cues, the BEYOND converter and every golden stay as they are. **Answered (owner, 2026-12-23):** "Yes continue the work and implement": all ★. P1 and P2 are built (As built, below). Next is the owner trying them, then P3 (Q2 ★). The wording and the looks are in [01-words.md](01-words.md). Paths are under `src/laser_show/` unless they start with `test/`.

## Current behaviour and root cause
- Two presets with near-identical names, **Abstract** and **Abstraction**, sit side by side in one tab (`animation/presets.clj:145-159`). Both editors draw every param as one flat list (`views/components/parameter_controls.clj:381-400`, used by `views/components/preset_param_editor.clj:27` and `views/components/visual_editors/timeline/inspector.clj:165`).
- *Ran:* Abstraction has **97 rows, and 54 of its 99 params change nothing at its defaults**. Abstract has 13 rows, 4 of them dead. Nothing says which, so most sliders a new user tries appear broken.
- The labels name the maths, not the picture: "Bank 2 M Periods", "Fixed multiplier", "X2 Frequency", "Phase 2" (`animation/abstraction.clj:28-91`, `animation/generators.clj:181-196`).
- *Ran:* one slider is a trap. In Multiplier mode an Offset of 0.01 multiplies the figure by about 328 and pins it to the edge (`animation/abstraction.clj:199`).
- **Root cause:** the editor exposes the generator's inputs. There is no starting point, no picture in the editor, and no hint of what matters now.

## Design
**P1, plain words and only the rows that matter.**
- New labels, choice labels and a one-line `:hint` tooltip per param, as data in the two param tables. `:name` becomes **Loops** and **Layered Waves** (Q1). Cells and vibe reactions print the preset's id today (`animation/cue_chains.clj:70`, `vibes/reactions.clj:154`); they print its `:name` instead, for every preset.
- NEW preset key `:idle-keys`, a pure fn of params giving the set of params that do nothing now. NEW `generators/abstract-idle-keys` and `abstraction/idle-keys` read values as the generators do. Rows in the set are hidden. A row that reveals others sits above them, so a slider never moves while it is dragged.
- NEW spec keys `:section` and `:heading`, and NEW `param-controls/preset-param-sections`, which both editors call. A preset without sections looks as it does now. Sections are `:titled-pane`s, as in `views/components/transform_advanced.clj:13`; which are open is the node's own state, so nothing new goes in app state. Layer 1 starts open; the other headers say "off" or "in use".

**P2, looks and a moving picture.**
- NEW `:looks` on a preset: `[{:id :name :params}]`, 8 for Loops and 9 for Layered Waves. The editor shows them as a strip of small pictures above the sliders. A click replaces every param except the colour, as one undo step.
- A picture of the item alone, moving at the show's tempo, beside the strip. It works while the cue isn't playing. NEW `views/components/figure_view.clj` draws both, with `clock-view/ext-clock-redraw` (`:sample-every-interval?`, 33 ms) and `draw-lines!` (`views/components/preview.clj:49`), made public. Cost on the FX thread is *unverified*: probe it at 1,000 points with all six copies.

**P3, variations (Q2).** Six more pictures, "Like this, but…". NEW pure `presets/variation [preset-id params n]` nudges the shown numbers, seeded by n and the params. Clicking one takes it and offers six more. Colour, point count and copies stay.

| Event (all pure, one undo step) | Exists? | Sent from |
|---|---|---|
| `:cue-chain/update-preset-param` (`events/handlers/cue_chain.clj:221`), `:timeline/update-clip-param` (`events/handlers/timeline.clj:790`) | yes, unchanged | the sliders |
| `:cue-chain/apply-look {:col :row :item-id :look-id}` | NEW, through `preset-edit` (`cue_chain.clj:85`) | the looks strip |
| `:timeline/apply-clip-look {:show-id :clip-id :look-id}` | NEW, through `set-clip-params` (`timeline.clj:500`) | the same strip in the inspector |
| `:cue-chain/apply-variation`, `:timeline/apply-clip-variation`, with `:n` | NEW, P3 | the variations strip |

The params are written where they are today: the item's `:params`, saved and undoable. The new events get labels in `events/handlers/history.clj:227`.

## Examples and invariants
| Input | Result |
|---|---|
| Layered Waves at its defaults | layer 1 shows Width, Height and Pinch; its depth rows are hidden; layers 2 and 3 say "off" |
| `:b2-x-amp` 0 → 0.3 | layer 2 says "in use"; its Wave, Waves, Start and Drift rows appear below Width |
| `:b2-x-mode :modulator` | that direction shows only "How it joins" |
| Loops with `:mix` 0 | the second loop's four rows are hidden |
| look `:star` on a red Loops item | the star's params, still red; an unknown look or a deleted item changes nothing |

1. **A hidden row does nothing:** changing it to any value in range leaves the frame equal. One exception: a zero Offset in the Multiplier and Fixed multiplier modes is hidden because of the trap above, and shown when it isn't zero.
2. Every look and variation is in range, draws light, and keeps the colour.
3. P1 and P2 change no frame: `effects_pin.edn` stays byte for byte.

## Tests
- **P1, NEW:** `laser-show.animation.idle-keys-test/hidden-params-draw-nothing-test` (a seeded walk, `IDLE_FUZZ_SEED`) and `.../defaults-show-few-rows-test`; `parameter-controls-test/preset-sections-test`. Change `preset-param-editor-test/abstract-preset-edit-test`, `.../abstraction-preset-edit-test` and `grid-tab-test` for the names.
- **P2, NEW:** `laser-show.animation.looks-test/every-look-draws-in-range-test`; `cue-chain-handlers-test/apply-look-test`; `timeline-handlers-test/apply-clip-look-test`; `preset-param-editor-test/look-click-is-one-undo-step-test`. **P3, NEW:** `looks-test/variations-stay-in-range-test`.
- A contact sheet of the looks, compared with the two here. The gallery (`:ui-gallery`) before and after, for both editors.

## Alternatives considered
- **One merged preset:** they count time differently (beats and seconds) and sample the path differently, and the converter writes Abstraction's params. Clear names cost less.
- **A clickable chart of loop ratios, or dragging the curve itself:** good for Loops, no help for Layered Waves, where the difficulty is. Revisit after P2.
- **Master Size and Speed knobs:** the Scale effect and the cue's Speed already do this.
- **Out of scope:** modulating preset params, and beat-locked speeds for Layered Waves, which would change what imported BEYOND cues draw.

## Questions for the owner
- **Q1, the names** in the bank, the cue list and on cells. (a) ★ **Loops** and **Layered Waves**: each says what you see. (b) **Simple Abstract** and **Advanced Abstract**: familiar, but says nothing about the picture. (c) **Spirograph** and **Wave Builder**: the clearest first name, but a toy maker's trademark. Blocks P1.
- **Q2, variations.** (a) ★ Build P3 after you've tried P2: it's the quickest way to explore Layered Waves without knowing the sliders, at the cost of one more strip. (b) Leave it out. Blocks P3 only.
- **Q3, hidden rows.** (a) ★ Hide rows that do nothing: the shortest list. (b) Grey them out: you see all that exists, but the list stays 97 rows. Blocks P1.
- Reply all ★, or name the ids you'd change.

## As built (P1 and P2)
[Loops](built-loops.png) and [Layered Waves](built-layered-waves.png) in the cue editor. Where it differs from the design:
- **The figure and looks stay put; only the sliders scroll,** so you see what a slider does. The sections of Loops all start open, since it has few rows.
- **Pinch rows are hidden while their layer moves nothing,** beyond the table in [01-words.md](01-words.md). Gaps comes first under Pinch, so choosing it shows the rows below it.
- **Pictures use `preview/draw-thumbnail!`,** made public, instead of `draw-lines!`: it is the one drawing on black.
- **Cells and file names say a preset's name** ("Circle", not "circle"), so a cue saved to a file with no name of its own is `Circle.edn`.
- **In every param list, the slider now gives way before its number box,** which the 300 px timeline inspector used to squeeze to one digit.
- **Two exceptions to "a slider never moves while it is dragged":** ticking Use depth waves adds the Depth rows to the layers above it, and dragging a multiplier's Position to exactly 0 hides that row (undo brings it back).
- **Cost:** the heaviest figure (1,000 points, seven copies) took 2.4 to 6.6 ms a picture on the FX thread, 30 times a second, on a busy machine (8 cores, load 86). It is only drawn while its editor is open. Not a quiet-machine number.
- `effects_pin.edn` is unchanged and `effects-coverage-test/every-preset-param-changes-output-test` is green, and the looks are drawn by the same generators as the two sheets here.
