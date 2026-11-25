# Rekordbox and CDJ sync — research (2026-11-25)

Online research by four parallel agents on 2026-11-25. URLs are the sources they read. Claims about hardware we haven't tested are marked *unverified*. Section 6 repeats what was checked on this machine.

## 1. Is a timecode offset still the industry standard?

**Partly.** A per-song timecode offset is still the most common way to sync a programmed show to a DJ. But the timecode is no longer taken from audio. A **bridge program** reads the players over the Pro DJ Link network and generates timecode from each track's playhead, at that track's offset. Then a lighting desk or a laser program (Pangolin BEYOND, grandMA3) chases it.

- ShowKontrol (TC Supply, AlphaTheta-certified) and TimecodeLink do this. So do Beat Link Trigger (BLT) with an SMPTE helper, CueSync and SuperTimecodeConverter.
  - https://www.tc-supply.com/showkontrol-live
  - https://timecodelink.com/cdj-timecode
  - https://blt-guide.deepsymmetry.org/beat-link-trigger/8.0.0/Integration_SMPTE.html
- **TimecodeLink and BLT give each track its own hour**; ShowKontrol uses a setlist of offsets. Track position 0:00 is H:00:00:00.
- **A generated timecode follows the pitch fader**, so the offset doesn't break when the DJ pitches. It breaks for:
  - timecode that free-runs from when a track loads;
  - loops, hot-cue jumps and scratching, where the receiver has to re-lock and waits out its pre-roll;
  - blends: one timecode stream can describe only one track.
- **Software that reads the players itself doesn't use offsets at all.** It identifies the track and drives the show from the track's position in milliseconds:
  - Resolume 7.12+ matches by track title: https://resolume.com/support/en/7.12/sync-to-pioneer-dj-players
  - ChamSys MagicQ matches title and artist: https://docs.chamsys.co.uk/magicq/1.9.9.x/manual/dj.html
  - SoundSwitch matches against the rekordbox library.
  - BLT matches by a content hash, the "track signature".
- **Pangolin BEYOND has no Pro DJ Link input**: https://forums.pangolin.com/threads/ability-to-trigger-playlist-shows-by-dmx-in-beyond-5-5.29184/
  - It takes timecode (Art-Net, MTC, LTC through hardware), with a per-show "subtract offset" and a smoothing filter.
  - It can also be driven by BLT over PangoTalk.
  - So **reading the players directly would put this app ahead of BEYOND** for DJ sets.
- **rekordbox Lighting / PRO DJ LINK Lighting** picks scenes by phrase, but it is DMX only and **explicitly doesn't support lasers**: https://rekordbox.com/en/support/faq/rekordbox7/

**Conclusion:** read the players directly as the main path: identify the track, then use its position. Keep timecode with per-song offsets as the fallback: for booths where a ShowKontrol or Bridge operator owns the network, for hardware beat-link can't read yet, and for non-Pioneer setups.

## 2. The Pro DJ Link network

Source: Deep Symmetry's reverse-engineered analysis, https://djl-analysis.deepsymmetry.org/djl-analysis/packets.html

**Ports:**
- UDP 50000: device announcements.
- UDP 50001: beats and, on CDJ-3000s, **absolute position**.
- UDP 50002: status, sent only to a virtual player.
- TCP: dbserver metadata, plus an NFSv2 file server for the stick in each player.

**Status, from each player about every 200 ms:**
- the loaded track's rekordbox ID, and the player and slot it came from;
- play state;
- playing, tempo master, synced and on-air (needs a DJM on the network);
- pitch, BPM and beat number;
- on CDJ-3000s, also the loop start and end.

**How precise the position is:**

| Hardware | Position |
|---|---|
| CDJ-3000 | **Absolute position packets every ~30 ms**, even when paused: playhead in ms, pitch and BPM. Exact through loops, reverse, scratching and needle jumps. https://djl-analysis.deepsymmetry.org/djl-analysis/beats.html |
| CDJ-2000NXS2, XDJ-1000MK2, XDJ-XZ | Estimated from beat packets and the beat grid, using pitch between beats. Wrong inside sub-beat loops, in reverse and after needle jumps until the next beat |
| Opus Quad | Not real Pro DJ Link. BLT 8 poses as rekordbox Lighting, needs metadata archives made in advance, has no beat packets (±200 ms). https://blt-guide.deepsymmetry.org/beat-link-trigger/8.0.0/OpusQuad.html |
| CDJ-3000X, XDJ-AZ | Tempo, time and play state work. **No metadata in beat-link 8.0.0**, because they use OneLibrary IDs. Work is on beat-link `main` (Aug–Oct 2026), not released. BLT issues #215, #218 |
| XDJ-RX/RX2 | Not supported; reported to crash |

