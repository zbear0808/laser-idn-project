# Verify B · the High findings of 02 and 05, and four old decisions

**Code read:** `src/` as of `853fac6b` (the later commits here change only `plans/`). Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `README.md`.
**Ran:** one headless `:probe` run on an isolated `start-test!` app. Inside it, after `stop!`, `laser-show.state.persistent-test` alone, with the zip's pretty printer swapped for `pr-str`. The script was in the temp folder and isn't kept. Nothing was timed.

| Item | Verdict | Severity given | Mine |
|---|---|---|---|
| 1. Save holds up presses | **Confirmed**, with a narrower "every press". The one-line fix is safe. The times are unverified | High | **Med** |
| 2. OSC fader learned as a cue's key | **Confirmed**, for toggle and retrigger cues only | High | **Med** |
| 3. Decisions 5, 7, 11, 20 | None built. **7 has a recorded yes** for its main part. 5, 11 and 20 have no recorded answer | – | – |

## 1. Save runs on the event thread

**Confirmed.** I blocked `write-project!` in the running app and sent input meanwhile.

**Which thread.** `:project/save` calls `write-project!` inline (`events/core.clj:204-212`). The app's agent runs on the one-thread `event-executor` (`app.clj:99-100`, `events/core.clj:920-935`). The probe saw it on `laser-show-events`. The handler's own check that the show would open again (`events/handlers/menu.clj:264-280`) runs there first. *Ran*

**What waits, and what doesn't:**

| Input during the write | Result | |
|---|---|---|
| HIT, a cue's learned OSC key, tap tempo, a typed BPM | Waited: playback and BPM unchanged during the write, the queue drained after it | *Ran* |
| Every other dispatched event: grid clicks, notes, releases, Stop, the release that clears E-STOP | Waits: the same queue | *Read* |
| A MIDI CC, so faders and knobs | Doesn't wait: written to the input store on the caller's thread (`input/mapper.clj:29-36`) | *Ran* |
| An unmapped OSC value | Its level doesn't wait; its press does (`input/mapper.clj:43-53`) | *Read* |
| BLACKOUT | The dark latch engaged at once; app state caught up after | *Ran* |
| E-STOP on, Stop streaming | The same latch path (`events/latching.clj:20-37`, `:45-57`) | *Read* |
| The show clock and the JavaFX thread | Kept running. Lasers keep drawing the old look; the screen shows no result yet | *Ran* |

So "every press" in the finding's title means every *queued* press. The 02 report already excludes E-STOP and BLACKOUT, but doesn't say that faders are unaffected.

A late press isn't always mistimed. Keys, MIDI and OSC carry their input time, so only on-screen pads can have a hold misread. The light is late either way.

