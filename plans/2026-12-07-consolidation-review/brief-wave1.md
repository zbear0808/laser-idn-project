# Consolidation, wave 1: shared brief for the lanes

**Base:** `consolidation-review/review` at the commit that adds this file (it holds master `ac381033`, the deslop land, plus this review's plans). Each lane's worktree is `../laser-idn-worktrees/consolidation-<lane>` on branch `consolidation/<lane>`, made from that commit.

**Read first:** `plans/2026-12-07-consolidation-review/12-dead-code-plan.md` (the owner answered all ★ on 2026-12-08) and `11-call-graph-tooling.md`.

## Lane rules (from `.opencode/agent/lane.md`)

- Your first shell call runs `git rev-parse --show-toplevel` and `git branch --show-current`; if either differs from your brief, stop and report. Run every command inside your worktree (`cd <worktree> && …`).
- Work and commit only in your worktree, on your branch. Never push, rebase, merge into master, delete a branch or worktree, or touch another checkout (the main one included: it is the owner's).
- Re-check the plan's citations at HEAD before you edit. Edit only the files your brief says you own. A change you need in another lane's file goes in your reply under "Requests for other lanes", with the exact text.
- Each behaviour change: the failing test first, run red, then the fix, run green. Record the red run in the commit body or the as-built note.
- Run focused namespaces only, never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark. Load the `targeted-ui-testing` skill before UI work. Use `mac-arm` as the platform alias.
- No new dependencies unless your brief says so. Before you reply: `clj -M:kondo --lint src test --parallel --fail-level warning`, and the reflection check (`clj -M:mac-arm:reflection`) if you touched a type-hinted directory.
- Commit as you go: small, one topic each, in the repo's style. Before your last report, run the `deslop` skill on your branch's diff. `git status` is clean before you reply.
- As built: write `plans/2026-12-07-consolidation-review/as-built-<lane>.md` on your branch: commits, tests run with results, deviations and why, what's left.
- Reply in under 3,500 characters: commits (hash and subject); tests and results; deviations; requests for other lanes; questions for the owner.

## Lanes in wave 1

| Lane | Owns | Checked by |
|---|---|---|
| `kondo-defstate` | `.clj-kondo/config.edn`, `.clj-kondo/hooks/` (the `defstate` hook), `defstate` in `src/laser_show/state/core.clj` (macro only), their tests | clojure-lsp `diagnostics` reports no `state.domains/*-initial`; kondo clean; `laser-show.state.*` focused tests; any hook test |
| `callgraph` | `scripts/callgraph*.clj` (**NEW**), its test, the `:callgraph` alias in `deps.edn`, the kondo lint path in `.github/workflows/build-and-test.yml`, `comments-test`'s scanned paths, the `deslop` / `architecture-review` skill text, `AGENTS.md`'s commands block (one line) | its unit test on a fixture graph; `clj -M:callgraph dead` on the repo |
| `gamepad-switch` | a Gamepad section in Settings (`src/laser_show/views/…settings…`, modelled on `keyboard_settings.clj:46`), its CSS if any, the subscription it reads, a TestFX test | a headless TestFX test for the toggle; the handler's existing tests |
