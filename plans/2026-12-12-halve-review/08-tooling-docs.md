# Halve review 08: tooling, dev, docs, plans

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation-review 08 F1/F1b/F3/F6/F7/F8 and Q6–Q8 (`plans/2026-12-07-consolidation-review/00-overview.md:38`, `:55-58`, `:112-114`); shrink-followups (`plans/2026-12-11-shrink-followups.md`, last bullet: `callgraph.edn :keep-public`)

## Start here
Slice 08 of `brief.md`. All counts are the count-loc rule (non-blank, non-`;` lines of tracked `.clj/.cljc/.edn`) unless they say *md* (non-blank Markdown lines, a separate row of `scripts/count-loc.sh`, not the target). The slice's Clojure can be cut by **~6,960 of 10,087 lines (69 %)**, almost all of it by deleting probe scripts that live in `plans/` (Q08-1). That is 3.8 % of the repo's 184,424, more than the whole 2026-12-09 shrink review found in `src/`. The Markdown can be cut by **~15,000 of 28,400 md lines** (Q08-2, Q08-3, and consolidation Q7/Q8, still open). Next is the owner's answers to §5; nothing here touches src behaviour, the safety stage or an oracle.

## 0. Lines today

| Path | Clojure code | md (non-blank) | Other text |
|---|---|---|---|
| `plans/` (85 .clj, 2 .edn) | **6,344** | 25,976 | ~11,500 html/txt/patch/tsv/sh/py; 104 PNG (15 MB) |
| `scripts/` | 1,369 | – | `lanes` 223, `ci-failures` 147, `lanes_test.sh` 165, `count-loc.sh` 58 (shell) |
| `dev/` | 1,113 | – | |
| `.agents/` (skill scripts) | 969 | ~870 | |
| `.clj-kondo/` | 218 | – | |
| `build.clj` | 74 | – | |
| `docs/` | 0 | 2,412 | 3 spec PDFs, 10 PNG (1 MB) |
| `prompts/` (not in the brief's list; tooling) | 0 | 928 | `refactor_clojure.py` 364 |
| `.github/` | 0 | ~40 | YAML 729 |
| **Slice total** | **10,087** (5.5 % of 184,424) | ~30,200 | |

Repo check (Ran): src 70,979 + test 99,879 + test-resources 2,983 + resources 296 + deps.edn 200 + this slice 10,087 = 184,424, the measure. Tooling fixtures `test-resources/callgraph-fixture` (98) and `test-resources/test-pyramid-fixture` (121) sit in slice 07's count but belong to the tools here; they are cited below and not double-counted in the totals.

Plans' Clojure by folder (Ran): `2026-12-04-frame-copying` 4,803 (52 files: `probes/`, `bench/`, `research/`, `handoff/`), `2026-12-02-performance-recording/probes` 945 (13 files), `2026-12-03-ux-review/screens/scripts` 431 (10 files), `2026-12-07-consolidation-review` 165 (`callgraph/callgraph.clj`, `dead-vars.clj`).

## 1. Findings

| # | Kind | Where (file:line) | Problem | Saving | Sev |
|---|---|---|---|---|---|
| F1 | K1 | `plans/**/*.clj`, `plans/**/*.edn` (87 files) | Probe, bench and screenshot scripts of finished or Future phases are tracked under `plans/`, so count-loc counts them as code. Nothing in src/test/dev loads them (Ran: `git grep` for `plans/…\.(clj|edn)` in src, test, dev, scripts, .agents, docs finds only two `@sha`-pinned links, `test/laser_show/perf/scorecard_test.clj:9`, `test/laser_show/ui_test/clipboard_test.clj:6`). Their numbers are already in the plans' md and commit messages (frame-copying `00-overview.md` Start here quotes each phase's result and commit). | **−6,344 Clojure** (+ ~4,100 txt/patch/tsv from frame-copying, the consolidation `callgraph/*.tsv` and `extra.txt`) | High |
| F2 | K1 | `plans/2026-12-07-consolidation-review/callgraph/callgraph.clj@0a8f7d78` (164 lines) | An older copy of `scripts/callgraph.clj`, which replaced it (`deps.edn:269-276`). Part of F1's count. | (in F1) | Med |
| F3 | K2 | `dev/cljfx/dev/help.clj` (482 code lines; `deps.edn:93-97`) | A whole copy of the cljfx/dev jar's `help.clj` (540 lines at 1.10.6.42) to change 10 lines: the `:color` help (jar line 157) reads `Color`'s nested class's `NAMED_COLORS`, which JavaFX 28 doesn't have (Ran: the 28-ea+11 graphics jar has no `Color$…` nested class). Diff (Ran): those 10 lines and one blank line differ, nothing else. 1.10.6.44 has the same code. | **−482 dev** (keep a 0–15 line fix, §3) | Med |
| F4 | K1 | `scripts/alias_sweep.clj` (130) | A one-shot migration: it renamed every alias when the `:consistent-alias` table went in (`b44f27e2`, its only commit). kondo now fails drift itself (`.clj-kondo/config.edn:31`); a new table row is a handful of renames kondo lists. Cited by `.agents/skills/clojure-practice/SKILL.md:53` and `config.edn:31`. | −130 scripts | Low |
| F5 | K1 | `.github/workflows/ai-code-review.yml` (32 YAML) | Runs only on `pull_request`; AGENTS.md § Merging says no PRs. Last ran 2026-12-02 (Ran: `gh run list`). Not in the measure. | −32 YAML | Low |
| F6 | K1 (md) | `plans/2026-12-03-improvement-review/` (2,389 md), `plans/2026-12-03-ux-review/` (2,666 md, 62 PNG, F1's scripts), `plans/2026-12-07-consolidation-review/` (4,074 md) | Review folders 877–1,796 commits behind (Ran: `plans_check.clj`). Their work went into later plans: ux-review's five features each have a plan (`2026-12-03-audition`, `-controls-map`, `-dark-means-dark`, `-honest-status`, `-safe-by-default`); improvement-review was built in six lanes (its `00-overview.md` Start here); consolidation's open items are cited by this halve review (brief § The target). Rule 11 says delete a plan when done; a Review folder is never "done", so they pile up. | −9,129 md | Med |
| F7 | K1 (md) | process files in live folders: `plans/2026-12-04-tech-debt/{brief-status,brief-wave,review-wave-*,status-a…g}.md` (837), `plans/2026-12-04-param-automation/{00-audit,brief-audit,review-p1-*,review-p2-*,review-p3-*}.md` (514), `plans/2026-12-09-protocols/{audit/*,brief-*}.md` (542) | Reviewer briefs and reports whose result is already in the plan's table (tech-debt `00-overview.md` "Status at e842569c" summarises status-a…g row by row; param-automation §9.3 maps every audit item). | −1,893 md | Low |
| F8 | K4 (md) | `plans/2026-11-21-live-performance-ux/` (2,389 md, 6,470 html, 35 PNG ≈ 9.3 MB) and `plans/2026-11-19-zones-needs/@5ad5a88d` (861 md, status "Draft") | Design explorations; "Nothing is built, and nothing here is a plan yet" (`README.md`, Status line). Consolidation Q6 asked only about the PNGs and F1b about zones-needs (`00-overview.md:55`, `:112`); both still open at HEAD (Ran: 35 PNGs and the folder exist). Cited by 25 other plan files (Ran: `git grep`), not by src/test/dev. | −3,250 md, −6,470 html, −9.3 MB | Med |
| F9 | K2 (md) | `docs/CLJFX_STATE_MANAGEMENT.md` (565 md; lines 27–710 a generic tutorial) | Consolidation 08 F6 / Q8, still open: lines 1–25 are the app's rules; its "Async patterns" (`:285-468`) write state from futures, which AGENTS.md forbids. | ~−520 md | Med |
| F10 | K1 (md) | `prompts/` (928 md + 364 py) | Consolidation 08 F7 / Q7, still open at HEAD. `refactor-clojure-file.md` contradicts the no-comments rule. | −502 (Q7 a) / −1,297 (Q7 b) | Low |
| F11 | K2 | `.agents/skills/next-plan/plan_links.clj:106` | Pins links only in `src`, `test`, `dev`. Deleting F6–F8's folders leaves ~60 unpinned links in other plans (Ran: 63 unpinned mentions) and `.github/workflows/build-and-test.yml:116`. Adding `plans`, `docs`, `.github` to that vector (1 line) lets the deletions pin everything in one run. | +0 (enabler) | Med |
| F12 | K2 | no rule today | Nothing stops probes from landing in `plans/` again: frame-copying added 4,803 lines of them in one plan. A `plans_check.clj` warning on any tracked `plans/**` file that isn't `.md` (or a live plan's `mockups/*.html`) keeps F1 from coming back. | prevents regrowth | Med |

