# 05 · Clojure-practice lens: shrink review

**Status:** Review (2026-12-09)   **Last verified against:** `8bc1b89c` (`e842569c` plus the brief; no `src/`, `dev/` or `test/` change between them)

Paths are under `src/laser_show/` unless they start with `test/`, `dev/`, `plans/`, `docs/` or `.clj-kondo/`.

## 1. Summary

I read `src/` and `dev/` through the clojure-practice skill: its style-drift checks (§4), its frame-path rules (§3), its reload rules (§2) and its interrupt and shutdown rules (§5). I also looked for hand-written loops, helpers that copy core, worker code that is copied, atoms and macros. The code is already in core-idiom shape. A syntax scan (§7) found 121 one-branch `(if t (assoc x …) x)`, 47 `(into {} (map (fn [[k v]] …)))` and similar shapes, and rewriting them as `cond->`, `update-vals` and friends saves **0 lines** each (§5). The worker copies, the effect catches, the routing-debug atoms and the `:dispatch-later` sleep already belong to tech-debt/04, /05, /06 and /08. What this lens adds:
- 11 hand-written JavaFX parent-chain walks in 6 view files, including one `on-divider?` copied word for word (F1);
- a handful of small copies (F2–F7);
- one real bug under §5: `app/stop!` on an interrupted thread throws out half way and leaves the devices, the rig lock and the dispatch fn in place (L1).

**Total verified saving: about 60 src lines, 0 test lines.** It is small, honestly counted (by eye on the read lines), and F6's ~7 lines need the scorecard. Nothing touches the safety stage, except that F7 would make one private fn in `animation/safety.clj` public.

## 2. Findings, most saving first

### F1 · 11 parent-chain walks written by hand; `on-divider?` twice — Med · src −30 · *Read*

Each of these sites writes out `(loop [n x] (cond (nil? n) … (pred n) … :else (recur (.getParent n))))`:

| Site | What it finds |
|---|---|
| `views/components/show_table.clj:169` `enclosing-table` | the nearest `TableView` |
| `show_table.clj:425` `picked-cell` | a `TableCell`, stopping at a `TableRow` |
| `show_table.clj:433` `in-text-input?` | a `TextInputControl`, stopping at a `TableRow` |
| `show_table.clj:521` `pressed-row-id` | the `TableRow`'s item id |
| `views/root.clj:99` `on-divider?` | a `split-pane-divider` below `split` |
| `views/tabs/projectors.clj:675` `on-divider?` | **the same fn**, with `Node` imported instead of written out |
| `root.clj:141` `leave-text-field-on-click` (inner loop `:147`) | a focus-traversable node below `layout` |
| `views/components/list.clj:46` `list-address` | the first `::address` user data |
| `list.clj:194` `request-list-focus!` | the first focus-traversable parent |
| `views/components/rig_strip.clj:306` `focus-strip!` | the `#rig-strip` ancestor |
| `views/keys.clj:54` `claims?` | an ancestor that claims key-id |

- **Why it matters:** 11 copies of one walk, each 4–6 lines. Two of them guard with `(instance? Node n)` (an event target can be a `Scene`), and the others with `nil?`. The difference is deliberate, but nothing names it.
- **Fix:** one public fn in `views/keys.clj`. That namespace already holds "does the focus owner or an ancestor …", and `list`, `rig_strip` and `show_table` already require it.
  ```clojure
  (defn lineage
    "node, its parent, its parent's … to the root; empty when node isn't a Node."
    [node]
    (take-while #(instance? Node %) (iterate #(.getParent ^Node %) node)))
  ```
  Then each site becomes one or two lines. `(u/seek #(instance? TableView %) (keys/lineage n))`. `(some #(::address (.getUserData ^Node %)) (keys/lineage node))`. The bounded walks use `(take-while #(not (identical? % split)) (keys/lineage node))`. `picked-cell` becomes `(let [n (u/seek #(or (instance? TableCell %) (instance? TableRow %)) (keys/lineage …))] (when (instance? TableCell n) n))`. Keep one `on-divider?`, public (in `views/keys.clj` or the root), and delete the other.
