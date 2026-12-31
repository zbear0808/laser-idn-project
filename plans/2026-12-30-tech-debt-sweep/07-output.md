# 07 · Output pipeline

**Read at:** `120e3daba` (`src/`, `test/` and `docs/` are unchanged at `4a4b7fde4`). Paths are under `src/laser_show/` unless they start with another folder.

*Ran* means a one-shot probe outside the repo that called the handlers, drivers and offline render directly. Nothing was timed, and no hardware, UI or full suite was run.

## 1. Summary

The core of this area is sound: the engine lifecycle, the driver contract, the wire codecs and the order of the safety stage. I found no new fault there. The debt is around the edges. IDN never became a driver like the others, so projector settings, scans and errors each have two paths, and the IDN path is the weaker one. The render of a tick is put together by hand in three places, and one copy has missed a feature. Errors cross to the UI as English sentences that are then parsed back. The one known fault inside the engine, how the pull loop paces a buffered DAC, already has a plan waiting on the owner.

## 2. Findings

### F1. IDN is a special case, not a driver

**Kind:** parallel concept. **Severity:** High. ***Ran*** (the three bugs), *Read* (the rest).

**What is there.** Every other driver keeps its settings in `:driver-config` and describes them in `:fields`. IDN keeps `:host :port :service-id :output-config` on the projector itself. It declares `:fields` too (`idn/driver.clj:195-197`), but no projector form or handler reads them. A grep finds 41 lines in 15 files that ask "is this IDN?". The main pairs:

| Job | IDN | Every other driver |
|---|---|---|
| Config for `:open` | `output/driver.clj:151` `idn-config` | `:driver-config` over the field defaults, `:163` |
| Frame limit | `output/driver.clj:189` | `:capabilities` |
| Add Manual: form | `views/dialogs/add_projector_manual.clj` `idn-cells` | `driver-fields/grid-cells` |
| Add Manual: checks | `events/handlers/projector.clj:347` `manual-port` | `driver/coerce-config` |
| Settings: form | `views/tabs/projectors.clj` `idn-cells` | `driver-fields/grid-cells` |
| Settings: edit | `handle-projectors-update-settings`, `projector.clj:389` | `handle-projectors-update-driver-config` |
| Scan result | `:address` + `:services`; `output/discovery.clj:33`, attached at `:146` | `:device-key` + `:outputs` |
| Match to the rig | the main reduce in `routing/rig.clj` `match-discovered` | `match-driver-output` |
| Dry run | `services/dry_run.clj:46` adds `:output-config` by id | safe field types |

**Where the copies disagree.** IDN is the wrong one each time:

| Typed in Add Manual | IDN | LSPS |
|---|---|---|
| Port `99999` or `72x` | adds the laser on port 7255 and says nothing | refused: "Port must be 1–65535" |
| Host `" 10.0.0.5 "` (pasted) | stored with its spaces. `InetAddress/getByName` then throws `UnknownHostException` | trimmed |
| Output number | can't be entered, so the laser gets the unit's default output | every field is shown |

The IDN driver declares a Service field, but neither form shows it. A second output on a DAC the scan can't find is therefore unreachable.

**Root cause.** Drivers were added on 2026-11-20 (`5a9a41c2f`) beside an existing IDN projector shape. Since 2026-12-09 no old rig file has to load, so nothing requires the second shape.

**Fix.**
1. IDN stores `:driver :idn` and `:driver-config {:host :port :service-id :color-bit-depth :xy-bit-depth}`. The two depths become `:choice` fields.
2. The IDN driver gets an `:open` that turns that config into a session, and a frame limit read from its config.
3. `idn-devices` moves into `idn/` as the driver's own `:discover`, returning `:device-key` and `:outputs`.
4. Both `idn-cells`, `manual-port`, `add-manual-idn` and `idn-config` go.
5. Keep what is really IDN's: the address check, the broadcast warning, and matching a unit by host when it sends no unit id. Make those optional driver features, not id tests.

**Files:** about 15 in `src/`, plus fixtures and the default rig. **Size:** L. **Risk:** medium: scan matching keeps a laser's calibration and safety zone, so its rules must not change. **Held by:** `projector_handlers_test`, `driver_test`, `discovery_test`, `rig_test`, `projector_drivers_test` (UI), `sent_frames_golden_test`.

