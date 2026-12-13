# As built: `p1-ilda-export` (P1 S8, S9, S10)

Branch `protocols/p1-ilda-export`, based on `protocols/plan` 89d2dd63. Plan: `01-phase-p1-midi-osc-ilda.md` §7.5, §8, §10. Owner's answers used: Q-PR-1-e ★ A (the laser's frames as it is sent them), Q-PR-1-f ★ A (format 5 by default, format 1 with a format 2 palette as an option).

## Specification

ILDA Image Data Transfer Format, **Revision 011, November 16, 2014** (ILDA Technical Committee): `docs/ILDA_IDTF14_rev011.pdf` in the repo (SHA-256 `402b8295…5617`), read through its transcription `docs/ILDA_IDTF14_rev011.md`. Nothing downloaded; nothing new committed under `specs/`.

Every SHALL a writer is subject to has a test in `laser-show.animation.ilda-export-test`, named after its clause: §2.3 big-endian (`idtf-2-3-big-endian-test`), §3.1 end-of-file header, §4.2.2 reserved bytes 0, §4.2.4 name, §4.2.5 company, §4.2.6 palette records 2–256 and frame records 1–65535 (`limits-test`), §4.2.7–4.2.8 numbers and totals (palette total 0), §4.2.9 projector 0 (a SHOULD, followed), §5.2.4 last-point and blanking bits, bits 0–5 zero (`idtf-5-2-4-status-code-test`). Appendix A's Table 1 is a test: `appendix-a-palette-test` reads the table out of the transcription and compares the palette section's bytes with it. §3.3's SHOULDs (write true colour; be able to write an indexed format) are followed. No SHOULD is left unfollowed, so there's no contract-doc entry.

## Commits

| Commit | Subject |
|---|---|
| cc0ccf02 | test(ilda): pin .ild export on the outside files (S8; red: no `ilda/encode`) |
| ce57bbf5 | feat(ilda): ilda/encode writes .ild formats 5 and 1 (S8) |
| bf62d2b7 | refactor(services): offline-render plays a cue away from the clock; projector-frame public (S9, `Safety-reviewed:` trailer) |
| 411b72f4 | feat(ilda): Export .ild from a cell's or a show's menu (S10) |
| 396afd20 | refactor: deslop protocols/p1-ilda-export |

## Tests run (focused, mac-arm)

