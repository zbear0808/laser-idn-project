# Quality review: cue-browser/p3 (HEAD e0f3ea08) vs origin/master

Reviewer: quality-review + deslop lists over `git diff origin/master...HEAD -- src test resources docs`.
Ran: kondo on every touched src/test file with `:unused-binding` on (0 errors, 0 warnings). Everything else Read.

## Findings, most severe first

1. **should-fix (small bug)** `src/laser_show/events/handlers/browser.clj:66-68` handle-pinned. It opens and lists `(peek folders)`, but `places-file/pin` returns `folders` unchanged when the folder is already pinned. So pinning a folder again, when it isn't the last one, opens and lists the *last* place, not the one picked. Fix: have `pin` return the normalized path, or make `places-file/absolute` public and expand that path. Add a case to `browser-handlers-test/pin-writes-places-only-with-a-file-test`. Read.

2. **should-fix, copy (check 2)** `src/laser_show/state/places_file.clj:14-68` vs `state/recent_file.clj:23-87`. `default-path` (JVM property, else `default-projects-dir`/name), `read-file` (exists? → edn → map with a vector of strings, else [] and a log line), the private `absolute`, and `write!` (`write-text!` through `<path>.<uuid>.tmp`, `{:at}`/`{:error}`) are the same code with the key and the words changed. A third machine file would copy it again. Fix: one helper for a machine file, e.g. `rig-store` or a new `state.machine-file` with `(default-path prop file)`, `(read-strings path k what)`, `(write-doc! path doc header)`. The two namespaces keep only `remember` / `pin` / `unpin`. They agree today. Read.

3. **should-fix, copy (check 2)** `src/laser_show/state/cue_file.clj:107-114` (`write!`'s `missing` and its message) re-derives `persistent/save-problem` (`state/persistent.clj:398-408`): same `bytes-of`, same sorted missing names, same "not read in this session; import it/them again, or delete those clips". `save-problem` already accepts any map (`(when (map? files) (referenced-ilda files))`), so `(when-let [p (persistent/save-problem cell)] {:error (str name " can't be saved: " p ".")})` gives one wording, and no require cycle (places_file already requires persistent). Read.

4. **should-fix, copies in drag and drop (check 2)**
   - `views/components/cue_browser.clj:29-30` `cell-payload?` is `drag_drop_cell.clj:34-35` `cell-coords?` (private there).
   - `cue_browser.clj:77-80` `drop-cell-over` is `(dd/make-drag-over-handler {:drag-type :grid-cell})`, identical.
   - `cue_browser.clj:82-88` `drop-cell-into` and `grid_cell.clj:61-70` `file-drag-dropped` both repeat read-payload → dispatch → setDropCompleted true/false → consume, as `dd/make-drag-dropped-handler` does. `grid_cell.clj:53-59` `file-drag-over` copies the over-handler with COPY.

   The plan's §3 said a cell gains `:browser-file` "as a second accepted type". What was built instead is wrappers chained in front of dd's handlers. Fix: `dd/make-drag-over-handler` takes `{:drag-types {type mode}}`, plus one `dd/make-drop-handler {:drag-type :valid? :on-payload}` and a public `cell-coords?`. Read.

5. **should-fix, feature logic in a shared path (check 6)** `views/components/grid_tab.clj:88` `(range ex/max-cue-rows)`. The generic grid (the Effects tab and both vibe pickers use it too) always builds 26 row slots, and makes a view require `state.extractors` for one cue-grid constant. The effects grid is fixed at 4 rows, so it carries 22 empty slots. Fix: a `:max-rows` prop next to `:size-sub` (the cue grid passes `ex/max-cue-rows`, effects 4), or let the size sub return it. Read.

6. **should-fix, copy that disagrees (check 2)** `state/extractors.clj:50` is a third cell-key predicate `(and (vector? k) (= 2 (count k)) (nat-int? (nth k 1)))`. The others are `timeline/shows.clj:26` `grid-cell?` (`int?` both) and `persistent.clj:63` (`integer?`). They disagree on negative and non-long keys, harmlessly today. `shows` requires `extractors`, so it can't call `shows/grid-cell?` (cycle). Move the one predicate down (extractors or `animation/chains`) and have the others call it. Read.

7. **nit, coupling** `grid_cell.clj:15,56,64`. The grid cell requires the browser panel's namespace for `drag-type`/`file-payload?`. Put the `:browser-file` type and its validator in `drag_drop_cell` (beside `:grid-cell`), so a cell doesn't depend on the panel. Read.

8. **nit, finer subscription** `views/tabs/grid.clj:33` and `cue_browser.clj:208` read `:open?` from `subs/browser`, the whole `[:ui :browser]` map. Every listing or expand re-runs the grid tab's fn and the toggle. Add `subs/browser-open?`. Read.

9. **nit, repeated reader** `cue_file.clj:147-151` (`read-file`) and `:171-176` (`cue-entry?`) both do length check → slurp → `cue-of`. Make it one private `read-cue-text`. Read.

10. **nit, literals and paths** `"Cue"` is written twice (`cue_file.clj:32,37`): make it a def. `handlers/grid.clj:135-147` builds `java.io.File.` three times to get a name, a folder name and a parent. `write!` could return `:folder`, or one helper could do it. Read.

11. **nit, dead or too public** `cue_file.clj:23 extension` and `:27 cue-name` are public but only `cue_file` calls them: make them private. `extractors/effects-grid-size` is a zero-arg fn returning a constant: make it a def. Read.

12. **nit, docstrings** `cue_file.clj` `list-folder` docstring is 4 lines. The `grid_tab.clj` ns docstring's added sentence explains how cljfx re-sets children (the reason for the slots). That belongs in the plan's as-built note (it's already there), not in the docstring. Read.

13. **nit, tests** `ui_test/cue_browser_test.clj` `browser-toggle-test` is tagged `^:os-specific` but checks nothing OS-dependent, so every OS runs it on each push for no gain. The drag tests' tags are fair. `browser_handlers_test.clj` `this-project-follows-current-file-test` tests `ex/project-folder` and belongs in `extractors_test`. Read.

## Checks that don't apply or came up clean
- No file is taken past 1,000 lines. `subs.clj` was already 2,260 (+22). `events/core.clj` is 939.
- No `or` defaults, no `:or`, no `;` comments, no private docstrings. No hand-made finite checks: places.edn and cue files carry no numbers outside the clipboard reader.
- Dependency direction is clean: `vibes/reactions` → `state.extractors` is an existing pattern. No handler requires a view.
- The four new effects in `events/core.clj` copy the existing `async/submit!` shape. This is an effect registry, so per the skill it's not flagged.
- `System/getProperty "user.home"` in handle-pin matches four existing handlers.

## Copies, grouped
- Machine-file I/O: places_file ↔ recent_file (finding 2).
- Missing ILDA bytes: cue_file/write! ↔ persistent/save-problem (3).
- Drag over/drop and cell payload: cue_browser ↔ grid_cell ↔ drag_drop_cell (4).
- Cell-key predicate: extractors ↔ shows ↔ persistent (6).
- Cue-text read: cue_file read-file ↔ cue-entry? (9).

VERDICT: fix-first (finding 1 is a small real bug; 2–5 are structural should-fixes for the integrator or a deslop pass)
