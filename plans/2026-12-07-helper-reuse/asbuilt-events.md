# As built: lane C (events), review 03

Branch `helper-reuse/events`, forked from `helper-reuse/integration` at 83cb49c2. Not merged, not pushed.

## Commits

| Commit | Subject |
|---|---|
| 3314ec03 | fix(rekordbox): a number that isn't finite reads as missing (03 A1, A3) |
| 015b757b | refactor(rekordbox): track-bpm reads cue-timing/tempo; one present, match's (03 A5, B5) |
| 5b191268 | fix(input): an OSC float that isn't finite reads as an unknown argument (03 A2) |
| f22552da | fix(subs): a show's anchor, tc-start and an import's BPM and length read only finite numbers (03 A4) |
| 0ced2a40 | refactor(events,input): finite and tempo checks read cue-timing (03 A5, A6) |
| 1449a263 | refactor(events): the handler copies of rig/projector-name, shows/title and shows/show-at go (03 B2, B3, B4) |
| 65cf0e24 | refactor(events,subs): the step-grid cursor is fit by step-grid/fit-cursor (03 B7) |
| a7b4e23b | refactor(events,subs): zone_groups' and-list and subs' and-words are u/and-list (03 B6) |
| 833cca6e | refactor(events,subs): a cell's name is u/cell-label in the input handler and the vibe refusal text |
| d975c177 | refactor(state): rig_file's free-id names a non-IDN laser with rig/unique-projector-id (03 B8) |
| f432b1dc | refactor(events): vector remove, insert and index copies are u/remove-at, u/insert-at, u/index-where (03 B9) |
| 13fcd2aa | refactor(input): djlink_sim reads the clock with timing/nanotime (03 B10) |
| 7dfa1ada | refactor(events,djlink): map filters are u/remove-vals, filter-vals, remove-keys, filter-keys (03 C1) |
| 1e1b3495 | refactor(events,state,subs): value maps are update-vals, id indexes u/map-into (03 C2, C3) |
| 8d5c8560 | refactor: the first match in a collection is u/seek in events, state, input, rekordbox, djlink and subs (03 C4) |
| 24f7533d | refactor(events,subs): an effect's params path is one private params-path, built with u/concatv (03 C5) |
| 42961fb2 | refactor(events,state,input,subs): u/mapcatv, u/removev and mapv for the hand-built vectors (03 C6) |
| 9ec528be | refactor(input,events): input clamps are t/clamp-unit and Math/clamp (03 C7) |
| 25ccf706 | refactor(events): the gesture alarm and event threads are made by worker/daemon-factory and daemon-thread (03 C8) |
| 69730ddc | perf(input,events): matches? walks the pattern with reduce-kv; keyframe's indexOf is hinted (03 D) |

## Bad-value fixes: red, then green

