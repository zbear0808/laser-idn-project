# Views that follow cljfx: native values, kept names, timers that end with their node, an id on every control

**Status:** In progress (P3 built by show-recovery Q3: `7ec6bd0f`, `01cdd279`, alpha wave 2)   **Last verified against:** `70b87435`
**Depends on:** performance-recording/T2 (P7 only)   **Supersedes:** none   **Related findings:** V5, V6, V7, V8, V10, V14; 01 #7, #8, #11, #13, #14 (01 QW5 and MR4, the view part of item 3.10)

## Start here

- **What it builds:** item 3.10's view part, 01 QW5 (#7, #8, #13) and 01 MR4 (#14). 01 #11 is already built (lane E, `924cb31d`). Paths are under `src/laser_show/` unless they start with `test/`.
- **Tier 1.** No change touches a tier-2 path: no saved file, wire format, outside API, driver lifecycle or safety item. D1 ★ leaves the SHOW LOCK switch alone, because changing it would make the plan tier 2 (rule 5, the show lock). Most phases are tier 0 on their own. It uses the full template because it has seven phases.
- **The leads, checked against the code:**
  - V5 is justified: both reads must answer the platform before they return. P1 adds a gate so no third one appears.
  - V6: none of the stores is app state in disguise, and none risks a stale closure.
  - V7 is false: `swap-state` is cljfx's own local-state updater, made once per instance.
  - V8 is false at the 14 sites it names. 01 #8 is real in four other controls, and in two more in the timeline (P7).
  - V10 was measured: two parents read state for a child. The rest stay as they are, each with a reason.
  - V14: one timer outlives its table.
- **Size:** S–M overall, in seven phases of size S. P7 waits for performance-recording T2.
- **Next is** P1. Read first: `docs/CLJFX_STATE_MANAGEMENT.md` § "Reactive state in this app", `docs/STALE_CLOSURES.md` § What to do, and the ns docstring of `views/components/applied_value.clj` (:1-28).

## Decisions for the owner

"All ★" is a complete answer.

| # | Question | ★ Recommended | Other options |
|---|---|---|---|
| D1 | SHOW LOCK pressed twice before a render (`views/tabs/perform.clj:65-71` sends `{:locked? (not locked?)}`) | Keep it as it is. Two quick presses lock it, and a lock that a double press can't undo is the safer reading. The switch stays out of this tier-1 plan. | Send the button's own state, as P2 does for AUTO. That is tier 2 (rule 5) and needs tech-debt/10's review, the owner's yes and a `Safety-reviewed:` trailer. |
| D2 | A gate for controls without an `:id` | A count per file that may only go down (P1), with the same shape as the colour and reflection baselines | Only the rule in AGENTS.md, as today; or no baseline and an id on all ~120 controls in one branch |
| D3 | A name typed into a dialog header or a list row, then clicked away from | Kept: it applies on focus loss, as `commit-field` and the BPM field do. Escape still cancels. | Dropped, as today (`inline_edit.clj:33-38`, `list.clj:407-412`) |
| D4 | Long components (V10) | Split only where a parent subscribes for a child: P5 now, the timeline editor in P7. Each split is pinned by a render count. | Also split every component over ~100 lines just to make it easier to read, after audition/p1, audition/p6 and decision 30; or split nothing |

## 1. Current behaviour (file:line)

**V5: views that read `state/get-raw-state`** (*Read*). Only two UI namespaces require `laser-show.state.core`, and each reads at input time:
- `views/key_triggers.clj:38` reads the app map inside the scene's key filter (`:35-66`). It must decide `.consume` before the filter returns.
- `views/components/list_dnd.clj:81-86` (`get-ui-state`) reads `[:list-ui id :dragging-ids]` inside DRAG_OVER, ENTERED and DROPPED (`:230`, `:252`, `:273`, `:300`, `:315`). `acceptTransferModes` must be called during the event.

`get-raw-state`'s docstring names exactly this use, "a callback when its input comes" (`state/core.clj:109-116`). Nothing prevents a render-time read: `.clj-kondo/config.edn:78-79` (`ui-code`) bans only `device-io`.

**V6: atoms in views** (*Read*).

