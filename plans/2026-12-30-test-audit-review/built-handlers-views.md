# As built: handlers-views

**Status:** Review (2026-12-30)   **Last verified against:** 73e58b915 plus this branch

57 tests fewer (61 go, 4 are new or merged ones), 1,020 lines net in `src` and `test`. Every finding of verify-4 is done except those under "Not cut".

## Rows and fixes, each red once
| Row or fix | Break it was red on |
|---|---|
| `box-and-row-are-one-switch-test`: a group between two others | taking it out took the last one |
| `fingerprint-change-requests-a-sync-test`: Remove | a removed laser asked for no sync |
| `a-show-pinned-…`, `forget-is-z0s-remove-test`: an effect cell | effect cells not counted, in each of the two |
| `match-discovered-test`: two that share a hand-made id | neither kept its own |
| `create-new-…`, `save-edit-…`, `create-new-ids-…` | another default colour, the dialog left open, a second Save writes |
| `with-analysis-…`: no warnings | OneLibrary read with none on the stick |
| `undo-does-not-unmute-test`: unmute | unmute stores false |
| `zero-delay-submit-…`: `flush!` | a pending task without its number |
| `ableton-breakpoint-…`: Alt-drag, its double-click, a click between beats | sign reversed; tension 0.5; unsnapped |
| `key-cue-warning-…`: no item | a name all the same |
| `deep-copy-items-test`, `system-text-round-trip-test`: keyframes | keyframes dropped |
| `ships-one-named-show-test`: no `:crowd` anywhere in the show | a track sent there |
| `docs_test/tests-cite-no-review-finding` | the last three of 36 lines, before their rewording |

After the cuts, 15 breaks at once (a stop's catch, each Enabled box, scan-rate bound, solo's toggle, the transport on a following show, stem hits, tap pause and more) each turned a test that stays red.

## Clashes
2: `tap-menu-sections-name-their-role-test` is whole. 5: `scan-rate-clamps-to-driver-capabilities-test` holds the bounds. 7: the port field keeps "70000". Also 1 (the chip's tooltip, a line in `chip-says-where-…`) and 6 (the re-pin test keeps its fixture, its row and the `fields` line).

## Not cut, or cut less
- 03 F6, the show lock lines: refuted.
- 07 F6: the three rows stay, as a table. 07 F2: the frame stats label keeps a check.
- 04 finding 8: "'C' is empty" stays as a row; I found no other test of that sentence.
- 07 F17, `output-status-text-test`: the scan-rate, "Starting…" and nil rows stay.
- `apply-refuses-overlap-test`, and `model_test`'s solo rows: other lanes'. **Until the pure lane's solo rows are in, nothing checks what solo mutes** (nothing did before).

## `:set-clip-modulation`
- Nothing sent it: no view, handler, menu, add-on API, example or shipped show, zip or script. Out of `model.clj`, `automation.clj` and `effects.clj`, with `clip-modulation-op-test` and a second test the brief didn't name, `effects_test/modulation-alone-runs-and-handles-bad-base-test`.
- `make-effect-stage` and `chain-run` aren't changed. `automated`, which `make-effect-stage` reaches through `setup-params`, lost its last step; for an effect without `:modulation` it returns what it did.
- Contact sheets `debug-output/before.png` and `after.png` (a clip's and a track's automation, four lasers, five beats): the same bytes. The reflection check passes, baseline untouched. No speed claim.

## Deviations
- The new docs gate reads `test/` only. Three `src/` docstrings have the same fault, and the brief allows no other `src/` change: `subs/projectors.clj:314`, `animation/cue_timing.clj:43`, `timeline/playback.clj:28` (and `common/text.clj:21`, over a line break).
- Rewording touched labels in files other lanes own, one line each: `keyboard_trigger_test`, `ui_test/zones_test`, `step_grid_test`, `playback_test`, `show_clock_test`. In `effects_test` and `projector_handlers_test` two or three labels sit on NaN and safety-zone questions: text only, no assertion changed.
- Bare codes such as "(R8)" and "(P4)" stay in about 25 strings, two of them in `multi_engine_test`, a safety-stage test: the gate doesn't look for them.

## Tests run
All changed unit namespaces with docs, comments and or-defaults: 1,317 tests, 0 failures. Headless: `zones-test`, `keyboard-trigger-test`, `shows-tab-test`, 42 tests, 0 failures. kondo on `src test`: clean. Reflection check: passed. The full suites haven't run.

## Left
- Dead since these cuts, for whoever may touch `src/`: `tap/tap`'s arity with options, and the `:normalize?` key `keyframe.clj:400` reads.
