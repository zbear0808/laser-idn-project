# Brief: legacy removal survey (2026-12-11)

Shared context for the read-only reviewers that find every piece of legacy and migration code, so a plan can delete all of it.

## Why

The owner, 2026-12-09 (AGENTS.md § No Users Yet): the app has no users, so nothing made by an earlier build has to keep working. That covers saved shows, settings, rig files, bindings, add-ons, LSPS bridges, the bytes a DAC was sent, and what the CDJ network saw. The owner now wants **all** legacy and migration code removed.

## Where

- Worktree: `/Users/zubair/Documents/github/laser-idn-worktrees/legacy-removal`, branch `legacy-removal/plan`, at `origin/master` `2ac2f5d8`. Read everything there, with absolute paths or `git -C <worktree>`, not your starting directory (the main checkout is 276 commits behind).
- Other open work that may overlap. Read it with `git show <branch>:<path>`, and note any item it already plans or edits:
  - `protocols/plan`: `plans/2026-12-09-protocols/` (proposed);
  - `shrink-review/review`: `plans/2026-12-09-shrink-review/` (a review);
  - `timeline-ui/editor-fps`: in flight, editing the timeline editor and subscriptions.
- Output folder: `plans/2026-12-11-legacy-removal/` in that worktree. Your brief names your file.

## What counts as legacy

Code, tests, fixtures or docs that exist only so that something made by an **older build of this app** still works. Examples:
- a migration step, a format or schema version check, an upgrade of an old shape;
- a reader that accepts an old key, an old shape or an old name: `(or (:new x) (:old x))`, a `case` branch for an old type, a renamed keyword's alias, a defaulting of a key that old files lack;
- a compatibility shim, a deprecated alias, a re-export kept for old callers;
- an `api-version` or protocol-version negotiation, kept for add-ons or bridges built against an older API;
- tests and fixtures that pin any of these: old-file fixtures, `legacy_*` tests, migration tests;
- docs, docstrings and plans that describe them, and AGENTS.md or skill lines that require them (for example AGENTS.md's "Defaults" rule names "a migration" as a place a default lives).

What is **not** legacy, so keep it:
- **Outside specs and oracles:** IDN, Pro DJ Link, beat-link's API, the rekordbox stick and XML we only read, ILDA files, `test-resources/idn-reference/`, idn-mock-receiver. Reading another vendor's format, in any of its versions, isn't legacy.
- **The safety stage** (AGENTS.md § Safety Stage). List any legacy item in it, but mark it **needs the owner's yes** and don't propose deleting a safety test outright.
- **Reading current files defensively:** `cue-timing/finite` on a saved number, the open sweep, refusing a corrupt file. Bad input from today's format stays guarded.
- **Defaults for keys today's build writes** but that a hand-made or partial map lacks. Note those separately: they may move to the constructor or `state/domains.clj` rather than be deleted.
- A version field that today's build still writes and reads as a format marker. List it, and say what removing it would change. The owner decides.

Also look for the hard cases:
- a migration that also normalises **current** data, so deleting it changes how today's files load;
- "as-before" tests (`*_as_before*`): are they refactor pins against a copy of old code, or compatibility pins?
- fixtures in `test-resources/` saved by older builds, which current tests load as ordinary input.

## The task

Read your area thoroughly. For each item give:
- `file:line` at `2ac2f5d8`;
- what it is and which old thing it keeps working;
- the action: delete, simplify (say to what), move a default (say where), or keep (say why);
- what depends on it: callers (`clj -M:callgraph callers <ns/var>`), tests, fixtures, docs and plans;
- the risk: does a current code path or a current file need it? Show the evidence;
- whether it's a saved-file, wire or add-on-API path (planning guide tier 2), or the safety stage;
- rough lines removed (src and test separately).

## Rules

- Read-only: the `reviewer` agent rules apply. Write only your report file. Scratch probes go outside the repo. No commits.
- Run at most: kondo on your paths, `clj -M:callgraph callers|callees|why|dead`, or one focused test namespace (`clj -M:mac-arm:test -n <ns>`). Never the full suites, the UI suites, `^:timing` tests, sweeps, benchmarks or the app. Other agents share this machine.
- Mark each claim *Read* or *Ran*.

## Report shape

```markdown
# <Area>: legacy survey
## Summary
3–5 sentences: how much legacy there is, and the hard cases.
## Items
| # | file:line | What it is | Keeps what working | Action | Depends on | Risk | Tier 2 / safety | Lines src/test |
## Hard cases
Each with its evidence, and the question for the owner, if any (context in the owner's terms, 2–4 options, a ★ and why).
## Suggested phases
How to split the deletions into branches that each stay green, and in what order. Name the tests each one runs.
```

Reply with a summary under 3,500 characters (the totals, the hard cases, the owner questions) and the report path.
