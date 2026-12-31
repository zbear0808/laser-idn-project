# 08 · Input and what it drives (devices, learn, triggers, vibes, CDJ, rekordbox)

Read at `120e3daba`. Paths are under `src/laser_show/`. Line counts and call sites come from a script, not by eye. "Ran" means one of two headless probes outside the repo (`/tmp/ts08/`: a plain JVM, no app, no devices) that send events through `events/ordered-pipeline` or the real handler.

## 1. Summary

**Verdict: healthy at the edges, with one real structural debt in the middle.** The device code, the decoders (MTC, LTC, Art-Net, MIDI Clock), the CDJ adapter and the rekordbox readers are sound, and the worker lifecycle that used to be written three times is now shared. The debt is in what happens after the router: "who is holding this, and what may a release end?" is answered separately by triggers, grid pads, vibes and the watchdog, and the answers disagree. In the probe, letting go of one key switched off light that another key still held, in five arrangements. The effects grid has the same problem one level down, because an effect cell's on/off is one saved boolean with three writers. One rekordbox finding is a plain bug: the import's preview promises a timecode that Apply then refuses.

| # | Finding | Severity | Size |
|---|---|---|---|
| 1 | A hold is kept in four records, and a release doesn't check whose it is | High | S, then M |
| 2 | An effect cell's on/off is a saved boolean with three owners | Med | L |
| 3 | rekordbox: Apply re-checks and rolls back what the preview allowed | Med | S |
| 4 | Input settings live twice in app state | Med | M |
| 5 | Each device has its own idea of "wanted", so reconnecting differs | Med | M |
| 6 | What a control can do is spread over many `case`s and sets | Med | M |
| 7 | A learn attempt keeps a thread waiting to do a timer's job | Low | S |
| 8 | The tempo source is two switches kept apart by hand | Low | S |

## 2. Findings

### 1. A hold is kept in four records, and a release doesn't check whose it is

**Parallel concept · High · Ran**

**The records**

| Record | Written by | Names the press by | Hold limit's clock |
|---|---|---|---|
| `[:trigger-runtime :activations key]` | `events/handlers/triggers.clj:127-152`; grid pads write it directly, `events/handlers/grid.clj:67-81` | key, `:at`, and a cue's `:run` | show clock, `vibes/watchdog.clj:56-83` |
| `[:vibe-runtime :held role]` `{:at :src}` | `vibes/engine.clj:228-271`, `:472-493` | role; `:src` is only `:pad` or `:input` | wall clock for VIBE and E-STOP, `watchdog.clj:36-54` |
| `[:playback :pulses role]` `{:held? :src :id}` | `engine.clj:88-97` | role and `:src` | show clock, by the pulse's age |
| `[:trigger-runtime :held-inputs]` | `triggers.clj:91-98` | key | none; it is read only to clear itself |

**The release rules disagree**

| Path | Does it check that the press is still the one playing? |
|---|---|
| Hold limit, `still-plays?` (`triggers.clj:196-199`) | Yes, by `:run` |
| Vibe voice, `live?` (`engine.clj`) | Yes, by `:run` |
| Pad on a vibe role, `pad-holds?` (`events/handlers/vibes.clj:21-31`) | By `:src` |
| Key on a vibe role, `engine/release` (`engine.clj:472-493`) | **No** |
| Key or pad on a cue, `release-key` (`grid.clj:52-56`) | **No**, although the activation holds the `:run` |

**What the probe showed**
- **A.** Two While-held keys on one cue, both down. Letting go of the first stops the cue, and the second key's activation stays with nothing playing.
- **B.** A While-held key holds a cue, then HIT picks the same cue as a new run. Letting go of the key stops HIT's voice while HIT is still down. When the hold limit ends that same hold, HIT plays on.
- **C.** A pad holds HIT and a key taps HIT. The key's release ends the pad's hold.
- **D.** One key holds HIT and a second key taps it. The same, and the first key's activation stays.
- **E.** FLASH holds an effect cell and a While-held key taps that cell: see finding 2.

