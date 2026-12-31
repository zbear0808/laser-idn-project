# Review: lanes `files`, `lists`, `canvases`, and `75f47b341`

**Read at:** `47950b0ad`, items 1.5 to 1.10, 1.14 to 1.16. *Ran* means one headless probe through `handle-event-pipeline` and `rig/match-discovered`; no test namespace was run.

## Findings

### 1 · should-fix · A laser added by hand is added again by the next scan (*Ran*)

`src/laser_show/events/handlers/projector.clj:348` (`manual-form-add`), against `src/laser_show/routing/rig.clj:691-695` (`hand-added` in `match-discovered`).

A scan takes over a hand-added laser when its device answers with one output, whatever that output's number. It recognises one by `(nil? (:service-id …))`. The form now fills in the field's default, so a hand-added laser has `:service-id 0` and the rule never applies. The user can't avoid it: a blank Service is 0 too.

Probe: Add Manual `10.0.0.5`, then a scan where that address answers with one output, number 1.

| `:service-id` of the hand-added laser | Scan result |
|---|---|
| nil (before) | the laser gets the device's identity, nothing new |
| 0 (now) | no upgrade, and a second laser `:projector-10-0-0-5-1` for the same output |

So the rig holds two cards for one laser. The new one has the default calibration and no safety zone set. The hand-added one keeps an IP identity, so it no longer follows the device to a new address. A device whose one output is number 0 is still matched.

The as-built note names the change from nil to 0 but says only that both are sent as 0. No test sees it: `rig_test`'s "an upgrade: a laser added by hand, then found by a scan" uses a projector with no `:service-id`, which the form no longer makes.

**Fix:** in `match-discovered`, ask `(zero? (output-number (:service-id p)))` instead of `nil?`. The lookup is already by `[:host address 0]` and limited to a device with at most one output. Give that `rig_test` row a `:service-id 0` projector, or submit the form and scan in `projector_handlers_test`.

### 2 · nit · The second window's lost settings are announced on the Projectors tab only (*Read*)

`src/laser_show/views/tabs/projectors.clj:716` is the only place `rig-file-status` is shown. Someone who changes a MIDI or OSC setting in the second window, without opening Projectors, isn't told it won't be kept. Before this change it was kept. D10's wording is met.

**Fix:** a startup notice in a read-only window with the banner's text, or leave it and say so in the as-built note.

### 3 · nit · Nothing tests `75f47b341` (*Read*)

`src/laser_show/views/tabs/projectors.clj:613`: put the raw `(:selected-ids list-ui-state)` back and no test I found turns red. `item-tree-test` covers the rule, and `cue-chain-list-test` covers the cue editor's connection, not this one.

**Fix:** one check in `calibration_editor_test`: select a live effect and a gone id, and expect the live one's editor.

## Checked, no finding

- **Recovery copy.** The write test is now the one `:dirty?` uses, so every edit that counts as unsaved still asks for a write: drags in an open press, Undo and Redo to another unsaved document, backfills, and the first edit after Save. What no longer triggers a write is BPM, cue presses, effect on/off, mute, collapse, and the rig, which has its own file. A failed write waits for the next edit, as the as-built note says.
- **Settings in the first window.** `:read-only?` is set only when another process holds the rig lock. A lock file that can't be made counts as locked (`rig_store/lock!`), so that window still saves. `:after-failure?` comes from the state the event leaves, and `[:settings]` is used by the write failure alone, so a good write clears nothing else.
- **`cell_editors.clj`.** The cost is two `get-in`s and at most two map lookups for each event with a `:state`. It sits inside history and dirty, and touches only `[:ui :dialogs]`, so it adds no undo step and no unsaved mark. Replace, clear, Undo, Redo, paste over, file load and move behave as the contract says; New and Open reset the dialogs themselves. The live edits' `inner-pipeline` leaves it out, which is harmless.
- **The open question on a slot opened empty is a little wider than § 11 says** (*Ran*): Undo of a first rename or a first trigger mode closes the editor too, not only of a first preset. The ★ answer should cover all three.
- **Add Manual, other drivers.** LSPS and add-on drivers take the same path as before. `shown-values` moving from `contains?` to `some?` changes only an explicit nil; a cleared field stays blank and `false` stays off. An IDN host, port and output are checked by the same function in the form and in the handler.
- **Undo steps that merge.** A slider's key names the parameter and its chain, effect or item, so two sliders don't merge. A canvas gets a new run on each press and each Tab. A drag, paste or delete between two nudges keeps them apart, and so does an Undo. The timeline's clip nudge keeps its own key.
- **Angles at the ends.** Hue Shift: 180° and one step right is -179°, -180° and one step left is 179°. Rotation: a click takes the nearest turn inside ±360°, and a drag past the end holds and resumes at the same pointer angle. A NaN saved angle never reaches either canvas (`static-value`).
- **Dialogs, inline names, show clock.** Laser safety has no default button, so its focus is unchanged. Enter then blur commits once. `ok! [:show-clock]` now needs a tick that returned.

VERDICT: land after fixes
