# Round 2: reconcile the six protocols plan files

**Status:** Review (2026-12-10)   **Last verified against:** e8e8c886 (branch `protocols/plan` at e5ecf707)

Reviewer: one agent, read-only on code. Edited only the six plan files and this report. Ran `clj -M .agents/skills/next-plan/plans_check.clj` before (0 warnings) and after (0 warnings). Read the code from the `protocols-plan` worktree only.

## Inputs

I read `brief-audit.md` and the six round-1 reports in `audit/`. I applied every "Cross-file changes" item, except two that I applied in a different form, noted under "Applied differently".

## The known contradictions, and how each was resolved

1. **Where the DMX patch and profiles live.** Resolved as `[:rig :dmx-fixtures]` (P3c) and `[:rig :dmx-profiles]` (P4). The other option was a new `[:dmx]` root.
   - *Read:* `[:rig]` is already in `rig-paths` (`state/rig_file.clj:24-28`). It is loaded with `:merge-defaults? true` (`state/persistent.clj:84`), it is in `document-roots` (`state/history.clj:72-73`), and it is in `rig-content-changed?` (`:181-188`).
   - So a key under `[:rig]` is saved, undone and autosaved with no new path. Only the `rig` defstate (`state/domains.clj:475-486`) names it.
   - The cost, noted in overview §5: `[:rig]` is part of the routing cache's key (`routing/rig.clj:359-370`, `:528-543`), so a fixture edit recomputes routing once.
   - P4's draft rig-paths, persistent and history edits were removed.
   - P4's file reader moved from `dmx/gdtf_files.clj` to `state/gdtf_files.clj`, beside `state/ilda_files.clj`, because P3 makes `dmx/` a pure dir.
2. **Timecode readout.** Resolved as `[:backend :timecode]`, *replacing* `[:backend :input :mtc]`, so there is still one readout.
   - The status now names one of three sources and carries the LTC level.
   - The session key is never saved, so the move is free.
   - The move touches 1 path, `subs/mtc-status`, its 3 views and 3 test pins: `core_test.clj:681` and `show_clock_test.clj:684` and `:830`, which P2 S2 now lists.
3. **Overlapping decisions.** Each overlap was merged into one decision in the overview.
   - `Q-PR-0-b` absorbs `Q-PR-3-d` and `Q-PR-4-b`. Every fixture gets a confirmed dark state, because 0 isn't always closed (GDTF Table 61).
   - `Q-PR-7` absorbs `Q-PR-3-c`. DMX cue selects follow every source's rule, which is dark-means-dark's decision 4.
   - `Q-PR-0-c` absorbs `Q-PR-1-b`.
   - `Q-PR-0-a` absorbs `Q-PR-5-d` and `Q-PR-3-f`, the CID, which is now derived and never saved.
   - `Q-PR-1` absorbs `Q-PR-3-i`, USB-DMX.
   - The retired ids are listed in the overview, and each phase file says "merged into X".
4. **Art-Net timecode.** P2 and P3 now name the same function: `laser-show.input.timecode-hub/on-artnet-tc! [fields now-ns]`.
   - `fields` is `{:stream-id :frames :seconds :minutes :hours :type}`. That is exactly the map `dmx.artnet/decode` returns for `{:op :timecode …}`, without `:op`.
   - The hub does the range checks.
   - Both files have a worked row for this. P2's S7 names P3's real test vars.
5. **MIDI Clock and MMC.** Moved from P1 to P2, as steps C1–C3.
   - P2 already owns `services/show_clock.clj`, `animation/show_time.clj`'s status paths and `create-midi-handler`/`create-sysex-handler`, for Q-PR-2-e.
   - The move removes P1's merge conflict on `show_clock.clj:244` and makes `p2-smpte` the only lane that edits the show clock.
   - In P1, S1–S3 and §7.1–7.2 left stubs that point to P2, so the other step and section numbers stayed the same.
   - The three switches got a NEW card, `midi_clock_settings.clj`.
   - Link exclusivity is grounded in `[:backend :link :sync-enabled?]` (`timing.clj:111-116`, `:233-235`).
   - Ungrounded claim removed: a "driving CDJ" sets the BPM. The CDJs never write `[:timing :bpm]`.
6. **F-5 / C-12 and CITP.** No file calls F-5 open; it is built (`63d229e6`, `docs/OUTPUT_DRIVERS.md:151`). CITP is PINF/PLoc on `239.224.0.180:4809`, plus the legacy `224.0.0.180`, in the overview and P5.
7. **Overview sections.** §4, §5, §6 and §10 were rewritten from the phase files' final names.
   - The order table matches each file's Depends on.
   - P3's Depends on gained dark-means-dark.
   - P5's Depends on became `08-device-sessions/A` plus P3, with P5c after `p3b`: the cue-slot channel is P3b's, not P3a's.
   - P3's sub-phase naming is now P3a/P3b/P3c everywhere. The overview used to call send "P3b".

## Other contradictions found and fixed

