# Helper reuse: the shared helpers used where they fit, the copies made one

**Status:** In progress (phase 0 on `helper-reuse/integration`)   **Last verified against:** a42821f7
**Depends on:** none   **Supersedes:** none   **Related findings:** the four read-only reviews in this folder (`review-01-animation-routing.md`, `review-02-timeline-vibes-backend.md`, `review-03-events-state-input.md`, `review-04-views-css.md`), cited below as 01 A1, 02 B5 …

Tier 1 per lane (no saved format, wire format or API changes; the `state/migration.clj` edit is a move of three private helpers, pinned by `migration-test` and `persistent-test`). The owner approved the reviews' findings on 2026-12-07 with one rule: **type hints stay** (below).

## Start here

Phase 0 (the shared helpers) is done on `helper-reuse/integration`. The four lanes in §10 fork from it, each building its review's findings in its own files. Next is the lanes, then the integrator's merge and gate (`integrate` skill). Read `brief-lanes.md` first.

## The type-hint rule (the owner's, 2026-12-07)

A function that is type-hinted or primitive for speed keeps that shape:
- Never replace a `^double`/`^long` fn, a primitive loop, a hinted interop call or a `(double x)`/`(long x)` coercion with an Object helper (`u/clamp`, `u/seek`, `u/map-into`, `u/index-where` …) on the per-point or per-frame path.
- A helper that moves or becomes public keeps its hints and its return hint (`t/clamp-unit` kept `^double [^double v]`).
- A clamp on doubles becomes `Math/clamp` (bit-identical to `(max lo (min hi x))`, review 01 "Ran") or `t/clamp-unit`/`t/clamp-coord` (bit-identical to the `if` clamps), never `u/clamp`.
- The reflection baseline (`test-resources/reflection-baseline.edn`) never goes up, and `clj -M:<platform>:reflection` passes after every lane.

## 1. Current behaviour

The reviews list every site with file:line at a42821f7. The shared helpers they want did not exist or were broken:
- `u/seek` (`common/util.clj:190`) never took its chunked path for a vector (`(chunked-seq? [..])` is false); `u/remove-keys`/`remove-vals` (:116, :123) passed their arguments to `filter-keys`/`filter-vals` reversed; `->map` (:137) had its docstring after the arglist.
- No `index-where`, `insert-at`, `remove-at` or `and-list`: 4, 3, 9 and 8 private or inline copies (01 C3, 02 C4–C5, 03 B6, B9, 04 D).
- `mapv-same`, `update-same`, `update-vals-same` were private in `routing/refs.clj:45,53,369` and copied in `state/migration.clj:27,35,47`.
- `t/unit` (`animation/types.clj:79`) was private, so encoders kept copies (02 B1).
- `whole`/`tens` were copied in `services/show_clock.clj:188` and `backend/output_runtime.clj:237`, and the copies disagree on nil and NaN (02 B5).
- `show-at` was private twice (03 B4); the step-grid cursor fit was written in the handler and in `subs.clj:1970` (03 B7).

## 2. Root cause

The shared helpers were missing, private, or broken, so each area wrote its own; the reviews found ~150 sites.

## 3. Reuse / extend (phase 0, done)

| Helper | Where | Notes |
|---|---|---|
| `u/seek` | `common/util.clj` | now a `reduce` + `reduced` (vectors, maps, ranges, Java lists, no seq) |
| `u/remove-keys`, `u/remove-vals` | `common/util.clj` | arguments fixed; nil for a nil map, throw on a sorted map (as `filter-*`) |
| `u/assoc-some` | `common/util.clj` | a loop, no `partition` |
| `u/index-where [pred coll]` **NEW** | `common/util.clj` | index or nil; indexed walk for vectors |
| `u/insert-at [v i x]` **NEW** | `common/util.clj` | i clamped to 0..count |
| `u/remove-at [v i]` **NEW** | `common/util.clj` | i must be in range (throws, as the copies did) |
| `u/and-list [xs]` **NEW** | `common/util.clj` | "" / "a" / "a and b" / "a, b and c"; a caller with another empty text says so itself |
| `u/mapv-same`, `u/update-same`, `u/update-vals-same` (moved) | `common/util.clj` | migration's map guard kept |
| `t/clamp-unit` (was private `unit`) | `animation/types.clj` | `^double`, keeps NaN and -0.0 |
| `fit-guard/whole`, `fit-guard/tens` **NEW** | `animation/fit_guard.clj` | nil unless `cue-timing/finite` |
| `shows/show-at` **NEW** | `timeline/shows.clj` | |
| `step-grid/fit-cursor [params [r s]]` **NEW** | `routing/step_grid.clj` | |
| `worker/daemon-thread [name r]` **NEW** | `common/worker.clj` | `daemon-factory` built on it |
| `timing/ms->nanos`, `timing/nanos->ms` **NEW** | `common/timing.clj` | |
| deleted | `common/util.clj` | `filter-indexed`, `remove-indexed`, `filterv-indexed`, `removev-indexed`, `consv`, `merge-in`, `exception->map` (no caller, none wanted) |

