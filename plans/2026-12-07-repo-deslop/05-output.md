# 05-output: repo deslop survey

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Area: `src/laser_show/backend/`, `output/`, `idn/`, `services/` (19 files, 6,117 lines). Read at `1ce078bf` (branch `repo-deslop/plan`, base `39169412`). All findings are *Read* unless marked *Ran*. Kondo with `:unused-binding` on, over the four dirs: 0 errors, 5 warnings, all in `idn/hello.clj` and owned by survey-followups Q2 (*Ran*).

**Owned elsewhere, so not counted below** (tech-debt plans are Proposed and nothing is built yet):
- tech-debt/06 P3: `multi-engine/create-engines` (`multi_engine.clj:245-260`: dead in src, its `(:enabled? proj true)` and the only `state.core` read), `report-skips!`'s snapshot copy, `stalled`, the streaming loop's nesting (`streaming_engine.clj:375-461`, 9+ levels).
- tech-debt/07: hello's DAC registry, global and per-DAC counters, `-main` (`hello.clj:166-230`, `:560-758`), with their `:or` and `or` sites (`:230`, `:261-262`, `:569`, `:687`, `:712-724`); `idn/driver.clj:148`'s always-true log guard and `:150`'s `(or service-id 0) (or channel-id 0)`; `DEFAULT_PORT` / `DEFAULT_TARGET_MTU` repeating 7255 and 1400 (`idn/driver.clj:27`, `:34`, vs `hello.clj:10`, `fragmentation.clj:23`).
- The idn/ unused public helpers (`.clj-kondo/config.edn:17-19`, the owner's call).

## 1. Counts per category

| # | Category | Total | Slop | Keep | Bug | Not a clear call |
|---|----------|------:|-----:|-----:|----:|-----:|
| 2 | Public docstrings (history or a claim) | 6 | 6 | 0 | 0 | 0 |
| 3 | `or` / `:or` defaults (not counting boolean `or`) | 57 | 17 | 23 (READER 2, CHAIN 11, NIL 6, constructor 4) | 1 (2 sites) | 14 |
| 4 | Literals for named values | 6 | 6 | 0 | 0 | 0 |
| 5 | Dead code kondo misses | 6 | 5 | 1 | 0 | 0 |
| 6 | Nesting 6+ | 1 | 0 | 0 | 0 | 0 (owned by 06) |
| 7 | Copies | 12 groups | 9 | 0 | 0 | 3 (1 ORACLE) |
| 8 | Hand finite checks | 6 | 3 | 1 | 0 | 0 (2 SAFETY) |
| 9 | Pass-throughs | 6 | 2 | 4 | 0 | 0 |
| 10 | Test slop | n/a (test/ is another area) | | | | |

Total slop sites: about 48 (with each copy group as one site). Bugs: 1. Safety items: 4.

## 2. Bugs

**B1. Two default colour bit depths for an IDN projector: 16 or 8** (should-fix, *Read*).
- `output/driver.clj:197-200`, `idn-config`: a projector with no `:output-config` gets `output-config/default-config`, which is **16-bit colour, 16-bit XY** (`idn/output_config.clj:22-25`). A projector whose `:output-config` map has no `:color-bit-depth` gets **8** (`:198`, `(or (:color-bit-depth cfg) 8)`).
- The constructor writes `{:color-bit-depth 8 :xy-bit-depth 16}` (`events/handlers/projector.clj:89-90`). So the app's own projectors send 8-bit colour, and one from a hand-edited or older rig file, with the key missing, sends 16-bit. Both are valid IDN, so the user sees no error. But one DAC gets a different sample format, colour precision and points per message depending on how its projector was saved.
- `make-config`'s docstring (`output_config.clj:41-42`) says "default 8" and "default 16" for an arity that has no defaults, and its 0-arity, which nothing calls (`grep 'make-config)'`), returns 16/16.
- Fix (a failing test first in `laser-show.output.driver-test`): one default. Either `default-config` becomes 8/16 (it is `standard-config`), or `idn-config` uses `default-config`'s fields for a missing key. Drop the 0-arity, and fix the docstring. This changes the bytes a projector without `:output-config` sends, so it needs the owner's choice of 8 or 16. No IDN oracle pins `idn-config`.

