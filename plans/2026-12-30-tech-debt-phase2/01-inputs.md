# Input settings, reconnecting, and what New and Open reset

**Status:** Ready (2026-12-30)   **Last verified against:** `b24dbffcf`
**Depends on:** none   **Supersedes:** none   **Related findings:** tech-debt-sweep 04 F4, F5, F6; 03 #4; 08 #4, #5, #8

## Start here

Nothing is built. **Next is P1.** Paths are under `src/laser_show/` unless they start with `test/`. No `verify-*.md` checked these findings, so each was read again at the commit above. All hold, with three corrections:

- **04 F4 says the OSC switch in Settings must learn to show a failed start.** It already does: the button reads `:server-running?` (`views/components/osc_settings.clj:80`).
- **04 F6's second copy of "saved over default"** (`domains/loaded-value`, `persistent/loaded-key`) has no bug behind it: the only `:merge-defaults?` row `loaded-value` serves is `[:rig]`, which holds no nested map. Left out.
- **08 #5's worker-side "wanted" set isn't needed.** Once P1 is in, `[:config]` says what should be open. A second record would be the debt P1 removes.

| Phase | What | Size | Needs |
|---|---|---|---|
| P1 | Input settings live only in `[:config]` | M | – |
| P2 | `[:config :tempo-source]` replaces two switches | S | P1 |
| P3 | MIDI, OSC and LTC open whatever `[:config]` names and isn't open | M | P1 |
| P4 | Undo's restore reads `document-paths` | S | – |
| P5 | Each session field declares what New and Open do to it | M | – |

## 1. Current behaviour and root cause

- **Settings (P1).** MIDI's and OSC's switches, port, filter and mappings, Link's four settings, and the gamepad's and keyboard's switches are in `[:config …]` (saved) and again in `[:backend …]` ("live"), each with two defaults (`state/domains.clj:239-251`, `:385-405`). Three writers keep them equal: `with-setting` and `with-saved` (`events/handlers/input.clj:26`, `:36`) and `set-link-setting` (`events/handlers/timing.clj:99`). Two start-up copies do too: `with-live-settings` (`state/persistent.clj:418`) and `handle-sync` (`input.clj:252`), with separate bad-value rules. `[:backend]` held the switches before settings were saved, and saving added a copy.
- **Tempo (P2).** `[:config :link :sync-enabled?]` and `[:config :midi :clock-follow?]` are two switches for one choice. Each setter turns the other off (`timing.clj:104`, `:161`), and `midi-clock/followed?` (`input/midi_clock.clj:158`) still guards against both.
- **Reconnecting (P3).** `input/devices.clj` runs commands and remembers what should be open only for a MIDI input pulled out while running (`:pulled`, `:26`). A saved pad that is absent at launch waits for the next launch. A busy OSC port gets one try. A lost LTC input needs Refresh.
- **Undo (P4).** `restore-document` (`state/history.clj:261`) names every root and four grid keys by hand, though `document-paths` (`domains.clj:485`) is "the one place one is named". A new saved grid key would be captured and saved, and Undo wouldn't bring it back.
- **New and Open (P5).** `reset-session` (`persistent.clj:247`) lists about 20 paths. Nothing ties a new field to it. `[:ui :preview-zone-selector-open]` leaks today. `[:effects :selected-cell]` and `[:ui :projector-effect-ui-state]` are reset but declared nowhere.

## 2. What the user would notice

| Phase | Before | After |
|---|---|---|
| P1, P2, P4 | – | Nothing |
| P3 | A saved MIDI input absent at launch: an error notice and a kept error row, and no try until the next launch | A warning row, and it connects within about 3 s of being plugged in |
| P3 | A saved MIDI input another program holds at launch: the same | "Couldn't open it: trying again", and it connects when it is free |
| P3 | **Start Server** on a busy port: an error, and OSC is saved as off | The same error, OSC stays on, the button reads **Stop Server**, and it listens when the port is free or after another port is typed |
| P3 | LTC's interface unplugged, or absent at launch: "press Refresh" | It opens again by itself |
| P5 | A preview cell's zone picker stays open through New and Open | It closes |

