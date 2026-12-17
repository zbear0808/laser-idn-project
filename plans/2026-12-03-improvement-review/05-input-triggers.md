# 05 · Input / triggers: improvement review

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`

Scope: `src/laser_show/input/**`, `triggers/**`, `vibes/**`, `djlink/**`, `rekordbox/**`, the handlers that join them to the pipeline (`events/handlers/triggers.clj`, `input.clj`, `input_mapper.clj`, `vibes.clj`, `djlink.clj`, `rekordbox_import.clj`, the Link part of `timing.clj`), and their tests. Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `README.md`. **NEW** marks what doesn't exist yet. Findings are cited as `05 #n`.

The probes ran as one-shot JVMs on this commit, with five other reviewers on the machine. No timing is quoted. §2.5 says what each probe did.

## 1. Summary

The input layer is in much better shape than on 2026-11-07. Twelve of that review's 21 findings are fixed and three partly, none regressed, and its open decision on the `triggers/` engine is settled: `9177b1e3` deleted the engine, and of the four helpers it kept, three are used and `matcher` runs only over a map nothing fills (#16). What's left is mostly about holds and OSC, and I reproduced both through the real pipeline. A control that never sends its release, such as an OSC "bang" from Companion or QLab, keeps a While-held cue lit for good, or holds HIT until the watchdog and then leaves the key dead; a pulled MIDI cable leaves the same holds. An OSC fader learned as a cue's key flashes the cue on and off with every message. Inputs can't reach the show lock, a safety question or a projector edit, but BLACKOUT doesn't stop a key bound to a grid cue, the OSC server takes messages from anyone on any network interface, and the stuck-key watchdog runs on the wall clock. Nearly all of it can be built and proved headless. The fixes are pure handler and OSC changes, and a seeded walk of the trigger layer would have found the dead key. None exists today: the vibe walk starts at `:vibe/press`.

## 2. Findings

### 2.1 The 2026-11-07 review at HEAD

From `plans/2026-11-07-improvement-review/05-input-triggers.md@e842569c` and its overview's rows 4, 11 and 12.

| 2026-11-07 | Now | Evidence |
|---|---|---|
| F1 MIDI channels 2–16 dropped | fixed | `64844005`: decodes `:command` (`input/midi.clj:53-72`); real-shaped fixtures (`test/laser_show/input/fixtures.clj:21-44`) |
| F2 `:enabled` vs `:enabled?` | fixed | `adff1994`: `events/handlers/input.clj:81-92`, `:179-189` |
| F3 disconnect doesn't detach | fixed | `797d44ef`: the device worker owns every port (`input/devices.clj:150-156`), a token mutes a stale handler (`:101-117`), `app/stop!` releases (`app.clj:301-319`). A physical unplug is new: #6 |
| F4 gamepad broken | fixed, one part open | `ac1b263b`: `input/gamepad.clj:55-108`, sent to the router (`app.clj:285`). Slot-based ids: #19 |
| F5 unmapped OSC became CC 0 | fixed | `cb29c258`: `input/osc.clj:112-120`. The flashing it now allows: #1 |
| F6 OSC value guesses | still open | `input/osc.clj:68-75`: #9 |
| F7 OSC lifecycle | mostly fixed | The worker opens and closes the server, and `app/stop!` releases it. Still open: a failed move closes the old server first (`input/devices.clj:173-182`), and no setting is saved: #7 |
| F8 Link | fixed | `0bbe0cba` (BPM follow); beat alignment by `phase-at-time` (`input/link.clj:118-177`); `[:timing :bpm]` is live, never an undo step (`state/history.clj:31`) |
| F9 learn leaks threads, races | fixed | `0fe3f454`: `input/learn.clj`, `events/handlers/input.clj:603-664` |
| F10 promises in state | fixed | Settings' identify is a learn attempt (`events/handlers/input.clj:437-453`); app state holds no promise or handle |
| F11 device I/O in handlers | fixed | Registered effects on the device worker (`events/core.clj:1041-1045`, `input/devices.clj:194-219`) |
| F12 two hops; input time overwritten | partly | Follow-ups run inline, so one queue hop (`events/core.clj:31-33`, `:186-192`). Vibe, tap, zone and pattern actions carry `:input-time` (`events/handlers/triggers.clj:120-156`, `:174`). The `:time` the mapper sends is still overwritten, and its docstring is stale: #17. The time base: #4 |
| F13 trigger semantics | partly | Momentary release fixed (`7be2ec21`, `triggers.clj:90-109`); `trigger-group` and `:trigger/tick` are gone (`9177b1e3`). Still open: `:blackout` sends `:transport/stop` (#11); hash-order definitions and `handle-fire`, now dead code (#16); runtime writes on every input (#14) |
| F14 three tap tempos | fixed | `4a4a10a9`: one algorithm (`triggers/tap_tempo.clj`, `events/handlers/timing.clj:53-71`) |
| F15 unused engine | settled | `9177b1e3` deleted `core`, `definitions`, `state_machine`; the remnant is #16 |
| F16 router hygiene | still open | `input/router.clj:16-38`, `:161-176`, `:239-269`: #17 |
| F17 no keyboard source | fixed | `b9f88ebb`: `views/key_triggers.clj`, `input/keyboard.clj`; its desktop half is manual check H10 |
| F18 event model | still open | `input/events.clj:15`, `:182-185`: #18 |
| F19 channel guessing | still open (03's code) | `animation/modulator_evaluators.clj:219-229` |
| F20 dead schema, nothing saved | still open | `state/domains.clj:302-305`, `:566-567`, `:577-580`: #7, #17 |
| F21 invented message shapes | fixed | `test/laser_show/input/fixtures.clj`: MIDI through midi-clj, OSC through osc-clj's encoder and decoder, Carabiner stand-ins |
| Overview row 4 (input quick wins) | done | `64844005`, `cb29c258`, `7be2ec21`, `ac1b263b` |
| Overview row 11 (runtime atoms, learn as events) | done | `797d44ef`, `0fe3f454`; only the event thread writes app state (`app.clj:253`) |
| Overview row 12 (input timestamps) | partly | As F12, and #4 |
| Open decision: `triggers/` engine | settled | `9177b1e3`; #16 |

### 2.2 Open plans in this area, at HEAD

`plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` (Proposed, tier 1) is 116 commits behind its `639000ae`, but none of those commits touched its files (`git diff 639000ae..HEAD` on `input/djlink.clj`, `events/handlers/djlink.clj`, `djlink/decks.clj`, `animation/show_time.clj`, `input/djlink_sim.clj` is empty). Its line numbers hold.

| Item | At HEAD | What would sharpen it |
|---|---|---|
| **G1** no retry after an error | True. An error stores `:state :error` and keeps `:session` (`events/handlers/djlink.clj:179-195`), so `sync-connection` (`:115-135`) never starts again. Read | 1. A retry must keep the error. `sync-connection` merges `offline`, which clears `:error` (`:32-36`, `:128`), so every failed retry would raise the same notice again (`:193`). 2. Retry every error but `simulation-running` (`input/djlink.clj:81-82`, refused at `:569-571`). 3. Each attempt holds the djlink worker for up to `device-wait-ms` (5 s, `:54-56`) and logs a warning (`:479-484`). So for the delay the brief leaves open: ★ 5 s, doubling to a 30 s cap, reset by `:online`. 4. The retry event names the session it retries (`{:event/type :djlink/retry :session s}`, **NEW**, sent by `:dispatch-later`). It does nothing unless that session is still current, the state is `:error` and the switch is on |
| **G2** the follow ignores `:caps` | True, but narrower than written. A deck with beat packets and no precise ones already follows. The simulated deck `{:precise? false :beats? true}` gets a `:precise? false` position entry (`input/djlink_sim.clj:126-133`), and `playback/djlink-position` never reads `:precise?` (`timeline/playback.clj:180-190`). Only a deck with neither stays dark. Verified (ran: probe B3). `djlink/decks.clj:35-36` still says the follow reads `:caps` | Reword the decision: keep following beats-only decks (README says older players "catch up at the next beat", `README.md:168`) or stop. Then decide what the deck's row and the now-playing bar say for a deck that sends neither: `decks/quality` is nil then (`djlink/decks.clj:53-60`, shown via `subs.clj:2203`). Test both simulated decks: `{:precise? false :beats? true}` follows, `{:precise? false :beats? false}` is dark with a reason |

The unmerged `performance-recording/plan` branch (`plans/2026-12-02-performance-recording/`) starts its capture path at `:vibe/press` and `:vibe/release`. I don't duplicate it. §4 says where findings 1, 2, 3 and 4 touch it.

### 2.3 Findings

Ordered as `next-plan` ranks: safety and data loss first, then correctness, UX, performance and polish.

**1. An OSC fader learned as a cue's key flashes the cue on every message.**
**Severity** High · **Verified** (ran: probe E) · **Headless** yes · **Prior** new (a side effect of F5's fix)
- Every unmapped OSC address becomes a trigger, pressed whenever its first argument is above 0 (`input/osc.clj:112-120`). A fader sends a stream of such messages, so each one is a fresh press.
- A press learn takes any trigger (`input/learn.clj:55-63`). So "Learn Next Input" binds whatever OSC address moves first: a fader, an XY pad, a phone's accelerometer stream.
- A toggled cue holds nothing, so each press plays as new (`events/handlers/triggers.clj:254-263`). Probe E: `/1/fader5` learned for A1, then 12 messages of the fader moving. A1 went on, off, on, off, 12 times.
- Why it matters: a beam flashing at the controller's message rate, which nobody asked for. A grid cue has no audience gate (§2.4 item 1), so it can be a crowd beam. A phone streaming `/accxyz` also takes every learn attempt before the user can press anything.

**2. A control that never sends its release keeps light on, then goes dead.**
**Severity** High · **Verified** (ran: probes A1, A2) · **Headless** yes · **Prior** new
- An OSC message with no arguments is a press with no release (`input/osc.clj:116-118`). That is what Bitfocus Companion (Stream Deck) and QLab send by default.
- While a key's activation holds something, its next press counts as a repeat and is dropped (`events/handlers/triggers.clj:229-233`, `:254-255`). Nothing checks whether that hold has ended since.
- Probe A1, a bang bound to HIT. The first press holds HIT and its decay cue (`:hold? true`), and the second press is ignored. At +61 s the watchdog lets go of HIT (`:problem :stuck-key`), but the key's activation stays, so every later press is ignored too. The key is dead until OSC is stopped or switched off, or the show is closed by New or Open.
- Probe A2, the same bang bound to a While-held cue. The cue plays, and an hour later it still plays. Nothing times out a While-held cell: the watchdog covers vibe roles only (`vibes/watchdog.clj:46-66`).
- The handler's docstring says a press-only OSC address "plays as a new one" (`triggers.clj:236-242`). That is true only for an action that holds nothing.
- A lost release (a dropped UDP packet, a lost note-off) gives the same state. There, pressing again recovers: the swallowed press's release ends the first hold.

**3. BLACKOUT doesn't stop a key bound to a grid cue.**
**Severity** Med · **Verified** (ran: probe D2; the frame path read) · **Headless** yes · **Prior** new
- BLACKOUT stops the voices and the transport (`vibes/engine.clj:485-490`), then ignores the other vibe keys (`:506-507`). A key bound to a cell still sends `:grid/trigger-cell`, which starts the transport again. Probe D2: after BLACKOUT, the cue's key gave `:playing? true`, with A1 active and `[:vibe-runtime :blackout?]` still true.
- The engine draws the show whenever the tick plays (`backend/multi_engine.clj:204-211`). BLACKOUT darkens only the test pattern there. So the lasers light while the Perform tab says BLACKOUT is on.
- The README promises "everything dark, the other keys ignored" and "the one sure way to dark" (`README.md:183`, `:202`). It also says grid clicks always work (`:203`). The plugins plan lists grid cues during BLACKOUT as "by design" (`plans/2026-11-24-plugins/00-overview.md@5257d6b5` §1). This needs the owner's call (L1), not a quiet fix.

**4. The stuck-key watchdog runs on the wall clock.**
**Severity** Med · **Verified** (ran: probe A3) · **Headless** yes · **Prior** continues overview row 12 and F18
- Inputs are stamped with `System/currentTimeMillis` (`input/events.clj:29`, `:43`, `:56`, `:68`, `:80`), and so is the pipeline's `:time` (`events/core.clj:125-128`). The show clock gives the watchdog and auto-advance the wall clock too (`services/show_clock.clj:241-243`; "Times are app state's: wall-clock ms", `vibes/watchdog.clj:17-18`, `vibes/rotation.clj:12-13`). The show clock, Link, the CDJs and MTC all run on `System/nanoTime`.
- Probe A3, HIT held. A wall clock stepped back an hour hides the stuck key for that hour plus 60 s. Stepped forward two minutes, it lets go of a key held only 59 s.
- Why it matters: the watchdog is the guard against stuck light, and a laptop whose clock steps when it joins a network defeats it. Elsewhere, input times are used with a cap (a zone map press is dated at most 250 ms back, `routing/zone_maps.clj:117-119`, `:135-144`), so this is the one place a step changes the light. The performance-recording plan joins the two clocks once per tick (its `02a-capture-path.md` §3).

**5. The OSC server takes any sender on any interface.**
**Severity** Med · **Read** (osc-clj 0.9.0 source) · **Headless** yes · **Prior** new
- `osc/open-server!` calls `o/osc-server port` (`input/osc.clj:165-178`), which binds the wildcard address (`overtone/osc/peer.clj:235`, `(InetSocketAddress. port)`). The handler takes every message (`input/osc.clj:126-140`), and nothing reads `:src-host`.
- So anyone on the venue's network who tries port 9000, the default, can press every OSC-bound key: cues, HIT, and BLACKOUT, which toggles, so a second press brings the light back.
- OSC stays off until the user starts the server. This is an exposure, not a bug.

**6. Some releases can never arrive, and nothing lets go for them.**
**Severity** Med · **Read** · **Headless** partly (the retire logic yes; whether an unplug shows up needs a MIDI device, §5) · **Prior** continues F3
- **A MIDI device pulled out mid-press.** The device worker lists inputs only on Refresh (`input/devices.clj:194-219`), so nothing notices. A While-held cue stays on, and a vibe role waits for the watchdog. The README's "disconnecting a MIDI device let go of every key" (`README.md:204`) means Settings' Disconnect.
- **A channel-filter change.** It drops the held notes' note-offs (`input/midi.clj:126-130`), and `handle-midi-set-channel-filter` retires nothing (`events/handlers/input.clj:167-173`).
- **Load Defaults, or removing a mapping, while an OSC button is down.** The release arrives under another key (an address instead of a note, #7) and ends nothing (`events/handlers/input.clj:257-269`).
- The retire path exists, and it is tested for Disconnect, MIDI off, All Notes Off and OSC stop (`events/handlers/triggers.clj:282-308`). These three cases just don't use it.

**7. The input setup doesn't survive a restart, and OSC bindings learned through Load Defaults stop matching.**
**Severity** Med · **Verified** (ran: probe D1) · **Headless** yes · **Prior** continues F7, F20
- Nothing under `[:backend :input]` is saved (`state/persistent.clj:71-90`). Start-up connects no MIDI input and starts no OSC server (`app.clj:244-286`). So the MIDI inputs, OSC's switch, port and address mappings last for one session only. `[:config :osc]` and `[:config :midi]` are saved with every show, but nothing reads them (`state/domains.clj:302-305`).
- A mapped address gives a different key from the same address unmapped. Probe D1: with the defaults loaded, `/grid/1/1` learns as `{:source :osc :channel 0 :note 0}`. After a restart it arrives as `{:source :osc :id "/grid/1/1"}`, and `triggers/bound?` is false. The same goes for `/play` (`:id :play`, then `"/play"`). The binding is still in the show but silently does nothing until someone presses Load Defaults again.

**8. No seeded walk covers the trigger layer.**
**Severity** Med · **Read** · **Headless** yes · **Prior** new (agent practices review 08 asked for more walks)
- The vibe walk starts at `:vibe/press` and `:vibe/release` (`test/laser_show/vibes/engine_fuzz_test.clj:221-294`). It never goes through `:trigger/input`. So activations, repeated presses, retires, a learn that moves a role (`engine/release-unbound`), `:vibe/clear-control`, New/Open and HIT's tap of the tempo (switched off at `:110`) have example tests only.
- Finding 2 sits exactly in that gap. The repeat rule has an example test (`events/handlers/triggers_test.clj:549-565`), but nothing tests a repeat after the hold ended some other way.

**9. OSC values are guessed.**
**Severity** Med · **Verified** (ran: probe A6) · **Headless** yes · **Prior** F6, still open
- Integers are divided by 127 (`input/osc.clj:73`). Companion's `1` reads 0.0079, and a 0–100 integer fader reads 0–0.79. A `1000` is 7.87 in the event (the store clamps it).
- Strings and blobs count as 1.0 (`:75`), so `/b "off"` is a press. A negative float is a release, so a bipolar knob "lets go" below centre.
- osc-clj 0.9.0 can't decode the `T` and `F` type tags: its `case` has no clause for them (`overtone/osc/decode.clj:41-47`). Boolean senders are dropped before the app sees them.

**10. The show lock guards a vibe role's controls but not a cell's.**
**Severity** Low · **Verified** (ran: probe C3, headless app) · **Headless** yes · **Prior** new
- With the lock on, Clear on HIT is refused (`:vibe/clear-control`, `events/show_lock.clj:48`), and so are a map pad's and a pattern pad's Clear (`:72`, `:98`). A cell's bindings change freely, though: Clear triggers (`:input/clear-cell-triggers`, dispatched at `views/components/grid_cell.clj:361`, `:518` and `views/components/trigger_bank.clj:137`), removing one binding (`:input/remove-trigger`, `trigger_bank.clj:70`) and its behaviour (`:input/update-cell-trigger-action`, `:155`). Probe C3: under the lock A1's binding went and HIT's stayed.
- Undo is refused while the lock is on, so a mis-click on Clear triggers can't be undone mid-show.

**11. Two saved actions don't do what they say.**
**Severity** Low · **Verified** (ran: probe A4) · **Headless** yes · **Prior** F13, still open
- `{:type :blackout}` sends `:transport/stop` (`events/handlers/triggers.clj:173`). Output stops, but it isn't BLACKOUT: `[:vibe-runtime :blackout?]` stays false, and the next grid key lights again.
- `{:type :apply-preset}` sends `:preset/apply` (`:185-186`), a domain nothing routes. It logs "Unknown event domain: preset" at ERROR (`events/handlers.clj:92`), and nothing else happens.
- No view makes either. The views' `:target-action`s are cells, pads, the Zone step key, vibe roles and faders only. These two live in old shows. `:stop-all`, `:tap-tempo`, `:vibe-select`, `:start-timeline`, `:stop-timeline` and `:toggle-show` work, but no view makes them either.

**12. One odd number fails a whole rekordbox XML read.**
**Severity** Low · **Verified** (ran: probes B1, B2) · **Headless** yes · **Prior** new
- `parse-int` coerces with `long` (`rekordbox/xml.clj:44-45`), and so does `Size` (`:202`). `long` throws on a number out of range. Probe B1: one track with `Size="1e30"`, `Size="Infinity"` or a TEMPO's `Battito="1e30"` makes `read-xml` throw an `IllegalArgumentException` rather than its ex-info, so the import fails with the generic sentence. The ns doc promises "a value that doesn't parse is nil: one bad track never fails the read" (`:20-21`).
- OneLibrary has the same coercion (`rekordbox/onelibrary.clj:66-71`). Its per-row `try` covers only `content->track` (`:188-193`), not `names-by-id` (`:140-143`) or `track-lists` (`:198-206`).
- Truncation is handled: all 49 cuts of the fixture XML gave the `:parse` ex-info (probe B2). No property test pins either behaviour.

**13. Enter on an open safety question answers it.**
**Severity** Low · **Read** · **Headless** yes (a TestFX test) · **Prior** new; cross-area (01 owns the dialog)
- The shared confirm window makes its confirm button the default (`views/dialogs/confirm.clj:91-96`), and the safety questions use that window. A modal dialog gets no key filter (`views/dialogs/common.clj:146`), so a bound key's press goes to the dialog. A foot pedal or clicker that types Enter, bound to HIT, would answer "Allow" to a widened safety zone if that question were open. The questions open only after the user's own safety edit, which keeps the chance small.
- The SHOW LOCK switch can't take a key (`:focus-traversable false`, `views/tabs/perform.clj:69`).

**14. Unbound OSC and MIDI inputs commit app state on every message.**
**Severity** Med · **Verified** (ran: probes A5, C1, C2) · **Headless** yes · **Prior** F13 part 5 and Q8, still open
- The mapper sends every note and trigger to the event thread, bound or not (`events/handlers/input_mapper.clj:92-112`). For an unbound press, `run-action` still writes `:last-input-time`, `:held-inputs` and `:active-triggers` (`events/handlers/triggers.clj:191-219`).
- Probe C2 (the headless app, with the mapper wired as `app/start!` wires it, fed from another thread): 1,000 messages from an unmapped OSC fader that nothing was bound to gave 1,000 commits. Probe C1: 1,000 CCs from a bound MIDI fader gave none, as the docs promise.
- Nothing in `src` reads those three keys. `subs/trigger-runtime` and `subs/active-trigger-count` (`subs.clj:2134-2142`) have no view, and `:held-inputs` is read only to clear itself (`triggers.clj:251`). So a phone, a sequencer or an XY pad streaming into an unbound address keeps the one event thread busy, the thread that also serves the UI and the live keys. The cost of a commit isn't measured.

**15. osc-clj looks up each sender's host name.**
**Severity** Low · **Read** (osc-clj 0.9.0 source; the JDK's caching unverified) · **Headless** no (needs a LAN sender and no DNS server) · **Prior** new
- `dispatch-msg` adds `:src-host (.getHostName src)` to every message (`overtone/osc/peer.clj:122`). That can mean a reverse DNS lookup on the OSC thread, at least the first time each sender is seen. On a show network with no DNS server, it may stall OSC input. The app never reads `:src-host`.

**16. What's left of the old trigger engine is dead in production.**
**Severity** Low · **Read** · **Headless** yes · **Prior** answers the 2026-11-07 open decision (F15)
- `9177b1e3` deleted `triggers/core`, `definitions` and `state_machine`. `janitor`, `shuffle_bag` and `tap_tempo` are used (`vibes/watchdog.clj:19`, `vibes/engine.clj:43`, `events/handlers/timing.clj:30`). The decision is settled.
- What's left: nothing in `src` writes `[:triggers :definitions]` (`state/domains.clj:100-103`), and it isn't saved. Yet `definition-action` searches it, in hash order, on every press (`events/handlers/triggers.clj:46-58`), and the keyboard settings read it (`views/components/keyboard_settings.clj:21-25`). Nothing dispatches `handle-fire` (`:310-316`) or `:trigger/tap-tempo` (`:324-325`). `matcher` (`:28`) is used only through this path. Also unused: `janitor/remove-expired`, `prune-history` and `touch`, and `matcher/matching` and `normalize`.
- Only tests write the path (`test/laser_show/events/handlers/triggers_test.clj:35-50`, `:111-130`; `test/laser_show/ui_test/settings_test.clj:97`; `test/laser_show/ui_test/keyboard_trigger_test.clj:283`).

**17. Router, mapper and schema leftovers.**
**Severity** Low · **Read** (kondo on the area: 0 errors, 0 warnings, ran) · **Headless** yes · **Prior** F16, F20, F12's docstring
- The router wraps the store (`input/router.clj:16-38`) and offers `dispatch-many!`, `on-note!`, `on-control!`, `on-trigger!` and `on-any!` (`:179-183`, `:239-269`). Only tests use them. A handler error logs only its message, with no handler id, no stack and no rate limit (`:161-176`).
- The mapper's ns doc still says it bypasses the event queue (`events/handlers/input_mapper.clj:16-17`). The `:time` it sends (`:110`) is always replaced by the pipeline's time: probe A5's `:last-input-time` is the handling time.
- Dead state: `:note-mappings` and `:cc-mappings` (`state/domains.clj:566-567`, `input/midi.clj:242-243`), `:router` and `:values` (`state/domains.clj:577-580`). `link/connected?` is deprecated (`input/link.clj:621-627`). `enable-link!` and `disable-link!` are pure but named like effects (`:556-581`). One `.cancel` call reflects (`:372`; it is the baseline's 1 for `link.clj`).

**18. Gaps in the event model.**
**Severity** Low · **Read** · **Headless** yes · **Prior** F18
- `:pitch-bend` is in `event-types` (`input/events.clj:15`), but nothing makes one. Pitch bend and aftertouch are dropped.
- `unscale-value` divides by zero when min equals max (`:182-185`). Velocity is read and never used.
- Every MIDI input feeds one MTC decoder (`input/mtc.clj:12`), so two timecode sources would interleave.

**19. Gamepad bindings follow the controller's slot, not the controller.**
**Severity** Low · **Read** · **Headless** no (SDL's numbering needs real pads) · **Prior** F4's last point
- A button's id is `[slot button]` (`input/gamepad.clj:66-68`), and the slot is SDL's index (`:114-125`). Plug the pads in another order and every learned button moves.

### 2.4 The leads, answered

1. **What an input can do.** Only what `action-event` lists (`events/handlers/triggers.clj:136-189`): a cue or effect cell (toggled or held), a show, Stop, tap tempo, a vibe role or vibe select, a zone map pad, a pattern pad, the Zone step key. OSC address mappings only rename inputs. No action reaches `:vibe/set-show-lock`, `:ui/confirm`, a `:confirmed?` safety edit, a projector, a zone group or the rig. An event an input sends adds no undo step (`events/handlers/history.clj:432`). What does matter: a keyed cell has no audience gate (as with a click; the gate belongs to vibes), it lights during BLACKOUT (#3), any OSC sender can press keys (#5), a learned fader flashes (#1), and Enter answers a safety question (#13).
2. **Stuck light.** #2 (press-only controls), #6 (unplug, filter and mapping changes) and #4 (the watchdog's clock). The trigger logic can all be proved by fixtures and a walk (M2). Only a device can show how the OS reports an unplug and what real senders send (§5). The keyboard's focus loss is H10.
3. **`triggers/` engine.** Settled (#16).
4. **Input timestamps.** Fixed where it counts: vibe holds and taps use `:input-time`. The `:time` the mapper sends is still overwritten (#17). The mix of clocks matters for the watchdog (#4).
5. **Threads.** Nothing writes app state off the event thread (the write guard, `app.clj:253`), and no device thread waits on the event thread.

| Thread | Takes | Touches | Events it queues |
|---|---|---|---|
| MIDI receiver (javax.sound.midi) | short messages, SysEx | reads app state per message (`input/devices.clj:114-117`); router, store; the MTC atom (`input/mtc.clj:212-221`) | one per note, bound or not (#14); none for a CC |
| OSC listener (osc-clj; bundles on its at-at pool) | messages | reads app state per message (`input/devices.clj:161-165`); router, store; a host name lookup (#15) | one per unmapped message (#14) |
| `gamepad-poll`, 60 Hz | button and axis changes | router, store | buttons only |
| FX thread (key filter) | key presses | `triggers/bound?` on a snapshot (`views/key_triggers.clj:55`), router | bound keys only |
| Carabiner reader, `link-carabiner` | status, phase answers | sends only changes (`input/link.clj:94-115`); a 1 Hz beat check with a 500 ms socket timeout (`:146-149`, `:319-342`) | a few a second at most |
| beat-link threads, `djlink` worker | CDJ status, positions | runtime atoms only (`input/djlink.clj:104-142`); changes sent at most 4 times a second (`:58-60`); waits up to 5 s to start (`:451-461`) | four a second at most |
| a learn's waiter (a future) | its gate | waits up to 30 s on its own promise (`input/learn.clj:107-127`) | one per attempt |

6. **rekordbox readers.** Truncation is handled. An out-of-range number isn't (#12), and no property test pins either.
7. **Vibes.** The walk doesn't reach the trigger layer (#8). BLACKOUT doesn't cover keyed cells (#3). The watchdog and auto-advance run on the wall clock (#4). The faders do stay out of the event queue (probe C1).

### 2.5 Probes

Files in my scratch folder, not committed. Each is a one-shot JVM. A, B, D and E are pure (`clj -M:mac-arm:dev <file>`): they run events through `events/event-handler` on a fresh `state/init-state!` with `devices/submit!` stubbed, as `triggers_test.clj`'s `played` does. C is the headless app.

| Probe | What it ran | Result |
|---|---|---|
| A1 | a no-argument `/go` (built with `fixtures/osc-msg`) bound to HIT: press, press, the watchdog's `due` report at +61 s, press | 2nd and 3rd presses ignored; the activation outlives the watchdog |
| A2 | the same `/go` bound to a While-held A1, a second bang an hour later | A1 still playing; `watchdog/due` nil |
| A3 | `watchdog/due` for a held HIT with the wall clock stepped −1 h, then +2 min | stepped back: not due at +61 s; stepped forward: due at +59 s |
| A4 | a saved `{:type :apply-preset}` and `{:type :blackout}` | "Unknown event domain: preset"; `:playing? false`, `:blackout?` false |
| A5 | 200 messages of an unmapped, unbound OSC fader | 200 context writes |
| A6 | `osc-msg->events` for int 1, 0, 127, 1000, float −1.0, a string, no arguments | as in #9 |
| B1, B2 | `read-xml` on a TRACK with `Size="1e30"`, `"Infinity"`, `Battito="1e30"`; 49 truncations of `collection.xml` | `IllegalArgumentException` escapes; every cut gives the `:parse` ex-info |
| B3 | `djlink-sim` decks `{:precise? false :beats? true}` and `{… :beats? false}`, with a collecting `:dispatch` | the first has a position entry and follows; the second has none |
| C1, C2, C3 | `app/start-test!` with the mapper wired; 1,000 bound MIDI CCs, then 1,000 unbound OSC fader messages, sent from another thread; the show lock with Clear triggers and HIT's Clear | 0 commits, then 1,000; A1's binding removed, HIT's Clear refused |
| D1, D2 | the keys that `/grid/1/1` and `/play` give, with and without the default mappings; BLACKOUT, then a key bound to A1 | the keys differ; A1 plays during BLACKOUT |
| E | `learn/takes?` on an OSC fader message; that fader bound to a toggled A1, moved through 12 messages | taken; A1 on/off 12 times |

I also ran `clj -M:mac-arm:test` on `triggers-test`, `osc-test`, `watchdog-test` and `input-mapper-test` (54 tests, 357 assertions, 0 failures), and kondo on the area (0 errors, 0 warnings).

## 3. Proposed improvements

### Quick wins

**QW1. Holds that end.** Fixes #2, and the safety half of #4.
- **Steps:**
  1. In `handle-input` (`events/handlers/triggers.clj:235-263`), a press is a repeat only while what its key's activation started is still held. For a vibe role, that means the engine holds the role from an input (`[:vibe-runtime :held role :src]` is `:input`), or the role's pulse is held. For a While-held cell or show, its key is still in `[:playback :active-cues]`; for a While-held effect, its cell is still `:active?`. Otherwise the stale activation goes, and the press plays as new. The check is a new pure fn, `still-holds?` (**NEW**).
  2. An OSC message with no arguments gives a press and its release at the same timestamp: a tap (`input/osc.clj:112-120`).
  3. The watchdog times HIT, ACCENT and FLASH holds by their pulse's age on the show clock, from the pulse view `due` already gets (`vibes/watchdog.clj:46-66`). `stuck?` (`:68-78`) checks the report's pulse id for those roles. Only VIBE keeps its wall-clock `:at`, and a held VIBE lights nothing.
- **Examples** (key k):

| State | Input on k | Now | After |
|---|---|---|---|
| k holds HIT | press, no release since | ignored | ignored |
| k's activation is HIT, but the watchdog let go | press | ignored | `:vibe/press :hit`, a new activation |
| k's activation is While-held A1, and a click stopped A1 | press | ignored | `:grid/activate-cell` A1 |
| k bound to While-held A1 | `/go`, no arguments | A1 on for good | A1 on and off in the same turn |
| HIT held; wall clock stepped back 1 h | the clock's tick, pulse age 61 s | not due | due |

- **Invariant:** a press is dropped only while what the key's last press started is still held.
- **Files:** `events/handlers/triggers.clj`, `input/osc.clj`, `vibes/watchdog.clj`; `vibes/engine.clj:527-538` if `let-go-of-stuck` needs the pulse id.
- **Tests:** `laser-show.events.handlers.triggers-test/a-press-after-the-watchdog-let-go-plays-test`, `…/a-press-after-a-click-stopped-the-cell-plays-test`, `…/a-bang-bound-to-a-while-held-cue-leaves-it-off-test`, `laser-show.input.osc-test/a-message-without-arguments-is-a-tap-test`, `laser-show.vibes.watchdog-test/a-wall-clock-step-neither-hides-nor-hastens-a-stuck-key-test` (all **NEW**). `triggers-test/a-repeated-press-while-held-keeps-the-first-activation-test` and the vibe walk stay green.
- **Effort** S · **Risk** Low–Med: the repeat rule changes only after a hold has ended · **Tier** 1

**QW2. The show lock keeps a cell's bindings.** Fixes #10.
- **Steps:** add `:input/clear-cell-triggers`, `:input/remove-trigger` and `:input/update-cell-trigger-action` to `blocked-events` (`events/show_lock.clj:34-108`), beside `:vibe/clear-control`. Learning stays open, as `README.md:203` promises; say in the README that learning adds a cell's key and moves a role's.
- **Files:** `events/show_lock.clj`, `README.md:203`.
- **Tests:** `laser-show.events.show-lock-test/locked-keeps-a-cells-bindings-test` (**NEW**); `blocked-events-name-real-events-test` (exists) covers the names.
- **Effort** S · **Risk** Low: a refusal and its notice · **Tier** 2 by path (the show lock). It only tightens, so it needs just the owner's yes on the UX.

**QW3. rekordbox: an odd number reads as nil.** Fixes #12.
- **Steps:**
  1. `parse-int` and the `Size` coercion return nil for a number that is non-finite or out of range (`rekordbox/xml.clj:44-45`, `:202`). So does OneLibrary's `->long` (`rekordbox/onelibrary.clj:66-71`).
  2. Guard `names-by-id` and `track-lists` as `content->track` is guarded.
  3. Add a seeded property test over the fixture: every truncation, and every numeric attribute replaced by `1e30`, `Infinity`, `NaN`, `-1` or `""`, gives a library or an ex-info with a `:reason`, never another exception.
- **Files:** `rekordbox/xml.clj`, `rekordbox/onelibrary.clj`, their tests.
- **Tests:** `laser-show.rekordbox.xml-test/one-odd-number-is-nil-test`, `laser-show.rekordbox.xml-test/every-cut-and-odd-value-reads-or-says-why-test` (seed via `REKORDBOX_FUZZ_SEED`/`_SEEDS`), `laser-show.rekordbox.onelibrary-test/odd-number-columns-read-as-nil-test` (all **NEW**).
- **Effort** S · **Risk** Low · **Tier** 2 by path (the rekordbox XML and stick). The pin already exists (`test-resources/rekordbox/`, `expected-pdb.edn`), and the format doesn't change.

**QW4. Unbound inputs cost nothing.** Fixes #14, and #17's dead `:time`.
- **Steps:**
  1. The mapper sends `:trigger/input` only when `triggers/bound?` says the input resolves: a press with a binding, or a release with an activation. The key filter makes the same read on the FX thread (`views/key_triggers.clj:55`).
  2. `handle-input` returns `{}` for an input with no binding and no activation (`events/handlers/triggers.clj:235-263`). Today such an input still gets `update-runtime`'s writes (`:191-219`).
  3. Drop the mapper's `:time` (`events/handlers/input_mapper.clj:110`) and fix its ns doc (`:16-17`).
- **State:** nothing new. `:activations` stays (session state, not a document root). The write-only keys go in QW5.
- **Files:** `events/handlers/input_mapper.clj`, `events/handlers/triggers.clj`. `triggers_test.clj:52-60`, whose premise is an unbound press's `:held-inputs`, changes.
- **Tests:** `laser-show.events.handlers.input-mapper-test/an-unbound-osc-fader-queues-nothing-test` (1,000 messages, 0 dispatches) and `laser-show.events.handlers.triggers-test/an-unbound-press-commits-nothing-test` (both **NEW**).
- **Effort** S · **Risk** Low. A press that arrives in the instant a learn binds its key is dropped, but a learn's own press is marked `:learn-only?` anyway. **Speed:** 1,000 commits become 0 (counted, probe C2); latency unverified · **Tier** 1 (two files and a race to note)

**QW5. Delete the old trigger engine's remnant.** Fixes #16, and deletes the write-only keys behind #14.
- **Steps:**
  1. Delete `definition-action`, `handle-fire`, `:trigger/fire` and `:trigger/tap-tempo` (`events/handlers/triggers.clj:46-58`, `:310-326`), and the `triggers` defstate (`state/domains.clj:100-103`).
  2. Delete `subs/trigger-definitions`, `trigger-runtime` and `active-trigger-count` (`subs.clj:2129-2142`), and their use in `views/components/keyboard_settings.clj:21-25`.
  3. Delete `:held-inputs`, `:active-triggers` and `:last-input-time` (`state/domains.clj:105-114`) and their clears (`state/persistent.clj:284-289`, `triggers.clj:272-280`).
  4. Delete `matcher` and the unused `janitor`, `shuffle_bag` and `tap_tempo` fns.
  5. Rewrite the four tests that write `[:triggers :definitions]` (listed in #16) to use the trigger map, and the ones that assert the deleted keys (`test/laser_show/events/handlers/triggers_test.clj:18-32`, `:108-109`, `:325`, `:365`, `:689`).
- **Files:** as listed.
- **Tests:** the rewritten ones; `laser-show.ui-test.settings-test` still lists the overridden shortcuts.
- **Effort** S · **Risk** Low: nothing in `src` writes the path, and it isn't saved. The plugins plan lists `:triggers` as a root plugins may read (`plans/2026-11-24-plugins/01-plugin-api.md@5257d6b5:253`). · **Tier** 1. It edits `state/persistent.clj`'s session reset, not its mapping.

**QW6. Tidy the router, schema and event model.** Fixes #17 and #18.
- **Steps:**
  1. Router errors log the handler's id and stack, at most once a second per handler (`input/router.clj:161-176`).
  2. Delete the store wrappers and the `on-*` helpers (`:16-38`, `:179-183`, `:239-269`). `keyboard_trigger_test.clj:43` gets a local helper.
  3. Delete the dead state keys (`state/domains.clj:566-567`, `:577-580`) and `link/connected?`.
  4. Rename `enable-link!` and `disable-link!` without the `!`.
  5. Hint the `.cancel` at `input/link.clj:372`, and drop `link.clj` from the reflection baseline in the same commit.
  6. Drop `:pitch-bend` from `event-types`, or make pitch bend a CC-like value. Return nil from `unscale-value` when min equals max.
- **Tests:** the existing router, events and link tests; `laser-show.input.router-test/a-failing-handler-is-logged-once-a-second-test` (**NEW**).
- **Effort** S · **Risk** Low · **Tier** 0

### Medium refactors

**M1. An OSC input model.** Fixes #1 and #9; finishes #2's bang case if QW1 hasn't.
- **Steps:**
  1. The server's handler remembers the last value of each unmapped address. That memory is a runtime atom in `osc/create-osc-handler`'s closure (`input/osc.clj:126-140`), dropped with the server. An address presses when its value rises from 0 and releases when it returns to 0. It doesn't press again while above 0.
  2. A press learn skips an OSC press whose value isn't 1 (a fader's 0.37, say). A fader learn still takes it (`input/learn.clj:55-78`).
  3. Ints 0 and 1 read as 0.0 and 1.0. Other ints are divided by 127, unless a mapping gives `:range` (**NEW**, optional). A string or blob presses nothing.
  4. Add sender-shaped fixtures to `test/laser_show/input/fixtures.clj`: TouchOSC float buttons, faders, XY pads and `/accxyz` with three floats; Companion's `/go 1` with no release; QLab's message with no arguments.
- **Examples** (unmapped addresses):

| Messages | Now | After |
|---|---|---|
| `/b 1.0`, `/b 1.0`, `/b 0.0` | press, press, release | press, –, release |
| `/f 0.37`, `/f 0.42`, `/f 0.55` | 3 presses: a toggled cue flashes | press, –, –; a press learn skips `/f` |
| `/go` (no arguments) | press | press, release |
| `/b 1` (int) | press, value 0.0079 | press, value 1.0 |
| `/b "off"` | press | nothing |

- **Invariants:** an address presses at most once per rise from 0; every numeric message still writes `[:osc path]` to the store.
- **Files:** `input/osc.clj`, `input/learn.clj`, `test/laser_show/input/fixtures.clj`.
- **Tests:** `laser-show.input.osc-test/an-unmapped-fader-presses-once-test`, `…/int-toggle-reads-0-and-1-test`, `…/a-string-presses-nothing-test`, `laser-show.events.handlers.input-test/a-press-learn-skips-a-moving-osc-fader-test`, `laser-show.events.handlers.triggers-test/an-osc-fader-bound-to-a-cue-toggles-it-once-test` (all **NEW**).
- **Owner question:** is an OSC address whose values fall strictly between 0 and 1 ever a button? (★ no: it's a fader.)
- **Effort** M · **Risk** Med: it changes what saved OSC bindings do, for the better · **Tier** 1. The trigger map keeps its keys (`{:source :osc :id address}`).

**M2. A seeded walk of the trigger layer.** Fixes #8; it is the safety net for QW1, M1 and M3.
- **Steps:** `test/laser_show/events/trigger_walk_test.clj` (**NEW**), on the model of `vibes/engine_fuzz_test.clj` and `laser-show.test-support.walk`.
  - **World:** bindings of every action type (held and toggled cue and effect cells, every role, a zone map pad, tap tempo) on MIDI notes, OSC buttons, faders and bangs, gamepad buttons and keyboard keys.
  - **Steps:** real-shaped inputs from `input/fixtures.clj`, through `router/dispatch!` and the mapper (with a capturing dispatch) into `events/handle-event-pipeline`. Also lost releases, bangs, retires (Disconnect, All Notes Off, OSC stop, a port move), a channel-filter change, a learn that moves a role, Clear, New/Open, the show lock, BLACKOUT, and clock ticks with the watchdog's reports.
  - **Invariants:**
    - I-1: a While-held cell that plays has a key holding it, or a click started it.
    - I-2: no activation outlives its source's retire.
    - I-3: once a hold has ended any other way, its key's next press plays.
    - I-4: an unbound input leaves the state `identical?`.
    - I-5: an OSC address toggles a cue at most once per rise from 0.
    - I-6: no vibe voice plays during BLACKOUT, and, once L1 decides, no keyed cell.
  - Seeds come from `TRIGGER_FUZZ_SEED`/`TRIGGER_FUZZ_SEEDS`, with fixed defaults. A failure prints the seed and its input, shrunk with `walk/shrink`.
- **Files:** the new test, and `test/laser_show/input/fixtures.clj`.
- **Tests:** `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test` (**NEW**). I-3 and I-5 fail today; they land with QW1 and M1.
- **Effort** M (about 300–400 lines) · **Risk** Low: tests only · **Tier** 1

**M3. Hold guards for While-held cells.** Fixes #6.
- **Steps:**
  1. While any MIDI input is connected, the device worker lists the inputs every few seconds, on its own thread (`input/devices.clj`). An input that has left the list is disconnected as if asked, so `:input/midi-disconnected` retires its holds (`events/handlers/input.clj:153-165`).
  2. A channel-filter change retires the MIDI holds (`:167-173`).
  3. Load Defaults, or removing a mapping, retires the OSC holds (`:257-269`).
  4. The owner's call: a hold limit for While-held cells. ★ the vibes' `max-hold-secs` (60 s, `state/domains.clj:325`), reported by the show clock as the vibe watchdog's reports are.
- **Examples:**

| Event | Now | After |
|---|---|---|
| a MIDI input leaves the list while its note 60 holds A1 | A1 stays on | disconnected and retired; A1 off |
| filter set to `#{1}` while a channel-0 note holds A1 | A1 stays on | MIDI holds retired; A1 off |

- **Files:** `input/devices.clj`, `events/handlers/input.clj`, and `vibes/watchdog.clj` for step 4.
- **Tests:** `laser-show.input.devices-test/an-input-gone-from-the-list-is-disconnected-test` (with the fake source and a stubbed `midi/list-devices`), `laser-show.events.handlers.input-test/a-channel-filter-change-retires-midi-holds-test`, and, with step 4, `laser-show.events.handlers.triggers-test/a-while-held-cell-past-the-limit-lets-go-test` (all **NEW**).
- **Effort** M · **Risk** Med: a listing can be slow on some systems (unverified), but it runs on the device worker, never the event thread · **Tier** 1

**M4. The input setup survives a restart.** Fixes #7.
- **Owner question first:** "Must shows and bindings made before this change still work?" (★ yes.)
- **Steps:**
  1. Decide where the input prefs live (★ the show's `[:config :midi]` and `[:config :osc]`, which are already saved and unused (`state/domains.clj:302-305`), as the CDJ prefs live in `[:config :djlink]`; the alternative is a machine file beside the rig file).
  2. Save MIDI's switch and the names of the inputs to reconnect, and OSC's switch, port and address mappings.
  3. At start-up, `:input/sync` (**NEW**, like `:djlink/sync`, `events/handlers/djlink.clj:144-148`) reconnects them through the device worker.
  4. A press that comes through a mapping is matched by its address too, so a binding learned under the defaults still matches without them. Old keys keep matching while their mapping exists.
- **Contract:** a doc section with EDN examples of the prefs and the OSC key rule. The pin is an old show whose OSC binding was learned under a default mapping, plus a round trip, both committed before the change. The change is additive, so no version bump.
- **Files:** `state/domains.clj`, `events/handlers/input.clj`, `events/handlers/triggers.clj`, `app.clj`, the MIDI and OSC settings views.
- **Tests:** `laser-show.state.persistent-test/input-prefs-round-trip-test`, `laser-show.events.handlers.input-test/start-up-reconnects-saved-inputs-test` (device worker stubbed), `laser-show.events.handlers.triggers-test/a-binding-learned-through-a-default-mapping-matches-after-a-restart-test` (all **NEW**).
- **Effort** M · **Risk** Med: saved files · **Tier** 2

### Larger efforts

**L1. What an input can do, written down.** Fixes #3, #5 and #11; #13 with 01.
- **Steps:**
  1. Write the action table as a contract: each `{:type …}` and the event it sends (`events/handlers/triggers.clj:136-189`), in a section of an existing doc or a new `docs/INPUT_ACTIONS.md` (**NEW**).
  2. Pin it with a test that maps every documented type to its event.
  3. Answer the owner questions below.
- **Owner questions:**
  - **Q1** BLACKOUT and keyed cells. ★ While BLACKOUT is on, a key bound to a cue or effect cell does nothing, and grid clicks still work, as `README.md:203` says. Or darken all output during BLACKOUT; that touches `backend/multi_engine.clj:204-211`, a safety-stage file, so ask first. Or keep today's behaviour and fix `README.md:183` and `:202`.
  - **Q2** OSC senders. ★ An allowlist of sender hosts on the OSC card (empty means any), checked against `:src-host`. Or bind to one interface.
  - **Q3** Legacy actions. ★ `{:type :blackout}` becomes `{:type :vibe :role :blackout}` when an old show is opened; `:apply-preset` is dropped with a notice; the other unmade types stay, documented.
- **Tests:** `laser-show.events.handlers.triggers-test/every-saved-action-type-maps-as-documented-test`, `…/a-key-bound-to-a-cell-is-dark-during-blackout-test` (Q1), `laser-show.input.osc-test/a-sender-not-allowed-presses-nothing-test` (Q2), `laser-show.state.migration-test/a-legacy-blackout-action-migrates-test` (Q3), and with 01 `laser-show.ui-test.dialogs-test/enter-doesnt-allow-a-wider-safety-zone-test` (all **NEW**).
- **Effort** M–L · **Risk** Med: safety behaviour performers can see · **Tier** 2 (BLACKOUT, and the trigger map's saved actions)

**L2. One clock for inputs and vibe mode.** Fixes the rest of #4.
- **Steps:**
  1. Stamp inputs with `common.timing/nanotime-ms` (`input/events.clj:29-80`).
  2. Give the vibe engine a time on the same base (`engine/event-time`, `vibes/engine.clj:495-496`). Holds, taps, the quick-tap rule, rotation and the recording capture then all run on the show clock's base.
  3. Every reader of `:input-time` moves with it: `zone-maps/press-beats`, with its `:now-ms` (`routing/zone_maps.clj:135-144`, `events/core.clj:524`), tap tempo, and the vibe engine.
- **Coordination:** with 02 (the pipeline's `:time` co-effect, `events/core.clj:125-128`, which history and others read) and with the performance-recording plan, whose wall-to-clock join would go.
- **Tests:** `laser-show.events.handlers.vibes-test/holds-and-taps-ignore-a-wall-clock-step-test` (**NEW**); the vibe walk.
- **Effort** M · **Risk** Med: every `:input-time` reader changes · **Tier** 1 (session state only, but cross-area)

**L3. Gamepad bindings by controller.** Fixes #19.
- **Steps:** key a gamepad binding by the controller's identity and its slot among pads of the same kind, and migrate the old `[slot button]` keys.
- **Tests:** `laser-show.input.gamepad-test/a-replugged-pad-keeps-its-bindings-test` (**NEW**, stubbed manager).
- **Effort** M · **Risk** Med · **Tier** 2 (the trigger map's keys). Needs real pads (§5).

## 4. Suggested order of work and dependencies

1. **M2's walk and QW1 together.** The walk's I-3 is QW1's failing test. This removes the stuck light and the dead key.
2. **M1**, the flashing fader. It shares no files with QW1 except `input/osc.clj`'s bang rule: do QW1's tap first.
3. **M3**, after QW1: both touch the retire paths in `events/handlers/triggers.clj`.
4. **QW4**, any time. Do it before QW5 and QW6, which edit the same handlers and subs.
5. **The owner's questions, then L1 and QW2.** Both are tier 2 and small once answered.
6. **M4** (tier 2), once the owner says where prefs live.
7. **QW3**, independent.
8. **QW5, QW6**, the polish.
9. **The CDJ brief:** G1 is ready with the ★ delay in §2.2; G2 needs the owner.
10. **L2**, with 02 and the performance-recording plan.
11. **L3**, when pads are at hand.

**Dependencies on the other areas:**
- **Views/UI (01):** M1's trigger editor could warn about OSC faders; M4 changes the MIDI and OSC cards; QW2 adds a refusal notice; QW5 touches `keyboard_settings.clj`; #13 is 01's dialog.
- **Events/state (02):** QW5 edits `state/persistent.clj`'s session reset and `state/domains.clj`; QW2 and L1 edit the show lock; M4 touches persistence and migration; L2 changes the `:time` co-effect.
- **Animation/effects (03):** QW1's watchdog reads `show-time/pulse-view` (`animation/show_time.clj`). F19's channel guessing is in their `modulator_evaluators.clj:219-229`.
- **Output pipeline (04):** L1 Q1's "darken the output" option would change `backend/multi_engine.clj:204-211`, a safety-stage file (ask first).
- **Testing/build/tooling (06):** M2's walk (default seeds in the unit run, sweeps by hand), QW3's property test and M1's sender fixtures.

**Where this touches the performance-recording plan** (`performance-recording/plan`, `plans/2026-12-02-performance-recording/`):
- **#4 and L2:** its capture path stamps entries with wall-clock `:t` and joins them to the show clock each tick (`02a-capture-path.md` §3). L2 would remove that join. Decide L2 before R1 builds the join, or build R1 as written and simplify later.
- **#3 and L1 Q1:** a pass ends at BLACKOUT (its S-2, and the BLACKOUT row of its `00-overview.md` §1). Neither answer to Q1 changes that, but Q1 should be settled before R1's tests pin BLACKOUT's behaviour.
- **M1:** R1 uses OSC's `/record` (`input/osc.clj:60`; its §1 "Dead keys" row). A mapped trigger keeps press and release; a `/record` with no arguments becomes a tap, which is what a Record button wants.
- **QW1:** a bang becomes a press and a release at the same time, so two log entries (`02a` §2) and a press item of minimum length.

**The plugins plan:** QW5 deletes the `:triggers` root that `plans/2026-11-24-plugins/01-plugin-api.md@5257d6b5:253` lists.

**Plan hygiene:**
- `plans/2026-11-07-improvement-review/00-overview.md@e842569c:39` (row 21) says only `triggers.matcher` is used; `:41` and `:131` keep "adopt or delete" open. Both have been stale since `9177b1e3`.
- `plans/2026-11-07-improvement-review/05-input-triggers.md@e842569c` has no `**Status:**` line (`:1-7`), so `plans_check.clj` doesn't list it.
- `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` is 116 commits behind, but no change touched its files.

**Candidate plans:**

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| 1 | Holds that end: a stale activation doesn't swallow a press, a bang is a tap, the watchdog on the show clock (QW1) | 2, 4 | 1 | S | yes | 03 for `show-time/pulse-view`; lands with plan 3 |
| 2 | OSC input model: unmapped values as levels, no flashing; faders not learnable as presses; ints and strings (M1) | 1, 9 | 1 | M | yes; real senders' shapes in §5 | owner: the ★ rule; performance-recording's `/record` |
| 3 | A seeded walk of the trigger layer, invariants I-1 to I-6 (M2) | 8 | 1 | M | yes | none |
| 4 | Hold guards: MIDI unplug watch, filter and mapping changes retire, a hold limit for While-held cells (M3) | 6 | 1 | M | partly (§5 item 1) | owner: the limit |
| 5 | What an input can do: the action table as a contract; BLACKOUT and keyed cells; OSC senders; legacy actions (L1) | 3, 5, 11, and 13 with 01 | 2 | M–L | yes | owner: Q1–Q3; 04 if the output goes dark |
| 6 | The input setup survives a restart; OSC keys survive the mappings (M4) | 7 | 2 | M | yes | owner: where prefs live; 01 for the cards |
| 7 | The show lock keeps a cell's bindings (QW2) | 10 | 2 (it tightens) | S | yes | owner's yes |
| 8 | rekordbox readers: odd numbers are nil; cut-and-odd-value property test (QW3) | 12 | 2 (pin exists) | S | yes | none |
| 9 | Unbound inputs cost nothing (QW4) | 14 | 1 | S | yes | none |
| 10 | Delete the old engine's remnant and the write-only runtime (QW5) | 16, 14 | 1 | S | yes | 01 (`keyboard_settings`), the plugins plan's root list |
| 11 | Router, schema and event-model tidy (QW6) | 17, 18 | 0 | S | yes | none |
| 12 | CDJ follow gaps G1 and G2, sharpened in §2.2 | G1, G2 | 1 | S | yes | owner: G2; ★ retry delay |
| 13 | One clock for inputs and vibe mode (L2) | 4 | 1 | M | yes | 02, the performance-recording plan |
| 14 | Gamepad bindings by controller (L3) | 19 | 2 | M | no | pads |

## 5. Needs hardware or a display

None of these is among H1–H12 (`plans/2026-11-25-manual-checks.md`). H8 (Link), H9 (CDJs and a stick; its step 3 covers G2 on real older players) and H10 (held keys and window focus) still stand.

1. **A MIDI controller pulled out mid-press, on macOS and on Windows.** Does the input leave `MidiSystem`'s list while the app runs, and does anything arrive? M3's unplug watch depends on the answer.
2. **Real OSC senders, captured as fixtures:** TouchOSC (buttons, faders, XY, `/accxyz`), Companion or a Stream Deck (presses only, int arguments), QLab (no arguments), Lemur or OSCulator (bundles). Note whether any sends `T`/`F` booleans, which osc-clj 0.9.0 drops. M1's rules depend on it.
3. **OSC over a venue's Wi-Fi.** How often is a release lost? Does the first message from a new sender stall on a reverse DNS lookup when no DNS server answers (#15)?
4. **Gamepads.** Does a pad pulled mid-press release its buttons at once on each OS? What slot does a replugged pad get (L3)?
5. **A foot pedal or clicker that types keys,** bound to a vibe key, pressed while a safety question is open (#13). A desktop check, best done at the same sitting as H10 and H11.
