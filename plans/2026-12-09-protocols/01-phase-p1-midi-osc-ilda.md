# Phase P1: MIDI feedback, MIDI Clock and MMC, OSC feedback and address patterns, `.ild` export

**Status:** Proposed (2026-12-09; audited 2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/08 (phase A, `input.owner`: soft, see §10), 2026-12-03-controls-map   **Supersedes:** none   **Related findings:** ux-review 06 IN-7 and §5 feature 5 (`plans/2026-12-03-ux-review/06-input-mapping.md:132-136`, `:299-308`, Q7 `:345`); ux-review overview row 13 (`00-overview.md:78`); ILDA import plan §9 (export left out: `git show ea98ff56:plans/2026-12-07-ilda-import.md`, line 320)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`. Library lines are from the jars in `~/.m2` (`overtone/midi-clj 0.5.0`, `overtone/osc-clj 0.9.0`, `deps.edn:18-19`).

## Start here

Nothing is built. P1 finishes the three protocols the app already half speaks: **MIDI** (output and feedback, MIDI Clock, MMC), **OSC** (output and feedback, address patterns) and **ILDA** (`.ild` export). Live ILDA DACs stay add-ons (Q-PR-5): P1 builds no driver.

- **Tier 2**, by planning-guide rule 1 (new keys in `[:config :midi]` and `[:config :osc]`, saved with the show: `state/persistent.clj:75`, `:251-253`) and rule 3 (an outside file: the app starts writing `.ild`). Nothing touches an output driver, the driver map, LSPS or `output.api`, so the add-on answer for P1 is "unchanged" (the overview's Q-PR-1).
- **Frozen contract** (rule 3): the bytes in §7.5 are the contract; the pin is `ilda-export-test/oracle-reencode-test` (S8), committed first and green against the decoder, which outside files already pin (`test/laser_show/animation/ilda_oracle_test.clj`, `test-resources/ilda-files/`). There is no version to raise: IDTF has none.
- **Safety stage:** S9 needs the owner's yes if Q-PR-1-e stays ★ A, because it makes `projector-frame` in `backend/multi_engine.clj` public (AGENTS § Safety Stage). It changes no limit, test or order of stages.
- **Next:** the owner answers Q-PR-1-a … Q-PR-1-f below (and Q-PR-5 and Q-PR-7 in `00-overview.md`); then S1.

### Decisions for the owner (P1)

- **Q-PR-1-a: Which controller gets which light?** A binding remembers the channel and the note, not the device (`triggers/bindings.clj:10-22`), and each controller has its own colour code for its pads (an APC40 uses velocity for colour; a plain controller has on/off).
  - ★ A: Settings lists the MIDI outputs, and the operator ticks the ones that get feedback. Every feedback message goes to every ticked output. Lights use two levels: playing = 127, anything else = 0, as Note On (`0x9n`, velocity 0 for off) for a note binding and CC for a CC binding. *Cost:* two controllers with the same note numbers light each other's pads; no "has a cue" dim or beat blink yet.
  - B: A and also controller templates (APC40 mkII, APC mini, Launchpad Mini) with IN-7's full light language (empty, has a cue, playing, blinking on the beat while queued, role colour on the vibe pads). *Cost:* one velocity table per template, kept in `resources/`, plus the beat-phase blink on the feedback thread; M-L more, and the ux-review's Q7 picks the first templates.
  - C: Pair outputs with inputs by name (the output that shares a connected input's name). *Cost:* names differ by OS (Windows lists output ports under names of their own, *unverified*), so the pairing fails silently there.
  - *Blocks:* S4, S5.
- **Q-PR-1-b: What may MIDI Clock drive?** A DAW or a drum machine sends 24 clock bytes per beat plus Start, Stop and Continue; Link (`ex/link-sync-enabled?`, `state/extractors.clj:148`) can set the tempo too.
  - ★ A: Two separate switches in Settings, both off by default. **Follow MIDI Clock** sets the BPM from the clock (the mean of the last 24 tick intervals, rounded to 0.1 BPM: Link's 0.01 BPM threshold, `input/link.clj:74-81`, is far finer than USB MIDI jitter), never while Link sync is on, and turning it on turns Link sync off (and back). **MIDI transport** makes Start and Continue play (`:transport/play`) and Stop stop (`:transport/stop`); Start also aligns the beat to the clock's beat 1 (the tap tempo's `:align` request, `events/handlers/timing.clj:55-65`). *Cost:* two switches; Song Position Pointer (`0xF2`) ignored.
  - B: Tempo only, no transport. *Cost:* a DAW's Play doesn't start the show.
  - C: A, and Song Position Pointer also moves a playing timeline show. *Cost:* needs P2's timecode hub; much harder to test.
  - *Blocks:* S2, S3.
- **Q-PR-1-c: What does an OSC address pattern mean here?** OSC 1.0 puts the wildcards (`*`, `?`, `[a-z]`, `{a,b}`) in the *message* a controller sends, and matches them against the receiver's plain addresses ("OSC Message Dispatching and Pattern Matching", OSC 1.0; method names may not contain `* ? [ ] { }`). The draft of this plan had it the other way round: wildcards in the app's own mappings.
  - ★ A: Follow the spec. A message such as `/grid/*/1` reaches every mapped address it matches (`address-mappings`, and every OSC address learned in the trigger map), one event each. osc-clj already has the matcher (`overtone/osc/pattern.clj:252-333`, `matching-handlers`). *Cost:* few controllers send patterns (TouchOSC sends plain addresses); it is mostly for scripts and consoles.
  - B: Wildcards in the mappings (one `/grid/*/*` row for a whole TouchOSC grid). *Cost:* not OSC's meaning; a mapping must then say what the matched parts become (a note number from the row and column), which is a new mapping type; and two overlapping patterns need a precedence rule.
  - C: Both. *Cost:* A plus B.
  - *Blocks:* S6.
- **Q-PR-1-d: Where does OSC feedback go?** TouchOSC runs on a tablet whose address can change between gigs.
  - ★ A: To the address the last OSC message came from (osc-clj puts `:src-host` on each message, `overtone/osc/peer.clj:120-123`), at a port set in Settings; or to a fixed host and port when the operator types one. *Cost:* nothing is sent until the controller has sent something.
  - B: A fixed host and port only. *Cost:* retyping the tablet's address when DHCP moves it.
  - *Blocks:* S7.
- **Q-PR-1-e: What does Export .ild write?** An `.ild` file has no safety zone: whoever plays it later (another app, an SD-card projector) sees only its points.
  - ★ A: One laser's frames as that laser is sent them: calibration, the safety zone and the sanitizer applied (the contact sheet's `:sent` stage, `test/laser_show/test_support/contact_sheet.clj:301-307`). *Cost:* the file is specific to that laser's place in this rig; makes `multi-engine/projector-frame` public (safety-stage file: needs the owner's yes and a `Safety-reviewed:` trailer).
  - B: The cue as drawn, before routing, calibration and the safety zone (the contact sheet's `:render` stage). *Cost:* the file carries no safety zone, so a player elsewhere can scan where this rig's zone forbids.
  - C: Let the operator pick A or B in the export dialog. *Cost:* both paths, and the dialog has to explain the difference.
  - *Blocks:* S9, S10.
- **Q-PR-1-f: Which ILDA formats does export write?** IDTF §3.3: writers SHOULD use true colour, and SHOULD be able to write an indexed format for older readers (`docs/ILDA_IDTF14_rev011.md:153-160`).
  - ★ A: Format 5 (2D true colour) by default; Format 1 (2D indexed) with a Format 2 palette section first, as an option, each colour mapped to the palette's nearest. *Cost:* the nearest-colour map and a palette writer.
  - B: Format 5 only. *Cost:* older software and players that read only indexed frames can't open it.
  - C: Also 3D Formats 4 and 0, with z = 0. *Cost:* bigger files that carry nothing more: every point here is 2D (`[x y r g b]`).
  - *Blocks:* S8.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (`file:line` at e8e8c886)

- **MIDI in only.** `input/midi.clj:19-29` lists inputs (midi-clj `midi-sources`), `:139-161` opens one (`open-input!`), `:66-80` turns Note On/Off, CC and Program Change into input events (`midi-msg->event`). `create-midi-handler` (`:82-110`) sends MTC quarter-frames straight to the lock-free MTC decoder (`:103-104`, `input/mtc.clj:189-192`) before the channel filter (`:105-108`). Every other system message reaches the channel filter, and then `midi-msg->event` drops it. midi-clj hands Timing Clock over as `{:status :timing-clock :command nil :channel 8}`: `:status` from its table (`overtone/midi.clj:167-178`), `:channel` from `ShortMessage.getChannel`, the status byte's low nibble (`:201-220`). So with a channel filter of `#{0}`, Clock (`0xF8`, channel 8), Start (`0xFA`, 10), Continue (`0xFB`, 11) and Stop (`0xFC`, 12) are dropped before anything could read them. `create-sysex-handler` (`:112-122`) passes only MTC full-frames (`mtc/full-frame?`, `input/mtc.clj:110-117`); its `:data` is the bytes *after* `F0` (`overtone/midi.clj:235-241`). No output port is listed or opened anywhere, though midi-clj has `midi-sinks` (`overtone/midi.clj:61-64`), `midi-out` (`:145-158`) and `midi-note-on`/`midi-control` (`:250-275`).
- **Device owner.** `input/devices.clj` owns the inputs and the OSC server: `!registry` `{:midi {name midi-in} :osc {:server :port}}` (`:45-49`), one worker thread that runs `submit!`'s requests in order (`:179-194`, request ops `:155-169`), `release!` closes everything once (`:203-218`). The effects that queue requests are `:input/midi-list` … `:input/osc-stop` (`events/core.clj:948-952`).
- **OSC in only.** `input/osc.clj:158-171` opens an `osc-server` with one listener that gets every message; `message-events` (`:74-108`) looks the address up exactly (`:78`); an unmapped address becomes a trigger whose id is the address (`:104-108`); a message with a non-finite number gives no events (`:63-65`, `:110-122`). A message whose address is an OSC pattern (`/grid/*/1`) is looked up as the literal string, misses, and becomes a trigger with id `"/grid/*/1"`. osc-clj can send (`osc-client`, `overtone/osc.clj:178-182`; `osc-reply-msg`, `:17-23`) and match patterns (`overtone/osc/pattern.clj:328-333`); the app uses neither.
- **Saved setup.** `[:config :midi]` `{:enabled? :devices :channel-filter}` and `[:config :osc]` `{:enabled? :port :address-mappings}` (`state/domains.clj:285-288`), live copies at `[:backend :input :midi]` and `[:backend :input :osc]` (`:536-547`), written together by `with-setting` (`events/handlers/input.clj:73-77`), read back from a file by `saved-midi` and `saved-osc` (`:243-256`) and applied at start-up and after Open by `:input/sync` (`:263-278`). `open-sweep-test` makes the saved OSC port and mappings bad (`test/laser_show/services/open_sweep_test.clj:111-112`, `:185`).
- **Tempo and transport.** `:timing/set-bpm` and tap tempo do nothing while Link sync is on (`events/handlers/timing.clj:49-65`); Link's tempo is followed only when it moves by more than a threshold (`input/link.clj:76-86`, `timing.clj:103-123`). `:transport/play` and `:transport/stop` set `[:playback :playing?]` (`timing.clj:67-95`), which is the transport, not streaming (`[:backend :streaming :running?]`).
- **ILDA import only.** `animation/ilda.clj` reads formats 0, 1, 2, 4 and 5 (`:28-29`): `index` (`:110`) and `decode-frame` (`:165-196`: x, y = v / 32768, colours c / 255 in the file's B, G, R order, the blanking bit wins). A clip plays at `default-fps` 30 when none is set (`:62-65`). The import flow is `:ilda/import` → `:fx/show-file-chooser` → `:ilda/chosen` → `:ilda/read` effect → `:ilda/imported` (`events/handlers/ilda.clj:15-58`, `events/core.clj:642-659`, `:968-970`). Nothing writes `.ild`.
- **Offline rendering exists only in tests.** `contact-sheet/cue-ticks` (`test/laser_show/test_support/contact_sheet.clj:257-293`) plays a cue alone without the clock, copying the show clock's tick (`:236-252`; `services/show_clock.clj:238-262`), and reaches the private `#'me/projector-frame` (`:301-307`; `backend/multi_engine.clj:153-162`).
- **Live ILDA DACs** are add-ons on output API 1 (`output/api.clj:26-28`): the owner's own `laser-show-pangolin-addon` (FlashBack 3 over USB through libusb, FlashBack 4 over TCP) and `laser-show-ildawave-addon` (ILDAWaveX16 over ILW, manual check H13, `plans/2026-11-25-manual-checks.md:114`). The per-frame point cap the draft waited for (F-5) is built: C-12 (`docs/OUTPUT_DRIVERS.md:151`, `output/driver.clj:228-242`, applied at `backend/streaming_engine.clj:371`).

## 2. Root cause

1. Input was built one way: the device owner opens no output, and nothing turns app state back into messages (IN-7). Feedback can't be an event handler's job either: the faders live in the input store, not app state (AGENTS § State), and what plays, and the beat, live in the show clock's snapshot (`show-time/latest`, `animation/show_time.clj:693-696`).
2. `create-midi-handler` treats every system message except MTC as a channel message, so system real-time bytes meet the channel filter.
3. `osc.clj` looks addresses up as strings, with no step for a message's pattern.
4. The ILDA import plan left export out (its §9), and the only offline render lives in test support.

## 3. Reuse / extend

| Existing thing (`file:line`) | How it's reused |
|---|---|
| midi-clj `midi-sinks`, `midi-out`'s open (`overtone/midi.clj:61-64`, `:112-119`) | Lists and opens output ports, as `midi-sources` and `open-input!` do for inputs. Excludes the JDK's synthesizer and sequencer (`:49-55`). |
| `input/devices.clj:45-218` (registry, worker, `release!`) | Outputs and the OSC client join the registry and the same open-once, close-once rules. Opening goes through `submit!`; sending does not (§4). |
| `input/mtc.clj:189-197` (a lock-free decoder fed on the MIDI thread), `services/show_clock.clj:244-247` (`mtc/current` read each tick) | The MIDI Clock decoder follows it: an atom stepped on the receiver thread, read by the show clock each tick, no event per byte. |
| `services/show_clock.clj:162-183` (`status-step`: the `:show-clock/status` report, sent only when it changes), `show-time/status-paths` (`animation/show_time.clj:103`), `events/handlers/timing.clj:214-218` | The clock's state, tempo and newest transport command ride in that report; its handler follows the tempo. Nothing on the MIDI thread dispatches an app event. |
| `input/link.clj:76-86`, `events/handlers/timing.clj:103-123` | Clock tempo is followed the way Link's is, only when it changes, but at 0.1 BPM steps of its own (Link's `bpm-change-threshold` is 0.01, `:74`). |
| `events/handlers/triggers.clj:152-176` (`still-holds?`: what plays, per action) | The feedback state per binding reads the same facts (`[:playback :active-cues]`, `[:chains :effect-chains cell :active?]`, the vibe engine's holds). The shared check moves into `triggers/` (handler-free; kondo `handler-free`, `.clj-kondo/config.edn:147`) so feedback and the handler both call it. |
| `show-time/latest` (`animation/show_time.clj:693-696`) | The feedback thread reads it as the engines do (`backend/multi_engine.clj:197`). |
| osc-clj `pattern/matching-handlers` (`overtone/osc/pattern.clj:252-333`) | The OSC 1.0 matcher, with `*`, `?`, `[...]`, `[!...]`, `{a,b}`. Fed a tree built from the mapped addresses. |
| osc-clj `osc-client`, `osc-send-msg`, `:src-host` (`overtone/osc.clj:6-15`, `:178-196`; `overtone/osc/peer.clj:120-123`) | The feedback client; the last sender's host. |
| `contact-sheet/cue-ticks` (`test/laser_show/test_support/contact_sheet.clj:182-293`) | Moves to `src/` as the export's renderer; the contact sheet then calls it, so there is one copy, not two. |
| `idn/frame-rules` `sanitize-frame`, `cut-frame` (`idn/frame_rules.clj:26`, `:44`) | Each exported frame is sanitized, then cut to 65,535 points, IDTF's most per section (§4.2.6), ending dark (C-12's cut). |
| `animation/ilda.clj:23-47` (header offsets, record sizes, `standard-palette`), `decode-frame` (`:165-196`) | The encoder uses the same offsets and palette; the decoder is its round-trip check. |
| `test-resources/ilda-files/` and `ilda_oracle_test.clj` | Outside files: decode one, encode it again, compare the point records byte for byte. |
| `:fx/show-file-chooser` with `:mode :save` (`events/core.clj:635-659`), the import's handler chain (`events/handlers/ilda.clj:15-58`) | The export's Save dialog and its event chain. |
| `test/laser_show/input/fixtures.clj:78` (`midi-source`, a fake javax device), `ui-test/settings_test.clj:116-218` | Get a fake output (`getReceiver` recording what it is sent) beside it; the Settings UI tests grow beside the existing MIDI and OSC cards. |

## 4. Changes per namespace

- `laser-show.input.midi` (existing, `input/midi.clj:82-122`): `create-midi-handler` sends system real-time (`:timing-clock`, `:start`, `:continue`, `:stop`) to the clock decoder before the channel filter, as it does MTC. `create-sysex-handler` also passes MMC commands (`7F <dev> 06 <cmd> …`) to an `on-mmc` fn it is given. NEW pure fns: `mmc-command [sysex-data]` → `:stop`, `:play`, `:deferred-play`, `:pause`, … or nil. NEW `list-outputs`, `open-output!`, `close-output!`, `send-short! [midi-out command channel data1 data2]` (`ShortMessage` to the output's `Receiver`, timestamp -1). Type-hinted (this file already hints its interop).
- `laser-show.input.midi-clock` (NEW): the lock-free clock decoder, mirroring `input/mtc.clj`. Pure `step [decoder message now-ns]` and `position [decoder now-ns]` → `{:state :running|:stopped :bpm n|nil :command [seq :start|:continue|:stop]|nil}`, the command numbered so a repeat is seen; `on-message!` (MIDI receiver thread), `on-mmc!` (MMC commands join the same numbered command), `current`. Why NEW: a second decoder in `mtc.clj` would mix two clocks with different rules.
- `laser-show.services.show-clock` (existing, `services/show_clock.clj:244-247`, `:162-183`): reads `(midi-clock/current)` beside `(mtc/current)` and mirrors it into the status report as `:midi-clock` (tempo rounded to 0.1 BPM, so a jittering clock doesn't send a report every tick).
- `laser-show.input.osc` (existing, `input/osc.clj:74-138`): `osc-msg->events` takes the learned OSC addresses too; an address with pattern characters becomes one event per matching address (osc-clj's matcher), and none when nothing matches. NEW `feedback-messages [desired]` → osc-clj message maps. NEW `open-client!`, `close-client!`, `send! [client msg]`.
- `laser-show.input.devices` (existing, `input/devices.clj`): the registry gains `:midi-out {name midi-out}` and `:osc-client {:client :host :port}`; requests `:midi/connect-output`, `:midi/disconnect-output`, `:osc/set-feedback`; results `:input/midi-outputs-changed`, `:input/osc-feedback-changed`. NEW `send-feedback! [messages]`: called from the feedback thread, it reads the registry and sends to the open outputs directly, not through the request queue, so a slow listing never holds the lights up. `release!` closes outputs and the client with the rest. The input handlers' `osc-state` (`:132-134`) also hands the learned OSC addresses to `create-osc-handler`.
- `laser-show.triggers.feedback` (NEW, handler-free): pure `desired [state snapshot]` → `{endpoint value}` (endpoints in §7.4) from the trigger map, the macro map, what plays and the BLACKOUT flag; pure `changes [last desired]` → what to send. Holds the check moved out of `still-holds?`. Why NEW: no namespace turns state into controller values.
- `laser-show.services.feedback` (NEW): the feedback thread (`common.worker`, or `input.owner` if tech-debt/08 phase A has landed), parked with `common.timing/park-until` at 30 Hz while any feedback output is open, idle otherwise. Each wake: `state/get-raw-state`, `show-time/latest`, `triggers.feedback/desired`, `changes` against its own last sent, `devices/send-feedback!`. It sends every value again when an output opens (a controller starts dark). Its last-sent map is its own runtime atom.
- `laser-show.services.offline-render` (NEW, moved from `contact-sheet`'s `fresh-runtime`, `played-alone`, `tick-beats`, `cycle-map`, `render`, `tick`, `cue-ticks`): `cue-ticks [state k beats input-values]`, with the input values passed in, so the export takes them once (the faders as they are at export time) and the contact sheet keeps its own. Why NEW and in `services/`: it needs `services.frame-service` and `backend.multi-engine`, which `animation/` may not require (`device-io`, `.clj-kondo/config.edn:156`, `:180-181`).
- `laser-show.backend.multi-engine` (existing, `backend/multi_engine.clj:153`): `projector-frame` becomes public, unchanged, for the export and the contact sheet (Q-PR-1-e ★ A only; safety stage, owner's yes).
- `laser-show.animation.ilda` (existing, `animation/ilda.clj`): NEW pure `encode [frames {:format :name :company}]` → `bytes`: one section per frame, a Format 2 palette section first for format 1, the end-of-file header last. Beside the decoder it mirrors, sharing its private offsets. Type-hinted, `*unchecked-math*` as the file has it.
- `laser-show.events.handlers.ilda` (existing, `events/handlers/ilda.clj:50-58`): `:ilda/export`, `:ilda/export-chosen`, `:ilda/exported`.
- `laser-show.events.handlers.input` (existing): handlers for the new Settings events and results; `saved-midi` and `saved-osc` (`:243-256`) read the new saved keys (a port with `port?`, `:205`); `:input/sync` (`:263-278`) reopens the saved outputs and feedback target.
- `laser-show.events.handlers.timing` (existing): `:show-clock/status` (`:214-218`) also, when `[:config :midi :clock-follow?]` and not Link sync, sets `[:timing :bpm]` from `:midi-clock` when its rounded tempo changed, and plays or stops on a new command number when `:clock-transport?` (Start, Continue, Stop) or `:mmc?` (Play, Stop, Pause) allows; NEW `:timing/midi-clock-sync`. `show-time/status-paths` (`animation/show_time.clj:103`) gains `:midi-clock` → `[:backend :input :midi :clock]`.
- `laser-show.events.core` (existing, `:945-975`): registers `:input/midi-output-connect`, `:input/midi-output-disconnect`, `:input/osc-feedback` (each a `device-request`, `events/core.clj:464`) and `:ilda/write`.
- `laser-show.views.components.midi-settings`, `osc-settings` (existing): output list with checkboxes, the two clock switches, MMC switch, the feedback port and host, Send test feedback. `views/components/grid_cell.clj:288-309` and the Shows tab: **Export .ild…**. A small export dialog (NEW, `views/dialogs/ilda_export.clj`): laser (★ A), format, length in beats.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :midi :outputs]` `#{name …}`, `:clock-follow?`, `:clock-transport?`, `:mmc?` (all default off/empty) | Document prefs (`state/domains.clj:287`), merged over defaults on open (`persistent.clj:75`) | `events/handlers/input.clj`, `with-setting` | Saved, not undoable, as `[:config :midi]` is |
| `[:config :osc :feedback]` `{:enabled? false :host nil :port 9000}` (`:host nil` = the last sender, Q-PR-1-d ★) | Document prefs (`domains.clj:285`) | `events/handlers/input.clj` | Saved, not undoable |
| `[:backend :input :midi :available-outputs]`, `:connected-outputs` | Session (`domains.clj:536`) | the devices worker's results | Never saved or undone |
| `[:backend :input :midi :clock]` `{:state :bpm :command}` | Session (`domains.clj:536`), on `show-time/status-paths` | `:show-clock/status` (`timing.clj:214`) | Never saved or undone |
| `[:backend :input :osc :feedback-target]` `{:host :port}` | Session (`domains.clj:541`) | `:input/osc-feedback-changed` | Never saved or undone |
| `midi-clock/!state` | Runtime atom (`input/midi_clock.clj`) | the MIDI receiver thread | — |
| `devices/!registry` `:midi-out`, `:osc-client` | Runtime atom (`input/devices.clj:47`) | the devices worker | — |
| the feedback thread's last sent | Runtime atom (`services/feedback.clj`) | the feedback thread | — |
| `domains.clj` docs for `:midi`, `:osc` | — | — | The new keys are described in the same commit |

No migration: `[:config]` merges over its defaults (`persistent.clj:75`), so a show saved before has the defaults. `open-sweep-test` gets the new saved numbers (the feedback port) in its fixture and its expected list (`open_sweep_test.clj:111-112`, `:185`).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:input/midi-output-connect`, `:input/midi-output-disconnect` (events) | NEW | `views/components/midi_settings.clj`; `:input/sync` (`events/handlers/input.clj:263`) | Pure → effect of the same name |
| `:input/midi-output-connect`, `:input/midi-output-disconnect`, `:input/osc-feedback` (effects) | NEW | registered beside `:input/midi-connect` (`events/core.clj:948-952`) | Effect: `devices/submit!` |
| `:input/midi-outputs-changed`, `:input/osc-feedback-changed` | NEW | the devices worker (`input/devices.clj:155-169` style) | Pure; latest request only (`latest?`, `input.clj:58`) |
| `:input/osc-set-feedback` | NEW | `views/components/osc_settings.clj` | Pure → `:input/osc-feedback` |
| `:show-clock/status` with `:midi-clock` | exists, extended | the show clock (`services/show_clock.clj:183`, `:283`) | Pure; follows the tempo and applies a new transport command (§4) |
| `:timing/midi-clock-sync` `{:enabled?}` | NEW | `midi_settings.clj` | Pure; turns Link sync off when on |
| `:ilda/export` | NEW | `grid_cell.clj:288-309`, Shows tab | Pure → the export dialog's state |
| `:ilda/export-chosen` | NEW | `:fx/show-file-chooser` `:on-result` (`events/core.clj:654`) | Pure → `:ilda/write` with the state it renders from |
| `:ilda/write` | NEW effect | registered beside `:ilda/read` (`events/core.clj:970`) | Effect: renders, encodes and writes off the event thread (a future, as `:ilda/read`), then `:ilda/exported` `{:path}` or `{:error}` |
| `:ilda/exported` | NEW | the `:ilda/write` effect | Pure → a notice |

Feedback sends are not events or effects: the feedback thread sends them (§4). That keeps 30 Hz fader echoes and BLACKOUT edges off the event agent.

## 7. Data examples and invariants

### 7.1 MIDI Clock (what midi-clj hands `create-midi-handler`)

| Message as midi-clj gives it | Decoder before | After | What app state sees |
|---|---|---|---|
| `{:status :timing-clock :channel 8}` × 24, 20.833 ms apart | `{:state :stopped}` | `{:state :running :bpm 120.0}` | the next `:show-clock/status` has `:midi-clock {:state :running :bpm 120.0}`; with Follow on, `[:timing :bpm]` 120.0 |
| the same at 20.80 ms apart | `:bpm 120.0` | `:bpm 120.2` | a report; with Follow on, `[:timing :bpm]` 120.2 |
| `{:status :start :channel 10}` | any | `:command [1 :start]` | with MIDI transport on, `[:playback :playing?]` true and an `:align` request |
| `{:status :stop :channel 12}` | running, `[1 :start]` | `{:state :stopped :command [2 :stop]}` | with MIDI transport on, `:transport/stop`'s state |
| no clock for 500 ms | running | stopped | the report says stopped; the BPM stays |

Invariants: no MIDI byte becomes an app event on the MIDI thread; the channel filter never drops a system real-time message; `:bpm` is finite and inside the app's tempo range (`cue-timing/tempo`) or nil; one command number is applied once.

### 7.2 MMC (midi-clj `:data`, the bytes after `F0`; Universal Real Time SysEx sub-ID 06)

| `:data` | `mmc-command` |
|---|---|
| `[0x7F 0x7F 0x06 0x02 0xF7]` (all-call) | `:play` |
| `[0x7F 0x10 0x06 0x01 0xF7]` | `:stop` |
| `[0x7F 0x7F 0x06 0x09 0xF7]` | `:pause` → treated as stop |
| `[0x7F 0x7F 0x06 0x44 0x06 0x01 0x21 0x00 0x00 0x00 0x00 0xF7]` (Locate) | `:locate`, ignored in P1 (Q-PR-1-b ★ A) |
| `[0x7F 0x7F 0x01 0x01 …]` (MTC full-frame) | nil (still goes to `mtc/on-sysex!`) |

Command bytes: 01 Stop, 02 Play, 03 Deferred Play, 04 Fast Forward, 05 Rewind, 06 Record Strobe, 07 Record Exit, 09 Pause, 44 Locate (Web: http://midi.teragonaudio.com/tech/mmc.htm; MMA RP-013). Cite them in the code as `; MMC (MIDI 1.0 RP-013): command 0x02 Play`.

### 7.3 OSC patterns (Q-PR-1-c ★ A)

| Incoming address | Mapped / learned addresses | Events |
|---|---|---|
| `/grid/1/3` | defaults (`osc.clj:16-54`) | one, `/grid/1/3` (exact, as today) |
| `/grid/*/1` | defaults | two: `/grid/1/1`, `/grid/2/1` |
| `/1/fader[1-2]` with `[0.5]` | defaults | two CCs, controls 1 and 2 |
| `/{play,stop}` with no args | defaults | `:play` and `:stop` presses, each tapped (`osc.clj:67-72`) |
| `/nothing/*` | defaults | none (no trigger with a pattern id) |
| `/grid/*/1` with `[##NaN]` | defaults | none (`bad-number?` first) |

Invariants: an address without pattern characters takes exactly today's path; a pattern never becomes a trigger id or a learned key.

### 7.4 Feedback (Q-PR-1-a ★ A)

| Binding / setting | State | Sent (once, on change) |
|---|---|---|
| `{:source :midi :channel 0 :note 36}` → `{:type :trigger-cue :target [0 0]}` | `[0 0]` in `[:playback :active-cues]` | Note On ch 0, 36, vel 127 to each ticked output |
| the same | `[0 0]` stops | Note On ch 0, 36, vel 0 |
| `[:macro-map]` `{[:midi 0 7] :slider-1}` | fader 1 moved by a second controller to 0.5 | CC ch 0, 7, 64 |
| OSC feedback on, last sender 192.168.1.40, port 9000 | BPM 128 | `/bpm 128.0` to 192.168.1.40:9000 |
| any | BLACKOUT on (`[:vibe-runtime :blackout?]`) | `/blackout 1.0`, and its learned key's pad at 127 |

Invariants: a value is sent only when it differs from the last sent to that endpoint, except all of them once when an output opens; at most 30 sends a second per endpoint; nothing is sent while no output is open; a value is a finite number in 0-127 (MIDI) or a finite float (OSC).

### 7.5 `.ild` export bytes (IDTF rev 011, `docs/ILDA_IDTF14_rev011.md` §4, §5)

Offsets are 0-based (the spec counts from 1).

| Bytes | Value |
|---|---|
| 0-3 | `"ILDA"` |
| 4-6 | 0 (reserved, §4.2.2) |
| 7 | format: 5, or 1 (and 2 for the palette section) |
| 8-15 | the cue's name, ASCII, cut to 8 and zero-padded (§4.2.4) |
| 16-23 | `"LaserSho"` (§4.2.5) |
| 24-25 | records (points), 1-65535, big-endian |
| 26-27 | frame number, from 0 |
| 28-29 | total frames, 1-65535 (0 for a palette section, §4.2.8) |
| 30 | projector 0 (§4.2.9) |
| 31 | 0 (reserved) |

Format 5 record: x, y as signed 16-bit big-endian (`round(v × 32768)` clamped to −32768..32767), status, blue, green, red. Status bit 7 (last point) on the frame's last point only; bit 6 (blanking) on every point with r = g = b = 0 (§5.2.4: every writer SHALL write it). The file ends with a header whose records field is 0 (§3.1).

| Frame in | Records out |
|---|---|
| `[[0 0 0 0 0] [0.5 -0.5 1 0 0]]` | `00 00 00 00 40 00 00 00` (blanked), `40 00 C0 00 80 00 00 FF` (red, last point) |
| `[[1.0 1.0 0 1 0]]` (one point) | sanitized to two (`frame_rules.clj:44-60`): the first a dark copy, then the lit one |
| 70,000 points | cut to 65,535, ending dark (`cut-frame`) |
| `[[##NaN 0 1 1 1] [0 0 1 1 1]]` | the NaN point dropped by the sanitizer |

Invariants: `(ilda/index (encode frames opts))` finds as many frames as were given; each decodes back within 1/32768 in x and y and 1/255 in colour, the blanked points blanked; more than 65,535 frames is refused with a sentence, never cut silently. Export renders at `ilda/default-fps` (30), the rate a re-imported clip plays at.

## 8. Tests (named vars and fixtures)

Pins first (rule 3 and the outside-oracle rule):
- `laser-show.animation.ilda-export-test/oracle-reencode-test`: decode `laser-dac-test.ild` (format 5) and `GHOST.ild`, encode them again, compare each section's point records byte for byte with the file's (headers' names aside). Committed before `encode` and red until it lands.
- `laser-show.input.midi-test/system-real-time-passes-the-channel-filter-test`: maps exactly as midi-clj builds them (`{:status :timing-clock :channel 8 …}`, made with `overtone.midi/midi-msg` on a real `ShortMessage`), with a channel filter of `#{0}`.

Then:
- `laser-show.input.midi-clock-test/tempo-from-ticks-test` (§7.1's rows), `…/clock-decoder-walk-test` (a seeded walk of clocks, jitter, gaps, Start/Stop; `MIDI_CLOCK_FUZZ_SEED`, `MIDI_CLOCK_FUZZ_SEEDS`; shrunk with `test-support.walk/shrink`).
- `laser-show.input.midi-test/mmc-command-test` (§7.2, `:data` without `F0`).
- `laser-show.events.timing-handlers-test/show-clock-status-follows-midi-clock-unless-link-test`, `…/a-transport-command-applies-once-test` (clock transport and MMC, each switch off and on); `laser-show.services.show-clock-test/status-carries-the-midi-clock-test`.
- `laser-show.input.osc-test/address-patterns-test` (§7.3).
- `laser-show.triggers.feedback-test/desired-from-state-test` (§7.4), `…/changes-only-test`, `…/feedback-walk-test` (seeded walk of presses, stops, BLACKOUT, fader moves: never sends an unchanged value, never more than 30 a second).
- `laser-show.input.devices-test/an-output-opens-once-and-closes-once-test`, `…/release-closes-outputs-and-the-client-test` (`fixtures/midi-source` gains a fake `getReceiver`; `with-fake-server` for OSC).
- `laser-show.services.feedback-test/sends-to-a-loopback-osc-receiver-test` (a UDP socket on 127.0.0.1, bounded wait).
- `laser-show.animation.ilda-export-test/format-5-bytes-test`, `…/format-1-palette-test`, `…/round-trip-test`, `…/limits-test` (§7.5).
- `laser-show.services.offline-render-test/matches-the-contact-sheet-test` (the contact sheet now calls it; its own tests stay green).
- `laser-show.events.ilda-handlers-test/export-chain-test` (export → chooser → write → notice; a write error says why).
- `laser-show.services.open-sweep-test` fixture: the feedback port, made bad.
- UI (headless TestFX, stable ids): `laser-show.ui-test.settings-test/midi-outputs-connect-through-the-worker-test` (`#midi-output-…`), `…/clock-switches-test` (`#midi-clock-follow-checkbox`, `#midi-clock-transport-checkbox`, `#midi-mmc-checkbox`), `…/osc-feedback-port-test` (`#osc-feedback-port-field`); `laser-show.ui-test.ilda-export-test/export-from-a-cell-menu-test` (NEW namespace; `#export-ild-menu-item`, `#ilda-export-dialog`). `laser-show.state.controller-setup-test` and `laser-show.events.handlers.input-test` stay green with the new saved keys.
- Contact sheets: none needed for `animation/ilda.clj`'s encoder (it draws nothing), but the offline renderer's move gets one before and after (AGENTS § Frames).
- Lint and reflection: `clj -M:kondo --lint src test scripts --parallel --fail-level warning`; `clj -M:<platform>:reflection` (`animation/`, `services/`, `backend/` hinted; baseline not raised).

**Manual checks** (add to `plans/2026-11-25-manual-checks.md`; none of this is claimed verified): an APC40 or Launchpad lights its pads; TouchOSC on a tablet gets feedback at the last sender's address; a DAW (Ableton, Logic) drives tempo with MIDI Clock and Play/Stop with MMC, on macOS and Windows (Java Sound on macOS has had SysEx problems, so MMC there is *unverified*); an exported `.ild` opens in another app (LaserOS, LaserShowGen or Pangolin) and plays the same.

## 9. Out of scope / alternatives considered

- **Replace or refactor (rule 12):** refactor in place for `input/midi.clj`, `input/osc.clj`, `input/devices.clj`, `animation/ilda.clj`. NEW namespaces only for the clock decoder, the pure feedback rules, the feedback thread and the offline renderer (moved, not copied).
- **Feedback from an event middleware diff** (the draft): rejected. It would run on every event on the event thread, miss the faders (input store) and the beat (show clock), and put a runtime atom in a handler namespace, which kondo forbids (`.clj-kondo/config.edn:183-190`).
- **One event per MIDI Clock byte** (the draft): rejected; 48-72 events a second on the event agent at 120-180 BPM.
- **Song Position Pointer, MMC Locate**, chasing a DAW's position: wait for P2's timecode hub (Q-PR-1-b C).
- **OSCQuery** (HTTP + mDNS discovery): later; patterns and feedback cover TouchOSC and consoles now.
- **Controller templates and IN-7's full light language:** Q-PR-1-a B, a follow-up.
- **Live ILDA DACs in core** (Q-PR-5 B): rejected. The Pangolin and ILDAWave add-ons already show the model, with natives loaded by the add-on (`docs/OUTPUT_DRIVERS.md:607`, `:platforms`, `output/addons.clj:131-155`). Helios, Ether Dream and LaserCube are candidate add-ons in their own repos, not P1 work.
- **`.ild` import/export of 3D** (Q-PR-1-f C) and of several lasers in one file (projector byte > 0): later.

## 10. Steps, lanes and exit

Each step is one commit on `protocols/p1-<lane>` with its focused tests green.

| Step | What | Check |
|---|---|---|
| S1 | Pin: system real-time reaches the handler before the channel filter (red), then the fix in `create-midi-handler` | `clj -M:<platform>:test -n laser-show.input.midi-test` |
| S2 | `input.midi-clock` decoder and its walk; `mmc-command` | `-n laser-show.input.midi-clock-test`, `-n laser-show.input.midi-test` |
| S3 | the show clock mirrors the clock; `:show-clock/status` follows it; settings keys, `saved-midi`, docs in `domains.clj`; Settings switches | `-n laser-show.events.timing-handlers-test`, `-n laser-show.services.show-clock-test`, `-n laser-show.events.handlers.input-test`, open-sweep, `settings-test` clock vars |
| S4 | MIDI outputs in `midi.clj` and `devices.clj`, their events, Settings list | `-n laser-show.input.devices-test`, `settings-test` output var |
| S5 | `triggers.feedback` (with the check moved out of `still-holds?`), `services.feedback`, MIDI sends | `-n laser-show.triggers.feedback-test`, `-n laser-show.services.feedback-test`, `-n laser-show.events.handlers.triggers-test` |
| S6 | OSC address patterns | `-n laser-show.input.osc-test` |
| S7 | OSC client and feedback target, Settings | `-n laser-show.input.devices-test`, `-n laser-show.services.feedback-test`, `settings-test` OSC var |
| S8 | Pin `oracle-reencode-test` (red), then `ilda/encode` formats 5 and 1 | `-n laser-show.animation.ilda-export-test`, `-n laser-show.animation.ilda-oracle-test` |
| S9 | `services.offline-render` moved from the contact sheet; `projector-frame` public (owner's yes, `Safety-reviewed:`) | `-n laser-show.services.offline-render-test`, `laser-show.test-support.contact-sheet-test`, contact sheet before and after |
| S10 | `:ilda/export` chain, `:ilda/write`, dialog, menu items | `-n laser-show.events.ilda-handlers-test`, `clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.ilda-export-test` |

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| `p1-midi-osc` | `protocols/p1-midi-osc` | S1-S7: `input/midi.clj`, `input/midi_clock.clj`, `input/osc.clj`, `input/devices.clj`, `triggers/feedback.clj`, `services/feedback.clj`, `services/show_clock.clj` (the `:midi-clock` read and report), `animation/show_time.clj` (`status-paths`), `events/handlers/input.clj`, `events/handlers/timing.clj`, MIDI/OSC settings views | midi, midi-clock, osc, devices, feedback, timing, settings UI | tech-debt/08 phase A if it is in flight (both edit `input/devices.clj`; else this lane uses `common.worker`, and 08 moves it later) |
| `p1-ilda-export` | `protocols/p1-ilda-export` | S8-S10: `animation/ilda.clj`, `services/offline_render.clj`, `contact_sheet.clj`, `backend/multi_engine.clj` (visibility only), `events/handlers/ilda.clj`, export dialog | ilda-export, offline-render, contact-sheet, ilda events, the export UI test | — |

Both lanes add an effect to `events/core.clj:945-975`: the second to merge keeps both. P2's timecode hub replaces `(mtc/current)` at `services/show_clock.clj:244`, the line S3 adds `(midi-clock/current)` beside: whichever merges second keeps both reads.

**Exit:** every test above green; the integrator's full unit and UI suites on the merged tree in CI; `MIDI_CLOCK_FUZZ_SEEDS=200` and the feedback walk at 200 seeds; the contact sheets for S9; the manual checks listed in `plans/2026-11-25-manual-checks.md`, open until someone with the hardware runs them.
