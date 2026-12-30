# Lane timeline: as built

**Branch:** `deslop-repo/timeline`, from d56bb9196. **Owns:** `timeline/`, `triggers/`, `djlink/`, `rekordbox/` and their tests.

## Changed

**1. Defaults every caller already passes** (24a25eb13)
- `timeline/model.clj`: `create-track`'s `:name`, `convert-to-timeline`'s names, `:add-clip`'s `:start`, `:add-effect`'s `:params`, `op-label`'s `:delta`.
- `timeline/region.clj`: `(or (cue-timing/finite x) 0.0)` on the times given to `paste-result`, `move-result`, `insert-silence`, `delete-time`, `paste-time` and `duplicate-time`. The handlers compute them as doubles, `apply-op` refuses a number that isn't finite, and `valid-clipboard-region?` checks a pasted region's length. The ops named here now throw on a nil or text time, where they read it as 0; nothing in `src/` or `dev/` sends one.
- `timeline/automation.clj`: `generate-shape`'s cycles; `handle-insert-shape` reads and clamps them.
- `timeline/recording.clj`: the count-in bars (merged over `default-settings`), `start-plan`'s `:t`, `:nil-stamps` (made with the runtime).
- `timeline/recording_takes.clj`, `recording_capture.clj`: a press's `:src` (the log entry has it); Capture's stamps, now given once in `capture-clock` instead of twice in `capture-plan`.
- `timeline/replay.clj`: `fx-items`' `:by` and `:beat-offset`.
- `djlink/decks.clj`: `position-at`'s pitch (beat-link's update and the simulator both set it).
- `rekordbox/apply.clj`: `preview`'s shows (`{}` in `state/domains.clj`) and rows (nil reads as none).
- Baseline: three entries deleted (`model.clj` two, `recording.clj` one).
- Tests pass the values now. Two assertions went because they tested a removed default: "no pitch reads as 0 %" and a nameless track being "Track".

**2. Private** (4a2e49351): `automation/curve-name`, `automation/generate-shape`, `layout/target-lines`, `layout/with-clip-effect-rows`, `layout/content-height`, `poses/indices-at`, `region/items-in-regions`, `region/move-result`, `shows/solo-at`. Their docstrings went, as the comment rule asks.

**3. Dead** (9c7ff3f4f): `tap-tempo/beats-per-minute` and its test; the other tap tests cover its cases through `tap`.

**4. Finite checks:** none changed.

## Left, and why

- **Readers of saved or outside values:** `normalize-item`, `loop->clip` and `edit-loop` (a show's loop can be partial), `takes/clip-offset`, `takes/close?`, `replay/saved-offset`, `model/anchor-ms`, `quantize/normalize-settings`, `timecode/show-seconds`, `shows/usable-bpm`, `apply/anchor-ms`, `onelibrary/sequence-no`, `midi_import`'s track name.
- **Optional by design:** ids (`(or id (random-uuid))`), generated names, `:add-clip`'s `:length` (only some presets have one), `clip-timing-ctx`'s start (untimed children).
- **None yet:** `fader-value` (an unmoved fader isn't in the map), `draw-passes`, `new-entries`, `paste-result`'s length (nil when a copy was empty), `poses/copied`.
- **Fallback chains:** `capture-entries`' `:src`, `cue-bpm`, `window-beats`, `voice-name`, `cause-beat`.
- `vibe-src`'s `:input`: the same default is in `vibes/engine.clj` `press`, and events omit `:src`. It needs one home, in another lane's file.
- `automation.clj`'s `scaled-span` defaults: see Findings.
- `tracks/leaf-track?` and `tracks/leaf-track-ids` stay public: `model.clj` has copies that should delegate to them.
- `shows/invariant-violations` and `recording-takes/pass-spans`: tests of other behaviour compare against them.
- `Double/isFinite` in `automation.clj` (per point), `loop-brace` (a sum) and `samples-in-view` (primitive, given infinities on purpose).

## Findings, not fixed

- `automation/edit-points`' `:scale-span` edit (`scaled-span`, and its label in `op-label`) has no sender in `src/`, `dev/` or `test/`. Delete it unless a feature is planned.
- `model.clj` repeats `track-group?`, `leaf-track?`, `find-track`, `leaf-track-ids` and `muted-track-ids` from `tracks.clj`; its other track fns delegate.

## Requests for other lanes

None.

## Checks

On 9c7ff3f4f, macOS arm64: kondo `src test`, 0 warnings. `clj -M:warm`, 1094 tests, 65007 assertions, 0 failures: every test namespace of the four directories, `or-defaults`, `docs`, `comments`, the timeline, recording, shows, rekordbox and history handlers, the show clock, frame service, open sweep, CDJ follow and djlink input tests, the built-in show, the editor's view tests, and the UI tests `timeline-record`, `timeline-editor` and `rekordbox-import`. No type-hinted directory was touched, so no reflection check.
