# Lint and comment gates, and the small fixes no other plan owns

**Status:** Done (2026-12-12, `tech-debt/13-lint`): phases 2, 4 and 5 built (§ As built); phase 1 superseded, phase 3 done elsewhere. Deleted in the branch's last commit   **Last verified against:** `d8ee4e02`
**Depends on:** none left (frame-copying/2 `6cc63379`, performance-recording/Q1 and T1 `31ba1f0d` have landed)   **Supersedes:** none   **Related findings:** audit G2, E12, V13, I4, B8, G6, A8, A9; 06 #11 and Q6 (review item 3.9); 02 #16 and Q6, the `common/` part (item 3.10); 06 #15, #17; 03 QW8; consolidation 09 F4

## Start here
- **Refresh at `d8ee4e02`** (status report `status-d.md` at `e842569c`, re-checked). Phase 1 is superseded by the comment cleanup (`7ac93ff7`): `laser-show.comments-test` bans every `;` comment but a spec citation, so decisions 13.1 and 13.2 are moot. Phase 3 is done (`3e04bcbf`, `a10883f1`), and 13.5 with it. What is left is § 1.5: phase 2 with phase 5 folded in (its blockers landed), phase 4's leftovers, and consolidation 09 F4's two items. Sections below § 1.5 are the plan as written at `70b87435`; where they disagree, § 1.5 holds.
- **Tier 1**, by § "How much plan": no phase touches a tier-2 path (saved files, wire formats, outside APIs, the engine lifecycle, the safety stage). The owner answered all ★ on 2026-12-12.
- **Safety stage:** not touched. `animation/fit_guard.clj` is upstream of it and only gets a return hint. No outside oracle is touched.

## 1.5 What is left, at `d8ee4e02` (*Ran* `clj -M:kondo --lint src test scripts`, `--lint dev`)
- **kondo infos: 10**, all `:redundant-primitive-coercion` (0 `:redundant-nested-call`):

| Site | Fix |
|---|---|
| `animation/effects/points.clj:43`, `:78`; `animation/fit_guard.clj:225` | `budget` (`fit_guard.clj:63-68`) gets a `^long` return; drop the three `(long …)` |
| `events/handlers/timeline.clj:425` (`(double model/min-clip-length)`) | drop the `double`, or hint |
| `routing/rig.clj:133` (`known-ref?`) | drop the `boolean` |
| `test/…/events/timeline_handlers_test.clj:1134`, `test/…/timeline/replay_test.clj:466`, `test/…/test_support/source_comments.clj:330` | drop the `double` |
| `test/…/state/document_paths_test.clj:91`, `test/…/state/history_walk_test.clj:259` | drop the `boolean` around `persisted-changed?` |

  `targets.clj`'s and `model.clj`'s are gone (`d17e1ed8`), as are `rig_strip.clj`'s nested `+` and `library.clj`'s `boolean`. No namespace exemption is needed now.
- **`.clj-kondo/config.edn:1-16`** raises none of the nine info linters.
- **`dev/`:** `clj -M:kondo --lint dev` gives 8 errors, 2 warnings, 3 infos: all in `dev/cljfx/dev/help.clj` but `dev/laser_show/dev_renderer.clj:36` (`dev/wrap-type->lifecycle`). CI lints `src test scripts` (`build-and-test.yml:77-78`), and its comment at `:74-76` says dev/ isn't linted. `deps.edn:264` says "Use: clj -M:kondo --lint src test dev", which only fails today. AGENTS.md:86 has the lint command.
- **Phase 4's leftovers:**
  - narration "have moved to chain.clj" at `events/handlers/cue_chain.clj:17`, `events/handlers/effects.clj:11`, `:132`; the dead `:chain/add-item` at `cue_chain.clj:172`;
  - `vibes/faders.clj:170-173` restates `library/cue-slots` through its own `concat` (`library/slot-cells`, `library.clj:197-204`); the two pins are absent. `vibes/reactions.clj:268-270` stays: `library` requires `reactions`;
  - `app.clj`'s six catches that drop the throwable: `:168` (`ex-message`), `:259`, `:266`, `:270`, `:274`, `:281` (`.getMessage`). `handle-list-event`'s docstring is gone (private, `list.clj:324`).
- **Consolidation 09 F4:** inline `u/keepv-indexed` (`common/util.clj:40`, one caller `views/components/show_table.clj:100`); make `max-park-nanos` private (`common/timing.clj:18`, used only in that file).

## 1. Current behaviour (file:line)

