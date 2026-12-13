# Audit: 03-phase-p3-dmx-artnet-sacn.md

**Status:** Review (2026-12-09)   **Last verified against:** e8e8c886 (branch `protocols/plan` 87fa771b)
**Auditor:** reviewer subagent. Only the plan file and this report changed. Nothing run but grep, reads, web, `plans_check.clj`.

## Findings (most severe first)

### B-1 · blocker · Outgoing DMX to laser fixtures goes around the safety stage (*Read*, *Web*)
- **Where:** plan §Start here line 9 ("control DMX-capable laser projectors, shutters, beam-table mirrors"), §4 `dmx.fixture_output` (line 43).
- **What's wrong:** a DMX-controlled laser draws its own patterns. Nothing it draws goes through `guard-safety` (`backend/multi_engine.clj:119-128`) or `frame-rules/sanitize-frame` (`backend/streaming_engine.clj:371`), so the safety zone can't limit where its beam goes. AGENTS.md § Safety Stage puts "anything that lets light reach somewhere new" under the owner's yes. The plan files Direction B as ordinary work and doesn't flag it.
- **Why it matters:** the app would aim light at places its safety zones block. A crash leaves the last levels on the wire: Art-Net nodes keep re-sending the last frame ("if both merge sources fail the output holds the last merge result", Art-Net 4 rev 1.4dp, Data Merging).
- **Fix:** new decision Q-PR-3-d. ★ P3c sends to non-laser fixtures, plus a "dark when off" channel class that only closes. DMX laser heads are refused until a safety design is approved. P3c is marked ask-first and needs a `Safety-reviewed:` trailer. The hold-last-look risk and a manual check go in the plan.

### B-2 · blocker · Art-Net send breaks Art-Net 4: broadcast is the default (*Web*)
- **Where:** §5 `[:config :dmx :artnet] {… :broadcast? true …}` (line 53).
- **What's wrong:** Art-Net 4 rev 1.4dp, Unicast Subscription, says "ArtDmx packets must be unicast to subscribers… If there are no subscribers to a universe, the controller shall not send ArtDmx." Controllers must also "broadcast an ArtPoll every 2.5 to 3 seconds" (ArtPoll). The plan has no ArtPoll loop and no subscriber table. Source: https://art-net.org.uk/downloads/art-net.pdf
- **Fix:** P3c sends ArtPoll to the directed broadcast address every 2.5–3 s, keeps the subscribers from each ArtPollReply's SwOut, and unicasts ArtDmx to them only. No limited broadcast (255.255.255.255).

### B-3 · blocker · No steps, no checks, no exit criteria, no decisions (*Read*)
- The plan breaks most of `.agents/rules/planning-guide.md`:
  - It has no committable steps, each with its test.
  - It has no phase exit criteria and no owner decisions of its own.
  - It doesn't open with the tier-2 question, although it touches saved files (`[:config]`, the rig), wire formats and outside contracts (a console's fixture profile of the personality).
  - It has no pin-first step and no hardware checks.
- **Fix:** rewritten into sub-phases P3a, P3b and P3c, with steps, checks and exit criteria. It now has decisions Q-PR-3-a…i and a frozen contract for the personality.

### S-1 · should-fix · The personality is an outside contract with no version and no pin (*Read*)
- Once a console patches the app's 12-ch or 24-ch mode, changing the layout breaks every console show file built on it. P4 even exports it as `.gdtf`.
- **Fix:** the contract doc `docs/DMX_PERSONALITY.md` (NEW), a byte-layout pin test, and a mode name carrying a version (`basic-v1`).

### S-2 · should-fix · "BLACKOUT (events/safety_guard.clj)" is the wrong file, and the BLACKOUT premise is wrong (*Read*)
- **Wrong file:** `events/safety_guard.clj:1-19` is about safety-zone edits that ask first. BLACKOUT is the vibe role:
  - `vibes/engine.clj:396-413` sets `[:vibe-runtime :blackout?]` (`state/domains.clj:122`) and stops the transport.
  - The engines see it through `me/engine-inputs` (`backend/multi_engine.clj:76`), but only to keep the test pattern dark (`:159`).
  - A show frame goes out whenever `:playing?` (`:162`).
