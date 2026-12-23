# Review of wave 1, part r2: state, events, common, persistence

Read at `de85d5ab`, against `origin/master`. *Ran* means a scratch probe outside the repo (`/tmp/r2state/probe.clj`) through `events/handle-event-pipeline` and the pure fns. No unit namespace was run on purpose; see "A mistake" below.

**Verdict: LAND.** No blocker. S1 is small and can go in before the land or right after.

## Findings

### S1 · should-fix · Under SHOW LOCK, a cell with no control can't choose its behavior, but can still learn one · *Ran*
- **Where:** `events/show_lock.clj:49` (`:input/update-cell-trigger-action` in `blocked-events`), against `events/handlers/input.clj:481-503`.
- **Input:** lock on; open Controls on a cell with no control; pick "While held"; then Learn Control and press note 60.
- **Result:** the pick is refused ("Change Control Behavior refused"), the learn goes through, and the note is bound as `:follow`. The performer can't make it While held, or remove it, without unlocking. A choice made while a learn waits is refused too.
- **Why it matters:** D5 refuses changing a cell's key bindings. Here there are none: the event would only set the editor's choice for the next learn, which the lock allows. The likely case is a flash-type cue learned mid-show, which then stays lit on release.
- **Fix:** take the event out of `blocked-events` and refuse it by a check, as `show-timing-edit?` does: only when the handler's result changes `[:config :input :trigger-map]`. Test an unbound cell and a waiting learn, both allowed.

### N1 · nit, a question for the owner · Learn is a way round D5 · *Ran*
- **Where:** `events/handlers/input.clj:385-402` (`press-captured`).
- **Input:** note 60 bound to cue A; lock on; learn note 60 on cue B.
- **Result:** A loses its control, with no notice, and Undo is refused while locked. `as-built-state.md` records this and README says learning always works, so it is a known choice, but D5's question didn't mention it.
- **Fix, if wanted:** while locked, refuse only a capture that replaces another target's binding. A free key still learns.
- Related, *Read*: `:cue-chain/set-trigger-mode` isn't blocked, and for a `:follow` control the cue's mode is its behavior.

### N2 · nit · Under the lock, the nudge buttons still move a timecode start · *Ran*
- **Where:** `events/show_lock.clj:76-81`; `timeline/model.clj:872-882`.
- `{:op :nudge-alignment :ms 60000.0}` takes `:timeline/tc-start` from 3600.0 to 3660.0 with no notice; `:set-tc-start` is refused. The buttons send ±10 ms or ±1 beat, and `as-built-state.md` lists this as left open. README's "a timeline show's … timecode start" is refused reads wider than that.
- **Fix:** one clause in README, or block it if the owner wants no way round D7.

### N3 · nit · "Another controller is using it" is hidden in the case where it helps most · *Read*
- **Where:** `events/handlers/projector.clj:431-435` and `:445`.
- `streaming-to?` asks whether our engines run and the laser is On, not whether the unit took our connection. If another controller holds every connection and we stream into it, the user sees no light, presses Check address, and reads "Answers · <name>".
- The proposal asked for this rule (04 Q2 step 4), because our own stream may be what sets the bit.
- **Fix:** while we stream, keep a softer line in the tooltip: "every connection is in use, perhaps by this app".

## What I tried that held

**Effect order** (*Read*; every `:dispatch` and `:dispatch-n` a handler or the vibe engine returns)
- No handler relied on its follow-up running before another effect. Those that pair one with a non-state effect:
  - OSC stop: the retire now follows the stop request. The worker's answer is queued, so it still comes after.
  - List cut: the clipboard text comes from the clip's value, not from state.
  - Mark clean, then Exit or Open: remember and `:recovery/clear` now run first, which is the fix.
  - Confirm Save with queued requests: the save runs before the queue.
  - Notices with a follow-up: `:ui/clear-notice` matches by id, so an older timer can't clear a newer notice.
- The snapshot effects (recovery, rig, settings, output sync) now run oldest first, so the newest wins. The gesture alarm goes by id.
- BLACKOUT's generation is still carried to the last event of the chain.
- `:project/save`, `:project/load`, `:example/load` and `:show-clock/read` also run a follow-up inline, in map order. None is returned today with a document change, so no older snapshot can follow. A future handler that does both would bring the bug back.
- Exit's `:settings/write` then `:system/exit` has no follow-up, so its `array-map` order is untouched.

**Save and recovery** (*Read*)
- A throw in `finish`, `flush` or `force` leaves `write-project!` before the move. The staged file is deleted, the old show stays, and the notice gets the reason. Closing again after a failed `finish` can only change the message.
- The order is finish, flush, force, close, read back, move.
- The recovery copy takes the same path; a failure is logged once and the last good `show.zip` stays.
- `pr-str` is bound to print in full. Every reader reads one form, whatever its layout.
- The sync adds to Save's time on the event thread. The plan accepts that (02 Q5), and D15 covers moving it. Not timed.

**`last-n`** (*Ran* for the edges, *Read* for the callers)
- 0, equal and longer lengths are right. -1 throws, as the old `cap-stack` did at depth 0; no caller passes it.
- `cap-stack` keeps `max-depth - 1` before the push, as before. The MIDI clock keeps 25 and LSPS `sent-kept`, as before.

**SHOW LOCK**
- *Read:* the lock is inside the pipeline and `inner-pipeline`, so keys, MIDI, OSC, menus, confirm dialogs and live drags all meet it. Undo, Redo and paste were refused already.
- *Read:* only `:projectors/toggle-calibration` sets a calibrating laser. Undo can't: `:projector-ui` isn't in the document.
- *Read:* nothing that darkens is refused. Hiding the pattern, any pattern button under E-STOP, Stop, BLACKOUT and E-STOP go through.
- *Read:* no other timeline event or batch op carries `:set-tempo` or `:set-tc-start`; the Shows table and the rekordbox import were refused already.

**`kf/filled`** (*Ran*)
- NaN, text and missing positions become 0.0; good ones stay; a second pass returns the identical value.
- Several keyframes at 0.0 evaluate in both edge modes without a throw or a NaN.
- A list of keyframes isn't filled, but nothing writes one: every editor path keeps a vector.
- Open, the rig file, cue and effect files and paste all go through it.

**`:timeline/length`** (*Ran*)
- NaN, Inf and text are dropped, so the show ends at its last clip. 0, -4.0 and 16 stay as before. Normalizing again returns the identical value.

## A mistake
To warm the classpath I ran `clojure -M:mac-arm:test:test-ui -e nil`, which started the UI suite. It ran headless from about 13:58 to 14:02 and reached 110 tests before my timeout killed it. Any timing taken on this machine in those minutes is suspect. It left `test-results/logs/20261223-135757-208.log` and no change to a tracked file.
