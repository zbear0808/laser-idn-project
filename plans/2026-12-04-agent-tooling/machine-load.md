# Machine load and shared resources (agent tooling, T6)

**Status:** WIP, findings so far (evidence and prototypes in progress).

## Findings so far
- Port collisions (FINDINGS T6): the "Address already in use" lines in unit runs are the tests' own fakes
  (devices_test.clj:279 `with-fake-server #{9000}`, djlink_test.clj:147), printed on every run. With UDP 9000
  and 50000 held by another process, `clj -M:mac-arm:test input djlink osc` (252 tests) and the settings and
  app-lifecycle UI namespaces (24 tests) pass, with the same 2 lines and no others. Nothing to build.
- Full UI suite in lanes: briefs from the orchestrator ses_dc59d6c3fffe (performance recording, 12-04) asked
  lanes for "the full unit suite once and the full headless UI suite once" after AGENTS.md:118 said lanes never do.
- The fleet's 3-JVM cap did not bound load: load 90 on 8 cores with 3-4 JVMs (slot-monitor, 15:39 12-04).
