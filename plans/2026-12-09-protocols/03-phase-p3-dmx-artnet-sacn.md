# Phase P3: DMX512 over Art-Net 4 and sACN (ANSI E1.31)

**Status:** In progress: P3a-1–3 built (as-built/p3a-codecs.md, docs/DMX_ARTNET_SACN.md); P3a-0, P3a-4 onward open; (owner answered all ★ 2026-12-12, with "abide strictly by the specifications" (§7.7); 2026-12-09; audited 2026-12-09; reconciled 2026-12-10, `audit/round-2-reconcile.md`)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-04-tech-debt/03-input-mapper/P2, 2026-12-04-tech-debt/08-device-sessions/A, 2026-12-03-dark-means-dark, 2026-12-09-protocols/02-phase-p2-smpte-timecode (step P3a-9 only)   **Supersedes:** none   **Related findings:** 2026-12-07-consolidation-review/10-dead-output (`SERVICE_TYPE_DMX512`), 2026-12-03-improvement-review 05 #14 (unbound presses)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `.clj-kondo/`.

## Start here

- **Three sub-phases.** P3a is three lanes (`protocols/p3a-codecs`, `protocols/p3a-node`, `protocols/p3a-ui`, §10); P3b and P3c are one each (`protocols/p3b-personality`, `protocols/p3c-dmx-out`):
  - **P3a, Console → App (receive):** the app listens to Art-Net 4 and sACN universes. Each DMX channel is a control, like a MIDI CC: learnable for the two faders (`[:config :input :macro-map]`), as a press for any trigger (`[:config :input :trigger-map]`), and as a NEW `:dmx` modulator on any effect parameter. Faders never pass through the event agent.
  - **P3b, a DMX personality:** a fixed, versioned channel layout (`basic-v1`, `extended-v1`) that a lighting desk patches as one fixture. One click makes the effect cell and bindings it drives.
  - **P3c, App → DMX fixtures (send):** the app sends universes as an Art-Net 4 controller and an sACN source. **Ask-first** (AGENTS § Safety Stage): see the overview's `Q-PR-0-b` (P3's `Q-PR-3-d` and P4's `Q-PR-4-b` merged into it). Blocked until the owner answers it.
- **Tier 2:**
  - saved files: `[:config]`, `[:rig]`, and new trigger-map and macro-map keys;
  - wire formats: Art-Net 4, E1.31;
  - an outside contract: the personality a console's show file is built on;
  - the BLACKOUT and safety rules.
- **Nothing is built.** Next is the owner's answers to the overview's decision list (`00-overview.md` § Decisions), then P3a-0 (the pin).
- **Read first:** §1, §7, then the steps in §8.

## Tier-2 question and decisions for the owner

> **"Must files, add-ons or bridges made before this change still work?"** ★ Shows and settings: no break is needed. Everything here is additive: new `[:config]` keys come in through `:merge-defaults?` (`state/persistent.clj:75`), and `[:rig]` the same way (`:84`). So no migration, and old shows open unchanged. Add-ons and bridges: untouched (Q-PR-1 ★, `output.api` stays at `api-version` 1).

Shared decisions that gate this phase, written out only in `00-overview.md`: **Q-PR-0-a** (device choices with the show; the sACN CID derived, not saved), **Q-PR-0-b** (what P3c may send, and each fixture's confirmed dark state), **Q-PR-1** (DMX outside `output.api`, no USB-DMX add-on kind), **Q-PR-3** (P3a, P3b, then P3c), **Q-PR-7** (BLACKOUT: DMX turns it on, never off; DMX cue selects follow every source's rule) and **Q-PR-3-g** (data loss: presses released, values to 0). This phase's own:

- **Q-PR-3-a · Where the code lives.** A new `dmx/` folder is in none of kondo's groups today (`.clj-kondo/config.edn:139-151`).
  - **A ★** `dmx/` is pure: the codecs, merge, edges, personality and fixture frames, with no sockets and no `state.core`. It joins the `core-code`, `pure-code` and `handler-free` groups, AGENTS' directory table and its type-hint list. The sockets live in one owner, `laser-show.input.dmx-node` (NEW), added to `device-io`. It sits beside `input.djlink`, which also both listens and sends (`input/djlink.clj`). *Cost:* one kondo edit, two AGENTS lines.
  - **B** Everything in `input/`. *Cost:* the pure codecs lose the pure-dir lint, and the send side sits under "input".
  - *Blocks:* P3a-1.
- **Q-PR-3-b · Which DMX channels can be presses.**
  - **A ★** Every channel of a universe the app listens to. A press is a hysteresis edge (on at ≥ 128, off at ≤ 64), sent only on the edge. Unbound presses stop at the mapper once tech-debt/03 P2's `press-matters?` lands (a dependency). *Cost:* a desk crossfade across many channels sends one burst of releases, which reach the handler and do nothing.
  - **B** Only a range the operator sets in DMX Settings (universe, first channel, count). *Cost:* one more setting to explain, and a press can't be learned outside the range.
  - *Blocks:* P3a-5.
- **Q-PR-3-c:** merged into the overview's `Q-PR-7`.
- **Q-PR-3-d:** merged into the overview's `Q-PR-0-b`.
- **Q-PR-3-e · Art-Net OEM code.** Artistic Licence "require that any manufacturer who implements this protocol apply for an OemCode" (Art-Net 4 rev 1.4dp, p. iii). The code is free, and it appears in every ArtPollReply.
  - **A ★** The owner applies at art-net.org.uk before P3a ships. Until then a placeholder is marked in one def. The About text carries the required credit: "Art-Net™ Designed by and Copyright Artistic Licence".
  - **B** Ship without one. *Cost:* against the spec's requirement, and consoles show an unknown product.
  - *Blocks:* P3a-6's release, not its code.
