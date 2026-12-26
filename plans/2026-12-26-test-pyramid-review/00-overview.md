# Test review: overview

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153
**Depends on:** none   **Related findings:** the 2026-12-23 rare-failure review (`git show a00c551b:plans/2026-12-23-rare-failure-review/00-overview.md`); `plans/2026-12-13-tech-debt-review/05-test-debt.md`

## Start here

The owner asked why `test/` grew about 46,000 net lines in a month against about 6,000 in `src/`, which tests are useless, and what rule would stop more. Five reviewers read the tree. Nothing is cut and no rule is changed: § 4 waits for the owner.

## 1. What could go

| Area | Report | Lines | Could go | CI seconds saved |
|---|---|---|---|---|
| `events/`, `state/` | 01 | 29,785 | 1,750 (6 %) | 0.2 |
| `ui_test/`, `views/`, `subs/`, `css/`, `status/` | 02 | 32,877 | 1,050 (3 %) | 117, summed over three OSes |
| `animation/`, `timeline/`, `routing/`, `vibes/`, `services/` | 03 | 41,286 (5,213 golden data) | 2,940 (7 %), 1,520 of it golden data | 5 |
| the rest, and `scripts/` tests | 04 | 28,708 | 1,530 (5 %) | 8 |
| **All** | | **132,656** | **about 7,270 (5.5 %)** | |

A floor for 02 and 03, which read about a third and a half of their lines in full. Most of the growth is first tests of new features and stays.

**How far it's proved.** Many cuts are *Ran*: the reviewer broke `src/` and a test that stays went red. The rest are *Read*. No second reviewer has tried to refute the cuts. I looked up about 50 of the tests named as cover: all exist, and none is on another report's cut list. So a lane that builds this breaks `src/` for each *Read* cut before deleting it, and keeps the test if nothing else goes red.

## 2. Fix, not cut

1. **`stop-during-start-leaves-nothing-streaming-test` never tests its race** (04 § 2.1): the held start times out after 3 s, before Stop is sent. Stub the address check.
2. **Five goldens are never compared in CI** (03): recorded on arm64, and CI's unit run is x64, so they print "not checked" and pass. 03 deletes three (`frame_packed_golden`, `fit_guard_golden`, `compose_golden`). `effects_bits_frames.edn` stays, on arm64 only. `test_pattern_pin.edn` is D3.
3. **A preset param that is never read goes unnoticed on x64** (03 F1): add the test before its golden goes.

## 3. Causes

| Cause | Where it is biggest | What asked for it |
|---|---|---|
| The same rule tested at several layers, or once per caller | 01 (73 %), 02 (60 %), 03 (26 %), 04 (28 %) | AGENTS.md: a TestFX test for every "interaction that could regress"; planning guide rules 7 and 10 name tests to add, never what already holds the rule |
| Pins and goldens of refactors that have landed | 03 (70 %) | planning guide tier 2 and rule 12 (b) want a pin first; nothing says when it goes |
| Tests of test helpers and tools | 04 (39 %) | `lane.md`: a failing test first for each behaviour change, with no exception for test code |
| Examples a later walk or property covers | 04 (20 %) | nothing |
| Gone things, labels, defaults, constructors | 01, 02, 04 (6 to 11 %) | nothing |

`deslop` also forbids a lane to delete a duplicate it has just written.

## 4. Decisions

**D1. The cuts.**
- A ★ All of 01 to 04 except what D3 to D6 cover, plus the fixes in § 2. Each *Read* cut is proved first or dropped.
- B Only the *Ran* ones.
- C None; only the rules and the fixes.

**D2. The rules.** § 5, with 05 § 6.2's edits to the skills, agents and planning guide. Includes letting a lane delete a duplicate test it added itself, once it shows the test that stays failing on the same break.
- A ★ All. The outside experiment (05 § 5) says a layer rule in prose alone doesn't stop duplicates, so the review steps have to check it.
- B AGENTS.md only.

**D3. The test pattern's golden** (safety). 1,895 lines that CI never compares; other tests do check the pattern on every CPU.
- A ★ Store a hash per group: about 40 lines, the same cases. It still runs only on an ARM Mac.
- B Leave it.

**D4. Show lock refusals** (02 F5). Four UI tests, 94 lines, 10 s. Reopens the ruling "one refusal per feature" (2026-12-08).
- A ★ Cut them, after adding a Reroute row to `applied_controls_test`, which renders each screen.
- B Keep them.

**D5. Tests that use the outside IDN decoder but repeat others** (04 § 2.12). 142 lines, 0.8 s.
- A Cut them.
- B ★ Keep them: little to save, and they compare our bytes with an outside judge.

**D6. Must a hand-made show file with missing parts still open?** (01 finding 1.) No build writes one.
- A ★ No: 41 test lines go. The reading code stays.
- B Yes: they stay.

Reply "all ★", or name the ids you'd change.

## 5. AGENTS.md text

Two bullets, first in § Testing:

> - **What earns a test:** a plausible change to `src/` that breaks something a user or a caller relies on, and that no test catches today. Look first (`clj -M:callgraph callers '<ns/var>'`, grep), then add an assertion or a row to an existing test before a new `deftest`. No test that a removed thing is gone, or that repeats a label, default or list from `src/`. A test helper or script gets one only if breaking it could make a test or gate pass wrongly, or delete work. A commit that adds a walk, property or table deletes the examples it covers. A refactor's pin goes in the refactor's last phase, after any case only it catches has moved to a lasting test, and a golden must run on CI's CPU (x64). None of this cuts or holds back a safety-stage test, an oracle, a walk or a bad-value row.
> - **One rule, one layer:** test a rule's cases once, at the lowest layer that can see them: the pure fn, else the handler or sub, else the view's description, else TestFX. Each layer or caller above gets at most one check that it is connected. A review's findings about one rule share one test.

And the first sentence of "Every new workflow, dialog…" becomes:

> - A new workflow or dialog gets one TestFX test of its main path, and more only for what needs a real scene (focus, keys, drag and drop, windows, a native control's own state) or the OS; every new control gets a stable `:id`.

The wording is untested. Some weeks after it lands, compare new `deftest`s per 1,000 added `src/` lines with this month's.
