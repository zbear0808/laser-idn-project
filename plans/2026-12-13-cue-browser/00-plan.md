# A cue browser: project and pinned folders, and a grid that grows

**Status:** Proposed (2026-12-13)   **Last verified against:** ae55a75c
**Depends on:** none   **Supersedes:** none   **Related findings:** ux-review 02 BL-1 and F1 (`plans/2026-12-03-ux-review/02-building-looks.md:63`, `:205`), 00 Q15

Tier 2. It adds a saved file kind (a cue file), a machine file (`places.edn`), and it drops `[:grid :size]` from the show.

## Start here

Nothing is built yet. The owner wants more room for cues than BEYOND-style pages give, kept minimal. This plan takes the Ableton browser: on the left there's a folder tree with **This Project** (the current show's folder) at the top and **Places** (folders you pin) under it. You drag a cue from a folder onto the grid, or drag a cell into a folder to keep it. The grid is what you play tonight, and the folders hold everything else. From the earlier sketch (this conversation, no file) it keeps the **grid that grows downward**: there's always one empty row at the bottom, so a drop always has somewhere to land, and every cell is still saved by `[col row]`.

The phases ship one at a time. Each phase is useful without the next.
- **P1** The grid grows downward.
- **P2** Cue files (`.lscue`): save a cell to a file, and load a file into a cell.
- **P3** The browser panel: This Project, Places, drag in and drag out.
- **P4** (Q4) Browse into other shows' zips, and drag their cues in.

Read first: `views/components/grid_tab.clj`, `state/clipboard.clj`, `views/components/drag_drop_cell.clj`, `state/recent_file.clj`.

Next is: the owner answers §11.

## 1. Current behaviour

- **Grid size.** `[:grid :size]` defaults to `[8 4]` (`state/domains.clj:17-18,122`). It's saved with the show (`domains.clj:473`, `:keys [:size :column-targets]`) and restored by undo (`state/history.clj:317`). No event writes it. Its readers are `ex/grid-size` (`state/extractors.clj:42`), `subs/grid-size` (`subs.clj:47`, used by every row and column in `views/components/grid_tab.clj`), `reactions/first-empty-effect-cell` (`vibes/reactions.clj:126`) and `:vibe/make-from-rows` (`events/handlers/vibes.clj:180`). The cue grid and the Effects grid share it (`views/tabs/grid.clj:18`, `views/tabs/effects.clj:16`). `[:config :grid]` (`domains.clj:233`) has no reader.
- **Layout.** `grid-tab/cell-size` (`grid_tab.clj:24`) shares the tab's height among all the rows and never scrolls. `main-content` (`views/root.clj:88`) splits the tab and the preview.
- **Cells** are `[:chains :cue-chains [col row]]`, for example `{:items [{:type :preset :id #uuid "…" :preset-id :circle :params {…} :effects [] :enabled? true}]}` (`resources/default-show/content.edn`). Timeline shows share that map under keys that aren't cells (`timeline/shows.clj:23` `grid-cell?`).
- **Moving cues between shows** works only through the clipboard. Copy builds `{:type :cue-chain :data cell}` (`state/clipboard.clj`, `cell-clip`). `<-system-text` (`clipboard.clj:99`) reads it back and checks it, and `payload` (`:126`) refuses a timeline cue. A pasted cue that plays an ILDA file this session never read can't be saved (`persistent/save-problem` `state/persistent.clj:398`), because the clip names the file by its sha and doesn't carry the bytes.
- **Drag and drop** goes through app-private formats only (`drag_drop_cell.clj:105` `start-drag!`, `:134` `has-payload?`, `:160` `read-payload`). A grid cell accepts only `:grid-cell` drags (`grid_cell.clj:269`), and the payload is capped at 1024 characters (`parse-drag-payload` `:22`).
- **Files outside a show:** `recent.edn` beside the rig file (`state/recent_file.clj:24` `default-path`, written by `rig-store/write-text!` `state/rig_store.clj:119`). Its location is `[:recent :path]`, which is nil in test mode (`domains.clj:458-465`).

## 2. Root cause