- **Q-PR-3-f:** merged into the overview's `Q-PR-0-a` (★ the CID derived from the interface's MAC, never saved).
- **Q-PR-3-g:** moved to the overview (safety group), where its ★ is now **dark**: presses released and the universe's store values set to 0.0, against hold-last, because AGENTS.md's safety invariant is "a failure goes dark".
- **Q-PR-3-h · What one personality controls.** Effect cells are global today (`services/frame_service.clj:60-78`).
  - **A ★** v1 is one personality for the whole show, like the Master fader (`vibes/faders.clj:67-73`). One per zone group waits for zone-targeted effect cells.
  - **B** One per zone group in v1. *Cost:* builds zone-targeted effect cells first, which is a plan of its own.
  - *Blocks:* P3b.
- **Q-PR-3-i:** merged into the overview's `Q-PR-1` (★ no DMX add-on kind: an Art-Net or sACN node does the job).

The owner answers these in the overview's one list (`00-overview.md` § Decisions); this file keeps their context and costs.

## 1. Current behaviour (file:line)

- **No DMX anywhere.** `idn/hello.clj:262` defines `SERVICE_TYPE_DMX512 0x05`, and `filter-laser-services` (`:373-388`) keeps only the laser types. kondo keeps the constant (`.clj-kondo/config.edn` "IDN spec's constants stay"). No namespace opens UDP 6454 or 5568. The only `DatagramSocket`s are `output/lsps.clj:134` and `idn/hello.clj`.
- **Input path** (*Read*):
  - A device thread calls `router/dispatch!` (`input/router.clj:66-79`). The global handler `process-input-event!` (`events/handlers/input_mapper.clj:62-87`) then writes each `store-keys` key (`:30-49`) with `store/set-continuous-value!` (`input/store.clj:15-20`) for a control change, and queues `:trigger/input` for every press or release, bound or not (`:80-87`).
  - For a source other than MIDI and OSC, `store-keys` already gives `[source channel control]` (`:44`).
  - `bindings/lookup-key` keys a trigger as `{:source :id}` (`triggers/bindings.clj:19-21`), and the learn handler does the same (`events/handlers/input.clj:355-362`).
  - So a new source needs **no change** to the mapper or to bindings.
- **Faders and modulators read the store once a tick.** `show-clock/tick!` reads `(store/get-all-continuous-values)` (`services/show_clock.clj:241`) into `faders/tick-inputs` (`vibes/faders.clj:42-54`). From there the modulators read `input-values`: `eval-midi` and `eval-osc` (`animation/modulator_evaluators.clj:149-166`, map at `:292`), registered as `:external` (`animation/modulators.clj:285-305`).
- **Learn.** A fader's learn takes the first store key that moves 0.08 (`input/learn.clj:65-78`). A press learn takes a note-on or a trigger (`:54-63`).
- **Device owner pattern.**
  - Requests go out as effects: `:input/osc-start` (`events/core.clj:951`) and `:djlink/start` (`:953`) through `djlink-request` (`:469-472`).
  - Results come back as events: `:input/osc-started` (`events/handlers/input.clj:171-188`), which take only the latest request's.
  - Start-up and Open apply the saved setup with `:djlink/sync` and `:input/sync` (`app.clj:240-242`, `events/handlers/menu.clj:122`, `:228`).
  - `release!` runs at stop (`app.clj:265-273`).
- **BLACKOUT** is the vibe role:
  - `vibes/engine.clj:396-413` sets `[:vibe-runtime :blackout?]` (`state/domains.clj:122`) and stops the transport.
  - The engines see it (`backend/multi_engine.clj:76`), but only to keep the test pattern dark (`:159`). A show frame goes out whenever `:playing?` (`:162`).
  - The trigger action `{:type :blackout}` is a plain `:transport/stop` (`events/handlers/triggers.clj:109`).
  - `events/safety_guard.clj` is the ask-first guard for safety-zone edits. It has nothing to do with BLACKOUT.
- **Engines and stalls.** Projector engines wake on `show-time/frame-signal` (`animation/show_time.clj:763`), read `show-time/latest` (`:693`), and go dark on `show-time/stale?` (`:710`, `backend/multi_engine.clj:197-200`).
- **Saved state.**
  - `[:config]` is in project-metadata.edn with `:merge-defaults?` (`state/persistent.clj:75`). `[:config k]` is undoable unless `k` is in `prefs-config-keys` (`state/history.clj:63-65`).
  - `[:rig]` is rig-owned, saved in the rig file and undoable (`state/persistent.clj:84`, `state/rig_file.clj:24-28`, `state/domains.clj:475-486`).

## 2. Root cause

There is no transport for DMX universes and no source for their channels. The input path is already source-generic: store keys, trigger keys, learn, the fader lookup and the modulators. So console control is a new device owner, plus pure codecs feeding the existing router, plus one modulator. It is not a new control path. The send side has no engine. Projector engines are point-frame drivers behind the safety stage (C-1, `docs/OUTPUT_DRIVERS.md` §1), and a DMX universe isn't one.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `input-events/control-change`, `trigger` (`input/events.clj:7-58`) | A changed channel becomes `(control-change :sacn 1 37 v)`; an edge becomes `(trigger :sacn [1 37] :pressed)` |
| `router/dispatch!` (`input/router.clj:66-79`) and the learn slot (`:37-47`) | The node dispatches; learn works unchanged |
| `store-keys` generic branch (`events/handlers/input_mapper.clj:44`), or `input.mapper` once tech-debt/03 P1 moves it | `[:sacn 1 37]` and `[:artnet 1 37]`, with no code change (pinned in P3a-0) |
| `bindings/lookup-key` (`triggers/bindings.clj:10-23`) | `{:source :sacn :id [1 37]}`, with no code change |
| `:trigger/retire` (`events/handlers/triggers.clj:224-247`) | Releases a source's held presses on loss, stop or a moved universe |
| `vibes/faders.clj:28-54` and `show_clock.clj:241` | DMX faders through `macro-map`, read once a tick |
| `eval-midi` (`animation/modulator_evaluators.clj:149-155`) and its registration (`animation/modulators.clj:285-294`) | The pattern for the NEW `:dmx` modulator |
| `faders/master-cell` (`vibes/faders.clj:67-73`) | The pattern for the personality's template cell |
| `input.owner` (tech-debt/08 phase A, NEW there) | The node's worker: lifecycle, generation and release |
| Request-id handlers (`events/handlers/input.clj:53-66`, `:161-203`) and `:djlink/sync` (`events/handlers/djlink.clj:127`) | `:dmx/*` start, stop and sync take only the latest result |
| `input/status.clj:8-16` | NEW `dmx-path` for subs and views (`ui-input-reads` group) |
| `show-time/latest`, `frame-signal`, `stale?` (`animation/show_time.clj:693`, `:710`, `:763`) | P3c's send loop wakes on the tick and goes dark on a stall |
| `common.timing/park-until` (`common/timing.clj:23`) | P3c's 44 Hz pacing and keep-alive; never `Thread/sleep` |
| `trigger_bank/binding-label` and `fader-label` (`views/components/trigger_bank.clj:35-44`, `:120-130`) | Gain `:sacn` and `:artnet` cases |