## 4. Changes per namespace

Per lane, its review's findings, with these decisions made (the reviews' "owner's call" items):
- **-0.0:** no clamp family is merged across the other. A max/min clamp becomes `Math/clamp`; an `if` clamp becomes `t/clamp-unit`/`t/clamp-coord`. No bits change.
- **A swap the review marks "not equivalent"** is not made, except the bad-value fixes below.
- **Bad values (AGENTS.md):** a `number?`/`pos?` guard on a value from a file or device reads through `cue-timing/finite` or `/tempo`, each fix with a failing test first. Included: 02 E1–E7, B7 (not the safety stage); 03 A1–A6; 04 A1–A3, B1. An OSC float that isn't finite (03 A2) is read as an argument the parser can't read is today. The views' rate fix (04 A1, A2) adds no new limit: a rate or offset that isn't a finite number inside the long range is treated as not whole, so the existing non-whole path draws it.
- **Left as they are (owner's call, see §9):** 01 B `rig/split-width` ±Inf, 01 B/C6 `zone_remap`/`zone_patterns` NaN rate → default, 01 C8 Smart Size's whole-frame buffer, 02 A7 test-only `timing` fns, every safety-stage item.

## 5. State placement

No new state. 01 A1/A2 cache each type's defaults at registration (registries' runtime data, rebuilt on `register-*!`, so a reload stays right); what `registries/descriptor` publishes does not change.

## 6. Events and effects

None change.

## 7. Data examples and invariants

| Call | Result |
|---|---|
| `(u/index-where odd? [2 4 3])` | `2` |
| `(u/insert-at [:a :b] 9 :x)` | `[:a :b :x]` |
| `(u/remove-at [:a :b :c] 1)` | `[:a :c]` |
| `(u/and-list ["a" "b" "c"])` | `"a, b and c"` |
| `(fit-guard/whole ##NaN)` | `nil` |
| `(step-grid/fit-cursor {:zones [:a :b :c] :steps [[] [] [] []]} [7 9])` | `[2 3]` |

Invariants: no frame changes bits (contact sheets before and after for lanes A and B); no reflection or boxed-math warning is added; every behaviour change is a bad-value fix with its own test.

## 8. Tests

Phase 0: `laser-show.common.util-test` (NEW), `worker-test/daemon-thread-test`, `timing-test/ms-and-nanos-convert-test`, `fit-guard-test/whole-and-tens-read-only-finite-numbers-test`, `shows-test/show-at-reads-a-show-by-id-test`, `step-grid-test/fit-cursor-keeps-the-cursor-inside-the-grid-test`; `refs-test`, `migration-test`, `persistent-test`, `types-test` green. Each lane names its bad-value tests in its as-built note.

## 9. Out of scope / alternatives considered

Refactor in place (rule 12): no module is replaced. Owner questions for later, not blocking: rig split-width ±Inf (01 B), NaN zone-pattern rate → default (01 B, C6), Smart Size's buffer (01 C8), the test-only `timing` fns (02 A7), the safety-stage copies (01 E, 02 B7, 03 safety, 04 E).

## 10. Lanes and merge order

| Lane | Branch / worktree | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| A | `helper-reuse/animation` · `../laser-idn-worktrees/helper-reuse-animation` | `src/laser_show/animation/**`, `src/laser_show/routing/**` (not the safety-stage files) and their tests | the touched namespaces' tests, `effects-pin-test`, contact sheet before/after | phase 0 |
| B | `helper-reuse/timeline` · `../laser-idn-worktrees/helper-reuse-timeline` | `timeline/`, `vibes/`, `services/`, `backend/`, `output/`, `idn/`, `profiling/` and their tests | touched namespaces, `idn.reference-test`, `backend.output-lifecycle-test`, contact sheet before/after | A |
| C | `helper-reuse/events` · `../laser-idn-worktrees/helper-reuse-events` | `events/` (not `safety_guard.clj`), `state/`, `input/`, `triggers/`, `djlink/`, `rekordbox/`, `subs.clj`, `app.clj`, `dev_config.clj` and their tests | touched namespaces, `open-sweep-test` | B |
| D | `helper-reuse/views` · `../laser-idn-worktrees/helper-reuse-views` | `views/`, `css/` and their tests (unit and TestFX) | touched namespaces, targeted TestFX | C |
