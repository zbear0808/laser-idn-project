# Verify A: 01 S-2, 01 S-3, 05 C-1

**Verifier:** read-only, at HEAD 6e3c5ccc (no `src/` or `test/` diff from 4e9fd7bd, so the reports' line numbers apply). Everything here is *Read*. I ran no tests and no REPL.

## 01 S-2: the on/off control, six ways. Verdict: **confirmed, with the saving overstated (~10, not ~15)**

**Evidence**
- `midi_clock_settings.clj:23-34` is the private applied-value `switch`, with `text-primary`. ✓
- djlink's inline applied-value check box is at `djlink_settings.clj:109-119` (the report says 107-117; 107 is the `let`). midi's is at `midi_settings.clj:57-65` (the report says 55-63), and it uses `text-secondary`. ✓
- `link_settings.clj:71-88` `setting-row` is a plain check box with `:on-selected-changed`, with no applied-value and an `:id` only when one is given. Auto-connect (`:159-164`) has none. ✓
- The plain check boxes are at `gamepad_settings.clj:20-26` and `keyboard_settings.clj:39-45` (the report says 19-25 and 37-43). `:on-action {:event/type (if enabled? …-disable …-enable)}` is chosen from the rendered value. That is the queued-stale-value pattern, and nothing snaps the box back. ✓ In practice the risk is small: it needs two clicks before the next render.
- Link's "Enable/Disable Link" button is at `link_settings.clj:119-123` (the report says 116-121). OSC's Start/Stop Server button is at `osc_settings.clj:83-93`. ✓
- The label colour drift is real: `text-primary` in djlink, midi_clock and link, and `text-secondary` in midi, gamepad and keyboard. ✓

**Recount**
- Lines deleted:
  - midi_clock `switch`: 12
  - link `setting-row`: 18
  - djlink's inline box: 11 → about 6 as a call (−5)
  - midi's inline box: 9 → about 5 (−4)
- Lines added:
  - The public `switch` needs `:address`, `:disable`, an optional `:description` and a docstring, so about 18–20 lines.
  - midi_clock's 3 calls each gain `:address` and `:on-change` and lose `:setting` (+3).
  - Link's 3 calls each gain `:address` (+3).
  - Gamepad and keyboard: ±0, since `:selected` becomes `:value` and `:address` is added.
- **Net about 9–12.** The report's ~15 is the high end. The real gains are one look and the stale map gone, as the report itself says.
- The proposed prop list leaves out `:disable`, which Link's sub-switches need (`:142`, `:150`).
- Addresses exist for every switch:
  - gamepad `[:backend :input :gamepad :enabled?]` (`subs/input.clj:67`)
  - keyboard `[:backend :input :keyboard :enabled?]` (`keyboard_settings.clj:26`)
  - link `[:backend :link …]` (`extractors.clj:107`)

**Tests and ids**
- `views/components/link_settings_test.clj:19-30` finds the node with id `link-align-beats` and reads `:label :description :checked? :disabled? :on-change`. Wrapped in applied-control, the id moves into `:desc`, so the node found is the check box (`:text`, `:selected`, `:disable`), and every assertion has to be rewritten, not just renamed. That includes `:on-change`, which becomes a fn rather than an event map.
- `ui_test/settings_test.clj:63-90` (keyboard and gamepad by `#keyboard-enabled` and `#gamepad-enabled`) is unaffected while the ids are kept. ✓
- **Missed:** the UX part (Q-S1, OSC button → switch) breaks `settings_test.clj:148-164` `osc-has-one-switch-test`. It asserts the text "Start Server"/"Stop Server", the tooltip, a button fill `#7F4C00` and `.fire ^Button`, on `#osc-server-button`. `settings_test.clj:25-40` also anchors on that id.

## 01 S-3: labelled field rows and hints. Verdict: **confirmed, with the saving overstated (~40, not ~50)**

**Evidence**
- The exact copy is real: `quantize_settings.clj:30-38` and `ilda_export.clj:17-25` are character-identical 9-line `row`s. ✓ This is also 05's C-3, so count it once.
- Near copies, checked against the report's line numbers:
  - `timecode_settings.clj:38-48` `row` and `:50-53` `hint`. ✓
  - `djlink_settings.clj:85-102` `latency-row`. ✓
  - midi_clock's input label is at `:45-47` (the report says 44-46). The MMC row at `:89-106` is correct. ✓
  - `link_settings.clj:90-110` is correct. The hint is at `:176-180` (the report says 175-180); it has `padding 0 0 0 8`, which the shared `hint` doesn't.
  - The OSC Port label is at `:71-73`, inside the h-box at `:68-70` (the report says 67-72).
  - The midi hint is at `:109-112`.
- The style is drawn right: `.label-secondary` is text-secondary at 11 px (`css/typography.clj:21-23`), while the settings rows set no size inline.

**Recount, gross**

| Site | Lines saved |
|---|---|
| Dialogs, two `row` defs | 18 |
| djlink (18 → ~9) | 9 |
| midi_clock (input label ~4, MMC 18 → ~11, so ~7) | 11 |
| link (latency-input 21 → ~13, so ~8; hint ~4) | 12 |
| osc (h-box + label → one `row` call) | 5 |
| midi (hint) | 3 |
| **Total** | **≈58** |

**Costs**
- The new `form.clj` holds a ns form, public `row` (variadic, with an optional props map first) and `hint`, each with the docstring AGENTS.md requires: about 24 lines. Less timecode's 16 that move, that's +8 (the report says +6).
- One new `:require` in each of the 8 using files: +8 (the report leaves this out).
- **Net ≈ 40–42.**

**Risk**
- OSC's Port has no `min-width` today. A default `:label-width` of 110 (timecode's) would widen it, so `row`'s default must be no min-width.
- Moving to `label-secondary` makes the MMC, latency and Port labels 11 px, which the report notes.
- No test reads these labels' styles or texts: `rg` over `test/` for "Latency compensation", `"Latency:"`, "MMC device ID" and min-width finds nothing relevant.
- The named test files all exist: `ui_test/{djlink,midi_clock,timecode}_settings_test`, `ilda_export_test`, `dialogs_test` (quantize), `views/components/{midi,osc}_settings_test`. ✓

