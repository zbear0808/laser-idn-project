# Lane C · input: holds that end, and the trigger table pinned

**Status:** Done (2026-12-03)   **Last verified against:** `99958c56`
**Depends on:** none   **Supersedes:** none   **Related findings:** 05 #2, #4, #8, 05 QW1, 05 M2, 02 #2, 02 Q2

## Start here

- Lane C of this review (`00-overview.md` § 4), branch `improvement-review/c-input`: item **1.1** (05 QW1, with 05 M2's walk) and **02 Q2** (the trigger table's pin). Both are built; their As built says what was run. The integrator's review of the lane is fixed on `improvement-review/c-fixes`, off `improvement-review/integration` (§ 3).
- Next is the integrator's: a 200-seed sweep of the trigger walk (`TRIGGER_FUZZ_SEEDS=200`) and of the vibe walk (`VIBE_FUZZ_SEEDS=200`), whose watchdog model, pulse invariant and release-all model changed; the full unit and UI suites; the vibe soak (`^:performance`) if wanted; the overview's § 5, where R1's `/record` tap now comes from 1.1, not 1.7.
- For the owner: BLACKOUT keeps today's rule, a press counts again only after its key's release (1.1, As built), until 1.7 (05 M1) lands. It saves one thing: an OSC fader learned for BLACKOUT toggles it once a rise from 0, not with every message. It costs three: a lost release (a TouchOSC 0.0 dropped over Wi-Fi) swallows the next BLACKOUT press; a sender that presses with an argument and never releases (Companion's `/x 1`, 05 lines 292 and 440) presses BLACKOUT once a session; and with the tap, a no-argument `/blackout` goes from one press a session to a toggle on every message. `README.md:202` says so too.

## 1. Item 1.1 · Holds that end, with a seeded walk of the trigger layer

**Repro at `47434a57`** (probes A1–A3 again, one-shot JVMs): a bang (`/go`, no arguments) is a press with no release (`input/osc.clj:116-118`), so the next press is a repeat and is dropped (`events/handlers/triggers.clj:229-233`, `:254-255`). A1: bound to HIT, the watchdog lets go at +61 s, the activation stays, and every later bang is dropped. A2: bound to While-held A1, A1 plays an hour later; `watchdog/due` covers roles only (`vibes/watchdog.clj:46-66`). A3: HIT held, the wall clock stepped back 1 h with the pulse 61 s old: not due; stepped on 2 min with it 59 s old: due (`services/show_clock.clj:241-243`).

**Rule** (05 QW1): a press is dropped only while what its key's last press started still holds, `still-holds?` (NEW, `triggers.clj`): a role an input holds (the engine's hold, else the held pulse of a press that played nothing; `vibes.engine/holder` since § 3), a While-held cell or show in `[:playback :active-cues]`, a While-held effect cell `:active?`. Else the stale activation goes and the press plays. A message without arguments is a tap: press and release at one timestamp, the release without `:value` (`osc.clj`). The watchdog times HIT, ACCENT and FLASH by their press's pulse age (the pulse view), each report with its `:pulse` id for `stuck?`; VIBE keeps its wall-clock `:at`.

| State | Input on k | At HEAD | After |
|---|---|---|---|
| k holds HIT | a press, no release since | ignored | ignored |
| k's activation is HIT; the watchdog let go | a press | ignored | `:vibe/press :hit` |
| k's activation is While-held A1; a click stopped A1 | a press | ignored | `:grid/activate-cell` A1 |
| k bound to While-held A1 | `/go`, no arguments | A1 on for good | A1 on, then off at once: two events, so a tick can land between |
| HIT held; wall clock stepped back 1 h | the tick, pulse 61 s old | not due | due |

**Walk** (05 M2), `laser-show.events.trigger-walk-test/trigger-layer-invariants-hold-test` (NEW): every action type on MIDI (two channels), OSC buttons, bangs and a fader, gamepad and keys, through the real handlers, `router/dispatch!` and the mapper into `events/ordered-pipeline`; lost releases and repeats, retires, the channel filter, learns, Clear, New/Open, the lock, BLACKOUT, wall-clock steps, ticks with the watchdog. I-1 a While-held cell or show that plays has a key holding it or a click; I-2 no activation outlives its source's retire; I-3 a press is dropped exactly while its hold lasts; I-4 an unbound input changes no root but the trigger runtime's bookkeeping. I-5 waits for 05 M1 (decision 11), I-6 for decision 9.

