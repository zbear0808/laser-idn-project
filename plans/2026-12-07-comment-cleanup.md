# Comment cleanup: no `;` comments except spec values, docstrings on public vars only

**Status:** In progress (2026-12-07, every phase built on `comment-cleanup/p0-tool`; the gate is next)   **Last verified against:** a42821f7
**Depends on:** none   **Supersedes:** tech-debt/13 phase 1 (the section-header gate)   **Related findings:** none

## Start here
**As built (2026-12-07), one agent on one branch.** The tool did the strip in about 30 s, so the lanes in §10 weren't needed:
- The tool is `laser-show.test-support.source-comments` (`test/laser_show/test_support/source_comments.clj`). `clj -M:strip-comments [--check] [paths]` runs it, using rewrite-clj 1.1.49, which is also on `:test`, `:test-all` and `:test-timing` for the gate. It is a namespace rather than `scripts/strip_comments.clj` because the gate test shares its parser.
- The gate is `laser-show.comments-test` (§8): the §7 table as examples, plus four repo-wide checks.
- The strip touched 543 files and deleted about 20,700 lines. Every rewritten file reads as the same code (the tool's `same-code?`), and `--check` finds nothing.
- The spec citations kept are in `idn/stream.clj`, `idn/hello.clj`, `idn/driver.clj` and `events/handlers/input_mapper.clj`: the IDN-Stream and IDN-Hello sections, and MIDI 1.0's Channel Mode Messages. Two spec docstrings on private defs (`hello.clj`'s struct sizes) became citation comments.
- `common/util.clj`'s dead `#_` form is deleted, and `->map`'s docstring moved to where `doc` sees it.
- The plan differed from what was built in these ways:
  - The tool is a namespace, not `scripts/strip_comments.clj`.
  - `temporary` isn't in the excuse regex, because "temporary file" is legitimate.
  - Planning-guide rule 11 and `plan_links.clj` stay, because about 200 plan links remain in public docstrings.
  - §7's "a section header goes" is relaxed: a header over a block of spec constants may cite their section, which matches the owner's first ask ("comments that mention the exact parts of the documentation it implements").
- Review round 1 (2026-12-07) found these, now fixed:
  - Private vars' `:doc` metadata (36) now goes too.
  - `same-code?` now compares metadata and tells vectors from lists.
  - A kept citation can't hold excuse text.
  - A `\(` character literal isn't joined to the next line.
  - A blank line just inside a bracket goes.
  - `dev/cljfx/dev/help.clj`'s provenance is a comment by its dependency in `deps.edn`.
- The rules changed: `AGENTS.md` Comments, `deslop` items 1, 2 and Keep, `clojure-practice` §4, and the CI step "Excuse comments cite a plan" is deleted.

Next is the gate: the unit suite locally, then the unit, UI and dev-mode suites in CI on the branch, then the land (the `integrate` skill). After the land, delete this plan (rule 11). The code links to it point at AGENTS.md instead.

The original plan follows.

The owner wants every `;` comment gone from the Clojure code (src, test, dev), reasons included. One kind stays: a comment on a magic number or value that comes from a spec, saying where in the spec (e.g. `;; IDN-Stream §2.1: Total Size SHALL be 0x0008..0xFF00`). Docstrings stay on public vars only, and private ones lose theirs. `(comment …)` blocks stay in `dev/user.clj` only. No comment or docstring ever talks about a workaround: that invites the next agent to add another one. The owner answered every question on 2026-12-07 (§11). Next is phase 0: the tool and the gate.

This changes no behaviour. Every phase proves it: each file's forms, read with the Clojure reader, are equal before and after, once private docstrings and the deleted `(comment …)` blocks are set aside (§7). Behaviour-wise that makes this tier 0, but it is a plan because it touches every file, changes repo rules, and runs as several lanes.

## 1. Current behaviour (file:line)
Counts at a42821f7 (grep, approximate):

| Where | Files | Full-line `;` comments | Trailing `;` comments | Docstrings |
|---|---|---|---|---|
| `src/` | 292 | 2,864 | ~220 | ~4,130 fn + 292 ns; ~2,170 on private vars |
| `test/` | 306 | 2,733 | ~100 | ~1,660 on private vars |
| `dev/` | 7 | 70 | few | ~23 on private vars |
| `.agents/skills/**/*.clj` | 4 | 84 | | |