What I checked and keep (no saving worth a cut):
- `.clj-kondo/config.edn` (200): every file and namespace it names exists (Ran: a resolver over its paths and `laser-show.*` symbols); hooks are 17 lines.
- `dev/user.clj` (215): each helper is cited by a doc or skill (`watch-styles!` by `docs/CLJFX_DEV_TOOLS.md` and the app-repl skill, `profiler-ui` by `docs/PROFILING.md`); `unwatch-styles!` has no outside citation but is the pair of `watch-styles!`. `dev/laser_show/{output_watch,probe,default_show,dev_renderer}.clj`, `dev/jar_smoke.clj` are each named by AGENTS.md, a skill or CI (`build-and-test.yml:347-353`).
- `scripts/callgraph.clj` (383 + edn 30 + test 114 + fixture 98): the halve review's own K1 tool; CI runs its test (`build-and-test.yml:86-89`).
- `.agents/skills/next-plan/plans_check.clj` (358), `plan_links.clj` (180), `app-repl/nrepl_eval.clj` (182), `plorer/helpers.clj` (246): each is the mechanism a skill or the planning guide prescribes. `plorer/helpers.clj` shares names with the TestFX helpers (`click!`, `wait-for`, `type!`) but drives plorer, not TestFX; merging them would put plorer on the test classpath for ~100 lines. Low, not proposed.
- `build.clj` (74): minimal.
- `docs/*.pdf` and `docs/ILDA_IDTF14_rev011.md`: outside specs; keep.

