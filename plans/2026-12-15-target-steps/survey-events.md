# Target steps survey: events, subs, input

Reviewer, read-only. Worktree `target-steps-plan` at 2ef1146d (6f7df0f4 plus the brief; no `src/` or `test/` change between them, so the lines hold at 6f7df0f4). *Read* means I read the code; nothing was run (no item needed it). Paths are under `src/laser_show/` unless they start with `test/`.

## 0. How a cue's Target is edited today (the thing target steps join)

- **Grid cue:** `:cue-chain/set-target` at `events/handlers/cue_chain.clj:117-121` writes `(h/chosen-target event)` into `[:chains :cue-chains [col row] :target]`, and `with-target` (`:113-115`) dissocs it on nil. *Read*
- **Show cue:** `:timeline/set-cue-target` at `events/handlers/timeline.clj:450-453` runs the model op `:set-cue-target` (`timeline/model.clj:1081`; its undo label "Change Show Target" is at `model.clj:1231`). *Read*
- Both of them normalize: `h/chosen-target` (`events/helpers.clj:30-37`) maps `:inherit` to nil, and `targets/normalize-target` (`routing/targets.clj:11-21`) gives nil, a keyword or a sorted vector. **A map passes through it unchanged** (its `:else t` branch). So a target-steps map put on `:target` would be stored as it is, and `cue-fallback` (`targets.clj:47-59`) would hand it on as `{:target <map> :from :cue}`, which is not a frame key. *Read*
- Views: `views/dialogs/cue_chain_editor.clj:310` and `views/dialogs/timeline_cue_editor.clj:98` (both `:on-set`). The lock refuses both events (`events/show_lock.clj:38-39`); the undo label is "Change Cue Target" (`events/handlers/history.clj:223`). *Read*
- Tests on the setter: `test/laser_show/events/cue_chain_handlers_test.clj:292-299`, `test/laser_show/events/timeline_handlers_test.clj:98`, `test/laser_show/state/history_walk_test.clj:90` (random targets), `test/laser_show/views/applied_controls_test.clj:326-333`. *Read*
- **A fact for the plan's shape choice:** every reader of `:target` expects the normal form, and there are many of them: `targets/target-refs`, `key-refs`, `cue-fallback`, `resolve-item`, `explain-cue`, `cue-refs`, `cell-badge` (`targets.clj:23-308`), `refs/rewrite-target-key` (`routing/refs.clj:40`, `:256`), `refs/cue-refs` (`refs.clj:195-204`), and `subs/routing.clj` `draw-refs`, `target-explain` and `cell-target-badge` (`:81-131`). There are two ways to go:
  - Put the steps on a key of their own (for example `:target-steps` next to `:target`). Those readers keep the normal form, and only the per-tick fallback, the ref walkers and the badge learn the new key.
  - Put them inside `:target`. Then every reader above has to branch.

  *Read*

## 1. Delete

| Where | What |
|---|---|
| `events/handlers/zone_patterns.clj` (whole, 134 lines) | `:zone-patterns/set-cue-pattern` and `new-cell`, `add-cue-reroute` and `remove-cue-reroute` (`:21-68`); `:pattern-pads/pointer`, `press`, `schedule`, `set-pad-bar` and `clear-control` (`:70-118`). `:pattern-pads/step` (`:95-99`, the STEP pulse) and the Reroute handlers survive only if their open questions keep them. *Read* |
| `events/handlers.clj:12`, `:54-55` | The routes `"zone-patterns"` and `"pattern-pads"` (keep the first if Reroute stays). *Read* |
| `events/handlers/history.clj:218` | `:chain/edit-ref-list "Edit Places"`. Its only user is the pattern's `:zones` ref-list param (`routing/zone_patterns.clj:46`). *Read* |
| `events/handlers/history.clj:277-282` | Six labels: `zone-patterns/*` (4), and `pattern-pads/set-pad-bar` and `clear-control`. Keep `add-cue-reroute` and `remove-cue-reroute` if Reroute stays. *Read* |
| `events/show_lock.clj:41-43` | The same events in `blocked-events`. *Read* |
| `events/handlers/chain/params.clj:130-140` and `chain/core.clj:83-84` | `handle-edit-ref-list` and its case. *Read* |
| `events/handlers/timing.clj:61-65`, `:76`, `:95`, `:259-263`, `:354`, require `:15` | `commit-pending-style` (on transport stop and restart), `:show-clock/pattern-due`. *Read* |
| `events/handlers/triggers.clj:3` (docstring), `:36`, `:57-59` | The `:pattern-pad` action becoming `:pattern-pads/press`. `:zone-step` (`:61-63`) goes only if the Zone step key goes. *Read* |
| `events/handlers/input.clj:16`, `:333`, `:339` | The learn name "pattern pad …"; `:pattern-pad` (and `:zone-step`) in `one-key-types`. *Read* |
| `subs/routing.clj:11`, `:133-232` | `cue-stage-effect`, `cue-zone-pattern`, `zone-pattern-at`, `pattern-fold-world`, `fold-names`, `pattern-fold`, `holds-a-zone-pattern?`, `cue-has-zone-patterns?`, `show-has-zone-patterns?`, `zone-patterns-in-use?`, `pattern-pad-bindings`, `pattern-pad`, and `pad-switch` (`:96-99`, pattern pads only). `pattern-world` (`:159-167`) is read by `step-grid` for the lasers, so it shrinks to the rig rather than going. `step-pad` (`:234-239`) goes with STEP. *Read* |
| `subs.clj:289` and `:291-296` | `:zone-pattern?` in `effect-cell-stores`; `some-effect-cell?`'s docstring (`:effect?` stays). *Read* |
| `subs/vibes.clj:304` | " (Zone pattern)" in `vibe-refused-text` (it goes only if effect-cell patterns go). *Read* |

