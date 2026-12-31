# Tech debt sweep 11 · Mechanisms built more than once

Read at `120e3daba` (HEAD `4a4b7fde4` adds only the brief). Paths are under `src/laser_show/` unless they start with another folder. *Ran* = a grep count or a headless one-shot probe outside the repo; *Read* = code read only. No suite was run. The machine was busy (load over 100), so nothing here is a timing claim.

## 1. Summary

**Verdict: healthy.** The mechanisms where a mistake is expensive are already shared or differ for a reason: `common/worker` for device threads, `common/timing` for pacing, one timer scheduler and one async helper for effects, `u/last-n` for bounded histories, tokens that reject late answers. What is left is mostly about **failures**: how one is worded, how often it is logged, and how it travels to the UI. There are two or three ways to do each, and the copies disagree in ways a user can see. Findings 1 and 2 are bugs I reproduced. Findings 3 to 5 are Med or Low with a concrete disagreement, 6 and 7 are Low. Registries, lifecycles of loop threads, clocks and stale-result tokens should stay apart (§ 3).

## 2. Findings

### 1. Two ways to word a failed file operation; most callers use the one that prints a path instead of a reason

**Reuse / parallel concept · Med · *Ran***

`common/util.clj:229` `file-error-text` turns a file exception into words. `common/util.clj:223` `error-text` gives the exception's message, which for `java.nio` exceptions is only the path. Two callers use the first: the show zip (`state/persistent.clj:553`) and the rig (`state/rig_store.clj:137`). The other file reads and writes use the second, or the raw message.

Probe: writing into a folder without write permission.

| Writer | What it says |
|---|---|
| Rig | `no permission to write rig.edn` |
| ILDA export and every add-on exporter | `Couldn't write out.ild: /var/…/.out.ild.1188791137157995666.part.` |
| Settings | `/var/…/settings.edn.edcd624b-ce76-43ec-9ddf-e4a601c72e1c.tmp` |
| ILDA read, file gone | `Couldn't read x.ild: /Users/a/x.ild.` |

