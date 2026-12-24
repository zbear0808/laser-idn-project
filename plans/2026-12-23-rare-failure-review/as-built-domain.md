# As built: the domain lane (04, without F10 and F11)

**Branch:** `rare-failure-review/domain`, from `81e91e9e`. `verify-4-events-domain.md` was followed wherever it differs from the area report. Wave 4 changed none of these tests' reasoning.

**Size:** tests −933 +139 (14 files), src −28 +19 (`vibes/refs.clj` only).

## Per finding

| Finding | Commit | Done | Red run |
|---|---|---|---|
| F1 | `5b7f2c57` | Four tests fold into `chain_helpers_test/an-edits-effect-is-found-where-it-is-now-test` (14 rows). The modulator's "parameter gone" rows stay as `a-field-patch-of-a-gone-parameter-does-nothing-test` | The resolver answering a place, `[0]`: all 14 rows |
| F2 | `4635ceee`, `577d82fd` | Five tests cut, two shrunk. The held flash's guard and its unit tests stay. `restore-fx` drops the cells that are gone; `restored` and `restored-cell` are deleted | Held flash, refusal and held key each left alone: their `refs_test` row. Flash out of `fx-owners`: `snapshot-keeps-who-owns-…` |
| F3 | `f870e2d9` | One cut. The other keeps its registered-effect half and is now `a-learn-ends-with-its-listener-and-its-waiter-test`. `with-learn-ids` and its four ids are gone | not a fold |
| F4 | `dad31359` | Two cut, two shrunk. The paste test is now `a-paste-asks-the-os-clipboard-for-its-own-cue-test` | not a fold |
| F5 | `0f153afb` | Two tests become one with two rows, `:chain/set-items` and `:keyframe/add` | `for-owner` off in each router: that router's row |
| F6 | `3595fbdb` | Five tests become one table: 4 sources, each rebound and cleared | A release playing the key's binding now: all 8 rows |
| F7 | `4e2bbb8e` | Cut, with its three helpers. The guard (`moved?`) has no test now | not a fold |
| F8 | `4ff68303` | Test rows only; `ui.clj` untouched; `Safety-reviewed` trailer on the commit. `a-forged-safety-question-widens-no-zone-test` is untouched | Guard off: 8 assertions of the kept safety test. The combo's value dropped: the kept combo test |
| F9 | `d3091b93` | Cut, with helpers `completed` and `piped` | not a fold |
| F12 | `b57d68d6` | One cut; the empty-pool half and the lost-release branch stay | `holds?` without its pulse clause: the empty-pool test. `still-plays?` without the run: the lost-release branch |
| F13 | `a3f4309e` | Two cut | not a fold |
| F14 | `1f69a85f` | Two cut, three shrunk, the two move tests left to `grid_addressing_test` | A move that drops its binding: the cue and the effect test there |

**Left:** F10 (refuted) and F11 (render lane).

## Deviations

- **F2, `sources`:** `restore-fx` keeps its argument, now `kept`, and accepts a set or today's `{k k}` map. Making `effect-cell-sources` a set touches two other lanes' files, so it is a request below. Nothing is red without it.
- **F2, `update-problem-cell`:** its "moved to another cell" branch could no longer run, so it went too (in the deslop commit).

## Tests run

- 23 namespaces together at the end: every `events/` namespace this lane changed, plus `refs`, `engine`, `engine-fuzz`, `history`, `state.grid`, `history-handlers`, `grid-addressing`, `trigger-walk`, `comments` and `or-defaults`. 566 tests, 4,903 assertions, 0 failures. The walks ran on their default seeds.
- kondo on `src test scripts` at warning level: 0. `scripts/check-trailers rare-failure-review/review HEAD`: no error; its one warning is about `docs/OUTPUT_DRIVERS.md`, not this lane.
- Not run: UI tests (no view or subscription changed) and the reflection check (`vibes/` isn't a hinted directory).

## Requests for other lanes

Both are tidying: nothing breaks if they are left out.

**1. render and events: `effect-cell-sources` becomes a set.** All three edits go in together.

`src/laser_show/state/history.clj` (render), in place of `effect-cell-sources`:

```clojure
(defn kept-effect-cells
  "The keys of document-state's effect cells that state still has: each keeps
   its own on/off and its owner through the restore; one without comes back
   off, or its own way when a move replaced it."
  [state document-state]
  (let [current (get-in state [:chains :effect-chains])]
    (into #{}
          (keep (fn [[id entry]]
                  (when (and (map? entry) (contains? current id))
                    (grid/fx-key id))))
          (get-in document-state [:chains :effect-chains]))))
```

`test/laser_show/state/history_test.clj` (render): rename the calls and the test `effect-cell-sources-are-where-restore-takes-on-off-test`, and expect sets: `#{(tg/fk 0 0) (tg/fk 2 0)}` for the first, `#{(tg/fk 0 0)}` for the two in `a-cell-a-move-replaced-…`. The last one, `(= (tg/fk 1 0) (get … (tg/fk 1 0)))`, works on a set as it is.

`src/laser_show/events/handlers/history.clj` (events), in `restore`: `(history/effect-cell-sources state document)` becomes `(history/kept-effect-cells state document)`.

Then in `src/laser_show/vibes/refs.clj` (this lane's; the integrator can do it), `restore-fx`'s docstring drops "(a set, or a map by its keys)".

**2. events: `new-learn-id` in `src/laser_show/events/core.clj`.** No test stands in for it now, so its docstring is wrong. Delete the fn and write `(assoc :fresh-learn-id (random-uuid))` in `with-fresh-learn-id`.

## Untested guards after this lane

As the overview's § 3 accepts: the OSC port move (F7) and two Step Grid clauses (F4: `open-paint`'s source check, `close-editor` ignoring another session's close). Also a stale scan *failure* and a repeated scan result (F9), and the refusal to open or refill the unsaved-changes dialog with a generic event (F8).
