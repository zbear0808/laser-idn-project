# E-STOP and a BLACKOUT with no hold

**Status:** Done (S1 77cbf4bb, S2 cfb93621 and 1b1bb7f7; local suites, 200-seed sweeps and CI run 49671181671 green; 2026-12-15)   **Last verified against:** 6f7df0f4
**Depends on:** none   **Supersedes:** none (changes decision 5 of `plans/2026-12-03-dark-means-dark@6f7df0f4`, done)   **Related findings:** none

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. The frozen contract is [01-contract.md](01-contract.md): one test per row in `test/laser_show/events/dark_contract_test.clj`.

## Start here

**The owner (2026-12-15):** "we shouldn't need the blackout to have a cooldown … a 'play' button isn't useful, so let's get rid of that, but the retrigger button can stay … the style of the 'blackout' button could instead be an 'estop' button, and the actual blackout button can have a simpler style that doesn't have a cooldown". Asked D1–D4 below, the answer was every ★, except D2: "blackout shouldn't be a toggle, multiple presses of blackout should still just stop all light". So:

- **E-STOP** is today's BLACKOUT, renamed and stricter: the red toolbar button, Esc and Transport → E-STOP. It goes dark at once and stays dark, and it stops every cue. Only holding E-STOP for 1 s clears it, and then nothing comes back by itself.
- **BLACKOUT** is a plain toolbar button, Perform's BLACKOUT pad and its learned key or note. Every press stops all light at once, and a second press does the same again. It has no hold and no mode to leave: the next thing started (a cue, a vibe key, VIBE, a show, or Space) brings back what was held with it.
- The toolbar's ▶/■ button goes, and with it the learnable Stop control. ↻ stays.

**Tier 2** (planning guide: BLACKOUT, safety; the trigger map's saved `{:type :stop-all}` action). Nothing made before has to keep working (AGENTS.md § No Users Yet): the action type and the old words are deleted, not migrated. No safety-stage limit, stage order or zone changes. `projector-frame`'s test-pattern mask (`backend/multi_engine.clj:141`) reads E-STOP where it read BLACKOUT, the same sticky state under its new name; the commit carries `Safety-reviewed:`.

**One phase, one branch** (`estop-and-blackout/p1`, worktree `../laser-idn-worktrees/estop-and-blackout-p1`): S1 the ▶/■ button and the Stop control (77cbf4bb), S2 E-STOP and BLACKOUT. Done: reviewed (`review-safety.md`, `review-quality.md`), gated and landed.

### Decisions (answered 2026-12-15)

- **D1 E-STOP** ★ A: today's BLACKOUT (instant, sticky, Esc, hold 1 s), but it lets go of every cue, so clearing it brings nothing back. Clearing it leaves BLACKOUT on (review F2): the stage stays dark, and auto-advance and vibe edits wait, until a person starts something.
- **D2 BLACKOUT** owner: not a toggle; every press stops all light. No hold. The light returns with the next start (derived: nothing else can bring it back, and the owner ruled out both the hold and the second press).
- **D3 Which control** ★ A: Esc and the Transport menu are E-STOP, on only. The toolbar shows `[E-STOP] [BLACKOUT]`. Perform's pad and its learned control are BLACKOUT. E-STOP gets no controller binding.
- **D4 ▶/■** ★ A: the button goes; Space and Transport → Play/Stop stay; the learnable Stop control (`{:type :stop-all}`) is deleted.

Decided in this plan, within those answers (§9 has the alternatives):
- BLACKOUT keeps the dark latch, so a press on the controller is dark at once even while the event thread is busy. The show clock releases it once it has published a frame drawn from the dark state, so no stale lit frame follows (§4, `services/show_clock.clj`).
- BLACKOUT holds what was playing, the vibe's bed and FX set included; only HIT, ACCENT and FLASH stop. The next start brings the held cues back with it (`:resume?`, not ■'s "plays alone"), so a take being recorded goes on.
- While BLACKOUT is on and nothing has started, auto-advance and a vibe edit don't light the bed. A person's start ends it.
- Test patterns and Identify: BLACKOUT turns them off, as ■ does; only E-STOP refuses them.

## 1. Current behaviour (file:line)

