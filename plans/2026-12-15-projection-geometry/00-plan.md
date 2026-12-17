# Projection geometry: lens and scanner correction, a perspective Corner Pin, a grid warp, and zones on one laser

**Status:** In progress (P1 `d7f33e76`, P2 `192d6626`, P3 `de56c3f5`, P4 `bfd8208a` `bf621411` `4ad8419a`, fix round `fc1a09c7` `7fd5a717` on `projection-geometry/p1-p4`; P5–P6 blocked on target-steps P1 and the Q6, Q7 safety yes)   **Last verified against:** 113fbdec
**Depends on:** 2026-12-15-target-steps/P1 (P5 only: both edit `vibes/library.clj:63-102` and `subs/routing.clj`)   **Supersedes:** none   **Related findings:** beyond-gaps BG-3; improvement-review 03 #17 and LE2 (`plans/2026-12-03-improvement-review/03-animation-effects.md:255`, `:528`); alpha-readiness 04 F12; zones-needs 04 C-1, 08 P-3 and R-11, 09 Q4; ux-review 05 P-3; ui-consolidation 07 U-11 (Q-U6)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `docs/` or `resources/`. NEW marks what doesn't exist. The contract is [`01-contract.md`](01-contract.md).

## Start here

**Answered (owner, 2026-12-15):** "let's implement each of these": every ★ is taken. Q6 (audience) and Q7 (test pattern, a safety-stage fn) are asked for separately, and P5 waits for target-steps P1 anyway. Build P1–P4 now. Lane: `projection-geometry/p1-p4`, worktree `../laser-idn-worktrees/projection-geometry-p1p4`.

- **The gap (BG-3).** A projector's calibration can't fix four things BEYOND fixes:
  - (a) a lens's barrel or pincushion (radial), since Lens Distortion went (`6ef250a3`; it was Shape-only anyway);
  - (b) the rest of a scanner's or a wall's shape: no multi-point warp, no per-axis terms;
  - (c) keystone done right: Corner Pin is bilinear, so on a tilted wall it gets the corners right and bends the lines between them;
  - (d) several projection zones on one laser, each in its own place and reached by its own groups.
- **What this plan does.** Six phases. P1 (Lens) and P2 (a perspective Corner Pin) each ship alone, in either order. P3 (Scanner Geometry sliders) and P4 (Grid Warp) add the multi-point warp. P5 and P6 finish virtual projectors as projection zones: P5 makes them draw, P6 gives them a UI.
- **The safety rule.** Each laser's safety zone stays its last stage. A zone's corners only place content inside its laser's field, before that laser's calibration chain and safety zone (§7 invariants 9-13, contract §3).
- **Tier 2.** P2 changes what a saved Corner Pin draws (the rig file's `[:chains :projector-effects]`, `state/domains.clj:509`). P5-P6 add a saved key to the rig file (`[:virtual-projectors]`, `domains.clj:503`) and change the audience gate (planning guide tier 2, items 1 and 5). No migration (AGENTS.md § No Users Yet).
- **Built on `projection-geometry/p1-p4`:** P1 Lens `d7f33e76`, P2 Corner Pin as a homography `192d6626`, P3 Scanner Geometry `de56c3f5`, P4 Grid Warp `bfd8208a` (effect), `bf621411` (events), `4ad8419a` (editor), deslop `a15abada`. As built, with its deviations: [`as-built-p1-p4.md`](as-built-p1-p4.md).
- **Next is** P5 (zones draw), once target-steps P1 is on master and the owner says yes to Q6 and Q7; then P6.
- Read first: § 1.5 (what virtual projectors are today), § 7, contract § 3.

## 1. Current behaviour

### 1.1 The output path, per laser
- **Compose.** `compose/projector-frame` (`routing/compose.clj:178-194`) joins the pictures the tick's cues send to one laser. The halves are fitted with `fit-region` (`:158-169`).
- **Fit guard.** `frame-service/laser-frame` (`services/frame_service.clj:454-462`) runs the fit guard. This is on the show clock's thread, 60 Hz (`services/show_clock.clj:221`), as a delay the engine and the preview share (`frame_service.clj:464-471`).
- **Calibration, then safety.** On each engine's thread, `show-frame` (`backend/multi_engine.clj:146-175`) runs the laser's calibration chain (`apply-projector-effects`, `:67-78`, over `[:chains :projector-effects pid :items]`). Then `guard-safety` (`:93-102`) clips the frame to `[:projectors pid :safety]`. Then the driver's sanitizer runs. Pinned by `laser-show.backend.multi-engine-test/safety-runs-after-projector-effects-test` (`:530`) and `failing-calibration-is-still-clipped-test` (`:570`).
- **Which effects calibrate.** The calibration effects are those with `:calibration` in `:category` (`animation/effects.clj:20-23`; `subs/calibration-effects`, `subs.clj:350-357`). The Projectors tab's "+ Add Effect" lists them (`views/tabs/projectors.clj:446-464`), and it appends (`handle-projectors-add-effect`, `events/handlers/projector.clj:521-526`). Today they are RGB Curves and Axis Transform (`animation/effects/calibration.clj:53-85`), Corner Pin (`animation/effects/shape.clj:188-202`, `#{:shape :calibration}`) and Decimate (README.md:112). A new projector starts with RGB Curves and Corner Pin at rest (`DEFAULT_PROJECTOR_EFFECTS`, `projector.clj:31-43`).
- **Calibration params.** The calibration effects resolve their params once a frame (`effects/resolve-params-global`, `effects.clj:353-362`). Corner Pin resolves per point (`make-param-resolver`, `:418-439`).
- **The test pattern.** Its content layer, a 5 × 5 grid with 33 points a line (`animation/test_pattern.clj:41-54`), goes through the calibration chain. Its safety layer is drawn after it (`multi_engine.clj:115-125`).

### 1.2 (a) Radial correction
- **Nothing does it.** Lens Distortion moved each point to p·(1 + k1·r² + k2·r⁴), unnormalised, with category `:shape` only (`git show 6ef250a3`). So a calibration chain could never hold it (F12).
- **Bend doesn't cover it.** Bend (`shape.clj:204-227`) moves y only, by Amount·(1 − x²). A square's top and bottom bow the same way, and its sides don't bow (113fbdec's message).

