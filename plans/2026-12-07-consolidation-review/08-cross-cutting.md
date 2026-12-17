# 08 · Cross-cutting: helpers copied across directories, code organization, repo weight

**Verified:** the larger findings were re-checked at 998732ea in verify-b.md (F2) and verify-f.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Last verified against:** `998732ea` (worktree head `b55800ee`, which adds only the brief)

## 1. Summary

Most of the weight a new agent pays sits outside `src/`. `plans/` holds 35,216 Markdown lines in 90 docs, and 424 of the 1,199 tracked files (35 %). About 15,700 of those lines are in plans that are **Done** or **superseded**, and rule 11 of `.agents/rules/planning-guide.md` says to delete them (F1). Another 9.3 MB is PNG renders whose HTML source and render script sit beside them (F3). Inside the code, the biggest cross-directory item is a pass-through layer: about 20 one-line `state/extractors.clj` accessors that serve one sub each, behind 8 subs nothing calls (F2). There are also three namespaces nothing loads (F4) and a cluster of text helpers that got copied because their home is a view namespace that handlers and pure code may not require (F5). Total estimate: **~420 src lines, ~0 test lines, ~2,000 doc and tooling lines and ~15,700 plan lines (F1 only, with the owner's yes on F1b)**, plus 9.3 MB of PNGs.

## 2. Findings

### F1 · Delete the Done and superseded plans (rule 11) — **Strong** · plan lines −15,700 · S · low risk

`clj -M .agents/skills/next-plan/plans_check.clj` (*Ran*) lists these docs as Done, Built or Review-superseded. They are still in the tree:

| Plan | md lines | State (file:line) | What a delete needs first |
|---|---|---|---|
| `plans/2026-11-19-zones/@e842569c` (14 docs + `probes/`) | 6,530 | `00-overview.md:3` "Built"; phases 02–09, 11–13 Done. What is owed is hardware checks only, and `plans/2026-11-25-manual-checks.md:42-51` already holds them, pinned `@17e72eab` | 48 src/test files link to it unpinned (e.g. `src/laser_show/routing/rig.clj:3`, `src/laser_show/state/migration.clj:2`). Run `clj -M .agents/skills/next-plan/plan_links.clj 2026-11-19-zones` first. `10-questions.md` is "Open", but every question there was answered in Round 4 (`10-questions.md:8`) |
| `plans/2026-11-07-improvement-review/@e842569c` | 2,658 | `plans/2026-12-03-improvement-review/00-overview.md:340` says it "reconciles every one of its findings… rule 11 says delete that" | No code links. 14 links from other plans, all inside reviews that are themselves history |
| `plans/2026-12-02-performance-recording/01@e842569c…04, 02a, 03a` | 2,865 | each "Done" (plans_check). `00-overview.md` is Future (R1 and the rest) | 12 code links: run plan_links on the folder. Keep `00-overview.md` and move its still-open items into it |
| `plans/2026-12-03-improvement-review/lane-a@e842569c…f.md` | 888 | each "Done" | lane briefs. Nothing links to them |
| `plans/2026-12-02-encode-garbage.md@e842569c` | 70 | `:1` "Done" | 3 code links: plan_links |
| `plans/2026-12-07-repo-deslop/` (once it lands on master) | 1,649 | "In progress (all phases built and merged…; the gate is running)" | its as-built notes. Delete in the land commit |
| **F1b** `plans/2026-11-19-zones-needs/@5ad5a88d` | 1,065 | "Draft" requirements for a system that is now built. `00-README.md:3` points to `plans/2026-11-18-zones-ux/`, which no longer exists | owner: keep `08-rig-setup-ux-future.md` (288 lines, Future) as a top-level Future plan, or delete it |

What it saves: about 60 of plans_check's 90 docs, and 45 % of the plan Markdown. Every `rg` over the repo stops returning plan prose (it is most of the hits for any namespace name). next-plan's inventory (`.agents/skills/next-plan/SKILL.md` §1) reads one entry doc per folder and fans out per folder. **Not saved:** `.git`. History keeps every deleted file; the pack is 35.4 MB (`git count-objects -vH`, *Ran*).
Tests that pin it: `laser-show.docs-test/plan-links-in-code-lead-somewhere` (`test/laser_show/docs_test.clj:201`) fails if a code link loses its target, which is why plan_links runs first.

### F2 · `state/extractors.clj` one-line accessors used only as a sub's argument — **Strong** · src −70 · S · low risk

`subs.clj` already reads a path in two ways: `(fx/sub-val context get-in [...])` (122 times, *Ran* `rg -c`), and `(fx/sub-val context ex/<accessor>)`, where the accessor is a one-line `get` chain in `state/extractors.clj`. Fails the deletion test: delete the accessor and the sub reads the path itself, the same number of lines. Each accessor below has **one** caller (*Ran* `rg -o 'ex/…'`):

- `extractors.clj:75` `window-config`, `:78` `preview-config`, `:92` `beat-index`, `:101` `playing?` (subs, plus `subs.clj:366`), `:118` `grid-size`, `:124` `active-tab`, `:127` `clipboard`, `:130` `dialogs` (2 subs), `:145` `streaming-data`, `:166` `link-bpm`, `:169` `project`, `:172` `project-file`, `:175` `project-dirty?`. Their private-ish parents `:72` `config`, `:81` `timing`, `:98` `playback`, `:115` `grid`, `:121` `ui`, `:142` `backend` are used only inside the namespace.
- `:139` `projectors-items` is `(projectors state)`, a pure alias. Its one caller is `backend/multi_engine.clj`: use `ex/projectors`, or `(:projectors state)`.
- `:151` `link-connected?`: its docstring says "DEPRECATED", and nothing calls it (kondo analysis, *Ran*).
- The subs at the end of the chain that nothing calls (kondo analysis, then `rg -F "subs/<name>"` = 0 for each): `subs.clj:106` `project-file`, `:145` `preview-config`, `:1158` `selected-zone-group` (one hit, its own), `:1850` `midi-enabled?`, `:1862` `midi-channel-filter`, `:1886` `osc-port`, `:1940` `trigger-runtime`, `:1950` `link-bpm`. Areas 01 and 02 may report the same subs; the cross-area part is the chain from sub to extractor.

Keep the extractors that the backend threads use, as AGENTS.md's "Backend reads" asks: `bpm` (12 files), `active-cues`, `resync-rate`, `link-data`, `link-sync-enabled?`, `chain-items`, `chain-ordered-ids`, `resolve-items-path`. The ns docstring at `subs.clj:18` ("For shared extraction logic, we use laser-show.state.extractors…") then needs a fix.
Tests: `laser-show.state.extractors-test` (only `bpm`), `laser-show.subs-test`. *Read*.

### F3 · PNG renders committed beside their HTML source — **Worth exploring** · −9.3 MB, 0 lines · S · low risk (owner)

`plans/2026-11-21-live-performance-ux/mockups/` holds 35 `.html`/`.png` pairs (9,344 KB of PNG, *Ran* `du`). `mockups/render.sh:1-20` renders every PNG from its HTML with headless Chrome. The plan is "Design exploration… Nothing is built" (`README.md:3`). Its `kit.css` and `kit.js` are shared by the five 2026-12-03 UX plans' mockups (e.g. `plans/2026-12-03-honest-status/mockups/h1-grid-degraded-1280.html:2-3`), so the folder can't go whole. Deleting the paired PNGs breaks the 21 image links in `README.md` and about 3 in each `designs/*.md`; the reader would run `render.sh` instead. `mockups/today/` (7 PNGs, 420 KB) and `plans/2026-12-03-ux-review/screens/` (62 PNGs, 4.4 MB, Review at `426648c2`, 920 commits behind) have no source and are evidence at a commit, so they stay unless the owner retires those reviews. Saves checkout size and image noise only (not `.git`, not lines).

### F4 · Three namespaces nothing requires — **Strong** · src −307 · S · none

*Ran*: for every `src/**/*.clj`, `rg -l <ns-name>` over `src dev test build.clj deps.edn .clj-kondo`, minus the file itself. Three have no hit:

- `src/laser_show/experiments/check_max_chroma.clj` (25 lines) and `src/laser_show/experiments/dnd_repro.clj` (142, with `println`). Last real change 2026-01/02 (`git log`). They are tied to `AGENTS.md:36` (the `experiments/` row), `test-resources/reflection-baseline.edn:11` (`dnd_repro.clj` 2) and `.agents/skills/clojure-practice/SKILL.md:54` (the `println` exemption). Delete all four; the baseline line goes with its file, which the reflection check allows.
- `src/laser_show/animation/modulation_diagnostics.clj` (140 lines): REPL-only print helpers (`:76`, `:99`, `:116`, `:131`). Its docstring's usage line `(require '[… :as diag])` is the only mention. Area 03's file, but the "nothing loads it" check is repo-wide. If the owner wants it at the REPL, it belongs in `dev/`, which `(comment …)` rules and kondo already treat as dev.

### F5 · Text helpers copied because their home is a view namespace — **Strong** · src −30 · S · low

`views/components/text.clj` holds `count-text` (`:19`) and `whole-long` (`:24`). Handlers and the pure dirs may not require a view namespace (AGENTS.md, dependency direction), so they grew their own copies:

- **Counted nouns.** `events/handlers/zone_groups.clj:80` `plural` is `text/count-text` line for line. More inline copies: `routing/zone_patterns.clj:307` (`" laser"/" lasers"`), `routing/zone_maps.clj:275` (`" lane"/" lanes"`), `timeline/recording.clj:1233`, `events/handlers/rekordbox_import.clj:175`, `views/tabs/zones.clj:281`, `views/tabs/shows.clj:52`. Home: `common/util.clj`, beside `and-list` (`:174`), which every one of these may require. Then `text/count-text` (18 callers) becomes `u/count-text`.
- **"2 cues, 1 effect cell and 1 show".** `views/dialogs/rig_report.clj:111` `owners-text` copies `events/handlers/zone_groups.clj:119` `owners-text`, and `zone_groups.clj:184-187` repeats the same three `cond->` lines inside `uses-text`. Home: `routing/refs.clj`, next to `refs/cues-using`, which both callers already use (`zone_groups.clj:246`, `events/handlers/projector.clj:476`). `uses-text` then starts from that fn's parts.
- **Number text.** `routing/zone_patterns.clj:124` `number-text` and `views/components/zone_pattern_editor.clj:47` `number-text` give the same output for finite x. The view's copy goes through `whole-long`, so `##Inf` prints differently: `(long ##Inf)` in routing gives `"9223372036854775807"`. Move `whole-long` into `common/util` and keep one `number-text` in `routing/zone_patterns.clj` (public); the view calls it. `subs.clj:997` `info-value-text` (`%.1f`) is a third variant; leave it.
- **Add-on title.** `subs.clj:1032` and `events/handlers/addons.clj:40` `addon-title` differ only by `subs`' extra fallback argument. Home: `output/driver.clj`, which `subs.clj` already requires.
- **The positive-decimal regex.** `events/handlers/shows.clj:232` `parse-bpm` and `timeline/shows.clj:373` `parse-number` both match `#"\d+(\.\d+)?|\.\d+"`. Make `shows/parse-number` public and have the handler call it.

