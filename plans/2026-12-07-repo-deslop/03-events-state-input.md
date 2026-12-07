# 03 events-state-input: repo deslop survey

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Read at `1ce078bf` (branch `repo-deslop/plan`, base `39169412`). Area: `src/laser_show/{events,state,input,common,profiling,dev}/`, `app.clj`, `dev_config.clj`, `dev/`.
Method: grep over all 323 `(or ` lines (230 after dropping boolean `or`s on predicates) and the 19 `:or {}` maps, each read in context; a scan of every public var for callers in `src`/`dev`/`test`; kondo on the src paths (*Ran*: 0 errors, 0 warnings; one info, `common/worker.clj:41:50` redundant `long`). Everything else is *Read*.

Owned elsewhere, so only cross-referenced here: the clock fallbacks (`h/current-time-ms`, `history.clj:100`, `:437`) belong to **tech-debt 02 P1**. The router's test-only API, its store pass-throughs and the dead input-event fns belong to **tech-debt 03 P3**. The `#808080` fallbacks belong to **tech-debt 01 P8**.

## 1. Counts per category

| Cat | Total read | Slop | Keep (kind) | Bug |
|---|---|---|---|---|
| 2 docstrings | ~45 | ~45 one-line "Returns true if …/Gets …" restating the name (40 one-liners found by grep), 4 `SIMPLIFIED ARCHITECTURE (v2)` headers, 5 `Deprecated` fns | n/a | 0 |
| 3 `(or x lit)` + `:or` | ~150 value defaults (of 230), 19 `:or` | **62** (SLOP-MOVE 38, SLOP-REQUIRE 24) | KEEP-CHAIN ~38, KEEP-READER 9, KEEP-NIL 12, REPL/vendored `:or` 8 | 2 (+1 latent) |
| 3b `(get-in state p default)` copying a domain default | 31 | **20** | 11 (nil, `{}` on optional keys) | 1 (subs side) |
| 4 literals for named values | 6 families | **6** (7255 x4, "Action" x3, `:toggle` x3, `"255.255.255.255"` x2, tap map x2, "2x2"/[2 2]) | n/a | 0 |
| 5 dead code | 24 vars + 2 Java classes + 1 state key | **24** (and ~40 public vars used only in their own file: could be `defn-`) | djlink_sim REPL API | 0 |
| 6 nesting | 3 `(if a (if b …))` | 3 (nit) | n/a | 0 |
| 7 copies | 6 families | **6** | n/a | 1 |
| 8 hand-made finite | 9 | **5** | 4 (`<=` range checks already refuse NaN) | 0 |
| 9 pass-throughs | 3 | 3 (2 owned by 03) | n/a | 0 |
| 10 tests | not in this area's paths | n/a | n/a | n/a |

## 2. Bugs

**B1. The preview's grid layout defaults differently.** `state/domains.clj:300` gives `[:config :preview :grid-layout]` the default `[2 2]`, and `events/handlers/ui.clj:112` falls back to `"2x2"`, but `subs.clj:868` reads it as `(get-in … [:preview :grid-layout] [1 1])`. `:config` is opened with a shallow `merge` (`state/persistent.clj:69`, `:238`), so a show whose `:preview` map lacks `:grid-layout` replaces the whole default `:preview`. That show then opens with a 1x1 preview, while the handler would treat a reset as 2x2. Fix: delete the subs default (the domain value always arrives) or make it read `domains`. should-fix. *Read*.

**B2. The fallback for a thrown error's text has six copies, and one disagrees.** `(or (ex-message t) (.getName (class t)))` is at `events/core.clj:467`, `state/serialization.clj:307`, `state/recent_file.clj:88`, `input/djlink.clj:89` and `output/addons.clj:204`. `events/core.clj:644` uses `.getSimpleName`. So the user sees "Couldn't read /Volumes/X: NoSuchFileException." from the rekordbox read, but "Couldn't connect to the CDJ network: java.net.BindException." from the CDJ connection. Fix: one `u/error-text` in `common/util.clj`, with one choice of name (the simple name reads better). nit. *Read*.

**B3 (latent). Identify falls back to the wrong time.** `events/handlers/projector.clj:515` uses `(+ (long (or time 0)) identify-ms)`, while every other handler falls back to the wall clock (`h/current-time-ms`). Without `:time`, the until is 1970 + 3 s, so Identify ends at once. The pipeline always injects `:time` (`events/core.clj:130`, `:807`), so only a test that calls the handler directly can reach it. Fix: `(h/current-time-ms event)`, then tech-debt 02 P1 makes `:time` required. nit. *Read*.

