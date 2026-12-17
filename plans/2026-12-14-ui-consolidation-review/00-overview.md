# UI consolidation review: overview

**Status:** Review (2026-12-14): Phase 1 landed (`29751464`, `e0a08126`); Phase 2 and § 5's decisions open   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-07-consolidation-review/01-views.md` (F10, F11, F13, F15 still open), `plans/2026-12-12-halve-review/02-views-css.md` (Q02-2, Q02-11 unanswered), `plans/2026-12-12-simple-ux-review/00-overview.md` (U1, U5, U6, S4 still open)

## Start here

- **The ask.** Consolidate the UI code, reuse more components, simplify some of the UI and remove some components. The UI is about 28.3k src lines: views 23.6k, css 2.8k, subs 1.9k.
- **The method.** Seven read-only reviewers each took one perspective (brief: `brief.md`; reports `01`…`07`). Three verifiers re-checked the 8 High findings (`verify-a`…`verify-c`). 07 worked from a fresh headless UI gallery (40 screens, `debug-output/ui-gallery/`, not committed).
- **The honest size.** Most of the big consolidation is already done.
  - All eight canvases use `ci/interactive-canvas`.
  - The grid cells share `generic-grid-cell`, and the banks share `tabbed-bank`.
  - The learn menus share `learn-menu-items`.
  - The clocks and the sync buttons are shared too.
- **The savings.** What's left with **no change a user sees** is about **1,100–1,200 src lines (~4 % of the UI)**, spread over ~90 small findings. **Removing surfaces** (owner decisions) frees about **1,000 more**, or about **2,000** if halve Q02-2 also cuts the drawn editors.
- **The real wins aren't the line counts.** They are:
  - **Six bugs**, found by reading (§ 3, Phase 1).
  - **Six missing shared components.** Each is copied three to ten times, and the copies have drifted in colour, Esc/Enter handling and wording.
  - **One duplicated surface:** Zone Groups versus the Projectors strip's group matrix.
- **Next is** Phase 2 (§ 4), which needs no answers, and your answers in § 5. Phase 1 is on master (`29751464`, `e0a08126`).

## 1. Perspective reports