### 1.1 Comments (*Ran*: a scratch line scan using § 7's rules)
- (At `70b87435`; since superseded by the comment cleanup, which deleted this CI step.) AGENTS.md:70 bans section-header and history comments in new code. Only excuse comments are gated: `.github/workflows/build-and-test.yml:76-92` greps `src/` and prints an `::error` for each hit, even when kondo failed.
- Two per-file ratchets fail a file that is over or under its count: colour literals (`colour_literals_test.clj:212-214` against `test-resources/colour-literal-baseline.edn`, with its report at `:183-206`) and reflection (`test/laser_show/reflection_check.clj:28`, `:77-86`). Nothing counts headers.

| Header lines | rules | titles in rules | `;;;` titles | bare titles | lines | files (of) |
|---|---|---|---|---|---|---|
| `src/` | 58 | 12 | 5 | 791 | 866 | 183 (280) |
| `test/` | 28 | 0 | 8 | 554 | 590 | 122 (276) |
| `dev/` | 0 | 0 | 0 | 10 | 10 | 2 (6) |

- By area, in `src/`: views 269 lines (63 files), events 139 (31, of which `events/core.clj` has 15), animation 84, routing 51, input 49, state 45, idn 40, `subs.clj` 32, timeline 32, output 29, and the rest 96. A sample of 50 bare titles in `src/` and 35 in `test/` turned up no false positive.
- Since the rule landed (`63d2109a`, 2026-12-01), 20 commits have written or rewritten 49 header lines: 1 in `src/`, 4 in `dev/laser_show/output_watch.clj` and 44 in `test/` (git blame; headers whose only change was a pinned plan link are left out). So the rule has held in `src/` and nowhere else.
- **History narration** (*Read*): of the 68 `src/` lines that say "no longer", "is now" or "are now", about 6 narrate history. Narrower markers ("have moved", "moved from", "FLATTENED", "removed as dead code", "is now in"), plus those 6, give 18 sites. 13 are in six files no plan owns (phase 4), and 5 are in other plans' files (§ 10).
- Commented-out code appears only at `services/frame_service.clj:104-105` and `common/util.clj:130`.

### 1.2 kondo 2026.10.26 (`deps.edn:240-242`) (*Ran*)
- `.clj-kondo/config.edn:1-17` leaves kondo's nine info-level linters at `:info`: `:redundant-primitive-coercion`, `:redundant-nested-call`, `:redundant-str-call`, `:redundant-format`, `:is-message-not-string`, `:redundant-ignore`, `:aliased-referred-var`, `:unresolved-excluded-var` and `:unused-excluded-var`. `--fail-level` accepts only warning or error (kondo's own `clj_kondo/main.clj:145`), so an info never fails CI. Running on `src test` gives 9 infos (G6), all from the first two linters:

| Site | What it wraps |
|---|---|
| `animation/effects/points.clj:56`, `:97`; `animation/fit_guard.clj:236` | `(long (fit-guard/budget …))`. `budget` (`fit_guard.clj:55-60`) returns `(long …)` without a `^long` hint, so kondo infers long while the compiler sees Object. Dropping the coercion alone would box `b`, and `(<= n b)` (`:246`) would then be boxed math in a `:warn-on-boxed` file (`:20`), which fails the reflection check (`reflection_check.clj:74-75`) (*Read*) |
| `routing/rig.clj:143` (`known-ref?`), `routing/targets.clj:262` (`track-names`), `timeline/model.clj:90` (`track-group?`) | `(boolean (or …))` around expressions that are all booleans |
| `vibes/library.clj:539`; `test/laser_show/state/history_walk_test.clj:316` | `targets/zone-ref?`, which is `some?` (`targets.clj:73-76`); `history/persisted-changed?`, which is `boolean` (`state/history.clj:210-217`) |
| `views/components/rig_strip.clj:512` | `(+ 72 6 (+ thumbnail-size 2) …)`, where `thumbnail-size` is 44 (`:39-41`) |

- **`dev/` isn't linted** (`build-and-test.yml:70-74`). `clj -M:kondo --lint dev` gives 8 errors, 2 warnings and 3 infos. All but one are in `dev/cljfx/dev/help.clj`, an `in-ns` copy of cljfx.dev's help (`:1-9`). The exception is `dev/laser_show/dev_renderer.clj:48`: `dev/wrap-type->lifecycle` is unresolved because help.clj gives kondo a cljfx.dev that holds only help.clj's vars. A kondo cache that has read help.clj once keeps reporting this even after help.clj is excluded.
- **A kondo quirk:** when `src/` is linted in the same run, `dev/user.clj:417` (a `require` of `input.djlink-sim` inside a `comment` block) trips ui-code's device ban (`config.edn:79`). The namespace `user` picks up the ns-group config of a file kondo read earlier. Repro: `clj -M:kondo --lint src/laser_show/css/theme.clj dev/user.clj`. Adding a `user` entry to `:config-in-ns` doesn't override it.
- `--lint dev` in a run of its own, with help.clj excluded and cljfx.dev's vars excluded for `laser-show.dev-renderer`, gives 0 errors and 0 warnings, and still 0/0 with the nine linters at `:warning`. A namespace-level `:level :off` removes a finding when the linter is `:warning` globally. A namespace-level `:info` does not: the finding stays a warning.

