# Target steps survey: pure and runtime side

Reviewer, read-only. Worktree `target-steps-plan` at 2ef1146d (= 6f7df0f4 plus the brief; `git diff --stat 6f7df0f4 HEAD` is the brief alone), so the lines are 6f7df0f4's. Every item here is *Read* (rg and reading). I ran no test and no kondo. "If Reroute goes" marks what depends on that open question.

## 0. How a cue's target is read each tick, and where the step fits

Read path:
1. `services/show_clock.clj:211-219` builds `pulses`, `beats`, `routing` and `zone-ctx` (`frame-service/zone-ctx routing (zone-patterns/live-style state beats)`), then calls `render` (:74-89).
2. `render` builds one `render-context-with-inputs` a tick (`frame_service.clj:95-110`). That reads `:column-targets` and `:show-target` from state once (:102-103).
3. Each run goes through `render-cue` (`show_clock.clj:40-49`), then `frame-service/cue-render` (`frame_service.clj:291-335`). That sets `:column-target` for grid cells only (:306) and the cue's `ctx` (its timing, `:input-values`, `:pulses`, and a replay's joined pulses at :321 and :330).
4. `generate-frames-by-zone` (:354-366) calls `render-frames` (:368-435). At **:384**: `fallback (targets/cue-fallback (:target cue-chain) column-target show-target)`.
5. The fallback goes to `render-item-tree-by-zone` (:167-202). A preset gets `targets/resolve-item own track parent fallback` (:175). A group gets it too (:186) and passes `targets/inherited` to its children. `resolve-item` (`targets.clj:61-69`) is own → track → parent → fallback. So **items, tracks and groups with their own target never see the cue's target**, which is what the ruling needs.

Where the step value plugs in:
- Compute the step in `render-frames` **after the loop window** (`:386-388` reassigns `timing-ctx` with `:window-beats`). Line 384 runs before that, so the fallback must move below 388.
- Use the ctx the zone stage already builds at `:416-419`: `{:beats {:cue (playback/window-beats timing-ctx) :global (:effective-beats global-ctx)} :pulses (or (:pulses timing-ctx) (:pulses global-ctx))}`.
- The step is `zone-remap/step-index offset rate (pattern-t params ctx)` (`zone_remap.clj:39-44`, :74-85, :256-260). The cue's target is then `targets/normalize-target` of step `(mod k n)`'s lit rows. Frame keys must be in normal form (`targets.clj:11-13`).
- `global-ctx` can be nil: `frame_service_test.clj:664` renders with `{}`, and `:418` `double`s it only when a stage runs. The new step read must take a nil global with `cue-timing/finite`.
- **A rest can't be a nil target.** `cue-fallback` reads an empty target as unset and falls through to the column or show (`targets.clj:46-59`; `targets_test.clj:90` "an empty target is none").
  - `resolve-item`'s `(or parent fallback …)` would hand `{:target nil}` down, giving a `{nil frame}` key. That draws on no laser (`compose` → `rig/key-refs` → `targets/key-refs nil` = `[]`, `targets.clj:23-29`).
  - But `preview-data` still shows it: `:points` concatenates every cue frame whatever its key (`frame_service.clj:479`), and `:cue-destinations` (:483-487) lists it too.
  - So a rest has to skip inheriting presets in `render-item-tree-by-zone`, for example with fallback `{:target nil :from :steps :rest? true}` and a guard at :175. Groups need the same guard through `inherited`.
- Per tick, `normalize-target` sorts (`targets.clj:15`). Precompute each step's normal target once, cached on `identical?` steps as `track-targets` does (`targets.clj:111-128`). The 60 Hz claim then needs the scorecard `:tick*` metrics (`test/laser_show/perf/scorecard_test.clj:442-461`).

## 0b. What the preview's "Step 5 of 8" readout needs

