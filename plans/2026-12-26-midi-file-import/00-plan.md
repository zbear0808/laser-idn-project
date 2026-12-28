# MIDI File Import (Guide Note Placeholders)

**Status:** Built (2026-12-28)   **Last verified against:** `44fe6794d`
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here
Built on `midi-file-import/build`. The owner approved every ★ but Q-MF-3: an import never sets the tempo, since MIDI notes are in beats. As built, against the text below:
- The ops are `:import-notes` and `:convert-notes`; the handlers are in `events/handlers/timeline/notes.clj`, the file read in `state/midi_files.clj`.
- An import selects its new folder, not its notes: with every note selected, the first preset dropped on one would convert them all (Q-MF-4).
- `show_lock.clj` and `css/canvas.clj` are unchanged: there's no tempo edit to refuse, and a note is drawn in its track's colour.

## 1. Current behaviour (`file:line`)
- MIDI support is live/real-time only: device input (`src/laser_show/input/midi.clj:12`), MTC timecode (`src/laser_show/input/mtc.clj`), and MIDI Clock/MMC (`src/laser_show/input/midi_clock.clj`). There is no `.mid` / Standard MIDI File (SMF) reader or importer anywhere in `src/`.
- Timeline items that produce no light of their own are tracked in `takes/no-light-types` (`src/laser_show/timeline/takes.clj:16-20`, currently `#{:press :fx :automation :blackout}`) and `takes/no-own-light-types` (`src/laser_show/timeline/takes.clj:22-25`, excluding `:fx`).
- `frame_service.clj` skips `takes/no-light-types` during tick rendering (`src/laser_show/services/frame_service.clj:380,492-493`).
- `replay.clj` skips `takes/no-light-types` when detecting bed clips (`src/laser_show/timeline/replay.clj:154`).
- `model.clj` skips `takes/no-own-light-types` when shifting track automation on clip move (`src/laser_show/timeline/model.clj:707`).
- `region.clj` leaves `takes/no-own-light-types` out of light-clip overwrite/cut and consolidate (`src/laser_show/timeline/region.clj:64,225-244,618`).
- `events/handlers/timeline.clj:1128` and `views/components/visual_editors/timeline/drop.clj:56` prevent attaching or dropping effects onto `takes/no-own-light-types` items.
- `draw.clj` draws non-light clips without a title strip (`src/laser_show/views/components/visual_editors/timeline/draw.clj:67`) and excludes them from overlap hatching (`src/laser_show/views/components/visual_editors/timeline/draw.clj:169`).
- `layout.clj:792` gives `takes/no-own-light-types` items `:title` hit-part so dragging anywhere on them moves them and dragging edges trims them.
- `inspector.clj` already routes `takes/no-own-light-types` to `no-light-section` (`src/laser_show/views/components/visual_editors/timeline/inspector.clj:70,184-201,433`).
- File-import pattern already exists for ILDA/SVG: `:fx/show-file-chooser` (`src/laser_show/events/core.clj:518,803`) → off-thread read effect `:ilda/read` (`src/laser_show/events/core.clj:549,805`) → pure result handler (`src/laser_show/events/handlers/ilda.clj:17-55`).
- Show persistence accepts any vector of item maps under `[:chains :shows id :items]` (`src/laser_show/state/persistent.clj:121-135`); no change to `persistent-state-mapping` is needed.
- Toolbar `#timeline-add-menu` (`src/laser_show/views/components/visual_editors/timeline/toolbar.clj:365-374`) currently only holds "Folder".
- `drop.clj` treats drops of a preset or grid cue onto an existing clip (`:type :clip`) the same as drops onto an empty lane: it adds a new overlapping clip (`src/laser_show/views/components/visual_editors/timeline/drop.clj:30-42`).

