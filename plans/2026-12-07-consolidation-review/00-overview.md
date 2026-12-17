# Consolidation review: overview

**Status:** Review (2026-12-07)   **Last verified against:** 998732ea (repo-deslop/integration; master gets it when that lands)

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `docs/`, `resources/` or `.github/`.

## Start here

- **What this is.** The owner asked, after the deslop pass, for a hunt for repeated logic, redundant checks and over-built infrastructure, to make the repo smaller. Eight read-only reviewers took one area each (brief: `brief.md`; reports `01`…`08`). Six fresh verifiers re-checked the larger findings against the code (`verify-a.md`…`verify-f.md`).
- **Base.** Read on `repo-deslop/integration` at `998732ea`, so nothing here repeats the deslop sweep. This branch forks from it: land the deslop first.
- **The honest size.** The source is already fairly tight. Verified savings are about **3,000 src lines** (4 % of 76k) and **2,100 test lines** (2 % of 98k). The weight is elsewhere: about **10,900 lines of finished plans** (31 % of `plans/`), ~600 doc lines, ~500–1,300 prompt lines and **9.3 MB of regenerable PNGs**.
- **Verification.** 52 larger findings were checked: **0 refuted outright**, 1 fix refuted (01 F2a: delete the *other* CSS copy, or the drop-target border changes colour), 20 overstated (corrected numbers below), 3 understated (02 F6, 04 #3, 03 F9).
- **Next is** the owner's answers in § 5, then the phases in § 3.

## 1. Area reports

| # | Area | Findings | Claimed | Verified (corrected) | Verify file |
|---|---|---|---|---|---|
| 01 | Views / CSS | 16 | ~950 src | ~760 src (~420 of it checked); +235 dead CSS owned by tech-debt/01 P2 | verify-a |
| 02 | Events / state / subs | 15 | ~560 src / 40 test | ~550 src / ~50 test | verify-b |
| 03 | Animation / routing | 19 | ~800 src / 60 test | ~770 src / ~70 test (200 of it is one-map-per-line reformatting); +234 resource / 99 test if presets go | verify-c |
| 04 | Timeline / vibes / input | 17 | ~420 src / 250 test | ~350 src / ~160 test (≈60 already in tech-debt/03 P3, 08 §1.5) | verify-d |
| 05 | Output / tooling | 13 | ~480–620 src / 10 test | ~500 src with the JFR call, ~260 without; +~150 YAML/EDN | verify-d |
| 06 | Tests A (events, ui_test) | 10 | ~1,000 test | ~880 test | verify-e |
| 07 | Tests B (the rest) | 15 | ~1,230 test | ~1,200 test (~645 of it is Q1) | verify-e |
| 08 | Cross-cutting | 10 | ~420 src, ~15,700 plan lines | ~40 src (its extractors item merged into 02 F5); ~10,900 plan lines now, +~2,000 later; 9.3 MB PNG | verify-b, verify-f |

## 2. Cross-cutting themes

| Theme | Where | One central fix |
|---|---|---|
| **Code only tests call.** 95 public vars have no caller, 113 are test-only (08 F10). | input router (04 #1), extractors and 14 dead subs (02 F5/F6), `time.clj` (03 F9), `any-param-requires-per-point?`, `zone-remap/run-stage` (03 F13), non-strict `load-from-zip` (02 F3), `recording?`, `replay/sources`, JFR start/stop/dump (05 F1), `experiments/` (05 F2) | One "dead and test-only" deletion phase, re-run with 08 § 6's script; each deleted var takes its tests |
| **Pass-through layers.** | `effect_params.clj` under `chain/params` (02 F2), `custom-param-renderer-internal` (01 F4), `rig`/`zone-maps` re-exports of `targets` (03 F10), `modulator_defs.clj` (03 F12), `triggers/janitor.clj` (04 #14), the one-line `extractors` getters (02 F5), `dev/user.clj`'s eight `jfr-*` wrappers (05 F1), the input setters that are one `assoc` (04 #3) | Inline into the one caller; the deletion test passes for each |
| **Boilerplate where a table fits.** | 18 `register-modulator!` calls (03 F2), modulator min/max params (03 F3), effect metadata no one reads (03 F8), CSS variants re-listing their base (01 F2), nine `list.clj` senders (01 F1), four keyframe setters (02 F4), handler tests one case per deftest (06 #1, 07 F2) | A data table and a `doseq`/`merge`; no macro, no new registry |
| **A helper copied because its home is in a view ns.** | `count-text` ×6 + `zone_groups/plural`, `owners-text` ×3, `number-text` ×2, `addon-title` ×2 (08 F5); the port 1–65535 check ×5 (01) | Move to `common/util` / `routing/refs` first, so the area lanes only delete |
| **Copies inside one domain.** | pattern-pad vs zone-map-pad handlers and subs (02 F7), learn menus ×4 (01 F3), who-uses-this-ref ×5 (02 F8), keyframe spatial math ×2 (03 F6/F7), walk `replay` ×5 and interrupted-thread ×6 in tests (07 F3/F4), curve-point tests ×2 (06 #2) | Per area, in the lane that owns the files |
| **Stale lists in open plans.** | tech-debt/11 P2 (dead subs: 12 of 23 remain, 14 now dead), tech-debt/09 P5 (misses six event runners; one row's file moved), tech-debt/08 § 1.5, tech-debt/03 P3 (keeps the router's log/enable) | Each phase that builds a tech-debt plan re-reads its list against this review |
| **Finished plans and generic docs.** | `plans/2026-11-19-zones/@e842569c`, `2026-11-07-improvement-review/`, done performance-recording phases, 12-03 lane briefs, `encode-garbage.md` (08 F1); `docs/CLJFX_STATE_MANAGEMENT.md` after line 25 (08 F6); `prompts/` (08 F7); run commands in four docs (08 F8) | Planning-guide rule 11; run `plan_links.clj` first (about 60 code files link into these plans without a pinned commit) |

## 3. Ranked work

Each item: what, the area, verified lines saved, effort, and what it needs.

### Phase 0: safety net (before anything is deleted)

1. A `recent-file` isolation test (no test covers it today; 06 #5, verify-e). S.
2. A direct NaN and −0.0 test for `t/clamp-coord` and `t/clamp-unit`, which today only the as-before pins cover (07 F1, verify-e). S. Needed only if Q1 deletes them.
3. Keep `test-carabiner-disconnected` (06 #3 claimed `:54` covers it; it doesn't, verify-e).
4. `plan_links.clj` over every plan folder Phase 1 deletes (08 F1).

### Phase 1: delete what nothing uses (S each, low risk)

| Item | Area | Saves |
|---|---|---|
| Finished plans (rule 11), after Phase 0 #4 | 08 F1 | Done 2026-12-09 (links pinned `@e842569c`), all but F1b's `plans/2026-11-19-zones-needs/@5ad5a88d`, which waits on the owner |
| Mockup PNGs, if Q6 | 08 F3 | 9.3 MB |
| `prompts/` refactor script, `review-code.md`, the contradicting `refactor-clojure-file.md`; Calva prompt per Q7 | 08 F7 | ~500 (~1,300) |
| `docs/CLJFX_STATE_MANAGEMENT.md` cut to its app rules (keep the `#reactive-state-in-this-app` anchor; ten links use it), `STALE_CLOSURES.md:85-126`, duplicate run-command docs | 08 F6, F8 | ~650–800 doc |
| `experiments/` (it runs a print under the reflection check) | 05 F2, 08 F4 | 167 src |
| 14 dead subs, plus their tests | 02 F6 | ~100 src / ~50 test |
| State keys nothing reads (timing beat/bar, `:ui :selected-preset`, `:backend :logging`, `:input :router`, MIDI note/CC maps); none saved, no migration | 02 F10 | ~20 |
| `time.clj`'s dead fns (incl. `period->frequency`) | 03 F9 | ~45 |
| Effect metadata no one reads (`:timing`, `:ui-hints :params`, `:corners`, default `:default-mode`) | 03 F8 | ~49 src / ~7 test |
| Test-only fns: `any-param-requires-per-point?` (with tech-debt/05 P3), `can-add-group-at-path?`, dead `resolve-params-global` arity, `recording?`, `replay/sources` | 03 F13, 04 #16 | ~35 src / ~35 test |
| Non-strict `load-from-zip`, `deserialize`'s options, `ensure-parent-dirs!` (clipboard needs a `catch Exception`) | 02 F3 | ~50 |
| Dead `deps.edn` keys (`:exec-fn`/`:exec-args`, `hawk`, `:java-src-paths`; keep test-runner) and JavaFX flags moved into the 4 platform aliases | 05 F6, F7 | ~42 EDN |
| `:effects-time-us` always 0: drop it and the status bar's Effects/Base, per Q3 | 05 F3 | ~42 src |
| `release.yml` dead bits; CI setup as one composite action; PR-only workflows per Q9 | 05 F4, F5, F8 | ~120 YAML |
| Unused effect presets per Q4 | 03 F15 | 234 resource / 99 test |
| Dead CSS block `css/cue_chain_editor.clj:94-end` (39 classes) | tech-debt/01 P2 (01) | ~235 |

### Phase 2: consolidate source (one lane per area; S–M)

First, one commit on its own: the shared text helpers into `common/util` and `routing/refs` (08 F5), so the lanes only delete.

- **Views (01):** `list.clj` senders, toolbar, menus, `build-style-classes` (~115); CSS bases by `merge` (~120, delete `css/list.clj:105-121`, **not** `:129-145`, and diff the generated CSS in order); learn menus and rows (~90); `effect_param_ui.clj` pass-through (~60); `inspector.clj:109-128` (~19); the smaller copies (~300, read but not verified). Buttons after tech-debt/01 P2; rename field after tech-debt/12 P3.
- **Events/state (02):** `effect_params.clj` into `chain/params` with a dispatch map (keep `color_picker_test.clj:136`'s `with-redefs` working: vars, or keep that arm) (~100); keyframe setters as one table read with `first-some` (~45); one-line extractors, as one finding with 08 F2, scoped per verify-b (~65); the leftover `Parameters:`/`Returns:` docstrings (~50 net of overlaps); pad handler families (~20–35); who-uses-this-ref (~15–20); F9–F15 (~150, not verified).
- **Animation/routing (03):** modulator registrations as a table, `:per-point?` derived (~155); modulator param lists (~30); one-map-per-line effect params, in the F8 commit (~200, formatting only); keyframe position and interpolation into `kf/` (~30; F6's evaluator merge needs a per-type check, ~25); tree walks (~30); re-exports (~24); `modulator_defs.clj` into the registry (~15).
- **Input/timeline (04):** the router cut to `dispatch!`, global handlers and learn, per Q5 (~150 src / ~120 test, keep `clear-handlers!`); one-line input setters (~100 src / ~40 test); the small copies (press predicate, pulse set, chase predicates, locked tempo, `take-plan` naming, `janitor.clj`) (~50).
- **Output/tooling (05):** the JFR layer per Q2 (~240–370 src, ~80 dev); `addons.clj`, `dev/user.clj`, driver capability and `build.clj` copies (~30).

### Phase 3: tests (one lane per test area; S–M)

- **06:** handler tests as tables (~400); curve-point rules once, with a domain column (~235); neighbour-covered tests (~58, keeping the carabiner one); UI helpers into `testfx`/`fixtures` (~95, with tech-debt/09 P1); `isolation.clj` (~25, after Phase 0 #1); dead `init-state!` fixtures (~14).
- **07:** `modulation_test` tables (~115); `persistent_test` (~50); walk `replay` into `test-support.walk` (~30); interrupted-thread helper (~35, reuse `common/worker_test.clj:118`); starter state (~54 repo-wide); the small ones (~140). Backend fake-DAC helpers (~50) after tech-debt/06. The as-before pins per Q1 (~330 or ~645).

### Phase 4: the 60 Hz path (needs the scorecard and a contact sheet, before and after)

- Shape generators' `:or` defaults and keyword-arg wrapper (03 F4, ~90, not verified).
- The dead per-point fallback in `make-param-resolver` (03 F5, ~49 src / ~20 test; verified unreachable).
- `output-errors/guarded` for the 11 try/`ok!`/`report!` copies (05 F9, ~25; every catch stays, `guard-safety` stays hand-written).
- IDN packet writers (05 F10, ~20; after tech-debt/07 P1; no byte may change).
- The two chase loops (04, ~10) and the recording double fold (04 #2, ~80–110, L; survey-followups item 1).
- `scorecard_test`'s five measuring setups (07 F5, ~60): the scorecard's numbers must not move.

## 4. Dependencies

- Lands after `repo-deslop/integration`.
- tech-debt/01 P2 before the buttons CSS; tech-debt/12 P3 before `list.clj`'s rename field; tech-debt/05 P3 with `any-param-requires-per-point?`; tech-debt/06 P1 before the backend test helpers; tech-debt/07 P1 before the IDN writers; tech-debt/09 P1 with the UI test helpers; tech-debt/03 P3 merges with 04 #1.
- 05 F10 relies on `encode-as-before-test`: delete that pin (Q1) after F10.
- 03 F6 needs 03 F5 first, and its tests change with it.
- Phase 2's shared-helper commit first; then the lanes split by area as in § 1, each owning only its area's files.
- No finding touches the safety stage. 06 notes that trimming `projector_handlers_test.clj:810` would need a `Safety-reviewed:` trailer; it isn't proposed.

## 5. Questions for the owner

- **Q1. The as-before pins.** Four test files keep frozen copies of old code to prove a refactor changed nothing, bit for bit (encode, sample format, effects, fit guard); the golden tests and properties would still pin behaviour, to 1/65536. (a) ★ Delete the encode and sample-format pins after 05 F10, keep the effects and fit-guard ones until frame-copying phase 6 (−330 test); (b) delete all four now (−645; adds Phase 0 #2); (c) keep them all. Blocks Phase 3's 07 item.
- **Q2. The JFR profiling layer.** `profiling/jfr_profiler.clj` starts, stops and dumps recordings from the REPL; the `:jfr` alias, `jcmd` and Mission Control do the same. (a) ★ Keep the frame event and the live spike capture (saving a recording the moment a spike happens, which `jcmd` can't), delete the rest (~−240); (b) keep only the frame event (~−370; you start recordings at JVM launch only); (c) keep it. Blocks 05 F1.
- **Q3. The status bar's "Effects" time.** It always reads 0 µs, and "Base" always equals the total, because nothing measures it. (a) ★ Remove both items; (b) measure it for real (adds code). Blocks 05 F3.
- **Q4. `resources/effect-presets/`.** Nothing loads them; the UX review's BL-19 asks whether they become a bank tab. (a) ★ Delete now; git keeps them if BL-19 goes ahead (−234 resource, −99 test); (b) keep until BL-19 is decided.
- **Q5. The input router's extras.** The event log, enable/disable and `list-handlers` have only test callers; tech-debt/03 P3 chose to keep them. (a) ★ Delete them too (router ~75 lines); (b) keep as tech-debt/03 says. Blocks 04 #1.
- **Q6. The mockup PNGs** in `plans/2026-11-21-live-performance-ux/mockups/` (28 of them, 9.3 MB). `render.sh` rebuilds each from its HTML with Chrome, not byte-identical. (a) ★ Delete them; (b) keep. Git history keeps the old ones either way, so `.git` doesn't shrink.
- **Q7. `prompts/`.** (a) ★ Delete the Bedrock refactor script, `review-code.md` and `refactor-clojure-file.md` (which contradicts the no-comments rule), keep the Calva prompt if you still use it with Backseat Driver (−502); (b) delete it all (−1,298).
- **Q8. `docs/CLJFX_STATE_MANAGEMENT.md`.** Lines 1–25 are this app's rules; the rest is a generic tutorial, and its async patterns write state from futures, which the app forbids. (a) ★ Cut it to the app's rules and the anchor the links use; (b) keep it.
- **Q9. PR-only CI.** `ai-code-review.yml` and the `pull_request` triggers serve PRs, which this repo doesn't use. (a) ★ Delete them; (b) keep for outside contributors.
- **Q10. Saving a show on a file system with no atomic move.** The rig and recent-files writes fall back to a plain replacing move; Save doesn't, so Save fails where the rig still writes. (a) ★ Give all three one write fn with the same fallback (02 F11, and one fewer copy); (b) keep Save strict.
- **Q11. The hue-shift editor.** It puts its modulator settings after the canvas; rotate and hue put them before. (a) ★ One shell, settings before the canvas everywhere (−60); (b) keep hue-shift's order (smaller saving).
- **Q12. The two MTC chips.** They differ only in tooltip. (a) ★ One chip, "Following MIDI timecode"; (b) keep both.
- **Q13. `projector_handlers_test.clj:309-325`.** It passes whether a scan of a device with no address creates a projector or skips it. (a) ★ Pin "skips it" (what the code does today); (b) pin "creates it".

Reply all ★, or name the ids you'd change.
