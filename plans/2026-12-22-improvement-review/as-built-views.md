# Improvement review 2026-12-22 · Wave 1 · views: as built

**Branch:** `improvement-review/views`   **Items:** 1.13, 1.5, 0.2, all built

## Commits

| Commit | Item |
|---|---|
| `cca02cbd` | 1.13: click, Alt-click, double-click, and the Master |
| `c667df64` | 1.5: renames, and the sole selected effect |
| `21934295` | 0.2: the render sweep and three readers |
| `fe847e27` | 1.13: the Effects tab's hint says the Master always runs last (the integrator's addition; true once frames' 1.1 is merged) |

## 1.13

- `grid_cell.clj` `click-action` decides from the button, the count, Alt and whether the cell is filled. The Alt press is also ignored by a While-held cue's pad (`:grid/pointer`).
- **An empty cell still opens its editor on a double-click.** 01 M1 says "remove the count-2 branch", but D1 is about a filled cell, and on an empty one the first click only selects. The Effects hint says "Double-click an empty one to start".
- A quick second tap on a filled cell, within the OS's double-click time, now does nothing. That is D1's answer, and it also means a cell can't be tapped faster than that with the mouse. A While-held cue still plays from every press.
- The vibe picker's cells have no editor, so each click of a double-click counts there, as before.
- A click leaves a cell on when it holds an enabled Master, alone or beside other effects. It can still switch one on. The box in the editor is labelled **Active**, not On; the tooltip and README use that name.
- On some Linux desktops the window manager takes Alt-click. Right-click works there.

### What else can switch the Master off (*Read*, not changed)

- A key, MIDI, OSC or gamepad binding on its cell: `:effects/toggle-key` toggles it, and a Momentary binding switches it off on release (`events/handlers/triggers.clj`).
- A vibe whose FX set holds it: the vibe switches it on only if it was off, then off again when the look or FLASH ends (`vibes/engine.clj` `switch-on`, `switch-off`). A save while such a vibe plays writes it off (`state/persistent.clj` `vibe-switches-off`).
- In the editor: unticking or deleting the Intensity effect, or changing its fader.
- Clear Cell, or a paste or file dropped onto the cell.

## 1.5

- `text/own-name` is the one rule for an item's own name: text, and not blank. The lists, the calibration chain and its "Edit:" heading, and the timeline's clips use it.
- `:get-item-name` gives a list's rename field the plain name when its label says more. Enter without typing now closes the field like a click away does, with no undo step.

## 0.2

- `test/laser_show/views/open_render_sweep_test.clj` opens each bad value and mounts the screens that show it, with the item, effect, clip or track selected. The fixture moved out of `open_sweep_test.clj` to `test-support/open_sweep.clj`, unchanged.
- It found one fault 01 missed: a bad `[:config :preview :grid-layout]` stopped every tab that shows the preview. `subs/preview-grid-layout` now reads the default.
- It adds roughly as much to a unit run as `open-sweep-test` does (both ran on a busy machine, so no figure).
- **Not swept:** a show's `:timeline/length`, which still throws in `timeline/layout.clj`. See below.

## Requests for other lanes

Both were applied here together, with the exclusion removed, and reverted: the sweeps and the `keyframe`, `timeline`, `shows-test` and `persistent` tests passed (679 tests).

1. `timeline/model.clj` (no lane owns it): Open drops a length that isn't finite. Reading it in `effective-length` instead breaks `length-beats-reads-a-finite-length-or-0-test`. With it, delete `show-length?` and its `remove` from `open_render_sweep_test.clj`, and "A show's :timeline/length isn't swept." from its docstring.

```diff
diff --git a/src/laser_show/timeline/model.clj b/src/laser_show/timeline/model.clj
index 92d4fe3b..34197917 100644
--- a/src/laser_show/timeline/model.clj
+++ b/src/laser_show/timeline/model.clj
@@ -497,6 +497,8 @@
            tracks3 (if (empty? by-track) tracks2 (widen-spans tracks2 items' by-track))]
        (automation/without-stale-off
         (cond-> cue-chain
+          (and (some? (:timeline/length cue-chain)) (nil? (cue-timing/finite (:timeline/length cue-chain))))
+          (dissoc :timeline/length)
           (not (identical? tracks0 tracks3)) (assoc :tracks tracks3)
           (not (identical? items items')) (assoc :items items')))))))
```

2. `animation/keyframes.clj` (frames): Open gives a keyframe with an unreadable position 0.0. The timeline already draws one at 0 %, but an edit of that animation still sorts by the stored value in `events/handlers/keyframe.clj` and can throw (*Read*).

```diff
diff --git a/src/laser_show/animation/keyframes.clj b/src/laser_show/animation/keyframes.clj
index 6700b19f..7f89f3b9 100644
--- a/src/laser_show/animation/keyframes.clj
+++ b/src/laser_show/animation/keyframes.clj
@@ -58,6 +58,15 @@
     (merge km (select-keys default-config bad))
     km))
 
+(defn- positions-filled
+  [km]
+  (if (vector? (:keyframes km))
+    (u/update-same km :keyframes
+                   (partial u/mapv-same #(if (or (not (map? %)) (cue-timing/finite (:position %)))
+                                           %
+                                           (assoc % :position 0.0))))
+    km))
+
 (defn filled
   "x with every keyframe animation in it given default-config's value for a
    setting it lacks or holds as a value no edit makes: what a saved file
@@ -67,7 +76,7 @@
     (map? x) (let [x (u/update-vals-same x filled)
                    km (:keyframe-modulator x)]
                (if (map? km)
-                 (u/update-same x :keyframe-modulator settings-filled)
+                 (u/update-same x :keyframe-modulator (comp settings-filled positions-filled))
                  x))
     (vector? x) (u/mapv-same filled x)
     :else x))
```

## Tests (all pass)

- Unit: the grid, effects, vibe, show-lock, recording, views, list, timeline, keyframe, preview, subs, projectors, both sweeps and comments tests. No full suite.
- Headless UI, last run on the final code: 207 tests, 0 failures (grid, chain lists, item effects, calibration, preview, rig strip, projectors layout, main window, timeline editor, modulator editor, compact editors). `vibes-test`, `keys-test` and `zones-test` ran green before the 0.2 commit.
- kondo on `src test`: 0 warnings. Reflection: at its baseline.
- Red runs are in the commit bodies.

## Deviations

- `events/handlers/effects.clj`, `events/handlers/grid.clj`, `subs.clj` and `README.md` were edited as the grid's click handlers, the views' subs and the help text.
- At 13:12 this lane's `git stash` crossed the state lane's. `grid.clj` was restored from `09db0b69`, that lane's `events/core.clj` change was dropped here unmerged, and the tests run in between were run again. `stash@{0}` ("views lane: grid.clj…") is a leftover copy of what `cca02cbd` holds.
