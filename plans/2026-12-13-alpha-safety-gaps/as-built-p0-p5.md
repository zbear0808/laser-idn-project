# Alpha safety gaps P0–P5: as built

Branch `alpha-safety-gaps/p0-p5`, base master `be9706c8`, worktree `../laser-idn-worktrees/alpha-safety-gaps-p0p5`. P6 and P7 are not built: they wait for dark-means-dark P3 (wave 2).

## Commits

| Commit | Phase | What |
|---|---|---|
| `da0d6afd` | P0 | H1 step 5 (dark on every stop, sleep/wake) and the Z1 overshoot line, §7.5's words |
| `2fa023ad` | P1 | `:safety? true` from `guard/ask` and the rig report's Replace; pure `confirm/buttons`: Cancel is the default on a safety question |
| `0fff446a` | P2 | `views/dialogs/hazard.clj` (`notice`, the window), `:help/laser-safety`, Help → Laser safety…, `start!` opens it, README § Laser safety, the two guarantee lines reworded, QUICKSTART's pointer |
| `8176e89e` | P3 | `DARK_FRAMES` (3) `[]` before a stop's close, C-13 in `docs/OUTPUT_DRIVERS.md`, the recording driver's `:c-13` |
| `aef03efb` | P4 | `scan-rate/warn-above` (40 000), `too-fast?`, `#projector-scan-rate-warning` |
| `a9f5df93` | P5 | `show-time/stale? [snapshot now-ns now-wall-ms]`, `snapshot-age-ms`; the provider passes the wall clock |
| `2fa75d83` | — | deslop: `dark-frame!` helper, lane-prefixed helper, docstrings within comments-test's limits |
| `bd08f9f6` | P2 | the gallery's scene for the notice (`dev/laser_show/ui_gallery.clj`) |
| `883f1b00` | — | H20 manual check (Windows, OneDrive), asked for by the settings lane through the integrator |

Safety-stage commits (P1, P3, P5, the deslop of the engine) carry `Safety-reviewed: owner all-★ on alpha-safety-gaps Qn, 2026-12-13`.

## Tests run (focused, mac-arm, a busy machine)

- Red first, then green: `confirm-test/safety-questions-default-to-cancel-test` (ns didn't load), `safety-guard-test/ask-marks-a-safety-question-test`, the rig assertion in `rig-handlers-test`, `safety-editor-test/enter-on-the-larger-area-question-cancels-test` (Enter answered Allow: zone 0.95); `menu-handlers-test/laser-safety-opens-the-notice-test`, `docs-test` (no hazard ns); `engine-wire-test/stop-sends-three-dark-frames-then-the-close-pair-test`, `streaming-engine-test` (no `DARK_FRAMES`), `:c-13` violations; `scan-rate-test/too-fast-test`, `projectors-layout-test/scan-rate-warning-shows-above-40k-test`; `show-time-test/stale-by-either-clock-test`, `multi-engine-test/provider-goes-dark-on-a-wall-clock-gap-test`.
- The P3 pin `stop-sends-close-pair-then-silence-test` was green on the base before it changed.
- Green at the end: unit `docs-test`, `comments-test`, `views.dialogs.confirm-test`, `views.dialogs.registry-test`, `events.safety-guard-test`, `events.rig-handlers-test`, `events.menu-handlers-test`, `events.core-test`, `output.recording-driver-test`, `output.recording-driver-keep-test`, `output.scan-rate-test`, `backend.engine-wire-test`, `backend.streaming-engine-test`, `backend.idn-stream-test`, `backend.multi-engine-test`, `backend.output-lifecycle-test`, `backend.output-thumbnail-test`, `backend.output-runtime-test`, `backend.output-runtime-walk-test` (default seeds), `services.show-clock-test`, `services.open-sweep-test`, `services.frame-service-test`, `animation.show-time-test`, `views.components.clock-view-test`; headless UI `safety-editor-test`, `dialogs-test`, `rig-report-test`, `setup-dialogs-test`, `projectors-layout-test`, `projector-drivers-test`, `discovery-drivers-test`, `rig-card-test`, `preview-test`; dev `ui-gallery-test`, `renderer-wiring-test`. kondo `src test scripts` clean; reflection check passed.
- The gallery's `dialog-hazard.png` was looked at: the lead in a header, three paragraphs, Quit and I understand.

## Deviations

- **P1 first focus:** no safety question carries a `:choice`, so the combo box never precedes Cancel; nothing was moved.
- **P2 QUICKSTART:** the pointer sits after "This launches a graphical interface.", not between steps 2 and 3, so the numbered list stays one list.
- **P3 tail timing:** the first `[]` goes half an interval after the last frame, then one interval apart. The tail stops one interval before `stop-all!`'s join deadline (stored in the engine's new `:stop-deadline`) and whenever the session is gone, so a send stuck past the join gets no tail (C-4). A device-paced driver's skipped `:ready?` skips that frame.
- **P3 `:c-13`:** read as "no lit frame among the session's last 3 sends", so a session that only ever sent `[]` (never lit) needs no tail. Tests that compared every frame sent now leave the tail out (`samples-match-quantized-input-test`, `driver-gets-sanitized-frames-test`, `driver-max-points-is-honoured-test`, the P1c helper in `idn-stream-test`, `engine-sends-again-before-the-longest-gap-test`'s window, `check-reopen!`'s "no blanking frame" now up to the first close). No expected value, tolerance or seed count changed.
- **P5:** `stale?` had four more callers than the plan said (`views/components/clock_view.clj` ×3, `views/components/preview.clj`). They pass `System/currentTimeMillis` too, so the preview says "Show clock stalled" by the same rule.
- **P2 dev file:** `dev/laser_show/ui_gallery.clj` gained the notice's scene: its test requires one per registered dialog.

## Left

- Integrator: `OUTPUT_WALK_SEEDS=200` (C-13 rides `check-contract`), the `^:timing` tests in `streaming-engine-test` and `engine-wire-test`, the whole unit, headless UI and dev suites.
- AGENTS.md lists the driver contract as C-1…C-12 (Testing and Key Documentation): make it C-1…C-13.
- release-build P5: its "up to 100 kpps, with no warning" line becomes "a warning above 40 000 pts/s"; its notes and install doc copy README § Laser safety.
- P6, P7 after dark-means-dark P3. Hardware: H1 step 5 and the Z1 overshoot line.
