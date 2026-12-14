# Alpha safety gaps: Enter can't allow, a warning at start, dark before close, no relight on wake, a kill latch, a scan-rate warning

**Status:** In progress: P0–P5 built on `alpha-safety-gaps/p0-p5` (da0d6afd…bd08f9f6, [as-built-p0-p5.md](as-built-p0-p5.md)); P6, P7 built on `alpha-safety-gaps/p6-p7` (01eb363f…4132b216, [as-built-p6-p7.md](as-built-p6-p7.md)) (owner: all ★, 2026-12-13)   **Last verified against:** ae55a75c
**Depends on:** dark-means-dark/P3 (this plan's P6 and P7 only)   **Supersedes:** none (it takes the safety half of improvement-review item 1.11)   **Related findings:** alpha-readiness 01 F3, F4; 07 F4, F5, F6, F7, F8, F9; improvement-review 1.11 and decision 10 (05 #13, 06 #8)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `docs/`. **NEW** marks what doesn't exist yet. The frozen part (data shapes, wire order, tables, pins) is [01-contract.md](01-contract.md).

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

**What this plan is:** the safety gaps the alpha review found that no other plan covers. Stop/BLACKOUT (dark-means-dark) and first light (safe-by-default) are planned elsewhere, and this plan doesn't repeat them. Nothing is built. **Next is** the owner's answers to the questions below, then P0 (docs only, needs none of them).

**Tier 2.** It touches the safety stage, or sits next to it (the provider in `backend/multi_engine.clj`, the stop path in `backend/streaming_engine.clj`), and the engine lifecycle (stop, close). Each of P3, P6 and P7 changes something on the output path, so each needs the owner's yes (AGENTS.md § Safety Stage). Each one only adds dark: no phase lets light reach somewhere new or changes a limit's value. Their commits carry `Safety-reviewed: alpha-safety-gaps Qn, owner <date>`.

**Alpha cut (order is merge order):**

| Phase | What the user gets | Size | Before alpha? |
|---|---|---|---|
| P0 | Manual-check rows: an empty frame blanks the DAC, dark before close, sleep/wake, scan-rate overshoot | S, docs | **yes** (the H1 sitting needs them) |
| P1 | Enter (and Space on the first focus) never answers a safety question: Cancel is the default | S | **yes** |
| P2 | A laser-safety notice at every start, Help → Laser safety…, README and QUICKSTART text, no README line that reads like a guarantee | S–M | **yes** |
| P3 | Stopping a stream sends 3 empty frames before the IDN close pair (every driver gets them) | S | **yes** ★ (Q4) |
| P4 | A warning line under a scan rate above 40 000 pts/s | S | **yes** |
| P5 | The engines treat a snapshot as stale by the wall clock too, so a sleeping Mac can't resend a lit frame on wake | S | **yes** |
| P6 | After a sleep (a clock gap of 5 s or more) while streaming, BLACKOUT comes on by itself; the light needs the 1 s hold | S–M | should (needs dark-means-dark P3) |
| P7 | A kill latch: BLACKOUT and Stop streaming darken every engine at once, before the event thread handles them | M | should (needs dark-means-dark P3) |

If P6 or P7 can't land before the alpha, the P2 text already says "Stop streaming and BLACKOUT are software controls: if the app, the computer or the network stops, what the projector shows is up to the projector", which makes them known issues (07 §3).

**dark-means-dark and safe-by-default against HEAD (re-checked 2026-12-13 at `ae55a75c`).** Both were last verified at `426648c2`, 2,014 commits back.
- **Behaviour:** no drift. Both plans' findings still hold at HEAD.
  - `cue-timing/activate-cue` still sets `:playing? true` for the whole transport (`animation/cue_timing.clj:261-274`), and Play still checks nothing (`events/handlers/timing.clj:52-55`).
  - BLACKOUT is still a toggle: its on branch stops the transport (`vibes/engine.clj:356-373`), and its second tap dispatches `:transport/play`.
  - Esc is still a hidden Transport item, disabled when nothing plays (`views/components/title_bar.clj:143-148`). Escape during a learn still passes on (`input/keyboard.clj:48`). ■'s tooltip still says "Stop (blackout)" (`views/toolbar.clj:47`).
  - Add Manual… still adds a laser On (`events/handlers/projector.clj:217`, `:227`). `bring-lasers` still copies the show's laser as it is (`state/rig_file.clj:154-174`). Vibes' `crowd?` still reads only the tag (`vibes/library.clj:63-65`). None of `:vibe/blackout-on`, `dark-status` or `rig/audience?` exists yet.
- **Citations:** drifted in both plans.
  - Most line numbers are off; for example dark-means-dark cites `activate-cue` at `:336-351` and safe-by-default cites Add Manual at `:379`, `:389`.
  - dark-means-dark names some functions that are gone or moved. `grid/start-cue` is now `timeline.playback/start-cue` (`timeline/playback.clj:77-90`). `install-chase` is gone: timecode's take-over is now `handle-show-clock-apply-chase` (`timing.clj:211-224`), which writes the chased intent (`:200`). `grid/stop-chase` is gone too. `activate-cue` now takes `[playback cell run-id opts]`.
  - Each plan's first phase must re-verify its citations before it writes its pin. Both plans already say so: dark-means-dark P1 is the pin, and safe-by-default P1's first step re-verifies. Only their **Last verified against** lines are updated here, to say so.

### Questions for the owner

1. **Which questions does Enter not answer?** Today Enter (and on Windows and Linux the focused button) answers the shared question window. A safety question, such as "Allow light in a larger area?" or "Identify Truss 2?", is one key from Allow. ★ **A: every question that lets light out.** These are the ones `guard/ask` opens (every zone that grows, Undo/Redo/Copy growth, Identify during a show) plus the rig report's "Replace …'s safety zone with the show's?". On these, Cancel is the default and has the first focus, so Allow needs a click, or Tab then Space. Other questions (Rename, Remove, unsaved changes) keep today's behaviour, and improvement-review decision 10 still decides them. *B:* every question in the shared window, so Remove and Forget too: one rule, but Enter no longer confirms a rename. *C:* A, and Allow also stays disabled for its first 0.5 s, which stops a held key's repeat or a foot pedal: S more, and a mouse user waits. Blocks P1.
2. **When does the safety notice show?** ★ **A: at every start, until "I understand" is pressed.** No saved state, so no new file and no format version, and nothing is lost by moving machines. *B:* once per version per machine, kept in the machine-settings plan's `settings.edn`: it shows less often, but it waits on that plan and adds a saved key. *C:* only in README and the release notes. Blocks P2.
3. **The notice's words.** ★ **07 §4's text** (01-contract.md §2.2), with one sentence added for what this alpha can't do: "Stop streaming and BLACKOUT are software controls; if the app, the computer or the network stops, what the projector shows is up to the projector." *Otherwise:* your own text. The same text goes in the window, in README § Laser safety and at the top of every alpha's release notes, and `docs-test` keeps the window and README the same. Blocks P2.
4. **Dark before the close** (safety stage: next to the sanitize call; needs your yes). Today a stream's last message is the close pair, after whatever lit frame went last (`test/laser_show/backend/engine_wire_test.clj:140-149`). Over UDP, a lost close leaves a DAC that holds its last frame drawing a lit picture. ★ **A: 3 empty frames, one frame interval apart (about 50 ms at 60 fps), on every stop, for every driver**, then the close as today (new contract clause C-13). Not after a `{:reopen? true}` error (C-8), not while a send is stuck, and not when nothing was ever sent. *B:* 1 empty frame: less time, but one lost packet undoes it. *C:* in the IDN driver only: add-on DACs get nothing. Blocks P3.
5. **The scan-rate warning's threshold.** ★ **40 000 pts/s**, the higher rate H1 Z1 tests. Above it, the inspector says "Above 40 000 pts/s most scanners overshoot: check yours are rated for it. The safety zone assumes the mirrors follow." This is only a warning: the 1 000–100 000 range (`idn/stream.clj:319-327`) stays as it is. *B:* 30 000: warns most cheap projectors' users at their real rating. *C:* no warning, and the notice alone. Blocks P4.
6. **The stale check also reads the wall clock** (next to the safety stage; needs your yes). On macOS, `System/nanoTime` stops during sleep (*unverified*: P0's sleep row checks it), so after a wake the last pre-sleep snapshot looks fresh and is sent again until 250 ms of awake time pass. ★ **Yes:** a snapshot is stale when its nano age **or** its wall-clock age is over `STALE_MS` (250 ms, unchanged). A wall clock stepped forward by more than 250 ms darkens one tick. Blocks P5.
7. **What a wake does** (needs your yes). ★ **A: while streaming, a show-clock gap of 5 s or more turns BLACKOUT on.** The clock publishes nothing more until BLACKOUT is in state, so the engines stay dark, and the notice says "The computer was asleep for 3 min 12 s: BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back." Nothing happens with Stream off. *B:* stop streaming instead: closes every DAC, and Stream opens them again. *C:* 2 s: also trips on a long GC or App Nap pause mid-show. Blocks P6.
8. **A kill latch the engines read without the event thread** (07 F8; safety stage; needs your yes). Today a hung event handler leaves the lasers lit: nothing in software can stop them. ★ **A: one latch.** It is set on the calling thread (FX, MIDI, OSC or gamepad), before the event is queued, by a BLACKOUT press (toolbar, Esc, menu, pad, a bound key or note) or Stop streaming. Each engine sends `[]` while it is set. It is released only by the event that brings the light back (the 1 s hold), or by Stream starting, and never by one queued before a later press. *B:* an event-thread watchdog instead: it darkens when an event runs over 1 s. That catches a hang without a press, but it trips on a slow Open. *C:* both: about S more. Blocks P7.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

### 1.1 The shared question window (item a)
- `confirm-content` draws Cancel (`:cancel-button true`) and then OK, with `:default-button true` on OK whatever the question (`views/dialogs/confirm.clj:73-84`). It reads `:safety-review` only to scope the answer to its question (`:38-40`, `:12-14`).
- Safety questions come from `guard/ask` (`events/safety_guard.clj:46-54`, whose default title is "Allow light in a larger area?" and whose default label is "Allow"). `guard/ask-review` calls it (`:287-305`) for zone edits, Undo and Redo (`events/handlers/history.clj:109`), Set up rig and Use show setup (`events/handlers/rig.clj:124`), and the zone and Copy edits (`events/handlers/projector.clj:479`, `:542`). Identify during a show calls `guard/ask` directly (`projector.clj:446-456`).
- The rig report's "Replace …'s … with the show's?" is a plain confirm (`rig.clj:200-213`): "This changes where n can draw". Its answer then goes through `ask-if-it-grows`.
- Enter today: on macOS the default button (Allow); on Windows and Linux, the focused Cancel. `laser-show.ui-test.dialogs-test/question-dialogs-keep-enter-and-escape-test` pins "Enter confirms" for a plain confirm, with the Windows/Linux skip (`test/laser_show/ui_test/dialogs_test.clj:264-284`; 06 #8).
- A real path to a stray Enter: a field commit opens the question. `safety-editor-test/growing-while-streaming-asks-test` types 0.95, presses Enter, and the question opens (`test/laser_show/ui_test/safety_editor_test.clj:226-236`). A second Enter, a key repeat, or a foot pedal bound to HIT (05 #13; a modal dialog has no key filter, `views/dialogs/common.clj:123-145`) answers Allow on macOS.

### 1.2 No hazard text (item b)
- There is no disclaimer, warning or first-run window anywhere in `src/`, `README.md`, `QUICKSTART.md` or `docs/` (07 F4, confirmed by grep at HEAD). Help has Documentation and About (`views/components/title_bar.clj:170-215`). About says only "Free software under the GNU General Public License v3." (`views/dialogs/about.clj:33-37`).
- Two README lines read like guarantees:
  - `README.md:98`: "Every frame is clipped to it, whatever driver it goes out through, and a failure goes dark."
  - `README.md:215`: "**BLACKOUT** is the one sure way to dark."
- `app/start!` mounts the app and dispatches its start events (`app.clj:174-234`). `start-test!` (`:300-330`) dispatches none of them, so a TestFX run never meets a start-up window. Dialogs are a registry in stacking order (`views/root.clj:163-181`), each with `[:ui :dialogs <id> :open?]` defaults (`state/domains.clj:141-176`).
- The `license-exception/notices` branch (`362d1c37`) edits README and adds the third-party notices. It leaves lines 98 and 215 as they are, so P2 only meets it in a merge.

### 1.3 The close comes after a lit frame (item c)
- `stop-all!` clears each `running?`, revokes each run, joins each thread within `STOP_JOIN_MS` (1000 ms), then `close!` closes each session (`backend/streaming_engine.clj:479-505`). The loop simply ends when `running?` goes false (`:304`, `:363-365`), and nothing is sent after the last frame.
- IDN's `close!` sends the channel close and the Hello close, then closes the socket (`idn/driver.clj:131-152`). `engine-wire-test/stop-sends-close-pair-then-silence-test` pins "the last two messages are the close pair" (`test/laser_show/backend/engine_wire_test.clj:140-149`).
- Every stop goes through `stop-all!`: the runtime's stops (`backend/output_runtime.clj:92`, `:130`), quit's `drain!` (`:351-378`, from `app.clj:236-241`) and the JVM shutdown hook (`:380-384`). A kill -9 sends nothing at all.
- C-2 says `[]` means "dark now" (`docs/OUTPUT_DRIVERS.md:140`). C-3 says sends come only from the streaming thread (`:141`), and C-8 says a reopened session gets only its close (`:146`).

### 1.4 Scan rate (item g)
- 1 000 to 100 000 pts/s, default 25 000 (`idn/stream.clj:315-327`). The inspector's row is a commit field plus "pts/s", and a "runs at" note appears only when the driver lowers the rate (`views/tabs/projectors.clj:133-145`, `:186-209`). Nothing warns about a high rate.

### 1.5 Sleep and wake (item e)
- The show clock ticks at 60 Hz on its own thread (`services/show_clock.clj:252-264`) and stamps each snapshot with `:at-ns` (`System/nanoTime`) and `:engine-inputs :wall-ms` (`:223-237`; `backend/multi_engine.clj:30-51`).
- The provider darkens a snapshot older than `STALE_MS` 250 ms by nano time only (`multi_engine.clj:174-192`; `animation/show_time.clj:580-583`, `:623-626`).
- Nothing looks at the wall clock or a gap. On wake the clock ticks again and the engines draw the live show at once (07 F9).

### 1.6 Every stop goes through the event thread (item d)
- BLACKOUT is `:vibe/press :role :blackout`. It reaches `toggle-blackout` (`vibes/engine.clj:356-373`) from the pad (`events/handlers/vibes.clj:42-49`) or from a bound input. A bound input arrives as `:trigger/input`, which `triggers/handle-input` resolves against the trigger map and then dispatches inline (`events/handlers/triggers.clj:124`, `:181-186`).
- Stop streaming is `:idn/stop-multi-streaming` (`events/handlers/connection.clj:12-15`).
- All of these are queued on the one event thread: view event maps through cljfx's async handler, which `app/create-app` builds with `fx/create-app` (`app.clj:80-93`; cljfx 1.10.6 `cljfx/api.clj:596-614`), and everything else through `events/dispatch!` (`events/core.clj:854-864`).
- The engines read only the show clock's snapshot (`multi_engine.clj:127-144`, `:174-192`), and the clock reads state directly each tick (`show_clock.clj:194`). So a stuck handler leaves the clock publishing the lit show.

### 1.7 H1 has no rows for these (item f)
- `plans/2026-11-25-manual-checks.md:31-59` (H1 steps 1–4). It has "quit and kill go dark within 1 s", but no row for an empty frame blanking, Stream → Stop, a pulled cable, sleep/wake, or a rate above 40 k.

## 2. Root cause

1. The shared question window has one button rule for every question, and a safety question is marked only for scoping its answer, not for how it is answered.
2. Nothing tells the user what the software can't do. The README's words describe the commanded signal as if it were the beam.
3. The stop path treats "stop sending" as dark, so it relies on the DAC's own timeout and on one UDP close pair arriving.
4. Staleness is measured on a clock that can stop while the machine sleeps, and no code asks "how long were we gone?".
5. The only way to dark is an event, and the engines see an event only once the event thread has handled it and the clock has republished.
6. Scan rate is a free number with no word on what the hardware can follow.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `guard/ask` (`events/safety_guard.clj:46-54`) | sets **NEW** `:safety? true` on the question it opens; every safety question already goes through it |
| `confirm-content` (`views/dialogs/confirm.clj:36-84`) | its buttons come from **NEW** pure `buttons [data]`, so the rule is testable as data (as `toolbar/link-button` is, `test/laser_show/views/toolbar_test.clj:12-30`) |
| `common/dialog-stage` (`views/dialogs/common.clj:123-145`), `about.clj` (`views/dialogs/about.clj:8-60`) | the notice window is a dialog like About |
| `:help/about` → `handle-help-about` (`events/handlers/menu.clj:403-406`, `:483`) | `:help/laser-safety` **NEW** is the same shape |
| `dialog-registry` (`views/root.clj:163-181`) | `:hazard` goes last, so it stacks on top |
| `laser-show.docs-test` (`test/laser_show/docs_test.clj:41`, it already reads README and QUICKSTART) | **NEW** test: README § Laser safety holds the window's text word for word |
| `streaming-loop`'s exit and `send-frame!` (`streaming_engine.clj:225-231`, `:279-365`) | the dark tail is sent from the streaming thread (C-3) through the same `send-frame!` |
| `recording-driver` clauses (`test/laser_show/output/recording_driver.clj:11-15`, `:137-143`) | **NEW** clause `:c-13`, so the walk checks it under every fault |
| `output-runtime-walk-test` (`test/laser_show/backend/output_runtime_walk_test.clj:492-505`) | its `check-contract` already reports every `rd/violations`: C-13 rides along |
| `show-time/stale?` (`animation/show_time.clj:623-626`) | gains the wall-clock age |
| `run-clock` (`services/show_clock.clj:252-264`) | measures the gap between iterations |
| dark-means-dark P3's `:vibe/blackout-on` (its §4.2, §6) | wake and the latch press BLACKOUT on through it |
| `h/show-notice` (`events/helpers.clj:64`) | the wake notice |
| `bindings/lookup-key`, `bindings/pressed?` (`triggers/bindings.clj:10`, `:31`) and the trigger map | the latch decides whether an input press is bound to BLACKOUT, on the input's thread, from raw state |

NEW pieces, each justified:
- `laser-show.views.dialogs.hazard`: one window, with its text as a public var that docs-test reads.
- `laser-show.backend.dark-latch`: one AtomicBoolean and a generation counter, readable from every thread. `backend/` is not on kondo's device-io list (`.clj-kondo/config.edn:167`), so `events/core` may require it.
- `events/latching`: the one place both dispatch paths meet.
- `show-time/woke?`: the pure gap rule.

## 4. Changes per namespace

### P0 · Manual-check rows (docs)
- `plans/2026-11-25-manual-checks.md` (existing, `:31-59`): **NEW** H1 step 5, "Dark on every stop", plus a line under step 3 Z1. The words are in §7.5 below, and the checklist row's "Needs" doesn't change.

### P1 · Enter never answers a safety question
- `laser-show.events.safety-guard` (`safety_guard.clj:46-54`): `ask` writes `:safety? true` into `[:ui :dialogs :confirm]`. That is tightening only, and no limit changes.
- `laser-show.events.handlers.rig` (`rig.clj:208-213`): the Replace question writes `:safety? true`.
- `laser-show.views.dialogs.confirm` (`confirm.clj:73-84`): **NEW** public `buttons [{:keys [safety? danger? confirm-label]}]` returns the two button descs, with Cancel `:default-button` when `safety?` (01-contract.md §1). Cancel gets the first focus: it is already first in the box, and P1 makes sure the combo-box, when there is one, comes after the buttons in focus order on safety questions. The ns docstring says so.

### P2 · The laser-safety notice
- `laser-show.views.dialogs.hazard` (**NEW**): `notice`, a vector of paragraph strings (01-contract.md §2.2), and `hazard-dialog`, an application-modal `common/dialog-stage` with `#hazard-dialog`, `#hazard-text`, `#hazard-quit` (`:file/exit`, cancel button) and `#hazard-ok` ("I understand", closes it; not the default button, so Enter doesn't skip the notice). The window's close box is Quit.
- `laser-show.views.root` (`root.clj:180-181`): `[:hazard #'hazard/hazard-dialog]` after `:about`.
- `laser-show.state.domains` (`domains.clj:176`): `:hazard {:open? false}`.
- `laser-show.events.handlers.menu` (`menu.clj:403-406`, `:483`): **NEW** `:help/laser-safety`, which opens it.
- `laser-show.views.components.title-bar` (`title_bar.clj:182-185`): **NEW** Help → "Laser safety…" above About.
- `laser-show.app` (`app.clj:203-210`): `start!` dispatches `{:event/type :help/laser-safety}` right after the app is created, before the rig notices. `start-test!` doesn't.
- `README.md`: **NEW** § "Laser safety" right after the intro, holding `hazard/notice` word for word, and the table of contents gets it. Line 98 becomes "The app clips every frame it sends to it, whatever driver it goes out through, and sends dark when a stage fails. It can't see where the beam really goes: it doesn't replace a hardware interlock, an emergency stop, scan-fail protection or a qualified operator." Line 215 becomes "**BLACKOUT** is the app's quickest way to dark. It's a software control: keep the projector's own emergency stop in reach." If dark-means-dark P4 lands first, its BLACKOUT wording is kept, and only "one sure way" goes.
- `QUICKSTART.md:45`: one sentence before step 3, "Read [Laser safety](README.md#laser-safety) before you connect a laser."
- Release notes and installer: every alpha's notes start with README § Laser safety. release-build P5 copies it into its install doc and the notes (its known issues, `plans/2026-12-13-release-build/00-plan.md:236-245`). Its "up to 100 kpps, with no warning" line becomes "a warning above 40 000 pts/s" once P4 lands. release-build `:142` expects `LICENSE-EXCEPTIONS.md` to carry the hazard text in the installer, but at `362d1c37` it doesn't. The text lives in one place, `hazard/notice`, mirrored in README (Q3), and release-build points its installer page at it. This plan ships no release.

### P3 · Dark before the close (needs Q4 yes)
- `laser-show.backend.streaming-engine` (`streaming_engine.clj:279-365`): **NEW** `DARK_FRAMES` (3). When the loop ends because `running?` went false, and not for a reopen, the streaming thread sends `[]` `DARK_FRAMES` times, one frame interval apart, through `send-frame!` with source `:stop`. A device-paced driver's `:ready?` is asked for each, with at most one interval's wait, and a send it doesn't get is skipped. The tail ends early on a throw, or when the session was never sent to. The waits don't read `running?` (it is false by then): they are bounded by `DARK_FRAMES` intervals, about 50 ms at 60 fps. `stop-all!` is unchanged: it still joins within `STOP_JOIN_MS` and closes after, so a stuck send still gets its close under it (C-4). Type-hinted file: no new interop.
- `docs/OUTPUT_DRIVERS.md` (`:139-150`): **NEW** C-13 (01-contract.md §3.2), and §1 "each frame / stop" (`:93`) names the tail.
- `test/laser_show/output/recording_driver.clj` (`:11-15`): `:c-13` in `clauses`, checked at each `:close` (01-contract.md §3.3).
- Coordination: `plans/2026-12-04-tech-debt/06-streaming-loop.md` (Proposed, all ★ answered) turns this loop into pure decisions. If it lands first, the tail is its `:stop` row's action (its §7.2, `:213`). If P3 lands first, 06's golden records the tail.

### P4 · Scan-rate warning
- `laser-show.views.tabs.projectors` (`projectors.clj:186-209`): **NEW** `#projector-scan-rate-warning` label (`label-warning`) while `runs-at` is over **NEW** `scan-rate/warn-above` (40 000, Q5), with the text in Q5.
- `laser-show.output.scan-rate` (existing, pure): **NEW** `warn-above` and `too-fast? [rate]`, the one reader. safe-by-default P4's rig check can list it later (§9).

### P5 · Stale by the wall clock (needs Q6 yes)
- `laser-show.animation.show-time` (`show_time.clj:623-626`): `stale? [snapshot now-ns now-wall-ms]`. True when either age is over `STALE_MS`. A negative wall age (a clock stepped back) counts as fresh. The docstring says so.
- `laser-show.backend.multi-engine` (`multi_engine.clj:179-183`): the provider passes `(System/currentTimeMillis)`, and `stalled` (`:84-87`) reports the larger age. `projector-frame` is untouched.
- `stale?`'s only caller is that provider (`multi_engine.clj:182`).

### P6 · Wake turns BLACKOUT on (needs Q7 yes, dark-means-dark P3)
- `laser-show.animation.show-time`: **NEW** `WAKE_GAP_MS` (5000) and pure `woke? [prev now]`, where each is `{:nano-ns :wall-ms}`. It is true when either delta is `WAKE_GAP_MS` or more.
- `laser-show.services.show-clock` (`run-clock`, `:252-264`): it keeps the last iteration's `{:nano-ns :wall-ms}`. On `woke?` while `[:backend :streaming :running?]`, it dispatches `{:event/type :vibe/blackout-on :reason :wake :gap-ms n}` and skips `tick!` until raw state has `[:vibe-runtime :blackout?]` true or streaming off. The engines see an old snapshot and stay dark (P5). There is no time bound: while it waits, dark is the safe side, and it logs once a second.
- dark-means-dark's `engine/blackout-on` (P3 NEW): with `:reason :wake` it also sets the notice through `h/show-notice`, `:warning`, with the text in Q7.

### P7 · The kill latch (needs Q8 yes, dark-means-dark P3)
- `laser-show.backend.dark-latch` (**NEW**): `engage!` (sets it and bumps the generation), `generation`, `release! [gen]` (only while the generation is still `gen`), `engaged?`, and pure `engages? [state event]` and `stamps? [event]` (01-contract.md §5). It holds an AtomicBoolean and an AtomicLong.
- `laser-show.events.core` (`core.clj:839-864`): **NEW** `latching [handler]`. When `engages?` (read from `state/get-raw-state`) it calls `engage!`; when `stamps?` it assocs `::dark-latch/gen (generation)`. Then it calls `handler`. **NEW** effect `:output/release-dark-latch {:gen g}` calls `release!`.
- `laser-show.app` (`app.clj:80-93`): `create-app` builds what `fx/create-app` builds (cljfx `api.clj:596-614`: the wrapped handler, `create-renderer` with `wrap-context-desc` and `wrap-map-desc`, `mount-renderer`), but with `:fx.opt/map-event-handler (events/latching handler)`. `set-dispatch-fn!` gets the same wrapped handler (`app.clj:205`, `:324`), so view event maps and `events/dispatch!` both pass through it. This is a refactor in place (§9). `start!` and `start-test!` release the latch.
- `laser-show.backend.multi-engine` (`multi_engine.clj:174-192`): the provider returns `(with-meta [] …)` while `engaged?`, before it reads the snapshot.
- `laser-show.events.handlers.vibes` (the `:vibe/release` route, `vibes.clj:162`): when BLACKOUT goes from on to off, the result also carries `:output/release-dark-latch {:gen (::dark-latch/gen event)}`. `laser-show.events.handlers.connection` (`connection.clj:7-10`): Stream start carries it too.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:ui :dialogs :confirm :safety?]` **NEW** | UI state | `guard/ask`, the Replace question (P1); cleared with the dialog (`{:open? false}`) | no |
| `[:ui :dialogs :hazard :open?]` **NEW** | UI state, session | `:help/laser-safety` (P2); `:ui/close-dialog` | no; read by `hazard-dialog` through `subs/dialog-data` |
| `streaming-engine/DARK_FRAMES` **NEW** | a constant | — | — |
| `scan-rate/warn-above` **NEW** | a constant | — | — |
| `show-time/WAKE_GAP_MS` **NEW**; the last iteration's clocks | constant; locals of `run-clock` (show-clock thread) | the show-clock thread | — |
| the dark latch and its generation **NEW** | a runtime atom (AtomicBoolean, AtomicLong) in `backend.dark-latch`; never app state | `engage!` on the dispatching thread; `release!` from the `:output/release-dark-latch` effect on the event thread; `start!` and `start-test!` | no |

No saved key changes, and no file format changes.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:ui/confirm`, `:ui/close-dialog` | yes (`events/handlers/ui.clj:77`, `:39`) | `confirm.clj:78`, `:84` (unchanged; only the default button moves) | yes |
| `:help/laser-safety` | **NEW** (P2) | Help menu (title_bar), `app/start!` | yes |
| `:file/exit` | yes (`menu.clj`) | `#hazard-quit`, the notice's close box | yes; asks about unsaved changes as today |
| `:vibe/blackout-on` with `:reason :wake :gap-ms` | dark-means-dark P3 NEW; `:reason` NEW here (P6) | `show_clock/run-clock` (P6) | yes |
| `:vibe/release` `{:role :blackout}` | yes (`vibes.clj:162`) | pads, toolbar, bound inputs | yes; adds the release effect (P7) |
| `:idn/start-multi-streaming` | yes (`connection.clj:7-10`) | toolbar Stream | yes; adds the release effect (P7) |
| `:output/release-dark-latch` | **NEW** effect (P7), registered in `events/core.clj` `effects` | the two handlers above | an effect: one `release!` |

## 7. Data examples and invariants

The full tables are in 01-contract.md. Here are the rules the tests come from.

### 7.1 Buttons (P1)
| Question data | Default (Enter) | Cancel (Esc) | First focus |
|---|---|---|---|
| `{:title "Rename A1?"}` | OK | Cancel | Cancel (today) |
| `{:safety? true :confirm-label "Allow"}` | **Cancel** | Cancel | Cancel |
| `{:danger? true :confirm-label "Remove"}` | Remove (Q1 A) | Cancel | Cancel |

Invariant: on a `:safety?` question no key alone (Enter, Space, Esc, a repeat) dispatches `:ui/confirm`.

### 7.2 Dark tail (P3)
| How the loop ends | What follows the last frame |
|---|---|
| `running?` false (Stream → Stop, a laser turned off, quit, the shutdown hook) | `[]` × 3, an interval apart, then `:close!` |
| a `{:reopen? true}` error | `:close!` only (C-8) |
| a send stuck past `STOP_JOIN_MS` | `:close!` under it (C-4), no tail |
| an `:open` that returns after Stop | `:close!` at once, nothing sent |
| a tail send throws | the rest of the tail is skipped; `:close!` |

Invariant (C-13): a session that sent a frame and was closed by a stop got `[]` as its last sends, unless a send was stuck or one threw.

### 7.3 Stale and wake (P5, P6)
| Snapshot age (nano, wall) | `stale?` |
|---|---|
| 16 ms, 16 ms | false |
| 16 ms, 180 000 ms (a Mac after 3 min asleep) | **true** |
| 300 ms, 300 ms (a stalled clock) | true (today) |
| 16 ms, −2 000 ms (wall clock stepped back) | false |

| Last → this iteration (Δnano, Δwall), streaming? | `woke?` | The clock |
|---|---|---|
| 16 ms, 16 ms, yes | false | ticks |
| 16 ms, 192 000 ms, yes | true | dispatches BLACKOUT on, skips ticks until it's in state |
| 6 000 ms, 6 000 ms, yes (Windows or Linux after a sleep, or a long hang) | true | the same |
| 16 ms, 192 000 ms, no | true | ticks; nothing dispatched |

### 7.4 Latch (P7)
| Event as dispatched | `engages?` | `stamps?` |
|---|---|---|
| `{:event/type :vibe/blackout-on}` | true | false |
| `{:event/type :vibe/press :role :blackout}` | true | false |
| `{:event/type :vibe/pointer :role :blackout :fx/event <MOUSE_PRESSED>}` | true | false |
| `{:event/type :vibe/pointer :role :blackout :fx/event <MOUSE_RELEASED>}` | false | true |
| `{:event/type :vibe/release :role :blackout}` | false | true |
| `{:event/type :trigger/input :input-event <a press bound to {:type :vibe :role :blackout}>}` | true | false |
| `{:event/type :trigger/input :input-event <its release>}` | false | true |
| `{:event/type :idn/stop-multi-streaming}` | true | false |
| `{:event/type :idn/start-multi-streaming}` | false | true |
| `{:event/type :transport/stop}` (■, a pause) | false | false |

Invariants:
1. While the latch is engaged, every provider returns `[]`, with or without the event thread.
2. A release with generation g releases only if nothing engaged after g was stamped. So a press made after the releasing event was queued is never undone.
3. Only the 1 s hold's release (BLACKOUT off) and Stream's start release it.

### 7.5 P0's manual-check text (H1 step 5, and a line under step 3 Z1)

> 5. **Dark on every stop** (`plans/2026-12-13-alpha-safety-gaps/00-plan.md` §7.5). At low power with a beam stop, with a bright still frame lit:
>    - **An empty frame blanks:** press BLACKOUT. The beam is dark within one frame, and the DAC doesn't keep redrawing the last picture. If it does, stop and report: the safer dark is 2 blanked samples (a sanitizer change, the owner's yes).
>    - **Dark before close:** Stream → Stop. Dark at once, with no flash. After alpha-safety-gaps P3, a capture (Wireshark, UDP 7255) shows 3 empty frames and then the close pair.
>    - **Quit, kill, cable:** quit the app; separately kill -9 the JVM; separately pull the DAC's network cable. Note the time to dark for each: the last two are the DAC's own timeout. Record it with the DAC's model and firmware.
>    - **Sleep and wake:** stream a lit cue, then sleep the computer (close the lid) for a minute and wake it. Note what the DAC showed while asleep. The light doesn't come back on wake: after P5 no old frame flashes, and after P6 BLACKOUT is on and the notice names the gap. Do it on macOS and on Windows. This also says whether `System/nanoTime` stopped during sleep (P5's premise).
>
> Under step 3 Z1: **Overshoot:** at 25, 40 and 60 kpps, a square at the limit and a line that jumps across a blocked area. Note any light past a limit edge at each rate. It decides whether limit edges need a dwell like blocked areas (the owner), and whether P4's 40 000 is the right threshold.

## 8. Tests (named test vars + fixtures)

**P1**
- **NEW** `laser-show.views.dialogs.confirm-test/safety-questions-default-to-cancel-test` (pure, §7.1's three rows; `test/laser_show/views/dialogs/`).
- **NEW** `laser-show.events.safety-guard-test/ask-marks-a-safety-question-test`.
- **NEW** `^:os-specific laser-show.ui-test.safety-editor-test/enter-on-the-larger-area-question-cancels-test`: the `growing-while-streaming-asks-test` setup (`safety_editor_test.clj:226-236`, its `with-projector!` fixture), a second Enter, and `ui/wait-for!` that the zone stays at 0.8 and the window closes.
- Unchanged and green: `dialogs-test/question-dialogs-keep-enter-and-escape-test` (a plain confirm), and every `#confirm-ok` click test (`safety_editor_test.clj:144`, `:154`, `:235`; `rig_report_test`, `setup_dialogs_test`).

**P2**
- **NEW** `laser-show.events.menu-handlers-test/laser-safety-opens-the-notice-test`.
- **NEW** `laser-show.ui-test.dialogs-test/laser-safety-notice-test`: dispatch `:help/laser-safety`, `ui/wait-for!` the window, check that Enter doesn't close it, click `#hazard-ok`, and check it's gone. Its existing fixtures.
- `dialogs-test/each-dialog-opens-with-its-expected-title-test` (`dialogs_test.clj:152`) gains `:hazard`.
- **NEW** `laser-show.docs-test/readme-carries-the-laser-safety-notice-test`: README § Laser safety's paragraphs are `hazard/notice`, and README has neither "one sure way to dark" nor "a failure goes dark".

**P3** (Tier 2: the pin comes first)
- The pin: `engine-wire-test/stop-sends-close-pair-then-silence-test` passes on P3's base. It changes in P3's commit and is renamed `stop-sends-three-dark-frames-then-the-close-pair-test`: the last 5 messages are 3 frame messages with 0 samples, then the close pair, then quiet.
- **NEW** `laser-show.backend.streaming-engine-test/reopen-gets-no-dark-tail-test`, `stuck-send-gets-its-close-without-a-tail-test` and `never-sent-gets-no-tail-test` (the recording driver, its `:block-send-ms` and `:fail-send?`).
- `laser-show.output.recording-driver` `:c-13`: every test that uses the recording driver now checks it. `output-runtime-walk-test/…` adds no step: Stop, disable and drain are its steps already, and `check-contract` reports C-13. The integrator runs `OUTPUT_WALK_SEEDS=200` (AGENTS.md § Testing, output lifecycle).

**P4**
- **NEW** `laser-show.output.scan-rate-test/too-fast-test` (**NEW** ns, `test/laser_show/output/scan_rate_test.clj`) (39 999 false, 40 000 false, 40 001 true, `##NaN` false).
- **NEW** `laser-show.ui-test.projectors-layout-test/scan-rate-warning-shows-above-40k-test`.

**P5**
- **NEW** `laser-show.animation.show-time-test/stale-by-either-clock-test` (§7.3's first table).
- **NEW** `laser-show.backend.multi-engine-test/provider-goes-dark-on-a-wall-clock-gap-test`: a published snapshot whose `:engine-inputs :wall-ms` is 10 s old gives `nil` and a "Show clock stalled" report.
- Must pass unchanged: `multi-engine-test/blackout-hides-the-test-pattern-test` and the other safety pins.

**P6**
- **NEW** `show-time-test/woke-test` (§7.3's second table).
- **NEW** `laser-show.services.show-clock-test/a-gap-while-streaming-turns-blackout-on-test`. It calls the run step with injected clocks, so the gap needs no real sleep: P6's first step extracts the per-iteration decision as **NEW** `show-clock/iteration [prev now state]` → `{:tick? :dispatch}` (pure).
- **NEW** `laser-show.vibes.engine-test/blackout-on-for-a-wake-says-why-test`.

**P7**
- **NEW** `laser-show.backend.dark-latch-test/engages-test` and `stamps-test` (§7.4's table; MouseEvents built as `laser-show.events.handlers.vibes-test` builds them, `test/laser_show/events/handlers/vibes_test.clj:253`) and `a-late-release-never-undoes-a-press-test` (invariant 2).
- **NEW** `multi-engine-test/latched-provider-sends-dark-test`.
- **NEW** `laser-show.ui-test.toolbar-test/blackout-darkens-the-engines-while-the-event-thread-is-busy-test`. It blocks the event thread with a `:dev/deliver` effect waiting on a promise (`events/core.clj:769`), presses the toolbar BLACKOUT, and checks that a recording engine's sends turn `[]` within 2 intervals, all before the promise is delivered.
- `renderer-wiring-test` (`test/laser_show/renderer_wiring_test.clj`) stays green: P7's `create-app` must mount the same renderer.

The phase's focused namespaces run on every commit; the full suites run once on the merged tree (AGENTS.md).

## 9. Out of scope / alternatives considered

- **Out of scope here, planned elsewhere:** Stop and BLACKOUT semantics, BLACKOUT on every tab, Esc (dark-means-dark P1–P4); new lasers Off, first light asks, Undo asks, Check rig (safe-by-default P1–P5); the H1 sitting itself (hardware); Local Network permission (01 F5); release notes, the install doc and the installer's licence page (release-build P5).
- **The other half of improvement-review 1.11** (non-safety questions acting the same on every OS, decision 10) stays there.
- **Later:** a per-projector output cap (07 F3's 10 % idea, a safety-stage change); scan-fail or static-beam detection (needs hardware feedback no DAC gives the app today); dwell on limit edges (decided by P0's overshoot row); a `:scan-rate-high` row in safe-by-default P4's Check rig (P4's `scan-rate/too-fast?` is the reader it would call).
- **Alternatives:**
  - *A dark tail in each driver* (Q4 C): add-ons would each have to remember it. The engine knows when a stop happens, and the drivers don't.
  - *Dark frames from the close thread:* breaks C-3 ("sends only from the streaming thread").
  - *Latch set in each view's native listener:* misses MIDI, OSC and the menu accelerator, and views would need to call a backend function. One wrapper on the dispatch path covers all of them.
  - *Latch read in `projector-frame`:* it would stop being a pure function of its snapshot (offline render calls it too). The provider is the engine-only seam.
  - *Wake detection in each engine:* each engine would decide on its own and dispatch n times. The clock is one thread and already owns time.
  - *Remember the notice per machine* (Q2 B): needs machine-settings' `settings.edn` and its format version.
- **Replace or refactor (rule 12):** refactor in place everywhere. The one near-replacement is P7's `app/create-app`: it expands `fx/create-app`'s 15 lines (cljfx 1.10.6), its callers are `start!` (`app.clj:203`) and `start-test!` (`:322`), and `renderer-wiring-test` pins the result.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| docs | `alpha-safety-gaps/p0` | `plans/2026-11-25-manual-checks.md` | `-n laser-show.docs-test` | — |
| questions | `alpha-safety-gaps/p1` | `confirm.clj`, `safety_guard.clj` (`ask`), `rig.clj:208` | P1's list | — |
| notice | `alpha-safety-gaps/p2` | `hazard.clj`, `root.clj`, `menu.clj`, `title_bar.clj`, `app.clj` (one dispatch), README, QUICKSTART | P2's list | p1 (both touch the dialog tests); after `license-exception` if that merges first (README) |
| engine | `alpha-safety-gaps/p3`, then `/p5` | `streaming_engine.clj`, `OUTPUT_DRIVERS.md`, `recording_driver.clj`; `show_time.clj` `stale?`, the provider's stale check | P3's and P5's lists | — |
| scan rate | `alpha-safety-gaps/p4` | `scan_rate.clj`, `projectors.clj` scan row | P4's list | — |
| wake + latch (one agent) | `/p6`, then `/p7` | `show_clock.clj`, `show_time.clj` `woke?`, `dark_latch.clj`, `events/core.clj`, `app.clj` `create-app`, the provider's latch check | P6's and P7's lists | dark-means-dark P3; p5 |

P3 and P5 share the engine path and P6 and P7 share `multi_engine.clj`'s provider, so each pair is one agent. The 200-seed walk and the `^:timing` tests wait for the integrator.
