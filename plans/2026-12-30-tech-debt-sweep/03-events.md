# 03 · Events

**Read at:** `4a4b7fde4` (code as at `120e3daba`). Paths are under `src/laser_show/events/` unless they start with another directory. *Ran* means a one-shot JVM probe of `handle-event-pipeline` through `test-support.pipeline/run-event`, from a script outside the repo. No suite was run.

## 1. Summary

The pipeline itself is sound. Its order is deliberate and tested, a throw is contained, and late results are nearly all checked. The debt is in the handlers, where one job is often done by several families in slightly different ways, and some of those copies now disagree. The worst case is a hole in SHOW LOCK: a Reroute in an effects cell can't be edited while locked, but it can be deleted from the list. The costliest structures are the list events (every list edit is two events), five readers of "the value a control sent", and machine settings stored in two places. Verdict: healthy core, uneven edges. Nothing here is urgent except finding 1.

## 2. Findings

### 1. SHOW LOCK refuses editing a Reroute in an effects cell, but lets the list delete it
**Jank (rule judged by the event's shape) · Med, a live bug · *Ran***

- **Where:** `show_lock.clj:61` (`reroute-edit?`), `handlers/list.clj:133` (delete), `:166` (cut), `:286` (enable).
- **What happens:** for `:effect-chains`, the lock looks up the effect at the event's `:effect-path`. A list edit ends in `:chain/set-items`, which carries the whole vector and no path, so the lookup finds nothing and the edit passes.
- **Probe, locked, one cell holding a Reroute:**

| Event | Result |
|---|---|
| `:chain/set-clamp-after` on the Reroute | refused, "Reroute edit refused" |
| `:list/delete-selected` on the same Reroute | 0 items left, no notice |

- By reading, Cut, Paste, Ungroup and the row's Enabled box take the same route.
- **Root cause:** the lock asks "which effect does this event name?" when the rule is "does this change a zone stage?". The same file already judges safety zones and controls by before and after (`widens-a-zone?` `:123`, `changes-a-control?` `:137`).
- **Fix:** for `:chain/set-items` on `:effect-chains`, refuse when the zone-stage items (`reroute/zone-stage-ids`, groups searched) differ between the stored and the new vector. Plain effects in that cell stay editable, as `show_lock_test.clj:780` wants.
- **Cost:** `show_lock.clj` · S · low risk, it only tightens. **Tests:** rows in that test for delete, disable and reorder.
- **Tried to refute:** for `:cue-reroutes` the lock refuses `:chain/set-items` outright, and `show_lock_test.clj:730` pins that. So the effects-cell case is an omission. I found no plan that allows it.

### 2. Every list edit is two events, and the list carries its write address three ways
**Architecture · Med · *Read***

- **Where:** 10 handlers in `handlers/list.clj` (`:94` to `:286`) return a `:dispatch` of `on-change-event` + `on-change-params` + the whole new vector. The list views send `:items-path`, `:on-change-event` and `:on-change-params` (`views/components/list.clj:60`, `list_dnd.clj:55`), and `:items-path` can itself be an owner map (`with-items-path`, `list.clj:328`).
- **What the second event does:**

| Follow-up | Used by | Beyond `assoc-in` |
|---|---|---|
| `:chain/set-items` | cue, effect and projector lists | a gone-cell check, the automation override |
| `:cue-chain/set-item-effects` (`cue_chain.clj:129`) | a cue item's effects | nothing |
| `:timeline/update-tracks` (`timeline.clj:302`) | timeline tracks | removes orphaned clips |

- **Why it costs:** the pipeline runs twice per edit. The selection changes in the first event and the items in the second, so a refused or ignored second half leaves the first half done. The undo label has to ride on the follow-up. The lock sees only a bare vector, which is how finding 1 got in.
- **Fix:** one pure `write-items [state address items]` keyed by the list's address (`{:domain :entity-key}` with an optional `:owner-id`), with the track orphan rule as its one special case. The list handler then returns the final `:state` and `:history/description` in one event, and the views pass one address.
- **Cost:** `list.clj`, `cue_chain.clj`, `timeline.clj`, `chain/core.clj`, the four list views, `show_lock.clj` · M · medium risk: undo labels and the lock must see the same edit. **Tests:** list handler tests, `show_lock_test`, `ui-test` list tests.
- **Tried to refute:** the indirection predates the domains sharing `chain-paths/chain-config`. Today that table and `owner-effects-path` can already name every one of these lists but the tracks.

### 3. Five readers of "the value this control sent", and the main one checks nothing
**Parallel concept · Med · *Ran***

| Reader | Text | NaN or Inf | Wrong type |
|---|---|---|---|
| `chain/params.clj:133` `handle-update-param` | a separate event, `:156` | **stored** | **stored** |
| `keyframe.clj:236` `update-param-value` | same event, `:text` | refused | refused |
| `modulator.clj:186` `static-value` | same event | refused | refused |
| `modulator.clj:144` `field-value` | flags `:text-field?`, `:mod-text-field?` | refused | refused, by type |
| `timeline.clj:427` `clip-param-value` | same event | passed to the op | passed to the op |

- **Probe:** `:chain/update-param` on Scale's `:x-scale` stored `##NaN`, `##Inf`, `"abc"` and `{:a 1}`. The same four through `:keyframe/update-param` left 1.0.
- `:chain/update-spatial-params` (`params.clj:71`) and `:keyframe/update-spatial-params` (`keyframe.clj:268`) both stored `##NaN`.
- **Why it costs:** a fix to one reader doesn't reach the others. The views also send `:min`, `:max` and `:is-int?` with every text edit, though the handler can look up the spec. The cue chain repeats the pair of events (`cue_chain.clj:98`, `:103`).
- **Fix:** one `params/event-value [spec event]` returning `[v]` or nil: text parsed to the spec's own range and type, a number finite, a choice one of its choices. All five call it. `-from-text` events fold into the plain ones.
- **Cost:** those four handler files, `cue_chain.clj`, three view files · M · medium risk: a field whose range is wider than its slider's must keep it, so compare the ranges first. **Tests:** one table in `chain_params_handlers_test.clj` replaces the per-family cases.
- **Tried to refute:** the tick survives bad values (`open-sweep-test`), so this isn't a crash. I didn't find a control that sends NaN today. The case rests on the disagreement and the duplicated events.

### 4. Link, MIDI, OSC, gamepad and keyboard settings live in two places
**Jank (double write) · Med · *Read***

- **Double writes:** `with-setting` (`input.clj:26`) and `set-link-setting` (`timing.clj:99`) write `[:backend …]` and `[:config …]` together.
- **Syncs back:** `with-live-settings` and its `live-switches` map (`state/persistent.clj:415`), and `:input/sync` (`input.clj`, `handle-sync`). `saving` / `with-saved` / `:save?` (`input.clj:32-39`) then say which device answers may write the saved copy.
- **The newer settings don't do this.** Timecode, the CDJ prefs and MIDI Clock are read straight from `[:config …]`.
- **What it has cost:** six switches were forgotten at every start (2026-12-22 review, 02 #3). The fix, `8effa14c1`, added the second write and the copy table instead of removing the second place.
- **Root cause:** the `[:backend …]` maps mix what the operator chose with what the device is doing.
- **Fix:** `[:config …]` is the only home of a choice. `[:backend …]` keeps facts: `:server-running?`, `:listening-port`, `:connected-devices`, `:link-bpm`. A reader per setting in `input/status.clj`, as `saved-ltc-line` and `link-latency` already are, covers bad saved values.
- **Cost:** `input.clj`, `timing.clj`, `state/persistent.clj`, `state/domains.clj`, `input/link.clj:95`, `:210`, the settings views, `app.clj:299` · M · medium risk: a server that fails to start turns the live `:enabled?` off but keeps the saved one at start-up, so that rule must survive. **Tests:** `settings_autosave_test`, `settings_file_test`, the input handler tests.

### 5. "Is this the answer I'm waiting for?" is written eight ways, and one import isn't checked
**Parallel concept · Med · *Ran* for the import**

| Work | Identity | Kept at |
|---|---|---|
| MIDI, OSC, LTC | uuid, `h/input-request` | `[:backend :input dev :requests kind]` |
| scan | `:scan-id` | `[:projector-ui]` |
| address check | `:check-id` | `[:rig-ui :reach id]` |
| buffer test | `:run-id` | `[:backend :lead-test]` |
| CDJ network | `:session` | `[:backend :djlink]` |
| rekordbox | `:request-id` | the dialog |
| browser | a counter | `[:ui :browser]`, two shapes |
| clipboard, cue files, Save As | `:document-id` | the event (`h/for-document`) |

- **The gap:** the preset bank's Import sends `:then {:event/type :cue-chain/add-preset :col :row}` with no document stamp (`views/components/preset_bank.clj:40`, `handlers/ilda.clj`). In the probe, an import that came back after the document changed put its item in cell [7 3] of the new show. The same file dropped on a grid cell is stamped (`grid.clj:174`) and was ignored.
- **Likelihood is low:** the file must still be reading when New or Open runs.
- **Fix now (S):** stamp `:then` in `handle-import` and `handle-import-built-in`, and check it once in `handle-imported`. That removes the need for `:grid/ilda-dropped`'s own check.
- **Fix when next touched (S to M):** make `input-request`, `latest-request?` and `answered-request` take a path instead of a device and kind. Scan, buffer test, rekordbox and browser can then use them.
- **Leave apart:** CDJ `:session` (a connection's lifetime, not a request), the learn id and the rig's `:seq` (every write counts, not only the latest).
- **Tests:** a row in the ILDA handler tests; the existing late-answer tests for each family.

### 6. An effect is addressed by path and by instance, and the lock needs a list to know which
**Jank · Med · *Read***

- **Where:** `wrap-effect-instance-target` (`chain/helpers.clj:65`) turns `:effect-instance-id` into a current `:effect-path`, but only for `chain` and `keyframe` (`:62`). Modulator events resolve it themselves (`modulator.clj:38`, `:74`). So do two colour events the wrapper already covers (`params.clj:231`, `keyframe.clj:399`).
- **The cost:** `show_lock.clj:57` keeps `instance-addressed`, six event types, to know where to look. A new modulator event missing from it would skip the Reroute rule. Two of the six are already unnecessary. Views still send a render-time `:effect-path` that the wrapper overwrites.
- **Fix:** add `"modulator"` to `instance-namespaces`. Delete `instance-addressed` and the four local lookups. Then stop sending `:effect-path` from the parameter editors.
- **Cost:** `chain/helpers.clj`, `modulator.clj`, `keyframe.clj`, `params.clj`, `show_lock.clj` · S for the handlers, M with the views · low risk. **Tests:** `show_lock_test.clj:780` covers both kinds. Handler tests that call `modulator/handle` directly need the path, or should go through the pipeline.
- **Watch:** `timeline/automation.clj` (`handle-set-wave`) calls `modulator/handle` directly, outside the wrapper.

### 7. Ask, answer, recompute, compare: the "this lets light out" question is hand-built five times
**Parallel concept · Med · *Read* · needs the owner's yes and the full safety gate**

- **Where:** Undo and Redo (`history.clj:119`), rig set-up and the show's setup (`rig.clj:115`, `:127`, `:139`), turning a laser on (`projector.clj:263`, `:278`), one zone's edit (`:676`), Copy (`:720`).
- **Common:** each computes the state after, compares light, asks through `guard/ask-review`, and on the answer checks staleness, recomputes and refuses with `zone-changed-text` if anything differs.
- **Really different:** the wording, what counts as "the same" (zones, changes, or never-set lasers), and what a change that asks nothing does.
- **Do they disagree?** I compared the acceptance checks and found no case where one lets through what another refuses. `history.clj` and `rig.clj` write the same rule differently, which is what makes it slow to check.
- **Fix:** one `guard/reviewed [state event {:after-of :changes-of :question}]` that owns the answer half. Callers supply three functions. Start with `rig.clj` and `history.clj`, which share a rule, and leave the single-zone edit apart if it doesn't fit.
- **Cost:** `safety_guard.clj` is a safety-stage file, so this needs a model check, several reviewers and the cost probes. · M · high care. Do it only when this code has to change anyway. **Tests:** the safety guard, rig, projector and history handler tests, unchanged.

### 8. A cue cell and an effects cell have twin handlers for the same nine jobs
**Parallel concept · Med · *Read***

- **Where:** `grid.clj` (231 lines), `effects.clj` (189 lines), and the cue half of `cue_chain.clj`.
- **The pairs:** copy, paste, clear, move, save to project, save to a folder, load a file, file read, drop. Open editor, set name and add-from-bank pair up between `cue_chain.clj` and `effects.clj`.
- **Common:** `state.grid` already takes `:cues` or `:effects`. The pairs differ in the clip type, the file kind, the content test and the event names.
- **Real differences:** a loaded effects cell starts off (`effects.clj:108`); a timeline clip gets its own notice on the cue grid; `.ild` and `.svg` drops are cues only.
- **Small disagreement:** moving an effects cell needs content (`:65`), moving a cue cell doesn't (`grid.clj:94`).
- **Also:** "does this effects cell hold anything" is written out in full at `effects.clj:67`, `:73`, `:84`, `reroute.clj:41` and `vibes.clj:97`, though `effects-content?` exists.
- **Fix:** `handlers/cell.clj` with one spec per grid and the nine jobs once. Triggering, pads and column targets stay in `grid.clj`. Put the content test in `state.grid`.
- **Cost:** those files, `menu.clj`'s `edit-cell-commands`, no view change if event names stay · M · low risk. **Tests:** the grid, effects and clipboard handler tests, unchanged.

### 9. Playing a show by hand has two sets of rules
**Parallel concept · Med · *Ran* · one question for the owner**

- **Where:** the Shows table (`shows.clj:117`, `:139`, `:496`, `:520`) and the editor (`timeline.clj:498`, `:511`, `:517`, `:528`, `:535`). A trigger uses either, by behaviour (`triggers.clj:32`, `shows.clj:100`).

| | Shows table | Editor |
|---|---|---|
| Another show is playing by hand | stops it | plays both |
| The show follows timecode or CDJs | says why it won't play | does nothing, silently |
| Seek to NaN | lets it reach `seek-beat` (`number?`) | **stores NaN as the cursor** |

- **Probe:** play A from the table, then B in the editor: two active shows, and the table's Stop ends only A.
- **Fix:** pure `play`, `pause`, `stop` and `seek` on a show id in one place (`timeline/playback.clj`), with "one at a time" as an argument. Both families and the trigger call it. Read `:beat` with `cue-timing/finite`.
- **Question:** should playing in the editor stop a show started from the table? ★ Yes for a hand press, no for a held trigger, which needs to overlap.
- **Cost:** `shows.clj`, `timeline.clj`, `triggers.clj` · M · medium risk: what plays changes. **Tests:** shows, timeline and triggers handler tests, the vibe and recording walks.
- **Tried to refute:** I found no plan or doc that says the two should differ. The editor's Play may be disabled for a following show; I didn't check the view.

### 10. The effects map is read back as a return code, and its key order carries meaning
**Jank · Low to Med · *Read***

- **A notice's timer means "refused".** `shows.clj:262`, `:273` and `:299` test `(:dispatch-later effects)` to learn that a typed BPM was bad. The first edit that succeeds with a notice will be marked invalid and keep the field open.
- **An undo label means "it changed".** `timeline.clj:267`, `:453`, `timeline/region.clj:317`, `:330` test `(:history/description res)`.
- **A map type means "in this order".** Exit returns `(array-map :settings/write … :system/exit true)` (`menu.clj:327`). It works while the map stays under nine keys and no wrapper rebuilds it, but the ordering rule in `core.clj` (`in-effect-order`) doesn't know about it. If it broke, the last settings change would be lost at Exit.
- **Fix:** `apply-edit` returns `{:problem …}` or `{:show …}` and the caller builds the notice. `op-effects` returns `:changed?`, or callers compare states as `timeline.clj` does elsewhere. Add `:system/exit` to `placed-effects` as the last one, and use a plain map.
- **Cost:** `shows.clj`, `timeline.clj`, `region.clj`, `core.clj`, `menu.clj` · S · low risk. **Tests:** `effects-run-state-first-and-follow-ups-last-test` gets the exit rule; the Shows edit tests stay.

### 11. Small rules with several copies, two of which disagree
**Reuse · Low to Med · names *Ran*, the rest *Read***

- **What a blank name means.** Typing three spaces:

| Editor | Result |
|---|---|
| Show, in the Shows table (`shows.clj:193`) | name removed |
| Show, in its editor (`timeline.clj:334`) | stored as `"   "` |
| Cue (`cue_chain.clj:195`) | stored as `"   "`; an empty name stores `:name nil` |
| Effects cell (`effects.clj:148`) | same code as the cue (*Read*) |
| Vibe (`vibes/library.clj:297`) | trimmed, blank ignored |

  Fix: one `with-name [m text]` that trims, and removes the key when blank. S.
- **"Forget the control of X"** is four events doing one filter: `input.clj:493`, `vibes.clj:43`, `zone_step.clj:22`, `recording.clj:117`. Only the vibe one releases held keys, and only the recording one skips a no-op. `learn-attempt/learn-target` already gives every action an identity, and learning uses it (`input.clj:418`). Fix: one `:input/clear-control {:target-action …}`. It touches the lock list, the labels and seven view files. S to M.
- **"Put this clip on both clipboards"** is written out at nine places beside `h/handle-copy-to-clipboard`: `list.clj:162`, `:177`, `step_grid.clj:224`, `timeline/automation.clj:121`, `timeline/region.clj:38`, `:50`, `:130`, `:143`, `timeline/poses.clj:135`. The timeline ones stamp the clip with `System/currentTimeMillis` (six reads) instead of the event's `:time`. Fix: `h/copied [effects clip]`. S.
- **Remove laser and Forget laser** build the same question in two files (`projector.clj:562`, `rig.clj:255`), and Forget only dispatches Remove. Yet one says the next scan finds the laser "turned off" and the other that it is added "as a new laser". Fix: one function with the verb, and one true sentence. S.

### 12. `:ui/update-dialog-data` guesses its fields from the event
**Jank · Low · *Read***

- **Where:** `ui.clj`, `not-dialog-fields` and `handle-ui-update-dialog-data` (`:63`).
- **What it does:** without `:updates`, every plain key of the event that isn't on a denylist becomes a dialog field. So anything the pipeline adds to events has to be added there. `:time` was once written into dialogs this way (2026-12-03 review, 02 #10), and `18c28d9e7` added the list.
- **Who needs it:** only `views/components/inline_edit.clj:55`, `:63`, plus one `:tab-id` sender (`views/dialogs/effect_chain_editor.clj:28`). The other seven senders use `:updates`.
- **Fix:** those three send `:updates`, or the effects bank gets a set-tab event as the cue bank has. Delete the denylist, `dialog-field?` and the `tab-id` branch.
- **Cost:** three files · S · low risk. **Tests:** the ui handler tests, the inline edit UI test.

### Older findings still open

- **tech-debt/04 phases 3 to 6:** `core.clj` is 997 lines and the most changed file here (117 commits since 2026-10-30). When it is split, give the file and device jobs one helper: 22 `async/submit!` calls, and 17 lines that merge a result or an `:error` into `on-result`.
- **tech-debt/10 P2 to P4:** a new event still needs its handler, `blocked-events` (`show_lock.clj:15`) and `event-descriptions` (`history.clj`) edited by hand, and nothing fails if one is missed. 40 of the 62 commits to `show_lock.clj` since 2026-11-20 also touched `history.clj` and another handler.
- **tech-debt/02 (02.3, 02.4):** `user.home` is read at seven handler sites, and narration logs remain in `menu.clj`, `keyframe.clj` and `chain/core.clj`.
- **2026-12-22 02 #10:** three handlers still change globals: `menu.clj` (stream logging, zone routing debug) and `timing.clj` (`ze/reset-zone-debug!`).

## 3. Looked at and left alone

- **The wrapper stack in `core.clj`.** Sixteen steps look like too many, but each has a reason for its place and the docstring states it.
- **Output sync, rig autosave, recovery and settings autosave.** All four diff old and new state and attach one effect. What they compare and when they write differ, so a shared wrapper would hold only a `let`.
- **`:project/save` and `:project/load` running inline.** Measured and decided (D15).
- **The step grid's own paint transaction.** A paint must begin its undo step in the same event as its first cell, so the general begin event doesn't fit.
- **`live_edits.clj` running `inner-pipeline`.** It reuses the real handlers for a drag's preview, which is what keeps the two equal.
- **The dark latch passed along by `latching.clj`.** It looks like a flag threaded through events, but it is what ties BLACKOUT to the state that carries it.
- **`:show-clock/read`'s three modes.** Slightly wide, but one place reads the clock.
- **`case` dispatchers.** The routing contract test reads them; already decided.
- **Selection in lists, the timeline, Shows and keyframes.** The rules differ (tree, time range, visible order, one edited among many). `item-tree/calculate-selection` serves the only real tree.

## 4. For other areas

- **Views:** the parameter controls pass `:min`, `:max`, `:is-int?` and two event templates per control because of finding 3 (`views/components/parameter_controls.clj:106`, `modulator_param_control.clj:114`).
- **State:** `live-switches` in `state/persistent.clj:415` goes away with finding 4.
- **Timeline:** `timeline/region.clj` and `timeline/automation.clj` each repeat "no span or lane, so return the state" around `op-effects`.
- **Input:** `input/link.clj:95` and `:210` read settings from `[:backend :link]` (finding 4).

## 5. Not read

- In scope: the `ns` form of `menu.clj`, the first lines of `timeline/common.clj`, and part of the middle of `projector.clj` (identify's end and the zone question's wording).
- Tests were read only where a finding cites them. `state/history.clj` and `vibes/engine.clj` were not reviewed.
- No live UI was opened, so where I say a control can or can't send something, it comes from reading the views.
