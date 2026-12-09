# 04 · Architecture lens: pure dirs and the output path (shrink review)

**Status:** Review (2026-12-09)   **Read at:** `8bc1b89c` (= `e842569c` + the brief; no `src/` change)
**Lens:** `architecture-review` skill, perspective 03 (`animation/`, `routing/`, `timeline/`, `vibes/`, `triggers/`, `djlink/`, `rekordbox/`) plus the output path the owner named (`idn/`, `output/`, `backend/`, `services/`, `input/`, `profiling/`): 116 files, 29,724 lines (*Ran* `wc -l`).
**Method.** *Ran*: the churn ranking (skill § Scope first); `clj -M:callgraph graph` once (14,433 nodes, 56,980 edges, written to `/tmp/shrink04/cg`), then `ns-single` and `dead` over that file; a Python pass over the graph for public vars with no caller outside their own namespace, and their docstring lines (`/tmp/shrink04/self2.py`); a require-edge pass per directory (`/tmp/shrink04/edges.py`); a pass-through scan (`/tmp/shrink04/pass.py`); `rg` for every "no caller" or "never set" claim. *Read*: everything else. No tests, no kondo run, no REPL.
Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `scripts/` or `.clj-kondo/`.

## 1. Summary

Through the deletion test, the output path's biggest piece of weight is **an IDN capability no user can reach**: application-layer fragmentation. `output/driver.clj:196` hard-codes `:fragmentation-enabled? false` for every IDN projector, and nothing in the app sets it, so `idn/fragmentation.clj` (280 lines), its branches in `idn/driver.clj`, and about 450 test lines run only in tests (F1). The second, repo-wide, is **interface width**: 57 public fns in scope have no caller outside their own namespace, not even a test. Making them private removes their docstrings (AGENTS.md: no private var has one), about 160 net lines here and about 680 across `src/` (F2). The third is a concept spread over about 25 sites, **"IDN is not like other drivers"**. It is real, but folding it is an L job that touches the saved rig format, so it goes to the owner as a question (F3). The pure dirs are already tight. Pass-throughs are gone (the scan found only `output/api.clj`'s facade, which is meant to be one), and the 2026-12-07 review already owns their registrations and copies. What's left is a stale gate plan (F4) and small items. **Verified total: ~465 src / ~450 test lines if the owner says yes to F1, and ~195 src without F1 (≈680 if F2 is applied repo-wide).** F3 is unverified (~100 by eye).

## 2. Findings

### F1. IDN application-layer fragmentation can't be turned on: 300 src lines that only tests run
**Badge:** Strong (deletion test) · **Severity:** High · **Saves:** src ~305, test ~450 · **Effort:** S · **Risk:** low for behaviour (nothing changes on the wire, since no path sends a fragment today); it needs an owner decision, because it removes a spec capability (IDN-Stream §6) · *Ran* (rg), *Read*

- **Why it can't run.** `driver/idn-config` builds every IDN projector's config with `:fragmentation-enabled? false` (`output/driver.clj:196`, since `32cad72a`; before that the key was absent, which also meant off). `rg fragmentation-enabled\?` over `src` finds no other writer: no projector field, no setting, no handler, no migration. The 2026-12-03 review already noted that "no projector config sets" it (`plans/2026-12-03-improvement-review/04-output-pipeline.md:23`), but nobody proposed deleting it.
- **What only tests reach:**
  - `idn/fragmentation.clj` (280 lines, all of it);
  - in `idn/driver.clj`: the fragmentation branch of `create-idn-stream-packets` (`:106-113`), `wire-duration-us`'s branch (`:91`), `:target-mtu` and `:fragmentation-enabled?` in `open` (`:35`, `:51-52`), `describe`'s "fragmentation=" (`:63-67`), `DEFAULT_TARGET_MTU` (`:32`), the ns docstring's paragraph (`:11-12`) and the require (`:21`). About 20 lines.
  - in `output/driver.clj`: `:target-mtu` and `:fragmentation-enabled?` (`:195-196`), `frame-limit`'s `when-not` (`:237`) and its docstring clause (`:231`).
- **Tests that go with it** (AGENTS: "a test only for dead code goes with the code"):
  - `test/laser_show/idn/fragmentation_test.clj` (291);
  - `wire_property_test.clj:228-335`, `idn-fragmented-round-trip-test` and its helpers (~108);
  - `output_watch_test.clj:49-66` (~18);
  - `services/reproduction_test.clj:87-107`, its "IDN Fragmentation" block, and its require (`:6`) (~22);
  - the fragmentation cases and keys in `output/driver_test.clj:153`, `:159`, `:164`, `idn/driver_test.clj:28`, `:126`, and `test_support/engines.clj:23-42` (~12).
