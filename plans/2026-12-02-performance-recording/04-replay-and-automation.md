# Replay and automation: a recorded show replays its presses, its look and its faders (PR-P)

**Status:** Ready (2026-12-03: §13 answered; P1 starts after R1, T1 and Q1)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/R1, performance-recording/T1, performance-recording/Q1 (P1.4 extends its group rule)   **Supersedes:** none   **Related findings:** zones probe v24 (the effects grid's point chain is in map order: `plans/2026-11-19-zones/probes/vibe_probes_test.clj:764-781`), zones S-11 (a press's count isn't its id: `plans/2026-11-19-zones/07-phase-z5-zone-patterns.md:554`)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/` or `plans/`. **NEW** marks what doesn't exist yet. Short names (`p1`, `f2`, `t-look`) stand for uuids. "00" is `00-overview.md` in this folder.

## Start here

**Tier 2: one question first.** *Must files, add-ons or bridges made before this change still work?* This plan assumes **yes for files made before it**: a show saved before plays exactly as before (R-6), pinned before any code changes (§7.11). It assumes that a show saved *with* replay items doesn't have to open in an older build (00 §7 question 1, "No"), so there is no file version. No add-on, driver or bridge API changes.

**What it does**, once R1 writes press items (00 C-2) and T1 says which items play:
1. **Presses replay as pulses.** While a show plays, its playing press items become a pulse view of its own, worked out from the show's beat in each tick on the clock thread. It has the same shape as `pulses/view`, so every tap reaction reads it unchanged. On the show's own frames it is joined with the live presses: its clips, its look, and the live effects grid applied to its frames. Everything else (grid cues, other shows, the Map cycle, the pads' bars, the watchdog, auto-advance) sees only live presses. Nothing writes app state.
2. **The look replays.** An **FX item** is a copy of one effect cell's point effects, timed from when the vibe switched that cell on to when it switched it off. A show plays its FX items on its own frames, after the zone stage and before the live effects grid. While a show plays, its own look and its recorded bed win over the live vibe's: the live FX set stays off its frames, and the live bed off the lasers. Otherwise the vibe's look, which stays on after a pass, would be applied twice or mixed in. Stopping the show gives the vibe back. A cell applies at most once to a frame. **Any operator input** (a HIT, ACCENT, FLASH or VIBE press, or a vibe pad or select, from a pad or an input) hands the look and the bed back to the live vibe until **Re-Enable Automation** ([Ableton 25.4](https://www.ableton.com/en/manual/automation-and-editing-envelopes/)), or until the show starts again. Auto-advance, release-all, the watchdog and BLACKOUT don't hand them back (Q-P1, answered 2026-12-03). Quantize moves an FX item with the press that switched it on (PR-Q's groups, extended in §7.8).
3. **Faders replay as automation items** (P2): a thinned curve per pass and per fader. In the show's own render, `[:macro slot]` reads the curve. Fader 1's curve also dims the show's frames *before* the live grid, so the live Master still dims after it, and S-3 holds by construction. Moving a fader hands its curve back until Re-Enable. Quantize never moves a curve.
4. **A recorded BLACKOUT** (PR-R's `:blackout` item) darkens its own show's frames while it plays, and nothing else (§7.5).

**Nothing in 00 fails.** §11 proposed these changes, all now in 00 §4 and §5: the press `:role :vibe` for a vibe change; `:cue` pulses taken from recorded clip starts; the final `:fx` shape; a third new type, `:automation`; S-3 rewritten as a rule about structure (today the Master isn't the last effect of the grid's chain: map order, probe v24); and what the capture path must record (§12).

**Next is** P1, after R1, T1 and Q1 (00 §6): §13 is answered (2026-12-03), Q-P1 with your change and the rest as recommended. P1's code needs only the shapes in §7.1 and fixture shows, so it could be built beside R1 if you want; D-3 puts it after.

**Read first:** §1, §7.1 (the item shapes), §7.9 (invariants), §11.

## 1. Current behaviour (file:line)

**1.1 Presses.** App state counts them in `[:playback :pulses]` as `{source {:id n :held? :src}}` (`state/domains.clj:93-94`):
- HIT, ACCENT and FLASH, each held until its release: `pulse-press`, `pulse-release` and `release-pulses` (`vibes/engine.clj:137-161`);
- a vibe change: `change-vibe` (`:249-258`), on a VIBE tap (`release-vibe` `:459-469`), a `:vibe/select` (`:566-572`) or an auto-advance (`:626-642`);
- a cue start: `grid/start-cue` (`events/handlers/grid.clj:53`) and a show's start (`events/handlers/shows.clj:186-187`);
- STEP: `:zone-step` (`events/handlers/zone_patterns.clj:110-116`).

Nothing pulses during blackout (`vibes/engine.clj:507`). Each tick, step's stage 4 stamps the presses on the pulse clock: `stamp-pulses` (`animation/show_time.clj:380-383`) calls `pulses/stamp` (`animation/pulses.clj:73-88`). No request moves that clock (`show_time.clj:122-138`). `pulse-view` (`:430-434`) calls `pulses/view` (`pulses.clj:109-126`), which gives `{source {:count :beats :ms :held? :since-release :recent}}`. In it, `:any` is HIT, ACCENT and FLASH together: the newest press's ages, the counts summed, the recent ages merged (`any-pulse` `:104-107`).

The tick makes one view (`services/show_clock.clj:297`), and these read it:
- every cue's timing context and the grid's (`render-cue` `:89-91`; `services/frame_service.clj:155-165`);
- Restart on (`pulses/rebase` `:136-154`, called from `animation/modulation.clj:219-224` and `animation/keyframes.clj:60-61`);
- Envelope, Step and Energy (`animation/modulator_evaluators.clj:197-210`);
- zone patterns, through `pattern-t` (`routing/zone_remap.clj:93-108`) in the zone stage, which reads `(or (:pulses timing-ctx) (:pulses global-ctx))` (`frame_service.clj:509-513`);
- the Map cycle (`show_clock.clj:247-267`);
- the watchdog, which reads `:held?` and `:ms` (`:235-245`; `vibes/watchdog.clj:46-66`);
- the snapshot's `:pulses` (`show_clock.clj:319`), for the pads' bars (`views/components/vibe_pads.clj:30-36`) and STEP's count (`views/components/pattern_pads.clj:185`).

Auto-advance reads app state's pulses (`vibes/rotation.clj:45-53`). Calibration never gets any (`test/laser_show/services/show_clock_test.clj:807-816`). Nothing reads a show's items as presses: an item of an unknown type renders nothing (`frame_service.clj:316`).

**1.2 The vibe's look.** A vibe names effect cells: the FX set `:fx` and the flash's `[:flash :fx]` (`vibes/library.clj:8-15`).
- Entering a vibe switches its FX set on (`enter-look` `vibes/engine.clj:224-231`, `take-fx` `:180-196`, `switch-on` `:90-100`). Leaving it switches off only what it switched on (`release-fx` `:169-178`, `leave-look` `:198-211`).
- FLASH switches the flash's cells on until its release (`press-flash` `:420-446`, `let-go-of-flash` `:386-392`).
- What the engine owns is `[:vibe-runtime :fx-on]` (the FX set's) and `[:vibe-runtime :voices :flash :fx-on]` (the held flash's) (`state/domains.clj:132-137`).
- A cell that is already on isn't taken. A cell that can send pictures to the crowd stays off unless the vibe allows it (`library/playable-fx` `vibes/library.clj:182-191`).
- A cell's `:active?` is live: it isn't undone and doesn't mark the show unsaved, but it is saved (`state/history.clj:31`).
- **The look stays on while a vibe is current**, after a pass too: Stop holds every intent and Play resumes them (`events/handlers/timing.clj:102-111`).

Tap reactions *are* effect cells whose modulators follow a press (`vibes/reactions.clj:1-7`), in an FX set or straight on the grid. Four of them are zone patterns (`:68-86`).

How the grid renders:
- Each tick, the grid's active cells become one point chain (`get-active-global-effects` `frame_service.clj:87-106`; `point-effects` `:75-85` leaves out the zone-stage effects) plus their zone patterns (`:108-119`).
- Per cue, `generate-frames-by-zone` (`:465-527`) renders the items, runs the zone stage (`:507-513`), then runs the point chain once per picture (`apply-global-effects-once` `:349-352`, `:515`), at the global clock with the cue's tempo (`:505-506`).
- The chain is in the grid map's order, not reading order (probe v24). So the Master can come before another cell's Intensity, whose amount goes to 3.0 (`animation/effects/intensity.clj:25-30`). Each Intensity clamps colours to 0..1 (`animation/types.clj:127-134`).

**1.3 Faders.** `tick!` reads the input store once (`show_clock.clj:283-285`). `faders/tick-inputs` (`vibes/faders.clj:41-53`) gives `:faders {slot v}` for the meters (snapshot `:320`; `views/components/slider_meters.clj:24-33`), and `:input-values` with each fader at `[:macro slot]`, shared by the Map cycle, every cue and the grid. A Fader modulator reads `[:macro slot]`, or its `:default` (`animation/modulator_evaluators.clj:257-266`). The Master is a cell, on, whose Intensity amount follows fader 1 (`master-cell` `faders.clj:68-74`; `follows?` `:100-104`, `master-at` `:111-118`, `master-only?` `:120-127`). The Morphs are FX-set cells that follow fader 2 (`:76-98`, `add-morph` `:139-152`). Nothing records a fader.

**1.4 Zone-map and pattern pads.** A pad's key becomes `:zone-map/press`, `:pattern-pads/press` or `:pattern-pads/step` (`events/handlers/triggers.clj:142-156`). `zone-maps/schedule` (`routing/zone_maps.clj:214-236`) lands the switch now or on a beat. The clock routes the whole tick by the map in use (`effective-map-id` `:90-104`, `show_clock.clj:302-304`), so one switch moves every cue's light.

**1.5 What a show plays.**
- A show is one run at `[:show id]` (`timeline/shows.clj:22-25`).
- A timeline's `:accumulated-beats` wraps into its loop (`animation/cue_timing.clj:183-193`). A paused run holds (`:157-161`), `seek` moves it (`:386-391`), and Stop or Retrigger resets it (`reset-cue-timing` `:281-295`). Timecode or a CDJ sets a chased show's beat (`timeline/playback.clj:114-129`).
- Each clip runs on its own clock (`clip-timing-ctx` `:41-60`), which keeps the cue context's `:pulses` and `:input-values`.
- Muted tracks' items are skipped (`frame_service.clj:476-478`). Every item counts towards the show's length (`content-end` `timeline/model.clj:484-487`).
- `render-cue` (`show_clock.clj:82-100`) builds each cue's context, and the contact sheet repeats that code (`test/laser_show/test_support/contact_sheet.clj:256-278`). `legacy-shows-test/the-contact-sheet-plays-a-cue-as-the-show-clock-does-test` (`test/laser_show/routing/legacy_shows_test.clj:321-330`) pins the two to the same output.

## 2. Root cause

- Pulses come from counters in app state that the engine increments. A recorded show's presses are document items, and nothing turns an item at a beat into a pulse.
- The look lives in the effects grid, which is live state and applies to every frame. A show has nowhere to keep the look. The live look also stays on after a pass, so a replayed look would meet it.
- A fader exists only as the store's value, put at `[:macro slot]` in one input map for the whole tick. A show has nowhere to keep a curve, and changing that map would move the live Master too (S-3).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `pulses/view`'s shape, `newer` and `any-pulse` (`animation/pulses.clj:93-126`) | a show's view has the same shape, so `rebase`, `envelope`, `step-value`, `energy` and `pattern-t` work unchanged; `join-views` uses `:any`'s rule |
| `render-cue`'s context (`show_clock.clj:88-92`), `render-context-with-inputs` (`frame_service.clj:134-165`) | a show's presses and fader values ride on the same keys (`:pulses`, `:input-values`, `:global-ctx`) |
| `apply-global-effects-once` (`frame_service.clj:349-352`) | applies a show's look once per picture |
| `get-active-global-effects`, `point-effects`, `zone-stage?` (`frame_service.clj:69-106`), `effects/zone-stage-effect?` (`animation/effects.clj:543-548`) | the live chain without the FX set; an FX item's copy holds point effects only |
| `chains/deep-copy-items` (`animation/chains.clj:280`) | fresh ids in an FX item's copy |
| `faders/follows?`, `master-at`, `master-only?` (`vibes/faders.clj:100-127`) | the Master test, made public, keeps the Master out of every copy |
| `[:vibe-runtime :fx-on]`, the flash's `:fx-on` (`state/domains.clj:132-137`) | what the vibe switched on: what is captured, and what a show keeps off its frames |
| `request-kinds`, `apply-requests`, `reset-runtime!` (`show_time.clj:109-150`, `:569-579`) | Re-Enable and an operator's input reach the clock as requests, each applied once per id and seeded when the clock starts |
| `status-paths`, `status-step`, `handle-show-clock-status` (`show_time.clj:82-89`, `show_clock.clj:184-211`, `events/handlers/timing.clj:311-317`) | the clock's overrides copied to app state, at most every 250 ms, for the button |
| `request` (`events/handlers/timing.clj:34-38`) | `:automation/re-enable` writes its request |
| `:timeline/offset` (00 C-2, PR-T) | a cut automation item reads its curve from that point |
| `update-effects` (`timeline/model.clj:612-620`) | an FX item's `:effects` can be edited as a clip's are |
| `contact-sheet/cue-sheet!` (`contact_sheet.clj:379`), `legacy-shows-test` (`legacy_shows_test.clj:253`, `:321`) | the before and after sheets; old shows pinned |
| `watch-writes` (`show_clock_test.clj:593-607`), `with-faders` (`:827-854`) | replay writes only the status; fader fixtures |
| the scorecard's `tick` (`test/laser_show/perf/scorecard_test.clj:160-191`) | the model for the NEW `:tick-show` metric |

## 4. Changes per namespace

- **`laser-show.timeline.replay` (NEW, pure; 00 C-6).** Every query a show's replay needs, so that neither show time nor the pulses know item types. Each function's contract is in §7.
  - `index [cue playing]`: the show's replay index (§7.2), or nil when there's nothing to replay. `playing` is the items that play (PR-T, §12).
  - `pulses-at [index beat {:keys [bpm wrapped? loop]}]`: the show's own view (§7.3).
  - `look? [index]`: does the show play its own look.
  - `look-at [index beat live-cells]`: `[{:offset :effects}]` (§7.5).
  - `look-ctx [timing-ctx offset]`: the clock the look runs on.
  - `automation-at [index beat]`: `{slot v}` (P2, §7.6).
  - `dark? [index beat]`: does a `:blackout` item play at beat (§7.5).
  - `look-effects [items]`: an FX item's copy of a cell's items, or nil.
  - `fx-items [changes pass]`, `automation-items [samples pass]`, `thin [samples epsilon]`: what PR-R calls when a pass ends (§7.8).
- **`laser-show.timeline.model`** (existing): PR-Q's NEW `with-partners` (01 §7 "Groups") also groups an FX item with the press that switched it on (§7.8). Its NEW `quantize-items` never moves an `:automation` item.
- **`laser-show.animation.pulses`** (existing): NEW `join-views [live show]` (§7.4), using `:any`'s rule (`:101-107`).
- **`laser-show.animation.cue-timing`** (existing): `update-cue-timing` (`:124`) sets `:wrapped? true` where it wraps (`:183-187`). `seek` (`:386`) and `reset-cue-timing` (`:281`) remove it.
- **`laser-show.animation.effects`** (existing): NEW public `point-effects [items]`, moved from `frame_service.clj:69-85` together with `zone-stage?`. The frame service calls it from here.
- **`laser-show.vibes.faders`** (existing): NEW public `master-effect? [effect]`: an Intensity whose `:amount` follows fader 1 (`follows?` `:100-104`). `master-at` and `master-only?` use it.
- **`laser-show.animation.show-time`** (existing):
  - `request-kinds` (`:109`) gains `:re-enable` and `:look-touch`, and `apply-request` (`:122`) gains their cases on `:automation` (§7.7).
  - `step` (`:385`) gains the NEW stage `index-replays`, after `chase`. It keeps `:replay {show-key {:cue :playing :owner :index}}`, rebuilding an index only when the show's cue map or its playing items change. A show that stops is dropped. A new run or chase episode at a show key clears that show's overrides.
  - P2 adds the stage `fader-overrides`, from `(:faders inputs)`.
  - `active-runs` (`:476`) puts `:replay {:index :overridden}` on a show's entry. With Q-R10 A, it also leaves out the live bed's run while a show plays a recorded bed (§11.9).
  - `initial-runtime` (`:54`) gains `:replay {}` and `:automation {:refs {} :overridden {}}`. `status-paths` (`:82`) gains `:automation [:playback :automation]`.
- **`laser-show.services.frame-service`** (existing):
  - NEW `cue-render [entry render-ctx bpm]` → `{:ctx :render-ctx}`: today's per-cue assembly (`show_clock.clj:88-92`), plus a show's replay (§7.5). While a show's `:blackout` item plays, it sets only `:dark? true`.
  - `render-context-with-inputs` (`:134`) gains `:fx-set` (the live FX set's cells), `:active-cells`, and `:without-fx-set` (a delay: the point chain without them).
  - `get-active-global-effects` (`:87`) gains an arity `[state except-cells]`.
  - `generate-frames-by-zone` (`:465`) returns `{}` for a `:dark?` render context before it renders an item. It runs `:show-look` after the zone stage (`:509-513`) and before the grid's chain (`:515`). Each look chain runs at `replay/look-ctx`, with the cue's `:defer-final-xy!`.
- **`laser-show.services.show-clock`** (existing):
  - `render-cue` (`:82`) calls `frame-service/cue-render`.
  - `status-step` (`:184-211`) adds `:automation` to the status.
  - P2: `tick!` (`:269`) passes `:faders` in step's inputs (`:290-291`), and the snapshot gains `:automation {slot v}` for the meters.
- **`laser-show.events.handlers.timing`** (existing): NEW `:automation/re-enable` uses `request` (`:34-38`, made public). `events/handlers.clj:62-64` routes the `"automation"` domain to it.
- **`laser-show.events.handlers.vibes`** (existing): in `handle` (`:221-230`), an operator's input writes a `:look-touch` request. That is a `:vibe/press` of HIT, ACCENT, FLASH or VIBE whose `:src` is `:pad` or `:input` (none counts as `:input`, as `vibes/engine.clj:504` reads it), outside BLACKOUT, and every `:vibe/select`. Releases, release-all, auto-advance (`:vibe/advance`), the watchdog's release and BLACKOUT's press write none.
- **`laser-show.state.domains`** (existing): updates the docs of `[:playback :requests]` (`:91-92`) and adds NEW `[:playback :automation]` to `:playback`.
- **Views:** `laser-show.views.tabs.perform` (existing, `:52-71`) gets a NEW button, **"Back to show"** (`:id "re-enable-automation"`, which dispatches `:automation/re-enable`). Its tooltip reads "Re-Enable Automation: the playing shows' recorded look, bed and fader curves take over from your live input again". It is lit while NEW `subs/automation-overridden?` is true, and disabled otherwise. In P2, `laser-show.views.components.slider-meters` (existing, `:17-33`) adds "· show 80 %" while a playing show automates the slot.
- **`laser-show.test-support.contact-sheet`** (`:256-278`): `render` calls `frame-service/cue-render`, so the sheet keeps playing a cue as the clock does.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:press` items (C-2) in `[:chains :shows id :items]` | document (`state/persistent.clj:87`) | PR-R's pass handler through `add-take` (C-3); PR-T's and PR-Q's ops | yes: one step per pass (R-3) |
| `:fx` items (**NEW** shape, §7.1) | document | PR-R's pass handler with `replay/fx-items`; PR-T's and PR-Q's ops; `:add-effect` and the other effect ops (`model.clj:674-682`) edit their `:effects` | yes |
| `:automation` items (**NEW** type) | document | PR-R's pass handler with `replay/automation-items`; PR-T's ops | yes |
| `:replay` in `show-time/!runtime` (**NEW**) | runtime atom (`show_time.clj:71-80`) | the show clock thread (`step`) | no |
| `:automation {:refs {slot v} :overridden {show-key #{…}}}` in the runtime (**NEW**) | runtime atom | the show clock thread (`step`) | no |
| `:wrapped?` on a run's timing (**NEW**) | runtime atom (`:runs`) | `update-cue-timing`, on the clock thread | no |
| `[:playback :requests :re-enable] {:id}` (**NEW**) | app state, session (`reset-session` resets `:playback`: `persistent.clj:315`) | `:automation/re-enable` | no |
| `[:playback :requests :look-touch] {:id}` (**NEW**) | app state, session | an operator's `:vibe/press` or `:vibe/select` (`events/handlers/vibes.clj:227`, `:229`) | no |
| `[:playback :automation] {show-id #{:look :slider-1 :slider-2}}` (**NEW**) | app state, session: a copy of the runtime's, for the button (`subs/automation-overridden?`, `fx/sub-val`) | `:show-clock/status` (`timing.clj:311-317`) | no |
| A pass's look changes and fader samples | PR-R's runtime buffer (C-5 item 3) | PR-R's capture path | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:automation/re-enable` | **NEW** | the "Back to show" button, `views/tabs/perform.clj` (beside `:52-71`) | yes: `:state` only (the request) |
| `:vibe/press`, `:vibe/select` | yes (`events/handlers/vibes.clj:227`, `:229`) | the trigger router (`events/handlers/triggers.clj:128-134`), the pads (`vibes.clj:77`), the vibe strip (`views/components/vibe_strip.clj:24`) | yes; an operator's press or select also writes the `:look-touch` request (P1.5) |
| `:show-clock/status` | yes (`show_clock.clj:211`, dispatched `:329`, handled `timing.clj:311-317`) | the show clock | yes; its value gains `:automation` |

There are no new effect keys. Replay is data on the clock thread, and recording is PR-R's.

This plan adds no `{:op …}`. An FX item's `:effects` are edited with the existing effect ops, labelled by `op-label` (`timeline/model.clj:830-833`); an op's label wins over an event's `:history/description` (`events/handlers/history.clj:434`). `:automation/re-enable` and the `:look-touch` request write only `[:playback]`, which isn't a document root (`state/history.clj:68-71`), so neither makes an undo step or marks the show unsaved.

## 7. The contract, data examples and invariants

### 7.1 The items (saved in the show)

```clojure
;; a press (PR-R writes it; PR-P replays it). :role is the pulse source it replays
{:id p7 :type :press :role :hit                  ; :hit :accent :flash, or :vibe: the vibe changed here
 :track-id t-hit :take-id k2
 :timeline/start 12.0 :timeline/duration 0.39   ; held this long; :vibe: the minimum, 0.0625
 :press {:src :input :vibe vibe-1}                ; or {:continued? true}, a hold carried over (§7.3); a :vibe change's is {:to :from :src}
 :recorded {:session rec-1 :pass 2}}              ; its pass: Quantize groups compare it (§7.8)

;; one effect cell of the vibe's look, from switch-on to switch-off (PR-P's shape, made by replay/fx-items)
{:id f2 :type :fx :name "Groove · Punch size"
 :effects [{:id e9 :effect-id :scale :enabled? true
            :params {:x-scale {:type :envelope :source :hit :min 1.0 :max 1.25 :release 0.5} :y-scale 1.0}}]
 ;; the cell's point effects as they were at switch-on, with fresh ids: never a Master, a zone pattern or a Map cycle
 :fx/cell [4 1]                 ; the effects-grid cell it copies: that cell applies at most once to a frame
 :fx/beat-offset 3.0            ; global beats − show beats in its pass, so its clock runs as the grid's did; none = 0.0
 :track-id t-look :take-id k2
 :timeline/start 4.0 :timeline/duration 28.0
 :recorded {:vibe vibe-1 :by :set :session rec-1 :pass 2}}  ; :by :set (the FX set) or :flash (the held flash); :vibe is its change's

;; one fader's moves in one pass (PR-P's, made by replay/automation-items)
{:id a3 :type :automation :name "Intensity"
 :slot :slider-1                                     ; :slider-1 Intensity, :slider-2 Morph
 :points [[0.0 1.0] [3.5 0.42] [4.0 0.4] [12.0 1.0]] ; [own beat, value]: own beats from 0, ascending; values 0..1
 :track-id t-faders :take-id k2
 :timeline/start 0.0 :timeline/duration 16.0
 :timeline/offset 0.0                                ; C-2: a cut item reads its curve from here
 :recorded {:pass 2}}

;; BLACKOUT's dark in a pass (PR-R's type and routing; PR-P replays it, §7.5): a span, cut like a clip
{:id b1 :type :blackout :timeline/start 5.0 :timeline/duration 1.0   ; from BLACKOUT on to its release
 :recorded {:session rec-1 :pass 2}}
```

The only keys an item needs are `:type` and the timing `normalize-item` already gives it (`model.clj:374-390`). An `:fx` or `:automation` item makes no light of its own and renders nothing as an item (`frame_service.clj:316`). Both change the light of the show they are in. A `:blackout` item makes none either: it takes its show's light away while it plays (§7.5). In this model a vibe change is a `:press` item with `:role :vibe`. A `:cue` press is not an item: it is a recorded voice clip's start (§7.3).

### 7.2 The replay index (runtime, rebuilt when the show changes)

```clojure
{:presses {:hit {:starts [1.0 3.0] :ends [1.25 3.5]}  ; per source, by start (double arrays in the code)
           :flash {:starts [2.0] :ends [4.0]} :vibe {:starts [8.0] :ends [8.0625]}
           :cue {:starts [1.0 3.0] :ends [1.0 3.0]}}   ; recorded voice clips' starts
 :holds {:flash {:starts [8.0] :ends [9.0]}}           ; continued holds whose press doesn't play (§7.3)
 :looks [{:start 0.0 :end 8.0 :cell [0 1] :offset 3.0 :effects [...]} ...]  ; by start, then show order
 :automation {:slider-1 [{:start 0.0 :end 16.0 :offset 0.0 :points [...]}]} ; P2
 :blackouts [[5.0 6.0]]                                ; playing :blackout items' windows, by start (§7.5)
 :look? true :bed? true :slots #{:slider-1}}           ; :bed?: a recorded bed clip plays (§11.9, Q-R10 A)
```

### 7.3 A show's presses at a beat (`pulses-at`)

Fixture show S, 120 BPM, no loop: `p1` HIT `[1.0, +0.25)`, `p2` HIT `[3.0, +0.5)`, `p3` FLASH `[2.0, +2.0)`, `c0` the show's first vibe at 0.0 (`:press {:from nil}`), `c1` a vibe change from it at 8.0, and an `m1` HIT at 2.5 on a muted track. There are recorded clips `v1` at 1.0 and `v2` at 3.0, `v3` at 3.5 with `:timeline/offset 0.5` (the second half of a split), and a hand-made clip `h1` at 0.0.

| beat | `:hit` | `:flash` | `:cue` | `:vibe` |
|---|---|---|---|---|
| 0.5 | — | — | — | — |
| 1.1 | `{:count 1 :beats 0.1 :ms 50.0 :held? true :since-release nil :recent [0.1]}` | — | `{:count 1 :beats 0.1 :held? false :since-release nil}` | — |
| 2.5 | `{:count 1 :beats 1.5 :held? false :since-release 1.25}` (m1 is muted) | `{:count 1 :beats 0.5 :held? true}` | `{:count 1 :beats 1.5}` | — |
| 3.2 | `{:count 2 :beats 0.2 :held? true :recent [0.2 2.2]}` | `{:count 1 :beats 1.2 :held? true}` | `{:count 2 :beats 0.2}` (v3 isn't a start) | — |
| 4.5 | `{:count 2 :beats 1.5 :held? false :since-release 1.0 :recent [1.5 3.5]}` | `{:count 1 :beats 2.5 :held? false :since-release 0.5}` | `{:count 2 :beats 1.5}` | — |
| 9.0 | `{:count 2 :beats 6.0 …}` | `{… :beats 7.0}` | `{… :beats 6.0}` | `{:count 1 :beats 1.0 :held? false :since-release nil}` |

At 3.2, `:any` is `{:count 3 :beats 0.2 :held? true :recent [0.2 1.2 2.2]}`.

The rules:
- A press counts from its start (start ≤ beat + 1e-9).
- `:count` is the newest press's place among its source's playing presses, in start order, from 1. So a seek to a beat gives what playing to it gives.
- `:ms` is beats × 60000 ÷ the show's tempo (`playback/cue-bpm` `timeline/playback.clj:22-26`).
- `:held?` and `:since-release` come from `:timeline/duration` for HIT, ACCENT and FLASH. They are `false` and nil for `:vibe` and `:cue`, as live (`pulses.clj:51-61`).
- `:recent` holds the ages of the newest 16 presses.
- A source with no press yet has no entry, as in `view` (`:120-121`).
- **The show's first vibe** (`:role :vibe` with `:press {:from nil}`, `c0`) gives no `:vibe` pulse, as live: `change-vibe` pulses only a change, and making the first vibe current isn't one (`vibes/engine.clj:249-258`).
- **A continued hold** (`:press {:continued? true}`: PR-R's hold carried over from the pass before, written at the new pass's start) isn't a press. It adds no `:count` and no `:recent` age. It continues the same role's press item on the same track and lane (the same `:take-id`, or neither has one) that ends where it starts. Once the run has wrapped, a continued hold at the loop's start continues one that ends at the loop's end. Continued items are followed back to the press that began the hold.
  - When that press plays, its hold lasts to the continued item's end, and its ages count from its own start.
  - When it doesn't, the continued item is a hold from its own start (`:holds` in the index). Its ages count from there, and `:count` and `:recent` are what the source's other presses give (`:count 0` if none).

In another show, FLASH `p8` `[6.0, +2.0)` is cut at its pass's end, 8.0. The next pass's `c8` `[8.0, +1.0)` continues it on the same track and lane, after a FLASH `p0` at 2.0:

| beat | what plays | `:flash` |
|---|---|---|
| 8.5 | p0, p8 and c8 | `{:count 2 :beats 2.5 :held? true :since-release nil :recent [2.5 6.5]}`: p8's hold lasts to 9.0 |
| 9.5 | p0, p8 and c8 | `{:count 2 :beats 3.5 :held? false :since-release 0.5 :recent [3.5 7.5]}` |
| 8.5 | p0 and c8 (p8's take isn't on the main lane) | `{:count 1 :beats 0.5 :held? true :since-release nil :recent [6.5]}`: a hold from 8.0; the count and `:recent` are p0's |

**Loops.** For a show with loop `[0, 4)` and HIT at 1.0 and 3.75 (each 0.25 long):

| beat | `:wrapped?` | `:hit` |
|---|---|---|
| 3.9 | false | `{:count 2 :beats 0.15 :held? true :recent [0.15 2.9]}` |
| 0.5 | false (the first time round, or after a seek) | — |
| 0.5 | true | `{:count 2 :beats 0.75 :held? false :since-release 0.5 :recent [0.75 3.5]}` |
| 1.5 | true | `{:count 1 :beats 0.5 :held? false :since-release 0.25 :recent [0.5 1.75]}` |

Once the run has wrapped, the loop's presses after the beat count as one loop length older. So a decay that crossed the seam live crosses it again, and the first time round shows no phantom press. A press counts in at most two cycles: this one, and the one before when the run has wrapped. A paused show's beat stands still, so its presses' ages stand still, as its clips do. Live presses go on ageing. A chased show never wraps. Each show has its own view.

### 7.4 Joining a show's presses with the live ones (`join-views`, on the show's frames only)

| live | show | joined |
|---|---|---|
| `:hit {:count 40 :beats 2.0 :ms 1000.0 :held? false :since-release 1.9 :recent [2.0 2.5]}` | `:hit {:count 2 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.2]}` | `:hit {:count 42 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.0 2.2 2.5]}` |
| `:vibe {:count 1 :beats 9.0 …}` | none | the live one, as it is |
| none | `:cue {:count 2 :beats 0.2 …}` | the show's |
| any | nil or `{}` | `live` itself (`identical?`) |

The newer press's ages win, the counts add, and the recent ages merge, keeping the newest 16. `:any` is made again from the joined HIT, ACCENT and FLASH. Because counts add, a Step on a show's frames moves on at every press, live or recorded. Its first position therefore depends on the session's earlier presses, as it did live.

### 7.5 The look on a show's frames

The fixture's FX items:
- `f1`: cell `[0 1]`, `[0, 8)`, Scale (`:by :set`);
- `f2`: `[1 1]`, `[8, 16)`, Hue;
- `f3`: `[2 1]`, `[4, 5)`, Strobe (`:by :flash`);
- `f4`: `[1 1]`, `[10, 12)`, Hue′, from another take, offset 7.0.

f1 to f3 have offset 3.0. Live, these cells are on: the Master `[0 3]`; the vibe's FX set `[0 1]` and `[5 5]`; and a Rainbow at `[6 0]`, switched on by hand.

| beat | live flash | look chains (`:show-look`) | grid chain on the show's frames |
|---|---|---|---|
| 2.0 | none | `[{:offset 3.0 :effects [Scale]}]` | Master, Rainbow (the FX set `[0 1]` `[5 5]` is left out) |
| 4.5 | none | `[{:offset 3.0 :effects [Scale Strobe]}]` | Master, Rainbow |
| 4.5 | FLASH held, its `:fx-on` is `[[2 1]]` | `[{:offset 3.0 :effects [Scale]}]`: f3's cell applies live | Master, Rainbow, Strobe |
| 11.0 | none | `[{:offset 7.0 :effects [Hue′]}]`: one cell once, the later start | Master, Rainbow |
| 11.0 | none, and S's look is handed back (§7.7) | nil | everything live, as today |
| 16.0 | none | nil (the look ended with the pass) | Master, Rainbow |

The rules:
- A show **plays its look** while `look?` is true (at least one FX item plays) and its look isn't overridden. Then the live FX set (`[:vibe-runtime :fx-on]`) stays off its frames, for its whole length.
- The held flash's cells, cells switched on by hand, and the Master reach every frame.
- An FX item is left out while its cell applies live on that frame. Of two FX items for one cell, the one that starts later wins.
- A show with no FX item gets the whole live grid, as today.
- The look runs after the zone stage, as the FX set's point effects did. It runs on the show's beats plus the item's `:fx/beat-offset` (`look-ctx`), with the show's input values and its joined presses.

What `cue-render` gives a show with a replay:

```clojure
;; entry: {:cell [:show s1] :run r :cue-chain show :cue-timing {:accumulated-beats 11.0 :wrapped? true …}
;;         :replay {:index idx :overridden #{}}}
{:ctx        (assoc timing-ctx :input-values iv' :pulses joined)        ; iv': the show's fader values (P2)
 :render-ctx (assoc render-ctx :global-ctx (assoc global-ctx :pulses joined)
                               :global-effects @(:without-fx-set render-ctx)  ; while it plays its look
                               :show-look [{:offset 7.0 :effects [Hue′]}])}
;; an entry without :replay: exactly today's ctx and render-ctx (show_clock.clj:88-92)
;; a :blackout item playing at the beat: {:ctx timing-ctx :render-ctx (assoc render-ctx :dark? true)}, nothing else
```

**A recorded BLACKOUT** (PR-R's `:blackout` item) only takes light away, and only from its own show. While one plays at the show's window beat (it is in `playing-items`: not muted, on the main lane or an auditioned lane; `dark?` searches the index's `:blackouts`), `cue-render` sets `:dark? true` and skips the rest. `generate-frames-by-zone` then returns `{}` before it renders an item, so the show's clips, track effects, zone stage, look and the grid's effects on its frames all draw nothing. Every other cue and show renders with its own context, so nothing else goes dark, and the live output stays lit (as Q-P2 A keeps a show's presses on its own frames). Nothing pulses for it, and it is no operator input (§7.7). Here F has `b1` `[5.0, +1.0)`, with a grid cue g playing beside it:

| beat | F's `:zone-frames` | g's | F's own view |
|---|---|---|---|
| 4.9 | as without `b1` | as without `b1` | §7.3's |
| 5.5 | `{}` | as without `b1` | unchanged: no pulse |
| 6.0 | as without `b1` (the window is `[5.0, 6.0)`) | as without `b1` | §7.3's |
| 5.5, `b1`'s track muted | as without `b1` | as without `b1` | unchanged |

### 7.6 Faders (P2)

Automation items in the fixture:
- `a1`: `:slider-1`, `[0, 16)`, offset 0, points `[[0 1.0] [4 0.5] [8 0.5] [12 1.0]]`;
- `a2`: `:slider-2`, `[4, 12)`, offset 2, points `[[0 0.0] [4 1.0]]`;
- `a3`: `:slider-1`, `[6, 8)`, points `[[0 0.2]]`: a later take, overdubbed.

| beat | `:slider-1` | `:slider-2` |
|---|---|---|
| 0.0 | 1.0 | — |
| 2.0 | 0.75 | — |
| 5.0 | 0.5 | 0.75 (own beat 5 − 4 + 2 = 3) |
| 6.5 | 0.2 (a3 starts later) | 1.0 (own 4.5, after its last point) |
| 14.0 | 1.0 (after a1's last point) | — (outside a2) |
| 16.0 | — | — |

A value is interpolated in a straight line at the item's own beat. Before the first point it is the first value, and after the last point the last. A slot that no playing item covers follows the live fader.

In the show's render, the curve becomes `[:macro slot]` in its input values, and fader 1's value also dims its frames:

| live fader 1 | the show's values | its `[:macro :slider-1]` | its dimmer (last in its look) | live Master | a lit point ends at |
|---|---|---|---|---|---|
| 0.8 | `{:slider-1 0.5}` | 0.5 | Intensity 0.5 | 0.8 | 0.4 |
| 0.8 | none | 0.8 | none | 0.8 | 0.8 |
| 0.3 | `{:slider-1 1.0}`, and an FX item's Intensity at 3.0 | 1.0 | 1.0 | 0.3 | at most 0.3 (S-3) |
| 0.8, slot 1 overridden | `{:slider-1 0.5}` (ignored) | 0.8 | none | 0.8 | 0.8 |

The dimmer is `{:effect-id :intensity :params {:amount v}}`, with v clamped to 0..1. It never brightens.

`thin` keeps the first and last samples, plus every sample that a straight line between kept samples misses by more than ε (Ramer–Douglas–Peucker, ε = 0.004, about half a 7-bit MIDI step; Ableton's Simplify Envelope does the same job, 25.5.4):

| samples | points |
|---|---|
| `[[0 0.5] [1 0.5] [2 0.5]]` | `[[0 0.5] [2 0.5]]` |
| `[[0 0.0] [1 0.25] [2 0.5] [3 0.75] [4 1.0]]` | `[[0 0.0] [4 1.0]]` |
| `[[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]]` | all four (the jump) |
| `[[0 0.5] [1 0.502] [2 0.5]]` | `[[0 0.5] [2 0.5]]` (within ε) |
| `[[0 0.3]]` | `[[0 0.3]]` |

### 7.7 Overrides (Ableton 25.4: "moving a control overrides its automation until Re-Enable")

An override hands a playing show's look and bed, or one fader's curve, back to the live vibe and faders (Q-P1, answered 2026-12-03).

| What happens | That show's overrides after it |
|---|---|
| a playing show S automates `:slider-1` (anywhere in it), and the fader moves more than 0.02 from where it was when S began, or since the last Re-Enable (P2) | `#{:slider-1}` |
| a pass records `:slider-1` on S (P2) | slot 1 is never overridden while the pass runs; when it ends, slot 1 is cleared |
| an operator input while S plays its look or bed: a HIT, ACCENT, FLASH or VIBE press, or a vibe pad or select, from a pad or an input (`:src` `:pad` or `:input`) | `#{:look}`: its look and its bed go back to the live vibe |
| an operator input while a pass records S's look or bed (a route takes `:fx` or `:vibe`; PR-R's `pass-quiet` gives `:fx?` or `:bed?` for S) | unchanged: a pass doesn't override the layer it records |
| that pass ends | `:look` cleared, as a recorded fader slot is, so playing the take back shows the look you recorded |
| auto-advance, release-all, the watchdog, BLACKOUT or its release, a press the engine ignores during BLACKOUT, or a recorded `:blackout` item | unchanged: BLACKOUT's release brings back what was there |
| Re-Enable Automation (the "Back to show" button) | `#{}` for every show |
| S starts again: a new run, or a new chase episode (Ableton: "relaunching a clip") | `#{}` |
| S stops | its entry is dropped. With nothing playing over them, the live vibe's look and bed are back: stopping the show gives the vibe back |
| New or Open | `[:playback]` is reset (`persistent.clj:315`), so no show plays and every entry is dropped |

A pass that records only voices hands the show's look back at its first press, as any input does. Back to show, or starting the show again, gives the take its recorded look.

### 7.8 What PR-R calls when a pass ends

```clojure
(replay/fx-items
 [{:beat 0.0 :on {[0 1] {:name "Punch size" :items [...]}} :vibe vibe-1 :vibe-name "Groove"}  ; on when the pass began
  {:beat 4.2 :on {[2 1] {:name "Strobe" :items [...]}} :by :flash :vibe vibe-1 :vibe-name "Groove"}
  {:beat 5.1 :off #{[2 1]} :vibe vibe-1 :vibe-name "Groove"}
  {:beat 8.0 :off #{[0 1]} :on {[1 1] {:name "Hue" :items [...]}} :vibe vibe-2 :vibe-name "Storm"}]  ; a vibe change
 {:span [0.0 16.0] :beat-offset 3.0 :session rec-1 :pass 2})
;; => [{:type :fx :name "Groove · Punch size" :fx/cell [0 1] :fx/beat-offset 3.0 :effects (look-effects …)
;;      :timeline/start 0.0 :timeline/duration 8.0 :recorded {:vibe vibe-1 :by :set :session rec-1 :pass 2}}
;;     {:name "Groove · Strobe" … :fx/cell [2 1] :timeline/start 4.2 :timeline/duration 0.9 :recorded {… :by :flash}}
;;     {:name "Storm · Hue" … :fx/cell [1 1] :timeline/start 8.0 :timeline/duration 8.0   ; closed at the pass's end
;;      :recorded {:vibe vibe-2 :by :set :session rec-1 :pass 2}}]
;; each item takes the :vibe and :vibe-name of the change that switched it on (a pass can change vibes); :by defaults to :set
;; ids fresh; add-take sets :track-id and :take-id (C-3); a cell whose look-effects is nil makes no item

(replay/automation-items {:slider-1 [[0.0 1.0] [0.0167 0.98] … [16.0 0.6]] :slider-2 [[0.0 0.5] [16.0 0.5]]}
                         {:span [0.0 16.0] :pass 2})
;; => [{:type :automation :name "Intensity" :slot :slider-1 :points (thin …) :timeline/start 0.0
;;      :timeline/duration 16.0 :recorded {:pass 2}}]   ; :slider-2 never moved: no item, no take
```

**Quantize groups for FX items.** This extends PR-Q's `with-partners` (01 §7 "Groups"). For grouping, an FX item's role is `:flash` when its `[:recorded :by]` is `:flash`, and `:vibe` when it is `:set`. It shares a group with a press of that role whose `:timeline/start` is the same double (`==`), on any track, only when their `[:recorded :session]` and `[:recorded :pass]` are equal. Press items carry `:recorded {:session :pass}` (PR-R §0). Take ids differ per track, so comparing them could join a press and an FX item from different passes (PR-T §13). Both must still be on the main lane or both on take lanes, so that a copy on another lane doesn't move (01 §7, invariant 8). Quantize keeps lengths, so a flash's FX item keeps both edges with its FLASH press. `:automation` items have no group, and Quantize never moves them, even when selected (Ableton quantizes notes, not envelopes).

Fixture, main lane, grid 0.25, all from pass 2 of session `rec-1` unless named:
- on `t-flash`, the FLASH press `p3` `[4.2, +0.9)` and its flash cue's clip `v9`;
- on `t-look`, the FX item `f3` `[4.2, +0.9)` `:by :flash`, `f4` `[8.1, +7.9)` `:by :set`, and the old look's `f1` `[0.0, +8.1)`;
- a vibe change `c1` at 8.1;
- `f7` `[4.2, +0.5)` `:by :flash`, comped in from pass 3;
- `a1` on `t-faders`.

| given ids | also moved | why |
|---|---|---|
| `#{:p3}` | `:v9` (PR-Q's rule) and `:f3` | the press, its clip and the flash's FX item all start at 4.2, in pass 2. `:f3`'s original on its take lane stays: a copy on another lane |
| `#{:f3}` | `:p3`, `:v9` | the same group, from the FX item's side |
| `#{:f7}` | none | the FLASH press at 4.2, `:p3`, is from pass 2, and `:f7` is from pass 3: different passes don't group |
| `#{:c1}` | `:f4` | the vibe change and the cell it switched on. `:f1` started at 0.0, so it isn't in the group: with Start only it keeps its end at 8.1 and overlaps `:f4` (another cell) by 0.1 beat. With End on, both edges land on 8.0 |
| `#{:f3}`, after `:p3` was moved by hand to 4.25 | none | no press starts at 4.2 any more |
| `#{:a1}` | none, and `:a1` stays where it is | automation is never quantized |

### 7.9 Invariants (each is a test in §8)

1. **R-6.** A show with no press, `:fx`, `:automation` or `:blackout` item and no recorded clip renders byte for byte as before: `index` is nil, and `cue-render` gives today's context.
2. Replay writes no app state. Ticks with a show replaying write only the status paths.
3. A show's own view at a beat depends only on the show, the beat, its tempo and `:wrapped?`.
4. A show's presses reach only its own frames. Grid cues, other shows, the Map cycle, the snapshot's `:pulses`, the watchdog and auto-advance see the live view, as today.
5. Only items that play replay (PR-T): a muted track's and an unauditioned take lane's don't.
6. A recorded clip with no offset pulses `:cue` at its start. A cut clip and a hand-made clip never do.
7. A cell's chain applies at most once to a frame, either live or from a show's look.
8. A show that plays its look gets nothing from the live FX set. The held flash's cells, cells switched on by hand, and the Master still reach it.
9. No FX item holds a Master effect, a zone pattern or a Map cycle. Point effects can't send light to a new place ("a point effect never does", `vibes/library.clj:176-177`), so S-1 holds.
10. **S-3.** Everything a show replays runs before the grid's point chain. With only the Master live at m, no colour channel of a show's frame is above m.
11. Nothing writes the live `[:macro slot]`. A show's fader values reach only its own content and look.
12. Neither replay nor recording writes the effects grid: `:active?` changes only as live presses change it.
13. An index is rebuilt only when the show's cue map or its playing items change.
14. `thin` keeps the first and last samples, and no sample is more than ε from the thinned curve.
15. A slot or a look that a pass records is never overridden, and its pass's end clears its override. Moving a fader hands its curve back. An operator input (§7.7) outside such a pass hands the look and the bed back. Auto-advance, release-all, the watchdog and BLACKOUT never do. Re-Enable or a new run re-enables.
16. A `:blackout` item only takes light away. While one plays at its show's beat, that show's frames are `{}`. Every other cue's and show's frames are what they would be without it, and nothing pulses for it.

### 7.10 Cost on the show clock thread, 60 Hz (R-7)

These figures come from probe `plans/2026-12-02-performance-recording/probes/pr-p_tick_cost.clj`, counted as the scorecard counts (bytes per call, escape analysis off). It ran on an Apple M1 with 8 cores, JDK 25, with the load average at 3.5 from other planners' JVMs, so its times are noisy. The press view is a **prototype**, so its numbers are *unverified* for the built code until the `:tick-show` metric measures it.

| Work, per playing show with replay items | Bytes per call | Time | Note |
|---|---|---|---|
| the show's view: 5 sources, 172 presses | 4,994 | 2.3 µs | prototype |
| joining it with a live view | 15,586 | 18.3 µs | prototype; the merge sorts lazily |
| together, once a tick | 20,554 | 24.8 µs | +0.2 % of the scorecard's `:tick` (10,352,381 bytes, `scorecard.edn:13`); about 0.15 % of the 16.7 ms tick |
| the look and the grid as one 4-effect chain on 1,000 points | 1,975,058 | 290 µs | what one pass costs today |
| the look then the grid, 2 + 2 effects in two passes | 1,981,938 | 321 µs | +6,880 bytes (+0.35 %): running the look as its own pass costs almost nothing beyond its effects |
| `automation-at`, 256 points | 98 | 0.3 µs | P2 |
| `dark?`, a search of the show's blackout windows | not measured | — | *unverified*, but it is one search a tick, and a dark show then skips its whole render |
| building an index from 172 presses | 113,802 | 38 µs | only when the show changes, not per tick |

A show that plays its look runs the look's effects in place of the live FX set's, so the cost moves rather than grows. P1.6 adds the scorecard metric `:tick-show`: one 1,000-point show with 64 presses and a 2-effect look, plus both faders automated in P2. Its baseline goes in the commit that adds it. `:tick` must not move by more than 15 % (no show plays in it).

### 7.11 The frozen contract

1. **The contract doc** is NEW `docs/RECORDED_SHOWS.md`. T1 writes it with every C-1 and C-2 shape, and the code cites it. P1.1 checks §7.1's `:fx` and `:automation` shapes against it rather than creating it. Any difference is settled before P1 builds on either.
2. **Pins committed before the change**, green on the old code:
   - T1's pin, which this plan reuses: `test-resources/recorded-shows/recorded-show.edn` holds every C-1 and C-2 key, press, `:fx` and `:automation` items included, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. T1 commits it first, and PR-R reuses it too.
   - `legacy-shows-test/old-shows-route-as-before-test`, which exists (golden `test/laser_show/routing/legacy_shows/golden.edn`), stays green and unchanged.

   F, `test-resources/recorded-shows/replay-show.edn` (the fixture show above), is P1's own file, for the replay tests only. P1.2 then records NEW `test-resources/recorded-shows/replay-golden.edn` once: the view, the look's cells and the fader values at 0, ¼ … 16 beats. `replay-test/replay-golden-test` holds it.
3. **Version:** none (00 §7 question 1, "No"). If you answer "Yes", a show with replay items needs a file version that older builds refuse.

## 8. Tests (named test vars and fixtures)

Fixture F is `test-resources/recorded-shows/replay-show.edn`, read by path: the show of §7.3, §7.5 and §7.6, with a HIT track, a FLASH track, a Look track, a Faders track, a bed clip, the `:blackout` item `b1` and a 4-beat loop that is off. The clock tests use show_clock_test's `init!` and `ticks!` (`:65-90`), with F at `[:chains :shows s1]` and the intent `[:show s1]`. Fader tests use `with-faders` (`:827-854`). Tests that edit the loop, muting or `b1` (which darkens F over `[5.0, 6.0)`) do it on F with `assoc-in`.

**P1**
- `laser-show.state.persistent-test/recorded-show-round-trips-test`: T1's pin on `recorded-show.edn` (§7.11), reused. It stays green, and P1.1 checks that its `:fx` and `:automation` items match §7.1.
- `laser-show.timeline.replay-test` (NEW):
  - `old-show-has-no-index-test`
  - `pulses-at-a-beat-test` (§7.3's first table)
  - `continued-holds-and-first-vibe-test` (§7.3's rules and its continued-hold table: no count and no `:recent` for a continued hold, ages from the press it continues or from its own start, and no `:vibe` pulse for `:from nil`)
  - `seek-gives-what-playing-gives-test`
  - `loop-seam-test` (§7.3's second table)
  - `only-playing-items-replay-test` (a muted track, a take lane, an auditioned lane; a muted track's `:blackout` item darkens nothing)
  - `cue-pulses-come-from-recorded-starts-test`
  - `look-at-a-beat-test` (§7.5)
  - `look-effects-leave-out-the-master-and-the-zone-stage-test`
  - `fx-items-from-look-changes-test` (§7.8)
  - `replay-golden-test`
- `laser-show.timeline.model-test/an-fx-item-moves-with-its-press-test`: §7.8's groups table, on Q1's `with-partners`, the different-pass row included.
- `laser-show.animation.pulses-test/join-views-test` (§7.4).
- `laser-show.animation.cue-timing-test/a-wrap-marks-the-run-test` and `seek-and-restart-forget-the-wrap-test`.
- `laser-show.animation.show-time-test/an-index-is-built-once-per-show-version-test` and `a-new-run-clears-its-overrides-test`.
- `laser-show.services.frame-service-test/show-look-runs-between-the-zone-stage-and-the-grid-test`: with a Swap zone pattern, a look and a grid Scale, it checks their order.
- `laser-show.services.show-clock-test`:
  - `show-presses-reach-only-the-show-test`: a grid cue beside F, both with a HIT punch.
  - `a-grid-reaction-follows-show-presses-on-the-show-only-test`
  - `live-press-still-reaches-a-show-test`
  - `snapshot-pulses-stay-live-test`: the pads and the watchdog.
  - `show-look-keeps-the-fx-set-off-its-frames-test`
  - `held-flash-reaches-a-show-that-plays-its-look-test`
  - `a-cell-applies-once-to-a-frame-test`
  - `live-master-caps-a-replayed-show-test` (S-3: live Master 0.3, F's look with an Intensity at 3.0)
  - `replay-writes-only-the-status-test`: `watch-writes`, 2 s of F, as `:609-621`.
  - `an-operator-input-hands-the-look-back-test`: a HIT press from a pad, then (after Re-Enable) a vibe select, each hand F's look and bed back to the live vibe until Re-Enable or a new run. Stopping F gives the vibe back too.
  - `auto-advance-and-blackout-dont-hand-the-look-back-test`: auto-advance, release-all, the watchdog's release, and BLACKOUT with its release all leave F's look and bed on. After BLACKOUT's release, what was there before is there again.
  - `a-pass-recording-the-look-leaves-it-on-test`: F plays while PR-R's `pass-quiet` gives `{:fx? true}` for it, a HIT press and a VIBE tap come during the pass, and the pass ends. F then plays its recorded look with the FX set off its frames, and `[:playback :automation]` holds no `:look` for it.
  - `a-recorded-bed-keeps-the-live-bed-off-test` (Q-R10 A, §11.9): F with a bed clip plays beside a live bed run. The snapshot's `:cues` lack the live bed while its run keeps its position. An operator press brings the bed back, and Back to show takes it off again.
  - `a-recorded-blackout-darkens-its-show-test` (§7.5's table): F's `:zone-frames` are `{}` inside `b1` and as without it outside; its view and the snapshot's `:pulses` are as without it.
  - `a-recorded-blackout-leaves-other-cues-lit-test`: a grid cue and a second show play beside F. During `b1`, their frames equal those of the same ticks with `b1` taken out of F.
- `laser-show.events.handlers.vibes-test/an-operator-press-writes-the-look-touch-test`: a HIT, ACCENT, FLASH or VIBE press from a pad or an input, and a select, write it. A release, release-all, auto-advance, the watchdog's release, BLACKOUT, and a press during BLACKOUT don't.
- `laser-show.routing.legacy-shows-test/old-shows-route-as-before-test` and `the-contact-sheet-plays-a-cue-as-the-show-clock-does-test`: unchanged and green.
- TestFX `laser-show.ui-test.perform-test/re-enable-automation-button-test` (NEW): F plays and is ticked by hand. A HIT press lights `#re-enable-automation`, which reads "Back to show", and a click clears it (`ui/wait-for!`).
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: gains `:tick-show`; `:tick` is unchanged.

**P2**
- `laser-show.timeline.replay-test/automation-at-a-beat-test` (§7.6), `thin-test` (§7.6), `automation-items-from-samples-test` (§7.8), and `a-cut-item-reads-from-its-offset-test`.
- `laser-show.timeline.model-test/quantize-never-moves-automation-test`: selected or not, at amount 1 or 0.5, with or without `:pass`.
- `laser-show.services.show-clock-test`:
  - `fader-automation-dims-the-show-test`
  - `morph-automation-reaches-the-look-test`
  - `live-master-caps-fader-automation-test` (S-3, §7.6's third row)
  - `moving-a-fader-overrides-its-automation-test`, using `cc!` and `learn!` (`:863-876`) as the input mapper's fixtures do
  - `re-enable-restores-automation-test`
  - `a-recorded-slot-is-never-overridden-test`
  - `live-slots-are-never-written-test`: the input store and `:faders` are as before.
- TestFX `laser-show.ui-test.perform-test/meter-says-the-show-value-test`: as `meters-follow-the-store-and-say-not-wired-test` (`perform_test.clj:453`).

**Frames:**
- P1.6: contact sheets before (`426648c2`) and after, of `legacy_shows/timeline.edn`'s show (unchanged) and of F (clips only before; reactions and the look after), with `cue-sheet!`.
- P2.4: F with automation, before and after.
- The as-built note names all four PNGs.

## 9. Out of scope / alternatives considered

- **Writing `[:playback :pulses]` from the clock:** each replayed press would be an app-state write through the report path, up to 250 ms late, and every cue would react to it. Rejected (R-3, timing, reach).
- **A show's presses joined everywhere**, as if pressed live (§13 Q-P2 B): a show's HIT would punch grid cues and other shows, flash the pads, and leave a held FLASH for the watchdog. Rejected.
- **Stateful stamps per show run**, like `pulses/stamp`: counts would grow across loops and depend on where playback began, and a seek would have to replay the history. A function of the beat is deterministic and seeks for free.
- **Switching live cells from the show** (Ableton's single device): the clock would write the grid and change every cue's look, not the show's. An edited or moved cell would change every show. The engine's ownership of `:fx-on` would fight it, and a switched cell lands in the grid chain in map order, possibly after the Master (S-3). Rejected.
- **FX items that name a cell instead of copying it:** not self-contained, since editing a cell would change every recorded show. Rejected, as D-1 copies cues into clips for the same reason.
- **The live look on top of a show's**, with a shared cell applied once (Q-P1 B) or twice (Q-P1 C): auditioning right after a pass would mix today's vibe into the recorded look.
- **Only a vibe change handing the look back**, this plan's rule before 2026-12-03: you asked for any input to hand it back, and for stopping the show to give the vibe back (Q-P1).
- **A recorded BLACKOUT darkening the live output**, as BLACKOUT does live: a show would then turn off every other cue and show. It darkens only its own frames (§7.5), as a show's presses stay on its own frames (Q-P2 A).
- **Fader curves as track envelopes:** comping and splitting would need a second mechanism beside PR-T's items. An item with `:timeline/offset` splits for free.
- **Writing the tick's live `[:macro slot]` from a show's curve:** the live Master and every grid cue would follow the show (S-3). Rejected.
- **Copying the Master into the look:** it would dim twice, or stand in for the live one. Rejected. Fader 1's curve becomes the show's own dimmer instead.
- **Recording each press's live count**, so a Step starts where it was: that needs the clock's stamps in the capture. Rejected; §7.4 says what a Step does instead.
- **Looking back across a loop seam always**, which shows a phantom tail the first time round, or **never**, which cuts every decay at the seam: chosen is after the first wrap.
- **Running FX items on the global clock at replay:** their LFOs would land at a different phase in every session. The show's clock plus `:fx/beat-offset` lands them as recorded.
- **Out of scope:** zone patterns and Map cycles in a look (P3, Q-P3); replaying zone-map and pattern pads (Q-P4); a show's presses on live voices during a pass (they see the live view; written into the show, they get its presses).

**Replace or refactor (rule 12):** refactor in place. `render-cue`'s assembly moves to `frame-service/cue-render`, called by the clock and by the contact sheet, and `point-effects` moves to `animation.effects`. Nothing is replaced.

## 10. Phases and lanes

**P1. Presses and the look.** Size L (about 900 lines with tests). Branch `performance-recording/p1`. Needs R1 and T1.
1. P1.1: fixture F. T1's `recorded-show-round-trips-test` and the legacy golden stay green, and §7.1's `:fx` and `:automation` shapes are checked against `docs/RECORDED_SHOWS.md`.
2. P1.2: the replay index, `pulses-at`, `join-views` and `:wrapped?` (pure), and the replay golden.
3. P1.3: `frame-service/cue-render` as a pure refactor (the legacy tests and the contact sheet test stay green), then the `index-replays` stage. Presses replay end to end.
4. P1.4: the look: `look-effects`, `fx-items`, `look-at`, the frame stage, the FX set left out, a cell applied once, S-3, FX items in Quantize groups (`with-partners`), and a recorded BLACKOUT (`dark?`).
5. P1.5: the operator's hand-back (`:look-touch` from every operator press and select), the requests, the live bed kept off (Q-R10 A), the status copy and the Back to show button.
6. P1.6: `:tick-show`, the contact sheets and the as-built note.

*Done when:* every P1 test in §8 is green; the legacy-shows tests are unchanged; `:tick` is within ±15 % and `:tick-show` is recorded; kondo, the reflection check and the docs test are clean; and the two sheets are named.

**P2. Fader automation.** Size M (about 600 lines). Branch `performance-recording/p2`. Needs P1, and R1's per-tick capture (§12).
1. P2.1: `thin`, `automation-items` and `automation-at`, and `quantize-items` leaving automation alone.
2. P2.2: the show's input values and its dimmer.
3. P2.3: fader overrides (the stage, the recorded-slot exemption) and the meters.
4. P2.4: `:tick-show` with automation, the sheets and the as-built note.

*Done when:* every P2 test in §8 is green, and so are the P1 tests and the scorecard.

**P3. Zone reactions in a look.** Future: needs your yes (Q-P3). An FX item could keep zone patterns and Map cycles, re-checked at replay against `library/audience-fx?` (`vibes/library.clj:173-180`), as the engine checks them live.

**Lanes:** one agent, P1 and then P2. The files it shares are `show_time.clj` and `show_clock.clj` with PR-R (R1 lands first) and `frame_service.clj` with PR-T (T1 lands first). P1.3's `cue-render` refactor merges before PR-T's later frame changes if they run at the same time. No `^:timing` test is added.

## 11. Contract changes proposed (against 00 §4 and §5)

1. **C-2, presses.** `:role` is the pulse source a press item replays: `:hit`, `:accent`, `:flash` (held for its duration) or **`:vibe`, a vibe change** (a VIBE tap, a select or an auto-advance), with the minimum length. A `:cue` pulse comes from a recorded voice clip's start (`:recorded`, no offset); it isn't an item. *For PR-R:* write `:vibe` items at changes, not at VIBE pad presses. Keep `:recorded` on main-lane copies.
2. **C-2, `:fx`:** the shape in §7.1. *For PR-T and PR-Q:* FX items move, cut and quantize like clips, and join the group of the press that switched them on (§7.8, extending 01's `with-partners`). A cut keeps `:fx/cell` and `:fx/beat-offset`.
3. **C-2, a third new type, `:automation`** (§7.1). *For PR-T:* split and comp it with `:timeline/offset`, and draw it as a curve. *For PR-Q:* it has no group, and Quantize never moves it, even when selected (01 assumes this already).
4. **C-2's wording:** "`:press` and `:fx` items make no light" becomes "`:press`, `:fx` and `:automation` items make no light of their own; `:fx` and `:automation` items change the light of the show they are in."
5. **S-3, rewritten as a rule about structure:** *"Everything a show replays runs inside its own render, before the live effects grid. The live grid, the Master in it, applies to a show's frames as to any cue's, with the live faders."* "Stays the last dimmer" is true only relative to what a show replays: the grid's chain is in map order (probe v24), so another live cell's Intensity can follow the Master today. That is a live issue, not this plan's; say if you want the Master forced last.
6. **C-5 item 1, made exact:** §12's PR-R list. The look is what the engine switched on (`:fx-on`, the flash's `:fx-on`), not the vibe's `:fx` list.
7. **C-6:** PR-P's session state is `[:playback :automation]` and the requests `[:playback :requests :re-enable]` and `[:playback :requests :look-touch]`. There's no new domain.
8. **C-1:** a track's `:record` input (PR-R) gains `:fx` (the look) and `:fader-1` and `:fader-2` (Automation Arm, Q-P5).
9. **New rule R-8:** *"A cell applies at most once to a frame. While a show plays, its own look keeps the live FX set off its frames, and its recorded bed keeps the live bed off the lasers, until the operator's input hands them back (§7.7)."* The bed half follows Q-R10 A (2026-12-03), and PR-P builds it beside the look:
   - **Where:** the live bed is its own cue run, the voice `[:vibe-runtime :voices :bed]` (`state/domains.clj:132-133`), not part of a show's frames. So the filter is in `show-time/active-runs` (`:476-500`). It leaves out the entry whose `:run` is that voice's run while a playing show has a playing bed clip (`[:recorded :voice] :bed`, the index's `:bed?`, §7.2) and the show's `:look` isn't overridden. Only the run's frames go: the run keeps its position, so the bed comes back in time.
   - **The override** is the look's. An operator input sets `:look` (§7.7), which lets the live bed back with the live FX set. A pass that records the bed (`:bed?`) doesn't set it, and the pass's end clears it. Back to show (Re-Enable) clears `:look`, so the show's recorded bed plays alone again.
   - **Test:** `show-clock-test/a-recorded-bed-keeps-the-live-bed-off-test` (§8).
10. **§6:** P1 includes the look override and Re-Enable. P3 is added as Future.
11. **C-2, PR-R's new `:blackout` item:** PR-P replays it as its own show's dark only (§7.5, invariant 16). It pulses nothing and is no operator input.

## 12. Requirements on other plans

**PR-R: the capture path (00 C-5)**
1. **Look changes.** After every event during a pass, diff the look set: the cells in `[:vibe-runtime :fx-on]` and in the flash's `:fx-on` that are `:active?`. Each cell that joins is on at the event's beat (R-2), with its chain as it is then. Each cell that leaves is off. The beat is the same double as the press item or vibe change the same event writes (01 §11 F), so they stay one Quantize group (§7.8). At the pass start, every cell in the set is already on, at the pass's first beat. This covers HIT, FLASH, VIBE, select, auto-advance, release-all, the watchdog, a vibe edit's `reconcile` (`events/handlers/vibes.clj:124-132`), a hand toggle (`:effects/toggle-cell`) and BLACKOUT.
2. **Faders** (P2). Once a tick, on the clock thread, take `(:faders inputs)` (`show_clock.clj:283-285`) for each slot an armed track records, with the recording show's beat in that tick. Keep a sample only when its value changes by more than 1e-6, plus the first and the last. For slot 1, sample 1.0 while no Master is on (`faders/master-at`'s cell isn't `:active?`). Samples go in the pass's runtime buffer, never app state.
3. **The offset:** `(global beats − show beats)` at the pass start, for `:fx/beat-offset`.
4. **When a pass ends,** `replay/fx-items` and `replay/automation-items` (§7.8) make the items, and they go through `add-take` with the pass's span. `fx-items` takes each change with its own `:vibe` and `:vibe-name`, since a pass can change vibes (02a §5), and the opts `{:span :beat-offset :session :pass}`. A fader that didn't move makes no take on its track, so its earlier curve stays (Ableton records only controls you change, 25.1).
5. **Track inputs:** `:fx`, `:fader-1` and `:fader-2` (C-1's `:record`).
6. **While a pass records a show's look or a slot,** that show doesn't play its look items, or its curve for that slot. The live FX set and the live fader drive its frames, so you see what you record. Expose that as part of the one "which items play" predicate (below).
7. Voice clips keep `:recorded`. Press items carry `:recorded {:session :pass}`, which §7.8's groups compare. `:vibe` press items are written at vibe changes, with `:press {:from nil}` for the show's first vibe. A hold carried into the next pass is `:press {:continued? true}` (§7.3).

**PR-T**
1. A pure `playing-items [cue {:audition … :pass …}]` (or one with this meaning): the main lane plus an auditioned lane, not on muted tracks, minus what a pass mutes (PR-R 6). The render and `replay/index` both use it, plus a small value that changes when its result does, for the index's cache key.
2. Split, comp and trim keep an item's content in place through `:timeline/offset`, for automation items too (`trim-start`, `model.clj:259-265`, doesn't today). Copies keep `:recorded`, `:fx/cell`, `:fx/beat-offset`, `:slot` and `:points`.
3. The editor draws `:fx` items as named bars and `:automation` items as curves, and lists them among the items whose readers must know about them (C-2).

**PR-Q**
1. Quantize moves `:press` and `:fx` items as it moves clips. `with-partners` groups an FX item with the press that switched it on (§7.8); P1.4 adds that case to Q1's function, with a test in `model-test`. `quantize-items` never moves an `:automation` item, selected or not.
2. Record Quantization as its own undo step (01 §11 C) changes nothing here. Replay reads the items as they are at each tick, the index is rebuilt for the new cue map, and FX items move with their presses through the group rule. Nothing in this plan assumes a pass's items stay where they were written.

## 13. Questions for the owner

All answered on 2026-12-03. Q-P1 takes your change; Q-P2 to Q-P6 take their recommended answers, by this folder's rule that an unanswered question takes its ★ answer (`plans/2026-11-19-zones/10-questions.md:5`).

**Q-P1. A show's recorded look and your live vibe's look**
- **Answered 2026-12-03: A, changed by you:** "if we're playing a timeline show then that should override the 'vibe' unless for some reason the operator manually turns off the timeline, or starts making inputs."
  - While a show plays, its recorded look and its recorded bed (Q-R10 A) win over the live vibe's, and stopping the show gives the vibe back.
  - Any operator input hands the look and the bed back, until Back to show (Re-Enable Automation) or until the show starts again. That is a HIT, ACCENT, FLASH or VIBE press, or a vibe pad or select, from a pad or an input. Auto-advance, release-all, the watchdog and BLACKOUT don't hand them back, and BLACKOUT's release brings back what was there.
  - A fader move hands that fader's curve back. A pass that records the look doesn't hand it back (§7.7).
- **A (Recommended).** The show plays its own look, and your vibe's FX set doesn't add to it, until you change the vibe (VIBE, a vibe pad). That overrides the show's look until Re-Enable Automation, or until the show starts again. FLASH's effects, cells you switch on yourself and the Master always reach it. Auditioning right after a pass looks as recorded.
- **B.** Both always apply, and a cell that is on in both applies once: the live one. This is simpler, but an audition after a pass that changed vibes shows today's vibe on top of the earlier part.
- **C.** Both always apply, and a shared cell applies twice.

**Q-P2. Where a show's presses go** (answered 2026-12-03: A, as recommended)
- **A (Recommended).** To the show's own frames: its clips, its look, and the live grid's effects on its frames, joined there with your live presses. Live and recorded presses add up for a Step.
- **B.** Everywhere, as if you pressed them live: every cue, the Map cycle, the pads' bars. One show's HIT punches the whole rig, and a recorded FLASH could trip the stuck-key watchdog.
- **C.** Only the show's own clips and look. The live grid's reactions never see recorded presses, so a reaction that lives on the grid doesn't replay.

**Q-P3. Zone reactions (Zone hop, chase, swap, shift) and Map cycles in a vibe's look** (answered 2026-12-03: A, as recommended)
- **A (Recommended).** Leave them out of a show for now. P1 replays point effects only, which can't move light to a new place (S-1). Plan them as P3, with the crowd check at replay, after your yes.
- **B.** Replay them in P1, with the crowd check at replay. This needs your yes under AGENTS.md "Safety Stage".

**Q-P4. Zone-map and pattern pads** (answered 2026-12-03: A, as recommended)
- **A (Recommended).** Don't record or replay them. A switch moves every cue's light, not only the show's (S-1).
- **B.** Record them later, as map automation in a plan of their own, with your yes.

**Q-P5. Automation Arm** (answered 2026-12-03: A, as recommended)
- **A (Recommended).** Per track: arm a track whose input is Fader 1 or Fader 2, as you arm any track (PR-R's model).
- **B.** One global Automation Arm button, as in Ableton (25.1), recording both faders onto a fader track whenever Record is on.

**Q-P6. Replaying fader 1 (Intensity)** (answered 2026-12-03: A, as recommended)
- **A (Recommended).** The show dims its own frames as recorded, under the live Master: two dimmers in series, so live 0.5 × recorded 0.8 gives 0.4.
- **B.** The lower of the two: the live fader is a ceiling, so 0.5 and 0.8 give 0.5.
- **C.** Don't replay fader 1; replay only fader 2.