There are two problems. The grid is the only place a cue can live and still be played, and its size is fixed. And there's no file for one cue, so a cue can't be kept outside a show or carried between shows except through the clipboard.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `clipboard/<-system-text`, `payload` (`clipboard.clj:99,126`) | A cue file's `cue.edn` is the clip copy makes, so reading one runs the same checks (known type, parts hold, keyframes filled, no timeline). |
| `chains/fresh-ids`, used by `handle-grid-paste-cell` (`events/handlers/grid.clj:93`) | A dropped cue gets new ids, exactly as a paste does. |
| `ser/save-to-zip!`, `load-from-zip`, `member-bytes` (`state/serialization.clj:30,141,124`) | A cue file is a small zip, read and written the way a show is. |
| `ilda-files/zip-member`, `read-members`, `admit!` (`state/ilda_files.clj:118,123,26`), `ilda-store/bytes-of` (`animation/ilda_store.clj:47`), `persistent/referenced-ilda` (`persistent.clj:357`) | A cue file carries the ILDA bytes it plays: written from the store, checked by sha and admitted on read. |
| `async/submit!` (`events/effects/async.clj:61`), as in `effect-ilda-read` (`events/core.clj:555`) | The three new file effects run on the pool and dispatch their result. |
| `rig-store/write-text!` (`rig_store.clj:119`), `recent-file/read-file` (`recent_file.clj:38`) | `places.edn` is written and read the way `recent.edn` is. |
| `:fx/show-file-chooser` `:mode :directory` (`core.clj:760`, `:504`) | Places' "Add Folder…". |
| `:system/open-folder` (`core.clj:767`) | "Show in Finder/Explorer" on a folder. |
| `start-drag!`, `has-payload?`, `read-payload` (`drag_drop_cell.clj`) | A new drag type, `:browser-file` with `{:path}`. A cell gains it as a second accepted type, and a folder row accepts `:grid-cell`. |
| `:file/open-result` (`events/handlers/menu.clj:456`) | A double-click on a show zip opens it, unsaved-changes prompt included. |
| `[:grid :column-targets]` (`domains.clj:124`) | Unchanged. A column's zone covers every row, including new ones. |

## 4. Changes per namespace

**P1: the grid grows**
- `state.extractors` (`extractors.clj:42`): `grid-size` is **derived**: `[8 (rows-for cue-chains)]`. **NEW** `rows-for`: the last row holding a cue + 2, at least 4 and at most 26. **NEW** `effects-grid-size`: `[8 4]`, fixed (Q2).
- `state.domains` (`:17-18,122,233,473`): delete `:size` from `grid`, delete `[:config :grid]`, and drop `:size` from the `[:grid]` document path. `history.clj:317` loses its restore line.
- `subs` (`:47`): `grid-size` subscribes over `[:chains :cue-chains]`. **NEW** `effects-grid-size`.
- `views.components.grid-tab`: `generic-grid-tab` (`:156`) takes a **NEW** `:size-sub` prop, so the Effects tab passes `subs/effects-grid-size`. `cell-size` (`:24`) sizes the cells for at most 4 rows, so at 4 rows the grid looks as it does today. `grid-area` (`:137`) sits in a vertical `:scroll-pane` (id `grid-scroll`). Row letters scroll with the rows.
- `vibes.reactions/first-empty-effect-cell` (`:126`) reads `effects-grid-size`. `handlers/vibes.clj:180` passes the derived `grid-size`.

**P2: cue files**
- `state.cue-file` (**NEW**, pure plus file I/O like `recent_file`). It has to be NEW because no namespace writes one cue on its own, and `persistent` is about whole shows.
  - `cue-files [cell name]` → `{"cue.edn" clip}` plus `{:ilda {sha name}}`.
  - `write! [path cell]` → `{:path}` or `{:error}`. It writes the zip with the ILDA bytes and refuses, with `save-problem`'s wording, when it's missing some.
  - `read [path]` → `{:cell :name}` or `{:error}`. It checks the clip with `clipboard/<-system-text` and admits the ILDA files.
  - `unique-path [folder name]` → `"Tunnel 2.lscue"` when `Tunnel.lscue` exists.
- `events.core`: **NEW** effects `:cue-file/write` and `:cue-file/read` (pool, `async/submit!`).
- `events.handlers.grid`: **NEW** `:grid/load-cue-file` `{:path :col :row}` → `:cue-file/read` → **NEW** `:grid/cue-file-read` `{:col :row :cell | :error}`, which writes the cell with fresh ids (undoable, like paste). **NEW** `:grid/save-cue-file` `{:col :row :folder}` → `:cue-file/write` → **NEW** `:grid/cue-file-saved` (a notice, plus a re-list of that folder).
- `views.components.grid-cell`: the cell menu gains **Save to Project Folder** (enabled when the show has a file).

