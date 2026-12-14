# Shared brief: tech-debt Phases 0 and 1

Base branch: `tech-debt-review/review`. Plans: `plans/2026-12-13-tech-debt-review/` (`00-overview.md` §10 gives each lane its rows; the numbered reports give file:line refs). The owner answered all ★: Q1–Q4 in the overview.

Every lane:
- Re-check each finding at HEAD before editing. A finding that no longer holds is reported, not forced.
- Run focused tests only, never the full suites, sweeps or timing tests.
- Run kondo on `src test scripts` at `--fail-level warning`, and the reflection check (`clj -M:mac-arm:reflection`) if you touched a type-hinted dir.
- Run `deslop` before your last report.
- Write your as-built note to `plans/2026-12-13-tech-debt-review/as-built-<lane>.md` on your branch.
- The platform alias is `mac-arm`.