Copies that agree (no bug): the per-cue trigger mode `:toggle` (`grid.clj:22`, `cue_chain.clj:166`, `views/dialogs/common.clj:35`); the global `:default` (`domains.clj:317`, `subs.clj:156`, `grid.clj:21`, `timing.clj:288`); the zone-group colour `#808080` (`domains.clj:212`, `zone_groups.clj:37`, `:58`, `:272`, `routing/rig.clj:97`); `(or (cue-timing/tempo x) cue-timing/default-bpm)` (`extractors.clj:90`, `persistent.clj:299`, `timeline/shows.clj:320`).

## 3. Slop per category

### 3. `or` defaults

**SLOP-MOVE (38): the default already lives in `domains.clj`, a constructor or the snapshot that made the data.**
- `state/history.clj:81-88` (8) and `:344-351` (8): `(or projectors {})` and the rest, on document roots that every domain defaults to `{}`. `restore-snapshot` reads a snapshot that `extract-document-state` made, which already applied the same `or`, so the restore's 8 copies are doubled. Fix: drop all 16; the domains hold them. Tests that build partial states may need `domains/build-initial-state` (history_test, history_walk_test).
- `state/history.clj:588` `(or (:redo-stack h) [])`; `:583`, `:604` `(or (:description s) "Action")`: every pushed snapshot has a description (`handlers/history.clj:89`, `:353` give it). Drop.
- `events/handlers/history.clj:92`, `:346`, `:351` `(or % {})` on `:history`, and the seven `(get state :history {})` at `:54`, `:67`, `:75`, `:99`, `:159`, `:173`, `:337`: `domains.clj:609` defstate history holds the default. Drop.
- `extractors.clj:108` (`:active-cues {}`, domains `:62`) and `:113` (`:resync-rate 4.0`, domains `:85`). The second copies a literal: drop it.
- `input/link.clj:256` `(or latency-ms 0)`: domains `:592`.
- `events/handlers/rig.clj:87` `(max (or % 0) …)`: `[:rig-file :written]` is 0 in domains `:636`. The same holds for `get-in … 0` at `rig_autosave.clj:34` and `menu.clj:39` (x2).
- `effects.clj:93` `(or initial-tab :shape)` and `cue_chain.clj:53` `(or initial-tab :geometric)`: these copy `domains.clj:196` and `:190`. Read the dialog's default from one place, or have the opener always pass the tab.
- `zone_groups.clj:77-78` and `grid.clj:144` (x2): `(or % {})` on `:projectors`, `:virtual-projectors` and `:column-targets`, which domains hold.
- `projector.clj:414` `(or groups [])`: `make-projector-config` always sets `:zone-groups`.
- `projector.clj:139`, `:269`, `:288`, and the `:or {port 7255}` at `:64`: four 7255s. Callers pass an explicit nil, which `:or` doesn't replace, so each copies the default. Fix: `(or port idn-driver/DEFAULT_PORT)` once, in `make-projector-config` (`idn/driver.clj:27` holds the name). The same 7255 appears outside this area at `output/discovery.clj:66`, `output/driver.clj:194`, `routing/rig.clj:797` and `views/tabs/projectors.clj:86`.
- `projector.clj:230` and `:465` (x2) `(or service-id 0)`: `routing/rig.clj:146` `output-number` is this exact reader. Use it, or store `:service-id 0` in the constructor for manual projectors.
- `get-in` copies of domain defaults (cat 3b, 20): `projector.clj:94` (`"255.255.255.255"`, domains `:419`), `timeline.clj:476` (`:next 1`, domains `:74`), `shows.clj:445` (`:title`, domains `:244`), `timing.clj:58` (`(tap/make)`; domains `:33` repeats tap/make's literal map), `timing.clj:231` and `:260` (link flags, domains `:587-591`), `grid.clj:21`, `extractors.clj:96` (domains `:44`), `triggers.clj:133-134` (`fnil … #{}`, domains `:97`), plus the 7 `:history` and 3 `:rig-file` ones above.

**SLOP-REQUIRE (24): every caller passes the value.**
- `zone_groups.clj:58` `:or {description "" color "#808080"}` and `:61` `(or name "New Group")`: the only dispatcher (`views/dialogs/zone_group_editor.clj:146`) always sends all three, and its button is disabled on a blank name, so "New Group" can never show.
- `timeline.clj:228` and `:459` `(or beat 0.0)`: every dispatcher sends `:beat` (`timeline_editor.clj:341`, `:345`, `:365`, `:378`, `:730`). `timeline.clj:199` and `:208` default `(or mode :replace)` twice in one fn: bind it once.
- `ui.clj:112` `(or (:fx/event event) "2x2")`: an `:on-value-changed` always carries it.
- `cue_chain.clj:124` `(or tab-id :shape)`, `:162` `(or dialog-id :cue-chain-editor)`.
- `input_mapper.clj:66` and `input/learn.clj:66` `(or (:value event) 0.0)`: `input/events.clj:28` always sets `:value`, clamped. learn.clj clamps a second time with `Math/clamp`.
- `registries.clj:14-15` and `addons.clj:20` `(or x {})`.
- `timing.clj:256` `(or peers 0)` (from the Link thread).
- `menu.clj:134` and `:239` `(or persistent/default-projects-dir (System/getProperty "user.home"))`: `persistent.clj:28` is a non-nil string, so the fallback is dead and pasted twice.
- `app.clj:107`, `events/core.clj:458`, `:530` `(or dir (addons/addons-dir))`: the handlers pass `[:backend :output :dir]`, which load-addons and start-test! always set (`app.clj:386`).
- `app.clj:383` `(or initial-state (starter-state))`: the 0-arity already gives it.
- `state/history.clj:429` `(or max-depth default-max-depth)`: the arities of `push-undo-snapshot` and `pop-redo` always pass it.
- `profiling/jfr_profiler.clj:429` `:or {… 0}`: the one caller (`services/show_clock.clj:106`) passes all four keys.
- `state/serialization.clj:34` `:or {pretty? false}` and `:168`, `:362` `:or {if-not-found nil}`: nil is already the default, so these are pure noise. `:241` `:or {pretty? true create-dirs? true}` has one caller (`persistent.clj:469`), so inline it.
- The clock fallbacks `state/history.clj:422`, `:449`, `:524` `(or now (System/currentTimeMillis))`: add them to **tech-debt 02 P1**, which owns the handler ones. `pop-undo` and `pop-redo` (`:584`, `:605`) call `make-snapshot` with no timestamp, so they reach the fallback today.

**Not a clear call:** `input_mapper.clj:42-44` `(or channel 0)` x3: OSC's unmapped path may build a CC without a channel (`osc.clj:84`), so check it before removing. `modulator.clj:151` `(or (:mod-param-min event) -10.0)` / `10.0`: the range belongs to the param spec, not to literals, but the event may lack it for free modulators. `input/mtc.clj:58` `(or last-qf-ns 0)`: decoder state that is nil before the first quarter frame.

### 4. Literals for named values
7255 (above); "Action" x3 and "Edit" (history: one `def default-description`); `:toggle` x3 per-cue (needs a `cue-chains/default-trigger-mode`); `"255.255.255.255"` (domains plus `projector.clj:94`); the tap map (domains `:33` should call `tap/make`); `"#808080"` group colour x5 (owned by tech-debt 01 P8; a `rig/default-group-color` is the data side).

### 5. Dead code (kondo misses public vars)
- `state/serialization.clj`: `save-to-file!`, `load-from-file`, `serialize-for-clipboard`, `deserialize-from-clipboard`, `deserialize-with-schema`, `with-type-check`, `with-required-keys` (7 fns, about 120 lines). Only `serialization_test` calls them (with-required-keys: nothing). Delete them and their tests.
- `profiling/jfr_profiler.clj:395-408` and `:439-488`: `emit-effect-chain-event!` and `emit-idn-streaming-event!` and their method delays have no callers, and neither do `java/laser_show/profiling/EffectChainEvent.java` and `IdnStreamingEvent.java`. Check `docs/PROFILING.md` in the same commit.
- `input/midi.clj`: `clear-channel-filter`, `midi-note-name`, `midi-cc-name` (no references at all).
- `input/osc.clj`: `get-port`, `set-address-mapping`, `get-mappings` (none).
- `input/events.clj`: `gamepad-event?` (none). `midi-event?`, `osc-event?`, `keyboard-event?` and `event-id` are test-only. Tech-debt 03 P3 already lists `event-types` and the scale fns: add these.
- Deprecated and test-only: `state/core.clj:108` `get-state`, `:205` `get-in-state` (only `core_test:92`); `input/link.clj:466` `connected?` (only `link_test:46-49`); `state/extractors.clj:151` `link-connected?` (one caller, `subs.clj:2020`, which should read the replacement).
- `domains.clj:59-60` `:active-cue` ("legacy, may remove"): only `timing.clj:88` writes it, as nil, and nothing reads it.
- Router: `register-handler!`, the `on-*` helpers, `enable!`/`disable!`, the logging toggles, the event log, `list-handlers`, `handler-count`, `dispatch-many!` and the 4 store wrappers (`router.clj:16-38`) are test-only, owned by tech-debt 03 P3.
- Kept: `djlink_sim` `set-reverse!` and `load-track!` have no callers, but the namespace documents itself as a REPL surface.
- About 40 public vars are used only in their own file (`handlers/history.clj` `handle-*` x5, `keyframe.clj` `handle-*` x4, `zone_groups.clj` `plural`, `uses-text`, `columns-using`, `maps-using`, `retarget-options`, `domains.clj` `default-window-*` …). They could be `defn-`. nit, optional.

### 6. Nesting
`handlers/history.clj:499-502`, `shows.clj:229-230`, `triggers.clj:137-138`: `(if a (if b x y) z)`, which reads better as `cond`. nit. I saw no form six deep in the handlers I read.

### 7. Copies
B2 (error text, 6 sites). The tempo-or-default reader (3 sites: put it in `cue-timing`, or have persistent call it through `ex/bpm`). The service-id reader vs `rig/output-number` (3). 7255 (4 in area). `recording.clj:48` copies `timeline.clj:80` `event-show` exactly (the show-id, else the cue editor's). The "Action" description (3).

### 8. Hand-made finite checks
- `handlers/rig.clj:57` `(and (number? w) (not (Double/isNaN …)))` → `cue-timing/finite`.
- `handlers/ui.clj:101` `(number? position)`: a NaN divider position would be written into `[:config :window :grid-split]`, which is saved.
- `input/link.clj:235` `(number? phase)` on Carabiner's answer (a device value), and `handlers/timing.clj:129` `(number? offset)` on the result. A NaN phase would reach the `:shift` request.
- `handlers/djlink.clj:134` `(number? v)` then `(long v)`: NaN becomes 0 and Inf is clamped, so it's harmless, but use `finite`.
- Kept: `rig.clj:77`, `rekordbox_import.clj:161-162` and `osc.clj:65` already refuse NaN (a range compare, or `finite` itself).

### 9. Pass-throughs
`state/core.clj:108` `get-state` (just calls get-raw-state; deprecated, test-only). The router's store wrappers (03 P3). `vibes/library.clj:421` `cell-name` → `u/cell-label` (another area).

### 2. Docstrings
`input/events.clj:83-128` (11 "Returns true if event is …"), `router.clj` (8), `state/history.clj:463-478`, `:617` (5), `osc.clj:174-227` (4), `link.clj:438-462` (3), `jfr_profiler.clj:155`, `:279`, `midi.clj:32`, `:165`, `:216`, `extractors.clj:111`, `state/core.clj:70`, `:258`. "SIMPLIFIED ARCHITECTURE (v2)" names a version, not a rule: `projector.clj:4`, `domains.clj:338`, `:427`, `:526`. `dev_config.clj` ns docstring re-lists its three fns.

## 4. Keep (looks like slop, stays)
- **KEEP-CHAIN (~38):** an event value, then the state's or the dialog's (`timeline.clj:80`, `:94`, `:373`, `:421`, `recording.clj:38`, `:53`, `:75`, `:142` (`:input-time`, then the event's `:time`), `timing.clj:57`, `keyframe.clj:508`, `:511` (`:driver`, then `:fx/event`), `input.clj:449`, `menu.clj:98`, `:244`, `:273`, `projector.clj:83`, `:135`, `:265`, `history.clj:353`, `:386-387`, `triggers.clj:128`, `:249`, `rekordbox_import.clj:49` (keeps the user's last timecode), `:78`, `events/core.clj:650`, `serialization.clj:178`, `:184`). Their fns are private, so no docstring needs to name the chain.
- **KEEP-READER (9):** `rig_file.clj:101`, `:172`, `:243`, `:484`, `:285` (the hardware and doc maps come from a file), `timing.clj:252` (spinner), `cue_chain.clj:166` and `timing.clj:288` (combo-box `:mode`/`:id` readers, though their literals are cat 4), `persistent.clj:299` (it is the file reader; the copy is cat 7). No number enters `persistent.clj` or `migration.clj` without `finite`/`tempo`: migration has no value `or`s at all.
- **KEEP-NIL (12):** display labels (`input.clj:297`, `:299`, `menu.clj:154`, `addons.clj:42`, `shows.clj:221`, `:224`, `rig_store.clj:57`), `zone_maps.clj:148` (optional overrides), `state/history.clj:134` (diff of maybe-absent maps), `keyframe.clj:84` (a fn's own `default` argument), and `util.clj:236` (its docstring names nil → 0).
- **`:or` in REPL and dev tools:** `jfr_profiler.clj:102` (and `:183`, `:228` `or`s), `djlink_sim.clj:57`, `:130`, `:132`, `output_watch.clj:167`, `mtc.clj:149` (a named const for tests), `rig_store.clj:106` (it injects the clock and zone for tests). `dev/cljfx/dev/help.clj` extends cljfx.dev's internals: leave its style alone.
- `common/worker.clj:41` `(long left-ms)`: a kondo info. common/ isn't a type-hinted dir, so dropping the coercion is a nit.

## 5. Batching (each ≤ 25 files, focused tests)
1. **history-defaults:** `state/history.clj`, `events/handlers/history.clj` (the `{}`/`[]`/"Action" defaults, `max-depth`, nesting at `:499`). Tests: `laser-show.state.history-test`, `laser-show.events.history-handlers-test`, `laser-show.state.history-walk-test` (default seed).
2. **projector-defaults:** `events/handlers/projector.clj` (7255 into the constructor, `rig/output-number`, groups, `:515` time). Tests: `laser-show.events.projector-handlers-test`, `laser-show.routing.rig-test`. The 7255s outside this area go with batch 01/05's owner.
3. **handler-domain-copies:** `effects.clj`, `cue_chain.clj`, `zone_groups.clj`, `grid.clj`, `rig.clj`, `rig_autosave.clj`, `menu.clj`, `timeline.clj`, `shows.clj`, `timing.clj`, `triggers.clj`, `ui.clj`, `registries.clj`, `addons.clj`, `recording.clj`, `input_mapper.clj`, `input/learn.clj`, `input/link.clj`, `state/extractors.clj`, `state/domains.clj` (`tap/make`), plus `subs.clj:868` for B1 (20 files). Tests: `-n` each of `*-handlers-test` for those files, `laser-show.events.handlers.input-mapper-test`, `laser-show.input.link-test`, `laser-show.state.extractors-test`, `laser-show.subs-test`. UI: `targeted-ui-testing` for the preview grid layout and the zone group editor.
4. **finite-reads:** `rig.clj:57`, `ui.clj:101`, `djlink.clj:134`, `timing.clj:129`, `input/link.clj:235`. Each gets a NaN case. Tests: `rig-handlers-test`, `ui-handlers-test`, `djlink-handlers-test`, `timing-handlers-link-test`, `laser-show.input.link-test`, `laser-show.services.open-sweep-test`.
5. **dead-code:** `state/serialization.clj` (+ `serialization_test`), `profiling/jfr_profiler.clj` + 2 Java files + `docs/PROFILING.md`, `input/midi.clj`, `input/osc.clj`, `input/events.clj` (+ `events_test`), `state/core.clj` (+ `core_test`), `input/link.clj` (+ `link_test`), `state/extractors.clj` + `subs.clj:2020`, `domains.clj:59` + `timing.clj:88`. Tests: the touched test namespaces, plus `clj -M:<platform>:reflection` for the Java and profiler changes.
6. **error-text and copies:** a new `u/error-text` (6 sites, one in `output/addons.clj`), `recording.clj:48` → a shared `event-show`, and the tempo-or-default helper (it touches `timeline/shows.clj`, so coordinate with that area). Tests: `menu-system-handlers-test`, `rekordbox-import-handlers-test`, `laser-show.state.recent-file-test`, `laser-show.input.djlink-test`, `serialization-test`.
7. **docstrings and visibility:** the cat 2 list, plus optional `defn-` for the own-file-only vars. kondo only, plus the comments test (`laser-show.comments-test`).

## 6. SAFETY / ORACLE
- **SAFETY S1.** `events/safety_guard.clj:163` `coordinate-value?` is a hand-made finite check (`(and (number? v) (Double/isFinite (double v)) (<= -1.0 v 1.0))`). It is correct, and `cue-timing/finite` would read the same. A refactor that leaves the assertions alone: free under AGENTS.md, but it's in the safety-stage file, so report only.
- `safety_guard.clj:57`, `:59` (`ask`'s title and confirm label) are KEEP-CHAIN: Identify passes its own (`projector.clj:509`). `:104` `(or % {:rows 0})` is KEEP-NIL (first stamp). No change proposed.
- No ORACLE items in this area.

VERDICT: 115 slop sites (cat 3: 62, 3b: 20, 4: 6, 5: 24, 8: 5, overlaps removed ≈ 115 distinct), 2 bugs (+1 latent), 1 safety item.
