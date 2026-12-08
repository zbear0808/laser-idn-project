# ILDA file import

**Status:** Proposed (2026-12-08)   **Last verified against:** 39169412
**Depends on:** none   **Supersedes:** none   **Related findings:** none (no plan or review in `plans/` covers `.ild` files)
**Related plans:** `2026-12-07-text-cues.md` touches the same seams (`presets.clj`, `chain/params.clj` `param-number`, `parameter_controls.clj`, `registry_property_test.clj`, and a NEW `presets/item-label` for cue labels). Its Q2b wants presets that see the show clock, and phase I1 here builds that (`:timed-generator`). Whichever lands second rebases onto the first, and whichever lands first creates `item-label`.

## Start here
Nothing is built yet. The owner answers §11 (Q1 to Q4) first. Then come:
- **I1:** read `.ild` and play it as a preset, cached so a playing clip costs almost nothing per tick. Pure, with no UI.
- **I2:** the show zip carries the files.
- **I3:** Import… in the cue editor, and the cue's label.

I2 comes before I3, so no build that can import a file can also lose it on Save.

"ILDA file" means the ILDA Image Data Transfer Format (IDTF, `.ild`), the standard file that laser software exchanges frames in. It is not the ILDA Digital Network that `idn/` speaks. **One `.ild` file already holds a whole animation:** a run of frames, each with its frame number and the total in its sequence (IDTF rev 011 §1.1, §4.2.7-4.2.8). So "a sequence of ILDA frames" is the ordinary case. The rarer case is a tool that exports one file per frame, which Q1 covers.

**Tier 2** (planning guide): a show's zip gets binary members for the first time (`ilda/<sha-256>.ild`), and a cue's preset gets a param that names them. Must old saved shows still work? ★ No, per the owner's answers on 2026-11-25, 12-03 and 12-04. A show from before this change has no ILDA members and still opens unchanged anyway, because `load-strict` ignores members it isn't asked for (`state/serialization.clj:309-335`). No add-on or bridge reads a show zip or a preset's params. The pin is I2's round-trip test (`ilda-show-round-trip-test`), committed red before I2's writer, together with I1's oracle tests (§8).

