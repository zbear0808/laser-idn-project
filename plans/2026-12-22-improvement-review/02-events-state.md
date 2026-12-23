# Improvement review 02 · Events and state

**Status:** Review (2026-12-22)   **Last verified against:** `853fac6b`
**Scope:** `src/laser_show/events/**`, `state/**`, `subs.clj`, `subs/**`, `app.clj`, `common/**`, `status/**`. Paths below are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`.
**Related:** `plans/2026-12-03-improvement-review/02-events-state.md` (the last review of this area), `plans/2026-12-14-cljfx-review/` (its open state findings are listed in § 5, not repeated), `plans/2026-12-13-alpha-readiness-review/02-release-blocking-code.md` F7.

**How this was checked.** Read of the area, then two one-shot headless JVMs from a scratch folder outside the repo:

- **p**: events through `events/handle-event-pipeline` and `ordered-pipeline`, no app (#3, #4, #5, #6).
- **q**: the isolated `start-test!` app through the `:probe` alias (#1, #2). Machine: macOS arm64, 8 cores, load average 28 because other agents were running. So wall times are upper bounds. CPU times and bytes are quoted beside them, and the CPU times can be somewhat inflated too.

None of the six branches named in the brief changes a file in this area.

## 1. Summary

The pipeline, undo, late-result checks, bad-value handling and New/Open resets are in good shape, and most of the last review is built. One High finding is left: Save runs on the event thread, and pretty-printing makes it slow enough to feel. A HIT queued behind ⌘S waited about 0.8 to 1.0 s on the untouched default show, and 2.7 s on ten 200-clip shows. Replacing the zip's pretty printer with `pr-str` cut `write-project!`'s CPU time by 83 to 86 %, so the first fix is one line. The recovery copy pays the same cost every few seconds during a live edit. The rest is smaller: Link settings that never persist (including "Auto-connect on startup"), a Show Lock rule the timeline inspector walks around, a show zip that still isn't synced to disk, and one real case of the effect-order bug the last review called latent.

## 2. Findings

**1. ⌘S stops every press until the whole show has been pretty-printed, written, read back and compared.**
**High** · *Ran* (q)

**Checked ([verify-b](verify-b.md)): confirmed, lowered to Med.** HIT, learned OSC keys, tap tempo and BPM edits wait; BLACKOUT, MIDI faders and the show clock do not. The waits below are upper bounds from a loaded machine. Q1 reads back equal. M1 was once deferred by the owner (`d22f7605`), so it needs asking.

- **Where:** `events/core.clj:204` (`effect-save-project` calls `write-project!` inline), `state/serialization.clj:38` (`:pretty? true` for each zip member), `state/persistent.clj:479` (`write-project!`), `events/handlers/menu.clj:266` (`save-to` also opens the whole show once, to check it, before the write).
- **Measured.** "Press" is a `:vibe/press` HIT dispatched right after `:file/save-as-result`, timed until it was handled, three runs each:

| Show | Press waited | `write-project!` CPU, now | CPU with `pr-str` | Allocated, now → `pr-str` | Zip |
|---|---|---|---|---|---|
| Default show, untouched | 775, 893, 1017 ms | 493 ms | 85 ms | 936 → 226 MB | 25 → 22 KB |
| Plus 10 timeline shows of 200 clips | 2760, 2656, 2769 ms | 3134 ms | 429 ms | 5625 → 1271 MB | 183 → 178 KB |

- **Why it matters:** cue, vibe, MIDI, OSC and tap-tempo presses all queue behind it. Pressing ⌘S during a song is normal use. A pad's press is timed when it is handled (#9), so its tap or hold is also misread.
- **Tried to refute:**
  - The kill latch engages on the dispatching thread (`events/latching.clj`), so E-STOP and BLACKOUT still go dark at once. The show clock keeps drawing. This is not a safety finding.
  - Show Lock refuses Save (`events/show_lock.clj`, `blocked-events`), but the lock is off by default.
  - The alpha review's F7 found the inline save by reading and left its length *unverified*. The last review here kept it deferred because "nothing new shows they hurt". This is the new evidence.
- **Fix:** § 3 Q1, then M1.

**2. The recovery copy does the same work during the show, every few seconds of editing.**
**Med** · cost *Ran* (q), effect on frames *unverified*

- **Where:** `state/recovery_store.clj:70` (`write-copy!` calls `write-project!`), 5 s after the last edit and at most 30 s into a run of edits.
- **Problem:** each copy allocates 0.9 GB for the default show and 5.6 GB for the ten-show set, on a `MIN_PRIORITY` thread. Priority doesn't limit garbage, and the frame path shares the heap.
- **Why it matters:** live edits with lasers running are the case the copy exists for. Whether it costs a late frame needs a timing run on a quiet machine. The bytes alone justify Q1.
- **Fix:** Q1 covers it.

**3. Six Settings switches are forgotten at every start, and one of them does nothing.**
**Med** · *Ran* (p)

- **Where:** `state/domains.clj:488` (`machine-config-keys` has no Link, gamepad or keyboard key), `:406-412` (they live only under `[:backend …]`), `events/handlers/timing.clj` (`:timing/link-set-*`).
- **Problem:** turning off "Auto-connect Carabiner on startup" gave only a `:state` effect, with no `:settings/write`. After `settings-document` → `apply-settings`, auto-connect, Align beats, Link latency, gamepad and keyboard were all back at their defaults. "Sync BPM from Link" is stored the same way (*Read*).
- **Why it matters:** auto-connect is read in one place, at start (`handle-timing-carabiner-auto-connect`), where it is always true. So the checkbox can't work. A Link latency found by ear is lost each night with no message.
- **Fix:** § 3 Q2.

**4. Show Lock refuses a show's tempo in the Shows table, but not the same edit in the inspector.**
**Med** · *Ran* (p)

- **Where:** `events/show_lock.clj:75` (`commit-edit-refused?` looks only at `:shows/commit-edit`), `views/components/visual_editors/timeline/inspector.clj:361-376` and `toolbar.clj:272` (both send `:timeline/apply-op` with `:set-tempo` or `:set-tc-start`).
- **Problem:** with the lock on, setting BPM 90 from the table left 120 and showed "Show tempo or TC start edit refused". The inspector's event set 90 and said nothing.
- **Why it matters:** the tempo and timecode start decide what a chased show draws. The lock's own notice says they are protected.
- **Not a bug:** `:timeline/apply-op` goes through a lock on purpose, for Record Quantization (`record-quantization-runs-with-the-lock-on-test`). So the check has to be on the op.
- **Fix:** § 3 Q3.

**5. SHOW LOCK still lets calibration mode replace a laser's show with the test pattern.**
**Med** · *Ran* (p) · Prior: 02 #3, decision 5, never answered

- **Where:** `events/handlers/projector.clj:722`, no rule in `events/show_lock.clj`.
- **Problem:** locked and streaming, `:projectors/toggle-calibration` set `:calibrating-projector-id` with no notice. Unlike Identify, it doesn't ask and has no time limit.
- **Limits:** the light stays inside the safety zone, and Stop or E-STOP clears it.
- **Fix:** § 3 M3, after the owner's answer.

**6. An event's own snapshot effects run after its follow-up's newer ones, and now one case is real.**
**Med** · order *Ran* (p), consequence *Read* · Prior: 02 #6 ("latent"), item 2.7, not built

- **Where:** `events/core.clj:760` (`state-first` leads with only `:state` and `:input/sync-learn`), `events/handlers/recovery.clj:49` (merges `:recovery/write` at the end), `events/handlers/recording.clj:143` and `:151` (a take and a `:dispatch` that quantizes it: two document changes in one turn).
- **Problem:** `:recording/capture` with Record Quantization on gave the effects in the order `[:state :dispatch :recovery/write]`. The follow-up runs inline and submits the quantized show. Then the outer event submits its older, unquantized one, and `recovery-store/submit!` keeps the last.
- **Why it matters:** a crash before the next edit restores the take without its quantize. `:rig/write` and `:multi-engine/refresh` are merged the same way, so the next handler that changes the rig and dispatches another rig change would save an older safety zone. No handler does that today (grep of handlers returning `:dispatch`).
- **Fix:** § 3 Q4.

**7. The show zip is still moved over the old one without being forced to disk.**
**Med** (lost work, low likelihood) · *Read* · Prior: 02 #5, item 1.12: only its "say why" half was built

- **Where:** `state/serialization.clj` (`save-to-zip!` closes an `io/output-stream`), `state/persistent.clj:467` (`publish-project!`). The only `.force` in `src/` is in `state/rig_store.clj`, which the rig, settings and recent files use.
- **Why it matters:** a power cut soon after a Save can leave an empty or short zip where the good one was. The read-back only proves the page cache. The recovery copy is no backstop: a successful Save deletes it (`:recovery/clear`).
- **Fix:** § 3 Q5. Decision 12 asked whether older files must still open. "No Users Yet" has since answered that, so nothing blocks it.

**8. Save As trusts the chooser for the `.zip` extension.**
**Low** · *Read*, not checked on Linux

- **Where:** `events/handlers/menu.clj:322` passes `:file-path` on as it is. The ILDA export guards the same chooser with `ild-path` (`events/handlers/ilda.clj`).
- **Why it matters:** where the platform's dialog doesn't add the extension, "friday" is saved as `friday`. The Open dialog filters on `*.zip` and the file browser lists only `.zip` as shows (`state/cell_file.clj`, `kind-of`), so the show looks lost. Open Recent still finds it.
- **Fix:** § 3 Q6.

**9. On-screen pads still carry no input time.**
**Low** · *Read* · Prior: 02 #12, item 2.6

- **Where:** `events/handlers/vibes.clj:27` turns the raw JavaFX event into `:vibe/press` with no `:input-time`, so `timing/event-time` falls back to the handling time. Keys, MIDI and OSC are stamped (`events/handlers/triggers.clj`).
- **Why it matters:** behind any slow event, a held pad can read as a tap, and HIT's tap tempo is off. Q1 and M1 remove most of the exposure.

**10. Handlers that still change globals.**
**Low** · *Read* · Prior: 02 #17 (Save State Debug is now an effect)

- **Where:** `events/handlers/menu.clj:472` and `:476-483` (stream logging, zone routing debug), `events/handlers/timing.clj:57` (Play calls `ze/reset-zone-debug!`).
- `plans/2026-12-04-tech-debt/02-pure-handlers.md` covers handler purity. Add these three sites to it if they aren't listed.

**11. The same rule written in several places.**
**Low** · *Read*

- Why a show can't sync, in words, four times: `events/handlers/timeline.clj:685` and `:694`, `events/handlers/shows.clj:411`, `events/handlers/rekordbox_import.clj:168`.
- The request-id trio (`request`, `latest?`, `answered`): `events/handlers/input.clj:24-37` and `events/handlers/timecode.clj:12-25`.
- `h/chosen-target` rewritten inline at `events/handlers/grid.clj:182`.
- The rekordbox dialog's defaults: `rekordbox_import.clj:17` and `:25` repeat `state/domains.clj`'s, and the fps is a literal 30 in one and `tc/default-fps` in the other.
- `clock-text`: `events/handlers/recovery.clj:73` and `status/words.clj:68`.

**12. Leftovers.**
**Low** · *Read*

- `KEYFRAME SELECT` logs at INFO with every param, on each click (`events/handlers/keyframe.clj:122`).
- `handle-add-keyframe`'s docstring says a nil `params` is interpolated from the neighbours. The code copies the nearest keyframe's (`:130`).
- `[:playback :active-cell]` is written in four places, declared nowhere, and read only by its own writer (`animation/cue_timing.clj:293-323`). `[:ui :last-reload-timestamp]` is written and never read.
- `:history/coalesce-key` prefers the event's value and `:history/description` the effects' (`events/handlers/history.clj:382-383`).
- `start!` still doesn't stop a running app first (`app.clj:216`; `start-test!` does at `:359`). A second `(start!)` in a REPL leaves the first renderer mounted.

### Checked, nothing to report

- **New and Open.** `reset-session` clears playback, holds, vibe voices, learn, dialogs and history, and keeps E-STOP, BLACKOUT and its latch generation. The show clock drops runs, pulses and requests that left the state. Live drag edits are stamped with the document id. A chase report carries the document id too.
- **Undo.** Light changes ask first, runs of cues that went are stopped, and this machine's settings are outside the document.
- **`events/safety_guard.clj`** (safety stage, read only). An answer counts only for its own open question, and only while the zones it asked about are unchanged. No change proposed.
- **Bad values.** Saved numbers in shows and `settings.edn` are swept (`open-sweep-test`, `settings-file-test`). `[:rig :split-width]` and the timecode offsets are clamped where they are read.
- **Routing.** `routing-contract-test` now pins event domains and effect keys. A grep of handler branches found none without a sender.
- **Subscriptions.** No lazy sequence escapes and no raw state read. The wide ones are in the cljfx review.

## 3. Proposed improvements

### Quick wins

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| **Q1** Save without pretty-printing (#1, #2) | Drop `:pretty? true` in `save-to-zip!`, and fix its docstring. The read-back check already proves the content is equal. Rig, settings, recent and cell files stay pretty: they are small and meant to be read. Add a save metric (bytes for the default show) to the scorecard, before and after. | `state/serialization.clj`, `test/laser_show/state/serialization_test.clj`, the scorecard | S | Low |
| **Q2** Link, gamepad and keyboard settings persist (#3) | Add `[:config :link]` (`:auto-connect? :sync-enabled? :beat-sync? :latency-ms`) and the two `:enabled?` switches to `machine-config-keys`. Handlers write the live and saved copy, as `with-setting` does for MIDI. Apply them in `start!` before `:timing/carabiner-auto-connect`. Read latency with `cue-timing/finite-in`. Tests: a switch survives `settings-document` → `apply-settings`; auto-connect off gives no `:link/connect`; the bad-number sweep covers the latency. | `state/domains.clj`, `events/handlers/timing.clj`, `events/handlers/input.clj`, `app.clj`, `settings_file_test.clj`, `settings_autosave_test.clj` | S to M | Low |
| **Q3** The lock judges the timeline op (#4) | Refuse `:timeline/apply-op` when its `:op` is `:set-tempo`, `:set-tc-start`, `:set-chase` or a target op, with the notice the table uses. Test each in `show_lock_test.clj`, and keep `record-quantization-runs-with-the-lock-on-test` green. | `events/show_lock.clj` | S | Low |
| **Q4** Follow-ups run last (#6) | `state-first` puts `:dispatch` and `:dispatch-n` after the event's other effects. Update the order in `docs/CLJFX_STATE_MANAGEMENT.md` § The event pipeline. Tests: the key order, and a capture with quantize leaves the quantized show pending for recovery. Check the save chain (`:project/mark-clean` with `:then`): `:recent/remember` and `:recovery/clear` must run before Exit. | `events/core.clj`, `core_test.clj`, `recovery_handlers_test.clj` | S | Low to Med: it changes an order every event shares |
| **Q5** Force the show zip to disk (#7) | Write through a `FileOutputStream`, finish the zip, `.force` its channel, close, then move. A seam test records sync before move. | `state/serialization.clj`, `persistent_test.clj` | S | Low. Adds one disk sync to Save, so land Q1 first |
| **Q6** `.zip` on Save As (#8) | Add the extension when it is missing. The dialog asked about overwriting the typed name only, so if the longer name exists, ask before replacing it. | `events/handlers/menu.clj`, `menu_file_handlers_test.clj` | S | Low |
| **Q7** Leftovers (#12) | The log line to DEBUG, the docstring, the two dead keys, one precedence for the history keys (the effects win), `(stop!)` first in `start!`. | `keyframe.clj`, `cue_timing.clj`, `timing.clj`, `timeline/recording.clj`, `dev.clj`, `history.clj`, `app.clj` | S | Low |

### Medium refactors

**M1. Save off the event thread** (the rest of #1) · M · Med

- After Q1 a ten-show save still costs about 0.4 s of CPU inline.
- Steps:
  1. `:project/save` runs `write-project!` on one save worker, in order, and reports back stamped with `h/for-document`.
  2. **The baseline must be the document that was written.** `mark-saved` (`state/persistent.clj:192`) takes the *current* one. Once edits can land during a save, that would mark them saved and delete their recovery copy. Capture the document when the save starts and carry it to `:project/mark-clean`, which derives `:dirty?` against it. Clear the recovery copy only if the show is then clean.
  3. Save-then-Open and Save-then-Exit wait for the reply through the existing `:then`. A second ⌘S replaces a queued one.
  4. Move `save-to`'s `prepare-open` check to the worker too.
- Files: `events/core.clj`, `events/handlers/menu.clj`, `state/persistent.clj`, their tests, the effects table in the state doc.
- Tests: an edit made during a save stays unsaved; a press during a save is handled before it ends; New during a save doesn't mark the new show clean; Exit waits.

**M2. One home for each repeated rule** (#11) · M · Low

- A pure `timeline.shows/sync-problem-text`, a small request-id helper for `input.clj` and `timecode.clj`, and `h/chosen-target` in `grid.clj`. The rekordbox defaults and `clock-text` each keep one copy.

**M3. Calibration mode under the lock** (#5) · S once decided · Low

- **Owner question.** With SHOW LOCK on, should turning calibration mode on be refused? ★ Yes: refuse turning it on, and always allow turning it off. Other options: ask first while a cue plays, as Identify does; or leave it as today.
- Files: `events/show_lock.clj`, `show_lock_test.clj`. The lock isn't a safety stage file.

### Larger efforts

None. The event gate (last review's L1) stays parked with the plugins plan. `events/core.clj` is at 994 lines, so M1 is a good moment to move the file and device effects into `events/effects/`, but it needs no plan of its own.

## 4. Suggested order of work

1. **Q1**, alone and first. It is the biggest gain for the least risk, and #2 comes with it.
2. **Q5**, then **Q4**: both protect saved work, and M1 builds on them.
3. **Q2** and **Q3**, in either order.
4. **M1**, one owner, since it shares `core.clj`, `menu.clj` and `persistent.clj` with Q4 to Q6.
5. **Q6**, **Q7**, **M2**, and **M3** once answered.

**Dependencies on the other areas**

- **01 Views/UI:** Q3's refusal must put the inspector's field back (`commit-field` does). M1 may want a "Saving…" notice. #9's fix stamps the time in the pad views.
- **03 Animation:** Q7's `:active-cell` is written in `animation/cue_timing.clj` and `timeline/recording.clj`. `one-at-a-time/build` works on the start and stop paths there, so do it after that lands.
- **04 Output:** whether #2 costs a frame is a timing run for the agent that is alone on the machine.
- **05 Input:** Q2 touches the Link, gamepad and keyboard switches. #9 belongs with its clock work.
- **06 Testing:** Q1's scorecard metric.

## 5. Earlier findings

### `plans/2026-12-03-improvement-review/02-events-state.md`

| # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | Generic dialog events forge a safety question | **fixed** | `handler-owned` in `events/handlers/ui.clj` |
| 2 | What bypasses the lock or a question | **partly** | The trigger table and routing are pinned. `:dev/write-state`, `:force?` and `:source-trigger` stay open with the parked event gate |
| 3 | Lock allows calibration mode | **still open** | #5 |
| 4 | A new laser lights at once | **fixed** | New lasers start off (`make-projector-config`), and a never-set zone asks |
| 5 | Show zip not synced | **still open** | #7 |
| 6 | Snapshot effects after follow-ups | **still open**, no longer latent | #6 |
| 7 | Unrouted trigger event, no contract test | **fixed** | `routing_contract_test.clj`; `:apply-preset` is gone |
| 8 | Throws are invisible | **fixed** | `with-handler-errors`, `guard-all` |
| 9 | Open and Save don't say why | **fixed** | `:reason` in `write-project!` and `open-project` |
| 10 | `:time` written into dialogs | **fixed** | `not-dialog-fields` in `ui.clj` |
| 11 | Two precedence rules for history keys | **still open** | #12 |
| 12 | Pads carry no input time | **still open** | #9. The mapper's dead `:time` is gone |
| 13 | INFO lines per press | **mostly fixed** | Grid presses log at DEBUG, logback ships at INFO. The keyframe line is left (#12) |
| 14 | A sleeping thread per timer | **fixed** | `events/effects/timers.clj` |
| 15 | Dead and undeclared state | **partly** | `[:triggers]`, `:cue-queue`, `:quantization` and `:logging` are gone. `[:ui :drag :preview :components]` and `:active-cell` are left |
| 16 | Dead handlers and helpers | **fixed** | No unsent handler branch found; `remove-keys` works; the sleep helpers are gone |
| 17 | Handlers that change globals | **partly** | #10 |
| 18 | `start!` doesn't stop first | **still open** | #12 |

### Later reviews, in this area

| Finding | Now |
|---|---|
| alpha 02 F1 (a NaN makes a show unsavable), F2 (no log file), F3 (no crash recovery), F5 (silent start failure) | fixed |
| alpha 02 F7 (Save blocks the event thread) | open, now measured: #1 |
| alpha 03 A4 (machine settings inside shows) | fixed for MIDI, OSC, CDJ and timecode. Link, gamepad and keyboard were never saved anywhere: #3 |
| alpha 03 A1, F8 (format versions) | no longer relevant ("No Users Yet") |
| cljfx C2-1 (keyframe selection saved in the show) | open, waiting for the owner's answer. "No Users Yet" makes the move free of migration |
| cljfx C1-3 and C2-2 (dead `[:ui]` keys), C1-4 (a dialog reopens with its last fields), C2-6 (zone popup state), C2-7 (`:projector-effect-ui-state` outlives New and Open), C2-9 (the state doc names `fx/create-app`) | open, unchanged |
| tech-debt MR1 (split `subs.clj`), QW1 (status paths), the `events.helpers` move | built |

**Plan to refresh:** `plans/2026-12-14-cljfx-review/00-overview.md` still reads "Review" at `4e9fd7bd`, with its owner questions unanswered. The items above are ready to build once they are answered.
