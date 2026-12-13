# Every event classified: the show lock and the undo labels can't drift

**Status:** Proposed (2026-12-04)   **Last verified against:** `70b87435`
**Depends on:** improvement-review/0.3   **Supersedes:** none   **Related findings:** audit E8, E7, E6, E11; 02 #2, #11, Q4 (item 3.10), L1 (item 2.12); 05 #10, QW2 (item 1.8); 06 #10, Q5 (item 0.3)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `plans/` or `.github/`. A file named alone is `events/show_lock.clj`, `events/safety_guard.clj`, a handler in `events/handlers/` (`history.clj` is that one, not `state/history.clj`), or a test under `test/laser_show/`. "Decision n" is this plan's; "review decision n" is `plans/2026-12-03-improvement-review/00-overview.md` § 6's. Findings are *Read* unless marked *Ran*.

## Start here

- **Tier 2,** by the planning guide's path rule 5 (safety: the show lock). Nothing made before has to keep working (the owner answered No on 2026-12-09; AGENTS.md § No Users Yet), and nothing saved changes here anyway: the lock is session state (`state/domains.clj:240-243`; `show-lock-test/lock-is-not-saved-test`), labels are screen text, undo stacks aren't saved, and no trigger action reaches a blocked event (02 #2; `laser-show.events.handlers.triggers-test/trigger-actions-send-only-performer-events-test`).
- **The frozen contract:** § 7 is the contract doc; when the plan is done it moves into the ns docstrings of `events/show_lock.clj` and `events/handlers/history.clj`. The pin is P1, committed before anything changes: a golden of every routed event type's lock class and label, and a probe that runs every one of them through `wrap-show-lock`. No version goes up: nothing saved or public changes, and the golden names the commit it was recorded on.
- **The problem:** the lock refuses by a hand-kept set (E8) and labels come from a hand-kept table (E7). Nothing makes a new event choose. One that edits structure goes through the lock until someone remembers it, and a blocked one without a label is refused as "Request delete refused".
- **This plan builds** 02 Q4, one precedence for the history meta keys. Performance-recording's Q1 fixed only `handle-apply-op`'s docstring (`0e7fea4a`, on `performance-recording/q2` and `/build`). It extends item 0.3's routing contract test. It leaves 05 QW2 and 02 M4 (item 1.8, review decisions 7 and 5), controls-map p5 and 02 L1 (item 2.12) to their own plans. After P2 each of them is a move between classes plus a golden edit.
- Nothing is built. **Next is P1** (tests only). Read § 1, § 7 and `test/laser_show/events/routing_contract_test.clj` first.

## Decisions for the owner

1. **Old files.** Answered: No (the owner, 2026-12-09). Nothing to decide.
2. **Where the classification lives.** ★ One central table in `events/show_lock.clj`: P2 puts the allowed set beside `blocked-events`. The alternative, a table per domain beside its handlers, is in § 9.
3. **New labels (P3).** ★ The 34 labels in § 7.3: every blocked event gets a table label, so its refusal reads as words, and the history walk's three unlabelled edits get real undo labels. Other options: only the blocked events' labels; or no new labels, so P3 keeps only Q4 and the written rule.
4. **P4, the lock dispatching on its one table.** ★ Yes, after P2 and P3, with your yes on its diff. Other option: stop after P2.
5. **A later plan that moves a pinned type between classes** (item 1.8: a cell's bindings, review decision 7, and calibration mode, review decision 5; controls-map p5). ★ It edits the golden in the same commit. A move into blocked is tightening, and free; a move out needs your yes. Other option: the golden as a floor, where only a move out of blocked fails.

Every commit that changes `show_lock.clj` or the golden's classes carries `Safety-reviewed: <reason>`, as controls-map's contract does. A commit that changes only labels doesn't need one.

## 1. Current behaviour

**The lock** (`events/show_lock.clj`). `wrap-show-lock` (:229-247) is the pipeline's innermost step (`events/core.clj:1032-1033`). With the lock on (`locked?`, :187-190), it decides in this order:
1. A paste back from the OS clipboard for a show that New or Open replaced is nothing, `{}`, whatever its type (`h/stale-paste?`, `events/helpers.clj:165-173`).
2. **By type:** `blocked-events` (:34-108, 75 lines, 109 types) is refused with `refused-text` (:174-178). An Allow of the event's own safety question is closed first (`answered`, :215-220).
3. **By what it edits:** every type in the `chain`, `modulator` and `keyframe` namespaces (`chain-edit-namespaces`, :110-113; 32 routed types) is refused when it edits a zone pattern or a Map cycle (`pattern-edit?`, :123-144). `instance-addressed` (:115-121) lists the ones that find their effect by its instance.
4. `:shows/commit-edit` is refused for `:column` `:bpm` or `:tc-start` (`commit-edit-refused?`, :148-153).
5. The six `safety-edits` (:157-163) are refused when they would make a zone larger. Five are judged by the change they propose (`reviewed-edits`, :165-170, `reviewed-widening`, :201-213, through `guard/proposal-widens?`, `events/safety_guard.clj:299-310`), and `:projectors/add-blocked-area` by a dry run (`widens-a-zone?`, :192-199).
6. Anything else reaches its handler. That is about 280 routed types, and no list names them. A scratch reader with the routing contract test's rule finds about 428 routed types in all.

The wrapper lets two lock-aware types through: `:step-grid/open`, whose handler reads the lock itself and makes no grid while locked (`events/handlers/step_grid.clj:219`, `:246`), and `:vibe/set-show-lock`, the switch (`events/handlers/vibes.clj:108-113`).

**Labels** (`events/handlers/history.clj`). `format-event-description` (:359-365) returns the `event-descriptions` entry (:242-357, 116 lines, 111 types), or else the name capitalised ("Vp toggle zone group"). It has three users:
- the undo step (`push-step`, :385-395), after the handler's `:history/description` and then the event's (`record`, :435);
- the lock's refusal (`show_lock.clj:178`);
- the failure notice (`events/core.clj:303-308`).

24 sites in 7 handler files set `:history/description`; list.clj's 10 put it on the event they dispatch. 31 of the 109 blocked types have no table label, so their refusals read "Request delete refused" and "Vp toggle zone group refused".

**What checks them.** `blocked-events-name-real-events-test` (`test/laser_show/events/show_lock_test.clj:347-361`) and `history-labels-name-real-events-test` (`history_handlers_test.clj:340-357`) catch a stale name, and the first requires every vibe type with a label to be blocked. Nothing catches a routed type that is in neither set. The routing contract test reads every routed type (`a-routes` :82-90, `a-branches` :115-132) but checks only what is sent. It is green at `70b87435` (*Ran*).

**The meta keys** (02 #11, still open). `record` takes `:history/description` from the effects first and `:history/coalesce-key` from the event first (:434-435). The ns docstring says only "(event or effects)" (:7-14). No event in `src/` sends `:history/coalesce-key`: `rig.clj:68` and `timeline.clj:238` return it as an effect (grep).

**The audit's leads, checked:**
- **E8: confirmed.**
- **E7: confirmed,** at 116 lines and 111 labels, with four label sources.
- **E11: false as debt.** The initial state has `:history` (`state/domains.clj:611-620`, `:648-658`). The `{}` defaults at `history.clj:68`, `:81`, `:89`, `:106`, `:113`, `:190`, `:204`, `:372`, `:382` and `:389` serve bare test states. Dropping them isn't a refactor: `finish-transaction` and `backfill-history` return nil for nil, so those states would end with `{:history nil}` instead of `{:history {}}`. Dropped.
- **E6: false.** `case` is the right form:
  - the routing contract test reads each domain's branches from its `case` forms (`routing_contract_test.clj:92-100`);
  - keyframe's case adapts each event to positional arguments (`keyframe.clj:527-609`), so a table would hold 14 lambdas;
  - list's case (`list.clj:471-505`) already is a flat type → fn map.

  The trace line (`keyframe.clj:524`) costs one level check per keyframe event, not per frame, because tools.logging evaluates the arguments only when the level is on. It is a logging site, so it belongs to tech-debt/02. List's docstring (:437-469) repeats its case, which is narration for tech-debt/13.
- **06 #10: done.** `dev/event_audit.clj` was deleted in `eee1d283`.

## 2. Root cause

The lock fails open on purpose: a performer's event must never be refused because someone forgot to list it. So it keeps a list of what it refuses, and "allowed" means "not on the list". An unclassified event and an allowed one look the same, so no test can ask which one a new event is. Labels have a default for every type, so a missing label never fails anything, and the lock's refusal inherits whatever the default gives.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `a-routes`, `a-branches` (`routing_contract_test.clj:82-132`) | the routed set every new test checks |
| `blocked-events`, `chain-edit-namespaces`, `commit-edit-refused?`, `safety-edits` (`show_lock.clj:34-163`) | read by `lock-class`; no copy |
| `refused-text` (`show_lock.clj:174-178`) | the probe's expected notice |
| `format-event-description` (`history.clj:359-365`) | split into the table lookup and `generated-label` |
| `edit-events`, `edit-problem` (`test/laser_show/state/history_walk_test.clj:133-225`, `:327-334`) | the undo-label invariant |
| `starter`, `lock`, `handle` (`show_lock_test.clj:20-38`) | fixtures for the reviewed-edit test |
| `guard/proposal-widens?` (`safety_guard.clj:299-310`) | asked by a test; never changed |
| the two name tests (§ 1) | kept: they run the handlers, the new tests read the sources |

NEW, and why:
- `allowed-events`: the only new data. It writes down what the lock lets through.
- `lock-class`: one answer per type, for the tests now and for the lock in P4.
- `generated-label`: a test has to tell a default label from a table one.
- `test-resources/event-contract-pins.edn`: the pin.

## 4. Changes per namespace

**P1 · the pin** (`tech-debt/10-pin`, tests only)
- `test-resources/event-contract-pins.edn` (NEW): § 7.1's shape. It is recorded on P1's base by one REPL eval over `a-branches`, the lock's sets and `format-event-description`. Its first comment says how, and that it changes only on purpose.
- `laser-show.events.routing-contract-test` (existing): three NEW tests (§ 8), with helpers prefixed `pin-`.

**P2 · every routed type has one lock class** (`tech-debt/10-classes`)
- `laser-show.events.show-lock` (existing), with `wrap-show-lock` unchanged:
  - NEW `allowed-events`, beside `blocked-events` and grouped with why-comments the same way:
    - the performer's: vibe keys and pads, BLACKOUT, the transport and tempo, a map or pattern pad's press, the show clock's reports, the switch;
    - the screen's: tabs, selection, dialogs, the editors' cursors, opening the step grid;
    - the machine's: devices, learning, streaming, add-ons, scans, the rig file's reports, the `:dev/*` tools (item 2.12 gates them);
    - the files': Exit, the unsaved questions' answers, the import's steps but Apply;
    - content edits that move nothing the show is built from: a preset's parameters, clips, new shows, calibration (Q-Z3-6).
  - NEW `lock-class [type]` returns `:blocked`, `:zone-pattern`, `:show-timing`, `:larger-zone` or `:allowed`, and nil for a type in none of them.
  - The ns docstring (:2-26) and `blocked-events`' docstring (:35-36) say that every routed event has one class.
- `laser-show.events.routing-contract-test`: the totality and agreement tests. `pinned-lock-classes-are-todays-test` reads `lock-class` from now on. Helpers are prefixed `cls-`.
- `laser-show.events.show-lock-test` (existing): one NEW test at the end of the file, for `safety_guard.clj`'s proposals (a test only).

**P3 · labels by one rule** (`tech-debt/10-labels`; it can branch from P1 beside P2)
- `laser-show.events.handlers.history` (existing):
  - its ns docstring (:7-14) states the one precedence (02 Q4): the effects' value, else the event's, and no undo step if either sets `:history/skip?`;
  - `record` reads `:history/coalesce-key` effects-first (:434);
  - `event-descriptions` gains § 7.3's 34 labels, and its docstring states the rule;
  - NEW `generated-label [event-type]`, which `format-event-description` calls.
- `test-resources/event-contract-pins.edn`: the same commit changes the 34 labels.
- `laser-show.state.history-walk-test` (existing): `edit-problem` gains § 7.4's invariant 6.
- `laser-show.ui-test.modulator-editor-test` (existing): "Update param" becomes § 7.3's label at :626 and :633. No assertion loosens.

**P4 (optional, decision 4) · the lock reads its table** (`tech-debt/10-one-table`)
- `laser-show.events.show-lock`: `wrap-show-lock`'s by-type branches become one `case` on `(lock-class type)`, after the `locked?` and stale-paste checks as now. Each class keeps its own rule: `answered` for blocked, `pattern-edit?`, `commit-edit-refused?`, `reviewed-widening`, `widens-a-zone?`. The sets stay as the data `lock-class` reads.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:ui :show-lock?]`, `[:ui :show-lock-notice]` (`state/domains.clj:240-243`): shape and writers unchanged (`vibes.clj:108-113`, `show_lock.clj:222-227`) | UI state, session | as today | no |
| an undo step's `:description` (`state/history.clj:470-484`) | `[:history]`, never saved | `push-step` (`history.clj:385-395`) as today; 34 types' text changes (P3) | it is the undo stack |

No other key is added, removed or written.

## 6. Events and effects

No event or effect is added, removed or rerouted, and no handler changes. P3 changes the text that 34 types show. Their dispatchers, for the ones a user meets:

| Event | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:zone-maps/request-delete` | yes | `views/components/zone_maps_panel.clj:285` | yes |
| `:projectors/request-remove` | yes | `views/tabs/projectors.clj:773` | yes |
| `:rig/request-forget`, `:rig/request-use-show-setup` | yes | `views/components/rig_strip.clj:367`, `views/dialogs/rig_report.clj:206` | yes |
| `:zone-groups/request-remove` | yes | `views/tabs/zones.clj:379` | yes |
| `:effects/clear-cell` | yes | `views/components/grid_cell.clj:530`, `events/handlers/menu.clj:526` | yes |
| `:projectors/vp-toggle-zone-group`, `:projectors/update-settings` | yes | `views/tabs/zones.clj:213`; `views/tabs/projectors.clj:97`, `:110`, `:227` | yes |
| the rest of § 7.3 | yes | the reader's `[type file line]` list (`a-event-type-literals`, `routing_contract_test.clj:65-73`) | yes |

## 7. Data examples and invariants (the contract)

### 7.1 The golden

```clojure
;; test-resources/event-contract-pins.edn (NEW, P1): recorded on P1's base
{:recorded-at "70b87435"
 :events {:grid/move-cell         [:blocked "Move Cell"]
          :effects/move-cell      [:blocked "Move cell"]
          :chain/update-param     [:zone-pattern "Update param"]
          :shows/commit-edit      [:show-timing "Edit Show Info"]
          :projectors/drag-safety [:larger-zone "Change Safety Zone"]
          :vibe/press             [:allowed "Press"]}}   ; … one entry per routed type, about 428
```

The probe, for one type at a time (P1):

| Lock | Event | The stub handler | Result |
|---|---|---|---|
| on | `{:event/type :grid/move-cell :state locked}` | not called | `[:ui :show-lock-notice]` = `{:text "Move Cell refused" :event :grid/move-cell}` |
| on | `{:event/type :vibe/press :state locked}` | called once | exactly the stub's effects |
| on | `{:event/type :chain/update-param :state locked}` (no `:domain`) | called | the stub's: a payload class passes a minimal event |
| off | any routed type | called | exactly the stub's effects |

### 7.2 Real types today

| Event type | Lock class today, and how | Label today (source) |
|---|---|---|
| `:grid/move-cell` | blocked (`show_lock.clj:38`) | "Move Cell" (table, `history.clj:247`) |
| `:effects/move-cell` | blocked (`:39`) | "Move cell" (generated) |
| `:zone-maps/request-delete` | blocked (`:79`) | "Request delete" (generated), so the notice says "Request delete refused" |
| `:vibe/rename` | blocked (`:47`) | "Rename Vibe" (table, `:349`) |
| `:edit/undo` | blocked (`:42`); never an undo step (`history.clj:221`) | "Undo" (generated) |
| `:chain/update-param` | zone pattern: refused when it edits a pattern or a Map cycle (`:123-144`) | "Update param" (generated); `modulator_editor_test.clj:626` asserts it |
| `:modulator/toggle` | zone pattern, its effect found by instance (`:115-121`) | "Toggle Modulation" (table, `:251`) |
| `:shows/commit-edit` | show timing: `:column` `:bpm` or `:tc-start` (`:148-153`) | the handler's for undo (`shows.clj:342-346`, `:359`); "Edit Show Info" (table, `:271`) in notices |
| `:projectors/drag-safety` | larger zone, by its proposal (`:165-170`, `:201-213`) | "Change Safety Zone" (table, `:282`) |
| `:projectors/add-blocked-area` | larger zone, by a dry run (`:157-163`, `:192-199`) | "Add Blocked Area" (table, `:284`) |
| `:vibe/press` | allowed | "Press" (generated; never an undo step) |
| `:grid/trigger-cell` | allowed | "Trigger cell" (generated); `status_bar_test.clj:57` asserts its failure notice |
| `:input/clear-cell-triggers` | allowed (05 #10, review decision 7) | "Clear cell triggers" (generated) |
| `:projectors/toggle-calibration` | allowed (02 #3, review decision 5) | "Toggle calibration" (generated) |
| `:step-grid/open` | allowed; its handler makes no grid while locked (`step_grid.clj:219`, `:246`) | "Edit Step Grid" (table, `:325`) |
| `:shows/duplicate` | allowed | the handler's "Duplicate Show" or "Duplicate 3 Shows" for undo (`shows.clj:456`, `:475`); the table's "Duplicate Show" (`:272`) only in notices |

### 7.3 The labels P3 adds (★ decision 3)

| Types | Today (generated) | P3 |
|---|---|---|
| `:edit/clear-cell`, `:effects/clear-cell` | Clear cell | Clear Cell |
| `:effects/move-cell` · `:effects/paste-cell` | Move cell · Paste cell | Move Cell · Paste Cell |
| `:edit/paste`, `:edit/undo`, `:edit/redo`, `:history/undo`, `:history/redo`, `:file/open`, `:file/save` | their names | the same words, now in the table |
| `:file/open-result`, `:file/project-loaded` | Open result · Project loaded | Open |
| `:file/new-project` · `:file/save-as` | New project · Save as | New Project · Save As |
| `:projectors/request-remove` · `:zone-groups/request-remove` · `:zone-maps/request-delete` | Request remove · Request remove · Request delete | Remove Projector · Delete Zone Group · Delete Zone Map |
| `:rig/request-forget` · `:rig/request-use-show-setup` | Request forget · Request use show setup | Forget Laser · Use Show's Setup |
| `:projectors/toggle-zone-group`, `:projectors/vp-toggle-zone-group` | Toggle zone group · Vp toggle zone group | Change Zone Groups |
| `:projectors/update-settings` | Update settings | Change Projector Settings |
| `:projectors/enable-all-by-ip` · `:projectors/set-service-enabled` · `:projectors/toggle-enabled` | Enable all by ip · Set service enabled · Toggle enabled | Turn Device On · Turn Output On or Off · Turn Projector On or Off |
| `:shows/set-sync` · `:shows/set-timecode` | Set sync · Set timecode | Change Sync · Turn Timecode On or Off |
| `:timeline/set-track-target` · `:timeline/set-clip-target` · `:timeline/set-cue-target` | Set track target · Set clip target · Set cue target | Change Track Target · Change Clip Target · Change Timeline Target |
| `:chain/update-param` (allowed; the walk's) | Update param | Change Parameter |
| `:effect-chain/add-effect-from-bank` (allowed; the walk's) | Add effect from bank | Add Effect |
| `:projectors/add-effect` (allowed; the walk's) | Add effect | Add Calibration Effect |

### 7.4 Invariants

1. Every routed type has exactly one lock class. `lock-class` is nil only for a type that nothing routes.
2. **SHOW LOCK refuses exactly what it refuses today.** With the lock on, a minimal event of a pinned type is refused if and only if its pinned class is `:blocked`. With the lock off, every routed type reaches its handler unchanged. A payload class refuses only by its own rule, which its tests pin (§ 8).
3. **The blocked set never shrinks without the owner's yes.** A type whose handler is deleted, such as `:projectors/toggle-enabled` under 02 Q6, leaves `blocked-events`, the table and the golden together.
4. Every type in `blocked-events` has an `event-descriptions` label (P3).
5. One label rule: the handler's `:history/description`, else the event's, else the table's, else `generated-label`'s. Refusals and failure notices use the last two. The three meta keys share one precedence: the effects' value, else the event's, with `:history/skip?` taken from either.
6. An undo step that the history walk's edits push never takes `generated-label`'s text for a type the table doesn't label.
7. Every reviewed safety edit has a proposal that judges it: a widening example makes `guard/proposal-widens?` true. This is a test only.
8. A pinned label changes only in a commit that means to change it, and the golden's diff shows it.

## 8. Tests

**Probe fixture:**
- `locked` is `(assoc-in (domains/build-initial-state) [:ui :show-lock?] true)`.
- The stub handler is `(fn [e] {:state (assoc (:state e) ::ran (:event/type e))})`.
- An event counts as refused when its result has the notice `{:text (refused-text t) :event t}` and no `::ran`.
- The routed types are each domain's `a-branches`.

**P1** (green on its base by construction):
- NEW `laser-show.events.routing-contract-test/the-lock-refuses-the-pinned-types-it-refused-test`: § 7.1's probe for every pinned type that is still routed, with the lock on and off.
- NEW `…/pinned-lock-classes-are-todays-test`: each pinned type's class from the code's sets (a `pin-class` helper) equals the golden's.
- NEW `…/pinned-labels-are-todays-test`: `format-event-description` of each pinned type equals the golden's label.
- Red check, with a scratch edit that is reverted: taking `:grid/move-cell` out of `blocked-events` fails the first two, and changing one table label fails the third.

**P2:**
- NEW `routing-contract-test/every-routed-event-type-has-one-lock-class-test`: each routed type is in exactly one of `blocked-events`, `allowed-events`, `safety-edits`, a chain-edit namespace or `#{:shows/commit-edit}`. Its message names the unclassified types and the file to add them to. Red first: with `allowed-events` empty it lists about 280 types.
- NEW `…/lock-classes-are-what-the-lock-does-test`: for every routed type, including ones added after the pin, the probe refuses if and only if `lock-class` is `:blocked`.
- NEW `…/lock-and-history-sets-name-routed-events-test`: `allowed-events`, `instance-addressed`, `history-excluded-events` (`history.clj:219-234`) and `gesture-begin-events` (:236-240) name only routed types.
- NEW `show-lock-test/every-reviewed-safety-edit-has-a-proposal-test`:
  - fixture: `starter` (:20-31) with `:p1` at `{:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.1 -0.1 0.1 0.1]]}` and `:p2` at `{:limit [-0.9 -0.9 0.9 0.9] :blocked []}`;
  - its table's keys equal `@#'show-lock/reviewed-edits`, so a new reviewed edit without a `zone-edit-proposal` branch (`safety_guard.clj:259-282`) fails;
  - each widening intent, such as `{:event/type :projectors/drag-safety :projector-id :p1 :path [:limit] :coordinates {2 0.75}}` or `{:event/type :projectors/copy-safety :from :p2 :to [:p1]}`, makes `proposal-widens?` true, and its narrowing twin makes it false. The examples come from the existing tests (`show_lock_test.clj:411-424`, `:626-629`).
- Kept green: all of `laser-show.events.show-lock-test`; `laser-show.vibes.engine-fuzz-test`, whose `check-lock` reads `blocked-events` (`engine_fuzz_test.clj:559-579`); the routing contract test's two tests; and P1's three.

**P3:**
- NEW `routing-contract-test/every-blocked-event-has-a-table-label-test`. Red first: it fails on the 31 types.
- NEW `laser-show.events.history-handlers-test/history-meta-keys-share-one-precedence-test` (02 Q4's name). An event's `:history/coalesce-key :a` with the handler's `:b` coalesces by `:b`, and an event that alone carries it coalesces by its own. The description follows the same rule, and skip is either.
- Existing `laser-show.state.history-walk-test/undo-and-redo-round-trip-for-random-edits-test` with invariant 6. Red first: it fails on the first of the walk's seven unlabelled edits that pushes a step.
- Kept green, unchanged:
  - the two name tests;
  - `history-handlers-test/safety-events-have-undo-labels-test` (:913-920), and `undo-allow-gives-only-what-it-asked-test` with its "Undo refused" (:894);
  - `laser-show.events.handlers.vibes-test/edit-events-return-state-without-arguments-test` (`vibes_test.clj:446-453`);
  - `laser-show.events.cue-chain-handlers-test/item-effect-edits-find-their-effect-test` (:694);
  - headless UI: `laser-show.ui-test.status-bar-test/a-press-whose-handler-fails-says-so-test` ("Trigger cell"), `laser-show.ui-test.perform-test/show-lock-switch-blocks-a-cell-move-test` ("Move Cell refused"), `laser-show.ui-test.rig-strip-test/locked-on-box-shows-the-applied-value-test`, `laser-show.ui-test.projector-drivers-test/show-lock-refuses-a-driver-choice-or-check-box-test`.
- Changed: `laser-show.ui-test.modulator-editor-test/continuous-sliders-own-their-value-events-test`, which now expects the new label.

**P4:** every P2 and P3 test; all of `show-lock-test`; `UNDO_FUZZ_SEEDS=200 clj -M:<platform>:test -n laser-show.state.history-walk-test` and `VIBE_FUZZ_SEEDS=200 … -n laser-show.vibes.engine-fuzz-test`, both in the background; and headless UI `-n laser-show.ui-test.perform-test -n laser-show.ui-test.zone-patterns-test -n laser-show.ui-test.safety-editor-test`.

## 9. Out of scope / alternatives considered

- **A table per domain beside its handlers, merged in `events/handlers.clj`** (decision 2's other option). Rejected, for three reasons:
  - the lock's whole decision would spread over about 30 files, when a reviewer of "what does SHOW LOCK let through" reads one today;
  - it makes a cycle: `step_grid.clj` requires `show_lock.clj` (`:50`), and `events/handlers.clj` requires `handlers/history.clj`, so neither the lock nor `format-event-description` could read a merged table unless `events/core.clj` passed it into both;
  - the handler files belong to sibling plans (tech-debt/02's sites, 03's mapper), so every domain's commit would collide.

  Its one advantage, seeing the table where you add the event, is covered by the failing test, which names the file. L1 (item 2.12) can still publish routed types per domain later, and they would feed the same central table.
- **Fail closed,** refusing an unclassified type while locked. Rejected: a forgotten performer event, such as a new BLACKOUT path, would be refused mid-show. With the totality test in CI, an unclassified type can't merge.
- **Allowing whole domains** (`"ui"`, `"timing"` …). Rejected: `:ui/update-dialog-data` was how to forge a safety question (02 #1).
- **A history-role column** (can this type push an undo step?). Rejected: only a run can tell. Invariant 6 covers the edits the walk makes.
- **E11's defaults and E6's tables:** see § 1.
- **Moving `wrap-history` and `wrap-dirty`** out of `handlers/history.clj`: not done. They share private helpers with the handlers (`settle` :34-40, `ui-context` :120-122, `push-step` :385-395).
- **Three handlers repeat their table label** (`rig.clj:363`, `shows.clj:160`, `rekordbox_import.clj:290`). This is harmless: the handler's copy wins, with the same text. Left to whoever edits them next.
- **Splitting `coordinate-and-reset-respect-current-review-test`** (`show_lock_test.clj:445-611`, tech-debt/09's lead). This plan owns `show_lock_test.clj`. It is not split: its twelve `testing` blocks share one fixture `let`, and each names its example. A split would be a pure move. If you want it, it is a step on P2's branch with `Safety-reviewed:`, since the CI fence matches its hunks (`.github/workflows/commit-trailers.yml:56`).
- **Not built here:** 05 QW2 and 02 M4 (item 1.8), controls-map p5, and 02 L1. Each of them moves types between classes or adds a payload class, labels what it newly blocks, and edits the golden.
- **Found while reading, for you** (today's behaviour; unchanged here; *Read*, not probed): `:keyframe/select`, `:chain/set-ui-mode` and `:modulator/retrigger` are in the zone-pattern namespaces. Under the lock, selecting a pattern's keyframe, changing its UI mode or retriggering it is refused as an edit (`pattern-edit?`, `show_lock.clj:123-144`).
- **Replace or refactor (rule 12): refactor in place.** The seams are narrow: `wrap-show-lock` is called only at `events/core.clj:1033`, and `format-event-description` only at `show_lock.clj:178`, `history.clj:391` and `events/core.clj:307`. Even so, nothing is replaced. P2 and P3 add data beside what exists, and P4 rewrites one `cond` behind P1's pins.
- **No speed claim:** P4 makes one lookup instead of up to four, once per event on the event thread (*unverified*). **No contact sheet:** nothing in `animation/`, `routing/` or the frame service changes.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `tech-debt/10-pin` | `test-resources/event-contract-pins.edn` (NEW); `routing_contract_test.clj` | `-n laser-show.events.routing-contract-test` | — |
| P2 | `tech-debt/10-classes` | `events/show_lock.clj` (`allowed-events`, `lock-class`, docstrings); `routing_contract_test.clj`; the end of `show_lock_test.clj` | `-n …routing-contract-test -n laser-show.events.show-lock-test -n laser-show.vibes.engine-fuzz-test` | P1 |
| P3 | `tech-debt/10-labels` | `events/handlers/history.clj` (ns doc, `event-descriptions`, `generated-label`, `record`'s precedence); the golden's labels; `history_walk_test.clj`'s `edit-problem`; `modulator_editor_test.clj:626`, `:633` | `-n …routing-contract-test -n laser-show.events.history-handlers-test -n laser-show.state.history-walk-test`; headless UI `-n laser-show.ui-test.modulator-editor-test` | P1, and P2 if both are open (both append to `routing_contract_test.clj`) |
| P4 | `tech-debt/10-one-table` | `wrap-show-lock` | § 8's P4 list | P2, P3 |

**Seams:**
- **Every sibling and in-flight branch that adds a routed type** fails `every-routed-event-type-has-one-lock-class-test` until it classifies the type in `show_lock.clj`. A blocked type also needs a table label (P3). That is the point, and the test's message names the file. Whichever branch merges second classifies the other's types:
  - performance-recording's Q1 adds four timeline types that the lock lets through (`quantize-goes-through-the-show-lock-test`, on `performance-recording/q2`);
  - safe-by-default adds `:projectors/accept-whole-range`, dark-means-dark adds `:vibe/blackout-on`, and any new event in cdj-follow-gaps is the same case.
- **tech-debt/02** edits `history.clj`'s clock sites: `:114` in `handle-gesture-timeout` and `:489` in `wrap-history`. P3 edits the ns doc, the labels and `record` (:422-468). They can merge in either order; the second rebases.
- **tech-debt/09:** this plan owns `show_lock_test.clj` and `routing_contract_test.clj`, and P3 adds one invariant to `history_walk_test.clj`'s `edit-problem`. 09's hygiene there merges after P3 or rebases on it.
- **tech-debt/04** may move `failure-text` (`events/core.clj:303-308`) into `events/effects/*`. P3 keeps `format-event-description`'s name and arity.
- **tech-debt/13:** this plan fixes the docstrings of `show_lock.clj` and `handlers/history.clj` as it changes them, and 13 leaves them alone.
- **Item 1.8 and controls-map p5** add `:input/remove-trigger` and `:input/clear-cell-triggers` (both plans), `:input/update-cell-trigger-action` (1.8) and `:input/map-mode-on` (p5) to `blocked-events`. Each brings labels: controls-map's "Remove Control", "Clear Controls" and "Map Controls" fit invariant 4. Each also edits the golden (decision 5). Review decision 5's calibration mode (02 M4) is a rule on the payload, so it becomes a new class beside `:larger-zone`.
- **safe-by-default** edits `ask-first-if-it-grows` (`history.clj:146-173`) and adds a label. None of its hunks overlap this plan's.

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/13 § 10 (review 02 #16 and 02 Q6), as P0, before P1's pin:** delete the 11 handlers that nothing in `src/` dispatches:
  - `:projectors/toggle-enabled`, together with its reading of a missing `:enabled?` as off (`events/handlers/projector.clj:534-542`; the engines read a missing one as on, `routing/rig.clj:42-45`);
  - `:projectors/toggle-device-expand`;
  - `:timing/link-enabled` and `:timing/set-phase-offset-target`;
  - `:input/osc-enable` and `:input/osc-disable` (the gamepad pair is in use: Settings' Gamepad switch, consolidation D-8);
  - `:grid/select-cell` and `:grid/open-cell-editor`;
  - `:timeline/pause`, which waits until performance-recording's branches have merged, because they are changing `events/handlers/timeline.clj`.

  Each is found only on its `case` line. Grep `src/`, `dev/` and the saved trigger actions' table (lane C's pin) again before deleting. Deleting `:projectors/toggle-enabled` takes it out of `blocked-events` (`events/show_lock.clj:52`). That shrinks the blocked set, so it needs the owner's yes (overview § 5, decision 10.6). Doing it before the pin means the golden never records dead types.

## As built

Nothing yet.
