# Halve review 05: Devices and output

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation 05 F1/F3/F9/F10/F11/F13 (`plans/2026-12-07-consolidation-review/05-output-tooling.md`), shrink 04 F1 (done), shrink-followups (`plans/2026-12-11-shrink-followups.md`), protocols (`plans/2026-12-09-protocols/00-overview.md`)

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `dev/` or `plans/`. Line counts are non-blank lines (`grep -cv '^\s*$'`).

## Start here

- **Slice today: 10,282 lines** (idn 987, output 1,455, backend 1,319, services 1,234, input 3,086, dmx 611, rekordbox 1,285, profiling 255, `java/` 50). The tests of this slice (slice 07's) are ~15,900 lines more.
- **Half is 5,141.** Same-behaviour work (K1 + K2) reaches about **1,390 (13.5 %)**, and 1,225 of that is one owner call: shorter docstrings (Q05-1). The code itself is tight: the earlier reviews have already landed most of their output-path items, and the rest are small.
- **My ★ answers to the feature cuts** (LSPS, the gamepad, the JFR recording layer, two of the three rekordbox readers) add about **960 src / 1,100 test**. That makes **~2,350 src (23 %)**.
- **Half of this slice needs the big cuts I don't ★:** the whole CDJ/rekordbox feature (another ~1,480 in the slice beyond the ★), the unwired DMX codecs (~665), Ableton Link (~410) and LTC + MIDI Clock (~490). With those, it comes to ~5,400 (52 %). That is every sync source but MTC, plus a feature the protocols plan approved on 2026-12-12. § 4 has the honest table.
- **Next is** the owner's answers in § 5. Then Phase A (§ 3) can start: it needs no answer except Q05-1.

## 1. How the slice is spent

| Part | Lines | What it is |
|---|---|---|
| Docstrings | **2,422** (ns 924 in 53 ns; fn/def 1,498 in 416 vars) | Counted by reading every form (`/tmp/docl2.clj`, a reader over each file). 626 ns lines are past a 6-line cap; 601 fn lines are past a 3-line cap (135 vars have more than 3). |
| Spec-bound wire code | ~1,550 | `idn/` (987, IDN-Stream/Hello; the reference test is an oracle), `dmx/` codecs (611) |
| Device lifecycles | ~2,300 | `input/{devices,djlink,link,gamepad,midi,osc}`, `backend/{streaming_engine,output_runtime}`, `output/addons` |
| Per-tick path | ~1,150 | `services/{frame_service,show_clock}`, `backend/multi_engine` (safety stage inside): any change of shape *needs evidence* |
| Readers | 1,285 | `rekordbox/`: three library readers (pdb 203, OneLibrary 236, XML 206), match/apply/timecode |

`clj -M:callgraph dead` (run at 5ef3d8be, output kept at `/tmp/dead05.tsv`) finds, in this slice:
- **all of `dmx/`** (611): test-only, with no caller in src or dev (`git grep laser-show.dmx -- src dev` finds nothing outside `dmx/`);
- `input/timecode_hub.clj:106-165`, the Art-Net timecode source (~55): test-only;
- `services/rasterizer.clj` (118): test-only, for the contact sheet;
- `input/djlink_sim.clj` (188): dev-only;
- about 15 small test hooks (`input/store.clj:22`, `:36`, `input/mtc.clj:153`, `input/midi_clock.clj:117`, `input/gamepad.clj:190`, `input/djlink.clj:172`, `idn/output_config.clj:33` …).

## 2. Findings

### K1: delete what nothing needs (~45 src, ~10 test)

| # | Finding (file:line) | Saving | Sev |
|---|---|---|---|
| K1-1 | **30 IDN spec constants nothing reads.** Each name appears only on its own def line in src, and never in test or dev (`git grep -w`, one hit each). They are `CHUNK_TYPE_{WAVE_SAMPLES,FRAME_SAMPLES_FIRST,OCTET_SEGMENT,OCTET_STRING,DIMMER_LEVELS,AUDIO_WAVE,FRAME_SAMPLES_SEQUEL}` (`idn/stream.clj:25-32`), five `SERVICE_MODE_*` (`:36-42`), `TAG_{BREAK,HINT_*,Z,INTENSITY,BEAM_BRUSH,WAVELEN_PREFIX}` and three colour tags (`:46-69`), `CONTENT_ID_CHANNEL_MSG_BASE` (`:19`), `SERVICE_TYPE_{VOID,UART,DMX512,MIDI,AUDIO}` (`idn/hello.clj:246-251`) and `LINK_TIMEOUT_MS` (`hello.clj:11`). The section headers that cite the spec stay. | ~30 src | Low |
| K1-2 | **Test-only hooks with one or two callers:** `output-config/compact-config` (`idn/output_config.clj:33`, 8 test refs: keep), `djlink/simulated?` (`input/djlink.clj:172`, 1), `gamepad/running?` (`input/gamepad.clj:190`, 1), `learn/waiting` (`input/learn.clj:37`). Inline the one-caller ones into their tests. | ~15 src | Low |

Not K1, though callgraph lists them: `dmx/`, the Art-Net hub source and `rasterizer` belong to the protocols plan, which is In progress and which the owner approved on 2026-12-12 (P3a builds the node that calls the codecs; P5a's rasterizer feeds NDI/CITP). They are owner questions (Q05-3), not dead code. `djlink_sim` is how an agent tests CDJ follow with no hardware: keep it.

### K2: same behaviour, less code (~1,345 src)

| # | Finding (file:line) | Saving | Sev |
|---|---|---|---|
| K2-1 | **Docstrings carry design history and contract prose.** Examples: `input/link.clj:1-55` (55 lines, with "follow-up N4's successor" and "R5"); `input/djlink.clj:1-44`; `input/devices.clj:1-39`; `backend/streaming_engine.clj:1-30` with `create-driver-engine`'s 30-line `Parameters:` block (`:106-136`); `backend/output_runtime.clj:277-312` (`status`, 35 lines); `services/frame_service.clj:341-371` (`cue-render`, 30) and `:427-473` (`generate-frames-by-zone`, 46). Much of the output prose repeats `docs/OUTPUT_DRIVERS.md` (C-1…C-12, §1.8, §3). Cap ns docstrings at 6 lines and fn docstrings at 3. Where the text is the contract, a pointer to the doc section is enough, as `output/lsps.clj:2-4` already gives one. **Q05-1.** | **~1,225 src** | High |
| K2-2 | **Frame timing's "effects" is always 0**, and `!profiler-enabled` is always true: consolidation 05 F3, **still open**. The 0 is passed at `services/show_clock.clj:107-108`; the split is stored at `profiling/frame_profiler.clj:30-45` and averaged at `:93`; the flag is at `:30`. The queue re-check is still at `:45`. | ~30 src, ~3 test | Med |
| K2-3 | **The try / `ok!` / catch / `report!` shape is written out ~11 times** on the tick path: consolidation 05 F9, **still open** (no `output-errors/guarded` at HEAD; one copy is `services/frame_service.clj:408-419`). *Needs evidence* (scorecard, contact sheet). `guard-safety` stays hand-written (safety stage). | ~25 src | Med |
| K2-4 | **Small copies in `output/addons.clj`:** consolidation 05 F11, **still open**. `resolve-drivers` swaps the context classloader by hand (`:202-223`, as `driver/with-loader` does at `output/driver.clj:423-436`); the `status` closure is written twice (`check-source`, `load-source`); `install!` repeats the jar checks. Its API-version item is moot: the API has no version now. | ~12 src | Low |
| K2-5 | **Scan-rate capabilities literal, twice:** `idn/driver.clj:177-179` and `output/lsps.clj:225-227` (consolidation 05 F13, **still open**). The IDN packet copy-out is still written twice (`idn/stream.clj:310-312`, `:337-339`; F10's remainder, now that fragmentation is gone). | ~10 src | Low |
| K2-6 | **Worker-service boilerplate written three times.** `input/devices.clj`, `input/djlink.clj` and `input/link.clj` each have the same `!runtime (atom worker/idle)` + `lock` + `open!` + a "closed? → log and drop" `submit!`/`connect!` + `run-request!` with its `current?` check + `release!` (`devices.clj:54-62`, `:258-310`; `djlink.clj:123-125`, `:487-542`; `link.clj:162-164`, `:379-432`). A `common.worker` fn (**NEW**, `(service-submit! !runtime lock label make-executor f)`) would take the closed check, the log and `execute!`. | ~40 src | Low |
| K2-7 | **Pure Link state fns that log, in a device namespace:** `enable-link!`/`disable-link!` (`input/link.clj:436-461`) return a new map and have `!` names. Move them into the timing handler (`events/handlers/timing.clj`). Shrink-followups' "kondo: handlers may not require device namespaces" waits on this move. Saves ~0 lines, and unblocks that rule. | ~0 | Low |

Earlier items, checked at HEAD: shrink 04 F1 (IDN fragmentation) **done** (`git grep -i fragment src/laser_show/idn` is empty). Consolidation 05 F1, the JFR layer, is **done as (a)**: 420 → 171 lines. Q05-4 is its option (b). The input router's extras (consolidation Q5) are **done**: `input/router.clj` is 70 lines. The IDN-as-`:driver-config` item (shrink-followups) is **still open**, about −100, and not counted here.

### K3: fewer tests

None of this slice's tests are in scope: slice 07 owns them. Each K4 row below says which tests go with it.

### K4: feature cuts (the owner decides)

Lines are src in this slice / src outside it (views, handlers, subs, css, `djlink/`) / test. The outside and test numbers are from file sizes and `git grep -l`, so they are estimates (±15 %).

| Id | Feature | Slice src | Other src | Test | On stage you lose | ★ |
|---|---|---|---|---|---|---|
| Q05-2 | **CDJ follow + rekordbox import** (`input/djlink.clj`, `djlink_sim.clj`, `rekordbox/`) | 1,948 | ~1,080 (`djlink/decks` 182, handlers 162 + 216, views 145 + 278, css 97) | ~2,860 | Shows that follow the DJ's decks, and set lists imported from a stick | (b) only the OneLibrary and XML readers: −465 / −0 / −430 |
| Q05-3 | **DMX codecs + Art-Net timecode** (unwired) | ~665 | ~10 | ~770 | Nothing today; P3a's console control later | (b) keep, wire in P3a |
| Q05-4 | **JFR recording layer**, beyond `emit-frame-event!` | ~110 | 0 (dev ~20) | 0 | Starting recordings from the REPL; `jcmd`/JMC still do it | (a) cut |
| Q05-5 | **Timecode: LTC and MIDI Clock/MMC** | ~490 (ltc 314, devices' LTC ~70, midi_clock 103) | ~250 (midi_clock_settings 114, timecode settings part, handlers) | ~550 (incl. `test_support/ltc.clj` 89) | Following LTC from an audio line, and tempo/transport from a DAW | (c) keep |
| Q05-6 | **Ableton Link** (or only its beat alignment) | 410 (alignment ~170: `link.clj:109-330`) | ~120 | ~630 (alignment ~200) | Tempo, or only phase, from Link | (c) keep |
| Q05-7 | **LSPS built-in driver** | 206 (+ ~10 in `driver.clj`) | ~5 | ~420 (`lsps_test` 232, `lsps_receiver` 170, parts) | Bridges in other languages; add-on jars cover hardware | (a) cut |
| Q05-8 | **Add-on jars** (and the contract parts only add-ons use: `:ready?`, `:status`, `:discover`, busy, loaders) | ~860 (addons 393, `driver.clj:70-125`, `:375-436` ~150, `api.clj` 95, `discovery.clj:79-161` ~95, `streaming_engine.clj` `:228-300`, `:579-602` ~100) | ~190 (`addon_settings` 120, handlers 67) + dev `jar_smoke` 103 | ~1,500 | The ILDAWave and Pangolin add-ons: real DACs (`plans/2026-11-25-manual-checks.md:119`) | (c) keep |
| Q05-9 | **Gamepad input** | 176 | ~60 (settings 25, handler/subs refs: 24 lines name it) | ~250 | Driving the show from a game controller (MIDI/OSC do the same) | (a) cut |
| Q05-10 | **Rig-card thumbnails** (the frame each laser's driver last returned) | ~90 (`streaming_engine.clj:157-206`, `output_runtime.clj:96-112`) | ~110 (`preview.clj:150-240`, `rig_strip.clj`) | ~520 (`output_thumbnail_test` 429 + rig-card parts) | Seeing on the card what was really sent; the honest-status plan chose it | (c) keep |
| Q05-11 | **OSC input** | 151 | ~190 (`osc_settings` 172) | ~200 | TouchOSC/phone control | (c) keep |

## 3. Proposed work

### Quick wins (Phase A, S each, focused tests only)

1. **K1-1:** the 30 unused IDN constants. Pins: `laser-show.idn.reference-test` (an oracle: untouched), `idn.encoder-wire-test`, `idn.hello-test`, the reflection check. −30.
2. **K2-4, K2-5:** the `addons.clj` copies and the capability literal. Pins: `output.addons-test`, `output.driver-test`, `output.lsps-test`, `idn.driver-test`. −22.
3. **K2-2:** one `:render-us` sample (consolidation F3, as written there; the status bar's "Base"/"Effects" go in slice 02's file in the same commit). −30 src.
4. **K1-2, K2-7:** inline the one-caller hooks; move `enable-link!`/`disable-link!` into `events/handlers/timing.clj`. −15.

### Medium (Phase B, after Q05-1)

5. **K2-1, the docstring cap:** one lane per directory. The rule is ns ≤ 6 lines, fn ≤ 3. A contract paragraph becomes a pointer to `docs/OUTPUT_DRIVERS.md §n`, and design history goes (git keeps it). `laser-show.comments-test` and `laser-show.docs-test` stay green. The no-comments rule is unchanged. Add the caps to that test (**NEW** check) so they stay. −1,225. Effort M, risk low: no code changes, but the review is long.
6. **K2-6:** the worker-service helper in `common/worker.clj`. Pins: `input.devices-test`, `input.djlink-test`, `input.link-test`, `common.worker-test`. −40.

### Larger (Phase C, needs evidence or an answer)

7. **K2-3:** `output-errors/guarded` (consolidation F9). Scorecard and contact sheet before and after. −25.
8. **The K4 cuts the owner picks.** Each is one branch that deletes the namespace, its handlers, views, subs, saved keys (no migration: AGENTS § No Users Yet), tests and docs together. Its pins are the suites that remain: `persistent-test`, `open-sweep-test`, the headless settings tests.

## 4. How close to half

| Kind | src | test |
|---|---|---|
| K1 | ~45 | ~10 |
| K2 | ~1,345 (1,225 of it is Q05-1) | ~5 |
| K4 at my ★ (Q05-2b, 4a, 7a, 9a) | ~957 | ~1,100 |
| **Total at ★** | **~2,350 (23 % of 10,282)** | ~1,115 |
| + Q05-2a (the rest of CDJ/rekordbox) | +1,483 (+1,080 outside) | +2,430 |
| + Q05-3a (DMX) | +665 | +770 |
| + Q05-6a (Link) | +410 | +630 |
| + Q05-5a (LTC, MIDI Clock) | +490 | +550 |
| **Total with those** | **~5,400 (52 %)** | ~5,500 |

The other route to half cuts the add-on jars (Q05-8a, −860) instead of Link and LTC. It loses the only path to the owner's non-IDN DACs, so I don't ★ it.

## 5. Order and dependencies

- Q05-1 should go before any K4 deletion lane, so that no one trims docstrings in files about to be deleted. Phase A can go first, since none of its items touch a K4 file.
- Q05-2's reader cut touches `rekordbox/read.clj:21-48` and `rekordbox/library.clj` (merge-libraries goes when only pdb is left). Slice 04 owns `djlink/decks.clj` and slice 02 owns the import dialog.
- Q05-3 and Q05-5 go against the protocols plan (`plans/2026-12-09-protocols/00-overview.md`, P2 and P3, approved 2026-12-12). A "yes, cut" means amending that plan in the same branch.
- Q05-7 (LSPS) changes `docs/OUTPUT_DRIVERS.md` §3 (a Tier-2 wire format): its contract is the deletion of the section and of `lsps_receiver`.
- Safety stage: nothing here touches it. `guard-safety`, `projector-frame` and the sanitize call in `streaming_engine.clj` (in `streaming-loop`) stay as they are.
- 60 Hz path: K2-2 and K2-3 need the scorecard; the docstring cap changes no code.

## 6. Questions for the owner

- **Q05-1. Docstring length.** In this part of the code a quarter of the lines are docstrings (2,422 of 10,282). Many retell the design's history or copy `docs/OUTPUT_DRIVERS.md`. The app behaves the same either way. (a) ★ Cap them: a namespace's at 6 lines, a function's at 3, with a pointer to the doc for the contract. −1,225 here, and likely several thousand repo-wide. A test keeps the cap. (b) Cut only history and copies of the docs, no cap: about −600. (c) Keep them. Blocks Phase B.
- **Q05-2. Following CDJs and importing from rekordbox.** Shows can follow the DJ's decks over the CDJ network, and a set list can be imported from a USB stick, read three ways: export.pdb, OneLibrary, or a rekordbox XML. (a) Remove the whole feature: −1,948 here, ~−1,080 in views and handlers, ~−2,860 test. You lose deck-following on stage. (b) ★ Keep it, but read only export.pdb, which beat-link already reads for the decks: −465 / −430 test. You lose import from a stick that has only OneLibrary, and from XML on the laptop. (c) Keep all three. Blocks Phase C's rekordbox lane.
- **Q05-3. The DMX codecs nothing uses yet.** Art-Net and sACN readers and the merge (611 lines) were built for the protocols plan's console control, but no network node calls them, and the Art-Net timecode source in Settings can never receive anything. (a) Drop P3 from the roadmap and delete them: −665 / −770 test. (b) ★ Keep them, and build P3a's node next. You approved that plan today, and a codec left unwired drifts. (c) Keep them without a date.
- **Q05-4. JFR recordings from the REPL.** The frame event stays either way. (a) ★ Delete start, dump and spike capture. `jcmd` and the `:jfr` alias record the same: −110. (b) Keep them (the first consolidation's choice).
- **Q05-5. LTC and MIDI Clock.** These are two of the five ways the app follows outside time (MTC, LTC, MIDI Clock/MMC, CDJs, Link). (a) Remove LTC and MIDI Clock/MMC, and keep MTC: −490 here, ~−250 elsewhere, ~−550 test. You lose following an audio timecode track or a DAW's tempo. (b) Remove only MMC (transport from a DAW): about −60. (c) ★ Keep both: they were built and approved on 2026-12-12.
- **Q05-6. Ableton Link.** (a) Remove it: −410, ~−120 elsewhere, ~−630 test, and the beat-carabiner dependency. (b) Keep the tempo but not "Align beats with Link": −170 / −200 test. The beats can drift off Link's downbeat. (c) ★ Keep it.
- **Q05-7. The LSPS driver.** This is our own UDP point stream for bridge programs. No bridge is known to exist, and add-on jars (ILDAWave, Pangolin) are how real DACs connect. (a) ★ Remove it: −216 / −420 test, and `OUTPUT_DRIVERS.md` §3. (b) Keep it.
- **Q05-8. Add-on jars.** (a) Remove them, leaving IDN (and LSPS, if kept): −860 here, ~−300 elsewhere, ~−1,500 test. The ILDAWave and Pangolin DACs stop working. (b) ★ Keep them.
- **Q05-9. Gamepad.** (a) ★ Remove it: −176, ~−60 elsewhere, ~−250 test, and the Jamepad dependency. MIDI and OSC pads already trigger everything a gamepad can. (b) Keep it.
- **Q05-10. Rig-card thumbnails.** (a) Remove them: −200 / −520 test. (b) ★ Keep them: they show what each laser's driver really took, which the honest-status plan asked for.
- **Q05-11. OSC.** (a) Remove it: −151, ~−190 elsewhere, ~−200 test. (b) ★ Keep it: phone and tablet control.

Reply all ★, or name the ids you'd change.

## Verification (2026-12-12)

- K2-1 docstrings: **overstated**, 1,103 not 1,225 (`verify-a.md`).
- Q05-3: DMX test-only **confirmed**; the Art-Net timecode source is wired (`timecode_hub.clj:57`, `subs.clj:349,356`, `timecode_settings.clj:17,67`, `state/domains.clj:289`, per tick from `show_clock.clj:252`): cutting it edits those files (`verify-b.md` 2).
