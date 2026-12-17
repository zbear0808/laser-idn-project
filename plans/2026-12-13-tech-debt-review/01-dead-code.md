# Dead code review (tech-debt lens), 2026-12-13

Worktree `tech-debt-review/review` at `801b24f4`. Paths are under `src/laser_show/` unless stated.

## 1. Summary
The tree is clean: `clj -M:kondo --lint src test scripts --parallel --fail-level warning` gives 0 errors and 0 warnings, and `clj -M:callgraph dead` lists 188 rows. Of those, 160 are `test-only`, 24 `dev-only`, 3 `internal` and 1 `none`. That is down from the 208 counted in `plans/2026-12-07-consolidation-review/12-dead-code-plan.md@5257d6b5`, whose D0–D2 deletions held. About 105 of the 188 rows are one thing: **protocol receivers built but never wired into the app** (`dmx/`, `services/rasterizer.clj`, the Art-Net path in `input/timecode_hub.clj`). That code is staged for `plans/2026-12-09-protocols` rather than dead, but nothing outside its tests runs it. What remains is small: public vars only their own namespace uses, test seams, one false positive in the call graph, and a stale status line in the protocols plan. I found no unused dependencies and no orphan resources.

## 2. Findings

1. **Protocol receivers have no production caller (Med).** 99 rows, all `test-only` (verified with callgraph):
   - `dmx/sacn.clj` (41 rows, 239 lines)
   - `dmx/artnet.clj` (26 rows, 142 lines)
   - `dmx/merge.clj` (22 rows, 156 lines)
   - `dmx/bytes.clj` (6 rows), `dmx/edges.clj` (4 rows)

   No namespace in `src/` or `dev/` requires `laser-show.dmx.*` (checked with `grep -rln laser-show.dmx src dev`, which matches only the dmx files themselves). Recent commits (`ed4b4652`, `a4ea53a7`) keep fixing and maintaining code that ships nowhere. **Why it matters:** it costs upkeep and CI time, and the call graph's `dead` list carries 100 rows of noise, which hides real dead code.
2. **`services/rasterizer.clj` is test-only (Low–Med).** 11 rows (`canvas`, `draw!`, `jpeg` …). Its only users are `test/laser_show/test_support/contact_sheet.clj` and `rasterizer_test.clj`. That is a legitimate use, but the namespace lives in `src/` and ships in the jar. Either move it to `test/` (`test_support`), or root it as planned for NDI (P5).
3. **The Art-Net timecode path in `input/timecode_hub.clj:95-146` is dead (Med).**
   - 7 rows: `step-artnet`, `on-artnet-tc!`, `reset-artnet!` and the private constants they use.
   - `:artnet` appears in the source list at `:51`, but nothing outside tests ever feeds it. The settings UI can therefore show a source that never runs.
   - This belongs with Finding 1's wiring.
4. **The protocols plan's status line is stale (Low).** `plans/2026-12-09-protocols/00-overview.md:3` says wave 1 is built, but its "Start here" (`:8`) still says "Nothing from this plan is built". Nobody owns the wiring step that would turn Findings 1 and 3 live.
5. **Public vars used only in their own namespace (Low).** Three `internal own-ns` rows:
   - `events/handlers/history.clj:67` `handle-keep-gesture-open`
   - `idn/stream.clj:193` `write-point!`
   - `views/components/visual_editors/timeline/header.clj:266` `re-enable-button`

   Each should be `defn-`. `write-point!` is in `idn/`, so check that the reference and encoder tests don't reach it through var access first.
6. **Test seams in `src/` (Low, mostly keep).** These include:
   - `input/store.clj:22,36`, `input/router.clj:26` `clear-handlers!`
   - `input/midi_clock.clj:106` and `input/mtc.clj:137` `reset-decoder!`
   - `state/history.clj:427,432` `undo-label`/`redo-label` (78 test callers)
   - `routing/compose.clj:114,139,178` (`split-sides?`, `cue-plan`, `build`)
   - `services/offline_render.clj:123` `cue-ticks`
   - `timeline/recording.clj:1524` `pass-spans`
   - `timeline/shows.clj:240` `invariant-violations`
   - `triggers/tap_tempo.clj:41` `beats-per-minute`
   - the view probes `applied_value.clj:34`, `clock_view.clj:89`, `canvas_interaction.clj:244`, `keyframe_timeline.clj:22`, `list_dnd.clj:23`

   These are class C ("test seam") in the 12-07 plan. `compose/build`, which has a single test caller, is suspect: if the app composes through a different entry, the test is checking a path the app never takes.
