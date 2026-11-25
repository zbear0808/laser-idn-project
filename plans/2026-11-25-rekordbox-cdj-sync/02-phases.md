# Rekordbox and CDJ sync — phases

**Status:** In progress (R4 built on `rk-djlink`, not yet checked on CDJs)   **Last verified against:** `63240576` (R4 against `9c34546c`)

Paths are under `src/laser_show/`, and `T/` means `test/laser_show/`. **NEW** marks anything that doesn't exist yet. Decisions (RK-n) and questions (Q-n) are in `00-overview.md`.

## Fixtures

| Fixture | What | Made in |
|---|---|---|
| `test-resources/rekordbox/usb-pdb/` | A real stick's `PIONEER/rekordbox/export.pdb` and the ANLZ files of 3–5 tracks, exported from a test playlist. **No audio** | R0 |
| `test-resources/rekordbox/usb-onelibrary/` | The same playlist as `exportLibrary.db` (plus `-wal` if present) | R0 |
| `test-resources/rekordbox/collection.xml` | The same tracks as a rekordbox XML export, trimmed by hand | R0 |
| `test-resources/rekordbox/expected.edn` | What each reader must return for those tracks: title, artist, ms, BPM, first downbeat, signature | R0 (from the live probe) |
| `T/input/djlink_fixtures.clj` NEW | Builds `!positions` entries and deck maps of the shape the listener writes; resets the atom | R4 |

## R0 · Probes (~1 d; stick for half, CDJs for half)

**No hardware yet (Q-9, 2026-11-25).** Until there is a stick and CDJs, the fixtures come from public test exports (rekordcrate's and pyrekordbox's test data, with their licences noted in `test-resources/rekordbox/README.md`) and from files we write ourselves (the XML, and a OneLibrary db made with the published schema and key). k1–k3 and k7 run on those. k4–k6 wait for hardware and are listed in §R5's hardware checklist.

Scripts in `plans/2026-11-25-rekordbox-cdj-sync/probes/` (NEW), run like the output-runtime probes (`plans/2026-11-16-output-runtime/00-overview.md:163-174`).

| Probe | Checks | Needs |
|---|---|---|
| k1 | `cratedigger.Database` on a stick's `export.pdb`: playlists, track rows, `Database/getText`, the analysis path. Time for a 2000-track stick | stick |
| k2 | `exportLibrary.db` through `SQLiteMCSqlCipherConfig` with the published key (`01` §4): tables, `content.length` units, `masterContentId` | stick written by rekordbox 7 |
| k3 | First downbeat from `PQTZ` via `BeatGrid(DataReference, RekordboxAnlz)`; `PSSI` decodes or not on crate-digger 0.2.1 | stick |
| k4 | `SignatureFinder.computeTrackSignature` offline (k1 + k3 + `WaveformDetail` from `.EXT`) **equals** `getLatestSignatureFor` when the track plays on a CDJ | stick + 1 CDJ |
| k5 | `VirtualCdj` as player 5+ beside 2–4 CDJs; `TimeFinder.getTimeFor` sampled at 60 Hz for 60 s while playing, pitched ±8 %, looping and hot-cueing. Report error against `getLatestPositionFor` and jitter | CDJs (CDJ-3000 and an NXS2 if possible) |
| k6 | Startup failure modes: rekordbox open (expect a `BindException`), Wi-Fi only, two interfaces; macOS Local Network prompt from the packaged app (`clj -T:build`) | Mac, CDJ |
| k7 | `clojure -Stree` and startup log: which SLF4J provider wins with beat-carabiner's Timbre bridge and logback | none |

Done when the fixtures exist, k4 says equal or not (if not, RK-4 drops signature to a hint), and k5's numbers are in this table.

## R1 · Readers (~2 d)