**A small first step (S):** run IDN's Add Manual through `driver/coerce-config` with the fields it already declares, and show them. That fixes all three rows.

**Tried to refute:** I looked for a decision to keep the two shapes. `docs/OUTPUT_DRIVERS.md` §1.14 describes them and gives no reason. Matching by host does need its own rule, so step 5 keeps it.

### F2. A tick's render is assembled by hand in three places

**Kind:** parallel concept. **Severity:** Med. ***Ran*** (solo), *Read* (the rest).

**Sites:**
- `services/show_clock.clj:88-118` (`render`) and `:283-304` (the snapshot);
- `services/offline_render.clj:61-81` (`render`) and `:83-97` (`tick`), for the .ild export, exporters, warm-up, buffer test and contact sheet;
- `services/audition.clj:135-146` and `:191-204`, for thumbnails.

**What is common.** The first two build the same render context, look up the recorded run, call `cue-render` then `generate-frames-by-zone` per cue, make the same `:projector-ctx`, and build the same `:routing :engine-inputs :composed :preview`. All three also carry the two caches by hand: make `preset-memo` and `chain-memo`, pass them in, take `preset-frames` and `chain-frames` out, and hand those to the next tick.

**What really differs.** The clock catches a throw per cue, marks the edited cue for point counts, and reports automation. Offline lets a throw out. A thumbnail has no routing, grid effects or lasers.

**Where they disagree.** With the timeline editor open, a track soloed and a take auditioned, the clock renders with `{:audition … :soloed …}` and offline with `{:audition …}` only. So an export honours the auditioned take and ignores Solo. Solo arrived on 2026-12-25 (`7f5ed7629`) and changed the clock's copy, not the older offline one.

**What it costs.** `854a43b77` (preset cache) and `b0339c627` (chain cache) each had to edit the clock, offline render and frame service together. `3c827fefc` fixed an offline copy that didn't pass its input values. `plans/2026-12-29-editor-preview@98bd263f` P2 is about to add another caller.

**Fix.**
1. One `render-cues` beside `cue-render`. It takes the state, inputs, clock, runs, pulses, routing context, recording and last tick's memo, plus what to do when a cue throws. It returns `{:cues :projector-ctx :memo}`.
2. One memo value instead of two pairs of functions.
3. One function that builds the snapshot's shared keys.
4. Then `projector-frame`'s fallback for a snapshot without `:composed` (`backend/multi_engine.clj:284-286`) can go: both producers always set it, and only tests reach it.
5. Leave `audition` its own small context; it only takes the single memo.

**Files:** 4 in `src/`. **Size:** M. **Risk:** medium: this is the per-tick path, so quote the allocation scorecard before and after. **Held by:** `show_clock_test`, `offline_render_test`, `chain_cache_walk_test`, `sent_frames_golden_test`, the contact sheets. Add a Solo row to `offline_render_test`.

**Question for the owner:** should an export follow Solo and the auditioned take, or neither? Today it follows one of them. The editor-preview plan's still picture follows both.

**Tried to refute:** I looked for a test or plan that says exports ignore Solo and found none.

### F3. Output errors reach the UI as sentences, which are then parsed back

**Kind:** jank. **Severity:** Med. ***Ran*** (the two hosts), *Read* (the rest).

**Sites:** `backend/output_errors.clj:31` (`message`) flattens a throwable to `"java.net.UnknownHostException: …"`. `status/words.clj:12` pulls the class name back out with a regex, `:68` pulls the driver id out of "Output driver X is not installed", and `:78` compares with "The streaming thread ended", written at `backend/output_runtime.clj:224`.

**What it costs.**
- The same failure reads differently by driver. An unknown host gives IDN "Can't find host" with "Check its host name." LSPS wraps the exception in its own sentence (`output/lsps.clj:132`), so the class is lost: the card gets the raw text and no advice. Any add-on that follows the docs and throws an `ex-info` loses the advice too.
- A reworded message in the backend silently changes what the card says.
- `words.clj:75` still handles "No host", which nothing in `src/` has produced since the runtime began leaving blank hosts out.

