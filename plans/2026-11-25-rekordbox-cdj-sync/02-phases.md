# Rekordbox and CDJ sync — phases

**Status:** Built (2026-12-01, branch `rekordbox-cdj-sync`): R1–R5 done on fixtures and simulated decks; R0 k4–k6 and R5's hardware checks still owed; R6 not started   **Last verified against:** `63240576` (each phase's As built note gives its own commit and line numbers)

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

**R0 results (k1, k3), 2026-11-25, no hardware.** Fixture: pyrekordbox's public test export, in `test-resources/rekordbox/usb-pdb/` (6 tracks, 2 playlists in a folder tree, no history; see its `README.md`). What it contains is in `test-resources/rekordbox/expected-pdb.edn` (not `expected.edn`: each reader gets its own file until `readers-agree-on-fixture-test`).
- **k1:** `Database` reads it, and rekordcrate's 3886-track `num_rows/export.pdb` (one history playlist) too. `read-pdb` on the 3886 tracks: 130 ms the first time in a JVM, 51 ms after (Apple Silicon, internal SSD; a USB stick will be slower). So a 2000-track stick is well under a second.
  - `playlistIndex`/`historyPlaylistIndex` lists are indexed by rekordbox's 1-based entry index, so slot 0 holds a `0` track id; the reader drops 0 and unknown ids.
  - The ISRC string comes through `Database/getText` garbled (a 0x03-prefixed ASCII string read as UTF-16LE). `pdb/decode-isrc` recovers it by re-encoding; unverified on a real ISRC (the fixture has none).
- **k3:** `BeatGrid(DataReference, RekordboxAnlz)` gives the `PQTZ` beats (first downbeat 25 ms on both demo tracks; the `.wav` samples have an empty grid). **`PSSI` decodes on crate-digger 0.2.1** (masked; mood, bank, end beat and phrase kinds come out plausible: Demo Track 2 is Intro … Outro). The newer mask variant (pyrekordbox 0.5.0) isn't in the fixture, so it is unchecked.
  - `RekordboxAnlz/fromFile` maps the file and leaves it open; the reader parses from the bytes instead, so nothing stays open on the stick.
  - `computeTrackSignature` is an instance method on `SignatureFinder/getInstance`; no finder needs starting. It throws unless the `WaveformDetail` is RGB, so the reader asks for `WaveformFinder$WaveformStyle/RGB` (PWV5). Analysis per track: ~1–2 ms once warm.
- **k4 not done:** the offline signatures are recorded in `expected-pdb.edn` but not compared with a CDJ. So `T/rekordbox/pdb_test.clj` has `offline-signature-is-stable-test` (40 hex digits, the same twice, as recorded) in place of `offline-signature-matches-expected-test`.
- **k7, partly:** on the `:test` classpath SLF4J finds logback and the Timbre provider and picks logback (warning printed at startup). The app classpath is unchecked.

**R0 results (k2), 2026-11-25, no stick.** Run on fixtures, not a real stick (Q-9). Code: `rekordbox/onelibrary.clj`, `rekordbox/xml.clj`; fixtures in `test-resources/rekordbox/README.md` § XML and OneLibrary fixtures.