**Files:** `events/handlers/triggers.clj`, `input/osc.clj`, `vibes/watchdog.clj`, `services/show_clock.clj` (a docstring), `README.md`; the tests below, and the watchdog's model in `test/laser_show/vibes/engine_fuzz_test.clj`, `watchdog_test.clj`, `test/laser_show/services/show_clock_test.clj` and `test/laser_show/ui_test/perform_test.clj`.

**Tests (NEW):** the walk; `laser-show.events.handlers.triggers-test/a-press-after-the-watchdog-let-go-plays-test`, `…/a-press-after-a-click-stopped-the-cell-plays-test`, `…/a-bang-bound-to-a-while-held-cue-leaves-it-off-test`; `laser-show.input.osc-test/a-message-without-arguments-is-a-tap-test`; `laser-show.vibes.watchdog-test/a-wall-clock-step-neither-hides-nor-hastens-a-stuck-key-test`.

A bang is now a press and a release at one time: two entries and a press of minimum length in the performance-recording plan's capture path, which starts at `:vibe/press` and `:vibe/release`, as it expects (05 § 4).

### As built
- `dbe25c4f` the walk, red at its seeds: I-3 at 20261203 and 3 (a bang on HIT after BLACKOUT), I-1 at 1103 (a bang holds [3 1]). With the bangs unbound (a probe of `47434a57`), seven of seeds 1–8 still failed: I-3 after the watchdog, a click and a lost release, I-1 on a learned bang.
- `7c78973d` `still-holds?`, and the two press tests (red, then green). `00eed311` the tap, its test and the bang test; `osc-test/unmapped-int-and-address-only-test` expects the tap.
- `7722b1ec` the watchdog and its test. Existing tests follow the rule: the watchdog tests give HIT and FLASH a pulse view; `show-clock-test/watchdog-event-is-sent-once-per-interval-test` ticks the press 1 s old (limit 1 s); `ui-test.perform-test/stuck-pad-shows-its-problem-test` ticks before its sleep (timed out without); the vibe walk's `check-watchdog` and `check-stuck-holds` age HIT, ACCENT and FLASH by the view.
- `3974658b` the walk meets repeats, retires and ended holds at every seed (probe: 20–23 presses dropped while held, 8–19 played after their hold ended). Taking back the repeat rule or the tap alone fails it (probe); the watchdog's clock is its unit test's. `58b9006a` README.
- BLACKOUT keeps its key's activation as a hold until the release, as before: an OSC fader learned for it presses with every message (05 #1). After 05 M1 it can follow the rule. What that costs meanwhile: Start here, and § 3's finding 2.
- A press held when the show clock starts has no age in the pulse view (`show-time/reset-runtime!` seeds it), so the watchdog can't time it; the clock starts only with the app (`app.clj:266`).
- Ran (mac-arm, default seeds): triggers, trigger walk, osc, watchdog, vibe walk, input-mapper, show-clock, docs, grid-trigger, input, devices, events, trigger, engine, vibes and router tests, all green; headless `keyboard-trigger-test` and the perform var, green; kondo clean; reflection check passed.

## 2. 02 Q2 · Pin the trigger table

**At `47434a57`:** `action-event` (`events/handlers/triggers.clj:136-189`) is the one table from a saved binding's `{:type …}` action to an event. It sends `:vibe/press`, `:vibe/release`, `:vibe/select`, `:zone-map/press`, `:pattern-pads/press`, `:pattern-pads/step`, `:grid/trigger-cell`, `:grid/activate-cell`, `:grid/release-cell`, `:effects/toggle-cell`, `:timeline/play`, `:timeline/stop`, `:shows/toggle-run`, `:transport/stop`, `:timing/tap-tempo`, and `:preset/apply`, which nothing routes (02 #7). Nothing pins it (02 #2): one added row could hand a MIDI key a dialog, a file or a safety edit.

**Rule:** every action `:type` × press and release × `:behavior`, through `handle-input`, sends only event types in an explicit allow-list, and none is a dialog, `:file/*`, `:dev/*` or `:history/*` event, or a safety edit (`events/show_lock.clj:157-163`). `:preset/apply` is in the list with a comment citing decision 17 and 02 #7; lane A's routing contract test lists it the same way.

**Files:** `test/laser_show/events/handlers/triggers_test.clj` only.

**Test (NEW):** `laser-show.events.handlers.triggers-test/trigger-actions-send-only-performer-events-test`.

### As built
- `84f51482` the pin: the 14 action types the table knows, one it doesn't and an action with none, with 7 behaviours (none among them) and 6 kinds of target, the five roles, on a note and a key, each pressed, released and retired, send exactly the 17 events of the list. `:vibe/release-all` comes from a retired role, and nothing in the list is forbidden.
- It also reads the handler's source: every `:event/type` there is a keyword of the list. A row sending `:ui/open-dialog`, or a type taken from the saved action, fails it (checked by hand, not committed).
- If decision 17 drops `:preset/apply`, the list loses it in the same commit: the test asks that the list and the table agree.

