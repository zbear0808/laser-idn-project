# UX tour screenshots (2026-12-03, master at 426648c2)

Captured headless (`-Dglass.platform=headless`) from `laser-show.app/start-test!` with plorer. Nothing reached the network: the three "lasers" stream to loopback fake DACs (`laser-show.idn.fake-dac`). The scripts that made them are in `scripts/`, run in order (00 → 08) through `.agents/skills/app-repl/nrepl_eval.clj` after loading `.agents/skills/plorer/helpers.clj`.

Headless JavaFX grows a window's scene but never shrinks it, so a shot taken after a tall capture keeps the tall size (noted per file below), and the 1280 × 800 set comes from a remounted window.

## first-run/ — a brand-new install, at the app's default window size, 1200 × 800

The starter state only: row A holds the eight starter shapes, the Effects grid has the Master cell (D1, intensity on fader 1), and the Vibes tab has the two starter vibes, Shapes and Lines. No projectors, no shows, nothing streaming.

| File | What it shows |
|---|---|
| `grid.png` | Grid tab; the Preview Grid on the right shows four "No Preview" panes (Master, Left, Right, Center) |
| `vibes.png`, `perform.png` | Vibes and Perform with the two starter vibes (Shapes, Lines) and no lasers |
| `shows.png` | Shows tab, empty library |
| `effects.png` | Effects grid with only Master |
| `projectors.png` | Projectors with no lasers: Scan, Add Manual…, the empty rig strip with its group legend |
| `zones.png` | Zone Groups tab with no lasers |
| `settings.png` | Settings, top of the page only (see populated/settings-full.png for all of it) |
| `menu-file.png`, `menu-edit.png`, `menu-transport.png`, `menu-view.png`, `menu-help.png` | Each menu bar menu, opened |

## populated/ — a set-up project, 1440 × 900

