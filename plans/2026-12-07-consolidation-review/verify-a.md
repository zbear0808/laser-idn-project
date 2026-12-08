# Verify A: 01-views, selected findings

**Verifier:** read-only, at HEAD of `consolidation-review/review` (src identical to `998732ea`; `git diff --stat 998732ea HEAD -- src` is empty).
*Ran:* `rg` across src, test, dev, resources, build.clj, deps.edn, .clj-kondo, .github; one probe outside the repo (`/tmp/verify-a/order.clj`, `clojure -Sdeps '{:paths ["src"]}'`) that prints the order of the selectors in the CSS that `laser-show.css.list` generates. No tests run.

## F1. list.clj senders / toolbar / menu wrappers / build-style-classes: **confirmed**

- Senders `list.clj:85-185`: ten `dispatch-*!` fns, all `events/dispatch!` of `{:event/type … + address keys + extras}`. Callers: `:292-297` (via `list-action`), `:303`, `:327`, `:403`, `:429`, `:676-691`. No caller outside the file.
- Differences in the keys they send: `toggle-collapse` and `set-enabled` leave out `:component-id`, and `copy-selected` also leaves out `:on-change-event` and `:on-change-params`. The finding doesn't mention the `copy-selected` case.
  - The extra keys do no harm. `handle-copy-selected` (`events/handlers/list.clj:180-193`) reads `items-path` and `component-id` directly. It doesn't call `resolve-items`, the one reader where `on-change-params` acts as a fallback.
  - `handle-toggle-collapse` (`:295`) and `handle-set-enabled` (`:316`) never read `:component-id`.
  - `with-items-path` (`:358`) reads only `:items-path`, `:items-owner` and `:state`.
- `dispatch-commit-rename!` (`:327`) is used by `rename-text-field`. The finding's own §4 says tech-debt/12 P3 owns that function. Switching that one call to `send!` is a one-line touch and worth coordinating.
- Toolbar buttons: `:536-555` and `:614-655`, six maps of about 9 lines each. Confirmed.
- Menu wrappers: they are at `:431-439` and `:482-490`, not `:428-436` / `:483-491`. Two identical 9-line blocks.
- `build-style-classes` (`:202-209`) is a hand-written `cond->`. `grid_cell.clj:33-42` already uses the `cond->` form.
- **Lines saved:** about 110–120. The senders save about 85–90 net, the toolbar about 30, the wrappers about 7 and `cond->` about 8.

## F2 (scope: list.clj, zones.clj pads, buttons.clj)

### F2a. `css/list.clj:129-145` duplicate selectors: **confirmed (copies), refuted (the proposed deletion and "pixel-identical by construction")**

- The bodies are identical. `:105-121`, nested under `.group-header`, writes `.group-header.group-header-drop-*`, and `:129-145` writes the same three selectors again.
- The outer style map is a hash map, so cljfx/css writes it in hash order, not source order. My probe's order:

  | Rule | Position(s) |
  |---|---|
  | nested drop-into / drop-after / drop-before | 6 / 7 / 12 |
  | top-level drop-into / drop-after / drop-before | 28 / 17 / 33 |
  | `.group-header.group-depth-0..3` (sets `-fx-border-color`) | 32, 16, 14, 2 |

