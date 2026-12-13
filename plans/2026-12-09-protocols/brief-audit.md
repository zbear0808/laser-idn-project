# Brief: audit-and-edit round for the protocols plans

Shared context for the six agents auditing `plans/2026-12-09-protocols/`. Each agent owns one plan file and edits only that file.

## Where

- Worktree: `/Users/zubair/Documents/github/laser-idn-worktrees/protocols-plan`, branch `protocols/plan`, based on `origin/master` `e8e8c886`.
- Read code **only** from this worktree (absolute paths). The main checkout `/Users/zubair/Documents/github/laser-idn-project` may be on another commit: don't read code there.
- Read `.agents/rules/planning-guide.md` in the worktree first, then `00-overview.md`, then your file.

## What to check in your file

1. **Code claims:** every path, namespace, var, function, port, state key and file:line the plan names exists at `e8e8c886` and does what the plan says. Grep for it. Fix wrong names; delete claims you can't ground.
2. **Protocol facts:** ports, packet/opcode names, multicast addresses, frame formats, spec names and sections, library licences and availability (e.g. Art-Net 4 opcodes and port 6454, sACN/E1.31 port 5568 and multicast scheme, CITP PINF/MSEX ports and multicast, NDI SDK licence and runtime, GDTF DIN SPEC 15800 file layout, LTC bi-phase encoding, MIDI Clock/MMC/SysEx bytes, ILDA format numbers). Use web search to verify; cite the source in the plan where a value comes from a spec.
3. **Fit with the repo's rules (AGENTS.md):** dependency direction (pure dirs don't require device namespaces or `state.core`), writes only through events, faders through the input store and not the event agent, no `Thread/sleep` (use `common.timing`/`common.worker`), type hints in the hot dirs, bad values read with `cue-timing/finite`, the safety stage (anything touching `animation/safety.clj`, `idn/frame_rules.clj`, `guard-safety`, the sanitize call must be flagged as ask-first), the output driver contract C-1…C-11 in `docs/OUTPUT_DRIVERS.md`, the output walk test for output lifecycle changes, TestFX tests with stable `:id`s for new UI, seeded walks for new state machines, `open-sweep-test` fixture for new saved fields, migrations for saved-file changes.
4. **Planning-guide shape:** status header, decisions with ids and a ★ recommendation, steps small enough to commit, each step with its check (test namespace, command), phase exit criteria, what needs hardware goes to `plans/2026-11-25-manual-checks.md`, no step that can't be verified without hardware passed off as verified.
5. **Overlap:** other open plans in `plans/` that already cover part of your phase (grep for the protocol and the namespaces). Point at them instead of re-planning.
6. **Scope and risk:** missing pieces (discovery, settings UI, persistence, error states, disconnect/reconnect, threading, shutdown), over-scoped steps, wrong order, hidden decisions that should be owner questions.

## How to edit

- Edit your file in place: fix what's wrong, add what's missing, cut what's not grounded. Keep the decision ids (`Q-PR-n`) stable; add new ones as `Q-PR-<phase>-<letter>` (e.g. `Q-PR-3-a`) so agents don't collide.
- Don't edit any other file. If the overview or another phase needs a change, list it in your report under "Cross-file changes".
- No git writes (no commit, checkout, stash…). The integrator commits.
- Don't run the app, a REPL, the test suites or kondo on the tree; reading, grepping, web search, and `clj -M .agents/skills/next-plan/plans_check.clj` are enough.

## Report

Write `plans/2026-12-09-protocols/audit/<your-file-stem>.md` (create the folder) early and add to it: findings (severity blocker / should-fix / nit, *Read* or *Ran* or *Web* with URL), what you changed, cross-file changes, new owner questions. Reply with a summary under 3,500 characters and the verdict line `VERDICT: <file> ready | needs-owner | needs-rework`.