**Root cause.** `output-errors` stores only a string. The address check already does it right: `idn/hello.clj:351` returns `:class` beside `:error`.

**Fix.** `output-errors` stores `{:message :class}`, taking the class from the first cause that is a network exception. `create-engine`'s "not installed" and the ended thread get a `:kind`, as `:safety` and `:stuck` have. `words.clj` reads those keys, and the three string matches and the "No host" row go. The `status` map passes the new keys through.

**Files:** `output_errors.clj`, `output_runtime.clj`, `words.clj`. **Size:** S–M. **Risk:** low. Leave `status-errors` as it is: it is on the safety list. **Held by:** `output_errors_test`, `output_runtime_test`, `words_test`, `band_test`.

**Tried to refute:** a string is needed for the log and tooltip, and stays. App state must be plain data, and a class name is.

### F4. The driver contract and the engine keep numbers nobody reads

**Kind:** architecture. **Severity:** Med. *Read.*

**Site:** `backend/streaming_engine.clj:45` (`Stats`). Nine of its 17 fields have no reader in `src/` outside the engine: `:packets-sent :fragments-sent :frames-skipped :send-fps :frame-duration-us :tick-to-send-us :queued-points :lead-us :underruns`. The readers are tests and `perf/stress_test`.

**What it costs.**
- Drivers must work out and return `:transfers`. The engine checks it and warns when it is wrong (`:223-236`). Its only use is `:packets-sent` and `:fragments-sent`. That is a contract key, documented in §1.5, for no consumer.
- `:tick-to-send-us` needs a closure and the `seen` comparison in the push loop, and a `(constantly nil)` in the pull loop. The send ring already records the tick and the send time.
- `:underruns` counts a queue running dry, which is worth knowing, and never leaves the engine.

**Root cause.** The stats predate the send ring (`profiling/frame_profiler.clj`), which took over timing.

**Fix.** Drop `:transfers` from the contract, and the packet, fragment, `:send-fps`, `:frame-duration-us` and `:tick-to-send-us` fields. `stress_test` takes its latency from the ring. Keep `:queued-points`, `:lead-us` and `:underruns` only if `plans/2026-12-24-buffered-pacing` or the card will use them. The add-ons then return `{:duration-us d}`.

**Files:** the engine, both built-in drivers, §1.5, the tests, and one line in each add-on driver. **Size:** S–M. **Risk:** low; do it together with buffered pacing, which edits the same contract. **Held by:** `streaming_engine_test`, `idn_stream_test`, `lsps_test`.

**Tried to refute:** I grepped `src/`, `dev/` and `.agents/` for each key. Only the docs mention them as "the statistics".

### F5. Each buffered add-on has its own queue estimate

**Kind:** parallel concept. **Severity:** Med. *Read*, at `laser-show-pangolin-addon` `b457a6b` and `laser-show-ildawave-addon` `287b0ba`.

**Sites:** `pangolin/flashback/pacing.clj` (`drained`, `fill`, `sent!`, `buffer-state`) and `ildawave/ilw/pacing.clj` (the same four, plus `corrected!`). The second says it is the first, "rewritten". Both keep points queued and a time, drain by the scan rate, add what was sent, and answer `:buffer-state`.

**Where they disagree.**
- **A clock read out of order.** Pangolin's `drained` clamps negative elapsed time to 0. ILDAWave's doesn't, so the estimate grows. It can happen: `send-run!` records a time taken before the packets went out, while the web API's thread calls `corrected!` with a newer one. The error is about 25 points a millisecond at 25,000 pts/s. ILDAWave is wrong.
- **Rounding.** Pangolin rounds the queue up, ILDAWave to the nearest, so ILDAWave can report 0, an underrun, with part of a point left.

**Fix.** A small queue estimate in `output/`, exported by `laser-show.output.api`: make, sent, correct, forget, buffer-state. The Pangolin add-on keeps its held tail and health on top; ILDAWave keeps its prefill rules. LSPS stays apart: it works from the bridge's replies, not from what it sent (`output/lsps.clj` `buffer-state`).

**Size:** M over three repos. **Risk:** medium: it sets how much is sent to real DACs. Make it part of buffered pacing's P1, which already edits both files. **Held by:** each add-on's pacing tests, moved to the host with the code.