| Store | What it holds | Verdict |
|---|---|---|
| `list_dnd.clj:136` `current-drop-target-node` (defonce) | the row that shows the drop marker | A gesture store. There is one pointer, so one drag at a time, and drop and drag-done clear it (`:198-200`, `:276-282`, `:312-325`). Keep. |
| `list_dnd.clj:182` `dragging-in` | the list a row's drag started in, until its drag-done | One per node, on the FX thread. Keep. |
| `list_dnd.clj:224` `drop-position-atom` | the last drop position, so `:list/update-drop-target` is sent only when it changes | One per node. Keep. |
| `drag_drop_cell.clj:78-87` `!formats` | one `DataFormat` per drag type | JavaFX's format registry is global and refuses a duplicate. Keep. |
| `visual_editors/timeline_editor.clj:806-809`, `:831` `detail-drag` (defonce) | the resize press's `[y height lanes-height]` | A gesture store for the whole process. There is one editor (`dialogs/timeline_cue_editor.clj:89`). It moves into the editor's ext-state in P7. |
| `visual_editors/canvas_interaction.clj:94-98`, `:236-246` | a canvas's drag, hover and preview | One per canvas, on its user data (ns docstring §3). Keep. |
| `applied_value.clj:54-56`, `:206`; `clock_view.clj:22-24`, `:78` | how many controls are attached and how many timers run | Counters for tests (`attached-count`, `running-timers`). Keep. |

**V7: `swap-state` passed as a prop** (*Read*). `measured.clj:22-37` and the timeline's `header.clj:51-250` get `swap-state` from `fx/ext-state`. cljfx makes it once per instance, `(partial swap! a)`, and gives the same one on every advance (cljfx 1.10.6 `lifecycle.clj:813-814`, `:838`), so a closure over it never goes stale. This is the local state the docs allow for "node dimensions and gesture state" (`docs/CLJFX_STATE_MANAGEMENT.md:21`).

**V8: `:on-change (fn [on?] …)` closures** (*Read*).
- All the sites it names (`views/tabs/projectors.clj:227`, `:301`, `:342`; `tabs/vibes.clj:226`, `:309`; `tabs/zones.clj:198`, `:206`, `:226`; `zone_map_pads.clj:106`) are `applied-value/applied-control`'s `:on-change`. That function takes the control's new native value and is kept in `:user-data`, which the listener reads when the input comes (`applied_value.clj:146-162`, `:243-256`). So each one sends a stable id and what the user changed, which is the docs' rule.
- `zones.clj:206` and `:226` send a toggle that the handler decides from `:state`.
- `projectors.clj:94`, `:108`, `:260`, `:371` and `vibes.clj:127` are `commit-field`'s `:on-commit`, which takes the typed text (`commit_field.clj:69-95`).

**01 #8, as it really is** (*Read*). These controls work out their new value from the one they last rendered, so two presses before a render send the same value twice and the second press's intent is lost: SHOW LOCK `perform.clj:71` (D1); AUTO `views/components/vibe_rotation.clj:63-69`; Uniform Scale `visual_editors/custom_param_renderers.clj:392-397` (no `:id`); Clamp after this transform `transform_advanced.clj:19-27` (newly found); and, after performance-recording T2, the timeline's mute toggle `timeline/header.clj:236-245` and tempo lock `timeline_editor.clj:710-721`. Snap's `{:toggle? true}` (`timeline_editor.clj:757`) and the pipeline's `:fx/event` placeholder (`events/core.clj:947-979`) are the two fixes already in use.

**V10: long components.** Lengths are measured from the `defn` to the form's end. "Ran" means the views harness at `70b87435` on an LRU of 512, run from a probe in the scratch folder.

