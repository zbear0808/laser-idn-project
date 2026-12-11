# Review: shrink review wave 1, L2 events/state

Reviewer, read-only. Tree: `shrink-review/integration` at fff2803a. Scope: the L2 commits (e70782b3…4e69e710, as merged in ac480557) plus the merge fff2803a's effect on L2 files (`app.clj`, `events/**`, `state/**`, `animation/safety.clj`, `backend/output_runtime.clj`'s hook).

**Ran:** kondo on the L2 paths + `document_paths_test` + `menu_handlers_test`: 0 errors, 0 warnings. `clj -M:mac-arm:test -n laser-show.state.document-paths-test` on the merged tree: 4 tests, 35 assertions, green.

## Findings

No blocker and no should-fix.

### nit 1: `write-state!`'s error is wrong for an interrupted thread
`src/laser_show/events/core.clj:1130-1132`. Now that `flush!` returns false on an interrupted thread, `write-state!` throws "not handled within 2000 ms (or this is the event or FX thread)". The real cause is the interrupt. This only affects tests and the REPL: before the change the caller got an `InterruptedException`. Fix: add `:interrupted? (.isInterrupted (Thread/currentThread))` to the ex-data, or word the message to cover it. *Read*

### nit 2: the renderer error log can end in "nil"
`src/laser_show/app.clj:49-51`. `(log/error ex "Error in cljfx renderer:" (ex-data ex))` writes a trailing `nil` when the exception has no data. This is cosmetic. Fix: `(cond-> … )`, or pass the data only when it's there. *Read*

### nit 3: `undoable-roots` hard-codes the `[:config]` exception
`src/laser_show/state/history.clj:156-161`. The `(not= [:config] (:path %))` filter is policy that the table doesn't show. It is correct today: config is checked by `config-changed?` with the prefs keys. The `document-paths` docstring could say that `:config`'s row is read key by key through prefs-config-keys. *Read*

### nit 4: `resolve-ordered-ids` with no `:items-path`
`src/laser_show/events/handlers/list.clj:20-22`. Without an `:items-path`, `(get-in state nil [])` returns the whole state map. No sender reaches this today. I checked all four `list-editor`s: projectors:429, cue_chain_editor:255 and :272 (the owner map, resolved by `with-items-path`), and effect_chain_editor:95. The handler-side `:list/select-item` dispatches are all `:single`, so they never read ids. If you want a guard, use `(when items-path …)`. *Read*

## Checked, no finding

- **`flush!` interrupts.** `events/flush!` and `rig-store/flush!` catch `InterruptedException`, restore the flag and return false. The promise's `deref` with a timeout throws even when the promise is already delivered (AQS checks the flag first), and the docstring matches that. Callers:
  - `stop!` ignores the return value, which is fine.
  - `stop-rig-file!` logs and unlocks.
  - `effect-rig-flush` ignores it.
  - `write-state!` throws (nit 1).
  - With the flag kept set, the later `rig-store/flush!` in `stop!` returns false if its write isn't done, and then unlocks. That matches "runs to its end".
  - The three new tests each fail if the catch is removed.
- **Shutdown hooks as a `defonce` delay.** Both still register once and return the hook. `output_runtime`'s `lock` is still used.
- **Edit table.** Copy, Paste and Clear Cell give the same target as before on each tab: grid, effects, other. Copy alone falls back to the first playing cue. Clear now carries `:time`, which both clear handlers ignore. `edit-cell-commands-test` covers all 14 cases.
- **`:project/mark-clean`.** The only sender (`effect-save-project`) always passes `:file-path`, so dropping the nil branch changes nothing. The effect order `[:state :recent/remember :dispatch]` is kept and tested.
- **`document-paths`.** I checked it against `e842569c`:
  - `persistent-state-mapping`: same files, rows, row order and keys. `select-keys` adds no nil `:keys`.
  - `rig-paths`: same.
  - `document-roots`: same order.
  - `extract-document-state`: same values, with `timing`, `grid` and `zones` partial.
  - The show and rig roots and `rig-chain-domains`: same.
  - New, Open and undo read the same derived values. The pin test is unchanged since 64d64cb8. Master's merge touched none of these files' mappings (`:beat-index` removal only).
- **`safety_guard`.** `guard/projector-name` was deleted, and `rig/projector-name` is byte-identical to it. `readable` is the same code, now public in `safety.clj`. `write-zone`'s `::unreadable` → `nil` is equivalent because `normalize` never returns nil. No limit or stage moved, the safety tests are unchanged versus origin/master, and the `Safety-reviewed:` trailer is present.
- **`for-owner`.** The same guard and log as the three copies it replaces. `missing-owner?` has no outside caller left.
- **Pass-through removals** (projector `case` arm, `cancel`, `group-name`): same dispatch.
- **Docstring trims.** Nothing false introduced. There is no stale reference to `handlers.files`, `chain-ordered-ids` or `guard/projector-name` in src, test, docs or kondo config.
- **Merge fff2803a on L2 files.** Only master's content plus a docstring conflict in `state/core.clj`, resolved correctly.

## Remaining risks

- I did not rerun `history-walk-test` at 200 seeds, or the UI `app-lifecycle-test`. Those belong to the integrator (§8).
- `handle-perform-drop`'s `items-path` fallback is still there, as the as-built note records.

VERDICT: land