The biggest in `src/`: views 943, events 435, css 289, animation 281, timeline 146, idn 117, subs.clj 100, input 100, state 98.

What depends on comments today:
- `AGENTS.md:70`: the Comments rule ("say why, not what"; a workaround cites a plan or finding id).
- `.github/workflows/build-and-test.yml:80-97`: CI step "Excuse comments cite a plan". It greps `src/` for TODO/FIXME/XXX/HACK/workaround/for now comments that cite no plan id.
- `.agents/skills/deslop/SKILL.md:18,37`: deslop deletes what-comments and keeps why-comments and plan ids.
- `.agents/rules/planning-guide.md:45` (rule 11) and `.agents/skills/next-plan/plan_links.clj`: code links to plans (`;; (plans/…@sha §n)`), about 31 of them in `src/`. `test/laser_show/docs_test.clj:9` fails when one points at a deleted plan.
- Spec citations worth keeping are mostly in `src/laser_show/idn/` (e.g. `idn/stream.clj:18-121`: `;; Chunk Types (Section 2.1)`, `;; Per spec Section 2.2: …`), with a few in `output/` (LSPS) and `rekordbox/`.
- Code that is not a `;` comment but sits nearby: two rich `(comment …)` blocks (`dev/user.clj:378`, `src/laser_show/animation/modulation_diagnostics.clj:150`), one dead `#_` form (`src/laser_show/common/util.clj:141`), and the linter directives `#_{:clojure-lsp/ignore …}` (`src/laser_show/state/domains.clj:36`) and `#_:clj-kondo/ignore`. The directives are not comments and stay.

## 2. Root cause
The rule asks for why-comments only, but nothing enforces it except the excuse-comment grep. So old files kept their density, and agents copy the density of the file they edit. A judgement rule ("say why") can't be checked. A mechanical one ("no comments except a spec citation") can be.

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| `test/laser_show/css/colour_literals_test.clj:63-112`: scans `src/` text, telling comments, strings, `#_` and `(comment …)` apart | Its approach becomes the gate test's |
| `test/laser_show/docs_test.clj:9` plan-link check | Code links to plans are comments, so they all go. The check then covers docs only |
| CI step `build-and-test.yml:80` | Deleted. The gate tests cover comments, and `no-workaround-text` covers docstrings |
| `deslop` skill | Its comment rule becomes "delete every comment, except a spec citation" |

## 4. Changes per namespace
- **NEW** `scripts/strip_comments.clj`: run with `clj -Sdeps '{:deps {rewrite-clj/rewrite-clj {:mvn/version "<pin>"}}}' -M scripts/strip_comments.clj [--check] <paths…>`. It walks each file with rewrite-clj and does three things:
  1. It removes `:comment` nodes unless they match the keep rule (§7). A removed full-line comment takes its line with it. A removed trailing comment takes the whitespace before it. Runs of blank lines collapse to one.
  2. It removes the docstring from every private var: `defn-`, `defmacro`, `def`, `defmulti` or `defn` with `^:private` or `{:private true}`. That covers both the `(defn- f "doc" [x] …)` position and `(def ^:private x "doc" v)`. Public vars and `ns` docstrings stay.
  3. It removes top-level `(comment …)` forms in every file except `dev/user.clj`.

  Then it reads the old and new text with `clojure.core/read` (comments discarded), applies steps 2 and 3 to the old forms, and fails the file if the forms differ. `--check` only reports. The tool is a script rather than a deps alias because it runs once. Justification for NEW: no namespace edits source today.