7. **`animation/safety.clj` has `identity?`, `inside?` and `intervals` as test-only (Low, safety stage).** Propose nothing beyond noting them. Any move needs the owner's yes.
8. **The callgraph has a false positive (Low).** `state/subscription_cache.clj:11` `put` is reported as `none` (no caller), but the `deftype TwoGenerationCache` methods below it call it (`hit`/`miss`). The call graph doesn't see calls from inside `deftype` or `reify` bodies. Fix: walk deftype method bodies in `scripts/callgraph.clj`, or add it to `:keep`.
9. **Dev-only rows (Low, keep).** `input/djlink_sim.clj` (21 rows) and `djlink.clj:116-127` feed the simulated decks, which are live from the djlink Settings (`djlink_settings.clj:133`). They are correctly dev-only. `show_clock/running?` and `persistent/default-show-files` are dev-only too.
10. **Hello command constants (`idn/hello.clj:12-27`) are kept on purpose.** The 12-07 wave-3 decision says spec constants stay, so these 8 rows are not debt.

**Deps and resources (verified by grep, no finding):**
- Every `deps.edn` dependency has a user in `src/` (timbre in `app.clj:9`, core.cache in `subscription_cache.clj`, and so on).
- Every file in `resources/` is referenced: the icons by build and scripts, `ilda/*.ILD` by `animation/ilda.clj:45`, `ableton.svg` by one view.

**Prior reviews:**
- 12-07 D0–D2: fixed (row count 208 → 188, and most of what remains is the new dmx code).
- 12-07 § 12 "Left" items are outside this lens: still open, not regressed.
- Improvement-review T10 (dead code): fixed.

## 3. Proposed improvements

**Quick wins**
- **Q1.** Make the 3 `internal` vars private (Finding 5).
  - Files: `events/handlers/history.clj`, `idn/stream.clj`, `timeline/header.clj`.
  - Effort S, risk low. Run the history, stream and timeline-header tests.
- **Q2.** Teach the call graph about calls inside `deftype` and `reify` bodies, or add `subscription-cache/put` to `:keep` (Finding 8).
  - Files: `scripts/callgraph.clj` and its config, plus its fixture test.
  - Effort S.
- **Q3.** Fix the protocols plan's "Start here" and status lines (Finding 4). Docs only, effort S.

**Medium refactors**
- **M1.** Decide what happens to the protocol receivers (Findings 1 and 3). This is an owner question.
  - (a) Wire them: a plan step that starts the Art-Net and sACN receivers from `output_runtime` or input sessions and routes ArtTimeCode into `timecode_hub`.
  - (b) Or root them in `callgraph` config as `:api-namespaces "staged for protocols P3/P4"`, so they leave the dead list until (a) is done.
  - Effort M for (a), S for (b). Risk: device threads; follow the output-lifecycle walk rules.
- **M2.** Move `services/rasterizer.clj` to `test/laser_show/test_support/`, unless NDI is about to start (Finding 2). Effort S–M, risk low; the contact-sheet docs in the `targeted-ui-testing` skill need updating.
- **M3.** Check `routing/compose/build`, which only tests call (Finding 6). Point its test at the entry the app actually uses, then delete `build` or make it private. Effort S–M.

**Larger efforts**
- **L1.** None. Dead code is under control. Once M1 roots the staged code, add a CI check that fails on new `none` rows from the call graph. Effort M.

## 4. Order and dependencies
1. Q1, Q2, Q3 first, in any order.
2. M1 needs the owner's answer and the protocols plan (`2026-12-09-protocols`); coordinate with whoever reviews the input and output areas.
3. M2 waits on the M1 decision, because NDI uses the rasterizer.
4. L1 comes after M1 and Q2, so the gate starts at zero.
5. The safety rows (Finding 7) are not touched.

**What I ran:** `clj -M:callgraph dead` (counts from its TSV output), `clj -M:kondo` (clean), and `grep` for requires, deps and resources.
