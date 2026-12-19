# Routing index: each laser's groups, each group's lasers, and a tick composed once per cue

**Status:** Approved (2026-12-18; Q1–Q3 all ★)   **Last verified against:** 5b82f788
**Depends on:** none   **Supersedes:** none   **Related findings:** stress-200 02 F1, F2, F4 (`plans/2026-12-18-stress-200/02-routing.md`); 01 R2 (`01-render.md`)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist yet. Tier 1 by the planning guide's paths (routing and compose are pure and touch no saved file, wire format or lifecycle), written out in full because the algorithm needs examples, and because `refs-for` feeds audience gating (Q2).

## Start here

- **The ask (owner, 2026-12-18):** "an index that goes from projectors to all the zone groups they are part of, and a routing from a zone group to all the projectors it sends an image to."
- **Why:** at 200 lasers, each in its own group with its own picture, composing every laser's frame takes 6.7 ms of CPU a tick and grows with the square of the laser count (0.55 → 1.84 → 6.7 ms at 50 → 100 → 200 lasers, `stress-test/stage-times-at-200-lasers-test`, `test/laser_show/perf/stress_test.clj`, commit `103a8044`, M1, alone). Every 15th tick the show clock's cue warnings do the same 40,000 lookups again on the one thread that has to finish in 16.7 ms.
- **What changes:** the routing, built once per rig edit, gets the laser → groups index (`:groups-of`, NEW). The group → lasers index already exists (`:refs`) and stays. Each tick, every cue's pictures are sent to their lasers once, by walking each frame key's groups out to their lasers (`compose/fan-out`, NEW), instead of every laser scanning every key. The output doesn't change: the same frames for the same lasers, pinned before the change.
- **Next is** the owner's answers to Q1–Q3, then phase R1.

## 1. Current behaviour

### 1.1 The routing, built once per rig edit

`rig/routing` (`routing/rig.clj:401-424`) returns:

```clojure
{:refs     {ref [[pid region side] …]}          ; group → its lasers: ref-entries, rig.clj:341-354
 :by-laser {ref {pid [[pid region side] …]}}    ; the same, grouped by laser: rig.clj:405-406
 :outputs  {pid {:index :scan-rate :fit :regions :decimate-budget …}}}
```

The show clock rebuilds it only when one of `:rig :projectors :zone-groups :projector-effects :drivers` isn't `identical?` (`rig/cached-routing`, `rig.clj:440-448`; called from `show-clock/routing-step`, `services/show_clock.clj:167-174`).

So **group → lasers already exists**: `(:refs routing)`, read through `rig/resolve-ref` (`rig.clj:426-430`). **Laser → groups doesn't exist in the routing.** It exists elsewhere, worked out a second time from app state: `rig/compute-refs` (`rig.clj:450-463`) and `rig/refs-for` (`rig.clj:467-479`), cached in a global atom `!refs` (`rig.clj:465`) keyed on `:projectors` and `:rig` only. Its callers are `rig/reaching` (`rig.clj:481-489`) and `rig/refs-reaching` (`rig.clj:491-496`), read by the vibe library's audience rule (`vibes/library.clj:75-82`, `:428-436`).

### 1.2 Each tick, each laser

`frame-service/laser-frames` (`services/frame_service.clj:475-482`) makes one delay per laser of the routing. Each laser's engine thread forces its own (`backend/multi_engine.clj:222-227`), which runs `compose/projector-frame` (`routing/compose.clj:178-194`). For each cue, `pictures` (`compose.clj:104-105`) calls `contributions` (`compose.clj:74-88`):

```clojure
(->> zone-frames                              ; every key of the cue, for every laser
     (keep (fn [[k f]] … (u/mapcatv #(rig/resolve-ref-for routing % pid) (rig/key-refs k)) …))
     (in-key-order (comp first :keys)))
```

### 1.3 Each 15th tick, on the show clock thread

`show-clock/status-step` (`show_clock.clj:139-165`) calls `compose/cue-warnings` (`compose.clj:232-255`) when the frame stats are due (every `show-time/frame-stats-interval-ms`, 250 ms, `animation/show_time.clj:77-81`). For every cue and every laser it calls `cue-points` (`compose.clj:196-202`), which calls `pictures` again.

## 2. Root cause

Composition goes from the laser to the keys: each of L lasers looks at every one of K keys in every cue, to find the few that reach it. The work is L × K per tick (40,000 key lookups at 200 lasers with 200 keys), where the routing already knows, for each group, which lasers it reaches. The same L × K runs again in the cue warnings on the show clock thread, the one thread whose tick must finish in 16.7 ms.

