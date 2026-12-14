# 03: Conventions and slop (repo-wide audit)

Read-only audit of `origin/master` 801b24f4 in the `tech-debt-review` worktree, using the `deslop` checklist as a whole-tree audit instead of a diff pass. Evidence comes from `rg` sweeps (commands in §5). I didn't run any suite: `clj -M:mac-arm:test -n laser-show.comments-test` failed to start (`-n` was read as a file path, so this worktree's alias wiring differs), which leaves the comments rule checked by grep only.

## 1. Summary

The tree is mostly clean. Comments, `(comment …)` blocks and reflection are guarded by tests: the reflection baseline has entries only outside the hinted output path, and the only `;` lines found are spec or fixture citations in tests and `dev/`. The debt that remains sits where no test looks:
- **`:or` defaults:** 30 sites in `src/`, 9 of them in `animation/generators.clj`.
- **Literal `or` defaults:** about 104 `(or x <literal>)` forms, 29 of which are `(or (:k m) 0/0.0/{}/[])`.
- **Hand-made finite checks:** at least 5 outside the safety stage, one of which regressed after the 12-07 review.
- **Colour palettes:** the same hex palette is copied across four files.

None of this is High on safety. The `or` defaults and the palette copies are the ones that let defaults drift apart.

## 2. Findings

1. **Hand-made finite check regressed in `vibes/rotation.clj:22`** (Med). `setting` reads `(if (and (number? v) (Double/isFinite (double v))) …)`. Consolidation review 08 (`08-cross-cutting.md:86`) recorded it as `(or (cue-timing/finite v) default)`, so this is **regressed**. It is the exact form deslop item 8 removes.

2. **Other hand-made finite checks outside the safety stage** (Med):
   - `animation/fit_guard.clj:21` (`clamped`)
   - `animation/effects.clj:197` (`nan-number?`)
   - `timeline/model.clj:282`
   - `timeline/recording.clj:1304` and `:1477`
   - `timeline/replay.clj:204`

   The `^double` hot-path ones (`animation/types.clj:79-89`, `effects/calibration.clj:14`) are primitive checks on unboxed doubles and should stay. The safety copies (`animation/safety.clj:41,214`, `idn/frame_rules.clj:13`) are report-only (ask first), as 08 already says, and are still **open**.

3. **Pass-through `events/helpers.clj:21` `finite-number?`** (Low). It is `(some? (cue-timing/finite v))` and has 10 callers. It is a pass-through (deslop item 9): callers could use `cue-timing/finite` directly, or the fn could move next to `finite` in `cue_timing`.

4. **`:or` defaults: 30 sites in `src/`** (Med). They fall into three groups:
   - **Shape generators** (`animation/generators.clj:46,72,97,124,150,182,245,260,280`). Each repeats `num-points` and `red/green/blue 1.0`. This was flagged "not verified" in 12-07 `00-overview.md:89` and is still **open**.
   - **Defaults that belong in a constructor or `domains`:**
     - `events/handlers/projector.clj:41`: `zone-groups [] tags #{} scan-rate … enabled? false`.
     - `events/handlers/zone_groups.clj:55`: `color "#808080"`, a copy of `state/domains.clj:166`.
     - `animation/chains.clj:142`: `name "New Group"`.
     - `animation/cue_chains.clj:17`.
     - `animation/modulation.clj:33,45`.
     - `animation/modulator_registry.clj:50`.
   - **API or option maps where `:or` is arguably fine but should be named once:**
     - `idn/stream.clj:243,275`
     - `idn/hello.clj:110`
     - `backend/streaming_engine.clj:86`
     - `output/discovery.clj:156`
     - `state/rig_store.clj:85`
     - `input/djlink_sim.clj:37,104`
     - view props: `list.clj:554`, `commit_field.clj:80`, `canvas_interaction.clj:402`, `now_playing.clj:101`, `status_bar.clj:23`
     - `subs.clj:624`

5. **`(or (:k m) <literal>)` defaults in pure code** (Med). There are 29 of them, among about 104 `(or x literal)` forms in `src/`. The main clusters:
   - `timeline/replay.clj:291-294`: four timing-context fields, each `(or … 0.0)`. The ctx is built in one place, so these are defaults hidden at the read.
   - `animation/keyframes.clj:81-83`
   - `state/rig_file.clj:76,77,104,173,382`: the `{}` fallbacks for a file read are fine at the reader, but they appear five times instead of once.
   - `timeline/model.clj` (6 sites)
   - `timeline/recording.clj:536,1294`
   - `animation/show_time.clj:118,166`
   - `animation/pulses.clj:36`
   - `routing/pad_timing.clj:55`

   Each one is a "where did this value come from" question, and the copies drift.

