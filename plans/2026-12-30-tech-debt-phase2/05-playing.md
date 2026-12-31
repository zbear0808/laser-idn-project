# Playing a show: one set of rules

**Status:** Built, not merged (2026-12-30; `as-built-playing.md`)   **Last verified against:** `b24dbffcf`
**Depends on:** none   **Supersedes:** none   **Related findings:** `2026-12-30-tech-debt-sweep` 03 #9, 12 #3; its `01-build-phase-0-1.md` § 11 (two keys on one show)

## Start here

Item 2.6. D4 and D7 are answered ★ A, and no question is open. All phases are built; **next is** the integration. Three phases, one lane, in order; each is useful alone. Short paths are under `src/laser_show/`.

"Prototype" below means the three phases built in a scratch copy at `b24dbffcf` and run against 12 focused unit namespaces, walks included. Everything it turned red is in § 8. The UI suites weren't run.

## 1. Current behaviour

Three families start and stop shows. All write `[:playback :active-cues [:show id]]`. Only the Shows family reads or writes the **hand show**, `[:ui :shows :manual]`, which Now Playing draws (`subs/shows.clj:179`).

| Control | Event | Handler |
|---|---|---|
| Shows table: double-click, Enter, menu | `:shows/play` | `events/handlers/shows.clj:117` |
| Now Playing ⏯, and Space in the table | `:shows/toggle-play` | `shows.clj:496` |
| Now Playing ■, seek bar and ⏮, ⏭ | `:shows/stop`, `:shows/seek`, `:shows/next` | `shows.clj:139`, `:520`, `:539` |
| Editor Space; Shift+Space; ▶ | `:timeline/play-from-cursor`; `continue-play`; `toggle-play` | `events/handlers/timeline.clj:511`, `:517` |
| Editor ■; ruler and ⏮ | `:timeline/stop`; `:timeline/seek` | `timeline.clj:507`, `:523` |
| A key that toggles a show | `:shows/toggle-run` | `shows.clj:100` |
| A While-held key, down and up | `:timeline/play :from 0.0`, `:timeline/stop` | `triggers.clj:30-34`, then `timeline.clj:488`, `:507` |
| Record | `:recording/start` | `timeline/recording.clj:234` (`start-plan`) |

`:timeline/play` has one sender in `src/`: the While-held key. About 60 test lines send it too, so it keeps its name.

**Already right, so not in this plan** (`9f48687c6`, `b760b6d35`): a show that Stop, BLACKOUT or E-STOP holds starts anew from every Play button (`shows/live-timing`, `timeline/shows.clj:43`), and the editor's Space brings a following show back after BLACKOUT.

**Still wrong** (each *Ran*, through `events/handle-event-pipeline`):

1. Play A in the table, then B in the editor: both run, Now Playing shows A, and its ■ ends only A. Two shows from the editor: both run, and Now Playing shows neither.
2. "Any cue start" counts only a toggle key's start. ▶, the editor's Play and a While-held key don't count. (12 #3 missed the last.)
3. Play on a show that follows timecode or the CDJs says why in the table. Space in the editor says nothing, nor does ⏯ when the hand show was since set to follow.
4. A seek to NaN is stored: by the table in the run's `:seek`, by the editor as the cursor, and the next Play starts at NaN. A nil beat throws in the editor.
5. Two While-held keys on one show: the first release ends it.
6. The timecode refusal says "Untick TC". There is no TC tick any more, only the Sync menu (`views/components/show_table.clj:453`).

## 2. Root cause

`playback/start-cue` (`timeline/playback.clj:86`) is the one start that counts the pulse, but it always starts at beat 0. Callers that needed another beat called `cue-timing/activate-cue` themselves, and each grew its own rules for other shows, following shows and bad beats. The While-held key borrows the editor's Stop, so a release can't be told from a press of ■.

## 3. Reuse

