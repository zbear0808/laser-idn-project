# Machine settings: contract

**Status:** Proposed (2026-12-13)   **Last verified against:** ae55a75c
Belongs to `00-plan.md`. Every value below is the wire, the file or the key as the code will write it. ★ answers to Q1 to Q5 are assumed.

## 1. Folders (P1, `common.app-dirs/dirs`)

Input `{:os :home :env :documents?}` → `{:app :logs :shows}`. `:documents?` means "`<home>/Documents` is a folder".

| # | Input | `:app` | `:logs` | `:shows` |
|---|---|---|---|---|
| 1 | `:macos`, home `/Users/zoë`, documents? true | `/Users/zoë/Library/Application Support/LaserShow` | `/Users/zoë/Library/Logs/LaserShow` | `/Users/zoë/Documents/LaserShow` |
| 2 | `:windows`, home `C:\Users\Zoë Smith`, env `LOCALAPPDATA=C:\Users\Zoë Smith\AppData\Local`, documents? true | `C:\Users\Zoë Smith\AppData\Local\LaserShow` | `…\AppData\Local\LaserShow\logs` | `C:\Users\Zoë Smith\Documents\LaserShow` |
| 3 | `:windows`, no `LOCALAPPDATA` | `<home>\AppData\Local\LaserShow` | `…\LaserShow\logs` | as 2 |
| 4 | `:linux`, home `/home/zoë`, no XDG vars, documents? true | `/home/zoë/.config/lasershow` | `/home/zoë/.local/state/lasershow/logs` | `/home/zoë/Documents/LaserShow` |
| 5 | `:linux`, `XDG_CONFIG_HOME=/x/cfg`, `XDG_STATE_HOME=/x/st` | `/x/cfg/lasershow` | `/x/st/lasershow/logs` | as 4 |
| 6 | `:linux`, `XDG_CONFIG_HOME=cfg` (relative: the XDG spec says ignore it) | `/home/zoë/.config/lasershow` | as 4 | as 4 |
| 7 | any OS, documents? false | as its row | as its row | `<home>/LaserShow` |
| 8 | `:other` | `<home>/.lasershow` | `<home>/.lasershow/logs` | as 7 or `<home>/Documents/LaserShow` |

Invariants:
- `:shows` is never inside `:app`, and `:app` is never inside `:shows`.
- The JVM property `laser-show.app-dir` replaces `:app`, and puts `:logs` at `<it>/logs`. The test runner and portable installs use it.

What lives where:

| File or folder | Path | Property that overrides it (tests) |
|---|---|---|
| the rig | `<app>/rig.edn` (and its `.bak`, `.lock`, `.tmp`) | `laser-show.rig-file` |
| recent shows | `<app>/recent.edn` | `laser-show.recent-file` |
| machine settings | `<app>/settings.edn` (NEW) | `laser-show.settings-file` (NEW) |
| add-ons | `<app>/addons/` | `laser-show.addons-dir` |
| Save State Debug | `<app>/debug-output/` | — |
| logs | `<logs>/` (the log-file plan writes here) | — |
| shows | `<shows>/`, the choosers' first folder | — |

## 2. The two `[:config]` rows (P2, `domains/document-paths`)

Before (`state/domains.clj:471`):
```clojure
{:path [:config] :file :project-metadata :owner :show :merge-defaults? true :document :whole :undo? true}
```
After:
```clojure
{:path [:config] :file :project-metadata :owner :show :merge-defaults? true :undo? true
 :keys [:preview :input :cue :pattern-pads :default-target :vibes]
 :document [:preview :input :cue :pattern-pads :default-target :vibes]}
{:path [:config] :file :settings :owner :machine :merge-defaults? true
 :keys [:window :midi :osc :djlink :timecode]}
```
- `:settings` is not in `persistent/zip-filenames`, so no zip holds it.
- The machine row has no `:document`, so undo never holds it.
- `history/prefs-config-keys` = `#{:preview :cue}`: saved and unsaved, not undoable.