- **NEW** `test/laser_show/comments_test.clj`: `comments-test/only-spec-citations` fails on any `;` comment in `src/`, `test/` or `dev/` that doesn't match the keep rule. `comments-test/no-private-docstrings` fails on a docstring on a private var. `comments-test/comment-blocks-only-in-user` fails on a `(comment …)` form outside `dev/user.clj`. `comments-test/no-workaround-text` fails on a public docstring that matches `workaround|for now|TODO|FIXME|XXX|HACK|temporary` (case-insensitive). The lanes rewrite or drop those sentences; the stripper doesn't touch public docstrings. Each prints `file:line` and the text.
- Every `src/` file (phase 1) and every `test/` and `dev/` file (phase 2) gets its comments and private docstrings stripped. Exclusions: `test/laser_show/idn/reference_test.clj`, whose literals and notes come from outside the repo (AGENTS.md "Outside oracles"); it keeps its comments.
- The safety-stage files (`animation/safety.clj` 11 lines, `events/safety_guard.clj` 3, `idn/frame_rules.clj` 0) lose comments only. AGENTS.md calls refactors that leave the safety assertions alone free. The reader-equality check proves nothing else moved, and no `Safety-reviewed:` trailer is needed.
- Docs (phase 3): `AGENTS.md:70` Comments bullet, `deslop/SKILL.md:18,37`, `planning-guide.md:45` (no more code links to plans), and `plan_links.clj` (deleted if no code links remain). The `build-and-test.yml:80-97` step is deleted.

## 5. State placement
None. No app state, saved file or wire byte changes.

## 6. Events and effects
None.

## 7. Data examples and invariants
**Keep rule** (owner, Q3): a comment stays only if it sits on a magic number or value that comes from a spec and says where it comes from. Mechanically, it must contain a source name from this list: `IDN-Stream`, `IDN-Hello`, `ILDA`, `ISP-DB25`, `LSPS v1`, `Pro DJ Link`, `rekordbox`. It must also contain a section mark (`§n` or `Section n`). The test can't check that a value is on that line, so lanes delete a spec comment that heads a section or describes code rather than a value. Our own protocol, LSPS v1, is a spec that lives in `docs/OUTPUT_DRIVERS.md` §3. Its values may cite it there.

| Input | Output |
|---|---|
| `;; Chunk Types (Section 2.1)` heading the chunk-type constants in `idn/stream.clj` | removed (a section header) |
| `;; Per spec Section 2.1: Total Size "SHALL be in range 0x0008 to 0xFF00".` on the max-size constant | rewritten as `;; IDN-Stream §2.1: Total Size SHALL be 0x0008..0xFF00`, kept |
| `(def ^:const TAG_COLOR_RED (color-tag 638)) ; 0x527E` | `… ; ISP-DB25 §3.4.10: red 638 nm` (the 638 is the spec value, so it gets cited; the hex is derivable and goes) |
| `(defn- helper "Does a thing." [x] …)` | `(defn- helper [x] …)` |
| `(defn ^:private helper "Does a thing." [x] …)` | `(defn ^:private helper [x] …)` |
| `(defn public-fn "Does a thing." [x] …)` | unchanged |
| `(comment (start-test!))` in `animation/modulation_diagnostics.clj` | removed |
| `(comment …)` in `dev/user.clj` | unchanged, and its `;` comments go |
| `;; The rig strip and its inspector (plans/2026-11-19-zones/04 §6): setters,` | line removed |
| `(foo) ; X, 16-bit` inside a vector literal | `(foo)` with the closing brackets unchanged |
| `"a ; inside a string"` | unchanged (a string, not a comment) |
| `#_:clj-kondo/ignore` / `#_{:clojure-lsp/ignore …}` | unchanged (directives) |

Invariants:
1. For every file, `(read-all old) = (read-all new)`, where `read-all` reads every form with `*read-eval*` false and the file's own reader conditionals.
2. kondo (`--fail-level warning`) and the reflection check stay green, with no change to `test-resources/reflection-baseline.edn` (it counts per file, not per line).
3. No line in a stripped file holds only whitespace left behind, and the file has no two blank lines in a row.
4. Public vars and `ns` forms keep their docstrings. No private var has one.
5. No comment or docstring mentions a workaround, a TODO or a temporary fix (Q4).

Cost: plans cite `file:line`, and those line numbers go stale where comments are deleted. Open plans get re-verified when they're next worked, as rule "Last verified against" already expects.