## 2. Root cause
There is no way to import a `.mid` file into a timeline show, and no inactive placeholder item type to hold MIDI note timings for aligning and converting into cues.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `takes/no-light-types`, `takes/no-own-light-types` (`src/laser_show/timeline/takes.clj:16-25`) | Add `:note` (NOT to `mark-types`, because MIDI notes have duration and should move, trim, split, snap, and quantize). Automatically makes notes zero-light, effect-free, overlap-hatch-free, and safe from accidental automation shifts or consolidate merging. |
| `takes/min-clip-length` (`src/laser_show/timeline/takes.clj:235`) | Floor for imported note durations (`0.0625` beats). |
| `model/create-track`, `model/palette-color` (`src/laser_show/timeline/model.clj:31-46`) | Create one timeline track per imported MIDI track with notes, with deterministic palette colours. |
| `model/apply-op`, `model/op-types`, `model/op-label`, `model/normalize-timeline-cue` (`src/laser_show/timeline/model.clj:462,1267,1368`) | Add `:import-midi` and `:convert-notes-to-clips` as standard undoable timeline ops. |
| `region/overwrite-for-items` (`src/laser_show/timeline/region.clj:225-244`) | Applied when converting `:note` items into real light clips (existing main-lane light clips underneath follow normal overwrite rules). |
| `cue-chains/create-preset-instance` (`src/laser_show/timeline/model.clj:1195`) | Builds the `:preset` clip when converting a `:note` to a preset. |
| `chains/deep-copy-items` (`src/laser_show/events/handlers/timeline.clj:1045`) | Copies a Grid Cue's items into a `:group` clip when converting a `:note` to a grid cue. |
| `presets/item-name` / `phrases/own-name` (`src/laser_show/common/text.clj:10`) | Labels for note placeholders and converted clips. |
| `:fx/show-file-chooser` (`src/laser_show/events/core.clj:518,803`) | Standard Open chooser filtered to `*.mid`, `*.MID`. |
| `events.effects.async/submit!` (`src/laser_show/events/core.clj:551`) | Runs `javax.sound.midi.MidiSystem/getSequence` on `:pool`, never on the FX or event thread. |
| `notice/show-notice` (`src/laser_show/events/handlers/ilda.clj:47`) | Reports import warnings (e.g. skipped empty tracks, unclosed notes, SMPTE unsupported error) and success summary. |
| `events/show-lock.clj:76-81` (`show-timing-edit?`) | Refuses tempo locking when the show lock is on (if Q-MF-3 chooses tempo lock). |
| `timeline/draw.clj:53` (`draw-clip!`), `timeline/inspector.clj:184` (`no-light-section`), `timeline/drop.clj:30` (`preset-target`), `timeline/canvas_input.clj:222` (`clip-menu-items`) | Extended for `:note` appearance, inspector readout/convert controls, drag-to-convert, and right-click Convert action. |

## 4. Changes per namespace
- `laser-show.timeline.midi-import` (**NEW**, `src/laser_show/timeline/midi_import.clj`): pure SMF decoder and converter using JDK `javax.sound.midi` (`MidiSystem`, `Sequence`, `Track`, `MidiEvent`, `ShortMessage`, `MetaMessage`). No new dependencies; no app state or effects.
  - `note-name [note]` → `"C4"` for 60 (MIDI standard: C4 = 60, `C-1` = 0).
  - `parse-sequence [^Sequence seq]` → `{:division :ppq :resolution n :ticks long :tempo-bpm double|nil :tracks [{:index i :name str|nil :notes [{:note n :channel ch :velocity v :start-tick t0 :end-tick t1}]}]}` or `{:error str}` (for non-PPQ/SMPTE division or unreadable data).
    - Pairs `NOTE_ON` (velocity > 0) with matching `NOTE_OFF` or `NOTE_ON` (velocity 0) via FIFO queue per `[channel note]`.
    - Closes any still-open note at `(max (.getTickLength seq) last-event-tick)` and increments `:unclosed-count` for notice reporting.
    - Reads Meta Event `0x03` (Track Name, UTF-8) per track; reads first Meta Event `0x51` (Set Tempo, 3-byte µs/quarter-note) as `:tempo-bpm` (clamped with `model/clamp-tempo`).
    - Skips tracks with zero notes; keeps `:skipped-empty` count.
  - `read-file [path]` → `parse-sequence` on `(MidiSystem/getSequence (io/file path))`, catching invalid/corrupt files as `{:error str}`. Called only from the `:midi-file/read` effect on `:pool`.
  - `import-payload [parsed {:keys [file-name start-beat snap-opts]}]` → `{:tracks [...] :items [...] :tempo-bpm double|nil :note-count n :track-count m :unclosed-count u}` ready for `:import-midi`. Converts tick → beat via `(/ (double tick) (double resolution))`, offset by `start-beat` (0.0 by default), clamped to `>= 0.0`, duration floored to `takes/min-clip-length`.