**Tests to delete** (*Read*):
- `test/laser_show/events/zone_patterns_handlers_test.clj`: the whole file, 21 deftests. If Reroute stays, keep `add-cue-reroute-test` (`:118`) and `new-reroute-cell-test` (`:158`).
- `test/laser_show/subs/routing_test.clj`: `cue-zone-pattern-is-the-first-zone-pattern-test` (`:70`), `pattern-fold-keys-on-lane-and-display-routing-test` (`:87`), `pattern-pad-sub-test` (`:223`) and `zone-patterns-in-use-test` (`:255`).
- `test/laser_show/events/show_lock_test.clj`: `locked-zone-pattern-edits-are-refused-test` (`:650`), plus fixture lines `:100-103` and `:126`.
- `test/laser_show/events/handlers/triggers_test.clj`: `pattern-pad-action-presses-test` (`:392`), plus the `:pattern-pad` entries at `:746` and `:771`. `zone-step-action-steps-test` (`:402`) goes too if STEP goes.
- `test/laser_show/events/handlers/input_test.clj`: `relearning-a-pattern-pad-moves-its-key-test` (`:695-720`).

## 2. Change

- **`events/handlers/step_grid.clj` (298 lines): retarget it, don't delete it.**
  - The address `{:domain :entity-key :effect-instance-id}` and `locate` (`:23-34`, `chain-paths/zone-pattern-items-path`) become a cue address: a playback key `k` and the path `(conj (shows/cue-path k) <steps-key>)`. `shows/cue-path` already covers both grid cues and shows.
  - Delete the parts that are about effects:
    - `keyframes-on?` (`:70-72`) and its guards (`:97`, `:144`, `:192`, `:267`);
    - `with-first-pattern` and `create-first?` (`:120-131`), which make a `:steps` preset on a cue. For target steps this becomes "make the cue's steps from its current target";
    - the pattern-to-grid convert and the every-laser note in `handle-open` (`:143-157`).
  - The window's Rate, Step on, Offset, Restart on and Follows-the-pads controls are today `:chain/*` and `:modulator/*` param events on the pattern effect. They come in through `wrap-step-grid-control-target` (`:248-269`, wired at `events/core.clj:737`) and the view's `zone-pattern-editor/control` (`views/components/step_grid.clj:348`, `:385-393`, `:427`). Cue data is not an effect, so those controls need new `:step-grid/set-*` events (or a small param editor of their own). **Modulators and keyframes on Rate or Offset are lost** unless the plan keeps them: `history_handlers_test.clj:317` toggles a modulator on `:offset`. *Read*
- **`events/show_lock.clj:57-72` `pattern-edit?`:** the `:cue-zone-patterns` branch goes. The `:effect-chains` branch (which checks `zone-patterns/zone-stage-ids`) stays only for Reroute or cell patterns. The new set-param events must go into `blocked-events` (`:44-47` already lists every editing `:step-grid/*` event). *Read*
- **`events/handlers/chain/helpers.clj:26`:** `:cue-zone-patterns` leaves `direct-domains` unless a cue's Reroute stays. `animation/chain_paths.clj:12-16`, `:25` and `:37-46` follow (routing's survey). *Read*
- **`events/handlers/ui.clj:45`:** `close-editor` for `:step-grid-editor` stays as it is. *Read*
- **`subs/routing.clj:248-276` `step-grid`:** its input changes from the effect address to a cue key. It reads `:params` from the cue's steps rather than `(:params fx)`. `:keyframes?` goes. `:id` (today the pattern instance id, which keys the tick's `[:zone-steps id]`, `views/components/step_grid.clj:182`) becomes the playback key. *Read*
- **`subs/routing.clj:101-131`:** `draw-refs`, `cell-target-badge` and `target-explain` must show target steps: the badge text, and "Steps: …" in explain. *Read*
- **`events/handlers/triggers.clj:105`:** `quiet-action?` loses `:pattern-pad`. A trigger-map entry with an unknown `:type` yields no event (`action-event` returns nil, `:77-93`), so a stale binding is harmless. *Read*

