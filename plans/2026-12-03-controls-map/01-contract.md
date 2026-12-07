# controls-map p5: the show lock and learning (contract)

**Status:** Proposed (2026-12-03)   **Last verified against:** 426648c2
**Depends on:** controls-map/p1 (the learn bar, `[:ui :input-learn :last]`, `:input/undo-learned`)   **Related findings:** 06 IN-1, §8 Q4; 04 LV-12; overview Q10

Paths are under `src/laser_show/` unless they start with `test/`. This phase is Tier 2 because it changes what the show lock refuses (planning guide, tier 2 item 5). It assumes ★3 of `00-plan.md`.

## The question for the owner

**Must files, add-ons or bridges made before this change still work?** Expected: yes, and nothing here touches them. The show lock is session state (`[:ui :show-lock?]`, `state/domains.clj:240-241`, never saved); p5 changes no saved key, no add-on API (`laser-show.output.api`), no wire format and no bridge. The trigger map keeps its shape: a learn answered "Move it" writes exactly what an unlocked learn writes today.

## 1. Today (the behaviour the pin records)

- `wrap-show-lock` (`events/show_lock.clj:229-247`) refuses `blocked-events` (`:34-108`): among them `:vibe/clear-control` (`:48`), `:zone-map/clear-control` (`:72`), `:pattern-pads/clear-control` (`:98`) and every undo (`:42`).
- It lets through every `:input/*` event: `:input/start-learn` and `:input/learn-captured` (so a capture under the lock moves HIT's key: `press-captured`, `events/handlers/input.clj:539-583`), `:input/remove-trigger` (`:672-675`) and `:input/clear-cell-triggers` (`:677-687`).
- `locked-allows-performance-events-test` pins that a Start goes through (`test/laser_show/events/show_lock_test.clj:303-310`).

## 2. The contract

Under SHOW LOCK, **a control that plays something keeps playing it until you say otherwise.** In data: let `diff` be the keys whose binding a capture would change (p1's `controls/learn-change`, its `:restore`/`:expect`); the capture **asks** when some key of `diff` had a binding before (a value in `:restore`), and binds at once otherwise.

| Lock | Event | State before | Result |
|---|---|---|---|
| on | `:input/start-learn` for HIT | any | the attempt begins, as today (the pin at `show_lock_test.clj:303-310` stays) |
| on | `:input/learn-captured` N53 for Cue B3 | N53 free, B3 without controls | binds `{N53 B3}` at once; `:last` written; one undo step "Learn Control" |
| on | `:input/learn-captured` N48 for Cue B3 | `{N48 HIT}` | binds nothing; the attempt is over; `[:ui :input-learn :question]` = the example below; the bar asks |
| on | `:input/learn-captured` N48 for HIT | `{J HIT}` | asks: "HIT's control is Key J. Move it to MIDI Ch 1 Note 48?" |
| on | `:input/learn-captured` N53 for Cue B3 (Learn replaces, ★1) | `{N50 B3}` | asks: "Cue B3's control is MIDI Ch 1 Note 50. Replace it with MIDI Ch 1 Note 53?" |
| on | fader capture CC 7 for Fader 1 | macro `{[:midi 0 8] :slider-1}` | asks: "Fader 1's control is MIDI Ch 1 CC 8. Move it to MIDI Ch 1 CC 7?" |
| on | `:input/answer-learn {:answer :move}` | the question's `:was` still at its key | writes what the unlocked capture would have (same `:last`, same undo step); Learn all goes on to its next step |
| on | `:input/answer-learn {:answer :move}` | the key changed since | binds nothing; the bar: "Nothing learned: MIDI Ch 1 Note 48 has changed since" |
| on | `:input/answer-learn {:answer :keep}` | a question | the same target waits again, as a new attempt (the Learn all refusal pattern, `input.clj:563-566`) |
| on | `:input/answer-learn {:answer :dismiss}` | a question, or its 30-s timer | the question goes; nothing waits |
| on | `:input/undo-learned` | `:last` of a learn | goes through (not blocked): it puts back only what that learn changed (LV-12) |
| on | `:input/remove-trigger`, `:input/clear-cell-triggers` | any | refused, as `:vibe/clear-control` is: "Show lock is on: Remove Control refused. Unlock it on the Perform tab" |
| on | `:input/map-mode-on` | any | refused: "Show lock is on: Map Controls refused…" |
| off → on | `:vibe/set-show-lock {:locked? true}` | Map mode on, a `:map` attempt waiting | Map mode off and its attempt over, in the same state (`input/end-map-mode`) |
| on | MIDI off, Disconnect, Disconnect All, the channel filter, Stop Server, keyboard or gamepad off | any | go through, as today: they silence a runaway controller |
| off | any of the above | any | exactly as p1–p3 (no question, no refusal) |

The question, as state:

```clojure
[:ui :input-learn :question]
{:id #uuid "…"                    ; the caught attempt's :learn-id
 :document-id #uuid "…"
 :control {:source :midi :channel 0 :note 48}
 :target-action {:type :trigger-cue :target [2 1]}
 :was {:type :vibe :role :hit}     ; what the control plays (nil for a move or replace)
 :dropped []                       ; the target's controls a Move would take away
 :wizard nil                       ; Learn all's :queue/:done, to go on after a Move
 :restore {…} :expect {…}}         ; the change a Move would make, and what it expects to find
```

Its words (the learn bar, `#learn-bar-question`, in the lock's colour):

```
SHOW LOCK  MIDI Ch 1 Note 48 plays HIT. Move it to Cue B3 · Pulse square?     [Move it]  [Keep it on HIT]  [✕]
SHOW LOCK  HIT's control is Key J. Move it to MIDI Ch 1 Note 48?               [Move it]  [Keep Key J]      [✕]
```

`[:ui :input-learn :question]` goes with an answer, a new learn (`begin-learn`), Map mode off, New or Open (`reset-session`, `state/persistent.clj:322`), and its timer: a `:dispatch-later` of `:input/answer-learn {:answer :dismiss}` after `learn/deadline-ms` (`input/learn.clj:25-27`). Unlocking while it waits leaves it to be answered.

**Where it is decided.** In `press-captured` and `fader-captured` (they read `show-lock/locked?`, `show_lock.clj:187-190`), not in `wrap-show-lock`: a refused capture must end its attempt or begin the next with a fresh id and listener (`wrap-learn-lifetime`, `input.clj:640-664`), which the wrapper can't; refusing there would leave an attempt with no listener. `:input/answer-learn` joins `learn-starts` (`events/core.clj:903-907`) for its `:keep`. `blocked-events` gains `:input/remove-trigger`, `:input/clear-cell-triggers` and `:input/map-mode-on`, and `event-descriptions` (`events/handlers/history.clj:242-356`) names them "Remove Control", "Clear Controls", "Map Controls" so the refusal reads as words (`show-lock/refused-text`, `show_lock.clj:174-178`).

## 3. The pin, committed before the change

On `controls-map/p5`, the first commit adds `laser-show.events.show-lock-test/learn-under-the-lock-today-test`, green on the tree as it is (p1–p3 merged):
- a capture of HIT's key N48 for Cue B3 under the lock binds `{N48 B3}` and writes `:last`;
- `:input/remove-trigger` and `:input/clear-cell-triggers` change the trigger map under the lock;
- `:input/map-mode-on` turns Map mode on under the lock;
- `:input/undo-learned` puts N48 back under the lock;
- MIDI off, Disconnect All and Stop Server change their state under the lock.

Each later commit flips one of these expectations on purpose, and its message names the row of §2 it implements. The last two bullets never flip. No test is deleted; no tolerance or seed count changes.

## 4. Version and trailer

No version goes up: nothing saved or public changes. Each commit that changes `show_lock.clj` or the locked capture carries `Safety-reviewed: <reason>` (the show lock is safety in the planning guide), naming ★3's answer.

## 5. Tests (all in `laser-show.events.show-lock-test` unless named)

- `learn-under-the-lock-today-test` (the pin, §3), then edited row by row.
- `locked-learn-binds-a-free-control-at-once-test`
- `locked-learn-asks-before-taking-a-control-test` (a steal, a move, a replace, a fader)
- `locked-answer-moves-only-what-it-asked-about-test` (`:move` with the key unchanged and changed since; Learn all goes on)
- `locked-answer-keep-waits-again-test`, `locked-question-expires-test`
- `locked-refuses-remove-and-clear-controls-test`, `locked-refuses-map-mode-test`
- `locked-learn-can-be-undone-test` (LV-12)
- `locking-ends-map-mode-test`
- `locked-device-switches-go-through-test`
- `blocked-events-name-real-events-test` (existing, `show_lock_test.clj:346`) and `locked-allows-performance-events-test` (`:270-315`) stay green unchanged.
- `laser-show.ui-test.learn-bar-test/locked-learn-asks-in-the-bar-test`: lock on Perform, learn B3, note-on 48 (HIT's): `#learn-bar-question` shows; Keep it waits again; Move it binds; Undo puts it back.
