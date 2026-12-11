# Verify B: verdicts (code at e842569c, worktree HEAD 7993635d, which adds only plan files)

Verifier: fresh reviewer. Read-only. I ran one /tmp probe (`/tmp/verifyb/p.clj`, plain `clojure -M`) and nothing else.

## 1. 05 L1: `app/stop!` on an interrupted thread throws out of `events/flush!` (**confirmed**)
- `app.clj:320-327`: `show-clock/stop!`, `gamepad/stop!` and `stop-streaming!` (drain!) all run before `(events/flush! 1000)`, and all of them set the interrupt flag again on purpose (`common/worker.clj:38-45`, `output_runtime.clj:439-447`, `gamepad.clj:140`). `events/core.clj:1109-1111` is `(deref p timeout-ms false)` with no catch, and `stop!` has no try around it. Everything after it is skipped: `release-devices!`, `events/retire!`, `learn/retire!`, `stop-rig-file!` (which runs `rig-store/unlock!`), `dispose-gesture-alarm!`, `set-dispatch-fn! nil` and `guard-writes! nil`.
- Probe (*Ran*): on an interrupted thread, an undelivered promise gives `[:threw false]` and a delivered one also gives `[:threw false]`. So it throws, and the flag is cleared.
- The rig-store copy (`state/rig_store.clj:300-305`) catches only `TimeoutException`. Probe: `FutureTask.get` on a future that is **already done** returns normally on an interrupted thread, but a pending one throws. `flush!` waits on a task it has just submitted, so in practice it throws. `app.clj:279-286` catches that as `Exception`, logs it, and still unlocks. Only the flag is lost, as the report says. Read/Ran.

## 2. 05 L2: `!drivers` is a plain `def` (**confirmed**; the path is wrong)
- `output/driver.clj:43` is `(def ^:private !drivers (atom {}))`, and `:449-451` puts back only the IDN and LSPS drivers. The reload code is at `src/laser_show/dev/reload.clj:18-24`, not `dev/reload.clj`. It excludes only `laser-show.state*`, so `output.driver` is reloaded. Add-on state (`:addons/loaded`) lives in app state, which a reload keeps, so the app still thinks the add-ons are loaded while their drivers are gone. Read.

## 3a. 01 F5 `:step-on` (**confirmed**; it can only come from a hand-edited or bad file)
- The readers disagree as the report says: `zone_pattern_editor.clj:46` reads a non-keyword as `:clock`. `zone_remap.clj:100-107` uses `"hit"` as a pulse key, so the count is 0 and the pattern stands still. `zone_patterns.clj:159-163` and `:185` print `(name "hit")`.
- No reader or migration normalises params. Grepping `step-on` in `src/laser_show/state` finds nothing, the code has no malli or spec validation, and the UI choice always sends keywords.
- Something the report missed: `:step-on 5` (a number) makes `(name 5)` throw in `rate-text` and `cycle-rate-text`, which `describe` calls. That is a display path, not a per-tick one. Read.

## 3b. 01 F4 ruler rounding (**overstated**)
- The functions are copies, but no user can see them disagree. `layout.clj:338` calls `bar-beat-label` only with `b = (Math/rint beat)` (`:326`), a whole beat, and on whole beats floor and round give the same result. Only `recording.clj:446` gets a fractional input (the brace end).
- Merge them on **floor**. With a brace end of 7.5, rounding says "before bar 3" (beat 8), which is past the brace; floor says "2.4", which is correct. `beats-per-bar` being defined twice is real. Read.

## 4. 02 F3: projector name read four ways (**confirmed**, and a user can reach it)
- `rig.clj:112-116` falls back to the id when the name is blank or not a string, and `safety_guard.clj:33-37` is an identical copy. `subs.clj:676`'s `(or (get-in names [id :name]) (name id))` passes `""` through, giving `": <error>"`. `projectors.clj:581` gives `"CONFIGURE: "` when the name is blank or missing.
- Reachable from the UI: clearing the Name field (`projectors.clj:176-185`) sends `{:name ""}`, and `handle-projectors-update-settings` (`events/handlers/projector.clj:318-338`) filters blanks from `:host` but not from `:name`. Read.

## 5a. 06 F1: `:min-width :use-pref-size` (**confirmed, but the effect is overstated**)
- The label has it in 3 of the 8 rows: `parameter_controls.clj:380` (ref-list), `:469` (map-list) and `:523` (step-list). The report says `:470` and `:524`, each one line off. It is missing at `:161`, `:218`, `:442`, `:546` and `:564`, and also in the colour row at `:327`.
- Every label has `:pref-width label-width`, so a label longer than that width is ellipsised in **all** rows. The difference only shows when the h-box is squeezed below its preferred width. Read.

## 5b. 06 F9: MIDI "Enabled" check box (**confirmed for the stale event; the refusal half is overstated**)
- `midi_settings.clj:81-86` decides the event from the `enabled?` it last rendered. Two toggles before a render both send `:input/midi-enable`.
- Nothing refuses that event today: `handlers/input.clj:88-95` always writes, and `show_lock.clj` `blocked-events` does not list it. So "the box isn't put back after a refusal" is hypothetical, though `applied-control` is still the right fix. Read.