| Component | Lines | Reads | Reads for a child | Re-runs less after |
|---|---|---|---|---|
| `editor-body` `timeline_editor.clj:872-1027` | 156 | `show-target-explain`, `bpm`, `timeline-transport`, `list-ui-state` (`:880-902`); ext-state's view | transport and bpm for the toolbar; explain for the header and the inspector | after T2 (P7): on play or pause, only the toolbar would run (*unverified*) |
| `toolbar` `timeline_editor.clj:674-798` | 125 | nothing (`mtc-chip` reads its own data) | – | It gets new `zoom-view!` and `fit!` functions on every body render (`:892-901`, `:916`), so it runs on every scroll (*Read*). After T2. |
| `generic-grid-cell` `grid_cell.clj:105-242` | 138, of which 32 are docstring | nothing | – | audition/p1 rewrites its gesture |
| `grid-cell` `grid_cell.clj:280-385` | 106 | 12 per-cell subscriptions | `can-paste?` and `document-id`, only for its menu | No split. *Ran* over three cells: copying a cue ran 0 bodies (`can-paste?` stays true); the first copy of effects ran each cell's two bodies once; a second copy ran 0. |
| `projector-config-panel` `projectors.clj:695-797` | 103 | `active-projector`, `list-ui-state`, `projector-effect-ui-state`, `projector-effect-chain` (`:701-722`) | the last three, only for the right column | P5. *Ran* today: one parameter edit and one move of the drop target each run the panel once (the parameter edit runs 13 bodies in all). After: the panel runs 0 times (expected). |
| `projector-basic-settings` `projectors.clj:197-280` | 84 | `projector-driver`, `driver-descriptor` | none | – |
| `modulator-param-control` `modulator_param_control.clj:484-595` | 112 | nothing | – | audition/p6 adds a readout here |
| `corner-pin-visual-editor` `custom_param_renderers.clj:126-237` | 112 | nothing | – | Half of it is the canvas's data and an allow-listed palette (`test/laser_show/css/colour_literals_test.clj:38-40`) |
| `actions-row` `keyframe_modulator_panel.clj:387-487` | 101 | its own `target-groups` (`:413-414`) | – | Its parent (`:493-625`) reads `target-groups` for `timeline-row` (`:599-600`). P5. *Ran*: a new zone group runs the panel, `timeline-row` and `actions-row` once each. After: the panel runs 0 times (expected). |
| `pad` `vibe_pads.clj:58-157` | 100 | five reads, keyed by its role or its cue (`:64-67`, `:50`) | none | Waits on decision 30. A press re-runs only its own pad (`vibe-pads-test/a-pad-renders-when-its-cues-label-changes-test`). |

**V14: timers** (*Read*).
- `clock_view.clj`'s AnimationTimer starts in `:on-created` and stops on `:on-advanced` and `:on-deleted` (`:81-84`, `:96-104`). This is pinned by `test/laser_show/ui_test/preview_test.clj:149-156` and `rig_card_test.clj:257-337`.
- `applied_value.clj`'s PauseTransition stops in `detach!` (`:208-212`). This is pinned by `applied_value_test.clj:83` and `color_picker_test.clj:91`.
- Two one-shot timers outlive their node. `commit_field.clj:41-55` (300 ms) only puts the field's own text back: harmless. `show_table.clj:517-525` (500 ms) dispatches `:shows/start-edit` even when the table has gone: its lifecycle (`:700-701`) has no `:on-deleted`, and a tab switch remounts the whole tab (`views/root.clj:68-82`), so the row comes back being edited.

**01 #7, #13, #14** (*Read*).
- The header name field and a list row's rename field cancel on focus loss (`inline_edit.clj:33-38`, `list.clj:407-412`).
- `inline_edit.clj:22-50` and `:72-89` install their listeners in `:on-created` with values from the first render (`on-cancel`, `on-start-edit`). The comment at `:72` says "on every render".
- `canvas_interaction.clj:376-380` calls `on-scroll` a second time when it throws `ArityException`. Only `test/…/canvas_interaction_test.clj:61` passes `:on-scroll`.
- `views/root.clj:57-62` and `:264-266` put an env that nothing reads (no `ext-get-env` in `src/`), and the ns docstring's `:8` names it.
- `views/components/title_bar.clj:39-43` defines aliases with no caller.
- The reflection baseline still lists 5 warnings for `canvas_interaction.clj` (`test-resources/reflection-baseline.edn`).
- *Ran*: a grep finds 394 static ids in `views/`, 66 named by no test; a reader scan finds 121 of 345 control maps without an `:id` (`tabbed_bank.clj` unread, for its `::theme/…`). The interactive untested ones are in P6 and P7.

## 2. Root cause