### 1.3 (b) Multi-point warp
- **Nothing does it.** Only Corner Pin (four points) and Bend move a point by where it sits on the field.
- **No param type holds a grid of points.** The value types are those `laser-show.animation.registry-property-test` generates (`test/laser_show/animation/registry_property_test.clj:84-85`), plus text and refs.
- **Warps don't add points.** A warp moves points and nothing else. Nothing on the output path adds points between two lit points before calibration (no subdivide in `animation/`, `routing/`, `backend/`). So a sparse line (a Square's 4 points a side, `animation/presets.clj:39`) bends only at its points.

### 1.4 (c) Corner Pin
- **The maths.** `corner-pin-xf` (`shape.clj:147-178`) blends the four corners bilinearly. For a quad that is a parallelogram that is exact. For any other quad, a straight line that isn't parallel to an edge comes out curved (§ 7.2).
- **Why that's wrong for keystone.** A laser aimed at a tilted wall distorts by a projective map (a homography). The exact pre-warp is the inverse homography. A bilinear pre-warp is exact only at the corners.
- **Who uses it.** No shipped show or example has a Corner Pin (`rg corner-pin resources/` finds none). Its pin is the nine `:corner-pin` lines of `test/laser_show/animation/effects_pin.edn:14-22`.
- **Its editor.** `corner-pin-visual-editor` (`views/components/visual_editors/custom_param_renderers.clj:167`) draws on `spatial-canvas` (`spatial_canvas.clj:137`) and sends `:chain/update-spatial-params` (`events/handlers/chain/params.clj:71-81`). The Projectors tab shows it at `projectors.clj:411-419`, and the cue editors at `views/components/effect_param_ui.clj:108`.

### 1.5 (d) Virtual projectors: what exists, and whether anything draws to one

**Data and its readers (all at 113fbdec):**

| Site | What it does |
|---|---|
| `defstate virtual-projectors` (`state/domains.clj:279-282`) | `{id {:name :parent-projector-id :zone-groups :tags :enabled?}}`; its docstring says "it takes its parent's calibration effects". It's saved (hardware.edn and the rig file) and undoable (`:503`). `:active-virtual-projector` is its UI key (`:290-291`) |
| `state/rig_file.clj` | lists their groups (`listed-groups`, `:22-26`), puts them in the rig file (`rig-document`, `:46-52`), brings a show's ones onto their laser here at Set up rig (`bring-lasers`, `:173-178`), and adopts groups for them (`adopt-group`, `:324-341`) |
| `events/handlers/projector.clj` | `:projectors/vp-toggle-zone-group` (`:515-519`, routed at `:751`; show lock `events/show_lock.clj:30`); removing a laser removes its VPs (`:574`) |
| `events/handlers/zone_groups.clj` | a deleted group is stripped from them (`strip-membership`, `:74-86`) and the delete question counts them (`:183`) |
| the UI selection | cleared at `projector.clj:356`, `events/handlers/ui.clj:19`, `events/helpers.clj:129-135` and `state/persistent.clj:235` |
| undo | restored at `state/history.clj:313-319` |
| audience | a VP that scans the audience, or whose laser does, makes All and its groups audience groups (`vibes/library.clj:63-76`); the lint names it (`:413-419`); its inputs are `subs/vibes.clj:120` and `subs/timeline.clj:74` |
| UI | the Zone Groups tab lists a group's VPs, a box each, under "Virtual projectors (not sent to any laser yet)" (`views/tabs/zones.clj:175-192`, `:242-247`; subs `subs/routing.clj:16-19`, `:291-310`). The rig report reads them too (`views/dialogs/rig_report.clj:79`) |
| tests | `vibes/library_test.clj:92-96`, `:741-745`; `subs/vibes_test.clj:606-610`, `:828-843`; `state/rig_file_test.clj:25`, `:220-261`, `:327`, `:512`, `:573-578`; `state/persistent_test.clj:104-107`, `:527`, `:605`; `state/history_walk_test.clj:41`, `:109`; `events/rig_autosave_test.clj:53`, `:207-211`; `events/show_lock_test.clj:123`; `state/document_paths_test.clj`; `state/audience_rig.edn:17`; `views/applied_controls_test.clj:222-229` |

Every shipped `hardware.edn` holds `:virtual-projectors {}`: `resources/default-show/hardware.edn:6` and the nine examples.

**What's missing:**
- **Nothing creates one.** The add, select, update, enable and corner-pin handlers went as unused in `d480748e` (2026-01-28).
- **No frame ever reaches one now.**
  - Routing reads only `:projectors`: `rig/rig-inputs` (`routing/rig.clj:275-289`) and `rig/routing-inputs` (`:378-387`).
  - `routing-keys` (`:376`) leaves `:virtual-projectors` out.
  - The last routing that drew to a VP was `build-all-outputs`, with a VP's own corner pin. It went in `a2043c27` (2026-02-06).
- **Their history in plans.**
  - zones-needs called them "half built" (`plans/2026-11-19-zones-needs/04-core-features.md@5ad5a88d:14`). It planned them as P-3 and R-11 (`08-rig-setup-ux-future.md:25`, `:107-111`), and you answered Q4 "Not now: automatic split only" (`09-questions.md:135-141`).
  - safe-by-default P5 made the audience switch read them (`plans/2026-12-03-safe-by-default/00-plan.md@5ad5a88d:123`, `:174`).
  - ux-review keeps P-3 open (`plans/2026-12-03-ux-review/05-rig-and-safety.md:45`).
  - ui-consolidation asks Q-U6, "drop their UI, keep the data" ★ (`plans/2026-12-14-ui-consolidation-review/07-ux-remove.md:95-97`, `:143`). That's unanswered.
- **The one way a laser draws in two places today** is split halves. `rig/region-fits` (`rig.clj:359-374`) fits a left and a right half into the safety limit's box, and compose places a picture in one by a scale and an offset. Halves last only while a cue needs them, and they have no geometry of their own.

### 1.6 BEYOND, for comparison (not the requirement)

From proj-beyond-fb `beyond58/docs/projector-calibration-files.md` § 4:
- **Geometry lives on the projection zone** (`TlxZone`), not on the projector. A zone holds:
  - a free-form mesh, up to 65 × 65, row-major from the bottom row (§ 4.4);
  - the UGC terms: size, position and rotation; then linearity, keystone, pincushion with an offset, bow with an offset, shear and symmetry, each per axis;
  - a matrix, and an optional chain of corrections;
  - beam, speed and brush attenuation maps.
