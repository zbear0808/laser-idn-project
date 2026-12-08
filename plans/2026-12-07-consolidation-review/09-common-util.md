# 09 · common/util reuse

**Status:** Review (2026-12-07)   **Last verified against:** `998732ea` (worktree head `6d745305`; no `src/`, `test/` or `dev/` change between them)

Paths are under `src/laser_show/` unless they start with `test/`, `dev/` or `plans/`.

## 1. Summary

`common/util.clj` (252 lines, 29 public vars), `common/timing.clj`, `common/worker.clj` and `cue_timing`'s readers are already well used. kondo's analysis counts 54 `seek`, 55 `update-same`, 59 `finite` and 22 `removev` calls in src. Only `keepv-indexed` (1 caller) and `remove-keys` (1 ns) are thin, and nothing in `common/` is dead. Swapping hand-written shapes for util calls (`(first (filter …))`, `(into [] (keep …))`, `(into {} (remove …))`, `.indexOf`, `(* ms 1000000)`) saves **no lines**, so I rejected those (§ 5). The lines are in three places:
- a redundant `identical?` check written four times (F1);
- private fns copied between namespaces that already require each other, which no area report lists (F2);
- a second name for `cue-timing/positive` (F3).

tech-debt/13's phase 3 ("delete `common/`'s dead helpers") is **stale**: that work has mostly been done (F4). **Total: ~50 src lines, ~10 test lines.** No finding touches the safety stage. What I saw there is in § 5, report only.

## 2. Findings

### F1 · `differs?` is `not=`: `=` already checks `identical?` first — **Strong** (deletion test) · src −7 · S · low

`clojure.lang.Util/equiv` returns true on `k1 == k2` before anything else, and a persistent collection's `equiv` calls `Util/equiv` on each value. So `(and (not (identical? a b)) (not= a b))` is `(not= a b)` for any two objects, NaN included: a boxed NaN is `=` to itself. *Ran:* `(let [n (Double/valueOf ##NaN) …])` gives the same results for both forms, on bare NaN and on maps holding it.
- `state/history.clj:99-101` `differs?`, used at `:165`, `:177` and `:187`. Delete it and write `not=` at the three sites.
- `state/rig_file.clj:73-74` `differs?`, used at `:83`. Same change.
- `events/handlers/djlink.clj:76`: `(and (not (identical? a b)) (not= a b))` becomes `(not= a b)`, which saves 0 lines. The outer `identical?` at `:70` stays: it skips a walk.
- `timeline/model.clj:1420`: `(or (identical? cue' cue) (= cue' cue))` becomes `(= cue' cue)`, which saves 0 lines.
- The `identical?` guards at `history.clj:146`, `:150`, `:154` and `:162` stay. Each one skips a `some` walk or `entry-equiv?`, not an `=`.
- Pinned by `laser-show.state.history-test`, `laser-show.state.history-walk-test` (default seeds), `laser-show.state.rig-file-test`, `laser-show.events.djlink-handlers-test` and `laser-show.timeline.model-test`. *Read*, *Ran* (probe).

### F2 · Private fns copied between namespaces that already require each other — **Strong** (each passes the deletion test) · src −28 · S · low

My fn-body grouping script (§ 6) found these; no area report names them. In each pair the second namespace already requires the first (or can: view → pure). The home's copy goes public and the other is deleted.

| Copy kept (made public) | Copy deleted | Lines | Note |
|---|---|---|---|
| `views/components/zone_map_pads.clj:62-68` `state-text` | `views/components/pattern_pads.clj:58-64` (used `:151`) | −8 | pattern_pads requires zone-map-pads (`:25`) |
| `views/components/list_dnd.clj:94-97` `on-fx-event` | `views/components/list.clj:59-62` | −5 | list requires list-dnd (`:41`) |
| `views/components/gesture.clj:106` `primary?` and `:128-132` `slider-release!` (as `release!`) | `views/components/now_playing.clj:53` and `:66-70` `seek-release!` (used `:74`) | −8 | Identical bodies, except the name; now_playing requires gesture (`:23`) |
| `animation/keyframes.clj:74` `spatial-driver?` (already public) | `views/components/visual_editors/keyframe_modulator_panel.clj:81-83` (used `:436`) | −3 | The view needs `+1` require of `animation.keyframes` (view → pure is allowed). Same set, in a different order |
| `routing/step_grid.clj:30` `rows` (already public) | `views/components/zone_pattern_editor.clj:40-41` `lane-refs` (used `:138`, `:148`) | −3 | The editor requires step-grid (`:20`) |
| `routing/zone_patterns.clj:238-240` `known-ref?` | `views/components/zone_pattern_editor.clj:202-203` `known?` (used `:373`) | −3 | The editor requires zone-patterns (`:22`) |

