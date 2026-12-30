# Deslop the whole repo

**Status:** In progress (2026-12-30)   **Last verified against:** 120e3daba
**Depends on:** none   **Supersedes:** none   **Related findings:** none

The owner asked for the `deslop` skill over the whole repo, not one branch's diff, with parallel agents. Next is: the build lanes and the read-only reviews, then one integration.

## Rules for every build lane

Read `.agents/skills/deslop/SKILL.md` and `.opencode/agent/lane.md` first. They apply, with these changes:
- **Scope** is all of the files your lane owns, not a branch's diff.
- **No behaviour change.** Leave a site alone when you aren't sure, and say why in your note. A real bug goes in your reply; don't fix it here.
- **Never edit:** the safety-stage files and fns (AGENTS.md Safety Stage), the outside oracles, `animation/scanner_tuning.clj`, `animation/fit_guard.clj` (`kept-plans/scanner` is changing them), `backend/streaming_engine.clj`, `services/show_clock.clj`, `common/process_priority.clj` (`mac-priority/build` is changing them) and `input/djlink_sim.clj`.
- You own your `src/laser_show/` directories and the tests that mirror them. When a change needs an edit in another lane's file, leave the site as it is and list it under "Requests for other lanes".

What to do, one commit per kind:
1. **`or` and `:or` defaults.** Check every caller (`clj -M:callgraph callers '<ns/var>'`, and grep for tests). Remove the default when every caller passes the value, or when it can be given once where the data is made. Keep a real fallback chain, a read of an outside value, a nil that means "none yet" (`fnil`-style), and a view prop that is really optional. Delete an entry from `test-resources/or-default-baseline.edn` in the commit that removes its site; edit only the entries of your own files, and never add one.
2. **Public fns only their own namespace calls:** make them private (`defn-`, `^:private`). Grep the tests, `dev/`, `scripts/` and `.agents/skills/` for the var first, `#'` and quoted uses too. Leave a macro's helper and an event handler that is looked up by name.
3. **Vars only tests or dev code reach:** delete one, with its test, only when neither `src/` nor a test of other behaviour needs it. Keep test seams (`reset-…!`, `clear-…!`, `waiting`, `running-…`), REPL tools, IDN spec constants, reference implementations a test compares the fast path with, and test constructors such as `frame/from-vectors`. Never delete a test of the safety stage, an oracle, a walk or a bad value.
4. **Hand-made finite checks:** only where `cue-timing/finite` gives the same result for a value from a file or device. Keep the primitive checks on the per-point paths.

The list of 2 and 3 is `clj -M:callgraph dead`. For 1 and 4, grep your files: `\(or `, `:or \{`, `Double/isFinite`, `Double/isNaN`.

Checks before you reply: kondo on `src test` at `--fail-level warning`; the focused tests of each namespace you touched; `laser-show.or-defaults-test`; the reflection check if you touched a type-hinted directory. Never a full suite. Keep hints as they are.

As-built note: `plans/2026-12-30-deslop-repo/<lane>.md` on your branch: what changed by kind, what you left and why, commits, tests.

## Rules for every review

Read `.opencode/agent/reviewer.md` and `.agents/skills/quality-review/SKILL.md` first. Read-only, on the `deslop-repo/integration` worktree at its HEAD. Look for what the detectors can't find, in the directories your brief names: copied checks, readers or helpers (and copies that disagree, which are bugs); forms nested six or more levels deep that a named helper or `cond` flattens; pass-through fns; public docstrings that restate the name; literals for named values; in tests, assertions that restate the setup and helpers copied between namespaces. The build lanes handle `or` defaults, private fns, dead vars and finite checks: skip those. Report at most the 15 findings most worth doing, each with file:line, the fix, the lines it saves and its risk. Say what you didn't read. Write the report to the path in your brief, outside the repo's tracked files.

## 10. Lanes

| Lane | Branch | Owns (`src/laser_show/` and mirrored tests) |
|---|---|---|
| core | `deslop-repo/core` | `animation/`, `routing/`, `vibes/` |
| timeline | `deslop-repo/timeline` | `timeline/`, `triggers/`, `djlink/`, `rekordbox/` |
| ui | `deslop-repo/ui` | `views/`, `css/`, `subs/`, `subs.clj` |
| io | `deslop-repo/io` | everything else: `events/`, `state/`, `input/`, `idn/`, `output/`, `backend/`, `services/`, `dmx/`, `status/`, `common/`, `profiling/`, `dev/` |
