# As built: lane A, the beat-link adapter from real packets

Branch `real-peers/djlink-adapter`, off `real-peers/integration` (`69a99374`). Plan: `00-plan.md` §4 A.

## Commits
- `e99be407` test(djlink): the beat-link adapter fed beat-link's own objects, parsed from packets built per the protocol analysis
- `e09289bc` docs(plans): this note
- Fix round (integrator's review):
  - `2b8378bf` fix(djlink): keep a new track's metadata that beat-link sends before its status
  - `0663f6cf` test(djlink): packets: byte 25 and 34 of a keep-alive as CDJ Startup says, the absolute position length, builders' docstrings name their defaults
  - this note's update and the manual check (H9 step 6)

## What was built
- `test/laser_show/input/djlink_packets.clj` (NEW): public builders `cdj-status`, `beat`, `mixer-status`, `precise-position`, `device-announcement` (DatagramPackets from loopback, each a map over its defaults), `->cdj-status` … `->device-announcement` (beat-link 8.0.0's public constructors over them), and `precise-position-update`. Every offset is a private constant with a `; Pro DJ Link <section>: …` citation of https://djl-analysis.deepsymmetry.org/ (Packet Types, Beat Packets, Absolute Position Packets, CDJ Status Packets, Mixer Status Packets, CDJ Startup). The offsets and lengths were also checked against beat-link's bytecode (`javap -c`): the exact lengths it demands (Beat 0x60, PrecisePosition 0x3c, DeviceAnnouncement 0x36, CdjStatus ≥ 0xcc with `lenr` = length − 0x24, MixerStatus ≥ 0x38), and the bytes each getter reads.
- `test/laser_show/input/djlink_adapter_test.clj` (NEW, 12 tests): each builder against beat-link's getters; then `make-listeners`' listeners (via `#'`) fed those objects, read back as the `:djlink/status` and `:djlink/decks` that `djlink/changes` would send, and `djlink/positions`. It covers playing and paused, master and on air, `started-at`, a track change (another rekordbox id, and the same id from another slot), unloading, a track from another player, a mixer (and its beats making no deck), beats and absolute positions as capabilities, a position entry moving at its pitch, a nil movement, a lost player, the VirtualCdj stopping (`:op :lost`), and a check that `djlink-fixtures`' status, metadata and position maps have the same keys as the adapter's.
- Metadata: `TrackMetadata`'s public constructor `(DataReference, cratedigger Database, CueList)` builds real metadata from `test-resources/rekordbox/usb-pdb` (Demo Track 1/2, and HORN, with no artist and tempo 0), so `metadata->map` is covered. `TrackMetadataUpdate`'s constructor is package-private, and the test reaches it with reflection (`setAccessible`).

## Tests run
- `laser-show.input.djlink-adapter-test`: 12 tests, 56 assertions, green on the first run (no red run, since no conversion was wrong).
- Mutation check instead, at the REPL: with `status->map` changed (`:on-air?` from the master flag, a wrong `:source` slot, `:playing?` always true), `metadata->map` changed (`:duration-ms` in seconds, a wrong `:bpm`) or `position->map` changed (`:pitch` 1.0, `:playing?` false), between 1 and 5 tests failed for each change.
- `laser-show.input.djlink-test`, `laser-show.input.djlink-sim-test`, `laser-show.comments-test`: green (39 tests, 249 assertions with the adapter test).
- kondo `src test scripts --fail-level warning`: 0 errors, 0 warnings. I touched no src, so I didn't run the reflection check.

## Deviations
- **Citation form.** The brief's example `; djl-analysis, Player Status: …` doesn't match `laser-show.test-support.source-comments/spec-citation`, which needs `Pro DJ Link <Capitalised Section>:`. The comments are written `; Pro DJ Link CDJ Status Packets: BPM at 92-93 …`, using the analysis's own section headings. "Tracking BPM, Beats, and Position" and "Mixer and CDJ Startup" fail the regex because of the comma and the lower-case "and", so the comments cite their subsections (Beat Packets, CDJ Startup).
- **Positions.** Real `TrackPositionUpdate`s come from TimeFinder, whose precise-position listener calls `VirtualCdj.getLatestStatusFor`, and that throws unless the VirtualCdj runs (which needs the network). `precise-position-update` builds the update the way TimeFinder 8.0.0's listener does (read from its bytecode): beat 0 with no grid, definitive and precise, playing and reverse from the latest CdjStatus, and `Util/pitchToMultiplier` of the packet's pitch.
- **`djlink.clj`:** no conversion was wrong; the fix round added `:source` to `metadata->map` (below).

## Findings (no change made; for the owner or a later plan)
- The adapter reads no BPM, pitch or beat-within-bar from CdjStatus, Beat or MixerStatus. A deck's `:bpm` is always the track's (metadata tempo); pitch reaches the app only through TimeFinder's position entries; Bb is never read. `the-deck-bpm-is-the-tracks-not-the-status-test` pins this. If the deck should show the effective tempo, that's a design change.
- ~~Ordering race~~, confirmed by the integrator and fixed in `2b8378bf`. beat-link delivers a status to its listeners in no fixed order, and MetadataFinder's hot cache delivers on its own thread, so our `:metadata` listener can run before our `:status` listener sees the new track. The fix:
  - `metadata->map` adds `:source` from the TrackMetadata's `trackReference`, `[player slot rekordbox-id]`, the same shape as status's.
  - `decks/step-status` keeps metadata keyed to the new status's `:source`.
  - A deck shows `:track` and `:bpm` only when its metadata's `:source` matches the status's.
  - `step-metadata` for another `:source` drops the last signature. A SignatureUpdate carries no track reference, so a signature belongs to the metadata it followed, and is kept or dropped with it.
  - Metadata with no `:source` (the simulator's and `djlink-fixtures`') keeps the old rule, dropped on a new track: neither file is this lane's.
  - Red first: `decks-test/metadata-before-its-status-test` and `djlink-adapter-test/metadata-before-the-status-that-loads-it-test` failed 9 assertions in 25 tests before the fix.
- Not built: pre-nexus (0xd0) and CDJ-3000 (0x200) status lengths. The builder makes 0xd4 packets, where `isPlaying` reads F's Play bit.

## Fix round tests
- `decks-test`, `djlink-adapter-test`, `djlink-test`, `djlink-sim-test`, `cdj-follow-test`, `comments-test`, `docs-test`: 62 tests, 352 assertions, green.
- kondo `src test scripts`: 0 errors, 0 warnings. Reflection check passed.

## What's left
- Hardware: `plans/2026-11-25-manual-checks.md` H9 step 6 (an instant double shows its title).
- Optional, for the integrator: give the simulator's metadata (`djlink_sim.clj` `with-track`) and `djlink-fixtures/strobe-metadata` a `:source`, then drop the no-`:source` case in `decks/for-status?`. That needs per-player fixture metadata, and a change to `djlink_test.clj`.
