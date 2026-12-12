# Review: UI area (zone-maps-removal/plan @ 0ff63e90)

Scope: views/, subs.clj, css/, test/laser_show/ui_test, view tests, test-support, in `git diff origin/master...HEAD`. Read-only. Ran kondo on these paths: 0 errors, 0 warnings.

## Findings (most severe first)

### 1. should-fix: "+ Row" disabled also locks its menu (step grid) (Read)
`src/laser_show/views/components/step_grid.clj:305` sets `:disable (nil? (:next-row grid))` on the whole `:split-menu-button`. JavaFX disables the arrow and its menu too. Once Left, Right and each laser's own group are rows (3 rows on a one-laser rig), nobody can add Center, Odd, Even, All or a custom group as a new row. The only way left is to Change an existing row. The tooltip still says "its menu, any group or laser". `test/laser_show/ui_test/step_grid_test.clj:441-442` asserts the disabled state, and the menu is only exercised (`:455`) after a row is removed.
**Fix:** keep the split button enabled. When `:next-row` is nil, make the main action open the menu (or drop `:on-action`), or switch to a `:menu-button` in that state. Add a UI test that picks "Odd" from the + Row menu while every next-row ref is already a row.

### 2. should-fix: Reroute table's From picker silently overwrites another row (Read)
`src/laser_show/views/components/parameter_controls.clj:436-437`: the from picker sends `(assoc (dissoc table from) % to)`. `place-rows` marks only this row's from as checked, and it disables none of them. So picking a from that another row already uses replaces that row's `to` with no warning, and the user loses an entry. The step grid handles the same case by disabling taken refs (`step_grid.clj:258`).
**Fix:** disable (or mark) the from rows that are already keys of `table`, other than this row's own. Add a test to `zone_patterns_test` reroute cell test.

### 3. nit: the table editor's closures send a whole table read at render time (Read)
`parameter_controls.clj:437,440,448,455` all send `table`, as it was when the view rendered, through `send-value!`. If two edits land before a re-render, the second puts back the first one's table. The rest of the file works the same way and the window is small, but the AGENTS stale-closures rule prefers an event carrying the typed change (`{from to}` / `:remove from`) with the handler reading the current table.

### 4. nit: docstrings and UI text still say zones and letters (Read)
- `zone_pattern_editor.clj:114-115` (`chip-text` gives "Alternate · A ⇄ B", "Steps · 8 · A B")
- `:179-180` (`style-lanes`: "a zone by its name", "A ⇄ B", "Drops → B")
- `:138` and `dialogs/zone_pattern_editor.clj:35` ("stay in the zones they're drawn into"). Reroute's own text (`:39`) says "places".
- `test/laser_show/views/tabs/perform_test.clj:5` ns docstring ("the ZONE MAP … rows").

AGENTS: fix docstrings in the same commit as the behaviour change.

### 5. nit: Reroute chip is off but its tooltip isn't (Read)
`zone_pattern_editor.clj:510-524`: for a disabled Reroute (`:enabled? false`), the chip says "None" with `pattern-chip-none`. Its tooltip still says "Reroute: … Click to edit it." Either the chip or the tooltip should say it is off.

### 6. nit: hex literals left on lines the branch rewrote (Read)
`views/components/preview.clj:338,341,397` (`"#808080"`). This was there before, but the branch rewrote these lines. Use a `css.core` accessor.

## Checked, no issue
- **Pin icon and its hex:** gone everywhere (Q7).
- **Target menu model:** has no zone or Pin rows. `menu-context` reads only names and audience.
- **Chips, badges and the column header:** carry text only.
- **Zones tab's show-default chip** (`tabs/zones.clj:359-370`):
  - its id `target-chip-show` is unique in src;
  - it uses the event map `:zone-groups/set-default-target`, which has an undo label and is show-locked;
  - its UI test waits for the result (`zones_test` `wait-for!`, then the undo label).
- **Reroute window** (`dialogs/zone_pattern_editor.clj`): `effect-path` comes from `cue-stage-effect` on each render, so if the pattern is removed while the window is open, the index updates.
- **Keyframe panel:** hidden for fixed-only effects.
- **CSS:** classes were renamed to `switch-pad-*`. No new hex; the `#000000` in `with-alpha` was there before.
- **Bad saved values:**
  - `reroute-text` and `table-entries` guard non-map tables and non-keyword keys and values, and `ref-name` takes any value.
  - `switch-pad/redraw-blink!` reads only the tick.
  - Nothing new reads a saved number per tick in the views.
- **Session state:** the views add none. Only the dialog data's `:effect-id` is new (UI-only).
- **UI tests:** each state check after an interaction is in `ui/wait-for!`, or follows a `wait-for!` on the same event's result.
- **Stable ids** for the new controls: `reroute-*`, `cue-reroute-chip`, `new-zone-pattern-reroute`.

VERDICT: fix first (findings 1 and 2; the rest are nits)
