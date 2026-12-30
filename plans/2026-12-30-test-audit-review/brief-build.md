# Test audit: building it

**Status:** In progress (2026-12-30)   **Last verified against:** a80a38161

The owner answered every decision in `00-overview.md` § 5 with its ★ (all A). You build one lane. Read `00-overview.md` § 3 to § 6, the verify file your message names, and the parts of the reports it checks. **A verify file wins over a report,** and where verify-5 and verify-6 differ on 08 F1, verify-5 wins (`contributions` doesn't change; add the rows).

**The tree has moved.** The audit read `120e3daba`; your branch starts from master at `a80a38161`, 135 commits on. **Escape is now BLACKOUT, not E-STOP**, a click no longer behaves the same in the timeline editor, vars went private, some tests named in the reports are gone and 30 are new. Line numbers are off: find tests by name. So:
- Before a cut, find each test named as cover at HEAD and read it: does it still hold every assertion that goes? If not, add the row or keep the test, and say so.
- A test whose rule changed since the audit gets judged again on what it says now. When unsure, keep it.
- New tests since `120e3daba` aren't on any list: leave them.

## Order of work
1. **Rows and fixes first,** in their own commits. See each new or fixed check go red once, on the break its report names, with `src/` put back after. Say the break in the commit body.
2. **Then the cuts,** one commit per finding or small group, with the finding's id (say what a cut leans on). Delete what only the cut test used: helpers, requires, fixtures, golden files.
3. A cut near going dark, the audience or the Master (§ 4 of the verify files): its row is in an earlier commit, and the body says what holds the rule now.

## Rules
- No change to `src/`, except where your message says so. A real bug goes in your reply.
- The safety stage's files and tests, the IDN oracles and the `^:timing` tests aren't touched, but for the flush in `safety_editor_test` (`ui-editors`), which only tightens it and needs a `Safety-reviewed: a check that could pass too early now waits for the event thread` trailer.
- You own the files your scope cuts from. A row may go in any test file; keep it small and don't reorder, since other lanes add there too. Name new helpers uniquely.
- Comments, docstrings and test strings never cite a plan, a report or a finding id. Commit messages may.
- Focused tests only, with `clj -M:warm -n …`. For a UI file you changed, run that one namespace headless. Five lanes share this machine: one run at a time, and judge nothing by its time. A UI test that fails gets looked at, and one run alone, before you call it flaky.
- Before your reply: kondo on `src test` at `--fail-level warning`, `laser-show.docs-test` and `laser-show.comments-test`, `clj -M:warm --stop`.

## As built
`plans/2026-12-30-test-audit-review/built-<lane>.md` on your branch, 60 lines or fewer: tests that went (count, net lines), rows added with the break each was red on, cuts you didn't make and why, tests run. Reply with the same in short.

## 10. Lanes

| Lane | Branch | Scope |
|---|---|---|
| ui-live | `test-audit-review/ui-live` | verify-2; the tags of `keyboard_trigger_test` and `resizable_panels_test` |
| ui-setup | `test-audit-review/ui-setup` | verify-1 |
| ui-editors | `test-audit-review/ui-editors` | verify-3; every other tag of verify-6 § 2; the fixes in 01 § 3, 02 § 3 and 06 § 3 |
| handlers-views | `test-audit-review/handlers-views` | verify-4; the fixes in 04 § 3 (not 4), 07 § 3; `:set-clip-modulation` |
| pure | `test-audit-review/pure` | verify-5; solo; the fixes in 09 § 3 and 03 § 3.1 |
| fix | `import-offsets/fix`, from master, lands alone | the import bug and `apply-refuses-overlap-test` |
| integrator | `test-audit-review/integration` | D4, D7, merges, review, gate, land |