## 3. Reuse for target steps

- **The grid model is already target steps.** The params are `{:zones rows :steps [[refs lit] …]}` with `[]` as a rest (`routing/step_grid.clj:1-6`). The edits are pure: `paint`, `toggle`, `set-length`, `add-row`, `remove-row`, `replace-row`, `move-row`, `fill-row`, `clear-row`, `clear`, `clear-step`, `fill-step`, `rotate`, `from-style`, `copy`, `paste` and `line-cells` (`:85-300`). `start-styles` and `from-style` (`:16`, `:224`) are the "Fill with…" presets. *Read*
- **Handler machinery to keep as it is:**
  - `edit` (`step_grid.clj:94-105`: normalize, no-op when unchanged, the cursor fitted);
  - the paint gesture: one undo transaction from press to release (`:51-68`, `:186-229`), with `:step-grid/paint-start` in `gesture-begin-events` (`history.clj:203`);
  - `close-editor` sealing the paint (`:159-170`);
  - the cursor (`:172-184`);
  - copy and paste through `state/clipboard.clj:16`, `:80-83`, `:145` (`:step-grid` clips), with `can-paste?` at `subs.clj:62-68`.

  *Read*
- **Undo labels:** the 17 "Edit Step Grid" labels (`history.clj:283-299`) and show-lock entries (`show_lock.clj:44-47`) carry over, renamed if the events are renamed. The `history-labels-name-real-events-test` (`history_handlers_test.clj:319`) and `blocked-events-name-real-events-test` (`show_lock_test.clj:285`) tests require every key to be a routed event. *Read*
- **Pulses:** `:pattern-pads/step` bumps `[:playback :pulses :zone-step :id]` and is skipped in blackout (`zone_patterns.clj:95-99`). `:zone-step` is one of the pulse sources (`animation/pulses.clj:17`, `animation/modulators.clj:20-32`), next to `:hit`, `:accent`, `:flash`, `:vibe`, `:any` and `:cue`. If target steps "step on a pulse", these are the choices. Keeping the Zone step key means moving this 5-line handler out of `zone_patterns.clj`. *Read*
- **Refs rename and delete:** `zone-groups/remove` runs `refs/replace-refs` (`events/handlers/zone_groups.clj:210-225`), and the projector repin does the same (`projector.clj:569`). Today the pattern's `:steps` refs are rewritten at `refs.clj:94` and `:168-170`, so that walker must learn the cue's steps. `ref-users` (`zone_groups.clj:119-123`) counts them through `refs/cues-using` and `cue-refs`. *Read*
- **Show lock:** a new set-param event needs only a `blocked-events` entry; locked open is already allowed (`show_lock_test.clj:717`). *Read*

## 4. Risks

- **Audience gating (it touches the safety rules; I propose no change there).** `vibes/library.clj:78-102` `audience-cue?` counts `targets/cue-refs` plus each enabled `:zone-patterns` stage's `:reach`. A cue whose steps light a balcony group must still count as an audience cue, so `targets/cue-refs` (`targets.clj:185-200`) has to include **the union of every step's refs**, not the current step's. The tests that pin it today through patterns, in `test/laser_show/subs/vibes_test.clj`:
  - `audience-indicators-match-full-state-for-each-role-test` (`:529`; "the pattern off" at `:532`);
  - `audience-indicators-distinguish-current-from-edited-test` (`:654`);
  - `vibe-lint-inputs-preserve-all-row-levels-test` (`:781`, `:step-on :zone-step`);
  - `vibe-pick-fx-blocks-audience-cells-test` (`:889`);
  - the fixtures `balcony-cue` and `audience-state` (`:440-454`).

  Rewrite them onto target steps rather than drop them. *Read*
