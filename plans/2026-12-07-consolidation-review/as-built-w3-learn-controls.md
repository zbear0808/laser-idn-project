# As built: wave 3, `learn-controls` (F-3 ★)

**Branch:** `consolidation2/learn-controls`, base `086de549`.

## Commits

- `7a0ba513` feat(learn): Learn Control… for a show's row and the toolbar's Stop (F-3)
- `fe7fd93d` refactor: deslop consolidation2/learn-controls
- this note

## What it does

- **Shows row menu** (`views/components/show_table.clj`): it now has Learn Control…, Cancel Learning and Clear Control. They bind `{:type :toggle-show :target [:show id]}`, and the trigger table turns a press into `:shows/toggle-run`. Clear's text names the bound controls ("Clear Control (MIDI Ch 1 Note 36)"). While a learn waits, the row's status cell shows LEARN (`#shows-learn-<id>`). The menu is now a context component (`row-menu`), so it reads the learn and the bindings.
- **Toolbar Play/Stop** (`views/toolbar.clj`): its context menu has Learn Stop Control…, Cancel Learning and Clear Stop Control, which bind `{:type :stop-all}` (→ `:transport/stop`). The tooltip adds "Stop control: MIDI Ch 1 Note 36" once a control is bound. While a learn waits, `#transport-learn-prompt` says "Press the control for Stop".
- **Shared pieces** (`views/components/trigger_bank.clj`): `target-bindings` (a sub: the keys bound to a learn target), `learn-menu-items` and `learn-prompt-style`.
- `README.md:120` now lists the two new learnable targets.
- No handler changed. Learn uses `:input/start-learn`, cancel `:input/cancel-learn`, and clear `:input/clear-cell-triggers`, which already matches any `{:type :target}`.

## Tests

- **NEW** `laser-show.ui-test.learn-controls-test`, headless, 2 tests:
  - `shows-row-learns-a-control-test`: the menu items start disabled, the learn waits and shows LEARN, a note binds, the note starts the show and a second press stops it, Clear names the control and unbinds it, and Cancel works.
  - `stop-button-learns-a-control-test`: the same steps for Stop, with the prompt and the tooltip.
- **Red first:** 2 failures and 4 errors (no menu items), before the views changed. Green after.
- `laser-show.ui-test.shows-tab-test`, `toolbar-test` and `main-window-test`: 46 tests, 0 failures. They were re-run after the deslop with `learn-controls-test`: 35 tests, 0 failures.
- `laser-show.comments-test` and `laser-show.docs-test`: green.
- kondo (`src test`, `--fail-level warning`): 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, baseline unchanged.

## Deviations

- **There is no BLACKOUT learn on the toolbar.** The toolbar has no BLACKOUT button: ■ is "Stop (blackout)". The saved `{:type :blackout}` action does `:transport/stop`, the same as `:stop-all`. A second learn under the name BLACKOUT would do what Stop does today, and it would change meaning once dark-means-dark P3 lands: that plan's R17 turns `:blackout` into BLACKOUT-on, and its P3 adds the toolbar BLACKOUT button. The control that is BLACKOUT today, the Perform BLACKOUT pad (`:vibe :role :blackout`), can already be learned. 13-features-plans §3 (a) also says "`:blackout` once dark-means-dark lands". So the BLACKOUT learn goes with that plan's P3 `blackout-button`.
- **No momentary choice for a show's learn.** A show's learn binds with the default behaviour (each press toggles). The plan says momentary is "allowed", but no menu offers it yet.
- **Readable action name in the undo label:** `events/handlers/input.clj`'s private `action-name` belongs to the `input-state` lane. Today it falls back to "toggle show" and "stop all" (see the requests below).

## Left

- The request below for `input-state`.
- The BLACKOUT learn, with dark-means-dark P3.
