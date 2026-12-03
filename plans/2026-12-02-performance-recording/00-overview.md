# Performance recording: record the vibe pads into a show, with takes, comping and quantize

**Status:** Proposed (2026-12-02)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** research r08 #15 "record and re-time loops", r07 #9 gesture record and #10 layered looping (`plans/2026-11-21-live-performance-ux/research/`), design G's KEEP (`plans/2026-11-21-live-performance-ux/designs/G-light-drum.md`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. Ids in the EDN examples are uuids in the app; here they are written as short names (`t-hit`, `k1`).

## Start here

**What you asked for (2026-12-02):** play the vibe pads, or your controller, while a show plays, and record what you play into the show's tracks. The workflow should be like Ableton's MIDI recording: several passes, onto different tracks, several takes on one track, and comping the best parts of each into the track. Then quantize what was recorded.

**What you decided (2026-12-02):**
- **D-1. A take holds what played, and the presses too.** Each cue a press started becomes an ordinary clip, a copy of that cue, on a track per role. Each press is also kept, as an item in the show. Kept presses let tap reactions replay, and Quantize moves them with their clips.
- **D-2. Ableton's take lanes and comping are in from the start.** Each pass is a take on each track it records. A track keeps all its takes, and you comp the best parts into the track's main lane.
- **D-3. Replay comes after recording works.** Replaying the presses (tap reactions), the vibe's FX set and the faders is its own plan (PR-P). This order is my reading of your answer, which asked for takes and comping rather than replay first; reorder it if you like.

**This folder** holds this overview and four plans written in parallel against it:

| Doc | Plan | What it plans |
|---|---|---|
| `00-overview.md` | (this) | the shared words (§3), the contract between the plans (§4), the rules they all keep (§5), the phase map (§6), your questions (§7) |
| `01-quantize.md` | PR-Q | Quantize selected clips and presses (Ableton's ⌘U), its settings (⌘⇧U), and Record Quantization's function |
| `02-record.md` | PR-R | arming tracks, Record, count-in, passes and loop recording, the capture path, voice clips and press items, one undo step per pass; Capture as a later phase |
| `03-takes-and-comping.md` | PR-T | takes on tracks, take lanes in the editor, audition, comping, splitting a clip, a clip's start offset |
| `04-replay-and-automation.md` | PR-P | presses replaying as pulses, the FX set and flash effects replaying, fader automation |

**Next:** read the four plans, fold the contract changes they propose into §4, and answer §7 and each plan's questions. Then build in §6's order.

## 1. What exists today

Nothing in the app records a performance, and nothing quantizes clips. The timeline only snaps a drag to the grid. No plan in `plans/` covers either.

| Area | What there is (file:line) | Why it matters here |
|---|---|---|
| The show document | A show is a timeline cue map in `[:chains :shows id]` (`timeline/shows.clj:42`), saved under `:content` (`state/persistent.clj:86`). Top-level `:items` are clips; each has `:track-id` (a leaf track), `:timeline/start` and `:timeline/duration` in beats (`timeline/model.clj:4-22`) | takes, press items and recorded clips are new keys on this document: tier 2 (planning guide, saved files) |
| Edits as ops | every edit is one `{:op …}` through `apply-op` (`timeline/model.clj:802`): `apply-op*` `:658`, `op-types` `:718`, `op-label` `:819`; the handler `apply-op-to-state` (`events/handlers/timeline.clj:141`) gives one undo step labelled by `op-label` | Quantize, takes and comping are new ops; a pass is written by one handler |
| Normalizing | `normalize-timeline-cue` (`timeline/model.clj:392`) gives every top-level item timing and a leaf `:track-id` (`normalize-item` `:374`); `wrap-normalize-timelines` runs it on every change (`events/handlers/timeline.clj:612`) | an item whose `:track-id` isn't a leaf track is moved to the first track |
| Snap | `model/snap` (`timeline/model.clj:228`) rounds to the nearest multiple of `:value`; prefs in session state `[:ui :timeline-prefs :snap]` (`events/handlers/timeline.clj:72-76`, `:90`); toolbar `views/components/visual_editors/timeline_editor.clj:755-767` | Quantize reuses it |
| Dead keys | `[:timing :quantization]` and `[:playback :cue-queue]` (`state/domains.clj:50`, `:71`): nothing reads them. The vibe plan rejected quantizing presses live, since it delays the light by up to a beat (`plans/2026-11-18-vibe-mode/00-overview.md@f4139d43` lines 410, 415) | quantizing what is written (not the live light) doesn't conflict with that |
| Loop and length | `:loop {:enabled? :start :duration}`; `loop-inside` (`timeline/model.clj:739`) switches off a loop past the show's end, and an empty show's length is 0 (`effective-length` `:489`, `content-end` `:484`) | loop recording into an empty show must keep its loop |
| Render | `generate-frames-by-zone` (`services/frame_service.clj:426`) skips muted tracks' items (`:476-478`) and renders each clip on its own clock from its start (`:491`, `playback/clip-timing-ctx` `timeline/playback.clj:41`); an item of an unknown `:type` renders nothing (`render-item-tree-by-zone` `:316`) | take lanes must not play; a cut clip needs an offset; press items make no light |
| Targets | an item's target resolves through its own, its track's, its group's, then the cue's fallback: the cue's `:target`, its grid column's default, the show's (`routing/targets.clj:133` `cue-fallback`, `:150` `resolve-item`) | a recorded clip must keep where its cue drew (S-1) |
| Show time | the show clock thread (60 Hz) is the only writer of `show-time/!runtime` (`animation/show_time.clj:71`); `step` (`:385`) reconciles runs with the intents in `[:playback :active-cues]`, advances every clock and stamps presses; `positions` (`:436`) has each run's beats; reports go back as events, each at most every 250 ms (`:96`). `tick!`'s `now-ms` is ms since the clock's first tick on `System/nanoTime` (`services/show_clock.clj:294`) | only the clock knows a show's beat at a moment |
| Times of an input | an input event's `:timestamp` is `System/currentTimeMillis` (`input/events.clj:29`), passed on as `:input-time` (`events/handlers/triggers.clj:128`); the pipeline's `:time` is the wall clock when the event is handled (`events/core.clj:125`) | a press's beat must be worked out from wall-clock time |
| Beat of a press | the `:show-clock/read` effect continues an event with `{:beats :running? :now-ms}` (`events/core.clj:510`, registered `:1090`); `zone-maps/press-beats` backs the beats off to the input's time, at most 250 ms (`routing/zone_maps.clj:135`) | a precedent for stamping a press (global beats only, last tick's) |
| Vibe presses | `:vibe/press` and `:vibe/release` (`events/handlers/vibes.clj:227-228`), from a pad (`:71-88`) or an input (`events/handlers/triggers.clj:128`), handled by `vibes/engine.clj` (`press` `:498`, `release` `:540`). Each press records the voice it started, `{:cell :run :mode}` by role (`[:vibe-runtime :voices]`, `state/domains.clj:132`); runs are started by `grid/start-cue` (`events/handlers/grid.clj:36`) | the run ids tell which role a playing cue belongs to |
| What else a vibe does | the bed plays while a vibe is current (`vibes/engine.clj:213`); the FX set and flash effects switch effect cells on (`:90-108`, `:180-196`), and the effects grid applies to every frame (`services/frame_service.clj:87`) | a take of clips alone misses the FX set (PR-P) |
| BLACKOUT | stops every voice, switches the effect cells off and dispatches `:transport/stop` (`vibes/engine.clj:471-490`), which restarts every clock (`events/handlers/timing.clj:102-111`); its release dispatches `:transport/play` (`vibes/engine.clj:484`) | recording must leave BLACKOUT as it is (S-2) |
| Pulses | each HIT, ACCENT and FLASH press, vibe change and cue start counts in `[:playback :pulses]` (`state/domains.clj:93`); the show clock stamps them on the pulse clock (`animation/pulses.clj:73`); tap reactions read their ages (`:109`) | press items replay as pulses (PR-P) |
| Faders | never go through events: the show clock reads the input store once a tick (`vibes/faders.clj:41`, `services/show_clock.clj:283`); the Master is an effect cell whose Intensity follows fader 1 (`vibes/faders.clj:68`) | fader automation can't be a stream of events (PR-P) |
| Live fields | `:collapsed?` and `:muted?` at any depth are saved but never undone (`state/history.clj:66`) | the precedent for a lane's "shown" flag or a track's arm |
| Show lock | `blocked-events` (`events/show_lock.clj:34`) refuses structure edits, targets and undo; clip edits through `:timeline/apply-op` aren't refused | S-5 |
| `/record` | OSC maps `/record` to a trigger nothing reads (`input/osc.clj:60`) | free for a Record control |
| Tests to extend | `test/laser_show/timeline/model_test.clj`, `playback_test.clj`, `transport_walk_test.clj`; `test/laser_show/events/timeline_handlers_test.clj`; `test/laser_show/vibes/engine_test.clj`, `engine_fuzz_test.clj`; `test/laser_show/services/show_clock_test.clj`; `test/laser_show/state/persistent_test.clj`; `test/laser_show/ui_test/timeline_editor_test.clj` | `clj -M:mac-arm:test -n laser-show.timeline.model-test` ran green at `426648c2`: 28 tests, 6930 assertions |