- **Saves:** about −33 loop lines and −7 for the copy, plus +5 for the helper: **about −30**.
- **Allocation:** a lazy seq per mouse or key event, which is UI-thread work, not the frame path.
- **Tests:** `laser-show.ui-test.shows-tab-test`, `…ui-test.keys-test`, `…ui-test.rig-strip-test`, `…ui-test.projectors-layout-test` (divider), `laser-show.views.components.show-table-test`, plus the grid-split drag (`ui_handlers_test` covers only the event). Owner: the views lane (consolidation area 01).

### F2 · The "owner is gone" guard written three times — Low · src −8 · *Read*

- **Where:** the public `handle` in `events/handlers/chain/core.clj:69-82`, `events/handlers/modulator.clj:209-218` and `events/handlers/keyframe.clj:512-521` has the same body: `(if (chain-helpers/missing-owner? …) (do (log/debug "Ignoring" type "for a projector that is gone:" entity-key) {}) (handle-X-event event))`. Each docstring repeats the same sentence about calibration. `missing-owner?` (`chain/helpers.clj:16`) has no other caller.
- **Fix:** add `chain-helpers/for-owner [handler event]`, which holds the check, the debug line and the `{}`. Each `handle` becomes `(chain-helpers/for-owner handle-X-event event)`, and keeps a one-line docstring.
- **Saves:** 9 body lines and about 6 docstring lines, plus about 7 for the helper: **about −8**.
- **Tests:** `laser-show.events.projector-handlers-test/late-chain-writes-make-no-orphan-calibration-test` (`:1373`) and `…/late-keyframe-and-modulator-writes-make-no-orphan-calibration-test` (`:1397`).

### F3 · `app.clj` prints each renderer and agent error twice — Low · src −7 · *Read*

- **Where:** `app.clj:50-59` `default-error-handler` calls `(log/error ex …)`, then prints the message, the `ex-data` (pprint) and the stack trace to `*err*` with `println`. `agent-error-handler` (`:84-87`) also does `(.printStackTrace exception *err*)` after its `log/error`. tools.logging goes to logback here (`deps.edn:20-34`), and `resources/logback.xml`'s console pattern has no throwable converter, so logback adds the stack itself. Each error's stack therefore reaches the console twice.
- **Why it matters:** this is the only `println` in `src/` outside the JFR profiler (skill §4 "Printing"), and it is noise in every test run that trips the handler.
- **Fix:** `(log/error ex "Error in cljfx renderer:" (ex-data ex))` and `(log/error exception "Error in event processing agent:")`. Drop the `clojure.pprint` require (`:42`): nothing else in `app.clj` uses it.
- **Tests:** `laser-show.renderer-wiring-test` refers to both vars (`:114`, `:119`, `:238`), so they stay.

### F4 · The output drain's and the rig flush's shutdown hooks: atom, lock, `when-not`, `reset!` — Low · src −6 · *Read*

- **Where:** `state/rig_store.clj:307-319` and `backend/output_runtime.clj:88`, `:449-458` each hold an atom plus `(locking … (when-not @hook (let [hook (Thread. …)] (.addShutdownHook …) (reset! …))))`.
- **Fix:** a `delay` gives the same once-only, thread-safe install:
  ```clojure
  (defonce ^:private shutdown-hook
    (delay (doto (Thread. ^Runnable #(flush! flush-ms) "rig-flush-on-shutdown")
             (->> (.addShutdownHook (Runtime/getRuntime))))))
  ```
  and `install-shutdown-hook!` becomes `@shutdown-hook`. `output_lifecycle_test.clj:643-644`'s "registered once" (`identical?`) still holds, and `addons_settings_test.clj:215-216` redefines the public fns, which stay. The skill's §2 rule (hooks in `defonce`) is kept.

