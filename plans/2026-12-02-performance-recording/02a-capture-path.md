# PR-R detail: the capture path

**Status:** Done (built with R1 and R2, built and merged on `performance-recording/build` (2026-12-04))   **Last verified against:** `8f45affe`
**Depends on:** performance-recording/T1, performance-recording/Q1 (as `02-record.md`)   **Supersedes:** none

This is the detail of `02-record.md` (PR-R) for 00 C-5: how what a pass records gets its show beats and reaches the document. 02 is the plan: its §4–§8 name the namespaces, state, events and tests that these rules become. Paths are under `src/laser_show/`. **NEW** marks what doesn't exist yet. "Review probe n" is `probes/review-pr-r_capture.clj`, run at `426648c2` on this Mac (arm64), with other JVMs running.

## 1. Why this path

| What must be known | (a) event side alone (`:show-clock/read`) | (b) clock alone, observing state | chosen (c) |
|---|---|---|---|
| what a press did: the voice it started, the one it cut | yes: the handler's before and after | only what is left at the next tick: a press and its release in one tick (16.7 ms), or a voice replaced in the same tick, leave nothing to see | event side |
| when it happened | `:input-time`, else the pipeline's `:time` (`events/handlers/triggers.clj:126-130`, `events/core.clj:125`) | not in state: `[:vibe-runtime :held]` has `:at` (`state/domains.clj:130-131`), but a release leaves no time | event side |
| the show's beat at a moment | only the global clock's last tick (`events/core.clj:510-525`) | yes (`animation/show_time.clj:436` `positions`) | clock |
| a loop wrap, a seek applied at the next tick, Stop's or Retrigger's `:restart` (it puts a playing show back at beat 0: probe 5), a CDJ jumping back | no event says so | yes: it applies them (`show_time.clj:122-150`, `:252-295`) | clock |
| a fader moving (PR-P) | never an event (`vibes/faders.clj:41`, `services/show_clock.clj:283`) | yes, every tick | clock |
| the vibe's look switching cells (PR-P) | yes: `[:vibe-runtime :fx-on]` and the cells' `:active?` before and after | only what is left at the next tick | event side |

So the event side writes **what happened and when** (wall-clock ms) into a log in session state, once per event, never per tick. The show clock turns each entry's time into a show beat, decides where each pass begins and ends, and reports a finished pass back as one event. Probe `probes/pr-r_show_time.clj` (results in 02 §1) and the review probe checked the facts this rests on.

## 2. The log (event side)