- `laser-show.timeline.takes` (`src/laser_show/timeline/takes.clj:16-25`): add `:note` to `no-light-types` (which automatically adds it to `no-own-light-types`). Do **not** add `:note` to `mark-types`.
- `laser-show.timeline.model` (`src/laser_show/timeline/model.clj:462,1267,1368`):
  - Add `:import-midi` to `op-types` and `op-label` (`"Import MIDI"`): appends the new tracks (or folder + tracks per Q-MF-1) and `:note` items; optionally locks `:timeline/tempo-bpm` when Q-MF-3 applies.
  - Add `:convert-notes-to-clips` to `op-types` and `op-label` (`"Convert Note to Clip"` / `"Convert N Notes to Clips"`): takes `{:clip-ids coll :kind :preset|:grid :preset-id kw :params map :grid-cue map :keep-name? bool}`. Converts every matching `:note` item in `:items` in place (preserving `:id`, `:track-id`, `:take-id`, `:timeline/start`, `:timeline/duration`, and optionally `:name`), leaves non-`:note` items untouched, and runs `region/overwrite-for-items` on the newly created light clips.
  - In `normalize-timeline-cue` (`model.clj:462`): ensure `:midi` on a `:note` item (if present) stays a plain map with valid integers (`:note` 0..127, `:channel` 0..15, `:velocity` 1..127), leaving malformed metadata out rather than throwing.
- `laser-show.events.core` (`src/laser_show/events/core.clj:549,805`): register `:midi-file/read` effect (`effect-midi-file-read`, mirroring `effect-ilda-read` on `:pool`, calling `midi-import/read-file`).
- `laser-show.events.handlers.timeline` (`src/laser_show/events/handlers/timeline.clj:1364`):
  - `:timeline/import-midi`: opens `:fx/show-file-chooser` filtered to `*.mid` / `*.MID` with `:on-result {:event/type :timeline/midi-chosen :show-id show-id}`.
  - `:timeline/midi-chosen`: dispatches `:midi-file/read` effect with `:on-result {:event/type :timeline/midi-loaded :show-id show-id :file-name ...}`.
  - `:timeline/midi-loaded`: on `:error` shows error notice; if zero notes shows warning notice; otherwise applies `:import-midi` op (one undo step), selects the imported note IDs (optional/helpful for immediate tweak or delete), and shows info/warning notice summarizing tracks/notes/unclosed notes.
  - `:timeline/convert-notes`: converts `:note` items identified by `:clip-ids` (defaulting to current editor selection) to either a `:preset` (with `:item-id` and optional `:params`) or a `:grid` cue (looked up from `[:chains :cue-chains item-id]`) via `:convert-notes-to-clips` op. One undo step; selection stays on the converted clip IDs.
