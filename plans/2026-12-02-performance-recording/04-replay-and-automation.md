# Replay and automation: a recorded show replays its presses, its look and its faders (PR-P)

**Status:** Done for P1 and P2 (2026-12-04: P1 on `performance-recording/p1`, `6def9371`…, §14; P2 on `performance-recording/p2`, `aae05e7e`…, §15); P3 is Future (needs the owner's yes, Q-P3)   **Last verified against:** `426648c2`
**Depends on:** performance-recording/R1, performance-recording/T1, performance-recording/Q1 (P1.4 extends its group rule)   **Supersedes:** none   **Related findings:** zones probe v24 (the effects grid's point chain is in map order: `plans/2026-11-19-zones/probes/vibe_probes_test.clj:764-781`), zones S-11 (a press's count isn't its id: `plans/2026-11-19-zones/07-phase-z5-zone-patterns.md:554`)

Paths are under `src/laser_show/` unless they start with `test/`, `test-resources/` or `plans/`. **NEW** marks what doesn't exist yet. Short names (`p1`, `f2`, `t-look`) stand for uuids. "00" is `00-overview.md` in this folder.

## Start here

**Tier 2: one question first.** *Must files, add-ons or bridges made before this change still work?* This plan assumes **yes for files made before it**: a show saved before plays exactly as before (R-6), pinned before any code changes (§7.11). It assumes that a show saved *with* replay items doesn't have to open in an older build (00 §7 question 1, "No"), so there is no file version. No add-on, driver or bridge API changes.

**What it does**, once R1 writes press items (00 C-2) and T1 says which items play:
1. **Presses replay as pulses.** While a show plays, its playing press items become a pulse view of its own, worked out from the show's beat in each tick on the clock thread. It has the same shape as `pulses/view`, so every tap reaction reads it unchanged. On the show's own frames it is joined with the live presses: its clips, its look, and the live effects grid applied to its frames. Everything else (grid cues, other shows, the Map cycle, the pads' bars, the watchdog, auto-advance) sees only live presses. Nothing writes app state.
2. **The look replays.** An **FX item** is a copy of one effect cell's point effects, timed from when the vibe switched that cell on to when it switched it off. A show plays its FX items on its own frames, after the zone stage and before the live effects grid. While a show plays, its own look and its recorded bed win over the live vibe's: the live FX set's point effects (never a Master in it) stay off its frames, and the live bed off the lasers. The live FX set's zone patterns and Map cycles stay on its frames, as on every cue's, so a replayed show never reaches more places than live (S-1); taking them off, or replaying a recorded one, waits for P3 and the owner's yes. Otherwise the vibe's look, which stays on after a pass, would be applied twice or mixed in. Stopping the show gives the vibe back. A cell applies at most once to a frame. **An operator input that changes a look live** (a FLASH or VIBE press (not during BLACKOUT), or a vibe pad or select, from a pad or an input; #30: a HIT or ACCENT plays its pulse and hands nothing back) hands the look and the bed back to the live vibe until **Re-Enable Automation** ([Ableton 25.4](https://www.ableton.com/en/manual/automation-and-editing-envelopes/)), or until the show starts again. Auto-advance, release-all, the watchdog and BLACKOUT don't hand them back (Q-P1, answered 2026-12-03). Quantize moves an FX item with the press that switched it on (PR-Q's groups, extended in §7.8).
3. **Faders replay as automation items** (P2): a thinned curve per pass and per fader. In the show's own render, `[:macro slot]` reads the curve. Fader 1's curve also dims the show's frames *before* the live grid, so the live Master still dims after it, and S-3 holds by construction. Moving a fader hands its curve back until Re-Enable. Quantize never moves a curve.
4. **A recorded BLACKOUT** (PR-R's `:blackout` item) darkens its own show's frames while it plays, and nothing else (§7.5).

**Nothing in 00 fails.** §11's items 1–11 are in 00 §4 and §5: the press `:role :vibe` for a vibe change; `:cue` pulses taken from recorded clips' origins; the final `:fx` shape; a third new type, `:automation`; S-3 rewritten as a rule about structure (today the Master isn't the last effect of the grid's chain: map order, probe v24); and what the capture path must record (§12). Items 12–15, the review's, are folded into 00, 02 and 02a and built (§16).

**Next is** P3 (Future): it needs the owner's yes on Q-P3 (zone patterns and Map cycles at replay, and a replay-time audience check). P1's as built is §14, P2's §15.

**Reviewed 2026-12-03:** checked against `426648c2`, with probe `probes/review-pr-p_tables.clj` (§7.3, §7.4 and §7.6's tables hold; before a wrap a show's view equals `pulses/stamp` + `pulses/view` of the same presses, 200 seeds). A vibe change's pulse is recorded as `:pulse? false`, since `:from nil` also pulses live; the FX set's zone patterns stay off a show's frames too, but never a Master (reversed by the P1 review's S-1: they stay on, §14); the dimmer runs without a look; `thin` measures in value; lane FX groups compare their takes, so an overdub copy can't join; per-show fader refs; the replay stage after R1's; presses before a loop drop out once it wraps; citations, fixture F and tests fixed. §11.12–§11.15 were then open across plans; they are folded in and built (§16). A concern on Q-P1 is in §13.

**Read first:** §1, §7.1 (the item shapes), §7.9 (invariants), §11.

## 1. Current behaviour (file:line)

**1.1 Presses.** App state counts them in `[:playback :pulses]` as `{source {:id n :held? :src}}` (`state/domains.clj:93-94`):
- HIT, ACCENT and FLASH, each held until its release: `pulse-press`, `pulse-release` and `release-pulses` (`vibes/engine.clj:137-161`);
- a vibe change: `change-vibe` (`:249-258`), on a VIBE tap (`release-vibe` `:459-469`), a `:vibe/select` (`:566-572`) or an auto-advance (`:626-642`). It pulses whenever the vibe changes outside BLACKOUT, from no vibe too: the session's first VIBE tap or select pulses, since `[:vibe-runtime :current]` is nil until then (`state/domains.clj:120-121`). The vibe that a HIT, ACCENT or FLASH press makes current (`ensure-current` `:260-267`), and the one `reconcile` enters when the vibe that plays was removed (`:701-722`), pulse nothing;
- a cue start: `grid/start-cue` (`events/handlers/grid.clj:53`), which every voice the vibe engine starts goes through (`start` `vibes/engine.clj:57-65`), and a show's start (`events/handlers/shows.clj:186-187`);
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
- Each tick, the grid's active cells become one point chain (`get-active-global-effects` `frame_service.clj:87-106`; `point-effects` `:75-85` leaves out the zone-stage effects) plus their zone patterns, from every active cell, the FX set's included (`get-active-zone-effects` `:108-119`).
- Per cue, `generate-frames-by-zone` (`:465-527`) renders the items, runs the zone stage (`:507-513`: the cue's own patterns, then the grid's, `stage-patterns` `:390-403`), then runs the point chain once per picture (`apply-global-effects-once` `:349-352`, `:515`), at the global clock with the cue's tempo (`:505-506`). A Map cycle isn't per cue: it picks the map for the whole tick (`show_clock.clj:302-304`).
- The chain is in the grid map's order, not reading order (probe v24). So the Master can come before another cell's Intensity, whose amount goes to 3.0 (`animation/effects/intensity.clj:25-30`). Each Intensity clamps colours to 0..1 (`animation/types.clj:127-134`).
- A vibe's FX set can name the Master's cell. `take-fx` switches it on, and so owns it, when it was off (`vibes/engine.clj:180-196`).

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
| `pulses/stamp` and `view` (`pulses.clj:73-126`) | the oracle: before a wrap, a show's view is what they give for the same presses pressed live (§7.3) |
| `render-cue`'s context (`show_clock.clj:88-92`), `render-context-with-inputs` (`frame_service.clj:134-165`) | a show's presses and fader values ride on the same keys (`:pulses`, `:input-values`, `:global-ctx`) |
| `apply-global-effects-once` (`frame_service.clj:349-352`) | applies a show's look once per picture |
| `get-active-global-effects`, `point-effects`, `zone-stage?` (`frame_service.clj:69-106`), `get-active-zone-effects` (`:108-119`), `effects/zone-stage-effect?` (`animation/effects.clj:543-548`) | the live chain and zone patterns without the FX set; an FX item's copy holds point effects only |
| `chains/deep-copy-items` (`animation/chains.clj:280`) | fresh ids in an FX item's copy |
| `faders/follows?`, `master-at`, `master-only?` (`vibes/faders.clj:100-127`) | the Master test, made public, keeps the Master out of every copy and on every frame |
| `[:vibe-runtime :fx-on]`, the flash's `:fx-on` (`state/domains.clj:132-137`) | what the vibe switched on: what is captured, and what a show keeps off its frames |
| `request-kinds`, `apply-requests`, `reset-runtime!` (`show_time.clj:109-150`, `:569-579`) | Re-Enable and an operator's input reach the clock as requests, each applied once per id and seeded when the clock starts |
| `status-paths`, `status-step`, `handle-show-clock-status` (`show_time.clj:82-89`, `show_clock.clj:184-211`, `events/handlers/timing.clj:311-317`) | the clock's overrides copied to app state, at most every 250 ms, for the button |
| `request` (`events/handlers/timing.clj:34-38`) | `:automation/re-enable` and the vibes handler's `:look-touch` write their requests |
| `:timeline/offset` (00 C-2, PR-T) | a cut automation item reads its curve from that point |
| `update-effects` (`timeline/model.clj:612-620`) | an FX item's `:effects` can be edited as a clip's are |
| `contact-sheet/cue-sheet!` (`contact_sheet.clj:379`), `legacy-shows-test` (`legacy_shows_test.clj:253`, `:321`) | the before and after sheets; old shows pinned |
| `watch-writes` (`show_clock_test.clj:593-607`), `with-faders` (`:827-854`) | replay writes only the status; fader fixtures |
| the scorecard's `tick` (`test/laser_show/perf/scorecard_test.clj:160-191`) | the model for the NEW `:tick-show` metric |

## 4. Changes per namespace

- **`laser-show.timeline.replay` (NEW, pure; 00 C-6).** Every query a show's replay needs, so that neither show time nor the pulses know item types. Each function's contract is in §7.
  - `index [cue playing]`: the show's replay index (§7.2), or nil when there's nothing to replay. `playing` is the items that play (PR-T, §12). It runs each FX item's `:effects` through `effects/point-effects` again, so an edit that put a zone pattern in one changes nothing at replay (invariant 9).
  - `pulses-at [index beat {:keys [bpm wrapped? loop]}]`: the show's own view (§7.3).
  - `look? [index]`: does the show play its own look.
  - `look-at [index beat live-cells]`: `[{:offset :effects}]` (§7.5).
  - `look-ctx [timing-ctx offset]`: the clock the look runs on: the show's beats, and its ms, moved on by the offset.
  - `automation-at [index beat]`: `{slot v}` (P2, §7.6).
  - `dark? [index beat]`: does a `:blackout` item play at beat (§7.5).
  - `look-effects [items]`: an FX item's copy of a cell's items, or nil.
  - `fx-items [changes {:keys [span beat-offset session pass]}]`, `automation-items [samples {:keys [span session pass]}]`, `thin [samples epsilon]`: what PR-R calls when a pass ends (§7.8).
- **`laser-show.timeline.model`** (existing): PR-Q's NEW `with-partners` (01 §7 "Groups") also groups an FX item with the press that switched it on (§7.8). Its NEW `quantize-items` never moves an `:automation` item.
- **`laser-show.animation.pulses`** (existing): NEW `join-views [live show]` (§7.4), using `:any`'s rule (`:101-107`).
- **`laser-show.animation.cue-timing`** (existing): `update-cue-timing` (`:124`) sets `:wrapped? true` where it wraps (`:183-187`). `seek` (`:386`) and `reset-cue-timing` (`:281`) remove it. A restart that resets nothing keeps it, as it keeps the run's position: R1's `{:keep :all}`, BLACKOUT's restart while a session records (02 §4). So a show that wrapped in the dark is still marked wrapped.
- **`laser-show.animation.effects`** (existing): NEW public `point-effects [items]`, moved from `frame_service.clj:69-85` together with `zone-stage?`. The frame service calls it from here.
- **`laser-show.vibes.faders`** (existing): NEW public `master-effect? [effect]`: an Intensity whose `:amount` follows fader 1 (`follows?` `:100-104`). `master-at` and `master-only?` use it.
- **`laser-show.animation.show-time`** (existing):
  - `request-kinds` (`:109`) gains `:re-enable` and `:look-touch`, and `apply-request` (`:122`) gains their cases on `:automation` (§7.7). Stage 1 applies them to the shows the last tick's `:replay` holds: a show that starts in this tick started after the touch.
  - `step` (`:385`) gains the NEW stage `index-replays`, after R1's `recording/clock-step` (which runs after `chase`, 02a §4), so it sees this tick's `:pass`. It keeps `:replay {show-key {:cue :playing :owner :index}}`, rebuilding an index only when the show's cue map or its playing items change (`model/playing-key`, the audition from `shows/audition-at`, the `:pass` from R1's `recording/pass-quiet`, 02 §4). A show that stops is dropped. A new run or chase episode at a show key clears that show's overrides.
  - P2 adds the stage `fader-overrides`, from `(:faders inputs)`, which R1 already passes into `step` (02a §4).
  - `active-runs` (`:476`) puts `:replay {:index :overridden}` on a show's entry. With Q-R10 A, it also leaves out the live bed's run while a show plays a recorded bed (§11.9).
  - `initial-runtime` (`:54`) gains `:replay {}` and `:automation {:refs {} :overridden {}}`. `status-paths` (`:82`) gains `:automation [:playback :automation]`.
- **`laser-show.services.frame-service`** (existing):
  - NEW `cue-render [entry render-ctx bpm]` → `{:ctx :render-ctx}`: today's per-cue assembly (`show_clock.clj:88-92`), plus a show's replay (§7.5). While a show's `:blackout` item plays, it sets only `:dark? true`.
  - `render-context-with-inputs` (`:134`) gains one key, `:show-grid`: a delay, forced by the first show of the tick that plays its look, of `{:live-cells :global-effects}`, the grid's point chain as such a show's frames get it: without the live FX set's cells (`[:vibe-runtime :fx-on]`) but a cell holding a Master (`faders/master-effect?`). The live zone patterns (`:zone-effects`) stay as every cue has them (P1 review). A tick with no such show allocates only the delay.
  - `get-active-global-effects` (`:87`) gains an arity `[state except-cells]` (`get-active-zone-effects` keeps one: the live zone patterns stay on a show's frames).
  - `generate-frames-by-zone` (`:465`) returns `{}` for a `:dark?` render context before it renders an item. It runs `:show-look` after the zone stage (`:509-513`) and before the grid's chain (`:515`): each look chain at `replay/look-ctx` with the cue's `:defer-final-xy!`, then the show's dimmer (P2, §7.6). A look chain that throws is reported under `[:show-look cell]` (`backend/output_errors.clj`) and leaves the frames as they were.
- **`laser-show.services.show-clock`** (existing):
  - `render-cue` (`:82`) calls `frame-service/cue-render`.
  - `status-step` (`:184-211`) adds `:automation` to the status.
  - P2: the snapshot gains `:automation {slot v}` for the meters: the first playing show's (in `shows/key-order`) that automates the slot and isn't overridden there.
- **`laser-show.events.handlers.timing`** (existing): NEW `:automation/re-enable` uses `request` (`:34-38`), made public for the vibes handler. `events/handlers.clj:62-64` routes the `"automation"` domain to it.
- **`laser-show.events.handlers.vibes`** (existing): in `handle` (`:221-269`), every `:vibe/press` of FLASH or VIBE outside BLACKOUT, from a pad or an input, and every `:vibe/select` (during BLACKOUT too), also writes a `:look-touch` request (`timing/counted-request`). HIT and ACCENT presses (#30), releases, release-all, auto-advance (`:vibe/advance`), the watchdog's release and BLACKOUT's press write none. It is the handler's and not `wrap-capture`'s, which runs only while a session records (02a §2), because the hand-back works whether or not you record.
- **`laser-show.state.domains`** (existing): updates the docs of `[:playback :requests]` (`:91-92`) and adds NEW `[:playback :automation]` to `:playback`.
- **Views:** `laser-show.views.tabs.perform` (existing, `:52-71`) gets a NEW button, **"Back to show"** (`:id "re-enable-automation"`, which dispatches `:automation/re-enable`). Its tooltip reads "Re-Enable Automation: the playing shows' recorded look, bed and fader curves take over from your live input again". It is lit while NEW `subs/automation-overridden?` is true, and disabled otherwise. In P2, `laser-show.views.components.slider-meters` (existing, `:17-33`) adds "· show 80 %" while a playing show automates the slot.
- **`laser-show.test-support.contact-sheet`** (`:256-278`): `render` calls `frame-service/cue-render`, so the sheet keeps playing a cue as the clock does.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:press` items (C-2) in `[:chains :shows id :items]` | document (`state/persistent.clj:86`) | PR-R's pass handler through `add-take` (C-3); PR-T's and PR-Q's ops | yes: one step per pass (R-3) |
| `:fx` items (**NEW** shape, §7.1) | document | PR-R's pass handler with `replay/fx-items`; PR-T's and PR-Q's ops; `:add-effect` and the other effect ops (`model.clj:674-682`) edit their `:effects` | yes |
| `:automation` items (**NEW** type) | document | PR-R's pass handler with `replay/automation-items`; PR-T's ops | yes |
| `:replay` in `show-time/!runtime` (**NEW**) | runtime atom (`show_time.clj:71-80`) | the show clock thread (`step`) | no |
| `:automation {:refs {show-key {slot v}} :overridden {show-key #{…}}}` in the runtime (**NEW**) | runtime atom | the show clock thread (`step`) | no |
| `:wrapped?` on a run's timing (**NEW**) | runtime atom (`:runs`) | `update-cue-timing`, on the clock thread | no |
| `[:playback :requests :re-enable] {:id}` (**NEW**) | app state, session (`reset-session` resets `:playback`: `persistent.clj:315`) | `:automation/re-enable` | no |
| `[:playback :requests :look-touch] {:id}` (**NEW**) | app state, session | an operator's `:vibe/press` or `:vibe/select` (`events/handlers/vibes.clj:227`, `:229`) | no |
| `[:playback :automation] {show-key #{:look :slider-1 :slider-2}}` (**NEW**) | app state, session: a copy of the runtime's `:overridden`, for the button (`subs/automation-overridden?`, `fx/sub-val`) | `:show-clock/status` (`timing.clj:311-317`) | no |
| A pass's look changes; its fader samples | `[:recording :log]`, session state (02a §2); the clock's `(:recording runtime)` (02a §4) | PR-R's capture path | no |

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
 :press {:src :input :vibe vibe-1}                ; or {:continued? true}, a hold carried over (§7.3); a :vibe change's is {:to :from :src},
                                                  ; plus :pulse? false when it pulsed nothing live (§7.3, §11.12)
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
 :timeline/start 0.0 :timeline/duration 16.0         ; cut, it gains :timeline/offset (C-2) and reads its curve from there;
                                                     ; never a negative one: its start can't go before its curve's beat 0 (03)
 :recorded {:session rec-1 :pass 2}}

;; BLACKOUT's dark in a pass (PR-R's type and routing; PR-P replays it, §7.5): a span, cut like a clip
{:id b1 :type :blackout :track-id t-dark :timeline/start 5.0 :timeline/duration 1.0   ; from BLACKOUT on to its release
 :recorded {:session rec-1 :pass 2}}
```

The only keys an item needs are `:type` and the timing `normalize-item` already gives it (`model.clj:374-390`). An `:fx` or `:automation` item makes no light of its own and renders nothing as an item (`frame_service.clj:316`). Both change the light of the show they are in. A `:blackout` item makes none either: it takes its show's light away while it plays (§7.5). In this model a vibe change is a `:press` item with `:role :vibe`. A `:cue` press is not an item: it is a **recorded clip's origin**, `start − offset` (03's word), on a clip with `[:recorded :role]` (a voice clip, or a copy of one) whose origin lies inside it (§7.3).

### 7.2 The replay index (runtime, rebuilt when the show changes)

```clojure
;; as built (replay/index); :starts, :ends, :wrap-ends, :xs and :vs are double arrays
{:presses {:hit {:starts [1.0 3.0] :ends [1.25 3.5] :wrap-ends [NaN NaN] :holds []}  ; per source, by start
           :flash {:starts [2.0] :ends [4.0] :wrap-ends [NaN]
                   :holds [{:start 8.0 :end 9.0}]}      ; a continued hold whose press doesn't play (§7.3's second show)
           :vibe {:starts [8.0] :ends [8.0625] :wrap-ends [NaN] :holds []}   ; no :pulse? false press
           :cue {:starts [1.0 3.0] :ends [1.0 3.0] :wrap-ends [NaN NaN] :holds []}}  ; recorded clips' origins (start − offset)
 ;; :wrap-ends: a press that ends at the loop's end, carried on by a hold at its start once wrapped
 ;; (that hold then :unwrapped? true); NaN for the others
 :looks [{:start 0.0 :end 8.0 :cell [0 1] :offset 3.0 :effects [...] :order 4} ...]  ; by start, then show order (:order)
 :automation {:slider-1 [{:start 0.0 :end 16.0 :offset 0.0 :xs [...] :vs [...] :order 9}]} ; P2: own beats, values clamped to 0..1
 :blackouts [[5.0 6.0]]                                ; playing :blackout items' windows, by start (§7.5)
 :look? true :bed? true :slots #{:slider-1}}           ; for the whole show: an FX item plays; a bed clip plays (§11.9); the slots its curves automate
;; show time keeps one a playing show under :replay: {:cue :playing :owner :pass-n :index}, :pass-n the open
;; pass's number while one records the show's look or bed (index-replays)
```

### 7.3 A show's presses at a beat (`pulses-at`)

Fixture show S, 120 BPM, no loop: `p1` HIT `[1.0, +0.25)`, `p2` HIT `[3.0, +0.5)`, `p3` FLASH `[2.0, +2.0)`, `c0` the show's first vibe at 0.0 (`:press {:to v1 :from nil :src :input :pulse? false}`: a HIT press made it current), `c1` a vibe change from it at 8.0 (to a vibe without a bed), and an `m1` HIT at 2.5 on a muted track. There are recorded clips `v1` at 1.0 and `v2`, recorded at 3.0 and then extended to start at 2.5 (`:timeline/start 2.5 :timeline/offset -0.5`: its left edge dragged earlier, its origin still 3.0), `v3` at 3.5 with `:timeline/offset 0.5` (the second half of a split), and a hand-made clip `h1` at 0.0.

| beat | `:hit` | `:flash` | `:cue` | `:vibe` |
|---|---|---|---|---|
| 0.5 | — | — | — | — |
| 1.1 | `{:count 1 :beats 0.1 :ms 50.0 :held? true :since-release nil :recent [0.1]}` | — | `{:count 1 :beats 0.1 :held? false :since-release nil}` | — |
| 2.5 | `{:count 1 :beats 1.5 :held? false :since-release 1.25}` (m1 is muted) | `{:count 1 :beats 0.5 :held? true}` | `{:count 1 :beats 1.5}` | — |
| 2.75 | `{:count 1 :beats 1.75 :held? false :since-release 1.5}` | `{:count 1 :beats 0.75 :held? true}` | `{:count 1 :beats 1.75}`: v2 plays from 2.5 but draws nothing before its origin (03), and pulses there, at 3.0 | — |
| 3.2 | `{:count 2 :beats 0.2 :held? true :recent [0.2 2.2]}` | `{:count 1 :beats 1.2 :held? true}` | `{:count 2 :beats 0.2}` | — |
| 4.5 | `{:count 2 :beats 1.5 :held? false :since-release 1.0 :recent [1.5 3.5]}` | `{:count 1 :beats 2.5 :held? false :since-release 0.5}` | `{:count 2 :beats 1.5}` (v3's origin, 3.0, lies before its start: a cut piece) | — |
| 9.0 | `{:count 2 :beats 6.0 …}` | `{… :beats 7.0}` | `{… :beats 6.0}` | `{:count 1 :beats 1.0 :held? false :since-release nil}` (c0 pulses nothing) |

At 3.2, `:any` is `{:count 3 :beats 0.2 :held? true :recent [0.2 1.2 2.2]}`.

The rules:
- A press counts from its start (start ≤ beat + 1e-9).
- `:count` is the newest press's place among its source's playing presses, in start order, from 1. So a seek to a beat gives what playing to it gives.
- `:ms` is beats × 60000 ÷ the show's tempo (`playback/cue-bpm` `timeline/playback.clj:22-26`).
- `:held?` and `:since-release` come from `:timeline/duration` for HIT, ACCENT and FLASH. They are `false` and nil for `:vibe` and `:cue`, as live (`pulses.clj:51-61`).
- `:recent` holds the ages of the newest 16 presses.
- A source with no press yet has no entry, as in `view` (`:120-121`).
- **A recorded clip pulses `:cue` at its origin**, `start − offset` (no offset counts as 0), when the origin lies inside the clip: `offset ≤ 0`, and the origin before its end. So a clip extended earlier (a negative offset) still pulses where its content starts, as its content still starts there. A cut clip (offset > 0) never does, nor one whose end was dragged back to its origin or before (it draws nothing). Of a split, exactly one half holds the origin and pulses. A hand-made clip has no `[:recorded :role]` and never does.
- **A vibe change pulses `:vibe` unless its `:press` has `:pulse? false`**, which PR-R writes when the change pulsed nothing live (§1.1, §11.12): the vibe a HIT, ACCENT or FLASH press made current (`c0`), `reconcile`'s, and a select in the dark. `:from nil` decides nothing: the session's first VIBE tap or select pulsed live, from no vibe.
- Before the run wraps, the view is what `pulses/stamp` and `pulses/view` give for the same presses pressed live at their beats (the oracle of `pulses-at-matches-live-stamps-test`; probe `review-pr-p_tables.clj`, 200 seeds).
- **A continued hold** (`:press {:continued? true}`: PR-R's hold carried over from the pass before, written at the new pass's start) isn't a press. It adds no `:count` and no `:recent` age. It continues the same role's press item on the same track and lane (the same `:take-id`, or neither has one) that ends where it starts. Once the run has wrapped, a continued hold at the loop's start continues one that ends at the loop's end. Continued items are followed back to the press that began the hold.
  - When that press plays, its hold lasts to the continued item's end, and its ages count from its own start.
  - When it doesn't, the continued item is a hold from its own start (`:holds` in the index). Its ages count from there, and `:count` and `:recent` are what the source's other presses give (`:count 0` if none, which readers take as before a first press: `step-value` `pulses.clj:249`, `pattern-t` `routing/zone_remap.clj:108`).

In another show, FLASH `p8` `[6.0, +2.0)` is cut at its pass's end, 8.0. The next pass's `c8` `[8.0, +1.0)` continues it on the same track and lane, after a FLASH `p0` at 2.0:

| beat | what plays | `:flash` |
|---|---|---|
| 8.5 | p0, p8 and c8 | `{:count 2 :beats 2.5 :held? true :since-release nil :recent [2.5 6.5]}`: p8's hold lasts to 9.0 |
| 9.5 | p0, p8 and c8 | `{:count 2 :beats 3.5 :held? false :since-release 0.5 :recent [3.5 7.5]}` |
| 8.5 | p0 and c8 (p8's copy left the main lane: a comp replaced `[4, 8)`) | `{:count 1 :beats 0.5 :held? true :since-release nil :recent [6.5]}`: a hold from 8.0; the count and `:recent` are p0's |

**Loops.** For a show with loop `[0, 4)` and HIT at 1.0 and 3.75 (each 0.25 long):

| beat | `:wrapped?` | `:hit` |
|---|---|---|
| 3.9 | false | `{:count 2 :beats 0.15 :held? true :recent [0.15 2.9]}` |
| 0.5 | false (the first time round, or after a seek) | — |
| 0.5 | true | `{:count 2 :beats 0.75 :held? false :since-release 0.5 :recent [0.75 3.5]}` |
| 1.5 | true | `{:count 1 :beats 0.5 :held? false :since-release 0.25 :recent [0.5 1.75]}` |

Once the run has wrapped, only presses that start inside the loop count: those at or before the beat in this cycle, those after it as one loop length older. So a decay that crossed the seam live crosses it again, and the first time round shows no phantom press. A press counts in at most two cycles: this one, and the one before when the run has wrapped. A press before the loop's start counts only the first time round: with loop `[4, 8)`, HIT at 3.9 (0.5 long) and 7.8 (0.1 long), at 4.2 the first time `:hit` is `{:count 1 :beats 0.3 :held? true}`, and once wrapped `{:count 2 :beats 0.4 :held? false :since-release 0.3 :recent [0.4]}`. `:wrapped?` counts only while the loop is on, so a loop switched off after a wrap looks back no further. A paused show's beat stands still, so its presses' ages stand still, as its clips do. Live presses go on ageing. A chased show never wraps. Each show has its own view.

### 7.4 Joining a show's presses with the live ones (`join-views`, on the show's frames only)

| live | show | joined |
|---|---|---|
| `:hit {:count 40 :beats 2.0 :ms 1000.0 :held? false :since-release 1.9 :recent [2.0 2.5]}` | `:hit {:count 2 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.2]}` | `:hit {:count 42 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.0 2.2 2.5]}` |
| `:vibe {:count 1 :beats 9.0 …}` | none | the live one, as it is |
| none | `:cue {:count 2 :beats 0.2 …}` | the show's |
| any | nil or `{}` | `live` itself (`identical?`) |

The newer press's ages win, the counts add, and the recent ages merge, keeping the newest 16. `:any` is made again from the joined HIT, ACCENT and FLASH. Because counts add, a Step on a show's frames moves on at every press, live or recorded. Its first position therefore depends on the session's earlier presses, as it did live. Live ages are in the pulse clock's beats, at the BPM, and a show's in its own: they are the same beats unless the show's tempo is locked to another, where a live press on its frames is already measured so today.

### 7.5 The look on a show's frames

The fixture's FX items:
- `f1`: cell `[0 1]`, `[0, 8)`, Scale (`:by :set`);
- `f2`: `[1 1]`, `[8, 16)`, Hue;
- `f3`: `[2 1]`, `[4, 5)`, Strobe (`:by :flash`);
- `f4`: `[1 1]`, `[10, 12)`, Hue′, from another take, offset 7.0.

f1 to f3 have offset 3.0. Live, these cells are on: the Master `[0 3]`; the vibe's FX set `[0 1]` and `[5 5]` (a Zone hop: a zone pattern); and a Rainbow at `[6 0]`, switched on by hand. F is `:timeline/length 20.0` (§8), so it still plays at 16.0.

| beat | live flash | look chains (`:show-look`) | grid chain on the show's frames |
|---|---|---|---|
| 2.0 | none | `[{:offset 3.0 :effects [Scale]}]` | Master, Rainbow (the FX set's `[0 1]` is left out; `[5 5]`'s Zone hop stays in its zone stage, S-1) |
| 4.5 | none | `[{:offset 3.0 :effects [Scale Strobe]}]` | Master, Rainbow |
| 4.5 | FLASH held since before F started (a press now would hand the look back, §7.7), its `:fx-on` `[[2 1]]` | `[{:offset 3.0 :effects [Scale]}]`: f3's cell applies live | Master, Rainbow, Strobe |
| 11.0 | none | `[{:offset 7.0 :effects [Hue′]}]`: one cell once, the later start | Master, Rainbow |
| 11.0 | none, and S's look is handed back (§7.7) | nil | everything live, as today, the Zone hop included |
| 16.0 | none | nil (the look ended with the pass) | Master, Rainbow |
| 2.0, with the Master's cell `[0 3]` in the FX set (it switched it on) | none | `[{:offset 3.0 :effects [Scale]}]` | Master, Rainbow: a cell holding a Master is never left out (S-3) |

The rules:
- A show **plays its look** while `look?` is true (an FX item plays, anywhere in the show) and its look isn't overridden. Then the live FX set's point effects (`[:vibe-runtime :fx-on]`) stay off its frames, for its whole length (`:show-grid`'s `:global-effects`, §4). Its zone patterns and Map cycles stay on them, as on every cue's (S-1: until P3, a replay never reaches more places than live; widening needs the owner's yes).
- A cell holding a Master (`faders/master-effect?`) is never left out, whoever switched it on. The held flash's cells and cells switched on by hand reach every frame too.
- A Map cycle in the FX set still picks the map for every cue, the show's included: the map is the tick's, not a frame's (§1.2).
- An FX item is left out while its cell applies live on that frame (`live-cells`: the active cells but the FX set's that are left out). Of two FX items for one cell, the one that starts later wins; of two with one start, the later in the show's `:items`. Its window alone says where it plays: its `:timeline/offset`, negative too, changes nothing, so a left edge dragged earlier starts the look earlier.
- A show with no FX item gets the whole live grid, as today.
- The look runs after the zone stage, as the FX set's point effects did. It runs on the show's beats plus the item's `:fx/beat-offset` (`look-ctx`; its ms move on by the offset at the show's tempo), with the show's input values and its joined presses. Its order with the grid's cells isn't the live map order (§1.2), which nothing could rely on.

What `cue-render` gives a show with a replay:

```clojure
;; entry: {:cell [:show s1] :run r :cue-chain show :cue-timing {:accumulated-beats 11.0 …}
;;         :replay {:index idx :overridden #{}}}
{:ctx        (assoc timing-ctx :input-values iv' :pulses joined)        ; iv': the show's fader values (P2)
 :render-ctx (assoc render-ctx :global-ctx (assoc global-ctx :pulses joined)
                               :global-effects (:global-effects @(:show-grid render-ctx))  ; while it plays its look
                               :show-look [{:offset 7.0 :effects [Hue′]}])}
;; an entry without :replay: exactly today's ctx and render-ctx (show_clock.clj:88-92)
;; a :blackout item playing at the beat: {:ctx timing-ctx :render-ctx (assoc render-ctx :dark? true)}, nothing else
```

**A recorded BLACKOUT** (PR-R's `:blackout` item) only takes light away, and only from its own show. While one plays at the show's window beat (it is in `playing-items`: not muted, on the main lane or an auditioned lane; `dark?` searches the index's `:blackouts`, its whole window whatever its offset), `cue-render` sets `:dark? true` and skips the rest. `generate-frames-by-zone` then returns `{}` before it renders an item, so the show's clips, track effects, zone stage, look and the grid's effects on its frames all draw nothing (and its frames carry no `:zone-steps` or `:item-points` for that tick). Every other cue and show renders with its own context, so nothing else goes dark, and the live output stays lit (as Q-P2 A keeps a show's presses on its own frames). Nothing pulses for it, and it is no operator input (§7.7). With R-8 the live bed is off the lasers while the show plays a recorded bed, so a recorded dark there is as dark as the live one was but for other cues. Here F has `b1` `[5.0, +1.0)`, with a grid cue g playing beside it:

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
- `a3`: `:slider-1`, `[6, 8)`, points `[[0 0.2]]`: a later pass's curve, moved over `a1` by hand.

| beat | `:slider-1` | `:slider-2` |
|---|---|---|
| 0.0 | 1.0 | — |
| 2.0 | 0.75 | — |
| 5.0 | 0.5 | 0.75 (own beat 5 − 4 + 2 = 3) |
| 6.5 | 0.2 (a3 starts later) | 1.0 (own 4.5, after its last point) |
| 14.0 | 1.0 (after a1's last point) | — (outside a2) |
| 16.0 | — | — |

A value is interpolated in a straight line at the item's own beat (`beat − start + offset`). An automation item's offset is never negative (03: its start can't go before its curve's beat 0), so its own beat is never below 0. Before the first point it is the first value, and after the last point the last. Of two playing items for one slot, the one that starts later wins; of two with one start, the later in the show's `:items`. A slot that no playing item covers follows the live fader.

In the show's render, the curve becomes `[:macro slot]` in its input values, and fader 1's value also dims its frames:

| live fader 1 | the show's values | its `[:macro :slider-1]` | its dimmer (after its look) | live Master | a lit point ends at |
|---|---|---|---|---|---|
| 0.8 | `{:slider-1 0.5}` | 0.5 | Intensity 0.5 | 0.8 | 0.4 |
| 0.8 | none | 0.8 | none | 0.8 | 0.8 |
| 0.3 | `{:slider-1 1.0}`, and an FX item's Intensity at 3.0 | 1.0 | none: 1.0 dims nothing | 0.3 | at most 0.3 (S-3) |
| 0.8, slot 1 overridden | `{:slider-1 0.5}` (ignored) | 0.8 | none | 0.8 | 0.8 |
| 0.8, the look handed back (`:look`), slot 1 not | `{:slider-1 0.5}` | 0.5 | Intensity 0.5, with no look before it | 0.8 | 0.4 |

The dimmer is `{:effect-id :intensity :params {:amount v}}`, with v clamped to 0..1, the last chain of `:show-look`. It runs whenever slot 1's curve plays and isn't overridden, whether the show plays its look or not, and not at all at 1.0. It never brightens.

What the curves can and can't do (P2 review):
- S-3 covers fader 1 only. A fader-2 curve can drive a show's content anywhere in that fader's range (up to 1.0 while the live fader sits at 0), as a recorded LFO could; the live Master and the safety zone still come after it.
- Handing fader 1's curve back (§7.7) takes the dimmer away, so the show can brighten up to the live level at once.
- A look chain that throws leaves the frames as they were (`[:show-look cells]`); the dimmer rides on the last look chain, so its frames are then at the live level, never above it.

`thin` keeps the first and last samples, plus every sample that a straight line between kept samples misses by more than ε **in value**, at that sample's beat (Ramer–Douglas–Peucker on the vertical distance, ε = 0.004, about half a 7-bit MIDI step; Ableton's Simplify Envelope does the same job, 25.5.4). Classic RDP's perpendicular distance would let a steep fader move hide a larger error, against invariant 14 (the steep row: 0.05 in value, 0.003 perpendicular). All rows are checked by probe `review-pr-p_tables.clj`:

| samples | points |
|---|---|
| `[[0 0.5] [1 0.5] [2 0.5]]` | `[[0 0.5] [2 0.5]]` |
| `[[0 0.0] [1 0.25] [2 0.5] [3 0.75] [4 1.0]]` | `[[0 0.0] [4 1.0]]` |
| `[[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]]` | all four (the jump) |
| `[[0 0.5] [1 0.502] [2 0.5]]` | `[[0 0.5] [2 0.5]]` (within ε) |
| `[[0 0.5] [1 0.505] [2 0.5]]` | all three (0.005 > ε) |
| `[[0 0.0] [0.0333 0.55] [0.0667 1.0]]` (a fader thrown in two ticks at 120 BPM) | all three |
| `[[0 0.3]]` | `[[0 0.3]]` |

### 7.7 Overrides (Ableton 25.4: "moving a control overrides its automation until Re-Enable")

An override hands a playing show's look and bed, or one fader's curve, back to the live vibe and faders (Q-P1, answered 2026-12-03).

| What happens | That show's overrides after it |
|---|---|
| a playing show S automates `:slider-1` (anywhere in it), and the fader moves more than 0.02 from where it was when S began (the ref is taken at S's first tick, not when its curve first plays), or since the last Re-Enable (P2); refs are per show (`:refs {show-key {slot v}}`), and a slot with no value then takes its first one as its ref | `#{:slider-1}` |
| a pass records `:slider-1` on S (P2) | slot 1 is never overridden while the pass runs; when it ends, slot 1 is cleared |
| an operator input while S plays its look or bed: a FLASH or VIBE press (not during BLACKOUT), or a vibe pad or select, from a pad or an input (#30: not HIT or ACCENT) | `#{:look}`: its look and its bed go back to the live vibe |
| an operator input while a pass records S's look or bed (a route takes `:fx` or `:vibe`; PR-R's `pass-quiet` gives `:fx?` or `:bed?` for S) | unchanged for that layer: its items are quiet, so S doesn't play it and the touch can't take it (an input still hands back the layer the pass doesn't record) |
| that pass ends | `:look` cleared, as a recorded fader slot is, so playing the take back shows the look you recorded. A pass that recorded neither layer clears nothing |
| auto-advance, release-all, the watchdog, BLACKOUT or its release, a press the engine ignores during BLACKOUT, or a recorded `:blackout` item | unchanged: BLACKOUT's restart is no new run (the run keeps its id, and while a session records it resets no clock at all: 02 §4's `:keep :all`), and its release brings back what was there |
| Re-Enable Automation (the "Back to show" button) | `#{}` for every show |
| S starts again: a new run, or a new chase episode (Ableton: "relaunching a clip") | `#{}` |
| S stops | its entry is dropped. With nothing playing over them, the live vibe's look and bed are back: stopping the show gives the vibe back |
| New or Open | `[:playback]` is reset (`persistent.clj:315`), so no show plays and every entry is dropped |

A pass that records only voices hands the show's look back at its first FLASH or VIBE press, as any such input does. A pass that records VIBE (its bed) but not the look also clears `:look` when it ends, as one that records the look does: the bed and the look share the one override (P1's reading). Back to show, or starting the show again, gives the take its recorded look.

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
                         {:span [0.0 16.0] :session rec-1 :pass 2})
;; => [{:type :automation :name "Intensity" :slot :slider-1 :points (thin …) :timeline/start 0.0
;;      :timeline/duration 16.0 :recorded {:session rec-1 :pass 2}}]   ; :slider-2 never moved: no item, no take
;; samples are [show beat, value]; points are [own beat, value]: each sample's beat less the span's start
```

**Quantize groups for FX items.** This extends PR-Q's `with-partners` (01 §7 "Groups"). For grouping, an FX item's role is `:flash` when its `[:recorded :by]` is `:flash`, and `:vibe` when it is `:set`. It shares a group with a press of that role whose `:timeline/start` is the same double (`==`), on any track, only when their `[:recorded :session]` and `[:recorded :pass]` are equal. Press items carry `:recorded {:session :pass}` (PR-R §0). Take ids differ per track, so comparing them could join a press and an FX item from different passes (PR-T §13). Both must be on the main lane, or both on take lanes **whose takes carry the same `[:recorded :session]` and `[:recorded :pass]`** (both present), so that a copy on another lane doesn't move (01 §7, invariant 8):
- An overdub take holds copies of older content that keep their own `:recorded` (03 C-3 step 3). Without the take test, pass 2's FX item would also move pass 2's press copied onto pass 3's take.
- A Kept take, an inserted lane and a duplicated take carry no `:recorded` of a pass (§11.14), so their items join no FX group.
- Comparing an item's pass with its own take's isn't the same test: a reused take keeps the `:recorded` of the pass that made it (03 C-3 step 4), and holds later passes' items too.
- A pass that reuses a take on one track and makes a new one on another leaves its lane FX items out of their presses' groups. That only misses a group, never joins a wrong one; §11.14 asks R1 to reuse on all of a pass's tracks or none.

`with-partners` closes over both rules: an FX item brings its press, and the press brings its clip (`#{:f3}` below). Quantize keeps lengths, so a flash's FX item keeps both edges with its FLASH press. `:automation` items have no group, and Quantize never moves them, even when selected (Ableton quantizes notes, not envelopes). PR-Q's press-and-clip rule needs no change on lanes: it already asks for one `:take-id`, so an overdub take's copied press and copied clip group with each other, and never with the originals on the older take.

Fixture, grid 0.25, all from pass 2 of session `rec-1` unless named. Main lane:
- on `t-flash`, the FLASH press `p3` `[4.2, +0.9)` and its flash cue's clip `v9`;
- on `t-look`, the FX item `f3` `[4.2, +0.9)` `:by :flash`, `f4` `[8.1, +7.9)` `:by :set`, and the old look's `f1` `[0.0, +8.1)`;
- a vibe change `c1` at 8.1;
- `f7` `[4.2, +0.5)` `:by :flash`, comped in from pass 3;
- `a1` on `t-faders`.

Take lanes: the originals of `p3` and `v9`, `p3k` and `v9k`, on `t-flash`'s take `kF2`, and of `f3`, `f3k`, on `t-look`'s take `kL2`. Both takes are `:recorded {:session rec-1 :pass 2}`.

| given ids | also moved | why |
|---|---|---|
| `#{:p3}` | `:v9` (PR-Q's rule) and `:f3` | the press, its clip and the flash's FX item all start at 4.2, in pass 2. `:f3`'s original on its take lane stays: a copy on another lane |
| `#{:f3}` | `:p3`, `:v9` | the same group, from the FX item's side; `:v9` through `:p3` |
| `#{:f7}` | none | the FLASH press at 4.2, `:p3`, is from pass 2, and `:f7` is from pass 3: different passes don't group |
| `#{:c1}` | `:f4` | the vibe change and the cell it switched on. `:f1` started at 0.0, so it isn't in the group: it keeps its end at 8.1 and overlaps `:f4` (another cell) by 0.1 beat. Given `#{:c1 :f1}` with End on, `:f1`'s end lands on 8.0 too |
| `#{:f3}`, after `:p3` was moved by hand to 4.25 | none | no press starts at 4.2 any more |
| `#{:a1}` | none, and `:a1` stays where it is | automation is never quantized |
| `#{:f3k}` | `:p3k`, and `:v9k` through it | on take lanes whose takes are both pass 2's |
| `#{:f3k}`, after pass 3 overdubbed `t-flash` over `[0, 8)`: its take `kF3` (`:recorded` pass 3) holds `p3o` and `v9o`, copies of `p3` and `v9` with pass 2's `:recorded`, and the main lane's `p3` and `v9` are now their copies | `:p3k`, `:v9k` | `:p3o` has the same start, session and pass, but its take is pass 3's: an overdub copy doesn't join |
| `#{:p3o}`, in the same state | `:v9o` | PR-Q's rule, on their one take; `:f3k` doesn't join: their takes' passes differ |

### 7.9 Invariants (each is a test in §8)

1. **R-6.** A show with no press, `:fx`, `:automation` or `:blackout` item and no recorded clip renders byte for byte as before: `index` is nil, and `cue-render` gives today's context.
2. Replay writes no app state. Ticks with a show replaying write only the status paths.
3. A show's own view at a beat depends only on the show, the beat, its tempo and `:wrapped?`.
4. A show's presses reach only its own frames. Grid cues, other shows, the Map cycle, the snapshot's `:pulses`, the watchdog and auto-advance see the live view, as today.
5. Only items that play replay (PR-T): a muted track's and an unauditioned take lane's don't.
6. A recorded clip (with `[:recorded :role]`) pulses `:cue` at its origin, `start − offset`, when the origin lies inside it (`offset ≤ 0`, the origin before its end): a clip extended earlier pulses where its content starts. A cut clip (offset > 0) and a hand-made clip never do. A `:vibe` press pulses unless it has `:pulse? false`. A cue the vibe played that PR-R doesn't copy (a zone-patterned cue, a grid timeline, S-1) pulsed `:cue` live and doesn't at replay.
7. A cell's chain applies at most once to a frame, either live or from a show's look.
8. A show that plays its look gets none of the live FX set's point effects, but a cell holding a Master; the FX set's zone patterns and Map cycles still apply to it (S-1). The held flash's cells, cells switched on by hand, and the Master still reach it.
9. No FX item holds a Master effect, a zone pattern or a Map cycle when `look-effects` makes it, and `index` drops any zone-stage effect an edit put in one since. Point effects can't send light to a new place ("a point effect never does", `vibes/library.clj:176-177`), so S-1 holds.
10. **S-3.** Everything a show replays runs before the grid's point chain. With only the Master live at m, no colour channel of a show's frame is above m.
11. Nothing writes the live `[:macro slot]`. A show's fader values reach only its own content and look.
12. Neither replay nor recording writes the effects grid: `:active?` changes only as live presses change it.
13. An index is rebuilt only when the show's cue map or its playing items change.
14. `thin` keeps the first and last samples, and no sample is more than ε from the thinned curve.
15. A slot or a look that a pass records is never overridden, and its pass's end clears its override. Moving a fader hands its curve back. An operator input (§7.7) outside such a pass hands the look and the bed back. Auto-advance, release-all, the watchdog and BLACKOUT never do. Re-Enable or a new run re-enables.
16. A `:blackout` item only takes light away. While one plays at its show's beat, that show's frames are `{}`. Every other cue's and show's frames are what they would be without it, and nothing pulses for it.
17. An FX item and a press on take lanes group only when their takes carry the same `[:recorded :session]` and `[:recorded :pass]`: an overdub copy, a Kept take's or a duplicate's item never joins an FX group with the originals.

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
| `look-at`: the FX items that play at the beat | not measured | — | *unverified*: a scan of the show's FX items (tens in a show), allocating only the chains it returns |
| `dark?`, a search of the show's blackout windows | not measured | — | *unverified*, but it is one search a tick, and a dark show then skips its whole render |
| building an index from 172 presses | 113,802 | 38 µs | only when the show changes, not per tick |
| `:show-grid`: the grid's chain and zone patterns again, without the FX set | not measured | — | *unverified*: once a tick, shared by every show that plays its look; a walk of the effects grid's cells, as `get-active-global-effects` already makes each tick |
| P2's dimmer: one Intensity on 1,000 points | 319,986 | — | the scorecard's `:chain-1fx` (`scorecard.edn`), the same chain; +3.1 % of `:tick` while slot 1 is automated below 1.0, none at 1.0 |

A show that plays its look runs the look's effects in place of the live FX set's, so the cost moves rather than grows. The dimmer is the one cost that grows, and only while a curve dims. P1.6 adds the scorecard metric `:tick-show`: one 1,000-point show with 64 presses and a 2-effect look, under an FX-set cell that is in `[:vibe-runtime :fx-on]` (so `:show-grid` is forced), plus both faders automated in P2, fader 1 below 1.0. Its baseline goes in the commit that adds it. `:tick` must not move by more than 15 % (no show plays in it).

### 7.11 The frozen contract

1. **The contract doc** is NEW `docs/RECORDED_SHOWS.md`. T1 writes it with every C-1 and C-2 shape, and the code cites it. P1.1 checks §7.1's `:fx` and `:automation` shapes against it rather than creating it. Any difference is settled before P1 builds on either.
2. **Pins committed before the change**, green on the old code:
   - T1's pin, which this plan reuses: `test-resources/recorded-shows/recorded-show.edn` holds every C-1 and C-2 key, press, `:fx` and `:automation` items included, with `laser-show.state.persistent-test/recorded-show-round-trips-test`. T1 commits it first, and PR-R reuses it too.
   - `legacy-shows-test/old-shows-route-as-before-test`, which exists (golden `test/laser_show/routing/legacy_shows/golden.edn`), stays green and unchanged.

   F, `test-resources/recorded-shows/replay-show.edn` (the fixture show above), is P1's own file, for the replay tests only. P1.2 then records NEW `test-resources/recorded-shows/replay-golden.edn` once: the view and the look's cells at 0, ¼ … 16 beats. P2.1 adds the fader values to each row in the commit that adds `automation-at`, leaving the rows' other keys byte for byte. `replay-test/replay-golden-test` holds it. It pins the built code against later changes; the tables of §7 are the oracle.
3. **Version:** none (00 §7 question 1, "No"). If you answer "Yes", a show with replay items needs a file version that older builds refuse.

## 8. Tests (named test vars and fixtures)

Fixture F is `test-resources/recorded-shows/replay-show.edn`, read by path: the show of §7.3, §7.5 and §7.6, with a HIT track, a FLASH track, a Look track, a Faders track, a Dark track holding `b1` (which darkens F over `[5.0, 6.0)`), the bed clip `bd` `[0, 8)` (`[:recorded :voice] :bed`, `:timeline/offset 37.25`: open when the pass began, so it pulses no `:cue`), `:timeline/length 20.0` and a 4-beat loop that is off. F holds every item type; it is not one pass's recording (a real BLACKOUT would also have cut `f1` and `bd` at 5.0, as PR-R's tests show). The clock tests use show_clock_test's `init!` and `ticks!` (`:65-90`), with F at `[:chains :shows s1]` and the intent `[:show s1]`. Fader tests use `with-faders` (`:827-854`). Tests that edit the loop, muting or `b1` do it on F with `assoc-in`.

**P1**
- `laser-show.state.persistent-test/recorded-show-round-trips-test`: T1's pin on `recorded-show.edn` (§7.11), reused. It stays green, and P1.1 checks that its `:fx` and `:automation` items match §7.1 and that it holds a `:vibe` press with `:pulse? false` (§11.12).
- `laser-show.timeline.replay-test` (NEW):
  - `old-show-has-no-index-test`
  - `pulses-at-a-beat-test` (§7.3's first table)
  - `pulses-at-matches-live-stamps-test`: seeded random shows with no loop, each source's presses stamped through `pulses/stamp` at their beats and read with `pulses/view`, equal `pulses-at` at random beats (the probe's sweep; `REPLAY_FUZZ_SEED`, `REPLAY_FUZZ_SEEDS`, failures shrunk with `walk/shrink`)
  - `continued-holds-and-unpulsed-vibe-changes-test` (§7.3's rules and its continued-hold table: no count and no `:recent` for a continued hold, ages from the press it continues or from its own start; no `:vibe` pulse for `:pulse? false`, and one for a `:from nil` change without it)
  - `loop-seam-test` (§7.3's loop table, the press before the loop, and a loop switched off after a wrap)
  - `only-playing-items-replay-test` (a muted track, a take lane, an auditioned lane, and a `:pass` with `:fx?`, `:bed?` and `:blackout?`; a muted track's `:blackout` item darkens nothing)
  - `cue-pulses-come-from-recorded-origins-test` (`v1` pulses at 1.0 and `v2` at 3.0; `v3`, `h1` and `bd` don't)
  - `a-clip-extended-earlier-pulses-at-its-origin-test` (§7.3's 2.75 and 3.2 rows: `v2`, offset −0.5, pulses at 3.0, not at its start 2.5; split at 2.75, only the half holding 3.0 pulses; with its end dragged back to 3.0, it pulses nothing)
  - `look-at-a-beat-test` (§7.5)
  - `look-effects-leave-out-the-master-and-the-zone-stage-test`, and `index-drops-zone-stage-effects-from-fx-items-test` (an FX item edited to hold a Zone hop plays its point effects only)
  - `fx-items-from-look-changes-test` (§7.8)
  - `replay-golden-test`
- `laser-show.timeline.model-test/an-fx-item-moves-with-its-press-test`: §7.8's groups table, on Q1's `with-partners`, the different-pass, take-lane and overdub rows included.
- `laser-show.animation.pulses-test/join-views-test` (§7.4).
- `laser-show.animation.cue-timing-test/a-wrap-marks-the-run-test` and `seek-and-restart-forget-the-wrap-test` (and a `{:keep :all}` restart, which resets nothing, keeps it: `show-time-test`, beside R1's `blackout-restart-resets-no-clock-test`).
- `laser-show.animation.show-time-test/an-index-is-built-once-per-show-version-test` and `a-new-run-clears-its-overrides-test`.
- `laser-show.services.frame-service-test/show-look-runs-between-the-zone-stage-and-the-grid-test`: with a Swap zone pattern, a look and a grid Scale, it checks their order.
- `laser-show.services.show-clock-test`:
  - `show-presses-reach-only-the-show-test`: a grid cue beside F, both with a HIT punch.
  - `a-grid-reaction-follows-show-presses-on-the-show-only-test`
  - `live-press-still-reaches-a-show-test`
  - `snapshot-pulses-stay-live-test`: the pads and the watchdog.
  - `a-seek-replays-as-playing-there-test`: F sought to 4.5 and F played to 4.5 draw the same frames; in a loop, the seek's view is the first time round's.
  - `show-look-keeps-the-fx-set-off-its-frames-test`: the FX set's Scale stays off F's frames, its Zone hop (`[5 5]`) stays on them, and a grid cue beside F gets both; `a-live-zone-hop-still-narrows-a-replayed-show-test` (P1 review, S-1).
  - `held-flash-reaches-a-show-that-plays-its-look-test`
  - `a-cell-applies-once-to-a-frame-test`
  - `live-master-caps-a-replayed-show-test` (S-3: live Master 0.3, F's look with an Intensity at 3.0; again with the Master's cell in the FX set, which switched it on)
  - `replay-writes-only-the-status-test`: `watch-writes`, 2 s of F, as `:609-621`.
  - `an-operator-input-hands-the-look-back-test`: a FLASH press from a pad (a HIT first hands nothing back, #30), then (after Re-Enable) a vibe select, each hand F's look and bed back to the live vibe until Re-Enable or a new run. Stopping F gives the vibe back too.
  - `auto-advance-and-blackout-dont-hand-the-look-back-test`: auto-advance, release-all, the watchdog's release, and BLACKOUT with its release all leave F's look and bed on. After BLACKOUT's release, what was there before is there again.
  - `a-pass-recording-the-look-leaves-it-on-test`: F plays while PR-R's `pass-quiet` gives `{:fx? true}` for it, a HIT press and a VIBE tap come during the pass (they hand back F's recorded bed, which the pass doesn't record), and the pass ends. F then plays its recorded look and bed with the FX set off its frames, and `[:playback :automation]` holds no `:look` for it.
  - `a-recorded-bed-keeps-the-live-bed-off-test` (Q-R10 A, §11.9): F with a bed clip plays beside a live bed run. The snapshot's `:cues` lack the live bed while its run keeps its position. An operator press brings the bed back, and Back to show takes it off again.
  - `a-recorded-blackout-darkens-its-show-test` (§7.5's table): F's `:zone-frames` are `{}` inside `b1` and as without it outside; its view and the snapshot's `:pulses` are as without it.
  - `a-recorded-blackout-leaves-other-cues-lit-test`: a grid cue and a second show play beside F. During `b1`, their frames equal those of the same ticks with `b1` taken out of F.
- `laser-show.events.handlers.vibes-test/an-operator-press-writes-the-look-touch-test`: a FLASH or VIBE press from a pad or an input, and a select (during BLACKOUT too), write it. A HIT or ACCENT press, a release, release-all, auto-advance, the watchdog's release, BLACKOUT, and a press during BLACKOUT don't.
- `laser-show.events.timing-handlers-test/re-enable-writes-its-request-test` (NEW): `:automation/re-enable` writes a new `[:playback :requests :re-enable]` id and nothing in a document root.
- `laser-show.routing.legacy-shows-test/old-shows-route-as-before-test` and `the-contact-sheet-plays-a-cue-as-the-show-clock-does-test`: unchanged and green.
- TestFX `laser-show.ui-test.perform-test/re-enable-automation-button-test` (NEW): F plays and is ticked by hand. A HIT press lights `#re-enable-automation`, which reads "Back to show", and a click clears it (`ui/wait-for!`).
- `laser-show.perf.scorecard-test/allocation-scorecard-test`: gains `:tick-show`; `:tick` is unchanged.

**P2**
- `laser-show.timeline.replay-test/automation-at-a-beat-test` (§7.6, the equal-start tie included), `thin-test` (§7.6's table), `thin-keeps-every-sample-within-epsilon-test` (seeded fader moves, steep ones included: every sample within ε in value of the thinned curve, `REPLAY_FUZZ_SEED`), `automation-items-from-samples-test` (§7.8: own beats, `:recorded {:session :pass}`, no item for a fader that didn't move), and `a-cut-item-reads-from-its-offset-test`.
- `laser-show.timeline.model-test/quantize-never-moves-automation-test`: selected or not, at amount 1 or 0.5, with or without `:pass`.
- `laser-show.services.show-clock-test`:
  - `fader-automation-dims-the-show-test` (§7.6's dimmer table, the handed-back look's row included: the dimmer runs without a look, and not at 1.0)
  - `morph-automation-reaches-the-look-test`
  - `live-master-caps-fader-automation-test` (S-3, §7.6's third row)
  - `moving-a-fader-overrides-its-automation-test`, using `cc!` and `learn!` (`:863-876`) as the input mapper's fixtures do; two shows that began at different fader values each keep their own ref
  - `re-enable-restores-automation-test`
  - `a-recorded-slot-is-never-overridden-test`
  - `live-slots-are-never-written-test`: the input store and `:faders` are as before.
- TestFX `laser-show.ui-test.perform-test/meter-says-the-show-value-test`: as `meters-follow-the-store-and-say-not-wired-test` (`perform_test.clj:453`).

**Frames:**
- P1.6: contact sheets before (`426648c2`) and after, of `legacy_shows/timeline.edn`'s show (unchanged) and of F (clips only before; reactions and the look after), with `cue-sheet!`.
- P2.4: F with automation, before and after.
- The as-built notes name every PNG: four for P1, two for P2.

## 9. Out of scope / alternatives considered

- **Writing `[:playback :pulses]` from the clock:** each replayed press would be an app-state write through the report path, up to 250 ms late, and every cue would react to it. Rejected (R-3, timing, reach).
- **A show's presses joined everywhere**, as if pressed live (§13 Q-P2 B): a show's HIT would punch grid cues and other shows, flash the pads, and leave a held FLASH for the watchdog. Rejected.
- **Stateful stamps per show run**, like `pulses/stamp`: counts would grow across loops and depend on where playback began, and a seek would have to replay the history. A function of the beat is deterministic and seeks for free.
- **Switching live cells from the show** (Ableton's single device): the clock would write the grid and change every cue's look, not the show's. An edited or moved cell would change every show. The engine's ownership of `:fx-on` would fight it, and a switched cell lands in the grid chain in map order, possibly after the Master (S-3). Rejected.
- **FX items that name a cell instead of copying it:** not self-contained, since editing a cell would change every recorded show. Rejected, as D-1 copies cues into clips for the same reason.
- **The live look on top of a show's**, with a shared cell applied once (Q-P1 B) or twice (Q-P1 C): auditioning right after a pass would mix today's vibe into the recorded look.
- **A recorded BLACKOUT darkening the live output**, as BLACKOUT does live: a show would then turn off every other cue and show. It darkens only its own frames (§7.5), as a show's presses stay on its own frames (Q-P2 A).
- **Fader curves as track envelopes:** comping and splitting would need a second mechanism beside PR-T's items. An item with `:timeline/offset` splits for free.
- **Writing the tick's live `[:macro slot]` from a show's curve:** the live Master and every grid cue would follow the show (S-3). Rejected.
- **Copying the Master into the look:** it would dim twice, or stand in for the live one. Rejected. Fader 1's curve becomes the show's own dimmer instead.
- **Recording each press's live count**, so a Step starts where it was: that needs the clock's stamps in the capture. Rejected; §7.4 says what a Step does instead.
- **Looking back across a loop seam always**, which shows a phantom tail the first time round, or **never**, which cuts every decay at the seam: chosen is after the first wrap.
- **Running FX items on the global clock at replay:** their LFOs would land at a different phase in every session. The show's clock plus `:fx/beat-offset` lands them as recorded.
- **Inferring a vibe change's pulse from `:from nil`** (the contract before the review): the session's first VIBE tap or select pulses from no vibe, `reconcile`'s change after a removed vibe doesn't, and a select in the dark would need a search of the show's `:blackout` items, which a mute or a comp can separate from it. The capture sees the pulse, so it writes `:pulse? false` (§11.12).
- **Taking the FX set's zone patterns off a show that plays its look**, with its point effects (this plan until the P1 review): not taken, for S-1 (§14, the integrator's call). A show recorded under a Zone hop replayed on all its zones at once, so a replayed show reached more places than live. They stay on its frames, as on every cue's; replaying recorded ones waits for P3 (Q-P3).
- **FX groups on take lanes by the items alone** (the rule before the review): an overdub take's copies keep their pass and would join the originals. **By each item against its own take** (an item whose pass isn't its take's joins nothing): a reused take holds later passes' items, which would all lose their groups.
- **Out of scope:** zone patterns and Map cycles in a look (P3, Q-P3); replaying zone-map and pattern pads (Q-P4); a show's presses on live voices during a pass (they see the live view; written into the show, they get its presses).

**Replace or refactor (rule 12):** refactor in place. `render-cue`'s assembly moves to `frame-service/cue-render`, called by the clock and by the contact sheet, and `point-effects` moves to `animation.effects`. Nothing is replaced.

## 10. Phases and lanes

**P1. Presses and the look.** Size L (about 900 lines with tests). Branch `performance-recording/p1`. Needs R1 and T1.
1. P1.1: fixture F. T1's `recorded-show-round-trips-test` and the legacy golden stay green, and §7.1's `:fx` and `:automation` shapes are checked against `docs/RECORDED_SHOWS.md`.
2. P1.2: the replay index (`:pulse? false` left out, FX items' effects through `point-effects`), `pulses-at`, `join-views` and `:wrapped?` (pure), and the replay golden.
3. P1.3: `frame-service/cue-render` as a pure refactor (the legacy tests and the contact sheet test stay green), then the `index-replays` stage. Presses replay end to end.
4. P1.4: the look: `look-effects`, `fx-items`, `look-at`, the frame stage, `:show-grid` (the FX set's point effects left out, its zone patterns kept, a Master kept), a cell applied once, S-3, FX items in Quantize groups (`with-partners`, the take test), and a recorded BLACKOUT (`dark?`).
5. P1.5: the operator's hand-back (`:look-touch` from every operator press and select), the requests, the live bed kept off (Q-R10 A), the status copy and the Back to show button.
6. P1.6: `:tick-show`, the contact sheets and the as-built note.

*Done when:* every P1 test in §8 is green, and `REPLAY_FUZZ_SEEDS=200` passes; the legacy-shows tests are unchanged; `:tick` is within ±15 % and `:tick-show` is recorded; kondo, the reflection check and the docs test are clean; and the four sheets are named.

**P2. Fader automation.** Size M (about 600 lines). Branch `performance-recording/p2`. Needs P1, and R1's per-tick capture (§12).
1. P2.1: `thin`, `automation-items` and `automation-at`, and `quantize-items` leaving automation alone.
2. P2.2: the show's input values and its dimmer.
3. P2.3: fader overrides (the stage, the recorded-slot exemption) and the meters.
4. P2.4: `:tick-show` with automation, the sheets and the as-built note.

*Done when:* every P2 test in §8 is green, and so are the P1 tests and the scorecard.

**P3. Zone reactions in a look.** Future: needs your yes (Q-P3). An FX item could keep zone patterns and Map cycles, re-checked at replay against `library/audience-fx?` (`vibes/library.clj:173-180`), as the engine checks them live, and against the audience rule as the zones revisions leave it (their ZV2 and ZV4b change it).

**Lanes:** one agent, P1 and then P2. The files it shares are `show_time.clj` and `show_clock.clj` with PR-R (R1 lands first) and `frame_service.clj` with PR-T (T1 lands first). P1.3's `cue-render` refactor merges before PR-T's later frame changes if they run at the same time. No `^:timing` test is added.

**The zones revisions** (`plans/2026-12-03-zones-revisions.md`, being built in another worktree) change nothing here. FX items hold point effects only and zone reactions are out (Q-P3), so neither ZV1's halves nor ZV2's zones past the lanes reach a look; a recorded clip's zone that now goes nowhere only takes light away. ZV1 rewrites `map-frames-once`'s docstring in `frame_service.clj`, which the look reuses through `apply-global-effects-once`: a merge of text, not of code.

## 11. Contract changes proposed (against 00 §4 and §5)

Items 1–11 are folded into 00 (2026-12-03). Items 12–15 are the review's (2026-12-03), folded into 00, 02 and 02a since and built (§16).

1. **C-2, presses.** `:role` is the pulse source a press item replays: `:hit`, `:accent`, `:flash` (held for its duration) or **`:vibe`, a vibe change** (a VIBE tap, a select or an auto-advance), with the minimum length. A `:cue` pulse comes from a recorded clip's origin, when it lies inside the clip (§7.1, §7.3); it isn't an item. *For PR-R:* write `:vibe` items at changes, not at VIBE pad presses. Keep `:recorded` on main-lane copies.
2. **C-2, `:fx`:** the shape in §7.1. FX items move, cut and quantize like clips, and join the group of the press that switched them on (§7.8). A cut keeps `:fx/cell` and `:fx/beat-offset`.
3. **C-2, `:automation`** (§7.1): split and comped with `:timeline/offset`, drawn as a curve, in no group, never quantized.
4. **C-2's wording:** `:press`, `:fx`, `:automation` (and PR-R's `:blackout`) items make no light of their own; the last three change the light of the show they are in.
5. **S-3, rewritten as a rule about structure:** *"Everything a show replays runs inside its own render, before the live effects grid. The live grid, the Master in it, applies to a show's frames as to any cue's, with the live faders."* The grid's chain is in map order (probe v24), so another live cell's Intensity can follow the Master today: a live issue (00 §8 F-1), not this plan's.
6. **C-5 item 1, made exact:** §12's PR-R list. The look is what the engine switched on (`:fx-on`, the flash's `:fx-on`), not the vibe's `:fx` list.
7. **C-6:** PR-P's session state is `[:playback :automation]` and the requests `[:playback :requests :re-enable]` and `[:playback :requests :look-touch]`. There's no new domain.
8. **C-1:** a track's `:record` input (PR-R) gains `:fx` (the look) and `:fader-1` and `:fader-2` (Automation Arm, Q-P5).
9. **New rule R-8:** *"A cell applies at most once to a frame. While a show plays, its own look keeps the live FX set's point effects off its frames (its zone patterns stay: S-1), and its recorded bed keeps the live bed off the lasers, until the operator's input hands them back (§7.7)."* The bed half follows Q-R10 A (2026-12-03), and PR-P builds it beside the look:
   - **Where:** the live bed is its own cue run, the voice `[:vibe-runtime :voices :bed]` (`state/domains.clj:132-133`), not part of a show's frames. So the filter is in `show-time/active-runs` (`:476-500`). It leaves out the entry whose `:run` is that voice's run while a playing show has a playing bed clip (`[:recorded :voice] :bed`, the index's `:bed?`, §7.2) and the show's `:look` isn't overridden. Only the run's frames go: the run keeps its position, so the bed comes back in time.
   - **The override** is the look's. An operator input sets `:look` (§7.7), which lets the live bed back with the live FX set. While a pass records the bed, the show's bed clips are quiet (`:bed?`), so there is nothing for an input to take, and the pass's end clears `:look`. Back to show (Re-Enable) clears `:look`, so the show's recorded bed plays alone again.
   - **Test:** `show-clock-test/a-recorded-bed-keeps-the-live-bed-off-test` (§8).
10. **§6:** P1 includes the look override and Re-Enable. P3 is added as Future.
11. **C-2, PR-R's new `:blackout` item:** PR-P replays it as its own show's dark only (§7.5, invariant 16). It pulses nothing and is no operator input.
12. **C-2, a vibe change's pulse is recorded:** `:press {:to :from :src :pulse? false}` on a vibe change that pulsed nothing live; replay pulses every other `:vibe` press (§7.3). `:from nil` can't decide it (§1.1). *For PR-R:* the `:vibe-change` entry records whether `[:playback :pulses :vibe :id]` went up in the same event, and the press item made from it gets `:pulse? false` when it didn't. *Edits:* 00 C-2 (the `:vibe` press example, and "except the first" in "What a recorded show replays" becomes "except one with `:pulse? false`"); 02 §0, §12 d and §13's PR-P bullet (no more "none when `:from` is nil, nor inside a `:blackout` item"); 02a §2's `:vibe-change` row and §5's; T1's `recorded-show.edn` holds one such press.
13. **C-3, an overdub copies only what you heard:** the layers a pass quiets in either mode (FX items while `:fx?`, a slot's curves, bed clips while `:bed?`, `:blackout` items while `:blackout?`, 02 §11) weren't heard. Step 3 shouldn't copy them into the take; they should go as in `:replace` (step 5 keeps the unbacked ones in a Kept take first). Copied, the old look would stack on the new one, and two curves would play on one slot. *Edits:* 03 C-3 steps 3 and 5 and §8.2, 00 C-3 item 3.
14. **Lane FX groups need takes that line up** (§7.8): R1 reuses takes in a pass only when every recorded track's `reusable-take` carries the same `[:recorded :session]` and `[:recorded :pass]`, and otherwise makes a new take on each (02 §7.2's write, 03 §13's "Choose the take"); `:duplicate-take` gives its new take no `:recorded` (03 §7); 01 §7's groups paragraph and 00 C-4 name the take test. PR-Q's press-and-clip rule doesn't change.
15. **Shapes:** an automation item's `:recorded` is `{:session :pass}`, and `automation-items` takes `{:span :session :pass}` (02a §5's row passes `{:span :pass}`); `fx-items`' changes carry `:vibe-name` (02a §5's row names only `:vibe`); 00 C-7's `:pass` gains `:blackout?`, as 02 §4 and 03 C-2 have it.

## 12. Requirements on other plans

**PR-R: the capture path (00 C-5)**
1. **Look changes.** After every event during a pass, diff the look set: the cells in `[:vibe-runtime :fx-on]` and in the flash's `:fx-on` that are `:active?`. Each cell that joins is on at the event's beat (R-2), with its chain as it is then. Each cell that leaves is off. The beat is the same double as the press item or vibe change the same event writes (01 §11 F), so they stay one Quantize group (§7.8). At the pass start, every cell in the set is already on, at the pass's first beat. This covers HIT, FLASH, VIBE, select, auto-advance, release-all, the watchdog, a vibe edit's `reconcile` (`events/handlers/vibes.clj:124-132`), a hand toggle (`:effects/toggle-cell`) and BLACKOUT.
2. **Faders** (P2). Once a tick, on the clock thread, take `(:faders inputs)` (`show_clock.clj:283-285`) for each slot an armed track records, with the recording show's beat in that tick. Keep a sample only when its value changes by more than 1e-6, plus the first and the last. For slot 1, sample 1.0 while no Master is on (`faders/master-at`'s cell isn't `:active?`). Samples go in the pass's runtime buffer, never app state.
3. **The offset:** `(global beats − show beats)` at the pass start, for `:fx/beat-offset`.
4. **When a pass ends,** `replay/fx-items` and `replay/automation-items` (§7.8) make the items, and they go through `add-take` with the pass's span. `fx-items` takes each change with its own `:vibe` and `:vibe-name`, since a pass can change vibes (02a §5), and the opts `{:span :beat-offset :session :pass}`; `automation-items` takes `{:span :session :pass}`. A fader that didn't move makes no take on its track, so its earlier curve stays (Ableton records only controls you change, 25.1).
5. **Track inputs:** `:fx`, `:fader-1` and `:fader-2` (C-1's `:record`).
6. **While a pass records a show's look or a slot,** that show doesn't play its look items, or its curve for that slot. The live FX set and the live fader drive its frames, so you see what you record. Expose that as part of the one "which items play" predicate (below).
7. Voice clips keep `:recorded`. Press items carry `:recorded {:session :pass}`, which §7.8's groups compare. `:vibe` press items are written at vibe changes, with `:press {:from nil}` for the show's first vibe, and `:pulse? false` on one that pulsed nothing live (§11.12). A hold carried into the next pass is `:press {:continued? true}` (§7.3).
8. Takes line up across a pass's tracks (§11.14), so lane FX items group with their presses.

**PR-T**
1. A pure `playing-items [cue {:audition … :pass …}]` (or one with this meaning): the main lane plus an auditioned lane, not on muted tracks, minus what a pass mutes (PR-R 6). The render and `replay/index` both use it, plus a small value that changes when its result does, for the index's cache key.
2. Split, comp and trim keep an item's content in place through `:timeline/offset`, for automation items too (`trim-start`, `model.clj:259-265`, doesn't today), whose offset never goes below 0. Copies keep `:recorded`, `:fx/cell`, `:fx/beat-offset`, `:slot` and `:points`.
3. The editor draws `:fx` items as named bars and `:automation` items as curves, and lists them among the items whose readers must know about them (C-2).
4. An overdub takes only what was heard (§11.13), and a duplicated take carries no `:recorded` (§11.14).

**PR-Q**
1. Quantize moves `:press` and `:fx` items as it moves clips. `with-partners` groups an FX item with the press that switched it on (§7.8, the take test included); P1.4 adds that case to Q1's function, with a test in `model-test`. `quantize-items` never moves an `:automation` item, selected or not.
2. Record Quantization as its own undo step (01 §11 C) changes nothing here. Replay reads the items as they are at each tick, the index is rebuilt for the new cue map, and FX items move with their presses through the group rule. Nothing in this plan assumes a pass's items stay where they were written.

## 13. Questions for the owner

All answered on 2026-12-03. Q-P1 takes your change; Q-P2 to Q-P6 take their recommended answers, by this folder's rule that an unanswered question takes its ★ answer (`plans/2026-11-19-zones/10-questions.md:5`). §9 gives the reasons against the bigger options not taken.

**Q-P1. A show's recorded look and your live vibe's look**
- **Answered 2026-12-03: A, changed by you:** "if we're playing a timeline show then that should override the 'vibe' unless for some reason the operator manually turns off the timeline, or starts making inputs."
  - While a show plays, its recorded look and its recorded bed (Q-R10 A) win over the live vibe's, and stopping the show gives the vibe back.
  - An operator input hands the look and the bed back, until Back to show (Re-Enable Automation) or until the show starts again. That is a FLASH or VIBE press (not during BLACKOUT), or a vibe pad or select, from a pad or an input (narrowed by #30, below: not HIT or ACCENT; nor a hand edit to the grid, #31). Auto-advance, release-all, the watchdog and BLACKOUT don't hand them back, and BLACKOUT's release brings back what was there.
  - A fader move hands that fader's curve back. A pass that records the look doesn't hand it back (§7.7).
- Not taken: the recommended A, where only a vibe change handed the look back (you asked for any input, and for stopping the show to give the vibe back); B, both looks with a shared cell once; C, both with a shared cell twice (§9).
- **A concern from the review (2026-12-03), not a change:** a HIT or ACCENT press changes no look live, but here it swaps the show's whole recorded look and bed for the current vibe's, which may be another vibe, for the rest of the show. Playing along with a replayed show on HIT then loses its look at the first tap. If that isn't what you want, the hand-back could follow VIBE, a vibe pad or select and FLASH only (the inputs that change the look live), or only presses while the current vibe isn't the show's. Say if so. **Answered 2026-12-04 (00-overview §7 #30):** the hand-back follows VIBE, a vibe pad or select and FLASH only; HIT and ACCENT play their pulse over the show and hand nothing back. P1 builds it that way.

**Q-P2. Where a show's presses go:** A, as recommended: to the show's own frames (its clips, its look, and the live grid's effects on its frames), joined there with your live presses; live and recorded presses add up for a Step. Not taken: B, everywhere, as if pressed live; C, only the show's own clips and look.

**Q-P3. Zone reactions (Zone hop, chase, swap, shift) and Map cycles in a vibe's look:** A, as recommended: left out of a show's look for now; P1 replays point effects only, which can't move light to a new place (S-1), and keeps the live FX set's zone patterns and Map cycles on a show's frames (P1 review, 2026-12-04), so a replay never reaches more zones than live. Taking the live ones off a show, or replaying recorded ones, needs your yes, and P3 must add a replay-time audience check: today nothing checks an FX item against the audience at replay (`targets/cue-refs` counts none; the live rule checks the cell only when a vibe switches it on). P3 plans them, with the crowd check at replay, after your yes. Not taken: B, replay them in P1, which needs your yes under AGENTS.md "Safety Stage".

**Q-P4. Zone-map and pattern pads:** A, as recommended: not recorded or replayed, since a switch moves every cue's light, not only the show's (S-1). Not taken: B, map automation later, in a plan of its own.

**Q-P5. Automation Arm:** A, as recommended: per track, as you arm any track (PR-R's model). Not taken: B, one global Automation Arm button, as in Ableton (25.1).

**Q-P6. Replaying fader 1 (Intensity):** A, as recommended: the show dims its own frames as recorded, under the live Master, two dimmers in series (live 0.5 × recorded 0.8 gives 0.4). Not taken: B, the lower of the two; C, fader 2 only.

## 14. As built (P1)

On `performance-recording/p1`, on top of Q1–Q3, T1 and R1 (`7e261051`), 2026-12-04, macOS arm64:

| Step | Commit | What |
|---|---|---|
| P1.1 | `6def9371` | fixture F (`test-resources/recorded-shows/replay-show.edn`); `persistent-test/recorded-show-holds-the-replay-shapes-test` checks T1's fixture's `:fx` and `:automation` items against §7.1 and that `docs/RECORDED_SHOWS.md` names their keys and `:pulse? false` (no difference found) |
| P1.2 | `80e62a3c` | NEW `laser-show.timeline.replay` (`index`, `pulses-at`, `look?`, `look-at`, `look-ctx`, `dark?`, `look-effects`, `fx-items`), `pulses/join-views` and `with-any`, a run's `:wrapped?` (`update-cue-timing`; `seek` and `reset-cue-timing` forget it), `effects/point-effects` (moved), `faders/master-effect?` and `holds-master?`; `replay-test` with the golden `replay-golden.edn` |
| P1.3 | `b06e99c2` | `frame-service/cue-render`, called by `show-clock`'s `render-cue` and the contact sheet's `render`; show time's `index-replays` stage (after R1's step) and `:replay` on a show's entry; `show-clock-replay-test`'s press tests |
| P1.4 | `de6e894b` | `:show-grid`, `show-grid`, the `except` arity, `:show-look` between the zone stage and the grid's chain, `:dark?`; `with-partners`' FX groups; R1's pass writes the look's FX items |
| P1.5 | `b4a9da41` | `:look-touch` and `:re-enable` (show time's request kinds), the overrides, the live bed kept off (`active-runs`), `:automation/re-enable`, `[:playback :automation]` and its status copy, `subs/automation-overridden?`, Back to show (`#re-enable-automation`) |
| P1.6 | `ba071dae` | the scorecard's `:tick-show` and its baseline; the render skips items with no light of their own |
| fix | `0c881dd0` | the `:look-touch` request's id is the event's time and a count, not a random uuid, so the vibe handler stays deterministic (the full suite's `engine-fuzz-test` invariant 11 failed seeds 7, 4242 and 20261118 on the random id) |

**Results.** Full unit suite, first run on `ba071dae`: 2,817 tests, 3 failures, all `vibes.engine-fuzz-test` invariant 11 (above), fixed in `0c881dd0`; again on `0c881dd0`: 2,817 tests, 673,166 assertions, 0 failures. Full headless UI suite on `0c881dd0`: 515 tests, 3,474 assertions, 0 failures. `REPLAY_FUZZ_SEEDS=200` (`pulses-at-matches-live-stamps-test`): green, before and after the clock steps. Kondo clean, reflection at its baseline (nothing raised or lowered), the docs test green. T1's pins (`takes-pin-test`, `recorded-show-round-trips-test`), `legacy-shows-test` (both tests) and R1's walks at their default seeds stayed green at every step; no safety-list file was touched.

**Scorecard** (bytes per call, escape analysis off, macOS arm64): NEW `:tick-show` 1,750,357, its baseline (§7.10's show: a 1,000-point clip, 64 HIT presses a beat apart, two FX items, under a four-effect FX set in `[:vibe-runtime :fx-on]`). `:tick` 8,250,455 → 8,251,369 (+0.0 %), `:tick-show-plain` 722,296 → 721,605, `:tick-show-takes` 742,625 → 745,357, `:tick-recording` 1,140,028 → 1,143,672; the rest unchanged. Measured once on the way, with the same tick's show and grid (not kept as metrics): without its presses and FX items the show costs 2,172,180; with its presses only, 2,321,662 before the render skipped no-light items and 2,188,741 after, so a show's presses cost +16.6 KB a tick (+0.8 %; the prototype said 20.6 KB), and its 64 press items had cost +133 KB in a render that drew nothing for them (T1's cost, since `playing-items` returns them); with its look too, 1,750,357: the look's two effects run in place of the FX set's four (§7.10, "the cost moves rather than grows"). `pulses-at` of that show alone is 6.4 KB a call and `join-views` 5.5 KB (a probe, `ThreadMXBean`, escape analysis off). No timing claim.

**Contact sheets** (`probes/p1_sheets.clj`, into `debug-output/`): `p1-timeline-before.png` and `p1-timeline-after.png`, `legacy_shows/timeline.edn`'s first timeline cue: the same bytes. `p1-f-before.png` and `p1-f-after.png`, F under a live grid (the Master on, the FX set's Spin [0 1] and Zone hop [5 5], a Rainbow [6 0] by hand), beats 0 to 16. Before (the tree before P1.3, which plays F's clips only): the Zone hop puts every frame on Laser 1, the Spin turns the bed's wave, no punch. After (`de6e894b`, superseded by the review's sheet below): F's look kept the Spin and the Zone hop off its frames (all three lasers drew it, the wave stood still), F's HITs at 1.0 and 3.0 punch its circle through f1's Scale (and the Laser 2 sent row shows its safety zone clipping the bigger circle), b1 darkens 5.5, f2's and f4's hues tint 8 to 13 under the live Rainbow, and nothing draws at 16 in both.

**Changed from the plan, and why:**
- **#30**: only a FLASH or VIBE press (outside BLACKOUT) and a vibe select write `:look-touch`; HIT and ACCENT play their pulse and hand nothing back (`vibes-test/an-operator-press-writes-the-look-touch-test`). A select hands back during BLACKOUT too (it changes the vibe whose look comes back at the release); a press the engine ignores there doesn't.
- In one tick, Re-Enable is applied after a touch (`request-kinds` order), so Back to show wins a tie.
- One override key, `:look`, covers the look and the bed. A touch takes it only from a show whose index plays a look or a bed (layers a pass records are quiet in it); a pass that recorded either layer clears `:look` when its pass number changes (a wrap included).
- `look-at` groups chains by `:fx/beat-offset` and gives each its `:cells`; an error is reported under `[:show-look cells]`.
- FX groups (`with-partners` with the show's tracks) apply to Quantize, moves in time, duplicate and delete; a move to another track (`:to-track`, `:set-clip-track`) takes the press and its clips but leaves an FX item on its own track. Without tracks, an FX item on a take lane joins nothing.
- P1 wires §12's PR-R 1, 3 and 4 itself, as R1 left them: `:fx` is a Records ▸ role ("Look", not among Add performance tracks' five), a session starts with the look it records (`recording/look-entries`), the carry holds the look's open cells, and `pass-takes` makes the FX items with `replay/fx-items`, each from its `:cause`'s stamp (R-2) (`recording-test/pass-takes-make-fx-items-test`).
- The clock tests are in NEW `laser-show.services.show-clock-replay-test`, not `show-clock-test` (1,469 lines already), with §8's names, plus `the-handed-back-look-is-the-live-grid-test` and `an-fx-items-zone-pattern-never-plays-at-replay-test` (T1's review: `cue-refs` counts no FX item, and nothing checks one against the audience at replay; its pattern, which the live rule refuses in its cell, is dropped by the index, so F's frames stay where its clips draw. P3 must add a replay-time audience check before a look may hold a zone pattern). `seek-and-restart-forget-the-wrap-test` is in `cue-timing-test`, and `show-time-test/a-keep-all-restart-keeps-the-wrap-test` beside R1's.
- The UI test presses FLASH (#30), on a clock ticked by hand.
- The status copy is `{}` with no override, as `[:playback :automation]`'s default, so a tick writes nothing new.
- P1.3's commit also carries the request kinds and the status path (P1.5 used them).

**P1 review (2026-12-04), fixed:**
- **S-1 (the integrator's call, no widening):** a show playing its look kept the live FX set's zone patterns off its frames, so one recorded under a Zone hop replayed on all its zones at once. `show-grid` now replaces only the FX set's point effects; its zone patterns and Map cycles stay on the show's frames as on every cue's (`a-live-zone-hop-still-narrows-a-replayed-show-test`, red first). Widening them, or replaying recorded ones, waits for P3 and the owner's yes (Q-P3). Sheet `p1-f-review.png`: F's frames go to one laser at a time, the Zone hop stepping on F's own replayed HITs (Laser 1 to 0.5, Laser 2 from the HIT at 1.0, Laser 3 from 3.0), never more than one; the Spin still stays off, the punches, b1's dark at 5.5 and the hues are as before. `p1-timeline-review.png` is `p1-timeline-before.png`'s bytes.
- `replay/index` strips Masters from FX items too (`index-drops-masters-from-fx-items-test`); a dark show's frames keep `:item-points` for the editor; `get-active-global-effects`' indentation.
- FX groups: `with-partners` always gets the show's tracks; `:to-track` and `:set-clip-track` move an FX item in time with its press but never onto another track (`an-fx-item-keeps-its-track-when-its-press-changes-track-test`, red first).
- Back to show's request id is counted like `:look-touch`'s (`timing/counted-request`: the event's time and a count), and it makes no undo step nor an unsaved show (`re-enable-writes-its-request-test`); a vibe select during BLACKOUT hands the look back (tested).
- A pass that records VIBE (the bed) but not the look still clears `:look` at its end, since the two share one override (§7.7).
- Hand edits to the live look (`:effects/toggle-cell`, `:vibe/toggle-fx`) don't hand a show's look back: #30 names presses, pads and selects only. The owner kept it so on 2026-12-05 (00 §7 #31).

**Left for P2:** `automation-at`, `thin`, `automation-items`, the dimmer, fader overrides and the meters. F already holds `a1`–`a3`; nothing reads them yet.

## 15. As built (P2)

On `performance-recording/p2`, on top of P1's merge (`4e820dc7`), 2026-12-04, macOS arm64:

| Step | Commit | What |
|---|---|---|
| P2.1 | `aae05e7e` | `replay/automation-at`, `thin` (RDP on the vertical distance, ε 0.004), `automation-items`; the index's `:automation` (points as double arrays, values clamped to 0..1) and `:slots`; `recording/pass-takes` makes the curves from the pass's samples under `:fader-1`/`:fader-2` (§12 PR-R 4); the replay golden gains each row's `:faders`; `model-test/quantize-never-moves-automation-test` |
| P2.2 | `9b12869c` | `frame-service/cue-render`: the show's curves at its window beat, minus the overridden slots, in its own input values, and fader 1's as its dimmer (the last chain of `:show-look`); `show-clock`'s snapshot `:automation`; `show-clock-replay-test`'s dimmer, Morph and S-3 tests |
| P2.3 | `fb83f596` | show time's stage 8, `fader-overrides` (refs per show, the recorded-slot exemption), Re-Enable clears the refs too; the meters' "· show 80 %"; the override tests and TestFX `perform-test/meter-says-the-show-value-test` |
| P2.4 | `7ecdc098` | `:tick-show` with both curves, fader 1 below 1.0; its baseline raised |

**Results.** Full unit suite on `7ecdc098`: 2,862 tests, 673,461 assertions, 0 failures (first run). Full headless UI suite: 529 tests, 3,575 assertions, 0 failures (first run). `REPLAY_FUZZ_SEEDS=200` on `replay-test` (the live-stamps sweep and the new `thin-keeps-every-sample-within-epsilon-test`): green. Kondo clean, reflection at its baseline (nothing raised or lowered), the docs test green. No safety-list file was touched; P2.2 and P2.3 carry `Safety-reviewed` trailers.

**Scorecard** (bytes per call, escape analysis off, macOS arm64): `:tick-show` 1,749,718 (P1's show on this tree) → 2,005,965 with both curves and the dimmer running (+14.6 %, baseline raised in `7ecdc098`); the same show with fader 1's curve at 1.0 (no dimmer) counted 1,751,629, so the curves, `automation-at` and the show's input values cost +1.9 KB a tick and the dimmer +254 KB (§7.10 said +320 KB). `:tick` 8,250,455 → 8,252,177 (+0.0 %); the rest within 0.5 % of their baselines. No timing claim.

**Contact sheets** (`probes/p2_sheets.clj`, into `debug-output/`): `p2-f-before.png` and `p2-f-after.png`, F plus an FX item whose Size follows fader 2 (a Morph, cell [3 1]) under P1's live grid (the Master full, no fader learned), beats 0 to 16. Before (`4e820dc7`) the curves do nothing: every circle at full brightness and one size. After: a1 dims F to 0.75 at 2, about 0.6 at 3 and 0.5 at 4.5, a3 to 0.2 at 6.5 and 7, a1 brings it back over 8 to 11 and leaves it full from 12; a2 grows the Morph's circle from 4.5 (largest 6.5 to 11) and lets go at 12; b1's dark at 5, the HIT punch, the Zone hop's one-laser-at-a-time and the hues are as before.

**Changed from the plan, and why:**
- **Fader 1 in a show's own input values is `min(curve, live fader 1)`** (1.0 with nothing learned), not the curve: content in a show that follows fader 1 (a clip's own Intensity on it) never reads a brighter value than the live fader gives it (the parent's safety rule: a curve only dims within what the live controls allow). §7.6's third row then reads 0.3, not 1.0, under a live 0.3; the dimmer is the curve as planned. `live-master-caps-fader-automation-test` checks both. Fader 2's curve is used as is.
- P1's `live-master-caps-a-replayed-show-test` now takes F without `a1`–`a3`: its "the look brightens" and "dims rather than darkens" checks are about the look and failed once `a1` dimmed F at 2.0; its 0.3 cap and inputs are otherwise unchanged.
- A pass that records a slot drops the slot's ref as well as its override, so the ref is taken again where the fader is when the pass ends; otherwise the recording's own moves would hand the new take's curve back at once.
- The override tests set the input store with `[:config :input :macro-map]` learned, not `cc!` and `learn!` (private to `show-clock-test`): the CC-to-store path is unchanged by P2.
- An automation item with a negative `:timeline/offset` (never written: T1's trim keeps it ≥ 0) reads as offset 0.
- `automation-items` makes no item for a fader whose samples never move by more than 1e-6, so a pass that only held a fader writes no take on its track (§12 PR-R 4).
- The editor's curve drawing was already T2's (`layout/automation-points`); P2 adds none.

**Shared files with R2:** `timeline/recording.clj` (P2.1: `slot-roles`, three lines in `pass-takes` and its docstring), `animation/show_time.clj` (stage 8 and `index-replays`' refs), `services/show_clock.clj` (`render-cue`, `show-automation`, the snapshot's `:automation`). The recording handlers are untouched.

**Records ▸ Fader 1 and Fader 2** (§11 item 8, Q-P5) landed with R1's views on `performance-recording/r1-ui` (`a8fa33d7`, 2026-12-05): "Records ▸ Fader 1 and Fader 2, after Look: `recording/roles` gains `:fader-1` and `:fader-2`, which only Records ▸ reads"; P2 had left them out, so no fader could be recorded from the editor. The overlay draws a fader's curve as it records (`c1f3ac95`, 02 §16). In R1 views' round 3 (02 §16): `replay/thin`'s `thin-run` reads its points with `nth` rather than calling the vector, which boxed each index (`bf914737`): its output is the same (10,000 random runs; the golden and `thin-keeps-every-sample-within-epsilon-test` green), and it allocates 36,603 bytes for 519 samples where it took 99,339, 2,831,221 for 36,000 where it took 9,308,077 (a probe, escape analysis off, Apple M1 with no other busy JVM). `recording/pass-spans` gives the curves too, so the overlay's fold and `pass-takes` are compared on the fader roles.

**Left:** P3 (Q-P3). Nothing of P2.

## 16. After the audit (2026-12-05)

A read-only completeness audit of P1 and P2 against this plan (7 gaps, 1 user-visible), fixed on `performance-recording/gaps` (base `69c04589`), macOS arm64, other agents' JVMs on the machine:

| Gap | Commit | What |
|---|---|---|
| P #1, Back to show isn't lit | `649ef673` | `css/vibes.clj` styles `.button.vibe-back-to-show` as the header's AUTO and SHOW LOCK, from theme colours, and `.vibe-back-to-show-lit` orange: §4's "lit while handed back" had been only enabled. `perform-test/re-enable-automation-button-test` checks the lit background differs from the unlit one and is the unlit one again after the click; red first (it timed out waiting for the fills to change); looked at headless |
| P #2, the BLACKOUT test checks less | `69dda4a0` | `auto-advance-and-blackout-dont-hand-the-look-back-test` also hands F's look back with a FLASH, then checks `{k1 #{:look}}` survives BLACKOUT and its release and reaches the status copy (§7.7). Tried: BLACKOUT's stop letting go of F's intent fails the new checks; the old half stays green on it |
| P #3, §7.8's End row | `0da4eeb5` | `an-fx-item-moves-with-its-press-test` quantizes `#{:c1 :f1}` with End on: `:f1` ends on 8.0, `:c1` and `:f4` start there. Tried: `quantize-item` not trimming an `:fx` item's end fails it |
| P #4-#6, stale text | the docs commit | Start here, the review's summary and §11's intro say §11.12-§11.15 are folded in and built; §9's bullet is the alternative not taken since S-1 (taking the zone patterns off); §7.2's index is the built one (`:wrap-ends`, each source's `:holds`, `:order`, `:xs`/`:vs`, show time's `:pass-n`) |
| P #7, docstrings | `1faba1a8` | the snapshot's `:automation` (`show_time.clj`), Back to show's fader curves (`events/handlers/timing.clj`), `[:show-look cells]` in `backend/output_errors.clj` |

**The bad-values sweep** (`b953c3d5`, AGENTS.md "a new saved field goes into its fixture"): `open-sweep-test` folded every item of a show into one shape, so of F's press, FX, BLACKOUT and automation items only the last one's numbers were made bad. Each element with a `:type` now keeps it and its lane in the shape, and the sweep also opens T1's `recorded-show.edn` (takes and spans, lane items, copies, offsets). 93 leaves become 153, each made `##NaN`, `##Inf`, text and nil: no tick throws, so no code changed.

**Tests**, focused: `show-clock-replay-test` (27), `model-test` (63), headless `ui-test.perform-test` (26), `open-sweep-test`, the docs test: green. Kondo clean at warning level. Nothing on the safety list was touched. Left: the integrator's full suites and sweeps; P3 waits for Q-P3 as before.


**After the review (2026-12-05):** nit 9, `3774d2e1`: `auto-advance-and-blackout-dont-hand-the-look-back-test` also checks §8's "after the release, what was there before is there again" (the vibe's FX set off in the dark and the same cells on after it, their chains, the bed, F drawing); frames at one beat aren't compared, since BLACKOUT's restart with no session resets F's run (§16's note). Nit 10, `97fe6fab`: Back to show's lit text is `bg-base` on its orange (was white, about 2.2:1). The rest of that review is 02a §9.
