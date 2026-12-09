# As built: lane ui-a (view logic out of components)

**Branch:** `test-pyramid/ui-a`, from `test-pyramid-review/review` @ `fc4caa0a`. Plan: `10-build.md` § 4 (ui-a), § 8, § 10.

## Commits

| Commit | What |
|---|---|
| `2c840ca9` | `commit-field/commit` and `settled-text` (the commit and the put-back) as pure fns, `parse-whole` shared by projectors' fit fields, the CDJ latency field and the step grid's length; unit tables; the port UI test keeps one refusal on Enter and one on focus loss |
| `f8e74a60` | **fix(midi)**: the Channel Filter field is a `commit-field` (D-3 a); the handler refuses an empty set |
| `e8b8071a` | one bad text per field in the modulator and BPM UI tests |
| `085f8927` | `toolbar/link-button` (the Link button's four states) pure, `parse-bpm` public; table |
| `1c610977` | `vibe-pads/now-text` takes the cue's label, public; table |
| `2ec27ac5` | `zone-map-pads/chip-tooltip`, `cycle-tooltip`, `pattern-pads/tooltip` public; tables |
| `d30a7eca` | `step-grid/paint-event` pure; the intra-cell UI test fires 3 motions, not 100 |
| `30224f12` | `drag-drop-cell/payload-of` pure; table |
| `5a6a3664` | grid UI: fewer fired drops; `cells-grow` at two sizes, not three |
| `bb45d85b` | `subs/connection-status-of` pure; the 20-row table calls it directly |
| `1918e770` | clipboard UI: one paste agreement per path |
| `55baf183` | add-on install UI test: one restart, not three |
| `998392d7` | deslop |

## The MIDI fix (D-3 a)

- `midi-settings/channel-filter-event`: a list of channels 0–15 → `{:event/type :input/midi-set-channel-filter :channels #{…}}`; blank → `:channels nil` (all channels); any bad, out-of-range or missing channel (`"16"`, `"-1"`, `","`, `"1, x"`, `"1, 16"`, `"1.5"`) → nil, so `commit-field` puts back the filter that is set. It commits on focus loss now too.
- Numbering: the field shows MIDI's wire numbering, 0–15 (its hint says "0-15"), and that is what was kept. **Owner question below:** the pads' binding labels (`trigger-bank/binding-label`) say "MIDI Ch 1" for wire channel 0.
- `:input/midi-set-channel-filter` returns `{}` for an empty set.
- Red first: `midi-settings-test/channel-filter-field-commits-a-channel-list-test` (no commit field: 4 fails, 7 errors) and `input-test/midi-channel-filter-takes-channels-or-all-test` (`#{}` and `[]` applied: 2 fails) on the old code; both green after.

## Tests added

- `views.components.commit-field-test`: `commit-dispatches-the-event-or-puts-the-text-back-test`, `settled-text-puts-back-what-the-app-applied-test`, `parse-whole-test`, `parse-port-test`
- `views.components.midi-settings-test/channel-filter-field-commits-a-channel-list-test`
- `events.handlers.input-test/midi-channel-filter-takes-channels-or-all-test`
- `views.toolbar-test`: `link-button-follows-the-link-status-test`, `parse-bpm-takes-a-positive-finite-tempo-test`
- `views.components.vibe-pads-test/now-text-says-what-a-pad-plays-test`
- `views.components.zone-map-pads-test`: `chip-tooltip-says-what-a-press-does-test`, `cycle-tooltip-says-what-the-cycle-does-test`
- `views.components.pattern-pads-test/tooltip-says-what-the-style-does-then-its-controls-test`
- `views.components.step-grid-test/paint-event-only-for-a-new-cell-test`
- `views.components.drag-drop-cell-test/payload-of-reads-the-board-or-its-own-sources-drag-test`
- Converted: `subs-test/connection-status-follows-published-projector-states-test` calls `connection-status-of` (the context stays in `connection-status-says-why-nothing-streams-test`)

## Shrunk tests: what now holds each removed assertion

| Test | Removed | Now held by | A src change that fails it |
|---|---|---|---|
| `settings-test/port-field-takes-only-a-port-test` | bad ports "abc", "0", "70000", "" each twice | `commit-field-test/parse-port-test`, `osc-settings-test/port-field-commits-a-port-test` | `parse-port` taking 0 or 65536 |
| `settings-test/midi-channel-filter-commits-test` | blank → all channels (one Enter) | `midi-settings-test/channel-filter-field-commits-a-channel-list-test` | blank returning nil (put back) instead of `:channels nil` |
| `modulator-editor-test` (2 typed-number tests) | 3 of 4 bad texts each | `modulator-handlers-test/update-static-value-commits-only-a-number-test`, `keyframe-handlers-test/update-param-commits-only-numbers-to-numeric-params-test` | either `:text` branch skipping `h/parse-number-text` |
| `toolbar-test/bpm-commits-on-focus-loss-test` | "fast", "0" | `views.toolbar-test/parse-bpm-takes-a-positive-finite-tempo-test`, `cue-timing-test/tempo-is-a-finite-positive-bpm-or-nil-test` | `parse-bpm` without `cue-timing/tempo` |
| `step-grid-test/intra-cell-motion-dispatches-nothing-test` | 97 of 100 motions (63 offsets ≤ 4 px from the centre, one case) | `paint-event-only-for-a-new-cell-test`, `routing.step-grid-test/cell-at-test` | `paint-event` dropping its `not=` |
| `grid-test/hidden-cell-drop-requires-its-live-source-test` | text-only and files-only drops; 3 of 4 bad boards; a board's move with no gesture source | `payload-of-reads-the-board-or-its-own-sources-drag-test`; text and files take the same `has-payload?` branch as the other grid's type, which stays | `payload-of` reading the origin for a non-string board |
| `grid-test/cells-grow-with-the-window-test` | the 1200×800 size | `grid-tab-test/cell-size-test`, `label-size-test` | `cell-size`'s share maths |
| `clipboard-test/paste-button-and-shortcut-agree-test` | the projector chain's two agreements | `state.clipboard-test/list-type-test` (`[:projector-effects id]` → `:item-effects`), `subs-test/can-paste-test`; `copy-lights-the-same-chains-paste-test` still pastes into a projector chain | `list-type` giving projector chains another type |
| `clipboard-test/paste-is-a-maybe-before-the-first-copy-test` | the projector chain, a second cell | `subs-test/can-paste-test` ("nothing copied: every Paste is on") | `can-paste?` off for a nil slot |
| `clipboard-test/menu-paste-agrees-with-the-clipboard-test` | a second cell's menu (the same component) | the first cell's check stays | — |
| `clipboard-test/lists-refuse-each-others-items-test` | the effects grid's chain taking an item's effect | `paste-button-and-shortcut-agree-test` (effects pasted there), `accepts-strict-types-and-conversions-test` | `accepts?` refusing `:item-effects` for `:item-effects` |
| `addons-settings-test/install-button-installs-and-shows-pending-test` | a refused jar's restart, a cancelled pick's restart | the refused jar end to end (the effect, `:addons/install-failed`, the notice, nothing written): `events.core-test/install-effect-dispatches-failed-for-a-bad-jar-test`; its handler alone: `addons-handlers-test/install-failed-shows-error-test`; `cancelled-pick-does-nothing-test`, `output.addons-test/install-writes-a-pending-jar-test` | `install!` without its API check |

## Times (s)

CI is Linux, run 48007269405 (`combined-sorted.tsv`). Local is this Mac (mac-arm) with 4 other lanes running: load ~60, 6 busy JVMs, so these numbers aren't evidence. Where I ran the old test in the same session, it's shown as old → new.

| Test | CI before | Local after (old → new) |
|---|---|---|
| `port-field-takes-only-a-port-test` | 2.916 | 2.019 |
| `midi-channel-filter-commits-test` | 0.835 | 1.270 (now: one Enter plus one put-back) |
| `inactive-modulator-field-stores-a-typed-number-test` | 3.140 | 2.103 |
| `keyframe-field-stores-a-typed-number-test` | 2.696 | 1.586 |
| `bpm-commits-on-focus-loss-test` | 1.633 | 1.429 |
| `intra-cell-motion-dispatches-nothing-test` | 4.717 | 1.864 |
| `cells-grow-with-the-window-test` | 6.623 | 8.994 → 5.945 |
| `hidden-cell-drop-requires-its-live-source-test` | 2.059 | 3.426 → 2.219 |
| `paste-button-and-shortcut-agree-test` | 3.253 | 4.300 → 2.736 |
| `lists-refuse-each-others-items-test` | 2.524 | 3.378 → 2.759 |
| `paste-is-a-maybe-before-the-first-copy-test` | 1.753 | 2.164 → 1.460 |
| `menu-paste-agrees-with-the-clipboard-test` | 1.700 | 1.981 → 2.013 (unchanged in effect) |
| `install-button-installs-and-shows-pending-test` | 4.079 | 3.798 → 2.873 |

## Tests run (all green)

- Unit: `commit-field-test`, `midi-settings-test`, `events.handlers.input-test`, `input.midi-test`, `views.toolbar-test`, `vibe-pads-test`, `zone-map-pads-test`, `pattern-pads-test`, `views.components.step-grid-test`, `drag-drop-cell-test`, `subs-test`.
- UI (headless): `settings-test`, `toolbar-test`, `modulator-editor-test`, `perform-test` (vibe pads), `step-grid-test`, `grid-test`, `clipboard-test`, `addons-settings-test/install-button…`, `djlink-settings-test`, `applied-value-test`, `rig-card-test` (the fit fields), `vibes-test/locked-vibe-options-and-name…` (commit-field's put-back after a refusal).
- kondo `src test scripts --parallel --fail-level warning`: 0 errors, 0 warnings. No reflection check: I touched no type-hinted directory.

## Deviations

- **`cells-grow` keeps two sizes, not one.** Nothing else checks that the tab measures again when the window grows (the measured wrapper has no test), so 1024×700 and 1680×990 stay and only 1200×800 goes.
- **The Link UI tests keep their tooltip asserts.** Those asserts are reads inside connect and drop flows that stay anyway, so cutting them saves no time. `link-button`'s table now holds every state.
- **Dispatching callbacks skipped** (`inline_edit.clj:38-41`, `timeline/header.clj:262-266` and `:322-325`, `custom_param_renderers.clj:417-420`, `dialogs/zone_pattern_editor.clj:70-72`). The MIDI one is done.
  - `inline_edit` and the take rename read the TextField's text, which a map event can't carry, and the header's click also sets the component's local state.
  - The event each one builds is a single `assoc`, and none of the 40 `dispatch!` stubs is for these.
  - Remove in the pattern window sends two events. Making it one needs a new event type, with its own show-lock and history entries.
  - The zone-selector combo edits a legacy param (`effects_coverage_test`: "read by nothing"). As a map event it would need ids as items and a nil guard in the shared `:chain/update-param` handler.
  - None of this is worth the risk. 05 F7's "same value" checks are in `tl`'s files.
- **Not edited (other lanes' files):** `perform_test` (now-text's UI rows), `zone_patterns_test` (the tooltip strings), `streaming_status_test` (the connection-status labels). Their asserts still pass. Shrinking them is ui-b's call.
- **Files outside the § 10 list that I edited** (no lane owns them):
  - `events/handlers/input.clj` and `input_test`: the empty-set refusal; a new var only, beside the MIDI tests.
  - `tabs/projectors.clj`, `djlink_settings.clj`: `parse-whole`.
  - `ui_test/modulator_editor_test.clj` is on my list.

## Left

- A description test of each `parse-whole` caller's `:on-commit` (fit fields, latency, step length): `parse-whole-test` holds the parse, but not each field's wiring.
- `timeline_editor_test.clj:722`'s drag-payload table (`tl`'s file) can now lean on `payload-of`.
