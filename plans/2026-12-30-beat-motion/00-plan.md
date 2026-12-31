# One cue moves with the beat

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221, and `timeline-panel/integration` at 712490bb1
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-30-beyond-tutorials C1, C2, C10, C11, C15, E2; 2026-12-03-ux-review BL-12, FR-8

## Start here

The engine can already do all of it. The editor hides the button, then starts the wave at a size nobody wants. Three small phases, each ships alone: a new wave starts at a sensible size, the ∿ stands beside the picture, and Spread says what it does. **Next is** the owner's answers in §11, then P1.

Tier 1 by its paths: no new saved key, wire format, add-on API or safety file. It uses the template because it has three phases. Nothing here was run: code read, inputs counted by hand. Paths are under `src/laser_show/`.

| Job | BEYOND | Now | After P1 | After P2 |
|---|---|---|---|---|
| C1, a ring breathes, half to full size (card V2) | 4; 6 for exactly these ends | 10 | 6 | **4** |
| C1, a shape rocks (Rotation) | 4 | 8 | **4** | 4 |
| C2, a wave runs along a line | 4; 6 with height and count set | 11 | 7 | **6** |
| C2, a ring becomes a moving flower | about 6 | 13 | 9 | **7** |
| C15, build an effect cell that pulses everything | 4 | 12 | 8 | **6** |
| E2, a new green triangle that pulses | 8 | 14 | 10 | **8** |
| C10, four moves stacked | about 33 | about 35 | about 35 | about 34 |
| C11, a shape draws itself on | 4 | 4, or 6 for drawing on only | same, and the README is right | same |

P3 changes no count. It is about finding Spread at all, which only a walk can show.

## 1. Current behaviour

- **The ∿ is hidden for Scale and Translate.** Their editors open on a picture (`views/components/effect_param_ui.clj:46-48`, `:100-105`, `:120-124`) with no ∿ on it. Pressing **Numeric** (`:88-94`) shows the list, where each number has one (`modulator_param_control.clj:415`). Corner Pin, Warp, Clip and Set Color are the same.
- **It isn't hidden for Rotation and the hue effects:** their pictures carry **∿ Modulate** (`custom_param_renderers.clj:105-126`, `:366-399`).
- **Once a wave is on, the picture goes away by itself:** the editor turns to the list and disables Visual (`effect_param_ui.clj:42-47`, `:79`). So P2's button needs no second click to reach the wave's settings.
- **A new wave runs over the parameter's whole range,** one cycle a beat (`events/handlers/modulator.clj:47`, `animation/modulator_defs.clj:9-23`): Scale −5 to 5, Translate −2 to 2, Rotation −360° to 360°, Intensity 0 to 300 %.
- **Its value before is lost.** ∿ replaces the number with the wave's settings. Switching it off gives the middle of Min and Max (`modulator.clj:48-49`, `modulator_registry.clj:134-148`).
- **Changing the wave's type keeps Min and Max** (`modulator.clj:111-128`).
- **Spread** is the eighth of a sine's rows, a bare name. Across appears once Spread isn't 0 (`animation/modulators.clj:43-63`, `modulator_param_control.clj:252-259`).
- **The sawtooth falls from Max to Min** (`animation/time.clj:13-24`), but its icon in the list rises (`modulators.clj:109`) and `README.md:97` says it draws a shape on.

### What the reports got wrong or missed

- The counts for C1, C2 and C15 hold. "The visual editor has no ∿" is true of size and position, not of **angle**: there the only trouble is the range.
- **Missed, and worse than the count: ∿ on then off breaks the cue.** Scale comes back at 0, so the whole shape is one dot. Intensity comes back at 1.5, brighter than it was. P1 fixes it.
- 03-effects says stock effects act on every playing cue only. There is a way onto one cue, as 05-content's E2 says: right-click **Throb** > **Copy Effects**, then paste in the cue's ITEM EFFECTS list (`state/clipboard.clj:197-200`). About 8 inputs from the Grid tab. Nothing on screen says so, and Throb goes from 90 % size, not from half.
- BL-12's own cure (F3 there: now ± ⅛ of the range, over 4 beats) is wrong for size. It gives −0.25 to 2.25: the shape turns inside out and more than doubles. It gives Intensity up to 137 %.

