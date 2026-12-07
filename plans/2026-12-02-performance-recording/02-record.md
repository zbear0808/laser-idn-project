# Performance recording, PR-R: Record

**Status:** Done for R1 (§16) and R2 (§17), built and merged on `performance-recording/build` (2026-12-04); R3 is Future   **Last verified against:** `8f45affe`
**Depends on:** performance-recording/T1 (`model/add-take`, `takes/reusable-take`, `:timeline/offset`, the "what plays" filter, take lanes that don't play), performance-recording/Q1 (`model/quantize-items` with `:pass`, the `:quantize` op)   **Supersedes:** none   **Related findings:** r08 #15 "record and re-time loops", r07 #9 and #10 (`plans/2026-11-21-live-performance-ux/research/`), design G's KEEP (`plans/2026-11-21-live-performance-ux/designs/G-light-drum.md:15`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. "00" is `00-overview.md`, "01" `01-quantize.md` (PR-Q), "03" `03-takes-and-comping.md` (PR-T) and "04" `04-replay-and-automation.md` (PR-P), all in this folder. Ids in the examples are short names, as in 00. The capture path's detail is in `02a-capture-path.md` (02a). "Review probe n" is `probes/review-pr-r_capture.clj` (§1).

## Start here

**This plan is tier 2:** it adds saved keys to shows and a saved trigger-map action, and it touches BLACKOUT, the show lock and audience gating (planning guide, tier 2, items 1 and 5). **So, first, a question for you: must files, add-ons or bridges made before this change still work?** Answered with the proposal (2026-12-03, by this folder's rule): yes for files, and nothing else is touched (§0).

**What you get in R1:**
- In the show's editor, you arm tracks, and each track records the roles you give it: HIT, ACCENT, FLASH, VIBE (the bed and the vibe's changes) and BLACKOUT (the dark). **Add performance tracks** makes one track per role, armed.
- You press **Record**: the editor's button, F9 there, or a control you learn (a MIDI key, OSC `/record`). Record waits for the next bar line of the beat squares, then counts in N bars (None, 1, 2 or 4). Then it starts the show at the cursor's bar and records from the cursor. Play never counts in.
- You play the five controls on a controller, the keyboard or the Perform tab's pads. Each cue a press played becomes a clip on its role's track, a copy of the cue, with the press kept beside it as a press item (D-1). The clips grow in the editor while you play.
- Stop or Record again ends the pass. It becomes a take on each armed track it recorded into, in one undo step (Q-R7). With the loop on, every cycle is a pass and a take (D-2). Overdub keeps what the tracks had; replace (the default) takes its place.
- BLACKOUT doesn't end the pass (Q-R1). The output goes dark at once, as always; the show, and every other cue, keeps its place undrawn; the pass records the dark as a BLACKOUT item. Its release brings the show and the vibe back.
- You can record against a show the CDJs or timecode drive: each stretch the deck plays is a pass, on the track's own beats.
- New and Open wait until recording has stopped, so no take is lost to them.
- Later, through the same Record and the same arm: the vibe's look (P1) and the two faders (P2), each on a track whose input takes them (04).
- R2, Capture: keep what you played without pressing Record, and put it into the show afterwards.

**What 00 took from this plan** (from `d22c700a`, all in 00 §1, §4 and §5 by 2026-12-03): an empty show can neither play nor keep a loop (probes 1 and 7), so a show plays on past its end while it records and the take's span gives it its length; the take's label comes from the pass handler's effects, since `:timeline/apply-op` uses the op's (`events/handlers/history.clj:434`); replace keeps what no take backs, as a Kept take, since the lock refuses Undo; targets are keywords (`:zone/a`); `add-take` and `quantize-items` live in `model`.

**Answered (2026-12-03):** §14. Q-R1 changed: BLACKOUT stays inside the pass, which records the dark. Q-R2 is as recommended, with a count-in that is Record's only. Q-R3 is yes. Q-R4–Q-R10 are as recommended. The integrator then ruled that HIT doesn't tap the tempo while a session exists (2026-12-03, 00 §7 #29 and R-1; the owner can overrule; §11 R-1).

**Reviewed 2026-12-03:** citations checked at `426648c2`. Fixed: the clock finds a pass's boundary before it stamps, so every stamp lies in its pass (02a §3–§4); a resent report is one object, 0.6 µs a tick for 10 000 stamps (review probe 1); while a session exists BLACKOUT's restart resets no clock, so grid cues and other shows keep their phase (§11 S-2); a take written into a CDJ show is no pass boundary (probe 4); an open voice's offset counts its phase offset (probe 2); a loop switched on under the playhead is a jump, not a wrap (probe 3); a voice clip's children keep their windows; `wrap-capture` sits outside `wrap-normalize-timelines`; New and Open wait for the last take; the count-in, Record from a binding and edits mid-pass have rules (§6, §7.1, §11); tests compare durations to 1e-9 (probe 5). 04 §11.12–§11.15 are folded in: `:pulse? false`, takes that line up, the shapes, overdub's quiet layers. Cross-plan asks are §12 o–t.

**Next is:** R3 (Future, after its own S-1 decision, Q-R8). R1's as built is §16, R2's §17.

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
{:type :press :role :vibe :press {:to v1 :from nil :src :input :pulse? false} :recorded {:session rec-1 :pass 1}}
;; a vibe change (:src :input :pad :select :auto :edit), 0.0625 long, at the change, never at the VIBE key's press;
;; :from nil: no vibe was current before it; :pulse? false when the change pulsed nothing live, as the vibe
;; a HIT press made current above, reconcile's, a select in the dark (04 §7.3, §11.12); replay reads the flag, not :from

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
- The shared fixture `test-resources/recorded-shows/recorded-show.edn`, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. T1 commits it first, holding every C-1 and C-2 key, this plan's `:record` input, take `:recorded`, press markers (`:pulse? false` included) and `:blackout` item included (03 §9). R1.1 checks that it holds every key above, rather than adding a second fixture.
- `triggers-test/unknown-action-plays-nothing-test` (**NEW**, `test/laser_show/events/handlers/triggers_test.clj`): a binding `{:type :record}` plays nothing in today's code. This is what an older build does with a newer show.

**The contract doc** is `docs/RECORDED_SHOWS.md`, which T1 writes. R1 adds `:record`, the take's `:recorded`, the press markers and the `:blackout` item to it if T1 left any out.

**Version:** none: 00 §7 #1 is answered "No" (2026-12-03, "I don't care about backward compatibility"). No key changes meaning, and the trigger action is ignored by older builds. An older build also draws nothing for a `:blackout` item (an unknown type renders nothing, `services/frame_service.clj:316`), so it plays the dark's span lit. That is accepted under that "No".

## 1. Current behaviour (file:line)

- **Vibe presses** are pure events: `:vibe/press` and `:vibe/release` (`events/handlers/vibes.clj:227-228`) come from a pad (`:77-79`) or an input with `:input-time` (`events/handlers/triggers.clj:120-134`). `vibes/engine.clj` plays them: `press` (`:498`) and `release` (`:540`). Each voice is `{:cell :run :mode}` by role in `[:vibe-runtime :voices]` (`state/domains.clj:132`), and its run id is made from the press's time (`vibes/engine.clj:57-65`). A voice ends when its intent leaves `[:playback :active-cues]`: on release (`:336-358`), when the next press replaces it (`:324`), on a decay's end (`show_time.clj:356-359` reports it, `events/handlers/timing.clj:176` removes it), on a solo flash (`:407-418`), on a vibe change (the bed, `:198-211`), with release-all (`:574`), the watchdog (`:527`) or BLACKOUT (`:485-490`). Presses pulse `[:playback :pulses]` (`:137-149`).
- **BLACKOUT** stops every voice and the look, and dispatches `:transport/stop` (`:471-490`). The stop runs inline after the press, as its own turn and its own state write (`events/core.clj:186-192`); since F-3's fix (`186be7cb`) the press itself already sets `[:playback :playing?]` false, so no tick between the two draws. The stop asks for a `:restart` (`events/handlers/timing.clj:102-111`), which resets every run, the show's too, and the global clock (`animation/show_time.clj:129-131`), so it **puts a playing show back at beat 0** (probe 5). The output is dark because nothing is drawn while `[:playback :playing?]` is false: `tick!` renders no cue then (`services/show_clock.clj:310-312`), and an engine draws a show frame only while the snapshot plays (`backend/multi_engine.clj:211`). The engine-inputs' `:blackout?` darkens only the test pattern and Identify (`backend/multi_engine.clj:82`, `:205-206`, a safety-list file this plan doesn't touch). While the transport is stopped every run keeps advancing undrawn. BLACKOUT's release plays the transport again (`vibes/engine.clj:484`, `events/handlers/timing.clj:78-83`). Three things light the output during BLACKOUT today: the toolbar's Play (`timing.clj:83`), starting a cue (`animation/cue_timing.clj:350`), and timecode or a CDJ taking a show over while nothing is held (`install-chase`, `events/handlers/timing.clj:236-240`). The editor's Play doesn't, for a show already in play (`events/handlers/timeline.clj:411-418`). The `{:type :blackout}` trigger action is a plain `:transport/stop` (`events/handlers/triggers.clj:173`).
- **A show plays** under `[:show id]` (`timeline/shows.clj:22`). `handle-play` (`events/handlers/timeline.clj:403`) writes an intent from the cursor (`start-beat`, `:391`), and the clock starts the run at its next tick (`show_time.clj:161-194`), with no phase glide (`cue_timing.clj:69-76`). Its beats come from when Play was pressed, not from the global clock's bars. Probe 4: a show started at 4 reads 6.0 after 1 s at 120 BPM (`show-time/positions`, `show_time.clj:436`). `start-beat` clamps a start into `[0, length]` (`playback/seek-beat`, `timeline/playback.clj:33-39`), so it would start an empty show at 0.
- **An empty show** (`shows/new-show`, `timeline/shows.clj:55`) has no loop and length 0 (`model/effective-length`, `timeline/model.clj:489`). Played, its run ends on its first tick (probe 7: `:ended? true` and a `:show-clock/cue-ended`), because `update-cue-timing` ends a timeline at its length (`cue_timing.clj:188-198`). Its loop is switched off by `loop-inside` (`timeline/model.clj:739`, probe 1), which runs after every change (`events/handlers/timeline.clj:612`). With `:timeline/length` 16 the loop stays (probe 2).
- **A show the CDJs or timecode drive** is set from its source every tick, inside `[0, length)` (`timeline/playback.clj:131-215`). It never loops (`timeline/shows.clj:128-129`), and Play and Stop leave it alone (`events/handlers/timeline.clj:383-386`). A show imported from rekordbox has the track's length and a locked tempo (`rekordbox/apply.clj:64-82`). The app's BPM doesn't follow the deck. Any edit of such a show gives it a new chase version (`reconcile-chase-sources`, `events/handlers/timeline.clj:506-538`), and the clock then starts a new episode at the same beat (review probe 4).
- **Tempo and phase.** HIT taps the tempo on every press while `:hit-taps-tempo?` is on and Link sync is off (`with-tap`, `vibes/engine.clj:294-303`), as the toolbar's TAP (`views/toolbar.clj:156`) and a tap-tempo key (`events/handlers/triggers.clj:174`) do. A counted tap sets the BPM and asks for an `:align` (`events/handlers/timing.clj:53-71`), and Link asks for a `:shift`; both move the global clock's phase, never a show's (`align-cue-timing-phase`, `animation/cue_timing.clj:69-76`; `show_time.clj:135-138`). R1 turns HIT's tap off while a session exists (§4, §11 R-1). A vibe cue's own time is its `:accumulated-beats` plus a `:phase-offset` that glides toward the global clock's phase (`cue_timing.clj:217-226`, `:260-278`): 0.35 beats, 8 beats after a start at global 63.4 (review probe 2).
- **The editor** is a non-modal window (`views/dialogs/timeline_cue_editor.clj:159-169`, `views/dialogs/common.clj:124-146`). It claims Space (`:139-147`, `:167`), which is `:timeline/toggle-play` for the editor's show (`event-show`, `events/handlers/timeline.clj:83-88`); in the main window Space and Escape stop the transport (`views/components/title_bar.clj:152-164`). The keyboard's bindings work in the editor (`views/key_triggers.clj:96`). Its overlay draws the playhead from the newest tick (`views/components/visual_editors/timeline_editor.clj:539-566`, `views/components/clock_view.clj:86`). Its toolbar has Play and Stop (`:694-702`) and Loop (`:768`). Each track header has a Target chip and Mute (`views/components/visual_editors/timeline/header.clj:174-244`). The pads are on the Perform tab (`views/tabs/perform.clj:203`).
- **Undo:** an edit with `:source-trigger` (it came from an input binding) gets no undo step (`events/handlers/history.clj:430-432`). The label is the effects' before the event's (`:434`). `apply-op-to-state` and `op-effects` make one step labelled `op-label` (`events/handlers/timeline.clj:141-160`).
- **The show lock** refuses Undo, New and Open, and structure edits (`events/show_lock.clj:34-108`), the keys' Clear controls among them (`:48`, `:72`, `:98`), but not `:timeline/apply-op`, the transport or the vibe keys.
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

**Review probe** `probes/review-pr-r_capture.clj` (2026-12-03, `426648c2`, the same command; this Mac, arm64, with other JVMs running):
1. `due-reports` with a 10 000-stamp pass report: 0.6 µs a tick when it is the same object, 1.3 µs for a new map holding the same `:stamps`, 1.4 ms with `:stamps` rebuilt each tick;
2. a vibe cue started at global 63.4, 8 beats later: `:accumulated-beats` 8.0, `:phase-offset` 0.346;
3. a show at 30.0 when its loop `[16 24)` is switched on: 22.033 a tick later;
4. a CDJ show edited: its chase version goes 0 → 1, and the next tick's `:chase-id` names version 1 while the beat goes on, 8.067 → 8.1;
5. `9.536 − 8.5` is `1.0359999999999996`, `12.0 − 10.2` is `1.8000000000000007`, `8.62 − 8.5` is `0.11999999999999922`.

**What Live does, from its manual:**
- **Arm** chooses the tracks that record, and the input chooses what they take. Clicking one Arm unarms the others unless ⌘ is held (19.1, 19.2).
- **Arrangement Record** records the armed tracks. With MIDI Arrangement Overdub on, "new MIDI clips contain a mix of the signal already in the track and the new input signal". Punch-In and Punch-Out sit at the loop's start and end (19.3.1).
- **Record Quantization** is chosen in the Edit menu, can't change mid-recording, and is its own undo step (19.5).
- **The count-in** runs "from negative bars-beats-sixteenths … up to 1.1.1., at which point recording commences" (19.6).
- **Capture MIDI** keeps what armed tracks heard (19.10). All of 19 is at https://www.ableton.com/en/live-manual/12/recording-new-clips/.
- **Takes:** each pass over existing clips adds a take lane, and "the last recorded clip in a track is always copied to that track's main lane" (21.3, https://www.ableton.com/en/live-manual/12/comping/).
- **Monitoring:** that what replace mode records over isn't heard while it records is Live's behaviour as users report it, not words of the manual.

## 2. Root cause

Nothing turns what the vibe engine played into show content, and two pieces of knowledge sit in different places. The event side knows *what* each press did and *when*. Only the show clock knows *where the show was* at that moment: its loop wraps, the seeks and restarts it applies, a deck's jumps. A show is also never started on the global clock's bars, so presses played to the beat squares land off its grid. An empty show can't run at all. And BLACKOUT's restart would throw away the place of a show that was recording.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| the pipeline wrappers (`events/core.clj:924-966`) | `wrap-capture` joins them, between `wrap-normalize-timelines` and `wrap-history` (02a §2) |
| `show-time/step`, `reconcile-runs`, `run-for`, `advance`, `pending-reports`, `due-reports` (`animation/show_time.clj:385`, `:183`, `:161`, `:198`, `:337`, `:362`) | the clock's recording step, the start on a global beat, playing past the end, resent reports |
| `:show-clock/read` (`events/core.clj:510-525`) | Record reads the global beats to work out its start, as the map pads do, and Record again to tell the count-in |
| `zone-maps/switch-at`, `press-beats`, `beats-per-bar` (`routing/zone_maps.clj:121`, `:135`, `:113`) | the bar a start lands on, with the input's age taken off |
| `cue-timing/activate-cue` (`animation/cue_timing.clj:336`) | the show's intent, gaining `:at-global-beat` |
| `cue-timing/get-cue-timing-context` (`animation/cue_timing.clj:217-226`) | a voice's own beats at a pass's start: accumulated plus phase offset (02a §4) |
| `toggle-blackout` (`vibes/engine.clj:471-490`), `handle-transport-stop` (`events/handlers/timing.clj:102-111`), `apply-request` (`animation/show_time.clj:122-138`) | BLACKOUT's stop, which while a session exists asks for a restart that resets no clock (§11 S-2) |
| `targets/cue-fallback` (`routing/targets.clj:133`) | the target a voice clip carries (S-1) |
| `chains/deep-copy-items` (`animation/chains.clj:280`), `shift-nested-starts` (`timeline/model.clj:235-246`) | a voice clip's items, their windows moved to where the clip starts |
| `model/apply-op`, `:add-folder`, `:add-track`, `:set-track-color`, `:set-length` (`timeline/model.clj:802`, `:689`, `:688`, `:693`, `:700-702`) | the pass write and Add performance tracks, applied in order and written once |
| `model/add-take`, `takes/reusable-take` (03 §4 C-3, §5, §8.7) | one take per armed track per pass, on the take `reusable-take` finds, else a new one (Live's reuse, 21.3) |
| `replay/fx-items`, `replay/automation-items` (04 §7.8) | the look's FX items (P1) and the faders' items (P2), from the same pass |
| `faders/master-at` (`vibes/faders.clj:111-118`) | the Master's cell, so fader 1 samples 1.0 while it's off (04 §12.2) |
| `model/quantize-items`, the `:quantize` op with `:pass` (01 §4, §11 A–D) | Record Quantization |
| `[:ui :timeline-prefs :quantize :record]` (01 §5), set from Q4's Record Quantization ▸ in the editor's Quantize menu (`timeline-quantize-menu`, 01 §4) | read once when Record starts (Live 19.5) |
| `event-show`'s rule (`events/handlers/timeline.clj:83-88`) | the show a Record from F9 or a binding is for |
| `ext-clock-redraw` (`views/components/clock_view.clj:86`), `overlay-canvas` (`timeline_editor.clj:553`) | the overlay of the pass as it records |
| `:input/start-learn` with `:target-action` (`events/handlers/input.clj:455`, `views/components/vibe_pads.clj:91-108`) | learning the Record control |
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
3. **Choose** count-in (None, 1, 2 or 4 bars), Overdub and Punch in Record ▸. Record Quantization is chosen in the editor's Quantize menu (`timeline-quantize-menu`, PR-Q's Q4, 01 §4), and Record reads it when it starts.
4. **Record.** Record waits for the next bar line of the beat squares and counts in N bars (none with None). The readout counts down ("-1.3"), and the beat squares count with it. Then the show starts at the cursor's bar, on that global bar line, and recording starts at the cursor. Only Record counts in: Play starts as it does today.
5. **Play** with a controller (MIDI, OSC), the keyboard (its bindings work in the editor's window), or the Perform tab's pads (in the main window beside it). The overlay draws each clip and press as it grows, and the dark as a black band. The Perform tab's header shows **● REC** and the show's name.
6. **End the pass:** Record again (punch out, and the show plays on), or Stop or Space (the show stops). BLACKOUT doesn't end it: the output goes dark, the show keeps its place undrawn, and the release brings it back with the vibe. With the loop on, each cycle is written as it ends. Undo takes a take back, unless the show lock is on. New and Open wait until recording has stopped.

### Namespaces

- `laser-show.timeline.recording` (**NEW**, pure; it requires `timeline.model`, `timeline.takes`, `routing.targets`, `animation.chains` and `animation.cue-chains`, and from P1 on `timeline.replay` (04)):
  - `capture-entries [before after event seq]`: the log entries for one event, the look set's included, and the session's `:live` after it (02a §2).
  - `stamp [rec-runtime entry o now-ms]`: an entry's `{:beat :pass}` (02a §3).
  - `clock-step [rec-runtime state before after {:wall-ms :now-ms :bpm :faders}]` → `[rec-runtime' reports]`: the tick's boundary, then the stamps, then the reports, fader samples included (02a §4).
  - `start-plan [state show-id clock opts]`: the intent, the session and the refusals for Record (§7.1).
  - `pass-takes [session log report]` → `{track-id {:take {…} :items […]}}` (02a §5, §7.2).
  - `voice-clip [entry start end offset]`: a voice clip, its children's windows moved by start − offset (02a §5).
  - `pass-quiet [session rec-runtime]`: what a pass quiets in its show (§11): `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}`, or nil.
- `laser-show.events.handlers.recording` (**NEW**):
  - `wrap-capture [handler]`, the pipeline wrapper.
  - the handlers of §6, with `handle [event]` routed for the `"recording"` namespace.
- `laser-show.events.core` (`:953-966`): `recording/wrap-capture` goes between `timeline-handlers/wrap-normalize-timelines` and `history-handlers/wrap-history` (`:957-958`), and the pipeline's docstring (`:924-952`) says why (02a §2).
- `laser-show.events.handlers` (`:47-93`): routes `"recording"` to the new handlers.
- `laser-show.state.domains` (**NEW** `defstate recording`): `:settings`, `:armed`, `:session`, `:log`, `:next-seq`, `:written` (§5).
- `laser-show.state.persistent` `reset-session` (`:299-344`): `[:recording]` goes back to its default, keeping `:settings`. This is not `persistent-state-mapping`, which stays as it is.
- `laser-show.events.handlers.menu` (existing): `handle-file-new-project` (`:169-180`), `handle-file-open` (`:182-199`) and `handle-file-project-loaded` (`:250`): while `[:recording :session]` exists, the notice "Stop recording first: the take isn't written yet." (`h/show-notice`) and nothing else.
- `laser-show.events.show-lock` (existing): `blocked-events` (`:34-108`) gains `:recording/clear-control`, beside the other keys' Clear (`:48`, `:72`, `:98`).
- `laser-show.timeline.model` (existing):
  - **NEW** op `:set-track-input {:track-id :roles #{…}}`: sets or clears `[:record :input]` on a leaf track, labelled "Set Track Input".
  - `op-types` (`:718`) and `op-label` (`:819`) gain it.
  - The model doc (`:4-22`) names `:record`.
- `laser-show.animation.cue-timing` `activate-cue` (`:336-351`): an optional `:at-global-beat` in the intent. In the dark, `:recording/start` puts `[:playback :playing?]` back to false after it (§7.1, S-2).
- `laser-show.vibes.engine` (existing):
  - `toggle-blackout` (`:471-490`): its stop is `{:event/type :transport/stop :reason :blackout}` (`:490`).
  - `with-tap` (`:294-303`): no `:timing/tap-tempo` while `[:recording :session]` exists (counting in, waiting or recording, `:stop` set or not), whatever `:hit-taps-tempo?` says (00 §7 #29, §11 R-1). The HIT press still plays, pulses and sets `:last-hit-at`. The engine reads that path from the state it is given, as plain data, so it requires nothing new (no `state.core`, no recording or events namespace), and AGENTS.md's dependency rules for the pure dirs hold.
  - Nothing else in the engine changes.
- `laser-show.events.handlers.timing` `handle-transport-stop` (`:102-111`): while `[:recording :session]` exists and has no `:stop` (counting in, waiting or recording), a stop whose `:reason` is `:blackout` asks for `{:id … :keep :all}`. Every other stop, and every stop with no such session, asks for the restart it asks for today. The pending map and pattern switches land at once either way, as today (`:110-111`).
- `laser-show.animation.show-time` (existing):
  - `apply-request` (`:122-138`): a `:restart` whose `:keep` is `:all` resets nothing, neither a run nor the global clock; `apply-requests` (`:140-150`) records its id in `:applied`, as for any request. Its new id in app state still refuses what was decided before it, as today's restart's does (`position-ids`, `cue_timing.clj:375`; `install-chase`'s `:restart` check, `events/handlers/timing.clj:236-240`). A request with no `:keep` does exactly what it does today.
  - `reconcile-runs` and `run-for` (`:161-194`): an intent with `:at-global-beat G` has no run until the global clock, run on to now-ms, reaches G. Its run then starts at `start-beat + (global − G)`, so its beats sit on the global grid.
  - `advance` (`:198-212`): while the recording runtime is on a key whose show doesn't loop (from the count-in until its last pass is written), that show gets `{:length nil}` from `timeline-cfg`, so it plays past its end.
  - `step` (`:414-425`): calls `recording/clock-step` last, with the runtime from before the step, and adds its reports.
  - `initial-runtime` (`:54-69`): gains `:recording nil`.
  - The snapshot doc (`:534-547`) names `:recording`.
- `laser-show.services.show-clock` (existing):
  - `tick!` (`:269-330`): reads the wall clock once more, right after its state read (`:278`), and passes `{:wall-ms :faders}` in `step`'s inputs (the faders from `:283-285`). `engine-inputs`' read (`:323`, Identify's timing) and `vibe-step`'s (`:241`) stay as they are. It publishes `(:recording runtime)` in the snapshot.
  - `render` (`:122-151`) and `render-cue` (`:82-100`): for the recorded key, while `pass-quiet` gives a value, it goes into the render context as `:pass`.
- `laser-show.services.frame-service` `generate-frames-by-zone` (`:465-478`): hands the render context's `:pass` to PR-T's "what plays" filter (`model/playing-items [cue {:audition :pass}]`, 03 §5, C-7). Items on `:tracks` don't play, nor `:fx` items while `:fx?`, nor `:automation` items of `:slots`, nor bed clips (`[:recorded :voice] :bed`) while `:bed?`, nor `:blackout` items while `:blackout?`.
- `laser-show.events.handlers.triggers` (existing):
  - `action-event` (`:136-189`): on a press, `{:type :record}` → `{:event/type :recording/toggle :input-time (:timestamp input-event)}`.
  - `quiet-action?` (`:115-118`) gains `:record`.
- Views:
  - **NEW** `views/components/visual_editors/timeline/recording.clj`:
    - `record-controls`: the `timeline-record` button (●: grey, red, blinking in the count-in; disabled with nothing armed and no session, and while stopping; its tooltip says why, and names the show a session records when it isn't this one), and the `timeline-record-menu` menu button. *As built:* red (`tl-record-on`) while a session records; orange in the count-in (the `:count-in` pseudo-class), dark on each beat's second half of the tick's global beats (`:blink`, `clock-view/blink!`), steady orange with no fresh tick. The count-in is read from the tick (`redraw-record!`, an `ext-clock-redraw`, through `recording/counting-in?`, which the Perform tab's ● REC and the readout read too), since the session keeps `:start :at-global-beat` after it (§16, R1 views). A disabled control shows no tooltip, so the ● and Capture sit in labels that carry their tooltips (`timeline-record-hint`, `timeline-record-capture-hint`, as Arm's hint does; §16, round 3):
      - `timeline-record-count-in-0/1/2/4`;
      - `timeline-record-overdub`, `timeline-record-punch`;
      - `timeline-record-add-tracks`;
      - `timeline-record-learn`, `timeline-record-clear`.
    - `recording-overlay`: an `ext-clock-redraw` canvas, `timeline-record-overlay`. Its user-data is the session's routes, the pass's log entries and the rows. It draws each entry's rectangle from the snapshot's stamps, growing to the playhead while it is open, and a red band over the recorded span; only what is in view (02a §7). The dark is drawn as a black band on the BLACKOUT rows. In replace mode it hatches the quieted rows. *As built* (§16, R1 views): it draws every pass the clock has that app state hasn't written (a closed one until its write), each item as the lane canvas will draw it once written (a clip's body and name, a press's tick, the dark as a `:blackout` item, an FX item, a fader's curve, the folder rows' summary bars), on its tracks' main rows, from `recording/draw-passes` and `pass-view-spans`, and the curves from the pass's fader samples (`recording/fader-spans`). Replace mode shades the quieted rows (`tl-record-quiet`), as R1 built it. "Only what is in view" is a fold of each pass kept on the canvas and fed only the entries stamped since, whose spans are found by where they end, rather than a search of the log by stamp.
  - `timeline_editor.clj`:
    - `toolbar` (`:674`): `record-controls` after `timeline-stop` (`:700-702`).
    - `editor-body`: the overlay over the lanes, beside `overlay-canvas` (`:553`).
    - `redraw-readout!` (`:598`): the count-in as negative bars while the snapshot's `:recording :state` is `:count-in`.
  - `header.clj`:
    - `header-row` (`:174`): `timeline-track-arm-<idx>` before Mute. It is disabled with no input, and while a session records. Its id uses today's row index. T2 renumbers every header id by the row's `:index` (03 §5), so ids don't shift when take lanes show, and moves Arm's with the rest.
    - `context-menu` (`:51`): "Records ▸" with HIT, ACCENT, FLASH, VIBE and BLACKOUT check items. P1 adds Look and P2 adds Fader 1 and Fader 2: Automation Arm is this arm (04 Q-P5 A). *As built:* Look came with P1; Fader 1 and Fader 2 came with R1's views (`a8fa33d7`, §16), as `recording/roles` gained `:fader-1` and `:fader-2`.
  - `timeline_cue_editor.clj` (`:139-169`): F9 → `:recording/toggle`, claimed as Space is.
  - `views/tabs/perform.clj` `header` (`:97-159`): `vibe-rec`, "● REC · <show>" (or "COUNT-IN", "WAITING"), from `subs/recording-status`. *As built:* ● REC, ● COUNT-IN while the tick counts in (`vibe-rec` is an `ext-clock-redraw` reading `recording/counting-in?`), ● FINISHING while the last take is written; no WAITING (§16).
- `laser-show.subs` (**NEW** subscriptions):
  - `recording-status`: `{:state :show-id :name}` or nil. *As built:* `{:state :recording|:stopping :session-id :show-id :name :count-in-at}`: app state can't say when a count-in is over, so `:count-in-at` is the beat the session waits for and the tick says the rest (§16).
  - `armed-tracks [show-id]`: a set.
  - `recording-entries [show-id]`: the session's log, for the overlay. *As built:* not built. The overlay (`recording-overlay`) reads `[:recording :session]`, `[:recording :log]` and `[:recording :written]` with `fx/sub-val`, and each pass's stamps, report and fader samples from the show clock's tick (§16).
  - `recorded-audience-clips [show-id]` (Q-R9): the ids of the show's voice clips that have `:allow-audience? false` and now pass `library/audience-cue?` (`vibes/library.clj:132`). The lane canvas marks them, and they play as any clip does.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:recording :settings]` `{:count-in 1 :overdub? false :punch? false}` | session state (New and Open keep it, as timeline prefs) | `:recording/set-option` | no / no |
| `[:recording :armed]` `{show-id #{track-id}}` | session state | `:recording/arm`, `:recording/add-performance-tracks` | no / no; New and Open clear it |
| `[:recording :session]` `{:id :show-id :key :run :mode :count-in :punch? :quantize :routes {role #{track-id}} :start {:at-global-beat :start-beat :punch-in} :live {run cell} :open {run voice} :open-look {cell {:chain :by :vibe :vibe-name}} :dark? b :master-cell :stop {:t :why}}` | session state | `:recording/start` makes it (`:live` and `:open` from the voices playing then; `:dark?`: BLACKOUT on and the transport stopped); `wrap-capture` keeps `:live` and sets `:stop` and `:master-cell`; `:recording/stop` sets `:stop`; `:recording/pass-ended` carries `:open`, `:open-look` and `:dark?` (what is still open at the pass's end) forward, and with `:last?` removes it, as does `:recording/session-ended` | no / no |
| `[:recording :log]`, `[:recording :next-seq]` | session state, changed per event, never per tick (02a §2) | `wrap-capture` appends; `:recording/pass-ended` drops the entries its report's `:stamps` names; the session's end clears the log | no / no |
| `[:recording :written]` `#{[session pass]}` | session state, the current session's passes only | `:recording/pass-ended`, a pass whose show is gone included; cleared with the session | no / no |
| the intent's `:at-global-beat` at `[:playback :active-cues [:show id]]` | app state, the playback domain | `:recording/start` | no / no |
| the restart request's `:keep :all` at `[:playback :requests :restart]` | app state, the playback domain | `handle-transport-stop`, for BLACKOUT's stop while a session exists | no / no |
| track `[:record :input]` | document | the `:set-track-input` op, `:recording/add-performance-tracks` | yes / yes |
| the `{:type :record}` bindings in `[:config :input :trigger-map]` | document (show content, `state/history.clj:24-26`) | the learn; `:recording/clear-control` | yes / yes |
| voice clips, press items, `:blackout` items, FX and automation items (P1, P2), takes' `:recorded`, an extended `:timeline/length` | document | `:recording/pass-ended`, through `model/add-take` and `apply-op` | yes / yes: one step per pass |
| a recorded track's `:takes-shown?` (03 C-1) | document, a live field | `:recording/pass-ended`, through `{:op :show-takes}` (03 §13) | no / no |
| `(:recording show-time/!runtime)`, fader samples and the reports included | runtime atom (the clock thread) | `show-time/step` | — |
| the snapshot's `:recording` | runtime (`show-time/publish!`, `show_time.clj:553`) | `show-clock/tick!` | — |
| the render context's `:pass` | one tick's value | `show-clock/render` | — |

`[:recording]` isn't a document root (`state/history.clj:68`) and isn't in `persistent-state-mapping` (`state/persistent.clj:71-90`). So it is neither undone, unsaved nor saved, with no code for it.

**Why the arm is session state** rather than a saved live field like `:muted?` (`state/history.clj:63-66`): a show that reopens armed would record by accident on the first Record. Arming is a performer's act, like the transport. And a nested live path (`[:record :armed?]`) would need new code in `map-equiv?` (`state/history.clj:119-133`). The input is saved, because it is how the show's tracks are set up.

**Consumers:** `subs/recording-status` feeds the ● and Capture (`record-controls`), the Perform tab's `vibe-rec`, the readout (whether its session counts in, by `recording/counting-in?`, as the ● and `vibe-rec` decide it) and the track headers (whether the session records their show). `subs/armed-tracks` feeds the header's Arm buttons. The overlay reads app state's session, log and `:written` itself (§4), and the snapshot. The async completion is the clock's report: `:recording/pass-ended` names its `:session` and `:pass`. One for a session that isn't `[:recording :session :id]`, or a pass already in `:written`, changes nothing. The routes are fixed when Record starts: Arm is disabled meanwhile, and a Records ▸ change counts from the next session.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:recording/toggle {:show-id? :input-time?}` | **NEW** | `timeline-record` (NEW, in `toolbar`, `timeline_editor.clj:674`); F9 (`timeline_cue_editor.clj:139`); `{:type :record}` bindings (`events/handlers/triggers.clj:136`) | yes: `{:show-clock/read {:on-read …}}`, continued by `:recording/start` with no session and by `:recording/stop` with one. With no `:show-id`, the show is `event-show`'s (`events/handlers/timeline.clj:83-88`) |
| `:recording/start {:show-id :clock :input-time?}` | **NEW** | the `:show-clock/read` effect (`events/core.clj:510-525`, run inline) | yes (§7.1) |
| `:recording/stop {:clock :input-time?}` | **NEW** | the same | yes: sets the session's `:stop`. In the count-in (the clock's beats short of G) it also removes the show's intent (`cue-timing/deactivate-cue`), so nothing starts at G |
| `:recording/arm {:show-id :track-id :armed?}` | **NEW** | `timeline-track-arm-<idx>` (`header.clj:174`) | yes |
| `:recording/set-input {:show-id :track-id :role :on?}` | **NEW** → the `:set-track-input` op through `op-effects` (`events/handlers/timeline.clj:155`) | "Records ▸" (`header.clj:51`) | yes; one undo step |
| `:recording/add-performance-tracks {:show-id}` | **NEW** | `timeline-record-add-tracks` | yes: `:add-folder`, 5 × `:add-track`, `:set-track-color` and `:set-track-input` through `model/apply-op`, written once; "Add Performance Tracks" |
| `:recording/set-option {:key :value}` | **NEW** | the Record menu | yes |
| `:recording/clear-control` | **NEW** | `timeline-record-clear` | yes: removes the `{:type :record}` bindings; one undo step, "Clear Record Control"; the show lock refuses it, as it refuses `:vibe/clear-control` |
| `:recording/pass-ended {…}` | **NEW** | `recording/clock-step`'s reports, sent by `show-clock/tick!` (`services/show_clock.clj:329`) | yes (§7.2). Its effects carry `:history/description`, so its label wins (`events/handlers/history.clj:434`). It never carries `:source-trigger` (`:432`), so a pass recorded from a learned control still gets its undo step |
| `:timeline/apply-op {:op :quantize … :pass …}` | event exists (`events/handlers/timeline.clj:162`); the op is PR-Q's | `:recording/pass-ended`'s `:dispatch`, when the session's `:quantize` is set (its own step, Q-R5) | yes; "Record Quantization" (01 §4) |
| `:recording/session-ended {:session :count-in?}` | **NEW** | `recording/clock-step`'s reports | yes: removes the session and clears the log. With `:count-in? true` (the session ended before the show's run started: a count-in ended by Stop or a pause), the show's intent goes too, while it still names the session's run |
| `:recording/capture {:show-id}` (R2) | **NEW** | `timeline-record-capture` (NEW, R2) and `{:type :capture}` bindings | yes; through `:show-clock/read` |
| `:input/start-learn {:target-action {:type :record}}` | exists (`events/handlers/input.clj:455`) | `timeline-record-learn` | yes |
| `:transport/stop {:reason :blackout}` | the event exists (`events/handlers/timing.clj:102-111`); `:reason` is **NEW** | BLACKOUT on (`vibes/engine.clj:490`) | yes: while a session exists, its restart request is `{:id … :keep :all}`, which resets no clock (§4, S-2). `wrap-capture` doesn't end the session for it |
| `:transport/stop` (no `:reason`), `:transport/play` | exist | the toolbar's Stop, the title bar's Space and Escape, `{:type :stop-all}` and `{:type :blackout}` bindings (`events/handlers/triggers.clj:172-173`); BLACKOUT's release (`vibes/engine.clj:484`) | yes: a stop with no `:reason` ends the session, even during BLACKOUT. A play during BLACKOUT closes the log's dark (02a §2); otherwise play changes nothing in the session |
| `:file/new-project`, `:file/open`, `:file/project-loaded` | exist (`events/handlers/menu.clj:632-635`) | File ▸ New and Open; the chooser and the file's read | yes: while a session exists, the notice and nothing else (§4) |
| `:vibe/press`, `:vibe/release`, `:vibe/select`, `:vibe/release-all`, `:vibe/advance`, `:show-clock/cue-ended`, `:timeline/stop`, `:timeline/pause`, `:grid/trigger-cell` | exist (02a §2 lists their dispatchers) | unchanged: `wrap-capture` watches what they leave | yes |
| effects | `:show-clock/read` and `:dispatch` exist (`events/core.clj:1090`, `:1085`); none is added | | |

## 7. Data examples and invariants

### 7.1 Record starts

Record, and only Record, counts in: it waits for the next bar line of the beat squares, then counts N bars (None, 1, 2 or 4), and starts the show on the bar line that ends the count. Play starts as it does today (`handle-play`, `events/handlers/timeline.clj:403`), with no count-in.

`start-plan` reads the cursor c (`[:ui :timeline-editor id :cursor-beat]`), the loop, the count-in N, and `:clock {:beats g :running? r :now-ms w}` from `:show-clock/read`, with g taken back to the input's time by `press-beats` (`routing/zone_maps.clj:135`). The bar line is `switch-at {:beats g :bpm :bar? true :clock? r}` (`:121`): unlike the map pads (`clock-on?`, `:180-184`), it counts with the transport stopped, as the beat squares do. When it gives nil with the clock running, the press came just after a bar line (`window-s`), so it counts from that bar line, `4 × floor(g ÷ 4)`. When it gives nil without a clock, the start is at once, with no `:at-global-beat`. Then G = the bar line + 4N. The show starts at the cursor's bar, `4 × floor(c ÷ 4)`, past the show's end too (Play's `start-beat` would clamp it, §1), and the pass opens at the punch-in. With the loop on and c outside it, the loop's start takes c's place. With Punch on, the brace's start is the punch-in. A show held by the transport's Stop (its intent kept, `:playing? false`, no BLACKOUT) starts as a stopped one does: a new run takes the held one's place.

| Show | g | N | cursor | Intent written | Pass opens |
|---|---|---|---|---|---|
| stopped | 63.4 | 0 | 8.0 | `{:run r9 :timeline? true :start-beat 8.0 :at-global-beat 64.0}` | at 8.0, global 64.0 |
| stopped | 62.4 | 1 | 8.0 | `… :at-global-beat 68.0` | at 8.0 |
| stopped | 64.02 (within `window-s` 0.05 s, `:109`) | 0 | 8.0 | `… :at-global-beat 64.0`, so the run starts at the next tick, about 0.04 beats in | at 8.0, its anchor dated back to the moment the show was there (02a §4) |
| stopped | 63.4 | 0 | 9.5 | `… :start-beat 8.0 :at-global-beat 64.0` | at 9.5: beats 8.0–9.5 are a pre-roll and play as they are |
| stopped, loop `[16 24)` on | 63.4 | 2 | 30.0 | `… :start-beat 16.0 :at-global-beat 72.0` | at 16.0 |
| stopped, no clock (`:running?` false) | — | 1 | 8.0 | `{:run r9 :timeline? true :start-beat 8.0}`: at once, as `switch-at` does without a clock | at 8.0 |
| held by the transport's Stop | 63.4 | 0 | 8.0 | as the first row: r9 takes the held run's place | at 8.0 |
| playing at 21.3 | — | any | — | none | at 21.3, the Record event's beat |
| paused | — | any | — | `:paused? false` | at once |
| stopped, BLACKOUT on | 63.4 | 0 | 8.0 | as the first row, but `[:playback :playing?]` stays false: the show counts in and runs undrawn until BLACKOUT's release plays the transport | at 8.0, in the dark (`:dark?`) |
| chased (CDJ) | — | — | — | none: the session `:waiting` | when the deck plays it (02a §4) |

**Refusals** (a notice through `h/show-notice`, and nothing else changes):

| Why | Notice |
|---|---|
| no armed track with an input in the show | "Arm a track to record (Record ▸ Add performance tracks)." |
| a binding's Record with no show to record (`event-show` gives none) | "Open a show in the timeline editor to record." |
| the tempo is locked at T, and the BPM differs by more than 0.05 (R-1, Q-R4) | "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to record." |
| the show's own zone pattern is on (S-1, Q-R6) | "This show moves its pictures with a zone pattern, so it can't be recorded into." |
| a session is still being written (`:stop` set, for a tick or two) | "Finishing the last take." |

While a session records one show, Record (the button, F9 or a binding) stops that session, whichever show the editor shows, as Record again does; the button's tooltip then names the show it records (§4).

### 7.2 A pass becomes takes on two tracks

**The setup:**
- Show s1 is unlocked at 120 BPM, with no loop, and its intro clip runs `[0 32)`.
- A folder "Performance" holds `t-hit` (`:record {:input #{:hit}}`) and `t-vibe` (`#{:vibe :blackout}`: here one track takes both, where Add performance tracks gives BLACKOUT its own, §4). Both are armed, in replace mode, with Record Quantization off.
- Vibe v1 "Groove": HIT is `[2 0]` "Hit 2" (`:target :zone/a`), `:decay` 1.0. Its bed is `[0 1]` "Pad", with no target, in column 0, whose default is `:zone/b`. It plays as run r0, 37.25 beats into its own time (accumulated plus phase offset, 02a §4).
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

Starts are the stamps themselves. Durations are differences of stamps, so a test compares them to 1e-9: `12.0 − 10.2` is `1.8000000000000007` (review probe 5).

**The write**, in one handler:
- one `model/add-take` per track (03 C-3), in track order, on takes that line up (04 §11.14). When `takes/reusable-take` finds a take for the pass's start on every recorded track, and all of them carry the same `[:recorded :session]` and `[:recorded :pass]` (one earlier pass made them), the pass reuses them (Live's reuse, 21.3). Otherwise it makes a new take with a fresh id on every recorded track, all named 1 + the highest take number among the pass's tracks (03 §13). So one pass's takes always share a name and a pass. Inside a loop the cycle just before ends after the next one's start, so `reusable-take` never gives it back; it can still give an older take that ends before the loop starts, and the line-up rule above decides. Each `add-take` gets the pass's quieted layers as `:quiet` (the `:pass` shape, §11), so an overdub copies only what was heard (03 C-3, 04 §11.13). Here neither track has a take yet, so both get a new "Take 1".
- `{:op :show-takes :track-id t :shown? true}` for each recorded track: a live field, so it adds no undo step (03 §13);
- the show written once;
- `{:history/description "Record Take 1"}`: "Record " plus the takes' one name, as 03's `op-label` for `:add-take` gives it.
- `:timeline/length` is unchanged, because 16.0 < 32.
- `[:recording :written]` gains `[rec-1 1]`, and since `:last?`, the session is removed.
- The log drops the entries the report's `:stamps` names (02a §4).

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

**With Record Quantization 1/16** (`:quantize 0.25`, read at Record's start from `[:ui :timeline-prefs :quantize :record]`, which Q4's Record Quantization ▸ in the editor's Quantize menu sets, 01 §4), as its own step (Q-R5): after the write, `{:dispatch {:event/type :timeline/apply-op :show-id s1 :op {:op :quantize :clip-ids #{v1 p1 b1 c1 b2 d1 b3 v1c p1c b1c c1c b2c d1c b3c} :grid 0.25 :amount 1.0 :starts? true :ends? false :pass {:span [8.0 16.0] :loop? false}}}}` follows. `:clip-ids` holds the pass's own lane items and their copies, found by `:take/source :item-id`. It never holds an overdub take's copies of older content (03 Q-T2, §13). That is a second undo step, "Record Quantization": c1 and b2 move to 10.25 together (same track, lane, start, role `:vibe`, session and pass). v1 and p1 stay at 8.5, and d1 and b3 already sit on the grid.

**With a Look track** (`:record {:input #{:fx}}`, P1): suppose v1's FX set had `[4 1]` on when Record started. The vibe change at 10.2 switched it off and v2's `[5 1]` on. BLACKOUT switched `[5 1]` off at 12.0, and its release switched it on again at 14.0. Then `replay/fx-items` gets:
- `[{:beat 8.0 :on {[4 1] <chain>} :vibe v1 :vibe-name "Groove"} {:beat 10.2 :off #{[4 1]} :on {[5 1] <chain>} :vibe v2 :vibe-name "Drive"} {:beat 12.0 :off #{[5 1]} :vibe v2 :vibe-name "Drive"} {:beat 14.0 :on {[5 1] <chain>} :vibe v2 :vibe-name "Drive"}]`;
- `{:span [8.0 16.0] :beat-offset 56.0 :session rec-1 :pass 1}`.

A pass can change vibes, so each change names its own vibe (04 §7.8). It gives three FX items, `[8.0 10.2)` and `[10.2 12.0)` and `[14.0 16.0)`, each with `:recorded`'s `:session` and `:pass`, which go through `add-take` on the Look track (04 §7.8). The second starts at 10.2, the same double, session and pass as c1, so they are one Quantize group (04 §7.8). `:beat-offset` holds for the whole pass: BLACKOUT's restart reset no clock (S-2), and no tap or Link shift moved the global clock's phase (02a §4).

**An empty show** (no items, no length): the same pass gives the same takes, and the show's length becomes 16.0 with no key written, since the takes' spans count (Q-T4, 03 §4 C-2). A show with an explicit `:timeline/length` that the pass ran past has it raised to the span's end (`:set-length` with `:snap? false`, `timeline/model.clj:700-702`, `:809`), since `effective-length` takes the key over the content (`:489-492`); one the pass ends inside keeps it.

### 7.3 Passes in a session

| Show, settings | What happens | Passes (`:ended`) |
|---|---|---|
| no loop; Record from 8.0 | Stop at 20.3 | `[8.0 20.3]` `:stop` |
| loop `[16 24)` on; Record, cursor at 18.0 | two wraps, then Stop at 19.0 | `[18 24]` `:wrap` (`:loop? false`: it didn't open at the loop's start), `[16 24]` `:wrap` (`:loop? true`), `[16 19]` `:stop` (`:loop? false`) |
| same, Overdub | the same, with each pass's take added to the main lane, which replays it from the next cycle on | the same three takes |
| loop on; Record while playing at 21.5 | wrap; BLACKOUT at 17.0, released at 19.0; Stop at 20.0 | `[21.5 24]` `:wrap`, then `[16 20]` `:stop` holding a `:blackout` item `[17 19)`; the show counted on in the dark, so the release found it at 19.0 (S-2) |
| loop `[16 24)` on, recording | BLACKOUT at 22.0, released at 18.0 in the next cycle | `[16 24]` `:wrap` holding `:blackout` `[22 24)`, then `[16 …]` holding `:blackout` `[16 18)`: the dark is cut at the wrap and goes on, as a voice does |
| no loop, recording | BLACKOUT at 12.0, then Stop at 13.0 while still dark | `[s 13]` `:stop` holding `:blackout` `[12 13)`; the Stop ends the session, as does a `{:type :blackout}` binding, which is a plain Stop (`events/handlers/triggers.clj:173`) |
| no loop, Punch on, brace `[16 24)`; Record from 8.0 | the show plays through | `[16 24]` `:punch-out`; then nothing until Stop ends the session, or a seek back before or into the brace arms it again |
| same, Stop lands at 24.01, before the tick that sees the show past 24 | | `[16 24]` `:punch-out`, as that tick would have closed it, and the session ends |
| same, Record from 16, a seek to 10 at 20 | a jump | `[16 20]` `:jump`, then `[16 24]` `:punch-out`: after a jump, a Punch pass opens only inside the brace, at its start when the show plays to it |
| no loop, Punch on, the cursor (or a playing show) at or past 24; or a brace with no finite, positive length | | Record refuses with a notice and starts no session (the integrator's ruling, 2026-12-05) |
| a CDJ show, Punch on | | Punch is ignored: the deck decides, as 02a §4's chased row |
| a seek to 4 at 12 | a jump | `[s 12]` `:jump`, then `[4 …]` |
| no loop, recording at 30.0, then the loop `[16 24)` switched on | the show goes to 22.03 (review probe 3) | `[s 30.0]` `:jump`, then `[22.03 24]` `:wrap` (`:loop? false`), then `[16 24]` (`:loop? true`) … |
| CDJ show; the deck plays 32 to 48, jumps back to 40, pauses at 44 | | `[32 48]` `:jump`, `[40 44]` `:paused`; the session waits for the deck. Writing `[32 48]` gives the show a new chase episode at the same beat, which is no boundary (02a §4) |
| a pass where nothing played on `t-hit` but the bed went on | | a take on `t-vibe` only (Q-R7); `t-hit`'s main lane stays as it was |
| the count-in, then Record again (or Stop) before G | | no pass: the show's intent goes (`:recording/stop`, or `:session-ended` for Stop), so nothing starts at G |

### 7.4 Invariants (the tests in §8 check them)

1. One pass is one document change and one undo step, plus one for Record Quantization when it is on (Q-R5, R-3). A report handled again changes nothing.
2. Before Record Quantization, every item lies inside its pass's span, a `:blackout` item included: one still on at the pass's end is cut there, and goes on from the next pass's start. After it, PR-Q's `:pass` rule holds (01 §7, invariant 10).
3. On one track, two clips of the same `:voice` never overlap before Record Quantization: a voice ends where the next of its role starts (`vibes/engine.clj:324`).
4. A voice clip starts at the beat of the entry that caused it, as the same double. A press, a vibe change, the clip they start and the look cells they switch on share one stamp. The press and clip also share role, track and lane, so Quantize moves them together (01 §7 "Groups", 04 §7.8).
5. A press item's start is the show's beat at its input's time to within one tick (16.7 ms, R-2). An input is dated at most 250 ms back, and never after the tick that stamps it.
6. Every voice clip's `:target` is `cue-fallback`'s for its cue, column and show default at its start, in normal form, never nil (S-1).
7. No pass ends at a BLACKOUT. Nothing is drawn while BLACKOUT is on and the transport is stopped: `tick!` renders no cue, and Record sets no `:playing?` in the dark. A Play, a cue start, or timecode taking a show over lights the output there, as today, and the log's dark closes then (02a §2). BLACKOUT's release starts no session (S-2).
8. `wrap-capture` never changes `[:vibe-runtime]`, `[:playback :pulses]` or the transport: a twin world without it has the same. Recording changes the transport only where Record starts or resumes the show, where a cancelled count-in removes the show's intent, and where BLACKOUT's restart resets no clock while a session exists (S-2).
9. No take is removed, and no item of a take changes, by recording (R-4).
10. Old shows are untouched: a show with no `:record` inputs plays and saves exactly as before (R-6).
11. Nothing a pass gathers (stamps, fader samples) is in app state, and a fader that didn't move makes no take (04 §12.2, §12.4).
12. Every stamp lies in its pass's span, and a report is resent as the same object until it is written (02a §3, §4).
13. While a session exists, no HIT press dispatches `:timing/tap-tempo`: the BPM moves only by the toolbar's TAP, a tap-tempo key or Link (00 R-1, §7 #29).
14. One pass's takes, reused or new, share one name, and a reused set came from one earlier pass (04 §11.14).
15. With Punch, every pass of the session starts in the brace and ends at or before its end, the loop on or off.

## 8. Tests (named test vars and their fixtures)

**R1.1 (pins first):** T1's shared fixture `test-resources/recorded-shows/recorded-show.edn` and `laser-show.state.persistent-test/recorded-show-round-trips-test`, checked to hold R1's keys (§0); `triggers-test/unknown-action-plays-nothing-test`; and `legacy-shows-test`'s golden unchanged.

**R1.2, `test/laser_show/timeline/recording_test.clj` (NEW, pure).** Its fixture is the starter vibes (`templates/apply-starter-vibes`), with §7.2's cues and show written into a `domains/build-initial-state`.
- `hit-press-logs-press-and-voice-test`, `tap-then-decay-end-logs-voice-end-test`, `vibe-tap-logs-change-and-beds-test`, `solo-flash-ducks-and-restores-test` and `blackout-keeps-the-pass-test`: 02a §2's examples, run through `events/handle-event-pipeline` with and without a session. Without one, the result is `identical?`. In `blackout-keeps-the-pass-test`, BLACKOUT and its release make no `:stop`; the pass holds §7.2's `:blackout` item and the bed's return. With the toolbar's Play at 13.0, between them, the dark is `[12.0 13.0)`, and the release's `:blackout` entry closes nothing.
- `vibe-change-pulse-test`: a VIBE tap's change, the session's first included (`:from nil`), has no `:pulse?`; the change a HIT press makes (`ensure-current`), `reconcile`'s and a select in the dark carry `:pulse? false` (04 §7.3, §11.12).
- `stamp-examples-test`: 02a §3's table, the clamp and the anchors included. `pass-boundaries-test`: 02a §4's tables and §7.3, on `show-time/step` with `{:wall-ms}`; a loop switched on under the playhead is a `:jump`. `chase-episode-change-is-no-boundary-test`: review probe 4's show, with a take written while the deck plays. `blackout-across-a-loop-wrap-test`: §7.3's row, with the dark cut at the wrap and carried on. `report-resent-until-written-test`: through `due-reports`, the same object (`identical?`) every tick, and dropped once `:written` has it.
- `pass-takes-two-tracks-test`: §7.2's EDN, starts exactly (they are the stamps), durations to 1e-9. `takes-reuse-only-when-they-line-up-test`: two tracks whose reusable takes came from one pass reuse them; one from another pass, or none on one track, gives both new takes of one name (04 §11.14). `open-voice-offset-test` (probe 2's run: the offset is accumulated plus phase offset), `voice-cut-continues-next-pass-test`, `held-press-continues-test`, `silent-track-gets-no-take-test`, `deleted-track-drops-its-role-test`, `voice-clip-moves-nested-windows-test`.
- `zone-pattern-and-timeline-voices-make-no-clip-test` (S-1).
- `record-quantization-keeps-groups-test`: §7.2 with `:quantize 0.25`, as its own step (Q-R5); an overdub take's copies of older content never move.
- For P1 and P2, with a route that takes them:
  - `look-set-changes-logged-test`: 04 §12.1's causes (HIT, FLASH, VIBE, select, auto-advance, release-all, the watchdog, `reconcile`, `:effects/toggle-cell`, BLACKOUT), and the look set when Record starts; each entry with its `:vibe` and `:vibe-name`.
  - `fader-samples-test`: a still fader gives its first and last samples only, slot 1 gives 1.0 with the Master off, and no sample is written to app state.
  - `beat-offset-at-pass-start-test`.

**R1.2, the S-1 property:** `test/laser_show/timeline/recording_property_test.clj` (NEW) holds `voice-clip-draws-what-the-cue-drew-test`. On seeded random grid cues (presets and groups, timed children, item targets, a column default, a show default, a track target, a show target, an open voice's offset), `generate-frames-by-zone` of the cue at its own beat b gives the same `{target frame}` map as that of a show holding its voice clip at beat start + b − offset. Seeds come from `(walk/seeds "RECORD_S1_FUZZ" [1 2 3])`, a failure is shrunk with `walk/shrink`, and a 200-seed sweep runs before merging.

**R1.3 (the clock):**
- `test/laser_show/animation/show_time_test.clj` (existing): `at-global-beat-starts-on-the-grid-test` (§7.1's rows: the run's beats minus the global beats' fraction is constant), `recorded-show-plays-past-its-end-test` (probe 7's show with a session open, from the count-in on: no `:ended?`), `blackout-restart-resets-no-clock-test` (a `:keep :all` request resets no run and not the global clock, and still refuses a cue-ended report and a chase On decided before it; one without `:keep` is probe 5), and `no-session-step-is-unchanged-test`.
- `test/laser_show/services/show_clock_test.clj`: `tick-passes-wall-ms-and-faders-test`, and `blackout-darkens-while-recording-test`: with a session recording, the tick after BLACKOUT and its inline stop publishes `:cues []`, `:playing? false` and `:engine-inputs` `:blackout? true`, so `projector-frame` sends nothing, the test pattern and Identify included (`backend/multi_engine.clj:205-211`); so does every tick until its release.
- `test/laser_show/services/frame_service_test.clj`: `pass-quiets-what-it-records-test`. An armed track in replace mode plays nothing, bed clips are quiet while `:bed?`, `:blackout` items while `:blackout?`, and with no `:pass` the render is unchanged.
- The scorecard (`clj -M:mac-arm:test scorecard`): `:tick` within its band, and the NEW `:tick-recording` metric (02a §7).
- A frame contact sheet (`laser-show.test-support.contact-sheet`) before and after, of a replace pass quieting an armed track. The as-built note names both.

**R1.4 (events), `test/laser_show/events/recording_handlers_test.clj` (NEW).** Its `run` follows `transport_walk_test.clj:102`, answering `:show-clock/read`.
- `record-start-plan-test`: §7.1's tables, the rows of a Record in the dark and of a held show included. `record-refusals-test`.
- `toggle-in-count-in-cancels-test` (the intent goes; a Stop in the count-in: `:session-ended` removes it), `toggle-while-recording-punches-out-test`.
- `transport-stop-still-ends-the-session-test`: the toolbar's Stop, a `{:type :blackout}` binding and a Stop during BLACKOUT each end the session. `{:event/type :transport/stop :reason :blackout}` doesn't. With no session it asks for the same restart as today.
- `test/laser_show/vibes/engine_test.clj:211` pins BLACKOUT's dispatch as `{:event/type :transport/stop}`. It now expects `:reason :blackout`, changed in the same commit as the engine, with Q-R1 as the reason.
- `test/laser_show/vibes/engine_test.clj`: `hit-doesnt-tap-the-tempo-while-recording-test`. With `:hit-taps-tempo?` on and a `[:recording :session]` in the state (with `:stop` set too), a HIT press dispatches no `:timing/tap-tempo`, and still plays, pulses and sets `:last-hit-at`. With no session it taps, as the test at `:62` pins.
- `pass-ended-is-one-undo-step-test`: label "Record Take 1"; `:edit/undo` gives the show back.
- `pass-ended-twice-changes-nothing-test`, `stale-session-report-changes-nothing-test`, `pass-into-a-deleted-show-is-marked-written-test`.
- `pass-from-a-learned-control-gets-an-undo-step-test`: Record from a binding, whose `:source-trigger` skips undo for its own event only (`history.clj:432`).
- `record-while-show-locked-test` (S-5, Q-R3), with the lock switched on mid-pass too.
- `arm-is-session-state-test`: no undo step, not unsaved, cleared by New and Open. `set-input-is-one-undo-step-test`. `add-performance-tracks-test`. `clear-record-control-test`: one undo step, refused under the lock.
- `new-and-open-wait-for-the-take-test`: refused with the notice while a session exists, then they go through once it is gone.
- `sync-turned-off-ends-the-session-test`: an edit that turns a chased show's sync off drops its marker in normalizing (`events/handlers/timeline.clj:612-636`), and `wrap-capture` sees it.
- `test/laser_show/events/handlers/triggers_test.clj`: `record-binding-toggles-test`, whose input is `(osc/osc-msg->events {:path "/record" :args [1.0]} osc/default-mappings)` (`input/osc.clj:77`), as the library delivers it.

**R1.5 (views), `test/laser_show/ui_test/timeline_record_test.clj` (NEW).** Fixtures `with-toolkit`, `with-app`, and `with-clock` without t0 (wall time, so stamps agree; `fixtures.clj:73-93`).
- `record-button-records-a-pass-test`: Add performance tracks, Record, `:vibe/press` and `:vibe/release` of HIT, Record; `ui/wait-for!` the take in state.
- `arm-needs-an-input-test`, `count-in-readout-test`, `perform-tab-shows-rec-test`, `learn-record-control-test`, `audience-mark-test` (Q-R9: a recorded clip whose target a re-tagged laser puts before the audience is marked).
- `^:os-specific f9-records-test`.

**R1.6 (the walk), `test/laser_show/timeline/recording_walk_test.clj` (NEW).**
- **The world:** §7.2's show, plus a looping one `[8 16)`, the starter vibes and a CDJ show. The clock is stepped by hand (`show-time/step` with `{:wall-ms}`, the wall clock 10⁶ ms ahead, ±1 ms of jitter). Events go through the pipeline, with input latencies of 0–20 ms and sometimes 300 ms. Reports come late by 1–3 ticks, and some twice. `counting-uuids` keeps ids the same on every run.
- **The steps:** presses and releases of every role from either source, BLACKOUT and its release (across wraps too), Record, Stop and the toolbar's Play during BLACKOUT, a `{:type :blackout}` binding, VIBE taps and holds, `:vibe/select`, Record, Stop, pause, seek, loop on and off (under the playhead too), Overdub, Punch, count-in, arm and disarm, tempo taps (the toolbar's TAP, a tap-tempo key, and HIT presses with `:hit-taps-tempo?` on), 1–30 ticks, the deck playing, jumping or pausing while takes are written, undo and redo, the show lock on and off mid-pass, an armed track deleted and undone mid-pass, and New and Open (refused while recording).
- **The checks:** after every step, §7.4's invariants 1–9 and 12–15 (13: no HIT press in a session reaches `:timing/tap-tempo`, and the BPM is the walk's own model of the taps it made). Invariant 7 counts what each tick draws. Invariant 8 is checked against a twin world run without `wrap-capture`. For invariant 5, the walk's own model of each show's beat is the reference.
- Seeds come from `(walk/seeds "RECORD_FUZZ" [20261202 7 4242])`, `walk/shrink` cuts a failure down, and a 200-seed hand sweep runs before merging.

## 9. Out of scope / alternatives considered

- **(a) Stamping on the event side** via `:show-clock/read` for every event: rejected. It sees only the global clock's last tick (`events/core.clj:522-524`), not a show's beat. It can't see wraps, the seeks and restarts the clock applies a tick later, or a deck's jumps. It would need the clock to report those anyway, an inline read per press, and a second path for faders, which never reach events (02a §1).
- **(b) The clock observing state alone:** rejected. It loses presses that start and end within one tick, and voices replaced in the same tick. A release leaves no time in state, and it would need new time fields in the engine's state (02a §1).
- **Reporting a pass after a 250 ms grace:** rejected. In overdub, a cycle's first quarter second would replay a pass late. Late entries go to the next pass's start instead (02a §3, rule 4).
- **A small report, with the stamps read back from the clock by an effect:** rejected. The same-object report costs 0.6 µs a tick (review probe 1), and a read would be a second path to the same buffer.
- **A saved, live arm** (`:muted?`'s kind): rejected (§5). **Live's one-armed-track click:** rejected, since lights arm several tracks at once.
- **Ending the pass at BLACKOUT** (this plan's first design, with the take saying how it ended): rejected by the owner (Q-R1, 2026-12-03). A busking performer uses BLACKOUT as part of the show.
- **BLACKOUT's restart keeping only the recorded show's run and the global clock** (`:keep #{key :global}`, this plan until the review): rejected for one that resets nothing. The other runs, reset to 0 under a kept global clock, would lose its phase for good (a reset puts their target at 0, `animation/cue_timing.clj:281-295`), and another show playing would jump back to its start. **Restarting as today**, the global clock included: rejected; a count-in's G would wait from beat 0 again, the look's `:fx/beat-offset` would change mid-pass, and the beat squares would leave the show's bars. **No restart request at all:** rejected, since its new id is what refuses a timecode On decided before BLACKOUT (`events/handlers/timing.clj:236-240`). The cost of resetting nothing: while a session records, BLACKOUT doesn't put the beat squares, or any cue, back to 1.
- **Telling a Stop by `[:playback :playing?]` going false** (this plan's first rule): rejected. A Stop during BLACKOUT leaves it false, so the session wouldn't end. `wrap-capture` reads the event's type and `:reason` instead (02a §2).
- **New and Open ending the session** (00 S-2 as written): rejected. The pass still open isn't in the document yet, so the unsaved-changes question doesn't count it, and it would be dropped unwarned. They wait instead (§6).
- **The dark ending only at BLACKOUT's release:** rejected. A Play or a cue start in the dark lights the output again live, and a dark kept to the release would darken that at replay. The dark closes at whichever comes first (02a §2).
- **Darkening another way while recording** (keep the transport playing and gate the frames): rejected. It would change how the output goes dark, which must stay as it is (S-2), and the engine-inputs' `:blackout?` is in a safety-list file (`backend/multi_engine.clj:82`).
- **The dark on the VIBE track** in Add performance tracks: rejected for a track of its own (§4).
- **Changing `loop-inside`** so an empty show keeps its loop: rejected. It would change normalization for every show. A show plays past its end while it records, and the take's spans give it its length instead (§7.2).
- **Clips for grid timelines and zone-patterned cues:** rejected. A clip can't carry a cue's loop, tracks or zone stage (`services/frame_service.clj:390-403`). The press is kept, and the pass's notice says how many were skipped.
- **Count-in as exactly N bars from the press (Live):** the show's bars would then fall anywhere against the beat squares'. Q-R2 chose the bar line (2026-12-03).
- **Monitoring by rewriting the cue every tick:** rejected for one set in the render context (§4).
- **Record Quantization's chooser under Record ▸:** no. It is PR-Q's Q4, Record Quantization ▸ in the editor's Quantize menu (`timeline-quantize-menu`, 01 §4), beside Quantize and its settings, as Live's Edit menu has them together (19.5). PR-R only reads `[:ui :timeline-prefs :quantize :record]` when Record starts.
- **Recording grid clicks, map pads and pattern pads:** R3 (Q-R8). A recorded map switch would move light, an S-1 question of its own.
- **Replace or refactor (rule 12):** refactor in place. `step`, `run-for`, `advance`, `apply-request`, the pipeline and the render each gain one input or case. No module is replaced.

## 10. Lanes and merge order

§14 is answered, and §12's changes are in 00. Lanes for R1:

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| 0 pins | `performance-recording/r1-pins` | §0's checks of T1's fixture, the trigger pin, R1's keys in `docs/RECORDED_SHOWS.md` | §8 R1.1 | T1, Q1 |
| A pure | `performance-recording/r1-pure` | `timeline/recording.clj` | `recording-test`, `recording-property-test` | 0 |
| B clock | `performance-recording/r1-clock` | `show_time.clj` (`apply-request`'s `:keep :all` too), `show_clock.clj`, `cue_timing.clj`'s `activate-cue`, the `:pass` hand-off in `frame_service.clj` | `show-time-test`, `show-clock-test`, `frame-service-test`, scorecard, contact sheet | A |
| C events | `performance-recording/r1-events` | `events/handlers/recording.clj`, the wrapper in `events/core.clj`, `events/handlers.clj`, `state/domains.clj`, `reset-session`, `:set-track-input` in `model.clj`, `triggers.clj`, `handle-transport-stop`'s `:keep`, `toggle-blackout`'s `:reason` and `with-tap`'s session check, the file handlers' wait in `menu.clj`, `:recording/clear-control` in `show_lock.clj` | `recording-handlers-test`, `triggers-test`, `persistent-test`, `engine-test`, `show-lock-test` | A (beside B) |
| D views | `performance-recording/r1-views` | the NEW view ns, `toolbar` and `editor-body` lines, `header.clj`, `perform.clj`, `timeline_cue_editor.clj`, subs | §8 R1.5 | B, C; after PR-Q's Q2 and before PR-T's T2 in the toolbar and header |
| integrate | `performance-recording/r1` | the walk; the full suites once | `recording-walk-test`, 200 seeds | all |

Helper names carry their lane (`a-…`, `b-…`), so two private helpers never merge into one (AGENTS.md "Parallel Agents").

## 11. Safety, the show lock, audience gating and tempo

- **S-1. Light goes only where it went live.**
  - A voice clip carries the target its cue drew to, written out: the cue's own, else its column's, else the show default's, else `:all`. A clip's own target wins over its track's, its folder's and the show's (`routing/targets.clj:150-162`), so an armed track's target or the show's can't move it. The clip's children keep their own targets, and those without one inherit the clip's (`:164-171`), as they did from the cue.
  - Two kinds of voice aren't copied: a cue with zone patterns on (its pictures moved where a clip's can't), and a grid timeline. Recording into a show with its own zone pattern on is refused (Q-R6), because that pattern would move recorded pictures where they never went.
  - `voice-clip-draws-what-the-cue-drew-test` is the proof. No file on AGENTS.md's safety list changes: the render's `:pass` only takes items away. The FX items P1 makes from this path hold point effects only, never a zone pattern or a Map cycle, so they can't move light either (04 §7.9, invariant 9).
  - The zones revisions (`plans/2026-12-03-zones-revisions.md`, on its own branch) change nothing here. A clip carries its cue's zone ref, so a zone past a map's lanes draws nothing in the clip, as it draws nothing live (ZV2); names only change what is shown (ZV3); Q-R9's mark reads `library/audience-cue?`, which follows ZV2's rule.
- **S-2. BLACKOUT** (rewritten, Q-R1, 2026-12-03): *"BLACKOUT darkens the output at once, recording or not. While it is on, nothing is drawn, as today. While a pass records, the recorded show keeps counting beats undrawn, and the pass records the dark as a `:blackout` item. Its release starts nothing new."*
  - **The dark is made as today.** BLACKOUT stops the vibe's voices and look, and stops the transport. `tick!` then renders no cue (`services/show_clock.clj:310-312`), no engine draws a show frame (`backend/multi_engine.clj:211`), and `:blackout?` darkens the test pattern and Identify (`:205-206`). Nothing on the safety list changes. Since F-3's fix on master (commit `186be7cb`, 2026-12-04), the press sets `[:playback :playing?]` false in its own state write, so no tick between the press and its inline `:transport/stop` draws anything; the stop's `:reason :blackout` only chooses the restart. `blackout-darkens-while-recording-test` ticks after the press and on until the release.
  - **The mechanism:**
    - The engine's stop carries `:reason :blackout` (`vibes/engine.clj:490`).
    - While a session exists, `handle-transport-stop` asks for a restart that resets no clock (`{:keep :all}`, §4). So the recorded show counts on undrawn, as every run already does while the transport is stopped; the beat squares stay on its bars; grid cues and any other show keep their place and phase. The request's new id still refuses what was decided before it, as today's restart's does (`install-chase`'s `:restart` check, `events/handlers/timing.clj:236-240`).
    - `wrap-capture` doesn't end the session for that stop, and 02a's jump detection ignores a `:keep :all` restart.
  - **The release** dispatches `:transport/play` as today (`vibes/engine.clj:484`). The show is drawn again at the beat the music has reached, and the vibe's look comes back. That return is recorded as new voice clips and FX items from the release's beat.
  - **Record in the dark** writes the show's intent without `:playing?`, so it counts in and runs undrawn until the release. Record never lights the output. Today a Play, a grid click, or timecode taking a show over while nothing is held lights it during BLACKOUT (§1). This plan leaves that as it is, and the recorded dark ends there (02a §2).
  - **These still end a session:** Stop (the transport's), a `{:type :blackout}` binding (a plain Stop, `events/handlers/triggers.clj:173`), Record again, the show leaving the library. New and Open wait for it to end (§6).
  - **Tests:** `blackout-darkens-while-recording-test`, `blackout-keeps-the-pass-test`, `blackout-across-a-loop-wrap-test`, `transport-stop-still-ends-the-session-test`, `blackout-restart-resets-no-clock-test`; walk invariants 7 and 8.
  - **Commits:** the planning guide counts BLACKOUT as safety (tier 2, item 5), though no file on AGENTS.md's safety list changes. So R1's commits that change BLACKOUT's stop, `handle-transport-stop` or `apply-request` carry 00 S-2's trailer: `Safety-reviewed: owner approved keeping BLACKOUT inside a recording pass (2026-12-03); the output still goes dark at once`. `blackout-darkens-while-recording-test` is the test 00 S-2 asks for.
- **S-3.** Nothing here replays brighter. That is PR-P's. A `:blackout` item can only take light away.
- **S-4.** The safety stage is untouched. Recorded clips reach `projector-frame` like any cue.
- **S-5. The show lock.** No recording action joins `blocked-events` (`events/show_lock.clj:34`): Record, Arm, the inputs and the options go through, and the pass write isn't `:timeline/apply-op` either. So recording works while the lock is on (Q-R3, answered yes), switched on mid-pass too, and the lock's Undo refusal stands. Replace mode then needs PR-T's guarantee (§13) that nothing it replaces is lost. Only Clear Record Control joins it, as the other keys' Clear does (`:48`, `:72`, `:98`). Add performance tracks and Records ▸ (`:set-track-input`) go through too: they are document edits like a clip edit, one undo step each, and what they add is kept whatever Undo the lock refuses (R1's review). Record Quantization's `:timeline/apply-op` goes through as every op does; `recording-handlers-test/record-quantization-runs-with-the-lock-on-test` pins it.
- **Audience gating.** A voice clip is only ever a cue the vibe picked, so it passed `playable-cells` (`vibes/library.clj:204-214`) against the rig and maps of that moment. A show isn't gated, so if the rig later puts the clip's target in front of the audience, the show plays it there, as it would a clip made by hand. The clip keeps `:allow-audience?` (§0), and the editor marks such clips (Q-R9, §4).
- **R-1. Tempo.**
  - A show that follows the BPM records as it is.
  - A locked tempo must equal the BPM to within 0.05 BPM, or Record is refused (§7.1, Q-R4).
  - A chased show is exempt: its beats are the track's, so positions are right whatever the BPM. Only the copied cue's own animation then runs at the show's tempo instead of the BPM's, which matters for long beds and hardly for 1-beat HITs.
  - **HIT doesn't tap the tempo while a session exists** (counting in, waiting or recording), whatever `:hit-taps-tempo?` says: the integrator's call (2026-12-03, 00 §7 #29, R-1), which the owner can overrule. Every HIT press is a tap (`with-tap`, `vibes/engine.clj:294-303`). During a busking pass that would keep moving the BPM, so a show that follows it would bend its recorded beats, and each counted tap's `:align` would move the beat squares off the show's bars, against Q-R2's "the show's bars should line up to what you play to".
  - **The toolbar's TAP, a tap-tempo key and Link** still change the tempo, as a deliberate act. The clock re-anchors at the change (02a §3), so stamps stay right. But their `:align` or `:shift` moves only the global clock's phase, never the show's: the beat squares and the vibe cues' phase can still drift off the show's bars, and `:beat-offset` stays the pass start's. R-1's tempo check runs when Record starts only.
- **Phase.** Record starts a stopped show on a global bar line (§7.1). The show's bars then match the beat squares the performer plays to, and the vibe cues, which glide onto the global beat (`cue_timing.clj:53-61`, `:260-278`), sit on the show's grid. A show started earlier by Play keeps its own phase.
- **What plays while a pass records** (monitoring; it goes to PR-T's "what plays" filter as `:pass`, 03 §5, 04 §12.6):
  - In replace mode, an armed track's main lane is quiet while a pass is open, as Live doesn't play what it records over. The count-in and the pre-roll still play it. In overdub mode it plays.
  - Whatever the pass records as a layer of the vibe, the show's own items of that kind are quiet in either mode, so you see the live one you record: its bed clips while a route takes `:vibe`, its `:blackout` items while one takes `:blackout`, its FX items while one takes `:fx` (P1), and a slot's curve while one takes that fader (P2). So an overdub replaces those layers, as a replace does: its take doesn't copy them, and what no take backs goes to a Kept take first (03 C-3, 04 §11.13). An old look never stacks on a new one, nor do two curves play on one slot.
  - The live vibe voices always play.
- **After a pass: the live bed and look stay on** while the vibe is current, and BLACKOUT's release turns them on again (`vibes/engine.clj:476-484`). So playing or auditioning the take straight away would double a recorded bed clip with the live bed. 04's R-8 (answered 2026-12-03) settles this: while a show plays, its own look keeps the live FX set off its frames, and its recorded bed keeps the live bed off the lasers (Q-R10), until the operator's input hands them back. PR-P adds that an input while a pass records that show's look or bed (a route takes `:fx` or `:vibe`) hands nothing back, and that the pass's end clears its `:look` override (04 §7.7).
- **Editing while a pass records:**
  - A clip dragged, a take comped or a Quantize on the show goes in as any edit does. The pass then writes its take over what the main lane holds (03 C-3: what no take backs goes to a Kept take; 01 §7 on Quantize during a pass).
  - An armed track deleted mid-pass, or undone away with Add performance tracks, drops its role from the pass, and the pass's notice names it (02a §5). Undo brings the track back, and the next pass records on it.
  - Undo and Redo of an earlier pass's take go through mid-session, as any undo (not under the lock). `[:recording]` isn't undone, so the session goes on, and an overdub loop replays what the main lane holds from then on.
  - Closing the editor, or showing another show in it, doesn't end the session: ● REC still shows it, and Stop or Record ends it.
  - Two shows playing: only the session's show is recorded and quieted. The other plays as it is, and keeps its place through BLACKOUT.
  - A show the CDJs drive that no deck plays: the session waits (`:waiting`) until the deck plays it, or Stop or Record ends it.
  - A count-in interrupted by Record again or Stop removes the show's intent, so nothing starts at G (§6). BLACKOUT doesn't interrupt it: the count goes on in the dark.

## 12. Contract changes proposed

All of this plan's first proposals (a–n, commit `21cdf58a`) are in 00 §4 and §5 as of 2026-12-03; git keeps the table. The review asks for these:

| # | Item | Change | Effect on the other plans |
|---|---|---|---|
| o | 00 §5 S-2, §1's BLACKOUT row | "BLACKOUT's restart keeps the recorded show's run and the global clock" becomes "resets no clock (`:keep :all`) while a session exists". "These still end a session: … New and Open" loses New and Open: they wait for the session to end (§6) | the integrator; 04's `:fx/beat-offset` reasoning still holds |
| p | 00 C-7; 03 §4 C-2, §6, §8.6, §12 D3, §13 | `:pass` holds `:blackout? b` too. 03's Start here takes it; those sections don't yet | PR-T, PR-P |
| q | 00 C-2 (04 §11.12, §11.15) | a vibe change that pulsed nothing live carries `:press {… :pulse? false}`, which R1 writes from its `:vibe-change` entry, and "What a recorded show replays" says "except one with `:pulse? false`" for "except the first"; an automation item's `:recorded` is `{:session :pass}`, and `automation-items` takes `{:span :session :pass}` | PR-P |
| r | 00 C-5 | the clock finds a tick's boundary, then stamps, then reports, since stamping first put an entry after a wrap's moment past the closing pass's end; a report is made once and resent as the same object; `wrap-capture` sits between `wrap-normalize-timelines` and `wrap-history`, not "just outside the show lock" (normalizing can drop a chase marker), and watches nine paths, the session's show among them | none |
| s | 03 §13 (04 §11.14) | R1 reuses takes only when every recorded track's `reusable-take` came from one pass (the same `[:recorded :session]` and `[:recorded :pass]`), else makes new takes on all, so one pass's takes share a name and a pass | PR-T |
| t | 04 §11.12–§11.15 | folded in here: §11.12 (§0, 02a §2, §5), §11.14 (§7.2), §11.15 (02a §5, §7.2); §11.13 is PR-T's, and §11's monitoring agrees | the integrator |

## 13. Requirements on other plans

- **PR-T (T1):**
  - Implement C-3 (03 §4) as 00 has it: replace keeps what no take backs in a Kept take.
  - Render `:timeline/offset` (its probe P-9).
  - Lanes don't play (R-5, its P-3), and lane items aren't drawn on their track's main row (its P-8). If they were, R1's takes would draw twice before T2.
  - Copies keep `:timeline/start`, `:role` and `:recorded` exactly (01 §12, 03 C-3).
  - `model/playing-items` takes the render context's `:pass` `{:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` (§11). With no `:pass` it is as T1 has it.
  - `:blackout` joins `takes/no-light-types` (03 §5). It is cut to a span like a clip, not kept whole like a mark.
  - `takes/reusable-take` answers each recorded track for the pass's start; R1 reuses only a set that lines up (§7.2, 04 §11.14).
  - An overdub take doesn't copy the layers the pass quiets (§11, 04 §11.13).
- **PR-Q (Q1, Q4):**
  - `model/quantize-items` and the `:quantize` op accept lane items, press items and group clips, as 01 §4 has them.
  - The op's label is "Record Quantization" with `:pass`.
  - Q4 builds the Record Quantization chooser, Record Quantization ▸ in the editor's Quantize menu (`timeline-quantize-menu`, 01 §4), setting `[:ui :timeline-prefs :quantize :record]`; R1 reads it once when Record starts.
- **PR-P (P1, P2):**
  - `replay/fx-items` and `replay/automation-items` take 02a §5's inputs (04 §7.8) and return items without `:track-id`, which `add-take` sets. A pass can change vibes, so `fx-items` takes each change's `:vibe` and `:vibe-name` from the change, not one `:vibe` for the pass.
  - P1 adds the `:fx` input and the `fx-items` call; P2 adds the fader inputs and the `automation-items` call. Both go through R1's path (02a §6), not a second one.
  - `timeline.replay` mustn't require `timeline.recording`, which requires it from P1 on.
  - Press items mean what 00 C-2 says, with `:pulse? false` on a vibe change that pulsed nothing live. R-8 covers the bed (Q-R10).
  - A playing `:blackout` item darkens its show's own frames for its span (04 §7.5). A `:vibe` change inside one pulses nothing at replay, as it pulsed nothing live: R1 writes it `:pulse? false`.

## 14. Questions for the owner

**All answered (2026-12-03).** Q-R1 is changed by the owner. Q-R2 (as recommended, with its count-in) and Q-R3 (yes) are the owner's answers too. The rest take their recommended option, as this folder's rule has it (`plans/2026-11-19-zones/10-questions.md:5`). 00 §7 lists them as #10–#18 and #24, with the same answers.

1. **Q-R1. BLACKOUT while recording** (00 §7 #11). **Answered: BLACKOUT stays inside the pass, which records the dark.** The owner's words: "maybe we shouldn't have blackout end the recording pass. this is because a timeline recording could use blackout as part of their busking workflow, so let's keep those as parts of the recording." So it works as §11 S-2 and §7.2 describe: a `:blackout` item, the show counting on undrawn, and replay darkening (PR-P). The options were: end the pass at BLACKOUT and keep it (was recommended); the same, with replay dark to the track's next clip; throw the pass away.
2. **Q-R2. How Record starts a stopped show.** **Answered: as recommended, with the count-in.** The owner's words: "The show's bars should line up to what you play to, but i don't see why we can't do a count in when we're just recording." Record waits for the next bar line of the beat squares, then counts in N bars (None, 1, 2 or 4), and starts the show at the cursor's bar. Only Record counts in, never Play (§7.1). The other option was Live's: exactly N bars after the press, wherever that falls.
3. **Q-R3. Record while the show lock is on** (00 §7 #13). **Answered: yes,** with replace keeping what it replaces as a take. Undo stays refused, as now (§11). The other options were overdub only while locked, or no recording while locked.
4. **Q-R4. Tempo** (00 §7 #14). **Answered as recommended:** refuse when a locked tempo isn't the BPM, and allow shows the CDJs or timecode drive. The other options were setting the BPM to the show's while recording, and recording anyway.
5. **Q-R5. Record Quantization and Undo** (01 Q-1). **Answered as recommended:** its own undo step after the take, as in Live. The other option was making it part of the pass's one step.
6. **Q-R6. A show with its own zone pattern on.** **Answered as recommended:** Record refuses to record into it.
7. **Q-R7. A pass in which a track recorded nothing.** **Answered as recommended:** it leaves that track alone. The other option was recording silence, as Live does.
8. **Q-R8. What a pass records** (00 §7 #10). **Answered as recommended:** the five vibe controls in R1: HIT, ACCENT, FLASH, VIBE with its bed, and BLACKOUT's dark (Q-R1). Grid clicks and the map and pattern pads come in R3.
9. **Q-R9. Recorded clips that could now reach the audience** (the rig changed after the take). **Answered as recommended:** the editor marks them, and they play as any show clip does.
10. **Q-R10. The live bed after a pass** (04 §11.9). **Answered as recommended:** a show that plays a recorded bed keeps the live bed off the lasers, as R-8 keeps the live look off, until the operator's input hands it back (04 R-8). PR-P builds it.

**Decided by the integrator (2026-12-03, 00 §7 #29 and R-1; the owner can overrule):** while a session exists, HIT doesn't tap the tempo, whatever `:hit-taps-tempo?` says (§4, §11 R-1). It was this review's concern on Q-R4: every HIT is a tap, so a busking pass would keep moving the BPM, bend a BPM-following show's recorded beats, and move the beat squares off its bars. The toolbar's TAP, a tap-tempo key and Link still can.

## 15. Phases

- **R1 · Record** (L, the six steps of §8):
  - R1.1, the pins;
  - R1.2, `timeline.recording` and its tests;
  - R1.3, the clock and render (`:at-global-beat`, the restart's `:keep :all`, playing past the end, the recording step with its look and fader capture, the `:pass` hand-off, the scorecard metric and contact sheet);
  - R1.4, events and state (the domain, `wrap-capture`, the handlers, `:set-track-input`, `{:type :record}`, BLACKOUT's `:reason` and `handle-transport-stop`'s `:keep`, HIT's tap off while a session exists, New and Open's wait, `reset-session`);
  - R1.5, the views (Record and its menu, Arm and Records ▸, the overlay, the count-in, F9, ● REC);
  - R1.6, the walk.
  - **Done when** §8's R1 tests pass, the 200-seed sweeps of `RECORD_FUZZ` and `RECORD_S1_FUZZ` pass, the scorecard holds, kondo and the reflection check are clean, the contact sheets are named in the as-built note, and the full unit and UI suites pass once on the merged tree.
- **R2 · Capture** (M). The always-on log and global stamps (02a §6); `:recording/capture` and `timeline-record-capture`; a learnable `{:type :capture}`. Capture takes what was played since the last 2 bars without a press, up to the window, and writes it on the armed tracks as one take ("Capture"):
  - With the show playing, each entry lands at the show's beat for its global beat, at the offset between the two clocks now (one tempo, R-1).
  - With the show stopped, the phrase lands at the cursor's bar, keeping its place in the global bar.
  - The BPM is never changed: the global clock is the tempo you played to, so there is nothing to detect (Live's tempo detection, 19.10.1, has no counterpart).
  - **Done when** `recording-test/capture-…` and `recording-handlers-test/capture-…` (playing, stopped, empty window, the window's end) pass, and the walk gains Capture steps.
- **R3 · More inputs** (M, Future; Q-R8 puts them after R1): grid clicks as voice clips from their cells, and the map and pattern pads after an S-1 decision of their own. **Done when** its plan amendment's tests pass.

## 16. As built (R1)

On `performance-recording/r1`, on top of Q1, Q2 and T1 (`91000451`), 2026-12-04, macOS arm64, with the integrator's suites running beside it:

| Step | Commit | What |
|---|---|---|
| R1.1 | `5397c25d` | `persistent-test/recorded-show-holds-the-record-keys-test` (T1's fixture holds every §0 key; the fixture itself unchanged), `triggers-test/unknown-action-plays-nothing-test` |
| R1.2 | `9ac8fb6f` | NEW `laser-show.timeline.recording` (capture, stamps, passes, `pass-takes`, `write-pass`, `start-plan`), `recording-test`, the S-1 property `recording-property-test` |
| R1.3 | `98c47a87` | `show-time/step`'s recording step, `:at-global-beat`, playing past the end, the `:keep :all` restart, `:wall-ms`/`:faders` from `tick!`, the render's and the contact sheet's `:pass`; NEW scorecard metric `:tick-recording` |
| R1.4 | `903055e6` | NEW `[:recording]` domain, `events.handlers.recording` with `wrap-capture`, `:set-track-input`, `{:type :record}`, BLACKOUT's `:reason`, `handle-transport-stop`'s `:keep`, HIT's tap off in a session, New/Open wait, `reset-session`, `:recording/clear-control` under the lock; `recording-handlers-test` |
| R1.5 | `e03617fb` | NEW `views…timeline.recording` (Record, Record ▸, the pass overlay), Arm and Records ▸ in the header, the count-in readout, F9, ● REC, Q-R9's mark; `ui-test.timeline-record-test` |
| R1.6 | `6cfaa9fd` + the fix commit | `recording-walk-test`; the 200-seed sweep found two bugs, fixed with their regressions (below) |

**What the sweep found.** `RECORD_FUZZ` seeds 65/85: entries logged between Record and the clock's first tick were stamped "before every pass" after the tick had opened pass 1, so they went to pass 2's carry and a ducked bed was recorded twice over pass 1 (`entries-before-the-first-tick-are-the-first-pass-carry-test`). Seed 57: a seek before the run started back-dated the first pass to the cursor (`a-seek-before-the-run-starts-opens-where-the-show-is-test`). Seed 135 was the walk's own check (it grouped overdub copies of another session's pass with the new pass).

**Results.** Full unit suite on `f3b244b9`: 2,767 tests, 672,902 assertions, 0 failures. Full headless UI suite on `6cfaa9fd`: 510 tests, 3,436 assertions, 0 failures (the fix commit after it changes only the recording ns and two theme colours; `ui-test.timeline-record-test` re-run green on it). `RECORD_FUZZ_SEEDS=200`: green, 929 passes written; `RECORD_S1_FUZZ_SEEDS=200`: green. The first sweep (before the fix) failed seeds 57, 65, 85 and 135. Kondo clean; reflection at its baseline. T1's pins (`takes-pin-test`, `recorded-show-round-trips-test`) never changed and stayed green; `legacy-shows-test` too.

**Scorecard** (bytes per call, escape analysis off, macOS arm64), before R1.3 → after: `:tick` 8,249,799 → 8,250,671 (+0.01 %), `:tick-show-plain` 718,872 → 719,569 (+0.1 %), `:tick-show-takes` 742,626 → 743,322 (+0.1 %), the rest unchanged; NEW `:tick-recording` 1,140,028, its baseline (the plain show with a session, a 1,000-point HIT voice, an armed track quieted, an unwritten 1,000-stamp report resent, fader 1 moving every call with its store write). No speed claim: the no-session cost is inside the band, and the recording overhead alone is *unverified* (the metric includes the HIT cue's render).

**Contact sheets** (`probes/r1_sheets.clj`, into `debug-output/`): `r1-pass-before-oldcode.png` (the show, Intro's star and HIT's square, on `9ac8fb6f`, before the render change) and `r1-pass-before.png` (the same on R1, no session) are the same bytes; `r1-pass-replace.png` (a replace pass recording HIT) has HIT's square gone and Intro's star on every laser; `r1-pass-overdub.png` is the before sheet, byte for byte (overdub quiets no main lane).

**Deviations and readings.**
- `pass-takes [session log report]` gives the items by role and the carry; the take plan (reuse, names), the routing to tracks and the write are `write-pass [state report]`, since they need the show.
- `start-plan` takes `:t` (the press's wall time, the event's for a button) apart from `:input-time` (which dates the count-in's bar line back), and `:master-cell`.
- The session waits for passes in order (`:next-pass`): a report ahead of the one it waits for changes nothing and is resent.
- A first pass whose show is already more than 100 ms past the punch-in (a seek before the run started) opens where the show is; past a Punch brace's end, never.
- The Record ▸ menu is an icon button.
- **R1 views, finished** (`performance-recording/r1-ui`, on `0b489038`, 2026-12-04, macOS arm64 with other agents' JVMs running). R1 had left out the clips growing as rectangles and the count-in's blink; both are built:

| Commit | What |
|---|---|
| `7d5e1530` | NEW `recording/draw-passes`, `pass-view-spans` and `pass-spans` (pure): every pass the clock has that app state hasn't written, as item-like spans (type, role, start, length, a clip's name and offset, an FX item's name and effects) equal to what its write lays, role by role. Each pass is folded entry by entry from the session's carry (or what the pass before it leaves open), cached from tick to tick and fed only what the clock stamped since; an entry stamped before its pass opened folds it again. NEW `laser-show.timeline.recording-spans-test` |
| `c4c7a3a4` | `clock-view/blink!` and `fresh-tick`, which the zone map and pattern pads' `redraw-blink!` now uses too |
| `07ad541d` | the ●: `redraw-record!` sets `:count-in` and `:blink` from the tick; the CSS states are compound selectors |
| `5c0535fb` | the overlay draws the passes' spans as the lane canvas will draw the items; the marks and `tl-record-dark` go |
| `4537b5d4` | the overlay's paints are made once a render, not per span per tick (gone with its copies in `54daa5d5`) |
| `62a1bc4f` | the Perform tab's ● COUNT-IN ends with the tick's count-in: `subs/recording-status` claims only `:recording` or `:stopping` (with `:session-id` and `:count-in-at`), and NEW `rec-view/counting-in?` reads the tick for the ● and `vibe-rec` alike |
| `54daa5d5` | NEW `views…timeline.draw`: the lanes' item drawing (`crisp`, `draw-hatch!`, `draw-outline!`, `draw-clip!`, `draw-mark!`, `draw-blackout!`, `draw-overlaps!`), moved from `timeline_editor.clj`, which refers them; the overlay's copies go |
| `a8fa33d7` | Records ▸ Fader 1 and Fader 2, after Look: `recording/roles` gains `:fader-1` and `:fader-2`, which only Records ▸ reads (Add performance tracks keeps its five, the presses are `pulse-roles`); Arm was already enabled for any input |
| `61bce7fe` | the recorded fader's curve is checked at a peak and a trough the write's thinning keeps |
| `c1f3ac95` | the overlay draws a recording fader's curve, growing to the playhead: NEW `recording/fader-spans`, outside the fold |

- **What the overlay draws.** Every unwritten pass, in pass order: a closed one stays until app state has written it, so nothing blinks out between a pass's end and its write (and a pass the clock has let go of that the rendered state doesn't show written yet is drawn from the cache). For each: in replace mode its quieted rows shaded, for the open one the red band, then its spans in view on the main rows of the tracks its roles route to, each as the lane canvas draws the item (`draw-clips!`): a voice clip's body, top edge and name, growing to the playhead while open; a press's tick; the dark as a `:blackout` item (inset and outlined, where R1 drew a full-height band); an FX item with its effect count; a fader's `:automation` item, its curve from the pass's samples (below); overlaps hatched within a pass; a muted or auditioned track's items dimmed; and the summary bars on every folder row above a routed track (a collapsed folder's tracks show only there). A closed pass lies under the open pass's shade and band, as its written copies will. Drawing is clipped to the lanes, below the ruler. Nothing is left that only a mark could show, so the marks are gone.
- **Only what is in view (02a §7).** A search of the log by stamp, as 02a §7 has it, finds where the view starts, but not what is open there: a bed started minutes before, its role (which routes it to a track) and its start, or the floor that keeps a voice from starting before the last of its kind ended. So each pass's fold is kept on the canvas: a tick finds its new entries by seq (a binary search) and folds those alone; the view then reads the closed spans that end within 8.3 beats of it, twice the lag below (they close in nearly the order they end) and those longer than 8 beats, which are few, plus the open ones. The look's changes are put in beat order, as `replay/fx-items` sorts them, once no later stamp can lie before them: 4.16 beats (250 ms at 999 BPM, a show's fastest locked tempo) behind the newest stamp, and before the entry that brought the stamp there is folded (both round 3, below; R1's views had 2.5 beats at 600 BPM, and committed after the entry).
- **The ●.** Red while a session records; orange in the count-in, dark on each beat's second half of the tick's global beats (the readout's beats); steady orange with no fresh tick, or before the session's first tick. The tick alone tells the count-in from the pass: the session keeps `:start :at-global-beat` all through, so `subs/recording-status` said `:count-in` for the whole of a session Record started from a stop, and the Perform tab's ● COUNT-IN lasted through the pass. Fixed in `62a1bc4f`: `recording-status` now says only what app state knows (`:recording` or `:stopping`, with the beat the session waits for as `:count-in-at`), and `rec-view/counting-in?` (since round 3 `recording/counting-in?`, which the readout reads too) decides from the tick (its `:state` while its `:recording` names the session, else whether the session has a count-in beat), for the ● and `vibe-rec` alike. The track headers read only `:show-id`. `.tl-record-on` and its states are compound selectors (`.tl-record.tl-record-on…`): cljfx's registered map isn't written in its order, and `.tl-record` came last and overrode them.
- **Tests, focused, headless where UI.** `recording-spans-test`: red first (`No such var: recording/pass-spans`), then 5 tests, 2,145 assertions, green: §7.2's pass (with the look) against `pass-takes` and against `write-pass`'s main-lane copies, track by track; random passes against `pass-takes` (`RECORD_SPANS_FUZZ`, seeds 20261204, 7 and 4242, 40 passes each, shrunk on failure; two mutations, the look's changes in seq order and no floor for a voice's start, each fail it); 200 random views against the whole pass's spans; a 10,000-entry pass that folds nothing on a tick with nothing new and gives the 64 spans of a 16-beat view; on the clock (a loop's wrap, a seek, a Stop; replace and overdub), every unwritten pass drawn each tick, the open one ending at the playhead, and each pass's last spans its written items. `recording-test` 43 tests green, unchanged. `ui-test.timeline-record-test`: red first (the three new tests and the changed `count-in-readout-test` timed out on the old views), then 13 tests, 56 assertions, green (14 with the fix round's): `record-button-blinks-in-the-count-in-test` (lit, dark, steady when stale, red once the pass records, by pseudo-class and CSS text fill), `overlay-draws-each-clip-as-it-grows-test`, and `a-written-pass-looks-as-it-was-drawn-test` (the HIT row and its folder row, drawn by the overlay before the write and by the lanes after it, differ by at most 1 in a channel: the composited canvas rounds once more). The fix round's `perform-tab-counts-in-then-records-test` (a 1-bar count-in from a stop, the clock running: ● COUNT-IN and the ● orange while the tick counts in, then ● REC and the ● red once its pass records): red first on the old code (it timed out waiting for ● REC), then green with `ui-test.perform-test`, 40 tests. After the move to `timeline.draw`: `timeline-record-test`, `ui-test.timeline-editor-test` and `ui-test.takes-test`, 70 tests, green, the pixel test still within 1 per channel. The faders (round 2): `records-fader-1-records-its-curve-test` (Records ▸ lists both faders; Fader 1 sets the input; Arm is enabled with only that input; a pass with fader 1 moving through the input store, MIDI CC 7 learned in `[:config :input :macro-map]`, writes an `:automation` item of slot `:slider-1` in the track's Take 1 and its main-lane copy), red first (it timed out waiting for Records ▸ Fader 1); `fader-spans-are-the-curves-the-pass-writes-test` and `fader-spans-keep-to-what-is-in-view-test`, red first (`No such var: recording/fader-spans`), the second failing 74 times when each column's highest sample is dropped; `overlay-draws-a-fader-as-it-records-test` and `a-written-fader-looks-as-it-was-drawn-test`, red first on the old overlay. Green: `recording-spans-test` 7 tests, `recording-test`, `ui-test.timeline-record-test` 17 tests and `ui-test.takes-test`, headless. The pads' blink: `zones-test` `pending-pad-says-it-waits-test` and `map-pad-switches-the-map-test`, `zone-patterns-test` `pending-pattern-pad-says-it-waits-test` and `cycle-pad-resumes-test`, green. `colour-literals-test` and `docs-test` green; kondo clean at `--fail-level warning` on `src test`; the reflection check at its baseline. The full suites were not run (the integrator's).
- **One redraw's allocation** with a 10,000-entry pass (2,500 HIT taps, the last 20 beats in view, 74 spans drawn), bytes per call as the scorecard counts them (escape analysis off, 3,000 calls to warm, 500 measured), a probe on this Mac with other JVMs running: 93,322 since the overlay draws with `timeline.draw` (`54daa5d5`), of which `draw-passes` and `pass-view-spans` 6,612; its own copies, with each row's colours made once a render (`4537b5d4`), drew for 67,266, and before that 107,682. With a 1,000-entry pass the numbers were the same, so a redraw costs what is in view, not the log. The rest is JavaFX's drawing (`save` and `clip` for each clip's label, as the lane canvas does) and `layout/clip-rect`'s vectors. Since `c1f3ac95` the same pass without a fader counts 95,530 (each redraw asks for fader curves too); with fader 1 moving through all ten minutes (36,000 samples, 519 in view, 39 drawn) 242,194, of which `fader-spans` 108,740 (`replay/thin` about 99,000 of it) and `layout/automation-points` 21,778. The probe was a one-off in the temp folder, not committed.
- **Readings and what is left.**
  - The overlay draws its spans with `timeline.draw`'s `draw-clip!`, `draw-mark!`, `draw-blackout!` and `draw-overlaps!`, the lane canvas's own, and a row's `{:color :dimmed?}`, as the lanes give them (`54daa5d5`; the copies are gone). Moving them took `draw-clip!`'s `#808080` fallback to `cc/tl-text-muted`, the same colour, as a new file holds no colour literal, so `timeline_editor.clj`'s count in `test-resources/colour-literal-baseline.edn` went from 4 to 3, and to 2 with the summary bars (round 3).
  - A pass's write still moves rows: it shows the tracks' take lanes (`:show-takes`, T2), so the rows below a recorded track move down a lane. The items keep their main row, start and length.
  - In overdub, the hatch where a new clip overlaps an older main-lane clip, and the start order the lanes draw them in, come at the write; the overlay hatches only within a pass and draws over what the lanes have.
  - **Faders.** Records ▸ lists Fader 1 and Fader 2 after Look (`a8fa33d7`), so a track records fader automation from the editor; R1 had left them out of `recording/roles`, which is all Records ▸ reads. While a pass records a fader, the overlay draws the `:automation` item its write will make, from the pass's samples, which reach the snapshot for free (the tick's recording runtime holds them, by pass: open, closing or reported): `recording/fader-spans` gives it only once the fader moved, as `automation-items` does, from the pass's start to the playhead, its points those of the samples about the view (a binary search to the view's start, each pixel column's first, lowest, highest and last, one more each side) thinned as the write thins them (`replay/thin` at 0.004), and `timeline.draw`'s `draw-clip!` draws it through `layout/automation-points`, as the lanes draw the written curve. A sample lies within 0.004 of the drawn line's reach in its pixel column (`fader-spans-keep-to-what-is-in-view-test`), and the written curve's row and folder bar match the overlay's within 2 in a channel over the item, which the curve crosses, and 1 elsewhere (`a-written-fader-looks-as-it-was-drawn-test`, round 3).
  - The fold relies on 02a §3's bound: a stamp lies at most 250 ms before one logged earlier. After a stall of more than 1 s the clock's re-anchor can break it; the overlay may then draw a span amiss until the write, which is unaffected.
- **Asks, built in the integrator's fix round** (2026-12-05): the Perform tab's ● COUNT-IN (`62a1bc4f`) and one ns for the item drawing (`54daa5d5`), both above.
- **Round 3** (2026-12-05, macOS arm64, lane `gaps` running beside): the fold's review (`reviews/r1-ui-fold.md`, at `bc75140f`: 2 should-fix, 5 nits), the views' (`r1-ui-views.md`, at `9059ac3e`: 1 should-fix, 9 nits), audit R #2 and #11 (`audit-r.md`), and the integrator's ask for `thin-run`. Each behaviour change has a test that failed first; a refactor or test-only change says so:

| Commit | What |
|---|---|
| `c7ce3f31` | fold should-fix 1: `sp-step` raises `:max` and commits the look changes now due before the entry's own `case`, not after, so a change held pending across a stretch with nothing logged (a long BLACKOUT) no longer goes in after a span that ends much later, where `pass-view-spans`' search on ends missed the dark's band, a vibe change's tick or a FLASH's FX item until the write. NEW `view-spans-of-random-passes-with-gaps-test` (the random passes with gaps of 10 to 40 beats, 100 random views each, shrunk on failure): red first (seed 20261204: 6 of 30 passes had views wrong, 3 to 14 of 100 each), green over 9,000 views |
| `fbb20fa2` | fold nit 5: `span-lag` at 999 BPM (`model/clamp-tempo`'s cap, 4.16 beats), its docstring saying the search margin is twice it and only a global BPM above 999 (Link, the toolbar) could go further. `sp-random-events` takes how far a late stamp may lie behind; NEW `spans-agree-up-to-the-fastest-tempo-test` (4.1 beats): red first at 600 BPM (3 of 120 passes disagreed) |
| `b8fb4200` | fold nit 6, views nit 6: a stamp that isn't finite no longer holds `:max`, and so the open pass's end, at NaN; `draw-passes!` restores its clip in a `finally`. NEW `a-stamp-that-isnt-finite-leaves-the-open-pass-drawn-test` (red first: end `##NaN`, nothing in view) and `overlay-restores-its-clip-when-a-draw-throws-test` (a colour `Color/web` refuses; red first: 3 states left saved after 3 throws) |
| `1c2edd1f` | fold should-fix 2, nit 7: `pass-spans` gives the faders' curves too (`fader-spans` over the whole pass); the random comparison routes both faders, gives each pass random samples (none, still, moving with a NaN now and then) and compares every role, with an automation item's slot and points, and an entry kind neither fold knows now and then; NEW `an-entry-kind-neither-knows-is-ignored-alike-test`. Red first: with the fader roles compared, `pass-spans` disagreed on every pass with a moving fader. `pass-takes`' docstring names its copies in the overlay (`sp-step`, `fader-spans`) and the test that compares them, `sp-step`'s names `pass-takes`; the ns, `pass-view-spans` and `pass-spans` docstrings say where the curves come from |
| `a8fde517` | fold nits 3, 4, tests only: NEW `a-pass-is-drawn-from-the-cache-until-the-render-sees-it-written-test`, the review's probe 2 A as three passes carrying a voice, a press, the dark and a look cell: drawn one write behind the clock, pass 1 is still drawn, from the cache; across each write the later passes' folds are the same objects; passes 2 and 3, folded before the ones ahead were written, are what their writes lay. Red with the cache's `reduce-kv` taken out, and with `sp-carry` giving `{}`, by hand. `a-long-pass-folds-each-entry-once-test` counts under `with-redefs-fn`: 206 span ends read for a 16-beat view of 5,000 spans (bound 400; a scan reads 10,000), one `sp-step` for a new entry; red with a full scan and no cache by hand |
| `bf914737` | the integrator's ask: `replay/thin-run` reads its points with `nth`, not by calling the vector, which boxed each index. Probe (Apple M1, 8 cores, no other busy JVM, escape analysis off): `replay/thin` of 519 samples 99,339 → 36,603 bytes a call, of 36,000 samples 9,308,077 → 2,831,221; output equal to the old one's on 10,000 random runs; `replay-test` (the golden and `thin-keeps-every-sample-within-epsilon-test`) green before and after |
| `b26b40e8` | views nit 7, a move: `counting-in?` is `recording/counting-in?`, beside the words at the top of `timeline.recording`; the Perform tab no longer requires the editor's view. NEW `laser-show.timeline.recording-count-in-test` (its own namespace, as `recording-test` is lane `gaps`') |
| `9f4e2c50` | views nit 8: the readout subscribes to `subs/recording-status` and counts in only while the tick names that session and `counting-in?` says so, the ●'s and `vibe-rec`'s rule. NEW `readout-counts-in-only-for-app-states-session-test` (a stale tick of a dropped, then of a replaced session): red first |
| `28f04feb` | views nit 4: ● REC's texts are built when `rec-label` renders; `redraw-rec!` picks one. Probe (as above, on the FX thread): 254 → 22 bytes a redraw, the probe's loop alone being 22 |
| `84e083f5` | views nit 5, a refactor: `draw/summary-color` and `draw/draw-summary-bar!` draw a folder's summary bars for the lanes and the overlay, one fallback grey (text-muted, as `#808080` was); `timeline_editor.clj`'s colour literals 3 → 2, the baseline lowered |
| `fc64609f` | views nit 9, a refactor: the lanes call the shared drawing as `draw/…`; `draw.clj`'s docstring names `visual-editors.timeline.recording/recording-overlay` |
| `4108ca02` | views nit 10, tests only: `ui/node-pixels` gives the snapshot's `:width` and `:height` in its vector's metadata, which `tr-pixels` reads; the ●'s expected fills from `theme/base-colors` |
| `d6edb9ea` | views should-fix 1, nit 2, tests only: both pixel tests `^:os-specific`; at most 1 in a channel, and 2 only where text or a curve lies over a body (HIT's label rect, as `draw-clip!` clips it; fader 1's item), placed from the lanes' own view, rows and written items; their first check looks only inside the written label rect, which lies before the playhead's line. On macOS: HIT 1 inside the label (156 pixels differ), 1 outside (402); the fader 2 inside its item (261), 1 outside (588). With the overlay drawing no span, by hand, the first check fails |
| `64750906` | views nit 3: NEW `a-muted-tracks-pass-looks-as-it-was-drawn-test` (HIT muted; `^:os-specific`): red with `:muted?` dropped from `row-targets` by hand (1,620 pixels, by up to 128) |
| `16d4280c` | audit R #2: the ● and Capture are each the graphic of a label carrying its tooltip (`timeline-record-hint`, `timeline-record-capture-hint`), as Arm's hint is, since a disabled control shows none. NEW `disabled-record-and-capture-say-why-test`: red first (no wrapper) |
| `e14744a5` | audit R #11: Capture's tooltip says the look and the faders only Record takes, and §17 says why ("The pads only"); `capture-button-keeps-what-was-played-test` reads it, red first |
| `67629295` | test only: `fader-spans-keep-to-what-is-in-view-test` works out each pixel column's reach once, 10.1 s → 1.6 s, the same 501 assertions |
| `6d3c674f` | test only: the unknown entry kind is `:no-such-kind`, not `:grid-click`, which R3 might use |

  - **Why the overlay keeps a second fold** of `pass-takes`' item logic rather than calling it: `pass-takes` filters and sorts the whole log on each call and deep-copies every voice's cue and look cell, so drawn on each tick it would cost the whole pass every 16.7 ms on the FX thread; and folding `pass-takes` itself in steps changes the write's tested code. So `sp-step` mirrors `pass-takes`' `case`, and `fader-spans` `automation-items`, and three things hold them together: each one's docstring names the other, the random comparison (`spans-agree-with-pass-takes-test`, `spans-agree-up-to-the-fastest-tempo-test`) compares them on every role with the faders, and both pass over an unknown kind alike. The review's follow-up, `pass-takes` as the fold plus a last step that makes the items, so the two match by construction, is left for its own step.
  - **Tests run, focused, headless where UI** (each after its commit, again at the end): `recording-spans-test` 12 tests and `recording-count-in-test` 1, 3,008 assertions; `replay-test` 20 tests; `recording-test` 43 tests, untouched (86 tests with `colour-literals-test` and `docs-test`, 3,449 assertions, green at the end); `ui-test.timeline-record-test` 21 tests, `ui-test.timeline-editor-test` 44 and `ui-test.takes-test` 12 (77 tests, 475 assertions, green at the end, no WARN or ERROR line); the three `perform-tab` UI tests; `colour-literals-test` and `docs-test`; kondo at `--fail-level warning` on `src test`; the reflection check at its baseline. No suite, sweep or timing test (the integrator's).
  - **Deviations.** `counting-in?` sits beside the words at the top of `timeline.recording`, not beside `live-state` as the review has it: that is the clock's part, which lane `gaps` edits. `ui/node-pixels` (`ui_test/testfx.clj`, shared) gives its size in metadata, its pixels and callers unchanged, rather than a second helper. The idle ●'s CSS-order nit (`.tl-icon-button` and `.tl-record` both set the text fill at one specificity) is left: making it `.tl-icon-button.tl-record` would tie the on-states' compound selectors with it, so it is no one-line fix. The drop ghost's `#808080` stays, not being an item's drawing. The pixel bound off macOS is *unverified* here: the branch's CI run is the check (both tests are now `^:os-specific`, so every OS runs them).
  - **Left:** the follow-up above; the bound on Linux and Windows, by the branch's CI run. (A NaN pass start folding the pass again every tick, the review's probe B4, is fixed in round 4.)
- **Round 4** (2026-12-06, macOS arm64, lane `gaps` and other agents' JVMs running beside): master (`3a4b5257`, default-project phases 1-2) merged in as `34088cd6`, with no textual conflict; `recording-spans-test` now starts on `test-support.starter`, where master moved `state.templates`. Then:

| Commit | What |
|---|---|
| `e24ffd05` | fold nit 6's last part (probe B4): `draw-passes` matches a cached fold's start with `Double/compare`, not `==`, so a NaN start no longer folds its pass again from the whole log every tick. NEW `a-start-that-isnt-finite-is-folded-once-test`: red first (2 entries folded again on a tick with nothing new, a fresh `:acc`) |

  - **Tests run, focused, headless where UI:** `recording-spans-test` 13 tests and `recording-count-in-test` 1 (3,010 assertions); `recording-test`, `replay-test` and `recording-handlers-test` (94 tests, 524 assertions); `ui-test.timeline-record-test`, `timeline-editor-test`, `takes-test` and `perform-test` (103 tests, 662 assertions, no WARN or ERROR line); `colour-literals-test` and `docs-test`; kondo at `--fail-level warning` on `src test`. All green. No suite, sweep or timing test (the integrator's).
  - **Left:** nothing of the review's follow-up, `pass-takes` as the fold plus a last step that makes the items. The owner's call (2026-12-07): the two folds stay as they are, held together by the docstrings and the random comparison above, since the rewrite changes the write's tested code and nothing it does. The idle ●'s CSS-order nit and the drop ghost's `#808080` stay, as round 3 says. The pixel bound off macOS, by the branch's CI run.
- Q-R9's mark is a red corner on the lane canvas, from `subs/recorded-audience-clips`, which recomputes on every state change while the editor is open (*unverified* cost; only recorded clips are checked). Its UI test checks the subscription's ids, not pixels.
- F-3 is fixed on master, so §1 and §11 S-2 now say the press itself goes dark in its own write; `:reason :blackout` only chooses the restart.
- The walk has no CDJ show (`chase-episode-change-is-no-boundary-test` covers the chase on `clock-step` directly); it checks invariant 8 per event (wrap-capture, given the inner wrappers' result, changes only `[:recording]`) rather than with a twin world; invariant 5 is covered by `stamp-examples-test`, not the walk.
- `unknown-action-plays-nothing-test` pinned `{:type :record}` in R1.1 and moved to R2's `{:type :capture}` in R1.4, when `:record` got its branch.
- **R1's review (2026-12-04), fixed:** Exit and closing the main window wait for the take as New and Open do (`exit-waits-for-the-take-test`); a closed pass is reported 250 ms after it closes, so an input dated back into it lands on its side of a seek or wrap (02a §3 rule 4); a voice never starts before the last of its kind ended in the pass, and a press keeps its own input's beat (R-2), found by the walk's new ledger (seed 4: a MIDI release dated before a pad's press overlapped two beds); the count-in readout counts the beat it is in (`count-in-label-test`) from the tick's beats; the audience mark's subscription returns `#{}` at once without a recorded clip and otherwise reads only the show's items and the rig's parts; Records ▸ has ids and a UI test; Arm's hint sits on a label around it, since a disabled control shows no tooltip. The walk now keeps its own ledger of each press (its wall time and the show's beat at that step) and checks, as each session ends, that every press played in a pass is one `:press` item within 0.05 beats of that beat and every press item one of its presses; and invariant 7 after every tick. Its floors: three passes and half a checked press a seed; the 200-seed sweep after the review wrote 966 passes and checked 163 presses against the ledger, green (`RECORD_S1_FUZZ_SEEDS=200` green too). A press the clock will move before stamping (a restart or seek not applied yet, a run not started) is in the ledger as unknown: it may match an item but needn't.
- `commit-pending-switch` lands a pending map switch at BLACKOUT's `{:keep :all}` stop too, in the dark, as at any Stop today; its docstring says so.
- The intent keeps `:at-global-beat` after its run exists: only events write intents, so dropping it would take an event per Record, and it is harmless once the run exists (`waits?` checks the run first). The one case it matters: the clock restarted mid-count-in (`show-clock/start!` resets show time), when the show waits for G on the new count, as a count-in should.
- The Perform tab reads ● REC, ● COUNT-IN, ● FINISHING (not §4's WAITING: a chased session waiting for its deck shows ● REC; the clock's `:waiting` is only in the snapshot).
- Left for later: the look's FX items (P1) and the faders' automation items (P2) are logged and sampled but make no items; Record Quantization runs from the session's `:quantize`, which Q4's chooser will set.

## 17. As built (R2)

On `performance-recording/r2`, on top of `031efcbb` (Q1–Q4, T1, T2, R1), 2026-12-04, macOS arm64:

| Commit | What |
|---|---|
| `90bf7039` | the always-on log (`recording/capture-always`: no session, cut back to `capture-window-ms` 120 000 with 10 s slack; open voices at `[:recording :capture-live]`), the clock's global stamps (`recording/capture-step` into show time's `:capture`), `:show-clock/read {:capture? true}` (`recording/capture-clock`), `:recording/capture` (`recording/capture-plan`), `{:type :capture}` in `action-event`, `:recording/clear-control {:action :capture}`; `write-pass`'s take laying shared as `lay-takes`; NEW scorecard metric `:tick-capture`; `recording-test/capture-…`, `recording-handlers-test/capture-…`, `triggers-test/capture-binding-captures-test` |
| `8599e60d` | `timeline-record-capture` beside Record, Record ▸ `timeline-record-capture-learn` and `-clear`, `subs/capture-bound?`; `ui-test.timeline-record-test/capture-button-keeps-what-was-played-test`, `learn-capture-control-test` |
| `d20f50ea` | `recording-walk-test` gains `[:capture]` steps and their check (no transport, vibe engine or BPM change, at most one undo step, no take removed or item changed, nothing written while a session exists, takes named "Capture" or Kept) |
| `316fa0c0` | the sweep's fix (below), `docs/RECORDED_SHOWS.md`, the engine walk's "changed no more than" checks leave the always-on log out |
| `c2affaca` | R2's review, each with a test that failed first: `:next-seq` survives `reset-session` (New, Open) and `capture-step` starts afresh when the log's seqs go back below what it stamped; the mark is per Capture (`[:recording :captures]`, `{:id :show-id :seq}`, the newest 32) and only one whose take is still in its show counts, so Undo gives the phrase back; with the show playing, Capture refuses across the loop's last wrap ("Capture with the loop off, or Record: …") or after a seek or new run of the show (the always-on log's NEW `:jump` entries); a restart tick's stamps are at least the reset beat 0; Record also clears `:capture-live`; the mark is the highest seq inside the take |

**Files P1 also edits:** only `animation/show_time.clj`, one line in `step` (`rt (assoc rt :capture (recording/capture-step …))`) and its docstring's step 6. `show_clock.clj` and `frame_service.clj` are untouched.

**Results after the review** (on the review's fix commit): the recording, recording-handlers, show-time, persistent and engine-fuzz namespaces green; `RECORD_FUZZ_SEEDS=200` green (981 passes, 494 captures, 151 presses checked); `ui-test.timeline-record-test` headless green; kondo clean; reflection at its baseline; scorecard unchanged (`:tick-show-plain` 719,641, `:tick-capture` 719,641, `:tick` 8,250,750, `:tick-recording` 1,140,316). The full suites were not run again.

**Results.** `RECORD_FUZZ_SEEDS=200`: the first sweep failed 24 seeds on invariant 3 (seed 82: a press handled after the clock's last tick left its voice playing but its start unstamped, so Capture carried it over the whole take beside the voice it replaced); fixed with `capture-takes-what-came-after-the-last-tick-test`; the sweep after it is green, 981 passes and 517 captures written, 151 presses checked against the ledger. Full unit suite on `316fa0c0`: 2,815 tests, 673,148 assertions, 0 failures. Full headless UI suite: 529 tests, 3,579 assertions, 0 failures. Kondo clean; reflection at its baseline. The first full unit run found `engine-fuzz-test`'s invariants comparing whole states, which `[:recording]` now changes on every press; they leave it out.

**Scorecard** (bytes per call, escape analysis off, macOS arm64), before → after: `:tick` 8,250,669 → 8,250,751, `:tick-show-plain` 719,570 → 719,640, `:tick-show-takes` 743,322 → 743,393, `:tick-recording` 1,140,230 → 1,140,317 (each about +75 bytes, under 0.01 %, inside the run-to-run spread the same metrics show against their baselines); NEW `:tick-capture` 719,640 (the plain show with no session and a 2,000-entry log: the same as `:tick-show-plain`, so a tick with nothing new costs Capture nothing). Two allocations the first version had per tick, `get-in` paths (+~200 bytes) and a variadic `assoc` (+~150), were taken out; `capture-step` alone allocates 0 bytes a call with nothing new (a probe on this machine).

**Readings and deviations.**
- **The phrase:** a press is a HIT, ACCENT or FLASH press (held to its release, or now), a vibe change from a key, a pad or a select (not auto-advance's or an edit's), and BLACKOUT on or off. Presses join while less than two bars (8 beats) lie between one's end and the next's start; Capture takes the last such phrase, whatever came after it. The take spans from the global bar line at or before the phrase's first press to the capture's beat (the clock's last tick), mapped to the show; voices and the dark open then are cut there. What was open at that bar line (the bed, a dark) is carried in from the log, else from the voices playing now.
- **The pads only:** Capture keeps what you played on the pads, not the look or the faders, since the always-on log holds neither: it logs the look's cells only while a session's route takes `:fx` (02a §2; `capture-always` runs `capture-entries` with `look? false`), and the clock samples the faders only in a session. An armed Look track, or one recording a fader, gets nothing from Capture; Capture's tooltip says so ("the look and the faders only Record takes"). Logging the look always, and handing it to `pass-takes` from `capture-plan`, is what would change that.
- **Capture keeps a mark** (`[:recording :captures]`, the highest seq its take holds): a second Capture with nothing new played is refused ("Nothing to capture yet: play the pads, then Capture."), rather than writing the same phrase twice. An undone Capture's mark doesn't count, and a press at the capture's own moment, outside the take, stays for the next one.
- **Playing** means the show's intent has a run the clock has and the transport plays; a paused or held show takes the stopped rule (the cursor's bar). The offset is the clocks' now, so a phrase from before the loop's last wrap, or before a seek or a new run of the show (a `:jump` entry in the log), would land in an unrelated place: Capture refuses those with a notice rather than folding the beats into the loop (a phrase across a wrap would need two spans). A show the CDJs or timecode drive is refused (its beats are the deck's, not the global clock's), as is Capture while a session exists, with nothing armed, with a locked tempo off the BPM, or with the show's zone pattern on.
- **The take** is named "Capture", its `:recorded` `{:session <fresh id> :pass 1}` with no `:ended` (C-1's set of endings is unchanged); the undo label is "Capture". Overdub follows Record ▸ Overdub. Record Quantization (`[:ui :timeline-prefs :quantize :record]`) follows as its own step, with `:pass {:span … :loop? false}`.
- **Seqs** keep counting across sessions and documents (Record and New/Open clear the log, not `:next-seq`), so the clock's capture runtime never sees a seq twice; should a log's seqs still go back, it starts afresh. R1's tests that pinned seq 1 now count from the world's own entries.
- **Lost by design:** what was logged before the global clock's last restart (Stop, Retrigger, BLACKOUT with no session), and a voice still playing whose start the log holds unstamped from then; an entry logged after the last tick is at that tick's beat, so a press at the capture's own moment lies at the take's end, outside it.
- The show lock lets Capture through (it is no structure edit); Clear Capture Control is `:recording/clear-control {:action :capture}`, which the lock refuses as before. Nothing on the safety list changed.

