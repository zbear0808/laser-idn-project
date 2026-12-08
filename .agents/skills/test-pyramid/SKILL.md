---
name: test-pyramid
description: Find tests that run the app's machinery (TestFX, start-test!, dispatch! and flush!, threads, clocks, sockets, temp files, wait-for! polling) to check what a pure fn computes, and src fns whose impurity is a small part of their logic, with deterministic scripts over the call graph and CI's test times; then judge each candidate (convert, shrink to wiring, delete as redundant, keep) by hand or with reviewer agents. Use when the user asks which slow or integration tests should be unit tests, why a suite is slow, where logic is only tested the long way, or for a test-pyramid or redundant-tests review.
---

# Test pyramid

The scripts find candidates; they don't decide. They read clj-kondo's analysis and the var call graph (`scripts/callgraph.clj`), so they see calls, not assertions: every row is a lead to read, and the judging below is what makes it a finding. The pass is read-only: it writes a report, never code.

## 1. Get the times

The `tests`, `impure` and `leads` commands weigh tests by their CI seconds. Without times every test weighs 0 and the order is by name.

```sh
gh run list --workflow build-and-test.yml --branch master --status success --limit 1
gh run download <run> -p 'test-times-*' -D test-results/ci-times
```

`--times test-results/ci-times` reads every `test-times*.tsv` under it (every OS and shard, the unit and dev-mode runs) and keeps each test's slowest. A local run's `test-results/test-times.tsv` is the default.

## 2. Run the scripts

```sh
clj -M:test-pyramid check                                    # config names the tree no longer has: fix scripts/test_pyramid.edn first
clj -M:test-pyramid tests  --times test-results/ci-times     # machinery tests, slow and mostly-pure first
clj -M:test-pyramid leads  --times test-results/ci-times     # pure fns only machinery tests reach
clj -M:test-pyramid impure --times test-results/ci-times     # src fns whose impurity is a small part
clj -M:test-pyramid why 'laser-show.backend.output-runtime/stuck?'   # why a var counts as impure
```

