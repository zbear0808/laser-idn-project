# Performance recording: record the vibe pads into a show, with takes, comping and quantize

**Status:** Future (Q1–Q4, T1–T2, R1–R2 and P1–P2 are done: merged as `31ba1f0d`, 2026-12-04, with R1's growing clips, count-in blink and Records ▸ Fader 1 and Fader 2 on `performance-recording/r1-ui`, 2026-12-05); T3, R3 and P3 wait for the owner's yes; the phase plans 01–04 were deleted once done (2026-12-09) and read at `e842569c`, as this folder's table pins them   **Last verified against:** `8f45affe`
**Depends on:** none   **Supersedes:** none   **Related findings:** research r08 #15 "record and re-time loops", r07 #9 gesture record and #10 layered looping (`plans/2026-11-21-live-performance-ux/research/`), design G's KEEP (`plans/2026-11-21-live-performance-ux/designs/G-light-drum.md`)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/`, `docs/` or `plans/`. **NEW** marks what doesn't exist yet. Ids in the EDN examples are uuids in the app; here they are written as short names (`t-hit`, `k1`).

## Start here

**What you asked for (2026-12-02):** play the vibe pads, or your controller, while a show plays, and record what you play into the show's tracks. The workflow should be like Ableton's MIDI recording: several passes, onto different tracks, several takes on one track, and comping the best parts of each into the track. Then quantize what was recorded.

**What you decided (2026-12-02):**
- **D-1. A take holds what played, and the presses too.** Each cue a press started becomes an ordinary clip, a copy of that cue, on a track per role. Each press is also kept, as an item in the show. Kept presses let tap reactions replay, and Quantize moves them with their clips.
- **D-2. Ableton's take lanes and comping are in from the start.** Each pass is a take on each track it records. A track keeps all its takes, and you comp the best parts into the track's main lane.
- **D-3. Replay comes after recording works.** Replaying the presses (tap reactions), the vibe's FX set and the faders is its own plan (PR-P). This order is my reading of your answer, which asked for takes and comping rather than replay first; reorder it if you like.

**This folder:**

| Doc | Plan | What it plans | Lines |
|---|---|---|---|
| `00-overview.md` | (this) | the shared words (§3), the reconciled contract (§4), the rules every plan keeps (§5), the phase map (§6), every decision waiting for you (§7), side findings (§8) | |
| `plans/2026-12-02-performance-recording/01-quantize.md@e842569c` | PR-Q | Quantize selected items (⌘U) and its settings (⌘⇧U), Record Quantization's function, a clip right-click menu | 371 |
| `plans/2026-12-02-performance-recording/02-record.md@e842569c`, `plans/2026-12-02-performance-recording/02a-capture-path.md@e842569c` | PR-R | arming tracks, Record, count-in, passes and loop recording, the capture path, voice clips and press items, one undo step per pass, BLACKOUT kept in a pass; Capture as R2 | 630 + 211 |
| `plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c`, `plans/2026-12-02-performance-recording/03a-items-audit.md@e842569c` | PR-T | takes on tracks, "Kept" takes, take lanes, audition, comping, split, a clip's start offset, the one rule for which items play; the audit of the 59 places that read a show's items | 536 + 90 |
| `plans/2026-12-02-performance-recording/04-replay-and-automation.md@e842569c` | PR-P | presses replaying as pulses on their show, the vibe's look replaying as FX items, recorded BLACKOUTs, fader automation under the live Master, Back to show (Re-Enable Automation) | 672 |
| `probes/` | | the four planners' probes, run once at `426648c2` | |

**Next:** T3, R3 and P3 (§6), each after the owner's yes: T3 is comping polish, R3 needs its own S-1 decision (02 Q-R8), and P3 a replay-time audience check (04 Q-P3). The as-built notes are in each plan: 01 (Q1–Q4), 02 §16–§17 (R1 and its views, R2), 03 §16–§17 (T1, T2), 04 §14–§15 (P1, P2). Owed on hardware: H13 in `plans/2026-11-25-manual-checks.md`.

**How this was made.** Four planners wrote one plan each against the first version of this overview (`d22c700a`), then the plans were cross-checked. §4 and §5 are the result: each change from `d22c700a` names the plan that asked for it. **Reviewed 2026-12-03** by four fresh reviewers, one per plan, against the code at `426648c2` (each plan's Start here says what changed). Among the fixes: Quantize kept durations exact; the capture path finds a pass's boundary before it stamps; resent reports stay one object; BLACKOUT while recording resets no clock; a copy is backed only while it matches its source; an overdub doesn't copy what a pass quieted; a cell holding the Master is never left off a show's frames; negative offsets, so a left edge dragged before the content keeps it in place (#3); HIT doesn't tap the tempo while recording (#29).

## 1. What exists today

Nothing in the app records a performance, and nothing quantizes clips. The timeline only snaps a drag to the grid. No plan in `plans/` covers either.

| Area | What there is (file:line) | Why it matters here |
|---|---|---|
| The show document | A show is a timeline cue map in `[:chains :shows id]` (`timeline/shows.clj:42`), saved under `:content` (`state/persistent.clj:86`). Top-level `:items` are clips; each has `:track-id` (a leaf track), `:timeline/start` and `:timeline/duration` in beats (`timeline/model.clj:4-22`) | takes, press items and recorded clips are new keys on this document: tier 2 |
| Edits as ops | every edit is one `{:op …}` through `apply-op` (`timeline/model.clj:802`): `apply-op*` `:658`, `op-types` `:718`, `op-label` `:819`; `apply-op-to-state` (`events/handlers/timeline.clj:141`) gives one undo step | Quantize, takes and comping are new ops |
| Undo labels | the handler's effects label wins over the event's (`events/handlers/history.clj:434`), so `:timeline/apply-op` always uses `op-label`; `handle-apply-op`'s docstring says the opposite (`events/handlers/timeline.clj:163-165`, PR-Q probe 1) | "Record Take 3" comes from the pass handler's effects or `op-label` |
| A follow-up event | `:dispatch` runs the next event inline, as its own pipeline turn and its own undo step (`events/core.clj:186-192`, `:262-265`) | Record Quantization can be a second step after the take |
| Normalizing | `normalize-timeline-cue` (`timeline/model.clj:392`) gives every top-level item timing and a leaf `:track-id` (`normalize-item` `:374`); `wrap-normalize-timelines` runs it on every change (`events/handlers/timeline.clj:612`) | an item whose `:track-id` isn't a leaf track is moved to the first track |
| Snap | `model/snap` (`timeline/model.clj:228`) rounds to the nearest multiple; prefs are session state `[:ui :timeline-prefs :snap]` (`events/handlers/timeline.clj:72-76`, `:90`) | Quantize reuses it |
| Dead keys | `[:timing :quantization]`, `[:playback :cue-queue]` (`state/domains.clj:50`, `:71`); `items-by-track` (`timeline/model.clj:178`); OSC's `/record` trigger (`input/osc.clj:60`) | Q1 deletes the keys, T1 the fn; R1 uses `/record` |
| An empty show | it has length 0 (`effective-length` `timeline/model.clj:489`); played, its run ends on the first tick (`animation/cue_timing.clj:188-198`, PR-R probe 7); a loop switched on is switched off again (`loop-inside` `timeline/model.clj:768-769`, probe 1) | recording into an empty show needs a length: T1 counts take spans (Q-T4), and the clock plays past the end while a pass records (PR-R §4) |
| Render | `generate-frames-by-zone` (`services/frame_service.clj:426`) skips muted tracks' items (`:476-478`) and runs each clip on its own clock from its start (`:491`, `playback/clip-timing-ctx` `timeline/playback.clj:41`); an item of an unknown `:type` renders nothing (`:316`) | lanes mustn't play; a cut clip needs an offset; press items make no light |
| Targets | a target is a keyword (`:zone/a`, `:all`) or a sorted vector of them (`routing/targets.clj:10`, `:25`); an item resolves through its own, its track's, its group's, then the cue's fallback: the cue's `:target`, its column's default, the show's (`:133` `cue-fallback`, `:150` `resolve-item`) | a recorded clip carries its cue's resolved target (S-1) |
| Show time | the show clock thread (60 Hz) is the only writer of `show-time/!runtime` (`animation/show_time.clj:71`); `step` (`:385`) reconciles runs, advances every clock and stamps presses; `positions` (`:436`); reports go back as events at most every 250 ms (`:96`); `now-ms` is on `System/nanoTime` (`services/show_clock.clj:294`), inputs on `System/currentTimeMillis` (`input/events.clj:29`) | only the clock knows a show's beat; the two time bases need joining |
| BLACKOUT | stops every voice, switches the effect cells off and dispatches `:transport/stop` (`vibes/engine.clj:471-490`), whose `:restart` puts a playing show back at beat 0 (`events/handlers/timing.clj:102-111`, PR-R probe 5); the output is dark because nothing is drawn while the transport is stopped (`services/show_clock.clj:310-312`); its release plays the transport (`vibes/engine.clj:484`) | while a session exists, BLACKOUT's stop resets no clock (S-2) |
| Vibe presses | `:vibe/press`, `:vibe/release` (`events/handlers/vibes.clj:227-228`), from a pad or an input with `:input-time` (`events/handlers/triggers.clj:128`); each press records its voice `{:cell :run :mode}` (`[:vibe-runtime :voices]`, `state/domains.clj:132`) | the capture path's source |
| The vibe's look | the bed (`vibes/engine.clj:213`), the FX set and flash effects switch effect cells on (`:90-108`, `:180-196`); the effects grid applies to every frame (`services/frame_service.clj:87`), in map order (`:94-101`) | a take of clips alone misses it (PR-P); see §8 F-1 |
| Pulses and faders | presses count in `[:playback :pulses]` (`state/domains.clj:93`), stamped by the clock (`animation/pulses.clj:73`); faders never go through events (`vibes/faders.clj:41`, `services/show_clock.clj:283`) | PR-P's replay; fader samples come from the clock |
| Show lock | `blocked-events` (`events/show_lock.clj:34`) refuses structure edits, targets and undo; clip edits through `:timeline/apply-op` go through | S-5 |

## 2. What Ableton does

Each plan checked its rows in the Live 12 manual and cites the section: https://www.ableton.com/en/live-manual/12/recording-new-clips/ (19), https://www.ableton.com/en/live-manual/12/comping/ (21), https://www.ableton.com/en/manual/editing-midi/, https://www.ableton.com/en/live-manual/12/midi-tools/ (11), https://www.ableton.com/en/manual/automation-and-editing-envelopes/ (25).

| Ableton | Here | Plan |
|---|---|---|
| Arm tracks; Arrangement Record (F9) records them; a track's input chooses what it takes (19.1–19.3) | Arm each track (session state); a track's input is a set of roles; Record, F9, or a learned control | PR-R |
| Count-in "up to 1.1.1." (19.6) | the next bar of the beat squares, then N bars (Q-R2) | PR-R |
| Punch in and out at the loop brace (19.3.1) | the same, as an option | PR-R |
| Loop recording adds a take lane per pass; "the last recorded clip is always copied to the main lane" (21.3) | each pass is a take on every armed track that played; its copy goes to the main lane | PR-R, PR-T |
| MIDI Arrangement Overdub (19.3.1) | `:overdub`: the take holds what you heard plus what you played (Q-T2) | PR-T |
| Take lanes: audition, select a range and press Enter, ⌘↑/⌘↓ for the next take, highlights (21.5–21.7) | the same, in the show's editor | PR-T |
| Split ⌘E | the same, with the content kept in time through an offset | PR-T |
| Record Quantization, "an independent step in Live's Undo history" (19.5) | the same (Q-R5) | PR-Q, PR-R |
| Quantize ⌘U, settings ⌘⇧U: grid with triplets, start, end, amount, no swing (11.2.7) | the same | PR-Q |
| Capture MIDI (19.10) | R2: on the global clock, no tempo detection | PR-R |
| Automation Arm; a moved control overrides its automation until Re-Enable Automation (25.1, 25.4) | per-track arm of Fader 1 and 2 (Q-P5); a fader move or a vibe change overrides a show's recording until Re-Enable | PR-P |
| Stopping recording is one undo step | one step per pass (R-3) | PR-R |

## 3. Words

- **Show:** a timeline in the Shows library (`[:chains :shows id]`).
- **Pass:** one run of the transport through what is being recorded: one loop cycle, or from Record to Stop.
- **Take:** what one pass recorded on one track, on that track's **take lane**. A **Kept take** holds main-lane content a pass or a comp replaced that no take held.
- **Main lane:** a track's own row: what plays. **Lane items** sit on a take lane (`:take-id`).
- **Comp:** which take plays where. **Comping** copies a range of a take lane into the main lane.
- **Voice clip:** a clip recording one cue the vibe played: a role's pick, the flash cue or the bed.
- **Press item, FX item, automation item:** timed items with no light of their own: a press of a role or a vibe change; an effect cell the vibe switched on; a fader's curve.
- **What plays:** `model/playing-items`: the main lanes (or an auditioned lane), minus muted tracks and what a pass is recording over.
- **Look:** the effect cells the vibe engine switched on (the FX set, the held flash's).
- **Capture path:** how what happens during a pass gets its show beats and reaches the document (PR-R).
- **Record Quantization:** quantize applied as a pass is written. **Quantize:** the command on selected items.

## 4. The contract between the plans (reconciled)

This is the frozen part. T1 writes it out as **NEW** `docs/RECORDED_SHOWS.md`, the tier-2 contract doc, and every later phase checks its shapes against that doc.

### C-1. A track (PR-T owns `:takes`; PR-R owns `:record`)

```clojure
{:id t-hit :type :track :name "HIT" :color "#E67E22"
 :record {:input #{:hit}}             ; PR-R: the roles it records; :hit :accent :flash :vibe :blackout (R1), :fx (P1), :fader-1 :fader-2 (P2)
 :takes-shown? true                   ; PR-T: a live field like :collapsed?: saved, never undone
 :takes [{:id k0 :name "Kept 1" :spans [[8.0 16.0]]}                                  ; a Kept take goes just above the take that made it, and has no :recorded
         {:id k1 :name "Take 1" :spans [[8.0 16.0]] :recorded {:session rec-1 :pass 1 :ended :stop}}]}
```

- `:takes` is on leaf tracks only, top to bottom. `:spans` are what each take covers, silence included, in normal form (sorted, merged, each at least 1/16 beat), and they always cover the take's items. `:ended` is one of `:wrap :jump :stop :punch-out :paused` (PR-R §0; BLACKOUT no longer ends a pass, #11).
- **Arm is session state** (`[:recording :armed]`), never saved, so a reopened show can't record by accident. It is also Automation Arm (PR-R §5, PR-P Q-P5).

### C-2. Items (PR-T owns the keys; PR-R writes; PR-P owns `:fx` and `:automation`)

```clojure
;; a voice clip on take lane k1
{:id v1 :type :group :name "Groove · Hit 2" :items [...]   ; a deep copy of the cue's items
 :target :zone/a                                         ; the cue's resolved target, never nil (:all when nothing set one)
 :track-id t-hit :take-id k1                             ; no :take-id = the main lane
 :timeline/start 8.5 :timeline/duration 1.036
 :timeline/offset 37.25                                  ; any finite number, absent when 0: beats into its own time at its start
 :recorded {:role :hit :voice :hit :cell [2 0] :vibe v1 :session rec-1 :pass 1 :allow-audience? false}}

;; its copy on the main lane
{:id v1c ... :track-id t-hit :take/source {:take-id k1 :item-id v1}}   ; main lane only: where it came from, for highlights and "backed" (C-3 step 5)

;; press items: :role is the pulse source it replays
{:id p1 :type :press :role :hit :track-id t-hit :take-id k1
 :timeline/start 8.5 :timeline/duration 0.12 :press {:src :input :vibe v1} :recorded {:session rec-1 :pass 1}}
{:type :press :role :hit :press {:continued? true} ...}                  ; a hold carried over from the pass before
{:type :press :role :vibe :timeline/duration 0.0625 :press {:to v2 :from v1 :src :pad} ...}   ; a vibe change
{:type :press :role :vibe :press {:to v1 :from nil :src :input :pulse? false} ...}            ; one that pulsed nothing live (PR-P §11.12)

;; an FX item: a copy of one effect cell's point effects while the vibe had it on (PR-P §7.1)
{:type :fx :name "Groove · Punch size" :effects [...] :fx/cell [4 1] :fx/beat-offset 56.0
 :timeline/start 8.0 :timeline/duration 2.2 :recorded {:vibe v1 :by :set :session rec-1 :pass 1}}

;; an automation item: one fader in one pass (PR-P §7.1)
{:type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [3.5 0.42] [12.0 1.0]]
 :timeline/start 0.0 :timeline/duration 16.0 :recorded {:session rec-1 :pass 1}}

;; a recorded BLACKOUT: the dark, from its press to its release (PR-R; #11)
{:type :blackout :timeline/start 12.0 :timeline/duration 2.0 :recorded {:session rec-1 :pass 1}}
```

- **Own time** is `beats − :timeline/start + :timeline/offset`. It drives the clip's modulators only; nested windows stay absolute (decision D5). `:timeline/offset` is any finite number, absent when 0. A clip whose own time is below 0 draws nothing, as Ableton shows empty space before a clip's notes: dragging a left edge earlier than the content's start keeps the content in place (#3, PR-T §8.5). An `:automation` item's start never goes before its curve's beat 0.
- **`:take-id`** names a take of the item's own track, or normalize drops it. `:track-id` stays the track's, so a lane item resolves its target as the main lane does.
- **No light of their own:** `:press`, `:fx`, `:automation` and `:blackout`. `:fx` and `:automation` items change the light of the show they are in (PR-P). A `:blackout` item only takes it away: while it plays, its show's own frames are dark. A `:press` is a **mark**: an instant, never cut. A `:blackout` is a span, cut like a clip, with no Quantize group.
- **Recorded content keeps everything:** a copy (add-take, comp, duplicate, split) keeps `:target`, `:role`, `:recorded`, `:effects`, `:fx/cell`, `:fx/beat-offset`, `:slot` and `:points`, and its timing exactly unless it is cut.
- **What a recorded show replays** (PR-P): a press item's pulse; a `:cue` pulse at a recorded voice clip's origin (`start − offset`) when it lies inside the clip, so not for a cut clip; a `:vibe` pulse at a vibe change, unless it carries `:pulse? false` (live, the vibe a HIT makes current, `reconcile`'s change and a select during BLACKOUT pulse nothing, `vibes/engine.clj:249-267`); the dark of a `:blackout` item, on its own show only.

### C-3. `model/add-take` (PR-T owns, PR-R calls)

`(model/add-take cue track-id {:id k :name "Take n" :span [s e] :mode :replace|:overdub :items [...] :recorded {...}})`, also the op `{:op :add-take …}`, labelled "Record " + the take's name. It lives in `timeline/model.clj`, not in `timeline.takes`: the op needs `model`'s helpers, so a separate namespace would give a require cycle (PR-T §12 A, as PR-Q §11 A).

1. The pass's items are cut to `[s, e)` and put on take `k` (a new take, or an existing one, which gains the span).
2. `:replace`: main-lane content in the span that no take holds is first copied into a **Kept** take, so nothing is ever lost, even while the show lock refuses Undo (PR-R §12 e). Then the main lane is cut out of the span, and copies of the take's items go in.
3. `:overdub`: the take also holds copies of what the main lane had in the span (what you heard), and the main lane gets the result (Q-T2). The layers a pass quiets (FX items, a slot's curves, bed clips, `:blackout` items, C-7) weren't heard, so for those an overdub acts as a replace and copies none of them, or an old look would stack on the new one (PR-P §11.13).
4. PR-R calls it only for tracks the pass recorded something on (Q-R7), once per track, all in the one pass handler (R-3). It reuses a take (`takes/reusable-take`) only when every recorded track's reusable take has the same session and pass, so one pass's takes always share a name and a pass (PR-P §11.14).
5. A main-lane copy is **backed** only while it still matches its source: the same origin (`start − offset`), duration and content. A copy that was quantized, nudged, trimmed or edited is unbacked, so a later replace or comp keeps it in a Kept take (PR-Q review).

PR-T §8.2 has the 20 examples, the edge cases included. The pass's map also carries `:quiet`, the layers the pass quieted (C-7's `:pass` shape), which R1 passes in so an overdub copies only what was heard. The rows that matter most:

| Before | Pass | After |
|---|---|---|
| no takes | `k1 [0 8]`: `v1 [1 2)`, `p1 [1 1.25)` | `k1` holds `v1`, `p1`; the main lane has their copies |
| that | `k2 [0 8]` replace: `v2 [3 4)` | `k1` unchanged; the main lane has `v2`'s copy only (the old copies were backed by `k1`) |
| a hand-made `m1 [6 10)` | `k1 [0 8]` replace: `v3 [1 2)` | Kept 1 holds `m1′ [6 8)`; the main lane keeps `m1 [8 10)` with offset 2.0, and gains `v3`'s copy |

### C-4. Quantize (PR-Q owns)

- Pure maths in **NEW** `laser-show.timeline.quantize`, which requires nothing: `grid-line`, `quantize-beat`, `quantize-span`, `grid-choices` (1 bar … 1/32, with 1/8T and 1/16T), the settings.
- `model/quantize-items [items opts]` and the op `{:op :quantize :clip-ids #{…} :grid <beats> :amount a :starts? b :ends? b :pass {:span [s e] :loop? b}}` (`:pass` optional), labelled "Quantize n Clips", or "Record Quantization" with `:pass`. An edge that doesn't move keeps its exact value, so a second Quantize changes nothing (PR-Q review, 2026-12-03).
- **With `:pass` (Record Quantization)** only starts move, at amount 1, whatever the op's `:amount`, `:starts?` and `:ends?` say, as Live's has neither an amount nor ends (19.5). A start whose grid line falls inside the pass goes there, but never before the pass's start. In a pass that covers the whole loop (`:loop? true`), a start whose line is the pass's end, within 1e-9, wraps back one loop length to the next cycle's downbeat, but never before the pass's start. In any other pass a start that would leave it stays as played (01 §7).
- **Groups** (`model/with-partners`): Quantize moves a press with the clip it started, and T1 makes move, nudge, duplicate and delete do the same (Q-T7). A press and a clip group when they have the same `:track-id`, the same `:take-id` (or neither has one), exactly the same `:timeline/start`, the same role (the press's `:role`, the clip's `[:recorded :role]`), and the same `[:recorded :session]` and `[:recorded :pass]`. An FX item joins the group of the press that switched it on, on any track: both on main lanes, or both on take lanes whose takes carry the same session and pass, with the same pass rule (PR-P §7.8; an overdub take's copies of older items never join). Automation items never move.

| beat | grid | amount | result |
|---|---|---|---|
| 12.10 | 0.25 | 1.0 | 12.0 |
| 12.13 | 0.25 | 1.0 | 12.25 |
| 12.10 | 0.25 | 0.5 | 12.05 |
| 12.125 | 0.25 | 1.0 | 12.25 (a half goes up, as `snap`) |
| 0.4 | 1/3 (1/8T) | 1.0 | 0.333… |

### C-5. The capture path (PR-R owns; `plans/2026-12-02-performance-recording/02a-capture-path.md@e842569c`)

- **The event side writes what happened and when:** a pipeline wrapper, `wrap-capture`, between `wrap-normalize-timelines` and `wrap-history` (normalizing can drop a chase marker it must see), compares each event's state before and after on nine paths, the session's show among them. It appends log entries to `[:recording :log]` (session state, once per event, never per tick). The entries are presses, releases, voice starts and ends, vibe changes, BLACKOUT on and off, and look cells on and off. Each entry is stamped with wall-clock time: the input's, else the event's.
- **The clock turns times into beats:** each tick, the show clock first finds where passes close and open (loop wraps, seeks, a deck's jumps; BLACKOUT's restart while recording resets nothing, and a take written into a CDJ show isn't a jump), then stamps the new entries with the show's beat, so every stamp lies in its pass. It joins its `System/nanoTime` base to wall-clock time with one read per tick, dates an input at most 250 ms back and never ahead of now, and samples the recorded faders. It reports each finished pass as `:recording/pass-ended`, built once and resent as the same object until it is written (0.6 µs a tick for 10 000 stamps; rebuilding it costs 1.4 ms, PR-R review probe 1).
- **The pass handler** turns the log and the stamps into takes (`recording/pass-takes`), and writes them in one document change.
- **One stamp per event:** a press, the clip it starts and the look cells it switches share exactly the same beat (R-2).

### C-6. Names

| Plan | NEW namespaces | Events and ops | Session state |
|---|---|---|---|
| PR-Q | `laser-show.timeline.quantize` | op `:quantize`; `:timeline/quantize-selection`, `:timeline/open-quantize-settings`, `:timeline/apply-quantize-settings`, `:timeline/set-quantize` | `[:ui :timeline-prefs :quantize]` (with `:record`); `[:ui :dialogs :quantize-settings]` |
| PR-R | `laser-show.timeline.recording` (pure), `laser-show.events.handlers.recording`, `laser-show.views.components.visual-editors.timeline.recording` | `:recording/*`; op `:set-track-input`; trigger action `{:type :record}` (saved in the trigger map) | **NEW** domain `[:recording]` (`:settings :armed :session :log :next-seq :written`) |
| PR-T | `laser-show.timeline.takes` (requires nothing) | ops `:add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take :insert-take :duplicate-take :show-takes`; `:timeline/select-range`, `:timeline/comp-range`, `:timeline/swap-take`, `:timeline/comp-take-into-range`, `:timeline/audition-take` | `[:ui :timeline-editor id :audition]`, `[… :range]` |
| PR-P | `laser-show.timeline.replay` (pure; never requires `timeline.recording`) | `:automation/re-enable`; requests `[:playback :requests :re-enable]`, `[… :look-touch]` | `[:playback :automation]` |

### C-7. What plays (PR-T owns; the render and PR-P's replay use it)

`model/playing-items [cue {:audition a :pass p}]` gives the main-lane items of unmuted tracks, or on a track with an audition, that take's items instead. It leaves out what a pass quiets, `:pass {:tracks #{…} :fx? b :slots #{…} :bed? b :blackout? b}` (PR-R §11), and returns `(:items cue)` itself when nothing is left out. `model/playing-key` keys PR-P's cache. The audition comes from `shows/audition-at`, and only while the editor shows that show (Q-T5).

### C-8. The pins (the tier-2 contract's second part)

- **T1 step 1 commits these first, green at `426648c2`:**
  - The pre-takes golden: `test/laser_show/timeline/pre_takes/show.edn` and its `golden.edn`, `takes-pin-test`. A show without takes renders exactly as it does today.
  - **One shared round trip:** `test-resources/recorded-shows/recorded-show.edn`, holding every key of C-1 and C-2, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. PR-R and PR-P reuse it.
  - The scorecard's `:tick-show-plain` baseline.
- **`rig-shows-test`'s golden** (`test/laser_show/routing/rig_shows/golden.edn`) stays byte for byte.
- **Version:** none: nothing saved before has to keep working (AGENTS.md § No Users Yet; §7 #1).

## 5. Rules every plan keeps (reconciled)

- **S-1 Light goes only where it went live.**
  - A voice clip carries its cue's resolved target, written out and never nil. No take, comp, split or quantize changes an item's target.
  - Cues whose pictures a clip can't carry are not copied: a cue with its own zone patterns, and a grid timeline. Their presses are still kept.
  - Recording into a show whose own zone pattern is on is refused (Q-R6).
  - An FX item holds point effects only, never a zone pattern, a Map cycle or the Master.
  - Proofs: PR-R's `voice-clip-draws-what-the-cue-drew-test`, and PR-T's walk.
- **S-2 BLACKOUT still darkens at once, and a pass goes on through it** (#11, 2026-12-03).
  - Recording or not, BLACKOUT stops the vibe and the transport, so nothing is drawn while it is on, as today.
  - While a session exists (counting in, waiting or recording), BLACKOUT's stop asks for a restart that resets no clock (`{:keep :all}`, PR-R §4). The recorded show keeps counting beats undrawn, the beat squares stay on its bars, and grid cues and other shows keep their place and phase; the restart's new id still refuses reports decided before it. The pass records the dark as a `:blackout` item (C-2), and BLACKOUT's release draws everything again from where the music is.
  - These still end a session: the transport's Stop, the older `{:type :blackout}` trigger action (a plain Stop), Record again, the show leaving the library. New and Open wait until recording has stopped, so no unwritten pass is lost (PR-R §6).
  - At replay, a `:blackout` item darkens only its own show's frames for its span. It never lights anything.
  - BLACKOUT is on the planning guide's safety list, so R1's BLACKOUT commits carry `Safety-reviewed: owner approved keeping BLACKOUT inside a recording pass (2026-12-03); the output still goes dark at once`, and a test shows the tick after BLACKOUT draws nothing while recording.
- **S-3 Replay never outranks the live grid** (rewritten, PR-P §11.5). Everything a show replays runs inside its own render, before the live effects grid. The live grid, the Master in it, applies to a show's frames as to any cue's. Fader 1's curve dims a show's frames under the live Master (Q-P6). "The Master is the last dimmer" isn't true of the live grid today; see §8 F-1.
- **S-4 The safety stage is untouched.** No plan edits a file on AGENTS.md's safety list.
- **S-5 The show lock's rules stand.** No new refusals. Recording, comping and Quantize work while the lock is on, and their Undo waits for the unlock. That is safe because replace and comp keep what they replace (C-3, R-4).
- **R-1 One tempo while recording.** A show with a locked tempo records only when that tempo is the BPM, within 0.05 BPM (Q-R4). A show the CDJs or timecode drive is exempt. While a session exists, HIT doesn't tap the tempo, whatever `:hit-taps-tempo?` says: every HIT is a tap, and busking would keep moving the BPM and the beat squares off the show's bars (§7 #29). The toolbar's tap and Link still can, deliberately.
- **R-2 Times come from the input, exactly.** A press's beat is the show's beat at its input's time, to within one tick, and an input is dated at most 250 ms back. A press, the clip it starts and the look cells it switches have exactly the same `:timeline/start`.
- **R-3 One pass is one document change and one undo step,** "Record Take n", labelled in the pass handler's effects. Record Quantization adds a second step after it (Q-R5).
- **R-4 Nothing recorded is lost by accident.**
  - A take's items leave it only through a delete (clips, a take, takes, the track) or a move off its lane.
  - Main-lane content that a replace or a comp would remove, and that no take holds, goes to a Kept take first.
- **R-5 What plays is `model/playing-items`** (C-7). A show with no takes plays exactly as today.
- **R-6 Today's shows play as they do now.** A show without takes renders exactly as today, pinned by the pre-takes golden and the rig-shows golden (C-8). They pin today's behaviour, not old files: nothing saved before has to keep working.
- **R-7 The show clock stays cheap.**
  - New scorecard metrics: `:tick-show-plain` and `:tick-show-takes` (T1), `:tick-recording` (R1), `:tick-show` (P1). `:tick` stays inside its band.
  - A render change gets a frame contact sheet before and after.
  - PR-P's prototype measured about 25 µs a tick for one show's presses. The figure is *unverified* until `:tick-show` is in.
- **R-8 A cell applies at most once to a frame, and a playing show's look wins** (PR-P §11.9; #21 and #24, 2026-12-03).
  - A show that plays its own recorded look, or a recorded bed, keeps the live FX set's point effects and the live bed off while it plays. The FX set's zone patterns and Map cycles stay on its frames (S-1: a replay never reaches more zones than live; widening waits for P3 and your yes).
  - The live vibe gets them back when you stop the show, or as soon as you make an input that changes a look live: a FLASH or VIBE press (not during BLACKOUT), or a vibe pad or select (#30: a HIT or ACCENT hands nothing back). It keeps them until Re-Enable Automation, or until the show starts again.
  - Auto-advance, release-all, the watchdog and BLACKOUT hand nothing back.
  - Presses during a pass that records the look don't hand it back either.
  - A fader move hands back that fader's curve only.

## 6. Phases

| Order | Phase | Size | Plan | Needs | Gives you |
|---|---|---|---|---|---|
| 1 | **Q1** Quantize in the document | ~1 d | PR-Q | — | the quantize maths, the op, press-with-clip groups, the settings; the dead keys deleted |
| 1 | **T1** The take model | ~4 d | PR-T | — (its step 7 after Q1) | the pins, takes, offsets, split, `add-take`, Kept takes, what plays, `docs/RECORDED_SHOWS.md`; lanes don't play |
| 2 | **Q2** Quantize in the editor | ~1 d | PR-Q | Q1 | ⌘U, ⌘⇧U, the toolbar menu, the settings dialog |
| 3 | **R1** Record | L | PR-R | T1, Q1 | arm, inputs, Record, count-in, loop passes as takes, BLACKOUT kept inside a pass as a `:blackout` item, the capture path (the look and faders are captured but don't make items yet), the live view of a pass, one undo step per pass |
| 4 | **Q3, Q4** The clip menu; Record Quantization's chooser | ~1¼ d | PR-Q | Q2; R1 for Q4 | right-click on clips; Record Quantization from the editor |
| 4 | **T2** Take lanes and comping | ~5 d | PR-T | T1, R1 (they share the header and toolbar) | see the takes, audition, Enter and ⌘↑/⌘↓, click to comp, ⌘E, take menus |
| 5 | **P1** Presses, the look and the dark replay | L | PR-P | R1, T1, Q1 | tap reactions, the vibe's FX set and bed, and recorded BLACKOUTs replay in a show; a FLASH or VIBE press, or a vibe pad or select, hands the look back (#30); Re-Enable Automation |
| 6 | **P2** Fader automation | M | PR-P | P1 | fader curves recorded and replayed under the live Master |
| 6 | **R2** Capture | M | PR-R | R1 | keep what you just played without pressing Record |
| later | **T3, R3, P3** | Future | | your yes | comp-edge dragging; grid clicks and the map and pattern pads; zone reactions in a replayed look |

**Where the lanes meet:**
- `render-cue` and `render` (`services/show_clock.clj:82`, `:122`) gain T1's `:audition`, then R1's `:pass`, then P1 folds them into `frame-service/cue-render`.
- `show-time/step` (`animation/show_time.clj:385`) gains R1's recording step, then P1's replay stage.
- The editor's toolbar and header rows are changed by Q2, then R1, then T2. T2 renumbers the header ids by row `:index`, Arm's included.
- `timeline/model.clj`'s op cases come from Q1 and T1 side by side, then R1's `:set-track-input`.

## 7. Decisions (answered 2026-12-03)

**How they were answered.** You answered the six I raised (#1, #3, #11, #12, #13, #21) and asked to go on planning. #2–#28 take their recommended answer, by the rule the zones plan uses ("You only need to answer the ones where you disagree", `plans/2026-11-19-zones/10-questions.md@e842569c:5`). Two of yours change a plan: **#11** (BLACKOUT stays in the pass) and **#21** (any input from you hands the look back). The plan review (2026-12-03) added **#29**, an integrator's call you can overrule, and **#30**, answered 2026-12-04: HIT and ACCENT don't hand the look back. Say if any other row should change.

| # | Question | Answer | How | Phase | Where |
|---|---|---|---|---|---|
| 1 | Must a show with takes open in an older build? | No: no file version. "I don't care about backward compatibility" | **yours** | T1 | Q-T1 |
| 2 | An overdub take holds… | what you heard: the main lane's content plus what you played (Live) | ★ | T1 | Q-T2 |
| 3 | Dragging a clip's left edge… | keeps its content in place, as a split does, "just like Ableton". This changes today's trim for every clip | **yours** | T1 | Q-T3 |
| 4 | A show's length counts its takes' spans? | Yes | ★ | T1 | Q-T4 |
| 5 | An audition plays… | only while the editor shows that show | ★ | T1 | Q-T5 |
| 6 | Shown take lanes saved with the show? | Yes, as a live field like a folder's collapse | ★ | T1 | Q-T6 |
| 7 | Move, nudge, duplicate and delete carry a press with its clip? | Yes, as Quantize does | ★ | T1 step 7 | Q-T7 |
| 8 | Quantize settings… | for the session, like snap | ★ | Q1 | PR-Q Q-2 |
| 9 | Quantize while the show lock is on? | Allowed, as any clip edit | ★ | Q1 | PR-Q Q-4 |
| 10 | What does a pass record? | The five vibe controls in R1: HIT, ACCENT, FLASH, VIBE with its bed, and BLACKOUT's dark (#11). Grid clicks and the map and pattern pads in R3 | ★ | R1 | Q-R8 |
| 11 | BLACKOUT while recording? | **Changed:** it doesn't end the pass. "A timeline recording could use blackout as part of their busking workflow, so let's keep those as parts of the recording." The output still goes dark at once; the recorded show keeps counting beats; the pass records the dark as a `:blackout` item, which darkens its show at replay (S-2, C-2) | **yours** | R1, P1 | Q-R1 |
| 12 | How does Record start a stopped show? | At the cursor's bar, on the next bar line of the beat squares, then a count-in of None, 1, 2 or 4 bars, for Record only. "The show's bars should line up to what you play to", with a count-in | **yours** (★ already counted in) | R1 | Q-R2 |
| 13 | Record while the show lock is on? | Yes: replace keeps what it replaces as a Kept take; Undo stays refused | **yours** | R1 | Q-R3 |
| 14 | Tempo? | Refuse when a locked tempo isn't the BPM; CDJ and timecode shows are exempt | ★ | R1 | Q-R4 |
| 15 | Record Quantization and Undo? | Its own undo step after the take (Live) | ★ | R1 | Q-R5, PR-Q Q-1 |
| 16 | A show with its own zone pattern on? | Refuse to record into it | ★ | R1 | Q-R6 |
| 17 | A pass in which a track recorded nothing? | Leave that track alone | ★ | R1 | Q-R7 |
| 18 | Recorded clips that could now reach the audience (the rig changed)? | The editor marks them; they play as any clip | ★ | R1 | Q-R9 |
| 19 | A clip right-click menu? | Build it in Q3 (Quantize, Settings, Delete; T2 adds Split and Copy to Main Lane) | ★ | Q3 | PR-Q Q-3 |
| 20 | Comp highlights? | Only where a copied clip sits | ★ | T2 | Q-T8 |
| 21 | A show's recorded look and your live vibe's look? | **Changed:** a playing show's look (and bed, #24) wins over the vibe's "unless the operator manually turns off the timeline, or starts making inputs". Stopping the show, or **any** press from you (HIT, ACCENT, FLASH, VIBE, a vibe pad; #30 later took HIT and ACCENT out), hands the look and bed back to the live vibe until Re-Enable Automation or the show starts again. Auto-advance and BLACKOUT don't (R-8) | **yours** | P1 | Q-P1 |
| 22 | Where do a show's replayed presses go? | Only to that show's frames, joined with your live presses there | ★ | P1 | Q-P2 |
| 23 | Zone reactions and Map cycles in a replayed look? | Leave them out now; P3 later, with the crowd check at replay | ★ | P1 | Q-P3 |
| 24 | The live bed after a pass? | A show playing a recorded bed keeps the live bed off, handed back as #21 | ★ | P1 | Q-R10 |
| 25 | Automation Arm? | Per track, through the same Arm | ★ | P2 | Q-P5 |
| 26 | Replaying fader 1? | Recorded × live Master: two dimmers in series | ★ | P2 | Q-P6 |
| 27 | Zone-map and pattern pads? | Don't record or replay them now | ★ | later | Q-P4 |
| 28 | Mixed grids (1/8 + 1/8T) and swing? | Later | ★ | later | PR-Q Q-5 |
| 29 | HIT's tempo taps while recording? | **Integrator's call (the plan review, 2026-12-03), yours to overrule:** while a session exists, HIT doesn't tap the tempo. Every HIT press is a tap, so busking would keep moving the BPM, and the beat squares, off the show's bars, against #12. The toolbar's tap and Link still can | review | R1 | PR-R §14 |
| 30 | Should HIT and ACCENT presses hand a replayed show's look back too? | **No (answered 2026-12-04, "go with your recommendations").** Only the presses that change a look live hand it back: VIBE taps, vibe pads and FLASH. A HIT or ACCENT press plays its pulse over the show and leaves the show's look and bed, so playing along to a replayed show keeps its look. This narrows #21 for these two presses only | answered | P1 | PR-P §13 |
| 31 | Should hand edits to the live look (an effects-grid cell, a vibe's FX toggle) hand a replayed show's look back too? | **No (answered 2026-12-05).** Only a VIBE press, a vibe pad or select, and FLASH hand it back (#30). A grid click while a show plays its look changes the live FX set, which that show's frames don't show until one of those, Back to show, or the show stopping | answered | P1 | PR-P §13 |

## 8. Side findings (outside this work)

- **F-1. The live Master isn't always the last dimmer.** The effects grid joins its active cells in map order, not grid order (`services/frame_service.clj:94-101`, zones probe v24, `plans/2026-11-19-zones/probes/vibe_probes_test.clj@e842569c:764-781`). Another cell's Intensity can go up to 3.0 (`animation/effects/intensity.clj:25-30`), so one that lands after the Master can bring the light back up. This is today's behaviour, not something recording adds. Should the Master be forced last, in a plan of its own? **Yes (2026-12-04)**: a plan of its own, not part of this work.
- **F-2.** `handle-apply-op`'s docstring says an event's own undo label wins; the op's label does (`events/handlers/timeline.clj:163-165`, `events/handlers/history.clj:434`). Q1 fixes the docstring.
- **F-3. BLACKOUT can draw one more frame.** Its press changes app state (the voices stop, the cells go off) and then dispatches `:transport/stop` as a second write in the same turn (`vibes/engine.clj:471-490`, `events/core.clj:262-265`). A clock tick that reads state between the two writes still draws whatever else is playing (a show, a grid cue), for about one tick (16.7 ms). This is today's behaviour, found by the PR-R review; recording neither adds nor removes it. A fix would set `[:playback :playing?]` false in BLACKOUT's own state change. **Fixed on master (2026-12-04)**: BLACKOUT's press sets it false in its own write, pinned in `vibes/engine_test.clj` `blackout-is-sticky-test`.