- **No public `exportLibrary.db` written by rekordbox exists.** pyrekordbox's `.testdata` has only `master.db`; onelibrary-connect's `tests/fixtures/test-onelibrary.db` is a mock (MIT, kept as `test-resources/rekordbox/onelibrary-connect/`); fourfour's `library.db` fixtures are its own format. So `T/rekordbox/onelibrary_fixture.clj` (NEW) builds the stick at test time, with the documented schema and the same tracks as `collection.xml`. The planned `usb-onelibrary/` and `expected.edn` still wait for a real stick.
- **Opening works with no new dependency:** `SQLiteMCSqlCipherConfig/getV4Defaults` → `.withKey` → `.build`, then `.setReadOnly true` and `.createConnection "jdbc:sqlite:<copy>"` (`javap`-checked on sqlite-jdbc 3.49.0.0). The same settings open onelibrary-connect's mock, which another SQLCipher implementation wrote (better-sqlite3-multiple-ciphers, `cipher=sqlcipher`, `legacy=4`). fourfour also says plain SQLCipher 4 defaults. A wrong key fails on the first query with `SQLITE_NOTADB` (code 26); the reader turns that into a sentence, `:reason :not-decryptable`.
- **Schema** (pyrekordbox docs and models, onelibrary-connect `schema.ts` and fourfour `PIONEER.md` §9 agree on names):
  - `content`: `content_id`, `title`, `artist_id_artist`, `album_id`, `genre_id`, `key_id` (foreign keys to `artist`, `album`, `genre`, `key`, each `<t>_id`, `name`), `bpmx100`, `length`, `isrc`, `masterDbId`, `masterContentId`, `path` (USB path, `/Contents/…`), `fileSize`, `bitrate` (kbps), `analysisDataFilePath` (`/PIONEER/USBANLZ/P…/…/ANLZ0000.DAT` per fourfour; the mock leaves the extension off, so both are handled).
  - `playlist` (`playlist_id`, `sequenceNo`, `name`, `attribute` 1 = folder, `playlist_id_parent` 0 or NULL at the root) and `playlist_content` (`playlist_id`, `content_id`, `sequenceNo`).
  - `history` (same columns with `history_id`; `history_id_parent` exists, so histories could be in folders; the reader lists them flat and skips folders) and `history_content`.
  - `cue` times are `inUsec`/`outUsec` (µs), as `01` §4 says. Not read in R1.
  - The reader asks `PRAGMA table_info` first and reads only the columns that exist, so a schema with a column missing still reads.