CDJ and Link still don't retry: the owner dropped the CDJ retry plan, and nobody asked for Link's.

## 3. P1 · Settings live once

- **`[:config]` holds every choice; `[:backend]` holds only what a device reports.** These go from `domains.clj`: `[:backend :input :midi]`'s `:enabled? :channel-filter`; `[:backend :input :osc]`'s `:enabled? :port :address-mappings`; `[:backend :input :gamepad]` and `:keyboard`; `[:backend :link]`'s `:auto-connect? :sync-enabled? :beat-sync? :latency-ms`.
- **NEW `input.status/clean-settings [config defaults]`** (existing namespace, already required by `persistent.clj`): config with each bad input value at its default. The predicates move here from `input.clj:190-245` (`port?`, `channel?`, `mapping?` …); the handlers call them. `apply-settings` (`persistent.clj:431`) calls it, and `live-switches`, `with-live-settings`, `saved-midi` and `saved-osc` go.
- **`handle-sync`** only asks for what is missing: saved inputs not connected, and OSC when on and not listening on its port. Its `:trigger/retire` goes, since only `app/start!` sends `:input/sync` (`app.clj:289`) and nothing is held then.
- **Readers to move:** `input/devices.clj:74`, `:177`; `input/link.clj:99`, `:210`; `input/learn_attempt.clj:46-49`; `state/extractors.clj:160`; `app.clj:299`; `views/key_triggers.clj:42`; `subs/input.clj` (`midi-config`, `osc-config`, `link-status` merge both halves, as `djlink-status` does; `gamepad-enabled?`); `subs/status.clj:32`; `timing.clj:174`, `:301`; the `:address`es in `midi_settings`, `gamepad_settings` and `keyboard_settings`.
- **`handle-osc-started`** keeps its rule until P3: a failed hand Start saves off, and a failed start-up leaves it on.

| settings.edn | `[:config]` after `apply-settings` |
|---|---|
| `{:osc {:port 70000 :enabled? true}}` | `:osc {:enabled? true :port 9000 :address-mappings {}}` |
| `{:midi {:channel-filter #{99} :enabled? "yes"}}` | `:channel-filter nil`, `:enabled? true` |
| `{:link {:latency-ms 1e300 :beat-sync? nil}}` | `:latency-ms 500`, `:beat-sync? true` |
| `{:osc {:address-mappings {"/a" {:type :note :note 1} "/b" 5}}}` | only `"/a"` |

**Tests.** `settings-file-test/link-gamepad-and-keyboard-settings-contract-test` reads `[:config]` and gains the MIDI and OSC rows of `controller-setup-test/sync-leaves-out-a-saved-value-settings-couldnt-make-test`, which goes. `settings-changes-are-kept-live-and-saved-test` drops its live half. `open-sweep-test`, `trigger-walk-test`, `timing-handlers-link-test`, `link-test`, `devices-test` and `ui-test.settings-test` only change paths. No new test.
**Could go wrong:** a reader left on the old path reads nil, which for `midi-enabled?` and Align beats means "on". Finish with a grep for each removed key under `:backend` in `src/` and `test/`.

## 4. P2 · One tempo source

- **`[:config :tempo-source]`:** `:manual` (default), `:link` or `:midi-clock`; machine-owned, so it joins `machine-config-keys` (`domains.clj:481`). `clean-settings` turns anything else into `:manual`. `:sync-enabled?` and `:clock-follow?` go.
- **NEW `extractors/tempo-source`:** what sets the BPM *now*: `:link` only while `:link-enabled?`. `tempo-followed?` is "not `:manual`". `link-sync-enabled?`, `following-midi-clock?` and `midi-clock/followed?` go; their callers compare (`input/link.clj:35`, `:98`; `services/show_clock.clj:232`; `timing.clj:123`; `midi_clock.clj:163`).
- **NEW private `with-tempo-source [state source on?]`** in `timing.clj`, used by the three existing events. On sets the source. Off sets `:manual` only when that source is the one chosen.
- **HIT's tap** (`vibes/engine.clj:232`) asks `tempo-followed?`, so with MIDI Clock followed it no longer sends a tap the handler drops.
- The two checkboxes stay where they are and show the choice, not what is in effect.

