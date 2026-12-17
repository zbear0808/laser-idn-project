# 01 Settings and forms

**Perspective:** Settings tab, the `*_settings.clj` cards, settings_card, driver_fields, commit_field, inline_edit, identify_input, shortcuts, show_sync, rig_file_status, load_warning, and the dialogs add_projector_manual, quantize_settings and ilda_export.
**Base:** 4e9fd7bd (branch ui-consolidation-review/review; only the brief has landed since). Paths are under `src/laser_show/views/` unless they say otherwise. All findings are *Read*, except where they say *Ran* (rg/grep).

## 1. Summary

The nine Settings cards are built from one shape: a card with a title, an on/off control top right, a status line, sub-groups with a grey heading, and labelled field rows with a small muted hint. Only part of that shape has a shared home. `settings_card/card` holds the frame and title, but gamepad, keyboard and timecode still build their own frames. The switch, the field row, the hint, the sub-group heading, the status dot and text, and the elevated list row are still written out by hand in every card. Each card styles them a little differently: label colours, which kind of on/off control, and how the latency sign is worded. Two dialogs carry the same 9-line `row` byte for byte. The IDN driver already declares Host and Port as field specs, yet both the Add Projector dialog and the projector settings special-case IDN with hand-built fields. **Verified saving: ~185 view lines for S-1…S-8** (counted by reading each site), ~210 with S-10's shared rename field, and ~45 more if S-9 lands in its light form. The two biggest results are not line counts: one switch per card, which also closes simple-ux S4, and one set of row, hint and heading helpers, which ends the drift in colours and wording.

## 2. Findings

### Status of earlier findings in this scope

| Earlier finding | At HEAD | Evidence |
|---|---|---|
| consolidation F5 settings card | **Partly fixed.** `components/settings_card.clj` exists and six cards use it (addon, djlink, link, midi, midi_clock, osc). Gamepad, keyboard and timecode still build their own (S-1). The `.settings-card` CSS rule was never made: the frame is an inline style string at `settings_card.clj:9-15` | *Ran* `rg -ln settings-card src` |
| F5's `settings.clj` group titles | **Fixed** (`tabs/settings.clj:16-20` `group-title`) | |
| F7 labelled rows (my files) | **Open.** `quantize_settings.clj:30-38` and `ilda_export.clj:17-25` are identical. `modulator_param_control`'s five labels are 03's | S-3 |
| F8 combo `text-cells` | **Fixed** (`components/text.clj:37` `cells`, used by every combo here) | |
| F15 rename fields | **Open.** `inline_edit.clj:23-50` and `list.clj:197-221` share the same lifecycle | S-10 |
| Port 1–65535 check ×5 | **Partly fixed.** The views use `commit-field/parse-port` (on `output.fields/port`). `events/handlers/projector.clj:330-333` `manual-port` and `events/handlers/input.clj:179` still hand-write it | *Ran* `rg -n 65535 src` |
| simple-ux S4 "Settings turns things on five ways" and plan item 3 "one on/off switch per Settings card" | **Open** | S-2 |
| simple-ux "Settings is one 2,400 px page → a section list" (item 6) | **Open.** It's 07's call; S-1…S-5 make it cheaper | |
| ux-review 03 "All latency fields say '+ ms = the show runs earlier'" | **Open**, in a new form: the three latency fields word their sign three ways (S-4) | |