- **What stays:**
  - `streaming_engine`'s `:fragments-sent` stat (`:65`, `:315`). LSPS also returns `:transfers` > 1 (`output/lsps.clj:178-190`), so the stat still counts something.
  - The oracle files: `test-resources/idn-reference/` has no fragmented capture (its README's "IP fragments" are IPv4 fragments, `:28`, `:71`).
  - `idn-mock-receiver`'s pin is untouched.
- **Interface before:** `fragmentation/needs-fragmentation?`, `frame->fragmented-packets`, `DEFAULT_TARGET_MTU`, plus the driver config keys `:target-mtu` and `:fragmentation-enabled?` (C-contract config for `:idn`). **After:** none of these. The IDN config is `{:host :port :service-id :channel-id :output-config}`.
- **Knock-on:** half of consolidation 05 F10 (the packet-copy tail at `fragmentation.clj:180`, `:220`) and tech-debt/07 P1's fragmentation edits (`MAX_FRAGMENTS_PER_FRAME`, `fragment-count`) become moot.
- **Evidence (60 Hz):** the per-frame path loses one `and` per frame (`:106`). Nothing changes shape on the send path: give the scorecard's `encode` line before and after, or say *unverified*. No speed claim is made.
- **Pins:** `laser-show.idn.reference-test`, `encoder-wire-test`, `wire-property-test` (the unfragmented walk), `idn.driver-test`, `output.driver-test`, `backend.idn-stream-test`, the output-runtime walk at its default seeds.
- **Owner question (Q1):** (a) ★ delete it; git keeps it if a projector setting for it is ever wanted (§6.2 prefers the transport's fragmentation, which is why it is off); (b) keep it, and give it a projector field so it can be reached (adds code); (c) keep it as it is: unreachable, and tested.

### F2. 57 public fns in scope have no caller outside their namespace, and each one carries a docstring
**Badge:** Strong (interface width: every one is "everything a caller must know" for no caller) · **Severity:** Med · **Saves:** src ~160 here (194 docstring lines, less 34 that F1 deletes anyway; another ~35 of them, in `hello.clj` and `generators.clj`, overlap tech-debt/07 P1 and consolidation 03 F4); about 680 across `src/` · **Effort:** S (mechanical) · **Risk:** none at runtime · *Ran*

- **What.** The call graph (`/tmp/shrink04/self2.py` over `clj -M:callgraph graph`) lists every public var with no `src`, `dev` or `test` caller outside its own namespace. In scope, 192 vars match. Most are constants with no docstring, such as `stream/TAG_*` and `lsps/VERSION`. Making those private saves nothing, and the 2026-12-07 decision keeps the IDN constants public (`.clj-kondo/config.edn:106-108`). The fns are where the saving is: 57 of them have docstrings, 194 lines in all (not counting `jfr_profiler`, `djlink_sim` and `fragmentation`). AGENTS.md says "no private var has one", so `defn-` means deleting each docstring. `laser-show.comments-test` enforces that.
- **Largest** (file:line, docstring lines):
  - `idn/fragmentation.clj:135` (14) and `:185` (20): these go with F1 instead;
  - `idn/hello.clj:321` `enumerate-device-services` (13) and `:105` (6): tech-debt/07 P1's file, so do it with P1;
  - `animation/modulator_evaluators.clj`: `compile-pos-x` `:306`, `compile-pos-y` `:323`, `compile-radial` `:340`, `compile-angle` `:382` and `eval-unified-keyframe-param` `:249`, 8 each (40);
  - `output/lsps.clj`: `open` `:126`, `send-frame!` `:157`, `close!` `:199` and `describe` `:228` (16). The `driver` map is their only reader;
  - `timeline/recording.clj`: `pass-quiet` `:128`, `capture-entries` `:210`, `count-in-beat` `:388`, `live-voices` `:169`, `look-set` `:179`, `look-entries` `:188` and `armed` `:110` (20);
  - `timeline/model.clj:1010` `comp-take` (6); `animation/effects/curves.clj:39` (6); `animation/presets.clj:21` `color-params` (6); `cue_timing.clj:23` (5); `types.clj:84` `unit-box` (5); `routing/zone_remap.clj:214` `rekey` (4); `routing/targets.clj:477` (3); `routing/rig.clj:213`, `:242` and `:248` (5); `rekordbox/apply.clj:38`, `:46` and `:84` (4); `vibes/watchdog.clj:34` (3) and `vibes/rotation.clj:37` (2); the rest are 1–3 lines each.
  - The full list is the script's output. Reproduce it with the graph command above, then the script.
- **Left out on purpose:**
  - the safety stage (`test_pattern.clj` `min-brightness`/`max-brightness`, `safety.clj`, `frame_rules.clj`): report only;
  - `profiling/jfr_profiler.clj` (consolidation Q2) and `input/djlink_sim.clj` (kept as a REPL tool, `10-dead-input.md:61`);
  - `output/api.clj`, the add-on API.
- **Repo-wide** (same script, every `src/` namespace): 396 vars, of which about 680 lines are docstrings. Most of it is `views/` (200) and `events/` (139), which belong to the other lenses. The numbers are here so they don't count them a second time.
- **Keep it from coming back:** `scripts/callgraph.clj`'s `dead` command reports `test-only`, `dev-only` and `none`. A fourth kind, `internal` (public, with callers only inside its own namespace), is about 15 lines in the script. The deslop and quality-review skills can then name it. Don't make it a kondo error: a public fn is sometimes kept on purpose as a seam (`compose/cue-plan`, 03 F13).
- **Interface before:** each namespace's public list. **After:** the same list less these 57 (and less the constants, if the owner wants that too). No caller changes, by construction.
- **Pins:** `laser-show.comments-test` (the docstrings must go in the same commit), `laser-show.docs-test` (a doc may name one of them: it still resolves), kondo on `src test`.

### F3. "IDN is not like the other drivers" is written at about 25 sites in 10 namespaces
**Badge:** Worth exploring (it pays only if drivers keep changing; the projector and driver files churn: `output/driver.clj` 19 commits and `idn/driver.clj` 18 in two months) · **Severity:** Med · **Saves:** src ~100, unverified (by eye) · **Effort:** L · **Risk:** medium: it touches the saved rig format (planning-guide rule 1: a migration) · *Read*

- **The concept.** An IDN projector keeps its config in its own keys (`:host`, `:port`, `:service-id`, `:output-config`) and is identified by host and service. Every other driver keeps it in `:driver-config`, identified by `[driver device-key output-id]`. The registry does hold `idn-driver/driver` (`output/driver.clj:449`), but most readers step around it:
  - **Config:** `output/driver.clj:182-200` (`idn-bit-depth`, `idn-config`), `:213-217` (`projector-config` skips the lookup), `:236-238` (`frame-limit`), `:348-352` (`summary-parts`).
  - **Discovery:** `output/discovery.clj:59-77` (`idn-devices` is IDN's discoverer, but not the driver's `:discover`), `:142`, `:172-175` (assoc'd in by hand, then removed from the registry list).
  - **Runtime:** `backend/output_runtime.clj:67` (`wanted`).
  - **Rig and save:** `routing/rig.clj:168-169` (a private `idn?`), `:470`; `state/rig_file.clj:90`.
  - **UI read side:** `subs.clj:943`, `:956-958`, `:984-986`, `:1670`, `:1705`.
  - **Handlers:** `events/handlers/projector.clj:65-67`, `:149`, `:214`, `:241`, `:269`, `:284-285`, `:346`, `:448`.
- **Copies that can drift:** "a projector's driver, `:idn` without one" has a home, `driver/projector-driver-id` (`output/driver.clj:168-171`). It is still written inline as `(:driver p :idn)` at `rig.clj:169`, `:470`, `rig_file.clj:90` and `projector.clj:149`, `:448`, and as `(or driver :idn)` at `subs.clj:956`, `:1670` and `projector.clj:284`. Pure `routing/` can't require `output.driver` once tech-debt/05's gate lands (its runtime-layer pattern bans `output.` except `scan-rate`). So the one home belongs in `routing/rig` (which has `idn?` already) or `output/scan_rate`'s sibling.
- **The deep version:** IDN projectors are stored like every other driver's output, `{:driver :idn :driver-config {:host :port :service-id :output-config}}` with identity `[:idn host service]`. `idn/driver.clj` gets a `:discover` that returns the standard device shape, with its services as `:outputs`. Most of the sites above then fall to the generic path. **Interface after:** `projector-config`, `frame-limit`, `summary-parts`, `discovery/scan` and `wanted` have no `:idn` arm. **What blocks it:** a rig-file migration, the projector cards' IDN details (unit id, relays, status: `discovery.clj:62-71`), and scan matching by host (`projector.clj:214`, `:448`).
- **Quick win inside it (S, ~0 net lines, locality):** one public `rig/driver-id` that the eight inline copies call. `driver/projector-driver-id` calls it (or `output.driver` keeps the one `defn` and `routing` gets its own).
- **Owner question (Q2):** (a) ★ only the quick win now; plan the migration when the next driver feature touches projector identity; (b) plan the migration now; (c) leave it.

### F4. tech-debt/05's gate lists are stale: four edges and one runtime store it doesn't know about
**Badge:** Strong (a real dependency leak, and a plan that would go red as written) · **Severity:** Low (0 lines; it stops wasted work) · *Ran* (edge pass, rg)

tech-debt/05 phase 3 (Proposed, verified at `70b87435`) would add a kondo runtime-layer ban and an `atom`/`locking` ban to the pure dirs. Since `70b87435`:
- **`animation/ilda_store.clj`** (NEW, 2026-12-08) keeps a `defonce` atom (`:27`) and `AtomicLong`/`AtomicReferenceArray`s (`:45-46`). Files enter it through `state/ilda_files.clj:33`, and the render caches its decodes there through `animation/ilda.clj:251`, on the clock thread. It is a runtime store in a pure dir, and the gate's exemption list (effects, modulator-registry, rig, targets) doesn't have it. Add it to the exemptions with a reason (it is a decode cache, like `calibration.clj`'s LUTs).
- **`animation/modulator_evaluators.clj:18` requires `input.store`** (`ff456782`, 2026-12-07), only for the pure `store/store-key` (`:151`, `:160`). The gate's `input\.` pattern would flag it. Move `store-key` (4 lines) to `input/events.clj` or `triggers/`. The store's atom stays where it is.
- **`triggers/bindings.clj` requires `input.events`** (`e1c11028`). That is fine today. But the gate puts `triggers` in `pure-code` with `input\.` banned, so it would flag this too. `input/events.clj` is pure constructors, so exempt it by name.
- **`vibes/engine.clj` requires `events.helpers`** (`:44`). The `handler-free` group leaves it out on purpose (`.clj-kondo/config.edn:146`, "until tech-debt/02"). The plan names it (`05-pure-dirs-runtime.md:250`). It is still open.
- **An edge the rule implies but kondo doesn't enforce:** AGENTS.md calls `triggers/` pure, but the `pure-code` group (`config.edn:143`) leaves it out. Adding `triggers` to the pattern passes today: its only cross-dir require is `input.events`, which is not device-io. This is tech-debt/05 phase 3's first line, and it can land alone now (S).
- **Fix:** re-verify tech-debt/05 § 4 Phase 3 against HEAD before it is built. This is the "stale lists in open plans" theme of the 2026-12-07 overview § 2.

### F5. Small items found on the way
**Severity:** Low · *Read*
- **`output/discovery.clj:170`** `:or {timeout-ms TIMEOUT_MS}`: an `or` default (AGENTS: defaults). Its one caller is the `:discovery/scan` effect (`events/core.clj:430`), which passes the caller's opts through. Put the default where the opts are made, and `TIMEOUT_MS` can stay as that one default. ~0 lines; a rule fix.
- **The scan-rate concept lives in four places:** `stream/MIN|MAX|DEFAULT_SCAN_RATE` and `clamp-scan-rate` (`idn/stream.clj:409-430`), `output/scan_rate.clj` (`clamp`, `clamp-to-range`, `of-projector`), `driver/default-scan-rate` (`output/driver.clj:366-372`), and `streaming_engine.clj:147`'s own `(or (stream/clamp-scan-rate …) DEFAULT_SCAN_RATE)` in the test-only `create-engine`.
  - `default-scan-rate` (one caller) fits in `scan_rate.clj`, for locality: ~0 lines.
  - The bounds are a safety-stage limit ("the scan-rate bounds"): **report only**. Nothing here moves a value.
- **`:api 1`** is still a literal in both built-in driver maps (`idn/driver.clj:195`, `output/lsps.clj:239`), and `addons.clj:35-39` still repeats `api/api-version`. This is consolidation 05 F11/F13, still open (see § 6).

## 3. Proposed work

**Quick wins (S, one commit each, focused tests only):**
1. **F2:** make the 57 fns private and delete their docstrings, one commit per directory. Run `laser-show.comments-test` and kondo on the touched paths. Leave out `hello.clj` (tech-debt/07 P1) and `fragmentation.clj` (F1). Add the callgraph `internal` kind in the same branch (`scripts/callgraph.clj`, pinned by `scripts/callgraph_test.clj` and `test-resources/callgraph-fixture/`). Risk: none.
2. **F4:** add `triggers` to kondo's `pure-code` group. Move `store/store-key` out of `input.store`. Lint `src test`.
3. **F3's quick win:** one `driver-id` home and the eight inline copies pointed at it. Tests: `rig-test`, `rig-file-test`, `projector-handlers-test`, `subs-test`'s rig-card cases.
4. **F5:** the discovery `:or`; `default-scan-rate` into `scan_rate.clj`.

**Medium (an owner answer first):**
5. **F1 per Q1 (a):** delete `idn/fragmentation.clj`, the driver branches, the config keys and the tests listed. Gate: the IDN tests listed and the output-runtime walk at default seeds. Then fold what's left of consolidation 05 F10 (only `stream.clj`'s two copies remain) into tech-debt/07 P1.

**Larger:**
6. **F3 per Q2 (b):** a planning-guide tier-2 plan (a saved file), with a migration and the open sweep's fixture (`laser-show.services.open-sweep-test`). Not started by this review.

## 4. Order and dependencies

- **F1 before tech-debt/07 P1's `fragmentation.clj` edits and consolidation 05 F10.** Both shrink if F1 lands first. F1 touches `idn/driver.clj`, which P1 also edits, so do F1 in P1's branch or right before it.
- **F2 after the area lanes of the 2026-12-07 review that delete code** (03 F4 generators, 03 F5 evaluators, 05 F1 JFR). Otherwise a var that review deletes gets made private first, which is wasted work. Coordinate with the views and events lenses, which own about 340 of the 680 repo-wide lines.
- **F4 before tech-debt/05 phase 3.** It is a list fix to that plan, and the `triggers` line can land now.
- **F3's quick win** touches `events/handlers/projector.clj` and `subs.clj`, both owned by other lenses. One commit, with their agreement.
- **Safety stage:** nothing here edits it. F5's scan-rate note is report-only.

## 5. Rejected (the deletion test kept them, or no saving)

- **The output driver registry** (`output/driver.clj:43-140`): three real adapters (IDN, LSPS, add-on jars), so it is a real seam. `output/api.clj`'s one-line wrappers (`:36-90`) are the add-on API facade, meant to be one.
- **The effect registry** (`effects.clj:60-120`): 22 effects, plus the test effects registered in `effects-test`, `multi_engine_test` and `points_test`. Two adapters, so it is a real seam.
- **The modulator registry and `!compilers`:** consolidation 03 F2 already owns folding `!compilers` into the modulator map. The registry itself has one registrar (`modulators.clj`), but tests re-register whole modulators (`subs_test`, `modulator_editor_test`), so it is a test seam too.
- **The input router** (`input/router.clj`, 79 lines): one global handler (input_mapper) and one learn slot. tech-debt/03 owns turning it into one dispatch fn.
- **Device lifecycles in `input/`:** Link, CDJ and MIDI/OSC already share `common/worker` (`worker/current?`, `execute!`, `open!`, `close!`: `link.clj:213`, `:395-424`; `devices.clj:47-55`). tech-debt/08 phase A (`input.owner`) owns the rest. No new copy found.
- **`backend/output_runtime.clj`'s lifecycle vs `common/worker`:** already rejected in consolidation 05 § 5 (`stop-lifecycle!` waits after `shutdownNow`; `worker/stop!` doesn't).
- **The rekordbox readers** (`xml.clj`, `pdb.clj`, `onelibrary.clj` behind `read.clj`): three formats, so it is a real seam.
- **`triggers/shuffle_bag.clj`** (one user, `vibes/engine.clj`): folding it into vibes saves only its ns form (~5 lines), and its test namespace and fuzz test name it. `triggers/janitor.clj` is consolidation 04 #14.
- **Directory cycles** (animation ↔ timeline through `show_time.clj` and `chain_paths.clj`; animation ↔ routing through `effects/zone.clj` and `show_time.clj`; routing ↔ timeline through `targets.clj` → `timeline.takes`): these are a locality issue, not lines. tech-debt/05 phase 1 takes the runtime half out of `show_time.clj`. Moving `show_time.clj`'s pure `step` out of `animation/` would break most of the cycle, for ~0 lines. Not proposed.
- **Pass-throughs:** the scan (`/tmp/shrink04/pass.py`) found none in scope worth a finding. The `defn`s whose whole body is one call are named helpers with logic in their arguments (`rig/split-width`, `zone_patterns/routing-now`), or the API facade.
- **`vibes/refs.clj` vs `routing/refs.clj`:** two concepts (grid-cell refs vs zone-group refs) with no shared code.
- **`output/sample_format.clj` vs IDN's own encoder:** deslop's ORACLE O1, "not a clear call"; the oracle tests pin IDN's rounding.
- **`timeline/recording.clj` (1,769) and `model.clj` (1,437)** are past 1,000 lines. Splitting them is organisation, not a shrink. Consolidation 04 #2 (the double fold) is the one saving there.
- **Public fns that only tests reach past** (155 in scope, ~740 docstring lines: `/tmp/shrink04/doc.py test`). Making them private would push the tests to `#'`, which the skill calls the wrong shape. Fixing the shape means testing through the public fn, which moves tests and may not shrink anything. Not counted.

## 6. Prior findings (2026-12-07 consolidation review), status at `e842569c`

| Id | Status | Evidence |
|---|---|---|
| 05 F1 (JFR layer) | mostly fixed | `profiling/jfr_profiler.clj` 420 → 171 lines; `dump-recording!`, the spike fns and `start-recording!` remain (`:34-130`) |
| 05 F2 (`experiments/`) | fixed | the directory is gone |
| 05 F3 (effects time always 0) | still open | `:effects-time-us` in `show_clock.clj` (2), `frame_profiler.clj` (6), `jfr_profiler.clj` (7); `!profiler-enabled` (`frame_profiler.clj:30`) is still `(atom true)` |
| 05 F9 (`output-errors/guarded`) | still open | no `guarded` in `backend/output_errors.clj` |
| 05 F10 (IDN packet tail ×4) | still open; half moot with F1 | `stream.clj:348`, `:384`, `fragmentation.clj:180`, `:220` |
| 05 F11 (addons' API version) | still open | `addons.clj:35`, `:38` `app-api`, `supported-apis` |
| 05 F13 (`:api 1`, scan-rate caps ×2) | still open | `idn/driver.clj:195`, `:200-202`; `lsps.clj:239`, `:242-244` |
| 03 F2 (modulator registrations) | still open | 18 `register-modulator!` calls in `modulators.clj` |
| 03 F4 (generators' `:or`) | still open | 9 `:or` in `generators.clj` |
| 03 F5 (per-point fallback) | still open | `effects.clj:263`, `:270`, `:534` (`make-base-context`, `with-point-context`) |
| 03 F9 (`time.clj` dead fns) | fixed | no `ms->beats`, `bpm->ms-per-beat`, `square-wave-normalized` |
| 03 F10 (rig/zone-maps re-exports) | fixed | no `normalize-target`, `key-refs`, `zone-index`, `zone-lane`, `pin` defs in `rig.clj`/`zone_maps.clj` |
| 03 F12 (`modulator_defs.clj`) | still open | the file exists; `ns-single` shows one user, `events.handlers.modulator` |
| 03 F13 (`run-stage`, `can-add-group-at-path?`) | fixed | neither defined in `src/` |
| 03 F16 (`:apply-zones`/`:select-map` fns) | still open | `effects/zone.clj:51`, `:62` |
| 04 #1 (router's subscription API) | fixed | `input/router.clj` is 79 lines: register/unregister/clear, the learn slot, `dispatch!` |
| 04 #14 (`triggers/janitor.clj`) | still open | the file exists (6 lines); `ns-single`: one user, `vibes.watchdog` |
| tech-debt/05 phase 3 gate | stale list | F4 |

## Verification

- **F1 (High): confirmed** (verify-a): nothing in src, files, migrations, UI or add-ons can set `:fragmentation-enabled?` or `:target-mtu`; no oracle depends on it; ~305 src / ~450 test hold. Also remove the kondo alias (`.clj-kondo/config.edn:57`) and four docstring mentions.
- **F2: overstated** (verify-a): the F1 docstrings were subtracted twice; `types/unit-box` and `zone-effects/log-once*` must stay public (inline / macro expansions). Corrected ~150–187 src. Every candidate needs a macro/inline check first.
