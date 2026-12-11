# As built: L5 test-helpers (shrink review, wave 2)

Branch `shrink-review/test-helpers`, from `shrink-review/integration` at e2cbfb4b. Only `test/` is touched; no assertion was changed or loosened.

## Commits

| Commit | What |
|---|---|
| fd7ee9f8 | `testfx`: `showing-context-menu`, `hide-context-menus!`, `menu-items`, `menu-texts`, `menu-item`, `fire-menu-item!`, `fire-context-menu-item!` replace the nine private context-menu firers (01 F1 row 1) and the menu text readers (consolidation 06 F4) |
| 0bc9f9d1 | `ui/stage-titled` (×4), `ui/bank-button` (×4 and 2 inline), `fixtures/set-cue-items!` (06 F8) |
| 7744db17 | `isolation/with-system-properties` (7 copies), `wait/gated` (2 `gated-write`) |
| b594d206 | `points/max-diff`, `scaled`, `snapshot-brightness`, `run-effect`; `input.fixtures/app-dispatcher`, `handled?` |
| 02a63513 | `rigs/lasers`, `rigs/routing-on` (×3), `harness/selected` (×3), `harness/projector` (×2) |
| 37c9a180 | `ui/press!` takes a chord (3 `push!` and 4 inline `.push`), `window-showing?`, `texts`, `pseudo-class?`, `menu-label`, `pick-menu-item!`; `fixtures/note` (×4 and learn-controls' `lc-note`), `open-perform!`, `open-cue-editor!`, `drivers-loaded!`, `circle-cue`, `play!`, `record-dispatches!` |
| 0bcc7fba | § 4 L5 item 2: `timeline_visual_test`'s `(is true)` goes |
| 37c238d8 | `ui/first-node` (×6), `ui/pick-color!`, `fixtures/open-vibes!`, `points/lit-circle`, `vibe-starter/learned-all` |
| 720d8d01 | `main-stage` ×2 is `ui/main-window`; `fixtures/drag-kept?` (×2) |

Lines: `git diff --stat $(git merge-base shrink-review/integration HEAD)..HEAD -- src test` → 66 files, +1075 −1381 (net −306). Most of the + lines are the rewritten call sites.

## Tests run

All focused, one run at a time. Every run ended with 0 failures and 0 errors, except one noted below.
- Headless UI, in batches: shows-tab, shows-cdj-views, learn-controls, menu-bar, setup-dialogs (47); grid, step-grid, takes, timeline-editor, vibes (103); dialogs, main-window, setup-dialogs, timeline-toolbar, item-effects, preset-param-editor (51); timeline-editor, zone-patterns (60); dialogs, takes, cue-chain-list, clipboard, keyboard-trigger, projector-drivers, step-grid, preset-param-editor (111); addons-settings, status-bar, discovery-drivers, rig-card, streaming-status, cue-load, modulator-editor, rekordbox-import (58); zones, zone-patterns, perform, vibes, learn-controls, setup-dialogs, timeline-editor (138); timeline-visual, skipped and with `LASER_SHOW_VISUAL=1` (1); grid, preset-param-editor, item-effects, calibration-editor, modulator-editor, clipboard, color-picker, perform, vibes (107); grid, timeline-editor, perform, main-window (99).
- Unit: events.core, renderer-wiring, menu-system-handlers, output.addons, probe, isolation (97); reactions, starter, show-clock, rig-store, menu-system-handlers, link, devices, intensity, registry-property, test-runner, events.core (230); the eight routing and views namespaces (110); fit-guard, subs, vibes.library (147); comments-test (9).
- **Flake:** the 230-test unit batch failed 4 tests once, while three other JVMs were each using about 80 % of the machine. Its output was cut off by `tail`, so I don't know which tests failed. I ran the same batch twice more, and each run passed (230 tests, 0 failures). Load-sensitive deadlines in `input.link-test` are my guess. The integrator's full run will show whether it comes back.
- kondo `src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. Reflection check passed, with the baseline unchanged.

## Deviations

- **One `ui/menu-texts` instead of `context-menu-texts` and `menu-button-texts`.** `menu-items` accepts a ContextMenu, a Menu, a MenuButton, a Control (which gives its context menu) or a selector (the first `query-all` match), so one reader covers both kinds of menu.
- **Item order.** `fire-menu-item!` given a ContextMenu hides it, then fires the item. That was the order in shows-tab, shows-cdj and learn-controls. Takes and timeline-editor fired the item first and then hid the menu; their tests pass with the new order.
- **A missing item.** `fire-menu-item!` returns nil when no item matches; callers keep their own `is` message. Where an old copy threw an NPE on a missing item (shows-tab, shows-cdj and lc-fire!), `fire-context-menu-item!` now throws an `ex-info` that names the match and the texts in the menu.
- **zones-test's `fire-item!` message.** Its failure message now lists `menu-label`s (with the "✓ " and padding gone) instead of raw texts. zone-patterns' and step-grid's copies already did that. Only the text of a failure changes.
- **zones-test's `item-texts`.** It now uses `ui/menu-texts`, which leaves out a separator's nil. I checked each assertion that reads it: `take 7` holds no nil, and the others are `some`, `not-any?` or `filterv #(and % …)`, none of which a nil changes.

## Left, and why

- `has-class?` (zones, zone-patterns): it reads the node `query` finds, while `ui/has-style-class?` matches any node. Swapping one for the other would change what the assertion checks.
- `routing/scale_timing_test`'s `frame` (= `points/lit-circle`): the test is `^:performance`, so a lane can't run it.
- These have no shared home, or are one-liners, and were left as they are: `press` (routing.zone-patterns, zone-remap), `device`/`scanned` (rig-strip and projector-handlers), `position` ×3, `fx-on?` ×3, `without-notices`, `rename-cue!`, watchdog/engine `press`/`release`, and timeline-visual's `resize-editor!` (it resizes every window titled "Timeline…").
- Consolidation 06 F4's other items, which aren't in § 4 L5: `chase-of`, `open-shows!`, `key-press!` and the timeline-editor opener. The tooltip, undo and `run` families belong to tech-debt/09 P5.