### F5 · `preset_bank`'s hand-written `group-by` — Low · src −3 · *Read*

`views/components/preset_bank.clj:26-30` is `(reduce (fn [acc p] (update acc (:category p) (fnil conj []) p)) {} …)`, which is `(group-by :category (remove #(= :ilda (:category %)) presets/all-presets))`, in the same order. The other `(fnil conj [])` reduces (`vibes/reactions.clj:276`, `services/frame_service.clj:556`, `subs.clj:548`) fan one item out to several keys, so `group-by` doesn't fit them. No test names the bank's categories directly. `laser-show.ui-test.timeline-editor-test` (the preset drawer) shows them; add an EDN check that `presets-by-category` is the same before and after, or trust that `group-by` keeps the order of appearance, as the reduce does.

### F6 · Two whole-frame transducers repeat the gather-then-run plumbing — Low · src −7 · **needs evidence** · *Read*

- **Where:** `animation/effects/points.clj:52-67` `decimate-xf` and `animation/effects/shape.clj:71-102` `smart-size-xf` both write `(let [points (volatile! (transient []))] (fn ([] (rf)) ([result] (let [frame (persistent! @points)] (vreset! points (transient [])) …)) ([result point] (vswap! points conj! point) result)))`.
- **Fix:** one `effects/whole-frame-xf [f]`, where `f` is `(fn [rf result frame] …)`. Each effect keeps only its own body.
- **Allocation:** it should be the same: one volatile and one transient per transducer instance, as now. This is still a change of shape on the frame path, so it needs the scorecard and a contact sheet before and after (AGENTS.md "Frames", "Speed claims"). Otherwise drop it.

### F7 · "The projector's safety, or nil when it doesn't normalize", written 6 ways — Low · src −3 · *Read* · touches the visibility of a fn in a safety-stage file

- **Where:** `(try (safety/normalize s) (catch clojure.lang.ExceptionInfo _ nil))` is private `readable` in `animation/safety.clj:352` and `events/safety_guard.clj:158` (both are consolidation 09 §5's "report only"). It is also written inline at `events/handlers/projector.clj:570`, `views/components/safety_editor.clj:244`, and with `catch Exception` at `subs.clj:1726` and `routing/rig.clj:379-382` (`halves`).
- **Why it matters:** the copies disagree on what they swallow: `ExceptionInfo` at three sites, any `Exception` at two.
- **Fix:** make `safety/readable` public and call it from the four non-safety sites. `rig/halves` keeps its own catch around `region-fits`. Only the visibility changes in the safety-stage file, which AGENTS.md lists as free ("refactors that leave the safety assertions alone"). Merging `safety_guard`'s copy stays the owner's call.

## 3. Checks this lens runs that aren't shrink

### L1 · `app/stop!` on an interrupted thread throws out half way — Med (hides a bug) · src +6 · *Ran* (probe), *Read*

- **What happens:** `show-clock/stop!` (via `worker/join-fully`), `gamepad/stop!` and `output-runtime/drain!` all **restore** the caller's interrupt flag on purpose, so the caller sees it (skill §5; `drain!`'s docstring, `backend/output_runtime.clj:414-440`). `stop!` then calls `(events/flush! 1000)` (`app.clj:327`), which is `(deref p timeout-ms false)` on a promise (`events/core.clj:1111`).
- **The probe:** `(do (.interrupt (Thread/currentThread)) (deref (promise) 10 false))` throws `InterruptedException` and clears the flag (*Ran*: `[:threw false]`). A delivered promise throws too, because `CountDownLatch.await` checks the interrupt before it checks the count.
- **The effect:** `stop!` exits there. `release-devices!`, `events/retire!`, `learn/retire!`, `stop-rig-file!` (which flushes the rig and lets go of its file lock), `dispose-gesture-alarm!`, `set-dispatch-fn! nil` and `guard-writes! nil` never run. A later `start-test!` in the same JVM then finds the rig lock still held.
- **A second copy:** `rig-store/flush!` (`state/rig_store.clj:300-305`) waits with `.get` and catches only `TimeoutException`. `app/stop-rig-file!` catches the `InterruptedException` as `Exception` and logs it, so the flag is lost rather than restored.
- **Fix:** in both, `(catch InterruptedException _ (.interrupt (Thread/currentThread)) false)` (+3 lines each).
- **Tests:** add `events.core-test/flush-on-an-interrupted-thread-returns-false-and-keeps-the-flag-test`; it needs no app, since the fallback path derefs too. Add the same for `rig-store/flush!` with a realized writer. Optionally add an app-level `stop!`-while-interrupted test that asserts `rig-store` is unlocked and `devices` released. Each fails on today's code.