- **Effect-cell patterns (an open question):** vibe tap reactions build them. `:vibe/add-reaction` uses `vibes/reactions.clj:29-66` (Zone hop, swap, shift and chase as `:zone-pattern` cells stepping on `:hit`, `:accent` or `:flash`), and `add-zone-reaction-test` (`test/laser_show/events/handlers/vibes_test.clj:562`) pins them. Dropping cell patterns removes these reactions too; swap and shift are the permutation styles. *Read*
- **Recording:** "This show moves its pictures with a zone pattern or a Reroute, so it can't be recorded into" (`timeline/recording.clj:185`, `recording_takes.clj:582`; `record-refusals-test`, `test/laser_show/events/recording_handlers_test.clj:102-112`). The plan must say whether a show with target steps can be recorded into. *Read*
- **Saved and show keys:**
  - `[:config :pattern-pads]` is show content (`state/domains.clj:259-260`, in `show-config-keys` at `:486`);
  - `[:pattern-pads]` runtime state (`domains.clj:323-329`) is reset on open (`state/persistent.clj:233`);
  - trigger-map actions `{:type :pattern-pad :target pad}` and `{:type :zone-step}` are saved in `[:config :input :trigger-map]` (`domains.clj:255`);
  - `:ui :dialogs :zone-pattern-editor` (`domains.clj:153`).

  All of them go; no migration is needed. *Read*
- **60 Hz path:**
  - `animation/show_time.clj:332-336` emits `:show-clock/pattern-due` from the tick (delete it with the pads);
  - `services/show_clock.clj:236` copies `:zone-steps` (the meta of `:zone-frames`) into the tick, keyed by the pattern's id (`frame_service.clj:356`, `:435`). The preview's "Step n of m" (`views/components/step_grid.clj:182`) reads it, so target steps must key it by cue (services' survey). *Read*
- **Tests that pin pattern-shaped step-grid addressing** (to be rewritten, not lost):
  - `test/laser_show/events/step_grid_handlers_test.clj` (766 lines, 16 deftests). It is the best spec of the editor's behaviour: undo per edit (`:89`), the drag (`:110`), the cursor (`:382`), edits following the open target (`:435`), a parked paste (`:560`), close or interrupt mid-paint (`:626`), a retired paint (`:682`), and the gesture integration (`:730`);
  - `step-grid-sub-test` (`subs/routing_test.clj:375`);
  - `locked-step-grid-opens-and-a-drag-lets-go-test` (`show_lock_test.clj:717`, fixture `:51-58`);
  - `history_handlers_test.clj:306-317` (the paint events and the modulator toggle);
  - `show-key-edits-resolve-in-the-show-test` (`test/laser_show/events/chain_helpers_test.clj:9-18`).

  *Read*
- **Tests that use a `:zone-pattern` only as a sample effect** (swap in another effect):
  - `test/laser_show/subs_test.clj`: `effect-cell-display-data-test` (`:91`), `effects-grid-empty-sub-test` (`:146`), `effect-bank-follows-published-effects-test` (`:453`, the Zone tab);
  - `grid-content-selectors-read-only-the-cells-that-change-test` (`subs/routing_test.clj:23-58`);
  - `test/laser_show/events/live_edits_test.clj:38`, `rig_handlers_test.clj:333`, `projector_handlers_test.clj:683`, `zone_groups_handlers_test.clj:311`, `modulator_handlers_test.clj:286-310`;
  - `stored-effect-actions-use-the-current-cell-test` (`history_handlers_test.clj:499-525`);
  - `trigger_walk_test.clj:106` (a `:zone-step` binding in the walk's bindings).

  *Read*

## 5. Rough lines deleted (src, my area)

| File | Lines |
|---|---|
| `events/handlers/zone_patterns.clj` | 134 (whole); about 115 if Reroute and STEP move elsewhere |
| `events/handlers/step_grid.clj` | about 45 deleted (keyframes, first-pattern, convert, the control wrap), about 30 changed |
| `subs/routing.clj` | about 100 (`:133-239`), plus about 10 in `step-grid` |
| `events/show_lock.clj` | about 3 to 16 (events, plus `pattern-edit?` if Reroute goes) |
| `events/handlers/timing.clj` | about 12 |
| `events/handlers/history.clj` | about 7 |
| `events/handlers/chain/params.clj` and `chain/core.clj` | about 14 (about 24 if Reroute's `edit-ref-table` goes too, `params.clj:120-128`, `core.clj:80-81`, `history.clj:217`) |
| `events/handlers/triggers.clj`, `input.clj` and `handlers.clj` | about 12 |
| `subs.clj` and `subs/vibes.clj` | about 3 |

Tests: about 330 (`zone_patterns_handlers_test`), about 130 in `routing_test`, about 90 in `show_lock_test`, about 40 in `triggers_test` and `input_test`. `step_grid_handlers_test` (766) gets rewritten rather than deleted.
