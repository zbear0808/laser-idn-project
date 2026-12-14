# Alpha safety gaps: contract

**Status:** Proposed (2026-12-13)   **Last verified against:** ae55a75c

This is the frozen half of [00-plan.md](00-plan.md): the data shapes, the wire order, and the tables each phase's tests assert. Paths are under `src/laser_show/` unless they start with `test/` or `docs/`. No saved file, no add-on API and no IDN byte layout changes. P3 changes only *which* messages go out and in what order, using IDN messages the app already sends.

## §0 Pins committed before each change

| Phase | Pin (green on the phase's base) | Changed in the phase's commit? |
|---|---|---|
| P1 | `laser-show.ui-test.dialogs-test/question-dialogs-keep-enter-and-escape-test` (a plain confirm: Enter confirms on macOS) | no: plain questions keep it |
| P3 | `laser-show.backend.engine-wire-test/stop-sends-close-pair-then-silence-test` (`test/laser_show/backend/engine_wire_test.clj:140-149`) | **yes**: renamed, with the 3 empty frames before the close pair (§3.1) |
| P3 | `laser-show.backend.engine-wire-test/idle-provider-sends-empty-frames-test` (`:128-138`): an empty frame is a frame message with 0 samples | no: the tail's frames are these |
| P5 | `laser-show.backend.multi-engine-test/blackout-hides-the-test-pattern-test` and the safety pins in that namespace | no |
| P7 | `laser-show.renderer-wiring-test` (all of it) | no: `create-app` must mount the same renderer |

## §1 The question window (P1)

The confirm data, `[:ui :dialogs :confirm]`:

```clojure
;; guard/ask, today plus :safety?
{:open? true
 :title "Allow light in a larger area?"
 :message "Fake 1 is on. Light can reach places it couldn't before."
 :confirm-label "Allow"
 :confirm-event {:event/type :projectors/set-safety-coordinate … :confirmed? true :review-id 7}
 :safety-review {:id 7 :geometry 3 :intent {…}}
 :safety? true}

;; a plain question: no :safety?, as today
{:open? true :title "Rename A1?" :confirm-event {…}}
```

`confirm/buttons` (**NEW**, pure) → `[cancel-desc ok-desc]`:

| Input | Cancel desc | OK desc |
|---|---|---|
| `{}` | `{:id "confirm-cancel" :cancel-button true}` | `{:id "confirm-ok" :text "OK" :default-button true :style-class ["button-primary"]}` |
| `{:safety? true :confirm-label "Allow"}` | `{:id "confirm-cancel" :cancel-button true :default-button true}` | `{:id "confirm-ok" :text "Allow" :style-class ["button-primary"]}` (no `:default-button`) |
| `{:danger? true :confirm-label "Remove"}` (Q1 A) | `{:cancel-button true}` | `{:text "Remove" :default-button true :style-class ["button-danger"]}` |
| `{:safety? true :danger? true}` | default is Cancel | `["button-danger"]`, not default |

The keys on a safety question:

| Key | Result |
|---|---|
| Enter (any OS) | Cancel: `:ui/close-dialog` with its `:review-id` |
| Esc | Cancel |
| Space (first focus) | Cancel |
| Tab, then Space | Allow |
| a click on Allow | Allow |

## §2 The laser-safety notice (P2)

### §2.1 State and events
```clojure
[:ui :dialogs :hazard] {:open? false}          ; domains default
{:event/type :help/laser-safety}                ; → {:state (assoc-in state [:ui :dialogs :hazard :open?] true)}
{:event/type :ui/close-dialog :dialog-id :hazard} ; "I understand"
{:event/type :file/exit}                        ; "Quit", and the window's close box
```
`app/start!` dispatches `:help/laser-safety` once, after `create-app`. `start-test!` never does. The window is application-modal, so nothing else in the app can be clicked until it's answered. Stream is off at start anyway (`state/domains.clj`, `[:backend :streaming :running?]` false).

| Key / button | Result |
|---|---|
| Enter | nothing (no default button) |
| Esc, the close box, Quit | `:file/exit` |
| I understand | closes; the app as today |

### §2.2 The text (`hazard/notice`, README § Laser safety, the release notes' first section; Q3 ★)

> **Lasers can blind people and start fires.** This is alpha software. It is not a safety system and has no audience-scanning safety: it does not calculate exposure limits, detect a stopped or slow beam, or know where your scanners really point. Its safety zone clips only what it sends.
>
> Use a projector with a hardware interlock, an emergency stop within reach, and scan-fail protection. Start at low power with a beam stop, and leave a margin around every zone. Stop streaming and BLACKOUT are software controls: if the app, the computer or the network stops, what the projector shows is up to the projector.
>
> Never scan an audience unless you are qualified and it is legal where you are (in the US it needs an FDA variance). Provided without warranty (GPL-3.0 §15–16); you are responsible for how you use it.

`docs-test/readme-carries-the-laser-safety-notice-test`: README's `## Laser safety` section, with its blank-line-separated paragraphs and `**` kept, equals `(str/join "\n\n" hazard/notice)`.

## §3 Dark before the close (P3)

### §3.1 What the DAC receives on Stream → Stop (IDN, fps 60)

| Today (`engine_wire_test.clj:140-149`) | After P3 |
|---|---|
| … lit frame n | … lit frame n |
| channel close (`:cmd channel-message :chunk-type void :close? true`) | frame message, 0 samples |
| Hello close (`:cmd close`) | frame message, 0 samples (≈16.7 ms later) |
| quiet | frame message, 0 samples (≈16.7 ms later) |
| | channel close |
| | Hello close |
| | quiet ≥ 300 ms |

The empty frame message is the one `idle-provider-sends-empty-frames-test` already pins (`:samples []`): no new bytes. The channel config rides with it when it's due, as on any frame (`idn/driver.clj:102-127`).

### §3.2 C-13 (NEW, `docs/OUTPUT_DRIVERS.md` §1.7)
> **C-13.** When a projector stops (Stream → Stop, it's turned off, the app quits), its streaming thread sends `[]` up to `DARK_FRAMES` = 3 times, one frame interval apart, before its `:close!`, so a lost close still leaves the DAC dark. There's no tail after a `{:reopen? true}` error (C-8), after a send that was still stuck when the app gave up waiting (C-4), for a session nothing was sent to, or after a tail send that throws. A device-paced driver's `:ready?` is asked before each, with a wait of at most one interval.

### §3.3 The recording driver's `:c-13`
At each `:close` of session s, it is a violation when all of these hold:
- s was opened and sent at least one frame;
- s didn't end by a `:reopen` outcome, had no call in flight at the close (`:in` empty), and its last send didn't throw;
- s's last 3 sends aren't all `[]`.

The shape it reports is `{:clause :c-13 :call :close :session s :what "closed after a lit frame with no dark tail"}`. A test that stops mid-tail on purpose lists `:c-13` in `:unchecked` with its reason, as the clause rules require (`recording_driver.clj:160-162`).

| Session's calls before `:close` | `:c-13`? |
|---|---|
| `send lit, send [], send [], send []` | ok |
| `send lit` | **violation** |
| `send lit, send {:reopen? true} throws` | ok (C-8) |
| `send lit (blocked, still in)` | ok (C-4) |
| none | ok |
| `send lit, send [] throws` | ok |

## §4 Stale and wake (P5, P6)

### §4.1 `show-time/stale? [snapshot now-ns now-wall-ms]`
```clojure
(stale? {:at-ns 1000000000 :engine-inputs {:wall-ms 50000}} 1016000000 50016)   ;=> false
(stale? {:at-ns 1000000000 :engine-inputs {:wall-ms 50000}} 1016000000 230016)  ;=> true   ; Mac asleep 3 min
(stale? {:at-ns 1000000000 :engine-inputs {:wall-ms 50000}} 1300000000 50300)   ;=> true   ; stalled clock, as today
(stale? {:at-ns 1000000000 :engine-inputs {:wall-ms 50000}} 1016000000 48000)   ;=> false  ; wall clock stepped back
(stale? {:at-ns 1000000000 :engine-inputs {}} 1016000000 50016)                 ;=> false  ; no wall-ms: nano age only
```
`STALE_MS` stays 250. `stalled`'s ex-data `:stale-ms` is the larger age.

### §4.2 `show-time/woke? [prev now]`, with `WAKE_GAP_MS` 5000
```clojure
(woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 16000000 :wall-ms 16})        ;=> false
(woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 16000000 :wall-ms 192000})    ;=> true
(woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 6000000000 :wall-ms 6000})    ;=> true
(woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 4900000000 :wall-ms 4900})    ;=> false
(woke? nil {:nano-ns 0 :wall-ms 0})                                    ;=> false  ; first iteration
```

### §4.3 `show-clock/iteration [prev now state]` → `{:tick? :dispatch :waiting?}` (NEW, pure)
| Input | Output |
|---|---|
| not woke | `{:tick? true}` |
| woke, `[:backend :streaming :running?]` true, BLACKOUT off | `{:tick? false :waiting? true :dispatch {:event/type :vibe/blackout-on :reason :wake :gap-ms 192000}}` |
| waiting, BLACKOUT still off | `{:tick? false :waiting? true}` (no second dispatch) |
| waiting, BLACKOUT now on, or streaming off | `{:tick? true}` |
| woke, streaming off | `{:tick? true}` |

The notice for a `:reason :wake` BLACKOUT: `{:level :warning :text "The computer was asleep for 3 min 12 s: BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back."}`. A gap under a minute reads "for 7 s".

## §5 The kill latch (P7)

### §5.1 API (`laser-show.backend.dark-latch`, NEW)
```clojure
(engaged?)        ;=> boolean
(generation)      ;=> long, bumped by every engage!
(engage!)         ;=> the new generation; sets engaged
(release! g)      ;=> true when it released: only if (= g (generation)) at the moment of release
(engages? state event) ;=> boolean, pure (00-plan.md §7.4)
(stamps? event)        ;=> boolean, pure
```
`events/latching` stamps `::dark-latch/gen` **before** it engages, so an event that both stamps and engages can't exist: no row in §7.4 has both.

### §5.2 Sequences
| Sequence (threads) | Latch after |
|---|---|
| FX: press BLACKOUT (engage, gen 4) → event thread hung → provider sends `[]` | engaged, at once |
| hold 1 s, release R stamped gen 4 → R's handler: BLACKOUT off, `{:output/release-dark-latch {:gen 4}}` | released |
| release R stamped gen 4 queued → FX: press again (engage, gen 5) → R handled: release gen 4 | **engaged** (gen 5 ≠ 4) → then the press is handled: BLACKOUT on |
| Stop streaming (engage, gen 6) → Stream (stamped gen 6) → handled: release gen 6 | released |
| MIDI note bound to BLACKOUT on the MIDI thread → `:trigger/input` press (engage) | engaged, before the event thread |
| `start!` / `start-test!` | released |

### §5.3 The provider
```clojure
;; multi_engine create-projector-frame-provider, first thing each call:
(if (dark-latch/engaged?) (with-meta [] {:latched? true}) …today…)
```
The frame then goes through the sanitizer and `send-frame!` as any `[]` does (C-1, C-2). The test pattern, Identify and the show are all dark while it's engaged.