**Why it costs.** Light goes out under a finger that is still down. Each new case has also needed its own guard: `holds?`, `pulse-goes?`, `release-pulses`, `still-holds?`, `still-plays?`, `stuck?`, `pad-holds?`. Losing window focus has to send both a retire and a `:vibe/release-all` (`triggers.clj:218-223`).

**Root cause.** Activations and the vibe engine's holds were built separately. The run guard was added for the hold limit only.

**Fix**
1. **Step 1 (S):** `release-event` passes the activation's `:run`, and `:grid/release-key` does nothing when another run is playing. `handle-grid-pad-release` does the same. A vibe press's `:src` becomes the key that pressed (`:pad` stays), and `engine/release` ignores a release from another source. This fixes A to D.
2. **Step 2 (M):** one hold table, `{source-key {:action :at :run}}`, in `triggers/`, which pads also write. The engine asks it who holds a role; the pulse keeps only `:id` and `:held?`. The watchdog then has one rule and one clock, and `:held-inputs` goes.

- **Decision to confirm:** with step 1 the last press owns the cue, so letting go of the first key changes nothing. The other choice is "on until every key is up".
- **Files:** step 1 about 4; step 2 about 8. **Risk:** Med. A lost release must still end by the hold limit, and BLACKOUT and E-STOP must still clear everything.
- **Tests that hold it:** `trigger_walk_test` (its I-1 asks that a lit cue has a holder, not that a holder's cue stays lit; add the converse), `engine_fuzz_test`, `watchdog_test`, `one_at_a_time_test`.
- **Tried to refute:** earlier reviewers saw parts of it. `2026-12-03-improvement-review/00-overview.md:385` lists it as left over after a *lost* release, and `2026-12-22-improvement-review/review-wave2-r3-inputs.md:75` notes "either release stops it". I found no owner decision for it, and the probe needs no lost release.

### 2. An effect cell's on/off is a saved boolean with three owners

**Architecture · Med · Ran (the conflict), Read (the rest)**

A cue's playing state is runtime data (`[:playback :active-cues]`). An effect cell's is `:active?` inside the show document (`[:chains :effect-chains id :active?]`). It is written by a click (`events/handlers/effects.clj:18-29`), a While-held key (`triggers.clj:17-34`) and the vibe engine (`vibes/engine.clj:52-67`).

**What that needs elsewhere**

| Compensation | Where |
|---|---|
| Undo ignores the flag when comparing | `state/history.clj:93-98` |
| Undo restores it by who had it | `state/history.clj:208-246`, 36 lines |
| Each undo snapshot carries the owners | `state/history.clj:383-389` |
| Ownership is handed back after a restore | `vibes/refs.clj:94-154`, 58 lines in 4 fns |
| Save switches off what a vibe switched on | `state/persistent.clj:182-190` |
| The engine tracks who switched what, and hands cells between the look and FLASH | `engine.clj:52-67`, `:123-143`, `:563-569`, 42 lines |

That is about 145 lines, and it still isn't complete. FLASH holds an effect cell and a While-held key taps the same cell: the cell goes off, while the engine still lists it as switched on by FLASH. The other way round is right, because the engine checks first and the key doesn't.

**Fix.** Keep `:active?` as the user's own switch. Work out what is lit once, in a pure fn that `frame_service/lit-cells` (`services/frame_service.clj:46-51`) and the subs share: the user's switch, or the current look's FX, or FLASH's FX, or a While-held activation. The engine then keeps lists and never writes the document, and most of the table goes.

- **Decision needed first:** today a click can switch off a cell that the vibe switched on. With a derived value, that click needs a meaning, such as "off until the look changes".
- **Must not change:** `library/playable-fx` still filters what can reach the audience *before* a cell counts as lit, and is asked again when the vibe is edited. Get this wrong and light could reach the crowd, so test it first.
- **Size:** L. **Risk:** Med to High. `timeline/recording.clj:151` and `:602`, the grid cells and the Master's rule also read `:active?`. Needs a contact sheet and the scorecard, as it is on the tick path.
- **Tests that hold it:** `engine_fuzz_test`, `refs_test`, `history_handlers_test`, `faders_test`, `reactions_test`.
- **Tried to refute:** the user's own switch does belong in the show, so the flag can't simply move to runtime. Finding 1's step 1 doesn't fix this case. If the L isn't worth it now, the cheap part is that a While-held key must not switch off a cell the engine holds.

### 3. rekordbox: Apply re-checks and rolls back what the preview allowed

**Jank · Med · Ran**

- `rekordbox/timecode.clj:107-130` (`assign`) gives out timecode starts and refuses overlaps. The dialog's preview shows that result (`subs/rekordbox.clj:40`, `rekordbox/apply.clj` `preview`).
- On Apply, `enforce-ts6` (`events/handlers/rekordbox_import.clj:176-186`) runs the library's own rule over the result, undoes the timecode of any show that fails, and adds its own refusals. The preview never sees those.

**The bug.** Show X already follows timecode at 01:00:00:00. Import with one hour per track: A is track 1 and X is track 24.
- The preview gives A 01:00:00:00 and refuses X (past 24 hours).
- Apply gives A nothing: "Overlaps 'X'". Copy Offset List uses the preview, so it also lists A's timecode.

**Root cause.** `assign` leaves every *chosen* show out of the ranges it checks against (`moved`, `:122`; `external-ranges`, `:68-74`), expecting each to move. A refused show doesn't move and keeps its old range. `enforce-ts6` hides that instead of correcting it.

**Fix.** In `rekordbox/apply.clj`, make one check part of `apply-import`, so the preview and Apply share it: a refused show that still follows timecode counts at its old range. Then delete `enforce-ts6`, `timecode-keys` and the rollback.

- **Files:** 3. **Size:** S. **Risk:** Low; take care with the order, as refusing one row can put another range back.
- **Tests that hold it:** `rekordbox_import_handlers_test`. Its case for `enforce-ts6` has to replace `rtc/assign` to reach the rule; replace that with the case above, asserting that preview and Apply agree.
- **Tried to refute:** I looked for a second preview check in the subs and the handler. There is none.

### 4. Input settings live twice in app state

**Architecture · Med · Read**

| Settings | Live copy | Saved copy |
|---|---|---|
| Link: auto-connect, sync, beat sync, latency | `[:backend :link]` | `[:config :link]` |
| OSC: enabled, port, mappings | `[:backend :input :osc]` | `[:config :osc]` |
| MIDI: enabled, channel filter | `[:backend :input :midi]` | `[:config :midi]` |
| Gamepad, keyboard: enabled | `[:backend :input …]` | `[:config …]` |
| MIDI Clock, MMC, timecode, CDJ, MIDI's saved inputs | none | `[:config …]`, read directly |

**The syncing**
- Two double writers: `with-setting` (`events/handlers/input.clj:26-30`, 7 callers) and `set-link-setting` (`events/handlers/timing.clj:99-102`, 4 callers), plus `with-saved` (`input.clj:36-39`).
- Two different start-up copies: `live-switches` and `with-live-settings` (`state/persistent.clj:415-433`) for Link, gamepad and keyboard; `:input/sync` (`input.clj:233-266`) for MIDI and OSC, with its own validation.

**Why it costs.** A new setting has to pick one of three patterns. Saving Link's, the gamepad's and the keyboard's settings (`8effa14c1`) touched 7 source files and added 33 changed lines to `persistent.clj`, mostly to fill the second copy. The last row of the table shows that a single copy works, on the tick path too.

**Root cause.** `[:backend]` held the switches before settings were saved. When saving came, a copy was added instead of moving them.

**Fix.** `[:config]` is the only home for a setting, validated once in `persistent/apply-settings`. `[:backend]` keeps only what a device reports: `:server-running?`, `:listening-port`, `:connected-devices`, `:carabiner-connected?`. `midi-enabled?`, `link-sync-enabled?`, `aligning?` and the OSC handler's state fn read `[:config]`.

- **Files:** about 12, mostly paths. **Size:** M. **Risk:** Low to Med.
- **Watch for:** OSC's live `:enabled?` goes false when the server can't start while the saved one stays true (`input.clj` `handle-osc-started`). That difference is real, but it is `:server-running?`, so Settings needs to show "on, not listening".
- **Tests that hold it:** `settings_file_test`, `settings_autosave_test`, `input_test`, `timing_handlers_link_test`, and the headless `settings_test`.
- **Tried to refute:** I looked for a setting whose live value should differ from the saved one on purpose. OSC's failed start is the only one.

### 5. Each device has its own idea of "wanted", so reconnecting differs

**Parallel concept · Med · Read**

| Device | What it should have open | When it goes away and comes back |
|---|---|---|
| MIDI, pulled while running | `:pulled` in the registry (`input/devices.clj:26`, `:146-173`) | Reconnects within 3 s |
| MIDI, absent at start | `[:config :midi :devices]` only; `connect-saved!` (`:121-127`) reports it and forgets it | Not until the next start, or a manual Refresh and Connect |
| LTC audio | `[:config :timecode :ltc]`; a dead reader reads `:lost` (`input/ltc.clj:313`) | "Input lost: press Refresh" |
| OSC, port busy | saved `:enabled?` | One try, at start or by hand |
| Link, Carabiner closed | none; `closed!` (`input/link.clj:269`) | Off until connected by hand |
| CDJ | `!wanted` | Switch off and on again |
| Gamepad | the enable switch | Comes back by itself |

**Why it costs.** The same pad behaves differently depending on whether it was plugged in before or after launch. The plug check is also armed only while an input is connected or pulled, so with the saved pad absent nothing looks for it. LTC losing its interface mid-show needs a person at Settings.

**Root cause.** `input/devices.clj` performs commands (connect, disconnect, start) and has no record of what should be open. `:pulled` is that record for one case only.

**Fix.** Give the worker a wanted set, `{:midi #{names} :osc port :ltc line}`, set by the requests. The existing 3 s check opens what is wanted and missing. `:pulled` becomes "wanted and not open", and a request sets the wanted set and runs one pass.

- **Leave out:** the CDJ network, whose retry plan the owner deleted (`cdj-follow-gaps`), and Link, unless asked for.
- **Files:** `input/devices.clj`, `events/handlers/input.clj`, `events/handlers/timecode.clj`, `midi_settings.clj`, `timecode_settings.clj`, README. **Size:** M. **Risk:** Med: a failing open must log once (`:refused` does this for MIDI), and a retry must not hold up the worker.
- **Tests that hold it:** `devices_test`, `timecode_handlers_test`, manual check H31.
- **Tried to refute:** the README and the MIDI card say saved inputs are looked for "at each start", so that behaviour is documented. The wording came the day after the plug check (`f27b97076`), so it describes the behaviour knowingly. I found no owner decision against looking sooner.

### 6. What a control can do is spread over many `case`s and sets

**Architecture · Med · Ran (the bad comparison), Read (the rest)**

An action is `{:type …}` plus one of `:target`, `:role`, `:slot` or `:vibe`. What each type means is decided in:
- `events/handlers/triggers.clj`: `momentary-event` `:17`, `vibe-action?` `:36`, `quiet-action?` `:39`, `vibe-event` `:42`, `action-event` `:55`, `still-holds?` `:109`, `as-held` `:120`
- `triggers/bindings.clj`: `while-held?` `:50`, `hold` `:56`
- `events/handlers/input.clj`: `action-name` `:347`, `one-key-types` `:373`
- `input/learn_attempt.clj`: `learn-target` `:23`

**Forgetting a binding** is written six times, under four `clear` events: `input.clj:489-499` (two), `vibes.clj:43`, `zone_step.clj:22`, `recording.clj:117`, `vibes/refs.clj:156`, plus `shows.clj` `remove-show`. Only the vibe one lets go of what the key was holding (`engine/release-unbound`).

**Where it has already gone wrong.** `learn-target` doesn't pick `:vibe`, so keys for two different vibes count as the same target, and `taken-from` answered nil for that change (*Ran*). SHOW LOCK relies on it. Nobody can hit this today because `:vibe-select` is a dead action: it appears in no `src/` file but `triggers.clj` (`:37`, `:40`, `:50`), and no view can make one.

**Fix**
1. Delete `:vibe-select`, or give it a control. (S)
2. One table in `triggers/`, by type: the key that identifies it, its name, whether it can be held, whether one key only, and its press and release events. The fns above become lookups. (M)
3. One `:input/clear-control {:target …}` that removes every binding of a learn target and lets go of its holds. Keep `remove-trigger` for a single key.

- **Files:** about 8. **Risk:** Low: every row is pure. The table must not require handler namespaces.
- **Tests that hold it:** `triggers_test`, `trigger_walk_test` (every action type on every source), `show_lock_test`, `input_test`.
- **Tried to refute:** nine types is few enough that one `case` would be fine. The cost is that there are about a dozen of them. If only one part is done, do 1 and 3.

### 7. A learn attempt keeps a thread waiting to do a timer's job

**Jank · Low · Read**

`input/learn.clj:85-134` starts a `future` for each attempt. It blocks on a promise for up to 30 s and then dispatches "captured" or "ended". That needs the gate, the `!waiting` set, a `::cancelled` value to wake it silently, and `retire!`.

The handler already ignores an answer whose `:learn-id` isn't the active attempt (`events/handlers/input.clj:272`), and `events/effects/timers.clj` calls itself "the one scheduler of the effects".

**Root cause.** The gate and waiter came from the earlier promise-based learn (`0fe3f454e`), and stayed when attempts got ids.

**Fix.** The listener dispatches `:input/learn-captured` itself, once (a compare-and-set in the listener). `wrap-learn-lifetime` (`input.clj:469`) also returns a `:dispatch-later` of `:input/learn-ended` with the attempt's id. The waiter, `waiting`, `wait-for-capture` and `outcome` go. `sync!` and `retire!` only exchange the router's slot.

- **Files:** `input/learn.clj`, `events/handlers/input.clj`, `events/core.clj`, tests. **Size:** S. **Risk:** Low. The dispatch moves to the device's thread, where the mapper already dispatches.
- **Tests that hold it:** `input_test` (its waiter cases go), `mapper_test`, `app_lifecycle_test:331`.
- **Tried to refute:** the promise also makes a capture happen only once; the compare-and-set keeps that. A stale timer is harmless because of the id.

### 8. The tempo source is two switches kept apart by hand

**Parallel concept · Low · Read; the last point Ran**

Timecode has one `:source` key, so it can't have two. Tempo has `:sync-enabled?` for Link and `:clock-follow?` for MIDI Clock. Each one's setter switches the other off (`events/handlers/timing.clj:104-107`, `:161-170`), and readers still guard against both being on (`input/midi_clock.clj:158-163`).

- HIT's tap checks only Link (`vibes/engine.clj:224`), while the tap handler checks both (`timing.clj:48`). With MIDI Clock followed, each HIT sends a tap that is dropped. Harmless today.
- Turning on Link's sync while Link itself is off stops the MIDI Clock being followed, leaving no source. The view disables that box, so only an event can do it.

**Fix.** One `[:config :tempo-source]`: `:manual`, `:link` or `:midi-clock`, with one reader, `ex/tempo-source`, for every site above. The CDJs could join later without a third exclusion.

- **Leave apart:** the receivers. Link is polled over a socket and MIDI Clock is counted on the MIDI thread; they already share the correction rule (`link/beat-correction`, `show-time/shift-beats`).
- **Files:** about 8. **Size:** S; do it with finding 4, which touches the same keys. **Risk:** Low.
- **Tests that hold it:** `timing_handlers_test`, `timing_handlers_link_test`, `midi_clock_test`, the headless `midi_clock_settings_test`.

### Older findings still open

- **2026-12-22 05 #13** (unbound inputs written to `:held-inputs`): still open, `events/handlers/triggers.clj:93`, `:138`, `:177`. Finding 1's step 2 removes it.
- **2026-12-22 05 #14 / L2** (an OSC address gives a different key with and without its mapping): still open, `input/osc.clj:70-105`.
- **2026-12-04 plan 08**: its worker is built (`common/worker.clj`). Its sleeping loops are still there: `input/gamepad.clj:111`, `:119`, `input/djlink.clj:376`.
- **2026-12-04 plan 03** (the mapper's own dispatch global): still open, `input/mapper.clj:11`.
- **as-built-w4-inputs S4** (MIDI Clock's beat rules sit in the show clock): still open, `services/show_clock.clj:202-226`.

## 3. Looked at and left alone

- **MTC, LTC and Art-Net decoders:** three decoders, one anchor shape, one `position`. The right split.
- **Four "where is it now" extrapolations** (timecode, a CDJ deck, MIDI Clock, the show clock): a line of arithmetic each, over different units and stop rules. Sharing it would only add indirection.
- **`devices`, `link` and `djlink` as three owners:** the lifecycle is shared; what is left is each library's own.
- **The vibe engine beside the ordinary cue engine:** it starts cues through `playback/start-cue` and stops them through `cue-timing/deactivate-cue`. It is a layer on top, not a second engine.
- **Report, then ask again** (rotation, watchdog, chase): the show clock can't write state, so the event must re-check. Needed.
- **`beat-correction` and `alignment-interval-ms` living in `input/link.clj`** though MIDI Clock uses them: a slightly odd home, and one definition.
- **`osc/step`'s fader memory:** a heuristic, but the protocol gives no better sign.
- **Listing MIDI inputs on the FX thread at start** (`app.clj`): a real macOS and Java limit, measured in `as-built-w2-inputs.md`.
- **Three rekordbox readers and `merge-libraries`:** three formats, one shape.
- **`input/djlink_sim.clj`** (166 lines, used only by `dev/user.clj` and tests): it could move to `dev/`, but it goes through the real adapter's `changes`, and the gain is small.
- **`:source-trigger` on dispatched events:** it tells history that a performance isn't an edit. A real distinction.
- **CDJ, Link and timecode each have a -500 to 500 ms setting** with its own clamp (`events/handlers/djlink.clj:19`, `input/status.clj`): three short lines. Fold them in if finding 4 is done.

## 4. For other areas

- **State and history:** finding 2 is half theirs (`state/history.clj:93-98`, `:208-246`, `:383-389`; `state/persistent.clj:182-190`).
- **Events:** "only the latest answer counts" has several shapes: `h/input-request` (MIDI, OSC, LTC), CDJ's `:session`, the rekordbox import's `:request-id`, `:check-id`, `:scan-id`, `:learn-id`, and Link's `:connecting` flag with no id. Worth one look across areas.
- **Timeline and shows:** the import dialog and the Shows table both turn a sync problem into words: `problem-text` (`events/handlers/rekordbox_import.clj:168`) and `sync-problem-words` (`events/helpers.clj`).
- **Views:** `views/key_triggers.clj` keeps its own `held` map for each window, a fifth record of what is down. It is needed for key repeat and focus, but check it if finding 1's step 2 is built.

## 5. Not read

- Everything in the named source directories was read; the longest files (`rekordbox/*`, `vibes/library.clj`, `vibes/groups.clj`) once, quickly.
- The tests were searched, and read only where a finding depends on them.
- Of the views, only the learn menu, key triggers and parts of the MIDI and timecode cards.
- Nothing was tried on hardware. No suite, sweep, benchmark or app was run.
