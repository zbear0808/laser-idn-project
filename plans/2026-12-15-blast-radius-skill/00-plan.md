# Blast-radius skill

**Status:** Proposed (2026-12-15)   **Last verified against:** 6f7df0f4
**Depends on:** none   **Supersedes:** none   **Related findings:** plans/2026-12-07-consolidation-review/11-call-graph-tooling.md §3 (the fulcrologic blast-radius row)

## Start here

A plan to port pstack's `blast-radius` skill (cursor/plugins, `pstack/skills/blast-radius/SKILL.md`) into `.agents/skills/blast-radius/`. Nothing is built yet. Next is the owner's answers to § 11, then phase P1.

The skill asks one question no skill here asks: what does this change break outside its diff, and which one fact is it safe because of? It then proves that fact by running real code. The other review skills read the diff (correctness, structure, slop) or the tree (areas, lenses). This one reads what the diff reaches.

**Tier.** Tier 1 by the planning guide: the change is a skill file, an index line in `AGENTS.md` and one sentence in the `integrate` skill, none of them on a tier-2 path, and no `src/` change. It is written in the template because the brief asks for six decisions and a worked example; § 5 and § 6 are n/a.

**Read first:** pstack's skill (49 lines, quoted in § 1.1), § 3 (what it leans on), § 7.3 (the worked example on 983b488e), § 11 (the questions).

## 1. Current behaviour

### 1.1 What pstack's skill says

`blast-radius` (frontmatter `disable-model-invocation: true`) has five steps and a five-rung ladder:
1. Read the change, including the part the diff doesn't spell out.
2. Find the one fact it is safe because of. Spend the time there.
3. Look where grep stops: library source at its pinned version, when things run (teardown, microtasks), and data a symbol search misses (JSON, DB columns, wire formats, flags, code three hops down).
4. Be honest about each risk: its chance, its cost, a real `file:line`. Cleared items go in their own list.
5. Prove the one fact with a script or test that runs the real code, and paste what happened.
6. For a wide change, run it as an `arena` (several models, merged).

The ladder: said so → pointed at the line → walked the failure → ran it → reproduced in the running app. The report has five parts: what it does, the one fact and its rung, risks, cleared, and before you merge. It is written through `unslop`.

It leans on four Cursor skills: `how` (one read-only `generalPurpose` subagent explains a subsystem), `why` (answer from commits and PRs, not the code), `arena` (N candidate artifacts, a cross-vendor judge, pick a base, graft the rest) and `unslop` (33 numbered prose rules).

### 1.2 What this repo has

| Skill or agent (file:line) | Reads | Asks |
|---|---|---|
| `reviewer` agent's code-review list (`.opencode/agent/reviewer.md:70`) | a diff or area | bad saved values on a per-tick path, `number?` guards, what each new assertion would catch, New/Open/undo on new state, `wait-for!` |
| `quality-review` (`.agents/skills/quality-review/SKILL.md:6`) | a branch's diff | will the next change be easier or harder: 1,000-line files, copies, `or` defaults, decide-and-act |
| `deslop` (`.agents/skills/deslop/SKILL.md:12`) | the branch's own lines | slop to remove, no behaviour change |
| `review-plan` (`.agents/skills/review-plan/SKILL.md:6`) | the tree, by area or lens | an improvement plan |
| `architecture-review` (`.agents/skills/architecture-review/SKILL.md:6`) | the tree, by churn | deep and shallow modules |
| `test-pyramid` (`.agents/skills/test-pyramid/SKILL.md:6`) | tests and the call graph | which machinery tests check pure values |
| `clojure-practice` § 1 (`.agents/skills/clojure-practice/SKILL.md:10`) | a bug | a red loop first, then hypotheses |
| `integrate` (`.agents/skills/integrate/SKILL.md:26`) | the merged tree | reviewers by area plus one `quality-review` across the diff, then the gate |

None of them asks what the diff reaches outside itself. The reviewer's list checks the lines changed. The integrator's gate runs every suite, and that catches what a test covers. Nothing hunts for the coupling no test covers and no symbol search finds, and nothing states a safety fact and proves it.

## 2. Root cause

