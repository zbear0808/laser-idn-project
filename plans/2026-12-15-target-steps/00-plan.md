# Target steps: a cue's target can step through groups

**Status:** Ready (owner: all ★, 2026-12-15)   **Last verified against:** 6f7df0f4
**Depends on:** none   **Supersedes:** none   **Related findings:** halve-review 01 Q01-9, Q01-10 (`plans/2026-12-12-halve-review/01-features.md:128-129`); simple-ux U6 (`plans/2026-12-12-simple-ux-review/00-overview.md:116`); ui-consolidation 03 P-7

## Start here

- **The ask (owner, 2026-12-15):** zone patterns go. In their place, a cue's target can be **a list of groups it steps through at a rate**, edited in a visual window like today's step grid. That one thing covers what Chase, Alternate and Steps do. The zone pattern effect, its other styles, the pattern pads and the Pattern window go.
- **Done:** three read-only surveys, with the full delete lists and `file:line` at `6f7df0f4`: `survey-runtime.md`, `survey-events.md` and `survey-ui.md` in this folder. This plan cites them rather than copying their lists.
- **Answered:** the owner took every ★ in § 11 (2026-12-15). Standing approval: carry it to master.
- **Next is** P0 and P1 on `target-steps/p0-p1` (worktree `../laser-idn-worktrees/target-steps-p0p1`), then P2, P3, P4 in order.
- Tier 2: it changes the saved show (a cue's `:zone-patterns` and `[:config :pattern-pads]` go, `:target-steps` is new) and audience gating (§ 7 invariant 6). No migration (AGENTS.md § No Users Yet).

## 1. Current behaviour

- **A cue's target** is nil (inherit), one ref, or a sorted vector of refs, which means *all of them at once* (Combine) (`routing/targets.clj:11-21`). A grid cue's target is written by `:cue-chain/set-target` (`events/handlers/cue_chain.clj:117-121`), and a show's by `:timeline/set-cue-target` (`events/handlers/timeline.clj:450-453`, model op `timeline/model.clj:1081`). Each tick `render-frames` builds the cue's fallback with `targets/cue-fallback` (`services/frame_service.clj:384`). Each preset and group resolves its own target, then its track's, then its parent's, then the fallback (`targets.clj:61-69`, called at `frame_service.clj:175,186`).
- **A zone pattern** is the `:zone-pattern` effect (`animation/effects/zone.clj:19-27`) on a cue's `:zone-patterns` or in an effects-grid cell.
  - It has seven styles (`routing/zone_patterns.clj:18-31`) and fourteen params (`:41-62`): Moves/`:source`, `:from`, Path, Width, Seed, Follows the pattern pads and others. Style, Moves and Path can follow a modulator.
  - The zone stage runs after the items are composed by key. It re-keys frames: move, gate or permute (`routing/zone_remap.clj:188-274`, run by `frame_service.clj:245-271,411-421`).
  - Its Steps style is a grid: `{:zones rows :steps [[ref…]…]}` with `[]` a rest (`routing/step_grid.clj:1-6`). It is edited in the step grid window (`views/dialogs/step_grid_editor.clj`, `views/components/step_grid.clj`, `events/handlers/step_grid.clj`). The window finds its pattern by `{:domain :entity-key :effect-instance-id}` (`events/handlers/step_grid.clj:23-34`).
- **The pattern pads** switch every following pattern's style live (`[:pattern-pads]`, `state/domains.clj:323-329`; `zone_patterns.clj:310-357`). They are on the Grid tab's strip and Perform's ZONE PATTERN row (`views/components/pattern_pads.clj`). Their saved settings are `[:config :pattern-pads]` (`domains.clj:259-260,486`).
- **Reroute** (`:reroute`, `effects/zone.clj:29-38`), a fixed `{from to}` table, runs in the same zone stage. It sits on a cue (the Reroute chip) or in an effects cell.
- **Tap reactions** Zone hop, Zone swap, Zone shift and Zone chase are zone-pattern effect cells (`vibes/reactions.clj:29-66`).
- **Audience:** a pattern's whole lane counts as where the cue can reach (`zone_patterns.clj:225-232`, read by `vibes/library.clj:82-102`).

## 2. Root cause

A cue's *place* has two owners. The target says where the cue draws, and a zone pattern, run later, moves the result somewhere else. That takes a second model (styles, Moves/From, gate or move, permutations), a second stage, a live style layer (the pads) and three editors. Each reader (audience, badges, "used by", refs, recording, the vibe lint) learns both. Stepping through groups is the only part that needs time. It can live in the target itself: the cue's own target at this tick is the groups lit at this step.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `routing/step_grid.clj` edits: `paint`, `toggle`, `set-length`, `add-row`, `next-row`, `remove-row`, `replace-row`, `move-row`, `fill-row`, `clear-row`, `clear`, `clear-step`, `fill-step`, `rotate`, `center-out`, `from-style`, `copy`, `paste`, `cell-at`, `line-cells`, `normalize` (`:21-311`) | They become the target steps' edits, re-keyed `:zones` → `:rows`. Their tests (`test/laser_show/routing/step_grid_test.clj` :25-256, :281) move with them |
| Step clock: `step-on`, `step-index`, `pattern-t`, `pattern-rate`, `offset` (`zone_remap.clj:29-44,74-85,245-260`); `ring-index` and `scatter-index` (:46-72); `lit-set` without `:steps` (:144-170) | They move to NEW `routing.target-steps`. `pattern-t` loses its two `or` defaults while it moves (`test-resources/or-default-baseline.edn`, the `zone_remap.clj` entry) |
| `zone-patterns/step-sources` (:33-36), `rate-text` and its press words (:190-223), `warnings` (:250-276), `fold-text` (:285-308) | They move to `routing.target-steps`, made about rows |
| The step grid window and its parts (`views/components/step_grid.clj`: `grid-body`, `key-event`, `beat-lines`, `row-labels`, `row-menu`, `step-numbers`, `toolbar`, `playhead`, `now-line`, `paint-event`) | The window edits a cue's target steps. Only its address and its toolbar controls change |
| `events/handlers/step_grid.clj`: `edit`, the paint transaction (`:51-68`, `:186-229`), `close-editor` (:159-170), the cursor (:172-184), copy and paste | Kept. `locate` and the address change |
| "Edit Step Grid" undo labels (`events/handlers/history.clj:283-299`), show-lock entries (`events/show_lock.clj:44-47`), the `:step-grid` clip (`state/clipboard.clj:16,80-83,145`) | Kept, with the clip keyed `:rows` |
| `targets/cue-refs`, `explain-cue`, `content-resolutions`, `cell-badge`, `from-text` (`targets.clj:139-308`) | They learn `:target-steps`, read as the union of its rows (§ 7) |
| `refs/rewrite-params`' `:zones`/`:steps` arms (`routing/refs.clj:153-172`) | Pointed at the cue's `:target-steps`, so a group rename or delete reaches them (`events/handlers/zone_groups.clj:210-225`, `state/rig_file.clj`) |
| `target-control/menu-model` and `chip-text` (`views/components/target_control.clj:26,100`) | A `:cue`-scope row "Steps…", and the chip's stepped text |
| `pulses/sources`, the `:zone-step` pulse (`animation/pulses.clj:17`; `events/handlers/zone_patterns.clj:95-99`) | Step on and Restart on choices; the STEP press handler moves (Q4) |
| The tick snapshot (`services/show_clock.clj:236`) and `clock-view/fresh-tick` | It carries `{cue-key step}` in place of `{pattern-id step}` |

NEW namespace `laser-show.routing.target-steps`: what plays. It holds the step clock, the lit target at a step, the reach and the words. `routing.step-grid` stays the edit model. Putting the clock there too would take it past 400 lines and mix playing with editing.

## 4. Changes per namespace

Delete lists are in the surveys (runtime § 1, events § 1, ui § 1); below is what changes or is new.

- `laser-show.routing.target-steps` (NEW):
  - `defaults` `{:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}`
  - `step [ts ctx]` → long: the step index at ctx `{:beats {:cue :global} :pulses}`, read finite. The ctx is the one built today at `frame_service.clj:416-419`.
  - `target-at [ts k]` → a normal target, or `::rest`. Each step's normal target is computed once per `identical?` steps (the `targets/track-targets` caching, `targets.clj:111-128`).
  - `reach [ts]` → the distinct rows that some step lights.
  - `fill [ts style n]`: "Fill with…" (Alternate, Chase, Ping-pong, Random, Center-out, All on).
  - `describe [ts names]` → "Steps · 8 · Left Right · 2 a beat".
  - `warnings [state ts names]`, `fold-text [state ts names]`.
- `laser-show.routing.step-grid` (`routing/step_grid.clj`): `:zones` → `:rows`. `grid?`, `locate-pattern`, `as-grid`, `grid-rows` and `became-rows` go (:44-58, :237-275). `from-style` calls `target-steps/fill`.
- `laser-show.routing.targets`:
  - `cue-fallback` (:47-59) takes the step's target: `{:target t :from :steps}`, or `{:target nil :from :steps :rest? true}`.
  - `resolve-item` passes a rest on unchanged.
  - `explain-cue`, `cue-refs`, `content-resolutions` and `cell-badge` read a cue's `:target-steps` as its reach.
  - `from-text` gets "from the cue's steps".
- `laser-show.services.frame-service`:
  - `render-frames` (:368-435) reads the step after the loop window (:386-388) and builds the fallback from it. On a rest, `render-item-tree-by-zone` (:167-202) skips presets and groups that inherit the cue's target.
  - The frames' meta carries `:target-step k`, a rest included.
  - The pattern half of the zone stage goes (`stage-patterns` keeps Reroute items only).
- `laser-show.services.show-clock` (:236): `:zone-steps` becomes `:target-steps {cell k}`, from each cue's `:cell`.
- `laser-show.routing.refs`: `rewrite-cue` (:254-259) and `cue-refs` (:195-204) cover `:target-steps`; the pattern walks go.
- `laser-show.vibes.library`: the pattern arms of `audience-cue?` go, and steps arrive through `targets/cue-refs` (:78-102). `laser-show.vibes.reactions`: `listens-to` reads a cue's `:target-steps` `:step-on`/`:restart-on` (:159-191). The four zone templates go (Q3).
- `laser-show.timeline.recording` / `recording-takes`: `stage-effect-on?` (:164-167, :185; `recording_takes.clj:31-33,582`) also refuses a cue or show with `:target-steps` (Q8).
- `laser-show.events.handlers.step-grid`:
  - Address `{:cue-key k}`, found at `(conj (shows/cue-path k) :target-steps)`. `shows/cue-path` is `timeline/shows.clj:44`.
  - The keyframe guards, `with-first-pattern` and the pattern-to-grid convert go.
  - NEW events: `:step-grid/set-setting`, `:target-steps/add` and `:target-steps/remove` (§ 6).
  - `wrap-step-grid-control-target` (:248-269, `events/core.clj:737`) goes.
- `laser-show.events.handlers.cue-chain` (:113-121) and `timeline/model.clj:1081`: setting a target removes the cue's `:target-steps` (invariant 1).
- `laser-show.subs.routing`: `step-grid` (:248-276) reads a cue key. `draw-refs`, `cell-target-badge` and `target-explain` (:81-131) show steps. The pattern subs go (:133-239).
- Views:
  - `views/components/target_control.clj`: a "Steps…" row (`:scope :cue` only, not `:column`); with steps, "Edit steps…" and "Remove steps". `chip-text` reads `target-steps/describe`.
  - `views/components/step_grid.clj`: the toolbar's Rate, Step on, Offset, Count from and Restart on become plain controls sending `:step-grid/set-setting`, with no ∿ (Q5). `moves-and-pads` goes. The playhead reads `[:target-steps cue-key]`, and its two hex colours move to the theme, lowering the colour-literal baseline by 2.
  - `views/dialogs/step_grid_editor.clj`: title "Steps — Cue A1 "Beams"".
  - `views/components/grid_cell.clj`: the ⇄ badge and tooltip read the cue's steps.
  - Both cue footers (`cue_chain_editor.clj:312-316`, `timeline_cue_editor.clj:100-104`) drop the Pattern chip.
- `laser-show.state.domains`: `[:config :pattern-pads]`, `defstate pattern-pads` and the `:zone-pattern-editor` dialog go. The `:step-grid-editor` dialog keys become `{:open? :cue-key :editor-id :cursor}`.
- P4 (Q12): `routing/zone_patterns.clj` → `routing/reroute.clj`, the cue's `:zone-patterns` → `:reroutes`, and domain `:cue-zone-patterns` → `:cue-reroutes` (`animation/chain_paths.clj:9-48`).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| a cue's `:target-steps` `{:rows :steps :rate :offset :step-on :clock :restart-on}` (NEW), on `[:chains :cue-chains [col row]]` or a show via `shows/cue-path` | document (saved with the cue map; `state/persistent.clj` saves cues whole) | `:target-steps/add`, `:target-steps/remove`, the `:step-grid/*` edits, `:step-grid/set-setting`; `:cue-chain/set-target` and `:timeline/set-cue-target` remove it | yes: "Edit Step Grid", "Add Steps", "Remove Steps" |
| `[:ui :dialogs :step-grid-editor]` `{:open? :cue-key :editor-id :cursor}` (changed) | UI state | `:step-grid/open`, `:step-grid/cursor`, `close-editor` (`events/handlers/ui.clj:45`) | no |
| tick snapshot `:target-steps {cue-key step}` (renamed from `:zone-steps`) | runtime: the show clock's snapshot, 60 Hz | the show clock thread (`show_clock.clj:236`) | no |
| `[:config :pattern-pads]`, `[:pattern-pads]`, the `:zone-pattern-editor` dialog, a cue's `:zone-patterns` `:zone-pattern` items | deleted | — | — |

The view reads `step-grid` through `routing-subs/step-grid` (new input `cue-key`) and the playhead through `clock-view/fresh-tick`.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:target-steps/add {:cue-key}` | NEW | the Target menu's "Steps…" (`target_control.clj` menu) | yes. It seeds rows from the cue's own target, clears `:target`, then opens the window (`:step-grid/open` via `:dispatch`) |
| `:target-steps/remove {:cue-key}` | NEW | the Target menu's "Remove steps" | yes. The cue goes back to inheriting (`:target` nil) |
| `:step-grid/open {:cue-key}` | exists (`events/handlers/step_grid.clj:133`), changed | the menu's "Edit steps…", the grid cell's ⇄ badge | yes |
| `:step-grid/set-setting {:cue-key :key :value}` | NEW (`:key` ∈ `:rate :offset :step-on :clock :restart-on`) | the window's toolbar | yes; values read finite and clamped (rate −8..8, offset −64..64, today's bounds `zone_patterns.clj:53-54`) |
| `:step-grid/*` edits (toggle, paint, rows, fill, rotate, copy, paste …) | exist (:271-298) | the window | yes, re-addressed |
| `:pattern-pads/step` → `:zone-step/press` | moved (`zone_patterns.clj:95-99`) | the STEP pad, the `{:type :zone-step}` trigger action (`events/handlers/triggers.clj:61-63`) | yes (Q4) |
| `:zone-patterns/set-cue-pattern`, `new-cell`, `:pattern-pads/*` (but step), `:chain/edit-ref-list`, `:show-clock/pattern-due` | deleted | — | — |

No new effect keys. Every new editing event goes into `show-lock/blocked-events` and gets a history label; `history-labels-name-real-events-test` (`test/laser_show/events/history_handlers_test.clj:319`) and `blocked-events-name-real-events-test` (`test/laser_show/events/show_lock_test.clj:285`) hold that.

## 7. Data examples and invariants

```clojure
;; a grid cue, saved
{:items [...] :target-steps {:rows [:auto/left :auto/right]
                             :steps [[:auto/left] [:auto/right] [] [:auto/left :auto/right]]
                             :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}}
```

| Input | Output |
|---|---|
| that cue at cue beats 0.0, 0.5, 1.0, 1.5, 2.0 | steps 0 1 2 3 0; cue target `:auto/left`, `:auto/right`, rest (its inheriting items dark), `[:auto/left :auto/right]`, `:auto/left` |
| an item with its own target `:auto.laser/p2` in that cue | `:auto.laser/p2` on every step, rests too |
| `:step-on :hit`, the show clock's running HIT count is 3, rate 1 | step 3 |
| rate `##NaN`, offset `"x"` (a hand-edited file) | rate 1.0, offset 0.0; no throw (open-sweep) |
| group `:group/front` deleted, rows `[:group/front :auto/right]`, steps `[[:group/front] [:auto/right]]` | rows `[:auto/right]`, steps `[[] [:auto/right]]` |
| `:target-steps/add` on a cue whose target is `[:auto/left :auto/right]` | rows `[:auto/left :auto/right]`, 8 steps of Alternate at rate 2.0, `:target` gone |
| `:target-steps/add` on a cue whose target is nil or one ref | rows Left, Right (`defaults`), 8 steps of Alternate at 2.0 |

Invariants:
1. A cue has at most one of `:target` and `:target-steps`. Setting either removes the other.
2. Only cues (grid cells and shows) hold steps. Columns, the show default, tracks, groups and items don't.
3. Steps change only the cue's own target. A preset, group or track with its own target is never moved.
4. A rest lights nothing that inherits the cue's target, and it doesn't fall through to the column or show target.
5. `step-grid/normalize` holds: each step names only rows, each once, in row order.
6. **Audience:** a cue's reach is the union of every row some step lights, as a zone pattern's lane is today (`zone_patterns.clj:225-232`). A cue whose steps light an audience group is an audience cue on every step.
7. A cue with no `:target-steps` allocates nothing new per tick (scorecard `:tick*`, before and after).
8. No point or colour changes: only where frames go.

## 8. Tests

P0 (pins first, on today's code, rule 12 b):
- NEW `laser-show.routing.rig-shows-test/steps-pattern-golden-test`: a cue targeting All with a Steps pattern (the § 7 grid, rate 2.0), 64 ticks on the 3-laser fixture. Its frames per laser go in `test/laser_show/routing/rig_shows/steps-golden.edn`. After P1 the same golden must come out of the same cue written with `:target-steps`: a cue on All with a Steps pattern moves the All picture to the lit places, which is what target steps do.
- Contact sheet before (`laser-show.test-support.contact-sheet`): that cue, an Alternate cue, and a cue with one item on its own laser.
- Scorecard before: `clj -M:mac-arm:test scorecard` (`:tick*`, `:zone-params`).

New or ported (P1–P3):
- `laser-show.routing.target-steps-test` (NEW): `step-test` (ported from `zone_remap_test` `step-index-test` :31, `steps-wrap-at-their-length-test` :276, `steps-on-a-press-test` :333, `steps-restart-on-a-press-test` :344, `offset-moves-the-playhead-test` :351, and the finite tests :413-437), `target-at-test`, `rest-is-rest-test`, `reach-is-every-lit-row-test`, `fill-test`, `describe-test`, `warnings-test`.
- `laser-show.routing.step-grid-test`: the existing edit tests on `:rows`.
- `laser-show.routing.targets-test`: NEW `cue-steps-fallback-test`, `steps-readers-use-the-union-test`.
- `laser-show.services.frame-service-test`: NEW `target-steps-move-only-inheriting-items-test`, `rest-is-dark-not-the-column-test`, `steps-loop-with-the-cue-test` (port of `timeline-cue-pattern-loops-with-the-cue-test` :626).
- `laser-show.services.show-clock-test`: NEW `tick-carries-each-cues-step-test`.
- `laser-show.routing.refs-test`: NEW `group-delete-reaches-target-steps-test`.
- `laser-show.vibes.library-test`: `cue-pattern-reach-is-audience-test` (:206) becomes `cue-steps-reach-is-audience-test`. `subs/vibes_test.clj` :529, :654, :781, :889 are rewritten onto steps, not dropped.
- `laser-show.events.step-grid-handlers-test` (16 tests): re-addressed by `:cue-key`. NEW `add-steps-seeds-from-the-target-test`, `setting-a-target-removes-steps-test`, `set-setting-reads-finite-test`.
- `laser-show.services.open-sweep-test`: its fixture gets `:target-steps` with bad `:rate`/`:offset`.
- `laser-show.events.recording-handlers-test/record-refusals-test` (:102-112): a show with steps is refused (Q8).
- UI, headless: `laser-show.ui-test.step-grid-test`'s carried-over tests (survey-ui § 3) on a cue's steps. NEW `target-menu-adds-and-removes-steps-test` (ids `#target-steps-add`, `#target-steps-edit`, `#target-steps-remove`). `perform_test/audience-indicators-follow-the-checkbox-test` (:532-548) on steps. Gallery scene for the window (`ui_gallery_test/every-tab-and-dialog-has-a-scene-test`).
- Deleted: the pattern tests listed in each survey's § 1 and § 4.
- Examples: the nine `resources/**/project-metadata.edn` are exported again without `:pattern-pads` (`state.examples-test/examples-round-trip-test`).

## 9. Out of scope / alternatives considered

- **Replace, not refactor (rule 12):** zone patterns are replaced. The seam is narrow: the zone stage's entry (`frame_service.clj:245-271`), the chain domain `:cue-zone-patterns` and the effect id, with callers listed in the surveys. The P0 golden pins the behaviour kept.
- **Steps inside `:target`** (a map in the target slot): one field, but a dozen readers expect the normal form (survey-events § 0), and a vector already means Combine. Rejected for `:target-steps` beside it, with invariant 1.
- **Steps as an effect** (keep `:zone-pattern` with only the Steps style): it keeps the second stage, Moves/From and the effect editors. That's what the owner asked to remove.
- **Steps on items and tracks:** out of scope (Q10).
- **Shift and Swap** (trading what two places hold) have no lit-set form and go. Reroute covers fixed trades.
- Reroute itself is unchanged (Q2).

## 10. Phases and lanes

One agent, in order. Each phase touches `subs/routing.clj`, `step_grid.clj` or `frame_service.clj`, so lanes would collide.

| Phase | Branch | What | Focused tests |
|---|---|---|---|
| P0 | `target-steps/p0` | the golden and the contact sheet before, the scorecard numbers | `rig-shows-test` |
| P1 | `target-steps/p1` | `routing.target-steps`, `step-grid` on `:rows`, targets readers, frame service and show clock, refs, audience, reactions, recording refusal, open-sweep; zone patterns still there | the § 8 unit namespaces |
| P2 | `target-steps/p2` | the window and handlers on a cue, the Target menu rows and chip, the badge; the Pattern chip and Steps style go | `step-grid-handlers-test`, `ui-test.step-grid-test`, `target-control-test`, `timeline-editor-test` |
| P3 | `target-steps/p3` | delete zone patterns, the pads, cell patterns, the zone reactions, `:ref`/`:ref-list`/`:step-list` controls, CSS, README and docs text, `perform.png`; examples exported again | everything the surveys name |
| P4 | `target-steps/p4` | Q12 renames | `chain-paths-test`, `zone-patterns-test` → `reroute` tests |

Rough size: src about −2,000 and +350 lines, tests about −2,000 lines (the surveys' § 5).

## 11. Questions for the owner (answered: all ★, 2026-12-15)

- **Q1 · Where steps are saved.** ★ **A:** a `:target-steps` map on the cue, beside `:target`; setting either removes the other. Every reader of today's target is left alone. · B: inside `:target`, which means a dozen readers each learn a map. *Blocks P1.*
- **Q2 · Reroute.** ★ **A: keep it as it is**, on cues and in effects cells (you asked for it on 12-11; it's the fixed "send Left to Odd" tool). · B: remove it too. That also deletes the zone stage, the Zone effect tab and the Reroute window (about −600 more src lines), and per-cue rerouting is gone. *Blocks P3.*
- **Q3 · Zone patterns in effects cells, and the tap reactions Zone hop, swap, shift and chase.** These are the ways to move *every playing cue* on the beat. ★ **A: delete them.** An effects-cell Reroute still moves everything, but it doesn't step. · B: add a "Steps" effects cell that steps every playing cue (about a phase, and it keeps the zone stage's move machinery). *Blocks P3.*
- **Q4 · The Zone step key and the STEP pad.** A learnable key that advances whatever steps on it; modulators can listen to it too. ★ **A:** keep the key as a Step on source, with the STEP pad on Perform. · B: keep the key, drop the pad. · C: drop both, and modulators lose the source. *Blocks P3.*
- **Q5 · ∿ on Rate and Offset.** Today Offset (and Rate) can follow a modulator or keyframes. ★ **A: plain numbers.** Steps are cue settings, not effect params. · B: keep ∿, which needs effect-param machinery on a cue field (about +300 lines). *Blocks P2.*
- **Q6 · An empty step.** ★ **A: a rest**: nothing that inherits the cue's target lights on it (today's Steps). · B: an empty step falls back to the column or show target. *Blocks P1.*
- **Q7 · Where you add and edit steps.** ★ **A:** in the cue's Target menu: "Steps…" adds them and opens the window; with steps, the chip reads "Steps · 8 · Left Right", and the menu has "Edit steps…" and "Remove steps". · B: a separate Steps chip where the Pattern chip is now. *Blocks P2.*
- **Q8 · Recording.** A recorded take gives each clip one fixed target. ★ **A:** refuse, as today for a pattern: a cue with steps can't be recorded as a vibe voice, and a show with steps can't be recorded into. · B: let clips carry steps, which means items can hold them (bigger than Q10's no). *Blocks P1.*
- **Q9 · The name.** ★ **"Steps"** (menu "Steps…", window "Steps — Cue A1"). · "Target steps". · "Chase".
- **Q10 · Which places can step.** ★ **Cues only** (grid cues and shows). · Also tracks and clips in a show (each reader then learns steps at every level; about a phase).
- **Q11 · Audience (the audience gating, so it needs your yes).** ★ **A:** a cue's reach is every group any step lights, on every step (invariant 6, as a pattern's whole lane is today). · B: only the rows actually lit on some step, the same set in practice. · There's no option that narrows it to the current step: a vibe would then play a cue that steps onto the crowd a beat later. *Blocks P1.*
- **Q12 · Names left behind.** After P3 a cue's `:zone-patterns` holds only Reroutes. ★ **A:** rename (`:reroutes`, `routing/reroute.clj`, `:cue-reroutes`) in P4. · B: leave the names.

Reply all ★, or name the ids you'd change.
