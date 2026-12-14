# Dark means dark: as built, P4 (the words)

Branch `first-light/all` (the light lane of `plans/2026-12-13-alpha-readiness-review/brief-wave2.md`), base master `a59fc769`. Not merged: the integrator lands it.

## Commits

| Commit | What |
|---|---|
| `85d860ca` | P4: the stream button's "Stop streaming" and tooltips; ■ and ▶'s tooltips; Transport → Stop; the Shows bar's HELD tooltip; README's two stops |

## Citations re-found at a59fc769

- ■/▶: `transport-controls` (`views/toolbar.clj:43`), its tooltip `tip`; `#stream-btn` in `connection-status` (`:294`, the button `:318`).
- Transport → Play / Stop: `transport-menu-items` (`views/components/title_bar.clj:135`).
- `#now-playing-held`: `now-playing-bar` (`views/components/now_playing.clj:113`, the chip `:183`).
- README `:46`'s "Stop (blackout)" was gone at a59fc769 (P3 rewrote the paragraph); the two stops went into the toolbar paragraph (`README.md:56`) instead.

## Words, as built (§4.3's rows)

| Where | State | Text / tooltip |
|---|---|---|
| `#stop-btn` | playing | Stop · Space. The cues wait for ▶; a cue you start next plays on its own. Test patterns go off. |
| `#play-btn` | stopped | Play · Space · or Resume 2 cues · Space · during BLACKOUT: BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back. |
| Transport menu | playing | Stop |
| `#stream-btn` | on / off | Stop streaming: Close every laser's stream. They go dark, and Stream opens them again. BLACKOUT (Esc) goes dark at once and keeps the streams open. / Stream: Open a stream to every laser that is on. |
| `#now-playing-held` | ■ / BLACKOUT | Stopped: ▶ resumes it. / BLACKOUT holds it: hold BLACKOUT 1 s to bring it back. |

A learned Stop control still adds its "Stop control: …" line to ■/▶'s tooltip.

## Tests

- Red first (13 failures): NEW `views.toolbar-test/stream-button-says-what-it-stops-test` and `transport-tooltips-say-which-stop-test`; `now-playing-test/held-chip-while-stopped-test`'s two new tooltips; `dark-contract-test/r01-stop-test` ("Stop"); `toolbar-follows-published-start-progress-test` ("Stop streaming").
- Green (mac-arm): unit `views.toolbar`, `views.components.now-playing`, `events.dark-contract`, `docs`; UI `toolbar`, `menu-bar`, `streaming-status`, `learn-controls`, `dark-controls`, `now-playing`, `main-window` (65 tests).
- Changed on purpose: `ui toolbar-test/stop-shows-output-off-and-held-cells-test` (the tooltips), `menu-bar-test/transport-menu-has-one-play-stop-item-test` ("Stop"), `streaming-status-test` ("Stop streaming", twice), `learn-controls-test` ("Play · Space").

## Deviations

1. The plan's new test `ui-test.toolbar-test/stream-button-says-what-it-stops-test` is a description test in `laser-show.views.toolbar-test` instead: the same assertions without a window.
2. README `:46` had no "Stop (blackout)" left; the toolbar paragraph names the two stops and BLACKOUT instead.

## What's left

Nothing of P4. The plan's later work (§9) stands.
