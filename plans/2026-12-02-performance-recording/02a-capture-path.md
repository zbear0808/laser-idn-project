# PR-R detail: the capture path

**Status:** Ready (2026-12-03: as `02-record.md`)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/T1, performance-recording/Q1 (as `02-record.md`)   **Supersedes:** none

This is the detail of `02-record.md` (PR-R) for 00 C-5: how what a pass records gets its show beats and reaches the document. 02 is the plan: its §4–§8 name the namespaces, state, events and tests that these rules become. Paths are under `src/laser_show/`. **NEW** marks what doesn't exist yet.

## 1. Why this path

| What must be known | (a) event side alone (`:show-clock/read`) | (b) clock alone, observing state | chosen (c) |
|---|---|---|---|
| what a press did: the voice it started, the one it cut | yes: the handler's before and after | only what is left at the next tick: a press and its release in one tick (16.7 ms), or a voice replaced in the same tick, leave nothing to see | event side |
| when it happened | `:input-time`, else the pipeline's `:time` (`events/handlers/triggers.clj:126-130`, `events/core.clj:125`) | not in state: `[:vibe-runtime :held]` has `:at` (`state/domains.clj:130-131`), but a release leaves no time | event side |
| the show's beat at a moment | only the global clock's last tick (`events/core.clj:510-525`) | yes (`animation/show_time.clj:436` `positions`) | clock |
| a loop wrap, a seek applied at the next tick, Stop's or Retrigger's `:restart` (it puts a playing show back at beat 0: probe 5), a CDJ jumping back | no event says so | yes: it applies them (`show_time.clj:122-150`, `:252-295`) | clock |
| a fader moving (PR-P) | never an event (`vibes/faders.clj:41`, `services/show_clock.clj:283`) | yes, every tick | clock |
| the vibe's look switching cells (PR-P) | yes: `[:vibe-runtime :fx-on]` and the cells' `:active?` before and after | only what is left at the next tick | event side |

So the event side writes **what happened and when** (wall-clock ms) into a log in session state, once per event, never per tick. The show clock turns each entry's time into a show beat, decides where each pass begins and ends, and reports a finished pass back as one event. Two feeds (events, ticks) fill one pass buffer on the clock, which sends one report per pass. Probe `probes/pr-r_show_time.clj` (results in 02 §1) checked the facts this rests on.

## 2. The log (event side)

