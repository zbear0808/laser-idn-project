# As built: the `editor` lane

Branch `ableton-timeline/fix-editor`, base df9e9071d.

## Items

| Item | State |
|---|---|
| UI-B1, ruling 11 | Fixed, 01a7898e9. Folder effects have lanes, labelled "Folder · …", under a collapsed folder too. |
| UI-S5, ruling 11 | Fixed, 01a7898e9 and 7a7b40a63: lanes, dot and "+" menu read effects in groups. At the base, "+" threw a NullPointerException in the renderer for a track with an effect group. **An edit of such a lane writes nothing until the request below is done.** |
| UI-S3, S4, ruling 10 | Fixed, 01a7898e9. "−" always adds to `:hidden-lanes`. Show, "+" and Automate take it out again. A pass that records into a hidden lane leaves it hidden. |
| UI-S4, ruling 12 | Fixed, 14ec2c2bf. |
| S2, UI-S2 handler, ruling 8 | Fixed, 01a7898e9; the epsilon is `editor-defaults/simplify-epsilon` (S19). A time selection on another lane no longer cuts this lane's span (nit). |
| UI-S7 | Master lane UI tests: points and undo, copy, paste, delete, hide and show, Simplify from its menu, time commands. |
| Nit: ⌘C and ⌘V | Fixed, 2f6f88fb1: they act on a lane's time selection. For that, a lane's and a track's time selection now replace each other (01a7898e9). |
| Nit: weak tests | Split clicks the clip and checks where the cut fell; the browser test drops a preset on the canvas; Simplify is fired from the lane's menu. |
| S5, S8, S9, S10 here | Fixed, 7a7b40a63, with the `hit` binding in gesture.clj. |
| S14, S15, S16, S17 | Fixed, 01a7898e9: `show-lane` and `hide-lane`, one `envelope-row`, no `or` over `default-view` (now with `:audition`), four fns private again, `timecode` alias back. |
| S12 | Fixed: docs/VISUAL_EDITORS.md, with a paragraph on lanes. |

Also: the "+" and fold buttons are centred in their row, and the dot is no longer cut to "…" on a crowded header.

## Red first

- `layout-test`: 12 failures before the layout change.
- `a-lane-with-points-hides-until-it-is-shown-again-test`: every hide left the lane in view.
- `overlay-draws-a-fader-on-its-master-lane-test`: timed out waiting for a run on the lane.
- `copy-and-paste-act-on-the-automation-selection-test`: got `copy-region` and `paste-region`.
- `folder-effect-lane-test`, `master-lane-hides-and-shows-with-its-points-test` and `grouped-effect-lane-test` were written after the code, and run red with `src/laser_show` from the model lane's branch, which has the base's editor files.
- `one-time-selection-at-a-time-test` was written after its code and never run red.

## Red until the merge

Run on this branch alone:

- `timeline-handlers-test/simplify-automation-test`
- `timeline-automation-test/simplify-automation-menu-test`
- `timeline-automation-test/master-lane-simplifies-from-its-menu-test`
- `timeline-automation-test/time-commands-move-the-master-lane-test`
- `timeline-automation-test/grouped-effect-lane-test`

With the model lane's `src` and `test` files at a0d494993 laid over this branch (not committed), the first four pass. The fifth passes once the request below is in too.

## Request for the model lane

`update-fx-curve` in `src/laser_show/timeline/model.clj` changes only top-level effects, so `:set-track-envelope` on an effect in a group writes nothing. This text was tried and works:

```clojure
(defn- update-fx-curve
  [fxs effect-instance-id curve-key param-key pts']
  (mapv (fn [fx]
          (cond
            (chains/group? fx)
            (update fx :items update-fx-curve effect-instance-id curve-key param-key pts')

            (not= effect-instance-id (:id fx)) fx
            (seq pts') (assoc-in fx [curve-key param-key] pts')

            :else
            (let [updated (dissoc (get fx curve-key) param-key)]
              (if (seq updated)
                (assoc fx curve-key updated)
                (dissoc fx curve-key)))))
        fxs))
```

Keep `:automation` in `takes/no-own-light-types`: the overlay's fader spans on an armed track use it, so that they aren't hatched or drawn with a title strip.

## Tests

- Unit: layout, timeline handlers, canvas input, inspector, drop, gesture, subs.timeline, or-defaults, comments and docs tests: green but `simplify-automation-test`.
- UI, headless: timeline-automation, timeline-record, timeline-editor, timeline-toolbar and takes tests, 113 tests: green but the four UI tests above.
- kondo on `src test`: 0 warnings. The reflection check wasn't run: no type-hinted directory changed.

## Screenshot

`test-output/timeline/10-lanes.png` (not in git), from the opt-in `timeline-screenshot-lanes`: `LASER_SHOW_VISUAL=1 clj -M:test-ui:mac-arm:test-ui-headless timeline-screenshot-lanes`. It shows a folder's lane, a grouped effect's lane with a curved segment, and the Master Intensity lane, each under its owner with its label and "−".

## Left

- The "+" button shows only its arrow: `.tl-mute` in `css/timeline.clj` holds it to 18 px. CSS isn't this lane's.
- Automate or "+" on a track whose lanes are folded shows nothing until it is unfolded, as before.
- "Copy Automation" in a lane's menu copies the first lane of the time selection, not the lane clicked, as before.
