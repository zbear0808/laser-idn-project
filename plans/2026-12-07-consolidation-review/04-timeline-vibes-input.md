# 04 timeline / vibes / input: consolidation review

**Verified:** the larger findings were re-checked at 998732ea in verify-d.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Read at:** `998732ea` (worktree `consolidation-review/review`, HEAD `b55800ee`, which adds only the brief)
**Scope:** `src/laser_show/{timeline,vibes,input,triggers,djlink,rekordbox}/**` (12,291 lines, 58 files). Paths below are under `src/laser_show/` unless they start with `test/` or `plans/`.

**Method.** *Read* each file in the scope. *Ran*: `rg` for callers of every public var in the scope (the script is `/tmp/pubvars_04.sh`: a var's `ns/name` outside its own file in `src`/`dev` and in `test`), and `wc -l`. No tests ran: no finding here changes code yet.

## 1. Summary

The deslop pass (`plans/2026-12-07-repo-deslop/04-timeline-vibes.md`, `as-built-timeline.md`) already swept the `or` defaults, the small copies and the dead code that kondo misses. Plan 08 (`common.worker`) has since folded most of the three device owners' lifecycle together. What is left is bigger and structural:
- the **input router**: a pattern-subscription API, an event log and on/off switches that nothing in `src` uses;
- **`recording.clj`'s two folds of the same pass**: `pass-takes` for the write and the `sp-*` fold for the live overlay;
- **one-line state setters** in `midi.clj`, `osc.clj` and `link.clj` that exist only so a handler can call them;
- about ten small copies across `timeline/`, `vibes/` and `triggers/`: chase predicates, mark?, take numbering, the pulse-role triple, the locked-tempo read, the press predicate, the refusal checks.

**Total, rough:** about **420 src lines** and **~250 test lines**. About 60 src lines of that overlap plans 03 P3 and 08 §1.5, which are already planned; the counts below say which. Without the overlap and the L-sized fold merge (#2), about **270 src lines**.

## 2. Findings

Ranked by lines saved × confidence.

### 1. The input router keeps a whole subscription API that only its own tests use. Strong (deletion test)
**Est.** src −150 (about 58 of it is plan 03 P3's), test −120 · **Effort** S · **Risk** low

- **In `src`**, only these router fns have callers (`rg "router/" src dev`, *Ran*):
  - `dispatch!`: `devices.clj:87`, `:132`, `app.clj:253`, `views/key_triggers.clj:31`, `:55`, `:57`;
  - `register-global-handler!` and `unregister-handler!`: `events/handlers/input_mapper.clj:92`, `:98`;
  - `replace-learn-listener!` and `learn-listener-id`: `input/learn.clj:123`, `:136`.
- **No caller in `src` or `dev`** (`input/router.clj`):
  - the store pass-throughs `:16-36`;
  - the pattern-handler map: `:handlers`, `register-handler!` `:48-59`, and the pattern loop in `dispatch!` `:144-150`, with `input-events/matches?` (`input/events.clj:103-110`, used only by that loop);
  - `dispatch-many!` `:153-157`;
  - `enable!`/`disable!` `:159-167`, and `:enabled?` in `!router-state`;
  - the event log: `log-event!` `:102-112`, `enable-logging!`/`disable-logging!`, `get-event-log`, `clear-event-log!` (`:169-177`, `:189-197`), and the `:event-log :log-enabled :max-log-size` keys;
  - `enable-error-logging!`/`disable-error-logging!` (`:179-187`) and the `:log-errors` key;
  - the four `on-*` helpers `:199-229`;
  - `list-handlers` and `handler-count` `:231-243`.
- **Their test users:**
  - `router_test.clj`, 17 of its 20 deftests;
  - `store_test.clj:34` (`router-store-integration-test`);
  - `ui_test/keyboard_trigger_test.clj:38`, through `on-any!`: it becomes `register-global-handler!` with a `:source` check;
  - `events/handlers/input_test.clj:899`, through `list-handlers`: it can read `(:global-handlers @@#'router/!router-state)`, or keep a one-line `global-handler-ids`.
- **Overlap.**
  - Plan 03 P3 (`plans/2026-12-04-tech-debt/03-input-mapper.md:121-128`) already deletes the store pass-throughs, `dispatch-many!` and `on-*`.
  - The same plan *keeps* the event log, enable/disable and `list-handlers` (`:260`, "an API only tests use… stay"). This finding asks the owner to reverse that one line. P3's NEW rate-limited error log (§7.4) would then replace `:log-errors`, not live beside it.
- **After:** the router is one global-handler map plus the learn slot, about 75 lines.
- **Pinned by:** `router-test/handler-error-test`, `register-global-handler-test`, `unregister-handler-test`, `clear-handlers-test`; the learn-slot tests in `events.handlers.input-test`; `input-mapper-test`; UI `keyboard-trigger-test`. *Read*, *Ran* rg.

### 2. `recording.clj` folds a pass twice: `pass-takes` for the write, `sp-*` for the overlay. Worth exploring
**Est.** src −80 to −110, test −0 to −150 · **Effort** L · **Risk** medium (the editor's redraw path)

- **The write:** `pass-takes` (`timeline/recording.clj:1069-1170`) folds a pass's entries with inline `close-voice` and `close-press` (`:1095-1112`). The fold is a `case` over `:press :release :voice-start :voice-end :vibe-change :blackout :fx-on :fx-off` (`:1113-1146`). After it, a close-at-end tail (`:1148-1158`) and the carry out (`:1165-1169`).
- **The overlay:** the span fold is a second copy of that state machine: `sp-voice`, `sp-add`, `sp-close-voice`, `sp-close-press`, `sp-close-cell`, `sp-start`, `sp-step`'s same `case` (`:1372-1406`), `sp-carry` (`:1408-1413`), and `sp-cut`, the same close-at-end tail (`:1415-1429`).
- **They must agree.** `pass-takes`'s docstring says to change them together (`:1080-1082`), and `recording_spans_test.clj:286-289` (`spans-agree-with-pass-takes-test`, `spans-agree-up-to-the-fastest-tempo-test`, in a 697-line namespace) exists to hold them together.
- **The carry shape is written three times:** `carry-of` (`:1045-1046`), `sp-carry` (`:1408`) and `pass-takes`' `:carry` (`:1165`). Their key names differ: `:press` and `:open-press`.
- **Two shapes of the merge.** Either:
  - `pass-takes` runs `sp-fold` with spans that carry their payload (the voice's `:entry`, the press's `:src`/`:vibe`, the vibe change's `:to`/`:from`), then maps each closed span to its item (`voice-clip`, `press-item`, the blackout item, the FX items through `replay/fx-items`); or
  - one `fold-step` takes two small "emit" fns.
- **Differences to keep:** the overlay's look changes wait `span-lag` (`sp-commit-looks`, `:1348`). The write collects `:changes` for `replay/fx-items`. The FX spans are built by `sp-look-change` in one and by `replay/fx-items` in the other.
- **Needs evidence:** `draw-passes` runs on every editor redraw while a pass records. A payload on each span is an allocation change on that path, so quote the scorecard (`recording` probes) before and after.
- **Goes with:** survey-followups item 1 (`plans/2026-12-07-survey-followups.md:14`, splitting `recording.clj`). Do it as that split's first seam, not separately.
- **Pinned by:** `recording-test`, `recording-spans-test`, `recording-walk-test` and `recording-property-test` (default seeds, plus the integrator's 200-seed RECORD sweep), and UI `timeline-record-test`. *Read*.

### 3. One-line setters on the MIDI, OSC and Link status maps, kept only so a handler can call them. Strong (deletion test)
**Est.** src −55 in `input/` and −8 in `events/handlers/input.clj`; about 25 of the 55 are plan 08 §1.5's · test −45 · **Effort** S · **Risk** low

- **`input/midi.clj`:**
  - `enable` and `disable` (`:175-185`): each is `(assoc m :enabled? b)`;
  - `set-channel-filter` (`:167-173`);
  - with no caller: `connected-devices` (`:163-165`) and `initial-state` (`:187-197`). `state/domains.clj:559-571` has its own copy of the map.
- **`input/osc.clj`:**
  - `remove-address-mapping` (`:177-181`), `set-mappings` (`:183-187`, whose only caller is `load-default-mappings`), `load-default-mappings` (`:189-193`), `enable` and `disable` (`:195-205`);
  - test-only: `enabled?` (`:207-209`);
  - with no caller: `server-running?` (`:173-175`) and `initial-state` (`:211-219`).
- **`input/link.clj`:**
  - `enable-sync` and `disable-sync` (`:445-457`);
  - test-only: `carabiner-connected?`, `link-enabled?` and `sync-enabled?` (`:437-443`, `:459-462`), and `initial-state` (`:464-470`).
- **The handlers using them:** `events/handlers/input.clj:60-67`, `:125-129`, `:131-138`, `:184-194`, and `events/handlers/timing.clj:113`. Each becomes an `assoc-in`/`update-in` on `status/midi-path` or `status/osc-path`. The three let-bind-and-assoc handlers (`:125`, `:184`, `:190`) shrink from 4 lines to 2.
- **Overlap.**
  - Plan 08 decision 4 (§1.5, `08-device-sessions.md:87`) already deletes `connected-devices`, both `initial-state`s, `server-running?` and Link's three queries. The deslop pass did part of §1.5 (its other names are gone), so §1.5's list is now partly stale.
  - The setters themselves (`enable`/`disable` ×2, `set-channel-filter`, the three mapping fns, `enable-sync`/`disable-sync`) are new here.
  - `link/enable-link!`/`disable-link!` are 05 QW6's (plan 08 phase B); leave them there.
- **Pinned by:** `events.handlers.input-test`, `osc-test`, `link-test`, `timing-handlers-link-test`, `trigger-walk-test` (`:462-463` sends the channel filter), UI `settings-test/midi-channel-filter-commits-test`. *Read*, *Ran* rg.

### 4. The OSC default mappings: a 36-line literal for a pattern. Worth exploring
**Est.** src −22 · **Effort** S · **Risk** low

`input/osc.clj:16-54` spells out 8 `/faderN` entries, 4 `/1/faderN`, two XY entries, 16 `/grid/R/C` entries (note = 8 × (R−1) + (C−1)) and six transport triggers. Three `for`s and two small literals give the same map. It is live: Settings' "Load defaults" (`views/components/osc_settings.clj:159`) sends `:input/osc-load-default-mappings`. A test asserting `(= old-literal generated)` pins the change once; then drop it. Four tests read `osc/default-mappings` (`osc_test.clj`). It is a taste call: a literal table is easy to scan, so it needs the owner's yes. *Read*.

### 5. "Follows a chase source" is written twice, in `shows.clj` and in `playback.clj`. Strong
**Est.** src −9 · **Effort** S · **Risk** low

`timeline/shows.clj:111-118` (private `follows-mtc?`, `follows-djlink?`, `chased?`) copies `timeline/playback.clj:76-92` (`chases-mtc?`, `chases-djlink?`, `chases?`). `playback` requires `shows`, so `shows` can't call `playback`.
- **Home:** move the three public fns into `timeline/shows.clj`, where `playable-shows` is, and delete them from `playback.clj`.
- **Call sites:** 34 `playback/chases*?` sites (14 files: `animation/show_time.clj` 6, `events/handlers/shows.clj` 6, `recording.clj` 4, `timeline_editor.clj` 3, and others) become `shows/chases*?`. Every one of those files already requires `timeline.shows` or can (`show_time` requires `timeline.playback`, which requires `shows`).
- **Smaller option:** keep them in `playback` and move `playable-shows` there.
- **Pinned by:** `playback-test`, `shows-test`, `transport-walk-test`, `show-time-test`. *Read*, *Ran* rg.

### 6. A show's locked tempo is read the same way at nine sites, and "locked, else global" in three fallback chains. Strong (≥ 3 copies; few lines)
**Est.** src −6 · **Effort** S · **Risk** low

- **`(cue-timing/tempo (:timeline/tempo-bpm x))`** is written at:
  - in scope: `timeline/shows.clj:138-140` (private `locked-bpm`), `timeline/timecode.clj:112`, `timeline/recording.clj:378`, `timeline/playback.clj:29`;
  - in other areas, for 01 and 08: `subs.clj:2761`, `:2780`, `:2800`, `views/components/visual_editors/timeline_editor.clj:616`, `:716`, `views/components/visual_editors/timeline/inspector.clj:330`.
- **"Locked, else global"** is three chains: `playback/cue-bpm` (`:24-30`), `tc/show-seconds` (`timecode.clj:111-115`) and `shows/duration-s` (`shows.clj:316-325`).
- **A raw read:** `rekordbox/apply.clj:55` (`tempo-difference`) reads `:timeline/tempo-bpm` with no check at all. It is only a dialog comparison, so it stays as it is unless the owner wants bad values skipped there too.
- **Home:** public `model/locked-tempo [show]`, beside `model/clamp-tempo` (`model.clj:186`); every namespace above already requires `timeline.model`.
- **Pinned by:** `playback-test`, `shows-test`, `timecode-test`, `recording-test`, `subs-test`. *Read*, *Ran* rg.

### 7. The press predicate is written four times, and the release predicate beside it. Strong
**Est.** src −8 · **Effort** S · **Risk** low

- **The predicates:** "note-on or trigger" is `triggers/bindings.clj:47-51` (`pressed?`), `input/router.clj:123`, `input/learn.clj:58` and `events/handlers/input_mapper.clj:80`. "Note-off or trigger-release" is `bindings.clj:53-57` (`released?`), and `input_mapper.clj:72-75` is the two together. `input/` can't require `triggers/` cleanly: `bindings` requires `input.events`.
- **Home:** `input/events.clj` `press?` and `release?`, after the type predicates. Then `bindings/pressed?`/`released?` go, and `events/handlers/triggers.clj` (12 calls) calls `input-events/press?`.
- **Pinned by:** `input.events-test`, `triggers-test`, `input-mapper-test`, `trigger-walk-test`, `events.handlers.input-test` (learn). *Read*, *Ran* rg.

### 8. The pulse roles `[:hit :accent :flash]` are written seven times, and "is a pulse held" twice. Strong
**Est.** src −8 · **Effort** S · **Risk** low (per tick: `watchdog/due` and `rotation/may-advance?` allocate nothing today, so the shared check must not either)

- **The triple:** `timeline/recording.clj:91`, `timeline/replay.clj:33-34`, `vibes/watchdog.clj:42`, `vibes/engine.clj:155` and `:588`, and `animation/pulses.clj:32-33` (private `any-of`).
- **"Is a pulse held":** `vibes/rotation.clj:44-52` (`key-down?`) and `vibes/watchdog.clj:46-48` (`any-pulse-held?`).
- **Home:** public `pulses/pulse-roles` (`animation/pulses.clj`, area 03's file), and a `pulses/any-held? [pulses]` beside it, written with `or` over the three keys, not a `some`, so it doesn't allocate.
- **Pinned by:** `watchdog-test`, `rotation-test` (with `due-allocates-nothing-when-idle-test`), `engine-test`, `engine-fuzz-test`, `pulses-test`, `replay-test`. *Read*, *Ran* rg.

### 9. Record's and Capture's refusals check the same four things. Worth exploring
**Est.** src −8 · **Effort** S · **Risk** low

`refusal` (`timeline/recording.clj:382-392`) and `capture-refusal` (`:1630-1642`) both check: no show, no armed track, the tempo locked off the BPM (`format`, the same sentence but for the verb), and a zone pattern on. Only the first branch (session state) and Capture's chase branch differ. One `show-refusal [state show rts verb]` serves both. This is the decide half of survey-followups item 2's shape, so do it with that item. **Pinned by:** `recording-test` (the refusal texts) and `recording-count-in-test`. *Read*.

### 10. `capture` and `capture-always` append to the log the same way. Worth exploring
**Est.** src −6 · **Effort** S · **Risk** low

`timeline/recording.clj:331-341` and `:358-367` each do: `seq0` from `:next-seq`, `number-entries`, `update :log (fnil into [])`, `assoc :next-seq`, then their own `:live` key. One private `append-entries [after entries t live-path live]` serves both; `capture-always` also trims to the window. **Pinned by:** `recording-test`, `recording-walk-test`. *Read*.

### 11. Two families of clip readers: `model/clip-start`/`clip-length`, and `takes/start-of`/`end-of`. Worth exploring
**Est.** src −8 · **Effort** S · **Risk** low

- **Two families:**
  - `model/clip-start` and `clip-length` (`timeline/model.clj:191-199`) are keyword reads with a name.
  - Model and layout write `(double (clip-start x))` and `(double (clip-end x))` about 20 times (`model.clj:246`, `:269-270`, `:282`, `:394-395`, `:508-509`, `:707-708`, `:818-819`, `:879-880`, `:897-898`, `:906-907`, `:917-918`; `layout.clj:373-374`). That is exactly `takes/start-of` and `takes/end-of` (`takes.clj:38-48`), which model already requires.
- **The change:**
  - Replace those with `takes/start-of`/`end-of`, and delete `clip-start` and `clip-length`.
  - Their other callers, which are views (`inspector.clj:113`, `:122`, `:156`, `:165`; `gesture.clj:87`, `:123`; `draw.clj:159`; `timeline_editor.clj:137`, `:408`), read `:timeline/start` and `:timeline/duration`, as the deslop's batch 1 already does elsewhere.
  - `model/clip-end` stays: it is nil-safe for untimed nested children (`active-at?`, `timed-children-span`).
  - `playback.clj:64`'s `(or (model/clip-start clip) 0.0)` stays as a nil-safe read: per frame, and frame-service fixtures pass untimed cues (`as-built-timeline.md`, "Left").
- **Pinned by:** `model-test` (with `apply-op-output-is-normalized-test`), `layout-test`, `takes-test`, the takes walk, the gesture and inspector tests. *Read*.

### 12. `recording/take-plan` numbers a new take by hand; `takes/next-take-name` already does it. Strong
**Est.** src −5 · **Effort** S · **Risk** low

`timeline/recording.clj:1172-1174` (`take-number`) and `:1184-1185` rebuild `takes/next-take-name` (`takes.clj:244-253`): the highest "Take n" across the tracks' takes, plus one. Replace them with `(takes/next-take-name (mapcat #(:takes (by-id %)) track-ids) "Take")`; `model.clj` already calls it three times (`:1042`, `:1111`, `:1151`). **Pinned by:** `recording-test/pass-takes-two-tracks-test`, the recording walk (its take names). *Read*.

### 13. `mark?` is written twice, over a set nobody else reads. Strong
**Est.** src −4 · **Effort** S · **Risk** low

`timeline/layout.clj:352-355` (public, but no caller outside the file) and `timeline/model.clj:868-869` (private) are both `(contains? takes/mark-types (:type item))`. `takes/mark-types` (`takes.clj:30-33`) has no other reader. One public `takes/mark?` serves both, and `mark-types` can be folded into it. **Pinned by:** `model-test` (`clip-to`, `split-clip` with presses), `layout-test`. *Read*, *Ran* rg.

### 14. `triggers/janitor.clj` is a 6-line namespace with one fn and one caller. Strong (deletion test)
**Est.** src −4 (and one file) · **Effort** S · **Risk** low

`triggers/janitor.clj:4-6` `expired?` is called only from `vibes/watchdog.clj:63` and `:83`; the deslop deleted its other fns and its test namespace (`as-built-timeline.md`, D6). Make it a private fn in `watchdog.clj` and delete the namespace. **Pinned by:** `watchdog-test`. *Read*, *Ran* rg.

### 15. The two chase loops share their body. Worth exploring
**Est.** src −8 · **Effort** S · **Risk** low-medium (per tick: needs evidence)

`playback/apply-chase` (`timeline/playback.clj:164-187`) and `apply-djlink-chase` (`:216-239`) share the same `reduce-kv` with `inside?`, `chase-at` and `dissoc`; only the predicate and the beat differ. One private `chase-cues [chase cues follows? beat-of global-bpm now-ms]` serves both. This runs on the show clock's tick (`show-time/step`): a closure per call is a change of shape on the 60 Hz path, so quote the scorecard before and after. **Pinned by:** `playback-test`, `cdj-follow-test`, `show-time-test`, `transport-walk-test`. *Read*.

### 16. Dead public vars the deslop missed. Strong
**Est.** src −8 · **Effort** S · **Risk** none

- `recording/recording?` (`timeline/recording.clj:105-109`): no caller in `src`, `test` or `dev`.
- `replay/sources` (`timeline/replay.clj:38-40`): none.
- `learn-attempt/learning-target` (`input/learn_attempt.clj:29-35`): ten test files call it, and nothing in `src`. It is `(:target (binding-attempt state))` (`:37-45`), so keep it only if those tests should not change.

*Ran* rg.

### 17. Each of the three device owners still writes `run-request!`, `submit!`'s closed check and `open!`. Worth exploring
**Est.** src −20 · **Effort** S-M · **Risk** low (plan 08 owns these files)

- **Since plan 08, they share `common/worker.clj`.** Each owner still writes the same three wrappers around it:
  - `run-request!` (current?, then try, then log): `input/devices.clj:161-166`, `input/djlink.clj:487-493`, `input/link.clj:353-360`;
  - `submit!`'s "released: log, false" branch, then `worker/execute!` with a named daemon executor: `devices.clj:168-182`, `djlink.clj:495-519`, `link.clj:362-377`;
  - an identical `open!`: `devices.clj:184-189`, `djlink.clj:521-526`, `link.clj:379-384`.
- **The change:** a `worker/submit! [!runtime lock label make-executor f]` that logs and refuses when closed, and runs `f` only while current inside a Throwable catch with the label, would absorb all three; `open!` becomes `(worker/reopen! lock !runtime)` or `open!` taking the lock.
- **Overlap:** this is the rest of plan 08 phase A's "one helper" (`08-device-sessions.md:18`); check whether its phases A, B and D are still open before building, and fold this in there if they are.
- **Pinned by:** `devices-test`, `djlink-test`, `link-test`, the output-runtime walk (for `common.worker`). *Read*.

## 3. Proposed work

**Quick wins** (S each, low risk; one branch, one commit each):
1. **#16, the dead vars.** Files: `timeline/recording.clj`, `timeline/replay.clj`. Tests: `-n laser-show.timeline.recording-test`, `replay-test`, kondo.
2. **#14, janitor into watchdog.** Files: `triggers/janitor.clj` (deleted), `vibes/watchdog.clj`. Tests: `watchdog-test`.
3. **#13, `takes/mark?`.** Files: `timeline/takes.clj`, `model.clj`, `layout.clj`. Tests: `model-test`, `layout-test`.
4. **#12, `next-take-name` in `take-plan`.** Files: `timeline/recording.clj`. Tests: `recording-test`, `recording-walk-test`.
5. **#5, the chase predicates in `shows`.** Files: `timeline/shows.clj`, `playback.clj`, plus 34 call sites (mechanical; `clj -M:kondo` catches a miss). Tests: `playback-test`, `shows-test`, `show-time-test`, `transport-walk-test`.
6. **#7, `input-events/press?` and `release?`.** Files: `input/events.clj`, `router.clj`, `learn.clj`, `triggers/bindings.clj`, and `events/handlers/{triggers,input_mapper}.clj` (area 02's files). Tests: `triggers-test`, `input-mapper-test`, `trigger-walk-test`.
7. **#8, `pulses/pulse-roles` and `any-held?`.** Files: `animation/pulses.clj` (area 03's), `vibes/{watchdog,rotation,engine}.clj`, `timeline/{recording,replay}.clj`. Tests: `rotation-test` (allocation), `watchdog-test`, `engine-fuzz-test`.
8. **#6, `model/locked-tempo`.** Files: the scope's 4 sites now; the 6 view and subs sites go to area 01 or 08. Tests: `playback-test`, `shows-test`, `timecode-test`.

**Medium:**
1. **#1, the router to globals plus the learn slot** (S-M). It needs the owner's yes to reverse plan 03's `:260` line. Best built as plan 03 P3 itself, widened: `input/router.clj`, `input/events.clj` (`matches?`), `router_test`, `store_test`, `keyboard_trigger_test`, `input_test:899`. Tests: `router-test`, `input-mapper-test`, `events.handlers.input-test`, UI `keyboard-trigger-test`.
2. **#3, the status setters.** Do it with plan 08 phase A (for `midi.clj` and `osc.clj`) and phase B (for `link.clj`), or as one S commit if those phases are parked. Files: `input/{midi,osc,link}.clj`, `events/handlers/{input,timing}.clj`. Tests: `events.handlers.input-test`, `osc-test`, `link-test`, `timing-handlers-link-test`, UI `settings-test`.
3. **#9 and #10, recording's refusal and log append.** Do them with survey-followups item 2.
4. **#11, the clip readers.** Files: `timeline/model.clj`, `layout.clj`, and four view files (area 01's). Tests: `model-test`, `layout-test`, the takes walk, the gesture and inspector tests.
5. **#4, the OSC table** (owner taste). **#15, the chase loop** (with a scorecard).
6. **#17, `worker/submit!`** (inside plan 08).

**Larger:**
1. **#2, one pass fold for the write and the overlay.** Do it as the first seam of survey-followups item 1's `recording.clj` split. Steps:
   - pin `pass-takes`' output for the recording walk's default seeds;
   - give `sp-step`'s spans their payload;
   - build `pass-takes` as `sp-fold`, then `sp-cut`, then materialize;
   - delete the inline fold;
   - quote the scorecard for `draw-passes`;
   - shrink `recording-spans-test` to what is left to compare.

## 4. Order and dependencies

- **02 (events/state):** #3 and #7 edit `events/handlers/input.clj`, `timing.clj`, `triggers.clj` and `input_mapper.clj`. #1 overlaps plan 03 P3, which also moves `input_mapper` to `input/mapper.clj`. Land #1 and #7 before or with plan 03, and #3's handler half with whichever lane owns `handlers/input.clj`.
- **03 (animation/routing):** #8 adds `pulses/pulse-roles` and `any-held?` to `animation/pulses.clj`; #15 touches what `show-time/step` calls.
- **01 (views):** #5 (3 sites in `timeline_editor.clj`), #6 (5 view and subs sites), #11 (the inspector, gesture, draw and editor reads).
- **05 (output/tooling):** #17 changes `common/worker.clj` if it is built outside plan 08.
- **06/07 (tests):** #1 deletes most of `router_test.clj`; #2 may shrink `recording_spans_test.clj`.
- **08 (cross-cutting):**
  - `animation/time.clj:13-20` `bpm->ms-per-beat` and `ms->beats` have **no caller in `src`** (`rg`, 0), while about 37 sites write `(/ 60000.0 bpm)` or `(/ bpm 60000.0)` by hand: in scope, `playback.clj:66`, `:157`, `:202`, `replay.clj:273`, `:318`, `recording.clj:414`, `:554`, `:640`, `:649`, `:965`, `rotation.clj:89`, `tap_tempo.clj:41`, `xml.clj:93`; 25 more outside. A shared helper saves no lines (each site is one expression), so: delete the two unused fns, or adopt them, but don't count it as a size win.
  - `subs/midi-channel-filter` (`subs.clj:1862-1866`) has no caller.
- **Inside this area:** #12 and #9/#10 touch `recording.clj`; land them before #2, or inside it.

## 5. Rejected

- **`rekordbox/` playlist tree builders** (`pdb.clj:118-128`, `onelibrary.clj:185-206`, `xml.clj:190-205`). Their inputs differ (crate-digger rows, SQL rows with cycle guards, XML nodes), and a shared node constructor saves about 3 lines each, for a new helper.
- **`anlz-paths` in `pdb.clj:66-70` and `onelibrary.clj:87-91`.** They differ in what they accept (OneLibrary strips `.DAT`, `.EXT` or `.2EX`); merging saves 4 lines and changes the `.pdb` path's behaviour on a non-`.DAT` name.
- **`input/mtc.clj:15-17` `rate-codes`, the same vector as `tc/frame-rates`.** It is the MTC rate-code table (the index is the spec's code), so it stays: a coincidence of order, not a copy.
- **`recording/ruler-label` (`:440-444`) against `layout/bar-beat-label` (`layout.clj:263-267`).** They round differently (floor + 1e-9 against round), so they aren't equal off integer beats; 4 lines saved.
- **`djlink`'s public seam fns** (`start-device-finder!` and the others, `input/djlink.clj:177-261`), which have test callers only. They are the beat-link seam that plan 08 phase D's golden pins and tests redefine; they stay public.
- **`input/learn.clj` `deliver-capture!` and `wait-for-capture`** (test-only). They are the gate's seams for the learn tests; one line each.
- **`djlink_sim.clj`'s dev-only API** (`load-track!`, `set-reverse!`, `remove-deck!`). It is the REPL simulator `dev/user.clj` documents; it is small and has tests.
- **`triggers/matcher.clj` and `bindings/definition-action`** (`[:triggers :definitions]`, written by nothing). This is 05 QW5 (improvement-review item 3.10; `03-input-mapper.md:256`) and is still open, not stale.
- **The gamepad loop, MIDI/OSC/Link log throwables, the `Thread/sleep` exemptions.** Plan 08 phase C and §1.4; not repeated.
- **`boundary`'s jump step written twice** (`recording.clj:709-725`). Survey-followups item 2.
- **`model.clj` and `recording.clj` past 1,000 lines.** Survey-followups item 1; #2 names the first seam.
- **Making the test-only public fns in `model.clj` private** (`move-loop`, `trim-loop-start`, `with-partners`, `backed?` …). That saves nothing; the deslop's D7 already chose not to.
- **`shows/invariant-violations`.** It is a test oracle (deslop, "Left").
- **`vibes/`'s library, engine, refs and reactions.** Read whole: no copy beyond #8 and #14. `refs.clj`'s move/remove pairs differ in what they do to the runtime.
- **`input/store.clj`.** Small, and the per-tick fader read; it stays as plan 03 says.