| Existing | How |
|---|---|
| `playback/start-cue` | takes `:start-beat`; every show start goes through it |
| `shows/live-timing`, `playback/running?`, `playback/seek-beat` | unchanged |
| `ex/start-opts` (`state/extractors.clj:59`) | read in one place for shows |
| `h/toggle-chase` (`events/helpers.clj:190`) | unchanged; the toggle key keeps it |
| `triggers/holds.clj`: `run-of`, `held?`, `key-holds?`, `pass-to-keys` | cover shows as well as cues |

## 4. The rules

- **Hand show:** the last show a person pressed Play on, in the table, Now Playing or the editor. There is one. Playing another by hand stops it, unless a While-held key holds it (P3) or timecode or a CDJ drives it now.
- **A trigger's show**, toggled or held, is never the hand show. It stops nothing, and no hand Play stops it. That is today's rule (`shows_handlers_test/play-keeps-a-pad-show-test`).
- **A start** is a new run, and counts one "any cue start" (none under E-STOP). Resuming, or moving a show that already plays, isn't a start.
- **Kept differences:** the table plays from the top, the editor from its cursor. Space pauses in the table and stops in the editor; Shift+Space pauses there.

### What the user would notice

| Situation | Before | After |
|---|---|---|
| A plays by hand; Play B in the editor, or the reverse | both | B alone; Now Playing shows B, and ■ ends it |
| The same after BLACKOUT | A and B light | B lights with the held cues, without A |
| B plays by hand; Record starts or resumes A | both | A alone |
| Record started A; ▶ on B | both; the take goes on | B alone; the take ends there and is kept |
| B plays by hand; a key plays A, toggled or held | both | both (D4) |
| ▶, editor Play or a While-held key starts a show | no "any cue start" | one |
| Space in the editor, or ⏯, on a following show | nothing | says why |
| ⏯ on a following hand show, BLACKOUT on | nothing | the main Play, as the editor's Space does |
| Timecode refusal | "Untick TC to play it by hand." | "Set Sync to Off to play it by hand." |
| Seek to a beat that is no number | NaN stored, or a throw | nothing |
| Two While-held keys on one show, one let go | stops | plays until both are up (D7) |

## 5. State

