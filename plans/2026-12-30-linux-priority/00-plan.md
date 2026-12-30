# Real-time priority on Linux, with a guard

**Status:** In progress, branch `linux-priority/build` · **Tier:** 1 · **Approved:** 2026-12-30. Evidence: `10-priority-linux-windows.md` on the jitter-budget branch.

**Today:** `raise!` leaves Linux alone (`common/process_priority.clj`), so another program's burst used 82 ms of a 16-laser FB4 queue. With the clock and senders real-time the worst was 5.5.

## Steps
1. **Split, same behaviour:** `process_priority.clj` keeps the calls, one atom and `warn-once!`; `process_priority/{ffi,windows,macos}.clj` hold the systems.
2. **`process_priority/linux.clj` NEW** (who is raised, when) over **`linux_api.clj` NEW** (kernel, RealtimeKit, handler).
   - `real-time!` takes a role, `:clock` or `:sender`, and on Linux only signs the thread up. An ordinary thread, `process-priority`, does the asking, so nothing slow or failing runs in the clock or an engine.
   - `real-time-after!` NEW: `app/start!` hands over the warm-up's promise; nobody is raised before it is delivered.
   - A pass, on a sign-up and each second: kernel first, else RealtimeKit; round robin with reset-on-fork: watchdog 14, clock 12, senders 10. One refusal lowers all.
3. **The guard.** A thread that runs 50 to 80 ms without a wait puts all back to ordinary; they are asked for again after 10 s, doubling, once every one has waited.
   - **SIGXCPU (RealtimeKit only):** 50 bytes of machine code that lower the thread and set the limit again. No Java: a signal can land in compiled code or a collection, where an upcall crashes, and `sun.misc.Signal` needs an ordinary thread to run first. x86-64 only; elsewhere RealtimeKit isn't used.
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