- **Wrong premise:** `:grid/trigger-cell` (`events/handlers/grid.clj:52-69`) never checks `:blackout?`, and `cue-timing/activate-cue` sets `:playing? true` (`animation/cue_timing.clj:337`). So today a cue trigger from MIDI, a key or a click during BLACKOUT lights the lasers again. A DMX cue select would too. Q-PR-7 says incoming DMX "never bypasses" BLACKOUT, and that isn't true of any source today.
- **Fix:** new decision Q-PR-3-c (★ DMX follows the same rule as every other source). The owner gets a cross-file note.

### S-3 · should-fix · The trigger and store plumbing needs no change; the plan changes it anyway (*Read*)
- **The store:** `store-keys` (`events/handlers/input_mapper.clj:38-49`) already writes `[source channel control]` for any source other than MIDI and OSC (`:44`).
- **The trigger map:** `bindings/lookup-key` (`triggers/bindings.clj:10-23`) keys a trigger as `{:source :id}`.
- So a DMX CC or trigger needs no change to `bindings.clj` or the mapper. The plan's `{:source :dmx :universe :channel}` key would change `lookup-key`, `learn-lookup-key` (`events/handlers/input.clj:355-362`) and the saved trigger-map shape for nothing.
- **Fix:** the sources are `:sacn` and `:artnet`, with store key `[:sacn u ch]` and trigger key `{:source :sacn :id [u ch]}`. A pin test, green on today's code, comes first.

### S-4 · should-fix · The per-target transform hook is new render code; a DMX modulator does the same with existing pieces (*Read*)
- **Where:** §4 `apply-personality … read at 60 Hz on show_clock/tick!` (line 42), §3 `show_clock.clj:240-265` and `dmx/!universes`.
- **What's wrong:** the show clock already reads the whole input store once a tick (`services/show_clock.clj:241`). Modulators read it from `input-values`: `eval-midi` and `eval-osc` at `animation/modulator_evaluators.clj:149-166`, registered at `animation/modulators.clj:285-305`.
- **Fix:** a NEW `:dmx` modulator in `:external`, with an optional fine channel. The personality is a template effect cell, like `faders/master-cell` (`vibes/faders.clj:67-73`). The show clock doesn't change and there's no `dmx/!universes` read. Effect cells are global (`services/frame_service.clj:60-78`), so per-zone personality targets are a decision (Q-PR-3-h).

### S-5 · should-fix · State placement contradicts the undo policy (*Read*)
- **Undo:** `[:config :dmx :in-personalities]` is "undoable" while `[:config :dmx :artnet]` is "not undoable". But undo works per top-level `[:config k]` through `prefs-config-keys` (`state/history.clj:63-65`), so both keys under `:dmx` can't differ.
- **File:** "Document (content.edn)" is wrong. `[:config]` is saved in project-metadata.edn (`state/persistent.clj:75`).
- **Patch path:** `[:dmx :patch]` is a new root that is in none of `persistent-state-mapping` (`:74-92`), `rig-file/rig-paths` (`state/rig_file.clj:24-28`) or `history/document-roots` (`state/history.clj:72-73`).
- **Fix:** `[:config :dmx]` is prefs (add `:dmx` to `prefs-config-keys`). `[:config :dmx-personality]` is undoable content. The fixtures go at `[:rig :dmx-fixtures]`, which is already saved, undone and rig-owned through `[:rig]` with `:merge-defaults?`.

### S-6 · should-fix · The sACN CID has no home; a show-saved one is wrong (*Web*)
- E1.31-2018 §5.6 says "Each piece of equipment should maintain the same CID for its entire lifetime". `[:config :dmx :sacn :cid nil]` is saved per show, so two machines running one show would share a CID.
- **Fix:** Q-PR-3-f. ★ A name-based UUID (`UUID/nameUUIDFromBytes`) of the bound interface's MAC, so no saved field.

