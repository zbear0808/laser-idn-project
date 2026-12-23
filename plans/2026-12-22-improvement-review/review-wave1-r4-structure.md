# Wave 1 review R4: structure, across the whole diff

**Read at:** `de85d5ab`, diff `origin/master...de85d5ab`. **Checks:** the `quality-review` skill's list, over all five lanes and the integrator's commits.
**Verdict: LAND AFTER FIXES.** No blocker. Four should-fix, each a line or a few; three nits.

## Should-fix

### 1. The plorer skill still opens a cell's editor with a double-click
`.agents/skills/plorer/SKILL.md:187-190`, `:197-198` · check 9, stale doc · *Read*
- Both examples run `(double-click! "#grid-cell-0-0")`, then wait for the "Cue Chain Editor" window. After 1.13 a double-click on a filled cell is one click (`views/components/grid_cell.clj:80-94`), so the cue plays, no window opens and `wait-for` throws after 3 s.
- Agents follow this file to drive the live UI, so it breaks the next one that does.
- Fix: in both places `(right-click! "#grid-cell-0-0")` then `(choose! "Edit Cue...")`, and drop "The first click also triggers the cell's cue".

### 2. The keyframe position is made safe twice, and the second guard is dead and untested
`animation/keyframes.clj:60-67` (`positions-filled`, frames' file, added in `de85d5ab`); `views/components/visual_editors/keyframe_timeline.clj:27-36` and its four callers (views, `21934295`) · check 2, copies across lanes · *Ran*
- `kf/filled` now gives a bad position 0.0 on every way in that I found: Open (`state/persistent.clj:297`), the rig file (`state/rig_file.clj:389`), the rig merge (`events/handlers/menu.clj:214`), and paste and cue or effect files (`state/clipboard.clj:110`). `default-config`'s docstring already says the readers take the values as stored.
- Probe: `open-render-sweep-test` with `position-of` redefined as the plain `(double (:position k))`. 3 assertions, 0 failures. So no test fails if the view's guard goes, and `position-text`'s docstring describes a case that can't arrive.
- Why it matters: two owners of one default (0.0). The next reader copies the view's guard instead of trusting Open.
- Fix: delete `position-of`, read `:position` in the view, and put `position-text` back to taking a position (its test and `keyframe_modulator_panel.clj:283` with it).

### 3. The doc of `:activations` no longer lists what retires a key
`state/domains.clj:65` · check 9, stale docstring · *Read*
- It lists every cause of `:trigger/retire`. 1.8 added three it lacks: a MIDI channel filter change (`events/handlers/input.clj:131-132`), an OSC mapping removed, and Load Defaults (`:188-196`).
- `events/handlers/triggers.clj:5-6` has the same gap in short form: "A source that can't send releases any more". After a mapping change the source still sends them, under another key.
- Fix: add the three to the doc, and in `triggers.clj` say "a source whose releases can't arrive under their key any more".

### 4. The app and the README promise more than the Master does
`views/tabs/effects.clj:27`, `README.md:90` · check 9, text against code · *Read*
- The hint says "the Master always runs last", and the README says it "dims whatever the other cells do". Only a cell with nothing but the Master moves to the end (`services/frame_service.clj:53-60`, `faders/master-only?`).
- Input: add a Scale to the Master cell at [0 3] and put a Set Color at [1 3]. The order is intensity, scale, set-color, so fader 1 doesn't dim it. `frame_service_test.clj`'s "a cell with more than a Master keeps its place" pins this order.
- The click rule uses the other test, `holds-master?`, so that same cell still looks and clicks like a protected Master.
- The behaviour is the frames lane's recorded decision, not a finding. The text is.
- Fix: "a cell with only the Master runs last" in the hint and the README, and in `grid_desc_test.clj:25,27`.

## Nits

### 5. A group with a blank name still shows two ways
`views/dialogs/cue_chain_editor.clj:169` · check 2, a reader that bypasses the new helper · *Read*
- Rename a group to nothing: its row says "Group" (`text/own-name`, `:92`), the panel beside it says "Name: " with nothing after it, because `(:name selected-item "Unnamed Group")` only covers a missing key.
- Fix: `(or (text/own-name selected-item) "Group")`.
- Later, not here: `subs.clj:466-473` spells out `own-name`'s rule by hand (it agrees today), and `timeline/device_chain.clj:105-108` never shows an effect's own name.

### 6. "Is this a fader" is decided in two places, and they disagree at 1.0
`input/osc.clj:115-127` (`step`, remembers each address) and `input/learn.clj:42-57` (`fader-press?`, looks at one value) · check 2 · *Ran*
- Probe: an unmapped address sends 0.5, 0.0, 1.0. `step` knows it is a fader by the first message, but the last one is still a press that `learn/takes?` accepts, so a known fader snapped to the top is learned as a button. D8 says Learn skips a fader.
- The README's wording ("skips values between 0 and 1") matches the code, and it needs a jump straight to full, so it can wait.
- Fix: `step` marks the press of a known fader, and `takes?` reads the mark as well as the value.

### 7. The README's address check has only two answers
`README.md:55` · *Read*
- The card can now also say "Answers, but …" (a malfunction, not ready, refusing this app, or in use). Add it to the sentence.

## Files over 1,000 lines
- `events/core.clj`: 994 to 1,001, the only one the diff takes past the line. A plan item, not a fix here. The seam is the effect fns and their table, which could move to `events/effects/` beside `async.clj` and `timers.clj`.
- `timeline/model.clj`: 1,247 to 1,249.

## Looked at, nothing to fix
- **Copies:** `last-n` replaced all three window leaks, and no other `subvec` in `src/` is a moving window that is `conj`ed to. `midi-clock/new-tempo`, `chain-paths/play-key-of-edit` and `chains/sole-selected` each have one definition, used by all their callers in the diff.
- **`or` defaults:** none new that hides a value. `group_matrix.clj`'s `row-color` reads `domains/new-zone-group`, the one source.
- **Decide and act:** `click-action`, `osc/step` and `unit-problem` return data and have table tests.
- **Workflows:** the jar step's flag lines are in both `build-and-test.yml` and `release.yml`. The step was already in both, and each runs bash.
- **Tests:** the new UI checks after an interaction use `wait-for!` or `holds-for!`, or come after a wait or flush that orders them. `last-n`'s tests would fail on a `subvec` view.
- The saved preview layout and the show length each have one reader or one repair at Open.

## Runs
- `clojure.main` with the `:test` classpath: `open-render-sweep-test` with the raw reader (finding 2), 66 s.
- A scratch script calling `osc/create-osc-handler` and `learn/takes?` (finding 6).
- No suite, no UI test, no CI. Scratch files are in `/tmp`, not the repo.