| Chosen | Event | Then chosen | In effect (Link on / off) |
|---|---|---|---|
| `:midi-clock` | Sync BPM from Link, on | `:link` | `:link` / `:manual` |
| `:link` | Follow MIDI Clock, on | `:midi-clock` | `:midi-clock` / `:midi-clock` |
| `:midi-clock` | Sync BPM from Link, off | `:midi-clock` | `:midi-clock` / `:midi-clock` |
| `:link` | Sync BPM from Link, off | `:manual` | `:manual` / `:manual` |

**Tests.** The table goes into `timing-handlers-test/clock-follow-and-link-sync-exclude-each-other-test`. `vibes.engine-test`'s "HIT while Link sync is on" check (`:83`) gains a MIDI Clock case. `ui-test.midi-clock-settings-test` and `views.toolbar-test` change paths.

## 5. P3 · Devices open what the settings name

**The rule:** what should be open is `[:config :midi :devices]`, OSC's `:port` while `:enabled?`, and the LTC line while `:source` is `:ltc`. Every `plug-check-ms` (3 s) the worker opens what is named and not open. It never closes a device because `[:config]` doesn't name it: Disconnect, Stop and a new source do that, as now.

- **`input/devices.clj`:** `check-plugs!` becomes `check-devices!`, scheduled once by the first request. It reads `[:config]` through `state/get-raw-state`, as the MIDI handlers do. A pass with nothing open or named lists nothing. `:pulled`, `connect-saved!`, `not-found` and `watch-plugs!` go. `:refused` becomes `:failed`, a set of `[:midi name]`, `[:osc port]` and `[:ltc line]`: a failure is logged and reported when it enters the set, and leaves it on success or when no longer named.
- **LTC:** a pass first lists the inputs, and opens the line only when the device is there with that channel. Clearing up a reader that died by itself must keep the level `:lost`, so `ltc/silent!` moves out of `stop-ltc!` (`:200`) to the deliberate closes: close, release, and opening another line.
- **NEW effect `:input/check-devices {}`** (op `:check`) runs a pass now. `:input/sync` returns only that. `:timecode/sync` goes, with its dispatch (`app.clj:291`).
- **NEW event `:input/devices-checked`** replaces `:input/midi-plugged`. It is sent only on a change, plus once for the first pass. It needs no request id: the worker sends its reports in order, and each is what was open then. It never writes `[:config]`.

```clojure
{:event/type :input/devices-checked
 :midi {:gone ["Pad"] :connected-devices #{"Keys"} :available-devices ["Keys"]}
 :osc  {:server-running? true :port 9000}            ; or {:server-running? false :port 9000 :error "Could not listen …"}
 :ltc  {:device "USB Audio" :channel 0}}             ; or {:device nil :channel 0 :error "…"}; only the devices that changed
```

- **Handlers (`input.clj`).** OSC Start writes `:enabled? true` at the press, and a failure leaves it. `:save?` goes everywhere: a MIDI answer adds what is connected to the saved names. This is safe because Disconnect removes the name before its request goes out, and an older request's answer is ignored. A Connect by hand that fails is still neither saved nor retried.
- **Missing inputs are derived:** saved names less `:connected-devices`, once `:available-devices` is a list. Its default becomes nil, "not listed yet", so no row flashes at launch. `:pulled-devices` goes from state, `problems/midi-rows` (`status/problems.clj:85`) and `midi_settings.clj:37`.
- **Words:** the MIDI row "MIDI input X isn't connected: it connects when it is back"; OSC's status "Waiting for port 9000" when on and not listening; LTC's "Input lost: opens when it is back"; `words/listen-failure` ends "Close it or pick another port in Settings: the app keeps trying".
- **Docs:** README § Input System (the MIDI bullet and "At the next start…"); manual check H31 gains "launch with the pad out, then plug it in" and "unplug the LTC interface and plug it back".