- Today `run-zone-stage` gathers `{pattern-id step}` (`frame_service.clj:256-271`; `:step` is the raw, unbounded, possibly negative long). It goes on the frames' meta as `:zone-steps` (:426-435).
- `show_clock.clj:236` merges every cue's map: `(into {} (keep (comp :zone-steps meta :zone-frames)) cues)`.
- The view reads `[:zone-steps id]` through `clock-view/fresh-tick` (`views/components/step_grid.clj:180-188`, `now-text` does `mod` length). `zone_pattern_editor.clj:214` reads it the same way.
- For target steps, key it by the cue's playback key, which each tick's cue already carries as `:cell` (`show_clock.clj:45`): `[col row]` for a grid cue, a `shows/play-key` for a show. The editor knows that key, so no id is needed.
  - `render-frames` puts `:target-step k` (raw k) in meta. The `cond->` at :426 must attach meta whenever steps ran, including a rest whose frames are `{}`.
  - `show_clock.clj:236` becomes `(into {} (keep (fn [{:keys [cell zone-frames]}] (some->> (:target-step (meta zone-frames)) (vector cell)))) cues)`.
- The replay dark branch (:364-365) returns `{}` without the step, so the readout says "Not playing" there. Decide whether that is right.
- `offline_render/tick` (`offline_render.clj:76-91`) publishes no `:zone-steps`, and the contact sheet doesn't need one.

## 1. Delete

