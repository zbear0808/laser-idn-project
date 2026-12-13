# Halve review P0: the cut with nothing changed for a user

**Status:** In progress (2026-12-12)   **Last verified against:** d5c09f3a
**Depends on:** none   **Supersedes:** none   **Related findings:** `00-overview.md` § 3 row P0 and § 4 Phases 1, 2, 4, 5 (no feature cut); slices 02–08 and `verify-a/b/c.md`

## Start here

- **Owner's go (2026-12-12):** "do this: delete the probe scripts in `plans/`, cap docstrings, write the two big goldens one row per line, delete dead code and CSS, finish the old consolidation leftovers, trim tests the checks held up". That answers H-2 (a) (the 5/3 cap) and Q08-1 (a). It answers no feature question: **nothing a user sees, hears or saves changes**, and no feature, dialog, menu item, setting or saved key goes.
- **Measure:** `bash scripts/count-loc.sh`, Clojure `Code`. Each lane records its own paths' non-blank count before and after in its as-built note.
- **Checker (landed on this branch):** `clj -M:strip-comments --check <paths>` now also prints `long-docstring` lines (`test/laser_show/test_support/source_comments.clj`, `doc-line-caps`). 1,254 break the cap at d5c09f3a. The repo-wide test `laser-show.comments-test/short-docstrings` is added by the integrator after the lanes merge.
- **Next is** the five lanes in § 10, then integration.

## 1. The rules every lane keeps

1. **Docstring cap.** A namespace docstring has at most 5 non-blank lines, a public var's at most 3. Keep: what it is or returns, units and ranges, the thread it runs on, an invariant a caller must know, and the named `or` fallback chain AGENTS.md requires. Drop: history, plan and review citations, "as built" notes, restatements of the code, `Props:`/`Usage:`/`Example:` lists, copies of `docs/`. A contract that can't fit and must survive moves to the doc it belongs in (`docs/…`), rewritten there, not pasted. Test namespaces follow the same cap; a test ns docstring that only repeats the ns name can go. The checker skips the safety stage's files and vars (AGENTS.md § Safety Stage): leave them as they are. Done = `clj -M:strip-comments --check <your paths>` prints no `long-docstring` and nothing else new.
2. **Trailing `(set! *warn-on-reflection* false)` and `(set! *unchecked-math* false)`** as a file's last form do nothing (verify-b 5): delete them in your files; the opening `(set! … true)` stays. Run `clj -M:mac-arm:reflection` after.
3. **No behaviour change.** A code change (not a docstring) keeps your focused tests green and changes no frame, wire byte, saved file, UI text or event. Skip any item a slice marked *needs evidence* (a change of shape on the 60 Hz path: `services/`, `backend/`, `idn/`, render fns in `animation/`, `routing/`), any saved-format change (03 F8), and anything behind an owner question that isn't answered (DMX, the dev menu items, the status bar's Effects time, every K4). Deleting code with no caller is fine on any path.
4. **Frames.** If you change code (not docstrings) under `animation/`, `routing/` or `services/frame_service.clj`, make a contact sheet before and after (`laser-show.test-support.contact-sheet`, the `targeted-ui-testing` skill) and name both in your as-built note.
5. **Tests you trim** are only those the verifications held up (§ 3 per lane). Each deleted test names, in the commit body, the kept test that pins the same guarantee. Never a safety test, the show lock's, `fit_guard_test`'s pin, the IDN oracles, or the safety as-before pins.
6. **Copies you merge** go into one fn in the namespace that owns the concept; a NEW shared test helper goes in a NEW file under `test/laser_show/test_support/` whose name starts with your lane (`domain_`, `devices_`…), so two lanes never edit one helper file.
7. **Lane rules** (`.opencode/agent/lane.md`, pasted into each brief): work and commit only in your worktree and branch; edit only the files you own (a change elsewhere goes in your reply under "Requests for other lanes"); focused namespaces only, never the full unit or UI suite, sweeps, `^:timing` or benchmarks; kondo `--fail-level warning` on `src test` and the reflection check before you reply; `deslop` on your diff at the end; `git status` clean.

