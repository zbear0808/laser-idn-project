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
- **1.10:** IDN's port text now has to be right even though a blank one is fine. A hand-added laser has `:service-id 0` where it had nil; both are sent as 0.
- **Merging with `test-audit-review`:** none of the tests I extended is deleted there. It deletes `tick-carries-each-cues-step-test`, right below my new `a-failing-step-stays-failing-until-it-works-test`: keep mine.
- **Not done:** a card's settings (`views/tabs/projectors.clj`) still have no Service field, so a hand-added laser's output number can be set only when it is added.
