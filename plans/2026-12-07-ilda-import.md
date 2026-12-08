# ILDA file import

**Status:** Proposed (2026-12-07)   **Last verified against:** 39169412
**Depends on:** none   **Supersedes:** none   **Related findings:** none (no plan or review in `plans/` covers `.ild` files)
**Related plans:** `2026-12-07-text-cues.md` touches the same seams (`presets.clj`, `chain/params.clj` `param-number`, `parameter_controls.clj`, `registry_property_test.clj`). Its Q2b wants presets that see the show clock, and phase I1 here builds that (`:timed-generator`). Whichever lands second rebases onto the first.

## Start here
Nothing is built yet. The owner answers §11 (Q1 to Q4) first. Then come I1 (reading `.ild` and playing it as a preset; pure, with no UI), I2 (the show zip carries the files) and I3 (Import… in the cue editor). I2 comes before I3, so no build that can import a file can also lose it on Save.

"ILDA file" here means the ILDA Image Data Transfer Format (`.ild`): frames of points that other laser software exports. It is not the ILDA Digital Network that `idn/` speaks.

**Tier 2** (planning guide): a show's zip gets binary members for the first time (`ilda/<sha-256>.ild`), and a cue's preset gets a param that names them. Must old saved shows still work? ★ No, per the owner's answers on 2026-11-25, 12-03 and 12-04. A show from before this change has no ILDA members and still opens unchanged anyway, because `load-strict` ignores members it isn't asked for (`state/serialization.clj:309-335`). No add-on or bridge reads a show zip or a preset's params. The pin is I2's round-trip test (`ilda-show-round-trip-test`), committed red before I2's writer, together with I1's oracle tests (§8).

