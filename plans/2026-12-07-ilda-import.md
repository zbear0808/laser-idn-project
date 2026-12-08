# ILDA file import

**Status:** Done (2026-12-08; I1 `cf1e5eb2`, I2 `a851e39f`, I3 `de487189`, I4 `b73875c2`, review fixes `2ae13de5`; as built in §12)   **Last verified against:** 2ae13de5
**Depends on:** none   **Supersedes:** none   **Related findings:** none (no plan or review in `plans/` covers `.ild` files)
**Related plans:** `2026-12-07-text-cues.md` touches the same seams (`presets.clj`, `chain/params.clj` `param-number`, `parameter_controls.clj`, `registry_property_test.clj`, a NEW `presets/item-label` for cue labels, and its Q4b, a param editor for show clips). Its Q2b wants presets that see the show clock, and phase I1 here builds that (`:timed-generator`). I4 here builds the clip param editor. Whichever lands second rebases onto the first, and whichever lands first creates `item-label`.

## Start here
The owner answered §11 on 2026-12-08: one file per clip (Q1), published files to test against (Q2), 30 fps with a beats option (Q3), and import into the timeline too (Q4). Next is I1. Each phase has its own branch; see §10.
- **I1:** read `.ild` and play it as a preset, cached so a playing clip costs almost nothing per tick. Pure, with no UI.
- **I2:** the show zip carries the files.
- **I3:** Import… in the cue editor, and the cue's label.
- **I4:** Import… and drag in the show editor, plus a clip param editor so an ILDA clip's playback and timing can be changed there.

I2 comes before I3 and I4, so no build that can import a file can also lose it on Save.

