# Halve review P0: events lane, as built

**Status:** Done (2026-12-13)   **Branch:** `halve-review/p0-events`, base `halve-review/integration` at `daee4a3f`
**Plan:** `p0-plan.md` § 3 events

## Commits

| Commit | What |
|---|---|
| `fb2dfff2` | Dead extractors `projectors`, `projectors-items`, `streaming-data` (01 F7, 03 F1); trailing `set! … false` in `common/timing.clj`, `common/util.clj` (verify-b 5) |
| `7301b0cf` | `events/handlers/effect_params.clj` folded into `chain/params.clj`'s handlers (C02 F2) |
| `a330179f` | `zone-groups/ref-users` for the five "who uses this ref" copies (C02 F8) |
| `2eea6581` | `rig-store/write-text!` for the rig and recent files; the print bindings inside `ser/serialize` (C02 F11, the part with no owner question) |
| `3308586d` | `h/toggle-chase` for the grid's and the shows' chase toggles (C02 F12) |
| `bb5c418b` | `pop-undo`/`pop-redo` share `swap-top` (C02 F13) |
| `34b5e2a6` | `h/event-show` (C02 F14); `app/release-devices!` as a table (C02 F15) |
| `477e0438` | Curve-point rules once, a table over both chain domains (06 K3-3, cons. 06 F2) |
| `aaa94704` | Plain-equality persistent round trips as one filled show (06 K3-4, verify-c 5) |
| `a5a10af6` | K1 leftovers: list select modes as a table, two neighbour-pinned deftests gone, the scan-complete test pins one outcome (06 K1-1, K1-2) |
| `a0453ac2` | The three `isolate-*!` fns as one table (06 K2-2, cons. 06 F5) |
| `1acc73ac` | 20 copied event runners onto `test-support.pipeline` (06 K2-1, cons. 06 F6) |
| `c9990122` | Single-case handler tests as tables in grid, projector, ui handler tests (cons. 06 F1) |
| `61a41f8b` | 15 copies of the starter-cues-and-vibes state in 10 owned tests become `(vibe-starter/state)` (07 F8, the domain lane's request) |
| `57f050aa` … `6363196b` | Docstring cap (rule 1) in `subs.clj`, `state/`, `events/`, `app.clj`, `common/`, `dev/`, `dev_config.clj`, the owned tests and test support; test ns docstrings that only repeated the ns name deleted |

Each deleted test names the kept test that pins its guarantee in its commit body.

## Docs edited

`docs/CLJFX_STATE_MANAGEMENT.md`: three new sections, each a contract a capped docstring pointed at:
- § The event pipeline (from `events/core.clj`'s ns and `effects` docstrings: flow, which thread each later effect calls back on, failures, app instances).
- § Undo history (from `handlers/history.clj`'s ns docstring: the `:history/*` meta keys and the gesture rules).
- § Opening a show (from `persistent/apply-loaded-project`: what Open keeps and fills in).

## Tests run

- Focused, after each commit: the namespaces each one touched (listed in its body). All green.
- Final, one run of the 62 namespaces the branch touched or whose src changed (every touched `*_test`, the state, events core, menu, app startup and logs, test-support, test runner, reflection-check, common, `timeline.transport-walk-test`, `events.effects.async-test`): **1059 tests, 8816 assertions, 0 failures, 0 errors**.
- A planted bug (no corner point) turned 8 rows of `curve-point-rules-test` red.
- `clj -M:strip-comments --check` on every owned path: prints nothing.
- kondo `--lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, every file at its baseline count.
- deslop pass on the diff: no `or` default, private docstring, unused binding (kondo with `:unused-binding` on) or copy left; nothing to change.

## Lines (non-blank, owned paths)

| | Before (`daee4a3f`) | After |
|---|---:|---:|
| src | 16,432 | 14,479 (−1,953) |
| test | 31,449 | 30,563 (−886) |

Whole branch: 115 files, +2,139 −5,259 (docs +54).

## Deviations

- **Atomic writes (C02 F11):** only the rig and recent files share a writer now. The project save's `ATOMIC_MOVE`-only publish and the ILDA writer stay: giving a project save the rig's replacing fallback changes what a save does on a file system without atomic moves, which is C02 F11's open owner question.
- **`ser/serialize`** now binds `*print-length*`, `*print-level*` nil and `*print-meta*` false itself (C02 F11's proposal); its callers' own bindings went. Under the app's defaults this prints the same bytes.
- **Runners:** the copies now also follow `:dispatch-n` and refuse an unregistered effect, as the agent does; every namespace stayed green. `show_lock_test`'s runner is left alone (the show lock's tests are left whole). `subs_test`'s, `keyframe`'s, `djlink`'s, `output_sync`'s, `rig_handlers`' `run-through` and the `handle`-only runners (no pipeline) aren't the same shape and stay.
- **cons. 06 F8** (one-clip show builder): skipped. The five `a-show`s differ in content and literal ids; a shared builder saves ~10 lines and moves the literal values tests assert away from them.
- **cons. 06 F1:** done for grid, projector, ui and list's select modes; the other clusters (list drag/rename, timing-link, keyframe, menu, modulator set-type, triggers) are left.
- **`test_support/rig_shows.clj`**: only its docstrings changed (the golden's writer is `routing/rig_shows_test.clj`, the tooling lane's).

## What's left

- cons. 06 F1's remaining clusters (~250 lines), F8 (owner may want it with the views lane's UI copies).
- 03 F1's `undo-label`/`redo-label` (test-only) and making `handle-keep-gesture-open` private: not in § 3's list.
- C02 F11's project-save fallback: needs the owner's answer.