## 8. Tests (named test vars + fixtures)
- **NEW** `laser-show.comments-test/only-spec-citations`, `…/no-private-docstrings`, `…/comment-blocks-only-in-user`, `…/no-workaround-text`: the gate. It is red on master until phase 2 lands, so it lands with phase 2, and phase 1 runs it scoped to `src/`.
- **NEW** `laser-show.comments-test/keep-rule-examples`: the §7 table as data, run through the tool's strip fn.
- **NEW** `scripts/strip_comments.clj --check` on fixture files `test-resources/strip-comments/*.clj` (trailing comment in a vector, `;` in a string, `#_` directive, reader conditional, `defn-` with docstring and attr-map, `^:private` def with docstring, multi-arity `defn-` with docstring), with expected outputs beside them.
- Unchanged and must stay green: the full unit suite, the headless UI suite (in CI on the branch), kondo, reflection, `laser-show.docs-test`, `laser-show.css.colour-literals-test`, `laser-show.events.routing-contract-test`.

## 9. Out of scope / alternatives considered
- Trimming public docstrings: not asked for.
- Markdown, CSS, shell, YAML and `deps.edn`/`*.edn` comments: not Clojure code. The EDN fixtures' comments are test data in places.
- Deleting by hand or by regex: rejected. A regex can't tell `;` in a string or a char literal (`\;`) from a comment. rewrite-clj can, and the reader check catches the rest.
- Replace or refactor (rule 12): refactor in place. Only comment nodes change, and invariant 1 proves it.

## 10. Lanes and merge order
Phase 0 builds the tool on its own, and the lanes start once its fixture tests pass. The tool does the deleting, so each lane's work is reviewing its diff: fixing blank-line leftovers and rewriting the few spec comments it keeps into the citation form.

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| p0 | `comment-cleanup/p0-tool` | `scripts/strip_comments.clj`, `test-resources/strip-comments/`, `test/laser_show/comments_test.clj` | `comments-test/keep-rule-examples`, the fixtures | n/a |
| p1-views | `comment-cleanup/p1-views` | `src/laser_show/views/`, `css/`, `subs.clj` | kondo on its files, reader check | p0 |
| p1-events | `comment-cleanup/p1-events` | `events/`, `state/`, `app.clj`, `input/`, `rekordbox/`, `djlink/`, `triggers/`, `common/`, `dev*/`, `profiling/`, `experiments/` | kondo, reader check, `-n laser-show.events.routing-contract-test` | p0 |
| p1-engine | `comment-cleanup/p1-engine` | `idn/`, `output/`, `backend/`, `services/`, `animation/`, `routing/`, `timeline/`, `vibes/` (keeps the spec citations) | kondo, reflection, reader check, `idn` test namespaces | p0 |
| p2-tests | `comment-cleanup/p2-tests` | `test/`, `dev/`, `.agents/skills/**/*.clj`; turns on the gate | `comments-test` | p1-* |
| p3-rules | `comment-cleanup/p3-rules` | `AGENTS.md`, `deslop`, planning guide rule 11, `plan_links.clj`, CI step | `laser-show.docs-test` | p2 |

One integrator merges them, runs the unit and UI suites in CI on the merged branch, and lands it (the `integrate` skill).

## 11. Questions for the owner
Answered 2026-12-07:
- **Q1 Docstrings:** on public vars only. Every private var loses its docstring.
- **Q2 A comment that holds a reason:** deleted too.
- **Q3 Exceptions:** only a comment on a magic number or value that comes from a spec, citing where (§7 keep rule).
- **Q5 Tests and dev code:** the same rules. `idn/reference_test.clj` is an outside oracle and is left alone.
- **Q6 `(comment …)` blocks:** kept in `dev/user.clj`, deleted everywhere else. The dead `#_` form at `common/util.clj:141` is deleted too.
- **Q4 Notes about temporary fixes:** never in the code, neither as a comment nor in a docstring. A note like that invites the next agent to write another workaround. If a workaround is tracked at all, the plan that tracks it names the `file:line`. Phase 3 rewrites `AGENTS.md:70` to say so. It also deletes the CI step `build-and-test.yml:80-97` and the plan-id carve-out in `deslop/SKILL.md:37`.
