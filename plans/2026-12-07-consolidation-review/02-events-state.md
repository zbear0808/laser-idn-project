# 02 events/state: consolidation review

**Verified:** the larger findings were re-checked at 998732ea in verify-b.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Read at:** `998732ea` (branch `consolidation-review/review`)
**Scope:** `src/laser_show/events/**`, `src/laser_show/state/**`, `src/laser_show/subs.clj`, `src/laser_show/app.clj`, `src/laser_show/common/**` (18,692 lines).
**Method:** *Read* the handler, state and subs namespaces, and *Ran* greps plus two throwaway scripts (`/tmp/dead.py`, `/tmp/deadsubs.py`). They list each public var with no caller outside its own file, and each `defstate` key that nothing reads. No test runs were needed: no claim here depends on a test's outcome.

## 1. Summary

The deslop pass left this area with little dead code. What's left to delete is mostly layering and parallel copies:
- a pure-helper namespace that only one wrapper namespace calls (`effect_params.clj` behind `chain/params.clj`);
- four keyframe setters that are the same `assoc`;
- the non-strict half of the zip reader, which only tests use;
- about 20 one-line extractors that only `subs.clj` reads;
- the pattern-pad and zone-map-pad handler families, copied side by side, with their "bindings" readers copied again in `subs.clj`;
- five copies of "who uses this ref";
- eight subscriptions nothing reads (the rest of tech-debt 11 P2);
- a handful of `defstate` keys nothing reads.

The `Parameters:`/`Returns:` docstring blocks that the deslop's anim lane swept are still here in the events handlers: about 100 lines. **Total: about 560 src lines and 40 test lines**, nearly all at low risk. None of it touches the safety stage, an oracle or the 60 Hz path.

## 2. Findings (ranked by lines × confidence)

### F1. `Parameters:` blocks that only list arg names (deslop cat 2, never swept in events): **Strong**, ~100 src, S, risk nil
- Sites: `events/handlers/keyframe.clj` (26 `Parameters:`/`Returns:` lines, about 13 blocks, e.g. `:106-121`, `:140-152`, `:155-166`, `:317-332`, `:348-362`, `:426-436`), `events/handlers/effect_params.clj` (14; goes with F2), `events/handlers/chain/params.clj:75-87`, `:95-106`, `state/serialization.clj:16-24`, `:31-46`, `:168-193`, `state/core.clj` (6).
- The rule is the one the anim lane applied (`plans/2026-12-07-repo-deslop/as-built-anim.md:16`): drop a block that only lists names, and keep a line that gives a unit or a range. The events lane didn't take this rule (`03-events-state-input.md` § 3 cat 2 lists only the one-liners). So this is a gap in that plan's coverage, not a new rule.
- Pinned by `laser-show.comments-test` and kondo. *Read*, *Ran* `rg -c "Parameters:|Returns:"`.

### F2. `effect_params.clj` is a second layer under `chain/params.clj`: **Strong** (passes the deletion test), ~100 src, S, low
- `events/handlers/effect_params.clj` (152 lines) has one requirer, `chain/params.clj:15`. `chain/params.clj:17-63` is seven 3-line wrappers (`handle-add-curve-point` … `handle-reset-params`). Each turns `(state config event)` into `(state params-path …positional)` and calls the `effect-params/` fn of the same name. Then `chain/core.clj:16-66` is a `case` with 13 arms of `{:state (params/x state config event)}`.
- Proposal:
  1. Move the seven bodies into `chain/params.clj` with the `(state config event)` signature, and delete `effect_params.clj`.
  2. Make `chain/core`'s dispatch a map `{:chain/add-curve-point params/add-curve-point …}` plus the two odd arms (`:chain/set-items`, `:chain/set-clamp-after`'s `:history/description`, `:chain/set-ui-mode`).
  3. While there: `update-curve-point` and `remove-curve-point` (`effect_params.clj:35-83`) repeat the same `param-key / curve-path / current-points / is-corner?` `let`, and `handle-update-param` and `handle-update-param-from-text` (`chain/params.clj:75-112`) repeat the same 3-line `items-vec` `assoc-in`.
