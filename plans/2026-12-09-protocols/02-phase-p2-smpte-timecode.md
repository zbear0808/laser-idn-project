# Phase P2: incoming clocks: one timecode source for timeline shows (MTC, SMPTE LTC, Art-Net), MIDI Clock and MMC

**Status:** In progress: S1–S9 and C1–C3 built (as-built/p2-smpte.md); open: hardware checks H17, H18, and P3a-9 turning on the Art-Net choice; (owner answered all ★ 2026-12-12, with "abide strictly by the specifications" (§7.7); 2026-12-09; audited 2026-12-09, `audit/02-phase-p2-smpte-timecode.md`; reconciled 2026-12-10, `audit/round-2-reconcile.md`)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/08-device-sessions/A (order only: see §10)   **Supersedes:** none   **Related findings:** ux-review 03 TS-4, TS-15, idea 5, questions 6 and 8; consolidation-review 01 F11; improvement-review 05 #18

Paths are under `src/laser_show/` unless they start with `plans/`, `test/`, `docs/` or `README.md`.

## Start here

Nothing is built. A timeline show that follows timecode (`:timeline/chase :mtc`) reads MIDI timecode only, with a fixed 500 ms freewheel and no offset. This phase adds **SMPTE LTC** decoded from an audio input in pure Java (`javax.sound.sampled`), takes **Art-Net `ArtTimeCode`** from P3's Art-Net socket, and puts one **timecode source** choice, an **offset** and a **freewheel** time in Settings → External Sync. Shows keep chasing "timecode"; Settings decides where it comes from.

P2 also owns the other incoming clock, **MIDI Clock** (tempo) and its transport messages plus **MMC** (moved here from P1 with the overview's `Q-PR-0-c`, into which P1's `Q-PR-1-b` merged): steps C1–C3, sharing this lane's `input/midi.clj`, `services/show_clock.clj` and `animation/show_time.clj` edits.