## 3. Review fixes

The integrator's read-only review of this lane, fixed on `improvement-review/c-fixes` off `improvement-review/integration` at `99958c56`, which merges all six lanes.

- **The walk's effect keys** (`91afcfd0`): `c-handle` throws on an effect key `events/effects` doesn't register, as the history and transport walks do; `laser-show.events.trigger-walk-test/every-effect-key-is-registered-test` (NEW) failed before. Lane A's 1.17 now catches every handler throw in `events/ordered-pipeline`, which `c-handle` runs, so the walk's "or throws" fires again once lane A's strict mode is on in tests; `c-handle` is unchanged for that.
- **2, BLACKOUT** (`09c84a5e`; Start here; 1.1's As built): its three costs beside the fader, in the owner note and at `README.md:202`, until 1.7 (05 M1) lands and that line changes with it.
- **3, an OSC fader learned as a button:** it presses with every move, so once a hold ends without its release (a click stops its While-held cue, the watchdog lets go, All Notes Off), its next move fires again, where the old rule swallowed it until the fader went back to 0. As with BLACKOUT, 1.7 is the fix, and it waits on decision 11.
- **4, a hold no watchdog timed** (`ace6da39`): a pad held HIT, an input's press played nothing (an Effects only pool, `vibes/engine.clj:320`), and that input's retire (`release-all`) or lost binding (`release-unbound`) let go of the pulse alone. Now a role's pulse goes with its hold, judged by who holds the role, `engine/holder` (NEW): the engine's hold's `:src`, else the held pulse's. That keeps one rule for the engine's releases and `still-holds?`, and one clock for HIT, ACCENT and FLASH in the watchdog; a wall-clock fallback in `due` would have kept a hold and a pulse that disagree, and given `due` and `stuck?` a second clock for those roles. Red before, green after: `laser-show.vibes.watchdog-test/a-hold-is-timed-whoever-pressed-its-role-last-test` (NEW), and the vibe walk's new `check-always` invariant "the engine holds a role ⇒ its pulse is held" on a 7-step replay, pinned as `laser-show.vibes.engine-fuzz-test/a-pulse-goes-with-its-hold-test` (NEW). The walk's default seeds don't reach that path. `check-pulses` releases by the holder now.
- **5** (`f6aa328b`): the watchdog's docstring gives the show clock's two limits: a press held across a clock restart has no age (`pulses/seed`), and a stall over 1 s between ticks doesn't count (`cue-timing/update-global-clock`).
- **6** (`2f11b60d`): `still-holds?` says it asks whether an input holds the role, or the cell plays, not whether this key's press does: with two keys on one role or cell, a press of one after its lost release is a repeat while the other holds, and its late release ends the other's hold. Not fixed: storing the press's pulse id would copy the engine's id rule (HIT, ACCENT and FLASH, outside blackout) into the trigger handler, put the id in every activation and `:source-trigger`, and still leave the late release ending the other's hold, as `:vibe/release` names no press.
- **7** (`946eb3df`): I-3 judges a press by the walk's own record of what the key's last press holds, read off the event it sent (`c-held-by`), not the activation or `still-holds?`'s code, and checks the record's keys against the app's activations. Per default seed: 20–23 presses dropped while held, 8–19 played after their hold ended, 4–9 watchdog let-gos; the test asserts each total is above zero over the default seeds. The old repeat rule, or no tap, fails it as before (probe). One probe it misses at those seeds: a dropped press that takes the key's new binding as its activation, as a key rebound between a press and its repeat is rare there.
- **8, 10** (`2bb89ee9`): no section-header comments in the new tests. A bang's press and release are two events on the event thread, so a show-clock tick can land between them: 1.1's table and the bang test now say so.
- **9** (`a18e736d`): QLab's default, and Companion's action without arguments, send no arguments; a press with an argument and no release (Companion's `/x 1`) still holds until a release comes (`README.md:123`, `input/osc.clj`).
- **Ran** (mac-arm, default seeds): triggers, trigger walk, osc, watchdog, engine, vibe walk, vibes, input, input-mapper, show-clock, docs, grid-trigger, devices, router and show-lock tests, 303 in all, green; headless `perform-test/pad-hold-ends-when-the-window-loses-focus-test` and `…/stuck-pad-shows-its-problem-test`, green; kondo clean on `src test`; reflection check passed.
