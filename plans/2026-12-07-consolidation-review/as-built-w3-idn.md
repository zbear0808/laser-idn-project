# As built: wave 3, lane `idn`

Branch `consolidation2/idn`, base `086de549`.

## Commits

- `62734ffc` refactor(idn): restore the 28 IDN spec values ccb66525 deleted, with their spec sections
- `3ef01454` chore(lint): clojure-lsp's unused-public-var skips the public IDN spec constants
- `26c6cea6` feat(callgraph): a `:keep-regex` roots the public vars whose ns/name it matches; the IDN spec constants are kept
- `af812cbd` test(idn): pin the session's sequence wrapping at 16 bits (tech-debt/07 § 8 P1)
- `fec237b8` test: delete the integration suite (tech-debt/07 P1, decision 3 ★)
- `92b9d8a0` refactor(idn): delete Hello's DAC registry, its per-DAC counters, ping and the DAC sends (D-3 ★)
- `5ba062b0` refactor(idn): delete `fragment-count`, `fragmentation-stats` and the `MAX_FRAGMENTS_PER_FRAME` cap (decision 4 ★)
- `75bcf901` chore(lint): `service-type-name`, the reader of the service-type table, stays for clojure-lsp and the call graph
- `e1e06ec1` chore(kondo): idn.hello's unused-binding exemption names only `discover-devices`' `timeout-ms`
- `baac8ecc` refactor: deslop consolidation2/idn
- `9d2027b3` docs(plans): tech-debt/07's status and as-built
- `f20a35a2` chore(callgraph): keep JFR's five REPL tools (misc lane's request, F-6 ★)
- `a72eff35` docs(idn): fragmentation's docstring names `test-support.engines/create-engine` (backend-safety lane's request)

## What was built

- **The constants:** the 28 values `ccb66525` deleted are back, reverse-applied byte for byte. Hello's command words and service types now have the section headers they lacked: IDN-Hello §2.1, §7.2 (`LINK_TIMEOUT_MS`, inline) and IDN-Stream §1.2. I checked the section numbers against the PDFs in `docs/`.
- **clojure-lsp:** `.clj-kondo/config.edn` adds `:exclude-regex #{"laser-show\\.idn\\.[a-z-]+/[A-Z][A-Z0-9_]*"}` beside the defstate `:exclude-when-defined-by`. clojure-lsp 2026.10.15 `re-matches` each pattern against `ns/name` (`clojure_lsp/feature/diagnostics/built_in.clj:139-148`).
- **Call graph:** the script had no regex keep, so I added `:keep-regex` (pattern → reason). It matches **public** vars only. There's a fixture test: `fixture.lib/SPEC_VALUE` is a root and the private `PRIVATE_VALUE` stays dead. `scripts/callgraph.edn` carries the IDN pattern.
- **Deletions (callers checked with `clj -M:callgraph callers`; only tests called them):** everything listed in tech-debt/07's As built, plus `-main`. `-main` only printed, and its text named the deleted `ping-device`.

## Tests run

- **Red, then green:**
  - clojure-lsp `diagnostics` gave 57 unused public vars, 34 of them in idn (28 were the restored constants). With the regex: 29, with every non-idn line the same. At the end of the branch: 23, none in idn.
  - `callgraph-test` failed twice (`roots`, `dead-vars`) with no `:keep-regex` support, then passed: 11 tests, 0 failures. `clj -M:callgraph dead` went from 173 rows to 135.
  - `sequence-wraps-at-16-bits-test` passed on the old code. Started from 65533 instead of 65534, it fails once, so it does pin the wrap.
- **Final run:** idn.hello, driver, fragmentation, reference, encoder-wire and wire-property; backend.idn-stream, streaming-engine, engine-wire and output-runtime-walk (default seeds); output-watch, output.discovery, docs and comments. 115 tests, 0 failures.
- **Lint and reflection:** kondo `src test scripts` reports 0 errors and 0 warnings. The reflection check passes, with every file at its baseline.
- **Unedited:** `reference_test.clj`, `encoder_wire_test.clj`, `wire_property_test.clj`.

## Deviations

- **The integration suite went too:** `deps.edn` (the `:test-integration` alias and `:test-all`'s `test/integration`), its CI step, and one line each in AGENTS.md, README.md and docs/MACOS_SETUP.md, plus `test_runner.clj`'s docstring. Its only two tests sent through the registry, and the runner fails when a directory has no tests. These files are P1's (07 § 10), and no wave-3 lane owns them. No line naming idn-mock-receiver moved.
- **Kept, not deleted:**
  - **Hello's global counter**, `wrap-channel-message`'s one-argument arity and `reset-sequence-counter!`. `streaming_engine_test.clj:37` (the backend-safety lane's file) calls that arity. See Requests.
  - **`service-type-name`:** it reads the spec table the owner keeps. Both linters now skip it.
- **Not built (refactors, not deletions; D2 builds deletions only):** the driver's `stream-log-counter`, the section headers, the three dead arities, and P1's golden. No builder changed, and the wire tests stayed green unedited.
- **`DEFAULT_CHANNEL_ID` (`idn/driver.clj`)** is upper-case, so the call graph's regex now keeps it, though it isn't a spec value.

## Requests for other lanes

- **backend-safety, or the integrator after merging:** delete `test/laser_show/backend/streaming_engine_test.clj:37`:
  `      (dotimes [_ 500] (hello/wrap-channel-message (byte-array 0)))`
  Then, in `idn/hello.clj`, delete `sequence-counter`, `reset-sequence-counter!` and `wrap-channel-message`'s one-argument arity. Make `:sequence` required, with no `(or sequence (swap! …))`. Delete `wrap-channel-message-test`'s "Auto-increments sequence" block and its `reset-sequence-counter!` call.

## What's left

- The request above.
- The rest of tech-debt/07 P1, then P2 and P3 (its As built, *Left*).