- **Where a zone goes.** Each zone names one projector (`ToScanner`), plus Also-To windows. A window clips a rectangle and rescales it to another zone.
- **When the geometry runs.** It runs after the optimizer has added its points, then the projector's colour and matrix follow (`fb4-scanner-samples.md` step 5).
- **The converter maps none of it** (`timeline-conversion.md`, "Zone geometry").

## 2. Root cause

- **(a) and (b): the chain had no geometric effects.** The calibration chain is the right place for a laser's physical corrections, but its only geometric effects are Corner Pin and Axis Transform. Radial correction lived only in a Shape effect and went with it. And no param type holds a grid, so a warp had nowhere to live.
- **(c): Corner Pin was written as a texture-style blend**, not as the projective map a tilted wall is.
- **(d): virtual projectors lost their geometry and routing** in January and February 2026 and kept only membership. Each routing entry names a laser, and compose's only placement is the halves' fit, so nothing can say "this laser, this part of its field".

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `effects/register-effect!` (`animation/effects.clj:57-72`); `resolve-params-global` (`:353-362`); `clamp-after?` (`:257-262`); `t/update-point-xy` (`animation/types.clj:83-90`) | the three new calibration effects register as RGB Curves does, with params read once a frame, and clamp as every XY effect does |
| Bend's rest path (`shape.clj:209-210`) | Lens, Scanner Geometry, Grid Warp and Corner Pin pass points through untouched at rest |
| `subs/calibration-effects` (`subs.clj:350-357`), the "+ Add Effect" menu (`projectors.clj:446-464`), `standard-effect-params-editor` (`projectors.clj:376`) | Lens and Scanner Geometry need no UI of their own: they're float params, so they get the standard sliders |
| `spatial-canvas` with `:points`, `:lines` and `:on-point-drag` (`spatial_canvas.clj:137`) | Grid Warp's editor (nodes and grid lines), and a zone's corners |
| `corner-pin-visual-editor` (`custom_param_renderers.clj:167`) | the zone's corners editor, with another event template |
| `:chain/reset-params` (`chain/params.clj:90-95`) | Grid Warp's Reset |
| `chain/core.clj:40-80` routing by `chain-config` | the two new mesh events go through it |
| the `:virtual-projectors` domain and the 15 sites in § 1.5 | kept: zones are virtual projectors with `:corners` added |
| `:projectors/vp-toggle-zone-group` (`projector.clj:515-519`) | a zone's group boxes in P6 |
| `rig/unique-projector-id` (`rig.clj:573-580`) | a new zone's id, unique among projectors and zones |
| `compose/pictures`, `plan-of`, `pieces` (`compose.clj:104-176`) | a zone's frame is composed as a laser's with no halves would be, then placed |
| `frame-service/laser-frame`'s fit guard (`frame_service.clj:454-462`) | runs on the joined frame, zones included |
| `guard-safety` (`multi_engine.clj:93-102`) | unchanged; clips the joined frame |
| `test-pattern/outline` (`test_pattern.clj:56-64`) | a zone's outline in the test pattern (P6) |
| `laser-show.test-support.contact-sheet`, `rig-shows-route-as-recorded-test` (`test/laser_show/routing/rig_shows_test.clj:92`) | contact sheets before and after each phase; the rig-shows golden pins that a rig with no zones composes as before |

**NEW namespace `laser-show.animation.warp`** (pure maths, no registry): Corner Pin (shape), the three calibration effects and routing's zones share it. Routing may require `animation` (it already requires `animation.effects.points` and `animation.safety`), but routing requiring an effects registry namespace for a quad's maths would be wrong.

## 4. Changes per namespace, by phase

### P1 · Lens (a)
- `laser-show.animation.warp` (NEW):
  - `lens-xy [k x y] → [x' y']`: p · f(r²) / max(f(1), f(2)), where f(s) = 1 + k·s. The divisor keeps the corrected field inside the laser's field: whichever goes further out, the edge midpoints or the corners, stays on the edge.
  - `max-step` (0.1) and `subdivide [step]`: a stateful transducer. Before each lit point it adds evenly spaced points from the point before it, coloured as that lit point, when the two are more than step apart. A blanked point gets none. It holds one point (Q3).
- `laser-show.animation.effects.calibration` (`calibration.clj`): register `:lens`, "Lens", `#{:calibration}`, `:transforms-xy? true`. One param, `:amount` "Barrel ↔ Pincushion": float, −0.15..0.15, default 0. At rest (0) it's the rest path. Otherwise it's `subdivide` then `lens-xy`.
- README.md:112: Lens joins the calibration list.

### P2 · Corner Pin as a homography (c)
- `laser-show.animation.warp`:
  - `convex? [corners]`: the four corners {:tl-x …} make a strictly convex quad.
  - `quad-map [corners]`: `{:kind :homography :h [a b c d e f g h]}` from the square-to-quad solve when the quad is convex, else `{:kind :bilinear :corners corners}`.
  - `quad-xy [m x y] → [x' y']`.

  A parallelogram gives g = h = 0, so it maps exactly as bilinear does.
- `laser-show.animation.effects.shape` (`shape.clj:147-178`): `corner-pin-xf` works in three cases.
  - With every corner's resolver a constant (a number or a global modulator: `ConstantNumber`, `effects.clj:363-375`), it solves `quad-map` once a frame.
  - At `corner-pin-identity` (`:180-186`) it's the rest path.
  - With a per-point corner it solves per point.
