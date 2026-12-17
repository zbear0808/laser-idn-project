# Halve review: overview

**Status:** Review (2026-12-12): P0 landed (`e0d107f1`); H-1, H-3…H-6 await the owner   **Last verified against:** 5ad5a88d
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-07-consolidation-review/00-overview.md` (open items cited per slice), shrink review (`git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md`), `plans/2026-12-11-shrink-followups.md`

## Start here

- **The ask.** Cut the code in half. Measure: `bash scripts/count-loc.sh`, Clojure `Code` = **184,425** at `5ef3d8be`; half is **≤ 92,000**. Master has since moved to `f047a829` (param automation P4, about +1,600 src/test lines), so the real target is now about −93,500.
- **The answer in one line.** Tidying with behaviour unchanged gets about **−26k (14 %)**. The reviewers' recommended feature cuts take it to about **−53k (29 %)**. Half is only reachable if **the Shows/timeline stack goes** (Shows tab, timeline editor, recording, automation, timecode, CDJ, rekordbox), which turns the app into a live instrument, plus a thinner handler-test policy. Every other combination tops out near 40 %. The decision is **H-1** in § 5.
- **The tension.** The stack H-1 would cut is where the owner is building right now: param automation P4 landed today, and recording is the most-tested area in the app. So the reviewers' ★s (cut recording and automation) run against today's work; I've kept them as options, not ★s, in § 5.
- **Files.** Eight slice reports (`01`–`08`, brief in `brief.md`) and three verifications (`verify-a.md` docstrings and packages, `verify-b.md` deletions, `verify-c.md` test cuts). Numbers below use the **verified** figures, not the slices' own where they differ.
- **P0 landed (2026-12-13):** the owner's "nothing changes for a user" cut: the probes in `plans/`, the 5/3 docstring cap (now `laser-show.comments-test/short-docstrings`), the two goldens one row per line, dead code and CSS, the consolidation leftovers that needed no decision, and the test trims the verifications held up. Clojure `Code` 185,940 → 164,782 (**−21,158, −11.4 %**). Its plan, lane as-built notes and reviews are in git at the land's merge (`git log --diff-filter=D -- plans/2026-12-12-halve-review/p0-plan.md`). Left from P0's list on purpose: `defhandler` (Q03-2), view builder fns (02 item 3), the 60 Hz *needs evidence* items, `help.clj` (Q08-4), the worker-service copies, consolidation F10/F11/F13 in views, and a project save's atomic-move fallback (a new owner question from the events lane, consolidation 02 F11).
- **Next is** the owner's answers in § 5 (H-1, H-3…H-6; H-2 is answered (a)); then one plan per phase in § 4.

## 1. Slice reports

| # | Slice | File | Lines today | Saving, no feature cut | With the slice's ★ cuts | High findings: verdict |
|---|---|---|---:|---:|---:|---|
| 01 | Feature inventory | `01-features.md` | (whole src) | K1 ~400 | K4 ★ ~9.6k src / ~16.4k test | package sizes confirmed by file; vibe and recording nets overstated (verify-a) |
| 02 | Views and CSS | `02-views-css.md` | 31,916 | ~5.3k (17 %) | ~25 % | F1 dead CSS **overstated** (~270, not 340); F2 docstrings **confirmed** (1,966); F3 consolidation leftovers confirmed open |
| 03 | Events, state, subs | `03-events-state-subs.md` | 16,228 | ~1k + docstrings | needs feature cuts | docstring totals **overstated** 8–15 % (counted blanks); lost-update check: confirmed in a running app, reason wrong outside one (−35, not −50) |
| 04 | Pure domain | `04-pure-domain.md` | 18,384 | ~3.3k (18 %) | ~30–35 % | K2-1 docstrings **confirmed** (2,310 / 3,091); `set!` lines **confirmed** |
| 05 | Devices and output | `05-devices-output.md` | 10,282 | ~1.4k | ~23 % | docstrings **overstated** (1,103 not 1,225); DMX test-only **confirmed**; Art-Net TC source **overstated** (`artnet-decoder` called per tick, `show_clock.clj:252`) |
| 06 | Tests: events, subs, state, UI | `06-tests-app.md` | 50,272 | ~3.1k claimed | ~28 % | K3-1 **overstated** (~100, not 800); K3-6 **partly refuted** (11+12 tests qualify, not 129+75; a few hundred lines); K3-7 count confirmed, saving **overstated** (≤5k, minus 1,230 safety lines); K3-4 **overstated** (~100) |
| 07 | Tests: domain and devices | `07-tests-domain.md` | 46,674 | ~3.7k (8 %) | ~31 % | K2-1 goldens: replay **confirmed** (−2,170); rig golden needs a reader change unless written one cue per line (~−1,100); Q07-1 pins **overstated** (~470) and the fit-guard pin partly refuted (Future frame-copying P6 needs it) |
| 08 | Tooling, dev, docs, plans | `08-tooling-docs.md` | 10,087 | ~7k (69 %) | — | F1 probes in `plans/` **confirmed** (87 files, 6,344); help.clj copy **confirmed**, but `renderer_wiring_test.clj:168-171` pins it |

No High finding was refuted outright; most test-side savings were overstated, two by 5× or more.

## 2. Cross-cutting themes

| Theme | Slices | One central fix | Verified saving |
|---|---|---|---|
| **Docstrings are 12,921 of src's lines (17 %)**, many retelling history or copying `docs/` | 02, 03, 04, 05, 06, 07 | One cap for all of `src/` and `test/`: ns ≤ 5 lines, fn ≤ 3, enforced by a new check in `laser-show.comments-test`; contracts that need more go to the doc they cite | **−6,312 src** (5/3 cap); −10,364 for one line, which conflicts with AGENTS.md's "name the `or` chain in the docstring" and deslop rule 2; tests −~1,300 |
| **Code that isn't code**: probe scripts in `plans/`, pprinted goldens | 07, 08 | Delete the probes; write goldens one row per line | −6,344; −2,170 (replay) −~1,100 (rig). The goldens only move the count, the data stays |
| **Landed with no caller**: DMX codecs, Art-Net TC entries, JFR REPL layer, effect-preset resources, `djlink_sim` leftovers, dead extractors, dead CSS | 01, 02, 05 | Delete, or park in git until the caller is built (Q01-13, Q01-19) | ~−650 / −750 (DMX) + ~−600 others |
| **Consolidation review leftovers still open at HEAD** | 02, 03, 04, 05, 06, 07 | Finish them inside the per-area phases below; don't re-plan them | ~−850 views, ~−185 events, ~−300 domain, ~−80 output, ~−500 tests |
| **Feature depth with tests at 2–6× its src** (show lock 6×, clipboard 3.6×, recording 2.9×, rig 2.2×, output 2.1×) | 01, 06, 07 | Not a test cut on its own: verify-c found most of those lines pin real past bugs. Shrinks only with a feature cut or H-4 | see § 3 |
| **Double counts to avoid**: Q01-1 b contains Q01-2…5; recording cut contains the replay golden; docstring caps count lines in files a cut deletes (1.1–2.5k); 02/03/04 each list their share of 01's cuts | verify-a, verify-b | Sum § 3's rows, never the slices' K4 columns | — |

## 3. What each path adds up to (verified, net of the double counts)

| Path | Adds | Cumulative cut | Of 184k |
|---|---|---:|---:|
| **P0 behaviour unchanged** | probes 6.3k, docstring cap 6.3k src + 1.3k test, goldens 3.3k, K1 deletions ~1.3k (CSS, `set!`, help.clj, alias_sweep, JFR, presets, extractors), K2 ~4.2k (consolidation leftovers, `defhandler`, view builders *unverified* 1.5k, modulator table), test K2/K3 ~3.3k (verified-down) | **~26k** | 14 % |
| **P1 + small cuts** | gamepad, LSPS, DMX parked, dev menu items, laser halves, step grid, CDJ network + stick readers (keep XML), the four drawn editors a slider covers, groups in chains, timeline toolbar overflow, rig report | ~38k | 21 % |
| **P2 + recording and automation** | Q01-2, Q01-3 (−~14.5k net of the golden) | ~53k | 29 % |
| **P3a + vibe mode and zone patterns**, keep Shows | Q01-1 c, Q01-10 (needs P2; −~15k) | ~68k | 37 % |
| **P3b + the rest of the Shows stack**, keep vibes | Q01-1 b (−~21k beyond P2) | ~74k | 40 % |
| **P3b + test policy and one-line docstrings** | H-4 (b) handler-test floor (≤5k, minus 1.2k safety → ~4k), one-line docstrings (+4k), the "every tab thinner" leftovers (Q01-11, -16, -17, -12 b: ~8k) | **~90–93k** | **~half** |

±20 % on every feature row (path-rule counts plus hand-checked spill-over). P3a and P3b don't stack to more than ~85k because P3b already removes recording, which P3a also needs.

## 4. Phases (one plan each, after § 5's answers)

**Phase 0, safety net (S).** Pins before anything moves: the docstring-length check in `comments_test` (off until Phase 2), a contact sheet and scorecard baseline for the show clock and frame service (feature cuts delete branches on the 60 Hz path), `persistent_test` and `open_sweep_test` fixtures listed per feature. Widen `plan_links.clj:106` to `plans/`, `docs/`, `.github/` so deletions leave pinned links (08 item 2).

**Phase 1, delete what nothing needs (S, no behaviour change).** `plans/**/*.clj|edn` probes and a `plans_check` rule against new ones (08 F1); 34 trailing `set!` lines (04); dead CSS ~270, keeping `.visual-editor-reset-btn` and lowering the colour baseline (verify-b 3); `alias_sweep.clj`; JFR REPL layer, preset resources, dead extractors, `djlink_sim` uncalled vars (01 F3–F7); replay golden one row per line, rig golden one cue per line (07 K2-1); help.clj via an upstream cljfx fix or fork sha, changing `renderer_wiring_test` with it (Q08-4).

**Phase 2, docstring cap (M, mechanical, one lane per directory).** Per H-2. Safety-stage files' docstrings only with the owner's yes. Fix stale `file:line` in open plans afterwards (`docs_test` won't catch them).

**Phase 3, feature cuts (one branch per feature, in this order).** Each deletes the feature whole with its tests and docs (planning rule 12), tier 2 where it touches a saved file. Order: recording before automation; CDJ before the stick readers; zone patterns before any vibes refactor; DMX with Q01-19. Each runs the scorecard and a contact sheet before and after if it touches `services/`.

**Phase 4, same behaviour, less code (M, lanes by area).** Views: consolidation F1–F16 leftovers, then pilot the label/row/button builders on two files and measure before rolling out (02 item 3, *unverified*). Events: `defhandler` + kondo hook (Q03-2), path subs as rows, async effects as rows. Domain: modulator registrations as one table, effect param maps. Output: worker-service boilerplate, unused IDN spec constants.

**Phase 5, tests (M).** The verified K3s only: plain-equality round trips into one (~100), curve-point rules once (~235), shared runners on `test-support.pipeline` (~120), modulation tables and test-helper copies (~800), old-code pins except fit guard (~400). The layer pilot on `show_clock_test` (Q07-4) measured before rolling out. H-4 only if chosen.

## 5. Questions for the owner

The per-feature questions are in the slice files (Q01-1…19, Q02-1…13, Q03-1…5, Q04-1…12, Q05-1…11, Q06-1…4, Q07-1…5, Q08-1…5). Where slices disagreed I picked one below; the rest follow from these.

- **H-1. How far to go.** Half needs the Shows/timeline stack gone; less keeps it. (a) Stop at P0 + P1 (~21 %): every tab and mode stays, only gamepad, LSPS, step grid, the CDJ network and a few editors go. (b) ★ P2 (~29 %): also recording and automation; recommended on line count, but you landed automation P4 today, so pick (a) if that's where the show is going. (c) P3b + test policy (~half): the app plays live only (Grid, Vibes, Perform, Effects, Projectors, Zones); no programmed shows, no timecode or CDJ follow. (d) P3a (~37 %): keep Shows, lose vibe mode, zone patterns and recording. Blocks: Phase 3's list and every slice's numbers.
- **H-2. Docstring length.** (a) ★ ns ≤ 5 lines, fn ≤ 3, enforced in `comments_test` (−6.3k src, −1.3k test): keeps units, threads and the `or` chains AGENTS.md requires. (b) One line (−10.4k): needs AGENTS.md and deslop rule 2 changed. (c) No cap. Answers Q02-1, Q03-1, Q04-1, Q05-1, Q06-4, Q07-5.
- **H-3. Code where nothing calls it yet.** DMX codecs and the Art-Net timecode entries landed today with no caller (protocols P3a). (a) ★ Park them (delete, restore from git when the node is built) and freeze the protocols plan's open phases until the halving lands (Q01-13 a, Q01-19 a). (b) Keep DMX, freeze the rest. (c) Carry on with protocols in parallel: each phase adds code against this goal.
- **H-4. How deep a handler test goes.** (a) ★ Every rule keeps its test; tables where they fit (Phase 5, ~−1.5k). (b) A floor of 4–5 rows per event type; past-bug tests go unless a row covers them (≤ −4k after safety): verify-c sampled five heavy events and each pinned a real failure. Needed only for H-1 (c). Answers Q06-2; Q06-1 stays (a)-ish: verify-c found only ~23 UI tests that check nothing a handler test doesn't.
- **H-5. Plans and docs folders** (Markdown, not the measure). (a) ★ Q08-1…3 as starred: delete the probes, move open findings from finished review folders into their owning plans and delete the folders, delete the 11-21 live-performance designs and 11-19 zones needs (−~15k md, 9.3 MB PNGs). (b) Probes only.
- **H-6. Slice disagreements I settled** (change any): CDJ/rekordbox → cut the CDJ network and stick readers, keep the XML import (01 over 05's "pdb only"); rig report → drop it, keep the rig file (03 over 02); drawn editors → cut rotate dial, hue and hue-shift strips, scale box, keep position, corner pin, RGB curves (02 b over 01's keep); text preset → keep (01 over 04: it's five days old, you just built it); OSC → keep (01, 05 over 02); LSPS → cut (05).

Reply all ★, or name the ids you'd change.

## 6. Dependencies and notes

- Q01-1 c (vibe mode) forces the recording cut: recording records the vibe pads (`events/handlers/recording.clj` requires `vibes.faders`). `animation/pulses.clj` stays either way (cue starts and the zone step use it).
- Cuts touching saved files (show, rig, `[:config :input :trigger-map]`) are tier 2 but need no migration (AGENTS.md § No Users Yet); `persistent_test` and `open_sweep_test` change in the same commit.
- Nothing here moves the safety stage, the show lock, the fit guard or the IDN oracles. The safety as-before pins (779 lines) stay (Q07-2 a).
- Re-baseline the counts against master when Phase 1 starts: param automation P4 has landed since `5ef3d8be`, and every Phase 3 plan re-measures its own feature.