Each takes `--limit n` (20; 0 for all), `--format edn` (one row per line, every field, for agents), and `--all` (adds the don't-flag rows, with their reason). `^:os-specific` tests (on the var or its namespace) are shown by default, with `^:os-specific` in the `mark` column. The same tree and times give the same bytes, so two runs can be diffed. About 15 s each.

**Markers** live in `scripts/test_pyramid.edn`: `:impure` for src (`swap!`, `reset!` and `deref`, unless the fn makes the atom itself; `state.core` reads, the clock, `rand` and `random-uuid`, files, sockets, `Platform/runLater`, `dispatch!`, threads, JavaFX listeners), plus any use of a def that holds an atom or another mutable value (`hidden-state`), and a fn name ending in `!`. `:machinery` is for tests: the UI helpers, `start-test!`, `dispatch!` and `flush!`, the show clock and the output runtime, threads, `Thread/sleep` (`sleep`), timed `deref` and `wait-for!` (`wait`), sockets, files, `with-redefs`. A var is impure if it has a marker or calls an impure src var. A test reaches what it and its test helpers call, and on through src, stopping at the event pipeline, the app and each domain's `handle` (`:reach-stops`), which reach everything. A test with no machinery covers only what it calls and what that calls within two fn calls (`:unit-depth`; a def of data on the way costs none), since a unit test calling a dispatcher doesn't exercise every branch.

## 3. Read the output

- **`tests`**: `score` is seconds × the pure share of what the test reaches (each event type it names after `:event/type` counts as one pure fn: its handler). `machinery` is the test's own markers and its helpers'; `fixtures` the kinds its namespace's fixtures add. `reach p/i` is pure/impure src vars reached. `mark` is `^:os-specific` or `-`. `leads` are the pure fns it reaches that no test calls directly and no machinery-free test covers. A test's seconds are its slowest OS's: an `^:os-specific` test runs on macOS on every push, at about 4× its Linux time, so its `secs` is usually macOS's.
- **`leads`**: the most direct finding. A pure fn that only long tests cover wants its own table test; the long tests then shrink. `score` is lines × the seconds of the tests that reach it, and `slowest` names one.
- **`impure`**: `score` is (lines + 3 × pure callees) / (marker lines + impure callees), times the heaviest marker kind's weight (`random` 0.25, `mutate` 0.5, `deref` 0.75, the rest 1), times 1 + `slow s` / 3 (`:slow-scale`), halved when a test calls the fn directly. So a fn that slow tests reach rises: 3 s of them doubles its score. Marked (`^:os-specific`) tests don't count towards `slow s`, since their time is macOS's and they're a judgement call. `tests` is `direct+pure callees with a test`. `slow s` is the seconds and count of the machinery tests that reach it. `sites` are the first markers as `line:kind:what`.

What the scripts can't see:
- **UI tests reach almost nothing.** A click goes through a view's event map, not a call, so a TestFX test's reach is the few src fns it calls itself, and its events. Its seconds rank it; read it to find the handler, sub or view-model behind each assertion.
- **Timing constants.** A test that waits out a `^:const` delay or a default timeout shows as `sleep` or `wait`, but the fix is a shorter value passed in (shrink), not a pure fn.
- **Dynamic dispatch.** `defmethod` bodies count as their namespace's top-level forms, a protocol call stops at the protocol, and a test that drives a handler through its domain's `handle` reaches nothing past it. `why` shows the path, so check one before trusting it.
- **Derefs.** `deref` marks every `@x`, including a delay or a param's atom: read the site.

## 4. Judge each candidate

Open the test at its file:line and read its assertions, not its name. For each:

1. **Which value does it check?** A handler's new state, a sub's output, a view-model, a parse, an encode, one step of a loop, a message's text.
2. **Which pure fn computes it?** An existing one (the leads, the event's handler, `clj -M:callgraph callees '<test-var>'`), or one to extract. For an extraction, give the pure signature and the thin shell left behind.
3. **Is that fn unit-tested already?** `clj -M:callgraph callers '<ns/var>'` lists its test callers.
4. **The action:**
   - **convert**: the assertions move to a unit test of the pure fn; the long test goes, or keeps one row.
   - **shrink to wiring**: keep one end-to-end check that the parts are connected (the event reaches the handler, the status reaches the card); the table goes to a unit test.
   - **delete as redundant**: a unit test already checks the same rows, and another long test already checks the wiring.
   - **keep**: it checks wiring, threading, timing, a real OS behaviour (clipboard, focus, drag and drop, a socket), or a regression that only shows end to end. Say which.
5. **What would make the new test fail?** Name the change to src that the old test caught and the new one must still catch.

For a src candidate: the pure signature to extract, the shell left behind, the tests that then become unit tests (the `tests` rows whose reach holds it), and whether the pure part has a direct unit test now.

**`^:os-specific` rows** are a judgement call, so they're shown with a mark. Keep what the OS decides. But a gesture's decision inside one (which cell a drag lands in, what a paste accepts, a parse typed into a field) is fair game: move it to a unit test, and keep one short OS check. These tests run on every OS on every push, so a second saved there counts about three times.

**Don't flag** (`--all` shows these with their reason; report, never propose loosening):
- tests that exist to check wiring, threads, timing or OS behaviour: `^:timing`, `^:performance`, the output walk's lifecycle faults, the allocation scorecard, and the part of an `^:os-specific` test that checks real OS behaviour (shortcuts, the clipboard, focus, drag and drop, menus, files, window sizes);
- the safety stage and its tests (AGENTS.md § Safety Stage): `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj` and the vars named in the config;
- the IDN oracles (AGENTS.md § Outside Oracles): `laser-show.idn.reference-test` and the tests that decode with `idn-mock.wire`.

Each finding: file:line, the test var and its CI seconds, the problem, why it matters, the action, the pure fn (existing or to extract), whether a unit test covers it, the seconds it saves, severity High/Med/Low, and *Read* or *Ran*.

## 5. Fan the judging out

For more than a few dozen rows, run it as a lens of the `review-plan` skill: its Setup (with `SLUG` `test-pyramid-review`), its Check the High findings and its Overview, with these changes:

1. Run the commands once with `--format edn --limit 0`, and write the outputs and the times' run id into `OUT/brief-<batch>.md` with this section's rules, committed on the review branch.
2. Split the rows by the files they touch, one `reviewer` agent each, launched together in the background: UI tests (`test/laser_show/ui_test/`, and the views, subs and handlers they reach); threads and timing (`backend/`, `output/`, `idn/`, `services/`, `input/`); the event pipeline and files (`events/`, `state/`, `timeline/`, `vibes/`, `rekordbox/`); impure runtime src; impure app src. Each brief names its rows (a few dozen, by score), its output file (`OUT/0N-<perspective>.md`) and the brief file.
3. Each agent judges its rows as § 4 says, adds the candidates it finds by reading that the scripts missed (with why they missed them), and ends with a table of its top candidates by seconds saved.
4. In the overview, list which findings the scripts ranked high, which they missed and why. A miss a marker would catch is a change to `scripts/test_pyramid.edn`, tested on the fixture (`clj -X:test-pyramid test-pyramid-test/run`).