- `laser-show.events.show-lock` (`src/laser_show/events/show_lock.clj:76-81`): if `:import-midi` carries `:tempo-bpm` (when Q-MF-3 locks tempo), include it in `show-timing-edit?` so a locked show refuses tempo changes.
- `laser-show.views.components.visual_editors.timeline.toolbar` (`src/laser_show/views/components/visual_editors/timeline/toolbar.clj:365-374`): add `"Import MIDI (.mid)…"` (`#timeline-import-midi`) to `#timeline-add-menu` and its overflow menu (`#timeline-overflow-import-midi`).
- `laser-show.views.components.visual_editors.timeline.draw` (`src/laser_show/views/components/visual_editors/timeline/draw.clj:53`) and `timeline_editor.clj:182-184`: add `draw-note!` (dashed border, hollow muted fill, small note-name/pitch label such as `"C4 · ch 1"`, distinct from active light clips so inactive placeholders are unmistakable at a glance). Add a `tl-note-border` / `tl-note-fill` token in `src/laser_show/css/canvas.clj` derived from `theme/semantic-colors`.
- `laser-show.views.components.visual_editors.timeline.drop` (`src/laser_show/views/components/visual_editors/timeline/drop.clj:30-42`): when dropping a `:preset` or `:grid` payload onto a hit with `(= :clip (:type hit))` and `(= :note (:type (:clip hit)))`, emit `{:event/type :timeline/convert-notes :show-id show-id :clip-ids #{(:id clip)} :kind (:kind payload) :item-id (:id payload) ...}` with `:preview {:highlight-clip (:id clip)}` instead of adding a new overlapping clip. (If multiple `:note` items are selected and the dropped note is in the selection, convert the whole note selection at once — see Q-MF-4.)
- `laser-show.views.components.visual_editors.timeline.canvas_input` (`src/laser_show/views/components/visual_editors/timeline/canvas_input.clj:222`): in `clip-menu-items`, when any selected clip is `:note`, show `"Convert to Clip"` (converting to the browser's currently selected preset/grid cue if one is selected, disabled with tooltip if none) and a `"Convert to Preset"` submenu of preset categories/names (or reuse the browser selection; see Q-MF-5).
- `laser-show.views.components.visual_editors.timeline.inspector` (`src/laser_show/views/components/visual_editors/timeline/inspector.clj:70,89,184,203,433`):
  - `target-name`: `:note "Note"`.
  - `no-light-section`: for `:note`, show title `"NOTE PLACEHOLDER"`, pitch/channel/velocity readout (`"C4 · Ch 1 · Vel 100"`), timing grid (`Start`, `Length`), track combo (so users can move notes between tracks easily), and a `"Convert to Selected"` button (enabled when the browser has a preset or grid cue selected, or a compact preset chooser per Q-MF-5).
  - `clips-section`: when the multi-selection contains one or more `:note` items, show count (`"N notes selected"`) and the `"Convert Notes to Clip"` button alongside `"Delete"`.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:chains :shows id :items i]` (`:type :note`, `:midi {...}`) | Document | `:timeline/midi-loaded` via `model/apply-op :import-midi`; converted in place via `:convert-notes-to-clips` | Yes (saved with show, one undo step per import or conversion) |
| `[:chains :shows id :tracks]` (tracks added for MIDI tracks) | Document | `:timeline/midi-loaded` via `model/apply-op :import-midi` | Yes (same single undo step as the imported notes) |
| `[:chains :shows id :timeline/tempo-bpm]` (only if Q-MF-3 enables tempo lock) | Document | `:timeline/midi-loaded` via `model/apply-op :import-midi` | Yes (same single undo step; gated by show lock) |
| `[:ui :timeline-editor id :selection]` | UI state (session) | `:timeline/midi-loaded` (selects imported note IDs); unchanged on conversion (IDs preserved) | No |

No new UI-state keys or runtime atoms are needed. `browser-selected` already exists at `[:ui :timeline-prefs :add-panel :selected]` (`timeline_editor.clj:496`).

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:timeline/import-midi` | **NEW** | `toolbar.clj:365` (`#timeline-import-midi` and `#timeline-overflow-import-midi`) | Yes (returns `:fx/show-file-chooser`) |
| `:timeline/midi-chosen` | **NEW** | `:fx/show-file-chooser` `:on-result` | Yes (returns `:midi-file/read`) |
| `:timeline/midi-loaded` | **NEW** | `:midi-file/read` `:on-result` | Yes (returns `:state`, `:history/description`, notice) |
| `:timeline/convert-notes` | **NEW** | `drop.clj:30` (drag-onto-note), `canvas_input.clj:222` (context menu), `inspector.clj:184,203` (Convert button) | Yes (returns `:state`, `:history/description`) |
| `:fx/show-file-chooser` | Yes (`events/core.clj:518,803`) | `:timeline/import-midi` | Effect (FX thread) |
| `:midi-file/read` | **NEW** (`events/core.clj`) | `:timeline/midi-chosen` | Effect (`:pool` thread) |

**Dependency direction:** `timeline/midi_import.clj` requires only `clojure.java.io`, `clojure.string`, `laser-show.animation.cue-timing`, `laser-show.timeline.model`, `laser-show.timeline.takes`, and `javax.sound.midi.*`. It has no UI, state, or event dependencies. (kondo: add `timeline\.midi-import` only if a device-io rule flags `javax.sound.midi` — wait: verify with kondo on implementation, since `pure` dirs allow no device namespaces; if kondo flags `javax.sound.midi` in `timeline/`, place `read-file` in a tiny IO helper alongside `state/ilda_files.clj` and keep `parse-sequence` pure in `timeline/midi_import.clj`! Specifically, check `read-file` vs `parse-sequence` split during Phase 1.)