### L2 · The output driver registry is a plain `def`: a dev reload drops the add-ons' drivers — Low · 0 lines · *Read*

- **Where:** `output/driver.clj:43` is `(def ^:private !drivers (atom {}))`. `dev.reload/reload-app-code!` reloads every namespace outside `laser-show.state*` (`dev/reload.clj:18-24`), so the registry empties. The built-ins come back (`driver.clj:449-451`), but any loaded add-on's driver is gone until restart, and its projectors read "not installed".
- **Fix:** `defonce`, as `!effect-registry` (`animation/effects.clj:60`) and the modulator registries (`modulator_registry.clj:15`, `:30`) already are (skill §2). The other plain-`def` atoms are tech-debt's: `multi_engine.clj:53` (06 B7), `idn/driver.clj:132` (07) and `routing/zone_effects.clj:8-9` (05). There is also `idn/stream.clj:292` `last-truncation-warn-ms`, which is harmless.

### L3 · `stream-engine/stop-all!` joins, but never says what it left running — Low · src +3 · *Read*

- **Where:** `backend/streaming_engine.clj:556-562` calls `join-within` on each engine's thread against one deadline and then closes it, but never checks `.isAlive` (skill §5, rule 3; `close-session!` at `:446-448` does check).
- **Why it's allowed:** C-4 allows a close during a stuck send (`docs/OUTPUT_DRIVERS.md:143`).
- **Fix:** a warning naming the engine, as `close-session!` gives. Add it to the output-runtime walk's step list if that is wanted (AGENTS.md "Output lifecycle").

### L4 · Alias drift (skill §4's grep) — Low · 0 lines, +5 kondo rows · *Ran*

Five namespaces have no `:consistent-alias` row and are required under two aliases each:

| Namespace | Aliases (uses) | Proposed row |
|---|---|---|
| `laser-show.animation.ilda-store` | `store` (6), `ilda-store` (3) | `ilda-store`. `store` is the table's alias for `laser-show.input.store` (`.clj-kondo/config.edn:66`), so the most-used choice would collide |
| `laser-show.views.tabs.perform` | `perform-tab` (src), `perform` (test) | `perform-tab` |
| `laser-show.views.dialogs.timeline-cue-editor` | `timeline-cue-editor` (3), `timeline-dialog` (2) | `timeline-cue-editor` |
| `laser-show.views.dialogs.step-grid-editor` | `step-grid-editor` (2), `step-grid-dialog` (2) | `step-grid-dialog`, beside `zone-pattern-dialog` |
| `laser-show.views.components.visual-editors.custom-param-renderers` | `custom-renderers` (4), `renderers` (1) | `custom-renderers` |

Then run `scripts/alias_sweep.clj`, which renames the uses in one mechanical commit.

### L5 · The frame-path rules (skill §3): clean — *Ran* / *Read*