**Tried to refute:** two users is few for a shared helper. But the contract asks every FIFO driver for this number, and the second author has already copied it once.

### F6. A stop that is interrupted leaves input devices open

**Kind:** reuse, with a disagreement. **Severity:** Low. *Read.*

**Sites:** `common/worker.clj` `stop!` against `backend/output_runtime.clj:356-376` (`await-termination`, `stop-lifecycle!`). Both shut an executor down, wait, warn, then interrupt it.

**Where they disagree.** `worker/stop!` lets `InterruptedException` out. Its three callers close their devices on the lines after it: `input/devices.clj:323`, `input/link.clj:356`, `input/djlink.clj:500`. An interrupt during the wait therefore skips closing the MIDI inputs, the OSC server, Carabiner or the CDJ session. `app.clj`'s `release-devices!` logs it and goes on. The output runtime handles the interrupt, finishes, and sets the flag again.

**Also copied:** `streaming_engine.clj:648` `join-until` is `worker/join-fully` with a shared deadline and the interrupt handed back. `output_runtime` keeps its own `:idle`/`:open`/`:closed` states beside `worker`'s.

**Fix.** Move the output runtime's version into `worker/stop!`, and `join-until` into `worker` with `join-fully` built on it. Leave the runtime's states alone: it has two executors and a queue that merges syncs, so `worker/execute!` doesn't fit.

**Files:** 3. **Size:** S. **Risk:** low for the inputs. The engine's join is part of the output lifecycle, so it needs the 200-seed walk; it can be left out. **Held by:** `worker_test`, `output_lifecycle_test`, the walk.

**Tried to refute:** I didn't find anything that interrupts the thread running `app/stop!` today, hence Low.

### F7. Making an engine registers it for the stats, so the dry run takes it out again

**Kind:** jank. **Severity:** Low. *Read.*

**Sites:** `backend/streaming_engine.clj:141` calls `profiler/send-ring`, which adds a ring to a global map (`profiling/frame_profiler.clj:71-78`). `services/dry_run.clj:101` then calls `profiler/unlist-sends!`, which exists only for this (`363d64e5f`).