## 05 C-1: question and form dialogs hand-build body, footer and buttons. Verdict: **confirmed, but overstated (~80–95 net), and two behaviour changes are missing**

**Evidence:** every cited shell and footer line checks out:
- about `12-17` / `44-58`
- confirm `61-67` / `90-93`
- hazard `38-43` / `48-61`
- recovery_offer `29-35` / `50-65`
- unsaved_confirm `28-34` / `44-64`
- quantize `57-63` / `91-106`
- ilda `36-42` / `73-88`
- add_projector_manual `78-82` / `120-134`
- rig_report `40-46` and `201-206` / `60-74` and `218-233`
- zone_group_editor `85-89` / `127-150`

Other claims:
- The class split is real: `dialog-content` in recovery_offer and unsaved_confirm, `container-primary` in the rest. ✓
- Cancel has no `:cancel-button` at `add_projector_manual.clj:123-128` or `zone_group_editor.clj:131-135`, and the zone group Cancel has no `:id`. ✓
- "Add Projector" (`:129-134`) and "Create Group" (`:136-150`) have no `:default-button`. ✓
- Close is `button-primary` at `about.clj:52-58`, `rig_report.clj:227-233`, `step_grid_editor.clj:96-100`, `zone_pattern_editor.clj:85-88` and `common.clj:29-36` (the class is at `:35`). In quantize (`:94-99`) it's secondary with cancel. ✓
- `common/close-button` is used by 5 call sites in 4 dialogs: cue_chain `:340`, effect_chain `:122`, cell_trigger `:64`, and timeline_cue `:43` and `:107`. Hand-built Close buttons are in about, quantize, rig_report, step_grid and zone_pattern, which is 5. ✓
- There are 24 button maps. ✓
- **Wrong:** `rekordbox_import.clj:249-268` isn't this footer. It's `:center-left` with a summary label and a spacer, which is C-2's editor-footer shape.

**Recount**
- The report's own arithmetic doesn't hold: 11 shells × 5 + 11 footers × 3 + 24 buttons × 4 = 184, not "about 117".
- My count, reading each file:

| Part | Lines |
|---|---|
| Shells: 11 × ~4 (6–7 lines → a 2-line call) | ≈44 |
| Footers: 11 × ~3 (rekordbox excluded) | ≈33 |
| Buttons: `:role` replaces `:fx/type`, `:style-class` and the 1–2 flag lines, so ~2 each (3 for Close, 1 for plain secondary); confirm's `cond->` pair and rig_report's own `button` save less | ≈40–45 |
| Optional `:title` (confirm and unsaved need a title id; about, hazard and rig_report don't use it) | ≈10 |
| Two public helpers with docstrings, `:role`'s 5-way `case`, and a footer with nil filtering | −30 to −35 |
| `close-button` becoming a wrapper | +3 |
| **Net** | **≈80–95** |

**What the role set can't express, and the behaviour changes the report leaves out**
- There's no role for "primary, not default". The safety question's OK (`confirm.clj:50-55`, pinned by `confirm_test.clj:21`: `{:id "confirm-ok" :text "Allow" :style-class ["button-primary"]}` with no `:default-button`) and `hazard-ok` (`hazard.clj:57-61`) both need it.
- Giving `hazard-ok` `:role :ok` would let Enter dismiss the laser-safety notice. That's safety-adjacent: ask the owner.
- `close-button` → `:role :close` adds `:cancel-button` and `:default-button` to the Close of the cue-chain, effect-chain, trigger and timeline-cue editors. Enter in those editors would then close the window. None of this is in the report's list of deliberate behaviour changes.
- `:title` with `header-primary` would restyle `ilda-export-title`, which has no class today (`ilda_export.clj:43-45`).

**Tests**
- `confirm_test.clj:5-32` pins the select-keys of the buttons exactly: a role must not emit `:cancel-button false` or `:default-button false`.
- `dialogs_test.clj:279-291` checks that the default button has the focus.
- `setup_dialogs_test.clj:139-168` clicks `#add-projector-cancel-button` and `#zone-group-save-button`; their ids are kept.
- `dialogs_test.clj:404` clicks `#hazard-ok`.
- Add the editor tests for the `close-button` change (cue chain, effect chain, trigger editor, timeline cue editor) to the report's run list.
- Severity High stands on breadth and the Esc/Enter drift, not on the line count.
