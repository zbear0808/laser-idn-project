# As built: lane `files` (1.8, 1.10, 1.15, 1.16)

**Status:** Done (2026-12-30), on `tech-debt-sweep/files`, not merged

| Item | Commit | What it does now |
|---|---|---|
| 1.16 | `80f78c704` | `step!` calls `ok! [:show-clock]` only after `tick!` returned. The frame stats have their own key, `[:frame-stats]`, cleared only when a job's result was read |
| 1.15 | `776eea11c` | `wrap-recovery` keeps the identity check as its fast path, then asks `history/persisted-changed?` of the event's two documents |
| 1.8 | `9510f87d9` | `settings-autosave/write-request` is nil when `[:rig-file :read-only?]`, so autosave and Exit both skip. After a failure the request carries `:after-failure? true`, and only then does a good write send `:settings/written`, which clears `[:settings-file :error]` and the `[:settings]` row |
| 1.10 | `e30e28949` | `manual-form-add` and the `add-manual-form` sub both run the IDN descriptor's fields through `driver/coerce-config`. The form has a Service field (`#add-projector-service-field`) and says a bad value under its field (`#add-projector-port-error`, `#add-projector-service-error`) |

The banner: "This rig is open in another Laser Show window. Changes to the rig and to this computer's settings aren't saved here."

## Tests

- **Red first**, one run before any `src/` change: 24 failures and 1 error. The error was a mistake in my clock test (a wait with no dispatch before it), since put right. One failure wasn't mine: `renders-once-per-tick-test`, a late configuration packet with 8 other JVMs busy. It passed in the later run.
- **Green:** the seven namespaces changed, with `problems`, `show-lock`, `ui-handlers` and `core` (311 tests); UI `setup-dialogs`, `projector-drivers` and `rig-report` (46 tests); `open-sweep`, `or-defaults`, `docs`, `comments` and `routing-contract`. kondo on `src test` is clean and the reflection check passes.
- `comments-test` first failed on three docstrings that were too long. Only docstrings changed after the UI run.

## Deviations

- **Files outside my row:** `views/components/rig_file_status.clj` (the banner's text) and one line of `docs/CLJFX_STATE_MANAGEMENT.md`. `events/handlers/{history,menu}.clj` and `views/tabs/projectors.clj` needed no change.
- **1.15:** the document is compared a second time instead of `wrap-dirty` passing its answer on. The cost is *unverified*; it replaces a `project-files` call for each live press.
- **1.10:** the new field is labelled "Service", the driver's own label, so that its error reads the same. `:projectors/add-manual`, sent directly only by tests and dev tools, still takes what it is given.

## What to know

- **1.15:** a recovery write that failed is tried again at the next edit, no longer at the next live press.
- **1.10:** IDN's port text now has to be right even though a blank one is fine. (A hand-added laser had `:service-id 0` where it had nil, which broke the next scan: see Fix round.)
- **Merging with `test-audit-review`:** none of the tests I extended is deleted there. It deletes `tick-carries-each-cues-step-test`, right below my new `a-failing-step-stays-failing-until-it-works-test`: keep mine.
- **Not done:** a card's settings (`views/tabs/projectors.clj`) still have no Service field, so a hand-added laser's output number can be set only when it is added.

## Fix round (on `47950b0ad`)

| Asked | What was done |
|---|---|
| A blank Service must be taken over by the next scan | Confirmed: two lasers after the scan. IDN's Service field in `idn/driver.clj` no longer declares `:default 0`, so `coerce-config` leaves a blank one out and the laser has `:service-id nil`. A typed one, 0 included, is that output. `rig/match-discovered` is unchanged. The field starts blank, with the prompt "The unit's default output" |
| One copy of the driver fields | The review's whole fix: IDN's typed text is in the form's `:driver-config`, like any driver's. `idn-cells`, `idn-note` and `idn-looks` are gone. `grid-cells` takes `:ids`, so the field ids stay. The sub and the handler both give `:driver-config` to `driver/coerce-config`, so IDN has no reader of its own |
| Fewer bad-value rows | One in the sub's test, one in the handler's, one in the UI test |
| `settings_autosave` asks `writable?` | **Not done: they differ.** `writable?` also needs a rig file. With a settings file and no rig file (`start-test!` with only `[:settings-file :path]`, and the settings tests), it is false and settings would never be written |

- **Changed for the user:** the fields are the shared ones, so Port is as wide as Host. Changing the Type and back clears a typed IDN host, as it does other drivers' fields.
- **Changed ids:** an error's id is now `#add-projector-port-field-error` (`-service-field-error`), the shared form's rule. The host warning keeps its id and stays in the dialog, as only IDN has one.
- **Tests outside my row:** `show_lock_test`, `ui_handlers_test` and `rig_strip_test` for the form's new shape, and `driver_test`, whose IDN defaults no longer hold `:service-id 0`.
- **Left:** the second window's banner is still only on the Projectors tab (review of `files`, finding 2, a nit).
- **Ran:** red, the scan rows with Service left out and blank (2 failures). Green, 260 unit tests (`projector-handlers`, `projectors` subs, `driver`, `rig`, `show-lock`, `ui-handlers`, `settings-autosave`, `comments`, `or-defaults` and `docs` among them); UI `setup-dialogs`, `projector-drivers`, `rig-strip` and `addons-settings` (68 tests). kondo on `src test` and the reflection check pass.
