# 04 timeline-vibes: repo deslop survey

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Area: `src/laser_show/{timeline,vibes,triggers,djlink,rekordbox}/` (9,481 lines, 30 files), read at `1ce078bf` (base `39169412`). Ran: grep, and kondo on these paths (0 errors, 0 warnings, 2 infos). Everything else is Read.

The key fact behind most of section 3: `model/normalize-timeline-cue` (model.clj:540) runs on open (persistent.clj:328-329) and after every `apply-op` (model.clj:1405). It gives **every top-level show item a finite `:timeline/start` >= 0 and a finite `:timeline/duration` >= `min-clip-length`** (normalize-item, model.clj:396-413). So `(or (clip-start x) 0.0)` and `(or (clip-end x) …)` on show items are defaults for a value that can't be missing. `takes_walk_test.clj:138` already reads both keys bare.

## 1. Counts

| Category | Total | Slop | Keep | Bug |
|---|---|---|---|---|
| 2 public docstrings | 2 | 2 (nit) | – | – |
| 3 `or` defaults (literal or constructed default; not boolean `or`s) | ~150 | 68: 41 SLOP-REQUIRE, 15 dead `(or coll {})`, 6 SLOP-MOVE, 6 offset copies | ~70: 11 KEEP-READER, 24 KEEP-CHAIN, ~35 KEEP-NIL | 3 (+2 that aren't a clear call) |
| 4 literals for named values | 4 groups | 4 | – | (fps is in bug B2) |
| 5 dead code kondo misses | 2 dead public fns, 15 public vars used only in their own file, 2 kondo infos | all | – | – |
| 6 nesting | 8 fns | 8 (6 in recording.clj) | – | – |
| 7 copies | 14 groups | 14 | – | 3 of them disagree (B1, B2, B4) |
| 8 hand-made finite | 4 | 3 | 1 | – |
| 9 pass-throughs | 2 | 2 | – | – |
| 10 test slop | 3 | 3 | – | – |

`or` sites in the area: 104 grep hits match `(or … literal)`; with `(or x (random-uuid))`, `(or coll {})` and chains, about 150.

## 2. Bugs

**B1. Readers of a show's `:show/anchor-ms` disagree on a bad value** (should-fix, Read).
- `subs.clj:2854` reads it with `(or (cue-timing/finite anchor) 0.0)`.
- `timeline/playback.clj:194` (`djlink-beat`), `timeline/model.clj:1217` (`nudge-alignment`) and `rekordbox/timecode.clj:73` read it with `(double (or (:show/anchor-ms x) 0.0))`, which lets a NaN through.
- What the user sees: with `:show/anchor-ms ##NaN` in a file (or text, which throws a ClassCastException), the Sync panel shows a 0 ms anchor, but a show following the CDJs never lights up: the beat is NaN, so `inside?` is false. Nudge can't repair it either, since NaN + d is NaN. The open sweep's fixture has the key (open_sweep_test.clj:83), but the sweep only checks that ticks don't throw, and a dark show doesn't throw.
- Fix: add one public reader, `shows/anchor-ms` returning `(or (cue-timing/finite (:show/anchor-ms show)) 0.0)`, and use it at all four sites. `rekordbox/apply.clj:32` already reads it with finite.

**B2. `tc/cue-fps` reads `:timeline/tc-fps` from the file unchecked** (should-fix, Read).
- `timeline/timecode.clj:92` is `(or (:timeline/tc-fps cue) 30)`. `rekordbox/apply.clj:193` checks the same field against `tc/frame-rates` before falling back to 30. Nothing on open checks it (grep of state/ finds no `tc-fps`).
- What the user sees: with `:timeline/tc-fps 0` or NaN, `nominal-fps` is 0 and `frames->tc` does `(mod frames 0)`, an ArithmeticException. With text you get a ClassCastException. `cue-fps` feeds `shows/tc-range` (shows.clj:168), `shows/rows` (:351), `tc-range-text`, the inspector, the editor readout and subs.clj:2886. So the Shows table and the timecode notices throw on render.
- Fix: one reader, `(defn cue-fps [cue] (or (some #(when (== % (double …)) %) frame-rates) default-fps))`, guarded for non-numbers, plus `(def default-fps 30)` in timecode.clj. Use it from apply.clj:193, layout.clj:279, rekordbox/timecode.clj:123 and (outside this area) domains.clj:220 and handlers/rekordbox_import.clj:171. Add `:timeline/tc-fps` to open_sweep_test's fixture, and a subs test that renders a show with fps 0.

**B3. A clip with no `:timeline/duration` is read four ways** (should-fix, latent, Read). Today normalize leaves no such top-level item, so the user sees nothing yet. These are copies that disagree, and they matter as soon as one caller passes an unnormalized item:
- end = start (zero length): takes.clj:42, replay.clj:59, layout.clj:382, model.clj:707, 879, 897, 906.
- end = start + 4 beats (`default-clip-length`): model.clj:268 (`trim-start`) and model.clj:818 (`quantize-item`).
- on forever: `active-at?`, model.clj:217.
- NPE: `cut-out`, model.clj:925, calls `(double (clip-end item))` after `touches?` passed with e = s.

Fix: drop every one of these defaults and read `:timeline/start` and `:timeline/duration` bare, as the invariant allows (batch 1). Keep `active-at?`'s nil handling: untimed nested children and plain cue chains really have no timing.

**Not a clear call (for the owner):**
- **B4.** An unnamed cell's fallback name differs. Recorded clips use `"Cue 1.1"` (recording.clj:152) or `"Cell 1.1"` (replay.clj:450, recording.clj:1299), numbering col.row. Everywhere else the app says `u/cell-label`, `"A1"` (common/util.clj:232). So a recorded clip of an unnamed cue at [0 0] is "Vibe · Cue 1.1" while the grid calls the same cell A1.
- **B5.** `engine.clj:250` defaults a role's missing `:beats` to 1.0 for both HIT and ACCENT, but `library/new-vibe` (library.clj:250-251) makes ACCENT 2.0. This only matters for a hand-edited file with no `:beats`. Text there also throws at `(double …)`.

## 3. Slop per category

### 3 `or` defaults

**SLOP-REQUIRE (41).**
- Clip timing on normalized items (25):
  - playback.clj:57; takes.clj:39, 42
  - layout.clj:47, 345, 346, 362, 381, 382
  - replay.clj:56, 59
  - model.clj:244, 267, 268, 280, 705, 707, 818, 878, 879, 896, 897, 905, 906, 1236
  - Rule: the invariant guarantees the value. Fix: read it bare. Outside this area the same pattern is at gesture.clj:123-124 and timeline_editor.clj:137-138.
- View defaults (5): layout.clj:167 `(or height 0)`, :172 and :178 `(:scroll-y view 0)`, :195 and :212 `(or % 0.0)`. The one view constructor (timeline_editor.clj:52) sets `:scroll-y 0.0 :height 0.0`. layout_test's fixtures will need the keys.
- Others (11):
  - layout.clj:279 `(or fps 30)`: the only caller passes `tc/cue-fps`.
  - playback.clj:193 `(or latency-ms 0.0)`: show_time.clj:601 already passes `(get-in … 0)`, and domains.clj:313 has `:latency-ms 0`. Drop both defaults outside the domains one.
  - djlink/decks.clj:199 `(or pitch 1.0)`: the producer always sets `:pitch` (input/djlink.clj:288, djlink_sim.clj:117).
  - vibes/library.clj:389 and :398 `(or cols 0)` / `(or rows 0)`, and reactions.clj:166 `(or … [8 4])`: grid size always comes from `domains/default-grid-cols`/`rows` (domains.clj:166).
  - rekordbox/timecode.clj:123 `:or {gap-s 0 fps 30}`: the only caller (apply.clj:170) passes the dialog's timecode, which always has both (domains.clj:220).
  - model.clj:1220 `(or ms 0.0)` and :1294 `(or (:seconds o) 0.0)`: every op sender passes the value (show_sync.clj:68, shows.clj:252, inspector.clj:372).
  - quantize.clj:69 and :106 `(or amount 1.0)`: `quantize-clips` always clamps `:amount`. Unclear call: check that recording's `quantize-op` passes one.

**Dead `(or coll {}/[]/#{})` before a nil-safe fn (15).**
- playback.clj:181, 232 and shows.clj:124, 127, 186: `reduce-kv` on nil returns init.
- shows.clj:286, 292: `filter` and `sort-by` on nil.
- layout.clj:467: `contains?` on nil.
- replay.clj:445, model.clj:1197: `vec` of nil.
- model.clj:856 (`mapv`), 1075 (`into`), 1079 (`u/removev`), 1166 and 1239 (`remove-ids` is `into []`).
- recording.clj:929: `drop-written` uses `contains?`.

Fix: delete the `or`. Keep recording.clj:1694/1697 `(into (or stamps {}) …)`, because `into nil` builds a list.

**SLOP-MOVE (6).**
- engine.clj:275 and :321 `(or mode :decay)` (twice), and :250 `(or beats 1.0)`. The home is `library/new-vibe` (library.clj:250-251), plus a vibe normalizer on open for old files (state/migration.clj, next to `retired-keys`).
- library.clj:258 `(or (:next-id vibes) 1)`: domains.clj:326 has `:next-id 1`.
- rotation.clj:31 `(or (… :rotation :mode) (:mode defaults))`: `rotation/settings` (:24) already merges defaults. Use `(:mode (settings state))`.
- reactions.clj:29-30: the private `envelope` template builder defaults with `:or`. Write it as `step` does (:34): `(merge {:attack 0.0 :release 1.0 :curve :exp :hold? false} opts)`.

**Offset copies (6, KEEP-NIL meaning, copied).** "No `:timeline/offset` means 0" is the convention (`with-offset` dissocs 0), but `(double (or (:timeline/offset x) 0.0))` is written at playback.clj:58, takes.clj:47, layout.clj:383, model.clj:269, 819, 888 (and views/…/draw.clj:66). Make one accessor, `clip-offset`, next to `takes/origin`. takes.clj is the only home model.clj, replay.clj and layout.clj can all require without a cycle: model requires takes.

### 4 Literals
- fps `30` at timecode.clj:92, layout.clj:279, rekordbox/timecode.clj:123 and apply.clj:193: add `tc/default-fps` (B2).
- `[8 4]` at reactions.clj:166: use `domains/default-grid-cols`/`rows`.
- `"Take"` at model.clj:1041, 1110, 1142 and 1422: one def.
- `"Untitled"` at rekordbox/timecode.clj:152 is the same fallback as `shows/title` (shows.clj:305): reuse `shows/title` or its constant.

### 5 Dead code (kondo misses)
- `layout/item-rect` (layout.clj:366) and `janitor/prune-history` (janitor.clj:18) have no caller in src, test or dev. Delete both.
- Public, but used only in their own file (make them `defn-`, nit): layout `detail-height-bounds`, `min-lanes-height`; model `conversion-length`; recording `live-voices`, `look-entries`, `capture-entries`, `count-in-beat`; rotation `key-down?`; apply `track-length-beats`, `show-info`, `update-show`; match `duration-tolerance-ms`; onelibrary `published-key`; rekordbox/timecode `day-s`, `past-24h-hour-per-track`.
- kondo infos: redundant `boolean` at model.clj:87 and library.clj:469 (Ran).

### 6 Nesting (six or more deep)
- recording.clj: `pass-takes` (:1060-1160, close-voice and close-press inline and a `case` 8+ levels deep, line 1098 at column 66), `start-plan` (:449), `lay-takes` (:1182), `write-pass` (:1227), `draw-passes` (:1492), `capture-plan` (:1675).
- replay.clj: `fx-items` (:453).
- model.clj: `add-take` (:1001).

Fix: named helpers. The recording.clj ones should go with survey-followups item 1's split (should-fix there, not a separate batch).

### 7 Copies (beyond B1, B2, B3)
- Clip start/end/origin readers: private `start-of`/`end-of` in takes.clj:38-42 and replay.clj:56-59, inline in model, layout and playback. After batch 1 they are bare key reads; keep one public `takes/start-of`/`end-of`.
- `replay/fx-name` (replay.clj:449-451) is pasted into `recording/sp-look-info` (recording.clj:1299-1300). Make `fx-name` public and call it.
- `(str (or (:vibe-name entry) "Vibe") " · " (cue-name …))` at recording.clj:1026 and :1295.
- `(or (get stamps (:cause entry)) b)` four times: recording.clj:1110, 1131, 1134, 1367. Make a `cause-beat` helper.
- `:src` defaulting to `:input` at engine.clj:426 and recording.clj:204, 222, 1098 (twice). Give it once in the engine's press reader, or where input events are made.
- `(or by :set)` at replay.clj:472 and recording.clj:1057. `fx-items` documents the default, so drop it from `look-change`.
- The editor cursor `(or (get-in state [:ui :timeline-editor show-id :cursor-beat]) 0.0)` at recording.clj:475 and :1713.
- `(double (or tick-beats 0.0))` four times in `capture-plan` (recording.clj:1695, 1702, 1712, 1732): bind it once.
- `(or (->long (% "sequenceNo")) 0)` three times at onelibrary.clj:176, 201, 212: make a `sequence-no` helper.
- `:timeline/tc-start` is read three ways: `shows/tc-start` (bad gives nil, never chases), `tc/show-seconds` (timecode.clj:89, bad gives 0) and `model/nudge-alignment` (:1218, finite, absent). timecode.clj:85's docstring says it reads the field itself because of a require cycle: a split by accident. Move `tc-start` into timecode.clj and have shows call it.
- The `cue-timing/positive` idiom is written by hand at model.clj:849 (`(or (not (number? grid)) (not (pos? (double grid))))`, while quantize.clj:39 uses `cue-timing/positive`) and onelibrary.clj:68 (private `positive`).

### 8 Hand-made finite checks
- rotation.clj:37: `(and (number? v) (Double/isFinite (double v)))` should be `(or (cue-timing/finite v) (get defaults k))`.
- model.clj:849 and onelibrary.clj:68, above.
- Keep: model.clj:298, recording.clj:1368 and 1557, which check computed sums, not file values. replay.clj:232's `isNaN` is the NaN sentinel of its own array (:115).

### 9 Pass-throughs
- `matcher/matches?` (matcher.clj:13) only calls `value-matches?`. Rename the private fn instead.
- `library/cell-name` (library.clj:421) only calls `u/cell-label`.

### 2 Docstrings
- shows.clj:117: "Until the grid holds no timelines … grid cells … are merged in too" talks about an interim state.
- timecode.clj:85: the cycle explanation (see copies).

### 10 Tests
- `starter` (initial state, starter cues, starter vibes) is copied into 5 vibe test namespaces: engine_test:17, library_test:24, reactions_test:20, faders_test:11, watchdog_test:16. Move it to test-support.
- `close?` is copied into replay_test:33, quantize_test:10, recording_test:322, rekordbox/timecode_test:18 and takes_walk_test:136 (the last with `or` defaults).
- onelibrary_test.clj:91 has `(Thread/sleep 20)` so that an mtime change could show. Unclear call: `same-files?` could compare content and mtime without needing the wait. Leave it if the owner wants the mtime check.

## 4. Keep
- **KEEP-READER (11):**
  - replay.clj:54, quantize.clj:39, watchdog.clj:39, timecode.clj:89
  - model.clj:407 and 410 (`normalize-item` *is* the reader)
  - apply.clj:36, apply.clj:193 (validates; only its literal moves)
  - onelibrary.clj:176, 201, 212 (sort keys; only copied)
  - xml.clj:75 (bars of 4 when the metre can't be read)
- **KEEP-CHAIN (24):**
  - playback.clj:28 (docstring names the chain), playback.clj:56
  - timecode.clj:88 (named)
  - shows.clj:320, 330, 365
  - model.clj:116, 331, 676 (named)
  - engine.clj:418
  - recording.clj:324, 396, 499, 972, 1523, 1537
  - apply.clj:73 (named in the docstring)
  - library.clj:281, 494, 517, 578
  - reactions.clj:216, layout.clj:107, decks.clj:47
- **KEEP-NIL (~35):**
  - fresh ids, `(or id (random-uuid))`: playback.clj:102; model.clj:565, 1016, 1110, 1142, 1249, 1256; recording.clj:491, 492, 1737
  - display labels: layout.clj:43 (track colour), model.clj:67 and 1172 (`create-track` is the constructor), library.clj:567, reactions.clj:256-257
  - sort keys: decks.clj:186, library.clj:469
  - `fnil`-style: engine.clj:126, takes.clj:163
  - layout.clj:275: `shows/tc-start` returns nil for a bad start, by design
  - model.clj:215: `active-at?`, untimed items
  - model.clj:632: a nil cell, documented
  - model.clj:931 and the offset convention
  - model.clj:1227: `empty-loop`
  - model.clj:1252, 1253, 1258: optional op fields from the UI
  - recording.clj:620, 801, 1358
  - apply.clj:207: "nil rows: an empty preview" is documented
- Recording's `number?` checks on `:t`, `input-time` and `now-ms` (recording.clj:304-1768) separate nil from a clock reading. They are not file or device values.

## 5. Batching (each ≤ 25 files, checkable with focused tests)
1. **Clip timing reads bare** (fixes B3 and the offset copies; a failing test first for `cut-out`/`trim-start` on an item with no duration, or document it unreachable): model.clj, takes.clj, replay.clj, layout.clj, playback.clj, plus views draw.clj, gesture.clj and timeline_editor.clj (about 8 files). Tests: `laser-show.timeline.model-test`, `takes-test`, `takes-pin-test`, `replay-test`, `layout-test`, `playback-test`, `takes-walk-test` (default seed); `…visual-editors.timeline.gesture-test`, `drop-test`; UI `laser-show.ui-test.timeline-editor-test`.
2. **Readers B1 and B2 and `default-fps`**: timecode.clj, shows.clj, playback.clj, model.clj, layout.clj, rekordbox/{apply,timecode}.clj, subs.clj, domains.clj, handlers/rekordbox_import.clj, open_sweep_test fixture (about 11 files). Tests: `timeline.timecode-test`, `shows-test`, `playback-test`, `model-test`, `rekordbox.apply-test`, `rekordbox.timecode-test`, `laser-show.services.open-sweep-test`, `laser-show.subs-test`, `rekordbox-import-subs-test`.
3. **Timeline dead `or`s and small copies**: shows.clj, playback.clj, model.clj, replay.clj, recording.clj (fx-name, cause-beat, tick-beats, `:by`, cursor, "Vibe", B4 if the owner says A1), layout.clj view defaults plus layout_test fixtures, item-rect, "Take" def (about 8 files). Tests: `recording-test`, `recording-spans-test`, `recording-count-in-test`, `replay-test`, `shows-test`, `layout-test`, `recording-walk-test` and `transport-walk-test` (default seed).
4. **Vibes, triggers, djlink**: engine.clj, library.clj, rotation.clj, reactions.clj, migration.clj (vibe role defaults), matcher.clj, janitor.clj, decks.clj, plus the `starter` test-support helper and 5 vibe tests (about 14 files). Tests: `laser-show.vibes.*-test` (engine, engine-fuzz default seed, library, reactions, rotation, watchdog, faders, refs), `triggers.*-test`, `djlink.decks-test`, `events.vibes-handlers` (if present).
5. **Rekordbox**: timecode.clj `:or`, onelibrary `sequence-no` and `positive`, apply.clj `(or timecode …)`, and the `close?` test copies (about 8 files). Tests: `laser-show.rekordbox.*-test`.
6. **recording.clj nesting** goes into survey-followups item 1 (the split), not this plan.

## 6. SAFETY / ORACLE
None: no file in this area is a safety-stage or oracle file, and none of these changes touches what reaches the wire.

VERDICT: 103 slop sites, 3 bugs, 0 safety items