- No rule stops a view reading a snapshot during render, so the two justified reads look like debt (V5).
- A toggle sends `(not rendered)` instead of the native value the control already has (01 #8).
- Two text fields were written before `commit-field`'s rules existed. They cancel on blur and keep their first render's callbacks.
- One timer has no `:on-deleted`.
- Two parents read state that only one child shows.
- AGENTS.md asks for an id on every new control, but nothing counts them.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The `:fx/event` placeholder (`events/core.clj:947-979`); cljfx event props skip renders (`*in-progress?*`, cljfx `lifecycle.clj:161`, `:169`) | P2: `:on-selected-changed` with `:auto? :fx/event` and `:value :fx/event`, as `projectors.clj:408-409` already does |
| `commit-field` (`commit_field.clj:57-97`): Enter or focus loss; unchanged text sends nothing; listeners read `:user-data` | P3's rule for the two name fields |
| The `::done` flag of `commit-on-press!` (`show_table.clj:606-614`) | P3: Enter or Escape marks a field done, so its blur sends nothing more |
| `:on-deleted` as in `clock_view.clj:103` and `applied_value.clj:250` | P4: the table's slow click stops with the table |
| The repo's lifecycle wrappers, each on `fx/ext-on-instance-lifecycle`: `clock-view/ext-clock-redraw` (`clock_view.clj:86-104`, timers), `applied-value/applied-control` (`:221-256`, native edits), `commit-field`, `measured/measured` (`measured.clj:28-37`, sizes), `gesture/capture!` (presses), `key-triggers/wrap-scene` (`key_triggers.clj:96-104`) | Each phase's listeners and timers go through one of them. 01 #13 read all 28 `:on-created` sites; only `inline_edit.clj`'s keep render-time values (P3). |
| `laser-show.views.harness` (`test/laser_show/views/harness.clj:44-213`: `each-render`, `ran-of`, `ran-types`) | P5's render-count pins (also how today's counts were measured) |
| `colour_literals_test.clj` and `test-resources/colour-literal-baseline.edn`; `laser-show.reflection-check/report` (`test/laser_show/reflection_check.clj:58-87`) | P1's control-id gate takes their shape and their verdicts |
| kondo's ns-groups `ui-code` and `app-state` (`.clj-kondo/config.edn:57`, `:61`) | P1's gate. *Ran* in a scratch copy: a view that requires `state.core` fails, and the two exempt namespaces pass. |

## 4. Changes per namespace

**P1 · Gates.** Branch `tech-debt/12-p1`.
- `.clj-kondo/config.edn` (existing, `:78-79`): `ui-code` discourages `app-state` at `:error`. The message: "Views read app state through their :fx/context; a native listener that must answer before it returns reads one state/get-raw-state snapshot (state/core.clj:109-116)". Two exemptions turn it off: `laser-show.views.key-triggers` and `laser-show.views.components.list-dnd`.
- **NEW** `test/laser_show/views/control_ids_test.clj`. It reads `views/**` the way the colour gate does (`read` with a resolver, no namespace loaded) and counts, per file, the "controls without an id" defined in § 7. It compares the counts with **NEW** `test-resources/control-id-baseline.edn` (`{"laser_show/views/x.clj" n}`) and gives the verdicts of `reflection-check/report`. No existing gate counts ids, which is why it is new (D2).

