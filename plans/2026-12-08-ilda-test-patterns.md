# ILDA test patterns in the app

**Status:** Done (tier 1)   **Branch:** `ilda-test-patterns/build`

**Ask (owner, 2026-12-08):** ship ILDA's two test patterns with the app, not only as test fixtures. Answers: ship them in the app as built-in buttons; ship them though ILDA states no licence (noted in `resources/ilda/SOURCES.md`).

**Today:** `TEST_12K.ILD` and `TEST_30K.ILD` are only in `test-resources/ilda-files/` (oracles), so a user has to find the files to import them.

**Change:**
- `resources/ilda/TEST_12K.ILD`, `TEST_30K.ILD`, `SOURCES.md` (on the classpath, so in the jar).
- `animation/ilda.clj`: `test-patterns`, `[{:id :resource :name :label}]`.
- `state/ilda_files.clj`: `read-resource`, the same result as `read-file`, from the classpath.
- `:ilda/read` takes `:resource` or `:path`; NEW `:ilda/import-built-in {:resource :then}` (only a resource of `test-patterns`) → `:ilda/read` → `:ilda/imported`, as an import.
- `tabbed_bank.clj` `:headers {tab [desc …]}`; `preset_bank.clj` puts the two buttons (`#ilda-test-12k`, `#ilda-test-30k`) after Import, disabled with it.

**Rules kept:** views do no I/O; a clip of a test pattern is a clip of a file like any other (its bytes in the show's zip); the oracle copies aren't touched.

**Tests:** `ilda-oracle-test/shipped-test-patterns-are-the-oracles-test`; `ilda-handlers-test` (`read-resource`, `import-built-in`); `tabbed-bank-test`; UI `preset-param-editor-test/ilda-test-pattern-test`.

## As built
As briefed. `tabbed-bank`'s `:headers` take a vector of nodes. `:ilda/import-built-in` reads only a `test-patterns` resource, so a forged event can't read another classpath file. The build copies `resources/` into the jar (`build.clj:74`).
