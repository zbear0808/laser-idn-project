# As built: lane `gamepad-switch` (dead-code D-8)

**Branch:** `consolidation/gamepad-switch`, from `950c4b1b`.

## Commits

- `6d833835` feat(settings): a Gamepad card with its on/off switch (dead-code D-8, UX IN-16)

## What it does

- `src/laser_show/views/components/gamepad_settings.clj` (**new**): a Gamepad card (`#gamepad-settings`), shaped like the Keyboard card, with the check box `#gamepad-enabled` ("Enable gamepad input"). It sends `:input/gamepad-disable` when on and `:input/gamepad-enable` when off, the same shape as `keyboard_settings.clj`'s switch. The event shape and the handler (`events/handlers/input.clj:499-500`) didn't change. The show lock doesn't name either event.
- `src/laser_show/subs.clj`: `gamepad-enabled?`, which reads `[:backend :input :gamepad :enabled?]`, modelled on `midi-enabled?`. There was no gamepad subscription before.
- `src/laser_show/views/tabs/settings.clj`: the card sits under INPUT DEVICES, after Keyboard. The namespace docstring lists it.
- The tooltip says that turning the switch off releases held buttons. `gamepad/diff-controller-states` does this: the poller samples `{}` while the switch is off, so every button it last saw held gets a release.

## Tests

- Red first: `clj -M:test-ui:mac-arm:test-ui-headless gamepad-card` failed with 1 failure and 1 error. The text "Gamepad" was missing, and `assert-selected! "#gamepad-enabled"` timed out.
- Green: the same test passed (1 test, 3 assertions). It clicks the switch off and then on, and after each click it waits with `ui/wait-for!` on the state flag and on the check box's selection.
- `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.settings-test`: 11 tests, 89 assertions, 0 failures.
- `clj -M:mac-arm:test -n laser-show.events.handlers.input-test -n laser-show.input.gamepad-test`: 41 tests, 402 assertions, 0 failures. These include `gamepad-enable-disable-test` and `poll-loop-stops-and-respects-enabled-test`.
- `clj -M:mac-arm:test comments docs`: 14 tests, 0 failures.
- kondo `src test`: 0 errors, 0 warnings.
- No reflection run: none of the touched files is in a type-hinted directory.
- The gamepad poller stays off in these tests, because `start-test!` doesn't start it.

## Deviations

- None from the brief. The sibling section reads its flag with an inline `fx/sub-val`. This card uses a named subscription instead, because the brief asked for one.

## Left

- IN-16's second half, a status line saying whether a gamepad is connected, is not built (M). The poller would first have to report the controllers it sees, which means a new state field and an event from the poll thread.
- `plans/2026-12-04-tech-debt/10-event-contracts.md:301` still lists `:input/gamepad-enable` and `:input/gamepad-disable` for deletion in P0. That plan's owner should drop them from the list. This lane doesn't own the file.
- The switch is session-only, like the keyboard switch, because it lives in `:backend`. A restart turns gamepad input back on (UX IN-4 covers setup that is lost at each restart).