**Changes**
- `laser-show.rekordbox.library` (NEW): the one shape every reader returns, plus pure helpers.
  - `first-downbeat-ms [beats]`.
  - `merge-libraries [pdb onelib]`: by USB path; OneLibrary fields win (ISRC, master ID).
  - The shape:
    ```clojure
    {:source {:kind :usb :path "/Volumes/DJ" :formats #{:pdb :onelibrary}}
     :tracks {"t:/Contents/deadmau5/Strobe.mp3"            ; library key: USB path, or XML Location
              {:title "Strobe (Original Mix)" :artist "deadmau5" :album "For Lack of a Better Name"
               :genre "Progressive House" :key "Fm" :bpm 128.0 :duration-ms 637000
               :isrc "CAU120900112" :master-id "123:4567" :usb-path "/Contents/deadmau5/Strobe.mp3"
               :file-size 15300112 :anlz {:dat "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT" :ext "…EXT"}}}
     :playlists [{:id 12 :name "Friday" :folder? false :tracks ["t:/Contents/…" …]}
                 {:id 3 :name "Gigs" :folder? true :children […]}]
     :histories [{:id 1 :name "HISTORY 001" :tracks […]}]}
    ```
- `laser-show.rekordbox.pdb` (NEW): `read-pdb [usb-root]` with crate-digger `Database`; `track-analysis [usb-root track]` → `{:first-beat-ms :beats [...] :signature}` from `RekordboxAnlz/fromFile`, `BeatGrid`, `WaveformDetail` and `SignatureFinder.computeTrackSignature` (k4). The `Database` is closed after reading.
- `laser-show.rekordbox.onelibrary` (NEW): `read-onelibrary [usb-root]`. Copies the db (and `-wal`) to a temp file first, opens it read-only over JDBC, and reads `content`, `playlist`, `playlist_content`, `history` and `history_content`.
- `laser-show.rekordbox.xml` (NEW): `read-xml [file]` with JDK `javax.xml.parsers` (no new dependency). Covers `COLLECTION/TRACK`, `TEMPO` → first downbeat, and the `PLAYLISTS` `NODE` tree. `Location` is URL-decoded.
- `laser-show.rekordbox.read` (NEW): `read-source [{:kind :path}]` detects the formats under `PIONEER/rekordbox/` and reads them. Track analysis is read lazily per playlist (R2), because a 2000-track stick has 2000 ANLZ pairs.

**Tests**
- `T/rekordbox/pdb_test.clj` NEW:
  - `reads-fixture-playlist-test`
  - `first-downbeat-from-pqtz-test`
  - `offline-signature-matches-expected-test`
- `T/rekordbox/onelibrary_test.clj` NEW:
  - `reads-fixture-content-test`
  - `opens-a-copy-not-the-stick-test`
- `T/rekordbox/xml_test.clj` NEW:
  - `reads-tracks-and-tempo-test`
  - `playlist-tree-test`
  - `url-decodes-location-test`
- `T/rekordbox/library_test.clj` NEW:
  - `merge-prefers-onelibrary-fields-test`
  - `readers-agree-on-fixture-test`: all three readers give the same titles, ms ±1000 and BPM for the fixture playlist.

Done when the three readers return `expected.edn` for the fixtures, from the REPL and in tests.

## R2 · Import and matching (~2.5 d)

**Changes**
- `laser-show.rekordbox.match` (NEW, pure):
  - `normalise-name [s]`: lower case, accents removed, whitespace and punctuation collapsed, `feat.`/`ft.` parts and `(original mix)` dropped;
  - `match-track [shows track]` (RK-4 and the §7 table);
  - `match-playlist [shows library playlist-id]` → rows `[{:track-key :track :match {...} :choice …}]`. The choice defaults to the matched show, `:new` for `:none` (Q-4), and nothing for `:suggested` or `:ambiguous` until you pick.
