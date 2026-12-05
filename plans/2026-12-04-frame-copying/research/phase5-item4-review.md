# Phase 5 item 4 (`:composed` in the tick): design review

Read at `f0e75ade` on `frame-copying/5`. Read-only review of the design in `00-overview.md` §4.3 item 4 and §8.6, against the code. Ran: `javap` on Clojure 1.12.4's `clojure.lang.Delay` (the version `deps.edn:12` pins), nothing else.

## Answers to the brief

1. **Same value in every mode? Yes.** `compose/projector-frame` (`routing/compose.clj:249`) and `fit-guard/guard` (`animation/fit_guard.clj:223`) are pure: no atoms, no `output-errors`, no dynamic vars on the path, so a `delay` (which doesn't carry bindings over) gets the same result on any thread. Both sides read the same inputs. `show-frame` reads `(:cues snapshot)`, which is `rendered`'s `:cues` (`show_clock.clj:356`), and `(:routing snapshot)`, which is `routing` plus `:cycle`. Nothing under `routing/compose.clj` reads `:cycle`. Scan rate and fit come from `[:outputs pid]` on both sides (`multi_engine.clj:239`, `frame_service.clj:721`). Mode by mode:
   - Nothing playing: `render` gives `:cues []` (`show_clock.clj:149`), so `preview-data` is nil (`:717`) and the engine doesn't compose (`multi_engine.clj:212`). Nobody forces the delay.
   - Test pattern / Identify / pattern under BLACKOUT: the engine never forces it (`:206`–`:211`). The preview forces it as it does today and shows the cues, not the pattern.
   - No engine (streaming off, no host), or a laser in `:outputs` that `:engine-inputs :projectors` doesn't have: only the preview forces it. No change.
   - A disabled laser: it isn't in `:outputs` (`rig.clj:471`, `:496`), so it gets no delay. `compose` gives nil for it (`compose.clj:260`), and so does the engine.
   - `:no-room?`: carried in the value, and the preview ignores it.
   - A cue that throws: `render-cue` turns it into `{}` (`show_clock.clj:98`), the same on both sides.

   Sharing changes no frame and no metadata. The engine still makes a new object for every call (`stamp` / `vary-meta`), so the thumbnail's `identical?` check (`preview.clj:269`) behaves as it does today.
2. **Exceptions.** In 1.12.4, `Delay.realize` catches any `Throwable`, stores it, drops `fn`, and `deref` rethrows that same object with `sneakyThrow` every time, unwrapped. Today a compose or guard throw:
   - on an engine, is caught by the provider (`multi_engine.clj:291`), which reports `[:provider pid]` and returns nil, so the engine sends an empty frame;
   - on the FX thread, is caught by `clock_view.clj:55`, which logs it once.

   Shared, each side gets the same exception object and handles it the same way. A keepalive resend rethrows the cached exception instead of recomputing. The code is deterministic, so the outcome is the same, and the cost is lower. The stale path throws before `projector-frame` (`:279`–`:282`), so it doesn't change.
3. **Threads.** No deadlock is possible:
   - The delay's body takes no lock and never touches the FX thread or the show clock.
   - The clock only builds the delays. The only things that force them are the engines (one per pid) and `cell-points` (`preview.clj:160`).
   - A thread that finds the delay being computed waits at most one compose, which is never longer than computing it itself, as it does today.
   - `ReentrantLock.lock` can't be interrupted, so an engine that is stopping waits at most one compose.

   Memory: after realizing, the delay drops its `fn`, and `!snapshot` holds only the newest tick. The delay keeps one guarded frame per laser for one tick, which the preview's own delays already do today.
4. **Safety.** No stage moves. `guard-safety` gets `(apply-projector-effects guarded …)` from the same value as today, `projector-frame` (`:187`) is unchanged, and only `show-frame` (not on the list) changes. A `Safety-reviewed:` trailer for a refactor is enough; the owner's yes isn't needed, provided the deref stays **outside** `guard-safety`'s try (finding 6).
5. **Other snapshot builders.** These are made by hand and fall back, which is fine:
   - `multi_engine_test.clj:41`;
   - the walk's `b-lit-tick` (`output_runtime_walk_test.clj:292`);
   - the `streaming_engine_test` and `ui_test` publishes (`:cues []`);
   - the scorecard (`scorecard_test.clj:448`).

   `contact_sheet.clj:288` copies `tick!` and should build `:composed` the way `tick!` does (finding 3). The probes that call `show-clock/tick!` (`plans/.../probes/scenarios.clj:107`) get it automatically (finding 1).
6. **Cost.** Estimated, unverified: each delay is a Delay, a ReentrantLock, its NonfairSync, a closure and a map entry, about 110–130 B, more under ZGC's uncompressed pointers. That is under 1 KB a tick for 4 lasers, against 784 KB. While the preview is shown it adds nothing, because `preview-data` already builds the same N delays. The cheaper version is in finding 4.
7. **Simpler?** I found nothing simpler that gets the saving:
   - letting the engines force `:preview` would make them pay for the master view and the ref frames;
   - an engine-side cache gives nothing for lasers that have no engine.

   One simplification: make `preview-data`'s `:projector-frames` the `:composed` map itself. The value already has `:frame`, which `cell-points` reads.

## Findings

1. **should-fix, Read. The scorecard and the probes would count compose only once.**
   - `b-projector-frame` (`test/laser_show/perf/scorecard_test.clj:448`–`:454`) builds one tick and then measures `(#'me/projector-frame :p tick)` with `bytes-per-call`.
   - If that tick is given a `:composed` delay, as §8.6 suggests, every call after the first reads the cached value. `:projector-frame*` would then drop by the cost of compose and the guard, which looks like a gain but isn't one.
   - The same happens in `research/phase7-gc/gc_probe.clj:202` ("engines, one tick", which reuses an `sc/tick!` snapshot that would now carry `:composed`), and in any probe that calls `projector-frame` again on a snapshot made by `tick!`.
   - Fix: leave the scorecard's tick without `:composed`. The fallback then measures the same work as today, and §8.6 should drop "needs the new key". Or build a fresh `:composed` inside the measured fn. Note in the probe that "one tick" no longer composes after phase 5.
2. **should-fix, Read. The fallback must not hide a missing delay.**
   - Fall back only when the snapshot has no `:composed`: `(if-some [c (:composed snapshot)] (some-> (get c pid) deref) (build …))`. Don't fall back when a pid has no delay.
   - Otherwise, if `tick!` keyed the map wrongly, the engines would quietly compose again and every test would still pass. A pid with no delay is one `compose` gives nil for anyway (`compose.clj:260`).
   - Add a test: on a snapshot made by `tick!` with 2 lasers, force the preview's cells, then run `projector-frame` for each pid. `compose/projector-frame` should be called exactly 2 times (`with-redefs` counter).
3. **should-fix, Read. One builder.**
   - Today the composed value is built in two places that can drift apart: `frame_service.clj:720` and `multi_engine.clj:229`/`:239`.
   - Make one public fn, `frame-service/laser-frames [cues routing]`, that returns `{pid (delay {:frame :regions :no-room? :fit})}`.
   - Use it in `tick!`, in `show-frame`'s fallback, in `preview-data` when it isn't given one, and in the contact sheet's `tick` (`contact_sheet.clj:309`). Then `:render` and `:sent` share the live path, and the byte-identical digests prove it.
4. **nit, Read. Build the map only when there are cues.** Use `:composed (if (seq cues) (laser-frames cues routing) {})`. With no cues, `preview-data` is nil and the engines' compose is nil, so the preview is still right in test-pattern mode, and an idle tick allocates no delays.
5. **nit, Read. A cached `VirtualMachineError` reaches the other thread.** A StackOverflowError or OutOfMemoryError raised on the FX thread's stack would now also darken the engine, for one tick. Accept it, and say so in the docstring.
6. **nit, Read. Keep the deref outside `guard-safety`, and update the docstrings.**
   - Deref before `guard-safety`, as compose runs today (`:229`). A throw then stays `[:provider pid]` and doesn't become `[:safety pid]`.
   - Fix the docstrings in the same commit: `multi_engine.clj` ns (1–2), `show-frame`, the provider's "preview is built from the same tick", `preview-data`'s `:projector-frames`, and `show_time.clj:830`'s `!snapshot` doc.
7. **nit, Read. Two notes for the plan.**
   - The contact sheet's `:calibrated` stage (`contact_sheet.clj:370`) changes `:engine-inputs` and reuses the tick's `:composed`. That is right only while the composed value never reads `:engine-inputs`; state that invariant in the builder's docstring.
   - The output-runtime walk publishes ticks made by hand, so it runs only the fallback. `OUTPUT_WALK_SEEDS=200` doesn't cover the new path, and AGENTS.md doesn't require it here (no change to the runtime, the engine or the driver contract).

**The real saving:** the FX thread no longer composes a laser cell that is shown while that laser's engine streams. Lasers with no engine save nothing. Keepalive resends stop composing again.

Verdict: build with changes: 1 (scorecard and probes don't cache), 2 (fall back on a missing `:composed` only, plus a test that counts the calls), 3 (one `laser-frames` builder, also used by the contact sheet); 4–7 optional.