Tests: `laser-show.events.zone-groups-handlers-test` (notice texts), `laser-show.ui-test.rig-report-test`, `laser-show.routing.zone-patterns-test`, `laser-show.events.shows-handlers-test`, `laser-show.events.addons-handlers-test`. *Read*.

### F6 · `docs/CLJFX_STATE_MANAGEMENT.md` is mostly a generic cljfx tutorial the app forbids — **Strong** · doc −680 · S · none

Lines 1–25 ("Reactive state in this app") are this app's rules, and that section is the only anchor anything links to (10 links, *Ran*). Lines 27–710 are a general atoms-vs-contexts tutorial. Its async patterns 1–5 (`:289-467`) `swap!` state from futures, and the file has to warn against them three times (`:261`, `:287`, `:640`). Keep §1 and Pattern 6's pure-effect example if it is wanted; delete the rest. The same goes for `docs/STALE_CLOSURES.md:85-126`, "Historical workaround: atom-based state", which shows a registry the text then says not to use (~42 lines). `laser-show.docs-test/doc-code-names-resolve` (`test/laser_show/docs_test.clj:157`) scans these fenced blocks, so the cut only removes cases.

### F7 · `prompts/`: a Bedrock refactor script and a prompt that contradicts AGENTS.md — **Strong** (script, refactor prompt) / **Worth exploring** (Calva prompt) · tooling −500 · S · none