- **Per-point walks:** none. I grepped for `every?`, `doseq`, `for`, `map-indexed` and `some` in `animation/effects*`, `generators`, `types`, `colors`, `fit_guard`, `routing/compose`, `zone_remap`, `services/frame_service`, `backend/`, `output/sample_format` and `idn/stream`/`fragmentation`. Every hit walks effects, cues or plans, not points.
- **Boxing:** a reader scan (§7) found no `^double`/`^long` fn that ends in `cond` (the two that end in `case` don't box) and no fn with more than four arguments and a primitive hint.
- **Object helpers per point:** `u/clamp` is called only from the visual editors.

### Printing (skill §4)

- `app.clj:54-58` is F3.
- `profiling/jfr_profiler.clj` prints on purpose, as REPL output (consolidation Q2 owns that file).
- `state/core.clj:276` and `state/serialization.clj:28` pprint into a writer or string, not stdout.

## 4. Proposed work

**Quick wins (S, one commit each, low risk)**
1. **L1:** the two `InterruptedException` catches and their tests.
   - Files: `events/core.clj`, `state/rig_store.clj`, and the tests named in L1.
   - Run `-n laser-show.events.core-test` and `-n laser-show.state.rig-store-test`.
2. **L2:** `defonce !drivers`.
   - Run `-n laser-show.output.driver-test` and `-n laser-show.output.addons-test`.
3. **F3:** log once.
   - Run `-n laser-show.renderer-wiring-test`.
4. **F4:** the two hooks as `delay`s.
   - Run `-n laser-show.backend.output-lifecycle-test` and `-n laser-show.state.rig-store-test`.
5. **F5:** `group-by`.
6. **L4:** five kondo rows, then `alias_sweep`, then `clj -M:kondo --lint src test`.

**Medium (S–M)**

7. **F1:** add `keys/lineage`, keep one `on-divider?`, and move the 11 sites onto them (views lane). Run the UI namespaces in F1 with the targeted-ui-testing skill.
8. **F2:** add `chain-helpers/for-owner` (handlers lane). Run `projector-handlers-test`, `chain-helpers-test`, `keyframe-handlers-test` and `modulator-handlers-test`.
9. **F7:** make `safety/readable` public and call it from the four sites. The diff is one visibility change in a safety-stage file, so show it to the owner.

**Needs evidence**

10. **F6:** `effects/whole-frame-xf`, with the scorecard and a contact sheet before and after, or drop it.
11. **L3:** the `isAlive` warning in `stop-all!`, with the walk step if wanted.

## 5. Order and dependencies

- **Who owns what:**
  - F1 belongs to consolidation area 01's views lane. `show_table.clj`, `list.clj` and `root.clj` are also touched by 01 F1/F2 (list senders, `build-style-classes`) and 09 F2 (`on-fx-event`), so one lane should own these files.
  - F2 belongs to area 02, and it goes with 02 F2 (`effect_params.clj` into `chain/params`) if that lands first, since both touch `events/handlers/chain/`.
  - L1's `events/core.clj` edit is one fn that tech-debt/04 leaves in core (`flush!` is the event thread's API). It lands before or after 04 without a conflict.
  - F3 and the release-devices table (02 F15) both edit `app.clj`'s stop path: do them in one commit.
