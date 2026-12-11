# Wave 1 review: quality lens (quality-review skill, whole shrink diff)

Read at `fff2803a` (shrink-review/integration), diff `origin/master...HEAD` (merge base = origin/master tip `2ac2f5d8`, so the diff is the shrink changes plus the merge resolution).

**Verdict: land.** I found no blocker. The two should-fixes are small and can go in wave 2 (L4 owns `src/**`) or in one follow-up commit.

## Checks run

- kondo on every touched src/test file: 0 errors, 0 warnings. There is 1 info, `document_paths_test.clj:102`, a redundant `boolean`. *Ran*
- `clj -M:mac-arm:test -n laser-show.output.driver-test`: 21 tests, 0 failures, including `reload-keeps-addon-drivers-test`. *Ran*
- I grepped the whole tree for the removed APIs (`fragmentation`, `:target-mtu`, `show-target-explain`, `cue-target-explain`, `guard/projector-name`, `handlers.files`, `ex/chain-items`, `:on-scroll`/`:on-exit` on `interactive-canvas`, `on-start-edit`, the public `fit-window-to-content!`). Nothing refers to them any more, apart from one stale test name (nit 5). *Ran*
- I grepped `src`, `test`, `dev` and `resources` for each of the 22 deleted CSS classes: no view or test names any of them. *Ran*
- I checked `history`'s roots, keys, show and rig roots and rig-chain domains, and `persistent-state-mapping`, against the old literals. They are equal, and `document_paths_test` pins them. *Read*

## should-fix

1. **`views/dialogs/timeline_cue_editor.clj:49`: a copy the diff created** (check 2). `start-rename` is `{:event/type :ui/update-dialog-data :dialog-id :timeline-cue-editor :editing-name? true}`. `inline-edit-text` now builds the same event privately (`inline_edit.clj:51`). Before the diff, this one def served both the double-click and the "Rename show…" menu item. Now the two copies agree, but they can drift.
   - Fix: a public `inline-edit/start-edit [dialog-id]` (or `editing-event [dialog-id on?]`), used by `inline-edit-text` and by the menu item. *Read*

2. **`state/rig_file.clj:29`: `merged-paths #{[:rig]}` restates the table's `:merge-defaults?`** (check 2). The new `domains/document-paths` docstring says it is "the one place a saved path is named". But `rig_file` still names `[:rig]` itself.
   - Its merge is shallow `merge` (`:479`), while `persistent/replace-at-path` merges one level deeper.
   - No behaviour differs today, because the `:rig` defaults are flat. The code predates the diff.
   - Fix: derive it as `(filter :merge-defaults?)` over the `:rig` rows, and share the one merge fn. Otherwise make it a wave-2 plan item. *Read*

## nits

1. `views/components/parameter_controls.clj:169-170, 220-221, 376-383, 425-426`: after the `param-row` rewrite, each control map's first key sits one column left of the rest. *Read*
2. `views/tabs/projectors.clj:465, :565`: `(rig/projector-name {:projectors {projector-id projector}} projector-id)` builds a fake state map. `subs.clj` has 5 older sites with the same idiom.
   - Fix (plan item): a `rig/display-name [projector id]` that `projector-name` calls. *Read*
3. `state/domains.clj:647` `differs?` and `views/keys.clj` `lineage`/`on-divider?` are placed for convenience: a generic predicate in the defaults namespace, and a node walk in the key-ownership namespace. The plan chose `keys/lineage`, so no action is needed. *Read*
4. `app.clj:51`: `(log/error ex "…" (ex-data ex))` logs a trailing `nil` for an exception without data. *Read*
5. `test/laser_show/subs_test.clj:858`: `show-target-explain-has-no-column-test` names the deleted sub. *Read*
6. `test/laser_show/ui_test/app_lifecycle_test.clj` (new test): it reads the private `@@#'events/*dispatch-fn` (check 8). This is the only such reach in that file. *Read*
7. `as-built-views.md:29` says `common/triggers-button`. The code, after the merge resolution, is `controls-button`. *Read*

## Checks that came out clean or don't apply

- **Check 1, files over 1,000 lines:** the diff takes no file past 1,000 lines. `events/core.clj` was already over: 1128 → 1133, because of `flush!`'s interrupt catch. `subs.clj` was already over and shrank: 2748 → 2739.
- **Check 3, `or` defaults:** none added. Every `(or …)` on a `+` line is moved code. `discovery/scan` lost its `:or` (as planned), and nothing passes `:timeout-ms`. The MTC chips' `(or state :stopped)` is safe to drop, because `domains.clj:544` defaults `:state :stopped` and `mtc/status` always sets it.
- **Check 5, decide-and-act:** `menu/edit-target` (data) plus `handle-edit-cell` (apply) is the right split, and the test is its table. `chain-helpers/for-owner` is one guard.
- **Check 7, pass-throughs:** the pass-throughs are removed (`handle-reviewed-zone-edit` ×4, the cancel wrappers, `group-name`, `files.clj`). `switch_pad` has two callers per fn, and `strip`'s `flow?` is used both ways.
- **Check 9, slop:** no `;` comments, and no private docstrings added (`valid!`, `pad-switch`, `key-column`, `param-row` and `fit-window-to-content!` have none). The Parameters/Returns trims keep units and ranges.

### Copies removed, grouped

- Label cell ×3
- `projector-name` ×2 (into `rig`)
- `readable` ×3 (into `safety`)
- `differs?` ×2
- `state-text`/bar item/large/strip/row ×2 (into `switch_pad`)
- Parent walks ×11
- One-selected derivation ×3
- Close and Controls buttons
- `-sized` wrappers ×2
- `missing-owner?` guard ×3
- Edit copy/paste/clear ×3

### Merge resolution `fff2803a`

- It takes master's `status_bar.clj`, which already holds its items as a table (`frame-stat-items`). That supersedes L3's item 5 status-bar part, and the merge message says so.
- `inline-edit` keeps `:dialog-id` together with master's `:id` and `:context-menu`.
