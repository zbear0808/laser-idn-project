# Review: core (routing, services, animation, state, events, vibes, input, triggers)

Branch `zone-maps-removal/plan` at HEAD `0ff63e90`, diff `origin/master...HEAD`. Read-only review.

## Findings

### 1. should-fix: a group rename or clear also deletes the table's placeholder rows, including ones it never touches (Read)
`src/laser_show/routing/refs.clj:160-170` `rewrite-table`. The `keep?` filter (`(= f t)` drops the entry) runs over the **kept** entries too, not just the renamed ones. The table editor's `+ Add` makes exactly that kind of row: `(assoc table free free)` (`views/components/parameter_controls.clj` `param-ref-table`).
- Example: `{:beams :all, :auto/right :auto/right}` with `:beams` renamed to `:lasers` gives `{:lasers :all}`. The user's unfinished Right row disappears, from a rename somewhere else in the show.
- Output doesn't change, since `run-reroute` ignores X→X rows. But it's a silent edit, and it lands inside an undo step labelled as the group rename.
- Fix: run `keep?`'s `(= f t)` test only on entries whose `f` or `t` moved, or keep X→X rows in `kept`. Add a `refs-test` row for it. The swap test ("an entry onto itself goes") still holds after the fix.

### 2. nit: the audience check's reach uses a different "known" from the stage (Read)
`src/laser_show/routing/zone_patterns.clj:193-201` `reroute-reach` keeps only to-refs that pass `rig/known-ref?`: group-defs, existing lasers, stored `:zone-groups`. The stage's `:known?` (`zone_remap.clj:344`) is `(:refs routing)`, and `rig/ref-entries` builds that from stored groups **plus** every ref in a projector's membership list (`rig.clj:332`).
- So a to-ref that is only a membership tag (from a hand-edited or imported rig) moves frames live, but the vibe lint doesn't count it. `audience-cue?` checks the cue's own refs with plain `contains?`, without this filter.
- Fix: drop the `known-ref?` filter in `reroute-reach` and keep every keyword to-ref. That only makes the check tighter (§0 invariant 6).
- The zone pattern's `reach` has the same mismatch, and it predates this branch.

### 3. nit: an effect id with no `:run-zones` in a cue's `:zone-patterns` now throws an NPE every tick (Read)
`src/laser_show/services/frame_service.clj:317-318`. `(:run-zones (effects/get-effect id))` is nil for an unregistered id, and calling it throws inside the per-stage try, which reports it on every tick. Effect cells filter on `:apply-zones` (`:91`), but `stage-patterns` (`:302-310`) doesn't filter cue items.
- It is caught, so it isn't a tick crash. It is noise, though, and the two paths now disagree.
- Fix: filter `stage-patterns`' cue items on `(:run-zones (effects/get-effect …))`, as cells are filtered.

## Checked, no finding
- **Removed keys and fns:** `rg` for `zone-map|:zone/[a-z]|zone-ref?|map-cycle|select-map|resume-cycle|zone-index|:past-lanes|cycle-audience|rig-maps|:routing :cycle|(:map routing)` over src, test and dev finds nothing.
- **Routing:** `resolve-ref` is a plain `get`, and `resolve-ref-for` reads `:by-laser` by the ref. `routing-inputs [state]` everywhere; `no-routing` and the snapshot have no `:map` or `:cycle`.
- **`compose/key-order` and `compare-keys`:** still agree (3-tuples, keywords before others, then namespace and name). The golden md5 is unchanged according to the as-built notes.
- **`pad_timing.clj`:** byte-for-byte the old `due?`, `switch-at`, `press-beats`, `clock-on?` and `schedule-slot`.
- **Audience:** `audience-ref?` became `contains?`. Reroute counts every to-ref, including X→X and ones with an unknown from, so it is only tighter. `reactions/lane` now also leaves crowd Left and Right out (tighter).
- **Show lock:** `:zone-groups/set-default-target`, `add-cue-reroute` and `remove-cue-reroute` are blocked. Table edits go through `pattern-edit?` (`zone-stage-ids` has `:reroute`). Opening an existing Reroute uses `:ui/open-dialog`, which the lock allows.
- **Undo labels:** all three new events have one; the deleted events' labels are gone.
- **Saved files:** `document-paths` loses the `[:zone-map]`, `[:zone-maps]` and `[:zones]` rows, and `restore-document` and `persistent` follow. No new session state. New and Open no longer touch `[:zone-map]`.
- **Bad values:** non-map tables (`known-moves`, `reroute-reach`, `rewrite-table`), non-keyword keys and values (`keyword?` and `pattern-ref?` guards), and a `{:type :sine}` table (fixed params skip modulators) are all handled. Everything is inside the per-stage catch. The open-sweep fixture has a cue Reroute and a cell Reroute.
- **Replay and look effects:** they still strip Reroute (`point-effects`).

## Ran
- kondo on the src and test dirs above: 0 errors, 0 warnings.
- `clj -M:mac-arm:test -n laser-show.routing.refs-test`: 17 tests, 0 failures.

VERDICT: land (fix #1 on the branch first if cheap; #2 and #3 are nits)