## 2. What Ableton does (each plan checks its part in the manual)

Live 11 and 12, from memory; each plan verifies its rows in the Live manual (https://www.ableton.com/en/manual/, chapters "Recording New Clips", "Arrangement View" and "Editing MIDI").

| Ableton | Here |
|---|---|
| Arm a track; Arrangement Record (F9) records the armed tracks from the playhead | arm tracks in the show's editor; Record records the vibe roles each armed track takes (PR-R) |
| A track's input chooses what it records | a track's input is a set of roles (PR-R) |
| Count-in: none, 1, 2 or 4 bars | the same, shown on the beat indicator (PR-R) |
| Punch in and out at the loop brace | PR-R decides |
| Recording with the loop on: each pass makes a new take lane, and the main lane shows the newest | each pass is a take on every armed track (PR-R, PR-T) |
| MIDI Arrangement Overdub merges into what's there | `:overdub` mode of `add-take` (C-3) |
| Take lanes: show them, audition one, select a range and press Enter (or click in Draw mode) to comp it into the main lane; ⌘↑/⌘↓ swaps in the next take for the selected range | PR-T |
| Record Quantization (Edit menu) snaps note starts as they're recorded | PR-Q's function, applied by PR-R |
| Quantize ⌘U with Quantize Settings ⌘⇧U: grid, start and/or end, amount % | PR-Q |
| Capture MIDI keeps what you just played, even with Record off | PR-R's Capture phase |
| Automation Arm; moving a control overrides its automation until Re-Enable Automation | PR-P |
| Stopping recording is one undo step | one undo step per pass (R-3) |

## 3. Words

- **Show:** a timeline in the Shows library (`[:chains :shows id]`).
- **Pass:** one run of the transport through what is being recorded: one loop cycle, or from Record to Stop without a loop.
- **Take:** what one pass recorded on one track. It sits on that track's **take lane**.
- **Main lane:** a track's own row: what plays. Comping writes it.
- **Comp:** which take plays where. **Comping** copies a range of a take lane into the main lane.
- **Voice clip:** a clip recording one cue that played: a role's pick, the flash cue or the bed.
- **Press item:** a timed item recording one press of a role (no light of its own).
- **FX item:** a timed item recording an effect cell the vibe switched on (no light of its own; PR-P).
- **Capture path:** how what happens during a pass gets its show beats and reaches the document (PR-R).
- **Record Quantization:** quantize applied as a pass is written. **Quantize:** the command on selected items.

## 4. The contract between the plans

Every plan designs against this section. A plan that finds an item wrong says so in its "Contract changes proposed" section, and the integrator updates this section before anything is built.

### C-1. Takes on a track (PR-T owns)

```clojure
;; a leaf track with two takes, top to bottom
{:id t-hit :type :track :name "HIT" :color "#E67E22"
 :takes [{:id k1 :name "Take 1" :spans [[0.0 16.0]]}   ; NEW: the beats each pass recorded
         {:id k2 :name "Take 2" :spans [[0.0 16.0]]}]}
```

- `:takes` is optional; a track without it has no take lanes.
- `:spans` holds what the take covers, silence included. Comping a range where the take recorded nothing clears the main lane there; outside its spans a take has nothing to give.
- Recording settings on a track (arm, input) are PR-R's, under the key `:record`, reserved here.

### C-2. Items: new optional keys and two new types

```clojure
;; a voice clip on take lane k2 of the HIT track
{:id v7 :type :group :name "Groove · Hit 2"
 :items [...]                         ; a deep copy of the cue's items (animation/chains.clj:280)
 :target [:zone 0]                    ; the cue's resolved target (S-1), in normal form
 :track-id t-hit
 :take-id k2                          ; NEW (PR-T): on take lane k2 of its own track; none = the main lane
 :timeline/start 12.0 :timeline/duration 0.94
 :timeline/offset 0.0                 ; NEW (PR-T): beats into its own time where it starts; none = 0.0
 :recorded {:role :hit :cell [2 0] :vibe vibe-1 :pass 2}}   ; NEW (PR-R): what it was live

;; its copy on the main lane, made by add-take or comping
{:id v7c ... :track-id t-hit :take/source {:take-id k2 :item-id v7}}   ; NEW (PR-T): where it came from; display only

;; the press that started it
{:id p7 :type :press :role :hit                       ; NEW type (PR-R writes it, PR-P replays it)
 :track-id t-hit :take-id k2
 :timeline/start 12.0 :timeline/duration 0.39         ; the press, and how long it was held
 :press {:src :input :vibe vibe-1}}

;; an effect cell the vibe switched on (shape PR-P's)
{:id f2 :type :fx ... :track-id t-fx :timeline/start 0.0 :timeline/duration 32.0}
```

- A clip's own time is `beats − :timeline/start + :timeline/offset`. Without an offset it is as today.
- `:take-id` names a take of the item's own track, or the item has none. `normalize-timeline-cue` drops a `:take-id` that doesn't, and `:track-id` stays the track's, so a lane item resolves its target exactly as the main lane does.
- Only main-lane items play, plus an auditioned lane's (PR-T). A show with no takes plays exactly as today.
- `:press` and `:fx` items make no light. PR-T lists every reader of a show's `:items` that must know about them, or about lane items.

### C-3. `add-take`: how a pass reaches a track (PR-T owns, PR-R calls)

`(takes/add-take cue track-id {:id k :name "Take n" :span [s e] :mode :replace|:overdub :items [...]})` is a **NEW** fn in a **NEW** `laser-show.timeline.takes`. The items are timed in show beats; any `:track-id`, `:take-id` or `:take/source` they carry is replaced. It returns the cue, which `apply-op` normalizes as after any op.

| Before | Call | After |
|---|---|---|
| `t-hit` has no takes; no items | span `[0 8]`, `:replace`, items v1 `[1 2)`, p1 `[1 1.25)` | `:takes [{k1 "Take 1" [[0 8]]}]`; v1 and p1 on `k1`; copies v1c and p1c on the main lane, `:take/source` set |
| that | span `[0 8]`, `:replace`, items v2 `[3 4)` | `:takes [k1 k2]`; v1c and p1c leave the main lane (they're inside `[0 8)`); v2 on `k2`, v2c on the main lane |
| that | span `[0 8]`, `:overdub`, items v3 `[5 6)` | `:takes [k1 k2 k3]`; the main lane keeps v2c and gains v3c |
| main lane m1 `[6 10)`, offset 0 | span `[0 8]`, `:replace`, no items | m1 becomes `[8 10)` with offset 2.0; nothing else is added; the new take holds only its silence, `:spans [[0 8]]` |
| main lane m2 `[12 20)` | span `[16 24]`, `:replace`, no items | m2 becomes `[12 16)`, offset unchanged |

Invariants: no call removes a take or a take's items (R-4); every copy keeps its original's target; only `:replace` removes main-lane items, and only inside the span.

### C-4. Quantize (PR-Q owns)

- `(quantize/quantize-beat beat {:grid g :amount a})` gives `beat + a × (model/snap(beat, g) − beat)`, in a **NEW** `laser-show.timeline.quantize`.
- `(quantize/quantize-items items opts)` takes opts `{:grid :amount :starts? :ends?}` and gives the items with new timing.
- The op is `{:op :quantize :clip-ids #{…} :grid 0.25 :amount 1.0 :starts? true :ends? false}`, labelled "Quantize 3 Clips".
- PR-R calls `quantize-items` on a pass before `add-take` when Record Quantization is on.

| beat | grid | amount | result |
|---|---|---|---|
| 12.10 | 0.25 | 1.0 | 12.0 |
| 12.13 | 0.25 | 1.0 | 12.25 |
| 12.10 | 0.25 | 0.5 | 12.05 |
| 0.05 | 1.0 | 1.0 | 0.0 |
| 3.9 | 4.0 | 1.0 | 4.0 |

### C-5. The capture path (PR-R owns; these are requirements)

1. **One capture path** carries everything a pass records: voice starts and ends (decays, the bed, the flash, release-all and the watchdog included), presses and releases, vibe changes and BLACKOUT. PR-P adds effect cells switching on and off, and fader values, to the same path rather than building a second one, and Capture reads it too.
2. **A beat comes from the input's time** (R-2), mapped onto the show's beat, and is accurate to within one tick (16.7 ms).
3. **Nothing writes app state every tick** (R-3). What a pass gathers stays in a runtime buffer, or in reports at most every 250 ms. The document changes once per pass.
4. **The editor shows a pass as it records:** clips grow while you play, drawn from the buffer the way the playhead is (`views/components/clock_view.clj:86`), not from the document.

### C-6. Who owns which names

| Plan | NEW namespaces | Events and ops | Session state |
|---|---|---|---|
| PR-Q | `laser-show.timeline.quantize` | op `:quantize`; `:timeline/set-quantize` | `[:ui :timeline-prefs :quantize]` (or saved: PR-Q decides) |
| PR-R | `laser-show.timeline.recording` (pure), `laser-show.events.handlers.recording` | `:recording/*` | NEW domain `[:recording]` |
| PR-T | `laser-show.timeline.takes` | ops `:add-take`, `:split-clips`, `:comp` and the take edits; `:takes/*` for editor-only events | `[:ui :timeline-editor show-id …]` (`events/handlers/timeline.clj:59`) |
| PR-P | `laser-show.timeline.replay` (pure) | `:automation/*` | PR-P decides |

Files several plans change, where the lanes meet: `timeline/model.clj` (op cases from PR-Q, PR-T and PR-R), `animation/show_time.clj` and `services/show_clock.clj` (PR-R, then PR-P), `services/frame_service.clj` (PR-T, PR-P), `timeline_editor.clj`, `timeline/header.clj` and `timeline/layout.clj` (PR-Q, PR-R, PR-T).

## 5. Rules every plan keeps

- **S-1 Light goes only where it went live.** A recorded item carries its cue's resolved target: the cue's own, else its column's, else the show's (`routing/targets.clj:133`). No take, comp, split or quantize changes an item's target. Recording never lets light reach a place it didn't reach live (AGENTS.md, "Safety Stage": anything that lets light reach somewhere new needs your yes).
- **S-2 BLACKOUT is unchanged.** It still stops every voice and the transport (`vibes/engine.clj:471-490`). A pass ends at its beat, and nothing starts recording again when it's let go, though its release plays the transport (`:484`).
- **S-3 The live Master stays the last dimmer.** Nothing a show replays makes the output brighter than the live Master allows (PR-P).
- **S-4 The safety stage is untouched.** Recorded content reaches `projector-frame` like any cue. No plan here edits a file in AGENTS.md's safety list.
- **S-5 The show lock's rules stand.** Nothing is refused or let through differently (`events/show_lock.clj:34`) unless a plan argues for it.
- **R-1 One tempo while recording.** The show's beats and the global clock advance together: the show follows the global BPM, or its locked tempo equals it (PR-R decides how).
- **R-2 Times come from the input.** A press's beat is the show's beat at its `:input-time`, else at the event's `:time`. A voice clip starts at the beat of the press that started it, so a press item and its clip quantize alike.
- **R-3 One pass is one document change.** It is made in one handler, with one undo step, for example "Record Take 3".
- **R-4 Only deleting a take loses it.** Comping, quantizing and recording again add or copy; they never remove a take's items.
- **R-5 Only the main lane plays,** plus an auditioned lane.
- **R-6 Old shows still work.** Show files saved before this work open and play exactly as before: every key here is optional. Pin it with an old-file fixture.
- **R-7 The show clock stays cheap.** The 60 Hz clock thread and the engines' frames gain no per-tick work that isn't measured. A speed claim quotes the scorecard or a probe (AGENTS.md "Speed claims"). Renders that change get a frame contact sheet before and after (AGENTS.md "Frames").

## 6. Phases (each plan confirms or changes its part)

| Order | Phase | Plan | Needs | Gives you |
|---|---|---|---|---|
| 1 | Q1 Quantize | PR-Q | — | ⌘U on selected clips, Quantize Settings |
| 1 | T1 The take model | PR-T | — | takes, offsets, split and `add-take` in the document; lanes don't play |
| 2 | R1 Record | PR-R | T1 (`add-take`); Q1 for Record Quantization | arm, Record, count-in, loop passes as takes, voice clips and press items, one undo step per pass |
| 3 | T2 Take lanes and comping | PR-T | T1 | see the takes, audition, comp, swap takes, rename, delete |
| 4 | P1 Replay presses and the look | PR-P | R1 | tap reactions and the FX set replay in a show |
| 5 | P2 Fader automation | PR-P | R1 | fader moves recorded and replayed under the live Master |
| 6 | R2 Capture | PR-R | R1 | keep what you just played without Record |

Q1 and T1 can be built at the same time, since they own different namespaces and both only add op cases to `timeline/model.clj`. R1 and T2 both change the editor's toolbar and header rows, so they go one after the other, or in lanes split by those files (each plan's §10).

**Tiers.** PR-R, PR-T and PR-P are tier 2: they add saved keys to shows, PR-R touches BLACKOUT, the show lock and audience gating, and PR-P the Master and the render. PR-Q adds no saved key unless its settings are saved, so it is a short plan.

## 7. Questions for you

The four plans add their own; these cut across them.

1. **Must a show with takes open in an older build of the app?**
   - **No (recommended):** this matches the 2026-11-25 decision to drop backward compatibility (`plans/2026-11-25-timeline-shows/01-spec.md@f4086ea1`, line 300). Then no file version is needed.
   - **Yes:** an older build would play every take at once, so shows need a file version that older builds refuse.
2. **What does a pass record?**
   - **The five vibe controls first (recommended):** HIT, ACCENT, FLASH and VIBE with its bed, plus BLACKOUT's dark, in R1. Grid cell clicks and the zone-map and pattern pads come in a later phase.
   - **Everything that starts a cue, from R1 on.**
3. **BLACKOUT while recording?**
   - **Keep the pass up to the blackout (recommended).**
   - **Throw the pass away.**
4. **Tempo while recording?**
   - **Refuse to record when the show's locked tempo isn't the global BPM (recommended).** The editor says why.
   - **Set the global BPM to the show's tempo while recording.**
5. **Record while the show lock is on?**
   - **Yes (recommended):** recording is what a performer does, and it adds clips without moving any structure. Undo stays refused while locked, as now.
   - **No.**

## 8. How the plans were written

Four planners worked in parallel from this overview, one plan each (01–04), with no edits outside their own file. Each plan has:
- **Contract changes proposed**, against §4 and §5;
- **Requirements on other plans:** what it needs from PR-x;
- **Questions for the owner.**

The integrator reads all four, reconciles §4, and asks you the questions in one place before any phase is built.