- **Later or elsewhere:**
  - F6 waits until no lane is running, for the scorecard.
  - F4's `output_runtime.clj` half is next to tech-debt/06 B11 (Future), which would fold that runtime's atoms; F4 doesn't block it.
  - The device-owner copies (04 #17), the gamepad loop (tech-debt/08 C), the `:dispatch-later` sleep and the FX double catches (tech-debt/04) are not repeated here.

## 6. Rejected (looked shrinkable, aren't)

- **Core-idiom rewrites, all 0 lines:**
  - 121 one-branch `(if t (op x …) x)` → `cond->`. Only chains of two or more save a line, and none of the 121 sit in such a chain (`timeline/model.clj` 14, `state/history.clj` 8).
  - 47 `(into {} (map (fn [[k v]] …)))` → `update-vals`/`u/map-into`. Most use the key, read Java maps, or are one line already (09 §5).
  - 7 `(count (filter …))` and 9 `(vec (concat …))`, which are view child lists.
  - `(if (contains? t :takes) (dissoc t :takes) t)` (`timeline/model.clj`) is `(dissoc t :takes)`, since dissoc of an absent key returns the same map, but that saves 0 lines.
- **Macros:**
  - `routing/zone_effects.clj:33` `log-once`: on the frame path, the macro skips the closure while debug is off, and tech-debt/05 moves it.
  - `u/->map`/`->map&`: they need the symbols' names.
  - `effects/at` and the `colors/let-oklab` family: per-point by design (03 §5).
  - `defstate`: 27 users (02 §5).
- **Mutable locals:**
  - `routing/refs.clj:153` `each-ref-once`'s volatile: non-refs may repeat, so `distinct` doesn't fit.
  - `rekordbox/xml.clj:192`'s id counter: a pure walk that threads the id is longer.
  - `show_time.clj:249`, `:312` `failed`: per-cue catches on the tick; a `[runs failed]` reduce is longer.
  - `link.clj:338-339`, `learn.clj:82`: real cross-thread state.
  - `streaming_engine.clj:141-155`'s nine atoms per engine: tech-debt/06's to reshape, not a line win.
- **Thread lifecycles:**
  - A `worker/loop-thread` for `show_clock` and `gamepad`: net about 0 lines, and tech-debt/08 C reshapes the gamepad loop.
  - `join-within` vs `join-fully`: different on purpose (05 §5).
  - `output_runtime`'s `stop-lifecycle!` vs `worker/stop!`: 05 §5.
  - The `rig-writer`, gesture-alarm and event executors: they live as long as the process does, as daemons.
- **Frame-path one-liners:**
  - `zone_remap.clj:209`'s identity-distinct: one line, per frame.
  - `rig.clj:780` `by-sid`, first wins: no shorter core form.
  - `u/sliding` in `generators.clj`: core has no stepped partition transducer.
- **Formatting and other small items:**
  - `(reify EventHandler (handle [_ e] (f e)))` at 18 sites: once 09 F2 makes `on-fx-event` public, each saves at most one line.
  - 34 `defonce`s whose name and value sit on their own lines (`input/djlink.clj:102-126` and others): about −68 lines if each went onto one line, but that is formatting only and not counted. Do it only with the mechanical commit of another change to those files.
  - `u/clamp` → `Math/clamp`: 08 §5, and it is not on the frame path (L5).
  - `dev/cljfx/dev/help.clj` (538 lines): a vendored override of cljfx's help, pinned by `deps.edn:93` and `renderer_wiring_test.clj:168-170`.
  - `dev/user.clj`: 05 F12 has it.
  - The remaining two-line copies the duplicate scan found (`active-timing`/`manual-intent`, `address`/`grid-target`, `add-projector-content`/`cell-trigger-editor-sized`, `field-label`/`label-cell`): each is a two-to-five-line private fn, and a shared home costs a require and visibility, so the saving is 0–2 lines.

## 7. How the lists were made (re-run)

- **Syntax scan:** `/tmp/shrink05_scan.clj` (`clojure.core/read` over `src dev`, every nested form) counts `(if t (op v …) v)`, `(into {} (map (fn …)))`, `(count (filter …))`, `(vec (concat|map …))`, `(reduce (fn … (update … (fnil …))))`, `(apply concat …)`, `(first (filter|keep …))`. Run: `clj -M /tmp/shrink05_scan.clj <kind|all> src dev`, and quote `'cond->'`, since an unquoted `>` is a shell redirect.
- **Boxing scan:** `/tmp/shrink05_dbl.clj` lists `^double`/`^long` fns ending in `cond`/`case`, and fns with more than four arguments where one is hinted primitive.
- **Duplicate fn bodies:** consolidation 09's `/tmp/dupfns09/dupfns.clj`, restricted to `["src" "dev"]`, in `alpha` mode at size ≥ 60.
- **Greps:**
  - skill §4's alias-drift one-liner;
  - `\((println|prn|printf|pprint)` in `src`;
  - `\(loop \[` with `.getParent`;
  - `\(def [^(]*\((atom|delay)` (plain-`def` runtime state);
  - `deref … ms`, `.get … TimeUnit`, `.await`, `.join` (interruptible waits on stop paths);
  - `addShutdownHook`, `(catch … _ nil)`, `NumberFormatException`, `(reify`.
- **Probe:** `clojure -M -e '(do (.interrupt (Thread/currentThread)) (prn (try (deref (promise) 10 false) (catch InterruptedException e [:threw (.isInterrupted (Thread/currentThread))]))))'` prints `[:threw false]`.

## 8. Prior findings

| Id | Status at `e842569c` | Evidence |
|---|---|---|
| consolidation 09 F2 (`on-fx-event`, `state-text`, `slider-release!`, `spatial-driver?`, `lane-refs`, `known?`) | still open | `views/components/list.clj:59` and `list_dnd.clj:94`; `pattern_pads.clj:61`/`zone_map_pads.clj:62`; `now_playing.clj:76`/`gesture.clj:128`; `keyframe_modulator_panel.clj:73`; `zone_pattern_editor.clj:41` |
| 09 F1 `differs?` = `not=` | still open | `state/history.clj:99` |
| 09 F4 `keepv-indexed` one caller | still open | `views/components/show_table.clj:100` |
| 02 F15 `app.clj`'s three identical try blocks | still open; there are **five** copies of the shape: `stop-streaming!` `:255-260` and `stop-rig-file!`'s flush `:279-283` too. Each also drops the throwable (`(.getMessage e)`) | `app.clj:255-283` |
| 04 #17 device owners' `run-request!`/`submit!`/`open!` | still open; `release!`'s "close under lock, then `worker/stop!` with a warn" is a fourth copy ×3 (`devices.clj:209-211`, `djlink.clj:534-540`, `link.clj:421-423`), for tech-debt/08 A to absorb | `input/devices.clj:171-201`, `djlink.clj:487-526`, `link.clj:381-410` |
| 05 F9 `output-errors/guarded` | still open | no `guarded` in `backend/output_errors.clj`; `ok!` at 6 + 3 + 4 sites in `show_clock`, `frame_service`, `multi_engine` |
| 05 F12 `dev/user.clj` `help` arities ×5 | still open | `dev/user.clj:169-205` |
| 08 F4 / 05 F2 `experiments/`, `modulation_diagnostics.clj` | fixed | both paths absent |
| 08 F9 / 09 §5 `readable` ×2 (safety, report only) | still open; 4 more inline sites, see F7 | `animation/safety.clj:352`, `events/safety_guard.clj:158` |
| tech-debt/04 `:dispatch-later` future and `Thread/sleep`; FX effects' double catches | still open (plan Proposed) | `events/core.clj:238-243`, `:401-425`, `:597-615` |
| tech-debt/05 routing-debug atoms (plain `def`) | still open | `routing/zone_effects.clj:8-9` |
| tech-debt/06 B7 `routing-log-counter` (plain `def`, CAS per frame) | still open | `backend/multi_engine.clj:53` |
| tech-debt/08 C gamepad `Thread/sleep` loop | still open | `input/gamepad.clj:121`, `:129` |
| 05 §5 `join-within` vs `join-fully` kept apart | unchanged; agreed | `streaming_engine.clj:426-431`, `common/worker.clj:30-45` |

## Verification

- **L1: confirmed** (verify-b, probe): `events/flush!`'s deref throws on an interrupted thread whether or not delivered, so `stop!` skips release, retires, rig unlock and resets. `rig-store/flush!` only loses the flag (its caller still unlocks).
- **L2: confirmed** (verify-b); reload is `src/laser_show/dev/reload.clj:18-24`.