**What it costs.** A constructor with a global side effect and a function to undo it. Rings are also never removed for real lasers: each laser and driver pair ever started keeps up to 1,000 samples until the app quits (04 #8 of 2026-12-22, still open).

**Fix.** The engine makes a ring and owns it. `output-runtime` lists the rings of the engines in its registry when the stats are read. `unlist-sends!` and the global map go. The profiler must not require the runtime, so the show clock passes the rings to `recent-stats`.

**Files:** 4. **Size:** S. **Risk:** low. A restarted laser starts with an empty ring, which only affects the first second of its stats. **Held by:** `frame_profiler_test`, `warm_up_test`, `buffer_calibration_test`.

**Tried to refute:** the other thing a dry run mutes, `output-errors/without-reports`, looks the same but is needed: the reports come from deep inside the effects, so a thread binding is the cheapest way.

### F8. Rules for every driver live in the IDN namespaces

**Kind:** architecture. **Severity:** Low. *Read.*

**Sites:** the scan-rate bounds and default, `clamp-scan-rate`, and the frame and draw durations are in `idn/stream.clj:348-405`. Seven files outside `idn/` use them, among them `backend/streaming_engine.clj`, `output/lsps.clj`, `output/api.clj` and `output/scan_rate.clj`. The cleaning step for every driver is `idn/frame_rules.clj`.

**What it costs.** The generic layer depends on one driver, and the scan-rate rules are split over two files that must be read together. LSPS can't be read without IDN.

**Fix.** Move the scan-rate and duration functions to `output/scan_rate.clj`, which is already pure. `idn/stream.clj` keeps only the 24-bit limit of its duration field. **`frame_rules.clj` is on the safety list: moving that file needs the owner's yes**, and it isn't worth asking for alone.

**Files:** 8, mostly requires. **Size:** S. **Risk:** low. **Held by:** `scan_rate_test`, `idn_stream_test`, `reference_test`. Do it with F1.

**Tried to refute:** `scan_rate.clj` requires `idn.stream`, so the move reverses that edge; `idn.stream` would then require `output.scan-rate`, which needs only `cue-timing`. No cycle.

### Still open from earlier reviews

| Id | What | Today |
|---|---|---|
| 2026-12-22 04 #1, #2 | The pull loop overfills a queue with pictures over 50 ms, and sends `[]` about every ms while dark | `backend/streaming_engine.clj:552` `pull-loop`. Planned in `plans/2026-12-24-buffered-pacing`, waiting on BP1–BP3 |
| 2026-12-22 04 #8 | `limit-points` cuts with `frame/take`, which can end lit; the engine cuts first, so the app never reaches it | `idn/stream.clj:268`. `kept-plans/scanner` adds a wire test nearby |
| 2026-12-22 04 #9 (from 2026-12-03) | `:cancelled?` reads a flag that a restarted engine sets again. Latent: the runtime builds a new engine each time | `backend/streaming_engine.clj` `open-session!` |
| 2026-12-22 04 #11 | A DAC that has gone still reads "Streaming" | `idn/driver.clj:189`: still no `:status` |

## 3. Looked at and left alone

- **The push and pull loops.** They already share sending, recovery and the ending. What is left differs for a reason: one follows the clock, the other the queue. Buffered pacing will reshape the second.
- **The driver and exporter registries.** Both are about 25 lines of register, look up and list. `output/addons.clj:195` already treats them as one table. A shared registry would only move the lines.
- **The .ild export beside the exporters.** One writes what a given laser is sent, after calibration and zone; the other writes content before both. That is a documented difference (`docs/EXPORTERS.md`).
- **A show export renders the whole show once per zone, plus once to find the zones** (`services/export.clj:119-137`). An exporter pulls one zone's frames at a time, so one pass would have to store the rest. Not worth it without a complaint about speed.
- **Two point encoders, IDN's and `sample_format`,** which round differently. Parked by the 2026-12-22 review; I agree.
- **`report-chain-failed!`'s odd condition** (`backend/multi_engine.clj`). It avoids a write per frame for a fault the status already shows. Safety stage; leave it.
- **Intent, registry and published status of streaming.** Three values, but each means something else: what was asked for, what runs, what the UI was last told.
- **`before-start` in `output-runtime/open!`.** It lets Stream end a dry run without a require cycle. Fine.
- **OPEN_STAGGER_MS, the dark tail's late frame, the close on its own thread.** They look like timing hacks. Each is in the contract, with a measured or modelled reason.
- **LSPS's lock and second close socket.** They keep the close packet after the last frame's packets, as the protocol needs.
- **`dmx/`.** Pure, tested, and unused by the app. The owner decided to keep it.
- **`profiling/`, `lead_advice.clj`, `host.clj`, `dark_latch.clj`, `networks.clj`.** Sound.

## 4. For other areas

- **State, files:** five places stage a file and move it into place: `state/ilda_files.clj:64`, `state/persistent.clj:513`, `state/rig_store.clj:105`, `output/addons.clj:409-415`, `services/export.clj:231`. Two have no fallback when an atomic move isn't supported. Add-on exporters write any format through `ilda-files/write-file!`, which has nothing to do with ILDA.
- **Events, state:** "an `ex-info`'s own sentence, else Couldn't …" is written twice: `state/ilda_files.clj:75` and `events/core.clj:557`.
- **Events, views:** `events/handlers/ilda.clj` and `events/handlers/export.clj` are two export dialogs with the same open, set, save, chosen and done steps.
- **Events, views, routing:** F1's largest share is in `events/handlers/projector.clj` (12 of the 41 lines), `subs/projectors.clj` (7) and `routing/rig.clj` (6).
- **Animation:** the timing context map is built by hand in `services/audition.clj:137` and `services/export.clj:182`, beside `cue-timing/get-cue-timing-context`.

## 5. Not read

- `docs/OUTPUT_DRIVERS.md` from §3.2's packet flags to the end, §4 included.
- The rest of the two add-ons: only their pacing files and parts of ILDAWave's driver.
- Most tests: I grepped them for callers and read few in full.
- The 2026-12-04 and 2026-12-22 area files other than 04 and the overviews, and the cljfx review.
- There are no Java sources in the repo.