- Tests pin it through `chain/handle`, so none needs to change: `laser-show.events.cue-chain-handlers-test` (`:63-259`, curve and spatial), `laser-show.events.chain-params-handlers-test`, UI `color-picker-test`. *Read*, *Ran* rg for every requirer.

### F3. The zip reader's non-strict path and `deserialize`'s options are test-only: **Strong**, ~55 src / ~0 test, S, low
- `state/serialization.clj:168-221` `load-from-zip`: its only src caller passes `:strict? true` (`persistent.clj:433`). The `ZipInputStream` branch (`:202-221`), `:if-not-found` and `:on-error` are read only by 12 test calls (`persistent_test.clj:120-730`, `menu_file_handlers_test.clj:144-556`, `modulator_handlers_test.clj:367`, `:413`), which read zips that `write-project!` made.
- `deserialize` (`:31-59`): its only src caller is `clipboard.clj:119` with `:silent? true`, inside its own `try`. `:on-error` and `:default` have no caller.
- `save-to-zip!`'s `ensure-parent-dirs!` (`:61-65`, `:79`) repeats what its one caller does first (`persistent.clj:469` `Files/createDirectories`).
- Proposal: `load-from-zip` becomes the strict reader. The tests call it the same way: `load-strict` with nil `:filenames` reads every member. `deserialize` becomes `(edn/read-string {:eof ::eof} s)`. Delete `ensure-parent-dirs!`.
- Tests: `laser-show.state.serialization-test`, `persistent-test`, `menu-file-handlers-test`, `modulator-handlers-test`. *Read*, *Ran* rg.

### F4. Four keyframe setters are one `assoc`: **Strong** (4 copies), ~45 src, S, low
- `keyframe.clj:140-153` `handle-update-setting`, `:369-388` `handle-set-driver`, `:390-406` `handle-set-edge-behavior` and `:408-424` `handle-set-normalize` are each `(update-keyframe-modulator state config effect-path assoc K v)` under a docstring of about 15 lines.
- Proposal: one private `set-setting`, with a map from event type to key (`{:keyframe/set-driver :driver, :keyframe/set-edge-behavior :edge-behavior, :keyframe/set-normalize :normalize?}`) at the dispatch (`:454-457`, `:507-514`). The event types and their payloads stay as they are.
- Tests: `keyframe-handlers-test/handle-update-setting-test` (`:98`, which calls the public fn: point it at `handle`), `projector-handlers-test:1473`, `:1483`. *Read*.