- One sticky flag, `[:vibe-runtime :blackout?]` (`state/domains.clj:99`), is BLACKOUT for every control: the toolbar's `blackout-button` (`views/toolbar.clj:93-129`, `:vibe/pointer {:role :blackout}`), Esc and Transport → BLACKOUT (`views/components/title_bar.clj:155-162`, `:vibe/blackout-on`), Perform's pad (`views/components/vibe_pads.clj:40`) and its learned control (`events/handlers/triggers.clj:118`), and the show clock's wake (`services/show_clock.clj:257-272`).
- `vibes/engine.clj` `press` (`:420-438`): off → `go-dark` (`:374-382`: voices, FX and pulses off, holds cleared, `:blackout? true`, `:transport/stop :reason :blackout`); on → a hold begins. `release` (`:456-476`) → `release-blackout` (`:409-417`): held `restore-hold-ms` (`:357-359`) → `bring-light-back` (`:361-372`: the look re-entered, `:transport/play`); shorter → `notice/blackout-hint` (`common/notice.clj:20-23`).
- While it is on, nothing lights: `timing/wrap-blackout` (`events/handlers/timing.clj:80-89`) keeps `:playing?` false; Play refuses (`:54-58`); starts join the held cues (`:dark?` in `grid.clj:50-57`, `shows.clj:25`, `timeline.clj:568`; `cue_timing.clj:279-295`); MIDI clock start refuses (`timing.clj:132`); test patterns, Identify and pattern pads refuse (`projector.clj:594`, `:715`, `zone_patterns.clj:97`); the test pattern is masked (`backend/multi_engine.clj:50`, `:141`); rotation and reconcile wait (`vibes/rotation.clj:39-43`, `engine.clj:581-589`); New and Open keep it (`state/persistent.clj:216`).
- The dark latch: `events/latching.clj:12-46` engages `backend/dark_latch.clj` at dispatch for a BLACKOUT press and Stop streaming; a BLACKOUT release and Stream are stamped with `:dark-latch/gen`, and the release clears it (`events/handlers/vibes.clj:53-59`, `connection.clj:14`).
- Recording captures the flag's flips as `:blackout` entries (`timeline/recording_capture.clj:39-43`), turned into `:blackout` spans on the BLACKOUT track (`timeline/recording_takes.clj:68-165`); `:transport/stop :reason :blackout` isn't a `:stop` (`recording_capture.clj:69`) and keeps the run clocks during a session (`timing.clj:71-75`).
- The toolbar's ▶/■ (`views/toolbar.clj:47-85`) is one button: ▶ while stopped, ■ while playing, and its right-click is the only place a Stop control (`{:type :stop-all}`, `events/handlers/triggers.clj:87`, `events/handlers/input.clj:335`) is learned.

## 2. Root cause

BLACKOUT is one sticky mode with a 1 s hold, because dark-means-dark made the one dark control also the emergency one (its decision 5). The owner wants two controls: an emergency one that keeps the guard, and a plain one for the show that never brings light back by itself and never needs a hold.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The sticky flag and every guard on it (§1) | E-STOP, renamed `[:vibe-runtime :estop?]` |
| `engine/go-dark`, `release-blackout`, `restore-hold-ms` (`engine.clj:357-417`) | E-STOP's press and hold (`go-estop`, `release-estop`, `clear-hold-ms`); their shared tail (`darken`) is BLACKOUT's too |
| `cue-timing/let-go-of-held` (`cue_timing.clj:271-277`) | E-STOP lets go of every cue, a chased one stopped for its episode |
| `timing/wrap-blackout` (`timing.clj:80-89`) | `wrap-dark` **NEW name**: E-STOP forces `:playing?` false; a playing result ends BLACKOUT |
| `:dark?` in `activate-cue` (`cue_timing.clj:279-295`) | **NEW** `:resume?` beside it: BLACKOUT's start keeps the held intents; `ex/start-opts` **NEW** gives both |
| The latch and its stamps (`latching.clj`, `dark_latch.clj`) | both controls engage it; an engaging event is now stamped too |
| The flag's recording capture (`recording_capture.clj:39-43`) | unchanged: BLACKOUT's flag is set at the press and cleared at the next start, so a BLACKOUT take spans the dark |
| `clock-view/ext-clock-redraw` hold bar (`toolbar.clj:87-129`) | E-STOP's button |

## 4. Changes per namespace