**Where:** `[:recording :log]` (**NEW**), a vector of entries in seq order, numbered by `[:recording :next-seq]`. **Written by** `recording/wrap-capture` (**NEW**, `events/handlers/recording.clj`), a pipeline wrapper between `timeline-handlers/wrap-normalize-timelines` and `history-handlers/wrap-history` in `handle-event-pipeline` (`events/core.clj:957-958`). There it sees what the show lock let through, normalized: normalizing can drop a show's chase marker (`reconcile-chase-sources`, `events/handlers/timeline.clj:506-538`), which an inner wrapper would miss. `[:recording]` is no document root (`state/history.clj:68`), so the history and the unsaved flag outside it ignore what it writes. **When:** in R1, while the event's state has a `[:recording :session]` with no `:stop`; in R2, always (Capture's window, §6). Otherwise it returns the handler's effects untouched, after one `get-in`.

**Cost per event, on the event thread:** with a session, nine `identical?` checks of the paths below, before and after. Only a changed path is looked into, and that work is bounded by the four roles, the open voices (`:live`) and the look set's cells, never by the log's length. An entry is a small map; `:cue` is a reference.

**How:** it compares the event's `:state` with the result's on `[:playback :pulses]`, `[:vibe-runtime :voices]`, `[:vibe-runtime :fx-on]`, `[:vibe-runtime :current]`, `[:vibe-runtime :blackout?]`, `[:playback :active-cues]`, `[:playback :playing?]`, the session's show (`[:chains :shows id]`) and, only while a route takes `:fx` or a fader, `[:chains :effect-chains]`. Every entry gets `:t`, `engine/event-time`'s rule: `(or (:input-time event) (h/current-time-ms event))` (`vibes/engine.clj:495-496`, `events/helpers.clj:12-19`). It reads the event's type only to tell a Stop from BLACKOUT's stop (the table's stop row). Otherwise what changed covers every cause:
- a press or release from a pad (`events/handlers/vibes.clj:77-79`) or an input (`events/handlers/triggers.clj:128`);
- release-all (`vibes.clj:88`, `triggers.clj:306`) and the watchdog (`services/show_clock.clj:243`);
- auto-advance (`:242`, `vibes/engine.clj:559`);
- a decay's end (`show_time.clj:358`, handled by `events/handlers/timing.clj:176`);
- a grid click stopping a vibe cue (`events/handlers/grid.clj:114`);
- a hand toggle of an effect cell (`:effects/toggle-cell`, `triggers.clj:168-171`);
- an edit of the vibes (`engine/reconcile`, `vibes/engine.clj:701`, called from `events/handlers/vibes.clj:124-132`).

**`[:recording :session :live]`** (**NEW**) `{run cell}` is what the log has open now: the voices open when Record started (`:recording/start` fills it), plus each `:voice-start`, less each `:voice-end`. It is how an end is told without reading the log.

| What changed in the event | Entry (all have `:seq :t :kind`) |
|---|---|
| `[:playback :pulses r :id]` went up, r one of `:hit :accent :flash` (`vibes/engine.clj:137-141`) | `{:kind :press :role r :src (the pulse's :src) :vibe (the current vibe)}` |
| that pulse's `:held?` went from true to false (`:143-149`) | `{:kind :release :role r}` |
| `[:vibe-runtime :voices v]` names a `{:cell :run}` it didn't name before (`:292`, `:222`, `:375`, `:442-443`) | `{:kind :voice-start :voice v :role (v, but :vibe for :bed) :cell :run :mode :vibe :cue (the cue chain value now) :target (its resolution) :cause seq}`; the run joins `:live` |
| a run in `:live` is no longer at `[:playback :active-cues cell :run]` | `{:kind :voice-end :run}`; it leaves `:live` |
| `[:vibe-runtime :current]` changed (`:246`) | `{:kind :vibe-change :to :from (nil for the session's first vibe) :src}`, `:src` the event's (`:pad`, else `:input`) for a key's or a pad's change (a VIBE tap, or a HIT, ACCENT or FLASH press that made a vibe current), `:select` for `:vibe/select`, `:auto` for `:vibe/advance`, `:edit` for `reconcile`; plus `:pulse? false` when `[:playback :pulses :vibe :id]` didn't go up in the same event: the vibe a HIT, ACCENT or FLASH press made current (`ensure-current`, `:260-267`), `reconcile`'s, a select in the dark (`:249-258`; 04 §7.3, §11.12). The session's first VIBE tap or select pulses, `:from` nil or not |
| `[:vibe-runtime :blackout?]` went false to true (`:485-490`) | `{:kind :blackout :on? true}`: the dark opens. The session goes on: BLACKOUT's stop carries `:reason :blackout`, and while a session exists its restart resets no clock (02 §11 S-2) |
| the dark closes: `[:vibe-runtime :blackout?]` went true to false (`:476-484`), or, with it still true, `[:playback :playing?]` went false to true (a Play, a cue start, or timecode taking a show over lit the output in the dark: `events/handlers/timing.clj:83`, `animation/cue_timing.clj:350`, `events/handlers/timing.clj:236-240`) | `{:kind :blackout :on? false}`. A release after such a Play logs a second one, which closes nothing (§5). What the release brings back (the bed, the look) is logged as usual, with this entry as its cause |
| the **look set** gained a cell: the cells in `[:vibe-runtime :fx-on]` and `[:vibe-runtime :voices :flash :fx-on]` that are `:active?` (`state/domains.clj:132-137`), what the engine switched on and not the vibe's `:fx` list (04 §12.1). Only while a route takes `:fx` (P1) | `{:kind :fx-on :cell :chain (the cell's chain value now) :by :set\|:flash :vibe :vibe-name :cause seq}`, the vibe current as the event left it, as 04 §7.8 asks |
| the look set lost a cell (a vibe change, FLASH let go, BLACKOUT, a hand toggle, `reconcile`) | `{:kind :fx-off :cell :vibe :vibe-name :cause seq}` |
| the session's show lost its intent, its intent names another run, or it was paused (a show the clock chases excepted) | the session gets `:stop {:t :why :stop}` |
| the event is a `:transport/stop` whose `:reason` isn't `:blackout`: the toolbar's Stop (`views/toolbar.clj:57`), the title bar's Space and Escape (`views/components/title_bar.clj:154`, `:163`), and the `{:type :stop-all}` and `{:type :blackout}` bindings (`events/handlers/triggers.clj:172-173`), during BLACKOUT too | the session gets `:stop {:t :why :stop}` |
| the session's show left the library | `:stop {:t :why :show-gone}` |

- `:cue` is the chain at `[:chains :cue-chains cell]` as the event left it: a reference, so it costs nothing. The pass handler deep-copies it (02 §7.2). `:target` is `(:target (targets/cue-fallback (:target cue) (get-in state [:grid :column-targets col]) (get-in state [:config :default-target])))` (`routing/targets.clj:133-148`): never nil, and `:all` when nothing sets one, so a show's own target can't take the clip elsewhere (S-1).
- `:cause` is the seq of the event's `:press` or `:vibe-change` entry, else of its `:release` (a solo flash let go starts what it stepped aside, `vibes/engine.clj:363-384`), else of its `:blackout` entry (BLACKOUT's release brings the look back). An entry with no such entry in its event (a hand toggle, `reconcile`) is its own cause. The pass handler gives a voice clip, and an FX item, its cause's beat. So a press, the clip it starts and the cells it switches on share one double (R-2, and PR-Q's group rule, `01-quantize.md` §7 "Groups", which 04 §7.8 extends to FX items).
- A VIBE key's press and release make no entry; the change they make does, as the `:vibe` pulse does (`:258`). A VIBE hold that locks the rotation (`:451-457`) records nothing: it changes no light.

**Examples:**

| Event (time) | Entries |
|---|---|
| `:vibe/press {:role :hit :input-time 100550}`, the pool picks [2 0] | `{:seq 1 :t 100550 :kind :press :role :hit :src :input :vibe v1}`, `{:seq 2 :t 100550 :kind :voice-start :voice :hit :role :hit :cell [2 0] :run r1 :mode :decay :vibe v1 :cue <Hit 2> :target :zone/a :cause 1}` |
| its release 60 ms later, a tap (`:quick-tap-ms` 150, `vibes/engine.clj:345`) | `{:seq 3 :t 100610 :kind :release :role :hit}`: the voice decays on |
| `:show-clock/cue-ended {:cell [2 0] :run r1}` handled at 101068 | `{:seq 4 :t 101068 :kind :voice-end :run r1}` |
| a VIBE tap from a pad, released at 101400, switches v1 to v2 | `{:seq 5 :kind :vibe-change :to v2 :from v1 :src :pad}`, `{:seq 6 :kind :voice-end :run r0}`, `{:seq 7 :kind :voice-start :voice :bed :role :vibe :cell [1 1] :run r2 :cause 5 …}` |
| a HIT press while a solo flash is held, `:decay` mode (`:328-329`) | only `{:kind :press :role :hit …}`: nothing played |
| BLACKOUT at 102300 | `{:seq 8 :kind :blackout :on? true}`, then the voices' `:voice-end`s (seq 9 for r2). Its inline `:transport/stop :reason :blackout` logs nothing. The session goes on |
| any press during BLACKOUT | nothing: nothing changes (`:507`). A `:vibe/select` does change `:current` (`:566-572`) and logs a `:vibe-change` with `:pulse? false`, since it pulsed nothing live (`:256-258`) |
| BLACKOUT's release at 103300 | `{:seq 10 :kind :blackout :on? false}`, then v2's bed as a new run, `{:seq 11 :kind :voice-start :voice :bed :role :vibe :cell [1 1] :run r3 :cause 10 …}`, and, while a route takes `:fx`, the look's `:fx-on`s |
| a Stop during BLACKOUT | the session's `:stop`; the dark is cut there (§5) |
| the Stop at 104300 | the session's `:stop`, and no entry: neither Stop ends the bed (the editor's removes only the show's intent, `events/handlers/timeline.clj:435-438`; the transport's leaves every intent, `subs.clj:352-354`), so r3 is still open |

**Invariants:** the log only grows between pass writes, in seq order; `wrap-capture` writes only `[:recording]`; with no session (R1) the result is `identical?` to the handler's.

## 3. Stamping (clock side)

**Time bases.** `now-ms` is fractional ms since the clock's first tick, on `System/nanoTime` (`services/show_clock.clj:292-294`). Input times are `System/currentTimeMillis` (`input/events.clj:29`, `:43`, `:68`), and so is the pipeline's `:time` (`events/core.clj:125-128`). `tick!` reads the wall clock once more, right after its state read (`:278`), and passes it to `step` as `(:wall-ms inputs)` (**NEW**); every entry in that state is then older than it. `engine-inputs`' read (`:323`, Identify's timing) and `vibe-step`'s (`:241`) stay as they are. With `o = wall-ms − now-ms`, an entry at wall time t is at `m = t − o` on the clock's base. The two clocks run at the same rate; the wall clock's granularity (about 1 ms on macOS and Linux, coarser on some Windows machines) bounds the error.

**The rule.** Each tick, while a session is in `[:recording :session]`, the clock first finds this tick's boundary (§4), then stamps every entry with a seq above its `:stamped-to`, found by index (`seq − (:seq (first log))`), not by a scan:
1. `m = min(now-ms, max(t − o, now-ms − 250))`: an entry is dated at most 250 ms back, as `zone-maps/press-beats` caps a learned key's press (`routing/zone_maps.clj:117-119`, `:135-144`), and never ahead (a wall-clock step back).
2. The pass whose time span holds m gives the beat: `beat = p + (m − m_p) × r`, from that pass's latest anchor `[m_p p r]` with `m_p ≤ m`, r its show's beats per ms (`playback/cue-bpm`, `timeline/playback.clj:22`, ÷ 60 000).
3. An m outside every pass (before the first, a count-in; or while the session waits for a deck) gets nil. A voice started there that is still open when the next pass opens is open at its start (§4).
4. A closed pass is reported only `max-age-ms` (250 ms) after it closed (R1's review), so an input dated back into it while it waits still lands in it, on its own side of a wrap or a jump (`recording-test/a-late-input-before-a-jump-lands-in-the-pass-it-was-played-in-test`). An m inside a pass reported at an earlier tick (only an input older than the cap) goes to the start of the pass open now. At a loop's wrap that is the same place musically (the loop's end is its start), and the move is how late the event came: under one tick unless the app is overloaded. With no pass open, it gets nil.

**Anchors.** A pass anchors at its start. It anchors again when its show leaves the anchor's line by more than 1e-6 beats: the rate changed (the toolbar's TAP, a tap-tempo key, Link; HIT doesn't tap while a session exists, 02 §11 R-1), the run skipped a stall of more than 1 s (`animation/cue_timing.clj:166-168`), or the source set the position (a show the clock chases: every tick, `playback/apply-chase`, `apply-djlink-chase`, `timeline/playback.clj:136`, `:192`). The new anchor is the tick before's `[m_prev p_prev r′]`, r′ this tick's rate, since a tick advances at the BPM it reads. A pass keeps its anchors of the last 250 ms, so rule 2 finds an older entry's.

| Pass anchor `[m_p p r]` (r: 120 BPM = 0.002 beats/ms) | Entry m | Seen at now-ms | Beat |
|---|---|---|---|
| `[52300 8.0 0.002]` | 52550 | 52566.7 | 8.5 |
| same | 52560 | 52566.7 | 8.52 |
| same, the entry 400 ms old | 52166.7 (now − 400) | 52566.7 | dated at 52316.7 (now − 250): 8.0333 |
| same, the wall clock stepped back 5 ms | 52571.7 | 52566.7 | dated at now: 8.5334 |
| pass 1 `[52300 8.0 0.002]`; the tick at 56300 saw the wrap (16 → 8, loop [8 16)) and opened pass 2 `[56300 8.0 0.002]` | 56295 | 56300 (the wrap's own tick) | pass 1: 15.99 |
| same | 56295 | 56316.7 (pass 1 reported the tick before) | pass 2's start: 8.0 (rule 4) |
| `[52300 8.0 0.002]`, the BPM tapped to 128 with the toolbar's TAP, read first at the tick after 53000: anchor `[53000 9.4 0.0021333]` | 53500 | 53516.7 | 10.4667 |
| the session's count-in, no pass yet | 51900 | 51916.7 | nil (a voice-start becomes an open voice) |
| `[52300 8.0 0.002]`, BLACKOUT on at m 54300 (beat 12.0): its restart reset no clock, so the anchor stands | 55300 (the release) | 55316.7 | 14.0 |

**Invariants:** a stamp is a function of m and the pass's anchors; one event's entries share t and are stamped at the same tick, so they get the same double; every stamp lies in its pass's span; stamps of one pass never decrease with m.

## 4. Passes (clock side)

The clock keeps `(:recording runtime)` (**NEW**, in `show-time/!runtime`, `animation/show_time.clj:71-80`, which only the clock thread writes). It makes it when it first sees a session (in the count-in too), and drops it once the session is gone from app state (a written `:last?` pass, or `:session-ended`; New and Open wait for that, 02 §6):

```clojure
{:session rec-1 :key [:show s1]
 :passes {1 {:start 8.0 :start-ms 52300.0 :at-loop-start? false
             :anchors [[52300.0 8.0 0.002]]          ; [m beat rate], those of the last 250 ms (§3)
             :offsets {r0 37.25}                     ; each vibe cue run's own beats at the start: accumulated + phase offset
             :beat-offset 56.0                       ; global beats − show beats at the start (04 §12.3)
             :samples {}}}                           ; {slot [[beat value] …]} while a route takes a fader (04 §12.2)
 :current 1                                          ; the open pass, or nil
 :stamps {1 {:beat 8.5 :pass 1}, 2 {:beat 8.5 :pass 1}}
 :stamped-to 2
 :reports {}}                                        ; {pass report}: each made once, when its pass closes