| `[:config]` names | Open | Listed | The pass |
|---|---|---|---|
| Pad | – | Keys | Nothing opens; no report after the first |
| Pad | – | Keys, Pad | Opens Pad and reports |
| Pad | Pad | Keys | Closes Pad; reports `:gone ["Pad"]`, whose holds are let go of |
| – (Disconnected) | – | Pad | Nothing |
| OSC on, 9000 | server on 9000 | – | Nothing |
| OSC on, 9000, busy | – | – | Tries; logs and reports the first time only |
| OSC on, port now 9100 | – | – | Tries 9100; a new failure is reported |
| LTC "USB Audio" | reader dead | not there | Clears up; the level stays `:lost` |
| LTC "USB Audio" | – | there | Opens and reports |

**Tests.**
- `devices-test/a-pulled-input-is-closed-and-one-back-connects-again-test` and `an-input-back-that-wont-open-is-logged-once-test` write the names to `[:config]`. The first gains "absent at the first pass, then listed".
- `osc-start-failure-shows-a-notice-test` gains "the port comes free: it listens, and the failure was logged once". `an-unplugged-ltc-input-reads-lost-and-reopens-test` reopens without a request, and still reads `:lost` after a pass that found nothing.
- `ltc-lifecycle-walk-test` gains a `:check` step; the integrator sweeps it at 200 seeds.
- `trigger-walk-test`, `triggers-test`, `problems-test`, `midi-settings-test`, `osc-settings-test` and `controller-setup-test` take the new shapes. `sync-applies-the-saved-setup-test` and `timecode-handlers-test/sync-after-open-reopens-the-saved-line-test` go, once the pass's cases above are in `devices-test`.

**Could go wrong:** listing audio inputs every 3 s while LTC's is missing holds up the worker's other requests. Its cost is *unverified*. If H31 shows it, give LTC a longer interval.

## 6. P4 · Undo's restore reads the table

- `document-paths`' show `[:config]` row gets `:prefs #{:preview :cue}`: saved and unsaved, but not undone. `history/prefs-config-keys` (`history.clj:28`) goes, and its three readers take the row's.
- `restore-document` folds over the `:undo?` rows of one-key paths: a `:whole` row replaces the root, and a row with keys sets each one except `:prefs`. The `[:chains …]` rows stay one step, `graft-live-chains`, then `grid/keep-empty`.

**Tests.** `document-paths-test/undoable-and-unsaved-test` gains one assertion for each row: after `restore-document`, an undoable path is back as it was, and any other keeps the edit. *Ran* on today's code: all 19 rows tried hold, so it pins the refactor. `history-test` and `history-walk-test` don't change.

## 7. P5 · Each field declares what New and Open do

`register-domain!` (`state/core.clj:129`) takes a map after the docstring. It throws when the namespace loads if `:on-open` is missing or unknown, or if a `:by-field` domain has a field without one.

```clojure
(register-domain! :vibe-runtime "…" {:on-open :reset}
  {:current {:default nil :doc "…"}
   :estop?  {:default false :on-open :keep :doc "…"}})
(register-domain! :ui "…" {:on-open :by-field}
  {:notice  {:default nil :on-open :reset :doc "…"}
   :shows   {:default {…} :on-open [:query :scope :sort] :doc "…"}})   ; a vector: the keys that stay
```

| Domain's `:on-open` | Domains | Fields that say otherwise, or each field |
|---|---|---|
| `:reset`: the initial map, undeclared keys gone | playback, trigger-runtime, list-ui, project, history, zone-group-ui, **NEW** effects (`:selected-cell`) | – |
| `:reset` | vibe-runtime | keep: `:estop? :blackout? :latch-gen` |
| `:reset` | recording | keep: `:settings :next-seq` |
| `:document`: `document-paths` says | chains, config, projectors, virtual-projectors, zone-groups, rig | – |
| `:keep` | backend, rig-ui, rig-file, recent, settings-file | – |
| `:by-field` | timing | `:bpm` document; `:tap` keep |
| `:by-field` | grid | `:selected-cell` reset; the other four document |
| `:by-field` | projector-ui | reset: `:active-projector :active-virtual-projector :calibrating-projector-id :identify`; the rest keep |
| `:by-field` | ui | reset: `:notice :dialogs :timeline-editor :vibes :input-learn`, **NEW** `:projector-effect-ui-state`, and `:preview-zone-selector-open` (the fix). `:shows` `[:query :scope :sort]`. `:browser` `[:expanded :listings :pending :request]`. The rest keep |

