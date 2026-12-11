# 05 · Output and tooling: consolidation review

**Verified:** the larger findings were re-checked at 998732ea in verify-d.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Last verified against:** `998732ea` (branch `consolidation-review/review`)
**Scope:** `src/laser_show/{idn,output,backend,services,profiling,dev,experiments}/**`, `dev_config.clj`, `java/**`, `build.clj`, `deps.edn` (aliases), `scripts/**`, `.clj-kondo/`, `.github/workflows/**`. I also read `dev/` (the top-level folder), since tooling is the only area that covers it.
**Method:** everything here is *Read* (rg and file reads at `998732ea`), plus *Ran* checks for dead vars and keys: a scratch rg loop over every top-level def in scope, and repo-wide rg for `-X:`, `exec-args`, `hawk`, `java-src-paths` and alias names. I ran no tests. Paths are under `src/laser_show/` unless they start with `dev/`, `test/`, `.github/`, `java/`, `scripts/` or `deps.edn`.

## 1. Summary

The output path itself is already tight. The deslop pass (`plans/2026-12-07-repo-deslop/05-output.md`, as built) took its copies and defaults out. Its threads already go through `common/worker.clj` (`daemon-thread`, `daemon-factory`, `join-fully`). The IDN/LSPS/add-on driver lifecycle lives once, in `backend/streaming_engine.clj` and the `output/driver.clj` contract. And tech-debt/06 and /07 already own the big IDN and engine leftovers (`hello.clj`, the streaming loop, fragmentation, the integration suite).

What's left to delete is mostly tooling:
- a JFR layer that repeats the `:jfr` alias and `jcmd`;
- a dead `experiments/` directory;
- a frame-timing split whose "effects" half is always 0;
- dead `deps.edn` keys and a dead dependency;
- CI setup blocks copied five times;
- a release workflow with dead and redundant steps.

The output path offers two smaller wins, each of which needs evidence first: one `output-errors/guarded` for the try/`ok!`/`report!` shape (11 sites in scope), and a shared tail for the IDN packet writers.

**Total, est.:** about **480–620 src lines** (Clojure in `src/`, `dev/`, `build.clj`, `java/`), **~165 config/CI lines** (YAML, EDN), and **~10 test lines**. The range depends on how much of JFR the owner keeps (F1).

## 2. Findings (ranked by lines saved × confidence)

### F1. The JFR layer repeats the `:jfr` alias, `jcmd` and JMC; its `dev/user.clj` wrappers only pass calls through
**Badge:** Worth exploring (owner decision: the profiling workflow). **Est. saved:** src 240–370, dev 75–90, test 0, and the `jfr_profiler.clj 13` entry in the reflection baseline. **Effort:** S. **Risk:** low: dev-only, and no test calls it.

- `profiling/jfr_profiler.clj` is 420 lines.
  - `start-recording!`, `stop-recording!`, `dump-recording!`, `recording-active?`, `list-recordings`, `print-recordings`, `status`, `print-status`, `parse-size` and `parse-duration` (`:43-196`, `:316-384`) make a JFR `Recording` with a max age and size, then dump and list it.
  - The `:jfr` alias already starts the same continuous recording for the whole JVM (`deps.edn:109-110`, `-XX:StartFlightRecording=name=continuous,settings=profile,maxage=5m`), and `jcmd <pid> JFR.dump` saves it. `docs/PROFILING.md:56` and `QUICKSTART.md:116-117` already describe the two recordings as separate, redundant ways to do the same job.
  - `spike-auto-dump!` (`:281-314`) needs that REPL recording.
