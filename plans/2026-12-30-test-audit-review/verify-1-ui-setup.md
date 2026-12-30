# Verifier 1: UI setup, settings, add-ons, scan, CDJ rows

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

No cut is refuted. 18 tests go as they are, 14 go once a row is in, and the 3 CDJ tests convert as proposed. One shrink also needs a row; the other two don't. All the new lines together are about 70. I tried R1 to R3 and R5 to R8 in a scratch copy: green on clean code, red on the break. Not tried: R4, the port field in R1 on a break of its own, and the MIDI half of R7. R9 I ran only on clean code.

*Ran*: I broke `src/` in a scratch copy and ran tests. *Read*: reading only. In the main run, 773 existing unit tests (all of `views`, `subs` and `djlink`, with the handlers, devices, drivers, add-ons and engine) ran against 14 breaks at once. The only existing test that went red was the one for the Stop break. The breaks it missed are the rows below.

## 1. Verdicts

### Report 06
| Id | Test | Verdict | Proof |
|---|---|---|---|
| F1 | `streaming_status_test:168` host field | confirmed with a row first: R1 | Ran |
| F1 | `streaming_status_test:195` scan rate field | confirmed with a row first: R1 | Read |
| F1 | `projector_drivers_test:268` edit LSPS port | confirmed | Read |
| F1 | `projector_drivers_test:297` "runs at" | confirmed with a row first: R2 | Ran |
| F1 | `projector_drivers_test:544` lead field | confirmed with a row first: R1 | Ran |
| F1 | `settings_test:303` OSC port, `:191` channel filter | confirmed, both | Read |
| F1 | `toolbar_test:68` BPM on Enter | confirmed | Read |
| F2 | `projector_drivers_test:64`, `:90`, `:176` | confirmed, all three | Read |
| F2 | `projector_drivers_test:231` Add off until valid | confirmed with a row first: R3 | Ran |
| F2 | `setup_dialogs_test:54`, `:78`, `:138`, `:230` | confirmed, all four | Read |
| F3 | `projector_drivers_test:431` busy | confirmed with a row first: R4 | Read |
| F3 | `projector_drivers_test:445` reopen | confirmed with a row first: R4 | Read |
| F3 | `projector_drivers_test:476` not responding | confirmed with a row first: R4; the report names the wrong test for its Stop half (§ 2) | Ran |
| F3 | `streaming_status_test:221` limited by scan rate | confirmed | Read |
| F6 | `settings_test:78` gamepad switch | confirmed with a row first: R5 | Ran |
| F6 | `settings_test:205`, `:127`, `:287`, `:115` | confirmed, all four | Read |
| F12 | the three combo box tests | confirmed with a row first: R6, 3 lines in place of the new 25-line test | Ran |
| F13 | `settings_test:343` identify, shrink | confirmed with a row first: R7 | Ran |
| F13 | `setup_dialogs_test:96` broadcast, shrink from `:125` | confirmed | Read |

### Report 05
| Id | Test | Verdict | Proof |
|---|---|---|---|
| F3 | `addons_settings_test:172` open folder | confirmed with a row first: R8 | Ran |
| F3 | `addons_settings_test:120` empty folder | confirmed | Read |
| F3 | `addons_settings_test:83`, shrink by 8 lines | confirmed; its reason is partly wrong (§ 2) | Read |
| F10 | `discovery_drivers_test:126` not found | confirmed with a row first: R9 | Ran |
| F10 | `discovery_drivers_test:169` scan warning | confirmed | Read |
| F13 | `djlink_settings_test:33`, `:65`, `:78` | confirmed as proposed: the table goes in first | Ran |

### The rows
| Row | What it says | Where | The break no unit test saw |
|---|---|---|---|
| R1 | `{:commit true …}` for `projector-host-field`, `projector-port-field`, `projector-scan-rate-field`; `projector-lead-field` on LSPS (give `:bridge` `:lead-ms 30`); no `projector-lead-note` on IDN | `applied_controls_test`: `projectors-tab-test`, `driver-fields-test` | the host field sets the name; the lead field sets nil; every driver has a lead |
| R2 | on a driver with a maximum of 30,000: 60000 says "runs at 30000"; 20000 and 2000 say nothing | `views/tabs/projectors_test` | the note never shows |
| R3 | an LSPS form with nothing typed has no error label; with port 99999, only the port's | a description test of `add-projector-form` | "Host is required" shows as the dialog opens |
| R4 | the three short texts fit the card | `projector_drivers_test:372`, as the report says | not broken: only a real scene can show it |
| R5 | add "Gamepad" to the list of cards at `settings_test:69` | there | the card is gone from the Settings tab |
| R6 | after the readout: `(reads! "USB Audio" …)`, `(list-ltc! [])`, `(reads! "USB Audio (not found)" …)` | `timecode_settings_test:59`, with its two helpers moved up | the old order, value before items; "(not found)" dropped |
| R7 | OSC's Identify button sends `:input/osc-start-learn`, and `:input/osc-cancel-learn` while it waits; `:input/midi-disable` leaves OSC's identify waiting | the first two as a description test of the card, the third in `identify-needs-its-source-…-test` | OSC's button starts MIDI's identify |
| R8 | `addons-open-folder-button` sends `:addons/open-folder` | a description of the Settings tab, beside R7's | the button opens the installer |
| R9 | a scan that finds nothing leaves `:discovered-devices` empty when the last one had a device | `rescan-keeps-driver-projector-test` | the lists add up, so an unplugged laser never says "Not found" |