```

**A pass opens:**

| Session | Opens when | Start beat, and its moment |
|---|---|---|
| started from a stop (an intent with `:at-global-beat G`, 02 §7.1) | the show reaches the punch-in: the cursor, or with Punch on the brace's start | the punch-in, at the moment the show was there (`now − (pos − punch-in) ÷ r`), so a run that starts just past it (02 §7.1's third row) still opens there |
| started while the show plays or was paused | at once; with Punch on, when it is inside the brace | the show's beat at the Record event's t, or the brace's start |
| on a show the clock chases | the chase plays it (a chase entry at the key, not `:stopped?`, `show_time.clj:252-295`) | its beat then |
| after a boundary below | at once, unless the session stopped; with Punch, only inside the brace, as the first pass (`punch-opens`) | the show's new beat, at the boundary's moment; with Punch, the brace's start when the show plays to it |

At the opening, the clock fills in two things:
- `:offsets`: each vibe cue run's own beats at the opening moment, its `:accumulated-beats` plus its `:phase-offset` (what `get-cue-timing-context` gives its modulators, `animation/cue_timing.clj:217-226`), less what it played since that moment. A voice open then gets this as its `:timeline/offset` in that pass (C-2), whether it was open when Record started or carried over a boundary. The phase offset counts: a vibe cue glides toward the global clock's phase (`:260-278`), 0.35 beats 8 beats after a start at global 63.4 (review probe 2), and a bed copied with `:accumulated-beats` alone would replay that far out of phase.
- `:beat-offset`, the global clock's beats less the show's (04 §12.3). It holds while no tap (the toolbar's or a tap-tempo key's; HIT's is off while a session exists) and no Link shift moves the global clock's phase, which never moves a show's (`align-cue-timing-phase` keeps timelines, `cue_timing.clj:69-76`; `:shift` skips them, `show_time.clj:135-138`).

**Faders.** Each tick while a pass is open and a route takes `:fader-1` or `:fader-2`, the clock samples `(:faders inputs)` (`services/show_clock.clj:283-285`, passed into `step` with `:wall-ms`) for that slot, at this tick's show beat. It keeps a sample when the value moved by more than 1e-6, and the first and the last (at the pass's end). For slot 1 it samples 1.0 while the Master's cell isn't `:active?` (04 §12.2). That cell is `faders/master-at`'s (`vibes/faders.clj:111-118`), found when Record starts and again when `[:chains :effect-chains]` changes (`wrap-capture`, the session's `:master-cell`). So the tick does one lookup, never a scan of the grid. Samples stay in the pass, never in app state.

**A pass closes** (the tick sees it; the end beat is on the show's old timeline):

| Cause | Seen as | End beat, and its moment | `:ended` | Next pass |
|---|---|---|---|---|
| loop wrap | the position went down, the tick before was inside the loop `[s e)`, and no restart or seek id is new | e, when the show crossed it: `m_prev + (e − p_prev) ÷ r` | `:wrap` | opens at s, at that moment, `:at-loop-start? true` |
| a seek, Retrigger, Stop's `:restart`, another run at the key, or a position that went down any other way (a loop switched on, or moved, under the playhead: from 30 to 22.03 for `[16 24)`, review probe 3) | the run's `:seek-id` changed (`show_time.clj:177-181`), or the restart request's id did (`:144`) and its `:keep` isn't `:all`, or the run id did, or the position went down from outside the loop | the old position, at this tick | `:jump` | opens at the new position |
| a CDJ or timecode jump | a chased position more than 0.05 beats from where its anchor puts it | same | `:jump` | same |
| the session's `:stop` (Record again, Stop, pause) | `[:recording :session :stop]` | `beat(t)` of the stop; with Punch and the loop off, the brace's end if `beat(t)` is past it (the show passed it between two ticks), as `:punch-out` | `:stop` | none: the session ends |
| Punch with the loop off | the position reaches the brace's end | the brace's end | `:punch-out` | none until Stop |
| the chase stops playing it | no chase entry at the key, or `:stopped?` | the last position | `:paused` | opens when it plays again |

- BLACKOUT closes no pass. While a session exists its restart resets no clock (`:keep :all`, 02 §4), so the position runs on in the dark, and a loop wraps there as it does in the light (02 §7.3).
- A new `:chase-id` at the key with the beat carried on is no boundary. A pass written into a CDJ show gives it a new chase version (`events/handlers/timeline.clj:506-538`), and the clock then starts a new episode at the same beat (`show_time.clj:226-235`, `:282-283`): review probe 4 saw the id go from version 0 to 1, and the beat from 8.067 to 8.1, a tick's advance. Taken as a boundary, every write would cut the pass after it.
- When one tick sees both the session's `:stop` and a restart (a Stop asks for one, during BLACKOUT too), the `:stop` row wins: the pass ends at `beat(t)` of the stop, and none opens.
- A report's `:loop?` is true only for a pass that opened at the loop's start (`:at-loop-start?`: by a wrap, or Record there) and closed by a wrap: it covers the whole loop (C-4, 01 §7).

**Order inside `show-time/step`** (`animation/show_time.clj:414-425`): requests, runs, the clocks, the pulses and the chase as now; then **NEW** `recording/clock-step`, given the runtime from before the step (the tick before's positions) and the one after it. It finds this tick's boundary and its moment, closing and opening passes. Then it stamps the new entries, so an entry after a wrap's moment lands in the next pass and every stamp lies in its pass's span. Then it makes the report of a pass closed this tick, and adds every unwritten pass's report to `pending-reports`' (`:337`).

**Reports.** A closed pass is reported 250 ms after it closes (§3 rule 4; an overdub's next cycle replays it that much later), and again while app state hasn't written it. Each report is made once, at its pass's close, and kept in `:reports`. Every tick until `[:recording :written]` has it, `clock-step` adds that same object to the pending reports, and `due-reports` (`:362`) sends it at most every 250 ms (`report-interval-ms`, `:96`). `due-reports` keys its memory by the whole report (`:370`). A Clojure map caches its hash and `=` tries `identical?` first, so a resent report costs one lookup, whatever its size: 0.6 µs a tick for 10 000 stamps, against 1.4 ms if its `:stamps` were made again each tick (review probe 1). So no report is rebuilt, and none is read back from the clock: a small report and an effect that reads the buffer would cost a second path for the same 0.6 µs.

```clojure
{:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1
 :span [8.0 16.0] :loop? false :ended :stop :last? true
 :stamps {1 8.5, 2 8.5, 3 8.62, 4 9.536, 5 10.2, 6 10.2, 7 10.2, 8 12.0, 9 12.0, 10 14.0, 11 14.0}
 :offsets {r0 37.25} :beat-offset 56.0 :samples {}}
