# Quality review: zone-maps-removal (HEAD 0ff63e90)

Reviewer: quality-review lens across `git diff origin/master...HEAD` (src and the P3 UI tests). Read-only. Ran: kondo on the 58 changed src files (0 errors, 0 warnings; two infos, one in this diff, see N4).

Skipped checks: none of the src files the diff touches goes past 1,000 lines for the first time. `subs.clj` goes from 2676 to 2427 lines; `timeline/model.clj` (1405) and `recording.clj` (1747) were already over and stay the same size. No `;` comments, no `(comment …)`, and no private docstrings were added. No hex literals were added (the `#808080` in `preview.clj` were already there and only moved). No safety-stage file changed.

## Should-fix

**S1. Two registry keys for one seam; Reroute's `:apply-zones` is a fn nothing calls.** `src/laser_show/animation/effects/zone.clj:37,49`; `effects.clj:100-104,543`; `services/frame_service.clj:91,317`; `routing/zone_remap.clj:332-336`. (Checks 7 and 9.) P1 made `:run-zones` the fn the stage runs. `:apply-zones` is now read only as a truthy marker (`zone-stage-effect?`, `get-active-zone-effects`), but its docstring still calls it the stage fn. Reroute registers an inline lambda for it, and `zone-remap/apply-pattern` lives on only for the registration and the tests. *Why it matters:* the next zone-stage effect has to supply two fns that must agree, and only one of them ever runs. *Fix:* drop `:apply-zones`. `zone-stage-effect?` and `get-active-zone-effects` read `:run-zones`. Delete `apply-pattern`, or move it to a test helper over `run-pattern`. Fix the `effects.clj:96-104` docstring. Read.

**S2. Four readers of a Reroute table that disagree about which entries count.** (Check 2.)
- `zone_remap.clj:348-352` `known-moves` (the stage): both ends keywords, `from ≠ to`, and both ends known.
- `zone_patterns.clj:193-201` `reroute-reach` (the audience check): any known `to`, whatever its `from`.
- `views/components/zone_pattern_editor.clj:151-161` `reroute-text` (the chip and the cell tooltip): both ends keywords and `from ≠ to`, with no known check.
- `parameter_controls.clj` `table-entries`: keyword `from` only.

The copies disagree. The tooltip says "Gone → Left" for an entry the stage drops. The audience check refuses `{:gone-group :crowd}`, which never moves anything. That is over-strict, which is the safe direction (plan invariant 6), so this is not a safety bug. *Fix:* add one public `zone-remap/table-moves [table known?]`. `run-reroute` uses it with `:known?`, `reroute-reach` with `rig/known-ref?`, and the view text with the names' known refs. Read.

**S3. "A cue's pattern / Reroute is the first item of that id in `:zone-patterns`" is written in six places.** (Check 2.)
- `subs.clj:1206-1213` `cue-stage-effect`
- `subs.clj:1265` `holds-a-zone-pattern?`
- `events/handlers/zone_patterns.clj:31-33,47` (`zone-pattern-item?`, `reroute-item?`, `index-where`)
- `events/handlers/step_grid.clj:170`
- `views/dialogs/zone_pattern_editor.clj:44`
- `routing/zone_patterns.clj:121`

They agree today. They are the rule P1 fixed, and the place a future "item 0" regression would come back. *Fix:* add `zone-patterns/stage-index [items effect-id]` next to `with-stage-effect` and `zone-stage-ids`, and call it from the subs and both handlers. Read.

**S4. The record-refusal text is now false for a Reroute.** `timeline/recording.clj:352-353,370,1614`. (Check 9: a docstring or text made false.) `zone-pattern-on?` counts any enabled item of `:zone-patterns`, so a Reroute counts too. as-built-p3 notes the tighter rule, but the user still reads "moves its pictures with a zone pattern". *Fix:* rename it `stage-effect-on?`, and change the text to say "a zone pattern or a Reroute". Read.

**S5. `recording.clj` keeps its copy of the pad-timing rule, which the diff renamed instead of removing.**
- `timeline/recording.clj:384-390`: `press-beats`, renamed from `zone-maps-press-beats`.
- `recording.clj:373-381`: `count-in-beat` re-derives `switch-at` with `bar? true` and the literal `0.05`, which is `window-s`.