Owners: area 01 (views) for all six, and 03 for the `keyframes` and `zone_patterns` visibility changes. Pinned by `laser-show.ui-test.zone-patterns-test`, `laser-show.ui-test.zones-test` and `laser-show.ui-test.perform-test` (pads), `laser-show.ui-test.now-playing-test` (seek), `laser-show.ui-test.modulator-editor-test` (keyframe panel), `laser-show.ui-test.cue-chain-list-test` (list drag), and `laser-show.routing.zone-patterns-test`. *Read* (each pair diffed by eye); *Ran* (the script).

### F3 · `cue-timing/tempo` is `positive` under a second name — **Worth exploring** · src −6 · S · low

`animation/cue_timing.clj:71-76` `tempo` is `(positive x)` plus a docstring. kondo counts 21 src calls in 15 namespaces (e.g. `views/components/visual_editors/timeline_editor.clj:616`, `views/toolbar.clj:97`, `views/components/show_sync.clj:63`), and `positive` (`:64-69`) has 11 calls. Delete `tempo` and call `positive`, or keep `tempo` as the name a reader looks for: that is the owner's taste. Do it with or after 04 #6 (`model/locked-tempo`), which removes nine of the call sites anyway. kondo's `:unresolved-var` catches any site the rename misses. Pinned by `laser-show.animation.cue-timing-test`, `laser-show.timeline.playback-test` and `laser-show.subs-test`. *Ran:* kondo analysis (§ 6).

### F4 · tech-debt/13 phase 3 ("common's dead helpers") is stale; what is left of it — **Strong** (for the plan fix) · src −7 · S · none

`plans/2026-12-04-tech-debt/13-lint-gates.md` § 1.3 and § 7 list 14 `util` and 16 `timing` vars to delete. At HEAD:
- These are already gone: `filter-indexed`, `remove-indexed`, `filterv-indexed`, `removev-indexed`, `consv`, `merge-in` and `exception->map`, plus all 16 `timing` vars (`3e04bcbf` QH4, `a10883f1` helper-reuse).
- These now have callers: `mapv-indexed` (7), `removev` (22), `mapcatv` (7), `filter-keys` (2), `remove-vals` (15) and `remove-keys` (2, in `events/handlers/triggers.clj:222`).
- § 1.3's `remove-keys`/`remove-vals` argument-order bug is fixed (`common/util.clj:88-98`).
- `->map`'s docstring now sits before its argument vector (`:108-112`). It has 6 calls (`animation/time.clj:149`, `views/components/list.clj:382`, …), and `->map&` has 13.
- `plans/2026-12-04-tech-debt/05-pure-dirs-runtime.md:76` still names `u/exception->map` (`common/util.clj:198`) as a reuse target. It no longer exists. `u/error-text` (`:233`) is close, but `output-errors/message` (`backend/output_errors.clj:37-47`) deliberately keeps the full class name and the message, so leave that row to tech-debt/05 to re-read.