**An earlier try** exists on `origin/ilda-backend-implementation-15357850431728961505` (`c9840104`, 2026-02-21, 1,788 commits behind master; it won't merge). Its parser (`backend/ilda.clj`) is a starting point for I1's decoder only:
- It stops at a header whose *total frames* is 0. The spec's end marker is a header whose *number of records* is 0 (§3.1, §4.2.6).
- It fills its palette with white after nine colours, where the spec suggests a 64-colour palette (Appendix A).
- It ignores the projector number, although the spec keeps a palette per projector (§3.4).
- It decodes every frame up front, which costs about 19× the file's size in memory (§7b).
- Its tests check it against its own encoder, so they check nothing outside it.

Its player (`services/ilda_player.clj`, a global atom) and its `multi_engine.clj` hook, which joins the ILDA frame to every projector and bypasses routing, are not reused (§9).

## 1. Current behaviour
- **Nothing reads `.ild`.** Every "ILDA" in `src/` is the IDN protocol (`idn/stream.clj:4`).
- **Presets can't animate by themselves.** A preset is `{:id :name :category :parameters :generator}` (`animation/presets.clj:29-104`), registered in `all-presets` (`:106`) and indexed by `presets-by-id` (`:117`). Its `:generator` gets the merged params only (`generate-frame-with-params`, `:134`), with no time.
- **The render has the time but doesn't pass it on.** `render-preset-instance` (`services/frame_service.clj:181-186`) gets only the item. Its caller `render-item-tree-by-zone` (`:238`) holds the item's `timing-ctx` but doesn't pass it on (`:249`).
- **A timeline clip's time is already local.** `playback/clip-timing-ctx` (`timeline/playback.clj:44-68`) sets `:time-ms` and `:effective-beats` from the clip's own start, and `render-frames` skips a clip whose local beats are negative (`frame_service.clj:522-525`).
- **Each cue renders once a tick.** The show clock (`services/show_clock.clj:17-18`, at 60 Hz on its own thread) renders every playing cue once a tick, and every laser's engine composes its frame from that one render (`:26-29`). The preview is a delay over the same render (`:278`). So a cue's generator runs once a tick, however many lasers draw it.
- **How an item is added.** `cue-chains/create-preset-instance` (`animation/cue_chains.clj:29-50`) makes the item, and `:cue-chain/add-preset` (`events/handlers/cue_chain.clj:61-70`, routed at `:190`) adds it. That event is dispatched from the preset bank's buttons (`views/components/preset_bank.clj:39`), whose tabs are fixed (`:11-15`). The bank appears in the cue editor (`views/dialogs/cue_chain_editor.clj:146`) and the timeline browser (`views/components/visual_editors/timeline/browser.clj:36`).
- **The param editor** switches on `:type` (`views/components/parameter_controls.clj:510-562`): `:choice`, `:ref`, `:ref-list`, `:map-list`, `:step-list`, `:bool`, and a slider for everything else.
- **The file chooser picks one file.** `:fx/show-file-chooser` (`events/core.clj:621-638`, registered at `:928`; `show-chooser` `:614-619`) dispatches `:on-result` with one `:file-path`. A background read follows `:rekordbox/read` (`core.clj:646-656`): a `future`, then `:on-result` with the result or `:error`.
- **A show is a zip of three EDN members** (`persistent/zip-filenames`, `state/persistent.clj:43-47`).
  - **Save:** `save-to` (`events/handlers/menu.clj:211-225`) builds `persistent/project-files` (`persistent.clj:205`). `:project/save` (`core.clj:316-323`, inline on the event thread) calls `write-project!` (`persistent.clj:443`). That writes a staged zip (`ser/save-to-zip!`, `serialization.clj:222-260`, EDN only), refuses it unless `read-project` gives back an `=` map (`persistent.clj:471`), then moves it into place.
  - **Open:** `:project/load` (`core.clj:325-330`) → `read-project` (`persistent.clj:419-432`) → `load-strict` (`serialization.clj:309`), which checks each member's size and CRC-32 (`entry-bytes`, `:293-304`).
- **The fit guard thins dense frames.** Each laser's composed frame goes through `fit-guard/guard` (`animation/fit_guard.clj:213`): a frame of N points at a scan rate r draws about r/N times a second, and below `:min-fps` (default 20, `:23`) it's thinned. Then comes the safety stage. An ILDA frame gets both, as any preset's frame does.

## 2. Root cause
There's no reader for the format, and nowhere to keep a file's bytes so that a saved show still has them. Presets can't see time, which an animation needs. The chooser picks one file, and the show zip holds EDN only.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| The preset model, `all-presets` (`presets.clj:29-123`) | NEW `preset-ilda`, category `:ilda`. As a preset, it already works in every place that handles one: labels (`subs.clj:626`), `grid-content`'s has-content (`cue_chains.clj:70-88`), timeline clips, vibe reactions, copy and paste, undo ("Add Preset", `history.clj:221`) |
| `generate-frame-with-params` (`presets.clj:134`) | Gains a timing-ctx arity that calls `:timed-generator` when the preset has one |
| `create-preset-instance` (`cue_chains.clj:29`) | Makes the ILDA item with `{:params {:files …}}` |
| `:cue-chain/add-preset` shape (`cue_chain.clj:61`) | NEW `:ilda/imported` appends and selects the item the same way, through `h/ensure-item-fields` |
| `t/make-point`, `t/blanked-point` (`animation/types.clj:94`, `:118`) | Decoded points: clamped, with blanking as r=g=b=0 |
| One render per cue per tick (`show_clock.clj:17-29`, `:278`) | Lasers and the preview share one decoded frame; there's no per-laser decode |
| `make-chooser` / `show-chooser` (`core.clj:596-619`) | NEW `:mode :open-multiple` (`showOpenMultipleDialog`), with the result as `:file-paths` |
| `effect-rekordbox-read` pattern (`core.clj:646`) | NEW `:ilda/read`: a future, then `:on-result` with `:files` or `:error` |
| `entry-bytes` (`serialization.clj:293`) | Reads an `ilda/` member with its size and CRC checked |
| `write-project!` stage → verify → move (`persistent.clj:443-485`) | Also writes and verifies the binary members |
| `cue-timing/finite-in` (`animation/cue_timing.clj:50`) | Reads `:fps` and `:beats` from a file |
| `output-errors/report!` / `ok!` (`backend/output_errors.clj:67`, `:83`) | A decode that throws in render is reported per item, the way item effects are (`frame_service.clj:205-210`) |
| fit guard (`fit_guard.clj:213`), `subs/key-cue-warning` (`subs.clj:635`) | Unchanged. A frame too dense for a laser is thinned, and the cue's ⚠ names it (§7b) |
| scorecard (`test/laser_show/perf/scorecard_test.clj`, `scorecard.edn`) | Three NEW metrics (§7b) |

**NEW namespaces:**
- `laser-show.animation.ilda` holds the pure format code: `index` (validate and index bytes), `decode-frame`, `frame-index` (time → frame), and the generator. It's separate from `generators.clj`, which is all fixed shapes, and the format's constants and Appendix A palette need a home of their own.
- `laser-show.animation.ilda-store` is the runtime registry of imported files (bytes, index, decoded frames), keyed by content hash. `animation/` allows registries and caches but no I/O, and this does none: effects hand it the bytes.

## 4. Changes per namespace
- `laser-show.animation.ilda` (NEW):
  - `index [^bytes data]`: reads every section header once and returns `{:frames [{:offset :records :format :palette :projector} …] :points n :skipped-projectors #{…}}`, or throws `ex-info` with `{:reason r :frame i}` (§7).
    - **Palettes:** each frame's `:palette` is the palette in force for its projector when its section starts. That's Appendix A's 64 colours until a format-2 section for that projector replaces it (§3.4).
    - **Projectors:** only the frames of the lowest projector number in the file are kept, and the others are listed in `:skipped-projectors` (Q-free choice, §7).
  - `decode-frame [data frame-entry]` → a LaserFrame vector. It drops z (formats 0 and 4) and maps x and y by `v / 32768.0` (+x right, +y up, as `docs/OUTPUT_DRIVERS.md:31`). A point whose status bit 6 is set is blanked, which wins over its colour; bits 0-5 are never tested (§5.2.4). Colours are `c / 255.0`, with true-colour records in b, g, r order (§5.1.4-5.1.5). All interop is type-hinted (AGENTS: `animation/`).
  - `frame-index [n-frames params timing-ctx]` → a frame number, or nil after the end of `:once` (§7).
  - `ilda-frame [params timing-ctx]` is the timed generator. It reads `:files` (a vector of `{:sha :name :frames}`), finds the global frame across them in order, and returns `(ilda-store/frame sha i)`.
- `laser-show.animation.ilda-store` (NEW):
  - `put! [sha name bytes index]`
  - `entry [sha]` → `{:name :bytes :index}` or nil
  - `bytes-of [shas]` → `{sha bytes}` for the ones it has
  - `frame [sha i]` → the decoded frame, from the file's frame array (§7b). It's decoded on the first call, and every later call returns the same object.
  - It's a `defonce` atom over a map that only grows during a session, so undo, redo and re-pasting never point at bytes that are gone. Decoded frames are cleared under the point budget (§7b); bytes and indexes are not.
- `laser-show.animation.presets` (existing):
  - NEW `preset-ilda` (§7), added to `all-presets`.
  - `generate-frame-with-params` (`:134`) gets a 3-arity `[preset-id params timing-ctx]`. It calls `:timed-generator` when the preset has one, and `:generator` otherwise.
  - NEW `ilda-preset? [item]`.
- `laser-show.services.frame-service` (existing): `render-preset-instance` (`:181`) takes `timing-ctx`, and its caller at `:249` passes it.
- `laser-show.state.persistent` (existing):
  - NEW `ilda-member [sha]` → `"ilda/<sha>.ild"`.
  - NEW `referenced-ilda [state]` → the set of shas in `:files` params of `:ilda` presets anywhere under `owned-paths` (`:176`). It walks with `tree-seq`, so a cue, a group, a show's clip and any later home are all found.
  - `write-project!` (`:443`) becomes `[zip-path files binaries]`, where `binaries` is `{sha bytes}`. Each binary is written as `ilda-member`, and the verify step re-hashes each member it reads back. A sha that `referenced-ilda` names but `binaries` lacks refuses the save, with the file's name in the log.
  - NEW `read-ilda-members [zip-path shas]` → `{sha bytes}`, each read through `entry-bytes` and checked against its own name's hash. It returns what it found, and the caller names what is missing.
- `laser-show.state.serialization` (existing): `save-to-zip!` (`:222`) takes an optional `{member bytes}`, written raw. `entry-bytes` becomes public as `member-bytes`.
- `laser-show.events.core` (existing):
  - `:project/save` (`:316`) gets `:ilda-shas` and passes `(ilda-store/bytes-of shas)` to `write-project!`.
  - `:project/load` (`:325`), on success, reads `read-ilda-members` for the shas that `referenced-ilda` finds in the contents, `index`es and `put!`s each one, then dispatches `:on-loaded` with `:ilda-missing` (names).
  - NEW `:ilda/read` (`effect-ilda-read`): for each path, it refuses files over 64 MiB, then reads, `index`es, hashes (SHA-256, hex) and `put!`s. It dispatches `(merge on-result {:files [{:sha :name :frames} …] :skipped-projectors …})` in natural name order, or `{:error sentence}` naming the first file that failed.
  - `make-chooser`/`show-chooser` get `:open-multiple`.
- `laser-show.events.handlers.menu` (existing): `save-to` (`:211`) adds `:ilda-shas (persistent/referenced-ilda state)` to `:project/save`. `handle-file-project-loaded` (`:184`) shows one notice when `:ilda-missing` is non-empty ("intro.ild isn't in this show; its cue draws nothing").
- `laser-show.events.handlers.ilda` (NEW, routed in `events/handlers.clj`):
  - `:ilda/import` → `:fx/show-file-chooser` with `:mode :open-multiple`, the filter `*.ild`, and `:on-result {:event/type :ilda/chosen :col :row}`.
  - `:ilda/chosen` → `:ilda/read`.
  - `:ilda/imported` → append and select the item (as `cue_chain.clj:61`), with a notice on `:error`, and one when a file's other projectors were skipped.
  - `:ilda/add-existing` → an item for files already in the show (Q4).
- `laser-show.views.components.preset-bank` (existing, `:11`): an `{:id :ilda :label "ILDA"}` tab. It holds an "Import ILDA files…" button (`#ilda-import`) and a button for each file the show already has, through NEW subscription `subs/show-ilda-files` (from `referenced-ilda`'s walk over the context).
- `laser-show.views.components.parameter-controls` (existing, `:510`): NEW `:ilda-files` type, `param-ilda-files`. It's read-only and shows "intro.ild · 916 frames", or "3 files · 360 frames" (`#ilda-files-label`).
- `laser-show.animation.cue-chains/grid-content` (`:70`) and `presets/item-label` (NEW here or from text-cues): an ILDA item's label is its file's name (`ghost.ild`), on the grid cell, the chain list and timeline clips, rather than "ILDA file".
- `laser-show.events.handlers.chain.params` (existing, `:129`): no change. `param-number` already leaves a vector unchanged, and a typed edit can't reach `:files` because its control has no input.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `… :items [i] :params :files` (`[{:sha :name :frames}]`) on an `:ilda` preset, in a cue, group or clip | document (content.edn) | `:ilda/imported`, `:ilda/add-existing` (NEW, `handlers/ilda.clj`) | yes ("Import ILDA", NEW label in `history.clj:221`'s map) |
| `… :params :playback :timing :fps :beats` | document | `:cue-chain/update-preset-param` (`cue_chain.clj:202`), unchanged | yes |
| ILDA bytes and indexes, by sha | runtime registry `ilda-store` | the `:ilda/read` and `:project/load` effects (I/O side) | no: content-addressed, and the document holds only hashes |
| decoded frames, one array per file | runtime cache in `ilda-store` | `ilda-store/frame` on the show clock's thread (and a test-mode preview render) | no |
| `ilda/<sha>.ild` zip members | the show file | the `:project/save` effect | — (Save writes exactly the referenced set, so files no cue uses any more drop out) |

The import is asynchronous. `:ilda/imported` carries the `:col :row` it was asked for, which is stable because the editor's cell is the target, and it appends there whatever has changed meanwhile, as a late `:cue-chain/add-preset` would. Two overlapping imports both land, each as its own item. Nothing goes stale: the event holds hashes, and the bytes are already in the store when it is dispatched.

## 6. Events and effects
| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:ilda/import {:col :row}` | NEW | `#ilda-import` in the ILDA tab (`preset_bank.clj`) | yes → `:fx/show-file-chooser` |
| `:fx/show-file-chooser` `:mode :open-multiple` | extended (`core.clj:621`) | `:ilda/import` | effect (FX thread) |
| `:ilda/chosen {:col :row :file-paths}` | NEW | the chooser's `:on-result` | yes → `:ilda/read` (none when `:file-paths` is empty) |
| `:ilda/read` | NEW effect | `:ilda/chosen` | effect (future) |
| `:ilda/imported {:col :row :files :skipped-projectors \| :error}` | NEW | `:ilda/read` | yes |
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
 :params {:files [{:sha "9f2c…e1" :name "GHOST.ild" :frames 916}]
          :playback :loop :timing :fps :fps 30.0 :beats 4.0}}