`project-metadata.edn`'s `:config` key set, as the default show writes it (the `show-config-keys-pin-test` pin):
- before: `#{:default-target :djlink :grid :window :preview :timecode :pattern-pads :cue :vibes :idn :input}` (today's export, `resources/default-show/project-metadata.edn`, with `:midi` and `:osc` stripped by `default-show-files`);
- after: `#{:preview :input :cue :pattern-pads :default-target :vibes}`.

`replace-at-path` with `:keys` and `:merge-defaults?`, per key `k` (the depth today's whole-`[:config]` merge gives):

| default `k` | loaded `k` | result |
|---|---|---|
| `{:order [] :next-id 1 :library {} :settings {…}}` | `{:order [:v1] :next-id 2 :library {:v1 …}}` | `{:order [:v1] :next-id 2 :library {:v1 …} :settings {…}}` |
| `{:trigger-map {} :macro-map {}}` | absent | the default |
| `{:trigger-mode :default}` | `{:trigger-mode :toggle}` | `{:trigger-mode :toggle}` |
| `{:enabled? false :latency-ms 0}` | `{:enabled? true}` | `{:enabled? true :latency-ms 0}` |

A show from today's build that still has `:osc`, `:djlink`, `:grid` or `:idn` in its `:config`: the show row reads only its `:keys`, so they are ignored and dropped at the next Save.

## 3. `settings.edn` (P2, `state.settings-file`)

```clojure
;; Written by Laser Show: this computer's settings. Shows don't carry them.
{:window {:width 1440.0 :height 900.0 :grid-split 0.62}
 :midi {:enabled? true :devices #{"APC40 mkII"} :channel-filter nil
        :clock-follow? false :clock-transport? false :mmc? false :mmc-device-id nil :clock-input nil}
 :osc {:enabled? true :port 9000 :address-mappings {}}
 :djlink {:enabled? false :latency-ms 0}
 :timecode {:source :ltc :offset-ms 0 :freewheel-ms 500 :ltc {:device "Scarlett 2i2 USB" :channel 0} :mtc-input nil}}
```

Reading:

| On disk | Read gives | Side effect |
|---|---|---|
| no file | `{}`: all defaults | none; the first Settings change writes it |
| the map above | the map | none |
| `{:djlink {:enabled? true}}` | the djlink map merged over its default; the others at their defaults | none |
| `[1 2]` or text that isn't EDN | `{}` | renamed `settings.edn.unreadable`, one WARN, a startup notice "This computer's settings couldn't be read; they're back to their defaults" |
| `{:djlink {:latency-ms ##NaN}}` | kept as read | the handlers' existing checks leave it out at `:djlink/sync` and `:input/sync`, as today for a show's values (`input.clj:233-248`, `input/status.clj`). `with-saved-window-size` drops a bad size |

Writing:
- `:settings/write {:path :doc}` writes through `rig-store/write-text!` (temp file, fsync, atomic move).
- The effect runs on the event thread, as `:recent/remember` does. A Settings click is rare, and the window size is written only at Exit. Cost *unverified*: one fsync of under 1 KB per Settings change.
- `wrap-settings-autosave` compares `settings-document` before and after each event, leaving out `[:ui :window-size]`. A change gives one `:settings/write`, and no change gives none.
- With `[:settings-file :path]` nil (`start-test!`, unit tests, the REPL), nothing is read or written.

## 4. MIDI events and keys (P3)

The event, as `create-midi-handler "APC40 mkII"` dispatches it (through `fixtures/note-on 0 36 127`):
```clojure
{:type :note-on :source :midi :device "APC40 mkII" :channel 0 :note 36 :velocity 1.0 :timestamp 1765600000000}
```

| Input event | `bindings/lookup-key` before | after |
|---|---|---|
| MIDI note-on above | `{:source :midi :channel 0 :note 36}` | `{:source :midi :device "APC40 mkII" :channel 0 :note 36}` |
| same note from "Launchpad X" | the same key (the collision) | `{:source :midi :device "Launchpad X" :channel 0 :note 36}` |
| keyboard Space | `{:source :keyboard :id :space}` | unchanged |
| OSC `/play` | `{:source :osc :id "/play"}` | unchanged |

The trigger map in `project-metadata.edn`:
```clojure
{:input {:trigger-map {{:source :midi :device "APC40 mkII" :channel 0 :note 36} {:type :trigger-cue :target [0 0]}
                       {:source :midi :device "Launchpad X" :channel 0 :note 36} {:type :trigger-cue :target [1 0]}}
         :macro-map {[:midi "APC40 mkII" 0 7] :slider-1}}}
```
- A key without `:device`, from today's build, matches nothing after P3. The bindings list shows it as "MIDI Ch 1 Note 36" and the user learns it again. That's No Users Yet: no reader keeps it.

Input store after `:control-change` ch 0 cc 7 value 64/127 from "APC40 mkII":
```clojure
{[:midi "APC40 mkII" 0 7] 0.5039 [:midi 0 7] 0.5039}
```
- The learned fader reads the first key, and the `:midi` modulator the second.

Labels (`trigger-bank/binding-label`):

| Key | Label |
|---|---|
| `{:source :midi :device "APC40 mkII" :channel 0 :note 36}` | `APC40 mkII · Ch 1 Note 36` |
| `{:source :midi :channel 0 :note 36}` | `MIDI Ch 1 Note 36` |
| `{:source :keyboard :id :space}` | `Key Space` (unchanged) |

## 5. Pins

| Pin | Committed | Changes on purpose in |
|---|---|---|
| `persistent-test/a-filled-show-round-trips-test` | exists | never |
| `persistent-test/show-config-keys-pin-test` (NEW, the "before" set) | first commit of P2 | P2's main commit, to the "after" set |
| `rig-store-test` (whole ns) | exists | P1, the default-path expectation only |
| `trigger-walk-test/trigger-layer-invariants-hold-test` | exists | P3, the walk's MIDI events get `:device` |
| `persistent-test/default-show-round-trips-test` | exists | P2, with the re-exported default show |