**The recovery copy** (02 #2) has its own low-priority thread (`state/recovery_store.clj:50-85`), so it doesn't hold up presses. *Read*

### Does the one-line fix read back equal?

**Yes.** *Ran*
- `pr-str` text, read with the app's strict reader and compared as `write-project!` compares, equalled the original for the default show, all eight example shows and the open-sweep fixture (every kind of saved number).
- It also held for awkward values: NaN, the infinities, ratios, big decimals, quotes and emoji, characters, nested keys, dates and UUIDs, with namespace maps on and off.
- `write-project!` with compact text returned `{:saved? true}`, and `open-project` gave back an equal document.
- `persistent-test` with compact text: 55 tests, 413 assertions, no failure.
- `pr-str` is slightly *safer*: a saved list `(quote a)` doesn't survive the pretty printer (it prints `'a`) and does survive `pr-str`. No show holds one.
- `serialize` binds the same print limits both ways (`state/serialization.clj:14-21`), and the read-back check stays, so a mismatch would still keep the old file.
- The cost: `content.edn` inside the zip becomes one long line, harder to read or diff by hand.

### What the times can and can't support

- **Bytes: reproduced.** 936 MB pretty and 226 MB compact per `write-project!` of the default show, the same as the report's. Load doesn't change them. *Ran*
- **CPU times: good as a ratio.** Both versions ran in the same conditions, so "several times cheaper" is well supported, and the bytes agree. The absolute 493 and 85 ms can be inflated by a busy machine, as the report says, and they leave out garbage collection on other threads.
- **Wall times (0.8–1.0 s, 2.7 s): upper bounds only.** Eight cores at load 28 can stretch them by an unknown factor. They can't support "a performer waits 0.8 s". Three runs give no useful spread.
- **What is left:** about half a second of CPU on the default show makes a wait long enough to notice likely on a quiet machine. The number itself is *unverified*. It needs one run by the agent that is alone on the machine, first save and repeat save.
- **The ten-show case** (2,000 clips) is synthetic. It shows how the cost grows, not a typical show.

### Severity: Med

- It takes a deliberate ⌘S while playing. No autosave does this work on the event thread.
- Going dark isn't delayed, faders work, the picture keeps moving, and no press is lost.
- **The report leaves out how firmly this was parked.** The 2026-11-07 review's row 14 was changed to "**very low priority; deferred, not scheduled**" (`d22f7605`, 2026-11-23). Tech-debt 04 then says it keeps Save and Open inline (`plans/2026-12-04-tech-debt/04-effects-namespaces.md:89`, `:253`), and its decisions were answered "all ★" on 2026-12-12 (`d8ee4e02`).
- **So:** build Q1 now, since it moves nothing off the thread and also cuts the recovery copy's garbage. Put M1 (saving on a worker) to the owner as reopening that deferral, after a quiet-machine number taken with Q1 in.

## 2. An OSC fader learned as a cue's key

**Confirmed for a toggle cue, the default.** Through the real learn, router, mapper and pipeline, `/1/fader5` was captured at 0.31. Eight moves then gave on, off, on, off, on, off, on, off. *Ran*

**Where it does and doesn't happen:**

| Case | Result | |
|---|---|---|
| Toggle cue | Alternates on every message above 0 | *Ran* |
| Cue set to Held | Stays on until the fader is at 0: no flashing | *Ran* |
| Binding set to While held | The same path as Held (`events/handlers/triggers.clj:106-122`) | *Read* |
| Retrigger cue | Restarts on every message, never goes off (`events/handlers/grid.clj:35-42`) | *Read* |
| Effect cell, show | Toggles the same way (`events/handlers/triggers.clj:73-84`) | *Read* |
| A normal 1/0 OSC button | Works: on, stays on at release, off at the next press | *Ran* |
| `/1/fader1`, `/fader3`, `/1/xy` after Load Defaults | Not captured: they are CCs | *Ran* |
| A MIDI fader | Not captured: a CC (`input/learn.clj:41-49`) | *Read* |

The visible rate is capped by the 60 Hz show clock: two messages within one tick cancel out.

**How likely is it?** Low on purpose, moderate by accident, and it shows itself at once.
- **On purpose:** the performer opens a cell's Configure Controls…, clicks Learn Control…, reads "Press the control for this cue", and moves a fader instead of pressing a button.
- **By accident:** any OSC stream already running. Learn takes the first unmapped message above 0 from any source, so a stream wins before a finger reaches the button. The README suggests such a stream: audio analysis sent from another program as OSC (`README.md:394`).
- Mappings are empty until someone clicks Load Defaults (`state/domains.clj:256`; the probe saw `{}`). So out of the box *every* OSC fader counts as a button. Load Defaults covers only the first few.
- The cue starts flashing on the next message, normally during setup. It can happen mid-show too, because SHOW LOCK allows learning (`README.md:261`).

**Does anything warn or prevent it?** No.
- `learn/takes?` checks only that it is a note or a press, not its value (`input/learn.clj:41-49`).
- After the capture there was no notice. The dialog only lists "OSC /1/fader5" (`views/components/trigger_bank.clj:52-66`), which is a hint only if the address says "fader". *Ran*
- What helps: Remove in the same dialog, and Undo, which took the binding away in the probe. *Ran*. Undo is refused under SHOW LOCK; Remove isn't.
- The trigger walk has an OSC fader but doesn't forbid this: its I-3 expects every such press to play (`test/laser_show/events/trigger_walk_test.clj:544-559`). *Read*

**Severity: Med.** A real bug that flashes a beam, with no warning. But it needs a wrong or hijacked learn, appears at once and is easy to undo. It is a good early fix.

**Two notes on the report's fix (M1):**
- **Step 1 is enough to stop the flashing:** press only on a rise from 0. It doesn't need decision 11, so it needn't wait for the owner.
- **Step 2 must not land without step 3.** Learn would skip values strictly between 0 and 1, but an integer `1`, which Companion's `/x 1` sends, reads as 0.0079 today, and an integer `100` as 0.787 (`input/osc.clj:50-55`; *Ran*). Step 2 alone would make those buttons impossible to learn. Even with step 3, pressure-sensitive OSC pads that send 0.4 or `100` would be refused. Decision 11's "never a button" should say so.

## 3. The four old decisions

Searched `plans/`, `docs/`, `README.md`, all commit messages, and `git log -S` over all branches, deleted plans included. **None of the four is built**, so both reports are right on that. *Read*

| Decision | Recorded answer? | Evidence |
|---|---|---|
| **5** · calibration mode under SHOW LOCK | **None found** | Asked again in `plans/2026-12-03-ux-review/05-rig-and-safety.md:297`, with no answer. Tech-debt 10 lists it as allowed and leaves it to "review decision 5" (`10-event-contracts.md:180`) |
| **7** · a cell's bindings under SHOW LOCK | **Yes, for Remove and Clear. Its plan was retired later** | Below |
| **11** · an OSC address between 0 and 1 is a fader | **None found** | Lane C's brief says it "waits on decision 11" (deleted in `b03807a5`). `plans/2026-12-04-tech-debt/status-c.md@3feab830:35`: "Not landed" |
| **20** · a 60 s limit for While-held cells | **None found** | `status-c.md:89`: not built. `README.md:167` states today's behaviour (the watchdog doesn't let go of the cue); that documents it, it doesn't decide it. The watchdog still covers vibe roles and E-STOP only (`vibes/watchdog.clj:31-50`) |

**Decision 7 in detail:**
- The controls-map plan asked the same question as its own decision 3. Its ★: under SHOW LOCK "**Remove and Clear controls are refused**, as Clear control already is" (`plans/2026-12-03-controls-map/00-plan.md@5257d6b5`; its contract has the row).
- `7088c4fb` (2026-12-12) set that plan to Ready: "the owner answered all ★ 2026-12-12: 'go with all your recommendations'".
- `fd2cefaa` then deleted the plan with eight others "the owner retired". It gives no reason and doesn't take any answer back.
- So 05's "decision 7 needs the owner's yes" (QW5) is out of date for `:input/remove-trigger` and `:input/clear-cell-triggers`.
- **Not covered by that yes:** the Behavior change (`:input/update-cell-trigger-action`), which is only in the old review's decision 7. The two also differ on learning: decision 7 leaves it open, and controls-map asks before a learn replaces a binding.
- **Suggested question:** "On 2026-12-12 you agreed that SHOW LOCK refuses Remove and Clear for a cell's controls; that plan was later retired. Build that part, and refuse the Behavior change too? ★ Yes to both; learning stays open."

**Tech-debt 10's decision 5** ("all ★", 2026-12-12, `d8ee4e02`) looks like an answer to decisions 5 and 7, but isn't one. It says only that moving an event *into* the blocked set is tightening and free, and must update the pinned table in the same commit.

**Seen on the way, for 02 #4 and its Q3** (the inspector's tempo under SHOW LOCK): the owner was asked whether the lock should refuse timeline edits and answered "leave it", with the wider question "tracked outside this plan" (`plans/2026-12-04-param-automation/00-overview.md@a59b609a`, § 9.1 Q2; `f863c698`). It was about automation curves, so it doesn't settle tempo and TC start. Q3 should cite it and ask, not land as a plain quick win.
