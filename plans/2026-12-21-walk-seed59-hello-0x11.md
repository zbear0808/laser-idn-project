# Walk flake: a fake DAC sees Hello 0x11 (seed 59)

Status: open, not reproduced.

Seen once in `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test` on `perf/warn-on-boxed` (fcbef0c7): seed 59, step 16, fake DAC 1 got `command 0x11` (CMD_SCAN_RESPONSE, `idn/hello.clj:22`) from port 59947, which the walk's sender never sends. `OUTPUT_WALK_SEED=59` passed 3 times and a second 200-seed sweep passed; the branch's diff to `idn/hello.clj` is coercions only.

Lead: a scan response from another socket on loopback (a fake DAC answering a scan, or a reused port) reaching the fake DAC's receive socket. Check how the walk's fake DACs and any scan in the walk pick ports, and whether the fake DAC should filter by sender.
