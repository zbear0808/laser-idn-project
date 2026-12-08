# Verify D: findings from 04 (timeline/vibes/input) and 05 (output/tooling)

**Verifier:** read-only, at `998732ea` (worktree `consolidation-review/review`, HEAD `5c56efc2`).
**Ran:** `rg` across `src test dev resources test-resources build.clj deps.edn .clj-kondo .github .agents .opencode .vscode docs scripts` and the root `*.md` files, with `plans/` left out; file reads. No tests and no kondo: no claim here needed one.

## 04 #1: the input router keeps a subscription API that only its own tests use

**Verdict: confirmed.**

- The src callers are as the finding says. `router/dispatch!`: `input/devices.clj:87`, `:132`, `app.clj:253` (passed to `gamepad/start!`), `views/key_triggers.clj:31`, `:55`, `:57`. `register-global-handler!` and `unregister-handler!`: `events/handlers/input_mapper.clj:92`, `:98`. `replace-learn-listener!` and `learn-listener-id`: `input/learn.clj:123`, `:136`. Every src or dev file that requires the router uses the alias `router` (`.clj-kondo/config.edn:67`). Nothing reaches `!router-state` from outside the file.
- I checked every var the finding calls test-only. None has a caller in `src` or `dev`:
  - `set-continuous-value!`, `get-continuous-value`, `get-all-continuous-values`: only `store_test.clj:34-39`. `clear-continuous-values!` has no caller at all.
  - `register-handler!`: only `router_test` (14 calls).
  - `dispatch-many!`, `enable!`, `disable!`, `enable-logging!`, `disable-logging!`, `enable-error-logging!`, `disable-error-logging!`, `get-event-log`, `clear-event-log!`, `on-note!`, `on-control!`, `on-trigger!`, `handler-count`: only `router_test`.
  - `on-any!`: `router_test` and `ui_test/keyboard_trigger_test.clj:38`.
  - `list-handlers`: `router_test` and `events/handlers/input_test.clj:899`.
  - `input-events/matches?` (`input/events.clj:103-110`): the router loop `:145`, and its own test `input/events_test.clj:90-93`, which the finding doesn't name.
- The finding leaves one var out. `clear-handlers!` (`router.clj:79-83`) has no src caller either, but seven test files use it as a fixture (`input_test`, `trigger_walk_test`, `devices_test`, `gamepad_test`, `osc_test`, `show_clock_test` and `router_test`). It stays, clearing only `:global-handlers`.
- "17 of 20 deftests" is about right. All 20 `router_test` deftests use `register-handler!` or `handler-count`, so the four that stay (register-global, unregister, clear-handlers, handler-error) need rewriting too.
- The overlap with plan 03 is real. `03-input-mapper.md` P3 deletes the store pass-throughs, `dispatch-many!` and `on-*` (`:121-128`; its line numbers are from `70b87435` and stale). `:260` keeps the event log, enable/disable and `list-handlers`.
- The estimate is fair. The file has 243 lines, and about 75 would be left: −168 in the router, −8 for `matches?`. The finding's "−150 src (58 of it plan 03's)" holds. Tests: −120 is fair (`router_test` is 196 lines, plus `store_test:34-39` and `events_test:88-93`).

**Lines saved:** src ~150–170 (about 58 already planned in 03 P3), test ~120.

## 04 #3: one-line setters on the MIDI, OSC and Link status maps

**Verdict: confirmed, but the estimate is too low.**

- Every site and line number matches. `midi.clj:163-165`, `:167-173`, `:175-185`, `:187-197`. `osc.clj:173-175`, `:177-181`, `:183-187`, `:189-193`, `:195-205`, `:207-209`, `:211-219`. `link.clj:437-443`, `:445-457`, `:459-462`, `:464-470`.
- Each setter has exactly one caller: `events/handlers/input.clj:62`, `:66`, `:128`, `:133`, `:137`, `:187`, `:193`, and `events/handlers/timing.clj:113` (enable-sync and disable-sync). `set-mappings`' only caller is `load-default-mappings` (`osc.clj:193`).
- The test-only and dead claims hold:
  - `osc/enabled?` is called only at `input_test.clj:38-39`;
  - Link's three queries and `link/initial-state` only in `link_test.clj:19-52` and `:70`, where `:70` builds the fixture `following` on it, so it needs an inline map;
  - `midi/connected-devices`, `midi/initial-state`, `osc/server-running?` and `osc/initial-state` have no caller anywhere;
  - `state/domains.clj:559-571` holds its own copies of the MIDI and OSC maps.
- The handler shapes hold. `:125-129`, `:184-188` and `:190-194` each let-bind and then `assoc-in`.
- **The estimate is too low.** The deleted ranges are 31 non-blank lines in midi, 40 in osc and 29 in link, about **100 non-blank src lines in `input/`** (about 115 with blank lines), not 55. About 30 of those are plan 08 §1.5's: `connected-devices`, the two `initial-state`s, `server-running?` and Link's three queries. Handlers −8 is fair (`(when channels (set channels))` moves into the handler). Tests: −45 is fair (`link_test.clj:19-52` is 34 lines, plus the `osc/enabled?` asserts).