"ILDA file" means the ILDA Image Data Transfer Format (IDTF, `.ild`), the standard file that laser software exchanges frames in. It is not the ILDA Digital Network that `idn/` speaks. **One `.ild` file holds a whole animation:** a run of frames, each with its frame number and the total in its sequence (IDTF rev 011 [§1.1](../docs/ILDA_IDTF14_rev011.md#sec-1-1), [§4.2.7-4.2.8](../docs/ILDA_IDTF14_rev011.md#sec-4-2-7)). That single file is the sequence this plan plays. Joining several files into one clip is out of scope (Q1).

**The spec:** `docs/ILDA_IDTF14_rev011.pdf`. Read `docs/ILDA_IDTF14_rev011.md`, its Markdown transcription with an anchor on every section (`#sec-4-2-6`). The PDF wins where the two differ.

**Tier 2** (planning guide): a show's zip gets binary members for the first time (`ilda/<sha-256>.ild`), and a cue's preset gets a param that names them. Must old saved shows still work? ★ No, per the owner's answers on 2026-11-25, 12-03 and 12-04. A show from before this change has no ILDA members and still opens unchanged anyway, because `load-strict` ignores members it isn't asked for (`state/serialization.clj:309-335`). No add-on or bridge reads a show zip or a preset's params. The pin is I2's round-trip test (`ilda-show-round-trip-test`), committed red before I2's writer, together with I1's oracle tests (§8).

**An earlier try** exists on `origin/ilda-backend-implementation-15357850431728961505` (`c9840104`, 2026-02-21, 1,788 commits behind master; it won't merge). Its parser (`backend/ilda.clj`) is a starting point for I1's decoder only:
- It stops at a header whose *total frames* is 0. The end marker is a header whose *number of records* is 0 ([§3.1](../docs/ILDA_IDTF14_rev011.md#sec-3-1), [§4.2.6](../docs/ILDA_IDTF14_rev011.md#sec-4-2-6)). Total frames can't be trusted anyway: one published file says 56 and holds 57 (§7).
- It fills its palette with white after nine colours, where the spec suggests a 64-colour palette ([Appendix A](../docs/ILDA_IDTF14_rev011.md#appendix-a)).
- It ignores the projector number, although the spec keeps a palette per projector ([§3.4](../docs/ILDA_IDTF14_rev011.md#sec-3-4)).
- It decodes every frame up front, which costs about 19× the file's size in memory (§7b).
- Its tests check it against its own encoder, so they check nothing outside it.

Its player (`services/ilda_player.clj`, a global atom) and its `multi_engine.clj` hook, which joins the ILDA frame to every projector and bypasses routing, are not reused (§9).

## 1. Current behaviour
- **Nothing reads `.ild`.** Every "ILDA" in `src/` is the IDN protocol (`idn/stream.clj:4`).
- **Presets can't animate by themselves.** A preset is `{:id :name :category :parameters :generator}` (`animation/presets.clj:29-104`), registered in `all-presets` (`:106`) and indexed by `presets-by-id` (`:117`). Its `:generator` gets the merged params only (`generate-frame-with-params`, `:134`), with no time.
- **The render has the time but doesn't pass it on.** `render-preset-instance` (`services/frame_service.clj:181-186`) gets only the item. Its caller `render-item-tree-by-zone` (`:238`) holds the item's `timing-ctx` but doesn't pass it on (`:249`).
- **A timeline clip's time is already local.** `playback/clip-timing-ctx` (`timeline/playback.clj:44-68`) sets `:time-ms` and `:effective-beats` from the clip's own start, and `render-frames` skips a clip whose local beats are negative (`frame_service.clj:522-525`). A show plays at `playback/cue-bpm` (`playback.clj:23-29`): its locked tempo, else the global BPM.
- **Each cue renders once a tick.** The show clock (`services/show_clock.clj:17-18`, at 60 Hz on its own thread) renders every playing cue once a tick, and every laser's engine composes its frame from that one render (`:26-29`). The preview is a delay over the same render (`:278`).
- **Adding to a grid cue.** `cue-chains/create-preset-instance` (`animation/cue_chains.clj:29-50`) makes the item, and `:cue-chain/add-preset` (`events/handlers/cue_chain.clj:61-70`, routed at `:190`) adds it, always with default params (`:63` passes `{}`). That event is dispatched from the preset bank's buttons (`views/components/preset_bank.clj:39`), whose tabs are fixed (`:11-15`). The bank is in the cue editor (`views/dialogs/cue_chain_editor.clj:146`).
- **Adding to a show.**
  - The same bank is in the show editor's browser (`views/components/visual_editors/timeline/browser.clj:36-46`). A click dispatches `:timeline/add-preset-to-track` with `:show-id :track-id` (`:44-46`).
  - Its handler (`events/handlers/timeline.clj:368-383`, routed at `:683`) applies the model op `:add-clip` at the cursor and moves the cursor to the clip's end.
  - `:add-clip` (`timeline/model.clj:1247-1254`) makes the clip with `create-preset-instance` and default params, and `:timeline/duration` from `(:length o)` else `default-clip-length` (4 beats, `:178`).
  - A drag from the bank carries `{:kind :preset :id kw :category}` (`timeline/drop.clj:12-20`), and `preset-target` (`:27-40`) turns the drop into the same event with `:track-id :start`.
- **A show clip's params can't be edited.** The clip inspector (`timeline/inspector.clj:97`) shows track, take, times and effects, and no params. No model op changes a clip's params (`op-types`, `model.clj:1305-1314`).
- **The param editor** switches on `:type` (`views/components/parameter_controls.clj:510-562`): `:choice`, `:ref`, `:ref-list`, `:map-list`, `:step-list`, `:bool`, and a slider for everything else. `param-controls-list` (`:564`) renders a preset's whole list.
- **The file chooser picks one file.** `:fx/show-file-chooser` (`events/core.clj:621-638`, registered at `:928`) dispatches `:on-result` with `:file-path`. A background read follows `:rekordbox/read` (`core.clj:646-656`): a `future`, then `:on-result` with the result or `:error`.
- **A show is a zip of three EDN members** (`persistent/zip-filenames`, `state/persistent.clj:43-47`).
  - **Save:** `save-to` (`events/handlers/menu.clj:211-225`) builds `persistent/project-files` (`persistent.clj:205`). `:project/save` (`core.clj:316-323`, inline on the event thread) calls `write-project!` (`persistent.clj:443`). That writes a staged zip (`ser/save-to-zip!`, `serialization.clj:222-260`, EDN only), refuses it unless `read-project` gives back an `=` map (`persistent.clj:471`), then moves it into place.
  - **Open:** `:project/load` (`core.clj:325-330`) → `read-project` (`persistent.clj:419-432`) → `load-strict` (`serialization.clj:309`), which checks each member's size and CRC-32 (`entry-bytes`, `:293-304`).
- **The fit guard thins dense frames.** Each laser's composed frame goes through `fit-guard/guard` (`animation/fit_guard.clj:213`): a frame of N points at a scan rate r draws about r/N times a second, and below `:min-fps` (default 20, `:23`) it's thinned. Then comes the safety stage. An ILDA frame gets both, as any preset's frame does.

## 2. Root cause
There's no reader for the format, and nowhere to keep a file's bytes so that a saved show still has them. Presets can't see time, which an animation needs. Neither add path (grid or show) can make an item with params other than the defaults, and a show clip's params can't be edited at all. The show zip holds EDN only.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| The preset model, `all-presets` (`presets.clj:29-123`) | NEW `preset-ilda`, category `:ilda`. As a preset, it already works in every place that handles one: labels (`subs.clj:626`), `grid-content`'s has-content (`cue_chains.clj:70-88`), timeline clips, vibe reactions, copy and paste, undo |
| `generate-frame-with-params` (`presets.clj:134`) | Gains a timing-ctx arity that calls `:timed-generator` when the preset has one |
| `:cue-chain/add-preset` (`cue_chain.clj:61`) | Takes an optional `:params`, merged over the defaults. The import ends by dispatching it, so there's no ILDA-only add |
| `:timeline/add-preset-to-track` (`timeline.clj:368`) and `:add-clip` (`model.clj:1247`) | Take an optional `:params` (and `:add-clip` already takes `:length`). The timeline import ends by dispatching it; a drag of a show's file carries `:params` in its payload |
| `t/make-point`, `t/blanked-point` (`animation/types.clj:94`, `:118`) | Decoded points: clamped, with blanking as r=g=b=0 |
| One render per cue per tick (`show_clock.clj:17-29`, `:278`) | Lasers and the preview share one decoded frame |
| `:fx/show-file-chooser` (`core.clj:621`) | Unchanged: one `.ild`, through `:extension-filters` |
| `effect-rekordbox-read` pattern (`core.clj:646`) | NEW `:ilda/read`: a future, then `:on-result` with `:file` or `:error` |
| `entry-bytes` (`serialization.clj:293`) | Reads an `ilda/` member with its size and CRC checked |
| `write-project!` stage → verify → move (`persistent.clj:443-485`) | Also writes and verifies the binary members |
| `param-controls-list` (`parameter_controls.clj:564`) | The clip inspector's params, the same controls as the cue editor's |
| `apply-op-to-state` (`timeline.clj:134`), `op-types` (`model.clj:1305`), op descriptions (`model.clj:1435`) | NEW op `:set-clip-param`, so a clip param edit is one undo step labelled like the other ops |
| `playback/cue-bpm` (`playback.clj:23`) | A new clip's length in beats from the file's frame count at the show's tempo |
| `cue-timing/finite-in` (`animation/cue_timing.clj:50`) | Reads `:fps` and `:beats` from a file |
| `output-errors/report!` / `ok!` (`backend/output_errors.clj:67`, `:83`) | A decode that throws in render is reported per item, the way item effects are (`frame_service.clj:205-210`) |
| fit guard (`fit_guard.clj:213`), `subs/key-cue-warning` (`subs.clj:635`) | Unchanged. A frame too dense for a laser is thinned, and the cue's ⚠ names it (§7b) |
| scorecard (`test/laser_show/perf/scorecard_test.clj`, `scorecard.edn`) | Three NEW metrics (§7b) |

**NEW namespaces:**
- `laser-show.animation.ilda` holds the pure format code: `index` (validate and index bytes), `decode-frame`, `frame-index` (time → frame), `play-beats` (a clip's natural length), and the generator. It's separate from `generators.clj`, which is all fixed shapes, and the format's constants and Appendix A palette need a home of their own.
- `laser-show.animation.ilda-store` is the runtime registry of imported files (bytes, index, decoded frames), keyed by content hash. `animation/` allows registries and caches but no I/O, and this does none: effects hand it the bytes.
- `laser-show.events.handlers.ilda` holds the import's three events. It's separate from `cue_chain.clj` and `timeline.clj`, which both get their item through a `:dispatch` from it.

## 4. Changes per namespace
- `laser-show.animation.ilda` (NEW):
  - `index [^bytes data]`: reads every section header once and returns `{:frames [{:offset :records :format :palette :projector} …] :points n :skipped-projectors #{…}}`, or throws `ex-info` with `{:reason r :frame i}` (§7).
    - **Counting:** the frame count is the number of point sections read; the header's total-frames field is never trusted (§7).
    - **Palettes:** each frame's `:palette` is the palette in force for its projector when its section starts: Appendix A's 64 colours until a format-2 section for that projector replaces it ([§3.4](../docs/ILDA_IDTF14_rev011.md#sec-3-4)).
    - **Projectors:** only the frames of the lowest projector number in the file are kept, and the others are listed in `:skipped-projectors`.
  - `decode-frame [data frame-entry]` → a LaserFrame vector. It drops z (formats 0 and 4) and maps x and y by `v / 32768.0` (+x right and +y up, as in `docs/OUTPUT_DRIVERS.md:31` and [§5.2.1-5.2.2](../docs/ILDA_IDTF14_rev011.md#sec-5-2-1)). A point whose status bit 6 is set is blanked, which wins over its colour; bits 0-5 are never tested ([§5.2.4](../docs/ILDA_IDTF14_rev011.md#sec-5-2-4)). Colours are `c / 255.0`, with true-colour records in b, g, r order ([§5.1.4-5.1.5](../docs/ILDA_IDTF14_rev011.md#sec-5-1-4)). All interop is type-hinted (AGENTS: `animation/`).
  - `frame-index [n-frames params timing-ctx]` → a frame number, or nil after the end of `:once` (§7).
  - `play-beats [frames params bpm]` → the beats one play of the file takes: `frames / fps × bpm / 60` under `:timing :fps`, and `:beats` under `:timing :beats`.
  - `ilda-frame [params timing-ctx]` is the timed generator: `(ilda-store/frame (:sha file) (frame-index …))` for the item's `:file`.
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
  - NEW `referenced-ilda [state]` → the set of shas in the `:file` params of `:ilda` presets anywhere under `owned-paths` (`:176`). It walks with `tree-seq`, so a cue, a group, a show's clip and any later home are all found.
  - `write-project!` (`:443`) becomes `[zip-path files binaries]`, where `binaries` is `{sha bytes}`. Each binary is written as `ilda-member`, and the verify step re-hashes each member it reads back. A sha that `referenced-ilda` names but `binaries` lacks refuses the save, with the file's name in the log.
  - NEW `read-ilda-members [zip-path shas]` → `{sha bytes}`, each read through `entry-bytes` and checked against its own name's hash. It returns what it found, and the caller names what is missing.
- `laser-show.state.serialization` (existing): `save-to-zip!` (`:222`) takes an optional `{member bytes}`, written raw. `entry-bytes` becomes public as `member-bytes`.
- `laser-show.events.core` (existing):
  - `:project/save` (`:316`) gets `:ilda-shas` and passes `(ilda-store/bytes-of shas)` to `write-project!`.
  - `:project/load` (`:325`), on success, reads `read-ilda-members` for the shas that `referenced-ilda` finds in the contents, `index`es and `put!`s each one, then dispatches `:on-loaded` with `:ilda-missing` (names).
  - NEW `:ilda/read` (`effect-ilda-read`): it refuses a file over 64 MiB, then reads, `index`es, hashes (SHA-256, hex) and `put!`s. It dispatches `(merge on-result {:file {:sha :name :frames} :skipped-projectors …})`, or `{:error sentence}` naming the file.
- `laser-show.events.handlers.menu` (existing): `save-to` (`:211`) adds `:ilda-shas (persistent/referenced-ilda state)` to `:project/save`. `handle-file-project-loaded` (`:184`) shows one notice when `:ilda-missing` is non-empty ("GHOST.ild isn't in this show; its cue draws nothing").
- `laser-show.events.handlers.ilda` (NEW, routed in `events/handlers.clj`):
  - `:ilda/import {:then ev}`: `ev` is the add event the import ends with. It's `{:event/type :cue-chain/add-preset :col :row}` from the cue editor, or `{:event/type :timeline/add-preset-to-track :show-id :track-id}` from the show editor. The handler returns `:fx/show-file-chooser` (filter `*.ild`) with `:on-result {:event/type :ilda/chosen :then ev}`.
  - `:ilda/chosen` → `:ilda/read` (nothing when `:file-path` is nil).
  - `:ilda/imported`:
    - `:dispatch (assoc then :item-id :ilda :params {:file file})`, plus, for the timeline, `:length (ilda/play-beats …)` at `playback/cue-bpm`.
    - A notice on `:error`, and a notice when the file's other projectors were skipped.
    - It changes no state itself, so the add it dispatches is the one undo step.
- `laser-show.events.handlers.cue-chain` (existing, `:61`): `handle-cue-chain-add-preset` passes the event's `:params` to `create-preset-instance` (`:63`, today `{}`).
- `laser-show.events.handlers.timeline` (existing):
  - `handle-add-preset-to-track` (`:368`) passes `:params` and `:length` into the `:add-clip` op.
  - NEW `:timeline/update-clip-param {:show-id :clip-id :param-key :value}` → `apply-op-to-state` with `:set-clip-param`, with `:history/description` from the op's label.
- `laser-show.timeline.model` (existing):
  - `:add-clip` (`:1247`) passes `{:params (:params o)}` to `create-preset-instance`.
  - NEW op `:set-clip-param` in `apply-op*` (`:1229`), `op-types` (`:1305`) and the descriptions (`:1435`, "Edit Clip"): it sets one key of a clip's `:params` and leaves the cue identical when the clip is gone.
- `laser-show.views.components.preset-bank` (existing, `:11`):
  - An `{:id :ilda :label "ILDA"}` tab. It holds an "Import ILDA file…" button (`#ilda-import`) and one button per file the show already has, through NEW subscription `subs/show-ilda-files` (from `referenced-ilda`'s walk over the context).
  - A new prop, `:import-then`, is the `:then` its import ends with. In the show editor's browser, the file buttons are drag sources whose payload carries `:params`.
- `laser-show.views.components.visual-editors.timeline.drop` (existing): `valid-payload?` (`:12`) accepts an optional `:params` map, and `preset-target` (`:27`) passes it on the event.
- `laser-show.views.components.visual-editors.timeline.browser` (existing, `:36`): passes `:import-then {:event/type :timeline/add-preset-to-track :show-id :track-id insert-track-id}`. Import is disabled with "Add a track first" when there's no insert track, as clicking a preset is (`:31-33`).
- `laser-show.views.components.visual-editors.timeline.inspector` (existing, `:97`): a PARAMS section in `clip-section` for a preset clip. It uses `param-controls-list` with the preset's specs, and `:on-change-event {:event/type :timeline/update-clip-param :show-id :clip-id}`.
- `laser-show.views.components.parameter-controls` (existing, `:510`): NEW `:ilda-file` type, `param-ilda-file`. It's read-only and shows "GHOST.ild · 916 frames" (`#ilda-file-label`).
- `laser-show.animation.cue-chains/grid-content` (`:70`) and `presets/item-label` (NEW here or from text-cues): an ILDA item's label is its file's name (`GHOST.ild`), on the grid cell, the chain list and timeline clips (`timeline/draw.clj:25-29`), rather than "ILDA file".
- `laser-show.events.handlers.chain.params` (existing, `:129`): no change. `param-number` already leaves a map unchanged, and a typed edit can't reach `:file` because its control has no input.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `… :params :file` (`{:sha :name :frames}`) on an `:ilda` preset, in a cue or group | document (content.edn) | `:cue-chain/add-preset` with `:params` (`cue_chain.clj:61`), dispatched by `:ilda/imported` or a file button | yes ("Add Preset", `history.clj:221`) |
| the same on a show's clip | document | `:timeline/add-preset-to-track` → `:add-clip` (`timeline.clj:368`, `model.clj:1247`) | yes ("Add Clip") |
| `… :params :playback :timing :fps :beats` on a grid item | document | `:cue-chain/update-preset-param` (`cue_chain.clj:202`), unchanged | yes |
| the same on a clip | document | NEW `:timeline/update-clip-param` → `:set-clip-param` | yes ("Edit Clip") |
| ILDA bytes and indexes, by sha | runtime registry `ilda-store` | the `:ilda/read` and `:project/load` effects (I/O side) | no: content-addressed, and the document holds only hashes |
| decoded frames, one array per file | runtime cache in `ilda-store` | `ilda-store/frame` on the show clock's thread (and a test-mode preview render) | no |
| `ilda/<sha>.ild` zip members | the show file | the `:project/save` effect | — (Save writes exactly the referenced set, so a file no cue uses any more drops out) |

The import is asynchronous, so the `:then` it ends with carries only stable targets (`:col :row`, or `:show-id :track-id`), never a value read when the button was pressed. The add handler reads the current state when it runs: the cursor, and whether the show and track still exist. If the track is gone, `:add-clip` adds nothing (`timeline.clj:376-377`), and the bytes stay in the store for the next try. Two overlapping imports both land, each as its own item.

## 6. Events and effects
| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:ilda/import {:then ev}` | NEW | `#ilda-import` in the ILDA tab (`preset_bank.clj`), in the cue editor and the show browser | yes → `:fx/show-file-chooser` |
| `:fx/show-file-chooser` | yes (`core.clj:621`) | `:ilda/import` | effect (FX thread) |
| `:ilda/chosen {:then :file-path}` | NEW | the chooser's `:on-result` | yes → `:ilda/read` |
| `:ilda/read` | NEW effect | `:ilda/chosen` | effect (future) |
| `:ilda/imported {:then :file :skipped-projectors \| :error}` | NEW | `:ilda/read` | yes → `:dispatch` of `then` |
| `:cue-chain/add-preset` + `:params` | extended (`cue_chain.clj:61`) | `:ilda/imported`; a file button (`preset_bank.clj`) | yes |
| `:timeline/add-preset-to-track` + `:params :length` | extended (`timeline.clj:368`) | `:ilda/imported`; a file button's click or drop (`drop.clj:27`) | yes |
| `:timeline/update-clip-param` | NEW | the clip inspector's PARAMS (`inspector.clj:97`) | yes |
| `:project/save` `:ilda-shas` | extended (`core.clj:316`) | `save-to` (`menu.clj:221`) | effect (inline) |
| `:project/load` → `:on-loaded :ilda-missing` | extended (`core.clj:325`) | `handle-file-open-result` (`menu.clj:146`) | effect (inline) |

## 7. Data examples and invariants
The preset and an item:
```clojure
{:id :ilda :name "ILDA file" :category :ilda
 :parameters [{:key :file :label "File" :type :ilda-file :default nil}
              {:key :playback :label "Playback" :type :choice :choices [:loop :once :bounce] :default :loop}
              {:key :timing :label "Timing" :type :choice :choices [:fps :beats] :default :fps}
              (float-param :fps "Frame rate" 30.0 1.0 120.0)
              (float-param :beats "Beats per loop" 4.0 0.25 64.0)]
 :timed-generator ilda/ilda-frame}

{:type :preset :id #uuid "…" :preset-id :ilda :effects [] :enabled? true
 :params {:file {:sha "9f2c…e1" :name "GHOST.ild" :frames 916}
          :playback :loop :timing :fps :fps 30.0 :beats 4.0}}
```

The timeline import, as events:
```clojure
{:event/type :ilda/import :then {:event/type :timeline/add-preset-to-track :show-id #uuid "s1" :track-id #uuid "t1"}}
;; chooser → :ilda/chosen → :ilda/read → :ilda/imported {:then … :file {:sha "9f2c…" :name "GHOST.ild" :frames 916}}
;; which dispatches, at the show's 120 BPM (916 / 30 × 120 / 60 = 61.07 beats):
{:event/type :timeline/add-preset-to-track :show-id #uuid "s1" :track-id #uuid "t1"
 :item-id :ilda :params {:file {:sha "9f2c…" :name "GHOST.ild" :frames 916}} :length 61.07}
```

**The format** (IDTF rev 011; the spec numbers bytes from 1, and the offsets below count from 0. Each constant in `animation/ilda.clj` cites its section, as `; IDTF §4.2.6: a header with 0 records ends the file`):
- **Header:** each section is a 32-byte header ([§4](../docs/ILDA_IDTF14_rev011.md#sec-4)). Bytes 0-3 are `"ILDA"`, 4-6 are reserved and never tested, 7 is the format code, 8-15 the name, 16-23 the company, 24-25 the number of records (u16, big-endian), 26-27 the frame number, 28-29 the total frames, 30 the projector number, and 31 is reserved.
- **Record sizes** ([§5.1](../docs/ILDA_IDTF14_rev011.md#sec-5-1)): format 0 is 8 bytes (x y z status index), 1 is 6, 2 is 3 (r g b), 4 is 10 (x y z status b g r), and 5 is 8.
- **Format 3** was never approved ([§3.2](../docs/ILDA_IDTF14_rev011.md#sec-3-2)).
- **End of file:** a header with a point format code and 0 records ([§3.1](../docs/ILDA_IDTF14_rev011.md#sec-3-1)).
- **Status byte:** bit 7 marks the last point and bit 6 is blanking.

| Bytes | `index` / `decode-frame` |
|---|---|
| one format-5 section, 2 records: (0,0) status 0x00 bgr (0,0,255); (16384,−16384) status 0x40 bgr (0,255,0) | 1 frame: `[[0.0 0.0 1.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0]]` (the blanking bit wins over green) |
| x = −32768, x = 32767 | −1.0 and 0.99997 |
| status 0x3F, lit | lit: bits 0-5 aren't tested |
| format 1 with index i, and no format-2 section before it | Appendix A's colour i |
| a format-2 section of 2 colours for projector 0, then a format-1 frame with index 1 | that section's colour 1; index 5 (past its end) → Appendix A's colour 5 |
| frames for projectors 0 and 1, interleaved | projector 0's frames only; `:skipped-projectors #{1}` |
| 57 format-5 sections whose total-frames field says 56 (laser-dac's `test.ild`) | 57 frames |
| a section whose records run past the end of the data | throws `{:reason :truncated :frame 3}` |
| the first 4 bytes are `"LAZR"` (ILDA's own sample `EARTH.ILD`) | throws `{:reason :not-ilda :frame 0}` |
| a format code of 3, or 6 and up | throws `{:reason :format :format 3 :frame k}` |
| the end header first, or only palette sections | throws `{:reason :no-frames}` |
| no end header (EOF right after a frame, as laser-dac's `test.ild`) | accepted: the frames read so far |

| `frame-index` / `play-beats` inputs (n = 120, unless stated) | Output |
|---|---|
| `:loop :fps 30`, `:time-ms 1000` | 30 |
| `:loop :fps 30`, `:time-ms 4100` | 3 (123 mod 120) |
| `:once :fps 30`, `:time-ms 4100` | nil: nothing drawn after the end |
| `:bounce :fps 30`, `:time-ms 4100` (step 123 of a 238-step cycle) | 115 (238 − 123) |
| `:timing :beats :beats 4`, `:effective-beats 6.0` | 60 (half a loop past one loop) |
| n = 1, any time | 0 |
| `:fps ##NaN` or `"x"` from a file | read as 30.0 (`finite-in`) |
| `play-beats` 916 frames, `:timing :fps :fps 30`, 120 BPM | 61.07 |
| `play-beats` any frames, `:timing :beats :beats 8` | 8.0 |

Invariants (each becomes a test):
1. Every decoded coordinate is in −1..1, and every colour channel is in 0..1 (`make-point`).
2. A point with status bit 6 is blanked whatever its colour. No other point is forced dark.
3. `index` either accepts all of a file or throws. An import never adds part of a file.
4. With `:file nil`, an unknown sha or a nil frame index, the frame is `[]` and nothing throws.
5. `(identical? (ilda-store/frame sha i) (ilda-store/frame sha i))` while the frame is in the cache. After the cache is cleared, it is `=` to the earlier frame.
6. The frame index is a function of the timing context alone: a restart, a seek on the timeline, or a replay draws the frame that time gives, with no player state. A clip's frame 0 is at its own start.
7. Saving and opening a show gives back the same document and byte-identical members, and Save writes exactly `referenced-ilda`'s set.
8. An ILDA cue's or clip's frames reach the engines only through `render-frames`, so the zone, the effects, the fit guard and the safety stage apply to it as they do to a Circle. No safety file changes.
9. An import makes exactly one undo step, the add it dispatches, and one clip param edit makes one more.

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
4. **One decode serves every laser and the preview.** The show clock renders a cue once a tick (`show_clock.clj:17-18`), and each engine and the preview read that render (`:26-29`, `:278`). Nothing is decoded per laser. A grid cue and a show clip of the same file share its frames, since the store is keyed by content.
5. **Points are drawn as the file has them.** An ILDA frame is already galvo samples ([§2.4](../docs/ILDA_IDTF14_rev011.md#sec-2-4): "directly sent to the galvanometer scanners… NOT raw vector information"), so nothing resamples or interpolates it. A frame denser than a laser can scan at `:min-fps` is thinned by the existing fit guard (`fit_guard.clj:213`). For example, GHOST's 1,545-point frame at 30 kpps draws at 19.4 fps, below the default 20, so it's thinned to 1,500. The cue's ⚠ then says so (`subs/key-cue-warning`, `subs.clj:635`).
6. **Playback never waits for the laser.** The frame comes from the clock (inv. 6), so a laser that draws slower than the clip's frame rate skips frames, the way video does, and the show doesn't slow down.
7. **The preview draws the same frame** (`views/components/preview.clj:119`). 1,545 points is in the range a cue of several presets already reaches.
8. **Save and Open stay inline on the event thread,** as today (`core.clj:316`, `:325`). That's an extra 2 MB written, re-read and hashed per GHOST-sized file. I2 quotes a probe of saving and opening a show with ten copies of GHOST (named machine and load). The effect moves off the event thread only if that probe passes 250 ms, and then as its own plan, since Save's ordering with `:recent/remember` depends on it being inline (`2026-12-04-default-project.md`, review fix `0c6398ac`).

**Scorecard** (I1 adds them, baselines counted with escape analysis off in the commit that adds them):
- `:ilda-decode`: `decode-frame` on GHOST's 1,545-point frame
- `:ilda-frame-hit`: `ilda-frame` on a cached frame, expected to be near 0 bytes
- `:tick-ilda`: `show-clock/tick!` with one looping GHOST cue, its cache warm

**Hardware** (added to `plans/2026-11-25-manual-checks.md` in I1): `TEST_12K.ILD` and `TEST_30K.ILD` on a real projector at 12 and 30 kpps. These test patterns are made to show scanner overshoot at their rate, which loopback can't.

## 8. Tests
**The oracle files** (Q2: published files), in `test-resources/ilda-files/`, with a `SOURCES.md` there giving each file's URL, commit, sha256 and licence:

| File | Source | Licence | What it holds |
|---|---|---|---|
| `GHOST.ild`, `TEST_12K.ILD`, `TEST_30K.ILD`, `EARTH.ILD` | ILDA's sample zip, `https://www.ilda.com/resources/Tech/ILDA-FILE-FORMAT-FILES.zip` | published by ILDA as format test files; no licence stated | formats 0 and 1: a 916-frame animation, the 12K and 30K test patterns, and a `LAZR` file that isn't ILDA |
| `laser-dac-test.ild` | `Volst/laser-dac` `packages/ilda-writer/test.ild` at `13440aaca7656e6c4f3bacf2edca7afa4ee0062f`, sha256 `68294223…25aa60` | MIT (its notice is copied into `SOURCES.md`) | format 5 (true colour): 57 frames of 1,232 points, a total-frames field of 56, and no end header |

None of the published files found is format 4 under a licence. The one format-4 file found (`colouredmirrorball/Ilda` `examples/LoadAndDisplayIldaFile/data/lines.ild`, which uses projector 123) is in a repo with no licence, so it isn't committed. Format 4 is tested with bytes built from the spec's tables ([§5.1.4](../docs/ILDA_IDTF14_rev011.md#sec-5-1-4)). Like `idn-reference`, these files are never edited to make a test pass (an `Oracle-change:` trailer).

- `laser-show.animation.ilda-test` (NEW):
  - `index-reads-each-format-test` (formats 0, 1, 2, 4 and 5, built from the spec's tables)
  - `palette-section-replaces-standard-test`
  - `projectors-kept-and-skipped-test`
  - `status-bits-test` (inv. 2, the 0x3F row)
  - `bad-files-throw-whole-test` (inv. 3)
  - `coords-and-colours-in-range-test` (inv. 1, seeded random bytes, `ILDA_FUZZ_SEED`/`ILDA_FUZZ_SEEDS`)
  - `frame-index-test` and `play-beats-test` (the table, inv. 6)
  - `missing-sha-draws-nothing-test` (inv. 4)
- `laser-show.animation.ilda-store-test` (NEW): `frame-hit-is-identical-test` (inv. 5), `budget-clears-other-files-test` (a budget of 10 points in the test), `racing-decodes-keep-one-test`.
- `laser-show.animation.ilda-oracle-test` (NEW): each file above, checked against what its own bytes state, which no code of ours wrote:
  - `GHOST.ild`: 916 frames, each total-frames field 916, 231,596 points, min 2 and max 1,545 per frame
  - `TEST_12K.ILD`: 1 frame of 1,191 points
  - `TEST_30K.ILD`: 1 frame of 1,415 points
  - `laser-dac-test.ild`: 57 frames of 1,232 points, with colours other than the palette's
  - `EARTH.ILD`: `:not-ilda`
- `laser-show.animation.registry-property-test` (existing): `every-preset-draws-in-range-test` (`:376`) covers `:ilda` with the store primed from GHOST, and with `:file nil`.
- `laser-show.services.frame-service-test` (existing file, NEW var `ilda-item-follows-cue-time-test`): the frame at `:time-ms` 0 and 1000 is frame 0 and frame 30, and a clip starting at beat 8 draws frame 0 at beat 8 (inv. 6).
- `laser-show.perf.scorecard-test` (existing): the three metrics of §7b.
- `laser-show.state.persistent-test` (existing file, NEW vars):
  - `ilda-show-round-trip-test` (inv. 7, with one grid item and one show clip; committed red before I2)
  - `save-refuses-missing-ilda-bytes-test`
  - `unreferenced-ilda-dropped-on-save-test`
  - `tampered-ilda-member-is-missing-test` (its name and hash disagree)
- `laser-show.events.ilda-handlers-test` (NEW):
  - `imported-dispatches-then-test` (grid and timeline, with the `:length` of the table)
  - `import-error-shows-notice-test`
  - `skipped-projectors-notice-test`
  - `cancelled-choice-does-nothing-test`
  - `import-is-one-undo-step-test` (inv. 9)
  - `deleted-track-adds-nothing-test`
- `laser-show.events.ilda-read-effect-test` (NEW): the 64 MiB refusal, and a bad file's error naming it.
- `laser-show.timeline.model-test` (existing file, NEW vars): `add-clip-with-params-test`, `set-clip-param-test` (a gone clip leaves the cue identical).
- `laser-show.views.components.visual-editors.timeline.drop-test` (existing): a payload with `:params` is valid and reaches the event.
- `laser-show.services.open-sweep-test` (existing, fixture `:73`): a `[0 2]` cue gains an `:ilda` item and the replay show an `:ilda` clip, and the sweep makes `:fps`, `:beats` and `:file` bad.
- **UI tests** (the chooser stubbed to return GHOST's path):
  - `laser-show.ui-test.preset-param-editor-test` (existing ns, NEW var `ilda-import-test`): click `#ilda-import`, then wait for an `:ilda` item in the cell, for `#ilda-file-label` to read "GHOST.ild · 916 frames", and for the cell's label to read "GHOST.ild". Then save to a temp zip, open it, and wait for the item to render a non-empty frame.
  - `laser-show.ui-test.timeline-editor-test` (existing ns) NEW var `ilda-timeline-import-test`: in the show editor's browser, ILDA tab, click `#ilda-import`. Wait for a clip on the insert track at the cursor, 61.07 beats long at 120 BPM. Set Timing to beats in the clip inspector, and wait for the clip's `:params :timing` to be `:beats`. Undo, and wait for `:fps`.
- **Contact sheet** (AGENTS: a change to `animation/` or `frame_service.clj`): GHOST at frames 0, 458 and 915, `TEST_30K`, a laser-dac frame (true colour), and `:once` past its end. Before the change, an ILDA cue draws nothing. The as-built note names both sheets.

## 9. Out of scope / alternatives considered
- **Joining several files into one clip** (Q1, the owner's answer: no). One `.ild` already holds a whole animation. Several animations one after another are clips on a show's timeline.
- **The old branch's design:** a global player atom that `multi_engine.clj` joins to every projector's frame. It skips zones, cue triggering, effects and the timeline, and it reaches into the engine beside the safety stage. Not reused.
- **A new item type `:ilda`** instead of a preset: about 24 sites in 14 files switch on `:type :preset` or read `:preset-id` (labels, grid content, timeline, vibes, triggers, serialization). A preset gets all of them for free.
- **ILDA-only add handlers** for the grid and the timeline: the import instead ends by dispatching the add event the button already uses, with `:params`, so placement, selection, the cursor and undo stay in one place each.
- **Decoding every frame at import:** simpler, but 35 MB for GHOST (§7b) whether or not it plays.
- **Decoding into primitive arrays** (`double[]` a frame) and making points per tick: about 5× smaller in the cache, but every tick would then allocate the point vectors that a cached frame doesn't (248 KB for GHOST's largest), and the whole pipeline takes vectors.
- **Choosing which projector's frames to play:** all 11 of ILDA's samples and laser-dac's file use only one projector. The notice says what was skipped. A picker is a later change.
- **A clip param editor for every preset:** I4's PARAMS section shows any preset clip's params, because `param-controls-list` takes any preset's specs. Text clips (text-cues Q4b) get it with no more work.
- **Exporting `.ild`,** the z axis, and live re-import when the source file changes on disk: the show keeps the bytes it imported.
- **Replace or refactor:** refactor.
  - A preset is added to the registry, and `generate-frame-with-params` gains an arity.
  - `write-project!` gains an argument; its 2 callers are `core.clj:318` and `persistent-test`.
  - Two add events gain an optional `:params`, and the model gains one op.
  - The save format gains members that old builds ignore.

## 10. Phases
| Phase | Branch | Owns | Focused tests |
|---|---|---|---|
| I1 read + play | `ilda-import/i1` | `animation/ilda.clj`, `animation/ilda_store.clj`, `presets.clj`, `frame_service.clj:181-249`, `test-resources/ilda-files/`, the scorecard, manual checks | `ilda-test`, `ilda-store-test`, `ilda-oracle-test`, `registry-property-test`, `frame-service-test`, `scorecard` |
| I2 the show zip | `ilda-import/i2` | `persistent.clj`, `serialization.clj`, `core.clj` save/load effects, `menu.clj` save/open, open sweep | `persistent-test`, `open-sweep-test`, `migration-test`, `routing.legacy-shows-test` |
| I3 grid import | `ilda-import/i3` | `handlers/ilda.clj`, `handlers.clj` routing, `core.clj` `:ilda/read`, `cue_chain.clj:61`, `preset_bank.clj`, `parameter_controls.clj`, `cue_chains.clj` `grid-content`, `subs.clj` | `ilda-handlers-test`, `ilda-read-effect-test`; UI ns `preset-param-editor-test` |
| I4 timeline import + clip params | `ilda-import/i4` | `timeline.clj:368` and the new event, `model.clj` `:add-clip` and `:set-clip-param`, `drop.clj`, `browser.clj`, `inspector.clj` | `model-test`, `drop-test`, `ilda-handlers-test`; UI ns `timeline-editor-test` |

One agent does them in order, alone on the machine for I1's scorecard and I2's save probe. Each phase needs the one before: I2's round trip and I3's UI test need I1's store and oracle files, and I4 reuses I3's `handlers/ilda.clj` and ILDA tab.

## 11. Owner's answers (2026-12-08)
- **Q1, one file or several per clip:** one file. A single `.ild` with many frames is the sequence. (Asked: should several chosen files join into one clip? No.)
- **Q2, files to test against:** published ILDA files (§8's table: ILDA's samples, and laser-dac's MIT format-5 file).
- **Q3, playback speed:** the default, 30 fps, with Timing switchable to beats (one loop over N beats).
- **Q4, the timeline:** yes. Import from the show editor too, at the cursor on the insert track, and the clip's playback and timing are editable there (I4).

## 12. As built (2026-12-08)

All four phases are on master. Where the build differs from §§4-8:

- **Open is strict.** A show whose zip lacks an ILDA member its clips name, or holds one whose hash isn't its name, or one longer than 64 MiB, doesn't open ("Could not open X"); §4's `:ilda-missing` notice and its "opens with a notice" line (`menu.clj`) weren't built. The reason is logged, not shown: a notice that names it is a follow-up.
- **Save names what's missing.** A save of a show with a clip whose file this session never read (pasted from another run) is refused, and its notice says which files (`persistent/save-problem`). No `:ilda-shas` on `:project/save`: the effect reads the files from the document it's given.
- **Where the I/O lives:** `state/ilda_files.clj` (`read-file`, `admit!`, `zip-member`, `read-members`, `max-bytes`), not `events/core.clj` and `persistent.clj`. `persistent/read-project` only reads and checks (the save's read-back uses it); `persistent/open-project` also puts the files in the store (File > Open, the reopen at start).
- **One reader of a clip's file:** `ilda/clip-file` (and `as-file`, `file-frames`, clamped to `max-frames`) for the labels, the render, the File row and the save. `presets/item-name` is the label (§4's `item-label`), and `cue-chains/grid-content` gives `:first-file-name`.
- **The bank:** the Import button is a tab header (`tabbed-bank`'s `:headers`), not an item, and `:import-disabled?` is a prop, not `:import-then` (the import ends with the bank's own `:item-event-template`). The file buttons come from `subs/ilda-files-in-use`, looked up only while the ILDA tab shows.
- **A timeline clip's length** comes from the preset (`:clip-beats`, `presets/clip-beats`) in `:timeline/add-preset-to-track`, not as `:length` on `:ilda/imported`, so a dragged file button gets it too. A track deleted while the chooser is open puts the clip on the show's first track, as a click does (`imported-clip-lands-on-a-track-test`); a deleted show gets nothing.
- **Clip params:** the op is `:set-clip-params` (several keys, one step), with `:timeline/update-clip-param` and `:timeline/update-clip-color`; the inspector and the cue editor share `parameter-controls/preset-param-rows`, so colour is one picker.
- **The decoded-frame budget** also caps one file bigger than it (its other frames are cleared), and the count is kept frame by frame.
- **Evidence:** contact sheets of GHOST at frames 0, 458 and 915, TEST_30K, the laser-dac file and a `:once` clip past its end, and a circle cue byte-identical on master and the branch (outside the repo, `../laser-idn-worktrees/ilda-review/sheets/`). `ILDA_FUZZ_SEEDS=200` and `EFFECT_FUZZ_SEEDS=200` (presets) clean. Scorecard: `ilda-decode` 231,730 B, `ilda-frame-hit` 450 B, `tick-ilda` 45,290 B a tick (escape analysis off).
- **Not built:** a check that the laser-dac file's red and blue aren't swapped beyond "colours not in the palette" (its source gives no known colour to pin); a notice on paste of a clip whose file isn't in the store.