- `laser-show.rekordbox.apply` (NEW, pure): `apply-import [state rows opts]` → state. It writes:
  - `:show/track` on every chosen show;
  - `:show/anchor-ms` (RK-5, Q-3);
  - `:timeline/tempo-bpm` (RK-6);
  - for `:new` rows, NEW shows with `:name`, `:show/info` and a `:timeline/length` of the track's beats.

  It never touches clips.
- `events/core.clj`:
  - `effect-show-file-chooser` (:699-756) gains `:mode :directory` (`javafx.stage.DirectoryChooser`; `:extension-filters` ignored).
  - NEW effect `:rekordbox/read` runs `read/read-source` and then the playlist's track analysis on a future. It dispatches `:rekordbox-import/read-result` with the request id.
- `events/handlers/rekordbox_import.clj` (NEW): the `:rekordbox-import/*` handlers in `00` §6. `apply` returns `:state` with `:history/description "Import Set List"` and a notice: *"Matched 9, created 3, skipped 1."*
- `events/handlers.clj`: route `"rekordbox-import"` (next to `"input"`, :76).
- `views/dialogs/rekordbox_import.clj` (NEW), registered in `views/root.clj`'s `dialog-registry` (:233-248):
  - source buttons **Choose USB…** and **Choose XML…**;
  - the playlist tree (with History, Q-7);
  - a rows table: # · Title · Artist · BPM · Length · **Show** (combo: matched / suggestions / New show / Skip) · status chip (Matched by ISRC, Suggested, Ambiguous, New);
  - **Apply**.
- `views/components/title_bar.clj` `file-menu-items` (:61): **Import from rekordbox…**.
- `state/domains.clj`: `[:ui :dialogs :rekordbox-import]` default.
- `timeline/model.clj`: document `:show/track` and `:show/anchor-ms` next to the settings comment (:458-467); `normalize-timeline-cue` keeps them.

**Tests**
- `T/rekordbox/match_test.clj` NEW:
  - `normalise-name-test` (the §7 examples)
  - `match-order-test` (each §7 row)
  - `never-stores-rekordbox-id-test`
  - `ambiguous-is-not-auto-picked-test`
  - `one-show-per-import-test`
- `T/rekordbox/apply_test.clj` NEW:
  - `apply-keeps-clips-test`
  - `new-show-from-track-test` (name, info, BPM, length in beats)
  - `existing-tempo-kept-test` (RK-6)
  - `anchor-for-hand-aligned-show-test` (Q-3)
- `T/events/rekordbox_import_handlers_test.clj` NEW:
  - `stale-read-result-ignored-test`
  - `apply-is-one-undo-step-test`
  - `apply-blocked-by-show-lock-test`
- `T/ui_test/rekordbox_import_test.clj` NEW (TestFX): `import-xml-fixture-creates-shows`. Stub the file chooser by dispatching `:rekordbox-import/read-result` with the XML fixture's library, then pick the playlist, apply, and check the Shows tab rows.

Done when importing the fixture XML and the fixture stick fills the Shows tab with matched and new shows, BPM and alignment, and one undo removes it all.

## R3 · Timecode assignment (~1 d)

**Changes**
- `laser-show.rekordbox.timecode` (NEW, pure):
  - `assign [rows {:scheme :hour-per-track|:back-to-back|:none :gap-s :fps}]` → `{show-id tc-start}` or `{:refused [{:index :reason}]}` (§7 table). It checks the timeline-shows overlap rule on the result.
  - `offset-list [rows assignments]` → text, one line per track: `01:00:00:03  Strobe — deadmau5`.
- `rekordbox.apply/apply-import` writes the assigned `:timeline/tc-start` and `:timeline/chase :mtc`. It uses the import's fps as `:timeline/tc-fps`.
- `timeline/model.clj` `apply-op` (:629-707): NEW op `{:op :nudge-alignment :ms}`. It adds to `:show/anchor-ms` and, when the show has a `:timeline/tc-start`, adds `ms/1000` to it too. `op-label` (:712-743): "Nudge Alignment". It joins the committed ops list (:692-693).
- The dialog gets a **Timecode** section with the scheme combo, the gap and the fps, plus a live preview column in the rows table. **Copy offset list** uses `:clipboard/write` (`events/core.clj:1024`).

