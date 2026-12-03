# Lane C · input: holds that end, and the trigger table pinned

**Status:** In progress (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 05 #2, #4, #8, 05 QW1, 05 M2, 02 #2, 02 Q2

## Start here

- Lane C of this review (`00-overview.md` § 4), branch `improvement-review/c-input`: item **1.1** (05 QW1, with 05 M2's walk) and **02 Q2** (the trigger table's pin). Read `05-input-triggers.md` § 2.3 #2, #4, #8 and § 3 QW1, M2, then `02-events-state.md` #2 and Q2.
- Next is 1.1's walk, failing at `47434a57`.
- Owed by the integrator: a 200-seed sweep of the trigger walk (`TRIGGER_FUZZ_SEEDS=200`) and of the vibe walk (`VIBE_FUZZ_SEEDS=200`), and the full suites.

## 1. Item 1.1 · Holds that end, with a seeded walk of the trigger layer

**Repro at `47434a57`** (probes A1–A3 again, one-shot JVMs):
- A1, a bang (`/go`, no arguments) bound to HIT. A message without arguments is a press with no release (`input/osc.clj:116-118`), so the second bang is a repeat and is dropped (`events/handlers/triggers.clj:229-233`, `:254-255`). At +61 s the watchdog lets go of HIT, but the activation stays, and every later bang is dropped: a dead key.
- A2, the same bang bound to a While-held A1: A1 still plays an hour later, and `watchdog/due` is nil (vibe roles only, `vibes/watchdog.clj:46-66`).
- A3, HIT held: with the wall clock stepped back 1 h and the pulse 61 s old, not due; stepped forward 2 min and the pulse 59 s old, due (`services/show_clock.clj:241-243`, `input/events.clj:29`).

**Rule** (05 QW1):
- A press is dropped only while what its key's last press started is still held, `still-holds?` (NEW, pure, `triggers.clj`): a role the engine holds from an input (`[:vibe-runtime :held r :src]` is `:input`), or whose pulse an input holds; a While-held cue cell or show still in `[:playback :active-cues]`; a While-held effect cell still `:active?`. Otherwise the stale activation goes, and the press plays as new.
- An OSC message without arguments is a tap: its press, then its release at the same timestamp (`input/osc.clj:77-120`), for an unmapped address and a mapped `:note` or `:trigger`. The release carries no `:value`.
- The watchdog times HIT, ACCENT and FLASH by their press's pulse age on the show clock (the pulse view), each report with that press's `:pulse` id, which `stuck?` checks. Only VIBE keeps its wall-clock `:at` (`vibes/watchdog.clj:46-78`).

| State | Input on k | At HEAD | After |
|---|---|---|---|
| k holds HIT | a press, no release since | ignored | ignored |
| k's activation is HIT; the watchdog let go | a press | ignored | `:vibe/press :hit`, a new activation |
| k's activation is While-held A1; a click stopped A1 | a press | ignored | `:grid/activate-cell` A1 |
| k bound to While-held A1 | `/go`, no arguments | A1 on for good | A1 on and off in one turn |
| HIT held; wall clock stepped back 1 h | the tick, pulse 61 s old | not due | due |

**Walk** (05 M2), NEW `test/laser_show/events/trigger_walk_test.clj`: bindings of every action type on MIDI notes (two channels), OSC buttons, bangs and faders, gamepad buttons and keys. Inputs from `test/laser_show/input/fixtures.clj` go through the MIDI and OSC handlers, `router/dispatch!` and the mapper (a capturing dispatch) into `events/handle-event-pipeline`. Also lost releases, retires, the channel filter, learns, Clear, New/Open, the show lock, BLACKOUT, wall-clock steps, and the clock's ticks with the watchdog's reports. Seeds `TRIGGER_FUZZ_SEED`/`TRIGGER_FUZZ_SEEDS`; a failure prints its seed and steps, shrunk with `walk/shrink`.
- I-1: a While-held cell or show that plays has a key holding it (down, or its release lost on the way), or a click started it.
- I-2: no activation outlives its source's retire.
- I-3: once a hold has ended any other way, its key's next press plays; while the hold lasts, the press is dropped.
- I-4: an unbound input changes no root of app state but the trigger runtime's write-only bookkeeping (05 QW4 and QW5 delete that).
- Left out: I-5, which lands with 05 M1 (decision 11), and I-6 (decision 9).

**Files:** `events/handlers/triggers.clj`, `input/osc.clj`, `vibes/watchdog.clj`, `services/show_clock.clj` (`vibe-step`'s docstring). Tests: the walk, the named ones below, and the watchdog's model in `test/laser_show/vibes/engine_fuzz_test.clj`, `watchdog_test.clj` and `test/laser_show/services/show_clock_test.clj`.

**Tests (NEW):** `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test`; `laser-show.events.handlers.triggers-test/a-press-after-the-watchdog-let-go-plays-test`, `…/a-press-after-a-click-stopped-the-cell-plays-test`, `…/a-bang-bound-to-a-while-held-cue-leaves-it-off-test`; `laser-show.input.osc-test/a-message-without-arguments-is-a-tap-test`; `laser-show.vibes.watchdog-test/a-wall-clock-step-neither-hides-nor-hastens-a-stuck-key-test`. Stay green: `triggers-test/a-repeated-press-while-held-keeps-the-first-activation-test` and the vibe walk.

The performance-recording plan's capture path starts at `:vibe/press` and `:vibe/release`. A bang becomes a press and a release at one time: two entries and a press of minimum length, which is what it expects (05 § 4).

### As built

## 2. 02 Q2 · Pin the trigger table

**At `47434a57`:** `action-event` (`events/handlers/triggers.clj:136-189`) is the one table from a saved binding's `{:type …}` action to an event. It sends `:vibe/press`, `:vibe/release`, `:vibe/select`, `:zone-map/press`, `:pattern-pads/press`, `:pattern-pads/step`, `:grid/trigger-cell`, `:grid/activate-cell`, `:grid/release-cell`, `:effects/toggle-cell`, `:timeline/play`, `:timeline/stop`, `:shows/toggle-run`, `:transport/stop`, `:timing/tap-tempo`, and `:preset/apply`, which nothing routes (02 #7). Nothing pins it (02 #2): one added row could hand a MIDI key a dialog, a file or a safety edit.

**Rule:** every action `:type` × press and release × `:behavior`, through `handle-input`, sends only event types in an explicit allow-list, and none is a dialog, `:file/*`, `:dev/*` or `:history/*` event, or a safety edit (`events/show_lock.clj:157-163`). `:preset/apply` is in the list with a comment citing decision 17 and 02 #7; lane A's routing contract test lists it the same way.

**Files:** `test/laser_show/events/handlers/triggers_test.clj` only.

**Test (NEW):** `laser-show.events.handlers.triggers-test/trigger-actions-send-only-performer-events-test`.

### As built
