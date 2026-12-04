# Agent tooling: quick wins (T9)

**Status:** In progress (WIP)   **Last verified against:** 6cc63379

WIP notes, being filled in item by item.

- JAVA_HOME: 0 real Java-missing failures of `clj` since 11-13 out of ~5,000 calls without an export; agent shells inherit JAVA_HOME and PATH. Skill text "Agent shells don't load ~/.zshrc" is false today.
- kondo cache: reproduced. Single-file lint against a cache older than the code gives a false "Unresolved var"; a fresh worktree has no cache and can't do this.
- deps.edn:239 and dev/ lint: owned by tech-debt/13-kondo (branch tech-debt/plan).