- Every header carries a `group-depth-N` class alongside any `group-header-drop-*` class (`views/components/list.clj:211-222`). With equal specificity, the rule written later wins.
- So deleting the top-level copies `:129-145`, as the finding proposes, changes pixels. The drop border would become the depth colour (`cat-purple`/`cat-green`, `theme.clj:37-38`) instead of `drop-target-border` (`blue` #4992db, `theme.clj:32`, `:119`):
  - at depths 1 and 2 for all three drop states;
  - at depth 0 for drop-before.
- **Fix:** delete the *nested* copies, `:105-121`. Each is written before its identical twin, so it is fully overridden and deleting it is safe.
- **Lines saved:** 18, unchanged.

### F2b. depth/indent rules: **confirmed**

- The 16 rules are at `:147-171`, `:193-205` and `:257-267+`.
- Generating them leaves the same set of keys. A Clojure hash map with the same keys iterates in the same order, so the output order stays the same.
- **Lines saved:** about 20–30.

### F2c. `css/zones.clj` pad families: **confirmed**

- `:101-136` and `:220-261` are identical except the large padding (`[6 10 6 10]` vs `[6 8 6 8]`) and the pattern pad's two extra rules (step-count, step-pulse), which stay.
- **Lines saved:** about 33.

### F2d. `css/buttons.clj:150-262` action buttons: **confirmed but overstated**

- The six variants share 4 props and the `:disabled` triple, and `-danger` has its own padding.
- `-primary-sm` and `-info` are named nowhere outside `css/buttons.clj` (rg). The finding's own order deletes them in tech-debt/01 P2 first, which leaves four variants.
- **Lines saved:** about 30 (the claim of 45 counts the two dead variants).

### F2e. active variants (`:54-78`, `:80-100`, `:127-149`): **confirmed but overstated**

- `.tab-btn-active` has no `:hover`, and `(merge base …)` would copy in `.tab-btn`'s `":hover"`. It needs `(dissoc base ":hover")` or to stay written out.
- **Lines saved:** about 15, not 20.

## F3. Learn menus, rows, cell trigger menus: **confirmed**

- **Menus:** four copies.
  - `pattern_pads.clj:79-95`, `zone_map_pads.clj:91-117`, `:193-212` and `vibe_pads.clj:87-104`: the same Learn / Cancel / Clear items, with ids `<node>-learn|-cancel-learn|-clear`.
  - They differ in `:target-action`, the clear event, and `vibe_pads`' separator before Clear. That separator needs a flag, or the caller splices it in.
  - All three pad files already require `trigger-bank` (`:23`, `:28`, `:19`).
- **Rows:** `vibe_controls.clj:21-60` and `:99-140` are the same 40-line row. Besides what the finding lists, they also differ in style-class (`vibe-control` / `vibe-fader`).
- **Cell trigger items:** `grid_cell.clj:297-322` and `:440-462` match except the trigger type, `:cell-mode` and the cue's `configure-triggers-menu-item` id. Both call `fx/sub-ctx` inside, so the helper must take `context`, as the finding says.
- **Lines saved:** about 90 (menus about 40, rows about 30, cells about 18).

## F4. effect_param_ui pass-through: **confirmed**

- `custom-param-renderer-internal` (`effect_parameter_editor.clj:44-65`) only renames props. Its one caller is at `:171-184`.
  - The finding misses a test reference: `test/laser_show/views/child_context_retention_test.clj:227`, `:236` reference `@#'param-editor/custom-param-renderer-internal` (`:internal` and `(is (seq internal))`). Those 2–3 test lines go with it.
- The aliases (`effect_param_ui.clj:24-32`) have one caller each: `effect_parameter_editor.clj:100`, `:190`. That file gains two requires, so the net saving is about 7.
- `case` branches `:131-212`: `(:zone-pattern :map-cycle)` has no `:fx/key` or `:fx-key`, so it must not take the common map.
- The default branch and the else branch (`:214-226`) are identical.
- In `actual-mode` (`:84-88`), the first and last arms are identical.
- **Lines saved:** about 60 in src and -3 in test (removed test lines).

## F12. inspector.clj clip timing grid: **confirmed**

- `inspector.clj:109-128` matches `timing-grid` (`:150-171`) token for token, with `"Length"`, the same ids and the same ops. `timing-grid` already has another caller (`:187`).
- `clip-section` is defined before `timing-grid`, so `timing-grid` has to move up (no lines).
- **Lines saved:** about 19.

## Dead CSS block `css/cue_chain_editor.clj:100-328`: **confirmed (slightly understated)**

- I took each class defined from `:94` to the end of the file (39 names: `cue-chain-hint`, `cue-chain-separator`, `mini-effect-*`, `preset-*`) and grepped for it with `rg -F`.
- Nothing in src/test/dev/resources/build/deps/.clj-kondo/.github names any of them as a class.
  - The only hits are var or ns names: `preset-bank`, `preset-bank-tab-definitions`, `preset-param-editor`, `history_walk_test`'s `preset-item`.
  - Nothing builds a `"preset-"`, `"mini-"` or `"cue-chain-"` class with `str`.
- The dead block starts at `:94` (`.cue-chain-hint`), not `:100`.
- tech-debt/01 P2's unused-class test (§7.6) would catch it. The plan doesn't list it by name, as the finding says.
- **Lines saved:** about 235 (`:94-329`), plus any `let` colours left unused. These are P2's, not counted in 01.
