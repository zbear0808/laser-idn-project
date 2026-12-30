# Real-time priority on Linux, with a guard

**Status:** Built, to be reviewed and merged; branch `linux-priority/build` · **Tier:** 1 · **Approved:** 2026-12-30. Evidence: `10-priority-linux-windows.md` on the jitter-budget branch.

**Today:** `raise!` leaves Linux alone (`common/process_priority.clj`), so another program's burst used 82 ms of a 16-laser FB4 queue. With the clock and senders real-time the worst was 5.5.

## Steps
1. **Split, same behaviour:** `process_priority.clj` keeps the calls, one atom and `warn-once!`; `process_priority/{ffi,windows,macos}.clj` hold the systems.
2. **`process_priority/linux.clj` NEW** (who is raised, when) over **`linux_api.clj` NEW** (kernel, RealtimeKit, handler).
   - `real-time!` takes a role, `:clock` or `:sender`, and on Linux only signs the thread up. An ordinary thread, `process-priority`, does the asking, so nothing slow or failing runs in the clock or an engine.
   - `real-time-after!` NEW: `app/start!` hands over the warm-up's promise; nobody is raised before it is delivered.
   - A pass, on a sign-up and each second: kernel first, else RealtimeKit; round robin with reset-on-fork: watchdog 14, clock 12, senders 10. One refusal lowers all.
3. **The guard.** A thread that runs 50 to 85 ms without a wait puts all back to ordinary; they are asked for again after 10 s, doubling, once every one has waited.
   - **SIGXCPU (RealtimeKit only):** 52 bytes of machine code that lower the thread and set the limit again. No Java: a signal can land in compiled code or a collection, where an upcall crashes, and `sun.misc.Signal` needs an ordinary thread to run first. x86-64 only; elsewhere RealtimeKit isn't used.
   - **Watchdog thread (both ways),** every 20 ms: CPU time used since the thread last waited.
4. **Package:** `postinst` writes `limits.d/lasershow.conf` (`@lasershow - rtprio 14`), makes the group and adds the installing user; on Pop!_OS also an exemption for our program from system76-scheduler. `postrm` undoes all three.
5. **Docs:** `PROCESS_PRIORITY.md`, `INSTALL.md`, manual check.

## Rules
| Case | Result |
|---|---|
| Kernel refuses, 17 threads and the watchdog, RealtimeKit grants 18 | all 18 real-time |
| It refuses one | all ordinary, one warning; not asked again for these threads |
| One laser more than fits | all ordinary, one warning; asked again when lasers go |
| The class is taken away | asked again within a second, at most 25 asks in 20 s; else all ordinary until then |
| The guard acts | all ordinary, one warning, back after 10 s |
| No RealtimeKit, no libsystemd, a throw | one warning, as today |

**Tests:** `common.process-priority-test` (rows), `common.process-priority.linux-test` **NEW** (the table, over a fake kernel), `common.process-priority.linux-guard-test` **NEW** (`^:os-specific`, a child JVM: SIGXCPU survives; a stuck thread; refused told from broken).

## As built

Measured at `ccd2ad548` and later; the numbers are in `docs/PROCESS_PRIORITY.md` § Linux. Scripts and data: `pop-os:~/bench/linux-priority/`.

**Differs from the brief or the first trial** (`10-priority-linux-windows.md`)
- `real-time!` takes a role, and `real-time-after!` is a fourth call: Linux needs an order and the warm-up's end.
- The handler is machine code, not Java. `sun.misc.Signal` acted up to 147 ms into the 200; this one 49 to 56.
- The first trial started the app under a `chrt`, which system76-scheduler spares; these runs didn't, so they show the class being taken each minute.
- An unanswered ask is repeated, three times at most: RealtimeKit's daemon was killed after 1554 grants during IDN run 2 (kept in the table; run 3 was added with the fix).
- The watchdog looks every 20 ms; at 10 it cost 1.5 % of a core. The FB4 table's runs had it at 10.

**Tests:** `linux-test` (9 rules broken by hand: 8 turned it red, the ninth was code that could not run, removed), `linux-guard-test` and `process-priority-test` green on pop-os with RealtimeKit; in a container without it the child says refused. The jpackage `.deb` installed and removed in an Ubuntu 22.04 container; the scripts through 9 cases there.

**Models:** `streaming_engine.clj` changed one argument, the role. `show_clock.clj` also changed `run-clock`'s park: a late tick waits 0.1 ms before the next. The safety model's `Tick` is `tick!`'s read and publish, which is untouched, and it has no time between ticks; the lifecycle model has no clock. So no modelled step changed. `app.clj` hands on the warm-up's promise.

**Left:** `H36` in the manual checks (the group after a real login, the exemption, a stock Ubuntu). `release.yml`'s new checks run at the next release build.

### After the four reviews

| Finding | Reproduced | Fix |
|---|---|---|
| 1 Inherited limit | Container, `rttime` 200 ms, the kernel's grant: exit 137 | `f2d053cd2`: guarded whoever grants; a soft limit alone is lifted |
| 2 The count is kept | A 95 % busy clock: rests of 10, 20, 40, 80 s | `38d34553c`: a trip within 45 ms of CPU since the raise isn't a strike |
| 3 Overloaded clock | 12 ticks of 17 ms, no wait between; 850 ms by arithmetic | `224ff08e7`; strikes fall in `38d34553c` |
| 4 Total load | 8 threads wanting 6 cores of 2 | `97a7e7cfc`: half of the cores, over 1 s |
| 5, 7 Refusals | Over the fake kernel | `107fc9f88` |
| 6 Hung sender | Over the fake kernel | `38d34553c` |
| 8 Package | 8 cases through dpkg in a container | `73d71e3e4`: markers in `/var/lib/lasershow` |
| 9, 10, 12 Docs | | the commit of this note |
| 11 Tests | | `260e79bf0`; `linux-guard-test` green on pop-os with RealtimeKit and in the group's container |

- **No cap on the number of lasers through the group:** 96 were clearly better on this computer's 8 threads (3 bursts of 34 at 8 ms or more, against 34). The load guard is the cap: on 6 threads it put them back, and the run was little better than without.
- **A sender that is overloaded by itself** (a frame longer than its interval) still runs on and trips the guard. Left: it needs one laser's frame to cost over 16 ms of CPU, and the fix would touch the modelled loops.