## 7. Data examples and invariants

### `:note` item EDN shape (saved inside `[:chains :shows id :items]`)
```clojure
{:id #uuid "11111111-1111-1111-1111-111111111111"
 :type :note
 :track-id #uuid "22222222-2222-2222-2222-222222222222"
 :timeline/start 4.0
 :timeline/duration 1.0
 :name "C4"
 :midi {:note 60
        :channel 0
        :velocity 100}}
```
After `:convert-notes-to-clips` with `{:kind :preset :preset-id :circle :params {:scale 0.8}}`:
```clojure
{:id #uuid "11111111-1111-1111-1111-111111111111"   ;; preserved
 :type :preset
 :preset-id :circle
 :params {:scale 0.8}
 :enabled? true
 :track-id #uuid "22222222-2222-2222-2222-222222222222" ;; preserved
 :timeline/start 4.0                                    ;; preserved
 :timeline/duration 1.0                                 ;; preserved
 :name "C4"}                                            ;; per Q-MF-2
```

### Input → output examples (`parse-sequence` and `import-payload`)
| Input SMF (`Sequence`) | Output |
|---|---|
| PPQ 480, Track 0 meta `0x51` = 500000 µs/qn (120 BPM) + no notes; Track 1 name `"Kick"`, Note On ch 0 pitch 36 vel 110 @ tick 0, Note On ch 0 pitch 36 vel 0 @ tick 240 | `:tempo-bpm 120.0`, 1 track `"Kick"` (Track 0 skipped), 1 note `{:timeline/start 0.0 :timeline/duration 0.5 :name "C2" :midi {:note 36 :channel 0 :velocity 110}}` |
| PPQ 480, overlapping same pitch: Note On pitch 60 @ 0, Note On pitch 60 @ 240, Note Off pitch 60 @ 480, Note Off pitch 60 @ 720 | FIFO pairing: `[0.0, 1.0]` and `[0.5, 1.5]` (two separate `:note` items, never dropped or merged) |
| PPQ 480, very short note: Note On @ 480, Note Off @ 485 (`5/480 ≈ 0.0104` beats) | Duration floored to `takes/min-clip-length` (`0.0625` beats): `:timeline/start 1.0 :timeline/duration 0.0625` |
| PPQ 480, unclosed note: Note On pitch 64 @ 960, no Note Off, sequence tick length 1920 | Closed at tick 1920: `:timeline/start 2.0 :timeline/duration 2.0`, `:unclosed-count 1` |
| Division type `Sequence/SMPTE_30` (non-PPQ) | `{:error "This MIDI file uses SMPTE timing, which isn't supported yet. Export it with PPQ/beats timing."}` |

### Conversion examples (`:convert-notes-to-clips`)
| Selection & target | Result |
|---|---|
| 1 `:note` (`id1`, `[4.0, 5.0)`, track `t1`), preset `:circle` | `id1` becomes `:preset :circle` on `t1` at `[4.0, 5.0)`; selection still `#{id1}`; 1 undo step |
| Mixed selection `[note1, existing-clip1]`, preset `:wave` | `note1` converts in place; `existing-clip1` is untouched |
| 3 `:note` items on 2 tracks, Grid Cue `g1` (`:group`) | All 3 convert to `:group` clips with deep-copied items (fresh child UUIDs each) on their own tracks and windows |
| `:note` overlaps an existing main-lane light clip after conversion | `region/overwrite-for-items` trims/splits the old light clip underneath, matching `:add-clip` |

### Invariants
1. **Zero light before conversion:** A `:note` item never produces frames, never triggers `bed?`, never accepts effects, and never triggers overlap hatching.
2. **Idempotent / non-destructive conversion:** `:convert-notes-to-clips` never alters non-`:note` items and preserves `:id`, `:track-id`, `:take-id`, `:timeline/start`, and `:timeline/duration` of every converted `:note`.
3. **Channel numbering:** `:midi :channel` is 0-based (0..15) internally to match `input/midi.clj`; UI displays 1-based (`Ch 1`..`Ch 16`).
4. **Finite timing:** Every imported `:timeline/start` is finite `>= 0.0` and every `:timeline/duration` is finite `>= takes/min-clip-length` (passes `model/normalize-timeline-cue` unchanged).
5. **Single undo step:** Importing a whole `.mid` file is one undo step; converting a multi-note selection is one undo step.
6. **File I/O off event/FX threads:** `MidiSystem/getSequence` runs only in `:midi-file/read` on `:pool`.
7. **Safety stage untouched:** No files on the safety stage list change.