What is left to do:
- `common/util.clj:40-42` `keepv-indexed` has one caller, `views/components/show_table.clj:99`. Inline it there as `(into [] (keep-indexed …) …)`, the form 12 other src sites already write (−4).
- `common/timing.clj:18-21` `max-park-nanos` is public with a docstring, but only `park-until` (`:34`) reads it. Make it private, which drops the docstring (AGENTS.md: no private var has one) (−2 to −3).
- Mark tech-debt/13 phase 3 Done (or cut it to these two lines), and drop § 8's phase-3 timing-test list, since those tests are gone.
- Pinned by `laser-show.common.util-test`, `laser-show.common.timing-test` and `laser-show.ui-test.shows-tab-test` (the show table's selection). *Ran:* kondo analysis (§ 6); `git log -S`.

### F5 · Seeded tests: one `pick` for ten copies of "nth at a random index" — **Strong** (≥ 3 copies) · test −10 · S · low

`(nth xs (.nextInt rng (count xs)))` is written as a private one-liner in seven test namespaces:
- `animation/registry_property_test.clj:58` `one-of`
- `vibes/engine_fuzz_test.clj:154` `one-of`
- `timeline/transport_walk_test.clj:268` `one-of`
- `events/trigger_walk_test.clj:640` `c-one-of`
- `timeline/recording_spans_test.clj:155` `sp-pick`
- `routing/compose_test.clj:380` `pick`
- `routing/scale_test.clj:69` `pick`

Variants:
- `state/history_walk_test.clj:91` returns nil for an empty coll and calls `vec`, so it stays, or the shared fn takes on that guard.
- `p4-pick` ×3 (`idn/encode_as_before_test.clj:90`, `output/sample_format_as_before_test.clj:28`, `idn/frame_rules_as_before_test.clj:52`) live in the as-before pins: leave them for Q1.

Five of the seven hint `SplittableRandom` and two hint `java.util.Random`. Both implement `java.util.random.RandomGenerator` (JDK 17+; the repo already needs 21 for `Math/clamp`). So one `test-support.walk/pick [^RandomGenerator rng xs]` serves all seven without reflection, and since it makes the same `nextInt` calls, each seed's sequence is unchanged. The per-lane name prefixes (`c-`, `sp-`) are there because of AGENTS.md's helper-name rule; a shared public fn makes them unnecessary. Area 07 owns the change. Pinned by each namespace at its default seeds; the sweep isn't needed because the draws are the same. *Read*.

### F6 · Small swaps onto util and core — **Worth exploring** · src −3 · S · low

- `state/rig_store.clj:62-63`: the last two `cond` branches of `reason` are `u/error-text` (`common/util.clj:233`), except that a whitespace-only message counts as none there and as text in `error-text`. This changes behaviour only for a message of spaces (−1). Pinned by `laser-show.state.rig-store-test`.
- `views/components/safety_editor.clj:173-176` `parse-coord`: `try`/`Double/parseDouble`/`catch NumberFormatException` is `parse-double` (core), which returns nil where the catch did, so it becomes `(when-let [v (parse-double (str/trim (str/replace text "," ".")))] (when (<= -1.0 v 1.0) v))` (−1). This is a view, not the safety stage, but the field writes safety-zone coordinates, so `events/safety_guard.clj` still sees every value.
- `events/handlers/modulator.clj:126`: `(keep #(try (Double/parseDouble %) (catch …)))` becomes `(keep parse-double)`. It saves 0 lines but removes a `try` (category 2). Pinned by `laser-show.events.modulator-handlers-test`.
- *Read*.

### F7 · Addendum to 08 F5 (counted nouns): four more inline copies — **Strong** (with 08 F5) · 0 lines · S · none

08 F5 moves `count-text` to `common/util`. These sites write the same thing inline and can call it once it moves, and two of them could already call `text/count-text` today:
- `subs.clj:710` (`" error"/" errors"`)
- `views/status_bar.clj:180` (the same)
- `views/components/djlink_settings.clj:20` (`" device"/" devices"`)
- `views/tabs/zones.clj:280` (`(case n 1 "1 cue" …)`)

Not copies: `timeline/model.clj:1424-1425` and `events/handlers/shows.clj:358` (`"Clip"` vs `"2 Clips"`), which leave out the number for one. *Read*.

### F8 · `h/current-time-ms`'s fallback serves only tests — **Speculative** · src −8 · M · medium

`events/helpers.clj:13-20` is `(or (:time event) (System/currentTimeMillis))`. The pipeline injects `:time` into every event (`events/core.clj:805-807`, `co-effect-time` `:130`), so the fallback only runs when a test calls a handler directly. It has 40 src calls, and `vibes/engine.clj:416` adds a second fallback on top. Deleting it means every handler test that calls without `:time` has to pass one. That's area 02's call, and it should first count how many tests rely on the fallback (`rg -L ':time' test/laser_show/events`). *Read*.

## 3. Proposed work

**Quick wins (one commit each, S)**
1. F1: `not=` for `differs?` (2 files), plus the two 0-line simplifications. Tests as in F1.
2. F4: inline `keepv-indexed`, make `max-park-nanos` private, and mark tech-debt/13 phase 3 done. Run kondo over `src test`; tests as in F4.
3. F6: the three swaps.

**Medium (S, but they belong to area lanes)**
4. F2: area 01's lane deletes the six copies (and 03's makes `zone-patterns/known-ref?` public). Run the UI namespaces named in F2, using the `targeted-ui-testing` skill.
5. F5: area 07's lane adds `walk/pick` and deletes the seven copies. Each namespace runs at its default seeds.
6. F7: in 08 F5's "homes" commit.