- Red first: `ilda-export-test` (`No such var: ilda/encode`); `offline-render-test` and `ilda-handlers-test` before S10's src (`No such var: offline-render/sent-frames`, `Unable to resolve var: events/effect-ilda-write`); `ui-test.ilda-export-test` without the menu item (`No item {:id "export-ild-menu-item"}`).
- Green at 396afd20: `ilda-export-test`, `ilda-oracle-test`, `ilda-test`, `offline-render-test`, `ilda-handlers-test`, `contact-sheet-test`, `comments-test`: 73 tests, 2,282 assertions, 0 failures. Earlier on the branch, also green: `rig-shows-test`, `takes-pin-test`, `multi-engine-test`, `document-paths-test`, `history-test`, `show-lock-test`, `docs-test`, `grid-tab-test`, `views.dialogs.registry-test`.
- UI headless: `ui-test.ilda-export-test` and `ui-test.dialogs-test` (8 tests, 0 failures); earlier `grid-test`, `shows-tab-test` (30 tests, 0 failures).
- kondo `src test scripts` and `dev` at `--fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection`: passed, the baseline unchanged.
- Not run (the integrator's): the full unit and UI suites, sweeps, `^:timing`.

## Contact sheets (S9)

Before the move and after it, from the fixture shows (`rig-shows/open-show`), into `debug-output/` (gitignored): `s9-item-zones-before.png` / `s9-item-zones-after.png` (cell [0 0], stages render, calibrated and sent) and `s9-destination-before.png` / `s9-destination-after.png` (cell [0 0]). Each pair is byte-identical (SHA-256 `a09fae9f…7ff6` and `116fc255…be1b`). That's expected: the move doesn't change what's drawn.

## What was built

- `ilda/encode [frames {:format :name}]`: bytes, as §7.5 has them. A frame with no points, more than 65,535 points or a point that isn't five finite numbers is refused with a sentence, as are more than 65,535 frames or a format other than 5 or 1. Nothing is cut or fixed up; sanitizing is the caller's job. `ilda/too-many-frames` and `ilda/export-formats` are shared with the export.
- `services.offline-render`: the contact sheet's `cue-ticks` moved here with `input-values` passed in. Also `input-values` (one read of the store), `sent-frames` (`projector-frame`, then `sanitize-frame` cut to 65,535), `frame-beats` and `ilda-export`. `multi-engine/projector-frame` is public, with a docstring, and computes exactly what it did before.
- `:ilda/export` → dialog → `:ilda/export-save` (Save chooser) → `:ilda/export-chosen` → the `:ilda/write` effect (effects pool) → `:ilda/exported` notice. Menu items: `#export-ild-menu-item` (grid cell), `shows-row-<id>-export-ild` (Shows row). Dialog ids: `#ilda-export-dialog`, `-laser`, `-format`, `-beats`, `-save`, `-cancel`.

## Deviations, and why

- **The oracle re-encode isn't byte for byte on laser-dac's status byte.** `laser-dac-test.ild` never sets the last-point or blanking bit (it has 2,964 dark records with no blanking bit, and no last-point bit in any of its 57 frames). §5.2.4 makes us write both. So the test compares x, y and colours byte for byte, and checks that the status byte is what §5.2.4 asks for. GHOST.ild (format 0 written back as format 1) matches byte for byte on x, y, status and colour index.
- `encode` takes no `:company`: the company is always `"LaserSho"` (§7.5).
- `contact-sheet/cue-ticks` stays as a three-argument wrapper that reads the store, because `rig-shows-test` and `takes-pin-test` call it.
- The dialog keeps the lasers (ids) and the title it was opened with: a view can't require the handler namespace that owns the rule. `:ilda/export-set` and `:ilda/export-chosen` check the laser again against the current state.
- Files outside the lane's list that S10 needed: the menu items in `views/components/grid_cell.clj` and `show_table.clj` (plan §4 names them); and one entry each in `views/root.clj` (dialog registry), `state/domains.clj` (dialog defaults), `events/core.clj` (the `:ilda/write` effect) and `.clj-kondo/config.edn` (`services.offline-render` joins `device-io`). I also added the new dialog to the list in `ui_test/dialogs_test.clj`, whose own test requires that every registered dialog is listed.
- An export lasts 0.25 to 4,096 beats (a UI range). Anything past 65,535 frames is refused before rendering.

## Where the spec is silent (conservative reading taken)

1. **End-of-file header fields** (§3.1 sets only the format and records = 0): we write frame number 0, total frames n, and the same name and company. This is what GHOST.ild's end header does.
2. **A tick that draws nothing** (nothing is playing, a stage failed dark, or the laser is off): §4.2.6 gives a frame at least one record, so it becomes one blanked point at (0, 0). The result is dark.
3. **Name characters:** the spec says "eight ASCII characters". Only printable ASCII (0x20–0x7E) is kept, so "Café" is written as "Caf".
4. **Format 1 colour mapping:** each colour goes to its nearest Appendix A entry (squared RGB distance, lowest index on a tie), as Q-PR-1-f ★ A says, and an all-zero colour is blanked. Appendix A holds only full-brightness hues and white, so a dim colour comes out at full brightness (50 % red is written as full red). See the questions.

## What's left

- Manual check (needs another app): an exported `.ild` (formats 5 and 1) opens in LaserOS, LaserShowGen or Pangolin and plays the same.
- The integrator's full suites on the merged tree.

## Requests for other lanes and the integrator

- `plans/2026-11-25-manual-checks.md`, add: "**P1 .ild export:** export a cue as format 5 and as format 1 (grid cell → Export .ild…), open both in LaserOS, LaserShowGen or Pangolin, and check they play as the laser drew them (shape, colours, 30 fps)."
- AGENTS.md directory table, the `services/` row: "`show_clock.clj` (the 60 Hz thread that owns show time), `frame_service.clj` (renders cues into frames, and the preview's data), `offline_render.clj` (a cue played away from the clock: the .ild export and the contact sheet)".
- `.clj-kondo/config.edn` device-io: `p1-feedback` adds `services.feedback` to the same regex. The second to merge keeps both.

## Questions for the owner

- Format 1 makes dim colours full brightness: the exported file is brighter than what the laser is sent. Keep the nearest-colour mapping (Q-PR-1-f ★ A as answered), or write a palette of our own in the format 2 section (for example Appendix A's hues at four brightness levels, 256 entries, still within §4.2.6)?
