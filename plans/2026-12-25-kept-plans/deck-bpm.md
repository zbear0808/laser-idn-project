# A deck's BPM is the tempo it plays at

**Status:** Done (`5d4620e38`, `5b83275dd`)   **Last verified against:** 5b83275dd
**Depends on:** none   **Supersedes:** `plans/2026-12-13-real-peers/00-plan.md` F4   **Related findings:** none

**Now:** `deck-from-status` (`djlink/decks.clj:51`) takes `:bpm` from the track's metadata, so a fader at +6 % changes nothing, and a track without metadata has none.

**Where tempo and pitch come from** (beat-link 8.0.0, jar read with javap; the v8.0.0 source; djl-analysis):

| Packet | Players | Track BPM | Pitch | Used |
|---|---|---|---|---|
| CDJ status, about 5 a second | all, CDJ-3000 included | `getBpm`, × 100, at the playhead; 0xFFFF unknown | `getPitch` = Pitch1: the pitch in effect (fader or sync), kept while paused | **yes** |
| Beat | all, only while playing | `getBpm`, × 100 | `getPitch` | no: stops with the deck |
| Absolute position, about 33 a second | CDJ-3000 | effective BPM, × 10, FFFFFFFF unknown (beat-link makes it -10) | the slider's percent | no: coarser, one model |

**Who reads a deck's `:bpm`:** nothing in `src/` today.
- **Settings → CDJ network** (`subs/input.clj` `deck-row`, `views/components/djlink_settings.clj` `columns`) has no BPM: it gets a **BPM** column, the playing tempo to 0.1, "—" when unknown.
- **CDJ follow** (`show_time/djlink-inputs`, `decks/position-at`) moves by position and its own pitch: unchanged. The now-playing bar's BPM is the show's locked tempo, which its beat nudges and clock need: unchanged.
- **Match** (`rekordbox/match.clj`) uses title, artist, duration and ids, never BPM. **Import** reads the stick's BPM, not a deck's.
- So no reader needs the track's own tempo: the metadata's `:bpm` goes, and the status map has `:bpm` (track, at the playhead) and `:pitch`.

**Rules to keep:**
- `:bpm` = status BPM × pitch, rounded to 0.1 (what the app shows for every BPM), only when loaded; kept while paused.
- nil for BPM 0xFFFF or 0, no pitch, pitch 0 (stopped by the fader) or above 2.0 (the format's +100 %), NaN, Inf, text.
- A moving fader makes at most one `:djlink/decks` per `coalesce-ms` (250), and none within a 0.1 step. Nothing new listens to a packet, and nothing sent to the network changes.

**Files:** `djlink/decks.clj`, `input/djlink.clj`, `input/djlink_sim.clj`, `subs/input.clj`, `views/components/djlink_settings.clj`, the `:decks` line of `state/domains.clj`, `README.md`.

**Tests:** `djlink-adapter-test/the-deck-bpm-is-the-tempo-it-plays-at-test` (replaces `the-deck-bpm-is-the-tracks-for-now-test`), `decks-test/bpm-is-the-playing-tempo-test`, `djlink-test/a-moving-pitch-fader-is-coalesced-test`, `djlink-sim-test/pitch-changes-the-deck-bpm-test`, `ui-test.djlink-settings-test/deck-table-shows-the-playing-tempo`. Hardware: H9.7 in `plans/2026-11-25-manual-checks.md`.

## As built

- **Commits:** `5d4620e38` (code, tests, README), `5b83275dd` (H9.7).
- **Red first:** 25 failures over the four unit namespaces. The UI test was written before the column but first run after it.
- **Green:** `decks`, `djlink-adapter`, `djlink`, `djlink-sim`, `djlink-handlers`, `cdj-follow`, `comments`, `or-defaults`, `docs` tests (81 tests), `open-sweep`, `ui-test.djlink-settings` (4); kondo and the reflection check clean.
- **As planned,** with one thing the plan item didn't say: no view showed a deck's BPM, so the column is new. The card was looked at in a 1000 px window with four decks: it fits.
- **An unidentified track** (a player that sends no metadata) now has a BPM too, when its status gives one.
- **Not proved here:** that Pitch1 keeps its value on a paused player and follows a synced master, which djl-analysis says and H9.7 checks on real players.