**Tests**
- `T/rekordbox/timecode_test.clj` NEW:
  - `hour-per-track-test`
  - `back-to-back-rounds-to-minute-test`
  - `refuses-past-24h-test`
  - `refuses-overlap-test`
  - `slot-is-tc-start-minus-anchor-test`
  - `offset-list-format-test`
- `T/timeline/model_test.clj`: `nudge-alignment-keeps-slot-test`.
- `T/ui_test/rekordbox_import_test.clj`: `import-assigns-timecode-and-show-follows-mtc`. After applying, feed MTC at 01:00:00:03 through `mtc/on-quarter-frame!` and tick the clock, as `T/ui_test/timeline_editor_test.clj:328-344` does. The first show is active at beat ≈ 0.

Done when an imported set plays from MTC with no TC typed by hand, and the copied list matches the shows' TC starts.

## R4 · CDJ network connection (~2.5 d)

**Changes**
- `laser-show.input.djlink` (NEW): the runtime owner, modelled on `input/devices.clj:1-32`.
  - Lifecycle: `open!`, `release!`, `submit! [request dispatch]` on one worker thread named `djlink`.
  - `start` runs `DeviceFinder`, waits up to 5 s for devices, then starts `VirtualCdj` (`setUseStandardPlayerNumber false`), `BeatFinder`, `MetadataFinder`, `CrateDigger`, `BeatGridFinder`, `WaveformFinder` (details on), `SignatureFinder` and `TimeFinder`, in BLT's order (`01` §3).
  - `stop` stops them in reverse.
  - Errors become sentences:
    - a `BindException` on 50000 gives *"Another DJ app (rekordbox?) is using the CDJ network port on this computer."*;
    - no devices in 5 s gives *"No CDJs found. Use a wired connection on the players' switch."*;
    - `VirtualCdj.getMatchingInterfaces` with more than one interface gives a warning.
  - Listeners (`reify`):
    - The `TrackPositionListener` for players 1–6 writes `!positions` and nothing else.
    - The status and signature listeners merge into a deck snapshot. A coalescer sends `:djlink/decks` at most every 250 ms, only when it changes (RK-12).
  - `positions []` returns the atom. `position-at [entry now-ns]` is pure: ms plus (elapsed × pitch) while playing, minus while reversing.
- `laser-show.djlink.decks` (NEW, pure):
  - `deck-from-status [status metadata signature]` → `{:track {identity} :playing? :on-air? :master?}`;
  - `driving [decks mixer?]` (the §7 table, Q-1).
- `events/handlers/djlink.clj` (NEW):
  - `:djlink/set-enabled`, `:status`, `:decks`, `:set-latency`;
  - `:decks` runs `rekordbox.match/match-track` for a deck whose track changed, so the same matcher is used live and on import, and stores `:show-id` and `:driving`.
- `events/core.clj`: NEW effects `:djlink/start` and `:djlink/stop` (submit to the worker with the dispatch fn).
- `app.clj` `start!` (:227) opens the owner and starts it when `[:config :djlink :enabled?]`. `stop!` (:337) releases it.
- `state/domains.clj`: `[:config :djlink]` and `[:backend :djlink]` defaults. `state/history.clj` `prefs-config-keys` (:56) gains `:djlink`.
- `views/components/djlink_settings.clj` (NEW), under EXTERNAL SYNC (`views/tabs/settings.clj:47-53`). Pattern: `link_settings.clj:150`.
  - An enable toggle, the status line and the error sentence.
  - A deck table: Player · Model · Track · Playing · Master · On air · Show (matched name, or "no show", or "track not identified" for OneLibrary-only players).
  - Latency (ms).
- `subs.clj`: `djlink-status`, `djlink-decks`.

