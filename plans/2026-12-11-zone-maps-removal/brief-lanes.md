# Zone maps removal: lanes' shared brief

Plan: `plans/2026-12-11-zone-maps-removal/00-plan.md` (every decision answered ★). The delete/change lists with `file:line` are in `survey-routing.md`, `survey-patterns.md`, `survey-ui.md` beside it, read at `7420d8e7`: line numbers have moved since (shrink-review made many fns private), so re-grep before every edit.

Rules every lane keeps:
- The safety stage (AGENTS.md § Safety Stage) is untouched. Audience checks may only get tighter.
- `test/laser_show/routing/rig_shows/golden.edn` stays byte-identical (invariant 3). Don't regenerate it; a diff there is a bug in your change.
- No migration, no shim, no alias for a removed event or key (AGENTS.md § No Users Yet).
- Focused tests only (namespaces your brief names, plus any you break); kondo `--lint src test scripts --parallel --fail-level warning` clean before each report; reflection check (`clj -M:mac-arm:reflection`) when you touch a type-hinted dir; `laser-show.comments-test` green.
- The platform alias is `mac-arm`.
- Commit small, one topic each. `git status` clean before you reply. As-built note: `plans/2026-12-11-zone-maps-removal/as-built-<lane>.md` on your branch.