Next is the owner's answers to the overview's decision list (`00-overview.md` § Decisions: `Q-PR-4`, `Q-PR-0-a`, `Q-PR-0-c`, and this phase's `Q-PR-2-a`…`Q-PR-2-e`), then step S1 on `protocols/p2-smpte` off `origin/master`. Read §1 and §7 first.

## 0. Tier and decisions

**Tier 2:** a new saved preference under `[:config]` (rule 1: `state/persistent.clj:75` saves `[:config]` whole) and a new outside wire format (LTC audio, ArtTimeCode). Nothing on the safety-stage list changes: this decides *when* a chased show plays, not where light goes, so no `Safety-reviewed:` trailer. No file in `animation/` but `show_time.clj`'s chase input, nothing in `routing/` or `services/frame_service.clj`: no contact sheet (no frame changes).

**Opening question:** "Must files, add-ons or bridges made before this change still work?" ★ No for saved shows and settings (the owner's answer on 2026-11-25, 2026-12-03 and 2026-12-04); nothing here needs it anyway: a show saved before P2 opens with `[:config :timecode]`'s default, which is today's behaviour (MTC, 500 ms, no offset). No add-on or bridge is touched.

- **Q-PR-4 (in the overview): how LTC is captured.** ★ Pure Java `TargetDataLine` decoder. This file assumes ★.
- **Q-PR-0-a (in the overview): where the LTC device choice is saved.** ★ With the show: `:timecode` joins `prefs-config-keys` and `machine-config-keys`. This file assumes ★.
- **Q-PR-0-c (in the overview): MIDI Clock tempo and transport.** ★ Three switches, all off; Follow MIDI Clock and Link sync exclude each other. This file assumes ★ (C1–C3).
- **Q-PR-2-a: what a show's "Sync: TC" means once there are three sources.** Today a show saved with Sync TC holds `:timeline/chase :mtc`, and 20+ places read that value (audit finding 3).
  - A ★ Keep the saved value `:mtc`, read as "follows the timecode source picked in Settings". Only words change ("Follow MIDI timecode" → "Follow timecode"). *Cost:* the keyword says MTC while meaning any timecode; no migration, no saved-file change, the overlap rule stays one rule.
  - B Rename to `:timecode`, with a migration in `state/migration.clj` and every site above changed. *Cost:* ~20 files, a migration test, rekordbox import tests (`test-resources/rekordbox/`) re-checked; same behaviour.
  - C A source per show (`:timeline/chase :ltc`, `:artnet`, `:mtc`). *Cost:* the overlap rule (`timeline/shows.clj:150-180`, `tc-range` and `tc-overlap?`) splits by source, Settings and each show's Sync menu both pick sources, and two sources could drive two shows at once.
  - *Blocks:* S2, S5.
- **Q-PR-2-b: who opens UDP 6454 for Art-Net timecode.** P3 owns the Art-Net socket (`03-phase-p3-dmx-artnet-sacn.md` §4, `input.dmx-node`), and a port can be bound once (Art-Net 4: "Art-Net uses only one port of 0x1936").
  - A ★ P3's DMX node (`laser-show.input.dmx-node`, the one owner of UDP 6454) decodes ArtTimeCode with `dmx.artnet/decode` and calls this phase's `laser-show.input.timecode-hub/on-artnet-tc! [fields now-ns]`, `fields` `{:stream-id :frames :seconds :minutes :hours :type}` (§7.2). P2 builds the source and its tests with decoded fields; Settings shows "Art-Net" only once P3's node exists. *Cost:* Art-Net timecode works only after P3.
  - B P2 opens a small 6454 receiver now, which P3 later absorbs. *Cost:* a socket owner written twice, and a second app (a console on the same laptop) may hold 6454 already.
  - *Blocks:* S7.
- **Q-PR-2-c: can the app pick the source by itself?**
  - A ★ No: one source, picked in Settings (default MTC). *Cost:* the operator switches by hand.
  - B "Auto": whichever source runs. *Cost:* two live sources flap the show between them; needs a priority order and a hold time, and tests for both.
  - *Blocks:* S2.
- **Q-PR-2-d: the offset's and freewheel's ranges and sign.** UX review 03 idea 5 sketched freewheel 0.5–5 s and "+ ms = the show runs earlier"; the CDJ latency is −500…500 ms, added to the position (`events/handlers/djlink.clj:33-35`, `timeline/playback.clj:189-202`).
  - A ★ Offset −500…500 ms, added to the timecode (+ runs the show earlier, as the CDJ's); freewheel 0.5…5 s, default 0.5 s. *Cost:* none beyond today's CDJ words.
  - B Offset in frames (−30…30). *Cost:* a second unit next to the CDJ field's ms.
  - *Blocks:* S2, S6.
- **Q-PR-2-e: which MIDI input feeds MTC.** Every connected input feeds one decoder, so two sources interleave (`input/midi.clj:103-104`; improvement-review 05 #18).
  - A ★ A choice in the timecode section, "Any input" by default (today). *Cost:* one saved field and one check in the MIDI handler.
  - B Leave as is. *Cost:* the interleave stays.
  - *Blocks:* S6.

The owner answers these in the overview's one list (`00-overview.md` § Decisions); this file keeps their context and costs.

## 1. Current behaviour (file:line at e8e8c886)

- **Timecode maths** (`timeline/timecode.clj`, pure): rates `[24 25 29.97 30]`, 29.97 is drop-frame (`:9-11`, `:28`); a timecode is `{:h :m :s :f :drop?}` (`:38-53`); `seconds->tc` (`:63-66`), `tc->seconds` (`:76-79`), `format-tc` (`:81-84`), `parse-tc` (`:86-92`), a show's `tc-start` (`:94-103`).
- **MTC** (`input/mtc.clj`): the MIDI receiver thread calls `on-quarter-frame!` and `on-sysex!` (`:189-198`; from `input/midi.clj:103-104`, `:114-122`), which `swap!` a private decoder atom (`:187`). A full run of 8 quarter-frames syncs it (`:96-108`); the anchor is the value + 1.75 frames forward, + 0 reverse (`:62-108`). `position [decoder now-ns {:keys [freewheel-ms]}]` (`:142-166`) returns `{:state :running|:freewheel|:stopped :seconds :fps :tc}`: running while a quarter-frame came within 100 ms (`:32-33`), freewheeling up to `freewheel-ms`, default 500 (`:35`). `current` (`:200-203`) passes `nil`, so the freewheel is always 500 ms. `status` and `mirror-status` (`:168-185`) make the throttled `{:state :fps :text :at-ms}`.
- **The show clock** (`services/show_clock.clj`): each tick reads `(mtc/current)` (`:244`) into `chase-inputs {:mtc …}` (`:245-249`) for `show-time/step` (`:252`), and `status-step` (`:162-185`) puts `(mtc/mirror-status …)` at the status's `:mtc` (`:171`), sent as `:show-clock/status`.
- **Show time** (`animation/show_time.clj`, pure): `chase` (`:305-334`) runs `playback/apply-chase` with the `:mtc` input on every cue `playback/chases-mtc?` (`:314`) and stamps episodes `{:source :mtc}` (`:324`); `step`'s doc (`:491-520`) names `:mtc`; `chase-sources` defaults `:source` to `:mtc` (`:570-575`); `status-paths` puts the status's `:mtc` at `[:backend :input :mtc]` (`:103-111`).
- **Playback** (`timeline/playback.clj`, pure): `chases-mtc?` (`:76-79`), `chases?` (`:87-92`), `chase-beat` (`:137-143`), `apply-chase` (`:164-187`) sets the playhead from `{:state :seconds}`, never integrates; stopped, before beat 0 or past the end goes dark.
- **App state:** `[:backend :input :mtc] {:state :stopped :fps nil :text nil}` (`state/domains.clj:547`); `subs/mtc-status` (`subs.clj:317-321`) feeds the Shows tab chip (`views/tabs/shows.clj:58`), the editor chip (`views/components/visual_editors/timeline_editor.clj:471`) and the rate warning (`views/components/visual_editors/timeline/inspector.clj:244-256`). No `[:config :timecode]`.
- **Settings:** External Sync has Link and CDJ only (`views/tabs/settings.clj:44-52`). The README sends LTC users to an LTC-to-MTC converter (`README.md:139`).
- **MIDI system messages** (`input/midi.clj:82-122`): `create-midi-handler` sends MTC quarter-frames straight to the lock-free MTC decoder (`:103-104`) before the channel filter (`:105-108`). Every other system message reaches the channel filter, and then `midi-msg->event` (`:66-80`) drops it. midi-clj hands Timing Clock over as `{:status :timing-clock :command nil :channel 8}`: `:status` from its table (`overtone/midi.clj:167-178`), `:channel` from `ShortMessage.getChannel`, the status byte's low nibble (`:201-220`). So with a channel filter of `#{0}`, Clock (`0xF8`, channel 8), Start (`0xFA`, 10), Continue (`0xFB`, 11) and Stop (`0xFC`, 12) are dropped before anything could read them. `create-sysex-handler` (`:112-122`) passes only MTC full-frames (`mtc/full-frame?`, `input/mtc.clj:110-117`); its `:data` is the bytes *after* `F0` (`overtone/midi.clj:235-241`), so MMC is dropped too.
- **Tempo and transport.** `:timing/set-bpm` and tap tempo do nothing while Link sync is on (`events/handlers/timing.clj:49-65`); Link's tempo is followed only when it moves by more than a threshold (`input/link.clj:74-86`, `timing.clj:103-123`). `:transport/play` and `:transport/stop` set `[:playback :playing?]` (`timing.clj:67-95`). The CDJs chase a show's position (`animation/show_time.clj:283-315`) but never set `[:timing :bpm]`.
- **Lifecycle we'd join:** `input.devices` owns the MIDI inputs and OSC server on one worker (`input/devices.clj:1-32`, `perform` `:155-169`, `release!` `:203-218`), driven by effects made with `device-request` (`events/core.clj:464-467`, registered `:948-952`); `app/stop!` releases it (`app.clj:265`); `start-test!` opens the workers but dispatches no sync (`app.clj:375-399`); the saved setups reapply via `:djlink/sync` and `:input/sync` at start-up (`app.clj:240-242`), New (`events/handlers/menu.clj:122`) and Open (`menu.clj:228`).

## 2. Root cause

The chase is already source-neutral: it needs only `{:state :seconds}` (`playback.clj:164-187`). What isn't: the show clock reads one source by name (`show_clock.clj:244-245`), the freewheel is a constant because `mtc/current` passes no options (`mtc.clj:200-203`), the status path and its sub are MTC's (`show_time.clj:109`, `subs.clj:317`), and nothing else produces a position. MIDI Clock and MMC never reach a parser: `create-midi-handler` treats every system message but MTC as a channel message, so system real-time bytes meet the channel filter (`input/midi.clj:103-108`).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `timeline/timecode.clj:9-92` | `tc->seconds`, `seconds->tc`, `format-tc`, `drop-frame?` for LTC and Art-Net frames |
| `input/mtc.clj:55-60`, `:142-185` | `stopped-seconds`, `position`, `status`, `mirror-status` move to the hub as the one position model for all three sources (S1); MTC keeps its decoder |
| `timeline/playback.clj:164-187` | `apply-chase` unchanged: it gets the hub's position |
| `animation/show_time.clj:305-334` | `chase` unchanged but for its input's name |
| `input/devices.clj:150-218`, `events/core.clj:464-467` | LTC capture as three more worker ops, opened and released with MIDI and OSC |
| `common/worker.clj:17-30` (`daemon-thread`, `join-fully`) | the LTC reader thread and its stop |
| `animation/cue_timing.clj:45-62` (`finite`, `finite-in`) | reading the saved offset and freewheel |
| `events/handlers/djlink.clj:131-135` | the latency handler's clamp, copied in shape for offset |
| `views/components/djlink_settings.clj` | the settings card's layout and ids pattern (`djlink-latency-field`, `:93`) |
| `input/mtc.clj:189-197` (a lock-free decoder fed on the MIDI thread), `services/show_clock.clj:244-247` (`mtc/current` read each tick) | The MIDI Clock decoder follows it: an atom stepped on the receiver thread, read by the show clock each tick, no event per byte. |
| `services/show_clock.clj:162-185` (`status-step`: the `:show-clock/status` report, sent only when it changes), `show-time/status-paths` (`animation/show_time.clj:103-111`), `events/handlers/timing.clj:214-218` | The clock's state, tempo and newest transport command ride in that report; its handler follows the tempo. |
| `input/link.clj:74-86`, `events/handlers/timing.clj:103-123` | Clock tempo is followed the way Link's is, only when it changes, but at 0.1 BPM steps (Link's `bpm-change-threshold` is 0.01, `:74`, far finer than USB MIDI jitter). |

## 4. Changes per namespace

- `laser-show.input.timecode-hub` (**NEW**, `input/timecode_hub.clj`): the one place a position comes from. Why NEW: three sources share one position model, offset and freewheel, and `input.mtc` is MIDI-only.
  - `position [decoder now-ns {:keys [freewheel-ms]}]`, `status [pos source]`, `mirror-status [old pos now-ms]`: moved from `input/mtc.clj:142-185`, with the decoder's `:last-qf-ns` renamed `:heard-ns` (the last frame or quarter-frame heard).
  - `resolve-position [config positions now-ns]`: pure. `config` is `[:config :timecode]`, `positions` `{:mtc d :ltc d :artnet d}` (decoders); returns the picked source's position with the offset added (§7.2).
  - `on-artnet-tc! [fields now-ns]`, `reset-artnet!`: the Art-Net decoder atom (`!artnet`), written by P3's `input.dmx-node` receive thread (Q-PR-2-b ★). `fields` is `{:stream-id :frames :seconds :minutes :hours :type}`, exactly what `laser-show.dmx.artnet/decode` returns for `{:op :timecode …}` without `:op`; the range checks are here (§7.2).
  - `current [config]`: `resolve-position` over `@mtc`, `@ltc`, `@artnet` at `System/nanoTime`.
- `laser-show.input.mtc` (existing, `input/mtc.clj`): keeps decoding; `position`, `status`, `mirror-status` and `current` go to the hub; `decoder` (NEW, public) returns the atom's value for the hub. `:last-qf-ns` → `:heard-ns` in `initial-decoder` (`:19-30`) and `step-quarter-frame` (`:62-108`).
- `laser-show.input.ltc` (**NEW**, `input/ltc.clj`): LTC decoding and the audio line. Why NEW: a new wire format and device, like `input/midi.clj` beside `input/mtc.clj`.
  - Pure: `initial-decoder`; `step-samples [decoder ^shorts samples ^long offset ^long length ^long channels ^long channel ^long sample-rate ^long end-ns]` → decoder (edges with hysteresis and DC removal, half-bit and bit periods tracked, an 80-bit register, forward and reverse sync, BCD, flags, rate, sync after 3 frames, the anchor stamped by sample index: §7.1); `level [decoder]` → `:none | :low | :ok | :clip`.
  - Device: `list-inputs []` → `[{:name :channels}]` (mixers whose `TargetDataLine` takes 16-bit signed PCM at 48 or 44.1 kHz); `open-line! [name]`; `read-loop! [line on-chunk running?]`; `close-line! [line]`. All interop type-hinted; the loop is primitive (no boxing per sample).
  - Runtime: `!state` (the decoder atom), `on-chunk!` (the reader thread's `swap!`), `decoder`, `reset-decoder!` (tests).
- `laser-show.input.devices` (existing, `perform` at `input/devices.clj:155-169`): ops `:ltc/list`, `:ltc/open` (`:device`, `:channel`), `:ltc/close`; the registry gains `:ltc {:line :thread :running? :device}`; `release!` (`:208-218`) stops the reader (`running?` false, `close-line!` unblocks `read`, `worker/join-fully`). Results `:timecode/ltc-listed {:devices}`, `:timecode/ltc-opened {:device :error}`, `:timecode/ltc-closed` (in the `timecode` namespace, so they route to this phase's handler). The reader thread is `worker/daemon-thread "ltc-capture"`. Opening takes an `:open-line` fn from the registry's `!line-source` (NEW, private), so tests give a fake line (§8).
- `laser-show.input.midi` (existing, `input/midi.clj:82-122`): quarter-frames and full-frames go to `mtc` only from the input `[:config :timecode :mtc-input]` names, or any when nil (Q-PR-2-e ★). `create-midi-handler` sends system real-time (`:timing-clock`, `:start`, `:continue`, `:stop`) to the clock decoder before the channel filter, as it does MTC (C1). `create-sysex-handler` also passes MMC commands (`7F <dev> 06 <cmd> …`) to `midi-clock/on-mmc!`. NEW pure `mmc-command [sysex-data]` → `:stop`, `:play`, `:deferred-play`, `:pause`, `:locate`, … or nil. P1 adds output fns to the same file; the second lane to merge keeps both.
- `laser-show.input.midi-clock` (**NEW**, `input/midi_clock.clj`): the lock-free clock decoder, mirroring `input/mtc.clj`. Pure `step [decoder message now-ns]` and `position [decoder now-ns]` → `{:state :running|:stopped :bpm n|nil :command [seq :start|:continue|:stop]|nil}`, the command numbered so a repeat is seen; `on-message!` (MIDI receiver thread), `on-mmc!` (MMC Play, Stop and Pause join the same numbered command), `current`. Why NEW: a second decoder in `mtc.clj` would mix two clocks with different rules, and the hub is for positions, not tempo.
- `laser-show.services.show-clock` (existing): `(mtc/current)` (`:244`) → `(timecode-hub/current (get-in state [:config :timecode]))`; `chase-inputs` key `:mtc` → `:timecode` (`:245`); `status-step` (`:162-185`) puts `(timecode-hub/mirror-status …)` at `:timecode` with `:source` and the LTC `:level`. It also reads `(midi-clock/current)` and mirrors it as `:midi-clock` (tempo rounded to 0.1 BPM, so a jittering clock doesn't send a report every tick) (C3).
- `laser-show.animation.show-time` (existing): `chase` (`:305-334`) reads `:timecode` from its inputs; `step`'s doc (`:495`) says so; `status-paths` (`:103-111`) `:mtc [:backend :input :mtc]` → `:timecode [:backend :timecode]` (one readout, moved: the status now names its source), and gains `:midi-clock` → `[:backend :input :midi :clock]`. The episode's `:source :mtc` (`:324`, `:574`) stays: it names the show's chase kind (Q-PR-2-a ★).
- `laser-show.state.domains` (existing): `config` (`:270-310`) gains `:timecode` (§5) and `:midi`'s default gains `:clock-follow? false :clock-transport? false :mmc? false`; `backend` (`:521-575`) drops `[:input :mtc]` (`:547`) and gains `:timecode` and `[:input :ltc]`.
- `laser-show.state.history` (existing, `prefs-config-keys`, `:63-65`) and `laser-show.state.persistent` (existing, `machine-config-keys`, `:445-446`): `:timecode` joins both (Q-PR-0-a ★), so it is saved, not undoable, and the default show ships its default.
- `.clj-kondo/config.edn` (existing, `device-io`, `:156`), in S1's commit: `input\.(ltc|timecode-hub|midi-clock)` join `device-io`, so views and pure code read their status from app state, not the atoms.
- `laser-show.subs` (existing, `subs.clj:317-321`): `mtc-status` → `timecode-status` (`{:source :state :fps :text :level}`), and its three callers; NEW `ltc-devices`, `timecode-config`.
- `laser-show.events.handlers.timecode` (**NEW**): the timecode settings' events (§6). Why NEW: `events/handlers/timing.clj` is Link, transport and the show clock's reports; `events/handlers/input.clj` is 589 lines. `events/handlers.clj:51-97` gains `"timecode" (timecode/handle event)`.
- `laser-show.events.handlers.timing` (existing): `:show-clock/status` (`:214-218`) also, when `[:config :midi :clock-follow?]` and not Link sync, sets `[:timing :bpm]` from `:midi-clock` when its rounded tempo changed, and plays or stops on a new command number when `:clock-transport?` (Start, Continue, Stop) or `:mmc?` (Play, Stop, Pause) allows; Start also aligns the beat (the tap tempo's `:align` request, `timing.clj:55-65`). NEW `:timing/midi-clock-sync {:setting :clock-follow?|:clock-transport?|:mmc? :enabled?}`: turning `:clock-follow?` on turns Link sync off (`[:backend :link :sync-enabled?]`, through `set-link-bpm-sync`, `timing.clj:111-112`), and turning Link sync on (`:timing/link-set-sync-enabled`, the toggle, `timing.clj:114-116`, `:233-235`) turns `:clock-follow?` off (Q-PR-0-c ★); `:timing/set-bpm` and tap do nothing while it is on, as under Link (`timing.clj:49-65`).
- `laser-show.events.core` (existing, `:948-952`): registers `:input/ltc-list`, `:input/ltc-open`, `:input/ltc-close` with `device-request`.
- `laser-show.app` (existing, `:240-242`) and `laser-show.events.handlers.menu` (existing, `:122`, `:228`): dispatch `:timecode/sync` beside `:djlink/sync`.
- `laser-show.views.components.timecode-settings` (**NEW**): the card under External Sync (`views/tabs/settings.clj:50-52`, after CDJ): source, MTC input, LTC input and channel, signal, offset, freewheel, the live readout (ids in §8).
- `laser-show.views.components.midi-clock-settings` (**NEW**): a small card under External Sync after Link (the two exclude each other): the three switches of Q-PR-0-c and the clock's readout (`[:backend :input :midi :clock]`), ids in §8 (C3).
- Words (Q-PR-2-a ★): `inspector.clj:259-260` tooltip, `show_table.clj:363`, the chips' tooltips (`views/tabs/shows.clj:56-69` and `timeline_editor.clj:469-481` (ids `shows-mtc-chip`, `timeline-mtc-chip`); consolidation F11's one chip, if it lands first, says "Following timecode"), `README.md:122`, `:139`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :timecode]` `{:source :mtc :offset-ms 0 :freewheel-ms 500 :ltc {:device nil :channel 0} :mtc-input nil}` | Prefs, saved with the show (`persistent.clj:75`, merged over the default); `:timecode` in `prefs-config-keys` and `machine-config-keys` (Q-PR-0-a ★) | `events/handlers/timecode.clj` | Saved, dirty, not undoable (as `[:config :djlink]`) |
| `[:config :midi]` gains `:clock-follow? false :clock-transport? false :mmc? false` | Prefs (`:midi` is in `prefs-config-keys`, `state/history.clj:63-65`) | `:timing/midi-clock-sync` (`events/handlers/timing.clj`) | Saved, dirty, not undoable |
| `[:backend :timecode]` `{:source :mtc :state :stopped :fps nil :text nil :level nil :at-ms 0}` | Session; replaces `[:backend :input :mtc]` (`state/domains.clj:547`) | `:show-clock/status` (`events/handlers/timing.clj:214-218`, via `show_time/status-paths`) | Never |
| `[:backend :input :midi :clock]` `{:state :bpm :command}` | Session (`domains.clj:536`), on `show-time/status-paths` | `:show-clock/status` | Never |
| `[:backend :input :ltc]` `{:devices [] :open nil :requests {} :error nil}` | Session | `:timecode/ltc-listed`, `-opened`, `-closed` handlers, latest `:request-id` only | Never |
| `ltc/!state`, `timecode-hub/!artnet`, `mtc/!state`, `midi-clock/!state` | Runtime atoms | the LTC reader thread, P3's `input.dmx-node` receive thread, the MIDI receiver | Never |
| devices' `!registry :ltc` | Runtime atom | the devices worker | Never |

The level goes through the status as one of four words, so the status event fires only when it changes, not at audio rate.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:timecode/set-source {:source}` | NEW | the source combo (`timecode-settings`) | Pure; `:ltc` returns `:input/ltc-open`, leaving `:ltc` returns `:input/ltc-close` |
| `:timecode/set-offset {:value}`, `:timecode/set-freewheel {:value}` | NEW | the two fields | Pure, clamped with `finite-in` |
| `:timecode/set-ltc-device {:device}`, `:timecode/set-ltc-channel {:channel}` | NEW | the LTC combos | Pure; reopens while the source is `:ltc` |
| `:timecode/set-mtc-input {:device}` | NEW | the MTC input combo | Pure |
| `:timecode/refresh-ltc` | NEW | the card's Refresh button, and its first show | Pure → `:input/ltc-list` |
| `:timecode/sync {:opened?}` | NEW | `app.clj:240-242`, `menu.clj:122`, `:228` | Pure → `:input/ltc-open` when the source is `:ltc` and a device is saved, else `:input/ltc-close` |
| `:input/ltc-list`, `:input/ltc-open`, `:input/ltc-close` | NEW effects | the handlers above | Side effect, `device-request` (`events/core.clj:464-467`) |
| `:timecode/ltc-listed`, `:timecode/ltc-opened`, `:timecode/ltc-closed` | NEW | the devices worker (`devices.clj` `result`, `:150-153`) | Pure; ignores all but the latest `:request-id` |
| `:show-clock/status` | exists (`timing.clj:214-218`) | `show_clock.clj:162-185` | Pure; carries `:timecode` instead of `:mtc`, and `:midi-clock`; follows the clock's tempo and applies a new transport command (§4) |
| `:timing/midi-clock-sync {:setting :enabled?}` | NEW | `midi_clock_settings.clj` | Pure; `:clock-follow?` on turns Link sync off |
| Art-Net timecode | — | P3's `input.dmx-node` calls `timecode-hub/on-artnet-tc!` directly | No event: a runtime atom the show clock reads |

MIDI Clock bytes and MMC are not events: the receiver thread steps `midi-clock/!state`, and the show clock reads it once a tick (§7.4).

## 7. Data examples and invariants

### 7.1 LTC (SMPTE 12M; ITU-R BR.780-2 §1)

- **Bit layout** (`; SMPTE 12M: LTC frame` header over the constants): 80 bits a frame, bi-phase mark (a transition at every bit boundary, and one mid-bit for a 1). Frame units 0-3, frame tens 8-9, drop-frame flag 10, colour-frame flag 11, seconds units 16-19, tens 24-26, minutes units 32-35, tens 40-42, hours units 48-51, tens 56-57, sync word 64-79 `0011 1111 1111 1101` (read first-bit-MSB `0x3FFD`; libltc's reverse match `0xBFFC`). Bits 27, 43, 58, 59 (polarity and binary-group flags) are ignored: their assignment differs between 25 and 30 fps.
- **Bit rate** = 80 × fps: 1920 (24), 2000 (25), 2397.6 (29.97), 2400 (30) bit/s; at 48 kHz a bit is 25, 24 or 20 samples.

| # | Input | Output (`ltc/decoder` read through `timecode-hub/position`, freewheel 500) |
|---|---|---|
| 1 | 48 kHz mono, 10 frames at 25 fps, `01:02:03:00`…`01:02:03:09`, read at its end | `{:state :running :fps 25 :tc {:h 1 :m 2 :s 3 :f 10 :drop? false} :seconds 3723.40}`: forward is the frame + 1, the one that begins at the sync word's end |
| 2 | 1 with every sample negated | the same (bi-phase mark has no polarity) |
| 3 | 30 fps frames with bit 10 set, `00:09:59;29` → `00:10:00;00` | `:fps 29.97`, `:drop? true`, seconds by `tc/tc->seconds` (`timecode.clj:76-79`) |
| 4 | 1 with the sample order reversed | `:direction :reverse`, `:seconds` the frame's start (+0), falling |
| 5 | 1 at 44.1 kHz, and at ±3 % speed | the same frames; rate from the bit period first, settled at the first wrap (ff 24→0 is 25 fps) |
| 6 | 2 good frames, then noise | `:state :stopped :seconds nil`: sync needs 3 frames in a row, each one frame after the last |
| 7 | `01:00:00:00` repeated 5 times (a paused generator) | `:state :stopped`, `:seconds 3600.0`: located, not running |
| 8 | 1, then silence for 300 ms; for 600 ms | `:freewheel`, `:seconds` extrapolated; then `:stopped` at where it stopped |

- **Timestamps:** a frame decoded at sample index i of a chunk of n read at `end-ns` is stamped `end-ns − (n − i) / rate`. The line opens with a buffer of 2048 frames (about 43 ms at 48 kHz) and reads 256-frame chunks. *Unverified* until H16: what a given interface adds on top.

### 7.2 The hub

| `[:config :timecode]` | positions | Output |
|---|---|---|
| `{:source :mtc :offset-ms 0}` | MTC running at 10.0 s, LTC running at 50.0 s | MTC's, 10.0 s |
| `{:source :ltc :offset-ms 40}` | LTC running at 50.0 s | 50.04 s (+ runs the show earlier) |
| `{:source :ltc :offset-ms -40}` | LTC running at 0.02 s | 0.0 s (never below 0) |
| `{:source :ltc :freewheel-ms 2000}` | LTC heard 1.5 s ago | `:freewheel` |
| `{:source :artnet :offset-ms "x" :freewheel-ms ##NaN}` | Art-Net running at 5.0 s | 5.0 s, freewheel 500 (defaults read once, with `finite-in`) |
| `{:source :ltc}` | no LTC heard | `{:state :stopped :seconds nil}`: a chased show stays dark |

- **Art-Net** (`; Art-Net 4: ArtTimeCode` header): `on-artnet-tc!` takes `{:stream-id :frames :seconds :minutes :hours :type}`, the bytes after the header `"Art-Net\0"`, OpCode `0x9700` (little-endian), ProtVer 14, Filler1, StreamId (19 bytes in all). Type 0 = 24, 1 = 25, 2 = 29.97 DF, 3 = 30. Each packet is the frame now (+0); stream 0 only; out-of-range fields (frames ≥ the rate, hours > 23, type > 3) are dropped. P3's `dmx.artnet/decode` returns exactly this map (with `:op :timecode`) and does no range check of its own.

| `fields` (from P3's node) | `now-ns` | Hub's Art-Net decoder |
|---|---|---|
| `{:stream-id 0 :frames 10 :seconds 3 :minutes 2 :hours 1 :type 1}` | t | heard at t, `{:h 1 :m 2 :s 3 :f 10 :drop? false}`, 25 fps, 3723.4 s |
| `{:stream-id 0 :frames 29 :seconds 59 :minutes 9 :hours 0 :type 2}` | t | 29.97 DF, `:drop? true` |
| `{:stream-id 1 …}` | t | ignored (stream 0 only) |
| `{:stream-id 0 :frames 25 … :type 1}` | t | dropped (frames ≥ 25) |

### 7.4 MIDI Clock (what midi-clj hands `create-midi-handler`; Q-PR-0-c ★)

| Message as midi-clj gives it | Decoder before | After | What app state sees |
|---|---|---|---|
| `{:status :timing-clock :channel 8}` × 24, 20.833 ms apart | `{:state :stopped}` | `{:state :running :bpm 120.0}` | the next `:show-clock/status` has `:midi-clock {:state :running :bpm 120.0}`; with Follow on, `[:timing :bpm]` 120.0 |
| the same at 20.80 ms apart | `:bpm 120.0` | `:bpm 120.2` | a report; with Follow on, `[:timing :bpm]` 120.2 |
| `{:status :start :channel 10}` | any | `:command [1 :start]` | with Clock transport on, `[:playback :playing?]` true and an `:align` request |
| `{:status :stop :channel 12}` | running, `[1 :start]` | `{:state :stopped :command [2 :stop]}` | with Clock transport on, `:transport/stop`'s state |
| no clock for 500 ms | running | stopped | the report says stopped; the BPM stays |

Invariants: no MIDI byte becomes an app event on the MIDI thread; the channel filter never drops a system real-time message; `:bpm` is finite and inside the app's tempo range (`cue-timing/tempo`) or nil; one command number is applied once.

### 7.5 MMC (midi-clj `:data`, the bytes after `F0`; Universal Real Time SysEx sub-ID 06)

| `:data` | `mmc-command` |
|---|---|
| `[0x7F 0x7F 0x06 0x02 0xF7]` (all-call) | `:play` |
| `[0x7F 0x10 0x06 0x01 0xF7]` | `:stop` |
| `[0x7F 0x7F 0x06 0x09 0xF7]` | `:pause` → treated as stop |
| `[0x7F 0x7F 0x06 0x44 0x06 0x01 0x21 0x00 0x00 0x00 0x00 0xF7]` (Locate) | `:locate`, ignored (Q-PR-0-c ★ A) |
| `[0x7F 0x7F 0x01 0x01 …]` (MTC full-frame) | nil (still goes to `mtc/on-sysex!`) |

Command bytes: 01 Stop, 02 Play, 03 Deferred Play, 04 Fast Forward, 05 Rewind, 06 Record Strobe, 07 Record Exit, 09 Pause, 44 Locate (Web: http://midi.teragonaudio.com/tech/mmc.htm; MMA RP-013). Cite them in the code as `; MMC (MIDI 1.0 RP-013): command 0x02 Play`.

### 7.3 Invariants

- No source thread touches app state or the event queue (`mtc.clj:8-12`'s rule); the show clock reads the atoms once a tick.
- A source not picked never drives a show, whatever it receives.
- Every saved number is read with `cue-timing/finite-in` against its range (Q-PR-2-d), in `resolve-position` only.
- No `Thread/sleep`: `TargetDataLine/read` blocks on the line, and `close-line!` unblocks it.
- The reader thread is always stopped by `release!`; `start-test!` never lists or opens an audio line, and no unit test does (the fake line, §8).
- A refused microphone permission or an unplugged interface reads silence or throws: the status says `:none` / the open's `:error`, never a hang.

## 8. Steps and tests

Each step commits with its tests green: `clj -M:<platform>:test -n <ns>` per test ns, `clj -M:kondo --lint src test --parallel --fail-level warning`, and `clj -M:<platform>:reflection` where it says.

- **S1. The position moves to the hub** (refactor, no behaviour change). Pins, green before and after: `laser-show.input.mtc-test` (all 7, `freewheel-and-stop-thresholds-test` among them), `laser-show.timeline.playback-test/apply-chase-examples-test`, `laser-show.services.show-clock-test/timecode-status-reaches-app-state-test`.
- **S2. The hub picks the source, offset and freewheel.** `[:config :timecode]` default in `domains.clj`; the show clock and show time read `:timecode`; the status moves to `[:backend :timecode]`; `subs/timecode-status`. NEW `laser-show.input.timecode-hub-test/source-selection-test`, `…/offset-and-freewheel-test`, `…/bad-config-reads-defaults-test` (§7.2's rows); `laser-show.animation.show-time-test/show-key-chases-mtc-test` with the renamed input; NEW `laser-show.services.show-clock-test/status-names-its-source-test`; `laser-show.services.open-sweep-test` fixture gains `[:config :timecode :offset-ms]` and `:freewheel-ms`; NEW `laser-show.state.persistent-test/timecode-config-round-trips-test`; `laser-show.state.history-test` (`:timecode` is prefs, not undoable). The status path's three existing pins move to `[:backend :timecode]`: `test/laser_show/events/core_test.clj:681`, `test/laser_show/services/show_clock_test.clj:684`, `:830`.
- **S3. The LTC decoder** (pure). NEW test helper `laser-show.test-support.ltc/pcm` (an encoder: frames, rate, sample rate, speed, polarity, noise → `short[]`). NEW `laser-show.input.ltc-test/decodes-every-rate-test`, `…/inverted-signal-decodes-test`, `…/reverse-play-decodes-test`, `…/varispeed-and-44k-decode-test`, `…/noise-never-syncs-test`, `…/repeated-frame-is-stopped-test`, `…/freewheel-and-stop-test`, `…/frames-stamped-by-sample-index-test` (§7.1's rows). NEW seeded walk `laser-show.input.ltc-property-test/encode-decode-round-trip-test` (`LTC_FUZZ_SEED`, `LTC_FUZZ_SEEDS`; random start, rate, speed, amplitude, DC, noise; shrunk with `laser-show.test-support.walk/shrink`). `clj -M:<platform>:reflection`.
- **S4. The audio line on the devices worker.** NEW `laser-show.input.devices-test/ltc-line-opens-once-and-closes-on-release-test`, `…/ltc-reopen-closes-the-old-line-test`, `…/ltc-open-error-is-reported-test` (a fake line: a `read` that hands out `ltc/pcm` chunks, then blocks until closed); NEW seeded walk `laser-show.input.devices-test/ltc-lifecycle-walk-test` (list, open, reopen, unplug (the fake `read` throws), close, release; `LTC_LINE_FUZZ_SEED`, `LTC_LINE_FUZZ_SEEDS`; one line open at most, every reader thread joined); `laser-show.ui-test.app-lifecycle-test/stop-writes-nothing-and-closes-each-device-once-test` stays green (headless).
- **S5. The events.** NEW `laser-show.events.timecode-handlers-test/set-source-opens-and-closes-ltc-test`, `…/offset-and-freewheel-clamp-test`, `…/sync-after-open-reopens-the-saved-line-test`, `…/stale-ltc-results-are-ignored-test`; `laser-show.events.timing-handlers-test` stays green.
- **S6. Settings card and MTC input** (Q-PR-2-e). NEW TestFX `laser-show.ui-test.timecode-settings-test/source-offset-and-freewheel-test`, `…/ltc-device-list-and-readout-test` (devices mocked through the `:timecode/ltc-listed` event; readout from a written `[:backend :timecode]`). Ids: `timecode-settings`, `timecode-source`, `timecode-mtc-input`, `timecode-ltc-device`, `timecode-ltc-channel`, `timecode-ltc-refresh`, `timecode-ltc-level`, `timecode-offset-field`, `timecode-freewheel-field`, `timecode-readout`. NEW `laser-show.input.midi-test/mtc-from-the-chosen-input-only-test`. `laser-show.ui-test.settings-test` stays green.
- **S7. Art-Net source** (Q-PR-2-b ★). `on-artnet-tc!` and the hidden `:artnet` choice. NEW `laser-show.input.timecode-hub-test/artnet-timecode-test` (each type, a bad field dropped, stream 1 ignored). P3's `laser-show.dmx.artnet-test/art-timecode-decode-test` pins the decoded map, and `laser-show.input.dmx-node-test/art-timecode-reaches-hub-test` (P3a-9) feeds the hub from a loopback packet.
- **S8. Shows and chips read "timecode".** `laser-show.ui-test.shows-tab-test`, `laser-show.ui-test.timeline-editor-test`, `laser-show.ui-test.shows-cdj-views-test` stay green; the inspector's rate warning (`timeline-mtc-rate-warning`) reads `timecode-status`.
- **S9. Docs.** `README.md:122`, `:139` (LTC and Art-Net, no converter); `laser-show.docs-test` and `laser-show.comments-test` green. Add **H16 · LTC from a real source** to `plans/2026-11-25-manual-checks.md`: a USB interface fed by an LTC generator (ShowKontrol, Reaper, a timecode WAV) at 25 and 29.97 DF; lock within 3 frames; offset ±40 ms seen against a flash; unplug mid-show (dark after the freewheel, "No signal", no hang); macOS first open asks for the microphone, and a refusal reads "No signal". Art-Net timecode from a console joins H16 once P3 lands. Add **H17 · MIDI Clock and MMC from a DAW**: Ableton or Logic drives the tempo with MIDI Clock and Play/Stop with Start/Stop and MMC, on macOS and Windows (Java Sound on macOS has had SysEx problems, so MMC there is *unverified*).
- **C1. Pin: system real-time reaches the handler before the channel filter** (red), then the fix in `create-midi-handler`; the kondo `device-io` entry for `input\.midi-clock`. NEW `laser-show.input.midi-test/system-real-time-passes-the-channel-filter-test`: maps exactly as midi-clj builds them (`{:status :timing-clock :channel 8 …}`, made with `overtone.midi/midi-msg` on a real `ShortMessage`), with a channel filter of `#{0}`.
- **C2. The clock decoder and MMC.** `input.midi-clock`, `mmc-command`, `create-sysex-handler`'s MMC branch. NEW `laser-show.input.midi-clock-test/tempo-from-ticks-test` (§7.4's rows), `…/clock-decoder-walk-test` (a seeded walk of clocks, jitter, gaps, Start/Stop and MMC; `MIDI_CLOCK_FUZZ_SEED`, `MIDI_CLOCK_FUZZ_SEEDS`; shrunk with `test-support.walk/shrink`); `laser-show.input.midi-test/mmc-command-test` (§7.5, `:data` without `F0`).
- **C3. The show clock mirrors the clock; the status follows it; settings.** `status-step`'s `:midi-clock`, `status-paths`, the `:show-clock/status` rules and `:timing/midi-clock-sync`, the `[:config :midi]` defaults and their docs in `domains.clj`, `midi-clock-settings`. NEW `laser-show.events.timing-handlers-test/show-clock-status-follows-midi-clock-unless-link-test`, `…/a-transport-command-applies-once-test` (Clock transport and MMC, each switch off and on), `…/clock-follow-and-link-sync-exclude-each-other-test`; NEW `laser-show.services.show-clock-test/status-carries-the-midi-clock-test`; NEW TestFX `laser-show.ui-test.midi-clock-settings-test/clock-switches-test` (ids `midi-clock-settings`, `midi-clock-follow-checkbox`, `midi-clock-transport-checkbox`, `midi-mmc-checkbox`, `midi-clock-readout`). C1–C3 go after S2 (they share `status-step` and `status-paths`) and before S8.

**Phase exit:** every test above green; the integrator's full unit and UI suites in CI on the branch; `LTC_FUZZ_SEEDS=200` and `MIDI_CLOCK_FUZZ_SEEDS=200` locally; H16 and H17 listed (not passed: they need hardware). Q-PR-2-a…e and Q-PR-0-c answered as built.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor in place. `mtc.clj`, `show_clock.clj`, `show_time.clj`, `playback.clj` keep their roles; only `position` and its two helpers move (S1, behind `mtc-test`).
- **LTC output** (the app as timecode master): not now; the test encoder (`test-support.ltc`) is the start of one.
- **Native `libltc` over JNI:** rejected (Q-PR-4 ★): native builds for four OS/CPU pairs.
- **A separate owner for the audio line:** rejected for the devices worker, which already opens, closes and releases each device once (`devices.clj:1-32`).
- **Auto source** (Q-PR-2-c B) and **per-show source** (Q-PR-2-a C): as costed in §0.
- **29.97 non-drop LTC** reads as 30 fps, as MTC's 29.97 does (`mtc.clj:15-17`; `timecode.clj:9-11` has no 29.97 NDF).
- **Art-Net 4 StreamId other than 0, ArtTimeSync (`0x9800`), MTC/LTC rate override:** not now.
- **Song Position Pointer, MMC Locate** (chasing a DAW's position through the hub): Q-PR-0-c D, not now.
- **MIDI Clock in P1** (the first draft): moved here, so one lane owns every incoming clock, `status-step` and `status-paths`.
- **The status under `[:backend :input :mtc]`, extended:** rejected; the readout now names one of three sources, and it moves rather than adding a second one.
- **Hold-on-stop** (UX review 03 question 6: keep the last frame lit when timecode stops): not here; the freewheel setting covers the gap case, and dark stays the stop rule (`playback.clj:164-187`).

## 10. Lanes and merge order

One lane: S1–S9 and C1–C3 share `show_clock.clj`, `show_time.clj`, `input/midi.clj` and the hub.

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| `p2-smpte` | `protocols/p2-smpte` | `input/timecode_hub.clj`, `input/ltc.clj`, `input/mtc.clj`, `input/midi_clock.clj`, `input/midi.clj` (system messages), `input/devices.clj` (LTC ops), `services/show_clock.clj`, `animation/show_time.clj` (chase input, status paths), `events/handlers/timecode.clj`, `events/handlers/timing.clj`, `views/components/timecode_settings.clj`, `views/components/midi_clock_settings.clj`, `subs.clj` (timecode subs) | `mtc-test`, `ltc-test`, `ltc-property-test`, `timecode-hub-test`, `midi-clock-test`, `midi-test`, `show-time-test`, `show-clock-test`, `devices-test`, `timecode-handlers-test`, `timing-handlers-test`, `timecode-settings-test`, `midi-clock-settings-test` | tech-debt/08 phase A if it is in flight (both edit `devices.clj`'s worker); otherwise first, and 08/A rebases |
