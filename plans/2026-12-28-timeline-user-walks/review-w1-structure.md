# Review, wave 1: structure

Read at `b3c956c0d`, against merge base `d6a9b1f42`. The whole diff of `src`, `test`, `README.md` and `docs`, with the `quality-review` checks. Everything here is *Read*; no test was run.

**Verdict: LAND AFTER FIXES** (1 and 2). 3 is should-fix but can follow; the rest are nits.

## Should-fix

### 1. "Is this show really playing?" is still answered wrongly at one site, and the right answer is written three times
*Check 2: one reader at several sites, which disagree.* `src/laser_show/events/handlers/chain/core.clj:57`

The branch's first fix is that a show held by BLACKOUT, Stop or E-STOP still has an `:active-cues` entry but isn't playing. That is now written in:
- `events/handlers/timeline.clj:474`, `live-timing` (private)
- `events/handlers/shows.clj:504`, `(and (some? intent) (ex/playing? state))`
- `subs/timeline.clj:44`, `:held`

`marker-edit` still asks `playback/running?` of the bare entry. So with ◆ (write curves) on and the show held, the editor shows ▶, but moving a slider overrides the curve and sets no point. `value-edit`'s docstring promises a point when the show isn't playing. Escape is now BLACKOUT, so a held show with the editor open is an ordinary state. escape-blackout's As built names this site and leaves it; the diff set out to remove the misreading, so it belongs here.

- **Fix:** move `live-timing` to `timeline/shows.clj` (it owns `play-key`; `state.extractors` is already required there) and use it at `timeline.clj:490, 511, 517`, `shows.clj:504` and `core.clj:57`. The sub can stay: it reads through the context.
- **Test:** a "held" row in `timeline-handlers-test/a-stopped-edit-sets-a-point-at-the-marker-test` (`:1543`). The "playing" row of `an-edit-overrides-without-write-curves-or-while-playing-test` (`:1595`) sets only `:active-cues`, so it must set `[:playback :playing?]` true as well.

**Plan item, not for this branch:** `timeline/recording.clj:205`, `record-mode`, is another reader. It calls a show held by Stop `:stopped`, but one held by BLACKOUT `:playing` (`dark?`). The name suggests it's on purpose. Whether Record from a BLACKOUT should now match ▶ is worth one look; I didn't trace what it does.

### 2. The docs name a prop that no longer exists
`docs/VISUAL_EDITORS.md:309`

The `dialog-stage` section still lists `:claimed-keys`, a set. The prop is now `:window-keys`, a map of key id to a fn of the press. A dialog written from the doc would pass a prop that nothing reads, with no error. `:own-escape?` isn't listed, and it is the one a new dialog with a Cancel button needs. (`:55`, the canvas's `:claimed-keys`, is still right.)

- **Fix:** replace the bullet with `:window-keys`, and add one for Escape and `:own-escape?`.

### 3. A window with Cancel keeps Escape only if someone remembers a flag
*Check 2.* `src/laser_show/views/dialogs/common.clj:172`

Six dialogs say the same thing twice: `:cancel-button true` on the button and `:own-escape? true` on the stage (add projector, export, ILDA export, quantize settings, rekordbox import, zone group). All the non-modal ones have both today. The next one that forgets gets BLACKOUT on stage instead of Cancel. Only add projector and zone group have a test that would notice (`setup_dialogs_test.clj:195, 263`); dropping the flag from the other four turns nothing red that I found.

- **Fix:** let `handle-escape-key` stand back when the scene has a cancel button. A cancel button registers Escape in its scene's `.getAccelerators`, so the handler can look there (*from knowledge of JavaFX, not checked in 28*). The six flags go, and only the timeline editor keeps `:own-escape?`.
- **If that doesn't hold in 28:** keep the flag and add rows for the four dialogs to `ui-test.setup-dialogs-test`.

## Nits

- **4. `escape-in-the-bpm-field-turns-blackout-on-test` repeats a row** (`test/laser_show/ui_test/toolbar_test.clj:336`). `keyboard-trigger-test/escape-always-stops-test` (`:139`) already presses Escape in `#bpm-input` and waits for BLACKOUT. The only extra is that the focus stays in the field. Move that assertion there and delete this test.
- **5. The spinner's typing table is at two layers** (`applied_value_test.clj:104-107`, `number_spinner_test.clj:9-18`). "100", "abc", "0.5" and "1.33" over the same values are in both. The unit table should own the cases. TestFX needs one row per way out: "100" with Enter (it sends once) and "1.33" on leaving (no edit). Drop "abc" and "0.5" there.
- **6. The Loop button's rule is in three views** (`toolbar.clj:417`, `inspector.clj:425`, `now_playing.clj:124`). Each works out "can it loop", the words "Nothing to loop yet" and the disabled state. The enabled tooltips already differ: "Loop (on)", "Loop the show", "Loop (on)". loop-that-fits P2 touches all three, so a shared `loop-tooltip` can wait for it.
- **7. `latching/engages`'s docstring is behind** (`src/laser_show/events/latching.clj:22`). It lists a BLACKOUT press as a pad's or the toolbar's pointer or a bound input. Escape and the Transport menu now send `:vibe/press` too, and this is where someone checks that the panic key latches.

## Tests: do 702 lines earn their place?

Yes, but for nits 4 and 5, about 10 lines. Most are rows in existing vars. The new `deftest`s I checked against an existing test that the same change would turn red:

| New test | Keep? |
|---|---|
| `escape-blacks-out-in-every-window-test` | Yes. Five windows share `dialog-stage`, but each has its own focus owner and lists that could eat the key, and it is the owner's ruling |
| `ruler-menu-inserts-silence-test`, `time-menu-test` | Yes. One real-scene check, one table |
| `master-dark-test`, the `empty-message` rows, `a-master-at-zero-says-so-test` | Yes. Three different rules: the cause, the 500 ms, the wiring |
| `poses-test`'s `started` rows and the tick in `add-pose-at-the-marker-test` | Yes. The four windows are in the pure one, the handler has one |
| `track-menus-group-and-ungroup-test`, `loop-and-back-to-start-test`, `a-clip-past-the-end-test`, `the-masters-curve-shows-without-automation-mode-test` | Yes |
| `a-click-leaves-an-editable-spinner-test` | Yes, just. The BPM field's test covers only text fields |

## Checks with nothing to report

- **1,000 lines:** no `src` file crosses it. `timeline/model.clj` was over and grew 1434 → 1442. Test files over it that grew: `timeline_handlers_test` 1962 → 1994, `show_time_test` 1763 → 1773, `timeline_editor_test` 1468 → 1513, `modulator_editor_test` 1066 → 1077.
- **`or` defaults:** none new in a binding or an `:or`. `typed-value`'s `or` is a fallback chain.
- **Dependency direction:** no view or pure dir gained a handler or device namespace.
- **Copies between lanes:** `undo-filter`, `go-home!` and `draw-label!` are shared, not copied. The Escape handlers in `commit_field`, `number_spinner` and the browser's search differ in what they put back, so a helper would save little.
- **The editor's second Escape path** (`timeline_cue_editor.clj:122`) rebuilds the canvas's view from state, but the decision is one function, `escape-event`. It has to be made before dispatch for the latch to engage at the key press.