### F5. One-line extractors that only `subs.clj` reads: **Strong** (deletion test), ~50 src, S, low
- `state/extractors.clj`:
  - pass-throughs read only as `fx/sub-val context ex/x` in subs: `window-config :75`, `preview-config :78`, `beat-index :92`, `playing? :101` (subs 3×, inside the subs' own fns), `grid-size :118`, `active-tab :124`, `clipboard :127`, `dialogs :130`, `streaming-data :145`, `link-bpm :166`, `project-file :172`, `project-dirty? :175`;
  - their internal helpers `config :72`, `timing :81`, `grid :115`, `ui :121`, `backend :142`;
  - `projectors-items :139` (a pass-through of `projectors`, one caller: `backend/multi_engine.clj:253`);
  - `link-connected? :151-157` (no caller at all).
- Subs already reads most paths as `(fx/sub-val context get-in [...])` (~120 sites), so each call site keeps its line count and the getters go.
- Keep `bpm`, `active-cues`, `resync-rate`, `link-data`, `link-sync-enabled?` and `project`: backend and pure code read them.
- The namespace docstring's "single source of truth" claim goes with the getters. The `multi_engine.clj:253` edit belongs to area 05.
- Tests: `laser-show.subs-test`, `laser-show.state.extractors-test`. *Ran* a per-extractor caller count.

### F6. Eight dead subscriptions (the rest of tech-debt 11 P2): **Strong**, ~40 src / ~25 test, S, nil
- `subs.clj:106` `project-file`, `:145` `preview-config`, `:920` `enabled-projector-services`, `:1189` `zone-group-usage`, `:1850` `midi-enabled?`, `:1862` `midi-channel-filter`, `:1886` `osc-port`, `:2634` `show-list-rows`. No reader in `src/` or `dev/`.
- Only tests read three of them: `subs_test.clj:1038-1050`, `:1755` (`zone-group-usage`), `:2652` and `:2837-2853`. Delete those test cases too.
- Tech-debt 11 § 1.2 listed 23; 15 are gone. That plan's P2 is **stale**: its list and line numbers need these eight. *Ran* `/tmp/deadsubs.py`.

### F7. The pattern pads and the zone-map pads are copied handler families, with their binding readers copied again in subs: **Worth exploring**, ~35 src, M, low
- The handlers:

  | Handler | `zone_patterns.clj` | `zone_maps.clj` |
  |---|---|---|
  | `handle-pointer` | `:59-66` | `:211-217` |
  | `handle-press` | `:68-72` | `:223-227` |
  | `handle-schedule` | `:74-80` | `:229-235` |
  | `handle-set-pad-bar` | `:88-94` | `:241-247` |
  | `handle-clear-control` | `:102-105` | `:249-253` |

  Each pair differs only in its key (`:pad` or `:map`), its config root (`[:config :pattern-pads]` or `[:config :zone-map-pads]`), its valid-id check and its schedule fn. The shift-click read `(boolean (and (instance? MouseEvent event) (.isShiftDown …)))` is at `:65` and `:215`.
- Subs builds "the trigger-map keys whose action matches, sorted by `pr-str`" four times: `map-pad-bindings :1347-1353`, `pattern-pad-bindings :1583-1594`, `vibe-role-bindings :2123-2129` and `vibe-fader-bindings :2531-2538` (on the macro-map).
- The same predicates are written twice, once in a handler and once in a sub:
  - pattern pad: `zone_patterns.clj:96-100` `pad-binding?` and the body at `subs.clj:1588-1591`;
  - zone-map pad: `zone_maps.clj:163-166` (`map-keys`), `:252` and the body at `subs.clj:1350`;
  - vibe role: `library/binds-role?` is already shared (`vibes.clj:91`, `subs.clj:2127`).
- Proposal:
  1. One predicate per control kind beside its domain fns: `zone-patterns/pad-binding?` and `zone-maps/binds-map?` (area 03's files). Each handler and sub calls it.
  2. A `keys-where` helper in `common/util.clj` (`(->> m (keep …) (sort-by pr-str) vec)`) for the four subs.
  3. Optionally, one private `pad-handlers` map in a shared handler ns for pointer, press, schedule and set-pad-bar, parameterised by `{:id-key :config-key :valid? :schedule :ns}`. That last step is the M part. Do it only if it reads better than the two 40-line blocks.
- Tests: `laser-show.events.zone-patterns-handlers-test`, `zone-maps-handlers-test`, `subs-test` (pads), UI `zone-patterns-test`, `zones-test`. *Read*.

### F8. "Who uses this ref" five times, and the laser-remove confirm twice: **Strong** (5 copies), ~30 src, S, low
- The `cues-using`/`effect-cells-using`/`shows-using` triple over `[:chains …]` is at:
  - `zone_groups.clj:207-209` and `:246-248`;
  - `projector.clj:442-444` and `:476-478`;
  - `rig.clj:242-244`;
  - and in subs, `subs.clj:1198`.
- `projector.clj:437-456` (`handle-projectors-request-remove`) and `rig.clj:237-258` (`handle-request-forget`) are the same confirm: the pin, the pinned text, `:details`, and `:choice` with `:all`. They differ only in title, message, label and confirm event. `:rig/forget-projector` itself only re-dispatches `:projectors/remove` (`rig.clj:259-266`).
- Proposal:
  1. `refs/users state ref` returns `{:cues :cells :shows}` (area 03 owns `routing/refs.clj`; or a private fn in `zone_groups.clj`, which `projector` and `rig` already require).
  2. One `laser-remove-confirm state projector-id {:title :message :label :event}` in `projector.clj`, called by both.
- Tests: `projector-handlers-test`, `rig-handlers-test`, `zone-groups-handlers-test`, UI `setup-dialogs`. *Read*.

### F9. `list.clj` finds a list's items three ways, and the ordered ids three more: **Worth exploring**, ~15 to 60 src, S to M, low
- `events/handlers/list.clj:22-30` `resolve-items` tries `:items-path`, then `:on-change-params`, then `:component-id` (through `ex/chain-items`). `:32-44` `resolve-ordered-ids` repeats the same three branches, each through `collect-all-ids`, and then falls back to `(chains/collect-all-ids (resolve-items …))`, which is the same answer. So `resolve-ordered-ids` can be that last line alone: about 12 lines.
- If every list event that needs items carries `:items-path`, the two fallbacks go too. `views/components/list.clj:87-180` sends it with each item operation. The handler dispatches without it (`cue_chain.clj:68`, `:84`; `effects.clj:121`) are `:mode :single` selects, which never read items. Then `ex/resolve-items-path`, `chain-items` and `chain-ordered-ids` (`extractors.clj:20-70`, about 50 lines, read only by `list.clj`) go with them.
- Check with `laser-show.events.list-handlers-test`, which may build events with `:component-id` only, and UI `cue-chain-list-test`. *Read*.

### F10. `defstate` keys that nothing reads: **Strong**, ~20 src, S, nil
- The keys:
  - `domains.clj:39-46` `:timing` `:beat-position`, `:bar-position`, `:last-beat-time`, `:beats-elapsed`;
  - `:174` `:ui :selected-preset`;
  - `:580-582` `:backend :logging` and `default-log-path :30`;
  - `:575-577` `:backend :input :router` (the router keeps its own atoms);
  - `:564-565` `:midi :note-mappings`/`:cc-mappings`.
- None is saved: `:timing` saves only `:bpm` (`persistent.clj:71`), and `:ui` and `:backend` aren't saved. So no migration is needed.
- Tests: `persistent-test`, `open-sweep-test`. *Ran* a key scan, then rg for each keyword and symbol.

### F11. Atomic EDN writes, three ways: **Worth exploring**, ~20 src, S, low (one owner decision)
- `recent_file.clj:71-89` and `rig_store.clj:143-163` both make the folder, `force-write!` a temp file, `move-into-place!`, and on failure delete the temp file. `persistent.clj:438-445` (`staging-file`, `publish-project!`) does its own move with `ATOMIC_MOVE` only, **without** `move-into-place!`'s replacing fallback. So on a file system with no atomic move, a Save fails while the rig and recent files still write.
- `binding [*print-length* nil *print-level* nil *print-meta* false]` is at `rig_store.clj:156` and `persistent.clj:472`, but not at `recent_file.clj:83`.
- Proposal: put the `binding` inside `ser/serialize`, its one home. Have `rig_store` export one `write-edn-atomically! path text` that `recent_file` uses.
- Owner decision: does a Save fall back to a replacing move as the rig file does (`publish-project!` → `move-into-place!`)? Today a show can't be saved where the rig file can.
- Tests: `rig-store-test`, `recent-file-test`, `persistent-test`, `menu-file-handlers-test`. *Read*.

### F12. The chase stop/follow toggle, twice: **Worth exploring**, ~15 src, S, low
- `grid.clj:39-51` (`stop-chase`, `chase-stopped?`, `follow-again`) and `shows.clj:45-57` are the same three fns, differing only in how the cue is found. Their toggles (`grid.clj:62-66`, `shows.clj:128-133`) are the same `cond`, except the show's extra `(playback/chases? show) state` arm and its pulse. `[:playback :chase-stopped]` is dissoc'd by hand at `shows.clj:399` and `timing.clj:196` too.
- Home: `timeline/playback.clj` (area 04), beside `chases?`.
- Tests: `grid-handlers-test`, `shows-handlers-test`, `transport-walk-test` (default seed). *Read*.

### F13. `pop-undo` and `pop-redo` mirror each other: **Worth exploring**, ~15 src, S, low
- `state/history.clj:579-596` and `:598-617` are one fn with the stacks swapped, plus `cap-stack` on the undo side. Make one private `pop-onto from-key to-key max-depth`.
- `subs.clj:112-128` (`can-undo?`, `can-redo?`, `undo-label`, `redo-label`) re-derives `history.clj:467-483`. That one is Speculative: the subs read the stacks by path on purpose, so leave them.
- Tests: `history-test`, `history-handlers-test`, `history-walk-test` (default seed). *Read*.

### F14. Small copies, best done as one batch: **Worth exploring**, ~25 src, S, low
- `chosen-target` (`{:target}` else `(:id fx/event)`, `:inherit` → nil, `normalize-target`) is at `cue_chain.clj:133-137` and `zone_maps.clj:23-27`, inline at `grid.clj:142-143`, and in part at `timeline.clj:347`. Home: `routing/targets.clj` (area 03), or `events/helpers.clj`.
- Set a name, nil when blank, and close `:editing-name?`: `cue_chain.clj:158-163`, `effects.clj:100-105`, `timeline.clj:338-342`.
- `event-show`: `recording.clj:46-48` is `timeline.clj:66-68` exactly. The deslop's batch 6 left it (`as-built-events.md`).
- Cell move and clear: `grid.clj:83-104` and `:125-132` against `effects.clj:42-47` and `:63-73` share the dissoc, `refs/move-trigger-targets`/`remove-trigger-targets` and `refs/move-*`/`remove-*`. The grid adds the playback keys. A `(move-cell state chains-key action-type move-refs from to)` saves about 8 lines.
- Tests: the `*-handlers-test` for each file touched. *Read*.

### F15. `app.clj`'s three identical try blocks: **Speculative**, ~6 src, S, nil
- `release-devices!` (`app.clj:266-279`) runs `(try (x/release! 1000) (catch Exception e (log/warn …)))` three times. A `doseq` over `[[devices/release! "the MIDI inputs and the OSC server"] …]` does the same.
- `start!` (`:225-239`) and `start-test!` (`:381-394`) share the open-services, `create-app`, `set-dispatch-fn!` and `guard-writes!` steps. They differ in hooks, the strict flag and the exit fn, so a shared fn saves only a few lines. *Read*.

## 3. Proposed work

**Quick wins (S, one commit each; focused tests only)**
1. F6: the dead subs, and their tests in `subs_test`. Update tech-debt 11 § 1.2 and P2 to say they're done.
2. F10: the dead `defstate` keys.
3. F4: the keyframe setters.
4. F3: the serialization options.
5. F1: the `Parameters:` blocks in `keyframe.clj`, `chain/params.clj`, `serialization.clj` and `state/core.clj`. Run `laser-show.comments-test`.
6. F5: the extractor pass-throughs, with subs' 12 call sites. The `multi_engine.clj:253` line is one edit in area 05's file.

**Medium**
7. F2: merge `effect_params` into `chain/params`, and turn `chain/core`'s `case` into a table. Tests: `cue-chain-handlers-test`, `chain-params-handlers-test`, `keyframe-handlers-test`.
8. F8: `refs/users` and `laser-remove-confirm`. This needs area 03's yes for `routing/refs.clj`, or keep the helper in `zone_groups.clj`.
9. F7 steps 1 and 2: the shared predicates and `u/keys-where`. Step 3, the pad handler table, only if it reads better.
10. F9: first the `resolve-ordered-ids` collapse, then the fallbacks once `list-handlers-test` shows every event carries `:items-path`.
11. F12, F13 and F14 as one batch, "parallel copies in handlers".

**Larger**
12. F11: one atomic EDN writer, after the owner's answer on the project-save fallback.

## 4. Order and dependencies

- **03 animation/routing:** F7 step 1 (`zone-patterns/pad-binding?`, `zone-maps/binds-map?`), F8 (`refs/users`) and F14 (`targets/chosen`) add a fn to routing files. Land them with 03's lane, or keep them private in the handler ns.
- **04 timeline/vibes/input:** F12's home is `timeline/playback.clj`.
  - Cross-area copy: `input/midi.clj:187-197` `initial-state` and `input/osc.clj:211-218` `initial-state` have no caller and copy `domains.clj:557-571`. `input/link.clj:464` `initial-state` is test-only. For 04 and 08.
- **05 output/tooling:** F5 changes `backend/multi_engine.clj:253` (`ex/projectors-items` → `ex/projectors`, or `(:projectors state)`).
- **01 views:** `views/components/list.clj:87-180` repeats the address destructuring (`{:keys [component-id items-path on-change-event on-change-params]} address` → `dispatch! {…}`) nine times. For 01 and 08. F9's fallback removal depends on that file always sending `:items-path`.
- **06/07 tests:** F3 and F6 delete or retarget tests in `serialization_test`, `subs_test` and `keyframe_handlers_test`.
- **Plans:**
  - tech-debt 11 P2 is stale (F6);
  - tech-debt 04 owns moving effects out of `events/core.clj`, including `def effects`' 70-line docstring, so nothing here touches it;
  - tech-debt 10 owns `history.clj`'s `event-descriptions` table and `show_lock.clj`'s `blocked-events`.

## 5. Rejected (kept, with the reason)

- **`events/handlers.clj`'s domain `case`** (`:46-93`): a map would be the same length, and `case` on strings is clear.
- **`events/core.clj`'s effect registry, one effect per caller:** each is a device or thread boundary, so one caller is the norm. `:multi-engine/start` and `:multi-engine/refresh` sharing `effect-output-sync` (`core.clj:917`, `:919`) is two names for one effect: merging them saves 1 line. Left to tech-debt 04.
- **`:output/write-status`, which writes state outside `:state`** (`connection.clj:24-26`, `core.clj:662`): the output runtime's 4 Hz status skips the history, dirty and lost-update middlewares. Don't route it through `:state` without evidence (it's on the output path).
- **The subs' repeated `(fx/sub-val context get-in [:config :input :trigger-map])`** (6×) and the other repeated paths: each is the same cache entry, and coarser or shared subs are out of scope (brief).
- **`subs.clj`'s cue/show pairs** (`cue-zone-refs`/`show-zone-refs` `:1282-1292`, `cue-draw-refs`/`show-draw-refs` `:1399-1408`, `cue-has-zone-patterns?`/`show-has-zone-patterns?` `:1549-1555`): they are one subscription per item on purpose (N9, tech-debt 11 W10). Merging bodies saves about 4 lines each and blurs the per-item cache keys.
- **`dialog-open?`/`dialog-data` reading all of `ex/dialogs`** (`subs.clj:717`, `:726`): a breadth question, so it's tech-debt 11's.
- **`u/fmod` and `u/mod-double`** (`common/util.clj:7-23`): both are deliberate, documented as different in rounding, and used on the 60 Hz path.
- **`h/finite-number?`** (`events/helpers.clj:34-37`, a pass-through of `(some? (cue-timing/finite v))`, 7 callers): it names a predicate the handlers read well. Saves 0 net.
- **The projector field setters' `not=` guards** (`projector.clj:363-410`): they keep an unchanged value from producing a new state map, which history and dirty compare by identity first (`state/history.clj:94`). A shared `edit-projector` helper saves about 6 lines and risks that.
- **`state/domains.clj`'s `defstate` macro and `state/core.clj`'s registry:** one macro with 27 users, which is fine.
- **`events/show_lock.clj` `blocked-events` and `history.clj` `event-descriptions`:** tech-debt 10.
- **`safety_guard.clj`:** the safety stage, report only. Nothing found here beyond the deslop's S1.
- **`common/worker.clj` and `common/timing.clj`:** small, each fn has several callers, nothing copied.