- **Sites on `error-text`:** `state/ilda_files.clj:77`, `:83`; `state/cell_file.clj:196`, `:209`, `:262`; `state/settings_file.clj:78`; `state/recent_file.clj:83`; `state/persistent.clj:454`, `:492`; `events/core.clj:203`, `:382`, `:559`, `:604`, `:614`, `:627`, `:637`.
- **Sites on the raw message:** `output/addons.clj:101`, `:171`, `:290`, `:308`, `:368`. With no message these end in "Can't read x: " and nothing.
- **Also copied:** "an ex-info's own sentence, else *Couldn't … path: reason.*" is written at `state/ilda_files.clj:75` and again at `events/core.clj:555`.
- **Cost:** the user gets a hidden temp file's name and no reason. The show and rig paths were fixed on 2026-12-13 (`5ea71faf4`); the export writer (`f11df1f5b`, a day earlier) and add-on exporters (`ba332c24d`, 2026-12-25) never picked it up.
- **Root cause:** the general helper has the shorter name and accepts a file exception silently.
- **Fix:** one `common/files/failure [verb path throwable]` that returns the whole sentence: an ex-info's own, else `Couldn't <verb> <file name>: <file-error-text>.` Move `file-error-text` there. `file-error-text` says "no permission to **write**" whatever was tried, so it needs the verb too. `error-text` stays for everything that isn't a file.
- **Size:** S–M, about 8 files. Risk low, text only. Tests: `common/util_test.clj:114` has the table; add a read row, and one row per writer that it is connected.
- **Tried to refute:** the temp name isn't stripped later. `settings_autosave.clj:38` and the `:failed` handlers put `:error` in the notice as it is.

### 2. `output-errors`' "log once, then every 10 s" is defeated when two steps share a key, and five other places throttle by hand

**Parallel concept, with a bug · Med · *Ran***

`backend/output_errors.clj` is the good version: a stack the first time, a count every 10 s, a line on recovery. It relies on one rule nobody checks: *only the code that failed may clear the key.* The show clock breaks it twice.

- **`services/show_clock.clj:356` and `:367`:** `step!` reports `[:show-clock]` when `plan-iteration` throws, returns `{:tick? false}`, and then reaches `(ok! [:show-clock])` in the same iteration. Probe, 5 iterations: 5 WARNs with stacks and 5 "recovered after 1 failure". At 60 Hz that is 60 stacks a second, and the clock isn't ticking.
- **`:147` and `:164`:** `stats-step` and `status-step` share `[:show-clock-status]`. When the frame-stats job fails, the first reports and the second clears it in the same tick. Probe, about 2 s of ticks: 9 WARNs with stacks, 9 recoveries, where the contract says one WARN.

The log file keeps 25 MB in all (`common/log_file.clj`), so a flood pushes out the lines that explain it.

**A key can also outlive what it names.** `[:render cell]`, `[:effect id]`, `[:run cell]` and `[:live-edit source-id]` are cleared only by that thing's next success. Delete a cue while it fails and its key stays for the session. `forget!` exists for this, and only the engine calls it (`backend/streaming_engine.clj:162`). Nothing wrong is shown, but `failing?` stays true, and it gates extra per-frame work (`animation/effects.clj:307`, `:550`, `:602`; `backend/multi_engine.clj:241`). Cost *unverified*.

**The hand-made throttles:**

| Site | Rule | Differs from `output-errors` |
|---|---|---|
| `input/router.clj:13-25` | 5 s per handler, `nanoTime` | no count, no recovery line |
| `input/gamepad.clj:117` | none: ERROR each second, forever | no stack either |
| `idn/stream.clj:266-276` | 5 s, wall clock, `compare-and-set!` | – |
| `state/recovery_store.clj:61-68` | once per distinct reason | the right rule for it |
| `views/components/clock_view.clj:111` | once per widget | never says it recovered |

`output-errors` itself times with `currentTimeMillis` (`:29`). A clock stepped back an hour silences every failing key for that hour; the router's `nanoTime` doesn't have that problem.

- **Root cause:** the facility lives in `backend/`, so `input/` and `views/` don't look there, and `ok!` is a separate call the author must place.
- **Fix, in this order:**
  1. Give `stats-step` its own key. In `step!`, call `ok!` only when `plan-iteration` returned. S.
  2. Add `(output-errors/guarded key fallback f)`: runs `f`, clears on return, reports on a throw. Use it for the plain sites: `show_clock.clj:51`, `:182`, `:196`, `:232` and `frame_service.clj:187`, `:401`, `:478`. The chain and safety sites have extra steps in the catch and stay as they are.
  3. Time by `nanoTime`, keeping wall time only for `:first-ms`. Use it from the router and the gamepad. Move it to `common/` in the same change, since `animation/`, `events/` and `services/` already require it.
  4. Drop keys whose cue or effect has gone, when the runs are stepped.
- **Size:** 1 is S, all four M. Risk low for 1 and 2. A router key would make `failing?` true, so 3 needs that gate to ask about output keys only. `backend/multi_engine.clj`'s reports are safety-stage code: **leave them, or get the owner's yes.**
- **Tests:** `output_errors_test.clj`, `show_clock_test.clj` (no test makes `plan-iteration` or the stats job throw), `router` tests, `open_sweep_test.clj:34`, which lists the keys.
- **Tried to refute:** both throws are unlikely, since the two functions are small. But this is the code for the unlikely case, and `:352-358` was written to survive exactly it.

### 3. An engine's failure becomes a string in `backend/` and is parsed back into data in `status/`

**Architecture · Med · *Read*, producers *Ran* by grep**

`output-errors/message` (`backend/output_errors.clj:31`) writes a Throwable as `"java.net.SocketException: Host is down"`. `projector-status` passes that on, and `status/words.clj:12` splits it again with a regex to get the class and message. Other states are recognised by comparing English text:

| `status/words.clj` | Matches | Produced at |
|---|---|---|
| `:68` | `Output driver (\S+) is not installed` | `output/driver.clj:176`, `backend/multi_engine.clj:356` |
| `:78` | `The streaming thread ended` | `backend/output_runtime.clj:224` |
| `:75` | `No host` | **nowhere in `src/`**: only tests build it |

- **What it costs:** rewording a message in the backend silently drops the user's sentence and its fix, with no test joining the two ends. "No host" has already come apart: the branch is dead, and `words_test.clj:50` keeps it green. The driver id is in the exception's data (`{:driver id}`) and is thrown away, then recovered by regex.
- **The same failure has three shapes.** An address check sends `:error` and `:class` as two keys (`events/core.clj:313`), the engine joins them in one string, and a scan sends the message alone (`output/discovery.clj:119`), so `no-route?` (`words.clj:124`) must look at both a class and a piece of text.
- **Root cause:** `output-errors` keeps only `:message`. `:kind :safety`, `:kind :stuck` and `:busy?` show the better way: each was added as data when it was needed.
- **Fix:** keep `:class` beside `:message` in the entry, and have `projector-status` pass it on. Add `:kind :ended` and `:kind :not-installed` with `:driver`. `laser-error` then reads keys, `class-and-message` goes, and so does "No host". Matching the OS's own text ("host is down") has to stay.
- **Size:** M: `output_errors`, `output_runtime`, `status/words`, their tests, and the status table in `docs/OUTPUT_DRIVERS.md`. Risk low. `projector-status` isn't on the safety list, but `status-errors` and `config-errors` are: they give `{:message …}` maps, which still fit, so they need no change. **If one does, it needs the owner's yes.**
- **Tried to refute:** the string is also the tooltip's raw text, so it is still wanted. That is a reason to keep it, not to parse it.

### 4. "Write beside it, then move it into place" is written five times, with different guarantees

**Parallel concept · Low–Med · *Read***

| Site | Forced to disk | If the atomic move isn't supported | Used by |
|---|---|---|---|
| `state/rig_store.clj:109` `write-text!` | yes | plain replace | rig, settings, recent, recovery's edn |
| `state/persistent.clj:511` | yes | **fails** | show zip, recovery's zip |
| `state/ilda_files.clj:55` `write-file!` | no | **fails** | ILDA export, add-on exporters |
| `output/addons.clj:401-417` | no | plain replace | add-on install |
| `services/export.clj:227` `move-folder!` | no | plain move | a show's export folder |

- **The disagreement:** three sites think the fallback is needed and two don't. All five move within one folder, where I'd expect the fallback never to run (*unverified* on network drives). If it can run, the show zip is the one that most needs it, and it is the one without.
- **It reaches findings elsewhere:** `state/settings_file.clj` and `recent_file.clj` require `rig-store`, a namespace about the rig's lock and writer thread, only for `write-text!`.
- **Fix:** `common/files/replace! [path write! {:force? :before-move!}]`, one temp-name rule, one move rule, cleanup on a throw. The first three rows become callers, as does the add-on install. `move-folder!` moves a folder and `state/cell_file.clj:163` must never replace a file: **leave those two apart.**
- **Size:** M, 6 files. Risk low to Med, since it is the save path. Held by `persistent_test`, `rig_store_test`, `serialization_test` and `addons_test`. Do it with finding 1, in the same namespace.

### 5. A typed number is read by about ten parsers that accept different text

**Reuse · Low–Med · *Read*, sites *Ran* by grep**

`common/text.clj:52` `parse-number-text` is the shared one. These don't use it:

| Site | Field | Own rule |
|---|---|---|
| `views/toolbar.clj:125` | BPM | anything `parse-double` takes, above 0 |
| `events/handlers/shows.clj:203` | BPM in the Shows table | digits and a point only, so `0` passes and becomes 20 (`clamp-tempo`), `1e2` is refused |
| `views/components/safety_editor.clj:164` | zone coordinate | a comma counts as a point; out of range is refused, not clamped |
| `events/handlers/step_grid.clj:152`, `events/handlers/cue_chain.clj:181` | step grid, speed | the same line twice |
| `views/dialogs/export.clj:33`, `views/dialogs/ilda_export.clj:74` | export beats, fps | the same line twice |
| `events/handlers/modulator.clj:134` | number list | – |
| `events/handlers/projector.clj:347` | port | repeats 1–65535 beside `fields/port` and `commit-field/parse-port` |

- **What a user sees:** `0,5` works in the safety editor and nowhere else. In the BPM field `127,5` is dropped with no message. BPM has three entry points (the inspector's goes through `parse-number-text`) with three rules.
- **The way back is copied too:** `views/dialogs/export.clj:18` `number-text` and `views/dialogs/ilda_export.clj:27` `beats-text` are the same fn, a `phrases/number-text` that doesn't round to two places. Neither guards against infinity, but it can't reach them: the handler checks the range (`events/handlers/export.clj:48`).
- **Fix:** let `parse-number-text` accept a decimal comma, and call it from the rows above. BPM gets one `cue-timing`-level reader for the toolbar and the table. The port row uses `fields/whole-in-range fields/port`. Keep `parse-scan-rate` (`25k`) and `timeline/shows.clj:365` (a search query): different languages.
- **Decide first:** a modulator list splits on commas, so the comma rule can't go there.
- **Size:** S–M, 8 files. Risk low. Tests: `common/text` tests hold the table; the callers get one connected check each. For the safety editor, only its parser would change, not what a zone accepts. **It feeds a zone edit, so show the owner before touching that row.**

### 6. Nine small caches in two patterns, each written by hand

**Parallel concept · Low · *Read***

**Pattern A, "keep the last N", four copies of the same three lines:** `animation/warp.clj:327-343` (16, by `=`), `animation/effects/calibration.clj:28-40` (16, by `=`), `routing/target_steps.clj:215-226` (16, by `identical?`), `routing/targets.clj:159-174` (8, by `identical?`).

**Pattern B, "clear everything when full", five copies:** `animation/text.clj:115-125` (256), `animation/effects.clj:373-391` (4096), `services/audition.clj:229-268`, `views/components/visual_editors/gradient_cache.clj:46-66` (64), `views/components/visual_editors/timeline/draw.clj:568-590` (128).

- **Where they disagree:** A's lists are `defonce` in three places and a plain `def` in calibration. `dev/reload.clj` reloads with `require :reload`, which keeps a `defonce`. So after editing `plan-of` or `step-targets`, a show's existing mesh or steps keep the old code's result until a restart, while a calibration curve updates. The two in `views/` have the same fault.
- **Root cause:** no home for it; each was right when written (`d8cc195d9`, then `fc1a09c7f` copied it).
- **Fix:** `common/memo.clj` with `last-n-memo [n same? f]` for A, held in a plain `def` so a reload empties it. For B, change `defonce` to `def` in the two view caches and stop there.
- **Leave apart:** B's five differ in key, thread and value, and share one line. `state/subscription_cache.clj` implements cljfx's protocol. `ilda_store`'s cache is budgeted by points. `routing.rig/cached-routing` and `frame_service`'s memos are values threaded through the tick, which is better than an atom.
- **Size:** S, 6 files. Risk low, but A is on the render path: quote the allocation scorecard before and after.

### 7. `output-runtime` has its own copy of the worker lifecycle, without the part that rejects old work

**Parallel concept · Low · *Read***

`common/worker.clj` has `:idle`, `:open`, `:closed` and a **generation**, so a request from before `close!` can tell that it is old. Devices, Link and the CDJ network use it. `backend/output_runtime.clj:61-63`, `:299-314`, `:343-355` keep the same three states with no generation: `closed?` (`:81`) asks only about *now*.

- **What can go wrong:** `drain!` waits `timeout-ms` and then `CLOSE_MS` for a running sync (2.5 s from `app/stop!`), then returns whether or not it ended. If `open!` follows, the old sync's `(when-not (closed?) …)` at `:160` and `:118` is true again. It goes on starting engines for the old rig on the old thread while the new thread runs its own sync. The later `assoc` in `!registry` can then drop an engine that is still streaming.
- **How likely:** very unlikely. The old sync must overrun, which takes about four lasers whose `:close!` hangs, and the app must restart inside one JVM. Quit isn't affected: nothing calls `open!` after it. So this is a developer's `(start)`, or a test.
- **Known gap:** `verify-output-lifecycle` lists "`open!` after `drain!`" under what its model leaves out.
- **Fix:** build `!runtime` from `worker/idle`, and pass the generation from `run-next!` through `sync!` to `register-and-start!`, which checks `worker/current?` under the lock. Keep the queue, the fair lock and `drain!`'s interrupt rules: they are real differences.
- **Size:** S–M, one file, plus a walk step and the 200-seed sweep. Not on the safety list, but it is the engine lifecycle. I would do it only when that file is next open.

## 3. Inventories

### Registries

| Registry | Site | Id already taken | Read as data by |
|---|---|---|---|
| Output drivers | `output/driver.clj:33` | refused | `descriptors` |
| Exporters | `output/exporter.clj:26` | refused | `descriptors` |
| Effects | `animation/effects.clj:29` | replaced | `animation/registries.clj` |
| Modulators, and their compilers | `animation/modulator_registry.clj:9`, `:24` | replaced | the same |
| Input handlers | `input/router.clj:9` | replaced | – |
| State domains | `state/core.clj:23` | replaced | – |

**Leave apart.** Add-on ids must be refused when taken. Effects must be replaceable, or a code reload couldn't work. Drivers and exporters are near twins, but both are in `output/`, and `addons.clj`'s `kinds` table already treats them alike.

### Caches

Finding 6 has the nine keyed ones. The rest:

| Cache | Site | Emptied by |
|---|---|---|
| Subscriptions | `state/subscription_cache.clj` | two generations |
| Decoded ILDA frames | `animation/ilda_store.clj` | a point budget |
| Routing | `routing/rig.clj:477` | identity of its inputs, held in the clock's runtime |
| Refs of a laser | `routing/rig.clj:487` | identity, one slot |
| Live-edit state | `events/live_edits.clj:93` | identity, one slot |
| Comp regions | `views/…/timeline_editor.clj:94` | identity, one slot |
| Preset and chain frames | `services/frame_service.clj` | rebuilt each tick from the last |

### Threads, lifecycles and pollers

| Owner | Kind | Shared part it uses |
|---|---|---|
| `input/devices.clj`, `input/link.clj`, `input/djlink.clj` | request worker plus a periodic task | `common/worker`, all of it |
| `backend/output_runtime.clj` | request worker plus a 250 ms ticker | thread factory only (finding 7) |
| `services/show_clock.clj`, `input/gamepad.clj`, LTC in `devices.clj`, `services/dry_run.clj` | loop with a stop flag | `daemon-thread`, `join-fully` |
| `backend/streaming_engine.clj` | loop with a stop flag and a deadline | `daemon-thread`; its own `join-until` |
| `state/rig_store.clj`, `state/recovery_store.clj` | one delayed writer each | thread factory |
| `events/effects/async.clj`, `timers.clj`, `events/core.clj` | effects pool, timers, event thread | thread factory |
| `services/audition.clj`, stats in `show_clock.clj` | background renders, stats | thread factory |
| `input/learn.clj:99`, `output/discovery.clj:113` | bare `future` | none |

**Leave the loops apart.** What they share is "clear the flag, join, warn if late", about four lines, and each stops something different after it.

### Retry, delay, expiry and timeouts

| Rule | Sites |
|---|---|
| Fixed retry | driver open 1 s (`streaming_engine.clj:29`), LSPS replies 50 ms, gamepad 1 s, MIDI plug check 3 s |
| Newest wins, after a delay | rig 500 ms, recovery 5 s and at most 30 s, CDJ decks 250 ms, output sync queue |
| At most every N ms | `show-time/report-interval-ms`, frame stats, `timecode_hub/mirror-status` |
| Expires by a timer with an id | notice, gesture alarm |
| Expires by a waiting thread | input learn, 30 s |
| Expires when read | Identify, MIDI Clock, MTC, LTC, Art-Net, LSPS replies |

No backoff anywhere, and none is needed: every target is local or on a LAN.

### Clocks

`System/nanoTime` is called raw 88 times and through `timing/nanotime` 16 times, `currentTimeMillis` 44 times (*Ran*). Durations use `nanoTime` except `output-errors` (finding 2), `idn/stream.clj:273` and undo's merge window. `show_time/snapshot-age-ms` and `woke?` read both clocks on purpose: a sleeping Mac's `nanoTime` stops.

### Runtime atoms and who resets them

`app/stop!` (`app.clj:341`) resets about 20 owners by name. Not reset: `input/store.clj:38`, the MTC, MIDI Clock and Art-Net decoders, `output-errors`, the profiler's send rings, thumbnails, and `ilda_store`. **Leave it.** The app has one life per process, and the ILDA store must outlive a show for undo. A "reset everything" registry would hide the order `stop!` depends on.

### Tokens that reject stale results

| Token | Site | Rejects |
|---|---|---|
| Worker generation | `common/worker.clj` | requests from before `close!` |
| Connection token | `input/link.clj`, `input/devices.clj` | a closed connection's callbacks |
| Session id | `input/djlink.clj` | an older connection's events |
| Run and session tokens | `backend/streaming_engine.clj:152` | a retired run's thumbnail and errors |
| Latch generation | `backend/dark_latch.clj` | a release older than the last BLACKOUT |
| State epoch, app instance | `state/core.clj`, `events/core.clj` | an old app's writes |
| `:document-id` | `events/helpers.clj:121` | an answer for a show no longer open |
| Request, scan, check, run, learn, review ids | `events/handlers/*` | an answer that was superseded |
| Safety zone versions | `events/safety_guard.clj` | an edit of a zone that moved |

**Leave apart.** Each compares one value, and the hard part is choosing what it is tied to. `h/latest-request?` already serves the device requests. I found no late answer that goes unchecked and matters.

### Error words

| Function | Gives |
|---|---|
| `u/error-text` | message, else class name |
| `u/file-error-text` | words for a file exception |
| `output-errors/message` | `class: message`, for the log and the status |
| `addons.clj:186` `root-message` | `error-text` of the innermost cause |
| `words/listen-failure`, `djlink/error-sentence` | "another program has the port", each walking the causes |

### Values from files and devices

`cue-timing/finite`, `finite-in` and `finite-in-spec` are used nearly everywhere (30 or more call sites). "Finite, rounded, as a long" has small variants: `fit_guard.clj:21`, `status/lead_test.clj:87`, `output/driver.clj:380`, `idn/stream.clj:375`, `output/fields.clj:60`. They round, floor or refuse differently, and each difference is wanted. `common/text.clj:19` `whole-long` refuses a fraction. **Leave apart**; `deslop-repo/*` owns the hand-made finite checks.

### Ids and free names

`random-uuid` is called 78 times (*Ran*): 34 in `events/`, 22 in `timeline/`, 5 in `animation/`. "The name, then 2, 3 …" is written five times: `state/cell_file.clj:66`, `events/handlers/zone_groups.clj:52`, `routing/rig.clj:600`, `state/rig_store.clj:50`, `state/recovery_store.clj:192`. **Leave apart**: each is one line of `remove` and `first`, over different separators and different meanings of "taken".

### Change detection

Identity first, then `=` where a rebuilt equal value must not count. The `*-same` helpers in `common/util.clj:195-221` and `domains/differs?` are the shared parts. The four autosave and sync middlewares in `events/handlers/` compare different slices. **Leave apart.**

### Bounded histories

All of them copy when they trim: `u/last-n` in `midi_clock.clj:76`, `lsps.clj:217` and `history.clj:394`; `take-last` in `tap_tempo.clj:32` and `recording_takes.clj:715`; `take` in `pulses.clj` and `recent_file.clj:71`; a ring buffer in `frame_profiler.clj`. The leak of 2026-12-22 (T2) is gone, and I found no new one.

## 4. Looked at and left alone

- **`streaming_engine/join-until` beside `worker/join-fully`:** it waits to a nanosecond deadline and returns the interrupt for `stop-all!` to restore at the end. `94f1a7cf8` made that change for a real fault.
- **Bare `future` in learn and discovery:** their threads aren't daemons and have no useful name, but `exit!` calls `System/exit`. Discovery also needs `future-cancel`.
- **`output-errors` and `status/problems`:** one is a log throttle, the other a list the user dismisses.
- **Two shutdown hooks** (`output_runtime.clj:398`, `rig_store.clj:262`): four lines each, and independent.
- **Low-priority thread factories** (`recovery_store.clj:46`, `audition.clj:234`): two copies of a `reify`. Worth a priority argument on `daemon-factory` when next touched.

**Older findings still open:**

- 2026-12-13 02 #7, `now-ms` written three times: `backend/output_errors.clj:29`, `input/djlink.clj:225`, `input/djlink_sim.clj:22`.
- 2026-12-04 plan 08 C and D, `Thread/sleep` in device loops: `input/gamepad.clj:111`, `:119`, `input/djlink.clj:376`.
- 2026-12-04 plan 02 P2 and P4, `random-uuid` in pure code: 28 sites in `timeline/`, `animation/` and `triggers/`.

## 5. For other areas

- **State:** `rig_store.clj:221-259` and `recovery_store.clj:85-112` are the same newest-wins delayed writer, with one extra rule each. Settings and recent shows have neither: they write and force to disk on the event thread (`events/core.clj:188`, `:192`). The Link latency spinner (`views/components/link_settings.clj:92`) sends one event per step, so holding it queues one forced write per step ahead of presses. Its cost is *unverified*.
- **State:** `settings_file.clj:34` keeps one unreadable copy and overwrites the last; `rig_store.clj:48` keeps every one.
- **Output:** `driver/register!` and `exporter/register!` are the same function, down to `swap-vals!` and "is already taken".
- **Input:** `submit!`, `open!` and `release!` in devices, Link and the CDJ network repeat about 30 to 40 lines each on top of `common/worker`.
- **Views:** three "settle, then act" timers: `applied_value.clj:137`, `commit_field.clj:68`, `show_table.clj:421`.

## 6. Not read

- In full: `views/` outside the files named here, `timeline/` beyond grep hits, `css/`, most of `rekordbox/` and `dmx/`.
- `dmx/merge.clj`'s source expiry and sequence window: seen by grep only. It is staged code.
- The add-on repositories, which may rely on `output-errors`' wording through `docs/OUTPUT_DRIVERS.md`.
