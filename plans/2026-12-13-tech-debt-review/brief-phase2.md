# Shared brief: tech-debt Phase 2

Base branch: `tech-debt-p2/integration` (from origin/master 7edc4a30). Read `00-overview.md` (Phase 2), `04-architecture.md` (findings, MR1–MR3, LE1, QW) and `03-conventions-slop.md` (or defaults) first. Re-check every cited line at HEAD before you edit.

Rules for every lane:
- Behaviour is kept. Pin it with a test before a move if no test covers it.
- Run focused tests only, never the full suites, sweeps or timing tests. The platform alias is `mac-arm`.
- Before your reply: kondo on `src test scripts` at `--fail-level warning`, the reflection check if you touched a type-hinted dir, and `deslop`.
- `laser-show.or-defaults-test` ratchets the pure dirs: delete each baseline entry you remove from `test-resources/or-default-baseline.edn`.
- Write your as-built note to `plans/2026-12-13-tech-debt-review/as-built-p2-<lane>.md`.
- Nothing touches the safety stage.

| Lane | Owns |
|---|---|
| subs | MR1: split `src/laser_show/subs.clj` into `src/laser_show/subs/<domain>.clj` namespaces and move `subs_test.clj` with it. Callers and views change only their requires and aliases. Route the literal MIDI and OSC paths through `input.status` (QW). |
| timeline | In order: MR2 (`recording/boundary` becomes a classifier plus one apply step, with allocation scorecard numbers before and after), then LE1 (one fold that both `pass-takes` and the overlay read, kept honest by `consecutive-passes-agree-with-their-writes-test`; then split `recording.clj` into capture, session and takes-writing namespaces), then MR3 (take editing moves out of `timeline/model.clj` into `takes.clj`). Commit each step on its own. |
| deps | QW: move what `vibes/engine.clj` and `timeline/inspector.clj` use from `events.helpers` into `common/`, then ban `events.helpers` from the pure dirs in `.clj-kondo/config.edn`. Move what `input/learn.clj` uses from `handlers.input-mapper` into `input/`, and drop the regex exemption. Don't touch `subs.clj`. |
| defaults | 03 rec 2–3: the 9 `:or` blocks in `animation/generators.clj` become one defaults map; the `or` defaults in `timeline/replay.clj`, `animation/keyframes.clj` and `state/rig_file.clj`, and the `:or` in `handlers/projector.clj:41`, `zone_groups.clj:55` and `animation/chains.clj:142`, move to their constructors or `state/domains`. Make a frame contact sheet before and after for the generators (`targeted-ui-testing` skill) and name both in the as-built note. Don't touch `timeline/recording.clj` or `timeline/model.clj`. |

Merge order: deps, defaults, timeline, subs.