This is today's behaviour but for the fix: a probe marked every field and opened the default show.

- **`state/core.clj`:** the registry keeps `{:on-open :fields}`; `build-initial-state-from-domains` takes the defaults from it; NEW public `domain-specs` returns it.
- **`persistent/reset-session`** folds over it, then calls `begin-document`. A kept field that state lacks gets its default. `clear-input-holds` goes.
- **Docs:** a `:doc` that only repeats the declaration ("New and Open reset it") loses those words.

**With `state-schema/plan`** (proposed; nothing of it is built here). Its `:schema` sits beside `:default`, `:doc` and `:on-open` in the same field map, and the two never read each other. Its P1 step 1 also makes the registry keep the field specs: whichever lands first does it. Its P2 wants a fourth argument for domains keyed by id (`:key`, `:value`): those keys go in this map. Its closed maps are what will catch an undeclared key like the two found here, so this plan adds no check for one. Landing P1 to P3 before it writes schemas for `config` and `backend` saves writing them twice.

**Tests.** `persistent-test/session-reset-clears-transient-ui-and-pulses-test` becomes the table above as literal rows, each checked through New and Open. The other reset tests stay as they are, above all `session-reset-clears-vibe-runtime-test` (BLACKOUT) and `open-and-new-stop-the-test-pattern-test`. NEW `state.core-test/a-session-field-must-say-what-open-does-test`: the two throws.
**Could go wrong:** E-STOP or BLACKOUT resetting on Open. Both are rows in the table; `persistent-test` has no `:estop?` row today.

## 8. State placement

| Key | Lives in | Written by | Undo / unsaved? |
|---|---|---|---|
| `[:config :midi]`, `:osc`, `:link`, `:gamepad`, `:keyboard` | settings.edn | their handlers | no / no |
| `[:config :tempo-source]` **NEW** | settings.edn | `with-tempo-source` | no / no |
| `[:backend :input …]`, `[:backend :link]` | session; device facts only | the devices' answers | no / no |
| `:failed`, the open devices | `devices/!registry` | the device worker | – |
| `[:effects :selected-cell]` | session, now declared | as today | no / no |

## 9. Left out

- **A worker-side wanted set** (above), and **a Link or CDJ retry**.
- **Moving `[:effects :selected-cell]` beside the cue grid's:** five sites and nine test lines for a name.
- **One merge function** for saved over default (above).
- **`:styles`**, merged in by hand in `build-initial-state`: one dev key, which New and Open leave.
- **Refactor, not replace** (rule 12) throughout.

## 10. Safety, lane and shared files

**Safety stage: none** of its files or functions. P5 decides whether E-STOP, BLACKOUT and the test pattern outlive Open, so its reviewer checks those rows first.

One lane, `tech-debt-phase2/inputs`, in order: P1, P2, P3 and P5 all edit `state/domains.clj`. **Owns** `input/{status,devices,link,midi_clock,learn_attempt,ltc}.clj`, `events/handlers/{input,timing,timecode}.clj`, `subs/input.clj`, the MIDI, OSC, MIDI Clock, Link, timecode, gamepad and keyboard cards, `state/core.clj`, and their tests.

| Shared file | Mine | Also |
|---|---|---|
| `state/domains.clj` | Input, Link and config fields; every `register-domain!`; the `:prefs` column | 02 (dialog defaults, `:list-ui` doc), 05 (three docs), `state-schema/plan` |
| `state/persistent.clj` | `apply-settings`, `reset-session` | 03 (`write-project!`) |
| `state/history.clj` | `restore-document`, prefs | 02 (labels, in the handlers' `history.clj`) |
| `events/core.clj` | One effect key (`:836`) | 03 (file effects) |
| `status/words.clj` | `listen-failure` | 03 (the rest) |
| `status/problems.clj`, `subs/status.clj` | `midi-rows`, `select-midi` | – |
| `vibes/engine.clj`, `services/show_clock.clj`, `views/key_triggers.clj`, `app.clj` | One to three lines each | – |

No questions for the owner. The one choice to confirm in review is § 2's third row: a Start that fails leaves OSC on.
