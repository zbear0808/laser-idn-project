# Wave 1 review: rasterizer, contact sheet, merge

Reviewer, read-only. Worktree `protocols-integration`, HEAD `fddb4f94` (base `89d2dd63`). Area: `src/laser_show/services/rasterizer.clj`, `test/laser_show/services/rasterizer_test.clj`, `test/laser_show/test_support/contact_sheet.clj` (merged from p5a-raster and p1-ilda-export), against `views/components/preview.clj` and plan `05-phase-p5-raster-ndi-citp.md` §4, §7, §8 P5a. No wire spec is involved in this area (JPEG through javax.imageio, no NDI or CITP code yet), so I read no spec PDF for it.

## Ran

- `clj -M:mac-arm:test -n laser-show.services.rasterizer-test -n laser-show.test-support.contact-sheet-test`: 16 tests, 100 assertions, 0 failures.
- kondo on the three files: 0 errors, 0 warnings.
- I loaded `rasterizer.clj` with `*warn-on-reflection*` in a scratch script (`/tmp/rastprobe/p.clj`). It printed no reflection warning.
- Bad-value probe (`/tmp/rastprobe/p.clj`):
  - These don't throw: x = 1.7e308 (its pixel position overflows to Inf), ±Double/MAX_VALUE, ±1e30, a lazy-seq frame, a list point, and Ratio or BigDecimal channels.
  - A map point throws `UnsupportedOperationException` from `nth`. The preview's `value` does the same.
  - `jpeg` at quality 1.5 or -0.1 throws, and at NaN it encodes. `canvas 0 10` and `canvas ##NaN 10` throw.
- Mutation probes (`/tmp/rastprobe/m.clj`, `m2.clj`):
  - With `drawn?` forced false, rasterizer-test fails 9 times. This control shows that `with-redefs` reaches `paint!`.
  - With `drawn?` keeping only the finiteness check (the lit check removed), **rasterizer-test passes**. contact-sheet-test's "a blanked travel move stays black" still fails, at `contact_sheet_test.clj:99`.

## Merge resolution of contact_sheet.clj (8d4e9bb2): kept both lanes' intent

- Compared with p1's tip (`9d47f00d`), the merged file differs only in p5a's changes: the rasterizer require, the slimmer imports, `value`…`draw-frame!` gone, the canvas blit in `sheet!`, and the docstrings.
- Compared with p5a's tip (`4d51d0c8`), it differs only in p1's changes: `cue-ticks` delegates to `offline-render/cue-ticks` with `offline-render/input-values`, the old play helpers are gone, and `me/projector-frame` is called in place of `#'me/projector-frame`.
- Nothing from either lane was lost, and nothing changed after the merge (`8d4e9bb2..HEAD` is empty for these files).

## Findings

1. **should-fix**: `test/laser_show/services/rasterizer_test.clj:52-58`.
   - What's wrong: the check "none from an unlit point" can't fail. The unlit start point's colour is black, so a segment drawn from it would be black on black. No rasterizer test has a segment from a lit point to a blanked one.
   - Proof (Ran): rasterizer-test stays green with the 1e-6 lit check removed from `drawn?`.
   - Why it matters: the only pin is in test support (`contact_sheet_test.clj:97-101`), and P5b and P5c will rely on this namespace.
   - Fix: add `[[-0.5 0 1 1 1] [0.5 0 0 0 0]]` and check that the midpoint is black.
2. **should-fix** (track, don't block): the plan still describes the old behaviour.
   - `05-phase-p5-raster-ndi-citp.md:53` and the §7 table row at `:127` still say the preview skips off-canvas points. The as-built note shows that it clips them, and the code follows the preview.
   - §7 `:144` says "the JPEG stream is reused", but `rasterizer.clj:104-123` makes a new ImageWriter, `MemoryCacheImageOutputStream` and `ByteArrayOutputStream` on each call. The as-built defers this to P5c, but no plan line names `file:line`.
   - Fix: correct §1 and §7, and add the JPEG reuse (plus a scorecard number) to P5c's steps. (Read)
3. **nit / decide before P5b**: the line width is not the preview's (`rasterizer.clj:68-70`).
   - The rasterizer uses the contact sheet's width rule, as plan §4 asks, with round caps. The preview uses a fixed 2 px line, 4 px dots and JavaFX's default square caps (`preview.clj:72,106`), and draws a crosshair grid.
   - At NDI's 1280 × 720 this gives 18 px lines and 27 px dots: about five times thicker, relative to the picture, than a 400 px preview cell. Q-PR-5-c ★ says the stream shows what the preview shows.
   - The rules for which points and segments are drawn match exactly (Read: `preview.clj:45-111` against `rasterizer.clj:44-93`). The namespace docstring states the widths, but its "by the preview's rules" invites the assumption that the widths match too.
   - Fix: P5b passes a width rule, or the owner picks a rule.
4. **nit**: allocation on the per-frame path (`rasterizer.clj:61-62,87,92`). `color-of` makes a new `java.awt.Color` for every segment and every dot (2n per frame), while the preview reuses the last colour (`preview.clj:88-92,103-105`). There is also one `BasicStroke` and one `Graphics2D` per `draw!`. Fix: skip `setColor` when r, g and b haven't changed. Any speed or allocation claim needs the scorecard and is *unverified* until then. (Read)
5. **nit**: bad values for the callers to guard. `jpeg` accepts NaN quality and throws outside 0..1. `canvas` throws on 0 or NaN. A map point throws, as it does in the preview. P5b and P5c must clamp these through `cue-timing/finite` (plan §5 already says so) and catch each turn. (Ran)
6. **nit**: `AGENTS.md:32`'s `services/` row doesn't name `rasterizer.clj` or `offline_render.clj`. This is the integrator's job (/doc-audit). (Read)

Type hints are complete, with no reflection (Ran). `drawn?` staying private is justified, since no caller outside needs it. The as-built's byte-identical before and after sheets I read but didn't re-run.

VERDICT: rasterizer land
