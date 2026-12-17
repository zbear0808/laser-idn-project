# Audit: 05-phase-p5-raster-ndi-citp.md

Auditor: a reviewer agent. I read the code at `e8e8c886` in the worktree `protocols-plan`, branch `protocols/plan`. I edited only `05-phase-p5-raster-ndi-citp.md`, rewriting it in place with the decision ids kept. New ones are `Q-PR-5-a`…`e`.

## Findings (most severe first)

### Blockers

1. **The NDI licence isn't covered** (Web, Read). The repo is GPLv3 (`LICENSE:1`) and libndi is closed source. Loading it at run time from a GPL program is the same combination that made FFmpeg remove libndi in 2019 (https://ffmpeg.org/pipermail/ffmpeg-devel/2019-March/241263.html). The draft and `Q-PR-6` only discussed bundling. The owner is the sole author (`git log`), so a GPLv3 § 7 linking exception fixes it (https://spdx.org/licenses/GPL-3.0-linking-exception.html). NDI's terms also require a link to `ndi.video` near every place NDI is selected, the ® mark, and "NDI® is a registered trademark of Vizrt NDI AB" in the About box (https://docs.ndi.video/all/developing-with-ndi/sdk/licensing). The draft had neither. **Fix:** new owner question Q-PR-5-b (★ add the exception before NDI code lands). The trademark line goes in the NDI Settings section and in `views/dialogs/about.clj:34`.
2. **The CITP protocol facts were wrong** (Web). Plan lines 35-38 and 65 had five errors:
   - Discovery is `PINF/PLoc` over multicast. `PNam` is the first TCP message, not the beacon.
   - The current group is `239.224.0.180:4809` (since 2014), and `224.0.0.180` is kept during the move (https://docs.rs/citp/latest/citp/protocol/pinf/index.html).
   - The type is `"MediaServer"`, not `"Media Server"`.
   - `CInf` is the *client's* information. The server sends `SInf`.
   - The cookies are `GELI`/`ELIn`, and `GETh` → `EThn` (not `GElI`, `ElIn`, `ElTh`).
   - `StFr` goes to the multicast group, not TCP.
   - `SInf`, `CInf`, `LSta` and `Nack` are mandatory, and `LSta`/`Nack` were missing.
   - `RGB8` is BGR in MSEX 1.0.

   Sources: https://docs.rs/citp/latest/citp/protocol/msex/index.html and `citp.lua` in https://github.com/hossimo/CITP-Dissector. **Fix:** § 7 was rewritten with the byte offsets and sources.
3. **Video to laser (P5b) broke the dependency rule** (Read). The draft put an `:ndi-sample` effect in `animation/` that reads a `!ndi-frames` atom in `ndi/`. Pure code can't require device namespaces (`.clj-kondo/config.edn:143,180`). It is also a new content source that needs its own safety review, not a protocol. **Fix:** Q-PR-5-a (★ move it to its own plan). P5b is now NDI out.

### Should-fix

4. **There was no grounded reuse of an existing drawer** (Read). `test/laser_show/test_support/contact_sheet.clj:35-71` already draws frames in Java2D by the preview's rules (`views/components/preview.clj:51-111`). The draft planned a third, hand-written Bresenham copy. **Fix:** P5a moves the contact sheet's drawer into `services/rasterizer.clj`, and the contact sheet calls it. Step 3 is a macOS probe (Java2D beside JavaFX without `java.awt.headless`, `deps.edn:38-45`), with the hand-written drawer as the fallback.
5. **The lifecycle was missing** (Read). The draft had no open, release or session, no sync after New/Open, and no `start-test!` behaviour. **Fix:** P5 copies the djlink owner pattern: `input/djlink.clj:495-542`, `events/core.clj:469-472`, `handlers/djlink.clj:100-131` (a session id, and stale status ignored), `app.clj:221,240,262-276,390`, `menu.clj:122,228`.
6. **The dependency was wrong** (Read). P5 touches neither the streaming engine nor the sanitize call, so `tech-debt/06-streaming-loop` isn't needed. CITP thumbnails are only useful once P3's personality "Cue Bank / Cue Slot" (`03-phase-p3…md:41`) picks cues by the same numbers. **Fix:** Depends on now names `tech-debt/08` (owner) and P3. Q-PR-5-e covers the numbering.
7. **Saved settings didn't follow repo rules** (Read). `[:config]` is saved with the show (`persistent.clj:75`), and machine keys are left out of the default show (`persistent.clj:445-446`). The draft had no finite read and no open-sweep fixture. **Fix:** Q-PR-5-d (★ `[:config :media]` plus `machine-config-keys`). Clamp and `cue-timing/finite` at the reader, with even widths (NDI 4:2:2). Step 5 adds the open-sweep fixture.
8. **Kondo groups were missing** (Read). `citp/` and `ndi/` aren't in `core-code` (`config.edn:142`), and the new device namespaces aren't in `device-io` (`:156`), so lint wouldn't stop a view from requiring them. **Fix:** § 4 adds both.
9. **There was no outside oracle for CITP** (Read, Web). Round-trip tests of our own encoder prove nothing about the spec. **Fix:** step 9 pins the MIT-licensed dissector's real Mbox/grandMA2 capture in `test-resources/citp-reference/`, under an `Oracle-change:` trailer.
10. **FFM facts were wrong** (Web, Read).
    - The macOS runtime is `/usr/local/lib/libndi.dylib`, not the SDK folder.
    - Windows uses `NDI_RUNTIME_DIR_V6`/`_V5`.
    - Linux has no runtime installer: `libndi.so.6` comes from the SDK.
    - Clojure can't call `invokeExact`, so calls use `invokeWithArguments` (cost *unverified*). `java/` needs a manual compile at `--release 17`, too old for FFM (`build.clj:20-38`).
    - `--enable-native-access` is already set (`deps.edn:40`, `release.yml:201`).

    **Fix:** § 4, with a test of the frame struct's layout.
11. **Thumbnails of cues that aren't playing need a single-cue render**, and nothing in `src/` does that. It exists only in test-support (`contact_sheet.clj:257`) and in the audition plan's off-air render. **Fix:** § 3 and step 10 point at both, and whichever lands first owns it.
12. **There were no steps, phase exit, manual checks or UI tests with ids** (Read). **Fix:** § 8 now has 13 steps, each with its tests and command, the stable ids, the H rows for the manual checks, a profiling step for the show clock and engines with NDI on, and the phase exit.

### Nits

13. Namespace spellings were wrong (`media_protocols` should be `media-protocols`). The handlers are now `events.handlers.media`.
14. Several cites were wrong: `show_clock.clj:265-279` is now `:228-285` / `:266-279`, and `latest` is `show_time.clj:693-696`. `routing/targets.clj` (unused) and `output/api.clj` (the add-on API) are replaced by `animation/types.clj:124`.
15. The draft's rasterizer example didn't say which pixels are lit. It is now a five-row table that matches the contact sheet's maths.

## Cross-file changes (for the integrator)

- `00-overview.md`:
  - `Q-PR-6` should say "video in moved out (Q-PR-5-a)", and cite the licence question Q-PR-5-b.
  - Option B's "ndi-java / JavaCV (~50–150 MB)" is ungrounded: JavaCV doesn't ship NDI, and there's no official Java artifact. Reword it as "bundle the NDI runtime".
  - § 1's CITP row should read `239.224.0.180` / `224.0.0.180:4809`, with `PLoc`.
  - § 4's P5 list should be `services/rasterizer.clj`, `ndi/ffi.clj`, `ndi/service.clj`, `citp/codec.clj`, `citp/library.clj`, `citp/server.clj`, `events/handlers/media.clj`, `views/components/ndi_settings.clj`, `citp_settings.clj`.
  - § 6's P5 events should be `:media/sync`, `:ndi/sync`, `:citp/sync`, `:ndi/set-config`, `:citp/set-config`, `:ndi/status`, `:citp/status`, with effects `:ndi/start`, `:ndi/stop`, `:citp/start`, `:citp/stop`.
  - § 10's P5 lane splits into p5a, p5b and p5c. p5c merges after P3a.
- `AGENTS.md`:
  - Directory-table rows for `citp/` and `ndi/`.
  - `citp/` and `ndi/` join the type-hint dirs.
  - `test-resources/citp-reference/` joins Outside Oracles.
- `LICENSE`, `README.md`: the GPLv3 § 7 NDI exception, if Q-PR-5-b A.
- `plans/2026-11-25-manual-checks.md`: H rows for NDI and CITP (steps 7 and 13).
- `plans/2026-12-03-audition/00-plan.md@5257d6b5`: note that CITP thumbnails will reuse its off-air single-cue render.

## New owner questions

Q-PR-5-a (video in), Q-PR-5-b (licence), Q-PR-5-c (what a stream shows), Q-PR-5-d (where settings are saved), Q-PR-5-e (cue numbering for desks).

## Remaining risks

- Running Java2D beside JavaFX on macOS without the headless flag is unproven (step 3's probe).
- NDI's CPU cost at 720p30 on a show machine is *unverified* (step 8).
- Real desks may not join `239.224.0.180` on every network (the H rows). On Windows, multicast and a listening TCP socket trigger the firewall prompt.
- Which MSEX version each desk uses (grandMA2 1.0/1.1 vs MA3 1.2) is only checked against the capture and the manual rows.

VERDICT: 05-phase-p5-raster-ndi-citp.md needs-owner