- `state.domains` (`domains.clj:99`): **NEW** `:estop?` (E-STOP is on: nothing lights until it is held 1 s) and **NEW** `:latch-gen` (the latch generation BLACKOUT's last press engaged); `:blackout?` becomes "BLACKOUT pressed and nothing started since".
- `state.extractors` (`extractors.clj:28-32`): `blackout?` → `estop?`; `blackout?` now BLACKOUT's flag; **NEW** `start-opts` (`{:dark? :resume?}` for a cue start).
- `vibes.engine`: `press` takes `:estop` (not a role: no pad, no binding) as today's `:blackout`, and lets go of every cue; `:blackout` → `blackout` **NEW** (HIT, ACCENT and FLASH stop, the bed and FX set stay with the held transport, `:blackout? true`); during E-STOP nothing. `release` `:estop` → the hold; `blackout-on` → `estop-on`; clearing lets go of every cue and enters no look. `start` passes `ex/start-opts`. `enter-look` reads `:estop?`; `reconcile` waits during E-STOP, and after BLACKOUT refreshes the FX but not the bed (a removed vibe: the next one is current with its FX, no bed).
- `vibes.rotation` (`:39-43`): waits while either flag is on. `vibes.watchdog` (`:35-43`): the `:estop` hold. `vibes.refs` (`:170-187`): `:estop?`.
- `events.handlers.vibes`: `:vibe/estop-on`; `release` releases the latch when E-STOP clears.
- `events.latching`: engages for E-STOP and BLACKOUT, and stamps the engaging event with the generation it engaged.
- `services.show-clock` (`tick!`, `:188-245`): after `show-time/publish!`, `dark-latch/release!` the state's `:latch-gen`, unless E-STOP is on in that state. `plan-iteration` reads `:estop?` and dispatches `:vibe/estop-on`.
- `events.handlers.connection`: Stream releases the latch only outside E-STOP; E-STOP's clear does it otherwise. `latching/stamps?` no longer stamps input releases (nothing bindable releases the latch), and `triggers` carries no stamp.
- `events.handlers.timing`: `wrap-blackout` → `wrap-dark`; Play refuses during E-STOP with `notice/estop-hint`; `:transport/stop :reason :estop` keeps nothing, `:blackout` as today.
- `animation.cue-timing`: **NEW** public `let-go-all [playback]` over `let-go-of-held`.
- Guards (`projector.clj`, `zone_patterns.clj`, `multi_engine.clj`, `timing.clj:132`): read `ex/estop?`; the starts (`grid.clj`, `shows.clj`, `timeline.clj`) pass `ex/start-opts`. `persistent/reset-session` keeps `:estop?`, `:blackout?` and `:latch-gen`.
- `events.latching/wrap-latch-gen` **NEW**, outermost in `events.core/handle-event-pipeline`: a BLACKOUT-engaging event passes its generation on to what it dispatches, and the chain's last event writes it to state, whatever the handlers did (a learn that took the press, a repeat), so no BLACKOUT leaves the latch engaged, and no state the press hasn't darkened yet carries it (review: a tick between the pointer's write and the press's would have released it onto the lit look).
- `events.handlers.triggers/still-holds?` (`:118`): BLACKOUT holds nothing, so a press with no release before it presses again.
- Recording (`recording.clj:204`, `:276`, `:291`, `recording_takes.clj:679`): unchanged, on BLACKOUT's flag: a take's BLACKOUT spans its press to the next start. E-STOP isn't recorded as a span (it lets every cue go).
- Views: `toolbar.clj` `estop-button` (today's style, `.estop-btn`), a plain `blackout-button` (`.blackout-btn`, lit `.blackout-btn-on`), no ▶/■; `title_bar.clj` Transport → E-STOP (Esc); words in `subs.clj` `dark-status`, `subs/vibes.clj`, `vibe_pads.clj`, `now_playing.clj`, `projectors.clj`, `keyboard_settings.clj`, `hazard.clj`, `notice.clj`; `css/buttons.clj`.
- Triggers: `{:type :stop-all}` deleted (`triggers.clj:87`, `input.clj:335`, `trigger_bank.clj:59`).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:vibe-runtime :estop?]` **NEW** | app state, session | `engine/press :estop`, `engine/estop-on` (on); E-STOP's hold release (off); kept by `reset-session` | no (`state/history.clj` roots) |
| `[:vibe-runtime :blackout?]` | app state, session | `engine/blackout` (on); `timing/wrap-dark` (off, on a playing result); kept by `reset-session` | no |
| `[:vibe-runtime :held :estop]` **NEW** | app state, session | `engine/press :estop` while on; dropped by `release`, `release-all`, the watchdog | no |
| `[:vibe-runtime :latch-gen]` **NEW** | app state, session | `latching/wrap-latch-gen`, on the last event of a BLACKOUT press's chain; read by the show clock, which releases it only outside E-STOP | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:vibe/estop-on` | **NEW** (was `:vibe/blackout-on`) | Transport → E-STOP (`title_bar.clj:155-162`), show clock wake (`show_clock.clj:272`) | yes |
| `:vibe/pointer`, `:vibe/press`, `:vibe/release` `{:role :estop}` | **NEW** role value | toolbar E-STOP button (`toolbar.clj:93-129`) | yes |
| `:vibe/pointer`, `:vibe/press` `{:role :blackout}` | yes | toolbar BLACKOUT button **NEW**, Perform pad (`vibe_pads.clj`), learned control (`triggers.clj:118`) | yes |
| `:output/release-dark-latch` | yes (`events/core.clj:677`, `:845`) | E-STOP's clear, Stream | no (the latch) |
| `dark-latch/release!` from `tick!` | **NEW** call | `services/show_clock.clj` | no, on the show clock thread |

## 7. Data examples and invariants

01-contract.md §1 has the rows; §2 the EDN. Invariants:
1. No BLACKOUT press ever brings light back.
2. While `:estop?`, `:playing?` is false after every event, and the test pattern is masked.
3. Clearing E-STOP leaves `:active-cues` empty and `:playing?` false.
4. The latch BLACKOUT engaged is released only from a tick that published a snapshot of a state that holds its `:latch-gen`, a state the press has darkened; never during E-STOP.
5. `:blackout?` is false after any event whose result plays.

## 8. Tests (named test vars + fixtures)

- `laser-show.events.dark-contract-test`: rows E1–E8, B1–B7, T1 (the fixture world as today).
- `laser-show.events.latching-test`: engaging events stamped; E-STOP and BLACKOUT engage.
- `laser-show.services.show-clock-test/blackout-latch-release-test` **NEW**: a tick releases the stamped gen only after publishing.
- `laser-show.ui-test.toolbar-test/blackout-darkens-the-engines-while-the-event-thread-is-busy-test` **NEW** (beside the E-STOP one): dark on the fake DAC at once, then the show clock releases the latch and Play lights it again.
- `laser-show.vibes.engine-test`, `engine-fuzz-test` (its invariants for E-STOP and BLACKOUT), `subs.vibes-test`, `views.toolbar-test`, `recording-test`, `recording-walk-test`: updated for the split.
- UI: `laser-show.ui-test.dark-controls-test`, `toolbar-test`, `main-window-test`, `learn-controls-test`, `perform-test`, `menu-bar-test`.

## 9. Out of scope / alternatives considered

- BLACKOUT without the latch: simpler, but the controller's pad, the control in reach during a show, would wait behind a busy event thread.
- BLACKOUT letting go of everything (as E-STOP): then nothing could bring back the look after it but a new vibe.
- BLACKOUT stopping the whole vibe layer, its start playing alone (■ Stop's rule, built first): a HIT after it let go of the show being recorded and ended the take; Play had to re-enter the look by hand.
- An E-STOP controller binding (D3 C): a new saved action type; later, if wanted.
- Refactor in place (rule 12): the flag, guards and hold stay where they are under E-STOP's name; BLACKOUT reuses `go-dark`.

## As built

- **S1** (77cbf4bb): the ▶/■ toolbar button and `{:type :stop-all}` gone; Retrigger's tooltip names R.
- **S2**: as §4. Review (`review-safety.md`, `review-quality.md`) fixed: the generation carried to the chain's last, dark state (F1), E-STOP's clear leaving BLACKOUT on (F2), the vibe-removal branch skipped during E-STOP (F3), a solo FLASH's ducked bed held (F4), the latch released by the tick or Stream only outside E-STOP (F6, F7), input releases no longer stamped (F9), the reads through `ex/estop?`, `ex/blackout?` and `subs/estop-on?`, `darken` shared by E-STOP and BLACKOUT, `restore-hold-ms` → `clear-hold-ms`. Left for the owner: F8, a MIDI Clock Start, MMC Play or timecode taking a show over ends BLACKOUT as a person's start does (they're the operator's own setup; refusing them would need its own rule). The toolbar reads `[↻] | [E-STOP] [BLACKOUT] | Trigger …` (`debug-output/gallery/tab-perform.png`, the headless gallery). Frames: `cue_timing` changes only which intents a start keeps; a contact sheet of item-zones' [0 0] on master and on the branch is byte-identical (`debug-output/estop-sheet-*.png`). The trigger walk's I-1 now counts a vibe voice as a cell's holder: after File → New, the starter vibe's HIT pool plays a cell the walk holds by key (the shrunk case fails on master too).
