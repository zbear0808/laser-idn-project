# 05: Which instructions make agents write too many tests

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153

## 1. Summary

- **Six standing instructions add tests:** `AGENTS.md:118`, `lane.md:24`, `planning-guide.md:17` and `:44`, `targeted-ui-testing:13`, and "fixes what the review finds" (`AGENTS.md:130`) fed by `review-plan:37`'s "missing tests". **Almost nothing limits a test while it is being written.** The main limits (`test-pyramid`, `rare-failure-audit`) are audits someone has to ask for, long after.
- **The growth is new `deftest`s, not long ones.** Since `994474552`, 3,171 new test names were born and 376 (12 %) are gone. The 2,972 new ones at HEAD hold about 46,300 lines, median 13. `test/` grew by 52,109 net lines (86,734 added, 34,625 removed, `git diff -M --shortstat`; the brief's 46,000 counts differently).
- **Features and review findings write most of it.** In the sample, features are 35 % of test lines, review and model findings 24 %, refactors and their pins 17 %.
- **"Failing test first" isn't the fault by itself.** It proves a test can fail. What is missing is the next question: does this belong as a row in a test we have, and is it already checked at another layer?
- **Proposal:** two lines added to AGENTS.md § Testing and one loosened, plus one-line edits to `reviewer.md`, `lane.md`, `deslop`, `quality-review`, `targeted-ui-testing`, `review-plan`, `integrate` and the planning guide. The most useful single edit is to `deslop`, which today forbids a lane to remove a duplicate test it has just written.
- **No hard gate.** A test-to-src report line in `integrate` is worth it. As a pass/fail check it would stop good lands (§ 6).

## 2. Inventory

"Adds" asks for or rewards a new test. "Limits" stops, shrinks or removes one. Lines are at HEAD.

### Adds

| Where | What it says | Note |
|---|---|---|
| `AGENTS.md:118` | "Every new workflow, dialog, navigation path or interaction that could regress gets a TestFX test" | The strongest: "every", and at the dearest layer. "Could regress" excludes nothing |
| `.opencode/agent/lane.md:24` | "Each behaviour change: the failing test first, run red, then the fix" | Every lane, every change. Says nothing about where the test goes |
| `planning-guide.md:17` | Tier 0: "Write the failing test first" | Covers "CSS, labels, layout" too, so it asks for tests that restate a label |
| `planning-guide.md:41` | Examples and invariants "become the tests" | Good for pure fns. No layer named |
| `planning-guide.md:44`, `:18`, `:79` | "Name the acceptance tests" as vars; "the named tests"; the template's § 8 | A plan lists new vars before anyone has looked for old ones |
| `planning-guide.md:26`, `:46` | A pin committed before the change; named tests and goldens pass on the old code first | No end date for the pin |
| `targeted-ui-testing:13` | "If the behavior has no regression test, add one before relying on the broader suite" | In a UI skill, so it reads as "add a UI test" |
| `targeted-ui-testing:64-66` | One regression each for control → document, callback lifetime, subscriptions | Useful, says "smallest test that can see the failure" |
| `review-plan:37`, `:32`, `:50` | Look for "missing tests"; "Coverage gaps"; Phase 0 "safety net (tests/CI)" | A finding with no bar to clear |
| `AGENTS.md:130`, `integrate:26` | The integrator "fixes what the review finds" | Turns each finding into a fix, and through `lane.md:24` into a test |
| `clojure-practice:17` | "The minimal repro becomes a failing test first" | One per bug |
| `deslop:13` | A bug found gets "its own commit with a failing test first" | One per bug |
| `quality-review:31` | Split decide from act and make the table "its test" | Good shape: a table at the pure fn |
| `test-pyramid:38`, `:55`, `:61` | A pure fn only long tests cover "wants its own table test" | Adds, but the long test must shrink with it |
| `create-formal-verification-skill:72`, `verify-output-lifecycle:23`, `:163` | A finding's replay becomes "its red-first test" | One per finding |
| `app-repl:103` | Every main tab and dialog needs a gallery scene | A tooling check |
| `AGENTS.md:120`, `:121` | A lifecycle change adds its step to the walk; a new saved field goes in the fixture | **The model to copy:** a row in one test, not a new one |
| `AGENTS.md:150` | New safety tests are free | Keep |

### Limits

| Where | What it says | When it acts |
|---|---|---|
| `AGENTS.md:8` | No legacy fixtures; delete a legacy test in the way | While writing |
| `AGENTS.md:10` | A golden may change with an intended change | While writing. Doesn't say it may go |
| `targeted-ui-testing:47-48` | TestFX for real scene-graph behaviour; pure behaviour in unit tests | While writing UI tests. Contradicts `AGENTS.md:118`, which every agent reads |
| `reviewer.md:73` | "for each new assertion, name the source change that would make it fail" | At review. A redundant test passes this |
| `deslop:30` | `(is true)`, assertions that restate the setup, copied helpers | Then: "**Never delete or loosen a test's assertion here**", so a duplicate survives |
| `quality-review:34` | A test reaching past a module's interface | At review |
| `create-formal-verification-skill:23` | Take the cheapest tool that answers the question | On request |
| `test-pyramid` § 4, `rare-failure-audit` § 2-4, `review-plan:13` | Convert, shrink, fold, cut | On request, after landing |
| `architecture-review:67` | Tests "never deleted for a new shape" without the owner | Holds back removal, so it works the other way |

### Neutral

How to run, tag, wait, read or report, or which tests to protect: `AGENTS.md:51, 70, 78, 86-111, 113, 117, 119, 122-124, 137, 140-142, 148, 151-158, 164, 174-188`; `planning-guide.md:22, 45, 54, 83, 88`; `lane.md:2, 25-29`; `reviewer.md:67-68, 74-75`; `targeted-ui-testing:12, 14-43, 49-58, 68-108`; `integrate:23-24, 51-63, 79`; `deslop:44`; `clojure-practice:12-14, 27, 38-45`; `next-plan:36, 71`; the rest of `app-repl`, `plorer`, `verify-safety-stage` and `maintain-formal-verification-skill`.

### When the "adds" lines arrived

`targeted-ui-testing:13` on 2026-10-18 (`dd95ee5ad`); the planning guide's rules 7 and 10 on 2026-11-08 (`5d64e98e3`); tier 0's red test and the TestFX rule on 2026-12-01 (`bfd64d7dd`, `91d7f4882`); `lane.md:24` on 2026-12-04 (`1b8308bc4`). Test growth was already high in the days around 12-01, so the later ones add to a habit; they didn't start it. I can't separate the two from history.

## 3. The sample

**How picked:** all 545 non-merge commits since `994474552` that add over 50 lines under `test/`, oldest first, every 12th from the 7th: 45 commits, 2026-11-25 to 12-25, 7,145 added test lines. I gave each a kind from its message, and from the branch it merged through where the message didn't say. **Bias:** it picks by commit, not by line, and hit none of the eight commits over 1,000 test lines: two goldens (`5d8ac2e32` 2,074, `8614271de` 1,331), four refactors or format sweeps (`b6e0eda77`, `014d297d3`, `6d7f1db6e`, `96f35a836`) and two features (`eb6e15194`, `563d8d8ee`). So pins and mechanical moves are under-counted.

| Kind | Commits | Test lines | Share | src lines | New `deftest`s |
|---|---|---|---|---|---|
| Feature | 15 | 2,489 | 35 % | 2,482 | 118 |
| Review finding | 11 | 1,669 | 23 % | 906 | 39 |
| Refactor and its pins | 7 | 1,243 | 17 % | 357 | 20 |
| Mechanical (moves, renames, tags, comment strip) | 7 | 952 | 13 % | 379 | 4 |
| Test-only (an oracle; gaps after a feature) | 2 | 436 | 6 % | 0 | 14 |
| Bug fix, from no review I could see | 2 | 286 | 4 % | 93 | 6 |
| Model finding | 1 | 70 | 1 % | 33 | 1 |

**Each commit.** "Left" is the share of its added lines that `git blame -w -M -C` still gives it at HEAD ("all": 100 % or more, since `-C` can credit copies to it).

| Commit | Test + | src + | Kind | What asked for the test | Left |
|---|---|---|---|---|---|
| `e90188929` | 142 | 164 | feature | plan items RK-5, RK-6 | 81 % |
| `ef5a2be91` | 229 | 0 | test-only | not said; CDJ handlers after the feature | 77 % |
| `c271f0379` | 207 | 0 | test-only | agent-practices plan 07: an outside oracle | 55 % |
| `b1e9aa6ac` | 231 | 49 | bug fix | follow-up #2, red first | 6 % |
| `2afe0dd7f` | 100 | 0 | mechanical | CI time: `^:os-specific` tags | 91 % |
| `9a4f7b171` | 57 | 50 | review | 01 #3 | 31 % |
| `eee1d2832` | 199 | 0 | review | 02 #7, 06 #10: "Nothing checked that…" | 62 % |
| `3ace9cb3c` | 62 | 58 | review | review of item 1.14 | 50 % |
| `3ae3895f1` | 365 | 0 | refactor pin | plan phase 4: "the encoder pinned as it was" | 0 % |
| `0267e9aed` | 245 | 131 | review | R1 review | 75 % |
| `aae05e7e8` | 160 | 141 | feature | plan P2.1, a golden | 36 % |
| `3d24ccef4` | 224 | 127 | feature | plan p1, red first | 66 % |
| `a8fde5171` | 92 | 0 | review | review nits 3, 4: "had no test" | 71 % |
| `0df781767` | 128 | 340 | mechanical | comment strip | 57 % |
| `430a465f6` | 57 | 0 | mechanical | consolidation D1 | 64 % |
| `2a1c237fb` | 238 | 248 | refactor pin | a move, "public, with unit tables" | 83 % |
| `ca819d5cf` | 306 | 0 | review | test-pyramid 01 F3 | 53 % |
| `4b8c1f1bb` | 98 | 0 | mechanical | review-quality 9: files moved | 10 % |
| `acc582bec` | 70 | 39 | mechanical | shared menu builder, red first | 18 % |
| `081102bcb` | 64 | 214 | feature | plan B3 | 98 % |
| `405933d5e` | 115 | 0 | mechanical | legacy removal | 81 % |
| `cf1a4e9d0` | 93 | 369 | feature | plan | 66 % |
| `0f34d4628` | 89 | 0 | refactor pin | tech-debt 11 P1 | 73 % |
| `ede3489ce` | 102 | 123 | feature | plan P5a, red first | all |
| `9d47f00d4` | 55 | 44 | bug fix | red first | 87 % |
| `a719bd350` | 231 | 163 | review | P4-01 #2-#5, red first | 94 % |
| `4d1d96e57` | 384 | 0 | mechanical | copied helpers go | 76 % |
| `2fa023add` | 74 | 33 | feature | plan P1 (safety), red first | 86 % |
| `7ae2205df` | 504 | 273 | feature | plan, red first | 85 % |
| `533c273e8` | 325 | 200 | feature | first-light FL2 | 95 % |
| `58fd90a48` | 72 | 0 | refactor pin | recording, a seeded walk | 86 % |
| `194744af8` | 329 | 427 | feature | plan, red first | 75 % |
| `d8030cff1` | 88 | 95 | feature | plan, red first | 95 % |
| `76e5a1700` | 200 | 94 | refactor | quality review; 150 lines are a move | 29 % |
| `a56a4fb89` | 54 | 29 | feature | plan C5, red first | all |
| `854a43b77` | 150 | 71 | feature | plan, red first | 92 % |
| `40baaffad` | 128 | 195 | feature | packed frame | 91 % |
| `97de63485` | 200 | 14 | refactor | packed frame, safety stage | 83 % |
| `673af2d27` | 52 | 21 | feature | plan, red first | 86 % |
| `1e3b3c5fa` | 70 | 33 | model | FV7, red first | 57 % |
| `7aa97fe7d` | 91 | 75 | review | improvement-review wave 2, red first | 89 % |
| `23e96295e` | 189 | 143 | review | 2.5, 05 M3, red first | 92 % |
| `4e3dee5a4` | 79 | 1 | refactor | Bend deleted, goldens moved | 97 % |
| `f27b97076` | 70 | 52 | review | improvement-review wave 5, red first | 94 % |
| `01a7898e9` | 127 | 234 | review | UI-B1, UI-S3, UI-S5, S4, S14-S16, red first | 99 % |

### One test per finding

- **All commits touching tests** (1,757; matched by words in the message, so approximate): 608 mention a red run, and add 41,292 test lines (35 %) and 1,463 new `deftest`s. 80 % of them add at least one new `deftest`. 542 cite a review or a finding number and add 29,549 lines (25 %). 174 do both. So red-first did not mean "a row in an old test" four times in five.
- **`0267e9aed`:** its title lists six review points, and it adds six `deftest`s.
- **`a719bd350`:** four findings, five `deftest`s.
- **`a2f4417b9`** ("Wave 1 review fixes"): five new `deftest`s, four of them TestFX. One finding, a group with a blank name, has both `own-name-test` (the pure rule) and a TestFX test that opens the cue editor to read "Group" in two places.
- **Lane B, 2026-12-03:** fixes 1, 3, 4, 6 and 7 and a second review's item 1 are six commits (`6ca146307`, `fdb5fdeb7`, `5156a9db8`, `f7b02de3e`, `32283172c`, `bd96a0415`). "Settings that aren't a map" alone got `config-that-cant-be-built-says-why-test`, `update-driver-config-replaces-settings-that-arent-a-map-test` and `settings-that-arent-a-map-read-as-none-test`.
- Not every one is waste. `eee1d2832` is a review finding too: one contract test over all 372 event types it found, so no event needs a routing test of its own.

### One rule at several layers

- **`f27b97076`,** a saved MIDI input matches by exact name: asserted in `midi_test` (`find-device`) and `devices_test`. Its second half, an absent input has a row that forgets it, and Disconnect All is on: asserted in `midi_settings_test` (the description) and by clicks in `ui_test/settings_test.clj:148`.
- **`533c273e8`,** Check address: "a check never turns a laser on" is in a 16-case handler test and again in the UI test. "No answer from 10.0.0.5" is asserted in `words_test`, `projectors_test` and `rig_strip_test`. 19 new `deftest`s, 325 lines, for 200 of src.
- **`6ca146307`,** a driver's odd scan-rate range: the same four cases are at both callers (`backend/multi_engine_test.clj:161`, `routing/rig_test.clj:552`, five of them the same at HEAD), while the pure fn both call, `scan-rate/of-projector`, has no test of its own.

## 4. Churn

- **By name:** of 3,171 test names born in the window, 376 are gone. A rename counts as gone, so the true figure is a little lower.
- **By line:** 117,210 test lines were added in non-merge commits and blame still finds 82,720, so about 29 % were deleted, rewritten or moved. That overstates churn: a moved line is credited to its first commit.
- **Edited later:** 1,763 of the 2,972 new tests at HEAD (59 %) hold lines from more than one commit. That includes repo-wide sweeps (aliases, comments), so it is a ceiling on real rewrites.

| Why the 376 went | Tests | Share | Example |
|---|---|---|---|
| The feature was removed or changed | 198 | 53 % | zones and zone maps (`96f35a836`, 38), E-STOP's new BLACKOUT (`cfb936218`, 23) |
| The rare-failure audit cut or folded them | 63 | 17 % | `6597b5e4f`, `9078f91f9`: nearly all under three weeks old, median 12 days |
| The code under them was replaced | 48 | 13 % | Frames only (`45bd4175e`, 14) |
| Folded, renamed or moved down a layer | 17 | 5 % | `c1a571d7a` |
| Went in a merge | 17 | 5 % | |
| A refactor's pin was retired | 8 | 2 % | `983482007`, `6ab9c9d87` |
| Other | 25 | 7 % | |

The kinds are mine, from each deleting commit's subject. What it says:

- **Churn isn't the problem; staying is.** Almost nothing is removed unless its feature goes or an audit runs.
- **Pins stay.** The commits over 50 lines whose subject says pin or golden added about 11,000 lines, and about three quarters are still there. `3ae3895f1` is the good case: 365 lines that froze the old encoder, deleted a week later by `983482007` because `encoder-wire-test`, `wire-property-test` and `reference-test` hold the bytes. It took the owner's answer to a review's question (Q7) to do it. The packed-frame refactor landed on 2026-12-21, and `frame_packed_golden.edn` (1,116 lines) is still here. Whether it should go is the area reviewers' call. `test_pattern_pin.edn` (1,895 lines) is a safety pin: it stays.

## 5. What outside sources say

| Source | What it found | Fits here? |
|---|---|---|
| [Dik Rana, "My Agent Writes Too Many Tests"](https://dikrana.dev/blog/agent-writes-too-many-tests/) (2026-12-07), an experiment on 12 tasks in three repos | Removing "test every branch" rules cut tests by only about 5 %. Adding one paragraph on what a test is for cut them by 21 %, 28 % and 37 %, with no loss that mutation testing could see. Telling the agent to use the cheapest layer did **not** stop the same rule being tested at two layers | **Yes, and it shapes § 6:** say what a test is for, and check layers at review. One author, one model, two runs a task, and it says so |
| [Chen et al., arXiv 2602.07900](https://arxiv.org/abs/2602.07900), 5,000 recorded agent runs plus prompt changes on four models | Asking agents to write more or fewer tests gave no significant change in tasks solved, but token use differed a lot | Partly. It is about throwaway tests while solving an issue, not a kept suite. It backs "a repro needn't stay" |
| [Google, "Change-Detector Tests Considered Harmful"](https://testing.googleblog.com/2015/01/testing-on-toilet-change-detector-tests.html) | Tests that repeat the code's own information "provide negative value" | Yes: menu lists, labels, "X is gone" |
| [Kent Beck, Test Desiderata](https://newsletter.kentbeck.com/p/desirable-unit-tests) | A unit test should fail when behaviour changes, not when structure does | Yes, for private vars and frozen copies of old code |
| [`tests-diet` writing-tests skill](https://github.com/arthurfiorette/tests-diet/blob/main/skills/writing-tests/SKILL.md) | "One test at the owning layer, never one per crossed layer"; prefer an assertion, then a row, then a new test | That order, yes. **Not** its bar that anything visible on screen needs no test: a wrong status word here can hide a dark laser |

## 6. Proposal

### 6.1 AGENTS.md § Testing: two lines added, one replaced

**Add,** as the first two bullets of § Testing:

> - **What earns a test:** a behaviour someone relies on, and a plausible change to `src/` that breaks it and that no test catches today. Look first (`clj -M:callgraph callers '<ns/var>'`, grep), then prefer an assertion or a row in an existing test to a new `deftest`; inputs the code doesn't branch on are one row. No test that something removed is gone, or that repeats a label, default or list from `src/`. A pin for a refactor names what holds the behaviour afterwards, and goes once the refactor is done. None of this cuts or holds back a safety-stage test, an oracle, a walk or a bad-value row.
> - **One rule, one layer:** test a rule's cases once, at the lowest layer that can see them: the pure fn, else the handler or sub, else the view's description, else TestFX. Each layer or caller above gets at most one check that it is connected. A review's findings about one rule share one test.

**Replace** the first sentence of `AGENTS.md:118`:

> - ~~Every new workflow, dialog, navigation path or interaction that could regress gets a TestFX test, and every new control a stable `:id`.~~
> - A new workflow or dialog gets one TestFX test of its main path, and more only for what needs a real scene (focus, keys, drag and drop, windows, a native control's own state); every new control gets a stable `:id`.

The rest of `:118` stays. Nothing else in § Testing needs cutting: `:119` to `:121` already ask for rows, not tests.

### 6.2 The other files

| File | Change |
|---|---|
| `lane.md:24` | "Each behaviour change: a test red first, then the fix, run green. Use a row or an assertion in an existing test where one covers that behaviour (AGENTS.md § Testing); a repro at another layer than the kept test doesn't stay. Record the red run in the commit body or the as-built note." |
| `reviewer.md`, after `:73` | "  - for each new `deftest`, look for an existing test, at any layer, that the same `src/` change would turn red: if there is one, the finding is to fold or drop the new one;" and "  - a missing-test finding names the `src/` change that no test catches, and the existing test that should get the row. Without both it isn't a finding." |
| `deslop:30` | Replace the last sentence: "A `deftest` **this branch added** goes, or becomes a row, when another test fails on the same `src/` change: name that test in the commit, and prove it by breaking the code. Never delete or loosen an older test, or any test of the safety stage, an oracle, a walk or a bad value." |
| `quality-review`, a new check 10 | "**A rule tested twice.** List the diff's new `deftest`s by the rule each checks. The same cases at two layers or at two callers is should-fix: name the one that stays. Do the same for a pin whose refactor this branch finishes." And add to Don't flag: "safety-stage tests, oracles, walks and bad-value rows." |
| `targeted-ui-testing:13` | "2. If no test at any layer covers the behavior, add one at the lowest layer that can see it (AGENTS.md § Testing). A UI test is for what needs the scene graph." |
| `planning-guide.md:17` | "Write the failing test first, except for CSS, a label's words or layout, and give the reason in the commit message." |
| `planning-guide.md:26`, after "a round trip)" | "that names the test or walk that holds the behaviour once the change is done; the pin goes in the plan's last phase, unless it covers the safety stage" |
| `planning-guide.md:44` | "List them as test vars (`ns/test-name`) with their fixtures and layer, existing vars that get a row first, new ones marked **NEW**." |
| `review-plan:37` | "missing tests" → "behaviour that a plausible change could break with no test going red (name the change)" |
| `integrate:26`, at the end | "Group the findings by rule before a fix round: one test per rule, not per finding." |

If only three of these land, take `deslop:30`, `quality-review` check 10 and `lane.md:24`. The outside experiment says the layer rule needs someone to check it, and those are where it gets checked.

### 6.3 Evidence for each rule

| Rule | Evidence | Would have stopped | A useful test it might stop, and what prevents that |
|---|---|---|---|
| **Row before `deftest`** | 80 % of red-first commits add a new one; 1.8 per commit over all | `533c273e8`: `stale-check-result-changes-nothing-test` and `check-result-for-a-removed-laser-changes-nothing-test` are two rows of "a result that no longer applies changes nothing" | A case whose setup differs a lot, squeezed into a table nobody can read. "Prefer", not "must" |
| **One rule, one layer** | `f27b97076`, `533c273e8`, `6ca146307`, `a2f4417b9` | The TestFX test of the blank group name, once `own-name-test` holds the rule | Two callers that must agree, where one bypasses the shared fn. `6ca146307` is that kind: its test says engine and routing "still agree". The table moves to `of-projector`, and "one check that it is connected" keeps one row at each caller |
| **One test per rule, not per finding** | 24 % of sampled lines come from findings; `0267e9aed` 6 for 6 | Two of the three "settings that aren't a map" tests | Two findings with one symptom and different causes. "About one rule" leaves those apart |
| **Nothing for what is gone** | `export-and-check-for-updates-are-gone-test` and `unimplemented-menu-items-are-gone-test`, both from `815431358`, check one removal at two layers. Also `api-has-no-point-indexes-test` | All three | "All has no delete" (`all-has-no-delete-test`) and "no debug items outside dev mode" are rules about today, not removals: they stay. So does `the-toolbar-has-no-play-button-test`'s check of Retrigger |
| **No repeated labels or lists** | The exact File menu list in `unimplemented-menu-items-are-gone-test` | That line | Words that carry safety or status meaning (`reach-line-test`, "Safety: dark"). Those are computed from a state, so they aren't a copied list |
| **A pin has an end** | About 11,000 lines of pins, three quarters still here; 8 of 376 deletions were retired pins | Nothing at the time. It would have removed `3ae3895f1` when its refactor finished, without a review | A golden that turned into the only broad check of its area (`effects-as-recorded-test`, which `6ab9c9d87` leans on). "Names what holds the behaviour afterwards" may name the pin itself |
| **TestFX for the main path** | `AGENTS.md:118` against `targeted-ui-testing:47-48`; `ui_test/` added 11,348 lines | `f27b97076`'s Disconnect All clicks: the description test holds the same enabled state | A native control's own bug, such as a combo that keeps an old value (`c63e0af74`). The new text names a native control's state |

**What the rules won't change:** the 35 % that features add. Those had about one test line per src line in the sample (2,489 to 2,482), which isn't excessive by itself. Nor do the rules remove the lines already here: that is the area reports' work.

I haven't tested the wording. The outside result (21 to 37 % fewer tests) came from other repos, so treat it as a hope, not a forecast. Compare new `deftest`s per 1,000 added src lines some weeks after it lands.

## 7. What a script could check

| Check | Worth it? |
|---|---|
| **Test and src lines per branch, in the gate** | **Yes, as a report the integrator reads.** Of 148 first-parent merges since the base, 52 added over 300 net test lines, and in 31 of those the tests outgrew the added src. As a pass/fail limit it would have stopped `1900683f9` (beat-link's real packets: 1,234 test, 20 src) and `6cc63379f` (safety pins). Agents would also learn to pad src or split branches |
| New `deftest`s by namespace, in the same report | Yes. It is the list `quality-review` check 10 needs |
| Tests whose name says something is gone | No. Few exist, and several of the matches are real rules (`all-has-no-delete-test`) |
| The same literal asserted in two test files | No. Fixtures share names and hosts, so it would be mostly noise |
| Two tests that catch the same break | Only mutation testing shows it. Too slow for the gate; right for an audit, as the brief's *Ran* proofs do |
| A pin past its refactor | No script. The planning guide's last phase is the place |

The report needs no new script. In `integrate`, § Per lane, before the review:

```sh
base=$(git merge-base origin/master HEAD)
git diff -M --shortstat ${base}..HEAD -- test
git diff -M --shortstat ${base}..HEAD -- src
git diff -U0 ${base}..HEAD -- test | grep -E '^(\+\+\+|\+\(deftest)'
```

> When the net test lines outgrow the added src lines, the merge message says why in one line (an oracle, a pin, a walk, tests moved). It is a question, never a limit.

## 8. For the owner

**R1. Which edits land?**
- A ★ All of § 6 and the report in § 7. Agents read two more lines in AGENTS.md on every task.
- B AGENTS.md, `lane.md`, `deslop` and `quality-review` only. Smaller, but the planning guide and `review-plan` still ask for tests with no bar.
- C AGENTS.md only. The outside experiment suggests the layer rule then won't hold.

**R2. May a lane delete a duplicate test it added itself?** Today `deslop` says no.
- A ★ Yes, when it names the test that stays and shows it fail on the same break. Never for the safety stage, an oracle, a walk or a bad value.
- B No, only the integrator may.

## 9. Method and limits

*Ran:* the git counts, the blame, and the name tracking (one pass over `git log -p`, from scratch scripts outside the repo). *Read:* the instruction files, the 45 messages, and the test diffs cited in § 3 and § 6. I ran no tests: that a cited pair is redundant is *Read*, and the area reports should prove any they cut. Kinds, "what asked" and the reasons in § 4 are one person's reading of commit messages.
