# Performance recording, PR-R: Record

**Status:** Proposed (2026-12-02)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/T1 (`model/add-take`, `takes/reusable-take`, `:timeline/offset`, the "what plays" filter, take lanes that don't play), performance-recording/Q1 (`model/quantize-items` with `:pass`, the `:quantize` op)   **Supersedes:** none   **Related findings:** r08 #15 "record and re-time loops", r07 #9 and #10 (`plans/2026-11-21-live-performance-ux/research/`), design G's KEEP (`plans/2026-11-21-live-performance-ux/designs/G-light-drum.md:15`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md`, "01" `01-quantize.md` (PR-Q), "03" `03-takes-and-comping.md` (PR-T) and "04" `04-replay-and-automation.md` (PR-P), all in this folder. Ids in the examples are short names, as in 00. The capture path's detail is in `02a-capture-path.md` (02a).

## Start here

**This plan is tier 2:** it adds saved keys to shows and a saved trigger-map action, and it touches BLACKOUT, the show lock and audience gating (planning guide, tier 2, items 1 and 5). **So, first, a question for you: must files, add-ons or bridges made before this change still work?** The proposed answer is in §0: yes for files, and nothing else is touched.

**What you get in R1:**
- In the show's editor, you arm tracks, and each track records the roles you give it: HIT, ACCENT, FLASH, and VIBE (the bed and the vibe's changes). **Add performance tracks** makes one track per role, armed.
- You press **Record**: the editor's button, F9 there, or a control you learn (a MIDI key, OSC `/record`). The show starts at the cursor's bar, on the next bar of the beat squares after the count-in, and records from the cursor.
- You play the five controls on a controller, the keyboard or the Perform tab's pads. Each cue a press played becomes a clip on its role's track, a copy of the cue, with the press kept beside it as a press item (D-1). The clips grow in the editor while you play.
- Stop, Record again or BLACKOUT ends the pass. It becomes a take on every armed track, in one undo step. With the loop on, every cycle is a pass and a take (D-2). Overdub keeps what the tracks had; replace (the default) takes its place.
- You can record against a show the CDJs or timecode drive: each stretch the deck plays is a pass, on the track's own beats.
- Later, through the same Record and the same arm: the vibe's look (P1) and the two faders (P2), each on a track whose input takes them (04).
- R2, Capture: keep what you played without pressing Record, and put it into the show afterwards.

**What couldn't work as 00 was first written** (`d22c700a`; §12 has the changes, all now in 00 §1, §4 and §5):
1. **An empty show can neither play nor keep a loop.** Its run ends on its first tick (probe 7), and `loop-inside` switches its loop off (probe 1, `timeline/model.clj:768-769`). So 00 §1's "loop recording into an empty show must keep its loop" can't hold without changing normalization for every show. Instead, a show plays on past its end while a pass records. Then the take's span gives the show its length, through 03's `content-end` (Q-T4 a) or a `:timeline/length` the pass writes (§7.2), and a loop can be switched on.
2. **An event's own undo label is ignored by `:timeline/apply-op`:** the op's label wins (01 probe 1, `events/handlers/history.clj:434`). R-3's "Record Take 3" comes from the pass handler's own effects (§6).
3. **Replace under the show lock could lose light for good.** In C-3 and 03's `add-take` (§8.2, rows 4–7), replace mode cuts main-lane clips that came from no take out of the pass's span, and the lock refuses Undo. PR-T must keep such clips as a take (§13).
4. **00's C-2 example target `[:zone 0]` isn't a target.** A target is a keyword or a sorted vector of them (`routing/targets.clj:25-38`), so it should read `:zone/a`. 01 and 03 copied it.
5. **C-3's and C-4's functions live in `model`, not in new namespaces** (03 §12 A, 01 §11 A), because of a require cycle. R1 calls `model/add-take` and `model/quantize-items`.

**Next is:** your answers to §14 and to 00 §7, then the integrator folds §12 into 00 §4. R1 starts once T1 and Q1 are in. Read §4's workflow, 02a §1–§4 and §7.2 first.

## 0. The frozen contract (tier 2)

**Saved, as show content** (undoable, in `content.edn` under `[:chains :shows]`, `state/persistent.clj:84-90`). Every key is optional (R-6):

```clojure
;; a leaf track's input (NEW: C-1 reserves :record)
{:id t-hit :type :track :name "HIT" :color "#E67E22" :record {:input #{:hit}}}
;; roles: :hit :accent :flash :vibe (R1); :fx, the vibe's look (P1), and :fader-1 :fader-2 (P2), 04 §11.8

;; a voice clip (C-2): what it was live
{:type :group … :target :zone/a
 :recorded {:role :hit :voice :hit :cell [2 0] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}
;; :role is the control whose press started it (a bed's is :vibe); :voice is the engine's voice (:hit :accent :flash :bed)

;; press items (C-2's NEW :press type; 04 §7.1 replays them). Each carries :recorded {:session :pass},
;; and Quantize groups need both equal (01 §7, 04 §7.8), so items of different passes never join
{:type :press :role :hit :press {:src :input :vibe v1} :recorded {:session rec-1 :pass 1}}   ; a HIT, ACCENT or FLASH press, held for its duration
{:type :press :role :hit :press {:continued? true} :recorded {:session rec-1 :pass 2}}       ; a hold carried over from the pass before
{:type :press :role :vibe :press {:to v2 :from v1 :src :pad} :recorded {:session rec-1 :pass 1}}
;; a vibe change (:src :input :pad :select :auto), 0.0625 long,
;; at the change, never at the VIBE key's press; :from nil is the show's first vibe

;; FX items (:fx, P1) and automation items (:automation, P2) have 04 §7.1's shapes; replay/fx-items and
;; replay/automation-items make them from this path (02a §5)

;; a take (C-1's, PR-T's map), with how its pass went
{:id k1 :name "Take 1" :spans [[8.0 12.0]] :recorded {:session rec-1 :pass 1 :ended :blackout}}
;; :ended is one of :wrap :jump :stop :blackout :punch-out :paused
```

**Saved with the show's input bindings** (`[:config :input :trigger-map]`, show content, `state/history.clj:24-26`): the action `{:type :record}` (**NEW**), for example `{{:source :osc :id :record} {:type :record}}`. An older build plays nothing for it: `action-event`'s `case` has no branch for it (`events/handlers/triggers.clj:162-187`).

**Not saved:** everything under `[:recording]`, the arm included (§5).

**Pins, committed first (R1.1):**
- `laser-show.routing.legacy-shows-test`'s golden (`test/laser_show/routing/legacy_shows/golden.edn`, committed already) must stay byte for byte: shows from before play as before.
- The shared fixture `test-resources/recorded-shows/recorded-show.edn`, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. T1 commits it first, holding every C-1 and C-2 key, this plan's `:record` input, take `:recorded` and press markers included. R1.1 checks that it holds every key above, rather than adding a second fixture.
- `triggers-test/unknown-action-plays-nothing-test` (**NEW**, `test/laser_show/events/handlers/triggers_test.clj`): a binding `{:type :record}` plays nothing in today's code. This is what an older build does with a newer show.

**The contract doc** is `docs/RECORDED_SHOWS.md`, which T1 writes. R1 adds `:record`, the take's `:recorded` and the press markers to it if T1 left any out.

**Version:** none, assuming 00 §7 question 1's recommended "No". No key changes meaning, and the trigger action is ignored by older builds.

## 1. Current behaviour (file:line)

- **Vibe presses** are pure events: `:vibe/press` and `:vibe/release` (`events/handlers/vibes.clj:227-228`) come from a pad (`:77-79`) or an input with `:input-time` (`events/handlers/triggers.clj:120-134`). `vibes/engine.clj` plays them: `press` (`:498`) and `release` (`:540`). Each voice is `{:cell :run :mode}` by role in `[:vibe-runtime :voices]` (`state/domains.clj:132`), and its run id is made from the press's time (`vibes/engine.clj:57-65`). A voice ends when its intent leaves `[:playback :active-cues]`: on release (`:336-358`), when the next press replaces it (`:324`), on a decay's end (`show_time.clj:356-359` reports it, `events/handlers/timing.clj:176` removes it), on a solo flash (`:407-418`), on a vibe change (the bed, `:198-211`), with release-all (`:574`), the watchdog (`:527`) or BLACKOUT (`:485-490`). Presses pulse `[:playback :pulses]` (`:137-149`).
- **BLACKOUT** stops every voice and dispatches `:transport/stop` (`:471-490`). That stops the transport and asks for a `:restart` (`events/handlers/timing.clj:102-111`), which **puts a playing show back at beat 0** (probe 5). While the transport is stopped the show's run keeps advancing undrawn, and BLACKOUT's release plays the transport again (`vibes/engine.clj:484`, `events/handlers/timing.clj:78-83`).
- **A show plays** under `[:show id]` (`timeline/shows.clj:22`). `handle-play` (`events/handlers/timeline.clj:403`) writes an intent from the cursor (`start-beat`, `:391`), and the clock starts the run at its next tick (`show_time.clj:161-194`), with no phase glide (`cue_timing.clj:69-76`). Its beats come from when Play was pressed, not from the global clock's bars. Probe 4: a show started at 4 reads 6.0 after 1 s at 120 BPM (`show-time/positions`, `show_time.clj:436`).
- **An empty show** (`shows/new-show`, `timeline/shows.clj:55`) has no loop and length 0 (`model/effective-length`, `timeline/model.clj:489`). Played, its run ends on its first tick (probe 7: `:ended? true` and a `:show-clock/cue-ended`), because `update-cue-timing` ends a timeline at its length (`cue_timing.clj:188-198`). Its loop is switched off by `loop-inside` (`timeline/model.clj:739`, probe 1), which runs after every change (`events/handlers/timeline.clj:612`). With `:timeline/length` 16 the loop stays (probe 2).
- **A show the CDJs or timecode drive** is set from its source every tick, inside `[0, length)` (`timeline/playback.clj:131-215`). It never loops (`timeline/shows.clj:128-129`), and Play and Stop leave it alone (`events/handlers/timeline.clj:383-386`). A show imported from rekordbox has the track's length and a locked tempo (`rekordbox/apply.clj:64-82`). The app's BPM doesn't follow the deck.
- **The editor** is a non-modal window (`views/dialogs/timeline_cue_editor.clj:159-169`, `views/dialogs/common.clj:124-146`). It claims Space (`:139-147`, `:167`), and the keyboard's bindings work in it (`views/key_triggers.clj:96`). Its overlay draws the playhead from the newest tick (`views/components/visual_editors/timeline_editor.clj:539-566`, `views/components/clock_view.clj:86`). Its toolbar has Play and Stop (`:694-702`) and Loop (`:768`). Each track header has a Target chip and Mute (`views/components/visual_editors/timeline/header.clj:174-244`). The pads are on the Perform tab (`views/tabs/perform.clj:203`).
- **Undo:** an edit with `:source-trigger` (it came from an input binding) gets no undo step (`events/handlers/history.clj:430-432`). The label is the effects' before the event's (`:434`). `apply-op-to-state` and `op-effects` make one step labelled `op-label` (`events/handlers/timeline.clj:141-160`).
- **The show lock** refuses Undo and structure edits (`events/show_lock.clj:34-108`), but not `:timeline/apply-op`, the transport or the vibe keys.
- **Audience gating:** a vibe plays only cues that can't reach the audience, unless it has `:allow-audience? true` (`vibes/library.clj:193-214`). It checks when it picks, against every zone map (`:102-111`). A show has no such gate.
- **Zone patterns** run on a whole cue after its items are rendered (`services/frame_service.clj:390-403`, `:507-513`). A clip can't carry its own.
- **`/record`** reaches the trigger map as `{:source :osc :id :record}` (`input/osc.clj:60`, `:106-109`), and nothing is bound to it.

**Probe** `plans/2026-12-02-performance-recording/probes/pr-r_show_time.clj`, run at `426648c2` with `clojure -M:mac-arm -e '(load-file "…")'`:
1. `loop-inside` on an empty show whose loop was switched on → `{:enabled? false :start 0.0 :duration 8.0}`;
2. with `:timeline/length 16` → `{:enabled? true …}`;
3. `new-show` → `{:items []}`, no loop, `effective-length` 0.0;
4. a show started at 4, 1 s of ticks at 120 BPM → `positions` 5.999999999999993;
5. then a `:restart` request → 0.0333 (back to 0, and running);
6. a loop `[4 6)` started at 5, 1.5 beats later → 4.4999 (it wrapped);
7. an empty show played → its run `:ended? true` on the first tick, and a `:show-clock/cue-ended` report.

**What Live does, from its manual:**
- **Arm** chooses the tracks that record, and the input chooses what they take. Clicking one Arm unarms the others unless ⌘ is held (19.1, 19.2).
- **Arrangement Record** records the armed tracks. With MIDI Arrangement Overdub on, "new MIDI clips contain a mix of the signal already in the track and the new input signal". Punch-In and Punch-Out sit at the loop's start and end (19.3.1).
- **Record Quantization** can't change mid-recording, and it is its own undo step (19.5).
- **The count-in** runs "from negative bars-beats-sixteenths … up to 1.1.1., at which point recording commences" (19.6).
- **Capture MIDI** keeps what armed tracks heard (19.10). All of 19 is at https://www.ableton.com/en/live-manual/12/recording-new-clips/.
- **Takes:** each pass over existing clips adds a take lane, and "the last recorded clip in a track is always copied to that track's main lane" (21.3, https://www.ableton.com/en/live-manual/12/comping/).
- **Monitoring:** that what replace mode records over isn't heard while it records is Live's behaviour as users report it, not words of the manual.

## 2. Root cause

Nothing turns what the vibe engine played into show content, and two pieces of knowledge sit in different places. The event side knows *what* each press did and *when*. Only the show clock knows *where the show was* at that moment: its loop wraps, the seeks it applies, BLACKOUT's restart, a deck's jumps. A show is also never started on the global clock's bars, so presses played to the beat squares land off its grid. And an empty show can't run at all.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| the pipeline wrappers (`events/core.clj:924-966`) | `wrap-capture` joins them, just outside `wrap-show-lock` (02a §2) |
| `show-time/step`, `reconcile-runs`, `run-for`, `advance`, `pending-reports`, `due-reports` (`animation/show_time.clj:385`, `:183`, `:161`, `:198`, `:337`, `:362`) | the clock's recording step, the start on a global beat, playing past the end, resent reports |
| `:show-clock/read` (`events/core.clj:510-525`) | Record reads the global beats to work out its start, as the map pads do |
| `zone-maps/switch-at`, `press-beats`, `beats-per-bar` (`routing/zone_maps.clj:121`, `:135`, `:113`) | the bar a start lands on, with the input's age taken off |
| `cue-timing/activate-cue` (`animation/cue_timing.clj:336`) | the show's intent, gaining `:at-global-beat` |
| `targets/cue-fallback` (`routing/targets.clj:133`) | the target a voice clip carries (S-1) |
| `chains/deep-copy-items` (`animation/chains.clj:280`) | a voice clip's items |
| `model/apply-op`, `:add-folder`, `:add-track`, `:set-track-color`, `:set-length` (`timeline/model.clj:802`, `:689`, `:688`, `:693`, `:700-702`) | the pass write and Add performance tracks, applied in order and written once |
| `model/add-take`, `takes/reusable-take` (03 §4 C-3, §5, §8.7) | one take per armed track per pass; Live's reuse for a pass that isn't a loop cycle |
| `replay/fx-items`, `replay/automation-items` (04 §7.8) | the look's FX items (P1) and the faders' items (P2), from the same pass |
| `faders/master-at` (`vibes/faders.clj:111-118`) | the Master's cell, so fader 1 samples 1.0 while it's off (04 §12.2) |
| `model/quantize-items`, the `:quantize` op with `:pass` (01 §4, §11 A–D) | Record Quantization |
| `[:ui :timeline-prefs :quantize :record]` (01 §5) | read once when Record starts (Live 19.5) |
| `ext-clock-redraw` (`views/components/clock_view.clj:86`), `overlay-canvas` (`timeline_editor.clj:553`) | the overlay of the pass as it records |
| `:input/start-learn` with `:target-action` (`events/handlers/input.clj:417`, `views/components/vibe_pads.clj:91-108`) | learning the Record control |
| `h/show-notice` (`events/helpers.clj:73`) | the refusals' notices |
| `walk/seeds`, `counting-uuids`, `shrink` (`test/laser_show/test_support/walk.clj:14`, `:25`, `:34`); the walks' `run` and `tick` (`test/laser_show/timeline/transport_walk_test.clj:102`, `test/laser_show/vibes/engine_fuzz_test.clj:126-180`) | the recording walk |
| `with-app`, `with-clock` (`test/laser_show/ui_test/fixtures.clj:58`, `:73`) | the UI tests |

**Why three NEW namespaces** (C-6 names the first two):
- `laser-show.timeline.recording` is pure, and both threads call it: the diff, the stamps, the passes, and a pass's takes.
- `laser-show.events.handlers.recording` holds the `:recording/*` handlers and `wrap-capture`.
- `laser-show.views.components.visual-editors.timeline.recording` holds the Record controls and the overlay, so `timeline_editor.clj`, which PR-Q and PR-T also edit, changes by a few lines.

## 4. Changes per namespace

### The workflow (what the performer does, and what each step does)

1. **Open the show** in the editor (the Shows tab). The editor floats beside the main window and needs nothing of the Perform tab.
2. **Arm.** Either use Record ▸ **Add performance tracks** (one undo step), which adds a folder "Performance" holding HIT, ACCENT, FLASH and VIBE with those inputs, all armed. Or right-click a track ▸ **Records** ▸ a role, then press its **●** Arm button. Arm toggles each track on its own (not Live's one-at-a-time), and it is session state.
3. **Choose** count-in (None, 1, 2 or 4 bars), Overdub and Punch in Record ▸. Record Quantization is PR-Q's (01 §4 Q4).
4. **Record.** The show starts at the cursor's bar, on a global bar line. The readout counts in ("-1.3"), the beat squares count with it, and recording starts at the cursor.
5. **Play** with a controller (MIDI, OSC), the keyboard (its bindings work in the editor's window), or the Perform tab's pads (in the main window beside it). The overlay draws each clip and press as it grows. The Perform tab's header shows **● REC** and the show's name.
6. **End the pass:** Record again (punch out, and the show plays on), Stop or Space (the show stops), or BLACKOUT. With the loop on, each cycle is written as it ends. Undo takes a take back, unless the show lock is on.

### Namespaces

- `laser-show.timeline.recording` (**NEW**, pure; it requires `timeline.model`, `timeline.takes`, `routing.targets`, `animation.chains` and `animation.cue-chains`, and from P1 on `timeline.replay` (04)):
  - `capture-entries [before after event seq]`: the log entries for one event, the look set's included (02a §2).
  - `stamp [rec-runtime entry o now-ms]`: an entry's `{:beat :pass}` (02a §3).
  - `clock-step [rec-runtime state before after {:wall-ms :now-ms :bpm :faders}]` → `[rec-runtime' reports]` (02a §4, fader samples included).
  - `start-plan [state show-id clock opts]`: the intent, the session and the refusals for Record (§7.1).
  - `pass-takes [session log report]` → `{track-id {:take {…} :items […]}}` (02a §5, §7.2).
  - `voice-clip [entry start end offset]`: a voice clip.
  - `pass-quiet [session rec-runtime]`: what a pass quiets in its show (§11): `{:tracks #{…} :fx? b :slots #{…} :bed? b}`, or nil.
- `laser-show.events.handlers.recording` (**NEW**):
  - `wrap-capture [handler]`, the pipeline wrapper.
  - the handlers of §6, with `handle [event]` routed for the `"recording"` namespace.
- `laser-show.events.core` (`:953-966`): `recording/wrap-capture` goes just after `show-lock/wrap-show-lock`.
- `laser-show.events.handlers` (`:47-93`): routes `"recording"` to the new handlers.
- `laser-show.state.domains` (**NEW** `defstate recording`): `:settings`, `:armed`, `:session`, `:log`, `:next-seq`, `:written` (§5).
- `laser-show.state.persistent` `reset-session` (`:299-344`): `[:recording]` goes back to its default, keeping `:settings`. This is not `persistent-state-mapping`, which stays as it is.
- `laser-show.timeline.model` (existing):
  - **NEW** op `:set-track-input {:track-id :roles #{…}}`: sets or clears `[:record :input]` on a leaf track, labelled "Set Track Input".
  - `op-types` (`:718`) and `op-label` (`:819`) gain it.
  - The model doc (`:4-22`) names `:record`.
- `laser-show.animation.cue-timing` `activate-cue` (`:336-351`): an optional `:at-global-beat` in the intent.
- `laser-show.animation.show-time` (existing):
  - `reconcile-runs` and `run-for` (`:161-194`): an intent with `:at-global-beat G` has no run until the global clock, run on to now-ms, reaches G. Its run then starts at `start-beat + (global − G)`, so its beats sit on the global grid.
  - `advance` (`:198-212`): while the recording runtime has a pass open or unwritten on a key whose show doesn't loop, that show gets `{:length nil}` from `timeline-cfg`, so it plays past its end.
  - `step` (`:414-425`): calls `recording/clock-step` last, with the runtime from before the step, and adds its reports.
  - `initial-runtime` (`:54-69`): gains `:recording nil`.
  - The snapshot doc (`:534-547`) names `:recording`.
- `laser-show.services.show-clock` (existing):
  - `tick!` (`:269-330`): reads the wall clock once, and passes `{:wall-ms :faders}` in `step`'s inputs (the faders from `:283-285`). It shares that wall-clock read with `engine-inputs` (`:323`) and `vibe-step` (`:241`). It publishes `(:recording runtime)` in the snapshot.
  - `render-cue` (`:82-100`): for the recorded key, while `pass-quiet` gives a value, assocs it as `:pass` into the render context.
- `laser-show.services.frame-service` `generate-frames-by-zone` (`:465-478`): hands the render context's `:pass` to PR-T's "what plays" filter (03 §5 `takes/plays?`; 04 §12 asks for `playing-items [cue {:audition :pass}]`). Items on `:tracks` don't play, nor `:fx` items while `:fx?`, nor `:automation` items of `:slots`, nor bed clips (`[:recorded :voice] :bed`) while `:bed?`.
- `laser-show.events.handlers.triggers` (existing):
  - `action-event` (`:136-189`): on a press, `{:type :record}` → `{:event/type :recording/toggle :input-time (:timestamp input-event)}`.
  - `quiet-action?` (`:115-118`) gains `:record`.
- Views:
  - **NEW** `views/components/visual_editors/timeline/recording.clj`:
    - `record-controls`: the `timeline-record` button (●: grey, red, blinking in the count-in, disabled with nothing armed or while stopping, and its tooltip says why), and the `timeline-record-menu` menu button:
      - `timeline-record-count-in-0/1/2/4`;
      - `timeline-record-overdub`, `timeline-record-punch`;
      - `timeline-record-add-tracks`;
      - `timeline-record-learn`, `timeline-record-clear`.
    - `recording-overlay`: an `ext-clock-redraw` canvas, `timeline-record-overlay`. Its user-data is the session's routes, the pass's log entries and the rows. It draws each entry's rectangle from the snapshot's stamps, growing to the playhead while it is open, and a red band over the recorded span. In replace mode it hatches the quieted rows.
  - `timeline_editor.clj`:
    - `toolbar` (`:674`): `record-controls` after `timeline-stop` (`:700-702`).
    - `editor-body`: the overlay over the lanes, beside `overlay-canvas` (`:553`).
    - `redraw-readout!` (`:598`): the count-in as negative bars while the snapshot's `:recording :state` is `:count-in`.
  - `header.clj`:
    - `header-row` (`:174`): `timeline-track-arm-<idx>` before Mute. It is disabled with no input, and while a session records. Its id uses today's row index. T2 renumbers every header id by the row's `:index` (03 §5), so ids don't shift when take lanes show, and moves Arm's with the rest.
    - `context-menu` (`:51`): "Records ▸" with HIT, ACCENT, FLASH and VIBE check items. P1 adds Look and P2 adds Fader 1 and Fader 2: Automation Arm is this arm (04 Q-P5 A).
  - `timeline_cue_editor.clj` (`:139-169`): F9 → `:recording/toggle`, claimed as Space is.
  - `views/tabs/perform.clj` `header` (`:97-159`): `vibe-rec`, "● REC · <show>" (or "COUNT-IN"), from `subs/recording-status`.
- `laser-show.subs` (**NEW** subscriptions):
  - `recording-status`: `{:state :show-id :name}` or nil.
  - `armed-tracks [show-id]`: a set.
  - `recording-entries [show-id]`: the session's log, for the overlay.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:recording :settings]` `{:count-in 1 :overdub? false :punch? false}` | session state (New and Open keep it, as timeline prefs) | `:recording/set-option` | no / no |
| `[:recording :armed]` `{show-id #{track-id}}` | session state | `:recording/arm`, `:recording/add-performance-tracks` | no / no; New and Open clear it |
| `[:recording :session]` `{:id :show-id :key :mode :count-in :punch? :quantize :routes {role #{track-id}} :start {…} :open {run voice} :open-look {cell {:chain :by}} :master-cell :stop {:t :why}}` | session state | `:recording/start` makes it; `wrap-capture` sets `:stop` and `:master-cell`; `:recording/pass-ended` carries `:open` and `:open-look` forward, and with `:last?` removes it, as does `:recording/session-ended` | no / no |
| `[:recording :log]`, `[:recording :next-seq]` | session state, changed per event, never per tick (02a §2) | `wrap-capture` appends; `:recording/pass-ended` drops a written pass's entries | no / no |
| `[:recording :written]` `#{[session pass]}` | session state | `:recording/pass-ended` | no / no |
| the intent's `:at-global-beat` at `[:playback :active-cues [:show id]]` | app state, the playback domain | `:recording/start` | no / no |
| track `[:record :input]` | document | the `:set-track-input` op, `:recording/add-performance-tracks` | yes / yes |
| voice clips, press items, FX and automation items (P1, P2), takes' `:recorded`, an extended `:timeline/length` | document | `:recording/pass-ended`, through `model/add-take` and `apply-op` | yes / yes: one step per pass |
| a recorded track's `:takes-shown?` (03 C-1) | document, a live field | `:recording/pass-ended`, through `{:op :show-takes}` (03 §13) | no / no |
| `(:recording show-time/!runtime)`, fader samples included | runtime atom (the clock thread) | `show-time/step` | — |
| the snapshot's `:recording` | runtime (`show-time/publish!`, `show_time.clj:553`) | `show-clock/tick!` | — |
| the render context's `:pass` | one tick's value | `show-clock/render-cue` | — |

`[:recording]` isn't a document root (`state/history.clj:68`) and isn't in `persistent-state-mapping` (`state/persistent.clj:71-90`). So it is neither undone, unsaved nor saved, with no code for it.

**Why the arm is session state** rather than a saved live field like `:muted?` (`state/history.clj:63-66`): a show that reopens armed would record by accident on the first Record. Arming is a performer's act, like the transport. And a nested live path (`[:record :armed?]`) would need new code in `map-equiv?` (`state/history.clj:119-133`). The input is saved, because it is how the show's tracks are set up.

**Consumers:** `subs/recording-status` feeds the Record button, the Perform tab's `vibe-rec` and the readout. `subs/armed-tracks` feeds the header's Arm buttons. The overlay reads the snapshot itself. The async completion is the clock's report: `:recording/pass-ended` names its `:session` and `:pass`. One for a session that isn't `[:recording :session :id]`, or a pass already in `:written`, changes nothing.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:recording/toggle {:show-id? :input-time?}` | **NEW** | `timeline-record` (NEW, in `toolbar`, `timeline_editor.clj:674`); F9 (`timeline_cue_editor.clj:139`); `{:type :record}` bindings (`events/handlers/triggers.clj:136`) | yes: with no session it returns `{:show-clock/read {:on-read {:event/type :recording/start …}}}`; while recording it sets the session's `:stop`; in the count-in it removes the intent too |
| `:recording/start {:show-id :clock :input-time?}` | **NEW** | the `:show-clock/read` effect (`events/core.clj:510-525`, run inline) | yes (§7.1) |
| `:recording/arm {:show-id :track-id :armed?}` | **NEW** | `timeline-track-arm-<idx>` (`header.clj:174`) | yes |
| `:recording/set-input {:show-id :track-id :role :on?}` | **NEW** → the `:set-track-input` op through `op-effects` (`events/handlers/timeline.clj:155`) | "Records ▸" (`header.clj:51`) | yes; one undo step |
| `:recording/add-performance-tracks {:show-id}` | **NEW** | `timeline-record-add-tracks` | yes: `:add-folder`, 4 × `:add-track`, `:set-track-color` and `:set-track-input` through `model/apply-op`, written once; "Add Performance Tracks" |
| `:recording/set-option {:key :value}` | **NEW** | the Record menu | yes |
| `:recording/pass-ended {…}` | **NEW** | `recording/clock-step`'s reports, sent by `show-clock/tick!` (`services/show_clock.clj:329`) | yes (§7.2). Its effects carry `:history/description`, so its label wins (`events/handlers/history.clj:434`). It never carries `:source-trigger` (`:432`), so a pass recorded from a learned control still gets its undo step |
| `:timeline/apply-op {:op :quantize … :pass …}` | event exists (`events/handlers/timeline.clj:162`); the op is PR-Q's | `:recording/pass-ended`'s `:dispatch`, when the session's `:quantize` is set and Q-R5 picks two steps | yes; "Record Quantization" (01 §4) |
| `:recording/session-ended {:session}` | **NEW** | `recording/clock-step`'s reports | yes |
| `:recording/capture {:show-id}` (R2) | **NEW** | `timeline-record-capture` (NEW, R2) and `{:type :capture}` bindings | yes; through `:show-clock/read` |
| `:input/start-learn {:target-action {:type :record}}` | exists (`events/handlers/input.clj:417`) | `timeline-record-learn` | yes |
| `:vibe/press`, `:vibe/release`, `:vibe/select`, `:vibe/release-all`, `:vibe/advance`, `:show-clock/cue-ended`, `:transport/stop`, `:timeline/stop`, `:timeline/pause`, `:grid/trigger-cell` | exist (02a §2 lists their dispatchers) | unchanged: `wrap-capture` watches what they leave | yes |
| effects | `:show-clock/read` and `:dispatch` exist (`events/core.clj:1090`, `:1085`); none is added | | |

## 7. Data examples and invariants

### 7.1 Record starts

`start-plan` reads the cursor c (`[:ui :timeline-editor id :cursor-beat]`), the loop, the count-in N, and `:clock {:beats g :running? r :now-ms w}` from `:show-clock/read`, with g taken back to the input's time by `press-beats` (`routing/zone_maps.clj:135`). The bar line is `switch-at {:beats g :bpm :bar? true :clock? r}` (`:121`). When it gives nil with the clock running, the press came just after a bar line (`window-s`), so it counts from that bar line, `4 × floor(g ÷ 4)`. When it gives nil without a clock, the start is at once, with no `:at-global-beat`. Then G = the bar line + 4N. The show starts at the cursor's bar, `4 × floor(c ÷ 4)`, and the pass opens at the punch-in. With the loop on and c outside it, the loop's start takes c's place. With Punch on, the brace's start is the punch-in.

| Show | g | N | cursor | Intent written | Pass opens |
|---|---|---|---|---|---|
| stopped | 63.4 | 0 | 8.0 | `{:run r9 :timeline? true :start-beat 8.0 :at-global-beat 64.0}` | at 8.0, global 64.0 |
| stopped | 62.4 | 1 | 8.0 | `… :at-global-beat 68.0` | at 8.0 |
| stopped | 64.02 (within `window-s` 0.05 s, `:109`) | 0 | 8.0 | `… :at-global-beat 64.0`, so it starts at once, 0.04 beats in | at 8.04 |
| stopped | 63.4 | 0 | 9.5 | `… :start-beat 8.0 :at-global-beat 64.0` | at 9.5: beats 8.0–9.5 are a pre-roll and play as they are |
| stopped, loop `[16 24)` on | 63.4 | 2 | 30.0 | `… :start-beat 16.0 :at-global-beat 72.0` | at 16.0 |
| stopped, no clock (`:running?` false) | — | 1 | 8.0 | `{:run r9 :timeline? true :start-beat 8.0}`: at once, as `switch-at` does without a clock | at 8.0 |
| playing at 21.3 | — | any | — | none | at 21.3, the Record event's beat |
| paused | — | any | — | `:paused? false` | at once |
| chased (CDJ) | — | — | — | none: the session `:waiting` | when the deck plays it (02a §4) |

**Refusals** (a notice through `h/show-notice`, and nothing else changes):

| Why | Notice |
|---|---|
| no armed track with an input in the show | "Arm a track to record (Record ▸ Add performance tracks)." |
| the tempo is locked at T, and the BPM differs by more than 0.05 (R-1, Q-R4) | "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to record." |
| the show's own zone pattern is on (S-1, Q-R6) | "This show moves its pictures with a zone pattern, so it can't be recorded into." |
| a session is still being written (`:stop` set, for a tick or two) | "Finishing the last take." |

### 7.2 A pass becomes takes on two tracks

**The setup:**
- Show s1 is unlocked at 120 BPM, with no loop, and its intro clip runs `[0 32)`.
- A folder "Performance" holds `t-hit` (`:record {:input #{:hit}}`) and `t-vibe` (`#{:vibe}`). Both are armed, in replace mode, with Record Quantization off.
- Vibe v1 "Groove": HIT is `[2 0]` "Hit 2" (`:target :zone/a`), `:decay` 1.0. Its bed is `[0 1]` "Pad", with no target, in column 0, whose default is `:zone/b`. It plays as run r0, 37.25 beats into its own time.
- Vibe v2 "Drive": its bed is `[1 1]` "Wash", with no target anywhere, so `:all`.

**The pass:** Record at global 63.4 with N = 0 starts the show at 8.0 on global 64.0, at wall 100300. The log and stamps are 02a §2's and §4's: a HIT tap at 8.5 (held to 8.62), its decay ends at 9.536, a VIBE tap changes v1 to v2 at 10.2, and BLACKOUT at 12.0. The report is 02a §4's (`:span [8.0 12.0] :ended :blackout :last? true`).

The handler's `pass-takes`:

```clojure
{t-hit  {:take {:id k1 :name "Take 1" :span [8.0 12.0] :mode :replace
                :recorded {:session rec-1 :pass 1 :ended :blackout}}
         :items [{:id v1 :type :group :name "Groove · Hit 2"
                  :items [{:id i1' :type :preset :preset-id :circle}]   ; chains/deep-copy-items of the cue's items
                  :target :zone/a
                  :timeline/start 8.5 :timeline/duration 1.036
                  :recorded {:role :hit :voice :hit :cell [2 0] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}
                 {:id p1 :type :press :role :hit :timeline/start 8.5 :timeline/duration 0.12
                  :press {:src :input :vibe v1} :recorded {:session rec-1 :pass 1}}]}
 t-vibe {:take {:id k2 :name "Take 1" :span [8.0 12.0] :mode :replace
                :recorded {:session rec-1 :pass 1 :ended :blackout}}
         :items [{:id b1 :type :group :name "Groove · Pad" :items [...] :target :zone/b
                  :timeline/start 8.0 :timeline/duration 2.2 :timeline/offset 37.25     ; open at the pass's start
                  :recorded {:role :vibe :voice :bed :cell [0 1] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}
                 {:id c1 :type :press :role :vibe :timeline/start 10.2 :timeline/duration 0.0625
                  :press {:to v2 :from v1 :src :pad} :recorded {:session rec-1 :pass 1}}
                 {:id b2 :type :group :name "Drive · Wash" :items [...] :target :all
                  :timeline/start 10.2 :timeline/duration 1.8
                  :recorded {:role :vibe :voice :bed :cell [1 1] :vibe v2 :session rec-1 :pass 1 :allow-audience? false}}]}}
```

**The write**, in one handler:
- one `model/add-take` per track (03 C-3), in order. Both takes are named "Take 1": 1 + the highest take number among the pass's tracks, so one pass has one name (03 §13). Each take gets a fresh id. A pass that isn't a loop cycle may reuse a take found by `takes/reusable-take` (Live's reuse, 21.3); a loop cycle never does.
- `{:op :show-takes :track-id t :shown? true}` for each recorded track: a live field, so it adds no undo step (03 §13);
- the show written once;
- `{:history/description "Record Take 1"}`. That is 03's `op-label` for `:add-take` too, "Record " plus the take's name.
- `:timeline/length` is unchanged, because 12.0 < 32.
- `[:recording :written]` gains `[rec-1 1]`, and since `:last?`, the session is removed.
- The log keeps only the entries of passes not yet written.

**The show after it** (C-3's copies on the main lane; ids short):

```clojure
{:tracks [{:id t-intro …}
          {:id f-perf :type :group :name "Performance"
           :items [{:id t-hit :type :track :name "HIT" :color "#E67E22" :record {:input #{:hit}}
                    :takes [{:id k1 :name "Take 1" :spans [[8.0 12.0]] :recorded {:session rec-1 :pass 1 :ended :blackout}}]}
                   {:id t-vibe :type :track :name "VIBE" :color "#2EAD8F" :record {:input #{:vibe}}
                    :takes [{:id k2 :name "Take 1" :spans [[8.0 12.0]] :recorded {…}}]}]}]
 :items [{:id m-intro … :timeline/start 0.0 :timeline/duration 32.0}
         {:id v1 … :track-id t-hit :take-id k1}  {:id p1 … :track-id t-hit :take-id k1}
         {:id v1c … :track-id t-hit :take/source {:take-id k1 :item-id v1}}
         {:id p1c … :track-id t-hit :take/source {:take-id k1 :item-id p1}}
         {:id b1 … :track-id t-vibe :take-id k2}  {:id c1 …}  {:id b2 …}
         {:id b1c …} {:id c1c …} {:id b2c …}]}
```

**With Record Quantization 1/16** (`:quantize 0.25`, read at Record's start from 01's pref), and Q-R5's two steps: after the write, `{:dispatch {:event/type :timeline/apply-op :show-id s1 :op {:op :quantize :clip-ids #{v1 p1 b1 c1 b2 v1c p1c b1c c1c b2c} :grid 0.25 :amount 1.0 :starts? true :ends? false :pass {:span [8.0 12.0] :loop? false}}}}` follows. `:clip-ids` holds the pass's own lane items and their copies, found by `:take/source :item-id`. It never holds an overdub take's copies of older content (03 Q-T2, §13). That is a second step, "Record Quantization": c1 and b2 move to 10.25 together (same track, lane, start, role `:vibe`, session and pass), and v1 and p1 stay at 8.5. With Q-R5's single step, `model/quantize-items` runs on each track's items before `add-take`, with the same opts.

**With a Look track** (`:record {:input #{:fx}}`, P1): suppose v1's FX set had `[4 1]` on when Record started, and the vibe change at 10.2 switched it off and v2's `[5 1]` on. Then `replay/fx-items` gets:
- `[{:beat 8.0 :on {[4 1] <chain>} :vibe v1} {:beat 10.2 :off #{[4 1]} :on {[5 1] <chain>} :vibe v2}]`;
- `{:span [8.0 12.0] :beat-offset 56.0 :session rec-1 :pass 1}`.

A pass can change vibes, so each change names its own vibe (§13 asks 04 for that). It gives one FX item per cell, `[8.0 10.2)` and `[10.2 12.0)`, each with `:recorded`'s `:session` and `:pass`, which go through `add-take` on the Look track (04 §7.8). The second starts at 10.2, the same double, session and pass as c1, so they are one Quantize group (04 §7.8).

**An empty show** (no items, no length): the same pass gives the same takes.
- With 03's Q-T4 (a), the show's length counts the takes' spans, so it becomes 12 with no key written.
- Otherwise the pass sets `:timeline/length` 12.0 (`:set-length` with `:snap? false`, `timeline/model.clj:700-702`, `:809`).
- A show with an explicit `:timeline/length` that the pass ran past has it raised to the span's end; one the pass ends inside keeps it.

### 7.3 Passes in a session

| Show, settings | What happens | Passes (`:ended`) |
|---|---|---|
| no loop; Record from 8.0 | Stop at 20.3 | `[8.0 20.3]` `:stop` |
| loop `[16 24)` on; Record, cursor at 18.0 | two wraps, then Stop at 19.0 | `[18 24]` `:wrap` (`:loop? false`: it isn't the whole loop), `[16 24]` `:wrap` (`:loop? true`), `[16 19]` `:stop` |
| same, Overdub | the same, with each pass's take added to the main lane, which replays it from the next cycle on | the same three takes |
| loop on; Record while playing at 21.5 | wrap, then BLACKOUT at 17.0 | `[21.5 24]` `:wrap`, `[16 17]` `:blackout`; its release plays the transport, and nothing records (S-2) |
| no loop, Punch on, brace `[16 24)`; Record from 8.0 | the show plays through | `[16 24]` `:punch-out`; then nothing until Stop ends the session |
| a seek to 4 at 12 | a jump | `[s 12]` `:jump`, then `[4 …]` |
| CDJ show; the deck plays 32 to 48, jumps back to 40, pauses at 44 | | `[32 48]` `:jump`, `[40 44]` `:paused`; the session waits for the deck |
| a pass where nothing played on `t-hit` but the bed went on | | a take on `t-vibe` only (Q-R7); `t-hit`'s main lane stays as it was |

### 7.4 Invariants (the tests in §8 check them)

1. One pass is one document change and one undo step, plus one for Record Quantization with Q-R5's first option (R-3). A report handled again changes nothing.
2. Before Record Quantization, every item lies inside its pass's span. After it, PR-Q's `:pass` rule holds (01 §7, invariant 10).
3. On one track, two clips of the same `:voice` never overlap before Record Quantization: a voice ends where the next of its role starts (`vibes/engine.clj:324`).
4. A voice clip starts at the beat of the entry that caused it, as the same double. A press, a vibe change, the clip they start and the look cells they switch on share one stamp. The press and clip also share role, track and lane, so Quantize moves them together (01 §7 "Groups", 04 §7.8).
5. A press item's start is the show's beat at its input's time to within one tick (16.7 ms, R-2). An input is dated at most 250 ms back.
6. Every voice clip's `:target` is `cue-fallback`'s for its cue, column and show default at its start, in normal form, never nil (S-1).
7. No pass outlives a BLACKOUT, and a BLACKOUT's release starts no recording (S-2).
8. Recording never changes `[:vibe-runtime]`, `[:playback :pulses]` or the transport. The exception is the show Record starts or resumes.
9. No take is removed, and no item of a take changes, by recording (R-4).
10. Old shows are untouched: a show with no `:record` inputs plays and saves exactly as before (R-6).
11. Nothing a pass gathers (stamps, fader samples) is in app state, and a fader that didn't move makes no take (04 §12.2, §12.4).

## 8. Tests (named test vars and their fixtures)

**R1.1 (pins first):** T1's shared fixture `test-resources/recorded-shows/recorded-show.edn` and `laser-show.state.persistent-test/recorded-show-round-trips-test`, checked to hold R1's keys (§0); `triggers-test/unknown-action-plays-nothing-test`; and `legacy-shows-test`'s golden unchanged.

**R1.2, `test/laser_show/timeline/recording_test.clj` (NEW, pure).** Its fixture is the starter vibes (`templates/apply-starter-vibes`), with §7.2's cues and show written into a `domains/build-initial-state`.
- `hit-press-logs-press-and-voice-test`, `tap-then-decay-end-logs-voice-end-test`, `vibe-tap-logs-change-and-beds-test`, `solo-flash-ducks-and-restores-test` and `blackout-stops-the-session-test`: 02a §2's examples, run through `events/handle-event-pipeline` with and without a session. Without one, the result is `identical?`.
- `stamp-examples-test`: 02a §3's table. `pass-boundaries-test`: 02a §4's tables and §7.3, on `show-time/step` with `{:wall-ms}`. `report-resent-until-written-test`: through `due-reports`.
- `pass-takes-two-tracks-test`: §7.2's EDN exactly. `open-voice-offset-test`, `voice-cut-continues-next-pass-test`, `held-press-continues-test`, `silent-track-gets-no-take-test`.
- `zone-pattern-and-timeline-voices-make-no-clip-test` (S-1).
- `record-quantization-keeps-groups-test`: §7.2 with `:quantize 0.25`, both Q-R5 options; an overdub take's copies of older content never move.
- For P1 and P2, with a route that takes them:
  - `look-set-changes-logged-test`: 04 §12.1's causes (HIT, FLASH, VIBE, select, auto-advance, release-all, the watchdog, `reconcile`, `:effects/toggle-cell`, BLACKOUT), and the look set when Record starts.
  - `fader-samples-test`: a still fader gives its first and last samples only, slot 1 gives 1.0 with the Master off, and no sample is written to app state.
  - `beat-offset-at-pass-start-test`.

**R1.2, the S-1 property:** `test/laser_show/timeline/recording_property_test.clj` (NEW) holds `voice-clip-draws-what-the-cue-drew-test`. On seeded random grid cues (presets and groups, item targets, a column default, a show default, a track target, a show target), `generate-frames-by-zone` of the cue at local beat b gives the same `{target frame}` map as that of a show holding its voice clip at beat start + b. Seeds come from `(walk/seeds "RECORD_S1_FUZZ" [1 2 3])`, a failure is shrunk with `walk/shrink`, and a 200-seed sweep runs before merging.

**R1.3 (the clock):**
- `test/laser_show/animation/show_time_test.clj` (existing): `at-global-beat-starts-on-the-grid-test` (§7.1's rows: the run's beats minus the global beats' fraction is constant), `recorded-show-plays-past-its-end-test` (probe 7's show with a session open: no `:ended?`), and `no-session-step-is-unchanged-test`.
- `test/laser_show/services/show_clock_test.clj`: `tick-passes-wall-ms-and-faders-test`.
- `test/laser_show/services/frame_service_test.clj`: `pass-quiets-what-it-records-test`. An armed track in replace mode plays nothing, bed clips are quiet while `:bed?`, and with no `:pass` the render is unchanged.
- The scorecard (`clj -M:mac-arm:test scorecard`): `:tick` within its band, and the NEW `:tick-recording` metric (02a §7).
- A frame contact sheet (`laser-show.test-support.contact-sheet`) before and after, of a replace pass quieting an armed track. The as-built note names both.

**R1.4 (events), `test/laser_show/events/recording_handlers_test.clj` (NEW).** Its `run` follows `transport_walk_test.clj:102`, answering `:show-clock/read`.
- `record-start-plan-test`: §7.1's tables. `record-refusals-test`.
- `toggle-in-count-in-cancels-test`, `toggle-while-recording-punches-out-test`.
- `pass-ended-is-one-undo-step-test`: label "Record Take 1"; `:edit/undo` gives the show back.
- `pass-ended-twice-changes-nothing-test`, `stale-session-report-changes-nothing-test`.
- `pass-from-a-learned-control-gets-an-undo-step-test`: Record from a binding, whose `:source-trigger` skips undo for its own event only (`history.clj:432`).
- `record-while-show-locked-test` (S-5, Q-R3).
- `arm-is-session-state-test`: no undo step, not unsaved, cleared by New and Open. `set-input-is-one-undo-step-test`. `add-performance-tracks-test`.
- `new-and-open-end-the-session-test`.
- `test/laser_show/events/handlers/triggers_test.clj`: `record-binding-toggles-test`, whose input is `(osc/osc-msg->events {:path "/record" :args [1.0]} osc/default-mappings)` (`input/osc.clj:77`), as the library delivers it.

**R1.5 (views), `test/laser_show/ui_test/timeline_record_test.clj` (NEW).** Fixtures `with-toolkit`, `with-app`, and `with-clock` without t0 (wall time, so stamps agree; `fixtures.clj:73-93`).
- `record-button-records-a-pass-test`: Add performance tracks, Record, `:vibe/press` and `:vibe/release` of HIT, Record; `ui/wait-for!` the take in state.
- `arm-needs-an-input-test`, `count-in-readout-test`, `perform-tab-shows-rec-test`, `learn-record-control-test`.
- `^:os-specific f9-records-test`.

**R1.6 (the walk), `test/laser_show/timeline/recording_walk_test.clj` (NEW).**
- **The world:** §7.2's show, plus a looping one `[8 16)`, the starter vibes and a CDJ show. The clock is stepped by hand (`show-time/step` with `{:wall-ms}`, the wall clock 10⁶ ms ahead, ±1 ms of jitter). Events go through the pipeline, with input latencies of 0–20 ms and sometimes 300 ms. Reports come late by 1–3 ticks, and some twice. `counting-uuids` keeps ids the same on every run.
- **The steps:** presses and releases of every role from either source, BLACKOUT, VIBE taps and holds, `:vibe/select`, Record, Stop, pause, seek, loop on and off, Overdub, Punch, count-in, arm and disarm, tempo taps, 1–30 ticks, the deck playing, jumping or pausing, undo and redo, the show lock, and New.
- **The checks:** after every step, §7.4's invariants 1–9. Invariant 8 is checked against a twin world run without `wrap-capture`. For invariant 5, the walk's own model of each show's beat is the reference.
- Seeds come from `(walk/seeds "RECORD_FUZZ" [20261202 7 4242])`, `walk/shrink` cuts a failure down, and a 200-seed hand sweep runs before merging.

## 9. Out of scope / alternatives considered

- **(a) Stamping on the event side** via `:show-clock/read` for every event: rejected. It sees only the global clock's last tick (`events/core.clj:522-524`), not a show's beat. It can't see wraps, the seeks and restarts the clock applies a tick later, or a deck's jumps. It would need the clock to report those anyway, an inline read per press, and a second path for faders, which never reach events (02a §1).
- **(b) The clock observing state alone:** rejected. It loses presses that start and end within one tick, and voices replaced in the same tick. A release leaves no time in state, and it would need new time fields in the engine's state (02a §1).
- **Reporting a pass after a 250 ms grace:** rejected. In overdub, a cycle's first quarter second would replay a pass late. Late entries go to the next pass's start instead (02a §3, rule 4).
- **A saved, live arm** (`:muted?`'s kind): rejected (§5). **Live's one-armed-track click:** rejected, since lights arm several tracks at once.
- **BLACKOUT's dark as an item:** rejected. The show's clock is restarted, so the dark has no show beats. The take says how it ended, and Q-R1 asks whether replay should go dark there.
- **Changing `loop-inside`** so an empty show keeps its loop: rejected. It would change normalization for every show. A pass sets the length instead (§7.2).
- **Clips for grid timelines and zone-patterned cues:** rejected. A clip can't carry a cue's loop, tracks or zone stage (`services/frame_service.clj:390-403`). The press is kept, and the pass's notice says how many were skipped.
- **Count-in as exactly N bars from the press (Live):** the show's bars would then fall anywhere against the beat squares'. Q-R2 asks.
- **Monitoring by rewriting the cue every tick:** rejected for one set in the render context (§4).
- **Record Quantization's own chooser in the Record menu:** left to PR-Q (01 Q4), which owns the pref.
- **Recording grid clicks, map pads and pattern pads:** R3 (Q-R8). A recorded map switch would move light, an S-1 question of its own.
- **Replace or refactor (rule 12):** refactor in place. `step`, `run-for`, `advance`, the pipeline and the render each gain one input. No module is replaced.

## 10. Lanes and merge order

The decisions in §14 and the contract in §12 come first. After that, lanes for R1:

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| 0 pins | `performance-recording/r1-pins` | §0's checks of T1's fixture, the trigger pin, R1's keys in `docs/RECORDED_SHOWS.md` | §8 R1.1 | T1, Q1 |
| A pure | `performance-recording/r1-pure` | `timeline/recording.clj` | `recording-test`, `recording-property-test` | 0 |
| B clock | `performance-recording/r1-clock` | `show_time.clj`, `show_clock.clj`, `cue_timing.clj`'s `activate-cue`, the `:pass` hand-off in `frame_service.clj` | `show-time-test`, `show-clock-test`, `frame-service-test`, scorecard, contact sheet | A |
| C events | `performance-recording/r1-events` | `events/handlers/recording.clj`, the wrapper in `events/core.clj`, `events/handlers.clj`, `state/domains.clj`, `reset-session`, `:set-track-input` in `model.clj`, `triggers.clj` | `recording-handlers-test`, `triggers-test`, `persistent-test` | A (beside B) |
| D views | `performance-recording/r1-views` | the NEW view ns, `toolbar` and `editor-body` lines, `header.clj`, `perform.clj`, `timeline_cue_editor.clj`, subs | §8 R1.5 | B, C; after PR-Q's Q2 and before PR-T's T2 in the toolbar and header |
| integrate | `performance-recording/r1` | the walk; the full suites once | `recording-walk-test`, 200 seeds | all |

Helper names carry their lane (`a-…`, `b-…`), so two private helpers never merge into one (AGENTS.md "Parallel Agents").

## 11. Safety, the show lock, audience gating and tempo

- **S-1. Light goes only where it went live.**
  - A voice clip carries the target its cue drew to, written out: the cue's own, else its column's, else the show default's, else `:all`. A clip's own target wins over its track's, its folder's and the show's (`routing/targets.clj:150-162`), so an armed track's target or the show's can't move it. The clip's children keep their own targets, and those without one inherit the clip's (`:164-171`), as they did from the cue.
  - Two kinds of voice aren't copied: a cue with zone patterns on (its pictures moved where a clip's can't), and a grid timeline. Recording into a show with its own zone pattern on is refused (Q-R6), because that pattern would move recorded pictures where they never went.
  - `voice-clip-draws-what-the-cue-drew-test` is the proof. No file on AGENTS.md's safety list changes: the render's `:pass` only takes items away. The FX items P1 makes from this path hold point effects only, never a zone pattern or a Map cycle, so they can't move light either (04 §7.9, invariant 9).
- **S-2. BLACKOUT is unchanged.** `wrap-capture` only reads. The pass ends at BLACKOUT's beat, the session ends with it, and its release's `:transport/play` (`vibes/engine.clj:484`) starts nothing. Walk invariant 7, and invariant 8 against the twin world.
- **S-3.** Nothing here replays brighter. That is PR-P's.
- **S-4.** The safety stage is untouched. Recorded clips reach `projector-frame` like any cue.
- **S-5. The show lock.** No `:recording/*` event joins `blocked-events` (`events/show_lock.clj:34`), and the pass write isn't `:timeline/apply-op` either. So with Q-R3's first option, recording works while the lock is on, and the lock's Undo refusal stands. Replace mode then needs PR-T's guarantee (§13) that nothing it replaces is lost. Q-R3 asks.
- **Audience gating.** A voice clip is only ever a cue the vibe picked, so it passed `playable-cells` (`vibes/library.clj:204-214`) against the rig and maps of that moment. A show isn't gated, so if the rig later puts the clip's target in front of the audience, the show plays it there, as it would a clip made by hand. The clip keeps `:allow-audience?` (§0), and Q-R9 asks whether the editor should mark such clips.
- **R-1. Tempo.**
  - A show that follows the BPM records as it is.
  - A locked tempo must equal the BPM to within 0.05 BPM, or Record is refused (§7.1, Q-R4).
  - A chased show is exempt: its beats are the track's, so positions are right whatever the BPM. Only the copied cue's own animation then runs at the show's tempo instead of the BPM's, which matters for long beds and hardly for 1-beat HITs.
  - A tap during a pass changes the rate, and the clock re-anchors (02a §3).
- **Phase.** Record starts a stopped show on a global bar line (§7.1). The show's bars then match the beat squares the performer plays to, and the vibe cues, which glide onto the global beat (`cue_timing.clj:53-61`, `:260-278`), sit on the show's grid. A show started earlier by Play keeps its own phase.
- **What plays while a pass records** (monitoring; it goes to PR-T's "what plays" filter as `:pass`, 03 §5, 04 §12.6):
  - In replace mode, an armed track's main lane is quiet while a pass is open, as Live doesn't play what it records over. The count-in and the pre-roll still play it. In overdub mode it plays.
  - Whatever the pass records as a layer of the vibe, the show's own items of that kind are quiet in either mode, so you see the live one you record: its bed clips while a route takes `:vibe`, its FX items while one takes `:fx` (P1), and a slot's curve while one takes that fader (P2).
  - The live vibe voices always play.
- **After a pass: the live bed and look stay on** while the vibe is current, and BLACKOUT's release turns them on again (`vibes/engine.clj:476-484`). So playing or auditioning the take straight away doubles a recorded bed clip with the live bed. 04's proposed R-8 settles this for the look: a show that plays its own look keeps the live FX set off its frames until a vibe change overrides it. PR-P adds that vibe changes while a pass records that show's look (a route takes `:fx`) don't override it, and that the pass's end clears its `:look` override (04 §7.7). Q-R10 asks whether the bed follows the same rule; its first option would use that same override.

## 12. Contract changes proposed

| # | Item | Change | Effect on the other plans |
|---|---|---|---|
| a | C-1 | `:record` holds `{:input #{…}}` only: `:hit :accent :flash :vibe` (R1), `:fx` (P1), `:fader-1 :fader-2` (P2; 04 §11.8). The arm is session state, `[:recording :armed]`, and it is also Automation Arm (04 Q-P5 A) | PR-T ignores `:record`; PR-P adds its inputs to "Records ▸" |
| b | C-2 | Targets are keywords: `:zone/a`, not `[:zone 0]`. A voice clip's target is never nil (`:all` when nothing set one) | PR-Q's and PR-T's examples |
| c | C-2 | `:recorded` gains `:voice`, `:session` and `:allow-audience?`. Its `:role` is the control that started it, so a bed's is `:vibe`. Copies keep it (03 C-3), for 04's `:cue` pulses. Press items and FX items carry `:recorded {:session :pass}` too | PR-Q's groups work for VIBE (01 §7), and they and 04's also need equal `[:recorded :session]` and `[:recorded :pass]`, so items of different passes never join; PR-P reads `:voice`, and its `fx-items` takes `{:span :beat-offset :session :pass}` |
| d | C-2 | Press items: `:role :vibe` is a vibe change, an instant, at the change (04 §11.1). Each press item has `:recorded {:session :pass}`. A hold carried into the next pass has `:press {:continued? true}`, and that pass's `:pass`. BLACKOUT is no item: the take's `:recorded :ended` says so | PR-P replays a `:vibe` change as the `:vibe` pulse (none when `:from` is nil), and no pulse for `:continued?` |
| e | C-3 | `model/add-take` (03 §12 A) keeps the take map's other keys (`:recorded`). In `:replace`, main-lane content that came from no take is kept as a take first, so nothing is lost while the lock refuses Undo (R-4 extended; 03 §8.2 rows 4–7 cut it) | PR-T |
| f | C-3 | PR-R calls `add-take` only for tracks the pass recorded on (Q-R7). A fader that didn't move is one of those (04 §12.4) | PR-T's rows 4 and 5 stay valid for hand-made calls |
| g | C-4 | As 01 §11 A–D: `model/quantize-items`, the op's `:pass`, PR-R gives `:span` and `:loop?`. `:loop? true` goes only on a pass that covers the whole loop, since a wrap moves a start back by the span. The op's `:clip-ids` are the pass's own items and their copies | PR-Q |
| h | C-5 | Item 3 reads: "Nothing writes app state every tick. Events append to a capture log in session state, once per event; the clock stamps it, samples the recorded faders, and reports a pass at most every 250 ms until it is written." Item 1's path is 02a's: one log, one clock buffer, one report. R1 builds the look changes, the beat offset and the fader samples, which run only while a route takes them. P1 and P2 add the inputs and the item makers (02a §6) | PR-P |
| i | R-2 | "A voice clip starts at the beat of the event that started it": a press, a vibe change, or a solo flash's release. Exactly the same double, and so does a look cell that event switched. Inputs are dated at most 250 ms back | PR-Q's groups (01 §11 F), 04 §7.8 |
| j | R-3 | The label comes from the pass handler's effects (or 03's `op-label`, "Record " plus the take's name). With Q-R5's first option, a pass is two steps when Record Quantization is on | 00 §2's row |
| k | S-1 | Add: no clip for a zone-patterned cue or a grid timeline, and no recording into a show with its own zone pattern on (Q-R6) | none |
| l | 00 §1 | Facts: an empty show can't play (probe 7); BLACKOUT's `:restart` puts a playing show back at 0 (probe 5). R1 hands a `:pass` to `frame_service.clj`'s "what plays" filter, where PR-T and PR-P meet | the integrator |
| m | 04's R-8 | With Q-R10's first option it reads: "A show that plays its own look, or a recorded bed, keeps the live FX set, or the live bed, off the lasers until a vibe change overrides it" | PR-P builds it, beside the look |

## 13. Requirements on other plans

- **PR-T (T1):**
  - Implement C-3 (03 §4) with §12 e.
  - Render `:timeline/offset` (its probe P-9).
  - Lanes don't play (R-5, its P-3), and lane items aren't drawn on their track's main row (its P-8). If they were, R1's takes would draw twice before T2.
  - Copies keep `:timeline/start`, `:role` and `:recorded` exactly (01 §12, 03 C-3).
  - The "what plays" filter (`takes/plays?`, 03 §5, or 04's `playing-items`) takes the render context's `:pass` `{:tracks #{…} :fx? b :slots #{…} :bed? b}` (§11). With no `:pass` it is as T1 has it.
- **PR-Q (Q1):**
  - `model/quantize-items` and the `:quantize` op accept lane items, press items and group clips, as 01 §4 has them.
  - The op's label is "Record Quantization" with `:pass`.
  - PR-Q's Q4 builds the Record Quantization chooser (01 §4).
- **PR-P (P1, P2):**
  - `replay/fx-items` and `replay/automation-items` take 02a §5's inputs (04 §7.8) and return items without `:track-id`, which `add-take` sets. A pass can change vibes, so `fx-items` takes each change's `:vibe` (and name) from the change, not one `:vibe` for the pass.
  - P1 adds the `:fx` input and the `fx-items` call; P2 adds the fader inputs and the `automation-items` call. Both go through R1's path (02a §6), not a second one.
  - `timeline.replay` mustn't require `timeline.recording`, which requires it from P1 on.
  - Press items mean what §12 d says. R-8 covers the bed if Q-R10 says so (§12 m).

## 14. Questions for the owner

00 §7's questions 2–5 are refined here as Q-R8, Q-R1, Q-R4 and Q-R3.

1. **Q-R1. BLACKOUT while recording** (00 Q3).
   - **The pass ends at BLACKOUT and is kept; its takes say so; replay doesn't go dark (Recommended).** S-2 stands, and nothing records after the release.
   - **The same, and replay goes dark where the take ends,** until the track's next clip. That is PR-P's, and it can only darken.
   - **Throw the pass away.**
2. **Q-R2. How Record starts a stopped show.**
   - **At the cursor's bar, on the next bar line of the beat squares, then N count-in bars (Recommended).** The show's bars match what you play to, and the wait is 0–4 beats plus N bars.
   - **Live's way:** exactly N bars after the press, wherever that falls. The show's bars may sit 1–3 beats off the beat squares'.
3. **Q-R3. Record while the show lock is on** (00 Q5).
   - **Yes, with replace keeping what it replaces as a take (Recommended).** Undo stays refused, as now (§11).
   - **Yes, but overdub only while locked.**
   - **No:** Record is refused while locked.
4. **Q-R4. Tempo** (00 Q4).
   - **Refuse when a locked tempo isn't the BPM, and allow shows the CDJs or timecode drive (Recommended).**
   - **Set the BPM to the show's locked tempo while recording,** and put it back after.
   - **Record anyway.** A beat-synced cue in a long clip then drifts against the show's grid.
5. **Q-R5. Record Quantization and Undo** (01 Q-1).
   - **Its own undo step after the take, as in Live (Recommended).** One Undo gives you what you played.
   - **Part of the pass's one step.** What you played isn't kept.
6. **Q-R6. A show with its own zone pattern on.**
   - **Refuse to record into it (Recommended).**
   - **Allow it.** The pattern then moves recorded pictures to places the vibe never sent them (needs your yes, AGENTS.md "Safety Stage").
7. **Q-R7. A pass in which a track recorded nothing.**
   - **It leaves that track alone (Recommended).** A quiet cycle in a loop doesn't wipe the last good one before comping (T2) exists.
   - **It records silence, as Live does:** in replace mode the main lane is cleared over the pass.
8. **Q-R8. What a pass records** (00 Q2).
   - **The five vibe controls in R1: HIT, ACCENT, FLASH, VIBE with its bed, and BLACKOUT's end of the pass (Recommended).** Grid clicks and the map and pattern pads come in R3.
   - **Every cue start from R1 on.**
9. **Q-R9. Recorded clips that could now reach the audience** (the rig changed after the take).
   - **The editor marks them, and they play as any show clip does (Recommended).**
   - **No mark.**
   - **The show skips them when it plays.** That adds an audience check to the render.
10. **Q-R10. The live bed after a pass** (04 §11.9 asks it beside R-8).
    - **A show that plays a recorded bed keeps the live bed off the lasers, as R-8 keeps the live look off, until a vibe change overrides it (Recommended).** Playing a take back right after recording shows it as recorded. Re-Enable Automation gives the show its bed back. PR-P builds it.
    - **Both play.** You stop the live bed by changing to a vibe without one; BLACKOUT's release brings it back.
    - **Stop (the transport's) also stops the vibe's bed.** That changes live state after recording.

## 15. Phases

- **R1 · Record** (L, the six steps of §8):
  - R1.1, the pins;
  - R1.2, `timeline.recording` and its tests;
  - R1.3, the clock and render (`:at-global-beat`, playing past the end, the recording step with its look and fader capture, the `:pass` hand-off, the scorecard metric and contact sheet);
  - R1.4, events and state (the domain, `wrap-capture`, the handlers, `:set-track-input`, `{:type :record}`, `reset-session`);
  - R1.5, the views (Record and its menu, Arm and Records ▸, the overlay, the count-in, F9, ● REC);
  - R1.6, the walk.
  - **Done when** §8's R1 tests pass, the 200-seed sweeps of `RECORD_FUZZ` and `RECORD_S1_FUZZ` pass, the scorecard holds, kondo and the reflection check are clean, the contact sheets are named in the as-built note, and the full unit and UI suites pass once on the merged tree.
- **R2 · Capture** (M). The always-on log and global stamps (02a §6); `:recording/capture` and `timeline-record-capture`; a learnable `{:type :capture}`. Capture takes what was played since the last 2 bars without a press, up to the window, and writes it on the armed tracks as one take ("Capture"):
  - With the show playing, each entry lands at the show's beat for its global beat, at the offset between the two clocks now (one tempo, R-1).
  - With the show stopped, the phrase lands at the cursor's bar, keeping its place in the global bar.
  - The BPM is never changed: the global clock is the tempo you played to, so there is nothing to detect (Live's tempo detection, 19.10.1, has no counterpart).
  - **Done when** `recording-test/capture-…` and `recording-handlers-test/capture-…` (playing, stopped, empty window, the window's end) pass, and the walk gains Capture steps.
- **R3 · More inputs** (M, Future, if Q-R8 asks for it): grid clicks as voice clips from their cells, and the map and pattern pads after an S-1 decision of their own. **Done when** its plan amendment's tests pass.