## 2. Savings by kind

| Kind | Clojure (measure) | md (separate row) | Other |
|---|---|---|---|
| K1 | −6,474 (F1 6,344 incl. F2, F4 130) | −11,022 (F6 9,129, F7 1,893) + F10 −502…−928 | ~4,100 probe results, 32 YAML, 364 py (Q7 b), 62 PNG |
| K2 | −482 (F3) | −520 (F9) | |
| K3 | 0 (tool tests stay: they guard tools that delete code) | | |
| K4 | 0 (Q08-5 would add −831 if taken) | −3,250 (F8) | −6,470 html, 35 PNG |
| **Total** | **−6,956 of 10,087 (69 %)**; −7,787 (77 %) with Q08-5 | **~−15,300 of ~30,200** | |

src: 0. test: 0 (test-pyramid's test and fixture, 242, go only with Q08-5). All of it is outside the app; no frame, wire byte, saved file or UI changes.

## 3. Proposed work

**Quick wins (one commit each, Tier 0, no app risk)**
1. **F11 first:** add `"plans" "docs" ".github"` to `plan_links.clj:106`'s vector, so step 2 and §Medium pin every link they break. Check: `clj -M:<platform>:test -n laser-show.docs-test`.
2. **F1 (Q08-1):** `git rm` every `plans/**/*.{clj,edn}` and the results they wrote (`plans/2026-12-04-frame-copying/{probes,bench,research,handoff}/` except `*.md`; `plans/2026-12-02-performance-recording/probes/@0a8f7d78`; `plans/2026-12-03-ux-review/screens/scripts/@0a8f7d78`; `plans/2026-12-07-consolidation-review/{callgraph/,dead-vars.*}`). Rewrite each md mention of a deleted script as `<path>@5ef3d8be`. Effort S, risk none: `bash scripts/count-loc.sh` drops by 6,344.
3. **F4, F5:** delete `scripts/alias_sweep.clj` and its two citations (`config.edn:31`, `clojure-practice/SKILL.md:53`, which then says "rename each use kondo lists"); delete `ai-code-review.yml`. −130.
4. **F12:** a `plans_check.clj` warning for tracked non-md files under `plans/` outside a live plan's `mockups/`; one line in planning-guide rule 11: "probes and their output stay in scratch or on the branch; the plan cites the commit". Effort S.

**Medium**
5. **F3 (Q08-4):** fix `:color` upstream in cljfx/dev (the 10 lines from the diff above: list `Color`'s public static `Color` fields), bump `deps.edn:97`, delete `dev/cljfx/dev/help.clj` and the `deps.edn:93-96` comment. Until upstream releases, a git dep on a fork at the fix's sha does the same. Check: `clj -M:<platform>:dev` then `(help :label)` and `(help :label :text-fill)` in a REPL; `laser-show.docs-test`. Effort S–M, risk low (dev only).
6. **F6, F7 (Q08-2):** for each of the three Review folders, move any finding still open at HEAD into the plan that owns its area (or this halve review's overview), run `plan_links.clj` on the folder, delete it. Delete F7's process files in place, pinning their mentions. Effort M (the open-item sweep is the work: improvement-review and ux-review have ~250 findings between them); risk: losing an open finding, mitigated by reading each table once.
7. **F9, F10:** do consolidation Q8 (a) and Q7 (a) as written there.

**Larger**
8. **F8 (Q08-3):** delete `plans/2026-11-21-live-performance-ux/` and `plans/2026-11-19-zones-needs/@5ad5a88d` with their links pinned. The five ux-review feature plans already carry the designs they took (each cites the mockup it uses).

## 4. Order and dependencies on other slices

- Step 1 before 2, 6, 8. Step 2 is independent of every other slice and can land first; it alone moves the measure by 3.4 %.
- Step 6 should land **after** the halve review's own plans are written: slices 01–07 cite consolidation and improvement-review items, and their overview should absorb the open ones before the folders go.
- Q08-5 (test-pyramid) waits until slices 06/07's K3 work is done, since that work uses it.
- Nothing here depends on, or blocks, a src or test change.

## 5. Questions for the owner

- **Q08-1. Probe scripts in `plans/`.** 87 Clojure files (6,344 lines, 3.4 % of the code count) and ~4,100 lines of their printed results are research scripts from frame-copying, performance-recording, the UX screenshots and the consolidation call graph; the app never loads them. (a) ★ Delete them all now and add the `plans_check` warning (F12); a Future phase that wants one reads it with `git show 5ef3d8be:<path>`. (b) Delete all but frame-copying's `research/phase6-points` and `phase7-gc` (~1,600 lines), which Future phases 6–7 might re-run. (c) Keep. ★ because git keeps them byte for byte and the plans already quote their numbers. Blocks quick win 2.
- **Q08-2. Finished review folders.** Improvement review (12-03), UX review (12-03, with 62 screenshots) and consolidation review (12-07), plus reviewer briefs and status reports inside live plans: ~11,000 md lines nobody edits. (a) ★ Move what is still open into the owning plan, pin links, delete. (b) Delete only the briefs, verify and status files (F7, ~1,900 + consolidation's verify/brief/review files ~930). (c) Keep. Blocks medium 6.
- **Q08-3. The 2026-11-21 live-performance designs and the 2026-11-19 zones needs.** Explorations and a draft, nothing built from them as written; 3,250 md lines, 6,470 lines of HTML mockups, 9.3 MB of PNGs. (a) ★ Delete both folders (this answers consolidation Q6 and F1b too). (b) Delete the mockups only (consolidation Q6 a). (c) Keep. ★ because the five feature plans of 12-03 carry what was taken from them.
- **Q08-4. The copied cljfx help file in `dev/`.** A 538-line copy of a library file to fix one colour list on JavaFX 28. (a) ★ Send the 10-line fix to cljfx/dev and use a fork's git sha until it ships, then delete the copy (−482). (b) Delete the copy and live without `(help …)` in dev mode until upstream fixes it. (c) Keep the copy. Blocks medium 5.
- **Q08-5. The test-pyramid tool.** `scripts/test_pyramid.clj` with its config, test and fixture is 831 lines and is used for test-shape reviews such as this one. (a) ★ Keep it until the halve plan's test cuts land, then decide again. (b) Delete it now. (c) Keep for good. ★ because slices 06–07 lean on it.

Reply all ★, or name the ids you'd change. Consolidation Q6, Q7 and Q8 are still unanswered at HEAD; Q08-3 (a) answers Q6.

## Verification (2026-12-12)

- F1: **confirmed** (87 files, 6,344); 3 pinned links, not 2 (`child_context_retention_test.clj:13`); ~188 mentions in plan md stay unpinned until `plan_links` widens (`verify-b.md` 1).
- Q08-4: **confirmed** (differs at lines 157-166); deleting it breaks `renderer_wiring_test.clj:168-171`, and option (b) may stop the dev middleware loading on JavaFX 28 (`verify-b.md` 7).
