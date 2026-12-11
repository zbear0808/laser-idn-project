# Shrink review: implementation

**Status:** In progress (2026-12-09)   **Last verified against:** e842569c
**Depends on:** none   **Supersedes:** none   **Related findings:** this folder's 01–06 (verified in `verify-a.md`, `verify-b.md`)

## Start here

- The owner answered **all ★** on 2026-12-09 (`00-overview.md` § 5): Q1 (a) delete IDN fragmentation; Q2 (a) only the one driver-id reader; Q3 (a) one save/undo/rig table; Q4 (a) the safety guard uses the shared projector-name reader and `safety/readable` becomes public, `projector-frame` stays private.
- **Must files, add-ons or bridges made before this change still work?** ★ No for saved shows and settings (the owner's standing answer). Nothing here changes a saved format, the add-on API or a wire byte: fragmentation is off for every projector today (verify-a), and the Q3 table must reproduce today's mapping exactly.
- The finding ids below (e.g. `04 F1`) are in this folder's lens reports, which hold the `file:line`s and the current behaviour. Each lane re-checks them at its base before editing.
- Wave 1 runs three lanes in parallel; wave 2 forks from wave 1's integration. Phase 4 (60 Hz shape changes) and the large splits are out of scope (§ 9).
- Next is wave 1's lanes.

## 1. Current behaviour and root cause

See each finding. The one root cause that recurs: helpers copied because the owning module had no reader for the value (pads, dialog header, projector name, `:step-on`, the IDN driver default), and code kept after its last real caller went (fragmentation, canvas options, `files.clj`, pass-through handlers).

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `rig/projector-name` (`routing/rig.clj`) | the one projector-name reader (02 F3) |
| `driver/projector-driver-id` (`output/driver.clj`) | the one "driver, `:idn` without one" reader (04 F3) |
| `pattern_pads.clj` `shell`/`large`/`state-text` | the switch-pad shell (03 A1, 06 F2) |
| `zone-remap/pattern-defaults` (`routing/zone_remap.clj`) | home of the `:step-on` reader (01 F5) |
| `views/keys.clj` | home of `lineage` (05 F1) |
| `common/worker` interrupt rules | the `InterruptedException` handling in `flush!` (05 L1) |

## 4. Changes, by lane

### Wave 1

**L1 output** — owns `src/laser_show/idn/**`, `output/**`, `dev/output_watch.clj`, `docs/OUTPUT_DRIVERS.md`, the `.clj-kondo/config.edn` lines named here, and the tests of those (`test/laser_show/idn/**`, `output/**`, `wire_property_test`, `output_watch_test`, `services/reproduction_test`, `test_support/engines.clj`).
1. 04 F1 (Q1a): delete `idn/fragmentation.clj`, the fragmentation branch in `idn/driver.clj`, `:fragmentation-enabled?`/`:target-mtu` in `output/driver.clj`'s IDN config and `frame-limit`'s branch, the kondo alias (`.clj-kondo/config.edn:57`), and the four docstring mentions (verify-a). Tests that only cover fragmentation go with it; unfragmented cases in the same files stay. `stream/CHUNK_TYPE_FRAME_SAMPLES_*` stay (IDN constants). No file in `test-resources/idn-reference/` and no `reference_test` literal changes; the mock receiver pin stays.
2. 05 L2: `!drivers` in `output/driver.clj:43` becomes `defonce`; a test that a reload keeps an add-on driver registered.
3. 04 F5: the `:or` in `discovery/scan`; the duplicate `DEFAULT_TARGET_MTU` (01 F5) if it survives step 1.
4. 04 F4: add `triggers` to kondo's `pure-code` group.
5. 01 F2, only in L1's files: trim `Parameters:`/`Returns:` blocks that restate names (keep units, ranges, thread, cost, invariants).

**L2 events-state** — owns `src/laser_show/app.clj`, `events/**`, `state/**`, `animation/safety.clj` (visibility only), and their tests (`test/laser_show/events/**`, `state/**`, `app*_test`).
1. 05 L1: `events/flush!` (`events/core.clj:1109`) and `rig-store/flush!` (`state/rig_store.clj:300`) catch `InterruptedException`, restore the flag and return false, so `app/stop!` runs to the end. Failing tests first (interrupt the thread, call the fn; then `stop!` still releases).
2. 05 F3: `app.clj:50-59`, `:84-87` stop printing what `log/error` already logs (pass `ex-data` to the log). 05 F4: the two shutdown-hook installs as a `delay`.
3. 03 A3: `events/handlers/files.clj` into `menu.clj`; drop its test-only nil-path branch.
4. 02 F1: Edit ▸ Copy / Paste / Clear Cell (`menu.clj:358-412`) as one target table plus one apply; Copy's fallback to the first playing cue is a column. The table is the test.
5. 01 F3: the four `handle-reviewed-zone-edit` pass-throughs (`handlers/projector.clj:553-582`) as one `case` arm; the cancel wrappers (`handlers/input.clj:501`, `handlers/vibes.clj:168`); `zone_groups.clj:83` `group-name`. `projector-handlers-test` unchanged.
6. 05 F2: the chain "projector is gone" guard ×3 as one `for-owner` in the chain helpers.
7. 03 (consolidation 02 F9): delete `handlers/list.clj:21-43`'s dead wrong-path fallback once every caller is shown to send `:items-path`.
8. 03 A2 (Q3a), tier 2: one table in `state/domains.clj` that `persistent-state-mapping`, `history`'s document roots/extract and `rig-file/rig-paths` read; one `differs?`. **Pin first:** a commit with a test holding today's three values as literals; it passes on the old code and stays unchanged after. Shape:
   ```clojure
   {[:chains :cue-chains] {:saved :show :undo? true}
    [:projectors]         {:saved :rig  :undo? true}
    [:ui :dialogs]        {:saved nil   :undo? false}}
   ```
   (illustrative; the lane writes the real rows from the code). `persistent_test`, `migration_test`, `legacy_shows_test`, `rig_file_test`, `history_test` green.
9. 02 F3 / Q4a: `safety_guard.clj:33-37` calls `rig/projector-name`; `safety/readable` (`animation/safety.clj:352`) becomes public and `safety_guard.clj:158` and `handlers/projector.clj:570` call it. No limit, assertion or stage moves. Commit trailer `Safety-reviewed: visibility only; the guard reads the same name and the same normalize as before`. Also: the projector settings handler keeps a blank name as `""` today (verify-b); leave the data, fix the readers.
10. 01 F2, only in L2's files.

**L3 views** — owns `src/laser_show/views/**`, `css/**`, `subs.clj`, and `test/laser_show/ui_test/**`, `test/laser_show/views/**`, `subs*_test`. May append one fn, `sole-selected`, to `animation/chains.clj`.
1. 03 A1 / 06 F2: one NEW `views/components/switch_pad.clj` for the pad shell, large body, `state-text`, strip and row; `zone_map_pads` and `pattern_pads` use it; one private helper for the pending/bar status in `subs.clj` (`:1340`, `:1553`, `:1582`). No id, class or event changes.
2. 06 F3 / 02 F4: `inline-edit-text` takes `:dialog-id` and builds the start/cancel events; the three editors use it; `sole-selected` replaces the four "one selected item" copies; shared Close/Triggers footer.
3. 06 F1: one private `param-row` in `parameter_controls.clj`, every row `:min-width :use-pref-size` (incl. the colour row `:327`).
4. 05 F1: `keys/lineage` replaces the 11 parent walks; one `on-divider?`.
5. 03 A4: `root.clj`'s tab table. 06 F5: `status_bar.clj`'s timing items as a table. 06 F7: the three small copies.
6. 06 F6: the three cue/show sub pairs keyed by playback key through `shows/cue-path`; each still covers one cue or show.
7. 02 F2: delete `interactive-canvas`'s `:on-scroll`/`:on-exit` and the scroll branch of `extract-event-info`; keep `canvas_interaction_test`'s key and wheel-bubbling checks.
8. 06 F9: the MIDI Enabled check box through `applied-control` with the toggled value; the seven timeline header/inspector closures as `op-event` maps where the value isn't needed.
9. 02 F3: `subs.clj:676` and `projectors.clj:581` use `rig/projector-name`. 01 F5: drop `(or state :stopped)` in the MTC chips. 05 F5: `preset_bank`'s reduce as `group-by`.
10. 06 F4: delete the ~100 dead CSS lines it lists, each class grepped against `src/` first; diff the generated CSS.
11. 01 F2, only in L3's files.

### Wave 2 (forks from `shrink-review/integration` after wave 1 merges)

**L4 sweep** — owns `src/**` not named by L5, `.clj-kondo/config.edn`, `scripts/callgraph.clj`.
1. 04 F2: make private the public fns with no caller outside their namespace (re-run the list at the new base; skip `types/unit-box`, `zone-effects/log-once*`, `hello/service-type-name`, anything a macro or `:inline` expands to, the safety stage, `output/api`, `jfr_profiler`, `djlink_sim`). Their docstrings go. Add an `internal` kind to `callgraph dead`.
2. 04 F3 (Q2a): every hand-written `(:driver p :idn)` calls `driver/projector-driver-id`.
3. 01 F5: `zone-remap/step-on` reader used by `zone_remap.clj:100`, `zone_patterns.clj:159-185` and `zone_pattern_editor.clj:46`; a non-keyword reads as `:clock` everywhere and `describe` no longer throws on a number.
4. 01 F4: one bar.beat label fn that floors (the punch refusal needs floor; verify-b); one `beats-per-bar`.
5. 05 F7 rest: `safety_editor.clj:244` and `subs.clj:1726` call `safety/readable` (check that `subs.clj`'s `catch Exception` → `ExceptionInfo` can't let a new throw out; if it can, keep it).
6. 01 F2 in the remaining files; 01 F7 unused keys; 05 L3 (log a streaming thread still alive after its join).
7. From wave 1's review (`review-w1-quality.md`): `rig_file.clj:29`'s `merged-paths #{[:rig]}` derives from the document-paths table's `:merge-defaults?`, with one merge fn shared with `persistent`; a `rig/display-name [projector id]` for the fake-state-map calls (`projectors.clj:465,:565` and the five in `subs.clj`).

**L5 test-helpers** — owns `test/laser_show/ui_test/**`, `test/laser_show/test_support/**` and the test files whose helpers it moves.
1. 01 F1 / 06 F8: the copied test helpers into `testfx` (the context-menu firers first), with consolidation 06 F4's `context-menu-texts`/`menu-button-texts`. Assertions unchanged.
2. The `(is true)` in `timeline_visual_test:128`.

## 7. Invariants

- No saved file, wire byte, add-on API value, element id, style class a test or CSS names, or event key changes, except the deleted ones named above.
- Every safety and oracle test passes unchanged.
- A test is deleted only with the code it alone covers.

## 8. Tests

Each lane names its focused namespaces in its as-built note. Integrator, once per wave on the merged tree: kondo (whole tree), CI on `shrink-review/integration` (unit, integration, add-on, reflection, dev-mode, UI on three OSes), and locally `UNDO_FUZZ_SEEDS=200` (`laser-show.state.history-walk-test`, for L2 item 8), `IDN_FUZZ_SEEDS=200` and `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test` (L1), `VIBE_FUZZ_SEEDS=200` if vibes changed, a contact sheet before and after for wave 2's `routing/` change.

## 9. Out of scope

- Phase 4 of the overview (show clock dialog reads, `cue-render`'s replay, the whole-frame transducer helper): needs scorecard evidence; Future.
- `recording.clj`/`model.clj` splits; the IDN identity migration (Q2b, not chosen); the kondo `handlers` device-ns rule (waits for tech-debt/08 phase B).
- Refactor in place throughout (rule 12); no registry or view namespace is regenerated.

## 10. Lanes and merge order

| Lane | Branch | Worktree | Owns | Merges after |
|---|---|---|---|---|
| L1 output | `shrink-review/output` | `../laser-idn-worktrees/shrink-review-output` | § 4 L1 | — |
| L2 events-state | `shrink-review/events` | `../laser-idn-worktrees/shrink-review-events` | § 4 L2 | — |
| L3 views | `shrink-review/views` | `../laser-idn-worktrees/shrink-review-views` | § 4 L3 | — |
| L4 sweep | `shrink-review/sweep` | `../laser-idn-worktrees/shrink-review-sweep` | § 4 L4 | wave 1 |
| L5 test-helpers | `shrink-review/test-helpers` | `../laser-idn-worktrees/shrink-review-test-helpers` | § 4 L5 | wave 1 |

Integration: `shrink-review/integration` at `../laser-idn-worktrees/shrink-review-integration`. Merge order in a wave: L1, L2, L3 (L3 last: it is largest and touches `subs.clj`).
As-built notes: `plans/2026-12-09-shrink-review/as-built-<lane>.md`, committed on the lane's branch.