```

**The format** (IDTF rev 011, `docs/ILDA_IDTF14_rev011.pdf`; read `docs/ILDA_IDTF14_rev011.md`, its Markdown copy, which the PDF overrides where they differ. The spec numbers bytes from 1, and the offsets below count from 0. Each constant in `animation/ilda.clj` cites its section, as `; IDTF §4.2.6: a header with 0 records ends the file`):
- **Header:** each section is a 32-byte header. Bytes 0-3 are `"ILDA"`, 4-6 are reserved and never tested, 7 is the format code, 8-15 the name, 16-23 the company, 24-25 the number of records (u16, big-endian), 26-27 the frame number, 28-29 the total frames, 30 the projector number, and 31 is reserved (§4).
- **Record sizes:** format 0 is 8 bytes (x y z status index), 1 is 6, 2 is 3 (r g b), 4 is 10 (x y z status b g r), and 5 is 8 (§5.1).
- **Format 3** was never approved (§3.2).
- **End of file:** a header with a point format code and 0 records (§3.1).
- **Status byte:** bit 7 marks the last point and bit 6 is blanking (§5.2.4).

| Bytes | `index` / `decode-frame` |
|---|---|
| one format-5 section, 2 records: (0,0) status 0x00 bgr (0,0,255); (16384,−16384) status 0x40 bgr (0,255,0) | 1 frame: `[[0.0 0.0 1.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0]]` (the blanking bit wins over green) |
| x = −32768, x = 32767 | −1.0 and 0.99997 |
| status 0x3F, lit | lit: bits 0-5 aren't tested |
| format 1 with index i, and no format-2 section before it | Appendix A's colour i |
| a format-2 section of 2 colours for projector 0, then a format-1 frame with index 1 | that section's colour 1; index 5 (past its end) → Appendix A's colour 5 |
| frames for projectors 0 and 1, interleaved | projector 0's frames only; `:skipped-projectors #{1}` |
| a section whose records run past the end of the data | throws `{:reason :truncated :frame 3}` |
| the first 4 bytes are `"LAZR"` (ILDA's own sample `EARTH.ILD`) | throws `{:reason :not-ilda :frame 0}` |
| a format code of 3, or 6 and up | throws `{:reason :format :format 3 :frame k}` |
| the end header first, or only palette sections | throws `{:reason :no-frames}` |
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

Several files chosen together (Q1 ★a): their names sort naturally, so `frame2.ild` comes before `frame10.ild`, and they become one item whose `:files` plays them in that order.

Invariants (each becomes a test):
1. Every decoded coordinate is in −1..1, and every colour channel is in 0..1 (`make-point`).
2. A point with status bit 6 is blanked whatever its colour. No other point is forced dark.
3. `index` either accepts all of a file or throws. An import never adds part of a file.
4. With `:files []`, an unknown sha or a nil frame index, the frame is `[]` and nothing throws.
5. `(identical? (ilda-store/frame sha i) (ilda-store/frame sha i))` while the frame is in the cache. After the cache is cleared, it is `=` to the earlier frame.
6. The frame index is a function of the timing context alone: a restart, a seek on the timeline, or a replay draws the frame that time gives, with no player state.
7. Saving and opening a show gives back the same document and byte-identical members, and Save writes exactly `referenced-ilda`'s set.
8. An ILDA cue's frames reach the engines only through `render-frames`, so the zone, the effects, the fit guard and the safety stage apply to it as they do to a Circle. No safety file changes.

## 7b. Displaying it efficiently
**Measured** (a probe outside the repo, `clj -M:mac-arm` on master `39169412`, Apple M1, 8 cores, 16 GB, JDK 25 (Homebrew), escape analysis on; one other JVM was open but idle, load average 2.75; ILDA's sample files, decoded with `t/make-point` as I1 will):

| File | Size | Frames | Points per frame (min / mean / max) | `index` | Decoding the largest frame | Every frame decoded and kept |
|---|---|---|---|---|---|---|
| `GHOST.ild` | 1.9 MB | 916 | 2 / 252 / 1,545 | 1.4 ms | 51 µs, 248 KB allocated | 35 MB for 231,596 points (≈ 160 B a point, 19× the file) |
| `TEST_30K.ILD` | 11 KB | 1 | 1,415 | 0.03 ms | 51 µs, 228 KB | 0.1 MB |
| `TEST_12K.ILD` | 9.6 KB | 1 | 1,191 | 0.05 ms | 32 µs, 190 KB | — |

For scale, the scorecard's `:tick` (four 1,000-point cues under four effects) allocates 2.9 MB per tick, and `:chain-1fx` (one Intensity on 1,000 points) 114 KB (`scorecard.edn`, escape analysis off, so not directly comparable).

**What follows from it:**
1. **Index once, never per tick.** `index` runs in the `:ilda/read` future and in the load effect (1.4 ms for GHOST), never on the show clock. The tick does only the index arithmetic (`frame-index`) and an array lookup.
2. **Decode a frame the first time it plays, then keep it.** Each file in `ilda-store` gets an `AtomicReferenceArray` of decoded frames, filled on first use (`compareAndSet`, so a race just decodes twice and keeps one). A hit allocates nothing and returns the same immutable vector. A looping clip therefore pays decode cost only on its first pass: at most 51 µs once per frame, 0.3 % of a 16.7 ms tick. After that it pays nothing. Decoding every frame up front instead would cost 19× the file in memory, even for files no cue is playing.
3. **A point budget bounds the cache.** NEW `ilda-store/decoded-point-budget` is 1,000,000 points, about 160 MB at the measured 160 B a point; that this is a fair ceiling for a whole show is *unverified*. When a decode would pass it, the store clears the decoded arrays of every other file, never bytes or indexes. Worst case, those files decode again at about 51 µs a frame. GHOST (231,596 points) and four like it fit entirely.
4. **One decode serves every laser and the preview.** The show clock renders a cue once a tick (`show_clock.clj:17-18`), and each engine and the preview read that render (`:26-29`, `:278`). Nothing is decoded per laser.
5. **Points are drawn as the file has them.** An ILDA frame is already galvo samples (§2.4: "directly sent to the galvanometer scanners… NOT raw vector information"), so nothing resamples or interpolates it. A frame denser than a laser can scan at `:min-fps` is thinned by the existing fit guard (`fit_guard.clj:213`). For example, GHOST's 1,545-point frame at 30 kpps draws at 19.4 fps, below the default 20, so it's thinned to 1,500. The cue's ⚠ then says so (`subs/key-cue-warning`, `subs.clj:635`). Nothing new is needed.
6. **Playback never waits for the laser.** The frame comes from the clock (inv. 6), so a laser that draws slower than the clip's frame rate skips frames, the way video does, and the show doesn't slow down.
7. **The preview draws the same frame** (`views/components/preview.clj:119`). 1,545 points is in the range presets already reach (Spiral, Wave up to 256 a preset, several presets per cue).
8. **Save and Open stay inline on the event thread,** as today (`core.clj:316`, `:325`). That's an extra 2 MB written, re-read and hashed per GHOST-sized file. I2 quotes a probe of saving and opening a show with ten copies of GHOST (named machine and load). The effect moves off the event thread only if that probe passes 250 ms, and then as its own plan, since Save's ordering with `:recent/remember` depends on it being inline (`2026-12-04-default-project.md`, review fix `0c6398ac`).

**Scorecard** (I1 adds them, baselines counted with escape analysis off in the commit that adds them):
- `:ilda-decode`: `decode-frame` on GHOST's 1,545-point frame
- `:ilda-frame-hit`: `ilda-frame` on a cached frame, expected to be near 0 bytes
- `:tick-ilda`: `show-clock/tick!` with one looping GHOST cue, its cache warm

**Hardware** (added to `plans/2026-11-25-manual-checks.md` in I1): `TEST_12K.ILD` and `TEST_30K.ILD` on a real projector at 12 and 30 kpps. These test patterns are made to show scanner overshoot at their rate, which loopback can't.

## 8. Tests
- `laser-show.animation.ilda-test` (NEW):
  - `index-reads-each-format-test` (formats 0, 1, 2, 4 and 5, built from the spec's tables)
  - `palette-section-replaces-standard-test`
  - `projectors-kept-and-skipped-test`
  - `status-bits-test` (inv. 2, the 0x3F row)
  - `bad-files-throw-whole-test` (inv. 3)
  - `coords-and-colours-in-range-test` (inv. 1, seeded random bytes, `ILDA_FUZZ_SEED`/`ILDA_FUZZ_SEEDS`)
  - `frame-index-test` (the table, inv. 6)
  - `multi-file-frame-test`
  - `missing-sha-draws-nothing-test` (inv. 4)
- `laser-show.animation.ilda-store-test` (NEW): `frame-hit-is-identical-test` (inv. 5), `budget-clears-other-files-test` (a budget of 10 points in the test), `racing-decodes-keep-one-test`.
- `laser-show.animation.ilda-oracle-test` (NEW, Q2): the files in `test-resources/ilda-files/`, checked against what their own headers state, which no code of ours wrote:
  - `GHOST.ild`: 916 frames, each section's total-frames field 916, 231,596 points, min 2 and max 1,545 per frame
  - `TEST_12K.ILD`: 1 frame of 1,191 points
  - `TEST_30K.ILD`: 1 frame of 1,415 points
  - `EARTH.ILD`: `:not-ilda`

  Like `idn-reference`, these files are never edited to make a test pass (an `Oracle-change:` trailer).
- `laser-show.animation.registry-property-test` (existing): `every-preset-draws-in-range-test` (`:376`) covers `:ilda` with the store primed from GHOST, and with `:files []`.
- `laser-show.services.frame-service-test` (existing file, NEW var `ilda-item-follows-cue-time-test`): the frame at `:time-ms` 0 and 1000 is frame 0 and frame 30, and a clip uses its local time.
- `laser-show.perf.scorecard-test` (existing): the three metrics of §7b.
- `laser-show.state.persistent-test` (existing file, NEW vars):
  - `ilda-show-round-trip-test` (inv. 7; committed red before I2)
  - `save-refuses-missing-ilda-bytes-test`
  - `unreferenced-ilda-dropped-on-save-test`
  - `tampered-ilda-member-is-missing-test` (its name and hash disagree)
- `laser-show.events.ilda-handlers-test` (NEW): `imported-appends-and-selects-test`, `import-error-shows-notice-test`, `skipped-projectors-notice-test`, `empty-choice-does-nothing-test`, `import-is-one-undo-step-test`.
- `laser-show.events.ilda-read-effect-test` (NEW): natural sort order, the 64 MiB refusal, and one bad file failing the whole batch with its name.
- `laser-show.services.open-sweep-test` (existing, fixture `:73`): a `[0 2]` cue gains an `:ilda` item, and the sweep makes `:fps`, `:beats` and `:files` bad.
- `laser-show.ui-test.preset-param-editor-test` (existing ns, NEW var `ilda-import-test`): the chooser is stubbed to return GHOST's path.
  - Click `#ilda-import`, then wait for an `:ilda` item in the cell, for `#ilda-files-label` to read "GHOST.ild · 916 frames", and for the cell's label to read "GHOST.ild".
  - Then save to a temp zip, open it, and wait for the item to render a non-empty frame.
- **Contact sheet** (AGENTS: a change to `animation/` or `frame_service.clj`): GHOST at frames 0, 458 and 915, `TEST_30K`, and `:once` past its end. Before the change, an ILDA cue draws nothing. The as-built note names both sheets.

## 9. Out of scope / alternatives considered
- **The old branch's design:** a global player atom that `multi_engine.clj` joins to every projector's frame. It skips zones, cue triggering, effects and the timeline, and it reaches into the engine beside the safety stage. Not reused.
- **A new item type `:ilda`** instead of a preset: about 24 sites in 14 files switch on `:type :preset` or read `:preset-id` (labels, grid content, timeline, vibes, triggers, serialization). A preset gets all of them for free.
- **Decoding every frame at import:** simpler, but 35 MB for GHOST (§7b) whether or not it plays.
- **Decoding into primitive arrays** (`double[]` a frame) and making points per tick: about 5× smaller in the cache, but every tick would then allocate the point vectors that a cached frame doesn't (248 KB for GHOST's largest), and the whole pipeline takes vectors.
- **Choosing which projector's frames to play:** most files have only projector 0 (all 11 of ILDA's samples do). The notice says what was skipped. A picker is a later change.
- **Exporting `.ild`,** the z axis, and live re-import when the source file changes on disk: the show keeps the bytes it imported.
- **Replace or refactor:** refactor. A preset is added to the registry, `generate-frame-with-params` gains an arity, `write-project!` gains an argument (its 2 callers are `core.clj:318` and `persistent-test`), and the save format gains members that old builds ignore.

## 10. Phases
| Phase | Branch | Owns | Focused tests |
|---|---|---|---|
| I1 read + play | `ilda-import/i1` | `animation/ilda.clj`, `animation/ilda_store.clj`, `presets.clj`, `frame_service.clj:181-249`, `test-resources/ilda-files/`, the scorecard, manual checks (the spec's two files in `docs/` are already committed) | `ilda-test`, `ilda-store-test`, `ilda-oracle-test`, `registry-property-test`, `frame-service-test`, `scorecard` |
| I2 the show zip | `ilda-import/i2` | `persistent.clj`, `serialization.clj`, `core.clj` save/load effects, `menu.clj` save/open, open sweep | `persistent-test`, `open-sweep-test`, `migration-test`, `routing.legacy-shows-test` |
| I3 import UI | `ilda-import/i3` | `handlers/ilda.clj`, `handlers.clj` routing, `core.clj` chooser + `:ilda/read`, `preset_bank.clj`, `parameter_controls.clj`, `cue_chains.clj` `grid-content`, `subs.clj`, `history.clj` label | `ilda-handlers-test`, `ilda-read-effect-test`; UI ns `preset-param-editor-test` |

One agent does them in order, alone on the machine for I1's scorecard and I2's save probe. I2's round trip and I3's UI test both need I1's store and its oracle files.

## 11. Questions for the owner
- **Q1, files chosen together.** A single `.ild` is already a whole animation, and that's the usual case, which every option below plays as one clip. This question is only about tools that export one file per frame. Blocks I3.
  - **a ★ Several files chosen together become one clip** that plays them back to back, in filename order (`frame2` before `frame10`). A playlist of separate animations is already possible as separate items on a show's timeline.
  - b. Each chosen file becomes its own item in the cue, side by side. That's simpler, but a one-file-per-frame export would draw every frame at once.
  - c. A folder picker: choosing a folder imports every `.ild` in it as one clip. It's quicker for big exports, but you can't pick a subset.
- **Q2, the sample files to test against.** The spec is already settled: you asked for it on 2026-12-08, and it's in `docs/` as the PDF plus a Markdown copy for agents. ILDA also publishes a zip of 11 sample files. Among them are `GHOST.ild` (a 916-frame animation, 1.9 MB), the 12K and 30K test patterns, and `EARTH.ILD`, which isn't ILDA at all, so it tests the refusal. All of them use the palette formats 0 and 1, so none covers the full-colour formats 4 and 5 that most modern software writes. Blocks I1's oracle test.
  - **a ★ Commit GHOST, TEST_12K, TEST_30K and EARTH to `test-resources/ilda-files/` (about 1.9 MB),** and test formats 4 and 5 against bytes built from the spec's tables until a real file comes.
  - b. As a, plus a format-5 file you export from the software you use (say which). This is the only outside check of full colour.
  - c. Commit only the small files (skip GHOST's 1.9 MB). The many-frame oracle and the cache test then use a file that our own code builds.
- **Q3, how fast a clip plays.** The format has no frame rate ("does not include show information such as timing of frames", §1.1). Blocks I1's defaults only.
  - **a ★ 30 frames a second by default, with a "Timing: beats" choice** that stretches one loop over N beats so it locks to the BPM.
  - b. Beats only: everything stays on the beat, but a file made for 30 fps plays at a speed that depends on the BPM.
  - c. Frames a second only: there's no tempo lock.
- **Q4, ILDA on the timeline.** The preset bank also appears in the show editor's browser (`timeline/browser.clj:36`), where presets are dragged onto a track. Blocks nothing in I1-I2.
  - **a ★ I3 imports in the cue editor only.** In the show editor's browser, the ILDA tab lists the files the show already has, as draggable clips, and hides its Import button. Import a file once in any cue, then drag it into a show.
  - b. Import from the show editor too: the new clip lands at the playhead on the selected track. About half a phase more, plus one UI test.

Reply all ★, or name the ids you'd change.
