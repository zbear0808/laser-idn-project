# Status f: tech-debt 06 (streaming loop) and 07 (IDN Hello)

Reviewer f, 2026-12-09, read-only, at `e842569c` (worktree `tech-debt-status`). *Read* unless marked *Ran*. Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `.clj-kondo/`.

*Ran:* `clj -M:kondo --lint src/laser_show/backend src/laser_show/idn src/laser_show/output/discovery.clj test/laser_show/backend test/laser_show/idn --parallel`: 0 errors, 0 warnings.

---

## Plan 06: The streaming loop as pure decisions

**Verdict:** open. Nothing of P0–P2 is built. Of P3, only the deletions consolidation wave 3 took (B2's move, `create-engines`) are done. The loop is the same code with its docstring stripped.

### Phases

| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P0 pins (`:clock`, golden, walk faults) | Open | `create-driver-engine` (`backend/streaming_engine.clj:127-155`) has no `:clock` option. The loop, `await-ready!` and `open-session!` read `System/nanoTime` directly (`:341`, `:356`, `:361-376`, `:292-294`, `:457-469`). No `engine_golden_test.clj` and no `test-resources/engine-calls.edn`. The walk has no `:not-ready`, `:throw-ready` or `:throw-on-error` step (grep of `output_runtime_walk_test.clj`). | All of P0 |
| P1 the step (`backend.engine-step`) | Open | No `src/laser_show/backend/engine_step.clj`, and no `:config-in-ns` entry for it. `streaming-loop` is still one `while` over five volatiles (`streaming_engine.clj:329-414`, 86 lines, down from 129 only because `0df78176` stripped its docstring). `await-ready!` is at `:283-296`. The sanitize call is at `:371`. | All of P1. The call P1 moves has changed (see Changed below) |
| P2 one run per engine map (04 #9) | Open | `start!` still refuses only while `running?` is set (`:509-510`). `close!` still clears `:thread` (`:540`). `:cancelled?` still reads the shared flag (`:456`). No `cancelled-stays-true-after-a-restart-test` or `restart-while-a-stuck-open-lives-is-refused-test`. | All of P2. New seam: `output-runtime/observe` now reads `@(:thread e)` into `:none/:new/:alive/:ended` for `projector-status` and `stuck?` (`output_runtime.clj:260-275`, `:197-206`; `bfeffbf2`). Keeping the ended thread in `:thread` changes that observation from `:none` to `:ended` |
| P3 leftovers | Partly done | Done: `create-engines` and its `state.*` requires deleted; `create-engine`/`stop!` moved to `test/laser_show/test_support/engines.clj:10`, `:49` (`11d68932`, consolidation D-2 ★). Open: see the item rows below | B7, 04 #17 (snapshot and stalled), B3, B9's pin, and the five new tests in § 8 P3 |
| P4 (B11) | Open (Future, by design) | Still four `defonce` atoms, a lock and the hook atom (`output_runtime.clj:72-88`). `status` derefs `!registry` and `!intent` separately (`:310-312`) | Nothing until its trigger |

### Findings and items not tied to a phase

| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| B1 (the loop's size) | Changed | 86 lines now, not 129 (the docstring went in `0df78176`). The outer catch is at `:384`, the two nested ones at `:395` and `:401`. The "rules' docstrings move to the step" step of P1 has nothing to move: strip-comments deleted the private docstrings | The refactor still stands. P1's docstring step is now writing the step's public docstrings fresh |
| B2 | Done | `11d68932` | none |
| B3 `record-outcome!`'s empty catch | Open | `streaming_engine.clj:194-207`, the catch at `:205`. `describe`'s non-empty catch is at `:213` | P3's `observe` fn |
| B7 `routing-log-counter` | Open | `backend/multi_engine.clj:53`, bumped at `:171` before the logging check at `:172-173` | P3 |
| 04 #17: `report-skips!` copies the error map | Open | `multi_engine.clj:79-91`; `output-errors/snapshot` at `:82`. `output-errors/failing-key?` doesn't exist (`backend/output_errors.clj:102-110`) | P3 |
| 04 #17: stale tick throws an ex-info | Open | `stalled` at `multi_engine.clj:110-113`, thrown at `:201` inside the provider's try (`:192-213`) | P3 |
| B9's pin (`status-thread-survives-an-error-test`) | Open | Not in `output_lifecycle_test.clj`. The catches are now at `output_runtime.clj:143`, `:157`, `:192`, `:341`; `scheduleWithFixedDelay` at `:348` | The pin |
| §1.6 E (`:ready?` throws plainly) and a throwing `:on-error` | Open (untested) | `rd/recording-driver` supports `:fail-ready?` (`test/laser_show/output/recording_driver.clj:59`, `:119`), but its only use is `{:reopen? true}` (`streaming_engine_test.clj:758`). No test makes `:on-error` throw | P0's golden scenarios `:ready-throws` and `:on-error-throws` |
| The sanitize call (decision 2's subject) | Changed | Item 1.3 / 04 MR1 landed first, as consolidation F-5 (`63d229e6`): the call is now `(frame-rules/sanitize-frame (or frame (t/empty-frame)) max-points)` (`:371`), with `:max-points` from `driver/frame-limit` (`:150`). The plan's seam order "P1 first; 1.3 then edits the produce action" is reversed | P1 moves the two-argument call. Decision 2's wording and § 10's 1.3 row need updating |
| Engine timings `^:const` (Start here) | Done | `1c0862b0`: `REOPEN_MS`, `CLOSE_MS` and `STOP_JOIN_MS` are plain `def`s (`:52`, `:57`, `:532`), and `reopen-error-closes-and-reopens-test` rebinds `REOPEN_MS` (`streaming_engine_test.clj:751`). `READY_POLL_US`, `KEEPALIVE_*`, `MAX_GAP_MS` are still `^:const` | none for the plan |
| `update-stats`, `max-gap-ns` "tests call them by var" | Changed | Both are now private (`:298`, `:100`); tests reach them through `#'se/update-stats` (`streaming_engine_test.clj:109`) and `#'se/max-gap-ns` (`:437`) | The plan's "public, called by var" wording |
| Handed over: the sleeps in `streaming_engine_test.clj` and `output_lifecycle_test.clj` | Partly done | *Ran* grep: 15 and 11 `Thread/sleep` (both 15 at `70b87435`). 09 P1's `test-support.wait` (`until`, `holds-for`) has landed (`517d4ba1`) | Replace the rest on the branch that rewrites the tests |
| Handed over: the three red `^:timing` lifecycle tests (config 272–279 ms apart) | Done | The cause was the driver's `config-due?` look-ahead, not the fake DAC. Fixed by test-pyramid follow-ups item 1, A + D (`036e6171`, merged `ff2abdcb`): `config-due?` takes `last-send-ns` (`idn/driver.clj:68-80`), and `slow-projector-rate-test` states the limit (`output_lifecycle_test.clj:546`) | none. Note it's a wire change made after the plans were written, so any golden is recorded on today's code |
| 09's wrong-arity `streaming-loop` redef | Done | `8fb9ce4c`: `(fn [_ _ _])` (`streaming_engine_test.clj:209`) | none |

### Dependencies and blockers

| Depends on | Landed? | Evidence |
|---|---|---|
| Plan header: none | n/a | |
| tech-debt/05's ticks (overview § 4.4: "06 P1–P3, after 05's ticks"; § 10: "05's move first", P3) | No | 05 is Proposed. Only its P3 deletion landed (`725ab8e8`, `modulation_diagnostics`). `show-time/latest`, `stale?` and `frame-signal` are still in `animation/show_time.clj:693`, `:710`, `:763`, called from `multi_engine.clj:197`, `:200`, `:244` |
| tech-debt/09 P1 (shared test helpers) | Yes, the wait ns | `517d4ba1` |
| frame-copying/p4-encode (`sanitize-frame`'s body) | Yes | `plans/2026-12-02-encode-garbage.md` Done, `6cc63379` |
| Item 1.3 (04 MR1) | Yes, before P1 | `63d229e6` (F-5). Reverses the planned order |
| honest-status (`:reply` in `engine-status`) | No | `plans/2026-12-03-honest-status/00-plan.md` Proposed; `engine-status` is now `(projector-status (observe e) …)` (`output_runtime.clj:277-278`), so its cited `:261-290` has moved |
| wave-3 blockers (performance-recording, frame-copying/2 and /4, cdj-follow-gaps G1) | Not this plan's | Overview § 3 lists "none" for 06 |

### Decisions

| Id | Still open? | Evidence of an answer |
|---|---|---|
| 06.1 (tier 2: drivers still work) | Open | No answer in `plans/` or `git log --grep`. Overview § 5 lists it as needing a real answer |
| 06.2 (the sanitize call moves; safety stage) | Open | Same. Its text now quotes the wrong call (see Changed) |
| 06.3 (04 #9 as P2) | Open | No answer found |
| 06.4 (B11 Future) | Open | No answer found |

### Stale in the plan

- Status line still says "Last verified against `70b87435`"; file sizes: `streaming_engine.clj` 620 lines (not 888), `multi_engine.clj` 244 (not 346), `output_runtime.clj` 458 (not 467).
- Every `streaming_engine.clj` citation drifted. At HEAD: `streaming-loop` `:329-414`; volatiles `:341-347`; `while` `:352`; sanitize `:371`; catches `:384`, `:395`, `:401`; `await-ready!` `:283-296`; `update-stats` `:298-327`; `max-gap-ns` `:100-104`; `record-outcome!` `:194-207`; `open-session!` `:450-480`; `:cancelled?` `:456`; `drop-session!` `:482-487`; `run-engine` `:489-499`; `start!` `:501-529`; `close!` `:536-541`; `stop-all!` `:543-563`.
- `multi_engine.clj`: `routing-log-counter` `:53`, bumped `:171`; `report-skips!` `:79-91`; `stalled` `:110-113`; provider `:192-213`; `guard-safety` `:119-129`; `projector-frame` `:153-162`; `engine-inputs`' clamp `:74`.
- `output_runtime.clj`: catches `:143`, `:157`, `:192`, `:341`; atoms `:72-88`; `status` `:280-326`.
- Decision 2 and § 10 quote `(or frame (t/empty-frame))` with one argument, and put item 1.3 after P1. Both are now wrong (`63d229e6`).
- § 9's B2 line and § 1's B2/`create-engines` are done (already marked); § 3 still calls `update-stats` and `max-gap-ns` public.
- P1's "the rules' docstrings (`:510-540`, `:117-137`) move to the step": those docstrings no longer exist.
- Handed-over sleeps: lifecycle is 11, not 15. The red `^:timing` item is resolved (`036e6171`).

### Recommended next step

Get the owner's answers to 06.1–06.4, with decision 2's text corrected for the two-argument call. Then build P0 alone: the `:clock` seam plus the 14-scenario golden. It changes no behaviour, and the golden unblocks consolidation 07's backend fake-DAC helpers. 05's ticks gate only P1–P3.

---

## Plan 07: IDN Hello: the dead half out, the codec apart from the sockets

**Verdict:** partly done. P1's deletions, the global counter, the always-true guard and the section headers are gone. P1's other refactors and the golden are left, and P2 and P3 are untouched.

### Phases

| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P1 the dead code out | Mostly done | Registry, ping, DAC sends, `-main`: `92b9d8a0`. Fragment cap, `fragment-count`, `fragmentation-stats`: `5ba062b0`. Integration suite: `fec237b8` (no `test/integration/`, no `test-integration` in `deps.edn` or `build-and-test.yml`). Sequence-wrap pin: `af812cbd`. Global counter, one-argument arity, `reset-sequence-counter!`, the `streaming_engine_test` line: `2cde1f6f`. Always-true guard: `6ebb83ce`. Section headers: only spec headers are left (`hello.clj:13`, `:259`; `idn/driver.clj:29`; `fragmentation.clj` 0), via `0df78176`. `hello.clj` is 410 lines (from 897) | (1) `stream-log-counter`: still shared and bumped every frame before the flag check (`idn/driver.clj:132`, `:145`, `:151-152`). (2) The three dead arities: `create-udp-socket [port]` (`hello.clj:55-56`, reached only by `hello_test.clj:197` `create-udp-socket-test`), `send-packet`'s `log-fn` (`:64-72`), `receive-packet`'s 5 s default (`:74-76`). (3) The golden (`hello-golden-test`, `hello_golden.edn`): not recorded. (4) `.clj-kondo/config.edn:162-163`'s `unused-binding` exemption for `discover-devices`' `timeout-ms` (that goes in P3) |
| P2 codec apart from sockets | Open | No `idn/udp.clj` or `idn/discovery.clj`. `hello.clj` still imports `java.net` (`:7`) and logs (`:89`, `:295-368`). Callers: `idn/driver.clj:40`, `:157`, `:177-178`; `output/discovery.clj:20`, `:73` | All of P2. Its `DEFAULT_PORT` step is done another way: `6ebb83ce` gave the port one name, `stream/IDN_PORT`. `DEFAULT_TARGET_MTU` is still 1400 twice (`idn/driver.clj:32`, `fragmentation.clj:23-25`; read by `output/driver.clj:195`) |
| P3 scan inside its deadline (item 2.2, 04 MR4) | Open | `discover-devices` still never reads `timeout-ms` and ends on the first quiet second (`hello.clj:283-319`, receive at `:299`). It still asks each unit's map in turn, each on its own socket (`:321-371`, `:389-410`). `idn-devices` still scans only `broadcast-address` with `timeout-ms 1000` (`output/discovery.clj:59-73`). The scan still drops a late discoverer whole (`:145`, `:154-161`). The call pins still expect `["255.255.255.255" 3000 1000]` (`events/core_test.clj:924`, `:1041`; `ui_test/discovery_drivers_test.clj:117`) | All of P3 |

### Findings and items not tied to a phase

| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| § 1/§ 4 deleting `LINK_TIMEOUT_MS`, the service types, `service-type-names`/`-name` | Obsolete | The owner kept every spec constant (consolidation 12 § 10b). Restored `62734ffc`; lint and call graph skip them (`.clj-kondo/config.edn:104-107`, `scripts/callgraph.edn:17`, `:23`) | none (the plan already says so) |
| `ping-device` (consolidation D-3) | Done | Owner chose D-3 (b), delete it and write a fresh ping with the Test button (`13-features-plans.md:23`). Deleted in `92b9d8a0` | honest-status still cites `ping-device` (07 § 10 seam): update that plan when it's next touched |
| `wrap-channel-message`'s `:or {client-group 0}` and docstring (review-w3-output #4) | Partly done | The docstring now says `:sequence` is required (`hello.clj:118-134`). `:or {client-group 0}` is still at `:134` (AGENTS § Defaults) | Make the defaults explicit at the two driver calls, or keep the one `:or`. Small, fits P1's rest |
| § 9 "Not here": `last-truncation-warn-ms` / `limit-points` (`idn/stream.clj:292-302`, called `:331`, `:371`) | Changed | Both things it waited for have landed: frame-copying p4 (`6cc63379`) and item 1.3 (`63d229e6`). `driver/frame-limit` cuts IDN frames to one message before the driver (`output/driver.clj:228-241`), so the app no longer reaches the cut (review-w3-output #3) | Unblocked. Delete `limit-points`' cut, or route it through `cut-frame`. It changes no byte the app sends |
| Consolidation 05 F10 (IDN packet writers) | Waiting on 07 | Consolidation 00-overview § 3, § 4: "after tech-debt/07 P1". `fragmentation.clj` is no longer contended by p4 | Lands after P1's rest (or folded into it), under the golden |

### Dependencies and blockers

| Depends on | Landed? | Evidence |
|---|---|---|
| Plan header: none | n/a | |
| frame-copying/p4-encode (golden holds the encoder's bytes) | Yes | `6cc63379`. No longer a moving seam |
| IDN config cadence fix (not in the plan) | Yes | `036e6171` changed `config-due?` (`idn/driver.clj:68-80`), and with it which frames carry the config. The golden must be recorded on this code, which is already HEAD |
| idn-mock-receiver pin | Unchanged | `eb3a1aa` in five aliases (`deps.edn:105`, `:193`, `:220`, `:245`, `:315`) |
| wave-3 blockers | Not this plan's | Overview § 3 lists "none" for 07 |

### Decisions

| Id | Still open? | Evidence of an answer |
|---|---|---|
| 07.1 (tier 2: every datagram byte-identical) | Open | No explicit answer. The owner's "D2: go … build only their deletions" (consolidation 12 § 10b) covered deletions, not the golden or the refactors |
| 07.2 (`idn.udp`, `idn.discovery`) | Open | No answer found |
| 07.3 (delete the integration suite) | Answered ★ | Built under consolidation D2 "go" (`fec237b8`, "decision 3 ★") |
| 07.4 (delete `MAX_FRAGMENTS_PER_FRAME`) | Answered ★, extended | `5ba062b0` ("decision 4 ★"). Consolidation 10-dead-output § 3.5 ★ also deleted `fragment-count` and `fragmentation-stats` |
| 07.5 (item 2.2 as P3) | Open | No answer found |
| 07.6 (scan ends at budget or after a quiet second) | Open | No answer found |

### Stale in the plan

- Status line: say also that the global counter (`2cde1f6f`), the always-true guard (`6ebb83ce`) and the section headers (`0df78176`) are done. The "Left of P1" list should drop them.
- § 1's line numbers are all old (897-line file). At HEAD: sockets `hello.clj:50-90`; scan and map requests `:92-116`; `wrap-channel-message` `:118-139`; parsers `:141-257`; `discover-devices` `:283-319`; `enumerate-device-services` `:321-371`; `filter-laser-services` `:373-387`; `discover-devices-with-services` `:389-410`.
- `idn/driver.clj`: `create-udp-socket` `:40`; `wrap-channel-message` `:149`, `:173-174`; `send-packet-to` `:157`, `:177-178`; `stream-log-counter` `:132`, `:145`; `DEFAULT_PORT` no longer exists; `DEFAULT_TARGET_MTU` `:32`.
- `output/discovery.clj`: the require is `:20`, the call `:73` (with `timeout-ms 1000`); `broadcast-addresses` `:50`; the late-discoverer drop `:145`, `:154-161`.
- Call-pinning tests: `core_test.clj:924`, `:1041` and `discovery_drivers_test.clj:117` (not `:1019`, `:1135`, `:131`). Redefinitions: `core_test.clj:885`, `discovery_drivers_test.clj:68`, `discovery_test.clj:47`, `streaming_engine_test.clj:68-69`, `:406`, `engine_wire_test.clj:216`, `:235`, `hello_test.clj:167-168`.
- `.clj-kondo/config.edn:15`'s exclusion is gone; the `device-io` regex is at `:156`; the unused-binding exemption is at `:162-163`.
- § 8 P1's deleted-tests list is done, except `create-udp-socket-test`'s second half (the `[port]` arity).
- `streaming_engine_test.clj:38-39` (the global counter's lines) is gone.
- § 9: the `last-truncation-warn-ms` item is unblocked (see above).

### Recommended next step

Get the owner's answers to 07.1 and 07.2. Then finish P1 in one small branch: the golden first, recorded on today's code; then `stream-log-counter`, the three dead arities, and optionally `limit-points`' unreachable cut. P2 follows, then P3, once 07.5 and 07.6 are answered.
