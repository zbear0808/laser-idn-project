# Performance recording, PR-R: Record

**Status:** Ready (2026-12-03: §14 answered; R1 starts once T1 and Q1 are in)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/T1 (`model/add-take`, `takes/reusable-take`, `:timeline/offset`, the "what plays" filter, take lanes that don't play), performance-recording/Q1 (`model/quantize-items` with `:pass`, the `:quantize` op)   **Supersedes:** none   **Related findings:** r08 #15 "record and re-time loops", r07 #9 and #10 (`plans/2026-11-21-live-performance-ux/research/`), design G's KEEP (`plans/2026-11-21-live-performance-ux/designs/G-light-drum.md:15`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md`, "01" `01-quantize.md` (PR-Q), "03" `03-takes-and-comping.md` (PR-T) and "04" `04-replay-and-automation.md` (PR-P), all in this folder. Ids in the examples are short names, as in 00. The capture path's detail is in `02a-capture-path.md` (02a).

## Start here

**This plan is tier 2:** it adds saved keys to shows and a saved trigger-map action, and it touches BLACKOUT, the show lock and audience gating (planning guide, tier 2, items 1 and 5). **So, first, a question for you: must files, add-ons or bridges made before this change still work?** Answered with the proposal (2026-12-03, by this folder's rule): yes for files, and nothing else is touched (§0).

**What you get in R1:**
- In the show's editor, you arm tracks, and each track records the roles you give it: HIT, ACCENT, FLASH, VIBE (the bed and the vibe's changes) and BLACKOUT (the dark). **Add performance tracks** makes one track per role, armed.
- You press **Record**: the editor's button, F9 there, or a control you learn (a MIDI key, OSC `/record`). Record waits for the next bar line of the beat squares, then counts in N bars (None, 1, 2 or 4). Then it starts the show at the cursor's bar and records from the cursor. Play never counts in.
- You play the five controls on a controller, the keyboard or the Perform tab's pads. Each cue a press played becomes a clip on its role's track, a copy of the cue, with the press kept beside it as a press item (D-1). The clips grow in the editor while you play.
- Stop or Record again ends the pass. It becomes a take on each armed track it recorded into, in one undo step (Q-R7). With the loop on, every cycle is a pass and a take (D-2). Overdub keeps what the tracks had; replace (the default) takes its place.
- BLACKOUT doesn't end the pass (Q-R1). The output goes dark at once, as always, the show keeps its place undrawn, and the pass records the dark as a BLACKOUT item. Its release brings the show and the vibe back.
- You can record against a show the CDJs or timecode drive: each stretch the deck plays is a pass, on the track's own beats.
- Later, through the same Record and the same arm: the vibe's look (P1) and the two faders (P2), each on a track whose input takes them (04).
- R2, Capture: keep what you played without pressing Record, and put it into the show afterwards.

**What couldn't work as 00 was first written** (`d22c700a`; §12 has the changes, all now in 00 §1, §4 and §5):
1. **An empty show can neither play nor keep a loop.** Its run ends on its first tick (probe 7), and `loop-inside` switches its loop off (probe 1, `timeline/model.clj:768-769`). So 00 §1's "loop recording into an empty show must keep its loop" can't hold without changing normalization for every show. Instead, a show plays on past its end while a pass records. Then the take's span gives the show its length, through 03's `content-end` (Q-T4 a) or a `:timeline/length` the pass writes (§7.2), and a loop can be switched on.
2. **An event's own undo label is ignored by `:timeline/apply-op`:** the op's label wins (01 probe 1, `events/handlers/history.clj:434`). R-3's "Record Take 3" comes from the pass handler's own effects (§6).
3. **Replace under the show lock could lose light for good.** In C-3 and 03's `add-take` (§8.2, rows 4–7), replace mode cuts main-lane clips that came from no take out of the pass's span, and the lock refuses Undo. PR-T must keep such clips as a take (§13).
4. **00's C-2 example target `[:zone 0]` isn't a target.** A target is a keyword or a sorted vector of them (`routing/targets.clj:25-38`), so it should read `:zone/a`. 01 and 03 copied it.
5. **C-3's and C-4's functions live in `model`, not in new namespaces** (03 §12 A, 01 §11 A), because of a require cycle. R1 calls `model/add-take` and `model/quantize-items`.

**Answered (2026-12-03):** §14. Q-R1 changed: BLACKOUT stays inside the pass, which records the dark. Q-R2 is as recommended, with a count-in that is Record's only. Q-R3 is yes. Q-R4–Q-R10 are as recommended.

**Next is:** R1, once T1 and Q1 are in (§12 is folded into 00 §4 and §5). Read §4's workflow, 02a §1–§4 and §7.2 first.

## 0. The frozen contract (tier 2)

**Saved, as show content** (undoable, in `content.edn` under `[:chains :shows]`, `state/persistent.clj:84-90`). Every key is optional (R-6):

```clojure
;; a leaf track's input (NEW: C-1 reserves :record)
{:id t-hit :type :track :name "HIT" :color "#E67E22" :record {:input #{:hit}}}
;; roles: :hit :accent :flash :vibe :blackout (R1); :fx, the vibe's look (P1), and :fader-1 :fader-2 (P2), 04 §11.8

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

;; the dark (NEW :blackout type): from BLACKOUT on to its release, while a pass recorded (02a §2 has the rule)
{:type :blackout :timeline/start 12.0 :timeline/duration 2.0 :recorded {:session rec-1 :pass 1}}
;; a span, cut like a clip, not a mark; no light of its own; at replay it darkens its show's own frames (04)

;; a take (C-1's, PR-T's map), with how its pass went
{:id k1 :name "Take 1" :spans [[8.0 16.0]] :recorded {:session rec-1 :pass 1 :ended :stop}}
;; :ended is one of :wrap :jump :stop :punch-out :paused
```

**Saved with the show's input bindings** (`[:config :input :trigger-map]`, show content, `state/history.clj:24-26`): the action `{:type :record}` (**NEW**), for example `{{:source :osc :id :record} {:type :record}}`. An older build plays nothing for it: `action-event`'s `case` has no branch for it (`events/handlers/triggers.clj:162-187`).

**Not saved:** everything under `[:recording]`, the arm included (§5).

**Pins, committed first (R1.1):**
- `laser-show.routing.legacy-shows-test`'s golden (`test/laser_show/routing/legacy_shows/golden.edn`, committed already) must stay byte for byte: shows from before play as before.
- The shared fixture `test-resources/recorded-shows/recorded-show.edn`, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. T1 commits it first, holding every C-1 and C-2 key, this plan's `:record` input, take `:recorded`, press markers and `:blackout` item included (03 §9). R1.1 checks that it holds every key above, rather than adding a second fixture.
- `triggers-test/unknown-action-plays-nothing-test` (**NEW**, `test/laser_show/events/handlers/triggers_test.clj`): a binding `{:type :record}` plays nothing in today's code. This is what an older build does with a newer show.

**The contract doc** is `docs/RECORDED_SHOWS.md`, which T1 writes. R1 adds `:record`, the take's `:recorded`, the press markers and the `:blackout` item to it if T1 left any out.

**Version:** none: 00 §7 #1 is answered "No" (2026-12-03, "I don't care about backward compatibility"). No key changes meaning, and the trigger action is ignored by older builds. An older build also draws nothing for a `:blackout` item (an unknown type renders nothing, `services/frame_service.clj:316`), so it plays the dark's span lit. That is accepted under that "No".

## 1. Current behaviour (file:line)

- **Vibe presses** are pure events: `:vibe/press` and `:vibe/release` (`events/handlers/vibes.clj:227-228`) come from a pad (`:77-79`) or an input with `:input-time` (`events/handlers/triggers.clj:120-134`). `vibes/engine.clj` plays them: `press` (`:498`) and `release` (`:540`). Each voice is `{:cell :run :mode}` by role in `[:vibe-runtime :voices]` (`state/domains.clj:132`), and its run id is made from the press's time (`vibes/engine.clj:57-65`). A voice ends when its intent leaves `[:playback :active-cues]`: on release (`:336-358`), when the next press replaces it (`:324`), on a decay's end (`show_time.clj:356-359` reports it, `events/handlers/timing.clj:176` removes it), on a solo flash (`:407-418`), on a vibe change (the bed, `:198-211`), with release-all (`:574`), the watchdog (`:527`) or BLACKOUT (`:485-490`). Presses pulse `[:playback :pulses]` (`:137-149`).
- **BLACKOUT** stops every voice and the look, and dispatches `:transport/stop` (`:471-490`). That stops the transport and asks for a `:restart` (`events/handlers/timing.clj:102-111`), which resets every run, the show's too (`animation/show_time.clj:129-131`), so it **puts a playing show back at beat 0** (probe 5). The output is dark only because nothing is drawn while `[:playback :playing?]` is false: `tick!` renders no cue then (`services/show_clock.clj:310-312`), and an engine draws a show frame only while the snapshot plays (`backend/multi_engine.clj:211`). The engine-inputs' `:blackout?` darkens only the test pattern (`backend/multi_engine.clj:82`, `:205-206`, a safety-list file this plan doesn't touch). While the transport is stopped the show's run keeps advancing undrawn. BLACKOUT's release plays the transport again (`vibes/engine.clj:484`, `events/handlers/timing.clj:78-83`). Meanwhile the toolbar's Play sets `:playing?` (`timing.clj:83`), and so does starting a cue (`animation/cue_timing.clj:350`): either draws what is held. The editor's Play doesn't, for a show already in play (`events/handlers/timeline.clj:411-418`). The `{:type :blackout}` trigger action is a plain `:transport/stop` (`events/handlers/triggers.clj:173`).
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

Nothing turns what the vibe engine played into show content, and two pieces of knowledge sit in different places. The event side knows *what* each press did and *when*. Only the show clock knows *where the show was* at that moment: its loop wraps, the seeks and restarts it applies, a deck's jumps. A show is also never started on the global clock's bars, so presses played to the beat squares land off its grid. An empty show can't run at all. And BLACKOUT's restart would throw away the place of a show that was recording.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| the pipeline wrappers (`events/core.clj:924-966`) | `wrap-capture` joins them, just outside `wrap-show-lock` (02a §2) |
| `show-time/step`, `reconcile-runs`, `run-for`, `advance`, `pending-reports`, `due-reports` (`animation/show_time.clj:385`, `:183`, `:161`, `:198`, `:337`, `:362`) | the clock's recording step, the start on a global beat, playing past the end, resent reports |
| `:show-clock/read` (`events/core.clj:510-525`) | Record reads the global beats to work out its start, as the map pads do |
| `zone-maps/switch-at`, `press-beats`, `beats-per-bar` (`routing/zone_maps.clj:121`, `:135`, `:113`) | the bar a start lands on, with the input's age taken off |
| `cue-timing/activate-cue` (`animation/cue_timing.clj:336`) | the show's intent, gaining `:at-global-beat` |
| `toggle-blackout` (`vibes/engine.clj:471-490`), `handle-transport-stop` (`events/handlers/timing.clj:102-111`), `apply-request` (`animation/show_time.clj:122-138`) | BLACKOUT's stop, which while a session exists asks for a restart that keeps the recorded show and the global clock (§11 S-2) |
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
2. **Arm.** Either use Record ▸ **Add performance tracks** (one undo step), which adds a folder "Performance" holding HIT, ACCENT, FLASH, VIBE and BLACKOUT with those inputs, all armed. Or right-click a track ▸ **Records** ▸ a role, then press its **●** Arm button. Arm toggles each track on its own (not Live's one-at-a-time), and it is session state. BLACKOUT gets its own track rather than riding on VIBE's: its dark darkens the whole show, so you comp, mute or delete it apart from the vibe's changes.
3. **Choose** count-in (None, 1, 2 or 4 bars), Overdub and Punch in Record ▸. Record Quantization is PR-Q's (01 §4 Q4).
4. **Record.** Record waits for the next bar line of the beat squares and counts in N bars (none with None). The readout counts down ("-1.3"), and the beat squares count with it. Then the show starts at the cursor's bar, on that global bar line, and recording starts at the cursor. Only Record counts in: Play starts as it does today.
5. **Play** with a controller (MIDI, OSC), the keyboard (its bindings work in the editor's window), or the Perform tab's pads (in the main window beside it). The overlay draws each clip and press as it grows, and the dark as a black band. The Perform tab's header shows **● REC** and the show's name.
6. **End the pass:** Record again (punch out, and the show plays on), or Stop or Space (the show stops). BLACKOUT doesn't end it: the output goes dark, the show keeps its place undrawn, and the release brings it back with the vibe. With the loop on, each cycle is written as it ends. Undo takes a take back, unless the show lock is on.

### Namespaces

- `laser-show.timeline.recording` (**NEW**, pure; it requires `timeline.model`, `timeline.takes`, `routing.targets`, `animation.chains` and `animation.cue-chains`, and from P1 on `timeline.replay` (04)):
  - `capture-entries [before after event seq]`: the log entries for one event, the look set's included (02a §2).
  - `stamp [rec-runtime entry o now-ms]`: an entry's `{:beat :pass}` (02a §3).
  - `clock-step [rec-runtime state before after {:wall-ms :now-ms :bpm :faders}]` → `[rec-runtime' reports]` (02a §4, fader samples included).
  - `start-plan [state show-id clock opts]`: the intent, the session and the refusals for Record (§7.1).
  - `pass-takes [session log report]` → `{track-id {:take {…} :items […]}}` (02a §5, §7.2).
  - `voice-clip [entry start end offset]`: a voice clip.
  - `pass-quiet [session rec-runtime]`: what a pass quiets in its show (§11): `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}`, or nil.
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
- `laser-show.animation.cue-timing` `activate-cue` (`:336-351`): an optional `:at-global-beat` in the intent. In the dark, `:recording/start` puts `[:playback :playing?]` back to false after it (§7.1, S-2).
- `laser-show.vibes.engine` `toggle-blackout` (`:471-490`): its stop is `{:event/type :transport/stop :reason :blackout}` (`:490`). Nothing else in the engine changes.
- `laser-show.events.handlers.timing` `handle-transport-stop` (`:102-111`): while `[:recording :session]` exists and has no `:stop` (counting in or recording), a stop whose `:reason` is `:blackout` asks for `{:id … :keep #{(:key session) :global}}`. Every other stop, and every stop with no such session, asks for the restart it asks for today. The pending map and pattern switches land at once either way, as today (`:110-111`).
- `laser-show.animation.show-time` (existing):
  - `apply-request` (`:122-138`): `:restart` resets every run but those whose `:cell` is in `:keep`, and the global clock unless `:keep` holds `:global`. A request with no `:keep` does exactly what it does today.
  - `reconcile-runs` and `run-for` (`:161-194`): an intent with `:at-global-beat G` has no run until the global clock, run on to now-ms, reaches G. Its run then starts at `start-beat + (global − G)`, so its beats sit on the global grid.
  - `advance` (`:198-212`): while the recording runtime has a pass open or unwritten on a key whose show doesn't loop, that show gets `{:length nil}` from `timeline-cfg`, so it plays past its end.
  - `step` (`:414-425`): calls `recording/clock-step` last, with the runtime from before the step, and adds its reports.
  - `initial-runtime` (`:54-69`): gains `:recording nil`.
  - The snapshot doc (`:534-547`) names `:recording`.
- `laser-show.services.show-clock` (existing):
  - `tick!` (`:269-330`): reads the wall clock once, and passes `{:wall-ms :faders}` in `step`'s inputs (the faders from `:283-285`). It shares that wall-clock read with `engine-inputs` (`:323`) and `vibe-step` (`:241`). It publishes `(:recording runtime)` in the snapshot.
  - `render-cue` (`:82-100`): for the recorded key, while `pass-quiet` gives a value, assocs it as `:pass` into the render context.
- `laser-show.services.frame-service` `generate-frames-by-zone` (`:465-478`): hands the render context's `:pass` to PR-T's "what plays" filter (03 §5 `takes/plays?`; 04 §12 asks for `playing-items [cue {:audition :pass}]`). Items on `:tracks` don't play, nor `:fx` items while `:fx?`, nor `:automation` items of `:slots`, nor bed clips (`[:recorded :voice] :bed`) while `:bed?`, nor `:blackout` items while `:blackout?`.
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
    - `recording-overlay`: an `ext-clock-redraw` canvas, `timeline-record-overlay`. Its user-data is the session's routes, the pass's log entries and the rows. It draws each entry's rectangle from the snapshot's stamps, growing to the playhead while it is open, and a red band over the recorded span. The dark is drawn as a black band on the BLACKOUT rows. In replace mode it hatches the quieted rows.
  - `timeline_editor.clj`:
    - `toolbar` (`:674`): `record-controls` after `timeline-stop` (`:700-702`).
    - `editor-body`: the overlay over the lanes, beside `overlay-canvas` (`:553`).
    - `redraw-readout!` (`:598`): the count-in as negative bars while the snapshot's `:recording :state` is `:count-in`.
  - `header.clj`:
    - `header-row` (`:174`): `timeline-track-arm-<idx>` before Mute. It is disabled with no input, and while a session records. Its id uses today's row index. T2 renumbers every header id by the row's `:index` (03 §5), so ids don't shift when take lanes show, and moves Arm's with the rest.
    - `context-menu` (`:51`): "Records ▸" with HIT, ACCENT, FLASH, VIBE and BLACKOUT check items. P1 adds Look and P2 adds Fader 1 and Fader 2: Automation Arm is this arm (04 Q-P5 A).
  - `timeline_cue_editor.clj` (`:139-169`): F9 → `:recording/toggle`, claimed as Space is.
  - `views/tabs/perform.clj` `header` (`:97-159`): `vibe-rec`, "● REC · <show>" (or "COUNT-IN"), from `subs/recording-status`.
- `laser-show.subs` (**NEW** subscriptions):
  - `recording-status`: `{:state :show-id :name}` or nil.
  - `armed-tracks [show-id]`: a set.
  - `recording-entries [show-id]`: the session's log, for the overlay.
  - `recorded-audience-clips [show-id]` (Q-R9): the ids of the show's voice clips that have `:allow-audience? false` and now pass `library/audience-cue?` (`vibes/library.clj:132`). The lane canvas marks them, and they play as any clip does.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:recording :settings]` `{:count-in 1 :overdub? false :punch? false}` | session state (New and Open keep it, as timeline prefs) | `:recording/set-option` | no / no |
| `[:recording :armed]` `{show-id #{track-id}}` | session state | `:recording/arm`, `:recording/add-performance-tracks` | no / no; New and Open clear it |
| `[:recording :session]` `{:id :show-id :key :mode :count-in :punch? :quantize :routes {role #{track-id}} :start {…} :open {run voice} :open-look {cell {:chain :by}} :dark? b :master-cell :stop {:t :why}}` | session state | `:recording/start` makes it (`:dark?`: BLACKOUT on and the transport stopped); `wrap-capture` sets `:stop` and `:master-cell`; `:recording/pass-ended` carries `:open`, `:open-look` and `:dark?` (BLACKOUT still on at the pass's end) forward, and with `:last?` removes it, as does `:recording/session-ended` | no / no |
| `[:recording :log]`, `[:recording :next-seq]` | session state, changed per event, never per tick (02a §2) | `wrap-capture` appends; `:recording/pass-ended` drops a written pass's entries | no / no |
| `[:recording :written]` `#{[session pass]}` | session state | `:recording/pass-ended` | no / no |
| the intent's `:at-global-beat` at `[:playback :active-cues [:show id]]` | app state, the playback domain | `:recording/start` | no / no |
| the restart request's `:keep` at `[:playback :requests :restart]` | app state, the playback domain | `handle-transport-stop`, for BLACKOUT's stop while a session exists | no / no |
| track `[:record :input]` | document | the `:set-track-input` op, `:recording/add-performance-tracks` | yes / yes |
| voice clips, press items, `:blackout` items, FX and automation items (P1, P2), takes' `:recorded`, an extended `:timeline/length` | document | `:recording/pass-ended`, through `model/add-take` and `apply-op` | yes / yes: one step per pass |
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
| `:recording/add-performance-tracks {:show-id}` | **NEW** | `timeline-record-add-tracks` | yes: `:add-folder`, 5 × `:add-track`, `:set-track-color` and `:set-track-input` through `model/apply-op`, written once; "Add Performance Tracks" |
| `:recording/set-option {:key :value}` | **NEW** | the Record menu | yes |
| `:recording/pass-ended {…}` | **NEW** | `recording/clock-step`'s reports, sent by `show-clock/tick!` (`services/show_clock.clj:329`) | yes (§7.2). Its effects carry `:history/description`, so its label wins (`events/handlers/history.clj:434`). It never carries `:source-trigger` (`:432`), so a pass recorded from a learned control still gets its undo step |
| `:timeline/apply-op {:op :quantize … :pass …}` | event exists (`events/handlers/timeline.clj:162`); the op is PR-Q's | `:recording/pass-ended`'s `:dispatch`, when the session's `:quantize` is set (its own step, Q-R5) | yes; "Record Quantization" (01 §4) |
| `:recording/session-ended {:session}` | **NEW** | `recording/clock-step`'s reports | yes |
| `:recording/capture {:show-id}` (R2) | **NEW** | `timeline-record-capture` (NEW, R2) and `{:type :capture}` bindings | yes; through `:show-clock/read` |
| `:input/start-learn {:target-action {:type :record}}` | exists (`events/handlers/input.clj:417`) | `timeline-record-learn` | yes |
| `:transport/stop {:reason :blackout}` | the event exists (`events/handlers/timing.clj:102-111`); `:reason` is **NEW** | BLACKOUT on (`vibes/engine.clj:490`) | yes: while a session exists, its restart request keeps the recorded show and the global clock (§4, S-2). `wrap-capture` doesn't end the session for it |
| `:transport/stop` (no `:reason`), `:transport/play` | exist | the toolbar's Stop, `{:type :stop-all}` and `{:type :blackout}` bindings (`events/handlers/triggers.clj:172-173`); BLACKOUT's release (`vibes/engine.clj:484`) | yes: a stop with no `:reason` ends the session, even during BLACKOUT. A play during BLACKOUT closes the log's dark (02a §2); otherwise play changes nothing in the session |
| `:vibe/press`, `:vibe/release`, `:vibe/select`, `:vibe/release-all`, `:vibe/advance`, `:show-clock/cue-ended`, `:timeline/stop`, `:timeline/pause`, `:grid/trigger-cell` | exist (02a §2 lists their dispatchers) | unchanged: `wrap-capture` watches what they leave | yes |
| effects | `:show-clock/read` and `:dispatch` exist (`events/core.clj:1090`, `:1085`); none is added | | |

## 7. Data examples and invariants

### 7.1 Record starts

Record, and only Record, counts in: it waits for the next bar line of the beat squares, then counts N bars (None, 1, 2 or 4), and starts the show on the bar line that ends the count. Play starts as it does today (`handle-play`, `events/handlers/timeline.clj:403`), with no count-in.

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
| stopped, BLACKOUT on | 63.4 | 0 | 8.0 | as the first row, but `[:playback :playing?]` stays false: the show counts in and runs undrawn until BLACKOUT's release plays the transport | at 8.0, in the dark (`:dark?`) |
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
- A folder "Performance" holds `t-hit` (`:record {:input #{:hit}}`) and `t-vibe` (`#{:vibe :blackout}`: here one track takes both, where Add performance tracks gives BLACKOUT its own, §4). Both are armed, in replace mode, with Record Quantization off.
- Vibe v1 "Groove": HIT is `[2 0]` "Hit 2" (`:target :zone/a`), `:decay` 1.0. Its bed is `[0 1]` "Pad", with no target, in column 0, whose default is `:zone/b`. It plays as run r0, 37.25 beats into its own time.
- Vibe v2 "Drive": its bed is `[1 1]` "Wash", with no target anywhere, so `:all`.

**The pass:** Record at global 63.4 with N = 0 starts the show at 8.0 on global 64.0, at wall 100300. The log and stamps are 02a §2's and §4's:
- a HIT tap at 8.5 (held to 8.62), whose decay ends at 9.536;
- a VIBE tap that changes v1 to v2 at 10.2;
- BLACKOUT at 12.0, which stops the bed, while the show counts on undrawn;
- BLACKOUT's release at 14.0, which brings back v2's bed as a new run, r3;
- Stop at 16.0, which ends the pass.

The report is 02a §4's (`:span [8.0 16.0] :ended :stop :last? true`).

The handler's `pass-takes`:

```clojure
{t-hit  {:take {:id k1 :name "Take 1" :span [8.0 16.0] :mode :replace
                :recorded {:session rec-1 :pass 1 :ended :stop}}
         :items [{:id v1 :type :group :name "Groove · Hit 2"
                  :items [{:id i1' :type :preset :preset-id :circle}]   ; chains/deep-copy-items of the cue's items
                  :target :zone/a
                  :timeline/start 8.5 :timeline/duration 1.036
                  :recorded {:role :hit :voice :hit :cell [2 0] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}
                 {:id p1 :type :press :role :hit :timeline/start 8.5 :timeline/duration 0.12
                  :press {:src :input :vibe v1} :recorded {:session rec-1 :pass 1}}]}
 t-vibe {:take {:id k2 :name "Take 1" :span [8.0 16.0] :mode :replace
                :recorded {:session rec-1 :pass 1 :ended :stop}}
         :items [{:id b1 :type :group :name "Groove · Pad" :items [...] :target :zone/b
                  :timeline/start 8.0 :timeline/duration 2.2 :timeline/offset 37.25     ; open at the pass's start
                  :recorded {:role :vibe :voice :bed :cell [0 1] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}
                 {:id c1 :type :press :role :vibe :timeline/start 10.2 :timeline/duration 0.0625
                  :press {:to v2 :from v1 :src :pad} :recorded {:session rec-1 :pass 1}}
                 {:id b2 :type :group :name "Drive · Wash" :items [...] :target :all
                  :timeline/start 10.2 :timeline/duration 1.8                            ; BLACKOUT stopped it at 12.0
                  :recorded {:role :vibe :voice :bed :cell [1 1] :vibe v2 :session rec-1 :pass 1 :allow-audience? false}}
                 {:id d1 :type :blackout :timeline/start 12.0 :timeline/duration 2.0     ; the dark
                  :recorded {:session rec-1 :pass 1}}
                 {:id b3 :type :group :name "Drive · Wash" :items [...] :target :all
                  :timeline/start 14.0 :timeline/duration 2.0                            ; back at the release; cut at the Stop
                  :recorded {:role :vibe :voice :bed :cell [1 1] :vibe v2 :session rec-1 :pass 1 :allow-audience? false}}]}}
```

**The write**, in one handler:
- one `model/add-take` per track (03 C-3), in order. Both takes are named "Take 1": 1 + the highest take number among the pass's tracks, so one pass has one name (03 §13). Each take gets a fresh id. A pass that isn't a loop cycle may reuse a take found by `takes/reusable-take` (Live's reuse, 21.3); a loop cycle never does.
- `{:op :show-takes :track-id t :shown? true}` for each recorded track: a live field, so it adds no undo step (03 §13);
- the show written once;
- `{:history/description "Record Take 1"}`. That is 03's `op-label` for `:add-take` too, "Record " plus the take's name.
- `:timeline/length` is unchanged, because 16.0 < 32.
- `[:recording :written]` gains `[rec-1 1]`, and since `:last?`, the session is removed.
- The log keeps only the entries of passes not yet written.

**The show after it** (C-3's copies on the main lane; ids short):

```clojure
{:tracks [{:id t-intro …}
          {:id f-perf :type :group :name "Performance"
           :items [{:id t-hit :type :track :name "HIT" :color "#E67E22" :record {:input #{:hit}}
                    :takes [{:id k1 :name "Take 1" :spans [[8.0 16.0]] :recorded {:session rec-1 :pass 1 :ended :stop}}]}
                   {:id t-vibe :type :track :name "VIBE" :color "#2EAD8F" :record {:input #{:vibe :blackout}}
                    :takes [{:id k2 :name "Take 1" :spans [[8.0 16.0]] :recorded {…}}]}]}]
 :items [{:id m-intro … :timeline/start 0.0 :timeline/duration 32.0}
         {:id v1 … :track-id t-hit :take-id k1}  {:id p1 … :track-id t-hit :take-id k1}
         {:id v1c … :track-id t-hit :take/source {:take-id k1 :item-id v1}}
         {:id p1c … :track-id t-hit :take/source {:take-id k1 :item-id p1}}
         {:id b1 … :track-id t-vibe :take-id k2}  {:id c1 …}  {:id b2 …}  {:id d1 …}  {:id b3 …}
         {:id b1c …} {:id c1c …} {:id b2c …} {:id d1c …} {:id b3c …}]}
```

**With Record Quantization 1/16** (`:quantize 0.25`, read at Record's start from 01's pref), as its own step (Q-R5): after the write, `{:dispatch {:event/type :timeline/apply-op :show-id s1 :op {:op :quantize :clip-ids #{v1 p1 b1 c1 b2 d1 b3 v1c p1c b1c c1c b2c d1c b3c} :grid 0.25 :amount 1.0 :starts? true :ends? false :pass {:span [8.0 16.0] :loop? false}}}}` follows. `:clip-ids` holds the pass's own lane items and their copies, found by `:take/source :item-id`. It never holds an overdub take's copies of older content (03 Q-T2, §13). That is a second step, "Record Quantization": c1 and b2 move to 10.25 together (same track, lane, start, role `:vibe`, session and pass). v1 and p1 stay at 8.5, and d1 and b3 already sit on the grid. With Record Quantization on, Q-R5 makes it a second undo step. A single step would instead run `model/quantize-items` on each track's items before `add-take`, with the same opts.

**With a Look track** (`:record {:input #{:fx}}`, P1): suppose v1's FX set had `[4 1]` on when Record started. The vibe change at 10.2 switched it off and v2's `[5 1]` on. BLACKOUT switched `[5 1]` off at 12.0, and its release switched it on again at 14.0. Then `replay/fx-items` gets:
- `[{:beat 8.0 :on {[4 1] <chain>} :vibe v1} {:beat 10.2 :off #{[4 1]} :on {[5 1] <chain>} :vibe v2} {:beat 12.0 :off #{[5 1]}} {:beat 14.0 :on {[5 1] <chain>} :vibe v2}]`;
- `{:span [8.0 16.0] :beat-offset 56.0 :session rec-1 :pass 1}`.

A pass can change vibes, so each change names its own vibe (§13 asks 04 for that). It gives three FX items, `[8.0 10.2)` and `[10.2 12.0)` and `[14.0 16.0)`, each with `:recorded`'s `:session` and `:pass`, which go through `add-take` on the Look track (04 §7.8). The second starts at 10.2, the same double, session and pass as c1, so they are one Quantize group (04 §7.8). `:beat-offset` holds for the whole pass, because BLACKOUT's restart kept the global clock (S-2).

**An empty show** (no items, no length): the same pass gives the same takes.
- With 03's Q-T4 (a), the show's length counts the takes' spans, so it becomes 16 with no key written.
- Otherwise the pass sets `:timeline/length` 16.0 (`:set-length` with `:snap? false`, `timeline/model.clj:700-702`, `:809`).
- A show with an explicit `:timeline/length` that the pass ran past has it raised to the span's end; one the pass ends inside keeps it.

### 7.3 Passes in a session

| Show, settings | What happens | Passes (`:ended`) |
|---|---|---|
| no loop; Record from 8.0 | Stop at 20.3 | `[8.0 20.3]` `:stop` |
| loop `[16 24)` on; Record, cursor at 18.0 | two wraps, then Stop at 19.0 | `[18 24]` `:wrap` (`:loop? false`: it isn't the whole loop), `[16 24]` `:wrap` (`:loop? true`), `[16 19]` `:stop` |
| same, Overdub | the same, with each pass's take added to the main lane, which replays it from the next cycle on | the same three takes |
| loop on; Record while playing at 21.5 | wrap; BLACKOUT at 17.0, released at 19.0; Stop at 20.0 | `[21.5 24]` `:wrap`, then `[16 20]` `:stop` holding a `:blackout` item `[17 19)`; the show counted on in the dark, so the release found it at 19.0 (S-2) |
| loop `[16 24)` on, recording | BLACKOUT at 22.0, released at 18.0 in the next cycle | `[16 24]` `:wrap` holding `:blackout` `[22 24)`, then `[16 …]` holding `:blackout` `[16 18)`: the dark is cut at the wrap and goes on, as a voice does |
| no loop, recording | BLACKOUT at 12.0, then Stop at 13.0 while still dark | `[s 13]` `:stop` holding `:blackout` `[12 13)`; the Stop ends the session, as does a `{:type :blackout}` binding, which is a plain Stop (`events/handlers/triggers.clj:173`) |
| no loop, Punch on, brace `[16 24)`; Record from 8.0 | the show plays through | `[16 24]` `:punch-out`; then nothing until Stop ends the session |
| a seek to 4 at 12 | a jump | `[s 12]` `:jump`, then `[4 …]` |
| CDJ show; the deck plays 32 to 48, jumps back to 40, pauses at 44 | | `[32 48]` `:jump`, `[40 44]` `:paused`; the session waits for the deck |
| a pass where nothing played on `t-hit` but the bed went on | | a take on `t-vibe` only (Q-R7); `t-hit`'s main lane stays as it was |

### 7.4 Invariants (the tests in §8 check them)

1. One pass is one document change and one undo step, plus one for Record Quantization when it is on (Q-R5, R-3). A report handled again changes nothing.
2. Before Record Quantization, every item lies inside its pass's span, a `:blackout` item included: one still on at the pass's end is cut there, and goes on from the next pass's start. After it, PR-Q's `:pass` rule holds (01 §7, invariant 10).
3. On one track, two clips of the same `:voice` never overlap before Record Quantization: a voice ends where the next of its role starts (`vibes/engine.clj:324`).
4. A voice clip starts at the beat of the entry that caused it, as the same double. A press, a vibe change, the clip they start and the look cells they switch on share one stamp. The press and clip also share role, track and lane, so Quantize moves them together (01 §7 "Groups", 04 §7.8).
5. A press item's start is the show's beat at its input's time to within one tick (16.7 ms, R-2). An input is dated at most 250 ms back.
6. Every voice clip's `:target` is `cue-fallback`'s for its cue, column and show default at its start, in normal form, never nil (S-1).
7. No pass ends at a BLACKOUT. Nothing is drawn while BLACKOUT is on: `tick!` renders no cue, and Record sets no `:playing?` in the dark. A Play or a cue start lights the output there, as today, and then the log's dark closes (02a §2): while a pass records, its dark is open exactly while `[:playback :playing?]` is false. BLACKOUT's release starts no session (S-2).
8. `wrap-capture` never changes `[:vibe-runtime]`, `[:playback :pulses]` or the transport: a twin world without it has the same. Recording changes the transport only in two places: where Record starts or resumes the show, and where BLACKOUT's restart keeps the recorded show and the global clock (S-2).
9. No take is removed, and no item of a take changes, by recording (R-4).
10. Old shows are untouched: a show with no `:record` inputs plays and saves exactly as before (R-6).
11. Nothing a pass gathers (stamps, fader samples) is in app state, and a fader that didn't move makes no take (04 §12.2, §12.4).

## 8. Tests (named test vars and their fixtures)

**R1.1 (pins first):** T1's shared fixture `test-resources/recorded-shows/recorded-show.edn` and `laser-show.state.persistent-test/recorded-show-round-trips-test`, checked to hold R1's keys (§0); `triggers-test/unknown-action-plays-nothing-test`; and `legacy-shows-test`'s golden unchanged.

**R1.2, `test/laser_show/timeline/recording_test.clj` (NEW, pure).** Its fixture is the starter vibes (`templates/apply-starter-vibes`), with §7.2's cues and show written into a `domains/build-initial-state`.
- `hit-press-logs-press-and-voice-test`, `tap-then-decay-end-logs-voice-end-test`, `vibe-tap-logs-change-and-beds-test`, `solo-flash-ducks-and-restores-test` and `blackout-keeps-the-pass-test`: 02a §2's examples, run through `events/handle-event-pipeline` with and without a session. Without one, the result is `identical?`. In `blackout-keeps-the-pass-test`, BLACKOUT and its release make no `:stop`; the pass holds §7.2's `:blackout` item and the bed's return. With the toolbar's Play at 13.0, between them, the dark is `[12.0 13.0)`, and the release's `:blackout` entry closes nothing.
- `stamp-examples-test`: 02a §3's table. `pass-boundaries-test`: 02a §4's tables and §7.3, on `show-time/step` with `{:wall-ms}`. `blackout-across-a-loop-wrap-test`: §7.3's row, with the dark cut at the wrap and carried on. `report-resent-until-written-test`: through `due-reports`.
- `pass-takes-two-tracks-test`: §7.2's EDN exactly. `open-voice-offset-test`, `voice-cut-continues-next-pass-test`, `held-press-continues-test`, `silent-track-gets-no-take-test`.
- `zone-pattern-and-timeline-voices-make-no-clip-test` (S-1).
- `record-quantization-keeps-groups-test`: §7.2 with `:quantize 0.25`, as its own step (Q-R5); an overdub take's copies of older content never move.
- For P1 and P2, with a route that takes them:
  - `look-set-changes-logged-test`: 04 §12.1's causes (HIT, FLASH, VIBE, select, auto-advance, release-all, the watchdog, `reconcile`, `:effects/toggle-cell`, BLACKOUT), and the look set when Record starts.
  - `fader-samples-test`: a still fader gives its first and last samples only, slot 1 gives 1.0 with the Master off, and no sample is written to app state.
  - `beat-offset-at-pass-start-test`.

**R1.2, the S-1 property:** `test/laser_show/timeline/recording_property_test.clj` (NEW) holds `voice-clip-draws-what-the-cue-drew-test`. On seeded random grid cues (presets and groups, item targets, a column default, a show default, a track target, a show target), `generate-frames-by-zone` of the cue at local beat b gives the same `{target frame}` map as that of a show holding its voice clip at beat start + b. Seeds come from `(walk/seeds "RECORD_S1_FUZZ" [1 2 3])`, a failure is shrunk with `walk/shrink`, and a 200-seed sweep runs before merging.

**R1.3 (the clock):**
- `test/laser_show/animation/show_time_test.clj` (existing): `at-global-beat-starts-on-the-grid-test` (§7.1's rows: the run's beats minus the global beats' fraction is constant), `recorded-show-plays-past-its-end-test` (probe 7's show with a session open: no `:ended?`), `restart-keeps-the-recorded-show-test` (a `:keep` request resets the other runs and keeps the kept run's beats and the global clock; one without `:keep` is probe 5), and `no-session-step-is-unchanged-test`.
- `test/laser_show/services/show_clock_test.clj`: `tick-passes-wall-ms-and-faders-test`, and `blackout-darkens-while-recording-test`: with a session recording, the tick after BLACKOUT publishes no cue and `:playing? false`, and so does every tick until its release.
- `test/laser_show/services/frame_service_test.clj`: `pass-quiets-what-it-records-test`. An armed track in replace mode plays nothing, bed clips are quiet while `:bed?`, and with no `:pass` the render is unchanged.
- The scorecard (`clj -M:mac-arm:test scorecard`): `:tick` within its band, and the NEW `:tick-recording` metric (02a §7).
- A frame contact sheet (`laser-show.test-support.contact-sheet`) before and after, of a replace pass quieting an armed track. The as-built note names both.

**R1.4 (events), `test/laser_show/events/recording_handlers_test.clj` (NEW).** Its `run` follows `transport_walk_test.clj:102`, answering `:show-clock/read`.
- `record-start-plan-test`: §7.1's tables, the row of a Record in the dark included. `record-refusals-test`.
- `toggle-in-count-in-cancels-test`, `toggle-while-recording-punches-out-test`.
- `transport-stop-still-ends-the-session-test`: the toolbar's Stop, a `{:type :blackout}` binding and a Stop during BLACKOUT each end the session. `{:event/type :transport/stop :reason :blackout}` doesn't. With no session it asks for the same restart as today.
- `test/laser_show/vibes/engine_test.clj:211` pins BLACKOUT's dispatch as `{:event/type :transport/stop}`. It now expects `:reason :blackout`, changed in the same commit as the engine, with Q-R1 as the reason.
- `pass-ended-is-one-undo-step-test`: label "Record Take 1"; `:edit/undo` gives the show back.
- `pass-ended-twice-changes-nothing-test`, `stale-session-report-changes-nothing-test`.
- `pass-from-a-learned-control-gets-an-undo-step-test`: Record from a binding, whose `:source-trigger` skips undo for its own event only (`history.clj:432`).
- `record-while-show-locked-test` (S-5, Q-R3).
- `arm-is-session-state-test`: no undo step, not unsaved, cleared by New and Open. `set-input-is-one-undo-step-test`. `add-performance-tracks-test`.
- `new-and-open-end-the-session-test`.
- `test/laser_show/events/handlers/triggers_test.clj`: `record-binding-toggles-test`, whose input is `(osc/osc-msg->events {:path "/record" :args [1.0]} osc/default-mappings)` (`input/osc.clj:77`), as the library delivers it.

**R1.5 (views), `test/laser_show/ui_test/timeline_record_test.clj` (NEW).** Fixtures `with-toolkit`, `with-app`, and `with-clock` without t0 (wall time, so stamps agree; `fixtures.clj:73-93`).
- `record-button-records-a-pass-test`: Add performance tracks, Record, `:vibe/press` and `:vibe/release` of HIT, Record; `ui/wait-for!` the take in state.
- `arm-needs-an-input-test`, `count-in-readout-test`, `perform-tab-shows-rec-test`, `learn-record-control-test`, `audience-mark-test` (Q-R9: a recorded clip whose target a re-tagged laser puts before the audience is marked).
- `^:os-specific f9-records-test`.

**R1.6 (the walk), `test/laser_show/timeline/recording_walk_test.clj` (NEW).**
- **The world:** §7.2's show, plus a looping one `[8 16)`, the starter vibes and a CDJ show. The clock is stepped by hand (`show-time/step` with `{:wall-ms}`, the wall clock 10⁶ ms ahead, ±1 ms of jitter). Events go through the pipeline, with input latencies of 0–20 ms and sometimes 300 ms. Reports come late by 1–3 ticks, and some twice. `counting-uuids` keeps ids the same on every run.
- **The steps:** presses and releases of every role from either source, BLACKOUT and its release (across wraps too), Record, Stop and the toolbar's Play during BLACKOUT, a `{:type :blackout}` binding, VIBE taps and holds, `:vibe/select`, Record, Stop, pause, seek, loop on and off, Overdub, Punch, count-in, arm and disarm, tempo taps, 1–30 ticks, the deck playing, jumping or pausing, undo and redo, the show lock, and New.
- **The checks:** after every step, §7.4's invariants 1–9. Invariant 7 counts what each tick draws. Invariant 8 is checked against a twin world run without `wrap-capture`. For invariant 5, the walk's own model of each show's beat is the reference.
- Seeds come from `(walk/seeds "RECORD_FUZZ" [20261202 7 4242])`, `walk/shrink` cuts a failure down, and a 200-seed hand sweep runs before merging.

## 9. Out of scope / alternatives considered

- **(a) Stamping on the event side** via `:show-clock/read` for every event: rejected. It sees only the global clock's last tick (`events/core.clj:522-524`), not a show's beat. It can't see wraps, the seeks and restarts the clock applies a tick later, or a deck's jumps. It would need the clock to report those anyway, an inline read per press, and a second path for faders, which never reach events (02a §1).
- **(b) The clock observing state alone:** rejected. It loses presses that start and end within one tick, and voices replaced in the same tick. A release leaves no time in state, and it would need new time fields in the engine's state (02a §1).
- **Reporting a pass after a 250 ms grace:** rejected. In overdub, a cycle's first quarter second would replay a pass late. Late entries go to the next pass's start instead (02a §3, rule 4).
- **A saved, live arm** (`:muted?`'s kind): rejected (§5). **Live's one-armed-track click:** rejected, since lights arm several tracks at once.
- **Ending the pass at BLACKOUT** (this plan's first design, with the take saying how it ended): rejected by the owner (Q-R1, 2026-12-03). A busking performer uses BLACKOUT as part of the show.
- **BLACKOUT's restart keeping only the recorded show's run**, with the global clock restarting as today (as first sketched with the answers, 2026-12-03): rejected for one that keeps the global clock too, while a session exists. The global clock's restart would:
  - make a count-in's G, on the old count, wait from beat 0 again;
  - change the look's `:fx/beat-offset` in the middle of a pass (04 §7.1, one per pass);
  - put the beat squares off the show's bars until something re-aligns them.
  The cost is that BLACKOUT doesn't put the beat squares back to 1 while a session records.
- **Telling a Stop by `[:playback :playing?]` going false** (this plan's first rule): rejected. A Stop during BLACKOUT leaves it false, so the session wouldn't end. `wrap-capture` reads the event's type and `:reason` instead (02a §2).
- **The dark ending only at BLACKOUT's release:** rejected. A Play or a cue start in the dark lights the output again live, and a dark kept to the release would darken that at replay. The dark closes at whichever comes first (02a §2).
- **Darkening another way while recording** (keep the transport playing and gate the frames): rejected. It would change how the output goes dark, which must stay as it is (S-2), and the engine-inputs' `:blackout?` is in a safety-list file (`backend/multi_engine.clj:82`).
- **The dark on the VIBE track** in Add performance tracks: rejected for a track of its own (§4).
- **Changing `loop-inside`** so an empty show keeps its loop: rejected. It would change normalization for every show. A pass sets the length instead (§7.2).
- **Clips for grid timelines and zone-patterned cues:** rejected. A clip can't carry a cue's loop, tracks or zone stage (`services/frame_service.clj:390-403`). The press is kept, and the pass's notice says how many were skipped.
- **Count-in as exactly N bars from the press (Live):** the show's bars would then fall anywhere against the beat squares'. Q-R2 chose the bar line (2026-12-03).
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
| B clock | `performance-recording/r1-clock` | `show_time.clj` (`apply-request`'s `:keep` too), `show_clock.clj`, `cue_timing.clj`'s `activate-cue`, the `:pass` hand-off in `frame_service.clj` | `show-time-test`, `show-clock-test`, `frame-service-test`, scorecard, contact sheet | A |
| C events | `performance-recording/r1-events` | `events/handlers/recording.clj`, the wrapper in `events/core.clj`, `events/handlers.clj`, `state/domains.clj`, `reset-session`, `:set-track-input` in `model.clj`, `triggers.clj`, `handle-transport-stop`'s `:keep`, `toggle-blackout`'s `:reason` | `recording-handlers-test`, `triggers-test`, `persistent-test`, `engine-test` | A (beside B) |
| D views | `performance-recording/r1-views` | the NEW view ns, `toolbar` and `editor-body` lines, `header.clj`, `perform.clj`, `timeline_cue_editor.clj`, subs | §8 R1.5 | B, C; after PR-Q's Q2 and before PR-T's T2 in the toolbar and header |
| integrate | `performance-recording/r1` | the walk; the full suites once | `recording-walk-test`, 200 seeds | all |

Helper names carry their lane (`a-…`, `b-…`), so two private helpers never merge into one (AGENTS.md "Parallel Agents").

## 11. Safety, the show lock, audience gating and tempo

- **S-1. Light goes only where it went live.**
  - A voice clip carries the target its cue drew to, written out: the cue's own, else its column's, else the show default's, else `:all`. A clip's own target wins over its track's, its folder's and the show's (`routing/targets.clj:150-162`), so an armed track's target or the show's can't move it. The clip's children keep their own targets, and those without one inherit the clip's (`:164-171`), as they did from the cue.
  - Two kinds of voice aren't copied: a cue with zone patterns on (its pictures moved where a clip's can't), and a grid timeline. Recording into a show with its own zone pattern on is refused (Q-R6), because that pattern would move recorded pictures where they never went.
  - `voice-clip-draws-what-the-cue-drew-test` is the proof. No file on AGENTS.md's safety list changes: the render's `:pass` only takes items away. The FX items P1 makes from this path hold point effects only, never a zone pattern or a Map cycle, so they can't move light either (04 §7.9, invariant 9).
- **S-2. BLACKOUT** (rewritten, Q-R1, 2026-12-03): *"BLACKOUT darkens the output at once, recording or not. While it is on, nothing is drawn, as today. While a pass records, the recorded show keeps counting beats undrawn, and the pass records the dark as a `:blackout` item. Its release starts nothing new."*
  - **The dark is made as today.** BLACKOUT stops the vibe's voices and look, and stops the transport. `tick!` then renders no cue (`services/show_clock.clj:310-312`), and no engine draws a show frame (`backend/multi_engine.clj:211`). Nothing on the safety list changes.
  - **The mechanism:**
    - The engine's stop carries `:reason :blackout` (`vibes/engine.clj:490`).
    - While a session exists, `handle-transport-stop` asks for a restart that keeps the recorded show's run and the global clock (`:keep`, §4). So the show counts on undrawn, as runs already do while the transport is stopped, and the beat squares stay on its bars.
    - `wrap-capture` doesn't end the session for that stop, and 02a's jump detection sees no restart for the kept key.
  - **The release** dispatches `:transport/play` as today (`vibes/engine.clj:484`). The show is drawn again at the beat the music has reached, and the vibe's look comes back. That return is recorded as new voice clips and FX items from the release's beat.
  - **Record in the dark** writes the show's intent without `:playing?`, so it counts in and runs undrawn until the release. Record never lights the output. Today the toolbar's Play or a grid click during BLACKOUT does light it, since both set `:playing?` (§1). This plan leaves that as it is, and the recorded dark ends there (02a §2).
  - **These still end a session:** Stop (the transport's), a `{:type :blackout}` binding (a plain Stop, `events/handlers/triggers.clj:173`), Record again, the show leaving the library, New and Open.
  - **Tests:** `blackout-darkens-while-recording-test`, `blackout-keeps-the-pass-test`, `blackout-across-a-loop-wrap-test`, `transport-stop-still-ends-the-session-test`, `restart-keeps-the-recorded-show-test`; walk invariants 7 and 8.
  - **Commits:** the planning guide counts BLACKOUT as safety (tier 2, item 5), though no file on AGENTS.md's safety list changes. So R1's commits that change BLACKOUT's stop, `handle-transport-stop` or `apply-request` carry 00 S-2's trailer: `Safety-reviewed: owner approved keeping BLACKOUT inside a recording pass (2026-12-03); the output still goes dark at once`. `blackout-darkens-while-recording-test` is the test 00 S-2 asks for.
- **S-3.** Nothing here replays brighter. That is PR-P's. A `:blackout` item can only take light away.
- **S-4.** The safety stage is untouched. Recorded clips reach `projector-frame` like any cue.
- **S-5. The show lock.** No `:recording/*` event joins `blocked-events` (`events/show_lock.clj:34`), and the pass write isn't `:timeline/apply-op` either. So recording works while the lock is on (Q-R3, answered yes), and the lock's Undo refusal stands. Replace mode then needs PR-T's guarantee (§13) that nothing it replaces is lost.
- **Audience gating.** A voice clip is only ever a cue the vibe picked, so it passed `playable-cells` (`vibes/library.clj:204-214`) against the rig and maps of that moment. A show isn't gated, so if the rig later puts the clip's target in front of the audience, the show plays it there, as it would a clip made by hand. The clip keeps `:allow-audience?` (§0), and the editor marks such clips (Q-R9, §4).
- **R-1. Tempo.**
  - A show that follows the BPM records as it is.
  - A locked tempo must equal the BPM to within 0.05 BPM, or Record is refused (§7.1, Q-R4).
  - A chased show is exempt: its beats are the track's, so positions are right whatever the BPM. Only the copied cue's own animation then runs at the show's tempo instead of the BPM's, which matters for long beds and hardly for 1-beat HITs.
  - A tap during a pass changes the rate, and the clock re-anchors (02a §3).
- **Phase.** Record starts a stopped show on a global bar line (§7.1). The show's bars then match the beat squares the performer plays to, and the vibe cues, which glide onto the global beat (`cue_timing.clj:53-61`, `:260-278`), sit on the show's grid. A show started earlier by Play keeps its own phase.
- **What plays while a pass records** (monitoring; it goes to PR-T's "what plays" filter as `:pass`, 03 §5, 04 §12.6):
  - In replace mode, an armed track's main lane is quiet while a pass is open, as Live doesn't play what it records over. The count-in and the pre-roll still play it. In overdub mode it plays.
  - Whatever the pass records as a layer of the vibe, the show's own items of that kind are quiet in either mode, so you see the live one you record: its bed clips while a route takes `:vibe`, its `:blackout` items while one takes `:blackout`, its FX items while one takes `:fx` (P1), and a slot's curve while one takes that fader (P2).
  - The live vibe voices always play.
- **After a pass: the live bed and look stay on** while the vibe is current, and BLACKOUT's release turns them on again (`vibes/engine.clj:476-484`). So playing or auditioning the take straight away would double a recorded bed clip with the live bed. 04's R-8 (answered 2026-12-03) settles this: while a show plays, its own look keeps the live FX set off its frames, and its recorded bed keeps the live bed off the lasers (Q-R10), until the operator's input hands them back. PR-P adds that an input while a pass records that show's look or bed (a route takes `:fx` or `:vibe`) hands nothing back, and that the pass's end clears its `:look` override (04 §7.7).

## 12. Contract changes proposed

| # | Item | Change | Effect on the other plans |
|---|---|---|---|
| a | C-1 | `:record` holds `{:input #{…}}` only: `:hit :accent :flash :vibe :blackout` (R1), `:fx` (P1), `:fader-1 :fader-2` (P2; 04 §11.8). The arm is session state, `[:recording :armed]`, and it is also Automation Arm (04 Q-P5 A) | PR-T ignores `:record`; PR-P adds its inputs to "Records ▸" |
| b | C-2 | Targets are keywords: `:zone/a`, not `[:zone 0]`. A voice clip's target is never nil (`:all` when nothing set one) | PR-Q's and PR-T's examples |
| c | C-2 | `:recorded` gains `:voice`, `:session` and `:allow-audience?`. Its `:role` is the control that started it, so a bed's is `:vibe`. Copies keep it (03 C-3), for 04's `:cue` pulses. Press items and FX items carry `:recorded {:session :pass}` too | PR-Q's groups work for VIBE (01 §7), and they and 04's also need equal `[:recorded :session]` and `[:recorded :pass]`, so items of different passes never join; PR-P reads `:voice`, and its `fx-items` takes `{:span :beat-offset :session :pass}` |
| d | C-2 | Press items: `:role :vibe` is a vibe change, an instant, at the change (04 §11.1). Each press item has `:recorded {:session :pass}`. A hold carried into the next pass has `:press {:continued? true}`, and that pass's `:pass`. BLACKOUT is recorded as a `:blackout` item (row n), and no take ends at it | PR-P replays a `:vibe` change as the `:vibe` pulse (none when `:from` is nil, nor inside a `:blackout` item: a change in the dark pulsed nothing live, `vibes/engine.clj:256-258`), and no pulse for `:continued?` |
| e | C-3 | `model/add-take` (03 §12 A) keeps the take map's other keys (`:recorded`). In `:replace`, main-lane content that came from no take is kept as a take first, so nothing is lost while the lock refuses Undo (R-4 extended; 03 §8.2 rows 4–7 cut it) | PR-T |
| f | C-3 | PR-R calls `add-take` only for tracks the pass recorded on (Q-R7). A fader that didn't move is one of those (04 §12.4) | PR-T's rows 4 and 5 stay valid for hand-made calls |
| g | C-4 | As 01 §11 A–D: `model/quantize-items`, the op's `:pass`, PR-R gives `:span` and `:loop?`. `:loop? true` goes only on a pass that covers the whole loop, since a wrap moves a start back by the span. The op's `:clip-ids` are the pass's own items and their copies | PR-Q |
| h | C-5 | Item 3 reads: "Nothing writes app state every tick. Events append to a capture log in session state, once per event; the clock stamps it, samples the recorded faders, and reports a pass at most every 250 ms until it is written." Item 1's path is 02a's: one log, one clock buffer, one report. R1 builds the look changes, the beat offset and the fader samples, which run only while a route takes them. P1 and P2 add the inputs and the item makers (02a §6) | PR-P |
| i | R-2 | "A voice clip starts at the beat of the event that started it": a press, a vibe change, or a solo flash's release. Exactly the same double, and so does a look cell that event switched. Inputs are dated at most 250 ms back | PR-Q's groups (01 §11 F), 04 §7.8 |
| j | R-3 | The label comes from the pass handler's effects (or 03's `op-label`, "Record " plus the take's name). With Record Quantization on, a pass is two steps (Q-R5) | 00 §2's row |
| k | S-1 | Add: no clip for a zone-patterned cue or a grid timeline, and no recording into a show with its own zone pattern on (Q-R6) | none |
| l | 00 §1 | Facts: an empty show can't play (probe 7); BLACKOUT's `:restart` puts a playing show back at 0 (probe 5), except, from R1 on, the show a session records (row n). R1 hands a `:pass` to `frame_service.clj`'s "what plays" filter, where PR-T and PR-P meet | the integrator |
| m | 04's R-8 | With Q-R10 answered as recommended, the bed is in it, as 04 §11.9 has it: "its recorded bed keeps the live bed off the lasers, until the operator's input hands them back" | PR-P builds it, beside the look |
| n | C-1, C-2, S-2 | Q-R1 (2026-12-03): the NEW `:blackout` item type `{:type :blackout :timeline/start :timeline/duration :recorded {:session :pass}}`, from BLACKOUT on to its release (or to a Play or cue start that lights the output first, 02a §2), a span cut like a clip, with no light of its own. The NEW input role `:blackout`, with its own track in Add performance tracks. S-2 as §11 rewrites it: BLACKOUT's stop carries `:reason :blackout`, and while a session exists its restart keeps the recorded show and the global clock. `:ended` loses `:blackout` | PR-T: `:blackout` joins `no-light-types` and is cut as a clip, not a mark. PR-P: at replay it darkens its show's own frames for its span. PR-Q: Quantize moves it as a clip with no group |

## 13. Requirements on other plans

- **PR-T (T1):**
  - Implement C-3 (03 §4) with §12 e.
  - Render `:timeline/offset` (its probe P-9).
  - Lanes don't play (R-5, its P-3), and lane items aren't drawn on their track's main row (its P-8). If they were, R1's takes would draw twice before T2.
  - Copies keep `:timeline/start`, `:role` and `:recorded` exactly (01 §12, 03 C-3).
  - The "what plays" filter (`takes/plays?`, 03 §5, or 04's `playing-items`) takes the render context's `:pass` `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` (§11). With no `:pass` it is as T1 has it.
  - `:blackout` joins `takes/no-light-types` (03 §5). It is cut to a span like a clip, not kept whole like a mark.
- **PR-Q (Q1):**
  - `model/quantize-items` and the `:quantize` op accept lane items, press items and group clips, as 01 §4 has them.
  - The op's label is "Record Quantization" with `:pass`.
  - PR-Q's Q4 builds the Record Quantization chooser (01 §4).
- **PR-P (P1, P2):**
  - `replay/fx-items` and `replay/automation-items` take 02a §5's inputs (04 §7.8) and return items without `:track-id`, which `add-take` sets. A pass can change vibes, so `fx-items` takes each change's `:vibe` (and name) from the change, not one `:vibe` for the pass.
  - P1 adds the `:fx` input and the `fx-items` call; P2 adds the fader inputs and the `automation-items` call. Both go through R1's path (02a §6), not a second one.
  - `timeline.replay` mustn't require `timeline.recording`, which requires it from P1 on.
  - Press items mean what §12 d says. R-8 covers the bed (Q-R10, §12 m).
  - A playing `:blackout` item darkens its show's own frames for its span (PR-P is adding it, §12 n). A `:vibe` change inside one pulses nothing at replay, as it pulsed nothing live.

## 14. Questions for the owner

**All answered (2026-12-03).** Q-R1 is changed by the owner. Q-R2 (as recommended, with its count-in) and Q-R3 (yes) are the owner's answers too. The rest take their recommended option, as this folder's rule has it (`plans/2026-11-19-zones/10-questions.md:5`). 00 §7 lists them as #10–#18 and #24, with the same answers.

1. **Q-R1. BLACKOUT while recording** (00 §7 #11). **Answered: BLACKOUT stays inside the pass, which records the dark.** The owner's words: "maybe we shouldn't have blackout end the recording pass. this is because a timeline recording could use blackout as part of their busking workflow, so let's keep those as parts of the recording." So it works as §11 S-2 and §7.2 describe: a `:blackout` item, the show counting on undrawn, and replay darkening (PR-P). The options asked were:
   - The pass ends at BLACKOUT and is kept; its takes say so; replay doesn't go dark (was recommended).
   - The same, and replay goes dark where the take ends, until the track's next clip.
   - Throw the pass away.
2. **Q-R2. How Record starts a stopped show.** **Answered: as recommended, with the count-in.** The owner's words: "The show's bars should line up to what you play to, but i don't see why we can't do a count in when we're just recording." Record waits for the next bar line of the beat squares, then counts in N bars (None, 1, 2 or 4), and starts the show at the cursor's bar. Only Record counts in, never Play (§7.1). The other option was Live's: exactly N bars after the press, wherever that falls.
3. **Q-R3. Record while the show lock is on** (00 §7 #13). **Answered: yes,** with replace keeping what it replaces as a take. Undo stays refused, as now (§11). The other options were overdub only while locked, or no recording while locked.
4. **Q-R4. Tempo** (00 §7 #14). **Answered as recommended:** refuse when a locked tempo isn't the BPM, and allow shows the CDJs or timecode drive. The other options were setting the BPM to the show's while recording, and recording anyway.
5. **Q-R5. Record Quantization and Undo** (01 Q-1). **Answered as recommended:** its own undo step after the take, as in Live. The other option was making it part of the pass's one step.
6. **Q-R6. A show with its own zone pattern on.** **Answered as recommended:** Record refuses to record into it. Allowing it would let the pattern move recorded pictures where the vibe never sent them.
7. **Q-R7. A pass in which a track recorded nothing.** **Answered as recommended:** it leaves that track alone. The other option was recording silence, as Live does.
8. **Q-R8. What a pass records** (00 §7 #10). **Answered as recommended:** the five vibe controls in R1: HIT, ACCENT, FLASH, VIBE with its bed, and BLACKOUT's dark (Q-R1). Grid clicks and the map and pattern pads come in R3. The other option was every cue start from R1 on.
9. **Q-R9. Recorded clips that could now reach the audience** (the rig changed after the take). **Answered as recommended:** the editor marks them, and they play as any show clip does. The other options were no mark, or the show skipping them when it plays.
10. **Q-R10. The live bed after a pass** (04 §11.9 asks it beside R-8). **Answered as recommended:** a show that plays a recorded bed keeps the live bed off the lasers, as R-8 keeps the live look off, until the operator's input hands it back (04 R-8, answered 2026-12-03). PR-P builds it. The other options were both playing, or Stop also stopping the vibe's bed.

## 15. Phases

- **R1 · Record** (L, the six steps of §8):
  - R1.1, the pins;
  - R1.2, `timeline.recording` and its tests;
  - R1.3, the clock and render (`:at-global-beat`, the restart's `:keep`, playing past the end, the recording step with its look and fader capture, the `:pass` hand-off, the scorecard metric and contact sheet);
  - R1.4, events and state (the domain, `wrap-capture`, the handlers, `:set-track-input`, `{:type :record}`, BLACKOUT's `:reason` and `handle-transport-stop`'s `:keep`, `reset-session`);
  - R1.5, the views (Record and its menu, Arm and Records ▸, the overlay, the count-in, F9, ● REC);
  - R1.6, the walk.
  - **Done when** §8's R1 tests pass, the 200-seed sweeps of `RECORD_FUZZ` and `RECORD_S1_FUZZ` pass, the scorecard holds, kondo and the reflection check are clean, the contact sheets are named in the as-built note, and the full unit and UI suites pass once on the merged tree.
- **R2 · Capture** (M). The always-on log and global stamps (02a §6); `:recording/capture` and `timeline-record-capture`; a learnable `{:type :capture}`. Capture takes what was played since the last 2 bars without a press, up to the window, and writes it on the armed tracks as one take ("Capture"):
  - With the show playing, each entry lands at the show's beat for its global beat, at the offset between the two clocks now (one tempo, R-1).
  - With the show stopped, the phrase lands at the cursor's bar, keeping its place in the global bar.
  - The BPM is never changed: the global clock is the tempo you played to, so there is nothing to detect (Live's tempo detection, 19.10.1, has no counterpart).
  - **Done when** `recording-test/capture-…` and `recording-handlers-test/capture-…` (playing, stopped, empty window, the window's end) pass, and the walk gains Capture steps.
- **R3 · More inputs** (M, Future; Q-R8 puts them after R1): grid clicks as voice clips from their cells, and the map and pattern pads after an S-1 decision of their own. **Done when** its plan amendment's tests pass.
