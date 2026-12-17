# Improvement review 02 · Events and state

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Scope:** `src/laser_show/events/**`, `src/laser_show/state/**`, `src/laser_show/subs.clj`, `src/laser_show/app.clj`, `src/laser_show/common/**`. Paths below are under `src/laser_show/` unless they start with `test/`, `resources/`, `plans/` or `docs/`.
**Related:** `plans/2026-11-07-improvement-review/02-events-state.md@e842569c` (the last review of this area), `plans/2026-11-24-plugins/00-overview.md@5257d6b5` § 1 (parked), `performance-recording/plan:plans/2026-12-02-performance-recording/` (unmerged, Ready).

**How this was checked.** Read the whole area at `426648c2`. Ran six one-shot probe JVMs (p1–p8 share one), none of them committed (scratch folder `review-02/`, outside the repo), and the dev script `dev/event_audit.clj`:

| Probe | What ran | Used by |
|---|---|---|
| p1–p8 | events through `events/handle-event-pipeline`, pure, no effects run: a forged safety question, the show lock, dialog writes, an undo label, trigger actions, Exit, `:dev/write-state`, `:source-trigger` | #1, #2, #7, #10, #11 |
| a1 | `app/start-test!` headless: Save to a scratch zip, Open it back, then 4 start/stop cycles counting threads | the reconciliation table, #18 |
| a2 | `start-test!`, then an event whose effect throws; first, the key order of a merged effects map | #8, #6 |
| a3 | `:projectors/add-manual` while streaming, pure pipeline | #4 |
| a4 | SHOW LOCK on: calibration mode, a corner-pin edit, a settings edit | #3 |
| a5 | bytes allocated per event, escape analysis off (as the scorecard counts) | #13 |

Byte counts don't depend on machine load. No timings are quoted.

## 1. Summary

