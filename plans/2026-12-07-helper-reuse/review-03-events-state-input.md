# 03: events/, state/, input/, triggers/, djlink/, rekordbox/, subs.clj, app.clj, dev_config.clj (prebuilt-helper audit)

HEAD a42821f7, read-only. Everything is *Read* unless marked *Ran*. *Ran* means one REPL-free `clojure -M -e` probe of core semantics, run in /tmp.

How hot each area is:
- events/handlers and state run once per event or edit: cold.
- subs.clj runs when a sub's inputs change (memoized `fx/sub-ctx`). No `fx/sub-val` here does heavy work: the five fns it gets (learn-attempt/identify-id, cell-behavior, library/vibe) are lookups.
- input/ runs once per MIDI or OSC message. The gamepad runs once per 16 ms poll. MTC runs per quarter frame (about 100/s).
- The area has no per-frame or per-point code, so every speed note below is small and *unverified*.

## A. Bad values from a file or device (should-fix: these are the AGENTS.md "Bad values" rule)

A1. **rekordbox/apply.clj:39-42 `anchor-ms`**, should-fix. *Ran.*
- Now: `(number? (:show/anchor-ms show))`, `(number? tc-start) … (mod (double tc-start) 3600.0)` and `(number? (:first-beat-ms track))`.
- The values come from a show file, or from the rekordbox XML (xml.clj:42 `parse-double` reads "NaN" and "Infinity").
- `(mod ##NaN 3600.0)` and `(mod ##Inf 3600.0)` both throw NumberFormatException (*Ran*), so a bad tc-start makes the import throw. A NaN anchor-ms or first-beat-ms passes through as NaN.
- Fix: `(cond (cue-timing/finite a) …)`, or `(if-let [a (cue-timing/finite …)] …)` for each of the three. Hot: per import (cold).

