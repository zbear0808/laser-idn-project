# As built: wave 3, `file-menu` lane (F-1 ★, F-4 ★)

**Branch:** `consolidation2/file-menu`, from `086de549`.

## Commits

- `f1f4bbcf` feat(file-menu): File > Open Recent lists recent.edn's ten shows (F-1)
- `92ce773f` feat(help): Save State Debug writes under ~/LaserShowProjects and says where (F-4)
- this note

## What it does

- **F-1.** Opening the File menu (`:on-showing`) sends `:file/recent-refresh`. When the state has a recent.edn (`[:recent :path]`, which only `app/start!` sets), the `:recent/read` effect lists it on a future (`recent-file/shows`: each path with `:there?`, whether the file is on disk now), and `:file/recent-loaded` keeps the list in `[:recent :shows]`. File ▸ Open Recent ▸ (`#menu-open-recent`, items `#menu-open-recent-<i>`) shows each file's name. A missing file is greyed out, and the submenu is greyed out while the list is empty. An item sends `:file/open-recent {:file-path …}`. It waits for a recording and asks about unsaved changes as Open does (the parked request keeps `:file-path`, so Don't Save and Save re-send it with `:force?`), then calls Open's `:project/load`. So a show that won't open, or that went missing after the menu was shown, gets Open's "Could not open <name>" notice, and a show that opens is remembered as Open remembers it.
- **F-4.** `:help/save-state-debug` no longer writes from inside its handler (it used `resolve` to get past the handler ban). It asks for `:debug/save-state {:dir "~/LaserShowProjects/debug-output"}`. The effect calls `state/save-state-debug! dir` (now one argument, the folder) on a future, and `:help/state-debug-saved` shows an `:info` notice, "State saved to <path>", or an `:error` notice, "Could not save the state: <why>".

## Tests (focused, all on mac-arm)

- Red first: `open-recent-handlers-test` had 13 failures (the handlers didn't exist yet); `recent-file-test/shows-test` failed to compile (no such var); `menu-bar-test/open-recent-opens-through-open-test` had 2 errors against the old `title_bar.clj`; `save-state-debug-test` had 3 failures and 1 error (the old handler wrote `debug-output/` in the working directory. I deleted that folder, which `.gitignore` covers).
- Green: `laser-show.state.recent-file-test`, `laser-show.events.open-recent-handlers-test` (NEW), `laser-show.events.save-state-debug-test` (NEW), `laser-show.events.core-test`, `laser-show.events.menu-file-handlers-test` and `laser-show.app-startup-test` (53 tests, 362 assertions). Headless UI: `laser-show.ui-test.menu-bar-test` (9 tests, 45 assertions), which includes the new `open-recent-opens-through-open-test`. That namespace is already `^:os-specific`, and `unimplemented-menu-items-are-gone-test` now lists "Open Recent".
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passes. `laser-show.comments-test` is green.
- Not run: the full unit and UI suites, which the integrator runs.

## Deviations

- **`events/core.clj`** isn't in the lane's Owns column. Both features need a registered effect: `:recent/read` and `:debug/save-state`, each a new private fn plus its docstring line and map entry, and no other line changed. No other wave-3 lane owns the file.
- **`[:recent :shows]`** is written, but it isn't declared in `state/domains.clj`'s `recent` defstate (the input-state lane owns that file). Nothing enforces the declaration. See the request below.
- No folder tooltip on the items (13-features-files suggested one): a JavaFX `MenuItem` has no tooltip. Two shows with the same name in different folders look alike.

## Requests for other lanes

- **input-state** (`state/domains.clj`, the `recent` defstate at `:612`): add the field, and widen the docstring's "where that file is" to "where that file is, and what File > Open Recent lists":
  ```clojure
  :shows {:default []
          :doc "recent.edn's shows as the File menu last read them (recent-file/shows): [{:file-path :there?} …], newest first"}
  ```
- **misc** (`dev/user.clj:313-326`): `state.core/save-state-debug!` now takes the folder. Change the call to
  `((resolve 'laser-show.state.core/save-state-debug!) (str (System/getProperty "user.home") "/LaserShowProjects/debug-output"))`
  and make the docstring say "in ~/LaserShowProjects/debug-output". Until then, the REPL helper throws an arity error when it's called. Nothing calls it when the code loads.

## Left

- The UX review's FR-5 / ER-6 / ER-15 rows and `13-features-files.md` #6 can be marked done once this is merged. Those plan files aren't this lane's.