The pipeline is in good shape: everything the 2026-11-07 review called High is fixed, and a headless Save/Open round trip and four start/stop cycles came out clean. The biggest finding left is a safety one: the generic dialog events can write a Z1 question's own permission, and probe p2 widened a live laser's safety zone to the full range with no person answering (the lock refuses it, but only while it is on). Next come a durability gap (the show zip isn't forced to disk before it replaces the old one), SHOW LOCK letting calibration mode swap a laser's show for the test pattern, and handler errors nobody sees. The rest is contract tests, live-path logging, pad timing and dead state. Every fix proposed here can be proved headless.

## 2. Findings

### Reconciliation with the 2026-11-07 review

| # | Then | Now | Evidence at `426648c2` |
|---|---|---|---|
| 1 | Save reverts its own result | **fixed** | `events/handlers/menu.clj:282-307` asks for `:project/save`. `events/core.clj:343-358` writes, then runs `:project/mark-clean` (`events/handlers/files.clj:19-26`). Probe a1: after Save, `dirty?` is false and `current-file` is set |
| 2 | Lost updates from out-of-band writers | **fixed** | One event thread (`events/core.clj:1184-1206`). Write guard `state/core.clj:140-160`, installed at `app.clj:253` and `:448`. Dev check `events/core.clj:206-251` |
| 3 | MIDI/OSC `:enabled` vs `:enabled?` | **fixed** | `events/handlers/input.clj:81-92`, `:179-189`. Grep finds no `:enabled` key in events or subs |
| 4 | Effects that aren't registered | **fixed** | `:system/exit` and `:system/open-url` are at `events/core.clj:1121-1122`; `:learn-promise` is gone. Still no contract test (#7) |
| 5 | Live actions pollute undo | **fixed** | The document policy (`state/history.clj:21-38`, `:59-66`). `events/handlers/history.clj:444-448`; triggers skip undo (`:432`) |
| 6 | Dirty flag kept by hand | **fixed** | Derived by `wrap-dirty` (`events/handlers/history.clj:546-570`; `events/helpers.clj:7-8`) |
| 7 | Open merges instead of replacing | **fixed** | `state/persistent.clj:274-281`, `:299-344`, `:354-389`. A failure shows a notice (`events/handlers/menu.clj:276-280`). Probe a1 |
| 8 | New wipes runtime state | **fixed** | `state/persistent.clj:391-406` |
| 9 | Triggers send unrouted events | **still open** (part) | `:apply-preset` still sends `:preset/apply`, an unknown domain (`events/handlers/triggers.clj:185-186`, `events/handlers.clj:90-93`; probe p5). `:blackout` still means Stop (`triggers.clj:173`). See #7 |
| 10 | The `:time` co-effect overwrites the input's time | **fixed for keys** | Keys carry `:input-time` (`events/handlers/triggers.clj:126-134`, `:146-156`, `:174`; `vibes/engine.clj:495-496`). Left: on-screen pads carry none, and `input_mapper.clj:107-110` sends a `:time` that cljfx overwrites (#12) |
| 11 | Sync-to-downbeat | **superseded** | Beat alignment replaced it (2026-11-25) |
| 12 | Modulator/keyframe exclusion | **fixed** | `b4a940c`, `d8a4693`; the 2026-11-23 toggle fix |
| 13 | `(or (:fx/event e) …)` turns false into nil | **fixed** | `h/first-some` (`events/helpers.clj:62-66`). The `or`s left read keywords, text and numbers only |
| 14 | `:ui/update-dialog-data` merges `:time` | **still open** | `events/handlers/ui.clj:78`; probe p3. See #10 |
| 15 | Clipboard impure and blocking | **fixed** | `events/core.clj:423-477`, `events/helpers.clj:178-235`. Paste gives new ids (`events/handlers/grid.clj:192-194`) |
| 16 | List ops take two steps, wrong labels | **fixed** | `:dispatch` runs inline (`events/core.clj:186-192`, `:262-271`). Labels are on the events (`events/handlers/list.clj:178`, `:245`, `:294`, `:329`). `history-labels-name-real-events-test` |
| 17 | Zone group refs left dangling; ids by the millisecond | **fixed** | `events/handlers/zone_groups.clj:264-286`; `rig/unique-projector-id` (`events/handlers/projector.clj:362-367`) |
| 18 | Undo and load don't resync the engines | **fixed** | `events/handlers/output_sync.clj:25-34`; `prune-active-cues` (`events/handlers/history.clj:124-142`) |
| 19 | Handlers do I/O and JavaFX work | **mostly fixed** | Device, Link and CDJ workers (`events/core.clj:497-506`, `:544-562`). Left: the Help menu's debug handlers and `ze/reset-zone-debug!` (#17), JavaFX events read on the event thread (#12), and project zip I/O inline (deferred 2026-11-23) |
| 20 | events require a views ns | **fixed** | No `laser-show.views` require in events, state or common. kondo's `core-code` boundary enforces it |
| 21 | Undeclared and dead state keys | **still open** | #15 |
| 22 | The `dispatch!` fallback is a second interpreter | **fixed** | `events/core.clj:1134-1139`, `:1245-1251`; `fallback-runs-every-effect-test` |
| 23 | `stop!` not symmetric with `start!` | **fixed** | `app.clj:337-390`. Probe a1: no thread growth over 4 cycles. `start!` itself is #18 |
| 24 | Duplicated logic | **fixed** | `:grid/cell-clicked` is an alias (`events/handlers/grid.clj:241-242`); trigger-map moves live in `vibes.refs` |
| 25 | Grid cells recompute every tick | **fixed** | Show clock Phase 3 and the reactivity plans (merged `4c5eae64` … `b875b628`) |
| 26 | Live trigger path latency | **partly** | The second hop is now inline (`events/core.clj:262-265`). INFO logs remain (#13). A separate live lane (old L2) wasn't built |
| 27 | Small issues in `common/` | **partly** | The 5 ms docstring is fixed. `util/remove-keys` and `remove-vals` are still broken, and the CPU claim in `common/timing.clj:52` is still wrong (#16) |
| 28 | Missing tests | **mostly fixed** | `test/laser_show/events/core_test.clj`, `test/laser_show/subs_test.clj`, `test/laser_show/state/history_walk_test.clj`, … Left: no test that every event is routed and every effect key registered (#7) |
| carry | Export no-op; placeholder docs URL; zone cue count 0; clipboard stubs; duplicate grid events | **fixed** | No `:file/export` (`events/handlers/menu.clj:625-669`); real URL (`:563-564`); `subs.clj:1283-1300`; stubs gone; `grid.clj:241-242` |
| row 11 | T1 state-write discipline | **done** | As row 2 |
| row 14 | T3 undo/dirty boundary | **done** | Save/Open on the event thread stays deferred (2026-11-23); there's no new evidence. Device I/O (old M4) is now on workers (`input/devices.clj:227-246`, `input/link.clj:487-508`) |
| row 15 | T5 narrow subscriptions | **done** | The reactivity plans; `cache-working-set-test` covers both chain editors |
| row 18 | Test coverage | **mostly done** | As row 28 |
| decision | Adopt or delete the `triggers/` engine | **resolved** | Only `matcher`, `tap_tempo`, `shuffle_bag` and `janitor` are left, and each is used (grep). Reviewer 05 to confirm |

The 2026-12-01 practices work in this area is built. The undo/redo walk (`test/laser_show/state/history_walk_test.clj`) exists, and so does the `Safety-reviewed:` fence. 13-durable-state called saves "atomic". They are, but they aren't durable (#5).

### Findings

**1. The generic dialog events can forge a Z1 safety question.**
**Severity** Med · **Verified** (p2, p2b, p2c) · **Headless** yes · **Prior:** plugins plan § 1, the "`:ui/confirm` continues whatever `:confirm-event`…" row.
- A Z1 question is bound to its own answer. The answer's `:review-id` must equal `[:ui :dialogs :confirm :safety-review :id]`, and the intent comes from that map (`events/safety_guard.clj:317-357`; `events/handlers/projector.clj:822-846`).
- But `:ui/update-dialog-data` merges any keys into any dialog (`events/handlers/ui.clj:64-85`), and so does `:ui/open-dialog` (`:30-42`). `:ui/confirm` then dispatches whatever `:confirm-event` the dialog holds for a matching `:review-id` (`:104-111`).
- Probe p2: the lock is off, `:p1` is streaming, and its zone is `[-0.5 -0.5 0.5 0.5]`. One `:ui/update-dialog-data` wrote `{:open? true :safety-review {:id 777 :intent {:event/type :projectors/reset-safety :projector-id :p1} :geometry 0} :confirm-event {…}}`. Then `:ui/confirm {:review-id 777}` ran. Result: `:p1`'s zone was `{:limit [-1.0 -1.0 1.0 1.0]}`, wider, while it was still outputting. Nobody answered anything. p2b did the same through `:ui/open-dialog`.
- p2c: with the lock on, `reviewed-widening` refuses it (`events/show_lock.clj:243-245`).
- The same holds for `[:ui :dialogs :rig-report]`. Its `:hardware` is the show's laser data, and `:rig/import-new-lasers` takes it from there (`events/handlers/rig.clj:155-161`, `:266-275`). That variant was read, not probed.
- No view does this today: `:confirm` gets only `:choice-value` (`views/dialogs/confirm.clj:44-46`). But "only its own answer continues it" (`events/safety_guard.clj:14-17`) holds only while every caller behaves. Any in-JVM code can break it: a view bug, the REPL, or a future plugin.

**2. What can bypass SHOW LOCK or a question today.**
**Severity** Low · **Verified** (p5–p8) and **Read** · **Headless** yes · **Prior:** plugins plan § 1 table, written at `7b320b3`.

| Fact in the plugins table | At HEAD |
|---|---|
| The lock decides by `:event/type` alone | No longer quite: also `pattern-edit?`, `commit-edit-refused?` and the proposal checks (`events/show_lock.clj:123-153`, `:229-247`) |
| `:vibe/set-show-lock` isn't refused | True, by design (`events/handlers/vibes.clj:107-112`) |
| Z1 questions trust `:confirmed?` | **Fixed**: `:review-id` (`events/handlers/projector.clj:822-846`, `events/handlers/rig.clj:163-194`, `events/handlers/history.clj:146-173`). Identify still trusts `:confirmed?` (`projector.clj:761-769`). That question is about interrupting the show; the pattern stays clamped and zoned |
| `:ui/confirm` + `:ui/update-dialog-data` | **Open**, and it now beats the review id (#1) |
| `:dev/write-state` runs any fn | **Open**, in every build, through the lock (`events/handlers/dev.clj:22`, `events/core.clj:706-711`; p7) |
| `:file/exit :force? true :rig-force? true` skips both questions | **Open** (`events/handlers/menu.clj:386-397`; p6 returned `{:system/exit true}` on a dirty show) |
| `:source-trigger` adds no undo step | **Open**: any event that carries it skips undo (`events/handlers/history.clj:430-432`; p8: `:zones/set-label` changed the show with 0 undo steps) |
| No schema; unknown events ignored | **Open** (`events/handlers.clj:90-93`; `{}` defaults, e.g. `events/handlers/ui.clj:211-213`) |

Which sources other than the app's own code can send such an event? None today:
- Trigger actions go through a fixed table, `action-event` (`events/handlers/triggers.clj:136-189`). It can only produce `:vibe/press`/`:release`/`:select`, `:zone-map/press`, `:pattern-pads/press`/`:step`, `:grid/trigger-cell`/`:activate-cell`/`:release-cell`, `:effects/toggle-cell`, `:timeline/play`/`:stop`, `:shows/toggle-run`, `:transport/stop`, `:timing/tap-tempo` and the unrouted `:preset/apply`.
- MIDI, OSC and the gamepad reach the pipeline only as `:trigger/input`, `:vibe/release-all` and `:trigger/retire` (`events/handlers/input_mapper.clj:75-112`). During a learn, the waiter also sends `:input/learn-captured`, which binds the action stored in state for that attempt, never one from the event (`events/handlers/input.clj:603-615`).
- A saved trigger map holds `{:type …}` actions, which go through the same table.
- `[:triggers :definitions]` is never written and never saved (#15).
- Show and rig files hold no event maps. Grep finds `:event/type` only in code that builds fixed events.

Nothing pins that table. One added action that returned a dialog, `:file/*`, `:dev/*` or safety event would open all of the above to a MIDI key.

Schema: there is none for state or events (grep finds no `clojure.spec` or malli in `src/`). A full one wouldn't pay for itself here: the agent practices review dropped Malli until a first public release (`git show 40257272:plans/2026-12-01-agent-practices-review/00-overview.md`, "Dropped"), and the seeded walks already check state. What pays is Q3's two contract tests and, before plugins, L1's check at the edge.

**3. SHOW LOCK lets calibration mode swap a laser's show for the test pattern.**
**Severity** Med · **Verified** (a4) · **Headless** yes · **Prior:** new.
- With the lock on, `:projectors/toggle-calibration` goes through (a4: `calibrating-projector-id` became `:p1`, no refusal; `events/handlers/projector.clj:934-943`). The engines then draw that laser's test pattern instead of the show, "even with nothing playing" (`backend/multi_engine.clj:78`, `:156-169`, `:190-191`).
- Identify asks first while a cue plays and lasts 3 s (`projector.clj:756-775`). Calibration mode asks nothing and lasts until it is switched off.
- A corner-pin edit also goes through while locked. a4: `tl-x` became 0.5 with one undo step; `pattern-edit?` only looks at zone patterns (`events/show_lock.clj:123-144`).
- The light stays inside the safety zone, which is the last stage. But the lock refuses `:projectors/update-settings` (a4) while it lets these through, and its docstring says projectors are refused (`events/show_lock.clj:4-7`).
- Q-Z3-6 decided only that the fit guard goes through, "like a calibration edit" (`plans/2026-11-19-zones/05-phase-z3-routing-core.md@e842569c:522-524`, `:556`). Nothing decided calibration mode.

**4. A new laser starts lighting at once, at the full range, with no question.**
**Severity** Low (owner decision) · **Verified** (a3) · **Headless** yes · **Prior:** new.
- a3: Add Projector… while streaming. The new projector is `:enabled? true` with `:safety nil`, and the effects carry `:multi-engine/refresh` naming it. No question opens (`events/handlers/projector.clj:345-390`, `events/handlers/output_sync.clj:13-34`).
- A nil zone is the full range (`animation/safety.clj:71`).
- The same holds for Import n new lasers (`state/rig_file.clj:440-451`), an Undo of Remove, and an Undo of Off: `guard/growing` only counts lasers that were outputting before (`events/safety_guard.clj:62-71`).
- D-28 is about a live laser's zone growing (`plans/2026-11-19-zones/00-overview.md@e842569c:92`), and ZR's invariant 11 calls a show's setup "a choice the user made" (`plans/2026-11-19-zones/09-phase-zr-rig-file.md@e842569c:273`). Neither covers a laser added by hand mid-show. Scan-found lasers start off (`projector.clj:77-83`).

**5. The show zip isn't forced to disk before it replaces the old one.**
**Severity** Med (data loss, low likelihood) · **Read** · **Headless** partly (the code path yes; a power cut no) · **Prior:** new.
- `write-project!` writes the staged zip, reads it back and moves it onto the target atomically (`state/persistent.clj:443-486`). The zip goes through `io/output-stream` and is closed without a sync (`state/serialization.clj:270-277`).
- The read-back proves only the page cache. After a power cut soon after a Save, the renamed file can be empty or short, and the old version is already gone. This is the classic rename-without-fsync failure.
- The rig file already does this right: `force-write!` (`state/rig_store.clj:138-148`).

**6. An event's own snapshot effects run after its inline follow-ups.**
**Severity** Low (latent) · **Read**; the merge order **Verified** (a2's first line) · **Headless** yes · **Prior:** new.
- `state-first` runs `:state`, then the rest in map order (`events/core.clj:968-993`). `wrap-rig-autosave` merges `:rig/write` in after the handler's keys (`events/handlers/rig_autosave.clj:57-61`). a2 printed `(keys (merge {:state 1 :dispatch 2} {:state 3 :rig/write 4}))` as `[:state :dispatch :rig/write]`.
- So a `:dispatch` runs inline, with its own newer `:rig/write`, before the outer event's older one.
- `rig-store/submit!` keeps the last rig submitted (`state/rig_store.clj:289-316`). `output-runtime/submit-sync!` replaces a sync that hasn't run yet (`backend/output_runtime.clj:399-403`).
- If one event ever both changes the rig and dispatches another rig change, rig.edn would get the older rig, its safety zones and calibration with it. The newer edit would be lost until the next one.
- No event does both today (grep of handlers that return `:dispatch`).

**7. A trigger can send an unrouted event, and no test checks routing or effect keys.**
**Severity** Low-Med · **Verified** (p5) · **Headless** yes · **Prior:** 02 #9, #28, old L1.
- p5: a key bound to `{:type :apply-preset}` dispatches `:preset/apply`. It hits "Unknown event domain" (ERROR, `events/handlers.clj:90-93`) and does nothing.
- `{:type :blackout}` dispatches `:transport/stop` (`events/handlers/triggers.clj:172-173`), which is Stop, not vibe BLACKOUT (`[:vibe-runtime :blackout?]`).
- Only an old or hand-edited trigger map holds either type: no view makes them (grep).
- Nothing checks that every `:event/type` literal names a routed domain. Nothing checks that every key a handler returns is a registered effect. cljfx throws "Effect … does not exist" (cljfx 1.10.6 `event_handler.clj`, `wrap-effects`).
- `dev/event_audit.clj` tries. At `426648c2` it lists 65 "missing handlers", nearly all false: effect keys, docstring examples, `case` branches whose body starts on the next line (`events/handlers/keyframe.clj:586`), and the timeline's handler map (`events/handlers/timeline.clj:695`). And it doesn't list `:preset/apply`.

**8. A handler or effect that throws is invisible to the performer.**
**Severity** Med · **Verified** (a2) · **Headless** yes · **Prior:** new.
- `agent-error-handler` only logs (`app.clj:96-102`). a2: an event whose effect threw left no notice, and the next event ran normally.
- Mid-show, a press whose handler throws does nothing, and the screen doesn't say so.
- A throwing effect also skips the rest of its event's effects: `wrap-effects` is one `doseq`.

**9. Open and Save failures don't say why.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** new.
- `read-project` logs the reason and returns nil (`state/persistent.clj:412-425`). `write-project!` returns false (`:443-486`).
- The notices say only "Could not open show.zip" or "Could not save show.zip" (`events/handlers/menu.clj:276-280`, `:309-315`). A permission problem, a full disk and "content.edn at [:chains :cue-chains] is not a map" all look the same.
- The rig file's status line does say why (`state/rig_store.clj:61-70`).

**10. `:ui/update-dialog-data` writes the co-effect `:time` into a dialog.**
**Severity** Low · **Verified** (p3) · **Headless** yes · **Prior:** 02 #14.
- `reserved-keys` lacks `:time` (`events/handlers/ui.clj:78`). p3: the zone group editor's dialog gained `:time 1000`.
- Every editor's `:editing-name?` event does this (`views/dialogs/cue_chain_editor.clj:315-323`, …). Each one also changes the dialog map its subscriptions read.

**11. The undo meta keys have two precedence rules.**
**Severity** Low · **Verified** (p4) · **Headless** yes · **Prior:** performance-recording § 8 F-2.
- `:history/description` takes the effects' value first. `:history/coalesce-key` takes the event's first (`events/handlers/history.clj:430-434`).
- The ns docstring says only "(event or effects)" (`:7-13`). `handle-apply-op`'s docstring says the event's label wins (`events/handlers/timeline.clj:162-170`).
- p4: a `:timeline/apply-op` carrying `:history/description "MY LABEL"` got the undo label "Set Timeline Length". The recording plan's Q1 fixes that one docstring; the rule should be one for all three keys.

**12. On-screen pads carry no input time.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** 02 #10.
- A vibe pad's press becomes `:vibe/press` with no `:input-time` (`events/handlers/vibes.clj:70-81`), so the engine times it at handling (`vibes/engine.clj:495-496`). A zone map pad is the same (`events/handlers/zone_maps.clj:221-229`).
- Behind a slow event (Save, Open, an import), a held pad can be taken for a tap, its HIT tap tempo is off, and a "next beat" switch can miss its beat.
- The recording plan's capture path stamps entries `(or (:input-time event) (:time event))` (`git show performance-recording/plan:plans/2026-12-02-performance-recording/02a-capture-path.md@e842569c`, lines 13 and 25), so recorded pad presses would inherit this.
- Handlers also read JavaFX events on the event thread (`events/handlers/vibes.clj:40-60`), which the state doc says to do on the FX thread (`docs/CLJFX_STATE_MANAGEMENT.md:11`).
- Separately, `events/handlers/input_mapper.clj:107-110` passes `:time (:timestamp event)`, which `wrap-co-effects` overwrites. That key is dead and misleading.

**13. Every grid press logs two INFO lines.**
**Severity** Low · **Verified** (a5) · **Headless** yes · **Prior:** 02 #26 / old Q11.
- `resolve-trigger-mode` and `handle-grid-trigger-cell` each log a map at INFO on every press (`events/handlers/grid.clj:29-33`, `:107-110`). So does `:keyframe/select` (`events/handlers/keyframe.clj:217-219`).
- a5, escape analysis off, macOS arm64: a press is 25,845 bytes per call as shipped and 14,480 with the grid logger at WARN, so 44 % of the press. For scale, `:timing/set-bpm` is 8,880 and a tab switch 5,232.
- `resources/logback.xml:16-17` ships `laser-show` at DEBUG to a synchronous console appender, so every `log/debug` in a handler runs in the packaged app too.
- The time cost is *unverified*.

**14. `:dispatch-later` holds one sleeping thread per timer.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** plugins plan § 1 "Timers".
- Each one is a `future` that sleeps (`events/core.clj:273-281`): 6 s per notice (`events/helpers.clj:83-87`), 3 s per Identify.
- It can't be cancelled, and tests wait in real time. The gesture alarm already has the better shape: one scheduler and a replaceable `schedule-…` fn (`events/core.clj:288-341`).

**15. Dead and undeclared state.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** 02 #21 / old M6.

Declared in `state/domains.clj`, but nothing reads them:
- `[:timing :beat-position :bar-position :last-beat-time :beats-elapsed :quantization]` (`:42-52`);
- `[:playback :active-cue :cue-queue]` (`:69-72`): only Stop clears `:active-cue` (`events/handlers/timing.clj:108`);
- `[:ui :selected-preset]` (`:162-163`), `:drag` (`:170-175`), `:preview` (`:218-220`), `:window` (`:244-246`), `:components` (`:247-253`);
- `[:backend :input :router]` and `:values` (`:577-580`), and `[:backend :logging]` (`:582-585`). The router keeps its own atom (`input/router.clj:45-52`);
- `[:config :grid]`, `:idn`, `:osc`, `:midi` (`:289-290`, `:300-305`). These four are **saved** in every show.

The other way round:
- `[:triggers :definitions]` (`:100-103`) is read (`subs.clj:2129-2132`) but never written. `:trigger/fire` and `:trigger/tap-tempo` have no dispatcher in `src/`.
- `[:playback :active-cell]` is written (`animation/cue_timing.clj:351`, `:367`; `events/handlers/grid.clj:157-158`; `events/handlers/timing.clj:235`), never read outside tests, and not declared.
- `[:effects :selected-cell]`, `[:debug …]` and `[:ui :projector-effect-ui-state]` are written but not declared.

The recording plan's Q1 already deletes `[:timing :quantization]` and `[:playback :cue-queue]`.

**16. Dead handlers, broken helpers and stale docstrings.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** 02 #27.
- No dispatcher in `src/`: `:projectors/toggle-enabled`, `:projectors/toggle-device-expand`, `:timing/link-enabled`, `:timing/set-phase-offset-target`, `:input/osc-enable`/`-disable`, `:input/gamepad-enable`/`-disable`, `:timeline/pause`, `:grid/select-cell`, `:grid/open-cell-editor`. Grep finds each only on its `case` line, and `toggle-enabled` also in the lock's list (`events/show_lock.clj:52`).
- `toggle-enabled` reads a missing `:enabled?` as off (`events/handlers/projector.clj:530-538`). The engines read it as on (`routing/rig.clj:41-44`).
- `util/remove-keys` and `remove-vals` call `filter-keys` with their arguments swapped, so any call throws (`common/util.clj:104-114`). They have no callers.
- `->map`'s "docstring" is a body form (`common/util.clj:126-130`).
- `precise-sleep-*` and `measure-*` have no callers outside `test/laser_show/common/timing_test.clj`, and the "10-20% of one CPU core" claim for a `Thread/yield` spin is wrong (`common/timing.clj:39-69`, `:52`). The test file still ties a Windows pacing issue to `precise-sleep-until` (`timing_test.clj:33-39`), but the engines park with `park-until` (`backend/streaming_engine.clj:563`, `:573`).
- Docstrings name events that don't exist: `:chain/add-item` (`events/handlers/cue_chain.clj:281-292`) and the `:preview/set-cell-target` rename (`events/handlers/ui.clj:164-169`).

**17. Handlers that still change globals or write files.**
**Severity** Low · **Read** · **Headless** yes · **Prior:** 02 #19.
- Help's two debug toggles call `dev-config/set-idn-stream-logging!` and `ze/enable-routing-debug!` in the handler (`events/handlers/menu.clj:578-597`).
- Save State Debug requires and resolves a ns and writes a file from the handler (`:612-619`).
- Play resets a debug atom (`events/handlers/timing.clj:78-83`).
- kondo's handler ban covers `slurp`, `spit`, `future`, `swap!` and friends (`.clj-kondo/config.edn`, the `handlers` group), not project fns that do the same.

**18. `start!` doesn't stop a running app.**
**Severity** Low · **Read**; the rest of the lifecycle **Verified** (a1) · **Headless** the rest yes; `start!` itself no (it scans and opens devices) · **Prior:** 02 #23.
- a1: four `start-test!`/`stop!` cycles left no new threads. After the first, the only extra threads are the event thread and one notice timer.
- `start-test!` calls `stop!` first (`app.clj:431-432`); `start!` doesn't (`app.clj:214-222`). A second `(start!)` in a REPL leaves the first renderer mounted. Its rig lock is already held in this process, so the second window's rig is read only (`state/rig_store.clj:197-216`, `app.clj:188-190`).
- After `stop!`, `dispatch!` writes the stopped app's context synchronously (a1). That is by design.

**Pipeline order: checked, nothing new beyond #6.**
- The lock is innermost (`events/core.clj:953-966`), so history, the unsaved flag, the safety versions, the output sync and the rig autosave see a refused event as a `[:ui]` change only.
- The effect and step-grid target resolution runs just outside the lock, so the lock judges the current target.
- `:dispatch` and `:dispatch-n` run inline, each through the whole pipeline, so a follow-up the lock refuses is refused too (`events/core.clj:186-192`).
- One event thread and the write guard leave no lost update: the dev check (`events/core.clj:206-251`) has no exemptions.

**Subscriptions: checked, nothing new.**
- `subs.clj` has no snapshot reads.
- The lazy sequences in `zones-in-use`, `show-list-rows` and `playing-shows` are realized before they return (`subs.clj:1418-1423`, `:2966-2969`, `:3212-3218`).
- `projector-effect-ui-state` reads all of `:ui`, but as a cheap `sub-ctx` (`:1159-1162`).
- The whole-grid selectors stay as decided (`plans/2026-11-25-manual-checks.md` § Decided).

## 3. Proposed improvements

### Quick wins

**Q1. Dialogs whose handlers own them** (fixes #1, #10) · **Effort** S · **Risk** Low · **Tier** 1 (tightening, free under AGENTS.md § Safety)
- In `events/handlers/ui.clj`, `:ui/open-dialog` and `:ui/update-dialog-data` write nothing into `:confirm`, `:unsaved-confirm` or `:rig-report`, except `:choice-value` on `:confirm`. Only handlers open and fill them (for example `guard/ask`, `guard/ask-review`, `menu/ask-first`, `menu/prepare-open`, the `:rig/request-*` handlers). `:ui/close-dialog` stays as it is.
- The extra-key merge drops co-effect and meta keys (`:time`, `:fresh-learn-id`, `:history/*`, `:source-trigger`, `:source-input`).
- Tests, failing first:
  - `laser-show.events.ui-handlers-test/a-forged-safety-question-widens-no-zone-test` (p2 and p2b as tests)
  - `…/generic-dialog-writes-leave-handler-owned-keys-test`
  - `…/update-dialog-data-writes-no-co-effects-test`
- Keep the confirm dialog's choice UI test green.

**Q2. Pin the trigger table** (fixes part of #2) · S · Low · **Tier** 0
- Files: `test/laser_show/events/handlers/triggers_test.clj` only.
- `laser-show.events.handlers.triggers-test/trigger-actions-send-only-performer-events-test`: every action `:type` × press/release × `:behavior` through `handle-input` gives event types inside an explicit allow-list, none of them a dialog, `:file/*`, `:dev/*`, `:history/*` or safety edit.

**Q3. Routing and effect contracts** (fixes #7) · S · Low · **Tier** 0
- Files: NEW `test/laser_show/events/routing_contract_test.clj`, `events/handlers/triggers.clj`, `test/laser_show/state/history_walk_test.clj`, `test/laser_show/timeline/transport_walk_test.clj`.
- NEW `laser-show.events.routing-contract-test/every-event-type-literal-names-a-routed-domain-test`: read every form under `src/`, collect `{:event/type <kw>}` literals, and check each one's namespace against `handlers/handle-event`'s `case`. It fails today on `:preset/apply`.
- Then `:apply-preset` stays quiet: no event, one debug log. Saved maps keep their value, so no file changes.
- Add `…/every-effect-key-is-registered-test`: assert every effects key ⊆ `(keys events/effects)` inside the history and transport walks' steps.

**Q4. One precedence for the history meta keys** (fixes #11) · S · Low · **Tier** 0, with performance-recording Q1
- The handler's effects win and the event's value is the fallback, for `:history/description`, `:history/coalesce-key` and `:history/skip?` (skip is either).
- Say so in `events/handlers/history.clj:7-13`.
- Test: `laser-show.events.history-handlers-test/history-meta-keys-share-one-precedence-test`. No event sends `:history/coalesce-key` today (grep), so the switch changes nothing.

**Q5. A quiet live path, with a byte count** (fixes #13) · S · Low · **Tier** 0
- Turn the INFO logs in `events/handlers/grid.clj:29-33`, `:107-110` and `keyframe.clj:217-219` down to DEBUG.
- With reviewer 06, ship `resources/logback.xml` with `laser-show` at INFO; dev can raise it.
- Add `:grid-press` and `:vibe-press` metrics to `laser-show.perf.scorecard-test/allocation-scorecard-test`, recorded before and after (a5's 25,845 → about 14,480).

**Q6. Delete the dead code** (fixes #16) · S · Low · **Tier** 0
- Delete the dead handlers, including `:projectors/toggle-enabled`. If it is kept, it reads `rig/enabled?`.
- Delete `remove-keys` and `remove-vals`, or fix them with NEW `laser-show.common.util-test/remove-keys-test`.
- Delete the unused `precise-sleep-*` and `measure-*` with their tests, and the test file's stale pacing comment.
- Fix the two docstrings and `->map`'s.

**Q7. Effects for Help's debug actions** (fixes #17) · S · Low · **Tier** 0
- NEW effects `:debug/idn-stream-logging`, `:debug/zone-routing` and `:dev/save-state` in `events/core.clj`. The handlers return them: `events/handlers/menu.clj:578-619`, and Play's reset (`events/handlers/timing.clj:82`).
- Add `laser-show.dev-config/set-idn-stream-logging!` and `laser-show.routing.zone-effects/enable-routing-debug!`, `disable-routing-debug!` and `reset-zone-debug!` to kondo's handler ban (`.clj-kondo/config.edn`), red-first.
- Test: `laser-show.events.menu-system-handlers-test/debug-toggles-return-effects-test`.

**Q8. `start!` stops a running app first** (fixes #18) · S · Low · **Tier** 0
- One `(stop!)` at the top of `start!` (`app.clj:223`), as `start-test!` has.
- Proved by reading. A test would need `start!`'s devices stubbed, which isn't worth it.

### Medium refactors

**M1. Show file: forced to disk, and failures that say why** (fixes #5, #9) · S-M · Low · **Tier** 2 (`state/persistent.clj`)
- Owner question first: "Must files made before this change still work?" ★ Yes: nothing written or read changes.
- Steps:
  1. `save-to-zip!` writes through a `FileOutputStream` and syncs it (`.getFD .sync`) before closing, as `rig-store/force-write!` does.
  2. `write-project!` syncs the folder after the move where the OS allows it.
  3. `read-project` and `write-project!` return `{:error reason}`. `:file/project-load-failed` and `:file/save-failed` show it.
- Pins that stay green: `laser-show.state.persistent-test/test-round-trip`, `rejected-save-preserves-existing-archive-test`, `checked-project-files-test`, `laser-show.state.migration-test`, `laser-show.routing.legacy-shows-test`.
- NEW tests:
  - `…/save-syncs-the-staged-zip-before-the-move-test`: a seam records the order sync → move.
  - `laser-show.events.menu-file-handlers-test/open-failure-says-why-test`
  - `…/save-failure-says-why-test`
- Durability itself is by construction.

**M2. Follow-ups run last** (fixes #6) · S · Low-Med · **Tier** 1
- `state-first` (`events/core.clj:974-988`) runs `:state`, then `:input/sync-learn`, then the event's other effects, then `:dispatch` and `:dispatch-n`.
- Today `:dispatch-n` is already appended last where it is added (`events/handlers/menu.clj:115-126`), so its order doesn't change.
- Tests:
  - `laser-show.events.core-test/follow-ups-run-after-the-events-own-effects-test`
  - `laser-show.events.rig-autosave-test/an-event-and-its-follow-up-leave-the-newest-rig-pending-test` (a stub handler via `with-redefs` of `handlers/handle-event`)
- Run the full unit and UI suites once: an effect order changes.

**M3. Errors a performer can see** (fixes #8) · S-M · Low · **Tier** 1
- A NEW outermost pipeline step catches a handler's throw: it logs with the event type and returns a status-bar notice ("Something went wrong with <label>; see the log").
- `guard-all` (`events/core.clj:1002-1015`) wraps each effect in the same catch, so the rest of the event's effects still run.
- Rate-limit: one notice per event type per notice lifetime.
- Tests: `laser-show.events.core-test/a-throwing-handler-shows-a-notice-test`, `…/a-throwing-effect-shows-a-notice-and-the-rest-run-test` (a2 as tests).

**M4. Calibration mode under the show lock** (fixes #3) · S · Low · **Tier** 2 (show lock)
- Owner question: ★ the lock refuses turning calibration mode on, as it refuses projector settings. Turning it off always goes through, so a laser left calibrating gets its show back without unlocking. The other options: it asks first while a cue plays, as Identify does; or nothing changes. Corner-pin and curve edits stay through, by Q-Z3-6's reasoning, unless you say otherwise.
- Files: `events/show_lock.clj` (a rule like the safety edits', by what the event would do, not by its type alone).
- Tests: `laser-show.events.show-lock-test/calibration-mode-is-refused-while-locked-test`, `…/calibration-mode-can-be-turned-off-while-locked-test`; `blocked-events-name-real-events-test` stays green.

**M5. A new laser's first light** (fixes #4) · S · Low · **Tier** 2 (safety)
- Owner question: ★ while streaming, Add Projector… adds the laser switched off, with a notice "Turn it on when its safety zone is set". The other options: Z1's question; or as today.
- Files: `events/handlers/projector.clj:345-390`.
- Import new lasers already follows the set-up rule (ZR § 8 item 11); this asks about the manual Add only.
- Test: `laser-show.events.projector-handlers-test/added-while-streaming-starts-off-test`.

**M6. Pads carry their input time** (fixes #12) · M · Low-Med · **Tier** 1
- The Perform pads and the zone map and pattern pads dispatch plain data from the FX thread: `{:event/type :vibe/pointer :role r :action :press :input-time now}`, plus `:shift?` for map pads. Handlers stop reading JavaFX objects.
- `input_mapper` drops its dead `:time`.
- Tests:
  - `laser-show.events.handlers.vibes-test/a-pad-press-keeps-its-input-time-test`
  - `laser-show.events.zone-maps-handlers-test/a-pad-press-keeps-its-input-time-test`
  - headless TestFX `laser-show.ui-test.perform-test/a-pad-press-carries-its-input-time-test`
- With reviewers 01 and 05; best before the recording plan's R1.

**M7. One scheduler for `:dispatch-later`** (fixes #14) · S · Low · **Tier** 1
- One daemon scheduled executor, as the gesture alarm's (`events/core.clj:293-308`).
- `schedule-later!` is replaceable by a fake in tests. An optional `:id` replaces a pending timer with the same id.
- Test: `laser-show.events.core-test/dispatch-later-runs-on-the-scheduler-test`; `dispatch-later-takes-a-vector-test` stays green.

**M8. Declare state truthfully** (fixes #15) · M · Low · **Tier** 1 for the unsaved keys
- Delete the dead unsaved keys and their writers (`[:playback :active-cell]` with reviewer 03; `[:triggers :definitions]`, `:trigger/fire` and `:trigger/tap-tempo` with reviewer 05).
- Declare `[:effects :selected-cell]`, `[:debug]` and `[:ui :projector-effect-ui-state]`.
- The four dead saved `[:config]` keys stay until a tier-2 decision.
- NEW `laser-show.state.domains-test/every-written-key-is-declared-test`: the history walk's states have no top- or second-level key outside the registry.

### Larger efforts

**L1. An event gate, before any plugin** (the rest of #2) · L · Med · **Tier** 2 (show lock and safety)
- `dispatch!` tags an event's origin.
- Reserved keys are stripped from what views and plugins send: `:source-trigger`, `:history/*`, `:fx/sync`, `:fresh-learn-id`, and `:review-id` on anything but `:ui/confirm`.
- `:dev/*` runs only in test or dev mode.
- Each handler ns publishes its routed types as data, so an unknown type is an error, not a silent `{}`.
- This is the plugins plan's prerequisite (it cites 02 M6). Build it when that plan is unparked. Q1–Q3 are the cheap part now.

**Not proposed:** moving project Save/Open off the event thread, or a separate live-input lane. Both stay deferred (2026-11-23). Save and Open are still inline (`events/core.clj:343-369`), and nothing new shows they hurt.

## 4. Suggested order of work and dependencies

Ranked as `next-plan` ranks: safety and data loss, correctness with evidence, UX, performance with evidence, polish.

1. **Q1 + Q2** (safety, tier 1, S): close the forged question and pin the trigger table. No dependencies.
2. **M1** (data loss, tier 2, S-M): the owner's one question, then the sync and the reasons.
3. **M4, M5** (safety and lock, tier 2, S each): two owner questions, each with a ★.
4. **M2** (latent rig-file loss, tier 1, S).
5. **Q3** (correctness, tier 0, S): the contract tests, then `:apply-preset`.
6. **M3** (UX, tier 1, S-M): visible errors.
7. **Q4** with the recording plan's Q1 (it owns `timeline.clj`'s docstring); **M6** before its R1.
8. **Q5** with reviewer 06 (logback.xml, the scorecard).
9. **M7, M8, Q6, Q7, Q8**: polish, in any order.
10. **L1** with the plugins plan.

**Dependencies on the other areas**
- **01 Views/UI:**
  - M6: the pads' handlers become fns that dispatch plain data on the FX thread.
  - Q1: `views/dialogs/confirm.clj` keeps writing only `:choice-value`.
  - M3: the notice text.
  - M4: the calibration toggle's refusal shows on the Projectors tab.
- **03 Animation:** M8's `[:playback :active-cell]` writers are in `animation/cue_timing.clj:351-367`.
- **04 Output:**
  - M5: a new laser's first light.
  - M2: `output-runtime/submit-sync!` keeps the last sync submitted.
  - M4: `multi_engine.clj:78` draws the test pattern while calibrating.
- **05 Input/triggers:**
  - Q2 and Q3: `action-event`'s table, `:apply-preset`, `:blackout`.
  - M8: `[:triggers :definitions]`, `:trigger/fire`.
  - M6: `input_mapper`'s `:time`.
- **06 Testing/build:**
  - Q5: `resources/logback.xml` and the scorecard's new metrics.
  - Q3: the routing contract test, which could replace `dev/event_audit.clj`.
  - M1's seam test.

**Collisions:** the recording plan (`performance-recording/plan`) owns F-2's docstring (Q4) and deletes two keys of M8. Its capture path inherits #12. No collision with `plans/2026-11-24-plugins/@5257d6b5` beyond L1, which it needs.

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| 1 | Handler-owned dialogs, so no generic event writes a safety question; pin the trigger table | 1, 2, 10 | 1 | S | yes (pure pipeline tests) | nothing |
| 2 | The show zip forced to disk before it replaces the old one, and Open/Save failures that say why | 5, 9 | 2 | S-M | yes (round trips stay green; durability by construction) | the owner's "old files still work?" (★ yes) |
| 3 | SHOW LOCK refuses turning calibration mode on; a laser added while streaming starts off | 3, 4 | 2 | S | yes | two owner decisions (★ each) |
| 4 | Pipeline hardening: follow-ups last, visible errors, one timer scheduler | 6, 8, 14 | 1 | M | yes | nothing |
| 5 | Contract tests: every event routed, every effect registered, one undo meta-key rule | 7, 11 | 0 | S | yes | the recording plan's Q1 for one docstring |
| 6 | On-screen pads stamp their input time on the FX thread | 12 | 1 | M | yes (headless TestFX) | 01, 05; before the recording plan's R1 |
| 7 | A quiet live path: no INFO per press, logback at INFO, scorecard press metrics | 13 | 0 | S | yes (scorecard) | 06 |
| 8 | Clean-up: dead state, dead handlers and helpers, Help's debug effects, `start!` stops first | 15, 16, 17, 18 | 0-1 | M | yes | 03, 05; the recording plan's Q1 deletes two keys |
| 9 | The event gate (origin, reserved keys, dev events only in dev or tests, routed-type registry) | 2 | 2 | L | yes | the plugins plan unparked |

## 5. Needs hardware or a display

None of these is among H1–H12, and none blocks a plan above.
- **#5:** only a power cut during a Save would show the durability gap. It isn't worth a manual check: the fix is the rig file's own pattern.
- **#12 (optional, P3):** a real touchscreen. The headless suite sends mouse events, not `TouchEvent`s, so it can't show tap versus hold on a Perform pad under touch.