```

That is 02 §7.2's pass. §2's examples are its entries: the first seven, then BLACKOUT's `:blackout` and `:voice-end r2` (seq 8 and 9), and its release's `:blackout` and the bed's return (seq 10 and 11). The Stop at wall 104300 logs none and ends the pass at 16.0. On the clock's base the wall clock is 48 000 ms ahead there (o), so §3's first rows (m 52300 for wall 100300) are the same pass, and so is its BLACKOUT row: the restart reset no clock, so one anchor serves the whole pass. The show's 8.0 sat on global beat 64.0, hence `:beat-offset` 56.0. `:loop? false`: there is no loop.

- `:stamps {seq beat}` holds the pass's entries, and those seen before it outside every pass (a count-in's, a wait's) with nil. The pass handler drops from the log exactly the entries it names. Seq order doesn't separate passes, since a late input can have a higher seq than an entry of the next pass.
- `:last? true` when the session stopped with it. A stop with no pass open sends `{:event/type :recording/session-ended :session rec-1}` instead, with `:count-in? true` when the show's run hadn't started yet (the stop came before G).
- Neither carries a tick time, so each is the same object at every tick, the rule `chase-reports` keeps (`show_time.clj:310-313`). The clock forgets a pass once `[:recording :written]` has `[session pass]`.

R1's review moved this to a 250 ms hold (§3 rule 4). Writing soon, rather than after a longer grace, matters for overdub: a loop's next pass replays the last one's items within a tick or two of the wrap (§3's rule 4 handles the stragglers).

**Published:** the snapshot (`show_time.clj:534-547`) gains `:recording`, the runtime map above plus `:count-in-at` (G) and `:state` (`:count-in`, `:recording`, `:waiting`), or nil. Publishing it is a reference, which allocates nothing. While the show moves it is a new map each tick, but only by `:last`, the tick's look at the show: on a tick with no boundary, no new entry and no new sample every other key keeps its value, and an unwritten report and the list of them stay the same objects (`recording-test/a-quiet-tick-keeps-the-recording-runtime-test`; as built after the audit, §8). The editor's overlay draws from it (02 §4, views).

## 5. From a pass to items (the pass handler)

`recording/pass-takes` (**NEW**, pure) starts from what was open at the pass's start (the session's carry: `:open`, `:open-look`, `:dark?`, with the report's nil-stamped entries applied), then joins the pass's entries with their stamps:

| Entries | Items, on each armed track whose input has the role |
|---|---|
| `:voice-start` s and its `:voice-end` e in the pass | a voice clip: start = the stamp of s's `:cause`, end = e's stamp. Its items are the cue's, deep-copied (`chains/deep-copy-items`, `animation/chains.clj:280`), with their nested `:timeline/start`s moved by start − offset, as `move-clip` moves a clip's children (`timeline/model.clj:235-257`): nested windows stay absolute (D5), and the cue's ran from its own beat 0 |
| `:voice-start` without an end in the pass | a voice clip cut at the pass's end; the voice stays open for the next pass |
| a voice open at the pass's start | a voice clip from the start, `:timeline/offset` from the report's `:offsets` |
| `:press` p and its `:release` | a press item from p's stamp, duration to the release (at least `min-clip-length`, `timeline/model.clj:195`), with `:recorded {:session :pass}` |
| `:press` held at the pass's end | cut there; the next pass gets `:press {:continued? true}` from its start, with that pass's `:recorded {:session :pass}` |
| `:vibe-change` | `{:type :press :role :vibe :timeline/duration 0.0625 :press {:to :from :src} :recorded {:session :pass}}`, at the change, never at the VIBE key's press (04 §11.1); its `:press` has the entry's `:pulse? false` when it has one |
| `:blackout :on? true` b and the first `:blackout :on? false` f after it, in the pass | `{:type :blackout :timeline/start (b's stamp) :timeline/duration (f's − b's) :recorded {:session :pass}}`. It has no role, so it is in no Quantize group (01 §7). Equal stamps give no item, and an `:on? false` with no dark open closes nothing |
| a dark still open at the pass's end (a wrap, a jump, a Stop in the dark) | cut there; the next pass, if any, gets one from its start |
| the carry's `:dark?` at the pass's start (Record in the dark, or a dark carried on) | a `:blackout` item from the start to the first `:on? false` |
| a `:voice-start` whose cue has enabled `:zone-patterns`, or is a timeline (`cue-chains/timeline-cue?`) | no clip; the pass's notice counts it (S-1, 02 §8) |
| the carry's `:open-look`, then `:fx-on` and `:fx-off` (P1, a route takes `:fx`) | `replay/fx-items` (04 §7.8) makes FX items. Its input is `[{:beat (the span's start) :on {cell chain} :vibe :vibe-name} {:beat (the entry's stamp) :on … :off … :by … :vibe :vibe-name} …]` and `{:span :beat-offset :session :pass}`. Each change names its own vibe, since a pass can change vibes (02 §13) |
| the report's `:samples` (P2, a route takes a fader) | `replay/automation-items` (04 §7.8): `{slot points}` and `{:span :session :pass}` |

**Routing:** `:hit`, `:accent` and `:flash` items go to tracks whose input has that role; `:vibe` items and bed clips to tracks whose input has `:vibe`; `:blackout` items to tracks whose input has `:blackout`. FX items go to `:fx` tracks, and a slot's automation to `:fader-1` or `:fader-2` tracks. The routes are the session's, fixed when Record started; a track that is gone, or no longer a leaf, when the pass is written (deleted, or undone away mid-pass) is skipped, and a role left with none is dropped and named in the pass's notice. A press and the clip it started get the same role, start, track, session and pass, so Quantize moves them together (`01-quantize.md` §7). The groups need equal `[:recorded :session]` and `[:recorded :pass]`, so items of different passes never join. An FX item shares their start, session and pass, so 04 §7.8's extension of the groups moves it too. A track that got nothing from a pass gets no take (02 Q-R7). That includes a fader that didn't move: `automation-items` gives it nothing, so its earlier curve stays (04 §12.4).

After the write the session carries forward what is still open at the pass's end: voices (`:open`), holds, the look set (`:open-look`, each cell with its chain, `:by`, `:vibe` and `:vibe-name`) and the dark (`:dark?`). Then it drops the entries the report's `:stamps` names. A report whose show is gone writes nothing, and still adds its pass to `[:recording :written]`, so the clock stops resending it.

## 6. What R1 builds for PR-P, and what R2 adds

- **The look (for P1):**
  - `wrap-capture`'s `:fx-on` and `:fx-off` rows (§2) and the session's `:open-look` (the look set when Record starts, with each cell's chain then) are R1's. They only run while a route takes `:fx`.
  - P1 adds `:fx` to "Records ▸" and the `replay/fx-items` call to `pass-takes`.
  - The beat of a look change is its event's one stamp. That is the press's, or the vibe change's (04 §12.1).
- **Faders (for P2):** the sampling in §4, the pass's `:samples` and the report's are R1's. They only run while a route takes a fader. P2 adds `:fader-1` and `:fader-2` to "Records ▸" (per-track Automation Arm through the same arm, 04 Q-P5 A) and the `replay/automation-items` call.
- **R2, Capture:**
  - `wrap-capture` logs always, keeping the last `capture-window-ms` (**NEW**, 120 000).
  - With no session, the clock stamps each new entry with the global clock's beat instead (`show-time/global-beats`, `show_time.clj:507`), into `(:capture runtime)`.
  - `:recording/capture` reads those through `:show-clock/read` (02 §4).
  - With no session, BLACKOUT's stop asks for the restart it asks for today (02 §4), and that puts the global clock back to 0, as a Stop or a Retrigger does. So Capture takes nothing from before the last restart, whose stamps are on the old count. A dark inside the window becomes a `:blackout` item, as in a pass (§5).

## 7. Cost (R-7), and the log's growth

**The clock thread, 60 Hz.** With no session and no recording runtime, show time doesn't call `clock-step` (`animation/show_time.clj`, `step`), so a tick without one pays nothing for it; the scorecard's `:tick` metric (`test/laser_show/perf/scorecard_test.clj`, its baseline in `scorecard.edn`) must stay within its band. While a pass records, a tick with no new entry allocates for its look at the show (`:last`, one small map, and the runtime map's path to it: 504 bytes a call for `clock-step` alone, §8), for an anchor when its show leaves the anchor's line (every tick for a chased show), and for a fader sample when a recorded fader moved. A resent report costs one lookup (§4, review probe 1). Stamping runs once per new entry, found by index. A **NEW** `:tick-recording` metric measures a tick with a session open, one HIT voice playing, one armed track quieted, an unwritten report of 1 000 stamps and fader 1 recorded and moving. Its baseline is recorded in R1's clock step. The render's `:pass` (02 §4) adds one set lookup per item for one show per tick.

**The event thread.** `wrap-capture`'s cost per event is §2's. The pass write runs once per pass: `add-take` per track and one normalize.

**The log's growth.** A HIT press makes about four entries (press, voice start, release, voice end). At four presses a second, a ten-minute pass without a loop holds about 10 000 entries, a few MB of small maps and references, until it is written; a loop pass's go at each cycle's write. The session's end clears the log. The overlay draws only what is in view: inside a pass the stamps rise with seq to within the 250 ms an input may be dated back, so a binary search finds where the view starts, and the voices still open (a handful) are drawn from their start.

## 8. As built after the audit (2026-12-05)

On `performance-recording/gaps` (base `69c04589`), macOS arm64, other agents' JVMs on the machine; three read-only completeness audits found these gaps against §4 and §7.

| Commit | What |
|---|---|
| `c9c0ecc8` | §4's "Punch with the loop off" row now happens: `start-plan` takes the brace from the loop's `:start` and `:duration` (through `cue-timing/finite`, a positive length) whenever Punch is on, loop on or off. Before, it read the brace only with the loop on, and the punch-out needs the loop off, so Punch did nothing in the case it was designed for. `pass-boundaries-test` gains 02 §7.3's rows: red first, no pass in 10 s with the loop off |
| `d4aa7d9e` | §4's "Published" and §7's quiet tick: `clock-step` rebuilt its runtime every tick (anchors through two `filterv`, the reports map, the report list, `:now-ms`, an empty lazy seq of new entries, `get-in` paths, a closure). Each helper now gives back what it was given when nothing changes, the reports are filtered only when `[:recording :written]` changes, and their list is kept beside the map it was made from. Red first: `a-quiet-tick-keeps-the-recording-runtime-test` (`:now-ms`, `:passes` and `:reports` changed, the list was rebuilt) |

**Measured** (bytes per call, escape analysis off, counts not timings): `clj -M:mac-arm:test scorecard`, `:tick-recording` 793,183 before and 784,517 after (baseline 792,592 lowered to 784,517; `:tick` 2,953,427 and 2,953,425, unchanged). A probe of `clock-step` alone, not committed (02 §7.2's world, a pass open and the show moving, nothing new, 3,000 calls to warm and 500 counted): 7,496 bytes a call before, 504 after, of which an estimated 50 are the probe's own loop; with fader 1 routed and still, 8,144 and 624. The rest is the new `:last` and the runtime map's path to it, so §7's sentence now names it.

**Names.** §5's `:open-look` (02 §5's too) is `:look` in the session the code keeps, and the plan's `:punch?` is `:punch`, the brace; `state/domains.clj` now documents both.

**Tests**, focused: `recording-test`, `recording-spans-test`, `recording-walk-test` at its default seeds (12 passes, 4 presses on the ledger, the same before and after the tick's change), `recording-handlers-test`, `show-time-test`, `show-clock-test`, `show-clock-replay-test`, `recording-property-test`: green.

**The integrator's sweep.** `RECORD_FUZZ_SEEDS=200` on `f46d2dfa` failed seed 106: a FLASH dated 18 ms back, handled just after the loop's wrap, was written at the end of pass 1, and the walk's ledger wanted it at the start of pass 2. §3 rule 4 says pass 1, and the code was right: the shrunk steps fail the same with this file as it was before the quiet tick and before this branch, and on the old walk too, whose steps can reach the case. NEW `recording-test/a-late-input-before-a-wrap-lands-in-the-pass-it-was-played-in-test` pins rule 4 at a wrap. The ledger now places a press dated back before the open pass's start on the closed pass's side: after a wrap before the loop's end, after a jump (or within the wall clock's ±1 ms of the boundary) `:maybe` (`d1111074`). Invariant 4's floor is a clip every three seeds (`ae28355e`). Then `RECORD_FUZZ_SEEDS=200` green: 872 passes, 111 presses on the ledger, 126 clips on their cause's beat, 552 captures; `RECORD_S1_FUZZ_SEEDS=200` green. The full suites are the integrator's.


## 9. As built after the review of the audit's fixes (2026-12-05 to 06)

On `performance-recording/gaps`, macOS arm64, other agents' JVMs on the machine. The review of `69c04589..f46d2dfa` found 5 should-fix and 5 nits; all are fixed:

| Finding | Commit | What |
|---|---|---|
| 1, 2, nit 6: Punch that records nothing; Punch on a chased show; a loop at `##Inf` | `43daf477` | The integrator's ruling (the owner may overrule, below): Record refuses with a notice, and starts no session, when the loop is off and playback (the cursor, or a playing or paused show's beat, read through a capture read: `record-reads-position?`) is at or past the brace's end, or the brace has no finite, positive length. A chased show ignores Punch. NEW `loop-brace` reads the brace through `cue-timing/finite` for Punch, the cursor rule and `loop-of` |
| 3: a jump in a Punch session opened outside the brace | `086ba101` | NEW `punch-opens`, the one opening rule for a Punch session's passes, the first and every one after a jump (§4's table). `:punched?` goes; a seek back after the punch-out arms Punch again |
| 3's sequel: Stop between the brace's end and the tick that would see it | `2b085a75` | the pass punches out at the brace's end (§4's table) |
| 3, 4: Punch's rows and the walk's check | `43daf477`, `086ba101`, `8e10c09a` | `pass-boundaries-test` rows: a brace behind the cursor, zero-length or none (refused), Record while playing before and inside the brace, a count-in into it, the loop switched on mid-pass, a seek in and after a punch, the Stop above; `a-chased-show-ignores-punch-test`. Walk invariant 15 (02 §7.4) after every tick, its passes counted and floored at one every two seeds |
| (the walk's reach, found by 17be67a9's longer walk) | `fa808557` | no log entry is stamped into a pass before one logged ahead of it (`:pass-floor`, §3 rule 4): RECORD_FUZZ seed 34's overlapping ACCENTs |
| 5, nit 7: the walk's floors | `17be67a9` | the walk reaches more presses (a deleted track comes back, a BLACKOUT is released, 500 steps a seed); NEW floors for sessions a pause ended and Opens refused |
| nit 8 | `e484dd0d` | the quiet-tick test routes fader 1, still; `clock-step`'s docstring names the count-in's beats |
| nit 9, nit 10 | `3774d2e1`, `97fe6fab` | P1's (04 §16) |

`58196b8e` merges master `3a4b5257` (the default show): `state.templates` is `test-support.starter` there, so `recording-walk-test`'s requires conflicted (both kept) and `recording-spans-test` now requires the starter too.

**Tests**, focused, on `58196b8e` and after: `recording-test` 48 tests, 280 assertions (the Stop row red first on `3774d2e1`'s code: `[[1 [16.0 23.995] :stop false]]`); `recording-walk-test` at its default seeds (14 passes, 4 presses, 2 clips, 21 captures, 6 pause endings, 5 Opens, 2 Punch passes) and at `RECORD_FUZZ_SEEDS=40` (476 passes, 81 Punch passes, 10 of them punch-outs), green before and after the Stop fix; a punch-out moved 0.5 beats past the brace fails invariant 15 on 7 of the 40 seeds, but not at the default seeds, which reach no punch-out. With `recording-spans-test`, `recording-handlers-test`, `recording-property-test`, `show-time-test`, `show-clock-replay-test`, `replay-test`, `model-test`, `persistent-test`, `menu-file-handlers-test` and `open-sweep-test`: 356 tests, 12,728 assertions, green. Headless `ui-test.perform-test` green. Kondo clean at warning level. Nothing on the safety list changed.

**The integrator's sweep** on `647688e2` failed seeds 135 and 179 on the ledger, "a press item no press played"; the walk was wrong, not the code. A press logged between Record and the session's first tick, with no pass open yet, was in the ledger at the show's beat at the press. But the tick puts it on the first pass's line, and a seek between Record and that tick moves the line (135: the HIT at 1.83, the pass and the press at the seek's 4.0). Dated back before the pass opened, `:pass-floor` (`fa808557`) puts it at the pass's start (179: a HIT 233 ms before Record, at 4.398). Tried on a scratch worktree with this walk: 179 green on `086ba101`'s code, red from `fa808557`; 135 red on `de92df7f`'s too, reached only by `17be67a9`'s longer walk. The ledger now takes such a press's beat from the pass that tick opened (NEW `first-pass-beat`, still `:maybe`), so for those presses it checks the beat against the pass, not the show. Then `RECORD_FUZZ_SEEDS=200` green: 1,624 passes, 392 presses on the ledger, 510 clips on their cause's beat, 1,040 captures, 385 Punch passes.

**Left:** the integrator's full unit and UI suites on the merged tree. The default seeds reach no punch-out (the walk picks Punch on in about 1 step in 350, and S1 has no brace until its loop is toggled), so invariant 15 bites only in a sweep. The refusal in finding 1 is the review's option (a), and the owner kept it (2026-12-07): Record says why it can't punch before it starts, where option (b), Live's silent punch with a notice at the end, would tell it only after a pass that recorded nothing.