6. **Copied colour palettes as hex literals** (Med). The same palette appears in four places:
   - `views/dialogs/zone_group_editor.clj:15-24`
   - `vibes/library.clj:198`
   - `timeline/model.clj:24`
   - `state/domains.clj:166,315,320`

   On top of that, `zone_group_editor.clj:64,73` has `(or selected-color "#808080")` twice. These colours are user data, not theme colours, so hex is legitimate. But `css/colour_literals_test.clj:18` allowlists only the editor's copy; the copies in `vibes`, `timeline` and `domains` are simply outside its scan. One `common` or `domains` palette would remove three copies and the `#808080` duplicated with `zone_groups.clj:55`.

7. **Hex literals in `css/list.clj:63,69,74`** (Low, verify). `#803030`, `#A54040` and `#503030` sit in a CSS module, where the rule says to use `theme/semantic-colors`. Check whether `colour_literals_test` exempts `css/`. If it does, the exemption hides these three.

8. **Literals for named values** (Low). `animation/ilda.clj:64` `[1.0 120.0]` looks like the default tempo and should read `cue-timing/default-bpm`; confirm the meaning before changing it. `timeline/layout.clj:316` (`min-lanes-height`) and `animation/colors.clj:25` (hue) are unrelated 120s and are fine. `default-bpm` itself is defined once and re-exported in `domains.clj:13`, which is fine.

9. **Comments** (Low). The only `;` lines found are the citation headers in `test/laser_show/idn/reference_test.clj:72-79,103`, `dev/laser_show/default_show.clj:19-21` and `test/.../effects_pin.edn:1`. Lines 77-79 of `reference_test.clj` explain the test rather than cite a spec section, so they are borderline under the comments rule. I couldn't run `comments-test` (see the top note).

10. **Type hints** (no new finding). The reflection baseline (`test-resources/reflection-baseline.edn`) lists 26 warnings in 11 non-output files and none in hinted dirs. `serialization.clj` (5) and `scale_canvas.clj` (5) are the biggest and are cheap to hint. **Open** since 12-03.

## 3. Proposed improvements

**Quick wins (S, low risk):**
- **Q1.** Make `rotation.clj:22` `(or (cue-timing/finite v) (double (get defaults k)))`, and the same for `fit_guard.clj:21` and `effects.clj:197`. Add focused tests for each namespace.
- **Q2.** Inline or move `events/helpers/finite-number?` (10 callers).
- **Q3.** Replace `zone_groups.clj:55` and `zone_group_editor.clj:64,73` `"#808080"` with the `domains` default.
- **Q4.** Hint `state/serialization.clj` and `scale_canvas.clj`, lowering the baseline in the same commit.
- **Q5.** Fix `ilda.clj:64` to use `default-bpm` if that is its meaning.

**Medium refactors (M):**
- **M1.** Give the shape generators one shared defaults map: `(merge shape-defaults opts)` at the registry or constructor, removing 9 `:or`s (`generators.clj`). Run a contact sheet before and after (AGENTS.md Frames).
- **M2.** Build the timeline/replay timing context complete at its constructor and drop `replay.clj:291-294` and `keyframes.clj:81-83`. Run the replay and keyframe tests.
- **M3.** Move the projector, zone-group and chain defaults (`projector.clj:41`, `chains.clj:142`, `cue_chains.clj:17`) into `state/domains` constructors.
- **M4.** Keep one colour palette (plus the default grey) and point the four copies at it.

**Larger efforts (L):**
- **L1.** Add a kondo hook or a source test that flags `:or` and `(or (:k m) <literal>)` in the pure dirs, with an allowlist file that only shrinks. Without a guard, these come back, as finding 1 shows.
- **L2.** Merging the safety-stage finite copies needs the owner's yes. I'm proposing it, not doing it.

## 4. Order and dependencies

Do Q1–Q5 first, as one deslop commit. M1 touches `animation/` (the frames lane) and M2 touches `timeline/` (the timeline lane); coordinate with those areas' reviews. M3 and M4 touch events, state and views. L1 last, once the counts are down, so its allowlist starts small. L2 waits for the owner.

## 5. Verification

The `rg` sweeps I ran:
- `rg ':or \{' src` gives 30 sites.
- `rg '\(or [^()]+ (literal)\)' src` gives 104 forms.
- `rg 'Double/isFinite|isNaN' src`
- `rg '"#[0-9a-fA-F]{3,8}"' src`
- `rg '120\.0' src`
- `rg '^\s*;' src test dev scripts`

I also read the reflection baseline and the `colour_literals_test` allowlist, and compared against 12-03 `00-overview.md` and 12-07 `08-cross-cutting.md` and `00-overview.md`. Nothing was run on the JVM: the one attempt, `comments-test`, failed to launch.
