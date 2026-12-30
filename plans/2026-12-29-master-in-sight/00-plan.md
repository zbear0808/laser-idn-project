# The Master's fade in sight, and a preview that says why it's black

**Status:** In progress (P1 ad9996c11, P2 10c40d88c, P3 f01eff230)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #4

**The owner decided (2026-12-29):** D1 is ★ yes.

Tier 1: editor rows and preview words only. No saved field, event or light changes. **Next is** the merge, then walks E2 and L1 again: P1 to P3 are built on `timeline-walk-fixes/black`.

**Repro (walks E2, L1).** Open First Light, paste bars 17-24 at bar 65, play. Clips run, the preview is black. The cause is the show's Master Intensity curve, `[[0 1] [240 1] [256 0]]` in `resources/default-show/content.edn`, which holds 0 after its last point.
**Why nobody sees it (read, not run)**
- `with-track-automation-rows` (`timeline/layout.clj:403`) adds the Master's lane only in Automation Mode, under all tracks. The Master has no header, so it has no dot either.
- At 0 the points are still there, coloured black. `redraw-cell!` (`views/components/preview.clj:132`) only checks that points exist, so the Master pane draws black without a word, and its accessible text says "Laser preview".

**P1. The Master lane stays in the editor.** Files: `timeline/layout.clj` and tests.
- With Automation Mode off, a Master curve that has points still gets its lane as the last row, 44 px (`:track-h`) instead of 96. First Light's then fits under its six tracks in the walk's window. Press A and it is 96 px, as now.
- It's the same `:envelope` row, so drawing, header, editing and hiding (−) already work. Hidden stays hidden. A lane without points shows only in Automation Mode, as now.
- Cost: a drop on this row does nothing (`nothing-lands-on-an-envelope-row-test`), so making a new track by dropping below the tracks means dropping below the Master.

**P2. The preview says "Master is at 0 %".** File: `views/components/preview.clj` and tests. The snapshot already has the played value for each cue: `(:automation cue)` in `:cues` (`services/show_clock.clj:48`, absent once overridden by hand).

| Pane's points | A playing show's `:slider-1` | Pane says |
|---|---|---|
| none, or some lit | any | as now: "Nothing playing", "Nothing aimed at Left", or the picture |
| all black | below 0.005, for 500 ms or more | "Master is at 0 %" |
| all black | below 0.005, for less | black, as now, so a strobe drawn on the Master doesn't flash words |
| all black | higher, or none | black, as now: another cause, so no guess |

- `empty-message` (`:123`) gets the new case; `redraw-cell!` keeps when the dark began in the canvas's properties, beside `::drawn`. It looks for a lit point only while a Master is at 0. The accessible text says the same words.

**P3. Clips past the show's end say they won't play** (added by the integrator; L1 met it and no other plan has it). Move clips beyond a typed Length and they never play, with only darker shading to say so. While any clip starts or runs past the end marker, write "Past the end: doesn't play" in that shading. The fix is one click away already: **Auto** beside Length ends the show at the last clip (`timeline/inspector.clj:376`). Files: the editor's canvas drawing, and one test that the words show only when a clip crosses the end. Find the drawing's `file:line` before building.

**Tests**
- P1: `layout-test/inline-track-and-master-automation-rows-test` gets mode-off rows (points: last, 44 px; hidden or no points: none). `shown-lanes-are-the-rows-lanes-test` expects the Master lane with the mode off. `open-master-show!` (`ui_test/timeline_automation_test.clj:528`) must wait for the 96 px row: its lane now exists before the mode turns on.
- P2: `preview-test/empty-message-test` gets the table's rows. **NEW** `ui-test.preview-test/a-master-at-zero-says-so-test`: a show with its Master at 0 plays, and pane 0 says so. It fails if the redraw stops reading the curve.
- After both, walk E2 and L1 again (`.agents/skills/ui-walk/jobs/timeline/`). Inputs wasted on the Master: E2 from 14 to 3 or fewer, L1 from 6 to 2 or fewer, by the agents' own count.

**Out of scope:** a preview inside the editor (`2026-12-29-editor-preview`, which can reuse `redraw-cell!`); E-STOP and BLACKOUT in the editor (`2026-12-29-escape-blackout`); moving the fade along with everything else (Ctrl+I does it: `2026-12-29-time-commands-menu`); the live Intensity fader at 0; a Master row pinned while the tracks scroll.

**D1. Can you edit the Master's fade without Automation Mode?** Blocks P1.
- ★ Yes, as clips' open curves already allow. You see the fade and drag it. A stray click on the line adds a point but changes no light; a stray drag does, and undo takes it back.
- No, look only, as in Ableton, where you press A first. Safer from stray drags, one more step, and more code.

## As built (2026-12-29, branch `timeline-walk-fixes/black`)

| Phase | Commit | Red first |
|---|---|---|
| P1 | ad9996c11 | `layout-test`: no Master row with the mode off (2 failures) |
| P2 | 10c40d88c | `a-master-at-zero-says-so-test` timed out waiting for the pane's text |
| P3 | f01eff230 | `a-clip-past-the-end-test` with `clip-past-end?` always false (2 failures); before it, no code said this |
| Deslop | 8d44f0086 | a docstring and a coercion, no change in behaviour |

**The causes held.** At a Master of 0 the points are there and black, and the pane said "Laser preview". First Light's Master row fits under its six tracks in a 1280 × 800 editor: seen in a headless screenshot, not kept.

**What differed**
- P1: Morph's curve keeps its lane too, when it has points. The plan says "a Master curve", and it is the same row.
- P2: "all black" means every colour below 0.005, not 1e-6. A Master at 0.004 leaves colours of 0.004, which nobody can see, and the words would never have come.
- P2: the pure check is its own fn, `master-dark?`, with its own table (`master-dark-test`); `empty-message` has the 500 ms and the words.
- P2: with two shows playing, one at 0 % is enough for the words, even if the other is black for its own reason. The table says "a playing show's".
- P3: the words are in a dark box under the last row, at the bottom of the lanes when the rows go past it. Where the shading is narrower than the words (177 px), the box starts left of the end marker, so they can be read whole.
- P3: take lanes' own items don't count, only what the main lanes play. The words' place was looked at in screenshots with the end at beats 160 and 250; no test checks the drawing.
- `draw-readout!` and P3 share a new `draw-label!` in `timeline/draw.clj`.

**Tests, all green:** unit `timeline.layout-test`, `views.components.preview-test`, `timeline-editor-test`, `events.timeline-handlers-test`, the timeline's `canvas-input-test`, `gesture-test`, `recording-test` and `draw-test`, `services.open-sweep-test`, `comments-test`, `or-defaults-test`; headless UI `timeline-automation-test`, `timeline-record-test`, `preview-test`; kondo on `src test`; the reflection check. The record and handler tests ran after P1, before P2 and P3.

**Left:** the full suites on the merged tree, and walks E2 and L1 again (the integrator's, after the wave).