## 2. Root cause

The range on a parameter is what the *slider* may reach, and the new wave takes it for how far to *move*. A parameter has no way to say how far a move should go. And the ∿ was built for editors with one value, so those with two never got it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| Effects' parameter specs (`animation/effects/shape.clj:73`, `:96`, `:126`, `:190`, `:454`; `intensity.clj:23`; `color.clj:63`, `:81-83`) | Each says how far a new wave moves it |
| `:ui-hints` on an effect (`shape.clj:77`, `:98`) | Also lists the picture's ∿ buttons |
| A switched-off modulator's `:value` (`modulator_registry.clj:134-148`) | Written when ∿ goes on, so off gives it back. The key is saved today |
| `:modulator/toggle`, `:modulator/set-type` (`modulator.clj:38`, `:111`) | Both read the new start |
| `modulate-toggle` (`modulator_param_control.clj:332`) | The picture's buttons |
| `field-row` (`modulator_param_control.clj:84`) | Spread's words |

## 4. Changes, by phase

### P1 · A new wave starts at a sensible size (`beat-motion/p1`)

- `animation/effects/{shape,intensity,color}.clj`: **NEW** optional `:swing` on a parameter's spec, as in §7. A parameter without one keeps its whole range: Reveal, hue, Set Color's channels, Trace Fade, Decimate, calibration's own effects.
- `animation/modulator_defs.clj`: **NEW** `starting-range [param-spec value mod-type]` → `[min max]`, pure. It is the one place that knows the rule, and both handlers and its test call it. `build-default-modulator` stays as it is for knobs and the cue's Speed.
- `events/handlers/modulator.clj`:
  - `handle-toggle` (`:38`): a new wave gets `starting-range` and `:value`, the number it replaces (the parameter's default when that isn't finite).
  - `handle-set-type` (`:111`): if Min and Max are still the starting ones for the old type, the new type takes its own; else they're kept, as now. `:value` is carried too. A MIDI CC or a Fader picked in the list follows the same rule, so a fader on size runs from half to now, not −5 to 5. This keeps "Rotation, ∿, Sawtooth" a clean spin (FR-8). Without it P1 would make a spin jerk.
- `animation/modulators.clj:109`: the Sawtooth's icon falls, `|⟍`.
- `README.md:97`: "put End on Ease In-Out and the shape draws itself on". `README.md:102`: one sentence, that a new wave starts from what the value is now.

### P2 · ∿ beside the picture (`beat-motion/p2`)

- `animation/effects/shape.clj`: **NEW** `:waves` in Scale's and Translate's `:ui-hints`.
- `views/components/effect_param_ui.clj:69-98`: while the picture shows and modulators are allowed, the mode row ends with a button for each: **∿ Size**, **∿ X**, **∿ Y** for Scale (only **∿ Size** while Uniform is ticked); **∿ X**, **∿ Y** for Translate. No height is added, so the picture stays whole at the default window size. At `:size :compact` the row wraps (`sizing.clj`, `:wrap-rows?`). Tooltip: "Move it with the beat".
- The **Numeric** button gets a tooltip for the other four editors: "Type the numbers, or press ∿ to make one move".
- `modulator_param_control.clj:321-335`: `modulate-button` takes the button's id and address from its caller, so **∿ Size** and **∿ X** differ though both drive `:x-scale`. Ids `#modulate-size`, `#modulate-x-scale`, `#modulate-y-scale`, `#modulate-x`, `#modulate-y`.
- `events/handlers/modulator.clj:38`: `:modulator/toggle` takes **NEW** `:also {param value}`, set in the same step when it goes on. **∿ Size** sends `{:uniform? true}`, so both sides breathe and one undo takes it all back.

### P3 · Spread says what it does (`beat-motion/p3`, Q2)

- `animation/modulators.clj:63-66`: Spread and Across move up, right under Min and Max. Spread gets **NEW** `:unit "waves along the shape"` and `:hint "0 moves the whole shape together. 1 runs one wave along it, 3 runs three. Below 0 runs the other way."`
- `modulator_param_control.clj:84`, `:112`: a row shows its `:unit` after the field, and its `:hint` as the label's tooltip, as presets' rows do (`parameter_controls.clj`, `hinted-row`).