No new path. `[:ui :shows :manual]` gets more writers (the editor's Play, Record); it stays session UI state, outside undo and the dirty flag. A While-held show's activation in `[:trigger-runtime :activations]` gets the `:run` a cue's already has. Correct the docs of `:manual`, `:pulses` and `:activations` in `state/domains.clj`.

## 6. Phases

### P1 · One start, one seek (S to M)

Fixes 2 and 4.

- `timeline/playback.clj`: `start-cue` passes on `:start-beat` (`activate-cue` reads nil as 0.0). **NEW**, all pure `state → state`:

| Fn | Does |
|---|---|
| `start-show [state id opts]` | `start-cue` under the show's key with `ex/start-opts`; opts `:start-beat`, `:run` |
| `play-show [state id opts]` | live: unpauses, and seeks when opts has `:from`. Else `start-show` |
| `pause-show`, `stop-show [state id]` | pause sets `:paused?` true, and leaves a chased run alone |
| `seek-show [state id beat]` | `cue-timing/finite`, then `seek-beat`. Unchanged for a bad beat, no run or a chased one |

- `shows.clj`: delete `start-show`, `stop-show`, `manual-intent` and the hand-added pulse. `timeline.clj`: delete `active-timing` and `handle-pause`. `handle-seek` reads the beat once with `finite`, for the cursor and the run. `start-beat` (`:479`) stays: it is the editor's cursor rule.
- **Risk:** more reactions fire, so a golden that starts a show could move. None did in the prototype (`show-clock-replay-test`, `recording-test`, `show-time-test`).

### P2 · One hand show, and Play says why (S)

Fixes 1, 3 and 6. D4.

- `playback.clj`, **NEW** `take-hand [state id]`: stops the other hand show unless it is chased, and sets `:manual`. Called before `play-show` or `start-show`.
- Callers: `:shows/play` (so ⏭ too); the starting and resuming branches of the editor's three Play events; `start-plan`, for modes `:stopped` and `:paused`. **Not** `:timeline/play`, `:shows/toggle-run` or a Record on a show already playing.
- `events/helpers.clj`, **NEW** `refuse-by-hand [state show]` (the notice, from `shows.clj:111`) and `play-following [state show]` (BLACKOUT on: dispatch `:transport/play`; else the notice). `:shows/play` uses the first; `:shows/toggle-play` and `plays-unless-chasing` (`timeline.clj:469`) use the second. `unless-chasing` stays for keys, Stop and seek.
- **Risk:** Record and D4. A take ends when another show is played by hand. The take is written, as when ■ is pressed.

### P3 · Two keys hold one show (S)

Fix 5. D7.

- `triggers/bindings.clj:65` (`hold`): a While-held show gets a `:run` too. `triggers/holds.clj:13` (`key-on?`): `:toggle-show` counts.
- `triggers.clj:30-34`: the press sends `:timeline/play` with `:run`; the release sends **NEW** `:timeline/release {:show-id}`, which stops the show only when `holds/held?` is false. `:timeline/stop` stays ■, and stops it whatever is held.
- `:timeline/play`'s handler, after playing, calls `holds/pass-to-keys` twice: with the run the show had before (keys down before a Stop), and with its own `:run` (a second key joins the run that plays). The second press still rewinds the show and keeps its run, so a recording goes on.
- `take-hand` leaves a show that `holds/key-holds?`. `playback.clj` then requires `triggers.holds`; the prototype loaded with no cycle.
- The hold limit and a pulled MIDI input need no code: `handle-expire` (`triggers.clj:252`) and `handle-retire` already ask `holds/held?` or send the release.

## 7. Examples

Playing shows after each step. K1 and K2 are While-held keys on A.

| Steps | Playing | Hand | Starts |
|---|---|---|---|
| table A, editor B, ■ in Now Playing | A · B · – | A · B · B | 1 · 2 · 2 |
| toggle key A, table B | A · A B | – · B | 1 · 2 |
| K1 down, table B, K1 up | A · A B · B | – · B · B | 1 · 2 · 2 |
| table A, K1 down, table B, K1 up | A · A · A B · B | A · A · B · B | 1 · 1 · 2 · 2 |
| K1 down, K2 down, either up, the other up | A · A · A · – | – | 1 · 1 · 1 · 1 |
| K1 down, Stop, K2 down, either up, the other up | A · (held) · A · A · – | – | 1 · 1 · 2 · 2 · 2 |
| K1 down, K2 down, K1's limit, K2 up | A · A · A · – | – | 1 · 1 · 1 · 1 |
| K1 down, editor ■, K1 up | A · – · – | – | 1 · 1 · 1 |
| K1 down, table A (a new run), K1 up | A · A · – | – · A · A | 1 · 2 · 2 |
| K1 down, K2 down, table A (a new run), either up, the other up | A · A · A · A · – | – · – · A · A · A | 1 · 1 · 2 · 2 · 2 |
| K1 down, table A, table B, K1 up (or past its limit) | A · A · A B · B | – · A · B · B | 1 · 2 · 3 · 3 |

The two rows before the last are the rule cues have: a hand start in between changes nothing about the keys, and the last one's release ends the show. A key's hold limit ends only a run the key was given: by its press, by a later held press, or by another key's release or another show's Play that left the show to it. So a show played by hand since plays on past the limit of a key that was down alone.

**Invariants:** a hand Play leaves at most one show that is neither chased, a trigger's nor held by a key; `:start-beat` and `:seek :beat` are finite and inside the show; under E-STOP nothing plays and nothing counts.

## 8. Tests

Extend these; no new `deftest` is needed.

| Phase | Test | Change |
|---|---|---|
| P1 | `playback_test/start-cue-test` | row: a timeline at `:start-beat` 6.0 |
| P1 | `shows_handlers_test/play-rules-test`, `timeline_handlers_test/play-from-cursor-test` | one start counted; none on resume or under E-STOP |
| P1 | `shows_handlers_test/seek-test`, `timeline_handlers_test/seek-inactive-sets-cursor-only-test` | rows: NaN, `##Inf`, nil and text change nothing |
| P2 | `shows_handlers_test/play-rules-test` | the table ↔ editor rows of § 7 |
| P2 | `recording_handlers_test/record-start-plan-test` | Record stops the other hand show; one already playing leaves it |
| P2 | `dark_contract_test/r20-start-after-blackout-test` | row: ⏯ on a following hand show |
| P2, goes red | `shows_handlers_test/the-transport-leaves-a-following-show-alone-test`, `timeline_handlers_test/chasing-timeline-ignores-transport-test` | toggle-play: `:playback` unchanged, plus the notice |
| P2, goes red | `transport_walk_test` | "after BLACKOUT let go of what was held" must allow the hand show that a hand Play replaces, and only that one. Add: after a hand Play, the old hand show isn't in play |
| P3, goes red | `triggers_test/show-targets-play-and-toggle-test`, `trigger-actions-send-only-performer-events-test` | the press has `:run`; the release is `:timeline/release`, which replaces `:timeline/stop` in the list |
| P3 | `triggers_test/a-cue-plays-until-every-hold-on-it-is-let-go-test` | the K1/K2 rows of § 7, on a show |
| P3 | `trigger_walk_test` | a second control on `c-show`; `:toggle-show` in `c-held-runs`, `:timeline/release` in `c-releases` |

The walk's exemption must read `:manual` before the event: a blanket one for shows would hide a real let-go.

UI, each phase: `ui-test.shows-tab-test`, `ui-test.timeline-editor-test`, `ui-test.perform-test`. **Integrator:** 200 seeds of `TRANSPORT_FUZZ`, `TRIGGER_FUZZ` and `RECORD_FUZZ`.

## 9. Out of scope

- **Record's own "any cue start".** Its show starts on a later bar, which only the show clock knows; counting at the press would fire up to a count-in early.
- **Exports.** `services/offline_render.clj:44` starts a show without the pulse, so an exported show doesn't fire "any cue start" at its first beat and a live one now does. That file waits for `timeline-panel`: give this line to 2.4.
- **Two keys on one effect cell** (the other half of D7's leftover): its hold is a saved flag on the cell, not a run. Nothing here settles it.
- **Moving the While-held key to an event of its own** in `:shows/*`: it would touch about 60 test lines, some on `timeline-panel`, for a name.
- **Replace or refactor:** refactor in place; the event names the views send don't change.
- **Safety stage:** no listed file or fn is touched.

## 10. Lane

One lane, `tech-debt-phase2/playing`. Owns `timeline/playback.clj`, `triggers/holds.clj`, `hold` in `triggers/bindings.clj`, and the tests in § 8.

| Shared file | This plan's part | Also wanted by |
|---|---|---|
| `events/handlers/shows.clj` | the transport: `:24-30`, `:100-144`, `:488-545` | 03 (`:235-301`, cell edits), 02 (`:358`, one line) |
| `events/handlers/timeline.clj` | the transport, `:464-530`, and its rows in `show-handlers` | `timeline-panel`, which edits clip params and targets above it; 02 (`:285`) |
| `timeline/recording.clj` | one line in `start-plan` | nobody seen; `timeline-panel` has `recording_takes.clj` |
| `events/handlers/triggers.clj` | `momentary-event` | maybe 01 |
| `events/helpers.clj` | two new fns | nobody seen |
| `state/domains.clj` | three docstrings | 01 (2.11), which changes every field: whoever lands second merges |

No view changes, so `now_playing.clj` and the timeline's views stay `timeline-panel`'s.
