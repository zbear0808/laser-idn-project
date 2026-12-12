# Zone maps removal P3: as built

**Branch:** `zone-maps-removal/p3`, from `a532e940`. A Reroute effect, `{from to}` over refs, on a cue (its Reroute chip) or in an effects-grid cell.

## Commits

| Commit | What |
|---|---|
| `e64240ce` | `zone-remap/ref-table-fn` (public; `permute-fn` is gone, Shift/Swap use it) and `run-reroute [frames params ctx]` → `{:frames :step nil :f}`. It drops entries whose from or to isn't a keyword the ctx's `:known?` accepts, or that map a ref onto itself. When nothing moves it returns the same map (`identical?`) and `:f nil`. |
| `52126550` | `:reroute` is registered in `animation/effects/zone.clj`: `:category :zone`, `:timing :static`, `:scope #{:global}`, `:ui-hints {:renderer :reroute}`, `:run-zones run-reroute`. Its param is `:table`, of the NEW type `:ref-table`, with default `{}` and `:modulatable? false`. `zone-stage-ids` gets `:reroute`. `effects-coverage-test` and `registry-property-test` (`kept-at-default :ref-table`) cover it. |
| `25c27c88` | Test only: a Reroute cell moves every playing cue. |
| `d83f439d` | `refs.clj`: `pattern-params` walks every zone-stage effect. `param-sites` gives a table's keys the role `:table-from` and its values `:table-to`. `rewrite-table` follows §7: renames, clears, the existing entry wins, and an entry that maps onto itself goes. |
| `94b18a8e` | `vibes/library.clj`: `stage-reach` dispatches on the effect id, and `zone-patterns/reroute-reach` (NEW) gives every known to-ref. `audience-cue?` and `audience-fx?` count every to-ref of a Reroute that is on. `place-audience`, `audience-text` and `stage-rows` now say "(Reroute) … out of its table". The zone pattern warnings run for `:zone-pattern` only; before this, a Reroute would have got "needs two places". |
| `3841db4b` | `subs/zone-patterns-in-use?` now counts a cue's `:zone-pattern` only, so the pads don't show for a Reroute alone. The effects grid's Zone bank offers Reroute (`subs-test` updated). |
| `b9c7225d` | Three handler changes. NEW `:zone-patterns/add-cue-reroute {:cue-key}`: it adds an empty Reroute if the cue has none, then opens the effect window with `{:cue-key :effect-id :reroute}`. NEW `:zone-patterns/remove-cue-reroute`. `new-cell` accepts `:style :reroute`. `zone-patterns/with-stage-effect` (NEW) puts a Reroute last and a pattern before the first Reroute; `set-cue-pattern` and step grid `with-first-pattern` use it. `with-first-pattern` now looks for a `:zone-pattern` rather than an empty chain. Both events are blocked by the show lock and have the undo labels "Add Reroute" and "Remove Reroute". |
| `abe46bc5` | `effects/resolve-effect-params`: a param that says `:modulatable? false` is the instance's own value, or its default. No modulator and no keyframe reads it, so a table such as `{:type :sine …}` resolves as itself. |
| `ed0b894c` | UI. `param-ref-table` (rows `#reroute-from-i → #reroute-to-i #reroute-remove-i`, inside `#reroute-table`; `#reroute-add-row` adds the next free place mapped onto itself). `reroute-visual` is the `:reroute` renderer. The effects-cell menu gets "New Reroute cell" (`#new-zone-pattern-reroute`), and a cell's tooltip reads "Reroute: Left → Odd". The Reroute footer chip (`#cue-reroute-chip`) is in both cue editors. The pattern window serves both effects, picked by `:effect-id` in the dialog data and found through `subs/cue-stage-effect` (NEW). This fixes its hard-coded `:effect-path [0]`, and "Edit pattern…" now passes `:effect-id :zone-pattern`. `window-title` is `[what cue-key cue-name]`. There is no keyframe panel for an effect whose params are all `:modulatable? false`. |
| `6362750e` | `open-sweep-test` fixture: a Reroute on cue `[0 1]` and in cell `[1 3]`. Their tables name a gone group, hold a number and hold a text key, and their stage keys are watched. |
| `9e60b118` | Deslop: `without [pred cue]` serves both removals, `reroute-window` is private, `param-ref` uses `place-rows`, and the two chip-text fns are private. |

## Red runs (before the fix)

- `zone-remap-test`: with a stub, 5 failures and 1 error. With the keyword guard removed, `reroute-drops-no-picture-test` failed and shrank the case to `[[:auto/left [:all :auto/left]]]` (a picture went missing).
- `frame-service-test/reroute-cell-moves-every-playing-cue-test`: 5 failures before registration.
- `effects-coverage-test`: 2. `refs-test/reroute-table-rename-and-clear-test`: 12. `library-test/reroute-to-the-crowd-is-audience-test`: 7. `subs-test`: 1. `show-lock-test/locked-reroute-edits-are-refused-test`: 4. `zone-patterns-handlers-test` add-cue-reroute: 10 and more. `step-grid-handlers-test` (Reroute only): 4. `effects-test/reroute-table-resolves-as-itself-test`: 3.
- UI `zone-patterns-test`: the namespace didn't load without the view fns.

## Tests (green at `9e60b118`)

- Unit, one batch: `rig-shows-test` (golden md5 `e53374045857907abf49fa4f5e6ed8c2`, unchanged), `zone-patterns-test`, `registry-property-test`, `whole-map-reads-test`, `zone-remap-test`, `refs-test`, `library-test`, `frame-service-test`, `effects-coverage-test`, `show-lock-test`, `zone-patterns-handlers-test`, `history-walk-test`, `comments-test`, `docs-test`, `persistent-test`, `reactions-test`: 295 tests, 0 failures. Also green: `open-sweep-test`, `subs-test`, `effects-test`, `step-grid-handlers-test`, `rig-file-test`, `zone-groups-handlers-test`, `views.*` (dialogs zone-pattern-editor, zone-patterns-desc, published-effects, applied-controls, step-grid-desc).
- UI headless: `zone-patterns-test` (15), `compact-editors-test`, `dialogs-test`, `step-grid-test`, `main-window-test`, `timeline-editor-test`: 0 failures.
- kondo (`src test scripts`): 0 errors, 0 warnings. The reflection check passes. No safety-stage file changed.

## Deviations

- The event takes `:cue-key`, the playback key, rather than `:cue-id`: there are no cue ids, and `set-cue-pattern` uses `:cue-key`.
- `:zone-patterns/remove-cue-reroute` (NEW) gives the Reroute window its Remove button.
- The chip opens an existing Reroute with `:ui/open-dialog` rather than the add event, so a locked show can still open it.
- A cue's Reroute always goes after its pattern (`with-stage-effect`).
- I gated the keyframe panel and made `resolve-effect-params` ignore keyframes and modulators for a fixed param. Without this, keyframes would still switch tables step-wise.
- `ref-table-fn` is public, as the brief asked, but only its own namespace calls it (callgraph reports it as internal).
- `timeline/recording.clj`'s "moves its pictures with a zone pattern" refusal now also covers a show with a Reroute. That is tighter, and its wording is unchanged.

## Left

- The integrator runs `REROUTE_FUZZ_SEEDS=200` and the contact sheets: a Reroute cell on the Left/Right and Odd/Even rigs (§8). Only the default seed was run here.
- P4: the docs.