**Practical constraints:**
- **Wired Ethernet** on the players' switch. Wi-Fi drops broadcasts.
- **Only one network interface** may see the players.
- **We join as player 5 or above** (BLT usually ends up on 7). That is fine with 4 real players: metadata comes from the players' file server through `CrateDigger`, not dbserver queries.
- **It can't run on the same computer as rekordbox**: both bind UDP 50000, and `DeviceFinder.start` throws a `BindException`.
- **macOS 15+ Local Network privacy** gates broadcast receive and LAN send. A packaged `.app` needs the permission prompt, or it silently sees nothing; running from Terminal is allowed. https://github.com/Averyy/apple-dev-docs/blob/main/documentation/Technotes/tn3179-understanding-local-network-privacy.md
- **ShowKontrol is hostile to other apps on the network** (TC Supply FAQ). Unreleased beat-link adds `addIgnoredDeviceName`.
- **The protocol is reverse-engineered and unsanctioned.** Firmware updates can break it. Don't brand the feature "PRO DJ LINK" or imply certification. The official route is AlphaTheta certification plus TCNet via the free PRO DJ LINK Bridge. https://www.pioneerdj.com/en/landing/alphatheta-certified/ · https://www.tc-supply.com/tcnet

## 3. beat-link (Java; Beat Link Trigger is built on it in Clojure)

- **Coordinates:** `org.deepsymmetry/beat-link 8.0.0`, released 2025-07-21, on Maven Central. `main` is 8.1.0-SNAPSHOT. https://github.com/Deep-Symmetry/beat-link
- **Licence:** README says EPL-2.0; the 8.0.0 POM says EPL-1.0. See §6 and overview Q-8.
- **The classes we'd use** are all singletons with `start`/`stop`:
  - `DeviceFinder`
  - `VirtualCdj`
    - `setUseStandardPlayerNumber false` lets it pick a number from 5 up
    - `getLatestStatusFor n` gives each player's latest status
  - `BeatFinder`
  - `MetadataFinder` and `CrateDigger`
  - `BeatGridFinder`, `WaveformFinder`, `AnalysisTagFinder` (gives PSSI phrases)
  - `SignatureFinder`
  - `TimeFinder`
    - `getTimeFor player`: interpolated track ms, or -1
    - `addTrackPositionListener`
    - `setUsePrecisePositionPackets`
  - API docs: https://deepsymmetry.org/beatlink/apidocs/
- **Threading:**
  - Beat, status and position listeners run on beat-link's network thread and must return fast.
  - Metadata and signature listeners arrive on the AWT event thread.
  - So nothing touches app state or JavaFX there. Hand off through `events/dispatch!` or a runtime atom.
- **Track signature** (`SignatureFinder`) is an SHA-1 of:
  - the title, then the artist (or `"[no artist]"`);
  - the duration in whole seconds;
  - the **colour waveform detail** (`PWV5` in the ANLZ `.EXT` file);
  - for every beat, its place in the bar and its time.

  It is the same on every stick the track is exported to, but **it changes if the DJ re-analyses the track or edits the beat grid**.
  - BLT computes it offline from a mounted USB with crate-digger and `computeTrackSignature` (`beat-link-trigger/src/beat_link_trigger/show.clj`, ~L1985).
  - So we can match shows to tracks at home, without CDJs.
- **BLT as an outside bridge** is possible: a show expression sends `/time`, `/speed` and the signature over OSC, which `overtone/osc-clj` can receive. But it is slower, adds jitter, needs a second computer (BLT and this app both need port 50000) and needs a script per user. Embedding wins (overview §10).

## 4. What's on a rekordbox USB

```
/PIONEER/rekordbox/export.pdb        Device Library (DeviceSQL pages; crate-digger reads it)
/PIONEER/rekordbox/exportExt.pdb     My Tags
/PIONEER/rekordbox/exportLibrary.db  OneLibrary (formerly Device Library Plus): SQLCipher SQLite
/PIONEER/USBANLZ/P…/…/ANLZ0000.DAT|.EXT|.2EX   per-track analysis
/Contents/<Artist>/<Album>/<file>    audio
```

**Which library a stick has:**
- rekordbox 6.8+ and 7 can write **both** libraries side by side.
- CDJ-3000X, XDJ-AZ, Opus Quad and Omnis-Duo read only OneLibrary.
- Since October 2025, djay (and Traktor, announced) export OneLibrary only: https://rekordbox.com/en/2025/10/dj-brands-unite-to-launch-onelibrary/
- So a stick may have either library, or both.