### After `timeline-panel/integration`

It adds `:shared-with` to `field-event` and moves `effect-address` in `effect_param_ui.clj`. Neither touches these lines. With several clips selected, its `wrap-shared-effect` runs the toggle once a clip, `:also` with it, so all start alike. Land this after it.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| a wave's `:min`, `:max`, `:value` (exist) | document, in the effect's `:params` | `:modulator/toggle`, `:modulator/set-type` | yes, one step each |
| `:uniform?` (exists) | document, beside it | `:modulator/toggle` with `:also` | the same step |
| `:swing`, `:waves`, `:unit`, `:hint` (NEW) | code: the effect and modulator registries | registration | no, never saved |

## 6. Events and effects

No new event or effect key.

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:modulator/toggle` | yes, NEW `:also` | `modulator_param_control.clj:345`, `:387`; P2's buttons; the timeline's **Wave for** menu through `:timeline/set-wave` (`timeline/add_automation.clj:42`) | yes |
| `:modulator/set-type` | yes | `modulator_param_control.clj:346`, `:389` | yes |

## 7. Data examples and invariants

```clojure
{:key :x-scale … :swing {:times 0.5}}             ; from half of what it is now, up to now. y-scale too
{:key :amount  … :swing {:times 0.0}}             ; Intensity, Saturation, Color Filter: from none up to now
{:key :x       … :swing {:by 0.25}}               ; Translate, Corner Pin, Warp, Clip: this much each side of now
{:key :angle   … :swing {:by 30.0 :turn 360.0}}   ; and a whole turn for a wave that runs one way
{:renderer :scale-2d :waves [{:id "size" :label "∿ Size" :param :x-scale :also {:uniform? true}}
                             {:label "∿ X" :param :x-scale :unless :uniform?} …]}
```

| Parameter, now | Type | Min | Max | Today |
|---|---|---|---|---|
| X Scale 1.0 | Sine | 0.5 | 1.0 | −5, 5 |
| X Scale −0.8 | Sine | −0.4 | −0.8 | −5, 5 |
| X Scale 0.0, `##NaN` or `"x"` | Sine | 0.5 | 1.0 (from the default) | −5, 5 |
| Y 0.0; Y 1.9 | Sine | −0.25; 1.65 | 0.25; 2.0 (held to the range) | −2, 2 |
| Intensity 0.6 | Sine | 0.0 | 0.6 | 0, 3 |
| Angle 45 | Sine | 15 | 75 | −360, 360 |
| Angle 45, then Sawtooth picked | Sawtooth | −315 | 45 | −360, 360: two turns a beat |
| Angle 45, Min typed 0, then Sawtooth | Sawtooth | 0 | 75 (kept) | kept |
| Reveal's End 1.0 | Sine | 0.0 | 1.0 | the same |

One-way types: Sawtooth, Ease In, Ease Out, Ease In-Out. The turn goes to the side that fits in −360 to 360.

**Invariants**
- A `:times` wave never goes past what the value is now, unless that is 0. A Sine is at Max on the beat, so a breathing shape has its old size on every beat.
- Both ends lie in the parameter's range, for any stored value.
- ∿ on, then off, gives back the number that was there.
- A Min or Max someone changed is never replaced.

**Light.** No control can make more light than before. A new wave on size no longer passes through 0, where the whole shape is one dot, twice a beat; one on Intensity no longer goes to 300 %. Intensity at 0 still comes up when ∿ is pressed, now to 100 % at most. E-STOP, BLACKOUT, the Master and the safety zone act after effects, unchanged. SHOW LOCK lets a cue's ∿ through, as today (`events/show_lock.clj:17-44`). A calibration's Corner Pin uses the same button, and now starts at ± 0.25 instead of ± 2.

## 8. Tests