**Lines saved:** src ~100 in `input/` (about 30 of them plan 08's) plus ~8 in handlers; test ~40.

## 04 #16: dead `recording/recording?` and `replay/sources`

**Verdict: confirmed.**

- `timeline/recording.clj:105-109` `recording?` has no caller. The only `/recording?` hits are other things: `rekordbox/apply.clj:80` (`same-recording?`) and the local `recording?` binding in `timeline/header.clj:206-229`, `:426`. Every require of `timeline.recording` uses the alias `recording`, and no file calls `recording/recording?`.
- `timeline/replay.clj:38-40` `sources` has no caller. Every require aliases it `replay`, and no file calls `replay/sources`. The `pulses/sources` hits are a different var.
- `learn-attempt/learning-target` is as the finding says: tests only.

**Lines saved:** src ~10 with blank lines (the finding says −8); test 0.

## 04 #14: `triggers/janitor.clj` is one fn with one caller

**Verdict: confirmed.**

- `triggers/janitor.clj` is 6 lines with one fn, `expired?` (`:4-6`). Its only callers are `vibes/watchdog.clj:63` and `:83` (require at `:28`), and it has no test namespace. The only other "janitor" hit is a string in `engine_test.clj:413` (a beyond-vibe source reference), not the namespace.
- A private `expired?` in `watchdog.clj` costs 3 lines and drops the require, so the net is −4 and one file.
- Add one thing: `AGENTS.md:46`'s `triggers/` row says "expiry", and should drop that word in the same commit.

**Lines saved:** src ~4 (and one file).

## 05 F1: the JFR layer

**Verdict: confirmed.** It needs the owner's decision.

- Only `emit-frame-event!` (`jfr_profiler.clj:393-420`) has a src caller: `services/show_clock.clj:106` (require at `:63`).
- Everything else is reached only through `dev/user.clj:231-311`: `start-recording!`, `stop-recording!`, `recording-active?`, `dump-recording!`, `start-spike-detection!`, `stop-spike-detection!`, `spike-detection-active?`, `spike-auto-dump!`, `status`, `print-status`, `list-recordings` and `print-recordings`. Each wrapper does `require` and `resolve`.
- The docs name these fns too:
  - `docs/PROFILING.md:41-58` and `QUICKSTART.md:113-121` (`jfr/start-recording!`, `jfr/dump-recording!`);
  - `dev/user.clj`'s docstring at `:22-28` (the finding says `:20-26`);
  - the `(comment)` block at `:350-358`.
- No skill names them (rg over `.agents` and `.opencode`), and no test calls the JFR fns.
- The `:jfr` alias exists (`deps.edn:109-110`: `name=continuous,settings=profile,maxage=5m`), and `start-recording!` builds the same kind of recording (`:80-130`, defaults `5m`/`100m`/`:profile`).
- The estimates hold:
  - **Option A** deletes `:38-196` (except the atoms the spike detector needs), `:281-384`, and the matching ns-docstring lines: about 250 src lines;
  - **Option B** keeps only `emit-frame-event!` and its delay: about 370;
  - dev: 81 lines of wrappers, plus the docstring and the comment lines.
- **Two things the finding doesn't say:**
  - `spike-auto-dump!` (save the buffer the moment a spike happens) has no `jcmd` equivalent either, so option A loses it, not only a duplicate;
  - the REPL recording starts without restarting the JVM, and `:jfr` needs a restart.
  - Both are part of the owner's choice.
- `reflection-baseline.edn:13` (13 warnings) falls by an amount I didn't check.

**Lines saved:** as stated: src 240–370, dev 75–90.

## 05 F2: `experiments/` is loaded by nothing

**Verdict: confirmed.**

- `src/laser_show/experiments/` holds `dnd_repro.clj` (142 lines) and `check_max_chroma.clj` (25 lines). `check_max_chroma.clj` ends in a top-level `(check-max-chroma 0.70)` (`:25`).
- Nothing requires either namespace. A repo-wide rg (hidden files included, `plans/` excluded) finds only these:
  - `AGENTS.md:36`;
  - `test-resources/reflection-baseline.edn:11`;
  - `.agents/skills/review-plan/SKILL.md:32`;
  - `.agents/skills/clojure-practice/SKILL.md:54`.
- `test/laser_show/reflection_check.clj:2`, `:35-36` loads every `src/` namespace through a `file-seq`, so a reflection run does execute the print.
- `.clj-kondo/config.edn`'s core-code pattern (`:150`) doesn't list `experiments`, so lint needs no change.

**Lines saved:** src 167; also one baseline line and one AGENTS.md row.

## 05 F3: `:effects-time-us` is always 0, and the status bar always shows Effects 0µs

**Verdict: confirmed.**

- `show_clock.clj:101-107` `record-render!` passes a literal `:effects-time-us 0` to `profiler/record-frame-timing!` (`:105`) and `jfr/emit-frame-event!` (`:106`). Those are the only src callers of either. `base-time-us` is the whole `render-ns` (`:117-135`).
- Everything downstream follows from that 0:
  - `frame_profiler.clj:50-52` stores the 0 and total = base;
  - `get-recent-stats` (`:136-159`) computes `avg-base` = `avg-total` and `avg-effects` = 0;
  - `show_clock.clj:148-149` publishes them;
  - `views/status_bar.clj:112-129` renders "Base" and "Effects".
- `FrameGenerationEvent.java:21-31`, `:49-53` carries the fields, and `jfr_profiler.clj:235-239` reads them back.
- `!profiler-enabled` (`frame_profiler.clj:30-31`) is read at `:48` and `:69` and written nowhere, in any file.
- `!samples` is written only by its `defonce` (`:19-20`) and the `swap!` at `:54-56`, and both leave a PersistentQueue. No test touches it through the var: the tests go through `record-frame-timing!`.
- Tests that change with it:
  - `show_clock_test.clj:716-718`;
  - `status_bar_test.clj:70`, `:84`;
  - `streaming_status_test.clj:95`;
  - `frame_profiler_test.clj:37-44`, which passes `:effects-time-us 1`.

**Lines saved:** as stated (src ~30, views ~12, test ~3–6).

## 05 F6: dead `deps.edn` keys

**Verdict: confirmed, but slightly overstated.**

- `:exec-fn` and `:exec-args` are at `deps.edn:199-202`, `:216` and `:241-244`. Nothing in the repo runs `-X:`, `exec-fn`, `exec-args` or `cognitect.test-runner.api`.
- Keep the `io.github.cognitect-labs/test-runner` deps: `test/laser_show/test_runner.clj:51` requires `cognitect.test-runner`.
- `hawk/hawk` (`:92`) appears only in `deps.edn`.
- `:java-src-paths` (`:3-4`) appears only in `deps.edn`. `build.clj:29-35` and `:68-72` name `"java"` themselves.

**Lines saved:** about 13 EDN lines (9 exec, 1 hawk, 2–3 java-src-paths), not 16.

## 05 F7: the JavaFX flags in 9 aliases, moved into the 4 platform aliases

**Verdict: confirmed.**

- The three flags appear in exactly these nine aliases, 27 lines in all:
  - `:laser-show` `:38-40`, `:repl` `:49-51`, `:probe` `:118-120`;
  - `:test` `:180-182`, `:test-integration` `:206-208`, `:test-all` `:221-223`;
  - `:test-timing` `:250-252`, `:reflection` `:284-286`, `:test-ui` `:301-303`.
- **Every command that uses one names a platform alias.** I extracted every `-M:`/`-A:`/`-T:`/`-X:` string in the repo (154, `plans/` excluded) and kept the ones that use one of the nine aliases. Only two lack `:win`, `:mac`, `:mac-arm`, `:linux`, `<platform>` or `${{ matrix.platform }}`, and both are comments in `deps.edn` itself: `:75` (`-M:dev:laser-show`) and `:108` (`-M:dev:laser-show:jfr`). Update them in the same commit.
  - **CI:** `build-and-test.yml:185`, `:196` (`'-M:${{ matrix.platform }}:…'`), `:211`, `:215`, `:219`, `:287`, `:290`, `:293` (`:linux` or `:dev:linux`); `commit-trailers.yml:142` (`:linux`).
  - **Other launchers:** `.vscode/settings.json:10` jacks in with `["win" "dev" "laser-show" "repl"]`. `scripts/` and `linux-install.sh` run no test or app alias.
  - **Spawned JVMs:** `scorecard_test.clj:87-89`, `:420` sets its own flags.
  - **Packaging:** `release.yml:199-201` (jpackage) sets its own flags, and `build.clj` uses only the basis.
- Docs and tests that touch the aliases: `QUICKSTART.md:91`'s description of `:laser-show` ("native-access") becomes stale. `encoder_wire_test.clj:106` and `docs_test.clj:115` read aliases for other things, not the jvm-opts.
- The sub-item about `:repl`'s profiler flags holds with :dev. Without :dev it changes one command: `QUICKSTART.md:87` `clj -M:win:repl` runs without `:dev`, and would lose `-XX:CompileThresholdScaling=0.1`. The async-profiler flags do nothing there, since that jar comes only with `:dev`. The change is harmless, but it is a change.
- The estimate is fair: −27 + 12 = −15 for the flags, −5 for `:repl`, −9 for the receiver comments, about −29 net.

**Lines saved:** ~29 EDN, as stated.