- **Source loss.** `Q-PR-3-g` ★ was hold-last, while overview `Q-PR-7` C and §7.2 said dark. I moved `Q-PR-3-g` to the overview's safety group.
  - Its ★ is now **dark**: presses retired, and the universe's store values set to 0.0 in one swap with NEW `store/set-continuous-values!`. The reason is AGENTS' "a failure goes dark".
  - Hold is option B. Its cost is noted: a MIDI unplug holds values today (`input/store.clj` has no per-source clear).
- **P3c's dark value.** P3c sent 0 as dark (`:dark-when-off`). It now sends the fixture's `:dark` map, and a laser fixture gets its blanking channels only.
- **P4's export table.** It listed channels P3b doesn't have (RGB, speed, scan rate). It now maps `basic-v1`'s 12 channels. The Annex B names were checked against the spec text: `Scale_XYZ`, `Rot_Z`, `HSB_Hue`, `Control(n)` and `Effects(n)`.
- **Event names.** P1's events had the same names as their effects. They are now `:input/midi-connect-output`, named the way `:input/midi-connect-device` is.
- **Routing.** P2's LTC results were `:input/*`, which routes to `input.clj`. They are now `:timecode/ltc-*`. P5 lacked a `"media"` route for `:media/sync`.
- **Undo for new settings.** `[:config :timecode]`, `:dmx` and `:media` weren't in `prefs-config-keys`, so without it they'd be undoable. They are now in it, and in `machine-config-keys`.
- **BLACKOUT source.** The rule "DMX never releases BLACKOUT" needs to know where a press came from. `vibe-event` (`triggers.clj:55-66`) passes no source today, so P3a-5 now owns that edit and its test.
- **Lifecycle walks.** The seeded lifecycle walks that overview §7.5 requires were added to P3 (the node), P2 (the LTC line) and P5 (NDI and CITP).

## Applied differently

- **Batch store writes per packet** (overview audit → P3). The per-channel path reuses the router, the mapper and learn unchanged. A batch path would need a new router event type.
  - Kept: dispatch the changed channels only.
  - P3a-4 measures a full-universe crossfade with the allocation scorecard, and the batch writer takes the packet path only if the numbers say so. *Unverified* until then (rule 9).
- **The format-4 outside pin** (overview audit → P1). P1's ★ writes formats 5 and 1. No outside format-1 file exists, so overview §8 says so; see "Remaining risks".

## Build-time steps for the integrator (files this round may not edit)

These are listed in the phase that needs each one:
- **AGENTS.md:**
  - directory-table rows for `dmx/` (P3), `citp/` and `ndi/` (P5);
  - the type-hint list gains the same three;
  - § Outside Oracles gains `test-resources/gdtf-reference/` (P4) and `test-resources/citp-reference/` (P5).
- **`.clj-kondo/config.edn`** groups: in each lane's first commit (overview §4).
- **`plans/2026-11-25-manual-checks.md`:**
  - H16 (LTC) and H17 (DAW clock/MMC) from P2;
  - H-DMX-1…4 from P3;
  - P1's, P4's and P5's checks.
- **Other files:**
  - `LICENSE` and `README.md` (Q-PR-5-b, in `p5b`);
  - `plans/2026-12-03-audition/00-plan.md@5257d6b5`: a note on the shared single-cue render.
- **Noticed, outside this roadmap:** AGENTS.md still says C-1…C-11, but the contract is C-1…C-12 since F-5.

## Final decision list

The overview has **31 open decisions** in four groups:
- **Safety stage (4):** 0-b, 7, 3-g, 1-e.
- **Outside APIs, formats and licences (8):** 1, 2, 5, 6, 5-b, 3-e, 4-c, 1-f.
- **Saved-file shape (3):** 0-a, 2-a, 4-a.
- **Behaviour (16):** 0-c, 3, 4, 1-a, 1-c, 1-d, 2-b, 2-c, 2-d, 2-e, 3-a, 3-b, 3-h, 5-a, 5-c, 5-e.

**7 ids are retired:** 1-b, 3-c, 3-d, 3-f, 3-i, 4-b, 5-d.

## Checks

- `plans_check.clj`: every Depends-on target is present. The only warning is that `audit/round-2-reconcile.md` (this file) is untracked, which clears when the integrator commits it. Before this file existed there were 0 warnings.
- A grep of the six files for the replaced names found them only in "merged into" or "rejected" notes:
  - `[:dmx :patch]`, `[:dmx :profiles]`, `[:gdtf`, `p3-dmx-control`, `dark-when-off`, `fixture_output`, `gdtf_store`, `dmx/gdtf_files`, `midi_out`, `events/handlers/feedback`, `animation/ilda_export`, `artnet-frame!`, `p3a-dmx-in`, `Direction B`, `{:hh`, `0xBFFD`, `:input/ltc-listed`, `C-1…C-11`;
  - the retired ids.

## Remaining risks

- **Safety stars.** `Q-PR-3-g`'s ★ flipped from hold to dark, and `Q-PR-7` now depends on dark-means-dark's decisions 4 and 5, which are unanswered. Both are owner calls.
- **ILDA format 1.** No outside oracle exists for format-1 export, so it is checked only against our own decoder.
- **P3c is thin.** What drives P3c's non-blanking channel values (static `:value`s only?) is under-specified. P4 adds profiled channels on top of that.
- **Hardware.** Everything that needs hardware is listed and not verified.
