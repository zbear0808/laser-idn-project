# Review: structure of the whole diff, and lane `tools`

Read at `47950b0ad`, against `a80a38161`. **VERDICT: land after fixes** (finding 1; 2 and 3 are worth doing on the branch). No blockers.

## Findings

### 1 · Reload Styles hides a CSS edit from Reload App (should-fix, *Ran*)
`src/laser_show/dev/reload.clj:78` (`load-failure`), called from `src/laser_show/css/reload.clj:22`.

- **What's wrong:** `reload-all-styles!` now goes through `load-all!`, which stamps `!loaded-at` for each CSS namespace. Reload App then sees those files as unchanged, so it no longer reloads the views that depend on them. Before this branch Reload Styles used a plain `require` and left `!loaded-at` alone.
- **Who is hit:** views that copy a colour when they load: `views/status_bar.clj:49-51` (`css/red`, `css/accent-warning`, `css/text-secondary`) and `visual_editors/timeline/draw.clj:160`. Edit a colour, Reload Styles, then Reload App: "No code changes to reload", and these keep the old colour until a restart or an edit to their own file.
- **Probe:** with `css/theme.clj` as the only changed file, Reload App's plan is 122 namespaces (`status-bar` among them) before Reload Styles, and 0 after.
- **Fix:** stamp `!loaded-at` in `reload!` only, not in `load-all!`. Add the case to `reload_test`: a CSS file edited, styles loaded, `status-bar` still in the plan.

### 2 · The Add Projector form has a second copy of the driver fields (should-fix; checks 2 and 10, *Read*)
- **The view:** `idn-cells` and `idn-note` (`views/dialogs/add_projector_manual.clj:30-68`) repeat `driver-fields/grid-cells`: label, control and error, two grid rows a field. They differ in ids, prompts, widths and the event, and add the host warning. A change to how a field or its error looks now has two homes.
- **The reader:** which part of the form holds IDN's input, then `coerce-config`, is worked out in both `subs/projectors.clj:160-161` and `events/handlers/projector.clj:351-352`. They agree today. If they drift, Add is enabled and does nothing.
- **The tests:** the bad port and Service values are listed in `subs/projectors_test`, `projector_handlers_test` and `setup_dialogs_test`, and `driver_test`'s `coerce-field-test` already has the port rules.
- **Fix, small:** one pure fn, form and field specs → `{:config :errors}`, called by both. Keep the value rows in `driver_test`, one bad value in each of the sub and handler tests, and the one UI check.
- **Fix, whole:** keep IDN's typed text in the form's `:driver-config` too, and give `grid-cells` the warning. `idn-cells` and the form's IDN branches then go. This changes only the dialog's own state, not the rig shape D11 left alone.

### 3 · The held-arrow rule has two UI tests in one file (should-fix; check 10, *Read*)
`ui_test/canvas_interaction_test.clj:67` (the coalesce-key row) and `:395` (`a-held-arrow-key-is-one-undo-step-a-point-test`). Both check that two plain arrows share a key. The second mounts Corner Pin for the two cases the first lacks: Tab and a click start a new run.
- **Fix:** add Tab and a press to the row at `:67`, whose canvas is a bare one, and delete the deftest. `open-square-editor!` folds back into `open-dial!`, and one reach into the private `world-to-canvas` goes.

### 4 · A UI test repeats the paste rule (nit; check 10, *Read*)
`ui_test/cue_chain_list_test.clj:188`. "Paste goes to the end when the selected item is gone" is in `item_tree_test` and `list_handlers_test`. Only the view's part is new here: no "1 selected", Delete disabled, Escape is BLACKOUT.
- **Fix:** paste once, undo once, check those three. Drop the `:once :again` loop and the last paste.

### 5 · `fake_dac_test.clj:31` tests a helper that can't make a test pass wrongly (nit, *Read*)
A port clash turns a test red, never green, so AGENTS.md § Testing gives it no test. It also reaches `#'fake-dac/free-port`. **Fix:** drop it.

### 6 · `events/core.clj` goes from 997 to 1,001 lines (nit now, plan item; check 1, *Read*)
The seam is its 48 `effect-*` fns. The file ones (project, recent, settings, rig, recovery, cell, ILDA, MIDI; `:165-262` and `:564-667`) could move to `events/effects/files.clj`. Some call `event-handler`, so they would need it passed in, or there is a require cycle.

### 7 · `live-selection` over `list-ui-state` is written out at five view sites (nit; check 2, *Read*)
`list.clj:458`, `cue_chain_editor.clj:200` and `:206`, `effect_chain_editor.clj:64`, `tabs/projectors.clj:613`. All agree. The next list view can call `subs/list-ui-state` and miss it, which is how the Projectors tab was missed at first. **Fix:** a sub that takes the id and the items, and say in `list-ui-state`'s docstring that its ids can be stale.