- `prompts/scripts/refactor_clojure.py` (364 lines) and `prompts/scripts/requirements.txt` (5): they batch-refactor files through AWS Bedrock (`:1-24`). Nothing references them but themselves.
- `prompts/refactor-clojure-file.md` (123): its `:53` says to keep comments "that give a reason", which contradicts AGENTS.md's Comments rule (none, except a spec citation).
- `prompts/review-code.md` (10): a generic review request. The `review-plan` and `quality-review` skills replace it.
- `prompts/calva-repl-driven-dev.md` (796): "For Calva Backseat Driver only… No harness loads it" (`:3`). The owner decides; the app-repl skill covers the same ground for every other agent.

Also drop `prompts/` from `.opencode/commands/doc-audit.md:24` and the CI `paths-ignore` (`.github/workflows/build-and-test.yml:11`) if the folder goes.

### F8 · README and QUICKSTART repeat AGENTS.md's command list — **Worth exploring** · doc −100 · S · none

`README.md:243-313` ("Testing", 70 lines) repeats AGENTS.md's Development Commands with `:win` substituted, and ends with a stale "Test Suite is pretty bad" (`:306-311`) and "Current Work: general performance improvements" (`:313-315`). `QUICKSTART.md:70-147` repeats the run, REPL, test and uberjar commands a third time, and `docs/MACOS_SETUP.md:160-243` a fourth. Proposal: README keeps install and the tour and links to QUICKSTART for commands; QUICKSTART keeps one command block per platform; MACOS_SETUP keeps the JDK and Clojure install and links to QUICKSTART. `laser-show.docs-test/instruction-aliases-are-in-deps-edn` (`docs_test.clj:114`) checks these aliases, so fewer copies means fewer that can go stale.