### S-7 · should-fix · Missing receive behaviour (*Web*)
- The plan names no data-loss timeout. E1.31 sets `E131_NETWORK_DATA_LOSS_TIMEOUT` at 2.5 s (Appendix A), and bit 6 (Stream_Terminated) "shall enter network data loss" (§6.2.6, §6.7.1).
- It has no sequence-window rule. E1.31 §6.7.2: discard when `B - A` (signed 8-bit) is ≤ 0 and > -20.
- It doesn't ignore Preview_Data (bit 7).
- It has no Art-Net 2-source limit, no 10 s hold of a failed source, no third-source drop (Art-Net 4 Data Merging) and no `:trigger/retire` on loss or stop (`events/handlers/triggers.clj:224-247`).
- E1.31 says nothing on how to merge sources at the same priority (§6.2.3.1-2). That's left to the implementation, and the plan's "HTP/LTP merge" is unspecified.
- **Fix:** added to §7, with tests. Q-PR-3-g covers what loss does to faders.

### S-8 · should-fix · Universe discovery, ArtPollReply and the OEM code are missing (*Web*)
- **Discovery:** sACN sources "shall" send Universe Discovery on universe 64214 every 10 s (E1.31 §4.3, Appendix A). The plan has none.
- **Receiving Art-Net 4:** the app must answer ArtPoll by unicast (rev DE: "ArtPollReply unicast is now mandated"). A console only sends to nodes listing the universe in SwOut (B-2). The reply must be at least 207 bytes, and the 2.5–3 s ArtPoll rhythm applies.
- **OEM code:** Artistic Licence "require that any manufacturer who implements this protocol apply for an OemCode". They also require the credit "Art-Net™ Designed by and Copyright Artistic Licence".
- **Fix:** steps in P3a and P3c, and Q-PR-3-e (the OEM code is the owner's action).

### S-9 · should-fix · The node's namespaces fit none of kondo's groups (*Read*)
- A new `src/laser_show/dmx/` folder is in no `:ns-groups` (`.clj-kondo/config.edn:139-151`). It wouldn't be core-code (no ui-layer ban), pure-code or device-io. A socket-owning `dmx.service` inside a "pure" dir would break the AGENTS dependency rule.
- **Fix:** Q-PR-3-a. ★ `dmx/` is pure: codecs, merge, edges, personality, fixture frames. It joins the `core-code`, `pure-code` and `handler-free` patterns, the AGENTS table and the type-hint dirs. The socket owner is `laser-show.input.dmx-node`, added to `device-io` and built on tech-debt/08's `input.owner`.

### S-10 · should-fix · A USB-DMX "bridge add-on" can't exist under api-version 1 (*Read*)
- `output/api.clj` and `docs/OUTPUT_DRIVERS.md` §1–2 are a point-frame contract. A DMX add-on kind is a new outside API (tier 2, rule 3), against Q-PR-1 ★.
- **Fix:** cut from P3 (§9). An Art-Net or sACN node does the job.

### S-11 · should-fix · Unbound DMX presses would flood the event agent (*Read*)
- Every press goes to `:trigger/input`, bound or not (`events/handlers/input_mapper.clj:80-87`). That's 05 #14, which tech-debt/03 P2 fixes with `press-matters?`. A console cue changing 100 channels at once would queue 100 events.
- **Fix:** Depends on 2026-12-04-tech-debt/03-input-mapper P2. The node keeps a press for every channel, but sends only hysteresis edges (Q-PR-3-b).

### S-12 · should-fix · P2 and P3 both claim Art-Net timecode (*Read*)
- P3 calls `timecode-hub/on-artnet-tc!`, which P2 doesn't name. P2 names only a `timecode-hub/!artnet-state` (`02-phase-p2-smpte-timecode.md` §5). Only one socket can own UDP 6454 (Art-Net 4: "Art-Net uses only one port of 0x1936").
- **Fix:** P3's node is the only 6454 owner. It decodes `OpTimeCode` (0x9700) and calls a P2 writer fn. That's P3a's last step, so P3a doesn't wait for P2. Cross-file below.

### S-13 · should-fix · Wrong or stale line references (*Read*)
- The sanitize call is at `backend/streaming_engine.clj:371`, not `:418-422`.
- `idn/hello.clj:373-407` is `filter-laser-services` at `:373-388` (the DMX512 constant is at `:262`, right).
- The effect map is `events/core.clj:939-980`, not `:950`/`:955`.
- `docs/OUTPUT_DRIVERS.md:140-150` is C-1…C-12, not a point-stream description.
- `output/driver.clj:28-110` is the transports and fields tables.
- All fixed or dropped.

### S-14 · should-fix · Scan rate on a DMX channel is a safety limit (*Read*)
- The personality's "Scan Rate Scale": AGENTS § Safety Stage lists "the scan-rate bounds" as needing the owner's yes.
- **Fix:** cut from personality v1 (§9).

### N-1 · nit · Universe ranges are mixed up (*Web*)
- Line 19: "universe 0..63999 / net:subnet:universe".
- Art-Net Port-Address is 15-bit, "valid range is 1 – 32,767. The value of zero is deprecated" (rev DP). sACN universes are 1–63999, and 64214 is discovery.
- Fixed in §7.

### N-2 · nit · The E1.31 revision (*Web*)
- E1.31-2018 is marked SUPERSEDED. A 2025 edition exists (dmxdesktop.com cites "ANSI E1.31-2025").
- The plan cites 2018 sections, which were read, and step P3a-1 checks the 2025 changes before pinning.

### N-3 · nit · The Art-Net keep-alive (*Web*)
- Art-Net rev BK: "Recommended ArtDmx keep alive time changed to 800mS to 1000mS for sACN compatibility". E1.31 §6.6.2: three packets of unchanged data, then keep-alive.
- The rate cap is 44 Hz for DMX512 gateways (ArtPollReply RefreshRate).
- Added.

## What I changed in the plan
- Rewrote it in the planning-guide template: the tier-2 opening question, Start here, §1 to §10 with file:line, and decisions Q-PR-3-a…i with ★ (the shared Q-PR-1/3/7 referenced, ids kept).
- Split it into P3a (receive), P3b (personality), P3c (send, ask-first), with numbered steps, the check for each, exit criteria, and hardware checks for `plans/2026-11-25-manual-checks.md`.
- Grounded every existing name. NEW ones are marked, each with its reason.
- Added protocol facts with spec citations, data examples, invariants and named test vars, including a seeded edge walk (`DMX_FUZZ_SEED(S)`).

## Cross-file changes (for the integrator)
1. **00-overview.md**:
   - Q-PR-7's context cites `events/safety_guard.clj` for BLACKOUT. It's `vibes/engine.clj:396-413` and `[:vibe-runtime :blackout?]`.
   - "never bypasses BLACKOUT" is false today for cue triggers from any source (S-2). Add Q-PR-3-c's note, or a cross-source decision.
   - The sanitize call is `streaming_engine.clj:371`.
   - §4's P3 list and §10's lanes are now `dmx/codec_artnet.clj` … `input/dmx_node.clj` (see P3 §4 and §10).
   - `[:dmx :patch]` becomes `[:rig :dmx-fixtures]`, and `[:backend :dmx]` is as P3 §5 says.
   - `dmx/!universes` goes.
   - The P3 lane no longer merges after P2. Only step P3a-9 needs P2's hub.
2. **02-phase-p2-smpte-timecode.md**:
   - P2 should name a public writer fn for Art-Net timecode, e.g. `timecode-hub/artnet-frame!` (`{:tc :fps :at-ns}`).
   - It must not open UDP 6454 itself: P3's `input.dmx-node` owns that port.
3. **04-phase-p4-gdtf.md**: rename `[:dmx :patch …]` to `[:rig :dmx-fixtures …]`. The personality modes it exports are `basic-v1` and `extended-v1` from `docs/DMX_PERSONALITY.md`. P4's laser-head import inherits B-1's ask-first.
4. **AGENTS.md**, at build time: the `dmx/` row in the directories table, `dmx/` in the type-hint list, and kondo `:ns-groups` (Q-PR-3-a).
5. **05-phase-p5-raster-ndi-citp.md**:
   - Q-PR-5-e cites P3's "Cue Bank / Page" and "Cue Slot" at `§ 4`. They're now in P3 §7.5, under the names "Cue page" and "Cue slot".
   - Cue slot numbering is row-major, `row × cols + col + 1`, which matches Q-PR-5-e ★.
   - The page channel is reserved, because the grid has no pages (`state/domains.clj:28-29`, 8 × 4, one grid). So P5's "one MSEX library per grid page" is one library in v1.

## New owner questions
Q-PR-3-a … Q-PR-3-i in the plan's decision list.