**Where:** `[:recording :log]` (**NEW**), a vector of entries in order, numbered by `[:recording :next-seq]`. **Written by** `recording/wrap-capture` (**NEW**, `events/handlers/recording.clj`), a pipeline wrapper put just outside `show-lock/wrap-show-lock` in `handle-event-pipeline` (`events/core.clj:953-954`), so it sees what the lock let through and runs inside `wrap-normalize-timelines` and `wrap-history`. `[:recording]` is no document root (`state/history.clj:68`), so nothing it writes is undone or unsaved. **When:** in R1, while `[:recording :session]` exists and has no `:stop`; in R2, always (Capture's window, §6). Otherwise it returns the handler's effects untouched, after one `get`.

**How:** it compares the event's `:state` with the result's `:state` on eight paths, each skipped while `identical?`: `[:playback :pulses]`, `[:vibe-runtime :voices]`, `[:vibe-runtime :fx-on]`, `[:vibe-runtime :current]`, `[:vibe-runtime :blackout?]`, `[:playback :active-cues]`, `[:playback :playing?]` and `[:chains :effect-chains]`. Every entry gets `:t (or (:input-time event) (:time event))`, the rule `engine/event-time` uses (`vibes/engine.clj:495`). It reads the event's type only to tell a Stop from BLACKOUT's stop (the table's stop row). Otherwise what changed covers every cause:
- a press or release from a pad (`events/handlers/vibes.clj:77-79`) or an input (`events/handlers/triggers.clj:128`);
- release-all (`vibes.clj:88`, `triggers.clj:306`) and the watchdog (`services/show_clock.clj:243`);
- auto-advance (`:242`, `vibes/engine.clj:559`);
- a decay's end (`show_time.clj:358`, handled by `events/handlers/timing.clj:176`);
- a grid click stopping a vibe cue (`events/handlers/grid.clj:114`);
- a hand toggle of an effect cell (`:effects/toggle-cell`, `triggers.clj:168-171`);
- an edit of the vibes (`engine/reconcile`, `vibes/engine.clj:701`, called from `events/handlers/vibes.clj:124-132`).

| What changed in the event | Entry (all have `:seq :t :kind`) |
|---|---|
| `[:playback :pulses r :id]` went up, r one of `:hit :accent :flash` (`vibes/engine.clj:137-141`) | `{:kind :press :role r :src (the pulse's :src) :vibe (the current vibe)}` |
| that pulse's `:held?` went from true to false (`:143-149`) | `{:kind :release :role r}` |
| `[:vibe-runtime :voices v]` names a `{:cell :run}` it didn't name before (`:292`, `:222`, `:375`, `:442-443`) | `{:kind :voice-start :voice v :role (v, but :vibe for :bed) :cell :run :mode :vibe :cue (the cue chain value now) :target (its resolution) :cause seq}` |
| a voice the log has open no longer has its run at `[:playback :active-cues cell :run]` | `{:kind :voice-end :run}` |
| `[:vibe-runtime :current]` changed (`:246`) | `{:kind :vibe-change :to :from (nil for the show's first vibe, which pulses nothing: :249-258) :src (:input, :pad, :select, :auto)}` |
| `[:vibe-runtime :blackout?]` went false to true (`:485-490`) | `{:kind :blackout :on? true}`: the dark opens. The session goes on: BLACKOUT's stop carries `:reason :blackout`, and while a session exists its restart keeps the recorded show and the global clock (02 §11 S-2) |
| the dark closes: `[:vibe-runtime :blackout?]` went true to false (`:476-484`), or, with it still true, `[:playback :playing?]` went false to true (a Play or a cue start lit the output in the dark, `animation/cue_timing.clj:350`) | `{:kind :blackout :on? false}`. A release after such a Play logs a second one, which closes nothing (§5). What the release brings back (the bed, the look) is logged as usual, with this entry as its cause |
| the **look set** gained a cell: the cells in `[:vibe-runtime :fx-on]` and `[:vibe-runtime :voices :flash :fx-on]` that are `:active?` (`state/domains.clj:132-137`), what the engine switched on and not the vibe's `:fx` list (04 §12.1). Only while a route takes `:fx` (P1) | `{:kind :fx-on :cell :chain (the cell's chain value now) :by :set\|:flash :cause seq}` |
| the look set lost a cell (a vibe change, FLASH let go, BLACKOUT, a hand toggle, `reconcile`) | `{:kind :fx-off :cell :cause seq}` |
| the session's show lost its intent or was paused (a show the clock chases excepted) | the session gets `:stop {:t :why :stop}` |
| the event is a `:transport/stop` whose `:reason` isn't `:blackout`: the toolbar's and title bar's Stop (`views/toolbar.clj:57`, `views/components/title_bar.clj:154`, `:163`), and the `{:type :stop-all}` and `{:type :blackout}` bindings (`events/handlers/triggers.clj:172-173`), during BLACKOUT too | the session gets `:stop {:t :why :stop}` |
| the session's show left the library | `:stop {:t :why :show-gone}` |

- `:cue` is the chain at `[:chains :cue-chains cell]` as the event left it: a reference, so it costs nothing. The pass handler deep-copies it (02 §7). `:target` is `(:target (targets/cue-fallback (:target cue) (get-in state [:grid :column-targets col]) (get-in state [:config :default-target])))` (`routing/targets.clj:133`): never nil, and `:all` when nothing sets one, so a show's own target can't take the clip elsewhere (S-1).
- `:cause` is the seq of the event's `:press` or `:vibe-change` entry, else of its `:release` (a solo flash let go starts what it stepped aside, `vibes/engine.clj:363-384`), else of its `:blackout` entry (BLACKOUT's release brings the look back). An entry with no such entry in its event (a hand toggle, `reconcile`) is its own cause. The pass handler gives a voice clip, and an FX item, its cause's beat. So a press, the clip it starts and the cells it switches on share one double (R-2, and PR-Q's group rule, `01-quantize.md` §7 "Groups", which 04 §7.8 extends to FX items).
- A VIBE key's press and release make no entry; the change they make does, as the `:vibe` pulse does (`:258`). A VIBE hold that locks the rotation (`:451-457`) records nothing: it changes no light.

**Examples:**

| Event (time) | Entries |
|---|---|
| `:vibe/press {:role :hit :input-time 100550}`, the pool picks [2 0] | `{:seq 1 :t 100550 :kind :press :role :hit :src :input :vibe v1}`, `{:seq 2 :t 100550 :kind :voice-start :voice :hit :role :hit :cell [2 0] :run r1 :mode :decay :vibe v1 :cue <Hit 2> :target :zone/a :cause 1}` |
| its release 60 ms later, a tap (`:quick-tap-ms` 150, `vibes/engine.clj:345`) | `{:seq 3 :t 100610 :kind :release :role :hit}`: the voice decays on |
| `:show-clock/cue-ended {:cell [2 0] :run r1}` handled at 101068 | `{:seq 4 :t 101068 :kind :voice-end :run r1}` |
| a VIBE tap at 101400 switches v1 to v2 | `{:seq 5 :kind :vibe-change :to v2 :from v1 :src :pad}`, `{:seq 6 :kind :voice-end :run r0}`, `{:seq 7 :kind :voice-start :voice :bed :role :vibe :cell [1 1] :run r2 :cause 5 …}` |
| a HIT press while a solo flash is held, `:decay` mode (`:328-329`) | only `{:kind :press :role :hit …}`: nothing played |
| BLACKOUT at 102300 | `{:seq 8 :kind :blackout :on? true}`, then the voices' `:voice-end`s (seq 9 for r2). The session goes on |
| any press during BLACKOUT | nothing: nothing changes (`:507`). A `:vibe/select` does change `:current` (`:566-572`) and logs a `:vibe-change`, which pulsed nothing live (`:256-258`) |
| BLACKOUT's release at 103300 | `{:seq 10 :kind :blackout :on? false}`, then v2's bed as a new run, `{:seq 11 :kind :voice-start :voice :bed :role :vibe :cell [1 1] :run r3 :cause 10 …}`, and, while a route takes `:fx`, the look's `:fx-on`s |
| a Stop during BLACKOUT | the session's `:stop`; the dark is cut there (§5) |
| the Stop at 104300 | the session's `:stop`, and no entry: neither Stop ends the bed (the editor's removes only the show's intent, `events/handlers/timeline.clj:435-438`; the transport's leaves every intent, `subs.clj:352-354`), so r3 is still open |

**Invariants:** the log only grows between pass writes, in seq order; `wrap-capture` writes only `[:recording]`; with no session (R1) the result is `identical?` to the handler's.

## 3. Stamping (clock side)

**Time bases.** `now-ms` is fractional ms since the clock's first tick, on `System/nanoTime` (`services/show_clock.clj:292-294`). Input times are `System/currentTimeMillis` (`input/events.clj:29`, `:43`, `:68`), and so is the pipeline's `:time` (`events/core.clj:125-128`). `tick!` reads the wall clock once and passes it to `step` as `(:wall-ms inputs)` (**NEW**). `engine-inputs` (`show_clock.clj:323`) and `vibe-step` (`:241`) read the wall clock too; they then share that one read. With `o = wall-ms − now-ms`, an entry at wall time t is at `m = t − o` on the clock's base. The two clocks run at the same rate; the wall clock's granularity (about 1 ms on macOS and Linux, coarser on some Windows machines) bounds the error.

**The rule.** Each tick, while a session is in `[:recording :session]`, the clock stamps every entry with a seq above its `:stamped-to`, before it detects this tick's boundaries:
1. `m = max(t − o, now-ms − 250)`: an entry is dated at most 250 ms back, as `zone-maps/press-beats` caps a learned key's press (`routing/zone_maps.clj:117-119`, `:135-144`).
2. The pass whose span holds m gives the beat: `beat = p + (m − m_p) × r`, from that pass's last anchor `[m_p p r]`, r its show's beats per ms (`playback/cue-bpm`, `timeline/playback.clj:22`, ÷ 60 000).
3. An m before the session's first pass gets no stamp (a press in the count-in). A `:voice-start` there is a voice open at the first pass's start (§4).
4. An m inside a pass already closed goes to the start of the pass it is seen in. At a loop's wrap that is the same place musically (the loop's end is its start), and the move is how late the event came: under one tick unless the app is overloaded.

A pass anchors at its start, then again whenever its rate changes (a tap, Link) and, for a show the clock chases (MTC, a CDJ), at every tick, since the source sets the position (`playback/apply-chase`, `apply-djlink-chase`, `timeline/playback.clj:136`, `:192`).

| Pass anchor `[m_p p r]` (r: 120 BPM = 0.002 beats/ms) | Entry m | Seen at now-ms | Beat |
|---|---|---|---|
| `[52300 8.0 0.002]` | 52550 | 52566.7 | 8.5 |
| same | 52560 | 52566.7 | 8.52 |
| same, the entry 400 ms old | 52166.7 (now − 400) | 52566.7 | dated at 52316.7 (now − 250): 8.0333 |
| pass 1 `[52300 8.0 0.002]`; pass 2 opened by a wrap at m 56300 (16 → 8, loop [8 16)) | 56295 | 56316.7 (pass 1 closed) | pass 2's start: 8.0 |
| `[52300 8.0 0.002]`, the BPM tapped to 128 at m 53000: anchor `[53000 9.4 0.0021333]` | 53500 | 53516.7 | 10.4667 |
| the session's count-in, no pass yet | 51900 | 51916.7 | none (a voice-start becomes an open voice) |
| `[52300 8.0 0.002]`, BLACKOUT on at m 54300 (beat 12.0): its restart kept the show's run, so the anchor stands | 55300 (the release) | 55316.7 | 14.0 |

**Invariants:** a stamp is a function of (t, the pass anchors, the offset), so two entries with the same t in the same pass get the same double; every stamp lies in its pass's span; stamps of one pass never decrease with t.

## 4. Passes (clock side)

The clock keeps `(:recording runtime)` (**NEW**, in `show-time/!runtime`, `animation/show_time.clj:71-80`, which only the clock thread writes):

```clojure
{:session rec-1 :key [:show s1]
 :passes {1 {:start 8.0 :start-ms 52300.0 :anchor [52300.0 8.0 0.002]
             :loop? false :offsets {r0 37.25}      ; open voices' own beats at the start
             :beat-offset 56.0                     ; global beats − show beats at the start (04 §12.3)
             :samples {}}}                         ; {slot [[beat value] …]} while a route takes a fader (04 §12.2)
 :current 1                                        ; the open pass, or nil
 :stamps {1 {:beat 8.5 :pass 1}, 2 {:beat 8.5 :pass 1}}
 :stamped-to 2}