No other copy in the area disagrees in a way a user can reach. The host-check copy (§3, 7c) disagrees only for a non-string host, which `wanted` filters out first.

## 3. Slop per category

### 2. Public docstrings that speak of history or make an unverified claim (nit)
- `output/scan_rate.clj:40`: "as on master for every finite bound…": a change note.
- `output/driver.clj:343`: "its address as before".
- `backend/output_runtime.clj:52-53`: "the same as before there were drivers".
- `backend/multi_engine.clj:8`: "ZONE-BASED ARCHITECTURE (v3):".
- `services/frame_service.clj:70`: "Performance: Uses eager collection operations to avoid lazy evaluation overhead.": a speed claim with no number (AGENTS Speed claims).
- `idn/output_config.clj:41-42`: wrong defaults (B1).

### 3. `or` defaults
**SLOP-REQUIRE** (every caller passes it):
- `idn/driver.clj:39, 46, 47, 48`, `open`: `output-config`, `port`, `channel-id` and `service-id`. Both config builders always set them: `driver/idn-config` (`output/driver.clj:190-200`) and `streaming-engine/create-engine` (`streaming_engine.clj:191-198`). The same goes for `describe`'s `(or …)` at `:67-68`. **LIFECYCLE** (`:open`).
- `output/lsps.clj:144-145`: `(or (:scan-rate ctx) stream/DEFAULT_SCAN_RATE)` and `(or (:fps ctx) 60)`. The only ctx is made at `streaming_engine.clj:501` and always has both (`:fps` is at least MIN_FPS, `:scan-rate` is already clamped). The IDN driver reads `fps` and `scan-rate` from ctx with no default, so the two built-ins disagree on whether ctx is complete. **LIFECYCLE**.
- `output/discovery.clj:66`: `(or (:port device) 7255)`. Every Hello device carries `:port` from the packet (`hello.clj:541-543`).
- `output/addons.clj:387`: `(or dir (addons-dir))`. The one src caller always passes `:dir` (`app.clj:107-108`). See copy 7k.
- `services/frame_service.clj:176` and `:545`: `(or (:effective-beats clock) 0.0)`, and `:502`, `:516`: `(:effective-beats timing-ctx 0.0)`. Every clock and timing-ctx builder sets the key (`show_time.clj:68-70`, `cue_timing.clj:249`, `:279`, `:332`, `pulses.clj:172`). Check the preview's two-arg render path before removing them.
- `backend/multi_engine.clj:93`: `(or items [])` before `(seq …)`: dead, since `(seq nil)` is nil.

**SLOP-MOVE:**
- `idn/driver.clj:54`: `(or target-mtu DEFAULT_TARGET_MTU)`. `idn-config` (`output/driver.clj:190`) never sets `:target-mtu` or `:fragmentation-enabled?`. Put both there, then make them required in `open`.
- `output/driver.clj:192`: `(or (:service-id projector) 0)`. A manual IDN projector is stored with `:service-id nil` (`events/handlers/projector.clj:265-270` passes none, and the constructor has no `:or` for it, `:62-64`). The other readers default it too: `idn/driver.clj:48`, `:67`, `routing/rig.clj:145-146`, and `discovered-idn-projector` `:or {service-id 0}`. Move the default into `make-projector-config`'s `:or` (`events/handlers/projector.clj:64`, beside `port 7255`), and keep `driver.clj:192` as the one file reader.

**BUG:** `output/driver.clj:198-199` (B1).