## 2. Reuse

| Existing thing | How it's reused |
|---|---|
| `laser-show.test-support.source-comments/findings` (`test/laser_show/test_support/source_comments.clj`) | `:long-docstring` kind; `-main --check` lists them per path |
| `laser-show.test-support.pipeline` | the shared handler runner 06 K2-1 moves copies onto |
| `laser-show.test-support.contact-sheet` | frames before and after (rule 4) |
| `plans/2026-12-07-consolidation-review/` area files | the "still open at HEAD" items each slice lists |

## 3. Work per lane

### views (`src/laser_show/{views,css}/**`, `test/laser_show/{views,css,ui_test}/**`)
- Dead CSS, ~270 lines: 02 F1's list **minus** `.visual-editor-reset-btn` (live at `views/components/visual_editors/custom_param_renderers.clj:226`). Lower the colour-literal baseline where a file's count drops (verify-b 3).
- Consolidation 01 leftovers still open at HEAD (02 F3: F1–F16 but F3's landed pad/grid learn menus), ~850.
- Copied TestFX helpers into `ui_test/testfx.clj` (shrink review's theme, ~165; consolidation 06 F4 remains).
- The UI tests verify-c found re-check only what a handler test pins (11 click→state tests, 12 dispatch→state): delete those whose outcome a named handler test pins; keep the rest.
- Docstring cap and `set!` lines in owned files (227 + 18 + 62 at d5c09f3a).

### events (`src/laser_show/{events,state,common,dev}/**`, `subs.clj`, `app.clj`, `dev_config.clj`; `test/laser_show/{events,state,common}/**`, `subs_test.clj`, `rekordbox_import_subs_test.clj`, top-level `test/laser_show/*.clj` except `comments_test.clj`, existing `test/laser_show/test_support/*` files except `source_comments.clj` and `contact_sheet.clj`)
- 03 § 1's still-open items (~185): `effect_params.clj`, the five "who uses this ref" copies, atomic writes, chase toggles, the pop-undo/pop-redo mirror, `event-show`, `release-devices!`. Dead extractors `state/extractors.clj:71-83` (01 F7).
- Not the lost-update check (verify-b 6: it is the only race report outside a running app), not `defhandler` (Q03-2 unanswered).
- Tests (06, as verified): plain-equality persistent round trips into one (~100, keep the four that pin more: verify-c 5); curve-point rules tested once (K3-3, ~235); ~40 copied runners onto `test-support.pipeline` (K2-1, ~120); K1 leftovers (~50); consolidation 06 F1/F2/F5/F6/F8 still open.
- Docstring cap and `set!` lines (113 + 95 + 58 + 9 + 6 + 4 + 3 src, plus tests).

### domain (`src/laser_show/{animation,routing,timeline,vibes,triggers,djlink}/**`, `resources/effect-presets/**`; `test/laser_show/{animation,routing,timeline,vibes,triggers,djlink}/**` except the two goldens, and `test/laser_show/test_support/contact_sheet.clj`)
- 04 K1 (~190) except K1-3 (per-point fallback, needs evidence); the unused `resources/effect-presets/` and `effect_presets_test.clj` (01 F3).
- Consolidation 03 leftovers still open (04: F1 one-line effect param maps ~205, F2, F3, F5, F6, F7) except F4 generator kwargs (needs evidence); modulator registrations as one table (K2-2) only if it leaves the registry's contents equal (assert it with a test first).
- Tests (07, as verified): modulation tables and `vibe-starter`/`close?`/walk `replay` copies (~500); tables (~200); old-code pins `effects_pin_test`, `takes_pin_test` (keep its "normalizes identical" test), `model_test`'s legacy window copy (~400). **Keep** `fit_guard_test`'s pin (verify-c 4).
- Docstring cap and `set!` lines (136 + 104 + 66 + 43 + 6 src, plus tests). Contact sheets per rule 4.

### devices (`src/laser_show/{idn,output,backend,services,input,dmx,rekordbox,profiling}/**`, `java/**`; `test/laser_show/{idn,output,backend,services,input,dmx,rekordbox,perf,profiling}/**`)
- 05 K1 and the open consolidation 05 items not on the tick path: JFR REPL start/dump/spike (`profiling/jfr_profiler.clj:34-130`, keep `emit-frame-event!`; Q05-4 ★, 01 F4), unused IDN spec constants (~30), `addons.clj` copies and the scan-rate literal (F11/F13), the three worker-service boilerplate copies (~40), `input/djlink_sim.clj`'s uncalled vars (01 F6). Not F9 (tick path), not DMX, not the Art-Net source.
- Tests (07): the 5 interrupted-thread helper copies and fake-DAC helpers into one NEW `test_support/devices_*.clj`.
- Docstring cap and `set!` lines (53 + 30 + 22 + 22 + 21 + 19 + 8 + 4 src, plus tests). Safety-stage files and vars are exempt: don't edit them.

### tooling (`plans/**` non-md, `scripts/**`, `dev/**`, `build.clj`, `.clj-kondo/hooks/**`, `.agents/**`, `test-resources/recorded-shows/replay-golden.edn`, `test/laser_show/routing/rig_shows/golden.edn` and whatever writes those two goldens)
- Delete every tracked `plans/**/*.clj` and `plans/**/*.edn` (08 F1, 6,344); first widen `plan_links.clj:106` to `plans`, `docs`, `.github` and run it so links to them are pinned (08 item 2, verify-b 1); add a `plans_check` warning for a non-`.md` file under `plans/` (08 item 3) and one line in planning-guide rule 11.
- Delete `scripts/alias_sweep.clj` and its references (08).
- `replay-golden.edn` one row per line (−~2,170; read by value: no reader change); `rig_shows/golden.edn` one cue per line keeping its shape (−~1,100; verify-b 4). If a test or fn regenerates them, it writes the new layout.
- Docstring cap in `scripts/`, `dev/`, `build.clj`, hooks, `.agents/` scripts. Not `dev/cljfx/dev/help.clj` (Q08-4 needs an upstream fix).

## 8. Tests

- Per lane: its focused namespaces, `clj -M:strip-comments --check <owned paths>`, kondo on `src test`, the reflection check.
- Integrator: NEW `laser-show.comments-test/short-docstrings` (no `:long-docstring` in `sc/roots`), then the gate (integrate skill): kondo, reflection, unit, whole headless UI, dev-mode suites, `OUTPUT_WALK_SEEDS=200` if devices touched the lifecycle, contact sheets from the domain lane, CI Linux and Windows.

## 9. Out of scope

Every K4 and owner question (H-1, H-3, H-4, the per-slice Qs); `defhandler`; view builder fns (02 item 3, unverified); the 60 Hz *needs evidence* items; `help.clj`; Markdown cleanup (H-5).

## 10. Lanes and merge order

| Lane | Branch | Worktree | Owns | Focused tests | Merges |
|---|---|---|---|---|---|
| tooling | `halve-review/p0-tooling` | `../laser-idn-worktrees/halve-review-tooling` | § 3 tooling | `routing.rig-shows-test`, the replay golden's test, `scripts/callgraph_test.clj`, next-plan scripts | 1st |
| devices | `halve-review/p0-devices` | `…/halve-review-devices` | § 3 devices | the touched namespaces; `output-runtime-walk-test` at default seeds | 2nd |
| domain | `halve-review/p0-domain` | `…/halve-review-domain` | § 3 domain | the touched namespaces | 3rd |
| events | `halve-review/p0-events` | `…/halve-review-events` | § 3 events | the touched namespaces | 4th |
| views | `halve-review/p0-views` | `…/halve-review-views` | § 3 views | the touched view and `ui_test` namespaces (headless) | 5th |

Base for every lane: `halve-review/integration` at the commit that adds this file. As-built notes: `plans/2026-12-12-halve-review/as-built-p0-<lane>.md`.
