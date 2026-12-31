# As built: lane `playing` (05-playing.md)

Branch `tech-debt-phase2/playing`, base `6db522e6b`. All three phases are built. Not merged, not pushed.

## Commits

- `503c79cc4` One way to start, pause, stop and seek a show, and every start counts
- `afc0e63e1` One show plays by hand: another Play replaces it, wherever it is pressed
- `1d73ab12c` Two While-held keys on one show: it plays until both are up

## For the integrator

**Sweep at 200 seeds** (not run here; the default seeds pass):

| Variable | Namespace | Why |
|---|---|---|
| `TRANSPORT_FUZZ_SEEDS=200` | `laser-show.timeline.transport-walk-test` | now also plays from the table, Now Playing and the editor's Space, and checks that a hand Play ends the last hand show, after BLACKOUT too |
| `TRIGGER_FUZZ_SEEDS=200` | `laser-show.events.trigger-walk-test` | a second While-held key on the show; I-8 covers shows |
| `RECORD_FUZZ_SEEDS=200` | `laser-show.timeline.recording-walk-test` | Record takes the hand show. The walk itself is unchanged |

The first two walks draw different steps for a seed than before, so an old failing seed's number means nothing now.

**Shared files, this lane's part only:**

| File | Edit |
|---|---|
| `events/handlers/shows.clj` | the transport: `handle-toggle-run`, `handle-play`, `handle-stop`, `handle-toggle-play`, `handle-seek`; three private fns gone |
| `events/handlers/timeline.clj` | the transport block, one row (`:timeline/release`) and one require |
| `timeline/recording.clj` | one line in `start-plan`, and its docstring |
| `events/handlers/triggers.clj` | `momentary-event`'s `:toggle-show` |
| `events/helpers.clj` | `refuse-by-hand`, `play-following`, one require |
| `state/domains.clj` | the docs of `:pulses`, `:activations` and `[:ui :shows]`. `inputs` changes every field: keep both |

No view, safety-stage file or oracle is touched.

## The two guarantees in the brief

Rows of `a-cue-plays-until-every-hold-on-it-is-let-go-test`, on a show, through the real pipeline:

- **Dark at once whatever is held:** BLACKOUT and E-STOP under two held keys, the transport's Stop under one, and a press under E-STOP. The releases light nothing, and Play after BLACKOUT brings back no show whose keys went up.
- **A lost release ends at the hold limit:** alone; in BLACKOUT, so Play doesn't bring it back; and with a second key down, when it goes on until that key is up. The trigger walk's I-7 checks the limit on the show clock.

As for cues, the limit ends only the run the key holds: a show played by hand again after the key's press is a new run, and plays on past that key's limit. The key's release still ends it (§ 7, last row).

## Red first

| Phase | Red before the fix |
|---|---|
| P1 | `play-rules-test` (0 starts counted), `play-from-cursor-test`, `start-cue-test`, `seek-test`, `seek-inactive-sets-cursor-only-test` (NaN and `##Inf` stored, nil and text threw) |
| P2 | `play-rules-test` (6 rows), `the-transport-leaves-a-following-show-alone-test`, `chasing-timeline-ignores-transport-test`, `record-start-plan-test`, and the transport walk on all 3 default seeds, each shrunk to 2 steps |
| P3 | 6 rows on a show, `show-targets-play-and-toggle-test`, `trigger-actions-send-only-performer-events-test` |

The trigger walk couldn't fail before P3, since a show's hold named no run. With the fix in and `:timeline/release` broken to always stop, I-8 fails, shrunk to 3 steps.

## Tests run

- **Unit** (`clj -M:warm`), last runs all green: playback, shows, timeline, recording and trigger handlers, dark contract, the three walks on their default seeds, vibe engine and its walk, recording, show time, the show clock replay and the other replays, comments, `or` defaults. `open-sweep-test` passed after P1 and wasn't run again.
- **UI**, fresh JVM, after P3: `shows-tab-test`, `timeline-editor-test`, `perform-test`: 84 tests, 603 assertions, green. Run once, not after each phase.
- **kondo** on `src test`: 0 errors, 0 warnings. No type-hinted directory is touched, so no reflection check.
- No golden moved.

## Deviations from the plan

- `:timeline/play` with a `:from` that is no number plays from the cursor. The plan covered only seeks, but its invariant (a finite `:start-beat`) needs it.
- The transport walk gained `:shows/play`, `:shows/toggle-play`, `:shows/stop` and `:timeline/play-from-cursor`. Without them it almost never replaced one hand show with another.
- Only the `:timeline/play` event passes a run on to keys. The editor's own Play doesn't: a hand start's run is no key's hold.

## Left

- **README § Play by hand** doesn't say that one show plays by hand at a time. The text is in the lane's reply.
- **Unchanged from before:** a show stopped with ■ stays the hand show. If a toggle key then starts it, Now Playing's ■ ends it, and so does playing another show by hand (from the editor too, now).
- § 9's items stay out: Record's own "any cue start", exports (2.4), two keys on one effect cell.

## Fix round (on `ee4da8581`)

All three findings of `review-playing.md` are real: each one's row was red first, then built.

- `d6611bf11` A hand show that Undo took away counts as none
- `fd618df17` Record after Stop lights its show alone, one paused before it too
- `4e2fc97e3` A key's release never ends what another While-held key is still down on

| Finding | Built |
|---|---|
| F1 | `shows/hand-show-id` (**NEW**) is nil for a show that is gone. Every handler and `take-hand` read the hand show through it. `subs/shows/now-playing` already gave nothing for one |
| F2 | Record starts through `cue-timing/activate-cue`, so what Stop held is let go. Under BLACKOUT or E-STOP it lights nothing and keeps what is held |
| Paused, Stop, Record | A small change: `record-mode` calls it `:stopped`, so it starts anew from the cursor with the count-in, as a show Stop held while playing does. Paused under BLACKOUT is as before |
| F3 | `holds/key-holds?` asks whether a key is down on it, whatever run plays, for releases of keys, pads, HIT, ACCENT and FLASH. A release that leaves others down gives them the run (`holds/hand-over`) |

**Why the hand-over:** a key's limit ends only the run the key names. Without it, K1 (release lost), a click, then K2 down and up left the cue on for good. The trigger walk finds that.

**The cue test changed:** "a click's run is no hold's" pinned `a+ click b+ b-` as dark with `a` still down. It stays lit now, until `a` is up or past its limit.

**A click has no reason in the code to end differently.** Three things around it are as before:

- One key down, then a click or a hand Play, then that key's limit: it plays on. The key's release would still end it.
- For another show's hand Play, a key holds only the run it names (`holds/key-holds-run?`): K1 on A, table A, table B still stops A with K1 down. The brief was about releases.
- HIT, ACCENT and FLASH hold only their own run. HIT and a key on one cue, a click, then the key up: it ends with HIT still down.

**Tests:** 19 focused unit namespaces, 495 tests, with one failure: `comments-test/short-docstrings`, which names six docstrings, none of them this lane's: `events/handlers/input.clj:2`, `events/handlers/timecode.clj:2`, `input/devices.clj:2` and `:369`, `state/core.clj:143`, `state/domains.clj:545`. UI, fresh JVM: shows tab, timeline editor, perform and now playing, 86 tests, green. kondo on `src test`: clean.

**Sweep:** the same three walks. The trigger walk now has a cue that a click restarts, and I-8 counts a key as holding whatever run plays, so its seeds draw new steps again. Sweep `VIBE_FUZZ_SEEDS=200` (`laser-show.vibes.engine-fuzz-test`) too, since `stop-voice` in `vibes/engine.clj` changed.