### 1.3 `common/` (*Read*; callers found by grepping `src/ test/ dev/ .agents/`)
- `util.clj:104-114`: `remove-keys` and `remove-vals` call `filter-keys`/`filter-vals` (signature `[m f]`) with `(complement f)` in the `m` position. Any call becomes `(transient <fn>)` and throws a ClassCastException. Nothing calls them (02 #16).
- `util.clj:126-130`: `->map`'s string comes after the arg vector, so it is a body form, not a docstring. kondo's `:misplaced-docstring` fires on `defn` but not on `defmacro` (*Ran*). The `#_(zipmap …)` form is dead. `->map` has 7 call sites (e.g. `animation/modulation.clj:118`).
- 12 more `util.clj` fns are called only by each other. In `timing.clj`, 16 vars are called by nothing in `src/` or `dev/`, and 15 of `timing_test.clj`'s 20 tests test only those vars.
- Stale text around them: `:52` says a `Thread/yield` spin takes "10-20% of one CPU core". `:96` compares `park-until` with `precise-sleep-until`. `config.edn:106-107` exempts the namespace from the sleep ban solely for `precise-sleep-until`'s `Thread/sleep` (`:65`). `timing_test.clj:31-39` blames a Windows pacing issue on that fn.
- Two of the three red `^:timing` tests in the review's § 10 are in this set: `precise-timing-loop-test` (`:170`) and `sleep-comparison-test` (`:201`, which asserts nothing, 06 #17).

### 1.4 The audit's leads
| Lead | Verdict | Goes to |
|---|---|---|
| G2 | Confirmed (*Ran*): 58 rule lines in `src/`. The list missed the 12 in `timeline/model.clj` | phase 1 deletes `src/laser_show/dev/reload.clj`'s (`:18-20`, `:85`); the rest go per § 10 |
| E12, V13 | Confirmed, and larger by § 7's rules: events/ has 139 lines; views, css and `subs.clj` together have 318 | the ratchet; tech-debt/04, 11 and 12 as they split those files |
| I4 | Not narration (*Read*). `state/domains.clj:90` and `:608` document a field's shape, writer and lifetime, which is planning rule 4's content. `:129` is only 93 characters | nothing here; for their bare plan names see § 9 |
| B8 | Confirmed (*Read*): `services/frame_service.clj:103-105`, inside `get-active-global-effects` (`:87`), plus a what-comment at `:96` | review item 1.5, which rewrites that fn |
| G6 | Confirmed (*Ran*), see § 1.2 | phases 2 and 5 |
| A8 | False (*Read*). The work list in `timeline/layout.clj:68-90` is a right-nested `concat`, and `concat` hands back its tail once its head is empty. `LazySeq` unwraps each wrapper once, in a loop, so the walk is O(n) with no stack growth. `:71` destructures the triple | dropped; performance-recording/T2a rewrites `rows` (its P-8) |
| A9 | Confirmed for `vibes/faders.clj:168`, which restates `library/cue-slots` (`vibes/library.clj:228-231`) through its own concat instead of `slot-cells` (`:247-254`). `vibes/reactions.clj:297` can't reuse them, because `library.clj:28` requires `reactions`. False for `routing/rig.clj:531`: the nested `get` is the cheap form of `resolve-ref-for` on compose's per-laser path (`routing/compose.clj:82`, `:242`), where `get-in` would build a key vector on every call (*unverified*) | phase 4 |

## 2. Root cause
- The comment rule is prose only. Agents copy the headers they see in the files they read, and test files are where the rule has held least (§ 1.1).
- kondo infos never fail CI, so they pile up. Three of them come from kondo and the compiler disagreeing about `budget`'s return type.
- `dev/` was left out because of one upstream file, and linting it in the same run trips the `user` quirk.
- Some `common/` helpers outlived their callers. The broken pair survived because nothing calls it and nothing tests it.

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| Colour gate: `report`, `baseline`, the deftests (`colour_literals_test.clj:183-276`) | The header gate takes its shape: counts per file, fail when over or under, "Lower the baseline" lines, a what-counts table test and a report test |
| `colour-literal-baseline.edn:1-6` | The new baseline copies its header comment and map shape |
| TODO check (`build-and-test.yml:76-92`) | Its message style (name the fix, then `file:line` per hit) and its own step with `if: ${{ !cancelled() }}`, which the `dev/` lint copies |
| `.clj-kondo/config.edn` `:linters`, `:config-in-ns` | The nine levels, the namespace exemptions, and excluding help.clj |
| `library/slot-cells`, `cue-slots` (`library.clj:228-254`) | Faders take their cue cells from these; the pins loop over `cue-slots` |
| `contact-sheet/cue-sheet!` (`test/laser_show/test_support/contact_sheet.clj:379`), `laser-show.test-support.rig-shows/open-show` (`test/laser_show/test_support/rig_shows.clj`) | The before and after sheets |
| The reflection check | Pins the `budget` hint and the dropped coercions |

NEW: `test/laser_show/section_headers_test.clj` and its baseline. No test reads comments today: the colour gate reads forms, which drop comments, and the docs test reads only instruction files and plan links. NEW: `test/laser_show/common/util_test.clj`, because `util.clj` has no tests.

## 4. Changes per namespace
**Phase 1 · `tech-debt/13-headers`**
- `laser-show.section-headers-test` (NEW) with these fns:
  - `header-lines [lines]` returns the 1-based numbers of the lines that count (§ 7).
  - `found []` returns `{:file :line :text}` for every `.clj` or `.cljc` file under `src/`, `test/` and `dev/`, with `/` paths. `dev/cljfx/dev/help.clj` is left out because it is upstream code.
  - `report [found base]` returns the lines to print, in the colour gate's form.
  - Three deftests (§ 8).
- `test-resources/section-header-baseline.edn` (NEW): today's counts, written once from `found` and sorted by path.
- `src/laser_show/dev/reload.clj`: delete `:18-20` and `:85` (comment lines only).
- AGENTS.md:70: add a clause saying `laser-show.section-headers-test` counts headers per file.

**Phase 2 · `tech-debt/13-kondo`**
- `.clj-kondo/config.edn`:
  - The nine linters go to `:warning`.
  - Add a top-level `:exclude-files "dev/cljfx/dev/help\\.clj$"` with its reason.
  - Add `laser-show.dev-renderer {:linters {:unresolved-var {:exclude [cljfx.dev]}}}`: its vars come from the cljfx/dev jar, which kondo doesn't read.
  - Give `laser-show.animation.effects.points` and `laser-show.timeline.model` `:redundant-primitive-coercion {:level :off}`, each with a comment naming the branch whose merge ends it.
- `animation/fit_guard.clj:59`: `budget` returns `^long`, and the `(long …)` at `:236` goes.
- Drop the `boolean` at `routing/rig.clj:143`, `routing/targets.clj:262`, `vibes/library.clj:539` and `history_walk_test.clj:316`. Flatten the nested `+` at `rig_strip.clj:512`.
- `build-and-test.yml:70-74`: keep the `src test` step. Add a "Lint dev/" step after it that runs `clojure -M:kondo --lint dev --parallel --fail-level warning` with `if: ${{ !cancelled() }}`, and rewrite the comment to say why it is a run of its own. Put the same two commands in AGENTS.md:79 and `deps.edn:239`.

**Phase 3 · `tech-debt/13-common`**
- `common/util.clj`: delete the 14 vars in § 7. Move `->map`'s string before its arg vector and delete its `#_` form.
- `common/timing.clj`: delete the 16 vars in § 7 and the headers above them (`:32`, `:118`). Rewrite the ns docstring and `park-until`'s (`:93-98`) to describe what remains.
- `test/laser_show/common/timing_test.clj`: delete the 15 tests of deleted vars, the comment at `:31-39`, and the headers of the sections that end up empty. Their baseline entries go down too.
- `.clj-kondo/config.edn:106-107`: delete the `laser-show.common.timing` exemption. AGENTS.md:62: the `Thread/sleep` clause stops naming `common.timing` as the exception and points to `park-until`.
- `laser-show.common.util-test` (NEW): the `->map` pin.

**Phase 4 · `tech-debt/13-small`**
- Narration and two dead event names, in comments and docstrings only:
  - `events/handlers/cue_chain.clj:17`, `:60`, `:62`, `:180`, `:186`, and `:287` (`:chain/add-item` doesn't exist; `chain/core.clj:27` has `:chain/set-items`).
  - `events/handlers/effects.clj:11`, `:183`.
  - `events/handlers/chain/helpers.clj:15-17`, `:54`.
  - `events/handlers/list.clj:226`.
  - `events/handlers/ui.clj:48`, `:100`, and `:207-208` (Z4's `:preview/set-cell-target` rename never happened).
  - `animation/modulator_registry.clj:161`.
- Each rewritten line says what is, not how it got there. A note about old data stays (the `:zone-group-id` note at `ui.clj:206`). Two of these lines are headers (`list.clj:226`, `modulator_registry.clj:161`), so their files' baseline entries go down.
- `vibes/faders.clj:168` takes its cue cells from `(mapcat #(library/slot-cells vibe %) library/cue-slots)`. `vibes/reactions.clj:297` stays as it is, and a new test pins it to every cue slot.

**Phase 5 · `tech-debt/13-last-infos`** (Blocked)
- Once frame-copying/2 merges: drop the `(long …)` at `points.clj:56` and `:97`, which are no-ops once `budget` is `^long`, and delete points' exemption.
- Once performance-recording/Q1 and T1 merge (its `build` branch, open on `timeline/model.clj`): drop the `boolean` at `model.clj:90` and delete model's exemption.

## 5. State placement
None. No app state, UI state or runtime atom changes.

## 6. Events and effects
None. No event, effect key or dispatcher changes; phase 4 touches only docstrings in the handlers.

## 7. Data examples and invariants
**What counts** (`what-counts-as-a-section-header-test`; `↵` marks a line end):

| Source | Counted | Why |
|---|---|---|
| `;; =========` | line 1 | a rule: three or more of one of `= - # * ~ _` and nothing else |
| `  ;; ------` inside a form | line 1 | a rule counts at any indent |
| `;; --- Timing ---`; `   ;; === Hover state ===` | line 1 | a title in rules, at any indent |
| `;;; HSV Color Conversion` | line 1 | a `;;;` title at column 0 |
| `(def a 1)↵↵;; Link Effects↵↵(def b 2)` | line 3 | a bare title: a column-0 comment line with a blank line, or the file's edge, on each side |
| `;; ====↵;; Rows↵;; ====` | lines 1, 3 | the rules count; the title between them isn't alone |
| `↵;; Tests stub these.↵(defn f [])` | none | attached to the form below it, so a why comment |
| `↵;; One↵;; two↵↵` | none | a block of two lines |
| `[1↵ ;; Not counted↵ 2]` | none | indented and not a rule |
| `(str ";; ====")`; `;; a -> b, -1, x -- y` | none | not at the start of a line; fewer than three marks |
| lines of a `(comment …)` block | by the same rules | they are usually indented, so rarely bare titles |
| a docstring line that starts with `;; ===` | that line | a known false positive; none found in the repo |

Invariants:
- A file's count never goes up.
- A file without an entry has none, so every NEW file starts at 0.
- Counts are of lines, not of headers.
- Files are read as text and never loaded; `\n` and `\r\n` line ends are treated alike.
- A deleted header lowers its file's entry in the same commit, and an entry that reaches 0 is deleted.

**The baseline and the report:**
```clojure
;; Section-header comment lines per file under src/, test/ and dev/ (…)
{"dev/laser_show/output_watch.clj" 4
 "src/laser_show/subs.clj" 32
 "test/laser_show/animation/keyframes_test.clj" 18 …}
```
```
src/laser_show/x.clj has 3 section-header lines, its baseline 2: delete the new one (AGENTS.md § Conventions, Comments); a plan or finding id it cites goes in the docstring below it. Don't raise the baseline.
  :41 ;; Reload Functions
Lower the baseline: src/laser_show/y.clj now has 1 (test-resources/section-header-baseline.edn)
Lower the baseline: src/laser_show/z.clj now has none: delete its entry (test-resources/section-header-baseline.edn)
```

**kondo, before → after:**
| | today | phase 2 | phase 5 |
|---|---|---|---|
| `:redundant-primitive-coercion` | info, 8 | warning; 0 shown, 3 off in 2 exempt namespaces | warning, 0, no exemption |
| `:redundant-nested-call` | info, 1 | warning, 0 | |
| the other seven | info, 0 | warning, 0 | |
| `dev/` | not linted | its own run, 0/0 | |

**What `common/` deletes.** Each var below has no caller except other vars on the list and their tests:
| Ns | Deleted (file:line) | Kept |
|---|---|---|
| `util` | `filter-indexed` :28, `remove-indexed` :37, `filterv-indexed` :43, `removev-indexed` :47, `keepv-indexed` :51, `mapv-indexed` :55, `removev` :63, `mapcatv` :67, `consv` :71, `filter-keys` :79, `remove-keys` :104, `remove-vals` :110, `merge-in` :159, `exception->map` :198 | the other 13, `->map` with its docstring |
| `timing` | `nanotime-us` :19, `nanotime-ms` :25, `max-busy-wait-nanos` :35, `precise-sleep-until` :39, `-nanos` :71, `-us` :76, `-ms` :81, `measure-nanos` :121, `-us` :142, `-ms` :149, `nanos->micros` :157, `fps->interval-us` :174, `fps->interval-ms` :179, `interval-nanos->fps` :184, `interval-us->fps` :189, `interval-ms->fps` :194 | `nanotime`, `park-until`, `max-park-nanos`, `next-deadline`, `fps->interval-nanos` |
| `timing-test` | :16, :23, :42, :49, :59, :69, :78, :125, :131, :136, :150, :155, :160, :170, :201 | :9, :87, :94, :109, :145 |

`->map`: `(macroexpand-1 '(laser-show.common.util/->map a b))` gives `{:a a, :b b}` before and after.

**Faders' cue cells (phase 4):** `{:hit {:cells [[1 0] [2 0]]} :accent {:cells [[3 0]]} :flash {:cue [6 0]}}` gives `[[1 0] [2 0] [3 0] [6 0]]`, as today. With no FLASH cue and no BED, only the pools. Invariants: the order is HIT, ACCENT, FLASH cue, BED; no cell is nil; a cell that names no cue chain is skipped, as `keep` already skips it.

## 8. Tests (named test vars + fixtures)
The unit tests read files or plain state, and none of them starts the app. The UI tests use their own `fixtures/with-toolkit` and `fixtures/with-app` (`test/laser_show/ui_test/fixtures.clj:60`, `:191`). The vibes pins build on each test namespace's private `starter` state (`faders_test.clj:11`, `reactions_test.clj:20`).
- **Phase 1** keeps every form in `src/`: it deletes 4 comment lines and adds a test.
  - NEW `laser-show.section-headers-test/what-counts-as-a-section-header-test`: § 7's table, as strings.
  - NEW `…/report-test`: a file at its count prints nothing. A file over it prints the file, then its lines. Also covered: a file with no entry, a file under its count, and an entry at 0.
  - NEW `…/no-file-over-its-section-header-count-test`: the tree against the baseline. Red first: a `;; ---` added to any `src/` file makes this test fail with its `file:line`; then remove it.
  - `laser-show.docs-test`, because AGENTS.md changes.
- **Phase 2** keeps what every laser draws, the routing, the vibe lint's text, the strip's height and the history walk's checks. These are pinned by the goldens, the tests below and a contact sheet that comes out byte-identical. No new pin is needed.
  - Both kondo commands give 0/0. Red first: `(boolean (= 1 1))` added to a `src/` file fails the first command; then remove it.
  - `clj -M:mac-arm:reflection` passes at its baseline.
  - Unit: `laser-show.animation.fit-guard-test`, `laser-show.animation.effects.points-test`, `laser-show.routing.rig-test`, `laser-show.routing.targets-test`, `laser-show.routing.zone-patterns-test`, the goldens `laser-show.routing.rig-shows-test` and `laser-show.routing.zone-shows-test/zone-shows-route-as-recorded-test`, `laser-show.vibes.library-test/lint-names-the-zone-and-its-map-test` and `…/lint-test`, and `laser-show.state.history-walk-test` at its default seeds.
  - UI: `laser-show.ui-test.rig-strip-test` and `laser-show.ui-test.projectors-layout-test`.
  - Contact sheet: run `(sheet/cue-sheet! "debug-output/13-kondo-before.png" [0 0] {:state (rig-shows/open-show "item-zones")})` on master and `…-after.png` on the branch. The two files have the same bytes.
- **Phase 3** keeps `->map`'s expansion, `park-until`, `next-deadline` and every other kept var's behaviour. The pin goes in first; kondo's `:unresolved-var` error catches any caller a grep missed.
  - Pin first, green on the old code: NEW `laser-show.common.util-test/->map-expands-to-a-map-of-its-symbols-test`.
  - `laser-show.common.timing-test` (5 tests left).
  - kondo: `common/timing.clj` has no `Thread/sleep` left once the exemption is gone.
  - The reflection check and `laser-show.docs-test`.
- **Phase 4** keeps every handler, which only gets docstring edits, plus which cells wire a fader and which cues the reactions index lists. The pins go in first, and both are green on the old code; today's pins cover only a HIT pool cue (`reactions_test.clj:200-205`, `faders_test.clj:93-96`).
  - NEW `laser-show.vibes.faders-test/slot-wired-by-every-cue-slot-test`: fader 2 is wired through a cue in each of `library/cue-slots`.
  - NEW `laser-show.vibes.reactions-test/reactions-read-every-cue-slot-test`: a cue in each of `library/cue-slots`, each holding a HIT reaction, is listed once under `:hit`.
  - The docstring edits: `laser-show.events.routing-contract-test`, `laser-show.events.cue-chain-handlers-test`, `…effects-handlers-test`, `…ui-handlers-test`, `…list-handlers-test` and `…chain-helpers-test`, plus the header gate.
  - Phase 2's contact sheet before and after, for the comment line in `animation/`: the same bytes.
- **Phase 5** keeps what phase 2 keeps, for points and model: kondo, the reflection check, `laser-show.animation.effects.points-test` and `laser-show.timeline.model-test`, plus phase 2's sheet again, since `points.clj` is an effect.

## 9. Out of scope / alternatives considered
- **Refactor in place (rule 12):** nothing is replaced. The gate is new because nothing reads comments today. It copies the colour gate's shape but shares no code with it: the colour gate's helpers are private, and a shared ratchet helper would mean editing tech-debt/01's gate.
- **A CI grep step like the TODO check, instead of a test:** it would give fast annotations, but it means bash and awk, no tests for its own matcher, and no local run on Windows, where most of the owner's testing happens (`README.md:42`).
- **A diff-only check** (no baseline; fail on added header lines): it needs history in CI, where the checkout is one commit deep, and it would miss a header moved into a new file.
- **Under-count only warns:** siblings would edit the baseline less often, but a deleted header could come back unseen. Both existing gates fail on under-count, so this one does too.
- **Bare plan names:** mentions like "reactivity plan 24" (82 in `src/`, naming 4 deleted plans, plus 215 of the zones plan, which decision 26 retires) aren't `plans/` paths, so `laser-show.docs-test/plan-links-in-code-lead-somewhere` (`docs_test.clj:224-232`) can't pin them. Not handled here.
- **One kondo run, with `dev/user.clj:417` rewritten to use `requiring-resolve`:** any later device `require` in `user` would trip the quirk again.
- **Linting the `.agents/` scripts** (06 Q6 step 3, optional): 7 errors and 6 warnings today (*Ran*). The scripts share the namespace `user`, so a single run redefines their vars. Not handled here.
- **Deleting every header now:** 1,463 lines in 306 files, most of them in files a sibling owns or in flight work touches. The ratchet removes them as files get rewritten.
- **A8 and A9's `rig.clj:531`:** see § 1.4.

## 10. Lanes and merge order
| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| 1 | `tech-debt/13-headers` | the gate, its baseline, `dev/reload.clj`'s headers, AGENTS.md:70 | § 8 phase 1 | first, before the siblings' file splits, so their new files start at 0 |
| 2 | `tech-debt/13-kondo` | config.edn's `:linters`, `:exclude-files` and three `:config-in-ns` entries; the six one-line fixes; the lint steps; AGENTS.md:79; `deps.edn:239` | § 8 phase 2 | none |
| 3 | `tech-debt/13-common` | `common/util.clj`, `common/timing.clj`, their tests, `config.edn:106-107`, AGENTS.md:62 | § 8 phase 3 | lane 2 (both edit config.edn) |
| 4 | `tech-debt/13-small` | phase 4's lines; `faders.clj:168`; the two pins | § 8 phase 4 | lane 1; tech-debt/02 (same handler files) |
| 5 | `tech-debt/13-last-infos` | `points.clj:56`, `:97`; `model.clj:90`; the two exemptions | § 8 phase 5 | frame-copying/2; performance-recording/Q1 and T1 |

**Seams.**
- **Every branch that merges after lane 1:** if it deletes or moves a header, it lowers or deletes that file's entry in the same commit, and any new file it adds has no headers. A conflict in the baseline is settled by taking either side and running the gate, which names each entry to change.
- **`.clj-kondo/config.edn`:** tech-debt/02 (the handlers group, `:83-96`), 05 (pure-code), 08 (the input `Thread/sleep` exemptions at `:108-111`, next to lane 3's `:106-107`) and honest-status P1 (the ns-groups, `:58-59`) each edit other keys. Whichever merges second rebases a few lines.
- **AGENTS.md:62:** lane 3 rewrites the `Thread/sleep` clause. tech-debt/04 and 08 move the other `Thread/sleep` exemptions (`config.edn:98-104`, `:108-111`).
- **`build-and-test.yml`:** lane 2 edits only the lint job; `ci-macos-timing` edits the ui-tests job.
- **`timing_test.clj`:** lane 3 deletes `sleep-comparison-test` along with what it tests, so tech-debt/09 doesn't need to fix 06 #17's assertion-free test.
- **`routing/rig.clj:143` and `targets.clj:262`** are outside tech-debt/05's caches (`rig.clj:428-444`, `:563-581`; `targets.clj:230-251`).
- **`rig_strip.clj:512`** is in `cards-height` (`:503`); honest-status and safe-by-default edit `:52-367`.

**Left to the plan that owns the file:**
| Item | Owner |
|---|---|
| 02 #16's 11 dead handlers (each found only on its `case` line, e.g. `:projectors/toggle-enabled` at `events/handlers/projector.clj:996`, also listed at `events/show_lock.clj:52`) and `toggle-enabled`'s reading of `:enabled?` | tech-debt/10 |
| 06 Q6 step 1: ban `resolve`, `requiring-resolve` and `require` in handlers | tech-debt/02 |
| B8 (`frame_service.clj:96`, `:103-105`) | review item 1.5 |
| headers in `timeline/model.clj` (12), `timeline/layout.clj` (10) and `visual_editors/timeline_editor.clj` (16) | performance-recording (Q1, T1, T2a), as it rewrites them |
| headers (32) and narration (`:1154`) in `subs.clj` | tech-debt/11 |
| headers in `events/core.clj` (15) | tech-debt/04 |
| headers in `events/handlers/input_mapper.clj` (3) | tech-debt/03 |
| headers in views (`views/components/list.clj` has 16) and narration at `parameter_controls.clj:17` | tech-debt/12 |
| headers in `css/forms.clj` (5) and narration at `css/forms.clj:52` and `css/list.clj:11` | tech-debt/01 |
| narration at `animation/effects/common.clj:5`; 03 QW8's leftovers (`effects.clj:205`, `modulators.clj:17-18`, the unrequired `animation/modulation_diagnostics.clj`; the rest of QW8 unverified here) | frame-copying/2, then 03 QW8 (item 3.10) |
| headers in `rekordbox/` (13) | whoever next changes it (a tier-2 path) |

## 11. Decisions for the owner
1. **What the gate counts.** ★ All four kinds in § 7, including bare one-line titles: 1,466 lines today. Other option: only rules, titles in rules and `;;;` titles, 111 lines, which misses the 1,355 bare titles (92 %), the form `;; Link Effects` takes.
2. **Where it counts.** ★ `src/`, `test/` and `dev/`, since 44 of the 48 headers written outside `src/` since the rule are in `test/` (§ 1.1). Other option: `src/` and `dev/` only, which means 185 baseline entries instead of 307.
3. **kondo's info linters.** ★ Raise all nine to `:warning`. Seven are at 0 today, so they cost nothing, and the info list stays empty. Other option: raise only the two that fire.
4. **History narration.** ★ Reviewed, not gated. Phase 4 fixes the 13 sites in files no plan owns, and a phrase list hits narration only about 9 % of the time. Other option: a second per-file count of narrow markers ("have moved", "moved from", "FLATTENED", "removed as dead code", "is now in"). Every hit today is narration, but rewording gets around it.
5. **`common/`'s dead helpers.** ★ Delete every helper nothing in `src/` or `dev/` calls: 30 vars and 15 tests (§ 7). Other option: delete only 02 #16's set (`remove-keys`, `remove-vals`, `precise-sleep-*`, `max-busy-wait-nanos`, `measure-*`): 10 vars and 10 tests.

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/08 § 9:** `app.clj`'s five log lines that keep only the message, at `:305`, `:317`, `:321`, `:325` and `:337`. Each should log its throwable. Do it in phase 4, once tech-debt/03 and tech-debt/04 have changed `app.clj`'s wiring. Line numbers will have moved by then, so find them again.
- **From tech-debt/10 § 1:** `handle-list-event`'s docstring (`events/handlers/list.clj:437-469`) repeats its `case` (`:471-505`), which is narration. Cut it to what a caller needs, in phase 4, beside the `list.clj:226` fix.

## As built
Lane 13 of the 2026-12-12 wave, branch `tech-debt/13-lint` from `d8ee4e02`. Every item of § 1.5 is built.
- **Phase 2 + 5** (`38a5ef4c`): the nine info linters at `:warning` (`.clj-kondo/config.edn`, 13.3 ★); `fit-guard/budget` returns `^long`, and the ten coercions of § 1.5 are gone. No namespace exemption was needed. Red: kondo with the levels raised gave 10 warnings; after, 0/0. The reflection check stays at 24. Contact sheet of `item-zones`' `[0 0]`, plain and with a Decimate at 1 kpps / 120 fps: byte-identical before and after.
- **`dev/` linted** (`3054f325`, 13.2 ★): `:exclude-files` for `dev/cljfx/dev/help.clj`; `laser-show.dev-renderer`'s `:unresolved-var` skips `cljfx.dev`. CI's "Lint dev/" step and AGENTS.md's second lint line run `clj -M:kondo --lint dev --parallel --fail-level warning` in a run of its own (linted with `src/`, `dev/user.clj:263` still trips the views' device ban). Red: 8 errors, 2 warnings; after, 0/0, also with `--cache false`. `deps.edn`'s `:kondo` note and the integrate and deslop skills name both runs.
- **Phase 4** (`e43e3160`, `770604f6`): `faders/slot-wired?` reads its cue cells through `library/slot-cells` over `library/cue-slots`, pinned first by `faders-test/slot-wired-by-every-cue-slot-test` and `reactions-test/reactions-read-every-cue-slot-test` (green on the old code). `faders-test` now requires the effect namespaces it reads (alone it failed on the base). `cue_chain.clj` and `effects.clj`'s docstrings name `events/handlers/chain/core.clj`; `:chain/add-item` is gone. `app.clj`'s six catches log their throwable, red first in NEW `laser-show.app-logs-test` (6 failures, then 0).
- **Consolidation 09 F4** (`a73a96f4`): `u/keepv-indexed` inlined into `show_table.clj`'s `apply-selection!`; `max-park-nanos` is private.
- **Left:** nothing in this plan. 13.4 (narration reviewed, not gated) stands as the answer.