**routing/**
- `routing/zone_patterns.clj` (357 lines, whole namespace): `rule-styles`, `styles`, `style-names` (:18-31); `pattern-parameters`, `presets`, `preset-instance` (:41-90); `place-list`, `edit-place-list` (:101-121); `lane-text`, `describe`, `reach` (:172-232); `pad-ids` … `commit-style`, `schedule-style` (:310-357); `zone-stage-ids` (:325-328, which the show lock and refs read).
  - Salvage first: `step-sources` (:33-36) for Step on; `rate-text` (:208-223) for "1 a beat"; `warnings` (:250-276: no row, gone group, dark place, unlearned Zone step key); `fold-text` (:285-308) for the ⓘ line.
  - If Reroute stays, keep `reroute-parameters`, `edit-table`, `reroute-instance`, `reroute-reach`, `stage-index`, `with-stage-effect` (:92-99, :123-170, :234-238).
- `routing/zone_remap.clj` (312 lines):
  - Delete `permute-styles`, `permutation` (:20-21, :172-186); `effective-style` (:87-94); `lane` (:96-109, keep only if Reroute or presets need it); `join`, `rekey`, `holds?`, `move-fn`, `gate-fn`, `moves-the-picture?`, `key-fn`, `with-defaults` (:188-249); `run-pattern` (:262-274); `pattern-defaults` `:source :from :path :width :seed :follow-pads? :style` (:23-27).
  - If Reroute goes: also `ref-table-fn`, `rekey-item-points`, `routing-ctx`, `table-moves`, `run-reroute` (:199-205, :226-232, :276-312).
- `routing/pad_timing.clj`: `due?` (:8-11) and `schedule-slot` and `clock-on?` (:46-67) serve only the pattern pads (`zone_patterns.clj:336,350`) and `show_time.clj:335`. `switch-at` and `press-beats` stay, because `timeline/recording.clj:191,198` uses them.

**animation/**
- `animation/effects/zone.clj` (38 lines, whole namespace), and its require at `frame_service.clj:39`. If Reroute stays, keep its `:reroute` registration (:29-38).
- `animation/effects.clj` (Reroute goes): `:zone` in `effect-categories` (:20-23); `zone-effect?` (:39-45) and its two uses (:51, :70); `zone-stage-effect?`, `zone-stage?`, `point-effects` (:435-456); `choice-at` and `resolve-effect-params` (:458-489, whose only caller is `frame_service.clj:260`).
  - `point-effects` callers: `frame_service.clj:49`, `timeline/replay.clj:149,429`.
  - `zone-effect?` is also read by `views/.../timeline/drop.clj:48`.
- `animation/chain_paths.clj`: the `:cue-zone-patterns` domain (:9, :12, :16, :25) and `zone-pattern-items-path` (:37-48).
- `animation/show_time.clj`: the `:show-clock/pattern-due` report (:332-336) and the `pad-timing` require (:12).

**services/**
- `services/frame_service.clj`:
  - `get-active-zone-effects` (:62-72), plus `:zone-effects` in the render context (:97, :106). These are the cells that move every playing cue.
  - `zone-ctx` and `state-zone-ctx` (:84-93), with their `:live-style` and the zone-ctx arity of `render-context` (:112-123). If Reroute stays, keep `routing-ctx` without the style.
  - `stage-patterns` and `run-zone-stage` (:245-271).
  - The stage block at :411-421 (`grid-ctx` keeps the global effects), and `:item-points` rekeying through `(:fs stage)` (:428).
  - Requires at :22-23.
- `services/show_clock.clj`: the `zone-patterns` require (:27) and `live-style` at :214.
- `services/offline_render.clj`: the `zone-patterns` require (:16) and :82.

**vibes/**
- `vibes/reactions.clj`:
  - The templates `zone-pattern` (:29-31), `:zone-hop`, `:zone-swap`, `:zone-shift`, `:zone-chase` (:48-49, :54-57, :65-66).
  - `template-zones`, `lane`, `places`, `zone-hint` (:79-112), the zones arity of `reaction-cell` (:115-126), and `zone-hint` in `add-to-vibe` (:146).
  - Requires at :13-14.
- `vibes/library.clj`: `cue-patterns`, `stage-reach`, `stage-reaches?` (:82-95); `stage-effects`, `audience-fx?` (:109-118), whose `playable-fx` remove at :128 goes with it; `lane-place`, `table-place`, `stage-words`, `place-audience` (:425-440); the zone-stage arm of `audience-text` (:446-450); `stage-rows` and `fx-problems` (:467-491). If Reroute goes the whole stage arm goes; otherwise its `:zone-pattern` entry does.

**timeline/** and **state/**
- `timeline/recording.clj`: `stage-effect-on?` (:164-167), its refusal (:185), and its uses at `recording_takes.clj:33,582`. That is unless it is renamed to "has target steps" (see §4).
- `state/domains.clj`:
  - `[:config :pattern-pads]` (:259-260) and `:pattern-pads` in `show-config-keys` (:486).
  - `defstate pattern-pads` (:323-329).
  - Dialog `:zone-pattern-editor` (:153).
  - The `:zone-step` sentence of the `:pulses` doc (:55), if the STEP pad goes.
- `state/persistent.clj:233`: the `:pattern-pads` reset on Open and New.
- If `:zone-step` goes: `animation/pulses.clj:15-17` and `animation/modulators.clj:20,27,32`. Today it is a source for any Step, Envelope or Restart on modulator, not only patterns (`modulation_test.clj:898-909`).

**Tests to delete** (vars):
- `zone_patterns_test` and `zone_remap_test` entirely, except the step-index, ring, scatter, `pattern-t`, finite-read and restart cases, which move.
- `step_grid_test`: `locate-pattern-test` :265, `as-grid-test` :190, `every-laser-becomes-a-row-per-laser-test` :177.
- `frame_service_test`: :545, :565, :581, :604, :617, :626, :649, :662.
- `show_clock_test`: `pending-pattern-switch-is-effective-once-due-test` :1073, `pattern-due-is-reported-test` :1088.
- `show_clock_replay_test`: `an-fx-items-zone-pattern-never-plays-at-replay-test` :275.
- `reactions_test`: `zone-templates-are-zone-patterns-test` :278.
- `library_test`: :206, :227, :537.
- `history_test`: `pattern-switch-is-not-undoable-test` :491.
- `persistent_test`: `pattern-pads-are-not-saved-test` :695, `session-reset-clears-the-pads-test` :704.
- `effects_test`: :459, :477, :515, :630, :645, :770 (Reroute and choice cases).
- `automation_test:108-109`, `model_test:1201,1298`, `param_recording_test:39,74,315`.
- `chain_paths_test` `chain-config-show-keys-test` :9 (its `:cue-zone-patterns` row).
- `effects_coverage_test:22-36,44`, `registry_property_test:32,249`, `chains_test:295`.
- `compose_test` `stage` and its users :585-697: `example-a-alternate-on-one-laser-test` :600, `fold-tables-test` :622, `copy-is-drawn-once-per-laser-test` :653, `step-grid-on-one-laser-test` :669. Rewrite them through target steps rather than drop them, because they pin the composition of a lit set.
- Perf: `scorecard_test` `zone-params` (:428-438, :461, :580-582) and `scorecard.edn:121`. If Reroute stays, the metric loses only its pattern half.

## 2. Change

**routing/targets.clj**
- `cue-fallback` (:46-59) gets the step's target. A suggested shape: `(cue-fallback cue-target column-target show-target col step-target)` returning `{:target t :from :steps :step k}`, or a rest `{:target nil :from :steps :rest? true}`.
- The static readers have no step and must take the union of every step:
  - `explain-cue` (:139-180) feeds the chips.
  - `cue-refs` (:182-197) feeds "used by" and the audience rule.
  - `content-resolutions` and `cell-badge` (:265-301) feed the grid badge. Before: one resolution per item. After: one per item per distinct step target, so `badge` reads "L/R".
- `from-text` (:229-239) needs a `:steps` line, for example "from the cue's steps".
- `from-outside` (:285) stays `#{:column :show :default}`, so steps never dim a badge.

**routing/step_grid.clj**
- The model is pure over `{:zones rows :steps [[ref…]…]}` and survives as the target-steps editor's model. Use the same keys, or rename `:zones` to `:rows` in every fn.
- It loses `grid?`'s `:style :steps` test (:47-50), `locate-pattern` (:52-62), `as-grid` (:263-275), and `grid-rows`/`became-rows` (:242-261, Every laser).
- `start-styles` and `from-style` (:16-19, :232-240) become "Fill with…". `from-style` needs `lit-set`, which moves here from `zone_remap` (:144-170, minus the `:steps` branch). `scatter-index` and `ring-index` move too, for Random and Ping-pong.
- `length` and `steps` read `zone-remap/grid-steps` (:28-34). Move it here.
- The step clock fns move here or into a new `routing/target_steps.clj`: `step-on`, `step-index`, `pattern-t`, `pattern-rate`, `offset` (`zone_remap.clj:29-44`, :74-85, :245-260).
  - Fix `pattern-t`'s two `or` defaults while moving it. They are pinned in `test-resources/or-default-baseline.edn` under `zone_remap.clj`, and a new file in a pure dir can't add any (`or-defaults-test`).

**routing/refs.clj**
- `rewrite-cue` (:254-259) must rewrite `(:target-steps cue)`. `rewrite-params` (:153-172) already rewrites `:zones` and `:steps` with row-order re-sorting and clears, so it can be applied to the cue's steps map directly.
- `cue-refs` (:195-204) gets the step refs, and `map-pattern-refs` and `pattern-params` (:56-76, :185-193) lose the effect walk.
- If Reroute goes: the `:table` and `:from` sites (:79-90, :140-151), `effect-cells-using` (:216-223), the `:effect-cells` usage (:233) and the `:effect-chains` ref-place (:277-280) go.
- `state/rig_file.clj:93,192,205,305,362` reaches all of this through `refs/replace-refs` and `chain-ref-usage`, so pins follow for free.

**services/frame_service.clj**
- `render-frames` (:368-435): the step read (§0), the rest guard in `render-item-tree-by-zone` (:167-202), and the `:target-step` meta.
- `render-context-with-inputs` loses its `zone-ctx` argument if Reroute goes. That touches `show_clock.clj:75,80,219` and `offline_render.clj:57,59,82-83`.

**services/show_clock.clj:236**: `:zone-steps` becomes `{cell step}` (§0b).

**vibes/**
- `library.clj:95-101` `audience-cue?` loses the pattern arm, and its target-steps groups arrive through `targets/cue-refs` (:78-80).
- `reactions.clj` `effects-in`, `stage-sources` and `effect-sources` (:159-191): `listens-to` must read the cue's `:target-steps` `:step-on` and `:restart-on` itself, because they are no longer an effect. Pinned by `pattern-on-hit-is-a-hit-reaction-test` :203.

**timeline/**
- `recording.clj:129` `voice-entry` copies the static `:target` of `cue-fallback` into a voice. A cue with steps would record one fixed target (§4).
- `model.clj`: the show's target is op `:set-cue-target` (:1081, :1099, label "Change Show Target" :1231). A show's steps need an op beside it, or the chain-handler path that `:cue-zone-patterns` uses today (`chain_paths.clj:12`).

**state/**
- `clipboard.clj:16,80-83,145` `:step-grid` clip `{:zones :steps}` is reusable as is. Rename it if the keys change; `clipboard_test` :51 and :92 pin it.
- `persistent.clj` saves cue maps whole (no cue-key list; `rg :zone-patterns` finds nothing there), so `:target-steps` saves for free.
- Dialog `:step-grid-editor` (`domains.clj:154`) can stay as the editor's state.

## 3. Reuse for target steps

- The cue's own target and its chip: `targets/cue-fallback`, `explain-cue` and `from-text` (`targets.clj:46,139,229`), and the timeline op `:set-cue-target` (`model.clj:1081`).
- The step grid model (`routing/step_grid.clj`: paint, toggle, set-length, rows, fill, rotate, center-out, copy and paste, `cell-at`, `line-cells`, `normalize`), and its tests `step_grid_test` :25-256 and :281. They move almost unchanged.
- Step timing: `step-index` with its 1e-9 allowance (`zone_remap.clj:39-44`), `pattern-t` with `:clock :cue|:global` and `:restart-on` through `pulses/rebase` (:74-85; `pulses.clj:140-155`), and `step-on` (:29-35). Plus their tests: `zone_remap_test` `step-index-test` :31, `steps-wrap-at-their-length-test` :276, `steps-on-a-press-test` :333, `steps-restart-on-a-press-test` :344, `offset-moves-the-playhead-test` :351, the finite tests :413-437; `zone_patterns_test` `pattern-t-test` :198, :212, :222.
- Pulses: `pulses/sources` (`pulses.clj:17`), `modulators/source-labels` (`modulators.clj:11-32`) for the Step on and Restart on words, and `zone-patterns/step-sources` (:33-36).
- Refs: `refs/rewrite-params` and `param-sites`' `:zones`/`:steps` arms (:79-95, :153-172), so renames and deletes in `zone_groups` and `rig_file` follow.
- Audience: `targets/cue-refs` feeds `vibes/library/audience-cue?` and `unplayable` (:95, :140-147), and the `subs/routing.clj:105` "used by" count.
- Clipboard `:step-grid` (`clipboard.clj:80-83`); the editor dialog state `:step-grid-editor` (`domains.clj:154`).
- Preview: `:zone-steps` in the snapshot (`show_clock.clj:236`) and `now-text` (`views/components/step_grid.clj:184-188`).
- The loop and audition beat: `playback/window-beats` (`playback.clj:33-38`), already used by the stage (`frame_service.clj:417`). `timeline-cue-pattern-loops-with-the-cue-test` (`frame_service_test.clj:626`) is the case to port.
- Undo labels "Edit Step Grid" (`events/handlers/history.clj:283-299`, not my area), and the show lock's `zone-stage-ids` (`zone_patterns.clj:325-328`).

## 4. Risks

- **Audience gating.** Today a pattern's reach enters `audience-cue?` and `audience-fx?` through `:reach` (`library.clj:86-118`, `effects/zone.clj:26,37`). Target steps must reach `targets/cue-refs` with every row of every step, or a vibe could play a cue that steps onto the crowd. Pinned by `library_test` `audience-cell-test` :52, `cue-pattern-reach-is-audience-test` :206, `reroute-to-the-crowd-is-audience-test` :227; `engine_test` `audience-pattern-cell-is-not-switched-on-test` (:821-830); `subs/vibes_test:443,532,664`. This is audience gating and a place light could newly reach, so per AGENTS.md § Safety Stage it needs the owner's yes. I propose no change there.
- **Safety stage:** none of my files is in it. The step only changes frame keys before compose; `multi_engine`'s `projector-frame` stays last.
- **The 60 Hz path:** `render-frames` runs per cue per tick. The step read must allocate nothing for a cue without steps, and use cached normal targets (§0). Quote `clj -M:<platform>:test scorecard` before and after.
- **Saved keys:** `[:config :pattern-pads]` is show content. It is in `show-config-keys` (`domains.clj:486`) and pinned by `persistent_test` `show-config-keys-pin-test` :183, `a-filled-show-round-trips-test` :155-175, `document_paths_test` :15, :50, :59, and the six `test/laser_show/routing/rig_shows/*.edn` fixtures (`:pattern-pads {}` lines 14-17). `rig-shows-open-clean-and-save-as-they-opened-test` (`rig_shows_test.clj:178`) fails until those lines go.
- **`:target-steps` on cues is new saved data.** Add its numbers (rate, offset) to `open_sweep_test`'s fixture and to its `:zone-patterns :i :params :rate/:offset/:width/:seed` asserts (:93-100, :181-184). `zone-stage-keys` (:55-57) goes.
- **Goldens and contact sheets:** `rig_shows_test/beyond-the-fixtures` (:129-152) plays a Swap cell. Its sheet compares live against offline, not `golden.edn` (`rg zone golden.edn` = 1 hit, not checked). `persistent_test` `pattern-pins-round-trip-across-rigs-test` :658 and `rig_file_test` :389 and :421 pin pattern refs across rigs; rewrite them as target steps.
- **Recording:** `recording_takes/copyable?` (:31-33) refuses a cue with an enabled zone stage, so no voice clip is made (`recording_test` :523, :544; `recording_spans_test:163`). A cue with steps would otherwise record items at one static `:target` (`recording.clj:129`). Refuse it, or decide clips can carry steps.
  - Recording into a show that has steps is refused today by `stage-effect-on?` (:185). Its inheriting items step, while recorded clips carry their own target. Decide whether that refusal still applies.
- **Trigger actions:** `:pattern-pad` and `:zone-step` `{:type …}` live in `[:config :input :trigger-map]` (read by `zone_patterns.clj:245`). The handlers are outside my area.
- **`:zone-step` in `pulses/sources`** also feeds every pulse modulator (`modulation_test:898`, `pulses_test:271,284`, `reactions_test:228`, `registry_property_test:125`). Dropping it is wider than patterns.
- **`or` defaults:** moving `pattern-t` must not carry its two `or`s (`or-default-baseline.edn`, `zone_remap.clj` entry). Its `(or (cue-timing/finite …) default)` in `pattern-rate`, `offset` and `lit-set` are the allowed entry-read form.

## 5. Rough lines deleted (src)

| File | Now | Deleted (Reroute stays / goes) |
|---|---|---|
| routing/zone_patterns.clj | 357 | ~280 / 357 (salvage ~60 into the new ns) |
| routing/zone_remap.clj | 312 | ~170 / ~200 (keep ~110, moved) |
| animation/effects/zone.clj | 38 | ~25 / 38 |
| animation/effects.clj | 489 | 0 / ~70 |
| animation/chain_paths.clj | 48 | ~17 |
| animation/show_time.clj | 705 | ~5 |
| routing/pad_timing.clj | 67 | ~25 |
| routing/step_grid.clj | 311 | ~50 (`locate-pattern`, `as-grid`, Every-laser rows) |
| routing/refs.clj | 305 | ~10 / ~60 |
| services/frame_service.clj | 487 | ~60 / ~75 (adds ~25) |
| services/show_clock.clj, offline_render.clj | | ~3 each |
| vibes/reactions.clj | 238 | ~60 |
| vibes/library.clj | 581 | ~40 / ~75 |
| timeline/recording.clj | 785 | ~5 |
| state/domains.clj, persistent.clj | | ~12, 1 |

Tests: about 1,500 lines across `zone_patterns_test` (250), `zone_remap_test` (513, ~120 kept), `step_grid_test` (~50), and the frame_service, show_clock, compose, refs, library, reactions, persistent and rig_file vars in §1.