**P3: the browser**
- `state.places-file` (**NEW**, mirrors `recent_file`): `places.edn` beside `recent.edn`, `{:folders ["/abs/path" …]}`. `read-file`, `pin`, `unpin` (pure) and `write!` (through `rig-store/write-text!`).
- `state.domains`: **NEW** `places` defstate `{:path nil :folders []}`, shaped like `recent` (`:458`).
- `app` (`start!` `app.clj:174`): sets `[:places :path]` and reads the folders, as it does for `recent`. `start-test!` (`:300`) leaves the path nil.
- `events.core`: **NEW** effects `:browser/list` (lists one folder, not its subfolders: folders, `.lscue`, `.ild` and `.zip` only, sorted folders first then by name) and `:places/write`.
- `events.handlers.browser` (**NEW**, routed in `events/handlers.clj`): `:browser/toggle`, `:browser/expand`, `:browser/collapse`, `:browser/refresh`, `:browser/listed`, `:browser/pin` (chooser) → `:browser/pinned`, `:browser/unpin`, `:browser/open` (double-click: a show `.zip` → `:file/open-result`, a folder → expand).
- `views.components.cue-browser` (**NEW**): a tree of rows built from `[:ui :browser :listings]`. It's a plain `:v-box` of rows, not a JavaFX `TreeView`, so each row's drag and drop matches the grid's. A file row starts a `:browser-file` drag, and a folder row accepts `:grid-cell`.
- `views.tabs.grid` (`:18`): the browser goes left of the grid, shown while `[:ui :browser :open?]` is true, with a toggle in `header-extra` (id `cue-browser-toggle`).
- `views.components.grid-cell` (`:269`): the cell also accepts `:browser-file`. An `.lscue` drop dispatches `:grid/load-cue-file`. An `.ild` drop dispatches `:ilda/read`, whose `:then` makes a one-item cue at that cell. That's a **NEW** handler `:grid/ilda-dropped`, which reuses `handlers/ilda.clj` `handle-imported`'s refusal notices.

**P4 (Q4): inside other shows.** A `.zip` row expands into its grid's cues, read by `persistent/read-project` (`:377`) on the pool, and they drag in like `.lscue` files. The design is only sketched here, and gets written in full once P3 lands.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:grid :size]` | deleted (derived) | none | none |
| `[:chains :cue-chains [c r]]` from a drop | document | `:grid/cue-file-read`, `:grid/ilda-dropped` | yes, like paste |
| `[:ui :browser :open?]` (default true) | UI session | `:browser/toggle` | no |
| `[:ui :browser :expanded]` `#{path}` | UI session | `:browser/expand`, `:collapse` | no |
| `[:ui :browser :listings path]` `{:entries :request}` | UI session | `:browser/listed` | no |
| `[:ui :browser :request]` counter | UI session | each handler that lists | no |
| `[:places :path]` | runtime (like `[:recent :path]`) | `app/start!` | no |
| `[:places :folders]` | runtime, mirrors `places.edn` | `:browser/pinned`, `:browser/unpin` | no |
| `places.edn` | machine file | `:places/write` | no |
| This Project folder | derived: the parent of `[:project :current-file]` (Q1) | none | none |

