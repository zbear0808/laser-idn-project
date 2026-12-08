# 13 Feature hunt: events, subs and state keys

**Status:** Review (2026-12-08)   **Read at:** `950c4b1b` (master `ac381033` + plans), branch `consolidation-review/review`
**Lens:** the 25 handled-but-unsent events (`10-dead-events.md`), sent-but-unhandled events, the 14 dead subs (02 F6, `10-dead-state-subs.md`), and `defstate` keys that nothing reads or nothing writes (02 F10).
**Method.** *Ran* `/tmp/feat13/keys.clj` (reads `state/domains.clj`'s 26 `defstate` forms: 130 top-level keys) and `/tmp/feat13/count.py` (counts each key's uses in `src/` and `dev/` outside `domains.clj`). Then I *Ran* rg on each nested key with 0–3 uses, and on every `[:config …]` slot. I *Ran* `git log -S` for the history. I *Read* the views that send `:input/*`, `:help/*` and `:file/*` events. I *Read* `rg` hits in `plans/` and `docs/`. I ran no tests and no app.

## 1. Summary

- **One more feature is half built, besides the gamepad switch:** saving the controller setup.
  - The show file saves `[:config :midi]` and `[:config :osc]` (`domains.clj:306-309`, all of `[:config]` goes into the save at `persistent.clj:72`), but nothing in `src/` reads or writes them.
  - The live settings sit at `[:backend :input …]` and are never saved, so MIDI, OSC and the keyboard switch reset at every launch.
  - UX IN-4 (High) asks for this, and improvement-review decision 19 (★ the show's `[:config :midi]`/`[:config :osc]`) names these exact slots. **Don't delete them.**
- **One deletion in the plan would break a shipped menu item.** Help > **Save State Debug…** is shown in every build, not only in dev mode (`views/components/title_bar.clj:209-213`). It reaches `state.core/save-state-debug!` through `resolve` (`events/handlers/menu.clj:443-447`). `10-dead-state-subs.md` says only `dev/user.clj` reaches it, and its "move to dev/user.clj" would leave the menu calling nil.
- **Everything else is replaced or dead.** That covers the other 24 events, all 14 subs (each one's UI reads the whole config map instead), the F10 keys, and the owner's two named examples (§ 4).

## 2. Table

| # | Candidate | Verdict | Evidence | Effort |
|---|---|---|---|---|
| 1 | `:input/gamepad-enable`/`-disable` | **finish** | `10-dead-events.md` row 4; lane `consolidation/gamepad-switch` is building it | S (in flight) |
| 2 | Controller setup kept across restarts: `[:config :midi] {:enabled? :device}`, `[:config :osc] {:enabled? :port 8000}` | **finish** | *Ran* rg `config :midi`, `config :osc`: no reader or writer apart from `persistent.clj:408` `machine-config-keys`, which resets them in the exported default show. The live port default is 9000 (`domains.clj:570`), not 8000. UX `06-input-mapping.md:91-105` IN-4; § "3. Setup that survives a restart" `:277-288`; improvement-review decision 19 | M |
| 3 | `[:config :window :width/:height]`: read with a default (`views/root.clj:234-235`), never written | finish with #2, or dead | *Ran* rg: nothing writes the size, so the window always opens at 1200×800. No plan asks for this. It belongs in the same machine-settings home as #2 | S |
| 4 | `save-state-debug!` | **live, keep** | Help > Save State Debug… (`title_bar.clj:211-213`) → `:help/save-state-debug` → `menu.clj:447` `(resolve 'laser-show.state.core/save-state-debug!)` | 0 |
| 5 | `:preset/apply` (sent by trigger action `:apply-preset`, `handlers/triggers.clj:119-120`, routed nowhere) | dead | No preset domain exists. `:ui :selected-preset` (`domains.clj:174`) has no reader since `181c01b2`. Decision 17 ★ drops it with a notice | S |
| 6 | `[:triggers :definitions]`, `definition-action` (`triggers/bindings.clj:30-38`), `:trigger/fire`, `subs/trigger-definitions` | superseded | Nothing writes the key (*Ran* rg). Learned bindings in `[:config :input :trigger-map]` replaced it. Already planned in 05 QW5 and `tech-debt/03-input-mapper.md:256` | S |
| 7 | `[:backend :logging]`, `default-log-path` | superseded | `backend/packet_logger.clj` was deleted in `63118597`. Help > IDN Stream Logging replaced it (`dev_config.clj:9`, `7572c205`), and `output-watch` covers dev use | S |
| 8 | `[:timing :beat-position :bar-position :last-beat-time :beats-elapsed]` | superseded | Last written in `63118597`. The show clock's `:beat-index` replaced them (`toolbar.clj:156`) | S |
| 9 | `[:backend :input :router]` | superseded | The router keeps its own atom (`input/router.clj:43`, `10-dead-input.md`) | S |
| 10 | `[:backend :input :midi :note-mappings/:cc-mappings]` | superseded | Only in the uncalled `input/midi.clj:196-197`. Learned bindings replaced them. OSC's `:address-mappings` is live (`osc.clj:136`) | S |
| 11 | `[:trigger-runtime :last-input-time]` | dead | Written only, at `handlers/triggers.clj:129`; nothing reads it. Part of 05 QW5 | S |
| 12 | `[:config :idn {:host :port}]` | superseded | Never read. Each laser now has its own host and port in the rig. It is saved, so remove it with `migration/retired-keys` | S |
| 13 | `[:config :grid {:cols :rows}]` | superseded | Never read; `[:grid :size]` replaced it. It is saved, so use `retired-keys` | S |
| 14 | `[:config :preview :show-labels?]`: read (`subs.clj:871-874`), never written | dead setting | No toggle has existed since `c9ef940c`, and no plan asks for one. Inline `true`, then `retired-keys` | S |
| 15 | `[:playback :resync-rate]`: read (`show_time.clj:248`), never written | dead setting | A constant kept in state that isn't saved (`cue_timing.clj:40`). No UI is planned for it | S |
| 16 | The 14 dead subs | superseded (11) or dead (3) | `midi-enabled?`, `midi-channel-filter` and `osc-port`: the cards read the whole map and their controls ship (`midi_settings.clj:86,127`, `osc_settings.clj:105`). `link-bpm`: shown through `link-status` (`link_settings.clj:76-80`, `toolbar.clj:186`). `trigger-runtime`: write-only runtime | — |
| 17 | The other 23 unsent events | as in `10-dead-events.md` | I re-checked the doubtful ones. `:shows/set-bpm`/`-tc-start`/`-info`: every field is editable in the table (`show_table.clj:54`). `:timeline/set-track-muted`: the M button. `:history/clear`: no UI was ever planned | — |
| 18 | The non-strict `load-from-zip` (`serialization.clj:202-221`) | superseded | File > Open reads through the strict reader (`persistent.clj:433`, `0c28982f`). It reads the same zips | S |
| 19 | File > Export | dead | It was a TODO stub that logged only, and it was removed in `81543135` ("go until they exist"). Save As ships (`title_bar.clj:76`). No plan asks for Export | — |

Undeclared domain, live (keep): the `[:debug …]` keys are written by `menu.clj:421,431` and read by `title_bar.clj:170-171`, but no `defstate` declares them.

## 3. Finish

- **#1 Gamepad switch.** Lane `gamepad-switch` is building it (D-8 ★). Once it lands, drop the pair from tech-debt/10 P0's delete list.
- **#2 (+#3) Controller setup that survives a restart.**
  - **On stage today:** after every launch, the operator has to Refresh/Connect the controller again, retype the channel filter, Start Server, Load Defaults again, and switch the keyboard off again.
  - **With this built:** the app reconnects the named MIDI inputs, applies the filter, starts OSC on the saved port with its mappings, and restores the keyboard and gamepad switches.
  - **Options:**
    - (a) ★ Decision 19: the show's `[:config :midi]`/`[:config :osc]`. The slots exist and are saved today. Fix the 8000/9000 port default. Launch, New and Open apply them through the device worker. **M**.
    - (b) A machine file beside `rig.edn` (the UX sketch; tier 2, a new saved file). Then `[:config :midi/:osc/:window]` go to `retired-keys`.
    - (c) Defer, and keep the slots.
  - Either way, the window size (#3) moves with it.

## 4. The owner's two examples

- **"The zip-importing code."** This is the non-strict `ZipInputStream` branch of `load-from-zip`. It isn't an import: it is the old, lenient project reader. File > Open has used the strict reader since `0c28982f`, on the same files. Rekordbox import (`rekordbox/`) ships separately. Delete it (02 F3).
- **"The save-file code."** Two candidates fit:
  - **File > Export** never existed beyond a TODO stub, and Save / Save As ship. It's dead.
  - **`save-state-debug!`** is live through the Help menu (#4). Keep it, or move it and repoint the menu item in the same commit.

## 5. The deletion lanes must NOT delete yet

1. `[:config :midi]`, `[:config :osc]` (and `[:config :window]`): decision 19 / IN-4.
2. `state.core/save-state-debug!`, unless `menu.clj:443-447` and `title_bar.clj:211-213` change in the same commit. This corrects `10-dead-state-subs.md` row `core.clj:291-320` and 12 § D3.
3. `:input/gamepad-enable`/`-disable`: lane in flight.
4. `[:debug …]`: live, though undeclared.
5. For saved keys being deleted (#12–#14), add a `retired-keys` entry (`migration.clj:292`) and a row in the `open-sweep-test` fixture, not just remove the default.

VERDICT: 2 finish (#3 rides with #2), 10 superseded, 5 dead (+1 misclassified live: `save-state-debug!`)