**Owner / later**
7. F3: decide between `tempo` and `positive`, after 04 #6.
8. F8: area 02 counts the tests first.

## 4. Order and dependencies

- F7 rides on 08 F5's shared-helper commit (Phase 2's first commit).
- F3 after 04 #6 (fewer sites to rename).
- F2 belongs to 01's lane, apart from `zone_patterns.clj`'s visibility change (03), which it can make alone because it adds no new requirement. It doesn't conflict with 01 F3 (learn menus in the same pad files) as long as one lane owns `pattern_pads.clj` and `zone_map_pads.clj`.
- F5 belongs to 07. It conflicts with nothing in 07's list, but lands before 07 F3 (walk `replay` into `test-support.walk`) or with it, since both edit `walk.clj`.
- F4's plan edit goes with whoever next builds tech-debt/13.
- Nothing here is on the 60 Hz path except `keepv-indexed`'s caller, which is a view. No allocation evidence needed.

## 5. Rejected

- **`(first (filter …))` → `u/seek`**: no src site is left; about 45 test sites, and swapping them saves 0 lines.
- **`(into [] (keep|remove|mapcat|map-indexed …))` → `u/keepv` and friends**: 12 `keep` sites (e.g. `subs.clj:1412`, `backend/output_runtime.clj:119`, `profiling/frame_profiler.clj:111`), 9 `mapcat`/`cat` sites and 3 `map-indexed` sites save 0 lines each. Several are per-frame (`services/frame_service.clj:616`, `routing/compose.clj:238`). Leave them.
- **`(into {} (filter|remove …))` → `filter-vals`/`remove-keys`** (`services/show_clock.clj:173`, `timeline/recording.clj:875`, `:1733`, `vibes/engine.clj:192`, `routing/rig.clj:819`, `state/rig_file.clj:152`, `animation/show_time.clj:307`, `events/handlers/timeline.clj:116`, `events/handlers/rekordbox_import.clj:158`): 0 lines. Two of these are on the tick path.
- **`(into {} (map (fn [[k v]] [k (f v)])))` → `update-vals`**: `rekordbox/pdb.clj:110-111` read Java maps, and `timeline/recording.clj:1183` would need `select-keys`, which drops absent keys (a behaviour change). `input/gamepad.clj:105-106` `reduce-kv` → `update-vals` saves 0 lines.
- **An `assoc-or-dissoc` helper** (`timeline/model.clj:164`, `:804`, `:1194`, `events/handlers/grid.clj:144`, `events/handlers/cue_chain.clj:141`, `events/handlers/projector.clj:357`): each site is one line, so the helper costs more than it saves.
- **`.indexOf` → `u/index-where`** (13 sites): they rely on −1, and `index-where` returns nil. 0 lines.
- **`timeline/takes.clj:190` `index-of` → `u/index-where`**: takes.clj has no `:require`, so adding one cancels the saving.
- **`(* ms 1000000)` → `timing/ms->nanos`** (`output/discovery.clj:170`, `views/components/clock_view.clj:75`, `views/components/preview.clj:219`, `dev/laser_show/output_watch.clj:87`, `dev/jar_smoke.clj:37`): 0 lines. The `(/ ns 1e6)` sites want fractional ms, and `nanos->ms` truncates to a long.
- **ms↔beats conversions** (~20 inline `60000.0` sites in `timeline/`, `animation/show_time.clj`, `cue_timing.clj`): one-expression sites, several on the tick path; a named fn saves 0 lines. 03 F9 deletes `animation/time.clj`'s unused `bpm->ms-per-beat`/`ms->beats`.
- **`now-ms` ×3** (`input/djlink.clj:263`, `input/djlink_sim.clj:37`, `backend/output_errors.clj:35`): one-liners, and output_errors' copy is a redef seam (`test/laser_show/backend/output_errors_test.clj:25`).
- **`(locking lock (worker/open! !runtime))` ×3** (`input/djlink.clj:521`, `input/link.clj:379`, `input/devices.clj:184`): the owner keeps its lock by design (`common/worker.clj:11-13`).
- **`same?` numeric equality ×2** (`events/handlers/modulator.clj:85`, `views/components/applied_value.clj:105`): moving it into util saves ~2 lines.
- **`fmod` vs `mod-double`**: they round differently, as their docstrings say, and both are used (13 and 7 calls).
- **`u/clamp` vs `Math/clamp`**: 08 § 5 rejected this.
- **`h/first-some` as `(u/seek some? values)`, and moving `parse-number-text`/`ensure-item-fields` from `events/helpers.clj` into util**: 0 lines. They're used by views and `vibes/`, which is allowed, since the dependency ban covers `events.handlers.*` only.
- **`document-id` ×2** (`animation/show_time.clj:266` private, `events/helpers.clj:133`): show_time is a pure dir and shouldn't reach into events; 02 F5 is already trimming one-line getters.
- **Text formats**: `(format "%.1f BPM" …)` ×4 in views, and the percent texts (`"50 %"` in `slider_meters.clj:17` vs `"50%"` in `rig_strip.clj:229`/`group_matrix.clj:78`). One helper would change visible text.
- **`->map`/`->map&`**: tech-debt/13 thought `->map` might be dead; it has 6 calls and `->map&` has 13.
- **Making `create-cue-timing-state` and `calculate-beat-phase-correction` private**: that is 08 F10's hand-off list.
- **Test copies of src fns** (`fader` ×2 of `vibes/faders.clj:63`, `c-pad-holds?`, `live?`, `c-locked?`, `document-id` in tests): the walk and fuzz ones are deliberately independent checkers; the rest are area 07's.
- **Safety stage (report only, not to be merged without the owner's yes):**
  - `animation/safety.clj:225` `dark-copy` = `animation/frames.clj:8` `blank-at`;
  - `animation/safety.clj:352` `readable` = `events/safety_guard.clj:158` `readable`;
  - `events/safety_guard.clj:33` `projector-name` = `routing/rig.clj:117` `projector-name` (both public, 18 calls between them);
  - the `finite-number?`/`good-value?` set is in 08 F9.

## 6. How the lists were made (re-run)

- **Fn bodies:** `/tmp/dupfns09/dupfns.clj` (tools.reader 1.5.2) reads every `defn`/`defn-` in `src dev test`, with `::` read as `:` and tags ignored. It strips metadata and docstrings and drops alias namespaces from symbols. Then it groups the arities' printed form two ways: `exact`, and `alpha`, which also renames every non-core local. Run: `clj -Sdeps '{:deps {org.clojure/tools.reader {:mvn/version "1.5.2"}}}' -M /tmp/dupfns09/dupfns.clj exact 15`. `alpha` is noisy for one-line wrappers; `exact` at size ≥ 15 gave the F1, F2 and F5 candidates.
- **Callers:** `/tmp/dupfns09/callers.clj` runs `clj-kondo.core/run!` (2026.10.26) with analysis over `src dev test`, and prints each public var of `common.util`, `common.timing`, `common.worker` and `animation.cue-timing` with its src, test and self usage counts.
- **Shapes:** `rg` over `src dev` for `(first (filter`, `(into [] (keep|remove|mapcat|map-indexed`, `(into {} (filter|remove|map (fn [[`, `subvec`, `.indexOf`, `(first (keep-indexed`, `1000000`, `60000`, `getSimpleName`/`ex-message`, `parseDouble`/`parse-long`, `(= 1 n)` plurals, and `setDaemon`/`ThreadFactory`.
