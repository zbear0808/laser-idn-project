# As built: consolidation/del-output

**Lane:** `del-output` (brief-wave2.md). **Base:** `7d1bb437`. **Worktree:** `../laser-idn-worktrees/consolidation-del-output`.

## Commits

| Commit | Subject |
|---|---|
| `ccb66525` | refactor(idn): delete the 28 IDN spec values nothing reads (consolidation D1, D-1) |
| `3a9eaeaa` | refactor(idn): delete stream and output-config leftovers no one calls (consolidation D1, 10-dead-output) |
| `430a465f` | refactor(idn): delete stream's self-decoder; its tests read with idn-mock.wire (consolidation D1, 10-dead-output §3.3) |

What went:
- **D-1, 28 spec values:** in `idn/stream.clj`, `CONTENT_ID_CHANNEL_MSG_BASE`, 5 chunk types, 6 service modes, 7 tags and 3 wavelengths; in `idn/hello.clj`, `LINK_TIMEOUT_MS` and 5 service types. Each had exactly one occurrence (its def) in `src test dev test-resources`.
- **Leftovers:** stream's `DEFAULT_CHANNEL_ID`, `max-points-for-size`, `default-graphic-tags` (the tag pin now names `tags-16bit-xy-8bit-color`), `empty-frame-packet` (the header test calls `frame->packet` with `(t/empty-frame)`), `output-config/point->output-values` and its test.
- **Self-decoder:** `validate-packet`, `packet-info`, `parse-channel-message-header`, `parse-channel-config-header`. Their assertions now go through `idn-mock.wire/decode-all` and `check`, using the **NEW** `test/laser_show/test_support/idn_datagrams.clj` (`datagrams` wraps channel messages in Hello headers, sequence from 1). `parse-sequel-header-test` went: it tested the parser. The sequel's CCLF stays pinned by `fragmentation-test`, and a whole chunk's config by `encoder-wire-test` and `channel-config-header-test`.

Callers: nothing under `idn/ output/ backend/ profiling/` or their tests changed between `998732ea` and the base (`git diff --stat` was empty). Every name was `rg`'d at HEAD before it was deleted.

## Tests

All focused, all green:
- `ccb66525`: `backend.idn-stream-test`, `idn.hello-test`, `idn.reference-test`, `idn.encoder-wire-test`, `idn.driver-test`: 40 tests, 0 failures.
- `3a9eaeaa`: `backend.idn-stream-test`, `idn.output-config-test`, `idn.reference-test`, `idn.encoder-wire-test`: 29 tests, 0 failures.
- `430a465f`: `backend.idn-stream-test`, `idn.fragmentation-test`, `backend.streaming-engine-test`, `idn.reference-test`, `idn.encoder-wire-test`, `idn.wire-property-test`: 67 tests, 0 failures.
- `comments-test` and `docs-test`: green.
- kondo `src test` at warning: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed. No baseline line changed, since no output-path file had a count.

No red runs: these commits only delete code, so no behaviour changed.

## Deviations

- The validity checks are now stronger than `validate-packet` was, since it compared only total size with length:
  - `idn-stream-test/packet-validation-test` runs the full `wire/check` over a configured frame and an unconfigured one. Its frame got a blank first point so that it keeps Stream §6.2.
  - The fragmentation validity tests run `wire/check :skip [:frame]`, because their test frame's first point is lit.
  - `large-message-test` runs its lone packets through `wire/check` and asserts there is no `:message-size` problem.
- `service-type-names`/`service-type-name` stay. They use literal numbers, not the deleted constants, and their row belongs to tech-debt/07 P1 (D2).
- `deslop` pass: nothing to change, so there is no deslop commit.

## Left

- **tech-debt/07 P1:** Hello's registry cluster, `service-type-name(s)`, `fragment-count`/`fragmentation-stats`/`MAX_FRAGMENTS_PER_FRAME`.
- **tech-debt/06 P3:** `create-engines`, and the `se/create-engine`/`stop!` move, which frees `idn/driver/DEFAULT_CHANNEL_ID`.
- **A follow-up for `idn-datagrams/datagrams`.** These tests still build the same datagram shape by hand: `encoder_wire_test`, `wire_property_test`, `output_watch_test`, `ui_test/addons_settings_test`. The first two are this lane's area, but they weren't on its list. The last two belong to other areas.
