# UI audit 2: busy states, the new timeline, what's left of the old look

**Status:** Proposed (2026-12-25)   **Last verified against:** `146bd13be`
**Depends on:** none   **Supersedes:** none   **Related findings:** `ui-tidy/fix` (unmerged, `13404eced`)

## Start here

- Nothing is built. **Next is** P1, which needs no decision; D1 to D4 wait for the owner.
- Tier 1 (CSS, labels, layout). The first audit looked at idle screens; this one puts the app to work: E-STOP and BLACKOUT on, lasers failing, six lasers, 30 shows, long names, every effect editor, the timeline with tracks, a clip and its browser.
- **How it was measured.** The UI gallery at 1000x640, 1024x700, 1366x740, 1920x1050 and 2560x1400, and 37 busy scenes at three of those. Toolbar and divider numbers come from a headless probe. *Ran* means measured or seen in a picture; *Read* means from the code only. One person did it: no second reviewer checked it.
- **Healthy:** the 42 gallery screens cut off nothing but the Shows table. Each kind of control has one look in nearly every screen, and the inline-style and colour baselines have not grown.

## Decisions for the owner

1. **D1 · BLACKOUT while it's on.** E-STOP on is a solid red button. BLACKOUT on is the quieter one: it loses its button shape and becomes red text on black.
   - ★ Solid fill while on, orange like its chip, so it can't be mistaken for E-STOP.
   - Solid red, like E-STOP. Costs: the two look the same at a glance.
   - Leave it.
2. **D2 · How much red?** Delete in every list toolbar and Remove on every row are filled red, the colour that otherwise means E-STOP, record and errors.
   - ★ Plain buttons in toolbars and rows; red stays on the button that confirms, and on Remove for a whole laser.
   - Leave it.
3. **D3 · The timeline browser's results.** They're a stack of grey buttons; the Grid tab's browser is a plain list.
   - ★ Plain list rows in both, as in Ableton's browser.
   - Leave it.
4. **D4 · Small effect editors.** The drawing in an effect editor is 116 px square, even in a big window with the space empty.
   - ★ Leave it here, and plan it on its own: it needs a size that follows the window.
   - Do it in P3.

"All ★" is a complete answer.

## Findings

Paths are under `src/laser_show/views/` unless they start with `css/`.

### High

| # | What you see | Cause and fix |
|---|---|---|
| H1 | **The toolbar runs out of room when something goes wrong**, at the default 1200 px too. With one laser failing and two slow, "Trigger", "BPM", "TAP" and the LOW FPS chip are cut. With E-STOP on as well, its chip is just "…". *Ran* | `toolbar.clj:308`. The bar wants 938 px idle, 1,075 with E-STOP, 1,211 with errors and 1,348 with both. Drop the E-STOP chip (the button already says it), and give up space in a set order: the "Trigger:" and "BPM:" words, the status text (its tooltip has it), then the Link button. `tuck_bar.clj` already does this for the timeline |
| H2 | **`ui-tidy/fix` pushes the bottom half of the cue editor's button bar, Close included, out of the window** at 640 px high with Layered Waves. *Ran* on a trial merge | Its new `:min-height` in `tabbed_bank.clj` leaves nothing that can shrink. Let the settings above scroll smaller, or shrink the looks strip, before it lands |
| H3 | **The timeline browser doesn't show which category or item is selected.** *Ran* for the category, *Read* for the item | `css/timeline.clj:237` and `:244`: one class loses to `.button.quiet` and `.button`. Use the shared `on` class and delete both rules |

### Medium

| # | What you see | Cause and fix |
|---|---|---|
| M1 | With Automation Mode on, a track with effects shows "Def…" for its name, and its "+" button draws a dropdown arrow and no plus. The two buttons sit above the rest of the row. *Ran* | `timeline/header.clj:422-442`: a menu button squeezed into the 18 px mute style, in an h-box with no alignment. Use an icon button that opens the menu, centre it, and move folding to the lane's own row |
| M2 | Opening the Browser below about 1300 px squeezes the preview (348 to 154 px at 1000), and closing it doesn't give the space back until you leave the tab. *Ran* | `root.clj:90`: the grid's minimum width pushes the divider and nothing restores it. Put the divider back when the browser closes |
| M3 | Projectors with Check rig open at 1000x640: the status bar is pushed 18 px below the window. *Ran* | The check panel doesn't scroll. Cap its height and scroll it |
| M4 | The ∿ "modulate" button is a tiny dim squiggle, blue on blue when on. *Ran* | `modulator_param_control.clj:105`, `:356`, `:418`: a text glyph. Use an icon, as the toolbars do |
| M5 | Four kinds of arrow: the thin chevron, JavaFX's triangle, and text ▸ ▾ ▼ in the file browser, rekordbox and the preview. *Ran* | `file_browser.clj:47`, `rekordbox_import.clj:72`, `preview.clj:342`, `timeline/header.clj:438`: the chevron icon. `ui-tidy/fix` already does JavaFX's |
| M6 | Two browsers that look unrelated (D3) | `timeline/browser.clj:135`, `file_browser.clj:89` onto `.row.plain` |
| M7 | "Nothing playing" in the preview is off centre, and cut at both ends in a narrow pane. *Ran* | `preview.clj:99` guesses 8 px a letter. Centre it, and shrink or wrap it to fit |

### Low

- **L1. Words.** "Colour" in the timeline and "Color" everywhere else; "..." in nine buttons and "…" in most.
- **L2. Tiny text.** "1 selected" is 9 px, the ungroup mark and a vibe's roles are 8. The shared scale starts at 10.
- **L3. Faint text** (4.5:1 is the usual floor): blue on a selected row 3.8, muted grey on a row 4.2, group names 2.8 to 4.3, the preview's message 2.6.
- **L4. Automate** on a timeline effect is a full-size button in a compact header: make it compact.
- **L5. The grid-size dropdown** in the timeline toolbar has its arrow against the edge.
- **L6. Selecting a track** moves its name 2 px: the selected bar adds width.
- **L7. "Trigger:"** in the cue editor's bottom bar is smaller than "Target:" and "Reroute:".
- **L8. "Barrel ↔ Pincushion"** (Lens) and "This Project: save the show…" (browser) are cut at every size.
- **L9.** Dead CSS: `.tl-browser-bank-idle`.

## Phases

| Phase | What | Needs |
|---|---|---|
| **P1 Room** | H1, M2, M3; H2 fixed on `ui-tidy/fix`, which then lands (Shows table, folding headers, Speed) | – |
| **P2 Timeline** | H3, M1, L4 to L6, L9 | `ableton-timeline/qa1-qa3` lands first: same files |
| **P3 One look** | M4 to M7, L1 to L3, L7, L8 | D1 to D3 |

## Tests

- The busy scenes go into `laser-show.ui-gallery/scenes`, so every later check sees them (P1).
- NEW `laser-show.ui-test.controls-look-test/the-toolbar-keeps-its-words-when-things-go-wrong-test`: 1000 and 1200 px with E-STOP, errors and LOW FPS.
- NEW `…/closing-the-browser-gives-the-preview-its-room-back-test` and `…/the-cue-editors-footer-stays-in-the-window-test`.
- H3 joins the table in `a-lit-control-keeps-its-colour-under-the-pointer-test`.

## Out of scope

Moving controls between screens, the canvases' own colours, a light theme. Real displays, Windows and Linux fonts: `plans/2026-11-25-manual-checks.md`.
