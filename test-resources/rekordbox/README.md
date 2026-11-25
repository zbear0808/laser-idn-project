# Rekordbox test fixtures

## XML and OneLibrary fixtures

Used by `test/laser_show/rekordbox/xml_test.clj` and
`test/laser_show/rekordbox/onelibrary_test.clj`
(plans/2026-11-25-rekordbox-cdj-sync/02-phases.md R0, R1).

| Path | What | Source and licence |
|---|---|---|
| `collection.xml` | A rekordbox 6 XML export cut to six tracks: one with two TEMPO sections and Battito 3, one with Battito 4, one with a percent-encoded Location (accents, spaces, a literal `+`), one unanalysed (no TEMPO, BPM 0), one with no Location. Playlists: a folder "Gigs" with "Friday" (KeyType 0) and "Saturday" (KeyType 1), and "Warm up" at the root with two keys that match no track | Hand-written for this project from the format spec (https://cdn.rekordbox.com/files/20200410160904/xml_format_list.pdf, https://pyrekordbox.readthedocs.io/en/latest/formats/xml.html). The tags are real releases; sizes, IDs, grids and paths are made up. Same licence as the app |
| `onelibrary-connect/PIONEER/rekordbox/exportLibrary.db` | A *mock* OneLibrary db: SQLCipher 4 with the published key, 5 tracks, 5 playlists (one folder), 3 histories. Not written by rekordbox | `tests/fixtures/test-onelibrary.db` from https://github.com/chrisle/onelibrary-connect at `ac3edd3b8a18f7649d336ebd56d28b15923a05d6`, MIT licence (copied as `onelibrary-connect/LICENSE`). Kept because it was written by a different SQLCipher implementation (better-sqlite3-multiple-ciphers), so it checks the reader's cipher settings independently of our own fixture builder |

**No public `exportLibrary.db` written by rekordbox was found** (2026-11-25):
pyrekordbox's `.testdata` has only `master.db` files, onelibrary-connect's is
the mock above, and fourfour's `library.db` fixtures are its own library, not
OneLibrary. So the OneLibrary stick the tests read is built at test time by
`test/laser_show/rekordbox/onelibrary_fixture.clj`, with the same tracks as
`collection.xml` at `/Contents/…` USB paths. Its schema is the CREATE TABLE
list in fourfour's `pioneer-usb-writer/reference-code/PIONEER.md` §9
(https://github.com/morizkraemer/fourfour at
`7a85ca8a318b978d8acd6ee7605fe4e9c6bfed50`, GPL-3.0, which AGPL-3.0 code may
use), cut to the tables the reader uses. The table and column names agree
with pyrekordbox's OneLibrary docs and models
(https://pyrekordbox.readthedocs.io/en/latest/formats/onelibrary.html, MIT).
Replace both with a real stick's export when there is one (R0 k2).