### 4. Literals for named values
- `output/driver.clj:194` and `output/discovery.clj:66`: `7255`, where `idn-driver/DEFAULT_PORT` exists. The repo-wide count is 12 sites (`events/handlers/projector.clj:64`, `:139`, `:269`, `:288`, `routing/rig.clj:797`, `views/tabs/projectors.clj:86`, `views/dialogs/add_projector_manual.clj:63`, `:85`): a cross-area item for the plan.
- `output/lsps.clj:145`: `60`, where `streaming-engine/DEFAULT_FPS` exists (and lsps can't require the engine). This goes away with the SLOP-REQUIRE fix.
- `output/driver.clj:27`: a private `api-version 1` that repeats `output.api/api-version` (`api.clj:22-24`). `output.driver` can require `output.api` with no cycle.
- `idn/stream.clj` `write-point!` (`:279`, `:284`): `(= xy-bit-depth 16)` and `(= color-bit-depth 16)`, where `output-config/BIT_DEPTH_16` exists.
- `backend/multi_engine.clj:67`: `0.1`, already `domains.clj:407` (SAFETY, §6).

### 5. Dead code kondo misses
- `backend/multi_engine.clj:234-236`: the "not installed" throw. `driver/projector-config` (`:231`) already throws that ex-info for a driver that isn't :idn, and `:idn` is always registered (`output/driver.clj:444`). So `(driver/lookup driver-id)` can't be nil here. Replace it with `(driver/lookup driver-id)`.
- `backend/output_runtime.clj:142-144`: the `"No host"` branch. `wanted` (`:62-70`) already drops IDN projectors with a blank or non-string host, so `create-engine-for-projector`'s nil (`multi_engine.clj:233`) can't come from a wanted projector. It goes with copy 7c.
- `idn/output_config.clj:43-44`: `make-config`'s 0-arity (B1).
- `idn/hello.clj:750-756`: two `(comment …)` blocks inside `-main`. The function is owned by tech-debt/07, but they show a gap in `laser-show.comments-test`. `source-comments/findings` checks only top-level forms (`test/laser_show/test_support/source_comments.clj:287-288`), so a nested `(comment …)` passes. That is a test-support fix (the test area's).
- `idn/output_config.clj:67`: `bytes-per-sample` destructures `color-bit-depth xy-bit-depth` and uses only `:as config` (kondo excludes destructured keys). Nit.
- Keep: `streaming-engine/create-engine` (`:154-203`) has no src caller, but 4 test namespaces build IDN engines with it. tech-debt/06 B2 keeps it on purpose.

### 7. Copies
- **7a. The guarded effect chain** (should-fix): try `effects/apply-effect-chain`, `ok!` the key, and on a throw `report!` it and return the input. It is written 4 times: `frame_service.clj:200-213` (`[:item-effects id]`), `:275-285` (`[:global-effects]`), `:425-438` (`[:show-look cells]`), and `multi_engine.clj:91-103` (`[:projector-effects id]`). One `(guarded-chain key frame chain ctx)` in `frame_service` keeps each per-stage catch (Keep list). The multi_engine one also calls `report-skips!`, so it wraps the helper.
- **7b. The effect error key** (should-fix): `multi_engine.clj:81` `[:effect (or (:id %) (:effect-id %))]` rebuilds `effects.clj:225-226`'s private `effect-error-key`. Make that public and call it. If the two drifted, a skipped calibration effect would stop being named in the card's warning.
- **7c. "This IDN projector has a usable host"** (should-fix): `output_runtime.clj:67-68` (`string?` and not blank), `multi_engine.clj:233` (truthy and not blank: `str/blank?` throws on a number), and `events/handlers/projector.clj:65-66`'s `:pre`. These are the same rule with different type checks. Make one `rig/idn-host?` (or `driver/streamable?`), used by `wanted` and `create-engine-for-projector`.
- **7d. "A missing `:enabled?` counts as on"**: `output_runtime.clj:66` `(:enabled? p true)` copies `routing/rig.clj:41-43` `rig/enabled?` ("the engines' rule"). Call `rig/enabled?` (backend can require routing). Note: the constructor's `:or {enabled? false}` (`events/handlers/projector.clj:64`) is a different default for a missing key. It is always written, so only file readers see the `true`. Flag it to the plan as a cross-area question.
- **7e. A frame's duration** (nit): "empty: one frame interval at fps; else scan-duration-us of n at scan-rate" is written in `streaming_engine.clj:265-270`, `lsps.clj:166-168` and `idn/driver.clj:82-91` (IDN caps n first). One `stream/frame-scan-duration-us [n scan-rate fps]` serves all three, and add-ons through `api`. **LIFECYCLE** (send).
- **7f. `window-beats`**: `frame_service.clj:188-190` is `timeline/playback.clj:56`'s expression. One public fn in `timeline.playback` (pure), called by both.
- **7g. A u16 sequence wrap** (nit): `bit-and (inc %) 0xFFFF` at `idn/driver.clj:119` and `lsps.clj:92`, `:97` (hello's are 07's). This one is small, so leave it unless 07 makes a helper.
- **7h. The add-ons dir default**: `(or … (addons/addons-dir))` at `app.clj:107`, `addons.clj:387`, `events/core.clj:458` and `:530`. Give it once, where the effect's map is made, or in one `addons/dir-of`.
- **7i. The service-id 0 default**: 6 sites (SLOP-MOVE above).
- **Not a clear call, 7j. Two "plain data" gates on driver output with different rules:** `discovery.clj:78-87` `plain?` (for `:driver-config`, which reaches app state and the rig file) accepts sets, lists, symbols, chars, ratios, uuids and insts. `driver.clj:395-409` `plain-edn` (for `:status :info`) drops sets, lists and symbol keys, and cuts strings. Both guard add-on data entering app state. The owner should say whether one rule is meant.
- **Not a clear call, 7k. `lsps.clj:74-75` `defaults`** repeats `fields`' `:default`s, and `check-config`/`describe` merge them again after `projector-config` already did (`driver.clj:226`). lsps can't require `output.driver` (cycle), so derive `defaults` from `fields` locally, or keep it.
- **ORACLE, 7l.** See §6.

### 8. Hand finite checks
- `backend/streaming_engine.clj:275-276` `duration?` (should-fix): `(and (number? x) (Double/isFinite (double x)) (not (neg? x)))` on an add-on driver's return. It becomes `(when-let [d (cue-timing/finite x)] (not (neg? d)))`. This runs per frame but only on a map return, and `finite` returns a Double as it is. **LIFECYCLE** (send).
- `output/discovery.clj:83` (nit): `(float? x) (Double/isFinite (double x))` in `plain?` becomes `(some? (cue-timing/finite x))`.
- `output/driver.clj:60`, `:62`, `:245`: `number?` on an add-on field spec's `:min`/`:max`. A `##NaN` bound passes `validate`, then `(long ##NaN)` is 0 in `coerce-int`, so the range is silently wrong. Use `cue-timing/finite` in `field-problems` (should-fix, small).
- SAFETY: `multi_engine.clj:71` (§6). KEEP: `idn/frame_rules.clj:9-10` (§4).

### 9. Pass-throughs
- `output/driver.clj:350-359` `clamp-scan-rate` only calls `scan-rate/clamp-to-range` with the same arguments. Callers: `events/handlers/projector.clj:322`, `views/tabs/projectors.clj:215`. Point them at `scan-rate/clamp-to-range` and drop it, along with its line in the ns docstring (`:14-15`).
- `services/frame_service.clj:215-220` `concatenate-frames` re-exports `animation.frames/concatenate-frames`. It has 1 src caller (`multi_engine.clj:145`, inside the test-pattern frame: SAFETY-adjacent, §6) and 4 test namespaces. Point them at `animation.frames`.

## 4. Keep (looks like slop, stays)
- `or` KEEP-CHAIN, each named in its fn's docstring or self-evident: `output_runtime.clj:202` (opening, then last attempt), `streaming_engine.clj:402` (first attempt), `show_clock.clj:170`, `:199` (last good routing on a throw), `:249` (first tick's t0), `frame_service.clj:546` (pulses: cue's, then global's), `driver.clj:301` and `:366` (both documented), `scan_rate.clj:58` (documented), `addons.clj:204`, `discovery.clj:143` (message, then class name).
- KEEP-NIL: `output_runtime.clj:217` (`:regions` nil from the composer), `:234`, `:242` (a sanitized status may have no `:message`), `show_clock.clj:167` (first tick), `:207` (watchdog's documented nil), `frame_service.clj:355` (an unmoved Master fader is full; nit: `1.0` is also `vibes/faders.clj:73`).
- KEEP-READER: `output/driver.clj:194` (a rig file's `:port`, but use `DEFAULT_PORT`), `:192` once the default moves.
- Constructor defaults: `streaming_engine.clj:135` `:or {fps DEFAULT_FPS}` (the engine's constructor; its src caller never passes `:fps`), `:136`, `:144` (the engine's documented defaults), `discovery.clj:163` `TIMEOUT_MS` (documented option; the one caller never passes it).
- Not a clear call: the 10 `:or` kwargs of the IDN encoder (`idn/stream.clj:332`, `:375`; `idn/fragmentation.clj:56`, `:84`, `:100`, `:124`, `:178`, `:234`, `:272`, `:322`). The driver always passes them, but about 100 test calls in 9 namespaces, including `laser-show.idn.reference-test` (an oracle's call site), lean on them. Making them required is churn for little gain. Also `streaming_engine.clj:184-190`'s test constructor `:or`, and `addons.clj:388`, `:392` (`platform`, `parent-loader`: documented options that tests inject).
- `output/api.clj`: every fn is a deliberate re-export (the add-on facade, its ns docstring). `idn/driver.clj:199-203`'s `(fn [..] (open ..))` reaches a reloaded var (its docstring). `streaming-engine/stop!` is the single-engine form tests use.
- Per-tick catches in `frame_service`, `show_clock`, `multi_engine` and `streaming_engine`, the empty catch in `record-outcome!` (06 owns it), type hints, and the primitive loops in `idn/` and `lsps`.

## 5. Batching (each at most ~10 files; focused tests only, the integrator runs the rest)
1. **Fix B1 (own commit, failing test first):** `output/driver.clj`, `idn/output_config.clj`. Tests: `laser-show.output.driver-test`, `laser-show.idn.output-config-test`, `laser-show.backend.engine-wire-test`. Needs the owner's 8-or-16.
2. **Drivers and config, LIFECYCLE:** `idn/driver.clj` (require config keys, `target-mtu` from `idn-config`), `output/driver.clj` (`DEFAULT_PORT`, service-id reader, `api-version`, NaN bounds, drop `clamp-scan-rate`), `output/lsps.clj`, `output/discovery.clj`, `idn/stream.clj` (`BIT_DEPTH_16`), `output/scan_rate.clj` (docstring), `events/handlers/projector.clj` (service-id `:or`), `views/tabs/projectors.clj` (one call). Tests: `-n laser-show.idn.driver-test`, `laser-show.output.driver-test`, `laser-show.output.lsps-test`, `laser-show.output.discovery-test`, `laser-show.backend.engine-wire-test`, `laser-show.idn.encoder-wire-test`, `laser-show.events.projector-handlers-test` (it also covers scan-rate clamping; there is no scan-rate test namespace), and the headless projectors-settings UI test (`targeted-ui-testing`). The output-runtime walk at default seeds (no new step: the args were already always passed).
3. **Engines and runtime, LIFECYCLE:** `backend/streaming_engine.clj` (`duration?`, the duration helper, with `idn/stream.clj`, `idn/driver.clj`, `output/lsps.clj` call sites), `backend/output_runtime.clj` (`rig/enabled?`, host helper, dead "No host"), `backend/multi_engine.clj` (`:93`, `:81` with `animation/effects.clj`, `:234`), `routing/rig.clj` (`idn-host?`). Tests: `laser-show.backend.streaming-engine-test`, `laser-show.backend.output-runtime-test`, `laser-show.backend.output-lifecycle-test`, `laser-show.backend.multi-engine-test`, `laser-show.backend.output-runtime-walk-test` (default seeds). This lands after tech-debt/06 P3 if that goes first (both edit `multi_engine` and `output_runtime`).
4. **Services:** `services/frame_service.clj` (guarded-chain helper, `window-beats` with `timeline/playback.clj`, effective-beats defaults, the re-export, the docstring), `backend/multi_engine.clj` (`apply-projector-effects` through the helper, `animation.frames` require). Tests: `laser-show.services.frame-service-test`, `laser-show.services.show-clock-test`, `laser-show.backend.multi-engine-test`, `laser-show.timeline.playback-test`, `laser-show.services.open-sweep-test`. A frame contact sheet before and after (AGENTS Frames: `services/frame_service.clj`).
5. **Add-ons dir:** `output/addons.clj`, `app.clj`, `events/core.clj`. Tests: `laser-show.output.addons-test`, `laser-show.events.core-test`, headless `laser-show.ui-test.addons-settings-test`.
6. **Docstrings:** fold into the batch that touches each file.

## 6. SAFETY / ORACLE items
- **SAFETY S1** `backend/multi_engine.clj:71` (`engine-inputs`' clamp): `(and (number? brightness) (Double/isFinite (double brightness)))` would become `(some-> (cue-timing/finite brightness) test-pattern/clamp-brightness)`. Same result: a non-finite or non-number value gives nil, and the pattern fails dark. A refactor that leaves the assertion alone, but it is in the listed clamp, so it needs the owner's yes and a `Safety-reviewed:` trailer.
- **SAFETY S2** `backend/multi_engine.clj:142` (`test-pattern-frame`): `(:brightness inputs 0.1)`. `engine-inputs` always writes `:brightness`, so this 0.1 never applies. If it ever did (a snapshot built around `engine-inputs`), the pattern would light at 0.1 instead of failing dark as `engine-inputs`' docstring promises (`:62-65`). Use `(:brightness inputs)`. This tightens: light can only go less far.
- **SAFETY S3** `backend/multi_engine.clj:67`: `(get-in state [...:calibration-brightness] 0.1)` repeats `domains.clj:407`'s default (and `subs.clj:1100`'s). Leave the value. Naming it once (`domains`) is the owner's call.
- **SAFETY S4 (Keep)** `idn/frame_rules.clj:9-10` `good-value?`: a hand finite check, but it is per point on every frame, and `cue-timing/finite` would box a non-Double number. Recommend no change.
- **SAFETY-adjacent:** pointing `multi_engine.clj:145`'s `frame-service/concatenate-frames` at `animation.frames` changes the require inside `test-pattern-frame`'s `guard-safety` fn, not what it computes. Free by AGENTS, but say so in the commit.
- `streaming_engine.clj:417`'s `(or frame (t/empty-frame))` (the sanitize call): keep. tech-debt/06 P1 moves it with the owner's yes.
- **ORACLE O1, two point encoders round differently:** IDN's `output_config.clj:72-97` truncates 16-bit XY and colour, and 8-bit colour (`long`), and rounds 8-bit XY half to even (`Math/rint`). `sample_format.clj:42-56` (LSPS and add-ons) rounds half away from zero. This is a copy that disagrees, but the IDN bytes are pinned (`laser-show.idn.reference-test`, `encode-as-before-test`). Don't merge them in a deslop. The owner decides whether IDN should round, and that would be an `Oracle-change:`.