The repo's review skills were ported from cursor/plugins one at a time (`deslop`, `quality-review`), and `blast-radius` hasn't been ported yet. Its Cursor-only parts (subagent types, `arena`, `unslop`, `.cursor/` paths, user-only invocation) are why it can't be copied as it stands.

## 3. Reuse / extend

### 3.1 Tools the skill runs

Each was run on this tree at 6f7df0f4 unless marked.

| Existing thing (file:line) | How the skill uses it |
|---|---|
| `scripts/callgraph.clj:309` `neighbours`, via `clj -M:callgraph callers '<ns/var>' --depth 2` | Who reaches a changed var, src and test, with distance and `file:line`. Edges are calls, refs (`fx/sub-ctx context subs/bpm` shows up as a ref: `callers 'laser-show.subs/bpm'` lists `views.toolbar/bpm-display` at `src/laser_show/views/toolbar.clj:163`) and quoted symbols (`requiring-resolve`). 14 s per run here, measured. |
| `scripts/callgraph.clj:236` `why`, via `clj -M:callgraph why '<ns/var>'` | Whether the var is live, and the path from which root (`:main`, `:app`, `:dev`, `:test`). |
| `clj -M:callgraph callees '<ns/var>' --depth 2` | What the changed fn now reaches, for a diff that adds a call. |
| `clj -M:callgraph graph --out target/callgraph`, then `--graph target/callgraph/callgraph.edn` on each later command (`scripts/callgraph.clj:3`) | One kondo run for a session of several lookups. |
| `test-results/test-times.tsv` (written by every local run; CI's are the `test-times-*` artifacts, test-pyramid § 1) | Joined with the test rows of `callers`, it picks the cheapest test var that reaches the changed var: the before-you-merge check. |
| `clj -M:test-pyramid why '<ns/var>'` (`.agents/skills/test-pyramid/SKILL.md:28`) | Why a var counts as impure: a quick way to see that a "pure" change now reaches an atom, a thread or a file. Optional. |
| `.github/workflows/commit-trailers.yml:44` (`oracle=`) and `:46` (`safety=`, plus the `shared` hunk patterns below it) | The exact list of safety-stage and oracle files. The skill quotes the file, not a copy of the regex. |
| `git log -L :<fn>:<file>`, `git log -S'<text>'`, commit bodies' `Red:` lines, `plans/…@<sha>` links (planning guide rule 11) | The why step (§ 9, Q4): who made the code this shape, and what it was pinned by. |
| app-repl's one-shot probe, `clj -M:<platform>:dev:test-ui-headless:probe <script>` (`.agents/skills/app-repl/SKILL.md:61`) | Rung 5 when agents share a worktree, and rung 4 for code that needs the mounted app. |
| `laser-show.output-watch/watch!` (`dev/laser_show/output_watch.clj`, app-repl § Watch) | Rung 4 or 5 for a change on the output path: what reaches the wire, on loopback. |
| `clj -M:<platform>:test -n <ns>` or `clj -M:<platform>:test <name>` | Rung 4: one focused namespace or test. |
| `clj -M:kondo --lint <paths> --config '{:output {:format :edn} :analysis {:keywords true}}'` | Auto-resolved keywords (`::driver/addon`), which `rg ':laser-show.output.driver/addon'` misses. Run here on `src/laser_show/output`: 5 s, and it found all 5 uses of `::driver/addon` with `:ns laser-show.output.driver` resolved (`addons.clj:201, 296, 389, 396`, `driver.clj:141`). |

A plain `clj -M:<platform> <script>.clj` probe works for a pure namespace, but `laser-show.state.persistent` loads cljfx (its reflection warning prints), whose JavaFX thread keeps the JVM alive: the probe in § 7.3 hung twice past 300 s until it ended with `(System/exit 0)`, after which it ran in 3 s. The skill says so.

### 3.2 Skills it hands off to, never copies

- `reviewer` agent: the skill runs inside it (read-only, scratch outside the repo), and its code-review list still applies to the diff's own lines.
- `app-repl`, `plorer`: rungs 4 and 5; never the owner's REPL, never `start!`.
- `clojure-practice` § 1: when the proof step finds a real bug, the fix follows that loop (red first).
- `targeted-ui-testing`: which UI test proves a UI fact; the contact sheet for a frame change.
- `quality-review`, `deslop`: structure and slop findings the skill sees on the way are passed to them, not reported here.

## 4. Changes per file

- `.agents/skills/blast-radius/SKILL.md` (**NEW**): the skill, about 120 lines: § 7.1's frontmatter, the rules, the steps, the checklist (§ 7.2), the commands (§ 3.1), the ladder with this repo's rungs, the two-seat run for wide diffs (§ 7.5) and the report (§ 7.4). No script (Q5).
- `AGENTS.md` § Skills and Commands (existing, `AGENTS.md:169-180`): one line after `quality-review`: "`blast-radius` (also `/blast-radius`): what a diff breaks beyond its lines, the one fact it is safe because of, proved by running code." Every skill folder has a line there today (11 of 11), so the new one gets one.
- `.opencode/commands/blast-radius.md` (**NEW**, with Q1 ★): three lines, as `.opencode/commands/review-plan.md` is: load the skill and follow it, with `$ARGUMENTS` as the target.
- `.agents/skills/integrate/SKILL.md:26` (existing, with Q2 ★): one sentence after the reviewers: "A diff that touches a tier-2 path (the blast-radius skill's list) also gets one `reviewer` running the `blast-radius` skill across it."

What checks the new files (all exist; nothing new is needed):
- `laser-show.docs-test` reads every `.agents/**/*.md` and `.opencode/commands/*.md` (`test/laser_show/docs_test.clj:41-47`): `instruction-paths-exist` (each backticked path must exist, `file:line` suffixes stripped), `instruction-aliases-are-in-deps-edn` (each `clj -M:…` alias), `prose-names-resolve` (each backticked `laser-show.x/name`). So the skill cites stable paths and names only; the worked example with its line numbers lives in this plan, not in the skill.
- CI's `docs` job (`.github/workflows/commit-trailers.yml:111`) runs the docs test on docs-only pushes, which build-and-test ignores.
- `laser-show.comments-test` covers Clojure files under `.agents/skills` (`test/laser_show/test_support/source_comments.clj:16`). With no script it has nothing new to read.
- `/doc-audit` step 2.2 reads every `SKILL.md` for contradictions (`.opencode/commands/doc-audit.md`); its step 2.1 checks the Key Directories table, not the skills list, so nothing checks the AGENTS.md line but review.

## 5. State placement

n/a: the skill changes no app state; it reads the code and runs probes in scratch.

## 6. Events and effects

n/a: no event or effect is added. The checklist (§ 7.2) tells the agent how to find the ones a diff reaches.

## 7. Data examples and invariants

### 7.1 Frontmatter

```markdown
---
name: blast-radius
description: Find what a change breaks outside its diff - event keys the pipeline's wrappers and the show lock list, paths in domains/document-paths, registries, add-ons, wire formats, threads, the safety stage and the oracles - then name the one fact it is safe because of and prove it by running real code (a focused test, a REPL eval or one-shot probe, output-watch on loopback). Read-only. Use for "blast radius of X", "what could this break", a small diff you don't trust, or a diff on a tier-2 path before it lands.
---
```

No `disable-model-invocation`: no skill here has it (`rg disable-model-invocation .agents` finds nothing), and Q2 needs `integrate` to call the skill. The voice follows `deslop` and `quality-review`: an "Adapted from cursor/plugins `blast-radius`" line, imperative steps, AGENTS.md cited by section.

### 7.2 Where grep stops: the checklist the skill carries

Each row: the diff touches → what `rg <symbol>` and `callers` won't show → how to find it. All verified at 6f7df0f4. The skill carries the rows with paths and var names; the line numbers here are for the plan's reader.

| The diff touches | What grep and the call graph miss | Find it with |
|---|---|---|
| an event key (`:<domain>/<name>`) | The router dispatches on the key's namespace as a string (`events/handlers.clj:43-44`), so a new domain needs a `case` row. Membership sets keyed by event type: `history-excluded-events`, `gesture-begin-events`, `event-descriptions` (`events/handlers/history.clj:182, 199, 205`), `blocked-events` and `safety-edits` in the show lock (`events/show_lock.clj:15, 80`), `live-event-types` (`events/live_edits.clj:11`), `learn-starts` (`events/core.clj:715`). The wrappers of `inner-pipeline` and `handle-event-pipeline` (`events/core.clj:729, 740`) see every event. Saved trigger-map actions are `{:type …}` maps, not event keys (`state/domains.clj:255`). | `rg -n '<key>'` in `src test resources test-resources`, then read each set above for whether the key belongs |
| an effect key | The effects map (`events/core.clj:817`), its thread in `docs/CLJFX_STATE_MANAGEMENT.md` § The event pipeline, its payload and reply in its `effect-…` fn, and `core-test/effects-and-co-effects-are-shared-maps-test` (`test/laser_show/events/core_test.clj:42`), which lists every key | `rg` the key in those three |
| a state path | Saved, rig, undo and machine membership all come from one table, `domains/document-paths` (`state/domains.clj:492`), read by `persistent-state-mapping` (`state/persistent.clj:47`), `rig-paths` (`state/rig_file.clj:17`) and `machine-settings` (`state/persistent.clj:344`). Middleware decides by comparing paths, not by event: `wrap-rig-autosave` (`events/handlers/rig_autosave.clj:34`), `wrap-settings-autosave` (`events/handlers/settings_autosave.clj:21`), `wrap-output-sync` (`events/handlers/output_sync.clj:18`, through `output-runtime/wanted`). A key read by destructuring (`{:keys [bpm]}`) has no `:bpm` for rg to find. | `rg -n ':<key>\b\|\b<key>\b'` (both forms); read `document-paths`' row for the path |
| a registry or an id in one | Effects register by id at load (`animation/effects.clj:25, 57`), modulators and compilers (`animation/modulator_registry.clj:44, 140`), drivers (`output/driver.clj:33, 106`), add-on drivers by symbol through `find-var` (`output/addons.clj:176-188`), dialogs (`views/root.clj:166`), input handlers (`input/router.clj:13`), state domains (`state/core.clj:139`, `defstate`). Saved shows and shipped examples name effect and preset ids as keywords: `resources/default-show/`, `resources/examples/`, `test-resources/recorded-shows/*.edn` | `rg` the id in `resources test-resources src`; `callers` on the registering fn |
| a subscription | Covered by the call graph (a view's `fx/sub-ctx` is a ref edge). What it misses is the state path the sub reads (row above). | `clj -M:callgraph callers` |
| a saved file's shape | Tier-2 group 1. Goldens: `test-resources/recorded-shows/`; the open sweep's fixture `replay-show.edn` (`laser-show.services.open-sweep-test`); `laser-show.state.persistent-test`. The rekordbox files are read only (`test-resources/rekordbox/`). | the goldens and their tests by name |
| a wire format | Tier-2 group 2: IDN (`idn/stream.clj`, `idn/hello.clj`), LSPS v1 (`output/lsps.clj`; `docs/OUTPUT_DRIVERS.md` § 3), Pro DJ Link through beat-link (`input/djlink.clj`), Art-Net and sACN (`dmx/`). `^:const` values compile into their callers. Another program reads the bytes: the IDN oracles and the idn-mock-receiver pin, `docs/OUTPUT_DRIVERS.md` § 3.5's Python receiver. | `output-watch/watch!`; `laser-show.idn.reference-test`; the format's own tests |
| the add-on API | Tier-2 group 3: `output/api.clj` is the only namespace an add-on may require, and `scripts/callgraph.edn` names it in `:api-namespaces`, so every public var there is a root. The test add-ons in `test-resources/addons/` (`sample`, `udp`, `broken`, `taken-id`, `read-eval`, `windows-only`, `bundles-clojure`) are code outside `src/` that calls it. | `rg` in `test-resources/addons`; `callers` (the call graph reads that folder as test) |
| threads and timing | Tier-2 group 4 for the engines. Who runs it: the show clock at 60 Hz (`services/show_clock.clj:37`; `run-clock` at `:302` calls `tick!` through its var), a streaming thread per projector (`backend/streaming_engine.clj:491`), `events.effects.async/submit!` (`events/effects/async.clj:61`), the one timer pool (`events/effects/timers.clj:32`), the recovery writer (`state/recovery_store.clj`, `MIN_PRIORITY`), the input store faders read each tick (`input/store.clj:38`), `show-time/!runtime` (`animation/show_time.clj:42`), the output runtime's registry (`backend/output_runtime.clj:51`). A `def` built from fn values keeps the old fn (`clojure-practice` § 2). | `docs/CLJFX_STATE_MANAGEMENT.md`'s effect table for the effect's thread; the output walk (`laser-show.backend.output-runtime-walk-test`) for lifecycle |
| the safety stage | Tier-2 group 5, ask first: the files and hunks `.github/workflows/commit-trailers.yml:46` lists, plus the show lock (`events/show_lock.clj`), BLACKOUT (`wrap-blackout`, `events/handlers/timing.clj:79`) and the kill latch (`backend/dark_latch.clj`). The skill reads and models them; a risk there is reported, never fixed in the skill's run. | read; the safety tests by name |
| outside oracles | `test-resources/idn-reference/`, `test-resources/ilda-files/`, `laser-show.idn.reference-test`, the idn-mock-receiver pin in `deps.edn` (`commit-trailers.yml:44`). A failing oracle is reported, never moved. | read |
| lint and baselines | kondo's `:consistent-alias` (`.clj-kondo/config.edn:32`), `:discouraged-var` (`:130`), `:ns-groups` (`:160`) and hooks (`.clj-kondo/hooks/`); per-file counts in `test-resources/reflection-baseline.edn`, `or-default-baseline.edn` and `colour-literal-baseline.edn`, which fail when code moves between files; the call graph's `:keep`, `:keep-public` and `:staged` (`scripts/callgraph.edn`) | kondo on the touched paths; `rg` the file in the baselines |
| TestFX ids | 32 `:id (str "…" …)` sites build ids at run time (`views/toolbar.clj:202` `beat-square-`), so `rg '#beat-square-3'` finds the test but not the view | `rg ':id \(str "<prefix>'` |
| auto-resolved keywords | `::driver/addon` is `:laser-show.output.driver/addon` (`output/addons.clj:179`); 54 `::alias/name` and 249 `::name` sites in `src` | kondo's keyword analysis (§ 3.1) |
| code another lane is adding | A caller that lands on master after the branch forked. § 7.3: `recovery-store/write-copy!` became a second caller of `write-project!` 19 minutes after the fix, from another lane. | run `callers` on the merged tree (`integrate` merges master in first) |

Tier-2 group gaps found on the way: `dmx/` (Art-Net and sACN codecs) and the timecode inputs (`input/ltc.clj`, `input/mtc.clj`) are wire formats the planning guide's tier-2 list doesn't name. The skill lists them in the checklist; changing the guide is a separate decision (§ 9).

### 7.3 Worked example: 983b488e

`983b488e fix(persistent): a show holding a NaN saves: the read-back counts a NaN equal to a NaN` (2026-12-14), tier-2 group 1 (`state/persistent.clj`). The report as the skill would write it:

> **What it does.** `write-project!` (`src/laser_show/state/persistent.clj:453`) writes a staged zip, reads it back, and refuses the save unless the two are equal. A show holding `##NaN` never read back equal, since `(= ##NaN ##NaN)` is false, so every save of it was refused and the old file kept. The fix compares `(comparable files)` with `(comparable read-back)`, which `postwalk`s each and puts the keyword `::nan` where a Double NaN was (`nan?`, `:445`; `comparable`, `:449`). Beyond the diff: `write-project!` has two src callers, `effect-save-project` (`events/core.clj:205`, the `:project/save` effect, inline on the event thread per `docs/CLJFX_STATE_MANAGEMENT.md:43`) and `recovery-store/write-copy!` (`state/recovery_store.clj:71`, the recovery writer thread), from `clj -M:callgraph callers 'laser-show.state.persistent/write-project!' --depth 1`.
>
> **Why it was this shape.** The read-back came in with 0c28982f ("replace a saved file once it reads back", 2026-11-23), before AGENTS.md's Bad values rule (c8e1814c, 2026-12-04) said a saved number can be NaN. b598d5d9 pinned "a read-back that differs refuses" 32 s before the fix, as the planning guide asks.
>
> **The one fact it is safe because of.** `comparable` changes only Double NaNs, to a keyword nothing else makes, so a read-back that differs in anything but NaN-for-NaN still refuses the save. **Rung 4, ran it.** The probe (`~/scratch/blast-radius/probe_nan_readback.clj`, at 6f7df0f4, `clj -M:mac-arm <probe>`) printed:
> ```
> NaN vs NaN                       same? true
> NaN vs 1.0                       same? false
> 1.0 vs NaN                       same? false
> NaN vs nil                       same? false
> Float NaN vs Double NaN          same? false
> the ::nan keyword vs NaN         same? true
> two NaN keys, values swapped     same? false
> write-project! with [:timing :bpm] ##NaN => {:saved? true}
> read back bpm => ##NaN
> ```
> and `clj -M:mac-arm:test -n laser-show.state.persistent-test` ran 53 tests, 393 assertions, 0 failures; its `a-read-back-that-differs-refuses-test` (`test/laser_show/state/persistent_test.clj:1083`) pins "a NaN that reads back as 0.0" as refused. Rung 5 wasn't tried: File → Save calls the same fn through `:project/save`, so the running app would add only the notice's wiring.
>
> **Risks.**
> 1. Cost on the event thread: Save now walks the show twice more, inline on the event thread (`events/core.clj:205`). Likely: every save. Bad: low; the EDN read-back already walks the same data. *Unverified*: no timing taken. Check: time `write-project!` on the largest shipped example show before and after, if a show grows past a few MB.
>
> **Cleared.**
> - A false accept through the keyword: `[:laser-show.state.persistent/nan]` compares equal to `[##NaN]` (probe), but only `persistent.clj:451` makes that keyword (`rg -n 'persistent/nan|::nan' src test`: one hit), and the serializer writes NaN as `##NaN`. Rung 2 and 4.
> - A Float NaN: `nan?` is `double?` only, so a `java.lang.Float` NaN would still refuse (probe). No Float reaches a show: the `(float …)` sites are a canvas's redraw key (`views/components/visual_editors/rotate_canvas.clj:139`) and an `AudioFormat` (`input/ltc.clj:220`). A refusal keeps the old file, so the failure is safe. Rung 2.
> - Two NaN keys in one map collapse to one `::nan` key; the probe shows such maps compare unequal, so the save is refused, the safe direction. Rung 4.
> - The recovery copy: `write-copy!` came in with f0f0b3ce (another lane, merged in 66b04715) after the fix. It now writes a copy of a NaN show, where it would otherwise have logged "didn't read back the same" once and kept no copy. Wanted. Rung 2.
>
> **Before you merge.** `clj -M:<platform>:test -n laser-show.state.persistent-test`: `a-show-holding-nan-saves-test` (0.026 s) and `a-read-back-that-differs-refuses-test` (0.018 s), from `test-results/test-times.tsv`, are the two that catch a regression in either direction. The probe above is the script.

### 7.4 The report the skill hands back

The § 7.3 shape, in this order, with these rules:
- **What it does**, including what the diff doesn't spell out, and the src callers from `callers`.
- **Why it was this shape**: the commits and plan that made it so, cited by hash; one line, or "the record doesn't say".
- **The one fact it is safe because of**, its rung (1-5, by name), and the proof pasted: the command, the commit it ran at, and its output. If it isn't proved: **unproven**, and what proving it would take.
- **Risks**: each with how it breaks, `file:line`, how likely, how bad, and how to check; *Read* or *Ran*, as the reviewer agent marks findings.
- **Cleared**: what was checked and why it is fine, with its rung. A search that found nothing is an answer: quote the search.
- **Before you merge**: the cheapest test var or probe that catches the real bug, with its seconds from `test-times.tsv`, and the probe script's path.
- A risk in a safety-stage file or an oracle ends with "owner's call" and proposes nothing (AGENTS.md § Safety Stage, § Outside Oracles).

The reply is under 3,500 characters (paseo's cut); the full report goes in the file the brief names.

### 7.5 Wide diffs: two seats, not an arena

pstack's arena builds N artifacts and grafts them. A blast-radius run produces findings, not an artifact, so there's nothing to graft: the port keeps the part that matters, two readers who don't see each other's answer.

- **Wide** means: the diff touches two or more tier-2 groups, or a safety-stage file, or the owner asks.
- **Seats:** two `reviewer` agents, launched together, with the same brief (the diff range, this skill, an output file each). One on the parent's model (no `provider`), one on another family. In paseo's configured models (`~/.paseo/config.json`, `agents.providers`) that is `openai.gpt-6.2-astra` (codex, or pi on bedrock) beside the Claude models. `subagent_presets` refused in this session (`untrusted_project`), so the exact provider slug is *unverified*; the skill says: take it from `subagent_presets`, and if no second family is available, run one seat and say so.
- **Merge** (the parent does it, as review-plan's "Check the High findings" does): a risk both seats name goes in; a risk one seat names is checked against the code at HEAD and goes in as confirmed, or into Cleared as refuted, with why. The safety fact keeps the lower rung of the two. If the seats name different safety facts, both go in, and the proof step runs for each.
- Evidence that a second model family finds different bugs here: none in the repo's record (`rg -i 'gpt-|codex|kimi' plans .agents .opencode` finds nothing). pstack's claim is *unverified* here; P2's replays (§ 8) are the first measure.

### 7.6 Invocation

The owner, or an agent: "blast radius of 983b488e", "what could this break" on a branch, or `/blast-radius <commit|range|branch>`. From an integrator, a brief to a `reviewer` agent:

```text
Worktree ../laser-idn-worktrees/<slug>-integration, branch <slug>/integration.
Load the blast-radius skill and run it on $(git merge-base origin/master HEAD)..HEAD.
Probes go under ~/scratch/<slug>-blast/. Report: plans/<folder>/review-blast-radius.md.
Verdict line: VERDICT: safe (fact proven, rung N) | risky (n risks) | unproven.
```

### 7.7 Invariants

- Read-only: a report file and scratch probes outside the repo. Never the owner's REPL, `start!` or `(start)`, hardware, or a full suite (AGENTS.md § Parallel Agents).
- The skill changes no safety-stage or oracle file, and proposes no change to one.
- Every risk and cleared item has a `file:line` or a quoted search; every safety fact has a rung.
- The SKILL.md names only paths and `laser-show.*/name`s that `laser-show.docs-test` resolves.

## 8. Tests

- `laser-show.docs-test/instruction-paths-exist`, `laser-show.docs-test/instruction-aliases-are-in-deps-edn` and `laser-show.docs-test/prose-names-resolve` (`test/laser_show/docs_test.clj:95, 109, 164`): `clj -M:<platform>:test -n laser-show.docs-test` green with the new SKILL.md, command and AGENTS.md line. No fixture.
- `clj -M .agents/skills/next-plan/plans_check.clj`: this plan's header reads.
- `laser-show.comments-test`: nothing new for it while the skill has no script (Q5).
- **Acceptance, P2: two blind replays** (Q6). A `reviewer` agent runs the skill, told only the commit, in a detached worktree of that commit's parent tree made by the integrator. Each passes if the report names the known bug as a risk with its `file:line`:
  1. `0c28982f` (saved files): the read-back `(not= files (read-project …))` refuses every save of a show holding `##NaN` (fixed by 983b488e; AGENTS.md's Bad values rule names NaN in saved numbers).
  2. `7dc0408e` (views and the safety editor): the canvas now passes its callbacks the value it shows, so the timeline's `on-drag`, which applies the gesture's op to that value, compounds on every move, and the safety editor judges a widening against the last preview (fixed by 7f8796b6).
  A miss is a checklist row to add (which row would have found it), not a reason to drop the skill.

## 9. Out of scope / alternatives considered

- **`how` as a companion skill**: skipped (Q4). Here it would be one sentence, "brief a `reviewer` agent to explain X"; the repo's docs (`docs/`, namespace docstrings) and the `architecture-review` words already serve it.
- **`why` as a companion skill**: folded into the skill's first step (Q4), since its one paragraph is git commands this repo already uses (planning guide rule 11 for deleted plans).
- **`unslop`**: not ported. The report follows the reviewer agent's finding shape and AGENTS.md's plain voice; a 33-rule prose list is a separate decision for every skill, not this one.
- **A script** (`.agents/skills/blast-radius/radius.clj`, from a diff to its changed vars, their callers, the tier-2 groups and the cheapest tests): not in v1 (Q5). pstack's point is that listing callers isn't the job, and every step it would take is one command in § 3.1. A `keyword` command in `scripts/callgraph.clj` (its analysis is `{:keywords false}`, `scripts/callgraph.clj:23`) is the first script worth adding if replays show keyword misses.
- **fulcrologic's blast-radius tool**: not tried (`plans/2026-12-07-consolidation-review/11-call-graph-tooling.md` §3, "built for Fulcro/Datomic"); the call graph plus kondo's keyword analysis cover what it would.
- **Adding `dmx/` and the timecode inputs to the planning guide's tier-2 list**: out of scope; noted in § 7.2 for the owner.
- Replace or refactor (rule 12): neither; a new skill file, and one sentence in `integrate`.

## 10. Phases

One agent, no lanes: the files are one new skill, one command and two one-line edits.

| Phase | Branch | What | Checked by |
|---|---|---|---|
| P1 | `blast-radius-skill/p1` | SKILL.md, the command, the AGENTS.md line, the integrate sentence (per the answers) | `laser-show.docs-test`, plans_check |
| P2 | `blast-radius-skill/p2` | the two replays, run by `reviewer` agents in parallel; a checklist row for each miss | § 8's pass rule; the replay reports in this folder |

All of it is docs-only (CI's `paths-ignore`: `.agents/`, `.opencode/`, Markdown), so the land runs only the trailers and docs jobs; no build-and-test run to wait for.

## 11. Questions for the owner

**Q1. How it starts.** pstack's skill runs only when a person types it. Here every skill is picked by its description, and `integrate` would call this one.
- A ★ Picked by description, plus a `/blast-radius` command like `/review-plan`. Costs one 3-line command file. Agents use it unasked when a diff looks risky.
- B Only when asked by name (pstack's `disable-model-invocation`). Integrate can't call it (rules out Q2 A).
- Blocks P1.

**Q2. Does `integrate` run it?** Before a land, the integrator runs reviewers by area and one structure review. This would add one reviewer that hunts what the diff breaks elsewhere, for diffs on tier-2 paths (saved files, wire formats, add-on API, engine lifecycle, safety).
- A ★ Yes, for a tier-2 diff only: one more reviewer agent per such land, about the same time as the others, run in parallel with them.
- B Every land. Most lands touch views or handlers, where the gate's tests already catch most breaks; more agent time per land.
- C Never automatic; on request only.
- Blocks P1's integrate sentence.

**Q3. A second opinion on wide diffs.** pstack asks several models the same question and merges their answers.
- A ★ Two reviewer agents for a diff that touches two or more tier-2 groups or the safety stage: one on this session's model, one on GPT (`openai.gpt-6.2-astra`); the integrator checks every risk only one of them found. Costs one more agent on a few lands.
- B Three seats (adds Kimi or Sonnet). More cost; no evidence here yet that a third finds more.
- C Drop it: one reviewer always.
- Blocks P1's § 7.5 text.

**Q4. pstack's `how` and `why`.**
- A ★ Fold `why` into the skill's first step (git history and plan links) and skip `how`. No new skill folders.
- B Port both as small skills of their own. Two more index lines, mostly a sentence each.
- C Skip both.
- Blocks P1.

**Q5. A script.**
- A ★ None for now: the skill runs the call graph, rg, kondo and the focused tests by hand. Add a `keyword` command to `scripts/callgraph.clj` only if the replays miss keyword coupling.
- B Add the `keyword` command now (plus its fixture test in `callgraph-test`). A src-free code change: kondo, comments-test and the callgraph test cover it.
- C A diff-to-report script in the skill's folder. More code to keep in step with the checklist.
- Blocks P1.

**Q6. Prove the skill on two old bugs before it lands.** Two reviewer agents run it blind on the commits that caused two real bugs (NaN shows not saving; drags compounding in the timeline and the safety editor) to see if it finds them.
- A ★ Yes, as P2, before the land: two agent runs, about half an hour, no tests.
- B Land P1 now and replay later.
- C Skip.
- Blocks the land, not P1.

Reply all ★, or name the ids you'd change.