**P2 · Toggles send what the user did** (01 #8). Branch `tech-debt/12-p2`.
- `vibe-rotation` (`vibe_rotation.clj:63-69`): `:on-action {… :auto? (not auto?)}` becomes `:on-selected-changed {:event/type :vibe/set-auto :auto? :fx/event}`.
- `custom-param-renderers/scale-visual-editor` (`:392-397`): `(assoc on-uniform-change-event :value :fx/event)`, plus `:id "scale-uniform"`.
- `transform-advanced/control` (`:19-27`): `:on-action … :value (not clamp?)` becomes `:on-selected-changed` with `:value :fx/event`.
- No handler changes.

**P3 · Typed names are kept** (01 #7; inline_edit from 01 #13; MR4's ids). Branch `tech-debt/12-p3`.
- `inline-edit` (`inline_edit.clj:22-89`):
  - The field's focus listener reads `{:value :on-commit :on-cancel}` from its `:user-data`. On blur it sends `(assoc on-commit :name text)` when the text differs from `:value`, otherwise `on-cancel`, unless the field is `::done`. Enter and Escape mark it done.
  - The label gets a plain `:on-mouse-clicked` fn, and the `ext-let-refs` wrapper goes.
  - **NEW** prop `:id-prefix` gives the ids `<prefix>-name-label` and `<prefix>-name-field`. The callers set it: `cue_chain_editor.clj:311` "cue-chain", `effect_chain_editor.clj:112` "effect-chain", `timeline_cue_editor.clj:96` "timeline".
- `list/rename-text-field` (`list.clj:401-426`): the same rule through `list-address` (`:55-62`). Its `:user-data` is `{::rename {:item-id :current-name}}`, which `::address` lookups pass over. Its id is `(str "list-rename-" item-id)`.
- Footer ids: `cue_chain_editor.clj:437`, `:449`, `:463` get `cue-chain-triggers`, `cue-chain-new-show`, `cue-chain-close`; `effect_chain_editor.clj:168`, `:173`, `:182` get `effect-chain-active`, `effect-chain-triggers`, `effect-chain-close`.

**P4 · Lifetimes and leftovers** (V14, 01 #13). Branch `tech-debt/12-p4`.
- `show-table` (`show_table.clj:700-701`): `:on-deleted stop-slow-click!` (`:507-510`).
- `canvas-interaction` (`:371-383`): `on-scroll` is called once, with its map (docstring `:214`). The five reflective calls are hinted (*Read*: `.isFocusTraversable` and `.requestFocus` on the destructured canvas `:270-271`, `.setStyle` `:335`, `.consume` on the unhinted key and scroll events `:369`, `:383`), and its baseline entry goes down to what `clj -M:mac-arm:reflection` prints.
- `views/root.clj`: `layout-config` (`:57-62`), the `fx/ext-set-env` wrapper (`:264-266`) and docstring line `:8` go.
- `title_bar.clj:39-43`: the `:leading` and `:trailing` aliases go. Nothing in `src`, `test` or `dev` uses them.

**P5 · Children subscribe for themselves** (V10, D4). Branch `tech-debt/12-p5`.
- `projectors` (`projectors.clj:695-797`): **NEW** private `effect-column [{:keys [fx/context projector-id]}]` reads `subs/projector-effect-chain` (`subs.clj:1165`), `subs/projector-effect-ui-state` (`:1148`) and `(fx/sub-val context get-in [:list-ui [:projector-effects id] :selected-ids])`, as `calibration-controls` reads (`projectors.clj:607`). It returns the right `inspector-column` as today (same id, same children, `safety-section` mounted as before). The panel keeps only `active-projector`. No colour literal moves: the right column has none.
- `keyframe-modulator-panel` (`:599-600`): `timeline-row` (`:354-385`) reads `target-groups` itself when `param-type` is `:zone-group-id`, as `actions-row` does.

**P6 · Tests for controls nobody drives** (MR4). Branch `tech-debt/12-p6`. Tests only (§ 8).

**P7 · The timeline, after performance-recording T2.** Branch `tech-debt/12-p7`.
- The header's mute toggle sends its native state (`header.clj:236-245`). The tempo lock sends `(when on? global-bpm)` from its own state (`timeline_editor.clj:710-721`).
- `detail-drag` moves into the editor's ext-state, beside `:detail-h`.
- `editor-body`'s reads for the toolbar move into the toolbar, after a harness count of the body as it is then.
- `header.clj`'s two reflective calls are hinted.
- The toolbar's ids get the test listed in § 8.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `::done` in a name field's node properties (P3) | a runtime marker on the node, on the FX thread | the field's own Enter and Escape handlers | no |
| `:user-data` of the name fields (P3) | the node, set by each render | cljfx | no |
| `[:list-ui [:projector-effects id] :selected-ids]` (P5, read only) | UI state (`state/domains.clj`) | `:list/select-item` and the rest (`events/handlers/list.clj:471-499`) | no |
| `:detail-drag` (P7) | the timeline editor's `fx/ext-state` | its resize strip | no |

There is no new app-state key, and no phase writes app state outside the event pipeline.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:vibe/set-auto {:auto?}` | yes (`events/handlers/vibes.clj:237` → `vibes/engine.clj:670-683`) | `vibe_rotation.clj:69`, now on `:on-selected-changed` | yes, unchanged |
| `:chain/set-clamp-after {:value}` | yes (`events/handlers/chain/core.clj:63`) | `transform_advanced.clj:26` | yes, unchanged |
| `:chain/update-param {:param-key :uniform? :value}` | yes | `custom_param_renderers.clj:397` | yes, unchanged |
| `:cue-chain/set-name`, `:effect-chain/set-name`, `:timeline/set-name` | yes | the three callers' `:on-commit`; P3 also sends them on blur | yes |
| `:list/commit-rename` | yes (`events/handlers/list.clj:408-418`) | `list.clj:420-423`; P3 also on blur | yes |
| `:shows/start-edit` | yes (`events/handlers/shows.clj:413`) | `show_table.clj:523`, no longer after the table goes | yes |

No event shape changes, no effect is added, and no new event routes.

## 7. Data examples and invariants

Two native presses with no render in between (P2):

| Control (shown) | Events today | State today | Events after | State after |
|---|---|---|---|---|
| AUTO (off) | `{:auto? true}` ×2 | on | `{:auto? true}`, then `{:auto? false}` | off |
| Uniform Scale (false) | `:value true` ×2 | true | true, then false | false |
| Clamp after (true) | `:value false` ×2 | false | false, then true | true |
| SHOW LOCK (unlocked; D1 ★) | `{:locked? true}` ×2 | locked | unchanged | locked |

A name field that shows "Opener" (P3, D3 ★):

| Input | Today | After |
|---|---|---|
| "Closer", then Enter | renamed, one undo step | the same (its blur sends nothing more) |
| "Closer", then a click on Close | dropped | renamed "Closer", one undo step |
| "Closer", then Escape | cancelled | cancelled, no undo step |
| nothing typed, then a click away | cancelled | cancelled |
| "", then a click away | cancelled | as Enter with "" does today |

Render counts (P5). "Today" is *Ran*; "after" is the pin's target.

| Change | Today | After |
|---|---|---|
| a parameter of the selected calibration effect | panel 1, right column 1, the editor's bodies | panel 0, `effect-column` 1, the rest the same |
| the list's `:drop-target-id` | panel 1, and the list's rows | panel 0 |
| the projector renamed | panel 1, and the left column's bodies | the same |
| a zone group added (keyframed Zone Selector) | panel 1, `timeline-row` 1, `actions-row` 1 | panel 0, the rest the same |

What counts as a control without an id (P1):

| Code | Counted? |
|---|---|
| `{:fx/type :button :text "Close" :on-action …}` | yes |
| `{:fx/type :button :id "x" …}` | no |
| `{:fx/type applied-value/applied-control :desc {:fx/type :check-box :id "y"}}` | no (the inner map has its id) |
| `{:fx/type :h-box :on-value-changed …}` | yes (an `:on-action`, `:on-selected-changed`, `:on-value-changed` or `:on-text-changed` on any keyword type counts) |
| `(cond-> {:fx/type :button} id (assoc :id id))` | yes (a known gap: give it a literal id to bring the count down) |
| `#_{:fx/type :button}`, or a map inside `(comment …)` | no |

Invariants:
- No event's shape changes, and a single press does what it does today.
- No new app-state key.
- Any timer or listener that a phase adds or touches ends with its node.
- Ids are stable strings, unique within their window.
- Splits stay inside their namespace. No NEW view namespace.
- No colour literal moves to another file or out of its palette form (`colour_literals_test.clj:29-42`). If one ever must, the same commit moves its count to the new file's entry, keeping the total unchanged, and says so in the message. It lands after tech-debt/01's token commit for that file, if there is one.
- Counts in either baseline only go down.
- No phase touches `animation/`, `routing/` or `services/`, so no contact sheet is needed.
- No phase touches a file on the safety stage's list. P5 moves where `safety-section` is mounted, not what it does.

## 8. Tests (named test vars + fixtures)

The UI namespaces keep their `fixtures/with-toolkit` (:once) and `fixtures/with-app` (:each). Each state assertion after an input is wrapped in `ui/wait-for!`, or follows `events/flush!` when the assertion is that nothing changed. Tests assert state, not words, because controls-map/p4 rewrites labels. Rule 12: each phase's "stay green" list is what must not change, and a pin marked "first" is committed before the change.
- **P1:**
  - NEW `laser-show.views.control-ids-test/no-file-over-its-count-of-controls-without-an-id-test`;
  - `…/what-counts-as-a-control-without-an-id-test` (§ 7's table);
  - `…/report-test` (a file over its count, a file under it, a file with none and an entry);
  - `clj -M:kondo --lint src test --parallel --fail-level warning` at 0 errors and 0 warnings.
- **P2:**
  - NEW `laser-show.ui-test.perform-test/auto-pressed-twice-before-a-render-ends-off-test` (two `.fire` calls in one `ui/on-fx-thread`, then `events/flush!`);
  - NEW `laser-show.ui-test.transform-clamp-test/clamp-box-pressed-twice-before-a-render-keeps-its-value-test`;
  - NEW `laser-show.ui-test.transform-clamp-test/uniform-scale-pressed-twice-before-a-render-keeps-its-value-test`.
  - These stay green: `perform-test/auto-switch-and-countdown-test` (`:310`), `transform-clamp-test/advanced-clamp-is-collapsed-and-edits-only-the-selected-transform-test` (`:14`), `laser-show.vibes.engine-fuzz-test` (it sends `{:auto? bool}` itself, `:248`), `laser-show.events.handlers.vibes-test`.
- **P3:**
  - NEW pins that pass on the old code, committed first: `laser-show.ui-test.dialogs-test/enter-renames-a-chain-once-test`, `…/escape-keeps-a-chains-old-name-test` and `laser-show.ui-test.cue-chain-list-test/escape-keeps-a-rows-old-name-test`.
  - Then NEW, covering the three dialogs and one row: `laser-show.ui-test.dialogs-test/a-chain-name-typed-then-clicked-away-is-kept-test` and `laser-show.ui-test.cue-chain-list-test/a-row-name-typed-then-clicked-away-is-kept-test`.
  - These stay green: `cue-chain-list-test/list-shortcuts-do-not-act-while-renaming-test` (`:213`), `dialogs-test/each-dialog-opens-with-its-expected-title-test` (`:192`), `laser-show.ui-test.main-window-test` (it finds "⚡ Triggers..." by its text, `:239`), `laser-show.events.list-handlers-test`, and `laser-show.views.child-context-retention-test`.
- **P4:**
  - NEW `laser-show.ui-test.shows-tab-test/a-slow-click-then-another-tab-starts-no-edit-test`: one click on the only selected row's Artist cell, then `{:event/type :ui/set-active-tab :tab-id :grid}`, a 700 ms wait and `events/flush!`; `[:ui :shows :editing]` stays nil.
  - NEW `laser-show.ui-test.canvas-interaction-test/a-scroll-consumer-runs-once-test`: a consumer that throws an `ArityException` of its own runs once.
  - These stay green: `canvas-interaction-test/scroll-reaches-the-canvas-consumer-test` (`:52`), `shows-tab-test`, `main-window-test`, `menu-bar-test`, `app-lifecycle-test`, `laser-show.renderer-wiring-test`.
  - `clj -M:mac-arm:reflection` passes with the lowered baseline.
- **P5:**
  - NEW `laser-show.views.tabs.projectors-test/a-calibration-edit-runs-the-effect-column-not-the-panel-test`, with `h/each-render` on `h/lru-512` and § 7's first three rows;
  - NEW `laser-show.views.components.visual-editors.keyframe-modulator-panel-test/a-new-zone-group-runs-the-timeline-row-not-the-panel-test`.
  - These stay green: `child-context-retention-test/outgoing-props-are-context-free-test` (its projector branch, `:294-318`), `…/unchanged-child-props-still-track-selection-and-groups-test` (`:379`), `-n laser-show.ui-test.calibration-editor-test`, `-n laser-show.ui-test.safety-editor-test`, `-n laser-show.ui-test.projectors-layout-test`.
- **P6** (all NEW):
  - `laser-show.ui-test.vibes-test/duplicate-and-move-a-vibe-test` (`#vibe-duplicate`, `#vibe-move-up`, `#vibe-move-down`, `tabs/vibes.clj:91-103`);
  - `laser-show.ui-test.rekordbox-import-test/choose-usb-and-xml-ask-for-their-source-test` (the `:fx/show-file-chooser` effect stubbed; its `:mode`, `:directory` or `:open`, and its `:on-result`; `events/handlers/rekordbox_import.clj:85-104`);
  - `laser-show.ui-test.modulator-editor-test/keyframe-driver-edge-normalize-and-time-unit-change-the-modulator-test`;
  - `laser-show.ui-test.trigger-editor-test/clear-all-and-cancel-learn-test` (`trigger_bank.clj:134`, `:174`);
  - `laser-show.ui-test.step-grid-test/follow-pads-box-sets-the-step-grid-test` (`step_grid.clj:500`);
  - `laser-show.ui-test.zones-test/duplicate-a-zone-map-test` (`zone_maps_panel.clj:277`).
- **P7:** NEW `laser-show.ui-test.timeline-editor-test/toolbar-toggles-change-the-view-test`. It covers follow, inspector, add folder, ruler bars, snap value, to start, length auto, tc fps and the header's add track. It also takes a harness count of `editor-body` before and after, and a double-press test for the mute toggle and the tempo lock.

## 9. Out of scope / alternatives considered

- **`grid_cell.clj`:** audition/p1 owns the gesture and the wrong docstring at `:123`, and controls-map/p4 the menu's words, both after item 1.6. No split: a cell runs only when what it shows changes (*Ran*, § 1).
- **`vibe_pads.clj` and Perform's layout:** decision 30, dark-means-dark and controls-map. P2 changes one prop of AUTO in `vibe_rotation.clj` and nothing in Perform's layout.
- **The canvas cursor set by hand** (`canvas_interaction.clj:334-335`): left, as it causes no visible bug. An inline `-fx-cursor` outranks `.setCursor`, so a cursor cljfx owned would need the hover in a prop: one render per hover.
- **`preview.clj:433`** `(str zone-color "40")`: tech-debt/01 (colour).
- **The Link button** chooses its event from the state it rendered (`toolbar.clj:224-227`). That is not a toggle of one value, and honest-status and dark-means-dark own `toolbar.clj` now.
- **A NEW subscription for P5's selected ids:** subs.clj is tech-debt/11's file, so P5 uses `fx/sub-val … get-in` instead.
- **Moving the drop marker's node onto its Scene:** this was considered and not done. With one pointer it fixes nothing.
- **Replace or refactor (rule 12):** refactor in place everywhere. View namespaces are refactored and never regenerated. Nothing is replaced, and no saved file or add-on surface is touched.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1 gates | `tech-debt/12-p1` | the `ui-code` entry in `.clj-kondo/config.edn`; `control_ids_test.clj`, `control-id-baseline.edn` | `-n laser-show.views.control-ids-test`; kondo | – |
| P2 toggles | `tech-debt/12-p2` | `vibe_rotation.clj`, `transform_advanced.clj`, `custom_param_renderers.clj:392-397` | `-n laser-show.ui-test.transform-clamp-test`, `auto-pressed-twice` | P1 |
| P3 names | `tech-debt/12-p3` | `inline_edit.clj`, `list.clj:401-426`, the chain dialogs' headers and footers | `-n laser-show.ui-test.dialogs-test -n laser-show.ui-test.cue-chain-list-test` | P1 |
| P4 lifetimes | `tech-debt/12-p4` | `show_table.clj:700`, `canvas_interaction.clj`, `root.clj:8,57-62,264-266`, `title_bar.clj:39-43`, `reflection-baseline.edn` | `-n laser-show.ui-test.shows-tab-test -n laser-show.ui-test.canvas-interaction-test`; reflection | P1 |
| P5 subscriptions | `tech-debt/12-p5` | `projector-config-panel`, the NEW `effect-column`, `keyframe_modulator_panel.clj:354-385,599-600` | the two P5 tests; `-n laser-show.views.child-context-retention-test` | P1 |
| P6 tests | `tech-debt/12-p6` | the six NEW tests | each of them | P1 |
| P7 timeline | `tech-debt/12-p7` | `timeline_editor.clj`, `timeline/header.clj` | `-n laser-show.ui-test.timeline-editor-test` | performance-recording T2 |

Seams:
- **tech-debt/01:** It owns the literals in every file here. The gate catches any literal that moves. If its `projectors.clj` and `custom_param_renderers.clj` commits are ready, they land first and P2 and P5 rebase; otherwise either order.
- **tech-debt/02, 05, 08, 13:** Each edits its own entry in `.clj-kondo/config.edn`, so conflicts are textual only. If 13 lists `title_bar.clj`'s aliases or `root.clj`'s env, the integrator keeps one copy. AGENTS.md's "Dependency direction" line could name P1's gate; that is the integrator's call.
- **tech-debt/04:** P6's rekordbox test stubs whichever var registers `:fx/show-file-chooser`. If 04 lands first, that var is in `events/effects/*`.
- **tech-debt/09:** This plan doesn't edit `testfx.clj` or `test_support/`. A helper it needs stays private to its test namespace, with a unique name.
- **tech-debt/10:** No event contract changes. D1's alternative would be 10's to review.
- **tech-debt/11:** This plan adds no subscription to `subs.clj`. If 11 lands first, P5 and P7 take its new requires.
- **In-flight work:**
  - performance-recording/build already edits `timeline_editor.clj` and `timeline_editor_test.clj`, so P7 waits for T2.
  - audition/p1 and p6, and controls-map/p4, own `grid_cell.clj`, `modulator_param_control.clj` and the cell menus' words. This plan doesn't touch them.
  - safe-by-default (`projectors.clj:286-350`) and dark-means-dark (`:597-675`) edit other hunks of the file that P5 edits, so either order works.
  - honest-status/p1 edits `root.clj:227-230`; P4 edits `:8`, `:57-62` and `:264-266`.
  - ci-macos-timing edits `perform_test.clj`, and P2 adds a deftest there: P2 rebases onto it, or it rebases onto P2.

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/13 § 10, optional:** when P3 touches `views/components/list.clj`, delete its 16 section-header lines. Rewrite the narration comment at `views/components/parameter_controls.clj:17` if a phase touches that file. Lower tech-debt/13's header baseline in the same commit, if 13's phase 1 has landed.

## As built

Nothing yet.