A2. **input/osc.clj:68-74 `parse-osc-value`**, should-fix.
- Now: `(float? arg) (double arg)` and `(number? arg) (double arg)`, so an OSC float32 NaN or Inf goes on.
- events.clj:28 `u/clamp` keeps NaN (*Ran*: `u/clamp`, `max`/`min` and `Math/clamp` all return NaN). Then events/handlers/input_mapper.clj:89 writes NaN to the input store.
- From the store it reaches the Fader modulators and faders/tick-inputs every tick. modulator_evaluators.clj:228 reads it with `(or … 0.0)`, which doesn't catch NaN.
- Fix: read the value at the device boundary with `cue-timing/finite`, and drop the value or the message when it is nil (owner's call which).
- Per OSC message. The safety stage still sanitizes frames, so this isn't a light-safety issue.

A3. **rekordbox/xml.clj:39-42 `parse-num`**, should-fix.
- Now: `(some-> … parse-double)` accepts "NaN" and "Infinity". `positive` (xml.clj:47) lets Inf through, and `seconds->ms` then gives `Math/round Inf` = Long/MAX_VALUE.
- Fix: `(some-> (blank->nil s) str/trim (str/replace "," ".") parse-double cue-timing/finite)`, at the one reader where XML numbers enter.
- This also catches what apply.clj:26 `track-bpm` checks by hand (its docstring names XML "Infinity"), and the Inf case of A4's `import-length-text`.

A4. **subs.clj**, should-fix (per UI render, memoized).
- :3232 `(if (number? anchor) (double anchor) 0.0)` and :3276 `(if (number? start) (double start) 0.0)` read show-file values. Use `(or (cue-timing/finite x) 0.0)`, the form AGENTS.md sanctions at a reader.
- The same pattern is in timeline/shows.clj:352 (outside this area).
- :907 `import-bpm-text` `(and (number? bpm) (pos? bpm))` shows "Infinity". Use `(some->> (cue-timing/tempo bpm) (format "%.2f"))`.
- :910 `import-length-text`: an Inf ms rounds to Long/MAX_VALUE. Use `cue-timing/finite`.

A5. **Hand-written `cue-timing/tempo`**, nit. Both swaps are equivalent: `tempo` is finite, then `pos?`.
- input/link.clj:86 `(and (number? new-bpm) (pos? new-bpm) (Double/isFinite (double new-bpm)) …)` becomes `(when-let [b (cue-timing/tempo new-bpm)] …)`. Per Link status report.
- rekordbox/apply.clj:26 becomes `(some-> (cue-timing/tempo b) model/clamp-tempo)`.

A6. **events/handlers/projector.clj:591**, nit.
- Now: `(and (number? value) (Double/isFinite (double value)))`.
- Use `h/finite-number?`, which is the same thing. Better still, have `h/finite-number?` be `(some? (cue-timing/finite v))` (the known triple). Callers in this area: params.clj:152 and :171, modulator.clj:215, :216 and :264, keyframe.clj:357, helpers.clj:53 and :57.
- events/handlers/rig.clj:66 `(not (Double/isNaN …))` lets ±Inf through to the clamp (Inf becomes 1.0). That looks deliberate for a slider, so it isn't equivalent to a finite check: leave it.
- input/link.clj:297 `(number? phase)` on Carabiner's EDN reply: NaN ends up harmless, because beat-correction's `>` is false. `cue-timing/finite` would make that explicit (nit).

## B. Duplicate helpers that should be one

B1. **`mapv-same`, `update-same` and `update-vals-same`: all three are copied, not just the known `update-vals-same`.**
- state/migration.clj:27, :35 and :47 are copies of routing/refs.clj:45, :53 and :369.
- migration already requires routing.refs, so the copies only exist because the originals are private.
- Fix: move them to common.util, which every dir may require. Alternatively make the refs versions public, but refs is the wrong owner for them.
- `mapv-same` checks with `(every? true? (map identical? v v'))`, a lazy seq. An index loop would be eager (*unverified*, per edit).

B2. **Projector name or its id.**
- events/handlers/projector.clj:669 `projector-label` is identical to routing/rig.clj:120 `rig/projector-name`. Delete it and call rig's.
- events/safety_guard.clj:33 `projector-name` is a third copy. Safety stage: owner's call.

B3. **Show name or "Untitled".** events/handlers/shows.clj:281 `show-name` is identical to timeline/shows.clj:298 `shows/title`, and shows.clj already requires `shows`.

B4. **A show by id.**
- events/handlers/shows.clj:41 and events/handlers/timeline.clj:131 define the same `show-at`. timeline.clj:129 `chain-path` is a pass-through alias of `shows/show-path`.
- `(get-in state (shows/show-path id))` is also open-coded at events/handlers/recording.clj:101 and :129, and at timeline/recording.clj:470, :512, :1898 and :1919.
- Fix: add a public `shows/show-at` next to `shows/cue-at` in timeline/shows.clj.

B5. **rekordbox `present`.** match.clj:79 and apply.clj:15 are identical, and apply already requires match. Make match's public and delete apply's.
- xml.clj:47 and onelibrary.clj:73 also share a `positive` (with A3, xml's loses Inf).

B6. **"a, b and c".** The joiner has 5 copies:
- events/handlers/zone_groups.clj:129 `and-list`
- subs.clj:1894 `and-words`
- output/addons.clj:126
- routing/zone_patterns.clj:363
- views/dialogs/rig_report.clj:127, with a possessive variant at :35

They differ in how they handle 1 or 2 items, so check each before merging. Suggested home: common.util.

B7. **Fitting the step-grid cursor.**
- events/handlers/step_grid.clj:155 `fit-cursor`, using its private `clamp` (:153, one of the known clamps), and subs.clj:1970 `(max 0 (min (dec (max 1 n)) x))` do the same thing. *Read*: equivalent for long r and s.
- Fix: one `step-grid/fit-cursor` in routing/step_grid.clj, the pure owner. That also removes step_grid's private clamp.

B8. **First free id or name** (base, base-2, base-3 …):
- state/rig_file.clj:104 duplicates `rig/unique-projector-id` (routing/rig.clj:709). It is equivalent here, because free-id is only called when id is taken (pin-map :else branch), so use `(rig/unique-projector-id taken id)`.
- events/handlers/zone_groups.clj:60 is the same pattern with a keyword base.
- Name variants: zone_maps.clj:98, state/rig_store.clj:85, output/driver.clj:337, routing/zone_maps.clj:374 and vibes/library.clj:291.
- Option: a generic `u/first-free [taken? candidates]`. Only the rig_file one is a clear win.

B9. **Vector remove-at, insert-at and index-of:**
- remove-at: effect_params.clj:87 and keyframe.clj:300 (both `(vec (concat (subvec v 0 i) (subvec v (inc i))))`), zone_maps.clj:177, routing/step_grid.clj:174, views/components/parameter_controls.clj:416 and :487, timeline/model.clj:1353, and safety_guard.clj:280 (safety stage: owner's call).
- insert-at: vibes/library.clj:298, timeline/model.clj:1089 (clamps i), and inline at events/handlers/rig.clj:41.
- index-of: vibes.clj:148 `(first (keep-indexed #(when (= vibe %2) %1) order))` is a third copy of the known vibes/library and timeline/takes `index-of`, and timeline/model.clj:1093 `take-index` is a fourth.
- Fix: add `u/remove-nth`, `u/insert-at` and `u/index-of`. `u/removev-indexed` could do remove-nth, but it reads worse than a named fn.

B10. **`now-ms`.** input/djlink.clj:286, input/djlink_sim.clj:41 and backend/output_errors.clj:35 are all `(System/currentTimeMillis)`. djlink_sim.clj:40 `now-ns` is `timing/nanotime`. Nit.

## C. Hand-written equivalents of an existing helper (cleaner; per event unless noted)

C1. **`u/remove-vals` / `u/filter-vals` / `u/filter-keys`** (should-fix once `remove-vals`/`remove-keys` are fixed: they are the known broken pair).

`#(into {} (remove (fn [[_ v]] …)) %)` becomes `(u/remove-vals m pred)`, at 11 sites:
- input.clj:482, :507 and :593
- zone_maps.clj:331
- zone_patterns.clj:139
- projector.clj:740
- recording.clj:160
- vibes.clj:101 and :106
- shows.clj:515
- triggers.clj:246

triggers.clj:244 `(remove (comp mine? key))` becomes `remove-keys`.

filter-keys: helpers.clj:251 and ui.clj:116. filter-vals: input.clj:445 and djlink/decks.clj:71 (`(filter (comp some? val))` becomes `(u/filter-vals m some?)`).

**Not equivalent in two ways:**
1. `filter-vals` returns nil for a nil map, where `(into {} … nil)` returns {}. Under `update-in`, an absent trigger-map would become nil, not {}.
2. They `transient` the map, which throws for a sorted map. None of these maps is sorted (*Read*).

timeline.clj:166 and rekordbox_import.clj:197 test both k and v, and no helper covers that: keep them.

C2. **`update-vals`:**
- keyframe.clj:113 `(into {} (map (fn [[k v]] [k (normalize-param-value v 0.0)])) params)` and :122.
- state/clipboard.clj:50: its cond uses only v.
- subs.clj:1366, :1756 and :1758 (`select-keys` per projector and group), memoized sub. Faster, since it reuses the map's transient: *unverified*.
- input/gamepad.clj:122 `:buttons (reduce-kv … (assoc m k (.isButtonPressed …)) {} buttons)`, per 16 ms poll (:123 uses k, so leave it).
- rekordbox/pdb.clj:121 and :122 are over Java Maps. `update-vals` works there (*Ran*), but it is cold: optional.

C3. **`u/map-into :id`** (already used in presets and projectors). `(into {} (map (juxt :id identity)) xs)` at events/handlers/shows.clj:130 and subs.clj:1403. subs.clj:937 is the same with :index. Identical: map-into is literally `(map (juxt kf vf))`.

C4. **`u/seek`** for `(some #(when (pred %) %) xs)` or `(first (filter pred xs))`:
- timeline.clj:307
- input.clj:468
- chain/params.clj:143
- rig.clj:290
- projector.clj:523
- modulator.clj:189
- learn.clj:77
- subs.clj:720, :948 and :2723
- menu.clj:506
- shows.clj:761
- migration.clj:240
- djlink/decks.clj:194 (per CDJ update)
- rekordbox/match.clj:130 (`(seek hits levels)`)
- rekordbox/timecode.clj:108

These are equivalent because the elements are maps or vectors, never nil or false. Sites whose `some` returns a derived value (rekordbox_import.clj:251, match.clj:157 and :177, apply.clj:205, subs.clj:918) are not seek: keep them. The infinite-seq ones (zone_maps.clj:98, vibes.clj:141) are fine as they are.

C5. **`u/concatv`.**
- chain/params.clj:23, :31, :39, :57, :65 and :73: the same `(vec (concat items-path effect-path [:params]))` six times. Make it one private `params-path` built with `u/concatv`.
- Don't use `(conj (into items-path effect-path) :params)` unless items-path is always a vector: effect_params `conj`s onto the result. :79 already assumes it is a vector.
- subs.clj:861.

C6. **`u/mapcatv`, `u/removev` and `mapv`:**
- mapcatv: state/persistent.clj:195 `(vec (mapcat …))`, and subs.clj:2573 and :2986 `(into [] (mapcat …))`.
- removev: projector.clj:621, zone_groups.clj:83, migration.clj:68 and :228, ui.clj:120, and projector.clj:741 `(filterv (complement #{id}))`.
- mapv: ui.clj:193 `(vec (map-indexed (fn [idx _] …) (range n)))` becomes `(mapv (fn [idx] …) (range n))`, and its `(nth default-zone-ids idx nil)` walks a `cycle` seq each time (O(n²), small n). mtc.clj:123 and :137 `(vec (map …))` (per full-frame sysex).

C7. **Clamps.**
- input/events.clj:28 and :42 `u/clamp (double x) 0.0 1.0` box per MIDI or OSC message. `Math/clamp` (already used in animation/types) is identical, NaN included (*Ran*), and unboxed (*unverified*).
- The hand-written 0..1 `(max 0.0 (min 1.0 x))` at params.clj:172, input_mapper.clj:101 (per OSC message), keyframe.clj:93, learn.clj:75, rig.clj:67 and djlink.clj:157 should take the shared clamp01 when it is made.
- Note: animation/types.clj:77 `unit` and effects/common.clj:13 `clamp-normalized` are byte-identical (outside this area).

C8. **`worker/daemon-factory`.** events/core.clj:369-373 hand-writes it for "laser-show-gesture-alarm". core.clj:1353 also records the thread, so leave that one.

## D. Speed (all *unverified*, none hot)

- input/events.clj:139 `matches?`: `every?` over the pattern's map entries, per message × per handler. A `reduce-kv` with `reduced` avoids the seq. Nit.
- input/osc.clj:302-304: three `count (filter …)` passes. One `frequencies (map (comp :type val))` would do (status only). Nit.
- events/handlers/keyframe.clj:241 `(first (sort-by dist kfs))`: `min-key` is O(n), but it keeps the last item on a tie where sort-by keeps the first. Not equivalent: leave it.
- keyframe.clj:248 and :275 call `.indexOf` without a hint, so they reflect (aside).

## Safety stage: owner's call
- events/safety_guard.clj:33 `projector-name` copies rig/projector-name (B2).
- events/safety_guard.clj:280 remove-at (B9).
- events/safety_guard.clj:78 and :315 `(into {} (map (fn [id] [id …])) ids)` could be `u/map-into identity f ids` (nit).

## Helpers to add, move or delete
- **Fix** `u/remove-keys` and `u/remove-vals`, then use them (C1: 12 sites). Don't delete them.
- **Move** `mapv-same`, `update-same` and `update-vals-same` to common.util (B1).
- **Add** `u/remove-nth`, `u/insert-at` and `u/index-of` (B9), `u/and-list` (B6), and optionally `u/first-free` (B8).
- **Add or promote** `shows/show-at` (B4), `step-grid/fit-cursor` (B7), and public `match/present` (B5).
- **Delete** the private copies: projector-label (B2), show-name (B3), the two show-at (B4), apply/present (B5), and rig_file free-id's non-IDN branch (B8).
- **Re-point** `h/finite-number?` at `cue-timing/finite` (A6).
- Unused helpers in this area:
  - Sites exist for removev, mapcatv and concatv (C5, C6).
  - No site needs filter-indexed, remove-indexed, filterv-indexed, keepv-indexed, mapv-indexed, consv, merge-in or exception->map.
  - `assoc-some`: only single-key `cond->` chains exist (migration.clj:258, rig_store.clj:280, learn.clj:99), where it is slower and no clearer.
  - `->map`: 8 maps of three or more keys built from same-named locals (helpers.clj:85, rig_store.clj:307, gamepad.clj:212 …): optional.

## Count of sites per pattern (this area)
| Pattern | Sites |
|---|---|
| number?/isFinite on file or device values -> cue-timing/finite or tempo | 10 (A1 3, A2 1, A3 1, A4 4, A5 2, minus overlap) |
| into {} remove/filter on k or v -> u/remove-vals, filter-vals, filter-keys | 16 |
| some #(when…%) or first filter -> u/seek | 18 |
| into {} map [k (f v)] -> update-vals | 9 |
| juxt :id identity -> u/map-into | 3 |
| vec concat -> u/concatv (or a helper) | 9 (6 in params.clj) |
| vec/into [] remove -> u/removev | 6 |
| vec/into [] mapcat -> u/mapcatv | 3 |
| hand-written 0..1 clamp | 7 (+2 u/clamp boxing) |
| remove-at / insert-at / index-of copies (all src) | 9 / 3 / 4 |
| duplicate private fns (B1-B8, B10) | 22 |
| hand-written daemon ThreadFactory | 1 |
