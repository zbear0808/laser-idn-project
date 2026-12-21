# Brief: step 1, opt hot namespaces into :warn-on-boxed

Goal: every namespace in your lane gets, right after its ns form,
`(set! *warn-on-reflection* true)` and `(set! *unchecked-math* :warn-on-boxed)` (match how animation/ files already do it), and every boxed-math and reflection warning it then produces is fixed with type hints, `long`/`double` coercions or primitive locals. Behaviour must not change: no change to math results, no overflow semantics change on values from files/devices (use checked ops or `cue-timing/finite` reads there; prefer hinting over unchecked tricks).

Rules: AGENTS.md (no comments, no `or` defaults, reflection baseline only shrinks: lower `test-resources/reflection-baseline.edn` if your fix drops a count). Safety-stage files are out of scope: do not touch `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `backend/multi_engine.clj`, `animation/test_pattern.clj`. List them in your report instead.

Check: `clj -M:mac-arm:reflection` shows zero boxed/reflection warnings for your files; focused unit tests for the namespaces you touched (`clj -M:mac-arm:test -n <ns>`); kondo on your files. Commit on your lane branch. Report: `plans/perf-research/lane-<name>.md` with warnings before/after per file and anything you couldn't fix cleanly.
