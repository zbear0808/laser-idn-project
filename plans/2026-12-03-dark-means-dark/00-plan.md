# Dark means dark: Stop and BLACKOUT that stay dark, from every tab

**Status:** Ready (2026-12-03; the owner answered all ★ 2026-12-12, the safety-stage yeses included: "go with all your recommendations"; each commit that lands one carries `Safety-reviewed: decision n, owner all ★ 2026-12-12`)   **Last verified against:** 426648c2 (behaviour re-checked at ae55a75c on 2026-12-13: it holds; line citations and some names drifted, see `plans/2026-12-13-alpha-safety-gaps/00-plan.md` Start here)
**Depends on:** none (honest-status's band is optional: §9, "Where this meets the other plans")   **Supersedes:** none   **Related findings:** 04 LV-1, LV-2, LV-7 (its BLACKOUT part); 01 FR-4 (▶ and the two Stops); 05 RS-4 (a test pattern through Stop); 06 IN-2; 08 ER-12; 07 HX-3 (the Stop and Blackout rows); 09 task 18; overview §7 Q1–Q4

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. The frozen contract (the semantics table, its EDN, the pin) is [01-contract.md](01-contract.md).

## Start here

Today the next cue start undoes a Stop or a BLACKOUT: one grid click, key, pad or Space brings back every held cue at once (LV-1, Critical). This plan makes two controls with two rules:
- **■ Stop** (and Space) stops the show and holds its cues for ▶. A new cue start after it plays alone, and the held cues are let go.
- **BLACKOUT** is the one dark control, on every tab: a red toolbar button, Esc, a Transport menu item and Perform's pad, all one state. While it is on nothing lights: not a click, ▶, timecode or a test pattern. Presses wait with the held cues, and only holding BLACKOUT for 1 s brings the light back.
- The words say which stop is which: "Stop", "BLACKOUT" and "Stop streaming".

Nothing is built. **Next is P1**, the pin (§8). Read 01-contract.md §1 first: each row there is one test.

**Tier 2, saved files and add-ons.** Nothing made before has to keep working (AGENTS.md § No Users Yet), and no saved shape or saved meaning changes here. (Row R17 was a saved `{:type :blackout}` binding; legacy-removal Q5 A deleted that binding type, since no UI made one, so R17 now only pins `{:type :stop-all}`.) Add-ons only get frames (`laser-show.output.api`), so none of them sees the transport.

### Decisions for the owner

The plan assumes the ★ answers. Rows R1–R19 are in 01-contract.md §1; "needs yes" marks the ones the safety rules in AGENTS.md leave to you.

1. **After ■ Stop, what does a new cue start light?** (overview Q1, 04 §8 Q1) ★ **Only the cue pressed; the held cues are let go**, so ▶ has nothing left to resume (R3). Tightening. In vibe mode that includes the bed: a HIT after ■ plays alone, and the bed comes back with the next vibe or the next BLACKOUT's return. *Otherwise:* (b) the start joins the held cues and nothing lights until ▶: then "■, click B" no longer changes the look, and ▶ brings back the old look with B. (c) Today: everything held comes back.
2. **One BLACKOUT on every tab?** (overview Q2, 04 §8 Q2, live-performance README §5 Q5; your call against O4 C) ★ **Yes**: a red BLACKOUT button in the toolbar, Esc, and a visible Transport → BLACKOUT item, all pressing Perform's BLACKOUT (`[:vibe-runtime :blackout?]`). It's the same BLACKOUT moved onto every tab, not a master output switch, so output-runtime O4 C ("Let's not add a separate laser output button") still holds (§1.7). *Otherwise:* BLACKOUT stays on Perform, Esc stays a Stop, and LV-2 stays open.
3. **What is Esc?** ★ **BLACKOUT on, never off**, from the main window, whether or not anything plays (R4). It stays reserved: no binding can take it (keyboard plan D10 A). The cost: during setup, a habitual Esc now darkens a test pattern too, and getting back takes the 1 s hold. The red button says so. *Otherwise:* Esc stays ■ Stop and BLACKOUT gets no key. That's the smaller change, but the one stop-only key stays a pause.
4. **During BLACKOUT, may anything light?** (needs yes: it changes V2 A) ★ **No.** A cue start joins the held cues (R8), ▶ and Space are refused with a notice (R9), and a show that timecode or a CDJ takes over waits held (R11). V2 A accepted "a click on the grid during blackout still starts a cue". This takes that back. It is tightening, but it changes what you chose. *Otherwise:* (b) only the cue pressed lights, which needs a hold per cue (§9 A2). (c) V2 A as it is: a press lights it and every held cue.
5. **How does the light come back, and what comes back?** (needs yes: it changes V2 A's "until pressed again") ★ **Hold BLACKOUT for 1 s and let go**: the toolbar button, Perform's pad, or its learned key or note. A tap while it is on does nothing but say how. Esc and the menu never bring it back. What comes back is everything held: the cues held before and during BLACKOUT, and the vibe's bed and FX set, as V2's "Off" does today (R7, R12). Design A's guard; r04 rules 9–10 ("guards may slow the restart, never the stop"). *Otherwise:* a second tap, as today.
6. **Esc while a learn waits?** (overview Q4, 06 §8 Q3; needs yes: a stop key that doesn't stop in one state) ★ **It cancels only the learn, and goes no further** (R5), as Esc already does in a search field with text and in the Shows table's edit (`views/tabs/shows.clj:40-49`, `views/components/show_table.clj:246`). The next Esc is BLACKOUT, and the toolbar button needs no Esc at all. controls-map shows the waiting learn on every tab. *Otherwise:* Esc cancels the learn and also turns BLACKOUT on, which is safer in an emergency, but then cancelling a learn mid-set goes dark until a 1 s hold.
7. **Test patterns and Identify through ■ and BLACKOUT?** (overview Q3, 04 §8 Q3) ★ **■ and BLACKOUT turn them off; neither can be turned on during BLACKOUT** (R13). That's done in the handlers. `projector-frame`'s mask (`backend/multi_engine.clj:205-206`) stays as it is, so no safety-stage file changes. It overrides zones S-Z1-3 ("Stop doesn't stop the pattern, because calibrating usually happens with nothing playing"). But ■ is only there while something plays, so calibrating with nothing playing is unchanged. *Otherwise:* today: ■ leaves them lit, BLACKOUT masks them, and the light coming back relights a forgotten pattern (RS-4).
8. **BLACKOUT through File → New and Open?** ★ **It stays on** (R16): the room stays dark until the hold, whatever the show. *Otherwise:* today: New and Open turn it off (`state/persistent.clj:317`).
9. **Stream's Stop?** ★ **It keeps closing every stream without asking; only its words change**, to "Stop streaming" (R14, ER-12). A question would slow a stop. *Otherwise:* it asks while cues play.

Commits that land an answered decision carry `Safety-reviewed: <decision n, answered …>` (AGENTS.md).

## 1. Current behaviour (file:line)

### 1.1 The controls today

| Control | Where | Event | Does | Stays dark? |
|---|---|---|---|---|
| ■ (icon; tooltip "Stop (blackout)") | toolbar, every tab | `:transport/stop` (`views/toolbar.clj:51-58`) | `[:playback :playing?]` false, the intents kept ("held"), a `:restart` request, pending map and pattern switches land (`events/handlers/timing.clj:102-111`) | until any start, Play or Space (§1.2) |
| ▶ (tooltip "Resume N cues" or "Play") | the same button | `:transport/play` (`toolbar.clj:57`) | `:playing?` true, nothing checked (`timing.clj:78-83`) | — |
| Space | Transport menu, first item (`views/components/title_bar.clj:151-154`) | Play or Stop by `:playing?` | the same toggle | no |
| Esc | a hidden Transport item, enabled only while playing (`title_bar.clj:156-163`) | `:transport/stop` | as ■ | until the next start |
| BLACKOUT pad | Perform only (`views/components/vibe_pads.clj:22-24`, `:87-90`), or a learned key or note (`events/handlers/triggers.clj:120-134`) | `:vibe/press :role :blackout` → `toggle-blackout` (`vibes/engine.clj:471-490`, `:506`) | on: the vibe's voices and FX cells off, the holds cleared, `:blackout? true`, `:transport/stop` dispatched. A second press: the bed and FX set back, `:transport/play` dispatched | against the vibe keys only (`engine.clj:507`) |
| "Stop" text button | toolbar, far right (`toolbar.clj:305-315`) | `:idn/stop-multi-streaming` (`events/handlers/connection.clj:22-26`) | every engine stopped and its driver session closed, for IDN the close pair (`backend/streaming_engine.clj:805-816`); nothing asks | yes; Stream starts the engines again ("Starting…") |
| Saved `{:type :stop-all}` | a trigger map; no UI makes it | `:transport/stop` (`triggers.clj:172-173`) | as ■ | as ■ |
| SHOW LOCK | Perform header | — | refuses none of these (`events/show_lock.clj:9-11`, `:34-108`) | — |

### 1.2 Every start reopens the transport (LV-1)
- `cue-timing/activate-cue` writes the intent and sets `:playing? true` for the whole transport (`animation/cue_timing.clj:336-351`). Removing a cue never starts it (`:353-367`).
- Its callers: `grid/start-cue` (`events/handlers/grid.clj:36-53`), which the grid's click (`:91-120`), a momentary press (`:122-129`), a bound key or note (`triggers.clj:98`, `:164-167`) and the vibe engine (`vibes/engine.clj:57-65`) all use; a show's start (`events/handlers/shows.clj:45-50`, whose docstring says "Like any cue start it resumes a held transport"); and the timeline editor's Play (`events/handlers/timeline.clj:403-413`).
- `state/domains.clj:67-68` documents it: "Stop clears it and keeps the cues' intents, held until Play; starting a cue sets it".
- So after ■ one start lights the held look plus the new cue. The tests pin this: `shows-handlers-test/play-rules-test` ("a held transport resumes, its cues with it", `test/laser_show/events/shows_handlers_test.clj:292-298`) and `play-resumes-held-transport-test` (`:959-970`).

### 1.3 BLACKOUT holds only the vibe keys
- `[:vibe-runtime :blackout?]` (`state/domains.clj:128-129`) is read by the vibe engine (`engine.clj:228`, `:257`, `:476`, `:507`), the rotation (`vibes/rotation.clj:59-63`), the pattern pads (`events/handlers/zone_patterns.clj:114`), the Projectors note (`views/tabs/projectors.clj:585`, `:603-604`) and the test pattern's mask (`backend/multi_engine.clj:82`, `:205-206`).
- Nothing on the transport reads it. Play (`timing.clj:78-83`), `activate-cue` and timecode's take-over (`install-chase`, `timing.clj:221-240`; its authority `free-to-start?`, `animation/show_time.clj:219-224`) all open the transport during BLACKOUT. With nothing held, a show that follows timecode lights the room as soon as timecode enters it (inferred from that code; no test covers it).
- Perform's banner admits it: "BLACKOUT · vibe keys off · 3 grid cues are playing" (`subs.clj:2312-2341`). Its tests: `subs-test/blackout-banner-is-honest-test` (`test/laser_show/subs_test.clj:580-594`) and `perform-test/blackout-pad-shows-banner-and-dims-the-rest-test` (`test/laser_show/ui_test/perform_test.clj:206-226`). The render pin `multi-engine-test/blackout-leaves-a-grid-cue-alone-test` (`test/laser_show/backend/multi_engine_test.clj:632-637`) says the same at the frame.
- The light comes back on a second tap: `toggle-blackout`'s "off" branch dispatches `:transport/play`, which relights every held grid cue as well as the bed (`engine.clj:476-484`).
- File → New and Open reset `[:vibe-runtime]`, BLACKOUT included (`state/persistent.clj:299-344`, `:317`; pinned by `persistent-test/session-reset-clears-vibe-runtime-test`, `test/laser_show/state/persistent_test.clj:435-443`).

### 1.4 Esc
- It's the hidden item's accelerator (`title_bar.clj:156-163`), so it works only while something plays and appears in no menu (`first-run/menu-transport.png` shows "Play Space" and "Retrigger R"). Settings says "Escape is reserved for Stop." (`views/components/keyboard_settings.clj:57-59`).
- It is the panic key whatever has the focus (`test/laser_show/ui_test/toolbar_test.clj:427-435`), and no binding can take it (keyboard plan D10 A; `keyboard_trigger_test/escape-always-stops-test`, `test/laser_show/ui_test/keyboard_trigger_test.clj:152-164`).
- While a learn waits, the scene filter cancels it but doesn't consume the key ("Escape remains a UI command, even when it cancels a learn", `input/keyboard.clj:48-49`; `views/key_triggers.clj:57-58`), so Stop fires too (IN-2). That's pinned by `keyboard-test/decide-table-test` (`test/laser_show/input/keyboard_test.clj:52-58`) and `keyboard-trigger-test/escape-cancels-learn-test` (`keyboard_trigger_test.clj:235-244`).
- Other Escapes already go no further when they have something to cancel: a search field with text (`views/tabs/shows.clj:40-49`), the Shows table's edit (`show_table.clj:246`; `shows-tab-test/escape-cancels-edit-test` asserts "Escape didn't stop the transport"), drags and renames (`list.clj:425`, `safety_editor.clj:341`, `timeline_editor.clj:429`).

### 1.5 Test pattern and Identify
- The pattern is `[:projector-ui :calibrating-projector-id]`, and Identify is `[:projector-ui :identify]` (`state/domains.clj:398-403`). The toggle never asks (`events/handlers/projector.clj:934-943`). Identify asks while a cue plays (`:756-775`).
- `projector-frame` draws the pattern even with nothing playing, darkens it during BLACKOUT, and draws the show only while `:playing?` (`backend/multi_engine.clj:186-211`). A nil frame goes out empty (`streaming_engine.clj:586`). So ■ leaves a pattern lit. BLACKOUT masks it, and the light coming back relights it. Identify during BLACKOUT is accepted and shows nothing, with no note (`views/tabs/projectors.clj:593-604`, `:622-630`).

### 1.6 What the screen says
- ■'s tooltip says "Stop (blackout)", and the menu says the same (`toolbar.clj:53-56`, `title_bar.clj:152`, `:159`). The chip reads "OUTPUT OFF · 2 cues held" (`toolbar.clj:245-257`, `css/layout.clj:65-72`). The stream button reads "Stop", with no tooltip (`toolbar.clj:305-315`). The Shows bar's HELD says "Stop (blackout) holds the output. Transport Play resumes it" (`views/components/now_playing.clj:213-220`). HX-3: "Stop" means three things and "Blackout" three.

### 1.7 Decisions this plan must quote
- **V2 A** (vibe-mode plan, `git show 6bedf257^:plans/2026-11-18-vibe-mode/00-overview.md` §7, answered 2026-11-18): "The vibe layer keeps a sticky flag. On: stop every voice, clear holds, call `:transport/stop`, ignore the other four keys. Off: `:transport/play`, bring the bed back". Its "against" column: "a click on the grid during blackout still starts a cue (as it does today)". Phase 1 confirmed the cost: "Light returns while `[:vibe-runtime :blackout?]` stays true and the vibe keys stay dead" (`01-phase1-engine-core.md`, same commit).
- **Probe v4** (§3 there): "What blackout is: `:playing?` false, the cue intent stays, and the next hit sets `:playing?` true".
- **O4 C** (output-runtime plan, `git show 61577347^:plans/2026-11-16-output-runtime/02-phase2-output-safety.md`): "Let's not add a separate laser output button. I'm fine with how it currently works." No master switch; "the blackout trigger keeps stopping the transport". This plan adds no switch and no render path: BLACKOUT still works by stopping the transport, which now stays stopped.
- **S-Z1-3** (zones Z1, `plans/2026-11-19-zones/03-phase-z1-safety.md@e842569c:371`): "BLACKOUT darkens the test pattern and Identify, and changes nothing else… Stop (the transport) doesn't stop the pattern". Decision 7 overrides its second half.
- **D10 A** (keyboard plan Phase 5, `git show 61577347^:plans/2026-11-13-keyboard-focus-window-lifecycle/05-phase5-keyboard-triggers.md`): Escape is "reserved and can't be bound (a stop key that can't be hijacked)". It stays reserved. Only its action changes.
- **Design A and the HCI rules**: BLACKOUT "instant · sticky · hold 1 s to come back" (`plans/2026-11-21-live-performance-ux/designs/A-instrument.md:32`, `:65`). r04 rule 9: "one dedicated, non-remappable control… works when the show is locked". Rule 10: "Leaving blackout uses a different gesture from entering it… Guards may slow the restart, never the stop." README §5 Q5 asks whether BLACKOUT should stay one control. This plan keeps it one control, shown in four places.
- **Plugins PL-8** (`plans/2026-11-24-plugins/00-overview.md:145`, Proposed): "A plugin may press BLACKOUT on but never off". That fits: `:vibe/blackout-on` (§6) is the press on.

## 2. Root cause

1. **One flag is both "the show plays" and "the held cues are let through".** `[:playback :playing?]` is global. Held means only "an intent while `:playing?` is false" (`subs.clj:348-349`). So the only way to start one cue is to open the gate for all of them, and `activate-cue` does that on every start.
2. **BLACKOUT is a flag that only the vibe layer reads.** V2 A put it on top of Stop without a master switch (O4). But the transport, its three openers and timecode never look at it, so "sticky" holds only against the four vibe keys.
3. **The stop-only key is a hidden accelerator for the pause**, and a waiting learn lets it through, so Esc is both Cancel and Stop.
4. **The words name the pause "blackout".** ■ is "Stop (blackout)", the real BLACKOUT is a Perform pad, and the stream button is a third "Stop".

The abstraction is mostly right: an intent per cue, one transport, a sticky BLACKOUT flag. The fix is to refactor in place (§9): one rule at the one place every start goes through (`activate-cue`), and one invariant enforced where every state change goes through (the event pipeline).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `cue-timing/activate-cue` (`animation/cue_timing.clj:336-351`) | the one place every start goes through: it gains `:dark?` and lets the held cues go (§7.1) |
| `grid/stop-chase`'s bookkeeping (`events/handlers/grid.clj:67-75`), `[:playback :chase-stopped]` (`state/domains.clj:89-90`) | how a held show that timecode drives is let go, for its episode only |
| `[:vibe-runtime :blackout?]` (`state/domains.clj:128-129`), `toggle-blackout`'s "on" branch (`vibes/engine.clj:485-490`) | the one BLACKOUT, wherever it's pressed. Going dark is unchanged |
| `[:vibe-runtime :held]` (`domains.clj:130-131`), timed as VIBE's lock is (`release-vibe`, `engine.clj:459-469`) | the restore hold |
| `:vibe/pointer` and `pointer-action` (`events/handlers/vibes.clj:40-81`) | the toolbar button's press and release, exactly as the pads' |
| `:vibe/release-all {:only :pad}` on focus loss (`vibes.clj:83-89`), `let-go-of-hold` (`engine.clj:516-525`), the watchdog (`vibes/watchdog.clj:46-60`) | a hold that ends without its release never brings the light back |
| `h/show-notice` (`events/helpers.clj:73-87`) | the words of a refused ▶, Space or tap |
| `keyboard/decide`'s `:consume?` (`input/keyboard.clj:37-57`) | Esc during a learn is consumed, as a bound key's press already is (`:54-55`) |
| the held cells (`views/components/grid_cell.clj:302`, `css/grid_cells.clj:74`), `subs/held-cue-count` (`subs.clj:351-357`) | a start during BLACKOUT shows as held, with no new cell code |
| `clock-view/ext-clock-redraw` with `:sample-every-interval?` (`views/components/clock_view.clj:10-14`) | the hold's progress bar |
| `projector-frame`'s mask (`backend/multi_engine.clj:205-206`) | unchanged; it still keeps any pattern dark during BLACKOUT |
| `laser-show.timeline.transport-walk-test` (`test/laser_show/timeline/transport_walk_test.clj:153-155`, `:359-369`) | its openers and invariants learn about BLACKOUT (§8) |

## 4. Changes per namespace

### 4.1 P2: nothing lights after Stop, or during BLACKOUT, that you didn't ask for
- `laser-show.animation.cue-timing` (`cue_timing.clj:336-351`): `activate-cue` takes **NEW** `:dark?` in its opts. With it set, the intent joins `:active-cues` and `:playing?` is left alone. Without it, on a stopped transport that holds other intents, those are let go first: removed, and a chased one (`:chasing?`) also gets `[:chase-stopped k]` set to its `:chase-id`, as `grid/stop-chase` does. Then the intent goes in and `:playing?` is true. **NEW** private `let-go-of-held [playback cell]`. Docstrings updated.
- `laser-show.state.extractors` (`extractors.clj:110-117`): **NEW** `blackout? [state]`, reading `[:vibe-runtime :blackout?]`, for code that needs the transport and BLACKOUT together. Existing readers keep their `get-in`.
- `laser-show.events.helpers` (`helpers.clj:69-87`): **NEW** `blackout-hint`, the notice's one sentence (§4.3), for the timing handler now and the vibe engine in P3. Both already require it.
- `laser-show.events.handlers.grid` (`grid.clj:36-53`), `.shows` (`shows.clj:45-50`) and `.timeline` (`timeline.clj:412-413`): pass `:dark? (ex/blackout? state)` to `activate-cue`. In the dark, `grid/start-cue` writes no `:cue` pulse, as no vibe press pulses then (`engine.clj:28`). `start-show`'s docstring loses "resumes a held transport".
- `laser-show.events.handlers.timing`:
  - `handle-transport-play` (`timing.clj:78-83`): during BLACKOUT it changes nothing but the notice.
  - `handle-transport-stop` (`:102-111`): also clears `[:projector-ui :calibrating-projector-id]` and `[:projector-ui :identify]` (decision 7). BLACKOUT going on dispatches this stop (`engine.clj:490`), so BLACKOUT clears them too.
  - **NEW** `wrap-blackout [handler]`: when the handler's `:state` has BLACKOUT on and `:playing?` true, that state goes out with `:playing?` false. That covers timecode's `install-chase` (`:221-240`) and any opener added later.
- `laser-show.events.core` (`core.clj:953-966`): `timing/wrap-blackout` goes innermost, under `show-lock/wrap-show-lock`; the pipeline's docstring (`:924-952`) says so. The vibe engine is unchanged in P2: its BLACKOUT already dispatches `:transport/stop` on and `:transport/play` off, and a `:dispatch` runs inline in the same turn (`core.clj:31-33`), so the light coming back reaches the transport with BLACKOUT already off.
- `laser-show.events.handlers.projector`: during BLACKOUT, `:projectors/identify` changes nothing (`projector.clj:756-775`), and `:projectors/toggle-calibration` only turns the pattern off (`:934-943`).
- `laser-show.subs` (`subs.clj:2312-2342`): `vibe-header`'s `:banner` counts held cues, not lit ones, since none can be lit. `lit-cue-count` goes.
- `laser-show.views.tabs.projectors` (`projectors.clj:593-630`): during BLACKOUT the pattern button (unless it's on) and Identify are disabled, with one note (§4.3).
- `laser-show.state.domains`: the `:playing?` doc (`:67-68`) gets this plan's rules.

### 4.2 P3: one BLACKOUT on every tab
- `laser-show.vibes.engine`:
  - **NEW** `restore-hold-ms` (1000).
  - **NEW** public `blackout-on [state event]`: the "on" branch while BLACKOUT is off, `{:state state}` while it is on.
  - `press` with `:blackout` (`:506`): off → on, as today. On → it records `[:vibe-runtime :held :blackout] {:at t :src src}`, and nothing else.
  - `release` (`:540-564`): **NEW** `:blackout` branch. Held for `restore-hold-ms` or more → the light comes back (today's "off" branch, `:476-484`, moved here and still dispatching `:transport/play`). Shorter → the hold goes, with the notice. The ns docstring's "until pressed again" (`:4-5`) becomes "until held for a second".
  - `let-go-of-hold`'s default branch (`:525`) already drops a hold without restoring, so focus loss, a retired device and the watchdog can't bring the light back.
- `laser-show.events.handlers.vibes` (`vibes.clj:221-243`): routes **NEW** `:vibe/blackout-on`.
- `laser-show.events.handlers.triggers` (`triggers.clj:173`): a saved `:blackout` action dispatches `:vibe/blackout-on`. `:stop-all` stays `:transport/stop`.
- `laser-show.input.keyboard` (`keyboard.clj:48-49`): Esc with a learn waiting returns `{:consume? true :emit nil :cancel-learn? true}`; the comment goes. `views/key_triggers.clj` is unchanged.
- `laser-show.views.toolbar` (`toolbar.clj:319-334`): **NEW** `blackout-button` after ↻, with a gap and a separator (r04 rule 4). It's a `:label` that never takes the focus, pressed on mouse or touch down (`:vibe/pointer {:role :blackout}`, as `vibe_pads.clj:87-90`), with a progress bar while the hold is down. `output-held-chip` (`:245-257`) takes its text from `subs/dark-status`.
- `laser-show.views.components.title-bar` (`title_bar.clj:156-163`): the hidden Esc item becomes a visible "BLACKOUT" item (Esc) dispatching `:vibe/blackout-on`, enabled while BLACKOUT is off.
- `laser-show.subs`: **NEW** `dark-status [context]` (§5). `vibe-header`'s banner and the BLACKOUT pad's text (`vibe_pads.clj:48`) read it.
- `laser-show.state.persistent` (`persistent.clj:317`): `reset-session` keeps `[:vibe-runtime :blackout?]` (decision 8).
- `laser-show.css.vibes` (`vibes.clj:158-163`): **NEW** `.vibe-pad.vibe-pad-on.vibe-pad-held`. Held and on can now both be true, and the file's rule is one more class per state. **NEW** `.blackout-btn`, `-on`, `-held` and `.blackout-hold-bar` in `css/buttons.clj`, all in the base red that Perform's BLACKOUT pad uses (`css/vibes.clj:25`, `:162-163`).
- `laser-show.views.components.keyboard-settings` (`:57-59`), `README.md` (`:183`, `:202-203`, `:214`): the words.

### 4.3 P4, and the screens and words of every phase

A mockup of the Grid tab with BLACKOUT on, the toolbar's three states and the Transport menu: [mockups/m1-grid-blackout.png](mockups/m1-grid-blackout.png) (HTML beside it, styled with the live-performance kit).

```
Toolbar, every tab (┆ = 24 px gap and a separator; (…) = a chip)
playing        [■][↻] ┆ [ BLACKOUT ] ┆ Trigger:[Default▾] │ BPM:[120.0] ▮▯▯▯ [TAP][Link] │ … ● Streaming to 3 of 3 [Stop streaming]
after ■        [▶][↻] ┆ [ BLACKOUT ] ┆ …                        (STOPPED · 2 cues held) ● Streaming to 3 of 3 [Stop streaming]
BLACKOUT on    [▶][↻] ┆ [█BLACKOUT ON · hold 1 s█] ┆ …          (BLACKOUT · 2 cues held) ● Streaming to 3 of 3 [Stop streaming]
holding, 0.6 s          [█BLACKOUT ON · hold 1 s█]
                         ▀▀▀▀▀▀▀▀▀▀▀▀▀░░░░░░░░   fills over 1 s; let go once it's full

Transport menu:   Play / Stop   Space   ·   BLACKOUT   Esc   ·   Retrigger   R

Perform, BLACKOUT on:  [ SHAPES … AUTO  SHOW LOCK ]
                       [ BLACKOUT · 2 cues held · hold BLACKOUT 1 s to bring them back ]   (red, 28 px)
                       [HIT dim] [ACCENT dim] [FLASH dim] [VIBE dim] [BLACKOUT red · "ON · hold 1 s"]
Grid, BLACKOUT on:     held cells dashed, as after ■; a cell pressed now turns dashed at once
```

| Where (id) | State | Text | Tooltip | Phase |
|---|---|---|---|---|
| `#blackout-btn` **NEW** | off | BLACKOUT | BLACKOUT · Esc. Every laser dark now, test patterns too, and it stays dark: cue presses wait. Hold it for 1 s to bring the light back. | P3 |
| `#blackout-btn` | on | BLACKOUT ON · hold 1 s | Hold for 1 s, then let go: the held cues and the vibe's bed come back. | P3 |
| `#output-held-chip` | after ■ | STOPPED · 2 cues held | ▶ or Space brings them back. A cue you start now plays on its own, and these are let go. | P3 |
| `#output-held-chip` | BLACKOUT | BLACKOUT · 2 cues held | Nothing lights until BLACKOUT is held for 1 s. Then these come back. | P3 |
| Transport → BLACKOUT **NEW** | off / on | BLACKOUT (Esc) / BLACKOUT is on (greyed) | — | P3 |
| `#vibe-banner` (Perform) | BLACKOUT | BLACKOUT · hold BLACKOUT 1 s to bring the light back; with cues held: BLACKOUT · 2 cues held · hold BLACKOUT 1 s to bring them back | — | P2 (count), P3 (hint) |
| `#vibe-pad-blackout-now` | on | ON · hold 1 s | — | P3 |
| notice (`h/show-notice`, `:info`) | ▶, Space or a tap during BLACKOUT | BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back. | — | P2 (▶, Space), P3 (tap) |
| `#projector-pattern-note` | BLACKOUT | BLACKOUT is on: the test pattern and Identify stay off until the light comes back. | — | P2 |
| `#keyboard-reserved` (Settings) | — | Escape is reserved for BLACKOUT. | — | P3 |
| `#stop-btn` (■) | playing | (icon) | Stop · Space. The cues wait for ▶; a cue you start next plays on its own. Test patterns go off. | P4 |
| `#play-btn` (▶) | stopped | (icon) | Resume 2 cues · Space, or Play · Space; during BLACKOUT the notice's sentence | P4 |
| Transport → Play / Stop | — | Play / Stop (was "Stop (blackout)") | — | P4 |
| `#stream-btn` | streaming / off | Stop streaming / Stream | Close every laser's stream. They go dark, and Stream opens them again. BLACKOUT (Esc) goes dark at once and keeps the streams open. / Open a stream to every laser that is on. | P4 |
| `#now-playing-held` (Shows bar) | after ■ / BLACKOUT | HELD | Stopped: ▶ resumes it. / BLACKOUT holds it: hold BLACKOUT 1 s to bring it back. | P4 |

P4's files: `views/toolbar.clj` (`:53-56`, `:305-315`), `views/components/title_bar.clj` (`:152`), `views/components/now_playing.clj` (`:213-220`), `README.md` (`:46`). Words only. The stream button says "Stop streaming", not the reports' "Stop output". "Stream" stays its off label, because other screens point to it by that name ("NO OUTPUT: press Stream", `subs.clj:2929`; "Turn on Stream to see it on the laser", `projectors.clj:598`). "Output" already means four things (HX-3).

The design language keeps red for BLACKOUT alone (`designs/01-design-language.md:8`). This plan adds red only on the BLACKOUT button, and its red is the BLACKOUT token honest-status adds to `theme.clj` (vermillion `#D55E00`, the design language's BLACKOUT colour), or the BLACKOUT pad's current colour until that token lands. Show Lock's red (`css/vibes.clj:101-102`) is honest-status's and HX-1's to move.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:playback :playing?]` (`domains.clj:67-68`) | app state, session | as today (`timing.clj`, `activate-cue`, `install-chase`; the light coming back through `:transport/play`, from P3 on the hold's release); kept false by `wrap-blackout` while BLACKOUT is on | no: not a document root (`state/history.clj:68-71`) |
| `[:playback :active-cues]` (`:75-86`) | app state | `activate-cue`, which now also lets held intents go | no |
| `[:playback :chase-stopped]` (`:89-90`) | app state | also `activate-cue`'s `let-go-of-held` (a NEW writer) | no |
| `[:vibe-runtime :blackout?]` (`:128-129`) | app state, session | `engine/press`, `engine/blackout-on` (on); the hold's release (off); kept by `reset-session` from P3 | no |
| `[:vibe-runtime :held :blackout]` (`:130-131`) | app state | `engine/press` while on (NEW); cleared by `release`, `release-all`, `let-go-of-stuck` | no |
| `[:projector-ui :calibrating-projector-id]`, `[:projector-ui :identify]` (`:398-403`) | app state, session | also `handle-transport-stop` (NEW: cleared) | no |
| `[:ui :notice]` (`:168-169`) | UI state | the refusals, through `h/show-notice` | no |
| `engine/restore-hold-ms` **NEW** | a constant (1000), not saved | — | — |

The view state is all in subscriptions. **NEW** `subs/dark-status` is `{:state :blackout|:stopped :held n :chip "…" :line "…"}`, or nil while the show plays or nothing waits. Its consumers are the chip, the BLACKOUT button, Perform's banner and, when it exists, honest-status's band. The button's progress bar gets the hold's `:at` as its user data; it never reads state from a listener (`docs/STALE_CLOSURES.md`).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:transport/stop` | yes (`timing.clj:441`) | `toolbar.clj:57`, `title_bar.clj:154`, `engine.clj:490`, `triggers.clj:172` (`:stop-all`) | yes; also clears the pattern and Identify (P2) |
| `:transport/play` | yes (`timing.clj:440`) | `toolbar.clj:57`, `title_bar.clj:154` | yes; refused during BLACKOUT (P2) |
| `:grid/trigger-cell`, `:grid/activate-cell`, `:shows/play`, `:shows/toggle-play`, `:shows/toggle-run`, `:timeline/play`, `:timeline/toggle-play`, `:vibe/press` HIT, ACCENT, FLASH | yes | `grid_cell.clj:176-178`; `triggers.clj:98`, `:164-167`, `:183-184`; `show_table.clj:538`, `:556`, `:594`; `now_playing.clj:166`; `timeline_editor.clj:427`, `:699`; `vibes.clj:77`; `triggers.clj:128` | yes; `activate-cue`'s rules (§7.1) |
| `:show-clock/apply-chase` | yes (`timing.clj:447`) | the show clock's report, through `:show-clock/read` (`timing.clj:211-214`) | yes; held during BLACKOUT by `wrap-blackout` |
| `:vibe/press`, `:vibe/release` `{:role :blackout}` | yes (`vibes.clj:227-228`) | `vibes.clj:77-79` (pads, and the toolbar button NEW), `triggers.clj:128` (a learned key or note) | yes; the hold (P3) |
| `:vibe/blackout-on` | **NEW** (P3) | `title_bar.clj` (Esc), `triggers.clj:173` | yes; on only |
| `:vibe/pointer {:role :blackout}` | yes (`vibes.clj:241`) | `vibe_pads.clj:87-90`, the toolbar button NEW | yes |
| `:input/cancel-learn` | yes (`input.clj:666`, `:776`) | `key_triggers.clj:57-58` | yes; Esc is now consumed with it |
| `:projectors/toggle-calibration`, `:projectors/identify` | yes | `projectors.clj:620`, `:629` | yes; refused during BLACKOUT (P2) |
| `:idn/stop-multi-streaming` | yes (`connection.clj:22-26`) | `toolbar.clj:313-315` | yes; unchanged |
| `:dispatch-later` (the notice's clear) | yes | `h/show-notice` | an existing effect |

No new effect key, no new thread, no I/O.

## 7. Data examples and invariants

The whole table, with EDN before and after for each row, is 01-contract.md. Here are the two rules everything hangs on.

### 7.1 `activate-cue` (P2)

| Playback before | `:dark?` | After |
|---|---|---|
| `{:playing? true :active-cues {A a}}` | false | `{:playing? true :active-cues {A a, K k} :active-cell K}` (unchanged) |
| `{:playing? false :active-cues {}}` | false | `{:playing? true :active-cues {K k} :active-cell K}` (unchanged) |
| `{:playing? false :active-cues {A a, B b}}` (after ■) | false | `{:playing? true :active-cues {K k} :active-cell K}`: A and B let go |
| `{:playing? false :active-cues {[:show s] {:chasing? true :timeline? true :chase-id e}}}` | false | `{:playing? true :active-cues {K k} :chase-stopped {[:show s] e}}` |
| `{:playing? false :active-cues {A a}}` (BLACKOUT) | true | `{:playing? false :active-cues {A a, K k} :active-cell K}` |
| `{:playing? false :active-cues {A a}}`, starting A again (Retrigger) | false | `{:playing? true :active-cues {A a'}}` |

### 7.2 Invariants (each is a test, §8)
1. While `[:vibe-runtime :blackout?]` is true, `[:playback :playing?]` is false after every event.
2. Only a release of a hold that began while BLACKOUT was on, `restore-hold-ms` or more after its press, turns BLACKOUT off (and File → Open and New no longer do). Esc, the menu and `:vibe/blackout-on` only turn it on.
3. A start that opens a stopped transport leaves only its own intent; timecode may install markers after it.
4. A start during BLACKOUT changes `:active-cues`, never `:playing?`.
5. Stop keeps every intent (the walk's rule today, kept).
6. After Stop or BLACKOUT on, no pattern and no Identify is on; during BLACKOUT neither can be turned on.
7. The light coming back keeps every intent, and its `:transport/play` runs inline in the same turn (`core.clj:31-33`), so nothing runs between BLACKOUT going off and the held cues lighting.
8. Removing a cue never starts the transport (`cue_timing.clj:353-367`, kept).

## 8. Phases and tests

Each phase is one branch, merged on its own, in this order. P2 and P3 share `engine.clj`'s BLACKOUT code, so one agent does both.

**P1 · Pin today** (S · Tier 2, the pin) · branch `dark-means-dark/p1`
- Files: **NEW** `test/laser_show/events/dark_contract_test.clj` only.
- Tests: `laser-show.events.dark-contract-test/r01-stop-test` … `r19-undo-while-dark-test`, one per row that exists today (R6, the toolbar button, comes with P3). Each asserts the contract's "today" column. Its fixture `dark-contract-world` is `domains/build-initial-state` with cues at `[0 0]` (Toggle), `[1 0]` (Retrigger) and `[2 0]`, a show `s1` and a show `tc` that follows timecode, a starter vibe (bed `[0 1]`, HIT `[0 0]`), lasers `:p1` and `:p2` and streaming on. The helper `dark-contract-run` sends an event through `events/handle-event-pipeline` and runs the events it dispatches inline, as `transport-walk-test`'s `run` does (`transport_walk_test.clj:102-116`).
- Commit: `test(dark): pin what Stop, Play, Esc, BLACKOUT and the starts light today (dark-means-dark 01 R1-R19)`.

**P2 · Nothing unasked lights after Stop or during BLACKOUT** (M · Tier 2) · `dark-means-dark/p2` · LV-1, RS-4 (its Stop half), decisions 1, 4, 7
- Files: §4.1.
- Flips R1 and R7 (the pattern goes off), R3, R8, R9, R11 and R13.
- New tests:
  - `laser-show.animation.cue-timing-test/start-after-stop-lets-the-held-cues-go-test` and `start-in-the-dark-joins-the-held-cues-test` (§7.1's rows).
  - `laser-show.events.timing-handlers-test/play-is-refused-during-blackout-test`, `stop-turns-the-test-pattern-and-identify-off-test`, and `the-pipeline-keeps-blackout-dark-test` (a chase On through `events/handle-event-pipeline` during BLACKOUT).
  - `laser-show.events.projector-handlers-test/blackout-refuses-the-test-pattern-and-identify-test`.
  - `laser-show.ui-test.dark-controls-test` (**NEW** namespace, `test/laser_show/ui_test/dark_controls_test.clj`; fixtures `fixtures/with-toolkit` once and `fixtures/with-app` each, as `toolbar_test.clj:15-16`; the starter grid): `start-after-stop-plays-alone-test` and `grid-click-during-blackout-waits-held-test`.
- Tests that change with it:
  - `shows-handlers-test/play-rules-test`: the "a held transport resumes" block becomes "plays alone".
  - `shows-handlers-test/play-resumes-held-transport-test`, renamed `play-after-stop-plays-alone-test`.
  - `subs-test/blackout-banner-is-honest-test`, and `perform-test/blackout-pad-shows-banner-and-dims-the-rest-test`'s grid-cue block: held, not lit.
  - `engine-fuzz-test/engine-invariants-hold-for-random-events-test`: it adds invariant 1.
  - `transport-walk-test/transport-invariants-hold-for-random-steps-test`: BLACKOUT steps (3 % of steps) and invariants 1, 3 and 4. Run `TRANSPORT_FUZZ_SEEDS=200` and `VIBE_FUZZ_SEEDS=200` before merging.
- Must pass unchanged (safety pins): `multi-engine-test/blackout-hides-the-test-pattern-test`, `blackout-leaves-a-grid-cue-alone-test` (its assertion stays; its message says the render masks only the pattern, and the transport keeps the show dark), `identify-flashes-then-stops-test`, and the frame contact sheets. No frame changes: the render isn't touched.

**P3 · One BLACKOUT on every tab** (M · Tier 2) · `dark-means-dark/p3` · LV-2, LV-7 (BLACKOUT), IN-2, 09 task 18, decisions 2, 3, 5, 6, 8
- Files: §4.2.
- Flips R4, R5, R7, R12 (the gesture), R16, R17 and R18, and adds R6.
- New tests:
  - `laser-show.vibes.engine-test/blackout-on-is-idempotent-test`, `a-press-while-dark-starts-a-hold-test`, `a-hold-of-a-second-brings-the-light-back-test`, and `a-short-or-lost-hold-never-restores-test` (a short release, `release-all`, the watchdog).
  - `laser-show.events.handlers.triggers-test/saved-blackout-action-turns-blackout-on-test`.
  - `laser-show.subs-test/dark-status-test`.
  - In `dark-controls-test` (its fixtures, plus its own `dark-controls-input-mapper`, written like the private `with-input-mapper` in `keyboard_trigger_test.clj:36`, for the learn): `toolbar-blackout-goes-dark-on-every-tab-test` (a press on each of the eight tabs), `toolbar-blackout-hold-brings-the-light-back-test` (a real 1.2 s press, then a 0.3 s one that doesn't restore), `focus-loss-during-the-hold-never-restores-test`, `^:os-specific escape-turns-blackout-on-test` and `^:os-specific escape-during-a-learn-only-cancels-it-test`.
- Tests that change with it:
  - `engine-test/blackout-is-sticky-test` ("pressed again" becomes "held 1 s") and `blackout-off-restores-the-bed-test`.
  - `vibes-test/unblackout-restarts-the-timer-test`, and the BLACKOUT steps of `engine-fuzz-test` (off is now a press plus a release ≥ 1000 ms later).
  - `keyboard-test/decide-table-test` (Escape: consumed while learning).
  - `keyboard-trigger-test/escape-cancels-learn-test` (still playing, BLACKOUT off) and `escape-always-stops-test` (BLACKOUT on).
  - `toolbar-test/escape-in-the-bpm-field-stops-the-show-test`, renamed `…-turns-blackout-on-test`.
  - `menu-bar-test/transport-menu-has-one-play-stop-item-test` (`["Play" "BLACKOUT" "Retrigger"]`), and `fullscreen-follows-the-main-window-test`'s Escape block (BLACKOUT on, still fullscreen).
  - `settings-test/keyboard-card-has-its-switch-test`.
  - `persistent-test/session-reset-clears-vibe-runtime-test` (it keeps `:blackout?`).
  - `perform-test/blackout-pad-shows-banner-and-dims-the-rest-test` (the hold).
  - `show-lock-test/locked-allows-performance-events-test` (`:vibe/blackout-on` and the hold).
  - `toolbar-test/stop-shows-output-off-and-held-cells-test` (the chip: "STOPPED · 2 cues held").

**P4 · Words that say which stop is which** (S · Tier 0) · `dark-means-dark/p4` · ER-12, HX-3, FR-4 (its two Stops and ▶)
- Files: §4.3's P4 rows.
- New test: `laser-show.ui-test.toolbar-test/stream-button-says-what-it-stops-test`.
- Tests that change with it: `toolbar-test/stop-shows-output-off-and-held-cells-test` (the tooltips), `toolbar-follows-published-start-progress-test` (`:341`), `streaming-status-test/toolbar-shows-streaming-n-of-m-test` and `no-projectors-enabled-links-to-the-projectors-tab-test` ("Stop streaming"), `now-playing-test/held-chip-while-stopped-test`, `menu-bar-test/transport-menu-has-one-play-stop-item-test` ("Stop").

Before each merge, run the phase's tests and the related namespaces (`clj -M:<platform>:test dark`, `-n laser-show.vibes.engine-test`, and the UI namespaces above), as the `targeted-ui-testing` skill says. The full suites run once on the merged tree. Lint and the reflection check stay clean. P2–P3 touch no type-hinted directory except `animation/` (`cue_timing.clj`), and they add no interop there.

*Unverified (no performance claim is made):* `wrap-blackout` adds one `get-in` pair per event on the event thread, and nothing touches the 60 Hz show clock or the engines' threads. If anyone doubts it, the probe is the scorecard (`clj -M:<platform>:test scorecard`) with a `handle-event-pipeline` entry before and after.

## 9. Out of scope, and alternatives considered

**Alternatives**
- **A1 · BLACKOUT in the render** (V2 B): `projector-frame` sends nothing at all while `:blackout?`. It's the strongest guarantee, but it reverses O4 C and changes a safety-stage function and a safety test's expected value (`blackout-leaves-a-grid-cue-alone-test`). The pipeline invariant gives the same result one layer up. It's kept as the fallback if you want both.
- **A2 · A hold per cue**: `[:playback :held]` as a set, so a start after ■ plays alone while the others stay held for ▶. It's truer to "Resume N cues", but it changes the transport model: `show-time/active-runs` (`show_time.clj:476-500`) filters, the held and lit counts change, `install-chase`'s authority changes, and ▶ needs a restart per cue. Decision 1's ★ gets the same "nothing unasked lights" for one local rule.
- **A3 · Starts join the held cues after ■ too.** `activate-cue` would need no `:dark?`. But "■, then click B" would show nothing, and ▶ would bring back the old look with B: LV-1 again, one press later.
- **A4 · Esc stays Stop, and BLACKOUT gets its own key** (Shift+Esc, F12). That's two stop keys. Esc is already the reserved panic key (D10 A, QLab's model, r04 §5).
- **A5 · The light comes back at the 1 s mark, while still held.** It needs a `:dispatch-later` per hold and a check that the same hold is still down. A release is how VIBE's lock already works (`engine.clj:459-469`), and it's pure.
- **A6 · An E-stop tied to the hardware interlock** (README §5 Q5). The software BLACKOUT "is not the E-stop and should never be presented as one" (r04 §5). The words never call it one.

**Replace or refactor (rule 12): refactor in place.** `activate-cue` keeps its signature and gets one option more. Its three callers are listed in §1.2. The transport stays one flag, and BLACKOUT stays V2 A's flag in the vibe layer. Nothing is replaced.

**Later work (not here)**
- Esc in the editor windows (cue, effect chain, timeline) keeps its local meaning there. Those windows have no menu bar. A learned BLACKOUT key already works in them (`views/key_triggers.clj:2-4`).
- An undo while dark can change which cue a held intent plays (LV-6), so the light coming back can show a cue nobody started. That belongs to a plan for mid-show slips.
- A "Clear held" action on the chip; ▶ with nothing held still opens an empty transport (`domains.clj:68`); LV-8's beat 1 at Play.
- LED feedback for BLACKOUT on a controller (controls-map's later work).
- The Intensity effect called "Blackout" (`animation/effects/intensity.clj:43-51`) still shares the word (HX-3's third meaning). Renaming its label, not its saved `:blackout` id, belongs to the glossary pass (overview Q14).

**Where this meets the other plans**
- **honest-status** reads `subs/dark-status` (P3) for its BLACKOUT row. Until then it can read `subs/vibe-blackout?` (`subs.clj:2295-2298`), whose meaning this plan keeps. The refusal goes through `h/show-notice`, so wherever that plan puts notices, this one follows. This plan works without the band: the button, the chip, the dashed cells and Perform's banner say it on every tab.
- **controls-map** takes Esc's rule from decision 6, and extends it to its Map mode: while Map mode is on (its NEW `input/map-mode?`), Esc ends Map mode and any learn it has armed (`:input/map-mode-off`) and goes no further, the same rule as a waiting learn. A learn waits when `[:ui :input-learn :active]` is set and its owner isn't `:settings` (`key_triggers.clj:47-48`); then its chip may say "Esc cancels". Map mode can be on with nothing armed, so P3's `keyboard/decide` change consumes Esc when a learn waits **or** Map mode is on, and controls-map's handler decides which of the two to end.
- **audition**: an off-air preview writes no `[:playback :active-cues]` intent, so these rules don't touch it. An editor's live ▶ goes through `activate-cue` and follows R3 and R8.
- **safe-by-default**: its rig check reads the same `[:projector-ui :calibrating-projector-id]` that Stop and BLACKOUT now clear.
- **plugins** (Proposed): `:vibe/blackout-on` is PL-8's "press BLACKOUT on". Its G4/G5 rows name `:vibe/press :role :blackout`, which while dark now starts a hold. G4 refuses that already.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| pin | `dark-means-dark/p1` | `dark_contract_test.clj` | `-n laser-show.events.dark-contract-test` | — |
| gate + BLACKOUT (one agent) | `dark-means-dark/p2`, then `/p3` | §4.1, §4.2 | §8's P2 and P3 lists | p1, then p2 |
| words | `dark-means-dark/p4` | §4.3's P4 rows | §8's P4 list | p3 (it shares `toolbar.clj` and `title_bar.clj`) |

`^:timing` tests and the 200-seed sweeps wait until no lane is running (AGENTS.md).