Three lasers added by hand, named **Stage Left**, **Truss Center**, **Stage Right**, all streaming (toolbar: "Streaming to 3 of 3"). Demo cues in rows B and C: B1 Rainbow ring, B2 Spin star, B3 Pulse square, B4 Comet spiral, B5 Fan sweep, B6 Wave colours, C1 Left / Right (two presets targeted Left and Right), C2 Odd / Even, C3 Double star. B2 and C1 are playing. Vibes made with **One per grid row** (Shapes, Lines are the starter's; Row A, Row B, Row C). The preview panes show Master and each laser.

| File | What it shows |
|---|---|
| `grid.png` | Grid with two cues playing, status bar with "Playing:" and frame timings |
| `vibes.png` | Vibes tab, one vibe selected |
| `perform.png`, `perform-hit-held.png` | Perform, idle and with HIT held |
| `shows.png` | Shows tab before any show exists |
| `shows-with-two.png` | Shows tab with two shows made by **New Show from Cue** (captured 1440 × 2600 because of a headless resize quirk; only the top matters) |
| `effects.png` | Effects tab |
| `projectors.png`, `projectors-selected.png` | Projectors: the rig strip of three cards; then Stage Left selected, its inspector below |
| `zones.png`, `zones-left.png` | Zone Groups tab; then the automatic Left group selected |
| `settings-full.png` | All of Settings in one tall capture (1440 × 2600): Ableton Link, CDJ network, MIDI, OSC, Keyboard, Add-ons |
| `after-opening-other-rig-project.png` | The main window right after File → Open of `friday.zip`, a project made on another rig (2 lasers, "Laser L" and "Laser R"), with the rig report window open over it (1440 × 2600 capture) |

## small-1280x800/ — the same populated project at 1280 × 800 (a common laptop size)

`grid.png`, `vibes.png`, `perform.png`, `shows.png`, `effects.png`, `projectors.png`, `projectors-selected.png`, `zones.png`. Compare with populated/ for labels that get cut ("…") or controls that squeeze.

## dialogs/ — each window, from the populated project

| File | Opened by | Notes |
|---|---|---|
| `cue-chain-editor.png` | Edit Cue… on C1 (Left / Right: two presets with targets) | sized 1300 × 860 |
| `cue-chain-editor-effects.png` | Edit Cue… on B4 (Comet spiral: a preset with two item effects) | 1300 × 860 |
| `trigger-editor.png` | Configure Triggers… on C1 | natural size |
| `effect-chain-editor-master.png` | Edit Effect Chain… on the Master cell (D1) | 1200 × 860 |
| `effect-chain-editor-zone-chase.png` | Effects tab, empty cell → New zone pattern → Chase (the editor it opens) | 1200 × 860 |
| `zone-pattern-editor.png` | The zone pattern window of cue A1, which holds a Steps pattern | natural size |
| `step-grid-editor.png` | The step grid window of that pattern | natural size |
| `add-projector-manual.png` | Projectors → Add Manual… | natural size |
| `zone-group-editor-new.png` | Zone Groups → + (new group) | natural size |
| `rekordbox-import.png` | File → Import from rekordbox… (before choosing a source) | natural size |
| `about.png` | Help → About | |
| `unsaved-confirm.png` | File → New Project with unsaved changes | |
| `rig-report-on-open.png` | File → Open of friday.zip (made on 2 other lasers; 1 cue pinned to "Laser L") | |
| `timeline-editor.png` | New Show from Cue on C1 | 1440 × 860 |

## menus/ — right-click menus

| File | What |
|---|---|
| `grid-cell-filled.png` | Right-click on a cue cell (C1) |
| `grid-cell-empty.png` | Right-click on an empty cue cell (G4) |
| `effect-cell-filled.png` | Right-click on the Master effect cell |
| `effect-cell-empty.png` | Right-click on an empty effect cell (submenus not expanded) |

## extra/ — states added after the first tour, 1280 × 800 unless noted

The populated project again, on a fresh window at 1280 × 800, with a fourth laser added.

| File | What it shows |
|---|---|
| `preview-pane-target-picker-inline.png` | Grid tab after opening pane 2's target picker (`:preview/open-zone-selector`); the picker draws inside the pane, not as a popup |
| `grid-learn-in-progress.png` | Learn Trigger… started on B3 (Pulse square): the cell's orange border and LEARN badge |
| `grid-cell-menu-while-learning.png` | B3's right-click menu during that learn (Cancel Learning Trigger) |
| `projectors-laser-error.png` | A fourth laser, **Balcony**, added by hand with host `balcony-laser.invalid`, which doesn't resolve. Its card and the toolbar while streaming: "Streaming to 3 of 4 · 1 error". Its status in app state is `{:state :error, :error "java.net.UnknownHostException: balcony-laser.invalid"}` |
| `grid-with-one-laser-erroring.png` | The Grid tab at the same moment: what an operator on the Grid sees of that error |
| `open-broken-project.png` | Right after File → Open of a file that isn't a zip: the status bar's notice ("Could not open ux-tour-broken.zip", level :error) cut to "Could no…" at the bottom left |
| `rekordbox-import-friday-playlist.png` | File → Import from rekordbox… after reading `test-resources/rekordbox/collection.xml` and picking the Friday playlist (3 tracks, all New) |
| `settings-full-with-osc-defaults-and-cdjs.png` | All of Settings (1280 × 2600): OSC after **Load Defaults** (36 mappings), and the CDJ table with two simulated decks (a CDJ-3000 playing "Strobe" as master, a CDJ-2000NXS2) |
| `projectors-selected-full-inspector.png` | Projectors with Stage Left selected, tall enough (1280 × 2600) to show the whole inspector, safety zone included |
| `vibes-full.png` | The Vibes tab, tall (1280 × 2600) |

In the shots taken after `grid-learn-in-progress.png` (the error, broken-project and tall ones), B3 still shows LEARN: that learn was left running. It isn't part of those states.

## Not captured

Context submenus (New tap reaction ▸, New zone pattern ▸), tooltips, drag and drop, MIDI with devices, a failed scan, Fullscreen, the Help → Documentation target, keyboard focus, and Perform with a non-blue vibe. Each report's §7 lists the screens it would still like.
