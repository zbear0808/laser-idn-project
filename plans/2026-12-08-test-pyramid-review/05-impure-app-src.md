# 05 · Impure source: events, state, views, pure dirs

**Perspective:** source functions in `events/`, `state/`, `views/`, `css/`, `animation/`, `routing/`, `timeline/`, `vibes/`, `triggers/`, `subs.clj` and `app.clj` that decide and act, or read hidden state, so their logic gets tested the long way.
**Read at:** `078d162f` (branch `test-pyramid-review/review`, base `origin/master` 8045f8f9). *Read* means read there. *Ran* means run there (only `clj -M:callgraph callers …` was run; no test suite).
**Earlier plans:** `plans/2026-12-04-tech-debt/02-pure-handlers.md` (02) and `05-pure-dirs-runtime.md` (05). Neither is built: there is no `common/ids.clj` and no `services/ticks.clj`, and both status lines still say Proposed. § 2.0 marks each of their items.

## 1. Summary

- **Handlers and the pure dirs still make their own time and ids, and since 02 was written there are more sites.** `h/current-time-ms` now has 21 callers (02 counted 14). `random-uuid` appears on 28 lines in `events/` and 21 in `timeline/`: `timeline/recording.clj` and `replay.clj` are new since 02, and 02's P4 list misses them. This is why four walks replace `random-uuid` globally, and why the vibe walk's invariant 11 can't compare follow-ups. It is the largest isolation cost in this scope. It costs few seconds.
- **Show time's runtime is still in `animation/`, and so are the zone-debug atoms** (05 open). Pure-dir tests (`show_time_test`, `legacy_shows_test`, `reactions_test`) fill app state with `state/init-state!`, call `reset-runtime!` and stub `events/dispatch!` to test pure steps. They are fast (under 1 s in total), but they share globals and can't run in parallel.
- **The effects are thin, and so are the subs.** The effects decide only on their own I/O result. The subs compute inline, but `subs_test` checks them as units through `fx/create-context`, as `connection-status` shows, so there's nothing to flag there.
- **New findings, where the source forces the long test:**
  - `app/load-rig` mixes the rig-file lock and read with the read-only and recovered decision, and nothing tests it directly.
  - The timeline editor's canvas callbacks are already pure, but they are private and untested in a 1,069-line view.
  - Clock painters compute their label text inside `redraw!`.
  - Some view callbacks call `events/dispatch!` themselves instead of returning an event. One of these, the MIDI channel filter, also hides a bug: a typo or "16" silently changes what MIDI is heard.
- **Seconds:** this perspective's direct savings on the Linux UI suite are small, about 10–12 s of ~627 s. The value is in isolation: tests without globals, `with-redefs` and app state.

## 2. Findings

### 2.0 Cross-check of tech-debt/02 and /05 (*Read*)