**Tests**
- `T/input/djlink_test.clj` NEW:
  - `position-at-interpolates-with-pitch-test`
  - `position-at-reverse-test`
  - `paused-position-holds-test`
  - `coalescer-sends-only-changes-test`
  - `release-stops-finders-once-test`: with the finder calls stubbed by `with-redefs` on the owner's start/stop fns.
- `T/djlink/decks_test.clj` NEW:
  - `driving-rule-test` (each §7 row)
  - `no-mixer-ignores-on-air-test`
- `T/events/djlink_handlers_test.clj` NEW:
  - `deck-track-change-matches-show-test`
  - `stale-status-after-disable-ignored-test`
- `T/ui_test/djlink_settings_test.clj` NEW (TestFX): `deck-table-shows-matched-show`. Dispatch `:djlink/status` and `:djlink/decks` built by the fixtures, then read the table.

Done when, on real CDJs (k5's setup), Settings lists the decks and shows the matched show for each loaded track, and rekordbox running on the same Mac gives the sentence instead of a stack trace.

**As built (2026-11-25, branch `rk-djlink`, no CDJs: everything below runs on stubs and the simulated decks).** The hardware check above is still open.
- `djlink/decks.clj` (pure): `caps` :41, `quality` :53, `track-identity` :65, `deck-from-status [status metadata signature position]` :78 (the status map carries the owner's `:started-at`, `:beats?`, `:precise?`), `decks [snapshot positions]` :97, the snapshot fold (`empty-snapshot` :111, `step-status` :115 … `step-device-lost` :166), `driving [decks mixer?]` :186, `position-at` :208, `unsupported-warning` :228.
  - **Deviation:** `position-at` lives here, not in `input.djlink` (it is pure, and R5's `playback/djlink-beat` can use it without the owner).
  - `:mixer?` is "a `MixerStatus` was seen", not a model name. `:started-at` is set when a loaded deck goes from not playing (or another track) to playing. A new `:source` (player, slot, rekordbox id) drops the old metadata and signature; the rekordbox id is never in `:track`.
  - `:caps :precise?` is sticky once a `PrecisePositionListener` packet is heard (or the position entry is precise); `:beats?` once a beat packet is heard; `:metadata?` while the loaded track has metadata.
- `input/djlink.clj` (runtime owner): sentences :69-81, `error-sentence` :84, `interfaces-warning` :93, `positions` :146 (plus `put-position!`/`remove-position!`/`reset-positions!` for the sim and tests), `set-simulated!` :177. **The beat-link seam** (public, stubbed with `with-redefs` in tests): `start-device-finder!` :196, `device-count` :202, `start-virtual-cdj!` :207, `matching-interfaces` :216, `start-finders!` :221, `stop-finders!` :237, `add-listeners!` :256, `remove-listeners!` :269. Listeners `make-listeners` :351; coalescer `changes` :397 (pure) and `tick!` :415; `submit!` :557, `open!` :590, `release!` :598.
  - One `ScheduledExecutorService` thread named `djlink` runs the requests (`:start`, `:stop`, and `:lost` when the VirtualCdj stops by itself) and the 250 ms coalescer.
  - Start order: listeners first (so devices and metadata found while starting aren't missed), `DeviceFinder`, wait ≤ 5 s (gives up at once when a `:stop` comes), `VirtualCdj` (`setUseStandardPlayerNumber false`), then `BeatFinder`, `MetadataFinder` (passive, then active unless `isAnyDeviceLimitedToThreeDatabaseClients`, as BLT does), `CrateDigger`, `BeatGridFinder`, `WaveformFinder` (`setFindDetails true` before `SignatureFinder` starts), `SignatureFinder`, `TimeFinder`. Stop is the reverse, each in its own try.
  - **Deviation:** the session id comes from the handler (`:session`, a UUID per start) instead of a request id per kind; every event carries it. The event key is `:connection`, not `:state`: `:state` is the app-state co-effect's key and would be overwritten. It is stored at `[:backend :djlink :state]` as §5 says.
  - The VirtualCdj `LifecycleListener` turns "stopped by itself" into *"Lost the CDJ network…"*. More sentences than planned: "couldn't join as a player" (VirtualCdj.start false), "simulated decks are running".
- `input/djlink_sim.clj` (RK-15): `start!` :57, `stop!` :78, `add-deck! [player {:model :caps :track :bpm :on-air? :master?}]` :135, `remove-deck!`, `load-track!`, `play!`, `pause!`, `seek!`, `set-pitch!`, `set-reverse!`, `set-master!`, `set-on-air!`, `set-mixer!`, `decks`. It sends through `djlink/changes`, so the events are the owner's, sent at once (no coalescer). A deck with neither beats nor precise caps gets no position entry, as TimeFinder gives none. REPL helper in `dev/user.clj`'s comment block.
- `events/handlers/djlink.clj`: `deck-show [state track]` :41 returns nil until R5/the merge wires `rekordbox.match/match-track`; `:djlink/set-enabled`, NEW `:djlink/sync`, `:djlink/set-latency` (clamped to ±500), NEW `:djlink/simulate`, `:djlink/status`, `:djlink/decks` (`handle` :169). A status `:error` is also a notice, once per new sentence.
  - **Deviation:** NEW `:djlink/sync` brings the connection in line with the switch. `app/start!` dispatches it (`app.clj:271`), and so do File → New (`menu.clj:163`) and a successful Open (`menu.clj:256`), because `[:config]` is per show and is replaced there. `start-test!` doesn't (no network in UI tests).
- Effects `:djlink/start`, `:djlink/stop` (`events/core.clj:548`, registered :1053-1054). Route `"djlink"` (`events/handlers.clj:78`). Defaults `[:config :djlink]` (`state/domains.clj:296`) and `[:backend :djlink]` (:582, with `:session`, `:simulated?`, `:warning`, `:mixer?` added). Prefs: `state/history.clj:61`. Owner `open!` in `start!` (:243) and `start-test!` (:437), `release!` in `release-devices!` (:314).
- UI: `views/components/djlink_settings.clj` (section `#djlink-settings`, switch `#djlink-enabled` through `applied-value/applied-control`, `#djlink-status`, `#djlink-error`, `#djlink-warning`, table cells `#djlink-deck-<n>-<column>`, `#djlink-deck-<n>-warning`, `#djlink-latency-field`), after Link in `views/tabs/settings.clj:58`. Subs `djlink-status` (`subs.clj:1989`) and `djlink-decks` (:2023). The table has a **Position quality** column (Exact / Beat-estimated / —). The show's name is read from `[:chains :shows id :name]`, which arrives with the timeline-shows plan; until then the id is shown.
- Tests: `T/djlink/decks_test.clj` (11), `T/input/djlink_test.clj` (10), `T/input/djlink_sim_test.clj` (4), `T/events/djlink_handlers_test.clj` (9), `T/ui_test/djlink_settings_test.clj` (`deck-table-shows-simulated-decks`, `deck-table-shows-matched-show`, `latency-field-sets-the-pref`), fixtures `T/input/djlink_fixtures.clj`. `menu_file_handlers_test/clean-project-skips-the-guard-test` now expects New's `:dispatch :djlink/sync`. `position-at-*` tests are in `decks_test` (see above). Full unit suite 2228 tests / 0 failures; full UI suite 456 / 0.
- **k7 (SLF4J):** with `-M:mac-arm`, SLF4J 2.0.16 finds two providers, Logback and slf4j-timbre 0.4.1 (via beat-carabiner), warns, and **Logback wins**, so beat-link's logging goes to Logback. Which wins follows classpath order; `-Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider` would pin it.

## R5 · Shows follow the CDJs (~2.5 d)

**Changes**
- `timeline/model.clj` `apply-op` `:set-chase` (:681): accepts `:djlink` as well as `:mtc` (RK-8). Its doc comment (:467) is updated.
- `timeline/playback.clj`:
  - `chases-mtc?` (:55) stays.
  - NEW `chases-djlink? [cue]`.
  - NEW `djlink-beat [cue pos now-ns latency-ms]` (RK-10).
  - NEW `apply-djlink-chase [chase shows driving pos bpm now-ms now-ns latency-ms]`. It mirrors `apply-chase` (:88-125): it sets, doesn't integrate, and only the driving deck's show is active.
  - `source-version` (:60-68) treats a `:djlink` follower like an `:mtc` one, so plan 15's episode logic covers it.
- `animation/show_time.clj` `step` (:345-372) takes an inputs map, `{:mtc mtc-pos :djlink {:positions … :driving … :latency-ms …}}`, in place of the bare `mtc-pos`. `chase` (:230-257) runs both kinds; episode ids keep their shape. Callers:
  - `show_clock.clj:286`
  - `T/animation/show_time_test.clj` (the chase tests at :550-968 pass `{:mtc …}`).
- `services/show_clock.clj` `tick!` (:264-318) reads `(djlink/positions)` next to `(mtc/current)` (:281). The driving deck and show come from the tick's state (`[:backend :djlink]`).
- Timeline-shows S4's TC column becomes a **Sync** column: Off · TC · CDJ. A refusal says why:
  - *"Needs a track. Import it from rekordbox first."*
  - *"Needs a BPM."*

  The event is `:shows/set-sync`, replacing `:shows/set-timecode`.
- Timeline-shows S5's now-playing bar shows **"CDJ 2 · Strobe"** for a CDJ-driven show, with **±10 ms** and **±1 beat** nudge buttons (`:nudge-alignment`).
- The timeline inspector's Follow toggles (`views/components/visual_editors/timeline/inspector.clj:180-198`) gain **CDJ**.

**Tests**
- `T/timeline/playback_test.clj`:
  - `djlink-beat-test` (§7 rows)
  - `djlink-before-beat-zero-inactive-test`
  - `djlink-paused-inactive-test`
  - `only-driving-deck-show-active-test`
- `T/animation/show_time_test.clj`:
  - `djlink-chase-episode-test`: a new episode when the driving deck changes; the same episode across a seek on the same deck.
  - `mtc-and-djlink-shows-coexist-test`
- `T/timeline/model_test.clj`: `set-chase-accepts-djlink-test`.
- `T/ui_test/shows_sync_test.clj` NEW (TestFX): `cdj-show-plays-from-fake-deck`. Set the sync to CDJ, write `!positions` with `T/input/djlink_fixtures.clj`, dispatch `:djlink/decks`, tick, and check the now-playing bar and the preview's active show.

Done when, on real CDJs:
- loading a matched track and pressing Play starts its show at the right beat;
- pitch ±8 % stays in step with the music;
- moving the master button to the other deck switches the show;
- on a CDJ-3000, a hot-cue jump moves the show at once.

Record what was checked in this section.

## R6 · Later (not sized)

- **Phrases and cues as editor markers:** PSSI phrases (Intro / Up / Down / Chorus / Outro) and the DJ's memory cues as markers on the timeline ruler, so you can snap clips to the drop. Needs k3.
- **Generic phrase shows** for tracks with no show (Q-5): a show per phrase kind, placed by the track's phrases.
- **Global BPM from the master deck,** so grid cues and vibes lock too. beat-carabiner's sync modes need the VirtualCdj this plan starts (`input/link.clj:133-135`).
- **Two-deck blends:** both decks' shows at once, mixed by fader (needs a DJM).
- **Beat-grid mapping** for tracks with tempo changes (`00` §10).
- **OneLibrary players live** (CDJ-3000X, XDJ-AZ) when a beat-link release supports them.
- **TCNet input** (`00` §10).
