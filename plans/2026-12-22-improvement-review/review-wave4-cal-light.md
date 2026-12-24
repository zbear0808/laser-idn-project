# Review · wave 4 · calibration (D23) · lens: light and wrongful darkness

**Commit:** `c6c79b4e` against `66bbba55`. **Verdict: LAND AFTER FIXES** (one, in `animation/warp.clj`).

- **Lit now and wasn't:** nothing found. In 481,757 old-against-new frames, each new frame was the old one bit for bit, or empty.
- **Fine today and dark after:** one case that a saved show can reach. A cue's number saved as `##Inf` makes Grid Warp throw, and that now darkens the whole laser (finding 1).
- **No calibration made with the app's own edits goes dark.** 38,581 of 38,585 comparisons over seeded edits were the same. The other four share one keyframe setup the app's controls don't make.

## Findings

### 1. should-fix · Ran · `src/laser_show/animation/warp.clj:312-313` (`mesh!`) and `:81` (`segments`): one bad point in a cue darkens a laser whose calibration is fine

- **Wrong:** Grid Warp takes `(long (Math/floor fx))` before it clamps. For an infinite x or y, or one past about 1e19, the cast throws. `segments` does the same for a finite coordinate from about 1e18, so Lens and Scanner Geometry throw too.
- **Before and after:** a square beside a circle with one bad number, on a laser with a Grid Warp:

  | The circle's number | Old, lit points | New | New, with the fix below |
  |---|---|---|---|
  | Translate X `##Inf` | 64 (the square, unwarped) | 0 | 64 (the square, warped) |
  | Scale X `##-Inf` | 64 | 0 | 64 |
  | both good | 128 | 128 | 128 |

- **How it is reached:** `##Inf` or `##-Inf` saved in a cue's Scale, Translate or Bend: 24 of 24 tried, clamp on or off. The repo treats such numbers as ones a file can hold (`open_sweep.clj:49`), and that fixture has a Grid Warp calibration, but it only fails on a throw out of the tick. The finite case needs an add-on's effect: no built-in preset or effect I tried put such a coordinate in a cue's frame.
- **Why it matters:** every other cue on that laser goes dark with it, and the card says "Its calibration failed at Grid Warp", which sends the operator to the wrong place. D23 is about a correction that is lost. Here the mesh is good, and the bad point is one the sanitizer drops anyway.
- **Fix:** clamp as doubles, then cast:
  - `mesh!`: `(long (Math/clamp (Math/floor fx) 0.0 (double (- cols 2))))`, the same for `fy`, with NaN read as 0.0 there. The point itself stays non-finite, for the sanitizer.
  - `segments`: `(long (Math/min (double max-segments) (Math/ceil …)))`.
- **Checked:** with both changes loaded in the probe, 500 random finite points (in and out of the field) through all three effects had the same bits as before.
- **Test:** an infinite point among good ones, through each of the five effects of category `:calibration` and Corner Pin: the good points still light.

### 2. nit · Ran · `animation/effects/color.clj`: Hue Shift, Saturation and Oklab Hue Shift throw on a colour that isn't finite

A cue whose saved Red is `##NaN` then darkens a laser that has one of these in its calibration (36 cases each). The calibration menu doesn't offer them; they get there by paste. Fix: leave a non-finite colour as it is, for the sanitizer to drop. It can wait.

### 3. nit · Ran · An add-on effect that needs the time darkens the test pattern while nothing plays

With no cue playing, `:projector-ctx` is nil (`services/show_clock.clj:89`), so a factory gets a nil `time-ms`. One that does arithmetic on it throws: the pattern was lit without it and is now dark, while a show on the same laser is fine. Every built-in effect, modulator and keyframe driver handles nil. Fix: a line in the as-built's "Known" list, or a zero timing context for the pattern later.

## What was compared

Probes in `~/.cache/w4-cal-light/`: the old `multi_engine.clj` loaded beside the new one, both after the sanitizer, with the error map cleared before each.

| Probe | Frames | Result |
|---|---|---|
| **Every built-in effect:** defaults, no params, each parameter at its ends, 0, ratios, BigDecimal and ±1e9; each of the modulator types on each number, on, off, bare, once, zero period, with knobs; five keyframe drivers with six settings; nested, empty and off groups; clamp off. A show, Calibrate and Identify; three timing contexts; seven kinds of frame | 403,596 | 391,320 the same. The 12,276 others are effects that throw: on my hostile frame (findings 1 and 2), or on a map set as a MIDI, OSC or Fader modulator's Min or Max, which the app doesn't offer |
| **Saved shapes:** about 40 | 2,112 | dark: exactly the shapes the contract lists, and a set. The same bits: none, nil, `[]`, a list, a lazy list, extra keys, an empty group, a bad group that is off, `:enabled? nil`, 500 nested groups, `:solo?` and `:mute?` keys |
| **The app's own events:** 400 seeds of 120 steps: add, edit, curves, mesh, corners, modulators, keyframes, group, ungroup, drag, cut, paste through the clipboard's text, rig save and open, take the show's setup, import its lasers, set up from a show, add and remove a laser | 38,585 | 38,581 the same. The other four: keyframes switched on with no settings, made by my probe switching them off before they existed; opening or pasting fills those in |
| **Real cues with a bad number:** every number of every preset and effect at `##NaN`, `##±Inf`, ±1e20 and 1e308, beside a good square | 32,760 | 132 differ: findings 1 and 2 |
| **Add-on effects:** 14 kinds | 4,704 | dark only when one throws or makes no stage. Nil, `[]`, a vector, a seq and doubled points: the same bits |

- **Zones, budgets:** none, a limit, a limit with a block; with and without a buffered driver's budget. No difference of their own.
- **Dimmers:** one that works is the same bits. One that fails was full brightness and is now dark.
- **Solo and mute:** a calibration chain has neither (*Read*); such a key is ignored, as before.
- **New, Undo** (*Read*): they put back whole values the app made, so they hold no new shape. No writer leaves `{}` or `{:items nil}`; deleting the last effect leaves `[]`.
- **Shipped shows and test rigs:** none of the files I read holds a calibration.
- **Why nothing new lights** (*Read*): the new code sends the chain's own output when it is clean, by the same calls as before, and `[]` otherwise. Every chain with an unknown effect that is on is still dark.
- **Ran:** `calibration-dark-test`, 19 tests, 629 assertions, green.
- **Not run:** TLC, the 200-seed sweep, UI, timing, hardware.

**LAND AFTER FIXES**