### 8 · Small copies (nit, *Read*)
- **"May this window write":** `settings_autosave.clj:17` reads `[:rig-file :read-only?]` itself, beside `rig-autosave/writable?`.
- **"Cells a held key switched on":** read from the activations in both `state/persistent.clj` (`held-switches-off`) and `vibes/refs.clj` (`fx-owners`).
- **The spatial canvas's mapping:** three test files call the private `world-to-canvas`, and `compact_editors_test.clj:157` works it out again. Making it public would serve all four.
- **Bare-key claims:** `ui_test/timeline_editor_test.clj:125-127` lists keys that `the-canvas-keeps-only-the-bare-keys-it-uses-test` now derives. One claimed key is enough there.

### 9 · Two docstrings say more or less than is true (nit, *Read*)
- `common/app_dirs.clj:5` calls `laser-show.app-dir` "the one switch that keeps a run off the user's files". The shows folder doesn't move with it: Open and Save As still start in the owner's `Documents/LaserShow`. Nothing is written there unless someone picks a file.
- `ui_test/fixtures.clj:187` still says "temp rig and add-ons folders".

## The new `deftest`s

The diff has 22 new names: 7 replace an old test, 15 are net new.

| Test | Say |
|---|---|
| `a-held-arrow-key-is-one-undo-step-a-point-test` | a row at `:67` of the same file (finding 3) |
| `a-fake-dac-has-a-port-the-os-never-hands-out-test` | drop (finding 5) |
| `a-selection-undone-is-not-shown-and-paste-still-adds-test` | keep, trimmed (finding 4) |
| `enter-on-an-untouched-blank-name-changes-nothing-test` | could be a first step of `enter-renames-a-chain-once-test`: same dialog, same undo count |
| `a-test-files-pattern-flags-every-test-of-a-file-it-matches` | could be a `testing` block in `tests-with-machinery-rank-by-seconds-times-their-pure-share`, with a pattern in the fixture's config |
| `live-selection-test`, `a-selection-of-items-that-are-gone-is-none-test` | keep: the rule, then one check for each handler that reads it |
| `the-safety-tests-are-those-check-trailers-names`, `a-failure-that-does-not-come-back-still-fails-the-walk-test`, `mouse-helpers-land-where-they-say-test` | keep: each guards a check that could pass wrongly |
| `an-editor-closes-when-its-cell-goes-test`, `a-cue-plays-until-every-hold-on-it-is-let-go-test`, `clip-commands-take-the-picked-clips-alone-test`, `a-failing-step-stays-failing-until-it-works-test`, `the-canvas-keeps-only-the-bare-keys-it-uses-test` | keep: contract tables, or a rule nothing else tests |
| the 7 replacements | keep |

## Can a run touch the owner's files?

**No new way found** (*Read*).
- The test runner, warm runner, probe, UI gallery, `ui-walk` and `with-app` all set `app-dir` through `isolate!`; the jar smoke sets it itself, and `launcher-smoke` passes it.
- The rig, recent shows, settings, add-ons and logs all come from `app-dirs`. `laser-show.addons-dir` still overrides the add-ons folder, on purpose.
- The scorecard's child JVM is given the parent's `app-dir`.
- Nothing outside `plans/` names the three removed properties. They are now ignored without a word, so an old command with `-Dlaser-show.rig-file=…` and `start!` would open the owner's rig. The skill and docs are updated.
- A REPL with no `app-dir` is as before: `start-test!` reads and writes none of these files, `start!` uses the owner's.

## Also checked in `tools`, no finding (*Read*)

- **CI:** the OS-specific step's `-i` and `-e` add to the alias's own excludes, and its times file matches the upload pattern.
- **Audits:** both read the same safety pattern, and a test ties it to `check-trailers`.
- **Ceiling walk:** only the reporting changed; no expected value, tolerance, seed or trial count.
- **Fake DAC:** the ports are outside the default ephemeral ranges of all three systems.
- **REPL helpers:** `(start)`, `(stop)` and the style helpers follow `app/running?`.

## Checks with nothing to report

No new `or` default, hand-made finite check, wrong-way require or pass-through layer. `cut-voice`/`stop-voice` and `pass-to-keys`/`pass-on` look like pairs of copies but each differs for a reason.

**Files over 1,000 lines the diff created or grew:** `events/core.clj` (997 → 1,001), and the tests `projector_handlers_test` (2,109), `timeline_handlers_test` (2,075), `show_clock_test` (1,813), `ui_test/timeline_editor_test` (1,594), `modulator_editor_test` (1,082). `testfx.clj` shrank to 1,009.

**Ran:** one headless probe behind slot 1 (finding 1). No test namespace, lint or suite.