| Finding | Test | Red run | Green |
|---|---|---|---|
| A3 xml/parse-num | `rekordbox.xml-test/numbers-that-are-not-finite-read-as-missing-test` | 1 failure: `:bpm ##Inf`, `:duration-ms` Long/MAX_VALUE, `:first-beat-ms` 9.2e15 | yes |
| A1 apply/anchor-ms | `rekordbox.apply-test/anchor-skips-numbers-that-are-not-finite-test` | 2 errors (NumberFormatException from `mod` on an Inf or NaN tc-start), 3 failures (NaN, -Inf passed through) | yes |
| A2 osc/parse-osc-value | `input.osc-test/a-float-that-is-not-finite-reads-as-an-unknown-argument-test` (Float NaN, ±Inf through osc-clj's encoder and decoder) | 5 failures | yes |
| A4 subs | `subs-test/show-alignment-test`, `subs-test/now-playing-examples-test`, `rekordbox-import-subs-test/rows-view-test` | 5 failures (NaN and infinities shown; "Infinity", "153722867280912930:07") | yes |

A2: a non-finite float reads as an argument of an unknown type does (1.0), as the overview §4 says. The test fixtures under `test-resources/rekordbox/` are unchanged; the bad XML is written to a temp file in the test.

New behaviour pin (green before and after): `events.ui-handlers-test/preview-grid-layout-keeps-cells-and-fills-new-ones-in-turn-test` (C6's preview grid cells).

## Checks

- Focused tests, one run on the branch head, 47 namespaces (every one touched, plus `services.open-sweep-test`, rekordbox, OSC, input-mapper, link, step-grid, shows, timeline, subs): 1018 tests, 8860 assertions, 0 failures, 0 errors.
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed. `events/handlers/keyframe.clj` went from 2 to 0 (its two `.indexOf` calls hinted `^java.util.List`), so its baseline entry is deleted in 69730ddc.
- No contact sheet: this lane changes no frame-path code.
- Speed (C7, D): unverified.

## Notes on equivalence

- A6: `h/finite-number?` is `(some? (cue-timing/finite v))`, a boolean, true for the same inputs as before. No view calls it (grep `src`).
- B6: every caller of zone_groups' `and-list` passes strings and never an empty list where the text is shown; subs' `and-words` gave "" for none, as `u/and-list` does.
- B7: the subs cursor fit and the handler's give what `step-grid/fit-cursor` gives for long r and s; a nil r or s, which threw in the sub, is now 0.
- B8: `free-id` only runs when the id is taken, so `rig/unique-projector-id` (which tries the base first) gives the same id.
- C1: helpers used as they are where the map can't be nil (a literal, `select-keys`, a guard, an `assoc-in` or a count comparison after). Where an absent map was written back as {} (the trigger map in three clear-control handlers, `:virtual-projectors`, vibes' role unbind), `(fnil u/remove-vals {})` or `(or was {})` keeps it {}.
- C7: `u/clamp (double x) 0.0 1.0` became `t/clamp-unit` (both keep NaN and -0.0); the `(max lo (min hi x))` clamps became `Math/clamp` (bit-identical per review 01).
- D: `matches?` patterns are always maps (`router/register-handler!` makes them), so `reduce-kv` is safe.

## Skipped, and why

- `events/safety_guard.clj` (B2's third projector-name copy, B9's remove-at, the `map-into` nit): safety stage.
- A6 `rig.clj` `(not (Double/isNaN …))` on the split width: lets ±Inf clamp, looks deliberate (review: not equivalent).
- A6 nit `input/link.clj` Carabiner `(number? phase)`: a finite read would make a NaN reply read the next line instead of returning, which changes how the query waits; NaN is harmless there today.
- B5 `positive` in xml.clj and onelibrary.clj: one-line private fns in two readers, no shared owner; with A3, xml's no longer sees Inf.
- B8 the other name variants (zone_groups' keyword base and the name loops): the review lists `u/first-free` as optional; none added.
- C2 gamepad `:buttons` (reads the key) and pdb.clj's Java maps (cold, optional).
- C4 the `some`s that return a derived value (rekordbox_import, match.clj two, apply.clj, subs import-sync): not seek.
- D `osc/mapping-summary` frequencies: the fn has no caller in src, test or dev (nor `format-address-mapping`), so it was left; deleting both is the integrator's or owner's call.
- D keyframe `(first (sort-by dist kfs))`: not equivalent to `min-key` on ties.
- C1 `timeline.clj` audition and `rekordbox_import.clj` valid (test both k and v): no helper covers them.

## Requests for other lanes

- Lane B (`timeline/recording.clj`, about :470, :512, :1898, :1919 at a42821f7): `(get-in state (shows/show-path id))` can be `(shows/show-at state id)` (03 B4).
- Phase 0 or the integrator (`common/util.clj`): `u/remove-at` and `u/insert-at` return an `APersistentVector$SubVector`, because `(into (subvec …) …)` keeps the subvec type. It holds the whole original vector (a removed last element stays reachable), isn't `IEditableCollection` (so `into` conjs one at a time and `transient` on it throws), and its `nth` goes through an offset. Equality, printing and saving are the same. effect_params' and keyframe's copies returned a PersistentVector (`(vec (concat …))`); zone_maps' and rig's already returned a SubVector. Suggested body, same results: `(-> (into [] (subvec v 0 i)) (conj x) (into (subvec v i)))` for insert-at and `(into (into [] (subvec v 0 i)) (subvec v (inc i)))` for remove-at.

## Questions for the owner

None blocking. Delete the uncalled `osc/mapping-summary` and `osc/format-address-mapping`?