- `test/laser_show/animation/effects_pin.edn`: its nine `:corner-pin` lines are recorded again, in the same commit and only those (`effects-pin-test/p2-record-golden!`).
- `plans/2026-11-25-manual-checks.md`: add LE2 (a keystoned laser on a screen: do the test pattern's diagonals stay straight?).

### P3 · Scanner Geometry (b, sliders)
- `laser-show.animation.warp`: `terms-xy [t x y]`, all terms read from the input point at once:
  - x' = x + px·x·y² + bx·y² + lx·x·(1 − x²) + sx·y
  - y' = y + py·y·x² + by·x² + ly·y·(1 − y²) + sy·x
- `laser-show.animation.effects.calibration`: register `:scanner-geometry`, "Scanner Geometry", `#{:calibration}`. It has eight floats, each −0.3..0.3 with default 0:
  - `:pincushion-x` and `:pincushion-y`: a vertical (or horizontal) line's ends move out, its middle stays;
  - `:bow-x` and `:bow-y`: every line bends the same way, and the centre stays;
  - `:linearity-x` and `:linearity-y`: the middle stretches or squeezes, and the centre and edges stay;
  - `:shear-x` and `:shear-y`.

  At rest it's the rest path. Otherwise it's `subdivide` (Q3), then the terms. Keystone and symmetry are left to Corner Pin (§ 9). The terms add, so strong settings together can fold the field over itself (linearity alone folds at 0.5). The ranges stop each term short of that, and the test pattern shows a fold at once.

### P4 · Grid Warp (b, mesh)
- `laser-show.animation.warp`:
  - `identity-mesh [cols rows]` and `read-mesh [v]`. `read-mesh` returns v when it's `{:cols 2..9 :rows 2..9 :points [[x y] …]}` with cols·rows finite points, else the 3 × 3 identity.
  - `mesh-xy [mesh x y]`: piecewise bilinear in the cell of the regular source grid. A point outside −1..1 uses the nearest edge cell.
  - `resample-mesh [mesh cols rows]`: the current warp read at the new size's nodes.
- `laser-show.animation.effects.calibration`: register `:grid-warp`, "Grid Warp", `#{:calibration}`, `:ui-hints {:renderer :grid-warp-2d}`. Param `:mesh`, NEW type `:mesh`, default `(identity-mesh 3 3)`, `:modulatable? false`. An identity mesh is the rest path. Otherwise it's `subdivide` (Q3), then `mesh-xy`.
- `laser-show.events.handlers.chain.params` (`chain/params.clj`):
  - NEW `handle-update-mesh-node [state config {:keys [effect-path param-key node x y]}]`: x and y read finite and held to −1..1;
  - NEW `handle-set-mesh-size [state config {:keys [effect-path param-key cols rows]}]`: 2..9 each, through `resample-mesh`.

  Both are routed in `chain/core.clj:40-80`.
- `laser-show.views.components.visual-editors.custom-param-renderers`: NEW `grid-warp-visual-editor`. It's a `spatial-canvas` with a point per node (id `[i j]`), lines between neighbours, two size spinners and Reset. `projectors.clj:386-431` gets its branch. Grid Warp is calibration-only, so the cue editors need none.
- The test tables learn `:mesh`. In `registry-property-test` (`:73-85`), `param-value` makes a near-identity mesh. In `effects-coverage-test` (`:65-80`), `candidate-values` makes one moved mesh.

### P5 · Zones draw (d)
- `laser-show.state.domains` (`domains.clj:279-282`): the docstring names `:corners` (NEW, corner-pin-identity's keys, each −1..1) and says a zone draws inside its laser's field through its laser's calibration and safety zone.
- `laser-show.routing.rig`:
  - `routing-keys` (`:376`) and `routing-inputs` (`:378-387`) add `:virtual-projectors`.
  - `routing` (`:401-424`) adds `:zones {zid {:parent pid :quad (warp/quad-map corners)}}`. It takes each zone that's on (`enabled?`, `:16-19`) whose laser is in `:outputs`, read finite, with corners outside −1..1 held to it.
  - It also adds `[:outputs pid :zones]`, the laser's zone ids in `[name id]` order.
  - It adds the entry `[zid nil nil]` to each custom group a zone lists (`custom-refs`, `:85-90`), after the lasers' entries. A group only zones list is created too (the `custom` set, `:351`).
  - `:by-laser` then keys the entries by zid.
  - NEW `audience-lasers [state]`: the ids of lasers whose own switch is on, or one of whose zones' is (`audience?`, `:62-66`) (Q6).
- `laser-show.routing.compose`:
  - `projector-frame` (`:178-194`): after the laser's own pieces, each zone in `[:outputs pid :zones]` adds its pictures. Those are `(pictures zone-frames routing zid)` per cue, a whole picture each (a zone has no halves), placed by NEW `place-in-zone [frame quad]` (beside `fit-region`, `:158-169`).
  - The result gains `:zones n`. It's nil only when nothing reaches the laser or any of its zones.
  - `cue-points` (`:196-202`) and `heaviest-item` (`:204-220`) count the zones' pictures, so `cue-warnings` (`:232-255`) sees a zone's load on its laser.
- `laser-show.vibes.library`: `crowd-virtual-projectors` and `audience-groups` (`:63-76`) read `rig/audience-lasers`. The audience groups become the refs reaching those lasers, plus the custom groups of their zones. `scanner-through` (`:413-419`) names the zone (Q6).
- `laser-show.subs.routing`: `ref-reach` (`:27-32`) counts a zone's laser for each group it's in, so a group only zones are in doesn't read "no lasers".
- `views/tabs/zones.clj:244`: the header becomes "Zones on lasers".
- `laser-show.state.rig-file`: `bring-lasers` (`rig_file.clj:173-178`) copies a show's zones over this rig's by id. Once zones draw, a brought zone whose id this rig already uses gets a fresh one (`rig/unique-projector-id`), so Set up rig never replaces a zone here.

### P6 · Zones UI (d)
- `laser-show.events.handlers.projector` (`projector.clj`) gets NEW handlers, routed in `handle` (`:726-775`):
  - `:projectors/add-zone {:projector-id}`: a zone on that laser, named "Zone n", corners the middle half of the field, on, in no group; it becomes the selected zone (`:active-virtual-projector`);
  - `:projectors/select-zone {:vp-id}`, `:projectors/rename-zone {:vp-id :name}`, `:projectors/set-zone-enabled {:vp-id :enabled?}`;
  - `:projectors/set-zone-corner {:vp-id :point-id :x :y}`: the spatial canvas's drag. It's refused when the quad would stop being convex (`warp/convex?`), so a zone is always a homography;
  - `:projectors/reset-zone-corners {:vp-id}`, `:projectors/remove-zone {:vp-id}`.

  Every one but `select-zone` goes into `show-lock/blocked-events` (`events/show_lock.clj:15-48`) and gets a history label (`events/handlers/history.clj:246-261`).
- `laser-show.subs.projectors`: NEW `laser-zones [context projector-id]` and `active-zone [context]`, from `:virtual-projectors` and `[:projector-ui :active-virtual-projector]`.
- `views/tabs/projectors.clj`: `projector-config-panel` (`:553-630`) gets a ZONES section in the middle column, under the calibration effects: "+ Add zone", and a row per zone with a box for on and off. A selected zone shows in the right column: its name, its corners (`corner-pin-visual-editor` with the zone event), a box per custom group (`:projectors/vp-toggle-zone-group`), and Remove. Ids: `#projector-add-zone`, `#zone-row-<id>`, `#zone-name-field`, `#zone-corners`, `#zone-remove-button`.
- `backend/multi_engine.clj` `test-pattern-frame` (`:115-125`, a safety-stage fn): its content layer gains each zone's outline, through NEW `test-pattern/zone-outline [quad brightness]` (`animation/test_pattern.clj`). The outline is drawn before the calibration chain, so calibration moves it and the safety zone clips it, as it does the grid. The commit carries `Safety-reviewed:` (Q7).
- `views/tabs/zones.clj:175-192`, `:242-247`: kept as the group's view of its zones (Q-U1 in ui-consolidation may remove the tab, and then the laser panel is the only place).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| a calibration item `{:effect-id :lens / :scanner-geometry / :grid-warp :params {…}}` in `[:chains :projector-effects pid :items]` | document, rig-owned (the rig file, `domains.clj:509`) | `:projectors/add-effect` (`projector.clj:521-526`); `:chain/*` param edits (`chain/core.clj:40-80`) | undo yes; dirty no (the rig file saves itself, `history.clj:160-166`) |
| Grid Warp's `:mesh` `{:cols :rows :points}` | the same item's params | NEW `:chain/update-mesh-node`, `:chain/set-mesh-size`; `:chain/reset-params` | the same |
| `[:virtual-projectors vid :corners]` (NEW key) | document, rig-owned (`domains.clj:503`) | `:projectors/add-zone`, `set-zone-corner`, `reset-zone-corners` | undo yes; dirty no |
| `[:virtual-projectors vid]` itself, `:name`, `:enabled?` | the same | NEW `:projectors/add-zone`, `rename-zone`, `set-zone-enabled`, `remove-zone`; existing `vp-toggle-zone-group`, the laser's remove (`projector.clj:574`) | the same |
| `[:projector-ui :active-virtual-projector]` | UI state (`domains.clj:290-291`) | `:projectors/select-zone`, `add-zone`; cleared as today (§ 1.5) | no |
| routing's `:zones`, `[:outputs pid :zones]`, zone entries in `:refs` | runtime: the show clock's routing cache, rebuilt per change (`rig/cached-routing`, `rig.clj:440-448`) | the show clock thread | no |

The views read `projector-subs/laser-zones` and `active-zone`. No async writes.

**Ranges.** Lens's `:amount` is −0.15..0.15. The map folds over itself where 1 + 3k·r² ≤ 0, and the field reaches r² = 2, so k must stay above −1/6. The effect holds `:amount` to that range itself (and Scanner Geometry each term to ±0.3): `in-declared-ranges` (`effects.clj:101-111`) bounds modulators and keyframes, but a plain number from a hand-edited file reaches the effect as written.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:projectors/add-effect` | yes (`projector.clj:521-526`, routed `:753`) | "+ Add Effect" (`projectors.clj:446-464`); it lists the new effects by category | yes |
| `:chain/update-mesh-node {:domain :entity-key :effect-path :param-key :node :x :y}` | NEW | `grid-warp-visual-editor`'s drag | yes |
| `:chain/set-mesh-size {… :cols :rows}` | NEW | the editor's two spinners | yes |
| `:chain/reset-params` | yes (`chain/params.clj:90-95`) | Grid Warp's Reset, with `{:mesh (identity-mesh 3 3)}` | yes |
| `:chain/update-spatial-params` | yes (`chain/params.clj:71-81`) | Corner Pin's editor, unchanged | yes |
| `:projectors/add-zone`, `select-zone`, `rename-zone`, `set-zone-enabled`, `set-zone-corner`, `reset-zone-corners`, `remove-zone` | NEW | the ZONES section (P6) | yes |
| `:projectors/vp-toggle-zone-group` | yes (`projector.clj:515-519`) | `views/tabs/zones.clj:177`, and the zone panel (P6) | yes |

No new effect keys. A mesh drag isn't a live edit (`events/live_edits.clj:13-14`): routing and the engines read state, so each pumped drag goes through the pipeline, at most once a pulse (`docs/VISUAL_EDITORS.md` `:pump?`).

## 7. Data examples and invariants

Every point below is (x, y) in −1..1, and colour is unchanged unless said. The numbers come from a probe at 113fbdec, run from `/tmp`.

### 7.1 Lens (P1): p · f(r²) / max(f(1), f(2)), f(s) = 1 + k·s

| k | (1, 0) | (1, 1) | (0.5, 0) | (0.5, 0.5) | (0, 0) |
|---|---|---|---|---|---|
| 0 | rest: untouched | | | | |
| 0.15 | (0.8846, 0) | (1, 1) | (0.399, 0) | (0.4135, 0.4135) | (0, 0) |
| −0.15 | (1, 0) | (0.8235, 0.8235) | (0.5662, 0) | (0.5441, 0.5441) | (0, 0) |
| 0.1 | (0.9167, 0) | (1, 1) | (0.4271, 0) | (0.4375, 0.4375) | (0, 0) |

With k > 0 the corners stay, and the edges pull in: a pincushion pre-warp, which corrects a barrel. With k < 0 the edge midpoints stay, and the corners pull in: a barrel pre-warp, which corrects a pincushion. Neither sign moves a point past ±1, and at ±0.15 both the axis and the diagonal stay in order (no fold).

**Subdivide (Q3 ★):** `[[0 0 0 0 0] [0.25 0 1 1 1]]` at step 0.1 gives `[0 0 0 0 0] [0.0833 0 1 1 1] [0.1667 0 1 1 1] [0.25 0 1 1 1]`. A blanked point gets nothing before it.

### 7.2 Corner Pin (P2), keystone: TL (−0.5, 1), TR (0.5, 1), BL (−1, −1), BR (1, −1)

| in | homography (P2) | bilinear (today) |
|---|---|---|
| (0, 0) | (0, 0.3333): the crossing of the quad's diagonals | (0, 0) |
| (1, 0) | (0.6667, 0.3333) | (0.75, 0) |
| (0.5, 0.5) | (0.2857, 0.7143) | (0.3125, 0.5) |
| (−0.5, −0.5) | (−0.4, −0.2) | (−0.4375, −0.5) |
| (−1, −1) | (−1, −1) | (−1, −1) |

- **Lines stay straight.** Along the diagonal x = y, the homography's slope from BL is 4/3 at every point. The bilinear one goes 0.889, 1, 1.143.
- **Parallelograms don't change.** All corners moved +0.2 in x maps (0.5, 0.25) to (0.7, 0.25), the same as today.
- **A dart or a bow-tie** (TR at (−0.2, −0.5), or TR and TL swapped) isn't convex, so it maps bilinearly, as today.

### 7.3 Scanner Geometry (P3)

| term | in → out |
|---|---|
| pincushion-x 0.2 | (0.8, 0.8) → (0.9024, 0.8); (1, 0) → (1, 0); (0.5, 0.5) → (0.525, 0.5) |
| bow-y 0.1 | (0, 0) → (0, 0); (1, 0) → (1, 0.1); (−0.5, 0.5) → (−0.5, 0.525) |
| linearity-x 0.2 | (0.5, 0) → (0.575, 0); (1, 0) → (1, 0) |
| shear-x 0.1 | (0, 1) → (0.1, 1); (0.5, −0.5) → (0.45, −0.5) |
| all 0 | rest: untouched |

A point pushed past ±1 is clamped, as every XY effect does (`types.clj:83-90`).

### 7.4 Grid Warp (P4)
```clojure
{:effect-id :grid-warp
 :params {:mesh {:cols 3 :rows 3
                 :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0]
                          [-1.0 0.0]  [0.2 0.0]  [1.0 0.0]
                          [-1.0 1.0]  [0.0 1.0]  [1.0 1.0]]}}}
```
Rows run bottom to top, with x fastest.
- **This mesh** (the centre node moved to (0.2, 0)) maps (0, 0) → (0.2, 0), (0.5, 0) → (0.6, 0), (0.5, 0.5) → (0.55, 0.5), (−0.5, 0) → (−0.4, 0) and (−1, −1) → (−1, −1).
- **A bad mesh reads as the identity:** `{:cols 3 :rows 3 :points [[0 0]]}`, `{:cols 12 …}`, or a NaN point.
- **Resizing keeps the warp.** 3 × 3 to 5 × 5 puts the node at (0.5, 0) at (0.6, 0).

### 7.5 Zones (P5)
```clojure
;; saved, rig file
{:virtual-projectors {:zone {:name "Screen" :parent-projector-id :p1 :zone-groups [:group/screens]
                             :enabled? true :tags #{}
                             :corners {:tl-x -1.0 :tl-y 1.0 :tr-x 0.0 :tr-y 1.0
                                       :bl-x -1.0 :bl-y 0.0 :br-x 0.0 :br-y 0.0}}}}
;; routing (runtime)
{:refs {:all [[:p1 nil nil]] :group/screens [[:zone nil nil]]}
 :zones {:zone {:parent :p1 :quad {:kind :homography :h [...]}}}
 :outputs {:p1 {:index 0 :zones [:zone] ...}}}
```

| input | the laser :p1 draws |
|---|---|
| a cue at All, a cue at Screens | the All picture over the whole field, then the Screens picture placed in the upper-left quarter: its (0, 0) at (−0.5, 0.5), (1, 1) at (0, 1), (0.5, 0) at (−0.25, 0.5) |
| one cue at All and at Screens | the picture twice: whole, and in the zone (they're two places) |
| one cue reaching the zone through two groups | once in the zone (merged as today, `compose/merge-pictures`, `compose.clj:90-102`) |
| the zone off, or :p1 off | the zone draws nothing; an off laser has no engine |
| a cue at Left on a one-laser rig with a zone | the laser's left half as today; the zone isn't split |
| corners `{:tl-x ##NaN …}` from a hand-edited file | that corner at its rest value; no throw (open-sweep) |

### Invariants
1. Each new effect at rest passes every point through untouched, same count and same values (as Bend).
2. The new effects read their params once a frame (`resolve-params-global`), as RGB Curves and Axis Transform do.
3. A warp changes positions only: colours, order and blanked points stay. Only `subdivide` adds points, never before a blanked point, and an added point takes the colour of the lit point after it.
4. A quad that's a parallelogram maps as it does today. Non-convex quads map as they do today.
5. Corner Pin, Lens, Scanner Geometry and Grid Warp clamp as every XY effect does (`effects/clamp-after?`).
6. **Corner Pin keeps lines straight.** For a convex quad, three points on a straight line stay on one.
7. A rig with no zones composes exactly as before (`rig-shows-route-as-recorded-test`, unchanged golden).
8. A zone is never split into halves, and never reaches All or an automatic group (§ 9).
9. **Safety: the laser's safety zone stays last.** A zone's corners are a placement applied in compose, before the fit guard, its laser's calibration chain and its laser's safety zone (`guard-safety`).
10. **Safety: a zone has no safety zone and no calibration chain of its own.** Nothing of a zone is read after `apply-projector-effects`.
11. **Safety: a zone can't widen its laser's reach.** Whatever its corners, the joined frame is clipped by its laser's zone, and a failure there goes dark as today (`multi_engine.clj:93-102`).
12. **Safety: a zone follows its laser.** It draws only while its laser draws. BLACKOUT, E-STOP once that lands, the dark latch, Identify and the test pattern replace its content as they replace the laser's (`multi_engine.clj:127-144`).
13. **Audience (Q6): no new way past the gate.** A laser scans the audience if its own switch is on or one of its zones' is. Each group a zone of such a laser is in is an audience group. This only adds to today's audience groups, except in one hand-edited case (§ 11 Q6).

## 8. Tests (named test vars + fixtures)

Every phase looks at a contact sheet before and after (`laser-show.test-support.contact-sheet`): the test pattern through the phase's effect, and in P5 a rig with a zone. The as-built note names both. Each pin below lands in the phase's first commit, on the old code, as rule 12 (b) asks.

**P1**
- `laser-show.animation.warp-test` (NEW): `lens-fits-the-field-test` (the § 7.1 table), `subdivide-fills-long-lit-lines-only-test`, `subdivide-holds-one-point-test`.
- `laser-show.animation.effects.calibration-test`: NEW `lens-at-rest-passes-points-through-test`, `lens-bows-a-two-point-edge-test`, `lens-keeps-colours-and-blanks-test`, `lens-holds-a-loaded-amount-to-its-range-test` (`:amount -0.5` from a file draws as −0.15).
- `laser-show.animation.effects-coverage-test`: `expected-effect-ids` (`:38-44`) gains `:lens`.
- `laser-show.animation.effects-pin-test/effects-as-recorded-test`: `:lens` lines added. The commit's diff of `effects_pin.edn` adds lines and changes none.
- `laser-show.animation.registry-property-test`: `point-count-exemptions` (`:36-37`) gains `:lens` (Q3 A).

**P2**
- `warp-test`: NEW `quad-map-of-the-square-is-the-identity-test`, `homography-keeps-lines-straight-test` (§ 7.2), `parallelogram-maps-as-bilinear-test`, `non-convex-quad-maps-bilinearly-test`.
- `laser-show.animation.effects.shape-test`: NEW `corner-pin-keystone-test` (§ 7.2), `corner-pin-at-rest-passes-points-through-test`, `corner-pin-per-point-corner-test`.
- `effects-pin-test`: the nine `:corner-pin` lines re-recorded, on purpose and alone.

**P3**
- `calibration-test`: NEW `scanner-geometry-terms-test` (§ 7.3), `scanner-geometry-at-rest-passes-points-through-test`.
- Coverage ids, pin lines and the exemption as in P1.

**P4**
- `warp-test`: NEW `mesh-xy-test`, `read-mesh-refuses-bad-shapes-test`, `resample-mesh-keeps-the-warp-test`.
- `calibration-test`: NEW `grid-warp-identity-passes-points-through-test`.
- `laser-show.events.chain-params-handlers-test`: NEW `update-mesh-node-reads-finite-test`, `set-mesh-size-resamples-test`.
- `laser-show.ui-test.calibration-editor-test`: NEW `grid-warp-node-drags-test` (a drag moves the node; one undo step).
- `laser-show.services.open-sweep-test`: its fixture's calibration chain gets a Grid Warp with a bad mesh.

**P5**
- `laser-show.routing.rig-test`: NEW `zones-join-their-groups-test`, `zone-off-or-laser-off-draws-nothing-test`, `routing-follows-a-zone-edit-test` (the cache), `group-only-a-zone-lists-exists-test`.
- `laser-show.routing.compose-test`: NEW `zone-picture-is-placed-in-its-quad-test` (§ 7.5), `zone-is-never-split-test`, `cue-points-count-a-zones-picture-test`.
- `laser-show.routing.rig-shows-test/rig-shows-route-as-recorded-test`: green with `golden.edn` unchanged.
- `laser-show.backend.multi-engine-test`: NEW `zone-content-passes-the-lasers-calibration-then-safety-test`, and `zone-outside-the-safety-zone-is-clipped-test` (corners at the field's edge, a limit of the middle half: nothing out of the limit).
- `laser-show.vibes.library-test`: the tests at `:92-96` and `:741-745` kept, with NEW `zone-of-an-audience-laser-makes-its-groups-audience-test` and `tagged-zone-makes-its-laser-an-audience-laser-test`.
- `laser-show.services.open-sweep-test`: its fixture's rig gets a zone with bad corners.

**P6**
- `laser-show.events.projector-handlers-test`: NEW `add-zone-test`, `set-zone-corner-refuses-non-convex-test`, `remove-zone-test`.
- `laser-show.events.show-lock-test/blocked-events-name-real-events-test` (`:285`) and `laser-show.events.history-handlers-test/history-labels-name-real-events-test` (`:319`): the new events.
- `laser-show.ui-test.projectors-layout-test`: NEW `add-a-zone-and-drag-its-corner-test`.
- `laser-show.backend.multi-engine-test`: NEW `test-pattern-outlines-each-zone-inside-the-safety-zone-test`. Existing `test-pattern-is-never-brighter-than-half-test` (`:621`) stays green.
- The UI gallery gets a scene with a zone selected (`ui-gallery-test/every-tab-and-dialog-has-a-scene-test`).

## 9. Out of scope / alternatives considered

**Rule 12: refactor virtual projectors in place (finish them), don't replace them.**
- **The seam is wide.** Fifteen src sites and about twelve test files already read `:virtual-projectors` (§ 1.5). They are tested, and their shape is right: an output with a laser, groups, tags and an on/off. Only `:corners` and routing are missing.
- **Replacing them gains nothing on stage.** Nesting zones under each projector (`[:projectors pid :zones]`) would rewrite every one of those sites.
- **If you'd rather not have zones (Q4 B)**, deleting them is the alternative: it's dead data today.

**Out of scope:**
- A zone's own safety zone, or a stricter limit for an audience band of one laser. That's a change to the safety stage, so it needs its own plan.
- Per-zone calibration chains (a mesh or lens per zone).
- BEYOND's Also-To windows (clip and rescale onto another zone), its beam, speed and brush maps, its preview settings and its DMX.
- Keystone and symmetry sliders: a convex Corner Pin is the exact keystone.
- A smooth (bicubic) mesh: piecewise bilinear is predictable, with kinks at cell edges.
- A mesh bigger than 9 × 9.
- Importing BEYOND's `.bzones` or mesh files.
- Showing zones on the group matrix under the strip (`rig/matrix`, `rig.clj:547-561`).
- Per-zone audience switches with their own gating.

**Alternatives considered:**
- **Restore Lens Distortion as it was** (unnormalised, k1 and k2, in Shape). With k1 < 0 its corners leave the field and clamp, and a cue was never the place for a lens fix. Rejected for a fitted, calibration-only Lens.
- **A second, r⁴ term (k2).** With it, no fixed pair of ranges keeps the map from folding near the corners (the fold needs 1 + 6k1 + 20k2 > 0). One term covers a scanner lens; Grid Warp covers the rest.
- **One "Geometry" effect** holding lens, terms and mesh. One effect, but a dozen sliders and a mesh in one editor, and (a) couldn't ship alone. Rejected.
- **A zone with a full calibration chain** (`[:chains :zone-effects zid]`, a new chain domain). That's more general, but it needs a new document path, an editor, and a timing context in compose. A zone's job is where its content sits, and the laser's chain already corrects the physical laser. Rejected for corners only.
- **A zone reaching All.** Every All cue would draw twice on that laser, once whole and once in the zone. Rejected: a zone reaches only the groups it's in.
- **Zones as their own outputs**, each with its own engine. One laser has one DAC stream, so the frames must join before the safety zone anyway. Rejected.
- **Subdividing in BG-1's point expansion** (scanner tuning). Points it adds after the calibration chain would lie on straight chords, so the warp has to add its own (Q3).

**Work in flight:**
- **target-steps.** A cue's steps light groups, and groups can hold zones, so stepping across zones needs nothing here. P5 merges after target-steps P1 (`vibes/library.clj`). Nothing builds on `:zone-pattern`.
- **grid-addressing.** Nothing here saves a cue reference.
- **file-format-versions.** If the alpha has been tagged when P2 builds, a saved Corner Pin "given a new meaning" raises the rig file's format under that plan's rule (`plans/2026-12-13-file-format-versions/00-plan.md` § 9.1). Before the tag, No Users Yet holds.

**Speed:** no claim. The calibration chain runs on each engine's thread, every frame. Corner Pin is in every laser's default chain, so P2 solves once a frame and keeps the rest path. The integrator reads the scorecard before and after P2 (`clj -M:<platform>:test scorecard`).

## 10. Phases and lanes

| Phase | Branch | What | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `projection-geometry/p1` | `animation.warp` (lens, subdivide), the Lens effect, README | `warp-test`, `calibration-test`, `effects-pin-test`, `effects-coverage-test`, `registry-property-test` | — |
| P2 | `projection-geometry/p2` | `quad-map`, Corner Pin as a homography, LE2 | `warp-test`, `shape-test`, `effects-pin-test` | — (P1 and P2 both create `warp.clj`; the second to merge resolves it) |
| P3 | `projection-geometry/p3` | Scanner Geometry | `calibration-test`, `effects-pin-test` | P1 |
| P4 | `projection-geometry/p4` | Grid Warp, its param type, editor, events | the P4 list | P3 |
| P5 | `projection-geometry/p5` | zones draw: routing, compose, audience, the label | the P5 list | P2, target-steps P1 |
| P6 | `projection-geometry/p6` | the zone UI and the test pattern's outlines | the P6 list | P5 |

P1 and P2 can run as two lanes. The rest is one agent in order: P3 and P4 share `calibration.clj`, and P5 and P6 share `routing/rig.clj` and `projector.clj`.

## 11. Questions for the owner

- **Q1 · Corner Pin's maths.** Today it bends the lines between the corners of a keystoned picture.
  - ★ **A: a homography everywhere**, in cues and in calibration. Lines stay straight, and parallelograms are unchanged. A quad that isn't convex (a corner dragged across, a bow-tie) maps bilinearly, as today. Cost: an animated cue whose corners cross switches maps at the crossing.
  - B: two effects, a new "Keystone" (homography) for calibration, with Corner Pin left bilinear. Cost: a second near-copy effect.
  - C: a Perspective switch on Corner Pin. Cost: one more control, and two maths kept.
  - *Blocks P2.*
- **Q2 · Which multi-point warps.**
  - ★ **A: both**: Scanner Geometry sliders (pincushion, bow, linearity and shear per axis; P3, no new UI), then Grid Warp (a mesh you drag; P4, a new param type and editor). Sliders fix a scanner's own shape quickly, and the mesh fixes whatever's left.
  - B: Grid Warp only. Cost: the galvo pincushion takes many drags.
  - C: sliders only. Cost: an uneven wall can't be fixed.
  - *Blocks P3, P4.*
- **Q3 · Points between points.** A warp moves only the points a frame has, so a Square's straight 4-point sides stay straight under a lens fix.
  - ★ **A:** Lens, Scanner Geometry and Grid Warp add points every 0.1 along longer lit lines, but only while they bend. Cost: more points on sparse shapes (a 16-point Square becomes about 64). The fit guard ran before them, and a Decimate earlier in the chain doesn't see those points: put Decimate last.
  - B: no added points; content must be dense (the test pattern is).
  - C: a separate "Smooth Lines" calibration effect you add by hand.
  - *Blocks P1.*
- **Q4 · Several projection zones per laser** (virtual projectors: saved, but nothing makes one, and no frame has reached one since `a2043c27`).
  - ★ **A: finish them** (P5, P6). A zone is a box on its laser's field, with its own groups. Cues sent to those groups draw in the box, through the laser's calibration and safety zone.
  - B: delete them now: about 15 src sites and 12 test files, including the vibe audience tests for them (`library_test.clj:92-96`, `:741-745`), which are safety tests and need your yes.
  - C: leave them as dead data.
  - *Blocks P5, P6.* This overrides your Q4 "Not now" of 2026-11-19, and answers ui-consolidation Q-U6.
- **Q5 · The name in the UI.**
  - ★ **A: "Zone"** ("+ Add zone", "Zones on lasers"). The code keeps `:virtual-projectors`, with no rename churn.
  - B: rename the key too (`:projection-zones`), about 15 src sites and 25 test files.
  - C: "Area", which avoids sounding like "safety zone".
  - *Blocks P6.*
- **Q6 · Audience (the audience gate, so it needs your yes).**
  - ★ **A:** a zone has no switch of its own that narrows anything. A laser scans the audience if its own switch is on or a zone of it is tagged or in Crowd Scanning. Each group of a zone on such a laser is an audience group. This only adds audience groups, except in one hand-edited case: a laser out of All whose zone is tagged no longer makes All an audience group, since neither draws All.
  - B: today's reading, kept as is (a crowd zone makes All an audience group even then).
  - *Blocks P5.*
- **Q7 · Zone outlines in the test pattern** (`test-pattern-frame`, a safety-stage fn, so it needs your yes). They're drawn before calibration, at the pattern's brightness, and clipped by the safety zone like the grid.
  - ★ **A: yes**, so you can place a zone on the wall.
  - B: no, and you place zones by playing a cue at them.
  - *Blocks P6.*

Reply all ★, or name the ids you'd change.
