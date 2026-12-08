# 13 Feature hunt: files and persistence

**Status:** Review (2026-12-08)   **Read at:** `950c4b1b` (master `ac381033`), branch `consolidation-review/review`
**Lens:** saved files, the zip reader and writer, clipboard, import/export, rekordbox, the ILDA plan, the File menu against every file operation the code supports, and Save's atomic move (02 F11).
**Method:** *Read* `state/{serialization,persistent,rig_file,rig_store,recent_file,clipboard,migration}.clj`, `views/components/title_bar.clj`, `events/handlers/{menu,files,rig,rekordbox_import}.clj`. *Ran* `rg` for every public var of those namespaces (src, dev, test). *Ran* a keyword pass over every `case` branch of `menu`, `files`, `rig`, `rig_autosave` and `rekordbox_import`: each event has a sender (a view, or an effect's `:on-result` in its own file). *Ran* `git log -S` / `git show` on `81543135`, `0c28982f` and `ade690a6`, and read `ilda-import/i1`'s plan. No tests run.

## 1. Summary

The zip code the owner asked about is not an unfinished import: the non-strict `load-from-zip` was the old **Open**, which `0c28982f` replaced with the strict reader. File > Export was a TODO stub that never got an exporter, and Save As plus the show zip cover it. Neither needs UI. One real half-built feature is here, **File > Open Recent**: `recent.edn` keeps 10 shows, but only the first is ever read. One row in the dead-code plan is wrong: **`save-state-debug!` ships**, behind Help > Save State Debug…, so D3's "move it to `dev/user.clj`" would break a menu item.

## 2. Table

| # | Candidate | Verdict | Evidence | Effort |
|---|---|---|---|---|
| 1 | Non-strict `load-from-zip` (`serialization.clj:198-221`), `:if-not-found`, `:on-error` | **superseded** | Its only src caller passes `:strict? true` (`persistent.clj:433`). In `0c28982f` (2026-11-23) Open went from `(ser/load-from-zip zip-path)` to the strict read. 13 of the 14 test calls use the lax path on zips that `write-project!` made. It reads the same show zip, so it imports nothing new. No plan asks for a lenient Open (`rg`) | delete (02 F3), S |
| 2 | `deserialize`'s `:on-error`/`:default` (`:31-59`) | **dead** | Its one src caller is `clipboard.clj:119`, with `:silent? true` inside its own `try` | delete (02 F3), S |
| 3 | `save-to-zip!`'s `ensure-parent-dirs!` (`:61-65`, `:79`) | **dead** | The one caller creates the folder first (`persistent.clj:466`) | delete (02 F3), S |
| 4 | File > Export…, `subs/project-file :106`, `ex/project-file :172` | **superseded** | The handler was `"TODO: Implement export dialog"` returning state (`git show 81543135`). The dialog-shell plan 02 §9 said "remove the item until an exporter exists". No exporter was ever written. What covers it: Save As (`title_bar.clj:73-76`); `project-status` carries `:file` (`subs.clj:565`); `default-show/export!` (dev) | delete, S |
| 5 | `state.core/save-state-debug!` (`core.clj:297`) | **live (misfiled)** | Help > **Save State Debug…** is in every build (`title_bar.clj:211-213`, outside `when dev-mode?`). It goes to `menu.clj:443-448` through `resolve`, which hides it from the call graph. tech-debt/02 (`02-pure-handlers.md:108,162,226`) plans a `:dev/save-state` effect that calls it. UX 09:174 flags the item in release builds | keep. D3 must not move it |
| 6 | Open Recent: `recent.edn`'s list (`recent_file.clj:23` `max-projects` 10, `remember :64`) | **finish** | Only `(first (:projects …))` is read (`app.clj:168`). Default-project Q5 (a), "not now", was chosen 2026-12-04. UX asks for it: FR-5 (`01-first-run.md:237`), ER-6 (`08-errors-recovery.md:261`), T7 / row 6 "next candidate" (`00-overview.md:71`) | M |
| 7 | Save's atomic move (`persistent.clj:443-445`) vs `rig_store/move-into-place! :134-141` | **not a feature**: fold | The staged file is a sibling (`:438-441`), so `AtomicMoveNotSupportedException` needs an odd mount (SMB/FUSE). It fails safe: the old show stays, and Save reports it failed. Calling `move-into-place!` makes it like the rig and recent files (−2 lines) | S (02 F11) |
| 8 | `persistent/default-show-files`, `machine-config-keys` (`:407-421`) | keep (dev) | `dev/laser_show/default_show.clj:35` `export!`. The default-project plan says it is dev-only by design. No plan asks for a user "save as default show" | keep list (D0) |
| 9 | rekordbox import (USB pdb + OneLibrary, XML) | live | File menu `title_bar.clj:80-83`. Every `:rekordbox-import/*` event has a sender. No rows in `dead-vars.tsv` or `callgraph/dead.tsv` | — |
| 10 | Clipboard, rig file/store, migration | live | Every public var has a src caller (*Ran* rg), except `zones-z2` and `owned-paths`, which are already in D1. The rig report dialog sends every `:rig/*` event | — |
| 11 | ILDA import (`ilda-import/i1`, docs only, Proposed) | not built yet | Its I2 builds on the **strict** side: `entry-bytes` (made public), `load-strict`, `save-to-zip!` with binary members, and `write-project!`'s verify step. Its citations (`serialization.clj:222/293/309`, from `39169412`, 391 lines) are already stale: the file has 221 lines | — |

## 3. Finish

- **Open Recent (M).** On stage, you would switch between set files (opener, headliner, a backup show) from File ▸ Open Recent ▸ instead of browsing the file chooser. The data has been written since `d5d273e3`.
  - (a) ★ A submenu of the 10 names (with the folder as a tooltip). Each item sends `:file/open-result {:file-path …}`, so it gets Open's unsaved-changes question and failure notice. A missing file is greyed out. It needs a `recent` sub fed from the effect that writes the file, a TestFX test and `^:os-specific`.
  - (b) Leave it as Q5 said, "not now". Either way, `recent-file/read-file`, `remember` and `max-projects` stay.

- **Owner question, not a finish: Save State Debug… (S).** Users can see it today. It writes `debug-output/` relative to the working directory, from a handler that does I/O.
  - (a) ★ Keep it for users as a support dump, and do tech-debt/02's `:dev/save-state` effect.
  - (b) Move it inside `when dev-mode?`, then do D3's move.

## 4. The deletion lanes must NOT delete yet

- `state.core/save-state-debug!` and the `:help/save-state-debug` branch. Fix `10-dead-state-subs.md:33` (class E "only dev/user.clj") and `12-dead-code-plan.md:128` (D3).
- `recent-file/read-file`, `remember`, `max-projects`, and the `:projects` list shape.
- `serialization/entry-bytes`, `load-strict`, `read-edn-member`, `save-to-zip!` itself, and `:fx/show-file-chooser`: ILDA I2 builds on them. F3 should land before I2, and I2 then re-cites its lines.
- `default-show-files` and `machine-config-keys` go on the dev keep list.