`routing_contract_test` catches a button that sends an event nobody handles. It can't catch one that sends another button's event, which is why R7 and R8 are needed.

## 2. What the reports got wrong

1. **06 F3, not responding: the Stop half.** The UI test also checks that Stop returns while a send no close can end is still stuck (`projector_drivers_test:496` to `:503`). The report names `stuck-driver-shows-not-responding-test`, but that one waits for the send to return before it stops. Two others hold the rule, both *Ran*:
   - Stop never closes the stuck session: `stuck-send-gets-its-close-without-a-tail-test` and the output walk go red.
   - Stop closes it, then waits for the thread: `stop-does-not-wait-for-a-blocking-open-test` goes red (1,015 ms against 650). The walk stays green.

   So the cut stands. No unit test does this with a stuck *send*. If the owner wants one, a 12-line test in `streaming_engine_test` with `{:ms 1500 :ignores-close? true}` worked in my copy, green on clean code and red on the second break.
2. **06 F12: a cheaper replacement.** The planned unit test does work: mounted in a `Scene` with CSS applied, it goes red on the original bug. But R6 catches the same bug in a UI test that already runs (1.9 s), through `applied-control` as in the settings cards, and also holds the "(not found)" text, which nothing else does. Both UI runs done: green on clean code, red on the bug. The unit test is then not needed.
3. **06 F2, `:231`.** One row for the error label isn't enough. The view also hides an error until its field is typed in, so R3 needs both cases.
4. **05 F3, `:83`.** The report says `unload-all-unregisters-and-closes-test` holds the stop and restart. It holds `unload-all!`, not that `app/stop!` calls it (`app.clj:356`). The cut still stands: only a REPL starts the app twice in one JVM, and other tests in the file load the same jar again after a stop.
5. **05 F10, `:126`.** The three tests named as staying never scan twice, so none sees the second scan replace the first one's list. R9 does.

**Checked and held:** in `settings_test:127`, a Disconnect while the input is out must also end the wait, or the input would be saved again. `devices_test`'s "the operator disconnects it while it is out" has it. The driver's message without its class (`projector_drivers_test:460`) is in `output_errors_test`.

## 3. Corrected totals

| Group | Tests | Lines out | Lines in | CI seconds |
|---|---|---|---|---|
| 06 F1 | 8 | 197 | 14 | 23.6 |
| 06 F2 | 8 | 167 | 6 | 21.9 |
| 06 F3 | 4 | 84 | 8 | ~21 |
| 06 F6 | 5 | 80 | 0 | 14.9 |
| 06 F12 | 3 | 48 | 3 | 4.6 |
| 06 F13, two rows | 0 | ~65 | 6 | ~4 |
| 05 F3 | 2 | 46 | 2 | 16.4 |
| 05 F10 | 2 | 34 | 2 | 5.1 |
| 05 F13 | 2 (3 become 1) | 50 | 28 | ~3 |
| **Total** | **34** | **~771** | **~69** | **~115** |

Net about **700 lines**. Lines and seconds of whole tests are counted from the files and `ci-times/`; "~" marks an estimate.

## 4. Cuts on a light path, for the owner

- **`not-responding-driver-shows-on-card-test`** (06 F3): Stop with a send that never returns. Held by the two tests in § 2.1, *Ran*.
- **`busy-driver-shows-in-use-test`** (06 F3): nothing is sent to a device that wouldn't open. There is no session to send to. *Read.*
- **`reopen-error-shows-the-drivers-message-…-test`** (06 F3): light comes back after a reopen. Held by `reopen-error-closes-and-reopens-test`. *Read.*
- **`add-lsps-projector-test`** (06 F2): a laser added by hand is added off. Held by `add-manual-lsps-projector-test` and `setup_dialogs_test:30`. *Read.*

None is in AGENTS.md § Safety Stage.