- The only src caller is `emit-frame-event!` (`:386-420`, called at `services/show_clock.clj:106`). Everything else has no caller outside `dev/user.clj:231-311`.
- **Deletion test:** delete the recording management, and nothing reappears in callers. `jcmd` and JMC already do it.
- **`dev/user.clj:231-311`:** eight `jfr-*` fns, each `(require 'laser-show.profiling.jfr-profiler)` then `((resolve '…/x) args)`. That's 80 lines of pass-through for a namespace `show_clock` already loads. A REPL user can `(require '[laser-show.profiling.jfr-profiler :as jfr])`, as `QUICKSTART.md:119` already does. The ns docstring (`:20-26`) and the `(comment …)` lines (`:350-358`) go with them.
- **Options:**
  - **A** ★: keep `emit-frame-event!` and `start-spike-detection!`/`stop-spike-detection!` (the one thing `jcmd` doesn't give: a live REPL alert). Delete the rest (≈240 src lines) and every wrapper but `jfr-spikes` (≈75 dev lines).
  - **B:** keep only `emit-frame-event!`, and open the events in JMC (≈370 src, ≈90 dev).
- **Same commit:** `docs/PROFILING.md:41-58`, `QUICKSTART.md:113-121` and `dev/user.clj`'s docstring. `laser-show.docs-test` checks the names that docs use.
- **Pins:** `laser-show.docs-test` (dev-mode CI step `build-and-test.yml:211`); `laser-show.services.show-clock-test` (still calls `emit-frame-event!`); the reflection check (lower the baseline in the same commit).
- *Read.*

### F2. `experiments/` is two dead one-offs, and one of them runs code when it loads
**Badge:** Strong (deletion test). **Est. saved:** src 167, test 0. **Effort:** S. **Risk:** none.

- `experiments/dnd_repro.clj` (142 lines: a standalone drag-and-drop repro app with its own `defonce state`, `println` logs and colour literals).
- `experiments/check_max_chroma.clj` (25 lines). It ends in a top-level `(check-max-chroma 0.70)` (`:25`), so anything that loads every src namespace runs it and prints, and the reflection check loads every src namespace.
- Nothing requires either namespace (rg `experiments` finds only `AGENTS.md:36` and `.agents/skills/review-plan/SKILL.md:32`). Git: last real edits on 2026-01-19 and 2026-02-07, then only lint and comment strips.
- **Delete:** both files; `test-resources/reflection-baseline.edn:11` (`dnd_repro.clj 2`); the `experiments/` row of AGENTS.md's table (`:36`); its mention in `.agents/skills/clojure-practice/SKILL.md:54` and `review-plan/SKILL.md:32`.
- **Pins:** the reflection check (its baseline entry goes); `laser-show.docs-test` (AGENTS.md's table).
- *Read, Ran* (rg).

### F3. The frame timing splits "base" and "effects", but effects is always 0; and the profiler's on/off flag is always on
**Badge:** Strong (a constant: deletion test). **Est. saved:** src ~30 (profiling, services, java), views ~12 (cross-area, 01's file), test ~3. **Effort:** S. **Risk:** low, but visible: the status bar loses two items that carry no information.

- `services/show_clock.clj:101-107` `record-render!` passes `:effects-time-us 0` to both `profiler/record-frame-timing!` and `jfr/emit-frame-event!`. These are their only callers. The global effects run inside the render (`frame_service/render-frames`), so nothing times them apart.
- **Downstream, all derived from that 0:**
  - `profiling/frame_profiler.clj:47-56` stores `:effects-time-us` and `:total-time-us` (= base + 0).
  - `get-recent-stats` (`:121-160`) computes `avg-base`, `avg-effects` and `avg-total` from them, so `avg-base` = `avg-total` and `avg-effects` = 0.
  - `show_clock.clj:142-150` `frame-stats` publishes `:avg-base-us` and `:avg-effects-us`.
  - `views/status_bar.clj:118-129` shows **"Base"** (always equal to "Total (avg)") and **"Effects"** (always `0µs`).
  - `java/laser_show/profiling/FrameGenerationEvent.java:23-31`, `:49-55` carries `effectsTimeUs` and `totalTimeUs`, read back at `jfr_profiler.clj:235-239`.
- **Also dead:** `frame_profiler.clj:30-31` `!profiler-enabled` is `(atom true)`, and nothing in src, test or dev resets it (*Ran* rg), so the `when @!profiler-enabled` at `:48` and `:69` always passes. And `:55` re-checks `(instance? PersistentQueue q)` on an atom that only `defonce` (`:19-20`) and this `swap!` ever write, and both always leave a `PersistentQueue`.
- **Fix:** one `:render-us` sample. Drop the effects, base and total split, the flag and the queue check. Keep `:avg-latency-us`, `:p95-latency-us`, `:max-latency-us` and the IDN ring. Drop status-bar items "Base" and "Effects" (01's file: one commit with 01's agreement). The JFR event gets one `renderTimeUs` field.
- **Pins:**
  - `laser-show.services.show-clock-test` (`:716-719` builds `:avg-base-us`/`:avg-effects-us`; it loses those keys);
  - `laser-show.profiling.frame-profiler-test`;
  - `laser-show.views.status-bar-test`;
  - headless `laser-show.ui-test.streaming-status-test` (`:94-96`).
- **Per-tick path:** this removes keys from one map per tick. Any speed claim gets the scorecard.
- *Read, Ran* (rg for callers and writers).

### F4. CI copies Setup Java, Setup Clojure and Cache five times
**Badge:** Worth exploring. **Est. saved:** YAML ~45. **Effort:** S. **Risk:** low (CI only; a red run shows it).

- The same three steps (≈18 lines with the cache's `path` and `restore-keys`) appear at:
  - `build-and-test.yml:49-72` (lint), `:158-180` (ui-tests), `:255-277` (build-and-test);
  - `commit-trailers.yml:116-137` (docs);
  - `release.yml:48-67` (build-platform-jars).
- Only the cache key differs. The comments at `build-and-test.yml:60-63` and `commit-trailers.yml:127-128` explain why each job keeps a key of its own, so the key becomes an input.
- **One home:** NEW `.github/actions/setup-clojure/action.yml` (composite, about 25 lines, input `cache-key`). Each job then has `uses: ./.github/actions/setup-clojure` and `with: {cache-key: …}` (about 3 lines) after its checkout.
- The Java (`'25'`) and CLI (`'1.12.4.1582'`) versions then live once. They're copied five times today, so a bump can miss one.
- **Pins:** the next CI run on the branch (`gh workflow run build-and-test.yml --ref …`), and `release.yml` by `workflow_dispatch`.
- *Read.*

### F5. `release.yml` has dead config and steps that repeat what build-and-test does more simply
**Badge:** Strong for the dead lines, Worth exploring for the Xvfb swap. **Est. saved:** YAML ~30. **Effort:** S. **Risk:** low (`workflow_dispatch` tries it with no release).

- `:13` `GRAALVM_VERSION: '25'`: nothing reads it.
- `:95-99`: a commented-out "Build Native Executables (DISABLED)" stub.
- `:69-73`, `:78-82`: apt-installs xvfb, starts `Xvfb :99` by hand and `sleep 3`. `build-and-test.yml:308` builds the same jar on ubuntu-latest with `xvfb-run -a clojure -T:build uber :platform :linux` and installs nothing, so the image already has it. Use that.
- `:157-166` "Verify icon file exists" and `:208-212` "Add icon if file exists": all three icons are tracked (`resources/laser-warning-square.{ico,icns,png}`, *Ran* ls). Pass `--icon` unconditionally; jpackage fails loudly if one goes missing, which is what should happen.
- `:83-86`: `echo` and `ls` narration lines.
- **Pins:** a `workflow_dispatch` run of Release Build.
- *Read, Ran* (ls).

### F6. Dead `deps.edn` keys and a dead dependency
**Badge:** Strong. **Est. saved:** EDN ~16. **Effort:** S. **Risk:** none.

- `:exec-fn`/`:exec-args` in `:test` (`deps.edn:199-202`), `:test-all` (`:241-244`) and `:test-integration` (`:216`). They serve only `clojure -X:test`, and nothing runs that: no `-X:` or `exec-args` anywhere outside `deps.edn` (*Ran* rg over the repo, `plans/` excluded). Every command runs `-M` with `laser-show.test-runner`. Two filter copies (`:patterns`, `:excludes`) also drift from `:main-opts`.
- `hawk/hawk` (`:92`): no namespace requires `hawk.*` (*Ran* rg `hawk` repo-wide: only `deps.edn`).
- `:java-src-paths ["java"]` and its comment (`:3-4`): not a tools.deps key. `build.clj:29`, `:69` pass `"java"` themselves.
- **Pins:** `laser-show.idn.encoder-wire-test/one-receiver-in-every-alias-test` (reads the aliases), `laser-show.docs-test`, and the CI unit step.
- *Ran* (rg).

### F7. The JavaFX JVM flags are written in 9 aliases, though every JavaFX command already names a platform alias
**Badge:** Worth exploring. **Est. saved:** EDN ~30. **Effort:** S. **Risk:** low.

- `-Djavafx.enablePreview=true`, `-Djavafx.suppressPreviewWarning=true` and `--enable-native-access=ALL-UNNAMED` appear in `:laser-show` (`:38-40`), `:repl` (`:49-51`), `:probe` (`:118-120`), `:test` (`:180-182`), `:test-integration` (`:206-208`), `:test-all` (`:221-223`), `:test-timing` (`:250-252`), `:reflection` (`:284-286`) and `:test-ui` (`:301-303`). That's 27 lines.
- AGENTS.md says "Always add one [platform alias]", and every JavaFX command in CI, the docs and the skills has one. tools.deps concatenates `:jvm-opts` across aliases.
- **Fix:** put the three flags in `:win`, `:mac`, `:mac-arm` and `:linux` (12 lines) and drop them from the nine (−27).
- **Also:**
  - `:repl`'s profiler flags (`:55-61`) repeat `:dev`'s (`:82-88`). They only matter "with :dev" (their own comment, `:56`), and `:dev` sets them. Keep `-Djdk.attach.allowAttachSelf` for nREPL's interrupt; drop the rest (−5).
  - The idn-mock-receiver's 3-line comment is copied 4× (`:190-192`, `:231-233`, `:257-259`, `:308-310`). Keep one, and point the rest at it (−9; the sha stays in each alias, as `encoder_wire_test` requires).
- **Check:** `build.clj:15` builds a basis with `:aliases [platform]`, where `:jvm-opts` don't matter, so the jar build is unchanged. `jar_smoke` and jpackage pass their own flags (`build-and-test.yml:327`, `release.yml:198-204`).
- **Pins:** the CI unit, UI, dev-mode and jar steps; `laser-show.docs-test`; `encoder-wire-test`.
- *Read.*

### F8. `ai-code-review.yml` and the `pull_request` triggers serve PRs, and AGENTS.md says "no PRs"
**Badge:** Worth exploring (owner decision). **Est. saved:** YAML ~45. **Effort:** S. **Risk:** low.

- `ai-code-review.yml` (37 lines) runs only `on: pull_request` (`:3-5`). AGENTS.md § Merging says "no PRs", and the integrate skill lands with `git merge --no-ff` and a push.
- PR-only branches elsewhere:
  - `build-and-test.yml:16-18`, plus the PR half of the concurrency rule (`:31-38`);
  - `commit-trailers.yml:14-15`, and its `pull_request` SHA expressions (`:37-38`).
- **Decision:** delete the review workflow and the PR triggers. *Otherwise* keep them for outside contributors.
- **Pins:** none. Watch the next push run.
- *Read.*

### F9. The try / `output-errors/ok!` / catch / `report!` shape is written out 11 times on the output path
**Badge:** Worth exploring (60 Hz path: needs evidence). **Est. saved:** src ~25. **Effort:** M. **Risk:** medium: each site's fallback and key must stay as they are.

- **The shape:** `(try (let [out (body)] (output-errors/ok! k) out) (catch Throwable e (output-errors/report! k e) fallback))`.
- **Sites:**
  - `services/show_clock.clj`: `render-cue` `:82-92`, `status-step` `:162-188`, `routing-step` `:191-199`, `vibe-step` `:201-212`, `cycle-step` `:214-227`, `run-clock` `:297-301`;
  - `services/frame_service.clj`: `guarded-chain` `:190-198`, `run-zone-stage`'s reduce body `:313-326`, `apply-show-look` `:406-418`;
  - `backend/multi_engine.clj`: `apply-projector-effects` `:95-105`, `create-projector-frame-provider` `:194-212`.
- Outside scope, the same shape is at `animation/effects.clj:254`, `:361`, `:415` and `events/core.clj:674` (for 08).
- **One home:** `backend/output-errors`, a public `(guarded k fallback-fn f)` that calls `(f)`, then `ok!` and returns its value, or on a throw `report!`s and returns `(fallback-fn e)`. Every catch stays (AGENTS: per-tick catches are kept); it's one fn instead of 11 hand copies. `frame_service/guarded-chain` then becomes a one-line call or goes away. It's been suggested that `report-skips!` must stay inside the catch (deslop as-built): it stays inside `f`.
- **Keep out:** `multi_engine/guard-safety` (`:121-131`, safety list). Leave it hand-written.
- **Evidence:** a closure per call, about 10 per tick per projector. Run the scorecard before and after, or drop the finding.
- **Pins:**
  - `laser-show.backend.output-errors-test`, `multi-engine-test`;
  - `services.show-clock-test`, `frame-service-test`, `open-sweep-test`;
  - the output-runtime walk at default seeds;
  - a frame contact sheet before and after (AGENTS Frames: `services/frame_service.clj`).
- *Read.*

### F10. The IDN packet writers repeat their tail and their point loop
**Badge:** Worth exploring (wire path: per frame, needs the scorecard). **Est. saved:** src ~20. **Effort:** S. **Risk:** medium. The bytes are pinned by `laser-show.idn.reference-test` (an oracle), `encode-as-before-test`, `encoder-wire-test` and `wire-property-test`, so no byte may change.

- **"Copy buf's first total-size bytes out":** `(let [result (byte-array total-size)] (.position buf 0) (.get buf result 0 total-size) result)`, 4×: `idn/stream.clj:358-361`, `:394-397`; `idn/fragmentation.clj:206-209`, `:246-249`.
- **The point loop:** `(run! #(write-point! buf % output-config) points)` is written at `stream.clj:356` and `:392`, while `fragmentation.clj:157` has its own `write-points!`.
- **The shared body:** `frame->packet` (`:363-397`) and `frame->packet-with-config` (`:317-361`) share their clear, message-header, chunk-header, points and copy-out steps. The config header is the only difference, and the driver already branches on it (`idn/driver.clj:106-111`).
- **One home:** `stream/packet-bytes [buf total-size]` and a public `stream/write-points!` (fragmentation's moves there). Both public names stay: the reference test calls `frame->packet-with-config` (`reference_test.clj`), so its signature can't move.
- **Ownership:** `stream.clj` is no longer frame-copying p4's; that plan is Done (`plans/2026-12-02-encode-garbage.md@e842569c`, merged `6cc63379`). `fragmentation.clj` is tech-debt/07 P1's: land this after it, or fold it into 07 P1.
- **Pins:** the four IDN tests above, the scorecard's `encode` line, and `laser-show.backend.idn-stream-test`.
- *Read.*

### F11. Small copies in `output/addons.clj`
**Badge:** Strong (each copy is real; small). **Est. saved:** src ~12. **Effort:** S. **Risk:** low.

- **The API version, again:** `:35-39` `app-api 1` and `supported-apis #{1}` repeat `output.api/api-version` (`output/api.clj:24-26`), which the deslop made the one source for driver.clj (as built, `32cad72a`). The descriptor's `:api` is the same API (`:141`, `:144`). Use `api/api-version` and `#{api/api-version}`; `addons` → `api` makes no cycle.
- **The loader swap, again:** `resolve-drivers` (`:211-232`) sets and restores the thread's context classloader by hand, as `driver/with-loader` already does (`driver.clj:419-432`). Split a `driver/with-context-loader [loader f]` out of `with-loader` and call it from both.
- **The status closure, twice:** `#(merge (descriptor-keys descriptor) {:source source :state %1 :error %2})` is at `:310` and `:330`. One private `status-of`.
- **The jar checks, twice:** `install!` (`:417`) repeats `check-source`'s chain `(or error (descriptor-problem …) (bundles-problem …))` (`:311-314`). One private `jar-problem`.
- **Pins:** `laser-show.output.addons-test`, `laser-show.output.driver-test`, headless `laser-show.ui-test.addons-settings-test`, and CI's add-on loader step on macOS and Windows.
- *Read.*

### F12. `dev/user.clj`: repeated arities, a hot-reload duplicate, and pass-throughs
**Badge:** Worth exploring (owner's REPL habits). **Est. saved:** dev ~20 Strong, plus ~55 Speculative. **Effort:** S. **Risk:** none (dev only).

- **Strong:** `help`'s three arities (`:166-186`), `help-ui` (`:188-198`) and `explain-desc` (`:200-214`) each repeat `(if-let [f (try (requiring-resolve 'cljfx.dev/x) (catch Exception _ nil))] (f …) (println "⚠️ cljfx.dev not available…"))`. Five copies (*Ran*: 5 hits for the message); one private `cljfx-dev [sym & args]` (−15). `save-state-debug!` (`:313-329`) only checks `!app-started?` and calls `state.core/save-state-debug!` (−8 if the REPL calls it directly).
- **Speculative:** `watch-styles!`, `unwatch-styles!` and `discover-style-vars` (`:69-138`). Since `reload-styles!` (`:140-164`) reloads every CSS namespace with one call, a var watch on eval adds little. Whether the owner still uses it is his call (≈55 lines).
- **Cross-area (for 08 and 01):** three copies of "find the `laser-show.<x>` namespaces under src, require each with `:reload`, dispatch `:dev/reloaded`": `dev/user.clj:71-88`, `css/reload.clj:19-36` with `:38-63`, and `dev/reload.clj:57-70` with `:111-136`. tech-debt/01 P1 owns `css/reload`'s order (theme first). A shared `dev.reload/reload! {:prefix :kind}` should land with or after it.
- **Pins:** the dev-mode CI step (`renderer-wiring-test`, `probe-test`, `docs-test`); `show_clock_test.clj:251-252` calls `reload-app-code!`.
- *Read.*

### F13. Literal copies in the two built-in driver maps and in `build.clj`
**Badge:** Strong (real copies; tiny). **Est. saved:** src ~8. **Effort:** S. **Risk:** none.

- **Scan-rate capabilities:** `{:min stream/MIN_SCAN_RATE :max stream/MAX_SCAN_RATE :default stream/DEFAULT_SCAN_RATE}` is at `idn/driver.clj:190-192` and `output/lsps.clj:239-241`. Make it one `stream/scan-rate-capabilities`.
- **The API version:** `:api 1` at `idn/driver.clj:185` and `lsps.clj:236`. Use `api/api-version`: no cycle, since `output.api` requires only `idn.stream` and `sample-format`. This is a drift fix, not a line saving.
- **`build.clj`:** `compile-java` (`:33-36`) and `uber` (`:69-72`) both call `b/javac` on `["java"]` with `--release 17`. Make it one private `javac! [class-dir basis]`.
- **`get-active-global-effects`** (`services/frame_service.clj:60-79`): its `(empty? except)` branch is the other branch with `except` empty (`(contains? nil x)` is false). Make it one `into` (−5). It runs once per tick (`render-context-with-inputs`); any speed claim gets the scorecard.
- **Pins:**
  - `laser-show.output.driver-test`, `output.lsps-test`, `idn.driver-test`;
  - `services.frame-service-test`, `services.show-clock-test`;
  - the CI jar step for `build.clj`.
- *Read.*

## 3. Proposed work

### Quick wins (S, one commit each, focused tests only)
1. **F2:** delete `experiments/`, its baseline line, the AGENTS.md row and the two skill mentions. Tests: the reflection check, `docs-test`.
2. **F6:** drop `:exec-fn`/`:exec-args`, `hawk/hawk` and `:java-src-paths` from `deps.edn`. Tests: `encoder-wire-test`, `docs-test`, one `clj -M:<platform>:test -n laser-show.docs-test`.
3. **F5:** clean up `release.yml` (dead env, stub, xvfb-run, icon checks). Check it with `workflow_dispatch`.
4. **F13:** scan-rate capabilities, `:api`, `build.clj` javac, `get-active-global-effects`. Tests as listed.
5. **F11:** the `addons.clj` copies. Tests: `addons-test`, `driver-test`, the headless add-ons settings test.
6. **F12, Strong part:** the `cljfx-dev` helper and dropping `save-state-debug!` in `dev/user.clj`.

### Medium (S–M, an owner answer first)
7. **F1:** the JFR layer (option A ★ or B) with its docs. Tests: `docs-test` (dev-mode), `show-clock-test`, the reflection check (baseline down by up to 13).
8. **F3:** one render-time sample. It needs 01's OK for `status_bar.clj` and the owner's OK on the visible change. Tests as listed, plus the headless streaming-status UI test.
9. **F7:** the JavaFX flags into the platform aliases, `:repl`'s duplicates, the receiver comment. Gate: the full CI run on the branch.
10. **F4:** the composite setup action (with F5 if they're done together). Gate: the CI run on the branch.
11. **F8:** the PR workflow and triggers, once the owner decides.

### Larger (M, needs evidence)
12. **F9:** `output-errors/guarded`. Scorecard before and after, a contact sheet, the walk at default seeds. Leave `guard-safety` hand-written.
13. **F10:** the IDN packet tail. Scorecard `encode` before and after, and the four IDN tests. After tech-debt/07 P1 (`fragmentation.clj`).

## 4. Order and dependencies on other areas

- **01 views:** F3 edits `views/status_bar.clj:118-129`, and `status_bar_test`/`streaming_status_test` follow. F12's reload copies touch `css/reload.clj` (tech-debt/01 P1 owns its order).
- **02 events/state:** none. F9's helper also fits `events/core.clj:674`; offer it to 02 once F9 lands.
- **03 animation/routing:** F9's helper fits `animation/effects.clj:254`, `:361`, `:415`; offer it after F9.
- **04 timeline/vibes/input:** none.
- **06/07 tests:**
  - F3 changes `show_clock_test.clj:716-719` and `ui_test/streaming_status_test.clj:94-96`;
  - F6 and F7 are pinned by `encoder_wire_test.clj`'s alias check;
  - F10 is pinned by `reference_test` (don't touch it), `encode_as_before_test`, `encoder_wire_test` and `wire_property_test`.
- **08 cross-cutting:**
  - F9 (11 sites here, 4 elsewhere);
  - F12's three namespace-discovery and reload copies (`dev/user.clj:71-88`, `css/reload.clj:19-36`, `dev/reload.clj:57-70`).
- **tech-debt plans:** F10 after 07 P1 (fragmentation). F9 and F13's `multi_engine` edits after 06 P3 if that lands first (both edit `multi_engine.clj`).
- **Safety stage:** no finding changes it. F9 leaves `guard-safety` (`multi_engine.clj:121-131`) as it is, along with the sanitize call (`streaming_engine.clj:418`) and `engine-inputs`' clamp (`multi_engine.clj:76`).

## 5. Rejected (looked at, kept)

- **Thread plumbing:** `streaming_engine/join-within` (`:473-478`) vs `worker/join-fully` (`common/worker.clj:30-45`). They differ on purpose: one ends at an interrupt, the other doesn't, and `join-fully`'s docstring says so. Every thread in scope already uses `worker/daemon-thread`/`daemon-factory`.
- **`output_runtime.clj`'s runtime vs `common/worker`'s:** `closed?`, `open!` and `ensure-started!` look like `worker/closed?`, `open!` and `execute!`. But `stop-lifecycle!` (`:369-379`) waits `CLOSE_MS` after `shutdownNow` and reports whether it was interrupted, so `drain!` can promise the engines are out of the registry when it returns; `worker/stop!` doesn't wait. Adopting only the trivial halves saves <10 lines. tech-debt/06 decision 4 (B11, Future) owns folding this runtime.
- **`multi_engine.clj:237-239`'s "not installed" throw:** restored on purpose (`1a4451e0`): `projector-config` skips the lookup for `:idn`.
- **`streaming-engine/create-engine`** (test-only IDN constructor): tech-debt/06 B2 keeps it.
- **Owned by tech-debt/07, so not counted:**
  - `idn/hello.clj`'s dead half, `MAX_FRAGMENTS_PER_FRAME`, `fragment-count` and `fragmentation-stats`;
  - the integration suite, `:test-integration`, its CI step and `:test-all`'s `test/integration` (decision 3);
  - `idn/driver.clj`'s `stream-log-counter`.
- **Owned by tech-debt/06 (B7):** `multi_engine`'s `routing-log-counter`.
- **`dev-config/idn-stream-logging?`:** a Help-menu feature that tech-debt/05 builds on.
- **idn/ public helpers with no src caller** (`stream.clj` `max-points-for-size`, `parse-channel-config-header`, `packet-info`, `validate-packet`, `empty-frame-packet`; `output_config.clj` `compact-config`, `point->output-values`): the owner's call on 2026-12-07 keeps them (`.clj-kondo/config.edn:106-108`).
- **Deslop items already decided as "not a clear call":**
  - `discovery/plain?` vs `driver/plain-edn` (7j);
  - `lsps/defaults` (7k);
  - the u16 sequence wrap (7g);
  - the IDN encoder's `:or` kwargs;
  - ORACLE O1, IDN's rounding vs `sample_format`'s.
- **`idn/frame_rules.clj` `good-value?`:** the safety stage (deslop S4). Report only.
- **The docs test runs three times on a code push** (unit suite, dev-mode step, `commit-trailers.yml` docs job): each run covers a case the others don't (`:dev`-only checks, docs-only pushes). It costs CI minutes, not lines.
- **jpackage's `--java-options` (`release.yml:198-204`) copy `:laser-show`'s `:jvm-opts`:** deps.edn can't feed jpackage, and a jar manifest can't carry these flags.
- **`:test`'s headless flags vs `:test-ui-headless`'s:** `clj -M:<platform>:test` runs alone locally, and AGENTS.md documents that command.
- **`.clj-kondo/config.edn`'s repeated `:message` strings** (6 for the state writers, 13 for the handler bans): EDN has no way to share a string. The hook (`hooks/laser_show/state/core.clj`) is needed by `defstate`.
- **`scripts/count-loc.sh`:** nothing references it, but it's the cheapest way to measure this very goal. `scripts/alias_sweep.clj` is the clojure-practice skill's tool. `lanes`, `lanes_test.sh` and `ci-failures` each do a separate job.
- **`output_runtime/load-of` (`:204-217`) and `show_clock/cue-warnings` (`:152-160`):** both round fit-guard records, but different keys for different consumers. One helper wouldn't save lines.
- **`.github/workflows` comment volume:** YAML comments aren't under the no-comment rule, and most say why a job is shaped as it is. Not proposed.