### S-1. Three cards still hand-build the card frame. **Med** · ~34 lines · S · low · *Read*
- `components/gamepad_settings.clj:9-26` and `keyboard_settings.clj:28-44` build the frame from `.card` with a radius override (`:style "-fx-background-radius: 8; -fx-border-radius: 8;"`), `:padding 16`, `:spacing 12`, and a title h-box (label `header-primary`, spacer, switch).
- `timecode_settings.clj:146-161` copies `settings_card.clj:9-15`'s style string line for line, and its title label too (`:158-161`). It also adds a `filterv some?` that `card` already does (`remove nil?`).
- `settings_card.clj` itself keeps the frame as an inline 7-line `str` and the title as an inline font style. `.card` (`css/components.clj:60-65`) plus `header-primary` (`css/typography.clj:11-14`) differ from it only in radius 4 vs 8. Both borders are `border` (`theme.clj:43` `:border-default border`).
- **Fix:** the three call `(settings-card/card {:id "gamepad-settings"} "Gamepad" [switch] [])`, and timecode passes `{:id "timecode-settings" :spacing 10}` as midi_clock already does. `card` takes a `.settings-card` class (06 owns the CSS: one rule, `.card` with radius 8 and padding 16) and `header-primary` for the title.
- **Saves:** gamepad ~9, keyboard ~8, timecode ~12, `card` ~9 view − ~6 CSS. **~32–34 net.** Pixel-identical.
- **Risk:** ids kept (`gamepad-settings`, `keyboard-settings`, `timecode-settings`). Tests: `ui_test/settings_test` (`keyboard-card-has-its-switch-test`, `gamepad-card-has-its-switch-test`), `ui_test/timecode_settings_test`.

### S-2. The on/off control: six ways, with two that skip applied-value. **High** · ~15 lines · S (M with the UX part) · low · *Read*

**Verify (verify-a):** confirmed, overstated: ~9–12 lines; `switch` needs `:disable`; `link_settings_test` is rewritten; Q-S1 also breaks `settings_test/osc-has-one-switch-test`.
- There's a private applied-value check box at `midi_clock_settings.clj:23-34` (`switch`). The same shape is written inline at `djlink_settings.clj:107-117`, `midi_settings.clj:55-63`, and as `link_settings.clj:71-88` `setting-row` (with a description under it, and wired through `:on-selected-changed`, so no applied-value).
- `gamepad_settings.clj:19-25` and `keyboard_settings.clj:37-43` are plain check boxes. Their `:on-action` event type is picked from the rendered `enabled?` (`(if enabled? :input/gamepad-disable :input/gamepad-enable)`): a value baked into the map when the card rendered, the stale-value pattern of `docs/STALE_CLOSURES.md`, and no applied-value snap-back.
- Label colour drifts: `text-primary` (djlink, midi_clock, link) vs `text-secondary` (midi, gamepad, keyboard) for the same role.
- On top of that, Link turns on through a button, "Enable Link"/"Disable Link" (`link_settings.clj:116-121`), and OSC through a "Start Server"/"Stop Server" button in its body (`osc_settings.clj:82-95`). That's simple-ux S4.
- **Fix:** a public `settings-card/switch {:id :text :tooltip :description :address :value :on-change}`, which is midi_clock's fn generalised (`:on-change` a fn of the new boolean, `:description` the optional muted line `setting-row` draws). Every card's header switch and Link's three sub-switches use it. Gamepad and keyboard get `:on-change (fn [on?] {:event/type (if on? :input/gamepad-enable :input/gamepad-disable)})`.
- **Saves:** djlink ~5, midi ~3, gamepad ~1, keyboard ~1, link `setting-row` ~12 → **~15** (net of the fn moving). The real gain is one look, and the stale event map removed.
- **Risk:** `views/components/link_settings_test` reads `setting-row`'s own props (`:label :description :checked? :disabled? :on-change` under id `link-align-beats`). Its assertions would read the new fn's props instead: rename the keys or keep them. `settings_test` clicks `#keyboard-enabled` and `#gamepad-enabled` (ids kept). Link's and OSC's button → switch change is Q-S1.

### S-3. The labelled field row and the hint: one exact copy and ~9 near copies. **High** · ~50 lines · S · low · *Read*