```

**A pass opens:**

| Session | Opens when | Start beat |
|---|---|---|
| started from a stop (an intent with `:at-global-beat G`, 02 §7) | the show reaches the punch-in (the cursor, or the loop start with Punch on) | the punch-in |
| started while the show plays or was paused | at once | the show's beat at the Record event's t |
| on a show the clock chases | the chase plays it (an episode, not `:stopped?`, `show_time.clj:252-295`) | its beat then |
| after a boundary below | at once, unless the session stopped | the show's new beat |

At the opening tick, the clock fills in two things:
- each voice open then (the session's `:open`, or a `:voice-start` with no `:voice-end`) gets its run's own position, `(get-in runtime [:runs run :accumulated-beats])`, as its `:timeline/offset` in that pass (C-2);
- the pass gets `:beat-offset`, the global clock's beats less the show's (04 §12.3).

**Faders.** Each tick while a pass is open and a route takes `:fader-1` or `:fader-2`, the clock samples `(:faders inputs)` (`services/show_clock.clj:283-285`, passed into `step` with `:wall-ms`) for that slot, at this tick's show beat. It keeps a sample when the value moved by more than 1e-6, and the first and the last (at the pass's end). For slot 1 it samples 1.0 while the Master's cell isn't `:active?` (04 §12.2). That cell is `faders/master-at`'s (`vibes/faders.clj:111-118`), found when Record starts and again when `[:chains :effect-chains]` changes (`wrap-capture`). So the tick does one lookup, never a scan of the grid. Samples stay in the pass, never in app state.

**A pass closes** (the tick sees it; the end beat is on the show's old timeline):

| Cause | Seen as | End beat | `:ended` | Next pass |
|---|---|---|---|---|
| loop wrap | no new restart or seek id, and the show's position went down (`cue_timing.clj:183-187` wraps runs) | the loop's end | `:wrap` | opens at the loop's start, `:loop? true` |
| seek, Retrigger, Stop's `:restart` | the run's `:seek-id` or the restart request's id changed (`show_time.clj:177-181`, `:144`), unless the request's `:keep` holds the session's key | old position at this tick | `:jump` | opens at the new position |
| a CDJ or timecode jump | a chased position off by more than 20 % of the tick's expected advance, or 0.05 beats | same | `:jump` | same |
| the session's `:stop` (Record again, Stop, pause) | `[:recording :session :stop]` | `beat(t)` of the stop | `:stop` | none: the session ends |
| Punch with the loop off | the position reaches the brace's end | the brace's end | `:punch-out` | none until Stop |
| the chase stops playing it | the episode went, or `:stopped?` | the last position | `:paused` | opens when it plays again |

BLACKOUT closes no pass. Its restart keeps the session's run and the global clock (02 §4), so the position runs on in the dark, and a loop wraps there as it does in the light (02 §7.3). When one tick sees both the session's `:stop` and a restart (a Stop asks for one, during BLACKOUT too), the `:stop` row wins: the pass ends at `beat(t)` of the stop, and none opens.

**Order inside `show-time/step`** (`animation/show_time.clj:414-425`): requests, runs, the clocks, the pulses and the chase as now; then **NEW** `recording/clock-step`, given the runtime from before the step (the previous tick's positions) and the one after it. It stamps, then closes and opens passes, then adds its reports to `pending-reports`' (`:337`), so `due-reports` (`:362`) sends each at most every 250 ms (`report-interval-ms`, `:96`).

**Reports.** A closed pass is reported at once, and again while app state hasn't written it:

```clojure
{:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1
 :span [8.0 16.0] :loop? false :ended :stop :last? true
 :stamps {1 8.5, 2 8.5, 3 8.62, 4 9.536, 5 10.2, 6 10.2, 7 10.2, 8 12.0, 9 12.0, 10 14.0, 11 14.0}
 :offsets {r0 37.25} :beat-offset 56.0 :samples {} :stamped-to 11}
