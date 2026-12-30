# Test audit 03: the rest of the new tests

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

*Ran* = I broke `src/` in a scratch copy and saw the named tests go red. *Read* = by reading only. Paths are under `test/laser_show/`. CI seconds are run 52704047626, as Linux + Windows + macOS for UI tests.

## 1. Summary

- **Read in full:** the 74 new tests in my part (1,129 lines), and the `src/` behind the features that landed. I also looked through most of the assertions added to old tests in the same areas. The other new tests in `added.txt` are agents 01 and 02's; I list a few borderline ones in § 4.
- **These tests are good.** 59 of the 74 are useful as they are, 11 shrink, 2 fold into others, 1 needs a line more (§ 3.1) and 1 goes (`built-in-show-plays-test`).
- **Could go:** about **85 lines net** and about **25 to 30 s** of CI per push (estimated), almost all of the time from the side panels' UI tests. The 9 to 11 s in `examples_test` is agent 04's finding 1; I confirm it with a run (§ 2, F2).
- **The last review's cuts hold.** Six breaks of cut rules each turned the replacement red (§ 3.3).
- **Nothing is broken outright.** One test passes when the thing it watches does nothing (§ 3.1), and one rule of the side panels has only a UI test (§ 3.2).

## 2. Findings, largest first

**F1. Side panels: one component, dragged and toggled in many UI tests. Shrink. High (time).**
`ui_test/resizable_panels_test.clj` (26.5 s on macOS, 9.1 on Linux, 9.9 on Windows) and `projectors_layout_test.clj:221` (5.7 + 1.8 + 1.9 s). All panels are one `side-panel` component; `state/panels_test` holds the sizes, limits, layout and keys, and `events/ui_handlers_test` holds what is stored.

| Part | Change | Lines | Seconds (est.) |
|---|---|---|---|
| a. `^:os-specific` on the whole namespace (:1) | Tag `shortcuts-test`, `a-small-window-…` and `the-preview-makes-room-…` only. `every-edge-…` and `hide-and-show-test` fire mouse events straight at the node (`fire-drag!`), so the OS decides nothing in them | 0 | 15.6, macOS |
| b. `every-edge-drags-stays-and-resets-test` :61, five panels | Keep `:zones/groups`, and add `:main/preview`, the only one stored as a share. Drop the other four: `hide-and-show-test` drags a right-hand panel already. This fits 05's F5, which wants the preview row so that `grid_test`'s split test can go | -2 | about 3 |
| c. `shortcuts-test` :156, eight tab rows | Keep `:zones` B and `:projectors` J, then the text field and the two editors, which need a real scene. The rest is the `places` table. `menu_bar_test`'s `show-preview-hides-…` presses Shortcut+Alt+B already. **First add the row in § 3.2** | -6, +2 | about 5 |
| d. `dragged-inspector-edge-stays-test` :221 | Drop "nothing kept while held", the undo and unsaved checks, and the trip to another tab. Keep the drag, "another laser selected: it stays", and the double-click with the strip's extra room, which is `:keep-rest-limits?` and only here | -10 | about 3 |

Stays for "not an edit": `panel-size-is-this-machines-setting-test`. *Read*, except c's gap, which is *Ran*.

**F2. `state/examples_test.clj`: the examples are read again in each test. Agent 04's finding 1. High, *Ran*.**
With a `memoize`d reader in every test but `every-example-ships-…` (which must read for itself), every test in the file still passed, and `fits-the-grid`, `round-trip` and `default-show-cues-…` fell to almost nothing. So sharing doesn't lose the ILDA store's contents between tests. The new `every-example-ships-…` (3.0 s) is useful: it alone sees a file nobody plays.

**F3. `clipboard_test.clj:72` `a-copied-effect-keeps-its-keyframes-test`. Fold. Low, *Read*.**
22 lines. Copy and paste carry the effect map whole; `paste-regenerates-ids-at-every-depth-test` and `system-text-round-trip-test` hold that. Put the keyframe map into the round-trip test's effect (about 3 lines). It was written as a pin of "what copy does today" before the keyframe editor changed (`4671c4408`), and that work has landed.

**F4. `builtin_show_test.clj`: tests that repeat the show's data. Shrink. Low.**
- `each-track-is-one-place-test` :53 (9 lines): track names, targets, "no clip target", "no steps" and the Reroute's table are the file's own values. Keep "no track targets `:crowd`" and "no track is empty", as two lines in `ships-one-named-show-test`. *Ran*: with the Reroute's table emptied, `reroute-sends-…`, `dark-only-…` (3) and `every-clip-draws-…` (6) went red beside it.
- `reroute-sends-graphics-to-the-center-test` :71: keep the first assertion. The other two (6 lines) test how routing treats any show. *Read.*

**F5. `ui_test/shows_tab_test.clj:108` `built-in-show-plays-test`. Drop. Med, *Ran*.**
11 lines, 1.8 s. `bare-list-opens-and-plays-test` in the same file holds the list, the count and the double-click. *Ran*: New no longer brings the shipped show; three `builtin_show_test` tests and `default-show-round-trips-test` went red.

