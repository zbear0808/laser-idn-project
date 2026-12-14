# As built: lane B params (P-6)

**Branch:** `ui-bugs/params` from `ui-bugs/integration` (bebd2359). Not merged; the integrator merges.

## Commits
- `12169ef6` chain: `:chain/edit-ref-list` edits the place list the effect has now
- `0bd7e7cf` parameter controls: the place list sends ops, not lists
- `d4c653a8` chain: edit-ref-list's docstring in three lines (comments-test)
- `84662655` refactor: deslop ui-bugs/params

## What changed
- `events/handlers/chain/params.clj`: `handle-edit-ref-list` (routed in `chain/core.clj` beside `:chain/edit-ref-table`) applies one op to the list in state: `{:op :remove :ref r}`, `{:op :toggle :ref r}`, `{:op :set-pair :index 0|1 :ref r}`. A missing or bad list reads as the param's default, the same way the view reads it. A ref that isn't a keyword, or an op it doesn't know, changes nothing.
- `views/components/parameter_controls.clj` `param-ref-list`: ×, + and the Swap pair pickers send `:chain/edit-ref-list` event maps. `ref-menu-items` and `place-picker` take a target → `:on-action` fn, so the Reroute table's pickers send their `:chain/edit-ref-table` maps directly too (`edit!` is gone). All ids are unchanged.

## Tests
- Red: `edit-ref-list-reads-the-current-list-test` (`zone-patterns-handlers-test`) had 5 failures (unknown chain event). Green after `12169ef6`.
- Red: `place-list-sends-ops-not-lists-test` (`parameter-controls-test`, desc render) had 4 failures (each `:on-action` was a fn). Green after `0bd7e7cf`.
- Green: `-n laser-show.ui-test.zone-patterns-test` headless (16 tests, 107 assertions); `child-context-retention-test`; `comments-test`; kondo on `src test scripts` at warning level, with 0 findings. There was no reflection check: no type-hinted dir was touched.

## Deviations
- **`:remove` is by ref, not `:index`** (03 proposed `:index`). Each place in a list is distinct, and two × clicks from one render with indices 0 and 1 would take out the 1st and 3rd places. Removing by ref lands both clicks correctly.
- **`param-ref` (a single `:ref`) still dispatches from a closure.** It sends the ref that was picked, which is typed input, not a list worked out from the render, so it isn't the stale case. `:chain/update-param` prefers `:fx/event` over `:value`, so a plain event map would write the ActionEvent.
- **`target-control/menu-items` is not reused**, and `ref-menu-items` stays. Using `menu-items` would add " · audience" to the pattern menus' group rows (a visible change) and needs a handler that reads `:target`. That is 03's consolidation (Phase 2).

## Left
- The handler's private `ref-list` copies the view's `refs-of`, and both write the pair default `[:auto/left :auto/right]`. A view can't require a handler, so the one home for both is `routing/zone_patterns.clj` (not this lane's file). That fits P-7.
- There is no undo label: the generated one reads "Edit ref list". See the request in the reply.
