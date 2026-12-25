# Review: timeline editor area, `ableton-timeline/qa1-qa3` @ b6c6bcfcf

No earlier `ui.md` existed. "Ran" = scratch probe in `/tmp/uirev/` with `clj -M:mac-arm` on the pure fns or handler. No test suites were run.

## Blockers

**B1. Folder effects' automation has no lane.** (Ran)
`src/laser_show/timeline/layout.clj:261` (`with-track-automation-rows`): `expand?` requires `(= :track (:kind r))`.
- Input: folder `F` with a `:set-hue` effect and `:automation {:hue [[0 0.0] [8 1.0]]}`, Automation Mode on, `:shown-lanes {F [[e :hue]]}`. No envelope row.
- The folder header still shows the dot and the "+" chooser. The chooser and the device card's Automate (`handle-automate-track-param`) do nothing visible. The envelope still plays (`replay/param-index` includes folders) and a recording pass writes it, but it can't be seen or edited.
- On origin/master this was a curve-track row, so this is a regression.
- Fix: `(#{:track :folder} (:kind r))`, label "Folder · …" for a folder. Add a layout test and a UI test.

**B2. Time commands leave the Master lane behind.** (Ran)
`src/laser_show/timeline/region.clj` `insert-silence` and `delete-time` move only `:items`, track `:automation`, `:loop` and the length. `:master :automation` isn't touched.
- Input: `:master {:automation {:slider-1 [[8 0.2] [12 0.9]]}}`, then `:delete-time 0..4`, `:insert-silence` at 0 of 4, or `:duplicate-time 8..12`. Points stay at 8 and 12 in all three; only the length changes.
- Every recorded fader move goes out of sync with its clips. On origin/master the fader curves were items and moved with them (also Q-A2: region ops carry automation). Cut Time and Paste Time go through the same two fns.
- Fix: apply `shift-all-track-pts-from` / `clear-track-pts` to each Master slot. `copy-time`/`paste-time` must carry the Master points too, or duplicate/paste loses them.

## Should fix

**S1. Master points don't count toward a show's length.** (Ran)
`src/laser_show/timeline/model.clj:536` `content-end`. A show with only Master points and no `:timeline/length` has effective length 0.0. A recorded fader move after the last clip falls past the end. The old fader items counted. Fix: include each slot's last beat in `content-end`, and update RECORDED_SHOWS "Length".

**S2. Simplify Automation silently does nothing when the span holds a curved segment.** (Ran)
`events/handlers/timeline/automation.clj:199-214` passes thinned points, some 3-element `[b v c]`, to `:edit :replace`. `replaced` in `timeline/automation.clj` requires `two-numbers?` for every point.
- Input: Master slot `[[0 0 0.5] [1 0.25] [2 0.5] [3 0.75] [4 1]]`: no change, no undo step. The same points without the 0.5 thin to 2.
- Fix: keep shaped points out of thinning (thin the straight runs between them) with an edit that accepts shapes. Add a test.

**S3. A Master lane with points can't be hidden; its "−" button is dead.** (Read)
`timeline/layout.clj:268`: slots are `(keys master-auto)` ∪ shown, and `handle-hide-master-lane` only removes from shown. The lane also isn't foldable. Fix: keep a hidden-slots set that the rows respect (or make "shown" the only source once the user hides one). Test it.

**S4. The record overlay draws fader moves where they are no longer written.** (Read)
`views/.../timeline/recording.clj:254` still feeds `recording-takes/fader-spans` to `draw-target!`, so during a pass the fader curve is drawn as a clip on the armed track. The write (`recording_takes.clj:268` `master-curve-ops`) puts it on the Master lane. After the pass it vanishes from the track, and with Automation Mode off (the default) nothing shows that it was recorded. The pixel test that compared drawn with written (`a-written-fader-looks-as-it-was-drawn-test`) was replaced by a state-only one.
Fix: draw fader samples on the Master lane row, and show it (or turn Automation Mode on) when a pass writes Master points.

**S5. Effects inside an effect group get no automatic lane or header dot.** (Ran)
`timeline/layout.clj:207` reads `(keys (:automation fx))` of top-level `(:effects track)` only, as does `:has-automation?` (`:124`).
- Input: a track effect group holding an automated `:set-hue`: no row, `has-automation?` false. Only a manual Automate shows it (session-only). Curve tracks used to be always visible.
- Fix: flatten effect groups in both places.

**S6. `docs/RECORDED_SHOWS.md` still specifies curve tracks.** (Read) C-4.2 (`:120`), C-4.4 (`:124`) and C-4.6 (`:137`) describe `:param` curves, `:curve-of` tracks and their removal, contradicting C-4.1.

**S7. The Master lane's commands are barely tested.** (Read) There is only `set-master-envelope-test` (model) and one UI test that adds a point. Nothing covers Master selection delete, copy/paste, simplify, hide, undo, or the time commands, so B2, S2 and S3 pass.

## Nits
- Leftovers of the old format (Read): `test/laser_show/views/.../inspector_test.clj` `param-curve-keeps-its-owners-card-test` builds `:type :automation :param` items; the `(:param item)` branch at `inspector.clj:189`; docstrings naming curve tracks or `:param` curves at `region.clj:19`, `drop.clj:65`, `header.clj:622`, `device_chain.clj:168`, `inspector.clj:55`, `automation.clj:3` and `:204`, `model.clj:63-101`. The C-4.4 `governing` machinery in `replay.clj:360` now always gets one curve.
- Weak UI tests (Read): `browser-opens-with-its-key-and-drags-test` drags nothing; `split-at-the-clicked-point-test` clicks nothing and asserts only the item count, not where the cut fell; `simplify-automation-menu-test` dispatches the event, so deleting the menu item wouldn't fail it.
- ⌘C/⌘V with a lane time selection send `copy-region`/`paste-region`, although the lane menu labels "Copy Automation (⌘C)" (`canvas_input.clj`). This is unchanged from origin/master, and Master lanes inherit it.
- Simplify from lane B's menu uses the beat span of a selection made on lane A (`automation.clj:192`).

## Checked, no finding
- Handler split: compared every top-level form with origin/master, ignoring namespace prefixes and whitespace. Only `handle-hide-lane`, `handle-toggle-fold-lanes` (both now prune the automation selection), `prune-selection` (curve filter gone), `handle-automate-track-param` (intended) and the handler map changed. New: show/hide Master lane and simplify.
- Every `:timeline/*` event sent in `src/` has a handler, and no handler lacks a sender.
- No new stale closures: the new menu items and buttons use event maps.
- Master point delete goes through `:edit-automation`, which accepts `:set-master-envelope`; edits are ordinary document ops with undo descriptions.

LAND AFTER FIXES