- **P1, handler and rule:** `laser-show.events.modulator-handlers-test/test-toggle-static-to-modulated` gains the table's rows, on the real effects' specs. `test-toggle-modulated-to-static` gains "on, then off, is the number before", red today for Scale. `test-set-type-preserves-custom-min-max` gains the two Sawtooth rows.
- **P2, view:** `laser-show.views.components.effect-param-ui-test/scale-editor-edits-land-where-it-shows-them-test` gains: **∿ Size** pressed through the pipeline makes X a wave and ticks Uniform; under Uniform there is no **∿ X**; with keyframes on there is none at all. A **NEW** one-row `translate-has-a-wave-button-an-axis-test` beside it.
- **P2, sizes (existing, must stay green):** `laser-show.ui-test.compact-editors-test/every-host-shows-its-whole-editor-at-its-default-size-test`.
- **P3:** `laser-show.ui-test.modulator-editor-test/spread-and-across-show-for-waves-test` stays green. The words get no test.
- **Frames:** a contact sheet of the default grid's **Cone** with ∿ on size, before and after P1, named in the as-built note.
- **The walk:** card **V2**, second try: 10 now, **4** after P2, plus the clicks that play it and the square. Card **V3** from an empty place: about 15 now, **about 10** after P2 (4 of them make the line and its length), and P3 passes if Ana finds Spread without help on the first try.

## 9. Out of scope / alternatives considered

Refactor in place (rule 12).

- **A preview in the cue editor (E9, FR-7).** It would help here more than anything left. Its own plan.
- **The rest of BL-12 and F3:** beat buttons for Period, fewer rows, a drawn wave, keyframes and waves side by side. Not needed for these counts.
- **Waves on a preset's own numbers** (a circle's radius): the effects cover it.
- **A move that ripples from laser to laser:** `2026-12-15-space-time-modulation` S5. **Sliders for everything playing:** `2026-12-30-live-sliders`.
- **New Scales start with Uniform ticked.** The same 4 inputs, but it changes how every new Scale drags, and needs a second kind of default beside the registry's. **∿ Size** needs neither.
- **Drop a stock effect from the Browser on a cue cell.** Good, and about 3 inputs once the folder is open, but it replaces what someone wants to set themselves. A later plan.
- **Opening Scale and Translate on Numeric.** One line, but it takes the picture away from everyone who came to drag.
- **A lane's height on the timeline:** a wave lane draws the parameter's whole range, so 0.5 to 1 on Scale is a twentieth of it. The same as today once the ends are typed. `2026-12-30-clip-fades` looks at lane limits.

## 10. Order

P1, P2, P3, one agent, since all three edit the same two files. The tech debt sweep wants to merge the controls in `modulator_param_control.clj` (`2026-12-30-tech-debt-sweep/02-views-css.md`): do this first, it's smaller.

## 11. Questions for the owner

- **Q1 · How far should a new wave move things?** You press ∿ and it starts at once. The speed stays one cycle a beat, as in BEYOND.
  - ★ **A: gently, and never bigger or brighter than now.** Size from half to now, brightness from none to now, position a quarter of the way from centre to edge each side, angle 30° each side. Safe to press while the cue is playing. A big sweep means typing or dragging the ends.
  - B: like BEYOND. Size from 10 % to full, position half-way to the edge each side, angle from 0° to 30°. Bolder, and what BEYOND users expect. A shape at 10 % puts all its light in a small spot every beat.
  - C: an eighth of the slider's range each side of now, as the December UX review sketched. One rule for everything, but size runs from −0.25 to 2.25.
  - *Blocks P1.*
- **Q2 · What should Spread be called?** It turns "the whole line bobs" into "a wave runs along the line". The name was settled in the space-time plan (its Q8).
  - ★ **A: keep Spread,** move it up under Min and Max, and write "waves along the shape" after its number. The name stays right for size, colour and brightness too, and the README still fits.
  - B: rename it **Waves along shape**. Clearest at first sight, but long, and a value of 0.5 or −1 reads oddly.
  - C: also a **∿ Ripple** button beside **∿ X** and **∿ Y** on Translate, which starts one wave along the line. C2 drops from 6 to 4, for one more button on that editor only.
  - *Blocks P3.*

Reply all ★, or name the ids you'd change.
