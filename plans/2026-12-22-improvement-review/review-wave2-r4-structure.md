# Wave 2 review, r4: structure across the whole wave

Read at `18b34c38` against `origin/master` (merge base `ab1d477f`). The worktree itself was at `e42116fa`, so I read and ran from an export of `18b34c38` in a scratch folder. *Ran*: `laser-show.input.devices-test`, twice, there. Findings of r1 and r2 aren't repeated.

**Verdict: LAND AFTER FIXES** (1 to 3, all small). No blocker.

## Should-fix

### 1. The "nothing happens" half of the pulled-input test passes when no check has run
`test/laser_show/input/devices_test.clj:180, 184, 189, 204, 210`. *Ran.*
- Each "nothing changed" check waits a fixed 60 ms and assumes the 10 ms plug check has run in it. Nothing confirms that it did.
- Mutant: a failed listing (`nil`) read as "no inputs", which drops every connected controller mid-show. With the check every 10 ms the test fails (4 failures). With the check every 300 ms, so none falls inside the 60 ms, the same mutant passes: 18 tests, 0 failures.
- Why it matters: this is the only test of "a failed listing changes nothing". On a loaded CI runner it can go green without testing that.
- Fix: count the calls in the `midi/list-devices` stub and wait with `eventually?` for two more before each of the first four checks. Two, because the first may have begun before the change. After `release!` (`:210`) no call is expected, so a fixed wait is right there.

### 2. README still says the keyboard switch lasts for the session
`README.md:173`: "**Settings → Keyboard** turns keyboard controls on or off for the session." *Read.*
- This wave saves it (`[:config :keyboard]`). It removed the same words from the Gamepad bullet, and `README.md:168` now lists the switch as saved, so the README contradicts itself.
- Fix: end the sentence at "on or off."
- In the same edit, `README.md:167`: "After 60 s the watchdog lets go of either" follows four sentences about integers and faders, so "either" has lost its nouns. Say "of a held vibe key or While-held cue".

### 3. The key for an effect's UI state is written out three times, and now decides which keyframe is edited
`events/handlers/chain/params.clj:241` (`ui-mode-key`), `views/components/effect_parameter_editor.clj:33`, `views/components/visual_editors/custom_param_renderers.clj:556`. *Read.*
- All are "the effect's id, else its path". They agree today. The two copies in views exist because a view may not require a handler.
- The copies are older than the wave, but it touched the one in the parameter editor and gave the key a second job. Before, a copy that drifted showed the wrong tab. Now the view would show keyframe 1 while the handler stores a pick elsewhere.
- Fix: move the function to `animation/chain_paths.clj`, which owns `:ui-path` and which views and handlers may both require. Call it at all three sites and in `keyframe.clj`'s `selection-path`, and update the two docstrings that name `chain.params/ui-mode-key` (`custom_param_renderers.clj:552`, `subs/projectors.clj:277`).

## Nits: take them if the file is open anyway

4. **A check after Undo that was already true before it.** `test/laser_show/ui_test/modulator_editor_test.clj:437-440`. *Read.* The test waits for the keyframes in app state, then for "Keyframe 2 @ 50%", which the screen showed before the Undo. If Undo moved the selection, the old label could still satisfy it. r2's finding 1 changes what this case expects, so whoever fixes that should also assert the selection in app state after `events/flush!`.
5. **A second way to fire a mouse event at a canvas.** `modulator_editor_test.clj:393` (`fire-on-timeline!`) repeats `ui/fire-mouse-at!` (`testfx.clj:452`) to add the secondary button. Fix: give `fire-mouse-at!` a button argument. *Read.*
6. **"FS1 to FS4 are fixed"** in `AGENTS.md:185` and `verify-safety-stage/SKILL.md:21`. The wave updated `docs/FORMAL_VERIFICATION.md` to say FS5 is fixed too. *Read.*

## For a plan, not before landing

- **Link's settings live in two places.** `[:config :link]` and `[:backend :link]` hold the same four values. The pairing is written in `domains.clj:265` and `:420` (defaults), `persistent.clj:394` (`live-switches`) and `timing.clj:98` (`set-link-setting`), with the gamepad's and keyboard's in `input.clj`'s `with-setting`. A new setting that misses `live-switches` saves but isn't applied at start. The CDJ network keeps its settings only in `[:config :djlink]`, and that is the simpler shape. The contract test covers today's keys.
- **The show clock's vibe step is copied into two walks.** `show_clock.clj:179`, `trigger_walk_test.clj:405-413`, `engine_fuzz_test.clj:110`. The wave added the hold limit to the first two. A pure function from runtime and state to reports, called by all three, would let the walks test the real composition.

## Checked, nothing to fix

| Check | Result |
|---|---|
| `src` files past 1,000 lines | None. One test file crosses: `modulator_editor_test.clj`, 898 to 1,006. Its keyframe tests could be their own namespace |
| Copies between lanes | None found. `played-ms`, `selected-index`, `link-latency`, `receive-before` and `bindings/while-held?` are each the one reader |
| `or` defaults | None added that the rules forbid |
| Finite checks | New numbers go through `cue-timing` |
| Decide-and-act | `check-plugs!` does both, in five short steps on one thread. Fine at this size |
| Feature logic in shared paths | The show clock gained three lines; the logic is in `vibes/watchdog.clj` |
| Dead code | No reader left of the old keyframe key, the playhead or the removed discovery functions |
| Other docs | `OUTPUT_DRIVERS.md`, `CLJFX_STATE_MANAGEMENT.md`, the `domains.clj` docs and the changed docstrings match the code |
