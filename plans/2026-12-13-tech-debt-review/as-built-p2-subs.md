# As built: Phase 2 lane `subs` (MR1, QW1)

Branch `tech-debt-p2/subs`, from `tech-debt-p2/integration` (0a5a4067).

## Commits
- `b6e0eda7` refactor(subs): split subs.clj into one namespace per domain (tech-debt MR1)
- `a94d0a4c` refactor(subs): MIDI and OSC subs read input.status's paths (tech-debt QW1)
- this note

## What moved
| Namespace | Lines | Holds |
|---|---|---|
| `laser-show.subs` | ~510 | app, history, window, grids and cells, cue/effect chains, effect descriptors, project and browser, cue warnings, dialogs, preview, list UI, stylesheets, dev mode |
| `laser-show.subs.input` | ~185 | input learning, trigger map, MIDI, OSC, gamepad, Link, LTC devices, Pro DJ Link decks |
| `laser-show.subs.timeline` | ~173 | timeline UI and transport, recording, automation, timecode status and config |
| `laser-show.subs.rekordbox` | ~124 | the rekordbox import dialog |
| `laser-show.subs.projectors` | ~400 | streaming status, connection, projector list and drivers, add-ons, calibration, rig cards, checks, matrix, settings |
| `laser-show.subs.routing` | ~311 | target and zone groups, badges, ref usage, zone patterns, pattern and step pads, step grid |
| `laser-show.subs.vibes` | ~528 | every `vibe-*` sub |
| `laser-show.subs.shows` | ~210 | the Shows table, editing, CDJ sync, alignment, now playing |

Dependencies: everything requires `subs`; `routing` and `vibes` require `input`; `vibes` requires `routing` and `projectors`. `subs` requires none of them. Each sub's body and granularity are unchanged. Five private helpers that another namespace now reads became public with a docstring: `cue-cells`, `show-ids`, `active-cue-cells`, `some-effect-cell?`, `learning?`. `::history` in the rekordbox playlists is now `:laser-show.subs.rekordbox/history` (one test literal followed).

Tests: the deftests in `subs_test.clj` went to `test/laser_show/subs/<domain>_test.clj` by the subs each one reads (98 deftests before and after). `effect-cell-display-data-test` stays in `subs_test`. The helpers two or more of them use (`base-state`, `context`, `waiting-to-learn`, `status-write`, `counting`, `vibe-state`, `handle`, `edit-steps`, `runs-per-edit`, `published` …) are public in `laser-show.test-support.subs`, and each test namespace `:refer`s only the ones it uses. 60 callers in src, test and dev changed only their requires and aliases (`input-subs`, `timeline-subs`, `rekordbox-subs`, `projector-subs`, `routing-subs`, `vibe-subs`, `show-subs`, which are now in `:consistent-alias`).

kondo: `ui-code` and `handler-free` match `src/laser_show/subs(\.clj$|[/\\])`, and `ui-layer` matches `^laser-show\.subs($|\.)`. Probed: requiring `events.handlers.timing` and `input.midi` from `subs/shows.clj`, and `subs.vibes` from `state/extractors.clj`, gave three errors (handler-layer, device-io, ui-layer). With the probes removed, lint was clean.

QW1: `midi-input-names`, `midi-clock-settings`, `midi-config`, `midi-connected-devices` and `osc-config` read `input-status/midi-path` and `osc-path`. Pinned by `midi-and-osc-subs-read-where-input-status-keeps-them-test`. It passed on the literal paths and passes after: the behaviour doesn't change, so there was no red run. The LTC and gamepad paths stay literal because `input.status` has no accessor for them.

## Tests run (mac-arm)
- `clj -M:mac-arm:test subs`: 118 tests, 1486 assertions, 0 failures (every `laser-show.subs*` test, plus the chain-editor subscriptions and the rekordbox-import subs tests)
- `-n` whole-map-reads, chrome-reads, comments, or-defaults, docs, rekordbox-import-subs, state.core, step-grid/grid/ui handlers, step-grid-desc, timeline-editor: green. The comments test first caught the 6-line `laser-show.subs` ns docstring, which I cut to 5 lines.
- Headless UI: `ui-test.zone-patterns-test` and `ui-test.timeline-record-test`, 38 tests, green
- kondo `src test scripts` and `dev` at `--fail-level warning`: 0 warnings. Reflection check: passed.
- deslop: unused-binding lint on the new files is clean. Nothing to remove. Every test namespace keeps the side-effect requires (`animation.effects.*`, `output.driver`) it had in `subs_test`, so it still loads the registries when it runs alone.

## Deviations
- The brief names subs/vibes, shows, projectors and input. I also split out timeline, rekordbox and routing. Without them `subs.clj` would still be over 1,000 lines.
- `.clj-kondo/config.edn` isn't in the lane's file list, but the split needs it. It will conflict with the deps lane's `handler-free` edit on the same lines. Keep both changes.

## Left
- AGENTS.md's directory table row `subs.clj`, and the `subs.clj` mentions in `.agents/skills/{review-plan,quality-review,architecture-review}/SKILL.md`, should also name `subs/`. They aren't this lane's files.
