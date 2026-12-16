# C3 · Clip effect (`:clip`)

**Status:** Review (2f3c1c98, c3f84bf2, f14ca51d)   **Last verified against:** a203f1b3   **Lane:** `beyond-import/clip` ([00-overview.md](00-overview.md) C3, [brief-lanes.md](brief-lanes.md))

**Today:** no effect keeps or hides a region of the field. Reveal (`animation/effects/shape.clj:244-427`) windows the *path* by length, so a BEYOND Window clip (kind 3) or Rectangle Clip Out (kind 56) converts only on a straight centered line (proj-beyond-fb `reveal.md` §3.3–3.4, Q3): 45 + 8 cues drop it.

**Files:** `animation/effects/shape.clj` (Clip at its end, beside Reveal, sharing `along-segment` `:261` and `blank-lit` `:394`, and `reveal-in` `:253` generalised to any param list), `views/components/visual_editors/custom_param_renderers.clj` (NEW `clip-visual-editor`, beside `corner-pin-visual-editor` `:174`), `visual_editors/spatial_canvas.clj` (`spatial-canvas` `:137` gains a NEW `:rect` prop: the box two points span, filled where it keeps), `effect_param_ui.clj` (a `:clip-2d` case in `case renderer-type` `:102`), and their tests.

**Design.** `{:id :clip :category :shape}`, no `:transforms-xy?`. Params `:x-min :x-max :y-min :y-max` (`:float` −2..2, defaults −1 1 −1 1) and `:mode` (`:choice [:inside :outside]`, default `:inside`), resolved once a frame (`effects/resolve-params-global`, `effects.clj:356`) as Reveal's are, each read with `cue-timing/finite-in-spec`; keyframes interpolate the bounds and hold `:mode` (`interpolation.clj:53-55`). It streams: no frame buffer, one previous point kept. Each input point q comes out in order, at its own place, lit as it was or dark, after at most two NEW crossing points. The segment into a lit q is lit (Reveal's rule, `:372-378`); its part inside the closed rectangle is found by Liang–Barsky; `:inside` keeps that part, `:outside` the rest. A kept piece ending inside the segment gets a lit crossing in q's colour, a hidden piece a dark one (`along-segment`). A lit q with no segment (the first point, or one at its previous point's place) is kept when it's inside (`:inside`) or not inside (`:outside`). A kept point stays the same object; with nothing to cut the output is the input, point for point.
- ★ Crossings are added, not moved: BEYOND's segment walker inserts boundary points (`reveal.md` §2, kind 3).
- ★ The rectangle is closed (BEYOND's min/max are inclusive); `:outside` is its complement, lit up to the edge.
- ★ x-min > x-max (or y): `:inside` keeps nothing (every lit point dark, count kept), `:outside` keeps all. BEYOND's inverted window is unknown (`reveal.md` §3.4: "empty?"); empty is closest.
- ★ `:outside` is kind 56 "hide the inside", from its name (*unverified* in the survey).

| Input (lit L, dark D) | Params | Output |
|---|---|---|
| L(−.5,0) L(.5,0) | defaults | the same two (identical) |
| L(−.5,0) L(.5,0) | `:x-max 0` | L(−.5,0) **L(0,0)** D(.5,0) |
| L(−.5,0) L(.5,0) | `:x-min −.25 :x-max .25` | D(−.5,0) **D(−.25,0)** **L(.25,0)** D(.5,0) |
| L(−.5,0) L(.5,0) | same, `:mode :outside` | L(−.5,0) **L(−.25,0)** **D(.25,0)** L(.5,0) |
| L(−.5,0) L(.5,0) | `:x-min .5 :x-max −.5` | D(−.5,0) D(.5,0) |

**Invariants:** a dark point never lights; each lit output segment lies in the kept region; every input point is in the output, in order, at its place; a crossing lies on an edge, between its neighbours.

**Editor** (`:ui-hints {:renderer :clip-2d}`): a `spatial-canvas` over −2..2 with two corners, `:min` → `{:x :x-min :y :y-min}` and `:max` → `{:x :x-max :y :y-max}`, sent as `:chain/update-spatial-params` (`chain/params.clj:72`, keyframes at `keyframe.clj:232`); Inside/Outside chips (`#clip-mode-inside`, `#clip-mode-outside`) send its `:on-change-event` with `:param-key :mode`; Min and Max readouts.

**Converter shape** (proj-beyond-fb): a kind 3 key `[x0 x1 y0 y1 z0 z1]` (percent) is `{:x-min (/ x0 100.0) :x-max (/ x1 100.0) :y-min (/ y0 100.0) :y-max (/ y1 100.0) :mode :inside}`, Z only when it is ±100 (else blocked); kind 56 the same with `:mode :outside`. Keyed: `{:effect-id :clip :params <key 0> :keyframe-modulator {:enabled? true :driver :time :period <s> :time-unit :seconds :loop-mode :loop :edge-behavior :clamp :normalize? true :keyframes [{:position p :params <all five>} …]}}`, each keyframe carrying `:mode`, curves sampled as `_key_list_effects` does.

**Tests:** `laser-show.animation.effects.shape-test/` `clip-keeps-the-inside-and-cuts-at-its-edges-test`, `clip-outside-keeps-what-inside-hides-test`, `clip-at-its-defaults-is-the-frame-test`, `clip-never-lights-outside-what-it-keeps-test` (seeded), `clip-reads-bad-numbers-as-defaults-test`, `clip-keyframes-move-the-rectangle-test`; `effect-param-ui-test/clip-editor-edits-land-where-it-shows-them-test`; `:clip` in `effects-coverage-test`, `effects-pin.edn` (Clip's lines only), `open-sweep-test`'s fixture, `sizing-test`'s square editors, `compact-editors-test`'s gestures.

## As built
- **Commits:** `2f3c1c98` the effect (shape.clj's end; `reveal-in` became `param-in`, shared); `c3f84bf2` the editor (`clip-visual-editor`, `spatial-canvas`'s `:rect`, the `:clip-2d` case); `f14ca51d` deslop.
- **Red, then green:** shape-test's six clip tests red with `:clip` unregistered (10336 failures), then green; effect-param-ui-test red (no `clip-visual-editor`), then green.
- **Green, focused:** shape, effects-coverage, effects-pin (golden gains only the six `[:clip …]` lines), open-sweep (fixture: a keyframed `:outside` Clip), effect-param-ui, sizing (Clip in the square editors), drag-preview (a Clip corner), custom-param-renderers, comments, or-defaults, colour-literals; UI: compact-editors-test (4 tests, Clip's corner gesture added). kondo src test scripts clean; reflection check passed.
- **Contact sheets** (`debug-output/clip-sheet.clj`, `sheet!` of circle, square and star through five Clips): `debug-output/clip-before.png` at a203f1b3 (`:clip` unknown: every column the whole shape), `debug-output/clip-after.png` (the inside box keeps the circle's top arc; outside an X band, its two side arcs; the corner box a quarter arc and the square's corner; inverted, dark).
- **Deviations:** the brief named one shape-test helper set; the seeded test checks each lit output segment by sampling it, not by a second Liang–Barsky. Bounds resolve once a frame, so a per-point modulator on a bound reads its frame value (as Reveal's do).
- **Left:** a scorecard metric for Clip (the "cheap per point" claim is *unverified*: no allocation run in a lane); `docs/VISUAL_EDITORS.md`'s editor list doesn't name Clip.
