# Brief: the lanes that make the cuts

The owner approved every ★ in `00-overview.md` § 4 (read it, with § 3 and § 5). You build your lane's row of § 5.

**What to build.** For each finding of yours: the area report says what and where; **the verify report's verdict and corrections win over it**, and the decision (D1 to D9) wins over both. A finding marked refuted is not built. "Milder" means the checker's version.

**The code has moved.** The reports are at `5ee1aba6`; your base has improvement-review wave 4 merged in. Before each cut, find the test by name and reread it and its guard at HEAD. If wave 4 changed either so that the finding's reasoning no longer holds, leave it and say so. That is a good outcome, not a failure.

**Rules for the cuts**
- Remove what the cut orphans: helpers, requires, imports, fixtures, docstring sentences, and names in docs and skills (grep for each removed var and test name in `docs/`, `.agents/`, `AGENTS.md`, `src/`, `test/`, `scripts/`).
- A fold is done when the test that stays holds the row, and the row is seen to fail: break the guard for a moment, watch the row go red, put it back. Record that in the commit body. The same for each new test in § 3.
- A cut of src: the focused tests of every namespace that uses it stay green. If one goes red that isn't on the cut list, stop that cut and report it.
- Don't touch the safety stage's files or tests, the IDN oracles, or the seeded walks' steps, except to re-key a walk where 06 R1 says so.
- Tests in another lane's file that your cut needs changed go under "Requests for other lanes" with the exact text. Two lanes may each leave the tree briefly red where a cut spans both: name the tests.
- Don't widen the job: no tidying near by, and nothing from the reports' "possible" sections.

**The machine is shared.** Named test namespaces only, one JVM at a time (`clj -M:mac-arm:test -n <ns>`; UI: `clj -M:test-ui:mac-arm:test-ui-headless -n <ns>`); check the printed test count. Never `pkill` or `killall`: stop only a pid you started. No sweeps, no TLC: the integrator runs those.

**Commits:** one per finding or mechanism, the finding's id in the subject (such as "01 § 2.3: …"), and why it can go in a line or two, so history explains a missing test without the plan.

**As built:** `plans/2026-12-23-rare-failure-review/as-built-<lane>.md`: per finding, done, changed or left and why; test and src lines removed (`git diff --stat`); the red runs you saw; requests. Follow `.opencode/agent/lane.md` for the rest, and run the `deslop` skill on your diff at the end.
