# One at a time: a grid column that plays one cue

**Status:** Built on `one-at-a-time/build`, awaiting integration: P0 `d6904671`, P1 `2ecc39a9` to `372c620e`, P2 `73f23565`, deslop `1560a40f`, review fixes `615eca19` to `7141e015`; as built: [as-built-p0-p2.md](as-built-p0-p2.md) (owner: all ★, 2026-12-15; go, 2026-12-22)   **Last verified against:** 853fac6b (start path re-checked: it still fits; §1 to §8 cite HEAD)
**Depends on:** none (grid-addressing P1 is on master, `6770f13d`)   **Supersedes:** none   **Related findings:** beyond-gaps BG-7; ux-review 04 LV-11 (`plans/2026-12-03-ux-review/04-live-operation.md:185-189`), its feature 3 sketch (`:263-264`) and Q6 (`:327`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. The frozen rows and EDN are in [01-contract.md](01-contract.md).

## Start here

**Answered (owner, 2026-12-15):** "let's implement each of these": every ★ is taken. estop-and-blackout landed on master at `dce04a40` (its plan is done and deleted; its copy is at `a6764777`), so P0–P2 can start. The owner said go on 2026-12-22.

- **The gap (BG-7).** Every grid cue adds a layer. To change the look from A to B you stop A, then start B: two clicks, with a dark gap between them, or a doubled frame if B goes first. With three cues up you also have to find which one to stop (LV-11).
- **What BEYOND has** (5.8's main window captions, proj-beyond-fb `_temp/calib/dfm58/TMAINFORM.dfm`): click modes *One cue* and *Multi cue* beside Toggle, Restart, Flash, Transition and Flash-Solo; an Auto-stop menu (when a cue is triggered on the same page, on any page, or never; "2 per Grid" to "8 per Grid"); "One Cue in the entire workspace" and "One cue Per projection zone". *Transition* is a crossfade with a time (a shipped MIDI profile sets it to 0.1–10 s: proj-beyond-fb `beyond58/docs/midi-profile-samples.md:86`). This plan takes the idea, not that design.
- **This app's version.** A column can be set to **One at a time**, from the column number's menu, where its target is set. A press on a cue in that column then stops every other cue in that column, in the same event that starts the pressed one. The show clock's next frame draws the new cue and not the old one, so there's no gap and no doubled frame. With a column target (column 1 → Left), it's also "one cue on Left at a time".
- **Tier 2:** a new saved key in the show (the `[:grid]` row of `project-metadata.edn`, `persistent-state-mapping`), and it changes what a start does to held cues under BLACKOUT and E-STOP (tier 2 item 5). It only ever stops cues. It never lights one.
- **Phases:** P0 pins today's layering. P1 is the rule, the saved switch, Show Lock, undo, Save and Open. P2 is the menu item and the header's mark. P3 exists only if Q4 isn't ★.
- **Built:** P0 `d6904671` (the pin). P1 `2ecc39a9` (`let-go`), `2d3b930b` (`press-cue`), `673af2d2` (the saved switch, undo, Show Lock, Open), `2169dc13` (the handlers, O1–O17; O17 later folded into persistent-test), `199bef93` (dark contract, open sweep, trigger walk I-5, vibe walk), `372c620e` (rig shows, history-test). P2 `73f23565` (the menu item and the header mark), deslop `1560a40f`. **Next is** the integrator: the full suites, the 200-seed trigger and vibe sweeps, CI (as-built note). P0–P2 were built in order by one agent on one branch `one-at-a-time/build` (from 853fac6b). The start path (`grid.clj`, `cue_timing.clj`) was re-read at 853fac6b and still fits: since 113fbdec a cue's own `:held` mode plays while its pad or key is held, through `activate-key`, so `press-cue` there covers it too.

### Questions for the owner (rule 13)

**Q1. What plays one at a time.** This decides which cues stand in for each other when you press one.
- ★ **A. A column, switched on in its number's menu.** One cue per column, like a track in Ableton's session view or a Launchpad column. A cue moved into the column joins it, as with a column target. With column targets set, it's one cue per group too, with no new rule about targets, and a cue whose target steps (target-steps) is in its column like any other. Cost: P1 + P2.
- B. A row. The row letters become a menu. Rows are already what "Make vibes from rows" turns into HIT pools (`vibes/library.clj:376-393`), and HIT already plays those one at a time. Cost: P1 + P2, plus a new row header control.
- C. A named group set on each cue in the cue editor ("Beams"), anywhere on the grid, like a drum machine's choke group. Cost: about one more phase: the field, a list of groups, and a mark on every cell so you can see which group it's in. It's saved on the cue.
- D. By where cues draw (BEYOND's one cue per projection zone): a press stops every cue that can reach a laser the pressed cue can reach. A cue whose target steps (target-steps) counts every group any of its steps lights, never the step lit at the press. That step lives only in the show clock (target-steps §5), and a press on beat 1 and a press on beat 2 must do the same thing. Cost: about one more phase. A cue on All stops everything, an item with its own target counts, and the answer changes when the rig changes.
- Blocks P1.

**Q2. Vibe keys.** HIT already replaces its own last HIT, and a solo FLASH steps the others aside (§1). The question is how vibe keys and a One at a time column meet.
- ★ **A. Vibe keys keep their own rules and never stop a cue by this one. A grid press does stop a vibe's cue in its column.** Then "one at a time" is always true right after you press. Cost: a bed sharing that column stops until the next vibe change. The engine already forgets a voice whose cue something else stopped (`vibes/engine.clj:20-22`, `:38-46`).
- B. Vibe keys follow the column too. A HIT in column 3 stops the grid's cue there, and the bed if the bed is in that column. A solo FLASH's release can't bring back a cue the column stopped.
- C. Neither stops the other. A column can show a grid cue and a vibe's cue lit together.
- Blocks P1.

**Q3. A binding set to While held, in a One at a time column.** You hold a pad, B replaces A, then you let go.
- ★ **A. The column goes dark.** The release stops what the press started, as today. A doesn't come back.
- B. A comes back, from its top, as a solo FLASH's ducked cues do (`engine.clj:272-288`). Cost: a session map of what each hold replaced, checked again at the release (A edited, moved, deleted or started since).
- Blocks P1.

**Q4. The swap itself.**
- ★ **A. A cut.** A's last frame, then B's first frame, at the next tick (60 a second). Nothing on the frame path changes.
- B. A short crossfade (for example 200 ms): A fades out while B starts. Both are drawn together for that long, and lasers share scan time, so both shapes thin out and flicker more while it lasts. Cost: P3 on the render path (the show clock keeps A's run while it fades, the frame service scales its colour), a setting, and a contact sheet.
- C. On the beat: the swap waits for the next beat, and A plays until then. Cost: P3, a delayed let-go in the show clock. The press no longer acts at once.
- Blocks P3 only.

**Q5. The words.** ★ **"One at a time"** in the menu, the header reading "3 · 1×", and the tooltip "Column 3 plays one cue at a time: a press stops the others here". · "Solo". · "Exclusive". Blocks P2.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

**Every way a cue starts, and what it does to the others:**

| Way in | Dispatched from | Handler | Other cues |
|---|---|---|---|
| Grid click | `views/components/grid_cell.clj:318` `:grid/trigger-cell` | `events/handlers/grid.clj:54-59` → `trigger-key` (`:29-41`): Toggle stops a playing cue (`events/helpers.clj:148-159` `toggle-chase`), else starts; Retrigger starts a new run; a `:held` cue does nothing on a click | untouched |
| A key, MIDI note, OSC address or gamepad button bound to the cue (`:trigger-cue` in `[:config :input :trigger-map]`, `state/domains.clj:265-266`) | `input/mapper.clj:29-55` `:trigger/input` → `events/handlers/triggers.clj:124-147` → `:grid/trigger-key` (`:75-77`) | as a click (`trigger-key`) | untouched |
| The same binding set to While held (`:behavior :momentary`), or bound to a cue whose own mode is `:held` (`as-held`, `triggers.clj:117-122`) | `triggers.clj:14-30`, `:69-71`: `:grid/activate-key` on press, `:grid/release-key` on release | `grid.clj:43-53` `activate-key`, `release-key`: starts, then stops | untouched |
| A pad press on a `:held` cue | `grid_cell.clj:319-320` `:grid/pointer`, `:grid/pad-release` | `grid.clj:61-77` `pad-press` → `activate-key`; the release → `release-key` | untouched |
| HIT, ACCENT (vibe pools) | `:vibe/press`, `vibes/engine.clj:434-453` | `press-pool` (`:227-249`) stops the role's last voice (`:239`), then plays the next pick (`:242`) | **HIT already replaces**, but only its own last HIT. It never stops a cue the grid started |
| FLASH, the bed | `engine.clj:318-341`, `:156-164` | FLASH lets go of its last (`:331`); solo, it ducks HIT, ACCENT and the bed until it is released (`:307-316`, `:272-288`). One bed per vibe | ducked, not stopped |
| A show: the Shows tab's Play | `events/handlers/shows.clj:112-132` | stops the show last played by hand, then starts (TS-9) | one show at a time by hand; grid cues untouched |
| A show: its binding (`:toggle-show`), the timeline's Play | `triggers.clj:82-83` → `shows.clj:95-104`; `events/handlers/timeline.clj:563-575` | starts | untouched |
| Timeline clips | – | a clip is an item of its show (`timeline/model.clj:1-6`), drawn under the show's one key `[:show id]`; never a grid start | – |
| Timecode or the CDJs taking a cue over | the show clock → `:show-clock/apply-chase` (`events/handlers/timing.clj:220-250`) | `install-chase` (`:207-219`) puts `{:chasing? true …}` | untouched |

- Every grid start goes through `playback/start-cue` (`timeline/playback.clj:75-88`), then `cue-timing/activate-cue` (`animation/cue_timing.clj:295-311`). That adds one intent to `[:playback :active-cues]` (`state/domains.clj:34-45`).
- The only thing a start stops today is the held cues: while the transport is stopped (Space), a start lets them go, so it plays alone (`let-go-of-held`, `cue_timing.clj:280-286`; `:300-302`). Since estop-and-blackout S2, a start during BLACKOUT brings the held cues back with it (`:resume?`), and one during E-STOP joins them (`:dark?`). `ex/start-opts` gives both.
- **Trigger modes.** A cue's `:trigger-mode` is `:toggle` (the default), `:retrigger` or `:held` (it plays while its pad or key is held) (`events/handlers/cue_chain.clj:194-199`). The toolbar's Trigger combo overrides it for every cue (`[:config :cue :trigger-mode]`, `state/domains.clj:267-268`, `events/handlers/timing.clj:314-318`). `ex/trigger-mode` (`state/extractors.clj:46-55`) resolves the two. A binding's While held is its `:behavior`; a `:held` cue's binding is made While held (`as-held`).
- **Why two clicks show a gap or a double.** Each tick, the show clock builds its runs from the intents (`animation/show_time.clj:192-229`, `reconcile-runs`) and renders them in intent order (`active-runs`, `:552`). Two clicks are two events, and every tick between them draws what's left: nothing (A stopped first) or both (B started first).
- **A column's settings today:** only a target, `[:grid :column-targets] {col target}` (`state/domains.clj:132-133`). It's saved in the `[:grid]` row (`:500-501`) and restored by undo (`state/history.clj:302`). It's set from the column number's menu (`views/components/target_control.clj:192-212`, `:grid/set-column-target` at `events/handlers/grid.clj:182-188`), with the undo label "Change Column Target" (`events/handlers/history.clj:216`), and refused under Show Lock (`events/show_lock.clj:37`).
- The grid is 8 columns (`state/extractors.clj:67-69`). Play keys are `[:cue id]`, the handlers resolve a slot to a key, and `state.grid/column` gives a key's column (`state/grid.clj:138-141`).

## 2. Root cause

A start only adds. Nothing in the show says which cues stand in for each other, so the event that starts B can't stop A, and the performer stops A by hand in a second event.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `cue-timing/let-go-of-held` (`cue_timing.clj:280-286`) and S2's `let-go-all` (`:288-293`) | Their shared body becomes NEW public `let-go`: each key's intent removed, and a chased one stopped for its episode (`[:playback :chase-stopped]`, `domains.clj:48-49`). Both call it |
| `playback/start-cue` (`[state k opts]`, `playback.clj:75-88`) | NEW `press-cue` calls it after the let-go |
| `state.grid/column` (`state/grid.clj:138-141`) | a key's column |
| `[:grid :column-targets]`'s saved row, undo restore, Show Lock entry and header menu (§1) | the same four places hold the new key |
| `target_control/check` (`target_control.clj:83-84`) | the menu item's ✓ |
| `engine/live?`, `forget-stale` (`vibes/engine.clj:20-22`, `:38-46`) | they already drop a voice whose cue something else stopped, so the engine doesn't change (Q2 A) |
| `persistent/opened-bpm` (`state/persistent.clj:273-275`) in `apply-loaded-project` (`:277-297`) | the model for NEW `opened-columns`, the one reader of the saved set |

No new namespace. `press-cue` belongs beside `start-cue`, which is documented as "how a press starts any cue" (`playback.clj:1-5`). `timeline.playback` may require `state.grid`: `timeline.shows` already does (`timeline/shows.clj:10`), and `state.grid` requires neither.

## 4. Changes per namespace

**P1:**
- `laser-show.animation.cue-timing`: NEW `let-go [playback ks]`. It leaves `:playing?` and `:active-cell` alone (the start that follows sets them). `let-go-of-held` and `let-go-all` call it.
- `laser-show.timeline.playback`:
  - NEW `one-at-a-time? [state col]`: is col in `[:grid :one-at-a-time]`?
  - NEW `press-cue [state k opts]`: when k is a cue key whose column is one at a time, it lets go of every other cue key in `:active-cues` in that column (lit or held, chased ones included), then calls `start-cue`. Otherwise it calls `start-cue` alone. A show key `[:show id]` is in no column.
- `laser-show.events.handlers.grid`:
  - The trigger and activate paths (`trigger-key` and `activate-key`, `grid.clj:29-47`; a `:held` cue's pad press goes through `activate-key`) call `press-cue` where they call `start-cue`. Toggle's stop path, the release path (`release-key`, `:49-53`) and the vibe engine's `start` (`engine.clj:24-30`, Q2 A) keep `start-cue`.
  - NEW `:grid/set-one-at-a-time {:col :on?}`. It refuses a `:col` that isn't a nat-int. It never starts or stops a cue.
- `laser-show.state.domains`: `grid` (`:122-133`) gains `:one-at-a-time {:default #{}}`, with its doc. The `[:grid]` row's `:keys` and `:document` gain it (`:500-501`).
- `laser-show.state.history`: `restore-document` (`:293-310`) restores `[:grid :one-at-a-time]` beside `:column-targets` (`:302`).
- `laser-show.events.handlers.history`: label `:grid/set-one-at-a-time "Set One at a Time"` in `event-descriptions` (`:204-216`).
- `laser-show.events.show-lock`: `:grid/set-one-at-a-time` joins `blocked-events` (`:15-47`). Presses aren't refused, so the rule still acts under the lock.
- `laser-show.state.persistent`: NEW private `opened-columns` in `apply-loaded-project` (`:277-297`). It keeps the nat-ints of a saved collection as a set, and anything else opens as `#{}`. A column with no cues in it does nothing.

**P2:**
- `laser-show.views.components.target-control/column-target-header` (`:192-212`): after the target rows, a separator and NEW item `:id (str "grid-column-one-" col)`, text `(check on? "One at a time")`, `:on-action {:event/type :grid/set-one-at-a-time :col col :on? (not on?)}`. The set carries its value, so a repeat of a queued map does nothing (docs/STALE_CLOSURES.md). When on, the label gains "1×" ("3 · 1×", "3 · L · 1×"), the NEW style class `grid-column-header-one`, and the Q5 tooltip.
- `laser-show.subs.routing`: NEW `one-at-a-time? [context col]` beside `column-target` (`subs/routing.clj:54-57`).
- `laser-show.css.zones` (`css/zones.clj:81`, beside `grid-column-header-set`): `grid-column-header-one`, from a `theme/semantic-colors` colour.

**P3** (only for Q4 B or C): written once the owner picks. It touches `animation/show_time.clj` and `services/frame_service.clj` (or the delayed let-go), with a contact sheet before and after.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:grid :one-at-a-time]` `#{col …}` NEW | document (`project-metadata.edn`, `[:grid]` row) | `:grid/set-one-at-a-time`; Open (`opened-columns`); New (the default `#{}`) | yes, "Set One at a Time" |
| `[:playback :active-cues]` | session | `press-cue` removes column-mates (P1); otherwise as today | no |
| `[:playback :chase-stopped]` | session | `let-go`, for a chased column-mate | no |
| the column header's checked state | UI, derived | `subs.routing/one-at-a-time?` | – |

No runtime atom, thread or device changes. The show clock reads the intents as it does now. The extra work is one scan of `:active-cues` per press, on the event thread. The tick path is unchanged (Q4 A).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:grid/trigger-cell` / `:grid/trigger-key` | yes | `grid_cell.clj:318`; `triggers.clj:75-77` | yes; it now goes through `press-cue` |
| `:grid/activate-key`; `:grid/pointer` (a `:held` cue's pad) | yes | `triggers.clj:19-21`; `grid_cell.clj:319` | yes; `press-cue` |
| `:grid/release-key`; `:grid/pad-release` | yes | `triggers.clj:19-21`; `grid_cell.clj:320` | unchanged |
| `:grid/set-one-at-a-time {:col :on?}` | NEW | the column header's item (P2) | yes |
| `:vibe/press`, `:shows/*`, `:timeline/play`, `:show-clock/apply-chase` | yes | §1 | unchanged: they never stop a cue by this rule |
| effects | none new | – | – |

## 7. Data examples and invariants

The fixture: column 2 (on screen "3") is one at a time. A3 = `[2 0]` holds `#a` (Toggle), B3 = `[2 1]` holds `#b` (Toggle), C3 = `[2 2]` holds `#c` (Retrigger), A6 = `[5 0]` holds `#x` in a plain column. `[:cue #a]` is written `#a`, and runs `r1 …`. Each row is one test (01-contract.md §1):

| Before: `:active-cues` (`:playing?`) | Press | After |
|---|---|---|
| `{}` (false) | click A3 | `{#a {:run r1}}` (true) |
| `{#a r1, #x r9}` (true) | click B3 | `{#x r9, #b r2}`: A3 stopped, A6 kept |
| `{#b r2}` (true) | click B3 (Toggle) | `{}` (false): the column is dark |
| `{#b r2}` (true) | click C3, then C3 again | `{#c r3}`, then `{#c r4}`: a restart, alone |
| `{#c r4}` (true) | note 36 (A3, While held) on, then off | `{#a r5}`, then `{}` (Q3 A) |
| BLACKOUT: held `{#b r2, #x r9}` (false) | click A3 | `{#x r9, #a r6}` (true): B3 let go though held, A6 comes back |
| E-STOP on: held `{}` | click A3, click B3, clear E-STOP | `{#a r7}`, `{#b r8}` (false), `{}` |
| `{#a r1}`, HIT pool `[B3]` | HIT | `{#a r1, #b v1}` (Q2 A: HIT doesn't stop A3) |
| `{#a r1, #b v1}` | click C3 | `{#c r3}`; the engine forgets the HIT voice |
| C3 follows timecode: `{#c {:chasing? true :timeline? true :chase-id 4}}` | click A3 | `{#a r10}`, `:chase-stopped {#c 4}` |
| `{[:show #s] r11}` | click A3 | `{[:show #s] r11, #a r12}`: a show is in no column |
| `{#x r9}` | click B6 (plain column) | `{#x r9, #y r13}`: layers, as today |

**Invariants** (each one a test):
1. Right after a grid press (a click, or a cue's key, note, OSC address or button) on a cue in a One at a time column, that column holds exactly one intent, the pressed cue's, or none after a Toggle stop or a While held release. **Exception (timecode re-arm):** a Toggle on a chase-stopped cue that follows timecode only re-arms it (`toggle-chase`), starts nothing and stops no column-mate; the next clock report lights it beside them (O11b, an open question for the owner in the as-built note).
2. The rule only removes intents. It never adds one, never sets `:playing?` itself, and never touches a `[:show id]` key, so a recording's take (a show key) never ends by it.
3. A press in a plain column, a vibe key, a show start and timecode do exactly what they do today.
4. Ticking or unticking the switch, an undo or redo of it, a move into the column and Open stop nothing. The next press acts.
5. The dark contract rows (`laser-show.events.dark-contract-test`, estop-and-blackout S2) pass unchanged with every column switched on.

## 8. Tests (named test vars + fixtures)

**P0** (pins on master once both dependencies are in, unchanged after P1 for plain columns):
- NEW `laser-show.events.one-at-a-time-test/a-plain-column-layers-test`: a click, a key, a MIDI note-on and an OSC message, each on A3 then B3, leave both playing. The MIDI and OSC messages are built as the libraries send them (`laser-show.input.fixtures`, `test/laser_show/input/fixtures.clj:42`, `:81`) and go in through the mapper (`input/mapper.clj:29`), with `events/write-state!` and `events/flush!`.
- Kept green: `laser-show.state.persistent-test/a-filled-show-round-trips-test` (`test/laser_show/state/persistent_test.clj:154`), `laser-show.events.dark-contract-test`.

**P1:**
- NEW `laser-show.animation.cue-timing-test/let-go-stops-a-chase-for-its-episode-test`.
- NEW in `laser-show.timeline.playback-test`: `press-cue-lets-go-of-its-column-test`, `press-cue-in-a-plain-column-is-start-cue-test`, `press-cue-never-touches-a-show-test`, `press-cue-retrigger-restarts-alone-test`.
- NEW `laser-show.events.one-at-a-time-test`: one deftest per contract row, O1–O16 and O11b (the §7 rows, Show Lock, undo, a column switched on with cues already lit; Save and Open are persistent-test's).
- NEW `laser-show.events.grid-handlers-test/set-one-at-a-time-test`: on, off, a repeat, a bad `:col`.
- Changed on purpose: `laser-show.state.document-paths-test/project-zip-mapping-test` (`:13`) and `undo-document-test` (`:50`).
- NEW `laser-show.state.persistent-test/one-at-a-time-round-trips-test` and `opened-columns-keeps-only-columns-test` (`#{2 "x" -1 2.5}` → `#{2}`; `"x"` → `#{}`; `[2 2]` → `#{2}`).
- Existing, now covering the new event: `laser-show.events.history-handlers-test/history-labels-name-real-events-test` (`test/laser_show/events/history_handlers_test.clj:321`) and `laser-show.events.show-lock-test/blocked-events-name-real-events-test` (`test/laser_show/events/show_lock_test.clj:281`).
- `laser-show.services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test` (`:217`): the fixture gains `[:grid :one-at-a-time]` with bad entries.
- `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test` (`:710`): its fixture switches two columns on and gains I-5, invariant 1. The integrator sweeps `TRIGGER_FUZZ_SEEDS=200`.
- `laser-show.vibes.engine-fuzz-test` with a column switched on: unchanged (Q2 A). The integrator sweeps `VIBE_FUZZ_SEEDS=200`.

**P2:**
- UI, headless: NEW `laser-show.ui-test.grid-test/one-at-a-time-column-swaps-on-click-test`. It ticks `#grid-column-one-2` in `#grid-column-number-2`'s menu, asserts the header text "3 · 1×", clicks A3 then B3, and waits (`ui/wait-for!`) for A3 to be unlit and B3 lit. Then it unticks, and both play after two clicks.
- `laser-show.ui-test.zones-test/grid-badge-and-column-target-test` (`test/laser_show/ui_test/zones_test.clj:211`): still green (the target items keep their order).
- The headless gallery gets the column menu scene (`ui_gallery_test/every-tab-and-dialog-has-a-scene-test`).

## 9. Out of scope / alternatives considered

- **Q1's B–D**, and BEYOND's other modes: **N per grid** (the oldest of N stops; it needs start order, and intents keep insertion order only up to 8) and **one cue on the whole grid** (a show switch; with 8 columns, all eight ticked comes close). Each is a later plan on the same `press-cue` seam.
- **Q1 D's reading of a cue's place**, if chosen: `targets/cue-refs` (`routing/targets.clj:185-200`), which target-steps extends to the union of every step's rows (its §4 and invariant 6, the same reach its audience rule uses), resolved to lasers with `rig/reaching` (`routing/rig.clj:481-489`). Two cues stand in for each other when some laser is reached by both. It would depend on target-steps P1.
- **Timecode choking its column** when it takes a cue over: rejected. Timecode never stops what a person started. A press does stop a chased cue for its episode, as a Toggle press on it does (`helpers.clj:148-159`).
- **Stopping extras when the switch is ticked**: rejected (invariant 4). A structure edit, its undo and Open never change what plays.
- **A toggle event** (`:grid/toggle-one-at-a-time`): rejected for a set that carries `:on?`, so a repeated queued map is harmless.
- **The Effects grid**: effect cells switch on and off (`:effects/toggle-cell`) and stack by design; a One at a time effects column is a separate small plan.
- **Pages**: none exist (grid-addressing G3). If they come, the column set is read per page, with no change to saved keys.
- **Format**: a key an older build ignores (it plays the column layered) doesn't raise the file format (`plans/2026-12-13-file-format-versions/00-plan.md@6770f13d:167`).
- **Replace or refactor (rule 12): refactor in place.** `start-cue`, the handlers and the engine keep their shape. `press-cue` is one new entry used by two grid paths, and `let-go` is the body two existing fns already share.

## 10. Lanes and merge order

One agent, P0 → P1 → P2. Each phase touches `events/handlers/grid.clj` or what it calls, and P2 needs P1's event.

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P0 | `one-at-a-time/p0` | `test/laser_show/events/one_at_a_time_test.clj` | that namespace | grid-addressing P1, estop-and-blackout S2 |
| P1 | `one-at-a-time/p1` | §4 P1 | `one-at-a-time-test`, `playback-test`, `cue-timing-test`, `grid-handlers-test`, `persistent-test`, `document-paths-test`, `show-lock-test`, `history-handlers-test` | P0 |
| P2 | `one-at-a-time/p2` | §4 P2 | `ui-test.grid-test` (the new var), `ui-test.zones-test` | P1 |
