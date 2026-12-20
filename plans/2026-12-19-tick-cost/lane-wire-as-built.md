# Lane A, the wire: as built

**Branch:** `tick-cost/wire`, from `tick-cost/integration` at `06ef2524`. **Report:** `plans/2026-12-19-tick-cost-review/04-idn-packet.md` (P1–P4).

## Commits

| Commit | What |
|---|---|
| `725c0ad3` | The golden, recorded on the unchanged encoder: `test-resources/idn/encoder-edge-golden.edn` and `laser-show.idn.stream-test/every-layout-edge-values-match-the-golden-test` |
| `75faf30a` | P1 + P3 in `stream.clj`: `point-writer` (four writers), `encoder`, `write-message!`, `max-samples`; `frame->packet*` as wrappers. `output_config.clj`: `xy->16`, `xy->8`, `color->16`, `color->8`, shared with `normalized->output-*` (depth now `^long`) |
| `7f39b8ed` | P2 + P3 in the driver: the encoder and one `DatagramPacket` built in `open`, the Hello header written into bytes 0–3 of the session buffer (`hello/put-packet-header!`, `HEADER_SIZE`), no packet vector, `doseq` or `{:sequence}` map. `writer-is-chosen-once-per-session-test` |
| `8d0197d7` | P4: the stream-log counter counts only while logging is on |

## The golden

Seven configs: the four layouts as records (`standard`, `default`, `compact`, `(make-config 16 8)`), and three plain maps: `16/8`, `12/12` and `12/16`. A depth that isn't 16 encodes as 8 bits, but its tags are still 16/8's, and the golden pins that as it is today.

For each config:
- Hex of whole datagrams for an edge frame (160 points), with and without the configuration. The frame has NaN, ±Inf, −0.0, ±1, `nextUp`/`nextDown` of ±1, ±1.5, ±1e300, `MIN_VALUE`, the rint halves (k+0.5)/127, the k/32767, k/255 and k/65535 edges and `nextDown` of each, k/127 ± 1e-12, and Long, Integer, Float, Ratio and BigDecimal channels. Its other point shapes are a 6-value vector, `vector-of`, a subvec and an int-keyed map.
- Header variants: single-scan, channel 63, a timestamp past 32 bits, a duration past 24 bits, close with service 7, and empty frames.
- SHA-256 of a 20,000-point frame, cut, with and without the configuration.
- SHA-256 of a seeded sweep of 200 random frames per path.
- SHA-256 of each datagram of a real driver session (`open`, then `send-frame!` at 0, 1, 2, 3 and 250 ms on a fake clock to a loopback fake DAC, then `close!`), so the session path is pinned as well as the wrappers.

`record-encoder-edge-golden!` rewrites the file.

## Tests run (focused, `clj -M:mac-arm:test -n …`)

- Red, then green:
  - `writer-is-chosen-once-per-session-test`. Red: `No such var: stream/point-writer`.
  - `laser-show.idn.driver-test/frames-count-for-the-stream-log-only-while-it-is-on-test`. Red: `(not (= 451 456))` with logging off.
- Green on the final tree, 133 tests and 12,958 assertions: `stream-test`, `reference-test`, `encoder-wire-test`, `wire-property-test`, `backend.idn-stream-test`, `output-config-test`, `hello-test`, `idn.driver-test`, `output.driver-test`, `sample-format-test`, `engine-wire-test`, `ilda-export-test`, `output-watch-test` and `fake-dac-test`.
- Also green, 144 tests: `streaming-engine-test`, `output-lifecycle-test`, `events.core-test` and `discovery-test`.
- The golden stayed green at every commit. Commit `75faf30a` was tested alone, with the driver changes stashed.
- Checks:
  - kondo on `src test` at `--fail-level warning`: 0 errors, 0 warnings.
  - `clj -M:mac-arm:reflection`: passed, baseline unchanged.
  - Loading the four files with `*unchecked-math* :warn-on-boxed`: no reflection, and no boxed math in the writers. Some boxed math is left in the per-frame header writers, which are untyped as before.

## Deviations

- **The send seam.** `hello/send-packet-to` keeps its name and its four arguments, but the second is now a `DatagramPacket`: `(socket packet address port)`. It sets the address and port and sends. That way the redefs in `streaming_engine_test.clj` and `engine_wire_test.clj` (other lanes' files) still see every send, unedited.
- **Points that aren't `Indexed`.** Each writer reads through `.nth` on an `Indexed`. A point that isn't one, such as an int-keyed map, which passes sanitize today, is first read through `IFn` into a vector. That keeps its bytes as they were, and the golden pins it.
- **Channel and service.** The encoder also holds the channel id, service id and service mode. They are fixed per session, and holding them cuts `write-message!`'s positional arguments to 9.
- **`create-packet-buffer`** has a new 1-arity that takes headroom. The driver's buffer is `0xFF00 + 4`, so a full-size message fits after the header.

## Left

- None of the speed claims is measured yet (*unverified*): P1's 7–8 ms, and P2's ~8 KB a frame. The integrator's `:encode-200` scorecard case and the stage probe should time the session path (see Requests).
- P5, the UDP send itself, was out of scope.

## Requests for the integrator

The scorecard's `:encode`/`:encode-200` (`test/laser_show/perf/scorecard_test.clj:99-103`) and the stage probe's packet column (`test/laser_show/perf/stress_test.clj:103-113`) still time the wrappers, which now build an encoder and copy per call. To time what engines run, build once and time the write:

```clojure
(let [enc (stream/encoder output-config/standard-config 0 0 stream/SERVICE_MODE_GRAPHIC_DISCRETE)
      buf (stream/create-packet-buffer hello/HEADER_SIZE)]
  (fn [frame]
    (stream/write-message! buf enc frame hello/HEADER_SIZE 1000 40040 false false false)
    (hello/put-packet-header! buf hello/CMD_RT_CHANNEL_MESSAGE 0 1)))
```