## 4. Changes per namespace

Why NEW: there's no DMX code at all. Each new namespace owns one wire format or one pure step, and the socket owner is the only one with I/O (Q-PR-3-a ★).

- `laser-show.dmx.artnet` (NEW, pure):
  - Fns: `decode [^bytes b len]` → `{:op :dmx :port-address :seq :physical :data}`, `{:op :poll …}`, `{:op :timecode :stream-id :frames :seconds :minutes :hours :type}` (the raw fields; P2's hub range-checks them), `{:op :sync}`, `{:op :trigger …}`, or `{:op :ignored :opcode n}` (OpNzs and the rest); `encode-dmx`, `encode-poll`, `encode-poll-reply`.
  - It is the only reader of Art-Net bytes, and each opcode constant cites the spec table.
- `laser-show.dmx.sacn` (NEW, pure):
  - Fns: `decode`, `encode-data`, `encode-discovery`, `multicast-group [universe]`, `in-sequence? [last next]`.
- `laser-show.dmx.merge` (NEW, pure):
  - Fns: `step [merge-state packet now-ms]` → `{:state :universe-bytes :lost [source …]}`.
  - Rules: sACN highest priority; ties by HTP. Art-Net HTP of the first two sources, the third ignored, a failed source held 10 s. Data loss per §7.
- `laser-show.dmx.edges` (NEW, pure):
  - Fns: `step [prev-bytes bytes pressed]` → `{:changed [[ch v] …] :presses [ch …] :releases [ch …] :pressed pressed'}`.
  - Uses the hysteresis of Q-PR-3-b.
- `laser-show.dmx.personality` (NEW, pure, P3b):
  - Data: the layouts `basic-v1` and `extended-v1`.
  - Fns: `template-cell [layout addr]`, `bindings [layout addr]`, `cue-select [layout bytes prev]` → `{:page :slot}` or nil.
- `laser-show.dmx.fixtures` (NEW, pure, P3c):
  - Fns: `universe-bytes [fixtures inputs dark?]` → `{universe ^bytes}`. When `dark?`, or while a fixture's `:dark-confirmed?` is false, each fixture sends its `:dark` map (`{offset value}`, Q-PR-0-b ★), not 0: on many fixtures 0 on the shutter is open. A fixture with `:laser? true` sends only its `:blanking` channels (Q-PR-0-b ★).
- `laser-show.input.dmx-node` (NEW, device-io):
  - Built on `input.owner`. One `DatagramChannel` on 6454 (Art-Net) and one on 5568 (sACN), with the multicast joins for listened sACN universes.
  - A receive loop: decode, merge, edges, then `router/dispatch!` for the changed channels only. `{:op :timecode …}` goes to `laser-show.input.timecode-hub/on-artnet-tc! [fields now-ns]` (P2, `fields` the decoded map without `:op`), no event (P3a-9).
  - On data loss (Q-PR-3-g ★): `:trigger/retire` for the source, and every store key of that universe set to 0.0 in one call of `store/set-continuous-values!`.
  - Replies to ArtPoll, unicast to the poller.
  - Status events a few times a second, only on change.
  - P3c adds the send loop.
  - `submit!` and `open!`/`release!` have the same shape as `input.djlink`. All interop type-hinted.
- `laser-show.input.store` (existing, `input/store.clj:15-20`): NEW `set-continuous-values! [kvs]`, one `swap!` for many keys (data loss; and the per-packet path if P3a-4's measurement asks for it, overview §7.4).
- `laser-show.animation.modulator-evaluators` and `.modulators` (existing, `:149-166`, `:292`; `:285-305`):
  - NEW `:dmx` evaluator and registration, `:category :external`.
  - Params: `:protocol :universe :channel :fine-channel :min :max`. The value is `(coarse*256+fine)/65535` when there's a fine channel, else `coarse/255`.
- `laser-show.events.handlers.dmx` (NEW):
  - Pure handlers: `:dmx/set-enabled`, `:dmx/set-listen`, `:dmx/sync`, `:dmx/started`, `:dmx/stopped`, `:dmx/status`, `:dmx/cue-select` (P3b), `:dmx/add-personality`, `:dmx/remove-personality` (P3b), and P3c's fixture events.
  - Routed in `events/handlers.clj`.
- `laser-show.events.core` (existing, effect map `:939-980`): NEW `:dmx/start`, `:dmx/stop` and `:dmx/send-config` through a `dmx-request` like `djlink-request` (`:469-472`), with the docstring list (`:881-937`) updated.
- `laser-show.app` (existing, `:219-221`, `:240-242`, `:265-273`): `dmx-node/open!`, `{:event/type :dmx/sync}` and `dmx-node/release!`.
- `laser-show.events.handlers.menu` (existing, `:122`, `:228`): `:dmx/sync` after New and Open.
- `laser-show.state.domains` (existing):
  - `config` (`:270-310`) gets `:dmx` and `:dmx-personality` defaults.
  - `backend` (`:521-573`) gets `:dmx`.
  - `rig` (`:475-486`) gets `:dmx-fixtures` (P3c).
  - `trigger-runtime`'s doc (`:85`) names the new sources.
- `laser-show.state.history` (existing, `:63-65`): `:dmx` joins `prefs-config-keys`.
- `laser-show.state.persistent` (existing, `machine-config-keys`, `:445-446`): `:dmx` joins it, so the default show ships none of this machine's interface or universes (Q-PR-0-a ★).
- `laser-show.events.handlers.triggers` (existing, `vibe-event`, `events/handlers/triggers.clj:55-66`) passes the input event's `:source` on the `:vibe/press` and `:vibe/release` it makes (today it passes only `:role` and `:input-time`), and `laser-show.vibes.engine` (existing, `release`, `vibes/engine.clj:452`; the `:blackout` branch dark-means-dark adds) never counts a hold from `:sacn` or `:artnet` as the restore (Q-PR-7 ★). Both pure.
- `laser-show.input.status` (existing): NEW `dmx-path`.
- `laser-show.views.components.trigger-bank` (existing, `:35-44`, `:120-130`): labels `"sACN 1/37"` and `"Art-Net 0:0:1/37"`.
- `laser-show.views.components.dmx-settings` (NEW) and `views/tabs/settings.clj` (existing, `:54-66`, after OSC):
  - The switch, the interface, the universe list (protocol and number), each source's name, priority and last packet, and P3b's "Make personality cell".
  - Stable ids: `#dmx-enabled`, `#dmx-interface`, `#dmx-universe-add`, `#dmx-universe-list`, `#dmx-status`, `#dmx-personality-make`.
- `laser-show.subs` (existing): `dmx-status` and `dmx-config` (`fx/sub-val` on `dmx-path`).
- `.clj-kondo/config.edn` (existing, `:139-151`): `dmx` in the `core-code`, `pure-code` and `handler-free` patterns, and `input\.dmx-node` in `device-io`.
- `docs/DMX_PERSONALITY.md` (NEW, P3b): the frozen contract (§7.5).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :dmx]` `{:enabled? false :interface nil :listen []}`; `:listen` `[{:protocol :sacn :universe 1} {:protocol :artnet :port-address 1}]` | Show prefs (`persistent.clj:75`); `:dmx` in `prefs-config-keys` and `machine-config-keys` (Q-PR-0-a ★) | `events/handlers/dmx.clj` (`:dmx/set-enabled`, `:dmx/set-listen`) | Saved, dirty, not undoable (like `[:config :osc]`) |
| `[:config :dmx-personality]` `nil` or `{:layout :basic-v1 :protocol :sacn :universe 1 :address 1 :cell [col row]}` | Show content | `:dmx/add-personality`, `:dmx/remove-personality` | Saved, undoable |
| `[:config :input :trigger-map {:source :sacn :id [1 37]}]`, `[:config :input :macro-map [:sacn 1 37]]` | Existing show content (`domains.clj:291`) | Existing learn handlers (`events/handlers/input.clj:402-449`) | Saved, undoable (unchanged) |
| `[:rig :dmx-fixtures]` `{fixture-id {:name :protocol :universe :address :laser? false :channels [{:offset 0 :class :blanking :value 255} {:offset 1 :class :level :value 200}] :dark {0 0} :dark-confirmed? true}}` (P3c; P4 adds `:profile-id` and `:mode`) | Rig: already saved in `rig.edn` and the show zip's copy, undone and rig-owned through `[:rig]` (`rig_file.clj:24-28`, `persistent.clj:84`, `history.clj:181-188`); only the `rig` defstate (`domains.clj:475-486`) gains `:dmx-fixtures {}` | P3c's fixture handlers in `events/handlers/dmx.clj` | Saved (rig autosave), undoable, never marks the show unsaved |
| `[:backend :dmx]` `{:state :offline :session nil :error nil :requests {} :sources {} :universes {}}` | Session (`domains.clj:521`) | `:dmx/started`, `:dmx/stopped`, `:dmx/status` (from the node, a few times a second, on change) | Never saved or undone |
| Input store `[:sacn u ch]`, `[:artnet pa ch]` (0..1) | Runtime atom (`input/store.clj:12`) | The mapper, on the node's thread | Never |
| Node registry: channels, merge state, last bytes, pressed set, subscribers (P3c) | Runtime atom in `input.dmx-node` | The node's threads | Never |

A bad saved value is dropped on read: a universe outside its range, an address outside 1..512, or a non-integer, the way `saved-osc` filters (`events/handlers/input.clj:251-256`). The NEW saved numbers join `open-sweep-test`'s fixture (`test/laser_show/services/open_sweep_test.clj:160`).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:dmx/sync` | NEW | `app.clj:240-242`; `events/handlers/menu.clj:122`, `:228` | Handler → `:dmx/start` when `[:config :dmx :enabled?]` |
| `:dmx/set-enabled`, `:dmx/set-listen` | NEW | `views/components/dmx_settings.clj` | Handler → `:dmx/start` or `:dmx/stop` with a `:request-id`; `:trigger/retire` for a dropped or moved universe |
| `:dmx/start`, `:dmx/stop` (effects) | NEW | `events/core.clj` effect map | Effect: `dmx-node/submit!` |
| `:dmx/started`, `:dmx/stopped` | NEW | the node's worker | Handler: latest request only |
| `:dmx/status` | NEW | the node, on change, ≤ 4 Hz | Handler: writes `[:backend :dmx]`; `:trigger/retire {:source s}` when a universe enters data loss |
| `:trigger/input` | exists (`input_mapper.clj:83`) | the mapper, for the node's edges | unchanged |
| `:trigger/retire` | exists (`triggers.clj:247`) | the handlers above | unchanged |
| `:dmx/cue-select` (P3b) | NEW | the node, when `personality/cue-select` changes | Handler → `{:dispatch {:event/type :grid/trigger-cell :col :row}}` (`grid.clj:148`) |
| `:dmx/add-personality`, `:dmx/remove-personality` (P3b) | NEW | `#dmx-personality-make` | Handler (undoable): template cell and bindings |
| Art-Net `OpTimeCode` (P3a-9) | — | the node | Calls `laser-show.input.timecode-hub/on-artnet-tc! [fields now-ns]` (P2) directly, no event |

A desk's channel values never enter app state. Only edges, cue selects and status reach the event agent.

## 7. Data examples and invariants

### 7.1 Wire formats (pinned by golden byte tests)

- **Art-Net 4 ArtDmx** (Art-Net 4 rev 1.4dp, ArtDmx packet definition). Port 6454 (0x1936), "Art-Net uses only one port of 0x1936".

  | Offset | Field | Example: Net 0, Sub-Net 0, Universe 1 |
  |---|---|---|
  | 0–7 | `"Art-Net\0"` | |
  | 8–9 | OpCode `0x5000`, low byte first | `00 50` |
  | 10–11 | ProtVer 14 | `00 0E` |
  | 12 | Sequence, 1–255; 0 turns sequencing off | |
  | 13 | Physical | |
  | 14 | SubUni, the low byte of the Port-Address | `01` |
  | 15 | Net, bits 14–8 | `00` |
  | 16–17 | Length, high byte first, even, 2–512 | |
  | 18.. | data | |

  A full universe is 530 bytes. The Port-Address is 15 bits, Net:Sub-Net:Universe, "valid range is 1 – 32,767. The value of zero is deprecated" (rev DP).
- **Other Art-Net opcodes:**
  - OpPoll `0x2000`: accept from 14 bytes.
  - OpPollReply `0x2100`: accept from 207 bytes; sent unicast (rev DE).
  - OpSync `0x5200`, OpNzs `0x5100` (ignored), OpTrigger `0x9900`.
  - OpTimeCode `0x9700`: 13 StreamId, 14 Frames, 15 Seconds, 16 Minutes, 17 Hours, 18 Type (0 Film 24, 1 EBU 25, 2 DF 29.97, 3 SMPTE 30).
- **sACN data packet** (ANSI E1.31-2018 Table 4-1, §5–7; P3a-1 checks the 2025 edition's changes before the golden is committed):

  | Offset | Field |
  |---|---|
  | 0–1 | Preamble `0x0010` |
  | 4–15 | `"ASC-E1.17\0\0\0"` |
  | 18–21 | Root vector `0x00000004` |
  | 22–37 | CID |
  | 40–43 | Framing vector `0x00000002` |
  | 44–107 | Source Name |
  | 108 | Priority, 0–200 (100 when the source has no variable priority) |
  | 109–110 | Sync address |
  | 111 | Sequence |
  | 112 | Options: bit 7 Preview, bit 6 Stream_Terminated, bit 5 Force_Sync |
  | 113–114 | Universe, 1–63999 |
  | 117 | DMP vector `0x02` |
  | 125 | Start code (0x00 only) |
  | 126–637 | slots |

  Port 5568. Multicast `239.255.<u hi>.<u lo>` (§9.3.1). Discovery universe 64214, every 10 s. Data loss timeout 2.5 s (Appendix A).

### 7.2 Input → output

| Input | Output |
|---|---|
| `multicast-group 1` / `63999` / `64214` | `239.255.0.1` / `239.255.249.255` / `239.255.250.214` |
| sACN universe 1, priority 100, ch 37 goes from 0 to 255 | `(control-change :sacn 1 37 1.0)`, then store `[:sacn 1 37] 1.0`, and `(trigger :sacn [1 37] :pressed)` |
| Art-Net Net 0 Sub 0 Uni 1, ch 5 = 128 | `(control-change :artnet 1 5 0.50196…)`, store `[:artnet 1 5]` |
| ch 37 sequence `0 130 90 200 90 40 0` | presses at 130; nothing at 90, 200, 90; release at 40; nothing at 0 |
| `in-sequence? 10 10` / `10 250` (−16) / `10 200` (−66) | false / false / true (E1.31 §6.7.2: discard when −20 < B−A ≤ 0) |
| Options bit 7 set (Preview) | ignored: no store write, no edge |
| Bit 6 set (Stream_Terminated) | data loss for that source and universe at once; slots ignored |
| sACN sources A (prio 100, ch1 = 200) and B (prio 150, ch1 = 10) | ch1 = 10: B is definitive (§6.2.3) |
| A and B both at prio 100, ch1 = 200 and 10 | ch1 = 200 (HTP at equal priority, our choice; §6.2.3.2 leaves it open) |
| Art-Net from three IPs | merges the first two (HTP); the third is ignored; a source gone ≥ 10 s leaves the merge (Art-Net 4 Data Merging) |
| Last packet from the only source of a universe 2.5 s ago | `:dmx/status` with the universe `:lost`, then `:trigger/retire {:source :sacn}`; every `[:sacn 1 ch]` store value set to 0.0 in one swap (Q-PR-3-g ★) |
| OpTimeCode, StreamId 0, 01:02:03:10, Type 1 | `(timecode-hub/on-artnet-tc! {:stream-id 0 :frames 10 :seconds 3 :minutes 2 :hours 1 :type 1} now-ns)` |
| `:dmx` modulator `{:channel 5 :fine-channel 6}`, bytes 5 = 0x80, 6 = 0x00 | `32768/65535` of the way from `:min` to `:max` |
| `basic-v1` at address 1, 8 × 4 grid, ch 4 goes 0 → 11 → 11 → 0 → 40 | `:dmx/cue-select` for `[2 1]` once; nothing at the repeat; nothing at 0; nothing at 40 (past the 32 cells) |

### 7.3 Invariants (each a test)

1. **Only edges, cue selects and status queue events.** A channel value goes router → mapper → store, on the node's thread. `events/dispatch!` is never called per packet.
2. **Keys are 1-based.** Channels 1..512 in store keys, trigger keys, labels and saved maps. Byte arrays are 0-based, inside `dmx/` only.
3. **Presses pair up.** Per channel: no release without a press, and no second press before a release. Every press is released by an edge, by data loss or by stop (seeded walk, §8).
4. **Validated reads.** Every read number is a byte (0–255), a universe in range or a sequence number. Decode rejects short packets, a wrong ID, a ProtVer below 14 and a non-zero start code.
5. **The node never writes app state** except through its result and status events.
6. **BLACKOUT and the safety stage are untouched.** Every DMX input acts through the paths MIDI uses: effect params, which scale an Intensity at most to 1.0 (`animation/effects/intensity.clj:19`), and cue triggers, under the rule every source follows (Q-PR-7 ★). DMX can turn BLACKOUT on, never off. The frame still ends in `guard-safety` (`multi_engine.clj:119-128`) and `sanitize-frame` (`streaming_engine.clj:371`). No file on the AGENTS safety list changes in P3a or P3b.
7. **P3c fails dark.** The send loop sends each fixture's confirmed `:dark` values (Q-PR-0-b ★) when:
   - the snapshot is `stale?`;
   - `[:vibe-runtime :blackout?]` is on;
   - `[:backend :streaming :running?]` is false;
   - the loop throws;
   - or at stop, before E1.31's three Stream_Terminated packets (§6.2.6).
   A fixture whose `:dark-confirmed?` is false is sent its `:dark` values only.
   Art-Net nodes hold the last frame if we vanish (Art-Net 4 Data Merging), so a dark frame is sent before close.

### 7.4 Send side (P3c)

- **Art-Net:**
  - ArtPoll to the directed broadcast address of the bound interface every 2.5–3 s, never 255.255.255.255 ("Limited Broadcast … should not").
  - ArtDmx unicast only to nodes whose ArtPollReply lists the universe in SwOut; nothing when a universe has none ("the controller shall not send ArtDmx").
  - At most 44 Hz per universe; a keep-alive every 800–1000 ms (rev BK).
- **sACN:**
  - Multicast per universe, sending only on change, plus 3 packets of unchanged data and then a keep-alive (§6.6.2).
  - Universe Discovery every 10 s.
  - On stop: 3 Stream_Terminated packets.

### 7.5 Personality contract `basic-v1` (P3b; doc `docs/DMX_PERSONALITY.md`)

| Ch | Function | Drives |
|---|---|---|
| 1 | Enable: 0–127 dark, 128–255 on | Intensity × 0 or × 1 |
| 2 | Master | Intensity amount 0..1 |
| 3 | Cue page: reserved, read as 0, because the grid has no pages today | nothing in v1 |
| 4 | Cue slot: 0 none, n = 1..cols×rows the cell `[(n−1) mod cols, (n−1) div cols]` (row-major, as P5's Q-PR-5-e numbers it); a value past the grid does nothing | `:dmx/cue-select` on change |
| 5 / 6 | X coarse / fine | Translate x −1..1 |
| 7 / 8 | Y coarse / fine | Translate y −1..1 |
| 9 | Size | Scale 0..1.5 |
| 10 / 11 | Rotation coarse / fine | Rotation 0..360° |
| 12 | Hue | Hue shift −180..180° |

- **Effects driven:** Intensity, Translate, Scale, Rotation and Hue shift (`animation/effects/intensity.clj:19`; `animation/effects/shape.clj:24`, `:145`, `:183`; `animation/effects/color.clj:30`).
- **`extended-v1`:** adds zone-map select and the vibe keys as presses. Its layout goes in the doc at P3b-1.
- **Frozen contract:**
  - The doc above.
  - `personality-test/basic-v1-layout-pin-test`, committed first.
  - Any layout change is a new mode name (`basic-v2`); a mode is never edited.

## 8. Steps, checks and exit criteria

Each step is one commit; its check is the named tests, run with `clj -M:<platform>:test -n <ns>`, plus kondo on the touched files. A lane never runs the full suites, sweeps or `^:timing` tests (AGENTS § Parallel agents).

### P3a · Receive (lanes `protocols/p3a-codecs`, `protocols/p3a-node`, `protocols/p3a-ui`, §10)

| Step | What | Check |
|---|---|---|
| P3a-0 | Pin, green on today's code: a `:sacn` control change writes `[:sacn 1 37]`; a `:sacn` trigger looks up `{:source :sacn :id [1 37]}`; a fader learn takes it | NEW `laser-show.events.handlers.input-mapper-test/generic-source-store-key-test`, `laser-show.input.learn-test/generic-source-fader-learn-test`, `laser-show.events.handlers.triggers-test/generic-source-trigger-key-test` |
| P3a-1 | kondo groups and AGENTS rows (Q-PR-3-a); `dmx.artnet` and `dmx.sacn` decode and encode with goldens. First check E1.31-2025 against §7.1 | NEW `laser-show.dmx.artnet-test/art-dmx-golden-test`, `art-poll-decode-test`, `art-timecode-decode-test`, `rejects-short-and-foreign-test`; `laser-show.dmx.sacn-test/data-packet-golden-test`, `multicast-group-test`, `sequence-window-test`, `options-bits-test` |
| P3a-2 | `dmx.merge` | NEW `laser-show.dmx.merge-test/sacn-highest-priority-wins-test`, `equal-priority-htp-test`, `artnet-two-sources-third-ignored-test`, `artnet-failed-source-held-10s-test`, `data-loss-after-2500ms-test`, `stream-terminated-is-loss-test` |
| P3a-3 | `dmx.edges`, and the seeded walk | NEW `laser-show.dmx.edges-test/hysteresis-test`, `changed-channels-only-test`; `laser-show.dmx.edges-fuzz-test/presses-pair-up-test` (`DMX_FUZZ_SEED`, `DMX_FUZZ_SEEDS`, shrunk with `test-support.walk/shrink`) |
| P3a-4 | `input.dmx-node` receive: worker on `input.owner`, sockets, multicast joins, merge → edges → `router/dispatch!`, status ≤ 4 Hz, data loss → retire and zero (Q-PR-3-g); `store/set-continuous-values!`. Measure the per-channel store write at a full-universe crossfade (512 channels, 44 Hz) with the allocation scorecard; batch the packet path only if it shows (overview §7.4) | NEW `laser-show.input.dmx-node-test/unicast-sacn-reaches-store-test` (127.0.0.1 unicast: CI loopback multicast is unreliable), `artnet-reaches-store-test`, `release-closes-each-socket-once-test`, `port-in-use-reports-error-test`, `loss-retires-presses-test`, `loss-zeroes-the-universe-test`; NEW seeded walk `laser-show.input.dmx-node-walk-test/start-stop-fault-walk-test` (open, start, stop, port in use, socket closed under the loop, release; `DMX_NODE_FUZZ_SEED`, `DMX_NODE_FUZZ_SEEDS`; every socket closed once, no thread left); `laser-show.input.store-test/set-continuous-values-is-one-swap-test` |
| P3a-5 | `events/handlers/dmx.clj`, effects, `app.clj` and `menu.clj` hooks, state defaults, `prefs-config-keys`, open-sweep fixture | NEW `laser-show.events.dmx-handlers-test/only-latest-start-result-applies-test`, `sync-starts-when-enabled-test`, `set-listen-retires-dropped-universe-test`, `bad-saved-values-dropped-test`; `laser-show.state.history-test` (`:dmx` is prefs); `laser-show.services.open-sweep-test`; `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test` with a `:sacn` source added; NEW `laser-show.vibes.engine-test/dmx-blackout-press-never-restores-test` (Q-PR-7 ★: an `:sacn` press held 2 s turns BLACKOUT on and its release doesn't bring the light back; a key's 1 s hold still does) |
| P3a-6 | ArtPoll → ArtPollReply, unicast, SwOut listing the listened Port-Addresses; OEM placeholder (Q-PR-3-e) | NEW `laser-show.dmx.artnet-test/poll-reply-golden-test` (≥ 207 bytes), `laser-show.input.dmx-node-test/artpoll-gets-a-unicast-reply-test` |
| P3a-7 | `:dmx` modulator; labels | NEW `laser-show.animation.modulation-test/dmx-modulator-8-and-16-bit-test`; `laser-show.animation.registry-property-test` (`:159` gains `:dmx`); `laser-show.views.components.trigger-bank-test/binding-label-test`, `fader-label-test` (new cases); contact sheet before and after, of one cell with a `:dmx` Translate (`targeted-ui-testing` skill) |
| P3a-8 | DMX Settings section | NEW `laser-show.ui-test.dmx-settings-test/enable-and-add-universe-test`, `status-shows-source-test`, `learn-a-dmx-fader-test` (headless, the node fed by a loopback sender); `laser-show.ui-test.app-lifecycle-test/stop-writes-nothing-and-closes-each-device-once-test` extended to the node |
| P3a-9 | `OpTimeCode` → `timecode-hub/on-artnet-tc!` (only after `p2-smpte` merges; turns on Settings' Art-Net timecode choice, P2 S7) | NEW `laser-show.input.dmx-node-test/art-timecode-reaches-hub-test` |

**P3a exit:**
- Every test above is green, along with kondo (`--fail-level warning`) and `clj -M:<platform>:reflection`, with the baseline not raised.
- The integrator runs `DMX_FUZZ_SEEDS=200` on the merged tree.
- H-DMX-1 and H-DMX-2 are added to `plans/2026-11-25-manual-checks.md`.
- Build-time steps for the integrator (files no lane edits): AGENTS.md's directory table gains a `dmx/` row, and its type-hint list gains `dmx/`.

### P3b · Personality (branch `protocols/p3b-personality`, after P3a)

| Step | What | Check |
|---|---|---|
| P3b-1 | `docs/DMX_PERSONALITY.md` and the layout pin, committed alone | NEW `laser-show.dmx.personality-test/basic-v1-layout-pin-test`, `extended-v1-layout-pin-test`; `laser-show.docs-test` |
| P3b-2 | `template-cell` and `bindings`; `:dmx/add-personality` and `:dmx/remove-personality` (undoable) | NEW `laser-show.dmx.personality-test/template-cell-intensity-at-most-one-test`, `laser-show.events.dmx-handlers-test/add-personality-is-undoable-test` |
| P3b-3 | `cue-select` and `:dmx/cue-select`; the BLACKOUT rule of Q-PR-7 | NEW `laser-show.dmx.personality-test/cue-select-on-change-only-test`, `laser-show.events.dmx-handlers-test/cue-select-during-blackout-test` (asserts Q-PR-7's answer: a DMX cue select during BLACKOUT does what a grid click does), `cue-select-under-show-lock-goes-through-test` |
| P3b-4 | "Make personality cell" button | NEW `laser-show.ui-test.dmx-settings-test/make-personality-cell-test`; contact sheet of the cell at ch 2 = 0, 128, 255 |

**P3b exit:**
- The tests above are green.
- H-DMX-3 (a grandMA3 or onPC desk patches `basic-v1` and runs a cue list) is added to the manual checks.

### P3c · Send (branch `protocols/p3c-dmx-out`; Blocked on Q-PR-0-b; ask-first)

| Step | What | Check |
|---|---|---|
| P3c-0 | The fail-dark tests first, red until P3c-3 makes them pass ("dark" is each fixture's `:dark` map) | NEW `laser-show.input.dmx-node-test/stale-snapshot-sends-dark-test`, `blackout-sends-dark-test`, `streaming-off-sends-dark-test`, `send-loop-throw-sends-dark-test`, `stop-sends-dark-then-terminated-test` |
| P3c-1 | `dmx.fixtures`; `[:rig :dmx-fixtures]` with `:dark` and `:dark-confirmed?`; a laser fixture limited to its blanking channels (Q-PR-0-b ★) | NEW `laser-show.dmx.fixtures-test/dark-state-not-zero-test` (a shutter whose closed value is 32 sends 32), `unconfirmed-sends-only-dark-test`, `laser-fixture-blanking-only-test`; `laser-show.state.rig-file-test`; `laser-show.state.persistent-test`; `laser-show.events.show-lock-test/blocked-events-name-real-events-test` (the fixture edits join `blocked-events`, `events/show_lock.clj:34-69`) |
| P3c-2 | ArtPoll loop and subscriber table; unicast-only ArtDmx | NEW `laser-show.input.dmx-node-test/no-subscriber-no-artdmx-test`, `artdmx-unicast-to-subscriber-test`, `poll-every-2500-to-3000ms-test` |
| P3c-3 | Send loop on `frame-signal` and `park-until`: ≤ 44 Hz, keep-alive, sACN discovery every 10 s, CID (Q-PR-0-a ★) | NEW `laser-show.dmx.sacn-test/discovery-golden-test`, `laser-show.input.dmx-node-test/keep-alive-800-to-1000ms-test` (`^:timing`, run by the integrator alone) |
| P3c-4 | Fixture table UI with raw channels (P4 adds GDTF on top) | NEW `laser-show.ui-test.dmx-settings-test/patch-raw-fixture-test` |

**P3c exit:**
- The tests above are green.
- The commit carries a `Safety-reviewed:` trailer with the owner's answer to Q-PR-0-b.
- H-DMX-4 (a real node: dark on BLACKOUT, on quit, and on a killed process within its hold time) is in the manual checks.

### Hardware checks (for `plans/2026-11-25-manual-checks.md`, ids given when added)

- **H-DMX-1:** a desk sends sACN at priority 100, then 150 from a second desk; Settings shows both, and the 150 one wins.
- **H-DMX-2:** a desk sends Art-Net 4; the app appears in its node list (ArtPollReply) and the faders follow.
- **H-DMX-3:** the personality patched on a real desk.
- **H-DMX-4:** a real Art-Net/DMX node driving a dimmer, showing fail-dark and what the node holds after a process kill.

## 9. Out of scope / alternatives considered

- **Replace or refactor:** refactor in place. The input path is extended by data only: new sources, one modulator, two labels. Everything DMX is new code behind a new owner. Nothing is replaced.
- **Not in P3:**
  - USB-DMX (Q-PR-1 ★).
  - RDM, and every Art-Net op beyond Poll, PollReply, Dmx, Sync, TimeCode and Trigger (ArtAddress, ArtIpProg, ArtTod*, firmware).
  - sACN universe synchronization (E1.31 §11), received or sent.
  - Per-address priority (start code 0xDD, not in E1.31).
  - DMX over IDN (service type 0x05, `idn/hello.clj:262`).
  - A scan-rate channel in the personality, which would put a safety limit's input on a desk (AGENTS § Safety Stage).
- **Alternatives considered:**
  - **One `:dmx` source with `{:universe :channel}` keys:** rejected, because it changes `lookup-key`, `learn-lookup-key` and the saved trigger-map shape for nothing. Two sources (`:sacn`, `:artnet`) need no change, and their numbering differs anyway (Port-Address 1–32767 against universe 1–63999).
  - **A per-target transform hook read from a `dmx/!universes` atom on the show clock:** rejected in favour of the store and the `:dmx` modulator, which the clock already reads (`show_clock.clj:241`).
  - **A Java Art-Net or sACN library:** rejected. The codecs are small, golden-tested and type-hinted, and a library adds a dependency and its licence for little.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| p3a-codecs | `protocols/p3a-codecs` | `dmx/artnet.clj`, `dmx/sacn.clj`, `dmx/merge.clj`, `dmx/edges.clj`, their tests, kondo groups | `dmx.*-test` | — |
| p3a-node | `protocols/p3a-node` | `input/dmx_node.clj`, `input/store.clj` (batch writer), `events/handlers/dmx.clj`, effects, `app.clj`, `menu.clj`, domains, history, persistent (`machine-config-keys`), `input/status.clj`, `events/handlers/triggers.clj` (`vibe-event`'s source) and `vibes/engine.clj` (the BLACKOUT source rule) | `dmx-node-test`, `store-test`, `dmx-handlers-test`, `vibes.engine-test` | p3a-codecs, tech-debt/08 A, tech-debt/03 P2, dark-means-dark; step P3a-9 after `p2-smpte` |
| p3a-ui | `protocols/p3a-ui` | `:dmx` modulator, labels, `dmx_settings.clj`, subs | `modulation-test`, `trigger-bank-test`, `dmx-settings-test` | p3a-node |
| p3b | `protocols/p3b-personality` | `dmx/personality.clj`, `docs/DMX_PERSONALITY.md` | `personality-test` | p3a-ui |
| p3c | `protocols/p3c-dmx-out` | `dmx/fixtures.clj`, the node's send loop, `[:rig :dmx-fixtures]`, `events/show_lock.clj` (fixture edits) | `fixtures-test`, `dmx-node-test`, `show-lock-test` | p3a-node and Q-PR-0-b |
