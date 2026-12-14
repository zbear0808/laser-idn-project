# Correctness review: cue-browser/p3 (e0f3ea08) vs origin/master

Reviewer, read-only. Scope: `git diff origin/master...HEAD -- src test resources docs`.
Ran: kondo on the 8 changed src files (0 errors, 0 warnings); `clj -M:mac-arm:test -n laser-show.state.cue-file-test` (11 tests, 37 assertions, green); a `mv` probe in `/tmp` (macOS APFS) for rename-onto-a-case-variant.

## Findings, most severe first

### B1 · blocker · A save can overwrite an existing file (case-insensitive file systems, and concurrent saves): Read + Ran
`src/laser_show/state/cue_file.clj:78-79,120-123` (with `rig_store.clj:112-117`).
- `names-in` gives the folder's names exactly as they are spelled, and `unique-name` matches them case-sensitively. The `.edn` then goes in through `rig-store/write-text!`, which ends in `Files/move … ATOMIC_MOVE` (that's `rename(2)`, and it replaces the target), or else `REPLACE_EXISTING`.
- On macOS (APFS) and Windows (NTFS), which ignore case by default, saving a cue named `Tunnel` into a folder that holds `tunnel.edn` overwrites `tunnel.edn`. Probe: `echo user-data > tunnel.edn; echo new > t.tmp; mv t.tmp Tunnel.edn` leaves one file, `tunnel.edn`, which now holds `new`.
- The worst case: `persistent/default-projects-dir` (`~/LaserShowProjects`) is the default folder for a show, so it is often **This Project**, and it also holds `rig.edn`, `recent.edn` and `places.edn`. Saving a cue named `Rig`, `Places` or `Recent` to the project folder replaces this machine's rig file.
- A second way to lose a file: the pool is a cached thread pool (`async.clj:13`). Two saves of a cue with the same name into one folder, close together, both pick the same free name, and the second replaces the first.
- This breaks §7's rule "Saving never overwrites an existing .ild or .edn". `saving-never-writes-over-a-file-test` can't catch it on Linux CI, which is case-sensitive.
- The `.ild` side (`write-new!`, `CREATE_NEW`) loses no data, but the same case clash makes that save fail with FileAlreadyExists, and the `.ild` files already written are left behind.
- **Fix:**
  - Compare names lower-cased in `unique-name` and in `names-in`.
  - Put the `.edn` in place without replacing anything: claim the name with `Files/createFile` (`CREATE_NEW`) and try the next name on `FileAlreadyExistsException`, or move the temp file with no `REPLACE_EXISTING` and no `ATOMIC_MOVE`.
  - Add a `unique-name` case test (`#{"tunnel.edn"}` with stem `Tunnel`), plus an `^:os-specific` test that `tunnel.edn` keeps its content.

### S1 · should-fix · Reading a cue follows `..` in `:ilda-files`, and reads entries the cue never plays: Read
`cue_file.clj:131` calls `(io/file folder file-name)` with a name taken from the file.
- An absolute path throws in `io/file`, so it is refused, which is fine.
- `"../../x.ild"` or `"sub/x.ild"` reads outside the cue's folder. The sha pins the content, but a shared cue file can still load any `.ild` the user can read. The plan's model is that the files sit beside the cue.
- `read-file:152` loops over every `:ilda-files` entry, not just the shas the cell plays. Extra entries add reads, and any one that fails refuses a good cue.
- **Fix:** refuse a name where `(not= n (.getName (io/file n)))`, and read only `(keys (ilda/files-in cell))`.

### N1 · nit · Pinning an already pinned folder opens the wrong one: Read
`events/handlers/browser.clj:68`: `pin` leaves the list as it was, and `(peek folders)` is the last folder in it, not the one chosen. It also rewrites places.edn for no change. **Fix:** expand and list the normalized chosen path, and skip the write when nothing changed.

### N2 · nit · Edge cases in `list-folder`: Read
`cue_file.clj:161-175`:
- `kind-of` and `cue-entry?` don't check `.isFile`. A FIFO named `x.edn` makes `slurp` block a pool thread forever, and the folder stays at "Reading…".
- An unreadable folder (`.listFiles` returns nil) is reported as "isn't there".

### N3 · nit · An ILDA file whose name has no `.ild` is written without an extension: Read
`cue_file.clj:92`. When an ILDA `:name` has no extension (hand-edited, or nil, which becomes `"Cue"`), the copy is written as `Cue` with no `.ild`, and the browser never lists it. **Fix:** force `.ild` when the extension isn't one.

### N4 · nit · A timeline cue can be saved but not loaded: Read
`grid.clj:114`: `save-cue` checks `:has-content?`, which is true for a timeline cue that Open couldn't move. The saved file is then refused on load ("holds a timeline"). **Fix:** refuse at save time, with the paste notice.

### N5 · nit · Docs and tests that don't match the build: Read
- §5 says This Project is listed again when the show's file changes. Nothing does that, and `this-project-follows-current-file-test` only checks the extractor.
- Fixtures still carry the deleted `[:config :grid]`: `history_test.clj:9,43`, `document_paths_test.clj:73`.
- If the `.edn` write fails, the `.ild` files already copied are left in the folder (`write!:115-123`).

## Checked, no finding
- **Stale results:** listings are dropped by request number; the cue read and the ILDA drop both check `h/for-document` and `same-document?`.
- **Show lock and undo:** the lock covers `load-cue-file`, `cue-file-read`, `drop-file` and `ilda-dropped`. Undo labels exist for the two that change the show. The save events change no document.
- **New and Open:** `reset-session` keeps `[:ui :browser]` and `[:places]`. `:browser/open` on a show goes through `:file/open-recent`, so the unsaved-changes guard and the lock still apply.
- **Reading files:** EDN is read through `ser/deserialize` (`edn/read-string`, no eval) with a length cap. Drag payloads are validated: `file-payload?` and `cell-payload?`, under the 1024-character cap.
- **Derived grid size:**
  - The Effects grid and reactions stay 8×4.
  - `make-from-rows` reads the derived size.
  - Every caller passes `:size-sub`.
  - The 26 row slots are unmanaged while hidden.
  - The vibe picker sits inside a scroll pane.
  - Duplicate `:fx/key`s among the browser's rows are handled by cljfx's key counters.
- **UI tests:** every state assertion after an interaction follows a `wait-for!` of the same render.
