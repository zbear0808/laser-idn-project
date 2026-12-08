# Verify B: 02 events/state F2–F8, F10 (and 08 F2)

**Verifier:** a second reviewer, read-only. **Read at:** HEAD `5c56efc2` (code `998732ea`). *Ran* only `rg`, `sed` and `awk`; no tests, no kondo. (This section is appended: the file already held another verifier's 04/05 verdicts.)

| # | Verdict | Corrected est. lines saved |
|---|---|---|
| 02 F2 | confirmed (a with-redefs risk) | ~100 src, ~50 of them `Parameters:` lines F1 also counts |
| 02 F3 | confirmed (one fix to the proposal) | ~50 src |
| 02 F4 | confirmed | ~45 src (~25 overlaps F1) |
| 02 F5 + 08 F2 | confirmed but mis-scoped in both; one finding | ~65 src |
| 02 F6 | confirmed but **understated** | ~100 src / ~50 test (14 subs, not 8) |
| 02 F7 | confirmed but overstated | ~20 src (steps 1–2); ~35 only with step 3 |
| 02 F8 | confirmed but overstated | ~15–20 src (5 sites in 3 files; the subs one is dead) |
| 02 F10 | confirmed | ~20 src |

## 02 F2. `effect_params.clj` under `chain/params.clj`: confirmed

- `events/handlers/effect_params.clj` (152 lines) has one requirer, `chain/params.clj:15`. The other `rg "effect-params"` hits are `resolve-effect-params` and the `[:effect-params id]` error key, which are unrelated.
- `chain/params.clj:17-63` are seven wrappers, each `(state config event)` → `effect-params/<same name>` with `(params-path config effect-path)`. `chain/core.clj:16-67` is a 13-arm `case`.
- The step 3 copies are real:
  - `effect_params.clj:49-53` and `:76-80` (the same `param-key / curve-path / current-points / num-points / is-corner?` let);
  - `chain/params.clj:90-93` and `:108-111` (the same `items-vec` `assoc-in`).
- Tests:
  - `cue_chain_handlers_test.clj:63-259` go through `chain/handle`.
  - `chain_params_handlers_test.clj:51-278` calls `handle-update-param`, `-from-text`, `handle-update-color-param` and `ui-mode-key` directly. The proposal keeps all four, so no test changes.
- **Risk the finding misses:** `ui_test/color_picker_test.clj:136` does `with-redefs [params/handle-update-color-param …]`. A dispatch map of fn values captures them at load, so that stub would stop working. Use `#'params/…` vars in the map, or keep that arm in the `case`.
- **Lines:** 152 + 47 − ~75 (the moved bodies) ≈ 125, plus ~12 from the table. About 50 of the 152 are the `Parameters:`/`Returns:` blocks that F1 also counts. **~100 is fair if F1 doesn't count effect_params too.**

## 02 F3. Non-strict `load-from-zip` and `deserialize`'s options: confirmed

- The only src caller is `persistent.clj:433` (`:strict? true :filenames member-names`).
- The non-strict branch (`serialization.clj:201-221`), `:if-not-found` and `:on-error` are read only by tests. That's **13** calls, not 12:
  - `persistent_test.clj:120,126,135,142,183,203,592,730`;
  - `menu_file_handlers_test.clj:144,150,556`;
  - `modulator_handlers_test.clj:367,413`.

  All of them read zips that `write-project!` or `save-to-zip!` wrote. `load-strict` handles nil filenames (`:146`).
- `deserialize` has one src caller, `clipboard.clj:119` (`:silent? true`). Nothing passes `:on-error` or `:default`.
- **Fix to the proposal:** the clipboard's "own try" (`clipboard.clj:119-120`) catches only `StackOverflowError`. A plain `edn/read-string` throws `RuntimeException` on another app's text, and the docstring promises nil for that. Add `(catch Exception _ nil)` (+1 line).
- `ensure-parent-dirs!` (`:61-65`, `:82`) is redundant behind `persistent.clj:469` `Files/createDirectories`. The test callers (`persistent_test.clj:967`, `modulator_handlers_test.clj:366,412`) write into temp dirs that already exist.
- **Lines:** ~50. The finding's ~55 is fair.

## 02 F4. Four keyframe setters: confirmed

- The setters are at `keyframe.clj:140-153`, `:369-388`, `:390-406` and `:408-424`, each an `update-keyframe-modulator … assoc K v`. Their dispatch arms are at `:454-457` and `:507-514`.
- The arms read the value differently: `or` for `:driver` and `:edge-behavior`, `h/first-some` for `:normalize?` (false matters), and `:setting-key` for update-setting. A `{type [key event-key]}` table read with `first-some` covers all four.
- Only `keyframe_handlers_test.clj:98-101` calls the public fn. `projector_handlers_test.clj:1473,1483-1485` and `chain_params_handlers_test.clj:159` already use events.
- **Lines:** ~65 gross. About 25 of that is the `Parameters:` lines F1 counts. Keep the driver and edge value lists (`:372-378`, `:393-396`). **~45, not on top of F1.**

## 02 F5 + 08 F2. Single-use extractors: one finding, mis-scoped in both

Every requirer aliases the namespace `ex`. Callers by `rg "(ex|extractors)/<name>"`:
- **subs.clj only, one site each:**
  - `window-config :75`, `preview-config :78`, `beat-index :92`, `grid-size :118`;
  - `active-tab :124`, `clipboard :127`, `streaming-data :145`, `link-bpm :166`;
  - `project :169`, `project-file :172`, `project-dirty? :175`.
- **subs.clj only, more than one site:**
  - `dialogs` ×2;
  - `playing?` ×3, two of them on plain state (`subs.clj:366`, `:2079`).
- **Internal only:** `config`, `timing`, `playback`, `grid`, `ui` and `backend` (inline them into the keepers: `bpm`, `active-cues`, `resync-rate`, `link-data`).
- **`projectors-items`:** one caller, `multi_engine.clj:253`.
- **`link-connected?`:** no caller.

Corrections:
- **02** keeps `project` because "backend reads it". Its only reader is `subs.clj:565`.
- **08** keeps `chain-items`, `chain-ordered-ids` and `resolve-items-path` for "backend threads". Only `events/handlers/list.clj` reads them. They belong to 02 F9.

Overlaps:
- `preview-config`, `project-file` and `link-bpm` feed only dead subs (F6).
- tech-debt 11 P2 (`11-subs-by-domain.md:101`) already deletes `preview-config`, `link-connected?`, `link-bpm` and `project-file`. Reference it for those four; its line numbers are stale.

There are 122 `fx/sub-val context get-in` sites (*Ran*), which confirms that each call site keeps its line count when the getter goes.

**Lines:** `:72-83`, `:92-102`, `:115-131`, `:139-147`, `:151-158`, `:166-175` ≈ **~65**. 02's 50 is low and 08's 70 is about right. Give it one owner and land it with F6.

## 02 F6. Dead subscriptions: confirmed but understated

No reader in src or dev (`rg "subs/<name>"` and bare in-file uses; every requirer aliases `subs`):
- 02's eight: `project-file :106`, `preview-config :145`, `enabled-projector-services :920`, `zone-group-usage :1189`, `midi-enabled? :1850`, `midi-channel-filter :1862`, `osc-port :1886`, `show-list-rows :2634`.
- Missed by 02: `selected-zone-group :1158`, `trigger-runtime :1940`, `link-bpm :1950` (08 has them).
- Missed by both, a cascade:
  - `zone-group :1141`: only `:1163` reads it;
  - `projectors-in-zone-group :1165` and `virtual-projectors-in-zone-group :1172`: only `:1196-1197` read them;
  - `ref-reach` stays (`:1813`, `:2307`).

So **14 subs**: 13, plus `trigger-runtime`, which tech-debt 11 leaves to 05 QW5 (`:76`).

Of tech-debt 11's 23, 12 are still present (11 gone, not 15), plus `zone-group`, which wasn't on its list.

Tests that read them:
- `subs_test.clj:1038-1050` and `:1755-1768` (`zone-group-usage`). Keep the `zone-groups-tab-list` `testing` block inside the second.
- `:2646-2652` (`enabled-projector-services`).
- `:2837-2859` (`show-list-rows`).

Update `plans/2026-11-25-manual-checks.md:201`, which names `zone-group-usage`.

**Lines:** ~100 src and ~50 test.

## 02 F7. The pad handler families: confirmed but overstated

- The sites match (`zone_patterns.clj:59,68,74,88,96,102`; `zone_maps.clj:163,211,223,229,241,249`), and the shift reads are at `:65` and `:215`.
- The pairs differ more than the finding says, which weakens step 3:
  - the pattern pointer has a `:step` arm;
  - the map's set-pad-bar checks `(if map …)`, not `pad-map?` (`zone_maps.clj:243`);
  - the schedule fns have different arities.
- The subs copies are real:
  - `:1347-1353`, `:1583-1594`, `:2123-2129` and `:2531-2538`;
  - the predicate copies, `zone_patterns.clj:96-100` = `subs.clj:1588-1591` and `zone_maps.clj:165`/`:252` = `subs.clj:1350`.
- **Lines:** ~20 for steps 1–2, ~35 only with step 3.

## 02 F8. "Who uses this ref": confirmed but overstated

- The triple is at 5 sites in 3 files: `zone_groups.clj:207-209`, `:246-248`, `projector.clj:442-444`, `:476-478` and `rig.clj:242-244`.
- `subs.clj:1198` is a single `cues-using` inside the dead `zone-group-usage` (F6), so drop it from the count.
- The confirms `projector.clj:437-456` and `rig.clj:237-258` differ only in the title verb, message, label and confirm event. `rig.clj:259-266` re-dispatches.
- **Lines:**
  - `refs/users` saves ~5. The `owners-text` sites need ordered counts.
  - The confirm helper saves ~12.
  - **~15–20 in all.**

## 02 F10. `defstate` keys nothing reads: confirmed

`rg -F` over src, test, dev, resources, test-resources, build.clj, deps.edn, .clj-kondo and .github:
- **The `:timing` fields** (`:beat-position`, `:bar-position`, `:last-beat-time`, `:beats-elapsed`): only at `domains.clj:39-46`.
- **`:selected-preset`:** only `:174`. The hit at `cue_chain_list_test:417` is a deftest name.
- **`:logging` and `default-log-path`:** only `:580-582` and `:30`.
- **`:router`:** only `:575-577`. `input/router.clj:43` keeps its own atom.
- **`:note-mappings` and `:cc-mappings`:** only `:564-565` and the uncalled `input/midi.clj:196-197`.
- **Nothing saves them.** The save table (`persistent.clj:69-88`) saves `[:timing]` `:keys [:bpm]` only, and no `:ui` or `:backend` path. So no migration or open-sweep fixture is needed.
- **Lines:** ~20.