**F6. `events/lead_test_handlers_test.clj`. Shrink. Low.**
- Show lock, :68-73 (6 lines): add `:lead-test/use` and `:lead-test/use-default` to `show_lock_test`'s `structure-edits`, if its "a real edit" check can take a computer setting; if it can't, leave these lines. *Read.*
- :36 and :37: "streaming" and "no laser with a buffer" are `why-not-test`'s rows. Keep one. *Ran*: `why-not` ignoring streaming turned both files red; the handler ignoring `why-not` turned both rows red.

**F7. `output/lead_advice_test.clj:36-41`. Drop the property. Low, *Ran*.**
6 lines. It works the margin out again with the code's own formula, below a table of 11 rows. *Ran*: a margin of a third instead of a half turned five table rows red, and the property.

**F8. `services/warm_up_test.clj:157-161`. Drop. Low, *Ran*.**
5 lines: "started while output is wanted, it plays nothing". `buffer_calibration_test/no-number-test` :103-104 checks the same line of `dry-run/start!`. *Ran*: `output-wanted?` always false turned both red. The first half stays: it checks that the rig streams while the dry sessions still close.

**F9. `services/frame_concatenation_test.clj:115-121`. Drop. Low, *Read*.**
7 lines count the joins with `with-redefs` on a private fn. `56e0ba1db` lowered `:tick-show-plain` and added `:tick-layers` to the scorecard for this. I didn't run the scorecard, so break the join there first. The walk above it stays.

**F10. `profiling/jfr_profiler_test.clj:58-61`. Drop. Low, *Read*.**
4 lines: "an event that can't be made". The four events' names and fields are constants in `jfr_profiler.clj:27-41`, so nothing can produce it, and the test has to call the private `kind`. Keep the guard, which is one `catch`.

## 3. Broken or missing

**3.1 `warm_up_test.clj:129` `the-rigs-own-addresses-get-nothing-test` passes when nothing plays. Med, *Ran*.**
With no laser given a dry session at all, it stayed green while four others in the file went red. It also stayed green when `dry-config` handed the host on, since the loopback session replaces it. It does go red when the loopback session uses the given address, as `loopback_test` does. So it catches nothing alone. I'd keep it, because the harm is light before anyone pressed Stream, and add one line: the rig's `warm-up/output-kinds` are IDN and LSPS.

**3.2 A panel that no shortcut or button reaches. Med, *Ran*.**
Taking `:vibes` out of `panels/places` left `panels_test` and `ui_handlers_test` green, because `toggle-panel-finds-the-windows-panel-test` loops over `places` itself. Only the UI's `shortcuts-test` has the row. Add to `every-panel-is-whole-test`: the panels with a `:title` are exactly those in `places`. *Ran*: written as its own test, it passed on HEAD and went red on that change.

**3.3 The last review's cuts.** *Ran*, one break each:

| Break | Red |
|---|---|
| `set-sync`, driver config, add form, enable device and step toggle left out of the lock | `locked-blocks-structure-edits-test`, all five |
| Open Recent asks nothing and ignores a recording | `unsaved-changes-and-recording-guard-test` |
| Cancel leaves the rename open | `rename-lifecycle-test` |
| the status loses `:effect-points` | `projector-status-carries-the-load-test` |
| every status band has the same tone class | `status-band-tone-classes-test` |
| a spiral ignores Turns | `every-preset-param-changes-output-test`; `effects_pin_test` stayed green, as 03 F1 said |

**3.4 `app/start!`'s wiring has no test.** Low, *Read*. `app.clj:262` gives `output-runtime/open!` the fn that ends a dry run when Stream is pressed. The tests pass it themselves, so losing it in `app.clj` turns nothing red. The harm is a first Stream that competes with the warm-up for a moment, so I don't propose a test.

## 4. Verdicts