(Check 2.) P1 made `routing.pad-timing` the home of this rule, and the diff touched these lines. The copies differ: nil beats gives nil here and 0.0 there, and only pad-timing checks that bpm is a number. *Fix:* call `pad-timing/press-beats` and `pad-timing/switch-at`. `timeline` already requires `routing.targets`, so there's no direction problem. Read.

## Nits

- **N1. Reroute knowledge is spread across `vibes/library.clj`.** `vibes/library.clj:104-110,457-474,476-478,519` dispatch on the effect id in four places: `stage-reach`, `place-audience`, `stage-words` and `stage-rows`. A third zone-stage effect would mean editing all of them, plus `refs/param-sites`. This is a plan item: put `:reach` and `:words` on the registration. Read.
- **N2. Player-facing text still says zones where it means places.**
  - `vibes/library.clj:477`: `:places "its zones"`.
  - `views/dialogs/zone_pattern_editor.clj:35`: "stay in the zones they're drawn into".
  - `views/components/zone_pattern_editor.clj:138`: the same phrase.
  - `:326` and `views/dialogs/step_grid_editor.clj:6`: "a row per zone".
  - `routing/zone_patterns.clj:57`: the label "Zones".

  P2 changed its errors to "places", so the words are now mixed. Read.
- **N3. Docstrings that miss the Reroute.**
  - `frame_service.clj:82` `get-active-zone-effects` says "zone patterns that run"; the Reroutes run there too.
  - `render-context-with-inputs` `:zone-effects` says the same.

  Read.
- **N4. `pad_timing` was moved unchanged, so its `or` defaults came with it** (Check 3). `routing/pad_timing.clj:44` and `:67` use `(or beats 0.0)`, and `:79` uses `(or (:id clock) (random-uuid))`. kondo also flags a redundant `double` at `:46`. Fold this into S5. Ran.
- **N5. `ref-table-fn` is public with no caller outside its namespace** (as-built-p3 says so). `zone_remap.clj:259`: make it `defn-`. Read.
- **N6. `fixed-param-keys` rebuilds a vector on every resolve.** `effects.clj:570-596` calls it per zone-stage effect per tick, along with two `select-keys` and a `merge`. *Unverified* cost: precompute it at registration. Read.

## Specific asks

- **A bad saved value on the per-tick path.** `run-reroute`, `known-moves`, `ref-table-fn` and `rewrite-table` guard against a table that isn't a map and against entries that aren't keywords. A `:params` that isn't a map makes `resolve-effect-params` throw at `select-keys`/`dissoc`, but that happens inside `run-zone-stage`'s per-stage try, and the other effects behaved the same way before. `open-sweep-test` covers gone, number and text tables. No escape found.
- **New session state.** None. `[:ui :zone-maps]`, `[:zone-map …]` and `[:config :zone-map-pads]` are deleted cleanly, along with their New/Open resets (`persistent.clj`) and their undo rows (`history.clj`). The dialog data's `:effect-id` is UI-only. Undoing "Add Reroute" while its window is open shows the window's "none" text. OK.
- **UI checks after an interaction outside `ui/wait-for!`.** The bare `is` forms in `ui_test/zone_patterns_test.clj:195-283` follow a `wait-for!` on the same state write or render. OK.

## Copies, grouped

- The Reroute table filter: S2 (4 sites).
- "A cue's first stage effect of this id": S3 (6 sites).
- The pad-timing rule: S5 (`pad_timing` and `recording`).
- The E laser list: `rig/e-order (rig/rig-inputs s)` is inlined at `step_grid` handler 118, `zone_patterns` 205, `subs` 1348, `reactions` 128 and `zone_pattern_editor` 372. `removev excluded` without the enabled filter is at `zone_patterns:190` and `library:464`. This predates the diff: a plan item for `rig/e-lasers`.

## Verdict

None of these is a blocker. S1 to S5 are small fixes, done in the land. S2's copies disagree only in the safe direction.

VERDICT: fix first (S1–S5, should-fix)