### F9 · Private clamp and finite copies across dirs — **Worth exploring** · src −12 · S · low (render path: see note)

- `timeline/layout.clj:185` `clamp`, `views/components/safety_editor.clj:46` `clamp1`, `timeline/replay.clj:121` `clamp01`: one-line `Math/clamp` wrappers. Inline `Math/clamp`; the repo already calls it 36 times.
- `animation/fit_guard.clj:29` `clamped` is `cue-timing/finite-in` (`animation/cue_timing.clj:55`), except that it keeps a long a long (`compare`). Check `whole` (`:36`) before swapping. fit_guard runs per frame: the swap is a change of shape on the 60 Hz path and **needs the allocation scorecard as evidence**.
- `vibes/rotation.clj:34-37` `setting` is `(or (cue-timing/finite v) (double (get defaults k)))`, the read-site form AGENTS.md allows.
- `events/helpers.clj:34` `finite-number?` is `(some? (cue-timing/finite v))`, used at 8 sites in `events/handlers/`. That is area 02's call; noted here because the copy crosses into `animation/`.
- **Report only (safety stage):** `animation/safety.clj:41` `finite-number?` / `:214` `finite-point?` and `idn/frame_rules.clj:9` `good-value?` are the same check, and so is `views/components/preview.clj:52-56`. They are not to be merged without the owner's yes.

### F10 · Repo-wide dead public vars: a hand-off list for the area agents — **Worth exploring** · src −150…−250 (to be checked by each area) · M

*Ran*: kondo analysis over `src dev test` (script in this report's §6). 95 public src vars have no usage at all, and 113 are used only by tests. Minus the false positives (`state/domains.clj` defstates, `idn/*` which `.clj-kondo/config.edn:106-108` exempts by the owner's call, `output/api.clj`, the add-on API), the clusters are:

| Area | Site | What |
|---|---|---|
| 04 | `input/router.clj:153-238` (≈85 lines) | `dispatch-many!`, `enable!`/`disable!`, four logging toggles, `get-event-log`, `clear-event-log!`, `on-note!`/`on-control!`/`on-trigger!`/`on-any!`, `list-handlers`, `handler-count`, plus `:16-33` (continuous values). src uses only `dispatch!`, `register-global-handler!`, `unregister-handler!` and the learn listener (*Ran* `rg -o 'router/…'`). A pub-sub registry with one global user |
| 03 | `animation/time.clj:13`, `:17` | `bpm->ms-per-beat` and `ms->beats`, which only call each other |
| 04 | `input/djlink_sim.clj:39,147,172,190,204,209,214`; `input/midi.clj:163,187`; `input/osc.clj:173,207,211`; `input/link.clj:437-464` | sim and device queries that only tests read |
| 02 | `state/history.clj:475,480` (`undo-label`/`redo-label`: tests only, about 100 uses; `subs.clj:120,125` copy them against the sub-val'd stack); `state/core.clj:297` `save-state-debug!` | keep the history pair as a test-facing query; the debug writer goes |
| 04 | `timeline/model.clj:127,152,833`; `timeline/recording.clj:105,1615`; `timeline/takes.clj:100`; `triggers/shuffle_bag.clj:20,80,83`; `triggers/tap_tempo.clj:45,46` | test-only queries |
| 01 | `views/components/driver_fields.clj:113`, `css/reload.clj:38`, `views/components/drag_drop_cell.clj:62,67` | no src caller |

Each area agent confirms its rows against dynamic uses (registries keyed by keyword, `requiring-resolve`, cljfx `:fx/type` symbols) before deleting.

## 3. Proposed work

**Quick wins (one commit each)**
1. F4: delete `experiments/` and `modulation_diagnostics.clj`, with the AGENTS.md row, the reflection-baseline line and the clojure-practice mention. Run `clj -M:kondo --lint src test` and `clj -M:mac-arm:reflection`.
2. F1: `plan_links.clj` on `2026-11-19-zones`, `2026-12-02-performance-recording` and `2026-12-02-encode-garbage`, then delete the docs in F1's table (not F1b). Run `clj -M:mac-arm:test -n laser-show.docs-test` and plans_check.
3. F7: delete `prompts/scripts/`, `refactor-clojure-file.md` and `review-code.md`.
4. F6: cut `CLJFX_STATE_MANAGEMENT.md` to §1 (+ Pattern 6) and drop STALE_CLOSURES' historical section. Run `docs-test`.

**Medium**
5. F2: delete the single-use extractors and the dead subs, and inline their paths as `fx/sub-val context get-in`. Files: `state/extractors.clj`, `subs.clj`, `backend/multi_engine.clj`. Tests: `subs-test`, `extractors-test`, one UI namespace that shows the title bar and project state (`ui-test.toolbar-test`).
6. F5: move `count-text` and `whole-long` to `common/util`, `owners-text` to `routing/refs`, `addon-title` to `output/driver`, and make `shows/parse-number` public. Then delete the copies. Tests are listed in F5.
7. F8: dedupe README, QUICKSTART and MACOS_SETUP.

**Larger / owner**
8. F3: delete the 35 paired PNGs, and change the image links to "render with `mockups/render.sh`". Owner's yes needed.
9. F1b and the Calva prompt: the owner decides.
10. F10: each area lane deletes its confirmed rows.

## 4. Order and dependencies

- F1's repo-deslop row waits for that branch to land. The zones and performance-recording deletions don't touch code beyond plan_links' rewrite of header links. Every lane's diff touches those ns docstrings, so run plan_links **before** the lanes branch, or have the integrator re-run it on the merged tree.
- F2 overlaps area 01 (subs) and 02 (state): one owner, landed before 01 edits `subs.clj`.
- F5 touches 01 (`views/components/text.clj`, `rig_report`, `zone_pattern_editor`), 02 (`zone_groups`, `addons`, `shows` handlers), 03 (`routing/*`) and 04 (`timeline/*`). Do it as one "homes" commit first, like repo-deslop's phase 1, and the area lanes only delete.
- F9's fit_guard item waits for the scorecard (no lane runs it).
- F10 is input for 01–04; no order.

## 5. Rejected

- **A `first-free` name/id helper.** Six copies of `(first (remove taken (cons base (map f (iterate inc 2)))))`: `events/handlers/zone_groups.clj:52`, `events/handlers/zone_maps.clj:73`, `state/rig_store.clj:71`, `output/driver.clj:311`, `routing/zone_maps.clj:352`, `routing/rig.clj:665`. They differ in suffix form (`" 2"`, `"-2"`, keyword, from 1 or 2). A helper saves about one line per site and costs about five, so net ~1.
- **Vector insert, remove and move.** Already one home (`common/util.clj:159`, `:168`, `index-where`); the move fns (`vibes/library.clj:294`, `routing/step_grid.clj:158`, `timeline/model.clj:1204`, `events/handlers/rig.clj:31`) call it. Leftover `subvec` removes: `views/components/parameter_controls.clj:411`, `:482` (area 01, 1 line each), and `events/safety_guard.clj:261` (safety stage: report only).
- **Unifying the m:ss formatters.** `timeline/timecode.clj:122` (`"01:05"`, zero-padded), `views/components/show_table.clj:124` (`"1:05"`), `subs.clj:793` and `views/components/vibe_rotation.clj:17` (`"1:05"` from ms). One home would change the ruler's and Now Playing's visible text, which needs an owner decision, to save ~10 lines. Revisit with a UX pass.
- **`u/clamp` vs `Math/clamp` vs `(max lo (min hi x))`.** Three idioms (13 / 36 / 19 sites). `u/clamp`'s nil handling (`common/util.clj:25`) is used, and the swap is style without line savings.
- **`dev/cljfx/dev/help.clj`** (538 lines): it shadows the cljfx/dev jar's file, which breaks on JavaFX 28 (`deps.edn:93-97`). Needed.
- **`.claude/skills`, `.opencode/`, `.github/copilot-instructions.md`:** a symlink and pointers. `.opencode/agent/*.md` (108 lines) hold the role rules that briefs quote. No duplication worth a change.
- **AGENTS.md vs docs:** AGENTS.md is an index with one line per rule and a link; the repetition is by design.
- **`docs/*.pdf` (690 KB) and `docs/images/*.png` (1.1 MB):** IDN oracles (`test-resources/idn-reference/README.md`) and README's tour.
- **`scripts/count-loc.sh`:** added 2026-12-07 (`3a0af16c`) to measure this review's goal.
- **Making the 711 "used only in own ns" public vars private:** saves no lines.
- **`plans/2026-12-03-ux-review/screens/`, `mockups/today/`:** evidence at a commit, with no source. They go only when their reviews are retired.

## 6. How F10's list was made (re-run)

```
clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}}}' -M /tmp/deadvars.clj
```

`/tmp/deadvars.clj` (below) runs `clj-kondo.core/run!` on `src dev test` with `{:output {:analysis true}}`. For each non-private `var-definitions` entry under `src/`, it groups `var-usages` by `[:to :name]` and prints `none` (no usage), `test-only`, or `self` (used only in its own ns).

```clojure
(require '[clj-kondo.core :as k])
(let [res (k/run! {:lint ["src" "dev" "test"] :parallel true :cache false
                   :config {:output {:analysis true} :analysis {:keywords false}}})
      {:keys [var-definitions var-usages]} (:analysis res)
      defs (->> var-definitions
                (filter #(re-find #"^src/" (:filename %)))
                (remove :private)
                (remove #(re-find #"\$|^-" (str (:name %)))))
      uses (group-by (juxt :to :name) var-usages)
      rows (for [d defs
                 :let [us (get uses [(:ns d) (:name d)])
                       ext (remove #(= (:from %) (:ns d)) us)
                       src-ext (filter #(re-find #"^(src|dev)/" (:filename %)) ext)
                       self (filter #(= (:from %) (:ns d)) us)]
                 :when (empty? src-ext)]
             [(if (seq self) "self" (if (seq ext) "test-only" "none")) (:filename d) (:row d) (:name d) (:defined-by d)])]
  (doseq [r (sort rows)] (println (clojure.string/join "\t" r))))
```