```

That is 02 §7.2's pass. §2's examples are its entries: the first seven, then BLACKOUT's `:blackout` and `:voice-end r2` (seq 8 and 9), and its release's `:blackout` and the bed's return (seq 10 and 11). The Stop at wall 104300 logs none and ends the pass at 16.0. On the clock's base the wall clock is 48 000 ms ahead there (o), so §3's first rows (m 52300 for wall 100300) are the same pass, and so is its BLACKOUT row: the restart kept the run, so one anchor serves the whole pass. The show's 8.0 sat on global beat 64.0, hence `:beat-offset` 56.0, which the kept global clock holds to the end.

`:last? true` when the session stopped with it. A stop with no pass open sends `{:event/type :recording/session-ended :session rec-1}` instead. Both are the same map at every tick, so `due-reports` can tell them apart (they carry no tick time, the rule `chase-reports` keeps, `show_time.clj:310-313`). The clock forgets a pass once `[:recording :written]` has `[session pass]`, and the whole runtime once the session is gone (a written `:last?` pass, `:session-ended`, New or Open).

Writing at once, rather than after a grace, matters for overdub: a loop's next pass replays the last one's items within a tick or two of the wrap (§3's rule 4 handles the stragglers).

**Published:** the snapshot (`show_time.clj:534-547`) gains `:recording`, the runtime map above plus `:count-in-at` (G) and `:state` (`:count-in`, `:recording`, `:waiting`), or nil. It is the same value from tick to tick until something changes, so publishing it allocates nothing. The editor's overlay draws from it (02 §4, views).

## 5. From a pass to items (the pass handler)

`recording/pass-takes` (**NEW**, pure) joins the log's entries for the pass (by seq) with the report's stamps:

| Entries | Items, on each armed track whose input has the role |
|---|---|
| `:voice-start` s and its `:voice-end` e in the pass | a voice clip: start = the stamp of s's `:cause`, end = e's stamp |
| `:voice-start` without an end in the pass | a voice clip cut at the pass's end; the voice stays open for the next pass with offset + (end − start) |
| a voice open at the pass's start | a voice clip from the start, `:timeline/offset` from `:offsets` |
| `:press` p and its `:release` | a press item from p's stamp, duration to the release (at least `min-clip-length`, `timeline/model.clj:195`), with `:recorded {:session :pass}` |
| `:press` held at the pass's end | cut there; the next pass gets `:press {:continued? true}` from its start, with that pass's `:recorded {:session :pass}` |
| `:vibe-change` | `{:type :press :role :vibe :timeline/duration 0.0625 :press {:to :from :src} :recorded {:session :pass}}`, at the change, never at the VIBE key's press (04 §11.1) |
| `:blackout :on? true` b and the first `:blackout :on? false` f after it, in the pass | `{:type :blackout :timeline/start (b's stamp) :timeline/duration (f's − b's) :recorded {:session :pass}}`. It has no role, so it is in no Quantize group (01 §7). Equal stamps give no item, and an `:on? false` with no dark open closes nothing |
| a dark still open at the pass's end (a wrap, a jump, a Stop in the dark) | cut there; the next pass, if any, gets one from its start |
| the session's `:dark?` at the pass's start (Record in the dark, or a dark carried on) | a `:blackout` item from the start to the first `:on? false` |
| a `:voice-start` whose cue has enabled `:zone-patterns`, or is a timeline (`cue-chains/timeline-cue?`) | no clip; the pass's notice counts it (S-1, 02 §8) |
| the session's `:open-look` at the pass's start, then `:fx-on` and `:fx-off` (P1, a route takes `:fx`) | `replay/fx-items` (04 §7.8) makes FX items. Its input is `[{:beat (the span's start) :on {cell chain} :vibe} {:beat (the entry's stamp) :on … :off … :by … :vibe} …]` and `{:span :beat-offset :session :pass}`. Each change names its vibe, since a pass can change vibes (02 §13) |
| the report's `:samples` (P2, a route takes a fader) | `replay/automation-items` (04 §7.8): `{slot points}` and `{:span :pass}` |

**Routing:** `:hit`, `:accent` and `:flash` items go to tracks whose input has that role; `:vibe` items and bed clips to tracks whose input has `:vibe`; `:blackout` items to tracks whose input has `:blackout`. FX items go to `:fx` tracks, and a slot's automation to `:fader-1` or `:fader-2` tracks. A press and the clip it started get the same role, start, track, session and pass, so Quantize moves them together (`01-quantize.md` §7). The groups need equal `[:recorded :session]` and `[:recorded :pass]`, so items of different passes never join. An FX item shares their start, session and pass, so 04 §7.8's extension of the groups moves it too. A track that got nothing from a pass gets no take (02 Q-R7). That includes a fader that didn't move: `automation-items` gives it nothing, so its earlier curve stays (04 §12.4).

After the write the session carries forward what is still open at the pass's end: voices, holds, the look set (`:open-look`) and the dark (`:dark?`). Then it drops the pass's entries.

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

## 7. Cost on the clock thread (R-7)

With no session, `clock-step` does one `get-in` of `[:recording :session]` and returns its inputs unchanged. That should allocate nothing (*unverified*): the scorecard's `:tick` metric (`test/laser_show/perf/scorecard_test.clj`, baseline 10 352 381 bytes per call in `scorecard.edn`) must stay within its band.

While a pass records, a tick with no new entry allocates only for a chased show's anchor, and for a fader sample when a recorded fader moved. A **NEW** `:tick-recording` metric measures a tick with a session open, one HIT voice playing, one armed track quieted and fader 1 recorded and moving. Its baseline is recorded in R1's clock step. Stamping runs once per new entry, not per tick. The render's `:pass` (02 §4) adds one set lookup per item for one show per tick.
