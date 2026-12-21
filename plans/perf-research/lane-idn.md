# Lane idn: :warn-on-boxed in idn/ and dmx/

All of `idn/driver`, `idn/hello`, `idn/output_config`, `idn/stream` and `dmx/{artnet,bytes,edges,merge,sacn}` now set `*warn-on-reflection*` and `*unchecked-math* :warn-on-boxed`. `idn/frame_rules.clj` (the safety stage) stays out of scope: it was already opted in.

| File | Boxed warnings before | After |
|------|----------------------|-------|
| idn/stream.clj | 21 | 0 |
| idn/hello.clj | 7 | 0 |
| idn/output_config.clj | 4 | 0 |
| idn/driver.clj | 3 | 0 |
| dmx/artnet.clj | 2 | 0 |
| dmx/bytes, edges, merge, sacn | 0 | 0 |

There was no reflection in these files, and the baseline is unchanged.

How they were fixed: `^long` return hints on `bytes-per-xy`, `bytes-per-color`, `bytes-per-sample`, `service-config-size` and both `packet-size-*` fns. `^:const` on the stream header sizes and `op-dmx`. `(long …)` coercions on the header writers' args, the `range` indices in hello, a `loop` result, the counters and an atom read.

Behaviour notes:
- `frame-duration-us` is now `(long (/ 1000000.0 (double fps)))`. It gives the same result for every positive fps. For fps 0 it now returns Long/MAX_VALUE where it used to throw ArithmeticException.
- The driver's log counter uses `rem` where it used `mod`. Both give the same result for a positive counter.

Tests: 13 dmx and idn namespaces plus backend.idn-stream-test pass (110 tests, 690 assertions). Kondo and the reflection check are clean.