| Test | Verdict |
|---|---|
| **Buffer** `a-stall-reaches-the-result`, `a-dark-cue-is-no-stall`, `no-number` | useful: real engines, a fake queue. 4.2 s |
| `used-ms` | useful |
| `advice` | shrink (F7) |
| `why-not`, `progress`, `now-texts` | useful; the last has the bad-value rows |
| `result-texts` | useful: the words are the output |
| `one-run-at-a-time`, `using-a-result` | shrink (F6) |
| `test-this-computer-and-use-its-result` | useful: the one UI path, 11.2 s. Only test of "Use this computer's" on the card |
| **Warm-up** `dry-config-withholds-…` | useful |
| `output-kinds-are-what-the-rig-uses` | useful |
| `only-open-dry-is-called-and-nothing-shows` | useful: the main one |
| `the-rigs-own-addresses-get-nothing` | keep, and add a line: it passes when nothing plays (§ 3.1) |
| `output-wanted-ends-it-without-waiting` | shrink (F8) |
| `stop-leaves-no-thread` | useful |
| `a-dry-session-sends-a-real-ones-bytes-…` | useful |
| **First Light** `ships-one-named-show` | useful; takes two lines from the next |
| `each-track-is-one-place` | fold into it (F4) |
| `reroute-sends-graphics-to-the-center` | shrink (F4) |
| `one-split-of-the-rig-at-a-time` | useful, just: checks the data, not `src/`, but the exported score can break it |
| `dark-only-where-meant`, `every-clip-draws`, `fits-the-point-budget` | useful: a preset or effect change can break the shipped show |
| `built-in-show-plays` | drop (F5) |
| `every-example-ships-the-ilda-files-it-plays` | useful |
| **Panels** `every-panel-is-whole` | useful; add the row in § 3.2 |
| `drag`, `panel-px`, `layout`, `key-slot` | useful |
| `panel-size-is-this-machines-setting`, `toggle-panel-finds-…`, `panel-events-refuse-…` | useful |
| `every-edge-drags-stays-and-resets`, `shortcuts`, `dragged-inspector-edge-stays` | shrink (F1) |
| `hide-and-show` | shrink: the macOS tag only (F1) |
| `a-small-window-…`, `the-preview-makes-room-…` | useful |
| **Thumbnails** `only-the-wanted-thumbnail-renders` | useful |
| `cells-show-their-pictures` | useful: pixels, hover and timers need a scene |
| **Priority** `raise-asks-windows-…` | useful: CI runs it on Windows. Elsewhere it only checks nil |
| `raise-that-cannot-reach-windows-…` | useful |
| **Reload** `a-plan-reloads-…`, `a-restart-reloads-nothing`, `a-file-has-changed-…` | useful |
| **Flight Recorder** `events-need-no-setup`, `a-packet-event-names-…` | useful |
| `a-failed-event-never-throws` | shrink (F10) |
| **Warm runner**, all three | useful: a stale namespace would make a test pass wrongly |
| **Frame joins** `zones-merge-as-joining-pair-by-pair-does` | shrink (F9); the walk stays |
| `blanked-rgb-is-no-channel-at-least-1e-6` | useful |
| **From the last review** `every-preset-param-…`, `drag-lifecycle`, `rename-lifecycle`, `unsaved-changes-…`, `named-events-are-routed-branches`, `labelled-vibe-edits-…`, `lock-classifies-reordered-effect-targets`, `play-keeps-a-pad-show`, `paste-for-another-cue-…`, `unregistered-handler-…`, `target-routing-table`, `column-targets-restore`, `session-reset-clears-…`, `reroute-window`, `status-band-tone-classes` | useful |
| **Borderline with 01 and 02** `new-from-cue-converts-keyframes` | useful: the notice and undo are the handler's |
| `a-copied-effect-keeps-its-keyframes` | fold (F3) |
| `scrub-moves-its-show`, `a-tick-takes-the-newest-scrub-once`, `a-fixed-effect-has-no-keyframe-panel` | useful, read quickly |

**Assertions added to old tests:** useful where I looked. Most are rows in tables (`document_paths`, `settings_file`, `settings_autosave`, `multi_engine`'s lead).

## 5. Why they were written

| Kind | Commit | What asked for it |
|---|---|---|
| Once per caller, through TestFX (F1) | `659ae6b7f`, 2026-12-26, before the new rules | AGENTS.md then: "Every new workflow, dialog, navigation path or interaction that could regress gets a TestFX test". `resizable_panels_test` walks panels one by one, and `dragged-inspector-…` was the old divider's test, carried over |
| A UI test for new content (F5) | `0639c7be2`, after them | "A new workflow or dialog gets one TestFX test of its main path", read as covering a new show in an old list |
| Data repeated (F4) | `c5bef4118`, after | the commit's own layout, written down again. "Repeats a … list from `src/`" doesn't name `resources/` |
| A rule's cases at a second place (F6, F8) | `1c82deaba`, `a617969ff` and `9b79c95f6`, after | the show lock got its own check instead of a row; the second user of `dry-run/start!` tested its refusal again |
| Table and property for one formula (F7) | `08bf9cf15`, after | nothing |
| A pin that outlived its change (F3, F9) | `4671c4408`, after; `56e0ba1db`, just before | "A refactor's pin is deleted in the refactor's last phase" was there for the first, and wasn't done |

**Were the rules followed?** Mostly. The features since `f389dcbe6` put their cases in pure tests and have one UI test each. `a617969ff` even lists the break each of its tests catches. What nobody recorded is whether another test catches the same break: that is the step that would have stopped F5 to F8.

**Wording that would help:**
- In "What earns a test", "a label, default or list from `src/`" becomes "from `src/` or `resources/`".
- In the UI bullet, add: "New content in an existing screen, or another user of a shared component, isn't a new workflow. `^:os-specific` goes on the test that needs it, not on the namespace."
