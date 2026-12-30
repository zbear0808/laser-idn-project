# As built: ui-setup

**Status:** Built, waiting for the integrator (2026-12-30)   **Last verified against:** 99f4cca76

Scope: `verify-1-ui-setup.md`. Every cut on its list is made, after its row. `src/` is unchanged.

## Totals
- **UI tests:** 35 go and 1 comes (three CDJ tests became one), so 34 fewer, as planned. Two more shrink, and `addons_settings_test`'s first test loses 8 lines.
- **Unit tests:** 5 new, and rows in 4 existing ones.
- **Lines in `test/`:** 199 in, 918 out, net 719 fewer.

## Rows, each red once with `src/` put back after
| Row | Where | The break it was red on |
|---|---|---|
| R1 | `projectors-tab-test`, `driver-fields-test` | host sets the name; port and scan rate set another key; lead sets nil; every driver has a lead |
| R2 | `a-rate-over-the-drivers-maximum-says-what-runs-test` | the note never shows |
| R3 | `add_projector_manual_test` (new file) | "Host is required" before anything is typed |
| R4 | `missing-driver-shows-warning-test` | status label 60 px wide, one line high |
| R5 | `keyboard-card-has-its-switch-test` | the gamepad card gone |
| R6 | `ltc-device-list-and-readout-test` | the combo's value set before its items; "(not found)" dropped |
| R7 | `views/tabs/settings_test` (new file), `identify-needs-its-source-…-test` | OSC's button starts and cancels MIDI's identify; MIDI off ends OSC's |
| R8 | `views/tabs/settings_test` | Open folder opens the installer |
| R9 | `rescan-keeps-driver-projector-test` | the scans' lists add up |
| CDJ rows | `djlink-decks-say-what-each-deck-gives-test` | five wrong words, one each |
| Stuck send | `stop-returns-while-a-send-no-close-can-end-is-stuck-test` | the close waits for the streaming thread |

## Deviations
- **R4** goes through the runtime's status (`output-runtime/status` replaced), not a written state: the status thread overwrites a written one within 250 ms.
- **R6:** the first break I tried (value, items, then converter) stayed green, because setting the converter last draws the text again. With the converter first, as before the fix, it is red.
- **The stuck send** is included. A latch holds the send, so the test doesn't depend on how fast the machine is. It allows Stop 5 s, against a 200 ms budget.
- **F12:** a value that is no option was only in the cut snap test by name, but `snap-combo-highlights-what-it-shows-after-a-tempo-change-test` holds it. Keep that one.

## Cuts not made
None. The cuts of 06 F8 in `setup_dialogs_test` are left to `ui-editors`.

## Tests run
All in the warm JVM on a busy Mac (Apple silicon), all green at the end:
- the 11 UI namespaces changed: 77 tests;
- the 8 unit namespaces changed, with `docs-test`, `comments-test` and `or-defaults-test`: 223 tests;
- kondo on `src test`: no errors, no warnings.

Not run: the full unit and UI suites, Linux, Windows.

## For the integrator
- `ui-editors` also edits `setup_dialogs_test` and `timeline_toolbar_test`, so their `ns` forms may conflict.
- The early "nothing happened" checks in `projector_drivers_test` (`undo-shortcut-…-test`) and `toolbar_test` (`bpm-commits-on-focus-loss-test`), 06 § 3 item 1, are `ui-editors`' and still to do.
