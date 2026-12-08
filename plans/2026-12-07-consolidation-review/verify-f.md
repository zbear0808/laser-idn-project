# Verify 08 · cross-cutting: F1, F3, F4, F6, F7, F8

**Verifier:** read-only, at worktree HEAD `5c56efc2` (code `998732ea`). *Ran:* `rg`, `wc`, `du`, `git ls-files`, `clj -M .agents/skills/next-plan/plans_check.clj`. I didn't run plan_links, because it rewrites files.

## F1 · Delete the Done and superseded plans: **confirmed but overstated**

Rule 11 (`.agents/rules/planning-guide.md:45`) says to delete a plan once it's done, after `plan_links.clj` pins the **code's** links (`src/`, `test/`, `dev/` only). The line counts match (`wc`): zones 6,530, 2026-11-07 2,658, perf 01–04 2,865, lanes 888, encode 70, repo-deslop 1,649, zones-needs 1,065.

Per row:
- **zones (6,530): confirmed.** It has 50 unpinned code links in 48 files (e.g. `routing/rig.clj:3`, `state/migration.clj:2`). `manual-checks.md:42-51` holds the owed hardware checks, pinned `@17e72eab`. `10-questions.md:3` says "Open", but Round 4 (`:9`) answered every question, and the new Q-ZV questions went to `2026-12-03-zones-revisions.md`. **The finding misses** 9 unpinned plan-to-plan links from open plans, which plan_links doesn't rewrite:
  - `2026-12-03-audition/00-plan.md` (2)
  - `tech-debt/03-input-mapper.md` (1)
  - `tech-debt/09-test-suite.md` (1)
  - `dark-means-dark/00-plan.md` (1)
  - `zones-revisions.md` (2)
  - `safe-by-default/00-plan.md` (2)
- **2026-11-07 (2,658): confirmed.** It has 0 code links. It has 20 links from other plans, not 14, including the open `tech-debt/00-overview.md` and `2026-11-24-plugins/00-overview.md`.
- **perf-recording: overstated.** Only `01-quantize`, `02a` and `03a` are wholly Done (716 lines). The headers of `02-record`, `03-takes` and `04-replay` say "Done for R1/R2 … R3 is Future", "T3 is Future" and "P3 is Future". The Future work's design and its owner questions (Q-R8, Q-T3, Q-P3, in the §13/§14 "Questions" sections) live in those files, and `00-overview.md:28` points into them. Open plans depend on their items (plans_check shows this):
  - `tech-debt/02`: Q1, T1, Q2
  - `tech-debt/12`: T2
  - `tech-debt/13`: Q1, T1
  - `param-automation`: P2

  Moving the Future items into 00 costs lines back. It has 11 code links, not 12.
- **lanes (888): overstated, "nothing links to them" is wrong.** `tech-debt/04-effects-namespaces.md:11` says "Read first: …`lane-a-pipeline.md` § 2 and § 5", and `tech-debt/01-theme-tokens.md:8` cites `lane-e-views.md` § 5 #5. Both links need pinning.
- **encode-garbage (70): confirmed.** It has 2 code links, not 3 (`encode_as_before_test.clj:3`, `frame_rules_as_before_test.clj:3`), plus a prose mention at `perf/scorecard.edn:30`.
- **repo-deslop (1,649): confirmed.** Its status is "In progress", so it goes only in the land commit.
- **F1b (1,065):** confirmed that it's Draft. `00-README.md:3` is a "Written:" line, and the pointer to the missing `zones-ux` folder is in the same header. This needs the owner.

**Corrected saving:**
- ~10,860 now: zones, 11-07, lanes, encode, perf 01/02a/03a.
- +1,649 when deslop lands.
- +~2,000 for perf 02/03/04, after their Future parts move into 00.
- +1,065 for F1b, if the owner says yes.

The ~15,700 ceiling holds only with every condition met. The step also needs plan-to-plan link pinning, which isn't in plan_links.

## F3 · PNG renders beside their HTML: **confirmed but overstated (count)**

- There are **28** html/png pairs, not 35. The folder has 35 PNGs in all, but 7 of them are in `today/`, which has no source.
- The 9,344 KB figure is right, and it is the size of the 28 paired PNGs (`du`).
- `render.sh:12-19` renders every `*.html` in the folder to a PNG of the same name. Every HTML has its PNG, and no other PNG lacks an HTML.
- What a render needs:
  - macOS Google Chrome at the hard-coded path (`render.sh:9`). It doesn't run on Windows or Linux as written.
  - `kit.css` and `kit.js`.
  - Nothing from the network: the only URL is the SVG xmlns.