**Verify (verify-a):** confirmed, overstated: ~40–42 net (form.clj costs ~24); same as 05 C-3, count once; `row` sets no default min label width.
- **Exact copy:** `dialogs/quantize_settings.clj:30-38` and `dialogs/ilda_export.clj:17-25` are the same 9-line `row` (h-box spacing 12, label `min-width 70` `label-secondary`, control).
- **Near copies:** `timecode_settings.clj:38-48` `row` (spacing 8, min-width 110, text-secondary inline) and `:50-53` `hint` (muted, size 10) are the most general, and the best home for the rest:
  - `djlink_settings.clj:85-102` `latency-row`: label, field, muted 10 px hint, all inline (18 lines).
  - `midi_clock_settings.clj:44-46` (input label) and `:89-106` (MMC device ID row, 18 lines).
  - `link_settings.clj:90-110` `latency-input` (21 lines, with its "ms" label) and the hint at `:175-180`.
  - `osc_settings.clj:67-72` (Port label).
  - `midi_settings.clj:108-112` (channel hint).
- **Fix:** a new `views/components/form.clj` (not `settings_card`: the dialogs need it too and aren't cards) with `(row label & children)`, `(row {:label :label-width} & children)` and `(hint text)`. Spacing 8 and the `label-secondary` class (`typography.clj:21`, text-secondary 11) replace the inline `text-secondary` strings. Quantize and ILDA export pass `{:label-width 70}`.
- **Saves:** dialogs −18, djlink −10, midi_clock −12, link −12, osc −3, midi −3, timecode ±0 (moves) + ~6 ns → **~50 net**.
- **Risk:** label font goes from the inline default size to 11 if `label-secondary` is used; keep `text-secondary` without a size if you want it pixel-identical. Ids unchanged. Tests: `ui_test/djlink_settings_test`, `midi_clock_settings_test`, `timecode_settings_test`, `ilda_export_test`, `ui_test/dialogs_test` (quantize), `views/components/midi_settings_test`, `osc_settings_test`.

### S-4. Whole-number commit fields, and three latency fields worded three ways. **Med** · ~12 lines (counted in S-3's rows) · S · low (wording: owner) · *Read*
- `timecode_settings.clj:122-132` `number-row` (commit-field + `parse-whole` → `{:event/type event :value v}` + hint) is the general one. `djlink_settings.clj:93-100` writes it again. `midi_clock_settings.clj:95-103` is the same plus "blank → nil". `ilda_export.clj:65-71` is the same with `parse-double`.
- Link's latency is a **spinner** (`link_settings.clj:98-107`, −500…500 step 5), while CDJ's latency, the same −500…500 ms, is a commit field (`djlink_settings.clj:93-100`).
- The sign is worded three ways:
  - djlink `:102` "positive: the lasers run later"
  - timecode `:183` "positive: the show runs earlier"
  - link `:176` "Positive values = packets arrive late, negative = early: the aligned beats run that far ahead of Link"
- **Fix:** `form/whole-field {:id :value :on-value :width}` (the commit-field with `parse-whole`, `:on-value` a fn from the number to the event), used by djlink, timecode ×2 and MMC (MMC keeps its blank case as a wrapper fn). Link's latency becomes the same field (Q-S2), and one wording across all three (Q-S3).
- **Saves:** ~4 per site beyond S-3, **~12**.
- **Risk:** Link spinner → field changes the control (no test reads the spinner, *Ran* `rg spinner test/.../link_settings_test.clj` found none).

### S-5. Sub-group headings inside cards: seven copies. **Med** · ~30 lines · S · none · *Read*
- The shape is a `{:fx/type :v-box :spacing 4|8 :children [{label text-secondary} …]}` block:
  - `link_settings.clj:131-151` "Sync Settings", `:153-162` "Startup", `:165-180` "Advanced"
  - `osc_settings.clj:64-66` "Server", `:111-117` "Identify"
  - `midi_settings.clj:96-100` "Channel Filter", `:114-120` "Identify"
- With a right-side button: `midi_settings.clj:67-79` "Available Devices" + Refresh, `osc_settings.clj:120-136` "Address Mappings" + count + Load Defaults.
- **Fix:** `(settings-card/group {:title :spacing :header-right} & children)`. The heading takes `label-secondary` or a `.settings-group-title` class (06).
- **Saves:** ~4 × 7 + ~3 × 2 = **~30**.
- **Risk:** none (no ids on these labels).

### S-6. Elevated list rows and empty states: inline style ×4 and ×3. **Low** · ~12 net · S · none · *Read*
- **Rows:** `bg-elevated` + radius 4 + padding at `addon_settings.clj:32-36`, `midi_settings.clj:17-21`, `osc_settings.clj:26-30`, `link_settings.clj:13-17`.
- **Empty states:** italic muted padding-8 at `addon_settings.clj:100-104`, `midi_settings.clj:90-93`, `osc_settings.clj:153-157`.
- **Fix:** two CSS classes, `.settings-row` and `.settings-empty`, in 06's module. A small `(form/empty-note id text)` builder covers the empty states.
- **Saves:** ~20 view − ~8 CSS = **~12**. Pixel-identical.

### S-7. Status dot plus text: four hand-made circles, two hex literals. **Med** · ~20 lines · S · low (2 colours move) · *Read*
- `djlink_settings.clj:25-30` keeps its own `status-color` with a raw `:circle` at `:120-129`.
- `addon_settings.clj:13-18` `state-color` with a raw circle at `:37-40`.
- `identify_input.clj:57-66` is a raw circle with `:fill "#2196F3"`.
- `osc_settings.clj:96-109` uses `status-dot` but colours the text `"#4CAF50"` (`:108`).
- `link_settings.clj:21-34` and `:45-68` are two dot + label rows.
- `status_dot.clj` already maps `:connected/:running` → green, `:partial` → orange, `:offline` → red, `:connecting` → blue.
- **Fix:** `status-dot/status-line {:id :status :text :size}` (dot + label, spacing 8, the text optionally in the status colour). djlink maps its state onto the vocabulary (`:online` → `:connected`, `:starting` → `:partial`, `:error` → `:offline`), and so do addon (`:loaded` `:skipped` `:pending` …) and identify (`:connecting`).
- **Saves:** **~20**. It also clears two of AGENTS.md's no-hex violations; `rig_file_status.clj:54` `#1E1E1E` is a third (06).
- **Risk:** identify's blue goes from #2196F3 to `css/blue` #4992db, and OSC's text from #4CAF50 to `css/green` #3D8B40: visible but small. Tests: `views/components/identify_input_test`, `osc_settings_test`, `ui_test/addons_settings_test`, `djlink_settings_test`.

### S-8. The MIDI input combo, written twice. **Low** · ~12 lines · S · none · *Read*
- `midi_clock_settings.clj:36-57` (`input-cell`, `item` "Any input", `(distinct (cons nil (cond-> names (some? x) (conj x))))`) and `timecode_settings.clj:23` + `:67-77` are the same item fn, items expression and cell fn. `timecode_settings.clj:25-36` `combo` (applied-value + `text/cells` + `:name` cell) is general.
- **Fix:** `form/combo {:id :address :value :items :on-change :width}` (the `:name` cell built in) and `form/midi-input-items [names current]`.
- **Saves:** **~12**.

### S-9. IDN's Host and Port: hand-built twice, though the IDN driver declares them as fields. **Med** · ~45 view (light form) / ~90 with subs and handler · M (L full) · med · *Read*
- `idn/driver.clj:164-166` declares `:fields` host, port and service-id. But `dialogs/add_projector_manual.clj:32-61` `idn-cells` (30 lines, live text fields) and `tabs/projectors.clj:49-77` `idn-cells` (29 lines, commit fields; 05 owns that file) build Host and Port by hand.
- The IDN branch then runs on through the stack: `subs/projectors.clj:154-163` (`add-manual-form` returns only `:can-add?` for IDN), `:177-188` `:idn?`, and `events/handlers/projector.clj:297-322` and `:330-343` (`manual-form-add`, and `manual-port`, a hand-written port check). In the Add dialog a bad IDN port is silently dropped (`manual-port` → nil). Another driver's field shows `driver-field-port-error` instead.
- **Light fix (views):** render IDN through `driver-fields/grid-cells` with its host and port specs. The Add dialog's event `:projectors/set-manual-field` already stores `[:driver-config k]`, so `manual-form-add` reads IDN's host and port from there. Projector settings sends `:projectors/update-settings {:updates {k v}}` via a `:commit` grid whose `:event` carries the key. Deletes both `idn-cells`, the `:idn?` branch in the sub, and `manual-port`.
- **Full fix:** keep IDN's host and port in `:driver-config` like every driver. That's a rig shape change (allowed: no back-compat), but 39 non-view reads of `:host` across 16 files (*Ran* `rg`) move with it: an 05 output/rig lane, not a view change.
- **Risk:** ids change (`add-projector-host-field`, `-port-field`, `projector-host-field`, `-port-field` → `driver-field-host`/`-port`). Tests: `ui_test/setup_dialogs_test` (12 uses), `projector_drivers_test` (11), `streaming_status_test` (13), `rig_strip_test` (2). Service-id would show in the Add dialog too, unless the spec list is cut to host and port (Q-S4).

### S-10. Commit-on-blur text fields: three lifecycles (F15, still open). **Med** · ~25 lines · M · low · *Read*
- `inline_edit.clj:23-50` `rename-text-field` and `list.clj:197-221` `rename-text-field` are the same machinery: focus and selectAll on create via nested `runLater`, a `::done` property, blur → commit or cancel unless done, Enter commits, Escape cancels. They differ only in where commit and cancel go: an event map vs list.clj's `list-address`. `commit_field.clj:83-108` is a third focus-lost lifecycle.
- **Fix:** one public `inline-edit/edit-field {:id :text :style-class :on-commit (fn [field text]) :on-cancel (fn [field])}` that both rename fields wrap. The fns are read from `:user-data` when the input comes, which keeps it stale-safe. 02 owns `list.clj`, 04 the timeline header's track and take rename (`timeline/header.clj`).
- **Saves:** ~25 (both copies). **Risk:** `ui_test` rename tests (`cue-chain-list-test`, `clipboard-test`) and the dialog name tests (`effect_chain_editor`, `cue_chain_editor`, `timeline_cue_editor` `*-name-field`).

### S-11. Small items in scope. **Low** · *Read*
- **`or`/`:or` defaults (deslop):**
  - `commit_field.clj:80` `:or {style-class ["text-field-dark"]}` (the rule bans `:or`; 7 of 21 callers pass their own)
  - `osc_settings.clj:57-60` `(:server-running? c false)`, `(:port c 9000)`, `(:address-mappings c {})`
  - `midi_settings.clj:53-54` `(:connected-devices c #{})`, `(:available-devices c [])`
  - `add_projector_manual.clj:76-78`, `:103`
  - `quantize_settings.clj:53` `0.25`
  - `identify_input.clj:15` `(or channel 0)`
  - `rig_file_status.clj:31`

  Each default belongs in `state/domains.clj` or its sub.
- **Controls with no stable `:id`:**
  - Link's card (`link_settings.clj:115` `{}`), its Enable button and Auto-connect switch
  - MIDI's card (`midi_settings.clj:54` `{}`), Refresh and Auto-Connect
  - OSC's Load Defaults

  AGENTS.md wants an id on every new control; add them while S-2/S-5 touch these lines.
- **`tabs/settings.clj:28-42`:** the tab draws a 24 px "Settings" title and a subtitle under a tab already named Settings, and no other tab does (*Ran* `rg "font-size: 24"`: one hit). Deleting them saves ~12 (a 07 UX call; Q-S5).
- **Keep:**
  - `shortcuts.clj`: one home, 6 callers.
  - `show_sync.clj`: two shared builders, two callers each.
  - `load_warning.clj`: pure text fns shared by 5 views. Moving them to `status/words.clj` would be tidier, but saves nothing.
  - `driver_fields.clj`: already the form builder S-9 should use more.
  - `rig_file_status.clj`: its `tone-style` could take label classes (06), ~4 lines.

## 3. Proposed work

### Quick wins (S, low risk)
1. **`views/components/form.clj`:** `row`, `hint`, `whole-field`, `combo`, `midi-input-items`, `empty-note`. Move timecode's private fns into it, then delete the quantize and ILDA copies (S-3, S-4, S-8). Files: form.clj (new), timecode/djlink/midi_clock/link/osc/midi settings, quantize_settings, ilda_export. ~75 lines. Run `-n laser-show.ui-test.timecode-settings-test`, `djlink-settings-test`, `midi-clock-settings-test`, `ilda-export-test`, `dialogs-test`, plus the link, midi and osc component tests.
2. **The remaining cards onto `settings-card/card`** (S-1), plus `settings-card/group` (S-5). ~64 lines. Run `settings-test` and `timecode-settings-test`.
3. **The deslop items in S-11** while each file is open.

### Medium refactors
4. **`settings-card/switch`** (S-2) for every header switch and Link's sub-switches; update `link_settings_test`'s prop keys. M only if Q-S1 also turns Link's and OSC's buttons into switches (then the handlers `:timing/link-toggle` and `:input/osc-start-server/stop-server` take a boolean). S otherwise.
5. **`status-dot/status-line`** (S-7), with the hex literals gone. Run the identify_input, osc and addons tests.
6. **CSS:** `.settings-card`, `.settings-row`, `.settings-empty`, the group title class. 06 owns `css/`; this lane only applies the classes (S-1, S-6).
7. **One `edit-field`** (S-10). 02 does `list.clj`'s side, and 04 the header after it.

### Larger efforts
8. **IDN through `driver-fields`** (S-9 light): M, med risk (four TestFX namespaces' ids). The full form (IDN host/port into `:driver-config`) is L and belongs to an output/rig lane.

## 4. Order and dependencies
- Land form.clj (1) first. S-2, S-5 and S-9 build on its rows, and 03 can reuse `form/row` for `modulator_param_control`'s five labels (consolidation F7).
- **02 lists/banks/grids:** S-10 needs 02's `list.clj` rename. Do it after 02's `list.clj` senders work, or in the same lane.
- **03 parameter editors:** `form/row` and `form/combo` are offered to them; `parameter_controls`' rows stay theirs.
- **04 timeline:** the header's track and take rename use S-10's field after it lands.
- **05 tabs/dialogs/chrome:** `tabs/projectors.clj:49-77` is in S-9. The dialog footers (Cancel + primary, `:alignment :center-right`, ×12 over dialogs, *Ran* `rg`) and the `container-primary` content v-box in my three dialogs are 05's `dialogs/common` work: my dialogs should take it, so don't duplicate it here.
- **06 CSS & subs:** the classes in S-1, S-6 and S-7. The `or` defaults that belong in subs (`subs/input` osc/midi config).
- **07 UX:** Q-S1 (one switch per card), Q-S5 (the tab title), simple-ux's section list for Settings, and the halve review's H-1/H-6 (cut gamepad and the CDJ network?). If gamepad or djlink go, S-1/S-2/S-7 shrink and nothing else changes.

## 5. Owner questions
- **Q-S1. One on/off switch per Settings card** (simple-ux S4). Link's "Enable Link/Disable Link" button and OSC's "Start Server/Stop Server" button become the card's header switch, like MIDI, CDJ, keyboard and gamepad. (a) ★ Yes: one way to turn a service on; Carabiner's Connect stays a button, since it's an action, not a setting. (b) Keep the buttons, and share only the check-box switch.
- **Q-S2. Link's latency:** a spinner today, while CDJ's identical −500…500 ms is a commit field. (a) ★ The same commit field; (b) keep the spinner.
- **Q-S3. One wording for the three latency/offset signs** (djlink "lasers run later", timecode "show runs earlier", Link "packets arrive late… beats run ahead"). Do they all mean the same direction? If so, (a) ★ one hint text, written once in `form`; (b) keep three.
- **Q-S4. Add Projector for IDN shows Host and Port only** (today), or also IDN's Service field, which the light S-9 would add for free? ★ Host and Port only (the spec list filtered).
- **Q-S5. Drop the Settings tab's own "Settings" title and subtitle** (no other tab has one)? ★ Yes, ~12 lines.