- **`content.length` units are still unknown.** fourfour's writer (sticks it reports loading on CDJ-3000s) and onelibrary-connect store **whole seconds**, like `export.pdb` and `master.db`; pyrekordbox's model docstring says **milliseconds**. The reader decides per row: of the two readings, the one nearer `fileSize × 8 / bitrate` wins (they're 1000× apart), and with no size or bitrate it's seconds unless that is over a day. Check on a real stick and drop the guess if it's always seconds.
- **`masterDbId` + `masterContentId`**: NULL in the mock, so their real values are unverified. The fixture sets `masterContentId` to the XML `TrackID` (both should be the desktop library's content ID; *unverified*).
- **WAL:** sticks carry `exportLibrary.db-wal` and `-shm` (fourfour). Rows not yet checkpointed exist only in the `-wal`, so the reader copies all three. `opens-a-copy-not-the-stick-test` builds such a stick (the main file alone has no rows) and checks the stick's files keep their bytes and mtimes.
- **Seen in passing (k7):** on the `:test` classpath SLF4J warns about two providers (logback and slf4j-timbre) and picks logback.

**Corrections to R1 from k2:**
- `read-xml` uses StAX (`javax.xml.stream`), not `javax.xml.parsers`: it streams, so a big collection isn't held as a DOM. It refuses any DOCTYPE (rekordbox never writes one), which also rules out external entities.
- XML tracks carry one extra key, `:location`: the decoded laptop path, which is also the track key after `"x:"`. `:usb-path` is nil for XML.
- XML playlists have no ids, so they are numbered in document order (stable for one file only).
- A track with no path (OneLibrary) or no Location (XML) is skipped, and playlists drop keys that match no track. BPM 0 (not analysed) is nil in both readers.
- More tests than R1 lists: `xml-test/first-downbeat-battito-test` and `rejects-external-entities-test`; `onelibrary-test/playlists-and-history-test`, `wrong-key-gives-clear-error-test` and `reads-a-db-written-by-another-tool-test`.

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

**Progress (2026-11-25):** the pure core is built and tested: `rekordbox.match`, `rekordbox.apply`, the `timeline/model.clj` doc comment, and their tests. The effects, handlers, dialog, menu item and UI test remain.

**Changes**
- `laser-show.rekordbox.match` (NEW, pure):
  - `normalise-name [s]`: lower case, accents removed, whitespace and punctuation collapsed, `feat.`/`ft.` parts and `(original mix)` dropped;
  - `match-track [shows track]` (RK-4 and the §7 table);
  - `base-title [s]`: `normalise-name` without the version (`00` §7, row 4);
  - `track-identity [track]` → the `:show/track` map;
  - `match-playlist [shows library playlist-id]` → rows `[{:index :track-key :track :match {...} :choice …}]`. The choice defaults to the matched show, `:new` for `:none` (Q-4), and nothing for `:suggested` or `:ambiguous` until you pick. A later row matched to a show an earlier row has is `:suggested` with `:claimed-by`;
  - `find-playlist [library id]` (folders, then histories; `[:history id]`) and `claimed-by [rows show-id]` for the dialog's `set-row`.
- `laser-show.rekordbox.apply` (NEW, pure): `apply-import [shows rows {:new-key-fn :timecode}]` → `{:shows :created :counts :rows :timecode}` (`00` §7). The handler puts `:shows` back where shows live and passes `:new-key-fn` (free grid cells before timeline-shows S2, `random-uuid` after). It writes:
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
  - `match-playlist-searches-folders-test`
- `T/rekordbox/apply_test.clj` NEW:
  - `apply-keeps-clips-test`
  - `new-show-from-track-test` (name, info, BPM, length in beats)
  - `existing-tempo-kept-test` (RK-6)
  - `anchor-for-hand-aligned-show-test` (Q-3)
  - `apply-with-timecode-test` (R3)
- `T/events/rekordbox_import_handlers_test.clj` NEW:
  - `stale-read-result-ignored-test`
  - `apply-is-one-undo-step-test`
  - `apply-blocked-by-show-lock-test`
- `T/ui_test/rekordbox_import_test.clj` NEW (TestFX): `import-xml-fixture-creates-shows`. Stub the file chooser by dispatching `:rekordbox-import/read-result` with the XML fixture's library, then pick the playlist, apply, and check the Shows tab rows.

Done when importing the fixture XML and the fixture stick fills the Shows tab with matched and new shows, BPM and alignment, and one undo removes it all.

**As built (2026-12-01, branch `rk-import`, on top of the Shows library).** The XML fixture is imported end to end in TestFX; the fixture stick is read through the real `:rekordbox/read` effect in `T/events/core_test.clj` (library, then a playlist's analysis), not yet through the dialog in TestFX.
- `rekordbox/apply.clj`: `new-show` :64 now starts from `timeline.shows/new-show` (a Default folder holding one track, as the Shows tab's New Show), then adds `:show/track`, `:show/anchor-ms`, `:timeline/tempo-bpm`, `:timeline/length`, `:show/info` (keys `:artist :album :key :genre`, the ones `shows/rows` reads). NEW `preview [shows rows timecode]` :207: `apply-import` with placeholder keys `[::new n]`, for the dialog. The handler passes `random-uuid` as `:new-key-fn`.
- `events/core.clj`: `make-chooser` :748 / `show-chooser` :769 split out of `effect-show-file-chooser` :777, which gains `:mode :directory` (`DirectoryChooser`; filters and file name ignored; a missing initial directory is left out). NEW effect `:rekordbox/read` (`effect-rekordbox-read` :822, registered :1117): a future runs `read/read-source` (or takes the `:library` given, so picking a playlist doesn't read the stick's `export.pdb` again), then `read/with-analysis` with a `:playlist-id`, and dispatches `:on-result` + `:request-id` + `:playlist-id` + `:library` or `:error` (the reader's ex-info sentence, else "Couldn't read <path>: …"). **Deviation:** `:clipboard/write` takes a string as plain text (`clipboard-text` :438), for Copy offset list; a clip is still its EDN.
- `events/handlers/rekordbox_import.clj` (NEW): `closed` :38 (the dialog's default; `state/domains.clj:207` holds the same literal, checked by `default-is-closed-test`), `start-read` :60, `handle-source-chosen` :106, `handle-read-result` :118, `handle-select-playlist` :145, `handle-set-row` :169, `handle-set-timecode` :190, `handle-copy-offset-list` :206, `enforce-ts6` :233, `notice-text` :254, `handle-apply` :267, `handle` :293. Route `events/handlers.clj:81`. Undo label `events/handlers/history.clj:277`; show lock `events/show_lock.clj:107`.
  - **Deviations from `00` §6:** the choose handlers' chooser answers with NEW `:rekordbox-import/source-chosen {:kind :file-path}` (tests and the REPL dispatch it to skip the chooser). NEW `:rekordbox-import/copy-offset-list`. A stale `read-result` is one whose `:request-id` isn't the dialog's, or that comes after Cancel/close/Apply (which clear it). An analysis read that fails still builds the rows from the library without it, with the error line. Choosing USB starts in the last stick's folder, else `/Volumes`.
  - `set-row` refuses a show another row has (notice "Track n already has 'X'. A show goes with one track.") and a show not in the library; a combo's `nil` (`:fx/event nil`) changes nothing. The combo never offers a taken show, so the refusal can't leave a widget showing a refused value.
  - `apply`: one `:state` change, "Import Set List"; then `enforce-ts6` re-checks every timecode the import turned on with `shows/invalid-timecode-ids` and puts a failing show's sync back as it was (belt and braces: `rekordbox.timecode/assign` already refuses the same rows). It closes the dialog, shows the Shows tab with the imported shows selected (`[:ui :shows :selected]`), and notices "Matched 1, created 2, skipped 0." (`:info`), or with refusals " No timecode for track 2 'Innerbloom (What So Not Remix)' (Overlaps 'Long Set' (02:00:00:00–03:05:00:00))." (`:warning`). No rows: nothing.
- `views/dialogs/rekordbox_import.clj` (NEW, registered `views/root.clj:251`; File item `views/components/title_bar.clj:91`, `#menu-import-rekordbox`), non-modal `common/dialog-stage` 1200×700 whose window close is Cancel. Ids: `#rekordbox-import-choose-usb`, `-choose-xml`, `-source`, `-warnings`, `-error`, `-playlists`, `-rows`, `-placeholder`, `-summary`, `-cancel`, `-apply`; playlists `#rekordbox-folder-<id>`, `#rekordbox-playlist-<id>`, `#rekordbox-history-<id>` (under a "History" heading, Q-7); rows `#rekordbox-row-<i>` with `-title -artist -bpm -length -show` (combo: matched/suggested/candidates, New show, Skip) `-status` (chip: Matched by signature / ISRC / library ID / name, Suggested, Ambiguous, New, Duplicate, Already used) `-tempo` (⚠ the show's BPM when it differs, RK-6) `-sync`. Rows are keyed by playlist, so a new playlist's combos are new controls. **Deviation:** the rows are an `h-box` per row in a scroll pane, not a `TableView` (fixed widths, a stable id per cell); the playlist "tree" is an indented list of buttons.
- `css/rekordbox_import.clj` (NEW, registered `css/core.clj:63`): `rk-*` classes, colours from `css.theme` only.
- `subs.clj` block "The rekordbox import dialog" (:761): `rekordbox-import`, `rekordbox-import-playlists` :771, `rekordbox-import-preview` :791, `rekordbox-import-rows` :851, `rekordbox-import-summary` :879.
- Tests: `T/rekordbox/apply_test.clj` (`new-show-from-track-test` now checks one leaf track and the `shows/new-show` shape; NEW `follow-the-cdjs-test`), `T/events/rekordbox_import_handlers_test.clj` NEW (12: `default-is-closed-test`, `choose-gives-the-chooser-test`, `stale-read-result-ignored-test`, `select-playlist-test`, `set-row-test`, `apply-is-one-undo-step-test` through the pipeline and `:edit/undo`, `apply-blocked-by-show-lock-test`, `apply-refuses-overlap-test`, `djlink-sync-requires-track-and-bpm-test`, `set-timecode-test`, `copy-offset-list-test`, `new-shows-are-normalized-test`), `T/rekordbox_import_subs_test.clj` NEW (2), `T/events/core_test.clj` (`directory-mode-makes-a-directory-chooser-test`, `rekordbox-read-calls-back-with-the-library-test`, `clipboard-write-takes-plain-text-test`), `T/ui_test/rekordbox_import_test.clj` NEW (`import-xml-fixture-creates-shows`, `import-assigns-timecode-and-show-follows-mtc`, `unreadable-source-shows-the-reason`). `dialogs_test` lists the new window; `menu_bar_test/unimplemented-menu-items-are-gone-test` expects the File item. Full unit suite 2421 tests / 0 failures; full headless UI suite 485 / 0; kondo clean on the changed files.

## R3 · Timecode assignment (~1 d)

**Progress (2026-11-25):** the pure core is built and tested: `rekordbox.timecode`, timecode in `apply-import`, the `:nudge-alignment` op, and their tests. The dialog's Timecode section, Copy offset list and the UI test remain.

**Changes**
- `laser-show.rekordbox.timecode` (NEW, pure):
  - `assign [rows shows {:scheme :hour-per-track|:back-to-back|:none :gap-s :fps}]` → `{:assignments {show-key tc-start} :refused [{:index :reason}]}` (§7 table). It checks the timeline-shows overlap rule on the result, against the other enabled shows too. Until `timeline.shows` exists it carries its own copy of `tc-range`/`tc-overlap?` (TS-6: half-open, 1 µs); S4 should make it call those.
  - `offset-list [rows assignments fps]` → text, one line per track: `01:00:00:03  Strobe — deadmau5`.
- `rekordbox.apply/apply-import` writes the assigned `:timeline/tc-start` and `:timeline/chase :mtc`. It uses the import's fps as `:timeline/tc-fps`.
- `timeline/model.clj` `apply-op` (:629-707): NEW op `{:op :nudge-alignment :ms}`. It adds to `:show/anchor-ms` and, when the show has a `:timeline/tc-start`, adds `ms/1000` to it too, clamped so neither goes below 0 (`00` §7). `op-label` (:712-743): "Nudge Alignment". It joins the committed ops list (:692-693).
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

**As built (2026-12-01, branch `rk-import`).** Both checks are tests: `rekordbox-import-test/import-assigns-timecode-and-show-follows-mtc` (MTC 01:00:00:03 at 30 fps through `mtc/on-quarter-frame!`, the clock ticked by hand: Strobe plays at beat 0–1, the other shows don't) and `rekordbox-import-handlers-test/copy-offset-list-test` (the copied lines equal the TC starts Apply writes).
- `rekordbox/timecode.clj` now uses the Shows library's rules: `length-s` :34 is `shows/tc-range`'s span, overlaps are `shows/tc-overlap?`, an outside show's range is `shows/tc-range` (named with `shows/title`), a range is written by `shows/tc-range-text` (end via `tc/seconds->tc-ceil`) in `overlap-reason` :46, and a show's own refusal ("Needs a BPM.", "The show is empty.") comes from `shows/timecode-problem` (`own-problem` :53). Its private `overlap?` and `format-end` are gone; `ceil-minute` stays (nothing shared does it). **No test expectation changed:** the shared rule gave the same results on every `timecode_test` row.
- **Sync choice (RK-8 in the import).** `apply-import`'s `:timecode :scheme` gains `:djlink`: NEW `follow-djlink [rows shows]` (`apply.clj:146`) gives `{:followers :refused}`, and the followers get `:timeline/chase :djlink` written directly (the model's `:set-chase` accepting it is R5's), their `:timeline/tc-start` kept. A show without a `:show/track` is refused with NEW `apply/needs-track` (`apply.clj:142`, R5's "Needs a track. Import it from rekordbox first."), one without a locked BPM with "Needs a BPM.". **Deviation:** two sentences, not one; an imported row always has a track, so in practice only "Needs a BPM." is seen.
- The dialog's SYNC section: radio buttons `#rekordbox-sync-hour-per-track` (default, Q-2), `-back-to-back`, `-djlink` ("Follow the CDJs"), `-none` ("Leave as is"); `#rekordbox-sync-gap` (0, 2, 5, 10, 15, 30 s, back to back only) and `#rekordbox-sync-fps` (`tc/frame-rates`) for timecode; `#rekordbox-copy-offsets` (enabled when something is assigned). The rows' Sync column is the live preview: the TC start, "CDJ", or the refusal in orange. The choice stays for the next import (UI state only).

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

**As built (2026-12-01, branch `rk-follow-engine`, the engine and rules; no CDJs: everything runs on the simulated decks).** The Sync column, the now-playing bar's "CDJ 2 · Strobe" and nudges, and the inspector's CDJ toggle are the views' (built alongside, not here). The hardware checklist above is still open.
- **The model.** `timeline/model.clj` `:set-chase` (:710) takes `:source nil | :mtc | :djlink` (anything else is Off); the settings comment (:467) says so. `op-label` is now **"Set Sync"**.
- **`timeline/playback.clj`:** `chases-mtc?` :58 (unchanged), NEW `chases-djlink?` :63 and `chases? [cue]` :69 (either source). `source-version` :76 covers both, so plan 15's versions and episodes and B7's chase-stopped cover CDJ shows unchanged. `apply-chase` :128 now shares `chase-at` :106 and `inside?` :123 with NEW `djlink-beat [cue pos-ms latency-ms global-bpm?]` :157 (RK-10: `(pos-ms + latency − anchor) × bpm / 60000`, bpm the locked tempo else the global, nil without a position), NEW `djlink-position [djlink]` :172 (`decks/position-at` of the driving deck's entry at the tick's now-ns, nil unless the **entry** is `:playing?`: Q-6) and NEW `apply-djlink-chase [chase cues djlink global-bpm now-ms]` :184 (set, not integrated; only the cue at `:show-key`; everything else inactive).
  - **Deviation:** `djlink-beat` takes the already-interpolated `pos-ms` (not `[show pos now-ns latency-ms]` as `00` §7 has it); `djlink-position` does the interpolation, so the §7 pitch row is `djlink-position` then `djlink-beat`.
- **`timeline/shows.clj`:** `playable-shows` :101 includes `:djlink` shows. NEW `djlink-problem [show]` :210 (`:no-track` without a non-empty `:show/track`, then `:no-bpm`, then `:empty`), `sync-problem [library id sync global-bpm?]` :225 (`:mtc` → `timecode-problem`; the global BPM is accepted and unused: both need a locked tempo), `invalid-sync-ids [shows changed-ids]` :240 (timecode problems, then CDJ ones). `invariant-violations` :254 adds the CDJ shows' problems; CDJ shows are in no timecode range, so in no overlap.
- **`animation/show_time.clj`:** `step [runtime state inputs now-ms]` :385, inputs `{:mtc mtc-pos :djlink {:positions :driving :show-key :track :latency-ms :now-ns}}` (nil for none). NEW `djlink-inputs [state positions now-ns]` :459 builds `:djlink` from `[:backend :djlink]` (`:driving`, its deck's `:show-id` → `:show-key`, its `:track`) and `[:config :djlink :latency-ms]`: lookups only. `chase` :252 runs `apply-chase` then `apply-djlink-chase`. A new episode's entry gets `:source :mtc`, or `:source :djlink :player p :deck [p track]`; `same-source?` :244 drops a CDJ episode from the seed when `djlink-deck` :237 (`[driving track]`) differs, so **another deck, or another track on it, is a new episode; a seek or loop on the same deck isn't**. Episode ids keep their shape `[doc key version t0-ns tick]`. `chased?`, `chase-reports`, `active-runs` read `chases?`.
- **The snapshot** (`show-time/latest`, doc at :536) gains, from `show_clock.clj:317-318`:
  ```clojure
  {:positions {[:show id] 128.2 …}            ; as before
   :chase-sources {[:show id] :djlink, [:show id2] :mtc}  ; chase-sources :444: what drives each chased key that draws (a B7-stopped one is left out)
   :djlink-player 2}                           ; djlink-player :451: the deck whose track drives a CDJ show now, or nil
  ```
  The runtime's `:chase` entries carry the same `:source` (and `:player`, `:deck`).
- **`services/show_clock.clj` `tick!`:** reads `(djlink/positions)` beside `(mtc/current)` (:290) and passes both to `step` (:296). **Performance:** per tick, `djlink-inputs` is five map lookups; `apply-djlink-chase` walks the same `playable-shows` map `apply-chase` does, and `same-source?` is one vector `=` per CDJ episode (the deck's `:track` map is the same object tick to tick, so `=` short-circuits on `identical?`). No matching and no strings on the clock thread.
- **Re-matching (the known gap).** NEW `djlink/identities-changed? [old new]` :70 and `rematch-decks [state old-shows]` :86 (`events/handlers/djlink.clj`). Only a show's `:show/track` decides a `:matched` result (a name alone is only ever suggested), so it re-matches every loaded deck (≤ 6) and re-picks `:driving` only when a show was added, removed or had its `:show/track` changed; an edit of clips costs one `identical?` per show. Called from `wrap-normalize-timelines` (`events/handlers/timeline.clj:630`), so imports, edits, deletes, undo/redo, New and Open all re-match. **A deleted show stops driving** at once.
- **The handlers.** `events/handlers/shows.clj`: NEW `:shows/set-sync {:sync nil|:mtc|:djlink}` (`handle-set-sync` :659; `:fx/event` when there is no `:sync`), targets as `:shows/set-timecode` (`event-ids` :646: `:show-ids`, `:show-id`, `:from-row`, `:from-selection`), `enable-sync` :603 / `disable-sync` :631, labels `sync-labels` :655 ("Sync to Timecode", "Sync to CDJ", "Sync Off"). `refusal-text` :578: *"'X' needs a track. Import it from rekordbox first."*, *"'X' needs a BPM to follow the CDJs"*, *"'X' is empty"*; several: *"2 shows not enabled: 'B' (needs a track), 'C' (needs a BPM)"*. `:shows/set-timecode` (:672) is `enable-sync :mtc` with its old labels ("Enable Timecode"/"Disable Timecode"); off turns off timecode shows only. Play by hand refuses a CDJ show with *"Follows the CDJs. Set Sync to Off to play it by hand."* (`by-hand-refusal` :190); `by-hand?` :692, `toggle-run`, `chase-stopped?`, `stop`, the editor's `unless-chasing` (`timeline.clj:383`), `:show-clock/cue-ended` (`timing.clj`), the grid's start and B7 (`grid.clj`) and vibe mode's `unplayable` all read `chases?`.
  - After an edit, `turn-off-invalid` (`timeline.clj:580`) uses `invalid-sync-ids`: a CDJ show that lost its track, BPM or length goes Off, with *"CDJ sync off for 'A': it needs a track"* (`turn-off-text` :557; timecode alone keeps "Timecode off…", a mix says "Sync off for n shows: …").
- **Show lock:** `:shows/set-sync` is blocked (`events/show_lock.clj:88`).
- `views/components/visual_editors/timeline_editor.clj`'s toolbar (one line) disables the transport for `chases?` and says "Following the CDJs"; the MTC chip shows only for `:mtc`.
- **Tests.** `T/timeline/playback_test.clj`: `djlink-beat-test` (every §7 row), `djlink-before-beat-zero-inactive-test`, `djlink-paused-inactive-test`, `only-driving-deck-show-active-test`, `latency-test`, `chases-test`. `T/animation/show_time_test.clj`: `djlink-inputs-test`, `djlink-chase-episode-test`, `mtc-and-djlink-shows-coexist-test`, `driving-deck-switch-test`. `T/timeline/model_test.clj`: `set-chase-accepts-djlink-test`. `T/timeline/shows_test.clj`: `sync-problem-test`, `djlink-excluded-from-overlap-test`, `djlink-turned-off-when-track-removed-test`, `playable-shows-includes-djlink-test`. `T/events/shows_handlers_test.clj`: `set-sync-test`, `djlink-show-not-playable-by-hand-test`, `djlink-turned-off-after-edit-test`. `T/events/djlink_handlers_test.clj`: `show-given-the-loaded-track-is-found-test`, `deleted-show-stops-driving-test`, `rematch-only-when-identities-change-test`. `T/events/show_lock_test.clj`: `locked-refuses-set-sync-test`. NEW `T/services/cdj_follow_test.clj` (end to end with `input/djlink_sim` and `show-clock/tick!`): `cdj-show-plays-from-simulated-deck-test` (play → the key in the active runs at the deck's beat; pitch 1.06 → 6 % faster; master to deck 2 → the other show; pause → dark; Off → not followed), `show-deleted-while-its-deck-plays-test`, `latency-plays-ahead-test`, `positions-are-read-at-the-tick-test`. Full unit suite 2429 tests / 0 failures.
- **Still open:** `T/ui_test/shows_sync_test.clj` (`cdj-show-plays-from-fake-deck`) belongs with the views. Not done: a deck's `:caps` aren't consulted by the follow (a deck without position caps simply has no `!positions` entry, so it stays dark).

**Views as built (2026-12-01, branch `rk-follow-ui`, coded against the engine's contract: `:shows/set-sync {:sync nil|:mtc|:djlink}` with `:shows/set-timecode`'s targeting keys, refusing with a notice).**
- Subs, one block (`subs.clj:2942`): `djlink-driving` :2957 (`{:player :show-id :playing?}` of `[:backend :djlink :driving]`'s deck, kept while other decks change), `show-sync` :2964, `show-cdj-deck` :2970 (the driving deck's player while it plays this CDJ show's track), `show-cdj-problem` :2981 (`:no-track`, then `:no-bpm`), `show-alignment` :2995 (`{:anchor-ms :track {:title :artist} :bpm}`). `now-playing` :3053 now prefers, after a show played by hand, the driving deck's CDJ show (`:source :djlink :deck n`, with or without an intent, so it shows before beat 0), then the first chased show (`:djlink` for a CDJ show).
- NEW `views/components/show_sync.clj`: the Off · TC · CDJ segments (three `applied-control` toggle buttons, so a refused choice snaps back), `anchor-text` (m:ss.mmm), `track-text`, and the −1 beat · −10 ms · +10 ms · +1 beat nudges (`{:event/type :timeline/apply-op :show-id :op {:op :nudge-alignment :ms}}`, a beat = 60000/locked BPM, disabled without one).
- Shows table (`show_table.clj`): the TC column is a **Sync** column (`shows-col-sync`, 112 px; it still sorts by the rows' `:timecode?`). Segments `#shows-sync-off-<id>`, `#shows-sync-tc-<id>`, `#shows-sync-cdj-<id>`. ⚠ `#shows-tc-problem-<id>` as before for Off and TC shows; a CDJ show gets `#shows-cdj-problem-<id>` ("Needs a track. Import it from rekordbox (File menu)" / "Needs a BPM") instead. The ▶ column (64 px) says `CDJ n` while the driving deck plays the show (or `CDJ` while a chase drives a CDJ show the deck snapshot doesn't name yet). Row menu: **Sync: Off / Timecode / CDJ** (`:from-row`) replace Enable/Disable Timecode.
- Inspector: Follow is Off · MTC · CDJ (`#timeline-chase-djlink`); `#timeline-cdj-problem` replaces `#timeline-tc-problem` for a CDJ show. NEW **Alignment** row: `#timeline-alignment-anchor` ("Beat 0 at 0:01.000"), `#timeline-alignment-track` ("Title — Artist" or "No track"), `#timeline-alignment-hint` ("Import from rekordbox (File menu) to bind one"), nudges `#timeline-nudge-{beat-back,ms-back,ms-fwd,beat-fwd}`, `#timeline-nudge-beat-hint` without a tempo. The editor's toolbar transport is disabled for a CDJ show too ("Follows the CDJs", `timeline_editor.clj:681`).
- Now-playing bar: `#now-playing-cdj-chip` ("CDJ 2", or "CDJ") stands in for ⏯ beside the title, the transport and seek bar are disabled ("Follows the CDJs"), and `#now-playing-nudges` (`#now-playing-nudge-…`) show for a CDJ show only. MTC shows are as before.
- **Deviations:** the bar's source is the chip followed by the title label, not one "CDJ 2 · Strobe" string. The segments aren't focus-traversable (as the TC check box wasn't: the table owns Space and Enter); the keyboard way is the row menu.
- Tests: `T/subs_test.clj` (`show-sync-and-cdj-deck-test`, `show-cdj-problem-test`, `show-alignment-test`, `now-playing-cdj-test`), `T/views/show_sync_test.clj` (3), NEW `T/ui_test/shows_cdj_views_test.clj` (`sync-column-shows-each-source`, `sync-column-dispatches-set-sync`, `inspector-alignment-nudges`, `inspector-alignment-without-track-or-tempo`, `now-playing-shows-cdj-deck`, `nudge-buttons-move-alignment`). `shows_tab_test/refused-sync-snaps-back-with-notice-test` (was `refused-tick-…`) and `timeline_editor_test/inspector-chase-refused-snaps-back-test` use the segments and count undo steps instead of naming them. Until the engine's handler is merged, `T/ui_test/set_sync.clj` stands in for `:shows/set-sync` (only when the real handler answers `{}`); delete it and its fixture after the merge. `T/views/components/show_table_test/columns-and-ids-test` expects `shows-col-sync`. Full unit suite 2410 tests (one failure, that column id, fixed and its namespace re-run); full headless UI suite 488 / 0.

## R6 · Later (not sized)

- **Phrases and cues as editor markers:** PSSI phrases (Intro / Up / Down / Chorus / Outro) and the DJ's memory cues as markers on the timeline ruler, so you can snap clips to the drop. Needs k3.
- **Generic phrase shows** for tracks with no show (Q-5): a show per phrase kind, placed by the track's phrases.
- **Global BPM from the master deck,** so grid cues and vibes lock too. beat-carabiner's sync modes need the VirtualCdj this plan starts (`input/link.clj:133-135`).
- **Two-deck blends:** both decks' shows at once, mixed by fader (needs a DJM).
- **Beat-grid mapping** for tracks with tempo changes (`00` §10).
- **OneLibrary players live** (CDJ-3000X, XDJ-AZ) when a beat-link release supports them.
- **TCNet input** (`00` §10).