- A re-render is not byte-identical, because it depends on the Chrome version and the installed fonts.
- `README.md` has 21 PNG references, and `designs/*.md` have 0–4 each.
- `README.md:4`, not `:3`, says "Nothing is built".

0 lines saved, 9.3 MB. It needs the owner's yes.

## F4 · Three namespaces nothing requires: **confirmed but overstated (one is already owned)**

- **`experiments/check_max_chroma.clj` (25) and `dnd_repro.clj` (142): confirmed.** Across the repo, the only hits are the files themselves and plan prose. The ties are `AGENTS.md:36`, `test-resources/reflection-baseline.edn:11` and `.agents/skills/clojure-practice/SKILL.md:54`. `.clj-kondo` has no `experiments` entry. `2026-12-03-improvement-review/06-testing-build-tooling.md:250` (Q7, item 3.10) already proposes the same deletion.
- **`animation/modulation_diagnostics.clj` (140): confirmed that nothing loads it.** Its only reference is its own docstring (`:8`), and `dev/user.clj`, docs, skills and tests don't name it. **But `tech-debt/05-pure-dirs-runtime.md:15,131` (phase 3) already deletes it**, and `repo-deslop/02-animation-routing.md:9` says so. The brief excludes items an open tech-debt plan covers.

**Corrected saving:** −167 src as a new finding, or −307 counting the tech-debt/05 item.

## F6 · `CLJFX_STATE_MANAGEMENT.md` is mostly generic: **confirmed**

- The file has 710 lines, and §1 "Reactive state in this app" is `:3-25`.
- The `#reactive-state-in-this-app` anchor has 10 links:
  - `AGENTS.md:41`
  - `docs/CLJFX_DEV_TOOLS.md:48`
  - `docs/STALE_CLOSURES.md:5`
  - the targeted-ui-testing, app-repl, next-plan, plorer and review-plan skills
  - `planning-guide.md:38`
  - `prompts/refactor-clojure-file.md:95`
- Links without an anchor:
  - `AGENTS.md:172`
  - the `.clj-kondo/config.edn:110-130` ban messages, which point at the file as a whole
  - `tech-debt/08`, which cites `:21` (Lifetimes, inside §1)
  - `tech-debt/12`, which cites §1
- No link points into `:27-710`. The warnings at `:261`, `:287` and `:640` are as stated.
- The cut is 684 lines, or ~550 if Pattern 6 (`:468-601`) stays. The STALE_CLOSURES historical section is `:85-126` (42 lines).

**Corrected saving:** −590…−726 doc lines. The −680 is fair.

## F7 · `prompts/` is unused: **confirmed**

- Line counts (`wc`):
  - `refactor_clojure.py`: 364
  - `requirements.txt`: 5
  - `refactor-clojure-file.md`: 123
  - `review-code.md`: 10
  - `calva-repl-driven-dev.md`: 796
- The Strong part is 502 lines.
- `refactor-clojure-file.md:53` ("keep the ones that give a reason") does contradict AGENTS.md's Comments rule.
- Nothing runs or loads these files.
- **The finding misses two references to update:** the `roots` set at `test/laser_show/docs_test.clj:28` (`"prompts"`) and `.agents/skills/integrate/SKILL.md:51`. These come on top of `.opencode/commands/doc-audit.md:24` and `.github/workflows/build-and-test.yml:11`.
- `2026-12-03-improvement-review/00-overview.md:288` (decision 31) already proposes the same deletion, and the owner hasn't answered it.

**Corrected saving:** −502 for the Strong part, −1,298 with the Calva prompt.

## F8 · Run commands documented four times: **confirmed but overstated**

- **`README.md:243-312`:** about 70 lines. It overlaps AGENTS.md's command list, but it also carries material AGENTS.md lacks: `--shard`, the CI 4-way matrix and the `^:flaky-*` tags. That material would move, not vanish.
- **Stale lines:** confirmed at `README.md:306-311` and `:313-315`.
- **`QUICKSTART.md:124-134`:** only 2 test commands plus a link to the README, so it isn't a full third copy. Its run, REPL and uberjar blocks (`:27-147`) are the per-platform home.
- **`docs/MACOS_SETUP.md:160-243`:** the real duplicate, 84 lines (60 non-blank).
- **Overlap:** `tech-debt/07-idn-hello.md:76,121` edits `README.md:249` and `MACOS_SETUP.md:215-218` for an alias removal. Order the two changes, or fold this into that plan.

**Corrected saving:** about −50…−70 doc lines, not −100.