**`export.pdb`** (https://djl-analysis.deepsymmetry.org/rekordbox-export-analysis/exports.html):
- **Tracks:** `id` (valid only on this stick), title, artist, album, genre, key, `tempo` (BPM × 100), `duration` (whole seconds), `file_path`, `file_size`, `analyze_path`, `isrc` (encoded; crate-digger doesn't decode it yet).
- **Playlists:** `playlist_tree` and `playlist_entries`. **A set list is one playlist.**
- **History:** `history_playlists` and `history_entries` list what was actually played from this stick.

**`exportLibrary.db`** (https://pyrekordbox.readthedocs.io/en/latest/formats/onelibrary.html):
- One published SQLCipher 4 key for every device.
- **Tracks** (`content`): title, artist, BPM × 100, length (seconds or ms: **check on a real stick**), path, file size, `isrc`, **`masterDbId` + `masterContentId`** (which link back to the DJ's desktop library), and the analysis path.
- **Cues** (`cue`): times in µs.
- **Playlists and history:** `playlist` / `playlist_content`, `history` / `history_content`.

**ANLZ tags** (https://djl-analysis.deepsymmetry.org/rekordbox-export-analysis/anlz.html):

| Tag | Holds |
|---|---|
| `PQTZ` | Beat grid, one entry per beat with ms, BPM and beat in bar. **The first downbeat is the natural show beat 0** |
| `PCOB` / `PCO2` | Memory and hot cues, in ms |
| `PSSI` | Phrases: mood, then Intro / Up / Down / Chorus / Verse / Bridge / Outro with start beats and fills, plus a lighting "bank". XOR-masked on exports; a newer mask variant exists (pyrekordbox 0.5.0, Oct 2026). crate-digger 0.2.1's handling is *unverified* |
| `PWV5` | Colour waveform (used by the signature) |
| `PWV7` | 3-band waveform |
| `PPTH` | The audio file's path |

**rekordbox XML** (File → Export Collection in xml format). Spec: https://cdn.rekordbox.com/files/20200410160904/xml_format_list.pdf
- It is official, plain text and holds the whole collection plus playlists:
  - `TRACK`: `TrackID`, `Name`, `Artist`, `TotalTime` (seconds), `AverageBpm` and `Location`;
  - `TEMPO` beat-grid sections: `Inizio`, `Bpm`, `Battito`;
  - `POSITION_MARK` cues, in seconds.
- It has **no phrases, no waveforms (so no signature) and no ISRC**, and its paths are laptop paths, not USB paths.
- The desktop `master.db` (SQLCipher, key published by pyrekordbox) is out of scope (overview §10).

## 5. Identifying a track across re-exports

| Key | Stable across | Breaks when |
|---|---|---|
| rekordbox track ID (`export.pdb`) | one stick, one export | **every new stick or re-export. Never store it as identity** |
| ISRC | everything | often missing (rips, promos) |
| OneLibrary `masterDbId` + `masterContentId`; XML `TrackID` | the DJ's desktop library | the DJ rebuilds their library; not in `export.pdb` |
| Track signature (beat-link) | sticks, players | re-analysis, grid edits |
| Title + artist + duration (±2 s) | everything | edits, radio vs club versions with similar length, typos |
| USB path `/Contents/…` | re-exports from the same library | renamed files, tag edits |

The industry norm is title and artist. The plan stores several keys and matches them in order (overview RK-4).

## 6. Checked on this machine (2026-11-25, `63240576`)

- **beat-link 8.0.0 and crate-digger 0.2.1 are already on the classpath**, as transitive dependencies of `beat-carabiner/beat-carabiner 8.0.0` (`deps.edn:21`). They are in `~/.m2/repository/org/deepsymmetry/`. Nothing in `src/` imports them yet.
- **`io.github.willena/sqlite-jdbc 3.49.0.0`** comes with beat-link and contains `org.sqlite.mc.SQLiteMCSqlCipherConfig`, so it can open `exportLibrary.db` with no new dependency.
- **`javap` confirms the APIs the plan relies on:**
  - `cratedigger.Database(File)`, with public `trackIndex`, `playlistIndex`, `playlistFolderIndex` and `historyPlaylistIndex`, and `Database/getText`;
  - `RekordboxAnlz/fromFile`;
  - `BeatGrid(DataReference, RekordboxAnlz)`, `WaveformDetail(DataReference, RekordboxAnlz)`, `CueList(RekordboxAnlz)`;
  - `SignatureFinder.computeTrackSignature(String, SearchableItem, int, WaveformDetail, BeatGrid)`;
  - `TimeFinder.getTimeFor(int)`, `getLatestPositionFor(int)` and `setUsePrecisePositionPackets(boolean)`.
- **Both POMs say EPL-1.0. The app is AGPLv3** (`README.md:240`). The app already ships these jars through beat-carabiner, so this plan adds no new licence exposure, but the question stands (overview Q-8).
