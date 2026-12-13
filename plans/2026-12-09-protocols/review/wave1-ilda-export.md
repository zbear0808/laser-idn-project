# Wave 1 review: .ild export (P1 S8–S10)

Reviewer, read-only. Worktree `protocols-integration`, branch `protocols/integration` at `fddb4f94`, base `89d2dd63`. Spec: `docs/ILDA_IDTF14_rev011.md` (IDTF rev 011).
Ran: kondo on the five touched ilda/export files (0/0); `clj -M:mac-arm:test -n laser-show.animation.ilda-export-test` (17 tests, 97 assertions, 0 failures). Everything else Read.

## Conformance (IDTF rev 011): passes

Checked against `animation/ilda.clj:262-382`:
- Header (§4.1): "ILDA", 3 zero bytes, format, name 8, company "LaserSho", records, number, total, projector 0, reserved 0 = 32 bytes. Big-endian (§2.3) is ByteBuffer's default.
- Format 5 (§5.1.5): x, y, status, B, G, R. Format 1 (§5.1.2): x, y, status, index. Format 2 (§5.1.3): R, G, B, 256 records (§4.2.6: 2–256), number 0, total 0 (§4.2.8 SHALL).
- Status (§5.2.4): bit 7 on the last point only, bit 6 on every point written dark, bits 0–5 zero.
- End of file (§3.1): a header with format 5 or 1 and 0 records.
- Limits: frames 1–65535, so numbers 0–65534 (§4.2.7); points 1–65535 (§4.2.6, Fig. 1). Empty, over-long and non-finite input is refused, never fixed up.
- Palette rule: entry ≤ the point's clamped unit colour on every channel. Entries are integers, so each one is also ≤ floor(c×255), which is what IDN sends (`idn/output_config.clj:91-92`). Format 1 can never be brighter than the wire. Nothing dimmer than ¼ red has an entry (Appendix A has no black), so it is written blanked: the conservative choice.
- `projector-frame` (`backend/multi_engine.clj:153`): `defn-` became `defn` and gained a docstring; the body is unchanged (bf62d2b7, which carries a `Safety-reviewed:` trailer). Visibility only.

## Findings

### 1. should-fix: a long export holds every tick in memory and can OOM the live app (Read; the sizes below are estimates, unverified)
`services/offline_render.clj:143-151, 194-196`; `animation/ilda.clj:362-382`. `cue-ticks` keeps every snapshot in one sorted-map: each holds `:cues` with their zone frames, `:composed` and `:preview`. `sent-frames` then holds every sanitized frame, and `encode` allocates the whole file at once. `export-beats-range` allows 4,096 beats, which is 61,440 frames at 120 BPM. At roughly 0.2–0.5 MB per tick that is gigabytes, on the effects pool, beside the running engines; deps.edn sets no `-Xmx`. Past 2 GB, `ByteBuffer/allocate` fails the int cast ("Value out of range for int"), and only after rendering everything.
Fix: stream it. Step show time one frame at a time, keep only the current frame, and write each section as it is made through a `BufferedOutputStream` or `FileChannel` (n and each frame's record count are known when its header is written). Or lower the beats cap to a size budget.

### 2. should-fix: the export reports into the live `output-errors` (Read)
`offline_render.clj:166` → `projector-frame` → `guard-safety` and `apply-projector-effects` (`multi_engine.clj:93-127`) call `output-errors/ok!` and `report!` on `[:safety pid]`, `[:projector-effects pid]` and `[:calibration pid]`, from the pool thread. If a live laser's safety stage is failing, the export's `ok!` clears that error and logs "recovered"; the next live tick reports it again. In the other direction, an export-only failure shows up on the live laser's status. The namespace docstring admits this.
Fix: give the offline render a reporter that drops these reports (a dynamic binding or an argument), so the export never writes the live error map.

### 3. should-fix: the Shows row's "Export .ild…" has no UI test (Read)
`views/components/show_table.clj:486-489`. Only the grid cell's menu item is driven (`ui_test/ilda_export_test.clj`). AGENTS.md wants a TestFX test for each new navigation path. Add one that right-clicks `shows-row-<id>`, fires `shows-row-<id>-export-ild`, and waits for `#ilda-export-dialog` with `:key [:show id]`.

### 4. nit: a blanked format 1 point carries index 0, Appendix A's full red
`ilda.clj:327`. This is legal: §5.2.4 says the blanking bit takes precedence, and ILDA's own GHOST.ild does the same (72,305 blanked points, all index 0; checked with a python read of the file). But a reader that ignores the bit would draw full red. A black entry (for example, replacing entry 255) would be safer still. It needs the GHOST byte-for-byte check to skip the index of blanked points. Owner's call.

### 5. nit: format 5 rounds colours while IDN truncates
`ilda.clj:278` uses `round(c×255)`; `idn/output_config.clj:92` uses floor. Format 5 can be up to ½ LSB brighter than the wire. The spec is silent; the plan's §7.5 says round. Floor would match "as sent".

### 6. nit: the format label says "Indexed, 64 colours (format 1)"
`views/dialogs/ilda_export.clj:18`. The palette has 256 entries: 64 hues at four levels.

### 7. nit: a state assertion outside `ui/wait-for!`
`ui_test/ilda_export_test.clj:45`, the `(is (= … (select-keys (export-dialog) …)))` after the menu click. It is deterministic once the dialog is visible, but the rule asks for `wait-for!`.

### 8. nit: a docstring line far past the width
`multi_engine.clj:160`, in the `projector-frame` docstring.

## Checked, no finding
- Bad values: `:beats` goes through `cue-timing/finite` and a range (the test covers NaN, Inf, text and nil); `encode` refuses non-finite points; frames are sanitized before encode.
- The file chooser's `:on-result` carries no value, and `:ilda/export-chosen` re-checks the cue and the laser against the current state, so nothing is stale. The write runs on the effects pool (`async/submit! :on :pool`).
- The dialog state lives in `[:ui :dialogs]`, with its default in `domains.clj`. Every control has an id. The `:button-cell` fns follow existing precedent.
- The export isn't hurt by BLACKOUT: BLACKOUT stops the transport, and `played-alone` restarts the cue.

VERDICT: ilda-export fix-first (no blocker and spec conformance passes; fix 1–3 before the land: 1 can take a live show's JVM down)