## 8. Tests (named test vars + fixtures)
Unit fixtures build real `javax.sound.midi.Sequence` / `Track` / `ShortMessage` / `MetaMessage` objects (and write a temp `.mid` with `MidiSystem/write`), matching JDK output.

- **Pure reader & converter (`test/laser_show/timeline/midi_import_test.clj`, NEW):**
  - `midi-import-test/note-name-test` (0 → `"C-1"`, 36 → `"C2"`, 60 → `"C4"`, 127 → `"G9"`)
  - `midi-import-test/parse-sequence-ppq-and-velocity-zero-test`
  - `midi-import-test/parse-sequence-overlapping-same-pitch-fifo-test`
  - `midi-import-test/parse-sequence-short-note-floors-to-min-length-test`
  - `midi-import-test/parse-sequence-unclosed-note-closes-at-end-test`
  - `midi-import-test/parse-sequence-skips-empty-tracks-and-reads-names-test`
  - `midi-import-test/parse-sequence-reads-tempo-meta-event-test`
  - `midi-import-test/parse-sequence-rejects-smpte-division-test`
  - `midi-import-test/read-file-round-trip-and-corrupt-file-test` (writes real SMF type 1 via `MidiSystem/write`; also feeds garbage bytes)
  - `midi-import-test/import-payload-normalizes-cleanly-test`
- **Model & render invariants (`test/laser_show/events/timeline_handlers_test.clj`, existing):**
  - `timeline-handlers-test/note-item-produces-no-light-and-blocks-effects-test` (checks `takes/no-light-types`, `takes/no-own-light-types`, `frame-service`, and `:timeline/add-effect-to-item`)
  - `timeline-handlers-test/import-midi-single-undo-step-test` (tracks + notes + selection + undo restores original show)
  - `timeline-handlers-test/convert-notes-to-preset-preserves-timing-and-id-test`
  - `timeline-handlers-test/convert-notes-to-grid-cue-deep-copies-items-test`
  - `timeline-handlers-test/convert-notes-ignores-non-notes-and-overwrites-light-clips-test`
  - `timeline-handlers-test/midi-loaded-error-and-empty-file-show-notices-test`
- **Drop & inspector unit tests:**
  - `timeline-drop-test/drop-preset-on-note-converts-instead-of-adding-test` (`test/laser_show/views/components/visual_editors/timeline/drop_test.clj` or existing drop test ns)
  - `timeline-drop-test/drop-effect-on-note-is-rejected-test`
- **Persistence & sweep checks:**
  - Existing `laser-show.state.persistent-test` (round-trip a show containing `:note` items)
  - Existing `laser-show.services.open-sweep-test` and `laser-show.views.open-render-sweep-test` (add a `:note` item with valid and bad `:midi` metadata)
- **Headless TestFX UI tests (`test/laser_show/ui_test/timeline_midi_import_test.clj`, NEW):**
  - `timeline-midi-import-test/import-menu-item-loads-midi-and-draws-notes-test` (stub `:midi-file/read` / dispatch `:timeline/midi-loaded` directly to avoid native file dialog flakiness; verify tracks, `#timeline-inspector-title` `"NOTE PLACEHOLDER"`, pitch/channel readout, Undo)
  - `timeline-midi-import-test/convert-note-from-inspector-and-context-menu-test` (select preset in browser, click Convert on selected note, assert clip converts in place and preserves start/length)
  - Note: mark nothing `^:os-specific` since the native chooser isn't driven directly in headless mode.