| Plan item | Status at 078d162f | Evidence |
|---|---|---|
| 02 P1: one clock (`h/current-time-ms` throws without `:time`; history uses it) | **open, grown** | `events/helpers.clj:13-20` still falls back to `System/currentTimeMillis`. `events/handlers/history.clj:89` and `:413` read the clock. There are 21 callers: `recording.clj` ×4, `vibes.clj` ×5, `vibes/engine.clj:416`, and others |
| 02 P2: ids from an `:id-seed` co-effect | **open, grown** | `random-uuid` is on 28 lines under `events/`: helpers `:31`, `:80`, `:111`; `core.clj:710`; handler files including the new `recording.clj:109-110`, `timeline.clj:326`, `:355`, `:417`, `:423`, `:448`, `shows.clj` ×6, `projector.clj` ×5. Test cost: `walk/counting-uuids` is redefined in 9 places |
| 02 P3: machine reads and globals become effects | **open** | `user.home`: `addons.clj:28`, `rekordbox_import.clj:88`. Debug toggles: `menu.clj:417-419` (IDN, which reads the global back) and `:428-429` (zone). `require`/`resolve`: `menu.clj:443-449`. Play: `timing.clj:69` (`ze/reset-zone-debug!`). Save As's date: `menu.clj:245` → `persistent.clj:487-497` |
| 02 P4: the pure code's ids | **open, list stale** | 02 lists `chains.clj` ×3, `cue_chains.clj` ×1, `zone_maps.clj` ×1 and `persistent.clj`. It misses `timeline/recording.clj:490-491`, `:1024`, `:1034`, `:1128`, `:1148`, `:1180`, `:1183`, `:1737`, `:1751`; `timeline/replay.clj:425`, `:477`; and `timeline/playback.clj:108`. The model's sites (`model.clj:66`, `:534`, `:935`, `:978`, `:1072`, `:1104`, `:1217`, `:1224`) are P7a's |
| 02 P5: logs | open | e.g. `menu.clj:118` `"File > New Project"`, `:444` |
| 02 P6: the ban | open | `.clj-kondo/config.edn` has no clock, random or `resolve` ban for handlers |
| 05 P1: ticks to `services/ticks.clj` | **open** | `animation/show_time.clj:81-100` `!runtime`; implicit arities at `:614`, `:648`, `:652`, `:664`; monitor, tick counter and `await-tick` at `:672-770` (`locking` at `:687`, `:737`, `:752`; `nanoTime` at `:754`) |
| 05 P2: routing debug to `dev-config` | **open** | `routing/zone_effects.clj:8-9` are still `def` atoms, so a reload resets them while `[:debug :zone-routing-debug?]` stays on |
| 05 P3: the gate | **open** | `config.edn:140` `pure-code` still lacks `triggers`, and there's no atom, `locking` or clock ban. `animation/modulation_diagnostics.clj` still exists (`:26` atom, `:54` clock), and nothing requires it |

### Findings

**F1 · High · Handlers read the clock, random ids and the machine (02 P1–P3 open, and grown).** *Read*

> **Verdict:** confirmed with corrections: counts right; the clock fallback matters only for direct handler calls; the debug toggles are untested, not restored; 5 walks + 1 property test (verify-c.md)
- **Where:** the sites in § 2.0's first three rows.
- **Why it matters:**
  - A handler called without `:time` reads the wall clock. So does the vibe engine (`vibes/engine.clj:416`, `(or (:input-time event) (h/current-time-ms event))`).
  - Every id is random, so the same event and state never give `=` effects.
  - The walks stay deterministic only by redefining `random-uuid` globally (`test_support/walk.clj`; 9 `with-redefs`). The vibe walk's invariant 11 excludes follow-ups for this reason (02 § 1).
  - Help's toggles flip process globals inside the handler, so `menu-system-handlers-test` has to restore them.
- **Action:** carry out 02 P1–P3 as written. Re-count P1's and P2's sites on the current tree first, because `recording.clj` and `vibes.clj` are new callers.

**F2 · High · `random-uuid` in the pure dirs has grown past 02 P4's list.** *Read*

> **Verdict:** confirmed with corrections: all 13 sites real; also `recent_file.clj:79`; persistent.clj lines moved to :253 and :435 (verify-c.md)
- **Where:** `timeline/recording.clj` (10 sites), `timeline/replay.clj:425`, `:477`, and `timeline/playback.clj:108`, beside the ones 02 lists.
- **Why it matters:**
  - Recording's pure functions (`write-pass`, the capture plan at `:1751`) make ids inside the algorithm. So a test of a written pass can't compare the whole value, and replays can't be compared by `=`.
  - `timeline.recording-spans-test` is 4.2 s of unit time, the largest pure-dir namespace.