**An earlier try** exists on `origin/ilda-backend-implementation-15357850431728961505` (`c9840104`, 2026-02-21, 1,788 commits behind master; it won't merge). Its parser (`backend/ilda.clj`) is a starting point for I1's decoder only. It stops at a header whose *total frames* is 0, where the spec's end marker is *number of records* = 0. It fills its palette with white after nine colours rather than using the spec's standard palette. It decodes every frame into point vectors up front. Its tests were written against its own encoder, so they check nothing outside it. Its player (`services/ilda_player.clj`, a global atom) and its `multi_engine.clj` hook, which joins the ILDA frame to every projector and bypasses routing, are not reused (§9).

## 1. Current behaviour
- Nothing reads `.ild`. Every "ILDA" in `src/` is the IDN protocol (`idn/stream.clj:4`).
- A preset is `{:id :name :category :parameters :generator}` (`animation/presets.clj:29-104`). `all-presets` (`:106`) registers them and `presets-by-id` (`:117`) indexes them. `:generator` gets the merged params only (`generate-frame-with-params`, `:134`), with no time, so no preset can animate by itself.
- `render-preset-instance` (`services/frame_service.clj:181-186`) has only the item. Its caller `render-item-tree-by-zone` (`:238`) holds the item's `timing-ctx` but doesn't pass it on (`:249`). A timeline clip's ctx is already local to the clip: `playback/clip-timing-ctx` (`timeline/playback.clj:44-68`) sets `:time-ms` and `:effective-beats` from the clip's own start, and `render-frames` skips a clip whose local beats are negative (`frame_service.clj:522-525`).
- A cue item is made by `cue-chains/create-preset-instance` (`animation/cue_chains.clj:29-50`) and added by `:cue-chain/add-preset` (`events/handlers/cue_chain.clj:61-70`, routed at `:190`). That event is dispatched from the preset bank's buttons (`views/components/preset_bank.clj:39`), whose tabs are fixed (`:11-15`). The bank appears in the cue editor (`views/dialogs/cue_chain_editor.clj:146`) and in the timeline browser (`views/components/visual_editors/timeline/browser.clj:36`).
- The param editor switches on `:type` (`views/components/parameter_controls.clj:510-562`): `:choice`, `:ref`, `:ref-list`, `:map-list`, `:step-list`, `:bool`, and a slider for everything else.
- The file chooser effect `:fx/show-file-chooser` (`events/core.clj:621-638`, registered at `:928`) picks one file (`show-chooser` `:614-619`) and dispatches `:on-result` with `:file-path`. A background read is done the way `:rekordbox/read` does it (`core.clj:646-656`): a `future`, then `:on-result` with the result or `:error`.
- **A show is a zip of three EDN members** (`persistent/zip-filenames`, `state/persistent.clj:43-47`). Save: `save-to` (`events/handlers/menu.clj:211-225`) builds `persistent/project-files` (`persistent.clj:205`), and `:project/save` (`core.clj:316-323`) calls `write-project!` (`persistent.clj:443`). That writes a staged zip (`ser/save-to-zip!`, `serialization.clj:222-260`, EDN only), refuses it unless `read-project` gives back an `=` map (`persistent.clj:471`), then moves it into place. Open: `:project/load` (`core.clj:325-330`) → `read-project` (`persistent.clj:419-432`) → `load-strict` (`serialization.clj:309`), which checks each member's size and CRC-32 (`entry-bytes`, `:293-304`).
- Each laser's composed frame goes through the fit guard (`animation/fit_guard.clj:213`), which thins a frame with too many points, and then through the safety stage. An ILDA frame would get both, the same as any preset's frame.

## 2. Root cause
There's no reader for the format, and nowhere to keep the file's bytes so that a saved show still has them. Presets can't see time, which an animation needs. The chooser picks one file only, and the show zip holds EDN only.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| The preset model, `all-presets` (`presets.clj:29-123`) | NEW `preset-ilda`, category `:ilda`. As a preset, it already works in every place that handles one: labels (`subs.clj:626`), `grid-content`'s has-content (`cue_chains.clj:70-88`), timeline clips, vibe reactions, copy and paste, undo ("Add Preset", `history.clj:221`) |
| `generate-frame-with-params` (`presets.clj:134`) | Gains a timing-ctx arity that calls `:timed-generator` when the preset has one |
| `create-preset-instance` (`cue_chains.clj:29`) | Makes the ILDA item with `{:params {:files …}}` |
| `:cue-chain/add-preset` shape (`cue_chain.clj:61`) | NEW `:ilda/imported` appends and selects the item the same way, through `h/ensure-item-fields` |
| `t/make-point`, `t/blanked-point` (`animation/types.clj:94`, `:118`) | Decoded points: clamped, with blanking as r=g=b=0 |
| `make-chooser` / `show-chooser` (`core.clj:596-619`) | NEW `:mode :open-multiple` (`showOpenMultipleDialog`), with the result as `:file-paths` |
| `effect-rekordbox-read` pattern (`core.clj:646`) | NEW `:ilda/read`: a future, then `:on-result` with `:files` or `:error` |
| `entry-bytes` (`serialization.clj:293`) | Reads an `ilda/` member with its size and CRC checked |
| `write-project!` stage → verify → move (`persistent.clj:443-485`) | Also writes and verifies the binary members |
| `cue-timing/finite-in` (`animation/cue_timing.clj:50`) | Reads `:fps` and `:beats` from a file |
| `output-errors/report!` / `ok!` (`backend/output_errors.clj:67`, `:83`) | A decode that throws in render is reported per item, the way item effects are (`frame_service.clj:205-210`) |
| fit guard, safety stage | Unchanged: a dense ILDA frame is thinned like any other, and the safety zone is still last |

**NEW namespaces:**
- `laser-show.animation.ilda` holds the pure format code: `index` (validate and index bytes), `decode-frame`, `frame-index` (time → frame), and the generator. It's separate from `generators.clj`, which is all fixed shapes, and the format's constants and palette need a home of their own.
- `laser-show.animation.ilda-store` is the runtime registry of imported files' bytes and indexes, keyed by content hash. `animation/` allows registries and caches but no I/O, and this does none: effects put the bytes in.

## 4. Changes per namespace
- `laser-show.animation.ilda` (NEW):
  - `index [^bytes data]`: `{:format-counts {5 120} :frames [{:offset n :records n :format f :palette p} …]}`, or throws `ex-info` with `{:reason r :frame i}` (§7). Each frame's `:palette` is the palette in force when the frame's section starts: the spec's 64-colour standard palette, until a format-2 section replaces it.
  - `decode-frame [data frame-entry]` → a LaserFrame. It drops z (formats 0 and 4), blanks a point whose status bit 6 is set, and maps x and y by `v / 32768.0`.
  - `frame-index [n-frames params timing-ctx]` → a frame number, or nil after the end of `:once` (§7).
  - `ilda-frame [params timing-ctx]` is the timed generator. It reads `:files` (a vector of `{:sha :name :frames}`), finds the global frame across them in order, gets each file's index from the store, and decodes. It keeps a bounded `ConcurrentHashMap` of `[sha frame]` → frame (cleared past 256 entries), so two lasers and the preview decode a frame once per tick.
- `laser-show.animation.ilda-store` (NEW): `put! [sha name bytes index]`, `entry [sha]` → `{:name :bytes :index}` or nil, and `bytes-of [shas]` → `{sha bytes}` for the ones it has. It's a `defonce` atom over a map that only grows during a session, so undo, redo and re-pasting never point at bytes that are gone.
- `laser-show.animation.presets` (existing): NEW `preset-ilda` (§7) in `all-presets`. `generate-frame-with-params` (`:134`) gets a 3-arity `[preset-id params timing-ctx]`, which calls `:timed-generator` when the preset has one and `:generator` otherwise. NEW `ilda-preset? [item]`.
- `laser-show.services.frame-service` (existing): `render-preset-instance` (`:181`) takes `timing-ctx`, and its caller at `:249` passes it.
- `laser-show.state.persistent` (existing):
  - NEW `ilda-member [sha]` → `"ilda/<sha>.ild"`.
  - NEW `referenced-ilda [state]` → the set of shas in `:files` params of `:ilda` presets anywhere under `owned-paths` (`:176`). It walks with `tree-seq`, so a cue, a group, a show's clip and any later home are all found.
  - `write-project!` (`:443`) becomes `[zip-path files binaries]`, where `binaries` is `{sha bytes}`. Every binary is written as `ilda-member`, and the verify step also re-hashes each member it reads back. A sha that `referenced-ilda` names but `binaries` lacks refuses the save, with the file's name in the log.
  - NEW `read-ilda-members [zip-path shas]` → `{sha bytes}`, each read through `entry-bytes` and checked against its own name's hash. It returns what it found, and the caller names what is missing.
- `laser-show.state.serialization` (existing): `save-to-zip!` (`:222`) takes an optional `{member bytes}` written raw. `entry-bytes` becomes public as `member-bytes`.
- `laser-show.events.core` (existing):
  - `:project/save` (`:316`) gets `:ilda-shas` and passes `(ilda-store/bytes-of shas)` to `write-project!`.
  - `:project/load` (`:325`), on success, reads `read-ilda-members` for the shas that `referenced-ilda` finds in the contents, `index`es and `put!`s each one, then dispatches `:on-loaded` with `:ilda-missing` (names).
  - NEW `:ilda/read` (`effect-ilda-read`): for each path, it refuses files over 64 MiB, then reads, `index`es, hashes (SHA-256, hex), `put!`s, and dispatches `(merge on-result {:files [{:sha :name :frames} …]})` in the order of §7's natural sort, or `{:error sentence}` naming the first file that failed.
  - `make-chooser`/`show-chooser` get `:open-multiple`.
- `laser-show.events.handlers.menu` (existing): `save-to` (`:211`) adds `:ilda-shas (persistent/referenced-ilda state)` to `:project/save`. `handle-file-project-loaded` (`:184`) shows one notice when `:ilda-missing` is non-empty ("intro.ild isn't in this show; its cue draws nothing").
- `laser-show.events.handlers.ilda` (NEW, routed in `events/handlers.clj`): `:ilda/import` → `:fx/show-file-chooser` with `:mode :open-multiple`, the filter `*.ild`, and `:on-result {:event/type :ilda/chosen :col :row}`. `:ilda/chosen` → `:ilda/read`. `:ilda/imported` → append and select the item (as `cue_chain.clj:61`), or show a notice on `:error`. `:ilda/add-existing` → an item for files already in the show (Q4).
- `laser-show.views.components.preset-bank` (existing, `:11`): an `{:id :ilda :label "ILDA"}` tab whose content is an "Import ILDA files…" button (`#ilda-import`) plus a button for each file the show already has (subscription NEW `subs/show-ilda-files`, from `referenced-ilda`'s walk over the context).
- `laser-show.views.components.parameter-controls` (existing, `:510`): NEW `:ilda-files` type, `param-ilda-files`. It's read-only and shows "intro.ild · 120 frames", or "3 files · 360 frames".
- `laser-show.events.handlers.chain.params` (existing, `:129`): `param-number` leaves a vector unchanged already, so there's no change. A typed edit can't reach `:files`, because the control has no input.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `… :items [i] :params :files` (`[{:sha :name :frames}]`) on an `:ilda` preset, in a cue, group or clip | document (content.edn) | `:ilda/imported`, `:ilda/add-existing` (NEW, `handlers/ilda.clj`) | yes ("Import ILDA", NEW label in `history.clj:221`'s map) |
| `… :params :playback :timing :fps :beats` | document | `:cue-chain/update-preset-param` (`cue_chain.clj:202`), unchanged | yes |
| ILDA bytes and indexes, by sha | runtime registry `ilda-store` | the `:ilda/read` and `:project/load` effects (I/O side) | no: content-addressed, and the document holds only hashes |
| decoded-frame cache | runtime cache in `animation/ilda` | `ilda-frame`, on the render threads (show clock 60 Hz, preview) | no |
| `ilda/<sha>.ild` zip members | the show file | `:project/save` effect | — (Save writes exactly the referenced set, so files no cue uses any more drop out) |

The import is asynchronous. `:ilda/imported` carries the `:col :row` it was asked for, which is stable because the editor's cell is the target, and it appends there whatever has changed meanwhile, as a late `:cue-chain/add-preset` would. Two imports that overlap both land, each as its own item. Nothing goes stale: the event holds hashes, and the bytes are already in the store.

## 6. Events and effects
| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:ilda/import {:col :row}` | NEW | `#ilda-import` in the ILDA tab (`preset_bank.clj`) | yes → `:fx/show-file-chooser` |
| `:fx/show-file-chooser` `:mode :open-multiple` | extended (`core.clj:621`) | `:ilda/import` | effect (FX thread) |
| `:ilda/chosen {:col :row :file-paths}` | NEW | the chooser's `:on-result` | yes → `:ilda/read` (none when `:file-paths` is empty) |
| `:ilda/read` | NEW effect | `:ilda/chosen` | effect (future) |
| `:ilda/imported {:col :row :files \| :error}` | NEW | `:ilda/read` | yes |
| `:ilda/add-existing {:col :row :files}` | NEW | a show-file button in the ILDA tab | yes |
| `:project/save` `:ilda-shas` | extended (`core.clj:316`) | `save-to` (`menu.clj:221`) | effect (inline) |
| `:project/load` → `:on-loaded :ilda-missing` | extended (`core.clj:325`) | `handle-file-open-result` (`menu.clj:146`) | effect (inline) |

## 7. Data examples and invariants
The preset and an item:
```clojure
{:id :ilda :name "ILDA file" :category :ilda
 :parameters [{:key :files :label "File" :type :ilda-files :default []}
              {:key :playback :label "Playback" :type :choice :choices [:loop :once :bounce] :default :loop}
              {:key :timing :label "Timing" :type :choice :choices [:fps :beats] :default :fps}   ; Q3
              (float-param :fps "Frame rate" 30.0 1.0 120.0)
              (float-param :beats "Beats per loop" 4.0 0.25 64.0)]
 :timed-generator ilda/ilda-frame}

{:type :preset :id #uuid "…" :preset-id :ilda :effects [] :enabled? true
 :params {:files [{:sha "9f2c…e1" :name "intro.ild" :frames 120}]
          :playback :loop :timing :fps :fps 30.0 :beats 4.0}}
```

The format, from the ILDA IDTF (rev 011): the I1 commit quotes each constant's section from the PDF in `docs/` (Q2). Each section is a 32-byte header: `"ILDA"`, 3 reserved bytes, the format code (byte 7), name (8), company (8), number of records (u16 BE), frame number (u16), total frames (u16), projector number (u8), and 1 reserved byte. The record sizes are format 0 = 8 (x y z status index), 1 = 6, 2 = 3 (r g b), 4 = 10 (x y z status b g r), 5 = 8. Status bit 7 is the last point and bit 6 is blanking. A header whose number of records is 0 ends the file.

| Bytes | `index` / `decode-frame` |
|---|---|
| one format-5 section, 2 records: (0,0) status 0x00 bgr (0,0,255); (16384,−16384) status 0x40 | 1 frame: `[[0.0 0.0 1.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0]]` |
| x = −32768, x = 32767 | −1.0 and 0.99997 |
| format 1 with index i, and no format-2 section before it | standard palette colour i |
| a format-2 section of 2 colours, then format 1 with index 1 | that section's colour 1; index 5 (past its end) → the standard palette's 5 |
| a section whose records run past the end of the data | throws `{:reason :truncated :frame 3}` |
| the first 4 bytes aren't `"ILDA"` | throws `{:reason :not-ilda :frame 0}` |
| a format code of 3, or 6 and up | throws `{:reason :format :format 3 :frame k}` |
| the end header comes first, or there are only palette sections | throws `{:reason :no-frames}` |
| no end header (EOF right after a frame) | accepted: the frames read so far |

| `frame-index` inputs (n = 120, unless stated) | Output |
|---|---|
| `:loop :fps 30`, `:time-ms 1000` | 30 |
| `:loop :fps 30`, `:time-ms 4100` | 3 (123 mod 120) |
| `:once :fps 30`, `:time-ms 4100` | nil: nothing drawn after the end |
| `:bounce :fps 30`, `:time-ms 4100` (step 123 of a 238-step cycle) | 115 (238 − 123) |
| `:timing :beats :beats 4`, `:effective-beats 6.0` | 60 (half a loop past one loop) |
| n = 1, any time | 0 |
| `:fps ##NaN` or `"x"` from a file | read as 30.0 (`finite-in`) |
| `:files [a(10) b(20)]`, global frame 15 | b's frame 5 |

Choosing several files at once (Q1): their names sort naturally, so `frame2.ild` comes before `frame10.ild`, and they become one item whose `:files` plays them in that order.

Invariants (each becomes a test):
1. Every decoded coordinate is in −1..1, and every colour channel is in 0..1 (`make-point`).
2. A point with status bit 6 is blanked. No other point is forced dark, so a lit point whose colour is black stays black: the file's choice.
3. `index` either accepts all of a file or throws. An import never adds part of a file.
4. With `:files []`, an unknown sha, or a nil frame index, the frame is `[]` and nothing throws.
5. The same sha, frame and params give an `=` frame, and a cache hit gives the identical object.
6. Saving and opening a show gives back the same document and byte-identical members. Save writes exactly `referenced-ilda`'s set.
7. An ILDA cue's frames reach the engine through `render-frames`, so the zone, the effects, the fit guard and the safety stage apply to it as they do to a Circle. No safety file changes.

**Speed:** decoding on demand, one frame per item per tick with the cache, is meant to keep a 1,000-frame file at about its byte size in memory rather than about 180 MB of point vectors. That's *unverified*. I1 adds scorecard entries for `decode-frame` (a 1,000-point format-5 frame) and `ilda-frame` (hit and miss), and quotes the heap of a 1,000 × 1,000 file before and after `index`.

## 8. Tests
- `laser-show.animation.ilda-test` (NEW): `index-reads-each-format-test` (formats 0, 1, 2, 4 and 5), `palette-section-replaces-standard-test`, `bad-files-throw-whole-test` (truncated, not ILDA, unknown format, no frames; inv. 3), `blanking-bit-test` (inv. 2), `coords-and-colours-in-range-test` (inv. 1, seeded random bytes; `ILDA_FUZZ_SEED`/`_SEEDS`), `frame-index-test` (the table), `multi-file-frame-test`, `missing-sha-draws-nothing-test` (inv. 4), `frame-cache-identical-test` (inv. 5).
- `laser-show.animation.ilda-oracle-test` (NEW, Q2): it decodes the outside files in `test-resources/ilda-files/` and checks the frame counts, the point counts and named points against the spec's description of its test pattern. Like `idn-reference`, these files are never edited to make a test pass (an `Oracle-change:` trailer).
- `laser-show.animation.registry-property-test` (existing): `every-preset-draws-in-range-test` (`:376`) covers `:ilda` with a store primed from the oracle file, and with `:files []`.
- `laser-show.services.frame-service-test` (existing file, NEW var `ilda-item-follows-cue-time-test`): the frame at `:time-ms` 0 and 1000 is frame 0 and frame 30, and a clip uses its local time.
- `laser-show.state.persistent-test` (existing file, NEW vars): `ilda-show-round-trip-test` (inv. 6; committed red before I2), `save-refuses-missing-ilda-bytes-test`, `unreferenced-ilda-dropped-on-save-test`, `tampered-ilda-member-is-missing-test` (its name and hash disagree).
- `laser-show.events.ilda-handlers-test` (NEW): `imported-appends-and-selects-test`, `import-error-shows-notice-test`, `empty-choice-does-nothing-test`, `import-is-one-undo-step-test`.
- `laser-show.events.core-test` or a NEW `ilda-read-effect-test`: natural sort order, the 64 MiB refusal, and one bad file failing the whole batch with its name.
- `laser-show.services.open-sweep-test` (existing, fixture `:73`): a `[0 2]` cue gains an `:ilda` item, and the sweep makes `:fps`, `:beats` and `:files` bad.
- `laser-show.ui-test.preset-param-editor-test` (existing ns, NEW var `ilda-import-test`): the chooser is stubbed to return the oracle file's path. Click `#ilda-import`, wait for an `:ilda` item in the cell and for `#ilda-files-label` to read "… frames", then save to a temp zip, open it, and wait for the item to render a non-empty frame.
- Contact sheet (AGENTS: a change to `animation/` or `frame_service.clj`): the oracle pattern at frames 0, n/2 and n−1, plus `:once` past its end. Before the change, an ILDA cue shows nothing.

## 9. Out of scope / alternatives considered
- **The old branch's design:** a global player atom that `multi_engine.clj` joins to every projector's frame. It skips zones, cue triggering, effects and the timeline, and it reaches into the engine beside the safety stage. Not reused.
- **A new item type `:ilda`** instead of a preset: about 24 sites in 14 files switch on `:type :preset` or read `:preset-id` (labels, grid content, timeline, vibes, triggers, serialization). A preset gets all of them for free.
- **Decoding every frame at import:** simpler, but on the order of 180 MB for a 1,000 × 1,000 file (*unverified* estimate). §7 measures it instead.
- **Exporting `.ild`**, files with several projectors (the projector byte is ignored, and frames play in file order), and the z axis: none of these is in this plan.
- **Live re-import** when the source file changes on disk: the show keeps the bytes it imported.
- **Replace or refactor:** refactor. A preset is added to the registry, `generate-frame-with-params` gains an arity, `write-project!` gains an argument (its 2 callers: `core.clj:318` and `persistent-test`), and the save format gains members that old builds ignore.

## 10. Phases
| Phase | Branch | Owns | Focused tests |
|---|---|---|---|
| I1 read + play | `ilda-import/i1` | `animation/ilda.clj`, `animation/ilda_store.clj`, `presets.clj`, `frame_service.clj:181-249`, `test-resources/ilda-files/`, scorecard | `ilda-test`, `ilda-oracle-test`, `registry-property-test`, `frame-service-test`, `scorecard` |
| I2 the show zip | `ilda-import/i2` | `persistent.clj`, `serialization.clj`, `core.clj` save/load effects, `menu.clj` save/open, open sweep | `persistent-test`, `open-sweep-test`, `migration-test`, `legacy-shows-test` |
| I3 import UI | `ilda-import/i3` | `handlers/ilda.clj`, `handlers.clj` routing, `core.clj` chooser + `:ilda/read`, `preset_bank.clj`, `parameter_controls.clj`, `subs.clj`, `history.clj` label | `ilda-handlers-test`, the read effect test; UI ns `preset-param-editor-test` |

One agent does them in order: I2's round trip and I3's UI test both need I1's store and its oracle file.

## 11. Questions for the owner
- **Q1, what "a sequence of ILDA files" means.** Some tools export an animation as one file per frame, and some as one file holding every frame. Blocks I3.
  - **a ★ Several files chosen together become one clip** that plays them back to back, in filename order (`frame2` before `frame10`). One file per frame and one file of many frames both work. A playlist of separate animations is already possible as separate items on a show's timeline.
  - b. Each chosen file becomes its own item in the cue, side by side. That's easy, but a one-file-per-frame export would draw every frame at once.
  - c. A folder picker: choosing a folder imports every `.ild` in it as one clip. It's quicker for big exports, but you can't pick a subset.
- **Q2, an outside file to test against.** Our own test bytes only check our reader against our own idea of the format. Blocks I1's oracle test.
  - **a ★ Add the ILDA IDTF spec PDF (rev 011) to `docs/` and ILDA's published test-pattern `.ild` to `test-resources/ilda-files/`,** downloaded from ilda.com. Both are freely published.
  - b. You supply `.ild` files exported from the software you use (say which). That's closest to your real shows, but an agent can't fetch them.
  - c. Both.
- **Q3, how fast an ILDA clip plays.** ILDA files have no frame rate of their own. Blocks I1's defaults only.
  - **a ★ 30 frames a second by default, with a "Timing: beats" choice** that stretches one loop over N beats so it locks to the BPM.
  - b. Beats only: everything stays on the beat, but a file made for 30 fps plays at a speed that depends on the BPM.
  - c. Frames a second only: there's no tempo lock.
- **Q4, ILDA on the timeline.** The preset bank also appears in the show editor's browser (`timeline/browser.clj:36`), where presets are dragged onto a track. Blocks nothing in I1-I2.
  - **a ★ I3 imports in the cue editor only.** In the show editor's browser, the ILDA tab lists files the show already has, as draggable clips, and its Import button is hidden. Import a file once in any cue, then drag it into a show.
  - b. Import from the show editor too: the new clip lands at the playhead on the selected track. About half a phase more, plus one UI test.

Reply all ★, or name the ids you'd change.