## 9. Out of scope / alternatives considered
- **Out of scope for v1:** MIDI CC → automation lanes, pitch bend / aftertouch, SMPTE-divided `.mid` files, variable tempo maps (only the first `0x51` tempo event is read), OS file drag-and-drop onto the canvas, and exporting timeline clips back to `.mid`.
- **Alternatives considered:**
  - *Muted `:preset` clips as placeholders* — rejected: mixes real cue choices with dummy presets, makes "which ones still need converting?" hard to see, and triggers overlap hatching. A dedicated `:note` type in `takes/no-light-types` is clearer and integrates cleanly with existing checks.
  - *Pure-Clojure SMF byte parser* — rejected: JDK's `javax.sound.midi.MidiSystem/getSequence` already parses SMF Type 0 and Type 1 with running status and meta events, with zero new dependencies.
  - *Ruler markers instead of clip items* — rejected: the owner specifically asked for inactive placeholder items that align placements and convert easily to cues (notes have start, duration, track, move/trim/split/quantize, and drag-onto-convert).
- **Replace or refactor (rule 12):** Extend in place. Only one existing set (`takes/no-light-types`) gains `:note`; every consumer already branches on it. No existing behaviour is replaced.

## 10. Questions for the owner
- **Q-MF-1 (Track layout):** When importing a `.mid` file with multiple tracks, how should they land in the timeline?
  - Options:
    - ★ **One timeline track per non-empty MIDI track, wrapped in a new folder named after the `.mid` file** (keeps imported guides tidy, easy to mute/collapse/delete all at once).
    - One top-level timeline track per non-empty MIDI track (no folder).
    - All MIDI notes on one track (loses separation of kick/snare/synth).
  - Blocks: Phase 1 `:import-midi` op shape.
- **Q-MF-2 (Converted clip name):** When a `:note` item is converted into a `:preset` or `:grid` cue, should it keep the note's `:name` (e.g. `"C4"` or MIDI track name) or drop it so the clip displays the preset/cue name (e.g. `"Circle"`)?
  - Options:
    - ★ **Drop `:name` so the clip shows the preset/cue name** (once converted, `"Circle"` is usually more readable than `"C4"`, and you can always rename it).
    - Keep the note's `:name`.
  - Blocks: Phase 1 `:convert-notes-to-clips` op.
- **Q-MF-3 (Tempo from `.mid` file):** If the `.mid` file contains a tempo meta event (`0x51`) and the show does *not* already have a locked tempo, should import lock the show's `:timeline/tempo-bpm` to the file's tempo?
  - Options:
    - ★ **Yes, only when the show's tempo is currently unlocked** (keeps imported beats aligned with the audio's BPM while never overwriting a manually locked show; respects show lock).
    - Never change the show's tempo (always use the show's existing BPM).
    - Always prompt in an import preview dialog (adds a modal dialog step before every import).
  - Blocks: Phase 1 `:import-midi` op and `show-lock.clj`.
- **Q-MF-4 (Drag onto a selected note):** If you have 4 `:note` placeholders selected and drag a preset from the browser onto one of them, should it convert all 4 selected notes or only the one you dropped on?
  - Options:
    - ★ **Convert all selected `:note` items if the drop target is in the selection; otherwise just the target note** (makes batch-converting a whole rhythm lane one drag).
    - Always convert only the note directly under the drop.
  - Blocks: Phase 2 `drop.clj` behaviour.
- **Q-MF-5 (Conversion target picker):** Besides dragging a preset/grid cue from the browser onto a note, what's the primary quick-convert action in the inspector / right-click menu?
  - Options:
    - ★ **Use whatever preset or grid cue is currently selected in the browser, plus a quick "Convert to Preset" submenu on right-click** (zero new dialog, reuses existing browser selection).
    - Always open a modal picker dialog.
  - Blocks: Phase 2 `inspector.clj` and `canvas_input.clj`.

Reply **all ★**, or name the ids you'd change.

## 11. Lanes and merge order
Single-owner or two sequential phases (small, tightly linked surface — parallel lanes aren't needed):
1. **Phase 1 (`midi-file-import/model`)**: `timeline/midi_import.clj` (or pure parser + IO helper if kondo flags `javax.sound.midi` in `timeline/`), `takes.clj`, `model.clj`, unit tests.
2. **Phase 2 (`midi-file-import/ui`)**: `events/core.clj`, `events/handlers/timeline.clj`, `events/show_lock.clj`, `css/canvas.clj`, `timeline/{toolbar,draw,drop,canvas_input,inspector}.clj`, `timeline_editor.clj`, open-sweep fixture, UI tests.