| # | Perspective | File | Findings | Verified saving, no UX change | High: verdict |
|---|---|---|---:|---:|---|
| 01 | Settings & forms | `01-settings-forms.md` | 11 | ~175 (+45 S-9) | S-2 **confirmed**, overstated (9–12, not 15); S-3 **confirmed**, overstated (40–42 net, not 50) |
| 02 | Lists, banks, grids | `02-lists-banks-grids.md` | 12 | ~150 (+40 if L-9's live drag check passes) | none |
| 03 | Param & visual editors | `03-param-editors.md` | 12 | ~205 (+85 P-8/P-10 if O-1 keeps the drawn editors) | none |
| 04 | Timeline & Shows | `04-timeline-shows.md` | 14 | ~150 | none |
| 05 | Tabs, dialogs, chrome | `05-tabs-dialogs-chrome.md` | 14 | ~215 | C-1 **confirmed**, overstated (80–95, not 100); C-6 **confirmed** (~100; same decision as U-1) |
| 06 | CSS & subs | `06-css-subs.md` | 13 | ~250, and ~45 colour literals off the baseline | Y-2 **confirmed** bug, downgraded to Med (cosmetic); Y-3 **confirmed**, overstated (24 classes, not 50; Med) |
| 07 | UX: what to remove | `07-ux-remove.md` | 13 | 0 (all owner decisions) | U-1 **confirmed** (~420); U-4 **confirmed**, understated (~85, not 70) |

No High finding was refuted. Five were overstated, and the verifiers added missed tests and behaviour changes (see each `verify-*.md`). Overlaps are counted once: S-3 with C-3, L-7 with C-4, T-1 with Y-1, and S-10, L-4 and T-4 together.

## 2. Cross-cutting themes: one shared piece each

| Theme | Findings | The one fix | Saves |
|---|---|---|---|
| **Three rename fields**, one of them broken (no focus, no commit on blur) | 01 S-10, 02 L-4, 04 T-4, 12-07 F15 | `inline-edit/rename-field`, with `:commit!` and `:cancel!` as top-level fns that read their address from the node | ~45, plus a bug fix |
| **Dialog bodies and buttons**: 24 hand-made button maps, Close green in 5 dialogs and grey in 1, Esc missing in 2 | 05 C-1, C-2, C-3; 03 P-11; 04 T-11; simple-ux S4 | `dialogs/common`: `question-body`, an editor-window body, and `dialog-button` with roles `:ok :primary :cancel :close :danger` that own the colour rule | ~120 |
| **Form rows, hints, group headings, status lines** copied across the settings cards and dialogs | 01 S-3, S-4, S-5, S-7, S-8; 03 P-3's label rows | A new `views/components/form.clj` (`row`, `hint`, `int-field`, `combo`, `midi-input-combo`), plus `settings-card/group` and `status-dot/status-line` | ~150 |
| **Turning things on, six ways**, two of which build their event from a stale value | 01 S-2, 07 U-7, U-8, simple-ux S4 | `settings-card/card` gets a `:switch` prop in the header (with `:disable`). Link and OSC buttons join it if Q-S1 says yes | ~12, plus ~90 with U-7 |
| **Icon buttons and chips** | 04 T-1, T-2 (12-07 F10); 06 Y-1 | One public `icon-button` and one `chip`/`timecode-chip`, and the `.shows-tc-chip*` CSS copy goes | ~60 |
| **Group membership edited in three places** | 05 C-4, C-5, C-6; 02 L-7; 07 U-1, U-2, U-9, U-11; 06 Y-7 | Owner decision Q-U1: Zone Groups folds into the Projectors matrix | ~420 (U-1), +~140 (U-2, U-9) |
| **Learning in two places** | 02 L-1, Q-L1; 07 U-4; simple-ux U5 | Learn on Perform only. The meters get `learn-menu-items` (it needs a `:capture` arg), and `vibe_controls.clj` goes | ~85, plus ~30 for L-1's pad merge |
| **Colours typed by hand**: hex in views, inline style strings, and text classes that copy a typography role | 01 S-7; 04 T-6; 05 C-11; 06 Y-3…Y-6; 03 P-2 | Theme keys for the dark panel palette, typography roles instead of feature-prefixed classes, and classes instead of `(str …)` styles. Compare gallery before and after | ~200 CSS/view, ~45+ literals |
| **Pure code in view namespaces** | 03 P-7 (zone-pattern words); 02 L-3 (reaction roles); 06 Y-8 (a sub in `trigger_bank`); 04 T-8 | Move them to `routing/`, `vibes/reactions.clj` and `subs/input.clj` | small; it fixes the dependency direction |

## 3. Bugs found (Phase 1, no decisions needed)

1. **T-4** (04): renaming a timeline track or take gives the field no focus and doesn't commit on blur. The tests pass only because the test helper focuses the field itself. Fixed by the shared rename field.
2. **T-5** (04): the Play, Stop and To-start tooltips say "Following MIDI timecode" when the source is LTC or Art-Net (`timeline/toolbar.clj:264`).
3. **P-6** (03): `param-ref-list` and `param-ref` send whole lists computed at render time, which is the stale-value rule's case. Send ops instead, as the reroute table already does.
4. **S-2** (01): the gamepad and keyboard enable boxes pick their event from the value at render time, so two quick clicks can go wrong.
5. **Y-2** (06): `css/list.clj` writes the drop rules twice. A depth-0 group's drop-into and drop-after border shows `#4A7B9D` instead of the drop blue, because of rule order (confirmed by generating the CSS).
6. **C-1 / C-14** (05): Esc doesn't cancel Add Projector or New Zone Group, and the zone group editor's Save carries the typed values in the event.

## 4. Ranked work, by phase

**Phase 0: safety net (S).**
- A failing test for T-4 that doesn't focus the field by hand.
- A stale-ops test for P-6.
- A UI gallery baseline, to compare against after Phase 3's CSS.

**Phase 1: bug fixes (S).** The six bugs in § 3, plus T-6's three fallback colours (04, 06).

**Phase 2: the shared components, then their callers (M).** One lane per row. Each lane owns its new namespace and the callers listed.
1. `form.clj`, `settings-card/group`, `:switch` and `status-line`: 01 S-1…S-8, 05 C-3. Owner question Q-S1 only widens it.
2. `dialogs/common` bodies and `dialog-button`: 05 C-1, C-2, C-12; 03 P-11; 04 T-11.
   - Keep `hazard-ok` as `:primary`, not the default button. Making it the default would let Enter dismiss the laser-safety notice, which needs your yes.
3. `rename-field`: 02 L-4, 01 S-10, 04 T-4. Since ui-bugs, `timeline/header.clj` has its own copy of the rule (`rename-field`, `rename-blur!`, `rename-cancel!`): replace it too.
4. `icon-button` and `chip`: 04 T-1, T-2; 06 Y-1.
5. In-file cleanups with no new component:
   - parameter controls: 03 P-1…P-4;
   - lists and pads: 02 L-1, L-2, L-3, L-5, L-8, L-10;
   - timeline header and drops: 04 T-3, T-7, T-8, T-10, T-12;
   - chrome: 05 C-4, C-5, C-7, C-8, C-9, C-10.
6. Subs: 06 Y-7 (`rig-world`, `rig-inputs`, `rig-positions`), Y-8 and Y-13. Run `whole_map_reads_test` and `child_context_retention_test` after.

**Phase 3: CSS and colours (M).** 06 Y-3…Y-6, Y-9, Y-11; 05 C-11; 03 P-2's literals.
- Diff each module's generated CSS, because cljfx writes maps of more than 8 rules in hash order.
- Compare the gallery before and after.
- Lower the colour baseline in the same commit.

**Phase 4: removals (L, only after § 5's answers).** U-1, then U-2, U-3 and U-9; U-4 with L-1; U-5; U-7; U-6; T-14; and O-1 if the drawn editors go.

**Dependencies.**
- The rename field (Phase 2.3) comes before T-4's fix lands for good. Phase 1 can patch T-4 in place, or simply wait for 2.3.
- U-1 deletes about 64 lines of `subs/routing.clj`, so do Y-7 after U-1's answer.
- If O-1 cuts the drawn editors, P-8, P-9, P-10 and T-9 drop out.
- Phase 2.2 should come before Phase 3, so the button classes are settled first.

## 5. Decisions for the owner

A ★ marks the reviewers' recommendation. Reply "all ★" or name the ids you'd change. Each question lives in the report named, which gives its options in full.

| Id | Question | ★ | Saves |
|---|---|---|---|
| **Q-U1** (= C-6, simple-ux U1) | Remove the Zone Groups tab and fold it into the Projectors group matrix (default target moves to the header, a row menu for your own groups, explanations become tooltips)? | Remove | ~420 src, plus a 158-line test file, with 16 tests retargeted |
| Q-U6 | Virtual projectors: nothing can make one. Drop their membership UI with the tab? | Drop the UI, keep the data | in Q-U1 |
| Q-U2 / Q-U3 | Laser panel: drop the three boxes that repeat matrix rows; replace the split pane with one scrolling page? | Yes, both | ~95 |
| Q-U9 | New zone group inline (a named row, a colour menu), with no dialog? | Inline, after Q-U1 | ~100 |
| **Q-U4** (= Q-L1, simple-ux U5) | Learn the five controls and two faders on Perform only? | Yes | ~85 |
| Q-L2 | One learn prompt: "Right-click to learn"? | Yes | in L-1 |
| **Q-U5** (= simple-ux U6) | Fold the Step Grid window into the Zone Pattern window? | Yes | ~150, with `step_grid_test` rewritten |
| **Q-U7** / Q-S1 | One "Sync with Ableton Link" switch; Link and OSC turn on with the card's header switch like the others? | Yes | ~90 |
| Q-U8 | Drop the right-click Target menus where a field already sets the target? | Yes | ~39 |
| Q-U10 | Move the toolbar's global Trigger override into the Transport menu? | Yes | ~0 lines, a calmer toolbar |
| **Q-C1** | Button colours: green only for a dialog's main action, grey for Close, Cancel and Not now, red for destructive answers? | Yes | in C-1 |
| **O-1** (= halve Q02-2) | Keep the drawn editors (dial, hue strips, scale box) next to their sliders? | No ★; the reviewers split | ~1,070 if cut |
| O-2, O-3 | Hue-shift's modulator settings above the strip as elsewhere; drop "PARAMETERS" from the empty chain editor? | Yes, both | ~34 |
| T-13 (= halve Q02-11) | Keep the toolbar's own overflow menu? | Keep | (~270 if replaced) |
| T-14 | Keep only the header's "+" for adding a track? | Yes | ~8 |
| Y-10 | One look (blue on-colour) for the seven pill toggles? | Yes | ~35 |
| Y-12, Q-S2, Q-S3, Q-S4, Q-S5 | Small consistency choices: one duration format; Link's latency as a commit field; one latency sign wording; IDN Add shows Host and Port only; drop the Settings tab's own title | Yes to each | small |
