# Dead and test-only code: what it is, and what to do with it

**Status:** In progress (2026-12-09; D0, D1, D2 and F-1 … F-6 built; what's left is § 12)   **Last verified against:** 998732ea
**Depends on:** repo-deslop (lands first); tech-debt/07 P1, 06 P3, 03 P3, 05 P3, 08 § 1.5, 11 P2 (items they own stay there, § 4)   **Supersedes:** none   **Related findings:** this folder's 02 F5/F6, 03 F9/F13, 04 #1/#3/#16, 05 F1/F2, 08 F4/F10

Paths are under `src/laser_show/` unless they start with `test/`, `dev/`, `plans/` or `.clj-kondo/`.

## Start here

- **The question.** 208 public vars under `src/` have no caller in `src/` or `dev/` (`dead-vars.tsv`: 95 with no caller at all, 113 called only by tests). Were they unfinished features, features something else replaced, or something else?
- **How it was answered.** Five read-only reviewers classified every row by area (`10-dead-input.md`, `10-dead-output.md`, `10-dead-state-subs.md`, `10-dead-animation-routing.md`, `10-dead-timeline-views.md`), with `git log -S` for each one's history. A sixth looked for call-graph tools and built a reachability prototype (`11-call-graph-tooling.md`, `callgraph/`). A seventh classified 25 event types that handlers accept but nothing sends (`10-dead-events.md`, § 6).
- **The answer: only one thing is an unfinished feature,** and it isn't one of the 208 vars: the gamepad on/off switch, an event pair the app handles but no control sends (§ 6, D-8). 0 of the 208 rows are class A. Every replaced var's replacement has shipped, with its own tests. The one near-miss is `hello/ping-device`, which the UX review's planned **Test** button would start from (§ 1, D-3).
- **So the plan is to delete, apart from that one switch.** There are about 1,410 src and 755 test lines to delete, counting the unsent events. About 620 of the src lines are already owned by open tech-debt plans, so this plan adds about **790 src and 610 test lines**. Reachability adds more: the prototype finds **107 more src vars** that are dead only because dead code is all that uses them (§ 1.3).
- **Answered 2026-12-08: all ★** (D-1 … D-9), with one condition from the owner: before anything is deleted, re-check that no other unfinished feature hides in it (the gamepad switch was one: backend built, no UI). Wave 1 runs now: four read-only feature hunts (`13-features-*.md`), lane `consolidation/kondo-defstate` (the `defstate` false positives), lane `consolidation/callgraph` (D0), lane `consolidation/gamepad-switch` (D-8). Brief: `brief-wave1.md`.
- **The feature hunts reported (2026-12-08):** `13-features-files.md`, `-events-subs.md`, `-registries.md`, `-plans.md`.
  - **Your two examples have no feature behind them.** The "zip importing" code is the old lenient Open, which `0c28982f` replaced with the strict reader. The old save code was deleted in the deslop. File > Export was only ever a do-nothing stub, removed in `81543135`; Save As covers it.
  - **They found five half-built features besides the gamepad switch** (§ 10, F-1 … F-6).
  - **They also found things the deletion lists had wrong.** `save-state-debug!` is live (Help ▸ Save State Debug…, reached through `resolve`), so D3's move is dropped. The hold list (§ 10) names everything D1 must not delete.
- **Wave 1 lanes:** `consolidation/gamepad-switch` is done (`6d833835`) and `consolidation/kondo-defstate` is done (`c574d792`); `consolidation/callgraph` is still running.
- **Next is** wave 2, the D1 deletion lanes (`brief-wave2.md`), and the owner's answers to F-1 … F-6.

## 1. What the 208 rows are

| Class | Rows | What it means | What happens to it |
|---|---|---|---|
| A, incomplete feature | **0** | — | — |
| B, superseded | 50 | Something else does the job now (each replacement is named, with its commit, in the area files) | delete, or move into the test that still uses it |
| C, test seam | 33 | Tests need it to reset or observe state the app keeps | keep public (21), move to test-support or into the test (9), rewrite tests to the existing writer (3) |
| D, spec constant or public API | 45 | IDN spec values; the add-on API in `output/api.clj` | keep the 12 API vars and the 5 tested Hello command words; delete 28 unused spec values (D-1) |
| E, false positive | 38 | Made by `defstate` (24 `*-initial` defs), reached by `resolve`/`requiring-resolve`, `defrecord` names, the JFR print fns `dev/user.clj` resolves | keep; the new script (§ 5) roots them |
| F, dead leftover | 42 | Never had a caller, or lost its last one | delete |

### 1.1 Superseded features, by area (B)

| Area | What was replaced | By (file:line in the area file) |
|---|---|---|
| input | The router's pattern subscriptions and `on-note!`/`on-control!`/`on-trigger!`/`on-any!`: the old Seesaw app's wiring, notes to grid cells | one global handler, the input mapper (`input_mapper.clj:92`), using learned bindings since `efa1f231` (2026-02-21) |
| input | `learning-target` | `binding-attempt`'s `:target` (`0fe3f454`) |
| input | the `initial-state` maps in MIDI, OSC and Link | `state/domains.clj`. The copies have drifted: `osc/enabled?` assumes on, while domains says off |
| output | Hello's DAC registry, sequence counters, unregister/reset fns | the `:idn` driver's own session (`5a9a41c2`) |
| output | `create-engines`; `max-points-for-size` | `output_runtime/wanted` + `sync!` (`5dce1326`); `max-points-per-message` |
| state/subs | `project-file`, `preview-config`, `enabled-projector-services`, `selected-zone-group`, `zone-group-usage`, `show-list-rows` | the Nov 19–25 rewrites: `selected-target-group`, `ref-usage`, `show-rows`, the pane's measured size |
| state | `migration/zones-z2` | `zones-z2-show` + `zones-z2-rig` (`39bde4d5`) |
| animation | `can-add-group-at-path?` | the depth check in `views/components/list.clj:567-568` (`d9c2adf3`). Note: handlers never check depth, so deleting it removes no enforcement |
| animation | `normalized->hsv`, `rgb->oklab`, `oklab->oklch` | `hsv-hue` and the `let-oklab` macros (`7ec652f1`) |
| animation | `effects/effect?`, `time/ms->beats` | `(not (chains/group? …))`; nothing (its last callers went in `0636ba80`) |
| routing | `rig/normalize-target`, `zone-maps/pin`, `zone-remap/run-stage` | `targets` (`f16c0011`); `frame_service.clj:313-327` `run-zone-stage` |
| timeline | `flatten-visible-tracks`, `parent-track`, `quantize-items` | `layout/rows` (`ad190728`), `:track-inherits` (`79f9509f`), the private `quantize-item` behind the `:quantize` op |
| views | `driver-fields`, `parse-payload`/`encode-payload`, `fold-text`, `gesture/cancel` | `grid-cells` (`5a9a41c2`), `parse-drag-payload` (`4314dba0`), `subs/pattern-fold` (`8315b073`), `:cancel-drag?` |

The other unmerged branch the brief asked about, `origin/implement-oklab-color-space-…`, isn't an unfinished feature either. It is one Jules-bot commit from 2026-02-06, and `1a5bafc2` landed the same conversions the next day. Its second effect, Oklab Lerp, was never ported (D-5).

### 1.2 Dev tools and test seams to keep

- `input/djlink_sim.clj` (7 rows): a CDJ simulator. `README.md:181`, `dev/user.clj:362-366`, the UX screenshot script and three test namespaces use it.
- Kept public (class C):
  - `clear-handlers!`, `learn/waiting`, `mtc/reset-decoder!`, `gamepad/running?`, `djlink/simulated?`
  - `output-errors/clear!` (53 test uses), `compact-config`
  - `history/undo-label`/`redo-label`, `set-folder-opener!`
  - `list-effects`, `keep-mask`, compose's `split-sides?`/`cue-plan`/`build`
  - `attached-count`, `running-timers`, `list-dnd/drag-content`
  - `pass-spans` (until 04 #2 merges the two folds), `shows/invariant-violations`. Running it on open would be a new UX decision, so it stays a test oracle.
- The safety stage, kept and not proposed for change: `safety/identity?`, `inside?`, `intervals`.

### 1.3 What the list missed (transitive and direct)

`dead-vars.clj` counts a use from another dead var as a use. The reachability prototype (§ 5), rooted at `app/-main`, at every top-level form the app loads (registries), at `defstate`, at `output.api` and at quoted symbols, finds **107 more src vars** (`callgraph/extra.txt`):
- **Real:**
  - `input.router/register-handler!` (only the dead `on-*` helpers call it)
  - `subs/show-title`, `zone-group`, `projectors-in-zone-group`, `virtual-projectors-in-zone-group`
  - `extractors/projectors`, `projectors-items`
  - `effects/apply-effects-one-by-one`, `time/bpm->ms-per-beat`, `tap-tempo/beats-per-minute`
  - `input.store/get-continuous-value`, `clear-continuous-values!`
  - `idn.stream` parsers (`parse-channel-message-header`, `parse-channel-config-header`, `packet-info`), `MAX_FRAGMENTS_PER_FRAME`
  - `modulation_diagnostics`, `experiments/*`
- **Hello (22):** the registry cluster, plus `ping-device`, `send-ping`, `send-rt-close` and `send-rt-abort`. Your 2026-12-07 decision keeps "Hello's ping and close" (`.clj-kondo/config.edn:106-108`), while tech-debt/07 P1 deletes the registry (D-3).
- **Dev-only (48):** JFR, djlink-sim, and the test-mode API AGENTS.md documents (`start-test!`, `test-mode?`, `write-state!`, `output-runtime/registry`). These are not dead: they need a keep list (§ 5).

## 2. Root cause

Features were rebuilt in place (the input mapper, the `:idn` driver, the output runtime, track layout, drag payloads, the zone rewrite) and the old entry points stayed, because their tests still called them. No check fails when the last src caller of a public var goes. kondo's `:unused-public-var` isn't on in CI, clojure-lsp's exempts all of `idn.*`, and its `defstate` exemption never matches, because the hook expands `defstate` to a plain `def`.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `register-global-handler!`, the learn slot (`input/router.clj`) | what the router keeps (~75 lines) |
| `binding-attempt` (`input/learn_attempt.clj`) | the 12 test sites of `learning-target` |
| `state/swap-state!` (`state/core.clj`) | the 131 test uses of `reset-state!`/`assoc-in-state!` (D-4) |
| idn-mock-receiver's `wire/check`, `decode-all` (pinned in `deps.edn`) | the tests that used `stream/validate-packet` and its parsers (an outside oracle: the tests move to it, and it doesn't change) |
| `test/laser_show/test_support/` | `create-engine`/`stop!` (D-2), `zones-z2`, `owned-paths`, `takes/subtract`, `zone-reaction?` |
| `targets_test` | gains `pin-test` when `zone-maps/pin` goes (it is `targets/pin`'s only test) |

## 4. Phases

Each phase deletes only. Each deletion takes its own tests; a test that still pins behaviour moves to the replacement's test namespace. A lane runs kondo and the focused namespaces of the files it touches.

### D0. The tool first (S, half a day)

- Add `scripts/callgraph.clj` (**NEW**, from `callgraph/callgraph.clj`) and a `:callgraph` alias (kondo 2026.10.26, paths `["scripts"]`). Its commands: `dead`, `why`, `callers`, `callees`, `ns-single`, `dot`, `edn`.
- Add a keep list for the dev-only API.
- Add `scripts/` to CI's kondo lint and to `comments-test`.
- Fix clojure-lsp's `defstate` exemption to an `:exclude-regex` on `state.domains/.*-initial`.
- Point the `deslop` and `architecture-review` skills at the script.
- Check: a unit test on a small fixture graph; `clj -M:callgraph dead` reproduces `callgraph/dead.tsv`.

### D1. Deletions no plan owns (one lane, S–M; ~400 src / ~300 test)

| Group | Vars (area file has file:line) |
|---|---|
| input | the router's log, switches, counts and `on-*` with `register-handler!` (if D-6 ★); `event-types`; `scale-value`, `unscale-value`, `normalized-to-midi`; `learning-target`; the shuffle-bag and tap-tempo accessors; `osc/enabled?`; `djlink_sim` `running?`/`set-reverse!`/`decks` are **kept** |
| output | the 28 unused IDN spec values (D-1); `point->output-values`; `default-graphic-tags`; `max-points-for-size`; stream's `DEFAULT_CHANNEL_ID`; `empty-frame-packet`; `validate-packet` and its 3 parsers, after moving their tests to idn-mock-receiver |
| state/subs | `end-learn`; `get-registered-domains` and the registry's unread `:fields`; `zones-z2` and `owned-paths` into their tests; the stale `reset-state!` exemption at `.clj-kondo/config.edn:207`; the 14 dead subs and the extractors they free (with 02 F5/F6, superseding tech-debt/11 P2's list) |
| animation/routing | `can-add-group-at-path?`; `effect?`; `badge-text`; `rotation/settings`; `run-stage`; `zone-reaction?` into its test; `normalize-target`; `zone-maps/pin` (with `pin-test` moved); `ms->beats`, `bpm->ms-per-beat`, `period->frequency` (03 F9); `apply-effects-one-by-one` |
| timeline/views | `flatten-visible-tracks`, `parent-track`, `quantize-items` (and fix the name in `plans/2026-12-04-param-automation/00-overview.md:84`); `recording?`; `replay/sources`; `takes/subtract` into its walk test; `driver-fields`; `gesture/cancel`; `cycle-rows`; `fold-text`; `parse-payload`/`encode-payload` |
| everywhere | `experiments/` (05 F2); the event branches § 6 confirms |

Order inside the lane: input, state/subs, then the rest. Each group is one commit.

### D2. Deletions an open plan owns: build them there

| Plan item | What | Note |
|---|---|---|
| tech-debt/07 P1 | Hello's registry cluster (~365 src) and `fragment-count`/`fragmentation-stats` | Ping and close stay under your 2026-12-07 decision unless D-3 changes it. P1's list still holds at `998732ea` |
| tech-debt/06 P3 | `create-engines` (~18 src) | the `create-engine`/`stop!` move goes with it (D-2) |
| tech-debt/03 P3 | the router's pattern map, `matches?` | merge with D1's router group; P3's line numbers are stale (`70b87435`) |
| tech-debt/08 § 1.5 | the input `initial-state` maps, the one-line setters (04 #3) | add `osc/enabled?` to its phase A, or let D1 take it |
| tech-debt/05 P3 | `modulation_diagnostics.clj` (140) | frees `any-param-requires-per-point?` (03 F13) |

### D3. After the test lanes (S)

- If D-4 ★: rewrite the 131 test call sites of `reset-state!`/`assoc-in-state!` to `swap-state!` and delete both. Do this after the consolidation review's Phase 3 test lanes, so they don't collide.
- ~~Move `save-state-debug!` into `dev/user.clj`~~: dropped. It is live (Help ▸ Save State Debug…, `menu.clj:443-448`); see F-4.
- Move the colour wrappers into `colors_test` and the effects pin, with Q1 of `00-overview.md`.

## 5. The call-graph tool (from `11-call-graph-tooling.md`)

- **No off-the-shelf tool does reachability from roots.** clj-kondo's analysis already holds the graph: each var use records the var it sits in (`:from-var`), and `:symbols true` adds quoted symbols.
- **Other tools tried:**
  - carve 0.3.5 `:aggressive` has no roots and finds 39 false positives.
  - clj-xref 0.1.1 answers who-calls, but has no reachability and misses `defstate`.
  - clojure-lsp's `diagnostics` finds 55, 23 of them `defstate` false positives.
  - morpheus needs graphviz.
  - clj-depend and tools.namespace work at namespace level only.
- **Recommended:** D0's script, about 165 lines. A run takes 13 s, and kondo reports no warnings on it. It also lists the 111 single-dependent namespaces (`callgraph/ns-single.tsv`): the start of a "fold this namespace into its one user" review.
- **Limits:**
  - A symbol built at run time is invisible (none exist in src today).
  - A new macro that defines names needs a kondo hook.
  - Dead `case` branches need a keyword pass (§ 6).

## 6. Events handlers accept but nothing sends (`10-dead-events.md`)

- **How it was checked.** Nothing in src or dev sends any of the 12 the prototype found. The reviewer read every `(keyword …)` call. The saved trigger actions go through one table (`events/handlers/triggers.clj:30-123`), and add-ons can't dispatch. A keyword pass found **13 more**, so 25 in all.
- **One class A, the only unfinished feature in this review:** `:input/gamepad-enable`/`-disable`. The poller reads the flag and tests use it. Only a Settings control is missing, and UX IN-16 asks for one (D-8).
- **Superseded (14):**
  - `:grid/select-cell` and `:grid/cell-clicked` → `:grid/trigger-cell`
  - `:input/osc-enable`/`-disable` → OSC server start/stop
  - `:projectors/toggle-device-expand` → the device cards; nothing reads `:expanded-devices`
  - `:timeline/pause` → `:timeline/toggle-play`
  - `:timeline/set-track-muted` → `:timeline/apply-op {:op :set-track-muted}`; the M button exists
  - `:timing/set-phase-offset-target` → `:timing/align-to-link-beat`
  - `:projectors/toggle-enabled` and `:projectors/set-service-enabled` → `:projectors/set-enabled`
  - `:history/undo`/`redo` → `:edit/undo`/`redo`
  - `:shows/set-timecode` → `:shows/set-sync`
  - `:trigger/tap-tempo` → the trigger action that sends `:timing/tap-tempo`
- **Dead (8):** `:grid/open-cell-editor`, `:timing/link-enabled`, `:history/clear`, `:history/record-snapshot`, `:shows/set-info`, `:shows/set-bpm`, `:shows/set-tc-start`, `:trigger/fire`.
- **Test seam (1), kept:** `:projectors/add-manual` (8 test files).
- **Where they go:**
  - Rows 2, 6, 9, 15, 16, 19 and 20 of `10-dead-events.md` join D1.
  - The rest go with tech-debt/10 P0, which already plans 10 of the 12 but deletes the gamepad pair (D-8).
  - Five rows remove entries from the show lock's blocked list (D-9).
  - `:timeline/pause` and `:timeline/set-track-muted` wait for the performance-recording branches. Porting tests off `:timeline/pause` runs `transport_walk_test` and `recording_walk_test`.
- **NEW test:** a test beside `routing_contract_test` that fails when a handled event type is never sent, with an allow-list of test seams (~30 lines). Size: ~140 src / ~210 test.

## 7. Tests

- Each D1 commit: kondo on `src test`, and the namespaces of the deleted vars' tests and of their replacements. Examples:
  - `laser-show.input.router-test`, `laser-show.input.learn-test`
  - `laser-show.idn.stream-test` and the IDN tests moved to idn-mock-receiver; `laser-show.idn.reference-test` must stay green and unedited
  - `laser-show.subs-test` (keep its `zone-groups-tab-list` block, `:1755`)
  - `laser-show.routing.targets-test` (gains `pin-test`)
  - `laser-show.timeline.layout-test`
- UI: the headless namespaces that touch drag payloads, the zone pattern editor and the timeline Escape cancel (`timeline-escape-cancels-drag`).
- D0: a unit test of the script on a fixture graph.
- After D1: `clj -M:callgraph dead` lists only the keep list, the D2 items and the E rows.

## 8. Out of scope / alternatives considered

- **Finishing anything.** No row is unfinished. The two that came close are owner calls (D-3, D-5), not plan work.
- **Deleting the dev-only API, `djlink_sim` or the JFR layer.** They are dev tools; the JFR call is `00-overview.md` Q2.
- **Running `invariant-violations` on open.** That is a UX change (`open-never-turns-timecode-off-test` pins today's behaviour).
- **carve as the CI gate.** It has no roots, so the gate would need a second keep list.

## 9. Questions for the owner

- **D-1. The 28 IDN spec values nothing uses.** These are DMX, audio, effects, intensity and wavelength tags, five service types and `LINK_TIMEOUT_MS`. No plan sends any of them. (a) ★ Delete them; the spec PDFs in `docs/` keep the tables (−28); (b) keep the tables complete in code. The 5 Hello command words a test pins stay either way.
- **D-2. `streaming-engine/create-engine` and `stop!`.** They are a test-only way to build an IDN engine; the app builds engines through the output runtime. (a) ★ Move them to a new `test_support/engines.clj` with tech-debt/06 P3 (−55 src, 57 test call sites renamed); (b) keep them in src, as tech-debt/06 B2 says.
- **D-3. Hello's ping and close.** On 2026-12-07 you chose to keep them. The UX review's planned **Test** button (`plans/2026-12-03-ux-review/01-first-run.md:81`) would start from `ping-device`, which today waits a fixed 5 s. (a) Keep them, as decided, and delete the rest of the registry with tech-debt/07 P1; (b) ★ delete them with P1 too, and write a fresh ping in `idn.discovery` when the Test button is built, since the old one would need rewriting anyway (about −60 more).
- **D-4. The test writers `reset-state!` and `assoc-in-state!`.** Each is one line over `swap-state!`. (a) ★ Rewrite the 131 test call sites and delete both, after the test lanes (−22 src); (b) keep them; they cost nothing.
- **D-5. Oklab Lerp,** the effect on the unmerged Jules branch that was never ported. (a) ★ Delete the branch; (b) port the effect (~40 lines on today's API).
- **D-6. The input router's log, switches and counts.** This is the same as `00-overview.md` Q5: (a) ★ delete; (b) keep.
- **D-7. The call-graph script.** (a) ★ Commit it as D0, lint and comment-check `scripts/`, and point the skills at it; (b) keep it as a plan attachment only.
- **D-8. The gamepad on/off switch,** the one unfinished feature. The app can turn gamepad input off, but there is no control for it. (a) ★ Finish it: a Gamepad section in Settings like `keyboard_settings.clj:46`, with a TestFX test (S). The "is one connected" status IN-16 also asks for is a separate M; (b) delete the two events, as tech-debt/10 P0 plans.
- **D-9. The show lock's blocked list.** Five of the unsent events are on it. Removing them changes nothing on stage, since nothing sends them, but the show lock is safety code. (a) ★ Remove them in the same commit as tech-debt/10 P0, before its P1 golden is recorded, with a `Safety-reviewed:` trailer; (b) leave the list as it is.

Reply all ★, or name the ids you'd change.

## 10. After the feature hunts: what to finish, and what D1 must not delete

### Hold list (D1 deletes none of these)

| Keep | Why | Source |
|---|---|---|
| `save-state-debug!`, `:help/save-state-debug` | Help ▸ Save State Debug… calls it through `resolve`, in every build | 13-files, -events-subs, -registries, -plans |
| `recent-file/read-file`, `remember`, `max-projects`, the list shape | Open Recent (F-1) builds on them | 13-files |
| `serialization/load-strict`, `entry-bytes`, `read-edn-member`, `save-to-zip!`, `:fx/show-file-chooser` | the strict Open; the ILDA import branch builds on them. Only the lenient branch of `load-from-zip` and the unused `deserialize` options go | 13-files |
| `persistent/default-show-files`, `machine-config-keys` | the dev tool that writes the default show (dev keep list) | 13-files |
| `[:config :midi]`, `[:config :osc]`, `[:config :window]` | saved slots for F-2 | 13-events-subs |
| `[:debug …]` keys | live: written by `menu.clj:421,431`, read by `title_bar.clj:170-171` | 13-events-subs |
| saved keys `[:config :idn]`, `[:config :grid]`, `:preview :show-labels?` | not in D1: a saved key (tier 2) goes with its reader and its `open-sweep-test` row, with no `retired-keys` entry or migration (AGENTS.md § No Users Yet; legacy-removal P1 deletes `state/migration.clj`). Still to delete, in § 12's Left | 13-events-subs |
| trigger action branches `events/handlers/triggers.clj:107-118`, `:shows/toggle-run` (`shows.clj:617`) and their tests | F-3 | 13-plans |
| `:input/gamepad-enable`/`-disable`, the gamepad flag | in use since `consolidation/gamepad-switch` | 13-plans |
| the broadcast-address setting | the scan reads it (only `:expanded-devices` goes) | 13-plans |
| `:max-points-per-frame` driver keys and docs, `:transport` | F-5; add-ons send `:transport` | 13-registries |
| JFR `start-recording!`, `dump-recording!` | F-6 | 13-registries |
| `resources/effect-presets/`, `effect_presets_test.clj` | `00-overview.md` Q4 decides; 13-registries says the tap reaction templates replaced it | 13-registries |

### Questions for the owner (the half-built features)

- **F-1. Open Recent.** The app keeps a list of your last 10 shows (`recent_file.clj:23`) but only reopens the newest at launch (`app.clj:168`). You said "not now" on 2026-12-04 (default-project Q5). The UX review asks for it again (FR-5, ER-6). (a) ★ Build File ▸ Open Recent ▸, ten items through Open's normal path (the unsaved-changes prompt, the same notice if a file won't open), a missing file greyed out, and a TestFX test marked `^:os-specific` (M); (b) still not now.
- **F-2. Controller setup saved.** Each show saves `[:config :midi]` and `[:config :osc]` (`domains.clj:306-309`), but nothing reads or writes them. The live settings in `[:backend :input …]` aren't saved, so after each launch you reconnect the MIDI device, retype the channel filter, restart OSC and turn the keyboard off again. The window size is read (`root.clj:234`) but never written. UX IN-4 (High) and improvement-review decision 19 ask for this. (a) ★ Use the show's existing slots: apply them at launch, New and Open, and fix the saved OSC port default (8000, where the live one is 9000) (M, tier 2 for saved files); (b) a machine file next to `rig.edn`; (c) defer, keeping the slots.
  *Superseded by machine-settings (alpha wave 1, `f770308f`): `[:config :midi]` and `[:config :osc]` are `settings.edn`'s now, not the show's (`events/handlers/input.clj:5`).*
- **F-3. Shows, Stop and BLACKOUT on a controller.** The trigger table runs six saved actions (stop all, tap tempo, start and stop the timeline, toggle a show, pick a vibe), but no screen lets you learn the show, Stop or BLACKOUT ones. UX IN-13 asks for them, and controls-map ★7 covers only tap tempo and the vibe pick. (a) ★ "Learn Control…" on the Shows row menu and on the toolbar's Stop and BLACKOUT, with readable names and headless UI tests (S–M); (b) the Shows row only (S); (c) delete the four actions and `:shows/toggle-run`.
- **F-4. Help ▸ Save State Debug….** In a packaged app it writes to a relative `debug-output/` folder and says nothing (UX ER-15), and no test covers it. (a) ★ Write under `~/LaserShowProjects` and show a notice with the path or the error, plus a test (S); (b) show it in dev mode only; (c) delete the item and the fn.
- **F-5. A driver's points-per-frame limit.** Add-ons declare `:max-points-per-frame`, but nothing reads it, so a laser that takes at most N points gets every point and truncates or fails on its own. Improvement-review item 1.3 planned to cut each frame to N points, ending dark. (a) ★ Build item 1.3. It is in the safety stage, so it needs your yes and a `Safety-reviewed:` trailer (M); (b) drop the key from the docs and both built-in drivers.
- **F-6. JFR.** `00-overview.md` Q2 (a) keeps saving a recording the moment a spike happens, which needs `start-recording!` and `dump-recording!`, the fns 05 F1 option A deletes. (a) ★ Keep those two with the spike capture and delete the rest; (b) keep only the frame event.

Reply all ★, or name the ids you'd change.

## 10b. The owner's answers, 2026-12-08 (round 2)

- **F-1 … F-6: all ★.**
- **D2: go.** Delete what the open tech-debt plans own, but build only their deletions. Their other refactors stay with them.
- **One reversal of D-1:** the IDN spec constants stay, used or not. The owner wants them documented and available for the rest of the spec later. So wave 3:
  - restores the 28 that `ccb66525` deleted;
  - keeps every spec constant tech-debt/07 P1 would delete;
  - tells both lint (clojure-lsp's unused-public-var) and the call-graph script to leave public IDN constants alone.
- **Wave 3 lanes:** `brief-wave3.md`.

## 11. As built (consolidation/integration, 2026-12-08)

- **Wave 1:**
  - `consolidation/kondo-defstate` (`c574d792`): the defstate hook returns `:defined-by`. clojure-lsp now reports 42 unused public vars, where it reported 65, with no `*-initial`.
  - `consolidation/gamepad-switch` (`17b0b467`): the Settings Gamepad card (D-8).
  - `consolidation/callgraph` (`20996c4b`): `scripts/callgraph.clj`, its fixture test and its CI step (D0).
- **Wave 2 (D1):** `consolidation/del-output` (`3207d1b9`), `del-input` (`3730f869`), `del-pure-views` (`0cef50a6`), `del-state-events` (`07d92687`). Each lane's as-built is `as-built-<lane>.md`.
- **Integration fixes:**
  - `3ab1d334`, `dbbad0d7`, `079c261d`: the reviews (`review-integration-*.md`). Stale kondo exemptions; the idn unused-var exclusion dropped; `cell-coords?` retested; `osc/enable`, `disable` and `clear-history` lost their last callers; the never-sent allow-list drops the gamepad pair.
  - The recording walk's `:pause` op sends `:timeline/toggle-play` only while the show is active. That is exactly the old `:timeline/pause` coverage: the 200-seed counts match master's.
- **Gate:**
  - CI green on `dbbad0d7` (run 48148584082).
  - 200-seed sweeps green: UNDO, RECORD, TRANSPORT, TRIGGER, VIBE, TAKES, ZONES (zone-maps, scale), EFFECT.
  - No contact sheet: `oscillate` was checked bit-identical over 200,012 phases per wave (`as-built-del-pure-views.md`), and no other frame code changed.
- **Left for later:**
  - **Found by the walk, not fixed:** with Punch on, starting a stopped show with `:timeline/toggle-play` (Space) during a recording lets a pass end about 0.002 beat past the punch-out (invariant 15). It showed at RECORD seed 127 when the walk's `:pause` op could start a show. The src path is unchanged from master; master's walk never took it. Repro: in `recording_walk_test.clj`, make `:pause` always send `:timeline/toggle-play`, then `RECORD_FUZZ_SEEDS=200`.
  - `[:triggers :definitions]`, `subs/trigger-definitions` and `bindings/definition-action`: nothing in src writes the key, but two UI tests use it for a momentary binding (`keyboard_trigger_test.clj:266`, `settings_test.clj:101`). Deleting it means moving those tests to the trigger map.
  - The 12 inline `(:target (learn-attempt/binding-attempt …))` reads in tests (review-integration-quality #4): kept, since one helper would save about 3 lines.
  - D2 (tech-debt/07 P1, 06 P3, 08 § 1.5, 05 P3) and D3's colour wrappers (overview Q1) are unchanged. F-1 … F-6 are open.

## 12. As built, wave 3 (consolidation2/integration, 2026-12-09)

- **Lanes** (as-built notes `as-built-w3-<lane>.md`):
  - `idn`: the 28 IDN spec constants are restored, and clojure-lsp and the call graph skip public IDN constants (`:keep-regex`). tech-debt/07 P1's deletions are built: Hello's registry, the per-DAC counters, ping and the sends; the fragment counters and cap; the integration suite.
  - `backend-safety`: F-5, the frame cut (`frame-rules/cut-frame`, `driver/frame-limit`, `api/cut-frame`, C-12), and D-2.
  - `input-state`: tech-debt/08 § 1.5's deletions, and F-2, the controller setup and the window size saved with the show.
  - `file-menu`: F-1 Open Recent and F-4 Save State Debug.
  - `learn-controls`: F-3, learning a show and Stop.
  - `misc`: tech-debt/05 P3; the colour helpers moved into tests; trigger definitions gone; F-6, the JFR trim.
- **Integration fixes:**
  - The show lock refuses `:file/open-recent` (`757b289f`, tightening, `Safety-reviewed:`).
  - Hello's global sequence counter is gone.
  - Open applies the opened show's setup (`:input/sync :opened?`), but never turns MIDI off, disconnects an input or stops the server. At start-up the saved switch applies.
  - The trigger walk's world saves its setup. The zone-show round trip leaves out the setup a pre-F-2 show takes from the one in use.
  - A merge with master after the test-pyramid land.
- **Gate:**
  - 200-seed sweeps green: OUTPUT_WALK, TRIGGER, UNDO, RECORD, TRANSPORT, VIBE, EFFECT.
  - CI on the branch, run 48204954953 (see the land's message).
- **Left:**
  - ~~The Punch overrun (§ 11)~~: fixed (`16c11ab2`). A Stop past the loop's end closes the pass at the loop's end.
  - F-3's toolbar BLACKOUT learn, which waits for dark-means-dark's BLACKOUT button.
  - The copied learn menu items on the pads and cells, with labels that disagree (review-w3-ui S-3; consolidation 01 F3).
  - tech-debt/07 P1's refactors, P2 and P3.
  - The keyboard and gamepad switches aren't saved yet (IN-4's rest).
  - Whether a show's learn offers "while held".
  - The saved keys `[:config :idn]`, `[:config :grid]` and `:preview :show-labels?` (§ 10's hold list): each goes with its reader and its `open-sweep-test` row, no migration.
