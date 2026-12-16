# Lanes' shared brief (beyond-import, 2026-12-16)

You build one lane of [00-overview.md](00-overview.md) in your own worktree, `../laser-idn-worktrees/beyond-import-<lane>`, on `beyond-import/<lane>`, branched from `beyond-import/integration`. The integrator (the session that started you) merges, reviews and lands.

**Lane rules** (the repo's `lane` agent):
- Your first shell call: `git rev-parse --show-toplevel` and `git branch --show-current`. If either differs from your brief, stop and report.
- Work and commit only in your worktree, on your branch. Never push, rebase, merge into master, delete a branch or worktree, or touch another checkout (the main one included).
- First commit: your tier-1 brief at `plans/2026-12-16-beyond-import/<brief>` (the name in the overview's §10): the repro or current behaviour with file:line, the files, the design with 3–5 input → output examples and invariants, the named test vars, and `## As built` left for the end. ≤ 40 lines. Re-check every citation at HEAD. A design choice the overview leaves open: take the option closest to BEYOND's behaviour, mark it ★ in the brief with one line of why, and go on.
- Edit only the files your lane owns (§10). A change you need in another lane's file goes in your reply under "Requests for other lanes", with the exact text.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only (`clj -M:mac-arm:test -n <ns>`, `clj -M:test-ui:mac-arm:test-ui-headless -n <ns>`), never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark. The machine is shared by several lanes: one JVM test run at a time from you. Load the `targeted-ui-testing` skill before UI work.
- A change to `animation/` or an effect: a contact sheet before and after (`laser-show.test-support.contact-sheet`), named in the as-built note. A new saved field goes in `open-sweep-test`'s fixture. A new effect or preset: `effects-pin-test`'s golden gains only its lines (`p2-record-golden!`), and `effects-coverage-test` lists it.
- No new dependencies. Before you reply: `clj -M:kondo --lint src test --parallel --fail-level warning`, and `clj -M:mac-arm:reflection` if you touched a type-hinted directory (`animation/`, `views/components/preview.clj`, …).
- Commit as you go: small, one topic each, in the repo's style (see `git log`). Before your last report, run the `deslop` skill on your branch's diff. `git status` is clean before you reply.
- As built: in your brief's `## As built`, write the commits, tests run with results, deviations and why, and what's left.
- Reply in under 3,500 characters: commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.

**Context:** the proj-beyond-fb survey that motivates each feature is in `/Users/zubair/Documents/github/proj-beyond-fb/_temp/converter-new-effects/` (`00-plan.md` and the reports; read-only). The proj-beyond-fb converter will write these features from BEYOND content after they land, so give each new setting a plain data shape (keywords and finite numbers) the converter can write, and say it in the brief.