`:browser/listed` carries the `:request` it was made with. It's ignored unless that request is still the newest one for its path, so an old listing that comes back late never replaces a newer one. A folder is re-listed when it's expanded, on Refresh, when the show's file changes (This Project) and after a cue is saved into it. There's no file watcher (§9).

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:grid/load-cue-file` | NEW | grid cell drop, `grid_cell.clj:269` | yes |
| `:grid/cue-file-read` | NEW | `:cue-file/read` result | yes |
| `:grid/save-cue-file` | NEW | cell menu; folder-row drop | yes |
| `:grid/ilda-dropped` | NEW | `:ilda/read` result (`core.clj:555`) | yes |
| `:browser/*` (§4 P3) | NEW | `cue-browser` rows, the toggle | yes |
| `:cue-file/read`, `:cue-file/write`, `:browser/list`, `:places/write` | NEW effects | the handlers above | effects |
| `:ilda/read`, `:fx/show-file-chooser`, `:system/open-folder` | exist (`core.clj:762,760,767`) | the handlers above | effects |
| `:file/open-result` | exists (`menu.clj:456`) | `:browser/open` on a `.zip` | yes |

## 7. Data examples and invariants

**Row count** (`rows-for`; cells listed as `[col row]`):

| cue cells | rows |
|---|---|
| none | 4 |
| `[0 0]` … `[7 0]` | 4 |
| `[3 3]` | 5 |
| `[0 9]` | 11 |
| `[0 25]` | 26 |
| a timeline show key, `#uuid "…"` | 4 (it's not a cell) |

**A cue file** `Tunnel.lscue` is a zip:
```
cue.edn            {:type :cue-chain :name "Tunnel" :data {:items [{:type :preset :preset-id :circle …}]}}
ilda/<sha>.ild     the bytes of each ILDA file its items play
```

**A listing:**
```clojure
{:event/type :browser/listed :path "/Users/z/Shows/Club" :request 7
 :entries [{:name "Loops" :kind :folder :path "/Users/z/Shows/Club/Loops"}
           {:name "Tunnel.lscue" :kind :cue :path "…"}
           {:name "logo.ild" :kind :ilda :path "…"}
           {:name "Club.zip" :kind :show :path "…"}]}
```

**Drops:**

| drop | on | result |
|---|---|---|
| `Tunnel.lscue` | empty `[2 4]` (the empty bottom row) | `[2 4]` holds the cue with fresh ids, and the grid becomes 6 rows |
| `Tunnel.lscue` | filled `[0 0]` | Q3 ★: replaced, and ⌘Z brings the old cue back |
| `logo.ild` | `[1 1]` | a cue with one `:ilda` item that plays it |
| an `.lscue` holding a timeline | any cell | refused, with the paste notice: "Timeline shows live in the Shows tab…" |
| cell `[0 0]` "Tunnel" | the folder Club, which already has a Tunnel | `Club/Tunnel 2.lscue` |

**Invariants:**
- A drop never changes a cell's `[col row]` key, the trigger map or the vibes.
- `rows-for` is between 4 and 26 and is always more than the last filled row (there's always an empty bottom row, unless the grid is at 26).
- Reading a cue file never runs code: it's EDN through the clipboard's reader.
- An ILDA member whose bytes don't match its sha refuses the whole file.
- Nothing is ever written outside the folder the user chose.
- In test mode, nothing reads or writes `places.edn`.

## 8. Tests

- P1: `laser-show.state.extractors-test/grid-rows-grow-with-content-test` (the table above). `laser-show.vibes.reactions-test/first-empty-effect-cell-ignores-cue-rows-test`. `laser-show.state.document-paths-test` loses `[:grid :size]` on purpose. `laser-show.ui-test.grid-test/grid-grows-and-scrolls-test`: paste into the bottom row, then `ui/wait-for!` a fifth row letter `E` and a scrollable `grid-scroll`.
- P2: first the pin, `laser-show.state.cue-file-test/round-trip-test`: a cell with a preset and an ILDA item, written then read, comes back equal, with the bytes admitted. Then `refuses-bad-sha-test`, `refuses-timeline-test`, `missing-ilda-refuses-write-test`, `unique-path-test`. In `laser-show.events.grid-handlers-test`: `load-cue-file-replaces-undoably-test`.
- P3: `laser-show.state.places-file-test/pin-unpin-round-trip-test`. `laser-show.events.browser-handlers-test/stale-listing-ignored-test`, `this-project-follows-current-file-test`. `laser-show.ui-test.cue-browser-test` (temp folders, `^:os-specific` because of the paths and drag and drop): `drag-cue-file-onto-cell-test`, `drag-cell-into-folder-test`, `pin-folder-test` (chooser mocked), `browser-toggle-test`. Every new control gets an `:id`.

## 9. Out of scope / alternatives considered

- **Pages** (BEYOND): every saved cell would become `[page col row]`, and page switching plus a MIDI bank shift would be needed. That's more concepts and more saved shapes than a browser.
- **A "+ Row" button:** one more control, and the size would have to be saved. A grid that grows by itself needs neither.
- **A file watcher** (`WatchService`): it's a thread, and it behaves differently on each OS. Re-listing on expand, on Refresh and after our own writes covers the use. Maybe later.
- **Files dragged in from Finder or Explorer:** `drag_drop_cell` refuses outside formats on purpose. That's a separate change.
- **A live link to the file** (editing the file updates the cue): a drop copies, as Ableton's does.
- **Tags or search:** later, and they'd apply to the folders.
- Replace or refactor (rule 12): refactor in place. `grid_tab`, `grid_cell` and `drag_drop_cell` gain props, and nothing is regenerated.

## 10. Lanes

One lane per phase, in order (P2's file format is what P3 drags). No parallel lanes.

## 11. Questions for the owner

- **Q1 · What "This Project" shows.** ★ The folder your show's `.zip` is in. Save doesn't change, and an unsaved show says "Save the show to give it a folder". Or: Save As makes a `<Name> Project/` folder holding the zip, as Ableton does. That changes Save and every show's layout on disk. Blocks P3.
- **Q2 · The Effects grid.** ★ Stays 8 × 4, because a show has few effect cells. Or it grows like the cue grid. Blocks P1.
- **Q3 · Dropping a file on a cell that already holds a cue.** ★ It replaces the cue, and ⌘Z undoes it, as paste does today. Or it's refused: only empty cells take a drop. Or the two cues swap places. Blocks P2.
- **Q4 · Browsing inside other shows' zips** (pin your shows folder and drag any old show's cue in). ★ Yes, as P4 after P3 lands. Or never: keep cues you want to reuse as `.lscue` files. Blocks P4.
- **Q5 · The size limit.** ★ 26 rows (A–Z), 208 cues. Or no limit, with rows AA, AB… after Z. Blocks P1.
- **Q6 · What the browser lists.** ★ Only what the app can use: folders, `.lscue`, `.ild` and show `.zip` files. Or every file, with the ones it can't use greyed out. Blocks P3.

Reply all ★, or name the ids you'd change.
