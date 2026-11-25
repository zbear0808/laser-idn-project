# rekordbox test fixtures

Fixtures for the rekordbox readers in `src/laser_show/rekordbox/`
(plans/2026-11-25-rekordbox-cdj-sync/02-phases.md, Fixtures and R0). There is
no real stick yet, so they come from public test exports. **No audio files**:
only the libraries and analysis files.

This folder is on no classpath (see `test-resources/addons/README.md`). Tests
open the files by path from the repository root.

| Path | What | Source |
|---|---|---|
| `usb-pdb/PIONEER/rekordbox/export.pdb` | Device Library of a 6-track export: two rekordbox demo tracks (Loopmasters) and four short `.wav` samples; playlists `Playlist 1` and `Folder/Sub Playlist`; no history | pyrekordbox `.testdata/export/` |
| `usb-pdb/PIONEER/USBANLZ/P0xx/…/ANLZ0000.DAT`, `.EXT` | The six tracks' analysis files (beat grid, colour waveform, PSSI phrases on the demo tracks). `.2EX`, `exportExt.pdb` and the `*SETTING.DAT` files were left out | pyrekordbox `.testdata/export/` |
| `expected-pdb.edn` | What `laser-show.rekordbox.pdb` reads from `usb-pdb/`, checked by hand on 2026-11-25 | written here |

## Sources and licences

- **pyrekordbox** by Dylan Jones, MIT licence.
  https://github.com/dylanljones/pyrekordbox, commit
  `50b4604d98dfd52740aa9e76d80c3a32dfa451ba`, directory `.testdata/export/`.
  Files copied unchanged; `export.pdb` SHA-1
  `c499b3179aa767fb52b6b8c08fe1d5f53d80c914`. Its licence, with the
  copyright notice, is `usb-pdb/LICENSE-pyrekordbox`.
- The same two demo tracks' export (without the samples and playlists) is in
  **rekordcrate** (MPL-2.0), https://github.com/Holzhaus/rekordcrate commit
  `82a6077bda95b072186aa551af27e2135217a30d`, `data/complete_export/demo_tracks/`.
  Its `data/pdb/num_rows/export.pdb` (3886 tracks, 2.9 MB, one history
  playlist, no ANLZ files) was used for the R0 read-time probe but is not
  copied here.