- **Pure signature:** the same functions, each calling `(ids/new-id)` (02 P2's bound source), or taking `:new-id-fn`, as `rekordbox.apply` does with `:new-key-fn` (`rekordbox_import.clj:223`).
- **Action:** add these sites to P4, or to a P7a-style lane after performance recording lands. Once P4 and P7a are done, 05's gate can ban `random-uuid` in `pure-code`.

**F3 · Med · Show time's runtime lives in a pure namespace, so pure-dir tests set up app state (05 P1 open).** *Read*
- **Where:**
  - The runtime: `show_time.clj:614`, `:648`, `:652`, `:664` read `@!runtime`, and `reset-runtime!` (`:704`) reads state.
  - The tests: `show_time_test.clj:41-49`'s `:each` fixture calls `state/init-state!` and `reset-runtime!`, `:560` redefines `!runtime`, and `:463-468` does the same as the fixture. `legacy_shows_test.clj:143-157` and `reactions_test.clj:143-145` and `:347-351` fill app state, stub `events/dispatch!` and call `show-clock/tick!`.
- **Why it matters:** these are fast (0.38 + 0.74 + 0.06 s), but they share process globals. A failure leaks into the next test, and the pure `step` is only ever reached with the global runtime.
- **Action:**
  - 05 P1, including its NEW `show-time/fresh-runtime [state]`.
  - Then `show_time_test`'s step tests build `(fresh-runtime s)` and call `show-time/step` on a value, and only the tests that check handler round trips keep the fixture.
  - The `show-clock/tick!` callers are the services perspective's, under the same plan (§ 4).

**F4 · Med · `app/load-rig` decides and acts, and has no unit test.** *Ran* (callgraph: callers are only `start!` and `start-test!`)

> **Verdict:** confirmed with corrections: `rig-file/loaded-rig` would make a require cycle (history → rig-file); put it in `app.clj` or a namespace above both; ~0.8–1.2 s (verify-c.md)
- **Where:** `app.clj:141-156`. It calls `rig-store/lock!` and `rig-store/read!`, reads `.lastModified`, then decides `:status` (`:locked` when another window holds the lock), `:read-only?` (not locked, or `:newer`), `:written-at`, `:recovered?`, and the group merge.
- **Tests that reach it:**
  - `ui-test.rig-report-test/read-only-rig-shows-a-banner-test` (1.64 s): it starts the app twice and has a `Thread/sleep 800` (`rig_report_test.clj:114`).
  - `…/rig-status-line-says-saved-test` (2.21 s): it starts the app twice.
- **Pure signature:** `(rig-file/loaded-rig state {:path p :locked? b :read {:status :doc :notice} :modified ms}) → {:state :notice :recovered?}`. The thin shell left in `load-rig` is `lock!`, `read!`, `lastModified`, then that call.
- **Which tests become unit tests:**
  - A table: locked/`:ok`, unlocked/`:ok` (→ `:locked`, read-only), `:newer`, `:recovered` while locked (→ `recovered? true`), `:recovered` while unlocked (→ false), `:missing`, `:reset` with a notice.
  - The read-only test's "a change never reaches the file" is already a unit test, `events.rig-autosave-test/read-only-rig-requests-no-write-test` (`:94`).
  - The UI test shrinks to one banner per cause, with no sleep.
- **Saves** ~1.5 s.

**F5 · Med · The timeline editor's canvas callbacks are pure but private and untested.** *Ran* (callgraph: no test callers)
- **Where:** in `views/components/visual_editors/timeline_editor.clj` (1,069 lines, over the quality-review limit): `preview-value` `:294`, `on-press` `:322`, `on-release` `:358`, `clip-menu-items` `:389`, `on-context-menu` `:415`, `on-key` `:428`, `count-in-text` `:594`. Each maps `value` × input to `{:dispatch …}`, a menu or text, and touches no node apart from the `KeyCode`/`MouseButton` constants.
- **Tests that reach them:**
  - `ui-test.takes-test`: 14.5 s over 12 tests. Seven are `^:os-specific`, so they run on every OS.
  - `timeline-editor-test`: `select-all-leaves-lane-items-test` 0.85 s, `timeline-delete-key-removes-selected-clip` 0.68 s, `shortcut-u-…` 0.79 s, `shortcut-shift-u-…` 0.82 s, `clip-menu-selects-then-quantizes-test` 0.88 s, `clip-menu-keeps-the-selection-it-is-in-test` 0.71 s, `timeline-escape-cancels-drag` 1.18 s.
- **Action:**
  - Move the callbacks, unchanged and public, to **NEW** `views/components/visual_editors/timeline/canvas_input.clj`, beside `gesture.clj` and `drop.clj`, which already have unit tests (`timeline/gesture_test.clj`, `drop_test.clj`).
  - Unit tables: `on-key` for each key × shortcut/shift × selection, range or dragging; `on-release` for each `gesture/finish` shape (lane click with and without a main range, clip-comp); `clip-menu-items` for a take row and a main row.
  - Keep one `^:os-specific` UI test per shortcut, because that is the OS wiring. Drop the cases that only assert which event was sent: select-all's hidden-lane filtering becomes `layout/visible-item-ids` plus `on-key` A.
  - This also cuts the view below 1,000 lines.
- **Saves** ~3–5 s on Linux, more across the three OSes.

**F6 · Med · Clock painters compute their text inside `redraw!`.** *Read*
- **Where:**
  - `views/components/now_playing.clj:32-51`: elapsed, remaining or "loop", and the timecode with ≈.
  - `timeline_editor.clj:594-611`: `count-in-text` (private) feeds `redraw-readout!`.
  - `views/tabs/perform.clj:83-86`: `redraw-rec!`.
- **Tests that reach them:**
  - `ui-test.now-playing-test/now-playing-follows-the-clock-test` (1.72 s) drives show-clock ticks to check a table of three label texts per tick.
  - `timeline-record-test/readout-counts-in-only-for-app-states-session-test` (0.49 s) publishes snapshots to check `count-in-text`'s session rule.
- **Precedent:** `vibe_rotation.clj:38` splits `redraw-countdown!` from a pure `countdown-text`, and `views/components/vibe_rotation_test.clj` tests that text.
- **Pure signature:** `(now-playing/texts pos {:length :bpm :approx? :tc-start :fps :loop?}) → [elapsed remaining tc]`, with `count-in-text` public (or moved, per F5).
- **Action:** make the text functions public and unit-test them (the 120 BPM table, loop, approx, stale session). The UI tests keep one tick each, plus pause and stop, which are wiring.
- **Saves** ~1 s.

**F7 · Med · Some view callbacks dispatch instead of returning an event, and one of them hides a bug.** *Read*

> **Verdict:** confirmed, worse than reported: "16", "," and "-1" give an empty filter (all MIDI but timecode dropped); "1, 16" drops 16 silently; reject out-of-range numbers (verify-c.md)
- **Where:**
  - `views/components/midi_settings.clj:132-137`: `:on-action (fn [evt] … (events/dispatch! …))`.
  - `timeline_editor.clj:802-805` (`set-snap`) and `timeline/device_chain.clj:60-62`: both compare against a value captured at render (`(not= v (:value snap))`, `(not= on (boolean enabled?))`). That decision is stale-closure-shaped, and it belongs in the handler, which reads the current state.
  - `inline_edit.clj:38-41`, `timeline/header.clj:262-266` and `:322-325`, `custom_param_renderers.clj:417-420`, `dialogs/zone_pattern_editor.clj:70-72`.
- **Why it matters:**
  - The repo's cheap test for a field is a description test, which calls `:on-commit` and reads the event (`views/components/osc_settings_test.clj:25-35`). A callback that dispatches can't be tested that way without redefining `events/dispatch!`. Tests redefine it 40 times today (`applied_value_test`, `modulator_editor_test`, `grid_test` …).
  - **The bug in `midi_settings.clj`:**
    - `parse-channel-filter` (`:40-51`) returns nil when any token fails to parse. nil means all channels (`input/midi.clj:167-173`), so typing "1, x" silently drops the filter.
    - "16" parses, but 16 is outside 0–15 and gets dropped, which leaves `#{}`. With that filter no channel passes (`midi.clj:107-108`), so all MIDI input goes silent.
    - The field also never commits on focus loss, unlike every other field in the app.
- **Action:**
  - The MIDI field becomes a `commit-field`. Its `:on-commit` returns an event, or nil for text that isn't a channel list, and blank stays nil (all channels).
  - The handler refuses an empty set.
  - The others return event maps: use cljfx map events with `:fx/event`, or an `:on-commit`-style return. Their "same value, send nothing" checks move into the handlers.
  - Tests: a description test of the MIDI field, and a handler test for the empty set. `settings-test/midi-channel-filter-commits-test` (0.84 s) shrinks to one Enter.

**F8 · Low · Text parsers are copied across views, and a UI loop repeats a unit test.** *Read*
- **The copies:** `(parse-long (str/trim …))` appears at `tabs/projectors.clj:296-298`, `djlink_settings.clj:97` and `step_grid.clj:406`. There is also `toolbar.clj:95-97` `parse-bpm`, and `events/helpers.clj` has `parse-number-text`.
- **Already tested:** `commit-field/parse-port` (`commit_field.clj:13-18`) is checked by `osc_settings_test/port-field-commits-a-port-test` (`:25`), including "abc", "0", "70000", "" and "-1".
- **The repeat:** `ui-test.settings-test/port-field-takes-only-a-port-test` (2.92 s) loops over the same four bad values twice each (`settings_test.clj:233-243`). That is a test finding, and it's also the UI perspective's.
- **Action:**
  - One `parse-whole` beside `parse-port` in `commit_field.clj`, used by the three sites, with a description test of each field's `:on-commit`.
  - The port UI test keeps Enter, focus loss and one refused value.
- **Saves** ~1.7 s.

**F9 · Low · The step grid's "a new cell, so paint" decision is buried in a listener.** *Read*
- **Where:** `views/components/step_grid.clj:145-154` `body-dragged!` compares `at` with the capture's `:last-cell`, updates the capture and dispatches.
- **Tests that reach it:** `ui-test.step-grid-test/intra-cell-motion-dispatches-nothing-test` (4.72 s) fires 100 synthetic drags to check "nothing within one cell".
- **Pure signature:** `(step-grid/paint-step capture at) → nil | {:last-cell at :event {…}}`, in `routing/step_grid.clj` beside `cell-at`.
- **Which tests become unit tests:** a table (same cell, a new cell, no capture). The UI test keeps a press, a 4-cell drag, the release and the one undo step.
- **Saves** ~3 s.

**F10 · Low · File > New derefs a load-time delay, and its error branch is untested.** *Read*
- **Where:** `events/handlers/menu.clj:120` `(if @persistent/default-show …)`. The text `default-show-unreadable-text` appears in no test (grep).
- **Why it's only Low:** `app/starter-state` forces the delay at start, so in practice this is a constant.
- **Action:** a handler test with `default-show-state`'s 2-arity, `(persistent/default-show-state state nil)`, through a `contents` argument. Or let the handler take the contents from a constant passed in by `new-project-state`.

**F11 · Low · The dev-mode sub reads a JVM global.** *Read*
- **Where:** `subs.clj:1946-1950`. `views/status_bar_test.clj:165` and `:179` redefine `dev-config/dev-mode?`.
- **Action:** `app/start!` and `start-test!` write `[:debug :dev-mode?]` once, and the sub reads it with `sub-val`. Low priority: it's constant for the life of the JVM.

**F12 · Low · Handlers call pure state updaters that live in device namespaces.** *Read*
- **Where:** `input/midi.clj:167-185` (`set-channel-filter`, `enable`, `disable`), `input/osc.clj:177-193`, and `input/link.clj:410-435` (`enable-link!` and `disable-link!` are pure apart from a log line, and named `!`). They are called from `events/handlers/input.clj:62-66`, `:128`, `:178`, `:184` and `timing.clj:230-231`.
- **Why it matters:** handler tests load device namespaces (`javax.sound.midi`, sockets) just to use an `assoc`.
- **Action:** move them to `input/status.clj` or a `*-config` namespace. This is the input perspective's (§ 4).

**Considered, not flagged:**
- **`events/core.clj`'s effects** (`:316-660`) are thin. `save`, `load`, `scan`, `rekordbox-read` and `addons-install` branch only on their I/O result. `:show-clock/read` (`:422-435`) is the right shape for clock data: the clock arrives as data in a follow-up event.
- **The subs** compute inline, but they're unit-tested through `fx/create-context` (`subs_test.clj:956`, `:983`).
- **Registry reads in handlers** (`chain/params.clj:69`, `:117`, `modulator.clj:68-141`) are by design (`animation/registries.clj:1-16`). They are load-time code tables, and handler tests need no setup for them.
- **`views/key_triggers.clj`** already delegates to the pure `keyboard/decide`, and **`list_dnd.clj`** has `list_dnd_test`.
- **The "locked … show applied values" UI tests** (zone-patterns 5.1 s, vibes 4.2 s, rig-strip 3.9 s) check that JavaFX controls snap back: keep.
- **`safety_editor.clj:174` `parse-coord`** is next to the safety stage: reported, not proposed.
- **Out of lens, noticed:** hex colour literals in `rig_strip.clj:342-346`.

## 3. Proposed changes

**Quick wins (S):**
- **F7, the MIDI channel field**: `midi_settings.clj`, `handlers/input.clj` and a NEW description test. Risk: low (it fixes a bug).
- **F8**: `commit_field.clj` `parse-whole`, used by its 3 callers; shrink the port UI test. Risk: low.
- **F6**: `now_playing.clj` and `perform.clj` text functions made public, with unit tables. Risk: low.
- **F10 and F11**: one handler test, and one state key. Risk: low.

**Medium refactors (M):**
- **F4**: `rig-file/loaded-rig` and the `app.clj` shell; shrink `rig_report_test`'s two tests. Risk: low. No saved file changes, but it touches the start path, so run `app-lifecycle-test` and `rig-report-test`.
- **F5**: NEW `timeline/canvas_input.clj` and its unit tests; trim `takes_test` and the key and menu tests. Risk: low (a verbatim move).
- **F7, the rest**: the dispatching callbacks return events. Risk: medium, since each event's handler gains its "same value" check.
- **F9**: `step-grid/paint-step`. Risk: low.

**Larger efforts (L):**
- **F1 and F2**: 02 P1–P4 (and P7a), re-counted. Risk: medium, spread across many files.
- **F3 plus 05 P2 and P3**: as 05 plans, then convert `show_time_test`'s step tests to `fresh-runtime`. Risk: medium (it needs the output walk at 200 seeds, per 05).

## 4. Order of work and overlaps

1. **Quick wins first.** They are independent, and F7's MIDI change is a real bug fix.
2. **F4, F5 and F9** are independent of each other, so they can run in parallel lanes that own separate files.
3. **02 P1 → P2 → P4** (with F2's extra sites), then 05 P1 → P2 → P3. 05's lane 2 and 02's P3 share `menu.clj:417-429` and `timing.clj:69`, so follow 05 § 10's seam.

**Overlaps with the other perspectives:**
- **UI tests:** F4's, F5's, F6's, F8's and F9's UI shrinks are also test findings. Count each one once.
- **Services and backend:** the `show-clock/tick!` callers in pure-dir tests, `show_clock.clj:238-243`'s `get-raw-state` and `mtc/current`, and 05 P1's engine side.
- **Input:** F12, and `events/handlers/input_mapper.clj:28`'s dispatch atom (tech-debt/03).

## Top candidates by seconds saved (Linux UI unless noted)

| # | Change | Tests that shrink | Now (s) | Saved (s, est.) |
|---|---|---|---|---|
| F5 | Canvas callbacks to `canvas_input.clj` | `takes-test` (12), timeline key and menu tests (7) | ~20 | 3–5 (×3 OS for the os-specific ones) |
| F9 | `step-grid/paint-step` | `intra-cell-motion-dispatches-nothing-test` | 4.72 | ~3 |
| F8 | Port loop → description test | `port-field-takes-only-a-port-test` | 2.92 | ~1.7 |
| F4 | `rig-file/loaded-rig` | `read-only-rig-shows-a-banner-test`, `rig-status-line-says-saved-test` | 3.85 | ~1.5 |
| F6 | Painter text functions | `now-playing-follows-the-clock-test`, `readout-counts-in-…` | 2.21 | ~1 |
| F7 | MIDI field → `commit-field` | `midi-channel-filter-commits-test` | 0.84 | ~0.4 |
| F1–F3 | 02 and 05 | walks, `show_time_test`, `legacy_shows_test`, `reactions_test` (unit) | ~5 | ~0 s: they gain isolation and `=`-comparable effects |
