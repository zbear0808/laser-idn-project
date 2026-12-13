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
4. **Format 1 colour mapping** (fix round, the integrator's ruling): the format 2 section is our own 256-entry palette, Appendix A's 64 colours at 1, 3/4, 1/2 and 1/4 brightness, rounded down, in that order (entry i's hue is Appendix A's i mod 64; §4.2.6 allows 256). Each point takes the nearest entry (squared RGB distance, lowest index on a tie) among those with no channel brighter than the point's; if none qualifies, the point is blanked. Why: the file plays on other software with none of our safety zone, so it must never be brighter than what the laser is sent. Appendix A alone holds only full-brightness hues, so the first build wrote 50 % red as full red. Tests: `format-1-never-brighter-test` (seeded, `ILDA_EXPORT_FUZZ_SEED`/`_SEEDS`), `palette-section-round-trips-test`, and the updated `appendix-a-palette-test` and `format-1-palette-test`. Red before the change: 10 failures and 6 errors in `ilda-export-test`. Green after, and GHOST's oracle re-encode is unchanged (Table 1's colours keep their own index).

## Review fix round (wave-1 reviews: `review/wave1-ilda-export.md`, `review/wave1-quality.md`)

| Commit | Subject |
|---|---|
| 360b3893 | fix(ilda): colours are written rounded down, as IDN sends them |
| f11df1f5 | fix(ilda): the export renders and writes a frame at a time |
| 4481843b | fix(ilda): the export leaves the live lasers' error status alone |
| 8744b107 | test: callers play cues through offline-render/cue-ticks; the wrapper goes |
| 6306a2d6 | refactor(rig): rig/enabled-order, the lasers that are on in rig order |
| e5065457 | fix(ilda): the dialog says format 1 has 256 colours; a Shows-row UI test |
| 98f9a155 | docs(backend): projector-frame's docstring wrapped (docstring only, `Safety-reviewed:` trailer) |
| (the commit with this note) | refactor: deslop the fix round; as built and §7.5 say what changed |

- **Memory (ilda 1):** `ilda/encode` is now `file-start` + a `frame-section` per frame + `file-end`. `offline-render/ilda-export!` steps show time and writes each frame's section (through `write!`) before rendering the next. `ilda-files/write-file!` buffers the pieces into a temporary file in the target folder and moves it over the path at the end, so a failure part way leaves the old file and no temporary one. Tests: `ilda-export-writes-each-frame-before-it-renders-the-next-test` (240 frames; section k arrives when k frames have been rendered, and `cue-ticks`'s map is never built), the bytes equal `encode`'s for both formats, and `write-file-is-whole-or-nothing-test`. Red first: no such var (`sent-frame`, `write-file!`).
- **Error status (ilda 2):** `output-errors/without-reports` binds `*reporting?*` false on the export's thread, so `report!`, `ok!` and `forget!` do nothing there. `multi_engine.clj` is unchanged, and a failing stage still gives the export a dark frame. The export's own stage failures are therefore not logged: a cost of the fix. Red first: 2 failures (the live key cleared; the export's failure recorded 30 times).
- **Format 5 rounds colours down (ilda 5):** `(long (* (t/clamp-unit c) 255))`, IDN's 8-bit conversion. The round trip (b/255 × 255) is exact for every byte. Red first: 6 failures. `limits-test`'s 0.5 now gives 127.
- **The rest:** the dialog says 256 colours. The Shows-row UI test is red with its id changed. The wait-for is added. The `contact-sheet/cue-ticks` wrapper and its self-comparing test are gone. `rig/enabled-order` replaces the copy in `rig_file.clj`. The `.ild` write and its error sentence moved to `state/ilda_files.clj` (`file-name` is the one copy). `:length` is now `:beats`. Parameters no longer shadow `key`, `format` or `input-values`. `cue-ticks` refuses beats that aren't finite, with a sentence. The dialog's default format comes from `ilda/export-formats`.
- **Not done (as asked):** quality 3, the copy of the clock's tick in `offline_render.clj`, is deferred: `services/show_clock.clj` belongs to another lane. `ilda/encode` is now reached only from tests (the oracle pin and the reference the streamed bytes are checked against); it stays as that reference.
- **Tests at the end of the round:** ilda-export, ilda-oracle, ilda, offline-render, ilda-handlers, multi-engine, output-errors, contact-sheet, rig-shows, takes-pin, rig, rig-file, comments and docs: 207 tests, 0 failures. UI: `ilda-export-test` (2 tests), `dialogs-test` (7 tests), 0 failures. kondo (src, test, scripts) clean; reflection check passed with the baseline unchanged.

## What's left

- Manual check (needs another app): an exported `.ild` (formats 5 and 1) opens in LaserOS, LaserShowGen or Pangolin and plays the same.
- The integrator's full suites on the merged tree.

## Requests for other lanes and the integrator

- `plans/2026-11-25-manual-checks.md`, add: "**P1 .ild export:** export a cue as format 5 and as format 1 (grid cell → Export .ild…), open both in LaserOS, LaserShowGen or Pangolin, and check they play as the laser drew them (shape, colours, 30 fps)."
- AGENTS.md directory table, the `services/` row: "`show_clock.clj` (the 60 Hz thread that owns show time), `frame_service.clj` (renders cues into frames, and the preview's data), `offline_render.clj` (a cue played away from the clock: the .ild export and the contact sheet)".
- `.clj-kondo/config.edn` device-io: `p1-feedback` adds `services.feedback` to the same regex. The second to merge keeps both.

## Questions for the owner

- None open. The format 1 brightness question was settled by the integrator's fix round (deviation 4 under "Where the spec is silent").