From the stage probe's three rows, a fit of `a·N + b·N²` gives b ≈ 150 ns per laser-key pair and a ≈ 3.5 µs per laser: about 6.0 of the 6.7 ms at 200 lasers is the N² term (02 §0). By reading, most of each pair is allocation (a `[k]` vector, a transient and transducer closures), about 400–500 B a pair, 16–20 MB a tick (*unverified*, 02 F1). The cue warnings' 40,000 pairs, about 6 ms on every 15th tick, match the gap between the tick's median (8.1 ms) and p95 (14.2 ms) (02 F2, 01 R2).

A smaller cousin: building the routing is groups × lasers too. `ref-entries`' `members` filters the whole order once per custom group (`rig.clj:347-350`), and `compute-refs`' `in?` scans each automatic group for each laser (`rig.clj:454`). It runs only on a rig edit, but a safety-zone drag is one edit per mouse event, on the show clock thread (02 F4).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `:refs` in `rig/routing` (`rig.clj:401-424`), `rig/resolve-ref` (`rig.clj:426-430`) | **The group → lasers index.** `fan-out` walks each key's refs out through it. Unchanged. |
| `rig/compute-refs` (`rig.clj:450-463`) | Its rule (All unless excluded, then the laser's custom groups in its own order, then its automatic groups in `auto-refs` order, then its own group) becomes `rig/groups-of` (NEW), from the routing's inputs. |
| `compose/contributions`, `merge-pictures`, `region-of`, `agreed`, `in-key-order`, `compare-keys` (`compose.clj:34-102`) | `fan-out` returns, for each laser, exactly the list `contributions` returns. `contributions` stays, as the one-laser reference and for its tests. |
| `compose/plan-of`, `pieces`, `plan-points`, `tagged-apart?` (`compose.clj:107-176`) | Unchanged; they take a laser's pictures however they were found. |
| `frame-service/laser-frames` delays (`frame_service.clj:475-482`) | Keep one delay per laser, and add one shared delay of the tick's per-cue pictures, which each laser's delay reads. |
| `rig-shows-route-as-recorded-test` (`test/laser_show/routing/rig_shows_test.clj:93`), `sent-frames-as-recorded-test` (`test/laser_show/backend/sent_frames_golden_test.clj:97`) | The goldens pinning that every laser draws what it drew before. |
| `stress-test/stage-times-at-200-lasers-test` (`test/laser_show/perf/stress_test.clj`) | The before and after numbers. |

## 4. Changes per namespace

**R1: the laser → groups index in the routing.**
- `laser-show.routing.rig` (existing):
  - `groups-of` (NEW, `[inputs]`, inputs from `rig-inputs`, `rig.clj:275-289`): `{pid [ref …]}` for every enabled laser, in `refs-for`'s order. Built by inverting `auto-groups` once (one pass over its entries) instead of `compute-refs`'s scan of every automatic group for every laser (`in?`, `rig.clj:454`).
  - `routing` (`rig.clj:401-424`): adds `:groups-of (groups-of inputs)`.
  - `ref-entries` (`rig.clj:341-354`): each custom group's members from one pass over `member-of`, instead of `members` filtering the whole order once per group (`rig.clj:347-350`, L × G at a rebuild). Same entries, same order.
  - `compute-refs` (`rig.clj:450-463`): deleted; `refs-for` (`rig.clj:467-479`) reads `groups-of`, keeping its identity cache (Q2).
- No per-tick caller needs `:groups-of` (R2 composes from group to laser). It is what a reader asks "which groups is this laser in": `refs-for`, and next the space-time plan's per-laser delay and the projection-geometry plan's zones (§9).

**R2: send each cue's pictures to their lasers once.**
- `laser-show.routing.compose` (existing):
  - `fan-out` (NEW, `[zone-frames routing]`): `{pid [contribution …]}`. Sorts the cue's lit keys once by `compare-keys`, then for each key, for each of its refs, for each entry of `(:refs routing)`, collects that laser's regions and sides; a key adds one contribution per laser it reaches, as `contributions` makes it. A laser nothing reaches is absent.
  - `cue-pictures` (NEW, `[cues routing]`): one `{pid [picture …]}` per cue, `merge-pictures` of `fan-out`.
  - `projector-frame` (`compose.clj:178-194`): a 4-arity `[cues pictures routing pid]` reads pid's pictures from `pictures`; the 3-arity, kept for tests and one-off callers, is `(projector-frame cues (cue-pictures cues routing) routing pid)`.
  - `cue-warnings` (`compose.clj:232-255`): one `fan-out` per cue, then each laser's `plan-points` from its slice, instead of `cue-points` per laser. `cue-points` (`compose.clj:196-202`) stays for its callers and tests.
- `laser-show.services.frame-service` (existing):
  - `laser-frames` (`frame_service.clj:475-482`): one shared `(delay (compose/cue-pictures cues routing))`; each laser's delay passes it to `laser-frame`.
  - `laser-frame` (`frame_service.clj:465-473`): a 4-arity taking the tick's pictures; the 3-arity stays for `multi_engine.clj:227` (no `:composed` in the snapshot) and tests.

**R3: measure.** Run `stress-test` before and after, alone; put the numbers in §8 and the commit.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:groups-of` in the routing (NEW) | runtime: the routing cache in `show-time/!runtime` `:routing-cache`, and each tick's snapshot `:routing` | the show clock thread, `rig/cached-routing` via `routing-step` (`show_clock.clj:167-174`), only on a rig edit | no |
| the tick's shared pictures delay (NEW) | runtime: closed over by each laser's delay in the snapshot's `:composed` | made by the show clock thread (`laser-frames`), forced by the first engine or the preview that reads a laser | no |
| `rig/!refs` (`rig.clj:465`) | unchanged: a global identity cache | `refs-for` | no |

No app state, no saved file, no event.

## 6. Events and effects

None. Every change is a pure fn or a delay inside the tick's snapshot.

## 7. Data examples and invariants

The rig in every example (checked against `contributions` and `refs-for` at `0636c4ed`):

```clojure
{:projectors {:p1 {:host "10.0.0.1" :enabled? true :zone-groups []}
              :p2 {:host "10.0.0.2" :enabled? true :zone-groups [:g1]}
              :p3 {:host "10.0.0.3" :enabled? true :zone-groups [:g1 :g2]}}
 :rig {:order [:p1 :p2 :p3]}                    ; 3 lasers: p2 is the split middle
 :zone-groups {:g1 {:name "G1"} :g2 {:name "G2"}}}
;; (:refs routing), the group → lasers index, today:
{:all [[:p1 nil nil] [:p2 nil nil] [:p3 nil nil]]
 :auto/left [[:p1 nil nil] [:p2 :L nil]]   :auto/right [[:p2 :R nil] [:p3 nil nil]]
 :auto/center [[:p2 nil nil]]   :auto/odd [[:p1 nil nil] [:p3 nil nil]]   :auto/even [[:p2 nil nil]]
 :g1 [[:p2 nil nil] [:p3 nil nil]]   :g2 [[:p3 nil nil]]
 :auto.laser/p1 [[:p1 nil nil]]   :auto.laser/p2 [[:p2 nil nil]]   :auto.laser/p3 [[:p3 nil nil]]}
```

**E1, `:groups-of`:**
```clojure
{:p1 [:all :auto/left :auto/odd :auto.laser/p1]
 :p2 [:all :g1 :auto/left :auto/right :auto/center :auto/even :auto.laser/p2]
 :p3 [:all :g1 :g2 :auto/right :auto/odd :auto.laser/p3]}
```

**E2, `fan-out`** of `{:all A, :g1 B, [:g1 :g2] C, :auto/left D, :ghost E, :g2 []}` (frames shown by name):
```clojure
{:p1 [{:keys [:all] :frame A :region nil :side nil} {:keys [:auto/left] :frame D :region nil :side nil}]
 :p2 [{:keys [:all] :frame A …} {:keys [:g1] :frame B …}
      {:keys [:auto/left] :frame D :region :L :side nil} {:keys [[:g1 :g2]] :frame C …}]
 :p3 [{:keys [:all] :frame A …} {:keys [:g1] :frame B …} {:keys [[:g1 :g2]] :frame C …}]}
;; :ghost reaches no laser; :g2's empty frame adds nothing; [:g1 :g2] reaches p3 through both
;; groups and is still one contribution; key order is :all, :g1, :auto/left, then the vector key.
```

**E3, p2 off and p3 excluded from All:**
```clojure
:groups-of {:p1 [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :auto.laser/p1]
            :p3 [:g1 :g2 :auto.laser/p3]}               ; no :p2 key
fan-out    {:p1 [{:keys [:all] :frame A …} {:keys [:auto/left] :frame D :region :L …}]   ; the only laser in E: halves
            :p3 [{:keys [:g1] :frame B …} {:keys [[:g1 :g2]] :frame C …}]}
```

**E4, the stress rig** (200 lasers, each in `:stress-g<k>`, 200 keys): each key reaches one laser, so `fan-out` visits 200 entries and each laser's list has one contribution. Today `contributions` looks at 40,000 laser-key pairs.

**E5, a cue with no lit key** (`{}` or every frame empty): `fan-out` is `{}`; `projector-frame` is nil for every laser.

**Invariants (the tests):**
1. For every routing r, cue zone-frames zf and pid in `(:outputs r)`: `(get (fan-out zf r) pid [])` = `(contributions zf r pid)`.
2. For every state s and pid: `(get (:groups-of (routing-on s)) pid)` = `(refs-for s pid)` at `0636c4ed` (nil for an unknown or disabled laser).
3. `(:refs r)` and `(:by-laser r)` are unchanged by R1.
4. Every laser's frame through `laser-frames` is `=` to `(projector-frame cues routing pid)` at `0636c4ed`, for every cue set in `rig-shows`.
5. A key contributes at most once per laser; a laser's contributions are in `compare-keys` order.

## 8. Tests

Pinned before the change (R1's first commit, green on the old code):
- `laser-show.routing.compose-test/fan-out-is-contributions-for-every-laser-test` (NEW): invariant 1 over the E2/E3 rigs, `rigs/shared-rig`, `rigs/rig-state 200` with a group each, and a seeded walk (`laser-show.test-support.walk`, `COMPOSE_FUZZ_SEED`) of random rigs (on, off, excluded, halves, middle policies, groups) and random keys (single refs, vectors, unknown refs, empty frames); written against `contributions` first, so it fails until `fan-out` exists.
- `laser-show.routing.rig-test/groups-of-is-refs-for-test` (NEW): invariant 2 over the same rigs.
- `laser-show.routing.rig-test/ref-entries-unchanged-test` (NEW): invariant 3, `ref-entries` of the seeded rigs `=` a golden recorded at `0636c4ed` (`test-resources/routing/ref-entries-golden.edn`, NEW).
- Existing, unchanged: `rig-shows-test/rig-shows-route-as-recorded-test` (`test/laser_show/routing/rig_shows_test.clj:93`), the whole of `laser-show.routing.compose-test` (`cue-warnings-*`, `composition-invariants-test` `:392`), `laser-show.routing.rig-test` (`refs-for-order-test` `:172`, `refs-for-is-cached-by-identity-test` `:189`, `refs-for-disabled-is-nil-test` `:203`, `refs-reaching-test` `:209`, `ref-entries-test` `:133`), `laser-show.vibes.library-test/audience-rule-matches-what-the-routing-reaches-test` (`:615`), `frame-service-test` (`laser-frames`, `:455-475`), `laser-show.backend.sent-frames-golden-test/sent-frames-as-recorded-test` (`:97`).

After:
- `laser-show.services.frame-service-test/laser-frames-compose-the-tick-once-test` (NEW): with `compose/cue-pictures` counted by a `with-redefs` wrapper, forcing every laser's delay calls it once; a tick no laser is read from calls it never.
- `laser-show.routing.scale-test`: a 200-laser case with one group each, its frames `=` the 3-arity `projector-frame`.
- Numbers: `clj -M:mac-arm:test-timing stress` before R1 and after R2, alone; the "every laser's frame" row at 50 / 100 / 200 lasers should grow linearly, not with the square (*unverified*). Also `clj -M:mac-arm:test scorecard`, with a NEW metric `tick-pictures-200` (bytes per `cue-pictures` + every laser's `projector-frame` on the stress rig), lowered in R3's commit.

## 9. Out of scope, and alternatives considered

- **Other plans that touch compose.** `plans/2026-12-15-projection-geometry/00-plan.md` P5 keys `:by-laser` entries by zone id, and `plans/2026-12-15-space-time-modulation/00-plan.md` S5 gives a cue per-laser frames (`frames-for`). Both read a laser's pictures; `fan-out` is where they would plug in (Q3).
- **More readers of the indexes, later.** `rig/ref-marks` and `rig/matrix` (`rig.clj:523-561`), `subs/routing.clj` `ref-reach` (`:28-33`) and the routing rebuilt without a cache by `target-steps` (`routing/target_steps.clj:275`) could read `:groups-of` and `:refs` instead of walking entries (02 F4, F5, index §5–7). They're UI-thread costs on a rig edit, not per tick; a follow-up once R1 lands.
- **`:by-laser`.** After R2 its only readers are `resolve-ref-for` for one laser (`contributions`, `heaviest-item`). It stays; dropping it is a later cleanup.
- **The other three stress sections** (the render, the engine threads, the wire) are lanes 1, 3 and 4 of `plans/2026-12-18-stress-200/`.
- **Pull instead of push.** Each laser reads its groups (`:groups-of`), and each cue keeps a group → keys index (NEW, per tick); a laser gathers its keys, removes the ones two of its groups share, and sorts them. It uses both indexes, and spreads the gather over the engine threads, but each laser still sorts and dedupes, and the per-cue index is a second per-tick structure. Push builds every laser's list, already in order, in one pass over the keys the cue has. Rejected, but Q1 asks.
- **Cue warnings from the tick's composed frames.** `projector-frame` could return each cue's `plan-points` with its frame, and `cue-warnings` read the `:composed` delays the engines already forced (02 F2). It removes the second composition outright, but couples the warnings to the engines' delays (a warning read with no engine streaming forces every laser's compose), and changes `laser-frame`'s return. With `fan-out`, the warnings cost O(keys + entries) a cue, so this isn't needed.
- **Fan-out on the show clock thread, eagerly.** Simpler than a shared delay, but it adds to the one serial tick, and a tick no engine reads (offline render, a dark show) would pay for it. Rejected.
- **Replace or refactor (rule 12):** refactor in place. `contributions`, `cue-points` and the 3-arity `projector-frame` and `laser-frame` keep their signatures and results; only the hot callers move to the shared pictures.

## 10. Lanes and merge order

One lane: the phases share `compose.clj` and the tick's shape (AGENTS.md § Parallel Agents: one agent for phases that share one function or state shape).

| Phase | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| R1 | `routing-index/r1` | `rig.clj` `groups-of`, `ref-entries`, `refs-for` | `laser-show.routing.rig-test`, `laser-show.vibes.library-test`, the three NEW pins | — |
| R2 | `routing-index/r2` | `compose.clj` `fan-out`, `cue-pictures`, `projector-frame`, `cue-warnings`; `frame_service.clj` `laser-frames`, `laser-frame` | `laser-show.routing.compose-test`, `rig-shows-test`, `frame-service-test`, `scale-test`, `sent-frames-golden-test` | R1 |
| R3 | `routing-index/r3` | the numbers, the scorecard metric | the stress probe and the scorecard, alone | R2 |

Each phase looks at a frame contact sheet before and after (AGENTS.md § Testing, Frames): `rig-shows` sheets of every laser should match pixel for pixel.

## Questions for the owner

- **Q1. Compose from the group out, or from the laser in?** Both give each laser the same frame; this is only how the work is done each tick.
  - ★ **(a) Push from each group to its lasers** (`fan-out`, through the group → lasers index). One pass over the keys a cue has; each laser's list comes out in order. Leaves `:groups-of` with no per-tick reader.
  - (b) Pull: each laser reads its groups (`:groups-of`) and looks its keys up in a per-cue group → keys index. Uses both indexes each tick; each laser sorts and dedupes its own list; a second per-tick structure.
  - Blocks R2.
- **Q2. Does the vibe library's audience rule read the new index?** `refs-for` decides which groups count as reaching the audience (`vibes/library.clj:75-82`), so this is audience gating.
  - ★ **(a) Yes, through `refs-for`, pinned first:** `compute-refs` is deleted and `refs-for` reads `groups-of`, after `groups-of-is-refs-for-test` and the library's audience tests pass on the old code. One rule for "which groups is this laser in". `refs-for` keeps its identity cache (its callers take app state, not a routing), and `reaching` keeps its branch for a laser that is off, which the routing leaves out (`rig.clj:481-489`).
  - (b) No: `refs-for` and `compute-refs` stay as they are, and the routing's `:groups-of` is a second derivation of the same rule.
  - Blocks R1's last step.
- **Q3. Land this before or after the projection-geometry P5 and space-time S5 phases?** Both change how a laser picks its pictures.
  - ★ **(a) Before:** a small, output-neutral change with its pins; P5 and S5 then extend `fan-out` (each says so in its plan when it next runs).
  - (b) After: they land on today's `contributions`, and this plan rebases onto them.
  - Blocks nothing in R1.

Reply all ★, or name the ids you'd change.
